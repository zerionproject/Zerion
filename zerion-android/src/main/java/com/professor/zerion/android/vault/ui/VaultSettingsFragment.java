package com.professor.zerion.android.vault.ui;

import com.professor.zerion.android.vault.utils.SecureMemory;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.vault.crypto.VaultKdfTier;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.annotation.StringRes;
import androidx.lifecycle.ViewModelProvider;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class VaultSettingsFragment extends BaseFragment {

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	@Inject
	@AppModule.ProfilePrefs
	SharedPreferences profilePrefs;

	private VaultViewModel viewModel;

	@Nullable
	private char[] pendingExportPassword;
	@Nullable
	private com.professor.zerion.android.vault.VaultManager.MasterConfirmation
			pendingExportConfirmation;
	private androidx.activity.result.ActivityResultLauncher<
			android.content.Intent> exportLauncher;

	private View changePasswordCard;
	private View autolockCard;
	private TextView autolockValue;

	private MaterialSwitch clipboardSwitch;
	private MaterialSwitch hideContentSwitch;
	private MaterialSwitch biometricSwitch;
	private TextView clipboardTimeoutValue;
	private View clipboardCard;

	private View exportCard;
	private View wipeVaultCard;

	private TextView itemsCountInfo;

	private com.google.android.material.button.MaterialButton backToVaultButton;

	private int currentAutolockTimeout = 60;
	private int currentClipboardTimeout = 30;

	public static VaultSettingsFragment newInstance() {
		return new VaultSettingsFragment();
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		View view = inflater.inflate(R.layout.fragment_vault_settings, container, false);

		changePasswordCard = view.findViewById(R.id.change_password_card);
		autolockCard = view.findViewById(R.id.autolock_card);
		autolockValue = view.findViewById(R.id.autolock_value);
		clipboardSwitch = view.findViewById(R.id.clipboard_switch);
		hideContentSwitch = view.findViewById(R.id.hide_content_switch);
		biometricSwitch = view.findViewById(R.id.biometric_switch);
		clipboardTimeoutValue = view.findViewById(R.id.clipboard_timeout_value);
		clipboardCard = view.findViewById(R.id.clipboard_card);

		exportCard = view.findViewById(R.id.export_card);
		wipeVaultCard = view.findViewById(R.id.wipe_vault_card);

		itemsCountInfo = view.findViewById(R.id.items_count_info);

		backToVaultButton = view.findViewById(R.id.back_to_vault_button);

		return view;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		exportLauncher = registerForActivityResult(
				new androidx.activity.result.contract.ActivityResultContracts
						.StartActivityForResult(),
				this::onExportLocationPicked);
		java.io.File legacy = new java.io.File(
				requireContext().getFilesDir(), "vault_backup.vbk");
		SecureMemory.secureDeleteFile(legacy, 0L, false);
	}

	@Override
	public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(VaultViewModel.class);

		observeResults();
		setupClickListeners();
		observeViewModel();
		loadSettings();
		showKeyDerivation(view.findViewById(R.id.keystore_info));
	}

	private void onExportLocationPicked(
			androidx.activity.result.ActivityResult result) {
		char[] pwd = pendingExportPassword;
		pendingExportPassword = null;
		com.professor.zerion.android.vault.VaultManager.MasterConfirmation
				confirmed = pendingExportConfirmation;
		pendingExportConfirmation = null;
		if (result.getResultCode() != android.app.Activity.RESULT_OK
				|| result.getData() == null
				|| result.getData().getData() == null) {
			if (pwd != null) java.util.Arrays.fill(pwd, '\0');
			viewModel.discardMasterConfirmation(confirmed);
			return;
		}
		if (pwd == null) {
			viewModel.discardMasterConfirmation(confirmed);
			return;
		}
		android.net.Uri dest = result.getData().getData();
		exportToUri(confirmed, pwd, dest);
	}

	private void exportToUri(
			@Nullable com.professor.zerion.android.vault.VaultManager
					.MasterConfirmation confirmed,
			char[] password, android.net.Uri dest) {
		viewModel.exportVault(confirmed, password,
				new VaultViewModel.ExportCallback() {
					@Override
					public void onExportSuccess(byte[] exportData) {
						try (java.io.OutputStream os =
									requireContext().getContentResolver()
											.openOutputStream(dest)) {
							if (os == null) {
								showOnUiThread(getString(
										R.string.vault_settings_export_open_failed));
								return;
							}
							os.write(exportData);
							os.flush();
							showOnUiThread(getString(
									R.string.vault_settings_export_saved));
						} catch (Exception e) {
							showOnUiThread(getString(
									R.string.vault_settings_export_save_failed));
						} finally {
							java.util.Arrays.fill(exportData, (byte) 0);
						}
					}

					@Override
					public void onExportError(String error) {
						showOnUiThread(getString(
								R.string.vault_settings_export_failed));
					}
				});
	}

	private void showOnUiThread(String msg) {
		if (getActivity() == null) return;
		requireActivity().runOnUiThread(() -> showToast(msg));
	}

	private void setupClickListeners() {
		changePasswordCard.setOnClickListener(v -> showChangePasswordDialog());

		autolockCard.setOnClickListener(v -> showAutolockDialog());

		clipboardCard.setOnClickListener(v -> showClipboardTimeoutDialog());

		clipboardSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			saveSetting("clipboard_clear_enabled", isChecked);
			updateClipboardTimeoutDisplay();
		});

		hideContentSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			saveSetting("hide_content_enabled", isChecked);
		});

		bindBiometricSwitch(viewModel.isBiometricUnlockEnabled());
		viewModel.getBiometricUnlock().observe(getViewLifecycleOwner(),
				enabled -> bindBiometricSwitch(Boolean.TRUE.equals(enabled)));

		exportCard.setOnClickListener(v -> showExportDialog());

		wipeVaultCard.setOnClickListener(v -> showWipeVaultDialog());

		backToVaultButton.setOnClickListener(v -> {
			VaultDashboardFragment fragment = VaultDashboardFragment.newInstance();
			showNextFragment(fragment);
		});
	}

	private void bindBiometricSwitch(boolean enabled) {
		biometricSwitch.setOnCheckedChangeListener(null);
		biometricSwitch.setChecked(enabled);
		biometricSwitch.setOnCheckedChangeListener((button, checked) -> {
			if (!checked) {
				viewModel.setBiometricUnlock(false, null);
			} else if (!VaultBiometrics.available(requireContext())) {
				bindBiometricSwitch(false);
				showToast(getString(R.string.vault_biometric_unavailable));
			} else {
				bindBiometricSwitch(false);
				askPasswordForBiometrics();
			}
		});
	}

	private void askPasswordForBiometrics() {
		SecurePasswordEditText field =
				new SecurePasswordEditText(requireContext());
		field.setHint(R.string.vault_password_hint);
		IncognitoInputHelper.configurePasswordField(field);
		com.professor.zerion.android.util.DialogFields.style(field);
		android.widget.FrameLayout holder =
				new android.widget.FrameLayout(requireContext());
		int pad = Math.round(
				20 * getResources().getDisplayMetrics().density);
		holder.setPadding(pad, 0, pad, 0);
		holder.addView(field);
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.vault_enable_biometric)
				.setMessage(R.string.vault_biometric_confirm_message)
				.setView(holder)
				.setPositiveButton(R.string.vault_biometric_turn_on,
						(dialog, which) -> {
							char[] typed = field.getPasswordChars();
							field.clearPassword();
							viewModel.setBiometricUnlock(true, typed);
						})
				.setNegativeButton(R.string.cancel,
						(dialog, which) -> field.clearPassword())
				.show();
	}

	private void showChangePasswordDialog() {
		View dialogView = LayoutInflater.from(requireContext())
				.inflate(R.layout.dialog_change_password, null);

		TextInputLayout currentPasswordLayout = dialogView.findViewById(R.id.current_password_layout);
		SecurePasswordEditText currentPasswordInput = dialogView.findViewById(R.id.current_password_input);
		TextInputLayout newPasswordLayout = dialogView.findViewById(R.id.new_password_layout);
		SecurePasswordEditText newPasswordInput = dialogView.findViewById(R.id.new_password_input);
		TextInputLayout confirmPasswordLayout = dialogView.findViewById(R.id.confirm_password_layout);
		SecurePasswordEditText confirmPasswordInput = dialogView.findViewById(R.id.confirm_password_input);

		IncognitoInputHelper.configurePasswordField(currentPasswordInput);
		IncognitoInputHelper.configurePasswordField(newPasswordInput);
		IncognitoInputHelper.configurePasswordField(confirmPasswordInput);

		androidx.appcompat.app.AlertDialog changeDialog =
				new SecureAlertDialogBuilder(requireContext())
						.setTitle(R.string.vault_settings_change_master)
						.setView(dialogView)
						.setPositiveButton(
								R.string.vault_settings_change_action, null)
						.setNegativeButton(android.R.string.cancel, null)
						.create();
		changeDialog.setOnShowListener(shown -> changeDialog.getButton(
				androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(v -> {
					char[] currentPassword = currentPasswordInput.getPasswordChars();
					char[] newPassword = newPasswordInput.getPasswordChars();
					char[] confirmPassword = confirmPasswordInput.getPasswordChars();
					boolean accepted = false;
					try {
						accepted = validatePasswordChange(currentPassword, newPassword, confirmPassword,
								currentPasswordLayout, newPasswordLayout, confirmPasswordLayout);
						if (accepted) {
							changePassword(currentPassword, newPassword);
						}
					} finally {
						java.util.Arrays.fill(currentPassword, '\0');
						java.util.Arrays.fill(newPassword, '\0');
						java.util.Arrays.fill(confirmPassword, '\0');
					}
					if (accepted) {
						changeDialog.dismiss();
					}
				}));
		changeDialog.setOnDismissListener(dismissed -> {
			currentPasswordInput.clearPassword();
			newPasswordInput.clearPassword();
			confirmPasswordInput.clearPassword();
		});
		changeDialog.show();
	}

	private boolean validatePasswordChange(char[] current, char[] newPass, char[] confirm,
			TextInputLayout currentLayout, TextInputLayout newLayout, TextInputLayout confirmLayout) {
		boolean valid = true;
		currentLayout.setError(null);
		newLayout.setError(null);
		confirmLayout.setError(null);

		if (current.length == 0) {
			currentLayout.setError(getString(
					R.string.vault_settings_enter_current_password));
			valid = false;
		}

		if (newPass.length == 0) {
			newLayout.setError(getString(R.string.vault_enter_new_password));
			valid = false;
		} else if (!com.professor.zerion.android.vault.VaultManager
				.acceptsNewPassword(newPass)) {
			newLayout.setError(getString(R.string.vault_password_rule));
			valid = false;
		}

		if (!java.util.Arrays.equals(newPass, confirm)) {
			confirmLayout.setError(getString(R.string.vault_password_mismatch));
			valid = false;
		}

		return valid;
	}

	private void changePassword(char[] currentPassword, char[] newPassword) {
		viewModel.changePassword(currentPassword, newPassword);
	}

	private void observeResults() {
		viewModel.getSuccessMessage().observe(getViewLifecycleOwner(),
				success -> {
			if (success == null) return;
			if (viewModel.isMessage(success,
					R.string.vault_settings_password_changed)) {
				showToast(getString(R.string.vault_settings_password_changed));
			} else if (viewModel.isMessage(success, R.string.vault_msg_wiped)) {
				if (getActivity() instanceof VaultActivity) {
					((VaultActivity) getActivity()).showFragment(
							new VaultSetupFragment(), "vault_setup", false);
				}
			}
		});
		viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
			if (error != null && !error.isEmpty()) {
				showToast(error);
			}
		});
	}

	private String timeoutLabel(int seconds) {
		if (seconds < 0) return getString(R.string.pref_lock_timeout_never);
		if (seconds < 60) {
			return getResources().getQuantityString(
					R.plurals.duration_seconds, seconds, seconds);
		}
		int minutes = seconds / 60;
		return getResources().getQuantityString(
				R.plurals.duration_minutes, minutes, minutes);
	}

	private String[] timeoutLabels(int[] values) {
		String[] labels = new String[values.length];
		for (int i = 0; i < values.length; i++) {
			labels[i] = timeoutLabel(values[i]);
		}
		return labels;
	}

	private void showAutolockDialog() {
		int[] values = {30, 60, 120, 300, -1};
		String[] options = timeoutLabels(values);

		int selectedIndex = 1;
		for (int i = 0; i < values.length; i++) {
			if (values[i] == currentAutolockTimeout) {
				selectedIndex = i;
				break;
			}
		}

		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.vault_settings_autolock)
				.setSingleChoiceItems(options, selectedIndex, (dialog, which) -> {
					currentAutolockTimeout = values[which];
					autolockValue.setText(options[which]);
					saveSetting("autolock_timeout", currentAutolockTimeout);
					dialog.dismiss();
				})
				.show();
	}

	private void showClipboardTimeoutDialog() {
		int[] values = {15, 30, 60, 120};
		String[] options = timeoutLabels(values);

		int selectedIndex = 1;
		for (int i = 0; i < values.length; i++) {
			if (values[i] == currentClipboardTimeout) {
				selectedIndex = i;
				break;
			}
		}

		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.vault_settings_clipboard_timeout_title)
				.setSingleChoiceItems(options, selectedIndex, (dialog, which) -> {
					currentClipboardTimeout = values[which];
					updateClipboardTimeoutDisplay();
					saveSetting("clipboard_timeout", currentClipboardTimeout);
					dialog.dismiss();
				})
				.show();
	}

	private void showExportDialog() {
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.vault_settings_export)
				.setMessage(R.string.vault_export_message)
				.setPositiveButton(R.string.vault_export_action,
						(dialog, which) -> askMasterPassword(
								R.string.vault_settings_export,
								R.string.vault_export_action,
								this::confirmForExport))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void askMasterPassword(@StringRes int title,
			@StringRes int action,
			java.util.function.Consumer<char[]> typed) {
		SecurePasswordEditText field =
				new SecurePasswordEditText(requireContext());
		field.setHint(R.string.vault_password_hint);
		IncognitoInputHelper.configurePasswordField(field);
		com.professor.zerion.android.util.DialogFields.style(field);
		android.widget.FrameLayout holder =
				new android.widget.FrameLayout(requireContext());
		int pad = Math.round(
				20 * getResources().getDisplayMetrics().density);
		holder.setPadding(pad, 0, pad, 0);
		holder.addView(field);
		androidx.appcompat.app.AlertDialog asked =
				new SecureAlertDialogBuilder(requireContext())
						.setTitle(title)
						.setMessage(R.string.vlt12_master_password_again)
						.setView(holder)
						.setPositiveButton(action, (dialog, which) -> {
							char[] password = field.getPasswordChars();
							field.clearPassword();
							if (password.length == 0) {
								showToast(getString(
										R.string.vault_error_password_empty));
								return;
							}
							typed.accept(password);
						})
						.setNegativeButton(R.string.cancel, null)
						.create();
		asked.setOnDismissListener(dismissed -> field.clearPassword());
		asked.setOnShowListener(shown -> VaultSecureScreen.guarded(
				asked.getButton(
						androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)));
		asked.show();
	}

	private void confirmForExport(char[] masterPassword) {
		viewModel.confirmMasterPassword(masterPassword,
				new VaultViewModel.MasterPasswordCallback() {
					@Override
					public void onConfirmed(com.professor.zerion.android.vault
							.VaultManager.MasterConfirmation confirmation) {
						android.app.Activity host = getActivity();
						if (host == null) {
							viewModel.discardMasterConfirmation(confirmation);
							return;
						}
						host.runOnUiThread(() -> {
							if (!isAdded() || getView() == null) {
								viewModel.discardMasterConfirmation(
										confirmation);
								return;
							}
							forgetExportConfirmation();
							pendingExportConfirmation = confirmation;
							showExportPasswordDialog();
						});
					}

					@Override
					public void onRefused(String message) {
						showOnUiThread(message);
					}
				});
	}

	private void forgetExportConfirmation() {
		if (pendingExportConfirmation != null) {
			viewModel.discardMasterConfirmation(pendingExportConfirmation);
			pendingExportConfirmation = null;
		}
	}

	private void showExportPasswordDialog() {
		View dialogView = LayoutInflater.from(requireContext())
				.inflate(R.layout.dialog_export_password, null);

		com.google.android.material.textfield.TextInputEditText passwordInput =
				dialogView.findViewById(R.id.export_password_input);
		com.google.android.material.textfield.TextInputEditText confirmInput =
				dialogView.findViewById(R.id.export_password_confirm);

		boolean[] pickerAsked = new boolean[1];
		androidx.appcompat.app.AlertDialog exportDialog =
				new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.vault_export_password_title)
				.setMessage(R.string.vault_export_password_message)
				.setView(dialogView)
				.setPositiveButton(R.string.vault_export_action,
						(dialog, which) -> {
					char[] password = readVaultChars(passwordInput);
					char[] confirm = readVaultChars(confirmInput);
					clearVaultField(passwordInput);
					clearVaultField(confirmInput);

					if (password.length == 0) {
						java.util.Arrays.fill(confirm, '\0');
						showToast(getString(R.string.vault_error_password_empty));
						return;
					}

					if (!java.util.Arrays.equals(password, confirm)) {
						java.util.Arrays.fill(password, '\0');
						java.util.Arrays.fill(confirm, '\0');
						showToast(getString(R.string.vault_password_mismatch));
						return;
					}

					if (!com.professor.zerion.android.vault.VaultManager
							.acceptsNewPassword(password)) {
						java.util.Arrays.fill(password, '\0');
						java.util.Arrays.fill(confirm, '\0');
						showToast(getString(R.string.vault_password_rule));
						return;
					}

					java.util.Arrays.fill(confirm, '\0');
					pickerAsked[0] = true;
					launchExportPicker(password);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		exportDialog.setOnDismissListener(dismissed -> {
			clearVaultField(passwordInput);
			clearVaultField(confirmInput);
			if (!pickerAsked[0]) forgetExportConfirmation();
		});
		exportDialog.show();
	}

	private static void clearVaultField(
			com.google.android.material.textfield.TextInputEditText input) {
		android.text.Editable e = input.getText();
		if (e != null) e.clear();
	}

	private void forgetPendingExportPassword() {
		if (pendingExportPassword != null) {
			java.util.Arrays.fill(pendingExportPassword, '\0');
			pendingExportPassword = null;
		}
	}

	@Override
	public void onDestroyView() {
		forgetPendingExportPassword();
		forgetExportConfirmation();
		super.onDestroyView();
	}

	private static char[] readVaultChars(
			com.google.android.material.textfield.TextInputEditText input) {
		android.text.Editable e = input.getText();
		if (e == null) return new char[0];
		char[] out = new char[e.length()];
		e.getChars(0, e.length(), out, 0);
		return out;
	}

	private void launchExportPicker(char[] exportPassword) {
		if (pendingExportPassword != null) {
			java.util.Arrays.fill(pendingExportPassword, '\0');
		}
		pendingExportPassword = exportPassword;
		android.content.Intent intent = new android.content.Intent(
				android.content.Intent.ACTION_CREATE_DOCUMENT);
		intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
		intent.setType("application/octet-stream");
		intent.putExtra(android.content.Intent.EXTRA_TITLE,
				"vault_backup.vbk");
		if (getActivity() instanceof VaultActivity) {
			((VaultActivity) getActivity()).setExpectingChildResult();
		}
		try {
			exportLauncher.launch(intent);
		} catch (Exception e) {
			java.util.Arrays.fill(pendingExportPassword, '\0');
			pendingExportPassword = null;
			forgetExportConfirmation();
			showToast(getString(R.string.vault_no_file_picker));
		}
	}

	private void showWipeVaultDialog() {
		String keyword = getString(R.string.vault_wipe_confirm_keyword);
		View sheetView = LayoutInflater.from(requireContext()).inflate(
				R.layout.sheet_lost_password, null);
		((TextView) sheetView.findViewById(R.id.lostPasswordTitle))
				.setText(R.string.vault_wipe_title);
		((TextView) sheetView.findViewById(R.id.lostPasswordMessage))
				.setText(R.string.vault_settings_wipe_message);
		sheetView.findViewById(R.id.lostPasswordWarning)
				.setVisibility(View.GONE);
		TextInputLayout confirmLayout =
				sheetView.findViewById(R.id.lostPasswordConfirmLayout);
		confirmLayout.setHint(getString(
				R.string.vault_wipe_confirm_hint, keyword));
		TextInputEditText confirmInput =
				sheetView.findViewById(R.id.lostPasswordConfirmInput);
		IncognitoInputHelper.configureForVault(confirmInput);
		android.widget.Button wipe =
				sheetView.findViewById(R.id.lostPasswordErase);
		wipe.setText(R.string.vault_wipe_confirm_action);
		wipe.setEnabled(false);
		VaultSecureScreen.guarded(wipe);
		com.google.android.material.bottomsheet.BottomSheetDialog sheet =
				com.professor.zerion.android.channel.ChannelSheets.create(
						requireContext(), sheetView, true);
		confirmInput.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(android.text.Editable s) {
				wipe.setEnabled(wipeConfirmed(s.toString(), keyword));
			}
		});
		wipe.setOnClickListener(v -> {
			sheet.dismiss();
			askMasterPassword(R.string.vault_wipe_title,
					R.string.vault_wipe_confirm_action, this::wipeVault);
		});
		sheetView.findViewById(R.id.lostPasswordCancel)
				.setOnClickListener(v -> sheet.dismiss());
		sheet.show();
	}

	static boolean wipeConfirmed(String typed, String keyword) {
		return typed.trim().equalsIgnoreCase(keyword);
	}

	private void wipeVault(char[] masterPassword) {
		viewModel.wipeVault(masterPassword);
	}

	private void loadSettings() {
		currentAutolockTimeout = profilePrefs.getInt("autolock_timeout", 60);
		updateAutolockDisplay();

		currentClipboardTimeout = profilePrefs.getInt("clipboard_timeout", 30);

		clipboardSwitch.setChecked(profilePrefs.getBoolean("clipboard_clear_enabled", true));
		updateClipboardTimeoutDisplay();
		hideContentSwitch.setChecked(profilePrefs.getBoolean("hide_content_enabled", true));
	}

	private void updateAutolockDisplay() {
		autolockValue.setText(timeoutLabel(currentAutolockTimeout));
	}

	private void showKeyDerivation(@Nullable TextView keystoreInfo) {
		if (keystoreInfo == null) return;
		com.professor.zerion.android.vault.crypto.Argon2.Argon2Params p =
				viewModel.vaultKdfParameters();
		if (p == null) return;
		int line = kdfLine(p);
		keystoreInfo.setText(getString(R.string.vault_settings_info_keystore)
				+ '\n' + getString(line));
	}

	@StringRes
	static int kdfLine(
			com.professor.zerion.android.vault.crypto.Argon2.Argon2Params p) {
		if (VaultKdfTier.sameCost(p, VaultKdfTier.TIER_A)) {
			return R.string.vault_settings_kdf_1gib;
		}
		if (VaultKdfTier.sameCost(p, VaultKdfTier.TIER_B)) {
			return R.string.vault_settings_kdf_512mib;
		}
		return p.memoryKb >= com.professor.zerion.android.vault
				.VaultManager.STRONG_KDF.memoryKb
				? R.string.vault_settings_kdf_strong
				: R.string.vault_settings_kdf_reduced;
	}

	private void updateClipboardTimeoutDisplay() {
		String display = timeoutLabel(currentClipboardTimeout);
		if (clipboardTimeoutValue != null) {
			boolean timed = clipboardSwitch == null
					|| clipboardSwitch.isChecked();
			clipboardTimeoutValue.setText(timed
					? getString(R.string.vault_settings_clipboard_timed,
							display)
					: getString(R.string.vault_settings_clipboard_untimed));
		}
	}

	private void saveSetting(String key, Object value) {
		SharedPreferences.Editor editor = profilePrefs.edit();

		if (value instanceof Boolean) {
			editor.putBoolean(key, (Boolean) value);
		} else if (value instanceof Integer) {
			editor.putInt(key, (Integer) value);
		} else if (value instanceof String) {
			editor.putString(key, (String) value);
		}

		editor.apply();
	}

	private void observeViewModel() {
		viewModel.getVaultItems().observe(getViewLifecycleOwner(), items -> {
			if (items != null) {
				itemsCountInfo.setText(getString(
						R.string.vault_settings_info_items_count, items.size()));
			}
		});
	}

	private void showToast(String message) {
		View v = getView();
		if (v != null) {
			new com.professor.zerion.android.util.ZerionSnackbarBuilder()
					.make(v, message,
							com.google.android.material.snackbar.Snackbar
									.LENGTH_SHORT)
					.show();
		} else if (getContext() != null) {
			android.widget.Toast.makeText(requireContext(), message,
					android.widget.Toast.LENGTH_SHORT).show();
		}
	}

	@Override
	public String getUniqueTag() {
		return "VaultSettingsFragment";
	}
}