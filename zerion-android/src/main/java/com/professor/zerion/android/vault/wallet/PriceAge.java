package com.professor.zerion.android.vault.wallet;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
public final class PriceAge {

	public static final long SEND_MAX_AGE_MS = 20L * 60L * 1000L;

	private static final PriceAge NONE = new PriceAge(null, 0);

	@Nullable
	private final Object rates;
	private final long at;

	private PriceAge(@Nullable Object rates, long at) {
		this.rates = rates;
		this.at = at;
	}

	public static PriceAge none() {
		return NONE;
	}

	public static PriceAge of(Object rates, long at) {
		return new PriceAge(rates, at);
	}

	public long at(@Nullable Object shown) {
		return shown != null && shown == rates ? at : 0;
	}

	public static boolean fresh(long at, long now) {
		return at > 0 && now >= at && now - at <= SEND_MAX_AGE_MS;
	}

	@Nullable
	public static <T> T forSend(boolean shown, @Nullable T rates, long at,
			long now) {
		return shown && rates != null && fresh(at, now) ? rates : null;
	}
}
