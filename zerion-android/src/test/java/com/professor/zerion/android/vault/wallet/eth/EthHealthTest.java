package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class EthHealthTest {

	private static final String WALLET = "wallet-health-01";
	private static final List<EthEndpoint> READS =
			EthEndpointConfig.defaultReads();
	private static final EthEndpoint A = READS.get(0);
	private static final EthEndpoint B = READS.get(1);
	private static final EthEndpoint C = READS.get(2);

	private final AtomicLong clock = new AtomicLong(5_000_000);
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health(clock::get);

	private EthEndpointConfig.Health.State state(EthEndpoint e) {
		return health.state(e);
	}

	@Test
	public void theRestGrowsWithEveryFailureInARowAndStopsAtTenMinutes() {
		long[] want = {30_000, 60_000, 120_000, 300_000, 600_000, 600_000,
				600_000};
		for (int i = 0; i < want.length; i++) {
			health.markUnreachable(A);
			assertEquals(Math.min(i + 1, 5), health.failuresInARow(A));
			assertEquals(clock.get() + want[i], health.restEndsAt(A));
			assertTrue(health.resting(A));
			assertFalse(health.usable(A));
			assertEquals(EthEndpointConfig.Health.State.UNREACHABLE, state(A));
			clock.addAndGet(want[i] - 1);
			assertTrue(health.resting(A));
			clock.addAndGet(1);
			assertFalse(health.resting(A));
			assertTrue(health.usable(A));
			assertEquals(EthEndpointConfig.Health.State.UNCHECKED, state(A));
		}
		assertEquals(want.length, health.failureCount());
	}

	@Test
	public void aNodeOfTheUserThatHasNoStandInRestsHalfAMinuteAtMost() {
		EthEndpoint own = EthEndpoint.tryParse("http://7ikxpzt676bjj3vvgdfafr"
				+ "yn3qtyvhf4oscja3wzv6ga2nzo2z3ugoqd.onion",
				EthEndpoint.Role.READ, EthEndpoint.Source.OWN_NODE,
				EthEndpoint.LOGS_RANGE_OWN_NODE);
		EthEndpoint send = EthEndpoint.tryParse("https://rpc.example.org",
				EthEndpoint.Role.SEND, EthEndpoint.Source.USER,
				EthEndpoint.LOGS_RANGE_UNKNOWN);
		EthEndpoint typedRead = EthEndpoint.tryParse(
				"https://read.example.org", EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN);
		assertTrue(own != null && send != null && typedRead != null);
		for (int i = 0; i < 6; i++) {
			health.markUnreachable(own);
			assertEquals(clock.get() + 30_000, health.restEndsAt(own));
			health.markLimited(send);
			assertEquals(clock.get() + 30_000, health.restEndsAt(send));
			clock.addAndGet(30_000);
			assertTrue(health.usable(own));
			assertTrue(health.usable(send));
		}
		health.markUnreachable(typedRead);
		health.markUnreachable(typedRead);
		assertEquals(clock.get() + 60_000, health.restEndsAt(typedRead));
	}

	@Test
	public void aLimitedOrRefusedSourceRestsAtLeastAMinute() {
		health.markLimited(A);
		assertEquals(clock.get() + 60_000, health.restEndsAt(A));
		clock.addAndGet(60_000);
		health.markLimited(A);
		assertEquals(clock.get() + 60_000, health.restEndsAt(A));
		clock.addAndGet(60_000);
		health.markLimited(A);
		assertEquals(clock.get() + 120_000, health.restEndsAt(A));
		health.note(B, new EthRpc.RpcException(EthRpc.Detail.LIMITED),
				clock.get(), false);
		assertEquals(clock.get() + 60_000, health.restEndsAt(B));
	}

	@Test
	public void tenAnswersInARowClearTheRowOfFailuresAndFewerDoNot() {
		for (int i = 0; i < 3; i++) {
			health.markUnreachable(A);
			clock.set(health.restEndsAt(A));
		}
		assertEquals(3, health.failuresInARow(A));
		health.markOk(A);
		assertEquals(EthEndpointConfig.Health.State.OK, state(A));
		assertEquals(3, health.failuresInARow(A));
		health.markAnswered(A);
		assertEquals(3, health.failuresInARow(A));
		health.markUnreachable(A);
		assertEquals(clock.get() + 300_000, health.restEndsAt(A));
		clock.set(health.restEndsAt(A));
		health.markOk(A);
		for (int i = 1; i < EthEndpointConfig.Health.ANSWERS_TO_FORGET; i++) {
			health.markAnswered(A);
		}
		assertEquals(4, health.failuresInARow(A));
		health.markUnreachable(A);
		assertEquals(clock.get() + 600_000, health.restEndsAt(A));
		clock.set(health.restEndsAt(A));
		health.markOk(A);
		for (int i = 1; i < EthEndpointConfig.Health.ANSWERS_TO_FORGET; i++) {
			health.markAnswered(A);
		}
		assertEquals(5, health.failuresInARow(A));
		health.markAnswered(A);
		assertEquals(0, health.failuresInARow(A));
		health.markUnreachable(A);
		assertEquals(clock.get() + 30_000, health.restEndsAt(A));
	}

	@Test
	public void aSourceThatFailsEverySecondRequestRestsLongerEachTime() {
		long[] rests = EthEndpointConfig.Health.REST_MS;
		for (int i = 0; i < rests.length + 2; i++) {
			health.markUnreachable(A);
			assertEquals(clock.get() + rests[Math.min(i, rests.length - 1)],
					health.restEndsAt(A));
			clock.set(health.restEndsAt(A));
			health.markOk(A);
			health.markAnswered(A);
		}
	}

	@Test
	public void afterItsRestASourceMustPassTheChainCheckAgain() {
		health.markOk(A);
		assertEquals(EthEndpointConfig.Health.State.OK, state(A));
		health.markUnreachable(A);
		clock.addAndGet(30_000);
		assertTrue(health.usable(A));
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED, state(A));
		assertFalse(health.answeredWithin(A, 3_600_000));
	}

	@Test
	public void theWrongChainStaysUntilTheSettingsChange() {
		health.markWrongChain(A);
		health.markOk(A);
		health.markAnswered(A);
		health.markUnreachable(A);
		clock.addAndGet(3_600_000);
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN, state(A));
		assertFalse(health.usable(A));
		assertFalse(health.resting(A));
		assertFalse(health.answeredWithin(A, Long.MAX_VALUE / 4));
		assertEquals(0, health.failureCount());
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				health.successor().state(A));
	}

	@Test
	public void nothingBringsAllSourcesBackAtOnce() {
		for (Method m : EthEndpointConfig.Health.class.getDeclaredMethods()) {
			assertNotEquals("retryUnreachable", m.getName());
		}
		health.markUnreachable(A);
		clock.addAndGet(10_000);
		health.markUnreachable(B);
		health.markLimited(C);
		clock.addAndGet(20_000);
		assertTrue(health.usable(A));
		assertTrue(health.resting(B));
		assertTrue(health.resting(C));
		health.markOk(A);
		health.markAnswered(A);
		assertTrue(health.resting(B));
		assertTrue(health.resting(C));
		clock.addAndGet(10_000);
		assertTrue(health.usable(B));
		assertTrue(health.resting(C));
	}

	@Test
	public void failuresOfOneMomentCountOnce() {
		long started = clock.get();
		clock.addAndGet(10_000);
		health.failed(A, false, started);
		health.failed(A, false, started);
		health.failed(A, false, started + 9_999);
		assertEquals(1, health.failuresInARow(A));
		assertEquals(1, health.failureCount());
		assertEquals(clock.get() + 30_000, health.restEndsAt(A));
		health.failed(A, false, clock.get());
		assertEquals(2, health.failuresInARow(A));
	}

	@Test
	public void troubleOnThePhoneIsNotHeldAgainstASource() {
		long now = clock.get();
		health.note(A, new EthRpc.RpcException(EthRpc.Detail.LOCAL), now,
				true);
		health.note(A, new EthRpc.RpcException(EthRpc.Detail.BUDGET), now,
				true);
		health.note(A, new EthRpc.RpcException(
				EthRpc.RpcException.Kind.REFUSED), now, false);
		health.note(A, new EthRpc.RpcException(
				EthRpc.RpcException.Kind.ERROR_REPLY, -32000, false), now,
				false);
		assertTrue(health.usable(A));
		assertEquals(0, health.failureCount());
		health.note(A, new EthRpc.RpcException(
				EthRpc.RpcException.Kind.ERROR_REPLY, -32000, false), now,
				true);
		assertTrue(health.resting(A));
		for (EthRpc.Detail d : new EthRpc.Detail[] {EthRpc.Detail.CONNECT,
				EthRpc.Detail.TIMEOUT, EthRpc.Detail.TROUBLE,
				EthRpc.Detail.BAD_ANSWER, EthRpc.Detail.NONE}) {
			EthEndpointConfig.Health h =
					new EthEndpointConfig.Health(clock::get);
			h.note(B, new EthRpc.RpcException(d), now, false);
			assertTrue(d.name(), h.resting(B));
			assertEquals(now + 30_000, h.restEndsAt(B));
		}
		EthEndpointConfig.Health h = new EthEndpointConfig.Health(clock::get);
		h.note(B, new EthRpc.RpcException(EthRpc.RpcException.Kind.MALFORMED),
				now, false);
		assertTrue(h.resting(B));
	}

	@Test
	public void aStandbyIsCheckedAtMostEveryFiveMinutes() {
		assertTrue(health.claimCheck(A));
		assertFalse(health.claimCheck(A));
		clock.addAndGet(EthEndpointConfig.Health.STANDBY_EVERY_MS - 1);
		assertFalse(health.claimCheck(A));
		clock.addAndGet(1);
		assertTrue(health.claimCheck(A));
		health.markOk(B);
		assertFalse(health.claimCheck(B));
		clock.addAndGet(EthEndpointConfig.Health.STANDBY_EVERY_MS - 1);
		health.markAnswered(B);
		clock.addAndGet(1);
		assertFalse(health.claimCheck(B));
		clock.addAndGet(EthEndpointConfig.Health.STANDBY_EVERY_MS);
		assertTrue(health.claimCheck(B));
	}

	@Test
	public void aRecentAnswerIsRememberedForTheSendCheck() {
		assertFalse(health.answeredWithin(A, 120_000));
		health.markOk(A);
		assertTrue(health.answeredWithin(A, 120_000));
		clock.addAndGet(120_000);
		assertTrue(health.answeredWithin(A, 120_000));
		clock.addAndGet(1);
		assertFalse(health.answeredWithin(A, 120_000));
		health.markAnswered(A);
		assertTrue(health.answeredWithin(A, 120_000));
		health.markUnreachable(A);
		assertFalse(health.answeredWithin(A, 120_000));
		clock.addAndGet(30_000);
		assertFalse(health.answeredWithin(A, 120_000));
	}

	@Test
	public void thePairInUseIsRememberedWithItsStart() {
		assertTrue(health.inUse().isEmpty());
		health.use(java.util.Arrays.asList("x", "y"));
		long since = health.inUseSince();
		assertEquals(clock.get(), since);
		clock.addAndGet(50_000);
		health.use(java.util.Arrays.asList("x", "y"));
		assertEquals(since, health.inUseSince());
		health.use(java.util.Arrays.asList("x", "z"));
		assertEquals(clock.get(), health.inUseSince());
	}

	@Test
	public void aStalledLaneGetsANewTagAtMostEveryTenSeconds() {
		EthRpc.Lane lane = health.lane(WALLET, EthTorIsolation.READ, A);
		String first = lane.tag();
		assertEquals(EthTorIsolation.read(WALLET, A), first);
		assertEquals(first, lane.tag());
		lane.stalled();
		String second = lane.tag();
		assertNotEquals(first, second);
		lane.stalled();
		clock.addAndGet(EthEndpointConfig.Health.CIRCUIT_EVERY_MS - 1);
		lane.stalled();
		assertEquals(second, lane.tag());
		clock.addAndGet(1);
		lane.stalled();
		String third = lane.tag();
		assertNotEquals(second, third);
		assertNotEquals(first, third);
		assertEquals(third, health.lane(WALLET, EthTorIsolation.READ, A)
				.tag());
		assertEquals(EthTorIsolation.read(WALLET, B),
				health.lane(WALLET, EthTorIsolation.READ, B).tag());
		assertEquals(EthTorIsolation.tag(WALLET, EthTorIsolation.SEND, A.id()),
				health.lane(WALLET, EthTorIsolation.SEND, A).tag());
		assertEquals(EthTorIsolation.read("another-wallet-01", A),
				health.lane("another-wallet-01", EthTorIsolation.READ, A)
						.tag());
	}

	@Test
	public void tagsNeverRepeatAcrossStallsAndNewSettings() {
		Set<String> seen = new HashSet<>();
		EthEndpointConfig.Health h = health;
		for (int round = 0; round < 4; round++) {
			for (EthEndpoint e : READS) {
				for (String purpose : new String[] {EthTorIsolation.READ,
						EthTorIsolation.SEND}) {
					EthRpc.Lane lane = h.lane(WALLET, purpose, e);
					assertTrue(seen.add(lane.tag()));
				}
			}
			EthRpc.Lane lane = h.lane(WALLET, EthTorIsolation.READ, A);
			for (int i = 0; i < 20; i++) {
				clock.addAndGet(EthEndpointConfig.Health.CIRCUIT_EVERY_MS);
				lane.stalled();
				assertTrue(seen.add(lane.tag()));
			}
			h = h.successor();
		}
		for (String tag : seen) {
			assertTrue(tag.startsWith(EthTorIsolation.TAG_PREFIX));
			assertEquals(EthTorIsolation.TAG_PREFIX.length()
					+ EthTorIsolation.TAG_HEX_CHARS, tag.length());
		}
	}

	@Test
	public void aRetiredHealthSaysSo() {
		EthEndpointConfig.Health next = health.successor();
		assertFalse(health.retired());
		health.retire();
		assertTrue(health.retired());
		assertFalse(next.retired());
		assertEquals(clock.get(), next.now());
	}
}
