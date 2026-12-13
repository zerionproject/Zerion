package org.zerionproject.core.account;

import org.briarproject.nullsafety.NotNullByDefault;

import java.security.SecureRandom;

import javax.annotation.Nullable;

@NotNullByDefault
final class FillerMark {

	static final String LEAD = "\u0001\u0002\u0001";
	static final int MAX_TAIL = 15;

	private static final String TAIL_ALPHABET = "abcdefghijklmnopqrstuvwxyz";

	private FillerMark() {
	}

	static boolean startsLikeAMark(@Nullable String value) {
		return value != null && value.startsWith(LEAD);
	}

	static boolean isMark(@Nullable String value) {
		if (value == null || !value.startsWith(LEAD)) return false;
		int tail = value.length() - LEAD.length();
		if (tail > MAX_TAIL) return false;
		for (int i = LEAD.length(); i < value.length(); i++) {
			char c = value.charAt(i);
			if (c < 'a' || c > 'z') return false;
		}
		return true;
	}

	static String withoutLeadingControls(String value) {
		int start = 0;
		while (start < value.length()
				&& Character.isISOControl(value.charAt(start))) {
			start++;
		}
		return value.substring(start);
	}

	static String create(SecureRandom random) {
		int tail = random.nextInt(MAX_TAIL + 1);
		StringBuilder sb = new StringBuilder(LEAD.length() + tail);
		sb.append(LEAD);
		for (int i = 0; i < tail; i++) {
			sb.append(TAIL_ALPHABET.charAt(
					random.nextInt(TAIL_ALPHABET.length())));
		}
		return sb.toString();
	}
}
