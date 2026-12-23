package com.professor.zerion.android.vault.wallet.xmr;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class XmrFeeCeilingTest {

	private static final String DEST =
			"42ey1afDFnn4886T7196doS9GPMzexD9gXpsZJDwVjeRVdFCSoHnv7KPbBeGpzJBzHRCAs9UxqeoyFQMYbqSWYTfJJQAWDm";
	private static final String T1 =
			"1111111111111111111111111111111111111111111111111111111111111111";
	private static final long XMR = 1_000_000_000_000L;

	private static byte[] fp32() {
		byte[] b = new byte[32];
		for (int i = 0; i < 32; i++) b[i] = (byte) (i + 1);
		return b;
	}

	private static XmrSendSnapshot snapshot(long amount, long fee)
			throws XmrError.XmrException {
		return XmrSendSnapshot.create("w1", fp32(),
				XmrSendSnapshot.NETWORK_MAINNET, DEST,
				MoneroEngine.AddressKind.STANDARD, amount, fee, 0, 1,
				Collections.singletonList(T1));
	}

	private static void refused(long amount, long fee) {
		try {
			snapshot(amount, fee);
			fail("a fee above the ceiling must be refused");
		} catch (XmrError.XmrException e) {
			assertEquals(XmrError.FEE_TOO_HIGH, e.error);
		}
	}

	@Test
	public void theCeilingIsTheAbsoluteBoundForLargeAmounts() {
		assertEquals(XMR / 100, XmrFeeCeiling.ABSOLUTE_ATOMIC);
		assertEquals(XmrFeeCeiling.ABSOLUTE_ATOMIC,
				XmrFeeCeiling.forAmount(10 * XMR));
		assertEquals(XmrFeeCeiling.ABSOLUTE_ATOMIC,
				XmrFeeCeiling.forAmount(XMR / 5));
		assertEquals(XmrFeeCeiling.ABSOLUTE_ATOMIC,
				XmrFeeCeiling.forAmount(Long.MAX_VALUE));
	}

	@Test
	public void theCeilingIsFivePercentBetweenTheFloorAndTheAbsoluteBound() {
		assertEquals(XMR / 200, XmrFeeCeiling.forAmount(XMR / 10));
		assertEquals(XMR / 400, XmrFeeCeiling.forAmount(XMR / 20));
	}

	@Test
	public void smallPaymentsKeepTheFloor() {
		assertEquals(XMR / 500, XmrFeeCeiling.FLOOR_ATOMIC);
		assertEquals(XmrFeeCeiling.FLOOR_ATOMIC,
				XmrFeeCeiling.forAmount(XMR / 25));
		assertEquals(XmrFeeCeiling.FLOOR_ATOMIC, XmrFeeCeiling.forAmount(1));
		assertEquals(XmrFeeCeiling.FLOOR_ATOMIC, XmrFeeCeiling.forAmount(0));
		assertEquals(XmrFeeCeiling.FLOOR_ATOMIC, XmrFeeCeiling.forAmount(-5));
		assertFalse(XmrFeeCeiling.exceeded(XmrFeeCeiling.FLOOR_ATOMIC, 1));
		assertTrue(XmrFeeCeiling.exceeded(XmrFeeCeiling.FLOOR_ATOMIC + 1, 1));
	}

	@Test
	public void aPreparedSendAboveTheCeilingIsRefused() throws Exception {
		snapshot(10 * XMR, XmrFeeCeiling.ABSOLUTE_ATOMIC);
		refused(10 * XMR, XmrFeeCeiling.ABSOLUTE_ATOMIC + 1);
		refused(10 * XMR, XMR);
		snapshot(XMR / 10, XMR / 200);
		refused(XMR / 10, XMR / 200 + 1);
		snapshot(XMR / 1000, XmrFeeCeiling.FLOOR_ATOMIC);
		refused(XMR / 1000, XmrFeeCeiling.FLOOR_ATOMIC + 1);
	}

	@Test
	public void anOrdinaryFeeStillPasses() throws Exception {
		assertEquals(30_000_000L, snapshot(XMR, 30_000_000L).feeAtomic());
		assertEquals(500_000_000L,
				snapshot(XMR / 100, 500_000_000L).feeAtomic());
	}

	private FakeMoneroEngine.FakeSession wallet(FakeMoneroEngine engine,
			long unlocked, long fee) {
		FakeMoneroEngine.FakeSession s = engine.new FakeSession(0);
		s.unlockedValue = unlocked;
		engine.preparer = amount -> {
			FakeMoneroEngine.FakePrepared p =
					new FakeMoneroEngine.FakePrepared();
			if (amount <= 0 || amount + fee > unlocked) {
				p.status = 1;
				p.error = "not enough money to transfer";
			} else {
				p.amount = amount;
				p.fee = fee;
				p.count = 1;
			}
			return p;
		};
		return s;
	}

	@Test
	public void maxRefusesAFeeAboveTheCeilingInsteadOfShrinkingTheAmount()
			throws Exception {
		FakeMoneroEngine engine = new FakeMoneroEngine();
		FakeMoneroEngine.FakeSession s = wallet(engine, XMR / 100,
				3_000_000_000L);
		try {
			XmrMaxAmount.fit(s, DEST, XMR / 100, 0, 0);
			fail("Max must not shrink the amount to fit a huge fee");
		} catch (XmrError.XmrException e) {
			assertEquals(XmrError.FEE_TOO_HIGH, e.error);
		}
	}

	@Test
	public void maxMeasuresTheFeeAgainstWhatIsLeftAfterIt() throws Exception {
		FakeMoneroEngine engine = new FakeMoneroEngine();
		long fee = XmrFeeCeiling.FLOOR_ATOMIC + 1;
		FakeMoneroEngine.FakeSession s = wallet(engine, XMR / 50, fee);
		try {
			XmrMaxAmount.fit(s, DEST, XMR / 50, 0, 0);
			fail("the fee is above the ceiling of the amount that is left");
		} catch (XmrError.XmrException e) {
			assertEquals(XmrError.FEE_TOO_HIGH, e.error);
		}
		FakeMoneroEngine.FakeSession ok = wallet(engine, XMR / 50,
				XmrFeeCeiling.FLOOR_ATOMIC);
		long max = XmrMaxAmount.fit(ok, DEST, XMR / 50, 0, 0);
		assertTrue(max > 0);
		assertTrue(max + XmrFeeCeiling.FLOOR_ATOMIC <= XMR / 50);
	}

	@Test
	public void maxWithAnOrdinaryFeeIsUnchanged() throws Exception {
		FakeMoneroEngine engine = new FakeMoneroEngine();
		FakeMoneroEngine.FakeSession s = wallet(engine, XMR, 30_000_000L);
		assertEquals(XMR - 30_000_000L,
				XmrMaxAmount.fit(s, DEST, XMR, 0, 0));
	}
}
