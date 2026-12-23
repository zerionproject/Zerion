package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.TorJsonClient;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthGiveWay implements EthChainSource, EthTurn.Holder {

	static final long FIRM_GRACE_MS = 3_000;

	private static final class Clock {
		static final ScheduledExecutorService TIMER = timer();

		private static ScheduledExecutorService timer() {
			ScheduledThreadPoolExecutor e = new ScheduledThreadPoolExecutor(1,
					r -> {
						Thread t = new Thread(r, "EthGiveWay");
						t.setDaemon(true);
						return t;
					});
			e.setRemoveOnCancelPolicy(true);
			return e;
		}
	}

	private interface Question<T> {
		T ask() throws EthSourceException;
	}

	private final EthChainSource source;
	private final EthTurn turn;
	private final boolean firm;
	private final boolean toCallers;
	private final long graceMs;
	private final TorJsonClient.Stop stop = new TorJsonClient.Stop();
	private final AtomicBoolean hurried = new AtomicBoolean();
	private volatile boolean gaveWay;

	EthGiveWay(EthChainSource source, EthTurn turn, boolean firm,
			boolean toCallers) {
		this(source, turn, firm, toCallers, FIRM_GRACE_MS);
	}

	EthGiveWay(EthChainSource source, EthTurn turn, boolean firm,
			boolean toCallers, long graceMs) {
		this.source = source;
		this.turn = turn;
		this.firm = firm;
		this.toCallers = toCallers;
		this.graceMs = graceMs;
	}

	boolean gaveWay() {
		return gaveWay;
	}

	@Override
	public void someoneWaits(boolean user) {
		if (!user && !toCallers) return;
		if (!firm) {
			end();
			return;
		}
		if (!hurried.compareAndSet(false, true)) return;
		Clock.TIMER.schedule(() -> {
			if (turn.heldBy(this)) end();
		}, graceMs, TimeUnit.MILLISECONDS);
	}

	private void end() {
		gaveWay = true;
		stop.stop();
	}

	private boolean refused() {
		if (gaveWay) return true;
		if (firm) return false;
		if (toCallers ? turn.anyoneWaits() : turn.userWaits()) {
			gaveWay = true;
			return true;
		}
		return false;
	}

	private <T> T asked(Question<T> question) throws EthSourceException {
		if (refused()) {
			throw new EthSourceException(EthSourceException.Reason.UNREACHABLE);
		}
		TorJsonClient.Stop outer = EthStop.enter(stop);
		try {
			return question.ask();
		} finally {
			EthStop.leave(outer);
		}
	}

	@Override
	public BigInteger chainId() throws EthSourceException {
		return asked(source::chainId);
	}

	@Override
	public BigInteger head() throws EthSourceException {
		return asked(source::head);
	}

	@Override
	public BigInteger finalizedBlock() throws EthSourceException {
		return asked(source::finalizedBlock);
	}

	@Override
	public BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException {
		return asked(() -> source.balance(owner, block));
	}

	@Override
	public byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException {
		return asked(() -> source.call(to, data, block));
	}

	@Override
	public byte[] code(EthAddress address) throws EthSourceException {
		return asked(() -> source.code(address));
	}

	@Override
	public Nonces nonces(EthAddress owner, int unconsumedOwn)
			throws EthSourceException {
		return asked(() -> source.nonces(owner, unconsumedOwn));
	}

	@Override
	public void noncesDiffered() {
		source.noncesDiffered();
	}

	@Override
	public Fees fees() throws EthSourceException {
		return asked(source::fees);
	}

	@Override
	public BigInteger simulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) throws EthSourceException {
		return asked(() -> source.simulate(from, to, value, data));
	}

	@Nullable
	@Override
	public Receipt receipt(byte[] txHash) throws EthSourceException {
		if (refused()) {
			throw new EthSourceException(EthSourceException.Reason.UNREACHABLE);
		}
		TorJsonClient.Stop outer = EthStop.enter(stop);
		try {
			return source.receipt(txHash);
		} finally {
			EthStop.leave(outer);
		}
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
		return asked(() -> source.transferLogs(contracts, from, to, fromBlock,
				toBlock));
	}

	@Override
	public Broadcast broadcast(byte[] signedTx) {
		TorJsonClient.Stop outer = EthStop.enter(null);
		try {
			return source.broadcast(signedTx);
		} finally {
			EthStop.leave(outer);
		}
	}

	@Override
	public long blockTime(BigInteger block) throws EthSourceException {
		return asked(() -> source.blockTime(block));
	}

	@Override
	public BlockMoves blockMoves(EthAddress owner, BigInteger block,
			BigInteger floor) throws EthSourceException {
		return asked(() -> source.blockMoves(owner, block, floor));
	}

	@Override
	public List<Answer> readAll(List<Query> queries) {
		if (refused()) {
			List<Answer> out = new ArrayList<>();
			for (int i = 0; i < queries.size(); i++) {
				out.add(Answer.failed(new EthSourceException(
						EthSourceException.Reason.UNREACHABLE)));
			}
			return out;
		}
		TorJsonClient.Stop outer = EthStop.enter(stop);
		try {
			return source.readAll(queries);
		} finally {
			EthStop.leave(outer);
		}
	}

	@Override
	public void together(List<Runnable> questions) {
		source.together(questions);
	}
}
