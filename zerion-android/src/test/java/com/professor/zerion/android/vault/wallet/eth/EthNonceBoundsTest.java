package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthNonceBoundsTest {

	private static BigInteger n(long v) {
		return BigInteger.valueOf(v);
	}

	private static EthChainSource.Nonces reading(long pendingHigh,
			long pendingLow, long minedLow, long minedHigh) {
		return new EthChainSource.Nonces(n(pendingHigh), n(pendingLow),
				n(minedLow), n(minedHigh));
	}

	private static EthWallet.SendResult send(EthFixture f, EthSendPlan plan)
			throws EthWalletException {
		return f.wallet.send(f.gate, f.gate.authorize(plan, null), plan);
	}

	private static EthFixture withASendAboveAGap() throws Exception {
		EthFixture f = new EthFixture();
		f.source.nonces = reading(2, 2, 0, 0);
		EthSendPlan plan = f.prepareEth();
		assertEquals(n(2), plan.firstNonce());
		assertEquals(EthJournal.State.SENT, send(f, plan).states.get(0));
		return f;
	}

	@Test
	public void oneSourceAloneCannotRaiseTheNextNonce() throws Exception {
		EthFixture f = new EthFixture();
		f.source.nonces = reading(7, 5, 5, 5);
		EthSendPlan plan = f.prepareEth();
		assertEquals(n(5), plan.firstNonce());
		assertFalse(plan.warnings().contains(
				EthSendPlan.Warning.GOES_BEFORE_EARLIER));
		assertFalse(plan.warnings().contains(
				EthSendPlan.Warning.PREVIOUS_PENDING));
	}

	@Test
	public void theLowerOfTwoPendingReadingsIsUsed() throws Exception {
		EthFixture f = new EthFixture();
		f.source.nonces = reading(7, 6, 5, 5);
		assertEquals(n(6), f.prepareEth().firstNonce());
	}

	@Test
	public void theNextNonceIsNeverBelowTheMinedCountBothAgreeOn()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.nonces = reading(5, 3, 5, 6);
		assertEquals(n(5), f.prepareEth().firstNonce());
	}

	@Test
	public void theNetworkReadingCarriesTheLowerPendingCount() {
		EthNonce.Reading r = new EthNonce.Reading(
				java.util.Arrays.asList(n(6), n(4)),
				java.util.Arrays.asList(n(4), n(4)));
		assertEquals(n(6), r.highestPending());
		assertEquals(n(4), r.lowestPending());
		assertTrue("the hostile reading still counts as plausible",
				EthNonce.plausible(r, 0));
		try {
			new EthChainSource.Nonces(n(4), n(6), n(4), n(4));
			fail("the lower reading cannot be above the higher one");
		} catch (IllegalArgumentException expected) {
			assertNotNull(expected);
		}
	}

	@Test
	public void withAnOwnWaitingSendTheExistingRuleStays() throws Exception {
		EthFixture f = new EthFixture();
		f.source.nonces = reading(0, 0, 0, 0);
		assertEquals(EthJournal.State.SENT,
				send(f, f.prepareEth()).states.get(0));
		f.source.nonces = reading(3, 1, 0, 0);
		EthSendPlan plan = f.prepareEth();
		assertEquals(n(3), plan.firstNonce());
		assertTrue(plan.warnings().contains(
				EthSendPlan.Warning.PREVIOUS_PENDING));
		f.source.nonces = reading(1, 1, 0, 0);
		assertEquals(n(1), f.prepareEth().firstNonce());
	}

	@Test
	public void aSendAboveAGapOpensTheGapForTheNextSend() throws Exception {
		EthFixture f = withASendAboveAGap();
		assertEquals(n(3), f.journal().localFloor());
		f.source.nonces = reading(0, 0, 0, 0);
		EthSendPlan first = f.prepareEth();
		assertEquals(n(0), first.firstNonce());
		assertTrue(first.warnings().contains(
				EthSendPlan.Warning.GOES_BEFORE_EARLIER));
		assertFalse(first.warnings().contains(
				EthSendPlan.Warning.PREVIOUS_PENDING));
		assertEquals(EthJournal.State.SENT, send(f, first).states.get(0));

		EthSendPlan second = f.prepareEth();
		assertEquals("a nonce that carries a sent record is not used again",
				n(1), second.firstNonce());
		assertTrue(second.warnings().contains(
				EthSendPlan.Warning.GOES_BEFORE_EARLIER));
		assertEquals(EthJournal.State.SENT, send(f, second).states.get(0));

		EthSendPlan third = f.prepareEth();
		assertEquals(n(3), third.firstNonce());
		assertFalse(third.warnings().contains(
				EthSendPlan.Warning.GOES_BEFORE_EARLIER));
		assertTrue(third.warnings().contains(
				EthSendPlan.Warning.PREVIOUS_PENDING));
		assertEquals(3, f.source.broadcasts.size());
	}

	@Test
	public void theNonceOfTheWaitingSendItselfIsNeverGivenOut()
			throws Exception {
		EthFixture f = withASendAboveAGap();
		f.source.nonces = reading(2, 2, 0, 0);
		assertEquals(n(3), f.prepareEth().firstNonce());
		f.source.nonces = reading(2, 2, 2, 2);
		assertEquals(n(3), f.prepareEth().firstNonce());
		assertNull(f.journal().openGap(n(2), n(0)));
		assertNull(f.journal().openGap(n(3), n(0)));
	}

	@Test
	public void oneSourceAloneCannotOpenAGap() throws Exception {
		EthFixture f = withASendAboveAGap();
		f.source.nonces = reading(2, 0, 0, 2);
		EthSendPlan plan = f.prepareEth();
		assertEquals(n(3), plan.firstNonce());
		assertFalse(plan.warnings().contains(
				EthSendPlan.Warning.GOES_BEFORE_EARLIER));
		f.source.nonces = reading(3, 0, 0, 3);
		assertEquals(n(3), f.prepareEth().firstNonce());
	}

	@Test
	public void aGapNonceThatWasNotSentCanBeUsedAgain() throws Exception {
		EthFixture f = withASendAboveAGap();
		f.source.nonces = reading(0, 0, 0, 0);
		f.source.outcome = EthChainSource.Broadcast.Outcome.NOT_SENT;
		EthSendPlan refused = f.prepareEth();
		assertEquals(EthJournal.State.NOT_SENT,
				send(f, refused).states.get(0));
		f.source.outcome = EthChainSource.Broadcast.Outcome.ACCEPTED;
		EthSendPlan again = f.prepareEth();
		assertEquals(n(0), again.firstNonce());
		assertEquals(EthJournal.State.SENT, send(f, again).states.get(0));
	}

	@Test
	public void twoReviewsOfTheSameGapPayOnlyOnce() throws Exception {
		EthFixture f = withASendAboveAGap();
		f.source.nonces = reading(0, 0, 0, 0);
		EthSendPlan first = f.prepareEth();
		EthSendPlan second = f.prepareEth();
		assertEquals(first.firstNonce(), second.firstNonce());
		EthSendGate.Authorization held = f.gate.authorize(first, null);
		assertEquals(EthJournal.State.SENT, send(f, second).states.get(0));
		int sent = f.source.broadcasts.size();
		try {
			f.wallet.send(f.gate, held, first);
			fail("the gap nonce now carries a sent record");
		} catch (EthWalletException e) {
			assertNotNull(e.reason());
		}
		assertEquals(sent, f.source.broadcasts.size());
	}

	@Test
	public void aGapPlanIsRefusedOnceNothingWaitsAboveIt() throws Exception {
		EthFixture f = withASendAboveAGap();
		f.source.nonces = reading(0, 0, 0, 0);
		EthSendPlan plan = f.prepareEth();
		assertTrue(f.journal().waitsAbove(plan.firstNonce()));
		EthJournal.Record waiting = f.journal().records().get(0);
		f.journals.writeDurably(f.walletId, EthJournal.empty().put(
				waiting.dropped(n(1), f.wall.get())));
		assertFalse(f.journal().waitsAbove(plan.firstNonce()));
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		int sent = f.source.broadcasts.size();
		try {
			f.wallet.send(f.gate, auth, plan);
			fail("nothing waits above the gap any more");
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.REVIEW_AGAIN, e.reason());
		}
		assertEquals(sent, f.source.broadcasts.size());
	}

	@Test
	public void theJournalFindsTheLowestFreeNonceBelowAWaitingSend()
			throws Exception {
		EthFixture f = withASendAboveAGap();
		EthJournal j = f.journal();
		assertTrue(j.holds(n(2)));
		assertFalse(j.holds(n(0)));
		assertEquals(n(0), j.openGap(n(0), n(0)));
		assertEquals(n(1), j.openGap(n(1), n(1)));
		assertEquals(n(1), j.openGap(n(1), n(0)));
		assertNull("one source says the send before it is mined",
				j.openGap(n(0), n(2)));
		assertNull(j.openGap(n(0), n(5)));
		assertNull(EthJournal.empty().openGap(n(0), n(0)));
	}
}
