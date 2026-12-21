package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthTogetherTest {

	private static void pause(long ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
			throw new IllegalStateException("interrupted");
		}
	}

	@Test
	public void everyBranchRunsAndTheLastOneRunsOnTheCaller() {
		EthTogether.Runner runner = EthTogether.threads(4);
		List<String> names = Collections.synchronizedList(new ArrayList<>());
		String[] slots = new String[3];
		List<Runnable> tasks = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			int at = i;
			tasks.add(() -> {
				slots[at] = Thread.currentThread().getName();
				names.add(slots[at]);
			});
		}
		runner.run(tasks);
		assertEquals(3, names.size());
		assertEquals("EthRead", slots[0]);
		assertEquals("EthRead", slots[1]);
		assertEquals(Thread.currentThread().getName(), slots[2]);
		runner.run(Collections.emptyList());
	}

	@Test
	public void oneFailingBranchIsReportedAfterTheOthersHaveFinished() {
		EthTogether.Runner runner = EthTogether.threads(4);
		AtomicInteger finished = new AtomicInteger();
		IllegalStateException broken = new IllegalStateException("branch");
		Runnable slow = () -> {
			pause(200);
			finished.incrementAndGet();
		};
		try {
			runner.run(Arrays.asList(slow, () -> {
				throw broken;
			}, slow, finished::incrementAndGet));
			fail();
		} catch (IllegalStateException e) {
			assertSame(broken, e);
		}
		assertEquals(3, finished.get());

		finished.set(0);
		try {
			runner.run(Arrays.asList(slow, slow, () -> {
				throw broken;
			}));
			fail();
		} catch (IllegalStateException e) {
			assertSame(broken, e);
		}
		assertEquals(2, finished.get());
	}

	@Test
	public void anErrorInABranchReachesTheCallerAfterTheOthersHaveFinished() {
		EthTogether.Runner runner = EthTogether.threads(4);
		AtomicInteger finished = new AtomicInteger();
		Error broken = new Error("branch");
		Runnable slow = () -> {
			pause(200);
			finished.incrementAndGet();
		};
		Runnable breaks = () -> {
			throw broken;
		};
		try {
			runner.run(Arrays.asList(slow, breaks, slow,
					finished::incrementAndGet));
			fail();
		} catch (Error e) {
			assertSame(broken, e);
		}
		assertEquals(3, finished.get());

		finished.set(0);
		try {
			runner.run(Arrays.asList(slow, slow, breaks));
			fail();
		} catch (Error e) {
			assertSame(broken, e);
		}
		assertEquals(2, finished.get());
	}

	@Test
	public void whenEveryThreadIsBusyTheCallerDoesTheWorkItself()
			throws Exception {
		EthTogether.Runner runner = EthTogether.threads(2);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch held = new CountDownLatch(2);
		String[] ranOn = new String[4];
		boolean[] waited = {true, true};
		List<Runnable> tasks = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			int at = i;
			tasks.add(() -> {
				ranOn[at] = Thread.currentThread().getName();
				held.countDown();
				try {
					if (!release.await(30, TimeUnit.SECONDS)) waited[at] = false;
				} catch (InterruptedException e) {
					waited[at] = false;
				}
			});
		}
		tasks.add(() -> {
			try {
				if (!held.await(30, TimeUnit.SECONDS)) waited[0] = false;
			} catch (InterruptedException e) {
				waited[0] = false;
			}
			ranOn[2] = Thread.currentThread().getName();
			release.countDown();
		});
		tasks.add(() -> ranOn[3] = Thread.currentThread().getName());
		runner.run(tasks);
		String caller = Thread.currentThread().getName();
		assertNotEquals("EthRead", caller);
		assertEquals("EthRead", ranOn[0]);
		assertEquals("EthRead", ranOn[1]);
		assertEquals(caller, ranOn[2]);
		assertEquals(caller, ranOn[3]);
		assertTrue(waited[0]);
		assertTrue(waited[1]);
	}

	@Test
	public void anInterruptedCallerStillWaitsForEveryBranchAndStaysInterrupted() {
		EthTogether.Runner runner = EthTogether.threads(4);
		AtomicInteger finished = new AtomicInteger();
		Runnable slow = () -> {
			pause(300);
			finished.incrementAndGet();
		};
		Thread.currentThread().interrupt();
		try {
			runner.run(Arrays.asList(slow, slow, finished::incrementAndGet));
			assertEquals(3, finished.get());
			assertTrue(Thread.currentThread().isInterrupted());
		} finally {
			assertTrue(Thread.interrupted());
		}
		assertFalse(Thread.currentThread().isInterrupted());
	}
}
