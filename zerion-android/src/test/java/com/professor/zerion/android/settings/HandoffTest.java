package com.professor.zerion.android.settings;

import org.junit.Test;

import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HandoffTest {

	@Test
	public void aTaskAStoppedPoolWouldDropIsReportedAsNotTaken() {
		ThreadPoolExecutor stopped = new ThreadPoolExecutor(0, 1, 1,
				TimeUnit.SECONDS, new SynchronousQueue<>(),
				new ThreadPoolExecutor.DiscardPolicy());
		stopped.shutdown();
		AtomicInteger runs = new AtomicInteger();
		assertFalse(Handoff.accepted(stopped, runs::incrementAndGet));
		assertEquals(0, runs.get());
	}

	@Test
	public void aTaskThatIsRefusedLoudlyIsReportedAsNotTaken() {
		AtomicInteger runs = new AtomicInteger();
		assertFalse(Handoff.accepted(task -> {
			throw new java.util.concurrent.RejectedExecutionException();
		}, runs::incrementAndGet));
		assertEquals(0, runs.get());
	}

	@Test
	public void aTaskThatIsTakenRuns() {
		AtomicInteger runs = new AtomicInteger();
		assertTrue(Handoff.accepted(Runnable::run, runs::incrementAndGet));
		assertEquals(1, runs.get());
	}
}
