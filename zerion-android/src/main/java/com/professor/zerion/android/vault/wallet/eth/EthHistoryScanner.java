package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthHistoryScanner {

	public static final int CHUNKS_PER_SCAN = 20;
	public static final int CATCH_UP_CHUNKS = CHUNKS_PER_SCAN / 2;
	public static final int MAX_RANGE_FAILURES = 5;
	public static final BigInteger NEAR_HEAD = BigInteger.valueOf(64);
	public static final int MAX_LOG_RANGE = 10_000;

	private EthHistoryScanner() {
	}

	public static EthHistory scan(EthHistory history, EthJournal journal,
			EthChainSource source, EthAddress own, List<EthTokens.Token> tokens,
			List<EthTokens.Token> hidden) throws EthSourceException {
		return scan(history, journal, source, own, tokens, hidden,
				Collections.emptyList());
	}

	public static EthHistory scan(EthHistory history, EthJournal journal,
			EthChainSource source, EthAddress own, List<EthTokens.Token> tokens,
			List<EthTokens.Token> hidden, List<EthTokens.Token> unanswered)
			throws EthSourceException {
		BigInteger head = source.head();
		BigInteger safe = head.subtract(
				BigInteger.valueOf(EthPendingTracker.CONFIRMATIONS));
		if (safe.signum() < 0) return history;
		int range = source.maxLogRange();
		if (range < 1 || range > MAX_LOG_RANGE) throw malformed();
		EthHistory h = history.startBlock == null ? history.withStart(safe)
				: history;
		BigInteger start = h.startBlock;
		if (start == null) throw malformed();
		boolean based = h.baselineBlock != null;
		if (!based) h = firstBaseline(h, source, own, safe);
		BigInteger next = h.scannedTo == null ? start
				: h.scannedTo.add(BigInteger.ONE);
		for (EthTokens.Token t : EthTokens.enabled()) {
			if (t.addedLater) h = h.unreadFrom(t.asset, start);
		}
		for (EthTokens.Token t : hidden) {
			if (!tokens.contains(t)) h = h.markedBehind(t.asset, next);
		}
		for (EthTokens.Token t : unanswered) {
			if (!tokens.contains(t) && !hidden.contains(t)) {
				h = h.waiting(t.asset, next);
			}
		}
		for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
				: h.behind().entrySet()) {
			if (e.getValue().compareTo(start) < 0) {
				h = h.behindFrom(e.getKey(), start);
			}
		}
		Logs logs = new Logs(h);
		readLogs(logs, journal, source, own, tokens, start, safe, range);
		h = logs.h;
		return based && logs.reachable
				? ethIncoming(h, journal, source, own, safe) : h;
	}

	private static final class Logs {

		EthHistory h;
		boolean reachable = true;

		Logs(EthHistory h) {
			this.h = h;
		}

		boolean stopped(EthSourceException e) {
			if (e.reason() == EthSourceException.Reason.UNREACHABLE) {
				reachable = false;
				return true;
			}
			if (h.failures + 1 < MAX_RANGE_FAILURES) {
				h = h.failed();
				return true;
			}
			return false;
		}
	}

	private static void readLogs(Logs logs, EthJournal journal,
			EthChainSource source, EthAddress own, List<EthTokens.Token> tokens,
			BigInteger start, BigInteger safe, int range) {
		int catchUp = CATCH_UP_CHUNKS;
		int budget = CHUNKS_PER_SCAN;
		for (EthTokens.Token t : tokens) {
			while (catchUp > 0) {
				BigInteger from = logs.h.behind().get(t.asset);
				if (from == null) break;
				BigInteger scanned = logs.h.scannedTo;
				if (scanned == null || from.compareTo(scanned) > 0) {
					logs.h = logs.h.caughtUp(t.asset);
					break;
				}
				BigInteger to = scanned.min(from.add(BigInteger.valueOf(range))
						.subtract(BigInteger.ONE));
				catchUp--;
				budget--;
				try {
					Found found = tokenEntries(logs.h, journal, source, own,
							Collections.singletonList(t.contract), from, to);
					logs.h = logs.h.backfilled(t.asset, to, found.added,
							found.moved.get(t.asset));
				} catch (EthSourceException e) {
					if (logs.stopped(e)) return;
					logs.h = logs.h.backfillGap(t.asset, from, to);
				}
			}
		}
		List<EthAddress> contracts = new ArrayList<>();
		List<WalletBalanceCache.Asset> read = new ArrayList<>();
		for (EthTokens.Token t : tokens) {
			if (!logs.h.behind().containsKey(t.asset)) {
				contracts.add(t.contract);
				read.add(t.asset);
			}
		}
		for (int chunk = 0; chunk < budget; chunk++) {
			BigInteger from = logs.h.scannedTo == null ? start
					: logs.h.scannedTo.add(BigInteger.ONE);
			if (from.compareTo(safe) > 0) break;
			BigInteger to = safe.min(from.add(BigInteger.valueOf(range))
					.subtract(BigInteger.ONE));
			Found found;
			try {
				found = tokenEntries(logs.h, journal, source, own, contracts,
						from, to);
			} catch (EthSourceException e) {
				if (logs.stopped(e)) return;
				logs.h = logs.h.gap(from, to, read);
				continue;
			}
			logs.h = logs.h.advanced(to, found.added, found.moved);
		}
	}

	private static EthHistory firstBaseline(EthHistory h,
			EthChainSource source, EthAddress own, BigInteger safe) {
		try {
			return h.settledEth(safe, source.balance(own, safe),
					BigInteger.ZERO);
		} catch (EthSourceException | RuntimeException e) {
			return h;
		}
	}

	public static List<EthHistory.Entry> recent(EthChainSource source,
			EthAddress own, List<EthTokens.Token> tokens) {
		List<EthHistory.Entry> out = new ArrayList<>();
		BigInteger head;
		try {
			head = source.head();
		} catch (EthSourceException | RuntimeException e) {
			return out;
		}
		BigInteger safe = head.subtract(
				BigInteger.valueOf(EthPendingTracker.CONFIRMATIONS));
		if (safe.signum() < 0) return out;
		BigInteger from = safe.add(BigInteger.ONE);
		List<EthAddress> contracts = new ArrayList<>();
		for (EthTokens.Token t : tokens) contracts.add(t.contract);
		int range = source.maxLogRange();
		if (!contracts.isEmpty() && range >= 1
				&& head.subtract(from).compareTo(BigInteger.valueOf(range)) < 0) {
			try {
				for (EthChainSource.Log log : source.transferLogs(contracts,
						null, own, from, head)) {
					Parsed p = parse(log, contracts, from, head);
					if (!p.to.equals(own)) throw malformed();
					if (p.amount.signum() == 0 || p.from.equals(own)) continue;
					out.add(new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
							p.token.asset, p.amount, p.from, log.txHash,
							log.logIndex, log.blockNumber, log.blockNumber));
				}
			} catch (EthSourceException | RuntimeException e) {
				out.clear();
			}
		}
		return out;
	}

	private interface LogRead {
		List<EthChainSource.Log> read() throws EthSourceException;
	}

	private static final class Asked {

		@Nullable
		private volatile List<EthChainSource.Log> logs;
		@Nullable
		private volatile EthSourceException failure;
		@Nullable
		private volatile RuntimeException broken;

		void read(LogRead from) {
			try {
				logs = from.read();
			} catch (EthSourceException e) {
				failure = e;
			} catch (RuntimeException e) {
				broken = e;
			}
		}

		boolean failed() {
			return failure != null || broken != null;
		}

		List<EthChainSource.Log> logs() throws EthSourceException {
			EthSourceException f = failure;
			if (f != null) throw f;
			RuntimeException b = broken;
			if (b != null) throw b;
			List<EthChainSource.Log> l = logs;
			if (l == null) {
				throw new EthSourceException(
						EthSourceException.Reason.UNREACHABLE);
			}
			return l;
		}
	}

	private static final class Found {

		final List<EthHistory.Entry> added = new ArrayList<>();
		final Map<WalletBalanceCache.Asset, EthHistory.Flow> moved =
				new EnumMap<>(WalletBalanceCache.Asset.class);

		void move(EthHistory h, Parsed p, BigInteger block, boolean in) {
			EthHistory.Reading ref = h.refs().get(p.token.asset);
			if (ref == null || block.compareTo(ref.block) <= 0) return;
			EthHistory.Flow known = moved.get(p.token.asset);
			if (known == null) known = EthHistory.Flow.NONE;
			BigInteger more = in ? known.in.add(p.amount) : known.in;
			BigInteger less = in ? known.out : known.out.add(p.amount);
			moved.put(p.token.asset, new EthHistory.Flow(more, less));
		}
	}

	private static Found tokenEntries(EthHistory h, EthJournal journal,
			EthChainSource source, EthAddress own, List<EthAddress> contracts,
			BigInteger from, BigInteger to) throws EthSourceException {
		Found found = new Found();
		if (contracts.isEmpty()) return found;
		Asked in = new Asked();
		Asked out = new Asked();
		source.together(Arrays.asList(
				() -> in.read(() -> source.transferLogs(contracts, null, own,
						from, to)),
				() -> {
					if (!in.failed()) {
						out.read(() -> source.transferLogs(contracts, own,
								null, from, to));
					}
				}));
		try {
			for (EthChainSource.Log log : in.logs()) {
				Parsed p = parse(log, contracts, from, to);
				if (!p.to.equals(own)) throw malformed();
				if (p.amount.signum() == 0 || p.from.equals(own)) continue;
				found.move(h, p, log.blockNumber, true);
				found.added.add(new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
						p.token.asset, p.amount, p.from, log.txHash,
						log.logIndex, log.blockNumber, log.blockNumber));
			}
			for (EthChainSource.Log log : out.logs()) {
				Parsed p = parse(log, contracts, from, to);
				if (!p.from.equals(own)) throw malformed();
				if (p.amount.signum() == 0 || p.to.equals(own)) continue;
				found.move(h, p, log.blockNumber, false);
				if (journal.find(log.txHash) != null) continue;
				found.added.add(new EthHistory.Entry(
						EthHistory.Kind.TOKEN_OUT_OTHER, p.token.asset,
						p.amount, p.to, log.txHash, log.logIndex,
						log.blockNumber, log.blockNumber));
			}
		} catch (IllegalArgumentException e) {
			throw malformed();
		}
		return found;
	}

	private static EthHistory ethIncoming(EthHistory h, EthJournal journal,
			EthChainSource source, EthAddress own, BigInteger safe) {
		BigInteger baseBlock = h.baselineBlock;
		BigInteger baseWei = h.baselineWei;
		if (baseBlock == null || baseWei == null) return h;
		BigInteger scanned = h.scannedTo;
		boolean near = scanned != null
				&& safe.subtract(scanned).compareTo(NEAR_HEAD) <= 0;
		BigInteger at = near ? scanned : safe;
		if (at.compareTo(baseBlock) <= 0) return h;
		if (journal.hasUnmined()) return h;
		for (EthJournal.Record r : journal.records()) {
			if (r.state == EthJournal.State.INCLUDED && r.block != null
					&& r.block.compareTo(at) <= 0) {
				return h;
			}
		}
		BigInteger balance;
		try {
			balance = source.balance(own, at);
		} catch (EthSourceException | RuntimeException e) {
			return h;
		}
		BigInteger spent = spentBetween(journal, baseBlock, at);
		if (spent == null) return h.settledEth(at, balance, BigInteger.ZERO);
		BigInteger increase = balance.subtract(baseWei).add(spent);
		if (increase.bitLength() > 256) increase = BigInteger.ZERO;
		return h.settledEth(at, balance, increase);
	}

	@Nullable
	static BigInteger spentBetween(EthJournal journal, BigInteger after,
			BigInteger upTo) {
		BigInteger spent = BigInteger.ZERO;
		for (EthJournal.Record r : journal.records()) {
			if (!r.state.included() || r.block == null) continue;
			if (r.block.compareTo(after) <= 0 || r.block.compareTo(upTo) > 0) {
				continue;
			}
			if (r.feePaid == null) return null;
			BigInteger value = r.outcome == EthJournal.Outcome.FAILED
					? BigInteger.ZERO : r.value;
			spent = spent.add(value).add(r.feePaid);
		}
		return spent;
	}

	private static final class Parsed {

		final EthTokens.Token token;
		final EthAddress from;
		final EthAddress to;
		final BigInteger amount;

		Parsed(EthTokens.Token token, EthAddress from, EthAddress to,
				BigInteger amount) {
			this.token = token;
			this.from = from;
			this.to = to;
			this.amount = amount;
		}
	}

	private static Parsed parse(EthChainSource.Log log,
			List<EthAddress> contracts, BigInteger from, BigInteger to)
			throws EthSourceException {
		if (!contracts.contains(log.address)) throw malformed();
		EthTokens.Token token = EthTokens.byContract(log.address);
		if (token == null) throw malformed();
		if (log.blockNumber.compareTo(from) < 0
				|| log.blockNumber.compareTo(to) > 0) {
			throw malformed();
		}
		if (log.topics.size() != 3) throw malformed();
		if (!Arrays.equals(log.topics.get(0), EthTokens.transferTopic())) {
			throw malformed();
		}
		try {
			EthAddress sender = topicAddress(log.topics.get(1));
			EthAddress recipient = topicAddress(log.topics.get(2));
			BigInteger amount = Abi.decodeUint256(log.data);
			return new Parsed(token, sender, recipient, amount);
		} catch (EthDecodeException e) {
			throw malformed();
		}
	}

	static EthAddress topicAddress(byte[] topic) throws EthDecodeException {
		return Abi.decodeAddress(topic);
	}

	private static EthSourceException malformed() {
		return new EthSourceException(EthSourceException.Reason.MALFORMED);
	}
}
