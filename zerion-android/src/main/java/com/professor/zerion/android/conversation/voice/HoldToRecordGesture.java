package com.professor.zerion.android.conversation.voice;

public final class HoldToRecordGesture {

	public enum State {
		IDLE,
		HOLDING,
		LOCKED,
		CANCELLED
	}

	public enum Action {
		NONE,
		START_HOLD,
		START_LOCKED,
		LOCK,
		SEND,
		CANCEL,
		TOO_SHORT
	}

	public static final float CANCEL_DISTANCE_DP = 96f;
	public static final float LOCK_DISTANCE_DP = 72f;
	public static final long MIN_HOLD_MS = 500L;

	private final float cancelDistancePx;
	private final float lockDistancePx;
	private final long minHoldMs;

	private State state = State.IDLE;
	private boolean rightToLeft;
	private boolean accessibilityMode;
	private float downX;
	private float downY;
	private long downTimeMs;
	private float cancelProgress;
	private float lockProgress;

	public HoldToRecordGesture(float density) {
		this(CANCEL_DISTANCE_DP * density, LOCK_DISTANCE_DP * density,
				MIN_HOLD_MS);
	}

	public HoldToRecordGesture(float cancelDistancePx, float lockDistancePx,
			long minHoldMs) {
		if (!(cancelDistancePx > 0f) || !(lockDistancePx > 0f)
				|| minHoldMs < 0L) {
			throw new IllegalArgumentException();
		}
		this.cancelDistancePx = cancelDistancePx;
		this.lockDistancePx = lockDistancePx;
		this.minHoldMs = minHoldMs;
	}

	public State state() {
		return state;
	}

	public float cancelDistancePx() {
		return cancelDistancePx;
	}

	public float lockDistancePx() {
		return lockDistancePx;
	}

	public float cancelProgress() {
		return cancelProgress;
	}

	public float lockProgress() {
		return lockProgress;
	}

	public boolean isRightToLeft() {
		return rightToLeft;
	}

	public void setRightToLeft(boolean rightToLeft) {
		this.rightToLeft = rightToLeft;
	}

	public boolean isAccessibilityMode() {
		return accessibilityMode;
	}

	public void setAccessibilityMode(boolean accessibilityMode) {
		this.accessibilityMode = accessibilityMode;
	}

	public Action down(float x, float y, long timeMs) {
		if (accessibilityMode) return Action.NONE;
		if (state == State.HOLDING || state == State.LOCKED) {
			return Action.NONE;
		}
		state = State.HOLDING;
		downX = x;
		downY = y;
		downTimeMs = timeMs;
		cancelProgress = 0f;
		lockProgress = 0f;
		return Action.START_HOLD;
	}

	public Action move(float x, float y) {
		if (state != State.HOLDING) return Action.NONE;
		float towardStart = rightToLeft ? x - downX : downX - x;
		float up = downY - y;
		cancelProgress = fraction(towardStart, cancelDistancePx);
		lockProgress = fraction(up, lockDistancePx);
		if (towardStart >= cancelDistancePx) {
			state = State.CANCELLED;
			return Action.CANCEL;
		}
		if (up >= lockDistancePx) {
			state = State.LOCKED;
			return Action.LOCK;
		}
		return Action.NONE;
	}

	public Action up(long timeMs) {
		if (state == State.CANCELLED) {
			state = State.IDLE;
			return Action.NONE;
		}
		if (state != State.HOLDING) return Action.NONE;
		state = State.IDLE;
		cancelProgress = 0f;
		lockProgress = 0f;
		return timeMs - downTimeMs < minHoldMs
				? Action.TOO_SHORT : Action.SEND;
	}

	public Action pointerCancel() {
		if (state == State.CANCELLED) {
			state = State.IDLE;
			return Action.NONE;
		}
		if (state != State.HOLDING) return Action.NONE;
		state = State.IDLE;
		cancelProgress = 0f;
		lockProgress = 0f;
		return Action.CANCEL;
	}

	public Action activate() {
		if (state == State.HOLDING || state == State.LOCKED) {
			return Action.NONE;
		}
		state = State.LOCKED;
		cancelProgress = 0f;
		lockProgress = 0f;
		return Action.START_LOCKED;
	}

	public void recordingEnded() {
		if (state == State.HOLDING || state == State.LOCKED) {
			state = State.IDLE;
		}
		cancelProgress = 0f;
		lockProgress = 0f;
	}

	private static float fraction(float distance, float full) {
		if (distance <= 0f) return 0f;
		if (distance >= full) return 1f;
		return distance / full;
	}
}
