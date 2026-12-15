package com.professor.zerion.android.torstart;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.professor.zerion.R;
import com.professor.zerion.android.navdrawer.ConnectionChip;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.zerionproject.core.api.plugin.Plugin;

import java.io.File;
import java.util.Locale;

import javax.xml.parsers.DocumentBuilderFactory;

import androidx.core.view.ViewCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class TorStartViewTest {

	private FragmentActivity host;
	private View root;
	private TorStartView view;

	@Before
	public void setUp() {
		host = Robolectric.buildActivity(FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		root = LayoutInflater.from(host).inflate(R.layout.ts_screen, null,
				false);
		view = new TorStartView(root);
	}

	private String hint(int step) {
		TextView t = root.findViewById(step).findViewById(R.id.ts_step_hint);
		return t.getVisibility() == View.VISIBLE ? t.getText().toString() : "";
	}

	private String title(int step) {
		return ((TextView) root.findViewById(step)
				.findViewById(R.id.ts_step_title)).getText().toString();
	}

	private String said(int step) {
		return String.valueOf(ViewCompat.getStateDescription(
				root.findViewById(step)));
	}

	private int bar() {
		return ((LinearProgressIndicator) root.findViewById(R.id.ts_progress))
				.getProgress();
	}

	private TextView notice() {
		return root.findViewById(R.id.ts_notice);
	}

	@Test
	public void theThreeStepsCarryTheirNames() {
		assertEquals(host.getString(R.string.ts_step_start),
				title(R.id.ts_step_start));
		assertEquals(host.getString(R.string.ts_step_circuit),
				title(R.id.ts_step_circuit));
		assertEquals(host.getString(R.string.ts_step_publish),
				title(R.id.ts_step_publish));
	}

	@Test
	public void whileStartingTheFirstStepRunsAndTheOthersWait() {
		view.bind(TorStartSteps.of(ConnectionChip.State.CONNECTING, null, 0,
				false));
		assertEquals(host.getString(R.string.sy_transfer_step_current),
				said(R.id.ts_step_start));
		assertEquals(host.getString(R.string.sy_transfer_step_pending),
				said(R.id.ts_step_circuit));
		assertEquals(host.getString(R.string.ts_step_circuit_hint),
				hint(R.id.ts_step_circuit));
		assertEquals(host.getString(R.string.ts_step_publish_hint),
				hint(R.id.ts_step_publish));
		assertEquals(0, bar());
		assertEquals(View.GONE, notice().getVisibility());
	}

	@Test
	public void whileBuildingTheCircuitTheStepShowsThePercentage() {
		view.bind(TorStartSteps.of(ConnectionChip.State.CONNECTING,
				Plugin.State.ENABLING, 45, false));
		assertEquals(host.getString(R.string.transfer_status_done),
				hint(R.id.ts_step_start));
		assertEquals(host.getString(R.string.transfer_status_done),
				said(R.id.ts_step_start));
		assertEquals(host.getString(R.string.sy_transfer_step_current),
				said(R.id.ts_step_circuit));
		assertEquals("45%", hint(R.id.ts_step_circuit));
		assertEquals(48, bar());
		view.bind(TorStartSteps.of(ConnectionChip.State.CONNECTING,
				Plugin.State.ENABLING, 0, false));
		assertEquals(host.getString(R.string.sy_transfer_step_current),
				hint(R.id.ts_step_circuit));
	}

	@Test
	public void publishedMarksEveryStepDoneAndFillsTheBar() {
		view.bind(TorStartSteps.of(ConnectionChip.State.CONNECTED,
				Plugin.State.ACTIVE, 100, false));
		String done = host.getString(R.string.transfer_status_done);
		assertEquals(done, said(R.id.ts_step_start));
		assertEquals(done, said(R.id.ts_step_circuit));
		assertEquals(done, said(R.id.ts_step_publish));
		assertEquals(done, hint(R.id.ts_step_publish));
		assertEquals(100, bar());
	}

	@Test
	public void clockSkewShowsTheExistingClockWording() {
		view.bind(TorStartSteps.of(ConnectionChip.State.CLOCK,
				Plugin.State.ACTIVE, 100, false));
		assertEquals(View.VISIBLE, notice().getVisibility());
		assertEquals(host.getString(R.string.tor_hidden_services_clock_skew),
				notice().getText().toString());
		view.bind(TorStartSteps.of(ConnectionChip.State.CONNECTED,
				Plugin.State.ACTIVE, 100, false));
		assertEquals(View.GONE, notice().getVisibility());
	}

	@Test
	public void noInternetAndAFailingFirstHopShowANotice() {
		view.bind(TorStartSteps.of(ConnectionChip.State.NO_INTERNET,
				Plugin.State.INACTIVE, 0, false));
		assertEquals(host.getString(
				R.string.contact_connection_tor_no_internet),
				notice().getText().toString());
		view.bind(TorStartSteps.of(ConnectionChip.State.CONNECTED,
				Plugin.State.ACTIVE, 100, true));
		assertEquals(host.getString(R.string.ts_entry_failing),
				notice().getText().toString());
		assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE,
				notice().getAccessibilityLiveRegion());
	}

	@Test
	public void theElapsedTimeIsShownAsMinutesAndSeconds() {
		view.showElapsed(38);
		TextView elapsed = root.findViewById(R.id.ts_elapsed);
		assertEquals("00:38", elapsed.getText().toString());
		assertEquals(host.getString(R.string.ts_elapsed_description, "00:38"),
				elapsed.getContentDescription().toString());
	}

	@Test
	public void theScreenKeepsAWayOutAndTheBridgesButton() {
		assertEquals(host.getString(R.string.continue_button),
				((TextView) root.findViewById(R.id.ts_continue)).getText()
						.toString());
		assertEquals(host.getString(R.string.ts_use_bridges),
				((TextView) root.findViewById(R.id.ts_bridges)).getText()
						.toString());
		assertEquals(View.GONE,
				root.findViewById(R.id.ts_bridges_page).getVisibility());
		assertTrue(root.findViewById(R.id.ts_title).isAccessibilityHeading());
	}

	@Test
	public void theWordingFollowsTheTextRules() throws Exception {
		File file = new File("src/main/res/values/strings.xml");
		NodeList strings = DocumentBuilderFactory.newInstance()
				.newDocumentBuilder().parse(file).getDocumentElement()
				.getElementsByTagName("string");
		assertTrue(strings.getLength() > 0);
		for (int i = 0; i < strings.getLength(); i++) {
			Element e = (Element) strings.item(i);
			String name = e.getAttribute("name");
			if (!name.startsWith("ts_")) {
				continue;
			}
			String text = e.getTextContent();
			String lower = text.toLowerCase(Locale.ROOT);
			assertTrue(name, name.startsWith("ts_"));
			for (String banned : new String[] {"relay", "real", "actually",
					"simply", "server", "no account", "—", "–"}) {
				assertFalse(name + " says " + banned, lower.contains(banned));
			}
		}
	}
}
