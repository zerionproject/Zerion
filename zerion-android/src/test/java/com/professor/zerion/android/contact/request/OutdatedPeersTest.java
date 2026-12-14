package com.professor.zerion.android.contact.request;

import org.junit.Test;
import org.zerionproject.core.api.contact.PendingContactId;
import org.zerionproject.core.api.contact.PendingContactState;
import org.zerionproject.core.api.contact.event.PendingContactPeerOutdatedEvent;
import org.zerionproject.core.api.contact.event.PendingContactRemovedEvent;
import org.zerionproject.core.api.contact.event.PendingContactStateChangedEvent;
import org.zerionproject.core.api.event.EventBus;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

public class OutdatedPeersTest {

	private final EventBus eventBus = mock(EventBus.class);
	private final OutdatedPeers peers = new OutdatedPeers(eventBus);

	private static PendingContactId id(int n) {
		byte[] b = new byte[PendingContactId.LENGTH];
		b[0] = (byte) n;
		return new PendingContactId(b);
	}

	@Test
	public void listensFromTheStart() {
		verify(eventBus).addListener(peers);
	}

	@Test
	public void aRefusedPeerIsRememberedUntilItsPendingContactIsRemoved() {
		PendingContactId a = id(1);
		PendingContactId b = id(2);
		peers.eventOccurred(new PendingContactPeerOutdatedEvent(a));
		assertTrue(peers.contains(a));
		assertFalse(peers.contains(b));
		peers.eventOccurred(new PendingContactRemovedEvent(a));
		assertFalse(peers.contains(a));
	}

	@Test
	public void addingTheContactClearsTheMark() {
		PendingContactId a = id(1);
		peers.eventOccurred(new PendingContactPeerOutdatedEvent(a));
		peers.eventOccurred(new PendingContactStateChangedEvent(a,
				PendingContactState.CONNECTING));
		assertTrue(peers.contains(a));
		peers.eventOccurred(new PendingContactStateChangedEvent(a,
				PendingContactState.ADDING_CONTACT));
		assertFalse(peers.contains(a));
	}
}
