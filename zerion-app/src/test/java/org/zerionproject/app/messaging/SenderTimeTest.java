package org.zerionproject.app.messaging;

import org.junit.Test;
import org.zerionproject.app.api.grouptr.GroupTrPost;
import org.zerionproject.app.api.messaging.SenderTime;
import org.zerionproject.core.test.BrambleTestCase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.app.api.messaging.SenderTime.MAX_AHEAD_MS;
import static org.zerionproject.core.test.TestUtils.getRandomBytes;

public class SenderTimeTest extends BrambleTestCase {

	private static final long ARRIVAL = 1_700_000_000_000L;
	private static final long DAY = 24 * 60 * 60 * 1000L;

	@Test
	public void aTimeAheadOfArrivalIsShownAtArrivalPlusTheMargin() {
		assertEquals(ARRIVAL + MAX_AHEAD_MS,
				SenderTime.shown(ARRIVAL + DAY, ARRIVAL));
		assertTrue(SenderTime.isAhead(ARRIVAL + DAY, ARRIVAL));
	}

	@Test
	public void aTimeWithinTheMarginOrEarlierIsKept() {
		assertEquals(ARRIVAL + MAX_AHEAD_MS,
				SenderTime.shown(ARRIVAL + MAX_AHEAD_MS, ARRIVAL));
		assertEquals(ARRIVAL - 3 * DAY,
				SenderTime.shown(ARRIVAL - 3 * DAY, ARRIVAL));
		assertFalse(SenderTime.isAhead(ARRIVAL + MAX_AHEAD_MS, ARRIVAL));
		assertFalse(SenderTime.isAhead(ARRIVAL - DAY, ARRIVAL));
	}

	@Test
	public void anUnknownArrivalKeepsTheSenderTime() {
		assertEquals(ARRIVAL + DAY, SenderTime.shown(ARRIVAL + DAY, 0L));
		assertFalse(SenderTime.isAhead(ARRIVAL + DAY, 0L));
	}

	@Test
	public void theMarginDoesNotOverflow() {
		assertEquals(Long.MAX_VALUE, SenderTime.latestShown(Long.MAX_VALUE));
		assertEquals(Long.MAX_VALUE - 1,
				SenderTime.shown(Long.MAX_VALUE - 1, Long.MAX_VALUE - 2));
	}

	@Test
	public void aGroupPostDatedAheadIsShownAtArrival() {
		GroupTrPost ahead = new GroupTrPost(getRandomBytes(32),
				getRandomBytes(32), "a", new byte[1], ARRIVAL + DAY, 1L,
				false, 0L, ARRIVAL);
		assertEquals(ARRIVAL + DAY, ahead.getTimestamp());
		assertEquals(ARRIVAL + MAX_AHEAD_MS, ahead.getShownTime());
		assertEquals(Long.MAX_VALUE, ahead.getExpiryTime());
	}

	@Test
	public void ownAndOrdinaryGroupPostsKeepTheirTime() {
		GroupTrPost own = new GroupTrPost(getRandomBytes(32),
				getRandomBytes(32), "a", new byte[1], ARRIVAL + DAY, 1L,
				true, 0L, ARRIVAL);
		assertEquals(ARRIVAL + DAY, own.getShownTime());
		GroupTrPost past = new GroupTrPost(getRandomBytes(32),
				getRandomBytes(32), "a", new byte[1], ARRIVAL - DAY, 1L,
				false, 60_000L, ARRIVAL);
		assertEquals(ARRIVAL - DAY, past.getShownTime());
		assertEquals(ARRIVAL + 60_000L, past.getExpiryTime());
	}
}
