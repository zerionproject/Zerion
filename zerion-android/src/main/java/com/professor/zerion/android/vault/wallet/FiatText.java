package com.professor.zerion.android.vault.wallet;

import com.professor.zerion.android.vault.wallet.btc.FiatDisplay;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Locale;

@NotNullByDefault
public final class FiatText {

	public static final int DECIMALS = 2;
	public static final String ABOUT = "≈ ";

	private FiatText() {
	}

	public static String amount(BigDecimal value, String currency) {
		return amount(value, currency, Locale.getDefault());
	}

	public static String amount(BigDecimal value, String currency,
			Locale locale) {
		return number(value, locale) + " " + currency;
	}

	public static String about(BigDecimal value, String currency) {
		return about(value, currency, Locale.getDefault());
	}

	public static String about(BigDecimal value, String currency,
			Locale locale) {
		return ABOUT + amount(value, currency, locale);
	}

	public static String amount(double value, String currency) {
		return amount(decimal(value), currency);
	}

	public static String about(double value, String currency) {
		return about(decimal(value), currency);
	}

	public static String unknown(String currency) {
		return ABOUT + FiatDisplay.UNAVAILABLE_VALUE + " " + currency;
	}

	public static String number(BigDecimal value, Locale locale) {
		NumberFormat f = NumberFormat.getNumberInstance(locale);
		f.setGroupingUsed(true);
		f.setMinimumFractionDigits(DECIMALS);
		f.setMaximumFractionDigits(DECIMALS);
		f.setRoundingMode(RoundingMode.DOWN);
		return f.format(floor(value));
	}

	public static BigDecimal floor(BigDecimal value) {
		BigDecimal v = value.signum() < 0 ? BigDecimal.ZERO : value;
		return v.setScale(DECIMALS, RoundingMode.DOWN);
	}

	private static BigDecimal decimal(double value) {
		if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0) {
			return BigDecimal.ZERO;
		}
		return BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
	}
}
