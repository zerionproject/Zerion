package com.professor.zerion.android.conversation.voice;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.event.ContactRemovedEvent;
import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.TransactionManager;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.UserMessageMarker;
import org.zerionproject.core.api.sync.event.MessagesSentEvent;
import org.zerionproject.app.api.autodelete.AutoDeleteManager;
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
	private final AutoDeleteManager autoDeleteManager;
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
		private int nextIndex;

		private PendingMemo(ContactId contactId, GroupId groupId,
				List<String> laterParts) {
			this.contactId = contactId;
			this.groupId = groupId;
			this.laterParts = laterParts;
		}
	}

	@Inject
	VoiceMessageSendManager(EventBus eventBus,
			@DatabaseExecutor Executor dbExecutor,
			TransactionManager db,
			MessagingManager messagingManager,
			AutoDeleteManager autoDeleteManager,
			PrivateMessageFactory privateMessageFactory,
			ConversationManager conversationManager,
			VoiceChunkAssembler assembler,
			UserMessageMarker userMessages) {
		this.userMessages = userMessages;
		this.dbExecutor = dbExecutor;
		this.db = db;
		this.messagingManager = messagingManager;
		this.autoDeleteManager = autoDeleteManager;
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
			List<String> laterParts, MessageId afterPartId) {
		if (laterParts.isEmpty()) return;
		synchronized (lock) {
			while (memos.size() >= MAX_PENDING_MEMOS) {
				java.util.Iterator<String> it = memos.keySet().iterator();
				if (!it.hasNext()) break;
				String oldest = it.next();
				it.remove();
				inFlight.values().remove(oldest);
			}
			memos.put(memoId, new PendingMemo(contactId, groupId, laterParts));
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
				memo.nextIndex++;
				last = memo.nextIndex >= memo.laterParts.size();
			}
			try {
				db.transactionWithResult(false, txn -> {
					long timestamp = conversationManager
						.getTimestampForOutgoingMessage(txn, contactId);
					PrivateMessage pm;
					try {
						pm = OutgoingTextMessages.create(txn,
							messagingManager, autoDeleteManager,
							privateMessageFactory, contactId, groupId,
							timestamp, partText);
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
				if (last) {
					synchronized (lock) {
						memos.remove(memoId);
					}
				}
			} catch (DbException ex) {
				synchronized (lock) {
					memos.remove(memoId);
				}
			}
		});
	}
}
