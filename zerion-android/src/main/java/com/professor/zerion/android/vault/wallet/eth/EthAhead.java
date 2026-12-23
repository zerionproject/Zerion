package com.professor.zerion.android.vault.wallet.eth;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthAhead implements EthChainSource {

	static final int AT_ONCE = EthTogether.MAX_QUESTIONS;
	private static final String HEAD = "head";

	private interface Question {
		@Nullable
		Object ask() throws EthSourceException;
	}

	private static final class Wanted {

		final String key;
		final Question question;

		Wanted(String key, Question question) {
			this.key = key;
			this.question = question;
		}
	}

	private static final class Got {

		@Nullable
		final Object value;
		@Nullable
		final EthSourceException failure;
		@Nullable
		final RuntimeException broken;

		Got(@Nullable Object value, @Nullable EthSourceException failure,
				@Nullable RuntimeException broken) {
			this.value = value;
			this.failure = failure;
			this.broken = broken;
		}

		@Nullable
		Object value() throws EthSourceException {
			if (failure != null) throw failure;
			if (broken != null) throw broken;
			return value;
		}
	}

	private final EthChainSource source;
	private final EthTogether.Runner runner;
	private final Object lock = new Object();
	private final ArrayDeque<Wanted> queue = new ArrayDeque<>();
	private final Set<String> known = new HashSet<>();
	private final Map<String, Got> got = new HashMap<>();
	private final List<Runnable> atHead = new ArrayList<>();
	private int asking;
	@Nullable
	private Got head;

	EthAhead(EthChainSource source, EthTogether.Runner runner) {
		this.source = source;
		this.runner = runner;
	}

	private static String key(String kind, String... parts) {
		StringBuilder sb = new StringBuilder(kind);
		for (String p : parts) sb.append(':').append(p);
		return sb.toString();
	}

	private static String block(@Nullable BigInteger block) {
		return block == null ? "" : block.toString();
	}

	private static String callKey(EthAddress to, byte[] data,
			@Nullable BigInteger block) {
		return key("call", to.toLowerHex(), Hex.toHexString(data),
				block(block));
	}

	private static String balanceKey(EthAddress owner, BigInteger block) {
		return key("balance", owner.toLowerHex(), block(block));
	}

	private static String simulateKey(EthAddress from, EthAddress to,
			BigInteger value, byte[] data) {
		return key("simulate", from.toLowerHex(), to.toLowerHex(),
				value.toString(), Hex.toHexString(data));
	}

	private EthAhead want(String key, Question question) {
		synchronized (lock) {
			if (known.add(key)) {
				queue.add(new Wanted(key, question));
				lock.notifyAll();
			}
		}
		return this;
	}

	EthAhead wantHead() {
		return want(HEAD, source::head);
	}

	EthAhead atHead(Runnable more) {
		synchronized (lock) {
			atHead.add(more);
		}
		return this;
	}

	EthAhead wantFinalized() {
		return want("finalized", source::finalizedBlock);
	}

	EthAhead wantNonces(EthAddress owner, int unconsumedOwn) {
		return want(key("nonces", owner.toLowerHex(),
						Integer.toString(unconsumedOwn)),
				() -> source.nonces(owner, unconsumedOwn));
	}

	EthAhead wantFees() {
		return want("fees", source::fees);
	}

	EthAhead wantSimulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) {
		byte[] copy = data.clone();
		return want(simulateKey(from, to, value, copy),
				() -> source.simulate(from, to, value, copy.clone()));
	}

	EthAhead wantReceipt(byte[] txHash) {
		byte[] copy = txHash.clone();
		return want(key("receipt", Hex.toHexString(copy)),
				() -> source.receipt(copy.clone()));
	}

	EthAhead wantCode(EthAddress address) {
		BigInteger at = pinned();
		if (at == null) return this;
		return want(key("code", address.toLowerHex()), () -> {
			List<Answer> answers = source.readAll(Collections.singletonList(
					Query.code(address, at)));
			if (answers.size() != 1) {
				throw new EthSourceException(
						EthSourceException.Reason.MALFORMED);
			}
			return answers.get(0).bytes();
		});
	}

	EthAhead wantCall(EthAddress to, byte[] data) {
		BigInteger at = pinned();
		if (at == null) return this;
		byte[] copy = data.clone();
		return want(callKey(to, copy, null),
				() -> source.call(to, copy.clone(), at));
	}

	EthAhead wantCallAtHead(EthAddress to, byte[] data) {
		BigInteger at = pinned();
		if (at == null) return this;
		byte[] copy = data.clone();
		return want(callKey(to, copy, at),
				() -> source.call(to, copy.clone(), at));
	}

	EthAhead wantBalance(EthAddress owner) {
		BigInteger at = pinned();
		if (at == null) return this;
		return want(balanceKey(owner, at), () -> source.balance(owner, at));
	}

	@Nullable
	private BigInteger pinned() {
		Got h;
		synchronized (lock) {
			h = head;
		}
		if (h == null || h.failure != null || h.broken != null) return null;
		Object v = h.value;
		if (!(v instanceof BigInteger) || ((BigInteger) v).signum() < 0) {
			return null;
		}
		return (BigInteger) v;
	}

	void ask() {
		int waiting;
		synchronized (lock) {
			waiting = queue.size();
		}
		if (waiting == 0) return;
		List<Runnable> workers = new ArrayList<>();
		for (int i = 0; i < AT_ONCE; i++) workers.add(this::work);
		try {
			runner.run(workers);
		} catch (RuntimeException ignored) {
		}
	}

	private void work() {
		while (true) {
			Wanted next;
			boolean interrupted = false;
			synchronized (lock) {
				while (queue.isEmpty() && asking > 0) {
					try {
						lock.wait();
					} catch (InterruptedException e) {
						interrupted = true;
					}
				}
				next = queue.poll();
				if (next != null) asking++;
			}
			if (interrupted) Thread.currentThread().interrupt();
			if (next == null) return;
			try {
				Got answer = answer(next.question);
				List<Runnable> more = Collections.emptyList();
				synchronized (lock) {
					if (HEAD.equals(next.key)) {
						head = answer;
						more = new ArrayList<>(atHead);
						atHead.clear();
					} else {
						got.put(next.key, answer);
					}
				}
				if (pinned() != null) {
					for (Runnable r : more) r.run();
				}
			} catch (RuntimeException ignored) {
			} finally {
				synchronized (lock) {
					asking--;
					lock.notifyAll();
				}
			}
		}
	}

	private static Got answer(Question q) {
		try {
			return new Got(q.ask(), null, null);
		} catch (EthSourceException e) {
			return new Got(null, e, null);
		} catch (RuntimeException e) {
			return new Got(null, null, e);
		}
	}

	@Nullable
	private Got take(String key) {
		synchronized (lock) {
			return got.remove(key);
		}
	}

	@Override
	public BigInteger chainId() throws EthSourceException {
		return source.chainId();
	}

	@Override
	public BigInteger head() throws EthSourceException {
		Got h;
		synchronized (lock) {
			h = head;
		}
		if (h == null) return source.head();
		Object v = h.value();
		if (!(v instanceof BigInteger)) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return (BigInteger) v;
	}

	@Override
	public BigInteger finalizedBlock() throws EthSourceException {
		Got g = take("finalized");
		if (g == null) return source.finalizedBlock();
		Object v = g.value();
		if (!(v instanceof BigInteger)) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return (BigInteger) v;
	}

	@Override
	public BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException {
		Got g = take(balanceKey(owner, block));
		if (g == null) return source.balance(owner, block);
		Object v = g.value();
		if (!(v instanceof BigInteger)) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return (BigInteger) v;
	}

	@Override
	public byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException {
		Got g = take(callKey(to, data, block));
		if (g == null) return source.call(to, data, block);
		Object v = g.value();
		if (!(v instanceof byte[])) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return ((byte[]) v).clone();
	}

	@Override
	public byte[] code(EthAddress address) throws EthSourceException {
		Got g = take(key("code", address.toLowerHex()));
		if (g == null) return source.code(address);
		Object v = g.value();
		if (!(v instanceof byte[])) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return ((byte[]) v).clone();
	}

	@Override
	public Nonces nonces(EthAddress owner, int unconsumedOwn)
			throws EthSourceException {
		Got g = take(key("nonces", owner.toLowerHex(),
				Integer.toString(unconsumedOwn)));
		if (g == null) return source.nonces(owner, unconsumedOwn);
		Object v = g.value();
		if (!(v instanceof Nonces)) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return (Nonces) v;
	}

	@Override
	public void noncesDiffered() {
		source.noncesDiffered();
	}

	@Override
	public Fees fees() throws EthSourceException {
		Got g = take("fees");
		if (g == null) return source.fees();
		Object v = g.value();
		if (!(v instanceof Fees)) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return (Fees) v;
	}

	@Override
	public BigInteger simulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) throws EthSourceException {
		Got g = take(simulateKey(from, to, value, data));
		if (g == null) return source.simulate(from, to, value, data);
		Object v = g.value();
		if (!(v instanceof BigInteger)) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return (BigInteger) v;
	}

	@Nullable
	@Override
	public Receipt receipt(byte[] txHash) throws EthSourceException {
		Got g = take(key("receipt", Hex.toHexString(txHash)));
		if (g == null) return source.receipt(txHash);
		Object v = g.value();
		if (v != null && !(v instanceof Receipt)) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		return (Receipt) v;
	}

	@Override
	public int maxLogRange() {
		return source.maxLogRange();
	}

	@Override
	public List<Log> transferLogs(List<EthAddress> contracts,
			@Nullable EthAddress from, @Nullable EthAddress to,
			BigInteger fromBlock, BigInteger toBlock)
			throws EthSourceException {
		return source.transferLogs(contracts, from, to, fromBlock, toBlock);
	}

	@Override
	public Broadcast broadcast(byte[] signedTx) {
		return source.broadcast(signedTx);
	}

	@Override
	public long blockTime(BigInteger block) throws EthSourceException {
		return source.blockTime(block);
	}

	@Override
	public BlockMoves blockMoves(EthAddress owner, BigInteger block,
			BigInteger floor) throws EthSourceException {
		return source.blockMoves(owner, block, floor);
	}

	@Override
	public List<Answer> readAll(List<Query> queries) {
		return source.readAll(queries);
	}

	@Override
	public void together(List<Runnable> questions) {
		int n = questions.size();
		if (n < 2) {
			for (Runnable q : questions) q.run();
			return;
		}
		int[] next = new int[1];
		RuntimeException[] failed = new RuntimeException[1];
		Runnable worker = () -> {
			while (true) {
				int i;
				synchronized (next) {
					if (next[0] >= n) return;
					i = next[0]++;
				}
				try {
					questions.get(i).run();
				} catch (RuntimeException e) {
					synchronized (next) {
						if (failed[0] == null) failed[0] = e;
					}
				}
			}
		};
		List<Runnable> workers = new ArrayList<>();
		for (int i = 0; i < Math.min(AT_ONCE, n); i++) workers.add(worker);
		runner.run(workers);
		RuntimeException e;
		synchronized (next) {
			e = failed[0];
		}
		if (e != null) throw e;
	}
}
