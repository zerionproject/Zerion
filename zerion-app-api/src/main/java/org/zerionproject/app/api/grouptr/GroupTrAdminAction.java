package org.zerionproject.app.api.grouptr;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;
import javax.annotation.concurrent.Immutable;

@Immutable
@NotNullByDefault
public class GroupTrAdminAction {

	public enum Kind {
		MEMBER_REMOVED,
		TIMER_SET
	}

	private final Kind kind;
	private final byte[] adminPubKey;
	private final String adminName;
	@Nullable
	private final byte[] targetPubKey;
	private final String targetName;
	private final long timerMs;
	private final long timestamp;

	public GroupTrAdminAction(Kind kind, byte[] adminPubKey, String adminName,
			@Nullable byte[] targetPubKey, String targetName, long timerMs,
			long timestamp) {
		this.kind = kind;
		this.adminPubKey = adminPubKey;
		this.adminName = adminName;
		this.targetPubKey = targetPubKey;
		this.targetName = targetName;
		this.timerMs = timerMs;
		this.timestamp = timestamp;
	}

	public Kind getKind() {
		return kind;
	}

	public byte[] getAdminPubKey() {
		return adminPubKey;
	}

	public String getAdminName() {
		return adminName;
	}

	@Nullable
	public byte[] getTargetPubKey() {
		return targetPubKey;
	}

	public String getTargetName() {
		return targetName;
	}

	public long getTimerMs() {
		return timerMs;
	}

	public long getTimestamp() {
		return timestamp;
	}
}
