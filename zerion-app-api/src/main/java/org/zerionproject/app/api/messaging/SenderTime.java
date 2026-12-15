package org.zerionproject.app.api.messaging;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class SenderTime {

	public static final long MAX_AHEAD_MS = 5 * 60 * 1000L;

	private SenderTime() {
	}

	public static long latestShown(long receivedAt) {
		if (receivedAt > Long.MAX_VALUE - MAX_AHEAD_MS) return Long.MAX_VALUE;
		return receivedAt + MAX_AHEAD_MS;
	}

	public static long shown(long senderTime, long receivedAt) {
		if (receivedAt <= 0) return senderTime;
		return Math.min(senderTime, latestShown(receivedAt));
	}

	public static boolean isAhead(long senderTime, long receivedAt) {
		return receivedAt > 0 && senderTime > latestShown(receivedAt);
	}
}
