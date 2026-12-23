package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.Arrays;

import javax.annotation.Nullable;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class WalletPasswordScreen {

	static final String TYPE_PIN = "PIN";
	static final String TYPE_PASSWORD = "PASSWORD";
	static final int MIN_PIN = 4;
	static final int MIN_PASSWORD = 6;

	static final class Entry {

		final char[] password;
		@Nullable
		final char[] current;
		final String extra;
		final boolean pin;

		Entry(char[] password, @Nullable char[] current, String extra,
				boolean pin) {
			this.password = password;
			this.current = current;
			this.extra = extra;
			this.pin = pin;
		}

		String type() {
			return pin ? TYPE_PIN : TYPE_PASSWORD;
		}

		void wipe() {
			Arrays.fill(password, '\0');
			if (current != null) Arrays.fill(current, '\0');
		}
	}

	interface Submit {
		void submit(Entry entry);
	}

	final Dialog dialog;
	private final Context context;
	private final TextView pill;
	private final ImageView icon;
	private final TextView title;
	private final TextView subtitle;
	private final MaterialButtonToggleGroup typeGroup;
	private final TextView label;
	private final TextInputLayout extraLayout;
	private final EditText extra;
	private final MaterialButton link;
	private final TextInputLayout currentLayout;
	private final EditText current;
	private final TextInputLayout fieldLayout;
	private final EditText field;
	private final TextInputLayout confirmLayout;
	private final EditText confirm;
	private final TextView note;
	private final View progress;
	private final MaterialButton primary;
	private boolean pin;
	private boolean newCredential;
	private boolean extraRequired;
	private boolean closeOnSubmit;
	private CharSequence emptyError;
	@Nullable
	private CharSequence currentEmptyError;
	@Nullable
	private Submit submit;
	@Nullable
	private Runnable close;

	private WalletPasswordScreen(VaultSecureScreen screen) {
		dialog = screen.dialog;
		context = screen.root.getContext();
		pill = screen.find(R.id.uw_pw_pill);
		icon = screen.find(R.id.uw_pw_icon);
		title = screen.find(R.id.uw_pw_title);
		subtitle = screen.find(R.id.uw_pw_subtitle);
		typeGroup = screen.find(R.id.uw_pw_type);
		label = screen.find(R.id.uw_pw_label);
		extraLayout = screen.find(R.id.uw_pw_extra_layout);
		extra = screen.find(R.id.uw_pw_extra);
		link = screen.find(R.id.uw_pw_link);
		currentLayout = screen.find(R.id.uw_pw_current_layout);
		current = screen.find(R.id.uw_pw_current);
		fieldLayout = screen.find(R.id.uw_pw_field_layout);
		field = screen.find(R.id.uw_pw_field);
		confirmLayout = screen.find(R.id.uw_pw_confirm_layout);
		confirm = screen.find(R.id.uw_pw_confirm);
		note = screen.find(R.id.uw_pw_note);
		progress = screen.find(R.id.uw_pw_progress);
		primary = screen.find(R.id.uw_pw_primary);
		screen.find(R.id.uw_pw_back).setOnClickListener(v -> dialog.cancel());
		dialog.setOnCancelListener(d -> {
			clearFields();
			if (close != null) close.run();
		});
		primary.setOnClickListener(v -> onPrimary());
		field.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE
					&& confirmLayout.getVisibility() != View.VISIBLE) {
				onPrimary();
				return true;
			}
			return false;
		});
		confirm.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE) {
				onPrimary();
				return true;
			}
			return false;
		});
		typeGroup.addOnButtonCheckedListener((group, id, checked) -> {
			if (checked) applyPin(id == R.id.uw_pw_type_pin);
		});
		primary.setText(R.string.uw_unlock);
		emptyError = context.getString(R.string.uw_password_empty);
	}

	static WalletPasswordScreen open(Context ctx) {
		return new WalletPasswordScreen(VaultSecureScreen.open(ctx,
				R.layout.uw_screen_wallet_password));
	}

	static WalletPasswordScreen forWallet(Context ctx,
			WalletCoin coin, @Nullable String walletName,
			CharSequence title, CharSequence subtitle, @StringRes int button) {
		String named = WalletSecretText.wallet(ctx, walletName);
		return open(ctx)
				.pill(WalletSecretText.coin(ctx, coin))
				.icon(R.drawable.ic_wallet_24dp)
				.title(title)
				.subtitle(subtitle)
				.label(named)
				.hint(named)
				.note(WalletSecretText.walletHelper(ctx, coin))
				.emptyError(WalletSecretText.walletEmpty(ctx, walletName))
				.button(button);
	}

	static WalletPasswordScreen forSection(Context ctx,
			WalletCoin coin,
			boolean pin, CharSequence title, CharSequence subtitle,
			@StringRes int button) {
		WalletSecretText.Kind kind = WalletSecretText.kind(pin);
		String named = WalletSecretText.section(ctx, coin, kind);
		return open(ctx)
				.pill(WalletSecretText.coin(ctx, coin))
				.title(title)
				.subtitle(subtitle)
				.label(named)
				.hint(named)
				.note(WalletSecretText.sectionHelper(ctx, coin))
				.pin(pin)
				.emptyError(WalletSecretText.sectionEmpty(ctx, coin, kind))
				.button(button);
	}

	WalletPasswordScreen pill(CharSequence text) {
		pill.setText(text);
		return this;
	}

	WalletPasswordScreen icon(@DrawableRes int res) {
		icon.setImageResource(res);
		return this;
	}

	WalletPasswordScreen title(CharSequence text) {
		title.setText(text);
		return this;
	}

	WalletPasswordScreen subtitle(CharSequence text) {
		subtitle.setText(text);
		subtitle.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
		return this;
	}

	WalletPasswordScreen label(@StringRes int res) {
		label.setText(res);
		return this;
	}

	WalletPasswordScreen label(CharSequence text) {
		label.setText(text);
		return this;
	}

	WalletPasswordScreen hint(@StringRes int res) {
		fieldLayout.setHint(context.getString(res));
		return this;
	}

	WalletPasswordScreen hint(CharSequence text) {
		fieldLayout.setHint(text);
		return this;
	}

	WalletPasswordScreen note(CharSequence text) {
		note.setText(text);
		note.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
		return this;
	}

	WalletPasswordScreen button(@StringRes int res) {
		primary.setText(res);
		return this;
	}

	WalletPasswordScreen emptyError(@StringRes int res) {
		emptyError = context.getString(res);
		return this;
	}

	WalletPasswordScreen emptyError(CharSequence text) {
		emptyError = text;
		return this;
	}

	WalletPasswordScreen pin(boolean usePin) {
		applyPin(usePin);
		return this;
	}

	WalletPasswordScreen newCredential(boolean pinFirst) {
		newCredential = true;
		typeGroup.setVisibility(View.VISIBLE);
		confirmLayout.setVisibility(View.VISIBLE);
		typeGroup.check(pinFirst ? R.id.uw_pw_type_pin
				: R.id.uw_pw_type_password);
		applyPin(pinFirst);
		return this;
	}

	WalletPasswordScreen newPassword() {
		newCredential = true;
		typeGroup.setVisibility(View.GONE);
		confirmLayout.setVisibility(View.VISIBLE);
		applyPin(false);
		return this;
	}

	WalletPasswordScreen askCurrent(@StringRes int hint, boolean pinInput) {
		return askCurrent(context.getString(hint), null, pinInput);
	}

	WalletPasswordScreen askCurrent(CharSequence hint,
			@Nullable CharSequence empty, boolean pinInput) {
		currentLayout.setHint(hint);
		currentEmptyError = empty;
		current.setInputType(inputType(pinInput));
		currentLayout.setVisibility(View.VISIBLE);
		return this;
	}

	WalletPasswordScreen extraField(@StringRes int hint, int inputType,
			String initial, boolean required) {
		extraLayout.setHint(context.getString(hint));
		extra.setInputType(inputType);
		extra.setText(initial);
		extraLayout.setVisibility(View.VISIBLE);
		extraRequired = required;
		return this;
	}

	WalletPasswordScreen link(@StringRes int text, Runnable action) {
		link.setText(text);
		link.setVisibility(View.VISIBLE);
		link.setOnClickListener(v -> action.run());
		return this;
	}

	WalletPasswordScreen guardConfirm() {
		VaultSecureScreen.guarded(primary);
		return this;
	}

	WalletPasswordScreen closeOnSubmit() {
		closeOnSubmit = true;
		return this;
	}

	WalletPasswordScreen onSubmit(Submit s) {
		submit = s;
		return this;
	}

	WalletPasswordScreen onClose(Runnable r) {
		close = r;
		return this;
	}

	EditText extra() {
		return extra;
	}

	boolean usesPin() {
		return pin;
	}

	boolean isShowing() {
		return dialog.isShowing();
	}

	WalletPasswordScreen show() {
		dialog.show();
		field.requestFocus();
		return this;
	}

	void dismiss() {
		clearFields();
		if (dialog.isShowing()) dialog.dismiss();
	}

	void busy(boolean on) {
		progress.setVisibility(on ? View.VISIBLE : View.GONE);
		primary.setEnabled(!on);
		field.setEnabled(!on);
		confirm.setEnabled(!on);
		current.setEnabled(!on);
		extra.setEnabled(!on);
	}

	void error(CharSequence message) {
		busy(false);
		fieldLayout.setError(message);
		field.requestFocus();
	}

	private void applyPin(boolean usePin) {
		pin = usePin;
		int type = inputType(usePin);
		field.setInputType(type);
		confirm.setInputType(type);
		if (newCredential) {
			fieldLayout.setHint(context.getString(usePin
					? R.string.uw_new_pin_hint : R.string.uw_new_password_hint));
		}
	}

	static int inputType(boolean pinInput) {
		return pinInput
				? InputType.TYPE_CLASS_NUMBER
						| InputType.TYPE_NUMBER_VARIATION_PASSWORD
				: InputType.TYPE_CLASS_TEXT
						| InputType.TYPE_TEXT_VARIATION_PASSWORD;
	}

	private void onPrimary() {
		if (!primary.isEnabled()) return;
		fieldLayout.setError(null);
		String extraText = extra.getText() == null ? ""
				: extra.getText().toString().trim();
		if (extraRequired && extraText.isEmpty()) {
			extraLayout.setError(context.getString(R.string.uw_field_required));
			return;
		}
		extraLayout.setError(null);
		char[] cur = null;
		if (currentLayout.getVisibility() == View.VISIBLE) {
			cur = take(current);
			if (cur.length == 0) {
				currentLayout.setError(currentEmptyError != null
						? currentEmptyError : emptyError);
				return;
			}
			currentLayout.setError(null);
		}
		char[] typed = take(field);
		if (typed.length == 0) {
			wipe(cur);
			error(emptyError);
			return;
		}
		if (newCredential) {
			char[] again = take(confirm);
			int min = pin ? MIN_PIN : MIN_PASSWORD;
			boolean shortEntry = typed.length < min;
			boolean differ = !Arrays.equals(typed, again);
			Arrays.fill(again, '\0');
			if (shortEntry || differ) {
				Arrays.fill(typed, '\0');
				wipe(cur);
				if (cur != null) current.setText("");
				error(context.getString(shortEntry
						? (pin ? R.string.uw_too_short_pin
						: R.string.uw_too_short_password)
						: R.string.uw_mismatch));
				return;
			}
		}
		Entry entry = new Entry(typed, cur, extraText, pin);
		if (submit == null) {
			entry.wipe();
			return;
		}
		if (closeOnSubmit) {
			dismiss();
		} else {
			busy(true);
		}
		submit.submit(entry);
	}

	private void clearFields() {
		clear(field);
		clear(confirm);
		clear(current);
	}

	private static void clear(EditText e) {
		Editable ed = e.getText();
		if (ed != null) ed.clear();
	}

	private static void wipe(@Nullable char[] c) {
		if (c != null) Arrays.fill(c, '\0');
	}

	static char[] take(EditText e) {
		Editable ed = e.getText();
		int n = ed == null ? 0 : ed.length();
		char[] out = new char[n];
		if (n > 0) ed.getChars(0, n, out, 0);
		if (ed != null) ed.clear();
		return out;
	}
}
