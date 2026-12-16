package com.professor.zerion.android.conversation.voice;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.event.ContactRemovedEvent;
import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.NoSuchMessageException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.db.TransactionManager;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.UserMessageMarker;
import org.zerionproject.core.api.sync.event.MessagesSentEvent;
import org.zerionproject.app.api.autodelete.event.ConversationMessagesDeletedEvent;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.PrivateMessage;
import org.zerionproject.app.api.messaging.PrivateMessageFactory;
import org.briarproject.nullsafety.NotNullByDefault;

import com.professor.zerion.android.conversation.OutgoingTextMessages;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
@NotNullByDefault
public class VoiceMessageSendManager implements EventListener {

	private final Executor dbExecutor;
	private final TransactionManager db;
	private final MessagingManager messagingManager;
	private final PrivateMessageFactory privateMessageFactory;
	private final ConversationManager conversationManager;
	private final VoiceChunkAssembler assembler;
	private final UserMessageMarker userMessages;

	private static final int MAX_PENDING_MEMOS = 64;

	private final Object lock = new Object();
	private final Map<String, PendingMemo> memos = new LinkedHashMap<>();
	private final Map<MessageId, String> inFlight = new HashMap<>();

	private static class PendingMemo {
		private final ContactId contactId;
		private final GroupId groupId;
		private final List<String> laterParts;
		private final MessageId firstPart;
		private final long timer;
		private int nextIndex;

		private PendingMemo(ContactId contactId, GroupId groupId,
				List<String> laterParts, MessageId firstPart, long timer) {
			this.contactId = contactId;
			this.groupId = groupId;
			this.laterParts = laterParts;
			this.firstPart = firstPart;
			this.timer = timer;
		}
	}

	@Inject
	VoiceMessageSendManager(EventBus eventBus,
			@DatabaseExecutor Executor dbExecutor,
			TransactionManager db,
			MessagingManager messagingManager,
			PrivateMessageFactory privateMessageFactory,
			ConversationManager conversationManager,
			VoiceChunkAssembler assembler,
			UserMessageMarker userMessages) {
		this.userMessages = userMessages;
		this.dbExecutor = dbExecutor;
		this.db = db;
		this.messagingManager = messagingManager;
		this.privateMessageFactory = privateMessageFactory;
		this.conversationManager = conversationManager;
		this.assembler = assembler;
		eventBus.addListener(this);
	}

	public String newMemoId() {
		return VoiceMessageChunkFormat.newMemoId();
	}

	public List<String> split(ContactId contactId, String fullVoiceText,
			String memoId) {
		assembler.putComplete(contactId, memoId, fullVoiceText);
		return VoiceMessageChunkFormat.split(fullVoiceText, memoId);
	}

	public void register(ContactId contactId, GroupId groupId, String memoId,
			List<String> laterParts, MessageId afterPartId, long timer) {
		if (laterParts.isEmpty()) return;
		synchronized (lock) {
			while (memos.size() >= MAX_PENDING_MEMOS) {
				java.util.Iterator<String> it = memos.keySet().iterator();
				if (!it.hasNext()) break;
				String oldest = it.next();
				it.remove();
				inFlight.values().remove(oldest);
			}
			memos.put(memoId, new PendingMemo(contactId, groupId, laterParts,
					afterPartId, timer));
			inFlight.put(afterPartId, memoId);
		}
	}

	public void cancelMemo(String memoId) {
		synchronized (lock) {
			memos.remove(memoId);
			inFlight.values().remove(memoId);
		}
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof MessagesSentEvent) {
			MessagesSentEvent m = (MessagesSentEvent) e;
			for (MessageId id : m.getMessageIds()) {
				String memoId;
				synchronized (lock) {
					memoId = inFlight.remove(id);
				}
				if (memoId != null) sendNextPart(memoId);
			}
		} else if (e instanceof ConversationMessagesDeletedEvent) {
			java.util.Set<MessageId> gone = new java.util.HashSet<>(
					((ConversationMessagesDeletedEvent) e).getMessageIds());
			synchronized (lock) {
				java.util.Set<String> dropped = new java.util.HashSet<>();
				java.util.Iterator<Map.Entry<String, PendingMemo>> it =
						memos.entrySet().iterator();
				while (it.hasNext()) {
					Map.Entry<String, PendingMemo> entry = it.next();
					if (gone.contains(entry.getValue().firstPart)) {
						dropped.add(entry.getKey());
						it.remove();
					}
				}
				inFlight.values().removeAll(dropped);
			}
		} else if (e instanceof ContactRemovedEvent) {
			ContactId removed = ((ContactRemovedEvent) e).getContactId();
			synchronized (lock) {
				java.util.Set<String> dropped = new java.util.HashSet<>();
				java.util.Iterator<Map.Entry<String, PendingMemo>> it =
						memos.entrySet().iterator();
				while (it.hasNext()) {
					Map.Entry<String, PendingMemo> entry = it.next();
					if (entry.getValue().contactId.equals(removed)) {
						dropped.add(entry.getKey());
						it.remove();
					}
				}
				inFlight.values().removeAll(dropped);
			}
		}
	}

	private void sendNextPart(String memoId) {
		dbExecutor.execute(() -> {
			final String partText;
			final ContactId contactId;
			final GroupId groupId;
			final MessageId firstPart;
			final long timer;
			final boolean last;
			synchronized (lock) {
				PendingMemo memo = memos.get(memoId);
				if (memo == null) return;
				if (memo.nextIndex >= memo.laterParts.size()) {
					memos.remove(memoId);
					return;
				}
				partText = memo.laterParts.get(memo.nextIndex);
				contactId = memo.contactId;
				groupId = memo.groupId;
				firstPart = memo.firstPart;
				timer = memo.timer;
				memo.nextIndex++;
				last = memo.nextIndex >= memo.laterParts.size();
			}
			try {
				MessageId sent = db.transactionWithNullableResult(false, txn -> {
					if (!stillThere(txn, firstPart)) return null;
					long timestamp = conversationManager
						.getTimestampForOutgoingMessage(txn, contactId);
					PrivateMessage pm;
					try {
						pm = OutgoingTextMessages.createLaterPart(txn,
							messagingManager, privateMessageFactory,
							contactId, groupId, timestamp, partText, timer);
					} catch (FormatException fe) {
						throw new DbException(fe);
					}
					messagingManager.addLocalMessage(txn, pm);
					MessageId id = pm.getMessage().getId();
					userMessages.noteLaterPart(id);
					if (!last) {
						synchronized (lock) {
							inFlight.put(id, memoId);
						}
					}
					return id;
				});
				if (last || sent == null) {
					synchronized (lock) {
						memos.remove(memoId);
						inFlight.values().remove(memoId);
					}
				}
			} catch (DbException ex) {
				synchronized (lock) {
					memos.remove(memoId);
				}
			}
		});
	}

	private boolean stillThere(Transaction txn, MessageId firstPart)
			throws DbException {
		try {
			return messagingManager.getMessageText(txn, firstPart) != null;
		} catch (NoSuchMessageException e) {
			return false;
		}
	}
}
