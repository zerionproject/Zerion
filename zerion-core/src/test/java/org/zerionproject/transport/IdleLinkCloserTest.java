package org.zerionproject.transport;

import org.zerionproject.core.api.connection.InterruptibleConnection;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;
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

	private IdleLinkCloser closer(int mode) {
		LinkKeepingPolicy policy = new LinkKeepingPolicy(pending::contains);
		policy.clock = now::get;
		policy.jitter = () -> 0;
		policy.setFavourites(c -> favourites.contains(c.getInt()));
		policy.setBusy(() -> busy);
		policy.setMode(mode);
		IdleLinkCloser closer = new IdleLinkCloser(policy);
		closer.clock = now::get;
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
		closer.dialedLinkOpened(1, link);
		now.addAndGet(IDLE - 1);
		closer.sweep();
		assertEquals(0, link.closed);
		now.addAndGet(1);
		closer.sweep();
		assertEquals(1, link.closed);
		assertEquals(0, closer.openDialedLinks());
		closer.sweep();
		assertEquals("a link is closed once", 1, link.closed);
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
}
