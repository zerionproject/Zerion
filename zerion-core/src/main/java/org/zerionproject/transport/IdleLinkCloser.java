package org.zerionproject.transport;

import org.zerionproject.core.api.connection.InterruptibleConnection;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

import javax.annotation.concurrent.ThreadSafe;
import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
@ThreadSafe
@NotNullByDefault
public class IdleLinkCloser implements LinkDataListener {

	public static final long IDLE_CLOSE_MS = 3 * 60_000L;
	static final long CLOSED_MEMORY_MS = 60_000L;

	public static final class Link {

		private final int contactId;
		private final InterruptibleConnection connection;
		private final long openedAt;
		private volatile long lastDataAt;
		private volatile boolean closedIdle = false;

		private Link(int contactId, InterruptibleConnection connection,
				long openedAt) {
			this.contactId = contactId;
			this.connection = connection;
			this.openedAt = openedAt;
			this.lastDataAt = openedAt;
		}
	}

	private static final Link[] NO_LINKS = new Link[0];

	private final LinkKeepingPolicy policy;
	private final Map<Integer, Link[]> byContact = new ConcurrentHashMap<>();
	private final Map<Integer, Long> closedIdleAt = new ConcurrentHashMap<>();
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
		Link[] links = byContact.get(contactId);
		if (links == null) return;
		long now = clock.getAsLong();
		for (Link link : links) link.lastDataAt = now;
	}

	public Link dialedLinkOpened(int contactId,
			InterruptibleConnection connection) {
		Link link = new Link(contactId, connection, clock.getAsLong());
		byContact.compute(contactId, (id, old) -> {
			Link[] base = old == null ? NO_LINKS : old;
			Link[] grown = Arrays.copyOf(base, base.length + 1);
			grown[base.length] = link;
			return grown;
		});
		return link;
	}

	public void dialedLinkClosed(Link link) {
		byContact.computeIfPresent(link.contactId,
				(id, old) -> without(old, link));
		if (link.closedIdle) {
			closedIdleAt.put(link.contactId, clock.getAsLong());
		}
	}

	public boolean closedIdleRecently(int contactId) {
		Long at = closedIdleAt.get(contactId);
		if (at == null) return false;
		if (clock.getAsLong() - at < CLOSED_MEMORY_MS) return true;
		closedIdleAt.remove(contactId, at);
		return false;
	}

	public int openDialedLinks() {
		int n = 0;
		for (Link[] links : byContact.values()) n += links.length;
		return n;
	}

	public void sweep() {
		int mode = policy.getMode();
		if (byContact.isEmpty() || policy.keepsEveryone()) return;
		long modeChangedAt = policy.getModeChangedAt();
		for (Link[] links : byContact.values()) {
			for (Link link : links) {
				if (link.closedIdle) continue;
				if (!idleFor(link, modeChangedAt)) continue;
				if (!policy.mayClose(link.contactId, mode)) continue;
				if (!idleFor(link, modeChangedAt)) continue;
				policy.whileModeIs(mode, () -> close(link));
			}
		}
	}

	private boolean idleFor(Link link, long modeChangedAt) {
		long last = Math.max(Math.max(link.openedAt, modeChangedAt),
				link.lastDataAt);
		return clock.getAsLong() - last >= IDLE_CLOSE_MS;
	}

	private void close(Link link) {
		if (link.closedIdle) return;
		link.closedIdle = true;
		link.connection.forceClose();
	}

	private static Link[] without(Link[] links, Link gone) {
		int i = 0;
		while (i < links.length && links[i] != gone) i++;
		if (i == links.length) return links;
		if (links.length == 1) return null;
		Link[] fewer = new Link[links.length - 1];
		System.arraycopy(links, 0, fewer, 0, i);
		System.arraycopy(links, i + 1, fewer, i, links.length - i - 1);
		return fewer;
	}
}
