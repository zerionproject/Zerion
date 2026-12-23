package com.professor.zerion.android.vault.wallet.xmr;

import org.junit.Test;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class XmrNodeOrderTest {

	private static final String OWN =
			"zerionownnodezerionownnodezerionownnodezerionownnodezeri.onion:18089";

	private static final class Fixed extends Random {

		private final int value;
		private int bound = -1;

		Fixed(int value) {
			this.value = value;
		}

		@Override
		public int nextInt(int limit) {
			bound = limit;
			return value;
		}
	}

	@Test
	public void theFirstBuiltInNodeIsDrawnAmongAllOfThem() {
		Fixed random = new Fixed(2);
		assertEquals(2, XmrNodeSelector.firstVetted(random, 4));
		assertEquals(4, random.bound);
	}

	@Test
	public void everyBuiltInNodeCanComeFirst() {
		int count = XmrNodeSelector.VETTED_DEFAULT.size();
		Set<Integer> seen = new HashSet<>();
		SecureRandom random = new SecureRandom();
		for (int i = 0; i < 400; i++) {
			seen.add(XmrNodeSelector.firstVetted(random, count));
		}
		assertEquals(count, seen.size());
	}

	@Test
	public void theOrderStartsAtTheDrawnNodeAndKeepsEveryNodeOnce() {
		int count = XmrNodeSelector.VETTED_DEFAULT.size();
		for (int first = 0; first < count; first++) {
			List<XmrNode> order = XmrNodeSelector.vettedFrom(first);
			assertEquals(count, order.size());
			for (int i = 0; i < count; i++) {
				assertSame(XmrNodeSelector.VETTED_DEFAULT.get(
						(first + i) % count), order.get(i));
			}
		}
	}

	@Test
	public void failoverUsesTheOrderOfThisRun() {
		List<XmrNode> wanted = XmrNodeSelector.vettedOrder();
		List<XmrNode> order = XmrNodeSelector.failoverOrder(null,
				new ArrayList<>(), true, null);
		assertEquals(wanted.size(), order.size());
		for (int i = 0; i < wanted.size(); i++) {
			assertSame(wanted.get(i), order.get(i));
		}
		List<XmrNode> again = XmrNodeSelector.failoverOrder(null,
				new ArrayList<>(), true, null);
		assertSame("one run keeps one order", order.get(0), again.get(0));
	}

	@Test
	public void theUsersOwnNodeStaysFirstAndUntouched() {
		XmrNode own = XmrNode.parse(OWN, XmrNode.Source.USER_OWNED, false);
		List<XmrNode> order = XmrNodeSelector.failoverOrder(own,
				new ArrayList<>(), true, null);
		assertSame(own, order.get(0));
		assertEquals(XmrNodeSelector.VETTED_DEFAULT.size() + 1, order.size());
		List<XmrNode> alone = XmrNodeSelector.failoverOrder(own,
				new ArrayList<>(), false, null);
		assertEquals(1, alone.size());
		assertSame(own, alone.get(0));
	}
}
