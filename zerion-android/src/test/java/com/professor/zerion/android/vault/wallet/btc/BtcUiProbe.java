package com.professor.zerion.android.vault.wallet.btc;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class BtcUiProbe {

	private BtcUiProbe() {
	}

	public static final class Net {

		private static final String MNEMONIC =
				"abandon abandon abandon abandon abandon abandon abandon "
						+ "abandon abandon abandon abandon about";
		private final FakeElectrum e = new FakeElectrum();
		private int paid;

		public BtcWallet open() {
			BtcWallet wallet = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
					"host", 50001, "walletA",
					new FakeElectrum.RecordingFactory(e), (url, tag) -> null);
			wallet.setPendingLog(new BroadcastDurabilityTest.MemLog());
			return wallet;
		}

		public String receive(long sat, int height) {
			org.bitcoinj.core.Transaction t = new org.bitcoinj.core.Transaction(
					BtcKeys.PARAMS);
			t.addOutput(org.bitcoinj.core.Coin.valueOf(sat),
					org.bitcoinj.core.Address.fromString(BtcKeys.PARAMS,
							TestKeys.address(MNEMONIC, 0, 0)));
			byte[] from = new byte[32];
			from[0] = (byte) ++paid;
			t.addInput(new org.bitcoinj.core.TransactionInput(BtcKeys.PARAMS,
					t, new byte[0], new org.bitcoinj.core.TransactionOutPoint(
					BtcKeys.PARAMS, 0, org.bitcoinj.core.Sha256Hash.wrap(
					from))));
			String id = t.getTxId().toString();
			e.txs.put(id, org.bitcoinj.core.Utils.HEX.encode(
					t.bitcoinSerialize()));
			String sh = TestKeys.scriptHash(MNEMONIC, 0, 0);
			e.history.computeIfAbsent(sh, k -> new java.util.ArrayList<>())
					.add(new ElectrumClient.HistItem(id, height));
			e.unspent.computeIfAbsent(sh, k -> new java.util.ArrayList<>())
					.add(new ElectrumClient.Utxo(id, 0, height, sat));
			return id;
		}

		public void confirm(String txid, int height) {
			e.confirm(txid, height);
		}

		public int tip() {
			return e.tip;
		}

		public void tip(int height) {
			e.tip = height;
		}

		public void blockTime(int height, long seconds) {
			e.blockTimes.put(height, seconds);
		}

		public int blockTimeReads() {
			return e.blockTimeCalls.size();
		}
	}

	public static BtcWallet.TxSummary row(String txid, int height, long netSat,
			int confirmations, String state) {
		return new BtcWallet.TxSummary(txid, height, netSat, confirmations,
				true, state);
	}

	public static BtcWallet.TxSummary row(String txid, int height, long netSat,
			int confirmations, String state, long feeSat, long createdAt,
			String... addresses) {
		return new BtcWallet.TxSummary(txid, height, netSat, confirmations,
				true, state, 0L, false, feeSat, Arrays.asList(addresses),
				createdAt);
	}

	public static BtcWallet.TxSummary waiting(String txid, long netSat,
			String state, long waitingSince, boolean releasable,
			long createdAt) {
		List<String> none = Collections.emptyList();
		return new BtcWallet.TxSummary(txid, 0, netSat, 0, true, state,
				waitingSince, releasable, BtcWallet.FEE_UNKNOWN, none,
				createdAt);
	}

	public static BtcWallet.TxSummary holding(String txid, long netSat,
			String state, long feeSat, long createdAt) {
		List<String> none = Collections.emptyList();
		return new BtcWallet.TxSummary(txid, 0, netSat, 0, true, state,
				createdAt, false, feeSat, none, createdAt, -1L, true);
	}

	public static BtcWallet.TxSummary recorded(String txid, long netSat,
			String state, long paidSat, long feeSat, long createdAt) {
		List<String> none = Collections.emptyList();
		return new BtcWallet.TxSummary(txid, 0, netSat, 0, true, state, 0L,
				false, feeSat, none, createdAt, paidSat, false);
	}

	public static List<BtcWallet.TxSummary> merged(
			List<BtcWallet.TxSummary> listed,
			List<BtcWallet.TxSummary> own) {
		return BtcWallet.mergePending(listed, own);
	}

	public static BtcWallet.TxSummary unknownNet(String txid, int height,
			int confirmations) {
		return new BtcWallet.TxSummary(txid, height, 0L, confirmations, false,
				BtcWallet.STATE_CONFIRMED);
	}
}
