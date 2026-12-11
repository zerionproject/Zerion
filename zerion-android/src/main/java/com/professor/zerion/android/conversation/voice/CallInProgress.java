package com.professor.zerion.android.conversation.voice;

import android.os.SystemClock;

public final class CallInProgress {

	private static volatile boolean active = false;
	private static volatile long endedAt = 0L;

	private CallInProgress() {
	}

	public static void set(boolean nowActive) {
		set(nowActive, SystemClock.elapsedRealtime());
	}

	static synchronized void set(boolean nowActive, long now) {
		if (active && !nowActive) endedAt = now;
		active = nowActive;
	}

	public static boolean isActive() {
		return active;
	}

	public static long endedAt() {
		return endedAt;
	}

	public static synchronized void forget() {
		active = false;
		endedAt = 0L;
	}
}
