package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthSourcePoolTest {

	private static final String OWN =
			"http://2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:8545/";
	private static final String TYPED_A = "https://rpc.example.org/";
	private static final String TYPED_B = "https://rpc.example.net/";
	private static final List<EthEndpoint> R =
			EthEndpointConfig.defaultReads();
	private static final List<EthEndpoint> S =
			EthEndpointConfig.defaultSends();
	private static final List<EthEndpoint> NONE = Collections.emptyList();

	private final AtomicLong clock = new AtomicLong(9_000_000);
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health(clock::get);
	private EthEndpointConfig cfg = EthEndpointConfig.defaults();

	private List<String> pair() {
		return urls(cfg.readPlan(health).sources);
	}

	private static List<String> urls(List<EthEndpoint> list) {
		List<String> out = new ArrayList<>();
		for (EthEndpoint e : list) out.add(e.url);
		return out;
	}

	private static List<String> urls(EthEndpoint... list) {
		return urls(Arrays.asList(list));
	}

	private static EthEndpoint read(String url) {
		return EthEndpoint.parse(url, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN);
	}

	@Test
	public void theBuiltInListIsUsedInItsOrder() {
		assertEquals(Arrays.asList(
				"https://ethereum-rpc.publicnode.com/",
				"https://public-eth.nownodes.io/",
				"https://ethereum-rpc.polkachu.com/",
				"https://ethereum-json-rpc.stakely.io/",
				"https://eth.blockrazor.xyz/",
				EthEndpointConfig.DEFAULT_ONION_READ + "/"),
				urls(cfg.publicReadCandidates()));
		assertEquals(Arrays.asList(
				"https://rpc.flashbots.net/fast",
				"https://rpc.mevblocker.io/",
				"https://eth.rpc.blxrbdn.com/"),
				urls(cfg.sendCandidates()));
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(health);
		assertTrue(plan.complete());
		assertFalse(plan.trustedAlone);
		assertFalse(plan.ownNode);
		assertEquals(urls(R.get(0), R.get(1)), urls(plan.sources));
		assertEquals(2000, plan.logsChunk());
		assertTrue(plan.sendOperatorDistinct);
	}

	@Test
	public void everyPairOfBuiltInSourcesHasTwoOperators() {
		for (int i = 0; i < R.size(); i++) {
			for (int j = i + 1; j < R.size(); j++) {
				assertTrue(EthEndpointConfig.pairable(R.get(i), R.get(j)));
			}
		}
		for (EthEndpoint e : R) assertTrue(e.allowsLogs());
	}

	@Test
	public void noBuiltInAddressAndNoOperatorIsInBothLists() {
		assertEquals(6, R.size());
		assertEquals(3, S.size());
		for (EthEndpoint read : R) {
			for (EthEndpoint send : S) {
				assertNotEquals(read.url, send.url);
				assertNotEquals(read.id(), send.id());
				assertNotEquals(read.registrableDomain(),
						send.registrableDomain());
				assertNotEquals(read.operator(), send.operator());
				assertFalse(read.sameOperator(send));
				assertFalse(send.sameOperator(read));
			}
		}
		for (int i = 0; i < S.size(); i++) {
			for (int j = i + 1; j < S.size(); j++) {
				assertFalse(S.get(i).sameOperator(S.get(j)));
			}
		}
	}

	@Test
	public void aBuiltInSendNodeIsLeftOutOnceItsOperatorServedARead() {
		EthEndpoint theirs = read("https://rpc2.mevblocker.io/");
		assertEquals(urls(S), urls(EthSourcePool.eligibleSends(cfg, health,
				NONE)));
		assertFalse(health.operatorServedARead(S.get(1)));
		health.servedARead(theirs);
		assertTrue(health.operatorServedARead(S.get(1)));
		assertFalse(health.operatorServedARead(S.get(0)));
		assertEquals(urls(S.get(0), S.get(2)),
				urls(EthSourcePool.eligibleSends(cfg, health, NONE)));
		EthEndpointConfig.Health saved = health.successorInTheSameSession();
		assertTrue(saved.operatorServedARead(S.get(1)));
		assertEquals(urls(S.get(0), S.get(2)),
				urls(EthSourcePool.eligibleSends(cfg, saved, NONE)));
		EthEndpointConfig.Health reopened = health.successor();
		assertFalse(reopened.operatorServedARead(S.get(1)));
		assertEquals(urls(S), urls(EthSourcePool.eligibleSends(cfg, reopened,
				NONE)));
		cfg = cfg.withSend("https://rpc.mevblocker.io/");
		assertEquals(Collections.singletonList("https://rpc.mevblocker.io/"),
				urls(EthSourcePool.eligibleSends(cfg, health, NONE)));
	}

	@Test
	public void typedSourcesGoInFrontOfTheBuiltInList() {
		cfg = cfg.withReadA(TYPED_A);
		assertEquals(TYPED_A, cfg.publicReadCandidates().get(0).url);
		assertEquals(7, cfg.publicReadCandidates().size());
		assertEquals(Arrays.asList(TYPED_A, R.get(0).url), pair());
		assertEquals(EthEndpoint.LOGS_RANGE_UNKNOWN,
				cfg.readPlan(health).logsChunk());
		cfg = EthEndpointConfig.defaults().withReadB(TYPED_B);
		assertEquals(Arrays.asList(TYPED_B, R.get(0).url),
				urls(cfg.readPlan(new EthEndpointConfig.Health(clock::get))
						.sources));
		cfg = EthEndpointConfig.defaults()
				.withReadA(EthEndpointConfig.DEFAULT_READ_B);
		List<EthEndpoint> again = cfg.publicReadCandidates();
		assertEquals(6, again.size());
		assertTrue(again.get(0).userEntered());
		assertEquals(Arrays.asList(R.get(1).url, R.get(0).url),
				urls(again.subList(0, 2)));
	}

	@Test
	public void twoTypedSourcesAreNeverAPair() {
		cfg = cfg.withReadA(TYPED_A).withReadB(TYPED_B);
		assertEquals(Arrays.asList(TYPED_A, TYPED_B, R.get(0).url),
				urls(cfg.publicReadCandidates().subList(0, 3)));
		assertEquals(Arrays.asList(TYPED_A, R.get(0).url), pair());
		health.markUnreachable(read(TYPED_A));
		assertEquals(Arrays.asList(TYPED_B, R.get(0).url), pair());
		for (EthEndpoint e : R) health.markWrongChain(e);
		assertFalse(cfg.readPlan(health).complete());
		assertTrue(cfg.readPlan(health).sources.isEmpty());
	}

	@Test
	public void sourcesOfOneOperatorAreNeverAPair() {
		cfg = cfg.withReadA("https://other.publicnode.com/");
		assertEquals(Arrays.asList("https://other.publicnode.com/",
				R.get(1).url), pair());
		for (int i = 1; i < R.size(); i++) health.markWrongChain(R.get(i));
		assertFalse(cfg.readPlan(health).complete());
	}

	@Test
	public void theOwnNodeRulesAreUnchanged() {
		cfg = cfg.withOwnNode(OWN, false);
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(health);
		assertTrue(plan.complete());
		assertTrue(plan.trustedAlone);
		assertTrue(plan.ownNode);
		assertEquals(Collections.singletonList(OWN), urls(plan.sources));
		assertEquals(EthEndpoint.LOGS_RANGE_OWN_NODE, plan.logsChunk());
		EthEndpoint own = cfg.ownNodeEndpoint();
		assertNotNull(own);
		health.markUnreachable(own);
		assertEquals(Collections.singletonList(OWN), pair());
		cfg = cfg.withOwnNode(OWN, true);
		EthEndpointConfig.Health fresh =
				new EthEndpointConfig.Health(clock::get);
		plan = cfg.readPlan(fresh);
		assertTrue(plan.complete());
		assertFalse(plan.trustedAlone);
		assertTrue(plan.ownNode);
		assertEquals(Arrays.asList(OWN, R.get(0).url), urls(plan.sources));
		fresh.markUnreachable(R.get(0));
		assertEquals(Arrays.asList(OWN, R.get(1).url),
				urls(cfg.readPlan(fresh).sources));
		fresh.markUnreachable(own);
		assertEquals(Arrays.asList(OWN, R.get(1).url),
				urls(cfg.readPlan(fresh).sources));
		fresh.markWrongChain(own);
		assertFalse(cfg.readPlan(fresh).complete());
		assertTrue(cfg.readPlan(fresh).ownNode);
		cfg = EthEndpointConfig.defaults().withOwnNode(OWN, true)
				.withReadA(TYPED_A);
		assertEquals(Arrays.asList(OWN, R.get(0).url),
				urls(cfg.readPlan(new EthEndpointConfig.Health(clock::get))
						.sources));
	}

	@Test
	public void thePairStaysWhileBothAreFine() {
		assertEquals(urls(R.get(0), R.get(1)), pair());
		for (EthEndpoint e : R) health.markOk(e);
		for (int i = 0; i < 20; i++) {
			clock.addAndGet(600_000);
			assertEquals(urls(R.get(0), R.get(1)), pair());
		}
	}

	@Test
	public void onlyTheFailedSourceIsReplaced() {
		assertEquals(urls(R.get(0), R.get(1)), pair());
		health.markUnreachable(R.get(0));
		assertEquals(urls(R.get(1), R.get(2)), pair());
		health.markUnreachable(R.get(2));
		assertEquals(urls(R.get(1), R.get(3)), pair());
		health.markUnreachable(R.get(1));
		assertEquals(urls(R.get(3), R.get(4)), pair());
	}

	@Test
	public void aStandbySeenWorkingIsPreferredAsTheReplacement() {
		assertEquals(urls(R.get(0), R.get(1)), pair());
		health.markOk(R.get(3));
		health.markUnreachable(R.get(0));
		assertEquals(urls(R.get(1), R.get(3)), pair());
	}

	@Test
	public void aRecoveredSourceDoesNotComeBackAtOnce() {
		assertEquals(urls(R.get(0), R.get(1)), pair());
		health.markUnreachable(R.get(0));
		assertEquals(urls(R.get(1), R.get(2)), pair());
		clock.addAndGet(30_000);
		assertTrue(health.usable(R.get(0)));
		assertEquals(urls(R.get(1), R.get(2)), pair());
		health.markOk(R.get(0));
		assertEquals(urls(R.get(1), R.get(2)), pair());
		clock.addAndGet(EthSourcePool.RETURN_AFTER_MS - 30_001);
		assertEquals(urls(R.get(1), R.get(2)), pair());
		clock.addAndGet(1);
		assertEquals(urls(R.get(0), R.get(1)), pair());
	}

	@Test
	public void aSourceThatWasNotSeenWorkingDoesNotComeBack() {
		assertEquals(urls(R.get(0), R.get(1)), pair());
		health.markUnreachable(R.get(0));
		assertEquals(urls(R.get(1), R.get(2)), pair());
		clock.addAndGet(3_600_000);
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				health.state(R.get(0)));
		assertEquals(urls(R.get(1), R.get(2)), pair());
	}

	@Test
	public void aRecoveredSourceComesBackWhenThePairChangesAnyway() {
		assertEquals(urls(R.get(0), R.get(1)), pair());
		health.markUnreachable(R.get(0));
		assertEquals(urls(R.get(1), R.get(2)), pair());
		clock.addAndGet(30_000);
		health.markOk(R.get(0));
		health.markUnreachable(R.get(2));
		assertEquals(urls(R.get(0), R.get(1)), pair());
	}

	@Test
	public void restingSourcesAreTriedWhenNothingElseIsLeft() {
		for (int i = R.size() - 1; i >= 0; i--) {
			health.markUnreachable(R.get(i));
			clock.addAndGet(1_000);
		}
		for (EthEndpoint e : R) assertTrue(health.resting(e));
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(health);
		assertTrue(plan.complete());
		assertEquals(urls(R.get(4), R.get(5)), urls(plan.sources));
		EthEndpointConfig.Health other =
				new EthEndpointConfig.Health(clock::get);
		for (EthEndpoint e : R) other.markUnreachable(e);
		other.markWrongChain(R.get(0));
		assertEquals(urls(R.get(1), R.get(2)),
				urls(cfg.readPlan(other).sources));
		for (int i = 2; i < R.size(); i++) other.markWrongChain(R.get(i));
		assertFalse(cfg.readPlan(other).complete());
	}

	@Test
	public void oneRestingSourceIsUsedOnlyWhenNoOtherPartnerExists() {
		assertEquals(urls(R.get(0), R.get(1)), pair());
		for (int i = 2; i < R.size(); i++) health.markUnreachable(R.get(i));
		clock.addAndGet(1_000);
		health.markUnreachable(R.get(1));
		assertEquals(urls(R.get(0), R.get(2)), pair());
	}

	@Test
	public void twoStandbysAreDueAndNotAgainWithinFiveMinutes() {
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(health);
		assertEquals(urls(R.get(2), R.get(3)),
				urls(EthSourcePool.standbysDue(cfg, health, plan)));
		assertTrue(EthSourcePool.standbysDue(cfg, health, plan).isEmpty());
		clock.addAndGet(EthEndpointConfig.Health.STANDBY_EVERY_MS);
		health.markUnreachable(R.get(2));
		assertEquals(urls(R.get(3), R.get(4)),
				urls(EthSourcePool.standbysDue(cfg, health, plan)));
		cfg = cfg.withOwnNode(OWN, false);
		EthEndpointConfig.Health fresh =
				new EthEndpointConfig.Health(clock::get);
		assertTrue(EthSourcePool.standbysDue(cfg, fresh,
				cfg.readPlan(fresh)).isEmpty());
		assertTrue(EthSourcePool.standbysDue(
				EthEndpointConfig.blockedUntilConfirmed(), fresh,
				EthEndpointConfig.blockedUntilConfirmed().readPlan(fresh))
				.isEmpty());
	}

	@Test
	public void aSendNodeMustBeRunBySomeoneElseThanTheReadSourcesInUse() {
		assertEquals(urls(S), urls(EthSourcePool.eligibleSends(cfg, health,
				NONE)));
		health.markUnreachable(R.get(0));
		assertEquals(urls(R.get(1), R.get(2)), pair());
		assertEquals(urls(S), urls(EthSourcePool.eligibleSends(cfg, health,
				NONE)));
		EthEndpointConfig.Health fresh =
				new EthEndpointConfig.Health(clock::get);
		cfg = cfg.withReadA("https://rpc2.mevblocker.io/");
		assertEquals(Arrays.asList("https://rpc2.mevblocker.io/",
				R.get(0).url), urls(cfg.readPlan(fresh).sources));
		assertEquals(urls(S.get(0), S.get(2)),
				urls(EthSourcePool.eligibleSends(cfg, fresh, NONE)));
		assertTrue(cfg.readPlan(fresh).sendOperatorDistinct);
		fresh = new EthEndpointConfig.Health(clock::get);
		cfg = EthEndpointConfig.defaults()
				.withReadB("https://rpc.bloxroute.com/");
		assertEquals(Arrays.asList("https://rpc.bloxroute.com/",
				R.get(0).url), urls(cfg.readPlan(fresh).sources));
		assertEquals(urls(S.get(0), S.get(1)),
				urls(EthSourcePool.eligibleSends(cfg, fresh, NONE)));
	}

	@Test
	public void aTypedSendNodeIsUsedAlone() {
		cfg = cfg.withSend("https://send.example.org/");
		assertTrue(cfg.ownSendNode());
		assertEquals(Collections.singletonList("https://send.example.org/"),
				urls(EthSourcePool.eligibleSends(cfg, health, NONE)));
		cfg = cfg.withSend("https://rpc2.publicnode.com/");
		assertTrue(EthSourcePool.eligibleSends(cfg, health, NONE).isEmpty());
		assertFalse(cfg.readPlan(health).sendOperatorDistinct);
		health.markUnreachable(R.get(0));
		assertEquals(Collections.singletonList("https://rpc2.publicnode.com/"),
				urls(EthSourcePool.eligibleSends(cfg, health, NONE)));
		assertTrue(EthSourcePool.eligibleSends(
				EthEndpointConfig.blockedUntilConfirmed(), health, NONE)
				.isEmpty());
	}

	@Test
	public void builtInSendNodesStayApartFromTheGivenOperators() {
		List<EthEndpoint> apart = Arrays.asList(
				read("https://thor.flashbots.net"),
				read("https://node.example.com"));
		assertEquals(urls(S.get(1), S.get(2)),
				urls(EthSourcePool.eligibleSends(cfg, health, apart)));
		cfg = cfg.withSend("https://rpc.flashbots.net/fast");
		assertEquals(Collections.singletonList(
				"https://rpc.flashbots.net/fast"),
				urls(EthSourcePool.eligibleSends(cfg, health, apart)));
	}

	@Test
	public void withoutACompletePairEveryPossibleReadOperatorIsExcluded() {
		cfg = cfg.withReadA("https://rpc.bloxroute.com/");
		for (EthEndpoint e : R) health.markWrongChain(e);
		assertFalse(cfg.readPlan(health).complete());
		assertEquals(urls(S.get(0), S.get(1)),
				urls(EthSourcePool.eligibleSends(cfg, health, NONE)));
	}

	@Test
	public void restingSendNodesGoLastAndWrongChainOnesAreLeftOut() {
		health.markUnreachable(S.get(0));
		clock.addAndGet(1_000);
		health.markUnreachable(S.get(1));
		health.markUnreachable(S.get(1));
		EthEndpoint fourth = EthEndpoint.parse("https://send.example.org/",
				EthEndpoint.Role.SEND, EthEndpoint.Source.USER,
				EthEndpoint.LOGS_RANGE_UNKNOWN);
		List<EthEndpoint> nodes = new ArrayList<>(S);
		nodes.add(fourth);
		health.markWrongChain(S.get(2));
		assertEquals(urls(fourth, S.get(0), S.get(1)),
				urls(EthSourcePool.sendOrder(nodes, health)));
		clock.addAndGet(29_000);
		assertEquals(urls(S.get(0), fourth, S.get(1)),
				urls(EthSourcePool.sendOrder(nodes, health)));
	}

	@Test
	public void theStatusNamesWhatIsInUseAndCountsTheBuiltInSources() {
		EthNodeStatus s = EthSourcePool.status(cfg, health, NONE);
		assertEquals(2, s.reads.size());
		assertEquals(R.get(0).url, s.reads.get(0).endpoint.url);
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				s.reads.get(0).state);
		assertNotNull(s.send);
		assertEquals(S.get(0).url, s.send.endpoint.url);
		assertEquals(0, s.answering);
		assertEquals(6, s.builtIn);
		assertFalse(s.allChecked);
		assertFalse(s.ownNode);
		assertFalse(s.ownNodeAlone);
		for (int i = 0; i < 4; i++) health.markOk(R.get(i));
		health.markUnreachable(R.get(4));
		health.markWrongChain(R.get(5));
		health.markOk(S.get(0));
		s = EthSourcePool.status(cfg, health, NONE);
		assertEquals(4, s.answering);
		assertTrue(s.allChecked);
		assertEquals(EthEndpointConfig.Health.State.OK, s.reads.get(1).state);
		assertEquals(EthEndpointConfig.Health.State.OK, s.send.state);
		s = EthSourcePool.status(EthEndpointConfig.blockedUntilConfirmed(),
				health, NONE);
		assertTrue(s.reads.isEmpty());
		assertNull(s.send);
		assertEquals(0, s.builtIn);
		cfg = cfg.withOwnNode(OWN, false).withSend("https://rpc2.example.org/");
		s = EthSourcePool.status(cfg, new EthEndpointConfig.Health(
				clock::get), NONE);
		assertTrue(s.ownNodeAlone);
		assertTrue(s.ownNode);
		assertEquals(1, s.reads.size());
		assertEquals(OWN, s.reads.get(0).endpoint.url);
		assertEquals("https://rpc2.example.org/", s.send.endpoint.url);
	}

	@Test
	public void aBuiltInSourceOnAnotherChainIsNotCountedAsAnsweringAndIsNotShown() {
		for (EthEndpoint e : R) health.markOk(e);
		for (EthEndpoint e : S) health.markOk(e);
		assertEquals(6, EthSourcePool.status(cfg, health, NONE).answering);
		health.markWrongChain(R.get(0));
		health.markWrongChain(S.get(0));
		EthNodeStatus s = EthSourcePool.status(cfg, health, NONE);
		assertEquals(5, s.answering);
		assertEquals(6, s.builtIn);
		assertTrue(s.allChecked);
		assertEquals(urls(R.get(1), R.get(2)), pair());
		assertEquals(R.get(1).url, s.reads.get(0).endpoint.url);
		assertEquals(R.get(2).url, s.reads.get(1).endpoint.url);
		assertNotNull(s.send);
		assertEquals(S.get(1).url, s.send.endpoint.url);
		assertTrue(EthSourcePool.standbysDue(cfg, health,
				cfg.readPlan(health)).isEmpty());
		clock.addAndGet(3_600_000);
		List<EthEndpoint> standbys = EthSourcePool.standbysDue(cfg, health,
				cfg.readPlan(health));
		assertEquals(urls(R.get(3), R.get(4)), urls(standbys));
		assertFalse(urls(EthSourcePool.probesDue(cfg, health, NONE))
				.contains(R.get(0).url));
		assertEquals(5, EthSourcePool.status(cfg, health, NONE).answering);
	}

	@Test
	public void theNodeScreenProbesEverySourceOnceAndLeavesRestingOnesAlone() {
		health.markUnreachable(R.get(3));
		health.markWrongChain(R.get(4));
		List<EthEndpoint> due = EthSourcePool.probesDue(cfg, health, NONE);
		assertEquals(urls(R.get(0), R.get(1), R.get(2), R.get(5),
				S.get(0)), urls(due));
		assertTrue(EthSourcePool.probesDue(cfg, health, NONE).isEmpty());
		assertTrue(EthSourcePool.probesDue(
				EthEndpointConfig.blockedUntilConfirmed(), health, NONE)
				.isEmpty());
		cfg = cfg.withOwnNode(OWN, false);
		due = EthSourcePool.probesDue(cfg,
				new EthEndpointConfig.Health(clock::get), NONE);
		assertEquals(urls(cfg.ownNodeEndpoint(), S.get(0)), urls(due));
		cfg = cfg.withOwnNode(OWN, true);
		due = EthSourcePool.probesDue(cfg,
				new EthEndpointConfig.Health(clock::get), NONE);
		assertEquals(OWN, due.get(0).url);
		assertEquals(8, due.size());
	}
}
