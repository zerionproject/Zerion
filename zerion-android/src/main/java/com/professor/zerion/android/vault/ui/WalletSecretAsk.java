package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.Nullable;

@NotNullByDefault
final class WalletSecretAsk {

	private boolean asked;
	private boolean section;
	@Nullable
	private String wallet;

	void section() {
		asked = true;
		section = true;
		wallet = null;
	}

	void wallet(@Nullable String walletName) {
		asked = true;
		section = false;
		wallet = walletName;
	}

	void both(@Nullable String walletName) {
		asked = true;
		section = true;
		wallet = walletName;
	}

	void forget() {
		asked = false;
		section = false;
		wallet = null;
	}

	@Nullable
	String wrong(Context ctx, WalletCoin coin, boolean pin,
			boolean throttled) {
		return wrong(ctx, coin, pin, throttled, false);
	}

	@Nullable
	String wrong(Context ctx, WalletCoin coin, boolean pin,
			boolean throttled, boolean walletThrottled) {
		return wrong(ctx, coin, pin, throttled, walletThrottled, true);
	}

	@Nullable
	String wrongUnnamed(Context ctx, WalletCoin coin, boolean pin,
			boolean throttled, boolean walletThrottled) {
		return wrong(ctx, coin, pin, throttled, walletThrottled, false);
	}

	@Nullable
	private String wrong(Context ctx, WalletCoin coin, boolean pin,
			boolean throttled, boolean walletThrottled, boolean named) {
		boolean was = asked;
		boolean bySection = section;
		String name = wallet;
		forget();
		if (!was) return null;
		if (!bySection) {
			return WalletSecretText.walletWrong(ctx, named ? name : null,
					walletThrottled);
		}
		if (throttled) return ctx.getString(R.string.wallet_auth_too_many);
		if (name == null) return WalletSecretText.sectionWrong(ctx, coin, pin);
		if (walletThrottled) {
			return ctx.getString(R.string.wallet_auth_too_many);
		}
		return WalletSecretText.bothWrong(ctx, coin, pin,
				named ? name : null);
	}
}
