package com.professor.zerion.android.vault.wallet.btc;

import org.briarproject.nullsafety.NotNullByDefault;

import java.security.MessageDigest;

import javax.annotation.Nullable;

@NotNullByDefault
public final class SwapDepositGate<T> {

	public static final class Authorized<T> {
		public final BtcWallet.DepositPlan plan;
		public final T swap;

		Authorized(BtcWallet.DepositPlan plan, T swap) {
			this.plan = plan;
			this.swap = swap;
		}
	}

	@Nullable
	private BtcWallet.DepositPlan pending;
	@Nullable
	private T pendingSwap;
	@Nullable
	private String pendingWalletId;

	public synchronized void prepare(BtcWallet.DepositPlan plan, T swap,
			String walletId) {
		this.pending = plan;
		this.pendingSwap = swap;
		this.pendingWalletId = walletId;
	}

	public synchronized void clear() {
		this.pending = null;
		this.pendingSwap = null;
		this.pendingWalletId = null;
	}

	@Nullable
	public synchronized BtcWallet.DepositPlan pending() {
		return pending;
	}

	public synchronized Authorized<T> authorize(String reviewedFingerprint,
			byte[] reviewedSwapFingerprint, boolean authenticated,
			@Nullable String walletId) throws SendGate.AuthorizationException {
		BtcWallet.DepositPlan p = pending;
		T swap = pendingSwap;
		String owner = pendingWalletId;
		if (p == null || swap == null) {
			throw new SendGate.AuthorizationException(
					"no transaction to authorize");
		}
		if (owner == null || !owner.equals(walletId)) {
			clear();
			throw new SendGate.AuthorizationException(
					"the wallet changed; review again");
		}
		if (!p.fingerprint.equals(reviewedFingerprint)
				|| !MessageDigest.isEqual(p.swapFingerprint(),
				reviewedSwapFingerprint)) {
			clear();
			throw new SendGate.AuthorizationException(
					"the transaction changed; review again");
		}
		if (!authenticated) {
			throw new SendGate.AuthorizationException("authentication failed");
		}
		clear();
		return new Authorized<>(p, swap);
	}
}
