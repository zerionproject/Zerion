package com.professor.zerion.android.vault.wallet.btc;

import org.bitcoinj.core.Address;
import org.bitcoinj.core.Coin;
import org.bitcoinj.core.Sha256Hash;
import org.bitcoinj.core.Transaction;
import org.bitcoinj.core.TransactionInput;
import org.bitcoinj.core.TransactionOutPoint;
import org.bitcoinj.core.Utils;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BtcUsedPositionProofTest {

	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String OUTSIDE =
			"bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4";
	private static final String NO_TX =
			"2222222222222222222222222222222222222222222222222222222222222222";

	private static final class Counting implements ElectrumRpc {

		private final FakeElectrum inner;
		private final List<String> fetched = new ArrayList<>();
		private int histories;

		Counting(FakeElectrum inner) {
			this.inner = inner;
		}

		@Override
		public int blockHeight() {
			return inner.blockHeight();
		}

		@Override
		public List<ElectrumClient.HistItem> getHistory(String scriptHash)
				throws IOException {
			histories++;
			return inner.getHistory(scriptHash);
		}

		@Override
		public List<ElectrumClient.Utxo> listUnspent(String scriptHash)
				throws IOException {
			return inner.listUnspent(scriptHash);
		}

		@Override
		public String getTransaction(String txid) throws IOException {
			fetched.add(txid);
			return inner.getTransaction(txid);
		}

		@Override
		public String broadcast(String rawHex) throws IOException {
			return inner.broadcast(rawHex);
		}

		@Override
		public double estimateFeeBtcPerKb(int blocks) throws IOException {
			return inner.estimateFeeBtcPerKb(blocks);
		}

		@Override
		public void close() {
		}
	}

	private static BtcWallet wallet(ElectrumRpc rpc) {
		return new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, "host", 50001,
				"walletA", (ep, port, tag) -> rpc, (url, tag) -> null);
	}

	private static Transaction paying(String address, long sat, int salt) {
		Transaction t = new Transaction(BtcKeys.PARAMS);
		t.addOutput(Coin.valueOf(sat),
				Address.fromString(BtcKeys.PARAMS, address));
		byte[] from = new byte[32];
		from[0] = (byte) salt;
		from[1] = (byte) (salt >> 8);
		from[31] = 1;
		t.addInput(new TransactionInput(BtcKeys.PARAMS, t, new byte[0],
				new TransactionOutPoint(BtcKeys.PARAMS, 0,
						Sha256Hash.wrap(from))));
		return t;
	}

	private static String hex(Transaction t) {
		return Utils.HEX.encode(t.bitcoinSerialize());
	}

	private static String fund(FakeElectrum e, boolean change, int index,
			long sat) {
		String address = change ? TestKeys.changeAddress(MNEMONIC, 0, index)
				: TestKeys.address(MNEMONIC, 0, index);
		String sh = change ? TestKeys.changeScriptHash(MNEMONIC, 0, index)
				: TestKeys.scriptHash(MNEMONIC, 0, index);
		Transaction t = paying(address, sat, (change ? 1000 : 0) + index + 1);
		String id = t.getTxId().toString();
		e.txs.put(id, hex(t));
		e.history.computeIfAbsent(sh, k -> new ArrayList<>())
				.add(new ElectrumClient.HistItem(id, e.tip - 3));
		e.unspent.computeIfAbsent(sh, k -> new ArrayList<>())
				.add(new ElectrumClient.Utxo(id, 0, e.tip - 3, sat));
		return id;
	}

	private static ElectrumRpc historyEverywhere(int[] calls) {
		return new ElectrumRpc() {
			@Override
			public int blockHeight() {
				return 800000;
			}

			@Override
			public List<ElectrumClient.HistItem> getHistory(String sh) {
				calls[0]++;
				return Collections.singletonList(
						new ElectrumClient.HistItem(NO_TX, 1));
			}

			@Override
			public List<ElectrumClient.Utxo> listUnspent(String sh) {
				return new ArrayList<>();
			}

			@Override
			public String getTransaction(String txid) throws IOException {
				throw FakeElectrum.notFound();
			}

			@Override
			public String broadcast(String rawHex) throws IOException {
				throw new IOException("no");
			}

			@Override
			public double estimateFeeBtcPerKb(int blocks) {
				return 0.0001;
			}

			@Override
			public void close() {
			}
		};
	}

	@Test
	public void aNodeThatClaimsHistoryEverywhereRaisesNoPosition()
			throws IOException {
		int[] calls = {0};
		BtcWallet w = wallet(historyEverywhere(calls));
		BtcWallet.ScanResult r = w.scan();
		assertEquals(0, r.receiveIndex);
		assertEquals(0, r.changeIndex);
		assertTrue(r.usedReceiveIndexes.isEmpty());
		assertEquals(-1, w.lastReceiveUsedIndex());
		assertEquals("each chain ends after the usual gap",
				2 * BtcWallet.GAP_LIMIT, calls[0]);
	}

	@Test
	public void aSavedPositionIsNotRaisedByClaimsAboveIt() throws IOException {
		int[] calls = {0};
		BtcWallet w = wallet(historyEverywhere(calls));
		w.setMinReceiveProbe(7);
		w.setMinChangeProbe(4);
		BtcWallet.ScanResult r = w.scan();
		assertEquals(new HashSet<>(Arrays.asList(0, 1, 2, 3, 4, 5, 6)),
				r.usedReceiveIndexes);
		assertEquals(7, r.receiveIndex);
		assertEquals(4, r.changeIndex);
		assertEquals(7 + BtcWallet.GAP_LIMIT + 4 + BtcWallet.GAP_LIMIT,
				calls[0]);
	}

	@Test
	public void aPositionIsUsedOnceATransactionPayingItWasFetched()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		List<String> ids = new ArrayList<>();
		for (int i = 0; i < 3; i++) ids.add(fund(e, false, i, 10_000));
		ids.add(fund(e, false, 9, 10_000));
		String changeId = fund(e, true, 0, 5_000);
		Counting c = new Counting(e);
		BtcWallet w = wallet(c);
		BtcWallet.ScanResult r = w.scan();
		assertEquals(new HashSet<>(Arrays.asList(0, 1, 2, 9)),
				r.usedReceiveIndexes);
		assertEquals(3, r.receiveIndex);
		assertEquals(1, r.changeIndex);
		assertEquals(9, w.lastReceiveUsedIndex());
		assertEquals(45_000L, r.balanceSat);
		List<String> wanted = new ArrayList<>(ids);
		wanted.add(changeId);
		assertEquals("one transaction for each newly used position", wanted,
				c.fetched);
		int before = c.fetched.size();
		w.scan();
		assertEquals("a proven position is not fetched again", before,
				c.fetched.size());
	}

	@Test
	public void bytesThatDoNotHashToTheListedIdProveNothing()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		String sh = TestKeys.scriptHash(MNEMONIC, 0, 0);
		Transaction real = paying(TestKeys.address(MNEMONIC, 0, 0), 10_000, 1);
		e.addHistoryOnly(sh, NO_TX);
		e.txs.put(NO_TX, hex(real));
		BtcWallet.ScanResult r = wallet(e).scan();
		assertEquals(0, r.receiveIndex);
		assertTrue(r.usedReceiveIndexes.isEmpty());
	}

	@Test
	public void aTransactionThatPaysSomeoneElseProvesNothing()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		String sh = TestKeys.scriptHash(MNEMONIC, 0, 0);
		Transaction other = paying(OUTSIDE, 10_000, 2);
		Transaction next = paying(TestKeys.address(MNEMONIC, 0, 1), 10_000, 3);
		e.txs.put(other.getTxId().toString(), hex(other));
		e.txs.put(next.getTxId().toString(), hex(next));
		e.addHistoryOnly(sh, other.getTxId().toString());
		e.addHistoryOnly(sh, next.getTxId().toString());
		BtcWallet.ScanResult r = wallet(e).scan();
		assertEquals(0, r.receiveIndex);
		assertTrue(r.usedReceiveIndexes.isEmpty());
	}

	@Test
	public void aSpendListedBeforeThePaymentStillProvesThePosition()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		String sh = TestKeys.scriptHash(MNEMONIC, 0, 0);
		Transaction spend = paying(OUTSIDE, 9_000, 4);
		Transaction funding =
				paying(TestKeys.address(MNEMONIC, 0, 0), 10_000, 5);
		e.txs.put(spend.getTxId().toString(), hex(spend));
		e.txs.put(funding.getTxId().toString(), hex(funding));
		e.addHistoryOnly(sh, spend.getTxId().toString());
		e.addHistoryOnly(sh, funding.getTxId().toString());
		BtcWallet.ScanResult r = wallet(e).scan();
		assertEquals(1, r.receiveIndex);
		assertEquals(Collections.singleton(0), r.usedReceiveIndexes);
	}

	@Test
	public void onlyTheFirstFewTransactionsOfAPositionAreTried()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		String sh = TestKeys.scriptHash(MNEMONIC, 0, 0);
		for (int i = 0; i < BtcWallet.MAX_USE_PROOF_TRIES; i++) {
			Transaction other = paying(OUTSIDE, 9_000, 20 + i);
			e.txs.put(other.getTxId().toString(), hex(other));
			e.addHistoryOnly(sh, other.getTxId().toString());
		}
		Transaction funding =
				paying(TestKeys.address(MNEMONIC, 0, 0), 10_000, 6);
		e.txs.put(funding.getTxId().toString(), hex(funding));
		e.addHistoryOnly(sh, funding.getTxId().toString());
		Counting c = new Counting(e);
		BtcWallet.ScanResult r = wallet(c).scan();
		assertEquals(0, r.receiveIndex);
		assertEquals(BtcWallet.MAX_USE_PROOF_TRIES, c.fetched.size());
	}

	@Test
	public void theChangePositionRisesOnlyWithProof() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addHistoryOnly(TestKeys.changeScriptHash(MNEMONIC, 0, 0), NO_TX);
		assertEquals(0, wallet(e).scan().changeIndex);
		FakeElectrum honest = new FakeElectrum();
		fund(honest, true, 0, 5_000);
		fund(honest, true, 1, 5_000);
		assertEquals(2, wallet(honest).scan().changeIndex);
	}

	@Test
	public void coinsOnAnUnprovenPositionStillCountInTheBalance()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), NO_TX, 0, 100_000);
		BtcWallet.ScanResult r = wallet(e).scan();
		assertEquals(100_000L, r.balanceSat);
		assertEquals(0, r.receiveIndex);
	}
}
