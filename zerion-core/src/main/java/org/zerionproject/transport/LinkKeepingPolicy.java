package org.zerionproject.transport;

import org.zerionproject.core.api.connection.LinkKeeping;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.NoSuchContactException;
import org.zerionproject.core.api.settings.Settings;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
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
	static final long PENDING_RECHECK_JITTER_MS = 30_000L;

	interface PendingCheck {

		boolean hasPending(int contactId) throws DbException;
	}

	private final PendingCheck pendingCheck;
	private final Map<Integer, Long> pendingUntil = new ConcurrentHashMap<>();
	private final Map<Integer, Long> clearUntil = new ConcurrentHashMap<>();
	private volatile int mode = DEFAULT_PREF_TOR_KEEP_LINKS;
	private volatile long modeChangedAt = 0;
	@Nullable
	private volatile Favourites favourites;
	@Nullable
	private volatile Busy busy;
	volatile LongSupplier clock = () -> System.nanoTime() / 1_000_000L;
	volatile LongSupplier jitter = () -> ThreadLocalRandom.current()
			.nextLong(PENDING_RECHECK_JITTER_MS + 1);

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

	@Override
	public void setBusy(@Nullable Busy busy) {
		this.busy = busy;
	}

	public boolean setMode(int mode) {
		int valid = validMode(mode);
		synchronized (this) {
			if (this.mode == valid) return false;
			modeChangedAt = clock.getAsLong();
			this.mode = valid;
			return true;
		}
	}

	public int getMode() {
		return mode;
	}

	public long getModeChangedAt() {
		return modeChangedAt;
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

	public boolean mayClose(int contactId) {
		return mayClose(contactId, mode);
	}

	public boolean mayClose(int contactId, int m) {
		if (m == KEEP_LINKS_EVERYONE || mode != m) return false;
		if (m == KEEP_LINKS_FAVOURITES && isFavourite(contactId)) return false;
		if (isBusy()) return false;
		long now = clock.getAsLong();
		Long until = pendingUntil.get(contactId);
		if (until != null && now < until) return false;
		boolean pending;
		try {
			pending = pendingCheck.hasPending(contactId);
		} catch (DbException | RuntimeException e) {
			return false;
		}
		if (pending) {
			clearUntil.remove(contactId);
			pendingUntil.put(contactId, now + recheckMs());
			return false;
		}
		return mode == m;
	}

	public boolean whileModeIs(int expected, Runnable action) {
		synchronized (this) {
			if (expected == KEEP_LINKS_EVERYONE || mode != expected) {
				return false;
			}
			action.run();
			return true;
		}
	}

	public boolean refreshPending(int contactId) {
		boolean pending;
		try {
			pending = pendingCheck.hasPending(contactId);
		} catch (NoSuchContactException e) {
			forget(contactId);
			return false;
		} catch (DbException | RuntimeException e) {
			pending = true;
		}
		if (pending) notePending(contactId);
		return pending;
	}

	public boolean isBusy() {
		Busy b = busy;
		if (b == null) return false;
		try {
			return b.isBusy();
		} catch (RuntimeException e) {
			return true;
		}
	}

	public void notePending(int contactId) {
		clearUntil.remove(contactId);
		pendingUntil.put(contactId, clock.getAsLong() + recheckMs());
	}

	public void forget(int contactId) {
		pendingUntil.remove(contactId);
		clearUntil.remove(contactId);
	}

	public void clear() {
		pendingUntil.clear();
		clearUntil.clear();
	}

	private long recheckMs() {
		return PENDING_RECHECK_MS + jitter.getAsLong();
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
		} catch (NoSuchContactException e) {
			forget(contactId);
			return false;
		} catch (DbException | RuntimeException e) {
			pending = true;
		}
		if (pending) {
			clearUntil.remove(contactId);
			pendingUntil.put(contactId, now + recheckMs());
		} else {
			if (until != null) pendingUntil.remove(contactId, until);
			clearUntil.put(contactId, now + recheckMs());
		}
		return pending;
	}
}
