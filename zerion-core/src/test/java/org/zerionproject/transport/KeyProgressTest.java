package org.zerionproject.transport;

import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.KeyHealth;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.identity.Identity;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.sync.MessageFactory;
import org.zerionproject.core.db.HyperSqlDatabaseForTests;
import org.zerionproject.core.test.BrambleTestCase;
import org.zerionproject.core.test.TestMessageFactory;
import org.zerionproject.transport.KeyProgress.RatchetReport;
import org.zerionproject.transport.RootEvolutionTestBed.MemRootKeyStore;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.api.db.DatabaseComponent.PCS_DIRECTION_RECEIVE;
import static org.zerionproject.core.api.db.DatabaseComponent.PCS_DIRECTION_SEND;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getAuthor;
import static org.zerionproject.core.test.TestUtils.getIdentity;
import static org.zerionproject.core.test.TestUtils.getSecretKey;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;
import static org.zerionproject.transport.KeyProgress.PENDING_ROOT_STALLED_AFTER_MS;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALE_FRAMES;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALLED_AFTER_CONNECTIONS;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALLED_AFTER_FRAMES;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALLED_AFTER_MS;
import static org.zerionproject.transport.KeyProgress.UNRENEWED_AFTER_CONNECTIONS;
import static org.zerionproject.transport.KeyProgress.UNRENEWED_AFTER_LONG_MS;
import static org.zerionproject.transport.KeyProgress.UNRENEWED_AFTER_LONG_MS_MIN_CONNECTIONS;

public class KeyProgressTest extends BrambleTestCase {

	private static final RatchetReport NO_FRAMES =
			new RatchetReport(false, 0, 0, 0, 0);

	private final ContactId contact = new ContactId(7);
	private final File testDir = getTestDirectory();
	private final SecretKey dbKey = getSecretKey();
	private final MessageFactory messageFactory = new TestMessageFactory();
	private RootEvolutionTestBed bed;
	private MemRootKeyStore store;
	private RootEvolutionManager manager;
	private DatabaseComponent db;

	@Before
	public void setUp() throws Exception {
		bed = new RootEvolutionTestBed();
		store = new MemRootKeyStore();
		store.put(contact, ContactRootKeys.atPairing(bed.randomKey()));
		manager = new RootEvolutionManager(store, bed.crypto, bed.mlKem,
				bed.clock::get);
	}

	@After
	public void tearDown() throws Exception {
		if (db != null) db.close();
		deleteTestDirectory(testDir);
	}

	private RatchetReport answeredThenStalled() {
		long now = bed.clock.get();
		return new RatchetReport(true, now, now, RATCHET_STALE_FRAMES, now);
	}

	private RatchetReport answered() {
		long now = bed.clock.get();
		return new RatchetReport(true, now, now, 0, 0);
	}

	private RatchetReport unanswered(long frames) {
		long now = bed.clock.get();
		return new RatchetReport(false, 0, 0, frames, now);
	}

	private void renewedOnce() {
		manager.evolved(contact);
		bed.passTime();
	}

	@Test
	public void aRootLeftPendingRaisesTheNoticeOnlyWithTimeAndConnections() {
		renewedOnce();
		manager.pendingStored(contact, 0);
		long storedAt = bed.clock.get();
		manager.keyProgressEnded(contact, true, NO_FRAMES);
		bed.clock.set(storedAt + PENDING_ROOT_STALLED_AFTER_MS);
		manager.pendingStored(contact, 0);
		assertFalse("one connection is not enough however long ago",
				store.isNotRenewing(contact));
		KeyProgress p = store.progress(contact);
		assertEquals(storedAt, p.getPendingSince());
		assertEquals(1, p.getPendingEpoch());
		assertEquals(1, p.getPendingConnections());

		manager.keyProgressEnded(contact, false, NO_FRAMES);
		assertFalse("a paused connection was counted",
				store.isNotRenewing(contact));
		assertEquals(1, store.progress(contact).getPendingConnections());
		manager.keyProgressEnded(contact, true, NO_FRAMES);
		assertTrue(store.isNotRenewing(contact));
		assertEquals(KeyHealth.NOT_RENEWING, healthOf(store));
	}

	@Test
	public void aRootLeftPendingForLessThanTheTimeRaisesNothing() {
		renewedOnce();
		manager.pendingStored(contact, 0);
		for (int i = 0; i < 5; i++) {
			manager.keyProgressEnded(contact, true, NO_FRAMES);
			bed.clock.addAndGet(PENDING_ROOT_STALLED_AFTER_MS / 10);
		}
		assertFalse(store.isNotRenewing(contact));
	}

	@Test
	public void dueConnectionsWithoutARenewalRaiseTheNoticeByCount() {
		renewedOnce();
		for (int i = 1; i < UNRENEWED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, true, NO_FRAMES);
			assertFalse("connection " + i, store.isNotRenewing(contact));
		}
		assertEquals(UNRENEWED_AFTER_CONNECTIONS - 1,
				store.progress(contact).getConnectionsSinceRenewal());
		manager.keyProgressEnded(contact, true, NO_FRAMES);
		assertTrue(store.isNotRenewing(contact));
	}

	@Test
	public void dueConnectionsWithoutARenewalRaiseTheNoticeByTime() {
		renewedOnce();
		for (int i = 1; i < UNRENEWED_AFTER_LONG_MS_MIN_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, true, NO_FRAMES);
		}
		bed.clock.addAndGet(UNRENEWED_AFTER_LONG_MS);
		manager.keyProgressEnded(contact, false, NO_FRAMES);
		assertFalse("a connection on which a side was paused counted",
				store.isNotRenewing(contact));
		manager.keyProgressEnded(contact, true, NO_FRAMES);
		assertTrue(store.isNotRenewing(contact));
	}

	@Test
	public void connectionsOnWhichNoRenewalWasDueAreNotCounted() {
		manager.evolved(contact);
		for (int i = 0; i < UNRENEWED_AFTER_CONNECTIONS * 2; i++) {
			manager.keyProgressEnded(contact, true, NO_FRAMES);
		}
		assertEquals(0, store.progress(contact).getConnectionsSinceRenewal());
		assertFalse(store.isNotRenewing(contact));
	}

	@Test
	public void authenticatedConnectionsWithoutProgressNeverClearANotice() {
		renewedOnce();
		store.markOutOfSync(contact, true);
		for (int i = 0; i < UNRENEWED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, true, NO_FRAMES);
		}
		assertTrue(store.isNotRenewing(contact));
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, true, answeredThenStalled());
		}
		assertTrue(store.isRatchetStalled(contact));
		for (int i = 0; i < 20; i++) {
			manager.connectionEnded(contact, false);
			manager.keyProgressEnded(contact, true, NO_FRAMES);
			manager.keyProgressEnded(contact, false, NO_FRAMES);
			manager.keyProgressEnded(contact, true, unanswered(3));
			manager.dialEnded(contact, true);
			bed.clock.addAndGet(60 * 60_000L);
		}
		assertTrue(store.isOutOfSync(contact));
		assertTrue(store.isNotRenewing(contact));
		assertTrue(store.isRatchetStalled(contact));
		assertEquals(KeyHealth.OUT_OF_SYNC, healthOf(store));
	}

	@Test
	public void aCompletedRenewalClearsTheRootNoticesAndCounters()
			throws Exception {
		renewedOnce();
		store.markOutOfSync(contact, true);
		manager.pendingStored(contact, 0);
		for (int i = 0; i < UNRENEWED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, true, NO_FRAMES);
		}
		assertTrue(store.isNotRenewing(contact));
		assertTrue(store.storePending(contact, 0, bed.randomKey(), true));
		assertTrue(store.promote(contact, 0));
		manager.evolved(contact);
		assertFalse(store.isOutOfSync(contact));
		assertFalse(store.isNotRenewing(contact));
		KeyProgress p = store.progress(contact);
		assertEquals(bed.clock.get(), p.getEvolvedAt());
		assertEquals(1, p.getEvolvedEpoch());
		assertEquals(0, p.getPendingSince());
		assertEquals(0, p.getPendingConnections());
		assertEquals(0, p.getConnectionsSinceRenewal());
		assertEquals(KeyHealth.HEALTHY, healthOf(store));
	}

	@Test
	public void aRatchetWhoseStepsGoUnansweredRaisesTheNoticeByConnections() {
		manager.keyProgressEnded(contact, true, answered());
		for (int i = 1; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, true, answeredThenStalled());
			assertFalse("connection " + i, store.isRatchetStalled(contact));
		}
		manager.keyProgressEnded(contact, true, new RatchetReport(true,
				bed.clock.get(), 0, RATCHET_STALE_FRAMES - 1, 0));
		assertFalse("a connection that ended normally raised the notice",
				store.isRatchetStalled(contact));
		assertEquals(0, store.progress(contact).getRatchetStalls());
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, false, answeredThenStalled());
		}
		assertTrue("a paused side's ratchet is counted as well",
				store.isRatchetStalled(contact));
		assertEquals(KeyHealth.RENEWED_ONE_WAY, healthOf(store));
	}

	@Test
	public void aRatchetWhoseStepsGoUnansweredRaisesTheNoticeByTime() {
		ContactId other = new ContactId(8);
		store.put(other, ContactRootKeys.atPairing(bed.randomKey()));
		long start = bed.clock.get();
		manager.keyProgressEnded(contact, true, answeredThenStalled());
		manager.keyProgressEnded(other, true, answeredThenStalled());
		bed.clock.set(start + RATCHET_STALLED_AFTER_MS - 1);
		manager.keyProgressEnded(contact, true, answeredThenStalled());
		assertFalse("two within the hour raised the notice",
				store.isRatchetStalled(contact));
		bed.clock.set(start + RATCHET_STALLED_AFTER_MS);
		manager.keyProgressEnded(contact, true, NO_FRAMES);
		manager.keyProgressEnded(contact, true, unanswered(0));
		assertFalse("a connection that added nothing raised the notice",
				store.isRatchetStalled(contact));
		manager.keyProgressEnded(other, true, answeredThenStalled());
		assertTrue(store.isRatchetStalled(other));
		assertEquals(2, store.progress(other).getRatchetStalls());
		assertEquals(start, store.progress(other).getRatchetStalledSince());
	}

	@Test
	public void framesAcceptedUnderAnOldKeyPairRaiseTheNoticeAcrossConnections() {
		long perConnection = RATCHET_STALE_FRAMES - 1;
		long sent = 0;
		long firstAt = bed.clock.get();
		while (sent + perConnection < RATCHET_STALLED_AFTER_FRAMES) {
			manager.keyProgressEnded(contact, true, unanswered(perConnection));
			sent += perConnection;
			bed.clock.addAndGet(1_000);
			assertFalse(store.isRatchetStalled(contact));
		}
		KeyProgress p = store.progress(contact);
		assertEquals(sent, p.getFramesSinceAcknowledged());
		assertEquals(firstAt, p.getFramesSinceAcknowledgedFrom());
		assertEquals(0, p.getRatchetStalls());
		manager.keyProgressEnded(contact, true, unanswered(perConnection));
		assertTrue(store.isRatchetStalled(contact));
	}

	@Test
	public void onlyAStepThePeerAnswersClearsTheRatchetNotice() {
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, true, answeredThenStalled());
		}
		assertTrue(store.isRatchetStalled(contact));
		manager.keyProgressEnded(contact, true, unanswered(1));
		manager.keyProgressEnded(contact, true, NO_FRAMES);
		manager.keyProgressEnded(contact, true, answeredThenStalled());
		manager.evolved(contact);
		assertTrue("progress of the root is no answer of the ratchet",
				store.isRatchetStalled(contact));
		long at = bed.clock.addAndGet(5_000);
		manager.keyProgressEnded(contact, true, answered());
		assertFalse(store.isRatchetStalled(contact));
		KeyProgress p = store.progress(contact);
		assertEquals(0, p.getRatchetStalls());
		assertEquals(0, p.getFramesSinceAcknowledged());
		assertEquals(at, p.getRatchetAcknowledgedAt());
		assertEquals(at, p.getRatchetAdoptedAt());
	}

	@Test
	public void forgettingAContactDropsItsProgress() {
		renewedOnce();
		manager.pendingStored(contact, 0);
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, true, answeredThenStalled());
		}
		Settings s = new Settings();
		KeyProgress.forget(s, contact.getInt());
		KeyProgress p = KeyProgress.read(s, contact.getInt());
		assertEquals(0, p.getPendingSince());
		assertEquals(0, p.getRatchetStalls());
		assertEquals(0, p.getFramesSinceAcknowledged());
		assertFalse(p.isRatchetStalled());
		assertEquals(KeyHealth.HEALTHY, KeyProgress.health(s,
				contact.getInt()));
	}

	@Test
	public void theProgressAndTheNoticesSurviveARestart() throws Exception {
		db = HyperSqlDatabaseForTests.open(testDir, dbKey, new NoBus(),
				messageFactory);
		ContactId c = addContact();
		RootKeyStore dbStore = new RootKeyStore(db);
		RootEvolutionManager first = new RootEvolutionManager(dbStore,
				bed.crypto, bed.mlKem, bed.clock::get);
		first.evolved(c);
		long renewedAt = bed.clock.get();
		bed.passTime();
		first.pendingStored(c, 0);
		long storedAt = bed.clock.get();
		first.keyProgressEnded(c, true, NO_FRAMES);
		for (int i = 1; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			first.keyProgressEnded(c, false, answeredThenStalled());
		}
		assertFalse(dbStore.isNotRenewing(c));
		assertFalse(dbStore.isRatchetStalled(c));

		db.close();
		db = HyperSqlDatabaseForTests.open(testDir, dbKey, new NoBus(),
				messageFactory);
		dbStore = new RootKeyStore(db);
		RootEvolutionManager second = new RootEvolutionManager(dbStore,
				bed.crypto, bed.mlKem, bed.clock::get);
		KeyProgress p = second.progress(c);
		assertNotNull(p);
		assertEquals(renewedAt, p.getEvolvedAt());
		assertEquals(0, p.getEvolvedEpoch());
		assertEquals(storedAt, p.getPendingSince());
		assertEquals(1, p.getPendingConnections());
		assertEquals(RATCHET_STALLED_AFTER_CONNECTIONS - 1,
				p.getRatchetStalls());
		bed.clock.addAndGet(PENDING_ROOT_STALLED_AFTER_MS);
		second.keyProgressEnded(c, true, answeredThenStalled());
		assertTrue(dbStore.isNotRenewing(c));
		assertTrue(dbStore.isRatchetStalled(c));

		db.close();
		db = HyperSqlDatabaseForTests.open(testDir, dbKey, new NoBus(),
				messageFactory);
		dbStore = new RootKeyStore(db);
		assertTrue(dbStore.isNotRenewing(c));
		assertTrue(dbStore.isRatchetStalled(c));
		assertTrue(dbStore.progress(c).isRatchetStalled());
		assertEquals(KeyHealth.NOT_RENEWING, db.transactionWithResult(true,
				txn -> KeyProgress.health(db.getSettings(txn,
						RootKeyStore.SETTINGS_NAMESPACE), c.getInt())));
		new RootEvolutionManager(dbStore, bed.crypto, bed.mlKem, bed.clock::get)
				.evolved(c);
		assertEquals(KeyHealth.RENEWED_ONE_WAY, db.transactionWithResult(true,
				txn -> KeyProgress.health(db.getSettings(txn,
						RootKeyStore.SETTINGS_NAMESPACE), c.getInt())));
	}

	private ContactId addContact() throws Exception {
		Identity identity = getIdentity();
		SecretKey root = getSecretKey();
		return db.transactionWithResult(false, txn -> {
			db.addIdentity(txn, identity);
			ContactId c = db.addContact(txn, getAuthor(),
					identity.getLocalAuthor().getId(), null, true);
			for (int direction : new int[] {PCS_DIRECTION_SEND,
					PCS_DIRECTION_RECEIVE}) {
				db.setPcsMode2SessionState(txn, c, direction, root, 0, 0, root,
						null, null, null, true, null);
			}
			return c;
		});
	}

	private KeyHealth healthOf(MemRootKeyStore s) {
		return s.progress(contact).health();
	}

	private static class NoBus implements EventBus {
		@Override
		public void addListener(EventListener l) {
		}

		@Override
		public void removeListener(EventListener l) {
		}

		@Override
		public void broadcast(Event e) {
		}
	}
}
