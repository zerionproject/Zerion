package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.wallet.FiatText;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigDecimal;

import javax.annotation.Nullable;

@NotNullByDefault
public final class FiatDisplay {

	public static final String UNAVAILABLE_VALUE = "—";

	private FiatDisplay() {
	}

	public static boolean hasPrice(@Nullable BtcPrice.Rates rates,
			String currency) {
		return rates != null && rates.get(currency) > 0;
	}

	public static String line(long sat, String currency, String symbol,
			@Nullable BtcPrice.Rates rates) {
		if (sat < 0 || !hasPrice(rates, currency)) {
			return FiatText.unknown(currency);
		}
		return FiatText.about(BigDecimal.valueOf(sat).movePointLeft(8)
				.multiply(BigDecimal.valueOf(rates.get(currency))), currency);
	}

	public static boolean isStale(long fetchedAtMillis, long nowMillis,
			long maxAgeMillis) {
		return fetchedAtMillis <= 0 || nowMillis - fetchedAtMillis > maxAgeMillis;
	}
}
