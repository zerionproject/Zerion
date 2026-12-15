package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class WalletChooserScreen {

	static final String COIN_BITCOIN = "bitcoin";
	static final String COIN_MONERO = "monero";
	static final String COIN_ETHEREUM = "ethereum";

	interface Host {
		void chosen(String coin, boolean restore);
	}

	private WalletChooserScreen() {
	}

	@StringRes
	static int moneroAbout(@Nullable Boolean overTor) {
		if (overTor == null) return R.string.vt_chooser_monero_about;
		return overTor ? R.string.vt_chooser_monero_about_tor
				: R.string.vt_chooser_monero_about_direct;
	}

	static Dialog create(Context ctx, String preselected, boolean firstWallet,
			@Nullable Boolean moneroOverTor, Host host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_wallet_chooser);
		Dialog dialog = screen.dialog;
		((TextView) screen.find(R.id.vt_chooser_title)).setText(firstWallet
				? R.string.wallet_empty : R.string.wallet_add);
		((TextView) screen.find(R.id.vt_chooser_bitcoin_about))
				.setText(R.string.vt_chooser_bitcoin_about);
		((TextView) screen.find(R.id.vt_chooser_monero_about))
				.setText(moneroAbout(moneroOverTor));
		View bitcoin = screen.find(R.id.vt_chooser_bitcoin);
		View monero = screen.find(R.id.vt_chooser_monero);
		View ethereum = screen.find(R.id.vt_chooser_ethereum);
		RadioButton bitcoinRadio = screen.find(R.id.vt_chooser_bitcoin_radio);
		RadioButton moneroRadio = screen.find(R.id.vt_chooser_monero_radio);
		RadioButton ethereumRadio = screen.find(R.id.vt_chooser_ethereum_radio);
		String[] coin = {COIN_MONERO.equals(preselected) ? COIN_MONERO
				: COIN_ETHEREUM.equals(preselected) ? COIN_ETHEREUM
				: COIN_BITCOIN};
		Runnable show = () -> {
			boolean btc = COIN_BITCOIN.equals(coin[0]);
			boolean xmr = COIN_MONERO.equals(coin[0]);
			boolean eth = COIN_ETHEREUM.equals(coin[0]);
			bitcoin.setSelected(btc);
			monero.setSelected(xmr);
			ethereum.setSelected(eth);
			bitcoinRadio.setChecked(btc);
			moneroRadio.setChecked(xmr);
			ethereumRadio.setChecked(eth);
		};
		asRadio(bitcoin, bitcoinRadio);
		asRadio(monero, moneroRadio);
		asRadio(ethereum, ethereumRadio);
		bitcoin.setOnClickListener(v -> {
			coin[0] = COIN_BITCOIN;
			show.run();
		});
		monero.setOnClickListener(v -> {
			coin[0] = COIN_MONERO;
			show.run();
		});
		ethereum.setOnClickListener(v -> {
			coin[0] = COIN_ETHEREUM;
			show.run();
		});
		show.run();
		screen.find(R.id.vt_chooser_back).setOnClickListener(
				v -> dialog.dismiss());
		screen.find(R.id.vt_chooser_create).setOnClickListener(v -> {
			dialog.dismiss();
			host.chosen(coin[0], false);
		});
		screen.find(R.id.vt_chooser_import).setOnClickListener(v -> {
			dialog.dismiss();
			host.chosen(coin[0], true);
		});
		return dialog;
	}

	private static void asRadio(View card, RadioButton radio) {
		ViewCompat.setAccessibilityDelegate(card,
				new androidx.core.view.AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(View host,
							AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						info.setClassName(RadioButton.class.getName());
						info.setCheckable(true);
						info.setChecked(radio.isChecked());
					}
				});
	}
}
