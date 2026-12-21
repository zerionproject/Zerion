package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.filled;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.q;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthCrossCheckTest {

	private static final String WALLET = "wallet-0123456789";
	private static final long REVERT = EthCrossCheck.REVERT_CODE;
	private static final EthAddress ME = EthAddress.parse(
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");
	private static final EthAddress DAI = EthAddress.parse(
			"0x6B175474E89094C44Da98b954EedeAC495271d0F");
	private static final String OWN =
			"http://2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:8545";

	private final EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health();
	private final EthNetFake.Node a = new EthNetFake.Node();
	private final EthNetFake.Node b = new EthNetFake.Node();
	private final EthNetFake.Node f = new EthNetFake.Node();
	private final EthNetFake net = new EthNetFake()
			.on(cfg.readAEndpoint().url, a)
			.on(cfg.readBEndpoint().url, b)
			.on(EthEndpointConfig.defaultReads().get(2).url, f);

	private static String zeros(int bytes) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < bytes; i++) sb.append("00");
		return sb.toString();
	}

	private EthCrossCheck check() {
		EthCrossCheck c = EthCrossCheck.forPlan(cfg.readPlan(health), net,
				WALLET, health);
		assertNotNull(c);
		c.chainIds();
		return c;
	}

	@Test
	public void readsAreRefusedUntilTheChainIdIsChecked() {
		EthCrossCheck c = EthCrossCheck.forPlan(cfg.readPlan(health), net,
				WALLET, health);
		assertNotNull(c);
		assertFalse(c.chainVerified());
		assertEquals(EthCrossCheck.Status.UNAVAILABLE,
				c.balance(ME, 1000).status);
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, c.heads().status);
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, c.nonces(ME, 0).status);
		assertEquals(EthCrossCheck.SimStatus.UNAVAILABLE,
				c.simulate(ME, DAI, BigInteger.ZERO, new byte[0]).status);
		assertTrue(net.calls.isEmpty());
		assertEquals(EthCrossCheck.Status.AGREED, c.chainIds());
		assertTrue(c.chainVerified());
		assertTrue(c.balance(ME, 1000).agreed());
	}

	@Test
	public void sourcesUseTheirOwnIsolationTags() throws Exception {
		EthCrossCheck c = check();
		assertEquals(EthCrossCheck.Status.AGREED, c.chainIds());
		assertEquals(EthTorIsolation.read(WALLET, cfg.readAEndpoint()),
				net.callsTo(cfg.readAEndpoint().url).get(0).tag);
		assertEquals(EthTorIsolation.read(WALLET, cfg.readBEndpoint()),
				net.callsTo(cfg.readBEndpoint().url).get(0).tag);
		health.markWrongChain(cfg.readBEndpoint());
		EthCrossCheck next = check();
		assertEquals(EthTorIsolation.read(WALLET, EthEndpointConfig.defaultReads().get(2)),
				net.callsTo(EthEndpointConfig.defaultReads().get(2).url).get(0).tag);
		assertEquals(EthEndpointConfig.defaultReads().get(2),
				next.sources().get(1).endpoint());
	}

	@Test
	public void wrongChainEndpointCannotBeUsed() {
		b.chainId = 5;
		assertEquals(EthCrossCheck.Status.WRONG_CHAIN, check().chainIds());
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				health.state(cfg.readBEndpoint()));
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(health);
		assertFalse(plan.sources.contains(cfg.readBEndpoint()));
		f.chainId = 5;
		assertEquals(EthCrossCheck.Status.WRONG_CHAIN, check().chainIds());
		assertFalse(cfg.readPlan(health).sources.contains(
				EthEndpointConfig.defaultReads().get(2)));
		for (EthEndpoint e : EthEndpointConfig.defaultReads()) {
			if (!e.equals(cfg.readAEndpoint())) health.markWrongChain(e);
		}
		assertNull("no complete source pair, so nothing can be sent",
				EthCrossCheck.forPlan(cfg.readPlan(health), net, WALLET,
						health));
	}

	@Test
	public void sendEndpointChainIsCheckedToo() {
		EthEndpoint send = cfg.sendEndpoint();
		EthNetFake.Node s = new EthNetFake.Node();
		s.chainId = 5;
		net.on(send.url, s);
		EthRpc rpc = new EthRpc(net, send, EthTorIsolation.send(WALLET));
		assertEquals(EthCrossCheck.Status.WRONG_CHAIN,
				EthCrossCheck.chainOk(rpc, health));
		assertFalse(health.usable(send));
	}

	@Test
	public void headsWithinThreeBlocksAgree() {
		a.head = 1000;
		b.head = 1003;
		EthCrossCheck.Outcome<EthCrossCheck.Head> o = check().heads();
		assertEquals(EthCrossCheck.Status.AGREED, o.status);
		assertEquals(1000, o.value.low);
		assertEquals(1003, o.value.high);
		b.head = 1004;
		EthCrossCheck.Outcome<EthCrossCheck.Head> split = check().heads();
		assertEquals(EthCrossCheck.Status.DISAGREE, split.status);
		assertNull("no usable value on disagreement", split.value);
		assertEquals(2, split.perSource.size());
	}

	@Test
	public void balancesAreReadAtOneExplicitBlockOnBothSources() {
		a.head = 1002;
		b.head = 1000;
		EthCrossCheck c = check();
		long block = c.heads().value.low;
		EthCrossCheck.Outcome<BigInteger> o = c.balance(ME, block);
		assertTrue(o.agreed());
		assertEquals(BigInteger.valueOf(5), o.value);
		for (String url : Arrays.asList(cfg.readAEndpoint().url,
				cfg.readBEndpoint().url)) {
			EthNetFake.Call last = null;
			for (EthNetFake.Call call : net.callsTo(url)) {
				if (call.method.equals("eth_getBalance")) last = call;
			}
			assertNotNull(last);
			assertEquals("0x3e8", last.params.get(1));
		}
	}

	@Test
	public void disagreeingBalancesKeepTheLastGoodValue() {
		EthCrossCheck.Kept<BigInteger> shown =
				new EthCrossCheck.Kept<>(null);
		assertTrue(shown.apply(check().balance(ME, 1000)));
		assertTrue(shown.confirmed());
		assertEquals(BigInteger.valueOf(5), shown.value());
		b.balance = BigInteger.valueOf(500);
		EthCrossCheck.Outcome<BigInteger> o = check().balance(ME, 1000);
		assertEquals(EthCrossCheck.Status.DISAGREE, o.status);
		assertNull(o.value);
		assertFalse(shown.apply(o));
		assertEquals(BigInteger.valueOf(5), shown.value());
		assertFalse(shown.confirmed());
		b.balance = BigInteger.valueOf(5);
		b.down = true;
		EthCrossCheck.Outcome<BigInteger> u = check().balance(ME, 1000);
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, u.status);
		assertFalse(shown.apply(u));
		assertEquals(BigInteger.valueOf(5), shown.value());
	}

	@Test
	public void tokenBalanceNeedsAStrictWordOnBothSources() {
		assertEquals(BigInteger.valueOf(7),
				check().tokenBalance(DAI, ME, 1000).value);
		b.callResult = "0x" + zeros(30) + "07";
		assertEquals(EthCrossCheck.Status.UNAVAILABLE,
				check().tokenBalance(DAI, ME, 1000).status);
	}

	@Test
	public void unreachableSourceIsReplacedOnTheNextPlan() {
		b.down = true;
		assertEquals(EthCrossCheck.Status.UNAVAILABLE,
				check().balance(ME, 1000).status);
		assertFalse(health.usable(cfg.readBEndpoint()));
		EthCrossCheck next = check();
		assertEquals(EthEndpointConfig.defaultReads().get(2),
				next.sources().get(1).endpoint());
		assertTrue(next.balance(ME, 1000).agreed());
	}

	@Test
	public void ownNodeAloneIsTrusted() {
		EthEndpointConfig own = cfg.withOwnNode(OWN, false);
		EthNetFake.Node o = new EthNetFake.Node();
		o.balance = BigInteger.valueOf(42);
		net.on(own.ownNodeEndpoint().url, o);
		EthCrossCheck c = EthCrossCheck.forPlan(own.readPlan(health), net,
				WALLET, health);
		assertNotNull(c);
		assertEquals(EthCrossCheck.Status.AGREED, c.chainIds());
		assertTrue(c.trustedAlone());
		assertEquals(1, c.sources().size());
		assertEquals(BigInteger.valueOf(42), c.balance(ME, 1000).value);
		assertTrue(net.callsTo(cfg.readAEndpoint().url).isEmpty());
	}

	@Test
	public void constructorRefusesWeakSourceSets() {
		EthRpc ra = new EthRpc(net, cfg.readAEndpoint(), "t1");
		EthRpc u1 = new EthRpc(net, EthEndpoint.parse("https://rpc.example.org",
				EthEndpoint.Role.READ, EthEndpoint.Source.USER, 100), "t4");
		EthRpc u2 = new EthRpc(net, EthEndpoint.parse("https://rpc.example.net",
				EthEndpoint.Role.READ, EthEndpoint.Source.USER, 100), "t5");
		try {
			new EthCrossCheck(Arrays.asList(u1, u2), false, health);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		new EthCrossCheck(Arrays.asList(ra, u1), false, health);
		EthEndpoint sameOp = EthEndpoint.parse("https://x.publicnode.com",
				EthEndpoint.Role.READ, EthEndpoint.Source.USER, 100);
		EthRpc rb = new EthRpc(net, cfg.readAEndpoint(), "t2");
		EthRpc rc = new EthRpc(net, sameOp, "t3");
		try {
			new EthCrossCheck(Collections.singletonList(ra), false, health);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			new EthCrossCheck(Arrays.asList(rb, rc), false, health);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			new EthCrossCheck(Arrays.asList(ra, rb), true, health);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	@Test
	public void simulationRevertOnEitherSourceBlocksTheSend() {
		byte[] data = Erc20Calls.transfer(ME, BigInteger.ONE);
		EthCrossCheck.Simulation ok = check().simulate(ME, DAI,
				BigInteger.ZERO, data);
		assertTrue(ok.ok());
		assertEquals(2, ok.estimates.size());
		b.callError = EthCrossCheck.REVERT_CODE;
		b.errorData = "0x08c379a0";
		assertEquals(EthCrossCheck.SimStatus.WOULD_FAIL,
				check().simulate(ME, DAI, BigInteger.ZERO, data).status);
		a.callError = EthCrossCheck.REVERT_CODE;
		b.errorData = null;
		assertEquals("code 3 without revert data is not a verdict",
				EthCrossCheck.SimStatus.UNAVAILABLE,
				check().simulate(ME, DAI, BigInteger.ZERO, data).status);
		a.callError = 0;
		b.callError = 0;
		a.estimateError = REVERT;
		a.errorData = "0x";
		assertEquals(EthCrossCheck.SimStatus.WOULD_FAIL,
				check().simulate(ME, DAI, BigInteger.ZERO, data).status);
		a.estimateError = -32000;
		b.estimateError = -32000;
		a.errorData = null;
		assertEquals("a bare server error is not a verdict",
				EthCrossCheck.SimStatus.UNAVAILABLE,
				check().simulate(ME, DAI, BigInteger.ZERO, data).status);
		a.estimateError = -32005;
		b.estimateError = -32005;
		EthCrossCheck.Simulation limited = check().simulate(ME, DAI,
				BigInteger.ZERO, data);
		assertEquals(EthCrossCheck.SimStatus.UNAVAILABLE, limited.status);
		assertFalse(limited.ok());
		assertTrue("an error reply from both is not an outage",
				health.usable(cfg.readAEndpoint()));
		assertTrue(health.usable(cfg.readBEndpoint()));
		assertEquals(0, health.failureCount());
	}

	@Test
	public void aSimulationErrorFromOneSourceAloneIsHeldAgainstThatSource() {
		byte[] data = Erc20Calls.transfer(ME, BigInteger.ONE);
		EthEndpointConfig.Health h = new EthEndpointConfig.Health();
		EthCrossCheck c = checked(h);
		b.estimateError = -32000;
		assertEquals(EthCrossCheck.SimStatus.UNAVAILABLE,
				c.simulate(ME, DAI, BigInteger.ZERO, data).status);
		assertTrue(h.resting(cfg.readBEndpoint()));
		assertTrue(h.usable(cfg.readAEndpoint()));
		assertEquals(1, h.failureCount());
		b.estimateError = 0;
		h = new EthEndpointConfig.Health();
		c = checked(h);
		a.callError = EthCrossCheck.REVERT_CODE;
		assertEquals(EthCrossCheck.SimStatus.UNAVAILABLE,
				c.simulate(ME, DAI, BigInteger.ZERO, data).status);
		assertTrue(h.resting(cfg.readAEndpoint()));
		assertTrue(h.usable(cfg.readBEndpoint()));
		assertEquals(1, h.failureCount());
		a.callError = 0;
		h = new EthEndpointConfig.Health();
		c = checked(h);
		a.estimateError = REVERT;
		a.errorData = "0x";
		assertEquals(EthCrossCheck.SimStatus.WOULD_FAIL,
				c.simulate(ME, DAI, BigInteger.ZERO, data).status);
		assertTrue(h.usable(cfg.readAEndpoint()));
		assertTrue(h.usable(cfg.readBEndpoint()));
		assertEquals(0, h.failureCount());
	}

	private EthCrossCheck checked(EthEndpointConfig.Health h) {
		EthCrossCheck c = EthCrossCheck.forPlan(cfg.readPlan(h), net, WALLET,
				h);
		assertNotNull(c);
		c.chainIds();
		return c;
	}

	@Test
	public void simulationWithDifferentReturnDataIsRefused() {
		a.callResult = "0x" + zeros(31) + "01";
		b.callResult = "0x" + zeros(32);
		assertEquals(EthCrossCheck.SimStatus.DISAGREE,
				check().simulate(ME, DAI, BigInteger.ZERO, new byte[0]).status);
	}

	@Test
	public void simulationUsesLatestAndTheExactCalldata() {
		byte[] data = Erc20Calls.transfer(ME, BigInteger.TEN);
		check().simulate(ME, DAI, BigInteger.ZERO, data);
		for (EthNetFake.Call call : net.calls) {
			if (call.method.equals("eth_call")) {
				assertEquals("latest", call.params.get(1));
				assertTrue(call.body.contains(EthRpc.hex(data)));
				assertTrue(call.body.contains(ME.toLowerHex()));
			}
		}
	}

	@Test
	public void nonceReadingCoversPendingAndLatestOnBoth() {
		a.pending = 7;
		a.latest = 6;
		b.pending = 5;
		b.latest = 5;
		EthCrossCheck.Outcome<EthNonce.Reading> o = check().nonces(ME, 0);
		assertTrue(o.agreed());
		assertEquals(Arrays.asList(BigInteger.valueOf(7), BigInteger.valueOf(5)),
				o.value.pending);
		assertEquals(Arrays.asList(BigInteger.valueOf(6), BigInteger.valueOf(5)),
				o.value.latest);
		b.down = true;
		assertEquals(EthCrossCheck.Status.UNAVAILABLE,
				check().nonces(ME, 0).status);
	}

	@Test
	public void aLyingSourceCannotPushTheNonceAhead() {
		a.pending = 1005;
		a.latest = 1005;
		b.pending = 5;
		b.latest = 5;
		EthCrossCheck.Outcome<EthNonce.Reading> o = check().nonces(ME, 0);
		assertEquals(EthCrossCheck.Status.DISAGREE, o.status);
		assertNull(o.value);
		a.latest = 5;
		assertEquals(EthCrossCheck.Status.DISAGREE,
				check().nonces(ME, 3).status);
		a.pending = 9;
		assertEquals(EthCrossCheck.Status.DISAGREE,
				check().nonces(ME, 1).status);
		assertEquals("our own unconsumed sends explain the gap",
				EthCrossCheck.Status.AGREED, check().nonces(ME, 2).status);
		try {
			check().nonces(ME, -1);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	private static String receipt(byte[] tx, byte[] block, long number) {
		return receipt(tx, block, number, 21000);
	}

	private static String receipt(byte[] tx, byte[] block, long number,
			long gasUsed) {
		return "{\"transactionHash\":" + hex(tx) + ",\"blockHash\":"
				+ hex(block) + ",\"blockNumber\":" + q(number)
				+ ",\"status\":\"0x1\",\"gasUsed\":" + q(gasUsed)
				+ ",\"effectiveGasPrice\":" + q(1) + ",\"from\":\""
				+ ME.toLowerHex() + "\",\"to\":null,\"logs\":[]}";
	}

	@Test
	public void receiptsMustAgreeOnInclusion() {
		byte[] tx = filled(32, 0x22);
		EthCrossCheck.Outcome<EthRpc.Receipt> none = check().receipt(tx);
		assertTrue(none.agreed());
		assertNull(none.value);
		a.receipt = receipt(tx, filled(32, 1), 10);
		EthCrossCheck.Outcome<EthRpc.Receipt> one = check().receipt(tx);
		assertEquals(EthCrossCheck.Status.DISAGREE, one.status);
		assertNotNull(one.perSource.get(0));
		assertNull(one.perSource.get(1));
		b.receipt = receipt(tx, filled(32, 2), 10);
		assertEquals(EthCrossCheck.Status.DISAGREE, check().receipt(tx).status);
		b.receipt = receipt(tx, filled(32, 1), 10);
		EthCrossCheck.Outcome<EthRpc.Receipt> both = check().receipt(tx);
		assertTrue(both.agreed());
		assertArrayEquals(filled(32, 1), both.value.blockHash);
		b.receipt = receipt(tx, filled(32, 1), 10, 30000);
		EthCrossCheck.Outcome<EthRpc.Receipt> fee = check().receipt(tx);
		assertEquals("same inclusion but another fee paid",
				EthCrossCheck.Status.DISAGREE, fee.status);
		assertNull(fee.value);
		assertTrue(fee.perSource.get(0).sameInclusion(fee.perSource.get(1)));
	}

	private static String log(long block, long index) {
		return "{\"address\":\"" + DAI.toLowerHex() + "\",\"topics\":["
				+ hex(filled(32, 0xdd)) + "],\"data\":\"0x\",\"blockNumber\":"
				+ q(block) + ",\"blockHash\":" + hex(filled(32, (int) block))
				+ ",\"transactionHash\":" + hex(filled(32, 2))
				+ ",\"logIndex\":" + q(index) + "}";
	}

	@Test
	public void logsAreComparedAsSetsWithinTheSmallerRange() {
		EthRpc.LogFilter filter = new EthRpc.LogFilter(1000, 1099,
				Collections.singletonList(DAI), Collections.emptyList());
		a.logs = "[" + log(1001, 0) + "," + log(1050, 3) + "]";
		b.logs = "[" + log(1050, 3) + "," + log(1001, 0) + "]";
		EthCrossCheck.Outcome<List<EthRpc.Log>> o = check().logs(filter);
		assertTrue(o.agreed());
		assertEquals(2, o.value.size());
		assertEquals(1001, o.value.get(0).blockNumber);
		b.logs = "[" + log(1050, 3) + "]";
		assertEquals(EthCrossCheck.Status.DISAGREE, check().logs(filter).status);
		EthRpc.LogFilter wide = new EthRpc.LogFilter(1000, 3000,
				Collections.singletonList(DAI), Collections.emptyList());
		EthCrossCheck c = check();
		int before = net.calls.size();
		assertEquals(EthCrossCheck.Status.UNAVAILABLE, c.logs(wide).status);
		assertEquals(before, net.calls.size());
		assertEquals(2000, cfg.readPlan(health).logsChunk());
	}

	@Test
	public void finalizedBlockIsTheLowerOfBoth() {
		a.finalized = 950;
		b.finalized = 940;
		EthCrossCheck.Outcome<Long> o = check().finalizedBlock();
		assertTrue(o.agreed());
		assertEquals(Long.valueOf(940), o.value);
	}

	@Test
	public void blockHashesMustMatchForTheSameNumber() {
		assertTrue(check().blockAt(900).agreed());
		b.blockHash = filled(32, 0x12);
		assertEquals(EthCrossCheck.Status.DISAGREE, check().blockAt(900).status);
	}

	@Test
	public void feeHistoriesAreReadAtTheLowerHeadAndMustMatchExactly() {
		EthFeeGuard guard = EthFeeGuard.inMemory();
		EthFeeGuard.Estimate e = check().fees(guard, 1000);
		assertNotNull(e);
		assertFalse(e.disagree);
		assertEquals(EthFeeGuard.GWEI.multiply(BigInteger.TEN), e.baseFee);
		for (EthNetFake.Call call : net.calls) {
			if (call.method.equals("eth_feeHistory")) {
				assertEquals("0x3e8", call.params.get(1));
			}
		}
		b.feeHistory = EthNetFake.feeHistoryJson(new long[]{10, 10, 10, 10,
				10, 10, 10, 10, 10, 10, 10}, new long[]{9, 9, 9, 9, 9, 9, 9,
				9, 9, 9}, new long[]{9, 9, 9, 9, 9, 9, 9, 9, 9, 9});
		EthCrossCheck.Outcome<EthRpc.FeeHistory> o = check().feeHistories(1000);
		assertEquals(EthCrossCheck.Status.DISAGREE, o.status);
		assertNull(o.value);
		EthFeeGuard.Estimate split = check().fees(guard, 1000);
		assertNotNull(split);
		assertTrue(split.disagree);
		assertEquals("the lower tip is used",
				EthFeeGuard.GWEI.multiply(BigInteger.valueOf(2)),
				split.tipNormal);
		assertNull("no stored baseline and no agreement",
				check().fees(EthFeeGuard.inMemory(), 1000));
		b.down = true;
		assertNull(check().fees(guard, 1000));
	}
}
