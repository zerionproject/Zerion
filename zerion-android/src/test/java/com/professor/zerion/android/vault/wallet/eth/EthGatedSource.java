package com.professor.zerion.android.vault.wallet.eth;

import org.bouncycastle.util.encoders.Hex;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nullable;

final class EthGatedSource implements EthChainSource {

	static final long PATIENCE_SECONDS = 20;

	static final class Hold {

		final CountDownLatch entered = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);

		boolean awaitEntered() throws InterruptedException {
			return entered.await(PATIENCE_SECONDS, TimeUnit.SECONDS);
		}

		void release() {
			release.countDown();
		}
	}

	final FakeChainSource fake;
	final Map<String, EthSourceException.Reason> fail =
			new ConcurrentHashMap<>();
	final List<String> log = Collections.synchronizedList(new ArrayList<>());
	final List<String> receiptsAsked =
			Collections.synchronizedList(new ArrayList<>());
	final AtomicInteger inFlight = new AtomicInteger();
	final AtomicInteger most = new AtomicInteger();
	volatile long pauseMs;
	private final Map<String, Hold> holds = new ConcurrentHashMap<>();

	EthGatedSource(FakeChainSource fake) {
		this.fake = fake;
	}

	Hold hold(String method) {
		Hold h = new Hold();
		holds.put(method, h);
		return h;
	}

	int count(String method) {
		int n = 0;
		synchronized (log) {
			for (String m : log) if (m.equals(method)) n++;
		}
		return n;
	}

	private interface Ask<T> {
		T ask() throws EthSourceException;
	}

	private <T> T gate(String method, @Nullable String detail, Ask<T> ask)
			throws EthSourceException {
		log.add(method);
		int now = inFlight.incrementAndGet();
		most.accumulateAndGet(now, Math::max);
		try {
			Hold h = holds.remove(method);
			if (h != null) {
				h.entered.countDown();
				try {
					if (!h.release.await(PATIENCE_SECONDS, TimeUnit.SECONDS)) {
						throw new AssertionError("held too long: " + method);
					}
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
			long pause = pauseMs;
			if (pause > 0) {
				try {
					Thread.sleep(pause);
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
			EthSourceException.Reason r = fail.get(method);
			if (r == null && detail != null) r = fail.get(detail);
			if (r != null) throw new EthSourceException(r);
			synchronized (fake) {
				return ask.ask();
			}
		} finally {
			inFlight.decrementAndGet();
		}
	}

	static String selector(byte[] data) {
		return "call:" + Hex.toHexString(Arrays.copyOf(data, 4));
	}

	@Override
	public BigInteger chainId() throws EthSourceException {
		return gate("chainId", null, fake::chainId);
	}

	@Override
	public BigInteger head() throws EthSourceException {
		return gate("head", null, fake::head);
	}

	@Override
	public BigInteger finalizedBlock() throws EthSourceException {
		return gate("finalized", null, fake::finalizedBlock);
	}

	@Override
	public BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException {
		return gate("balance", null, () -> fake.balance(owner, block));
	}

	@Override
	public byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException {
		return gate("call", selector(data), () -> fake.call(to, data, block));
	}

	@Override
	public byte[] code(EthAddress address) throws EthSourceException {
		return gate("code", null, () -> fake.code(address));
	}

	@Override
	public Nonces nonces(EthAddress owner, int unconsumedOwn)
			throws EthSourceException {
		return gate("nonces", null, () -> fake.nonces(owner, unconsumedOwn));
	}

	@Override
	public Fees fees() throws EthSourceException {
		return gate("fees", null, fake::fees);
	}

	@Override
	public BigInteger simulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) throws EthSourceException {
		return gate("simulate", null,
				() -> fake.simulate(from, to, value, data));
	}

	@Nullable
	@Override
	public Receipt receipt(byte[] txHash) throws EthSourceException {
		receiptsAsked.add(Hex.toHexString(txHash));
		return gate("receipt", null, () -> fake.receipt(txHash));
	}

	@Override
	public int maxLogRange() {
		return fake.maxLogRange();
	}

	@Override
	public List<Log> transferLogs(List<EthAddress> contracts,
			@Nullable EthAddress from, @Nullable EthAddress to,
			BigInteger fromBlock, BigInteger toBlock)
			throws EthSourceException {
		return gate("logs", null, () -> fake.transferLogs(contracts, from, to,
				fromBlock, toBlock));
	}

	@Override
	public Broadcast broadcast(byte[] signedTx) {
		try {
			return gate("broadcast", null, () -> fake.broadcast(signedTx));
		} catch (EthSourceException e) {
			return new Broadcast(Broadcast.Outcome.UNCERTAIN, null);
		}
	}

	@Override
	public long blockTime(BigInteger block) throws EthSourceException {
		return gate("blockTime", null, () -> fake.blockTime(block));
	}

	@Override
	public BlockMoves blockMoves(EthAddress owner, BigInteger block,
			BigInteger floor) throws EthSourceException {
		return gate("moves", null, () -> fake.blockMoves(owner, block, floor));
	}
}
