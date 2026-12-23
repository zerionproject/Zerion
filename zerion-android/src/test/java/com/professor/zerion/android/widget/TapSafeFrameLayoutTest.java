package com.professor.zerion.android.widget;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.InputDevice;
import android.view.MotionEvent;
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

	private static MotionEvent down(int flags) {
		return touch(MotionEvent.ACTION_DOWN, flags);
	}

	@Test
	public void aPartlyCoveredTouchCountsOnlyWhereAskedAndBelowAndroidTwelve() {
		int partly = FLAG_WINDOW_IS_PARTIALLY_OBSCURED;
		assertTrue(TapSafeFrameLayout.covered(partly, true, 29));
		assertTrue(TapSafeFrameLayout.covered(partly, true, 30));
		assertFalse(TapSafeFrameLayout.covered(partly, true, 31));
		assertFalse(TapSafeFrameLayout.covered(partly, true, 34));
		assertFalse(TapSafeFrameLayout.covered(partly, false, 29));
		assertFalse(TapSafeFrameLayout.covered(partly, false, 30));
		assertFalse(TapSafeFrameLayout.covered(0, true, 29));
		for (int sdk : new int[] {29, 30, 31, 34}) {
			assertTrue(TapSafeFrameLayout.covered(FLAG_WINDOW_IS_OBSCURED,
					true, sdk));
			assertTrue(TapSafeFrameLayout.covered(FLAG_WINDOW_IS_OBSCURED,
					false, sdk));
		}
	}

	@Test
	public void aWalletSurfaceRefusesAPartlyCoveredTouchAndWarns() {
		assertEquals(FLAG_WINDOW_IS_PARTIALLY_OBSCURED,
				down(FLAG_WINDOW_IS_PARTIALLY_OBSCURED).getFlags()
						& FLAG_WINDOW_IS_PARTIALLY_OBSCURED);
		TapSafeFrameLayout surface = new TapSafeFrameLayout(ctx);
		surface.setRefusePartlyCovered(true);
		int[] warned = new int[1];
		surface.setOnTapFilteredListener(() -> {
			warned[0]++;
			return true;
		});

		assertTrue(surface.onFilterTouchEventForSecurity(down(0)));
		assertEquals(0, warned[0]);
		assertFalse(surface.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_PARTIALLY_OBSCURED)));
		assertEquals(1, warned[0]);
		assertFalse(surface.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_OBSCURED)));
		assertEquals(2, warned[0]);

		surface.setOnTapFilteredListener(null);
		assertFalse(surface.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_PARTIALLY_OBSCURED)));
	}

	@Test
	public void anOrdinaryScreenBehavesAsBefore() {
		TapSafeFrameLayout screen = new TapSafeFrameLayout(ctx);
		assertTrue(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_PARTIALLY_OBSCURED)));
		assertFalse(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_OBSCURED)));
		screen.setOnTapFilteredListener(() -> true);
		assertTrue(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_OBSCURED)));
		screen.setOnTapFilteredListener(() -> false);
		assertFalse(screen.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_OBSCURED)));
	}

	@Test
	@Config(sdk = 31)
	public void androidTwelveKeepsItsOwnHandlingOfPartCover() {
		TapSafeFrameLayout surface = new TapSafeFrameLayout(ctx);
		surface.setRefusePartlyCovered(true);
		assertTrue(surface.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_PARTIALLY_OBSCURED)));
		assertFalse(surface.onFilterTouchEventForSecurity(
				down(FLAG_WINDOW_IS_OBSCURED)));
	}

	@Test
	public void aGuardedButtonIsNotPressedThroughAPartCover() {
		Activity host = Robolectric.buildActivity(Activity.class).setup()
				.get();
		Button confirm = new Button(host);
		host.setContentView(confirm);
		shadowOf(Looper.getMainLooper()).idle();
		int[] pressed = new int[1];
		int[] warned = new int[1];
		confirm.setOnClickListener(v -> pressed[0]++);
		TapSafeFrameLayout.refuseCoveredTaps(confirm, () -> {
			warned[0]++;
			return true;
		});

		confirm.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN,
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED));
		confirm.dispatchTouchEvent(touch(MotionEvent.ACTION_UP,
				FLAG_WINDOW_IS_PARTIALLY_OBSCURED));
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(0, pressed[0]);
		assertEquals(1, warned[0]);

		confirm.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, 0));
		confirm.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, 0));
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(1, pressed[0]);
		assertEquals(1, warned[0]);
	}
}
