package com.professor.zerion.android.vault.wallet.xmr;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class XmrFeeCeiling {

	public static final long ABSOLUTE_ATOMIC = 10_000_000_000L;
	public static final long FLOOR_ATOMIC = 2_000_000_000L;
	public static final long SHARE_DIVISOR = 20L;

	private XmrFeeCeiling() {
	}

	public static long forAmount(long amountAtomic) {
		long share = amountAtomic <= 0 ? 0 : amountAtomic / SHARE_DIVISOR;
		return Math.min(ABSOLUTE_ATOMIC, Math.max(FLOOR_ATOMIC, share));
	}

	public static boolean exceeded(long feeAtomic, long amountAtomic) {
		return feeAtomic > forAmount(amountAtomic);
	}
}
