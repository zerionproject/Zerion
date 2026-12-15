package org.zerionproject.transport;

import org.zerionproject.core.api.connection.InterruptibleConnection;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_EVERYONE;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_FAVOURITES;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_NO_ONE;

public class IdleLinkCloserTest {

	private static final long IDLE = IdleLinkCloser.IDLE_CLOSE_MS;

	private final Set<Integer> pending = new HashSet<>();
	private final Set<Integer> favourites = new HashSet<>();
	private final AtomicLong now = new AtomicLong(5_000_000L);
	private volatile boolean busy = false;

	private static final class FakeLink implements InterruptibleConnection {
		int closed = 0;

		@Override
		public void interruptOutgoingSession() {
		}

		@Override
		public void forceClose() {
			closed++;
		}
	}

	private LinkKeepingPolicy policy;
	private final AtomicInteger idleChecks = new AtomicInteger();
	private volatile boolean flipToEveryone = false;

	private IdleLinkCloser closer(int mode) {
		policy = new LinkKeepingPolicy(pending::contains);
		LinkKeepingPolicy policy = this.policy;
		policy.clock = now::get;
		policy.jitter = () -> 0;
		policy.setFavourites(c -> favourites.contains(c.getInt()));
		policy.setBusy(() -> busy);
		policy.setMode(mode);
		IdleLinkCloser closer = new IdleLinkCloser(policy);
		closer.clock = () -> {
			if (flipToEveryone && idleChecks.incrementAndGet() == 2) {
				policy.setMode(KEEP_LINKS_EVERYONE);
			}
			return now.get();
		};
		return closer;
	}

	@Test
	public void everyoneNeverClosesALink() {
		IdleLinkCloser closer = closer(KEEP_LINKS_EVERYONE);
		FakeLink link = new FakeLink();
		closer.dialedLinkOpened(1, link);
		now.addAndGet(IDLE * 20);
		closer.sweep();
		assertEquals(0, link.closed);
		assertEquals(1, closer.openDialedLinks());
	}

	@Test
	public void aDialedLinkWithNothingToSendClosesAfterTheIdleTime() {
		IdleLinkCloser closer = closer(KEEP_LINKS_NO_ONE);
		FakeLink link = new FakeLink();
		IdleLinkCloser.Link opened = closer.dialedLinkOpened(1, link);
		now.addAndGet(IDLE - 1);
		closer.sweep();
		assertEquals(0, link.closed);
		now.addAndGet(1);
		closer.sweep();
		assertEquals(1, link.closed);
		closer.sweep();
		assertEquals("a link is closed once", 1, link.closed);
		closer.dialedLinkClosed(opened);
		assertEquals(0, closer.openDialedLinks());
		assertTrue(closer.closedIdleRecently(1));
		now.addAndGet(IdleLinkCloser.CLOSED_MEMORY_MS);
		assertFalse(closer.closedIdleRecently(1));
	}

	@Test
	public void aLinkIsNeverClosedWhileSomethingIsPending() {
		IdleLinkCloser closer = closer(KEEP_LINKS_NO_ONE);
		FakeLink link = new FakeLink();
		closer.dialedLinkOpened(1, link);
		pending.add(1);
		now.addAndGet(IDLE * 10);
		closer.sweep();
		assertEquals(0, link.closed);
		pending.remove(1);
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_MS);
		closer.sweep();
		assertEquals(1, link.closed);
	}

	@Test
	public void aLinkIsNeverClosedDuringACall() {
		IdleLinkCloser closer = closer(KEEP_LINKS_NO_ONE);
		FakeLink link = new FakeLink();
		closer.dialedLinkOpened(1, link);
		busy = true;
		now.addAndGet(IDLE * 10);
		closer.sweep();
		assertEquals(0, link.closed);
		busy = false;
		closer.sweep();
		assertEquals(1, link.closed);
	}

	@Test
	public void dataOnTheLinkRestartsTheIdleTime() {
		IdleLinkCloser closer = closer(KEEP_LINKS_NO_ONE);
		FakeLink link = new FakeLink();
		closer.dialedLinkOpened(1, link);
		now.addAndGet(IDLE - 10);
		closer.dataMoved(1);
		now.addAndGet(IDLE - 10);
		closer.sweep();
		assertEquals("a transfer keeps the link", 0, link.closed);
		closer.dataMoved(2);
		now.addAndGet(10);
		closer.sweep();
		assertEquals(1, link.closed);
	}

	@Test
	public void aFavouriteLinkStaysOpen() {
		favourites.add(1);
		IdleLinkCloser closer = closer(KEEP_LINKS_FAVOURITES);
		FakeLink kept = new FakeLink();
		FakeLink other = new FakeLink();
		closer.dialedLinkOpened(1, kept);
		closer.dialedLinkOpened(2, other);
		now.addAndGet(IDLE);
		closer.sweep();
		assertEquals(0, kept.closed);
		assertEquals(1, other.closed);
	}

	@Test
	public void aModeChangeClosesDialedLinksAfterTheIdleTime() {
		IdleLinkCloser closer = closer(KEEP_LINKS_EVERYONE);
		FakeLink link = new FakeLink();
		closer.dialedLinkOpened(1, link);
		now.addAndGet(IDLE * 5);
		closer.getPolicy().setMode(KEEP_LINKS_NO_ONE);
		closer.sweep();
		assertEquals("the idle time starts at the change", 0, link.closed);
		now.addAndGet(IDLE);
		closer.sweep();
		assertEquals(1, link.closed);
	}

	@Test
	public void aClosedLinkIsForgotten() {
		IdleLinkCloser closer = closer(KEEP_LINKS_NO_ONE);
		FakeLink link = new FakeLink();
		IdleLinkCloser.Link opened = closer.dialedLinkOpened(1, link);
		closer.dialedLinkClosed(opened);
		now.addAndGet(IDLE);
		closer.sweep();
		assertEquals(0, link.closed);
		assertEquals(0, closer.openDialedLinks());
		assertFalse(closer.getPolicy().keepsEveryone());
		assertTrue(closer.getPolicy().mayClose(1));
	}

	@Test
	public void aNewLinkKeepsItsDataWhenAnOlderLinkCloses() {
		IdleLinkCloser closer = closer(KEEP_LINKS_NO_ONE);
		FakeLink older = new FakeLink();
		FakeLink newer = new FakeLink();
		IdleLinkCloser.Link a = closer.dialedLinkOpened(1, older);
		IdleLinkCloser.Link b = closer.dialedLinkOpened(1, newer);
		closer.dialedLinkClosed(a);
		for (int i = 0; i < 5; i++) {
			now.addAndGet(IDLE - 1);
			closer.dataMoved(1);
			closer.sweep();
		}
		assertEquals("data on the newer link keeps it open", 0, newer.closed);
		now.addAndGet(IDLE);
		closer.sweep();
		assertEquals(1, newer.closed);
		closer.dialedLinkClosed(b);
		assertEquals(0, closer.openDialedLinks());
	}

	@Test
	public void openingAndClosingFromManyThreadsLosesNoLink()
			throws Exception {
		IdleLinkCloser closer = closer(KEEP_LINKS_NO_ONE);
		FakeLink kept = new FakeLink();
		closer.dialedLinkOpened(1, kept);
		List<Thread> threads = new ArrayList<>();
		for (int t = 0; t < 4; t++) {
			Thread thread = new Thread(() -> {
				for (int i = 0; i < 2_000; i++) {
					IdleLinkCloser.Link l =
							closer.dialedLinkOpened(1, new FakeLink());
					closer.dataMoved(1);
					closer.dialedLinkClosed(l);
				}
			});
			threads.add(thread);
			thread.start();
		}
		for (Thread thread : threads) thread.join();
		assertEquals(1, closer.openDialedLinks());
		now.addAndGet(IDLE - 1);
		closer.dataMoved(1);
		now.addAndGet(IDLE - 1);
		closer.sweep();
		assertEquals(0, kept.closed);
	}

	@Test
	public void aSwitchToEveryoneJustBeforeTheCloseKeepsTheLink() {
		IdleLinkCloser closer = closer(KEEP_LINKS_NO_ONE);
		FakeLink link = new FakeLink();
		closer.dialedLinkOpened(1, link);
		now.addAndGet(IDLE);
		flipToEveryone = true;
		closer.sweep();
		assertTrue(policy.keepsEveryone());
		assertEquals("nothing closes once Everyone is set", 0, link.closed);
	}

	@Test
	public void theCloseRunsOnlyUnderTheModeItWasCheckedFor()
			throws Exception {
		closer(KEEP_LINKS_NO_ONE);
		int[] ran = new int[1];
		assertFalse(policy.whileModeIs(KEEP_LINKS_EVERYONE, () -> ran[0]++));
		assertTrue(policy.whileModeIs(KEEP_LINKS_NO_ONE, () -> ran[0]++));
		assertEquals(1, ran[0]);
		policy.setMode(KEEP_LINKS_EVERYONE);
		assertFalse(policy.whileModeIs(KEEP_LINKS_NO_ONE, () -> ran[0]++));
		assertEquals(1, ran[0]);
		policy.setMode(KEEP_LINKS_NO_ONE);
		Thread[] changer = new Thread[1];
		boolean[] changedInside = new boolean[1];
		policy.whileModeIs(KEEP_LINKS_NO_ONE, () -> {
			changer[0] = new Thread(() -> policy.setMode(KEEP_LINKS_EVERYONE));
			changer[0].start();
			try {
				changer[0].join(300);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			changedInside[0] = policy.keepsEveryone();
		});
		changer[0].join();
		assertFalse("the mode cannot change while a close runs",
				changedInside[0]);
		assertTrue(policy.keepsEveryone());
	}
}
