package com.professor.zerion.android.vault.wallet.xmr;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class XmrSenderLockTest {

	private static final String TXID =
			"4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b";
	private static final long NOW = 1_765_800_000L;

	private static XmrTxInfo tx(int direction, long height,
			long confirmations, String unlock) {
		XmrTxInfo tx = XmrTxInfo.parse(TXID + "," + direction
				+ ",1500000000000,0," + height + ",1700000000,"
				+ confirmations + "," + unlock + ",0,0");
		if (tx == null) throw new AssertionError();
		return tx;
	}

	@Test
	public void aPaymentWithoutAnUnlockTimeIsNotLocked() {
		assertFalse(tx(0, 3_200_000, 12, "0").lockedBySender(NOW));
	}

	@Test
	public void anUnlockHeightAheadOfTheChainLocksThePayment() {
		assertTrue(tx(0, 3_200_000, 12, "3200100").lockedBySender(NOW));
		assertTrue(tx(0, 3_200_000, 99, "3200100").lockedBySender(NOW));
		assertFalse(tx(0, 3_200_000, 100, "3200100").lockedBySender(NOW));
		assertFalse(tx(0, 3_200_000, 5_000, "3200100").lockedBySender(NOW));
		assertTrue(tx(0, 0, 0, "3200100").lockedBySender(NOW));
	}

	@Test
	public void anUnlockClockTimeAheadLocksThePayment() {
		assertTrue(tx(0, 3_200_000, 12, String.valueOf(NOW + 3_600))
				.lockedBySender(NOW));
		assertTrue(tx(0, 3_200_000, 12, String.valueOf(NOW + 121))
				.lockedBySender(NOW));
		assertFalse(tx(0, 3_200_000, 12, String.valueOf(NOW + 120))
				.lockedBySender(NOW));
		assertFalse(tx(0, 3_200_000, 12, String.valueOf(NOW - 5))
				.lockedBySender(NOW));
		assertTrue(tx(0, 3_200_000, 12, "18446744073709551615")
				.lockedBySender(NOW));
	}

	@Test
	public void anOutgoingPaymentIsNeverShownAsLockedBySender() {
		assertFalse(tx(1, 3_200_000, 12, "3200100").lockedBySender(NOW));
	}
}
