package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.StrictJson;
import com.professor.zerion.android.vault.wallet.btc.TorHttp;
import com.professor.zerion.android.vault.wallet.btc.TorJsonClient;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthRpc {

	public static final int CONNECT_MS = 12_000;
	public static final int CONNECT_ONION_MS = 20_000;
	public static final int SMALL_ANSWER_MS = 10_000;
	public static final int LARGE_SILENCE_MS = 25_000;
	public static final int LARGE_ANSWER_MS = 45_000;
	public static final int SEND_CONNECT_MS = 20_000;
	public static final int SEND_CONNECT_ONION_MS = 25_000;
	public static final int SEND_ANSWER_MS = 30_000;
	public static final int HTTP_OK = 200;
	public static final long BLAME_AFTER_MS = 8_000;
	public static final long BLAME_AFTER_LARGE_MS = 20_000;

	public enum Mode { READ, LARGE_READ, PROBE }

	public enum Detail {
		NONE,
		LOCAL,
		BUDGET,
		CONNECT,
		TIMEOUT,
		LIMITED,
		TROUBLE,
		BAD_ANSWER
	}

	public static final class Ask {

		public final String url;
		public final String body;
		public final String isolationTag;
		public final int maxResponseBody;
		public final Mode mode;
		public final long budgetMs;
		@Nullable
		public final TorJsonClient.Stop stop;

		public Ask(String url, String body, String isolationTag,
				int maxResponseBody, Mode mode, long budgetMs) {
			this(url, body, isolationTag, maxResponseBody, mode, budgetMs,
					null);
		}

		public Ask(String url, String body, String isolationTag,
				int maxResponseBody, Mode mode, long budgetMs,
				@Nullable TorJsonClient.Stop stop) {
			this.url = url;
			this.body = body;
			this.isolationTag = isolationTag;
			this.maxResponseBody = maxResponseBody;
			this.mode = mode;
			this.budgetMs = budgetMs;
			this.stop = stop;
		}

		public Ask unpooled() {
			return new Ask(url, body, isolationTag, maxResponseBody,
					Mode.PROBE, budgetMs, stop);
		}
	}

	public static final class Reply {

		@Nullable
		public final String body;
		public final Detail detail;
		public final int status;

		private Reply(@Nullable String body, Detail detail, int status) {
			this.body = body;
			this.detail = detail;
			this.status = status;
		}

		public static Reply answered(String body, int status) {
			return new Reply(body, Detail.NONE, status);
		}

		public static Reply failed(Detail detail) {
			return new Reply(null, detail, 0);
		}
	}

	public interface Transport {
		@Nullable
		String post(String url, String body, String isolationTag,
				int maxResponseBody);

		default Reply ask(Ask ask) {
			String reply = post(ask.url, ask.body, ask.isolationTag,
					ask.maxResponseBody);
			return reply == null ? Reply.failed(Detail.NONE)
					: Reply.answered(reply, HTTP_OK);
		}

		default void drop(String url, String isolationTag) {
		}

		default void closeAll() {
		}
	}

	public static Transport tor(IntSupplier socksPort) {
		return new TorTransport(new TorJsonClient(socksPort));
	}

	public static Transport whileOpen(Transport inner, BooleanSupplier open) {
		return new Transport() {
			@Nullable
			@Override
			public String post(String url, String body, String isolationTag,
					int maxResponseBody) {
				return ask(new Ask(url, body, isolationTag, maxResponseBody,
						maxResponseBody == MAX_LOGS_RESPONSE ? Mode.LARGE_READ
								: Mode.READ, 0)).body;
			}

			@Override
			public Reply ask(Ask ask) {
				return inner.ask(open.getAsBoolean() ? ask : ask.unpooled());
			}

			@Override
			public void drop(String url, String isolationTag) {
				inner.drop(url, isolationTag);
			}

			@Override
			public void closeAll() {
				inner.closeAll();
			}
		};
	}

	static TorJsonClient.Limits limits(Mode mode, String url, long budgetMs) {
		int connect = onion(url) ? CONNECT_ONION_MS : CONNECT_MS;
		long budget = Math.max(0, budgetMs);
		if (mode == Mode.LARGE_READ) {
			return new TorJsonClient.Limits(connect, LARGE_SILENCE_MS,
					LARGE_ANSWER_MS, budget);
		}
		return new TorJsonClient.Limits(connect, SMALL_ANSWER_MS,
				SMALL_ANSWER_MS, budget);
	}

	static TorJsonClient.Limits sendLimits(String url, long budgetMs) {
		return new TorJsonClient.Limits(onion(url) ? SEND_CONNECT_ONION_MS
				: SEND_CONNECT_MS, SEND_ANSWER_MS, SEND_ANSWER_MS,
				Math.max(0, budgetMs));
	}

	private static boolean onion(String url) {
		int start = url.indexOf("://");
		int from = start < 0 ? 0 : start + 3;
		int slash = url.indexOf('/', from);
		String authority = slash < 0 ? url.substring(from)
				: url.substring(from, slash);
		int colon = authority.indexOf(':');
		String host = colon < 0 ? authority : authority.substring(0, colon);
		return host.endsWith(".onion");
	}

	static Detail detail(TorJsonClient.Failure failure) {
		switch (failure) {
			case LOCAL:
				return Detail.LOCAL;
			case CONNECT:
				return Detail.CONNECT;
			case TIMEOUT:
				return Detail.TIMEOUT;
			case LIMITED:
				return Detail.LIMITED;
			case TROUBLE:
				return Detail.TROUBLE;
			case BAD_ANSWER:
				return Detail.BAD_ANSWER;
			default:
				return Detail.NONE;
		}
	}

	static final class TorTransport implements Transport {

		private final TorJsonClient client;

		TorTransport(TorJsonClient client) {
			this.client = client;
		}

		@Nullable
		@Override
		public String post(String url, String body, String isolationTag,
				int maxResponseBody) {
			return ask(new Ask(url, body, isolationTag, maxResponseBody,
					maxResponseBody == MAX_LOGS_RESPONSE ? Mode.LARGE_READ
							: Mode.READ, 0)).body;
		}

		@Override
		public Reply ask(Ask ask) {
			TorJsonClient.Reply r = client.ask(ask.url, ask.body,
					ask.isolationTag, ask.maxResponseBody,
					limits(ask.mode, ask.url, ask.budgetMs),
					ask.mode != Mode.PROBE, ask.stop);
			String body = r.body;
			if (body == null || r.failure != TorJsonClient.Failure.NONE) {
				return Reply.failed(detail(r.failure));
			}
			return Reply.answered(body, r.status);
		}

		@Override
		public void drop(String url, String isolationTag) {
			client.drop(url, isolationTag);
		}

		@Override
		public void closeAll() {
			client.closeAll();
		}
	}

	public static final class Posted {

		public final boolean written;
		@Nullable
		public final String reply;
		public final int status;

		public Posted(boolean written, @Nullable String reply) {
			this(written, reply, HTTP_OK);
		}

		public Posted(boolean written, @Nullable String reply, int status) {
			this.written = written;
			this.reply = written ? reply : null;
			this.status = status;
		}
	}

	public interface SendTransport {
		Posted post(String url, String body, String isolationTag,
				int maxResponseBody);

		default Posted post(String url, String body, String isolationTag,
				int maxResponseBody, long budgetMs) {
			return post(url, body, isolationTag, maxResponseBody);
		}
	}

	public static SendTransport torSend(IntSupplier socksPort) {
		return new SendTransport() {
			@Override
			public Posted post(String url, String body, String isolationTag,
					int maxResponseBody) {
				return post(url, body, isolationTag, maxResponseBody, 0);
			}

			@Override
			public Posted post(String url, String body, String isolationTag,
					int maxResponseBody, long budgetMs) {
				TorJsonClient.Reply r = TorJsonClient.send(url, body,
						socksPort.getAsInt(), isolationTag, maxResponseBody,
						sendLimits(url, budgetMs));
				return new Posted(r.written, r.body, r.status);
			}
		};
	}

	public interface Lane {
		String tag();

		void stalled();
	}

	private static Lane fixed(String isolationTag) {
		return new Lane() {
			@Override
			public String tag() {
				return isolationTag;
			}

			@Override
			public void stalled() {
			}
		};
	}

	public static final int MAX_RESPONSE = TorHttp.POST_MAX_BODY;
	public static final int MAX_LOGS_RESPONSE = TorHttp.POST_MAX_BODY_LARGE;
	public static final int MAX_CALL_RESULT = 64 * 1024;
	public static final int MAX_CODE = 128 * 1024;
	public static final int MAX_LOGS = 10_000;
	public static final int MAX_LOG_DATA = 4096;
	public static final int MAX_TOPICS = 4;
	public static final int MAX_FEE_HISTORY_BLOCKS = 32;
	public static final int MAX_PERCENTILES = 8;
	public static final int HASH_LENGTH = 32;
	public static final int MAX_BLOCK_TRANSACTIONS = 10_000;

	private static final Pattern QUANTITY =
			Pattern.compile("^0x(0|[1-9a-f][0-9a-f]{0,63})$");
	public static final int ELEMENT_BUDGET = 20_000;
	public static final int LOGS_ELEMENT_BUDGET = 200_000;
	private static final BigInteger LONG_MAX =
			BigInteger.valueOf(Long.MAX_VALUE);
	private static final char[] HEX = "0123456789abcdef".toCharArray();

	private static final String[] LIMIT_SIGNS = {"rate limit", "ratelimit",
			"too many requests", "request limit", "quota", "throttl",
			"capacity"};
	private static final long NO_DEADLINE = Long.MAX_VALUE;
	private static final long BUDGET_SLACK_MS = 50;

	private final Transport transport;
	private final EthEndpoint endpoint;
	private final Lane lane;
	private final AtomicLong nextId;
	private final boolean probe;
	@Nullable
	private final LongSupplier clock;
	private final long deadline;

	public EthRpc(Transport transport, EthEndpoint endpoint,
			String isolationTag) {
		this(transport, endpoint, fixed(isolationTag));
		if (isolationTag.isEmpty()) throw new IllegalArgumentException("tag");
	}

	public EthRpc(Transport transport, EthEndpoint endpoint, Lane lane) {
		this(transport, endpoint, lane, new AtomicLong(1), false, null,
				NO_DEADLINE);
	}

	private EthRpc(Transport transport, EthEndpoint endpoint, Lane lane,
			AtomicLong nextId, boolean probe, @Nullable LongSupplier clock,
			long deadline) {
		this.transport = transport;
		this.endpoint = endpoint;
		this.lane = lane;
		this.nextId = nextId;
		this.probe = probe;
		this.clock = clock;
		this.deadline = deadline;
	}

	public EthRpc once() {
		return new EthRpc(transport, endpoint, lane, nextId, true, clock,
				deadline);
	}

	public EthRpc until(LongSupplier clock, long deadline) {
		return new EthRpc(transport, endpoint, lane, nextId, probe, clock,
				deadline);
	}

	public EthEndpoint endpoint() {
		return endpoint;
	}

	public static final class RpcException extends Exception {

		public enum Kind { TRANSPORT, MALFORMED, ERROR_REPLY, REFUSED }

		public final Kind kind;
		public final long code;
		public final boolean hasData;
		public final Detail detail;
		private final boolean limit;

		RpcException(Kind kind) {
			this(kind, 0, false);
		}

		RpcException(Kind kind, long code, boolean hasData) {
			this(kind, code, hasData, kind == Kind.MALFORMED
					? Detail.BAD_ANSWER : Detail.NONE, false);
		}

		RpcException(Detail detail) {
			this(Kind.TRANSPORT, 0, false, detail, false);
		}

		static RpcException errorReply(long code, boolean hasData,
				boolean limit) {
			return new RpcException(Kind.ERROR_REPLY, code, hasData,
					Detail.NONE, limit);
		}

		private RpcException(Kind kind, long code, boolean hasData,
				Detail detail, boolean limit) {
			super(message(kind));
			this.kind = kind;
			this.code = code;
			this.hasData = hasData;
			this.detail = detail;
			this.limit = limit;
		}

		public boolean limitReply() {
			return kind == Kind.ERROR_REPLY && limit;
		}

		public boolean sourceFailed() {
			if (kind == Kind.MALFORMED) return true;
			return kind == Kind.TRANSPORT && detail != Detail.LOCAL
					&& detail != Detail.BUDGET;
		}

		public boolean limited() {
			return kind == Kind.TRANSPORT && detail == Detail.LIMITED;
		}

		private static String message(Kind kind) {
			switch (kind) {
				case TRANSPORT:
					return "endpoint unreachable";
				case ERROR_REPLY:
					return "endpoint answered with an error";
				case REFUSED:
					return "request refused before sending";
				default:
					return "malformed reply";
			}
		}

		public boolean errorReply() {
			return kind == Kind.ERROR_REPLY;
		}
	}

	public static final class Block {

		private static final Block LATEST = new Block("latest", -1);
		private static final Block PENDING = new Block("pending", -1);
		private static final Block FINALIZED = new Block("finalized", -1);
		private static final Block SAFE = new Block("safe", -1);

		final String param;
		public final long number;

		private Block(String param, long number) {
			this.param = param;
			this.number = number;
		}

		public static Block latest() {
			return LATEST;
		}

		public static Block pending() {
			return PENDING;
		}

		public static Block finalized() {
			return FINALIZED;
		}

		public static Block safe() {
			return SAFE;
		}

		public static Block number(long n) {
			if (n < 0) throw new IllegalArgumentException("block");
			return new Block(toQuantity(BigInteger.valueOf(n)), n);
		}

		public boolean explicit() {
			return number >= 0;
		}

		@Override
		public String toString() {
			return param;
		}
	}

	public static final class FeeHistory {

		public final long oldestBlock;
		public final List<BigInteger> baseFeePerGas;
		public final List<Double> gasUsedRatio;
		public final List<List<BigInteger>> reward;

		FeeHistory(long oldestBlock, List<BigInteger> baseFeePerGas,
				List<Double> gasUsedRatio, List<List<BigInteger>> reward) {
			this.oldestBlock = oldestBlock;
			this.baseFeePerGas = Collections.unmodifiableList(baseFeePerGas);
			this.gasUsedRatio = Collections.unmodifiableList(gasUsedRatio);
			this.reward = Collections.unmodifiableList(reward);
		}

		public int blocks() {
			return gasUsedRatio.size();
		}

		public boolean sameAs(FeeHistory o) {
			return oldestBlock == o.oldestBlock
					&& baseFeePerGas.equals(o.baseFeePerGas)
					&& gasUsedRatio.equals(o.gasUsedRatio)
					&& reward.equals(o.reward);
		}
	}

	public static final class Log {

		public final EthAddress address;
		public final List<byte[]> topics;
		public final byte[] data;
		public final long blockNumber;
		public final byte[] blockHash;
		public final byte[] transactionHash;
		public final long logIndex;
		public final boolean removed;

		Log(EthAddress address, List<byte[]> topics, byte[] data,
				long blockNumber, byte[] blockHash, byte[] transactionHash,
				long logIndex, boolean removed) {
			this.address = address;
			this.topics = Collections.unmodifiableList(topics);
			this.data = data;
			this.blockNumber = blockNumber;
			this.blockHash = blockHash;
			this.transactionHash = transactionHash;
			this.logIndex = logIndex;
			this.removed = removed;
		}

		public byte[] topic(int i) {
			return topics.get(i).clone();
		}

		public boolean sameAs(Log o) {
			if (!address.equals(o.address) || blockNumber != o.blockNumber
					|| logIndex != o.logIndex || removed != o.removed
					|| !Arrays.equals(blockHash, o.blockHash)
					|| !Arrays.equals(transactionHash, o.transactionHash)
					|| !Arrays.equals(data, o.data)
					|| topics.size() != o.topics.size()) {
				return false;
			}
			for (int i = 0; i < topics.size(); i++) {
				if (!Arrays.equals(topics.get(i), o.topics.get(i))) return false;
			}
			return true;
		}
	}

	public static final class Receipt {

		public final byte[] transactionHash;
		public final byte[] blockHash;
		public final long blockNumber;
		public final boolean success;
		public final BigInteger gasUsed;
		public final BigInteger effectiveGasPrice;
		public final EthAddress from;
		@Nullable
		public final EthAddress to;
		public final List<Log> logs;

		Receipt(byte[] transactionHash, byte[] blockHash, long blockNumber,
				boolean success, BigInteger gasUsed,
				BigInteger effectiveGasPrice, EthAddress from,
				@Nullable EthAddress to, List<Log> logs) {
			this.transactionHash = transactionHash;
			this.blockHash = blockHash;
			this.blockNumber = blockNumber;
			this.success = success;
			this.gasUsed = gasUsed;
			this.effectiveGasPrice = effectiveGasPrice;
			this.from = from;
			this.to = to;
			this.logs = Collections.unmodifiableList(logs);
		}

		public BigInteger feePaid() {
			return gasUsed.multiply(effectiveGasPrice);
		}

		public boolean sameAs(Receipt o) {
			if (!sameInclusion(o) || !gasUsed.equals(o.gasUsed)
					|| !effectiveGasPrice.equals(o.effectiveGasPrice)
					|| !from.equals(o.from)
					|| (to == null ? o.to != null : !to.equals(o.to))
					|| logs.size() != o.logs.size()) {
				return false;
			}
			for (int i = 0; i < logs.size(); i++) {
				if (!logs.get(i).sameAs(o.logs.get(i))) return false;
			}
			return true;
		}

		public boolean sameInclusion(Receipt o) {
			return Arrays.equals(transactionHash, o.transactionHash)
					&& Arrays.equals(blockHash, o.blockHash)
					&& blockNumber == o.blockNumber && success == o.success;
		}
	}

	public static final class TxInfo {

		public final byte[] hash;
		public final BigInteger nonce;
		public final EthAddress from;
		@Nullable
		public final EthAddress to;
		public final BigInteger value;
		public final byte[] input;
		public final BigInteger gas;
		@Nullable
		public final BigInteger maxFeePerGas;
		@Nullable
		public final BigInteger maxPriorityFeePerGas;
		public final long blockNumber;
		@Nullable
		public final byte[] blockHash;

		TxInfo(byte[] hash, BigInteger nonce, EthAddress from,
				@Nullable EthAddress to, BigInteger value, byte[] input,
				BigInteger gas, @Nullable BigInteger maxFeePerGas,
				@Nullable BigInteger maxPriorityFeePerGas, long blockNumber,
				@Nullable byte[] blockHash) {
			this.hash = hash;
			this.nonce = nonce;
			this.from = from;
			this.to = to;
			this.value = value;
			this.input = input;
			this.gas = gas;
			this.maxFeePerGas = maxFeePerGas;
			this.maxPriorityFeePerGas = maxPriorityFeePerGas;
			this.blockNumber = blockNumber;
			this.blockHash = blockHash;
		}

		public boolean pending() {
			return blockNumber < 0;
		}
	}

	public static final class BlockRef {

		public final long number;
		public final byte[] hash;
		public final long timestamp;

		BlockRef(long number, byte[] hash, long timestamp) {
			this.number = number;
			this.hash = hash;
			this.timestamp = timestamp;
		}
	}

	public static final class BlockTx {

		public final byte[] hash;
		public final EthAddress from;
		@Nullable
		public final EthAddress to;
		public final BigInteger value;
		public final boolean oversized;

		BlockTx(byte[] hash, EthAddress from, @Nullable EthAddress to,
				BigInteger value, boolean oversized) {
			this.hash = hash;
			this.from = from;
			this.to = to;
			this.value = value;
			this.oversized = oversized;
		}
	}

	public static final class FullBlock {

		public final long number;
		public final byte[] hash;
		public final List<BlockTx> transactions;

		FullBlock(long number, byte[] hash, List<BlockTx> transactions) {
			this.number = number;
			this.hash = hash;
			this.transactions = Collections.unmodifiableList(transactions);
		}
	}

	public static final class LogFilter {

		public final long fromBlock;
		public final long toBlock;
		public final List<EthAddress> addresses;
		public final List<byte[]> topics;

		public LogFilter(long fromBlock, long toBlock,
				List<EthAddress> addresses, List<byte[]> topics) {
			if (fromBlock < 0 || toBlock < fromBlock) {
				throw new IllegalArgumentException("range");
			}
			if (addresses.isEmpty() || topics.size() > MAX_TOPICS) {
				throw new IllegalArgumentException("filter");
			}
			List<byte[]> t = new ArrayList<>();
			for (byte[] topic : topics) {
				if (topic != null && topic.length != HASH_LENGTH) {
					throw new IllegalArgumentException("topic");
				}
				t.add(topic == null ? null : topic.clone());
			}
			this.fromBlock = fromBlock;
			this.toBlock = toBlock;
			this.addresses = Collections.unmodifiableList(
					new ArrayList<>(addresses));
			this.topics = Collections.unmodifiableList(t);
		}

		public long span() {
			return toBlock - fromBlock + 1;
		}
	}

	public static final class SendResult {

		public final boolean echoed;
		public final boolean errorReply;
		public final boolean written;
		public final byte[] txHash;

		SendResult(boolean echoed, boolean errorReply, byte[] txHash) {
			this(echoed, errorReply, true, txHash);
		}

		SendResult(boolean echoed, boolean errorReply, boolean written,
				byte[] txHash) {
			this.echoed = echoed && written;
			this.errorReply = errorReply && written;
			this.written = written;
			this.txHash = txHash;
		}

		public boolean possiblySent() {
			return !echoed;
		}
	}

	public long chainId() throws RpcException {
		return toLong(quantity(request("eth_chainId", "", MAX_RESPONSE)));
	}

	public long blockNumber() throws RpcException {
		return toLong(quantity(request("eth_blockNumber", "", MAX_RESPONSE)));
	}

	public BigInteger getBalance(EthAddress address, Block block)
			throws RpcException {
		return quantity(request("eth_getBalance",
				str(address.toLowerHex()) + "," + str(block.param),
				MAX_RESPONSE));
	}

	public BigInteger getTransactionCount(EthAddress address, Block block)
			throws RpcException {
		BigInteger n = quantity(request("eth_getTransactionCount",
				str(address.toLowerHex()) + "," + str(block.param),
				MAX_RESPONSE));
		if (n.compareTo(EthTx.MAX_NONCE) > 0) throw malformed();
		return n;
	}

	public byte[] getCode(EthAddress address, Block block)
			throws RpcException {
		return data(request("eth_getCode",
				str(address.toLowerHex()) + "," + str(block.param),
				MAX_RESPONSE), MAX_CODE);
	}

	public byte[] call(@Nullable EthAddress from, EthAddress to,
			BigInteger value, byte[] data, Block block) throws RpcException {
		return data(request("eth_call", callObject(from, to, value, data)
				+ "," + str(block.param), MAX_RESPONSE), MAX_CALL_RESULT);
	}

	public BigInteger estimateGas(EthAddress from, EthAddress to,
			BigInteger value, byte[] data) throws RpcException {
		BigInteger g = quantity(request("eth_estimateGas",
				callObject(from, to, value, data), MAX_RESPONSE));
		if (g.compareTo(EthTx.MAX_GAS_LIMIT) > 0) throw malformed();
		return g;
	}

	public FeeHistory feeHistory(int blockCount, Block newest,
			int[] percentiles) throws RpcException {
		if (blockCount < 1 || blockCount > MAX_FEE_HISTORY_BLOCKS
				|| percentiles.length > MAX_PERCENTILES) {
			throw new RpcException(RpcException.Kind.REFUSED);
		}
		StringBuilder p = new StringBuilder("[");
		int last = -1;
		for (int i = 0; i < percentiles.length; i++) {
			if (percentiles[i] < 0 || percentiles[i] > 100
					|| percentiles[i] <= last) {
				throw new RpcException(RpcException.Kind.REFUSED);
			}
			last = percentiles[i];
			if (i > 0) p.append(',');
			p.append(percentiles[i]);
		}
		p.append(']');
		Object result = request("eth_feeHistory",
				str(toQuantity(BigInteger.valueOf(blockCount))) + ","
						+ str(newest.param) + "," + p, MAX_RESPONSE);
		return parseFeeHistory(result, blockCount, percentiles.length);
	}

	@Nullable
	public Receipt getTransactionReceipt(byte[] txHash) throws RpcException {
		Object result = request("eth_getTransactionReceipt",
				str(hex(hash32(txHash))), MAX_RESPONSE);
		if (result == StrictJson.NULL) return null;
		Receipt r = parseReceipt(result);
		if (!Arrays.equals(r.transactionHash, txHash)) throw malformed();
		return r;
	}

	@Nullable
	public TxInfo getTransactionByHash(byte[] txHash) throws RpcException {
		Object result = request("eth_getTransactionByHash",
				str(hex(hash32(txHash))), MAX_RESPONSE);
		if (result == StrictJson.NULL) return null;
		TxInfo t = parseTxInfo(result);
		if (!Arrays.equals(t.hash, txHash)) throw malformed();
		return t;
	}

	@Nullable
	public BlockRef getBlockByNumber(Block block) throws RpcException {
		Object result = request("eth_getBlockByNumber",
				str(block.param) + ",false", MAX_RESPONSE);
		if (result == StrictJson.NULL) return null;
		Map<String, Object> o = object(result);
		BlockRef ref = new BlockRef(toLong(quantity(field(o, "number"))),
				hash(field(o, "hash")),
				toLong(quantity(field(o, "timestamp"))));
		if (block.explicit() && ref.number != block.number) throw malformed();
		return ref;
	}

	@Nullable
	public FullBlock getBlockWithTransactions(long number)
			throws RpcException {
		Object result = request("eth_getBlockByNumber",
				str(Block.number(number).param) + ",true", MAX_LOGS_RESPONSE);
		if (result == StrictJson.NULL) return null;
		return parseFullBlock(result, number);
	}

	static FullBlock parseFullBlock(Object result, long number)
			throws RpcException {
		Map<String, Object> o = object(result);
		if (toLong(quantity(field(o, "number"))) != number) throw malformed();
		byte[] blockHash = hash(field(o, "hash"));
		List<Object> raw = array(field(o, "transactions"));
		if (raw.size() > MAX_BLOCK_TRANSACTIONS) throw malformed();
		List<BlockTx> txs = new ArrayList<>(raw.size());
		for (Object item : raw) {
			Map<String, Object> t = object(item);
			if (toLong(quantity(field(t, "blockNumber"))) != number
					|| !Arrays.equals(hash(field(t, "blockHash")), blockHash)) {
				throw malformed();
			}
			Object toRaw = t.get("to");
			Object input = t.get("input");
			txs.add(new BlockTx(hash(field(t, "hash")),
					address(field(t, "from")),
					toRaw == null || toRaw == StrictJson.NULL ? null
							: address(toRaw),
					quantity(field(t, "value")),
					input instanceof String && ((String) input).length()
							> 2 + 2L * EthTx.MAX_DATA));
		}
		return new FullBlock(number, blockHash, txs);
	}

	public List<Log> getLogs(LogFilter filter) throws RpcException {
		if (!endpoint.allowsLogs() || filter.span() > endpoint.logsBlockRange) {
			throw new RpcException(RpcException.Kind.REFUSED);
		}
		StringBuilder f = new StringBuilder("{\"fromBlock\":");
		f.append(str(toQuantity(BigInteger.valueOf(filter.fromBlock))));
		f.append(",\"toBlock\":");
		f.append(str(toQuantity(BigInteger.valueOf(filter.toBlock))));
		f.append(",\"address\":[");
		for (int i = 0; i < filter.addresses.size(); i++) {
			if (i > 0) f.append(',');
			f.append(str(filter.addresses.get(i).toLowerHex()));
		}
		f.append("],\"topics\":[");
		for (int i = 0; i < filter.topics.size(); i++) {
			if (i > 0) f.append(',');
			byte[] t = filter.topics.get(i);
			f.append(t == null ? "null" : str(hex(t)));
		}
		f.append("]}");
		Object result = request("eth_getLogs", f.toString(),
				MAX_LOGS_RESPONSE);
		List<Object> arr = array(result);
		if (arr.size() > MAX_LOGS) throw malformed();
		List<Log> out = new ArrayList<>(arr.size());
		for (Object item : arr) {
			Log log = parseLog(item);
			if (log.blockNumber < filter.fromBlock
					|| log.blockNumber > filter.toBlock
					|| !filter.addresses.contains(log.address)
					|| !matchesTopics(log, filter.topics)) {
				throw malformed();
			}
			out.add(log);
		}
		return out;
	}

	public SendResult sendRawTransaction(byte[] signed) {
		byte[] ours = Keccak.hash(signed);
		Object result;
		try {
			result = request("eth_sendRawTransaction", str(hex(signed)),
					MAX_RESPONSE);
		} catch (RpcException e) {
			return new SendResult(false, e.errorReply(), ours);
		}
		try {
			byte[] echoed = hash(result);
			return new SendResult(Arrays.equals(echoed, ours), false, ours);
		} catch (RpcException e) {
			return new SendResult(false, false, ours);
		}
	}

	public SendResult sendRawTransaction(byte[] signed, SendTransport via) {
		return sendRawTransaction(signed, via, 0);
	}

	public SendResult sendRawTransaction(byte[] signed, SendTransport via,
			long budgetMs) {
		byte[] ours = Keccak.hash(signed);
		long id = nextId.getAndIncrement();
		String body = envelope(id, "eth_sendRawTransaction",
				str(hex(signed)));
		Posted posted = budgetMs > 0
				? via.post(endpoint.url, body, lane.tag(), MAX_RESPONSE,
				budgetMs)
				: via.post(endpoint.url, body, lane.tag(), MAX_RESPONSE);
		if (!posted.written) return new SendResult(false, false, false, ours);
		String reply = posted.reply;
		if (reply == null || reply.length() > MAX_RESPONSE) {
			return new SendResult(false, false, true, ours);
		}
		try {
			byte[] echoed = hash(parseReply(reply, id));
			return new SendResult(posted.status == HTTP_OK
					&& Arrays.equals(echoed, ours), false, true, ours);
		} catch (RpcException e) {
			return new SendResult(false, e.errorReply(), true, ours);
		}
	}

	private static String envelope(long id, String method, String params) {
		return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":"
				+ str(method) + ",\"params\":[" + params + "]}";
	}

	private static boolean matchesTopics(Log log, List<byte[]> want) {
		for (int i = 0; i < want.size(); i++) {
			byte[] w = want.get(i);
			if (w == null) continue;
			if (i >= log.topics.size() || !Arrays.equals(w, log.topics.get(i))) {
				return false;
			}
		}
		return true;
	}

	private static String callObject(@Nullable EthAddress from, EthAddress to,
			BigInteger value, byte[] data) {
		StringBuilder sb = new StringBuilder("{");
		if (from != null) {
			sb.append("\"from\":").append(str(from.toLowerHex())).append(',');
		}
		sb.append("\"to\":").append(str(to.toLowerHex()));
		sb.append(",\"value\":").append(str(toQuantity(value)));
		sb.append(",\"data\":").append(str(hex(data)));
		sb.append('}');
		return sb.toString();
	}

	Object request(String method, String params, int maxResponse)
			throws RpcException {
		long id = nextId.getAndIncrement();
		String body = envelope(id, method, params);
		LongSupplier time = clock;
		long budget = 0;
		long started = 0;
		if (time != null && deadline != NO_DEADLINE) {
			started = time.getAsLong();
			budget = deadline - started;
			if (budget <= 0) throw new RpcException(Detail.BUDGET);
		}
		TorJsonClient.Stop stop = EthStop.current();
		if (stop != null && stop.stopped()) {
			throw new RpcException(Detail.LOCAL);
		}
		String tag = lane.tag();
		boolean large = maxResponse == MAX_LOGS_RESPONSE;
		Mode mode = probe ? Mode.PROBE : large ? Mode.LARGE_READ : Mode.READ;
		Reply answer = transport.ask(new Ask(endpoint.url, body, tag,
				maxResponse, mode, budget, stop));
		String reply = answer.body;
		if (reply == null) {
			Detail detail = answer.detail;
			if (stop != null && stop.stopped()) detail = Detail.LOCAL;
			if (detail == Detail.TIMEOUT && time != null
					&& deadline != NO_DEADLINE) {
				long now = time.getAsLong();
				if (now >= deadline - BUDGET_SLACK_MS && now - started
						< (large ? BLAME_AFTER_LARGE_MS : BLAME_AFTER_MS)) {
					detail = Detail.BUDGET;
				}
			}
			if (detail == Detail.TIMEOUT || detail == Detail.CONNECT
					|| detail == Detail.LIMITED
					|| detail == Detail.BAD_ANSWER) {
				renew(tag);
			}
			throw new RpcException(detail);
		}
		try {
			if (reply.length() > maxResponse) throw malformed();
			Object result = parseReply(reply, id, large ? LOGS_ELEMENT_BUDGET
					: ELEMENT_BUDGET);
			if (answer.status != HTTP_OK) throw malformed();
			return result;
		} catch (RpcException e) {
			if (e.kind == RpcException.Kind.MALFORMED) renew(tag);
			throw e;
		}
	}

	private void renew(String tag) {
		lane.stalled();
		transport.drop(endpoint.url, tag);
	}

	public void newCircuit() {
		renew(lane.tag());
	}

	static Object parseReply(String reply, long id) throws RpcException {
		return parseReply(reply, id, ELEMENT_BUDGET);
	}

	static Object parseReply(String reply, long id, int elementBudget)
			throws RpcException {
		if (!withinElementBudget(reply, elementBudget)) throw malformed();
		Map<String, Object> o;
		try {
			o = StrictJson.object(StrictJson.parse(reply));
		} catch (IOException e) {
			throw malformed();
		}
		Object version = o.get("jsonrpc");
		if (!"2.0".equals(version)) throw malformed();
		Object rid = o.get("id");
		if (!(rid instanceof BigDecimal)) throw malformed();
		BigDecimal n = (BigDecimal) rid;
		if (n.scale() != 0 || n.compareTo(BigDecimal.valueOf(id)) != 0) {
			throw malformed();
		}
		boolean hasResult = o.containsKey("result");
		boolean hasError = o.containsKey("error");
		if (hasResult == hasError) throw malformed();
		if (hasError) {
			Object err = o.get("error");
			if (!(err instanceof Map)) throw malformed();
			Object code = ((Map<?, ?>) err).get("code");
			Object message = ((Map<?, ?>) err).get("message");
			Object errData = ((Map<?, ?>) err).get("data");
			boolean hasData = errData instanceof String
					&& isHexData((String) errData, MAX_CALL_RESULT);
			long c = 0;
			if (code instanceof BigDecimal) {
				try {
					c = ((BigDecimal) code).longValueExact();
				} catch (ArithmeticException e) {
					c = 0;
				}
			}
			throw RpcException.errorReply(c, hasData,
					speaksOfALimit(c, message));
		}
		return o.get("result");
	}

	private static boolean speaksOfALimit(long code, @Nullable Object message) {
		if (code == 429) return true;
		if (!(message instanceof String)) return false;
		String m = ((String) message).toLowerCase(Locale.US);
		for (String sign : LIMIT_SIGNS) {
			if (m.contains(sign)) return true;
		}
		return false;
	}

	static FeeHistory parseFeeHistory(Object result, int blockCount,
			int percentiles) throws RpcException {
		Map<String, Object> o = object(result);
		long oldest = toLong(quantity(field(o, "oldestBlock")));
		List<Object> base = array(field(o, "baseFeePerGas"));
		List<Object> ratio = array(field(o, "gasUsedRatio"));
		int blocks = ratio.size();
		if (blocks < 1 || blocks > blockCount || base.size() != blocks + 1) {
			throw malformed();
		}
		List<BigInteger> baseFees = new ArrayList<>(base.size());
		for (Object b : base) baseFees.add(quantity(b));
		List<Double> ratios = new ArrayList<>(blocks);
		for (Object r : ratio) {
			if (!(r instanceof BigDecimal)) throw malformed();
			double d = ((BigDecimal) r).doubleValue();
			if (!(d >= 0.0 && d <= 1.0)) throw malformed();
			ratios.add(d);
		}
		List<List<BigInteger>> rewards = new ArrayList<>(blocks);
		if (percentiles > 0) {
			List<Object> reward = array(field(o, "reward"));
			if (reward.size() != blocks) throw malformed();
			for (Object row : reward) {
				List<Object> r = array(row);
				if (r.size() != percentiles) throw malformed();
				List<BigInteger> values = new ArrayList<>(percentiles);
				for (Object v : r) values.add(quantity(v));
				rewards.add(Collections.unmodifiableList(values));
			}
		}
		return new FeeHistory(oldest, baseFees, ratios, rewards);
	}

	static Receipt parseReceipt(Object result) throws RpcException {
		Map<String, Object> o = object(result);
		byte[] txHash = hash(field(o, "transactionHash"));
		byte[] blockHash = hash(field(o, "blockHash"));
		long blockNumber = toLong(quantity(field(o, "blockNumber")));
		BigInteger status = quantity(field(o, "status"));
		boolean success;
		if (status.equals(BigInteger.ONE)) success = true;
		else if (status.signum() == 0) success = false;
		else throw malformed();
		BigInteger gasUsed = quantity(field(o, "gasUsed"));
		BigInteger price = quantity(field(o, "effectiveGasPrice"));
		EthAddress from = address(field(o, "from"));
		Object toRaw = o.get("to");
		EthAddress to = toRaw == null || toRaw == StrictJson.NULL ? null
				: address(toRaw);
		List<Object> rawLogs = array(field(o, "logs"));
		if (rawLogs.size() > MAX_LOGS) throw malformed();
		List<Log> logs = new ArrayList<>(rawLogs.size());
		for (Object item : rawLogs) {
			Log log = parseLog(item);
			if (log.blockNumber != blockNumber
					|| !Arrays.equals(log.blockHash, blockHash)
					|| !Arrays.equals(log.transactionHash, txHash)) {
				throw malformed();
			}
			logs.add(log);
		}
		return new Receipt(txHash, blockHash, blockNumber, success, gasUsed,
				price, from, to, logs);
	}

	static TxInfo parseTxInfo(Object result) throws RpcException {
		Map<String, Object> o = object(result);
		byte[] hash = hash(field(o, "hash"));
		BigInteger nonce = quantity(field(o, "nonce"));
		if (nonce.compareTo(EthTx.MAX_NONCE) > 0) throw malformed();
		EthAddress from = address(field(o, "from"));
		Object toRaw = o.get("to");
		EthAddress to = toRaw == null || toRaw == StrictJson.NULL ? null
				: address(toRaw);
		BigInteger value = quantity(field(o, "value"));
		byte[] input = data(field(o, "input"), EthTx.MAX_DATA);
		BigInteger gas = quantity(field(o, "gas"));
		BigInteger maxFee = optionalQuantity(o.get("maxFeePerGas"));
		BigInteger maxTip = optionalQuantity(o.get("maxPriorityFeePerGas"));
		Object bn = o.get("blockNumber");
		Object bh = o.get("blockHash");
		boolean bnNull = bn == null || bn == StrictJson.NULL;
		boolean bhNull = bh == null || bh == StrictJson.NULL;
		if (bnNull != bhNull) throw malformed();
		long blockNumber = bnNull ? -1 : toLong(quantity(bn));
		byte[] blockHash = bhNull ? null : hash(bh);
		return new TxInfo(hash, nonce, from, to, value, input, gas, maxFee,
				maxTip, blockNumber, blockHash);
	}

	static Log parseLog(Object item) throws RpcException {
		Map<String, Object> o = object(item);
		EthAddress address = address(field(o, "address"));
		List<Object> rawTopics = array(field(o, "topics"));
		if (rawTopics.size() > MAX_TOPICS) throw malformed();
		List<byte[]> topics = new ArrayList<>(rawTopics.size());
		for (Object t : rawTopics) topics.add(hash(t));
		byte[] data = data(field(o, "data"), MAX_LOG_DATA);
		long blockNumber = toLong(quantity(field(o, "blockNumber")));
		byte[] blockHash = hash(field(o, "blockHash"));
		byte[] txHash = hash(field(o, "transactionHash"));
		long logIndex = toLong(quantity(field(o, "logIndex")));
		boolean removed = false;
		Object r = o.get("removed");
		if (r != null) {
			if (!(r instanceof Boolean)) throw malformed();
			removed = (Boolean) r;
		}
		return new Log(address, topics, data, blockNumber, blockHash, txHash,
				logIndex, removed);
	}

	private static Object field(Map<String, Object> o, String key)
			throws RpcException {
		Object v = o.get(key);
		if (v == null || v == StrictJson.NULL) throw malformed();
		return v;
	}

	private static Map<String, Object> object(Object v) throws RpcException {
		try {
			return StrictJson.object(v);
		} catch (IOException e) {
			throw malformed();
		}
	}

	private static List<Object> array(Object v) throws RpcException {
		try {
			return StrictJson.array(v);
		} catch (IOException e) {
			throw malformed();
		}
	}

	@Nullable
	private static BigInteger optionalQuantity(@Nullable Object v)
			throws RpcException {
		if (v == null || v == StrictJson.NULL) return null;
		return quantity(v);
	}

	static BigInteger quantity(Object v) throws RpcException {
		if (!(v instanceof String)) throw malformed();
		String s = (String) v;
		if (s.length() > 66 || !QUANTITY.matcher(s).matches()) {
			throw malformed();
		}
		BigInteger n = new BigInteger(s.substring(2), 16);
		if (n.bitLength() > 256) throw malformed();
		return n;
	}

	static long toLong(BigInteger n) throws RpcException {
		if (n.signum() < 0 || n.compareTo(LONG_MAX) > 0) throw malformed();
		return n.longValue();
	}

	static byte[] data(Object v, int maxBytes) throws RpcException {
		if (!(v instanceof String)) throw malformed();
		String s = (String) v;
		if (!isHexData(s, maxBytes)) throw malformed();
		return unhex(s.substring(2));
	}

	static boolean isHexData(String s, int maxBytes) {
		int n = s.length();
		if (n < 2 || n > 2 + 2L * maxBytes || (n & 1) != 0
				|| s.charAt(0) != '0' || s.charAt(1) != 'x') {
			return false;
		}
		for (int i = 2; i < n; i++) {
			char c = s.charAt(i);
			boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
					|| (c >= 'A' && c <= 'F');
			if (!hex) return false;
		}
		return true;
	}

	static boolean withinElementBudget(String text, int budget) {
		int count = 0;
		boolean inString = false;
		boolean escaped = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (inString) {
				if (escaped) escaped = false;
				else if (c == '\\') escaped = true;
				else if (c == '"') inString = false;
				continue;
			}
			if (c == '"') {
				inString = true;
			} else if (c == '{' || c == '[' || c == ',' || c == ':') {
				if (++count > budget) return false;
			}
		}
		return true;
	}

	static byte[] hash(Object v) throws RpcException {
		byte[] b = data(v, HASH_LENGTH);
		if (b.length != HASH_LENGTH) throw malformed();
		return b;
	}

	static EthAddress address(Object v) throws RpcException {
		byte[] b = data(v, EthAddress.LENGTH);
		if (b.length != EthAddress.LENGTH) throw malformed();
		return EthAddress.fromBytes(b);
	}

	private static byte[] hash32(byte[] h) {
		if (h.length != HASH_LENGTH) throw new IllegalArgumentException("hash");
		return h;
	}

	static String toQuantity(BigInteger n) {
		if (n.signum() < 0 || n.bitLength() > 256) {
			throw new IllegalArgumentException("quantity");
		}
		return "0x" + n.toString(16);
	}

	public static String hex(byte[] b) {
		char[] out = new char[2 + b.length * 2];
		out[0] = '0';
		out[1] = 'x';
		for (int i = 0; i < b.length; i++) {
			out[2 + 2 * i] = HEX[(b[i] >> 4) & 0xF];
			out[3 + 2 * i] = HEX[b[i] & 0xF];
		}
		return new String(out);
	}

	private static byte[] unhex(String s) {
		byte[] out = new byte[s.length() / 2];
		for (int i = 0; i < out.length; i++) {
			int hi = Character.digit(s.charAt(2 * i), 16);
			int lo = Character.digit(s.charAt(2 * i + 1), 16);
			out[i] = (byte) ((hi << 4) | lo);
		}
		return out;
	}

	private static String str(String s) {
		return "\"" + s + "\"";
	}

	private static RpcException malformed() {
		return new RpcException(RpcException.Kind.MALFORMED);
	}
}
