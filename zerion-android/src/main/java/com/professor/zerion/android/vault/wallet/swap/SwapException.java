package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class SwapException extends Exception {

	public enum Reason {
		SWAPS_OFF,
		NEED_TWO_SOURCES,
		ROUTE_DISABLED,
		UNSUPPORTED_PAIR,
		INVALID_AMOUNT,
		INVALID_TOLERANCE,
		UNREACHABLE,
		MALFORMED,
		HALTED,
		CHAIN_STALLED,
		VAULT_UNCONFIRMED,
		ROUTER_UNVERIFIED,
		PRICES_DISAGREE,
		EXPIRED,
		BELOW_MINIMUM,
		FEES_TOO_HIGH,
		AFFILIATE_MISMATCH,
		MEMO_MISMATCH,
		MEMO_TOO_LONG,
		POOL_UNAVAILABLE,
		SIZE_LIMIT,
		PRICE_OUT_OF_DATE,
		DESTINATION_INVALID,
		DESTINATION_NETWORK,
		STORAGE_FAILED,
		REVIEW_AGAIN,
		EXPIRY_TOO_FAR,
		JOURNAL_FULL,
		FEE_RATE_TOO_LOW,
		DESTINATION_CONTRACT,
		REFUSED
	}

	private final Reason reason;

	public SwapException(Reason reason) {
		super(reason.name());
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
