package com.professor.zerion.android.settings;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.RadioButton;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import androidx.fragment.app.FragmentActivity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class ConnectionsTorMethodCardsTest {

	private static final String[] VALUES = {"0", "1", "2"};

	@Test
	public void theStoredValuePicksItsCard() {
		assertEquals(0, ConnectionsFragment.torMethodIndex(VALUES, "0"));
		assertEquals(1, ConnectionsFragment.torMethodIndex(VALUES, "1"));
		assertEquals(2, ConnectionsFragment.torMethodIndex(VALUES, "2"));
	}

	@Test
	public void anUnknownOrMissingValueFallsBackToAutomatic() {
		assertEquals(0, ConnectionsFragment.torMethodIndex(VALUES, null));
		assertEquals(0, ConnectionsFragment.torMethodIndex(VALUES, "9"));
	}

	@Test
	public void thePageOffersOneCardPerStoredMethod() {
		FragmentActivity host = Robolectric.buildActivity(
				FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		View page = LayoutInflater.from(host).inflate(
				R.layout.fragment_settings_connections, null, false);
		String[] stored = host.getResources().getStringArray(
				R.array.tor_network_setting_values);
		int[] cards = {R.id.tor_method_automatic, R.id.tor_method_without,
				R.id.tor_method_with};
		int[] marks = {R.id.tor_method_automatic_mark,
				R.id.tor_method_without_mark, R.id.tor_method_with_mark};
		assertEquals(stored.length, cards.length);
		for (int i = 0; i < cards.length; i++) {
			View card = page.findViewById(cards[i]);
			assertNotNull(card);
			assertTrue(card.isClickable());
			RadioButton mark = card.findViewById(marks[i]);
			assertNotNull(mark);
			assertFalse(mark.isClickable());
		}
	}

	@Test
	public void everyOtherConnectionControlIsStillOnThePage() {
		FragmentActivity host = Robolectric.buildActivity(
				FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		View page = LayoutInflater.from(host).inflate(
				R.layout.fragment_settings_connections, null, false);
		int[] kept = {R.id.offline_mode_switch, R.id.cover_traffic_switch,
				R.id.bridges_card, R.id.mesh_alias_card, R.id.mesh_range_card,
				R.id.mesh_pause_card, R.id.mesh_reach_card, R.id.keep_awake_switch,
				R.id.bg_mode_group, R.id.i2p_switch, R.id.rotate_onion_card,
				R.id.renewal_waiting_card};
		for (int id : kept) assertNotNull(page.findViewById(id));
	}
}
