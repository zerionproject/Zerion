package com.professor.zerion.android.vault.wallet.btc;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;

@NotNullByDefault
public final class PendingTx {

	public static final String BROADCASTING = "broadcasting";
	public static final String POSSIBLY_SENT = "possibly_sent";
	public static final String SENT = "sent";
	public static final String FAILED = "failed";
	public static final String SETTLED = "settled";

	public final String id;
	public final String txid;
	public final String rawHex;
	public final List<String> outpoints;
	public final String state;
	public final long createdAt;
	public final long netSat;
	public final boolean silent;
	public final List<String> inputScripts;
	public final int misses;
	public final long lastMissAt;
	public final int spendHeight;
	public final boolean abandoned;

	public PendingTx(String id, String txid, String rawHex,
			List<String> outpoints, String state, long createdAt, long netSat) {
		this(id, txid, rawHex, outpoints, state, createdAt, netSat, false,
				new ArrayList<>());
	}

	public PendingTx(String id, String txid, String rawHex,
			List<String> outpoints, String state, long createdAt, long netSat,
			boolean silent, List<String> inputScripts) {
		this(id, txid, rawHex, outpoints, state, createdAt, netSat, silent,
				inputScripts, 0, 0L, 0, false);
	}

	public PendingTx(String id, String txid, String rawHex,
			List<String> outpoints, String state, long createdAt, long netSat,
			boolean silent, List<String> inputScripts, int misses,
			long lastMissAt, int spendHeight, boolean abandoned) {
		this.id = id;
		this.txid = txid;
		this.rawHex = rawHex;
		this.outpoints = outpoints;
		this.state = state;
		this.createdAt = createdAt;
		this.netSat = netSat;
		this.silent = silent;
		this.inputScripts = inputScripts;
		this.misses = misses;
		this.lastMissAt = lastMissAt;
		this.spendHeight = spendHeight;
		this.abandoned = abandoned;
	}

	private PendingTx copy(String newState, int newMisses, long newLastMissAt,
			int newSpendHeight, boolean newAbandoned) {
		return new PendingTx(id, txid, rawHex, new ArrayList<>(outpoints),
				newState, createdAt, netSat, silent,
				new ArrayList<>(inputScripts), newMisses, newLastMissAt,
				newSpendHeight, newAbandoned);
	}

	public PendingTx withState(String newState) {
		return copy(newState, misses, lastMissAt, spendHeight, abandoned);
	}

	public PendingTx withMiss(long at) {
		return copy(state, misses + 1, at, spendHeight, abandoned);
	}

	public PendingTx withoutMisses() {
		return copy(state, 0, 0L, spendHeight, abandoned);
	}

	public PendingTx settledAt(int height) {
		return copy(SETTLED, 0, 0L, height, abandoned);
	}

	public PendingTx abandon() {
		return copy(FAILED, misses, lastMissAt, spendHeight, true);
	}

	public boolean isUnresolved() {
		return BROADCASTING.equals(state) || POSSIBLY_SENT.equals(state);
	}

	public boolean holdsCoins() {
		return !FAILED.equals(state) && !SETTLED.equals(state);
	}

	public boolean prunableAt(long cutoff) {
		return (SETTLED.equals(state) || FAILED.equals(state))
				&& createdAt < cutoff;
	}
}
