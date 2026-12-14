package com.professor.zerion.android.contact.request;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.contact.PendingContactId;
import org.zerionproject.core.api.contact.PendingContactState;
import org.zerionproject.core.api.contact.event.PendingContactPeerOutdatedEvent;
import org.zerionproject.core.api.contact.event.PendingContactRemovedEvent;
import org.zerionproject.core.api.contact.event.PendingContactStateChangedEvent;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
@NotNullByDefault
public class OutdatedPeers implements EventListener {

	private final Set<PendingContactId> outdated =
			ConcurrentHashMap.newKeySet();

	@Inject
	public OutdatedPeers(EventBus eventBus) {
		eventBus.addListener(this);
	}

	public boolean contains(PendingContactId id) {
		return outdated.contains(id);
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof PendingContactPeerOutdatedEvent) {
			outdated.add(((PendingContactPeerOutdatedEvent) e).getId());
		} else if (e instanceof PendingContactRemovedEvent) {
			outdated.remove(((PendingContactRemovedEvent) e).getId());
		} else if (e instanceof PendingContactStateChangedEvent) {
			PendingContactStateChangedEvent s =
					(PendingContactStateChangedEvent) e;
			if (s.getPendingContactState()
					== PendingContactState.ADDING_CONTACT) {
				outdated.remove(s.getId());
			}
		}
	}
}
