package com.professor.zerion.android.conversation;

import com.professor.zerion.R;
import com.professor.zerion.android.conversation.ContactConnectionLines.Line;

import org.junit.Test;
import org.zerionproject.core.api.connection.ContactConnectionSnapshot;
import org.zerionproject.core.api.connection.ContactConnectionSnapshot.Authorization;
import org.zerionproject.core.api.connection.ContactConnectionSnapshot.OwnRotation;
import org.zerionproject.core.api.connection.ContactConnectionSnapshot.PeerAddress;
import org.zerionproject.core.api.connection.ContactConnectionSnapshot.Reach;
import org.zerionproject.core.api.connection.ContactConnectionSnapshot.Tor;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.api.connection.ContactConnectionSnapshot.UNKNOWN;

public class ChatWaitingTest {

	private static ContactConnectionSnapshot snapshot(Tor tor, Reach reach) {
		return ContactConnectionLinesTest.snapshot(tor, reach, UNKNOWN,
				PeerAddress.CURRENT, OwnRotation.IDLE, Authorization.ACTIVE,
				0, 0);
	}

	@Test
	public void theBannerNeedsWaitingMessagesAndAContactThatIsNotConnected() {
		assertTrue(ChatWaiting.shows(false, false, true));
		assertFalse(ChatWaiting.shows(true, false, true));
		assertFalse(ChatWaiting.shows(false, false, false));
		assertFalse(ChatWaiting.shows(true, false, false));
	}

	@Test
	public void theBannerStaysAwayInOfflineMode() {
		assertFalse(ChatWaiting.shows(false, true, true));
		assertFalse(ChatWaiting.shows(true, true, true));
	}

	@Test
	public void aConnectedContactHasNoWaitingLine() {
		for (Tor tor : Tor.values()) {
			assertNull(tor.name(), ContactConnectionLines.waitingLine(
					snapshot(tor, Reach.ONLINE)));
		}
	}

	@Test
	public void theWaitingLineIsOneOfTheLinesTheContactScreenShows() {
		for (Tor tor : Tor.values()) {
			for (Reach reach : Reach.values()) {
				if (reach == Reach.ONLINE) continue;
				ContactConnectionSnapshot s = snapshot(tor, reach);
				Line line = ContactConnectionLines.waitingLine(s);
				assertNotNull(tor + " " + reach, line);
				List<Line> shown = ContactConnectionLines.lines(s, true);
				assertTrue(tor + " " + reach, shown.contains(line));
			}
		}
	}

	@Test
	public void whenTorIsNotUpTheLineSaysSoBeforeAnythingAboutTheContact() {
		Line off = ContactConnectionLines.waitingLine(
				snapshot(Tor.NO_INTERNET, Reach.NEEDS_TOR));
		assertNotNull(off);
		assertEquals(R.string.contact_connection_tor_no_internet, off.text);

		Line dialing = ContactConnectionLines.waitingLine(
				snapshot(Tor.CONNECTED, Reach.DIALING));
		assertNotNull(dialing);
		assertEquals(R.string.contact_connection_dialing, dialing.text);
	}
}
