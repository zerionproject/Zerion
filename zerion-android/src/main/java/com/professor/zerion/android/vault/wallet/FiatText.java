package com.professor.zerion.android.vault.wallet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigDecimal;
import java.math.RoundingMode;

import javax.annotation.Nullable;

@NotNullByDefault
public final class FiatText {

	public static final int DECIMALS = 2;
	public static final String ABOUT = "≈ ";

	private static final int GROUP = 3;
	private static final int MAX_TYPED = 64;

	private FiatText() {
	}

	public static String amount(BigDecimal value, String currency) {
		return number(value) + " " + currency;
	}

	public static String about(BigDecimal value, String currency) {
		return ABOUT + amount(value, currency);
	}

	public static String amount(double value, String currency) {
		return amount(decimal(value), currency);
	}

	public static String about(double value, String currency) {
		return about(decimal(value), currency);
	}

	public static String number(BigDecimal value) {
		String plain = floor(value).toPlainString();
		int whole = plain.length() - DECIMALS - 1;
		StringBuilder out = new StringBuilder(plain.length() + whole / GROUP);
		for (int i = 0; i < whole; i++) {
			if (i > 0 && (whole - i) % GROUP == 0) out.append(',');
			out.append(plain.charAt(i));
		}
		return out.append(plain, whole, plain.length()).toString();
	}

	@Nullable
	public static String typed(String text) {
		String t = text.trim();
		if (t.isEmpty() || t.length() > MAX_TYPED) return null;
		StringBuilder plain = new StringBuilder(t.length());
		int mark = -1;
		for (int i = 0; i < t.length(); i++) {
			char c = t.charAt(i);
			if (c >= '0' && c <= '9') {
				plain.append(c);
			} else if ((c == '.' || c == ',') && mark < 0) {
				mark = i;
				plain.append('.');
			} else {
				return null;
			}
		}
		if (mark >= 0 && t.length() - 1 - mark > DECIMALS) return null;
		return plain.toString();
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
