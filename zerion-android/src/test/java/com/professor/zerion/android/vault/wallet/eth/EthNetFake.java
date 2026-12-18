package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.StrictJson;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

final class EthNetFake implements EthRpc.Transport {

	interface Handler {
		@Nullable
		String reply(String method, List<Object> params, long id);
	}

	static final class Call {
		final String url;
		final String body;
		final String tag;
		final int maxBody;
		final String method;
		final List<Object> params;

		Call(String url, String body, String tag, int maxBody, String method,
				List<Object> params) {
			this.url = url;
			this.body = body;
			this.tag = tag;
			this.maxBody = maxBody;
			this.method = method;
			this.params = params;
		}
	}

	final Map<String, Handler> handlers = new HashMap<>();
	final List<Call> calls = new ArrayList<>();

	EthNetFake on(String url, Handler h) {
		handlers.put(url, h);
		return this;
	}

	@Nullable
	@Override
	public synchronized String post(String url, String body, String tag,
			int maxBody) {
		Map<String, Object> req;
		try {
			req = StrictJson.object(StrictJson.parse(body));
			String method = StrictJson.string(req.get("method"));
			List<Object> params = StrictJson.array(req.get("params"));
			long id = ((BigDecimal) req.get("id")).longValueExact();
			calls.add(new Call(url, body, tag, maxBody, method, params));
			Handler h = handlers.get(url);
			if (h == null) return null;
			return h.reply(method, params, id);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	List<Call> callsTo(String url) {
		List<Call> out = new ArrayList<>();
		for (Call c : calls) if (c.url.equals(url)) out.add(c);
		return out;
	}

	static String result(long id, String rawJson) {
		return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":" + rawJson
				+ "}";
	}

	static String error(long id, long code, String message) {
		return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"error\":{\"code\":"
				+ code + ",\"message\":\"" + message + "\"}}";
	}

	static String errorWithData(long id, long code, String message,
			String data) {
		return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"error\":{\"code\":"
				+ code + ",\"message\":\"" + message + "\",\"data\":\"" + data
				+ "\"}}";
	}

	static String q(long v) {
		return "\"0x" + Long.toHexString(v) + "\"";
	}

	static String q(BigInteger v) {
		return "\"0x" + v.toString(16) + "\"";
	}

	static String hex(byte[] b) {
		return "\"" + EthRpc.hex(b) + "\"";
	}

	static byte[] bytes(String hex) {
		String s = hex.startsWith("0x") ? hex.substring(2) : hex;
		byte[] out = new byte[s.length() / 2];
		for (int i = 0; i < out.length; i++) {
			out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
		}
		return out;
	}

	static byte[] filled(int n, int v) {
		byte[] b = new byte[n];
		java.util.Arrays.fill(b, (byte) v);
		return b;
	}

	static final class Node implements Handler {

		long chainId = 1;
		long head = 1000;
		long blockTimestamp = 1_700_000_000L;
		BigInteger balance = BigInteger.valueOf(5);
		BigInteger tokenBalance = BigInteger.valueOf(7);
		long pending = 4;
		long latest = 4;
		String code = "0x";
		String callResult = null;
		long callError = 0;
		long estimateError = 0;
		String errorData = null;
		BigInteger estimate = BigInteger.valueOf(50_000);
		String feeHistory = feeHistoryJson(new long[]{10, 10, 10, 10, 10, 10,
				10, 10, 10, 10, 10}, new long[]{2, 2, 2, 2, 2, 2, 2, 2, 2, 2},
				new long[]{3, 3, 3, 3, 3, 3, 3, 3, 3, 3});
		String receipt = "null";
		String logs = "[]";
		long finalized = 900;
		byte[] blockHash = filled(32, 0x11);
		boolean down;
		final Map<String, byte[]> callAnswers = new HashMap<>();
		final Map<String, Long> callFailures = new HashMap<>();

		void fail(EthAddress to, byte[] data, long code) {
			callFailures.put(to.toLowerHex() + ":" + EthRpc.hex(data), code);
		}

		void answer(EthAddress to, byte[] data, byte[] result) {
			callAnswers.put(to.toLowerHex() + ":" + EthRpc.hex(data), result);
		}

		private String err(long id, long code) {
			return errorData == null ? error(id, code, "nope")
					: errorWithData(id, code, "nope", errorData);
		}

		@Nullable
		@Override
		public String reply(String method, List<Object> params, long id) {
			if (down) return null;
			switch (method) {
				case "eth_chainId":
					return result(id, q(chainId));
				case "eth_blockNumber":
					return result(id, q(head));
				case "eth_getBalance":
					return result(id, q(balance));
				case "eth_getTransactionCount":
					return result(id, q("pending".equals(params.get(1))
							? pending : latest));
				case "eth_getCode":
					return result(id, "\"" + code + "\"");
				case "eth_call":
					if (callError != 0) return err(id, callError);
					Object call = params.get(0);
					if (call instanceof Map) {
						Map<?, ?> o = (Map<?, ?>) call;
						Long refused = callFailures.get(o.get("to") + ":"
								+ o.get("data"));
						if (refused != null) {
							return refused == EthCrossCheck.REVERT_CODE
									? errorWithData(id, refused,
									"execution reverted", "0x")
									: error(id, refused, "nope");
						}
						byte[] answer = callAnswers.get(o.get("to") + ":"
								+ o.get("data"));
						if (answer != null) return result(id, hex(answer));
					}
					if (callResult != null) {
						return result(id, "\"" + callResult + "\"");
					}
					byte[] w = Abi.uint256Word(tokenBalance);
					return result(id, hex(w));
				case "eth_estimateGas":
					if (estimateError != 0) return err(id, estimateError);
					return result(id, q(estimate));
				case "eth_feeHistory":
					return result(id, feeHistory);
				case "eth_getTransactionReceipt":
					return result(id, receipt);
				case "eth_getLogs":
					return result(id, logs);
				case "eth_getBlockByNumber": {
					String tag = (String) params.get(0);
					long n = "finalized".equals(tag) ? finalized
							: Long.parseLong(tag.substring(2), 16);
					return result(id, "{\"number\":" + q(n) + ",\"hash\":"
							+ hex(blockHash) + ",\"timestamp\":" + q(blockTimestamp)
							+ "}");
				}
				default:
					return error(id, -32601, "method not found");
			}
		}
	}

	static String feeHistoryJson(long[] baseGwei, long[] p50Gwei,
			long[] p75Gwei) {
		double[] ratio = new double[p50Gwei.length];
		java.util.Arrays.fill(ratio, 0.5);
		return feeHistoryJson(baseGwei, p50Gwei, p75Gwei, ratio);
	}

	static String feeHistoryJson(long[] baseGwei, long[] p50Gwei,
			long[] p75Gwei, double[] ratio) {
		BigInteger g = EthFeeGuard.GWEI;
		StringBuilder sb = new StringBuilder("{\"oldestBlock\":\"0x3e8\",");
		sb.append("\"baseFeePerGas\":[");
		for (int i = 0; i < baseGwei.length; i++) {
			if (i > 0) sb.append(',');
			sb.append(q(g.multiply(BigInteger.valueOf(baseGwei[i]))));
		}
		sb.append("],\"gasUsedRatio\":[");
		for (int i = 0; i < ratio.length; i++) {
			if (i > 0) sb.append(',');
			sb.append(ratio[i]);
		}
		sb.append("],\"reward\":[");
		for (int i = 0; i < p50Gwei.length; i++) {
			if (i > 0) sb.append(',');
			sb.append('[').append(q(g.multiply(BigInteger.valueOf(p50Gwei[i]))))
					.append(',')
					.append(q(g.multiply(BigInteger.valueOf(p75Gwei[i]))))
					.append(']');
		}
		sb.append("]}");
		return sb.toString();
	}
}
