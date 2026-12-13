package org.zerionproject.app.api.grouptr;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public enum AdminRequestAvailability {
	ALLOWED,
	NOT_GRANTED,
	OWNER_NOT_A_CONTACT,
	OWNER_ON_OLDER_VERSION,
	UNAVAILABLE
}
