package com.professor.zerion.android.conversation.voice;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityManager;
import android.widget.TextView;
import android.widget.Toast;

import com.professor.zerion.R;
import com.professor.zerion.android.util.Haptics;
import com.professor.zerion.android.util.UiUtils;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Locale;

import androidx.annotation.Nullable;
import androidx.annotation.UiThread;

@UiThread
@NotNullByDefault
public final class HoldToRecordButton {

	public interface Recorder {
		boolean mayRecord();

		boolean startHeld();

		boolean startLocked();

		void lockHeld();

		void send();

		void cancel();
	}

	private final View mic;
	private final View inputBox;
	private final View strip;
	private final TextView timer;
	@Nullable
	private final VoiceWaveformView waveform;
	@Nullable
	private final View hints;
	@Nullable
	private final View slideHint;
	@Nullable
	private final TextView advice;
	private final Recorder recorder;
	private final HoldToRecordGesture gesture;
	@Nullable
	private final AccessibilityManager accessibility;
	private final AccessibilityManager.TouchExplorationStateChangeListener
			explorationListener = enabled -> refreshDescription();

	private int pointerId = MotionEvent.INVALID_POINTER_ID;
	private boolean ownsTouch;
	private boolean askedWhileHolding;
	private boolean adviceSet;
	@Nullable
	private ColorStateList holdingTint;
	@Nullable
	private Toast hintToast;

	public HoldToRecordButton(View mic, View inputBox, View strip,
			@Nullable View hints, Recorder recorder) {
		this.mic = mic;
		this.inputBox = inputBox;
		this.strip = strip;
		this.hints = hints;
		this.recorder = recorder;
		timer = strip.findViewById(R.id.voiceHoldTimer);
		waveform = strip.findViewById(R.id.voiceHoldWaveform);
		if (hints == null) {
			slideHint = null;
			advice = null;
		} else {
			slideHint = hints.findViewById(R.id.voiceHoldSlideHint);
			advice = hints.findViewById(R.id.voiceHoldAdvice);
		}
		Context context = mic.getContext();
		gesture = new HoldToRecordGesture(
				context.getResources().getDisplayMetrics().density);
		Object service = context.getSystemService(
				Context.ACCESSIBILITY_SERVICE);
		accessibility = service instanceof AccessibilityManager
				? (AccessibilityManager) service : null;
		mic.setOnTouchListener(this::onTouch);
		mic.setOnClickListener(v -> startLocked());
		mic.addOnAttachStateChangeListener(
				new View.OnAttachStateChangeListener() {
					@Override
					public void onViewAttachedToWindow(View v) {
						watchTouchExploration(true);
						refreshDescription();
					}

					@Override
					public void onViewDetachedFromWindow(View v) {
						watchTouchExploration(false);
					}
				});
		if (mic.isAttachedToWindow()) watchTouchExploration(true);
		refreshDescription();
		render();
	}

	public static String formatElapsed(long elapsedMs) {
		long total = Math.max(0L, elapsedMs) / 1000L;
		return String.format(Locale.US, "%d:%02d", total / 60L, total % 60L);
	}

	public HoldToRecordGesture.State state() {
		return gesture.state();
	}

	public void setAdvice(@Nullable CharSequence text) {
		adviceSet = text != null && text.length() > 0;
		if (advice != null) advice.setText(text);
		render();
	}

	public void showElapsed(long elapsedMs) {
		timer.setText(formatElapsed(elapsedMs));
		if (gesture.state() == HoldToRecordGesture.State.HOLDING
				&& !micUsable()) {
			ownsTouch = false;
			pointerId = MotionEvent.INVALID_POINTER_ID;
			apply(gesture.pointerCancel());
		}
	}

	public void showLevel(int level) {
		if (waveform == null
				|| gesture.state() != HoldToRecordGesture.State.HOLDING) {
			return;
		}
		waveform.addLevel(level);
	}

	public void onRecordingEnded() {
		gesture.recordingEnded();
		render();
	}

	public void onReleasedTooSoon() {
		Haptics.error(mic);
		showHoldHint();
	}

	public void startLocked() {
		refreshDescription();
		HoldToRecordGesture.State state = gesture.state();
		if (state == HoldToRecordGesture.State.HOLDING
				|| state == HoldToRecordGesture.State.LOCKED) {
			return;
		}
		if (!recorder.mayRecord()) {
			askedWhileHolding = false;
			return;
		}
		apply(gesture.activate());
	}

	public void onPermissionGranted() {
		if (askedWhileHolding) {
			askedWhileHolding = false;
			showHoldHint();
			return;
		}
		startLocked();
	}

	private boolean onTouch(View v, MotionEvent event) {
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_DOWN) {
			ownsTouch = false;
			pointerId = MotionEvent.INVALID_POINTER_ID;
			boolean exploring = touchExploration();
			gesture.setAccessibilityMode(exploring);
			refreshDescription();
			if (exploring) return false;
			ownsTouch = true;
			pointerId = event.getPointerId(0);
			HoldToRecordGesture.State state = gesture.state();
			if (state == HoldToRecordGesture.State.HOLDING
					|| state == HoldToRecordGesture.State.LOCKED) {
				return true;
			}
			if (!recorder.mayRecord()) {
				askedWhileHolding = true;
				return true;
			}
			askedWhileHolding = false;
			gesture.setRightToLeft(mic.getLayoutDirection()
					== View.LAYOUT_DIRECTION_RTL);
			ViewParent parent = mic.getParent();
			if (parent != null) {
				parent.requestDisallowInterceptTouchEvent(true);
			}
			apply(gesture.down(rawX(event, 0), rawY(event, 0),
					event.getEventTime()));
			return true;
		}
		if (!ownsTouch) return false;
		switch (action) {
			case MotionEvent.ACTION_MOVE: {
				int index = event.findPointerIndex(pointerId);
				if (index >= 0) {
					apply(gesture.move(rawX(event, index),
							rawY(event, index)));
					showSlide();
				}
				break;
			}
			case MotionEvent.ACTION_POINTER_UP:
				if (event.getPointerId(event.getActionIndex()) == pointerId) {
					pointerId = MotionEvent.INVALID_POINTER_ID;
					apply(gesture.up(event.getEventTime()));
				}
				break;
			case MotionEvent.ACTION_UP:
				ownsTouch = false;
				if (pointerId != MotionEvent.INVALID_POINTER_ID) {
					pointerId = MotionEvent.INVALID_POINTER_ID;
					apply(gesture.up(event.getEventTime()));
				}
				break;
			case MotionEvent.ACTION_CANCEL:
				ownsTouch = false;
				pointerId = MotionEvent.INVALID_POINTER_ID;
				apply(gesture.pointerCancel());
				break;
			default:
				break;
		}
		return true;
	}

	private void apply(HoldToRecordGesture.Action action) {
		switch (action) {
			case START_HOLD:
				timer.setText(formatElapsed(0L));
				if (waveform != null) waveform.reset();
				if (recorder.startHeld()) {
					Haptics.tap(mic);
				} else {
					gesture.recordingEnded();
				}
				break;
			case START_LOCKED:
				if (recorder.startLocked()) {
					Haptics.tap(mic);
				} else {
					gesture.recordingEnded();
				}
				break;
			case LOCK:
				recorder.lockHeld();
				Haptics.confirm(mic);
				break;
			case SEND:
				recorder.send();
				Haptics.confirm(mic);
				break;
			case CANCEL:
				recorder.cancel();
				Haptics.notify(mic);
				break;
			case TOO_SHORT:
				recorder.cancel();
				Haptics.error(mic);
				showHoldHint();
				break;
			default:
				return;
		}
		render();
	}

	private void render() {
		HoldToRecordGesture.State state = gesture.state();
		boolean holding = state == HoldToRecordGesture.State.HOLDING;
		boolean recording = holding
				|| state == HoldToRecordGesture.State.LOCKED;
		strip.setVisibility(holding ? View.VISIBLE : View.GONE);
		inputBox.setAlpha(holding ? 0f : 1f);
		mic.setPressed(holding);
		if (holding) {
			if (holdingTint == null) {
				holdingTint = ColorStateList.valueOf(
						UiUtils.resolveColorAttribute(mic.getContext(),
								R.attr.zerionColorDanger));
			}
			mic.setBackgroundTintList(holdingTint);
		} else {
			mic.setBackgroundTintList(null);
			resetSlide();
			if (waveform != null) waveform.reset();
		}
		if (hints == null) return;
		boolean showAdvice = recording && adviceSet;
		if (advice != null) {
			advice.setVisibility(showAdvice ? View.VISIBLE : View.GONE);
		}
		if (slideHint != null) {
			slideHint.setVisibility(holding ? View.VISIBLE : View.GONE);
		}
		hints.setVisibility(holding || showAdvice ? View.VISIBLE : View.GONE);
	}

	private void showSlide() {
		if (slideHint == null
				|| gesture.state() != HoldToRecordGesture.State.HOLDING) {
			return;
		}
		float progress = gesture.cancelProgress();
		float shift = progress * gesture.cancelDistancePx() / 2f;
		slideHint.setAlpha(1f - 0.7f * progress);
		slideHint.setTranslationX(gesture.isRightToLeft() ? shift : -shift);
	}

	private void resetSlide() {
		if (slideHint == null) return;
		slideHint.setAlpha(1f);
		slideHint.setTranslationX(0f);
	}

	private void showHoldHint() {
		if (hintToast != null) hintToast.cancel();
		hintToast = Toast.makeText(mic.getContext(), R.string.hold_to_record,
				Toast.LENGTH_SHORT);
		hintToast.show();
	}

	private boolean micUsable() {
		return mic.isEnabled() && mic.getVisibility() == View.VISIBLE;
	}

	private boolean touchExploration() {
		return accessibility != null
				&& accessibility.isTouchExplorationEnabled();
	}

	private void watchTouchExploration(boolean watch) {
		if (accessibility == null) return;
		if (watch) {
			accessibility.addTouchExplorationStateChangeListener(
					explorationListener);
		} else {
			accessibility.removeTouchExplorationStateChangeListener(
					explorationListener);
		}
	}

	private void refreshDescription() {
		mic.setContentDescription(mic.getContext().getString(
				touchExploration()
						? R.string.voice_record_start_description
						: R.string.record_voice_message));
	}

	private static float rawX(MotionEvent event, int index) {
		return event.getX(index) + event.getRawX() - event.getX();
	}

	private static float rawY(MotionEvent event, int index) {
		return event.getY(index) + event.getRawY() - event.getY();
	}
}
