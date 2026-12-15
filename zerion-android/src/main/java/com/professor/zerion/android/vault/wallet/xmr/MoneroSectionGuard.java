package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.wallet.WalletSessionGuard;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.concurrent.ThreadSafe;

@ThreadSafe
@NotNullByDefault
public final class MoneroSectionGuard {

	private static long openGeneration = -1;

	private MoneroSectionGuard() {
	}

	public static synchronized void open(long lockGeneration) {
		openGeneration = lockGeneration;
	}

	public static synchronized void close() {
		openGeneration = -1;
	}

	public static synchronized boolean valid(boolean vaultUnlocked,
			long currentGeneration) {
		return WalletSessionGuard.valid(vaultUnlocked, openGeneration >= 0,
				openGeneration, currentGeneration);
	}
}
