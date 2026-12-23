package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.Keccak;

import org.bouncycastle.util.encoders.Hex;
import org.junit.Before;
import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorSwapServiceTest {

	private static final String TARGET = "target";
	private static final char[] CREDENTIAL = {'2', '4', '6', '8'};
	private static final BigInteger TENTH = new BigInteger("100000000000000000");
	private static final byte[] ROUTER_CODE = {0x60, (byte) 0x80, 0x60, 0x40};
	private static final String BARE = "{\"stages\":{"
			+ "\"inbound_observed\":{\"completed\":true},"
			+ "\"inbound_finalised\":{\"completed\":true},"
			+ "\"swap_finalised\":{\"completed\":true},"
			+ "\"outbound_signed\":{\"completed\":true}},"
			+ "\"out_txs\":[{\"id\":\"ABCD\",\"memo\":\"OUT:1234\"}]}";
	private static final String OBSERVED = "{\"stages\":{"
			+ "\"inbound_observed\":{\"completed\":true}}}";
	private static final String SWAPPING = "{\"stages\":{"
			+ "\"inbound_observed\":{\"completed\":true},"
			+ "\"inbound_finalised\":{\"completed\":true}}}";

	private final EthSwapRig rig = new EthSwapRig();
	private final ThorFake net = new ThorFake();
	private final AtomicLong wall = new AtomicLong(ThorFake.NOW * 1000L);
	private final AtomicLong mono = new AtomicLong(50_000L);
	private final List<Long> sleeps = new ArrayList<>();
	private boolean sectionOpen = true;
	private int authorizations;
	private boolean crashOnSend;
	private ThorSwapService service;

	private interface Call {
		void run() throws Exception;
	}

	private static void reason(SwapException.Reason r, Call c) throws Exception {
		try {
			c.run();
			fail("expected " + r);
		} catch (SwapException e) {
			assertEquals(r, e.reason());
		}
	}

	private EthEndpoint sendNode = EthEndpoint.tryParse(
			EthEndpointConfig.DEFAULT_SEND, EthEndpoint.Role.SEND,
			EthEndpoint.Source.DEFAULT, 0);

	private ThorSwapService.Wallets wallets() {
		return new ThorSwapService.Wallets() {
			@Override
			public boolean sectionOpen() {
				return sectionOpen && rig.vault().isUnlocked();
			}

			@Override
			public EthAddress storedAddress(String walletId)
					throws EthWalletException {
				if (walletId.equals(rig.walletId())) return EthSwapRig.OWN;
				if (walletId.equals(TARGET)) return EthSwapRig.DEST;
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}

			@Override
			public EthAddress receiveAddress(String walletId)
					throws EthWalletException {
				return ThorTestWallets.receive(walletId, rig.walletId());
			}

			@Override
			public EthAddress checkedAddress(String walletId,
					@Nullable char[] password) throws EthWalletException {
				return ThorTestWallets.checked(storedAddress(walletId), password);
			}

			@Nullable
			@Override
			public EthEndpoint sendEndpoint(String walletId) {
				return sendNode;
			}

			@Override
			public byte[] code(String walletId, EthAddress address)
					throws EthWalletException {
				return rig.code(address);
			}

			@Override
			public EthSendPlan prepareRouterDeposit(String walletId,
					EthWallet.RouterDeposit deposit) throws EthWalletException {
				return rig.prepareRouterDeposit(deposit);
			}

			@Override
			public EthSendGate.Authorization authorize(EthSendPlan plan,
					char[] credential, @Nullable char[] walletPassword)
					throws EthWalletException {
				if (!Arrays.equals(credential, CREDENTIAL)) {
					throw new EthWalletException(
							EthWalletException.Reason.WRONG_PASSWORD);
				}
				authorizations++;
				return rig.authorize(plan);
			}

			@Override
			public EthWallet.SendResult send(EthSendGate.Authorization auth,
					EthSendPlan plan) throws EthWalletException {
				if (crashOnSend) throw new IllegalStateException("crash");
				return rig.send(auth, plan);
			}

			@Override
			public void dropAuthorization() {
				rig.dropAuthorization();
			}
		};
	}

	private ThorSwapService service(@Nullable byte[] hash, boolean pinned) {
		return new ThorSwapService(wallets(), rig.store(), rig.vault(), net,
				wall::get, mono::get, sleeps::add, hash, pinned);
	}

	@Before
	public void setUp() throws Exception {
		rig.setCode(EthSwapRig.ROUTER, ROUTER_CODE);
		service = service(Keccak.hash(ROUTER_CODE), false);
		new ThorEndpoints(true, ThorFake.A, ThorFake.B).save(rig.store());
	}

	private ThorSwapService.Request ethToUsdt() throws Exception {
		return new ThorSwapService.Request(rig.walletId(), ThorAsset.ETH, TENTH,
				TARGET, ThorAsset.USDT, 100).withChecked(
				service.checkWallet(TARGET, ThorTestWallets.password()));
	}

	private void moveOn() {
		net.a.height++;
		net.b.height++;
		mono.addAndGet(1_000L);
		wall.addAndGet(1_000L);
	}

	@Test
	public void quoteBuildsAReviewBoundToTheSwap() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		assertSame(r, service.pendingReview());
		SwapPlan s = r.swap;
		assertEquals(EthSendPlan.Purpose.ROUTER_DEPOSIT, r.plan.purpose());
		assertArrayEquals(s.fingerprint(), r.plan.swapFingerprint());
		assertEquals(TENTH, s.amountNative);
		assertEquals(BigInteger.valueOf(10_000_000L), s.amount1e8);
		assertEquals(EthSwapRig.DEST.toLowerHex(), s.destination);
		assertTrue(s.memo.endsWith(":" + ThorAffiliate.NAME + ":50"));
		assertEquals(BigInteger.valueOf(293_539_900L), s.minimumOut());
		assertEquals(BigInteger.valueOf(50_000_000L), s.outboundFee);
		assertEquals(ThorFake.NOW + ThorCrossCheck.LOCAL_EXPIRY_SECONDS,
				s.expiry);
		assertEquals(BigInteger.valueOf(298_000_000L), s.expectedOut());
		assertEquals(BigInteger.valueOf(1_500_000L), r.affiliateFee());
		assertEquals(BigInteger.valueOf(500_000L), r.outboundFee());
		assertEquals(ThorFake.VAULT, s.vault);
		assertEquals(1, r.plan.steps().size());
		assertEquals(TENTH, r.plan.steps().get(0).tx.value());
		assertEquals(EthSwapRig.ROUTER, r.plan.steps().get(0).tx.to());
	}

	@Test
	public void eachSourceUsesItsOwnCircuitTag() throws Exception {
		service.quote(ethToUsdt());
		Set<String> tagsA = new HashSet<>();
		Set<String> tagsB = new HashSet<>();
		for (int i = 0; i < net.urls.size(); i++) {
			if (net.urls.get(i).startsWith(ThorFake.A)) tagsA.add(net.tags.get(i));
			else tagsB.add(net.tags.get(i));
		}
		assertEquals(1, tagsA.size());
		assertEquals(1, tagsB.size());
		assertFalse(tagsA.equals(tagsB));
	}

	@Test
	public void swapsStayOffWithoutTwoSources() throws Exception {
		new ThorEndpoints(false, ThorFake.A, ThorFake.B).save(rig.store());
		reason(SwapException.Reason.SWAPS_OFF, () -> service.quote(ethToUsdt()));
		new ThorEndpoints(true, ThorFake.A, ThorFake.A).save(rig.store());
		reason(SwapException.Reason.NEED_TWO_SOURCES,
				() -> service.quote(ethToUsdt()));
		new ThorEndpoints(true, ThorFake.A, "https://b.alpha-example.org")
				.save(rig.store());
		reason(SwapException.Reason.NEED_TWO_SOURCES,
				() -> service.quote(ethToUsdt()));
		assertTrue(net.urls.isEmpty());
		assertFalse(ThorEndpoints.defaults().usable());
		assertFalse(ThorEndpoints.load(rig.store()).usable());
	}

	@Test
	public void bothDefaultSourcesAreSetAndRunByDifferentOperators()
			throws Exception {
		ThorEndpoints d = ThorEndpoints.defaults();
		assertEquals(ThorEndpoints.DEFAULT_A, d.a);
		assertEquals("https://thorchain.ibs.team/api", d.b);
		assertEquals(ThorEndpoints.DEFAULT_B, d.b);
		assertFalse(d.enabled);
		assertTrue(d.independent());
		assertTrue(d.withEnabled(true).usable());
		EthEndpoint a = d.endpointA();
		EthEndpoint b = d.endpointB();
		assertEquals("liquify.com", a.operator());
		assertEquals("ibs.team", b.operator());
		assertEquals(EthEndpoint.Source.DEFAULT, b.source);
		EthEndpoint send = EthEndpoint.tryParse(EthEndpointConfig.DEFAULT_SEND,
				EthEndpoint.Role.SEND, EthEndpoint.Source.DEFAULT, 0);
		assertFalse(send.sameOperator(a));
		assertFalse(send.sameOperator(b));
		new ThorEndpoints(true, ThorFake.A, "").save(rig.store());
		assertEquals(ThorEndpoints.DEFAULT_B, ThorEndpoints.load(rig.store()).b);
		rig.store().writeSettings("{\"eth\":{\"_thor\":{\"on\":true,\"a\":\""
				+ ThorEndpoints.DEFAULT_A + "\"}}}");
		ThorEndpoints old = ThorEndpoints.load(rig.store());
		assertEquals(ThorEndpoints.DEFAULT_B, old.b);
		assertTrue(old.usable());
	}

	@Test
	public void aSendNodeRunByASwapSourceOperatorIsRefused() throws Exception {
		sendNode = EthEndpoint.tryParse(ThorFake.B + "/rpc",
				EthEndpoint.Role.SEND, EthEndpoint.Source.USER, 0);
		try {
			service.quote(ethToUsdt());
			fail("expected a distinct send node");
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.SEND_OPERATOR_NOT_DISTINCT,
					e.reason());
		}
		assertTrue(net.urls.isEmpty());
		sendNode = null;
		try {
			service.quote(ethToUsdt());
			fail("expected a send node");
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.SEND_OPERATOR_NOT_DISTINCT,
					e.reason());
		}
	}

	@Test
	public void onlyEthereumPairsAreOffered() throws Exception {
		reason(SwapException.Reason.UNSUPPORTED_PAIR, () -> service.quote(
				new ThorSwapService.Request(rig.walletId(), ThorAsset.BTC,
						BigInteger.TEN, TARGET, ThorAsset.ETH, 100)));
		reason(SwapException.Reason.DESTINATION_INVALID, () -> service.quote(
				new ThorSwapService.Request(rig.walletId(), ThorAsset.ETH, TENTH,
						TARGET, ThorAsset.BTC, 100)));
		reason(SwapException.Reason.UNSUPPORTED_PAIR, () -> service.quote(
				new ThorSwapService.Request(rig.walletId(), ThorAsset.DAI, TENTH,
						TARGET, ThorAsset.DAI, 100)));
		reason(SwapException.Reason.INVALID_TOLERANCE, () -> service.quote(
				new ThorSwapService.Request(rig.walletId(), ThorAsset.ETH, TENTH,
						TARGET, ThorAsset.USDT, 1000)));
		reason(SwapException.Reason.INVALID_AMOUNT, () -> service.quote(
				new ThorSwapService.Request(rig.walletId(), ThorAsset.ETH,
						BigInteger.valueOf(9_999_999_999L), TARGET, ThorAsset.USDT,
						100)));
	}

	@Test
	public void unpinnedRouterIsRefused() throws Exception {
		assertEquals(
				"7f7ad48242b36385bc30ce3e3be2347d6954dd2e0fe872e05be8383db74768cc",
				ThorRouter.ROUTER_V4_1_CODE_HASH);
		reason(SwapException.Reason.ROUTER_UNVERIFIED,
				() -> service(null, true).quote(ethToUsdt()));
		reason(SwapException.Reason.ROUTER_UNVERIFIED,
				() -> service(new byte[32], false).quote(ethToUsdt()));
		rig.setCode(EthSwapRig.ROUTER, new byte[0]);
		reason(SwapException.Reason.ROUTER_UNVERIFIED,
				() -> service.quote(ethToUsdt()));
	}

	@Test
	public void vaultWithCodeIsRefused() throws Exception {
		rig.setCode(EthAddress.parse(ThorFake.VAULT), new byte[] {0x60});
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.quote(ethToUsdt()));
	}

	@Test
	public void confirmSendsAndJournalsTheSwap() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		char[] cred = CREDENTIAL.clone();
		ThorSwapService.Sent sent = service.confirm(r, cred, null);
		assertEquals(1, rig.broadcasts());
		assertEquals(1, authorizations);
		assertArrayEquals(new char[CREDENTIAL.length], cred);
		assertEquals(SwapJournal.Stage.SENT, sent.record.stage);
		assertEquals(1, sent.record.depositHashes.size());
		assertEquals(Long.valueOf(ThorSwapService.MOVING_MS - 1_000L),
				sleeps.get(0));
		assertNull(service.pendingReview());
		List<SwapJournal.Record> records = service.records(rig.walletId());
		assertEquals(1, records.size());
		assertEquals(r.swap.memo, records.get(0).memo);
		assertEquals(ThorFake.VAULT, records.get(0).vault);
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(r, CREDENTIAL.clone(), null));
		assertEquals(1, rig.broadcasts());
	}

	@Test
	public void statusNeedsBothSourcesToAgree() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		SwapJournal.Record sent = service.confirm(r, CREDENTIAL.clone(),
				null).record;
		net.a.status = ThorFake.completed(sent);
		net.b.status = SWAPPING;
		assertEquals(SwapJournal.Stage.CHECKING,
				service.refreshStatus(rig.walletId()).get(0).stage);
		net.b.status = ThorFake.completed(sent);
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals(ThorFake.PAID_ID, done.outHash);
		assertEquals(sent.expectedOut, done.paidOut);
		assertFalse(done.stage.open);
	}

	private void bothSay(String answer) {
		net.a.status = answer;
		net.b.status = answer;
	}

	private static void told(SwapJournal.Record r, String answer,
			SwapJournal.Stage stage, @Nullable String id,
			@Nullable BigInteger paid) throws Exception {
		ThorStatus s = ThorStatus.parse(answer);
		SwapJournal.Stage next = ThorSwapService.stageFor(r, s, s);
		assertEquals(answer, stage, next);
		assertEquals(answer, id, ThorSwapService.payoutId(r, next, s));
		assertEquals(answer, paid, ThorSwapService.paidOut(r, s, s));
	}

	@Test
	public void theUsersPayoutIsFoundAmongFeePayouts() throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		String dest = EthSwapRig.DEST.toLowerHex();
		BigInteger thor = ThorFake.units(sent);
		String one = new ThorFake.Answer()
				.pay(ThorFake.PAID_ID, sent.to, dest, thor).json();
		String withFee = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 2_872_204L)
				.pay(ThorFake.PAID_ID, sent.to, dest, thor).json();
		String withTwoFees = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 1_914_802L)
				.fee(ThorFake.FEE_ALSO_TO, 957_402L)
				.pay(ThorFake.PAID_ID, sent.to, dest, thor).json();
		String feeLast = new ThorFake.Answer()
				.pay(ThorFake.PAID_ID, sent.to, dest, thor)
				.fee(ThorFake.FEE_TO, 2_872_204L).json();
		for (String answer : new String[] {one, withFee, withTwoFees,
				feeLast}) {
			told(sent, answer, SwapJournal.Stage.COMPLETED, ThorFake.PAID_ID,
					sent.expectedOut);
		}
		bothSay(feeLast);
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals(ThorFake.PAID_ID, done.outHash);
		assertEquals(sent.expectedOut, done.paidOut);
	}

	@Test
	public void twoFeePayoutsBeforeTheUsersPayoutAreSkipped()
			throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		bothSay(new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 1_914_802L)
				.fee(ThorFake.FEE_ALSO_TO, 957_402L)
				.pay(ThorFake.PAID_ID, sent.to, EthSwapRig.DEST.toLowerHex(),
						ThorFake.units(sent)).json());
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals(ThorFake.PAID_ID, done.outHash);
		assertEquals(sent.expectedOut, done.paidOut);
	}

	@Test
	public void aFeePayoutAloneDoesNotCompleteASwap() throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		String dest = EthSwapRig.DEST.toLowerHex();
		String other = EthSwapRig.OWN.toLowerHex();
		BigInteger thor = ThorFake.units(sent);
		String feeOnly = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 2_872_204L).json();
		String elsewhere = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 2_872_204L)
				.pay(ThorFake.PAID_ID, sent.to, other, thor).json();
		String otherAsset = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 2_872_204L)
				.pay(ThorFake.PAID_ID, SwapAsset.of(ThorAsset.DAI), dest, thor)
				.json();
		for (String answer : new String[] {BARE, feeOnly, elsewhere,
				otherAsset}) {
			told(sent, answer, SwapJournal.Stage.OUTBOUND, null, null);
			bothSay(answer);
			SwapJournal.Record open =
					service.refreshStatus(rig.walletId()).get(0);
			assertEquals(answer, SwapJournal.Stage.OUTBOUND, open.stage);
			assertEquals(answer, "", open.outHash);
			assertNull(answer, open.paidOut);
			assertTrue(answer, open.stage.open);
		}
		bothSay(ThorFake.completed(sent));
		assertEquals(SwapJournal.Stage.COMPLETED,
				service.refreshStatus(rig.walletId()).get(0).stage);
	}

	@Test
	public void twoPayoutsThatBothMatchStoreNeitherIdNorAmount()
			throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		String dest = EthSwapRig.DEST.toLowerHex();
		BigInteger half = ThorFake.units(sent).divide(BigInteger.valueOf(2));
		String twice = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 2_872_204L)
				.pay(ThorFake.PAID_ID, sent.to, dest, half)
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, half).json();
		told(sent, twice, SwapJournal.Stage.COMPLETED, "", null);
		bothSay(twice);
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals("", done.outHash);
		assertNull(done.paidOut);
	}

	@Test
	public void sourcesThatNameDifferentPayoutsLeaveTheSwapChecking()
			throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		String dest = EthSwapRig.DEST.toLowerHex();
		String other = EthSwapRig.OWN.toLowerHex();
		BigInteger thor = ThorFake.units(sent);
		String good = ThorFake.completed(sent);
		String[] others = {
				new ThorFake.Answer().fee(ThorFake.FEE_TO, 2_872_204L).json(),
				new ThorFake.Answer().fee(ThorFake.FEE_TO, 2_872_204L)
						.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, thor)
						.json(),
				new ThorFake.Answer().fee(ThorFake.FEE_TO, 2_872_204L)
						.pay(ThorFake.PAID_ID, sent.to, other, thor).json(),
				new ThorFake.Answer()
						.pay(ThorFake.PAID_ID, sent.to, dest, thor)
						.fee(ThorFake.FEE_TO, 2_872_204L).json(),
				new ThorFake.Answer().fee(ThorFake.FEE_TO, 2_872_204L)
						.pay(ThorFake.PAID_ID, sent.to, dest, thor).unsigned()
						.json()};
		String turned = new ThorFake.Answer()
				.pay(ThorFake.PAID_ID, sent.to, other, thor)
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, thor).json();
		String turnedBack = new ThorFake.Answer()
				.pay(ThorFake.PAID_ID, sent.to, dest, thor)
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, other, thor).json();
		assertTrue(ThorStatus.parse(turned).sameAs(
				ThorStatus.parse(turnedBack)));
		assertEquals(SwapJournal.Stage.CHECKING, ThorSwapService.stageFor(sent,
				ThorStatus.parse(turned), ThorStatus.parse(turnedBack)));
		assertNull(ThorSwapService.paidOut(sent, ThorStatus.parse(turned),
				ThorStatus.parse(turnedBack)));
		assertEquals(sent.expectedOut, ThorSwapService.paidOut(sent,
				ThorStatus.parse(turned), ThorStatus.parse(turned)));
		assertNull(ThorSwapService.paidOut(sent, ThorStatus.parse(good),
				ThorStatus.parse(others[1])));
		assertNull(ThorSwapService.paidOut(sent, ThorStatus.parse(good),
				ThorStatus.parse(others[2])));
		assertEquals(sent.expectedOut, ThorSwapService.paidOut(sent,
				ThorStatus.parse(good), ThorStatus.parse(good)));
		for (String answer : others) {
			net.a.status = good;
			net.b.status = answer;
			SwapJournal.Record open =
					service.refreshStatus(rig.walletId()).get(0);
			assertEquals(answer, SwapJournal.Stage.CHECKING, open.stage);
			assertEquals(answer, "", open.outHash);
			assertNull(answer, open.paidOut);
			net.a.status = answer;
			net.b.status = good;
			assertEquals(answer, SwapJournal.Stage.CHECKING,
					service.refreshStatus(rig.walletId()).get(0).stage);
		}
	}

	private static SwapJournal.Record toRune(String destination) {
		return new SwapJournal.Record("rune", 1L, "wallet", "",
				ThorAsset.ETH, SwapAsset.rune(), TENTH,
				BigInteger.valueOf(500_000_000L),
				BigInteger.valueOf(480_000_000L), destination, "=:r",
				ThorFake.VAULT, ThorFake.NOW + 900,
				Collections.singletonList("ab"), SwapJournal.Stage.SENT, "");
	}

	@Test
	public void runePaidToTheUserIsToldFromTheFeeByItsAddress()
			throws Exception {
		String dest = SwapAddressKit.sample(SwapChain.THOR);
		SwapJournal.Record r = toRune(dest);
		BigInteger paid = BigInteger.valueOf(497_127_796L);
		String feeFirst = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 2_872_204L)
				.pay(ThorFake.NO_ID, SwapAsset.rune(), dest, paid).json();
		String feeLast = new ThorFake.Answer()
				.pay(ThorFake.NO_ID, SwapAsset.rune(), dest, paid)
				.fee(ThorFake.FEE_TO, 2_872_204L).json();
		told(r, feeFirst, SwapJournal.Stage.COMPLETED, "", paid);
		told(r, feeLast, SwapJournal.Stage.COMPLETED, "", paid);
		String withId = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 2_872_204L)
				.pay(ThorFake.PAID_ID, SwapAsset.rune(), dest, paid).json();
		told(r, withId, SwapJournal.Stage.COMPLETED, ThorFake.PAID_ID, paid);
		String feeToTheUser = new ThorFake.Answer()
				.fee(dest, 2_872_204L)
				.pay(ThorFake.NO_ID, SwapAsset.rune(), dest, paid).json();
		told(r, feeToTheUser, SwapJournal.Stage.COMPLETED, "", null);
		told(toRune(ThorFake.FEE_ALSO_TO), feeFirst,
				SwapJournal.Stage.OUTBOUND, null, null);
	}

	@Test
	public void aRefundStaysARefundAndKeepsTheRefundId() throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		String dest = EthSwapRig.DEST.toLowerHex();
		String own = EthSwapRig.OWN.toLowerHex();
		BigInteger thor = ThorFake.units(sent);
		String plain = new ThorFake.Answer().refund(ThorFake.PAID_ID,
				SwapAsset.of(ThorAsset.ETH), own, BigInteger.TEN).json();
		String toTheRecipient = new ThorFake.Answer().refund(ThorFake.PAID_ID,
				sent.to, dest, thor).json();
		String mixed = new ThorFake.Answer()
				.refund(ThorFake.PAID_ID, SwapAsset.of(ThorAsset.ETH), own,
						BigInteger.TEN)
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, thor).json();
		String noId = new ThorFake.Answer().refund(ThorFake.NO_ID,
				SwapAsset.of(ThorAsset.ETH), own, BigInteger.TEN).json();
		String planned = new ThorFake.Answer().plannedAsRefund()
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, thor).json();
		told(sent, plain, SwapJournal.Stage.REFUNDED, ThorFake.PAID_ID, null);
		told(sent, toTheRecipient, SwapJournal.Stage.REFUNDED,
				ThorFake.PAID_ID, null);
		told(sent, mixed, SwapJournal.Stage.REFUNDED, ThorFake.PAID_ID,
				sent.expectedOut);
		told(sent, noId, SwapJournal.Stage.REFUNDED, "", null);
		told(sent, planned, SwapJournal.Stage.REFUNDED, "",
				sent.expectedOut);
		net.a.status = mixed;
		net.b.status = new ThorFake.Answer()
				.refund(ThorFake.PAID_ID, SwapAsset.of(ThorAsset.ETH), own,
						BigInteger.TEN)
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest,
						thor.subtract(BigInteger.ONE)).json();
		SwapJournal.Record back = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.REFUNDED, back.stage);
		assertEquals(ThorFake.PAID_ID, back.outHash);
		assertNull(back.paidOut);
		assertFalse(back.stage.open);
		bothSay(mixed);
		SwapJournal.Record later = service.refreshStatus(rig.walletId())
				.get(0);
		assertEquals(SwapJournal.Stage.REFUNDED, later.stage);
		assertNull(later.paidOut);
	}

	@Test
	public void aPartPaidOutBeforeARefundIsStoredWithTheRefund()
			throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		String dest = EthSwapRig.DEST.toLowerHex();
		String own = EthSwapRig.OWN.toLowerHex();
		SwapAsset eth = SwapAsset.of(ThorAsset.ETH);
		BigInteger thor = ThorFake.units(sent);
		BigInteger tenth = thor.divide(BigInteger.TEN);
		BigInteger part = sent.to.fromThorFloor(tenth);
		assertTrue(part.signum() > 0);
		assertTrue(part.shiftLeft(ThorSwapService.PAID_OUT_SPAN)
				.compareTo(sent.expectedOut) < 0);
		String partly = new ThorFake.Answer()
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, tenth)
				.refund(ThorFake.PAID_ID, eth, own, BigInteger.TEN).json();
		told(sent, partly, SwapJournal.Stage.REFUNDED, ThorFake.PAID_ID, part);
		String withFee = new ThorFake.Answer()
				.fee(ThorFake.FEE_TO, 2_872_204L)
				.refund(ThorFake.PAID_ID, eth, own, BigInteger.TEN)
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, tenth).json();
		told(sent, withFee, SwapJournal.Stage.REFUNDED, ThorFake.PAID_ID,
				part);
		String alone = new ThorFake.Answer()
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, tenth).json();
		told(sent, alone, SwapJournal.Stage.COMPLETED,
				ThorFake.PAID_AGAIN_ID, null);
		String twice = new ThorFake.Answer()
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest, tenth)
				.pay(ThorFake.NO_ID, sent.to, dest, tenth)
				.refund(ThorFake.PAID_ID, eth, own, BigInteger.TEN).json();
		told(sent, twice, SwapJournal.Stage.REFUNDED, ThorFake.PAID_ID, null);
		String elsewhere = new ThorFake.Answer()
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, own, tenth)
				.refund(ThorFake.PAID_ID, eth, own, BigInteger.TEN).json();
		told(sent, elsewhere, SwapJournal.Stage.REFUNDED, ThorFake.PAID_ID,
				null);
		String otherAsset = new ThorFake.Answer()
				.pay(ThorFake.PAID_AGAIN_ID, SwapAsset.of(ThorAsset.DAI), dest,
						tenth)
				.refund(ThorFake.PAID_ID, eth, own, BigInteger.TEN).json();
		told(sent, otherAsset, SwapJournal.Stage.REFUNDED, ThorFake.PAID_ID,
				null);
		String tooMuch = new ThorFake.Answer()
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest,
						thor.multiply(BigInteger.valueOf(2)).add(
								BigInteger.valueOf(100)))
				.refund(ThorFake.PAID_ID, eth, own, BigInteger.TEN).json();
		told(sent, tooMuch, SwapJournal.Stage.REFUNDED, ThorFake.PAID_ID,
				null);
		String backToTheRecipient = new ThorFake.Answer()
				.refund(ThorFake.PAID_ID, sent.to, dest, tenth).json();
		told(sent, backToTheRecipient, SwapJournal.Stage.REFUNDED,
				ThorFake.PAID_ID, null);

		ThorStatus good = ThorStatus.parse(partly);
		ThorStatus less = ThorStatus.parse(new ThorFake.Answer()
				.pay(ThorFake.PAID_AGAIN_ID, sent.to, dest,
						tenth.subtract(BigInteger.ONE))
				.refund(ThorFake.PAID_ID, eth, own, BigInteger.TEN).json());
		ThorStatus none = ThorStatus.parse(new ThorFake.Answer()
				.refund(ThorFake.PAID_ID, eth, own, BigInteger.TEN).json());
		assertEquals(part, ThorSwapService.paidOut(sent, good, good));
		assertNull(ThorSwapService.paidOut(sent, good, less));
		assertNull(ThorSwapService.paidOut(sent, less, good));
		assertNull(ThorSwapService.paidOut(sent, good, none));
		assertNull(ThorSwapService.paidOut(sent, none, good));

		bothSay(partly);
		SwapJournal.Record back = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.REFUNDED, back.stage);
		assertEquals(ThorFake.PAID_ID, back.outHash);
		assertEquals(part, back.paidOut);
		assertEquals(sent.expectedOut, back.expectedOut);
		assertFalse(back.stage.open);
		SwapJournal.Record stored = service.records(rig.walletId()).get(0);
		assertEquals(part, stored.paidOut);
		assertEquals(SwapJournal.Stage.REFUNDED, stored.stage);
		net.a.status = BARE;
		net.b.status = BARE;
		SwapJournal.Record kept = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(part, kept.paidOut);
		assertEquals(SwapJournal.Stage.REFUNDED, kept.stage);
		assertEquals(ThorFake.PAID_ID, kept.outHash);
	}

	private static String paidOut(String memo, String asset, String address,
			BigInteger amount) {
		return "{\"stages\":{"
				+ "\"inbound_observed\":{\"completed\":true},"
				+ "\"inbound_finalised\":{\"completed\":true},"
				+ "\"swap_finalised\":{\"completed\":true},"
				+ "\"outbound_signed\":{\"completed\":true}},"
				+ "\"out_txs\":[{\"id\":\"ABCD\",\"memo\":\"" + memo
				+ "\",\"to_address\":\"" + address + "\",\"coins\":"
				+ "[{\"asset\":\"" + asset + "\",\"amount\":\"" + amount
				+ "\"}]}]}";
	}

	private SwapJournal.Record sentToUsdt() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		service.confirm(r, CREDENTIAL.clone(), null);
		return service.records(rig.walletId()).get(0);
	}

	@Test
	public void aCompletedSwapKeepsWhatBothSourcesSayWasPaidOut()
			throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		assertNull(sent.paidOut);
		String usdt = ThorAsset.USDT.pool();
		String lower = EthSwapRig.DEST.toLowerHex();
		String upper = "0x" + lower.substring(2).toUpperCase(Locale.ROOT);
		BigInteger thor = ThorAsset.USDT.to1e8(sent.expectedOut)
				.subtract(BigInteger.valueOf(123_456L));
		net.a.status = paidOut("OUT:1234", usdt, lower, thor);
		net.b.status = paidOut("OUT:1234", usdt, upper, thor);
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals("ABCD", done.outHash);
		BigInteger expected = sent.expectedOut.subtract(
				BigInteger.valueOf(1_235L));
		assertEquals(expected, done.paidOut);
		assertEquals(sent.expectedOut, done.expectedOut);
		assertEquals(expected,
				service.records(rig.walletId()).get(0).paidOut);
		net.a.status = BARE;
		net.b.status = BARE;
		SwapJournal.Record kept = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(expected, kept.paidOut);
		assertEquals(SwapJournal.Stage.COMPLETED, kept.stage);
		assertEquals("ABCD", kept.outHash);
	}

	@Test
	public void sourcesThatDisagreeOnThePayoutGiveNoPaidOutAmount()
			throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		String usdt = ThorAsset.USDT.pool();
		String dest = EthSwapRig.DEST.toLowerHex();
		BigInteger thor = ThorAsset.USDT.to1e8(sent.expectedOut);
		net.a.status = paidOut("OUT:1234", usdt, dest, thor);
		net.b.status = paidOut("OUT:1234", usdt, dest,
				thor.subtract(BigInteger.ONE));
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals("ABCD", done.outHash);
		assertNull(done.paidOut);
		assertNull(service.records(rig.walletId()).get(0).paidOut);
	}

	@Test
	public void onlyAPayoutOfTheExpectedAssetToTheExpectedAddressCounts()
			throws Exception {
		SwapJournal.Record sent = sentToUsdt();
		String usdt = ThorAsset.USDT.pool();
		String dest = EthSwapRig.DEST.toLowerHex();
		String other = EthSwapRig.OWN.toLowerHex();
		BigInteger thor = ThorAsset.USDT.to1e8(sent.expectedOut);
		ThorStatus good = ThorStatus.parse(
				paidOut("OUT:1234", usdt, dest, thor));
		assertEquals(sent.expectedOut,
				ThorSwapService.paidOut(sent, good, good));
		String[] wrong = {
				BARE,
				paidOut("OUT:1234", ThorAsset.ETH.pool(), dest, thor),
				paidOut("OUT:1234", ThorAsset.DAI.pool(), dest, thor),
				paidOut("OUT:1234", "ETH.USDT", dest, thor),
				paidOut("OUT:1234", usdt, other, thor),
				paidOut("OUT:1234", usdt, dest.substring(0, 40), thor),
				paidOut("OUT:1234", usdt, dest,
						thor.multiply(BigInteger.valueOf(2)).add(
								BigInteger.valueOf(100))),
				paidOut("OUT:1234", usdt, dest,
						thor.divide(BigInteger.valueOf(2)).subtract(
								BigInteger.valueOf(100))),
				paidOut("REFUND:1234", usdt, dest, thor)};
		for (String body : wrong) {
			ThorStatus s = ThorStatus.parse(body);
			assertNull(body, ThorSwapService.paidOut(sent, s, s));
			if (s.stage == ThorStatus.Stage.COMPLETED) {
				assertNull(body, ThorSwapService.paidOut(sent, good, s));
				assertNull(body, ThorSwapService.paidOut(sent, s, good));
			}
		}
		net.a.status = paidOut("REFUND:1234", usdt, dest, thor);
		net.b.status = paidOut("REFUND:1234", usdt, dest, thor);
		SwapJournal.Record back = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.REFUNDED, back.stage);
		assertEquals("ABCD", back.outHash);
		assertNull(back.paidOut);
	}

	@Test
	public void wrongCredentialSendsNothing() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		char[] bad = {'1', '1', '1', '1'};
		try {
			service.confirm(r, bad, null);
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.WRONG_PASSWORD, e.reason());
		}
		assertArrayEquals(new char[4], bad);
		assertEquals(0, rig.broadcasts());
		assertTrue(service.records(rig.walletId()).isEmpty());
	}

	@Test
	public void lockWipesThePendingReview() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		assertNotNull(service.pendingReview());
		rig.lock();
		assertNull(service.pendingReview());
		char[] cred = CREDENTIAL.clone();
		char[] pw = {'p', 'w'};
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(r, cred, pw));
		assertArrayEquals(new char[CREDENTIAL.length], cred);
		assertArrayEquals(new char[2], pw);
		assertEquals(0, authorizations);
		assertEquals(0, rig.broadcasts());
	}

	@Test
	public void closedSectionRefusesConfirm() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		sectionOpen = false;
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(r, CREDENTIAL.clone(), null));
		assertEquals(0, rig.broadcasts());
	}

	@Test
	public void staleOrExpiringReviewIsRefused() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		mono.addAndGet(ThorSwapService.FRESH_MS + 1);
		reason(SwapException.Reason.PRICE_OUT_OF_DATE,
				() -> service.confirm(r, CREDENTIAL.clone(), null));
		ThorSwapService.Review again = service.quote(ethToUsdt());
		wall.set((again.swap.expiry - ThorCrossCheck.CLOSE_BEFORE_EXPIRY_SECONDS
				+ 1) * 1000L);
		reason(SwapException.Reason.EXPIRED,
				() -> service.confirm(again, CREDENTIAL.clone(), null));
		assertEquals(0, rig.broadcasts());
	}

	@Test
	public void frozenChainAtConfirmIsRefused() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		mono.addAndGet(1_000L);
		reason(SwapException.Reason.CHAIN_STALLED,
				() -> service.confirm(r, CREDENTIAL.clone(), null));
		ThorSwapService.Review again = service.quote(ethToUsdt());
		moveOn();
		net.b.halted = true;
		reason(SwapException.Reason.HALTED,
				() -> service.confirm(again, CREDENTIAL.clone(), null));
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
	}

	@Test
	public void changedSourcesNeedANewReview() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		new ThorEndpoints(true, ThorFake.A, "https://thornode.gamma-example.com")
				.save(rig.store());
		moveOn();
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(r, CREDENTIAL.clone(), null));
	}

	@Test
	public void tokenSwapApprovesExactlyTheAmount() throws Exception {
		BigInteger amount = new BigInteger("100000000000000000000");
		rig.tokenBalance(EthTokens.DAI, amount);
		rig.allowance(EthTokens.DAI, BigInteger.ONE.shiftLeft(255));
		ThorSwapService.Review r = service.quote(new ThorSwapService.Request(
				rig.walletId(), ThorAsset.DAI, amount, TARGET, ThorAsset.ETH,
				100).withChecked(service.checkWallet(TARGET,
				ThorTestWallets.password())));
		List<EthSendPlan.Step> steps = r.plan.steps();
		assertEquals(2, steps.size());
		assertEquals(EthJournal.Kind.APPROVE, steps.get(0).kind);
		assertEquals(amount, steps.get(0).amount);
		byte[] data = steps.get(0).tx.data();
		assertEquals(amount, new BigInteger(1, Arrays.copyOfRange(data, 36, 68)));
		assertEquals(amount, r.plan.approvalServes());
		assertEquals(EthJournal.Kind.ROUTER_DEPOSIT, steps.get(1).kind);
		ThorRouter.checkPlan(r.plan, r.swap);
	}

	private SwapJournal.Record seeded(String id, SwapJournal.Stage stage) {
		return new SwapJournal.Record(id, 1L, rig.walletId(), TARGET,
				ThorAsset.ETH, ThorAsset.USDT, TENTH, BigInteger.ONE,
				BigInteger.ONE, EthSwapRig.DEST.toLowerHex(), "=:x", ThorFake.VAULT,
				ThorFake.NOW + 900, Collections.singletonList("ab"), stage, "");
	}

	@Test
	public void fullJournalRefusesBeforeAnythingIsSigned() throws Exception {
		SwapJournal j = SwapJournal.empty();
		for (int i = 0; i < SwapJournal.MAX_RECORDS; i++) {
			j = j.put(seeded("s" + i, SwapJournal.Stage.SENT));
		}
		service.writeJournal(rig.walletId(), j);
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		char[] cred = CREDENTIAL.clone();
		reason(SwapException.Reason.JOURNAL_FULL,
				() -> service.confirm(r, cred, null));
		assertArrayEquals(new char[CREDENTIAL.length], cred);
		assertEquals(0, authorizations);
		assertEquals(0, rig.broadcasts());
		assertEquals(SwapJournal.MAX_RECORDS,
				service.records(rig.walletId()).size());
	}

	@Test
	public void preparedRecordCarriesTheHashAndIsTracked() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		crashOnSend = true;
		try {
			service.confirm(r, CREDENTIAL.clone(), null);
			fail();
		} catch (IllegalStateException expected) {
		}
		SwapJournal.Record prepared = service.records(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.PREPARED, prepared.stage);
		assertNotNull(prepared.depositHash());
		assertEquals(64, prepared.depositHash().length());
		net.a.status = OBSERVED;
		net.b.status = OBSERVED;
		assertEquals(SwapJournal.Stage.OBSERVED,
				service.refreshStatus(rig.walletId()).get(0).stage);
	}

	@Test
	public void aPreparedSwapNoWalletJournalHoldsIsClosedAfterItsExpiry()
			throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		crashOnSend = true;
		try {
			service.confirm(r, CREDENTIAL.clone(), null);
			fail();
		} catch (IllegalStateException expected) {
		}
		crashOnSend = false;
		SwapJournal.Record prepared = service.records(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.PREPARED, prepared.stage);
		assertEquals(0, rig.broadcasts());
		net.a.status = "{}";
		net.b.status = "{}";
		assertEquals("not before its expiry", SwapJournal.Stage.PREPARED,
				service.refreshStatus(rig.walletId()).get(0).stage);
		wall.set(prepared.expiry * 1000L);
		assertEquals(SwapJournal.Stage.PREPARED,
				service.refreshStatus(rig.walletId()).get(0).stage);
		wall.set((prepared.expiry + 1) * 1000L);
		net.b.status = null;
		assertEquals("not while a source does not answer",
				SwapJournal.Stage.PREPARED,
				service.refreshStatus(rig.walletId()).get(0).stage);
		net.b.status = "{}";
		SwapJournal.Record closed =
				service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.NOT_SENT, closed.stage);
		assertEquals(prepared.depositHashes, closed.depositHashes);
		assertEquals(0, rig.broadcasts());
	}

	@Test
	public void aPreparedSwapTheWalletJournalHoldsIsNeverClosedByItsExpiry()
			throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		ThorSwapService.Sent sent = service.confirm(r, CREDENTIAL.clone(), null);
		SwapJournal j = service.readJournal(rig.walletId());
		SwapJournal.Record cur = j.find(sent.record.id);
		service.writeJournal(rig.walletId(), j.put(cur.with(
				SwapJournal.Stage.PREPARED, cur.depositHashes, "")));
		net.a.status = "{}";
		net.b.status = "{}";
		wall.set((cur.expiry + 1000) * 1000L);
		assertEquals(SwapJournal.Stage.PREPARED,
				service.refreshStatus(rig.walletId()).get(0).stage);
	}

	@Test
	public void secondSwapWaitsForTheFirstToBeMined() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		service.confirm(r, CREDENTIAL.clone(), null);
		try {
			service.quote(ethToUsdt());
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.UNMINED_BEFORE_SWAP,
					e.reason());
		}
	}

	@Test
	public void statusFollowsASpedUpDeposit() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		ThorSwapService.Sent sent = service.confirm(r, CREDENTIAL.clone(), null);
		String first = sent.record.depositHash();
		assertNotNull(first);
		EthSendPlan speed = rig.prepareSpeedUp(Hex.decode(first));
		EthWallet.SendResult replaced = rig.send(rig.authorize(speed), speed);
		String second = Hex.toHexString(replaced.txHashes().get(0));
		net.a.statusByHash.put(second.toUpperCase(),
				ThorFake.completed(sent.record));
		net.b.statusByHash.put(second.toUpperCase(),
				ThorFake.completed(sent.record));
		SwapJournal.Record after = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, after.stage);
		assertTrue(after.depositHashes.contains(first));
		assertEquals(second, after.depositHash());
	}

	@Test
	public void refreshDoesNotOverwriteAConcurrentChange() throws Exception {
		ThorSwapService.Review r = service.quote(ethToUsdt());
		moveOn();
		ThorSwapService.Sent sent = service.confirm(r, CREDENTIAL.clone(), null);
		net.a.status = ThorFake.completed(sent.record);
		net.b.status = ThorFake.completed(sent.record);
		net.onStatus = () -> {
			try {
				SwapJournal j = service.readJournal(rig.walletId());
				SwapJournal.Record cur = j.find(sent.record.id);
				j = j.put(cur.with(SwapJournal.Stage.UNCLEAR, cur.depositHashes,
						"")).put(seeded("other", SwapJournal.Stage.SENT));
				service.writeJournal(rig.walletId(), j);
			} catch (SwapException e) {
				throw new IllegalStateException(e);
			}
		};
		service.refreshStatus(rig.walletId());
		SwapJournal j = service.readJournal(rig.walletId());
		assertEquals(SwapJournal.Stage.UNCLEAR, j.find(sent.record.id).stage);
		assertNotNull(j.find("other"));
		assertEquals(SwapJournal.Stage.COMPLETED,
				service.refreshStatus(rig.walletId()).get(1).stage);
	}
}
