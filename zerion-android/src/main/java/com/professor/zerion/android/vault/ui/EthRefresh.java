package com.professor.zerion.android.vault.ui;

import androidx.annotation.Nullable;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.function.LongSupplier;

@NotNullByDefault
final class EthRefresh {

	static final long ASK_AGAIN_MS = 10_000L;

	interface Poller {

		boolean refreshNow(String walletId);

		boolean refreshIfStale(String walletId);

		void start(String walletId, EthWalletManager.Listener listener)
				throws EthWalletException;

		void stop();
	}

	static final class Status {

		static final Status IDLE = new Status(false, false);

		final boolean updating;
		final boolean failed;

		Status(boolean updating, boolean failed) {
			this.updating = updating;
			this.failed = failed;
		}

		@Override
		public boolean equals(@Nullable Object o) {
			if (!(o instanceof Status)) return false;
			Status s = (Status) o;
			return s.updating == updating && s.failed == failed;
		}

		@Override
		public int hashCode() {
			return (updating ? 2 : 0) + (failed ? 1 : 0);
		}
	}

	static Poller of(EthWalletManager manager) {
		return new Poller() {
			@Override
			public boolean refreshNow(String walletId) {
				return manager.refreshNow(walletId);
			}

			@Override
			public boolean refreshIfStale(String walletId) {
				return manager.refreshIfStale(walletId);
			}

			@Override
			public void start(String walletId,
					EthWalletManager.Listener listener)
					throws EthWalletException {
				manager.startPolling(walletId, listener);
			}

			@Override
			public void stop() {
				manager.stopPolling();
			}
		};
	}

	static boolean verified(@Nullable EthBalances b) {
		return b != null && b.isConfirmed(WalletBalanceCache.Asset.ETH);
	}

	private final LongSupplier elapsed;
	private boolean asked;
	private long askedAt;
	private boolean active;
	private boolean verified;
	private boolean failed;
	private int reads;

	EthRefresh(LongSupplier elapsed) {
		this.elapsed = elapsed;
	}

	synchronized boolean begin() {
		long now = elapsed.getAsLong();
		if (active) return false;
		if (asked && now >= askedAt && now - askedAt < ASK_AGAIN_MS) {
			return false;
		}
		asked = true;
		askedAt = now;
		return true;
	}

	synchronized void refused() {
		asked = false;
		if (!active) failed = true;
	}

	synchronized void started() {
		active = true;
		asked = false;
		verified = false;
	}

	synchronized void polled(EthBalances b) {
		if (verified(b)) {
			if (active) verified = true;
			failed = false;
		}
	}

	synchronized void finished() {
		if (!active) return;
		active = false;
		asked = false;
		failed = !verified;
	}

	synchronized void ended(EthWalletManager.Outcome outcome) {
		active = false;
		if (outcome == EthWalletManager.Outcome.POSTPONED) {
			asked = true;
			askedAt = elapsed.getAsLong();
			failed = false;
			return;
		}
		asked = false;
		failed = outcome == EthWalletManager.Outcome.FAILED;
	}

	synchronized boolean expire() {
		long now = elapsed.getAsLong();
		if (!asked || active) return false;
		if (now >= askedAt && now - askedAt < ASK_AGAIN_MS) return false;
		asked = false;
		return true;
	}

	synchronized void reading() {
		reads++;
	}

	synchronized void read(@Nullable EthBalances b) {
		if (reads > 0) reads--;
		if (!active && !asked && reads == 0) failed = !verified(b);
	}

	synchronized void paused() {
		active = false;
		asked = false;
	}

	synchronized void forget() {
		active = false;
		asked = false;
		verified = false;
		failed = false;
		reads = 0;
	}

	synchronized Status status() {
		boolean updating = active || asked || reads > 0;
		return new Status(updating, failed && !updating);
	}
}
