package com.professor.zerion.android.homelist;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

@NotNullByDefault
public final class HomeNameFilter {

	private HomeNameFilter() {
	}

	public static String normalise(@Nullable String query) {
		return query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
	}

	static boolean matches(String name, String normalised) {
		return name.toLowerCase(Locale.ROOT).contains(normalised);
	}

	public static List<HomeItem> apply(List<? extends HomeItem> items,
			@Nullable String query) {
		String wanted = normalise(query);
		List<HomeItem> kept = new ArrayList<>();
		if (wanted.isEmpty()) {
			kept.addAll(items);
			return kept;
		}
		HomeSection section = null;
		for (HomeItem item : items) {
			if (item instanceof HomeSection) {
				section = (HomeSection) item;
			} else if (item instanceof HomeRow) {
				if (!matches(((HomeRow) item).getName(), wanted)) continue;
				if (section != null) kept.add(section);
				section = null;
				kept.add(item);
			} else if (item instanceof HomeInvite) {
				if (matches(((HomeInvite) item).getName(), wanted)) {
					kept.add(item);
				}
			}
		}
		return kept;
	}
}
