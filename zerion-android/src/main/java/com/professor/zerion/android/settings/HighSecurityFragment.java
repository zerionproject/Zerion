package com.professor.zerion.android.settings;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.professor.zerion.R;
import com.professor.zerion.android.AndroidComponent;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.conversation.DisappearingTimers;
import com.professor.zerion.android.login.BruteForceProtection;
import com.professor.zerion.android.security.AntiForensics;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.security.SecureBootGuard;
import com.professor.zerion.android.settings.HighSecurity.Item;
import com.professor.zerion.android.settings.HighSecurity.Plan;
import com.professor.zerion.android.settings.HighSecurity.Snapshot;
import com.professor.zerion.android.settings.HighSecurity.Status;
import com.professor.zerion.android.settings.HighSecurityStores.Result;
import com.professor.zerion.android.util.UiUtils;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.db.DbException;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;

import static com.professor.zerion.android.AppModule.getAndroidComponent;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class HighSecurityFragment extends Fragment {

	static final String PREF_DEFAULT_TIMER = "default_disappearing_timer";
	static final long DISAPPEARING_WEEK = 604800000L;

	interface Checks {

		boolean tamperCheckPasses();

		boolean hasScreenLock();

		boolean usbConnected();

		boolean usbPanicFailed();
	}

	@Nullable
	HighSecurityStores stores;
	@Nullable
	Executor background;
	@Nullable
	Executor io;
	@Nullable
	Checks checks;
	@Nullable
	AccountManager accountManager;
	@Nullable
	BruteForceProtection bruteForce;

	private final StoredToggle toggles = new StoredToggle();
	private final Handler main = new Handler(Looper.getMainLooper());
	private final Map<Item, View> rows = new EnumMap<>(Item.class);

	@Nullable
	private Snapshot snapshot;
	@Nullable
	private Boolean tamperKnown;
	private boolean tamperPasses = true;
	private boolean screenLock = true;
	private boolean busy;
	private Set<Item> unsaved = Collections.emptySet();

	private MaterialSwitch mainSwitch;
	private TextView statusText;
	private TextView statusDetail;
	private View reapply;
	private MaterialSwitch erasePasswords;
	private MaterialSwitch eraseUsb;
	private MaterialSwitch disappearing;
	private TextView disappearingSummary;

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		AndroidComponent c = getAndroidComponent(context);
		if (stores == null) {
			stores = new HighSecurityStores(c.settingsManager(),
					c.uiPreferences(), c.profilePreferences());
		}
		if (background == null) background = c.databaseExecutor();
		if (io == null) io = c.ioExecutor();
		if (accountManager == null) accountManager = c.accountManager();
		if (bruteForce == null) bruteForce = c.bruteForceProtection();
		if (checks == null) {
			checks = new DeviceChecks(context.getApplicationContext(),
					c.antiForensics(), c.uiPreferences());
		}
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_settings_high_security,
				container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		mainSwitch = view.findViewById(R.id.hs_switch);
		statusText = view.findViewById(R.id.hs_status);
		statusDetail = view.findViewById(R.id.hs_status_detail);
		reapply = view.findViewById(R.id.hs_reapply);
		erasePasswords = view.findViewById(R.id.hs_erase_passwords_switch);
		eraseUsb = view.findViewById(R.id.hs_erase_usb_switch);
		disappearing = view.findViewById(R.id.hs_disappearing_switch);
		disappearingSummary = view.findViewById(R.id.hs_disappearing_summary);

		ViewGroup list = view.findViewById(R.id.hs_items);
		LayoutInflater inflater = LayoutInflater.from(view.getContext());
		for (Item item : Item.values()) {
			View row = inflater.inflate(R.layout.hs_item_row, list, false);
			((TextView) row.findViewById(R.id.hs_item_title))
					.setText(titleOf(item));
			((TextView) row.findViewById(R.id.hs_item_why))
					.setText(whyOf(item));
			list.addView(row);
			rows.put(item, row);
		}

		toggles.bind(mainSwitch, this::mainToggled);
		reapply.setOnClickListener(v -> confirmTurnOn(true));
		toggles.bind(erasePasswords, this::erasePasswordsToggled);
		toggles.bind(eraseUsb, this::eraseUsbToggled);
		toggles.bind(disappearing, this::disappearingToggled);
		showEraseOptions();
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.hs_title);
	}

	@Override
	public void onResume() {
		super.onResume();
		load();
	}

	@StringRes
	static int titleOf(Item item) {
		switch (item) {
			case APP_LOCK:
				return R.string.pref_lock_title;
			case LOCK_TIMEOUT:
				return R.string.pref_lock_timeout_title;
			case SIGN_OUT_ON_TIMEOUT:
				return R.string.pref_lock_timeout_action_title;
			case SCREENSHOTS:
				return R.string.pref_screenshot_protection_title;
			case TAMPER_CHECK:
				return R.string.hardened_mode_tamper_label;
			case USB_SIGN_OUT:
				return R.string.hs_item_usb;
			case COVER_TRAFFIC:
				return R.string.cover_traffic_title;
			case TYPING:
				return R.string.pref_typing_indicators_title;
			case QUICK_REPLY:
				return R.string.notify_quick_reply_title;
			default:
				return R.string.pref_video_calls_title;
		}
	}

	@StringRes
	static int whyOf(Item item) {
		switch (item) {
			case APP_LOCK:
				return R.string.hs_why_app_lock;
			case LOCK_TIMEOUT:
				return R.string.hs_why_lock_timeout;
			case SIGN_OUT_ON_TIMEOUT:
				return R.string.hs_why_sign_out;
			case SCREENSHOTS:
				return R.string.hs_why_screenshots;
			case TAMPER_CHECK:
				return R.string.hs_why_tamper;
			case USB_SIGN_OUT:
				return R.string.hs_why_usb;
			case COVER_TRAFFIC:
				return R.string.hs_why_cover;
			case TYPING:
				return R.string.hs_why_typing;
			case QUICK_REPLY:
				return R.string.hs_why_quick_reply;
			default:
				return R.string.hs_why_video;
		}
	}

	static String describe(Context ctx, Item item, String value) {
		if (item == Item.LOCK_TIMEOUT) {
			String[] entries = ctx.getResources().getStringArray(
					R.array.pref_key_lock_timeout_entries);
			String[] values = ctx.getResources().getStringArray(
					R.array.pref_key_lock_timeout_values);
			for (int i = 0; i < values.length && i < entries.length; i++) {
				if (values[i].equals(value)) return entries[i];
			}
			return value;
		}
		boolean on = Boolean.parseBoolean(value);
		if (item == Item.SIGN_OUT_ON_TIMEOUT) {
			return ctx.getString(on ? R.string.pref_lock_timeout_action_sign_out
					: R.string.pref_lock_timeout_action_lock);
		}
		return ctx.getString(on ? R.string.st_value_on : R.string.off);
	}

	@StringRes
	static int statusLabel(@Nullable Status status, boolean screenLock) {
		if (status == null || !status.on) return R.string.hs_status_off;
		if (status.changed()) return R.string.hs_status_changed;
		return limited(status, screenLock) ? R.string.hs_status_on_limited
				: R.string.hs_status_on;
	}

	static boolean limited(Status status, boolean screenLock) {
		return status.on && (!status.notUsed.isEmpty() || !screenLock);
	}

	private HighSecurityStores stores() {
		HighSecurityStores s = stores;
		if (s == null) throw new IllegalStateException();
		return s;
	}

	private Checks checks() {
		Checks c = checks;
		if (c == null) throw new IllegalStateException();
		return c;
	}

	private void run(Runnable task) {
		Executor e = background;
		if (e == null) throw new IllegalStateException();
		e.execute(task);
	}

	private void onIo(Runnable task) {
		Executor e = io;
		if (e == null) throw new IllegalStateException();
		e.execute(task);
	}

	private void load() {
		HighSecurityStores s = stores();
		Checks c = checks();
		screenLock = safely(c::hasScreenLock);
		if (tamperKnown == null) {
			onIo(() -> {
				boolean passes = passes(c);
				main.post(() -> {
					tamperKnown = passes;
					tamperPasses = passes;
					if (isAdded() && getView() != null && snapshot != null) {
						show(snapshot);
					}
				});
			});
		}
		run(() -> {
			Snapshot read;
			try {
				read = s.read();
			} catch (DbException | RuntimeException e) {
				read = null;
			}
			Snapshot loaded = read;
			main.post(() -> {
				if (!isAdded() || getView() == null) return;
				show(loaded);
			});
		});
	}

	private static boolean passes(Checks c) {
		try {
			return c.tamperCheckPasses();
		} catch (RuntimeException e) {
			return false;
		}
	}

	private Set<Item> unavailable(boolean passes) {
		return passes ? Collections.emptySet() : EnumSet.of(Item.TAMPER_CHECK);
	}

	private void show(@Nullable Snapshot s) {
		snapshot = s;
		showEraseOptions();
		if (s == null) {
			mainSwitch.setEnabled(false);
			statusText.setText(R.string.hs_status_off);
			statusDetail.setText(R.string.hs_status_unknown);
			reapply.setVisibility(View.GONE);
			for (View row : rows.values()) {
				((TextView) row.findViewById(R.id.hs_item_value)).setText("");
				row.findViewById(R.id.hs_item_note).setVisibility(View.GONE);
			}
			showChip(null);
			return;
		}
		Status status = HighSecurity.status(s);
		mainSwitch.setEnabled(true);
		toggles.show(mainSwitch, status.on);
		statusText.setText(statusLabel(status, screenLock));
		if (status.changed()) {
			int n = status.loosened.size();
			statusDetail.setText(getResources().getQuantityString(
					R.plurals.hs_status_changed_detail, n, n));
		} else if (limited(status, screenLock)) {
			statusDetail.setText(R.string.hs_status_on_limited_detail);
		} else {
			statusDetail.setText(status.on ? R.string.hs_status_on_detail
					: R.string.hs_status_off_detail);
		}
		reapply.setVisibility(status.changed() ? View.VISIBLE : View.GONE);
		for (Item item : Item.values()) showRow(item, s, status);
		showChip(status);
	}

	private void showRow(Item item, Snapshot s, Status status) {
		View row = rows.get(item);
		if (row == null) return;
		String value = s.value(item);
		((TextView) row.findViewById(R.id.hs_item_value)).setText(
				describe(requireContext(), item, value));
		TextView note = row.findViewById(R.id.hs_item_note);
		int text = noteFor(item, value, status);
		if (text == 0) {
			note.setVisibility(View.GONE);
		} else {
			note.setText(text);
			note.setVisibility(View.VISIBLE);
		}
	}

	@StringRes
	private int noteFor(Item item, String value, Status status) {
		if (status.on && status.loosened.contains(item)) {
			return unsaved.contains(item) ? R.string.hs_note_not_saved
					: R.string.hs_note_changed;
		}
		Checks c = checks();
		if (item == Item.TAMPER_CHECK && (status.notUsed.contains(item)
				|| (!status.on && !tamperPasses))) {
			return R.string.hs_note_not_used;
		}
		if ((item == Item.APP_LOCK || item == Item.SIGN_OUT_ON_TIMEOUT)
				&& !screenLock) {
			return R.string.hs_note_needs_screen_lock;
		}
		if (item == Item.USB_SIGN_OUT && Boolean.parseBoolean(value)
				&& safely(c::usbPanicFailed)) {
			return R.string.hardened_mode_usb_panic_unavailable;
		}
		return 0;
	}

	private interface Check {
		boolean test();
	}

	private static boolean safely(Check check) {
		try {
			return check.test();
		} catch (RuntimeException e) {
			return false;
		}
	}

	private void showChip(@Nullable Status status) {
		Activity activity = getActivity();
		if (!(activity instanceof SettingsActivity) || !isResumed()) return;
		int dot = status == null || !status.on ? 0
				: status.changed() || limited(status, screenLock)
				? R.drawable.ic_dot_warning : R.drawable.ic_dot_success;
		((SettingsActivity) activity).showHeaderChip(this,
				getString(statusLabel(status, screenLock)), dot);
	}

	private boolean refuseUnsavedSetting() {
		if (!AppModule.isSecureStorageFailed()) return false;
		toast(R.string.security_settings_not_saved);
		return true;
	}

	private void toast(@StringRes int text) {
		if (!isAdded()) return;
		Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show();
	}

	private void mainToggled(CompoundButton toggle, boolean on) {
		Snapshot s = snapshot;
		if (busy || s == null || refuseUnsavedSetting()) {
			toggles.show(toggle, s != null && s.on());
			return;
		}
		withAccountPassword(() -> {
			if (on) confirmTurnOn(false);
			else askRestore();
		}, this::showSwitchAsStored);
	}

	private void showSwitchAsStored() {
		if (busy || !isAdded() || getView() == null) return;
		Snapshot s = snapshot;
		toggles.show(mainSwitch, s != null && s.on());
	}

	private void appendLines(StringBuilder text, Map<Item, String> values) {
		for (Map.Entry<Item, String> e : values.entrySet()) {
			text.append("\n\u2022 ").append(getString(R.string.hs_value_line,
					getString(titleOf(e.getKey())),
					describe(requireContext(), e.getKey(), e.getValue())));
		}
	}

	String changesMessage(Snapshot s, boolean passes) {
		Plan plan = HighSecurity.turnOn(s, unavailable(passes));
		StringBuilder text = new StringBuilder();
		if (plan.writes.isEmpty()) {
			text.append(getString(R.string.hs_confirm_on_nothing));
		} else {
			text.append(getString(R.string.hs_confirm_on_intro));
			appendLines(text, plan.writes);
		}
		if (plan.writes.containsKey(Item.SIGN_OUT_ON_TIMEOUT)) {
			text.append("\n\n").append(getString(
					R.string.hs_confirm_on_sign_out));
		}
		if (plan.writes.containsKey(Item.COVER_TRAFFIC)) {
			text.append("\n\n").append(getString(R.string.hs_confirm_on_cover));
		}
		if (plan.writes.containsKey(Item.USB_SIGN_OUT)
				&& safely(checks()::usbConnected)) {
			text.append("\n\n").append(getString(
					R.string.hs_confirm_on_usb_connected));
		}
		return text.toString();
	}

	private void confirmTurnOn(boolean again) {
		Snapshot s = snapshot;
		if (busy || s == null || !isAdded() || refuseUnsavedSetting()) {
			showSwitchAsStored();
			return;
		}
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(again ? R.string.hs_confirm_again_title
						: R.string.hs_confirm_on_title)
				.setMessage(changesMessage(s, tamperPasses))
				.setPositiveButton(again ? R.string.hs_confirm_again_action
						: R.string.hs_confirm_on_action, (d, w) -> turnOn())
				.setNegativeButton(R.string.cancel, null)
				.setOnDismissListener(d -> showSwitchAsStored())
				.show();
	}

	private void turnOn() {
		if (busy || !isAdded()) return;
		busy = true;
		HighSecurityStores s = stores();
		Checks c = checks();
		Boolean known = tamperKnown;
		run(() -> {
			boolean passes = known != null ? known : passes(c);
			Result result = s.turnOn(unavailable(passes));
			Set<Item> notSaved = s.unsaved();
			main.post(() -> afterWrite(result, notSaved));
		});
	}

	String restoreMessage(Snapshot s) {
		Plan plan = HighSecurity.turnOff(s, true);
		StringBuilder text = new StringBuilder(getString(
				R.string.hs_off_message));
		text.append("\n\n");
		if (plan.writes.isEmpty()) {
			text.append(getString(R.string.hs_off_nothing));
		} else {
			text.append(getString(R.string.hs_off_changes));
			appendLines(text, plan.writes);
		}
		boolean phoneWide = false;
		for (Item item : plan.writes.keySet()) phoneWide |= item.phoneWide();
		if (phoneWide) {
			text.append("\n\n").append(getString(R.string.hs_off_phone_wide));
		}
		if (!plan.kept.isEmpty()) {
			text.append("\n\n").append(getString(R.string.hs_off_kept));
			for (Item item : plan.kept) {
				text.append("\n\u2022 ").append(getString(titleOf(item)));
			}
		}
		return text.toString();
	}

	private void askRestore() {
		Snapshot s = snapshot;
		if (!isAdded() || s == null) {
			showSwitchAsStored();
			return;
		}
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.hs_off_title)
				.setMessage(restoreMessage(s))
				.setPositiveButton(R.string.hs_off_restore,
						(d, w) -> turnOff(true))
				.setNegativeButton(R.string.hs_off_keep,
						(d, w) -> turnOff(false))
				.setNeutralButton(R.string.cancel, null)
				.setOnDismissListener(d -> showSwitchAsStored())
				.show();
	}

	private void turnOff(boolean restore) {
		if (busy || !isAdded()) return;
		busy = true;
		HighSecurityStores s = stores();
		run(() -> {
			Result result = s.turnOff(restore);
			Set<Item> notSaved = s.unsaved();
			main.post(() -> afterWrite(result, notSaved));
		});
	}

	private void afterWrite(Result result, Set<Item> notSaved) {
		busy = false;
		unsaved = notSaved;
		if (!isAdded()) return;
		if (result == Result.NOT_SAVED) {
			toast(R.string.security_settings_not_saved);
		} else if (result == Result.PARTLY) {
			toast(R.string.hs_saved_partly);
		}
		applyNow();
		if (getView() != null) load();
	}

	private void applyNow() {
		Activity activity = getActivity();
		if (activity == null) return;
		try {
			getAndroidComponent(activity).securityManager()
					.applyScreenshotProtection(activity);
		} catch (RuntimeException ignored) {
		}
		if (activity instanceof ZerionActivity) {
			((ZerionActivity) activity).armUsbPanicIfConfigured();
		}
	}

	private BruteForceProtection bruteForce() {
		BruteForceProtection b = bruteForce;
		if (b == null) throw new IllegalStateException();
		return b;
	}

	private void showEraseOptions() {
		SharedPreferences device = stores().device();
		toggles.show(erasePasswords, bruteForce().isWipeOnRepeatedFailures());
		toggles.show(eraseUsb, UsbPanicSwitch.isOn(device)
				&& UsbPanicSwitch.wipes(device));
		long timer = stores().profile().getLong(PREF_DEFAULT_TIMER, -1L);
		toggles.show(disappearing, timer > 0);
		disappearingSummary.setText(timer > 0
				? getString(R.string.hs_disappearing_on,
				DisappearingTimers.label(requireContext(), timer))
				: getString(R.string.hs_disappearing_off));
	}

	private void withAccountPassword(Runnable granted, Runnable refused) {
		AccountManager account = accountManager;
		Executor e = io;
		if (!isAdded() || account == null || e == null) {
			refused.run();
			return;
		}
		AccountPasswordGate.prompt(requireContext(), account, e, main, R.string.settings_password_required_title,
				R.string.settings_password_required_message,
				() -> {
					if (isAdded()) granted.run();
				}, () -> {
					if (isAdded()) refused.run();
				});
	}

	private void erasePasswordsToggled(CompoundButton toggle, boolean on) {
		if (refuseUnsavedSetting()) {
			toggles.show(toggle, !on);
			return;
		}
		if (on) {
			withAccountPassword(this::confirmErasePasswords,
					this::showEraseOptions);
		} else {
			withAccountPassword(() -> saveErasePasswords(false),
					this::showEraseOptions);
		}
	}

	private void confirmErasePasswords() {
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.pref_wipe_on_failed_logins_confirm_title)
				.setMessage(R.string.pref_wipe_on_failed_logins_confirm_message)
				.setPositiveButton(
						R.string.pref_wipe_on_failed_logins_confirm_button,
						(d, w) -> saveErasePasswords(true))
				.setNegativeButton(android.R.string.cancel,
						(d, w) -> showEraseOptions())
				.setOnCancelListener(d -> showEraseOptions())
				.show();
	}

	private void saveErasePasswords(boolean on) {
		if (refuseUnsavedSetting()) {
			showEraseOptions();
			return;
		}
		if (!bruteForce().setWipeOnRepeatedFailures(on)) {
			toast(R.string.security_settings_not_saved);
		}
		showEraseOptions();
	}

	private void eraseUsbToggled(CompoundButton toggle, boolean on) {
		if (refuseUnsavedSetting()) {
			toggles.show(toggle, !on);
			return;
		}
		withAccountPassword(() -> changeEraseUsb(on), this::showEraseOptions);
	}

	private void changeEraseUsb(boolean on) {
		if (!on) {
			saveEraseUsb(false);
			return;
		}
		if (!isAdded()) return;
		String message = getString(R.string.hs_erase_usb_confirm_message);
		if (safely(checks()::usbConnected)) {
			message += "\n\n" + getString(R.string.hs_erase_usb_connected);
		}
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.hs_erase_usb_confirm_title)
				.setMessage(message)
				.setPositiveButton(R.string.hs_erase_usb_confirm_action,
						(d, w) -> saveEraseUsb(true))
				.setNegativeButton(android.R.string.cancel,
						(d, w) -> showEraseOptions())
				.setOnCancelListener(d -> showEraseOptions())
				.show();
	}

	private void saveEraseUsb(boolean on) {
		if (!isAdded()) return;
		SharedPreferences device = stores().device();
		Checks c = checks();
		onIo(() -> {
			SharedPreferences.Editor edit = device.edit().putBoolean(
					HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, on);
			if (on) {
				edit.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC,
						true);
			}
			boolean saved = commit(edit);
			boolean unavailable = saved && UsbPanicSwitch.isOn(device)
					&& safely(c::usbPanicFailed);
			main.post(() -> {
				if (!isAdded() || getView() == null) return;
				if (!saved) toast(R.string.security_settings_not_saved);
				applyNow();
				showEraseOptions();
				if (unavailable) {
					toast(R.string.hardened_mode_usb_panic_unavailable);
				}
				load();
			});
		});
	}

	private void disappearingToggled(CompoundButton toggle, boolean on) {
		if (refuseUnsavedSetting()) {
			toggles.show(toggle, !on);
			return;
		}
		SharedPreferences profile = stores().profile();
		onIo(() -> {
			boolean saved = commit(profile.edit().putLong(PREF_DEFAULT_TIMER,
					on ? DISAPPEARING_WEEK : -1L));
			main.post(() -> {
				if (!isAdded() || getView() == null) return;
				if (!saved) toast(R.string.security_settings_not_saved);
				showEraseOptions();
			});
		});
	}

	private static boolean commit(SharedPreferences.Editor edit) {
		try {
			return edit.commit();
		} catch (RuntimeException e) {
			return false;
		}
	}

	static final class DeviceChecks implements Checks {

		private final Context app;
		private final AntiForensics antiForensics;
		private final SharedPreferences device;

		DeviceChecks(Context app, AntiForensics antiForensics,
				SharedPreferences device) {
			this.app = app;
			this.antiForensics = antiForensics;
			this.device = device;
		}

		@Override
		public boolean tamperCheckPasses() {
			return SecureBootGuard.failingChecks(false, true, app).isEmpty();
		}

		@Override
		public boolean hasScreenLock() {
			return UiUtils.hasScreenLock(app);
		}

		@Override
		public boolean usbConnected() {
			return antiForensics.isDataTransferActive();
		}

		@Override
		public boolean usbPanicFailed() {
			return SecurityFragment.usbPanicFailed(UsbPanicSwitch.isOn(device),
					antiForensics.getUsbPanicState());
		}
	}
}
