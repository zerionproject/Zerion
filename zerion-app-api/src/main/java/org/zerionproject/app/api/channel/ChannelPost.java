package org.zerionproject.app.api.channel;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public class ChannelPost {

	public static final int FORMAT_LEGACY = 1;
	public static final int FORMAT_V2 = 2;
	public static final int FORMAT_V3 = 3;

	private final byte[] channelId;
	private final long seqNum;
	private final byte[] prevHash;
	private final long timestampHourMs;
	private final String body;
	private final List<ChannelAttachment> attachments;
	private final long ttlMs;
	private final byte[] signature;
	private final boolean read;
	@Nullable
	private final byte[] delegateSignerEd25519PubKey;
	@Nullable
	private final byte[] delegateSignerMlDsaPubKey;
	private final boolean withheld;
	private final int formatVersion;
	@Nullable
	private final byte[] salt;
	private final boolean edited;
	@Nullable
	private final byte[] erasedBodyHash;
	@Nullable
	private final byte[] readableUnder;
	@Nullable
	private final MemberAuthor memberAuthor;
	private final boolean deleted;

	public ChannelPost(byte[] channelId, long seqNum, byte[] prevHash,
			long timestampHourMs, String body,
			List<ChannelAttachment> attachments, long ttlMs,
			byte[] signature, boolean read) {
		this(channelId, seqNum, prevHash, timestampHourMs, body,
				attachments, ttlMs, signature, read, null, null);
	}

	public ChannelPost(byte[] channelId, long seqNum, byte[] prevHash,
			long timestampHourMs, String body,
			List<ChannelAttachment> attachments, long ttlMs,
			byte[] signature, boolean read,
			@Nullable byte[] delegateSignerEd25519PubKey,
			@Nullable byte[] delegateSignerMlDsaPubKey) {
		this(channelId, seqNum, prevHash, timestampHourMs, body,
				attachments, ttlMs, signature, read,
				delegateSignerEd25519PubKey, delegateSignerMlDsaPubKey,
				false);
	}

	public ChannelPost(byte[] channelId, long seqNum, byte[] prevHash,
			long timestampHourMs, String body,
			List<ChannelAttachment> attachments, long ttlMs,
			byte[] signature, boolean read,
			@Nullable byte[] delegateSignerEd25519PubKey,
			@Nullable byte[] delegateSignerMlDsaPubKey, boolean withheld) {
		this(channelId, seqNum, prevHash, timestampHourMs, body,
				attachments, ttlMs, signature, read,
				delegateSignerEd25519PubKey, delegateSignerMlDsaPubKey,
				withheld, FORMAT_LEGACY, null);
	}

	public ChannelPost(byte[] channelId, long seqNum, byte[] prevHash,
			long timestampHourMs, String body,
			List<ChannelAttachment> attachments, long ttlMs,
			byte[] signature, boolean read,
			@Nullable byte[] delegateSignerEd25519PubKey,
			@Nullable byte[] delegateSignerMlDsaPubKey, boolean withheld,
			int formatVersion, @Nullable byte[] salt) {
		this(channelId, seqNum, prevHash, timestampHourMs, body, attachments,
				ttlMs, signature, read, delegateSignerEd25519PubKey,
				delegateSignerMlDsaPubKey, withheld, formatVersion, salt,
				false, null, null, null, false);
	}

	public ChannelPost(byte[] channelId, long seqNum, byte[] prevHash,
			long timestampHourMs, String body,
			List<ChannelAttachment> attachments, long ttlMs,
			byte[] signature, boolean read, boolean withheld,
			byte[] salt, MemberAuthor memberAuthor) {
		this(channelId, seqNum, prevHash, timestampHourMs, body, attachments,
				ttlMs, signature, read, null, null, withheld, FORMAT_V3, salt,
				false, null, null, memberAuthor, false);
	}

	private ChannelPost(byte[] channelId, long seqNum, byte[] prevHash,
			long timestampHourMs, String body,
			List<ChannelAttachment> attachments, long ttlMs,
			byte[] signature, boolean read,
			@Nullable byte[] delegateSignerEd25519PubKey,
			@Nullable byte[] delegateSignerMlDsaPubKey, boolean withheld,
			int formatVersion, @Nullable byte[] salt, boolean edited,
			@Nullable byte[] erasedBodyHash, @Nullable byte[] readableUnder,
			@Nullable MemberAuthor memberAuthor, boolean deleted) {
		this.channelId = channelId;
		this.seqNum = seqNum;
		this.prevHash = prevHash;
		this.timestampHourMs = timestampHourMs;
		this.body = body;
		this.attachments = Collections.unmodifiableList(attachments);
		this.ttlMs = ttlMs;
		this.signature = signature;
		this.read = read;
		this.delegateSignerEd25519PubKey = delegateSignerEd25519PubKey;
		this.delegateSignerMlDsaPubKey = delegateSignerMlDsaPubKey;
		this.withheld = withheld;
		this.formatVersion = formatVersion;
		this.salt = salt;
		this.edited = edited;
		this.erasedBodyHash = erasedBodyHash;
		this.readableUnder = readableUnder;
		this.memberAuthor = memberAuthor;
		this.deleted = deleted;
	}

	public boolean isWithheld() {
		return withheld;
	}

	public ChannelPost withheld() {
		if (withheld) return this;
		return new ChannelPost(channelId, seqNum, prevHash, timestampHourMs,
				body, attachments, ttlMs, signature, read,
				delegateSignerEd25519PubKey, delegateSignerMlDsaPubKey,
				true, formatVersion, salt, edited, erasedBodyHash,
				readableUnder, memberAuthor, deleted);
	}

	public ChannelPost withFlags(boolean read, boolean withheld) {
		if (read == this.read && withheld == this.withheld) return this;
		return new ChannelPost(channelId, seqNum, prevHash, timestampHourMs,
				body, attachments, ttlMs, signature, read,
				delegateSignerEd25519PubKey, delegateSignerMlDsaPubKey,
				withheld, formatVersion, salt, edited, erasedBodyHash,
				readableUnder, memberAuthor, deleted);
	}

	public ChannelPost asShown(String shownBody,
			List<ChannelAttachment> shownAttachments) {
		return new ChannelPost(channelId, seqNum, prevHash, timestampHourMs,
				shownBody, shownAttachments, ttlMs, signature, read,
				delegateSignerEd25519PubKey, delegateSignerMlDsaPubKey,
				withheld, formatVersion, salt, edited, erasedBodyHash,
				readableUnder, memberAuthor, deleted);
	}

	public ChannelPost asEdited(String shownBody) {
		return new ChannelPost(channelId, seqNum, prevHash, timestampHourMs,
				shownBody, attachments, ttlMs, signature, read,
				delegateSignerEd25519PubKey, delegateSignerMlDsaPubKey,
				withheld, formatVersion, salt, true, erasedBodyHash,
				readableUnder, memberAuthor, deleted);
	}

	public ChannelPost erased(byte[] bodyHash) {
		return erased(bodyHash, null);
	}

	public ChannelPost erased(byte[] bodyHash,
			@Nullable byte[] readableUnder) {
		return new ChannelPost(channelId, seqNum, prevHash, timestampHourMs,
				"", attachments, ttlMs, signature, read,
				delegateSignerEd25519PubKey, delegateSignerMlDsaPubKey,
				withheld, formatVersion, salt, edited, bodyHash,
				readableUnder, memberAuthor, deleted);
	}

	public ChannelPost asDeleted() {
		return new ChannelPost(channelId, seqNum, prevHash, timestampHourMs,
				ChannelConstants.DELETED_POST_PLACEHOLDER,
				Collections.<ChannelAttachment>emptyList(), ttlMs, signature,
				read, delegateSignerEd25519PubKey, delegateSignerMlDsaPubKey,
				withheld, formatVersion, salt, edited, erasedBodyHash,
				readableUnder, memberAuthor, true);
	}

	public boolean isDeleted() {
		return deleted;
	}

	public boolean isErased() {
		return erasedBodyHash != null;
	}

	@Nullable
	public byte[] getErasedBodyHash() {
		return erasedBodyHash;
	}

	@Nullable
	public byte[] getReadableUnder() {
		return readableUnder;
	}

	public boolean isEdited() {
		return edited;
	}

	public boolean isEditableAt(long timeMs) {
		return formatVersion == FORMAT_V2 && isInEditWindowAt(timeMs);
	}

	public boolean isInEditWindowAt(long timeMs) {
		long hour = 60L * 60L * 1000L;
		return timeMs / hour * hour
				<= timestampHourMs + ChannelConstants.POST_EDIT_WINDOW_MS;
	}

	public int getFormatVersion() {
		return formatVersion;
	}

	@Nullable
	public byte[] getSalt() {
		return salt;
	}

	public byte[] getChannelId() {
		return channelId;
	}

	public long getSeqNum() {
		return seqNum;
	}

	public byte[] getPrevHash() {
		return prevHash;
	}

	public long getTimestampHourMs() {
		return timestampHourMs;
	}

	public String getBody() {
		return body;
	}

	public List<ChannelAttachment> getAttachments() {
		return attachments;
	}

	public long getTtlMs() {
		return ttlMs;
	}

	public byte[] getSignature() {
		return signature;
	}

	public boolean isRead() {
		return read;
	}

	public boolean isEphemeral() {
		return ttlMs > 0;
	}

	public long getExpiryMs() {
		if (ttlMs <= 0L) return Long.MAX_VALUE;
		try {
			return Math.addExact(timestampHourMs, ttlMs);
		} catch (ArithmeticException e) {
			return Long.MAX_VALUE;
		}
	}

	public static boolean isValidTtlMs(long ttlMs) {
		return ttlMs >= 0L
				&& ttlMs <= ChannelConstants.MAX_TTL_SECONDS * 1000L;
	}

	@Nullable
	public byte[] getDelegateSignerEd25519PubKey() {
		return delegateSignerEd25519PubKey;
	}

	@Nullable
	public byte[] getDelegateSignerMlDsaPubKey() {
		return delegateSignerMlDsaPubKey;
	}

	public boolean signedByDelegate() {
		return delegateSignerEd25519PubKey != null;
	}

	@Nullable
	public MemberAuthor getMemberAuthor() {
		return memberAuthor;
	}

	public boolean isMemberPost() {
		return memberAuthor != null;
	}

	public boolean carriesOwnerMarks() {
		return delegateSignerEd25519PubKey == null && memberAuthor == null;
	}

	@NotNullByDefault
	public static final class MemberAuthor {

		private final byte[] ed25519PubKey;
		private final byte[] mlDsaPubKey;
		private final String name;
		private final int role;

		public MemberAuthor(byte[] ed25519PubKey, byte[] mlDsaPubKey,
				String name, int role) {
			this.ed25519PubKey = ed25519PubKey;
			this.mlDsaPubKey = mlDsaPubKey;
			this.name = name;
			this.role = role;
		}

		public byte[] getEd25519PubKey() {
			return ed25519PubKey;
		}

		public byte[] getMlDsaPubKey() {
			return mlDsaPubKey;
		}

		public String getName() {
			return name;
		}

		public int getRole() {
			return role;
		}
	}

	@NotNullByDefault
	public static final class ChannelAttachment {

		private final byte[] blobHash;
		private final long sizeBytes;
		private final String mimeType;
		private final byte[] perAttachmentKey;
		@Nullable
		private final String captionUtf8;
		@Nullable
		private final byte[] thumbnail;

		public ChannelAttachment(byte[] blobHash, long sizeBytes,
				String mimeType, byte[] perAttachmentKey,
				@Nullable String captionUtf8) {
			this(blobHash, sizeBytes, mimeType, perAttachmentKey,
					captionUtf8, null);
		}

		public ChannelAttachment(byte[] blobHash, long sizeBytes,
				String mimeType, byte[] perAttachmentKey,
				@Nullable String captionUtf8,
				@Nullable byte[] thumbnail) {
			this.blobHash = blobHash;
			this.sizeBytes = sizeBytes;
			this.mimeType = mimeType;
			this.perAttachmentKey = perAttachmentKey;
			this.captionUtf8 = captionUtf8;
			this.thumbnail = thumbnail;
		}

		public byte[] getBlobHash() {
			return blobHash;
		}

		public long getSizeBytes() {
			return sizeBytes;
		}

		public String getMimeType() {
			return mimeType;
		}

		public byte[] getPerAttachmentKey() {
			return perAttachmentKey;
		}

		@Nullable
		public String getCaptionUtf8() {
			return captionUtf8;
		}

		@Nullable
		public byte[] getThumbnail() {
			return thumbnail;
		}
	}
}
