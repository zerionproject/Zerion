package com.professor.zerion.android.conversation.voice;

import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.autodelete.event.ConversationMessagesDeletedEvent;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.PrivateMessage;
import org.zerionproject.app.api.messaging.PrivateMessageFactory;
import org.zerionproject.app.api.messaging.PrivateMessageFormat;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.db.NullableDbCallable;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.db.TransactionManager;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.UserMessageMarker;
import org.zerionproject.core.api.sync.event.MessagesSentEvent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class VoiceMemoLaterPartTest {

	private static final long HOUR = 60L * 60L * 1000L;

	private final ContactId contact = new ContactId(7);
	private final GroupId group = new GroupId(id(1));
	private final Transaction txn = new Transaction(null, false);
	private final TransactionManager db = mock(TransactionManager.class);
	private final MessagingManager messaging = mock(MessagingManager.class);
	private final PrivateMessageFactory factory =
			mock(PrivateMessageFactory.class);
	private final ConversationManager conversations =
			mock(ConversationManager.class);
	private final List<String> steps = new ArrayList<>();
	private final List<PrivateMessage> stored = new ArrayList<>();
	private byte nextId = 10;

	@Before
	public void setUp() throws Exception {
		doAnswer(inv -> ((NullableDbCallable<?, ?>) inv.getArgument(1))
				.call(txn))
				.when(db).transactionWithNullableResult(anyBoolean(), any());
		when(messaging.getMessageText(eq(txn), any())).thenReturn("first");
		when(conversations.getTimestampForOutgoingMessage(txn, contact))
				.thenReturn(1_000L);
		when(messaging.getContactMessageFormat(txn, contact))
				.thenReturn(PrivateMessageFormat.TEXT_IMAGES_SALTED);
		when(factory.createSaltedPrivateMessage(any(), anyLong(),
				anyString(), any(), anyLong(), any())).thenAnswer(inv ->
				new PrivateMessage(new Message(new MessageId(id(nextId++)),
						inv.getArgument(0), inv.getArgument(1),
						((String) inv.getArgument(2))
								.getBytes(StandardCharsets.UTF_8)),
						true, Collections.emptyList(), inv.getArgument(4),
						null));
		doAnswer(inv -> {
			PrivateMessage pm = inv.getArgument(1);
			stored.add(pm);
			steps.add("stored " + new String(pm.getMessage().getBody(),
					StandardCharsets.UTF_8));
			return null;
		}).when(messaging).addLocalMessage(eq(txn), any());
	}

	@Test
	public void eachLaterPartIsStoredAndThenNotedAsALaterPart() {
		VoiceMessageSendManager manager = manager();
		MessageId first = new MessageId(id(2));
		manager.register(contact, group, "0011223344556677",
				Arrays.asList("part one", "part two"), first, HOUR);

		manager.eventOccurred(new MessagesSentEvent(contact,
				Collections.singletonList(first), 10L));

		assertEquals(Arrays.asList("stored part one", "later part"), steps);
		steps.clear();
		manager.eventOccurred(new MessagesSentEvent(contact,
				Collections.singletonList(stored.get(0).getMessage().getId()),
				10L));

		assertEquals(Arrays.asList("stored part two", "later part"), steps);
		assertEquals(2, stored.size());
	}

	@Test
	public void laterPartsCarryTheTimerCapturedWhenTheMemoStarted()
			throws Exception {
		VoiceMessageSendManager manager = manager();
		MessageId first = new MessageId(id(2));
		manager.register(contact, group, "0011223344556677",
				Arrays.asList("part one", "part two"), first, HOUR);

		manager.eventOccurred(new MessagesSentEvent(contact,
				Collections.singletonList(first), 10L));
		manager.eventOccurred(new MessagesSentEvent(contact,
				Collections.singletonList(stored.get(0).getMessage().getId()),
				10L));

		assertEquals(2, stored.size());
		for (PrivateMessage pm : stored) {
			assertEquals(HOUR, pm.getAutoDeleteTimer());
		}
		verify(factory).createSaltedPrivateMessage(eq(group), eq(1_000L),
				eq("part two"), eq(Collections.emptyList()), eq(HOUR),
				eq(null));
		verify(factory, never()).createLegacyPrivateMessage(any(), anyLong(),
				anyString());
	}

	@Test
	public void noFurtherPartIsSentOnceTheFirstPartIsGone() throws Exception {
		VoiceMessageSendManager manager = manager();
		MessageId first = new MessageId(id(2));
		when(messaging.getMessageText(txn, first)).thenReturn(null);
		manager.register(contact, group, "0011223344556677",
				Arrays.asList("part one", "part two"), first, HOUR);

		manager.eventOccurred(new MessagesSentEvent(contact,
				Collections.singletonList(first), 10L));

		assertEquals(Collections.emptyList(), stored);
		verify(messaging, never()).addLocalMessage(eq(txn), any());
	}

	@Test
	public void deletingTheFirstPartStopsTheRestOfTheMemo() {
		VoiceMessageSendManager manager = manager();
		MessageId first = new MessageId(id(2));
		manager.register(contact, group, "0011223344556677",
				Arrays.asList("part one", "part two"), first, HOUR);
		manager.eventOccurred(new MessagesSentEvent(contact,
				Collections.singletonList(first), 10L));
		assertEquals(1, stored.size());

		manager.eventOccurred(new ConversationMessagesDeletedEvent(contact,
				Collections.singletonList(first)));
		manager.eventOccurred(new MessagesSentEvent(contact,
				Collections.singletonList(stored.get(0).getMessage().getId()),
				10L));

		assertEquals(1, stored.size());
	}

	@Test
	public void aMessageThatIsNoPartOfAMemoIsNotNoted() {
		VoiceMessageSendManager manager = manager();

		manager.eventOccurred(new MessagesSentEvent(contact,
				Collections.singletonList(new MessageId(id(3))), 10L));

		assertEquals(Collections.emptyList(), steps);
	}

	private VoiceMessageSendManager manager() {
		UserMessageMarker marker = new UserMessageMarker() {
			@Override
			public void noteUserMessage(MessageId id) {
				steps.add("marked");
			}

			@Override
			public void noteLaterPart(MessageId id) {
				assertEquals(stored.get(stored.size() - 1).getMessage()
						.getId(), id);
				steps.add("later part");
			}
		};
		return new VoiceMessageSendManager(mock(EventBus.class),
				Runnable::run, db, messaging, factory,
				conversations, new VoiceChunkAssembler(), marker);
	}

	private static byte[] id(int fill) {
		byte[] b = new byte[32];
		Arrays.fill(b, (byte) fill);
		return b;
	}
}
