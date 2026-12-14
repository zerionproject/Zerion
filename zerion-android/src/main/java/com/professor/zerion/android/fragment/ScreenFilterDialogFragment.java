package com.professor.zerion.android.fragment;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.activity.BaseActivity;
import com.professor.zerion.android.api.ScreenFilterMonitor;
import com.professor.zerion.android.api.ScreenFilterMonitor.AppDetails;
import com.professor.zerion.android.util.DialogThemes;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.DialogFragment;

import static android.os.Build.VERSION.SDK_INT;
import static android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static com.professor.zerion.android.util.UiUtils.tryToStartActivity;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ScreenFilterDialogFragment extends DialogFragment {

	public static final String TAG = ScreenFilterDialogFragment.class.getName();

	@Inject
	ScreenFilterMonitor screenFilterMonitor;

	private DismissListener dismissListener = null;

	public static ScreenFilterDialogFragment newInstance(
			Collection<AppDetails> apps) {
		ScreenFilterDialogFragment frag = new ScreenFilterDialogFragment();
		Bundle args = new Bundle();
		ArrayList<String> appNames = new ArrayList<>();
		for (AppDetails a : apps) appNames.add(a.getName());
		args.putStringArrayList("appNames", appNames);
		ArrayList<String> packageNames = new ArrayList<>();
		for (AppDetails a : apps) packageNames.add(a.getPackageName());
		args.putStringArrayList("packageNames", packageNames);
		frag.setArguments(args);
		return frag;
	}

	public void setDismissListener(DismissListener dismissListener) {
		this.dismissListener = dismissListener;
	}

	@Override
	public void onAttach(Context ctx) {
		super.onAttach(ctx);
		Activity activity = requireActivity();
		if (activity instanceof BaseActivity) {
			((BaseActivity) activity).getActivityComponent().inject(this);
		} else {
			screenFilterMonitor = ((ZerionApplication) activity
					.getApplication()).getApplicationComponent()
					.screenFilterMonitor();
		}
	}

	@NotNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		Activity activity = getActivity();
		if (activity == null) throw new IllegalStateException();
		MaterialAlertDialogBuilder builder = new SecureAlertDialogBuilder(
				activity, R.style.ZerionDialogThemeNoFilter);
		Bundle args = getArguments();
		if (args == null) throw new IllegalStateException();
		ArrayList<String> appNames = args.getStringArrayList("appNames");
		ArrayList<String> packageNames =
				args.getStringArrayList("packageNames");
		if (appNames == null || packageNames == null)
			throw new IllegalStateException();
		LayoutInflater inflater =
				LayoutInflater.from(themed(builder.getContext()));
		@SuppressLint("InflateParams")
		View dialogView = inflater.inflate(R.layout.dialog_screen_filter, null);
		builder.setView(dialogView);
		ViewCompat.setAccessibilityHeading(
				dialogView.findViewById(R.id.screen_filter_title), true);
		CheckBox allow = dialogView.findViewById(R.id.screen_filter_checkbox);
		View review = dialogView.findViewById(R.id.screen_filter_review);
		View proceed = dialogView.findViewById(R.id.screen_filter_continue);
		if (SDK_INT <= 29) {
			showApps(inflater, dialogView, appNames);
		} else {
			dialogView.findViewById(R.id.screen_filter_review_hint)
					.setVisibility(VISIBLE);
			allow.setVisibility(GONE);
			review.setVisibility(VISIBLE);
		}
		builder.setCancelable(false);
		AlertDialog dialog = builder.create();
		review.setOnClickListener(v -> {
			Intent i = new Intent(ACTION_MANAGE_OVERLAY_PERMISSION);
			tryToStartActivity(requireActivity(), i);
			dialog.dismiss();
		});
		proceed.setOnClickListener(v -> {
			if (allow.isChecked()) screenFilterMonitor.allowApps(packageNames);
			dialog.dismiss();
		});
		return dialog;
	}

	static boolean hasZerionColors(Context context) {
		return context.getTheme().resolveAttribute(
				R.attr.zerionColorOnSurface, new TypedValue(), true);
	}

	static Context themed(Context dialogContext) {
		if (hasZerionColors(dialogContext)) return dialogContext;
		Context wrapped = new ContextThemeWrapper(dialogContext,
				R.style.ZerionTheme_NoActionBar);
		wrapped.getTheme().applyStyle(R.style.ZerionDialogThemeNoFilter,
				true);
		DialogThemes.applyOverlays(wrapped);
		return wrapped;
	}

	private static void showApps(LayoutInflater inflater, View dialogView,
			ArrayList<String> appNames) {
		if (appNames.isEmpty()) return;
		ViewGroup list = dialogView.findViewById(R.id.screen_filter_apps);
		for (String name : appNames) {
			View row = inflater.inflate(R.layout.item_sy_overlay_app, list,
					false);
			((TextView) row.findViewById(R.id.sy_overlay_app_name))
					.setText(name);
			list.addView(row);
		}
		dialogView.findViewById(R.id.screen_filter_apps_card)
				.setVisibility(VISIBLE);
	}

	@Override
	public void onDismiss(DialogInterface dialog) {
		super.onDismiss(dialog);
		if (dismissListener != null) dismissListener.onDialogDismissed();
	}

	public interface DismissListener {
		void onDialogDismissed();
	}
}
