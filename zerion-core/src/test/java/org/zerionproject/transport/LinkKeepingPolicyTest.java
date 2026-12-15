package org.zerionproject.transport;

import org.zerionproject.core.api.db.DbException;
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

	private LinkKeepingPolicy policy() {
		LinkKeepingPolicy p = new LinkKeepingPolicy(contactId -> {
			checks.incrementAndGet();
			if (failing) throw new DbException();
			return pending.contains(contactId);
		});
		p.clock = now::get;
		p.setFavourites(c -> favourites.contains(c.getInt()));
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
}
