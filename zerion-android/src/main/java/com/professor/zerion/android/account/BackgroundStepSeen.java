package com.professor.zerion.android.account;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.concurrent.atomic.AtomicBoolean;

@NotNullByDefault
public final class BackgroundStepSeen {

	private static final AtomicBoolean SEEN = new AtomicBoolean(false);

	private BackgroundStepSeen() {
	}

	static void mark() {
		SEEN.set(true);
	}

	public static boolean take() {
		return SEEN.getAndSet(false);
	}
}
