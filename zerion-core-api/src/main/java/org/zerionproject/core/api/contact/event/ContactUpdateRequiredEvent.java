package org.zerionproject.core.api.contact.event;

import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.event.Event;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.concurrent.Immutable;

@Immutable
@NotNullByDefault
public class ContactUpdateRequiredEvent extends Event {

	private final ContactId contactId;
	private final boolean updateRequired;

	public ContactUpdateRequiredEvent(ContactId contactId,
			boolean updateRequired) {
		this.contactId = contactId;
		this.updateRequired = updateRequired;
	}

	public ContactId getContactId() {
		return contactId;
	}

	public boolean isUpdateRequired() {
		return updateRequired;
	}
}
