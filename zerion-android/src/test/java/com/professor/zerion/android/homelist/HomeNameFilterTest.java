package com.professor.zerion.android.homelist;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class HomeNameFilterTest {

	private static HomeRow row(String key, String name, String preview) {
		return HomeRow.builder(key, name).preview(null, preview).build();
	}

	private static String keys(List<HomeItem> items) {
		StringBuilder b = new StringBuilder();
		for (HomeItem i : items) b.append(i.getKey()).append(' ');
		return b.toString().trim();
	}

	@Test
	public void anEmptyQueryKeepsEverything() {
		List<HomeItem> items = Arrays.asList(
				new HomeNotice("n", "Old was deleted", "Old"),
				new HomeSection("s", "Nearby"), row("a", "Mira", "hi"));
		assertEquals("n s a", keys(HomeNameFilter.apply(items, "")));
		assertEquals("n s a", keys(HomeNameFilter.apply(items, "   ")));
		assertEquals("n s a", keys(HomeNameFilter.apply(items, null)));
	}

	@Test
	public void rowsAreMatchedByNameWithoutCase() {
		List<HomeItem> items = Arrays.asList(row("a", "Mira", "x"),
				row("b", "Field Team", "x"), row("c", "Kestrel", "x"));
		assertEquals("a", keys(HomeNameFilter.apply(items, "MIR")));
		assertEquals("b", keys(HomeNameFilter.apply(items, " team ")));
		assertEquals("b c", keys(HomeNameFilter.apply(items, "e")));
		assertEquals("a b c", keys(HomeNameFilter.apply(items, "  ")));
		assertTrue(HomeNameFilter.apply(items, "zz").isEmpty());
	}

	@Test
	public void theTextUnderTheNameIsNeverSearched() {
		List<HomeItem> items = Arrays.asList(
				row("a", "Mira", "see you Thursday"),
				row("b", "Thursday club", "hello"));
		assertEquals("b", keys(HomeNameFilter.apply(items, "thursday")));
	}

	@Test
	public void invitesMatchByNameAndNoticesAreLeftOut() {
		List<HomeItem> items = Arrays.asList(
				new HomeNotice("n", "The owner deleted Mira news", "Mira"),
				new HomeInvite("i", "Join Mira club", "Mira club",
						new byte[] {1}),
				row("a", "Atlas", "x"));
		assertEquals("i", keys(HomeNameFilter.apply(items, "mira")));
	}

	@Test
	public void aSectionStaysOnlyWithARowUnderIt() {
		List<HomeItem> items = Arrays.asList(
				new HomeSection("near", "Nearby"), row("a", "Kestrel", "x"),
				new HomeSection("far", "Not reachable"),
				row("b", "Mira", "x"), row("c", "Miro", "x"));
		assertEquals("far b c", keys(HomeNameFilter.apply(items, "mir")));
		assertEquals("near a", keys(HomeNameFilter.apply(items, "kes")));
		assertTrue(HomeNameFilter.apply(items, "nearby").isEmpty());
	}
}
