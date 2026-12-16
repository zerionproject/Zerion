package com.professor.zerion.android.grouptr;

import com.professor.zerion.android.util.SenderText;
import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.app.api.grouptr.GroupTrIncognitoNames;
import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.GroupTrPost;
import org.zerionproject.core.api.contact.ContactId;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
final class GroupTrSenderLabel {

	interface DayFormatter {
		String day(long time);
	}

	private GroupTrSenderLabel() {
	}

	static String label(@Nullable String known, @Nullable String chosen,
			String chosenFormat, String unverifiedFormat) {
		String alias = SenderText.name(chosen);
		String shown = SenderText.name(known);
		if (!shown.isEmpty()) {
			return alias.isEmpty() || alias.equals(shown) ? shown
					: String.format(Locale.ROOT, chosenFormat, shown, alias);
		}
		return String.format(Locale.ROOT, unverifiedFormat,
				alias.isEmpty() ? "?" : alias);
	}

	static String label(@Nullable String known, @Nullable String chosen,
			String chosenFormat, String unverifiedFormat,
			String incognitoFormat) {
		String shown = SenderText.name(known);
		if (GroupTrIncognitoNames.isIncognitoName(shown)) {
			return String.format(Locale.ROOT, incognitoFormat, shown);
		}
		return label(known, chosen, chosenFormat, unverifiedFormat);
	}

	static Set<String> joinedIncognito(List<GroupTrMember> members) {
		Set<String> out = new HashSet<>();
		for (GroupTrMember m : members) {
			if (GroupTrIncognitoNames.isIncognitoName(
					SenderText.name(m.getName()))) {
				out.add(hex(m.getPubKey()));
			}
		}
		return out;
	}

	static Set<ContactId> joinedByName(@Nullable Map<String, ContactId> bound,
			List<GroupTrMember> members) {
		Set<ContactId> out = new HashSet<>();
		if (bound == null) return out;
		Set<String> incognito = joinedIncognito(members);
		for (Map.Entry<String, ContactId> e : bound.entrySet()) {
			if (!incognito.contains(e.getKey())) out.add(e.getValue());
		}
		return out;
	}

	static void putContactName(Map<String, String> names,
			Set<String> incognito, String key, String name) {
		if (!incognito.contains(key)) names.put(key, name);
	}

	static String initial(@Nullable String known, @Nullable String chosen) {
		String shown = SenderText.name(known);
		if (shown.isEmpty()) shown = SenderText.name(chosen);
		if (shown.isEmpty()) return "?";
		return new String(Character.toChars(shown.codePointAt(0)))
				.toUpperCase(Locale.getDefault());
	}

	static Map<String, Long> firstPosts(List<GroupTrPost> posts) {
		Map<String, Long> first = new HashMap<>();
		for (GroupTrPost p : posts) {
			String key = hex(p.getSenderPubKey());
			Long seen = first.get(key);
			if (seen == null || p.getShownTime() < seen) {
				first.put(key, p.getShownTime());
			}
		}
		return first;
	}

	static Map<String, String> tellApart(Map<String, String> names,
			List<GroupTrMember> members, Map<String, Long> firstPosts,
			String joinedFormat, String firstWroteFormat,
			DayFormatter days) {
		Set<String> seen = new HashSet<>();
		Set<String> shared = new HashSet<>();
		for (GroupTrMember m : members) {
			String name = names.get(hex(m.getPubKey()));
			if (name != null && !seen.add(name)) shared.add(name);
		}
		Map<String, String> out = new HashMap<>(names);
		for (GroupTrMember m : members) {
			String key = hex(m.getPubKey());
			String name = names.get(key);
			if (name == null || !shared.contains(name)) continue;
			Long wrote = firstPosts.get(key);
			if (m.getJoinedAt() > 0L) {
				out.put(key, String.format(Locale.ROOT, joinedFormat, name,
						days.day(m.getJoinedAt())));
			} else if (wrote != null) {
				out.put(key, String.format(Locale.ROOT, firstWroteFormat,
						name, days.day(wrote)));
			}
		}
		return out;
	}

	private static String hex(byte[] key) {
		return org.zerionproject.core.util.StringUtils.toHexString(key);
	}
}
