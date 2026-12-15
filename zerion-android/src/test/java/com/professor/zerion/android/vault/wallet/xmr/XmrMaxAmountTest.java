package com.professor.zerion.android.vault.wallet.xmr;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongUnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class XmrMaxAmountTest {

	private static final String DEST =
			"42ey1afDFnn4886T7196doS9GPMzexD9gXpsZJDwVjeRVdFCSoHnv7KPbBeGpzJBzHRCAs9UxqeoyFQMYbqSWYTfJJQAWDm";
	private static final long XMR = 1_000_000_000_000L;
	private static final String SHORT =
			"not enough money to transfer, available only 1.0, sent amount 1.0";

	private final FakeMoneroEngine engine = new FakeMoneroEngine();
	private final List<FakeMoneroEngine.FakePrepared> made = new ArrayList<>();

	private FakeMoneroEngine.FakeSession wallet(long unlocked,
			LongUnaryOperator feeFor) {
		FakeMoneroEngine.FakeSession s = engine.new FakeSession(0);
		s.unlockedValue = unlocked;
		engine.preparer = amount -> {
			FakeMoneroEngine.FakePrepared p =
					new FakeMoneroEngine.FakePrepared();
			long fee = feeFor.applyAsLong(amount);
			if (amount <= 0 || amount + fee > unlocked) {
				p.status = 1;
				p.error = SHORT;
			} else {
				p.amount = amount;
				p.fee = fee;
				p.count = 1;
				p.change = unlocked - amount - fee;
			}
			made.add(p);
			return p;
		};
		return s;
	}

	private void assertNothingLeftOrSent() {
		assertFalse(made.isEmpty());
		for (FakeMoneroEngine.FakePrepared p : made) {
			assertEquals("a Max calculation never commits", 0, p.commits);
			assertTrue("every prepared transaction is disposed", p.disposed);
			assertEquals(1, p.closes);
		}
	}

	@Test
	public void aSteadyFeeLeavesNothingBehind() throws Exception {
		long fee = 30_000_000L;
		FakeMoneroEngine.FakeSession s = wallet(XMR, a -> fee);
		long max = XmrMaxAmount.fit(s, DEST, XMR, 0, 0);
		assertEquals(XMR - fee, max);
		assertNothingLeftOrSent();
		assertTrue(made.size() <= XmrMaxAmount.MAX_ROUNDS);
	}

	@Test
	public void aFeeAboveTheFirstGuessIsFoundByGrowingTheGuess()
			throws Exception {
		long fee = 350_000_000L;
		FakeMoneroEngine.FakeSession s = wallet(2 * XMR, a -> fee);
		long max = XmrMaxAmount.fit(s, DEST, 2 * XMR, 3, 0);
		assertEquals(2 * XMR - fee, max);
		assertNothingLeftOrSent();
		assertTrue(made.size() <= XmrMaxAmount.MAX_ROUNDS);
	}

	@Test
	public void aSmallSecondOutputThatRaisesTheFeeIsStillSpent()
			throws Exception {
		long unlocked = XMR + 50_000_000L;
		LongUnaryOperator feeFor =
				a -> a + 40_000_000L <= XMR ? 40_000_000L : 60_000_000L;
		FakeMoneroEngine.FakeSession s = wallet(unlocked, feeFor);
		long max = XmrMaxAmount.fit(s, DEST, unlocked, 0, 0);
		assertEquals(unlocked - 60_000_000L, max);
		assertEquals("nothing stays behind", unlocked,
				max + feeFor.applyAsLong(max));
		assertNothingLeftOrSent();
		assertTrue(made.size() <= XmrMaxAmount.MAX_ROUNDS);
	}

	@Test
	public void aFeeThatGrowsWithTheAmountStillFitsTheBalance()
			throws Exception {
		long unlocked = 3 * XMR + 123_456_789L;
		LongUnaryOperator feeFor = a -> 20_000_000L + a / 100_000L;
		FakeMoneroEngine.FakeSession s = wallet(unlocked, feeFor);
		long max = XmrMaxAmount.fit(s, DEST, unlocked, 0, 0);
		assertTrue(max > 0);
		assertTrue("the payment and its fee fit the balance",
				max + feeFor.applyAsLong(max) <= unlocked);
		assertTrue("the guess bounds what stays behind",
				unlocked - max <= XmrMaxAmount.FIRST_FEE_ESTIMATE);
		assertTrue(made.size() <= XmrMaxAmount.MAX_ROUNDS);
		assertNothingLeftOrSent();
	}

	@Test
	public void theShownBalanceCapsTheAmount() throws Exception {
		long fee = 30_000_000L;
		FakeMoneroEngine.FakeSession s = wallet(2 * XMR, a -> fee);
		long max = XmrMaxAmount.fit(s, DEST, XMR, 0, 0);
		assertEquals(XMR - fee, max);
		assertNothingLeftOrSent();
	}

	@Test
	public void tooLittleToPayTheFeeIsReportedWithTheWalletMessage() {
		FakeMoneroEngine.FakeSession s =
				wallet(150_000_000L, a -> 200_000_000L);
		try {
			XmrMaxAmount.fit(s, DEST, 150_000_000L, 0, 0);
			fail("nothing fits");
		} catch (XmrMaxAmount.NoFit noFit) {
			assertEquals(SHORT, noFit.walletError);
		}
		assertNothingLeftOrSent();
	}

	@Test
	public void anEmptyWalletPreparesNothing() {
		FakeMoneroEngine.FakeSession s = wallet(0, a -> 30_000_000L);
		try {
			XmrMaxAmount.fit(s, DEST, XMR, 0, 0);
			fail("nothing to send");
		} catch (XmrMaxAmount.NoFit noFit) {
			assertNull(noFit.walletError);
		}
		assertTrue(made.isEmpty());
		assertEquals(0, s.prepareCalls);
	}

	@Test
	public void anyOtherWalletErrorStopsAtOnce() {
		FakeMoneroEngine.FakeSession s = engine.new FakeSession(0);
		s.unlockedValue = XMR;
		engine.preparer = amount -> {
			FakeMoneroEngine.FakePrepared p =
					new FakeMoneroEngine.FakePrepared();
			p.status = 1;
			p.error = "daemon is busy";
			made.add(p);
			return p;
		};
		try {
			XmrMaxAmount.fit(s, DEST, XMR, 0, 0);
			fail("the wallet refused");
		} catch (XmrMaxAmount.NoFit noFit) {
			assertEquals("daemon is busy", noFit.walletError);
		}
		assertEquals(1, made.size());
		assertNothingLeftOrSent();
	}

	@Test
	public void noPreparedTransactionMeansNoAmount() {
		FakeMoneroEngine.FakeSession s = engine.new FakeSession(0);
		s.unlockedValue = XMR;
		engine.preparer = amount -> null;
		try {
			XmrMaxAmount.fit(s, DEST, XMR, 0, 0);
			fail("nothing was prepared");
		} catch (XmrMaxAmount.NoFit expected) {
			assertNull(expected.walletError);
		}
	}

	@Test
	public void onlyShortOfMoneyMessagesGrowTheGuess() {
		assertTrue(XmrMaxAmount.shortOfFunds(SHORT));
		assertTrue(XmrMaxAmount.shortOfFunds("Not enough money in unlocked"));
		assertFalse(XmrMaxAmount.shortOfFunds(
				"not enough outputs for specified ring size"));
		assertFalse(XmrMaxAmount.shortOfFunds(null));
	}
}
