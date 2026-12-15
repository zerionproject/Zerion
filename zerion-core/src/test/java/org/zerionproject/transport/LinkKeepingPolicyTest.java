package org.zerionproject.transport;

import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.NoSuchContactException;
import org.zerionproject.core.api.settings.Settings;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_EVERYONE;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_FAVOURITES;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_NO_ONE;
import static org.zerionproject.core.api.plugin.TorConstants.PREF_TOR_KEEP_LINKS;

public class LinkKeepingPolicyTest {

	private final Set<Integer> pending = new HashSet<>();
	private final Set<Integer> favourites = new HashSet<>();
	private final AtomicInteger checks = new AtomicInteger();
	private final AtomicLong now = new AtomicLong(1_000_000L);
	private volatile boolean failing = false;
	private volatile boolean removed = false;
	private volatile boolean busy = false;
	private volatile long jitter = 0;

	private LinkKeepingPolicy policy() {
		LinkKeepingPolicy p = new LinkKeepingPolicy(contactId -> {
			checks.incrementAndGet();
			if (removed) throw new NoSuchContactException();
			if (failing) throw new DbException();
			return pending.contains(contactId);
		});
		p.clock = now::get;
		p.jitter = () -> jitter;
		p.setFavourites(c -> favourites.contains(c.getInt()));
		p.setBusy(() -> busy);
		return p;
	}

	@Test
	public void everyoneIsTheDefaultAndKeepsEveryLinkWithoutAQuery() {
		LinkKeepingPolicy p = policy();
		assertEquals(KEEP_LINKS_EVERYONE, p.getMode());
		assertTrue(p.keepsEveryone());
		assertTrue(p.keeps(1));
		assertTrue(p.keeps(2));
		assertEquals(0, checks.get());
	}

	@Test
	public void aMissingOrUnknownSettingMeansEveryone() {
		assertEquals(KEEP_LINKS_EVERYONE,
				LinkKeepingPolicy.modeOf(new Settings()));
		Settings odd = new Settings();
		odd.putInt(PREF_TOR_KEEP_LINKS, 9);
		assertEquals(KEEP_LINKS_EVERYONE, LinkKeepingPolicy.modeOf(odd));
		Settings none = new Settings();
		none.putInt(PREF_TOR_KEEP_LINKS, KEEP_LINKS_NO_ONE);
		assertEquals(KEEP_LINKS_NO_ONE, LinkKeepingPolicy.modeOf(none));
	}

	@Test
	public void favouritesKeepOnlyFavouriteContacts() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_FAVOURITES);
		favourites.add(1);
		assertTrue(p.keeps(1));
		assertFalse(p.keeps(2));
	}

	@Test
	public void noOneKeepsNoLink() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		favourites.add(1);
		assertFalse(p.keeps(1));
		assertFalse(p.keeps(2));
	}

	@Test
	public void aContactWithSomethingToSendIsKept() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		pending.add(2);
		assertTrue(p.keeps(2));
		assertFalse(p.keeps(3));
	}

	@Test
	public void aNotedMessageIsKeptBeforeTheNextCheck() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		assertFalse(p.keeps(2));
		p.notePending(2);
		assertTrue(p.keeps(2));
	}

	@Test
	public void theCheckIsCachedAndRepeatedLater() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		pending.add(2);
		assertTrue(p.keeps(2));
		assertTrue(p.keeps(2));
		assertEquals(1, checks.get());
		pending.remove(2);
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_MS);
		assertFalse("once delivered the contact is no longer kept",
				p.keeps(2));
		assertEquals(2, checks.get());
	}

	@Test
	public void aFailedCheckKeepsTheLink() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		failing = true;
		assertTrue(p.keeps(4));
	}

	@Test
	public void withoutTheFavouritesListEveryoneCountsAsFavourite() {
		LinkKeepingPolicy p = policy();
		p.setFavourites(null);
		p.setMode(KEEP_LINKS_FAVOURITES);
		assertTrue(p.keeps(5));
	}

	@Test
	public void aFailingFavouritesListKeepsTheLink() {
		LinkKeepingPolicy p = policy();
		p.setFavourites(c -> {
			throw new IllegalStateException();
		});
		p.setMode(KEEP_LINKS_FAVOURITES);
		assertTrue(p.keeps(5));
	}

	@Test
	public void clearingForgetsNotedMessages() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		p.notePending(2);
		p.clear();
		assertFalse(p.keeps(2));
	}

	@Test
	public void rechecksAreSpreadSoTheyDoNotExpireTogether() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		pending.add(1);
		pending.add(2);
		jitter = 0;
		assertTrue(p.keeps(1));
		jitter = LinkKeepingPolicy.PENDING_RECHECK_JITTER_MS;
		assertTrue(p.keeps(2));
		pending.clear();
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_MS);
		assertFalse(p.keeps(1));
		assertTrue("the second entry has not expired yet", p.keeps(2));
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_JITTER_MS);
		assertFalse(p.keeps(2));
	}

	@Test
	public void theDefaultSpreadStaysWithinItsBound() {
		LinkKeepingPolicy p = new LinkKeepingPolicy(contactId -> false);
		for (int i = 0; i < 200; i++) {
			long j = p.jitter.getAsLong();
			assertTrue(j >= 0 && j <= LinkKeepingPolicy.PENDING_RECHECK_JITTER_MS);
		}
	}

	@Test
	public void aRemovedContactIsNotPendingAndNotRemembered() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		p.notePending(3);
		p.forget(3);
		removed = true;
		assertFalse(p.keeps(3));
		assertFalse(p.keeps(3));
		assertEquals("nothing is cached for a removed contact", 2,
				checks.get());
	}

	@Test
	public void aModeChangeIsReportedOnceWithItsTime() {
		LinkKeepingPolicy p = policy();
		assertFalse(p.setMode(KEEP_LINKS_EVERYONE));
		assertEquals(0, p.getModeChangedAt());
		now.addAndGet(5);
		assertTrue(p.setMode(KEEP_LINKS_NO_ONE));
		assertEquals(now.get(), p.getModeChangedAt());
		assertFalse(p.setMode(KEEP_LINKS_NO_ONE));
	}

	@Test
	public void everyoneNeverLetsALinkClose() {
		LinkKeepingPolicy p = policy();
		assertFalse(p.mayClose(1));
		assertEquals(0, checks.get());
	}

	@Test
	public void aLinkMayCloseOnlyWhenNothingIsPendingAndNoCallRuns() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_FAVOURITES);
		favourites.add(1);
		assertFalse("a favourite keeps its link", p.mayClose(1));
		assertTrue(p.mayClose(2));
		pending.add(2);
		assertFalse("something to send keeps the link", p.mayClose(2));
		pending.remove(2);
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_MS);
		assertTrue(p.mayClose(2));
		p.notePending(2);
		assertFalse("a noted message keeps the link", p.mayClose(2));
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_MS);
		busy = true;
		assertFalse("a call keeps the link", p.mayClose(2));
		busy = false;
		failing = true;
		assertFalse("a failed check keeps the link", p.mayClose(2));
	}

	@Test
	public void aFailingCallCheckKeepsTheLink() {
		LinkKeepingPolicy p = policy();
		p.setMode(KEEP_LINKS_NO_ONE);
		p.setBusy(() -> {
			throw new IllegalStateException();
		});
		assertTrue(p.isBusy());
		assertFalse(p.mayClose(1));
	}
}
