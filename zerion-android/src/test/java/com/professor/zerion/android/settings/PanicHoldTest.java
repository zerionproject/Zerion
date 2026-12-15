package com.professor.zerion.android.settings;

import android.app.Activity;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.time.Duration;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class PanicHoldTest {

	public static class Host extends Activity {

		FrameLayout button;
		ProgressBar ring;
		PanicHold hold;
		int fired, hints, confirms;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			LinearLayout root = new LinearLayout(this);
			button = new FrameLayout(this);
			button.setClickable(true);
			ring = new ProgressBar(this, null,
					android.R.attr.progressBarStyleHorizontal);
			ring.setIndeterminate(false);
			ring.setMax(1000);
			root.addView(button, new LinearLayout.LayoutParams(200, 200));
			root.addView(ring, new LinearLayout.LayoutParams(200, 20));
			setContentView(root);
			hold = new PanicHold(button, ring, () -> fired++, () -> hints++,
					() -> confirms++);
			hold.describe("Use it");
		}
	}

	@Test
	public void itFiresOnlyOnceTheHoldIsComplete() {
		Host host = host();
		touch(host.button, MotionEvent.ACTION_DOWN);
		idleFor(PanicHold.HOLD_MS / 2);
		assertEquals(0, host.fired);
		assertTrue(host.ring.getProgress() > 0);
		assertTrue(host.ring.getProgress() < host.ring.getMax());
		idleFor(PanicHold.HOLD_MS / 2 - 20);
		assertEquals(0, host.fired);
		idleFor(40);
		assertEquals(1, host.fired);
		assertEquals(host.ring.getMax(), host.ring.getProgress());
		assertEquals(HapticFeedbackConstants.LONG_PRESS,
				shadowOf(host.button).lastHapticFeedbackPerformed());
		touch(host.button, MotionEvent.ACTION_UP);
		idleFor(PanicHold.HOLD_MS * 2);
		assertEquals(1, host.fired);
		assertEquals(0, host.hints);
		assertEquals(0, host.confirms);
	}

	@Test
	public void releasingEarlyCancelsAndShowsTheHint() {
		Host host = host();
		touch(host.button, MotionEvent.ACTION_DOWN);
		idleFor(PanicHold.HOLD_MS - 100);
		assertTrue(host.ring.getProgress() > 0);
		touch(host.button, MotionEvent.ACTION_UP);
		assertEquals(0, host.ring.getProgress());
		idleFor(PanicHold.HOLD_MS * 3);
		assertEquals(0, host.fired);
		assertEquals(1, host.hints);
	}

	@Test
	public void aShortTapOnlyShowsTheHint() {
		Host host = host();
		touch(host.button, MotionEvent.ACTION_DOWN);
		touch(host.button, MotionEvent.ACTION_UP);
		idleFor(PanicHold.HOLD_MS * 3);
		assertEquals(0, host.fired);
		assertEquals(1, host.hints);
		assertEquals(0, host.confirms);
	}

	@Test
	public void slidingOffTheButtonCancelsTheHold() {
		Host host = host();
		touch(host.button, MotionEvent.ACTION_DOWN);
		idleFor(500);
		touchAt(host.button, MotionEvent.ACTION_MOVE, -400f, -400f);
		idleFor(PanicHold.HOLD_MS * 3);
		touch(host.button, MotionEvent.ACTION_UP);
		idleFor(PanicHold.HOLD_MS);
		assertEquals(0, host.fired);
		assertEquals(0, host.ring.getProgress());
	}

	@Test
	public void aCancelledGestureFiresNothing() {
		Host host = host();
		touch(host.button, MotionEvent.ACTION_DOWN);
		idleFor(1000);
		touch(host.button, MotionEvent.ACTION_CANCEL);
		idleFor(PanicHold.HOLD_MS * 3);
		assertEquals(0, host.fired);
		assertEquals(0, host.hints);
	}

	@Test
	public void itFiresOnceUntilItIsReset() {
		Host host = host();
		holdFully(host);
		holdFully(host);
		assertEquals(1, host.fired);
		host.hold.reset();
		holdFully(host);
		assertEquals(2, host.fired);
	}

	@Test
	public void theAccessibilityActionOpensTheConfirmationInsteadOfTheHold() {
		Host host = host();
		AccessibilityNodeInfo info = host.button.createAccessibilityNodeInfo();
		boolean labelled = false;
		for (AccessibilityNodeInfo.AccessibilityAction a
				: info.getActionList()) {
			if (a.getId() == AccessibilityNodeInfo.ACTION_CLICK
					&& "Use it".contentEquals(a.getLabel())) {
				labelled = true;
			}
		}
		assertTrue(labelled);
		assertTrue(host.button.performAccessibilityAction(
				AccessibilityNodeInfoCompat.ACTION_CLICK, null));
		idle();
		assertEquals(1, host.confirms);
		assertEquals(0, host.fired);
	}

	@Test
	public void aKeyboardClickOpensTheConfirmationToo() {
		Host host = host();
		host.button.performClick();
		idle();
		assertEquals(1, host.confirms);
		assertEquals(0, host.fired);
	}

	private static void holdFully(Host host) {
		touch(host.button, MotionEvent.ACTION_DOWN);
		idleFor(PanicHold.HOLD_MS + 20);
		touch(host.button, MotionEvent.ACTION_UP);
		idle();
	}

	private static void touch(View view, int action) {
		touchAt(view, action, 10f, 10f);
	}

	private static void touchAt(View view, int action, float x, float y) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
		view.dispatchTouchEvent(event);
		event.recycle();
	}

	private static Host host() {
		Host host = Robolectric.buildActivity(Host.class).setup().get();
		idle();
		return host;
	}

	private static void idleFor(long ms) {
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
