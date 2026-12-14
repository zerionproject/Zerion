package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.text.Editable;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.util.PasswordGenerator;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.security.SecureRandom;
import java.util.Arrays;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class AddPasswordScreen {

	interface Host {
		void save(String title, String username, String password, String url,
				String notes);

		void copy(String label, String text, int confirmation);
	}

	static final int MAX_TITLE_LENGTH = 100;

	private AddPasswordScreen() {
	}

	static Dialog create(Context ctx, Host host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_add_password);
		Dialog dialog = screen.dialog;
		TextInputLayout titleLayout = screen.find(R.id.title_layout);
		TextInputLayout usernameLayout = screen.find(R.id.username_layout);
		TextInputLayout passwordLayout = screen.find(R.id.password_layout);
		TextInputEditText titleInput = screen.find(R.id.title_input);
		TextInputEditText usernameInput = screen.find(R.id.username_input);
		TextInputEditText passwordInput = screen.find(R.id.password_input);
		TextInputEditText urlInput = screen.find(R.id.url_input);
		TextInputEditText notesInput = screen.find(R.id.notes_input);
		TextView lengthLabel = screen.find(R.id.vt_generator_length);
		Slider slider = screen.find(R.id.vt_generator_slider);
		MaterialButton letters = screen.find(R.id.vt_generator_letters);
		MaterialButton numbers = screen.find(R.id.vt_generator_numbers);
		MaterialButton symbols = screen.find(R.id.vt_generator_symbols);
		MaterialButton[] classes = {letters, numbers, symbols};

		slider.setValueFrom(PasswordGenerator.MIN_LENGTH);
		slider.setValueTo(PasswordGenerator.MAX_LENGTH);
		slider.setValue(PasswordGenerator.DEFAULT_LENGTH);
		for (MaterialButton c : classes) c.setChecked(true);

		Runnable showLength = () -> lengthLabel.setText(
				ctx.getResources().getQuantityString(
						R.plurals.vt_generator_chars,
						Math.round(slider.getValue()),
						Math.round(slider.getValue())));
		Runnable generate = () -> {
			char[] made = PasswordGenerator.generate(new SecureRandom(),
					Math.round(slider.getValue()), letters.isChecked(),
					numbers.isChecked(), symbols.isChecked());
			passwordInput.setText(made, 0, made.length);
			Arrays.fill(made, '\0');
			passwordLayout.setError(null);
		};
		showLength.run();
		slider.addOnChangeListener((s, value, fromUser) -> {
			showLength.run();
			if (fromUser) generate.run();
		});
		for (MaterialButton c : classes) {
			c.setOnClickListener(v -> {
				if (!letters.isChecked() && !numbers.isChecked()
						&& !symbols.isChecked()) {
					c.setChecked(true);
					return;
				}
				generate.run();
			});
		}
		screen.find(R.id.generate_password_button).setOnClickListener(
				v -> generate.run());

		usernameLayout.setEndIconOnClickListener(v -> {
			String username = text(usernameInput).trim();
			if (!username.isEmpty()) {
				host.copy("Username", username,
						R.string.vault_password_username_copied);
			}
		});
		screen.find(R.id.vt_password_copy).setOnClickListener(v -> {
			String password = text(passwordInput);
			if (!password.isEmpty()) {
				host.copy("Password", password, R.string.vault_password_copied);
			}
		});

		screen.find(R.id.vt_password_close).setOnClickListener(
				v -> dialog.dismiss());
		screen.find(R.id.vt_password_save).setOnClickListener(v -> {
			String title = oneLine(titleInput);
			String password = text(passwordInput);
			titleLayout.setError(null);
			passwordLayout.setError(null);
			int titleError = titleProblem(title);
			if (titleError != 0) {
				titleLayout.setError(ctx.getString(titleError));
				titleInput.requestFocus();
				return;
			}
			if (password.isEmpty()) {
				passwordLayout.setError(ctx.getString(
						R.string.vault_password_required));
				passwordInput.requestFocus();
				return;
			}
			host.save(title, oneLine(usernameInput), password,
					oneLine(urlInput), text(notesInput));
			dialog.dismiss();
		});
		dialog.setOnDismissListener(d -> {
			clear(passwordInput);
			clear(notesInput);
			clear(usernameInput);
			clear(urlInput);
			clear(titleInput);
		});
		return dialog;
	}

	static int titleProblem(String title) {
		if (title.trim().isEmpty()) {
			return R.string.vault_password_title_required;
		}
		if (title.length() > MAX_TITLE_LENGTH) {
			return R.string.vault_password_title_too_long;
		}
		return 0;
	}

	private static String text(EditText field) {
		Editable e = field.getText();
		return e == null ? "" : e.toString();
	}

	private static String oneLine(EditText field) {
		return text(field).replace("\n", " ").trim();
	}

	private static void clear(EditText field) {
		Editable e = field.getText();
		if (e != null) e.clear();
	}
}
