package com.professor.zerion.android.widget;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static android.view.MotionEvent.FLAG_WINDOW_IS_OBSCURED;
import static android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 30)
public class TapSafeFrameLayoutTest {

	private final Context ctx = ApplicationProvider.getApplicationContext();

	public static MotionEvent touch(int action, int flags) {
		MotionEvent.PointerProperties finger =
				new MotionEvent.PointerProperties();
		finger.id = 0;
		finger.toolType = MotionEvent.TOOL_TYPE_FINGER;
		MotionEvent.PointerCoords at = new MotionEvent.PointerCoords();
		at.x = 2;
		at.y = 2;
		at.pressure = 1;
		at.size = 1;
		return MotionEvent.obtain(10, 10, action, 1,
				new MotionEvent.PointerProperties[] {finger},
				new MotionEvent.PointerCoords[] {at}, 0, 0, 1f, 1f, 0, 0,
				InputDevice.SOURCE_TOUCHSCREEN, flags);
	}

	public static void tap(View target, int flags) {
		target.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, flags));
		target.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, flags));
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static MotionEvent down(int flags) {
		return touch(MotionEvent.ACTION_DOWN, flags);
	}

	@Test
	public void aPartCoverCountsOnlyBelowAndroidTwelve() {
		int partly = FLAG_WINDOW_IS_PARTIALLY_OBSCURED;
		assertEquals(partly, down(partly).getFlags() & partly);
		assertTrue(TapSafeFrameLayout.partlyCovered(partly, 29));
		assertTrue(TapSafeFrameLayout.partlyCovered(partly, 30));
		assertFalse(TapSafeFrameLayout.partlyCovered(partly, 31));
		assertFalse(TapSafeFrameLayout.partlyCovered(partly, 34));
		assertFalse(TapSafeFrameLayout.partlyCovered(0, 29));
		assertFalse(TapSafeFrameLayout.partlyCovered(FLAG_WINDOW_IS_OBSCURED,
				30));
	}

	@Test
	public void aScreenIsClosedOnlyToAFullCover() {
		TapSafeFrameLayout screen = new TapSafeFrameLayout(ctx);
		assertTrue(screen.onFilterTouchEventForSecurity(down(0)));
		assertTrue(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_PARTIALLY_OBSCURED)));
		assertFalse(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_OBSCURED)));
		int[] warned = new int[1];
		screen.setOnTapFilteredListener(() -> {
			warned[0]++;
			return true;
		});
		assertTrue(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_PARTIALLY_OBSCURED)));
		assertEquals(0, warned[0]);
		assertTrue(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_OBSCURED)));
		assertEquals(1, warned[0]);
		screen.setOnTapFilteredListener(() -> false);
		assertFalse(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_OBSCURED)));
	}

	private int[] pressedAndWarned(int flags, boolean guarded) {
		Activity host = Robolectric.buildActivity(Activity.class).setup()
				.get();
		Button confirm = new Button(host);
		host.setContentView(confirm);
		shadowOf(Looper.getMainLooper()).idle();
		int[] seen = new int[2];
		confirm.setOnClickListener(v -> seen[0]++);
		if (guarded) {
			TapSafeFrameLayout.refusePartlyCoveredTaps(confirm, () -> {
				seen[1]++;
				return true;
			});
		}
		tap(confirm, flags);
		return seen;
	}

	@Test
	public void aGuardedButtonIsNotPressedThroughAPartCover() {
		assertEquals("0 pressed, 1 warned", said(pressedAndWarned(
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED, true)));
		assertEquals("1 pressed, 0 warned", said(pressedAndWarned(0, true)));
		assertEquals("1 pressed, 0 warned", said(pressedAndWarned(
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED, false)));
	}

	@Test
	@Config(sdk = 31)
	public void androidTwelveKeepsItsOwnHandlingOfPartCover() {
		assertEquals("1 pressed, 0 warned", said(pressedAndWarned(
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED, true)));
	}

	private static String said(int[] seen) {
		return seen[0] + " pressed, " + seen[1] + " warned";
	}
}
