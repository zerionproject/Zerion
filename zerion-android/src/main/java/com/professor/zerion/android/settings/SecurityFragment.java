package com.professor.zerion.android.settings;

import android.app.StatusBarManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;
import android.widget.Toast;

import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.account.LockTimeoutAction;
import com.professor.zerion.android.account.SignOutTile;
import com.professor.zerion.android.login.ChangePasswordActivity;
import com.professor.zerion.android.panic.PanicPreferencesActivity;
import com.professor.zerion.android.panic.WipePasswordManager;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.util.ActionSheet;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import static android.os.Build.VERSION.SDK_INT;
import static com.professor.zerion.android.AppModule.getAndroidComponent;
import static com.professor.zerion.android.util.UiUtils.hasScreenLock;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class SecurityFragment extends Fragment {

	public static final String PREF_SCREEN_LOCK = "pref_key_lock";
	public static final String PREF_SCREEN_LOCK_TIMEOUT = "pref_key_lock_timeout";
	public static final String PREF_SCREEN_LOCK_SIGN_OUT =
			"pref_key_lock_sign_out";
	public static final String PREF_EXIT_ON_LOCK_SCREEN =
			"pref_key_exit_on_lock_screen";
	public static final String PREF_SCREENSHOT_PROTECTION = "pref_screenshot_protection";
	public static final String PREF_TYPING_INDICATORS = "pref_typing_indicators";
	public static final String PREF_VOICE_CALLS_ENABLED = "voice_calls_enabled";
	public static final String PREF_VIDEO_CALLS_ENABLED = "video_calls_enabled";

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	@Inject
	@AppModule.UiPrefs
	SharedPreferences uiPrefs;

	@Inject
	@AppModule.ProfilePrefs
	SharedPreferences profilePrefs;

	@Inject
	com.professor.zerion.android.security.SecurityManager securityManager;

	@Inject
	com.professor.zerion.android.login.BruteForceProtection
			bruteForceProtection;

	@Inject
	org.zerionproject.core.api.account.AccountManager accountManager;

	@Inject
	com.professor.zerion.android.security.AntiForensics antiForensics;

	private SettingsViewModel viewModel;
	private WipePasswordManager wipePasswordManager;

	private MaterialSwitch lockSwitch;
	private MaterialSwitch screenshotProtectionSwitch;
	private MaterialSwitch typingIndicatorsSwitch;
	private MaterialSwitch voiceCallsSwitch;
	private MaterialSwitch videoCallsSwitch;
	private MaterialSwitch wipeOnFailedLoginsSwitch;
	private View lockTimeoutCard;
	private TextView lockTimeoutValue;
	private View lockTimeoutActionCard;
	private TextView lockTimeoutActionValue;
	private View defaultTimerCard;
	private TextView defaultTimerValue;
	private View changePasswordCard;
	private View wipePasswordCard;
	private TextView wipePasswordSummary;
	private MaterialSwitch hardenedBootSwitch;
	private MaterialSwitch hardenedTamperSwitch;
	private MaterialSwitch hardenedUsbSwitch;
	private TextView hardenedSummary;
	private TextView decoyValue;

	private String[] timeoutEntries;
	private String[] timeoutValues;

	private final java.util.concurrent.ExecutorService kdfExecutor =
			java.util.concurrent.Executors.newSingleThreadExecutor();
	private final android.os.Handler mainHandler =
			new android.os.Handler(android.os.Looper.getMainLooper());

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		getAndroidComponent(context).inject(this);
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(SettingsViewModel.class);
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		kdfExecutor.shutdownNow();
	}

	@Nullable
	private WipePasswordManager getWipePasswordManager() {
		if (wipePasswordManager == null) {
			wipePasswordManager = WipePasswordManager.getInstance(requireContext());
		}
		return wipePasswordManager;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_settings_security, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		lockSwitch = view.findViewById(R.id.lock_switch);
		screenshotProtectionSwitch = view.findViewById(R.id.screenshot_protection_switch);
		lockTimeoutCard = view.findViewById(R.id.lock_timeout_card);
		lockTimeoutValue = view.findViewById(R.id.lock_timeout_value);
		lockTimeoutActionCard = view.findViewById(
				R.id.lock_timeout_action_card);
		lockTimeoutActionValue = view.findViewById(
				R.id.lock_timeout_action_value);
		defaultTimerCard = view.findViewById(R.id.default_timer_card);
		defaultTimerValue = view.findViewById(R.id.default_timer_value);
		changePasswordCard = view.findViewById(R.id.change_password_card);
		wipePasswordCard = view.findViewById(R.id.wipe_password_card);
		wipePasswordSummary = view.findViewById(R.id.wipe_password_summary);
		decoyValue = view.findViewById(R.id.st_decoy_value);
		view.findViewById(R.id.st_decoy_card).setOnClickListener(v ->
				withAccountPassword(this::openDecoyPage, () -> {
				}));

		timeoutEntries = getResources().getStringArray(R.array.pref_key_lock_timeout_entries);
		timeoutValues = getResources().getStringArray(R.array.pref_key_lock_timeout_values);

		setupAppLockSwitch();

		screenshotProtectionSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (buttonView.isPressed()) {
				if (refuseUnsavedSetting()) {
					revert(buttonView, !isChecked);
					return;
				}
				if (!uiPrefs.edit()
						.putBoolean(PREF_SCREENSHOT_PROTECTION, isChecked)
						.commit()) {
					showToast(R.string.security_settings_not_saved);
					revert(buttonView, !isChecked);
					return;
				}
				securityManager.applyScreenshotProtection(requireActivity());
			}
		});

		lockTimeoutCard.setOnClickListener(v -> showTimeoutDialog());
		lockTimeoutActionCard.setOnClickListener(v ->
				showTimeoutActionDialog());
		MaterialSwitch exitOnLockScreen = view.findViewById(
				R.id.exit_on_lock_screen_switch);
		viewModel.getExitOnLockScreen().observe(getViewLifecycleOwner(),
				shown -> {
					exitOnLockScreen.setOnCheckedChangeListener(null);
					exitOnLockScreen.setChecked(Boolean.TRUE.equals(shown));
					exitOnLockScreen.setOnCheckedChangeListener(
							(button, checked) -> {
								if (button.isPressed()) {
									viewModel.settingsStore.putBoolean(
											PREF_EXIT_ON_LOCK_SCREEN, checked);
								}
							});
				});

		setupSignOutTileRow(view);

		defaultTimerCard.setOnClickListener(v -> showDefaultTimerDialog());
		updateDefaultTimerDisplay();

		typingIndicatorsSwitch = view.findViewById(R.id.typing_indicators_switch);
		boolean typingEnabled =
				profilePrefs.getBoolean(PREF_TYPING_INDICATORS, true);
		typingIndicatorsSwitch.setChecked(typingEnabled);
		typingIndicatorsSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (buttonView.isPressed()) {
				profilePrefs.edit().putBoolean(PREF_TYPING_INDICATORS,
						isChecked).apply();
			}
		});

		voiceCallsSwitch = view.findViewById(R.id.voice_calls_switch);
		if (voiceCallsSwitch != null) {
			boolean voiceEnabled = profilePrefs.getBoolean(
					PREF_VOICE_CALLS_ENABLED, true);
			voiceCallsSwitch.setChecked(voiceEnabled);
			voiceCallsSwitch.setOnCheckedChangeListener(
					(buttonView, isChecked) -> {
				if (buttonView.isPressed()) {
					profilePrefs.edit().putBoolean(PREF_VOICE_CALLS_ENABLED,
							isChecked).apply();
					if (!isChecked && videoCallsSwitch != null
							&& videoCallsSwitch.isChecked()) {
						videoCallsSwitch.setChecked(false);
						profilePrefs.edit().putBoolean(
								PREF_VIDEO_CALLS_ENABLED, false).apply();
					}
				}
			});
		}

		videoCallsSwitch = view.findViewById(R.id.video_calls_switch);
		if (videoCallsSwitch != null) {
			boolean videoEnabled = profilePrefs.getBoolean(
					PREF_VIDEO_CALLS_ENABLED, false);
			videoCallsSwitch.setChecked(videoEnabled);
			videoCallsSwitch.setOnCheckedChangeListener(
					(buttonView, isChecked) -> {
				if (buttonView.isPressed()) {
					if (isChecked) {
						showVideoCallsBetaDialog();
					} else {
						profilePrefs.edit().putBoolean(
								PREF_VIDEO_CALLS_ENABLED, false).apply();
					}
				}
			});
		}

		changePasswordCard.setOnClickListener(v -> {
			Intent intent = new Intent(requireContext(), ChangePasswordActivity.class);
			startActivity(intent);
		});

		wipeOnFailedLoginsSwitch =
				view.findViewById(R.id.wipe_on_failed_logins_switch);
		if (wipeOnFailedLoginsSwitch != null) {
			wipeOnFailedLoginsSwitch.setChecked(
					bruteForceProtection.isWipeOnRepeatedFailures());
			wipeOnFailedLoginsSwitch.setOnCheckedChangeListener(
					(buttonView, isChecked) -> {
				if (!buttonView.isPressed()) return;
				if (refuseUnsavedSetting()) {
					revert(buttonView, !isChecked);
					return;
				}
				if (isChecked) {
					withAccountPassword(this::showWipeOnFailedLoginsDialog,
							() -> wipeOnFailedLoginsSwitch.setChecked(false));
				} else {
					withAccountPassword(() -> saveWipeOnFailedLogins(false),
							() -> wipeOnFailedLoginsSwitch.setChecked(true));
				}
			});
		}

		View panicButtonCard = view.findViewById(R.id.panic_button_card);
		if (panicButtonCard != null) {
			panicButtonCard.setOnClickListener(v -> withAccountPassword(
					() -> startActivity(new Intent(requireContext(),
							PanicPreferencesActivity.class)),
					() -> {
					}));
		}

		wipePasswordCard.setOnClickListener(v -> withAccountPassword(() -> {
			WipePasswordManager mgr = getWipePasswordManager();
			if (mgr != null && mgr.isWipePasswordEnabled()) {
				showWipePasswordRemoveDialog();
			} else {
				showWipePasswordSetDialog();
			}
		}, () -> {
		}));

		setupHardenedSwitches(view);

		observeSettings();
		updateWipePasswordSummary();
	}

	private boolean refuseUnsavedSetting() {
		if (!AppModule.isSecureStorageFailed()) return false;
		showToast(R.string.security_settings_not_saved);
		return true;
	}

	private static void revert(CompoundButton toggle, boolean checked) {
		toggle.setPressed(false);
		toggle.setChecked(checked);
	}

	private void saveWipeOnFailedLogins(boolean enabled) {
		if (refuseUnsavedSetting()) {
			if (wipeOnFailedLoginsSwitch != null) {
				revert(wipeOnFailedLoginsSwitch,
						bruteForceProtection.isWipeOnRepeatedFailures());
			}
			return;
		}
		if (bruteForceProtection.setWipeOnRepeatedFailures(enabled)) return;
		showToast(R.string.security_settings_not_saved);
		if (wipeOnFailedLoginsSwitch != null) {
			revert(wipeOnFailedLoginsSwitch,
					bruteForceProtection.isWipeOnRepeatedFailures());
		}
	}

	private void withAccountPassword(Runnable granted, Runnable refused) {
		if (!isAdded()) return;
		AccountPasswordGate.prompt(requireContext(), accountManager,
				kdfExecutor, mainHandler,
				R.string.settings_password_required_title,
				R.string.settings_password_required_message,
				() -> {
					if (isAdded()) granted.run();
				}, () -> {
					if (isAdded()) refused.run();
				});
	}

	private void openDecoyPage() {
		androidx.fragment.app.FragmentManager fm =
				requireActivity().getSupportFragmentManager();
		if (fm.isStateSaved()) return;
		fm.beginTransaction()
				.replace(R.id.fragmentContainer, DecoyFragment.unlocked())
				.addToBackStack(null)
				.commit();
	}

	private boolean hardenedPref(String key) {
		return uiPrefs.getBoolean(key, false);
	}

	private int hardenedCount() {
		int count = 0;
		if (hardenedPref(com.professor.zerion.android.security
				.HardenedModeEvaluator.PREF_HARDENED_BOOT)) count++;
		if (hardenedPref(com.professor.zerion.android.security
				.HardenedModeEvaluator.PREF_HARDENED_TAMPER)) count++;
		if (hardenedPref(com.professor.zerion.android.security
				.HardenedModeEvaluator.PREF_HARDENED_USB_PANIC)) count++;
		return count;
	}

	private void setupHardenedSwitches(View view) {
		hardenedBootSwitch = view.findViewById(R.id.st_hardened_boot_switch);
		hardenedTamperSwitch =
				view.findViewById(R.id.st_hardened_tamper_switch);
		hardenedUsbSwitch = view.findViewById(R.id.st_hardened_usb_switch);
		hardenedSummary = view.findViewById(R.id.hardened_mode_summary);
		refreshHardenedSummary();
		hardenedBootSwitch.setOnCheckedChangeListener((button, on) -> {
			if (button.isPressed()) {
				saveHardenedOption(button, com.professor.zerion.android
						.security.HardenedModeEvaluator.PREF_HARDENED_BOOT,
						on);
			}
		});
		hardenedTamperSwitch.setOnCheckedChangeListener((button, on) -> {
			if (button.isPressed()) {
				saveHardenedOption(button, com.professor.zerion.android
						.security.HardenedModeEvaluator.PREF_HARDENED_TAMPER,
						on);
			}
		});
		hardenedUsbSwitch.setOnCheckedChangeListener((button, on) -> {
			if (button.isPressed()) onUsbPanicToggled(on);
		});
	}

	private void saveHardenedOption(CompoundButton toggle, String key,
			boolean on) {
		if (refuseUnsavedSetting()) {
			revert(toggle, !on);
			return;
		}
		if (!uiPrefs.edit().putBoolean(key, on).commit()) {
			showToast(R.string.security_settings_not_saved);
			refreshHardenedSummary();
			return;
		}
		afterHardenedSaved();
	}

	private void onUsbPanicToggled(boolean on) {
		if (refuseUnsavedSetting()) {
			revert(hardenedUsbSwitch, !on);
			return;
		}
		if (!on) {
			saveUsbPanic(false, false);
			return;
		}
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.hardened_mode_usb_confirm_title)
				.setMessage(usbConfirmMessage(requireContext(),
						antiForensics.isDataTransferActive()))
				.setPositiveButton(
						R.string.hardened_mode_usb_confirm_action,
						(d, w) -> showUsbPanicScopeSheet())
				.setNegativeButton(android.R.string.cancel,
						(d, w) -> refreshHardenedSummary())
				.setOnCancelListener(d -> refreshHardenedSummary())
				.show();
	}

	private void showUsbPanicScopeSheet() {
		com.google.android.material.bottomsheet.BottomSheetDialog sheet =
				new ActionSheet(requireContext())
						.title(getString(
								R.string.hardened_mode_usb_scope_title))
						.option(R.string.hardened_mode_usb_scope_signout,
								false, () -> saveUsbPanic(true, false))
						.option(R.string.hardened_mode_usb_scope_wipe,
								false, () -> saveUsbPanic(true, true))
						.create();
		sheet.setOnDismissListener(d -> refreshHardenedSummary());
		sheet.show();
	}

	private void saveUsbPanic(boolean on, boolean wipes) {
		if (!isAdded()) return;
		if (refuseUnsavedSetting()) {
			refreshHardenedSummary();
			return;
		}
		boolean saved = uiPrefs.edit()
				.putBoolean(com.professor.zerion.android.security
						.HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, on)
				.putBoolean(com.professor.zerion.android.security
						.HardenedModeEvaluator
						.PREF_HARDENED_USB_PANIC_WIPE, wipes)
				.commit();
		if (!saved) {
			showToast(R.string.security_settings_not_saved);
			refreshHardenedSummary();
			return;
		}
		afterHardenedSaved();
	}

	private void afterHardenedSaved() {
		android.app.Activity activity = getActivity();
		if (activity instanceof com.professor.zerion.android.activity
				.ZerionActivity) {
			((com.professor.zerion.android.activity.ZerionActivity) activity)
					.armUsbPanicIfConfigured();
		}
		refreshHardenedSummary();
		if (usbPanicFailed(hardenedPref(com.professor.zerion.android.security
						.HardenedModeEvaluator.PREF_HARDENED_USB_PANIC),
				antiForensics.getUsbPanicState())) {
			Toast.makeText(requireContext(),
					R.string.hardened_mode_usb_panic_unavailable,
					Toast.LENGTH_LONG).show();
		}
	}

	private static void showStored(CompoundButton toggle, boolean on) {
		toggle.setPressed(false);
		toggle.setChecked(on);
	}

	static boolean usbPanicFailed(boolean usbPanicOn,
			com.professor.zerion.android.security.AntiForensics.UsbPanicState
					state) {
		return usbPanicOn && state != com.professor.zerion.android.security
				.AntiForensics.UsbPanicState.ARMED;
	}

	private void refreshHardenedSummary() {
		if (hardenedSummary == null || !isAdded()) return;
		boolean usbPanicOn = hardenedPref(com.professor.zerion.android
				.security.HardenedModeEvaluator.PREF_HARDENED_USB_PANIC);
		showStored(hardenedBootSwitch, hardenedPref(com.professor.zerion
				.android.security.HardenedModeEvaluator.PREF_HARDENED_BOOT));
		showStored(hardenedTamperSwitch, hardenedPref(com.professor.zerion
				.android.security.HardenedModeEvaluator
				.PREF_HARDENED_TAMPER));
		showStored(hardenedUsbSwitch, usbPanicOn);
		boolean failed = usbPanicFailed(usbPanicOn,
				antiForensics.getUsbPanicState());
		hardenedSummary.setText(failed
				? getString(R.string.hardened_mode_usb_panic_unavailable)
				: "");
		hardenedSummary.setVisibility(failed ? View.VISIBLE : View.GONE);
		android.app.Activity activity = getActivity();
		if (activity instanceof SettingsActivity && isResumed()) {
			((SettingsActivity) activity).showHeaderChip(this,
					getString(R.string.hardened_mode_summary_format,
							hardenedCount()),
					failed ? R.drawable.ic_dot_warning
							: hardenedCount() == 0 ? 0
							: R.drawable.ic_dot_success);
		}
	}

	@Override
	public void onResume() {
		super.onResume();
		refreshHardenedSummary();
		decoyValue.setText(com.professor.zerion.android.decoy.DecoyConfig
				.isEnabled(requireContext())
				? R.string.st_value_on : R.string.off);
	}

	private void showWipeOnFailedLoginsDialog() {
		new com.professor.zerion.android.security.SecureAlertDialogBuilder(
				requireContext())
				.setTitle(R.string.pref_wipe_on_failed_logins_confirm_title)
				.setMessage(R.string.pref_wipe_on_failed_logins_confirm_message)
				.setPositiveButton(
						R.string.pref_wipe_on_failed_logins_confirm_button,
						(d, w) -> saveWipeOnFailedLogins(true))
				.setNegativeButton(android.R.string.cancel,
						(d, w) -> wipeOnFailedLoginsSwitch.setChecked(false))
				.setOnCancelListener(
						d -> wipeOnFailedLoginsSwitch.setChecked(false))
				.show();
	}

	private void showVideoCallsBetaDialog() {
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.video_calls_beta_warning_title)
				.setMessage(R.string.video_calls_beta_warning_message)
				.setCancelable(false)
				.setPositiveButton(R.string.video_calls_beta_enable,
						(dialog, which) -> {
					profilePrefs.edit().putBoolean(PREF_VIDEO_CALLS_ENABLED,
							true).apply();
					if (voiceCallsSwitch != null
							&& !voiceCallsSwitch.isChecked()) {
						voiceCallsSwitch.setChecked(true);
						profilePrefs.edit().putBoolean(
								PREF_VOICE_CALLS_ENABLED, true).apply();
					}
				})
				.setNegativeButton(R.string.cancel, (dialog, which) -> {
					if (videoCallsSwitch != null) {
						videoCallsSwitch.setChecked(false);
					}
				})
				.show();
	}

	static String usbConfirmMessage(Context context, boolean connectedNow) {
		String message =
				context.getString(R.string.hardened_mode_usb_confirm_message);
		if (!connectedNow) return message;
		return message + "\n\n" + context.getString(
				R.string.hardened_mode_usb_connected_warning);
	}

	private void setupAppLockSwitch() {
		if (hasScreenLock(requireActivity())) {
			lockSwitch.setEnabled(true);
			viewModel.getScreenLockEnabled().observe(getViewLifecycleOwner(), enabled -> {
				lockSwitch.setOnCheckedChangeListener(null);
				lockSwitch.setChecked(enabled);
				lockTimeoutCard.setEnabled(enabled);
				lockTimeoutCard.setAlpha(enabled ? 1.0f : 0.6f);
				updateTimeoutActionRow();
				lockSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
					if (buttonView.isPressed()) {
						viewModel.settingsStore.putBoolean(PREF_SCREEN_LOCK, isChecked);
					}
				});
			});
		} else {
			lockSwitch.setEnabled(false);
			lockSwitch.setChecked(false);
			lockTimeoutCard.setEnabled(false);
			lockTimeoutCard.setAlpha(0.6f);
			updateTimeoutActionRow();
		}
	}

	private void observeSettings() {
		boolean screenshotProtection = uiPrefs.getBoolean(
				PREF_SCREENSHOT_PROTECTION, true);
		screenshotProtectionSwitch.setChecked(screenshotProtection);

		viewModel.getScreenLockTimeout().observe(getViewLifecycleOwner(), timeout -> {
			updateTimeoutDisplay(timeout);
			updateTimeoutActionRow();
		});
		viewModel.getScreenLockSignOut().observe(getViewLifecycleOwner(),
				signOut -> lockTimeoutActionValue.setText(
						LockTimeoutAction.summary(Boolean.TRUE.equals(signOut))));
	}

	private boolean timeoutActionApplies() {
		String timeout = viewModel.getScreenLockTimeout().getValue();
		return lockSwitch.isEnabled() && lockSwitch.isChecked()
				&& timeout != null && !timeout.equals(
				getString(R.string.pref_lock_timeout_value_never));
	}

	private void updateTimeoutActionRow() {
		boolean applies = timeoutActionApplies();
		lockTimeoutActionCard.setEnabled(applies);
		lockTimeoutActionCard.setAlpha(applies ? 1.0f : 0.6f);
	}

	private void showTimeoutActionDialog() {
		if (!timeoutActionApplies()) return;
		String[] entries = {
				getString(R.string.pref_lock_timeout_action_lock),
				getString(R.string.pref_lock_timeout_action_sign_out)};
		boolean signOut = Boolean.TRUE.equals(
				viewModel.getScreenLockSignOut().getValue());
		new ActionSheet(requireContext())
				.title(getString(R.string.pref_lock_timeout_action_title))
				.subtitle(getString(R.string.sz_lock_timeout_action_explained))
				.option(entries[0], !signOut, () -> viewModel.settingsStore
						.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, false))
				.option(entries[1], signOut, () -> viewModel.settingsStore
						.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, true))
				.show();
	}

	private void setupSignOutTileRow(View view) {
		View row = view.findViewById(R.id.sz_sign_out_tile_card);
		TextView summary = view.findViewById(R.id.sz_sign_out_tile_summary);
		boolean canAsk = SDK_INT >= 33;
		summary.setText(canAsk ? R.string.sz_tile_row_summary_add
				: R.string.sz_tile_row_summary_manual);
		view.findViewById(R.id.sz_sign_out_tile_chevron).setVisibility(
				canAsk ? View.VISIBLE : View.GONE);
		if (canAsk) {
			row.setOnClickListener(v -> askToAddSignOutTile());
		} else {
			row.setOnClickListener(null);
			row.setClickable(false);
			row.setFocusable(false);
		}
	}

	@RequiresApi(33)
	private void askToAddSignOutTile() {
		Context context = requireContext().getApplicationContext();
		StatusBarManager bar = context.getSystemService(StatusBarManager.class);
		if (bar == null) return;
		try {
			bar.requestAddTileService(SignOutTile.component(context),
					getString(R.string.sign_out_button),
					Icon.createWithResource(context,
							R.drawable.sz_ic_tile_sign_out),
					context.getMainExecutor(),
					result -> {
						if (!isAdded()) return;
						if (result == StatusBarManager
								.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
							showToast(R.string.sz_tile_added);
						} else if (result == StatusBarManager
								.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
							showToast(R.string.sz_tile_already_added);
						}
					});
		} catch (RuntimeException ignored) {
		}
	}

	private void updateTimeoutDisplay(String timeout) {
		String never = getString(R.string.pref_lock_timeout_value_never);
		if (timeout.equals(never)) {
			lockTimeoutValue.setText(R.string.pref_lock_timeout_never_summary);
		} else {

			for (int i = 0; i < timeoutValues.length; i++) {
				if (timeoutValues[i].equals(timeout)) {
					lockTimeoutValue.setText(timeoutEntries[i]);
					break;
				}
			}
		}
	}

	private void showTimeoutDialog() {
		if (!lockSwitch.isChecked()) {
			return;
		}

		String currentValue = viewModel.getScreenLockTimeout().getValue();
		if (currentValue == null) currentValue = timeoutValues[0];
		int selectedIndex = 0;
		for (int i = 0; i < timeoutValues.length; i++) {
			if (timeoutValues[i].equals(currentValue)) {
				selectedIndex = i;
				break;
			}
		}

		ActionSheet sheet = new ActionSheet(requireContext())
				.title(getString(R.string.pref_lock_timeout_title));
		for (int i = 0; i < timeoutEntries.length; i++) {
			String newValue = timeoutValues[i];
			sheet.option(timeoutEntries[i], i == selectedIndex, () -> {
				viewModel.settingsStore.putString(PREF_SCREEN_LOCK_TIMEOUT,
						newValue);
				updateTimeoutDisplay(newValue);
			});
		}
		sheet.show();
	}

	private static final long[] DEFAULT_TIMER_VALUES =
			{-1L, 86400000L, 604800000L, 2419200000L};

	private void updateDefaultTimerDisplay() {
		long value = profilePrefs.getLong("default_disappearing_timer", -1L);
		String[] labels = getResources().getStringArray(
				R.array.default_timer_labels);
		String text = labels[0];
		if (value > 0) {
			text = com.professor.zerion.android.conversation.DisappearingTimers
					.label(requireContext(), value);
			for (int i = 1; i < DEFAULT_TIMER_VALUES.length; i++) {
				if (DEFAULT_TIMER_VALUES[i] == value) {
					text = labels[i];
					break;
				}
			}
		}
		defaultTimerValue.setText(text);
	}

	private void showDefaultTimerDialog() {
		String[] presets = getResources().getStringArray(
				R.array.default_timer_labels);
		String[] entries = java.util.Arrays.copyOf(presets, presets.length + 1);
		entries[presets.length] = getString(R.string.dialog_disappearing_custom);
		long stored = profilePrefs.getLong("default_disappearing_timer", -1L);
		int selectedIndex = stored > 0 ? presets.length : 0;
		for (int i = 0; i < DEFAULT_TIMER_VALUES.length; i++) {
			if (DEFAULT_TIMER_VALUES[i] == stored) {
				selectedIndex = i;
				break;
			}
		}

		ActionSheet sheet = new ActionSheet(requireContext())
				.title(getString(R.string.pref_default_disappearing_title));
		for (int i = 0; i < entries.length; i++) {
			int which = i;
			sheet.option(entries[i], i == selectedIndex, () -> {
				if (which == presets.length) {
					com.professor.zerion.android.conversation
							.DisappearingTimers.showCustomPicker(
							requireContext(), stored,
							this::storeDefaultTimer);
					return;
				}
				storeDefaultTimer(DEFAULT_TIMER_VALUES[which]);
			});
		}
		sheet.show();
	}

	private void storeDefaultTimer(long value) {
		if (!isAdded()) return;
		profilePrefs.edit().putLong("default_disappearing_timer", value)
				.apply();
		updateDefaultTimerDisplay();
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.security_settings_title);
	}

	private void updateWipePasswordSummary() {
		WipePasswordManager mgr = getWipePasswordManager();
		if (mgr != null && mgr.isWipePasswordEnabled()) {
			wipePasswordSummary.setText(R.string.wipe_password_summary_enabled);
		} else {
			wipePasswordSummary.setText(R.string.wipe_password_summary_disabled);
		}
	}

	private void showWipePasswordSetDialog() {
		View dialogView = getLayoutInflater().inflate(R.layout.dialog_password, null);
		TextInputLayout passwordLayout1 = dialogView.findViewById(R.id.password_layout_1);
		TextInputLayout passwordLayout2 = dialogView.findViewById(R.id.password_layout_2);
		TextInputEditText passwordInput1 = dialogView.findViewById(R.id.password_input_1);
		TextInputEditText passwordInput2 = dialogView.findViewById(R.id.password_input_2);
		TextView warningText = dialogView.findViewById(R.id.warning_text);

		if (passwordLayout1 != null) passwordLayout1.setHint(getString(R.string.wipe_password_enter));
		if (passwordLayout2 != null) passwordLayout2.setHint(getString(R.string.wipe_password_confirm));

		TextView messageText = dialogView.findViewById(R.id.password_message);
		if (messageText != null) {
			messageText.setText(R.string.wipe_password_dialog_message);
			messageText.setVisibility(View.VISIBLE);
		}

		if (warningText != null) {
			warningText.setText(R.string.wipe_password_warning);
			warningText.setVisibility(View.VISIBLE);
		}

		android.widget.CheckBox showWipePwd =
				dialogView.findViewById(R.id.show_password_checkbox);
		if (showWipePwd != null && passwordInput1 != null && passwordInput2 != null) {
			showWipePwd.setOnCheckedChangeListener((btn, checked) -> {
				int type = checked
						? android.text.InputType.TYPE_CLASS_TEXT
								| android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
						: android.text.InputType.TYPE_CLASS_TEXT
								| android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD;
				passwordInput1.setInputType(type);
				passwordInput2.setInputType(type);
				passwordInput1.setSelection(passwordInput1.length());
				passwordInput2.setSelection(passwordInput2.length());
			});
		}

		androidx.appcompat.app.AlertDialog wdlg =
				new SecureAlertDialogBuilder(requireContext())
						.fitAboveKeyboard()
						.setTitle(R.string.wipe_password_dialog_title)
						.setView(dialogView)
						.setPositiveButton(R.string.set, null)
						.setNegativeButton(R.string.cancel, null)
						.create();
		wdlg.setOnShowListener(dd -> wdlg.getButton(
				androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(x -> {
					char[] pw1 = null;
					char[] pw2 = null;
					try {
						CharSequence t1 = passwordInput1 != null ? passwordInput1.getText() : null;
						CharSequence t2 = passwordInput2 != null ? passwordInput2.getText() : null;
						pw1 = t1 != null && t1.length() > 0 ? new char[t1.length()] : null;
						pw2 = t2 != null && t2.length() > 0 ? new char[t2.length()] : null;
						if (pw1 == null || pw2 == null) {
							showToast(R.string.wipe_password_too_short);
							return;
						}
						for (int i = 0; i < t1.length(); i++) pw1[i] = t1.charAt(i);
						for (int i = 0; i < t2.length(); i++) pw2[i] = t2.charAt(i);

						char[] normal = com.professor.zerion.android.account
								.PasswordSanitizer.sanitize(pw1);
						int normalLength = normal.length;
						java.util.Arrays.fill(normal, '\0');
						if (normalLength < 4) {
							showToast(R.string.wipe_password_too_short);
							return;
						}

						if (!com.professor.zerion.android.login
								.AccountPasswordPolicy.sameNormalForm(pw1, pw2)) {
							showToast(R.string.wipe_password_mismatch);
							return;
						}

						if (passwordInput1 != null && passwordInput1.getText() != null) passwordInput1.getText().clear();
						if (passwordInput2 != null && passwordInput2.getText() != null) passwordInput2.getText().clear();
						wdlg.dismiss();
						WipePasswordManager mgr = getWipePasswordManager();
						final char[] pwToSet = pw1;
						kdfExecutor.execute(() -> {
							boolean ok = mgr != null
									&& mgr.setWipePassword(pwToSet);
							java.util.Arrays.fill(pwToSet, '\0');
							mainHandler.post(() -> {
								if (!isAdded()) return;
								if (ok) {
									showToast(R.string.wipe_password_set_success);
									updateWipePasswordSummary();
								} else {
									showToast(R.string.wipe_password_set_failed);
								}
							});
						});
						pw1 = null;
					} finally {
						if (pw1 != null) java.util.Arrays.fill(pw1, '\0');
						if (pw2 != null) java.util.Arrays.fill(pw2, '\0');
					}
				}));
		wdlg.show();
	}

	private void showWipePasswordRemoveDialog() {
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wipe_password_remove_title)
				.setMessage(R.string.wipe_password_remove_message)
				.setIcon(R.drawable.ic_warning)
				.setPositiveButton(R.string.remove, (dialog, which) -> {
					WipePasswordManager mgr = getWipePasswordManager();
					if (mgr != null && mgr.removeWipePassword()) {
						showToast(R.string.wipe_password_remove_success);
						updateWipePasswordSummary();
					} else {
						showToast(R.string.wipe_password_remove_failed);
					}
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void showToast(int messageResId) {
		android.widget.Toast.makeText(requireContext(), messageResId,
				android.widget.Toast.LENGTH_SHORT).show();
	}

}
