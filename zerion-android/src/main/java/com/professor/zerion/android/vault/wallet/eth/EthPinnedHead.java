package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthPinnedHead implements EthChainSource {

	private final EthChainSource source;
	private final BigInteger head;

	EthPinnedHead(EthChainSource source, BigInteger head) {
		if (head.signum() < 0) throw new IllegalArgumentException("head");
		this.source = source;
		this.head = head;
	}

	@Override
	public BigInteger chainId() throws EthSourceException {
		return source.chainId();
	}

	@Override
	public BigInteger head() {
		return head;
	}

	@Override
	public BigInteger finalizedBlock() throws EthSourceException {
		return source.finalizedBlock();
	}

	@Override
	public BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException {
		return source.balance(owner, block);
	}

	@Override
	public byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException {
		return source.call(to, data, block);
	}

	@Override
	public byte[] code(EthAddress address) throws EthSourceException {
		return source.code(address);
	}

	@Override
	public Nonces nonces(EthAddress owner, int unconsumedOwn)
			throws EthSourceException {
		return source.nonces(owner, unconsumedOwn);
	}

	@Override
	public void noncesDiffered() {
		source.noncesDiffered();
	}

	@Override
	public Fees fees() throws EthSourceException {
		return source.fees();
	}

	@Override
	public BigInteger simulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) throws EthSourceException {
		return source.simulate(from, to, value, data);
	}

	@Nullable
	@Override
	public Receipt receipt(byte[] txHash) throws EthSourceException {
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
		source.together(questions);
	}
}
