package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;

import androidx.annotation.StringRes;

import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.Arrays;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthPasswordPrompt {

	interface Use {
		void use(char[] secret);
	}

	private EthPasswordPrompt() {
	}

	static int inputType(boolean pin) {
		return WalletPasswordScreen.inputType(pin);
	}

	static Dialog create(Context ctx, @StringRes int title,
			@StringRes int body, @StringRes int hint, boolean pin,
			@StringRes int ok, Use use) {
		boolean section = hint == R.string.eth_section_credential_hint;
		return WalletPasswordScreen.open(ctx)
				.pill(ctx.getString(R.string.eth_asset_name))
				.title(ctx.getString(title))
				.subtitle(body == 0 ? "" : ctx.getString(body))
				.label(hint)
				.hint(hint)
				.pin(pin)
				.emptyError(section ? R.string.uw_section_empty
						: R.string.uw_password_empty)
				.button(ok)
				.closeOnSubmit()
				.onSubmit(entry -> {
					if (entry.current != null) {
						Arrays.fill(entry.current, '\0');
					}
					use.use(entry.password);
				})
				.dialog;
	}
}
