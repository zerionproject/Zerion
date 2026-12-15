package com.professor.zerion.android.settings;

import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.panic.PanicPreferencesActivity;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.EarlyPrefs;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SettingsHeaderTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theHeaderShowsTheTitleOfThePageOnScreen() {
		SettingsActivity activity = activity();
		TextView title = activity.findViewById(R.id.st_header_title);
		assertEquals(activity.getString(R.string.settings_button),
				title.getText().toString());
		assertNull(activity.getSupportActionBar());

		page(activity).requireView().findViewById(R.id.security_card)
				.performClick();
		idle();
		assertTrue(page(activity) instanceof SecurityFragment);
		assertEquals(activity.getString(R.string.security_settings_title),
				title.getText().toString());

		activity.onBackPressed();
		idle();
		assertTrue(page(activity) instanceof SettingsFragment);
		assertEquals(activity.getString(R.string.settings_button),
				title.getText().toString());
	}

	@Test
	public void aStateChipBelongsToItsPageAndLeavesWithIt() {
		SettingsActivity activity = activity();
		TextView chip = activity.findViewById(R.id.st_header_chip);
		assertEquals(View.GONE, chip.getVisibility());

		page(activity).requireView().findViewById(R.id.security_card)
				.performClick();
		idle();
		assertEquals(View.VISIBLE, chip.getVisibility());
		assertEquals(activity.getString(
						R.string.hardened_mode_summary_format, 0),
				chip.getText().toString());

		activity.onBackPressed();
		idle();
		assertEquals(View.GONE, chip.getVisibility());

		page(activity).requireView().findViewById(R.id.about_card)
				.performClick();
		idle();
		assertTrue(page(activity) instanceof AboutFragment);
		assertEquals(View.GONE, chip.getVisibility());
	}

	@Test
	public void aChipIsNotTakenDownByAnotherPage() {
		SettingsActivity activity = activity();
		TextView chip = activity.findViewById(R.id.st_header_chip);
		Fragment owner = new Fragment();
		Fragment other = new Fragment();
		activity.showHeaderChip(owner, "state", R.drawable.ic_dot_success);
		activity.hideHeaderChip(other);
		assertEquals(View.VISIBLE, chip.getVisibility());
		activity.hideHeaderChip(owner);
		assertEquals(View.GONE, chip.getVisibility());
	}

	@Test
	public void theRoundBackButtonLeavesTheLastPage() {
		SettingsActivity activity = activity();
		View back = activity.findViewById(R.id.st_header_back);
		assertNotNull(back.getContentDescription());
		back.performClick();
		idle();
		assertTrue(activity.isFinishing());
	}

	@Test
	public void thePanicRowOpensThePanicPageAndDoesNothingElse() {
		SettingsActivity activity = activity();
		forgetStartedActivities(activity);
		page(activity).requireView().findViewById(R.id.st_panic_card)
				.performClick();
		idle();
		Intent started = shadowOf(activity).getNextStartedActivity();
		assertNotNull(started);
		assertEquals(PanicPreferencesActivity.class.getName(),
				started.getComponent().getClassName());
		assertNull(shadowOf(activity).getNextStartedActivity());
	}

	@Test
	public void theDecoyRowOpensTheDecoyPage() {
		SettingsActivity activity = activity();
		page(activity).requireView().findViewById(R.id.st_decoy_card)
				.performClick();
		idle();
		assertTrue(page(activity) instanceof DecoyFragment);
		assertEquals(activity.getString(R.string.decoy_title),
				((TextView) activity.findViewById(R.id.st_header_title))
						.getText().toString());
	}

	@Test
	public void theSecurityReviewsAreLeftToTheAboutPage() {
		SettingsActivity activity = activity();
		List<String> texts = new ArrayList<>();
		collectTexts(page(activity).requireView(), texts);
		assertFalse(texts.isEmpty());
		assertFalse(texts.contains(
				activity.getString(R.string.st_security_reviews_title)));
		assertFalse(texts.contains(
				activity.getString(R.string.st_security_reviews_summary)));
	}

	private static void collectTexts(View view, List<String> out) {
		if (view instanceof TextView) {
			out.add(((TextView) view).getText().toString());
		}
		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup) view;
			for (int i = 0; i < group.getChildCount(); i++) {
				collectTexts(group.getChildAt(i), out);
			}
		}
	}

	@Test
	public void theDisplayRowNamesTheThemeInUse() {
		SettingsActivity activity = activity();
		TextView value = page(activity).requireView()
				.findViewById(R.id.st_display_value);
		assertEquals(activity.getString(DisplayFragment.themeLabel(activity,
						EarlyPrefs.theme(activity))),
				value.getText().toString());
	}

	@Test
	public void everyRowOfTheOldPageIsStillThere() {
		SettingsActivity activity = activity();
		View root = page(activity).requireView();
		for (int id : new int[] {R.id.avatar_card, R.id.avatar_image,
				R.id.username_text, R.id.change_avatar_button,
				R.id.profiles_card, R.id.my_identity_card,
				R.id.invite_links_card, R.id.network_card, R.id.updates_card,
				R.id.security_card, R.id.backup_card, R.id.clean_file_card,
				R.id.display_card, R.id.notifications_card,
				R.id.invite_friends_card, R.id.support_card, R.id.about_card,
				R.id.sign_out_card}) {
			assertNotNull(activity.getResources().getResourceEntryName(id),
					root.findViewById(id));
		}
	}

	private static void forgetStartedActivities(SettingsActivity activity) {
		while (shadowOf(activity).getNextStartedActivity() != null) {
			idle();
		}
	}

	private static Fragment page(SettingsActivity activity) {
		return activity.getSupportFragmentManager()
				.findFragmentById(R.id.fragmentContainer);
	}

	private static SettingsActivity activity() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		idle();
		return activity;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
