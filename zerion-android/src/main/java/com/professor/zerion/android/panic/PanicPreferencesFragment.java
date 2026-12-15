package com.professor.zerion.android.panic;

import android.app.Activity;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.AntiForensics;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.settings.UsbPanicSwitch;
import com.professor.zerion.android.util.ActionSheet;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.fragment.app.Fragment;
import info.guardianproject.panic.PanicResponder;

import static android.app.Activity.RESULT_CANCELED;
import static android.app.Activity.RESULT_OK;
import static info.guardianproject.panic.Panic.PACKAGE_NAME_NONE;

public class PanicPreferencesFragment extends Fragment {

	public static final String KEY_LOCK = "pref_key_lock";
	public static final String KEY_PANIC_APP = "pref_key_panic_app";
	public static final String KEY_PURGE = "pref_key_purge";

	@Inject
	@AppModule.UiPrefs
	SharedPreferences uiPrefs;

	@Inject
	AntiForensics antiForensics;

	private PackageManager pm;
	private View signOutCard, wipeCard, noneChosen;
	private RadioButton signOutMark, wipeMark;
	private CompoundButton usbSwitch;
	private TextView usbSummary, appName, appHint;
	private ImageView appIcon;
	private PanicSettingsStore store;
	private UsbPanicSwitch usbPanic;

	@Override
	public void onCreate(Bundle savedInstanceState) {
		ZerionApplication app =
				(ZerionApplication) requireActivity().getApplication();
		app.getApplicationComponent().inject(this);
		store = new PanicSettingsStore(uiPrefs);
		super.onCreate(savedInstanceState);
	}

	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.st_fragment_panic, container, false);
	}

	@Override
	public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		pm = requireActivity().getPackageManager();
		signOutCard = view.findViewById(R.id.sp_panic_sign_out_card);
		wipeCard = view.findViewById(R.id.sp_panic_wipe_card);
		signOutMark = view.findViewById(R.id.sp_panic_sign_out_mark);
		wipeMark = view.findViewById(R.id.sp_panic_wipe_mark);
		noneChosen = view.findViewById(R.id.sp_panic_none_chosen);
		usbSwitch = view.findViewById(R.id.sp_panic_usb_switch);
		usbSummary = view.findViewById(R.id.sp_panic_usb_summary);
		appName = view.findViewById(R.id.st_panic_app_name);
		appHint = view.findViewById(R.id.st_panic_app_hint);
		appIcon = view.findViewById(R.id.st_panic_app_icon);
		signOutCard.setOnClickListener(
				v -> choose(PanicActions.Choice.SIGN_OUT));
		wipeCard.setOnClickListener(v -> choose(PanicActions.Choice.WIPE));
		actsAsRadio(signOutCard);
		actsAsRadio(wipeCard);
		usbPanic = new UsbPanicSwitch(this, uiPrefs, () -> antiForensics,
				this::showUsbPanic);
		usbPanic.bind(usbSwitch);
		view.findViewById(R.id.st_panic_app_card)
				.setOnClickListener(v -> showAppChooser());
	}

	private static void actsAsRadio(View card) {
		ViewCompat.setAccessibilityDelegate(card,
				new AccessibilityDelegateCompat() {
					@Override
					public void onInitializeAccessibilityNodeInfo(View host,
							AccessibilityNodeInfoCompat info) {
						super.onInitializeAccessibilityNodeInfo(host, info);
						info.setClassName(RadioButton.class.getName());
						info.setCheckable(true);
						info.setChecked(host.isSelected());
					}
				});
	}

	@Nullable
	public PanicActions.Choice shownChoice() {
		if (wipeCard.isSelected()) return PanicActions.Choice.WIPE;
		if (signOutCard.isSelected()) return PanicActions.Choice.SIGN_OUT;
		return null;
	}

	public boolean isUsbPanicShownOn() {
		return usbSwitch.isChecked();
	}

	public CharSequence usbPanicSummary() {
		return usbSummary.getText();
	}

	private void choose(PanicActions.Choice choice) {
		if (!PanicActions.choose(uiPrefs, choice)) {
			Toast.makeText(requireContext(),
					R.string.security_settings_not_saved,
					Toast.LENGTH_SHORT).show();
		}
		showChoice();
	}

	private void showChoice() {
		PanicActions.Choice choice = PanicActions.configured(uiPrefs);
		boolean wipe = choice == PanicActions.Choice.WIPE;
		boolean signOut = choice == PanicActions.Choice.SIGN_OUT;
		signOutCard.setSelected(signOut);
		signOutMark.setChecked(signOut);
		wipeCard.setSelected(wipe);
		wipeMark.setChecked(wipe);
		noneChosen.setVisibility(choice == null ? View.VISIBLE : View.GONE);
	}

	public boolean isNoneChosenShown() {
		return noneChosen.getVisibility() == View.VISIBLE;
	}

	private void showUsbPanic() {
		if (!isAdded()) return;
		boolean on = UsbPanicSwitch.isOn(uiPrefs);
		usbPanic.show(usbSwitch, on);
		if (on && usbPanic.failed()) {
			usbSummary.setText(R.string.hardened_mode_usb_panic_unavailable);
		} else if (!on) {
			usbSummary.setText(R.string.sp_panic_usb_off);
		} else {
			usbSummary.setText(UsbPanicSwitch.wipes(uiPrefs)
					? R.string.sp_panic_usb_wipe
					: R.string.sp_panic_usb_sign_out);
		}
	}

	private void updatePreferences() {
		Activity activity = requireActivity();
		showChoice();
		showUsbPanic();

		if (store.checkForDisconnectIntent(activity)) {
			activity.finish();
		} else {
			String packageName =
					PanicResponder.getConnectIntentSender(activity);
			if (!TextUtils.isEmpty((packageName)) &&
					!TextUtils.equals(packageName,
							store.getTriggerPackageName())) {
				showOptInDialog();
			}
		}
		appHint.setVisibility(triggerApps().isEmpty()
				? View.VISIBLE : View.GONE);
	}

	private List<ResolveInfo> triggerApps() {
		List<ResolveInfo> apps = new ArrayList<>();
		for (ResolveInfo resolveInfo : PanicResponder.resolveTriggerApps(pm)) {
			if (resolveInfo.activityInfo == null) continue;
			apps.add(resolveInfo);
		}
		return apps;
	}

	private void showAppChooser() {
		List<ResolveInfo> apps = triggerApps();
		String current = store.getTriggerPackageName();
		ActionSheet sheet = new ActionSheet(requireContext())
				.title(getString(R.string.panic_app_setting_title));
		if (apps.isEmpty()) {
			sheet.subtitle(getString(R.string.panic_app_none_installed));
		}
		sheet.option(R.string.panic_app_setting_none,
				TextUtils.isEmpty(current)
						|| PACKAGE_NAME_NONE.equals(current),
				() -> onAppChosen(PACKAGE_NAME_NONE));
		for (ResolveInfo app : apps) {
			String packageName = app.activityInfo.packageName;
			sheet.option(app.activityInfo.loadLabel(pm),
					packageName.equals(current),
					() -> onAppChosen(packageName));
		}
		sheet.show();
	}

	private void onAppChosen(String packageName) {
		Activity a = getActivity();
		if (a == null) return;
		store.setTriggerPackageName(a, packageName);
		showPanicApp(packageName);

		if (packageName.equals(PACKAGE_NAME_NONE)) {
			a.setResult(RESULT_CANCELED);
		}
	}

	@Override
	public void onStart() {
		super.onStart();
		updatePreferences();
		showPanicApp(store.getTriggerPackageName());
	}

	private void rememberShownApp(String packageName) {
		if (!packageName.equals(uiPrefs.getString(KEY_PANIC_APP, null))) {
			uiPrefs.edit().putString(KEY_PANIC_APP, packageName).apply();
		}
	}

	private void showPanicApp(@Nullable String triggerPackageName) {
		if (TextUtils.isEmpty(triggerPackageName)
				|| triggerPackageName.equals(PACKAGE_NAME_NONE)) {
			rememberShownApp(PACKAGE_NAME_NONE);
			appName.setText(R.string.panic_app_setting_summary);
			appIcon.setImageDrawable(null);
			appIcon.setVisibility(View.GONE);
		} else {
			try {
				CharSequence label = pm.getApplicationLabel(
						pm.getApplicationInfo(triggerPackageName, 0));
				rememberShownApp(triggerPackageName);
				appName.setText(label);
				appIcon.setImageDrawable(
						pm.getApplicationIcon(triggerPackageName));
				appIcon.setVisibility(View.VISIBLE);
			} catch (PackageManager.NameNotFoundException e) {
				Activity a = getActivity();
				if (a != null) {
					store.setTriggerPackageName(a, PACKAGE_NAME_NONE);
				}
				showPanicApp(PACKAGE_NAME_NONE);
			}
		}
	}

	private void showOptInDialog() {
		Activity activity = requireActivity();
		DialogInterface.OnClickListener okListener = (dialog, which) -> {
			Activity a = getActivity();
			if (a == null) return;
			store.setTriggerPackageNameFromCaller(a);
			showPanicApp(store.getTriggerPackageName());
			a.setResult(RESULT_OK);
		};
		DialogInterface.OnClickListener cancelListener = (dialog, which) -> {
			Activity a = getActivity();
			if (a == null) return;
			a.setResult(RESULT_CANCELED);
			a.finish();
		};

		MaterialAlertDialogBuilder builder = new SecureAlertDialogBuilder(
				activity, R.style.ZerionDialogTheme);
		builder.setTitle(getString(R.string.dialog_title_connect_panic_app));

		CharSequence app = getString(R.string.unknown_app);
		String packageName = getCallingPackageName(activity);
		if (packageName != null) {
			try {
				app = pm.getApplicationLabel(
						pm.getApplicationInfo(packageName, 0));
			} catch (PackageManager.NameNotFoundException e) {
			}
		}

		String text = String.format(
				getString(R.string.dialog_message_connect_panic_app), app);
		builder.setMessage(text);
		builder.setNegativeButton(R.string.allow, okListener);
		builder.setPositiveButton(R.string.cancel, cancelListener);
		builder.show();
	}

	@Nullable
	private String getCallingPackageName(Activity activity) {
		ComponentName componentName = activity.getCallingActivity();
		if (componentName != null) {
			return componentName.getPackageName();
		}
		return null;
	}

}
