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
	public final long firstSeenAt;
	public final long firstMissAt;
	public final String broadcastHost;
	public final long amountSat;
	public final long feeSat;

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
		this(id, txid, rawHex, outpoints, state, createdAt, netSat, silent,
				inputScripts, misses, lastMissAt, spendHeight, abandoned, 0L,
				misses > 0 ? lastMissAt : 0L);
	}

	public PendingTx(String id, String txid, String rawHex,
			List<String> outpoints, String state, long createdAt, long netSat,
			boolean silent, List<String> inputScripts, int misses,
			long lastMissAt, int spendHeight, boolean abandoned,
			long firstSeenAt, long firstMissAt) {
		this(id, txid, rawHex, outpoints, state, createdAt, netSat, silent,
				inputScripts, misses, lastMissAt, spendHeight, abandoned,
				firstSeenAt, firstMissAt, "");
	}

	public PendingTx(String id, String txid, String rawHex,
			List<String> outpoints, String state, long createdAt, long netSat,
			boolean silent, List<String> inputScripts, int misses,
			long lastMissAt, int spendHeight, boolean abandoned,
			long firstSeenAt, long firstMissAt, String broadcastHost) {
		this(id, txid, rawHex, outpoints, state, createdAt, netSat, silent,
				inputScripts, misses, lastMissAt, spendHeight, abandoned,
				firstSeenAt, firstMissAt, broadcastHost, -1L, -1L);
	}

	public PendingTx(String id, String txid, String rawHex,
			List<String> outpoints, String state, long createdAt, long netSat,
			boolean silent, List<String> inputScripts, int misses,
			long lastMissAt, int spendHeight, boolean abandoned,
			long firstSeenAt, long firstMissAt, String broadcastHost,
			long amountSat, long feeSat) {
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
		this.firstSeenAt = firstSeenAt;
		this.firstMissAt = firstMissAt;
		this.broadcastHost = broadcastHost;
		boolean recorded = amountSat >= 0 && feeSat >= 0;
		this.amountSat = recorded ? amountSat : -1L;
		this.feeSat = recorded ? feeSat : -1L;
	}

	private PendingTx copy(String newState, int newMisses, long newFirstMissAt,
			long newLastMissAt, int newSpendHeight, boolean newAbandoned,
			long newFirstSeenAt) {
		return new PendingTx(id, txid, rawHex, new ArrayList<>(outpoints),
				newState, createdAt, netSat, silent,
				new ArrayList<>(inputScripts), newMisses, newLastMissAt,
				newSpendHeight, newAbandoned, newFirstSeenAt, newFirstMissAt,
				broadcastHost, amountSat, feeSat);
	}

	public PendingTx withHost(String host) {
		return new PendingTx(id, txid, rawHex, new ArrayList<>(outpoints),
				state, createdAt, netSat, silent, new ArrayList<>(inputScripts),
				misses, lastMissAt, spendHeight, abandoned, firstSeenAt,
				firstMissAt, host, amountSat, feeSat);
	}

	public PendingTx paying(long amount, long fee) {
		return new PendingTx(id, txid, rawHex, new ArrayList<>(outpoints),
				state, createdAt, netSat, silent, new ArrayList<>(inputScripts),
				misses, lastMissAt, spendHeight, abandoned, firstSeenAt,
				firstMissAt, broadcastHost, amount, fee);
	}

	public boolean paymentRecorded() {
		return amountSat >= 0 && feeSat >= 0;
	}

	public PendingTx withState(String newState) {
		return copy(newState, misses, firstMissAt, lastMissAt, spendHeight,
				abandoned, firstSeenAt);
	}

	public PendingTx withMiss(long at) {
		return copy(state, misses + 1, misses == 0 ? at : firstMissAt, at,
				spendHeight, abandoned, firstSeenAt);
	}

	public PendingTx withoutMisses() {
		return copy(state, 0, 0L, 0L, spendHeight, abandoned, firstSeenAt);
	}

	public PendingTx observedAt(long at) {
		return copy(state, 0, 0L, 0L, spendHeight, abandoned, at);
	}

	public PendingTx settledAt(int height) {
		return copy(SETTLED, 0, 0L, 0L, height, abandoned, firstSeenAt);
	}

	public PendingTx abandon() {
		return copy(FAILED, misses, firstMissAt, lastMissAt, spendHeight, true,
				firstSeenAt);
	}

	public boolean isUnconfirmed() {
		return BROADCASTING.equals(state) || POSSIBLY_SENT.equals(state)
				|| SENT.equals(state);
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
