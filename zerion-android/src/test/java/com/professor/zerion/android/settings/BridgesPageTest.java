package com.professor.zerion.android.settings;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.selection.SelectionBarTest;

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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "en")
public class BridgesPageTest {

	private static final String CONNECTIONS = "src/main/java/com/professor/"
			+ "zerion/android/settings/ConnectionsFragment.java";

	private static View inflate(int layout) {
		SelectionBarTest.Probe activity = Robolectric.buildActivity(
				SelectionBarTest.Probe.class).setup().get();
		return LayoutInflater.from(activity).inflate(layout, null, false);
	}

	private static String text(View root, int id) {
		TextView view = root.findViewById(id);
		return view.getText().toString();
	}

	@Test
	public void thePageHoldsTheHelperChoiceAndTheCustomBridges() {
		View root = inflate(R.layout.fragment_settings_bridges);
		assertNotNull(root.findViewById(R.id.bridges_helper_row));
		assertNotNull(root.findViewById(R.id.bridges_input));
		assertNotNull(root.findViewById(R.id.bridges_save));
		assertEquals("Ask before using them",
				text(root, R.id.bridges_helper_value));
		assertEquals("Not set", text(root, R.id.bridges_summary));
		assertEquals("Automatic", text(root, R.id.bridges_status));
		assertTrue(root.findViewById(R.id.bridges_helper_row).isClickable());
	}

	@Test
	public void theStatusFollowsTheConnectionMethod() {
		View root = inflate(R.layout.fragment_settings_bridges);
		TextView status = root.findViewById(R.id.bridges_status);
		BridgesFragment.showStatus(status, "2");
		assertEquals("Tor with bridges", status.getText().toString());
		assertNotNull(status.getCompoundDrawablesRelative()[0]);
		BridgesFragment.showStatus(status, "1");
		assertEquals("Tor without bridges", status.getText().toString());
		assertNull(status.getCompoundDrawablesRelative()[0]);
		BridgesFragment.showStatus(status, "0");
		assertEquals("Automatic", status.getText().toString());
		BridgesFragment.showStatus(status, null);
		assertEquals("Automatic", status.getText().toString());
		assertNull(status.getCompoundDrawablesRelative()[0]);
	}

	@Test
	public void theConnectionsScreenOpensThePageFromOneRow()
			throws Exception {
		View root = inflate(R.layout.fragment_settings_connections);
		View row = root.findViewById(R.id.bridges_card);
		assertNotNull(row);
		assertTrue(row.isClickable());
		String source = new String(Files.readAllBytes(Paths.get(CONNECTIONS)),
				StandardCharsets.UTF_8);
		assertTrue(source.contains("new BridgesFragment()"));
		assertFalse(source.contains("showCustomBridgesDialog"));
		assertFalse(source.contains("showHelperTransportsDialog"));
	}
}
