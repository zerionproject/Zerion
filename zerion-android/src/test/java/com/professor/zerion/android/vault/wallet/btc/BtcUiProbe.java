package com.professor.zerion.android.vault.wallet.btc;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class BtcUiProbe {

	private BtcUiProbe() {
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

	public static BtcWallet.TxSummary unknownNet(String txid, int height,
			int confirmations) {
		return new BtcWallet.TxSummary(txid, height, 0L, confirmations, false,
				BtcWallet.STATE_CONFIRMED);
	}
}
