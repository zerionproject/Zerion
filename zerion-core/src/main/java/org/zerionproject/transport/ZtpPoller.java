package org.zerionproject.transport;

import org.zerionproject.core.api.Cancellable;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.contact.event.ContactAddedEvent;
import org.zerionproject.core.api.contact.event.ContactRemovedEvent;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.network.event.NetworkStatusEvent;
import org.zerionproject.core.api.plugin.event.ContactConnectedEvent;
import org.zerionproject.core.api.plugin.event.ContactDisconnectedEvent;
import org.zerionproject.core.api.properties.TransportProperties;
import org.zerionproject.core.api.properties.TransportPropertyManager;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.event.GroupVisibilityUpdatedEvent;
import org.zerionproject.core.api.sync.event.MessageSharedEvent;
import org.zerionproject.core.api.sync.event.MessageToAckEvent;
import org.zerionproject.core.api.system.TaskScheduler;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;
import javax.annotation.concurrent.ThreadSafe;

import static java.lang.Boolean.TRUE;
import static java.util.concurrent.TimeUnit.MILLISECONDS;

@ThreadSafe
@NotNullByDefault
public class ZtpPoller implements EventListener {

	private static final long REPOLL_INTERVAL_MS = 5_000L;
	static final long NOT_ATTEMPTED_WAIT_MS = 30_000L;
	static final long MIN_BACKOFF_MS = 5_000L;
	static final long MAX_BACKOFF_MS = 60_000L;
	static final long MIN_CONNECTED_MS = 10_000L;
	private static final int FAST_DIAL_BURST = 3;
	private static final long MIN_RESTART_BACKOFF_MS = 60_000L;
	private static final long MAX_RESTART_BACKOFF_MS = 10 * 60_000L;
	static final int REFRESH_AFTER_FAILURES = 2;
	static final long MIN_REFRESH_INTERVAL_MS = 2 * 60_000L;
	static final long LONG_OFFLINE_MS = 30 * 60_000L;
	static final long QUIET_OFFLINE_MS = 5 * 60_000L;
	static final int REFRESHES_PER_DROP = 2;
	static final long SECOND_REFRESH_AFTER_MS = 2 * 60_000L;
	static final long ARRIVAL_REFRESH_DELAY_MS = 60_000L;
	static final long ARRIVAL_REFRESH_JITTER_MS = 60_000L;
	static final long REACH_OUT_DELAY_MS = 15_000L;
	static final long REACH_OUT_WINDOW_MS = 10 * 60_000L;
	static final long SLOW_REACH_OUT_MS = 5 * 60_000L;
	static final long REACH_OUT_JITTER_MS = 5_000L;
	static final long SLOW_REACH_OUT_JITTER_MS = 60_000L;

	private final Executor ioExecutor;
	private final TaskScheduler taskScheduler;
	private final ContactManager contactManager;
	private final TransportPropertyManager transportPropertyManager;
	private final EventBus eventBus;
	private final OverlayTransport transport;

	private final Set<Integer> connecting = ConcurrentHashMap.newKeySet();
	private final Map<Integer, Long> nextDialAt = new ConcurrentHashMap<>();
	private final Map<Integer, Integer> failStreak = new ConcurrentHashMap<>();
	private final Map<Integer, Long> lastConnectedAt = new ConcurrentHashMap<>();
	private final Map<Integer, Long> addedAt = new ConcurrentHashMap<>();
	private final Map<Integer, DropRefresh> refreshOwed =
			new ConcurrentHashMap<>();
	private final Map<Integer, ReachOut> reachOuts = new ConcurrentHashMap<>();
	private final Map<Integer, Long> slowReachOutAt = new ConcurrentHashMap<>();
	private final Map<Integer, Long> connectedSince = new ConcurrentHashMap<>();
	private final Set<Integer> quietWaited = ConcurrentHashMap.newKeySet();
	private final Set<Integer> reachQueued = ConcurrentHashMap.newKeySet();
	private final Set<Integer> checkQueued = ConcurrentHashMap.newKeySet();
	private volatile long arrivedFrom = 0;
	private volatile long arrivedUntil = 0;
	private volatile boolean arrivedRefreshed = false;
	private volatile long startedAt = 0;
	private volatile java.util.function.IntPredicate connected = c -> false;
	private volatile java.util.function.BooleanSupplier quiet = () -> false;
	private volatile long lastRefreshAt = 0;
	volatile java.util.function.LongSupplier clock =
			() -> System.nanoTime() / 1_000_000L;
	volatile java.util.function.LongSupplier wallClock =
			System::currentTimeMillis;
	private final AtomicLong backoffEpoch = new AtomicLong();
	private volatile long nextRestartAt = 0;
	private volatile long restartBackoffMs = MIN_RESTART_BACKOFF_MS;
	@Nullable
	private volatile Boolean lastReportedConnected = null;
	private final Random backoffJitter = new Random();
	private volatile boolean running = false;
	@Nullable
	private volatile Cancellable repollTask;
	@Nullable
	private volatile LinkKeepingPolicy keeping;
	@Nullable
	private volatile IdleLinkCloser idleLinks;
	@Nullable
	private final javax.inject.Provider<org.zerionproject.core.plugin.tor
			.B4OnionRotation> rotation;

	public ZtpPoller(Executor ioExecutor,
			TaskScheduler taskScheduler, ContactManager contactManager,
			TransportPropertyManager transportPropertyManager, EventBus eventBus,
			OverlayTransport transport) {
		this(ioExecutor, taskScheduler, contactManager,
				transportPropertyManager, eventBus, transport, null);
	}

	public ZtpPoller(Executor ioExecutor,
			TaskScheduler taskScheduler, ContactManager contactManager,
			TransportPropertyManager transportPropertyManager, EventBus eventBus,
			OverlayTransport transport,
			@Nullable javax.inject.Provider<org.zerionproject.core.plugin.tor
					.B4OnionRotation> rotation) {
		this.ioExecutor = ioExecutor;
		this.taskScheduler = taskScheduler;
		this.contactManager = contactManager;
		this.transportPropertyManager = transportPropertyManager;
		this.eventBus = eventBus;
		this.transport = transport;
		this.rotation = rotation;
	}

	public void start() {
		running = true;
		startedAt = clock.getAsLong();
		eventBus.addListener(this);
		scheduleRepoll();
	}

	public void stop() {
		running = false;
		eventBus.removeListener(this);
		Cancellable c = repollTask;
		if (c != null) c.cancel();
		LinkKeepingPolicy k = keeping;
		if (k != null) k.clear();
	}

	public void setLinkKeeping(@Nullable LinkKeepingPolicy keeping) {
		this.keeping = keeping;
	}

	public void setIdleLinks(@Nullable IdleLinkCloser idleLinks) {
		this.idleLinks = idleLinks;
	}

	public void setLinkKeepingMode(int mode) {
		LinkKeepingPolicy k = keeping;
		if (k != null && k.setMode(mode)) pollNow();
	}

	private boolean keeps(Contact c) {
		LinkKeepingPolicy k = keeping;
		return k == null || k.keeps(c.getId().getInt());
	}

	private void notePending(int contactId) {
		LinkKeepingPolicy k = keeping;
		if (k == null || k.keepsEveryone()) return;
		k.notePending(contactId);
		if (connected.test(contactId) || reachingOut(contactId)) return;
		if (!reachQueued.add(contactId)) return;
		ioExecutor.execute(() -> {
			try {
				reachFor(contactId, false);
			} finally {
				reachQueued.remove(contactId);
			}
		});
	}

	private boolean reachingOut(int contactId) {
		ReachOut r = reachOuts.get(contactId);
		return r != null && clock.getAsLong() < r.until;
	}

	private void reachFor(int contactId, boolean dial) {
		if (!running) return;
		Contact c;
		try {
			c = contactManager.getContact(new ContactId(contactId));
		} catch (DbException | RuntimeException e) {
			return;
		}
		if (connected.test(contactId)) return;
		if (isDesignatedDialer(c)) {
			if (dial) connect(c, true);
			return;
		}
		long now = clock.getAsLong();
		ReachOut r = reachOuts.get(contactId);
		if (r == null || now >= r.until) reachOut(contactId, now);
	}

	private void sharedAgain(GroupVisibilityUpdatedEvent e) {
		if (e.getVisibility() != Group.Visibility.SHARED) return;
		LinkKeepingPolicy k = keeping;
		if (k == null || k.keepsEveryone()) return;
		for (ContactId c : e.getAffectedContacts()) {
			int id = c.getInt();
			if (connected.test(id)) continue;
			if (!checkQueued.add(id)) continue;
			ioExecutor.execute(() -> {
				try {
					if (running && k.refreshPending(id)) reachFor(id, true);
				} finally {
					checkQueued.remove(id);
				}
			});
		}
	}

	private boolean closedIdle(int contactId) {
		IdleLinkCloser idle = idleLinks;
		return idle != null && idle.closedIdleRecently(contactId);
	}

	private void sweepIdleLinks() {
		IdleLinkCloser idle = idleLinks;
		if (idle == null) return;
		try {
			idle.sweep();
		} catch (RuntimeException e) {
		}
	}

	private void scheduleRepoll() {
		if (!running) return;
		repollTask = taskScheduler.schedule(this::pollAll, ioExecutor,
				REPOLL_INTERVAL_MS, MILLISECONDS);
	}

	public void setConnectedCheck(java.util.function.IntPredicate connected) {
		this.connected = connected;
	}

	private volatile java.util.function.IntPredicate stalled = c -> false;

	public void setQuietCheck(java.util.function.BooleanSupplier quiet) {
		this.quiet = quiet;
	}

	public void setStallCheck(java.util.function.IntPredicate stalled) {
		this.stalled = stalled;
	}

	public void dialNow(int contactId) {
		if (!running) return;
		Contact c;
		try {
			c = contactManager.getContact(new ContactId(contactId));
		} catch (DbException | RuntimeException e) {
			return;
		}
		connect(c, true, false, false, true);
	}

	public void dialFromEitherSide(int contactId) {
		connect(contactId, true, true);
	}

	public void dialOpenFromEitherSide(int contactId) {
		connect(contactId, true, true, true);
	}

	public void pollNow() {
		if (!running) return;
		ioExecutor.execute(() -> {
			if (!running) return;
			clearAllBackoff();
			nextRestartAt = 0;
			restartBackoffMs = MIN_RESTART_BACKOFF_MS;
			long now = clock.getAsLong();
			arrivedFrom = now + ARRIVAL_REFRESH_DELAY_MS + (long) (
					ARRIVAL_REFRESH_JITTER_MS * backoffJitter.nextDouble());
			arrivedUntil = now + REACH_OUT_WINDOW_MS;
			arrivedRefreshed = false;
			try {
				for (Contact c : contactManager.getContacts()) {
					if (!keeps(c)) continue;
					if (!isDesignatedDialer(c)) {
						reachOut(c.getId().getInt(), now);
					}
					connect(c, false);
				}
			} catch (DbException e) {
			}
		});
	}

	public ZtpDialDiagnostics diagnostics(int contactId) {
		Long next = nextDialAt.get(contactId);
		return new ZtpDialDiagnostics(connecting.contains(contactId),
				next == null ? 0L
						: wallClock.getAsLong() + next - clock.getAsLong());
	}

	private void pollAll() {
		if (!running) return;
		if (!quietWaited.isEmpty() && !quiet.getAsBoolean()) {
			for (Integer contactId : quietWaited) nextDialAt.remove(contactId);
			quietWaited.clear();
		}
		if (transport.isNetworkDegraded()) {
			long now = clock.getAsLong();
			if (now >= nextRestartAt) {
				nextRestartAt = now + restartBackoffMs;
				restartBackoffMs =
						Math.min(restartBackoffMs * 2, MAX_RESTART_BACKOFF_MS);
				transport.restartNetwork();
			}
		}
		try {
			for (Contact c : contactManager.getContacts()) {
				if (!keeps(c)) continue;
				connect(c, false);
				reachOutIfDue(c);
			}
		} catch (DbException e) {
		}
		sweepIdleLinks();
		scheduleRepoll();
	}

	private static final class DropRefresh {
		private int done = 0;
		private long lastAt = 0;
	}

	private static final class ReachOut {
		private final long from;
		private final long until;

		private ReachOut(long from, long until) {
			this.from = from;
			this.until = until;
		}
	}

	private void reachOut(int contactId, long now) {
		slowReachOutAt.remove(contactId);
		long jitter = (long) (REACH_OUT_JITTER_MS * backoffJitter.nextDouble());
		reachOuts.put(contactId, new ReachOut(now + REACH_OUT_DELAY_MS + jitter,
				now + REACH_OUT_WINDOW_MS));
	}

	private long nextSlowReachOut(long now) {
		return now + SLOW_REACH_OUT_MS
				+ (long) (SLOW_REACH_OUT_JITTER_MS * backoffJitter.nextDouble());
	}

	private void endReachOut(int contactId) {
		reachOuts.remove(contactId);
		slowReachOutAt.remove(contactId);
	}

	private void reachOutIfDue(Contact c) {
		if (isDesignatedDialer(c)) return;
		int contactId = c.getId().getInt();
		ReachOut r = reachOuts.get(contactId);
		if (connected.test(contactId)) {
			if (r != null) reachOuts.remove(contactId, r);
			slowReachOutAt.remove(contactId);
			return;
		}
		long now = clock.getAsLong();
		if (r != null && now < r.until) {
			if (now >= r.from) connect(c, false, true, false);
			return;
		}
		if (r != null) reachOuts.remove(contactId, r);
		Long next = slowReachOutAt.putIfAbsent(contactId, nextSlowReachOut(now));
		if (next == null || now < next) return;
		slowReachOutAt.put(contactId, nextSlowReachOut(now));
		connect(c, true, true, false);
	}

	private boolean recordConnectivity(boolean connected) {
		Boolean previous = lastReportedConnected;
		lastReportedConnected = connected;
		return previous == null || previous != connected;
	}

	private void clearAllBackoff() {
		backoffEpoch.incrementAndGet();
		nextDialAt.clear();
		failStreak.clear();
	}

	private void connect(int contactId, boolean urgent) {
		connect(contactId, urgent, false);
	}

	private void connect(int contactId, boolean urgent, boolean eitherSide) {
		connect(contactId, urgent, eitherSide, false);
	}

	private void connect(int contactId, boolean urgent, boolean eitherSide,
			boolean open) {
		if (!running) return;
		Contact c;
		try {
			c = contactManager.getContact(new ContactId(contactId));
		} catch (DbException | RuntimeException e) {
			return;
		}
		connect(c, urgent, eitherSide, open);
	}

	private void connect(Contact contact, boolean urgent) {
		connect(contact, urgent, false, false);
	}

	private void connect(Contact contact, boolean urgent, boolean eitherSide,
			boolean open) {
		connect(contact, urgent, eitherSide, open, false);
	}

	private void connect(Contact contact, boolean urgent, boolean eitherSide,
			boolean open, boolean whileConnected) {
		if (!running) return;
		int contactId = contact.getId().getInt();
		if (!eitherSide && !isDesignatedDialer(contact)) return;
		if (!eitherSide && !whileConnected && connected.test(contactId)) {
			return;
		}
		if (!urgent) {
			Long next = nextDialAt.get(contactId);
			if (next != null && clock.getAsLong() < next) {
				return;
			}
		}
		if (connecting.contains(contactId)) return;
		long epoch = backoffEpoch.get();
		ioExecutor.execute(() -> {
			if (!running) return;
			if (!connecting.add(contactId)) return;
			boolean dialed = false;
			boolean wasQuiet = false;
			OverlayTransport.DialResult result =
					OverlayTransport.DialResult.NOT_CONNECTED;
			String address = null;
			try {
				address = getPeerAddress(contactId, open);
				if (address == null) return;
				dialed = true;
				boolean fast = failStreak.getOrDefault(contactId, 0)
						< FAST_DIAL_BURST;
				wasQuiet = quiet.getAsBoolean();
				result = transport.dial(contactId, address, fast, open);
			} catch (Exception e) {
			} finally {
				connecting.remove(contactId);
				if (dialed && result.isAttempted()) {
					recordDialOutcome(contactId, result.getSessionMs(), epoch,
							wasQuiet);
					reportPendingOnionOutcome(contact.getId(), address,
							result.isAuthenticated());
				} else if (dialed) {
					waitAfterDialNotMade(contactId, epoch);
				}
			}
		});
	}

	private void waitAfterDialNotMade(int contactId, long epoch) {
		if (backoffEpoch.get() != epoch) return;
		nextDialAt.put(contactId, clock.getAsLong() + NOT_ATTEMPTED_WAIT_MS);
	}

	private void reportPendingOnionOutcome(ContactId cid,
			@Nullable String address, boolean connected) {
		javax.inject.Provider<org.zerionproject.core.plugin.tor
				.B4OnionRotation> r = rotation;
		if (r == null || address == null) return;
		try {
			org.zerionproject.core.plugin.tor.B4OnionRotation b4 = r.get();
			String pending = b4.getPendingOnionForContact(cid);
			if (pending == null) return;
			if (pending.equals(address)) {
				if (connected) b4.onSuccessfulConnect(cid, address);
				else b4.onPendingDialFailed(cid);
			} else if (!connected) {
				b4.onFallbackDialFailed(cid);
			}
		} catch (DbException | RuntimeException ignored) {
		}
	}

	private void recordDialOutcome(int contactId, long sessionMs, long epoch,
			boolean wasQuiet) {
		boolean connected = sessionMs >= MIN_CONNECTED_MS
				&& !stalled.test(contactId);
		long now = clock.getAsLong();
		if (connected) {
			failStreak.remove(contactId);
			nextDialAt.remove(contactId);
			quietWaited.remove(contactId);
			lastConnectedAt.put(contactId, now);
			if (!closedIdle(contactId)) {
				refreshOwed.put(contactId, new DropRefresh());
			}
		} else if (backoffEpoch.get() == epoch) {
			int streak = failStreak.merge(contactId, 1, Integer::sum);
			if (streak >= REFRESH_AFTER_FAILURES
					&& refreshPeerDescriptors(contactId, now)) {
				nextDialAt.remove(contactId);
				return;
			}
			boolean quietOffline = isQuietOffline(contactId, now, wasQuiet);
			boolean slow = isLongOffline(contactId, now) || quietOffline;
			if (quietOffline) quietWaited.add(contactId);
			nextDialAt.put(contactId,
					now + (slow ? slowWait() : backoff(streak)));
		}
	}

	private long backoff(int streak) {
		long shift = Math.min(streak - 1, 6);
		long backoff = Math.min(MIN_BACKOFF_MS << shift, MAX_BACKOFF_MS);
		return backoff + (long) (backoff * 0.2 * backoffJitter.nextDouble());
	}

	private long slowWait() {
		return SLOW_REACH_OUT_MS
				+ (long) (SLOW_REACH_OUT_JITTER_MS * backoffJitter.nextDouble());
	}

	private boolean isLongOffline(int contactId, long now) {
		return now - lastSeen(contactId) >= LONG_OFFLINE_MS;
	}

	private boolean isQuietOffline(int contactId, long now,
			boolean wasQuiet) {
		return wasQuiet && now - lastSeen(contactId) >= QUIET_OFFLINE_MS;
	}

	private long lastSeen(int contactId) {
		Long last = lastConnectedAt.get(contactId);
		if (last == null) last = addedAt.get(contactId);
		return last == null ? startedAt : last;
	}

	private boolean refreshPeerDescriptors(int contactId, long now) {
		boolean arrived = !lastConnectedAt.containsKey(contactId)
				&& now >= arrivedFrom && now < arrivedUntil
				&& !arrivedRefreshed;
		synchronized (this) {
			DropRefresh drop = refreshOwed.get(contactId);
			boolean owed = drop != null && (drop.done == 0
					|| now - drop.lastAt >= SECOND_REFRESH_AFTER_MS);
			if (!owed && !arrived) return false;
			if (now - lastRefreshAt < MIN_REFRESH_INTERVAL_MS) return false;
			lastRefreshAt = now;
			if (owed) {
				drop.done++;
				drop.lastAt = now;
				if (drop.done >= REFRESHES_PER_DROP) {
					refreshOwed.remove(contactId, drop);
				}
			} else {
				arrivedRefreshed = true;
			}
		}
		transport.refreshPeerDescriptors();
		return true;
	}

	private void contactDisconnected(int contactId) {
		if (!running) return;
		long now = clock.getAsLong();
		lastConnectedAt.put(contactId, now);
		Long since = connectedSince.remove(contactId);
		if (since != null && now - since < MIN_CONNECTED_MS) return;
		if (stalled.test(contactId)) return;
		LinkKeepingPolicy k = keeping;
		if (k != null && !k.keepsEveryone()) {
			failStreak.remove(contactId);
			nextDialAt.remove(contactId);
			if (!closedIdle(contactId)) {
				refreshOwed.put(contactId, new DropRefresh());
			}
			ioExecutor.execute(() -> redialIfKept(k, contactId, now));
			return;
		}
		Contact c;
		try {
			c = contactManager.getContact(new ContactId(contactId));
		} catch (DbException | RuntimeException e) {
			return;
		}
		failStreak.remove(contactId);
		nextDialAt.remove(contactId);
		refreshOwed.put(contactId, new DropRefresh());
		if (isDesignatedDialer(c)) connect(c, true, false, false);
		else reachOut(contactId, now);
	}

	private void redialIfKept(LinkKeepingPolicy k, int contactId, long now) {
		if (!running || !k.keeps(contactId)) return;
		Contact c;
		try {
			c = contactManager.getContact(new ContactId(contactId));
		} catch (DbException | RuntimeException e) {
			return;
		}
		if (isDesignatedDialer(c)) connect(c, true, false, false);
		else reachOut(contactId, now);
	}

	private void forget(int contactId) {
		quietWaited.remove(contactId);
		nextDialAt.remove(contactId);
		failStreak.remove(contactId);
		lastConnectedAt.remove(contactId);
		addedAt.remove(contactId);
		refreshOwed.remove(contactId);
		reachOuts.remove(contactId);
		slowReachOutAt.remove(contactId);
		connectedSince.remove(contactId);
		LinkKeepingPolicy k = keeping;
		if (k != null) k.forget(contactId);
	}

	public static boolean isDesignatedDialer(Contact contact) {
		byte[] ours = contact.getLocalAuthorId().getBytes();
		byte[] theirs = contact.getAuthor().getId().getBytes();
		return org.zerionproject.core.api.Bytes.compare(ours, theirs) < 0;
	}

	@Nullable
	private String getPeerAddress(int contactId, boolean open) {
		try {
			ContactId c = new ContactId(contactId);
			TransportProperties props = open
					? transportPropertyManager.getOpenRemoteProperties(c,
							transport.getTransportId())
					: transportPropertyManager.getRemoteProperties(c,
							transport.getTransportId());
			String address = props.get(transport.getAddressPropertyKey());
			if (address == null || !transport.isValidAddress(address)) {
				return null;
			}
			return address;
		} catch (DbException e) {
			return null;
		}
	}

	@Override
	public void eventOccurred(Event e) {
		if (!running) return;
		if (e instanceof ContactAddedEvent) {
			int id = ((ContactAddedEvent) e).getContactId().getInt();
			addedAt.putIfAbsent(id, clock.getAsLong());
			notePending(id);
			connect(id, true);
		} else if (e instanceof ContactRemovedEvent) {
			forget(((ContactRemovedEvent) e).getContactId().getInt());
		} else if (e instanceof ContactConnectedEvent) {
			int id = ((ContactConnectedEvent) e).getContactId().getInt();
			long now = clock.getAsLong();
			connectedSince.put(id, now);
			lastConnectedAt.put(id, now);
			refreshOwed.remove(id);
			endReachOut(id);
		} else if (e instanceof ContactDisconnectedEvent) {
			contactDisconnected(
					((ContactDisconnectedEvent) e).getContactId().getInt());
		} else if (e instanceof MessageToAckEvent) {
			int id = ((MessageToAckEvent) e).getContactId().getInt();
			notePending(id);
			connect(id, true);
		} else if (e instanceof MessageSharedEvent) {
			Map<ContactId, Boolean> visibility =
					((MessageSharedEvent) e).getGroupVisibility();
			for (Map.Entry<ContactId, Boolean> entry : visibility.entrySet()) {
				if (entry.getValue() == TRUE) {
					notePending(entry.getKey().getInt());
					connect(entry.getKey().getInt(), true);
				}
			}
		} else if (e instanceof GroupVisibilityUpdatedEvent) {
			sharedAgain((GroupVisibilityUpdatedEvent) e);
		} else if (e instanceof NetworkStatusEvent) {
			boolean connected =
					((NetworkStatusEvent) e).getStatus().isConnected();
			if (connected && recordConnectivity(true)) clearAllBackoff();
			else if (!connected) recordConnectivity(false);
			ioExecutor.execute(() -> transport.setNetworkEnabled(connected));
		}
	}
}
