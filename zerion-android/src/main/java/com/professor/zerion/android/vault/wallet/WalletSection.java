package com.professor.zerion.android.vault.wallet;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.concurrent.ThreadSafe;

@ThreadSafe
@NotNullByDefault
public final class WalletSection {

	private long openGeneration = -1;
	private long resets = 0;

	public synchronized long resets() {
		return resets;
	}

	public synchronized boolean open(long ticketGeneration, long ticketResets,
			boolean vaultUnlocked, long currentGeneration) {
		if (!vaultUnlocked || ticketGeneration < 0
				|| currentGeneration != ticketGeneration
				|| resets != ticketResets) {
			return false;
		}
		openGeneration = ticketGeneration;
		return true;
	}

	public synchronized boolean close() {
		boolean wasOpen = openGeneration >= 0;
		openGeneration = -1;
		resets++;
		return wasOpen;
	}

	public synchronized boolean valid(boolean vaultUnlocked,
			long currentGeneration) {
		return WalletSessionGuard.valid(vaultUnlocked, openGeneration >= 0,
				openGeneration, currentGeneration);
	}
}
