package com.professor.zerion.android.grouptr;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.grouptr.GroupTrPost;

import java.util.Arrays;
import java.util.Map;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.getRandomBytes;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class GroupSenderNameLimitTest {

	private static final String CHOSEN = "%1$s (calls themselves %2$s)";
	private static final String UNVERIFIED = "%1$s (not verified)";

	@Test
	public void aVeryLongChosenNameIsCut() {
		StringBuilder alias = new StringBuilder();
		for (int i = 0; i < 200; i++) alias.append('z');
		String shown = GroupTrSenderLabel.label(null, alias.toString(),
				CHOSEN, UNVERIFIED);
		assertTrue(shown, shown.length() < 100);
		assertTrue(shown, shown.contains("\u2026"));
	}

	@Test
	public void spacesInAChosenNameCannotPushTheLabelApart() {
		assertEquals("Ann (calls themselves Bo b)", GroupTrSenderLabel.label(
				"Ann", "  Bo  \u3000 b ", CHOSEN, UNVERIFIED));
	}

	@Test
	public void aPostDatedAheadCountsFromItsArrival() {
		byte[] sender = getRandomBytes(32);
		long arrival = 1_000_000_000L;
		long ahead = arrival + 20 * 60 * 60 * 1000L;
		GroupTrPost early = new GroupTrPost(getRandomBytes(32), sender, "a",
				new byte[1], ahead, 1, false, 0L, arrival);
		GroupTrPost later = new GroupTrPost(getRandomBytes(32), sender, "a",
				new byte[1], arrival + 60_000L, 1, false, 0L,
				arrival + 60_000L);
		Map<String, Long> first = GroupTrSenderLabel.firstPosts(
				Arrays.asList(later, early));
		assertEquals(1, first.size());
		assertEquals(Long.valueOf(arrival + 60_000L),
				first.values().iterator().next());
	}
}
