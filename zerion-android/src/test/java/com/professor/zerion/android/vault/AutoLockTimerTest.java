package com.professor.zerion.android.vault;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AutoLockTimerTest {

	private static final long TIMEOUT = 1_000L;

	private final List<Runnable> tasks = new ArrayList<>();
	private final List<Long> delays = new ArrayList<>();
	private long now = 10_000L;
	private long lastActivity = 10_000L;
	private boolean unlocked = true;
	private int locks;

	private final AutoLockTimer timer = new AutoLockTimer(
			(task, delayMs) -> {
				tasks.add(task);
				delays.add(delayMs);
			},
			() -> now, () -> lastActivity, () -> unlocked,
			() -> {
				locks++;
				unlocked = false;
			}, TIMEOUT);

	private void fire() {
		tasks.remove(0).run();
	}

	@Test
	public void anUntouchedVaultLocksWhenTheTimeHasPassed() {
		timer.arm();
		assertEquals(1, tasks.size());
		assertEquals(TIMEOUT + 1, (long) delays.get(0));
		now += TIMEOUT + 1;
		fire();
		assertEquals(1, locks);
		assertTrue(tasks.isEmpty());
	}

	@Test
	public void useInTheMeantimeMovesTheLockTime() {
		timer.arm();
		now += TIMEOUT + 1;
		lastActivity = now - 400;
		fire();
		assertEquals(0, locks);
		assertEquals(1, tasks.size());
		assertEquals(601L, (long) delays.get(1));
		now += 601;
		fire();
		assertEquals(1, locks);
	}

	@Test
	public void armingTwiceKeepsOneTimer() {
		timer.arm();
		timer.arm();
		assertEquals(1, tasks.size());
	}

	@Test
	public void aVaultLockedByHandStopsTheTimer() {
		timer.arm();
		unlocked = false;
		now += TIMEOUT + 1;
		fire();
		assertEquals(0, locks);
		assertTrue(tasks.isEmpty());
	}

	@Test
	public void theTimerStartsAgainAfterTheNextUnlock() {
		timer.arm();
		unlocked = false;
		now += TIMEOUT + 1;
		fire();
		unlocked = true;
		lastActivity = now;
		timer.arm();
		assertEquals(1, tasks.size());
		now += TIMEOUT + 1;
		fire();
		assertEquals(1, locks);
		assertFalse(unlocked);
	}

	@Test
	public void theExactTimeoutIsNotYetDue() {
		timer.arm();
		now += TIMEOUT;
		fire();
		assertEquals(0, locks);
		assertEquals(1, tasks.size());
		assertEquals(1L, (long) delays.get(1));
	}
}
