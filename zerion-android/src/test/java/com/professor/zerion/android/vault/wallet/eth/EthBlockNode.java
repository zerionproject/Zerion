package com.professor.zerion.android.vault.wallet.eth;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nullable;

final class EthBlockNode implements EthNetFake.Handler {

	interface Refusal {
		boolean refuses(String method, List<Object> params);
	}

	static final class Moved {

		final EthTokens.Token token;
		final EthAddress from;
		final EthAddress to;
		final BigInteger amount;
		final byte[] txHash;
		final long index;
		final long block;

		Moved(EthTokens.Token token, EthAddress from, EthAddress to,
				BigInteger amount, byte[] txHash, long index, long block) {
			this.token = token;
			this.from = from;
			this.to = to;
			this.amount = amount;
			this.txHash = txHash.clone();
			this.index = index;
			this.block = block;
		}
	}

	final EthNetFake.Node base = new EthNetFake.Node();
	final TreeMap<Long, BigInteger> wei = new TreeMap<>();
	final Map<String, TreeMap<Long, BigInteger>> held = new HashMap<>();
	final List<Moved> moved = new ArrayList<>();
	final Map<String, String> receipts = new HashMap<>();
	final Map<String, String> plain = new HashMap<>();
	final Map<Long, List<String>> plainByBlock = new HashMap<>();
	@Nullable
	volatile Refusal refusal;

	EthBlockNode() {
		base.code = "0x6060";
		base.estimate = BigInteger.valueOf(21_000);
		base.answer(EthTokens.DAI.contract, Erc20Calls.decimals(),
				FakeChainSource.word(18));
		base.answer(EthTokens.DAI.contract, Erc20Calls.symbol(),
				FakeChainSource.string("DAI"));
		base.answer(EthTokens.USDT.contract, Erc20Calls.decimals(),
				FakeChainSource.word(6));
		base.answer(EthTokens.USDT.contract, Erc20Calls.symbol(),
				FakeChainSource.string("USDT"));
		base.answer(EthTokens.USDC.contract, Erc20Calls.decimals(),
				FakeChainSource.word(6));
		base.answer(EthTokens.USDC.contract, Erc20Calls.symbol(),
				FakeChainSource.string("USDC"));
	}

	static String callKey(EthAddress to, byte[] data) {
		return to.toLowerHex() + ":" + EthRpc.hex(data);
	}

	synchronized void weiFrom(long block, BigInteger v) {
		wei.put(block, v);
	}

	synchronized void heldFrom(EthTokens.Token t, EthAddress owner,
			long block, BigInteger v) {
		String k = callKey(t.contract, Erc20Calls.balanceOf(owner));
		TreeMap<Long, BigInteger> steps = held.get(k);
		if (steps == null) {
			steps = new TreeMap<>();
			held.put(k, steps);
		}
		steps.put(block, v);
	}

	synchronized void mined(EthAddress from, byte[] txHash, long block,
			List<Moved> logs) {
		StringBuilder sb = new StringBuilder("{\"transactionHash\":");
		sb.append(EthNetFake.hex(txHash)).append(",\"blockHash\":")
				.append(EthNetFake.hex(base.blockHash))
				.append(",\"blockNumber\":").append(EthNetFake.q(block))
				.append(",\"status\":\"0x1\",\"gasUsed\":")
				.append(EthNetFake.q(21_000))
				.append(",\"effectiveGasPrice\":").append(EthNetFake.q(3))
				.append(",\"from\":\"").append(from.toLowerHex())
				.append("\",\"to\":null,\"logs\":[");
		for (int i = 0; i < logs.size(); i++) {
			if (i > 0) sb.append(',');
			sb.append(json(logs.get(i)));
		}
		sb.append("]}");
		receipts.put(EthRpc.hex(txHash), sb.toString());
	}

	synchronized void paid(EthAddress from, EthAddress to, BigInteger value,
			byte[] txHash, long block) {
		String tx = "{\"hash\":" + EthNetFake.hex(txHash)
				+ ",\"nonce\":\"0x1\",\"from\":\"" + from.toLowerHex()
				+ "\",\"to\":\"" + to.toLowerHex() + "\",\"value\":"
				+ EthNetFake.q(value) + ",\"input\":\"0x\",\"gas\":"
				+ EthNetFake.q(21_000) + ",\"blockNumber\":"
				+ EthNetFake.q(block) + ",\"blockHash\":"
				+ EthNetFake.hex(base.blockHash) + "}";
		plain.put(EthRpc.hex(txHash), tx);
		List<String> known = plainByBlock.get(block);
		if (known == null) {
			known = new ArrayList<>();
			plainByBlock.put(block, known);
		}
		known.add(tx);
		receipts.put(EthRpc.hex(txHash), "{\"transactionHash\":"
				+ EthNetFake.hex(txHash) + ",\"blockHash\":"
				+ EthNetFake.hex(base.blockHash) + ",\"blockNumber\":"
				+ EthNetFake.q(block) + ",\"status\":\"0x1\",\"gasUsed\":"
				+ EthNetFake.q(21_000) + ",\"effectiveGasPrice\":"
				+ EthNetFake.q(3) + ",\"from\":\"" + from.toLowerHex()
				+ "\",\"to\":\"" + to.toLowerHex() + "\",\"logs\":[]}");
	}

	private String fullBlock(long number) {
		StringBuilder sb = new StringBuilder("{\"number\":")
				.append(EthNetFake.q(number)).append(",\"hash\":")
				.append(EthNetFake.hex(base.blockHash))
				.append(",\"timestamp\":")
				.append(EthNetFake.q(base.blockTimestamp))
				.append(",\"transactions\":[");
		List<String> known = plainByBlock.get(number);
		if (known != null) {
			for (int i = 0; i < known.size(); i++) {
				if (i > 0) sb.append(',');
				sb.append(known.get(i));
			}
		}
		return sb.append("]}").toString();
	}

	private String json(Moved m) {
		return "{\"address\":\"" + m.token.contract.toLowerHex()
				+ "\",\"topics\":[" + EthNetFake.hex(EthTokens.transferTopic())
				+ "," + EthNetFake.hex(Abi.addressWord(m.from)) + ","
				+ EthNetFake.hex(Abi.addressWord(m.to)) + "],\"data\":"
				+ EthNetFake.hex(Abi.uint256Word(m.amount))
				+ ",\"blockNumber\":" + EthNetFake.q(m.block)
				+ ",\"blockHash\":" + EthNetFake.hex(base.blockHash)
				+ ",\"transactionHash\":" + EthNetFake.hex(m.txHash)
				+ ",\"logIndex\":" + EthNetFake.q(m.index)
				+ ",\"removed\":false}";
	}

	private long block(Object param) {
		String s = String.valueOf(param);
		if (!s.startsWith("0x")) return base.head;
		return Long.parseLong(s.substring(2), 16);
	}

	private static BigInteger at(TreeMap<Long, BigInteger> steps, long block) {
		Map.Entry<Long, BigInteger> e = steps.floorEntry(block);
		return e == null ? BigInteger.ZERO : e.getValue();
	}

	private String logs(Map<?, ?> filter) {
		long from = block(filter.get("fromBlock"));
		long to = block(filter.get("toBlock"));
		List<?> addresses = (List<?>) filter.get("address");
		List<?> topics = (List<?>) filter.get("topics");
		StringBuilder sb = new StringBuilder("[");
		boolean first = true;
		for (Moved m : moved) {
			if (m.block < from || m.block > to) continue;
			if (!addresses.contains(m.token.contract.toLowerHex())) continue;
			if (!matches(topics, 1, m.from) || !matches(topics, 2, m.to)) {
				continue;
			}
			if (!first) sb.append(',');
			first = false;
			sb.append(json(m));
		}
		return sb.append(']').toString();
	}

	private static boolean matches(List<?> topics, int i, EthAddress want) {
		if (topics.size() <= i || !(topics.get(i) instanceof String)) {
			return true;
		}
		return topics.get(i).equals(EthRpc.hex(Abi.addressWord(want)));
	}

	@Nullable
	@Override
	public synchronized String reply(String method, List<Object> params,
			long id) {
		Refusal r = refusal;
		if (r != null && r.refuses(method, params)) {
			return EthNetFake.error(id, -32005, "limit");
		}
		if (base.down) return null;
		switch (method) {
			case "eth_getBalance":
				if (wei.isEmpty()) break;
				return EthNetFake.result(id, EthNetFake.q(at(wei,
						block(params.get(1)))));
			case "eth_call": {
				Object call = params.get(0);
				if (!(call instanceof Map)) break;
				Map<?, ?> o = (Map<?, ?>) call;
				TreeMap<Long, BigInteger> steps = held.get(o.get("to") + ":"
						+ o.get("data"));
				if (steps == null) break;
				return EthNetFake.result(id, EthNetFake.hex(Abi.uint256Word(
						at(steps, block(params.get(1))))));
			}
			case "eth_getLogs":
				return EthNetFake.result(id, logs((Map<?, ?>) params.get(0)));
			case "eth_getTransactionReceipt": {
				String rc = receipts.get(String.valueOf(params.get(0)));
				return EthNetFake.result(id, rc == null ? "null" : rc);
			}
			case "eth_getTransactionByHash": {
				String tx = plain.get(String.valueOf(params.get(0)));
				return EthNetFake.result(id, tx == null ? "null" : tx);
			}
			case "eth_getBlockByNumber":
				if (params.size() == 2
						&& Boolean.TRUE.equals(params.get(1))) {
					return EthNetFake.result(id,
							fullBlock(block(params.get(0))));
				}
				break;
			default:
				break;
		}
		return base.reply(method, params, id);
	}
}
