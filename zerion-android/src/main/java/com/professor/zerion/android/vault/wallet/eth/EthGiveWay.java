package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthGiveWay implements EthChainSource {

	private final EthChainSource source;
	private final EthTurn turn;
	private final boolean firm;
	private final boolean toCallers;
	private volatile boolean gaveWay;

	EthGiveWay(EthChainSource source, EthTurn turn, boolean firm,
			boolean toCallers) {
		this.source = source;
		this.turn = turn;
		this.firm = firm;
		this.toCallers = toCallers;
	}

	boolean gaveWay() {
		return gaveWay;
	}

	private boolean refused() {
		if (firm) return false;
		if (gaveWay) return true;
		if (toCallers ? turn.anyoneWaits() : turn.userWaits()) {
			gaveWay = true;
			return true;
		}
		return false;
	}

	private void pass() throws EthSourceException {
		if (refused()) {
			throw new EthSourceException(EthSourceException.Reason.UNREACHABLE);
		}
	}

	@Override
	public BigInteger chainId() throws EthSourceException {
		pass();
		return source.chainId();
	}

	@Override
	public BigInteger head() throws EthSourceException {
		pass();
		return source.head();
	}

	@Override
	public BigInteger finalizedBlock() throws EthSourceException {
		pass();
		return source.finalizedBlock();
	}

	@Override
	public BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException {
		pass();
		return source.balance(owner, block);
	}

	@Override
	public byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException {
		pass();
		return source.call(to, data, block);
	}

	@Override
	public byte[] code(EthAddress address) throws EthSourceException {
		pass();
		return source.code(address);
	}

	@Override
	public Nonces nonces(EthAddress owner, int unconsumedOwn)
			throws EthSourceException {
		pass();
		return source.nonces(owner, unconsumedOwn);
	}

	@Override
	public Fees fees() throws EthSourceException {
		pass();
		return source.fees();
	}

	@Override
	public BigInteger simulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) throws EthSourceException {
		pass();
		return source.simulate(from, to, value, data);
	}

	@Nullable
	@Override
	public Receipt receipt(byte[] txHash) throws EthSourceException {
		pass();
		return source.receipt(txHash);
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
		pass();
		return source.transferLogs(contracts, from, to, fromBlock, toBlock);
	}

	@Override
	public Broadcast broadcast(byte[] signedTx) {
		return source.broadcast(signedTx);
	}

	@Override
	public long blockTime(BigInteger block) throws EthSourceException {
		pass();
		return source.blockTime(block);
	}

	@Override
	public BlockMoves blockMoves(EthAddress owner, BigInteger block,
			BigInteger floor) throws EthSourceException {
		pass();
		return source.blockMoves(owner, block, floor);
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
		return source.readAll(queries);
	}

	@Override
	public void together(List<Runnable> questions) {
		source.together(questions);
	}
}
