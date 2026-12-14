package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.StringRes;

import com.google.android.material.textfield.TextInputEditText;
import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class WalletCreateScreen {

	final Dialog dialog;
	final TextInputEditText name;
	final TextInputEditText password;
	final TextInputEditText confirm;
	final View create;

	private WalletCreateScreen(VaultSecureScreen screen) {
		dialog = screen.dialog;
		name = screen.find(R.id.vt_create_name);
		password = screen.find(R.id.vt_create_password);
		confirm = screen.find(R.id.vt_create_confirm);
		create = screen.find(R.id.vt_create_confirm_button);
	}

	static WalletCreateScreen open(Context ctx, @StringRes int coin,
			@StringRes int info) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_wallet_create);
		((TextView) screen.find(R.id.vt_create_coin)).setText(coin);
		((TextView) screen.find(R.id.vt_create_info)).setText(info);
		WalletCreateScreen made = new WalletCreateScreen(screen);
		screen.find(R.id.vt_create_back).setOnClickListener(
				v -> made.dialog.cancel());
		made.dialog.setOnCancelListener(d -> made.clear());
		return made;
	}

	private void clear() {
		if (password.getText() != null) password.getText().clear();
		if (confirm.getText() != null) confirm.getText().clear();
	}
}
