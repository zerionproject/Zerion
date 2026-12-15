package org.zerionproject.core.api.connection;

import org.zerionproject.core.api.contact.ContactId;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
public interface LinkKeeping {

	interface Favourites {

		boolean isFavourite(ContactId contactId);
	}

	interface Busy {

		boolean isBusy();
	}

	void setFavourites(@Nullable Favourites favourites);

	void setBusy(@Nullable Busy busy);
}
