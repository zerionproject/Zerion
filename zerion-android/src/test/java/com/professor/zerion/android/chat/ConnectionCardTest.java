package com.professor.zerion.android.chat;

import com.professor.zerion.R;
import com.professor.zerion.android.navdrawer.ConnectionChip;

import org.junit.Test;

import static com.professor.zerion.android.chat.ConnectionCard.Kind.NONE;
import static com.professor.zerion.android.chat.ConnectionCard.Kind.NO_INTERNET;
import static com.professor.zerion.android.chat.ConnectionCard.Kind.OFFLINE_MESH_OFF;
import static com.professor.zerion.android.chat.ConnectionCard.Kind.OFFLINE_MESH_ON;
import static com.professor.zerion.android.chat.ConnectionCard.Kind.TOR_BUILDING;
import static com.professor.zerion.android.chat.ConnectionCard.Kind.TOR_PUBLISHING;
import static com.professor.zerion.android.chat.ConnectionCard.Kind.TOR_STARTING;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class ConnectionCardTest {

	@Test
	public void onlyThreeStatesShowACard() {
		assertEquals(NONE, ConnectionCard.kind(null, 0, false));
		assertEquals(NONE, ConnectionCard.kind(
				ConnectionChip.State.CONNECTED, 100, true));
		assertEquals(NONE, ConnectionCard.kind(
				ConnectionChip.State.PAUSED, 0, false));
		assertEquals(NONE, ConnectionCard.kind(
				ConnectionChip.State.CLOCK, 50, false));
		assertEquals(NONE, ConnectionCard.kind(
				ConnectionChip.State.OFFLINE, 0, false));
		assertEquals(NO_INTERNET, ConnectionCard.kind(
				ConnectionChip.State.NO_INTERNET, 30, true));
	}

	@Test
	public void theConnectingCardFollowsTheBootstrapPercentage() {
		assertEquals(TOR_STARTING, ConnectionCard.kind(
				ConnectionChip.State.CONNECTING, 0, false));
		assertEquals(TOR_BUILDING, ConnectionCard.kind(
				ConnectionChip.State.CONNECTING, 1, false));
		assertEquals(TOR_BUILDING, ConnectionCard.kind(
				ConnectionChip.State.CONNECTING, 99, false));
		assertEquals(TOR_PUBLISHING, ConnectionCard.kind(
				ConnectionChip.State.CONNECTING, 100, false));
		assertEquals(64, ConnectionCard.progress(TOR_BUILDING, 64));
		assertEquals(ConnectionCard.INDETERMINATE,
				ConnectionCard.progress(TOR_STARTING, 0));
		assertEquals(ConnectionCard.INDETERMINATE,
				ConnectionCard.progress(TOR_PUBLISHING, 100));
		assertEquals(ConnectionCard.NO_PROGRESS,
				ConnectionCard.progress(NO_INTERNET, 64));
		assertEquals(ConnectionCard.NO_PROGRESS,
				ConnectionCard.progress(OFFLINE_MESH_ON, 64));
	}

	@Test
	public void offlineModeNamesTheMeshOnlyWhenItRuns() {
		assertEquals(OFFLINE_MESH_ON, ConnectionCard.kind(
				ConnectionChip.State.OFFLINE_MODE, 0, true));
		assertEquals(OFFLINE_MESH_OFF, ConnectionCard.kind(
				ConnectionChip.State.OFFLINE_MODE, 0, false));
		assertEquals(R.string.hm_card_offline_mesh_on,
				ConnectionCard.body(OFFLINE_MESH_ON));
		assertEquals(R.string.hm_card_offline_mesh_off,
				ConnectionCard.body(OFFLINE_MESH_OFF));
		assertNotEquals(ConnectionCard.captionColor(OFFLINE_MESH_ON),
				ConnectionCard.captionColor(OFFLINE_MESH_OFF));
	}

	@Test
	public void theNoInternetCardHasItsOwnText() {
		assertEquals(R.string.hm_card_network_caption,
				ConnectionCard.caption(NO_INTERNET));
		assertEquals(R.string.hm_card_network_body,
				ConnectionCard.body(NO_INTERNET));
		assertEquals(R.string.hm_card_tor_body,
				ConnectionCard.body(TOR_BUILDING));
	}
}
