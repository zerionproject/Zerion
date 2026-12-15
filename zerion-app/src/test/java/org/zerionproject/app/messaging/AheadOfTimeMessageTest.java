package org.zerionproject.app.messaging;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.conversation.ConversationMessageHeader;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.zerionproject.core.api.client.ClientHelper;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.data.BdfDictionary;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.identity.Identity;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.InvalidMessageException;
import org.zerionproject.core.api.sync.validation.IncomingMessageHook;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.test.BrambleTestCase;
import org.zerionproject.core.test.TestDatabaseConfigModule;

import java.io.File;
import java.util.Collection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.app.api.messaging.SenderTime.MAX_AHEAD_MS;
import static org.zerionproject.app.messaging.MessageTypes.LINK_PREVIEW_MESSAGE;
import static org.zerionproject.app.messaging.MessageTypes.PRIVATE_MESSAGE;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_RECEIVED_AHEAD;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getSecretKey;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class AheadOfTimeMessageTest extends BrambleTestCase {

	private static final long HOUR = 60 * 60 * 1000L;

	private final File testDir = getTestDirectory();

	private ContactGroupScanTestComponent device;
	private ClientHelper clientHelper;
	private DatabaseComponent db;
	private MessagingManager messagingManager;
	private ConversationManager conversationManager;
	private PrivateMessageValidator validator;
	private Clock clock;
	private ContactId contact;
	private Group group;

	@Before
	public void setUp() throws Exception {
		File dir = new File(testDir, "device");
		assertTrue(dir.mkdirs());
		device = DaggerContactGroupScanTestComponent.builder()
				.testDatabaseConfigModule(new TestDatabaseConfigModule(dir))
				.build();
		ContactGroupScanTestComponent.Helper.injectEagerSingletons(device);
		IdentityManager identityManager = device.getIdentityManager();
		Identity local = identityManager.createIdentity("Device");
		identityManager.registerIdentity(local);
		LifecycleManager lifecycleManager = device.getLifecycleManager();
		lifecycleManager.startServices(getSecretKey());
		lifecycleManager.waitForStartup();
		ContactManager contactManager = device.getContactManager();
		contact = contactManager.addContact(
				identityManager.createIdentity("Contact").getLocalAuthor(),
				local.getId(), getSecretKey(), System.currentTimeMillis(),
				true, true, true);
		clientHelper = device.getClientHelper();
		db = device.getDatabaseComponent();
		messagingManager = device.getMessagingManager();
		conversationManager = device.getConversationManager();
		validator = device.getPrivateMessageValidator();
		clock = device.getClock();
		group = messagingManager.getContactGroup(
				contactManager.getContact(contact));
	}

	@After
	public void tearDown() throws Exception {
		LifecycleManager lifecycleManager = device.getLifecycleManager();
		lifecycleManager.stopServices();
		lifecycleManager.waitForShutdown();
		deleteTestDirectory(testDir);
	}

	@Test
	public void aMessageDatedAheadIsShownFromItsArrival() throws Exception {
		long before = clock.currentTimeMillis();
		MessageId ahead = deliver(BdfList.of(PRIVATE_MESSAGE, "hi",
				new BdfList()), before + 20 * HOUR);
		long after = clock.currentTimeMillis();

		long shown = shownTime(ahead);
		assertTrue(shown >= before + MAX_AHEAD_MS);
		assertTrue(shown <= after + MAX_AHEAD_MS);
		BdfDictionary meta = clientHelper.getMessageMetadataAsDictionary(ahead);
		assertTrue(meta.containsKey(MSG_KEY_RECEIVED_AHEAD));

		long latest = conversationManager.getGroupCount(contact)
				.getLatestMsgTime();
		assertTrue(latest <= after + MAX_AHEAD_MS);
	}

	@Test
	public void aLinkPreviewDatedAheadIsShownFromItsArrival()
			throws Exception {
		long before = clock.currentTimeMillis();
		MessageId ahead = deliver(BdfList.of(LINK_PREVIEW_MESSAGE, null,
				"https://example.org/", "A page", null), before + 3 * HOUR);
		long after = clock.currentTimeMillis();
		long shown = shownTime(ahead);
		assertTrue(shown >= before + MAX_AHEAD_MS);
		assertTrue(shown <= after + MAX_AHEAD_MS);
	}

	@Test
	public void ordinaryAndEarlierTimesAreKeptAndNothingExtraIsStored()
			throws Exception {
		long now = clock.currentTimeMillis();
		MessageId past = deliver(BdfList.of(PRIVATE_MESSAGE, "old",
				new BdfList()), now - 30 * 24 * HOUR);
		MessageId slightlyAhead = deliver(BdfList.of(PRIVATE_MESSAGE, "now",
				new BdfList()), now + 60_000L);

		assertEquals(now - 30 * 24 * HOUR, shownTime(past));
		assertEquals(now + 60_000L, shownTime(slightlyAhead));
		assertFalse(clientHelper.getMessageMetadataAsDictionary(past)
				.containsKey(MSG_KEY_RECEIVED_AHEAD));
		assertFalse(clientHelper.getMessageMetadataAsDictionary(slightlyAhead)
				.containsKey(MSG_KEY_RECEIVED_AHEAD));
	}

	@Test
	public void aReplyIsDatedAfterTheContactsLatestMessageWhileTheListKeepsArrivalTime()
			throws Exception {
		long before = clock.currentTimeMillis();
		long sent = before + 23 * HOUR;
		deliver(BdfList.of(PRIVATE_MESSAGE, "from tomorrow", new BdfList()),
				sent);
		long reply = db.transactionWithResult(true, txn ->
				conversationManager.getTimestampForOutgoingMessage(txn,
						contact));
		long after = clock.currentTimeMillis();
		assertTrue(reply > sent);
		assertTrue(conversationManager.getGroupCount(contact)
				.getLatestMsgTime() <= after + MAX_AHEAD_MS);
	}

	@Test
	public void callTextsFromAContactAreRefusedAndNotCounted()
			throws Exception {
		long now = clock.currentTimeMillis();
		String[] hidden = {"VOICE_CALL:CALL_END:abc:3600000",
				"\0ZSIG\1\0{}"};
		for (String text : hidden) {
			Message m = clientHelper.createMessage(group.getId(), now,
					clientHelper.toByteArray(BdfList.of(PRIVATE_MESSAGE, text,
							new BdfList())));
			try {
				validator.validateToBdf(m, group);
				fail();
			} catch (InvalidMessageException expected) {
			}
			Message legacy = clientHelper.createMessage(group.getId(), now,
					clientHelper.toByteArray(BdfList.of(text)));
			try {
				validator.validateToBdf(legacy, group);
				fail();
			} catch (InvalidMessageException expected) {
			}
			db.transaction(false, txn -> messagingManager.receiveMeshMessage(
					txn, contact, text, now, new byte[16], null));
		}
		assertEquals(0, conversationManager.getGroupCount(contact)
				.getMsgCount());
		assertEquals(0, conversationManager.getGroupCount(contact)
				.getUnreadCount());
		deliver(BdfList.of(PRIVATE_MESSAGE, "VOICE_CALLS: shown",
				new BdfList()), now);
		assertEquals(1, conversationManager.getGroupCount(contact)
				.getUnreadCount());
	}

	@Test
	public void repliesStillFollowAMessageFromASlightlyFastClock()
			throws Exception {
		long now = clock.currentTimeMillis();
		deliver(BdfList.of(PRIVATE_MESSAGE, "hi", new BdfList()),
				now + 60_000L);
		long reply = db.transactionWithResult(true, txn ->
				conversationManager.getTimestampForOutgoingMessage(txn,
						contact));
		assertTrue(reply > now + 60_000L);
	}

	private long shownTime(MessageId id) throws Exception {
		Collection<ConversationMessageHeader> headers =
				db.transactionWithResult(true, txn ->
						messagingManager.getMessageHeaders(txn, contact));
		PrivateMessageHeader found = null;
		for (ConversationMessageHeader h : headers) {
			if (h.getId().equals(id)) found = (PrivateMessageHeader) h;
		}
		assertNotNull(found);
		return found.getTimestamp();
	}

	private MessageId deliver(BdfList body, long timestamp) throws Exception {
		Message m = clientHelper.createMessage(group.getId(), timestamp,
				clientHelper.toByteArray(body));
		BdfDictionary meta = validator.validateToBdf(m, group)
				.getDictionary();
		IncomingMessageHook hook = (IncomingMessageHook) messagingManager;
		db.transaction(false, txn -> {
			clientHelper.addLocalMessage(txn, m, meta, false, false);
			hook.incomingMessage(txn, m, db.getMessageMetadata(txn,
					m.getId()));
		});
		return m.getId();
	}
}
