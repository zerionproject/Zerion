package org.zerionproject.app.messaging;

import org.briarproject.nullsafety.NotNullByDefault;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.autodelete.AutoDeleteManager;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.conversation.ConversationMessageHeader;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.PrivateMessage;
import org.zerionproject.app.api.messaging.PrivateMessageFactory;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.db.NoSuchMessageException;
import org.zerionproject.core.api.identity.Author;
import org.zerionproject.core.api.identity.Identity;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.validation.MessageState;
import org.zerionproject.core.system.TimeTravelModule;
import org.zerionproject.core.test.BrambleTestCase;
import org.zerionproject.core.test.TestDatabaseConfigModule;

import java.io.File;

import javax.annotation.Nullable;

import static java.util.Collections.emptyList;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.MIN_AUTO_DELETE_TIMER_MS;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getSecretKey;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

@NotNullByDefault
public class ContactClockAheadTest extends BrambleTestCase {

	private static final long HOUR = 60 * 60 * 1000L;

	private final File testDir = getTestDirectory();
	private final long now = System.currentTimeMillis();

	private Device alice;
	private Device bob;

	@NotNullByDefault
	private static class Device {

		private final File dir;
		private ContactGroupScanTestComponent component;
		private DatabaseComponent db;
		private MessagingManager messagingManager;
		private ConversationManager conversationManager;
		private AutoDeleteManager autoDeleteManager;
		private PrivateMessageFactory factory;
		private ContactId contactId;
		private GroupId group;

		private Device(File dir) {
			this.dir = dir;
		}
	}

	@Before
	public void setUp() throws Exception {
		alice = build(new File(testDir, "alice"), now);
		bob = build(new File(testDir, "bob"), now + HOUR);
		Identity a = alice.component.getIdentityManager()
				.createIdentity("Alice");
		Identity b = bob.component.getIdentityManager().createIdentity("Bob");
		start(alice, a);
		start(bob, b);
		addContact(alice, b.getLocalAuthor(), a, true);
		addContact(bob, a.getLocalAuthor(), b, false);
		assertEquals(alice.group, bob.group);
	}

	@After
	public void tearDown() throws Exception {
		stop(alice);
		stop(bob);
		deleteTestDirectory(testDir);
	}

	@Test
	public void aTimerChangeIsNotUndoneByAContactWhoseClockIsAnHourFast()
			throws Exception {
		Message first = send(bob, "hello", null);
		deliver(alice, first);
		assertEquals(NO_AUTO_DELETE_TIMER, timer(alice));

		alice.db.transaction(false, txn -> alice.autoDeleteManager
				.setAutoDeleteTimer(txn, alice.contactId,
						MIN_AUTO_DELETE_TIMER_MS));
		Message change = send(alice, "short timer", null);
		assertTrue(change.getTimestamp() > first.getTimestamp());
		deliver(bob, change);
		assertEquals(MIN_AUTO_DELETE_TIMER_MS, timer(bob));

		Message answer = send(bob, "fine", null);
		deliver(alice, answer);
		assertEquals(MIN_AUTO_DELETE_TIMER_MS, timer(alice));
		assertEquals(MIN_AUTO_DELETE_TIMER_MS, timer(bob));
	}

	@Test
	public void aReplySortsAfterTheMessageItAnswersOnBothPhones()
			throws Exception {
		Message question = send(bob, "are you there", null);
		deliver(alice, question);
		Message reply = send(alice, "yes", question.getId());
		deliver(bob, reply);

		for (Device d : new Device[] {alice, bob}) {
			long asked = shownTime(d, question.getId());
			long answered = shownTime(d, reply.getId());
			assertTrue(answered > asked);
		}
	}

	private Device build(File dir, long time) throws Exception {
		assertTrue(dir.mkdirs());
		Device d = new Device(dir);
		d.component = DaggerContactGroupScanTestComponent.builder()
				.testDatabaseConfigModule(new TestDatabaseConfigModule(dir))
				.timeTravelModule(new TimeTravelModule(true))
				.build();
		ContactGroupScanTestComponent.Helper.injectEagerSingletons(
				d.component);
		d.component.getTimeTravel().setCurrentTimeMillis(time);
		return d;
	}

	private void start(Device d, Identity identity) throws Exception {
		ContactGroupScanTestComponent c = d.component;
		c.getIdentityManager().registerIdentity(identity);
		LifecycleManager lifecycle = c.getLifecycleManager();
		lifecycle.startServices(getSecretKey());
		lifecycle.waitForStartup();
		d.db = c.getDatabaseComponent();
		d.messagingManager = c.getMessagingManager();
		d.conversationManager = c.getConversationManager();
		d.autoDeleteManager = c.getAutoDeleteManager();
		d.factory = c.getPrivateMessageFactory();
	}

	private void stop(@Nullable Device d) throws Exception {
		if (d == null || d.db == null) return;
		LifecycleManager lifecycle = d.component.getLifecycleManager();
		lifecycle.stopServices();
		lifecycle.waitForShutdown();
	}

	private void addContact(Device d, Author remote, Identity local,
			boolean first) throws Exception {
		ContactGroupScanTestComponent c = d.component;
		d.contactId = c.getContactManager().addContact(remote, local.getId(),
				getSecretKey(), now, first, true, true);
		Group g = d.messagingManager.getContactGroup(
				c.getContactManager().getContact(d.contactId));
		d.group = g.getId();
		d.db.transaction(false, txn -> d.db.setGroupVisibility(txn,
				d.contactId, g.getId(), Group.Visibility.SHARED));
	}

	private Message send(Device d, String text, @Nullable MessageId replyTo)
			throws Exception {
		PrivateMessage m = d.db.transactionWithResult(false, txn -> {
			long ts = d.conversationManager.getTimestampForOutgoingMessage(
					txn, d.contactId);
			long timer = d.autoDeleteManager.getAutoDeleteTimer(txn,
					d.contactId, ts);
			PrivateMessage pm = d.factory.createPrivateMessage(d.group, ts,
					text, emptyList(), timer, replyTo);
			d.messagingManager.addLocalMessage(txn, pm);
			return pm;
		});
		return m.getMessage();
	}

	private long timer(Device d) throws Exception {
		return d.db.transactionWithResult(true, txn ->
				d.autoDeleteManager.getAutoDeleteTimer(txn, d.contactId));
	}

	private long shownTime(Device d, MessageId id) throws Exception {
		ConversationMessageHeader found = null;
		for (ConversationMessageHeader h :
				d.conversationManager.getMessageHeaders(d.contactId)) {
			if (h.getId().equals(id)) found = h;
		}
		assertNotNull(found);
		return found.getTimestamp();
	}

	private void deliver(Device d, Message m) throws Exception {
		d.db.transaction(false, txn -> d.db.receiveMessage(txn, d.contactId,
				m));
		long deadline = System.currentTimeMillis() + 20_000;
		while (true) {
			MessageState s;
			try {
				s = d.db.transactionWithResult(true, txn ->
						d.db.getMessageState(txn, m.getId()));
			} catch (NoSuchMessageException removed) {
				return;
			}
			if (s == MessageState.DELIVERED) return;
			if (s != MessageState.UNKNOWN && s != MessageState.PENDING) {
				throw new AssertionError("the message was refused: " + s);
			}
			if (System.currentTimeMillis() > deadline) {
				throw new AssertionError("the message was never validated");
			}
			Thread.sleep(20);
		}
	}
}
