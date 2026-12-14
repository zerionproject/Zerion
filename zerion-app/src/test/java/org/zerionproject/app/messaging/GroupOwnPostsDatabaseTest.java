package org.zerionproject.app.messaging;

import org.briarproject.nullsafety.NotNullByDefault;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.grouptr.GroupTrBody;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrPost;
import org.zerionproject.app.api.grouptr.GroupTrSendResult;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.core.api.client.ClientHelper;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.data.BdfDictionary;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.sync.ClientId;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.system.TimeTravelModule;
import org.zerionproject.core.test.BrambleTestCase;
import org.zerionproject.core.test.TestDatabaseConfigModule;
import org.zerionproject.core.test.TimeTravel;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static java.util.concurrent.TimeUnit.HOURS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getSecretKey;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

@NotNullByDefault
public class GroupOwnPostsDatabaseTest extends BrambleTestCase {

	private static final String PASSWORD = "a long test password";

	private final File testDir = getTestDirectory();
	private final File dir = new File(testDir, "device");
	private final SecretKey key = getSecretKey();

	private ContactGroupScanTestComponent device;
	private DatabaseComponent db;
	private ClientHelper clientHelper;
	private MessagingManager messagingManager;
	private GroupTrManager groups;
	private ContactManager contactManager;
	private TimeTravel timeTravel;
	private EventBus eventBus;
	private ContactId alice;
	private Group aliceGroup;
	private GroupId keptStore;
	private long now;

	@Before
	public void setUp() throws Exception {
		assertTrue(dir.mkdirs());
		now = System.currentTimeMillis();
		IdentityManager identityManager = start();
		assertTrue(device.getAccountManager().createAccount("Device",
				PASSWORD.toCharArray()));
		LifecycleManager lifecycleManager = device.getLifecycleManager();
		lifecycleManager.startServices(key);
		lifecycleManager.waitForStartup();
		alice = device.getContactManager().addContact(
				identityManager.createIdentity("Alice").getLocalAuthor(),
				identityManager.getLocalAuthor().getId(), getSecretKey(), now,
				true, true, true);
		wire();
	}

	private IdentityManager start() throws Exception {
		device = DaggerContactGroupScanTestComponent.builder()
				.testDatabaseConfigModule(new TestDatabaseConfigModule(dir))
				.timeTravelModule(new TimeTravelModule(true))
				.build();
		ContactGroupScanTestComponent.Helper.injectEagerSingletons(device);
		groups = device.getGroupTrManager();
		timeTravel = device.getTimeTravel();
		timeTravel.setCurrentTimeMillis(now);
		return device.getIdentityManager();
	}

	private void wire() throws Exception {
		db = device.getDatabaseComponent();
		clientHelper = device.getClientHelper();
		messagingManager = device.getMessagingManager();
		contactManager = device.getContactManager();
		eventBus = device.getEventBus();
		aliceGroup = messagingManager.getContactGroup(
				contactManager.getContact(alice));
		keptStore = device.getContactGroupFactory().createLocalGroup(
				new ClientId("org.zerionproject.grouptr"), 0).getId();
	}

	private void restart() throws Exception {
		stop();
		start();
		device.getAccountManager().signIn(PASSWORD.toCharArray());
		LifecycleManager lifecycleManager = device.getLifecycleManager();
		lifecycleManager.startServices(key);
		lifecycleManager.waitForStartup();
		db = device.getDatabaseComponent();
		clientHelper = device.getClientHelper();
		messagingManager = device.getMessagingManager();
		contactManager = device.getContactManager();
		eventBus = device.getEventBus();
	}

	private void stop() throws Exception {
		LifecycleManager lifecycleManager = device.getLifecycleManager();
		lifecycleManager.stopServices();
		lifecycleManager.waitForShutdown();
	}

	@After
	public void tearDown() throws Exception {
		stop();
		deleteTestDirectory(testDir);
	}

	@Test
	public void removingAContactHandsItsConversationOnBeforeRemovingIt()
			throws Exception {
		List<GroupId> handed = new ArrayList<>();
		List<Boolean> stillThere = new ArrayList<>();
		messagingManager.setConversationRemoval((txn, c, conversation) -> {
			assertEquals(alice, c.getId());
			handed.add(conversation);
			stillThere.add(db.containsGroup(txn, conversation));
		});

		contactManager.removeContact(alice);

		assertEquals(1, handed.size());
		assertEquals(aliceGroup.getId(), handed.get(0));
		assertTrue("the conversation is handed on before it is removed",
				stillThere.get(0));
		assertFalse(db.transactionWithResult(true,
				txn -> db.containsGroup(txn, aliceGroup.getId())));
	}

	@Test
	public void aPostInAGroupOfOneSurvivesARestartOfTheApp()
			throws Exception {
		GroupTrState g = groups.createGroup("alone");
		GroupTrSendResult sent = groups.sendGroupPostReporting(g.getGroupId(),
				GroupTrBody.encodeText("kept"), 0L);
		assertTrue(holdsKeptStore());

		restart();

		List<GroupTrPost> shown = groups.getRecentPosts(g.getGroupId());
		assertEquals(1, shown.size());
		assertArrayEquals(sent.getPostId(), shown.get(0).getPostId());
		assertEquals("kept", GroupTrBody.parse(shown.get(0).getBody()).text);
	}

	@Test
	public void theGroupClientKeepsAnOwnPostWhenItsContactIsRemoved()
			throws Exception {
		GroupTrState g = groups.createGroup("alone");
		byte[] body = GroupTrBody.encodeText("held for alice");
		storeOwnCopyFor(aliceGroup, g, body);
		assertFalse(holdsKeptStore());

		contactManager.removeContact(alice);

		assertTrue(holdsKeptStore());
		restart();
		List<GroupTrPost> shown = groups.getRecentPosts(g.getGroupId());
		assertEquals(1, shown.size());
		assertArrayEquals(body, shown.get(0).getBody());
	}

	@Test
	public void theStoreIsRemovedWhenTheGroupIsDissolved() throws Exception {
		GroupTrState g = groups.createGroup("alone");
		groups.sendGroupPostReporting(g.getGroupId(),
				GroupTrBody.encodeText("kept"), 0L);
		assertTrue(holdsKeptStore());

		groups.dissolveGroup(g.getGroupId());

		assertFalse(holdsKeptStore());
	}

	@Test
	public void theStoreIsRemovedWhenTheTimerCleansUpItsLastCopy()
			throws Exception {
		GroupTrState g = groups.createGroup("alone");
		groups.sendGroupPostReporting(g.getGroupId(),
				GroupTrBody.encodeText("short lived"), HOURS.toMillis(1));
		assertTrue(holdsKeptStore());

		passTime(HOURS.toMillis(2));

		assertFalse(holdsKeptStore());
		assertTrue(groups.getRecentPosts(g.getGroupId()).isEmpty());
	}

	private void storeOwnCopyFor(Group conversation, GroupTrState g,
			byte[] body) throws Exception {
		byte[] sender = g.getCreatorPubKey();
		byte[] sig = new byte[16];
		long timestamp = now;
		BdfList record = BdfList.of(32L, g.getGroupId(), g.getEpoch(), sender,
				"Device", body, sig);
		BdfDictionary meta = new BdfDictionary();
		meta.put("messageType", 32L);
		meta.put("groupId", g.getGroupId());
		meta.put("groupEpoch", g.getEpoch());
		meta.put("groupSenderPubKey", sender);
		meta.put("groupSenderName", "Device");
		meta.put(MessagingManager.MSG_KEY_GROUP_BODY_HASH,
				device.getCryptoComponent().hash(
						MessagingManager.GROUP_POST_BODY_HASH_LABEL, body));
		meta.put(MessagingManager.MSG_KEY_GROUP_BODY_LENGTH,
				(long) body.length);
		meta.put(MessagingManager.MSG_KEY_GROUP_POST_STATE,
				(long) MessagingManager.GROUP_POST_STATE_ACCEPTED);
		meta.put("timestamp", timestamp);
		meta.put("autoDeleteTimer", 0L);
		meta.put("groupRecordSig", sig);
		Message m = clientHelper.createMessage(conversation.getId(), timestamp,
				clientHelper.toByteArray(record));
		db.transaction(false, txn ->
				clientHelper.addLocalMessage(txn, m, meta, true, false));
	}

	private boolean holdsKeptStore() throws Exception {
		return db.transactionWithResult(true,
				txn -> db.containsGroup(txn, keptStore));
	}

	private void passTime(long millis) throws Exception {
		waitForEvents();
		now += millis;
		timeTravel.setCurrentTimeMillis(now);
		waitForEvents();
	}

	private void waitForEvents() throws Exception {
		CountDownLatch delivered = new CountDownLatch(1);
		Event barrier = new Event() {
		};
		EventListener listener = e -> {
			if (e == barrier) delivered.countDown();
		};
		eventBus.addListener(listener);
		eventBus.broadcast(barrier);
		assertTrue(delivered.await(10, SECONDS));
		eventBus.removeListener(listener);
	}
}
