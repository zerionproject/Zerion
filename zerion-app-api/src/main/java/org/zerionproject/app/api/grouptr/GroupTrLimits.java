package org.zerionproject.app.api.grouptr;

import org.briarproject.nullsafety.NotNullByDefault;

import static org.zerionproject.core.util.StringUtils.truncateUtf8;
import static org.zerionproject.core.util.StringUtils.utf8IsTooLong;

@NotNullByDefault
public final class GroupTrLimits {

	public static final int MAX_GROUP_NAME_LENGTH = 100;
	public static final int MAX_MEMBER_NAME_LENGTH = 256;

	private GroupTrLimits() {
	}

	public static boolean groupNameFits(String name) {
		return !utf8IsTooLong(name, MAX_GROUP_NAME_LENGTH);
	}

	public static boolean memberNameFits(String name) {
		return !utf8IsTooLong(name, MAX_MEMBER_NAME_LENGTH);
	}

	public static String fittedMemberName(String name) {
		return truncateUtf8(name, MAX_MEMBER_NAME_LENGTH);
	}
}
