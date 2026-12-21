package com.professor.zerion.android.vault.ui;

import androidx.annotation.StringRes;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.swap.SwapException;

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
		if (t instanceof SwapException) {
			return messageFor(((SwapException) t).reason());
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
				return R.string.eth_ux10_unreachable;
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
			case USDC_PAUSED:
				return R.string.wt9_usdc_paused;
			case USDC_FROZEN:
				return R.string.wt9_usdc_frozen;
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
			case PENDING_TRANSACTIONS:
				return R.string.eth_error_pending_transactions;
			case SEND_OPERATOR_NOT_DISTINCT:
				return R.string.eth_error_send_node;
			case WEAK_PASSWORD:
				return R.string.eth_error_weak_password;
			case INVALID_CREDENTIAL:
				return R.string.eth_error_invalid_credential;
			case CREDENTIAL_EXISTS:
				return R.string.eth_error_credential_exists;
			case MIGRATION_PENDING:
				return R.string.eth_error_migration_pending;
			case UNMINED_BEFORE_SWAP:
				return R.string.eth_swap_error_pending;
			case OPEN_AGAIN:
				return R.string.wpw_eth_open_again;
			default:
				return R.string.eth_error_generic;
		}
	}

	@StringRes
	static int messageFor(SwapException.Reason reason) {
		switch (reason) {
			case SWAPS_OFF:
				return R.string.eth_swap_error_off;
			case NEED_TWO_SOURCES:
				return R.string.eth_swap_error_need_sources;
			case ROUTE_DISABLED:
				return R.string.eth_swap_error_route;
			case UNSUPPORTED_PAIR:
				return R.string.eth_swap_error_pair;
			case INVALID_AMOUNT:
				return R.string.eth_error_amount;
			case INVALID_TOLERANCE:
				return R.string.eth_swap_error_tolerance;
			case UNREACHABLE:
				return R.string.eth_swap_error_network_unreachable;
			case HALTED:
				return R.string.eth_swap_error_paused;
			case CHAIN_STALLED:
				return R.string.eth_swap_error_not_moving;
			case VAULT_UNCONFIRMED:
				return R.string.eth_swap_error_vault;
			case ROUTER_UNVERIFIED:
				return R.string.eth_swap_error_router;
			case PRICES_DISAGREE:
				return R.string.eth_swap_error_disagree;
			case EXPIRED:
				return R.string.eth_swap_error_expired;
			case BELOW_MINIMUM:
				return R.string.eth_swap_error_below_minimum;
			case FEES_TOO_HIGH:
				return R.string.eth_swap_error_fees;
			case AFFILIATE_MISMATCH:
				return R.string.eth_swap_error_affiliate;
			case MEMO_MISMATCH:
				return R.string.eth_swap_error_memo;
			case MEMO_TOO_LONG:
				return R.string.eth_swap_error_memo_does_not_fit;
			case POOL_UNAVAILABLE:
				return R.string.eth_swap_error_pool_closed;
			case SIZE_LIMIT:
				return R.string.eth_swap_error_size;
			case PRICE_OUT_OF_DATE:
				return R.string.eth_swap_error_out_of_date;
			case DESTINATION_INVALID:
				return R.string.eth_swap_error_destination;
			case DESTINATION_NETWORK:
				return R.string.eth_swap_error_destination_network;
			case DESTINATION_CONTRACT:
				return R.string.eth_swap_error_destination_contract;
			case REFUSED:
				return R.string.eth_swap_error_refused;
			case STORAGE_FAILED:
				return R.string.eth_error_storage;
			case REVIEW_AGAIN:
				return R.string.eth_error_review_again;
			case JOURNAL_FULL:
				return R.string.eth_swap_error_journal_full;
			case FEE_RATE_TOO_LOW:
				return R.string.eth_swap_error_fee_rate;
			default:
				return R.string.eth_swap_error_unchecked_answer;
		}
	}

	static boolean offersRetry(@StringRes int message) {
		return message == R.string.eth_ux10_unreachable
				|| message == R.string.eth_error_disagree
				|| message == R.string.eth_error_generic
				|| message == R.string.eth_error_review_again
				|| message == R.string.eth_swap_error_network_unreachable
				|| message == R.string.eth_swap_error_unchecked_answer
				|| message == R.string.eth_swap_error_disagree
				|| message == R.string.eth_swap_error_out_of_date
				|| message == R.string.eth_swap_error_expired
				|| message == R.string.eth_swap_error_not_moving
				|| message == R.string.eth_swap_error_paused
				|| message == R.string.eth_swap_error_vault;
	}

	static boolean offersNodes(@StringRes int message) {
		return message == R.string.eth_ux10_unreachable
				|| message == R.string.eth_error_wrong_chain
				|| message == R.string.eth_error_send_node;
	}

	static boolean offersSwapSettings(@StringRes int message) {
		return message == R.string.eth_swap_error_off
				|| message == R.string.eth_swap_error_need_sources;
	}

	static boolean asksForConfirmation(EthWalletException.Reason reason) {
		return reason == EthWalletException.Reason.CONFIRM_NO_CHECKSUM
				|| reason == EthWalletException.Reason.CONFIRM_CONTRACT
				|| reason == EthWalletException.Reason.LOOKALIKE;
	}
}
