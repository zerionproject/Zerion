package com.professor.zerion.android.account;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.account.BackgroundSteps.Page;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import androidx.lifecycle.Lifecycle;
import androidx.test.espresso.Espresso;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class BackgroundStepScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Rule
	public ActivityScenarioRule<SetupActivity> rule =
			new ActivityScenarioRule<>(SetupActivity.class);

	@Before
	public void waitForTheActivity() {
		rule.getScenario().moveToState(Lifecycle.State.RESUMED);
		Espresso.onIdle();
		BackgroundStepSeen.take();
	}

	private DozeFragment show(SetupActivity activity, List<Page> pages) {
		DozeFragment fragment = DozeFragment.newInstance();
		fragment.pages = pages;
		activity.getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, fragment,
						fragment.getUniqueTag())
				.commitNow();
		return fragment;
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	@Test
	public void theFirstPageShowsWhatAndroidAllowsToday() {
		rule.getScenario().onActivity(activity -> {
			DozeFragment fragment = show(activity,
					Collections.singletonList(Page.ANDROID));
			View root = fragment.requireView();
			boolean allowed = fragment.isAllowed();
			assertEquals(activity.getString(R.string.setup_step_indicator,
					3, 3), text(root, R.id.hmDozeStep));
			assertEquals(VISIBLE,
					root.findViewById(R.id.hmDozeStates).getVisibility());
			assertEquals(VISIBLE,
					root.findViewById(R.id.hmDozeCost).getVisibility());
			assertEquals(GONE,
					root.findViewById(R.id.hmDozeSteps).getVisibility());
			assertEquals(GONE,
					root.findViewById(R.id.hmDozeBadge).getVisibility());
			assertEquals(GONE, root.findViewById(R.id.hmDozeVendorNote)
					.getVisibility());
			assertEquals(allowed,
					root.findViewById(R.id.hmDozeAllowed).isSelected());
			assertEquals(!allowed,
					root.findViewById(R.id.hmDozeDenied).isSelected());
			assertEquals(allowed ? VISIBLE : GONE,
					root.findViewById(R.id.hmDozeAllowedNow)
							.getVisibility());
			assertEquals(allowed ? GONE : VISIBLE,
					root.findViewById(R.id.hmDozeDeniedNow)
							.getVisibility());
			assertEquals(activity.getString(allowed
							? R.string.continue_button
							: R.string.dnkm_doze_button),
					text(root, R.id.hmDozePrimary));
		});
	}

	@Test
	public void notNowOnTheLastPageEndsSetupAndRemembersTheStep() {
		rule.getScenario().onActivity(activity -> {
			DozeFragment fragment = show(activity,
					Collections.singletonList(Page.XIAOMI_RECENT));
			assertFalse(activity.isFinishing());
			fragment.requireView().findViewById(R.id.hmDozeSecondary)
					.performClick();
			assertTrue(activity.isFinishing());
			assertTrue(BackgroundStepSeen.take());
		});
	}

	@Test
	public void backOnTheStepCountsAsNotNow() {
		rule.getScenario().onActivity(activity -> {
			show(activity, Collections.singletonList(Page.ANDROID));
			activity.onBackPressed();
			assertTrue(activity.isFinishing());
			assertTrue(BackgroundStepSeen.take());
		});
	}

	@Test
	public void aVendorPageListsItsStepsAndKeepsBothButtons() {
		rule.getScenario().onActivity(activity -> {
			DozeFragment fragment = show(activity,
					Arrays.asList(Page.XIAOMI_LOCK, Page.XIAOMI_RECENT));
			View root = fragment.requireView();
			assertEquals(activity.getString(R.string.hm_doze_one_more),
					text(root, R.id.hmDozeStep));
			assertEquals(VISIBLE,
					root.findViewById(R.id.hmDozeBadge).getVisibility());
			assertEquals(GONE,
					root.findViewById(R.id.hmDozeStates).getVisibility());
			assertEquals(GONE,
					root.findViewById(R.id.hmDozeCost).getVisibility());
			ViewGroup steps = root.findViewById(R.id.hmDozeSteps);
			assertEquals(VISIBLE, steps.getVisibility());
			List<String> expected = BackgroundSteps.numbered(
					activity.getString(R.string.dnkm_xiaomi_lock_apps_text));
			assertEquals(expected.size(), steps.getChildCount());
			for (int i = 0; i < expected.size(); i++) {
				View row = steps.getChildAt(i);
				assertEquals(String.valueOf(i + 1),
						text(row, R.id.hmStepNumber));
				assertEquals(expected.get(i), text(row, R.id.hmStepText));
			}
			assertEquals(activity.getString(
							R.string.dnkm_xiaomi_lock_apps_help),
					text(root, R.id.hmDozeBody));
			assertEquals(activity.getString(
							R.string.dnkm_xiaomi_lock_apps_button),
					text(root, R.id.hmDozePrimary));
			Button secondary = root.findViewById(R.id.hmDozeSecondary);
			assertEquals(activity.getString(R.string.restore_pause_not_now),
					secondary.getText().toString());

			root.findViewById(R.id.hmDozePrimary).performClick();
			assertEquals(activity.getString(R.string.hm_doze_done),
					secondary.getText().toString());
			assertFalse(activity.isFinishing());

			secondary.performClick();
			assertFalse(activity.isFinishing());
			assertEquals(activity.getString(R.string.hm_doze_done),
					text(root, R.id.hmDozePrimary));
			assertEquals(activity.getString(R.string.restore_pause_not_now),
					secondary.getText().toString());
			List<String> recent = BackgroundSteps.numbered(
					activity.getString(DozeFragment.vendorSteps(
							Page.XIAOMI_RECENT)));
			assertEquals(recent.size(), steps.getChildCount());

			root.findViewById(R.id.hmDozePrimary).performClick();
			assertTrue(activity.isFinishing());
			assertTrue(BackgroundStepSeen.take());
		});
	}
}
