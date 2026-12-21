package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthAskTogetherTest {

	private static final String WALLET = "wallet-ask-0001";
	private static final EthTogether.Runner ONE_BY_ONE = tasks -> {
		for (Runnable r : tasks) r.run();
	};

	private final FakeChainSource fake = new FakeChainSource();
	private final EthGatedSource gated = new EthGatedSource(fake);

	public EthAskTogetherTest() {
		fake.tokensOk();
		fake.balances.put(OWN, ETH);
		fake.tokenBalance(EthTokens.USDT, OWN, BigInteger.valueOf(77));
	}

	private EthAhead wantEverything(EthTogether.Runner runner) {
		EthAhead ahead = new EthAhead(gated, runner);
		ahead.wantHead().wantFinalized().wantNonces(OWN, 0).wantFees()
				.wantSimulate(OWN, DEST, BigInteger.ONE, new byte[0])
				.wantReceipt(EthNetFake.filled(32, 1))
				.wantReceipt(EthNetFake.filled(32, 2));
		ahead.atHead(() -> {
			ahead.wantCode(DEST).wantBalance(OWN);
			for (byte[] call : EthTokenGuard.calls(EthTokens.USDT, OWN,
					DEST)) {
				ahead.wantCall(EthTokens.USDT.contract, call);
			}
			ahead.wantCallAtHead(EthTokens.USDT.contract,
					Erc20Calls.balanceOf(OWN));
		});
		return ahead;
	}

	private static int everything() {
		return 10 + EthTokenGuard.calls(EthTokens.USDT, OWN, DEST).size();
	}

	private void replayEverything(EthAhead ahead) throws Exception {
		assertEquals(fake.head, ahead.head());
		assertEquals(fake.head, ahead.head());
		assertEquals(fake.finalized, ahead.finalizedBlock());
		assertEquals(fake.nonces, ahead.nonces(OWN, 0));
		assertEquals(fake.fees, ahead.fees());
		assertEquals(fake.estimate, ahead.simulate(OWN, DEST, BigInteger.ONE,
				new byte[0]));
		assertNull(ahead.receipt(EthNetFake.filled(32, 1)));
		assertNull(ahead.receipt(EthNetFake.filled(32, 2)));
		assertEquals(0, ahead.code(DEST).length);
		assertEquals(ETH, ahead.balance(OWN, fake.head));
		assertEquals(EthTokenGuard.Verdict.OK, EthTokenGuard.check(ahead,
				EthTokens.USDT, OWN, DEST));
		assertArrayEquals(FakeChainSource.word(77), ahead.call(
				EthTokens.USDT.contract, Erc20Calls.balanceOf(OWN),
				fake.head));
	}

	@Test
	public void atMostFourQuestionsAreAskedAtOnceAndNoneTwice()
			throws Exception {
		gated.pauseMs = 30;
		EthAhead ahead = wantEverything(EthTogether.threads());
		ahead.ask();
		gated.pauseMs = 0;
		int asked = gated.log.size();
		assertTrue(gated.most.get() <= EthTogether.MAX_QUESTIONS);
		assertTrue(gated.most.get() >= 2);
		assertEquals(1, gated.count("head"));
		assertEquals(everything(), asked);
		replayEverything(ahead);
		assertEquals(asked, gated.log.size());
		for (BigInteger block : fake.callBlocks) {
			assertEquals(fake.head, block);
		}
		assertEquals(everything() - 9, fake.callBlocks.size());
	}

	@Test
	public void aRunnerThatWorksOneByOneStillAsksEverythingAhead()
			throws Exception {
		EthAhead ahead = wantEverything(ONE_BY_ONE);
		ahead.ask();
		int asked = gated.log.size();
		assertEquals(1, gated.most.get());
		assertEquals(everything(), asked);
		replayEverything(ahead);
		assertEquals(asked, gated.log.size());
	}

	@Test
	public void anAnswerIsUsedOnceAndWhatWasNotAskedAheadIsAskedThen()
			throws Exception {
		EthAhead ahead = new EthAhead(gated, ONE_BY_ONE);
		ahead.wantFees().wantHead();
		ahead.ask();
		assertEquals(2, gated.log.size());
		assertEquals(fake.fees, ahead.fees());
		assertEquals(2, gated.log.size());
		assertEquals(fake.fees, ahead.fees());
		assertEquals(2, gated.count("fees"));
		assertEquals(fake.nonces, ahead.nonces(OWN, 3));
		assertEquals(Collections.singletonList(3), fake.unconsumed);
		assertEquals(fake.head, ahead.head());
		assertEquals(fake.head, ahead.head());
		assertEquals(1, gated.count("head"));
	}

	@Test
	public void aFailureIsGivenBackWhereTheAnswerWouldHaveBeen()
			throws Exception {
		gated.fail.put("nonces", EthSourceException.Reason.DISAGREE);
		gated.fail.put("head", EthSourceException.Reason.UNREACHABLE);
		EthAhead ahead = wantEverything(EthTogether.threads());
		ahead.ask();
		assertEquals(0, gated.count("code"));
		assertEquals(0, gated.count("balance"));
		assertEquals(0, gated.count("call"));
		try {
			ahead.nonces(OWN, 0);
			fail();
		} catch (EthSourceException e) {
			assertEquals(EthSourceException.Reason.DISAGREE, e.reason());
		}
		for (int i = 0; i < 2; i++) {
			try {
				ahead.head();
				fail();
			} catch (EthSourceException e) {
				assertEquals(EthSourceException.Reason.UNREACHABLE,
						e.reason());
			}
		}
		assertEquals(1, gated.count("head"));
		assertEquals(fake.fees, ahead.fees());
		assertEquals(0, ahead.code(DEST).length);
		assertEquals(1, gated.count("code"));
	}

	@Test
	public void questionsAskedTogetherAllRunAndAFailureComesBack() {
		EthAhead ahead = new EthAhead(gated, EthTogether.threads());
		List<Integer> ran = Collections.synchronizedList(new ArrayList<>());
		List<Runnable> questions = new ArrayList<>();
		for (int i = 0; i < 9; i++) {
			int n = i;
			questions.add(() -> {
				ran.add(n);
				if (n == 4) throw new IllegalStateException("four");
			});
		}
		try {
			ahead.together(questions);
			fail();
		} catch (IllegalStateException e) {
			assertEquals("four", e.getMessage());
		}
		assertEquals(9, ran.size());
	}

	private static Thread waiter(Runnable enter, EthTurn turn,
			List<String> order, String name) throws InterruptedException {
		Thread t = new Thread(() -> {
			enter.run();
			order.add(name);
			turn.exit();
		});
		t.setDaemon(true);
		t.start();
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (t.getState() != Thread.State.WAITING) {
			if (System.nanoTime() > end) throw new AssertionError("no wait");
			Thread.sleep(1);
		}
		return t;
	}

	@Test
	public void aUserGoesBeforeACallerAndACallerBeforeBackgroundWork()
			throws Exception {
		EthTurn turn = new EthTurn();
		List<String> order = Collections.synchronizedList(new ArrayList<>());
		turn.enterBackground();
		turn.enterUser();
		assertFalse(turn.anyoneWaits());
		Thread background = waiter(turn::enterBackground, turn, order,
				"background");
		assertFalse(turn.anyoneWaits());
		Thread caller = waiter(turn::enterCaller, turn, order, "caller");
		assertTrue(turn.anyoneWaits());
		assertFalse(turn.userWaits());
		Thread user = waiter(turn::enterUser, turn, order, "user");
		assertTrue(turn.userWaits());
		turn.exit();
		assertTrue(order.isEmpty());
		turn.exit();
		for (Thread t : Arrays.asList(background, caller, user)) {
			t.join(TimeUnit.SECONDS.toMillis(10));
			assertFalse(t.isAlive());
		}
		assertEquals(Arrays.asList("user", "caller", "background"), order);
		assertFalse(turn.userWaits());
		assertFalse(turn.anyoneWaits());
		try {
			turn.exit();
			fail();
		} catch (IllegalStateException expected) {
			assertEquals("turn", expected.getMessage());
		}
	}

	@Test
	public void backgroundWorkIsRefusedOnlyWhileSomeoneItYieldsToWaits()
			throws Exception {
		EthTurn turn = new EthTurn();
		List<String> order = Collections.synchronizedList(new ArrayList<>());
		turn.enterBackground();
		EthGiveWay toUsers = new EthGiveWay(gated, turn, false, false);
		EthGiveWay toAnyone = new EthGiveWay(gated, turn, false, true);
		EthGiveWay firm = new EthGiveWay(gated, turn, true, true);
		assertEquals(fake.head, toUsers.head());
		assertEquals(fake.head, toAnyone.head());
		Thread caller = waiter(turn::enterCaller, turn, order, "caller");
		assertEquals(fake.head, toUsers.head());
		assertFalse(toUsers.gaveWay());
		try {
			toAnyone.head();
			fail();
		} catch (EthSourceException e) {
			assertEquals(EthSourceException.Reason.UNREACHABLE, e.reason());
		}
		assertTrue(toAnyone.gaveWay());
		Thread user = waiter(turn::enterUser, turn, order, "user");
		int asked = gated.log.size();
		try {
			toUsers.fees();
			fail();
		} catch (EthSourceException e) {
			assertEquals(EthSourceException.Reason.UNREACHABLE, e.reason());
		}
		assertTrue(toUsers.gaveWay());
		List<EthChainSource.Answer> answers = toUsers.readAll(Arrays.asList(
				EthChainSource.Query.balance(OWN, fake.head),
				EthChainSource.Query.code(DEST, fake.head)));
		assertEquals(2, answers.size());
		for (EthChainSource.Answer a : answers) {
			try {
				a.bytes();
				fail();
			} catch (EthSourceException e) {
				assertEquals(EthSourceException.Reason.UNREACHABLE,
						e.reason());
			}
		}
		assertEquals(asked, gated.log.size());
		assertEquals(fake.head, firm.head());
		assertEquals(fake.fees, firm.fees());
		assertFalse(firm.gaveWay());
		byte[] raw = EthNetFake.filled(40, 9);
		assertEquals(EthChainSource.Broadcast.Outcome.ACCEPTED,
				toUsers.broadcast(raw).outcome);
		assertEquals(1, fake.broadcasts.size());
		turn.exit();
		for (Thread t : Arrays.asList(caller, user)) {
			t.join(TimeUnit.SECONDS.toMillis(10));
			assertFalse(t.isAlive());
		}
		try {
			toUsers.head();
			fail();
		} catch (EthSourceException e) {
			assertEquals(EthSourceException.Reason.UNREACHABLE, e.reason());
		}
	}

	private static EthNetFake.Node node() {
		EthNetFake.Node n = new EthNetFake.Node();
		n.balance = ETH;
		n.estimate = BigInteger.valueOf(21_000);
		return n;
	}

	private static int heads(EthNetFake net, String url) {
		int n = 0;
		for (EthNetFake.Call c : net.callsTo(url)) {
			if (c.method.equals("eth_blockNumber")) n++;
		}
		return n;
	}

	private static int[] reviewCost(EthTogether.Runner runner)
			throws Exception {
		EthEndpointConfig cfg = EthEndpointConfig.defaults();
		EthEndpointConfig.Health health = new EthEndpointConfig.Health();
		EthNetFake net = new EthNetFake()
				.on(cfg.readAEndpoint().url, node())
				.on(cfg.readBEndpoint().url, node());
		EthFakeStore store = new EthFakeStore();
		String walletId = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS,
				"pw");
		EthNetworkSource source = new EthNetworkSource(WALLET, () -> cfg,
				() -> health, net,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory(), runner);
		EthWallet wallet = new EthWallet(walletId, OWN, source,
				new EthJournalStore(store), null, null, () -> 1_000L,
				() -> true, runner);
		EthWallet.SendRequest request = new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH, DEST.toChecksumString(),
				ETH.divide(BigInteger.TEN), false, false, null, false);
		wallet.prepare(request, null, "USD");
		int before = net.callsTo(cfg.readAEndpoint().url).size();
		int headsBefore = heads(net, cfg.readAEndpoint().url);
		EthSendPlan plan = wallet.prepare(request, null, "USD");
		assertEquals(EthSendPlan.Purpose.ETH_TRANSFER, plan.purpose());
		return new int[] {
				net.callsTo(cfg.readAEndpoint().url).size() - before,
				heads(net, cfg.readAEndpoint().url) - headsBefore};
	}

	@Test
	public void aReviewAskedTogetherNeedsFewerRequestsThanOneByOne()
			throws Exception {
		int[] old = reviewCost(EthTogether.INLINE);
		int[] together = reviewCost(EthTogether.threads());
		assertTrue(Arrays.toString(old) + " " + Arrays.toString(together),
				together[0] < old[0]);
		assertTrue(together[1] < old[1]);
	}
}
