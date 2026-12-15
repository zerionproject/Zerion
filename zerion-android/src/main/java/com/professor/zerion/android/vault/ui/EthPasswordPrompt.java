package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.text.InputType;
import android.widget.LinearLayout;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthPasswordPrompt {

	interface Use {
		void use(char[] secret);
	}

	private EthPasswordPrompt() {
	}

	static int inputType(boolean pin) {
		return pin ? InputType.TYPE_CLASS_NUMBER
				| InputType.TYPE_NUMBER_VARIATION_PASSWORD
				: InputType.TYPE_CLASS_TEXT
				| InputType.TYPE_TEXT_VARIATION_PASSWORD;
	}

	static AlertDialog create(Context ctx, @StringRes int title,
			@StringRes int body, @StringRes int hint, boolean pin,
			@StringRes int ok, Use use) {
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		float density = ctx.getResources().getDisplayMetrics().density;
		int p = Math.round(20 * density);
		box.setPadding(p, Math.round(8 * density), p, 0);
		TextInputLayout til = new TextInputLayout(ctx);
		TextInputEditText input = new TextInputEditText(til.getContext());
		input.setHint(hint);
		input.setSaveEnabled(false);
		input.setInputType(inputType(pin));
		til.addView(input);
		box.addView(til);
		SecureAlertDialogBuilder b = new SecureAlertDialogBuilder(ctx);
		b.protectSecrets();
		b.setTitle(title);
		if (body != 0) b.setMessage(body);
		AlertDialog dlg = b.setView(box)
				.setPositiveButton(ok, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(x -> {
					char[] s = EthSendReviewDialog.chars(input);
					if (s.length == 0) {
						til.setError(ctx.getString(
								R.string.vault_password_required));
						return;
					}
					dlg.dismiss();
					use.use(s);
				}));
		dlg.setOnDismissListener(d -> {
			if (input.getText() != null) input.getText().clear();
		});
		return dlg;
	}
}
