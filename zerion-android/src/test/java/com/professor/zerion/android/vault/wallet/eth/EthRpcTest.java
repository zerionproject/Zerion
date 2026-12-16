package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.TorHttp;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.bytes;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.error;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.filled;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.q;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.result;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthRpcTest {

	private static final String URL = EthEndpointConfig.DEFAULT_READ_B + "/";
	private static final String TAG = "ze-test";
	private static final EthAddress ME = EthAddress.parse(
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");
	private static final EthAddress DAI = EthAddress.parse(
			"0x6B175474E89094C44Da98b954EedeAC495271d0F");
	private static final String LEAK = "endpoint-private-wording";

	private static EthEndpoint endpoint(int logsRange) {
		return EthEndpoint.parse(URL, EthEndpoint.Role.READ,
				EthEndpoint.Source.DEFAULT, logsRange);
	}

	private static EthRpc rpc(EthNetFake.Handler h) {
		return new EthRpc(new EthNetFake().on(URL, h), endpoint(2000), TAG);
	}

	private static EthRpc rpcWith(EthNetFake net, int logsRange) {
		return new EthRpc(net, endpoint(logsRange), TAG);
	}

	private static EthRpc.RpcException.Kind kindOf(Thrower t) {
		try {
			t.run();
		} catch (EthRpc.RpcException e) {
			assertFalse(e.getMessage().contains(LEAK));
			return e.kind;
		}
		fail("expected a refusal");
		return null;
	}

	private interface Thrower {
		void run() throws EthRpc.RpcException;
	}

	private static EthNetFake.Handler raw(String rawResult) {
		return (m, p, id) -> result(id, rawResult);
	}

	@Test
	public void requestIsJsonRpcWithTagUrlAndDefaultCap() throws Exception {
		EthNetFake net = new EthNetFake().on(URL, raw(q(1)));
		assertEquals(1L, rpcWith(net, 2000).chainId());
		EthNetFake.Call c = net.calls.get(0);
		assertEquals(URL, c.url);
		assertEquals(TAG, c.tag);
		assertEquals("eth_chainId", c.method);
		assertTrue(c.body.contains("\"jsonrpc\":\"2.0\""));
		assertEquals(TorHttp.POST_MAX_BODY, c.maxBody);
		assertFalse("no batch request", c.body.trim().startsWith("["));
	}

	@Test
	public void replyWithAnotherIdIsRefused() {
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> result(id + 1, q(1))).chainId()));
	}

	@Test
	public void replyWithStringOrFractionalIdIsRefused() {
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> "{\"jsonrpc\":\"2.0\",\"id\":\"" + id
						+ "\",\"result\":\"0x1\"}").chainId()));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> "{\"jsonrpc\":\"2.0\",\"id\":" + id
						+ ".0,\"result\":\"0x1\"}").chainId()));
	}

	@Test
	public void duplicateKeysAreRefused() {
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> "{\"jsonrpc\":\"2.0\",\"id\":" + id
						+ ",\"result\":\"0x1\",\"result\":\"0x5\"}").chainId()));
	}

	@Test
	public void envelopeMustBeExactlyOneJsonRpcObject() {
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> "[" + result(id, q(1)) + "]").chainId()));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> "{\"id\":" + id + ",\"result\":\"0x1\"}")
						.chainId()));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> "{\"jsonrpc\":\"2.0\",\"id\":" + id
						+ ",\"result\":\"0x1\",\"error\":{\"code\":1}}")
						.chainId()));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> "{\"jsonrpc\":\"2.0\",\"id\":" + id + "}")
						.chainId()));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> result(id, q(1)) + "x").chainId()));
	}

	@Test
	public void quantitiesFollowTheStrictForm() throws Exception {
		String[] bad = {"\"0x01\"", "\"0xA\"", "\"0x\"", "\"1\"", "\"-0x1\"",
				"\"0X1\"", "1", "null", "\"0x 1\"",
				"\"0x1" + repeat('0', 64) + "\""};
		for (String b : bad) {
			assertEquals(b, EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
					rpc(raw(b)).getBalance(ME, EthRpc.Block.latest())));
		}
		BigInteger max = BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE);
		assertEquals(max, rpc(raw(q(max))).getBalance(ME,
				EthRpc.Block.latest()));
		assertEquals(BigInteger.ZERO, rpc(raw("\"0x0\"")).getBalance(ME,
				EthRpc.Block.latest()));
	}

	@Test
	public void numbersThatMustFitALongAreBounded() {
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw("\"0x8000000000000000\"")).blockNumber()));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw("\"0xffffffffffffffff\"")).getTransactionCount(ME,
						EthRpc.Block.pending())));
	}

	@Test
	public void dataMustBeEvenLengthHexWithinItsCap() throws Exception {
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw("\"0xabc\"")).getCode(DAI, EthRpc.Block.latest())));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw("\"0xzz\"")).getCode(DAI, EthRpc.Block.latest())));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw("\"abcd\"")).getCode(DAI, EthRpc.Block.latest())));
		String big = "\"0x" + repeat('a', 2 * EthRpc.MAX_CALL_RESULT + 2) + "\"";
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(big)).call(ME, DAI, BigInteger.ZERO, new byte[0],
						EthRpc.Block.latest())));
		assertArrayEquals(new byte[0], rpc(raw("\"0x\"")).getCode(DAI,
				EthRpc.Block.latest()));
		assertArrayEquals(new byte[]{(byte) 0xab, (byte) 0xcd},
				rpc(raw("\"0xABcd\"")).getCode(DAI, EthRpc.Block.latest()));
	}

	@Test
	public void oversizedReplyIsRefused() {
		String huge = repeat(' ', EthRpc.MAX_RESPONSE + 1);
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> result(id, q(1)) + huge).chainId()));
	}

	@Test
	public void errorReplyCarriesOnlyTheCodeNeverTheText() {
		try {
			rpc((m, p, id) -> error(id, 3, LEAK)).call(ME, DAI,
					BigInteger.ZERO, new byte[0], EthRpc.Block.latest());
			fail();
		} catch (EthRpc.RpcException e) {
			assertEquals(EthRpc.RpcException.Kind.ERROR_REPLY, e.kind);
			assertEquals(3L, e.code);
			assertFalse(e.getMessage().contains(LEAK));
			assertFalse(String.valueOf(e).contains(LEAK));
		}
	}

	@Test
	public void transportFailureIsReported() {
		assertEquals(EthRpc.RpcException.Kind.TRANSPORT, kindOf(() ->
				rpc((m, p, id) -> null).chainId()));
	}

	@Test
	public void torTransportWithoutSocksPortFailsClosed() {
		EthRpc r = new EthRpc(EthRpc.tor(() -> 0), endpoint(2000), TAG);
		assertEquals(EthRpc.RpcException.Kind.TRANSPORT, kindOf(r::chainId));
		EthRpc.SendResult s = r.sendRawTransaction(new byte[]{2, 1});
		assertTrue(s.possiblySent());
	}

	@Test
	public void balanceIsReadAtTheExplicitBlock() throws Exception {
		EthNetFake net = new EthNetFake().on(URL, raw(q(9)));
		assertEquals(BigInteger.valueOf(9), rpcWith(net, 2000).getBalance(ME,
				EthRpc.Block.number(0x1234)));
		List<Object> params = net.calls.get(0).params;
		assertEquals(ME.toLowerHex(), params.get(0));
		assertEquals("0x1234", params.get(1));
	}

	@Test
	public void callSendsExactCalldataAndBlock() throws Exception {
		EthNetFake net = new EthNetFake().on(URL, raw(hex(new byte[32])));
		byte[] data = Erc20Calls.balanceOf(ME);
		rpcWith(net, 2000).call(ME, DAI, BigInteger.TEN, data,
				EthRpc.Block.latest());
		EthNetFake.Call c = net.calls.get(0);
		assertTrue(c.body.contains("\"data\":\"" + EthRpc.hex(data) + "\""));
		assertTrue(c.body.contains("\"value\":\"0xa\""));
		assertTrue(c.body.contains("\"to\":\"" + DAI.toLowerHex() + "\""));
		assertEquals("latest", c.params.get(1));
	}

	@Test
	public void feeHistoryShapeIsChecked() throws Exception {
		String good = EthNetFake.feeHistoryJson(new long[]{1, 2, 3},
				new long[]{1, 1}, new long[]{2, 2});
		EthRpc.FeeHistory h = rpc(raw(good)).feeHistory(2,
				EthRpc.Block.latest(), new int[]{50, 75});
		assertEquals(2, h.blocks());
		assertEquals(3, h.baseFeePerGas.size());
		String shortBase = EthNetFake.feeHistoryJson(new long[]{1, 2},
				new long[]{1, 1}, new long[]{2, 2});
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(shortBase)).feeHistory(2, EthRpc.Block.latest(),
						new int[]{50, 75})));
		String tooMany = EthNetFake.feeHistoryJson(new long[]{1, 2, 3, 4},
				new long[]{1, 1, 1}, new long[]{2, 2, 2});
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(tooMany)).feeHistory(2, EthRpc.Block.latest(),
						new int[]{50, 75})));
		String badRatio = EthNetFake.feeHistoryJson(new long[]{1, 2, 3},
				new long[]{1, 1}, new long[]{2, 2}, new double[]{0.5, 1.5});
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(badRatio)).feeHistory(2, EthRpc.Block.latest(),
						new int[]{50, 75})));
		assertEquals(EthRpc.RpcException.Kind.REFUSED, kindOf(() ->
				rpc(raw(good)).feeHistory(2, EthRpc.Block.latest(),
						new int[]{75, 50})));
	}

	private static String receiptJson(byte[] tx, byte[] block, String status,
			String logBlockHash) {
		String log = "{\"address\":\"" + DAI.toLowerHex() + "\",\"topics\":["
				+ hex(filled(32, 0xdd)) + "],\"data\":\"0x01\",\"blockNumber\":"
				+ q(77) + ",\"blockHash\":" + logBlockHash
				+ ",\"transactionHash\":" + hex(tx) + ",\"logIndex\":\"0x0\","
				+ "\"removed\":false}";
		return "{\"transactionHash\":" + hex(tx) + ",\"blockHash\":"
				+ hex(block) + ",\"blockNumber\":" + q(77) + ",\"status\":"
				+ status + ",\"gasUsed\":" + q(21000)
				+ ",\"effectiveGasPrice\":" + q(3) + ",\"from\":\""
				+ ME.toLowerHex() + "\",\"to\":\"" + DAI.toLowerHex()
				+ "\",\"logs\":[" + log + "],\"extra\":1}";
	}

	@Test
	public void receiptIsParsedStrictly() throws Exception {
		byte[] tx = filled(32, 0x22);
		byte[] block = filled(32, 0x33);
		EthRpc.Receipt r = rpc(raw(receiptJson(tx, block, "\"0x1\"",
				hex(block)))).getTransactionReceipt(tx);
		assertTrue(r.success);
		assertEquals(77, r.blockNumber);
		assertEquals(BigInteger.valueOf(63000), r.feePaid());
		assertEquals(1, r.logs.size());
		assertEquals(DAI, r.logs.get(0).address);
		assertNull(rpc(raw("null")).getTransactionReceipt(tx));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(receiptJson(tx, block, "\"0x2\"", hex(block))))
						.getTransactionReceipt(tx)));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(receiptJson(tx, block, "\"0x1\"", hex(block))))
						.getTransactionReceipt(filled(32, 0x44))));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(receiptJson(tx, block, "\"0x1\"",
						hex(filled(32, 0x55))))).getTransactionReceipt(tx)));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(receiptJson(tx, block, "\"0x1\"", "\"0x33\"")))
						.getTransactionReceipt(tx)));
	}

	@Test
	public void transactionByHashParsesPendingAndIncluded() throws Exception {
		byte[] tx = filled(32, 0x22);
		String base = "{\"hash\":" + hex(tx) + ",\"nonce\":" + q(5)
				+ ",\"from\":\"" + ME.toLowerHex() + "\",\"to\":\""
				+ DAI.toLowerHex() + "\",\"value\":\"0x0\",\"input\":\"0x\","
				+ "\"gas\":" + q(21000) + ",\"maxFeePerGas\":" + q(9)
				+ ",\"maxPriorityFeePerGas\":" + q(1);
		EthRpc.TxInfo pending = rpc(raw(base + ",\"blockNumber\":null,"
				+ "\"blockHash\":null}")).getTransactionByHash(tx);
		assertTrue(pending.pending());
		assertEquals(BigInteger.valueOf(5), pending.nonce);
		EthRpc.TxInfo mined = rpc(raw(base + ",\"blockNumber\":" + q(8)
				+ ",\"blockHash\":" + hex(filled(32, 1)) + "}"))
				.getTransactionByHash(tx);
		assertFalse(mined.pending());
		assertEquals(8, mined.blockNumber);
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(base + ",\"blockNumber\":" + q(8)
						+ ",\"blockHash\":null}")).getTransactionByHash(tx)));
	}

	@Test
	public void logsOverTheEndpointRangeAreNeverRequested() {
		EthNetFake net = new EthNetFake().on(URL, raw("[]"));
		EthRpc.LogFilter f = new EthRpc.LogFilter(1000, 1100,
				Collections.singletonList(DAI), Collections.emptyList());
		assertEquals(101, f.span());
		assertEquals(EthRpc.RpcException.Kind.REFUSED, kindOf(() ->
				rpcWith(net, 100).getLogs(f)));
		assertTrue(net.calls.isEmpty());
		assertEquals(EthRpc.RpcException.Kind.REFUSED, kindOf(() ->
				rpcWith(net, 0).getLogs(f)));
		assertTrue(net.calls.isEmpty());
	}

	private static String logJson(EthAddress addr, long block, byte[] topic) {
		return "{\"address\":\"" + addr.toLowerHex() + "\",\"topics\":["
				+ hex(topic) + "],\"data\":\"0x\",\"blockNumber\":" + q(block)
				+ ",\"blockHash\":" + hex(filled(32, 1))
				+ ",\"transactionHash\":" + hex(filled(32, 2))
				+ ",\"logIndex\":\"0x0\"}";
	}

	@Test
	public void logsUseTheLargeCapAndMustMatchTheFilter() throws Exception {
		byte[] topic = filled(32, 0xdd);
		EthRpc.LogFilter f = new EthRpc.LogFilter(1000, 1099,
				Collections.singletonList(DAI), Arrays.asList(topic, null));
		EthNetFake net = new EthNetFake().on(URL, raw("["
				+ logJson(DAI, 1050, topic) + "]"));
		List<EthRpc.Log> logs = rpcWith(net, 100).getLogs(f);
		assertEquals(1, logs.size());
		EthNetFake.Call c = net.calls.get(0);
		assertEquals(TorHttp.POST_MAX_BODY_LARGE, c.maxBody);
		assertTrue(c.body.contains("\"fromBlock\":\"0x3e8\""));
		assertTrue(c.body.contains("\"toBlock\":\"0x44b\""));
		assertTrue(c.body.contains("null"));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw("[" + logJson(DAI, 1200, topic) + "]")).getLogs(f)));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw("[" + logJson(ME, 1050, topic) + "]")).getLogs(f)));
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw("[" + logJson(DAI, 1050, filled(32, 0xee)) + "]"))
						.getLogs(f)));
	}

	@Test
	public void sendCountsOnlyAnEchoOfOurHashAsSent() {
		byte[] signed = new byte[]{2, (byte) 0xc0, 1, 2, 3};
		byte[] ours = Keccak.hash(signed);
		EthNetFake net = new EthNetFake().on(URL, raw(hex(ours)));
		EthRpc.SendResult ok = rpcWith(net, 0).sendRawTransaction(signed);
		assertTrue(ok.echoed);
		assertFalse(ok.possiblySent());
		assertArrayEquals(ours, ok.txHash);
		assertEquals(EthRpc.hex(signed), net.calls.get(0).params.get(0));
		EthRpc.SendResult other = rpc(raw(hex(filled(32, 9))))
				.sendRawTransaction(signed);
		assertTrue(other.possiblySent());
		EthRpc.SendResult err = rpc((m, p, id) -> error(id, -32000, LEAK))
				.sendRawTransaction(signed);
		assertTrue(err.possiblySent());
		assertTrue(err.errorReply);
		EthRpc.SendResult gone = rpc((m, p, id) -> null)
				.sendRawTransaction(signed);
		assertTrue(gone.possiblySent());
		assertFalse(gone.errorReply);
		EthRpc.SendResult junk = rpc(raw("\"0x1234\""))
				.sendRawTransaction(signed);
		assertTrue(junk.possiblySent());
	}

	@Test
	public void blockByNumberMustMatchTheRequestedNumber() throws Exception {
		String block = "{\"number\":" + q(10) + ",\"hash\":"
				+ hex(filled(32, 1)) + ",\"timestamp\":" + q(5) + "}";
		assertEquals(10, rpc(raw(block)).getBlockByNumber(
				EthRpc.Block.number(10)).number);
		assertEquals(10, rpc(raw(block)).getBlockByNumber(
				EthRpc.Block.finalized()).number);
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(block)).getBlockByNumber(EthRpc.Block.number(11))));
		assertNull(rpc(raw("null")).getBlockByNumber(EthRpc.Block.number(11)));
	}

	@Test
	public void requestIdsAreFreshPerRequest() throws Exception {
		EthNetFake net = new EthNetFake().on(URL, raw(q(1)));
		EthRpc r = rpcWith(net, 2000);
		r.chainId();
		r.chainId();
		assertFalse(net.calls.get(0).body.equals(net.calls.get(1).body));
	}

	@Test
	public void hashArgumentsMustBe32Bytes() {
		try {
			rpc(raw("null")).getTransactionReceipt(bytes("0x1234"));
			fail();
		} catch (IllegalArgumentException expected) {
		} catch (EthRpc.RpcException e) {
			fail();
		}
	}

	@Test
	public void errorReplyRecordsWhetherRevertDataCameWithIt() {
		EthRpc.RpcException with = errorOf((m, p, id) ->
				EthNetFake.errorWithData(id, 3, LEAK, "0x08c379a0"));
		assertTrue(with.hasData);
		assertEquals(3L, with.code);
		assertFalse(with.getMessage().contains(LEAK));
		assertFalse(errorOf((m, p, id) -> error(id, 3, LEAK)).hasData);
		assertFalse(errorOf((m, p, id) ->
				EthNetFake.errorWithData(id, 3, LEAK, "0xabc")).hasData);
		assertFalse(errorOf((m, p, id) ->
				EthNetFake.errorWithData(id, 3, LEAK, LEAK)).hasData);
	}

	private static EthRpc.RpcException errorOf(EthNetFake.Handler h) {
		try {
			rpc(h).call(ME, DAI, BigInteger.ZERO, new byte[0],
					EthRpc.Block.latest());
		} catch (EthRpc.RpcException e) {
			assertEquals(EthRpc.RpcException.Kind.ERROR_REPLY, e.kind);
			return e;
		}
		throw new AssertionError();
	}

	@Test
	public void replyWithTooManyElementsIsRefusedBeforeParsing() {
		StringBuilder sb = new StringBuilder("[");
		for (int i = 0; i < EthRpc.ELEMENT_BUDGET; i++) sb.append("0,");
		sb.append("0]");
		String padding = sb.toString();
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc((m, p, id) -> "{\"jsonrpc\":\"2.0\",\"id\":" + id
						+ ",\"result\":\"0x1\",\"x\":" + padding + "}")
						.chainId()));
		assertFalse(EthRpc.withinElementBudget(padding, EthRpc.ELEMENT_BUDGET));
		assertTrue(EthRpc.withinElementBudget(padding,
				EthRpc.ELEMENT_BUDGET + 1));
		assertTrue(EthRpc.withinElementBudget("\"" + padding + "\"", 0));
		assertTrue(EthRpc.withinElementBudget("\"a\\\",[\"", 0));
		assertFalse(EthRpc.withinElementBudget("\"a\\\\\",[\"", 0));
	}

	@Test
	public void largeCodeIsCheckedWithoutARegex() throws Exception {
		String code = "\"0x" + repeat('6', 2 * 120 * 1024) + "\"";
		assertEquals(120 * 1024, rpc(raw(code)).getCode(DAI,
				EthRpc.Block.latest()).length);
		String bad = "\"0x" + repeat('6', 2 * 120 * 1024 - 1) + "g\"";
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, kindOf(() ->
				rpc(raw(bad)).getCode(DAI, EthRpc.Block.latest())));
		assertFalse(EthRpc.isHexData("0x", -1));
		assertTrue(EthRpc.isHexData("0x", 0));
		assertFalse(EthRpc.isHexData("0X00", 4));
		assertFalse(EthRpc.isHexData("0x0", 4));
	}

	@Test
	public void receiptsCompareEveryField() throws Exception {
		byte[] tx = filled(32, 0x22);
		byte[] block = filled(32, 0x33);
		EthRpc.Receipt r1 = rpc(raw(receiptJson(tx, block, "\"0x1\"",
				hex(block)))).getTransactionReceipt(tx);
		EthRpc.Receipt r2 = rpc(raw(receiptJson(tx, block, "\"0x1\"",
				hex(block)).replace("\"data\":\"0x01\"",
				"\"data\":\"0x02\""))).getTransactionReceipt(tx);
		assertTrue(r1.sameAs(r1));
		assertTrue(r1.sameInclusion(r2));
		assertFalse(r1.sameAs(r2));
	}

	private static String repeat(char c, int n) {
		char[] a = new char[n];
		Arrays.fill(a, c);
		return new String(a);
	}
}
