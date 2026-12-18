package com.professor.zerion.android.vault.ui;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@NotNullByDefault
final class WalletTxDates {

	static final WalletTxDates NONE = new WalletTxDates(
			Collections.emptyMap(), Collections.emptyMap(),
			Collections.emptySet(), Collections.emptySet());

	private final Map<Long, Long> blocks;
	private final Map<String, Long> seen;
	private final Set<Long> reading;
	private final Set<Long> failed;

	private WalletTxDates(Map<Long, Long> blocks, Map<String, Long> seen,
			Set<Long> reading, Set<Long> failed) {
		this.blocks = Collections.unmodifiableMap(new HashMap<>(blocks));
		this.seen = Collections.unmodifiableMap(new HashMap<>(seen));
		this.reading = Collections.unmodifiableSet(new HashSet<>(reading));
		this.failed = Collections.unmodifiableSet(new HashSet<>(failed));
	}

	long blockSeconds(long block) {
		Long t = blocks.get(block);
		return t == null ? 0L : t;
	}

	long firstSeenMs(String txid) {
		Long t = seen.get(txid);
		return t == null ? 0L : t;
	}

	boolean reading(long block) {
		return reading.contains(block);
	}

	boolean failed(long block) {
		return failed.contains(block);
	}

	static final class Tracker {

		private final Map<Long, Long> blocks = new HashMap<>();
		private final Map<String, Long> seen = new HashMap<>();
		private final Set<Long> reading = new HashSet<>();
		private final Set<Long> failed = new HashSet<>();
		private long generation;

		synchronized long generation() {
			return generation;
		}

		synchronized void reset() {
			generation++;
			blocks.clear();
			seen.clear();
			reading.clear();
			failed.clear();
		}

		synchronized boolean load(long at, Map<Long, Long> knownBlocks,
				Map<String, Long> knownSeen, Set<Long> listed) {
			if (at != generation) return false;
			blocks.keySet().retainAll(listed);
			blocks.putAll(knownBlocks);
			seen.clear();
			seen.putAll(knownSeen);
			failed.removeAll(blocks.keySet());
			return true;
		}

		synchronized boolean begin(long block) {
			if (block <= 0 || blocks.containsKey(block)
					|| reading.contains(block)) {
				return false;
			}
			failed.remove(block);
			reading.add(block);
			return true;
		}

		synchronized boolean done(long at, long block, long seconds) {
			if (at != generation) return false;
			reading.remove(block);
			if (seconds > 0) {
				blocks.put(block, seconds);
				failed.remove(block);
			} else {
				failed.add(block);
			}
			return true;
		}

		synchronized WalletTxDates snapshot() {
			return new WalletTxDates(blocks, seen, reading, failed);
		}
	}
}
