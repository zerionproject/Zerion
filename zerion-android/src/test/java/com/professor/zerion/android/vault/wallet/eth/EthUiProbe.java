package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import java.math.BigInteger;
import java.util.Collections;
import java.util.Map;

public final class EthUiProbe {

	private EthUiProbe() {
	}

	public static EthWallet.SendResult result(EthJournal.State state) {
		return new EthWallet.SendResult(
				Collections.singletonList(new byte[32]),
				Collections.singletonList(state));
	}

	public static EthWallet.HistoryRow received(WalletBalanceCache.Asset asset,
			BigInteger amount, boolean confirming) {
		return new EthWallet.HistoryRow(EthWallet.HistoryRow.Direction.IN,
				asset, amount, null, new byte[32], null,
				EthJournal.Outcome.SUCCEEDED, BigInteger.TEN, BigInteger.TEN,
				EthPoisonGuard.Row.SHOWN, false, false, 0, confirming);
	}

	public static EthBalances balances(
			Map<WalletBalanceCache.Asset, BigInteger> amounts) {
		return new EthBalances(amounts, Collections.emptySet(), BigInteger.ONE,
				1L);
	}
}
