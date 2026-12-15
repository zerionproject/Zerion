package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthNonce {

	public static final long STUCK_AFTER_MS = 30L * 60L * 1000L;

	private EthNonce() {
	}

	public static final class Reading {

		public final List<BigInteger> pending;
		public final List<BigInteger> latest;

		public Reading(List<BigInteger> pending, List<BigInteger> latest) {
			if (pending.isEmpty() || pending.size() != latest.size()) {
				throw new IllegalArgumentException("reading");
			}
			for (int i = 0; i < pending.size(); i++) {
				if (pending.get(i).signum() < 0 || latest.get(i).signum() < 0) {
					throw new IllegalArgumentException("negative");
				}
			}
			this.pending = Collections.unmodifiableList(
					new ArrayList<>(pending));
			this.latest = Collections.unmodifiableList(
					new ArrayList<>(latest));
		}

		public BigInteger highestPending() {
			BigInteger out = BigInteger.ZERO;
			for (int i = 0; i < pending.size(); i++) {
				out = out.max(pending.get(i)).max(latest.get(i));
			}
			return out;
		}

		public BigInteger highestLatest() {
			BigInteger out = BigInteger.ZERO;
			for (BigInteger l : latest) out = out.max(l);
			return out;
		}

		public BigInteger lowestLatest() {
			BigInteger out = latest.get(0);
			for (BigInteger l : latest) out = out.min(l);
			return out;
		}
	}

	@Nullable
	public static BigInteger localFloor(Collection<BigInteger> unfinishedNonces) {
		BigInteger high = null;
		for (BigInteger n : unfinishedNonces) {
			if (n.signum() < 0) throw new IllegalArgumentException("negative");
			high = high == null ? n : high.max(n);
		}
		return high == null ? null : high.add(BigInteger.ONE);
	}

	public static BigInteger next(Reading reading,
			@Nullable BigInteger localFloor) {
		BigInteger n = reading.highestPending();
		if (localFloor != null) n = n.max(localFloor);
		if (n.compareTo(EthTx.MAX_NONCE) > 0) {
			throw new IllegalArgumentException("nonce range");
		}
		return n;
	}

	public static boolean previousStillPending(BigInteger next,
			Reading reading) {
		return next.compareTo(reading.highestLatest()) > 0;
	}

	public static boolean minedOrReplaced(BigInteger nonce, Reading reading) {
		return reading.highestLatest().compareTo(nonce) > 0;
	}

	public static boolean consumedOnAll(BigInteger nonce, Reading reading) {
		return reading.lowestLatest().compareTo(nonce) > 0;
	}

	public static boolean dropped(BigInteger nonce, Reading reading,
			boolean ourReceiptOnAnySource,
			boolean anyRecordWithNonceHasReceipt) {
		return consumedOnAll(nonce, reading) && !ourReceiptOnAnySource
				&& !anyRecordWithNonceHasReceipt;
	}

	public static boolean stuck(long sentAtMs, long nowMs,
			boolean receiptOnAnySource) {
		return !receiptOnAnySource && nowMs - sentAtMs >= STUCK_AFTER_MS;
	}

	public static boolean replaceable(boolean sentOrPossiblySent,
			boolean receiptOnAnySource, BigInteger nonce, Reading reading) {
		return sentOrPossiblySent && !receiptOnAnySource
				&& !minedOrReplaced(nonce, reading);
	}
}
