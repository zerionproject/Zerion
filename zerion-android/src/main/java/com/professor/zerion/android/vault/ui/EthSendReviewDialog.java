package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthPoisonGuard;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthSendReviewDialog {

	private static final Pattern RETYPE = Pattern.compile("^[0-9a-fA-F]{8}$");

	interface Host {
		void authorize(char[] credential, @Nullable char[] walletPassword);

		void cancelled();
	}

	interface Clipboard {
		@Nullable
		String read();
	}

	final Dialog dialog;
	final TextInputEditText credential;
	final TextInputEditText walletPassword;
	final TextInputLayout credentialLayout;
	final TextInputLayout passwordLayout;
	final MaterialCheckBox highFee;
	final MaterialButton confirm;
	final MaterialButton edit;
	final View back;
	final LinearLayout warnings;
	@Nullable
	AlertDialog clipboardWarning;
	private boolean finished;
	@Nullable
	private char[] heldCredential;
	@Nullable
	private char[] heldPassword;

	private EthSendReviewDialog(VaultSecureScreen screen, View content) {
		dialog = screen.dialog;
		credential = content.findViewById(R.id.eth_review_credential);
		walletPassword = content.findViewById(R.id.eth_review_wallet_password);
		credentialLayout = content.findViewById(R.id.eth_til_credential);
		passwordLayout = content.findViewById(R.id.eth_til_wallet_password);
		highFee = content.findViewById(R.id.eth_review_high_fee);
		warnings = content.findViewById(R.id.eth_review_warnings);
		confirm = screen.find(R.id.vt_frame_primary);
		VaultSecureScreen.guarded(confirm);
		edit = screen.find(R.id.vt_frame_secondary);
		back = screen.find(R.id.vt_frame_back);
	}

	static EthSendReviewDialog open(Context ctx, EthSendPlan plan,
			@Nullable String walletName, boolean walletHasPassword,
			boolean credentialIsPin, @Nullable String pasted,
			Clipboard clipboard, Host host) {
		return open(ctx, plan, walletName, walletHasPassword, credentialIsPin,
				pasted, null, clipboard, host);
	}

	static EthSendReviewDialog open(Context ctx, EthSendPlan plan,
			@Nullable String walletName, boolean walletHasPassword,
			boolean credentialIsPin, @Nullable String pasted,
			@Nullable String fiatLine, Clipboard clipboard, Host host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		LayoutInflater inf = LayoutInflater.from(screen.dialog.getContext());
		View content = inf.inflate(R.layout.eth_send_review,
				(ViewGroup) screen.find(R.id.vt_frame_content), false);
		((ViewGroup) screen.find(R.id.vt_frame_content)).addView(content);
		((TextView) screen.find(R.id.vt_frame_title)).setText(
				EthText.purposeTitle(plan.purpose()));
		((TextView) screen.find(R.id.xr_frame_pill)).setText(
				R.string.eth_review_pill);
		EthSendReviewDialog made = new EthSendReviewDialog(screen, content);
		made.fill(ctx, content, plan);
		if (fiatLine != null && !fiatLine.isEmpty() && fromForm(plan)) {
			TextView about = content.findViewById(R.id.eth_review_amount_about);
			about.setText(fiatLine);
			about.setVisibility(View.VISIBLE);
		}
		String[] empty = nameSecrets(content, walletName, walletHasPassword,
				credentialIsPin);
		made.wire(ctx, plan, walletHasPassword, credentialIsPin, pasted,
				clipboard, host, empty);
		return made;
	}

	private static boolean fromForm(EthSendPlan plan) {
		return plan.purpose() == EthSendPlan.Purpose.ETH_TRANSFER
				|| plan.purpose() == EthSendPlan.Purpose.TOKEN_TRANSFER;
	}

	private void fill(Context ctx, View content, EthSendPlan plan) {
		EthSendPlan.Step step = plan.steps().get(0);
		WalletBalanceCache.Asset asset = step.token == null
				? WalletBalanceCache.Asset.ETH : step.token.asset;
		TextView kind = content.findViewById(R.id.eth_review_kind);
		TextView amount = content.findViewById(R.id.eth_review_amount);
		TextView to = content.findViewById(R.id.eth_review_to);
		TextView toLabel = content.findViewById(R.id.eth_review_to_label);
		if (plan.purpose() == EthSendPlan.Purpose.CANCEL) {
			kind.setText(R.string.eth_review_cancel_note);
			amount.setText(EthText.amount(WalletBalanceCache.Asset.ETH,
					BigInteger.ZERO));
			toLabel.setText(R.string.eth_review_to_self);
		} else if (plan.purpose() == EthSendPlan.Purpose.SPEED_UP) {
			kind.setText(R.string.eth_review_speed_up_note);
			amount.setText(EthText.amount(asset, step.amount));
		} else {
			amount.setText(EthText.amount(asset, step.amount));
		}
		to.setText(EthText.emphasised(step.counterparty));
		to.setContentDescription(EthText.grouped(step.counterparty));
		if (step.token != null) {
			content.findViewById(R.id.eth_review_token_row)
					.setVisibility(View.VISIBLE);
			((TextView) content.findViewById(R.id.eth_review_token_contract))
					.setText(ctx.getString(R.string.eth_review_token_line,
							step.token.symbol,
							EthText.grouped(step.token.contract)));
		}
		LinearLayout rows = content.findViewById(R.id.eth_review_rows);
		row(ctx, rows, R.string.eth_review_fee_expected,
				EthText.amount(WalletBalanceCache.Asset.ETH, plan.expectedFee()));
		row(ctx, rows, R.string.eth_review_fee_cap,
				EthText.amount(WalletBalanceCache.Asset.ETH, plan.feeCap()));
		if (step.token == null && plan.purpose() != EthSendPlan.Purpose.CANCEL) {
			row(ctx, rows, R.string.eth_review_most_total,
					EthText.amount(WalletBalanceCache.Asset.ETH,
							step.amount.add(plan.feeCap())));
		}
		row(ctx, rows, R.string.eth_review_nonce,
				step.tx.nonce().toString());
		LayoutInflater inf = LayoutInflater.from(ctx);
		for (EthSendPlan.Warning w : plan.warnings()) {
			TextView t = (TextView) inf.inflate(R.layout.eth_row_warning,
					warnings, false);
			t.setText(EthText.warningText(w));
			warnings.addView(t);
		}
		if (plan.warnings().contains(EthSendPlan.Warning.HIGH_FEE_RATIO)) {
			highFee.setVisibility(View.VISIBLE);
		}
	}

	private static void row(Context ctx, LinearLayout rows, int label,
			String value) {
		View r = LayoutInflater.from(ctx).inflate(R.layout.vt_row_send_status,
				rows, false);
		((TextView) r.findViewById(R.id.vt_status_label)).setText(label);
		((TextView) r.findViewById(R.id.vt_status_value)).setText(value);
		rows.addView(r);
	}

	static String[] nameSecrets(View content, @Nullable String walletName,
			boolean walletHasPassword, boolean credentialIsPin) {
		Context ctx = content.getContext();
		WalletSecretText.Kind kind = WalletSecretText.kind(credentialIsPin);
		((TextInputLayout) content.findViewById(R.id.eth_til_credential))
				.setHint(WalletSecretText.section(ctx, WalletCoin.ETH, kind));
		((TextView) content.findViewById(R.id.eth_review_credential_helper))
				.setText(WalletSecretText.sectionHelper(ctx, WalletCoin.ETH));
		if (walletHasPassword) {
			((TextInputLayout) content.findViewById(
					R.id.eth_til_wallet_password)).setHint(
					WalletSecretText.wallet(ctx, walletName));
			TextView helper = content.findViewById(
					R.id.eth_review_password_helper);
			helper.setText(WalletSecretText.walletHelper(ctx, WalletCoin.ETH));
			helper.setVisibility(View.VISIBLE);
		}
		return new String[] {
				WalletSecretText.sectionEmpty(ctx, WalletCoin.ETH, kind),
				WalletSecretText.walletEmpty(ctx, walletName)};
	}

	private void wire(Context ctx, EthSendPlan plan, boolean walletHasPassword,
			boolean credentialIsPin, @Nullable String pasted,
			Clipboard clipboard, Host host, String[] empty) {
		credential.setSaveEnabled(false);
		walletPassword.setSaveEnabled(false);
		credential.setInputType(credentialIsPin
				? InputType.TYPE_CLASS_NUMBER
				| InputType.TYPE_NUMBER_VARIATION_PASSWORD
				: InputType.TYPE_CLASS_TEXT
				| InputType.TYPE_TEXT_VARIATION_PASSWORD);
		if (walletHasPassword) passwordLayout.setVisibility(View.VISIBLE);
		boolean needsFeeConsent =
				plan.warnings().contains(EthSendPlan.Warning.HIGH_FEE_RATIO);
		highFee.setOnCheckedChangeListener((b, checked) -> {
			if (checked) highFee.setError(null);
		});
		confirm.setText(R.string.eth_review_confirm);
		edit.setText(R.string.eth_review_edit);
		dialog.setOnCancelListener(d -> {
			if (finished) return;
			finished = true;
			dropHeld();
			clear();
			host.cancelled();
		});
		edit.setOnClickListener(v -> dialog.cancel());
		back.setOnClickListener(v -> dialog.cancel());
		confirm.setOnClickListener(v -> {
			if (finished) return;
			if (needsFeeConsent && !highFee.isChecked()) {
				highFee.setError(ctx.getString(R.string.eth_review_high_fee_needed));
				highFee.requestFocus();
				return;
			}
			credentialLayout.setError(null);
			passwordLayout.setError(null);
			if (length(credential) == 0) {
				credentialLayout.setError(empty[0]);
				return;
			}
			if (walletHasPassword && length(walletPassword) == 0) {
				passwordLayout.setError(empty[1]);
				return;
			}
			char[] cred = chars(credential);
			char[] pw = walletHasPassword ? chars(walletPassword) : null;
			if (pasted != null
					&& EthPoisonGuard.clipboardChanged(pasted, clipboard.read())) {
				warnClipboard(ctx, cred, pw, host);
				return;
			}
			finished = true;
			dialog.dismiss();
			host.authorize(cred, pw);
		});
	}

	private void warnClipboard(Context ctx, char[] cred, @Nullable char[] pw,
			Host host) {
		dropHeld();
		heldCredential = cred;
		heldPassword = pw;
		AlertDialog warning = new SecureAlertDialogBuilder(ctx)
				.protectSecrets()
				.setTitle(R.string.eth_clipboard_changed_title)
				.setMessage(R.string.eth_clipboard_changed_body)
				.setPositiveButton(R.string.eth_clipboard_send_anyway, (d, w) -> {
					char[] c = heldCredential;
					char[] p = heldPassword;
					heldCredential = null;
					heldPassword = null;
					clipboardWarning = null;
					if (finished || c == null) {
						if (c != null) Arrays.fill(c, '\0');
						if (p != null) Arrays.fill(p, '\0');
						return;
					}
					finished = true;
					dialog.dismiss();
					host.authorize(c, p);
				})
				.setNegativeButton(android.R.string.cancel, (d, w) -> dropHeld())
				.create();
		warning.setOnDismissListener(d -> {
			if (clipboardWarning == warning) {
				clipboardWarning = null;
				dropHeld();
			}
		});
		clipboardWarning = warning;
		warning.show();
	}

	boolean isOpen() {
		return !finished;
	}

	void close() {
		finished = true;
		dropHeld();
		AlertDialog w = clipboardWarning;
		clipboardWarning = null;
		if (w != null && w.isShowing()) w.dismiss();
		clear();
		if (dialog.isShowing()) dialog.dismiss();
	}

	private void dropHeld() {
		if (heldCredential != null) Arrays.fill(heldCredential, '\0');
		if (heldPassword != null) Arrays.fill(heldPassword, '\0');
		heldCredential = null;
		heldPassword = null;
	}

	private void clear() {
		credential.setText("");
		walletPassword.setText("");
	}

	private static int length(EditText e) {
		Editable ed = e.getText();
		return ed == null ? 0 : ed.length();
	}

	static char[] chars(EditText e) {
		Editable ed = e.getText();
		if (ed == null) return new char[0];
		char[] out = new char[ed.length()];
		ed.getChars(0, ed.length(), out, 0);
		e.setText("");
		return out;
	}

	static AlertDialog confirmNoChecksum(Context ctx, EthAddress address,
			Runnable confirmed) {
		AlertDialog d = new SecureAlertDialogBuilder(ctx)
				.protectSecrets()
				.setTitle(R.string.eth_confirm_no_checksum_title)
				.setMessage(ctx.getString(R.string.eth_confirm_no_checksum_body,
						EthText.grouped(address)))
				.setPositiveButton(R.string.eth_confirm_no_checksum_ok,
						(x, w) -> confirmed.run())
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		d.show();
		return d;
	}

	static AlertDialog confirmContract(Context ctx, Runnable confirmed) {
		AlertDialog d = new SecureAlertDialogBuilder(ctx)
				.protectSecrets()
				.setTitle(R.string.eth_confirm_contract_title)
				.setMessage(R.string.eth_confirm_contract_body)
				.setPositiveButton(R.string.eth_confirm_contract_ok,
						(x, w) -> confirmed.run())
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		d.show();
		return d;
	}

	static AlertDialog confirmLookalike(Context ctx, Consumer<String> retyped) {
		View box = LayoutInflater.from(ctx).inflate(R.layout.eth_dialog_retype,
				null, false);
		TextInputLayout til = box.findViewById(R.id.eth_retype_layout);
		TextInputEditText field = box.findViewById(R.id.eth_retype_field);
		field.setSaveEnabled(false);
		AlertDialog d = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_confirm_lookalike_title)
				.setMessage(R.string.eth_confirm_lookalike_body)
				.setView(box)
				.setPositiveButton(R.string.eth_confirm_lookalike_ok, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(v -> {
					String typed = field.getText() == null ? ""
							: field.getText().toString().trim();
					if (!RETYPE.matcher(typed).matches()) {
						til.setError(ctx.getString(
								R.string.eth_confirm_lookalike_short));
						return;
					}
					d.dismiss();
					retyped.accept(typed.toLowerCase(Locale.ROOT));
				}));
		d.show();
		return d;
	}
}
