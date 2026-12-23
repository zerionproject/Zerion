package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthDisagreeingPairTest {

	private static final String WALLET = "wallet-net-0123";
	private static final EthAddress ME = EthAddress.parse(
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");
	private static final BigInteger AT = BigInteger.valueOf(990);

	private final EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final AtomicLong clock = new AtomicLong(1_000_000);
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health(clock::get);
	private final EthEndpoint first = EthEndpointConfig.defaultReads().get(0);
	private final EthEndpoint second = EthEndpointConfig.defaultReads().get(1);
	private final EthEndpoint third = EthEndpointConfig.defaultReads().get(2);

	private List<EthEndpoint> pair() {
		return cfg.readPlan(health).sources;
	}

	private void later() {
		clock.addAndGet(EthEndpointConfig.Health.DISAGREEMENTS_APART_MS);
	}

	private void disagreeThreeTimes(EthEndpoint higher, EthEndpoint lower) {
		health.disagreed(higher, lower);
		later();
		health.disagreed(higher, lower);
		later();
		health.disagreed(higher, lower);
	}

	private static boolean holds(List<EthEndpoint> pair, EthEndpoint e) {
		for (EthEndpoint x : pair) {
			if (x.id().equals(e.id())) return true;
		}
		return false;
	}

	@Test
	public void theBuiltInPairStartsWithTheTwoHighestRanked() {
		List<EthEndpoint> p = pair();
		assertEquals(2, p.size());
		assertEquals(first.id(), p.get(0).id());
		assertEquals(second.id(), p.get(1).id());
		assertEquals(3, EthEndpointConfig.Health.DISAGREEMENTS_TO_REST);
	}

	@Test
	public void oneOrTwoDisagreementsChangeNothing() {
		pair();
		health.disagreed(first, second);
		assertFalse(health.resting(first));
		assertFalse(health.resting(second));
		later();
		health.disagreed(first, second);
		assertFalse(health.resting(second));
		assertTrue(holds(pair(), first));
		assertTrue(holds(pair(), second));
		assertEquals(0, health.failureCount());
	}

	@Test
	public void threeDisagreementsInARowRestTheLowerRankedMember() {
		pair();
		disagreeThreeTimes(first, second);
		assertTrue(health.resting(second));
		assertFalse(health.resting(first));
		assertEquals(1, health.failuresInARow(second));
		List<EthEndpoint> next = pair();
		assertEquals(2, next.size());
		assertTrue(holds(next, first));
		assertFalse(holds(next, second));
	}

	@Test
	public void disagreementsOfOneMomentCountOnce() {
		pair();
		for (int i = 0; i < 20; i++) health.disagreed(first, second);
		assertFalse(health.resting(second));
		clock.addAndGet(
				EthEndpointConfig.Health.DISAGREEMENTS_APART_MS - 1);
		for (int i = 0; i < 20; i++) health.disagreed(first, second);
		assertFalse(health.resting(second));
	}

	@Test
	public void disagreementsLongApartAreNotInARow() {
		pair();
		health.disagreed(first, second);
		later();
		health.disagreed(first, second);
		clock.addAndGet(
				EthEndpointConfig.Health.DISAGREEMENTS_FORGOTTEN_MS + 1);
		health.disagreed(first, second);
		later();
		health.disagreed(first, second);
		assertFalse(health.resting(second));
		later();
		health.disagreed(first, second);
		assertTrue(health.resting(second));
	}

	@Test
	public void aDifferentPairStartsItsOwnCount() {
		pair();
		health.disagreed(first, second);
		later();
		health.disagreed(first, second);
		later();
		health.disagreed(first, third);
		assertFalse(health.resting(second));
		assertFalse(health.resting(third));
		later();
		health.disagreed(first, second);
		assertFalse(health.resting(second));
	}

	@Test
	public void whenTheNewPairDisagreesTooTheOtherMemberIsRested() {
		pair();
		disagreeThreeTimes(first, second);
		assertTrue(health.resting(second));
		later();
		disagreeThreeTimes(first, third);
		assertTrue("the member both pairs shared is rested",
				health.resting(first));
		assertFalse(health.resting(third));
	}

	@Test
	public void theSamePairAgainRestsTheLowerRankedAgain() {
		pair();
		disagreeThreeTimes(first, second);
		later();
		disagreeThreeTimes(first, second);
		assertFalse(health.resting(first));
		assertEquals(2, health.failuresInARow(second));
	}

	@Test
	public void threeRefusedNonceReadingsRestTheLowerRankedMember()
			throws Exception {
		EthNetFake.Node a = new EthNetFake.Node();
		EthNetFake.Node b = new EthNetFake.Node();
		EthNetFake.Node c = new EthNetFake.Node();
		EthNetFake net = new EthNetFake().on(first.url, a).on(second.url, b)
				.on(third.url, c);
		EthNetworkSource source = new EthNetworkSource(WALLET, () -> cfg,
				() -> health, net,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory());
		source.noncesDiffered();
		assertEquals(0, health.failureCount());
		b.pending = 6;
		for (int round = 0; round < 3; round++) {
			EthChainSource.Nonces n = source.nonces(ME, 0);
			assertEquals(BigInteger.valueOf(6), n.pending);
			assertEquals(BigInteger.valueOf(4), n.pendingLow);
			assertFalse(health.resting(second));
			source.noncesDiffered();
			later();
		}
		assertTrue(health.resting(second));
		assertFalse(health.resting(first));
		EthChainSource.Nonces agreed = source.nonces(ME, 0);
		assertEquals(agreed.pending, agreed.pendingLow);
		assertEquals(BigInteger.valueOf(4), agreed.pending);
	}

	@Test
	public void aReadThatDisagreesIsRefusedAndOnlyTheThirdChangesThePair()
			throws Exception {
		EthNetFake.Node a = new EthNetFake.Node();
		EthNetFake.Node b = new EthNetFake.Node();
		EthNetFake.Node c = new EthNetFake.Node();
		EthNetFake net = new EthNetFake().on(first.url, a).on(second.url, b)
				.on(third.url, c);
		EthNetworkSource source = new EthNetworkSource(WALLET, () -> cfg,
				() -> health, net,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory());
		b.balance = BigInteger.valueOf(6);
		for (int round = 0; round < 3; round++) {
			try {
				source.balance(ME, AT);
				fail("the two sources disagree");
			} catch (EthSourceException e) {
				assertEquals(EthSourceException.Reason.DISAGREE, e.reason());
			}
			for (EthNetFake.Call call : net.callsTo(third.url)) {
				assertFalse("a refused read is never asked again elsewhere",
						call.method.equals("eth_getBalance"));
			}
			if (round < 2) assertFalse(health.resting(second));
			later();
		}
		assertTrue(health.resting(second));
		assertEquals(BigInteger.valueOf(5), source.balance(ME, AT));
		boolean asked = false;
		for (EthNetFake.Call call : net.callsTo(third.url)) {
			if (call.method.equals("eth_getBalance")) asked = true;
		}
		assertTrue(asked);
	}
}
