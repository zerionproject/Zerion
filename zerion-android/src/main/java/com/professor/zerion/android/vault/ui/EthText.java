package com.professor.zerion.android.vault.ui;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.FiatDisplay;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthAddressGuard;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@NotNullByDefault
final class EthText {

	private static final Pattern DATE =
			Pattern.compile("^([0-9]{4})-([0-9]{2})-([0-9]{2})$");
	private static final int EMPHASIS = 6;

	private EthText() {
	}

	static String amount(WalletBalanceCache.Asset asset, BigInteger atomic) {
		return EthTokens.format(atomic.signum() < 0 ? BigInteger.ZERO : atomic,
				asset.decimals) + " " + asset.symbol;
	}

	static String grouped(EthAddress address) {
		StringBuilder sb = new StringBuilder("0x");
		for (String g : EthAddressGuard.reviewGroups(address)) {
			sb.append(' ').append(g);
		}
		return sb.toString();
	}

	static CharSequence emphasised(EthAddress address) {
		String text = grouped(address);
		SpannableStringBuilder sb = new SpannableStringBuilder(text);
		int headEnd = indexAfterHexChars(text, 0, EMPHASIS);
		sb.setSpan(new StyleSpan(Typeface.BOLD), 0, headEnd,
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		int tailStart = indexBeforeHexChars(text, EMPHASIS);
		sb.setSpan(new StyleSpan(Typeface.BOLD), tailStart, text.length(),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return sb;
	}

	private static int indexAfterHexChars(String text, int from, int count) {
		int seen = 0;
		int i = from + 2;
		while (i < text.length() && seen < count) {
			if (text.charAt(i) != ' ') seen++;
			i++;
		}
		return i;
	}

	private static int indexBeforeHexChars(String text, int count) {
		int seen = 0;
		int i = text.length();
		while (i > 0 && seen < count) {
			i--;
			if (text.charAt(i) != ' ') seen++;
		}
		return i;
	}

	static String hash(byte[] hash) {
		return "0x" + org.bouncycastle.util.encoders.Hex.toHexString(hash);
	}

	static String shortHash(byte[] hash) {
		String full = hash(hash);
		return full.substring(0, 10) + "…" + full.substring(full.length() - 6);
	}

	@Nullable
	static Long parseStartDate(String text) {
		String t = text.trim();
		if (t.isEmpty()) return null;
		Matcher m = DATE.matcher(t);
		if (!m.matches()) throw new IllegalArgumentException("date");
		int year = Integer.parseInt(m.group(1));
		int month = Integer.parseInt(m.group(2));
		int day = Integer.parseInt(m.group(3));
		if (year < 2015 || month < 1 || month > 12 || day < 1) {
			throw new IllegalArgumentException("date");
		}
		java.util.Calendar c = java.util.Calendar.getInstance(
				TimeZone.getTimeZone("UTC"));
		c.clear();
		c.setLenient(false);
		c.set(year, month - 1, day, 0, 0, 0);
		try {
			return c.getTimeInMillis();
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("date");
		}
	}

	@StringRes
	static int stateLabel(EthWallet.HistoryRow row) {
		switch (row.direction) {
			case GAP:
				return R.string.eth_history_gap;
			case IN:
				if (row.provisional) return R.string.eth_wux_received_looking_up;
				return row.confirming ? R.string.eth_history_receiving
						: R.string.eth_history_received;
			case OUT_OTHER:
				return R.string.eth_history_out_other;
			default:
				break;
		}
		EthJournal.State s = row.state;
		if (s == null) return R.string.eth_state_unclear;
		if (s.unmined() && row.stuck) return R.string.eth_state_stuck;
		switch (s) {
			case SIGNED:
				return R.string.eth_state_signed;
			case SENT:
				return R.string.eth_state_pending;
			case POSSIBLY_SENT:
				return R.string.eth_state_possibly_sent;
			case NOT_SENT:
				return R.string.eth_state_not_sent;
			case INCLUDED:
				return row.outcome == EthJournal.Outcome.UNCLEAR
						? R.string.eth_state_unclear : R.string.eth_state_included;
			case CONFIRMED:
				return row.outcome == EthJournal.Outcome.UNCLEAR
						? R.string.eth_state_unclear : R.string.eth_state_confirmed;
			case FINAL:
				return row.outcome == EthJournal.Outcome.UNCLEAR
						? R.string.eth_state_unclear : R.string.eth_state_final;
			case FAILED_ONCHAIN:
				return R.string.eth_state_failed;
			case REPLACED:
				return R.string.eth_state_replaced;
			case DROPPED:
				return R.string.eth_state_dropped;
			default:
				return R.string.eth_state_unclear;
		}
	}

	static String fiatLine(@Nullable EthPrice.Rates rates,
			WalletBalanceCache.Asset asset, @Nullable BigInteger atomic,
			String currency) {
		BigDecimal value = rates == null || atomic == null ? null
				: rates.fiatValue(asset, atomic, currency);
		if (value == null) {
			return "\u2248 " + FiatDisplay.UNAVAILABLE_VALUE + " " + currency;
		}
		return "\u2248 " + BtcAmountText.symbolFor(currency)
				+ value.toPlainString() + "  " + currency;
	}

	static boolean warns(EthWallet.HistoryRow row) {
		EthJournal.State s = row.state;
		if (row.direction == EthWallet.HistoryRow.Direction.GAP) return true;
		if (row.direction == EthWallet.HistoryRow.Direction.OUT_OTHER) {
			return true;
		}
		if (s == null) return false;
		return row.stuck || s == EthJournal.State.POSSIBLY_SENT
				|| s == EthJournal.State.NOT_SENT
				|| s == EthJournal.State.FAILED_ONCHAIN
				|| s == EthJournal.State.DROPPED
				|| row.outcome == EthJournal.Outcome.UNCLEAR;
	}

	static boolean hasUnminedSends(@Nullable List<EthWallet.HistoryRow> rows) {
		if (rows == null) return false;
		for (EthWallet.HistoryRow r : rows) {
			if (r.direction == EthWallet.HistoryRow.Direction.OUT
					&& r.state != null && r.state.unmined()) {
				return true;
			}
		}
		return false;
	}

	@StringRes
	static int warningText(EthSendPlan.Warning w) {
		switch (w) {
			case FEE_SOURCES_DISAGREE:
				return R.string.eth_warning_fee_disagree;
			case CONTRACT_DESTINATION:
				return R.string.eth_warning_contract;
			case NO_CHECKSUM:
				return R.string.eth_warning_no_checksum;
			case HIGH_FEE_RATIO:
				return R.string.eth_warning_high_fee;
			case PREVIOUS_PENDING:
				return R.string.eth_warning_previous_pending;
			case LOOKALIKE_CONFIRMED:
				return R.string.eth_warning_lookalike;
			default:
				return R.string.eth_error_generic;
		}
	}

	@StringRes
	static int purposeTitle(EthSendPlan.Purpose p) {
		switch (p) {
			case SPEED_UP:
				return R.string.eth_review_speed_up;
			case CANCEL:
				return R.string.eth_review_cancel;
			default:
				return R.string.eth_review_title;
		}
	}
}
