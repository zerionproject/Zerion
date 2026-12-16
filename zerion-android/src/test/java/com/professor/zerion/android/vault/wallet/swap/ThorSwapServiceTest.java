package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.Keccak;

import org.junit.Before;
import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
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
	private static final String COMPLETED = "{\"stages\":{"
			+ "\"inbound_observed\":{\"completed\":true},"
			+ "\"inbound_finalised\":{\"completed\":true},"
			+ "\"swap_finalised\":{\"completed\":true},"
			+ "\"outbound_signed\":{\"completed\":true}},"
			+ "\"out_txs\":[{\"id\":\"ABCD\",\"memo\":\"OUT:1234\"}]}";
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

	private ThorSwapService.Request ethToUsdt() {
		return new ThorSwapService.Request(rig.walletId(), ThorAsset.ETH, TENTH,
				TARGET, ThorAsset.USDT, 100);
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
		assertTrue(s.memo.endsWith(":" + ThorAffiliate.THOR_ADDRESS + ":50"));
		assertEquals(BigInteger.valueOf(295_020_000L), s.minimumOut());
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
		new ThorEndpoints(true, ThorFake.A, "").save(rig.store());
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
	public void onlyEthereumPairsAreOffered() throws Exception {
		reason(SwapException.Reason.UNSUPPORTED_PAIR, () -> service.quote(
				new ThorSwapService.Request(rig.walletId(), ThorAsset.BTC,
						BigInteger.TEN, TARGET, ThorAsset.ETH, 100)));
		reason(SwapException.Reason.UNSUPPORTED_PAIR, () -> service.quote(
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
		service.confirm(r, CREDENTIAL.clone(), null);
		net.a.status = COMPLETED;
		net.b.status = SWAPPING;
		assertEquals(SwapJournal.Stage.CHECKING,
				service.refreshStatus(rig.walletId()).get(0).stage);
		net.b.status = COMPLETED;
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals("ABCD", done.outHash);
		assertFalse(done.stage.open);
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
				100));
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
}
