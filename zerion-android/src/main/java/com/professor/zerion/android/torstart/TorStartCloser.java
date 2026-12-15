package com.professor.zerion.android.torstart;

import android.os.Handler;
import android.os.Looper;

import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.UiThread;

@UiThread
@NotNullByDefault
final class TorStartCloser {

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable close;
	private boolean pending = false;

	TorStartCloser(Runnable onClose) {
		close = () -> {
			pending = false;
			onClose.run();
		};
	}

	void update(boolean closesBySelf) {
		if (closesBySelf) {
			if (pending) return;
			pending = true;
			handler.postDelayed(close, TorStartRules.AUTO_CLOSE_MS);
		} else {
			cancel();
		}
	}

	void cancel() {
		pending = false;
		handler.removeCallbacks(close);
	}

	boolean isPending() {
		return pending;
	}
}
