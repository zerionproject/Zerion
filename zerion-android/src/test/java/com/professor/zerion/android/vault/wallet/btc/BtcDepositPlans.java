package com.professor.zerion.android.vault.wallet.btc;

import java.util.Collections;

public final class BtcDepositPlans {

	private BtcDepositPlans() {
	}

	public static BtcWallet.DepositPlan plan(String vault, long amountSat,
			long feeSat, byte[] memo, byte[] swapFingerprint) {
		return new BtcWallet.DepositPlan(vault, amountSat, feeSat, 0L, 200,
				Collections.emptyList(), "plan", "txid", "tx", memo,
				swapFingerprint, Collections.emptyList(),
				Collections.emptyList(), -1, amountSat + feeSat, null);
	}
}
