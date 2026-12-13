package com.professor.zerion.android.settings;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.professor.zerion.R;
import com.professor.zerion.android.selection.SelectionBarTest;
import com.professor.zerion.android.update.UpdateChecker.Outcome;
import com.professor.zerion.android.update.UpdateDialogs;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "en")
public class UpdatesPageTest {

	private static final String SETTINGS = "src/main/java/com/professor/"
			+ "zerion/android/settings/SettingsFragment.java";

	private static View inflate(int layout) {
		SelectionBarTest.Probe activity = Robolectric.buildActivity(
				SelectionBarTest.Probe.class).setup().get();
		return LayoutInflater.from(activity).inflate(layout, null, false);
	}

	private static String text(View root, int id) {
		TextView view = root.findViewById(id);
		return view.getText().toString();
	}

	private static int visibility(View root, int id) {
		return root.findViewById(id).getVisibility();
	}

	@Test
	public void aGitHubInstallShowsItsVersionAndTheAutomaticCheck() {
		View root = inflate(R.layout.fragment_settings_updates);
		UpdatesFragment.showInstall(root, null, "3.0.20", false);
		assertEquals("Version 3.0.20. Checked over Tor, only for installs"
				+ " from GitHub.", text(root, R.id.updates_summary));
		assertEquals(View.VISIBLE, visibility(root, R.id.updates_auto_row));
		MaterialSwitch auto = root.findViewById(R.id.updates_auto_switch);
		assertFalse(auto.isChecked());
		assertEquals(View.GONE, visibility(root, R.id.updates_result_card));

		UpdatesFragment.showInstall(root, null, "3.0.20", true);
		assertTrue(auto.isChecked());
	}

	@Test
	public void aStoreInstallHasNoAutomaticCheck() {
		View root = inflate(R.layout.fragment_settings_updates);
		UpdatesFragment.showInstall(root, "F-Droid", "3.0.20", false);
		assertEquals("Updates for this installation come from F-Droid.",
				text(root, R.id.updates_summary));
		assertEquals(View.GONE, visibility(root, R.id.updates_auto_row));
	}

	@Test
	public void theResultOfACheckIsShownOnThePage() {
		View root = inflate(R.layout.fragment_settings_updates);
		UpdatesFragment.showChecking(root);
		assertEquals(View.VISIBLE, visibility(root, R.id.updates_result_card));
		assertEquals("Checking over Tor\u2026",
				text(root, R.id.updates_result_text));

		UpdatesFragment.showOutcome(root, Outcome.UP_TO_DATE, "3.0.20", null);
		assertEquals("You have the latest version (3.0.20).",
				text(root, R.id.updates_result_text));
		UpdatesFragment.showOutcome(root, Outcome.TOR_NOT_READY, "3.0.20",
				null);
		assertEquals("Tor is not connected yet. Try again in a moment.",
				text(root, R.id.updates_result_text));
		UpdatesFragment.showOutcome(root, Outcome.UNREACHABLE, "3.0.20", null);
		assertEquals("GitHub could not be reached over Tor. Try again later.",
				text(root, R.id.updates_result_text));
		UpdatesFragment.showOutcome(root, Outcome.NOT_VERIFIED, "3.0.20",
				null);
		assertEquals("The update information could not be verified, so it"
				+ " was ignored.", text(root, R.id.updates_result_text));
		UpdatesFragment.showOutcome(root, Outcome.STORE_INSTALL, "3.0.20",
				"F-Droid");
		assertEquals("Updates for this installation come from F-Droid, not"
				+ " from GitHub.", text(root, R.id.updates_result_text));
		assertFalse(root.findViewById(R.id.updates_result_card).isClickable());
	}

	@Test
	public void aNewVersionCanBeOpenedFromTheResult() {
		View root = inflate(R.layout.fragment_settings_updates);
		UpdatesFragment.showAvailable(root, "3.0.21");
		assertEquals("Zerion 3.0.21 is available. Tap for the download"
				+ " details.", text(root, R.id.updates_result_text));
		assertTrue(root.findViewById(R.id.updates_result_card).isClickable());

		UpdatesFragment.showOutcome(root, Outcome.UP_TO_DATE, "3.0.21", null);
		assertFalse(root.findViewById(R.id.updates_result_card).isClickable());
	}

	@Test
	public void onlyTheLatestVersionLooksLikeSuccess() {
		assertEquals(R.drawable.ic_check_circle,
				UpdatesFragment.outcomeIcon(Outcome.UP_TO_DATE));
		assertEquals(R.attr.zerionColorSuccess,
				UpdatesFragment.outcomeTint(Outcome.UP_TO_DATE));
		for (Outcome outcome : Outcome.values()) {
			if (outcome == Outcome.UP_TO_DATE) continue;
			assertNotEquals(outcome.name(), R.drawable.ic_check_circle,
					UpdatesFragment.outcomeIcon(outcome));
			assertNotEquals(outcome.name(), R.attr.zerionColorSuccess,
					UpdatesFragment.outcomeTint(outcome));
		}
	}

	@Test
	public void theDialogAndThePageUseTheSameResultText() {
		View root = inflate(R.layout.fragment_settings_updates);
		for (Outcome outcome : new Outcome[] {Outcome.UP_TO_DATE,
				Outcome.NOT_VERIFIED, Outcome.UNREACHABLE,
				Outcome.TOR_NOT_READY, Outcome.STORE_INSTALL}) {
			UpdatesFragment.showOutcome(root, outcome, "3.0.20", "Play");
			assertEquals(outcome.name(), UpdateDialogs.resultText(
					root.getContext(), outcome, "3.0.20", "Play"),
					text(root, R.id.updates_result_text));
		}
	}

	@Test
	public void mainSettingsHasOneUpdatesRowAndNoSwitch() throws Exception {
		View root = inflate(R.layout.fragment_settings_main);
		View row = root.findViewById(R.id.updates_card);
		assertNotNull(row);
		assertTrue(row.isClickable());
		assertNull(root.findViewById(R.id.updates_auto_switch));
		assertNull(root.findViewById(R.id.updates_auto_row));
		assertNull(root.findViewById(R.id.updates_summary));
		String source = new String(Files.readAllBytes(Paths.get(SETTINGS)),
				StandardCharsets.UTF_8);
		assertTrue(source.contains("new UpdatesFragment()"));
		assertFalse(source.contains("checkNow"));
		assertFalse(source.contains("setAutomaticEnabled"));
	}
}
