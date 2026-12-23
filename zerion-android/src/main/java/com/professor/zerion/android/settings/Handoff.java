package com.professor.zerion.android.settings;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

@NotNullByDefault
final class Handoff {

	private Handoff() {
	}

	static boolean accepted(Executor executor, Runnable task) {
		if (executor instanceof ExecutorService
				&& ((ExecutorService) executor).isShutdown()) {
			return false;
		}
		try {
			executor.execute(task);
			return true;
		} catch (RuntimeException rejected) {
			return false;
		}
	}
}
