package org.zerionproject.app.api.grouptr;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public interface GroupTrPermissions {

	long MEMBERS_MAY_INVITE = 1L;

	long GRANT_MAY_ADD_MEMBERS = 1L;

	long GRANT_MAY_REMOVE_MEMBERS = 2L;

	long GRANT_MAY_SET_TIMER = 4L;

	long GRANT_ADMIN = GRANT_MAY_ADD_MEMBERS
			| GRANT_MAY_REMOVE_MEMBERS | GRANT_MAY_SET_TIMER;
}
