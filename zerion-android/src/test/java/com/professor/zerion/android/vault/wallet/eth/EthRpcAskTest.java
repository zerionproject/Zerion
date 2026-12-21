package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.TorJsonClient;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import javax.annotation.Nullable;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthRpcAskTest {

	private static final String WALLET = "wallet-ask-0123";
	private static final EthAddress DAI = EthAddress.parse(
			"0x6B175474E89094C44Da98b954EedeAC495271d0F");
	private static final EthEndpoint SOURCE =
			EthEndpointConfig.defaultReads().get(0);
	private static final EthEndpoint ONION =
			EthEndpointConfig.defaultReads().get(5);
	private static final EthEndpoint NODE =
			EthEndpointConfig.defaultSends().get(0);

	private static final class Wire implements EthRpc.Transport {

		final List<EthRpc.Ask> asks = new ArrayList<>();
		final List<String> dropped = new ArrayList<>();
		Function<EthRpc.Ask, EthRpc.Reply> answer =
				a -> EthRpc.Reply.failed(EthRpc.Detail.CONNECT);

		@Nullable
		@Override
		public String post(String url, String body, String isolationTag,
				int maxResponseBody) {
			throw new AssertionError("old path");
		}

		@Override
		public EthRpc.Reply ask(EthRpc.Ask ask) {
			asks.add(ask);
			return answer.apply(ask);
		}

		@Override
		public void drop(String url, String isolationTag) {
			dropped.add(url + " " + isolationTag);
		}
	}

	private final AtomicLong clock = new AtomicLong(1_000_000);
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health(clock::get);
	private final Wire wire = new Wire();

	private static long id(EthRpc.Ask a) {
		String body = a.body;
		int at = body.indexOf("\"id\":") + 5;
		return Long.parseLong(body.substring(at, body.indexOf(',', at)));
	}

	private static EthRpc.Reply result(EthRpc.Ask a, String raw, int status) {
		return EthRpc.Reply.answered(EthNetFake.result(id(a), raw), status);
	}

	private static EthRpc.RpcException thrown(EthRpc rpc) {
		try {
			rpc.chainId();
			fail();
			return null;
		} catch (EthRpc.RpcException e) {
			return e;
		}
	}

	@Test
	public void everyReasonForAFailureReachesTheCaller() {
		EthRpc rpc = new EthRpc(wire, SOURCE, "tag");
		for (EthRpc.Detail d : EthRpc.Detail.values()) {
			wire.answer = a -> EthRpc.Reply.failed(d);
			EthRpc.RpcException e = thrown(rpc);
			assertEquals(EthRpc.RpcException.Kind.TRANSPORT, e.kind);
			assertEquals(d, e.detail);
			assertFalse(e.errorReply());
			assertEquals(d != EthRpc.Detail.LOCAL
					&& d != EthRpc.Detail.BUDGET, e.sourceFailed());
			assertEquals(d == EthRpc.Detail.LIMITED, e.limited());
		}
	}

	@Test
	public void theClientReasonsMapOneToOne() {
		assertEquals(EthRpc.Detail.LOCAL,
				EthRpc.detail(TorJsonClient.Failure.LOCAL));
		assertEquals(EthRpc.Detail.CONNECT,
				EthRpc.detail(TorJsonClient.Failure.CONNECT));
		assertEquals(EthRpc.Detail.TIMEOUT,
				EthRpc.detail(TorJsonClient.Failure.TIMEOUT));
		assertEquals(EthRpc.Detail.LIMITED,
				EthRpc.detail(TorJsonClient.Failure.LIMITED));
		assertEquals(EthRpc.Detail.TROUBLE,
				EthRpc.detail(TorJsonClient.Failure.TROUBLE));
		assertEquals(EthRpc.Detail.BAD_ANSWER,
				EthRpc.detail(TorJsonClient.Failure.BAD_ANSWER));
		assertEquals(EthRpc.Detail.NONE,
				EthRpc.detail(TorJsonClient.Failure.NONE));
	}

	@Test
	public void anErrorStatusWithAJsonErrorIsAnErrorReplyOfTheNode() {
		EthRpc rpc = new EthRpc(wire, NODE, "tag");
		wire.answer = a -> EthRpc.Reply.answered("{\"jsonrpc\": \"2.0\", "
				+ "\"error\": {\"code\": -32602, \"message\": \"no\"}, "
				+ "\"id\": " + id(a) + "}", 400);
		EthRpc.RpcException e = thrown(rpc);
		assertEquals(EthRpc.RpcException.Kind.ERROR_REPLY, e.kind);
		assertEquals(-32602, e.code);
		assertTrue(e.errorReply());
		assertFalse(e.sourceFailed());
		health.note(NODE, e, clock.get(), false);
		assertTrue(health.usable(NODE));
		assertEquals(0, health.failureCount());
	}

	@Test
	public void aResultUnderAnErrorStatusIsNotBelieved() {
		EthRpc rpc = new EthRpc(wire, SOURCE, "tag");
		wire.answer = a -> result(a, "\"0x1\"", 400);
		EthRpc.RpcException e = thrown(rpc);
		assertEquals(EthRpc.RpcException.Kind.MALFORMED, e.kind);
		assertEquals(EthRpc.Detail.BAD_ANSWER, e.detail);
		assertTrue(e.sourceFailed());
	}

	@Test
	public void anAnswerWithSpacesIsUnderstood() throws Exception {
		EthRpc rpc = new EthRpc(wire, SOURCE, "tag");
		wire.answer = a -> EthRpc.Reply.answered("{\"jsonrpc\": \"2.0\", "
				+ "\"id\": " + id(a) + ", \"result\": \"0x1\"}", 200);
		assertEquals(1, rpc.chainId());
	}

	@Test
	public void theKindOfRequestIsToldToTheTransport() throws Exception {
		EthRpc rpc = new EthRpc(wire, SOURCE, "tag");
		wire.answer = a -> result(a, a.body.contains("eth_getLogs") ? "[]"
				: a.body.contains("eth_getBlockByNumber") ? "null"
				: "\"0x1\"", 200);
		rpc.chainId();
		rpc.getLogs(new EthRpc.LogFilter(1000, 1099,
				Collections.singletonList(DAI), Collections.emptyList()));
		rpc.getBlockWithTransactions(1000);
		rpc.once().chainId();
		assertEquals(EthRpc.Mode.READ, wire.asks.get(0).mode);
		assertEquals(EthRpc.MAX_RESPONSE, wire.asks.get(0).maxResponseBody);
		assertEquals(0, wire.asks.get(0).budgetMs);
		assertEquals(EthRpc.Mode.LARGE_READ, wire.asks.get(1).mode);
		assertEquals(EthRpc.MAX_LOGS_RESPONSE,
				wire.asks.get(1).maxResponseBody);
		assertEquals(EthRpc.Mode.LARGE_READ, wire.asks.get(2).mode);
		assertEquals(EthRpc.Mode.PROBE, wire.asks.get(3).mode);
		assertEquals(SOURCE.url, wire.asks.get(3).url);
		assertEquals("tag", wire.asks.get(3).isolationTag);
		Set<Long> ids = new HashSet<>();
		for (EthRpc.Ask a : wire.asks) ids.add(id(a));
		assertEquals(4, ids.size());
	}

	@Test
	public void everyKindOfRequestHasItsOwnTimeLimits() {
		TorJsonClient.Limits small = EthRpc.limits(EthRpc.Mode.READ,
				SOURCE.url, 0);
		assertEquals(12_000, small.connectMs);
		assertEquals(10_000, small.silenceMs);
		assertEquals(10_000, small.answerMs);
		assertEquals(0, small.budgetMs);
		TorJsonClient.Limits probe = EthRpc.limits(EthRpc.Mode.PROBE,
				SOURCE.url, 7_000);
		assertEquals(12_000, probe.connectMs);
		assertEquals(10_000, probe.answerMs);
		assertEquals(7_000, probe.budgetMs);
		TorJsonClient.Limits large = EthRpc.limits(EthRpc.Mode.LARGE_READ,
				SOURCE.url, 60_000);
		assertEquals(12_000, large.connectMs);
		assertEquals(25_000, large.silenceMs);
		assertEquals(45_000, large.answerMs);
		assertEquals(60_000, large.budgetMs);
		assertEquals(20_000, EthRpc.limits(EthRpc.Mode.READ, ONION.url, 0)
				.connectMs);
		assertEquals(20_000, EthRpc.limits(EthRpc.Mode.LARGE_READ, ONION.url,
				0).connectMs);
		TorJsonClient.Limits send = EthRpc.sendLimits(NODE.url, 60_000);
		assertEquals(20_000, send.connectMs);
		assertEquals(30_000, send.silenceMs);
		assertEquals(30_000, send.answerMs);
		assertEquals(60_000, send.budgetMs);
		assertEquals(25_000, EthRpc.sendLimits(ONION.url, 0).connectMs);
		assertEquals(0, EthRpc.limits(EthRpc.Mode.READ, SOURCE.url, -5)
				.budgetMs);
	}

	@Test
	public void aStallMovesTheSourceToANewCircuitAndTroubleOnThePhoneDoesNot() {
		EthRpc.Lane lane = health.lane(WALLET, EthTorIsolation.READ, SOURCE);
		EthRpc rpc = new EthRpc(wire, SOURCE, lane);
		String first = lane.tag();
		assertEquals(EthTorIsolation.read(WALLET, SOURCE), first);
		for (EthRpc.Detail quiet : new EthRpc.Detail[] {EthRpc.Detail.NONE,
				EthRpc.Detail.LOCAL, EthRpc.Detail.BUDGET,
				EthRpc.Detail.TROUBLE}) {
			wire.answer = a -> EthRpc.Reply.failed(quiet);
			thrown(rpc);
			assertEquals(first, lane.tag());
		}
		wire.answer = a -> EthRpc.Reply.answered(EthNetFake.error(id(a),
				-32000, "no"), 200);
		thrown(rpc);
		assertEquals(first, lane.tag());
		assertTrue(wire.dropped.isEmpty());
		wire.answer = a -> EthRpc.Reply.failed(EthRpc.Detail.TIMEOUT);
		thrown(rpc);
		String second = lane.tag();
		assertNotEquals(first, second);
		assertEquals(Collections.singletonList(SOURCE.url + " " + first),
				wire.dropped);
		assertEquals(first, wire.asks.get(wire.asks.size() - 1).isolationTag);
		wire.answer = a -> EthRpc.Reply.failed(EthRpc.Detail.CONNECT);
		thrown(rpc);
		assertEquals(second, lane.tag());
		assertEquals(second, wire.asks.get(wire.asks.size() - 1).isolationTag);
		assertEquals(Arrays.asList(SOURCE.url + " " + first,
				SOURCE.url + " " + second), wire.dropped);
		clock.addAndGet(EthEndpointConfig.Health.CIRCUIT_EVERY_MS);
		thrown(rpc);
		String third = lane.tag();
		assertNotEquals(second, third);
		assertNotEquals(first, third);
		assertEquals(third, wire.asks.get(wire.asks.size() - 1).isolationTag);
		assertEquals(3, wire.dropped.size());
		assertEquals(SOURCE.url + " " + third, wire.dropped.get(2));
	}

	@Test
	public void theDeadlineIsHandedDownAndASpentOneAsksNothing() {
		EthRpc.Lane lane = health.lane(WALLET, EthTorIsolation.READ, SOURCE);
		EthRpc rpc = new EthRpc(wire, SOURCE, lane).until(clock::get,
				clock.get() + 25_000);
		String tag = lane.tag();
		wire.answer = a -> {
			clock.addAndGet(9_000);
			return EthRpc.Reply.failed(EthRpc.Detail.TROUBLE);
		};
		thrown(rpc);
		thrown(rpc);
		assertEquals(25_000, wire.asks.get(0).budgetMs);
		assertEquals(16_000, wire.asks.get(1).budgetMs);
		wire.answer = a -> {
			clock.addAndGet(7_000);
			return EthRpc.Reply.failed(EthRpc.Detail.TIMEOUT);
		};
		EthRpc.RpcException e = thrown(rpc);
		assertEquals(EthRpc.Detail.BUDGET, e.detail);
		assertFalse(e.sourceFailed());
		assertEquals(tag, lane.tag());
		e = thrown(rpc);
		assertEquals(EthRpc.Detail.BUDGET, e.detail);
		assertEquals(3, wire.asks.size());
	}

	@Test
	public void aTimeoutBeforeTheDeadlineStillCountsAgainstTheSource() {
		EthRpc.Lane lane = health.lane(WALLET, EthTorIsolation.READ, SOURCE);
		EthRpc rpc = new EthRpc(wire, SOURCE, lane).until(clock::get,
				clock.get() + 25_000);
		String tag = lane.tag();
		wire.answer = a -> {
			clock.addAndGet(10_000);
			return EthRpc.Reply.failed(EthRpc.Detail.TIMEOUT);
		};
		EthRpc.RpcException e = thrown(rpc);
		assertEquals(EthRpc.Detail.TIMEOUT, e.detail);
		assertTrue(e.sourceFailed());
		assertNotEquals(tag, lane.tag());
	}

	private static EthRpc.RpcException thrownByLogs(EthRpc rpc) {
		try {
			rpc.getLogs(new EthRpc.LogFilter(1000, 1099,
					Collections.singletonList(DAI), Collections.emptyList()));
			fail();
			return null;
		} catch (EthRpc.RpcException e) {
			return e;
		}
	}

	private String lastTag() {
		return wire.asks.get(wire.asks.size() - 1).isolationTag;
	}

	@Test
	public void aRequestCutByTheBudgetCountsAgainstTheSourceOnceItHadEightSeconds() {
		assertEquals(8_000, EthRpc.BLAME_AFTER_MS);
		assertEquals(20_000, EthRpc.BLAME_AFTER_LARGE_MS);
		EthRpc.Lane lane = health.lane(WALLET, EthTorIsolation.READ, SOURCE);
		long[] used = new long[1];
		wire.answer = a -> {
			clock.addAndGet(used[0]);
			return EthRpc.Reply.failed(EthRpc.Detail.TIMEOUT);
		};
		String tag = lane.tag();
		used[0] = EthRpc.BLAME_AFTER_MS - 1;
		EthRpc.RpcException e = thrown(new EthRpc(wire, SOURCE, lane).until(
				clock::get, clock.get() + used[0]));
		assertEquals(EthRpc.Detail.BUDGET, e.detail);
		assertFalse(e.sourceFailed());
		assertEquals(tag, lane.tag());
		assertTrue(wire.dropped.isEmpty());
		used[0] = EthRpc.BLAME_AFTER_LARGE_MS - 1;
		e = thrownByLogs(new EthRpc(wire, SOURCE, lane).until(clock::get,
				clock.get() + used[0]));
		assertEquals(EthRpc.Detail.BUDGET, e.detail);
		assertEquals(tag, lane.tag());
		used[0] = EthRpc.BLAME_AFTER_MS;
		e = thrown(new EthRpc(wire, SOURCE, lane).until(clock::get,
				clock.get() + used[0]));
		assertEquals(EthRpc.Detail.TIMEOUT, e.detail);
		assertTrue(e.sourceFailed());
		String second = lane.tag();
		assertNotEquals(tag, second);
		assertEquals(1, wire.dropped.size());
		clock.addAndGet(EthEndpointConfig.Health.CIRCUIT_EVERY_MS);
		used[0] = EthRpc.BLAME_AFTER_LARGE_MS;
		e = thrownByLogs(new EthRpc(wire, SOURCE, lane).until(clock::get,
				clock.get() + used[0]));
		assertEquals(EthRpc.Detail.TIMEOUT, e.detail);
		assertTrue(e.sourceFailed());
		assertNotEquals(second, lane.tag());
	}

	@Test
	public void aLimitOrAnAnswerThatCannotBeUsedMovesTheSourceToANewCircuit() {
		List<Function<EthRpc.Ask, EthRpc.Reply>> bad = Arrays.asList(
				a -> EthRpc.Reply.failed(EthRpc.Detail.LIMITED),
				a -> EthRpc.Reply.failed(EthRpc.Detail.BAD_ANSWER),
				a -> EthRpc.Reply.answered("{not json", 200),
				a -> result(a, "\"0x1\"", 400));
		EthRpc.Lane lane = health.lane(WALLET, EthTorIsolation.READ, SOURCE);
		EthRpc rpc = new EthRpc(wire, SOURCE, lane);
		Set<String> tags = new HashSet<>();
		tags.add(lane.tag());
		for (int i = 0; i < bad.size(); i++) {
			String before = lane.tag();
			wire.answer = bad.get(i);
			thrown(rpc);
			assertNotEquals("case " + i, before, lane.tag());
			assertTrue(tags.add(lane.tag()));
			assertEquals(i + 1, wire.dropped.size());
			assertEquals(SOURCE.url + " " + before, wire.dropped.get(i));
			clock.addAndGet(EthEndpointConfig.Health.CIRCUIT_EVERY_MS);
		}
	}

	@Test
	public void aCircuitChangeThatCameTooSoonIsMadeBeforeTheSourceIsUsedAgain()
			throws Exception {
		EthRpc.Lane lane = health.lane(WALLET, EthTorIsolation.READ, SOURCE);
		EthRpc rpc = new EthRpc(wire, SOURCE, lane);
		String first = lane.tag();
		wire.answer = a -> EthRpc.Reply.failed(EthRpc.Detail.LIMITED);
		thrown(rpc);
		String second = lane.tag();
		assertNotEquals(first, second);
		clock.addAndGet(EthEndpointConfig.Health.CIRCUIT_EVERY_MS - 1);
		thrown(rpc);
		assertEquals(second, lastTag());
		assertEquals(second, lane.tag());
		clock.addAndGet(1);
		wire.answer = a -> result(a, "\"0x1\"", 200);
		assertEquals(EthEndpointConfig.Health.State.OK,
				health.check(wire, SOURCE));
		assertTrue(lastTag().startsWith(EthTorIsolation.EPHEMERAL_PREFIX));
		assertEquals(1, rpc.chainId());
		String third = lastTag();
		assertNotEquals(second, third);
		assertNotEquals(first, third);
		assertEquals(third, lane.tag());
		clock.addAndGet(EthEndpointConfig.Health.CIRCUIT_EVERY_MS);
		assertEquals(1, rpc.chainId());
		assertEquals(third, lastTag());
	}

	private static final class Sender implements EthRpc.SendTransport {

		final List<Long> budgets = new ArrayList<>();
		final List<String> tags = new ArrayList<>();
		int status = 200;
		boolean echo = true;

		@Override
		public EthRpc.Posted post(String url, String body, String tag,
				int maxResponseBody) {
			return post(url, body, tag, maxResponseBody, -1);
		}

		@Override
		public EthRpc.Posted post(String url, String body, String tag,
				int maxResponseBody, long budgetMs) {
			budgets.add(budgetMs);
			tags.add(tag);
			int at = body.indexOf("\"id\":") + 5;
			long id = Long.parseLong(body.substring(at, body.indexOf(',', at)));
			int from = body.indexOf("[\"") + 2;
			String raw = body.substring(from, body.indexOf('"', from));
			if (!echo) {
				return new EthRpc.Posted(true, EthNetFake.error(id, -32000,
						"no"), status);
			}
			return new EthRpc.Posted(true, EthNetFake.result(id,
					EthNetFake.hex(Keccak.hash(EthNetFake.bytes(raw)))),
					status);
		}
	}

	@Test
	public void anEchoCountsOnlyUnderStatus200() {
		byte[] signed = {2, (byte) 0xf8, 1, 2, 3};
		Sender sender = new Sender();
		EthRpc rpc = new EthRpc(wire, NODE, "send-tag");
		EthRpc.SendResult r = rpc.sendRawTransaction(signed, sender, 60_000);
		assertTrue(r.echoed);
		assertTrue(r.written);
		assertArrayEquals(Keccak.hash(signed), r.txHash);
		sender.status = 400;
		r = rpc.sendRawTransaction(signed, sender, 60_000);
		assertFalse(r.echoed);
		assertFalse(r.errorReply);
		assertTrue(r.written);
		sender.echo = false;
		r = rpc.sendRawTransaction(signed, sender, 60_000);
		assertFalse(r.echoed);
		assertTrue(r.errorReply);
		assertTrue(r.written);
		rpc.sendRawTransaction(signed, sender);
		assertEquals(Long.valueOf(60_000), sender.budgets.get(0));
		assertEquals(Long.valueOf(-1), sender.budgets.get(3));
		assertEquals("send-tag", sender.tags.get(0));
		assertTrue(wire.asks.isEmpty());
	}

	@Test
	public void aClosedWalletNoLongerUsesKeptConnections() throws Exception {
		AtomicBoolean open = new AtomicBoolean(true);
		EthRpc.Transport guarded = EthRpc.whileOpen(wire, open::get);
		EthRpc rpc = new EthRpc(guarded, SOURCE, "tag");
		wire.answer = a -> result(a, "\"0x1\"", 200);
		rpc.chainId();
		open.set(false);
		rpc.chainId();
		assertEquals(EthRpc.Mode.READ, wire.asks.get(0).mode);
		assertEquals(EthRpc.Mode.PROBE, wire.asks.get(1).mode);
		guarded.drop("u", "t");
		assertEquals(Collections.singletonList("u t"), wire.dropped);
	}

	@Test
	public void aPlainTransportStillWorksThroughTheOldCall() throws Exception {
		EthNetFake net = new EthNetFake().on(SOURCE.url,
				new EthNetFake.Node());
		EthRpc rpc = new EthRpc(net, SOURCE, "tag");
		assertEquals(1, rpc.chainId());
		EthRpc.RpcException e = thrown(new EthRpc(net, NODE, "tag"));
		assertEquals(EthRpc.RpcException.Kind.TRANSPORT, e.kind);
		assertEquals(EthRpc.Detail.NONE, e.detail);
		assertTrue(e.sourceFailed());
	}
}
