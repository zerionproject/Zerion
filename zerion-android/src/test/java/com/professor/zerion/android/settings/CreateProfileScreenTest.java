package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class CreateProfileScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theScreenFillsTheWindowAndBlocksScreenshots() {
		((ZerionApplication) RuntimeEnvironment.getApplication())
				.getApplicationComponent().uiPreferences().edit()
				.putBoolean(SecurityFragment.PREF_SCREENSHOT_PROTECTION, false)
				.commit();
		ProfilesFragment fragment = host();
		assertFalse(SecureDialogs.isProtected(
				fragment.requireActivity().getWindow()));
		Dialog screen = open(fragment);
		assertTrue(SecureDialogs.isProtected(screen.getWindow()));
		WindowManager.LayoutParams attrs = screen.getWindow().getAttributes();
		assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, attrs.width);
		assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, attrs.height);
		assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
				attrs.softInputMode
						& WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
		assertNotNull(screen.findViewById(R.id.profile_name_input));
		assertNotNull(screen.findViewById(R.id.profile_password_input));
		assertNotNull(screen.findViewById(
				R.id.profile_password_confirm_input));
		View close = screen.findViewById(R.id.st_create_close);
		assertNotNull(close.getContentDescription());
	}

	@Test
	public void closingTheScreenClearsWhatWasTyped() {
		Dialog screen = open(host());
		TextView password = screen.findViewById(R.id.profile_password_input);
		TextView confirm =
				screen.findViewById(R.id.profile_password_confirm_input);
		password.setText("a long passphrase to test with");
		confirm.setText("a long passphrase to test with");
		screen.findViewById(R.id.st_create_close).performClick();
		idle();
		assertFalse(screen.isShowing());
		assertEquals("", password.getText().toString());
		assertEquals("", confirm.getText().toString());
	}

	@Test
	public void aMissingNameKeepsTheScreenOpen() {
		ProfilesFragment fragment = host();
		Dialog screen = open(fragment);
		screen.findViewById(R.id.st_create_submit).performClick();
		idle();
		assertTrue(screen.isShowing());
		assertEquals(fragment.getString(R.string.profiles_name_too_short),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void passwordsThatDifferKeepTheScreenOpen() {
		ProfilesFragment fragment = host();
		Dialog screen = open(fragment);
		((TextView) screen.findViewById(R.id.profile_name_input))
				.setText("Second");
		((TextView) screen.findViewById(R.id.profile_password_input))
				.setText("correct horse battery staple 41");
		((TextView) screen.findViewById(R.id.profile_password_confirm_input))
				.setText("correct horse battery staple 42");
		screen.findViewById(R.id.st_create_submit).performClick();
		idle();
		assertTrue(screen.isShowing());
		assertEquals(fragment.getString(R.string.profiles_password_mismatch),
				ShadowToast.getTextOfLatestToast());
	}

	private static Dialog open(ProfilesFragment fragment) {
		ShadowDialog.reset();
		fragment.requireView().findViewById(R.id.add_profile_card)
				.performClick();
		idle();
		Dialog screen = ShadowDialog.getLatestDialog();
		assertNotNull(screen);
		assertTrue(screen.isShowing());
		return screen;
	}

	private static ProfilesFragment host() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		ProfilesFragment fragment = new ProfilesFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment).commitNow();
		idle();
		return fragment;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
