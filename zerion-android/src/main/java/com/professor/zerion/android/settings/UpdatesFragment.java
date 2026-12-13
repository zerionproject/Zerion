package com.professor.zerion.android.settings;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.professor.zerion.R;
import com.professor.zerion.android.update.ReleaseAnnouncement;
import com.professor.zerion.android.update.UpdateChecker;
import com.professor.zerion.android.update.UpdateDialogs;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import androidx.annotation.AttrRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import static com.professor.zerion.android.AppModule.getAndroidComponent;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class UpdatesFragment extends Fragment {

	@Inject
	UpdateChecker updateChecker;

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		getAndroidComponent(context).inject(this);
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_settings_updates, container,
				false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		showInstall(view, updateChecker.storeName(),
				updateChecker.installedVersionName(),
				updateChecker.isAutomaticEnabled());
		MaterialSwitch autoSwitch = view.findViewById(R.id.updates_auto_switch);
		autoSwitch.setOnCheckedChangeListener((b, checked) ->
				updateChecker.setAutomaticEnabled(checked));
		View checkRow = view.findViewById(R.id.updates_check_row);
		checkRow.setOnClickListener(v -> check(view, checkRow));
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.updates_title);
	}

	private void check(View root, View checkRow) {
		checkRow.setEnabled(false);
		showChecking(root);
		updateChecker.checkNow(result -> {
			checkRow.setEnabled(true);
			if (!isAdded() || getView() != root) return;
			showResult(root, result);
		});
	}

	private void showResult(View root, UpdateChecker.Result result) {
		String version = updateChecker.installedVersionName();
		ReleaseAnnouncement a = result.announcement;
		if (result.outcome == UpdateChecker.Outcome.AVAILABLE && a != null) {
			showAvailable(root, a.versionName);
			root.findViewById(R.id.updates_result_card).setOnClickListener(
					v -> UpdateDialogs.showAvailable(requireContext(), a,
							version));
			UpdateDialogs.showResult(requireContext(), result, version,
					updateChecker);
			return;
		}
		showOutcome(root, result.outcome, version, updateChecker.storeName());
	}

	static void showInstall(View root, @Nullable String store,
			String version, boolean automatic) {
		TextView summary = root.findViewById(R.id.updates_summary);
		View autoRow = root.findViewById(R.id.updates_auto_row);
		MaterialSwitch autoSwitch = root.findViewById(R.id.updates_auto_switch);
		Context ctx = root.getContext();
		if (store != null) {
			summary.setText(ctx.getString(
					R.string.updates_check_summary_store, store));
			autoRow.setVisibility(View.GONE);
			return;
		}
		summary.setText(ctx.getString(R.string.updates_check_summary,
				version));
		autoRow.setVisibility(View.VISIBLE);
		autoSwitch.setChecked(automatic);
	}

	static void showChecking(View root) {
		showLine(root, R.drawable.ic_refresh, R.attr.zerionColorAccentIcon,
				root.getContext().getString(R.string.updates_checking));
	}

	static void showAvailable(View root, String newVersion) {
		showLine(root, R.drawable.ic_file_download,
				R.attr.zerionColorAccentIcon, root.getContext().getString(
						R.string.updates_available_row, newVersion));
		View card = root.findViewById(R.id.updates_result_card);
		card.setClickable(true);
		card.setFocusable(true);
	}

	static void showOutcome(View root, UpdateChecker.Outcome outcome,
			String version, @Nullable String store) {
		showLine(root, outcomeIcon(outcome), outcomeTint(outcome),
				UpdateDialogs.resultText(root.getContext(), outcome, version,
						store));
	}

	@DrawableRes
	static int outcomeIcon(UpdateChecker.Outcome outcome) {
		switch (outcome) {
			case UP_TO_DATE:
				return R.drawable.ic_check_circle;
			case STORE_INSTALL:
				return R.drawable.ic_info_dark;
			default:
				return R.drawable.ic_warning;
		}
	}

	@AttrRes
	static int outcomeTint(UpdateChecker.Outcome outcome) {
		switch (outcome) {
			case UP_TO_DATE:
				return R.attr.zerionColorSuccess;
			case STORE_INSTALL:
				return R.attr.zerionColorAccentIcon;
			default:
				return R.attr.zerionColorWarning;
		}
	}

	private static void showLine(View root, @DrawableRes int icon,
			@AttrRes int tint, String line) {
		View card = root.findViewById(R.id.updates_result_card);
		ImageView image = root.findViewById(R.id.updates_result_icon);
		TextView text = root.findViewById(R.id.updates_result_text);
		card.setOnClickListener(null);
		card.setClickable(false);
		card.setFocusable(false);
		image.setImageResource(icon);
		image.setImageTintList(ColorStateList.valueOf(
				MaterialColors.getColor(image, tint)));
		text.setText(line);
		card.setVisibility(View.VISIBLE);
	}

}
