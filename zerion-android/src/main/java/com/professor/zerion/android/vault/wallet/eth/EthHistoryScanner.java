package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
			EthChainSource source, EthAddress own,
			List<EthTokens.Token> tokens) throws EthSourceException {
		return scan(history, journal, source, own, tokens,
				Collections.emptyList());
	}

	public static EthHistory scan(EthHistory history, EthJournal journal,
			EthChainSource source, EthAddress own, List<EthTokens.Token> tokens,
			List<EthTokens.Token> hidden) throws EthSourceException {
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
		BigInteger next = h.scannedTo == null ? start
				: h.scannedTo.add(BigInteger.ONE);
		for (EthTokens.Token t : hidden) {
			if (!tokens.contains(t)) h = h.markedBehind(t.asset, next);
		}
		for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
				: h.behind().entrySet()) {
			if (e.getValue().compareTo(start) < 0) {
				h = h.behindFrom(e.getKey(), start);
			}
		}
		int catchUp = CATCH_UP_CHUNKS;
		int budget = CHUNKS_PER_SCAN;
		for (EthTokens.Token t : tokens) {
			while (catchUp > 0) {
				BigInteger from = h.behind().get(t.asset);
				if (from == null) break;
				BigInteger scanned = h.scannedTo;
				if (scanned == null || from.compareTo(scanned) > 0) {
					h = h.caughtUp(t.asset);
					break;
				}
				BigInteger to = scanned.min(from.add(BigInteger.valueOf(range))
						.subtract(BigInteger.ONE));
				catchUp--;
				budget--;
				try {
					h = h.backfilled(t.asset, to, tokenEntries(journal, source,
							own, Collections.singletonList(t.contract), from, to));
				} catch (EthSourceException e) {
					if (e.reason() == EthSourceException.Reason.UNREACHABLE) {
						return h;
					}
					if (h.failures + 1 < MAX_RANGE_FAILURES) return h.failed();
					h = h.backfillGap(t.asset, from, to);
				}
			}
		}
		List<EthAddress> contracts = new ArrayList<>();
		for (EthTokens.Token t : tokens) {
			if (!h.behind().containsKey(t.asset)) contracts.add(t.contract);
		}
		for (int chunk = 0; chunk < budget; chunk++) {
			BigInteger from = h.scannedTo == null ? start
					: h.scannedTo.add(BigInteger.ONE);
			if (from.compareTo(safe) > 0) break;
			BigInteger to = safe.min(from.add(BigInteger.valueOf(range))
					.subtract(BigInteger.ONE));
			List<EthHistory.Entry> added;
			try {
				added = tokenEntries(journal, source, own, contracts, from, to);
			} catch (EthSourceException e) {
				if (e.reason() == EthSourceException.Reason.UNREACHABLE) {
					return h;
				}
				if (h.failures + 1 < MAX_RANGE_FAILURES) return h.failed();
				h = h.gap(from, to);
				continue;
			}
			h = h.advanced(to, added);
		}
		return ethIncoming(h, journal, source, own, safe);
	}

	public static List<EthHistory.Entry> recent(EthHistory history,
			EthJournal journal, EthChainSource source, EthAddress own,
			List<EthTokens.Token> tokens) {
		return recent(history, journal, source, own, tokens, true);
	}

	public static List<EthHistory.Entry> recent(EthHistory history,
			EthJournal journal, EthChainSource source, EthAddress own,
			List<EthTokens.Token> tokens, boolean eth) {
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
		if (!eth) return out;
		EthHistory.Entry seen = recentEth(history, journal, source, own, head);
		if (seen != null) out.add(seen);
		return out;
	}

	@Nullable
	private static EthHistory.Entry recentEth(EthHistory h, EthJournal journal,
			EthChainSource source, EthAddress own, BigInteger head) {
		BigInteger base = h.baselineBlock;
		BigInteger baseWei = h.baselineWei;
		if (base == null || baseWei == null || base.compareTo(head) >= 0
				|| head.subtract(base).compareTo(NEAR_HEAD.add(BigInteger.valueOf(
				EthPendingTracker.CONFIRMATIONS))) > 0
				|| journal.hasUnmined()) {
			return null;
		}
		for (EthJournal.Record r : journal.records()) {
			if (r.block != null && r.block.compareTo(base) > 0) return null;
		}
		try {
			BigInteger increase = source.balance(own, head).subtract(baseWei);
			if (increase.signum() <= 0) return null;
			return new EthHistory.Entry(EthHistory.Kind.ETH_IN,
					WalletBalanceCache.Asset.ETH, increase, null, null, -1,
					base.add(BigInteger.ONE), head);
		} catch (EthSourceException | RuntimeException e) {
			return null;
		}
	}

	private static List<EthHistory.Entry> tokenEntries(EthJournal journal,
			EthChainSource source, EthAddress own, List<EthAddress> contracts,
			BigInteger from, BigInteger to) throws EthSourceException {
		List<EthHistory.Entry> added = new ArrayList<>();
		if (contracts.isEmpty()) return added;
		for (EthChainSource.Log log : source.transferLogs(contracts, null,
				own, from, to)) {
			Parsed p = parse(log, contracts, from, to);
			if (!p.to.equals(own)) throw malformed();
			if (p.amount.signum() == 0 || p.from.equals(own)) continue;
			added.add(new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
					p.token.asset, p.amount, p.from, log.txHash,
					log.logIndex, log.blockNumber, log.blockNumber));
		}
		for (EthChainSource.Log log : source.transferLogs(contracts, own,
				null, from, to)) {
			Parsed p = parse(log, contracts, from, to);
			if (!p.from.equals(own)) throw malformed();
			if (p.amount.signum() == 0 || p.to.equals(own)) continue;
			if (journal.find(log.txHash) != null) continue;
			added.add(new EthHistory.Entry(
					EthHistory.Kind.TOKEN_OUT_OTHER, p.token.asset,
					p.amount, p.to, log.txHash, log.logIndex,
					log.blockNumber, log.blockNumber));
		}
		return added;
	}

	private static EthHistory ethIncoming(EthHistory h, EthJournal journal,
			EthChainSource source, EthAddress own, BigInteger safe) {
		BigInteger at = h.scannedTo;
		if (at == null || safe.subtract(at).compareTo(NEAR_HEAD) > 0) return h;
		if (journal.hasUnmined()) return h;
		BigInteger balance;
		try {
			balance = source.balance(own, at);
		} catch (EthSourceException | RuntimeException e) {
			return h;
		}
		BigInteger baseBlock = h.baselineBlock;
		BigInteger baseWei = h.baselineWei;
		if (baseBlock == null || baseWei == null
				|| at.compareTo(baseBlock) < 0) {
			return h.withBaseline(at, balance, new ArrayList<>());
		}
		if (at.equals(baseBlock)) return h;
		BigInteger spent = spentBetween(journal, baseBlock, at);
		if (spent == null) return h.withBaseline(at, balance, new ArrayList<>());
		List<EthHistory.Entry> added = new ArrayList<>();
		BigInteger increase = balance.subtract(baseWei).add(spent);
		if (increase.signum() > 0) {
			added.add(new EthHistory.Entry(EthHistory.Kind.ETH_IN,
					WalletBalanceCache.Asset.ETH, increase, null, null, -1,
					baseBlock.add(BigInteger.ONE), at));
		}
		return h.withBaseline(at, balance, added);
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
