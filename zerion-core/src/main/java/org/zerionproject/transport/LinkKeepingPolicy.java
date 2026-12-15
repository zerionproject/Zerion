package org.zerionproject.transport;

import org.zerionproject.core.api.connection.LinkKeeping;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.settings.Settings;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;
import javax.annotation.concurrent.ThreadSafe;
import javax.inject.Inject;
import javax.inject.Singleton;

import static org.zerionproject.core.api.plugin.TorConstants.DEFAULT_PREF_TOR_KEEP_LINKS;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_EVERYONE;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_FAVOURITES;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_NO_ONE;
import static org.zerionproject.core.api.plugin.TorConstants.PREF_TOR_KEEP_LINKS;

@Singleton
@ThreadSafe
@NotNullByDefault
public class LinkKeepingPolicy implements LinkKeeping {

	static final long PENDING_RECHECK_MS = 60_000L;

	interface PendingCheck {

		boolean hasPending(int contactId) throws DbException;
	}

	private final PendingCheck pendingCheck;
	private final Map<Integer, Long> pendingUntil = new ConcurrentHashMap<>();
	private final Map<Integer, Long> clearUntil = new ConcurrentHashMap<>();
	private volatile int mode = DEFAULT_PREF_TOR_KEEP_LINKS;
	@Nullable
	private volatile Favourites favourites;
	volatile LongSupplier clock = () -> System.nanoTime() / 1_000_000L;

	@Inject
	public LinkKeepingPolicy(DatabaseComponent db) {
		this(contactId -> db.transactionWithResult(true, txn -> {
			ContactId c = new ContactId(contactId);
			return db.containsMessagesToSend(txn, c, Long.MAX_VALUE, true)
					|| db.containsAcksToSend(txn, c);
		}));
	}

	LinkKeepingPolicy(PendingCheck pendingCheck) {
		this.pendingCheck = pendingCheck;
	}

	static int modeOf(Settings settings) {
		return validMode(settings.getInt(PREF_TOR_KEEP_LINKS,
				DEFAULT_PREF_TOR_KEEP_LINKS));
	}

	static int validMode(int mode) {
		if (mode == KEEP_LINKS_FAVOURITES || mode == KEEP_LINKS_NO_ONE) {
			return mode;
		}
		return KEEP_LINKS_EVERYONE;
	}

	@Override
	public void setFavourites(@Nullable Favourites favourites) {
		this.favourites = favourites;
	}

	public void setMode(int mode) {
		this.mode = validMode(mode);
	}

	public int getMode() {
		return mode;
	}

	public boolean keepsEveryone() {
		return mode == KEEP_LINKS_EVERYONE;
	}

	public boolean keeps(int contactId) {
		int m = mode;
		if (m == KEEP_LINKS_EVERYONE) return true;
		if (m == KEEP_LINKS_FAVOURITES && isFavourite(contactId)) return true;
		return hasPending(contactId);
	}

	public void notePending(int contactId) {
		clearUntil.remove(contactId);
		pendingUntil.put(contactId, clock.getAsLong() + PENDING_RECHECK_MS);
	}

	public void forget(int contactId) {
		pendingUntil.remove(contactId);
		clearUntil.remove(contactId);
	}

	public void clear() {
		pendingUntil.clear();
		clearUntil.clear();
	}

	private boolean isFavourite(int contactId) {
		Favourites f = favourites;
		if (f == null) return true;
		try {
			return f.isFavourite(new ContactId(contactId));
		} catch (RuntimeException e) {
			return true;
		}
	}

	private boolean hasPending(int contactId) {
		long now = clock.getAsLong();
		Long until = pendingUntil.get(contactId);
		if (until != null && now < until) return true;
		Long clear = clearUntil.get(contactId);
		if (clear != null && now < clear) return false;
		boolean pending;
		try {
			pending = pendingCheck.hasPending(contactId);
		} catch (DbException | RuntimeException e) {
			pending = true;
		}
		if (pending) {
			clearUntil.remove(contactId);
			pendingUntil.put(contactId, now + PENDING_RECHECK_MS);
		} else {
			if (until != null) pendingUntil.remove(contactId, until);
			clearUntil.put(contactId, now + PENDING_RECHECK_MS);
		}
		return pending;
	}
}
