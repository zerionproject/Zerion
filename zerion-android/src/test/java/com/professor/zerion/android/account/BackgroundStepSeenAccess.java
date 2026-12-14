package com.professor.zerion.android.account;

public final class BackgroundStepSeenAccess {

	private BackgroundStepSeenAccess() {
	}

	public static void mark() {
		BackgroundStepSeen.mark();
	}

	public static boolean take() {
		return BackgroundStepSeen.take();
	}

	public static void clear() {
		BackgroundStepSeen.take();
	}
}
