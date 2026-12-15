package org.zerionproject.transport;

import org.zerionproject.core.api.connection.InterruptibleConnection;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import javax.annotation.concurrent.ThreadSafe;
import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
@ThreadSafe
@NotNullByDefault
public class IdleLinkCloser implements LinkDataListener {

	public static final long IDLE_CLOSE_MS = 3 * 60_000L;

	public static final class Link {

		private final int contactId;
		private final InterruptibleConnection connection;
		private final long openedAt;

		private Link(int contactId, InterruptibleConnection connection,
				long openedAt) {
			this.contactId = contactId;
			this.connection = connection;
			this.openedAt = openedAt;
		}
	}

	private final LinkKeepingPolicy policy;
	private final Set<Link> links = ConcurrentHashMap.newKeySet();
	private final Map<Integer, AtomicLong> lastData = new ConcurrentHashMap<>();
	volatile LongSupplier clock = () -> System.nanoTime() / 1_000_000L;

	@Inject
	public IdleLinkCloser(LinkKeepingPolicy policy) {
		this.policy = policy;
	}

	public LinkKeepingPolicy getPolicy() {
		return policy;
	}

	@Override
	public void dataMoved(int contactId) {
		AtomicLong last = lastData.get(contactId);
		if (last != null) last.set(clock.getAsLong());
	}

	public Link dialedLinkOpened(int contactId,
			InterruptibleConnection connection) {
		long now = clock.getAsLong();
		Link link = new Link(contactId, connection, now);
		lastData.computeIfAbsent(contactId, id -> new AtomicLong(now));
		links.add(link);
		return link;
	}

	public void dialedLinkClosed(Link link) {
		links.remove(link);
		for (Link other : links) {
			if (other.contactId == link.contactId) return;
		}
		lastData.remove(link.contactId);
	}

	public int openDialedLinks() {
		return links.size();
	}

	public void sweep() {
		if (links.isEmpty() || policy.keepsEveryone()) return;
		long now = clock.getAsLong();
		long modeChangedAt = policy.getModeChangedAt();
		for (Link link : links) {
			AtomicLong data = lastData.get(link.contactId);
			long last = Math.max(link.openedAt, modeChangedAt);
			if (data != null) last = Math.max(last, data.get());
			if (now - last < IDLE_CLOSE_MS) continue;
			if (!policy.mayClose(link.contactId)) continue;
			if (data != null && clock.getAsLong() - data.get() < IDLE_CLOSE_MS) {
				continue;
			}
			if (links.remove(link)) link.connection.forceClose();
		}
	}
}
