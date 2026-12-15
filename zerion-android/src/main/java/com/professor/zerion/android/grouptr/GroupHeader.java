package com.professor.zerion.android.grouptr;

import android.content.res.Resources;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.util.StringUtils;

@NotNullByDefault
final class GroupHeader {

	private GroupHeader() {
	}

	static String avatarKey(byte[] groupId) {
		return "group:" + StringUtils.toHexString(groupId);
	}

	static String initial(String name) {
		String trimmed = name.trim();
		if (trimmed.isEmpty()) return "?";
		return new String(Character.toChars(trimmed.codePointAt(0)))
				.toUpperCase(java.util.Locale.getDefault());
	}

	static String membersButtonLabel(Resources res, int members) {
		int n = Math.max(0, members);
		return res.getQuantityString(R.plurals.gh_members_button, n, n);
	}
}
