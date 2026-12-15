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
	public static final long SERVER_ERROR_CODE = -32000L;
	public static final long VM_ERROR_CODE = -32015L;

	public enum Status { AGREED, DISAGREE, UNAVAILABLE, WRONG_CHAIN }

	public enum SimStatus { OK, WOULD_FAIL, DISAGREE, UNAVAILABLE }

	public static final class Outcome<T> {

		public final Status status;
		@Nullable
		public final T value;
		public final List<T> perSource;

		Outcome(Status status, @Nullable T value, List<T> perSource) {
			this.status = status;
			this.value = value;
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

	private final List<EthRpc> sources;
	private final boolean trustedAlone;
	private final EthEndpointConfig.Health health;

	public EthCrossCheck(List<EthRpc> sources, boolean trustedAlone,
			EthEndpointConfig.Health health) {
		if (trustedAlone ? sources.size() != 1 : sources.size() != 2) {
			throw new IllegalArgumentException("sources");
		}
		if (!trustedAlone && sources.get(0).endpoint()
				.sameOperator(sources.get(1).endpoint())) {
			throw new IllegalArgumentException("same operator");
		}
		this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
		this.trustedAlone = trustedAlone;
		this.health = health;
	}

	@Nullable
	public static EthCrossCheck forPlan(EthEndpointConfig.ReadPlan plan,
			EthRpc.Transport transport, String walletId,
			EthEndpointConfig.Health health) {
		if (!plan.complete()) return null;
		List<EthRpc> rpcs = new ArrayList<>();
		for (int i = 0; i < plan.sources.size(); i++) {
			rpcs.add(new EthRpc(transport, plan.sources.get(i),
					EthTorIsolation.read(walletId, i)));
		}
		return new EthCrossCheck(rpcs, plan.trustedAlone, health);
	}

	public List<EthRpc> sources() {
		return sources;
	}

	public boolean trustedAlone() {
		return trustedAlone;
	}

	public static Status chainOk(EthRpc rpc, EthEndpointConfig.Health health) {
		try {
			long id = rpc.chainId();
			if (id != EthTx.MAINNET_CHAIN_ID) {
				health.markWrongChain(rpc.endpoint());
				return Status.WRONG_CHAIN;
			}
			health.markOk(rpc.endpoint());
			return Status.AGREED;
		} catch (EthRpc.RpcException e) {
			health.markUnreachable(rpc.endpoint());
			return Status.UNAVAILABLE;
		}
	}

	public Status chainIds() {
		Status out = Status.AGREED;
		for (EthRpc rpc : sources) {
			Status s = chainOk(rpc, health);
			if (s == Status.WRONG_CHAIN) out = Status.WRONG_CHAIN;
			else if (s == Status.UNAVAILABLE && out == Status.AGREED) {
				out = Status.UNAVAILABLE;
			}
		}
		return out;
	}

	public Outcome<Head> heads() {
		List<Long> numbers = new ArrayList<>();
		for (EthRpc rpc : sources) {
			try {
				numbers.add(rpc.blockNumber());
			} catch (EthRpc.RpcException e) {
				noteFailure(rpc, e);
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
		}
		long low = Collections.min(numbers);
		long high = Collections.max(numbers);
		List<Head> per = new ArrayList<>();
		for (long n : numbers) per.add(new Head(n, n));
		Head head = new Head(low, high);
		if (high - low > MAX_HEAD_SPREAD) {
			return new Outcome<>(Status.DISAGREE, head, per);
		}
		return new Outcome<>(Status.AGREED, head, per);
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
		return all(rpc -> rpc.call(from, to, BigInteger.ZERO, data, block),
				Arrays::equals);
	}

	public Outcome<byte[]> code(EthAddress address, EthRpc.Block block) {
		return all(rpc -> rpc.getCode(address, block), Arrays::equals);
	}

	public Outcome<EthNonce.Reading> nonces(EthAddress address) {
		List<BigInteger> pending = new ArrayList<>();
		List<BigInteger> latest = new ArrayList<>();
		for (EthRpc rpc : sources) {
			try {
				pending.add(rpc.getTransactionCount(address,
						EthRpc.Block.pending()));
				latest.add(rpc.getTransactionCount(address,
						EthRpc.Block.latest()));
			} catch (EthRpc.RpcException e) {
				noteFailure(rpc, e);
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
		}
		EthNonce.Reading reading = new EthNonce.Reading(pending, latest);
		List<EthNonce.Reading> per = new ArrayList<>();
		per.add(reading);
		return new Outcome<>(Status.AGREED, reading, per);
	}

	public Outcome<List<EthRpc.FeeHistory>> feeHistories() {
		List<EthRpc.FeeHistory> out = new ArrayList<>();
		for (EthRpc rpc : sources) {
			try {
				out.add(rpc.feeHistory(EthFeeGuard.HISTORY_BLOCKS,
						EthRpc.Block.latest(), EthFeeGuard.PERCENTILES));
			} catch (EthRpc.RpcException e) {
				noteFailure(rpc, e);
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
		}
		List<List<EthRpc.FeeHistory>> per = new ArrayList<>();
		per.add(out);
		return new Outcome<>(Status.AGREED, out, per);
	}

	@Nullable
	public EthFeeGuard.Estimate fees(EthFeeGuard guard) {
		Outcome<List<EthRpc.FeeHistory>> h = feeHistories();
		if (!h.agreed() || h.value == null) return null;
		return guard.estimate(h.value, trustedAlone);
	}

	public Simulation simulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) {
		List<BigInteger> estimates = new ArrayList<>();
		byte[] firstReturn = null;
		boolean wouldFail = false;
		boolean unavailable = false;
		boolean disagree = false;
		for (EthRpc rpc : sources) {
			try {
				byte[] ret = rpc.call(from, to, value, data,
						EthRpc.Block.latest());
				if (firstReturn == null) firstReturn = ret;
				else if (!Arrays.equals(firstReturn, ret)) disagree = true;
			} catch (EthRpc.RpcException e) {
				if (isRevert(e)) wouldFail = true;
				else {
					unavailable = true;
					noteFailure(rpc, e);
				}
				continue;
			}
			try {
				estimates.add(rpc.estimateGas(from, to, value, data));
			} catch (EthRpc.RpcException e) {
				if (isRevert(e)) wouldFail = true;
				else {
					unavailable = true;
					noteFailure(rpc, e);
				}
			}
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
		return e.errorReply() && (e.code == REVERT_CODE
				|| e.code == SERVER_ERROR_CODE || e.code == VM_ERROR_CODE);
	}

	public Outcome<EthRpc.Receipt> receipt(byte[] txHash) {
		List<EthRpc.Receipt> per = new ArrayList<>();
		for (EthRpc rpc : sources) {
			try {
				per.add(rpc.getTransactionReceipt(txHash));
			} catch (EthRpc.RpcException e) {
				noteFailure(rpc, e);
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
		}
		EthRpc.Receipt first = per.get(0);
		for (EthRpc.Receipt r : per) {
			if (first == null ? r != null
					: r == null || !first.sameInclusion(r)) {
				return new Outcome<>(Status.DISAGREE, null, per);
			}
		}
		return new Outcome<>(Status.AGREED, first, per);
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

	private void noteFailure(EthRpc rpc, EthRpc.RpcException e) {
		if (e.kind == EthRpc.RpcException.Kind.TRANSPORT
				|| e.kind == EthRpc.RpcException.Kind.MALFORMED) {
			health.markUnreachable(rpc.endpoint());
		}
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
		List<T> per = new ArrayList<>();
		for (EthRpc rpc : sources) {
			try {
				per.add(read.read(rpc));
			} catch (EthRpc.RpcException e) {
				noteFailure(rpc, e);
				return new Outcome<>(Status.UNAVAILABLE, null,
						new ArrayList<>());
			}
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
