package com.professor.zerion.android.vault;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

final class AutoLockTimer {

	interface Scheduler {
		void schedule(Runnable task, long delayMs);
	}

	private final Scheduler scheduler;
	private final LongSupplier clock;
	private final LongSupplier lastActivity;
	private final BooleanSupplier unlocked;
	private final Runnable lock;
	private final long timeoutMs;
	private boolean armed;

	AutoLockTimer(Scheduler scheduler, LongSupplier clock,
			LongSupplier lastActivity, BooleanSupplier unlocked,
			Runnable lock, long timeoutMs) {
		this.scheduler = scheduler;
		this.clock = clock;
		this.lastActivity = lastActivity;
		this.unlocked = unlocked;
		this.lock = lock;
		this.timeoutMs = timeoutMs;
	}

	void arm() {
		synchronized (this) {
			if (armed) return;
			armed = true;
		}
		scheduler.schedule(this::tick, timeoutMs + 1);
	}

	private void tick() {
		long left;
		synchronized (this) {
			armed = false;
			if (!unlocked.getAsBoolean()) return;
			left = timeoutMs - (clock.getAsLong() - lastActivity.getAsLong());
			if (left >= 0) armed = true;
		}
		if (left < 0) {
			lock.run();
		} else {
			scheduler.schedule(this::tick, left + 1);
		}
	}
}
