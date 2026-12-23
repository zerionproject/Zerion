package com.professor.zerion.android.settings;

import android.os.Looper;

import static org.robolectric.Shadows.shadowOf;

public final class PromptWait {

	public interface Condition {
		boolean holds();
	}

	private static final long TIMEOUT_MS = 10_000;

	private PromptWait() {
	}

	public static void settle() {
		long end = System.currentTimeMillis() + TIMEOUT_MS;
		while (true) {
			shadowOf(Looper.getMainLooper()).idle();
			if (!AccountPasswordGate.waiting()) break;
			if (System.currentTimeMillis() >= end) break;
			pause();
		}
		shadowOf(Looper.getMainLooper()).idle();
	}

	public static boolean until(Condition condition) {
		long end = System.currentTimeMillis() + TIMEOUT_MS;
		while (true) {
			shadowOf(Looper.getMainLooper()).idle();
			if (condition.holds()) return true;
			if (System.currentTimeMillis() >= end) return false;
			pause();
		}
	}

	private static void pause() {
		try {
			Thread.sleep(2);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
