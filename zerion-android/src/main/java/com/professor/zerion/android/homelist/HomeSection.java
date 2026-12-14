package com.professor.zerion.android.homelist;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.concurrent.Immutable;

@Immutable
@NotNullByDefault
public final class HomeSection extends HomeItem {

	private final String title;

	public HomeSection(String key, String title) {
		super(key);
		this.title = title;
	}

	public String getTitle() {
		return title;
	}

	@Override
	int getViewType() {
		return TYPE_SECTION;
	}

	@Override
	boolean showsTheSameAs(HomeItem other) {
		return other instanceof HomeSection
				&& getKey().equals(other.getKey())
				&& title.equals(((HomeSection) other).title);
	}
}
