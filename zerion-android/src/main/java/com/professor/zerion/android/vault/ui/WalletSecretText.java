package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.util.DisplayNames;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class WalletSecretText {

	enum Kind {
		PIN, PASSWORD, EITHER
	}

	private WalletSecretText() {
	}

	static Kind kind(boolean pin) {
		return pin ? Kind.PIN : Kind.PASSWORD;
	}

	static String coin(Context ctx, WalletCoin coin) {
		switch (coin) {
			case XMR:
				return ctx.getString(R.string.wallet_asset_monero);
			case ETH:
				return ctx.getString(R.string.eth_asset_name);
			default:
				return ctx.getString(R.string.wallet_asset_bitcoin);
		}
	}

	static String section(Context ctx, WalletCoin coin, Kind kind) {
		String name = coin(ctx, coin);
		switch (kind) {
			case PIN:
				return ctx.getString(R.string.wpw_section_pin, name);
			case PASSWORD:
				return ctx.getString(R.string.wpw_section_password, name);
			default:
				return ctx.getString(R.string.wpw_section_either, name);
		}
	}

	static String sectionHelper(Context ctx, WalletCoin coin) {
		return ctx.getString(R.string.wpw_section_helper, coin(ctx, coin));
	}

	static String sectionEmpty(Context ctx, WalletCoin coin, Kind kind) {
		String name = coin(ctx, coin);
		switch (kind) {
			case PIN:
				return ctx.getString(R.string.wpw_section_empty_pin, name);
			case PASSWORD:
				return ctx.getString(R.string.wpw_section_empty_password,
						name);
			default:
				return ctx.getString(R.string.wpw_section_empty_either, name);
		}
	}

	static String sectionCurrent(Context ctx, WalletCoin coin, Kind kind) {
		String name = coin(ctx, coin);
		switch (kind) {
			case PIN:
				return ctx.getString(R.string.wpw_section_current_pin, name);
			case PASSWORD:
				return ctx.getString(R.string.wpw_section_current_password,
						name);
			default:
				return ctx.getString(R.string.wpw_section_current_either,
						name);
		}
	}

	static String wallet(Context ctx, @Nullable String walletName) {
		String name = shown(walletName);
		if (name.isEmpty()) {
			return ctx.getString(R.string.uw_wallet_password_label);
		}
		return ctx.getString(R.string.wpw_wallet, name);
	}

	static String walletHelper(Context ctx, WalletCoin coin) {
		return ctx.getString(R.string.wpw_wallet_helper, coin(ctx, coin));
	}

	static String walletEmpty(Context ctx, @Nullable String walletName) {
		String name = shown(walletName);
		if (name.isEmpty()) {
			return ctx.getString(R.string.uw_password_empty);
		}
		return ctx.getString(R.string.wpw_wallet_empty, name);
	}

	static String walletCurrent(Context ctx, @Nullable String walletName) {
		String name = shown(walletName);
		if (name.isEmpty()) {
			return ctx.getString(R.string.uw_current_hint);
		}
		return ctx.getString(R.string.wpw_wallet_current, name);
	}

	static String walletOf(Context ctx, WalletCoin coin,
			@Nullable String walletName) {
		String name = shown(walletName);
		if (name.isEmpty()) return wallet(ctx, walletName);
		return ctx.getString(R.string.wpw_wallet_of_coin, coin(ctx, coin),
				name);
	}

	static String sectionWrong(Context ctx, WalletCoin coin, boolean pin) {
		return ctx.getString(pin ? R.string.wpw_section_wrong_pin
				: R.string.wpw_section_wrong_password, coin(ctx, coin));
	}

	static String walletWrong(Context ctx, @Nullable String walletName,
			boolean throttled) {
		if (throttled) return ctx.getString(R.string.wallet_auth_too_many);
		return walletWrong(ctx, walletName);
	}

	static String walletWrong(Context ctx, @Nullable String walletName) {
		String name = shown(walletName);
		if (name.isEmpty()) {
			return ctx.getString(R.string.wallet_wrong_password);
		}
		return ctx.getString(R.string.wpw_wallet_wrong, name);
	}

	static String bothWrong(Context ctx, WalletCoin coin, boolean pin,
			@Nullable String walletName) {
		String name = shown(walletName);
		if (name.isEmpty()) return ctx.getString(R.string.uw_section_wrong);
		return ctx.getString(pin ? R.string.wpw_both_wrong_pin
				: R.string.wpw_both_wrong_password, coin(ctx, coin), name);
	}

	static String moneroSendBefore(Context ctx) {
		return walletHelper(ctx, WalletCoin.XMR) + "\n"
				+ ctx.getString(R.string.wpw_xmr_send_before);
	}

	static String moneroSendTyped(Context ctx, @Nullable String walletName) {
		String name = shown(walletName);
		if (name.isEmpty()) {
			return ctx.getString(R.string.wallet_xmr_send_confirm_hint);
		}
		return ctx.getString(R.string.wpw_xmr_send_typed, name);
	}

	static String moneroSendAsk(Context ctx, @Nullable String walletName) {
		String name = shown(walletName);
		String ask = name.isEmpty()
				? ctx.getString(R.string.wallet_xmr_send_authorize_hint)
				: ctx.getString(R.string.wpw_xmr_send_ask, name);
		return ask + "\n" + walletHelper(ctx, WalletCoin.XMR);
	}

	private static String shown(@Nullable String walletName) {
		String clean = DisplayNames.clean(walletName).trim();
		if (clean.isEmpty()) return "";
		return DisplayNames.isolate(clean);
	}
}
