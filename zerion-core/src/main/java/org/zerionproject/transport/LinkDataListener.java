package org.zerionproject.transport;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public interface LinkDataListener {

	LinkDataListener NONE = contactId -> {
	};

	void dataMoved(int contactId);
}
