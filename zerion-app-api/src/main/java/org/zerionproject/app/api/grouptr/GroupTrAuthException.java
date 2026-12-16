package org.zerionproject.app.api.grouptr;

import org.zerionproject.core.api.db.DbException;
import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public class GroupTrAuthException extends DbException {

	public enum Reason {
		NOT_CREATOR,
		CANNOT_REMOVE_CREATOR,
		CANNOT_LEAVE_AS_CREATOR,
		GROUP_DISSOLVED,
		GROUP_NOT_FOUND,
		CONTACT_NOT_FOUND,
		EPOCH_OVERFLOW,
		NOT_A_MEMBER,
		INVITE_EXPIRED,
		INVALID_TIMER,
		MEMBER_INVITES_UNAVAILABLE,
		GROUP_FULL,
		INCOGNITO_NOT_SUPPORTED,
		INCOGNITO_NAME_FIXED,
		CONTACT_MUST_UPDATE,
		POST_TOO_LARGE,
		ADMIN_REQUEST_UNAVAILABLE,
		ADMIN_REQUEST_PENDING,
		ADMIN_REQUEST_LIMIT,
		NAME_TOO_LONG,
		NAME_LOOKS_INCOGNITO
	}

	private final Reason reason;

	public GroupTrAuthException(Reason reason) {
		super();
		this.reason = reason;
	}

	public Reason getReason() {
		return reason;
	}
}
