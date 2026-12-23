package com.professor.zerion.android.vault.wallet.eth;

import org.bouncycastle.util.encoders.Hex;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.annotation.Nullable;

final class FakeChainSource implements EthChainSource {

	static final BigInteger GWEI = BigInteger.valueOf(1_000_000_000L);

	BigInteger chainId = BigInteger.ONE;
	BigInteger head = BigInteger.valueOf(1000);
	BigInteger finalized = BigInteger.valueOf(900);
	final Map<EthAddress, BigInteger> balances = new HashMap<>();
	final Map<String, byte[]> calls = new HashMap<>();
	final Map<EthAddress, byte[]> codes = new HashMap<>();
	final Map<EthAddress, TreeMap<BigInteger, BigInteger>> balanceSteps =
			new HashMap<>();
	final Map<String, TreeMap<BigInteger, byte[]>> callSteps = new HashMap<>();
	final List<BigInteger> callBlocks = new ArrayList<>();
	Nonces nonces = new Nonces(BigInteger.ZERO, BigInteger.ZERO,
			BigInteger.ZERO);
	Fees fees = new Fees(GWEI.multiply(BigInteger.TEN), GWEI,
			GWEI.multiply(BigInteger.valueOf(2)), false);
	BigInteger estimate = BigInteger.valueOf(21_000);
	final Map<String, Receipt> receipts = new HashMap<>();
	final Set<String> unknownReceipts = new HashSet<>();
	final List<Log> logs = new ArrayList<>();
	Broadcast.Outcome outcome = Broadcast.Outcome.ACCEPTED;
	boolean echoOther;
	final List<byte[]> broadcasts = new ArrayList<>();
	final Set<String> failing = new HashSet<>();
	EthSourceException.Reason failure = EthSourceException.Reason.DISAGREE;
	int callCount;
	int logRange = 100;
	final List<BigInteger> balanceBlocks = new ArrayList<>();
	final List<Integer> unconsumed = new ArrayList<>();
	final List<BigInteger[]> logRanges = new ArrayList<>();
	final List<EthAddress> touched = new ArrayList<>();
	final List<String> asked = new ArrayList<>();
	final List<List<EthAddress>> logContracts = new ArrayList<>();
	@Nullable
	Runnable onBroadcast;
	@Nullable
	Runnable onCode;
	final Map<String, Runnable> during = new HashMap<>();

	private void gate(String method) throws EthSourceException {
		callCount++;
		Runnable then = during.remove(method);
		if (then != null) then.run();
		if (failing.contains(method) || failing.contains("*")) {
			throw new EthSourceException(failure);
		}
	}

	static String key(EthAddress to, byte[] data) {
		return to.toLowerHex() + ":" + Hex.toHexString(data);
	}

	static String selectorKey(EthAddress to, byte[] data) {
		return to.toLowerHex() + ":" + Hex.toHexString(Arrays.copyOf(data, 4));
	}

	void answer(EthAddress to, byte[] data, byte[] result) {
		calls.put(key(to, data), result);
	}

	void answerAll(EthAddress to, byte[] selectorData, byte[] result) {
		calls.put(selectorKey(to, selectorData) + "*", result);
	}

	static byte[] word(long v) {
		return Abi.uint256Word(BigInteger.valueOf(v));
	}

	static byte[] word(BigInteger v) {
		return Abi.uint256Word(v);
	}

	static byte[] string(String s) {
		byte[] b = s.getBytes(StandardCharsets.US_ASCII);
		int padded = ((b.length + 31) / 32) * 32;
		byte[] out = new byte[64 + padded];
		System.arraycopy(word(32), 0, out, 0, 32);
		System.arraycopy(word(b.length), 0, out, 32, 32);
		System.arraycopy(b, 0, out, 64, b.length);
		return out;
	}

	void token(EthTokens.Token t, int decimals, String symbol) {
		codes.put(t.contract, new byte[] {0x60, 0x60});
		answer(t.contract, Erc20Calls.decimals(), word(decimals));
		answer(t.contract, Erc20Calls.symbol(), string(symbol));
	}

	void tokensOk() {
		token(EthTokens.DAI, 18, "DAI");
		token(EthTokens.USDT, 6, "USDT");
		usdt(false, false, 0, 0, false);
		answerAll(EthTokens.USDT.contract,
				Erc20Calls.isBlackListed(EthTokens.USDT.contract), word(0));
		token(EthTokens.USDC, 6, "USDC");
		usdc(false);
		answerAll(EthTokens.USDC.contract,
				Erc20Calls.isBlacklisted(EthTokens.USDC.contract), word(0));
		answerAll(EthTokens.USDC.contract,
				Erc20Calls.balanceOf(EthTokens.USDC.contract), word(0));
	}

	void usdc(boolean paused) {
		answer(EthTokens.USDC.contract, Erc20Calls.paused(),
				word(paused ? 1 : 0));
	}

	void usdt(boolean deprecated, boolean upgraded, long rate, long maxFee,
			boolean paused) {
		EthAddress c = EthTokens.USDT.contract;
		answer(c, Erc20Calls.deprecated(), word(deprecated ? 1 : 0));
		answer(c, Erc20Calls.upgradedAddress(), upgraded
				? Abi.addressWord(EthTokens.DAI.contract) : word(0));
		answer(c, Erc20Calls.basisPointsRate(), word(rate));
		answer(c, Erc20Calls.maximumFee(), word(maxFee));
		answer(c, Erc20Calls.paused(), word(paused ? 1 : 0));
	}

	void tokenBalance(EthTokens.Token t, EthAddress owner, BigInteger v) {
		answer(t.contract, Erc20Calls.balanceOf(owner), word(v));
	}

	void balanceFrom(EthAddress owner, long block, BigInteger v) {
		TreeMap<BigInteger, BigInteger> steps = balanceSteps.get(owner);
		if (steps == null) {
			steps = new TreeMap<>();
			balanceSteps.put(owner, steps);
		}
		steps.put(BigInteger.valueOf(block), v);
	}

	void tokenBalanceFrom(EthTokens.Token t, EthAddress owner, long block,
			BigInteger v) {
		String k = key(t.contract, Erc20Calls.balanceOf(owner));
		TreeMap<BigInteger, byte[]> steps = callSteps.get(k);
		if (steps == null) {
			steps = new TreeMap<>();
			callSteps.put(k, steps);
		}
		steps.put(BigInteger.valueOf(block), word(v));
	}

	@Override
	public BigInteger chainId() throws EthSourceException {
		gate("chainId");
		return chainId;
	}

	@Override
	public BigInteger head() throws EthSourceException {
		gate("head");
		return head;
	}

	final Map<BigInteger, Long> blockTimes = new HashMap<>();
	final List<BigInteger> blockTimeReads = new ArrayList<>();

	@Override
	public long blockTime(BigInteger block) throws EthSourceException {
		gate("blockTime");
		blockTimeReads.add(block);
		Long seconds = blockTimes.get(block);
		if (seconds == null) {
			throw new EthSourceException(
					EthSourceException.Reason.UNREACHABLE);
		}
		return seconds;
	}

	final Map<BigInteger, List<Received>> received = new HashMap<>();
	final Map<BigInteger, List<byte[]>> sentBy = new HashMap<>();
	final List<BigInteger> moveReads = new ArrayList<>();
	final Set<BigInteger> disputed = new HashSet<>();

	void received(long block, byte[] txHash, EthAddress from,
			BigInteger value, byte blockTag) {
		byte[] blockHash = new byte[32];
		Arrays.fill(blockHash, blockTag);
		BigInteger at = BigInteger.valueOf(block);
		List<Received> known = received.get(at);
		if (known == null) {
			known = new ArrayList<>();
			received.put(at, known);
		}
		known.add(new Received(txHash, blockHash, at, from, value));
		receipt(txHash, 1, block, blockTag, new ArrayList<>());
	}

	void ownSent(long block, byte[] txHash) {
		BigInteger at = BigInteger.valueOf(block);
		List<byte[]> known = sentBy.get(at);
		if (known == null) {
			known = new ArrayList<>();
			sentBy.put(at, known);
		}
		known.add(txHash.clone());
	}

	@Override
	public BlockMoves blockMoves(EthAddress owner, BigInteger block,
			BigInteger floor) throws EthSourceException {
		gate("moves");
		moveReads.add(block);
		if (disputed.contains(block)) {
			throw new EthSourceException(EthSourceException.Reason.DISAGREE);
		}
		List<Received> in = new ArrayList<>();
		List<Received> known = received.get(block);
		if (known != null) {
			for (Received r : known) {
				if (r.value.compareTo(floor) >= 0) in.add(r);
			}
		}
		List<byte[]> out = sentBy.get(block);
		return new BlockMoves(in, out == null ? new ArrayList<>() : out);
	}

	@Override
	public BigInteger finalizedBlock() throws EthSourceException {
		gate("finalized");
		return finalized;
	}

	@Override
	public BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException {
		gate("balance");
		balanceBlocks.add(block);
		TreeMap<BigInteger, BigInteger> steps = balanceSteps.get(owner);
		if (steps != null) {
			Map.Entry<BigInteger, BigInteger> at = steps.floorEntry(block);
			return at == null ? BigInteger.ZERO : at.getValue();
		}
		BigInteger v = balances.get(owner);
		return v == null ? BigInteger.ZERO : v;
	}

	@Override
	public byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException {
		gate("call");
		touched.add(to);
		asked.add(key(to, data));
		if (block != null) callBlocks.add(block);
		TreeMap<BigInteger, byte[]> steps = callSteps.get(key(to, data));
		if (steps != null) {
			Map.Entry<BigInteger, byte[]> at = steps.floorEntry(
					block == null ? head : block);
			return at == null ? word(0) : at.getValue().clone();
		}
		byte[] r = calls.get(key(to, data));
		if (r == null) r = calls.get(selectorKey(to, data) + "*");
		if (r == null) {
			throw new EthSourceException(EthSourceException.Reason.REVERTED);
		}
		return r.clone();
	}

	@Override
	public byte[] code(EthAddress address) throws EthSourceException {
		gate("code");
		touched.add(address);
		Runnable hook = onCode;
		onCode = null;
		if (hook != null) hook.run();
		byte[] c = codes.get(address);
		return c == null ? new byte[0] : c.clone();
	}

	@Override
	public Nonces nonces(EthAddress owner, int unconsumedOwn)
			throws EthSourceException {
		gate("nonces");
		unconsumed.add(unconsumedOwn);
		return nonces;
	}

	int noncesDiffered;

	@Override
	public void noncesDiffered() {
		noncesDiffered++;
	}

	@Override
	public Fees fees() throws EthSourceException {
		gate("fees");
		return fees;
	}

	@Override
	public BigInteger simulate(EthAddress from, EthAddress to,
			BigInteger value, byte[] data) throws EthSourceException {
		gate("simulate");
		return estimate;
	}

	@Nullable
	@Override
	public Receipt receipt(byte[] txHash) throws EthSourceException {
		gate("receipt");
		String k = Hex.toHexString(txHash);
		if (unknownReceipts.contains(k)) {
			throw new EthSourceException(EthSourceException.Reason.DISAGREE);
		}
		return receipts.get(k);
	}

	@Override
	public int maxLogRange() {
		return logRange;
	}

	@Override
	public List<Log> transferLogs(List<EthAddress> contracts,
			@Nullable EthAddress from, @Nullable EthAddress to,
			BigInteger fromBlock, BigInteger toBlock)
			throws EthSourceException {
		gate("logs");
		logRanges.add(new BigInteger[] {fromBlock, toBlock});
		logContracts.add(new ArrayList<>(contracts));
		touched.addAll(contracts);
		if (toBlock.subtract(fromBlock).compareTo(
				BigInteger.valueOf(logRange)) >= 0) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		List<Log> out = new ArrayList<>();
		for (Log l : logs) {
			if (l.topics.size() != 3) {
				out.add(l);
				continue;
			}
			if (EthTokens.byContract(l.address) != null
					&& !contracts.contains(l.address)) {
				continue;
			}
			if (from != null && !Arrays.equals(l.topics.get(1),
					Abi.addressWord(from))) {
				continue;
			}
			if (to != null && !Arrays.equals(l.topics.get(2),
					Abi.addressWord(to))) {
				continue;
			}
			if (l.blockNumber.compareTo(fromBlock) < 0
					|| l.blockNumber.compareTo(toBlock) > 0) {
				continue;
			}
			out.add(l);
		}
		return out;
	}

	@Override
	public Broadcast broadcast(byte[] signedTx) {
		broadcasts.add(signedTx.clone());
		Runnable hook = onBroadcast;
		if (hook != null) hook.run();
		byte[] hash = Keccak.hash(signedTx);
		if (echoOther) hash[0] ^= 1;
		return new Broadcast(outcome,
				outcome == Broadcast.Outcome.ACCEPTED ? hash : null);
	}

	static Log transferLog(EthTokens.Token t, EthAddress from, EthAddress to,
			BigInteger amount, byte[] txHash, long index, long block) {
		List<byte[]> topics = new ArrayList<>();
		topics.add(EthTokens.transferTopic());
		topics.add(Abi.addressWord(from));
		topics.add(Abi.addressWord(to));
		return new Log(t.contract, topics, word(amount), txHash, index,
				BigInteger.valueOf(block));
	}

	static Log approvalLog(EthTokens.Token t, EthAddress owner,
			EthAddress spender, BigInteger amount, byte[] txHash, long block) {
		List<byte[]> topics = new ArrayList<>();
		topics.add(EthTokens.approvalTopic());
		topics.add(Abi.addressWord(owner));
		topics.add(Abi.addressWord(spender));
		return new Log(t.contract, topics, word(amount), txHash, 0,
				BigInteger.valueOf(block));
	}

	void receipt(byte[] txHash, int status, long block, byte blockTag,
			List<Log> receiptLogs) {
		byte[] blockHash = new byte[32];
		Arrays.fill(blockHash, blockTag);
		receipts.put(Hex.toHexString(txHash), new Receipt(txHash, status,
				BigInteger.valueOf(block), blockHash,
				BigInteger.valueOf(21_000), GWEI.multiply(BigInteger.TEN),
				receiptLogs));
	}
}
