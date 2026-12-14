package com.professor.zerion.android.conversation.voice;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.conversation.voice.HoldToRecordGesture.State;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.UiUtils;
import com.professor.zerion.android.view.TextInputView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAccessibilityManager;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import androidx.appcompat.app.AppCompatActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class HoldToRecordButtonTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final float X = 40f;
	private static final float Y = 40f;
	private static final long T0 = 10_000L;
	private static final long LONG_HOLD = 3L * HoldToRecordGesture.MIN_HOLD_MS;

	private AppCompatActivity activity;
	private View mic;
	private View inputBox;
	private View strip;
	private View hints;
	private View slideHint;
	private TextView advice;
	private TextView timer;
	private FakeRecorder recorder;
	private HoldToRecordButton button;
	private float cancelPx;
	private float lockPx;

	private static final class FakeRecorder
			implements HoldToRecordButton.Recorder {

		final List<String> calls = new ArrayList<>();
		boolean allowed = true;
		boolean starts = true;
		int asked;
		@Nullable
		HoldToRecordButton button;

		@Override
		public boolean mayRecord() {
			asked++;
			return allowed;
		}

		@Override
		public boolean startHeld() {
			calls.add("startHeld");
			return starts;
		}

		@Override
		public boolean startLocked() {
			calls.add("startLocked");
			return starts;
		}

		@Override
		public void lockHeld() {
			calls.add("lock");
		}

		@Override
		public void send() {
			calls.add("send");
			if (button != null) button.onRecordingEnded();
		}

		@Override
		public void cancel() {
			calls.add("cancel");
			if (button != null) button.onRecordingEnded();
		}
	}

	@Before
	public void setUp() {
		activity = Robolectric.buildActivity(AppCompatActivity.class)
				.setup().get();
		activity.setTheme(R.style.ZerionTheme_NoActionBar);
		FrameLayout root = new FrameLayout(activity);
		TextInputView input = new TextInputView(activity);
		hints = LayoutInflater.from(activity).inflate(
				R.layout.view_voice_hold_hints, root, false);
		root.addView(hints);
		root.addView(input);
		activity.setContentView(root);
		mic = input.findViewById(R.id.voiceButton);
		inputBox = input.findViewById(R.id.inputBox);
		strip = input.findViewById(R.id.voiceHoldStrip);
		timer = strip.findViewById(R.id.voiceHoldTimer);
		slideHint = hints.findViewById(R.id.voiceHoldSlideHint);
		advice = hints.findViewById(R.id.voiceHoldAdvice);
		float density = activity.getResources().getDisplayMetrics().density;
		cancelPx = HoldToRecordGesture.CANCEL_DISTANCE_DP * density;
		lockPx = HoldToRecordGesture.LOCK_DISTANCE_DP * density;
		recorder = new FakeRecorder();
		ShadowToast.reset();
	}

	private void bind() {
		button = new HoldToRecordButton(mic, inputBox, strip, hints, recorder);
		recorder.button = button;
	}

	private ShadowAccessibilityManager talkBack() {
		return shadowOf((AccessibilityManager) activity.getSystemService(
				Context.ACCESSIBILITY_SERVICE));
	}

	private boolean touch(int action, float x, float y, long time) {
		MotionEvent event = MotionEvent.obtain(T0, time, action, x, y, 0);
		try {
			return mic.dispatchTouchEvent(event);
		} finally {
			event.recycle();
		}
	}

	private void press() {
		assertTrue(touch(MotionEvent.ACTION_DOWN, X, Y, T0));
	}

	private void slideTo(float x, float y) {
		assertTrue(touch(MotionEvent.ACTION_MOVE, x, y, T0 + 100L));
	}

	private void releaseAfter(long heldMs) {
		assertTrue(touch(MotionEvent.ACTION_UP, X, Y, T0 + heldMs));
	}

	private static List<String> calls(String... names) {
		return Arrays.asList(names);
	}

	private void assertComposerAtRest() {
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(1f, inputBox.getAlpha(), 0f);
		assertEquals(View.GONE, slideHint.getVisibility());
		assertNull(mic.getBackgroundTintList());
		assertFalse(mic.isPressed());
	}

	@Test
	public void theComposerStartsAtRestWithTheUsualLabel() {
		bind();

		assertComposerAtRest();
		assertEquals(View.GONE, hints.getVisibility());
		assertEquals(State.IDLE, button.state());
		assertEquals(activity.getString(R.string.record_voice_message),
				mic.getContentDescription().toString());
		assertEquals(Collections.emptyList(), recorder.calls);
	}

	@Test
	public void theHoldStripSitsInTheSamePillAsTheInput() {
		bind();

		assertSame(inputBox.getParent(), strip.getParent());
		Object pill = inputBox.getParent().getParent();
		boolean micInPill = false;
		for (Object at = mic.getParent(); at instanceof View;
				at = ((View) at).getParent()) {
			if (at == pill) micInPill = true;
		}
		assertTrue(micInPill);
	}

	@Test
	public void holdingStartsRecordingAndShowsTheStripInsideThePill() {
		bind();

		press();

		assertEquals(calls("startHeld"), recorder.calls);
		assertEquals(State.HOLDING, button.state());
		assertEquals(View.VISIBLE, strip.getVisibility());
		assertEquals(0f, inputBox.getAlpha(), 0f);
		assertEquals(View.VISIBLE, inputBox.getVisibility());
		assertEquals(View.VISIBLE, mic.getVisibility());
		assertEquals("0:00", timer.getText().toString());
		assertEquals(View.VISIBLE, hints.getVisibility());
		assertEquals(View.VISIBLE, slideHint.getVisibility());
		assertEquals(View.GONE, advice.getVisibility());
		assertEquals(activity.getString(R.string.voice_hold_slide_to_cancel),
				((TextView) slideHint).getText().toString());
		TextView lockHint = strip.findViewById(R.id.voiceHoldLockHint);
		assertEquals(activity.getString(R.string.voice_hold_slide_up_to_lock),
				lockHint.getText().toString());
	}

	@Test
	public void theStripDrawsTheLevelsOnlyWhileHoldingAndForgetsThemAfter() {
		bind();
		VoiceWaveformView waveform =
				strip.findViewById(R.id.voiceHoldWaveform);
		TextView lockHint = strip.findViewById(R.id.voiceHoldLockHint);

		button.showLevel(40);
		assertEquals("nothing is kept before a recording", 0,
				waveform.levelCount());

		press();
		button.showLevel(40);
		button.showLevel(60);
		assertEquals(2, waveform.levelCount());
		assertEquals(View.VISIBLE, waveform.getVisibility());
		assertEquals("the lock hint stays next to the waveform",
				View.VISIBLE, lockHint.getVisibility());

		releaseAfter(LONG_HOLD);
		assertEquals("the levels are dropped with the recording", 0,
				waveform.levelCount());
		button.showLevel(80);
		assertEquals(0, waveform.levelCount());
	}

	@Test
	public void theMicTurnsToTheDangerColorOnlyWhileHolding() {
		bind();

		press();

		ColorStateList tint = mic.getBackgroundTintList();
		assertNotNull(tint);
		assertEquals(UiUtils.resolveColorAttribute(activity,
				R.attr.zerionColorDanger), tint.getDefaultColor());

		releaseAfter(LONG_HOLD);

		assertNull(mic.getBackgroundTintList());
	}

	@Test
	public void releasingAfterAHoldSends() {
		bind();
		press();

		releaseAfter(HoldToRecordGesture.MIN_HOLD_MS);

		assertEquals(calls("startHeld", "send"), recorder.calls);
		assertEquals(State.IDLE, button.state());
		assertComposerAtRest();
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void aShortTapSendsNothingAndShowsTheHoldHint() {
		bind();
		press();

		releaseAfter(HoldToRecordGesture.MIN_HOLD_MS - 1L);

		assertEquals(calls("startHeld", "cancel"), recorder.calls);
		assertEquals(State.IDLE, button.state());
		assertComposerAtRest();
		assertEquals(activity.getString(R.string.hold_to_record),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void slidingTowardTheStartCancelsAndTheReleaseSendsNothing() {
		bind();
		press();

		slideTo(X - cancelPx + 2f, Y);

		assertEquals(calls("startHeld"), recorder.calls);
		assertTrue(slideHint.getAlpha() < 1f);
		assertTrue(slideHint.getTranslationX() < 0f);

		slideTo(X - cancelPx - 1f, Y);

		assertEquals(calls("startHeld", "cancel"), recorder.calls);
		assertComposerAtRest();
		assertEquals(1f, slideHint.getAlpha(), 0f);
		assertEquals(0f, slideHint.getTranslationX(), 0f);

		slideTo(X, Y);
		releaseAfter(LONG_HOLD);

		assertEquals(calls("startHeld", "cancel"), recorder.calls);
		assertEquals(State.IDLE, button.state());
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void slidingTowardTheEndDoesNotCancel() {
		bind();
		press();

		slideTo(X + 3f * cancelPx, Y);
		releaseAfter(LONG_HOLD);

		assertEquals(calls("startHeld", "send"), recorder.calls);
	}

	@Test
	public void rightToLeftMirrorsTheCancelSlide() {
		mic.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
		assertEquals(View.LAYOUT_DIRECTION_RTL, mic.getLayoutDirection());
		bind();
		press();

		slideTo(X - 3f * cancelPx, Y);

		assertEquals(calls("startHeld"), recorder.calls);

		slideTo(X + cancelPx / 2f, Y);

		assertTrue(slideHint.getTranslationX() > 0f);

		slideTo(X + cancelPx + 1f, Y);

		assertEquals(calls("startHeld", "cancel"), recorder.calls);
	}

	@Test
	public void slidingUpLocksAndTheReleaseDoesNotSend() {
		bind();
		button.setAdvice("Keep it short");
		press();

		slideTo(X, Y - lockPx - 1f);

		assertEquals(calls("startHeld", "lock"), recorder.calls);
		assertEquals(State.LOCKED, button.state());
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(View.GONE, slideHint.getVisibility());
		assertEquals(View.VISIBLE, advice.getVisibility());
		assertNull(mic.getBackgroundTintList());

		releaseAfter(LONG_HOLD);

		assertEquals(calls("startHeld", "lock"), recorder.calls);
		assertEquals(State.LOCKED, button.state());

		button.onRecordingEnded();

		assertEquals(State.IDLE, button.state());
		assertEquals(View.GONE, hints.getVisibility());
	}

	@Test
	public void aCancelledTouchCancelsTheRecording() {
		bind();
		press();

		assertTrue(touch(MotionEvent.ACTION_CANCEL, X, Y, T0 + LONG_HOLD));

		assertEquals(calls("startHeld", "cancel"), recorder.calls);
		assertEquals(State.IDLE, button.state());
		assertComposerAtRest();
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void theAdviceChipShowsOnlyWhileRecordingAndOnlyWhenSet() {
		bind();
		button.setAdvice("Keep it under 30 seconds");

		assertEquals(View.GONE, hints.getVisibility());

		press();

		assertEquals(View.VISIBLE, advice.getVisibility());
		assertEquals("Keep it under 30 seconds", advice.getText().toString());

		releaseAfter(LONG_HOLD);

		assertEquals(View.GONE, advice.getVisibility());
		assertEquals(View.GONE, hints.getVisibility());

		button.setAdvice(null);
		press();

		assertEquals(View.GONE, advice.getVisibility());
		assertEquals(View.VISIBLE, slideHint.getVisibility());
	}

	@Test
	public void theTimerShowsWhatTheRecorderReports() {
		bind();
		press();

		button.showElapsed(12_400L);

		assertEquals("0:12", timer.getText().toString());
		assertEquals("1:05", HoldToRecordButton.formatElapsed(65_000L));
		assertEquals("0:00", HoldToRecordButton.formatElapsed(-5L));
		assertEquals("10:00", HoldToRecordButton.formatElapsed(600_000L));
	}

	@Test
	public void aRecordingThatEndsWhileHeldLeavesNothingToSend() {
		bind();
		press();

		button.onRecordingEnded();

		assertEquals(State.IDLE, button.state());
		assertComposerAtRest();

		slideTo(X - 2f * cancelPx, Y);
		releaseAfter(LONG_HOLD);

		assertEquals(calls("startHeld"), recorder.calls);
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void losingTheMicWhileHoldingCancelsTheRecording() {
		bind();
		press();

		mic.setEnabled(false);
		button.showElapsed(700L);

		assertEquals(calls("startHeld", "cancel"), recorder.calls);
		assertEquals(State.IDLE, button.state());
		assertComposerAtRest();
	}

	@Test
	public void aRecorderThatCannotStartLeavesTheComposerAlone() {
		recorder.starts = false;
		bind();

		press();

		assertEquals(calls("startHeld"), recorder.calls);
		assertEquals(State.IDLE, button.state());
		assertComposerAtRest();

		releaseAfter(LONG_HOLD);

		assertEquals(calls("startHeld"), recorder.calls);
	}

	@Test
	public void aPressWithoutPermissionRecordsNothingAndShowsTheHintOnceGranted() {
		recorder.allowed = false;
		bind();

		press();
		releaseAfter(LONG_HOLD);

		assertEquals(1, recorder.asked);
		assertEquals(Collections.emptyList(), recorder.calls);
		assertComposerAtRest();
		assertNull(ShadowToast.getLatestToast());

		recorder.allowed = true;
		button.onPermissionGranted();

		assertEquals(Collections.emptyList(), recorder.calls);
		assertEquals(State.IDLE, button.state());
		assertEquals(activity.getString(R.string.hold_to_record),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void anActivationWithoutPermissionStartsLockedOnceGranted() {
		recorder.allowed = false;
		bind();

		assertTrue(mic.performClick());

		assertEquals(Collections.emptyList(), recorder.calls);

		recorder.allowed = true;
		button.onPermissionGranted();

		assertEquals(calls("startLocked"), recorder.calls);
		assertEquals(State.LOCKED, button.state());
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void aKeyboardOrSwitchActivationStartsALockedRecording() {
		bind();

		assertTrue(mic.performClick());

		assertEquals(calls("startLocked"), recorder.calls);
		assertEquals(State.LOCKED, button.state());
		assertEquals(View.GONE, strip.getVisibility());

		assertTrue(mic.performClick());

		assertEquals(calls("startLocked"), recorder.calls);
	}

	@Test
	public void withTouchExplorationOneActivationStartsALockedRecording() {
		talkBack().setEnabled(true);
		talkBack().setTouchExplorationEnabled(true);
		bind();

		assertEquals(activity.getString(
						R.string.voice_record_start_description),
				mic.getContentDescription().toString());

		assertTrue(mic.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_CLICK, null));

		assertEquals(calls("startLocked"), recorder.calls);
		assertEquals(State.LOCKED, button.state());
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(1f, inputBox.getAlpha(), 0f);
	}

	@Test
	public void withTouchExplorationATouchIsNeverTreatedAsAHold() {
		talkBack().setEnabled(true);
		talkBack().setTouchExplorationEnabled(true);
		bind();

		touch(MotionEvent.ACTION_DOWN, X, Y, T0);
		touch(MotionEvent.ACTION_MOVE, X - 2f * cancelPx, Y, T0 + 100L);

		assertFalse(recorder.calls.contains("startHeld"));
		assertFalse(recorder.calls.contains("cancel"));
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(1f, inputBox.getAlpha(), 0f);
	}

	@Test
	public void theLabelSaysHoldModeAgainOnceTouchExplorationIsOff() {
		talkBack().setEnabled(true);
		talkBack().setTouchExplorationEnabled(true);
		bind();
		talkBack().setTouchExplorationEnabled(false);

		press();

		assertEquals(activity.getString(R.string.record_voice_message),
				mic.getContentDescription().toString());
		assertEquals(calls("startHeld"), recorder.calls);
	}
}
