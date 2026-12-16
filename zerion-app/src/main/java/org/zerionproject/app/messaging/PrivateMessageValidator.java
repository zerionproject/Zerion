package org.zerionproject.app.messaging;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.UniqueId;
import org.zerionproject.core.api.client.BdfMessageContext;
import org.zerionproject.core.api.data.BdfDictionary;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.data.BdfReader;
import org.zerionproject.core.api.data.BdfReaderFactory;
import org.zerionproject.core.api.data.MetadataEncoder;
import org.zerionproject.core.api.db.Metadata;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.InvalidMessageException;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageContext;
import org.zerionproject.core.api.sync.validation.MessageValidator;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.app.api.grouptr.GroupTrIncognitoNames;
import org.zerionproject.app.api.messaging.ViewOnceMedia;
import org.zerionproject.app.attachment.CountingInputStream;
import org.briarproject.nullsafety.NotNullByDefault;

import org.zerionproject.core.api.sync.MessageId;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Locale;

import javax.annotation.Nullable;
import javax.annotation.concurrent.Immutable;

import static org.zerionproject.core.api.sync.SyncConstants.MAX_MESSAGE_BODY_LENGTH;
import static org.zerionproject.core.api.transport.TransportConstants.MAX_CLOCK_DIFFERENCE;
import static org.zerionproject.core.util.ValidationUtils.checkLength;
import static org.zerionproject.core.util.ValidationUtils.checkSize;
import static org.zerionproject.app.api.attachment.MediaConstants.MAX_CONTENT_TYPE_BYTES;
import static org.zerionproject.app.api.attachment.MediaConstants.MSG_KEY_CONTENT_TYPE;
import static org.zerionproject.app.api.attachment.MediaConstants.MSG_KEY_DESCRIPTOR_LENGTH;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;
import static org.zerionproject.app.api.grouptr.GroupTrLimits.MAX_GROUP_NAME_LENGTH;
import static org.zerionproject.app.api.grouptr.GroupTrLimits.MAX_MEMBER_NAME_LENGTH;
import static org.zerionproject.app.api.messaging.MessagingConstants.MAX_ATTACHMENTS_PER_MESSAGE;
import static org.zerionproject.app.api.messaging.MessagingConstants.MAX_PRIVATE_MESSAGE_TEXT_LENGTH;
import static org.zerionproject.app.client.MessageTrackerConstants.MSG_KEY_READ;
import static org.zerionproject.app.messaging.MessageTypes.ATTACHMENT;
import static org.zerionproject.app.messaging.MessageTypes.ATTACHMENT_CHUNK;
import static org.zerionproject.app.messaging.MessageTypes.ATTACHMENT_MANIFEST;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_DISSOLVED;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_EPOCH_COMMIT;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_ADDED;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_LEFT;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_REMOVED;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_LIST_SNAPSHOT;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_ROLE_CHANGED;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_POST;
import static org.zerionproject.app.messaging.MessageTypes.PRIVATE_MESSAGE;
import static org.zerionproject.app.messaging.MessageTypes.MESSAGE_REACTION;
import static org.zerionproject.app.messaging.MessageTypes.TYPING_INDICATOR;
import static org.zerionproject.app.messaging.MessageTypes.LINK_PREVIEW_MESSAGE;
import static org.zerionproject.app.messaging.MessageTypes.VOICE_SIGNAL;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_ATTACHMENT_HEADERS;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_CHUNK_COUNT;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_CHUNK_INDEX;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_CHUNK_DATA_LENGTH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_ROOT_HASH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_TOTAL_SIZE;
import static org.zerionproject.app.messaging.MessagingConstants.BODY_SALT_LENGTH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_AUTO_DELETE_TIMER;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_HAS_TEXT;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_IS_TYPING;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_LOCAL;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_REPLY_TO_ID;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_MSG_TYPE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_REACTION_EMOJI;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_PREVIEW_URL;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_PREVIEW_TITLE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_PREVIEW_DESCRIPTION;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_HAS_PREVIEW_IMAGE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_TARGET_MESSAGE_ID;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_TIMESTAMP;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_VIEW_ONCE;
import static org.zerionproject.app.messaging.MessagingConstants.VIEW_ONCE_FLAG;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_ID;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_EPOCH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_SENDER_PUBKEY;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_SETTINGS_TIMESTAMP;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_TIMER;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_RECORD_SIG;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_ADDED_PUBKEY;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_ADDED_NAME;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_REMOVED_PUBKEY;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_LEAVING_PUBKEY;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_FROM_EPOCH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_TO_EPOCH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_PQ_SEED;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_TARGET_PUBKEY;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_NEW_ROLE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_GROUP_MEMBER_LIST;
import static org.zerionproject.app.messaging.MessagingConstants.SIGNING_LABEL_GROUP_POST;
import static org.zerionproject.app.messaging.MessagingConstants.SIGNING_LABEL_GROUP_MEMBERSHIP;
import static org.zerionproject.app.util.ValidationUtils.validateAutoDeleteTimer;

@Immutable
@NotNullByDefault
class PrivateMessageValidator implements MessageValidator {

	private final BdfReaderFactory bdfReaderFactory;
	private final MetadataEncoder metadataEncoder;
	private final Clock clock;
	private final org.zerionproject.core.api.crypto.CryptoComponent crypto;

	PrivateMessageValidator(BdfReaderFactory bdfReaderFactory,
			MetadataEncoder metadataEncoder, Clock clock,
			org.zerionproject.core.api.crypto.CryptoComponent crypto) {
		this.bdfReaderFactory = bdfReaderFactory;
		this.metadataEncoder = metadataEncoder;
		this.clock = clock;
		this.crypto = crypto;
	}

	@Override
	public MessageContext validateMessage(Message m, Group g)
			throws InvalidMessageException {
		BdfMessageContext context = validateToBdf(m, g);
		try {
			Metadata meta = metadataEncoder.encode(context.getDictionary());
			return new MessageContext(meta, context.getDependencies());
		} catch (FormatException e) {
			throw new InvalidMessageException(e);
		}
	}

	BdfMessageContext validateToBdf(Message m, Group g)
			throws InvalidMessageException {
		long now = clock.currentTimeMillis();
		if (m.getTimestamp() - now > MAX_CLOCK_DIFFERENCE) {
			throw new InvalidMessageException(
					"Timestamp is too far in the future");
		}
		try {
			InputStream in = new ByteArrayInputStream(m.getBody());
			CountingInputStream countIn =
					new CountingInputStream(in, MAX_MESSAGE_BODY_LENGTH);
			BdfReader reader = bdfReaderFactory.createReader(countIn,
					BdfReader.DEFAULT_NESTED_LIMIT,
					MAX_MESSAGE_BODY_LENGTH, true);
			BdfList list = reader.readList();
			long bytesRead = countIn.getBytesRead();
			BdfMessageContext context;
			if (list.size() == 1) {
				if (!reader.eof()) throw new FormatException();
				context = validateLegacyPrivateMessage(m, list);
			} else {
				int messageType = list.getInt(0);
				if (messageType == PRIVATE_MESSAGE) {
					if (!reader.eof()) throw new FormatException();
					context = validatePrivateMessage(m, list);
				} else if (messageType == ATTACHMENT) {
					context = validateAttachment(m, list, bytesRead);
				} else if (messageType == VOICE_SIGNAL) {
					if (!reader.eof()) throw new FormatException();
					context = validateVoiceSignal(m, list);
				} else if (messageType == ATTACHMENT_MANIFEST) {
					if (!reader.eof()) throw new FormatException();
					context = validateAttachmentManifest(m, list);
				} else if (messageType == ATTACHMENT_CHUNK) {
					context = validateAttachmentChunk(m, list, bytesRead);
				} else if (messageType == MESSAGE_REACTION) {
					if (!reader.eof()) throw new FormatException();
					context = validateMessageReaction(m, list);
				} else if (messageType == MessageTypes.MESSAGE_REACTION_REMOVED) {
					if (!reader.eof()) throw new FormatException();
					context = validateMessageReactionRemoved(m, list);
				} else if (messageType == TYPING_INDICATOR) {
					if (!reader.eof()) throw new FormatException();
					context = validateTypingIndicator(m, list);
				} else if (messageType == MessageTypes.MESSAGE_EDIT) {
					if (!reader.eof()) throw new FormatException();
					context = validateMessageEdit(m, list);
				} else if (messageType == MessageTypes.MESSAGE_DELETE) {
					if (!reader.eof()) throw new FormatException();
					context = validateMessageDelete(m, list);
				} else if (messageType == MessageTypes.VIEW_ONCE_OPENED) {
					if (!reader.eof()) throw new FormatException();
					context = validateViewOnceOpened(m, list);
				} else if (messageType == MessageTypes.MESSAGE_PIN) {
					if (!reader.eof()) throw new FormatException();
					context = validateMessagePin(m, list);
				} else if (messageType == LINK_PREVIEW_MESSAGE) {
					if (!reader.eof()) throw new FormatException();
					context = validateLinkPreviewMessage(m, list);
				} else if (messageType == MessageTypes.MESH_PREKEY_BUNDLE) {
					if (!reader.eof()) throw new FormatException();
					context = validateMeshPrekeyBundle(m, list);
				} else if (messageType == MessageTypes.MESH_LINK_KEYS) {
					if (!reader.eof()) throw new FormatException();
					context = validateMeshLinkKeys(m, list);
				} else if (messageType == GROUP_POST) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupPost(m, list);
				} else if (messageType == GROUP_MEMBER_ADDED) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupMemberAdded(m, list);
				} else if (messageType == GROUP_MEMBER_REMOVED) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupMemberRemoved(m, list);
				} else if (messageType == GROUP_MEMBER_LEFT) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupMemberLeft(m, list);
				} else if (messageType == GROUP_DISSOLVED) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupDissolved(m, list);
				} else if (messageType == GROUP_EPOCH_COMMIT) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupEpochCommit(m, list);
				} else if (messageType == GROUP_MEMBER_ROLE_CHANGED) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupRoleChanged(m, list);
				} else if (messageType == GROUP_MEMBER_LIST_SNAPSHOT) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupMemberListSnapshot(m, list);
				} else if (messageType == MessageTypes.GROUP_SETTINGS) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupSettings(m, list);
				} else if (messageType == MessageTypes.GROUP_POST_DELETE) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupPostDelete(m, list);
				} else if (messageType == MessageTypes.GROUPTR_INVITE_OFFER) {
					if (!reader.eof()) throw new FormatException();
					context = validateGrouptrInviteOffer(m, list);
				} else if (messageType == MessageTypes.GROUPTR_INVITE_ACCEPT) {
					if (!reader.eof()) throw new FormatException();
					context = validateGrouptrInviteResponse(m, list,
							MessageTypes.GROUPTR_INVITE_ACCEPT);
				} else if (messageType == MessageTypes.GROUPTR_INVITE_DECLINE) {
					if (!reader.eof()) throw new FormatException();
					context = validateGrouptrInviteResponse(m, list,
							MessageTypes.GROUPTR_INVITE_DECLINE);
				} else if (messageType == MessageTypes.GROUP_PERMISSIONS) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupPermissions(m, list);
				} else if (messageType
						== MessageTypes.GROUPTR_MEMBER_INVITE_OFFER
						|| messageType
						== MessageTypes.GROUPTR_GRANTED_INVITE_OFFER) {
					if (!reader.eof()) throw new FormatException();
					context = validateMemberInviteOffer(m, list, messageType);
				} else if (messageType == MessageTypes.GROUP_INVITER_GRANT) {
					if (!reader.eof()) throw new FormatException();
					context = validateInviterGrant(m, list);
				} else if (messageType
						== MessageTypes.GROUPTR_INVITE_ACCEPT_INCOGNITO) {
					if (!reader.eof()) throw new FormatException();
					context = validateIncognitoInviteAccept(m, list);
				} else if (messageType
						== MessageTypes.GROUPTR_MEMBER_INVITE_ACCEPT_INCOGNITO) {
					if (!reader.eof()) throw new FormatException();
					context = validateIncognitoMemberInviteAccept(m, list);
				} else if (messageType
						== MessageTypes.GROUPTR_MEMBER_INVITE_ACCEPT
						|| messageType
						== MessageTypes.GROUPTR_MEMBER_INVITE_DECLINE) {
					if (!reader.eof()) throw new FormatException();
					context = validateMemberInviteResponse(m, list,
							messageType);
				} else if (messageType == MessageTypes.GROUPTR_JOIN_REQUEST) {
					if (!reader.eof()) throw new FormatException();
					context = validateJoinRequest(m, list);
				} else if (messageType == MessageTypes.GROUP_KEY_BINDING) {
					if (!reader.eof()) throw new FormatException();
					context = validateKeyBinding(m, list);
				} else if (messageType == MessageTypes.GROUP_KEY_PROBE) {
					if (!reader.eof()) throw new FormatException();
					context = validateKeyProbe(m, list);
				} else if (messageType == MessageTypes.GROUP_PIN) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupPin(m, list);
				} else if (messageType == MessageTypes.GROUP_RELAY_REQUEST) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupRelayRequest(m, list);
				} else if (messageType == MessageTypes.GROUP_MEMBER_KEYS) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupMemberKeys(m, list);
				} else if (messageType == MessageTypes.GROUP_ADMIN_REQUEST) {
					if (!reader.eof()) throw new FormatException();
					context = validateGroupAdminRequest(m, list);
				} else {
					throw new InvalidMessageException();
				}
			}
			return context;
		} catch (IOException e) {
			throw new InvalidMessageException(e);
		}
	}

	private BdfMessageContext validateLegacyPrivateMessage(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 1);
		String text = body.getString(0);
		checkLength(text, 0, MAX_PRIVATE_MESSAGE_TEXT_LENGTH);
		VoiceMemoFormatCheck.requireCurrentFormat(text);
		HiddenTextCheck.requireShownText(text);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_READ, false);
		VoiceMemoLinks.note(meta, VoiceMemoFormatCheck.part(text));
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validatePrivateMessage(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 3, 7);
		String text = body.getOptionalString(1);
		checkLength(text, 0, MAX_PRIVATE_MESSAGE_TEXT_LENGTH);
		VoiceMemoFormatCheck.requireCurrentFormat(text);
		HiddenTextCheck.requireShownText(text);
		BdfList headers = body.getList(2);
		if (text == null) checkSize(headers, 1, MAX_ATTACHMENTS_PER_MESSAGE);
		else checkSize(headers, 0, MAX_ATTACHMENTS_PER_MESSAGE);
		Collection<MessageId> dependencies = new ArrayList<>();
		for (int i = 0; i < headers.size(); i++) {
			BdfList header = headers.getList(i);
			checkSize(header, 2);
			byte[] id = header.getRaw(0);
			checkLength(id, UniqueId.LENGTH);
			String contentType = header.getString(1);
			checkLength(contentType, 1, MAX_CONTENT_TYPE_BYTES);
			dependencies.add(new MessageId(id));
		}

		long timer = NO_AUTO_DELETE_TIMER;
		if (body.size() >= 4) {
			timer = validateAutoDeleteTimer(body.getOptionalLong(3));
		}
		byte[] replyToId = null;
		if (body.size() >= 5) {
			replyToId = body.getOptionalRaw(4);
			if (replyToId != null) checkLength(replyToId, UniqueId.LENGTH);
		}
		if (body.size() >= 6) checkLength(body.getRaw(5), BODY_SALT_LENGTH);
		boolean viewOnce = body.size() == 7;
		if (viewOnce) checkViewOnce(body.getLong(6), text, headers);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_READ, false);
		meta.put(MSG_KEY_MSG_TYPE, PRIVATE_MESSAGE);
		meta.put(MSG_KEY_HAS_TEXT, text != null);
		meta.put(MSG_KEY_ATTACHMENT_HEADERS, headers);
		if (timer != NO_AUTO_DELETE_TIMER) {
			meta.put(MSG_KEY_AUTO_DELETE_TIMER, timer);
		}
		if (replyToId != null) {
			meta.put(MSG_KEY_REPLY_TO_ID, replyToId);
		}
		if (viewOnce) meta.put(MSG_KEY_VIEW_ONCE, true);
		VoiceMemoLinks.note(meta, VoiceMemoFormatCheck.part(text));
		if (dependencies.isEmpty()) {
			return new BdfMessageContext(meta);
		}
		return new BdfMessageContext(meta, dependencies);
	}

	private static void checkViewOnce(long flag, @Nullable String text,
			BdfList headers) throws FormatException {
		if (flag != VIEW_ONCE_FLAG) throw new FormatException();
		if (text != null || headers.size() != 1) throw new FormatException();
		String contentType = headers.getList(0).getString(1);
		if (!ViewOnceMedia.isAllowedType(contentType)) {
			throw new FormatException();
		}
	}

	private BdfMessageContext validateViewOnceOpened(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 2);
		byte[] targetId = body.getRaw(1);
		checkLength(targetId, UniqueId.LENGTH);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.VIEW_ONCE_OPENED);
		meta.put(MSG_KEY_TARGET_MESSAGE_ID, targetId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateMessagePin(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 2);
		byte[] targetId = body.getOptionalRaw(1);
		if (targetId != null) checkLength(targetId, UniqueId.LENGTH);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_PIN);
		if (targetId != null) meta.put(MSG_KEY_TARGET_MESSAGE_ID, targetId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupPin(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 5);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		byte[] targetPostId = body.getOptionalRaw(2);
		if (targetPostId != null) checkLength(targetPostId, 32);
		long timestamp = body.getLong(3);
		byte[] sig = body.getRaw(4);
		checkLength(sig, 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.GROUP_PIN);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		if (targetPostId != null) {
			meta.put(MessagingConstants.MSG_KEY_GROUP_TARGET_POST_ID,
					targetPostId);
		}
		meta.put(MessagingConstants.MSG_KEY_GROUP_RECORD_TIMESTAMP,
				timestamp);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupRelayRequest(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 4);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		BdfList members = body.getList(2);
		checkSize(members, 1, 256);
		java.util.Set<String> distinct = new java.util.HashSet<>();
		for (int i = 0; i < members.size(); i++) {
			byte[] member = members.getRaw(i);
			checkLength(member, 32);
			if (!distinct.add(org.zerionproject.core.util.StringUtils
					.toHexString(member))) {
				throw new FormatException();
			}
		}
		BdfList inner = body.getList(3);
		int innerType = inner.getInt(0);
		BdfMessageContext innerContext;
		if (innerType == GROUP_POST) {
			innerContext = validateGroupPost(m, inner);
		} else if (innerType == MessageTypes.GROUP_POST_DELETE) {
			innerContext = validateGroupPostDelete(m, inner);
		} else {
			throw new FormatException();
		}
		BdfDictionary innerMeta = innerContext.getDictionary();
		if (!java.util.Arrays.equals(innerMeta.getRaw(MSG_KEY_GROUP_ID),
				groupId)) {
			throw new FormatException();
		}
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.GROUP_RELAY_REQUEST);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_SENDER_PUBKEY,
				innerMeta.getRaw(MSG_KEY_GROUP_SENDER_PUBKEY));
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupMemberKeys(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 6);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		byte[] memberPubKey = body.getRaw(2);
		checkLength(memberPubKey, 32);
		byte[] mlDsaPubKey = body.getRaw(3);
		checkLength(mlDsaPubKey, org.zerionproject.core.api.crypto
				.PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES);
		long timestamp = body.getLong(4);
		byte[] sig = body.getRaw(5);
		checkLength(sig, 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.GROUP_MEMBER_KEYS);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MessagingConstants.MSG_KEY_GROUP_TARGET_PUBKEY, memberPubKey);
		meta.put(MessagingConstants.MSG_KEY_GROUP_RECORD_TIMESTAMP, timestamp);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		return new BdfMessageContext(meta);
	}

	static final long ADMIN_REQUEST_REMOVE_MEMBER = 1L;
	static final long ADMIN_REQUEST_SET_TIMER = 2L;
	private static final long MAX_GROUP_EPOCH = 0xFFFFFFFFL;

	private BdfMessageContext validateGroupAdminRequest(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 7);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		long action = body.getLong(2);
		if (action == ADMIN_REQUEST_REMOVE_MEMBER) {
			checkLength(body.getRaw(3), 32);
			long epoch = body.getLong(4);
			if (epoch < 0L || epoch > MAX_GROUP_EPOCH) {
				throw new FormatException();
			}
		} else if (action == ADMIN_REQUEST_SET_TIMER) {
			long timer = body.getLong(3);
			if (timer != 0L) validateAutoDeleteTimer(timer);
			if (body.getLong(4) < 0L) throw new FormatException();
		} else {
			throw new FormatException();
		}
		body.getLong(5);
		checkLength(body.getRaw(6), 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) MessageTypes.GROUP_ADMIN_REQUEST);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateAttachment(Message m, BdfList descriptor,
			long descriptorLength) throws FormatException {
		checkSize(descriptor, 2);
		String contentType = descriptor.getString(1);
		checkLength(contentType, 1, MAX_CONTENT_TYPE_BYTES);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, ATTACHMENT);
		meta.put(MSG_KEY_DESCRIPTOR_LENGTH, (int) descriptorLength);
		meta.put(MSG_KEY_CONTENT_TYPE, contentType);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateVoiceSignal(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 3, 5);
		int signalType = body.getInt(1);
		if (signalType < 0 || signalType > 9) {
			throw new FormatException();
		}
		String callId = body.getString(2);
		checkLength(callId, 1, 64);
		if (body.size() > 3) {
			String payload = body.getOptionalString(3);
			if (payload != null) {
				checkLength(payload, 0, 16384);
			}
		}
		if (body.size() > 4) {
			Long durationMs = body.getOptionalLong(4);
			if (durationMs != null && durationMs < 0) {
				throw new FormatException();
			}
		}
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, VOICE_SIGNAL);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateAttachmentManifest(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 6);

		String contentType = body.getString(1);
		checkLength(contentType, 1, MAX_CONTENT_TYPE_BYTES);

		long totalSize = body.getLong(2);
		if (totalSize <= 0 || totalSize > 10 * 1024 * 1024) {
			throw new FormatException();
		}

		int chunkCount = body.getInt(3);
		if (chunkCount <= 0 || chunkCount > 100) {
			throw new FormatException();
		}

		byte[] rootHash = body.getRaw(4);
		checkLength(rootHash, 32);

		BdfList chunkIds = body.getList(5);
		if (chunkIds.size() != chunkCount) {
			throw new FormatException();
		}
		Collection<MessageId> dependencies = new ArrayList<>(chunkCount);
		for (int i = 0; i < chunkIds.size(); i++) {
			byte[] chunkId = chunkIds.getRaw(i);
			checkLength(chunkId, UniqueId.LENGTH);
			dependencies.add(new MessageId(chunkId));
		}

		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, ATTACHMENT_MANIFEST);
		meta.put(MSG_KEY_CONTENT_TYPE, contentType);
		meta.put(MSG_KEY_TOTAL_SIZE, totalSize);
		meta.put(MSG_KEY_CHUNK_COUNT, chunkCount);
		meta.put(MSG_KEY_ROOT_HASH, rootHash);
		return new BdfMessageContext(meta, dependencies);
	}

	private BdfMessageContext validateAttachmentChunk(Message m, BdfList header,
			long headerLength) throws FormatException {
		checkSize(header, 3);

		int chunkIndex = header.getInt(1);
		if (chunkIndex < 0 || chunkIndex >= 100) {
			throw new FormatException();
		}

		int chunkDataLength = header.getInt(2);
		if (chunkDataLength <= 0 || chunkDataLength > 512 * 1024) {
			throw new FormatException();
		}

		int expectedBodyLength = (int) headerLength + chunkDataLength;
		if (m.getBody().length != expectedBodyLength) {
			throw new FormatException();
		}

		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, ATTACHMENT_CHUNK);
		meta.put(MSG_KEY_CHUNK_INDEX, chunkIndex);
		meta.put(MSG_KEY_DESCRIPTOR_LENGTH, (int) headerLength);
		meta.put(MSG_KEY_CHUNK_DATA_LENGTH, chunkDataLength);
		return new BdfMessageContext(meta);
	}

	private static final java.util.Set<String> ALLOWED_REACTION_EMOJIS =
			new java.util.HashSet<>(java.util.Arrays.asList(
					"\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02",
					"\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE21",
					"thumbsup", "heart", "laugh",
					"surprise", "sad", "angry"));

	private BdfMessageContext validateMessageReaction(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 3);
		byte[] targetId = body.getRaw(1);
		checkLength(targetId, UniqueId.LENGTH);
		String emoji = body.getString(2);
		checkLength(emoji, 1, 64);
		if (!ALLOWED_REACTION_EMOJIS.contains(emoji)) {
			throw new FormatException();
		}

		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MESSAGE_REACTION);
		meta.put(MSG_KEY_TARGET_MESSAGE_ID, targetId);
		meta.put(MSG_KEY_REACTION_EMOJI, emoji);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateMessageReactionRemoved(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 3);
		byte[] targetId = body.getRaw(1);
		checkLength(targetId, UniqueId.LENGTH);
		String emoji = body.getString(2);
		checkLength(emoji, 1, 64);
		if (!ALLOWED_REACTION_EMOJIS.contains(emoji)) {
			throw new FormatException();
		}
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_REACTION_REMOVED);
		meta.put(MSG_KEY_TARGET_MESSAGE_ID, targetId);
		meta.put(MSG_KEY_REACTION_EMOJI, emoji);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateMessageEdit(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 3, 4);
		byte[] targetId = body.getRaw(1);
		checkLength(targetId, UniqueId.LENGTH);
		String text = body.getString(2);
		checkLength(text, 1, MAX_PRIVATE_MESSAGE_TEXT_LENGTH);
		if (body.size() == 4) checkLength(body.getRaw(3), BODY_SALT_LENGTH);
		if (!org.zerionproject.app.api.messaging.MessageEdits
				.isEditableText(text)) {
			throw new FormatException();
		}
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_EDIT);
		meta.put(MSG_KEY_TARGET_MESSAGE_ID, targetId);
		meta.put(MessagingConstants.MSG_KEY_EDITED_TEXT, text);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateMessageDelete(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 2);
		byte[] targetId = body.getRaw(1);
		checkLength(targetId, UniqueId.LENGTH);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_DELETE);
		meta.put(MSG_KEY_TARGET_MESSAGE_ID, targetId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateTypingIndicator(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 2);
		boolean isTyping = body.getBoolean(1);

		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, TYPING_INDICATOR);
		meta.put(MSG_KEY_IS_TYPING, isTyping);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateMeshPrekeyBundle(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 2);
		body.getRaw(1);

		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESH_PREKEY_BUNDLE);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateMeshLinkKeys(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 3);
		int length = org.zerionproject.app.api.messaging.MessagingManager
				.MESH_LINK_KEY_BYTES;
		if (body.getRaw(1).length != length
				|| body.getRaw(2).length != length) {
			throw new FormatException();
		}
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESH_LINK_KEYS);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateLinkPreviewMessage(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 5, 6);
		String text = body.getOptionalString(1);
		if (text != null) {
			checkLength(text, 0, MAX_PRIVATE_MESSAGE_TEXT_LENGTH);
			VoiceMemoFormatCheck.requireCurrentFormat(text);
			HiddenTextCheck.requireShownText(text);
		}
		String previewUrl = body.getString(2);
		checkLength(previewUrl, 1, 2048);
		checkWebUrl(previewUrl);
		String previewTitle = body.getString(3);
		checkLength(previewTitle, 1, 512);
		previewTitle = displayText(previewTitle, false);
		if (previewTitle.isEmpty()) throw new FormatException();
		String previewDescription = body.getOptionalString(4);
		if (previewDescription != null) {
			checkLength(previewDescription, 0, 1024);
			previewDescription = displayText(previewDescription, true);
			if (previewDescription.isEmpty()) previewDescription = null;
		}
		boolean hasImage = body.size() == 6 && body.getRaw(5) != null;

		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_READ, false);
		meta.put(MSG_KEY_MSG_TYPE, LINK_PREVIEW_MESSAGE);
		meta.put(MSG_KEY_HAS_TEXT, text != null);
		meta.put(MSG_KEY_PREVIEW_URL, previewUrl);
		meta.put(MSG_KEY_PREVIEW_TITLE, previewTitle);
		if (previewDescription != null) {
			meta.put(MSG_KEY_PREVIEW_DESCRIPTION, previewDescription);
		}
		meta.put(MSG_KEY_HAS_PREVIEW_IMAGE, hasImage);
		return new BdfMessageContext(meta);
	}

	public static String displayText(String s, boolean keepLineBreaks) {
		StringBuilder out = new StringBuilder(s.length());
		int i = 0;
		while (i < s.length()) {
			int cp = s.codePointAt(i);
			i += Character.charCount(cp);
			int type = Character.getType(cp);
			if (type == Character.FORMAT || type == Character.UNASSIGNED
					|| type == Character.PRIVATE_USE
					|| type == Character.SURROGATE) {
				continue;
			}
			if (type == Character.CONTROL || type == Character.LINE_SEPARATOR
					|| type == Character.PARAGRAPH_SEPARATOR) {
				if (keepLineBreaks && (cp == '\n' || cp == 0x2028
						|| cp == 0x2029)) {
					out.append('\n');
				} else if (cp == '\t' || cp == '\n' || cp == '\r') {
					out.append(' ');
				}
				continue;
			}
			out.appendCodePoint(cp);
		}
		return out.toString().trim();
	}

	static void checkWebUrl(String url) throws FormatException {
		for (int i = 0; i < url.length(); i++) {
			char c = url.charAt(i);
			if (c < 0x21 || c > 0x7E) throw new FormatException();
		}
		String lower = url.toLowerCase(Locale.ROOT);
		int hostStart;
		if (lower.startsWith("https://")) hostStart = 8;
		else if (lower.startsWith("http://")) hostStart = 7;
		else throw new FormatException();
		if (url.length() <= hostStart) throw new FormatException();
		char first = url.charAt(hostStart);
		if (first == '/' || first == '?' || first == '#'
				|| Character.isWhitespace(first)) {
			throw new FormatException();
		}
	}

	private BdfMessageContext validateGroupPost(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 7, 8);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		long epoch = body.getLong(2);
		if (epoch < 0L || epoch > 0xFFFFFFFFL) throw new FormatException();
		byte[] senderPubKey = body.getRaw(3);
		checkLength(senderPubKey, 32);
		String senderName = body.getString(4);
		checkLength(senderName, 0, MAX_MEMBER_NAME_LENGTH);
		byte[] ciphertext = body.getRaw(5);
		checkLength(ciphertext, 1, MAX_PRIVATE_MESSAGE_TEXT_LENGTH + 1024);
		byte[] recordSig = body.getRaw(6);
		checkLength(recordSig, 1, 4096);
		long autoDeleteTimer = NO_AUTO_DELETE_TIMER;
		if (body.size() == 8) {
			autoDeleteTimer = validateAutoDeleteTimer(body.getOptionalLong(7));
		}
		long ttlForSig =
				autoDeleteTimer == NO_AUTO_DELETE_TIMER ? 0L : autoDeleteTimer;
		byte[] bodyHash = crypto.hash(org.zerionproject.app.api.messaging
				.MessagingManager.GROUP_POST_BODY_HASH_LABEL, ciphertext);
		byte[] signedInput = buildGroupPostSignedInput(
				groupId, (int) epoch, senderPubKey, senderName, bodyHash,
				m.getTimestamp(), ttlForSig);
		byte[] sigToVerify = recordSig;
		if (recordSig.length == org.zerionproject.core.api.crypto
				.PostQuantumConstants.HYBRID_SIGNATURE_BYTES) {
			sigToVerify = new byte[64];
			System.arraycopy(recordSig, 0, sigToVerify, 0, 64);
		}
		verifyOrThrow(sigToVerify, SIGNING_LABEL_GROUP_POST,
				signedInput, senderPubKey);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_READ, false);
		meta.put(MSG_KEY_MSG_TYPE, GROUP_POST);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_EPOCH, epoch);
		meta.put(MSG_KEY_GROUP_SENDER_PUBKEY, senderPubKey);
		meta.put("groupSenderName", senderName);
		meta.put(org.zerionproject.app.api.messaging.MessagingManager
				.MSG_KEY_GROUP_BODY_HASH, bodyHash);
		meta.put(org.zerionproject.app.api.messaging.MessagingManager
				.MSG_KEY_GROUP_BODY_LENGTH, (long) ciphertext.length);
		meta.put(org.zerionproject.app.api.messaging.MessagingManager
				.MSG_KEY_GROUP_POST_STATE, (long) org.zerionproject.app.api
				.messaging.MessagingManager.GROUP_POST_STATE_UNDECIDED);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, recordSig);
		if (autoDeleteTimer != NO_AUTO_DELETE_TIMER) {
			meta.put(MSG_KEY_AUTO_DELETE_TIMER, autoDeleteTimer);
		}
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupMemberAdded(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 7);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		byte[] addedPubKey = body.getRaw(2);
		checkLength(addedPubKey, 32);
		String addedName = body.getString(3);
		checkLength(addedName, 1, MAX_MEMBER_NAME_LENGTH);
		long epoch = body.getLong(4);
		if (epoch < 0L || epoch > 0xFFFFFFFFL) throw new FormatException();
		long timestamp = body.getLong(5);
		byte[] sig = body.getRaw(6);
		checkLength(sig, 1, 4096);
		byte[] signedInput = membershipSignedInput(
				groupId, addedPubKey, (int) epoch, timestamp, (byte) 0x01);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, GROUP_MEMBER_ADDED);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_ADDED_PUBKEY, addedPubKey);
		meta.put(MSG_KEY_GROUP_ADDED_NAME, addedName);
		meta.put(MSG_KEY_GROUP_EPOCH, epoch);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		meta.put("groupMembershipSignedInput", signedInput);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupMemberRemoved(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 7);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		byte[] removedPubKey = body.getRaw(2);
		checkLength(removedPubKey, 32);
		long fromEpoch = body.getLong(3);
		long toEpoch = body.getLong(4);
		if (fromEpoch < 0L || toEpoch < 0L
				|| fromEpoch > 0xFFFFFFFFL || toEpoch > 0xFFFFFFFFL
				|| toEpoch != fromEpoch + 1) {
			throw new FormatException();
		}
		long timestamp = body.getLong(5);
		byte[] sig = body.getRaw(6);
		checkLength(sig, 1, 4096);
		byte[] signedInput = removedSignedInput(groupId, removedPubKey,
				(int) fromEpoch, (int) toEpoch, timestamp);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, GROUP_MEMBER_REMOVED);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_REMOVED_PUBKEY, removedPubKey);
		meta.put(MSG_KEY_GROUP_FROM_EPOCH, fromEpoch);
		meta.put(MSG_KEY_GROUP_TO_EPOCH, toEpoch);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		meta.put("groupMembershipSignedInput", signedInput);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupMemberLeft(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 6);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		byte[] leavingPubKey = body.getRaw(2);
		checkLength(leavingPubKey, 32);
		long epoch = body.getLong(3);
		if (epoch < 0L || epoch > 0xFFFFFFFFL) throw new FormatException();
		long timestamp = body.getLong(4);
		byte[] sig = body.getRaw(5);
		checkLength(sig, 1, 4096);
		byte[] signedInput = membershipSignedInput(
				groupId, leavingPubKey, (int) epoch, timestamp, (byte) 0x03);
		byte[] sigToVerify = sig;
		if (sig.length == org.zerionproject.core.api.crypto
				.PostQuantumConstants.HYBRID_SIGNATURE_BYTES) {
			sigToVerify = new byte[64];
			System.arraycopy(sig, 0, sigToVerify, 0, 64);
		}
		verifyOrThrow(sigToVerify, SIGNING_LABEL_GROUP_MEMBERSHIP,
				signedInput, leavingPubKey);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, GROUP_MEMBER_LEFT);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_LEAVING_PUBKEY, leavingPubKey);
		meta.put(MSG_KEY_GROUP_EPOCH, epoch);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		meta.put("groupMembershipSignedInput", signedInput);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupDissolved(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 5);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		long epoch = body.getLong(2);
		if (epoch < 0L || epoch > 0xFFFFFFFFL) throw new FormatException();
		long timestamp = body.getLong(3);
		byte[] sig = body.getRaw(4);
		checkLength(sig, 1, 4096);
		byte[] signedInput = dissolveSignedInput(
				groupId, (int) epoch, timestamp);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, GROUP_DISSOLVED);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_EPOCH, epoch);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		meta.put("groupMembershipSignedInput", signedInput);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupEpochCommit(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 6);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		long fromEpoch = body.getLong(2);
		long toEpoch = body.getLong(3);
		if (fromEpoch < 0L || toEpoch < 0L
				|| fromEpoch > 0xFFFFFFFFL || toEpoch > 0xFFFFFFFFL
				|| toEpoch != fromEpoch + 1) {
			throw new FormatException();
		}
		byte[] pqSeed = body.getRaw(4);
		checkLength(pqSeed, 1, 4096);
		byte[] sig = body.getRaw(5);
		checkLength(sig, 1, 4096);
		byte[] signedInput = epochCommitSignedInput(
				groupId, (int) fromEpoch, (int) toEpoch, pqSeed,
				m.getTimestamp());
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, GROUP_EPOCH_COMMIT);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_FROM_EPOCH, fromEpoch);
		meta.put(MSG_KEY_GROUP_TO_EPOCH, toEpoch);
		meta.put(MSG_KEY_GROUP_PQ_SEED, pqSeed);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		meta.put("groupEpochCommitSignedInput", signedInput);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGrouptrInviteOffer(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 8, 9);
		if (body.size() == 9) checkKeyBinding(body.getList(8));
		byte[] grouptrGroupId = body.getRaw(1);
		checkLength(grouptrGroupId, 32);
		String groupName = body.getString(2);
		checkLength(groupName, 0, MAX_GROUP_NAME_LENGTH);
		byte[] salt = body.getRaw(3);
		checkLength(salt, 32);
		String creatorName = body.getString(4);
		checkLength(creatorName, 1,
				org.zerionproject.core.api.identity.AuthorConstants
						.MAX_AUTHOR_NAME_LENGTH);
		byte[] creatorPubKey = body.getRaw(5);
		checkLength(creatorPubKey, 32);
		long timestamp = body.getLong(6);
		byte[] sig = body.getRaw(7);
		checkLength(sig, 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_READ, false);
		meta.put(MSG_KEY_MSG_TYPE,
				(long) MessageTypes.GROUPTR_INVITE_OFFER);
		meta.put(MSG_KEY_GROUP_ID, grouptrGroupId);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_NAME, groupName);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_SALT, salt);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_CREATOR_NAME,
				creatorName);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_CREATOR_PUB,
				creatorPubKey);
		meta.put("gtrInviteTimestamp", timestamp);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGrouptrInviteResponse(Message m,
			BdfList body, int kind) throws FormatException {
		if (kind == MessageTypes.GROUPTR_INVITE_ACCEPT) {
			checkSize(body, 4, 5);
			if (body.size() == 5) checkKeyBinding(body.getList(4));
		} else {
			checkSize(body, 4);
		}
		byte[] grouptrGroupId = body.getRaw(1);
		checkLength(grouptrGroupId, 32);
		long timestamp = body.getLong(2);
		byte[] sig = body.getRaw(3);
		checkLength(sig, 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) kind);
		meta.put(MSG_KEY_GROUP_ID, grouptrGroupId);
		meta.put("gtrInviteTimestamp", timestamp);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupPermissions(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 5);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		long flags = body.getLong(2);
		if (flags < 0L) throw new FormatException();
		body.getLong(3);
		byte[] sig = body.getRaw(4);
		checkLength(sig, 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) MessageTypes.GROUP_PERMISSIONS);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateInviterGrant(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 6);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		checkLength(body.getRaw(2), 32);
		if (body.getLong(3) < 0L) throw new FormatException();
		body.getLong(4);
		checkLength(body.getRaw(5), 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) MessageTypes.GROUP_INVITER_GRANT);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateIncognitoInviteAccept(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 5, 6);
		if (body.size() == 6) checkKeyBinding(body.getList(5));
		byte[] grouptrGroupId = body.getRaw(1);
		checkLength(grouptrGroupId, 32);
		long timestamp = body.getLong(2);
		String name = body.getString(3);
		checkLength(name, 1, org.zerionproject.core.api.identity
				.AuthorConstants.MAX_AUTHOR_NAME_LENGTH);
		checkIncognitoName(name);
		byte[] sig = body.getRaw(4);
		checkLength(sig, 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE,
				(long) MessageTypes.GROUPTR_INVITE_ACCEPT_INCOGNITO);
		meta.put(MSG_KEY_GROUP_ID, grouptrGroupId);
		meta.put("gtrInviteTimestamp", timestamp);
		meta.put(MessagingConstants.MSG_KEY_GTR_JOINER_NAME, name);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		return new BdfMessageContext(meta);
	}

	private static void checkIncognitoName(String name)
			throws FormatException {
		if (!GroupTrIncognitoNames.isIncognitoName(name)) {
			throw new FormatException();
		}
	}

	private BdfMessageContext validateIncognitoMemberInviteAccept(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 6, 8);
		if (body.size() == 7) throw new FormatException();
		if (body.size() == 8) {
			checkKeyBinding(body.getList(6));
			checkLength(body.getRaw(7), 32);
		}
		byte[] grouptrGroupId = body.getRaw(1);
		checkLength(grouptrGroupId, 32);
		checkLength(body.getRaw(2), 32);
		body.getLong(3);
		checkLength(body.getString(4), 1, org.zerionproject.core.api.identity
				.AuthorConstants.MAX_AUTHOR_NAME_LENGTH);
		checkIncognitoName(body.getString(4));
		checkLength(body.getRaw(5), 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE,
				(long) MessageTypes.GROUPTR_MEMBER_INVITE_ACCEPT_INCOGNITO);
		meta.put(MSG_KEY_GROUP_ID, grouptrGroupId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateMemberInviteOffer(Message m,
			BdfList body, int kind) throws FormatException {
		checkSize(body, 13, 14);
		if (body.size() == 14) checkKeyBinding(body.getList(13));
		byte[] grouptrGroupId = body.getRaw(1);
		checkLength(grouptrGroupId, 32);
		String groupName = body.getString(2);
		checkLength(groupName, 0, MAX_GROUP_NAME_LENGTH);
		byte[] salt = body.getRaw(3);
		checkLength(salt, 32);
		String creatorName = body.getString(4);
		checkLength(creatorName, 1,
				org.zerionproject.core.api.identity.AuthorConstants
						.MAX_AUTHOR_NAME_LENGTH);
		byte[] creatorPubKey = body.getRaw(5);
		checkLength(creatorPubKey, 32);
		checkLength(body.getRaw(6), org.zerionproject.core.api.crypto
				.PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES);
		byte[] inviterPubKey = body.getRaw(7);
		checkLength(inviterPubKey, 32);
		if (body.getLong(8) < 0L) throw new FormatException();
		body.getLong(9);
		checkLength(body.getRaw(10), 1, 4096);
		long timestamp = body.getLong(11);
		checkLength(body.getRaw(12), 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_READ, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) kind);
		meta.put(MSG_KEY_GROUP_ID, grouptrGroupId);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_NAME, groupName);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_SALT, salt);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_CREATOR_NAME,
				creatorName);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_CREATOR_PUB,
				creatorPubKey);
		meta.put(MessagingConstants.MSG_KEY_GTR_INVITE_INVITER_PUB,
				inviterPubKey);
		meta.put("gtrInviteTimestamp", timestamp);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateMemberInviteResponse(Message m,
			BdfList body, int kind) throws FormatException {
		if (kind == MessageTypes.GROUPTR_MEMBER_INVITE_ACCEPT) {
			checkSize(body, 5, 7);
			if (body.size() == 6) throw new FormatException();
			if (body.size() == 7) {
				checkKeyBinding(body.getList(5));
				checkLength(body.getRaw(6), 32);
			}
		} else {
			checkSize(body, 5);
		}
		byte[] grouptrGroupId = body.getRaw(1);
		checkLength(grouptrGroupId, 32);
		checkLength(body.getRaw(2), 32);
		body.getLong(3);
		checkLength(body.getRaw(4), 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) kind);
		meta.put(MSG_KEY_GROUP_ID, grouptrGroupId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateJoinRequest(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 9, 10);
		if (body.size() == 10) checkLength(body.getRaw(9), 32);
		byte[] grouptrGroupId = body.getRaw(1);
		checkLength(grouptrGroupId, 32);
		checkLength(body.getRaw(2), 32);
		checkLength(body.getString(3), 1,
				org.zerionproject.core.api.identity.AuthorConstants
						.MAX_AUTHOR_NAME_LENGTH);
		checkLength(body.getRaw(4), org.zerionproject.core.api.crypto
				.PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES);
		body.getLong(5);
		checkLength(body.getRaw(6), 1, 4096);
		body.getLong(7);
		checkLength(body.getRaw(8), 1, 4096);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) MessageTypes.GROUPTR_JOIN_REQUEST);
		meta.put(MSG_KEY_GROUP_ID, grouptrGroupId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateKeyBinding(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 3);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		checkKeyBinding(body.getList(2));
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) MessageTypes.GROUP_KEY_BINDING);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateKeyProbe(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 2);
		BdfList entries = body.getList(1);
		checkSize(entries, 1, MAX_PROBE_ENTRIES);
		for (int i = 0; i < entries.size(); i++) {
			BdfList entry = entries.getList(i);
			checkSize(entry, 3);
			checkLength(entry.getRaw(0), 32);
			checkLength(entry.getRaw(1), 32);
			int sealed = entry.getRaw(2).length;
			if (sealed != SEALED_BINDING_BYTES
					&& sealed != SEALED_BINDING_V2_BYTES) {
				throw new FormatException();
			}
		}
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, (long) MessageTypes.GROUP_KEY_PROBE);
		return new BdfMessageContext(meta);
	}

	static final int MAX_PROBE_ENTRIES = 16;
	static final int MAX_DEPARTED = 16;
	static final int SEALED_BINDING_BYTES = 32 + org.zerionproject.core.api
			.crypto.PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES + 8
			+ 2 * org.zerionproject.core.api.crypto.PostQuantumConstants
			.HYBRID_SIGNATURE_BYTES + 16;
	static final int SEALED_BINDING_V2_BYTES = SEALED_BINDING_BYTES
			- org.zerionproject.core.api.crypto.PostQuantumConstants
			.HYBRID_SIGNATURE_BYTES;

	static void checkGroupSecret(BdfList secret) throws FormatException {
		checkSize(secret, 4);
		if (secret.getLong(0) < 0L) throw new FormatException();
		checkLength(secret.getRaw(1), 32);
		BdfList departed = secret.getList(2);
		checkSize(departed, 0, MAX_DEPARTED);
		for (int i = 0; i < departed.size(); i++) {
			checkLength(departed.getRaw(i), 33);
		}
		checkLength(secret.getRaw(3), org.zerionproject.core.api.crypto
				.PostQuantumConstants.HYBRID_SIGNATURE_BYTES);
	}

	static void checkKeyBinding(BdfList binding) throws FormatException {
		checkSize(binding, 5);
		checkLength(binding.getRaw(0), 32);
		checkLength(binding.getRaw(1), org.zerionproject.core.api.crypto
				.PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES);
		if (binding.getLong(2) < 0L) throw new FormatException();
		int identitySig = binding.getRaw(3).length;
		if (identitySig != 0 && identitySig != org.zerionproject.core.api
				.crypto.PostQuantumConstants.HYBRID_SIGNATURE_BYTES) {
			throw new FormatException();
		}
		checkLength(binding.getRaw(4), org.zerionproject.core.api.crypto
				.PostQuantumConstants.HYBRID_SIGNATURE_BYTES);
	}

	private void verifyOrThrow(byte[] sig, String label, byte[] signed,
			byte[] pubKey) throws FormatException {
		org.zerionproject.core.api.crypto.PublicKey p =
				new org.zerionproject.core.api.crypto.SignaturePublicKey(
						pubKey);
		try {
			boolean ok = crypto.verifySignature(sig, label, signed, p);
			if (!ok) throw new FormatException();
		} catch (java.security.GeneralSecurityException e) {
			throw new FormatException();
		}
	}

	private byte[] buildGroupPostSignedInput(byte[] groupId, int epoch,
			byte[] senderPubKey, String senderName, byte[] ctHash,
			long timestamp, long ttlMs) {
		byte[] nameHash = crypto.hash(
				"org.zerionproject/GROUP_POST_NAME",
				senderName.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		byte[] out = new byte[32 + 4 + 32 + nameHash.length
				+ ctHash.length + 8 + 8];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 4; i++) {
			out[32 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		System.arraycopy(senderPubKey, 0, out, 36, 32);
		System.arraycopy(nameHash, 0, out, 68, nameHash.length);
		int off = 68 + nameHash.length;
		System.arraycopy(ctHash, 0, out, off, ctHash.length);
		off += ctHash.length;
		for (int i = 0; i < 8; i++) {
			out[off + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		off += 8;
		for (int i = 0; i < 8; i++) {
			out[off + i] = (byte) (ttlMs >>> ((7 - i) * 8));
		}
		return out;
	}

	private byte[] membershipSignedInput(byte[] groupId, byte[] targetPubKey,
			int epoch, long timestamp, byte action) {
		byte[] out = new byte[32 + 32 + 4 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		System.arraycopy(targetPubKey, 0, out, 32, 32);
		for (int i = 0; i < 4; i++) {
			out[64 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[68 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[76] = action;
		return out;
	}

	private byte[] removedSignedInput(byte[] groupId, byte[] removedPubKey,
			int fromEpoch, int toEpoch, long timestamp) {
		byte[] out = new byte[32 + 32 + 4 + 4 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		System.arraycopy(removedPubKey, 0, out, 32, 32);
		for (int i = 0; i < 4; i++) {
			out[64 + i] = (byte) (fromEpoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 4; i++) {
			out[68 + i] = (byte) (toEpoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[72 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[80] = (byte) 0x02;
		return out;
	}

	private byte[] dissolveSignedInput(byte[] groupId, int epoch,
			long timestamp) {
		byte[] out = new byte[32 + 4 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 4; i++) {
			out[32 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[36 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[44] = (byte) 0x04;
		return out;
	}

	private BdfMessageContext validateGroupRoleChanged(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 7);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		byte[] targetPubKey = body.getRaw(2);
		checkLength(targetPubKey, 32);
		long newRole = body.getLong(3);
		if (newRole < 0L || newRole > 2L) throw new FormatException();
		long epoch = body.getLong(4);
		if (epoch < 0L || epoch > 0xFFFFFFFFL) throw new FormatException();
		long timestamp = body.getLong(5);
		byte[] sig = body.getRaw(6);
		checkLength(sig, 1, 4096);
		byte[] signedInput = roleChangedSignedInput(groupId, targetPubKey,
				(int) newRole, (int) epoch, timestamp);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, GROUP_MEMBER_ROLE_CHANGED);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_TARGET_PUBKEY, targetPubKey);
		meta.put(MSG_KEY_GROUP_NEW_ROLE, newRole);
		meta.put(MSG_KEY_GROUP_EPOCH, epoch);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		meta.put("groupMembershipSignedInput", signedInput);
		return new BdfMessageContext(meta);
	}

	private byte[] roleChangedSignedInput(byte[] groupId,
			byte[] targetPubKey, int newRole, int epoch, long timestamp) {
		byte[] out = new byte[32 + 32 + 1 + 4 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		System.arraycopy(targetPubKey, 0, out, 32, 32);
		out[64] = (byte) newRole;
		for (int i = 0; i < 4; i++) {
			out[65 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[69 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[77] = (byte) 0x06;
		return out;
	}

	private BdfMessageContext validateGroupSettings(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 5);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		long timer = body.getLong(2);
		if (timer != 0L) validateAutoDeleteTimer(timer);
		long timestamp = body.getLong(3);
		byte[] sig = body.getRaw(4);
		checkLength(sig, 1, 4096);
		byte[] signedInput = groupSettingsSignedInput(groupId, timer,
				timestamp);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.GROUP_SETTINGS);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_TIMER, timer);
		meta.put(MSG_KEY_GROUP_SETTINGS_TIMESTAMP, timestamp);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		meta.put("groupMembershipSignedInput", signedInput);
		return new BdfMessageContext(meta);
	}

	private BdfMessageContext validateGroupPostDelete(Message m, BdfList body)
			throws FormatException {
		checkSize(body, 7);
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		long epoch = body.getLong(2);
		if (epoch < 0L || epoch > 0xFFFFFFFFL) throw new FormatException();
		byte[] senderPubKey = body.getRaw(3);
		checkLength(senderPubKey, 32);
		byte[] targetPostId = body.getRaw(4);
		checkLength(targetPostId, 32);
		long timestamp = body.getLong(5);
		byte[] sig = body.getRaw(6);
		checkLength(sig, org.zerionproject.core.api.crypto.PostQuantumConstants
				.HYBRID_SIGNATURE_BYTES);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.GROUP_POST_DELETE);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_EPOCH, epoch);
		meta.put(MSG_KEY_GROUP_SENDER_PUBKEY, senderPubKey);
		meta.put(MessagingConstants.MSG_KEY_GROUP_TARGET_POST_ID, targetPostId);
		meta.put(MessagingConstants.MSG_KEY_GROUP_RECORD_TIMESTAMP, timestamp);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		return new BdfMessageContext(meta);
	}

	static byte[] groupSettingsSignedInput(byte[] groupId, long timer,
			long timestamp) {
		byte[] out = new byte[32 + 8 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 8; i++) {
			out[32 + i] = (byte) (timer >>> ((7 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[40 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[48] = (byte) 0x08;
		return out;
	}

	private BdfMessageContext validateGroupMemberListSnapshot(Message m,
			BdfList body) throws FormatException {
		checkSize(body, 6, 7);
		if (body.size() == 7) checkGroupSecret(body.getList(6));
		byte[] groupId = body.getRaw(1);
		checkLength(groupId, 32);
		long epoch = body.getLong(2);
		if (epoch < 0L || epoch > 0xFFFFFFFFL) throw new FormatException();
		long timestamp = body.getLong(3);
		BdfList memberList = body.getList(4);
		checkSize(memberList, 0, 256);
		byte[] memberCanonical =
				new byte[memberList.size() * (32 + 1 + 4)];
		int off = 0;
		for (int i = 0; i < memberList.size(); i++) {
			BdfList m2 = memberList.getList(i);
			checkSize(m2, 5);
			byte[] pk = m2.getRaw(0);
			checkLength(pk, 32);
			String name = m2.getString(1);
			checkLength(name, 0, MAX_MEMBER_NAME_LENGTH);
			long joinedAt = m2.getLong(2);
			if (joinedAt < 0L) throw new FormatException();
			long joinedAtEpoch = m2.getLong(3);
			if (joinedAtEpoch < 0L || joinedAtEpoch > 0xFFFFFFFFL) {
				throw new FormatException();
			}
			long role = m2.getLong(4);
			if (role < 0L || role > 2L) throw new FormatException();
			System.arraycopy(pk, 0, memberCanonical, off, 32);
			memberCanonical[off + 32] = (byte) role;
			int je = (int) joinedAtEpoch;
			for (int j = 0; j < 4; j++) {
				memberCanonical[off + 33 + j] =
						(byte) (je >>> ((3 - j) * 8));
			}
			off += 37;
		}
		byte[] sig = body.getRaw(5);
		checkLength(sig, 1, 4096);
		byte[] signedInput = snapshotSignedInput(groupId, (int) epoch,
				timestamp, memberCanonical);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, m.getTimestamp());
		meta.put(MSG_KEY_LOCAL, false);
		meta.put(MSG_KEY_MSG_TYPE, GROUP_MEMBER_LIST_SNAPSHOT);
		meta.put(MSG_KEY_GROUP_ID, groupId);
		meta.put(MSG_KEY_GROUP_EPOCH, epoch);
		meta.put(MSG_KEY_GROUP_MEMBER_LIST, memberCanonical);
		meta.put(MSG_KEY_GROUP_RECORD_SIG, sig);
		meta.put("groupMembershipSignedInput", signedInput);
		return new BdfMessageContext(meta);
	}

	private byte[] snapshotSignedInput(byte[] groupId, int epoch,
			long timestamp, byte[] memberCanonical) {
		byte[] mlHash = crypto.hash(
				"org.zerionproject/GROUP_MEMBER_LIST",
				memberCanonical);
		byte[] out = new byte[32 + 4 + 8 + mlHash.length + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 4; i++) {
			out[32 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[36 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		System.arraycopy(mlHash, 0, out, 44, mlHash.length);
		out[44 + mlHash.length] = (byte) 0x07;
		return out;
	}

	private byte[] epochCommitSignedInput(byte[] groupId, int fromEpoch,
			int toEpoch, byte[] pqSeed, long timestamp) {
		byte[] seedHash = crypto.hash(
				"org.zerionproject/GROUP_EPOCH_SEED", pqSeed);
		byte[] out = new byte[32 + 4 + 4 + seedHash.length + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 4; i++) {
			out[32 + i] = (byte) (fromEpoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 4; i++) {
			out[36 + i] = (byte) (toEpoch >>> ((3 - i) * 8));
		}
		System.arraycopy(seedHash, 0, out, 40, seedHash.length);
		int off = 40 + seedHash.length;
		for (int i = 0; i < 8; i++) {
			out[off + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[off + 8] = (byte) 0x05;
		return out;
	}
}
