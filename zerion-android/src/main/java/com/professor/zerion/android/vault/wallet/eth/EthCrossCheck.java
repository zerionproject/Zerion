package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthCrossCheck {

	public static final int MAX_HEAD_SPREAD = 3;
	public static final long REVERT_CODE = 3L;
	public static final int MAX_BLOCK_CANDIDATES = 8;

	public enum Status { AGREED, DISAGREE, UNAVAILABLE, WRONG_CHAIN, REVERTED }

	public enum SimStatus { OK, WOULD_FAIL, DISAGREE, UNAVAILABLE }

	public static final class Outcome<T> {

		public final Status status;
		@Nullable
		public final T value;
		public final List<T> perSource;

		Outcome(Status status, @Nullable T value, List<T> perSource) {
			this.status = status;
			this.value = status == Status.AGREED ? value : null;
			this.perSource = Collections.unmodifiableList(perSource);
		}

		public boolean agreed() {
			return status == Status.AGREED;
		}
	}

	public static final class Head {

		public final long low;
		public final long high;

		Head(long low, long high) {
			this.low = low;
			this.high = high;
		}
	}

	public static final class Incoming {

		public final byte[] txHash;
		public final byte[] blockHash;
		public final long blockNumber;
		public final EthAddress from;
		public final BigInteger value;

		Incoming(byte[] txHash, byte[] blockHash, long blockNumber,
				EthAddress from, BigInteger value) {
			this.txHash = txHash;
			this.blockHash = blockHash;
			this.blockNumber = blockNumber;
			this.from = from;
			this.value = value;
		}
	}

	public static final class BlockMoves {

		public final long number;
		public final List<Incoming> received;
		public final List<byte[]> sent;

		BlockMoves(long number, List<Incoming> received, List<byte[]> sent) {
			this.number = number;
			this.received = Collections.unmodifiableList(received);
			this.sent = Collections.unmodifiableList(sent);
		}
	}

	public static final class Simulation {

		public final SimStatus status;
		public final List<BigInteger> estimates;
		@Nullable
		public final byte[] returnData;

		Simulation(SimStatus status, List<BigInteger> estimates,
				@Nullable byte[] returnData) {
			this.status = status;
			this.estimates = Collections.unmodifiableList(estimates);
			this.returnData = returnData;
		}

		public boolean ok() {
			return status == SimStatus.OK;
		}
	}

	public static final class Kept<T> {

		@Nullable
		private T value;
		private boolean confirmed;

		public Kept(@Nullable T initial) {
			this.value = initial;
		}

		public synchronized boolean apply(Outcome<T> outcome) {
			if (outcome.agreed() && outcome.value != null) {
				value = outcome.value;
				confirmed = true;
				return true;
			}
			confirmed = false;
			return false;
		}

		@Nullable
		public synchronized T value() {
			return value;
		}

		public synchronized boolean confirmed() {
			return confirmed;
		}
	}

	private interface Read<T> {
		T read(EthRpc rpc) throws EthRpc.RpcException;
	}

	private interface Same<T> {
		boolean same(T a, T b);
	}

	private static final class Slot<T> {

		@Nullable
		private volatile T value;
		@Nullable
		private volatile EthRpc.RpcException failure;
		private volatile boolean answered;
		private final long startedAt;

		Slot(long startedAt) {
			this.startedAt = startedAt;
		}
	}

	private static final class Sim {

		@Nullable
		private volatile byte[] returned;
		@Nullable
		private volatile BigInteger estimate;
		private volatile boolean wouldFail;
		private volatile boolean unavailable;
		private volatile boolean answered;
		@Nullable
		private volatile EthRpc.RpcException failure;
	}

	private final List<EthRpc> sources;
	private final boolean trustedAlone;
	private final EthEndpointConfig.Health health;
	private final EthTogether.Runner runner;

	public EthCrossCheck(List<EthRpc> sources, boolean trustedAlone,
			EthEndpointConfig.Health health) {
		this(sources, trustedAlone, health, EthTogether.INLINE);
	}

	public EthCrossCheck(List<EthRpc> sources, boolean trustedAlone,
			EthEndpointConfig.Health health, EthTogether.Runner runner) {
		if (trustedAlone ? sources.size() != 1 : sources.size() != 2) {
			throw new IllegalArgumentException("sources");
		}
		if (!trustedAlone && !EthEndpointConfig.pairable(
				sources.get(0).endpoint(), sources.get(1).endpoint())) {
			throw new IllegalArgumentException("not independent");
		}
		this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
		this.trustedAlone = trustedAlone;
		this.health = health;
		this.runner = runner;
	}

	@Nullable
	public static EthCrossCheck forPlan(EthEndpointConfig.ReadPlan plan,
			EthRpc.Transport transport, String walletId,
			EthEndpointConfig.Health health) {
		return forPlan(plan, transport, walletId, health, EthTogether.INLINE);
	}

	@Nullable
	public static EthCrossCheck forPlan(EthEndpointConfig.ReadPlan plan,
			EthRpc.Transport transport, String walletId,
			EthEndpointConfig.Health health, EthTogether.Runner runner) {
		if (!plan.complete()) return null;
		List<EthRpc> rpcs = new ArrayList<>();
		for (EthEndpoint e : plan.sources) {
			rpcs.add(new EthRpc(transport, e, health.lane(walletId,
					EthTorIsolation.READ, e)));
		}
		return new EthCrossCheck(rpcs, plan.trustedAlone, health, runner);
	}

	public EthCrossCheck within(long deadline) {
		List<EthRpc> timed = new ArrayList<>();
		for (EthRpc rpc : sources) {
			timed.add(rpc.until(health.clock(), deadline));
		}
		return new EthCrossCheck(timed, trustedAlone, health, runner);
	}

	public List<EthRpc> sources() {
		return sources;
	}

	public boolean trustedAlone() {
		return trustedAlone;
	}

	public boolean chainVerified() {
		for (EthRpc rpc : sources) {
			if (health.state(rpc.endpoint())
					!= EthEndpointConfig.Health.State.OK) {
				return false;
			}
		}
		return true;
	}

	public static Status chainOk(EthRpc rpc, EthEndpointConfig.Health health) {
		long started = health.now();
		try {
			long id = rpc.chainId();
			if (id != EthTx.MAINNET_CHAIN_ID) {
				health.markWrongChain(rpc.endpoint());
				return Status.WRONG_CHAIN;
			}
			health.markOk(rpc.endpoint());
			return health.state(rpc.endpoint())
					== EthEndpointConfig.Health.State.OK
					? Status.AGREED : Status.WRONG_CHAIN;
		} catch (EthRpc.RpcException e) {
			health.note(rpc.endpoint(), e, started, true);
			return Status.UNAVAILABLE;
		}
	}

	public Status chainIds() {
		Status[] each = new Status[sources.size()];
		List<Runnable> tasks = new ArrayList<>();
		for (int i = 0; i < sources.size(); i++) {
			int at = i;
			EthRpc rpc = sources.get(i);
			tasks.add(() -> {
				Status s = chainOk(rpc, health);
				synchronized (each) {
					each[at] = s;
				}
			});
		}
		runner.run(tasks);
		Status out = Status.AGREED;
		for (int i = 0; i < each.length; i++) {
			Status s;
			synchronized (each) {
				s = each[i];
			}
			if (s == null) s = Status.UNAVAILABLE;
			if (s == Status.WRONG_CHAIN) out = Status.WRONG_CHAIN;
			else if (s == Status.UNAVAILABLE && out == Status.AGREED) {
				out = Status.UNAVAILABLE;
			}
		}
		return out;
	}

	private <T> Outcome<T> notVerified() {
		return new Outcome<>(Status.UNAVAILABLE, null, new ArrayList<>());
	}

	public Outcome<Head> heads() {
		if (!chainVerified()) return notVerified();
		List<Slot<Long>> got = ask(EthRpc::blockNumber);
		if (anyFailed(got)) {
			return new Outcome<>(Status.UNAVAILABLE, null, new ArrayList<>());
		}
		List<Long> numbers = new ArrayList<>();
		for (Slot<Long> slot : got) {
			Long n = slot.value;
			if (n == null) {
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
			numbers.add(n);
		}
		long low = Collections.min(numbers);
		long high = Collections.max(numbers);
		List<Head> per = new ArrayList<>();
		for (long n : numbers) per.add(new Head(n, n));
		Status s = high - low > MAX_HEAD_SPREAD ? Status.DISAGREE
				: Status.AGREED;
		return new Outcome<>(s, new Head(low, high), per);
	}

	public Outcome<BigInteger> balance(EthAddress owner, long block) {
		EthRpc.Block at = EthRpc.Block.number(block);
		return all(rpc -> rpc.getBalance(owner, at), BigInteger::equals);
	}

	public Outcome<BigInteger> tokenBalance(EthAddress token, EthAddress owner,
			long block) {
		EthRpc.Block at = EthRpc.Block.number(block);
		byte[] data = Erc20Calls.balanceOf(owner);
		return all(rpc -> {
			byte[] ret = rpc.call(null, token, BigInteger.ZERO, data, at);
			try {
				return Abi.decodeUint256(ret);
			} catch (EthDecodeException e) {
				throw new EthRpc.RpcException(
						EthRpc.RpcException.Kind.MALFORMED);
			}
		}, BigInteger::equals);
	}

	public Outcome<byte[]> call(@Nullable EthAddress from, EthAddress to,
			byte[] data, EthRpc.Block block) {
		if (!chainVerified()) return notVerified();
		List<Slot<byte[]>> got = ask(rpc -> rpc.call(from, to,
				BigInteger.ZERO, data, block));
		if (allReverted(got)) {
			return new Outcome<>(Status.REVERTED, null, new ArrayList<>());
		}
		return compared(got, Arrays::equals);
	}

	private static <T> boolean allReverted(List<Slot<T>> slots) {
		if (slots.isEmpty()) return false;
		for (Slot<T> slot : slots) {
			EthRpc.RpcException e = slot.failure;
			if (e == null || !isRevert(e)) return false;
		}
		return true;
	}

	public Outcome<byte[]> code(EthAddress address, EthRpc.Block block) {
		return all(rpc -> rpc.getCode(address, block), Arrays::equals);
	}

	public Outcome<EthNonce.Reading> nonces(EthAddress address,
			int unconsumedOwn) {
		if (unconsumedOwn < 0) throw new IllegalArgumentException("count");
		if (!chainVerified()) return notVerified();
		List<Slot<BigInteger[]>> got = ask(rpc -> new BigInteger[]{
				rpc.getTransactionCount(address, EthRpc.Block.pending()),
				rpc.getTransactionCount(address, EthRpc.Block.latest())});
		if (anyFailed(got)) {
			return new Outcome<>(Status.UNAVAILABLE, null, new ArrayList<>());
		}
		List<BigInteger> pending = new ArrayList<>();
		List<BigInteger> latest = new ArrayList<>();
		for (Slot<BigInteger[]> slot : got) {
			BigInteger[] pair = slot.value;
			if (pair == null) {
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
			pending.add(pair[0]);
			latest.add(pair[1]);
		}
		EthNonce.Reading reading = new EthNonce.Reading(pending, latest);
		List<EthNonce.Reading> per = new ArrayList<>();
		per.add(reading);
		Status s = EthNonce.plausible(reading, unconsumedOwn) ? Status.AGREED
				: Status.DISAGREE;
		return new Outcome<>(s, reading, per);
	}

	public Outcome<EthRpc.FeeHistory> feeHistories(long headLow) {
		EthRpc.Block at = EthRpc.Block.number(headLow);
		return all(rpc -> rpc.feeHistory(EthFeeGuard.HISTORY_BLOCKS, at,
				EthFeeGuard.PERCENTILES), EthRpc.FeeHistory::sameAs);
	}

	@Nullable
	public EthFeeGuard.Estimate fees(EthFeeGuard guard, long headLow) {
		Outcome<EthRpc.FeeHistory> h = feeHistories(headLow);
		if (h.status == Status.AGREED || h.status == Status.DISAGREE) {
			return guard.estimate(h.perSource, trustedAlone);
		}
		return null;
	}

	public Simulation simulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) {
		if (!chainVerified()) {
			return new Simulation(SimStatus.UNAVAILABLE, new ArrayList<>(),
					null);
		}
		List<Sim> sims = new ArrayList<>();
		List<Runnable> tasks = new ArrayList<>();
		long started = health.now();
		for (EthRpc rpc : sources) {
			Sim sim = new Sim();
			sims.add(sim);
			tasks.add(() -> {
				try {
					sim.returned = rpc.call(from, to, value, data,
							EthRpc.Block.latest());
				} catch (EthRpc.RpcException e) {
					if (isRevert(e)) sim.wouldFail = true;
					else {
						sim.unavailable = true;
						sim.failure = e;
					}
					return;
				}
				try {
					sim.estimate = rpc.estimateGas(from, to, value, data);
					sim.answered = true;
					answered(rpc);
				} catch (EthRpc.RpcException e) {
					if (isRevert(e)) sim.wouldFail = true;
					else {
						sim.unavailable = true;
						sim.failure = e;
					}
				}
			});
		}
		runner.run(tasks);
		List<BigInteger> estimates = new ArrayList<>();
		byte[] firstReturn = null;
		boolean wouldFail = false;
		boolean unavailable = false;
		boolean disagree = false;
		boolean oneAnswered = false;
		for (Sim sim : sims) {
			if (sim.answered) oneAnswered = true;
		}
		for (int i = 0; i < sims.size(); i++) {
			Sim sim = sims.get(i);
			EthRpc.RpcException failure = sim.failure;
			if (failure != null) {
				noteFailure(sources.get(i), failure, started, oneAnswered);
			}
			if (sim.wouldFail) wouldFail = true;
			if (sim.unavailable) unavailable = true;
			byte[] ret = sim.returned;
			if (ret != null) {
				if (firstReturn == null) firstReturn = ret;
				else if (!Arrays.equals(firstReturn, ret)) disagree = true;
			}
			BigInteger estimate = sim.estimate;
			if (estimate != null) estimates.add(estimate);
		}
		if (wouldFail) {
			return new Simulation(SimStatus.WOULD_FAIL, new ArrayList<>(), null);
		}
		if (unavailable || estimates.size() != sources.size()) {
			return new Simulation(SimStatus.UNAVAILABLE, new ArrayList<>(),
					null);
		}
		if (disagree) {
			return new Simulation(SimStatus.DISAGREE, new ArrayList<>(), null);
		}
		return new Simulation(SimStatus.OK, estimates, firstReturn);
	}

	static boolean isRevert(EthRpc.RpcException e) {
		return e.errorReply() && e.code == REVERT_CODE && e.hasData;
	}

	public Outcome<EthRpc.Receipt> receipt(byte[] txHash) {
		if (!chainVerified()) return notVerified();
		List<Slot<EthRpc.Receipt>> got =
				ask(rpc -> rpc.getTransactionReceipt(txHash));
		if (anyFailed(got)) {
			return new Outcome<>(Status.UNAVAILABLE, null, new ArrayList<>());
		}
		return sameReceipt(got);
	}

	private static Outcome<EthRpc.Receipt> sameReceipt(
			List<Slot<EthRpc.Receipt>> got) {
		List<EthRpc.Receipt> per = new ArrayList<>();
		for (Slot<EthRpc.Receipt> slot : got) per.add(slot.value);
		EthRpc.Receipt first = per.get(0);
		for (EthRpc.Receipt r : per) {
			if (first == null ? r != null : r == null || !first.sameAs(r)) {
				return new Outcome<>(Status.DISAGREE, null, per);
			}
		}
		return new Outcome<>(Status.AGREED, first, per);
	}

	public Outcome<BlockMoves> blockMoves(EthAddress owner, long number,
			BigInteger floor) {
		if (!chainVerified()) return notVerified();
		EthRpc.FullBlock block = null;
		for (EthRpc rpc : sources) {
			try {
				block = rpc.getBlockWithTransactions(number);
			} catch (EthRpc.RpcException e) {
				block = null;
			}
			if (block != null) break;
		}
		if (block == null) return notVerified();
		List<byte[]> sent = new ArrayList<>();
		List<EthRpc.BlockTx> wanted = new ArrayList<>();
		for (EthRpc.BlockTx t : block.transactions) {
			if (t.from.equals(owner)) sent.add(t.hash);
			if (owner.equals(t.to) && !t.from.equals(owner)
					&& t.value.signum() > 0
					&& t.value.compareTo(floor) >= 0) {
				wanted.add(t);
			}
		}
		if (wanted.size() > MAX_BLOCK_CANDIDATES) return notVerified();
		List<Incoming> received = new ArrayList<>();
		for (EthRpc.BlockTx t : wanted) {
			if (t.oversized) continue;
			List<Slot<EthRpc.TxInfo>> got =
					ask(rpc -> rpc.getTransactionByHash(t.hash));
			if (unreadable(got)) continue;
			if (anyFailed(got)) return notVerified();
			for (Slot<EthRpc.TxInfo> slot : got) {
				EthRpc.TxInfo info = slot.value;
				if (info == null || info.blockNumber != number
						|| !Arrays.equals(info.blockHash, block.hash)
						|| !info.from.equals(t.from) || !owner.equals(info.to)
						|| !info.value.equals(t.value)) {
					return new Outcome<>(Status.DISAGREE, null,
							new ArrayList<>());
				}
			}
			List<Slot<EthRpc.Receipt>> receipts =
					ask(rpc -> rpc.getTransactionReceipt(t.hash));
			if (unreadable(receipts)) continue;
			if (anyFailed(receipts)) return notVerified();
			Outcome<EthRpc.Receipt> mined = sameReceipt(receipts);
			EthRpc.Receipt r = mined.value;
			if (!mined.agreed() || r == null || r.blockNumber != number
					|| !Arrays.equals(r.blockHash, block.hash)
					|| !r.from.equals(t.from) || !owner.equals(r.to)) {
				return new Outcome<>(Status.DISAGREE, null, new ArrayList<>());
			}
			if (!r.success) continue;
			received.add(new Incoming(t.hash, block.hash, number, t.from,
					t.value));
		}
		return new Outcome<>(Status.AGREED, new BlockMoves(number, received,
				sent), new ArrayList<>());
	}

	public Outcome<List<EthRpc.Log>> logs(EthRpc.LogFilter filter) {
		for (EthRpc rpc : sources) {
			if (filter.span() > rpc.endpoint().logsBlockRange) {
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
		}
		return all(rpc -> sorted(rpc.getLogs(filter)), EthCrossCheck::sameLogs);
	}

	public Outcome<Long> finalizedBlock() {
		Outcome<EthRpc.BlockRef> o = all(rpc -> {
			EthRpc.BlockRef ref = rpc.getBlockByNumber(EthRpc.Block.finalized());
			if (ref == null) {
				throw new EthRpc.RpcException(
						EthRpc.RpcException.Kind.MALFORMED);
			}
			return ref;
		}, (a, b) -> true);
		if (!o.agreed()) {
			return new Outcome<>(o.status, null, new ArrayList<>());
		}
		long low = Long.MAX_VALUE;
		List<Long> per = new ArrayList<>();
		for (EthRpc.BlockRef r : o.perSource) {
			low = Math.min(low, r.number);
			per.add(r.number);
		}
		return new Outcome<>(Status.AGREED, low, per);
	}

	public Outcome<EthRpc.BlockRef> blockAt(long number) {
		return all(rpc -> {
			EthRpc.BlockRef ref = rpc.getBlockByNumber(
					EthRpc.Block.number(number));
			if (ref == null) {
				throw new EthRpc.RpcException(
						EthRpc.RpcException.Kind.MALFORMED);
			}
			return ref;
		}, (a, b) -> a.number == b.number && Arrays.equals(a.hash, b.hash));
	}

	public Outcome<Long> blockTime(long number) {
		Outcome<EthRpc.BlockRef> o = all(rpc -> {
			EthRpc.BlockRef ref = rpc.getBlockByNumber(
					EthRpc.Block.number(number));
			if (ref == null || ref.timestamp <= 0) {
				throw new EthRpc.RpcException(
						EthRpc.RpcException.Kind.MALFORMED);
			}
			return ref;
		}, (a, b) -> a.number == b.number && Arrays.equals(a.hash, b.hash)
				&& a.timestamp == b.timestamp);
		List<Long> per = new ArrayList<>();
		for (EthRpc.BlockRef r : o.perSource) per.add(r.timestamp);
		EthRpc.BlockRef agreed = o.value;
		return new Outcome<>(o.status, agreed == null ? null
				: agreed.timestamp, per);
	}

	private void noteFailure(EthRpc rpc, EthRpc.RpcException e,
			long startedAt, boolean anotherAnswered) {
		if (anotherAnswered && e.errorReply() && !isRevert(e)) {
			health.failed(rpc.endpoint(), e.limitReply(), startedAt);
			if (e.limitReply()) rpc.newCircuit();
			return;
		}
		health.note(rpc.endpoint(), e, startedAt, false);
	}

	private void answered(EthRpc rpc) {
		health.markAnswered(rpc.endpoint());
		health.servedARead(rpc.endpoint());
	}

	private <T> List<Slot<T>> ask(Read<T> read) {
		List<Slot<T>> slots = new ArrayList<>();
		List<Runnable> tasks = new ArrayList<>();
		long started = health.now();
		for (EthRpc rpc : sources) {
			Slot<T> slot = new Slot<>(started);
			slots.add(slot);
			tasks.add(() -> {
				try {
					slot.value = read.read(rpc);
					slot.answered = true;
					answered(rpc);
				} catch (EthRpc.RpcException e) {
					slot.failure = e;
				}
			});
		}
		runner.run(tasks);
		return slots;
	}

	private static <T> boolean unreadable(List<Slot<T>> slots) {
		boolean malformed = false;
		for (Slot<T> slot : slots) {
			EthRpc.RpcException e = slot.failure;
			if (e == null) continue;
			if (e.kind != EthRpc.RpcException.Kind.MALFORMED) return false;
			malformed = true;
		}
		return malformed;
	}

	private <T> boolean anyFailed(List<Slot<T>> slots) {
		boolean failed = false;
		boolean oneAnswered = false;
		for (Slot<T> slot : slots) {
			if (slot.answered) oneAnswered = true;
		}
		for (int i = 0; i < slots.size(); i++) {
			EthRpc.RpcException e = slots.get(i).failure;
			if (e != null) {
				noteFailure(sources.get(i), e, slots.get(i).startedAt,
						oneAnswered);
				failed = true;
			}
		}
		return failed;
	}

	private static List<EthRpc.Log> sorted(List<EthRpc.Log> logs) {
		List<EthRpc.Log> out = new ArrayList<>(logs);
		Collections.sort(out, Comparator.<EthRpc.Log>comparingLong(
				l -> l.blockNumber).thenComparingLong(l -> l.logIndex));
		return out;
	}

	private static boolean sameLogs(List<EthRpc.Log> a, List<EthRpc.Log> b) {
		if (a.size() != b.size()) return false;
		for (int i = 0; i < a.size(); i++) {
			if (!a.get(i).sameAs(b.get(i))) return false;
		}
		return true;
	}

	private <T> Outcome<T> all(Read<T> read, Same<T> same) {
		if (!chainVerified()) return notVerified();
		return compared(ask(read), same);
	}

	private <T> Outcome<T> compared(List<Slot<T>> got, Same<T> same) {
		if (anyFailed(got)) {
			return new Outcome<>(Status.UNAVAILABLE, null, new ArrayList<>());
		}
		List<T> per = new ArrayList<>();
		for (Slot<T> slot : got) {
			T v = slot.value;
			if (v == null) {
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
			per.add(v);
		}
		T first = per.get(0);
		for (T v : per) {
			if (!same.same(first, v)) {
				return new Outcome<>(Status.DISAGREE, null, per);
			}
		}
		return new Outcome<>(Status.AGREED, first, per);
	}
}
