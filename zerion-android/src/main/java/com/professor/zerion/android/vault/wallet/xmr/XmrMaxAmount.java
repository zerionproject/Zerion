package com.professor.zerion.android.vault.wallet.xmr;

import androidx.annotation.Nullable;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Locale;
import java.util.function.BooleanSupplier;

@NotNullByDefault
public final class XmrMaxAmount {

	static final int MAX_ROUNDS = 6;
	static final long FIRST_FEE_ESTIMATE = 100_000_000L;

	public static final class NoFit extends Exception {
		@Nullable
		public final String walletError;

		NoFit(@Nullable String walletError) {
			super("no fit");
			this.walletError = walletError;
		}
	}

	private XmrMaxAmount() {
	}

	public static long fit(MoneroEngine.Session session, String destination,
			long capAtomic, int priority, long account)
			throws NoFit, XmrError.XmrException {
		return fit(session, destination, capAtomic, priority, account,
				() -> true);
	}

	public static long fit(MoneroEngine.Session session, String destination,
			long capAtomic, int priority, long account,
			BooleanSupplier keepGoing) throws NoFit, XmrError.XmrException {
		long unlocked = session.unlockedBalance(account);
		long budget = Math.min(unlocked, capAtomic);
		if (budget <= 0) throw new NoFit(null);
		long amount = budget - FIRST_FEE_ESTIMATE;
		long best = -1;
		long tooBig = budget;
		String lastError = null;
		for (int round = 0; round < MAX_ROUNDS; round++) {
			if (amount <= 0 || amount <= best || amount >= tooBig) break;
			if (!keepGoing.getAsBoolean()) break;
			MoneroEngine.Prepared p = session.prepareTrial(destination, amount,
					priority, account);
			if (p == null) {
				tooBig = amount;
				amount = best >= 0 ? between(best, tooBig)
						: budget - grow(budget - amount);
				continue;
			}
			long fee;
			try {
				if (p.status() != 0) {
					lastError = p.errorString();
					if (!shortOfFunds(lastError)) break;
					tooBig = amount;
					amount = best >= 0 ? between(best, tooBig)
							: budget - grow(budget - amount);
					continue;
				}
				fee = p.feeAtomic();
			} finally {
				p.close();
			}
			if (fee <= 0) break;
			if (XmrFeeCeiling.exceeded(fee, Math.max(0, budget - fee))) {
				throw new XmrError.XmrException(XmrError.FEE_TOO_HIGH);
			}
			if (fee <= budget - amount) {
				best = amount;
			} else {
				tooBig = amount;
			}
			amount = budget - fee;
			if (best >= 0 && amount >= tooBig) amount = between(best, tooBig);
		}
		if (best <= 0) throw new NoFit(lastError);
		return best;
	}

	private static long between(long fits, long tooBig) {
		return fits + (tooBig - fits) / 2;
	}

	static boolean shortOfFunds(@Nullable String walletError) {
		return walletError != null && walletError.toLowerCase(Locale.ROOT)
				.contains("not enough money");
	}

	private static long grow(long estimate) {
		return estimate > Long.MAX_VALUE / 2 ? Long.MAX_VALUE : estimate * 2;
	}
}
