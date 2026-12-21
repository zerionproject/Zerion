package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class EthWalletException extends Exception {

	public enum Reason {
		SESSION_INVALIDATED,
		AUTHORIZATION_INVALID,
		TRANSACTION_MUTATED,
		EMPTY_PASSWORD,
		WRONG_PASSWORD,
		SELF_CHECK_FAILED,
		STORAGE_FAILED,
		JOURNAL_UNREADABLE,
		SOURCES_UNAVAILABLE,
		SOURCES_DISAGREE,
		WRONG_CHAIN,
		FEE_TOO_HIGH,
		GAS_TOO_HIGH,
		WOULD_FAIL,
		TOKEN_UNAVAILABLE,
		USDT_UPDATE_NEEDED,
		USDT_FEE_ACTIVE,
		USDT_PAUSED,
		USDT_FROZEN,
		USDC_PAUSED,
		USDC_FROZEN,
		MALFORMED_ADDRESS,
		BAD_CHECKSUM,
		CONFIRM_NO_CHECKSUM,
		ZERO_ADDRESS,
		OWN_ADDRESS,
		TOKEN_CONTRACT,
		ROUTER_ADDRESS,
		CONFIRM_CONTRACT,
		LOOKALIKE,
		INVALID_AMOUNT,
		INSUFFICIENT_FUNDS,
		CANNOT_REPLACE,
		TOO_MANY_PENDING,
		INVALID_PLAN,
		REVIEW_AGAIN,
		QUEUED_SEND_PENDING,
		ADDRESS_MISMATCH,
		PENDING_TRANSACTIONS,
		SEND_OPERATOR_NOT_DISTINCT,
		WEAK_PASSWORD,
		INVALID_CREDENTIAL,
		CREDENTIAL_EXISTS,
		MIGRATION_PENDING,
		UNMINED_BEFORE_SWAP,
		OPEN_AGAIN
	}

	private final Reason reason;

	public EthWalletException(Reason reason) {
		super(reason.name());
		this.reason = reason;
	}

	public EthWalletException(Reason reason, Throwable cause) {
		super(reason.name(), cause);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
