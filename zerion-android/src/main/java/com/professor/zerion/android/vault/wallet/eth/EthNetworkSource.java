package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.TorHttp;
import com.professor.zerion.android.vault.wallet.btc.TorJsonClient;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthNetworkSource implements EthChainSource {

	static final int PLAN_ATTEMPTS = 3;
	static final int MAX_REPLANS = 2;
	static final long SMALL_BUDGET_MS = 30_000;
	static final long LARGE_BUDGET_MS = 60_000;
	static final long SEND_BUDGET_MS = 60_000;
	static final long SEND_CHECK_FRESH_MS = 120_000;
	static final long STANDBY_LOOK_MS = 30_000;
	private static final int MAX_BLOCK_BITS = 62;

	public interface HttpGet {
		@Nullable
		String get(String url, String isolationTag);
	}

	private static final class Ready {

		final EthCrossCheck check;
		final EthEndpointConfig.ReadPlan plan;
		final EthEndpointConfig.Health health;

		Ready(EthCrossCheck check, EthEndpointConfig.ReadPlan plan,
				EthEndpointConfig.Health health) {
			this.check = check;
			this.plan = plan;
			this.health = health;
		}
	}

	private interface Attempt<T> {
		@Nullable
		T ask(Ready r, EthCrossCheck check) throws EthSourceException;
	}

	private static final class Found {

		@Nullable
		final Receipt receipt;

		Found(@Nullable Receipt receipt) {
			this.receipt = receipt;
		}
	}

	private static final class Chunk {

		final long to;
		final List<EthRpc.Log> logs;

		Chunk(long to, List<EthRpc.Log> logs) {
			this.to = to;
			this.logs = logs;
		}
	}

	private final String walletId;
	private final Supplier<EthEndpointConfig> config;
	private final Supplier<EthEndpointConfig.Health> health;
	private final EthRpc.Transport reads;
	private final EthRpc.SendTransport sends;
	private final EthFeeGuard feeGuard;
	private final EthTogether.Runner runner;
	private final EthTogether.Later later;
	private final Supplier<List<EthEndpoint>> keptApart;
	@Nullable
	private EthCrossCheck cached;
	@Nullable
	private EthEndpointConfig.Health cachedHealth;
	private List<String> cachedIds = Collections.emptyList();
	private boolean cachedTrusted;
	@Nullable
	private EthEndpointConfig.Health lookedFor;
	private long lookedAt;
	@Nullable
	private volatile Ready noncesFrom;

	public EthNetworkSource(String walletId,
			Supplier<EthEndpointConfig> config,
			Supplier<EthEndpointConfig.Health> health,
			EthRpc.Transport reads, EthRpc.SendTransport sends,
			EthFeeGuard feeGuard) {
		this(walletId, config, health, reads, sends, feeGuard,
				EthTogether.INLINE);
	}

	public EthNetworkSource(String walletId,
			Supplier<EthEndpointConfig> config,
			Supplier<EthEndpointConfig.Health> health,
			EthRpc.Transport reads, EthRpc.SendTransport sends,
			EthFeeGuard feeGuard, EthTogether.Runner runner) {
		this(walletId, config, health, reads, sends, feeGuard, runner,
				EthTogether.NOT_LATER, Collections::emptyList);
	}

	public EthNetworkSource(String walletId,
			Supplier<EthEndpointConfig> config,
			Supplier<EthEndpointConfig.Health> health,
			EthRpc.Transport reads, EthRpc.SendTransport sends,
			EthFeeGuard feeGuard, EthTogether.Runner runner,
			EthTogether.Later later,
			Supplier<List<EthEndpoint>> keptApart) {
		if (walletId.isEmpty()) throw new IllegalArgumentException("wallet");
		this.walletId = walletId;
		this.config = config;
		this.health = health;
		this.reads = reads;
		this.sends = sends;
		this.feeGuard = feeGuard;
		this.runner = EthStop.carrying(runner);
		this.later = later;
		this.keptApart = keptApart;
	}

	public static HttpGet torGet(IntSupplier socksPort) {
		return (url, tag) -> TorHttp.get(url, socksPort.getAsInt(), tag);
	}

	public static EthPrice.Fetcher priceFetcher(String walletId, HttpGet get) {
		String tag = EthTorIsolation.price(walletId);
		return url -> url.startsWith(EthPrice.BASE_URL) ? get.get(url, tag)
				: null;
	}

	@Override
	public BigInteger chainId() throws EthSourceException {
		ready(health.get().now() + SMALL_BUDGET_MS);
		return BigInteger.valueOf(EthTx.MAINNET_CHAIN_ID);
	}

	@Override
	public BigInteger head() throws EthSourceException {
		return failover(SMALL_BUDGET_MS, (r, c) -> {
			EthCrossCheck.Head h = pick(c.heads());
			return h == null ? null : BigInteger.valueOf(h.low);
		});
	}

	@Override
	public BigInteger finalizedBlock() throws EthSourceException {
		return failover(SMALL_BUDGET_MS, (r, c) -> {
			Long low = pick(c.finalizedBlock());
			return low == null ? null : BigInteger.valueOf(low);
		});
	}

	@Override
	public BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException {
		long at = block(block);
		return failover(SMALL_BUDGET_MS, (r, c) -> pick(c.balance(owner, at)));
	}

	@Override
	public byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException {
		Long fixed = block == null ? null : block(block);
		return failover(SMALL_BUDGET_MS, (r, c) -> {
			Long at = fixed != null ? fixed : low(c);
			if (at == null) return null;
			byte[] v = pick(c.call(null, to, data, EthRpc.Block.number(at)));
			return v == null ? null : v.clone();
		});
	}

	@Override
	public byte[] code(EthAddress address) throws EthSourceException {
		return failover(SMALL_BUDGET_MS, (r, c) -> {
			Long at = low(c);
			if (at == null) return null;
			byte[] v = pick(c.code(address, EthRpc.Block.number(at)));
			return v == null ? null : v.clone();
		});
	}

	@Override
	public List<Answer> readAll(List<Query> queries) {
		int n = queries.size();
		AtomicReferenceArray<Answer> got = new AtomicReferenceArray<>(n);
		List<Integer> open = new ArrayList<>();
		for (int i = 0; i < n; i++) open.add(i);
		long deadline = health.get().now() + SMALL_BUDGET_MS;
		for (int replans = 0; !open.isEmpty(); replans++) {
			Ready r;
			try {
				r = ready(deadline);
			} catch (EthSourceException e) {
				for (int i : open) got.set(i, Answer.failed(e));
				break;
			}
			long before = r.health.failureCount();
			EthCrossCheck check = r.check.within(deadline);
			for (int from = 0; from < open.size();
					from += EthTogether.MAX_QUESTIONS) {
				int to = Math.min(open.size(),
						from + EthTogether.MAX_QUESTIONS);
				List<Runnable> tasks = new ArrayList<>();
				for (int i = from; i < to; i++) {
					int at = open.get(i);
					Query q = queries.get(at);
					tasks.add(() -> got.set(at, answer(check, q)));
				}
				runner.run(tasks);
			}
			List<Integer> again = new ArrayList<>();
			boolean differed = false;
			for (int i : open) {
				Answer a = got.get(i);
				EthSourceException f = a == null ? null : a.failure();
				if (a == null || (f != null && f.reason()
						== EthSourceException.Reason.UNREACHABLE)) {
					again.add(i);
				}
				if (f != null && f.reason()
						== EthSourceException.Reason.DISAGREE) {
					differed = true;
				}
			}
			boolean last = replans >= MAX_REPLANS
					|| r.health.now() >= deadline
					|| (r.health.failureCount() == before
					&& r.check.chainVerified());
			if (differed) disagreed(r);
			if (last) break;
			open = again;
		}
		List<Answer> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			Answer a = got.get(i);
			out.add(a != null ? a
					: Answer.failed(fail(EthSourceException.Reason.UNREACHABLE)));
		}
		return out;
	}

	private static Answer answer(EthCrossCheck check, Query q) {
		try {
			long at = block(q.block);
			switch (q.kind) {
				case BALANCE:
					return Answer.number(value(check.balance(q.target, at)));
				case CALL:
					EthCrossCheck.Outcome<byte[]> called = check.call(null,
							q.target, q.data(), EthRpc.Block.number(at));
					if (called.status == EthCrossCheck.Status.REVERTED) {
						return Answer.failed(fail(
								EthSourceException.Reason.REVERTED));
					}
					return Answer.bytes(value(called));
				default:
					return Answer.bytes(value(check.code(q.target,
							EthRpc.Block.number(at))));
			}
		} catch (EthSourceException e) {
			return Answer.failed(e);
		} catch (RuntimeException e) {
			return Answer.failed(fail(EthSourceException.Reason.MALFORMED));
		}
	}

	@Override
	public Nonces nonces(EthAddress owner, int unconsumedOwn)
			throws EthSourceException {
		if (unconsumedOwn < 0) throw fail(EthSourceException.Reason.MALFORMED);
		EthNonce.Reading reading = failover(SMALL_BUDGET_MS, (r, c) -> {
			EthNonce.Reading read = pick(c.nonces(owner, unconsumedOwn));
			if (read != null) noncesFrom = r;
			return read;
		});
		try {
			return new Nonces(reading.highestPending(),
					reading.lowestPending(), reading.lowestLatest(),
					reading.highestLatest());
		} catch (IllegalArgumentException e) {
			throw fail(EthSourceException.Reason.MALFORMED);
		}
	}

	@Override
	public void noncesDiffered() {
		Ready r = noncesFrom;
		if (r != null) disagreed(r);
	}

	@Override
	public Fees fees() throws EthSourceException {
		return failover(SMALL_BUDGET_MS, (r, c) -> {
			Long low = low(c);
			if (low == null) return null;
			EthCrossCheck.Outcome<EthRpc.FeeHistory> histories =
					c.feeHistories(low);
			if (histories.status == EthCrossCheck.Status.UNAVAILABLE) {
				return null;
			}
			if (histories.status != EthCrossCheck.Status.AGREED
					&& histories.status != EthCrossCheck.Status.DISAGREE) {
				throw failFor(histories.status);
			}
			EthFeeGuard.Estimate e = feeGuard.estimate(histories.perSource,
					c.trustedAlone());
			if (e == null) throw fail(EthSourceException.Reason.DISAGREE);
			try {
				return new Fees(e.baseFee, e.tipNormal, e.tipFast, e.disagree);
			} catch (IllegalArgumentException ex) {
				throw fail(EthSourceException.Reason.MALFORMED);
			}
		});
	}

	@Override
	public BigInteger simulate(EthAddress from, EthAddress to,
			BigInteger value, byte[] data) throws EthSourceException {
		return failover(SMALL_BUDGET_MS, (r, c) -> {
			EthCrossCheck.Simulation s = c.simulate(from, to, value, data);
			switch (s.status) {
				case OK:
					if (s.estimates.isEmpty()) {
						throw fail(EthSourceException.Reason.MALFORMED);
					}
					return Collections.max(s.estimates);
				case WOULD_FAIL:
					throw fail(EthSourceException.Reason.REVERTED);
				case DISAGREE:
					throw fail(EthSourceException.Reason.DISAGREE);
				default:
					return null;
			}
		});
	}

	@Nullable
	@Override
	public Receipt receipt(byte[] txHash) throws EthSourceException {
		return failover(SMALL_BUDGET_MS, (r, c) -> {
			EthCrossCheck.Outcome<EthRpc.Receipt> o = c.receipt(txHash);
			if (o.status == EthCrossCheck.Status.UNAVAILABLE) return null;
			if (o.status != EthCrossCheck.Status.AGREED) {
				throw failFor(o.status);
			}
			EthRpc.Receipt found = o.value;
			if (found == null) return new Found(null);
			List<Log> logs = new ArrayList<>();
			for (EthRpc.Log l : found.logs) logs.add(log(l));
			try {
				return new Found(new Receipt(found.transactionHash,
						found.success ? 1 : 0,
						BigInteger.valueOf(found.blockNumber), found.blockHash,
						found.gasUsed, found.effectiveGasPrice, logs));
			} catch (IllegalArgumentException e) {
				throw fail(EthSourceException.Reason.MALFORMED);
			}
		}).receipt;
	}

	@Override
	public BlockMoves blockMoves(EthAddress owner, BigInteger block,
			BigInteger floor) throws EthSourceException {
		long at = block(block);
		EthCrossCheck.BlockMoves m = failover(LARGE_BUDGET_MS,
				(r, c) -> pick(c.blockMoves(owner, at, floor)));
		try {
			List<Received> received = new ArrayList<>();
			for (EthCrossCheck.Incoming i : m.received) {
				received.add(new Received(i.txHash, i.blockHash,
						BigInteger.valueOf(i.blockNumber), i.from, i.value));
			}
			return new BlockMoves(received, m.sent);
		} catch (IllegalArgumentException e) {
			throw fail(EthSourceException.Reason.MALFORMED);
		}
	}

	@Override
	public long blockTime(BigInteger block) throws EthSourceException {
		long at = block(block);
		Long seconds = failover(SMALL_BUDGET_MS,
				(r, c) -> pick(c.blockTime(at)));
		if (seconds <= 0) throw fail(EthSourceException.Reason.MALFORMED);
		return seconds;
	}

	@Override
	public int maxLogRange() {
		EthEndpointConfig.ReadPlan plan = config.get().readPlan(health.get());
		return plan.complete() ? Math.max(0, plan.logsChunk()) : 0;
	}

	@Override
	public List<Log> transferLogs(List<EthAddress> contracts,
			@Nullable EthAddress from, @Nullable EthAddress to,
			BigInteger fromBlock, BigInteger toBlock)
			throws EthSourceException {
		ready(health.get().now() + SMALL_BUDGET_MS);
		long start = block(fromBlock);
		long end = block(toBlock);
		if (end < start) throw fail(EthSourceException.Reason.MALFORMED);
		if (contracts.isEmpty()) return new ArrayList<>();
		List<byte[]> topics = new ArrayList<>();
		topics.add(EthTokens.transferTopic());
		topics.add(from == null ? null : Abi.addressWord(from));
		topics.add(to == null ? null : Abi.addressWord(to));
		List<Log> out = new ArrayList<>();
		long a = start;
		while (a <= end) {
			long first = a;
			Chunk got = failover(LARGE_BUDGET_MS, (r, c) -> {
				int chunk = r.plan.logsChunk();
				if (chunk < 1) throw fail(EthSourceException.Reason.UNREACHABLE);
				long last = Math.min(end, first + chunk - 1);
				EthRpc.LogFilter filter;
				try {
					filter = new EthRpc.LogFilter(first, last, contracts,
							topics);
				} catch (IllegalArgumentException e) {
					throw fail(EthSourceException.Reason.MALFORMED);
				}
				List<EthRpc.Log> logs = pick(c.logs(filter));
				return logs == null ? null : new Chunk(last, logs);
			});
			for (EthRpc.Log l : got.logs) {
				if (l.removed) throw fail(EthSourceException.Reason.MALFORMED);
				out.add(log(l));
			}
			a = got.to + 1;
		}
		return out;
	}

	private List<EthEndpoint> sendNodes(EthEndpointConfig cfg,
			EthEndpointConfig.Health h) {
		List<EthEndpoint> apart;
		try {
			apart = keptApart.get();
		} catch (RuntimeException e) {
			return new ArrayList<>();
		}
		return EthSourcePool.sendOrder(EthSourcePool.eligibleSends(cfg, h,
				apart), h);
	}

	@Nullable
	public EthEndpoint sendEndpoint() {
		List<EthEndpoint> order = sendNodes(config.get(), health.get());
		return order.isEmpty() ? null : order.get(0);
	}

	public boolean sendOperatorDistinct() {
		return !sendNodes(config.get(), health.get()).isEmpty();
	}

	@Override
	public Broadcast broadcast(byte[] signedTx) {
		TorJsonClient.Stop outer = EthStop.enter(null);
		try {
			return broadcastNow(signedTx);
		} finally {
			EthStop.leave(outer);
		}
	}

	private Broadcast broadcastNow(byte[] signedTx) {
		EthEndpointConfig cfg = config.get();
		EthEndpointConfig.Health h = health.get();
		List<EthEndpoint> order = sendNodes(cfg, h);
		long deadline = h.now() + SEND_BUDGET_MS;
		boolean uncertain = false;
		int tried = 0;
		for (EthEndpoint node : order) {
			if (tried >= EthSourcePool.MAX_SEND_NODES
					|| h.now() >= deadline) {
				break;
			}
			tried++;
			if (!h.answeredWithin(node, SEND_CHECK_FRESH_MS)) {
				try {
					h.check(reads, node, deadline);
				} catch (RuntimeException e) {
					continue;
				}
				if (h.state(node) != EthEndpointConfig.Health.State.OK) {
					continue;
				}
			}
			long left = deadline - h.now();
			if (left <= 0) break;
			EthRpc.Lane lane = h.lane(walletId, EthTorIsolation.SEND, node);
			long started = h.now();
			EthRpc.SendResult r;
			try {
				r = new EthRpc(reads, node, lane).sendRawTransaction(signedTx,
						sends, left);
			} catch (RuntimeException e) {
				uncertain = true;
				continue;
			}
			if (r.echoed) {
				h.markAnswered(node);
				return new Broadcast(Broadcast.Outcome.ACCEPTED, r.txHash);
			}
			if (r.written) uncertain = true;
			if (r.written && r.errorReply) {
				h.markAnswered(node);
			} else {
				h.failed(node, false, started);
				lane.stalled();
			}
		}
		return new Broadcast(uncertain ? Broadcast.Outcome.UNCERTAIN
				: Broadcast.Outcome.NOT_SENT, null);
	}

	private <T> T failover(long budgetMs, Attempt<T> attempt)
			throws EthSourceException {
		long deadline = health.get().now() + budgetMs;
		for (int replans = 0; ; replans++) {
			Ready r = ready(deadline);
			long before = r.health.failureCount();
			T v;
			try {
				v = attempt.ask(r, r.check.within(deadline));
			} catch (EthSourceException e) {
				if (e.reason() == EthSourceException.Reason.DISAGREE) {
					disagreed(r);
				}
				throw e;
			}
			if (v != null) return v;
			if (replans >= MAX_REPLANS || r.health.now() >= deadline
					|| (r.health.failureCount() == before
					&& r.check.chainVerified())) {
				throw fail(EthSourceException.Reason.UNREACHABLE);
			}
		}
	}

	private static void disagreed(Ready r) {
		if (r.plan.ownNode || r.plan.trustedAlone
				|| r.plan.sources.size() != 2) {
			return;
		}
		r.health.disagreed(r.plan.sources.get(0), r.plan.sources.get(1));
	}

	private Ready ready(long deadline) throws EthSourceException {
		EthEndpointConfig cfg = config.get();
		EthEndpointConfig.Health h = health.get();
		for (int attempt = 0; attempt < PLAN_ATTEMPTS; attempt++) {
			if (ownSettingOnWrongChain(cfg, h)) {
				throw fail(EthSourceException.Reason.WRONG_CHAIN);
			}
			EthEndpointConfig.ReadPlan plan = cfg.readPlan(h);
			if (!plan.complete() || (plan.ownNode
					&& h.resting(plan.sources.get(0)))) {
				throw fail(EthSourceException.Reason.UNREACHABLE);
			}
			EthCrossCheck check = crossCheck(plan, h);
			if (check.chainVerified()) return inUse(cfg, h, check, plan);
			if (h.now() >= deadline) break;
			EthCrossCheck.Status s = check.within(deadline).chainIds();
			if (s == EthCrossCheck.Status.WRONG_CHAIN) {
				if (ownSettingOnWrongChain(cfg, h)) {
					throw fail(EthSourceException.Reason.WRONG_CHAIN);
				}
				continue;
			}
			if (s == EthCrossCheck.Status.AGREED && check.chainVerified()) {
				return inUse(cfg, h, check, plan);
			}
		}
		throw fail(EthSourceException.Reason.UNREACHABLE);
	}

	private Ready inUse(EthEndpointConfig cfg, EthEndpointConfig.Health h,
			EthCrossCheck check, EthEndpointConfig.ReadPlan plan) {
		if (standbyLookDue(h)) {
			List<EthEndpoint> due = EthSourcePool.standbysDue(cfg, h, plan);
			if (!due.isEmpty()) {
				later.run(() -> {
					TorJsonClient.Stop outer = EthStop.enter(null);
					try {
						for (EthEndpoint e : due) {
							if (h.retired()) return;
							h.check(reads, e);
						}
					} finally {
						EthStop.leave(outer);
					}
				});
			}
		}
		return new Ready(check, plan, h);
	}

	private synchronized boolean standbyLookDue(EthEndpointConfig.Health h) {
		long now = h.now();
		if (lookedFor == h && now >= lookedAt
				&& now - lookedAt < STANDBY_LOOK_MS) {
			return false;
		}
		lookedFor = h;
		lookedAt = now;
		return true;
	}

	private static List<EthEndpoint> relevantReads(EthEndpointConfig cfg) {
		List<EthEndpoint> relevant = new ArrayList<>();
		if (cfg.hasOwnNode()) {
			EthEndpoint own = cfg.ownNodeEndpoint();
			if (own != null) relevant.add(own);
			if (cfg.ownCrossCheck) relevant.addAll(cfg.publicReadCandidates());
		} else {
			relevant.addAll(cfg.publicReadCandidates());
		}
		return relevant;
	}

	private static boolean ownSettingOnWrongChain(EthEndpointConfig cfg,
			EthEndpointConfig.Health h) {
		for (EthEndpoint e : relevantReads(cfg)) {
			if (e.source != EthEndpoint.Source.DEFAULT && h.state(e)
					== EthEndpointConfig.Health.State.WRONG_CHAIN) {
				return true;
			}
		}
		return false;
	}

	private synchronized EthCrossCheck crossCheck(
			EthEndpointConfig.ReadPlan plan, EthEndpointConfig.Health h)
			throws EthSourceException {
		List<String> ids = new ArrayList<>();
		for (EthEndpoint e : plan.sources) ids.add(e.id());
		EthCrossCheck c = cached;
		if (c != null && cachedHealth == h && cachedTrusted == plan.trustedAlone
				&& cachedIds.equals(ids)) {
			return c;
		}
		try {
			c = EthCrossCheck.forPlan(plan, reads, walletId, h, runner);
		} catch (IllegalArgumentException e) {
			c = null;
		}
		if (c == null) throw fail(EthSourceException.Reason.UNREACHABLE);
		cached = c;
		cachedHealth = h;
		cachedIds = ids;
		cachedTrusted = plan.trustedAlone;
		return c;
	}

	@Nullable
	private static Long low(EthCrossCheck c) throws EthSourceException {
		EthCrossCheck.Head h = pick(c.heads());
		return h == null ? null : h.low;
	}

	@Nullable
	private static <T> T pick(EthCrossCheck.Outcome<T> o)
			throws EthSourceException {
		if (o.status == EthCrossCheck.Status.UNAVAILABLE) return null;
		return value(o);
	}

	private static long block(BigInteger block) throws EthSourceException {
		if (block.signum() < 0 || block.bitLength() > MAX_BLOCK_BITS) {
			throw fail(EthSourceException.Reason.MALFORMED);
		}
		return block.longValue();
	}

	private static Log log(EthRpc.Log l) throws EthSourceException {
		try {
			return new Log(l.address, l.topics, l.data, l.transactionHash,
					l.logIndex, BigInteger.valueOf(l.blockNumber));
		} catch (IllegalArgumentException e) {
			throw fail(EthSourceException.Reason.MALFORMED);
		}
	}

	private static <T> T value(EthCrossCheck.Outcome<T> o)
			throws EthSourceException {
		if (o.status != EthCrossCheck.Status.AGREED) throw failFor(o.status);
		T v = o.value;
		if (v == null) throw fail(EthSourceException.Reason.MALFORMED);
		return v;
	}

	private static EthSourceException failFor(EthCrossCheck.Status status) {
		switch (status) {
			case DISAGREE:
				return fail(EthSourceException.Reason.DISAGREE);
			case WRONG_CHAIN:
				return fail(EthSourceException.Reason.WRONG_CHAIN);
			default:
				return fail(EthSourceException.Reason.UNREACHABLE);
		}
	}

	private static EthSourceException fail(EthSourceException.Reason reason) {
		return new EthSourceException(reason);
	}
}
