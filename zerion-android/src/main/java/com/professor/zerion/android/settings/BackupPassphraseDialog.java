package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.backup.BackupPassphrase;
import com.professor.zerion.android.login.AccountPasswordPolicy;
import com.professor.zerion.android.login.StrengthMeter;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.zerionproject.core.api.crypto.PasswordStrengthEstimator;

import java.util.Arrays;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class BackupPassphraseDialog {

	interface Listener {
		void chosen(char[] passphrase);
	}

	private BackupPassphraseDialog() {
	}

	static Dialog create(Context ctx, PasswordStrengthEstimator estimator,
			Listener listener) {
		BackupFullScreen screen = BackupFullScreen.create(ctx,
				R.layout.dialog_sy_backup_passphrase);
		Dialog dialog = screen.dialog;
		TextInputLayout passLayout =
				screen.content.findViewById(R.id.sy_passphrase_layout);
		TextInputLayout confirmLayout = screen.content
				.findViewById(R.id.sy_passphrase_confirm_layout);
		EditText pass = screen.content.findViewById(R.id.sy_passphrase_input);
		EditText confirm =
				screen.content.findViewById(R.id.sy_passphrase_confirm_input);
		StrengthMeter meter =
				screen.content.findViewById(R.id.sy_passphrase_strength);
		meter.setStrength(0);
		pass.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				passLayout.setError(null);
				char[] typed = peekChars(pass);
				try {
					meter.setStrength(BackupPassphrase.strength(estimator,
							typed));
				} finally {
					Arrays.fill(typed, '\0');
				}
			}
		});
		confirm.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				confirmLayout.setError(null);
			}
		});
		screen.content.findViewById(R.id.sy_passphrase_back)
				.setOnClickListener(v -> dialog.dismiss());
		screen.content.findViewById(R.id.sy_passphrase_export)
				.setOnClickListener(x -> {
					char[] p1 = peekChars(pass);
					char[] p2 = peekChars(confirm);
					try {
						if (p1.length < 1) {
							passLayout.setError(ctx.getString(
									R.string.backup_password_empty));
						} else if (!BackupPassphrase.acceptable(estimator,
								p1)) {
							passLayout.setError(ctx.getString(
									R.string.sy_backup_passphrase_weak));
						} else if (!AccountPasswordPolicy.sameNormalForm(p1,
								p2)) {
							confirmLayout.setError(ctx.getString(
									R.string.backup_passwords_mismatch));
						} else {
							pass.getText().clear();
							confirm.getText().clear();
							listener.chosen(p1.clone());
							dialog.dismiss();
						}
					} finally {
						Arrays.fill(p1, '\0');
						Arrays.fill(p2, '\0');
					}
				});
		dialog.setOnDismissListener(d -> {
			pass.getText().clear();
			confirm.getText().clear();
		});
		return dialog;
	}

	private static char[] peekChars(EditText field) {
		Editable e = field.getText();
		char[] out = new char[e.length()];
		e.getChars(0, e.length(), out, 0);
		return out;
	}
}
