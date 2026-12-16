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
	public static final long FLOOR_RELEASE_AFTER_MS = 24L * 60L * 60L * 1000L;
	public static final int FOREIGN_SLACK = 2;

	public enum Inclusion { PENDING, CHECKING, CONSUMED }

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

		public BigInteger lowestPending() {
			BigInteger out = pending.get(0).max(latest.get(0));
			for (int i = 0; i < pending.size(); i++) {
				out = out.min(pending.get(i).max(latest.get(i)));
			}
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

	public static boolean plausible(Reading reading, int unconsumedOwn) {
		if (unconsumedOwn < 0) throw new IllegalArgumentException("count");
		BigInteger explained = BigInteger.valueOf((long) unconsumedOwn
				+ FOREIGN_SLACK);
		BigInteger lowLatest = reading.lowestLatest();
		if (reading.highestPending().compareTo(lowLatest.add(explained)) > 0) {
			return false;
		}
		if (reading.highestPending().subtract(reading.lowestPending())
				.compareTo(explained) > 0) {
			return false;
		}
		return reading.highestLatest().subtract(lowLatest)
				.compareTo(explained) <= 0;
	}

	public static boolean floorReleasable(BigInteger recordNonce,
			long signedAtMs, long nowMs, Reading reading) {
		return reading.highestLatest().compareTo(recordNonce) <= 0
				&& nowMs - signedAtMs >= FLOOR_RELEASE_AFTER_MS;
	}

	public static Inclusion inclusion(BigInteger nonce, Reading reading) {
		if (reading.lowestLatest().compareTo(nonce) > 0) {
			return Inclusion.CONSUMED;
		}
		if (reading.highestLatest().compareTo(nonce) > 0) {
			return Inclusion.CHECKING;
		}
		return Inclusion.PENDING;
	}

	public static boolean previousStillPending(BigInteger next,
			Reading reading) {
		return next.compareTo(reading.highestLatest()) > 0;
	}

	public static boolean minedOrReplaced(BigInteger nonce, Reading reading) {
		return consumedOnAll(nonce, reading);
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
			boolean agreedReceipt, BigInteger nonce, Reading reading) {
		return sentOrPossiblySent && !agreedReceipt
				&& !consumedOnAll(nonce, reading);
	}
}
