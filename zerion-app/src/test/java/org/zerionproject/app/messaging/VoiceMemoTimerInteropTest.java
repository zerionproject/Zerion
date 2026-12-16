package org.zerionproject.app.messaging;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.autodelete.AutoDeleteManager;
import org.zerionproject.app.api.conversation.ConversationMessageHeader;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.PrivateMessage;
import org.zerionproject.app.api.messaging.PrivateMessageFactory;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.zerionproject.core.api.cleanup.CleanupHook;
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
import org.zerionproject.core.api.sync.validation.IncomingMessageHook;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.test.BrambleTestCase;
import org.zerionproject.core.test.TestDatabaseConfigModule;

import java.io.File;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;
import static org.zerionproject.app.messaging.MessageTypes.PRIVATE_MESSAGE;
import static org.zerionproject.app.messaging.MessagingConstants.BODY_SALT_LENGTH;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_AUTO_DELETE_TIMER;
import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_MSG_TYPE;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getSecretKey;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class VoiceMemoTimerInteropTest extends BrambleTestCase {

	private static final long HOUR = 60 * 60 * 1000L;
	private static final String MEMO = "0123456789abcdef";
	private static final String OTHER_MEMO = "fedcba9876543210";

	private final File testDir = getTestDirectory();

	private ContactGroupScanTestComponent device;
	private ClientHelper clientHelper;
	private DatabaseComponent db;
	private MessagingManager messagingManager;
	private AutoDeleteManager autoDeleteManager;
	private PrivateMessageFactory factory;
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
		autoDeleteManager = device.getAutoDeleteManager();
		factory = device.getPrivateMessageFactory();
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
	public void aNewSaltedVoiceMemoHasTheTextMessageShapeOlderPhonesRead()
			throws Exception {
		String memo = memo();
		long now = clock.currentTimeMillis();
		PrivateMessage pm = factory.createSaltedPrivateMessage(group.getId(),
				now, memo, Collections.emptyList(), HOUR, null);
		BdfList body = clientHelper.toList(pm.getMessage());
		assertEquals(6, body.size());
		assertEquals(PRIVATE_MESSAGE, body.getLong(0).intValue());
		assertEquals(memo, body.getString(1));
		assertEquals(0, body.getList(2).size());
		assertEquals(HOUR, body.getLong(3).longValue());
		assertNull(body.getOptionalRaw(4));
		assertEquals(BODY_SALT_LENGTH, body.getRaw(5).length);

		MessageId id = receive(pm.getMessage());

		assertEquals(memo, messagingManager.getMessageText(id));
		assertEquals(HOUR, header(id).getAutoDeleteTimer());
		assertEquals(HOUR, timer());
	}

	@Test
	public void aNewUnsaltedFirstPartCarriesTheTimer() throws Exception {
		String first = part(MEMO, 0);
		PrivateMessage pm = factory.createPrivateMessage(group.getId(),
				clock.currentTimeMillis(), first, Collections.emptyList(),
				HOUR, null);
		BdfList body = clientHelper.toList(pm.getMessage());
		assertEquals(4, body.size());
		assertEquals(HOUR, body.getLong(3).longValue());

		MessageId id = receive(pm.getMessage());

		assertEquals(first, messagingManager.getMessageText(id));
		assertEquals(HOUR, header(id).getAutoDeleteTimer());
		assertEquals(HOUR, timer());
		assertTrue(cleanupStarts(id));
	}

	@Test
	public void anOldVoiceMemoWithoutTimerIsKeptAndLeavesTheSettingAlone()
			throws Exception {
		setTimer(HOUR);
		String memo = memo();
		MessageId id = receive(legacy(memo));

		assertEquals(HOUR, timer());
		assertEquals(memo, messagingManager.getMessageText(id));
		assertEquals(NO_AUTO_DELETE_TIMER, header(id).getAutoDeleteTimer());
		BdfDictionary meta = clientHelper.getMessageMetadataAsDictionary(id);
		assertNull(meta.getOptionalInt(MSG_KEY_MSG_TYPE));
		assertFalse(meta.containsKey(MSG_KEY_AUTO_DELETE_TIMER));
		assertFalse(cleanupStarts(id));
	}

	@Test
	public void anOldTextWithoutTimerIsKeptAsTheSenderKeepsIt()
			throws Exception {
		setTimer(HOUR);
		MessageId id = receive(legacy("sent before the versions were known"));

		assertEquals(HOUR, timer());
		assertEquals(NO_AUTO_DELETE_TIMER, header(id).getAutoDeleteTimer());
		assertFalse(cleanupStarts(id));
	}

	@Test
	public void anOldVoiceMemoInAChatWithoutTimerStaysWithoutTimer()
			throws Exception {
		MessageId id = receive(legacy(memo()));

		assertEquals(NO_AUTO_DELETE_TIMER, timer());
		assertEquals(NO_AUTO_DELETE_TIMER, header(id).getAutoDeleteTimer());
		assertFalse(cleanupStarts(id));
	}

	@Test
	public void aTypedMessageWithoutTimerStillTurnsTheSettingOff()
			throws Exception {
		setTimer(HOUR);
		PrivateMessage pm = factory.createSaltedPrivateMessage(group.getId(),
				clock.currentTimeMillis(), memo(), Collections.emptyList(),
				NO_AUTO_DELETE_TIMER, null);

		receive(pm.getMessage());

		assertEquals(NO_AUTO_DELETE_TIMER, timer());
	}

	@Test
	public void laterPartsNeverChangeTheSettingNorExpireAlone()
			throws Exception {
		setTimer(HOUR);
		MessageId noTimer = receive(typed(part(MEMO, 1),
				NO_AUTO_DELETE_TIMER));
		MessageId otherTimer = receive(typed(part(MEMO, 2), 2 * HOUR));
		MessageId old = receive(legacy(part(MEMO, 3)));

		assertEquals(HOUR, timer());
		assertFalse(cleanupStarts(noTimer));
		assertFalse(cleanupStarts(otherTimer));
		assertFalse(cleanupStarts(old));
	}

	@Test
	public void aMemoExpiresAsAWholeByItsFirstPart() throws Exception {
		MessageId first = receive(typed(part(MEMO, 0), HOUR));
		MessageId second = receive(typed(part(MEMO, 1), 2 * HOUR));
		MessageId third = receive(typed(part(MEMO, 2),
				NO_AUTO_DELETE_TIMER));
		MessageId fourth = receive(legacy(part(MEMO, 3)));
		MessageId otherMemo = receive(typed(part(OTHER_MEMO, 1), HOUR));
		MessageId text = receive(typed("still here", HOUR));

		CleanupHook hook = (CleanupHook) messagingManager;
		db.transaction(false, txn -> hook.deleteMessages(txn, group.getId(),
				Collections.singletonList(first)));

		Set<MessageId> left = shownIds();
		assertFalse(left.contains(first));
		assertFalse(left.contains(second));
		assertFalse(left.contains(third));
		assertFalse(left.contains(fourth));
		assertTrue(left.contains(otherMemo));
		assertTrue(left.contains(text));
	}

	@Test
	public void deletingTheFirstPartByHandTakesTheWholeMemo()
			throws Exception {
		MessageId first = receive(typed(part(MEMO, 0), HOUR));
		MessageId second = receive(typed(part(MEMO, 1), HOUR));
		MessageId otherMemo = receive(typed(part(OTHER_MEMO, 0), HOUR));

		device.getConversationManager().deleteMessages(contact,
				Collections.singleton(first));

		Set<MessageId> left = shownIds();
		assertFalse(left.contains(first));
		assertFalse(left.contains(second));
		assertTrue(left.contains(otherMemo));
	}

	@Test
	public void aPartArrivingAfterItsMemoIsGoneIsRemovedSoon()
			throws Exception {
		MessageId first = receive(typed(part(MEMO, 0), HOUR));
		CleanupHook hook = (CleanupHook) messagingManager;
		db.transaction(false, txn -> hook.deleteMessages(txn, group.getId(),
				Collections.singletonList(first)));

		long before = clock.currentTimeMillis();
		MessageId late = receive(typed(part(MEMO, 1), HOUR));

		long deadline = db.transactionWithResult(true, txn ->
				db.getNextCleanupDeadline(txn));
		assertTrue(!shownIds().contains(late)
				|| (deadline != DatabaseComponent.NO_CLEANUP_DEADLINE
				&& deadline <= before + 60_000L));
	}

	@Test
	public void ownLaterPartsFollowTheirFirstPartAndOnlyThatDirection()
			throws Exception {
		long now = clock.currentTimeMillis();
		PrivateMessage first = factory.createSaltedPrivateMessage(
				group.getId(), now, part(MEMO, 0), Collections.emptyList(),
				HOUR, null);
		PrivateMessage second = factory.createSaltedPrivateMessage(
				group.getId(), now + 1, part(MEMO, 1),
				Collections.emptyList(), HOUR, null);
		messagingManager.addLocalMessage(first);
		messagingManager.addLocalMessage(second);
		MessageId received = receive(typed(part(MEMO, 1), HOUR));
		MessageId firstId = first.getMessage().getId();
		MessageId secondId = second.getMessage().getId();

		assertTrue(cleanupStarts(firstId));
		assertFalse(cleanupStarts(secondId));

		CleanupHook hook = (CleanupHook) messagingManager;
		db.transaction(false, txn -> hook.deleteMessages(txn, group.getId(),
				Collections.singletonList(firstId)));

		Set<MessageId> left = shownIds();
		assertFalse(left.contains(secondId));
		assertTrue(left.contains(received));
	}

	private Message legacy(String text) throws Exception {
		return clientHelper.createMessage(group.getId(),
				clock.currentTimeMillis(),
				clientHelper.toByteArray(BdfList.of(text)));
	}

	private Message typed(String text, long timer) throws Exception {
		return factory.createSaltedPrivateMessage(group.getId(),
				clock.currentTimeMillis(), text, Collections.emptyList(),
				timer, null).getMessage();
	}

	private boolean cleanupStarts(MessageId id) throws Exception {
		return db.transactionWithResult(false, txn ->
				db.startCleanupTimer(txn, id))
				!= DatabaseComponent.TIMER_NOT_STARTED;
	}

	private Set<MessageId> shownIds() throws Exception {
		Set<MessageId> ids = new HashSet<>();
		for (ConversationMessageHeader h : db.transactionWithResult(true,
				txn -> messagingManager.getMessageHeaders(txn, contact))) {
			ids.add(h.getId());
		}
		return ids;
	}

	private static String memo() {
		return "[VOICE:1200:" + payload() + "]";
	}

	private static String part(String memoId, int seq) {
		return "[VMP:1:" + memoId + ":" + seq + ":4:1200:" + payload() + "]";
	}

	private static String payload() {
		byte[] b = new byte[24];
		b[0] = VoiceMemoFormatCheck.CURRENT_FORMAT_VERSION;
		for (int i = 1; i < b.length; i++) b[i] = (byte) i;
		return Base64.getEncoder().encodeToString(b);
	}

	private void setTimer(long timer) throws Exception {
		db.transaction(false, txn -> {
			autoDeleteManager.setAutoDeleteTimer(txn, contact, timer);
			autoDeleteManager.getAutoDeleteTimer(txn, contact,
					clock.currentTimeMillis() - 60_000L);
		});
	}

	private long timer() throws Exception {
		return db.transactionWithResult(true, txn ->
				autoDeleteManager.getAutoDeleteTimer(txn, contact));
	}

	private PrivateMessageHeader header(MessageId id) throws Exception {
		Collection<ConversationMessageHeader> headers =
				db.transactionWithResult(true, txn ->
						messagingManager.getMessageHeaders(txn, contact));
		PrivateMessageHeader found = null;
		for (ConversationMessageHeader h : headers) {
			if (h.getId().equals(id)) found = (PrivateMessageHeader) h;
		}
		assertNotNull(found);
		return found;
	}

	private MessageId receive(Message m) throws Exception {
		Message arrived = clientHelper.createMessage(group.getId(),
				m.getTimestamp(), m.getBody());
		BdfDictionary meta = validator.validateToBdf(arrived, group)
				.getDictionary();
		IncomingMessageHook hook = (IncomingMessageHook) messagingManager;
		db.transaction(false, txn -> {
			clientHelper.addLocalMessage(txn, arrived, meta, false, false);
			hook.incomingMessage(txn, arrived, db.getMessageMetadata(txn,
					arrived.getId()));
		});
		return arrived.getId();
	}
}
