package com.professor.zerion.android.security;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.activity.ActivityComponent;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class HardenedBlockActivity
		extends com.professor.zerion.android.activity.BaseActivity {

	public static final String EXTRA_RESULT_CODE =
			"com.professor.zerion.android.security.RESULT_CODE";

	@Inject
	@AppModule.UiPrefs
	SharedPreferences uiPrefs;
	@Inject
	org.zerionproject.core.api.account.AccountManager accountManager;
	@Inject
	com.professor.zerion.android.vault.VaultManager vaultManager;

	@Nullable
	com.professor.zerion.android.login.AccountPasswordCheck.DuressCheck
			duressCheck = null;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
				WindowManager.LayoutParams.FLAG_SECURE);
		setContentView(R.layout.activity_hardened_block);

		int result = getIntent().getIntExtra(EXTRA_RESULT_CODE,
				SecureBootGuard.RESULT_VERIFIED_BOOT_NOT_GREEN);
		TextView title = findViewById(R.id.hardenedBlockTitle);
		MaterialButton disableButton =
				findViewById(R.id.hardenedBlockDisableButton);
		MaterialButton quitButton =
				findViewById(R.id.hardenedBlockQuitButton);

		title.setText(R.string.hardened_block_title);
		showChecks(shown(result, failingNow()));

		disableButton.setOnClickListener(v ->
				promptDisableHardenedMode(result));
		quitButton.setOnClickListener(v -> finishAndRemoveTask());
	}

	private java.util.List<Integer> failingNow() {
		try {
			return SecureBootGuard.failingChecks(
					uiPrefs.getBoolean(
							HardenedModeEvaluator.PREF_HARDENED_BOOT, false),
					uiPrefs.getBoolean(
							HardenedModeEvaluator.PREF_HARDENED_TAMPER, false),
					this);
		} catch (RuntimeException e) {
			return java.util.Collections.emptyList();
		}
	}

	static java.util.List<Integer> shown(int blockedBy,
			java.util.List<Integer> failing) {
		java.util.List<Integer> out = new java.util.ArrayList<>();
		if (blockedBy != SecureBootGuard.RESULT_OK) out.add(blockedBy);
		for (Integer check : failing) {
			if (check != SecureBootGuard.RESULT_OK && !out.contains(check)) {
				out.add(check);
			}
		}
		return out;
	}

	@androidx.annotation.StringRes
	static int nameOf(int check) {
		switch (check) {
			case SecureBootGuard.RESULT_VERIFIED_BOOT_NOT_GREEN:
				return R.string.hm_check_verified_boot;
			case SecureBootGuard.RESULT_BOOTLOADER_UNLOCKED:
				return R.string.hm_check_bootloader;
			case SecureBootGuard.RESULT_ROOT_BINARY_FOUND:
				return R.string.hm_check_root;
			case SecureBootGuard.RESULT_MAGISK_FOUND:
				return R.string.hm_check_magisk;
			case SecureBootGuard.RESULT_DEBUGGER_ATTACHED:
				return R.string.hm_check_debugger;
			case SecureBootGuard.RESULT_FRIDA_FOUND:
				return R.string.hm_check_frida;
			case SecureBootGuard.RESULT_XPOSED_FOUND:
				return R.string.hm_check_xposed;
			case SecureBootGuard.RESULT_ADB_DAEMON_LISTENING:
				return R.string.hm_check_adb;
			case SecureBootGuard.RESULT_SIGNATURE_MISMATCH:
				return R.string.hm_check_signature;
			default:
				return R.string.hm_check_other;
		}
	}

	private void showChecks(java.util.List<Integer> checks) {
		android.view.ViewGroup list = findViewById(R.id.hmHardenedChecks);
		list.removeAllViews();
		android.view.LayoutInflater inflater =
				android.view.LayoutInflater.from(this);
		for (int check : checks) {
			android.view.View card = inflater.inflate(
					R.layout.hm_item_hardened_check, list, false);
			((TextView) card.findViewById(R.id.hmCheckName))
					.setText(nameOf(check));
			((TextView) card.findViewById(R.id.hmCheckText))
					.setText(SecureBootGuard.describe(check, this));
			list.addView(card);
		}
	}

	private void promptDisableHardenedMode(int result) {
		boolean needsPassword;
		try {
			needsPassword = accountManager.accountExists();
		} catch (RuntimeException e) {
			needsPassword = true;
		}
		android.view.View view = android.view.LayoutInflater.from(this)
				.inflate(R.layout.hm_sheet_hardened_off, null);
		com.google.android.material.textfield.TextInputEditText password =
				view.findViewById(R.id.hmHardenedSheetPassword);
		com.professor.zerion.android.vault.ui.IncognitoInputHelper
				.configurePasswordField(password);
		final boolean requirePassword = needsPassword;
		if (!requirePassword) {
			view.findViewById(R.id.hmHardenedSheetPasswordBox)
					.setVisibility(android.view.View.GONE);
		}
		com.google.android.material.bottomsheet.BottomSheetDialog sheet =
				com.professor.zerion.android.channel.ChannelSheets.create(
						this, view, true);
		if (!requirePassword) SecureDialogs.applyHostPolicy(sheet);
		view.findViewById(R.id.hmHardenedSheetConfirm).setOnClickListener(
				v -> {
					sheet.dismiss();
					if (!requirePassword) {
						disableHardenedMode();
						return;
					}
					android.text.Editable e = password.getText();
					char[] pw = new char[e == null ? 0 : e.length()];
					if (e != null) e.getChars(0, e.length(), pw, 0);
					verifyThenDisable(pw);
				});
		view.findViewById(R.id.hmHardenedSheetCancel).setOnClickListener(
				v -> sheet.dismiss());
		sheet.show();
	}

	private void verifyThenDisable(char[] password) {
		com.professor.zerion.android.login.AccountPasswordCheck.DuressCheck
				duress = duressCheck != null ? duressCheck
				: com.professor.zerion.android.login.AccountPasswordCheck
						.duressPasswordOf(this);
		new Thread(() -> {
			boolean signedIn = accountManager.hasDatabaseKey();
			com.professor.zerion.android.login.AccountPasswordCheck.Result r =
					new com.professor.zerion.android.login.AccountPasswordCheck(
							accountManager, duress).check(password,
							signedIn ? accountManager::verifyPassword
									: accountManager::signIn);
			if (r.outcome == com.professor.zerion.android.login
					.AccountPasswordCheck.Outcome.ERASE) {
				eraseAccounts(signedIn);
				return;
			}
			final boolean granted = r.outcome == com.professor.zerion.android
					.login.AccountPasswordCheck.Outcome.GRANTED;
			final long waitMs = r.lockedMs;
			runOnUiThread(() -> {
				if (isFinishing()) return;
				if (granted) {
					disableHardenedMode();
				} else if (waitMs > 0) {
					android.widget.Toast.makeText(this, getString(
							R.string.hardened_block_password_locked,
							(int) Math.ceil(waitMs / 60000.0)),
							android.widget.Toast.LENGTH_LONG).show();
				} else {
					android.widget.Toast.makeText(this,
							R.string.hardened_block_password_wrong,
							android.widget.Toast.LENGTH_LONG).show();
				}
			});
		}, "HardenedDisable").start();
	}

	private void eraseAccounts(boolean signedIn) {
		try {
			accountManager.shredDatabaseKey();
		} catch (RuntimeException ignored) {
		}
		try {
			com.professor.zerion.android.account.AccountWipeCleanup.wipe(
					getApplicationContext(), vaultManager);
		} catch (RuntimeException ignored) {
		}
		if (!signedIn) {
			try {
				accountManager.deleteAccount();
			} catch (RuntimeException ignored) {
			}
		}
		runOnUiThread(() -> {
			finishAndRemoveTask();
			if (signedIn) {
				android.os.Process.killProcess(android.os.Process.myPid());
			}
		});
	}

	private void disableHardenedMode() {
		uiPrefs.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_BOOT, false)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_TAMPER, false)
				.apply();
		finishAndRemoveTask();
	}

	@Override
	public void onBackPressed() {
		finishAndRemoveTask();
	}
}
