package com.professor.zerion.android.vault.ui;

import androidx.annotation.Nullable;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class WalletOpenRequest {

	@Nullable
	private String walletId;
	private boolean prompted;
	private long ticket;

	void ask(String walletId, boolean prompted) {
		this.walletId = walletId;
		this.prompted = prompted;
		ticket = 0;
	}

	void submitted(long ticket) {
		if (walletId != null) this.ticket = ticket;
	}

	void drop() {
		walletId = null;
		prompted = false;
		ticket = 0;
	}

	boolean pending() {
		return walletId != null;
	}

	@Nullable
	String askedWithoutPrompt() {
		return prompted ? null : walletId;
	}

	boolean waitsFor(String walletId) {
		return walletId.equals(this.walletId) && ticket == 0;
	}

	boolean checking() {
		return walletId != null && ticket != 0;
	}

	boolean promptClosed(String walletId) {
		if (!prompted || !walletId.equals(this.walletId)) return false;
		boolean wasChecking = ticket != 0;
		drop();
		return wasChecking;
	}

	boolean earlier(@Nullable String openedId, long openedTicket) {
		return openedId != null && openedId.equals(walletId) && ticket != 0
				&& openedTicket != 0 && openedTicket < ticket;
	}

	boolean takes(@Nullable String openedId, long openedTicket,
			boolean walletKnown, boolean walletHasPassword,
			boolean promptShowing, boolean openNow) {
		String asked = walletId;
		boolean viaPrompt = prompted;
		long expected = ticket;
		drop();
		if (openedId == null || !openedId.equals(asked)) return false;
		if (expected == 0 || openedTicket != expected) return false;
		if (!walletKnown || !openNow) return false;
		if (walletHasPassword && !viaPrompt) return false;
		return !viaPrompt || promptShowing;
	}
}
