package com.professor.zerion.android.flightdeck;

import com.professor.zerion.android.contact.PinnedContactManager;

import org.zerionproject.core.api.connection.LinkKeeping;
import org.zerionproject.core.api.contact.ContactId;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.inject.Inject;
import javax.inject.Provider;
import javax.inject.Singleton;

@Singleton
@NotNullByDefault
public class FavouriteLinks implements LinkKeeping.Favourites {

	private final Provider<PinnedContactManager> pins;

	@Inject
	FavouriteLinks(LinkKeeping keeping, Provider<PinnedContactManager> pins) {
		this.pins = pins;
		keeping.setFavourites(this);
	}

	@Override
	public boolean isFavourite(ContactId contactId) {
		return pins.get().isPinned(contactId);
	}
}
