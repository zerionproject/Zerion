package com.professor.zerion.android.settings;

import android.app.Activity;
import android.content.SharedPreferences;
import android.widget.CompoundButton;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.security.AntiForensics;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.util.ActionSheet;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public final class UsbPanicSwitch {

	public interface Guard {
		AntiForensics antiForensics();
	}

	public interface PasswordAsk {
		void ask(Runnable granted, Runnable refused);
	}

	private final Fragment host;
	private final SharedPreferences uiPrefs;
	private final Guard guard;
	private final Runnable refresh;
	@Nullable
	private final PasswordAsk passwordAsk;
	private final StoredToggle stored = new StoredToggle();

	public UsbPanicSwitch(Fragment host, SharedPreferences uiPrefs,
			Guard guard, Runnable refresh) {
		this(host, uiPrefs, guard, refresh, null);
	}

	public UsbPanicSwitch(Fragment host, SharedPreferences uiPrefs,
			Guard guard, Runnable refresh, @Nullable PasswordAsk passwordAsk) {
		this.host = host;
		this.uiPrefs = uiPrefs;
		this.guard = guard;
		this.refresh = refresh;
		this.passwordAsk = passwordAsk;
	}

	public static boolean isOn(SharedPreferences uiPrefs) {
		return uiPrefs.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false);
	}

	public static boolean wipes(SharedPreferences uiPrefs) {
		return uiPrefs.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false);
	}

	public boolean failed() {
		return SecurityFragment.usbPanicFailed(isOn(uiPrefs),
				guard.antiForensics().getUsbPanicState());
	}

	public void bind(CompoundButton toggle) {
		stored.bind(toggle, this::toggled);
	}

	public void show(CompoundButton toggle, boolean on) {
		stored.show(toggle, on);
	}

	private void toggled(CompoundButton toggle, boolean on) {
		if (refuseUnsavedSetting()) {
			show(toggle, !on);
			return;
		}
		PasswordAsk ask = passwordAsk;
		if (ask == null) {
			change(on);
			return;
		}
		ask.ask(() -> change(on), refresh);
	}

	private void change(boolean on) {
		if (!host.isAdded()) return;
		if (!on) {
			save(false, false);
			return;
		}
		new SecureAlertDialogBuilder(host.requireContext())
				.setTitle(R.string.hardened_mode_usb_confirm_title)
				.setMessage(SecurityFragment.usbConfirmMessage(
						host.requireContext(),
						guard.antiForensics().isDataTransferActive()))
				.setPositiveButton(
						R.string.hardened_mode_usb_confirm_action,
						(d, w) -> showScopeSheet())
				.setNegativeButton(android.R.string.cancel,
						(d, w) -> refresh.run())
				.setOnCancelListener(d -> refresh.run())
				.show();
	}

	private void showScopeSheet() {
		ActionSheet choices = new ActionSheet(host.requireContext())
				.title(host.getString(R.string.hardened_mode_usb_scope_title));
		if (guard.antiForensics().isDataTransferActive()) {
			choices.subtitle(host.getString(R.string.set11_usb_connected_now));
		}
		BottomSheetDialog sheet = choices
				.option(R.string.hardened_mode_usb_scope_signout,
						false, () -> save(true, false))
				.option(R.string.hardened_mode_usb_scope_wipe,
						false, () -> save(true, true))
				.create();
		sheet.setOnDismissListener(d -> refresh.run());
		sheet.show();
	}

	private void save(boolean on, boolean wipes) {
		if (!host.isAdded()) return;
		if (refuseUnsavedSetting()) {
			refresh.run();
			return;
		}
		boolean saved = uiPrefs.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, on)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						wipes)
				.commit();
		if (!saved) {
			toast(R.string.security_settings_not_saved, Toast.LENGTH_SHORT);
			refresh.run();
			return;
		}
		afterSaved();
	}

	public void afterSaved() {
		Activity activity = host.getActivity();
		if (activity instanceof ZerionActivity) {
			((ZerionActivity) activity).armUsbPanicIfConfigured();
		}
		refresh.run();
		if (failed()) {
			toast(R.string.hardened_mode_usb_panic_unavailable,
					Toast.LENGTH_LONG);
		}
	}

	private boolean refuseUnsavedSetting() {
		if (!AppModule.isSecureStorageFailed()) return false;
		toast(R.string.security_settings_not_saved, Toast.LENGTH_SHORT);
		return true;
	}

	private void toast(int text, int length) {
		if (!host.isAdded()) return;
		Toast.makeText(host.requireContext(), text, length).show();
	}
}
