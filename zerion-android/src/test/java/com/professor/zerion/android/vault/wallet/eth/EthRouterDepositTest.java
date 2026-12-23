package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

public class EthRouterDepositTest {

	private static final EthAddress ROUTER =
			EthAddress.parse(EthAddressGuard.ROUTER_V4_1);
	private static final BigInteger UNLIMITED =
			BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE);
	private static final String MEMO =
			"=:ETH.ETH:0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed:1e6/1/0"
					+ ":thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw:50";
	private static final byte[] FINGERPRINT = new byte[32];

	static {
		Arrays.fill(FINGERPRINT, (byte) 7);
	}

	private static EthWallet.RouterDeposit deposit(EthTokens.Token token,
			BigInteger amount, EthAddress router) {
		return new EthWallet.RouterDeposit(token, amount, router, OTHER, MEMO,
				BigInteger.valueOf(1_765_801_000L), FINGERPRINT);
	}

	private static BigInteger approvedAmount(EthSendPlan.Step s) {
		byte[] data = s.tx.data();
		return new BigInteger(1, Arrays.copyOfRange(data, 36, 68));
	}

	private static EthFixture tokenFixture(EthTokens.Token token,
			BigInteger balance, BigInteger allowance) {
		EthFixture f = new EthFixture();
		f.source.tokenBalance(token, OWN, balance);
		f.source.answer(token.contract, Erc20Calls.allowance(OWN, ROUTER),
				FakeChainSource.word(allowance));
		return f;
	}

	@Test
	public void tokenApprovalIsExactlyTheSwapAmount() throws Exception {
		BigInteger amount = ETH.multiply(BigInteger.valueOf(25));
		EthFixture f = tokenFixture(EthTokens.DAI, amount, BigInteger.ZERO);
		EthSendPlan plan = f.wallet.prepareRouterDeposit(
				deposit(EthTokens.DAI, amount, ROUTER));
		List<EthSendPlan.Step> steps = plan.steps();
		assertEquals(2, steps.size());
		assertEquals(EthJournal.Kind.APPROVE, steps.get(0).kind);
		assertEquals(amount, approvedAmount(steps.get(0)));
		assertEquals(amount, steps.get(0).amount);
		assertEquals(ROUTER, steps.get(0).counterparty);
		assertEquals(EthJournal.Kind.ROUTER_DEPOSIT, steps.get(1).kind);
		assertEquals(amount, plan.approvalServes());
		assertEquals(EthSendPlan.Purpose.ROUTER_DEPOSIT, plan.purpose());
		assertArrayEquals(FINGERPRINT, plan.swapFingerprint());
		Erc20Calls.Deposit d = Erc20Calls.decodeDepositWithExpiry(
				steps.get(1).tx.data());
		assertEquals(OTHER, d.vault);
		assertEquals(EthTokens.DAI.contract, d.asset);
		assertEquals(amount, d.amount);
		assertEquals(MEMO, d.memo);
		assertEquals(BigInteger.ZERO, steps.get(1).tx.value());
	}

	@Test
	public void unlimitedAllowanceIsOverwrittenWithTheExactAmount()
			throws Exception {
		BigInteger amount = ETH.multiply(BigInteger.valueOf(3));
		EthFixture f = tokenFixture(EthTokens.DAI, amount, UNLIMITED);
		EthSendPlan plan = f.wallet.prepareRouterDeposit(
				deposit(EthTokens.DAI, amount, ROUTER));
		List<EthSendPlan.Step> steps = plan.steps();
		assertEquals(2, steps.size());
		assertEquals(amount, approvedAmount(steps.get(0)));
		for (EthSendPlan.Step s : steps) {
			if (s.kind != EthJournal.Kind.APPROVE) continue;
			assertNotEquals(UNLIMITED, approvedAmount(s));
		}
	}

	@Test
	public void usdtResetsToZeroBeforeTheExactApproval() throws Exception {
		BigInteger amount = BigInteger.valueOf(40_000_000L);
		EthFixture f = tokenFixture(EthTokens.USDT, amount,
				BigInteger.valueOf(5));
		EthSendPlan plan = f.wallet.prepareRouterDeposit(
				deposit(EthTokens.USDT, amount, ROUTER));
		List<EthSendPlan.Step> steps = plan.steps();
		assertEquals(3, steps.size());
		assertEquals(BigInteger.ZERO, approvedAmount(steps.get(0)));
		assertEquals(amount, approvedAmount(steps.get(1)));
		assertEquals(EthJournal.Kind.ROUTER_DEPOSIT, steps.get(2).kind);
		assertEquals(EthSendPlan.GAS_TOKEN_CAP, steps.get(1).tx.gasLimit());
		assertEquals(EthSendPlan.GAS_ROUTER_CAP, steps.get(2).tx.gasLimit());
		assertEquals(amount, plan.approvalServes());
	}

	@Test
	public void matchingAllowanceNeedsNoApproval() throws Exception {
		BigInteger amount = ETH.multiply(BigInteger.valueOf(2));
		EthFixture f = tokenFixture(EthTokens.DAI, amount, amount);
		EthSendPlan plan = f.wallet.prepareRouterDeposit(
				deposit(EthTokens.DAI, amount, ROUTER));
		assertEquals(1, plan.steps().size());
		assertEquals(EthJournal.Kind.ROUTER_DEPOSIT, plan.steps().get(0).kind);
		assertEquals(amount, plan.approvalServes());
	}

	@Test
	public void etherDepositCarriesTheValueAndNoApproval() throws Exception {
		EthFixture f = new EthFixture();
		BigInteger amount = ETH.divide(BigInteger.TEN);
		EthSendPlan plan = f.wallet.prepareRouterDeposit(
				deposit(null, amount, ROUTER));
		assertEquals(1, plan.steps().size());
		EthSendPlan.Step s = plan.steps().get(0);
		assertEquals(ROUTER, s.tx.to());
		assertEquals(amount, s.tx.value());
		assertNull(plan.approvalServes());
		Erc20Calls.Deposit d = Erc20Calls.decodeDepositWithExpiry(s.tx.data());
		assertEquals(EthAddress.fromBytes(new byte[20]), d.asset);
	}

	@Test
	public void unknownRouterIsRefused() throws Exception {
		EthFixture f = new EthFixture();
		try {
			f.wallet.prepareRouterDeposit(deposit(null,
					ETH.divide(BigInteger.TEN), EthFixture.DEST));
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.INVALID_PLAN, e.reason());
		}
	}

	@Test
	public void approvalListNeverExceedsTheAmount() {
		BigInteger amount = BigInteger.valueOf(1234);
		assertEquals(Arrays.asList(amount), EthWallet.approvalsFor(
				EthTokens.DAI, BigInteger.ZERO, amount));
		assertEquals(Arrays.asList(amount), EthWallet.approvalsFor(
				EthTokens.DAI, UNLIMITED, amount));
		assertEquals(Arrays.asList(BigInteger.ZERO, amount),
				EthWallet.approvalsFor(EthTokens.USDT, BigInteger.ONE, amount));
		assertEquals(Arrays.asList(amount), EthWallet.approvalsFor(
				EthTokens.USDT, BigInteger.ZERO, amount));
		assertEquals(0, EthWallet.approvalsFor(EthTokens.USDT, amount, amount)
				.size());
	}

	@Test
	public void approveEncoderRefusesAnythingButZeroOrTheAmount() {
		BigInteger amount = BigInteger.valueOf(1234);
		try {
			Erc20Calls.approve(ROUTER, UNLIMITED, amount, 18);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			Erc20Calls.approve(ROUTER, amount.add(BigInteger.ONE), amount, 18);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	private static void reason(EthWalletException.Reason r, Call c) {
		try {
			c.run();
			fail("expected " + r);
		} catch (EthWalletException e) {
			assertEquals(r, e.reason());
		}
	}

	private interface Call {
		void run() throws EthWalletException;
	}

	private static EthWallet.RouterDeposit etherDeposit(long expiry) {
		return new EthWallet.RouterDeposit(null, ETH.divide(BigInteger.TEN),
				ROUTER, OTHER, MEMO, BigInteger.valueOf(expiry), FINGERPRINT);
	}

	@Test
	public void depositExpiryMustBeNearAndAhead() {
		EthFixture f = new EthFixture();
		long now = f.wall.get() / 1000L;
		reason(EthWalletException.Reason.INVALID_PLAN, () -> f.wallet
				.prepareRouterDeposit(etherDeposit(now
						+ Erc20Calls.MAX_DEPOSIT_WINDOW_SECONDS + 1)));
		reason(EthWalletException.Reason.INVALID_PLAN, () -> f.wallet
				.prepareRouterDeposit(etherDeposit(3_980_000_000L)));
		reason(EthWalletException.Reason.INVALID_PLAN, () -> f.wallet
				.prepareRouterDeposit(etherDeposit(now - 1)));
		reason(EthWalletException.Reason.INVALID_PLAN, () -> f.wallet
				.prepareRouterDeposit(etherDeposit(now + 30)));
		assertTrue(Erc20Calls.expiryInWindow(BigInteger.valueOf(now + 900), now));
		assertTrue(Erc20Calls.expiryInWindow(BigInteger.valueOf(
				now + Erc20Calls.MAX_DEPOSIT_WINDOW_SECONDS), now));
		assertFalse(Erc20Calls.expiryInWindow(BigInteger.valueOf(
				now + Erc20Calls.MIN_DEPOSIT_WINDOW_SECONDS - 1), now));
	}

	@Test
	public void depositWaitsForEarlierSendsToBeMined() throws Exception {
		EthFixture f = new EthFixture();
		f.sendEth();
		reason(EthWalletException.Reason.UNMINED_BEFORE_SWAP, () -> f.wallet
				.prepareRouterDeposit(etherDeposit(f.wall.get() / 1000L + 900)));
	}

	@Test
	public void expiredDepositCanBeCancelledButNotSpedUp() throws Exception {
		EthFixture f = new EthFixture();
		long now = f.wall.get() / 1000L;
		EthSendPlan plan = f.wallet.prepareRouterDeposit(etherDeposit(now + 900));
		f.wallet.send(f.gate, f.gate.authorize(plan, null), plan);
		byte[] hash = Keccak.hash(f.source.broadcasts.get(0));
		assertEquals(EthSendPlan.Purpose.SPEED_UP,
				f.wallet.prepareSpeedUp(hash).purpose());
		f.wall.set((now + 900 - Erc20Calls.MIN_DEPOSIT_WINDOW_SECONDS + 1)
				* 1000L);
		reason(EthWalletException.Reason.CANNOT_REPLACE,
				() -> f.wallet.prepareSpeedUp(hash));
		assertEquals(EthSendPlan.Purpose.CANCEL,
				f.wallet.prepareCancel(hash).purpose());
	}

	@Test
	public void usdcIsApprovedOnceForExactlyTheSwapAmount() throws Exception {
		BigInteger amount = BigInteger.valueOf(40_000_000L);
		for (BigInteger allowance : Arrays.asList(BigInteger.ZERO,
				BigInteger.valueOf(5), UNLIMITED)) {
			EthFixture f = tokenFixture(EthTokens.USDC, amount, allowance);
			EthSendPlan plan = f.wallet.prepareRouterDeposit(
					deposit(EthTokens.USDC, amount, ROUTER));
			List<EthSendPlan.Step> steps = plan.steps();
			assertEquals(2, steps.size());
			assertEquals(EthJournal.Kind.APPROVE, steps.get(0).kind);
			assertEquals(EthTokens.USDC.contract, steps.get(0).tx.to());
			assertEquals(amount, approvedAmount(steps.get(0)));
			assertEquals(ROUTER, steps.get(0).counterparty);
			assertEquals(EthJournal.Kind.ROUTER_DEPOSIT, steps.get(1).kind);
			assertEquals(ROUTER, steps.get(1).tx.to());
			assertEquals(BigInteger.ZERO, steps.get(1).tx.value());
			assertEquals(amount, plan.approvalServes());
			Erc20Calls.Deposit d = Erc20Calls.decodeDepositWithExpiry(
					steps.get(1).tx.data());
			assertEquals(EthTokens.USDC.contract, d.asset);
			assertEquals(amount, d.amount);
			assertEquals(OTHER, d.vault);
		}
		EthFixture exact = tokenFixture(EthTokens.USDC, amount, amount);
		assertEquals(1, exact.wallet.prepareRouterDeposit(
				deposit(EthTokens.USDC, amount, ROUTER)).steps().size());
		assertEquals(Arrays.asList(amount), EthWallet.approvalsFor(
				EthTokens.USDC, BigInteger.ONE, amount));
	}

	@Test
	public void aUsdcDepositAsksTheIssuerStateAboutTheRouter()
			throws Exception {
		BigInteger amount = BigInteger.valueOf(40_000_000L);
		EthAddress usdc = EthTokens.USDC.contract;
		EthFixture f = tokenFixture(EthTokens.USDC, amount, BigInteger.ZERO);
		f.wallet.prepareRouterDeposit(deposit(EthTokens.USDC, amount, ROUTER));
		assertTrue(f.source.asked.contains(FakeChainSource.key(usdc,
				Erc20Calls.paused())));
		assertTrue(f.source.asked.contains(FakeChainSource.key(usdc,
				Erc20Calls.isBlacklisted(OWN))));
		assertTrue(f.source.asked.contains(FakeChainSource.key(usdc,
				Erc20Calls.isBlacklisted(ROUTER))));

		EthFixture paused = tokenFixture(EthTokens.USDC, amount,
				BigInteger.ZERO);
		paused.source.usdc(true);
		reason(EthWalletException.Reason.USDC_PAUSED, () -> paused.wallet
				.prepareRouterDeposit(deposit(EthTokens.USDC, amount, ROUTER)));
		EthFixture listed = tokenFixture(EthTokens.USDC, amount,
				BigInteger.ZERO);
		listed.source.answer(usdc, Erc20Calls.isBlacklisted(ROUTER),
				FakeChainSource.word(1));
		reason(EthWalletException.Reason.USDC_FROZEN, () -> listed.wallet
				.prepareRouterDeposit(deposit(EthTokens.USDC, amount, ROUTER)));
		EthFixture own = tokenFixture(EthTokens.USDC, amount, BigInteger.ZERO);
		own.source.answer(usdc, Erc20Calls.isBlacklisted(OWN),
				FakeChainSource.word(1));
		reason(EthWalletException.Reason.USDC_FROZEN, () -> own.wallet
				.prepareRouterDeposit(deposit(EthTokens.USDC, amount, ROUTER)));
		EthFixture silent = tokenFixture(EthTokens.USDC, amount,
				BigInteger.ZERO);
		silent.source.answer(usdc, Erc20Calls.paused(), new byte[0]);
		reason(EthWalletException.Reason.TOKEN_UNAVAILABLE, () -> silent.wallet
				.prepareRouterDeposit(deposit(EthTokens.USDC, amount, ROUTER)));
	}
}
