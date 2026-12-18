package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.bitcoinj.core.Address;
import org.bitcoinj.core.Coin;
import org.bitcoinj.core.Sha256Hash;
import org.bitcoinj.core.Transaction;
import org.bitcoinj.core.TransactionInput;
import org.bitcoinj.core.TransactionOutPoint;
import org.bitcoinj.core.Utils;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class BtcTxFactsTest {

	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String DEST =
			"bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4";
	private static final String PREV =
			"2222222222222222222222222222222222222222222222222222222222222222";
	private static final String OTHER =
			"3333333333333333333333333333333333333333333333333333333333333333";

	private static String own(int index) {
		return TestKeys.address(MNEMONIC, 0, index);
	}

	private static Transaction tx(String[] inputs, Object... outputs) {
		Transaction t = new Transaction(BtcKeys.PARAMS);
		for (int i = 0; i < outputs.length; i += 2) {
			t.addOutput(Coin.valueOf((Long) outputs[i + 1]),
					Address.fromString(BtcKeys.PARAMS, (String) outputs[i]));
		}
		for (String in : inputs) {
			TransactionOutPoint op = new TransactionOutPoint(BtcKeys.PARAMS,
					0, Sha256Hash.wrap(in));
			t.addInput(new TransactionInput(BtcKeys.PARAMS, t, new byte[0],
					op));
		}
		return t;
	}

	private static String hex(Transaction t) {
		return Utils.HEX.encode(t.bitcoinSerialize());
	}

	private static BtcWallet wallet(FakeElectrum e, PendingLog log) {
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, "host",
				50001, "walletA", new FakeElectrum.RecordingFactory(e),
				(url, tag) -> null);
		w.setPendingLog(log);
		return w;
	}

	@Test
	public void theFeeIsKnownOnlyWhenEveryInputIsAKnownOwnCoin() {
		Transaction spend = tx(new String[] {PREV}, DEST, 40_000L, own(1),
				59_000L);
		Map<String, Long> coins = new HashMap<>();
		assertEquals(BtcWallet.FEE_UNKNOWN, BtcWallet.feeOf(spend, coins));
		coins.put(PREV + ":0", 100_000L);
		assertEquals(1_000L, BtcWallet.feeOf(spend, coins));
		Transaction two = tx(new String[] {PREV, OTHER}, DEST, 40_000L);
		assertEquals(BtcWallet.FEE_UNKNOWN, BtcWallet.feeOf(two, coins));
		coins.put(OTHER + ":0", 5_000L);
		assertEquals(65_000L, BtcWallet.feeOf(two, coins));
		coins.put(PREV + ":0", 10_000L);
		coins.put(OTHER + ":0", 5_000L);
		assertEquals(BtcWallet.FEE_UNKNOWN, BtcWallet.feeOf(two, coins));
	}

	@Test
	public void aPaymentShowsWhereItWentAndAReceiptShowsTheOwnAddress() {
		Set<String> owned = new HashSet<>(Arrays.asList(own(0), own(1)));
		Transaction spend = tx(new String[] {PREV}, DEST, 40_000L, own(1),
				59_000L);
		assertEquals(Collections.singletonList(DEST),
				BtcWallet.shownAddresses(spend, owned, true));
		assertEquals(Collections.singletonList(own(1)),
				BtcWallet.shownAddresses(spend, owned, false));
		Transaction toSelf = tx(new String[] {PREV}, own(0), 99_000L);
		assertEquals(Collections.singletonList(own(0)),
				BtcWallet.shownAddresses(toSelf, owned, true));
	}

	@Test
	public void historyCarriesFeeAddressAndSendTimeForAnOwnPayment()
			throws Exception {
		FakeElectrum e = new FakeElectrum();
		Transaction funding = tx(new String[] {PREV}, own(0), 100_000L);
		String fundId = funding.getTxId().toString();
		e.txs.put(fundId, hex(funding));
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), fundId, 0, 100_000);
		e.serverLike = true;
		BtcWallet w = wallet(e, new BroadcastDurabilityTest.MemLog());
		String sent = w.send(DEST, 40_000, 1.0, false);
		List<BtcWallet.TxSummary> history = w.history(w.scan());
		BtcWallet.TxSummary out = null;
		BtcWallet.TxSummary in = null;
		for (BtcWallet.TxSummary t : history) {
			if (t.txid.equals(sent)) out = t;
			if (t.txid.equals(fundId)) in = t;
		}
		assertTrue(out != null && in != null);
		assertTrue(out.outgoing());
		assertTrue(out.feeKnown());
		assertTrue(out.feeSat > 0);
		assertEquals(-(40_000L + out.feeSat), out.netSat);
		assertEquals(40_000L, out.amountSat());
		assertEquals(Collections.singletonList(DEST), out.addresses);
		assertEquals(0L, out.createdAt);
		assertFalse(in.outgoing());
		assertFalse(in.feeKnown());
		assertEquals(100_000L, in.amountSat());
		assertEquals(Collections.singletonList(own(0)), in.addresses);
		List<BtcWallet.TxSummary> pending = w.pendingSummaries();
		assertEquals(1, pending.size());
		assertEquals(out.feeSat, pending.get(0).feeSat);
		assertEquals(Collections.singletonList(DEST),
				pending.get(0).addresses);
		assertTrue(pending.get(0).createdAt > 0);
		List<BtcWallet.TxSummary> merged = BtcWallet.mergePending(history,
				pending);
		assertEquals(history.size(), merged.size());
		for (BtcWallet.TxSummary t : merged) {
			if (!t.txid.equals(sent)) continue;
			assertEquals(pending.get(0).createdAt, t.createdAt);
			assertEquals(out.feeSat, t.feeSat);
		}
	}

	@Test
	public void anAmountNeverGoesBelowZeroWhenTheFeeLooksLargerThanTheNet() {
		BtcWallet.TxSummary odd = new BtcWallet.TxSummary("x", 0, -500L, 0,
				true, BtcWallet.STATE_PENDING, 0L, false, 900L,
				Collections.emptyList(), 0L);
		assertEquals(500L, odd.amountSat());
		BtcWallet.TxSummary unknown = new BtcWallet.TxSummary("x", 0, -500L,
				0, true, BtcWallet.STATE_PENDING);
		assertFalse(unknown.feeKnown());
		assertEquals(500L, unknown.amountSat());
	}

	@Test
	public void theWalletAsksItsOwnSourceForABlockTime() throws Exception {
		FakeElectrum e = new FakeElectrum();
		e.blockTimes.put(799_997, 1_700_000_000L);
		FakeElectrum.RecordingFactory f =
				new FakeElectrum.RecordingFactory(e);
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, "host",
				50001, "walletA", f, (url, tag) -> null);
		w.scan();
		String scanTag = f.lastIsolationTag;
		assertEquals(1_700_000_000L, w.blockTime(799_997));
		assertEquals(Collections.singletonList(799_997), e.blockTimeCalls);
		assertEquals("host", f.lastHost);
		assertEquals(scanTag, f.lastIsolationTag);
		assertThrows(IOException.class, () -> w.blockTime(5));
	}

	private static String headerReply(byte[] header) {
		return "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\""
				+ Utils.HEX.encode(header) + "\"}";
	}

	@Test
	public void aBlockHeaderGivesItsTimeOnlyWhenItIsAWholeValidHeader()
			throws Exception {
		byte[] genesis = BtcKeys.PARAMS.getGenesisBlock().cloneAsHeader()
				.bitcoinSerialize();
		assertEquals(ElectrumClient.HEADER_BYTES, genesis.length);
		assertEquals(BtcKeys.PARAMS.getGenesisBlock().getTimeSeconds(),
				ElectrumClient.parseHeaderTime(headerReply(genesis)));
		assertEquals(ElectrumClient.FIRST_BLOCK_TIME,
				ElectrumClient.parseHeaderTime(headerReply(genesis)));
		byte[] changedTime = genesis.clone();
		changedTime[68] ^= 2;
		assertThrows(IOException.class, () -> ElectrumClient.parseHeaderTime(
				headerReply(changedTime)));
		byte[] changedNonce = genesis.clone();
		changedNonce[76] ^= 1;
		assertThrows(IOException.class, () -> ElectrumClient.parseHeaderTime(
				headerReply(changedNonce)));
		byte[] early = genesis.clone();
		early[68] ^= 1;
		assertThrows(IOException.class, () -> ElectrumClient.parseHeaderTime(
				headerReply(early)));
		byte[] noWork = genesis.clone();
		Arrays.fill(noWork, 72, 76, (byte) 0);
		assertThrows(IOException.class, () -> ElectrumClient.parseHeaderTime(
				headerReply(noWork)));
		byte[] easy = genesis.clone();
		easy[75] = 0x21;
		assertThrows(IOException.class, () -> ElectrumClient.parseHeaderTime(
				headerReply(easy)));
		assertThrows(IOException.class, () -> ElectrumClient.parseHeaderTime(
				headerReply(Arrays.copyOf(genesis, 79))));
		assertThrows(IOException.class, () -> ElectrumClient.parseHeaderTime(
				"{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\"zz"
						+ Utils.HEX.encode(genesis).substring(2) + "\"}"));
		assertThrows(IOException.class, () -> ElectrumClient.parseHeaderTime(
				"{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":7}"));
	}

	@Test
	public void blockTimesAndFirstSeenTimesAreKeptAndReadBack()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		BtcWalletSettings settings = new BtcWalletSettings(store);
		assertEquals(0, settings.txTimes("w").blockCount());
		assertEquals(0, settings.txTimes("w").seenCount());
		settings.rememberBlockTime("w", 800_000, 1_700_000_000L);
		settings.rememberBlockTime("w", 0, 1_700_000_000L);
		settings.rememberBlockTime("w", 800_001, 0L);
		Set<String> unconfirmed = new HashSet<>(Arrays.asList("a", "b"));
		Set<Integer> heights = Collections.singleton(800_000);
		settings.noteUnconfirmed("w", unconfirmed, heights, 5_000L);
		settings.noteUnconfirmed("w", unconfirmed, heights, 9_000L);
		BtcWalletSettings again = new BtcWalletSettings(store);
		BtcWalletSettings.TxTimes t = again.txTimes("w");
		assertEquals(1_700_000_000L, t.blockTime(800_000));
		assertEquals(1, t.blockCount());
		assertEquals(5_000L, t.firstSeen("a"));
		assertEquals(5_000L, t.firstSeen("b"));
		assertEquals(0L, again.txTimes("other").blockTime(800_000));
		JSONObject stored = again.read().getJSONObject("txt")
				.getJSONObject("w");
		assertEquals(1_700_000_000L,
				stored.getJSONObject("b").getLong("800000"));
		assertEquals(5_000L, stored.getJSONObject("s").getLong("a"));
		again.noteUnconfirmed("w", Collections.singleton("b"),
				Collections.emptySet(), 12_000L);
		BtcWalletSettings.TxTimes pruned = settings.txTimes("w");
		assertEquals(0L, pruned.firstSeen("a"));
		assertEquals(5_000L, pruned.firstSeen("b"));
		assertEquals(0, pruned.blockCount());
	}

	@Test
	public void settingsWrittenBeforeTimesWereKeptStillLoad()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		BtcWalletSettings settings = new BtcWalletSettings(store);
		JSONObject old = new JSONObject();
		old.put("recv", new JSONObject().put("w", 4));
		old.put("btc", new JSONObject().put("w", "kept"));
		settings.write(old);
		assertEquals(4, settings.receiveIndex("w"));
		BtcWalletSettings.TxTimes none = settings.txTimes("w");
		assertEquals(0, none.blockCount());
		assertEquals(0, none.seenCount());
		assertEquals(0L, none.blockTime(800_000));
		settings.rememberBlockTime("w", 800_000, 1_700_000_000L);
		assertEquals(4, settings.receiveIndex("w"));
		assertEquals("kept", settings.read().getJSONObject("btc")
				.getString("w"));
		assertEquals(1_700_000_000L, settings.txTimes("w")
				.blockTime(800_000));
	}

	@Test
	public void timesFollowAWalletThatMovesAndGoWhenItIsRemoved()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		BtcWalletSettings settings = new BtcWalletSettings(store);
		settings.rememberBlockTime("old", 800_000, 1_700_000_000L);
		settings.moveWalletRecords("old", "new");
		assertEquals(0L, settings.txTimes("old").blockTime(800_000));
		assertEquals(1_700_000_000L, settings.txTimes("new")
				.blockTime(800_000));
		settings.removeWalletRecords("new");
		assertEquals(0, settings.txTimes("new").blockCount());
	}
}
