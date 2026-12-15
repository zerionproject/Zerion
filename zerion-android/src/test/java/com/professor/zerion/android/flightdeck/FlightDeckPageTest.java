package com.professor.zerion.android.flightdeck;

import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.professor.zerion.R;
import com.professor.zerion.android.selection.SelectionBarTest;

import org.zerionproject.core.api.connection.TrafficMeter;
import org.zerionproject.core.api.plugin.TorConstants;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "en")
public class FlightDeckPageTest {

	private static final String CONNECTIONS = "src/main/java/com/professor/"
			+ "zerion/android/settings/ConnectionsFragment.java";
	private static final String STRINGS = "src/main/res/values/strings.xml";
	private static final long START = 1_800_000_000_000L;

	private static View inflate(int layout) {
		SelectionBarTest.Probe activity = Robolectric.buildActivity(
				SelectionBarTest.Probe.class).setup().get();
		return LayoutInflater.from(activity).inflate(layout, null, false);
	}

	private static String text(View root, int id) {
		TextView view = root.findViewById(id);
		return view.getText().toString();
	}

	private static TrafficMeter.Snapshot snapshot() {
		long[] sent = {1_000_000L, 0L, 2_000_000L};
		long[] received = {500_000L, 0L, 3_000_000L};
		return new TrafficMeter.Snapshot(START,
				START + 2 * TrafficMeter.HOUR_MS + 60_000L, 3_000_000L,
				3_500_000L, sent, received, Arrays.asList(
				new TrafficMeter.ContactTraffic(4, 1_000_000L, 500_000L),
				new TrafficMeter.ContactTraffic(9, 2_000_000L, 3_000_000L)));
	}

	private static Map<Integer, String> names() {
		Map<Integer, String> names = new HashMap<>();
		names.put(9, "Mira");
		return names;
	}

	@Test
	public void beforeAnyCountingThePageSaysSoAndShowsNoNumbersPerContact() {
		View root = inflate(R.layout.fd_fragment_flight_deck);
		FlightDeckFragment.render(root, FlightDeckState.of(null,
				Collections.emptyMap(), false, 0,
				TorConstants.DEFAULT_PREF_TOR_KEEP_LINKS));
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.fd_chart_empty).getVisibility());
		assertEquals("Numbers appear here while you are signed in.",
				text(root, R.id.fd_chart_empty));
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.fd_contacts_empty).getVisibility());
		assertEquals(0, ((LinearLayout) root.findViewById(R.id.fd_contacts))
				.getChildCount());
		assertEquals("", text(root, R.id.fd_axis_start));
		assertEquals("Now", text(root, R.id.fd_axis_end));
	}

	@Test
	public void theDataCardShowsTotalsSinceSignInAndAnHourlyLine() {
		View root = inflate(R.layout.fd_fragment_flight_deck);
		FlightDeckFragment.render(root, FlightDeckState.of(snapshot(), names(),
				false, 2, TorConstants.KEEP_LINKS_EVERYONE));
		android.content.Context ctx = root.getContext();
		assertEquals(Formatter.formatShortFileSize(ctx, 6_500_000L),
				text(root, R.id.fd_total));
		assertEquals("↑ " + Formatter.formatShortFileSize(ctx, 3_000_000L),
				text(root, R.id.fd_sent));
		assertEquals("Sent " + Formatter.formatShortFileSize(ctx, 3_000_000L),
				root.findViewById(R.id.fd_sent).getContentDescription()
						.toString());
		assertEquals("↓ " + Formatter.formatShortFileSize(ctx, 3_500_000L),
				text(root, R.id.fd_received));
		FlightDeckChartView chart = root.findViewById(R.id.fd_chart);
		assertTrue(Arrays.equals(new long[] {1_500_000L, 0L, 5_000_000L},
				chart.getValues()));
		assertNotNull(chart.getContentDescription());
		assertEquals(View.GONE,
				root.findViewById(R.id.fd_chart_empty).getVisibility());
		assertFalse(text(root, R.id.fd_axis_start).isEmpty());
	}

	@Test
	public void contactsAreListedLargestFirstAndARemovedContactIsNotListed() {
		Map<Integer, String> names = names();
		names.put(4, "Ada");
		View root = inflate(R.layout.fd_fragment_flight_deck);
		FlightDeckFragment.render(root, FlightDeckState.of(snapshot(), names,
				false, 0, TorConstants.KEEP_LINKS_EVERYONE));
		LinearLayout list = root.findViewById(R.id.fd_contacts);
		assertEquals(2, list.getChildCount());
		assertEquals("Mira", text(list.getChildAt(0), R.id.fd_contact_name));
		assertEquals("Ada", text(list.getChildAt(1), R.id.fd_contact_name));
		assertEquals(Formatter.formatShortFileSize(root.getContext(),
				5_000_000L), text(list.getChildAt(0), R.id.fd_contact_amount));
		FlightDeckFragment.render(root, FlightDeckState.of(snapshot(), names(),
				false, 0, TorConstants.KEEP_LINKS_EVERYONE));
		assertEquals("a contact without a name is gone and not shown", 1,
				list.getChildCount());
		assertEquals("Mira", text(list.getChildAt(0), R.id.fd_contact_name));
		assertEquals(View.GONE,
				root.findViewById(R.id.fd_contacts_empty).getVisibility());
	}

	@Test
	public void coverTrafficOffIsNeverDescribedAsRunning() {
		View root = inflate(R.layout.fd_fragment_flight_deck);
		FlightDeckFragment.render(root, FlightDeckState.of(snapshot(), names(),
				false, 3, TorConstants.KEEP_LINKS_EVERYONE));
		assertEquals("Off", text(root, R.id.fd_cover_state));
		assertEquals("Off by default. You can turn it on in Connections.",
				text(root, R.id.fd_cover_short));
		assertEquals(View.GONE,
				root.findViewById(R.id.fd_cover_detail).getVisibility());
	}

	@Test
	public void coverTrafficOnShowsTheCadenceTheCodeUses() {
		View root = inflate(R.layout.fd_fragment_flight_deck);
		FlightDeckFragment.render(root, FlightDeckState.of(snapshot(), names(),
				true, 3, TorConstants.KEEP_LINKS_EVERYONE));
		assertEquals("On", text(root, R.id.fd_cover_state));
		assertEquals("One frame about every 4 seconds on each live link",
				text(root, R.id.fd_cover_short));
		String detail = text(root, R.id.fd_cover_detail);
		assertTrue(detail, detail.contains("about every 4 seconds"));
		assertTrue(detail, detail.contains("about every 0.75 seconds"));
		assertTrue(detail, detail.contains("for 2 minutes after a message"));
		assertTrue(detail, detail.contains("also turned it on"));
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.fd_cover_detail).getVisibility());
	}

	@Test
	public void liveLinksCountContacts() {
		View root = inflate(R.layout.fd_fragment_flight_deck);
		FlightDeckFragment.render(root, FlightDeckState.of(null,
				Collections.emptyMap(), false, 1,
				TorConstants.KEEP_LINKS_EVERYONE));
		assertEquals("1 contact", text(root, R.id.fd_links_count));
		FlightDeckFragment.render(root, FlightDeckState.of(null,
				Collections.emptyMap(), false, 3,
				TorConstants.KEEP_LINKS_EVERYONE));
		assertEquals("3 contacts", text(root, R.id.fd_links_count));
	}

	@Test
	public void theLinkChoiceShowsTheStoredModeAndItsPrice() {
		View root = inflate(R.layout.fd_fragment_flight_deck);
		MaterialButtonToggleGroup group = root.findViewById(R.id.fd_keep_group);
		FlightDeckFragment.render(root, FlightDeckState.of(null,
				Collections.emptyMap(), false, 0, 42));
		assertEquals("an unknown value is shown as the default",
				R.id.fd_keep_everyone, group.getCheckedButtonId());
		String everyone = text(root, R.id.fd_keep_price);
		assertTrue(everyone.contains("Every contact"));
		assertFalse(everyone.contains("watching"));
		FlightDeckFragment.render(root, FlightDeckState.of(null,
				Collections.emptyMap(), false, 0,
				TorConstants.KEEP_LINKS_FAVOURITES));
		assertEquals(R.id.fd_keep_favourites, group.getCheckedButtonId());
		String favourites = text(root, R.id.fd_keep_price);
		assertTrue(favourites.contains("pinned chats"));
		assertSaysWhatHappens(favourites);
		FlightDeckFragment.render(root, FlightDeckState.of(null,
				Collections.emptyMap(), false, 0,
				TorConstants.KEEP_LINKS_NO_ONE));
		assertEquals(R.id.fd_keep_no_one, group.getCheckedButtonId());
		String noOne = text(root, R.id.fd_keep_price);
		assertTrue(noOne.contains("does not keep links open with anyone"));
		assertSaysWhatHappens(noOne);
	}

	private static void assertSaysWhatHappens(String price) {
		assertTrue(price, price.contains("does not keep"));
		assertTrue(price, price.contains(
				"It opens one when it has something to send"));
		assertTrue(price, price.contains("closes it after 3 minutes"));
		assertTrue(price, price.contains(
				"A contact who keeps links can still open one."));
		assertTrue(price, price.contains("Someone watching the network near "
				+ "either phone can tell when a message was sent"));
	}

	@Test
	public void aChoiceBeingSavedIsNotUndoneByAnOlderLoad() {
		int everyone = TorConstants.KEEP_LINKS_EVERYONE;
		int noOne = TorConstants.KEEP_LINKS_NO_ONE;
		assertEquals(noOne, FlightDeckFragment.keepModeToShow(everyone, noOne,
				false));
		assertEquals(everyone, FlightDeckFragment.keepModeToShow(everyone,
				noOne, true));
		assertEquals(everyone, FlightDeckFragment.keepModeToShow(everyone,
				FlightDeckFragment.NO_PENDING_MODE, false));
		View root = inflate(R.layout.fd_fragment_flight_deck);
		MaterialButtonToggleGroup group = root.findViewById(R.id.fd_keep_group);
		FlightDeckState stale = FlightDeckState.of(null, Collections.emptyMap(),
				false, 0, everyone);
		FlightDeckFragment.render(root, stale.withKeepLinks(
				FlightDeckFragment.keepModeToShow(stale.keepLinks, noOne,
						false)));
		assertEquals(R.id.fd_keep_no_one, group.getCheckedButtonId());
		assertTrue(text(root, R.id.fd_keep_price).contains("anyone"));
	}

	@Test
	public void eachButtonMapsToOneStoredMode() {
		int[] modes = {TorConstants.KEEP_LINKS_EVERYONE,
				TorConstants.KEEP_LINKS_FAVOURITES,
				TorConstants.KEEP_LINKS_NO_ONE};
		for (int mode : modes) {
			assertEquals(mode, FlightDeckFragment.modeFor(
					FlightDeckFragment.buttonFor(mode)));
		}
		assertEquals(TorConstants.KEEP_LINKS_EVERYONE,
				TorConstants.DEFAULT_PREF_TOR_KEEP_LINKS);
	}

	@Test
	public void theConnectionsScreenOpensThePageFromOneRow()
			throws Exception {
		View root = inflate(R.layout.fragment_settings_connections);
		View row = root.findViewById(R.id.fd_flight_deck_row);
		assertNotNull(row);
		assertTrue(row.isClickable());
		String source = new String(Files.readAllBytes(Paths.get(CONNECTIONS)),
				StandardCharsets.UTF_8);
		assertTrue(source.contains("flightdeck"));
		assertTrue(source.contains(".FlightDeckFragment()"));
	}

	@Test
	public void theWordingCountsFromSignInAndStaysOnThePhone()
			throws Exception {
		String all = new String(Files.readAllBytes(Paths.get(STRINGS)),
				StandardCharsets.UTF_8);
		StringBuilder own = new StringBuilder();
		java.util.regex.Matcher m = java.util.regex.Pattern.compile(
				"<(string|plurals) name=\"fd_[^\"]*\".*?</\\1>",
				java.util.regex.Pattern.DOTALL).matcher(all);
		while (m.find()) own.append(m.group()).append('\n');
		String strings = own.toString();
		String lower = strings.toLowerCase(Locale.ROOT);
		assertFalse(lower.contains("today"));
		assertFalse(lower.contains("relay"));
		assertFalse(lower.contains("server"));
		assertFalse(lower.contains("running"));
		assertFalse(lower.contains("both online"));
		assertFalse(lower.contains("real"));
		assertFalse(lower.contains("actually"));
		assertFalse(lower.contains("simply"));
		assertFalse(strings.contains("—"));
		assertFalse(strings.contains("–"));
		assertTrue(strings.contains("Since you signed in"));
		assertTrue(strings.contains("On this phone only"));
	}
}
