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
		assertEquals(5_000L, pruned.firstSeen("a"));
		assertEquals(12_000L, pruned.missingSince("a"));
		assertEquals(5_000L, pruned.firstSeen("b"));
		assertEquals(0L, pruned.missingSince("b"));
		assertEquals(0, pruned.blockCount());
	}

	@Test
	public void aFirstSeenTimeSurvivesListingsThatMissItForAWhile()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		BtcWalletSettings settings = new BtcWalletSettings(store);
		long grace = BtcWalletSettings.SEEN_GRACE_MS;
		Set<Integer> none = Collections.emptySet();
		Set<String> nothing = Collections.emptySet();
		settings.noteUnconfirmed("w", Collections.singleton("a"), none,
				5_000L);
		settings.noteUnconfirmed("w", nothing, none, 9_000L);
		assertEquals(5_000L, settings.txTimes("w").firstSeen("a"));
		assertEquals(9_000L, settings.txTimes("w").missingSince("a"));
		assertEquals(9_000L, settings.read().getJSONObject("txt")
				.getJSONObject("w").getJSONObject("a").getLong("a"));
		settings.noteUnconfirmed("w", nothing, none, 9_000L + grace - 1);
		assertEquals(5_000L, settings.txTimes("w").firstSeen("a"));
		settings.noteUnconfirmed("w", Collections.singleton("a"), none,
				9_000L + grace + 50);
		BtcWalletSettings.TxTimes back = new BtcWalletSettings(store)
				.txTimes("w");
		assertEquals(5_000L, back.firstSeen("a"));
		assertEquals(0L, back.missingSince("a"));
		assertFalse(settings.read().getJSONObject("txt").getJSONObject("w")
				.has("a"));
		long later = 9_000L + 3 * grace;
		settings.noteUnconfirmed("w", nothing, none, later);
		assertEquals(5_000L, settings.txTimes("w").firstSeen("a"));
		settings.noteUnconfirmed("w", nothing, none, later + grace);
		assertEquals(0L, settings.txTimes("w").firstSeen("a"));
		assertEquals(0, settings.txTimes("w").seenCount());
		settings.noteUnconfirmed("w", Collections.singleton("a"), none,
				later + grace + 1);
		assertEquals(later + grace + 1, settings.txTimes("w").firstSeen("a"));
	}

	@Test
	public void firstSeenTimesStayBoundedAndMissingOnesGoFirst()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		BtcWalletSettings settings = new BtcWalletSettings(store);
		Set<Integer> none = Collections.emptySet();
		Set<String> early = new HashSet<>();
		for (int i = 0; i < 10; i++) early.add("early" + i);
		settings.noteUnconfirmed("w", early, none, 1_000L);
		Set<String> listed = new HashSet<>();
		for (int i = 0; i < BtcWalletSettings.MAX_TX_TIMES; i++) {
			listed.add("tx" + i);
		}
		BtcWalletSettings.TxTimes t = settings.noteUnconfirmed("w", listed,
				none, 2_000L);
		assertEquals(BtcWalletSettings.MAX_TX_TIMES, t.seenCount());
		assertEquals(0L, t.firstSeen("early0"));
		assertEquals(2_000L, t.firstSeen("tx0"));
		listed.add("more");
		BtcWalletSettings.TxTimes over = settings.noteUnconfirmed("w", listed,
				none, 3_000L);
		assertEquals(BtcWalletSettings.MAX_TX_TIMES, over.seenCount());
		assertEquals(3_000L, over.firstSeen("more"));
	}

	@Test
	public void theWalletRecordsTheAmountAndFeeOfItsOwnPayment()
			throws Exception {
		FakeElectrum e = new FakeElectrum();
		Transaction funding = tx(new String[] {PREV}, own(0), 100_000L);
		String fundId = funding.getTxId().toString();
		e.txs.put(fundId, hex(funding));
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), fundId, 0, 100_000);
		e.serverLike = true;
		BroadcastDurabilityTest.MemLog log =
				new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(e, log);
		String sent = w.send(DEST, 40_000, 1.0, false);
		PendingTx p = log.only();
		assertTrue(p.paymentRecorded());
		assertEquals(40_000L, p.amountSat);
		assertTrue(p.feeSat > 0);
		assertEquals(-(p.amountSat + p.feeSat), p.netSat);
		assertEquals(p.feeSat, p.withState(PendingTx.SETTLED).feeSat);
		assertEquals(p.amountSat, p.withHost("h").withMiss(5L).amountSat);
		BtcWallet fresh = wallet(e, log);
		List<BtcWallet.TxSummary> own = fresh.pendingSummaries();
		assertEquals(1, own.size());
		assertEquals(p.feeSat, own.get(0).feeSat);
		assertEquals(40_000L, own.get(0).paidSat);
		assertEquals(40_000L, own.get(0).amountSat());
		assertFalse(own.get(0).amountIncludesFee());
		BtcWallet.TxSummary listed = new BtcWallet.TxSummary(sent, 800_000,
				p.netSat, 3, true, BtcWallet.STATE_CONFIRMED);
		assertTrue(listed.amountIncludesFee());
		assertEquals(40_000L + p.feeSat, listed.amountSat());
		BtcWallet.TxSummary merged = BtcWallet.mergePending(
				Collections.singletonList(listed), own).get(0);
		assertTrue(merged.feeKnown());
		assertEquals(p.feeSat, merged.feeSat);
		assertEquals(40_000L, merged.amountSat());
		assertFalse(merged.amountIncludesFee());
		assertEquals(800_000, merged.height);
		BtcWallet.TxSummary other = new BtcWallet.TxSummary(sent, 800_000,
				p.netSat - 7, 3, true, BtcWallet.STATE_CONFIRMED);
		BtcWallet.TxSummary odd = BtcWallet.mergePending(
				Collections.singletonList(other), own).get(0);
		assertFalse(odd.feeKnown());
		assertTrue(odd.amountIncludesFee());
		assertEquals(40_007L + p.feeSat, odd.amountSat());
		PendingTx before = new PendingTx(p.id, p.txid, p.rawHex, p.outpoints,
				p.state, p.createdAt, p.netSat);
		assertFalse(before.paymentRecorded());
		BroadcastDurabilityTest.MemLog oldLog =
				new BroadcastDurabilityTest.MemLog();
		oldLog.put(before);
		BtcWallet.TxSummary bare = wallet(e, oldLog).pendingSummaries().get(0);
		assertFalse(bare.feeKnown());
		assertTrue(bare.amountIncludesFee());
		assertFalse(p.paying(40_000L, -1L).paymentRecorded());
	}

	@Test
	public void theRecordedAmountAndFeeAreStoredAndOlderRecordsStillLoad()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		BtcWalletSettings settings = new BtcWalletSettings(store);
		long now = System.currentTimeMillis();
		PendingLog log = settings.pendingLog("w");
		log.put(new PendingTx("one", "tx1", "00",
				Collections.singletonList("a:0"), PendingTx.SENT, now,
				-41_000L).paying(40_000L, 1_000L));
		log.put(new PendingTx("two", "tx2", "00",
				Collections.singletonList("b:1"), PendingTx.SENT, now,
				-9_000L));
		List<PendingTx> all = new BtcWalletSettings(store).pendingLog("w")
				.all();
		assertEquals(2, all.size());
		assertEquals("one", all.get(0).id);
		assertTrue(all.get(0).paymentRecorded());
		assertEquals(40_000L, all.get(0).amountSat);
		assertEquals(1_000L, all.get(0).feeSat);
		assertFalse(all.get(1).paymentRecorded());
		assertEquals(-1L, all.get(1).amountSat);
		assertEquals(-9_000L, all.get(1).netSat);
		org.json.JSONArray stored = settings.read().getJSONObject("pending")
				.getJSONArray("w");
		assertEquals(40_000L, stored.getJSONObject(0).getLong("amountSat"));
		assertFalse(stored.getJSONObject(1).has("amountSat"));
		assertFalse(stored.getJSONObject(1).has("feeSat"));
	}

	@Test
	public void aPaymentHoldsCoinsOnlyWhileItsInputsAreStillListedUnspent()
			throws Exception {
		FakeElectrum e = new FakeElectrum();
		Transaction funding = tx(new String[] {PREV}, own(0), 100_000L);
		String fundId = funding.getTxId().toString();
		e.txs.put(fundId, hex(funding));
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), fundId, 0, 100_000);
		e.broadcastError = new IOException("connection reset");
		BroadcastDurabilityTest.MemLog log =
				new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(e, log);
		assertThrows(BroadcastUncertainException.class,
				() -> w.send(DEST, 40_000, 1.0, false));
		assertFalse(w.pendingSummaries().get(0).holdsCoins);
		w.scan();
		BtcWallet.TxSummary unsure = w.pendingSummaries().get(0);
		assertEquals(BtcWallet.STATE_POSSIBLY_SENT, unsure.state);
		assertTrue(unsure.holdsCoins);
		e.broadcastError = null;
		e.applyLikeServer(log.only().rawHex);
		w.scan();
		for (BtcWallet.TxSummary t : w.pendingSummaries()) {
			assertFalse(t.holdsCoins);
		}
	}

	@Test
	public void aScanCarriesTheTipAndAKeyThatChangesWhenAPaymentConfirms()
			throws Exception {
		FakeElectrum e = new FakeElectrum();
		Transaction incoming = tx(new String[] {PREV}, own(0), 100_000L);
		String id = incoming.getTxId().toString();
		e.txs.put(id, hex(incoming));
		String sh = TestKeys.scriptHash(MNEMONIC, 0, 0);
		e.history.computeIfAbsent(sh, k -> new java.util.ArrayList<>())
				.add(new ElectrumClient.HistItem(id, 0));
		BtcWallet w = wallet(e, new BroadcastDurabilityTest.MemLog());
		BtcWallet.ScanResult first = w.scan();
		assertEquals(e.tip, first.tipHeight);
		assertEquals(id + ":0;", first.historyKey());
		assertEquals(first.historyKey(), w.scanLight().historyKey());
		e.confirm(id, e.tip);
		BtcWallet.ScanResult mined = w.scanLight();
		assertEquals(id + ":" + e.tip + ";", mined.historyKey());
		e.tip++;
		BtcWallet.ScanResult next = w.scanLight();
		assertEquals(mined.historyKey(), next.historyKey());
		assertEquals(e.tip, next.tipHeight);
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
