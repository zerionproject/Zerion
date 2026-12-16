package org.zerionproject.app.messaging;

import org.zerionproject.app.api.messaging.SenderTime;
import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.UniqueId;
import org.zerionproject.core.api.cleanup.CleanupHook;
import org.zerionproject.core.api.client.ClientHelper;
import org.zerionproject.core.api.client.ContactGroupFactory;
import org.zerionproject.core.api.client.MessageDictionaryVisitor;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager.ContactHook;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.data.BdfDictionary;
import org.zerionproject.core.api.data.BdfEntry;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.data.MetadataParser;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.MessageDeletedException;
import org.zerionproject.core.api.db.Metadata;
import org.zerionproject.core.api.db.NoSuchMessageException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager.OpenDatabaseHook;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.util.StringUtils;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.Group.Visibility;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.InvalidMessageException;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.UserMessageMarker;
import org.zerionproject.core.api.sync.event.MessagesSentEvent;
import org.zerionproject.core.api.sync.event.MessagesAckedEvent;
import org.zerionproject.core.api.sync.MessageStatus;
import org.zerionproject.core.api.sync.validation.IncomingMessageHook;
import org.zerionproject.core.api.sync.validation.MessageState;
import org.zerionproject.core.api.versioning.ClientVersioningManager;
import org.zerionproject.core.api.versioning.ClientVersioningManager.ClientVersioningHook;
import org.zerionproject.app.api.attachment.Attachment;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.app.api.attachment.AttachmentNotYetAvailableException;
import org.zerionproject.app.api.attachment.FileTooBigException;
import org.zerionproject.app.api.messaging.MessageTooLargeException;
import org.zerionproject.app.api.autodelete.AutoDeleteManager;
import org.zerionproject.app.api.autodelete.event.ConversationMessagesDeletedEvent;
import org.zerionproject.app.api.client.MessageTracker;
import org.zerionproject.app.api.client.MessageTracker.GroupCount;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.conversation.ConversationManager.ConversationClient;
import org.zerionproject.app.api.conversation.ConversationMessageHeader;
import org.zerionproject.app.api.conversation.DeletionResult;
import org.zerionproject.app.api.messaging.LinkPreview;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.PinnedMessage;
import org.zerionproject.app.api.messaging.PrivateMessage;
import org.zerionproject.app.api.messaging.PrivateMessageFormat;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.zerionproject.app.api.messaging.VoiceSignal;
import org.zerionproject.app.api.messaging.VoiceSignalHeader;
import org.zerionproject.app.api.messaging.VoiceSignalType;
import org.zerionproject.app.api.messaging.MessageEdits;
import org.zerionproject.app.api.messaging.ViewOnceMedia;
import org.zerionproject.app.api.messaging.ViewOnceNotSupportedException;
import org.zerionproject.app.attachment.AttachmentReaderImpl;
import org.zerionproject.app.api.messaging.event.AttachmentReceivedEvent;
import org.zerionproject.app.api.messaging.event.MessageDeletedForEveryoneEvent;
import org.zerionproject.app.api.messaging.event.PrivateMessageEditedEvent;
import org.zerionproject.app.api.messaging.event.PrekeyBundleReceivedEvent;
import org.zerionproject.app.api.messaging.event.PinnedMessageChangedEvent;
import org.zerionproject.app.api.messaging.event.PrivateMessageReceivedEvent;
import org.zerionproject.app.api.messaging.event.ReactionReceivedEvent;
import org.zerionproject.app.api.messaging.event.TypingIndicatorReceivedEvent;
import org.zerionproject.app.api.messaging.event.ViewOnceOpenedEvent;
import org.zerionproject.app.api.messaging.event.VoiceSignalReceivedEvent;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.UUID;
import javax.annotation.concurrent.Immutable;
import javax.inject.Inject;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static org.zerionproject.core.api.client.ContactGroupConstants.GROUP_KEY_CONTACT_ID;
import static org.zerionproject.core.api.data.BdfDictionary.NULL_VALUE;
import static org.zerionproject.core.api.sync.SyncConstants.MAX_DELIVERABLE_MESSAGE_BODY_LENGTH;
import static org.zerionproject.core.util.StringUtils.utf8IsTooLong;
import static org.zerionproject.app.api.messaging.MessagingConstants.MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH;
import static org.zerionproject.core.api.sync.validation.IncomingMessageHook.DeliveryAction.ACCEPT_DO_NOT_SHARE;
import static org.zerionproject.core.util.IoUtils.copyAndClose;
import static org.zerionproject.app.api.attachment.MediaConstants.MSG_KEY_CONTENT_TYPE;
import static org.zerionproject.app.api.attachment.MediaConstants.MSG_KEY_DESCRIPTOR_LENGTH;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;
import static org.zerionproject.app.api.messaging.PrivateMessageFormat.TEXT_IMAGES;
import static org.zerionproject.app.api.messaging.PrivateMessageFormat.TEXT_IMAGES_AUTO_DELETE;
import static org.zerionproject.app.api.messaging.PrivateMessageFormat.TEXT_IMAGES_CHUNKED;
import static org.zerionproject.app.api.messaging.PrivateMessageFormat.TEXT_IMAGES_SALTED;
import static org.zerionproject.app.api.messaging.PrivateMessageFormat.TEXT_ONLY;
import static org.zerionproject.app.client.MessageTrackerConstants.MSG_KEY_READ;
import static org.zerionproject.app.messaging.MessageTypes.ATTACHMENT;
import static org.zerionproject.app.messaging.MessageTypes.ATTACHMENT_CHUNK;
import static org.zerionproject.app.messaging.MessageTypes.ATTACHMENT_MANIFEST;
import static org.zerionproject.app.messaging.MessageTypes.PRIVATE_MESSAGE;
import static org.zerionproject.app.messaging.MessagingConstants.BODY_SALT_LENGTH;
import static org.zerionproject.app.messaging.MessagingConstants.MISSING_ATTACHMENT_CLEANUP_DURATION_MS;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_ATTACHMENT_HEADERS;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_RECEIVED_AHEAD;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_AUTO_DELETE_TIMER;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_EDITED_AT;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_EDITED_TEXT;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_HAS_TEXT;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_IS_TYPING;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_LOCAL;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_MESH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_MESH_STATE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_MESH_SENDER_ID;
import static org.zerionproject.app.api.messaging.MessagingManager.MESH_STATE_PENDING;
import static org.zerionproject.app.api.messaging.MessagingManager.MESH_STATE_SENT;
import static org.zerionproject.app.api.messaging.MessagingManager.MESH_STATE_DELIVERED;
import static org.zerionproject.app.api.messaging.MessagingManager.MSG_KEY_GROUP_RECEIVED_AT;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_MSG_TYPE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_ORIGINAL_KEPT;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_CHUNK_DATA_LENGTH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_MANIFEST_ID;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_HAS_PREVIEW_IMAGE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_PREVIEW_DESCRIPTION;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_PREVIEW_TITLE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_PREVIEW_URL;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_REACTION_EMOJI;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_REPLY_TO_ID;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_TARGET_MESSAGE_ID;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_TIMESTAMP;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_VIEW_ONCE;
import static org.zerionproject.app.messaging.MessagingConstants.GROUP_KEY_PINNED_AT;
import static org.zerionproject.app.messaging.MessagingConstants.GROUP_KEY_PINNED_LOCAL;
import static org.zerionproject.app.messaging.MessagingConstants.GROUP_KEY_PINNED_MESSAGE_ID;
import static org.zerionproject.app.messaging.MessagingConstants.GROUP_KEY_PINNED_RECORD_ID;
import static org.zerionproject.app.messaging.MessagingConstants.SECRET_NOTE_PREFIX;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_VIEW_ONCE_CLEARED;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_VIEW_ONCE_OPENED;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_VIEW_ONCE_PENDING;

@Immutable
@NotNullByDefault
class MessagingManagerImpl implements MessagingManager, IncomingMessageHook,
		ConversationClient, OpenDatabaseHook, ContactHook,
		ClientVersioningHook, CleanupHook {

	@Nullable
	private volatile org.zerionproject.app.api.messaging.InvitationCards
			invitationCards;
	@Nullable
	private volatile org.zerionproject.app.api.messaging.ConversationRemoval
			conversationRemoval;
	private final DatabaseComponent db;
	private final ClientHelper clientHelper;
	private final MetadataParser metadataParser;
	private final ConversationManager conversationManager;
	private final MessageTracker messageTracker;
	private final ClientVersioningManager clientVersioningManager;
	private final ContactGroupFactory contactGroupFactory;
	private final AutoDeleteManager autoDeleteManager;
	private final StreamingAttachmentWriter streamingAttachmentWriter;
	private final IdentityManager identityManager;
	private final PrivateMessageValidator privateMessageValidator;
	private final CryptoComponent crypto;
	private final Clock clock;
	private final UserMessageMarker userMessages;
	private final VoiceMemoLinks voiceLinks;

	MessagingManagerImpl(
			DatabaseComponent db,
			ClientHelper clientHelper,
			ClientVersioningManager clientVersioningManager,
			MetadataParser metadataParser,
			ConversationManager conversationManager,
			MessageTracker messageTracker,
			ContactGroupFactory contactGroupFactory,
			AutoDeleteManager autoDeleteManager,
			StreamingAttachmentWriter streamingAttachmentWriter,
			IdentityManager identityManager,
			PrivateMessageValidator privateMessageValidator,
			CryptoComponent crypto, UserMessageMarker userMessages) {
		this(db, clientHelper, clientVersioningManager, metadataParser,
				conversationManager, messageTracker, contactGroupFactory,
				autoDeleteManager, streamingAttachmentWriter, identityManager,
				privateMessageValidator, crypto, userMessages, new Clock() {
					@Override
					public long currentTimeMillis() {
						return System.currentTimeMillis();
					}

					@Override
					public void sleep(long milliseconds)
							throws InterruptedException {
						Thread.sleep(milliseconds);
					}
				});
	}

	@Inject
	MessagingManagerImpl(
			DatabaseComponent db,
			ClientHelper clientHelper,
			ClientVersioningManager clientVersioningManager,
			MetadataParser metadataParser,
			ConversationManager conversationManager,
			MessageTracker messageTracker,
			ContactGroupFactory contactGroupFactory,
			AutoDeleteManager autoDeleteManager,
			StreamingAttachmentWriter streamingAttachmentWriter,
			IdentityManager identityManager,
			PrivateMessageValidator privateMessageValidator,
			CryptoComponent crypto,
			UserMessageMarker userMessages,
			Clock clock) {
		this.db = db;
		this.clientHelper = clientHelper;
		this.metadataParser = metadataParser;
		this.conversationManager = conversationManager;
		this.messageTracker = messageTracker;
		this.clientVersioningManager = clientVersioningManager;
		this.contactGroupFactory = contactGroupFactory;
		this.autoDeleteManager = autoDeleteManager;
		this.streamingAttachmentWriter = streamingAttachmentWriter;
		this.identityManager = identityManager;
		this.privateMessageValidator = privateMessageValidator;
		this.crypto = crypto;
		this.clock = clock;
		this.userMessages = userMessages;
		voiceLinks = new VoiceMemoLinks(clientHelper, db);
	}

	@Override
	public GroupCount getGroupCount(Transaction txn, ContactId contactId)
			throws DbException {
		Contact contact = db.getContact(txn, contactId);
		GroupId groupId = getContactGroup(contact).getId();
		return messageTracker.getGroupCount(txn, groupId);
	}

	@Override
	public void onDatabaseOpened(Transaction txn) throws DbException {
		Group localGroup = contactGroupFactory.createLocalGroup(CLIENT_ID,
				MAJOR_VERSION);
		if (db.containsGroup(txn, localGroup.getId())) {
			purgeStaleEphemeralMessages(txn);
			startOrphanAttachmentTimers(txn);
			eraseKeptOriginals(txn);
			clearDeliveredViewOnce(txn);
			return;
		}
		db.addGroup(txn, localGroup);
		for (Contact c : db.getContacts(txn)) addingContact(txn, c);
		markOriginalsChecked(txn);
	}

	private static final long EPHEMERAL_PURGE_AGE_MS = 5 * 60 * 1000;

	private void startEphemeralCleanupTimer(Transaction txn, MessageId id)
			throws DbException {
		try {
			db.setCleanupTimerDuration(txn, id, EPHEMERAL_PURGE_AGE_MS);
			db.startCleanupTimer(txn, id);
		} catch (NoSuchMessageException e) {
		}
	}

	private void purgeStaleEphemeralMessages(Transaction txn)
			throws DbException {
		try {
			long cutoff = System.currentTimeMillis() - EPHEMERAL_PURGE_AGE_MS;
			for (Contact c : db.getContacts(txn)) {
				GroupId gId = getContactGroup(c).getId();
				purgeByType(txn, gId, MessageTypes.VOICE_SIGNAL, cutoff);
				purgeByType(txn, gId, MessageTypes.TYPING_INDICATOR, cutoff);
			}
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private void startOrphanAttachmentTimers(Transaction txn)
			throws DbException {
		try {
			for (Contact c : db.getContacts(txn)) {
				GroupId g = getContactGroup(c).getId();
				BdfDictionary queryPm = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MSG_TYPE, PRIVATE_MESSAGE));
				Set<MessageId> owned = new HashSet<>();
				Map<MessageId, BdfDictionary> pms = clientHelper
						.getMessageMetadataAsDictionary(txn, g, queryPm);
				for (BdfDictionary meta : pms.values()) {
					for (AttachmentHeader h :
							parseAttachmentHeaders(g, meta)) {
						owned.add(h.getMessageId());
					}
				}
				Set<MessageId> ownedChunks = new HashSet<>();
				BdfDictionary queryManifest = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MSG_TYPE, ATTACHMENT_MANIFEST));
				for (MessageId manifestId :
						clientHelper.getMessageIds(txn, g, queryManifest)) {
					if (owned.contains(manifestId)) {
						ownedChunks.addAll(
								getManifestChunkIds(txn, manifestId));
					} else {
						startOrphanTimer(txn, manifestId);
					}
				}
				BdfDictionary queryLegacy = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MSG_TYPE, ATTACHMENT));
				for (MessageId id :
						clientHelper.getMessageIds(txn, g, queryLegacy)) {
					if (!owned.contains(id)) startOrphanTimer(txn, id);
				}
				BdfDictionary queryChunk = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MSG_TYPE, ATTACHMENT_CHUNK));
				for (MessageId id :
						clientHelper.getMessageIds(txn, g, queryChunk)) {
					if (!ownedChunks.contains(id)) startOrphanTimer(txn, id);
				}
			}
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private void startOrphanTimer(Transaction txn, MessageId id)
			throws DbException {
		try {
			db.setCleanupTimerDuration(txn, id,
					MISSING_ATTACHMENT_CLEANUP_DURATION_MS);
			db.startCleanupTimer(txn, id);
		} catch (NoSuchMessageException e) {
		}
	}

	private void purgeByType(Transaction txn, GroupId groupId,
			int messageType, long cutoff)
			throws DbException, FormatException {
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, messageType));
		Map<MessageId, BdfDictionary> matches =
				clientHelper.getMessageMetadataAsDictionary(
						txn, groupId, query);
		for (Map.Entry<MessageId, BdfDictionary> entry :
				matches.entrySet()) {
			long timestamp = entry.getValue().getLong(MSG_KEY_TIMESTAMP, 0L);
			if (timestamp >= cutoff) continue;
			try {
				db.removeMessage(txn, entry.getKey());
			} catch (NoSuchMessageException ignored) {
			}
		}
	}

	@Override
	public void addingContact(Transaction txn, Contact c) throws DbException {
		Group g = getContactGroup(c);
		db.addGroup(txn, g);
		Visibility client = clientVersioningManager.getClientVisibility(txn,
				c.getId(), CLIENT_ID, MAJOR_VERSION);
		db.setGroupVisibility(txn, c.getId(), g.getId(), client);
		clientHelper.setContactId(txn, g.getId(), c.getId());
		messageTracker.initializeGroupCount(txn, g.getId());
	}

	@Override
	public Group getContactGroup(Contact c) {
		return contactGroupFactory.createContactGroup(CLIENT_ID,
				MAJOR_VERSION, c);
	}

	@Override
	public void removingContact(Transaction txn, Contact c) throws DbException {
		forgetOpenedSecretNotes(txn, c.getId());
		Group g = getContactGroup(c);
		org.zerionproject.app.api.messaging.ConversationRemoval removal =
				conversationRemoval;
		if (removal != null) removal.removing(txn, c, g.getId());
		db.removeGroup(txn, g);
	}

	@Override
	public void onClientVisibilityChanging(Transaction txn, Contact c,
			Visibility v) throws DbException {
		Group g = getContactGroup(c);
		db.setGroupVisibility(txn, c.getId(), g.getId(), v);
	}

	@Override
	public DeliveryAction incomingMessage(Transaction txn, Message m,
			Metadata meta) throws DbException, InvalidMessageException {
		try {
			BdfDictionary metaDict = metadataParser.parse(meta);
			dispatchIncoming(txn, m, metaDict);
		} catch (FormatException e) {
			throw new InvalidMessageException(e);
		}
		return ACCEPT_DO_NOT_SHARE;
	}

	private void dispatchIncoming(Transaction txn, Message m,
			BdfDictionary metaDict)
			throws DbException, FormatException, InvalidMessageException {
		{
			Integer messageType = metaDict.getOptionalInt(MSG_KEY_MSG_TYPE);
			if (messageType == null) {
				incomingPrivateMessage(txn, m, metaDict, true, emptyList());
			} else if (messageType == PRIVATE_MESSAGE) {
				boolean hasText = metaDict.getBoolean(MSG_KEY_HAS_TEXT);
				List<AttachmentHeader> headers =
						parseAttachmentHeaders(m.getGroupId(), metaDict);
				incomingPrivateMessage(txn, m, metaDict, hasText, headers);
			} else if (messageType == ATTACHMENT) {
				incomingAttachment(txn, m);
			} else if (messageType == ATTACHMENT_MANIFEST) {
				incomingAttachmentManifest(txn, m);
			} else if (messageType == ATTACHMENT_CHUNK) {
				incomingAttachmentChunk(txn, m);
			} else if (messageType == MessageTypes.VOICE_SIGNAL) {
				incomingVoiceSignal(txn, m, metaDict);
			} else if (messageType == MessageTypes.MESSAGE_REACTION) {
				incomingReaction(txn, m, metaDict);
			} else if (messageType == MessageTypes.MESSAGE_REACTION_REMOVED) {
				incomingReactionRemoved(txn, m, metaDict);
			} else if (messageType == MessageTypes.TYPING_INDICATOR) {
				incomingTypingIndicator(txn, m, metaDict);
			} else if (messageType == MessageTypes.MESSAGE_EDIT) {
				incomingMessageEdit(txn, m, metaDict);
			} else if (messageType == MessageTypes.MESSAGE_DELETE) {
				incomingMessageDelete(txn, m, metaDict);
			} else if (messageType == MessageTypes.VIEW_ONCE_OPENED) {
				incomingViewOnceOpened(txn, m, metaDict);
			} else if (messageType == MessageTypes.MESSAGE_PIN) {
				incomingMessagePin(txn, m, metaDict);
			} else if (messageType == MessageTypes.GROUP_PIN) {
				incomingGroupPin(txn, m, metaDict);
			} else if (messageType == MessageTypes.LINK_PREVIEW_MESSAGE) {
				incomingLinkPreviewMessage(txn, m, metaDict);
			} else if (messageType == MessageTypes.MESH_PREKEY_BUNDLE) {
				incomingPrekeyBundle(txn, m);
			} else if (messageType == MessageTypes.MESH_LINK_KEYS) {
				incomingMeshLinkKeys(txn, m);
			} else if (messageType == MessageTypes.GROUP_POST) {
				incomingGroupPost(txn, m, metaDict);
			} else if (messageType == MessageTypes.GROUP_MEMBER_ADDED
					|| messageType == MessageTypes.GROUP_MEMBER_REMOVED
					|| messageType == MessageTypes.GROUP_MEMBER_LEFT
					|| messageType == MessageTypes.GROUP_DISSOLVED
					|| messageType ==
							MessageTypes.GROUP_MEMBER_ROLE_CHANGED) {
				incomingGroupMembership(txn, m, metaDict, messageType);
			} else if (messageType == MessageTypes.GROUP_EPOCH_COMMIT) {
				incomingGroupEpochCommit(txn, m, metaDict);
			} else if (messageType ==
					MessageTypes.GROUP_MEMBER_LIST_SNAPSHOT) {
				incomingGroupMemberListSnapshot(txn, m, metaDict);
			} else if (messageType == MessageTypes.GROUP_SETTINGS) {
				incomingGroupSettings(txn, m, metaDict);
			} else if (messageType == MessageTypes.GROUP_POST_DELETE) {
				incomingGroupPostDelete(txn, m, metaDict);
			} else if (messageType == MessageTypes.GROUPTR_INVITE_OFFER) {
				incomingGrouptrInviteOffer(txn, m, metaDict);
			} else if (messageType == MessageTypes.GROUPTR_INVITE_ACCEPT
					|| messageType == MessageTypes.GROUPTR_INVITE_DECLINE
					|| messageType
					== MessageTypes.GROUPTR_INVITE_ACCEPT_INCOGNITO) {
				incomingGrouptrInviteResponse(txn, m, metaDict, messageType);
			} else if (isMemberInviteRecordType(messageType)) {
				incomingMemberInviteRecord(txn, m, messageType);
			} else if (messageType == MessageTypes.GROUP_RELAY_REQUEST
					|| messageType == MessageTypes.GROUP_MEMBER_KEYS) {
				incomingGroupRelayRecord(txn, m, messageType);
			} else {
				throw new InvalidMessageException();
			}
		}
	}

	private void incomingPrivateMessage(Transaction txn, Message m,
			BdfDictionary meta, boolean hasText, List<AttachmentHeader> headers)
			throws DbException, FormatException, InvalidMessageException {
		GroupId groupId = m.getGroupId();
		Map<MessageId, BdfDictionary> controls =
				controlRecordsFor(txn, groupId, m.getId().getBytes());
		if (containsRemoteDelete(controls)) {
			throw new InvalidMessageException();
		}
		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		long shownTime = noteIfAhead(txn, m.getId(), timestamp);
		boolean local = meta.getBoolean(MSG_KEY_LOCAL);
		boolean read = meta.getBoolean(MSG_KEY_READ);
		ContactId contactId = getContactId(txn, groupId);
		boolean carriesTimer = meta.getOptionalInt(MSG_KEY_MSG_TYPE) != null;
		long timer = meta.getLong(MSG_KEY_AUTO_DELETE_TIMER,
				NO_AUTO_DELETE_TIMER);
		VoiceMemoFormatCheck.Part part = hasText
				? voiceLinks.partOf(txn, m, meta) : null;
		boolean laterPart = VoiceMemoLinks.isLaterPart(part);
		byte[] replyToIdBytes = meta.getOptionalRaw(MSG_KEY_REPLY_TO_ID);
		MessageId replyToId = replyToIdBytes != null ?
				new MessageId(replyToIdBytes) : null;
		boolean edited = (hasText
				&& applyPendingEdits(txn, groupId, m.getId(), meta, controls))
				|| meta.getOptionalLong(MSG_KEY_EDITED_AT) != null;
		applyPendingPin(txn, groupId, m.getId(), meta, controls);
		PrivateMessageHeader header =
				new PrivateMessageHeader(m.getId(), groupId, shownTime, local,
						read, false, false, hasText, headers, timer,
						replyToId, false, edited,
						meta.getBoolean(MSG_KEY_VIEW_ONCE, false), false);
		PrivateMessageReceivedEvent event =
				new PrivateMessageReceivedEvent(header, contactId);
		txn.attach(event);
		conversationManager.trackIncomingMessage(txn, m);
		if (laterPart) {
			if (voiceLinks.isGone(txn, groupId, false, part.memoId)) {
				voiceLinks.removeSoon(txn, m.getId());
			}
		} else {
			if (timer != NO_AUTO_DELETE_TIMER) {
				db.setCleanupTimerDuration(txn, m.getId(), timer);
			}
			if (carriesTimer) {
				autoDeleteManager.receiveAutoDeleteTimer(txn, contactId, timer,
						timestamp);
			}
		}
		if (!headers.isEmpty()) stopAttachmentCleanupTimers(txn, m, headers);
	}

	private long noteIfAhead(Transaction txn, MessageId id, long timestamp)
			throws DbException, FormatException {
		long now = clock.currentTimeMillis();
		if (!SenderTime.isAhead(timestamp, now)) return timestamp;
		BdfDictionary arrival = new BdfDictionary();
		arrival.put(MSG_KEY_RECEIVED_AHEAD, now);
		clientHelper.mergeMessageMetadata(txn, id, arrival);
		return SenderTime.shown(timestamp, now);
	}

	private long markIfAhead(BdfDictionary meta, long timestamp) {
		long now = clock.currentTimeMillis();
		if (!SenderTime.isAhead(timestamp, now)) return timestamp;
		meta.put(MSG_KEY_RECEIVED_AHEAD, now);
		return SenderTime.shown(timestamp, now);
	}

	private List<AttachmentHeader> parseAttachmentHeaders(GroupId g,
			BdfDictionary meta) throws FormatException {
		BdfList attachmentHeaders = meta.getList(MSG_KEY_ATTACHMENT_HEADERS);
		int length = attachmentHeaders.size();
		List<AttachmentHeader> headers = new ArrayList<>(length);
		for (int i = 0; i < length; i++) {
			BdfList header = attachmentHeaders.getList(i);
			MessageId m = new MessageId(header.getRaw(0));
			String contentType = header.getString(1);
			headers.add(new AttachmentHeader(g, m, contentType));
		}
		return headers;
	}

	private List<AttachmentHeader> getHeaderAttachments(GroupId g,
			BdfDictionary meta) throws FormatException {
		if (meta.getOptionalList(MSG_KEY_ATTACHMENT_HEADERS) == null) {
			return emptyList();
		}
		return parseAttachmentHeaders(g, meta);
	}

	private void stopAttachmentCleanupTimers(Transaction txn, Message m,
			List<AttachmentHeader> headers)
			throws DbException, FormatException {
		BdfDictionary queryLegacy = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, ATTACHMENT),
				new BdfEntry(MSG_KEY_LOCAL, false));
		Collection<MessageId> results = new HashSet<>(
				clientHelper.getMessageIds(txn, m.getGroupId(), queryLegacy));
		BdfDictionary queryManifest = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, ATTACHMENT_MANIFEST),
				new BdfEntry(MSG_KEY_LOCAL, false));
		Collection<MessageId> manifests =
				clientHelper.getMessageIds(txn, m.getGroupId(), queryManifest);
		results.addAll(manifests);
		for (AttachmentHeader h : headers) {
			MessageId id = h.getMessageId();
			if (results.contains(id)) db.stopCleanupTimer(txn, id);
			if (manifests.contains(id)) stopChunkCleanupTimers(txn, id);
		}
	}

	private void incomingAttachment(Transaction txn, Message m)
			throws DbException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		txn.attach(new AttachmentReceivedEvent(m.getId(), contactId));
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, PRIVATE_MESSAGE),
				new BdfEntry(MSG_KEY_LOCAL, false));
		try {
			Map<MessageId, BdfDictionary> results = clientHelper
					.getMessageMetadataAsDictionary(txn, m.getGroupId(), query);
			for (BdfDictionary meta : results.values()) {
				List<AttachmentHeader> headers =
						parseAttachmentHeaders(m.getGroupId(), meta);
				for (AttachmentHeader h : headers) {
					if (h.getMessageId().equals(m.getId())) return;
				}
			}
			db.setCleanupTimerDuration(txn, m.getId(),
					MISSING_ATTACHMENT_CLEANUP_DURATION_MS);
			db.startCleanupTimer(txn, m.getId());
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private void incomingAttachmentManifest(Transaction txn, Message m)
			throws DbException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		txn.attach(new AttachmentReceivedEvent(m.getId(), contactId));
		try {
			BdfList manifestBody = clientHelper.toList(m.getBody());
			long declaredTotal = manifestBody.getLong(2);
			BdfList chunkIdList = manifestBody.getList(5);
			List<MessageId> chunkIds = new ArrayList<>(chunkIdList.size());
			for (int i = 0; i < chunkIdList.size(); i++) {
				chunkIds.add(new MessageId(chunkIdList.getRaw(i)));
			}
			if (!chunkStorageWithinDeclaredSize(txn, declaredTotal,
					chunkIds)) {
				for (MessageId c : chunkIds) {
					try {
						db.removeMessage(txn, c);
					} catch (NoSuchMessageException ignored) {
					}
				}
				db.setCleanupTimerDuration(txn, m.getId(),
						MISSING_ATTACHMENT_CLEANUP_DURATION_MS);
				db.startCleanupTimer(txn, m.getId());
				return;
			}
			if (isManifestOwned(txn, m.getGroupId(), m.getId())) {
				stampAndStopChunkTimers(txn, m.getId(), chunkIds);
				return;
			}
			db.setCleanupTimerDuration(txn, m.getId(),
					MISSING_ATTACHMENT_CLEANUP_DURATION_MS);
			db.startCleanupTimer(txn, m.getId());
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private boolean chunkStorageWithinDeclaredSize(Transaction txn,
			long declaredTotal, List<MessageId> chunkIds)
			throws DbException, FormatException {
		if (declaredTotal < 0L) return false;
		long assembled = 0L;
		for (MessageId c : chunkIds) {
			long dataLength;
			try {
				BdfDictionary chunkMeta =
						clientHelper.getMessageMetadataAsDictionary(txn, c);
				Long stored = chunkMeta.getOptionalLong(
						MSG_KEY_CHUNK_DATA_LENGTH);
				if (stored != null) {
					dataLength = stored;
				} else {
					int descriptorLength =
							chunkMeta.getInt(MSG_KEY_DESCRIPTOR_LENGTH);
					dataLength = clientHelper.getMessage(txn, c).getBody()
							.length - descriptorLength;
				}
			} catch (NoSuchMessageException e) {
				return false;
			}
			if (dataLength < 0L) return false;
			assembled += dataLength;
			if (assembled > declaredTotal) return false;
		}
		return assembled == declaredTotal;
	}

	private boolean isManifestOwned(Transaction txn, GroupId g,
			MessageId manifestId) throws DbException, FormatException {
		BdfDictionary queryPm = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, PRIVATE_MESSAGE),
				new BdfEntry(MSG_KEY_LOCAL, false));
		Map<MessageId, BdfDictionary> pms = clientHelper
				.getMessageMetadataAsDictionary(txn, g, queryPm);
		for (BdfDictionary meta : pms.values()) {
			for (AttachmentHeader h : parseAttachmentHeaders(g, meta)) {
				if (h.getMessageId().equals(manifestId)) return true;
			}
		}
		return false;
	}

	private void stampAndStopChunkTimers(Transaction txn, MessageId manifestId,
			List<MessageId> chunkIds) throws DbException, FormatException {
		byte[] manifestIdBytes = manifestId.getBytes();
		for (MessageId c : chunkIds) {
			try {
				db.stopCleanupTimer(txn, c);
				BdfDictionary stamp = new BdfDictionary();
				stamp.put(MSG_KEY_MANIFEST_ID, manifestIdBytes);
				clientHelper.mergeMessageMetadata(txn, c, stamp);
			} catch (NoSuchMessageException e) {
			}
		}
	}

	private void stopChunkCleanupTimers(Transaction txn, MessageId manifestId)
			throws DbException, FormatException {
		stampAndStopChunkTimers(txn, manifestId,
				getManifestChunkIds(txn, manifestId));
	}

	private void incomingAttachmentChunk(Transaction txn, Message m)
			throws DbException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		txn.attach(new AttachmentReceivedEvent(m.getId(), contactId));
		try {
			if (!isChunkOwned(txn, m.getGroupId(), m.getId())) {
				db.setCleanupTimerDuration(txn, m.getId(),
						MISSING_ATTACHMENT_CLEANUP_DURATION_MS);
				db.startCleanupTimer(txn, m.getId());
			}
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private boolean isChunkOwned(Transaction txn, GroupId g, MessageId chunkId)
			throws DbException, FormatException {
		BdfDictionary meta;
		try {
			meta = clientHelper.getMessageMetadataAsDictionary(txn, chunkId);
		} catch (NoSuchMessageException e) {
			return false;
		}
		byte[] manifestIdBytes = meta.getOptionalRaw(MSG_KEY_MANIFEST_ID);
		if (manifestIdBytes == null) return false;
		return isManifestOwned(txn, g, new MessageId(manifestIdBytes));
	}

	private void incomingVoiceSignal(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		GroupId groupId = m.getGroupId();
		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		boolean local = meta.getBoolean(MSG_KEY_LOCAL);
		BdfList body = clientHelper.getMessageAsList(txn, m.getId());
		if (body.size() < 3) {
			throw new FormatException();
		}

		int signalTypeValue = body.getInt(1);
		String callId = body.getString(2);
		String payload = body.getOptionalString(3);
		Long durationMs = body.getOptionalLong(4);

		VoiceSignalType signalType = VoiceSignalType.fromValue(signalTypeValue);
		VoiceSignalHeader header = new VoiceSignalHeader(
				m.getId(), groupId, timestamp, local,
				signalType, callId, payload, durationMs);
		ContactId contactId = getContactId(txn, groupId);
		VoiceSignalReceivedEvent event =
				new VoiceSignalReceivedEvent(header, contactId);
		txn.attach(event);
		if (!local) startEphemeralCleanupTimer(txn, m.getId());
	}

	@Override
	public void addLocalMessage(PrivateMessage m) throws DbException {
		db.transaction(false, txn -> addLocalMessage(txn, m));
	}

	@Override
	public void addLocalMessage(Transaction txn, PrivateMessage m)
			throws DbException {
		addLocalMessage(txn, m, true);
	}

	@Override
	public void addLocalMeshMessage(Transaction txn, PrivateMessage m)
			throws DbException {
		addLocalMessage(txn, m, false, true);
	}

	private void addLocalMessage(Transaction txn, PrivateMessage m,
			boolean shared) throws DbException {
		addLocalMessage(txn, m, shared, false);
	}

	private void addLocalMessage(Transaction txn, PrivateMessage m,
			boolean shared, boolean mesh) throws DbException {
		if (m.getMessage().getBody().length
				> MAX_DELIVERABLE_MESSAGE_BODY_LENGTH) {
			throw new MessageTooLargeException();
		}
		try {
			long timer = m.getAutoDeleteTimer();
			VoiceMemoFormatCheck.Part part = m.hasText()
					? voiceLinks.partOf(m.getMessage()) : null;
			BdfDictionary meta = new BdfDictionary();
			meta.put(MSG_KEY_TIMESTAMP, m.getMessage().getTimestamp());
			meta.put(MSG_KEY_LOCAL, true);
			meta.put(MSG_KEY_READ, true);
			VoiceMemoLinks.note(meta, part);
			if (mesh) {
				meta.put(MSG_KEY_MESH, true);
				meta.put(MSG_KEY_MESH_STATE, MESH_STATE_PENDING);
			}
			if (m.getFormat() != TEXT_ONLY) {
				meta.put(MSG_KEY_MSG_TYPE, PRIVATE_MESSAGE);
				meta.put(MSG_KEY_HAS_TEXT, m.hasText());
				BdfList headers = new BdfList();
				for (AttachmentHeader a : m.getAttachmentHeaders()) {
					headers.add(
							BdfList.of(a.getMessageId(), a.getContentType()));
				}
				meta.put(MSG_KEY_ATTACHMENT_HEADERS, headers);
				if (m.getFormat() == TEXT_IMAGES_AUTO_DELETE
						&& timer != NO_AUTO_DELETE_TIMER) {
					meta.put(MSG_KEY_AUTO_DELETE_TIMER, timer);
				}
				if (m.getReplyToId() != null) {
					meta.put(MSG_KEY_REPLY_TO_ID,
							m.getReplyToId().getBytes());
				}
				if (m.isViewOnce()) {
					requireViewOnceSupport(txn, m, mesh);
					meta.put(MSG_KEY_VIEW_ONCE, true);
					meta.put(MSG_KEY_VIEW_ONCE_PENDING, true);
				}
			}
			for (AttachmentHeader a : m.getAttachmentHeaders()) {
				db.setMessageShared(txn, a.getMessageId());
				db.setMessagePermanent(txn, a.getMessageId());
				db.stopCleanupTimer(txn, a.getMessageId());
				shareAttachmentChunks(txn, a.getMessageId());
			}
			clientHelper.addLocalMessage(txn, m.getMessage(), meta, shared,
					false);
			userMessages.noteUserMessage(m.getMessage().getId());
			for (AttachmentHeader a : m.getAttachmentHeaders()) {
				userMessages.noteUserMessage(a.getMessageId());
			}
			if (timer != NO_AUTO_DELETE_TIMER
					&& !VoiceMemoLinks.isLaterPart(part)) {
				db.setCleanupTimerDuration(txn, m.getMessage().getId(), timer);
			}
			conversationManager.trackOutgoingMessage(txn, m.getMessage());
		} catch (FormatException e) {
			throw new AssertionError(e);
		}
	}

	@Override
	public void receiveMeshMessage(ContactId contactId, String text,
			long timestamp, byte[] meshSenderId,
			@Nullable byte[] parentMeshSenderId) throws DbException {
		db.transaction(false, txn -> receiveMeshMessage(txn, contactId, text,
				timestamp, meshSenderId, parentMeshSenderId));
	}

	@Override
	public void receiveMeshMessage(Transaction txn, ContactId contactId,
			String text, long timestamp, byte[] meshSenderId,
			@Nullable byte[] parentMeshSenderId) throws DbException {
		try {
			VoiceMemoFormatCheck.requireCurrentFormat(text);
			HiddenTextCheck.requireShownText(text);
		} catch (FormatException e) {
			return;
		}
		try {
			GroupId groupId = getConversationId(txn, contactId);
			Message m = clientHelper.createMessage(groupId, timestamp,
					BdfList.of(text));
			try {
				clientHelper.getMessageMetadataAsDictionary(txn, m.getId());
				return;
			} catch (NoSuchMessageException expected) {
			}
			if (isDeletedForEveryone(txn, groupId, meshSenderId)) return;
			BdfDictionary meta = new BdfDictionary();
			meta.put(MSG_KEY_TIMESTAMP, timestamp);
			long shownTime = markIfAhead(meta, timestamp);
			meta.put(MSG_KEY_LOCAL, false);
			meta.put(MSG_KEY_READ, false);
			meta.put(MSG_KEY_MESH, true);
			meta.put(MSG_KEY_MESH_SENDER_ID, meshSenderId);
			MessageId replyToId = null;
			if (parentMeshSenderId != null) {
				replyToId = resolveMeshParent(txn, groupId, parentMeshSenderId);
				if (replyToId != null) {
					meta.put(MSG_KEY_REPLY_TO_ID, replyToId.getBytes());
				}
			}
			clientHelper.addLocalMessage(txn, m, meta, false, false);
			PrivateMessageHeader header = new PrivateMessageHeader(m.getId(),
					groupId, shownTime, false, false, false, false, true,
					emptyList(), NO_AUTO_DELETE_TIMER, replyToId, true);
			txn.attach(new PrivateMessageReceivedEvent(header, contactId));
			conversationManager.trackIncomingMessage(txn, m);
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	@Nullable
	private MessageId resolveMeshParent(Transaction txn, GroupId groupId,
			byte[] canonicalId) throws DbException {
		try {
			if (canonicalId.length == UniqueId.LENGTH) {
				MessageId own = new MessageId(canonicalId);
				if (hasMetadataInGroup(txn, groupId, own)) return own;
			}
			BdfDictionary query = BdfDictionary.of(
					new BdfEntry(MSG_KEY_MESH_SENDER_ID, canonicalId));
			Collection<MessageId> received =
					clientHelper.getMessageIds(txn, groupId, query);
			if (!received.isEmpty()) return received.iterator().next();
		} catch (FormatException e) {
		}
		return null;
	}

	private boolean hasMetadataInGroup(Transaction txn, GroupId g,
			MessageId m) throws DbException, FormatException {
		try {
			if (!db.getGroupId(txn, m).equals(g)) return false;
		} catch (NoSuchMessageException e) {
			return false;
		}
		if (getGroupPostIds(txn, g).contains(m)) return true;
		return !clientHelper.getMessageMetadataAsDictionary(txn, m).isEmpty();
	}

	private Set<MessageId> getGroupPostIds(Transaction txn, GroupId g)
			throws DbException, FormatException {
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, MessageTypes.GROUP_POST));
		return new HashSet<>(clientHelper.getMessageIds(txn, g, query));
	}

	private void visitMessageMetadata(Transaction txn, GroupId g,
			MessageDictionaryVisitor visitor)
			throws DbException, FormatException {
		clientHelper.visitMessageMetadataAsDictionaryExcluding(txn, g,
				new BdfEntry(MSG_KEY_MSG_TYPE, MessageTypes.GROUP_POST),
				visitor);
	}

	private Collection<MessageId> getPendingMeshGroupRecordIds(
			Transaction txn, GroupId g) throws DbException, FormatException {
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MESH_GROUP_PENDING, true));
		return clientHelper.getMessageIds(txn, g, query);
	}

	@Override
	public byte[] getMeshCanonicalId(MessageId localId) throws DbException {
		return db.transactionWithResult(true, txn -> {
			try {
				BdfDictionary meta = clientHelper
						.getMessageMetadataAsDictionary(txn, localId);
				byte[] sid = meta.getOptionalRaw(MSG_KEY_MESH_SENDER_ID);
				return sid != null ? sid : localId.getBytes();
			} catch (NoSuchMessageException | FormatException e) {
				return localId.getBytes();
			}
		});
	}

	@Override
	public void receiveMeshAttachment(ContactId contactId, String contentType,
			byte[] imageBytes, long timestamp) throws DbException {
		db.transaction(false, txn -> {
			try {
				GroupId groupId = getConversationId(txn, contactId);
				byte[] descriptor = clientHelper.toByteArray(
						BdfList.of(ATTACHMENT, contentType));
				byte[] body = new byte[descriptor.length + imageBytes.length];
				System.arraycopy(descriptor, 0, body, 0, descriptor.length);
				System.arraycopy(imageBytes, 0, body, descriptor.length,
						imageBytes.length);
				Message att =
						clientHelper.createMessage(groupId, timestamp, body);
				BdfList attachmentList = BdfList.of(
						BdfList.of(att.getId().getBytes(), contentType));
				BdfList pmBody =
						BdfList.of(PRIVATE_MESSAGE, null, attachmentList);
				Message pm =
						clientHelper.createMessage(groupId, timestamp, pmBody);
				if (isDeletedForEveryone(txn, groupId, pm.getId().getBytes())) {
					return;
				}
				try {
					clientHelper.getMessageMetadataAsDictionary(txn,
							pm.getId());
					return;
				} catch (NoSuchMessageException expected) {
				}
				BdfDictionary attMeta = new BdfDictionary();
				attMeta.put(MSG_KEY_TIMESTAMP, timestamp);
				attMeta.put(MSG_KEY_LOCAL, false);
				attMeta.put(MSG_KEY_MSG_TYPE, ATTACHMENT);
				attMeta.put(MSG_KEY_CONTENT_TYPE, contentType);
				attMeta.put(MSG_KEY_DESCRIPTOR_LENGTH, descriptor.length);
				clientHelper.addLocalMessage(txn, att, attMeta, false, false);

				BdfDictionary pmMeta = new BdfDictionary();
				pmMeta.put(MSG_KEY_TIMESTAMP, timestamp);
				long shownTime = markIfAhead(pmMeta, timestamp);
				pmMeta.put(MSG_KEY_LOCAL, false);
				pmMeta.put(MSG_KEY_READ, false);
				pmMeta.put(MSG_KEY_MESH, true);
				pmMeta.put(MSG_KEY_MSG_TYPE, PRIVATE_MESSAGE);
				pmMeta.put(MSG_KEY_HAS_TEXT, false);
				pmMeta.put(MSG_KEY_ATTACHMENT_HEADERS, attachmentList);
				clientHelper.addLocalMessage(txn, pm, pmMeta, false, false);

				AttachmentHeader header = new AttachmentHeader(groupId,
						att.getId(), contentType);
				PrivateMessageHeader h = new PrivateMessageHeader(pm.getId(),
						groupId, shownTime, false, false, false, false, false,
						java.util.Collections.singletonList(header),
						NO_AUTO_DELETE_TIMER, null, true);
				txn.attach(new PrivateMessageReceivedEvent(h, contactId));
				conversationManager.trackIncomingMessage(txn, pm);
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	@Override
	public PrivateMessageHeader addLocalMeshAttachment(ContactId contactId,
			String contentType, byte[] imageBytes, long timestamp)
			throws DbException {
		return db.transactionWithResult(false, txn -> {
			try {
				GroupId groupId = getConversationId(txn, contactId);
				byte[] descriptor = clientHelper.toByteArray(
						BdfList.of(ATTACHMENT, contentType));
				byte[] body = new byte[descriptor.length + imageBytes.length];
				System.arraycopy(descriptor, 0, body, 0, descriptor.length);
				System.arraycopy(imageBytes, 0, body, descriptor.length,
						imageBytes.length);
				Message att =
						clientHelper.createMessage(groupId, timestamp, body);
				BdfDictionary attMeta = new BdfDictionary();
				attMeta.put(MSG_KEY_TIMESTAMP, timestamp);
				attMeta.put(MSG_KEY_LOCAL, true);
				attMeta.put(MSG_KEY_MSG_TYPE, ATTACHMENT);
				attMeta.put(MSG_KEY_CONTENT_TYPE, contentType);
				attMeta.put(MSG_KEY_DESCRIPTOR_LENGTH, descriptor.length);
				clientHelper.addLocalMessage(txn, att, attMeta, false, false);

				BdfList attachmentList = BdfList.of(
						BdfList.of(att.getId().getBytes(), contentType));
				BdfList pmBody =
						BdfList.of(PRIVATE_MESSAGE, null, attachmentList);
				Message pm =
						clientHelper.createMessage(groupId, timestamp, pmBody);
				BdfDictionary pmMeta = new BdfDictionary();
				pmMeta.put(MSG_KEY_TIMESTAMP, timestamp);
				pmMeta.put(MSG_KEY_LOCAL, true);
				pmMeta.put(MSG_KEY_READ, true);
				pmMeta.put(MSG_KEY_MESH, true);
				pmMeta.put(MSG_KEY_MSG_TYPE, PRIVATE_MESSAGE);
				pmMeta.put(MSG_KEY_HAS_TEXT, false);
				pmMeta.put(MSG_KEY_ATTACHMENT_HEADERS, attachmentList);
				pmMeta.put(MSG_KEY_MESH_STATE, MESH_STATE_SENT);
				clientHelper.addLocalMessage(txn, pm, pmMeta, false, false);
				userMessages.noteUserMessage(att.getId());
				userMessages.noteUserMessage(pm.getId());

				AttachmentHeader header = new AttachmentHeader(groupId,
						att.getId(), contentType);
				conversationManager.trackOutgoingMessage(txn, pm);
				return new PrivateMessageHeader(pm.getId(), groupId, timestamp,
						true, true, false, false, false,
						java.util.Collections.singletonList(header),
						NO_AUTO_DELETE_TIMER, null, true);
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	@Override
	public void receiveMeshGroupRecord(ContactId contactId, byte[] record,
			long timestamp) throws DbException {
		db.transaction(false, txn -> {
			try {
				Contact c = db.getContact(txn, contactId);
				Group g = getContactGroup(c);
				Message m = clientHelper.createMessage(g.getId(), timestamp,
						record);
				try {
					clientHelper.getMessageMetadataAsDictionary(txn, m.getId());
					return;
				} catch (NoSuchMessageException expected) {
				}
				BdfDictionary meta;
				try {
					meta = privateMessageValidator.validateToBdf(m, g)
							.getDictionary();
					if (!isMeshGroupRecordType(
							meta.getOptionalInt(MSG_KEY_MSG_TYPE))) {
						return;
					}
					clientHelper.addLocalMessage(txn, m, meta, false, false);
					dispatchIncoming(txn, m, meta);
				} catch (InvalidMessageException e) {
				}
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	static boolean isMeshGroupRecordType(@Nullable Integer messageType) {
		if (messageType == null) return false;
		if (messageType == MessageTypes.GROUP_SETTINGS) return true;
		if (messageType == MessageTypes.GROUP_POST_DELETE) return true;
		if (messageType == MessageTypes.GROUP_PIN) return true;
		if (messageType == MessageTypes.GROUP_RELAY_REQUEST) return true;
		if (messageType == MessageTypes.GROUP_MEMBER_KEYS) return true;
		if (isMemberInviteRecordType(messageType)) return true;
		if (messageType == MessageTypes.GROUPTR_INVITE_ACCEPT_INCOGNITO) {
			return true;
		}
		return messageType >= MessageTypes.GROUP_POST
				&& messageType <= MessageTypes.GROUPTR_INVITE_DECLINE;
	}

	static boolean isMemberInviteRecordType(int messageType) {
		if (messageType
				== MessageTypes.GROUPTR_MEMBER_INVITE_ACCEPT_INCOGNITO
				|| messageType == MessageTypes.GROUP_KEY_BINDING
				|| messageType == MessageTypes.GROUP_KEY_PROBE
				|| messageType == MessageTypes.GROUP_ADMIN_REQUEST) {
			return true;
		}
		return messageType >= MessageTypes.GROUP_PERMISSIONS
				&& messageType <= MessageTypes.GROUPTR_GRANTED_INVITE_OFFER;
	}

	static boolean isMemberInviteOfferType(int messageType) {
		return messageType == MessageTypes.GROUPTR_MEMBER_INVITE_OFFER
				|| messageType == MessageTypes.GROUPTR_GRANTED_INVITE_OFFER;
	}

	@Override
	public void setMeshMessageState(ContactId contactId, MessageId messageId,
			int state) throws DbException {
		db.transaction(false, txn -> {
			BdfDictionary meta = new BdfDictionary();
			meta.put(MSG_KEY_MESH_STATE, state);
			try {
				clientHelper.mergeMessageMetadata(txn, messageId, meta);
			} catch (FormatException e) {
				throw new DbException(e);
			}
			if (state >= MESH_STATE_DELIVERED) {
				try {
					db.startCleanupTimer(txn, messageId);
				} catch (NoSuchMessageException e) {
				}
				txn.attach(new MessagesAckedEvent(contactId,
						singletonList(messageId)));
			} else if (state >= MESH_STATE_SENT) {
				txn.attach(new MessagesSentEvent(contactId,
						singletonList(messageId), 0));
			}
		});
	}

	@Override
	public java.util.List<UndeliveredMeshMessage> getUndeliveredMeshMessages()
			throws DbException {
		return db.transactionWithResult(true, txn -> {
			java.util.List<UndeliveredMeshMessage> result =
					new java.util.ArrayList<>();
			try {
				BdfDictionary query = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MESH, true),
						new BdfEntry(MSG_KEY_LOCAL, true));
				for (Contact contact : db.getContacts(txn)) {
					GroupId g = getContactGroup(contact).getId();
					for (MessageId id :
							clientHelper.getMessageIds(txn, g, query)) {
						BdfDictionary meta =
								clientHelper.getMessageMetadataAsDictionary(
										txn, id);
						long state = meta.getLong(MSG_KEY_MESH_STATE,
								(long) MESH_STATE_PENDING);
						if (state >= MESH_STATE_DELIVERED) continue;
						String text = getMessageText(txn, id);
						long ts = meta.getLong(MSG_KEY_TIMESTAMP, 0L);
						byte[] replyTo =
								meta.getOptionalRaw(MSG_KEY_REPLY_TO_ID);
						result.add(new UndeliveredMeshMessage(contact.getId(),
								id, text, ts, replyTo));
					}
				}
			} catch (FormatException ex) {
				throw new DbException(ex);
			}
			return result;
		});
	}

	@Override
	public java.util.List<UndeliveredMeshGroupRecord>
			getUndeliveredMeshGroupRecords() throws DbException {
		return db.transactionWithResult(true, txn -> {
			java.util.List<UndeliveredMeshGroupRecord> result =
					new java.util.ArrayList<>();
			try {
				for (Contact contact : db.getContacts(txn)) {
					GroupId g = getContactGroup(contact).getId();
					for (MessageId id :
							getPendingMeshGroupRecordIds(txn, g)) {
						Message m = clientHelper.getMessage(txn, id);
						if (m == null) continue;
						result.add(new UndeliveredMeshGroupRecord(
								contact.getId(), m.getBody(),
								m.getTimestamp()));
					}
				}
			} catch (FormatException ex) {
				throw new DbException(ex);
			}
			return result;
		});
	}

	@Override
	public void shareUndeliveredMeshGroupRecords() throws DbException {
		db.transaction(false, txn -> {
			try {
				for (Contact contact : db.getContacts(txn)) {
					GroupId g = getContactGroup(contact).getId();
					for (MessageId id :
							getPendingMeshGroupRecordIds(txn, g)) {
						db.setMessageShared(txn, id);
						BdfDictionary update = new BdfDictionary();
						update.put(MSG_KEY_MESH_GROUP_PENDING, false);
						clientHelper.mergeMessageMetadata(txn, id, update);
					}
				}
			} catch (FormatException ex) {
				throw new DbException(ex);
			}
		});
	}

	@Override
	public void sendPrekeyBundle(ContactId contactId, byte[] bundle)
			throws DbException {
		db.transaction(false, txn -> {
			try {
				Contact contact = db.getContact(txn, contactId);
				GroupId groupId = getContactGroup(contact).getId();
				long timestamp = System.currentTimeMillis();
				BdfList body = BdfList.of(
						MessageTypes.MESH_PREKEY_BUNDLE, bundle);
				Message m = clientHelper.createMessage(groupId, timestamp, body);
				BdfDictionary meta = new BdfDictionary();
				meta.put(MSG_KEY_TIMESTAMP, timestamp);
				meta.put(MSG_KEY_LOCAL, true);
				meta.put(MSG_KEY_READ, true);
				meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESH_PREKEY_BUNDLE);
				clientHelper.addLocalMessage(txn, m, meta, true, false);
				db.setCleanupTimerDuration(txn, m.getId(),
						7L * 24 * 3600 * 1000);
				db.startCleanupTimer(txn, m.getId());
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	@Override
	public boolean sendMeshLinkKeys(ContactId contactId, byte[] advertKey,
			byte[] pairSecret) throws DbException {
		if (advertKey.length != MESH_LINK_KEY_BYTES
				|| pairSecret.length != MESH_LINK_KEY_BYTES) {
			throw new IllegalArgumentException();
		}
		return db.transactionWithResult(false, txn -> {
			if (getContactClientMinorVersion(txn, contactId)
					< MESH_LINK_KEYS_MIN_VERSION) {
				return false;
			}
			try {
				Contact contact = db.getContact(txn, contactId);
				GroupId groupId = getContactGroup(contact).getId();
				long timestamp = System.currentTimeMillis();
				BdfList body = BdfList.of(MessageTypes.MESH_LINK_KEYS,
						advertKey, pairSecret);
				Message m = clientHelper.createMessage(groupId, timestamp, body);
				BdfDictionary meta = new BdfDictionary();
				meta.put(MSG_KEY_TIMESTAMP, timestamp);
				meta.put(MSG_KEY_LOCAL, true);
				meta.put(MSG_KEY_READ, true);
				meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESH_LINK_KEYS);
				clientHelper.addLocalMessage(txn, m, meta, true, false);
				db.setCleanupTimerDuration(txn, m.getId(),
						CONTROL_KEPT_AFTER_ACK_MS);
			} catch (FormatException e) {
				throw new DbException(e);
			}
			return true;
		});
	}

	private void incomingMeshLinkKeys(Transaction txn, Message m)
			throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		BdfList body = clientHelper.toList(m.getBody());
		txn.attach(new org.zerionproject.app.api.messaging.event
				.MeshLinkKeysReceivedEvent(contactId, body.getRaw(1),
				body.getRaw(2)));
		startEphemeralCleanupTimer(txn, m.getId());
	}

	private void incomingPrekeyBundle(Transaction txn, Message m)
			throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		BdfList body = clientHelper.toList(m.getBody());
		byte[] bundle = body.getRaw(1);
		txn.attach(new PrekeyBundleReceivedEvent(contactId, bundle));
		startEphemeralCleanupTimer(txn, m.getId());
	}

	private void shareAttachmentChunks(Transaction txn, MessageId attachmentId)
			throws DbException, FormatException {
		BdfDictionary attachmentMeta =
				clientHelper.getMessageMetadataAsDictionary(txn, attachmentId);
		Integer msgType = attachmentMeta.getOptionalInt(MSG_KEY_MSG_TYPE);
		if (msgType == null || msgType != ATTACHMENT_MANIFEST) {
			return;
		}
		Message manifestMessage = clientHelper.getMessage(txn, attachmentId);
		BdfList manifestBody = clientHelper.toList(manifestMessage.getBody());
		BdfList chunkIdList = manifestBody.getList(5);
		for (int i = 0; i < chunkIdList.size(); i++) {
			byte[] chunkIdBytes = chunkIdList.getRaw(i);
			MessageId chunkId = new MessageId(chunkIdBytes);
			db.setMessageShared(txn, chunkId);
			db.setMessagePermanent(txn, chunkId);
			db.stopCleanupTimer(txn, chunkId);
			userMessages.noteUserPart(chunkId);
		}
	}

	@Override
	public void addLocalVoiceSignal(VoiceSignal signal, boolean userAction)
			throws DbException {
		db.transaction(false, txn -> {
			try {
				BdfDictionary meta = new BdfDictionary();
				meta.put(MSG_KEY_TIMESTAMP, signal.getMessage().getTimestamp());
				meta.put(MSG_KEY_LOCAL, true);
				meta.put(MSG_KEY_READ, true);
				meta.put(MSG_KEY_MSG_TYPE, MessageTypes.VOICE_SIGNAL);
				clientHelper.addLocalMessage(txn, signal.getMessage(), meta, true,
						false);
				if (userAction) {
					userMessages.noteUserMessage(signal.getMessage().getId());
				}
				startEphemeralCleanupTimer(txn, signal.getMessage().getId());
			} catch (FormatException e) {
				throw new AssertionError(e);
			}
		});
	}

	@Override
	public AttachmentHeader addLocalAttachment(GroupId groupId, long timestamp,
			String contentType, InputStream in)
			throws DbException, IOException {
		ByteArrayOutputStream bodyOut = new ByteArrayOutputStream();
		byte[] descriptor =
				clientHelper.toByteArray(BdfList.of(ATTACHMENT, contentType));
		bodyOut.write(descriptor);
		copyAndClose(in, bodyOut);
		if (bodyOut.size() > MAX_DELIVERABLE_MESSAGE_BODY_LENGTH)
			throw new FileTooBigException();
		byte[] body = bodyOut.toByteArray();
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, timestamp);
		meta.put(MSG_KEY_LOCAL, true);
		meta.put(MSG_KEY_MSG_TYPE, ATTACHMENT);
		meta.put(MSG_KEY_CONTENT_TYPE, contentType);
		meta.put(MSG_KEY_DESCRIPTOR_LENGTH, descriptor.length);
		Message m = clientHelper.createMessage(groupId, timestamp, body);
		db.transaction(false, txn -> {
			clientHelper.addLocalMessage(txn, m, meta, false, true);
			db.setCleanupTimerDuration(txn, m.getId(),
					MISSING_ATTACHMENT_CLEANUP_DURATION_MS);
			db.startCleanupTimer(txn, m.getId());
		});
		return new AttachmentHeader(groupId, m.getId(), contentType);
	}

	@Override
	public AttachmentHeader addLocalAttachmentStreaming(GroupId groupId,
			long timestamp, String contentType, InputStream is, long totalSize,
			ProgressCallback progressCallback) throws DbException, IOException {
		return streamingAttachmentWriter.storeAttachment(groupId, timestamp,
				contentType, is, totalSize, progressCallback);
	}

	@Override
	public void removeAttachment(AttachmentHeader header) throws DbException {
		db.transaction(false,
				txn -> removeAttachmentTree(txn, header.getMessageId()));
	}

	private void removeAttachmentTree(Transaction txn, MessageId id)
			throws DbException {
		try {
			BdfDictionary meta =
					clientHelper.getMessageMetadataAsDictionary(txn, id);
			Integer type = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
			if (type != null && type == ATTACHMENT_MANIFEST) {
				removeManifestChunks(txn, id);
			}
			db.removeMessage(txn, id);
		} catch (NoSuchMessageException e) {
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private void removeManifestChunks(Transaction txn, MessageId manifestId)
			throws DbException {
		try {
			for (MessageId chunkId : getManifestChunkIds(txn, manifestId)) {
				try {
					db.removeMessage(txn, chunkId);
				} catch (NoSuchMessageException e) {
				}
			}
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private List<MessageId> getManifestChunkIds(Transaction txn,
			MessageId manifestId) throws DbException, FormatException {
		List<MessageId> ids = new ArrayList<>();
		try {
			Message manifest = clientHelper.getMessage(txn, manifestId);
			BdfList chunkIds =
					clientHelper.toList(manifest.getBody()).getList(5);
			for (int i = 0; i < chunkIds.size(); i++) {
				ids.add(new MessageId(chunkIds.getRaw(i)));
			}
		} catch (NoSuchMessageException e) {
		}
		return ids;
	}

	private ContactId getContactId(Transaction txn, GroupId g)
			throws DbException {
		try {
			BdfDictionary meta =
					clientHelper.getGroupMetadataAsDictionary(txn, g);
			return new ContactId(meta.getInt(GROUP_KEY_CONTACT_ID));
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	@Override
	public ContactId getContactId(GroupId g) throws DbException {
		try {
			BdfDictionary meta = clientHelper.getGroupMetadataAsDictionary(g);
			return new ContactId(meta.getInt(GROUP_KEY_CONTACT_ID));
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	@Override
	public GroupId getConversationId(ContactId c) throws DbException {
		return db.transactionWithResult(true,
				txn -> getConversationId(txn, c));
	}

	@Override
	public GroupId getConversationId(Transaction txn, ContactId c) throws DbException {
		Contact contact = db.getContact(txn, c);
		return getContactGroup(contact).getId();
	}

	@Override
	public Collection<ConversationMessageHeader> getMessageHeaders(
			Transaction txn, ContactId c) throws DbException {
		GroupId g = getContactGroup(db.getContact(txn, c)).getId();
		Collection<MessageStatus> statuses = db.getMessageStatus(txn, c, g);
		Map<MessageId, MessageStatus> statusById =
				new HashMap<>(statuses.size());
		for (MessageStatus s : statuses) statusById.put(s.getMessageId(), s);
		Map<MessageId, ConversationMessageHeader> found = new HashMap<>();
		try {
			visitMessageMetadata(txn, g, (id, meta) -> {
				MessageStatus s = statusById.get(id);
				if (s == null) return;
				ConversationMessageHeader h = getMessageHeader(g, s, meta);
				if (h != null) found.put(id, h);
			});
		} catch (FormatException e) {
			throw new DbException(e);
		}
		Collection<ConversationMessageHeader> headers =
				new ArrayList<>(found.size());
		for (MessageStatus s : statuses) {
			ConversationMessageHeader h = found.get(s.getMessageId());
			if (h != null) headers.add(h);
		}
		return headers;
	}

	@Nullable
	private ConversationMessageHeader getMessageHeader(GroupId g,
			MessageStatus s, BdfDictionary meta) throws FormatException {
		MessageId id = s.getMessageId();
		Integer messageType = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		if (messageType != null && (messageType
				== MessageTypes.GROUPTR_INVITE_OFFER
				|| isMemberInviteOfferType(messageType))) {
			if (meta.getBoolean(MSG_KEY_LOCAL, false)) return null;
			byte[] grouptrGidRaw = meta.getOptionalRaw(
					MessagingConstants.MSG_KEY_GROUP_ID);
			if (grouptrGidRaw == null) return null;
			String groupName = meta.getOptionalString(
					MessagingConstants.MSG_KEY_GTR_INVITE_NAME);
			byte[] salt = meta.getOptionalRaw(
					MessagingConstants.MSG_KEY_GTR_INVITE_SALT);
			String creatorName = meta.getOptionalString(
					MessagingConstants
							.MSG_KEY_GTR_INVITE_CREATOR_NAME);
			byte[] creatorPub = meta.getOptionalRaw(
					MessagingConstants
							.MSG_KEY_GTR_INVITE_CREATOR_PUB);
			long inviteTs = meta.getLong("gtrInviteTimestamp");
			long ts = meta.getLong(MSG_KEY_TIMESTAMP);
			boolean read = meta.getBoolean(MSG_KEY_READ, false);
			if (salt == null || creatorPub == null
					|| creatorName == null || groupName == null) {
				return null;
			}
			byte[] inviterPub = null;
			if (isMemberInviteOfferType(messageType)) {
				inviterPub = meta.getOptionalRaw(
						MessagingConstants.MSG_KEY_GTR_INVITE_INVITER_PUB);
				if (inviterPub == null) return null;
			}
			return new org.zerionproject.app.api.grouptr
					.GroupTrInvitationHeader(id, g, ts, false, read,
					s.isSent(), s.isSeen(),
					new GroupId(grouptrGidRaw), groupName, salt,
					creatorName, creatorPub, inviteTs, inviterPub);
		}
		if (messageType != null && messageType != PRIVATE_MESSAGE
				&& messageType != MessageTypes.LINK_PREVIEW_MESSAGE)
			return null;
		Long timestampOpt = meta.getOptionalLong(MSG_KEY_TIMESTAMP);
		if (timestampOpt == null) return null;
		long timestamp = SenderTime.shown(timestampOpt,
				meta.getLong(MSG_KEY_RECEIVED_AHEAD, 0L));
		boolean local = meta.getBoolean(MSG_KEY_LOCAL);
		boolean read = meta.getBoolean(MSG_KEY_READ);
		boolean mesh = meta.getBoolean(MSG_KEY_MESH, false);
		long meshState = mesh ?
				meta.getLong(MSG_KEY_MESH_STATE,
						(long) MESH_STATE_PENDING) : 0;
		boolean sent = mesh ? meshState >= MESH_STATE_SENT : s.isSent();
		boolean seen = mesh ? meshState >= MESH_STATE_DELIVERED
				: s.isSeen();
		boolean edited = meta.getOptionalLong(MSG_KEY_EDITED_AT) != null;
		if (messageType == null) {
			return new PrivateMessageHeader(id, g, timestamp,
					local, read, sent, seen, true,
					emptyList(), NO_AUTO_DELETE_TIMER, null, mesh, edited);
		}
		boolean hasText = meta.getBoolean(MSG_KEY_HAS_TEXT);
		long timer = meta.getLong(MSG_KEY_AUTO_DELETE_TIMER,
				NO_AUTO_DELETE_TIMER);
		byte[] replyToIdBytes =
				meta.getOptionalRaw(MSG_KEY_REPLY_TO_ID);
		MessageId replyToId = replyToIdBytes != null ?
				new MessageId(replyToIdBytes) : null;
		return new PrivateMessageHeader(id, g, timestamp,
				local, read, sent, seen, hasText,
				getHeaderAttachments(g, meta), timer,
				replyToId, mesh, edited,
				meta.getBoolean(MSG_KEY_VIEW_ONCE, false),
				meta.getBoolean(MSG_KEY_VIEW_ONCE_OPENED, false));
	}

	@Override
	public Set<MessageId> getMessageIds(Transaction txn, ContactId c)
			throws DbException {
		GroupId g = getContactGroup(db.getContact(txn, c)).getId();
		Set<MessageId> result = new HashSet<>();
		try {
			visitMessageMetadata(txn, g, (id, meta) -> {
				Integer type = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
				if (type == null || type == PRIVATE_MESSAGE
						|| type == MessageTypes.LINK_PREVIEW_MESSAGE)
					result.add(id);
			});
		} catch (FormatException e) {
			throw new DbException(e);
		}
		return result;
	}

	@Override
	public String getMessageText(MessageId m) throws DbException {
		return db.transactionWithNullableResult(true, txn ->
				getMessageText(txn, m));
	}

	@Override
	public String getMessageText(Transaction txn, MessageId m) throws DbException {
		try {
			String edited = clientHelper.getMessageMetadataAsDictionary(txn, m)
					.getOptionalString(MSG_KEY_EDITED_TEXT);
			if (edited != null) return edited;
			return bodyText(txn, m);
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	@Nullable
	private String bodyText(Transaction txn, MessageId m)
			throws DbException, FormatException {
		BdfList body;
		try {
			body = clientHelper.getMessageAsList(txn, m);
		} catch (MessageDeletedException e) {
			return null;
		}
		if (body.size() == 1) return body.getOptionalString(0);
		return body.getOptionalString(1);
	}

	@Override
	public Map<MessageId, String> getMessageTexts(ContactId c) throws DbException {
		return db.transactionWithResult(true, txn -> getMessageTexts(txn, c));
	}

	@Override
	public Map<MessageId, String> getMessageTexts(Transaction txn, ContactId c)
			throws DbException {
		Map<MessageId, String> texts = new java.util.HashMap<>();
		try {
			GroupId g = getContactGroup(db.getContact(txn, c)).getId();
			visitMessageMetadata(txn, g, (id, meta) -> {
				Integer messageType = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
				if (messageType != null && messageType != PRIVATE_MESSAGE
						&& messageType != MessageTypes.LINK_PREVIEW_MESSAGE)
					return;
				boolean hasText = messageType == null ||
						meta.getBoolean(MSG_KEY_HAS_TEXT, false);
				if (!hasText) return;
				String edited = meta.getOptionalString(MSG_KEY_EDITED_TEXT);
				if (edited != null) {
					texts.put(id, edited);
					return;
				}
				try {
					String text = bodyText(txn, id);
					if (text != null) texts.put(id, text);
				} catch (FormatException | NoSuchMessageException e) {
				}
			});
		} catch (FormatException e) {
			throw new DbException(e);
		}
		return texts;
	}

	@Override
	public PrivateMessageFormat getContactMessageFormat(Transaction txn,
			ContactId c) throws DbException {
		int minorVersion = clientVersioningManager
				.getClientMinorVersion(txn, c, CLIENT_ID, 0);
		if (minorVersion >= SALTED_TEXT_MIN_VERSION) return TEXT_IMAGES_SALTED;
		else if (minorVersion >= 4) return TEXT_IMAGES_CHUNKED;
		else if (minorVersion >= 3) return TEXT_IMAGES_AUTO_DELETE;
		else if (minorVersion >= 1) return TEXT_IMAGES;
		else return TEXT_ONLY;
	}

	@Override
	public int getContactClientMinorVersion(Transaction txn, ContactId c)
			throws DbException {
		return clientVersioningManager.getClientMinorVersion(txn, c,
				CLIENT_ID, MAJOR_VERSION);
	}

	@Override
	public DeletionResult deleteAllMessages(Transaction txn, ContactId c)
			throws DbException {
		GroupId g = getContactGroup(db.getContact(txn, c)).getId();
		try {
			for (MessageId id : conversationRecords(txn, c, g)) {
				try {
					db.removeMessage(txn, id);
				} catch (NoSuchMessageException e) {
				}
			}
			if (clearPinnedMessage(txn, g, null)) {
				txn.attach(new PinnedMessageChangedEvent(c, null, true));
			}
		} catch (FormatException e) {
			throw new DbException(e);
		}
		recalculateGroupCount(txn, g);
		forgetOpenedSecretNotes(txn, c);
		return new DeletionResult();
	}

	@Override
	public void setInvitationCards(@Nullable org.zerionproject.app.api
			.messaging.InvitationCards cards) {
		invitationCards = cards;
	}

	@Override
	public void setConversationRemoval(@Nullable org.zerionproject.app.api
			.messaging.ConversationRemoval removal) {
		conversationRemoval = removal;
	}

	private Collection<MessageId> conversationRecords(Transaction txn,
			ContactId c, GroupId g) throws DbException, FormatException {
		Set<MessageId> kept = new HashSet<>(clientHelper.getMessageIds(txn, g,
				BdfDictionary.of(new BdfEntry(MSG_KEY_MSG_TYPE,
						MessageTypes.GROUP_POST))));
		Set<MessageId> delivered = new HashSet<>(kept);
		Set<MessageId> keptUntilAcked = new HashSet<>();
		Map<MessageId, byte[]> offers = new HashMap<>();
		Map<MessageId, Integer> offerTypes = new HashMap<>();
		visitMessageMetadata(txn, g, (id, meta) -> {
			delivered.add(id);
			Integer type = messageTypeOrNull(meta);
			if (isReceivedInvitationCard(type, meta)) {
				byte[] gid = meta.getOptionalRaw(
						MessagingConstants.MSG_KEY_GROUP_ID);
				if (gid != null) {
					offers.put(id, gid);
					offerTypes.put(id, type);
				}
				kept.add(id);
			} else if (isGroupRecord(type)) {
				kept.add(id);
			} else if (type == null
					&& meta.getOptionalLong(MSG_KEY_TIMESTAMP) == null) {
				keptUntilAcked.add(id);
			} else if (type != null && (type == MessageTypes.MESSAGE_DELETE
					|| type == MessageTypes.VIEW_ONCE_OPENED
					|| type == MessageTypes.MESSAGE_PIN
					|| type == MessageTypes.MESSAGE_REACTION_REMOVED)) {
				if (!meta.getBoolean(MSG_KEY_LOCAL, false)) {
					if (type == MessageTypes.MESSAGE_DELETE) kept.add(id);
				} else {
					keptUntilAcked.add(id);
				}
			}
		});
		org.zerionproject.app.api.messaging.InvitationCards cards =
				invitationCards;
		if (cards != null) {
			for (Map.Entry<MessageId, byte[]> e : offers.entrySet()) {
				if (!cards.stillOpen(txn, offerTypes.get(e.getKey()),
						e.getValue())) {
					kept.remove(e.getKey());
				}
			}
		}
		Set<MessageId> unseen = new HashSet<>();
		for (MessageStatus status : db.getMessageStatus(txn, c, g)) {
			if (!status.isSeen()) unseen.add(status.getMessageId());
		}
		for (MessageId id : keptUntilAcked) {
			if (unseen.contains(id)) kept.add(id);
		}
		List<MessageId> removed = new ArrayList<>();
		for (MessageId id : db.getAllMessageIds(txn, g)) {
			if (kept.contains(id)) continue;
			if (!delivered.contains(id) && (unseen.contains(id)
					|| awaitingDelivery(txn, id))) {
				continue;
			}
			removed.add(id);
		}
		return removed;
	}

	@Nullable
	private static Integer messageTypeOrNull(BdfDictionary meta) {
		try {
			return meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		} catch (FormatException e) {
			return null;
		}
	}

	private static boolean isReceivedInvitationCard(@Nullable Integer type,
			BdfDictionary meta) throws FormatException {
		if (type == null) return false;
		if (type != MessageTypes.GROUPTR_INVITE_OFFER
				&& !isMemberInviteOfferType(type)) {
			return false;
		}
		return !meta.getBoolean(MSG_KEY_LOCAL, false);
	}

	static boolean isGroupRecord(@Nullable Integer type) {
		return type != null && type >= MessageTypes.GROUP_POST
				&& type <= MessageTypes.LAST_GROUP_RECORD;
	}

	private boolean awaitingDelivery(Transaction txn, MessageId id)
			throws DbException {
		try {
			MessageState state = db.getMessageState(txn, id);
			return state == MessageState.UNKNOWN
					|| state == MessageState.PENDING;
		} catch (NoSuchMessageException e) {
			return false;
		}
	}

	@Override
	public DeletionResult deleteMessages(Transaction txn, ContactId c,
			Set<MessageId> chosen) throws DbException {
		GroupId g = getContactGroup(db.getContact(txn, c)).getId();
		Collection<MessageId> messageIds = voiceLinks.withParts(txn, g, chosen);
		boolean counted = false;
		for (MessageId m : messageIds) {
			if (deleteMessage(txn, g, m)) counted = true;
		}
		if (counted) recalculateGroupCount(txn, g);
		forgetOpenedSecretNotes(txn, messageIds);
		return new DeletionResult();
	}

	@Override
	public void deleteMessages(Transaction txn, GroupId g,
			Collection<MessageId> due) throws DbException {
		Collection<MessageId> messageIds = voiceLinks.withParts(txn, g, due);
		boolean counted = false;
		List<MessageId> shown = new ArrayList<>(messageIds.size());
		for (MessageId m : messageIds) {
			if (!isControlRecord(txn, m)) shown.add(m);
			if (deleteMessage(txn, g, m)) counted = true;
		}
		if (counted) recalculateGroupCount(txn, g);
		forgetOpenedSecretNotes(txn, messageIds);
		if (shown.isEmpty()) return;
		ContactId c = getContactId(txn, g);
		txn.attach(new ConversationMessagesDeletedEvent(c, shown));
	}

	private boolean deleteMessage(Transaction txn, GroupId g, MessageId m)
			throws DbException {
		try {
			BdfDictionary meta =
					clientHelper.getMessageMetadataAsDictionary(txn, m);
			Integer messageType = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
			boolean counted = isCountedMessage(meta);
			if (isRetractable(meta)) {
				purgeRemoteEdits(txn, g, m);
				removeLocalControlMessages(txn, g, MessageTypes.MESSAGE_EDIT,
						m);
				removeLocalControlMessages(txn, g, MessageTypes.MESSAGE_PIN,
						m);
				removeReactionsTo(txn, g, m, true);
			}
			if (clearPinnedMessage(txn, g, m)) {
				txn.attach(new PinnedMessageChangedEvent(getContactId(txn, g),
						null, true));
			}
			if (messageType != null && messageType == PRIVATE_MESSAGE) {
				boolean local = meta.getBoolean(MSG_KEY_LOCAL, false);
				for (AttachmentHeader h : parseAttachmentHeaders(g, meta)) {
					try {
						removeAttachmentMessage(txn, h.getMessageId(), local);
					} catch (NoSuchMessageException e) {
					}
				}
			} else if (messageType != null
					&& messageType == ATTACHMENT_MANIFEST) {
				removeManifestChunks(txn, m);
			}
			db.removeMessage(txn, m);
			return counted;
		} catch (NoSuchMessageException e) {
			return false;
		} catch (FormatException e) {
			removeAttachmentsLeniently(txn, g, m);
			try {
				removeReactionsTo(txn, g, m, true);
			} catch (FormatException ignored) {
			}
			try {
				db.removeMessage(txn, m);
			} catch (NoSuchMessageException gone) {
			}
			return true;
		}
	}

	private void removeAttachmentsLeniently(Transaction txn, GroupId g,
			MessageId m) throws DbException {
		BdfDictionary meta;
		try {
			meta = clientHelper.getMessageMetadataAsDictionary(txn, m);
		} catch (NoSuchMessageException | FormatException e) {
			return;
		}
		Object headers = meta.get(MSG_KEY_ATTACHMENT_HEADERS);
		if (!(headers instanceof BdfList)) return;
		boolean local;
		try {
			local = meta.getBoolean(MSG_KEY_LOCAL, false);
		} catch (FormatException e) {
			return;
		}
		BdfList list = (BdfList) headers;
		for (int i = 0; i < list.size(); i++) {
			try {
				BdfList header = list.getList(i);
				MessageId attachment = new MessageId(header.getRaw(0));
				removeAttachmentMessage(txn, attachment, local);
			} catch (NoSuchMessageException | FormatException
					| IllegalArgumentException e) {
			}
		}
	}

	static boolean isCountedMessage(BdfDictionary meta)
			throws FormatException {
		Integer messageType = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		if (messageType != null && (messageType
				== MessageTypes.GROUPTR_INVITE_OFFER
				|| isMemberInviteOfferType(messageType))) {
			return !meta.getBoolean(MSG_KEY_LOCAL, false)
					&& meta.getOptionalLong(MSG_KEY_TIMESTAMP) != null;
		}
		if (messageType != null && messageType != PRIVATE_MESSAGE
				&& messageType != MessageTypes.LINK_PREVIEW_MESSAGE) {
			return false;
		}
		return meta.getOptionalLong(MSG_KEY_TIMESTAMP) != null;
	}

	private void removeAttachmentMessage(Transaction txn, MessageId id,
			boolean local) throws DbException, FormatException {
		BdfDictionary meta =
				clientHelper.getMessageMetadataAsDictionary(txn, id);
		Integer type = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		if (type == null) return;
		if (type != ATTACHMENT && type != ATTACHMENT_MANIFEST) return;
		if (meta.getBoolean(MSG_KEY_LOCAL, false) != local) return;
		if (type == ATTACHMENT_MANIFEST) {
			removeManifestChunks(txn, id);
		}
		db.removeMessage(txn, id);
	}

	private void recalculateGroupCount(Transaction txn, GroupId g)
			throws DbException {
		try {
			int[] counts = new int[2];
			long[] latest = new long[1];
			visitMessageMetadata(txn, g, (id, meta) -> {
				if (!isCountedMessage(meta)) return;
				counts[0]++;
				if (!meta.getBoolean(MSG_KEY_READ, false)) counts[1]++;
				latest[0] = Math.max(latest[0], SenderTime.shown(
						meta.getLong(MSG_KEY_TIMESTAMP, 0L),
						meta.getLong(MSG_KEY_RECEIVED_AHEAD, 0L)));
			});
			messageTracker.resetGroupCount(txn, g, counts[0], counts[1],
					latest[0]);
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private void incomingReaction(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException,
			InvalidMessageException {
		GroupId groupId = m.getGroupId();
		byte[] targetIdBytes = meta.getRaw(MSG_KEY_TARGET_MESSAGE_ID);
		MessageId targetId = new MessageId(targetIdBytes);
		String emoji = meta.getString(MSG_KEY_REACTION_EMOJI);
		ContactId contactId = getContactId(txn, groupId);
		try {
			if (!db.getGroupId(txn, targetId).equals(groupId)
					|| db.getMessageState(txn, targetId)
					== MessageState.INVALID) {
				throw new InvalidMessageException();
			}
		} catch (NoSuchMessageException e) {
			throw new InvalidMessageException();
		}
		BdfDictionary targetMeta =
				clientHelper.getMessageMetadataAsDictionary(txn, targetId);
		long targetType = targetMeta.getLong(MSG_KEY_MSG_TYPE, -1L);
		if (targetType == MessageTypes.MESSAGE_REACTION
				|| targetType == MessageTypes.TYPING_INDICATOR) {
			throw new InvalidMessageException();
		}

		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		if (latestRemoteRemoval(txn, groupId, targetIdBytes, emoji)
				>= timestamp) {
			db.setCleanupDeadline(txn, m.getId(), 0L);
			return;
		}
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE,
						MessageTypes.MESSAGE_REACTION),
				new BdfEntry(MSG_KEY_TARGET_MESSAGE_ID, targetIdBytes));
		Map<MessageId, BdfDictionary> existing =
				clientHelper.getMessageMetadataAsDictionary(
						txn, groupId, query);
		for (Entry<MessageId, BdfDictionary> entry :
				existing.entrySet()) {
			if (entry.getKey().equals(m.getId())) continue;
			BdfDictionary eMeta = entry.getValue();
			if (eMeta.getBoolean(MSG_KEY_LOCAL)) continue;
			byte[] eTarget = eMeta.getRaw(MSG_KEY_TARGET_MESSAGE_ID);
			String eEmoji = eMeta.getString(MSG_KEY_REACTION_EMOJI);
			if (java.util.Arrays.equals(eTarget, targetIdBytes) &&
					emoji.equals(eEmoji)) {

				db.removeMessage(txn, entry.getKey());
				break;
			}
		}

		ReactionReceivedEvent event = new ReactionReceivedEvent(
				contactId, targetId, emoji, false);
		txn.attach(event);
	}

	static final long REACTION_REMOVAL_KEPT_MS = 7L * 24 * 60 * 60 * 1000;

	private void incomingReactionRemoved(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		GroupId groupId = m.getGroupId();
		byte[] targetIdBytes = meta.getRaw(MSG_KEY_TARGET_MESSAGE_ID);
		String emoji = meta.getString(MSG_KEY_REACTION_EMOJI);
		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		ContactId contactId = getContactId(txn, groupId);
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE,
						MessageTypes.MESSAGE_REACTION),
				new BdfEntry(MSG_KEY_TARGET_MESSAGE_ID, targetIdBytes),
				new BdfEntry(MSG_KEY_LOCAL, false));
		Map<MessageId, BdfDictionary> existing =
				clientHelper.getMessageMetadataAsDictionary(
						txn, groupId, query);
		for (Entry<MessageId, BdfDictionary> entry : existing.entrySet()) {
			BdfDictionary eMeta = entry.getValue();
			if (!emoji.equals(eMeta.getString(MSG_KEY_REACTION_EMOJI))) {
				continue;
			}
			if (eMeta.getLong(MSG_KEY_TIMESTAMP, 0L) > timestamp) continue;
			db.removeMessage(txn, entry.getKey());
		}
		db.setCleanupDeadline(txn, m.getId(), org.zerionproject.app.api
				.grouptr.GroupTrPost.expiryTime(timestamp,
						REACTION_REMOVAL_KEPT_MS));
		txn.attach(new ReactionReceivedEvent(contactId,
				new MessageId(targetIdBytes), emoji, false));
	}

	private long latestRemoteRemoval(Transaction txn, GroupId g,
			byte[] targetIdBytes, String emoji)
			throws DbException, FormatException {
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE,
						MessageTypes.MESSAGE_REACTION_REMOVED),
				new BdfEntry(MSG_KEY_TARGET_MESSAGE_ID, targetIdBytes),
				new BdfEntry(MSG_KEY_LOCAL, false));
		long latest = Long.MIN_VALUE;
		for (BdfDictionary r : clientHelper.getMessageMetadataAsDictionary(
				txn, g, query).values()) {
			if (!emoji.equals(r.getString(MSG_KEY_REACTION_EMOJI))) continue;
			latest = Math.max(latest, r.getLong(MSG_KEY_TIMESTAMP, 0L));
		}
		return latest;
	}

	private void incomingTypingIndicator(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		GroupId groupId = m.getGroupId();
		boolean isTyping = meta.getBoolean(MSG_KEY_IS_TYPING);
		ContactId contactId = getContactId(txn, groupId);
		TypingIndicatorReceivedEvent event =
				new TypingIndicatorReceivedEvent(contactId, isTyping);
		txn.attach(event);
		if (!meta.getBoolean(MSG_KEY_LOCAL, false)) {
			startEphemeralCleanupTimer(txn, m.getId());
		}
	}

	private void incomingLinkPreviewMessage(Transaction txn, Message m,
			BdfDictionary meta)
			throws DbException, FormatException, InvalidMessageException {
		GroupId groupId = m.getGroupId();
		Map<MessageId, BdfDictionary> controls =
				controlRecordsFor(txn, groupId, m.getId().getBytes());
		if (containsRemoteDelete(controls)) {
			throw new InvalidMessageException();
		}
		applyPendingPin(txn, groupId, m.getId(), meta, controls);
		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		long shownTime = noteIfAhead(txn, m.getId(), timestamp);
		boolean local = meta.getBoolean(MSG_KEY_LOCAL);
		boolean read = meta.getBoolean(MSG_KEY_READ);
		boolean hasText = meta.getBoolean(MSG_KEY_HAS_TEXT);
		PrivateMessageHeader header = new PrivateMessageHeader(
				m.getId(), groupId, shownTime, local, read,
				false, false, hasText, java.util.Collections.emptyList(),
				NO_AUTO_DELETE_TIMER);
		ContactId contactId = getContactId(txn, groupId);
		PrivateMessageReceivedEvent event =
				new PrivateMessageReceivedEvent(header, contactId);
		txn.attach(event);
		conversationManager.trackIncomingMessage(txn, m);
	}

	private boolean peerSupportsExtendedMessages(Transaction txn,
			ContactId contactId) throws DbException {

		return true;
	}

	@Override
	public boolean addLocalReaction(ContactId contactId,
			MessageId targetMessageId, String emoji) throws DbException {
		return db.transactionWithResult(false, txn -> {
			if (!peerSupportsExtendedMessages(txn, contactId)) return true;
			try {
				Contact contact = db.getContact(txn, contactId);
				GroupId groupId = getContactGroup(contact).getId();

				BdfDictionary query = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MSG_TYPE,
								MessageTypes.MESSAGE_REACTION));
				Map<MessageId, BdfDictionary> existing =
						clientHelper.getMessageMetadataAsDictionary(
								txn, groupId, query);
				for (Entry<MessageId, BdfDictionary> entry :
						existing.entrySet()) {
					BdfDictionary eMeta = entry.getValue();
					if (!eMeta.getBoolean(MSG_KEY_LOCAL)) continue;
					byte[] eTarget =
							eMeta.getRaw(MSG_KEY_TARGET_MESSAGE_ID);
					String eEmoji =
							eMeta.getString(MSG_KEY_REACTION_EMOJI);
					if (java.util.Arrays.equals(eTarget,
							targetMessageId.getBytes()) &&
							emoji.equals(eEmoji)) {

						db.removeMessage(txn, entry.getKey());
						ReactionReceivedEvent event =
								new ReactionReceivedEvent(contactId,
										targetMessageId, emoji, true);
						txn.attach(event);
						return sendReactionRemoval(txn, contactId, groupId,
								targetMessageId, emoji);
					}
				}

				long timestamp = System.currentTimeMillis();
				BdfList body = BdfList.of(MessageTypes.MESSAGE_REACTION,
						targetMessageId.getBytes(), emoji);
				Message m = clientHelper.createMessage(
						groupId, timestamp, body);
				BdfDictionary meta = new BdfDictionary();
				meta.put(MSG_KEY_TIMESTAMP, timestamp);
				meta.put(MSG_KEY_LOCAL, true);
				meta.put(MSG_KEY_READ, true);
				meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_REACTION);
				meta.put(MSG_KEY_TARGET_MESSAGE_ID,
						targetMessageId.getBytes());
				meta.put(MSG_KEY_REACTION_EMOJI, emoji);
				clientHelper.addLocalMessage(txn, m, meta, true, false);
				userMessages.noteUserMessage(m.getId());
				ReactionReceivedEvent event = new ReactionReceivedEvent(
						contactId, targetMessageId, emoji, true);
				txn.attach(event);
				return true;
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	private boolean sendReactionRemoval(Transaction txn, ContactId contactId,
			GroupId groupId, MessageId targetMessageId, String emoji)
			throws DbException, FormatException {
		if (getContactClientMinorVersion(txn, contactId)
				< REACTION_REMOVAL_MIN_VERSION) {
			return false;
		}
		long timestamp = System.currentTimeMillis();
		BdfList body = BdfList.of(MessageTypes.MESSAGE_REACTION_REMOVED,
				targetMessageId.getBytes(), emoji);
		Message m = clientHelper.createMessage(groupId, timestamp, body);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, timestamp);
		meta.put(MSG_KEY_LOCAL, true);
		meta.put(MSG_KEY_READ, true);
		meta.put(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_REACTION_REMOVED);
		meta.put(MSG_KEY_TARGET_MESSAGE_ID, targetMessageId.getBytes());
		meta.put(MSG_KEY_REACTION_EMOJI, emoji);
		clientHelper.addLocalMessage(txn, m, meta, true, false);
		userMessages.noteUserMessage(m.getId());
		db.setCleanupTimerDuration(txn, m.getId(), REACTION_REMOVAL_KEPT_MS);
		return true;
	}

	static final long EDIT_DELETE_KEPT_MS = 7L * 24 * 60 * 60 * 1000;

	static final long CONTROL_KEPT_AFTER_ACK_MS = 60_000L;

	static final int MAX_PENDING_CONTROL_RECORDS = 500;

	private void incomingMessageEdit(Transaction txn, Message m,
			BdfDictionary meta)
			throws DbException, FormatException, InvalidMessageException {
		GroupId g = m.getGroupId();
		byte[] targetBytes = meta.getRaw(MSG_KEY_TARGET_MESSAGE_ID);
		long editedAt = meta.getLong(MSG_KEY_TIMESTAMP);
		MessageId target = resolveMeshParent(txn, g, targetBytes);
		if (target == null) {
			if (isDeletedForEveryone(txn, g, targetBytes)) {
				throw new InvalidMessageException();
			}
			if (!replacePendingEdits(txn, g, targetBytes, editedAt)) {
				throw new InvalidMessageException();
			}
			keepPending(txn, g, m.getId(), MessageTypes.MESSAGE_EDIT,
					editRetention(txn, g));
			return;
		}
		EditOutcome outcome = applyRemoteEdit(txn, g, target,
				meta.getString(MSG_KEY_EDITED_TEXT), editedAt, true, null);
		if (outcome == EditOutcome.SUPERSEDED) {
			throw new InvalidMessageException();
		}
		if (outcome == EditOutcome.APPLIED) purgeRemoteEdits(txn, g, target);
		db.setCleanupDeadline(txn, m.getId(), 0L);
	}

	private boolean replacePendingEdits(Transaction txn, GroupId g,
			byte[] target, long editedAt) throws DbException, FormatException {
		List<MessageId> older = new ArrayList<>();
		for (Entry<MessageId, BdfDictionary> e :
				controlRecordsFor(txn, g, target).entrySet()) {
			BdfDictionary edit = e.getValue();
			if (!isRemoteRecord(edit, MessageTypes.MESSAGE_EDIT)) continue;
			if (edit.getLong(MSG_KEY_TIMESTAMP, 0L) >= editedAt) return false;
			older.add(e.getKey());
		}
		for (MessageId id : older) db.removeMessage(txn, id);
		return true;
	}

	private void incomingMessageDelete(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		GroupId g = m.getGroupId();
		byte[] targetBytes = meta.getRaw(MSG_KEY_TARGET_MESSAGE_ID);
		MessageId target = resolveMeshParent(txn, g, targetBytes);
		if (target != null) {
			applyRemoteDelete(txn, g, target);
		} else {
			withdrawUndelivered(txn, g, targetBytes);
			purgeRemoteEdits(txn, g, new MessageId(targetBytes));
		}
		keepPending(txn, g, m.getId(), MessageTypes.MESSAGE_DELETE,
				EDIT_DELETE_KEPT_MS);
	}

	private void keepPending(Transaction txn, GroupId g, MessageId record,
			int type, long keptMs) throws DbException, FormatException {
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, type),
				new BdfEntry(MSG_KEY_LOCAL, false));
		if (clientHelper.getMessageIds(txn, g, query).size()
				> MAX_PENDING_CONTROL_RECORDS) {
			db.setCleanupDeadline(txn, record, 0L);
			return;
		}
		db.setCleanupDeadline(txn, record,
				System.currentTimeMillis() + keptMs);
	}

	private long editRetention(Transaction txn, GroupId g)
			throws DbException {
		long timer = autoDeleteManager.getAutoDeleteTimer(txn,
				getContactId(txn, g));
		if (timer <= 0) return EDIT_DELETE_KEPT_MS;
		return Math.min(timer, EDIT_DELETE_KEPT_MS);
	}

	private enum EditOutcome {
		APPLIED, SUPERSEDED, REFUSED
	}

	private EditOutcome applyRemoteEdit(Transaction txn, GroupId g,
			MessageId target, String text, long editedAt, boolean notify,
			@Nullable BdfDictionary targetMeta)
			throws DbException, FormatException {
		BdfDictionary t = targetMeta;
		if (t == null) {
			try {
				t = clientHelper.getMessageMetadataAsDictionary(txn, target);
			} catch (NoSuchMessageException e) {
				return EditOutcome.REFUSED;
			}
		}
		if (!isEditableTarget(txn, target, t, false)) {
			return EditOutcome.REFUSED;
		}
		if (!MessageEdits.withinEditWindow(t.getLong(MSG_KEY_TIMESTAMP),
				editedAt)) {
			return EditOutcome.REFUSED;
		}
		Long previous = t.getOptionalLong(MSG_KEY_EDITED_AT);
		if (previous != null && previous >= editedAt) {
			return EditOutcome.SUPERSEDED;
		}
		BdfDictionary update = new BdfDictionary();
		update.put(MSG_KEY_EDITED_TEXT, text);
		update.put(MSG_KEY_EDITED_AT, editedAt);
		clientHelper.mergeMessageMetadata(txn, target, update);
		t.putAll(update);
		ContactId c = getContactId(txn, g);
		keepOrEraseOriginal(txn, c, target, t);
		if (notify) {
			txn.attach(new PrivateMessageEditedEvent(c, target, text, false));
		}
		return EditOutcome.APPLIED;
	}

	private boolean applyPendingEdits(Transaction txn, GroupId g,
			MessageId target, BdfDictionary targetMeta,
			Map<MessageId, BdfDictionary> controls)
			throws DbException, FormatException {
		List<MessageId> edits = new ArrayList<>();
		Map<MessageId, Long> editedAt = new HashMap<>();
		for (Entry<MessageId, BdfDictionary> e : controls.entrySet()) {
			BdfDictionary edit = e.getValue();
			if (!isRemoteRecord(edit, MessageTypes.MESSAGE_EDIT)) continue;
			edits.add(e.getKey());
			editedAt.put(e.getKey(), edit.getLong(MSG_KEY_TIMESTAMP, 0L));
		}
		edits.sort((a, b) -> Long.compare(editedAt.get(b), editedAt.get(a)));
		MessageId applied = null;
		for (MessageId id : edits) {
			String text = controls.get(id).getOptionalString(
					MSG_KEY_EDITED_TEXT);
			if (text == null) continue;
			if (applyRemoteEdit(txn, g, target, text, editedAt.get(id), false,
					targetMeta) == EditOutcome.APPLIED) {
				applied = id;
				break;
			}
		}
		for (MessageId id : edits) {
			if (id.equals(applied)) db.setCleanupDeadline(txn, id, 0L);
			else db.removeMessage(txn, id);
		}
		return applied != null;
	}

	static final String EDITS_NAMESPACE = "messaging.edits";

	static final String KEY_ORIGINALS_CHECKED = "originalsChecked";

	private void keepOrEraseOriginal(Transaction txn, ContactId c,
			MessageId id, BdfDictionary meta)
			throws DbException, FormatException {
		try {
			if (originalErasable(txn, c, id, meta)) {
				eraseOriginal(txn, id, meta);
			} else if (!meta.getBoolean(MSG_KEY_ORIGINAL_KEPT, false)) {
				BdfDictionary kept = BdfDictionary.of(
						new BdfEntry(MSG_KEY_ORIGINAL_KEPT, true));
				clientHelper.mergeMessageMetadata(txn, id, kept);
				meta.putAll(kept);
			}
		} catch (NoSuchMessageException e) {
		}
	}

	private boolean originalErasable(Transaction txn, ContactId c,
			MessageId id, BdfDictionary meta)
			throws DbException, FormatException {
		if (!hasEditedText(meta)) return false;
		if (db.getMessageState(txn, id) != MessageState.DELIVERED) {
			return false;
		}
		return !meta.getBoolean(MSG_KEY_LOCAL, false)
				|| db.getMessageStatus(txn, c, id).isSeen();
	}

	private void eraseOriginal(Transaction txn, MessageId id,
			BdfDictionary meta) throws DbException, FormatException {
		db.eraseMessageBody(txn, id);
		if (meta.remove(MSG_KEY_ORIGINAL_KEPT) != null) {
			clientHelper.mergeMessageMetadata(txn, id, BdfDictionary.of(
					new BdfEntry(MSG_KEY_ORIGINAL_KEPT, NULL_VALUE)));
		}
	}

	private void eraseKeptOriginals(Transaction txn) throws DbException {
		boolean checked = db.getSettings(txn, EDITS_NAMESPACE)
				.getBoolean(KEY_ORIGINALS_CHECKED, false);
		boolean complete = true;
		for (Contact c : db.getContacts(txn)) {
			GroupId g = getContactGroup(c).getId();
			Map<MessageId, BdfDictionary> candidates;
			try {
				candidates = checked ? keptOriginals(txn, g)
						: editedMessages(txn, g);
			} catch (FormatException e) {
				complete = false;
				continue;
			}
			for (Entry<MessageId, BdfDictionary> e : candidates.entrySet()) {
				try {
					keepOrEraseOriginal(txn, c.getId(), e.getKey(),
							e.getValue());
				} catch (FormatException ignored) {
				}
			}
		}
		if (!checked && complete) markOriginalsChecked(txn);
	}

	private Map<MessageId, BdfDictionary> keptOriginals(Transaction txn,
			GroupId g) throws DbException, FormatException {
		BdfDictionary query =
				BdfDictionary.of(new BdfEntry(MSG_KEY_ORIGINAL_KEPT, true));
		try {
			return clientHelper.getMessageMetadataAsDictionary(txn, g, query);
		} catch (FormatException e) {
			return editedOneByOne(txn,
					clientHelper.getMessageIds(txn, g, query));
		}
	}

	private Map<MessageId, BdfDictionary> editedMessages(Transaction txn,
			GroupId g) throws DbException {
		Map<MessageId, BdfDictionary> edited = new HashMap<>();
		try {
			visitMessageMetadata(txn, g, (id, meta) -> {
				try {
					if (hasEditedText(meta)) edited.put(id, meta);
				} catch (FormatException e) {
				}
			});
			return edited;
		} catch (FormatException e) {
			return editedOneByOne(txn, db.getMessageIds(txn, g));
		}
	}

	private Map<MessageId, BdfDictionary> editedOneByOne(Transaction txn,
			Collection<MessageId> ids) throws DbException {
		Map<MessageId, BdfDictionary> edited = new HashMap<>();
		for (MessageId id : ids) {
			try {
				BdfDictionary meta =
						clientHelper.getMessageMetadataAsDictionary(txn, id);
				if (hasEditedText(meta)) edited.put(id, meta);
			} catch (NoSuchMessageException | FormatException e) {
			}
		}
		return edited;
	}

	private void markOriginalsChecked(Transaction txn) throws DbException {
		Settings s = new Settings();
		s.putBoolean(KEY_ORIGINALS_CHECKED, true);
		db.mergeSettings(txn, s, EDITS_NAMESPACE);
	}

	void eraseKeptOriginals(Transaction txn, ContactId c,
			Collection<MessageId> candidates) throws DbException {
		GroupId g = getContactGroup(db.getContact(txn, c)).getId();
		for (MessageId id : candidates) {
			BdfDictionary meta = keptOriginal(txn, c, g, id);
			if (meta == null) continue;
			try {
				eraseOriginal(txn, id, meta);
			} catch (NoSuchMessageException | FormatException e) {
			}
		}
	}

	Collection<MessageId> findKeptOriginals(Transaction txn, ContactId c,
			Collection<MessageId> candidates) throws DbException {
		GroupId g = getContactGroup(db.getContact(txn, c)).getId();
		List<MessageId> found = new ArrayList<>();
		for (MessageId id : candidates) {
			if (keptOriginal(txn, c, g, id) != null) found.add(id);
		}
		return found;
	}

	@Nullable
	private BdfDictionary keptOriginal(Transaction txn, ContactId c,
			GroupId g, MessageId id) throws DbException {
		try {
			BdfDictionary meta =
					clientHelper.getMessageMetadataAsDictionary(txn, id);
			if (!meta.getBoolean(MSG_KEY_ORIGINAL_KEPT, false)) return null;
			if (!db.getGroupId(txn, id).equals(g)) return null;
			if (!originalErasable(txn, c, id, meta)) return null;
			return meta;
		} catch (NoSuchMessageException | FormatException e) {
			return null;
		}
	}

	private static boolean hasEditedText(BdfDictionary meta)
			throws FormatException {
		Integer type = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		if (type != null && type != PRIVATE_MESSAGE) return false;
		return meta.getOptionalString(MSG_KEY_EDITED_TEXT) != null;
	}

	private void applyRemoteDelete(Transaction txn, GroupId g,
			MessageId target) throws DbException, FormatException {
		BdfDictionary t;
		try {
			t = clientHelper.getMessageMetadataAsDictionary(txn, target);
		} catch (NoSuchMessageException e) {
			return;
		}
		if (!isRetractable(t) || t.getBoolean(MSG_KEY_LOCAL, true)) return;
		boolean unread = !t.getBoolean(MSG_KEY_READ, true);
		removeReactionsTo(txn, g, target, false);
		deleteMessages(txn, g, singletonList(target));
		txn.attach(new MessageDeletedForEveryoneEvent(getContactId(txn, g),
				target, unread));
	}

	private void withdrawUndelivered(Transaction txn, GroupId g,
			byte[] target) throws DbException, FormatException {
		if (target.length != UniqueId.LENGTH) return;
		MessageId id = new MessageId(target);
		try {
			if (!db.getGroupId(txn, id).equals(g)) return;
			MessageState state = db.getMessageState(txn, id);
			if (state == MessageState.DELIVERED
					|| state == MessageState.INVALID) {
				return;
			}
			BdfDictionary meta = metadataParser.parse(
					db.getMessageMetadataForValidator(txn, id));
			if (!isRetractable(meta) || meta.getBoolean(MSG_KEY_LOCAL, true)) {
				return;
			}
			purgeRemoteEdits(txn, g, id);
			removeArrivedAttachments(txn, g, meta);
			db.setMessageState(txn, id, MessageState.INVALID);
			db.deleteMessage(txn, id);
			db.deleteMessageMetadata(txn, id);
		} catch (NoSuchMessageException e) {
		}
	}

	private void removeArrivedAttachments(Transaction txn, GroupId g,
			BdfDictionary pendingMeta) throws DbException, FormatException {
		if (pendingMeta.getOptionalList(MSG_KEY_ATTACHMENT_HEADERS) == null) {
			return;
		}
		for (AttachmentHeader h : parseAttachmentHeaders(g, pendingMeta)) {
			try {
				if (!db.getGroupId(txn, h.getMessageId()).equals(g)) continue;
				removeAttachmentMessage(txn, h.getMessageId(), false);
			} catch (NoSuchMessageException e) {
			}
		}
	}

	private Map<MessageId, BdfDictionary> controlRecordsFor(Transaction txn,
			GroupId g, byte[] target) throws DbException, FormatException {
		return clientHelper.getMessageMetadataAsDictionary(txn, g,
				BdfDictionary.of(new BdfEntry(MSG_KEY_TARGET_MESSAGE_ID,
						target)));
	}

	private static boolean isRemoteRecord(BdfDictionary meta, int type)
			throws FormatException {
		Integer t = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		return t != null && t == type && !meta.getBoolean(MSG_KEY_LOCAL, true);
	}

	private static boolean containsRemoteDelete(
			Map<MessageId, BdfDictionary> controls) throws FormatException {
		for (BdfDictionary c : controls.values()) {
			if (isRemoteRecord(c, MessageTypes.MESSAGE_DELETE)) return true;
		}
		return false;
	}

	private boolean isDeletedForEveryone(Transaction txn, GroupId g,
			byte[] target) throws DbException, FormatException {
		return containsRemoteDelete(controlRecordsFor(txn, g, target));
	}

	private void purgeRemoteEdits(Transaction txn, GroupId g, MessageId m)
			throws DbException, FormatException {
		for (Entry<MessageId, BdfDictionary> e :
				controlRecordsFor(txn, g, m.getBytes()).entrySet()) {
			if (isRemoteRecord(e.getValue(), MessageTypes.MESSAGE_EDIT)) {
				db.removeMessage(txn, e.getKey());
			}
		}
	}

	private boolean isControlRecord(Transaction txn, MessageId m)
			throws DbException {
		try {
			Integer type = clientHelper.getMessageMetadataAsDictionary(txn, m)
					.getOptionalInt(MSG_KEY_MSG_TYPE);
			return type != null && (type == MessageTypes.MESSAGE_EDIT
					|| type == MessageTypes.MESSAGE_DELETE
					|| type == MessageTypes.VIEW_ONCE_OPENED
					|| type == MessageTypes.MESSAGE_PIN);
		} catch (NoSuchMessageException | FormatException e) {
			return false;
		}
	}

	private void removeReactionsTo(Transaction txn, GroupId g,
			MessageId target, boolean keepUnackedRetractions)
			throws DbException, FormatException {
		ContactId c = null;
		for (Entry<MessageId, BdfDictionary> e :
				controlRecordsFor(txn, g, target.getBytes()).entrySet()) {
			BdfDictionary meta = e.getValue();
			Integer type = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
			if (type == null || (type != MessageTypes.MESSAGE_REACTION
					&& type != MessageTypes.MESSAGE_REACTION_REMOVED)) {
				continue;
			}
			if (keepUnackedRetractions
					&& type == MessageTypes.MESSAGE_REACTION_REMOVED
					&& meta.getBoolean(MSG_KEY_LOCAL, false)) {
				if (c == null) c = getContactId(txn, g);
				if (!ackedByContact(txn, c, e.getKey())) continue;
			}
			db.removeMessage(txn, e.getKey());
		}
	}

	private boolean ackedByContact(Transaction txn, ContactId c, MessageId id)
			throws DbException {
		try {
			return db.getMessageStatus(txn, c, id).isSeen();
		} catch (NoSuchMessageException e) {
			return true;
		}
	}

	private static boolean isRetractable(BdfDictionary meta)
			throws FormatException {
		Integer type = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		return type == null || type == PRIVATE_MESSAGE
				|| type == MessageTypes.LINK_PREVIEW_MESSAGE;
	}

	private boolean isEditableTarget(Transaction txn, MessageId id,
			BdfDictionary meta, boolean local)
			throws DbException, FormatException {
		Integer type = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		if (type != null && type != PRIVATE_MESSAGE) return false;
		if (meta.getBoolean(MSG_KEY_LOCAL, !local) != local) return false;
		if (meta.getBoolean(MSG_KEY_MESH, false)) return false;
		if (type != null && !meta.getBoolean(MSG_KEY_HAS_TEXT, false)) {
			return false;
		}
		if (meta.getOptionalLong(MSG_KEY_TIMESTAMP) == null) return false;
		String current = meta.getOptionalString(MSG_KEY_EDITED_TEXT);
		if (current == null) current = originalText(txn, id);
		return MessageEdits.isEditableText(current);
	}

	@Nullable
	private String originalText(Transaction txn, MessageId id)
			throws DbException, FormatException {
		try {
			return bodyText(txn, id);
		} catch (NoSuchMessageException e) {
			return null;
		}
	}

	private boolean reachedContact(Transaction txn, ContactId c, MessageId id)
			throws DbException {
		try {
			return db.getMessageStatus(txn, c, id).isSent();
		} catch (NoSuchMessageException e) {
			return true;
		}
	}

	private boolean anEditReachedContact(Transaction txn, ContactId c,
			GroupId g, MessageId target) throws DbException, FormatException {
		for (Entry<MessageId, BdfDictionary> e :
				controlRecordsFor(txn, g, target.getBytes()).entrySet()) {
			BdfDictionary meta = e.getValue();
			Integer t = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
			if (t != null && t == MessageTypes.MESSAGE_EDIT
					&& meta.getBoolean(MSG_KEY_LOCAL, false)
					&& reachedContact(txn, c, e.getKey())) {
				return true;
			}
		}
		return false;
	}

	private MessageId addLocalControlMessage(Transaction txn, GroupId g,
			long timestamp, BdfList body, int type, @Nullable MessageId target,
			boolean userAction) throws DbException, FormatException {
		Message m = clientHelper.createMessage(g, timestamp, body);
		BdfDictionary meta = new BdfDictionary();
		meta.put(MSG_KEY_TIMESTAMP, timestamp);
		meta.put(MSG_KEY_LOCAL, true);
		meta.put(MSG_KEY_READ, true);
		meta.put(MSG_KEY_MSG_TYPE, type);
		if (target != null) {
			meta.put(MSG_KEY_TARGET_MESSAGE_ID, target.getBytes());
		}
		clientHelper.addLocalMessage(txn, m, meta, true, false);
		if (userAction) userMessages.noteUserMessage(m.getId());
		db.setCleanupTimerDuration(txn, m.getId(), CONTROL_KEPT_AFTER_ACK_MS);
		return m.getId();
	}

	private void removeLocalControlMessages(Transaction txn, GroupId g,
			int type, MessageId target) throws DbException, FormatException {
		for (Entry<MessageId, BdfDictionary> e :
				controlRecordsFor(txn, g, target.getBytes()).entrySet()) {
			BdfDictionary meta = e.getValue();
			Integer t = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
			if (t != null && t == type && meta.getBoolean(MSG_KEY_LOCAL, false)) {
				db.removeMessage(txn, e.getKey());
			}
		}
	}

	@Override
	public boolean supportsEditAndDelete(ContactId c) throws DbException {
		return db.transactionWithResult(true, txn ->
				getContactClientMinorVersion(txn, c)
						>= EDIT_DELETE_MIN_VERSION);
	}

	@Override
	public EditResult editMessage(ContactId c, MessageId target, String text)
			throws DbException {
		return db.transactionWithResult(false, txn -> {
			try {
				int minorVersion = getContactClientMinorVersion(txn, c);
				if (minorVersion < EDIT_DELETE_MIN_VERSION) {
					return EditResult.NOT_SUPPORTED_BY_CONTACT;
				}
				GroupId g = getContactGroup(db.getContact(txn, c)).getId();
				BdfDictionary t;
				try {
					if (!db.getGroupId(txn, target).equals(g)) {
						return EditResult.NOT_EDITABLE;
					}
					t = clientHelper.getMessageMetadataAsDictionary(txn,
							target);
				} catch (NoSuchMessageException e) {
					return EditResult.NOT_EDITABLE;
				}
				if (!isEditableTarget(txn, target, t, true)
						|| !MessageEdits.isEditableText(text)
						|| utf8IsTooLong(text,
								MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH)) {
					return EditResult.NOT_EDITABLE;
				}
				long sentAt = t.getLong(MSG_KEY_TIMESTAMP);
				long editedAt = Math.max(System.currentTimeMillis(),
						sentAt + 1);
				Long previous = t.getOptionalLong(MSG_KEY_EDITED_AT);
				if (previous != null) {
					editedAt = Math.max(editedAt, previous + 1);
				}
				if (!MessageEdits.withinEditWindow(sentAt, editedAt)) {
					return EditResult.TOO_LATE;
				}
				removeLocalControlMessages(txn, g, MessageTypes.MESSAGE_EDIT,
						target);
				BdfList edit = BdfList.of(MessageTypes.MESSAGE_EDIT,
						target.getBytes(), text);
				if (minorVersion >= SALTED_TEXT_MIN_VERSION) {
					byte[] salt = new byte[BODY_SALT_LENGTH];
					crypto.getSecureRandom().nextBytes(salt);
					edit.add(salt);
				}
				addLocalControlMessage(txn, g, editedAt, edit,
						MessageTypes.MESSAGE_EDIT, target, true);
				BdfDictionary update = new BdfDictionary();
				update.put(MSG_KEY_EDITED_TEXT, text);
				update.put(MSG_KEY_EDITED_AT, editedAt);
				clientHelper.mergeMessageMetadata(txn, target, update);
				t.putAll(update);
				keepOrEraseOriginal(txn, c, target, t);
				txn.requestPurge();
				txn.attach(new PrivateMessageEditedEvent(c, target, text,
						true));
				return EditResult.EDITED;
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	@Override
	public boolean deleteForEveryone(ContactId c,
			Collection<MessageId> messageIds) throws DbException {
		return db.transactionWithResult(false, txn -> {
			try {
				boolean supported = getContactClientMinorVersion(txn, c)
						>= EDIT_DELETE_MIN_VERSION;
				GroupId g = getContactGroup(db.getContact(txn, c)).getId();
				boolean everyone = true;
				List<MessageId> toDelete = new ArrayList<>();
				long timestamp = System.currentTimeMillis();
				for (MessageId id : messageIds) {
					BdfDictionary t;
					try {
						if (!db.getGroupId(txn, id).equals(g)) continue;
						t = clientHelper.getMessageMetadataAsDictionary(txn,
								id);
					} catch (NoSuchMessageException e) {
						continue;
					}
					toDelete.add(id);
					if (!isRetractable(t)
							|| !t.getBoolean(MSG_KEY_LOCAL, false)) {
						continue;
					}
					boolean reached = reachedContact(txn, c, id)
							|| anEditReachedContact(txn, c, g, id);
					removeLocalControlMessages(txn, g,
							MessageTypes.MESSAGE_EDIT, id);
					if (t.getBoolean(MSG_KEY_MESH, false)) {
						everyone = false;
						continue;
					}
					if (!reached) continue;
					if (!supported) {
						everyone = false;
						continue;
					}
					addLocalControlMessage(txn, g, timestamp,
							BdfList.of(MessageTypes.MESSAGE_DELETE,
									id.getBytes()),
							MessageTypes.MESSAGE_DELETE, id, true);
				}
				deleteMessages(txn, g, toDelete);
				return everyone;
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	private void requireViewOnceSupport(Transaction txn, PrivateMessage m,
			boolean mesh) throws DbException {
		ContactId c = getContactId(txn, m.getMessage().getGroupId());
		if (mesh || getContactClientMinorVersion(txn, c)
				< VIEW_ONCE_MIN_VERSION) {
			throw new ViewOnceNotSupportedException();
		}
	}

	@Override
	public boolean supportsPin(ContactId c) throws DbException {
		return db.transactionWithResult(true, txn ->
				getContactClientMinorVersion(txn, c) >= PIN_MIN_VERSION);
	}

	@Override
	public PinResult pinMessage(ContactId c, MessageId m) throws DbException {
		return db.transactionWithResult(false, txn -> {
			try {
				GroupId g = getContactGroup(db.getContact(txn, c)).getId();
				BdfDictionary t = pinnableTarget(txn, g, m);
				if (t == null) return PinResult.NOT_PINNABLE;
				long timestamp = nextPinTime(txn, g);
				removeLocalPinRecords(txn, g);
				purgeRemotePins(txn, g, null, Long.MAX_VALUE);
				MessageId record = null;
				if (!t.getBoolean(MSG_KEY_MESH, false)
						&& getContactClientMinorVersion(txn, c)
						>= PIN_MIN_VERSION) {
					record = addLocalControlMessage(txn, g, timestamp,
							BdfList.of(MessageTypes.MESSAGE_PIN, m.getBytes()),
							MessageTypes.MESSAGE_PIN, m, true);
				}
				boolean told = record != null;
				storePinnedMessage(txn, g, m, true, timestamp, record);
				txn.attach(new PinnedMessageChangedEvent(c, m, true));
				return told ? PinResult.PINNED : PinResult.PINNED_HERE_ONLY;
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	@Override
	public boolean unpinMessage(ContactId c) throws DbException {
		return db.transactionWithResult(false, txn -> {
			try {
				GroupId g = getContactGroup(db.getContact(txn, c)).getId();
				long timestamp = nextPinTime(txn, g);
				purgeRemotePins(txn, g, null, Long.MAX_VALUE);
				if (readPinnedId(txn, g) == null) return true;
				removeLocalPinRecords(txn, g);
				boolean told = getContactClientMinorVersion(txn, c)
						>= PIN_MIN_VERSION;
				MessageId record = null;
				if (told) {
					record = addLocalControlMessage(txn, g, timestamp,
							BdfList.of(MessageTypes.MESSAGE_PIN, NULL_VALUE),
							MessageTypes.MESSAGE_PIN, null, true);
				}
				markUnpinned(txn, g, timestamp, record);
				txn.attach(new PinnedMessageChangedEvent(c, null, true));
				return told;
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	@Override
	@Nullable
	public PinnedMessage getPinnedMessage(ContactId c) throws DbException {
		return db.transactionWithNullableResult(true, txn ->
				getPinnedMessage(txn, c));
	}

	@Override
	@Nullable
	public PinnedMessage getPinnedMessage(Transaction txn, ContactId c)
			throws DbException {
		GroupId g = getContactGroup(db.getContact(txn, c)).getId();
		try {
			return readPinnedMessage(txn, g);
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	@Nullable
	private PinnedMessage readPinnedMessage(Transaction txn, GroupId g)
			throws DbException, FormatException {
		BdfDictionary meta = clientHelper.getGroupMetadataAsDictionary(txn, g);
		byte[] id = meta.getOptionalRaw(GROUP_KEY_PINNED_MESSAGE_ID);
		if (id == null || id.length != UniqueId.LENGTH) return null;
		MessageId m = new MessageId(id);
		try {
			if (!db.getGroupId(txn, m).equals(g)) return null;
		} catch (NoSuchMessageException e) {
			return null;
		}
		return new PinnedMessage(m,
				meta.getBoolean(GROUP_KEY_PINNED_LOCAL, false),
				meta.getLong(GROUP_KEY_PINNED_AT, 0L));
	}

	private void storePinnedMessage(Transaction txn, GroupId g, MessageId m,
			boolean local, long timestamp, @Nullable MessageId record)
			throws DbException, FormatException {
		BdfDictionary update = new BdfDictionary();
		update.put(GROUP_KEY_PINNED_MESSAGE_ID, m.getBytes());
		update.put(GROUP_KEY_PINNED_LOCAL, local);
		update.put(GROUP_KEY_PINNED_AT, timestamp);
		update.put(GROUP_KEY_PINNED_RECORD_ID,
				record == null ? NULL_VALUE : record.getBytes());
		clientHelper.mergeGroupMetadata(txn, g, update);
	}

	@Nullable
	private byte[] readPinnedId(Transaction txn, GroupId g)
			throws DbException, FormatException {
		return clientHelper.getGroupMetadataAsDictionary(txn, g)
				.getOptionalRaw(GROUP_KEY_PINNED_MESSAGE_ID);
	}

	private long nextPinTime(Transaction txn, GroupId g)
			throws DbException, FormatException {
		Long stored = clientHelper.getGroupMetadataAsDictionary(txn, g)
				.getOptionalLong(GROUP_KEY_PINNED_AT);
		long last = stored == null ? Long.MIN_VALUE : stored;
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_PIN),
				new BdfEntry(MSG_KEY_LOCAL, false));
		for (BdfDictionary meta : clientHelper
				.getMessageMetadataAsDictionary(txn, g, query).values()) {
			last = Math.max(last, meta.getLong(MSG_KEY_TIMESTAMP, 0L));
		}
		long now = System.currentTimeMillis();
		return last < now ? now : last + 1;
	}

	static boolean isNewerPinRecord(@Nullable Long storedAt,
			@Nullable byte[] storedRecord, long at, MessageId record) {
		if (storedAt == null) return true;
		if (at != storedAt) return at > storedAt;
		if (storedRecord == null) return true;
		byte[] id = record.getBytes();
		for (int i = 0; i < id.length && i < storedRecord.length; i++) {
			int a = id[i] & 0xFF, b = storedRecord[i] & 0xFF;
			if (a != b) return a > b;
		}
		return id.length > storedRecord.length;
	}

	private boolean isNewerPinRecord(Transaction txn, GroupId g, long at,
			MessageId record) throws DbException, FormatException {
		BdfDictionary meta = clientHelper.getGroupMetadataAsDictionary(txn, g);
		return isNewerPinRecord(meta.getOptionalLong(GROUP_KEY_PINNED_AT),
				meta.getOptionalRaw(GROUP_KEY_PINNED_RECORD_ID), at, record);
	}

	private boolean markUnpinned(Transaction txn, GroupId g, long at,
			@Nullable MessageId record) throws DbException, FormatException {
		boolean had = readPinnedId(txn, g) != null;
		BdfDictionary update = new BdfDictionary();
		update.put(GROUP_KEY_PINNED_MESSAGE_ID, NULL_VALUE);
		update.put(GROUP_KEY_PINNED_LOCAL, NULL_VALUE);
		update.put(GROUP_KEY_PINNED_AT, at);
		update.put(GROUP_KEY_PINNED_RECORD_ID,
				record == null ? NULL_VALUE : record.getBytes());
		clientHelper.mergeGroupMetadata(txn, g, update);
		return had;
	}

	private boolean clearPinnedMessage(Transaction txn, GroupId g,
			@Nullable MessageId onlyIf) throws DbException, FormatException {
		BdfDictionary meta = clientHelper.getGroupMetadataAsDictionary(txn, g);
		byte[] id = meta.getOptionalRaw(GROUP_KEY_PINNED_MESSAGE_ID);
		if (id == null) return false;
		if (onlyIf != null && !Arrays.equals(id, onlyIf.getBytes())) {
			return false;
		}
		BdfDictionary update = new BdfDictionary();
		update.put(GROUP_KEY_PINNED_MESSAGE_ID, NULL_VALUE);
		update.put(GROUP_KEY_PINNED_LOCAL, NULL_VALUE);
		clientHelper.mergeGroupMetadata(txn, g, update);
		return true;
	}

	@Nullable
	private BdfDictionary pinnableTarget(Transaction txn, GroupId g,
			MessageId m) throws DbException, FormatException {
		return pinnableTarget(txn, g, m, null);
	}

	@Nullable
	private BdfDictionary pinnableTarget(Transaction txn, GroupId g,
			MessageId m, @Nullable BdfDictionary targetMeta)
			throws DbException, FormatException {
		BdfDictionary t = targetMeta;
		try {
			if (!db.getGroupId(txn, m).equals(g)) return null;
			if (t == null) t = clientHelper.getMessageMetadataAsDictionary(txn, m);
		} catch (NoSuchMessageException e) {
			return null;
		}
		if (!isRetractable(t)) return null;
		if (t.getBoolean(MSG_KEY_VIEW_ONCE, false)) return null;
		if (t.getOptionalLong(MSG_KEY_TIMESTAMP) == null) return null;
		String text = t.getOptionalString(MSG_KEY_EDITED_TEXT);
		if (text == null) text = originalText(txn, m);
		if (text != null && text.startsWith(SECRET_NOTE_PREFIX)) return null;
		return t;
	}

	private void removeLocalPinRecords(Transaction txn, GroupId g)
			throws DbException, FormatException {
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_PIN),
				new BdfEntry(MSG_KEY_LOCAL, true));
		for (MessageId id : clientHelper.getMessageIds(txn, g, query)) {
			db.removeMessage(txn, id);
		}
	}

	private void incomingMessagePin(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		GroupId g = m.getGroupId();
		ContactId c = getContactId(txn, g);
		byte[] targetBytes = meta.getOptionalRaw(MSG_KEY_TARGET_MESSAGE_ID);
		long pinnedAt = meta.getLong(MSG_KEY_TIMESTAMP);
		if (!isNewerPinRecord(txn, g, pinnedAt, m.getId())) {
			db.setCleanupDeadline(txn, m.getId(), 0L);
			return;
		}
		purgeRemotePins(txn, g, m.getId(), pinnedAt);
		if (targetBytes == null) {
			if (markUnpinned(txn, g, pinnedAt, m.getId())) {
				txn.attach(new PinnedMessageChangedEvent(c, null, false));
			}
		} else {
			MessageId target = resolveMeshParent(txn, g, targetBytes);
			if (target == null) {
				if (!isDeletedForEveryone(txn, g, targetBytes)) {
					keepPending(txn, g, m.getId(), MessageTypes.MESSAGE_PIN,
							editRetention(txn, g));
					return;
				}
			} else if (pinnableTarget(txn, g, target) != null) {
				storePinnedMessage(txn, g, target, false, pinnedAt, m.getId());
				txn.attach(new PinnedMessageChangedEvent(c, target, false));
			}
		}
		db.setCleanupDeadline(txn, m.getId(), 0L);
	}

	private void purgeRemotePins(Transaction txn, GroupId g,
			@Nullable MessageId except, long upTo)
			throws DbException, FormatException {
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, MessageTypes.MESSAGE_PIN),
				new BdfEntry(MSG_KEY_LOCAL, false));
		for (Entry<MessageId, BdfDictionary> e : clientHelper
				.getMessageMetadataAsDictionary(txn, g, query).entrySet()) {
			if (e.getKey().equals(except)) continue;
			if (e.getValue().getLong(MSG_KEY_TIMESTAMP, 0L) <= upTo) {
				db.removeMessage(txn, e.getKey());
			}
		}
	}

	private void applyPendingPin(Transaction txn, GroupId g, MessageId target,
			BdfDictionary targetMeta, Map<MessageId, BdfDictionary> controls)
			throws DbException, FormatException {
		MessageId newest = null;
		long newestAt = Long.MIN_VALUE;
		List<MessageId> pins = new ArrayList<>();
		for (Entry<MessageId, BdfDictionary> e : controls.entrySet()) {
			if (!isRemoteRecord(e.getValue(), MessageTypes.MESSAGE_PIN)) {
				continue;
			}
			pins.add(e.getKey());
			long at = e.getValue().getLong(MSG_KEY_TIMESTAMP, 0L);
			if (at > newestAt) {
				newestAt = at;
				newest = e.getKey();
			}
		}
		if (newest == null) return;
		for (MessageId id : pins) db.removeMessage(txn, id);
		if (!isNewerPinRecord(txn, g, newestAt, newest)) return;
		if (pinnableTarget(txn, g, target, targetMeta) == null) return;
		storePinnedMessage(txn, g, target, false, newestAt, newest);
		txn.attach(new PinnedMessageChangedEvent(getContactId(txn, g),
				target, false));
	}

	private void incomingGroupPin(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		byte[] groupId = meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID);
		byte[] targetPostId = meta.getOptionalRaw(
				MessagingConstants.MSG_KEY_GROUP_TARGET_POST_ID);
		long timestamp = meta.getLong(
				MessagingConstants.MSG_KEY_GROUP_RECORD_TIMESTAMP);
		byte[] recordSig = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_RECORD_SIG);
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupPinReceivedEvent(contactId, groupId, targetPostId,
				timestamp, recordSig));
		startGroupRecordCleanupTimer(txn, m.getId());
	}

	@Override
	public boolean supportsViewOnce(ContactId c) throws DbException {
		return db.transactionWithResult(true, txn ->
				getContactClientMinorVersion(txn, c) >= VIEW_ONCE_MIN_VERSION);
	}

	@Override
	@Nullable
	public ViewOnceMedia openViewOnce(ContactId c, MessageId m)
			throws DbException {
		return db.transactionWithNullableResult(false, txn -> {
			try {
				GroupId g = getContactGroup(db.getContact(txn, c)).getId();
				BdfDictionary meta;
				try {
					if (!db.getGroupId(txn, m).equals(g)) return null;
					meta = clientHelper.getMessageMetadataAsDictionary(txn, m);
				} catch (NoSuchMessageException e) {
					return null;
				}
				if (!isViewOnce(meta) || meta.getBoolean(MSG_KEY_LOCAL, true)
						|| meta.getBoolean(MSG_KEY_VIEW_ONCE_OPENED, false)) {
					return null;
				}
				List<AttachmentHeader> headers = getHeaderAttachments(g, meta);
				if (headers.size() != 1) return null;
				if (mediaParts(txn, g, meta, false) == null) return null;
				AttachmentHeader h = headers.get(0);
				byte[] data;
				try {
					Attachment a = new AttachmentReaderImpl(db, clientHelper)
							.getAttachment(txn, h);
					data = readMedia(a.getStream());
				} catch (NoSuchMessageException | MessageDeletedException
						| AttachmentNotYetAvailableException e) {
					return null;
				}
				markViewOnceOpened(txn, g, m, meta);
				addLocalControlMessage(txn, g, System.currentTimeMillis(),
						BdfList.of(MessageTypes.VIEW_ONCE_OPENED, m.getBytes()),
						MessageTypes.VIEW_ONCE_OPENED, m, false);
				txn.attach(new ViewOnceOpenedEvent(c, m, false));
				return new ViewOnceMedia(h.getContentType(), data);
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	static final String SECRET_NOTES_NAMESPACE = "messaging.secretNotesOpened";

	private final String secretNoteRun = UUID.randomUUID().toString();

	@Override
	public boolean startSecretNoteCountdown(ContactId c, MessageId m,
			long countdownMillis) throws DbException {
		return db.transactionWithResult(false, txn -> {
			try {
				GroupId g = getContactGroup(db.getContact(txn, c)).getId();
				BdfDictionary meta;
				try {
					if (!db.getGroupId(txn, m).equals(g)) return false;
					meta = clientHelper.getMessageMetadataAsDictionary(txn, m);
				} catch (NoSuchMessageException e) {
					return false;
				}
				if (meta.getBoolean(MSG_KEY_LOCAL, true)) return false;
				String text = originalText(txn, m);
				if (text == null || !text.startsWith(SECRET_NOTE_PREFIX)) {
					return false;
				}
				long now = clock.currentTimeMillis();
				long length = Math.max(0L,
						Math.min(countdownMillis, SECRET_NOTE_MAX_COUNTDOWN_MS));
				db.setCleanupDeadline(txn, m, now + length);
				recordOpenedSecretNote(txn, c, m, now);
				return true;
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	@Override
	public Collection<MessageId> getSecretNotesOpenedEarlier(ContactId c)
			throws DbException {
		Settings opened = db.transactionWithResult(true, txn ->
				db.getSettings(txn, SECRET_NOTES_NAMESPACE));
		return new ArrayList<>(openedEarlier(opened, c).values());
	}

	@Override
	public Collection<MessageId> deleteSecretNotesOpenedEarlier(ContactId c)
			throws DbException {
		Settings peek = db.transactionWithResult(true, txn ->
				db.getSettings(txn, SECRET_NOTES_NAMESPACE));
		if (openedEarlier(peek, c).isEmpty()) return Collections.emptyList();
		return db.transactionWithResult(false, txn -> {
			Settings opened = db.getSettings(txn, SECRET_NOTES_NAMESPACE);
			Map<String, MessageId> earlier = openedEarlier(opened, c);
			if (earlier.isEmpty()) return Collections.<MessageId>emptyList();
			GroupId g = getContactGroup(db.getContact(txn, c)).getId();
			List<String> done = new ArrayList<>(earlier.keySet());
			for (String key : opened.keySet()) {
				if (opened.get(key).split(":").length != 3) done.add(key);
			}
			List<MessageId> due = new ArrayList<>();
			for (MessageId id : earlier.values()) {
				try {
					if (db.getGroupId(txn, id).equals(g)) due.add(id);
				} catch (NoSuchMessageException e) {
				}
			}
			if (!due.isEmpty()) deleteMessages(txn, g, due);
			db.deleteSettings(txn, SECRET_NOTES_NAMESPACE, done);
			return due;
		});
	}

	private Map<String, MessageId> openedEarlier(Settings opened,
			ContactId c) {
		Map<String, MessageId> earlier = new HashMap<>();
		String contact = String.valueOf(c.getInt());
		for (String key : opened.keySet()) {
			String[] record = opened.get(key).split(":");
			if (record.length != 3 || !record[0].equals(contact)
					|| record[2].equals(secretNoteRun)) {
				continue;
			}
			try {
				earlier.put(key, new MessageId(StringUtils.fromHexString(key)));
			} catch (FormatException | IllegalArgumentException e) {
			}
		}
		return earlier;
	}

	private void recordOpenedSecretNote(Transaction txn, ContactId c,
			MessageId m, long now) throws DbException {
		String key = StringUtils.toHexString(m.getBytes());
		Settings opened = db.getSettings(txn, SECRET_NOTES_NAMESPACE);
		opened.remove(key);
		List<String> oldest = new ArrayList<>(opened.keySet());
		Collections.sort(oldest, (a, b) -> Long.compare(
				openedAt(opened.get(a)), openedAt(opened.get(b))));
		int extra = oldest.size() - (SECRET_NOTE_MAX_OPENED_RECORDS - 1);
		if (extra > 0) {
			db.deleteSettings(txn, SECRET_NOTES_NAMESPACE,
					new ArrayList<>(oldest.subList(0, extra)));
		}
		Settings s = new Settings();
		s.put(key, c.getInt() + ":" + now + ":" + secretNoteRun);
		db.mergeSettings(txn, s, SECRET_NOTES_NAMESPACE);
	}

	private static long openedAt(@Nullable String record) {
		if (record == null) return 0L;
		String[] parts = record.split(":");
		if (parts.length != 3) return 0L;
		try {
			return Long.parseLong(parts[1]);
		} catch (NumberFormatException e) {
			return 0L;
		}
	}

	private void forgetOpenedSecretNotes(Transaction txn,
			Collection<MessageId> ids) throws DbException {
		if (ids.isEmpty()) return;
		Settings opened = db.getSettings(txn, SECRET_NOTES_NAMESPACE);
		if (opened.isEmpty()) return;
		List<String> done = new ArrayList<>();
		for (MessageId id : ids) {
			String key = StringUtils.toHexString(id.getBytes());
			if (opened.containsKey(key)) done.add(key);
		}
		if (!done.isEmpty()) {
			db.deleteSettings(txn, SECRET_NOTES_NAMESPACE, done);
		}
	}

	private void forgetOpenedSecretNotes(Transaction txn, ContactId c)
			throws DbException {
		Settings opened = db.getSettings(txn, SECRET_NOTES_NAMESPACE);
		if (opened.isEmpty()) return;
		String prefix = c.getInt() + ":";
		List<String> done = new ArrayList<>();
		for (String key : opened.keySet()) {
			if (opened.get(key).startsWith(prefix)) done.add(key);
		}
		if (!done.isEmpty()) {
			db.deleteSettings(txn, SECRET_NOTES_NAMESPACE, done);
		}
	}

	private void incomingViewOnceOpened(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		GroupId g = m.getGroupId();
		MessageId target =
				new MessageId(meta.getRaw(MSG_KEY_TARGET_MESSAGE_ID));
		try {
			if (db.getGroupId(txn, target).equals(g)) {
				BdfDictionary t =
						clientHelper.getMessageMetadataAsDictionary(txn, target);
				if (isViewOnce(t) && t.getBoolean(MSG_KEY_LOCAL, false)
						&& !t.getBoolean(MSG_KEY_VIEW_ONCE_OPENED, false)) {
					markViewOnceOpened(txn, g, target, t);
					txn.attach(new ViewOnceOpenedEvent(getContactId(txn, g),
							target, true));
				}
			}
		} catch (NoSuchMessageException e) {
		}
		db.setCleanupDeadline(txn, m.getId(), 0L);
	}

	private static boolean isViewOnce(BdfDictionary meta)
			throws FormatException {
		Integer type = meta.getOptionalInt(MSG_KEY_MSG_TYPE);
		return type != null && type == PRIVATE_MESSAGE
				&& meta.getBoolean(MSG_KEY_VIEW_ONCE, false);
	}

	private void markViewOnceOpened(Transaction txn, GroupId g, MessageId m,
			BdfDictionary meta) throws DbException, FormatException {
		eraseViewOnceMedia(txn, g, meta);
		BdfDictionary update = new BdfDictionary();
		update.put(MSG_KEY_VIEW_ONCE_OPENED, true);
		update.put(MSG_KEY_VIEW_ONCE_CLEARED, true);
		update.put(MSG_KEY_VIEW_ONCE_PENDING, NULL_VALUE);
		clientHelper.mergeMessageMetadata(txn, m, update);
	}

	private void eraseViewOnceMedia(Transaction txn, GroupId g,
			BdfDictionary meta) throws DbException, FormatException {
		boolean local = meta.getBoolean(MSG_KEY_LOCAL, false);
		for (AttachmentHeader h : getHeaderAttachments(g, meta)) {
			MessageId id = h.getMessageId();
			try {
				if (!db.getGroupId(txn, id).equals(g)) continue;
				BdfDictionary part =
						clientHelper.getMessageMetadataAsDictionary(txn, id);
				if (part.getBoolean(MSG_KEY_LOCAL, !local) != local) continue;
				Integer type = part.getOptionalInt(MSG_KEY_MSG_TYPE);
				if (type == null) continue;
				if (type == ATTACHMENT_MANIFEST) {
					for (MessageId chunk : getManifestChunkIds(txn, id)) {
						if (sameSide(txn, g, chunk, local)) {
							eraseBody(txn, chunk);
						}
					}
				} else if (type == ATTACHMENT) {
					eraseBody(txn, id);
				}
			} catch (NoSuchMessageException | MessageDeletedException e) {
			}
		}
		txn.requestPurge();
	}

	private boolean sameSide(Transaction txn, GroupId g, MessageId id,
			boolean local) throws DbException, FormatException {
		try {
			if (!db.getGroupId(txn, id).equals(g)) return false;
			return clientHelper.getMessageMetadataAsDictionary(txn, id)
					.getBoolean(MSG_KEY_LOCAL, !local) == local;
		} catch (NoSuchMessageException e) {
			return false;
		}
	}

	@Nullable
	private List<MessageId> mediaParts(Transaction txn, GroupId g,
			BdfDictionary meta, boolean local)
			throws DbException, FormatException {
		List<MessageId> parts = new ArrayList<>();
		for (AttachmentHeader h : getHeaderAttachments(g, meta)) {
			MessageId id = h.getMessageId();
			if (!sameSide(txn, g, id, local)) return null;
			Integer type = clientHelper.getMessageMetadataAsDictionary(txn, id)
					.getOptionalInt(MSG_KEY_MSG_TYPE);
			if (type == null) return null;
			if (type == ATTACHMENT) {
				parts.add(id);
			} else if (type == ATTACHMENT_MANIFEST) {
				for (MessageId chunk : chunksOfManifest(txn, id)) {
					if (!sameSide(txn, g, chunk, local)) return null;
					parts.add(chunk);
				}
			} else {
				return null;
			}
		}
		return parts;
	}

	@Override
	public Collection<MessageId> getUnclearedViewOnceMedia(Transaction txn)
			throws DbException {
		List<MessageId> media = new ArrayList<>();
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_MSG_TYPE, PRIVATE_MESSAGE),
				new BdfEntry(MSG_KEY_VIEW_ONCE, true));
		for (Contact c : db.getContacts(txn)) {
			GroupId g = getContactGroup(c).getId();
			for (BdfDictionary meta : readableMetadata(txn, g, query)
					.values()) {
				try {
					if (meta.getBoolean(MSG_KEY_VIEW_ONCE_CLEARED, false)) {
						continue;
					}
					List<MessageId> parts = mediaParts(txn, g, meta,
							meta.getBoolean(MSG_KEY_LOCAL, false));
					if (parts != null) media.addAll(parts);
				} catch (FormatException | MessageDeletedException e) {
				}
			}
		}
		return media;
	}

	private void eraseBody(Transaction txn, MessageId id) throws DbException {
		try {
			db.eraseMessageBody(txn, id);
		} catch (NoSuchMessageException e) {
		}
	}

	static byte[] readMedia(InputStream in) throws DbException {
		byte[] out = new byte[0];
		try {
			out = new byte[Math.max(in.available(), 0)];
			int filled = 0;
			while (true) {
				if (filled == out.length) {
					int next = in.read();
					if (next == -1) break;
					byte[] grown =
							new byte[Math.max(out.length * 2, 64 * 1024)];
					System.arraycopy(out, 0, grown, 0, filled);
					Arrays.fill(out, (byte) 0);
					out = grown;
					out[filled++] = (byte) next;
				}
				int n = in.read(out, filled, out.length - filled);
				if (n == -1) break;
				filled += n;
			}
			in.close();
			if (filled == out.length) return out;
			byte[] exact = Arrays.copyOf(out, filled);
			Arrays.fill(out, (byte) 0);
			return exact;
		} catch (IOException e) {
			Arrays.fill(out, (byte) 0);
			throw new DbException(e);
		}
	}

	private void clearDeliveredViewOnce(Transaction txn) throws DbException {
		for (Contact c : db.getContacts(txn)) {
			clearDeliveredViewOnce(txn, c.getId());
		}
	}

	private void clearDeliveredViewOnce(Transaction txn, ContactId c)
			throws DbException {
		clearViewOnceMedia(txn, c, findDeliveredViewOnce(txn, c, null));
	}

	Collection<MessageId> findDeliveredViewOnce(Transaction txn, ContactId c,
			@Nullable Collection<MessageId> acked) throws DbException {
		GroupId g = getContactGroup(db.getContact(txn, c)).getId();
		BdfDictionary query = BdfDictionary.of(
				new BdfEntry(MSG_KEY_VIEW_ONCE_PENDING, true));
		List<MessageId> found = new ArrayList<>();
		for (Entry<MessageId, BdfDictionary> e :
				readableMetadata(txn, g, query).entrySet()) {
			try {
				BdfDictionary meta = e.getValue();
				if (!isViewOnce(meta) || !meta.getBoolean(MSG_KEY_LOCAL, false)
						|| meta.getBoolean(MSG_KEY_VIEW_ONCE_CLEARED, false)) {
					continue;
				}
				if (acked != null
						&& !concerns(txn, g, e.getKey(), meta, acked)) {
					continue;
				}
				if (deliveredWithMedia(txn, c, g, e.getKey(), meta)) {
					found.add(e.getKey());
				}
			} catch (FormatException | MessageDeletedException ex) {
			}
		}
		return found;
	}

	private Map<MessageId, BdfDictionary> readableMetadata(Transaction txn,
			GroupId g, BdfDictionary query) throws DbException {
		Map<MessageId, BdfDictionary> found = new HashMap<>();
		try {
			for (MessageId id : clientHelper.getMessageIds(txn, g, query)) {
				try {
					found.put(id,
							clientHelper.getMessageMetadataAsDictionary(txn, id));
				} catch (NoSuchMessageException | FormatException e) {
				}
			}
		} catch (FormatException e) {
		}
		return found;
	}

	private boolean concerns(Transaction txn, GroupId g, MessageId m,
			BdfDictionary meta, Collection<MessageId> acked)
			throws DbException, FormatException {
		if (acked.contains(m)) return true;
		for (AttachmentHeader h : getHeaderAttachments(g, meta)) {
			if (acked.contains(h.getMessageId())) return true;
			for (MessageId chunk : chunksOfManifest(txn, h.getMessageId())) {
				if (acked.contains(chunk)) return true;
			}
		}
		return false;
	}

	void clearViewOnceMedia(Transaction txn, ContactId c,
			Collection<MessageId> delivered) throws DbException {
		if (delivered.isEmpty()) return;
		try {
			GroupId g = getContactGroup(db.getContact(txn, c)).getId();
			for (MessageId m : delivered) {
				BdfDictionary meta;
				try {
					if (!db.getGroupId(txn, m).equals(g)) continue;
					meta = clientHelper.getMessageMetadataAsDictionary(txn, m);
				} catch (NoSuchMessageException e) {
					continue;
				}
				if (!isViewOnce(meta) || !meta.getBoolean(MSG_KEY_LOCAL, false)
						|| meta.getBoolean(MSG_KEY_VIEW_ONCE_CLEARED, false)) {
					continue;
				}
				eraseViewOnceMedia(txn, g, meta);
				BdfDictionary update = new BdfDictionary();
				update.put(MSG_KEY_VIEW_ONCE_CLEARED, true);
				update.put(MSG_KEY_VIEW_ONCE_PENDING, NULL_VALUE);
				clientHelper.mergeMessageMetadata(txn, m, update);
			}
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private boolean deliveredWithMedia(Transaction txn, ContactId c,
			GroupId g, MessageId m, BdfDictionary meta)
			throws DbException, FormatException {
		if (!ackedByContact(txn, c, m)) return false;
		for (AttachmentHeader h : getHeaderAttachments(g, meta)) {
			MessageId id = h.getMessageId();
			if (!ackedByContact(txn, c, id)) return false;
			for (MessageId chunk : chunksOfManifest(txn, id)) {
				if (!ackedByContact(txn, c, chunk)) return false;
			}
		}
		return true;
	}

	private List<MessageId> chunksOfManifest(Transaction txn, MessageId id)
			throws DbException, FormatException {
		try {
			Integer type = clientHelper.getMessageMetadataAsDictionary(txn, id)
					.getOptionalInt(MSG_KEY_MSG_TYPE);
			if (type == null || type != ATTACHMENT_MANIFEST) return emptyList();
			return getManifestChunkIds(txn, id);
		} catch (NoSuchMessageException | MessageDeletedException e) {
			return emptyList();
		}
	}

	@Override
	public Map<MessageId, Map<String, Integer>> getReactions(ContactId c)
			throws DbException {
		return db.transactionWithResult(true, txn -> {
			try {
				Contact contact = db.getContact(txn, c);
				GroupId g = getContactGroup(contact).getId();
				BdfDictionary query = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MSG_TYPE,
								MessageTypes.MESSAGE_REACTION));
				Map<MessageId, BdfDictionary> results =
						clientHelper.getMessageMetadataAsDictionary(
								txn, g, query);
				Map<String, Long> removed = new java.util.HashMap<>();
				BdfDictionary removalQuery = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MSG_TYPE,
								MessageTypes.MESSAGE_REACTION_REMOVED),
						new BdfEntry(MSG_KEY_LOCAL, false));
				for (BdfDictionary r : clientHelper
						.getMessageMetadataAsDictionary(txn, g, removalQuery)
						.values()) {
					removed.merge(reactionKey(r),
							r.getLong(MSG_KEY_TIMESTAMP, 0L), Math::max);
				}
				Map<MessageId, Map<String, Integer>> reactions =
						new java.util.HashMap<>();
				for (BdfDictionary meta : results.values()) {
					if (!meta.getBoolean(MSG_KEY_LOCAL, false)) {
						Long gone = removed.get(reactionKey(meta));
						if (gone != null && gone
								>= meta.getLong(MSG_KEY_TIMESTAMP, 0L)) {
							continue;
						}
					}
					byte[] targetIdBytes =
							meta.getRaw(MSG_KEY_TARGET_MESSAGE_ID);
					MessageId targetId = new MessageId(targetIdBytes);
					String emoji = meta.getString(MSG_KEY_REACTION_EMOJI);
					Map<String, Integer> msgReactions = reactions.get(targetId);
					if (msgReactions == null) {
						msgReactions = new java.util.HashMap<>();
						reactions.put(targetId, msgReactions);
					}
					msgReactions.merge(emoji, 1, Integer::sum);
				}
				return reactions;
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	private static String reactionKey(BdfDictionary meta)
			throws FormatException {
		return org.zerionproject.core.util.StringUtils.toHexString(
				meta.getRaw(MSG_KEY_TARGET_MESSAGE_ID)) + ":"
				+ meta.getString(MSG_KEY_REACTION_EMOJI);
	}

	@Override
	public void sendTypingIndicator(ContactId contactId, boolean isTyping)
			throws DbException {
		db.transaction(false, txn -> {
			if (!peerSupportsExtendedMessages(txn, contactId)) return;
			try {
				Contact contact = db.getContact(txn, contactId);
				GroupId groupId = getContactGroup(contact).getId();
				long timestamp = System.currentTimeMillis();
				BdfList body = BdfList.of(
						MessageTypes.TYPING_INDICATOR, isTyping);
				Message m = clientHelper.createMessage(
						groupId, timestamp, body);
				BdfDictionary meta = new BdfDictionary();
				meta.put(MSG_KEY_TIMESTAMP, timestamp);
				meta.put(MSG_KEY_LOCAL, true);
				meta.put(MSG_KEY_READ, true);
				meta.put(MSG_KEY_MSG_TYPE, MessageTypes.TYPING_INDICATOR);
				meta.put(MSG_KEY_IS_TYPING, isTyping);
				clientHelper.addLocalMessage(txn, m, meta, true, false);
				db.setCleanupTimerDuration(txn, m.getId(), 30000);
				db.startCleanupTimer(txn, m.getId());
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	@Override
	public java.util.Map<MessageId, LinkPreview> getLinkPreviews(
			ContactId c) throws DbException {
		return db.transactionWithResult(true, txn -> {
			try {
				Contact contact = db.getContact(txn, c);
				GroupId g = getContactGroup(contact).getId();
				BdfDictionary query = BdfDictionary.of(
						new BdfEntry(MSG_KEY_MSG_TYPE,
								MessageTypes.LINK_PREVIEW_MESSAGE));
				Map<MessageId, BdfDictionary> results =
						clientHelper.getMessageMetadataAsDictionary(
								txn, g, query);
				java.util.Map<MessageId, LinkPreview> previews =
						new java.util.HashMap<>();
				for (Entry<MessageId, BdfDictionary> entry :
						results.entrySet()) {
					BdfDictionary meta = entry.getValue();
					String url = meta.getOptionalString(MSG_KEY_PREVIEW_URL);
					String title = meta.getOptionalString(
							MSG_KEY_PREVIEW_TITLE);
					if (url == null || title == null) continue;
					String description = meta.getOptionalString(
							MSG_KEY_PREVIEW_DESCRIPTION);
					byte[] imageData = null;
					boolean hasImage = meta.getBoolean(
							MSG_KEY_HAS_PREVIEW_IMAGE, false);
					if (hasImage) {
						try {
							BdfList body = clientHelper
									.getMessageAsList(txn,
											entry.getKey());
							if (body.size() >= 6) {
								imageData = body.getOptionalRaw(5);
							}
						} catch (FormatException ignored) {
						} catch (
								org.zerionproject.core.api.db.NoSuchMessageException ignored) {
						}
					}
					previews.put(entry.getKey(),
							shownPreview(url, title, description, imageData));
				}
				return previews;
			} catch (FormatException e) {
				throw new DbException(e);
			}
		});
	}

	static LinkPreview shownPreview(String url, String title,
			@javax.annotation.Nullable String description,
			@javax.annotation.Nullable byte[] imageData) {
		String shownDescription = description == null ? null
				: PrivateMessageValidator.displayText(description, true);
		if (shownDescription != null && shownDescription.isEmpty()) {
			shownDescription = null;
		}
		return new LinkPreview(url,
				PrivateMessageValidator.displayText(title, false),
				shownDescription, imageData);
	}

	@Override
	public void addLocalLinkPreviewMessage(Transaction txn,
			ContactId contactId, @javax.annotation.Nullable String text,
			LinkPreview preview) throws DbException {
		try {
			Contact contact = db.getContact(txn, contactId);
			GroupId groupId = getContactGroup(contact).getId();
			long timestamp = System.currentTimeMillis();
			BdfList body;
			if (preview.hasImage()) {
				body = BdfList.of(
						MessageTypes.LINK_PREVIEW_MESSAGE,
						text, preview.getUrl(), preview.getTitle(),
						preview.getDescription(), preview.getImageData());
			} else {
				body = BdfList.of(
						MessageTypes.LINK_PREVIEW_MESSAGE,
						text, preview.getUrl(), preview.getTitle(),
						preview.getDescription());
			}
			Message m = clientHelper.createMessage(groupId, timestamp, body);
			BdfDictionary meta = new BdfDictionary();
			meta.put(MSG_KEY_TIMESTAMP, timestamp);
			meta.put(MSG_KEY_LOCAL, true);
			meta.put(MSG_KEY_READ, true);
			meta.put(MSG_KEY_MSG_TYPE, MessageTypes.LINK_PREVIEW_MESSAGE);
			meta.put(MSG_KEY_HAS_TEXT, text != null);
			meta.put(MSG_KEY_PREVIEW_URL, preview.getUrl());
			meta.put(MSG_KEY_PREVIEW_TITLE, PrivateMessageValidator
					.displayText(preview.getTitle(), false));
			if (preview.getDescription() != null) {
				String description = PrivateMessageValidator.displayText(
						preview.getDescription(), true);
				if (!description.isEmpty()) {
					meta.put(MSG_KEY_PREVIEW_DESCRIPTION, description);
				}
			}
			meta.put(MSG_KEY_HAS_PREVIEW_IMAGE, preview.hasImage());
			clientHelper.addLocalMessage(txn, m, meta, true, false);
			userMessages.noteUserMessage(m.getId());
			PrivateMessageHeader header = new PrivateMessageHeader(
					m.getId(), groupId, timestamp, true, true,
					false, false, text != null,
					java.util.Collections.emptyList(),
					NO_AUTO_DELETE_TIMER);
			PrivateMessageReceivedEvent event =
					new PrivateMessageReceivedEvent(header, contactId);
			txn.attach(event);
			conversationManager.trackOutgoingMessage(txn, m);
		} catch (FormatException e) {
			throw new DbException(e);
		}
	}

	private void incomingGroupPost(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		long receivedAt = System.currentTimeMillis();
		byte[] groupId = meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID);
		long epoch = meta.getLong(MessagingConstants.MSG_KEY_GROUP_EPOCH);
		byte[] senderPubKey = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_SENDER_PUBKEY);
		byte[] ciphertext = meta.getOptionalRaw(
				MessagingConstants.MSG_KEY_GROUP_CIPHERTEXT);
		if (ciphertext == null) {
			ciphertext = clientHelper.toList(m).getRaw(5);
		}
		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		long ttl = meta.getLong(MSG_KEY_AUTO_DELETE_TIMER,
				NO_AUTO_DELETE_TIMER);
		BdfDictionary arrival = new BdfDictionary();
		arrival.put(MSG_KEY_GROUP_RECEIVED_AT, receivedAt);
		clientHelper.mergeMessageMetadata(txn, m.getId(), arrival);
		if (ttl != NO_AUTO_DELETE_TIMER) {
			db.setCleanupDeadline(txn, m.getId(),
					org.zerionproject.app.api.grouptr.GroupTrPost
							.expiryTime(receivedAt, ttl));
		}
		String senderName = meta.getOptionalString("groupSenderName");
		if (senderName == null) senderName = "";
		byte[] recordSig = meta.getOptionalRaw(
				MessagingConstants.MSG_KEY_GROUP_RECORD_SIG);
		if (recordSig == null) recordSig = new byte[0];
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupPostReceivedEvent(contactId, m.getId(), groupId,
				epoch, senderPubKey, senderName, ciphertext, timestamp,
				ttl == NO_AUTO_DELETE_TIMER ? 0L : ttl, recordSig,
				receivedAt));
	}

	private void incomingGroupMembership(Transaction txn, Message m,
			BdfDictionary meta, int messageType)
			throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		byte[] groupId = meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID);
		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		byte[] recordSig = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_RECORD_SIG);
		byte[] signedInput = meta.getOptionalRaw(
				"groupMembershipSignedInput");
		if (signedInput == null) signedInput = new byte[0];
		org.zerionproject.app.api.messaging.event
				.GroupMembershipChangedEvent.ChangeKind kind;
		long epoch = 0L;
		long fromEpoch = 0L;
		long toEpoch = 0L;
		byte[] targetPubKey = null;
		String targetName = null;
		if (messageType == MessageTypes.GROUP_MEMBER_ADDED) {
			kind = org.zerionproject.app.api.messaging.event
					.GroupMembershipChangedEvent.ChangeKind.MEMBER_ADDED;
			epoch = meta.getLong(MessagingConstants.MSG_KEY_GROUP_EPOCH);
			targetPubKey = meta.getRaw(
					MessagingConstants.MSG_KEY_GROUP_ADDED_PUBKEY);
			targetName = meta.getString(
					MessagingConstants.MSG_KEY_GROUP_ADDED_NAME);
		} else if (messageType == MessageTypes.GROUP_MEMBER_REMOVED) {
			kind = org.zerionproject.app.api.messaging.event
					.GroupMembershipChangedEvent.ChangeKind.MEMBER_REMOVED;
			fromEpoch = meta.getLong(
					MessagingConstants.MSG_KEY_GROUP_FROM_EPOCH);
			toEpoch = meta.getLong(
					MessagingConstants.MSG_KEY_GROUP_TO_EPOCH);
			epoch = toEpoch;
			targetPubKey = meta.getRaw(
					MessagingConstants.MSG_KEY_GROUP_REMOVED_PUBKEY);
		} else if (messageType == MessageTypes.GROUP_MEMBER_LEFT) {
			kind = org.zerionproject.app.api.messaging.event
					.GroupMembershipChangedEvent.ChangeKind.MEMBER_LEFT;
			epoch = meta.getLong(MessagingConstants.MSG_KEY_GROUP_EPOCH);
			targetPubKey = meta.getRaw(
					MessagingConstants.MSG_KEY_GROUP_LEAVING_PUBKEY);
		} else if (messageType == MessageTypes.GROUP_DISSOLVED) {
			kind = org.zerionproject.app.api.messaging.event
					.GroupMembershipChangedEvent.ChangeKind.GROUP_DISSOLVED;
			epoch = meta.getLong(MessagingConstants.MSG_KEY_GROUP_EPOCH);
		} else {
			kind = org.zerionproject.app.api.messaging.event
					.GroupMembershipChangedEvent.ChangeKind.ROLE_CHANGED;
			epoch = meta.getLong(MessagingConstants.MSG_KEY_GROUP_EPOCH);
			targetPubKey = meta.getRaw(
					MessagingConstants.MSG_KEY_GROUP_TARGET_PUBKEY);
			int newRoleInt = meta.getLong(
					MessagingConstants.MSG_KEY_GROUP_NEW_ROLE).intValue();
			txn.attach(new org.zerionproject.app.api.messaging.event
					.GroupMembershipChangedEvent(contactId, kind, groupId,
					epoch, timestamp, targetPubKey, targetName,
					fromEpoch, toEpoch, recordSig, signedInput,
					newRoleInt));
			startGroupRecordCleanupTimer(txn, m.getId());
			return;
		}
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupMembershipChangedEvent(contactId, kind, groupId,
				epoch, timestamp, targetPubKey, targetName,
				fromEpoch, toEpoch, recordSig, signedInput));
		startGroupRecordCleanupTimer(txn, m.getId());
	}

	private void startGroupRecordCleanupTimer(Transaction txn, MessageId id)
			throws DbException {
		startEphemeralCleanupTimer(txn, id);
	}

	private void incomingGroupEpochCommit(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		byte[] groupId = meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID);
		long fromEpoch = meta.getLong(
				MessagingConstants.MSG_KEY_GROUP_FROM_EPOCH);
		long toEpoch = meta.getLong(
				MessagingConstants.MSG_KEY_GROUP_TO_EPOCH);
		byte[] pqSeed = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_PQ_SEED);
		byte[] recordSig = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_RECORD_SIG);
		byte[] signedInput = meta.getOptionalRaw(
				"groupEpochCommitSignedInput");
		if (signedInput == null) signedInput = new byte[0];
		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupEpochCommitEvent(contactId, groupId, fromEpoch,
				toEpoch, pqSeed, recordSig, signedInput, timestamp));
		startGroupRecordCleanupTimer(txn, m.getId());
	}

	private void incomingGroupMemberListSnapshot(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		byte[] groupId = meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID);
		long epoch = meta.getLong(MessagingConstants.MSG_KEY_GROUP_EPOCH);
		byte[] memberCanonical = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_MEMBER_LIST);
		byte[] recordSig = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_RECORD_SIG);
		byte[] signedInput = meta.getOptionalRaw(
				"groupMembershipSignedInput");
		if (signedInput == null) signedInput = new byte[0];
		long timestamp = meta.getLong(MSG_KEY_TIMESTAMP);
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupMemberListSnapshotEvent(contactId, groupId, epoch,
				timestamp, memberCanonical, recordSig, signedInput,
				m.getBody()));
		startGroupRecordCleanupTimer(txn, m.getId());
	}

	private void incomingMemberInviteRecord(Transaction txn, Message m,
			int messageType) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		BdfList record = clientHelper.toList(m);
		if (isMemberInviteOfferType(messageType)) {
			conversationManager.trackIncomingMessage(txn, m);
		} else {
			startGroupRecordCleanupTimer(txn, m.getId());
		}
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupTrMemberInviteRecordEvent(contactId, m.getId(),
				messageType, record));
	}

	private void incomingGroupRelayRecord(Transaction txn, Message m,
			int messageType) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		BdfList record = clientHelper.toList(m);
		startGroupRecordCleanupTimer(txn, m.getId());
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupTrRelayRecordEvent(contactId, m.getId(), messageType,
				record, m.getTimestamp()));
	}

	private void incomingGroupSettings(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		byte[] groupId = meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID);
		long timer = meta.getLong(MessagingConstants.MSG_KEY_GROUP_TIMER);
		long settingsTimestamp = meta.getLong(
				MessagingConstants.MSG_KEY_GROUP_SETTINGS_TIMESTAMP);
		byte[] recordSig = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_RECORD_SIG);
		byte[] signedInput = meta.getOptionalRaw(
				"groupMembershipSignedInput");
		if (signedInput == null) signedInput = new byte[0];
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupSettingsChangedEvent(contactId, groupId, timer,
				settingsTimestamp, recordSig, signedInput));
		startGroupRecordCleanupTimer(txn, m.getId());
	}

	private void incomingGroupPostDelete(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupPostDeleteReceivedEvent(contactId, m.getId(),
				meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID),
				meta.getLong(MessagingConstants.MSG_KEY_GROUP_EPOCH),
				meta.getRaw(MessagingConstants.MSG_KEY_GROUP_SENDER_PUBKEY),
				meta.getRaw(MessagingConstants.MSG_KEY_GROUP_TARGET_POST_ID),
				meta.getLong(MessagingConstants.MSG_KEY_GROUP_RECORD_TIMESTAMP),
				meta.getRaw(MessagingConstants.MSG_KEY_GROUP_RECORD_SIG)));
		startGroupRecordCleanupTimer(txn, m.getId());
	}

	private void incomingGrouptrInviteOffer(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		byte[] grouptrGid = meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID);
		String groupName = meta.getString(
				MessagingConstants.MSG_KEY_GTR_INVITE_NAME);
		byte[] salt = meta.getRaw(
				MessagingConstants.MSG_KEY_GTR_INVITE_SALT);
		String creatorName = meta.getString(
				MessagingConstants.MSG_KEY_GTR_INVITE_CREATOR_NAME);
		byte[] creatorPub = meta.getRaw(
				MessagingConstants.MSG_KEY_GTR_INVITE_CREATOR_PUB);
		long inviteTs = meta.getLong("gtrInviteTimestamp");
		byte[] recordSig = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_RECORD_SIG);
		BdfList record = clientHelper.toList(m);
		BdfList binding = record.size() > 8 ? record.getList(8) : null;
		conversationManager.trackIncomingMessage(txn, m);
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupTrInviteOfferReceivedEvent(contactId, m.getId(),
				grouptrGid, groupName, salt, creatorName, creatorPub,
				inviteTs, recordSig, binding));
	}

	private void incomingGrouptrInviteResponse(Transaction txn, Message m,
			BdfDictionary meta, int messageType)
			throws DbException, FormatException {
		ContactId contactId = getContactId(txn, m.getGroupId());
		byte[] grouptrGid = meta.getRaw(MessagingConstants.MSG_KEY_GROUP_ID);
		long inviteTs = meta.getLong("gtrInviteTimestamp");
		byte[] recordSig = meta.getRaw(
				MessagingConstants.MSG_KEY_GROUP_RECORD_SIG);
		boolean incognito =
				messageType == MessageTypes.GROUPTR_INVITE_ACCEPT_INCOGNITO;
		String joinerName = incognito ? meta.getString(
				MessagingConstants.MSG_KEY_GTR_JOINER_NAME) : null;
		org.zerionproject.app.api.messaging.event
				.GroupTrInviteResponseReceivedEvent.Kind kind =
				messageType == MessageTypes.GROUPTR_INVITE_ACCEPT || incognito
						? org.zerionproject.app.api.messaging.event
								.GroupTrInviteResponseReceivedEvent.Kind
								.ACCEPT
						: org.zerionproject.app.api.messaging.event
								.GroupTrInviteResponseReceivedEvent.Kind
								.DECLINE;
		BdfList binding = null;
		if (messageType != MessageTypes.GROUPTR_INVITE_DECLINE) {
			BdfList record = clientHelper.toList(m);
			int at = incognito ? 5 : 4;
			if (record.size() > at) binding = record.getList(at);
		}
		txn.attach(new org.zerionproject.app.api.messaging.event
				.GroupTrInviteResponseReceivedEvent(contactId, grouptrGid,
				inviteTs, recordSig, kind, joinerName, binding));
		startGroupRecordCleanupTimer(txn, m.getId());
	}
}
