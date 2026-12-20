package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.TorHttp;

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
	private static final int MAX_BLOCK_BITS = 62;

	public interface HttpGet {
		@Nullable
		String get(String url, String isolationTag);
	}

	private static final class Ready {

		final EthCrossCheck check;
		final EthEndpointConfig.ReadPlan plan;

		Ready(EthCrossCheck check, EthEndpointConfig.ReadPlan plan) {
			this.check = check;
			this.plan = plan;
		}
	}

	private final String walletId;
	private final Supplier<EthEndpointConfig> config;
	private final Supplier<EthEndpointConfig.Health> health;
	private final EthRpc.Transport reads;
	private final EthRpc.SendTransport sends;
	private final EthFeeGuard feeGuard;
	private final EthTogether.Runner runner;
	@Nullable
	private EthCrossCheck cached;
	@Nullable
	private EthEndpointConfig.Health cachedHealth;
	private List<String> cachedIds = Collections.emptyList();
	private boolean cachedTrusted;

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
		if (walletId.isEmpty()) throw new IllegalArgumentException("wallet");
		this.walletId = walletId;
		this.config = config;
		this.health = health;
		this.reads = reads;
		this.sends = sends;
		this.feeGuard = feeGuard;
		this.runner = runner;
	}

	public static HttpGet torGet(IntSupplier socksPort) {
		return (url, tag) -> TorHttp.get(url, socksPort.getAsInt(), tag);
	}

	public static EthPrice.Fetcher priceFetcher(String walletId, HttpGet get) {
		String tag = EthTorIsolation.price(walletId);
		return url -> url.startsWith(EthPrice.BASE_URL) ? get.get(url, tag)
				: null;
	}

	public void retryUnreachable() {
		health.get().retryUnreachable();
	}

	@Override
	public BigInteger chainId() throws EthSourceException {
		ready();
		return BigInteger.valueOf(EthTx.MAINNET_CHAIN_ID);
	}

	@Override
	public BigInteger head() throws EthSourceException {
		return BigInteger.valueOf(agreedLow(ready()));
	}

	@Override
	public BigInteger finalizedBlock() throws EthSourceException {
		Long low = value(ready().check.finalizedBlock());
		return BigInteger.valueOf(low);
	}

	@Override
	public BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException {
		long at = block(block);
		return value(ready().check.balance(owner, at));
	}

	@Override
	public byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException {
		Ready r = ready();
		long at = block == null ? agreedLow(r) : block(block);
		return value(r.check.call(null, to, data, EthRpc.Block.number(at)))
				.clone();
	}

	@Override
	public byte[] code(EthAddress address) throws EthSourceException {
		Ready r = ready();
		long at = agreedLow(r);
		return value(r.check.code(address, EthRpc.Block.number(at))).clone();
	}

	@Override
	public List<Answer> readAll(List<Query> queries) {
		int n = queries.size();
		AtomicReferenceArray<Answer> got = new AtomicReferenceArray<>(n);
		Ready r;
		try {
			r = ready();
		} catch (EthSourceException e) {
			List<Answer> out = new ArrayList<>();
			for (int i = 0; i < n; i++) out.add(Answer.failed(e));
			return out;
		}
		for (int from = 0; from < n; from += EthTogether.MAX_QUESTIONS) {
			int to = Math.min(n, from + EthTogether.MAX_QUESTIONS);
			List<Runnable> tasks = new ArrayList<>();
			for (int i = from; i < to; i++) {
				int at = i;
				Query q = queries.get(i);
				tasks.add(() -> got.set(at, answer(r, q)));
			}
			runner.run(tasks);
		}
		List<Answer> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			Answer a = got.get(i);
			out.add(a != null ? a
					: Answer.failed(fail(EthSourceException.Reason.UNREACHABLE)));
		}
		return out;
	}

	private static Answer answer(Ready r, Query q) {
		try {
			long at = block(q.block);
			switch (q.kind) {
				case BALANCE:
					return Answer.number(value(r.check.balance(q.target, at)));
				case CALL:
					EthCrossCheck.Outcome<byte[]> called = r.check.call(null,
							q.target, q.data(), EthRpc.Block.number(at));
					if (called.status == EthCrossCheck.Status.REVERTED) {
						return Answer.failed(fail(
								EthSourceException.Reason.REVERTED));
					}
					return Answer.bytes(value(called));
				default:
					return Answer.bytes(value(r.check.code(q.target,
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
		EthNonce.Reading reading = value(ready().check.nonces(owner,
				unconsumedOwn));
		try {
			return new Nonces(reading.highestPending(), reading.lowestLatest(),
					reading.highestLatest());
		} catch (IllegalArgumentException e) {
			throw fail(EthSourceException.Reason.MALFORMED);
		}
	}

	@Override
	public Fees fees() throws EthSourceException {
		Ready r = ready();
		long low = agreedLow(r);
		EthCrossCheck.Outcome<EthRpc.FeeHistory> histories =
				r.check.feeHistories(low);
		if (histories.status != EthCrossCheck.Status.AGREED
				&& histories.status != EthCrossCheck.Status.DISAGREE) {
			throw failFor(histories.status);
		}
		EthFeeGuard.Estimate e = feeGuard.estimate(histories.perSource,
				r.check.trustedAlone());
		if (e == null) throw fail(EthSourceException.Reason.DISAGREE);
		try {
			return new Fees(e.baseFee, e.tipNormal, e.tipFast, e.disagree);
		} catch (IllegalArgumentException ex) {
			throw fail(EthSourceException.Reason.MALFORMED);
		}
	}

	@Override
	public BigInteger simulate(EthAddress from, EthAddress to,
			BigInteger value, byte[] data) throws EthSourceException {
		EthCrossCheck.Simulation s = ready().check.simulate(from, to, value,
				data);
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
				throw fail(EthSourceException.Reason.UNREACHABLE);
		}
	}

	@Nullable
	@Override
	public Receipt receipt(byte[] txHash) throws EthSourceException {
		EthCrossCheck.Outcome<EthRpc.Receipt> o = ready().check.receipt(txHash);
		if (o.status != EthCrossCheck.Status.AGREED) throw failFor(o.status);
		EthRpc.Receipt r = o.value;
		if (r == null) return null;
		List<Log> logs = new ArrayList<>();
		for (EthRpc.Log l : r.logs) logs.add(log(l));
		try {
			return new Receipt(r.transactionHash, r.success ? 1 : 0,
					BigInteger.valueOf(r.blockNumber), r.blockHash, r.gasUsed,
					r.effectiveGasPrice, logs);
		} catch (IllegalArgumentException e) {
			throw fail(EthSourceException.Reason.MALFORMED);
		}
	}

	@Override
	public BlockMoves blockMoves(EthAddress owner, BigInteger block,
			BigInteger floor) throws EthSourceException {
		EthCrossCheck.BlockMoves m = value(ready().check.blockMoves(owner,
				block(block), floor));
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
		Long seconds = value(ready().check.blockTime(block(block)));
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
		Ready r = ready();
		long start = block(fromBlock);
		long end = block(toBlock);
		if (end < start) throw fail(EthSourceException.Reason.MALFORMED);
		if (contracts.isEmpty()) return new ArrayList<>();
		int chunk = r.plan.logsChunk();
		if (chunk < 1) throw fail(EthSourceException.Reason.UNREACHABLE);
		List<byte[]> topics = new ArrayList<>();
		topics.add(EthTokens.transferTopic());
		topics.add(from == null ? null : Abi.addressWord(from));
		topics.add(to == null ? null : Abi.addressWord(to));
		List<Log> out = new ArrayList<>();
		for (long a = start; a <= end; a += chunk) {
			long b = Math.min(end, a + chunk - 1);
			EthRpc.LogFilter filter;
			try {
				filter = new EthRpc.LogFilter(a, b, contracts, topics);
			} catch (IllegalArgumentException e) {
				throw fail(EthSourceException.Reason.MALFORMED);
			}
			for (EthRpc.Log l : value(r.check.logs(filter))) {
				if (l.removed) throw fail(EthSourceException.Reason.MALFORMED);
				out.add(log(l));
			}
		}
		return out;
	}

	@Nullable
	public EthEndpoint sendEndpoint() {
		return config.get().sendEndpoint();
	}

	public boolean sendOperatorDistinct() {
		EthEndpointConfig cfg = config.get();
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(health.get());
		if (plan.complete()) return plan.sendOperatorDistinct;
		EthEndpoint send = cfg.sendEndpoint();
		if (send == null) return false;
		for (EthEndpoint e : relevantReads(cfg)) {
			if (e.sameOperator(send)) return false;
		}
		return true;
	}

	@Override
	public Broadcast broadcast(byte[] signedTx) {
		EthEndpoint send = config.get().sendEndpoint();
		EthEndpointConfig.Health h = health.get();
		if (send == null || !sendOperatorDistinct()) {
			return new Broadcast(Broadcast.Outcome.NOT_SENT, null);
		}
		if (h.state(send) != EthEndpointConfig.Health.State.OK) {
			try {
				h.check(reads, send);
			} catch (RuntimeException e) {
				return new Broadcast(Broadcast.Outcome.NOT_SENT, null);
			}
			if (h.state(send) != EthEndpointConfig.Health.State.OK) {
				return new Broadcast(Broadcast.Outcome.NOT_SENT, null);
			}
		}
		EthRpc.SendResult r;
		try {
			r = new EthRpc(reads, send, EthTorIsolation.send(walletId, send))
					.sendRawTransaction(signedTx, sends);
		} catch (RuntimeException e) {
			return new Broadcast(Broadcast.Outcome.UNCERTAIN, null);
		}
		if (!r.written) return new Broadcast(Broadcast.Outcome.NOT_SENT, null);
		if (r.echoed) return new Broadcast(Broadcast.Outcome.ACCEPTED, r.txHash);
		return new Broadcast(Broadcast.Outcome.UNCERTAIN, null);
	}

	private Ready ready() throws EthSourceException {
		EthEndpointConfig cfg = config.get();
		EthEndpointConfig.Health h = health.get();
		for (int attempt = 0; attempt < PLAN_ATTEMPTS; attempt++) {
			if (wrongChainConfigured(cfg, h)) {
				throw fail(EthSourceException.Reason.WRONG_CHAIN);
			}
			EthEndpointConfig.ReadPlan plan = cfg.readPlan(h);
			if (!plan.complete()) {
				throw fail(EthSourceException.Reason.UNREACHABLE);
			}
			EthCrossCheck check = crossCheck(plan, h);
			if (check.chainVerified()) return new Ready(check, plan);
			EthCrossCheck.Status s = check.chainIds();
			if (s == EthCrossCheck.Status.WRONG_CHAIN) {
				throw fail(EthSourceException.Reason.WRONG_CHAIN);
			}
			if (s == EthCrossCheck.Status.AGREED && check.chainVerified()) {
				return new Ready(check, plan);
			}
		}
		throw fail(EthSourceException.Reason.UNREACHABLE);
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

	private static boolean wrongChainConfigured(EthEndpointConfig cfg,
			EthEndpointConfig.Health h) {
		for (EthEndpoint e : relevantReads(cfg)) {
			if (h.state(e) == EthEndpointConfig.Health.State.WRONG_CHAIN) {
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

	private static long agreedLow(Ready r) throws EthSourceException {
		return value(r.check.heads()).low;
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
