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
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.util.ActionSheet;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;
import javax.inject.Inject;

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

	private PackageManager pm;
	private CompoundButton lockSwitch, purgeSwitch;
	private TextView lockSummary, appName, appHint;
	private ImageView appIcon;
	private PanicSettingsStore store;
	private boolean showing;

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
		lockSwitch = view.findViewById(R.id.st_panic_lock_switch);
		purgeSwitch = view.findViewById(R.id.st_panic_purge_switch);
		lockSummary = view.findViewById(R.id.st_panic_lock_summary);
		appName = view.findViewById(R.id.st_panic_app_name);
		appHint = view.findViewById(R.id.st_panic_app_hint);
		appIcon = view.findViewById(R.id.st_panic_app_icon);
		lockSwitch.setSaveEnabled(false);
		purgeSwitch.setSaveEnabled(false);
		lockSwitch.setOnCheckedChangeListener((button, on) -> {
			if (showing) return;
			if (!on) store(purgeSwitch, KEY_PURGE, false);
			uiPrefs.edit().putBoolean(KEY_LOCK, on).apply();
		});
		purgeSwitch.setOnCheckedChangeListener((button, on) -> {
			if (showing) return;
			if (on) store(lockSwitch, KEY_LOCK, true);
			uiPrefs.edit().putBoolean(KEY_PURGE, on).apply();
		});
		view.findViewById(R.id.st_panic_app_card)
				.setOnClickListener(v -> showAppChooser());
	}

	public boolean isSignOutEnabled() {
		return lockSwitch.isEnabled();
	}

	public boolean isSignOutChecked() {
		return lockSwitch.isChecked();
	}

	public boolean isDeleteEnabled() {
		return purgeSwitch.isEnabled();
	}

	public boolean isDeleteChecked() {
		return purgeSwitch.isChecked();
	}

	public CharSequence signOutSummary() {
		return lockSummary.getText();
	}

	private void store(CompoundButton toggle, String key, boolean on) {
		show(toggle, on);
		uiPrefs.edit().putBoolean(key, on).apply();
	}

	private void show(CompoundButton toggle, boolean on) {
		showing = true;
		toggle.setChecked(on);
		showing = false;
	}

	private void updatePreferences() {
		Activity activity = requireActivity();
		show(lockSwitch, uiPrefs.getBoolean(KEY_LOCK, true));
		show(purgeSwitch, uiPrefs.getBoolean(KEY_PURGE, false));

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
			store(purgeSwitch, KEY_PURGE, false);
			purgeSwitch.setEnabled(false);
			a.setResult(RESULT_CANCELED);
		} else {
			purgeSwitch.setEnabled(true);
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

			purgeSwitch.setEnabled(false);
			lockSwitch.setEnabled(false);
			lockSummary.setText(R.string.st_panic_signout_needs_app);
		} else {
			try {
				CharSequence label = pm.getApplicationLabel(
						pm.getApplicationInfo(triggerPackageName, 0));
				rememberShownApp(triggerPackageName);
				appName.setText(label);
				appIcon.setImageDrawable(
						pm.getApplicationIcon(triggerPackageName));
				appIcon.setVisibility(View.VISIBLE);

				purgeSwitch.setEnabled(true);
				lockSwitch.setEnabled(true);
				lockSummary.setText(R.string.panic_setting_signout_summary);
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
