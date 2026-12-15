package com.professor.zerion.android.vault.ui;

import androidx.annotation.StringRes;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class EthErrorText {

	private EthErrorText() {
	}

	@StringRes
	static int messageFor(Throwable t) {
		if (t instanceof EthWalletException) {
			return messageFor(((EthWalletException) t).reason());
		}
		if (t instanceof SecurityException) return R.string.eth_error_wrong_password;
		if (t instanceof IllegalArgumentException) return R.string.eth_error_input;
		return R.string.eth_error_generic;
	}

	@StringRes
	static int messageFor(EthWalletException.Reason reason) {
		switch (reason) {
			case SESSION_INVALIDATED:
				return R.string.eth_error_session;
			case AUTHORIZATION_INVALID:
			case TRANSACTION_MUTATED:
			case REVIEW_AGAIN:
				return R.string.eth_error_review_again;
			case EMPTY_PASSWORD:
				return R.string.eth_error_password_needed;
			case WRONG_PASSWORD:
				return R.string.eth_error_wrong_password;
			case SELF_CHECK_FAILED:
				return R.string.eth_error_self_check;
			case STORAGE_FAILED:
				return R.string.eth_error_storage;
			case JOURNAL_UNREADABLE:
				return R.string.eth_error_journal;
			case SOURCES_UNAVAILABLE:
				return R.string.eth_error_sources;
			case SOURCES_DISAGREE:
				return R.string.eth_error_disagree;
			case WRONG_CHAIN:
				return R.string.eth_error_wrong_chain;
			case FEE_TOO_HIGH:
				return R.string.eth_error_fee_high;
			case GAS_TOO_HIGH:
				return R.string.eth_error_gas_high;
			case WOULD_FAIL:
				return R.string.eth_error_would_fail;
			case TOKEN_UNAVAILABLE:
				return R.string.eth_error_token;
			case USDT_UPDATE_NEEDED:
				return R.string.eth_error_usdt_update;
			case USDT_FEE_ACTIVE:
				return R.string.eth_error_usdt_fee;
			case USDT_PAUSED:
				return R.string.eth_error_usdt_paused;
			case USDT_FROZEN:
				return R.string.eth_error_usdt_frozen;
			case MALFORMED_ADDRESS:
				return R.string.eth_error_malformed;
			case BAD_CHECKSUM:
				return R.string.eth_error_bad_checksum;
			case CONFIRM_NO_CHECKSUM:
				return R.string.eth_confirm_no_checksum_title;
			case ZERO_ADDRESS:
				return R.string.eth_error_zero_address;
			case OWN_ADDRESS:
				return R.string.eth_error_own_address;
			case TOKEN_CONTRACT:
				return R.string.eth_error_token_contract;
			case ROUTER_ADDRESS:
				return R.string.eth_error_router;
			case CONFIRM_CONTRACT:
				return R.string.eth_confirm_contract_title;
			case LOOKALIKE:
				return R.string.eth_confirm_lookalike_body;
			case INVALID_AMOUNT:
				return R.string.eth_error_amount;
			case INSUFFICIENT_FUNDS:
				return R.string.eth_error_funds;
			case CANNOT_REPLACE:
				return R.string.eth_error_cannot_replace;
			case TOO_MANY_PENDING:
				return R.string.eth_error_too_many_pending;
			case INVALID_PLAN:
				return R.string.eth_error_invalid_plan;
			case QUEUED_SEND_PENDING:
				return R.string.eth_error_queued;
			case ADDRESS_MISMATCH:
				return R.string.eth_error_address_mismatch;
			default:
				return byName(reason.name());
		}
	}

	static int byName(String reason) {
		switch (reason) {
			case "PENDING_TRANSACTIONS":
				return R.string.eth_error_pending_transactions;
			case "SEND_OPERATOR_NOT_DISTINCT":
				return R.string.eth_error_send_node;
			case "WEAK_PASSWORD":
				return R.string.eth_error_weak_password;
			case "INVALID_CREDENTIAL":
				return R.string.eth_error_invalid_credential;
			case "CREDENTIAL_EXISTS":
				return R.string.eth_error_credential_exists;
			case "MIGRATION_PENDING":
				return R.string.eth_error_migration_pending;
			default:
				return R.string.eth_error_generic;
		}
	}

	static boolean asksForConfirmation(EthWalletException.Reason reason) {
		return reason == EthWalletException.Reason.CONFIRM_NO_CHECKSUM
				|| reason == EthWalletException.Reason.CONFIRM_CONTRACT
				|| reason == EthWalletException.Reason.LOOKALIKE;
	}
}
