package com.professor.zerion.android.vault.ui;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
final class WalletTxOpenScreens {

	@Nullable
	private WalletTxDetailScreen details;
	@Nullable
	private WalletTxSentScreen sent;
	@Nullable
	private Runnable sentGone;

	@Nullable
	WalletTxDetailScreen details() {
		WalletTxDetailScreen screen = details;
		if (screen != null && !screen.isShowing()) {
			details = null;
			return null;
		}
		return screen;
	}

	@Nullable
	WalletTxDetailScreen showDetails(WalletTxDetailScreen next) {
		WalletTxDetailScreen old = details;
		details = next;
		if (old != null && old != next) old.close();
		return old;
	}

	void showSent(WalletTxSentScreen next, Runnable gone) {
		sent = next;
		sentGone = gone;
	}

	boolean closeUnlessLive(boolean live) {
		if (live) return false;
		closeAll();
		return true;
	}

	void closeAll() {
		WalletTxDetailScreen screen = details;
		details = null;
		if (screen != null) screen.close();
		WalletTxSentScreen result = sent;
		Runnable gone = sentGone;
		sent = null;
		sentGone = null;
		if (result != null && result.isShowing()) {
			result.close();
			if (gone != null) gone.run();
		}
	}

	void forget() {
		WalletTxDetailScreen screen = details;
		details = null;
		if (screen != null) screen.close();
		WalletTxSentScreen result = sent;
		sent = null;
		sentGone = null;
		if (result != null) result.close();
	}
}
