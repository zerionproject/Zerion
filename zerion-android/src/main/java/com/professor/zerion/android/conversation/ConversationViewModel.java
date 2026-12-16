package com.professor.zerion.android.conversation;

import android.app.Application;
import android.net.Uri;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.Pair;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.NoSuchContactException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.db.TransactionManager;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.sync.event.MessagesAckedEvent;
import org.zerionproject.core.api.sync.event.MessagesSentEvent;
import org.zerionproject.core.api.contact.KeyHealth;
import org.zerionproject.core.api.contact.event.ContactConnectionKeysEvent;
import org.zerionproject.core.api.contact.event.ContactKeyRenewalEvent;
import org.zerionproject.core.api.contact.event.ContactRemovedEvent;
import org.zerionproject.core.api.contact.event.ContactUpdateRequiredEvent;
import org.zerionproject.core.api.plugin.event.ContactConnectedEvent;
import org.zerionproject.core.api.plugin.event.ContactDisconnectedEvent;
import org.zerionproject.core.api.versioning.event.ClientVersionUpdatedEvent;
import org.zerionproject.core.api.sync.ClientId;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.system.AndroidExecutor;
import com.professor.zerion.android.attachment.AttachmentCreator;
import com.professor.zerion.android.attachment.AttachmentManager;
import com.professor.zerion.android.attachment.AttachmentResult;
import com.professor.zerion.android.attachment.AttachmentRetriever;
import com.professor.zerion.android.contact.ContactItem;
import com.professor.zerion.android.util.UiUtils;
import com.professor.zerion.android.view.TextSendController.SendState;
import com.professor.zerion.android.viewmodel.DbViewModel;
import com.professor.zerion.android.viewmodel.LiveEvent;
import com.professor.zerion.R;
import com.professor.zerion.android.viewmodel.MutableLiveEvent;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.app.api.autodelete.AutoDeleteManager;
import org.zerionproject.app.api.autodelete.UnexpectedTimerException;
import org.zerionproject.app.api.autodelete.event.AutoDeleteTimerMirroredEvent;
import org.zerionproject.app.api.autodelete.event.ConversationMessagesDeletedEvent;
import org.zerionproject.app.api.avatar.event.AvatarUpdatedEvent;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.conversation.ConversationMessageHeader;
import org.zerionproject.app.api.conversation.DeletionResult;
import org.zerionproject.app.api.identity.AuthorInfo;
import org.zerionproject.app.api.identity.AuthorManager;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.PinnedMessage;
import org.zerionproject.app.api.messaging.event.PinnedMessageChangedEvent;
import org.zerionproject.app.api.messaging.event.PrivateMessageEditedEvent;
import org.zerionproject.app.api.messaging.event.ViewOnceOpenedEvent;
import org.zerionproject.app.api.messaging.ViewOnceMedia;
import org.zerionproject.app.api.messaging.PrivateMessage;
import org.zerionproject.app.api.messaging.PrivateMessageFactory;
import org.zerionproject.app.api.messaging.PrivateMessageFormat;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.zerionproject.app.api.messaging.event.AttachmentReceivedEvent;
import org.zerionproject.app.api.messaging.LinkPreview;
import org.zerionproject.app.api.messaging.event.ReactionReceivedEvent;
import org.zerionproject.app.api.messaging.event.TypingIndicatorReceivedEvent;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import javax.inject.Inject;

import androidx.annotation.Nullable;
import androidx.annotation.UiThread;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import static androidx.lifecycle.Transformations.map;
import static java.util.Objects.requireNonNull;
import static org.zerionproject.core.util.AndroidUtils.isUiThread;
import static com.professor.zerion.android.settings.SettingsFragment.SETTINGS_NAMESPACE;
import static com.professor.zerion.android.util.UiUtils.observeForeverOnce;
import static com.professor.zerion.android.view.TextSendController.SendState.ERROR;
import static com.professor.zerion.android.view.TextSendController.SendState.SENT;
import static com.professor.zerion.android.view.TextSendController.SendState.UNEXPECTED_TIMER;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;
import static org.zerionproject.app.api.autodelete.AutoDeleteManager.DEFAULT_TIMER_DURATION;
import static org.zerionproject.app.api.messaging.PrivateMessageFormat.TEXT_IMAGES;
import static org.zerionproject.app.api.messaging.PrivateMessageFormat.TEXT_ONLY;

@NotNullByDefault
public class ConversationViewModel extends DbViewModel
		implements EventListener, AttachmentManager {

	private static final String SHOW_ONBOARDING_IMAGE =
			"showOnboardingImage";
	private static final String SHOW_ONBOARDING_INTRODUCTION =
			"showOnboardingIntroduction";
	static final String SHOW_VIEW_ONCE_NOTICE = "showViewOnceNotice";

	private final TransactionManager db;
	private final EventBus eventBus;
	private final MessagingManager messagingManager;
	private final ContactManager contactManager;
	private final AuthorManager authorManager;
	private final SettingsManager settingsManager;
	private final PrivateMessageFactory privateMessageFactory;
	private final AttachmentRetriever attachmentRetriever;
	private final AttachmentCreator attachmentCreator;
	private final AutoDeleteManager autoDeleteManager;
	private final ConversationManager conversationManager;
	private final com.professor.zerion.android.conversation.voice.VoiceMessageSendManager voiceSendManager;
	private final com.professor.zerion.android.conversation.voice.VoiceChunkAssembler voiceAssembler;
	private final org.zerionproject.core.api.versioning.ClientVersioningManager clientVersioningManager;

	@Nullable
	private ContactId contactId = null;
	private final com.professor.zerion.android.mesh.MeshTextSender
			meshTextSender;
	private final com.professor.zerion.android.mesh.MeshAttachmentSender
			meshAttachmentSender;
	private final com.professor.zerion.android.mesh.MeshPresenceTracker
			meshPresenceTracker;
	private final org.zerionproject.core.api.connection.ConnectionRegistry
			connectionRegistry;
	private final MutableLiveData<ContactItem> contactItem =
			new MutableLiveData<>();
	private final LiveData<String> contactName = map(contactItem, c ->
			UiUtils.getContactDisplayName(c.getContact()));
	private final LiveData<GroupId> messagingGroupId;
	private final MutableLiveData<PrivateMessageFormat> privateMessageFormat =
			new MutableLiveData<>();
	private final MutableLiveEvent<Boolean> showImageOnboarding =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<Boolean> showIntroductionOnboarding =
			new MutableLiveEvent<>();
	private final MutableLiveData<Boolean> showIntroductionAction =
			new MutableLiveData<>();
	private final MutableLiveData<Long> autoDeleteTimer =
			new MutableLiveData<>();
	private final MutableLiveData<Boolean> contactDeleted =
			new MutableLiveData<>(false);
	private final MutableLiveEvent<PrivateMessageHeader> addedHeader =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<Pair<PrivateMessageHeader, String>> secretNoteAdded =
			new MutableLiveEvent<>();
	private final java.util.concurrent.ConcurrentHashMap<MessageId, Pair<MessageId, String>> replyContextMap =
			new java.util.concurrent.ConcurrentHashMap<>();
	private final Object replyContextLock = new Object();
	private final MutableLiveData<ConversationItem> replyTarget =
			new MutableLiveData<>();
	private final MutableLiveData<Collection<ConversationMessageHeader>> messageHeaders =
			new MutableLiveData<>();
	private final MutableLiveData<Map<MessageId, String>> messageTexts =
			new MutableLiveData<>();
	private final MutableLiveData<Boolean> messagesLoading = new MutableLiveData<>(false);
	private final MutableLiveEvent<Pair<MessageId, String>> messageTextLoaded =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<Boolean> chatCleared = new MutableLiveEvent<>();
	private final MutableLiveEvent<String> voiceMemoRebuilt =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<Boolean> reactionRemovedLocallyOnly =
			new MutableLiveEvent<>();
	private final MutableLiveData<Boolean> editAndDeleteSupported =
			new MutableLiveData<>(false);
	private final MutableLiveData<Boolean> viewOnceSupported =
			new MutableLiveData<>(false);
	private final MutableLiveData<Boolean> pinSupported =
			new MutableLiveData<>(false);
	private final MutableLiveData<PinnedMessage> pinnedMessage =
			new MutableLiveData<>();
	private final MutableLiveEvent<Integer> pinNotice =
			new MutableLiveEvent<>();
	private volatile boolean viewOnceNoticeDue = true;
	private final java.util.Set<MessageId> viewOnceOpening =
			java.util.concurrent.ConcurrentHashMap.newKeySet();
	private final java.util.Queue<ViewOnceResult> viewOnceResults =
			new java.util.ArrayDeque<>();
	private final MutableLiveEvent<Boolean> viewOnceReady =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<MessageId> viewOnceViewed =
			new MutableLiveEvent<>();
	private final java.util.Set<MessageId> editedMessages =
			java.util.concurrent.ConcurrentHashMap.newKeySet();
	private final Map<MessageId, String> editedTexts =
			new java.util.concurrent.ConcurrentHashMap<>();
	private final java.util.Set<MessageId> deletedMessages =
			java.util.concurrent.ConcurrentHashMap.newKeySet();
	private final MutableLiveEvent<Pair<MessageId, String>> messageEdited =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<Integer> editRefused =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<Boolean> deletedHereOnly =
			new MutableLiveEvent<>();
	private final java.util.concurrent.ConcurrentHashMap<MessageId, Boolean>
			localById = new java.util.concurrent.ConcurrentHashMap<>();
	private final MutableLiveEvent<Collection<MessageId>> messagesDeleted =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<MarkMessagesEvent> messagesMarked =
			new MutableLiveEvent<>();
	private final MutableLiveData<Boolean> contactConnected =
			new MutableLiveData<>();
	private final MutableLiveData<Boolean> meshOnline =
			new MutableLiveData<>();
	private final MutableLiveData<KeyHealth> keyHealth =
			new MutableLiveData<>(KeyHealth.HEALTHY);
	private final MutableLiveData<Boolean> updateRequired =
			new MutableLiveData<>(false);

	private static final long OFFLINE_DEBOUNCE_MS = 10_000L;
	private final android.os.Handler offlineDebounceHandler =
			new android.os.Handler(android.os.Looper.getMainLooper());
	@Nullable
	private Runnable pendingOfflineCallback;
	private final MutableLiveEvent<ConversationMessageHeader> newMessageReceived =
			new MutableLiveEvent<>();
	private final MutableLiveEvent<ClientId> clientVersionUpdated =
			new MutableLiveEvent<>();
	private final MutableLiveData<Map<MessageId, Map<String, Integer>>> reactionsMap =
			new MutableLiveData<>();
	private final MutableLiveEvent<ReactionReceivedEvent> reactionReceived =
			new MutableLiveEvent<>();
	private final MutableLiveData<Boolean> contactTyping =
			new MutableLiveData<>(false);
	private final MutableLiveData<Map<MessageId, LinkPreview>> linkPreviewsMap =
			new MutableLiveData<>();
	static class ViewOnceResult {
		final MessageId messageId;
		@Nullable
		final ViewOnceMedia media;

		ViewOnceResult(MessageId messageId, @Nullable ViewOnceMedia media) {
			this.messageId = messageId;
			this.media = media;
		}
	}

	static class MarkMessagesEvent {
		final Collection<MessageId> messageIds;
		final boolean sent;
		final boolean seen;

		MarkMessagesEvent(Collection<MessageId> messageIds, boolean sent, boolean seen) {
			this.messageIds = messageIds;
			this.sent = sent;
			this.seen = seen;
		}
	}

	private final org.zerionproject.core.api.identity.IdentityManager identityManager;

	@Inject
	ConversationViewModel(Application application,
			@DatabaseExecutor Executor dbExecutor,
			LifecycleManager lifecycleManager,
			TransactionManager db,
			AndroidExecutor androidExecutor,
			EventBus eventBus,
			MessagingManager messagingManager,
			ContactManager contactManager,
			AuthorManager authorManager,
			SettingsManager settingsManager,
			PrivateMessageFactory privateMessageFactory,
			AttachmentRetriever attachmentRetriever,
			AttachmentCreator attachmentCreator,
			AutoDeleteManager autoDeleteManager,
			ConversationManager conversationManager,
			com.professor.zerion.android.conversation.voice.VoiceMessageSendManager voiceSendManager,
			com.professor.zerion.android.conversation.voice.VoiceChunkAssembler voiceAssembler,
			org.zerionproject.core.api.versioning.ClientVersioningManager clientVersioningManager,
			org.zerionproject.core.api.identity.IdentityManager identityManager,
			com.professor.zerion.android.mesh.MeshTextSender meshTextSender,
			com.professor.zerion.android.mesh.MeshAttachmentSender
					meshAttachmentSender,
			com.professor.zerion.android.mesh.MeshPresenceTracker
					meshPresenceTracker,
			org.zerionproject.core.api.connection.ConnectionRegistry
					connectionRegistry) {
		super(application, dbExecutor, lifecycleManager, db, androidExecutor);
		this.db = db;
		this.eventBus = eventBus;
		this.meshTextSender = meshTextSender;
		this.meshAttachmentSender = meshAttachmentSender;
		this.meshPresenceTracker = meshPresenceTracker;
		this.connectionRegistry = connectionRegistry;
		this.messagingManager = messagingManager;
		this.contactManager = contactManager;
		this.authorManager = authorManager;
		this.settingsManager = settingsManager;
		this.privateMessageFactory = privateMessageFactory;
		this.attachmentRetriever = attachmentRetriever;
		this.attachmentCreator = attachmentCreator;
		this.autoDeleteManager = autoDeleteManager;
		this.conversationManager = conversationManager;
		this.voiceSendManager = voiceSendManager;
		this.voiceAssembler = voiceAssembler;
		this.clientVersioningManager = clientVersioningManager;
		this.identityManager = identityManager;
		messagingGroupId = map(contactItem, c ->
				messagingManager.getContactGroup(c.getContact()).getId());
		eventBus.addListener(this);
	}

	@Override
	protected void onCleared() {
		super.onCleared();
		attachmentCreator.cancel();
		eventBus.removeListener(this);
		offlineDebounceHandler.removeCallbacksAndMessages(null);
		pendingOfflineCallback = null;
		zeroizeVoiceRecordingState();
		voiceAssembler.clear();
	}

	private void cancelPendingOffline() {
		if (pendingOfflineCallback != null) {
			offlineDebounceHandler.removeCallbacks(pendingOfflineCallback);
			pendingOfflineCallback = null;
		}
	}

	private void scheduleOffline() {
		cancelPendingOffline();
		Runnable r = () -> {
			pendingOfflineCallback = null;
			ContactId c = contactId;
			if (c != null && (connectionRegistry.isConnected(c)
					|| meshPresenceTracker.isPresent(c))) {
				return;
			}
			contactConnected.postValue(false);
		};
		pendingOfflineCallback = r;
		offlineDebounceHandler.postDelayed(r, OFFLINE_DEBOUNCE_MS);
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof AttachmentReceivedEvent) {
			AttachmentReceivedEvent a = (AttachmentReceivedEvent) e;
			if (a.getContactId().equals(contactId)) {
				runOnDbThread(() -> attachmentRetriever
						.loadAttachmentItem(a.getMessageId()));
			}
		} else if (e instanceof AutoDeleteTimerMirroredEvent) {
			AutoDeleteTimerMirroredEvent a = (AutoDeleteTimerMirroredEvent) e;
			if (a.getContactId().equals(contactId)) {
				autoDeleteTimer.postValue(a.getNewTimer());
			}
		} else if (e instanceof AvatarUpdatedEvent) {
			AvatarUpdatedEvent a = (AvatarUpdatedEvent) e;
			if (a.getContactId().equals(contactId)) {
				updateAvatar(a);
			}
		} else if (e instanceof MessagesSentEvent) {
			MessagesSentEvent m = (MessagesSentEvent) e;
			if (m.getContactId().equals(contactId)) {
				markMessages(m.getMessageIds(), true, false);
			}
		} else if (e instanceof MessagesAckedEvent) {
			MessagesAckedEvent m = (MessagesAckedEvent) e;
			if (m.getContactId().equals(contactId)) {
				markMessages(m.getMessageIds(), true, true);
			}
		} else if (e instanceof ConversationMessagesDeletedEvent) {
			ConversationMessagesDeletedEvent m = (ConversationMessagesDeletedEvent) e;
			if (m.getContactId().equals(contactId)) {
				evictDeleted(m.getContactId(), m.getMessageIds());
				messagesDeleted.setEvent(m.getMessageIds());
			}
		} else if (e instanceof ContactRemovedEvent) {
			ContactRemovedEvent c = (ContactRemovedEvent) e;
			if (c.getContactId().equals(contactId)) {
				contactDeleted.postValue(true);
			}
		} else if (e instanceof ContactConnectionKeysEvent) {
			ContactConnectionKeysEvent k = (ContactConnectionKeysEvent) e;
			if (k.getContactId().equals(contactId)) loadKeyHealth(contactId);
		} else if (e instanceof ContactKeyRenewalEvent) {
			ContactKeyRenewalEvent k = (ContactKeyRenewalEvent) e;
			if (k.getContactId().equals(contactId)) loadKeyHealth(contactId);
		} else if (e instanceof ContactUpdateRequiredEvent) {
			ContactUpdateRequiredEvent u = (ContactUpdateRequiredEvent) e;
			if (u.getContactId().equals(contactId)) {
				updateRequired.postValue(u.isUpdateRequired());
			}
		} else if (e instanceof ContactConnectedEvent) {
			ContactConnectedEvent c = (ContactConnectedEvent) e;
			if (c.getContactId().equals(contactId)) {
				cancelPendingOffline();
				contactConnected.postValue(true);
			}
		} else if (e instanceof ContactDisconnectedEvent) {
			ContactDisconnectedEvent c = (ContactDisconnectedEvent) e;
			if (c.getContactId().equals(contactId)) {
				scheduleOffline();
			}
		} else if (e instanceof com.professor.zerion.android.mesh.event
				.MeshPresenceChangedEvent) {
			com.professor.zerion.android.mesh.event.MeshPresenceChangedEvent m =
					(com.professor.zerion.android.mesh.event
							.MeshPresenceChangedEvent) e;
			if (m.getContactId().equals(contactId)) {
				meshOnline.postValue(m.isPresent());
				if (m.isPresent()) {
					cancelPendingOffline();
					contactConnected.postValue(true);
				} else {
					scheduleOffline();
				}
			}
		} else if (e instanceof ClientVersionUpdatedEvent) {
			ClientVersionUpdatedEvent c = (ClientVersionUpdatedEvent) e;
			if (c.getContactId().equals(contactId)) {
				clientVersionUpdated.postEvent(c.getClientVersion().getClientId());
			}
		} else if (e instanceof PinnedMessageChangedEvent) {
			PinnedMessageChangedEvent p = (PinnedMessageChangedEvent) e;
			if (p.getContactId().equals(contactId)) loadPinnedMessage();
		} else if (e instanceof PrivateMessageEditedEvent) {
			PrivateMessageEditedEvent ed = (PrivateMessageEditedEvent) e;
			if (ed.getContactId().equals(contactId)) {
				ConversationCache.getInstance().invalidate(contactId);
				editedMessages.add(ed.getMessageId());
				synchronized (replyContextLock) {
					if (!deletedMessages.contains(ed.getMessageId())) {
						editedTexts.put(ed.getMessageId(), ed.getText());
					}
					for (Map.Entry<MessageId, Pair<MessageId, String>> quote :
							replyContextMap.entrySet()) {
						if (quote.getValue().getFirst()
								.equals(ed.getMessageId())) {
							quote.setValue(new Pair<>(ed.getMessageId(),
									ed.getText()));
						}
					}
				}
				replaceLoadedText(ed.getMessageId(), ed.getText());
				messageEdited.setEvent(
						new Pair<>(ed.getMessageId(), ed.getText()));
			}
		} else if (e instanceof ViewOnceOpenedEvent) {
			ViewOnceOpenedEvent v = (ViewOnceOpenedEvent) e;
			if (v.getContactId().equals(contactId)) {
				ConversationCache.getInstance().invalidate(v.getContactId());
				viewOnceViewed.postEvent(v.getMessageId());
			}
		} else if (e instanceof ReactionReceivedEvent) {
			ReactionReceivedEvent r = (ReactionReceivedEvent) e;
			if (r.getContactId().equals(contactId)) {
				reactionReceived.postEvent(r);
			}
		} else if (e instanceof TypingIndicatorReceivedEvent) {
			TypingIndicatorReceivedEvent t = (TypingIndicatorReceivedEvent) e;
			if (t.getContactId().equals(contactId)) {
				contactTyping.postValue(t.isTyping());
			}
		} else if (e instanceof org.zerionproject.app.api.conversation.event.ConversationMessageReceivedEvent) {
			org.zerionproject.app.api.conversation.event.ConversationMessageReceivedEvent<?> p =
					(org.zerionproject.app.api.conversation.event.ConversationMessageReceivedEvent<?>) e;
			if (p.getContactId().equals(contactId)) {
				localById.put(p.getMessageHeader().getId(),
						p.getMessageHeader().isLocal());
				newMessageReceived.postEvent(p.getMessageHeader());
			}
		}
	}

	@UiThread
	private void updateAvatar(AvatarUpdatedEvent a) {
		observeForeverOnce(contactItem, oldContactItem -> {
			requireNonNull(oldContactItem);

			AuthorInfo oldAuthorInfo = oldContactItem.getAuthorInfo();

			AuthorInfo newAuthorInfo = new AuthorInfo(oldAuthorInfo.getStatus(),
					oldAuthorInfo.getAlias(), a.getAttachmentHeader());
			ContactItem newContactItem =
					new ContactItem(oldContactItem.getContact(), newAuthorInfo);

			contactItem.setValue(newContactItem);
		});
	}

	void setContactId(ContactId contactId) {
		if (this.contactId == null) {
			this.contactId = contactId;
			loadContact(contactId);
			boolean present = meshPresenceTracker.isPresent(contactId);
			meshOnline.postValue(present);
			if (present) contactConnected.postValue(true);
		} else if (!contactId.equals(this.contactId)) {
			throw new IllegalStateException();
		}
	}

	private void loadContact(ContactId contactId) {
		runOnDbThread(() -> {
			try {
				Contact c = contactManager.getContact(contactId);
				AuthorInfo authorInfo = authorManager.getAuthorInfo(c);
				contactItem.postValue(new ContactItem(c, authorInfo));
				keyHealth.postValue(contactManager.getKeyHealth(contactId));
				updateRequired.postValue(
						contactManager.isUpdateRequired(contactId));
				long timer = db.transactionWithResult(true, txn ->
						autoDeleteManager.getAutoDeleteTimer(txn, contactId));
				autoDeleteTimer.postValue(timer);
				checkFeaturesAndOnboarding(contactId);
			} catch (NoSuchContactException e) {
				contactDeleted.postValue(true);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	private void loadKeyHealth(ContactId c) {
		runOnDbThread(() -> {
			try {
				keyHealth.postValue(contactManager.getKeyHealth(c));
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void markMessageRead(GroupId g, MessageId m) {
		if (voiceParts.isLaterPart(m)) return;
		java.util.List<MessageId> withParts = new java.util.ArrayList<>();
		withParts.add(m);
		withParts.addAll(voiceParts.laterPartsOf(m));
		runOnDbThread(() -> {
			try {
				for (MessageId id : withParts) {
					conversationManager.setReadFlag(g, id, true);
				}
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void markVoicePartRead(GroupId g, MessageId m) {
		runOnDbThread(() -> {
			try {
				conversationManager.setReadFlag(g, m, true);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	@Nullable
	MessageId firstVoicePart(boolean local, String memoId) {
		return voiceParts.firstPart(local, memoId);
	}

	void reloadAutoDeleteTimer() {
		runOnDbThread(() -> {
			try {
				long timer = db.transactionWithResult(true, txn ->
						autoDeleteManager.getAutoDeleteTimer(txn, contactId));
				autoDeleteTimer.postValue(timer);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void markContactVerified() {
		runOnDbThread(() -> {
			try {
				contactManager.setContactVerified(requireNonNull(contactId));
				loadContact(contactId);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void setContactAlias(String alias) {
		runOnDbThread(() -> {
			try {
				contactManager.setContactAlias(requireNonNull(contactId),
						alias.isEmpty() ? null : alias);
				loadContact(contactId);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	@Override
	@UiThread
	public LiveData<AttachmentResult> storeAttachments(Collection<Uri> uris,
			boolean restart) {
		if (restart) {
			return attachmentCreator.getLiveAttachments();
		} else {
			PrivateMessageFormat format = privateMessageFormat.getValue();
			if (format == null) {
				format = TEXT_IMAGES;
			}
			return attachmentCreator.storeAttachments(messagingGroupId, uris, format);
		}
	}

	@Override
	@UiThread
	public List<AttachmentHeader> getAttachmentHeadersForSending() {
		return attachmentCreator.getAttachmentHeadersForSending();
	}

	@Override
	@UiThread
	public void cancel() {
		attachmentCreator.cancel();
	}

	@Override
	@UiThread
	public boolean hasValidAttachments() {
		return attachmentCreator.hasValidAttachments();
	}

	@DatabaseExecutor
	private void checkFeaturesAndOnboarding(ContactId c) throws DbException {
		PrivateMessageFormat format = db.transactionWithResult(true, txn ->
				messagingManager.getContactMessageFormat(txn, c));
		privateMessageFormat.postValue(format);
		editAndDeleteSupported.postValue(
				messagingManager.supportsEditAndDelete(c));
		viewOnceSupported.postValue(messagingManager.supportsViewOnce(c));
		pinSupported.postValue(messagingManager.supportsPin(c));
		pinnedMessage.postValue(messagingManager.getPinnedMessage(c));

		Collection<Contact> contacts = contactManager.getContacts();
		boolean introductionSupported = contacts.size() > 1;
		showIntroductionAction.postValue(introductionSupported);

		Settings settings = settingsManager.getSettings(SETTINGS_NAMESPACE);
		viewOnceNoticeDue = settings.getBoolean(SHOW_VIEW_ONCE_NOTICE, true);
		if (format != TEXT_ONLY &&
				settings.getBoolean(SHOW_ONBOARDING_IMAGE, true)) {
			onOnboardingShown(SHOW_ONBOARDING_IMAGE);
			showImageOnboarding.postEvent(true);
		} else if (introductionSupported &&
				settings.getBoolean(SHOW_ONBOARDING_INTRODUCTION, true)) {
			onOnboardingShown(SHOW_ONBOARDING_INTRODUCTION);
			showIntroductionOnboarding.postEvent(true);
		}
	}

	@DatabaseExecutor
	private void onOnboardingShown(String key) throws DbException {
		Settings settings = new Settings();
		settings.putBoolean(key, false);
		settingsManager.mergeSettings(settings, SETTINGS_NAMESPACE);
	}

	@UiThread
	LiveData<SendState> sendMessage(@Nullable String text,
			List<AttachmentHeader> headers, long expectedTimer,
			@Nullable ConversationItem replyToItem) {
		return sendMessage(text, headers, expectedTimer, replyToItem, false);
	}

	@UiThread
	LiveData<SendState> sendMessage(@Nullable String text,
			List<AttachmentHeader> headers, long expectedTimer,
			@Nullable ConversationItem replyToItem, boolean viewOnce) {
		MutableLiveData<SendState> liveData = new MutableLiveData<>();
		if (viewOnce && (headers == null || headers.size() != 1)) {
			liveData.setValue(ERROR);
			return liveData;
		}
		boolean hasText = text != null && !text.trim().isEmpty();
		boolean hasAttachments = headers != null && !headers.isEmpty();
		if (!hasText && !hasAttachments) {
			liveData.setValue(ERROR);
			return liveData;
		}
		runOnDbThread(() -> {
			try {
				boolean offline = hasText && !hasAttachments && contactId != null
						&& meshTextSender.offlineTarget(contactId) != null;
				db.transaction(false, txn -> {
					MessageId replyToId = replyToItem != null ?
							replyToItem.getId() : null;
					PrivateMessage m = viewOnce
							? createViewOnceMessage(txn, headers.get(0),
									expectedTimer, replyToId)
							: createMessage(txn, text, headers,
									expectedTimer, replyToId);
					if (offline) {
						messagingManager.addLocalMeshMessage(txn, m);
					} else {
						messagingManager.addLocalMessage(txn, m);
					}
					Message message = m.getMessage();
					PrivateMessageHeader h = offline ?
							new PrivateMessageHeader(message.getId(),
									message.getGroupId(), message.getTimestamp(),
									true, true, false, false, m.hasText(),
									m.getAttachmentHeaders(),
									m.getAutoDeleteTimer(), replyToId, true) :
							new PrivateMessageHeader(message.getId(),
									message.getGroupId(), message.getTimestamp(),
									true, true, false, false, m.hasText(),
									m.getAttachmentHeaders(),
									m.getAutoDeleteTimer(), replyToId, false,
									false, m.isViewOnce(), false);
					MessageId id = message.getId();
					localById.put(id, true);

					if (replyToItem != null) {
						localById.put(replyToItem.getId(),
								!replyToItem.isIncoming());
						storeReplyContext(id, replyToItem.getId(),
								replyToItem.getText());
					}

					txn.attach(() -> {
						attachmentCreator.onAttachmentsSent(id);
						liveData.setValue(SENT);
						addedHeader.setEvent(h);
						if (offline && text != null && contactId != null) {
							meshTextSender.sendOfflineText(contactId, id, text,
									message.getTimestamp(), replyToId);
						}
					});
				});
			} catch (UnexpectedTimerException e) {
				liveData.postValue(UNEXPECTED_TIMER);
			} catch (DbException e) {
				liveData.postValue(ERROR);
			}
		});
		return liveData;
	}

	private PrivateMessage createMessage(Transaction txn, @Nullable String text,
			List<AttachmentHeader> headers, long expectedTimer,
			@Nullable MessageId replyToId)
			throws DbException {
		Contact contact = requireNonNull(contactItem.getValue()).getContact();
		GroupId groupId = messagingManager.getContactGroup(contact).getId();
		PrivateMessageFormat format =
				requireNonNull(privateMessageFormat.getValue());
		long timestamp = conversationManager
				.getTimestampForOutgoingMessage(txn, requireNonNull(contactId));
		try {
			if (format == TEXT_ONLY) {
				return privateMessageFactory.createLegacyPrivateMessage(
						groupId, timestamp, requireNonNull(text));
			} else if (format == TEXT_IMAGES) {
				return privateMessageFactory.createPrivateMessage(groupId,
						timestamp, text, headers);
			} else {
				long conversationTimer = autoDeleteManager
						.getAutoDeleteTimer(txn, contactId, timestamp);
				if (expectedTimer == NO_AUTO_DELETE_TIMER &&
						conversationTimer != NO_AUTO_DELETE_TIMER) {
					throw new UnexpectedTimerException();
				}
				if (messagingManager.getContactMessageFormat(txn,
						requireNonNull(contactId)).isSalted()) {
					return privateMessageFactory.createSaltedPrivateMessage(
							groupId, timestamp, text, headers, expectedTimer,
							replyToId);
				}
				return privateMessageFactory.createPrivateMessage(groupId,
						timestamp, text, headers, expectedTimer, replyToId);
			}
		} catch (FormatException e) {
			throw new AssertionError(e);
		}
	}

	private PrivateMessage createViewOnceMessage(Transaction txn,
			AttachmentHeader header, long expectedTimer,
			@Nullable MessageId replyToId) throws DbException {
		ContactId c = requireNonNull(contactId);
		Contact contact = requireNonNull(contactItem.getValue()).getContact();
		GroupId groupId = messagingManager.getContactGroup(contact).getId();
		long timestamp =
				conversationManager.getTimestampForOutgoingMessage(txn, c);
		long conversationTimer =
				autoDeleteManager.getAutoDeleteTimer(txn, c, timestamp);
		if (expectedTimer == NO_AUTO_DELETE_TIMER &&
				conversationTimer != NO_AUTO_DELETE_TIMER) {
			throw new UnexpectedTimerException();
		}
		try {
			return privateMessageFactory.createViewOncePrivateMessage(groupId,
					timestamp, header, expectedTimer, replyToId);
		} catch (FormatException e) {
			throw new AssertionError(e);
		}
	}

	@UiThread
	void openViewOnce(MessageId id) {
		ContactId c = contactId;
		if (c == null || !viewOnceOpening.add(id)) return;
		runOnDbThread(() -> {
			ViewOnceMedia media = null;
			try {
				media = messagingManager.openViewOnce(c, id);
			} catch (DbException e) {
				handleException(e);
			}
			ConversationCache.getInstance().invalidate(c);
			ViewOnceMedia opened = media;
			androidExecutor.runOnUiThread(() -> deliverViewOnce(id, opened));
		});
	}

	@UiThread
	private void deliverViewOnce(MessageId id, @Nullable ViewOnceMedia media) {
		if (media == null) viewOnceOpening.remove(id);
		viewOnceResults.add(new ViewOnceResult(id, media));
		viewOnceReady.setEvent(true);
	}

	@UiThread
	@Nullable
	ViewOnceResult takeViewOnceResult() {
		return viewOnceResults.poll();
	}

	boolean isViewOnceNoticeDue() {
		return viewOnceNoticeDue;
	}

	@UiThread
	void markViewOnceNoticeShown() {
		viewOnceNoticeDue = false;
		runOnDbThread(() -> {
			try {
				onOnboardingShown(SHOW_VIEW_ONCE_NOTICE);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	LiveData<Boolean> getViewOnceSupported() {
		return viewOnceSupported;
	}

	LiveEvent<Boolean> getViewOnceReady() {
		return viewOnceReady;
	}

	LiveEvent<MessageId> getViewOnceViewed() {
		return viewOnceViewed;
	}

	@UiThread
	void sendSecretNote(String text, int countdownSeconds) {
		if (text.trim().isEmpty()) return;
		String secretText = ConversationSecretNoteItem.wrapContent(
				text.trim(), countdownSeconds);
		runOnDbThread(() -> {
			try {
				db.transaction(false, txn -> {
					Contact contact =
							requireNonNull(contactItem.getValue()).getContact();
					GroupId groupId =
							messagingManager.getContactGroup(contact).getId();
					PrivateMessageFormat format =
							requireNonNull(privateMessageFormat.getValue());
					long timestamp = conversationManager
							.getTimestampForOutgoingMessage(txn,
									requireNonNull(contactId));
					PrivateMessage m;
					long noteTimer = NO_AUTO_DELETE_TIMER;
					try {
						if (format == TEXT_ONLY) {
							m = privateMessageFactory.createLegacyPrivateMessage(
									groupId, timestamp, secretText);
						} else if (format == TEXT_IMAGES) {
							m = privateMessageFactory.createPrivateMessage(
									groupId, timestamp, secretText,
									java.util.Collections.emptyList());
						} else {
							noteTimer = autoDeleteManager.getAutoDeleteTimer(
									txn, requireNonNull(contactId),
									timestamp);
							if (messagingManager.getContactMessageFormat(txn,
									requireNonNull(contactId)).isSalted()) {
								m = privateMessageFactory
										.createSaltedPrivateMessage(groupId,
												timestamp, secretText,
												java.util.Collections
														.emptyList(),
												noteTimer, null);
							} else {
								m = privateMessageFactory.createPrivateMessage(
										groupId, timestamp, secretText,
										java.util.Collections.emptyList(),
										noteTimer, null);
							}
						}
					} catch (FormatException e) {
						throw new AssertionError(e);
					}
					messagingManager.addLocalMessage(txn, m);
					Message message = m.getMessage();
					PrivateMessageHeader h = new PrivateMessageHeader(
							message.getId(), message.getGroupId(),
							message.getTimestamp(), true, true, false, false,
							true, java.util.Collections.emptyList(),
							noteTimer, null);
					final String finalText = secretText;
					final MessageId finalId = message.getId();
					final long finalTimestamp = message.getTimestamp();
					txn.attach(() -> {
						messageTextLoaded.setEvent(
								new Pair<>(finalId, finalText));
						secretNoteAdded.setEvent(new Pair<>(h, finalText));
						if (contactId != null && meshTextSender
								.offlineTarget(contactId) != null) {
							meshTextSender.sendOfflineText(contactId, finalId,
									finalText, finalTimestamp, null);
						}
					});
				});
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	private void storeReplyContext(MessageId sentMessageId,
			MessageId replyToId, @Nullable String replyToText) {
		synchronized (replyContextLock) {
			if (deletedMessages.contains(replyToId)) return;
			String edited = editedTexts.get(replyToId);
			String text = edited != null ? edited
					: replyToText != null ? replyToText : "[No text]";
			text = SecretNotes.quotable(getApplication(), text);
			replyContextMap.put(sentMessageId, new Pair<>(replyToId, text));
		}
	}

	@Nullable
	Pair<MessageId, String> getReplyContext(MessageId messageId) {
		return replyContextMap.get(messageId);
	}

	public boolean isOfflineMode() {
		return meshTextSender.isOfflineMode();
	}

	public void sendMeshPhoto(byte[] jpeg, String contentType) {
		ContactId c = contactId;
		if (c == null || jpeg == null || jpeg.length == 0) return;
		if (com.professor.zerion.android.mesh.MeshAttachmentSender
				.tooLarge(jpeg.length)) {
			return;
		}
		long ts = System.currentTimeMillis();
		runOnDbThread(() -> {
			try {
				PrivateMessageHeader h =
						messagingManager.addLocalMeshAttachment(c, contentType,
								jpeg, ts);
				localById.put(h.getId(), true);
				addedHeader.postEvent(h);
				meshAttachmentSender.sendOfflinePhoto(c, h.getId(), contentType,
						jpeg, ts);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}
	private final java.util.List<byte[]> encryptedVoiceChunks = new java.util.ArrayList<>();
	private final java.util.List<byte[]> encryptedChunkTags = new java.util.ArrayList<>();
	private byte[] currentIv;
	private byte[] wrappedKey;
	private long voiceMemoTimestamp;
	private final VoicePartIndex voiceParts = new VoicePartIndex();
	private long voiceMemoExpectedTimer = NO_AUTO_DELETE_TIMER;
	private GroupId voiceMessageGroupId;

	com.professor.zerion.android.conversation.voice.VoiceMemoKeys voiceMemoKeys() {
		return new ContactVoiceMemoKeys(requireNonNull(contactId));
	}

	private final class ContactVoiceMemoKeys implements
			com.professor.zerion.android.conversation.voice.VoiceMemoKeys {

		private final ContactId c;
		@Nullable
		private volatile Contact loaded;

		private ContactVoiceMemoKeys(ContactId c) {
			this.c = c;
		}

		private Contact contact() throws DbException {
			Contact contact = loaded;
			if (contact == null) {
				contact = contactManager.getContact(c);
				loaded = contact;
			}
			return contact;
		}

		@Override
		public byte[] deriveWrapKey(byte[] salt) throws DbException {
			return contactManager.deriveContactKey(c,
					com.professor.zerion.android.conversation.voice
							.VoiceMemoCrypto.WRAP_KEY_LABEL, salt).getBytes();
		}

		@Override
		public byte[] localAuthorId() throws DbException {
			return contact().getLocalAuthorId().getBytes();
		}

		@Override
		public byte[] remoteAuthorId() throws DbException {
			return contact().getAuthor().getId().getBytes();
		}

		@Override
		public long nextOutgoingTimestamp() throws DbException {
			return db.transactionWithResult(false, txn -> {
				int peerMinor = clientVersioningManager.getClientMinorVersion(
						txn, c, org.zerionproject.app.api.messaging
								.MessagingManager.CLIENT_ID, 0);
				if (peerMinor < org.zerionproject.app.api.messaging
						.MessagingManager.VOICE_MEMO_V2_MIN_VERSION) {
					throw new IllegalStateException(getApplication().getString(
							R.string.voice_msg_peer_update_required));
				}
				return conversationManager.getTimestampForOutgoingMessage(txn,
						c);
			});
		}
	}

	@UiThread
	GroupId prepareVoiceRecording() {
		try {
			Contact contact = requireNonNull(contactItem.getValue()).getContact();
			GroupId groupId = messagingManager.getContactGroup(contact).getId();
			voiceMessageGroupId = groupId;
			return groupId;
		} catch (Exception e) {
			throw new RuntimeException("Failed to get conversation group ID", e);
		}
	}

	@UiThread
	void onEncryptionInit(byte[] iv, byte[] sessionKey, long timestamp) {
		synchronized (encryptedVoiceChunks) {
			currentIv = java.util.Arrays.copyOf(iv, iv.length);
			wrappedKey = java.util.Arrays.copyOf(sessionKey, sessionKey.length);
			voiceMemoTimestamp = timestamp;
			Long shown = autoDeleteTimer.getValue();
			voiceMemoExpectedTimer = shown == null ? NO_AUTO_DELETE_TIMER
					: shown;
		}
	}

	@UiThread
	void appendEncryptedAudioChunk(byte[] encrypted, int len, byte[] tagPart) {
		synchronized (encryptedVoiceChunks) {
			byte[] chunk = java.util.Arrays.copyOf(encrypted, len);
			encryptedVoiceChunks.add(chunk);
			encryptedChunkTags.add(java.util.Arrays.copyOf(tagPart, tagPart.length));
		}
	}

	@UiThread
	void finalizeEncryptedVoiceMessage(byte[] globalMAC, int totalDurationMs, int chunkCount) {
		final byte[] ivCopy;
		final byte[] wrappedKeyCopy;
		final java.util.List<byte[]> chunksCopy;
		final java.util.List<byte[]> tagsCopy;
		final long timestamp;
		final long expectedTimer;

		synchronized (encryptedVoiceChunks) {
			if (currentIv == null || wrappedKey == null || encryptedVoiceChunks.isEmpty()) {
				zeroizeVoiceRecordingState();
				return;
			}

			ivCopy = java.util.Arrays.copyOf(currentIv, currentIv.length);
			wrappedKeyCopy = java.util.Arrays.copyOf(wrappedKey, wrappedKey.length);
			timestamp = voiceMemoTimestamp;
			expectedTimer = voiceMemoExpectedTimer;
			chunksCopy = new java.util.ArrayList<>(encryptedVoiceChunks.size());
			for (byte[] chunk : encryptedVoiceChunks) {
				chunksCopy.add(java.util.Arrays.copyOf(chunk, chunk.length));
			}
			tagsCopy = new java.util.ArrayList<>(encryptedChunkTags.size());
			for (byte[] tag : encryptedChunkTags) {
				tagsCopy.add(java.util.Arrays.copyOf(tag, tag.length));
			}
			zeroizeVoiceRecordingState();
		}

		final byte[] globalMACCopy = java.util.Arrays.copyOf(globalMAC, globalMAC.length);

		runOnDbThread(() -> {
			try {
				storeEncryptedVoiceMessage(
					ivCopy,
					wrappedKeyCopy,
					chunksCopy,
					tagsCopy,
					totalDurationMs,
					globalMACCopy,
					timestamp,
					expectedTimer
				);
			} catch (Exception e) {
				handleException(e);
			}
		});
	}

	@UiThread
	void cancelVoiceRecording() {
		synchronized (encryptedVoiceChunks) {
			zeroizeVoiceRecordingState();
		}
	}

	private void zeroizeVoiceRecordingState() {
		if (currentIv != null) {
			java.util.Arrays.fill(currentIv, (byte) 0);
			currentIv = null;
		}
		if (wrappedKey != null) {
			java.util.Arrays.fill(wrappedKey, (byte) 0);
			wrappedKey = null;
		}
		for (byte[] chunk : encryptedVoiceChunks) {
			java.util.Arrays.fill(chunk, (byte) 0);
		}
		for (byte[] tag : encryptedChunkTags) {
			java.util.Arrays.fill(tag, (byte) 0);
		}
		encryptedVoiceChunks.clear();
		encryptedChunkTags.clear();
		voiceMemoTimestamp = 0;
		voiceMemoExpectedTimer = NO_AUTO_DELETE_TIMER;
		voiceMessageGroupId = null;
	}

	@DatabaseExecutor
	private void storeEncryptedVoiceMessage(byte[] iv,
	                                        byte[] encryptedKey,
	                                        java.util.List<byte[]> chunks,
	                                        java.util.List<byte[]> tags,
	                                        int durationMs,
	                                        byte[] globalMAC,
	                                        long timestamp,
	                                        long expectedTimer) {
		byte[] payload = null;
		try {
			payload = com.professor.zerion.android.conversation.voice.VoiceMessagePayloadBuilder.build(
				iv, encryptedKey, chunks, tags, durationMs, globalMAC);

			Contact contact = requireNonNull(contactItem.getValue()).getContact();
			GroupId groupId = messagingManager.getContactGroup(contact).getId();
			ContactId cId = requireNonNull(contactId);

			String messageText = com.professor.zerion.android.conversation.voice.VoiceMessageFormat
				.format(durationMs, payload);

			boolean chunk = com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat
					.shouldChunk(messageText);

			final String firstText;
			final String memoId;
			final java.util.List<String> laterParts;
			if (chunk) {
				memoId = voiceSendManager.newMemoId();
				java.util.List<String> parts =
					voiceSendManager.split(cId, messageText, memoId);
				firstText = parts.get(0);
				laterParts = new java.util.ArrayList<>(
					parts.subList(1, parts.size()));
			} else {
				memoId = null;
				firstText = messageText;
				laterParts = null;
			}

			db.transaction(false, txn -> {
				PrivateMessage pm;
				try {
					pm = OutgoingTextMessages.createVoice(txn,
						messagingManager, autoDeleteManager,
						privateMessageFactory, cId, groupId, timestamp,
						firstText, expectedTimer);
				} catch (FormatException e) {
					throw new AssertionError("Failed to create voice message",
						e);
				}
				messagingManager.addLocalMessage(txn, pm);

				Message message = pm.getMessage();
				if (chunk && laterParts != null && !laterParts.isEmpty()) {
					voiceSendManager.register(cId, groupId, memoId, laterParts,
						message.getId(), pm.getAutoDeleteTimer());
				}
				PrivateMessageHeader header = new PrivateMessageHeader(
					message.getId(), message.getGroupId(),
					message.getTimestamp(), true, true, false, false,
					true, pm.getAttachmentHeaders(),
					pm.getAutoDeleteTimer());

				localById.put(header.getId(), true);
				txn.attach(() -> addedHeader.postEvent(header));
			});

		} catch (DbException e) {
			handleException(e);
		} catch (Exception e) {
			handleException(new DbException(e));
		} finally {
			if (payload != null) {
				java.util.Arrays.fill(payload, (byte) 0);
			}
			if (iv != null) java.util.Arrays.fill(iv, (byte) 0);
			if (encryptedKey != null) java.util.Arrays.fill(encryptedKey, (byte) 0);
			for (byte[] chunk : chunks) {
				java.util.Arrays.fill(chunk, (byte) 0);
			}
			for (byte[] tag : tags) {
				java.util.Arrays.fill(tag, (byte) 0);
			}
		}
	}

	@UiThread
	LiveData<AttachmentResult> storeVoiceAttachment(android.net.Uri audioUri) {
		java.util.Collection<android.net.Uri> uris = java.util.Collections.singleton(audioUri);
		PrivateMessageFormat format = privateMessageFormat.getValue();
		if (format == null) {
			format = TEXT_IMAGES;
		}
		return attachmentCreator.storeAttachments(messagingGroupId, uris, format);
	}

	@UiThread
	LiveData<SendState> sendVoiceAttachment(long expectedTimer) {
		java.util.List<AttachmentHeader> headers = attachmentCreator.getAttachmentHeadersForSending();
		if (headers.isEmpty()) {
			MutableLiveData<SendState> errorResult = new MutableLiveData<>();
			errorResult.setValue(SendState.ERROR);
			return errorResult;
		}
		return sendMessage(null, headers, expectedTimer, null);
	}

	@UiThread
	void cancelVoiceAttachment() {
		attachmentCreator.cancel();
	}

	public void feedVoicePart(boolean local, @Nullable String text) {
		ContactId c = contactId;
		if (c == null) return;
		voiceAssembler.addPartText(c, local, text);
	}

	void feedVoicePart(MessageId m, boolean local, @Nullable String text) {
		voiceParts.note(m, local, text);
		feedVoicePart(local, text);
	}

	@Nullable
	public String getReassembledVoiceMessage(boolean local, String memoId) {
		ContactId c = contactId;
		if (c == null) return null;
		return voiceAssembler.getReassembled(c, local, memoId);
	}

	public boolean isVoiceMemoFailed(boolean local, String memoId) {
		ContactId c = contactId;
		if (c == null) return false;
		return voiceAssembler.isFailed(c, local, memoId);
	}

	@Nullable
	Boolean quotedDirection(MessageId m) {
		return localById.get(m);
	}

	boolean isLocalMessage(MessageId m) {
		Boolean local = localById.get(m);
		return local != null && local;
	}

	public void rebuildVoiceMemo(boolean local, String memoId) {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				Map<MessageId, String> texts =
						messagingManager.getMessageTexts(c);
				for (Map.Entry<MessageId, String> e : texts.entrySet()) {
					if (isLocalMessage(e.getKey()) != local) continue;
					com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat.Part p =
							com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat
									.parse(e.getValue());
					if (p != null && p.memoId.equals(memoId)) {
						voiceAssembler.addPartText(c, local, e.getValue());
					}
				}
				if (voiceAssembler.getReassembled(c, local, memoId) != null) {
					voiceMemoRebuilt.postEvent(VoiceMemoParts.key(local,
							memoId));
				}
			} catch (DbException ignored) {
			}
		});
	}

	void loadMessageHeaders() {
		if (contactId == null) return;
		messagesLoading.setValue(true);
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				Collection<MessageId> burned =
						messagingManager.getSecretNotesOpenedEarlier(c);
				if (!burned.isEmpty()) {
					try {
						messagingManager.deleteSecretNotesOpenedEarlier(c);
					} catch (NoSuchContactException e) {
						throw e;
					} catch (DbException e) {
					}
				}
				Collection<ConversationMessageHeader> headers =
						withoutBurned(conversationManager.getMessageHeaders(c),
								burned);
				Map<MessageId, String> texts = new java.util.HashMap<>(
						messagingManager.getMessageTexts(c));
				texts.keySet().removeAll(burned);
				Map<MessageId, GroupId> unread = new java.util.HashMap<>();
				for (ConversationMessageHeader h : headers) {
					localById.put(h.getId(), h.isLocal());
					if (!h.isRead()) unread.put(h.getId(), h.getGroupId());
					if (h instanceof PrivateMessageHeader
							&& ((PrivateMessageHeader) h).isEdited()) {
						editedMessages.add(h.getId());
					}
				}
				for (Map.Entry<MessageId, String> e : texts.entrySet()) {
					String t = e.getValue();
					boolean local = isLocalMessage(e.getKey());
					voiceAssembler.addPartText(c, local, t);
					voiceParts.note(e.getKey(), local, t);
				}
				for (Map.Entry<MessageId, String> e : texts.entrySet()) {
					GroupId g = unread.get(e.getKey());
					if (g == null) continue;
					boolean readNow = hiddenRow(e.getValue())
							|| voiceParts.firstPartRead(e.getKey(),
									unread.keySet());
					if (!readNow) continue;
					try {
						conversationManager.setReadFlag(g, e.getKey(), true);
					} catch (DbException ignored) {
					}
				}
				androidExecutor.runOnUiThread(() ->
						publishLoaded(texts, headers));
			} catch (NoSuchContactException e) {
				contactDeleted.postValue(true);
			} catch (DbException e) {
				handleException(e);
			} finally {
				messagesLoading.postValue(false);
			}
		});
	}

	static boolean hiddenRow(@Nullable String text) {
		return com.professor.zerion.android.conversation.voice.LegacyCallSignal
				.isCallEventText(text)
				|| com.professor.zerion.android.conversation.voice
						.LegacyCallSignal.isSignal(text);
	}

	private static Collection<ConversationMessageHeader> withoutBurned(
			Collection<ConversationMessageHeader> headers,
			Collection<MessageId> burned) {
		if (burned.isEmpty()) return headers;
		List<ConversationMessageHeader> kept = new ArrayList<>(headers.size());
		for (ConversationMessageHeader h : headers) {
			if (!burned.contains(h.getId())) kept.add(h);
		}
		return kept;
	}

	void startSecretNoteCountdown(MessageId messageId, int seconds) {
		if (contactId == null) return;
		final ContactId c = contactId;
		final long millis = seconds * 1000L;
		runOnDbThread(() -> {
			try {
				messagingManager.startSecretNoteCountdown(c, messageId, millis);
			} catch (NoSuchContactException e) {
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void loadMessageText(MessageId messageId) {
		runOnDbThread(() -> {
			try {
				String text = messagingManager.getMessageText(messageId);
				if (text != null) {
					messageTextLoaded.postEvent(new Pair<>(messageId, text));
				}
			} catch (org.zerionproject.core.api.db.NoSuchMessageException e) {
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void deleteMessages(Collection<MessageId> messageIds) {
		if (contactId == null || messageIds.isEmpty()) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				Collection<MessageId> toDelete =
						expandVoiceMemoParts(c, messageIds);
				meshTextSender.forget(toDelete);
				meshAttachmentSender.forget(toDelete);
				DeletionResult result =
						conversationManager.deleteMessages(c, toDelete);
				if (result.allDeleted()) {
					evictDeleted(c, toDelete);
					messagesDeleted.postEvent(toDelete);
				} else {
					androidExecutor.runOnUiThread(this::loadMessageHeaders);
				}
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	private Collection<MessageId> expandVoiceMemoParts(ContactId c,
			Collection<MessageId> messageIds) throws DbException {
		Map<MessageId, String> deleted = new java.util.HashMap<>();
		for (MessageId id : messageIds) {
			String t = messagingManager.getMessageText(id);
			if (t != null) deleted.put(id, t);
		}
		if (!VoiceMemoParts.anyPart(deleted.values())) return messageIds;
		Map<MessageId, String> texts = messagingManager.getMessageTexts(c);
		VoiceMemoParts.Expansion x = VoiceMemoParts.expand(messageIds,
				deleted, texts, this::isLocalMessage);
		for (String memoId : x.sentMemoIds) {
			voiceSendManager.cancelMemo(memoId);
		}
		return x.messages;
	}

	void clearChat() {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				conversationManager.deleteAllMessages(c);
				evictConversation(c);
				androidExecutor.runOnUiThread(() -> {
					messageTexts.setValue(new java.util.HashMap<>());
					messageHeaders.setValue(new java.util.ArrayList<>());
				});
				chatCleared.postEvent(true);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void removeContact() {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				contactManager.removeContact(c);
				contactDeleted.postValue(true);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void markMessages(Collection<MessageId> messageIds, boolean sent, boolean seen) {
		messagesMarked.postEvent(new MarkMessagesEvent(messageIds, sent, seen));
	}

	LiveData<Collection<ConversationMessageHeader>> getMessageHeaders() {
		return messageHeaders;
	}

	LiveData<Map<MessageId, String>> getMessageTexts() {
		return messageTexts;
	}

	LiveData<Boolean> isMessagesLoading() {
		return messagesLoading;
	}

	LiveEvent<Pair<MessageId, String>> getMessageTextLoaded() {
		return messageTextLoaded;
	}

	LiveEvent<String> getVoiceMemoRebuilt() {
		return voiceMemoRebuilt;
	}

	LiveEvent<Boolean> getReactionRemovedLocallyOnly() {
		return reactionRemovedLocallyOnly;
	}

	LiveEvent<Boolean> getChatCleared() {
		return chatCleared;
	}

	LiveEvent<Collection<MessageId>> getMessagesDeleted() {
		return messagesDeleted;
	}

	LiveEvent<MarkMessagesEvent> getMessagesMarked() {
		return messagesMarked;
	}

	void setAutoDeleteTimerEnabled(boolean enabled) {
		long timer = enabled ? DEFAULT_TIMER_DURATION : NO_AUTO_DELETE_TIMER;
		setAutoDeleteTimer(timer);
	}

	void setAutoDeleteTimer(long timer) {
		final ContactId c = requireNonNull(contactId);
		runOnDbThread(() -> {
			try {
				db.transaction(false, txn ->
						autoDeleteManager.setAutoDeleteTimer(txn, c, timer));
				autoDeleteTimer.postValue(timer);
			} catch (DbException e) {
				handleException(e);
			} catch (IllegalArgumentException e) {
				autoDeleteTimer.postValue(autoDeleteTimer.getValue());
			}
		});
	}

	AttachmentRetriever getAttachmentRetriever() {
		return attachmentRetriever;
	}

	LiveData<ContactItem> getContactItem() {
		return contactItem;
	}

	LiveData<String> getContactDisplayName() {
		return contactName;
	}

	LiveData<PrivateMessageFormat> getPrivateMessageFormat() {
		return privateMessageFormat;
	}

	LiveEvent<Boolean> showImageOnboarding() {
		return showImageOnboarding;
	}

	LiveEvent<Boolean> showIntroductionOnboarding() {
		return showIntroductionOnboarding;
	}

	LiveData<Boolean> showIntroductionAction() {
		return showIntroductionAction;
	}

	LiveData<Long> getAutoDeleteTimer() {
		return autoDeleteTimer;
	}

	LiveData<GroupId> getMessagingGroupId() {
		return messagingGroupId;
	}

	LiveData<Boolean> isContactDeleted() {
		return contactDeleted;
	}

	LiveEvent<PrivateMessageHeader> getAddedPrivateMessage() {
		return addedHeader;
	}

	LiveEvent<Pair<PrivateMessageHeader, String>> getSecretNoteAdded() {
		return secretNoteAdded;
	}

	@UiThread
	void recheckFeaturesAndOnboarding(ContactId contactId) {
		runOnDbThread(() -> {
			try {
				checkFeaturesAndOnboarding(contactId);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	@UiThread
	void setReplyTarget(@Nullable ConversationItem item) {
		replyTarget.setValue(item);
	}

	LiveData<ConversationItem> getReplyTarget() {
		return replyTarget;
	}

	@UiThread
	void clearReplyTarget() {
		replyTarget.setValue(null);
	}

	LiveData<Boolean> isContactConnected() {
		return contactConnected;
	}

	LiveData<KeyHealth> getKeyHealth() {
		return keyHealth;
	}

	LiveData<Boolean> isUpdateRequired() {
		return updateRequired;
	}

	LiveData<Boolean> isMeshOnline() {
		return meshOnline;
	}

	LiveEvent<ConversationMessageHeader> getNewMessageReceived() {
		return newMessageReceived;
	}

	LiveEvent<ClientId> getClientVersionUpdated() {
		return clientVersionUpdated;
	}

	void checkConnectionStatus(org.zerionproject.core.api.connection.ConnectionRegistry registry) {
		if (contactId != null) {
			contactConnected.postValue(registry.isConnected(contactId));
		}
	}

	@UiThread
	LiveData<SendState> editMessage(MessageId id, String text) {
		MutableLiveData<SendState> result = new MutableLiveData<>();
		if (contactId == null) return result;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				MessagingManager.EditResult r =
						messagingManager.editMessage(c, id, text);
				if (r == MessagingManager.EditResult.EDITED) {
					result.postValue(SENT);
				} else {
					editRefused.postEvent(
							r == MessagingManager.EditResult.TOO_LATE
									? R.string.edit_too_late
									: R.string.edit_not_possible);
				}
			} catch (DbException e) {
				handleException(e);
				result.postValue(ERROR);
			}
		});
		return result;
	}

	void deleteForEveryone(Collection<MessageId> messageIds) {
		if (contactId == null || messageIds.isEmpty()) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				Collection<MessageId> toDelete =
						expandVoiceMemoParts(c, messageIds);
				meshTextSender.forget(toDelete);
				meshAttachmentSender.forget(toDelete);
				if (!messagingManager.deleteForEveryone(c, toDelete)) {
					deletedHereOnly.postEvent(true);
				}
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	boolean isEdited(MessageId m) {
		return editedMessages.contains(m);
	}

	private void forget(Collection<MessageId> deleted) {
		deletedMessages.addAll(deleted);
		editedTexts.keySet().removeAll(deleted);
	}

	@UiThread
	private void publishLoaded(Map<MessageId, String> loaded,
			Collection<ConversationMessageHeader> headers) {
		Map<MessageId, String> texts = new java.util.HashMap<>(loaded);
		texts.keySet().removeAll(deletedMessages);
		for (Map.Entry<MessageId, String> e : editedTexts.entrySet()) {
			if (texts.containsKey(e.getKey())) {
				texts.put(e.getKey(), e.getValue());
			}
		}
		messageTexts.setValue(texts);
		messageHeaders.setValue(headers);
	}

	@UiThread
	private void replaceLoadedText(MessageId id, String text) {
		Map<MessageId, String> texts = messageTexts.getValue();
		if (texts == null || !texts.containsKey(id)) return;
		Map<MessageId, String> replaced = new java.util.HashMap<>(texts);
		if (deletedMessages.contains(id)) replaced.remove(id);
		else replaced.put(id, text);
		messageTexts.setValue(replaced);
	}

	@UiThread
	private void dropLoadedTexts(ContactId c, java.util.Set<MessageId> ids) {
		Map<MessageId, String> texts = messageTexts.getValue();
		if (texts == null) return;
		Map<MessageId, String> kept = new java.util.HashMap<>(texts);
		for (MessageId id : ids) {
			com.professor.zerion.android.conversation.voice
					.VoiceMessageChunkFormat.Part p =
					com.professor.zerion.android.conversation.voice
							.VoiceMessageChunkFormat.parse(kept.remove(id));
			if (p != null) {
				voiceAssembler.forget(c, isLocalMessage(id), p.memoId);
			}
		}
		messageTexts.setValue(kept);
	}

	private void evictDeleted(ContactId c, Collection<MessageId> deleted) {
		if (deleted.isEmpty()) return;
		java.util.Set<MessageId> ids = new java.util.HashSet<>(deleted);
		for (MessageId id : ids) {
			ConversationCache.getInstance().removeMessage(c, id);
		}
		synchronized (replyContextLock) {
			forget(ids);
			replyContextMap.keySet().removeAll(ids);
			replyContextMap.values().removeIf(quote ->
					ids.contains(quote.getFirst()));
		}
		editedMessages.removeAll(ids);
		if (isUiThread()) dropLoadedState(c, ids);
		else androidExecutor.runOnUiThread(() -> dropLoadedState(c, ids));
		ImageViewHolder.evictVideoThumbs(ids);
	}

	@UiThread
	private void dropLoadedState(ContactId c, java.util.Set<MessageId> ids) {
		dropLoadedTexts(c, ids);
		Map<MessageId, LinkPreview> previews = linkPreviewsMap.getValue();
		if (previews != null
				&& !java.util.Collections.disjoint(previews.keySet(), ids)) {
			Map<MessageId, LinkPreview> kept =
					new java.util.HashMap<>(previews);
			kept.keySet().removeAll(ids);
			linkPreviewsMap.setValue(kept);
		}
		Map<MessageId, Map<String, Integer>> reactions =
				reactionsMap.getValue();
		if (reactions != null
				&& !java.util.Collections.disjoint(reactions.keySet(), ids)) {
			Map<MessageId, Map<String, Integer>> kept =
					new java.util.HashMap<>(reactions);
			kept.keySet().removeAll(ids);
			reactionsMap.setValue(kept);
		}
	}

	private void evictConversation(ContactId c) {
		ConversationCache.getInstance().invalidate(c);
		synchronized (replyContextLock) {
			replyContextMap.clear();
			editedTexts.clear();
		}
		editedMessages.clear();
		linkPreviewsMap.postValue(new java.util.HashMap<>());
		reactionsMap.postValue(new java.util.HashMap<>());
		voiceAssembler.forgetContact(c);
		ImageViewHolder.clearVideoThumbCache();
		ImageViewHolder.forgetOpenedVideos();
	}

	boolean isDeleted(MessageId m) {
		return deletedMessages.contains(m);
	}

	@Nullable
	String getEditedText(MessageId m) {
		return editedTexts.get(m);
	}

	LiveData<Boolean> getEditAndDeleteSupported() {
		return editAndDeleteSupported;
	}

	LiveData<Boolean> getPinSupported() {
		return pinSupported;
	}

	LiveData<PinnedMessage> getPinnedMessage() {
		return pinnedMessage;
	}

	LiveEvent<Integer> getPinNotice() {
		return pinNotice;
	}

	private void loadPinnedMessage() {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				pinnedMessage.postValue(messagingManager.getPinnedMessage(c));
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	void pinMessage(MessageId id) {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				MessagingManager.PinResult r =
						messagingManager.pinMessage(c, id);
				if (r == MessagingManager.PinResult.PINNED_HERE_ONLY) {
					pinNotice.postEvent(R.string.pinned_here_only);
				} else if (r == MessagingManager.PinResult.NOT_PINNABLE) {
					pinNotice.postEvent(R.string.pin_not_possible);
				}
			} catch (DbException e) {
				handleException(e);
				pinNotice.postEvent(R.string.pin_failed);
			}
		});
	}

	void unpinMessage() {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				if (!messagingManager.unpinMessage(c)) {
					pinNotice.postEvent(R.string.unpinned_here_only);
				}
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	LiveEvent<Pair<MessageId, String>> getMessageEdited() {
		return messageEdited;
	}

	LiveEvent<Integer> getEditRefused() {
		return editRefused;
	}

	LiveEvent<Boolean> getDeletedHereOnly() {
		return deletedHereOnly;
	}

	void sendReaction(MessageId targetMessageId, String emoji) {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				if (!messagingManager.addLocalReaction(c, targetMessageId,
						emoji)) {
					reactionRemovedLocallyOnly.postEvent(true);
				}
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	LiveEvent<ReactionReceivedEvent> getReactionReceived() {
		return reactionReceived;
	}

	LiveData<Map<MessageId, Map<String, Integer>>> getReactionsMap() {
		return reactionsMap;
	}

	void loadReactions() {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				Map<MessageId, Map<String, Integer>> reactions =
						messagingManager.getReactions(c);
				androidExecutor.runOnUiThread(() ->
						reactionsMap.setValue(withoutDeleted(reactions)));
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	@UiThread
	private <V> Map<MessageId, V> withoutDeleted(Map<MessageId, V> loaded) {
		Map<MessageId, V> kept = new java.util.HashMap<>(loaded);
		kept.keySet().removeAll(deletedMessages);
		return kept;
	}

	void sendTypingIndicator(boolean isTyping) {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				messagingManager.sendTypingIndicator(c, isTyping);
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	LiveData<Boolean> isContactTyping() {
		return contactTyping;
	}

	void loadLinkPreviews() {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				Map<MessageId, LinkPreview> previews =
						messagingManager.getLinkPreviews(c);
				androidExecutor.runOnUiThread(() ->
						linkPreviewsMap.setValue(withoutDeleted(previews)));
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

	LiveData<Map<MessageId, LinkPreview>> getLinkPreviewsMap() {
		return linkPreviewsMap;
	}

	public static class IdentityKeys {
		public final byte[] localSigningPub;
		public final byte[] remoteSigningPub;
		@Nullable
		public final byte[] localMlDsaPub;
		@Nullable
		public final byte[] remoteMlDsaPub;

		public IdentityKeys(byte[] local, byte[] remote) {
			this(local, null, remote, null);
		}

		public IdentityKeys(byte[] local, @Nullable byte[] localMlDsa,
				byte[] remote, @Nullable byte[] remoteMlDsa) {
			this.localSigningPub = local;
			this.localMlDsaPub = localMlDsa;
			this.remoteSigningPub = remote;
			this.remoteMlDsaPub = remoteMlDsa;
		}
	}

	private final MutableLiveEvent<IdentityKeys> identityKeys =
			new MutableLiveEvent<>();

	public LiveEvent<IdentityKeys> getIdentityKeys() {
		return identityKeys;
	}

	public void loadIdentityKeys() {
		if (contactId == null) return;
		final ContactId c = contactId;
		runOnDbThread(() -> {
			try {
				byte[] local =
						identityManager.getLocalAuthor().getPublicKey()
								.getEncoded();
				byte[] localMlDsa = identityManager.getLocalMlDsaSigPublicKey();
				Contact contact = contactManager.getContact(c);
				byte[] remote = contact.getAuthor().getPublicKey().getEncoded();
				identityKeys.postEvent(new IdentityKeys(local, localMlDsa,
						remote, contact.getMlDsaSigPublicKey()));
			} catch (DbException e) {
				handleException(e);
			}
		});
	}

}
