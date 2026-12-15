package com.professor.zerion.android.settings;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ProgressBar;

import com.professor.zerion.android.util.Haptics;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class PanicHold {

	static final long HOLD_MS = 1500L;
	private static final long FRAME_MS = 16L;

	private final View button;
	private final ProgressBar ring;
	private final Runnable fire;
	private final Runnable hint;
	private final Runnable confirm;
	private final Runnable tick = this::tick;

	private boolean holding;
	private boolean fired;
	private long startedAt;

	PanicHold(View button, ProgressBar ring, Runnable fire, Runnable hint,
			Runnable confirm) {
		this.button = button;
		this.ring = ring;
		this.fire = fire;
		this.hint = hint;
		this.confirm = confirm;
		button.setOnTouchListener(this::onTouch);
		button.setOnClickListener(v -> confirm.run());
	}

	void describe(CharSequence label) {
		ViewCompat.replaceAccessibilityAction(button,
				AccessibilityActionCompat.ACTION_CLICK, label, (v, args) -> {
					confirm.run();
					return true;
				});
	}

	void reset() {
		cancel();
		fired = false;
	}

	private boolean onTouch(View v, MotionEvent event) {
		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN:
				start();
				return true;
			case MotionEvent.ACTION_MOVE:
				if (holding && !inside(v, event)) cancel();
				return true;
			case MotionEvent.ACTION_UP:
				if (holding) {
					cancel();
					hint.run();
				}
				return true;
			case MotionEvent.ACTION_CANCEL:
				cancel();
				return true;
			default:
				return true;
		}
	}

	private static boolean inside(View v, MotionEvent event) {
		float x = event.getX();
		float y = event.getY();
		return x >= 0 && y >= 0 && x <= v.getWidth() && y <= v.getHeight();
	}

	private void start() {
		if (fired) return;
		cancel();
		holding = true;
		startedAt = SystemClock.uptimeMillis();
		button.setPressed(true);
		if (button.getParent() != null) {
			button.getParent().requestDisallowInterceptTouchEvent(true);
		}
		button.postDelayed(tick, FRAME_MS);
	}

	private void tick() {
		if (!holding) return;
		long held = SystemClock.uptimeMillis() - startedAt;
		if (held >= HOLD_MS) {
			complete();
			return;
		}
		ring.setProgress((int) (ring.getMax() * held / HOLD_MS));
		button.postDelayed(tick, Math.min(FRAME_MS, HOLD_MS - held));
	}

	private void cancel() {
		holding = false;
		button.removeCallbacks(tick);
		button.setPressed(false);
		ring.setProgress(0);
	}

	private void complete() {
		if (!holding || fired) return;
		holding = false;
		fired = true;
		button.setPressed(false);
		ring.setProgress(ring.getMax());
		Haptics.confirm(button);
		fire.run();
	}
}
