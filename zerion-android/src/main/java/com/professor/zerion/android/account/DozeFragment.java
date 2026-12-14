package com.professor.zerion.android.account;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.professor.zerion.R;
import com.professor.zerion.android.account.BackgroundSteps.Page;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.List;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.core.widget.TextViewCompat;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static android.widget.Toast.LENGTH_LONG;
import static com.professor.zerion.android.activity.RequestCodes.REQUEST_DOZE_WHITELISTING;
import static com.professor.zerion.android.util.UiUtils.resolveColorAttribute;
import static org.briarproject.android.dontkillmelib.DozeUtils.getDozeWhitelistingIntent;
import static org.briarproject.android.dontkillmelib.DozeUtils.needsDozeWhitelisting;
import static org.briarproject.android.dontkillmelib.HuaweiUtils.appLaunchNeedsToBeShown;
import static org.briarproject.android.dontkillmelib.HuaweiUtils.getHuaweiAppLaunchIntents;
import static org.briarproject.android.dontkillmelib.HuaweiUtils.getHuaweiProtectedAppsIntent;
import static org.briarproject.android.dontkillmelib.HuaweiUtils.protectedAppsNeedsToBeShown;
import static org.briarproject.android.dontkillmelib.XiaomiUtils.getXiaomiLockAppsIntent;
import static org.briarproject.android.dontkillmelib.XiaomiUtils.isMiuiVersionAtLeast;
import static org.briarproject.android.dontkillmelib.XiaomiUtils.xiaomiLockAppsNeedsToBeShown;
import static org.briarproject.android.dontkillmelib.XiaomiUtils.xiaomiRecentAppsNeedsToBeShown;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class DozeFragment extends SetupFragment {

	private final static String TAG = DozeFragment.class.getName();
	private static final String STATE_INDEX = "hmBackgroundPage";
	private static final String STATE_OPENED = "hmBackgroundOpened";

	@Nullable
	List<Page> pages;
	private int index = 0;
	private boolean opened = false;

	private TextView stepPill;
	private View badge;
	private TextView heading;
	private TextView body;
	private View states;
	private View allowedCard;
	private View deniedCard;
	private View allowedNow;
	private View deniedNow;
	private View cost;
	private ViewGroup steps;
	private View vendorNote;
	private Button primary;
	private Button secondary;

	public static DozeFragment newInstance() {
		return new DozeFragment();
	}

	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		requireActivity().setTitle(getString(R.string.dnkm_doze_title));
		setHasOptionsMenu(false);
		View v = inflater.inflate(R.layout.fragment_setup_doze, container,
				false);
		stepPill = v.findViewById(R.id.hmDozeStep);
		badge = v.findViewById(R.id.hmDozeBadge);
		heading = v.findViewById(R.id.hmDozeHeading);
		body = v.findViewById(R.id.hmDozeBody);
		states = v.findViewById(R.id.hmDozeStates);
		allowedCard = v.findViewById(R.id.hmDozeAllowed);
		deniedCard = v.findViewById(R.id.hmDozeDenied);
		allowedNow = v.findViewById(R.id.hmDozeAllowedNow);
		deniedNow = v.findViewById(R.id.hmDozeDeniedNow);
		cost = v.findViewById(R.id.hmDozeCost);
		steps = v.findViewById(R.id.hmDozeSteps);
		vendorNote = v.findViewById(R.id.hmDozeVendorNote);
		primary = v.findViewById(R.id.hmDozePrimary);
		secondary = v.findViewById(R.id.hmDozeSecondary);
		primary.setOnClickListener(view -> onPrimary());
		secondary.setOnClickListener(view -> next());
		if (savedInstanceState != null) {
			index = savedInstanceState.getInt(STATE_INDEX, 0);
			opened = savedInstanceState.getBoolean(STATE_OPENED, false);
		}
		if (pages == null) pages = neededPages(requireContext());
		return v;
	}

	static List<Page> neededPages(Context ctx) {
		return BackgroundSteps.pages(needsDozeWhitelisting(ctx),
				protectedAppsNeedsToBeShown(ctx),
				appLaunchNeedsToBeShown(ctx),
				xiaomiRecentAppsNeedsToBeShown(),
				xiaomiLockAppsNeedsToBeShown(ctx));
	}

	@Override
	public void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(STATE_INDEX, index);
		outState.putBoolean(STATE_OPENED, opened);
	}

	@Override
	public void onStart() {
		super.onStart();
		show();
	}

	@Override
	public String getUniqueTag() {
		return TAG;
	}

	@Override
	protected String getHelpText() {
		return getString(R.string.dnkm_doze_explanation);
	}

	@Nullable
	private Page page() {
		List<Page> all = pages;
		if (all == null || index >= all.size()) return null;
		return all.get(index);
	}

	boolean isAllowed() {
		return !needsDozeWhitelisting(requireContext());
	}

	private void show() {
		Page page = page();
		if (page == null) {
			viewModel.backgroundStepDone();
			return;
		}
		if (page == Page.ANDROID) {
			showAndroidPage();
		} else {
			showVendorPage(page);
		}
	}

	private void showAndroidPage() {
		List<Page> all = pages;
		boolean allowed = isAllowed();
		TextViewCompat.setCompoundDrawablesRelativeWithIntrinsicBounds(
				stepPill, null, null, null, null);
		stepPill.setText(getString(R.string.setup_step_indicator, 3, 3));
		badge.setVisibility(GONE);
		heading.setText(R.string.hm_doze_heading);
		body.setText(R.string.hm_doze_body);
		states.setVisibility(VISIBLE);
		cost.setVisibility(VISIBLE);
		steps.setVisibility(GONE);
		allowedCard.setSelected(allowed);
		deniedCard.setSelected(!allowed);
		allowedNow.setVisibility(allowed ? VISIBLE : GONE);
		deniedNow.setVisibility(allowed ? GONE : VISIBLE);
		vendorNote.setVisibility(all != null
				&& BackgroundSteps.hasVendorPageAfter(all, index)
				? VISIBLE : GONE);
		primary.setText(allowed ? R.string.continue_button
				: R.string.dnkm_doze_button);
		secondary.setText(R.string.restore_pause_not_now);
		secondary.setVisibility(allowed ? GONE : VISIBLE);
	}

	private void showVendorPage(Page page) {
		Context ctx = requireContext();
		android.graphics.drawable.Drawable dot = ContextCompat.getDrawable(
				ctx, R.drawable.ic_connection_dot);
		TextViewCompat.setCompoundDrawablesRelativeWithIntrinsicBounds(
				stepPill, dot, null, null, null);
		TextViewCompat.setCompoundDrawableTintList(stepPill,
				ColorStateList.valueOf(resolveColorAttribute(ctx,
						R.attr.zerionColorWarning)));
		stepPill.setText(R.string.hm_doze_one_more);
		badge.setVisibility(VISIBLE);
		heading.setText(R.string.hm_doze_vendor_heading);
		body.setText(vendorBody(page));
		states.setVisibility(GONE);
		cost.setVisibility(GONE);
		vendorNote.setVisibility(GONE);
		steps.removeAllViews();
		List<String> lines = BackgroundSteps.numbered(
				getString(vendorSteps(page)));
		LayoutInflater inflater = LayoutInflater.from(ctx);
		for (int i = 0; i < lines.size(); i++) {
			View row = inflater.inflate(R.layout.hm_item_numbered_step,
					steps, false);
			((TextView) row.findViewById(R.id.hmStepNumber))
					.setText(String.valueOf(i + 1));
			((TextView) row.findViewById(R.id.hmStepText))
					.setText(lines.get(i));
			row.setContentDescription(getString(R.string.home_row_parts,
					String.valueOf(i + 1), lines.get(i)));
			steps.addView(row);
		}
		steps.setVisibility(VISIBLE);
		int action = vendorAction(page);
		if (action == 0) {
			primary.setText(R.string.hm_doze_done);
			secondary.setText(R.string.restore_pause_not_now);
		} else {
			primary.setText(action);
			secondary.setText(opened ? R.string.hm_doze_done
					: R.string.restore_pause_not_now);
		}
		secondary.setVisibility(VISIBLE);
	}

	@StringRes
	static int vendorBody(Page page) {
		switch (page) {
			case HUAWEI_PROTECTED:
				return R.string.dnkm_huawei_protected_help;
			case HUAWEI_APP_LAUNCH:
				return R.string.dnkm_huawei_app_launch_help;
			case XIAOMI_LOCK:
				return R.string.dnkm_xiaomi_lock_apps_help;
			default:
				return R.string.dnkm_xiaomi_text;
		}
	}

	@StringRes
	static int vendorSteps(Page page) {
		switch (page) {
			case HUAWEI_PROTECTED:
				return R.string.dnkm_huawei_protected_text;
			case HUAWEI_APP_LAUNCH:
				return R.string.dnkm_huawei_app_launch_text;
			case XIAOMI_LOCK:
				return R.string.dnkm_xiaomi_lock_apps_text;
			default:
				return isMiuiVersionAtLeast(10, 0)
						? R.string.dnkm_xiaomi_dialog_body_new
						: R.string.dnkm_xiaomi_dialog_body_old;
		}
	}

	@StringRes
	static int vendorAction(Page page) {
		switch (page) {
			case HUAWEI_PROTECTED:
				return R.string.dnkm_huawei_protected_button;
			case HUAWEI_APP_LAUNCH:
				return R.string.dnkm_huawei_app_launch_button;
			case XIAOMI_LOCK:
				return R.string.dnkm_xiaomi_lock_apps_button;
			default:
				return 0;
		}
	}

	private void onPrimary() {
		Page page = page();
		if (page == null) {
			viewModel.backgroundStepDone();
		} else if (page == Page.ANDROID) {
			if (isAllowed()) next();
			else askForDozeWhitelisting();
		} else if (vendorAction(page) == 0) {
			next();
		} else {
			openVendorSettings(page);
			opened = true;
			showVendorPage(page);
		}
	}

	private void next() {
		index++;
		opened = false;
		show();
	}

	private void openVendorSettings(Page page) {
		Context ctx = requireContext();
		if (page == Page.HUAWEI_PROTECTED) {
			try {
				ctx.startActivity(getHuaweiProtectedAppsIntent());
			} catch (ActivityNotFoundException | SecurityException e) {
				Toast.makeText(ctx,
						R.string.dnkm_huawei_protected_error_toast,
						LENGTH_LONG).show();
			}
		} else if (page == Page.HUAWEI_APP_LAUNCH) {
			for (Intent i : getHuaweiAppLaunchIntents()) {
				try {
					ctx.startActivity(i);
					return;
				} catch (ActivityNotFoundException | SecurityException e) {
					continue;
				}
			}
			Toast.makeText(ctx, R.string.dnkm_huawei_app_launch_error_toast,
					LENGTH_LONG).show();
		} else if (page == Page.XIAOMI_LOCK) {
			try {
				ctx.startActivity(getXiaomiLockAppsIntent());
			} catch (ActivityNotFoundException | SecurityException e) {
				Toast.makeText(ctx,
						R.string.dnkm_xiaomi_lock_apps_error_toast,
						LENGTH_LONG).show();
			}
		}
	}

	@Override
	public void onActivityResult(int request, int result,
			@Nullable Intent data) {
		super.onActivityResult(request, result, data);
		if (request == REQUEST_DOZE_WHITELISTING && page() == Page.ANDROID
				&& getView() != null) {
			if (isAllowed()) next();
			else showAndroidPage();
		}
	}

	@SuppressLint("BatteryLife")
	private void askForDozeWhitelisting() {
		if (getContext() == null) return;
		Intent i = getDozeWhitelistingIntent(getContext());
		try {
			startActivityForResult(i, REQUEST_DOZE_WHITELISTING);
		} catch (ActivityNotFoundException e) {
			Toast.makeText(requireContext(),
					R.string.error_start_activity, LENGTH_LONG).show();
		}
	}

	@Override
	public void onClick(View view) {
	}
}
