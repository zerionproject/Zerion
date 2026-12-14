package com.professor.zerion.android.settings;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentFactory;
import androidx.fragment.app.FragmentManager;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceFragmentCompat.OnPreferenceStartFragmentCallback;

import static android.content.Intent.ACTION_MANAGE_NETWORK_USAGE;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class SettingsActivity extends ZerionActivity
		implements OnPreferenceStartFragmentCallback {

	static final String EXTRA_THEME_CHANGE = "themeChange";

	@Nullable
	private TextView headerTitle;
	@Nullable
	private TextView headerChip;
	@Nullable
	private Fragment chipOwner;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public void onCreate(@Nullable Bundle bundle) {
		super.onCreate(bundle);

		setContentView(R.layout.activity_settings);

		headerTitle = findViewById(R.id.st_header_title);
		headerChip = findViewById(R.id.st_header_chip);
		headerTitle.setText(getTitle());
		findViewById(R.id.st_header_back)
				.setOnClickListener(v -> onBackPressed());
		getSupportFragmentManager().registerFragmentLifecycleCallbacks(
				new FragmentManager.FragmentLifecycleCallbacks() {
					@Override
					public void onFragmentStopped(FragmentManager fm,
							Fragment f) {
						hideHeaderChip(f);
					}
				}, false);

		Intent i = getIntent();
		Bundle extras = i.getExtras();
		if (bundle == null && extras != null &&
				extras.getBoolean(EXTRA_THEME_CHANGE, false)) {
			FragmentManager fragmentManager = getSupportFragmentManager();
			showNextFragment(fragmentManager, new DisplayFragment());
		} else if (bundle == null &&
				ACTION_MANAGE_NETWORK_USAGE.equals(i.getAction())) {
			FragmentManager fragmentManager = getSupportFragmentManager();
			showNextFragment(fragmentManager, new ConnectionsFragment());
		}
	}

	@Override
	protected void onTitleChanged(CharSequence title, int color) {
		super.onTitleChanged(title, color);
		if (headerTitle != null) headerTitle.setText(title);
	}

	public void showHeaderChip(Fragment owner, CharSequence text,
			@DrawableRes int dot) {
		if (headerChip == null) return;
		chipOwner = owner;
		headerChip.setText(text);
		headerChip.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, 0, 0,
				0);
		headerChip.setVisibility(View.VISIBLE);
	}

	public void hideHeaderChip(Fragment owner) {
		if (headerChip == null || owner != chipOwner) return;
		chipOwner = null;
		headerChip.setVisibility(View.GONE);
	}

	void openPage(Fragment page) {
		showNextFragment(getSupportFragmentManager(), page);
	}

	@Override
	public boolean onPreferenceStartFragment(PreferenceFragmentCompat caller,
			Preference pref) {
		FragmentManager fragmentManager = getSupportFragmentManager();
		FragmentFactory fragmentFactory = fragmentManager.getFragmentFactory();
		Fragment fragment = fragmentFactory
				.instantiate(getClassLoader(), pref.getFragment());
		fragment.setTargetFragment(caller, 0);
		showNextFragment(fragmentManager, fragment);
		return true;
	}

	private void showNextFragment(FragmentManager fragmentManager, Fragment f) {
		fragmentManager.beginTransaction()
				.setCustomAnimations(R.anim.step_next_in,
						R.anim.step_previous_out, R.anim.step_previous_in,
						R.anim.step_next_out)
				.replace(R.id.fragmentContainer, f)
				.addToBackStack(null)
				.commit();
	}

	static void enableAndPersist(Preference pref) {
		if (!pref.isEnabled()) {
			pref.setEnabled(true);
			pref.setPersistent(true);
		}
	}

	public void requestProfileSignOut() {
		signOut(true, false);
	}

	public void requestSignOut() {
		signOut(false, false);
		finishAffinity();
	}

}
