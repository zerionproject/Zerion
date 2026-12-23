package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.panic.PanicPreferencesFragment;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import android.content.SharedPreferences;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class PanicButtonHoldTest {

	static {
		TestAndroidKeyStore.register();
	}

	public static class Probe extends SettingsActivity {

		final List<String> panics = new ArrayList<>();

		@Override
		protected void signOut(boolean removeFromRecentApps,
				boolean deleteAccount) {
			panics.add((removeFromRecentApps ? "exit, " : "stay, ")
					+ (deleteAccount ? "wipe" : "sign out"));
		}
	}

	@After
	public void forgetPanicChoice() {
		prefs().edit()
				.remove(PanicPreferencesFragment.KEY_LOCK)
				.remove(PanicPreferencesFragment.KEY_PURGE)
				.commit();
	}

	@Test
	public void aShortTapErasesNothingAndOnlyShowsTheHint() {
		configure(true, true);
		Probe activity = activity();
		View button = button(activity);
		ShadowDialog.reset();
		touch(button, MotionEvent.ACTION_DOWN);
		touch(button, MotionEvent.ACTION_UP);
		idleFor(PanicHold.HOLD_MS * 3);
		assertEquals(Collections.emptyList(), activity.panics);
		assertNull(ShadowDialog.getLatestDialog());
		assertEquals(activity.getString(R.string.sp_panic_hint),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void theButtonRunsTheConfiguredWipeAndLooksDangerous() {
		configure(true, true);
		Probe activity = activity();
		assertEquals(activity.getString(R.string.sp_panic_hold_wipe),
				subtitle(activity));
		assertTrue(activity.findViewById(R.id.sp_header_panic_circle)
				.isActivated());
		hold(activity);
		assertEquals(Collections.singletonList("exit, wipe"),
				activity.panics);
	}

	@Test
	public void aWipeStoredWithoutSignOutStillWipesAsThePanicAppWould() {
		configure(false, true);
		Probe activity = activity();
		hold(activity);
		assertEquals(Collections.singletonList("exit, wipe"),
				activity.panics);
	}

	@Test
	public void withNothingConfiguredTheButtonSignsOut() {
		configure(false, false);
		Probe activity = activity();
		assertEquals(activity.getString(R.string.sp_panic_hold_sign_out),
				subtitle(activity));
		assertFalse(activity.findViewById(R.id.sp_header_panic_circle)
				.isActivated());
		hold(activity);
		assertEquals(Collections.singletonList("exit, sign out"),
				activity.panics);
	}

	@Test
	public void withTheDefaultsTheButtonSignsOut() {
		forgetPanicChoice();
		Probe activity = activity();
		hold(activity);
		assertEquals(Collections.singletonList("exit, sign out"),
				activity.panics);
	}

	@Test
	public void theAccessibilityActionOpensTheConfirmSheetInsteadOfTheHold() {
		configure(true, false);
		Probe activity = activity();
		View button = button(activity);
		ShadowDialog.reset();
		assertTrue(button.performAccessibilityAction(
				AccessibilityNodeInfoCompat.ACTION_CLICK, null));
		idle();
		assertEquals(Collections.emptyList(), activity.panics);
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertTrue(sheet instanceof BottomSheetDialog);
		assertTrue(sheet.isShowing());
		assertEquals(activity.getString(R.string.sp_panic_confirm_sign_out),
				((TextView) sheet.findViewById(R.id.sheetMessage)).getText()
						.toString());
		assertEquals(View.GONE,
				sheet.findViewById(R.id.sheetDanger).getVisibility());
		sheet.findViewById(R.id.sheetPrimary).performClick();
		idle();
		assertEquals(Collections.singletonList("exit, sign out"),
				activity.panics);
	}

	@Test
	public void theConfirmSheetNamesTheWipeAndCancelDoesNothing() {
		configure(true, true);
		Probe activity = activity();
		ShadowDialog.reset();
		assertTrue(button(activity).performAccessibilityAction(
				AccessibilityNodeInfoCompat.ACTION_CLICK, null));
		idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		assertEquals(activity.getString(R.string.sp_panic_confirm_wipe),
				((TextView) sheet.findViewById(R.id.sheetMessage)).getText()
						.toString());
		assertEquals(View.VISIBLE,
				sheet.findViewById(R.id.sheetDanger).getVisibility());
		sheet.findViewById(R.id.sheetSecondary).performClick();
		idle();
		assertEquals(Collections.emptyList(), activity.panics);
		assertFalse(sheet.isShowing());
	}

	@Test
	public void theButtonHasALabelAndIsShownOnlyOnTheFirstPage() {
		Probe activity = activity();
		View panel = activity.findViewById(R.id.sp_header_panic);
		assertEquals(View.VISIBLE, panel.getVisibility());
		assertNotNull(button(activity).getContentDescription());
		activity.getSupportFragmentManager()
				.findFragmentById(R.id.fragmentContainer).requireView()
				.findViewById(R.id.security_card).performClick();
		idle();
		assertEquals(View.GONE, panel.getVisibility());
		activity.onBackPressed();
		idle();
		assertEquals(View.VISIBLE, panel.getVisibility());
	}

	private void hold(Probe activity) {
		View button = button(activity);
		touch(button, MotionEvent.ACTION_DOWN);
		idleFor(PanicHold.HOLD_MS + 20);
		touch(button, MotionEvent.ACTION_UP);
		idle();
	}

	private static String subtitle(Probe activity) {
		return ((TextView) activity.findViewById(
				R.id.sp_header_panic_subtitle)).getText().toString();
	}

	private static View button(Probe activity) {
		return activity.findViewById(R.id.sp_header_panic_button);
	}

	private static void touch(View view, int action) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, 10f, 10f, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	private void configure(boolean signOut, boolean wipe) {
		prefs().edit()
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, signOut)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, wipe)
				.commit();
	}

	private static SharedPreferences prefs() {
		return ((ZerionApplication) RuntimeEnvironment.getApplication())
				.getApplicationComponent().uiPreferences();
	}

	private static Probe activity() {
		Probe activity = Robolectric.buildActivity(Probe.class).setup().get();
		idle();
		return activity;
	}

	private static void idleFor(long ms) {
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
