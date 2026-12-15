package org.zerionproject.transport;

import org.zerionproject.core.api.contact.KeyHealth;
import org.zerionproject.core.api.settings.Settings;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.concurrent.Immutable;

import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_SEND_ROTATION_INTERVAL;

@Immutable
@NotNullByDefault
public final class KeyProgress {

	public static final int NOT_RENEWING_AFTER_CONNECTIONS = 6;

	public static final long NOT_RENEWING_AFTER_MS = 60 * 60_000L;

	public static final int NOT_RENEWING_AFTER_MS_MIN_CONNECTIONS = 3;

	public static final long NOT_RENEWING_AFTER_LONG_MS = 24 * 60 * 60_000L;

	public static final int NOT_RENEWING_AFTER_LONG_MS_MIN_CONNECTIONS = 2;

	public static final int UNRENEWED_AFTER_CONNECTIONS = 12;

	public static final long UNRENEWED_AFTER_LONG_MS = 48 * 60 * 60_000L;

	public static final int UNRENEWED_AFTER_LONG_MS_MIN_CONNECTIONS = 4;

	public static final int RATCHET_STALE_FRAMES =
			MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR / 2;

	public static final long RATCHET_STALE_GRACE_MS = 30_000L;

	public static final long RATCHET_STALE_MIN_FRAMES_SENT =
			MODE3_FULL_SEND_ROTATION_INTERVAL;

	public static final int RATCHET_STALLED_AFTER_CONNECTIONS = 3;

	public static final long RATCHET_STALLED_AFTER_MS = 60 * 60_000L;

	public static final int RATCHET_STALLED_AFTER_MS_MIN_CONNECTIONS = 2;

	public static final long RATCHET_STALLED_AFTER_FRAMES =
			4L * MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR;

	static final String EVOLVED_EPOCH_KEY_PREFIX = "evolvedEpoch.";
	static final String PENDING_SINCE_KEY_PREFIX = "pendingSince.";
	static final String PENDING_EPOCH_KEY_PREFIX = "pendingEpoch.";
	static final String PENDING_CONNECTIONS_KEY_PREFIX =
			"pendingConnections.";
	static final String PENDING_COUNTED_SINCE_KEY_PREFIX =
			"pendingCountedSince.";
	static final String UNRENEWED_KEY_PREFIX = "unrenewed.";
	static final String UNRENEWED_SINCE_KEY_PREFIX = "unrenewedSince.";
	static final String RATCHET_ACKED_AT_KEY_PREFIX = "ratchetAckedAt.";
	static final String RATCHET_ADOPTED_AT_KEY_PREFIX = "ratchetAdoptedAt.";
	static final String RATCHET_UNACKED_KEY_PREFIX = "ratchetUnacked.";
	static final String RATCHET_UNACKED_SINCE_KEY_PREFIX =
			"ratchetUnackedSince.";
	static final String RATCHET_STALLS_KEY_PREFIX = "ratchetStalls.";
	static final String RATCHET_STALLED_SINCE_KEY_PREFIX =
			"ratchetStalledSince.";
	public static final String RATCHET_STALLED_KEY_PREFIX = "ratchetStalled.";
	public static final String GENERATION_KEY_PREFIX = "progressGeneration.";

	public static final long ANY_GENERATION = Long.MIN_VALUE;

	public static final class RatchetReport {

		final boolean acknowledged;
		final long acknowledgedAt;
		final long adoptedAt;
		final long staleSinceAcknowledged;
		final long firstStaleAt;
		final long lastStaleAt;
		final long sentAheadAtLastStale;
		final boolean reachedLimit;

		public RatchetReport(boolean acknowledged, long acknowledgedAt,
				long adoptedAt, long staleSinceAcknowledged,
				long firstStaleAt, long lastStaleAt,
				long sentAheadAtLastStale, boolean reachedLimit) {
			this.acknowledged = acknowledged;
			this.acknowledgedAt = acknowledgedAt;
			this.adoptedAt = adoptedAt;
			this.staleSinceAcknowledged = staleSinceAcknowledged;
			this.firstStaleAt = firstStaleAt;
			this.lastStaleAt = lastStaleAt;
			this.sentAheadAtLastStale = sentAheadAtLastStale;
			this.reachedLimit = reachedLimit;
		}

		boolean endedStalled() {
			if (reachedLimit) return true;
			return staleSinceAcknowledged >= RATCHET_STALE_FRAMES
					&& firstStaleAt > 0
					&& lastStaleAt - firstStaleAt >= RATCHET_STALE_GRACE_MS
					&& sentAheadAtLastStale >= RATCHET_STALE_MIN_FRAMES_SENT;
		}

		boolean completed() {
			return acknowledged && !endedStalled();
		}

		boolean counted() {
			return endedStalled()
					|| (!acknowledged && staleSinceAcknowledged > 0);
		}

		boolean isEmpty() {
			return !acknowledged && adoptedAt == 0
					&& staleSinceAcknowledged == 0 && !reachedLimit;
		}
	}

	static final class Change {

		final KeyProgress before;
		final KeyProgress after;

		Change(KeyProgress before, KeyProgress after) {
			this.before = before;
			this.after = after;
		}
	}

	public static final KeyProgress NONE = new KeyProgress(0, -1, 0, -1, 0,
			0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false, false);

	private final long evolvedAt;
	private final long evolvedEpoch;
	private final long pendingSince;
	private final long pendingEpoch;
	private final long pendingConnections;
	private final long pendingCountedSince;
	private final long unrenewed;
	private final long unrenewedSince;
	private final long stalls;
	private final long stalledSince;
	private final long ratchetAckedAt;
	private final long ratchetAdoptedAt;
	private final long ratchetUnacked;
	private final long ratchetUnackedSince;
	private final long ratchetStalls;
	private final long ratchetStalledSince;
	private final boolean outOfSync;
	private final boolean notRenewing;
	private final boolean ratchetStalled;

	KeyProgress(long evolvedAt, long evolvedEpoch, long pendingSince,
			long pendingEpoch, long pendingConnections,
			long pendingCountedSince, long unrenewed,
			long unrenewedSince, long stalls, long stalledSince,
			long ratchetAckedAt, long ratchetAdoptedAt, long ratchetUnacked,
			long ratchetUnackedSince, long ratchetStalls,
			long ratchetStalledSince, boolean outOfSync, boolean notRenewing,
			boolean ratchetStalled) {
		this.evolvedAt = evolvedAt;
		this.evolvedEpoch = evolvedEpoch;
		this.pendingSince = pendingSince;
		this.pendingEpoch = pendingEpoch;
		this.pendingConnections = pendingConnections;
		this.pendingCountedSince = pendingCountedSince;
		this.unrenewed = unrenewed;
		this.unrenewedSince = unrenewedSince;
		this.stalls = stalls;
		this.stalledSince = stalledSince;
		this.ratchetAckedAt = ratchetAckedAt;
		this.ratchetAdoptedAt = ratchetAdoptedAt;
		this.ratchetUnacked = ratchetUnacked;
		this.ratchetUnackedSince = ratchetUnackedSince;
		this.ratchetStalls = ratchetStalls;
		this.ratchetStalledSince = ratchetStalledSince;
		this.outOfSync = outOfSync;
		this.notRenewing = notRenewing;
		this.ratchetStalled = ratchetStalled;
	}

	static KeyProgress read(Settings s, int id) {
		return new KeyProgress(
				s.getLong(RootKeyStore.EVOLVED_AT_KEY_PREFIX + id, 0),
				s.getLong(EVOLVED_EPOCH_KEY_PREFIX + id, -1),
				s.getLong(PENDING_SINCE_KEY_PREFIX + id, 0),
				s.getLong(PENDING_EPOCH_KEY_PREFIX + id, -1),
				s.getLong(PENDING_CONNECTIONS_KEY_PREFIX + id, 0),
				s.getLong(PENDING_COUNTED_SINCE_KEY_PREFIX + id, 0),
				s.getLong(UNRENEWED_KEY_PREFIX + id, 0),
				s.getLong(UNRENEWED_SINCE_KEY_PREFIX + id, 0),
				s.getInt(RootKeyStore.STALLS_KEY_PREFIX + id, 0),
				s.getLong(RootKeyStore.STALLED_SINCE_KEY_PREFIX + id, 0),
				s.getLong(RATCHET_ACKED_AT_KEY_PREFIX + id, 0),
				s.getLong(RATCHET_ADOPTED_AT_KEY_PREFIX + id, 0),
				s.getLong(RATCHET_UNACKED_KEY_PREFIX + id, 0),
				s.getLong(RATCHET_UNACKED_SINCE_KEY_PREFIX + id, 0),
				s.getLong(RATCHET_STALLS_KEY_PREFIX + id, 0),
				s.getLong(RATCHET_STALLED_SINCE_KEY_PREFIX + id, 0),
				s.getBoolean(RootKeyStore.OUT_OF_SYNC_KEY_PREFIX + id, false),
				s.getBoolean(RootKeyStore.NOT_RENEWING_KEY_PREFIX + id, false),
				s.getBoolean(RATCHET_STALLED_KEY_PREFIX + id, false));
	}

	void writeProgress(Settings s, int id) {
		s.putLong(EVOLVED_EPOCH_KEY_PREFIX + id, evolvedEpoch);
		s.putLong(PENDING_SINCE_KEY_PREFIX + id, pendingSince);
		s.putLong(PENDING_EPOCH_KEY_PREFIX + id, pendingEpoch);
		s.putLong(PENDING_CONNECTIONS_KEY_PREFIX + id, pendingConnections);
		s.putLong(PENDING_COUNTED_SINCE_KEY_PREFIX + id, pendingCountedSince);
		s.putLong(UNRENEWED_KEY_PREFIX + id, unrenewed);
		s.putLong(UNRENEWED_SINCE_KEY_PREFIX + id, unrenewedSince);
		s.putLong(RATCHET_ACKED_AT_KEY_PREFIX + id, ratchetAckedAt);
		s.putLong(RATCHET_ADOPTED_AT_KEY_PREFIX + id, ratchetAdoptedAt);
		s.putLong(RATCHET_UNACKED_KEY_PREFIX + id, ratchetUnacked);
		s.putLong(RATCHET_UNACKED_SINCE_KEY_PREFIX + id, ratchetUnackedSince);
		s.putLong(RATCHET_STALLS_KEY_PREFIX + id, ratchetStalls);
		s.putLong(RATCHET_STALLED_SINCE_KEY_PREFIX + id, ratchetStalledSince);
	}

	public static void forget(Settings current, Settings out, int id) {
		NONE.writeProgress(out, id);
		out.putBoolean(RATCHET_STALLED_KEY_PREFIX + id, false);
		out.putLong(GENERATION_KEY_PREFIX + id,
				generation(current, id) + 1);
	}

	static long generation(Settings s, int id) {
		return s.getLong(GENERATION_KEY_PREFIX + id, 0);
	}

	public static KeyHealth health(Settings s, int id, long now) {
		KeyHealth h = read(s, id).health();
		if (h != KeyHealth.OUT_OF_SYNC) return h;
		boolean paused = now < s.getLong(RootKeyStore.KEY_PAUSED_UNTIL, 0);
		boolean evolves =
				s.getBoolean(RootKeyStore.EVOLVES_KEY_PREFIX + id, false);
		return paused || !evolves ? KeyHealth.CONNECTIONS_REFUSED : h;
	}

	public KeyHealth health() {
		if (outOfSync) return KeyHealth.OUT_OF_SYNC;
		if (notRenewing) return KeyHealth.NOT_RENEWING;
		if (ratchetStalled) return KeyHealth.RENEWED_ONE_WAY;
		return KeyHealth.HEALTHY;
	}

	static boolean notRenewingByStalls(long count, long firstStalledAt,
			long countedAt) {
		long elapsed = countedAt - firstStalledAt;
		return count >= NOT_RENEWING_AFTER_CONNECTIONS
				|| (count >= NOT_RENEWING_AFTER_MS_MIN_CONNECTIONS
				&& elapsed >= NOT_RENEWING_AFTER_MS)
				|| (count >= NOT_RENEWING_AFTER_LONG_MS_MIN_CONNECTIONS
				&& elapsed >= NOT_RENEWING_AFTER_LONG_MS);
	}

	boolean rootStalledAt(long now) {
		boolean pendingStalled = pendingSince > 0 && pendingCountedSince > 0
				&& notRenewingByStalls(pendingConnections,
				pendingCountedSince, now);
		boolean unrenewedTooLong = unrenewed >= UNRENEWED_AFTER_CONNECTIONS
				|| (unrenewed >= UNRENEWED_AFTER_LONG_MS_MIN_CONNECTIONS
				&& unrenewedSince > 0
				&& now - unrenewedSince >= UNRENEWED_AFTER_LONG_MS);
		return pendingStalled || unrenewedTooLong;
	}

	boolean ratchetStalledAt(long now) {
		return ratchetStalls >= RATCHET_STALLED_AFTER_CONNECTIONS
				|| (ratchetStalls >= RATCHET_STALLED_AFTER_MS_MIN_CONNECTIONS
				&& ratchetStalledSince > 0
				&& now - ratchetStalledSince >= RATCHET_STALLED_AFTER_MS)
				|| ratchetUnacked >= RATCHET_STALLED_AFTER_FRAMES;
	}

	KeyProgress renewed(long now, long epoch) {
		return new KeyProgress(now, epoch, 0, -1, 0, 0, 0, 0, 0, 0,
				ratchetAckedAt, ratchetAdoptedAt, ratchetUnacked,
				ratchetUnackedSince, ratchetStalls, ratchetStalledSince,
				false, false, ratchetStalled);
	}

	KeyProgress pendingStored(long now, long epoch) {
		if (pendingSince > 0 && pendingEpoch == epoch && pendingSince <= now) {
			return this;
		}
		return new KeyProgress(evolvedAt, evolvedEpoch, now, epoch, 0, 0,
				unrenewed, unrenewedSince, stalls, stalledSince,
				ratchetAckedAt, ratchetAdoptedAt, ratchetUnacked,
				ratchetUnackedSince, ratchetStalls, ratchetStalledSince,
				outOfSync, notRenewing, ratchetStalled);
	}

	KeyProgress withNotRenewing(boolean flag) {
		return new KeyProgress(evolvedAt, evolvedEpoch, pendingSince,
				pendingEpoch, pendingConnections, pendingCountedSince,
				unrenewed, unrenewedSince, stalls, stalledSince,
				ratchetAckedAt, ratchetAdoptedAt, ratchetUnacked,
				ratchetUnackedSince, ratchetStalls, ratchetStalledSince,
				outOfSync, flag, ratchetStalled);
	}

	KeyProgress withRatchetStalled(boolean flag) {
		return new KeyProgress(evolvedAt, evolvedEpoch, pendingSince,
				pendingEpoch, pendingConnections, pendingCountedSince,
				unrenewed, unrenewedSince, stalls, stalledSince,
				ratchetAckedAt, ratchetAdoptedAt, ratchetUnacked,
				ratchetUnackedSince, ratchetStalls, ratchetStalledSince,
				outOfSync, notRenewing, flag);
	}

	KeyProgress connectionEnded(long now, boolean owed, boolean due,
			boolean storedPendingHere, RatchetReport ratchet) {
		long pc = pendingConnections;
		long pcSince = pendingCountedSince;
		long un = unrenewed;
		long unSince = unrenewedSince;
		if (owed) {
			if (pendingSince > 0 && !storedPendingHere) {
				if (pc <= 0 || pcSince <= 0 || pcSince > now) {
					pc = 0;
					pcSince = now;
				}
				pc = plusOne(pc);
			}
			if (due) {
				if (un <= 0 || unSince <= 0 || unSince > now) {
					un = 0;
					unSince = now;
				}
				un = plusOne(un);
			}
		}
		long ackedAt = ratchetAckedAt;
		long adoptedAt = ratchetAdoptedAt;
		long unacked = ratchetUnacked;
		long unackedSince = ratchetUnackedSince;
		long rs = ratchetStalls;
		long rsSince = ratchetStalledSince;
		if (ratchet.adoptedAt > 0) adoptedAt = ratchet.adoptedAt;
		if (ratchet.acknowledged) {
			ackedAt = ratchet.acknowledgedAt;
			unacked = ratchet.staleSinceAcknowledged;
			unackedSince = unacked > 0 ? ratchet.firstStaleAt : 0;
		} else if (ratchet.staleSinceAcknowledged > 0) {
			if (unacked <= 0 || unackedSince <= 0) {
				unacked = 0;
				unackedSince = ratchet.firstStaleAt;
			}
			unacked = plus(unacked, ratchet.staleSinceAcknowledged);
		}
		if (ratchet.completed()) {
			rs = 0;
			rsSince = 0;
		} else if (ratchet.endedStalled()) {
			if (rs <= 0 || rsSince <= 0 || rsSince > now) {
				rs = 0;
				rsSince = now;
			}
			rs = plusOne(rs);
		}
		return new KeyProgress(evolvedAt, evolvedEpoch, pendingSince,
				pendingEpoch, pc, pcSince, un, unSince, stalls, stalledSince,
				ackedAt,
				adoptedAt, unacked, unackedSince, rs, rsSince, outOfSync,
				notRenewing, ratchetStalled);
	}

	private static long plusOne(long v) {
		return v < Long.MAX_VALUE ? v + 1 : v;
	}

	private static long plus(long a, long b) {
		long sum = a + b;
		return sum < a ? Long.MAX_VALUE : sum;
	}

	public long getEvolvedAt() {
		return evolvedAt;
	}

	public long getEvolvedEpoch() {
		return evolvedEpoch;
	}

	public long getPendingSince() {
		return pendingSince;
	}

	public long getPendingEpoch() {
		return pendingEpoch;
	}

	public long getPendingConnections() {
		return pendingConnections;
	}

	public long getPendingCountedSince() {
		return pendingCountedSince;
	}

	public long getConnectionsSinceRenewal() {
		return unrenewed;
	}

	public long getConnectionsSinceRenewalFrom() {
		return unrenewedSince;
	}

	public long getStalls() {
		return stalls;
	}

	public long getStalledSince() {
		return stalledSince;
	}

	public long getRatchetAcknowledgedAt() {
		return ratchetAckedAt;
	}

	public long getRatchetAdoptedAt() {
		return ratchetAdoptedAt;
	}

	public long getFramesSinceAcknowledged() {
		return ratchetUnacked;
	}

	public long getFramesSinceAcknowledgedFrom() {
		return ratchetUnackedSince;
	}

	public long getRatchetStalls() {
		return ratchetStalls;
	}

	public long getRatchetStalledSince() {
		return ratchetStalledSince;
	}

	public boolean isOutOfSync() {
		return outOfSync;
	}

	public boolean isNotRenewing() {
		return notRenewing;
	}

	public boolean isRatchetStalled() {
		return ratchetStalled;
	}
}
