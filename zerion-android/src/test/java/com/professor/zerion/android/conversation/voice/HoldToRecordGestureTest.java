package com.professor.zerion.android.conversation.voice;

import com.professor.zerion.android.conversation.voice.HoldToRecordGesture.Action;
import com.professor.zerion.android.conversation.voice.HoldToRecordGesture.State;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class HoldToRecordGestureTest {

	private static final float CANCEL = 100f;
	private static final float LOCK = 80f;
	private static final long MIN = 500L;
	private static final float X = 600f;
	private static final float Y = 900f;
	private static final float DELTA = 0.0001f;

	private final HoldToRecordGesture gesture =
			new HoldToRecordGesture(CANCEL, LOCK, MIN);

	@Test
	public void aNewGestureIsIdle() {
		assertEquals(State.IDLE, gesture.state());
		assertEquals(0f, gesture.cancelProgress(), DELTA);
		assertEquals(0f, gesture.lockProgress(), DELTA);
		assertFalse(gesture.isRightToLeft());
		assertFalse(gesture.isAccessibilityMode());
	}

	@Test
	public void pressingStartsAHeldRecording() {
		assertEquals(Action.START_HOLD, gesture.down(X, Y, 1_000L));
		assertEquals(State.HOLDING, gesture.state());
	}

	@Test
	public void holdingAndReleasingSends() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.SEND, gesture.up(1_000L + 2_000L));
		assertEquals(State.IDLE, gesture.state());
	}

	@Test
	public void releasingExactlyAtTheMinimumSends() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.SEND, gesture.up(1_000L + MIN));
	}

	@Test
	public void aShortTapDoesNotSend() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.TOO_SHORT, gesture.up(1_000L + MIN - 1L));
		assertEquals(State.IDLE, gesture.state());
	}

	@Test
	public void aReleaseStampedBeforeThePressDoesNotSend() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.TOO_SHORT, gesture.up(900L));
	}

	@Test
	public void theDefaultMinimumIsHalfASecond() {
		HoldToRecordGesture standard = new HoldToRecordGesture(1f);
		standard.down(X, Y, 0L);
		assertEquals(Action.TOO_SHORT, standard.up(499L));
		standard.down(X, Y, 10_000L);
		assertEquals(Action.SEND, standard.up(10_500L));
	}

	@Test
	public void theDistancesAreConvertedFromDpOnce() {
		HoldToRecordGesture dense = new HoldToRecordGesture(2.5f);

		assertEquals(HoldToRecordGesture.CANCEL_DISTANCE_DP * 2.5f,
				dense.cancelDistancePx(), DELTA);
		assertEquals(HoldToRecordGesture.LOCK_DISTANCE_DP * 2.5f,
				dense.lockDistancePx(), DELTA);
	}

	@Test
	public void distancesMustBePositive() {
		for (float[] bad : new float[][] {{0f, LOCK}, {CANCEL, 0f},
				{-1f, LOCK}, {CANCEL, -1f}, {Float.NaN, LOCK},
				{CANCEL, Float.NaN}}) {
			try {
				new HoldToRecordGesture(bad[0], bad[1], MIN);
				fail(bad[0] + " " + bad[1]);
			} catch (IllegalArgumentException expected) {
				assertTrue(true);
			}
		}
		try {
			new HoldToRecordGesture(CANCEL, LOCK, -1L);
			fail();
		} catch (IllegalArgumentException expected) {
			assertTrue(true);
		}
	}

	@Test
	public void slidingPastTheThresholdTowardTheStartCancelsAtOnce() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.NONE, gesture.move(X - CANCEL + 1f, Y));
		assertEquals(State.HOLDING, gesture.state());
		assertEquals(Action.CANCEL, gesture.move(X - CANCEL, Y));
		assertEquals(State.CANCELLED, gesture.state());
	}

	@Test
	public void slidingBackAfterTheCancelDoesNotBringTheRecordingBack() {
		gesture.down(X, Y, 1_000L);
		gesture.move(X - CANCEL - 20f, Y);

		assertEquals(Action.NONE, gesture.move(X, Y));
		assertEquals(State.CANCELLED, gesture.state());
		assertEquals(Action.NONE, gesture.up(5_000L));
		assertEquals(State.IDLE, gesture.state());
	}

	@Test
	public void slidingPartWayAndBackStillSendsOnRelease() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.NONE, gesture.move(X - CANCEL / 2f, Y));
		assertEquals(0.5f, gesture.cancelProgress(), DELTA);
		assertEquals(Action.NONE, gesture.move(X, Y));
		assertEquals(0f, gesture.cancelProgress(), DELTA);
		assertEquals(Action.SEND, gesture.up(3_000L));
	}

	@Test
	public void slidingTowardTheEndDoesNothing() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.NONE, gesture.move(X + 5f * CANCEL, Y));
		assertEquals(State.HOLDING, gesture.state());
		assertEquals(0f, gesture.cancelProgress(), DELTA);
		assertEquals(Action.SEND, gesture.up(3_000L));
	}

	@Test
	public void slidingDownDoesNothing() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.NONE, gesture.move(X, Y + 5f * LOCK));
		assertEquals(State.HOLDING, gesture.state());
		assertEquals(0f, gesture.lockProgress(), DELTA);
	}

	@Test
	public void rightToLeftMirrorsTheCancelDirection() {
		gesture.setRightToLeft(true);
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.NONE, gesture.move(X - 5f * CANCEL, Y));
		assertEquals(State.HOLDING, gesture.state());
		assertEquals(Action.NONE, gesture.move(X + CANCEL - 1f, Y));
		assertEquals(Action.CANCEL, gesture.move(X + CANCEL, Y));
		assertEquals(State.CANCELLED, gesture.state());
	}

	@Test
	public void slidingUpPastTheThresholdLocks() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.NONE, gesture.move(X, Y - LOCK + 1f));
		assertEquals(State.HOLDING, gesture.state());
		assertEquals(Action.LOCK, gesture.move(X, Y - LOCK));
		assertEquals(State.LOCKED, gesture.state());
	}

	@Test
	public void aLockedRecordingIgnoresTheFingerUntilTheRecordingEnds() {
		gesture.down(X, Y, 1_000L);
		gesture.move(X, Y - LOCK);

		assertEquals(Action.NONE, gesture.move(X - 5f * CANCEL, Y));
		assertEquals(Action.NONE, gesture.up(1_100L));
		assertEquals(State.LOCKED, gesture.state());
		assertEquals(Action.NONE, gesture.down(X, Y, 2_000L));
		assertEquals(Action.NONE, gesture.pointerCancel());
		assertEquals(Action.NONE, gesture.activate());
		assertEquals(State.LOCKED, gesture.state());

		gesture.recordingEnded();

		assertEquals(State.IDLE, gesture.state());
		assertEquals(Action.START_HOLD, gesture.down(X, Y, 9_000L));
	}

	@Test
	public void aQuickSlideUpLocksEvenBeforeTheMinimumHold() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.LOCK, gesture.move(X, Y - LOCK - 10f));
		assertEquals(Action.NONE, gesture.up(1_050L));
		assertEquals(State.LOCKED, gesture.state());
	}

	@Test
	public void cancelWinsWhenBothThresholdsAreCrossedTogether() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.CANCEL,
				gesture.move(X - CANCEL - 1f, Y - LOCK - 1f));
		assertEquals(State.CANCELLED, gesture.state());
	}

	@Test
	public void progressGrowsWithTheSlideAndStopsAtOne() {
		gesture.down(X, Y, 1_000L);

		gesture.move(X - CANCEL / 4f, Y - LOCK / 2f);

		assertEquals(0.25f, gesture.cancelProgress(), DELTA);
		assertEquals(0.5f, gesture.lockProgress(), DELTA);

		gesture.move(X - 3f * CANCEL, Y);

		assertEquals(1f, gesture.cancelProgress(), DELTA);
	}

	@Test
	public void aPointerCancelEventCancels() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.CANCEL, gesture.pointerCancel());
		assertEquals(State.IDLE, gesture.state());
		assertEquals(Action.NONE, gesture.up(5_000L));
	}

	@Test
	public void aPointerCancelAfterASlideCancelDoesNotCancelTwice() {
		gesture.down(X, Y, 1_000L);
		gesture.move(X - CANCEL, Y);

		assertEquals(Action.NONE, gesture.pointerCancel());
		assertEquals(State.IDLE, gesture.state());
	}

	@Test
	public void eventsWithoutAPressDoNothing() {
		assertEquals(Action.NONE, gesture.move(X - 5f * CANCEL, Y));
		assertEquals(Action.NONE, gesture.move(X, Y - 5f * LOCK));
		assertEquals(Action.NONE, gesture.up(5_000L));
		assertEquals(Action.NONE, gesture.pointerCancel());
		assertEquals(State.IDLE, gesture.state());
	}

	@Test
	public void aSecondPressWhileHoldingDoesNotStartAgain() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.NONE, gesture.down(X, Y, 1_200L));
		assertEquals(State.HOLDING, gesture.state());
		assertEquals(Action.SEND, gesture.up(1_600L));
	}

	@Test
	public void aNewPressAfterASlideCancelStartsAgainEvenWithoutARelease() {
		gesture.down(X, Y, 1_000L);
		gesture.move(X - CANCEL, Y);

		assertEquals(Action.START_HOLD, gesture.down(X, Y, 4_000L));
		assertEquals(State.HOLDING, gesture.state());
		assertEquals(0f, gesture.cancelProgress(), DELTA);
		assertEquals(Action.SEND, gesture.up(5_000L));
	}

	@Test
	public void theSlideIsMeasuredFromWhereTheFingerWentDown() {
		gesture.down(50f, 70f, 1_000L);

		assertEquals(Action.CANCEL, gesture.move(50f - CANCEL, 70f));
	}

	@Test
	public void accessibilityModeStartsLockedOnOneActivation() {
		gesture.setAccessibilityMode(true);

		assertTrue(gesture.isAccessibilityMode());
		assertEquals(Action.NONE, gesture.down(X, Y, 1_000L));
		assertEquals(State.IDLE, gesture.state());
		assertEquals(Action.START_LOCKED, gesture.activate());
		assertEquals(State.LOCKED, gesture.state());
		assertEquals(Action.NONE, gesture.up(1_050L));
		assertEquals(State.LOCKED, gesture.state());
	}

	@Test
	public void activationWithoutAccessibilityModeAlsoStartsLocked() {
		assertEquals(Action.START_LOCKED, gesture.activate());
		assertEquals(State.LOCKED, gesture.state());
	}

	@Test
	public void activationWhileHoldingDoesNothing() {
		gesture.down(X, Y, 1_000L);

		assertEquals(Action.NONE, gesture.activate());
		assertEquals(State.HOLDING, gesture.state());
	}

	@Test
	public void leavingAccessibilityModeBringsTheHoldBack() {
		gesture.setAccessibilityMode(true);
		gesture.down(X, Y, 1_000L);
		gesture.setAccessibilityMode(false);

		assertEquals(Action.START_HOLD, gesture.down(X, Y, 2_000L));
	}

	@Test
	public void aRecordingThatEndsWhileHeldLeavesNothingToSend() {
		gesture.down(X, Y, 1_000L);
		gesture.move(X - CANCEL / 2f, Y);

		gesture.recordingEnded();

		assertEquals(State.IDLE, gesture.state());
		assertEquals(0f, gesture.cancelProgress(), DELTA);
		assertEquals(Action.NONE, gesture.move(X - CANCEL, Y));
		assertEquals(Action.NONE, gesture.move(X, Y - LOCK));
		assertEquals(Action.NONE, gesture.up(9_000L));
		assertEquals(State.IDLE, gesture.state());
	}

	@Test
	public void aRecordingThatEndsAfterASlideCancelWaitsForTheRelease() {
		gesture.down(X, Y, 1_000L);
		gesture.move(X - CANCEL, Y);

		gesture.recordingEnded();

		assertEquals(State.CANCELLED, gesture.state());
		assertEquals(Action.NONE, gesture.up(2_000L));
		assertEquals(State.IDLE, gesture.state());
	}

	@Test
	public void aRefusedStartIsDroppedWithRecordingEnded() {
		gesture.down(X, Y, 1_000L);
		gesture.recordingEnded();

		assertEquals(Action.NONE, gesture.up(3_000L));

		gesture.activate();
		gesture.recordingEnded();

		assertEquals(State.IDLE, gesture.state());
	}
}
