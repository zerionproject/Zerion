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
import static org.zerionproject.transport.KeyProgress.NOT_RENEWING_AFTER_CONNECTIONS;
import static org.zerionproject.transport.KeyProgress.NOT_RENEWING_AFTER_LONG_MS;
import static org.zerionproject.transport.KeyProgress.NOT_RENEWING_AFTER_MS;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALE_FRAMES;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALE_GRACE_MS;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALE_MIN_FRAMES_SENT;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALLED_AFTER_CONNECTIONS;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALLED_AFTER_FRAMES;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALLED_AFTER_MS;
import static org.zerionproject.transport.KeyProgress.UNRENEWED_AFTER_CONNECTIONS;
import static org.zerionproject.transport.KeyProgress.UNRENEWED_AFTER_LONG_MS;
import static org.zerionproject.transport.KeyProgress.UNRENEWED_AFTER_LONG_MS_MIN_CONNECTIONS;

public class KeyProgressTest extends BrambleTestCase {

	private static final RatchetReport NO_FRAMES =
			new RatchetReport(false, 0, 0, 0, 0, 0, 0, false);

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

	private void end(boolean owed, RatchetReport r) {
		end(contact, owed, r);
	}

	private void end(ContactId c, boolean owed, RatchetReport r) {
		manager.keyProgressEnded(c, manager.progressGeneration(c), owed,
				false, r);
	}

	private RatchetReport stalledPastTheGrace() {
		long now = bed.clock.get();
		return new RatchetReport(true, now - RATCHET_STALE_GRACE_MS,
				now - RATCHET_STALE_GRACE_MS, RATCHET_STALE_FRAMES,
				now - RATCHET_STALE_GRACE_MS, now,
				RATCHET_STALE_MIN_FRAMES_SENT, false);
	}

	private RatchetReport atTheKeyPairLimit() {
		long now = bed.clock.get();
		return new RatchetReport(true, now, now, RATCHET_STALE_FRAMES * 2 - 1,
				now, now, 1, true);
	}

	private RatchetReport answered() {
		long now = bed.clock.get();
		return new RatchetReport(true, now, now, 0, 0, 0, 0, false);
	}

	private RatchetReport unanswered(long frames) {
		long now = bed.clock.get();
		return new RatchetReport(false, 0, 0, frames, now, now, 0, false);
	}

	private void renewedOnce() {
		manager.evolved(contact, 0);
		bed.passTime();
	}

	@Test
	public void theConnectionThatStoredAPendingRootIsNotCounted() {
		renewedOnce();
		long g = manager.progressGeneration(contact);
		assertTrue(manager.pendingStored(contact, g, 0));
		assertFalse("storing the same root again started a new count",
				manager.pendingStored(contact, g, 0));
		manager.keyProgressEnded(contact, g, true, true, NO_FRAMES);
		assertEquals(0, store.progress(contact).getPendingConnections());
		bed.clock.addAndGet(70 * 60_000L);
		end(true, NO_FRAMES);
		assertFalse("one dropped reconnect after a cut raised the notice",
				store.isNotRenewing(contact));
		KeyProgress p = store.progress(contact);
		assertEquals(1, p.getPendingConnections());
		assertEquals(bed.clock.get(), p.getPendingCountedSince());
	}

	@Test
	public void aRootLeftPendingRaisesTheNoticeWithThreeConnectionsOverAnHour() {
		renewedOnce();
		long g = manager.progressGeneration(contact);
		manager.pendingStored(contact, g, 0);
		manager.keyProgressEnded(contact, g, true, true, NO_FRAMES);
		long first = bed.clock.get();
		end(true, NO_FRAMES);
		bed.clock.set(first + NOT_RENEWING_AFTER_MS);
		end(true, NO_FRAMES);
		assertFalse("two connections an hour apart raised the notice",
				store.isNotRenewing(contact));
		end(false, NO_FRAMES);
		assertFalse("a paused connection was counted",
				store.isNotRenewing(contact));
		end(true, NO_FRAMES);
		assertTrue(store.isNotRenewing(contact));
		assertEquals(KeyHealth.NOT_RENEWING, healthOf(store));
	}

	@Test
	public void aRootLeftPendingRaisesTheNoticeWithTwoConnectionsADayApart() {
		ContactId other = new ContactId(8);
		store.put(other, ContactRootKeys.atPairing(bed.randomKey()));
		manager.evolved(contact, 0);
		manager.evolved(other, 0);
		bed.passTime();
		for (ContactId c : new ContactId[] {contact, other}) {
			long g = manager.progressGeneration(c);
			manager.pendingStored(c, g, 0);
			manager.keyProgressEnded(c, g, true, true, NO_FRAMES);
		}
		long first = bed.clock.get();
		end(contact, true, NO_FRAMES);
		end(other, true, NO_FRAMES);
		bed.clock.set(first + NOT_RENEWING_AFTER_LONG_MS - 1);
		end(contact, true, NO_FRAMES);
		assertFalse("two connections less than a day apart raised the notice",
				store.isNotRenewing(contact));
		bed.clock.set(first + NOT_RENEWING_AFTER_LONG_MS);
		end(other, true, NO_FRAMES);
		assertTrue(store.isNotRenewing(other));
		assertEquals(first, store.progress(other).getPendingCountedSince());
	}

	@Test
	public void aRootLeftPendingRaisesTheNoticeAfterSixConnectionsInARow() {
		renewedOnce();
		long g = manager.progressGeneration(contact);
		manager.pendingStored(contact, g, 0);
		manager.keyProgressEnded(contact, g, true, true, NO_FRAMES);
		for (int i = 1; i < NOT_RENEWING_AFTER_CONNECTIONS; i++) {
			end(true, NO_FRAMES);
			bed.clock.addAndGet(NOT_RENEWING_AFTER_MS / 10);
			assertFalse("connection " + i, store.isNotRenewing(contact));
		}
		end(true, NO_FRAMES);
		assertTrue(store.isNotRenewing(contact));
	}

	@Test
	public void dueConnectionsWithoutARenewalRaiseTheNoticeByCount() {
		renewedOnce();
		for (int i = 1; i < UNRENEWED_AFTER_CONNECTIONS; i++) {
			end(true, NO_FRAMES);
			assertFalse("connection " + i, store.isNotRenewing(contact));
		}
		assertEquals(UNRENEWED_AFTER_CONNECTIONS - 1,
				store.progress(contact).getConnectionsSinceRenewal());
		end(true, NO_FRAMES);
		assertTrue(store.isNotRenewing(contact));
	}

	@Test
	public void dueConnectionsWithoutARenewalRaiseTheNoticeByTime() {
		renewedOnce();
		for (int i = 1; i < UNRENEWED_AFTER_LONG_MS_MIN_CONNECTIONS; i++) {
			end(true, NO_FRAMES);
		}
		bed.clock.addAndGet(UNRENEWED_AFTER_LONG_MS);
		end(false, NO_FRAMES);
		assertFalse("a connection on which a side was paused counted",
				store.isNotRenewing(contact));
		end(true, NO_FRAMES);
		assertTrue(store.isNotRenewing(contact));
	}

	@Test
	public void connectionsOnWhichNoRenewalWasDueAreNotCounted() {
		manager.evolved(contact, 0);
		for (int i = 0; i < UNRENEWED_AFTER_CONNECTIONS * 2; i++) {
			end(true, NO_FRAMES);
		}
		assertEquals(0, store.progress(contact).getConnectionsSinceRenewal());
		assertFalse(store.isNotRenewing(contact));
	}

	@Test
	public void authenticatedConnectionsWithoutProgressNeverClearANotice() {
		renewedOnce();
		store.markOutOfSync(contact, true);
		for (int i = 0; i < UNRENEWED_AFTER_CONNECTIONS; i++) {
			end(true, NO_FRAMES);
		}
		assertTrue(store.isNotRenewing(contact));
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			end(true, stalledPastTheGrace());
		}
		assertTrue(store.isRatchetStalled(contact));
		for (int i = 0; i < 20; i++) {
			manager.connectionEnded(contact, false);
			end(true, NO_FRAMES);
			end(false, NO_FRAMES);
			end(true, unanswered(3));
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
		long g = manager.progressGeneration(contact);
		manager.pendingStored(contact, g, 0);
		for (int i = 0; i < UNRENEWED_AFTER_CONNECTIONS; i++) {
			end(true, NO_FRAMES);
		}
		assertTrue(store.isNotRenewing(contact));
		assertTrue(store.storePending(contact, 0, bed.randomKey(), true));
		assertTrue(store.promote(contact, 0));
		manager.evolved(contact, 0);
		assertFalse(store.isOutOfSync(contact));
		assertFalse(store.isNotRenewing(contact));
		KeyProgress p = store.progress(contact);
		assertEquals(bed.clock.get(), p.getEvolvedAt());
		assertEquals(1, p.getEvolvedEpoch());
		assertEquals(0, p.getPendingSince());
		assertEquals(0, p.getPendingConnections());
		assertEquals(0, p.getPendingCountedSince());
		assertEquals(0, p.getConnectionsSinceRenewal());
		assertEquals(KeyHealth.HEALTHY, healthOf(store));
	}

	@Test
	public void aRatchetWhoseStepsGoUnansweredRaisesTheNoticeByConnections() {
		end(true, answered());
		for (int i = 1; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			end(true, stalledPastTheGrace());
			assertFalse("connection " + i, store.isRatchetStalled(contact));
		}
		long now = bed.clock.get();
		end(true, new RatchetReport(true, now, 0, RATCHET_STALE_FRAMES - 1,
				now - RATCHET_STALE_GRACE_MS, now, 100, false));
		assertFalse("a connection that ended normally raised the notice",
				store.isRatchetStalled(contact));
		assertEquals(0, store.progress(contact).getRatchetStalls());
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			end(false, stalledPastTheGrace());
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
		end(contact, true, stalledPastTheGrace());
		end(other, true, stalledPastTheGrace());
		bed.clock.set(start + RATCHET_STALLED_AFTER_MS - 1);
		end(contact, true, stalledPastTheGrace());
		assertFalse("two within the hour raised the notice",
				store.isRatchetStalled(contact));
		bed.clock.set(start + RATCHET_STALLED_AFTER_MS);
		end(contact, true, NO_FRAMES);
		end(contact, true, unanswered(0));
		assertFalse("a connection that added nothing raised the notice",
				store.isRatchetStalled(contact));
		end(other, true, stalledPastTheGrace());
		assertTrue(store.isRatchetStalled(other));
		assertEquals(2, store.progress(other).getRatchetStalls());
		assertEquals(start, store.progress(other).getRatchetStalledSince());
	}

	@Test
	public void framesInFlightAtARotationDoNotCountAsStalled() {
		for (int i = 0; i < 50; i++) {
			long now = bed.clock.addAndGet(RATCHET_STALLED_AFTER_MS);
			end(false, new RatchetReport(true, now, now,
					RATCHET_STALE_FRAMES * 2 - 2, now - 1_000, now,
					RATCHET_STALE_MIN_FRAMES_SENT * 4, false));
			end(false, new RatchetReport(true, now, now,
					RATCHET_STALE_FRAMES * 2 - 2,
					now - RATCHET_STALE_GRACE_MS * 2, now,
					RATCHET_STALE_MIN_FRAMES_SENT - 1, false));
			end(false, new RatchetReport(true, now, now,
					RATCHET_STALE_FRAMES * 2 - 2,
					now - RATCHET_STALE_GRACE_MS + 1, now,
					RATCHET_STALE_MIN_FRAMES_SENT, false));
		}
		assertFalse(store.isRatchetStalled(contact));
		assertEquals(0, store.progress(contact).getRatchetStalls());
		assertEquals(KeyHealth.HEALTHY, healthOf(store));
	}

	@Test
	public void aConnectionClosedAtTheKeyPairLimitCountsWithoutTheGrace() {
		RatchetReport r = atTheKeyPairLimit();
		assertTrue(r.endedStalled());
		assertFalse(r.completed());
		for (int i = 1; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			end(true, atTheKeyPairLimit());
			bed.clock.addAndGet(1_000);
			assertFalse(store.isRatchetStalled(contact));
		}
		end(true, atTheKeyPairLimit());
		assertTrue(store.isRatchetStalled(contact));
	}

	@Test
	public void framesAcceptedUnderAnOldKeyPairRaiseTheNoticeAcrossConnections() {
		long perConnection = RATCHET_STALE_FRAMES - 1;
		long sent = 0;
		long firstAt = bed.clock.get();
		while (sent + perConnection < RATCHET_STALLED_AFTER_FRAMES) {
			end(true, unanswered(perConnection));
			sent += perConnection;
			bed.clock.addAndGet(1_000);
			assertFalse(store.isRatchetStalled(contact));
		}
		KeyProgress p = store.progress(contact);
		assertEquals(sent, p.getFramesSinceAcknowledged());
		assertEquals(firstAt, p.getFramesSinceAcknowledgedFrom());
		assertEquals(0, p.getRatchetStalls());
		end(true, unanswered(perConnection));
		assertTrue(store.isRatchetStalled(contact));
	}

	@Test
	public void onlyAStepThePeerAnswersClearsTheRatchetNotice() {
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			end(true, stalledPastTheGrace());
		}
		assertTrue(store.isRatchetStalled(contact));
		end(true, unanswered(1));
		end(true, NO_FRAMES);
		end(true, stalledPastTheGrace());
		manager.evolved(contact, 0);
		assertTrue("progress of the root is no answer of the ratchet",
				store.isRatchetStalled(contact));
		long at = bed.clock.addAndGet(5_000);
		end(true, answered());
		assertFalse(store.isRatchetStalled(contact));
		KeyProgress p = store.progress(contact);
		assertEquals(0, p.getRatchetStalls());
		assertEquals(0, p.getFramesSinceAcknowledged());
		assertEquals(at, p.getRatchetAcknowledgedAt());
		assertEquals(at, p.getRatchetAdoptedAt());
	}

	@Test
	public void aConnectionOpenedBeforeAReKeyWritesNothingIntoTheNewRecord() {
		renewedOnce();
		long before = manager.progressGeneration(contact);
		manager.pendingStored(contact, before, 0);
		store.forgetProgress(contact);
		long after = manager.progressGeneration(contact);
		assertEquals(before + 1, after);
		for (int i = 0; i < UNRENEWED_AFTER_CONNECTIONS; i++) {
			manager.keyProgressEnded(contact, before, true, false,
					stalledPastTheGrace());
		}
		assertFalse(manager.pendingStored(contact, before, 0));
		KeyProgress p = store.progress(contact);
		assertEquals(0, p.getPendingSince());
		assertEquals(0, p.getConnectionsSinceRenewal());
		assertEquals(0, p.getRatchetStalls());
		assertFalse(store.isNotRenewing(contact));
		assertFalse(store.isRatchetStalled(contact));
		manager.keyProgressEnded(contact, after, true, false,
				stalledPastTheGrace());
		assertEquals(1, store.progress(contact).getRatchetStalls());
	}

	@Test
	public void forgettingAContactDropsItsProgressAndMovesItsGeneration() {
		renewedOnce();
		manager.pendingStored(contact, manager.progressGeneration(contact), 0);
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			end(true, stalledPastTheGrace());
		}
		Settings current = new Settings();
		current.putLong(KeyProgress.GENERATION_KEY_PREFIX + contact.getInt(),
				4);
		Settings s = new Settings();
		KeyProgress.forget(current, s, contact.getInt());
		KeyProgress p = KeyProgress.read(s, contact.getInt());
		assertEquals(0, p.getPendingSince());
		assertEquals(0, p.getRatchetStalls());
		assertEquals(0, p.getFramesSinceAcknowledged());
		assertFalse(p.isRatchetStalled());
		assertEquals(5, KeyProgress.generation(s, contact.getInt()));
		assertEquals(KeyHealth.HEALTHY, KeyProgress.health(s,
				contact.getInt(), bed.clock.get()));
	}

	@Test
	public void theOutOfSyncTextDependsOnWhetherARefreshCanHappen() {
		int id = contact.getInt();
		long now = bed.clock.get();
		Settings s = new Settings();
		s.putBoolean(RootKeyStore.OUT_OF_SYNC_KEY_PREFIX + id, true);
		assertEquals(KeyHealth.CONNECTIONS_REFUSED,
				KeyProgress.health(s, id, now));
		s.putBoolean(RootKeyStore.EVOLVES_KEY_PREFIX + id, true);
		assertEquals(KeyHealth.OUT_OF_SYNC, KeyProgress.health(s, id, now));
		s.putLong(RootKeyStore.KEY_PAUSED_UNTIL, now + 1);
		assertEquals(KeyHealth.CONNECTIONS_REFUSED,
				KeyProgress.health(s, id, now));
		assertEquals(KeyHealth.OUT_OF_SYNC,
				KeyProgress.health(s, id, now + 1));
		s.putBoolean(RootKeyStore.OUT_OF_SYNC_KEY_PREFIX + id, false);
		s.putBoolean(RootKeyStore.NOT_RENEWING_KEY_PREFIX + id, true);
		assertEquals(KeyHealth.NOT_RENEWING, KeyProgress.health(s, id, now));
		assertTrue(KeyProgress.read(s, id).isNotRenewing());
	}

	@Test
	public void theProgressAndTheNoticesSurviveARestart() throws Exception {
		db = HyperSqlDatabaseForTests.open(testDir, dbKey, new NoBus(),
				messageFactory);
		ContactId c = addContact();
		RootKeyStore dbStore = new RootKeyStore(db);
		RootEvolutionManager first = new RootEvolutionManager(dbStore,
				bed.crypto, bed.mlKem, bed.clock::get);
		long g = first.progressGeneration(c);
		first.evolved(c, 0);
		long renewedAt = bed.clock.get();
		bed.passTime();
		assertTrue(first.pendingStored(c, g, 1));
		long storedAt = bed.clock.get();
		first.keyProgressEnded(c, g, true, true, NO_FRAMES);
		first.keyProgressEnded(c, g, true, false, NO_FRAMES);
		long countedAt = bed.clock.get();
		for (int i = 1; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			first.keyProgressEnded(c, g, false, false, stalledPastTheGrace());
		}
		assertFalse(dbStore.isNotRenewing(c));
		assertFalse(dbStore.isRatchetStalled(c));

		db.close();
		db = HyperSqlDatabaseForTests.open(testDir, dbKey, new NoBus(),
				messageFactory);
		dbStore = new RootKeyStore(db);
		RootEvolutionManager second = new RootEvolutionManager(dbStore,
				bed.crypto, bed.mlKem, bed.clock::get);
		assertEquals(g, second.progressGeneration(c));
		KeyProgress p = second.progress(c);
		assertNotNull(p);
		assertEquals(renewedAt, p.getEvolvedAt());
		assertEquals(1, p.getEvolvedEpoch());
		assertEquals(storedAt, p.getPendingSince());
		assertEquals(2, p.getPendingEpoch());
		assertEquals(1, p.getPendingConnections());
		assertEquals(countedAt, p.getPendingCountedSince());
		assertEquals(RATCHET_STALLED_AFTER_CONNECTIONS - 1,
				p.getRatchetStalls());
		bed.clock.set(countedAt + NOT_RENEWING_AFTER_LONG_MS);
		second.keyProgressEnded(c, g, true, false, stalledPastTheGrace());
		assertTrue(dbStore.isNotRenewing(c));
		assertTrue(dbStore.isRatchetStalled(c));

		db.close();
		db = HyperSqlDatabaseForTests.open(testDir, dbKey, new NoBus(),
				messageFactory);
		dbStore = new RootKeyStore(db);
		assertTrue(dbStore.isNotRenewing(c));
		assertTrue(dbStore.isRatchetStalled(c));
		assertTrue(dbStore.progress(c).isRatchetStalled());
		assertEquals(KeyHealth.NOT_RENEWING, healthIn(c));
		new RootEvolutionManager(dbStore, bed.crypto, bed.mlKem,
				bed.clock::get).evolved(c, 1);
		assertEquals(KeyHealth.RENEWED_ONE_WAY, healthIn(c));
	}

	@Test
	public void aReKeyOrARemovalStopsWritesOfAnOlderConnection()
			throws Exception {
		db = HyperSqlDatabaseForTests.open(testDir, dbKey, new NoBus(),
				messageFactory);
		ContactId c = addContact();
		RootKeyStore dbStore = new RootKeyStore(db);
		RootEvolutionManager m = new RootEvolutionManager(dbStore,
				bed.crypto, bed.mlKem, bed.clock::get);
		long g = m.progressGeneration(c);
		m.keyProgressEnded(c, g, true, false, stalledPastTheGrace());
		assertEquals(1, m.progress(c).getRatchetStalls());
		db.transaction(false, txn -> {
			Settings s = new Settings();
			KeyProgress.forget(db.getSettings(txn,
					RootKeyStore.SETTINGS_NAMESPACE), s, c.getInt());
			db.mergeSettings(txn, s, RootKeyStore.SETTINGS_NAMESPACE);
		});
		assertEquals(g + 1, m.progressGeneration(c));
		for (int i = 0; i < RATCHET_STALLED_AFTER_CONNECTIONS; i++) {
			m.keyProgressEnded(c, g, true, false, stalledPastTheGrace());
		}
		assertFalse(m.pendingStored(c, g, 0));
		assertEquals(0, m.progress(c).getRatchetStalls());
		assertEquals(0, m.progress(c).getPendingSince());
		assertFalse(dbStore.isRatchetStalled(c));

		db.transaction(false, txn -> db.removeContact(txn, c));
		Settings beforeWrite = db.transactionWithResult(true, txn ->
				db.getSettings(txn, RootKeyStore.SETTINGS_NAMESPACE));
		m.keyProgressEnded(c, g + 1, true, false, stalledPastTheGrace());
		m.keyProgressEnded(c, KeyProgress.ANY_GENERATION, true, false,
				stalledPastTheGrace());
		m.evolved(c, 0);
		Settings afterWrite = db.transactionWithResult(true, txn ->
				db.getSettings(txn, RootKeyStore.SETTINGS_NAMESPACE));
		assertEquals(beforeWrite.getLong("ratchetStalls." + c.getInt(), -1),
				afterWrite.getLong("ratchetStalls." + c.getInt(), -1));
		assertEquals(beforeWrite.getLong("evolvedEpoch." + c.getInt(), -1),
				afterWrite.getLong("evolvedEpoch." + c.getInt(), -1));
		assertEquals(beforeWrite.getLong("unrenewed." + c.getInt(), -1),
				afterWrite.getLong("unrenewed." + c.getInt(), -1));
	}

	private KeyHealth healthIn(ContactId c) throws Exception {
		return db.transactionWithResult(true, txn -> KeyProgress.health(
				db.getSettings(txn, RootKeyStore.SETTINGS_NAMESPACE),
				c.getInt(), bed.clock.get()));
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
