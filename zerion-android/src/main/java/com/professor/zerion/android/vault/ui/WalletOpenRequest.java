package com.professor.zerion.android.vault.ui;

import androidx.annotation.Nullable;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class WalletOpenRequest {

	@Nullable
	private String walletId;
	private boolean prompted;

	void ask(String walletId, boolean prompted) {
		this.walletId = walletId;
		this.prompted = prompted;
	}

	void drop() {
		walletId = null;
		prompted = false;
	}

	boolean pending() {
		return walletId != null;
	}

	boolean promptClosed(String walletId) {
		if (!prompted || !walletId.equals(this.walletId)) return false;
		drop();
		return true;
	}

	boolean takes(@Nullable String openedId, boolean walletKnown,
			boolean walletHasPassword, boolean promptShowing,
			boolean openNow) {
		String asked = walletId;
		boolean viaPrompt = prompted;
		drop();
		if (openedId == null || !openedId.equals(asked)) return false;
		if (!walletKnown || !openNow) return false;
		if (walletHasPassword && !viaPrompt) return false;
		return !viaPrompt || promptShowing;
	}
}
