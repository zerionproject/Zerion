package org.zerionproject.transport;

import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.transport.RootEvolutionTestBed.Cut;
import org.zerionproject.transport.RootEvolutionTestBed.Device;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.transport.RootEvolutionRecord.FLAG_ENFORCES_EVOLUTION;
import static org.zerionproject.transport.RootEvolutionRecord.FLAG_SEPARATED_EVOLUTION;
import static org.zerionproject.transport.RootEvolutionRecord.FLAG_WANT_IDENTITY;
import static org.zerionproject.transport.RootEvolutionRecord.KIND_CONFIRM;
import static org.zerionproject.transport.RootEvolutionRecord.KIND_DONE;
import static org.zerionproject.transport.RootEvolutionRecord.KIND_HELLO;
import static org.zerionproject.transport.RootEvolutionRecord.KIND_INIT;
import static org.zerionproject.transport.RootEvolutionRecord.KIND_RESP;
import static org.zerionproject.transport.RootEvolutionRecord.VERSION;
import static org.zerionproject.transport.RootEvolutionRecord.VERSION_SEPARATED;

public class RootEvolutionVersionTest {

	private static final int ALICE_SEES_BOB = 2;
	private static final int BOB_SEES_ALICE = 1;

	private RootEvolutionTestBed bed;
	private SecretKey pairingRoot;

	@Before
	public void setUp() throws Exception {
		bed = new RootEvolutionTestBed();
		pairingRoot = bed.randomKey();
	}

	private Device alice() {
		return bed.new Device("alice", ALICE_SEES_BOB, true,
				ContactRootKeys.atPairing(copy(pairingRoot)), true);
	}

	private Device bob() {
		return bed.new Device("bob", BOB_SEES_ALICE, false,
				ContactRootKeys.atPairing(copy(pairingRoot)), true);
	}

	private static RootEvolutionManager manager(Device d) {
		RootEvolutionManager m = d.evolutions;
		assertNotNull(m);
		return m;
	}

	private static List<Byte> evolutionVersions(Device d) {
		List<Byte> versions = new ArrayList<>();
		synchronized (d.receivedRecords) {
			for (byte[] r : d.receivedRecords) {
				if (r[1] == KIND_INIT || r[1] == KIND_RESP
						|| r[1] == KIND_CONFIRM || r[1] == KIND_DONE) {
					versions.add(r[0]);
				}
			}
		}
		return versions;
	}

	private static List<Byte> helloVersions(Device d) {
		List<Byte> versions = new ArrayList<>();
		synchronized (d.receivedRecords) {
			for (byte[] r : d.receivedRecords) {
				if (r[1] == KIND_HELLO) versions.add(r[0]);
			}
		}
		return versions;
	}

	private static void assertEveryGreetingOffersTheSeparatedForm(Device d) {
		boolean any = false;
		synchronized (d.receivedRecords) {
			for (byte[] r : d.receivedRecords) {
				if (r[1] != KIND_HELLO) continue;
				any = true;
				assertEquals(VERSION, r[0]);
				int flags = r[r.length - 1];
				assertTrue((flags & FLAG_SEPARATED_EVOLUTION) != 0);
			}
		}
		assertTrue(any);
	}

	private static void assertNoEvolutionRecord(Device d) {
		assertTrue(evolutionVersions(d).isEmpty());
	}

	private static void assertOnly(List<Byte> versions, byte version) {
		assertFalse(versions.isEmpty());
		for (Byte v : versions) assertEquals(version, (byte) v);
	}

	private void settle(Device alice, Device bob, String where)
			throws Exception {
		for (int i = 0; i < 3; i++) {
			bed.passTime();
			assertTrue(where + " bob dials " + i, bed.exchange(bob, alice));
			bed.passTime();
			assertTrue(where + " alice dials " + i, bed.exchange(alice, bob));
		}
		assertTrue(where, RootEvolutionTestBed.sameRoot(alice, bob));
		assertTrue(where, alice.keys().getEpoch() >= 1);
		assertNull(where, alice.keys().getPending());
	}

	@Test(timeout = 120_000)
	public void twoCurrentPeersEvolveWithVersionThree() throws Exception {
		Device alice = alice();
		Device bob = bob();
		assertTrue(bed.exchange(alice, bob));
		assertTrue(RootEvolutionTestBed.sameRoot(alice, bob));
		assertEquals(1, alice.keys().getEpoch());
		assertOnly(evolutionVersions(bob), VERSION_SEPARATED);
		assertOnly(evolutionVersions(alice), VERSION_SEPARATED);
		assertOnly(helloVersions(bob), VERSION);
		assertEveryGreetingOffersTheSeparatedForm(alice);
		assertEveryGreetingOffersTheSeparatedForm(bob);
		bed.passTime();
		assertTrue(bed.exchange(bob, alice));
		assertTrue(bed.exchange(alice, bob));
		assertTrue(RootEvolutionTestBed.sameRoot(alice, bob));
		assertTrue(alice.keys().getEpoch() >= 2);
	}

	@Test(timeout = 120_000)
	public void aVersionThreePendingRootHoldsAConfirmKeyOfItsOwn()
			throws Exception {
		Device alice = alice();
		Device bob = bob();
		Cut cut = new Cut("alice", KIND_CONFIRM);
		alice.cut = cut;
		bed.connect(alice, bob, () -> cut.fired);
		assertTrue(cut.fired);
		alice.cut = null;
		ContactRootKeys a = alice.keys();
		ContactRootKeys b = bob.keys();
		assertNotNull(a.getPending());
		assertNotNull(b.getPending());
		assertTrue(a.isPendingSeparated());
		assertTrue(b.isPendingSeparated());
		assertTrue(Arrays.equals(a.getPending().getBytes(),
				b.getPending().getBytes()));
		assertTrue(Arrays.equals(a.getPendingConfirmKey().getBytes(),
				b.getPendingConfirmKey().getBytes()));
		assertFalse(Arrays.equals(a.getPending().getBytes(),
				a.getPendingConfirmKey().getBytes()));
		RootEvolutionCrypto crypto = new RootEvolutionCrypto(bed.crypto);
		assertFalse(Arrays.equals(
				crypto.legacyConfirmKey(a.getPending()).getBytes(),
				a.getPendingConfirmKey().getBytes()));
		assertNotNull(a.getPendingIdKey());
		assertNotNull(b.getPendingIdKey());
		assertTrue("both sides hold the same pending-id key",
				Arrays.equals(a.getPendingIdKey().getBytes(),
						b.getPendingIdKey().getBytes()));
		assertFalse(Arrays.equals(a.getPendingIdKey().getBytes(),
				a.getPendingConfirmKey().getBytes()));
		assertFalse(Arrays.equals(a.getPendingIdKey().getBytes(),
				a.getPending().getBytes()));
		assertFalse(Arrays.equals(
				crypto.legacyConfirmKey(a.getPending()).getBytes(),
				a.getPendingIdKey().getBytes()));
		settle(alice, bob, "after the cut");
	}

	@Test(timeout = 120_000)
	public void aVersionThreePendingRootIsNamedUnderItsPendingIdKey()
			throws Exception {
		Device alice = alice();
		Device bob = bob();
		Cut cut = new Cut("bob", KIND_RESP);
		bob.cut = cut;
		bed.connect(alice, bob, () -> cut.fired);
		assertTrue(cut.fired);
		bob.cut = null;
		assertNull(alice.keys().getPending());
		ContactRootKeys b = bob.keys();
		assertNotNull(b.getPending());
		assertTrue(b.isPendingSeparated());
		assertFalse(b.isPendingConfirmed());
		assertEquals(0, b.getEpoch());
		byte[] nextEpoch = {0, 0, 0, 0, 0, 0, 0, 1};
		String label = "org.zerionproject.transport/ROOT_PENDING_ID_V1";
		byte[] underIdKey = bed.crypto.mac(label, b.getPendingIdKey(),
				nextEpoch);
		byte[] underConfirmKey = bed.crypto.mac(label,
				b.getPendingConfirmKey(), nextEpoch);
		assertFalse(Arrays.equals(underIdKey, underConfirmKey));
		alice.receivedRecords.clear();
		bob.receivedRecords.clear();
		assertTrue(bed.exchange(alice, bob));
		RootEvolutionRecord hello = first(alice, KIND_HELLO);
		assertEquals(0, hello.epoch);
		assertTrue("the greeting names the pending root under another key"
				+ " than its pending-id key",
				Arrays.equals(underIdKey, hello.a));
		assertFalse("the greeting names the pending root under its"
				+ " confirmation key", Arrays.equals(underConfirmKey, hello.a));
		RootEvolutionRecord init = first(bob, KIND_INIT);
		assertEquals(VERSION_SEPARATED, init.version);
		assertEquals(0, init.epoch);
		assertTrue("the offer names the root it replaces under another key"
				+ " than its pending-id key",
				Arrays.equals(underIdKey, init.a));
		assertFalse("the offer names the root it replaces under its"
				+ " confirmation key", Arrays.equals(underConfirmKey, init.a));
		assertTrue(RootEvolutionTestBed.sameRoot(alice, bob));
		assertEquals(1, alice.keys().getEpoch());
		assertFalse("the root that was replaced became the current one",
				Arrays.equals(b.getPending().getBytes(),
						alice.keys().getCurrent().getBytes()));
	}

	private static RootEvolutionRecord first(Device d, byte kind)
			throws Exception {
		synchronized (d.receivedRecords) {
			for (byte[] r : d.receivedRecords) {
				if (r[1] != kind) continue;
				RootEvolutionRecord decoded = RootEvolutionRecord.decode(r);
				assertNotNull(decoded);
				return decoded;
			}
		}
		throw new AssertionError("no record of kind " + kind);
	}

	private static byte[] asAnEarlierRelease(byte[] payload) {
		if (payload[1] == KIND_HELLO) {
			payload[payload.length - 1] &= FLAG_WANT_IDENTITY;
		} else if (payload[1] == KIND_INIT || payload[1] == KIND_RESP
				|| payload[1] == KIND_CONFIRM || payload[1] == KIND_DONE) {
			payload[0] = VERSION;
		}
		return payload;
	}

	private void assertUntouched(Device d, String where) {
		ContactRootKeys k = d.keys();
		assertEquals(where, 0, k.getEpoch());
		assertNull(where, k.getPending());
		assertTrue(where, Arrays.equals(pairingRoot.getBytes(),
				k.getCurrent().getBytes()));
	}

	private static ContactId peer(Device d) {
		return new ContactId(d.peerId);
	}

	@Test(timeout = 120_000)
	public void aPeerOfAnEarlierReleaseIsRefusedInEitherRole()
			throws Exception {
		for (boolean earlierAlice : new boolean[] {true, false}) {
			setUp();
			Device alice = alice();
			Device bob = bob();
			Device earlier = earlierAlice ? alice : bob;
			Device current = earlierAlice ? bob : alice;
			earlier.rewrite = RootEvolutionVersionTest::asAnEarlierRelease;
			String where = "earlier " + earlier.name;
			for (int dial = 0; dial < 2; dial++) {
				long started = System.currentTimeMillis();
				boolean exchanged = dial == 0 ? bed.exchange(alice, bob)
						: bed.exchange(bob, alice);
				assertFalse(where, exchanged);
				assertTrue(where + " closed at once",
						System.currentTimeMillis() - started < 15_000);
			}
			assertTrue(where, current.store.isUpdateRequired(peer(current)));
			assertEquals(where, 1, current.store.updateRequiredRaised.get());
			assertFalse(where, earlier.store.isUpdateRequired(peer(earlier)));
			assertTrue(where + " no record of the earlier phone arrives",
					current.received.isEmpty());
			assertTrue(where + " no record reaches the earlier phone",
					earlier.received.isEmpty());
			assertNoEvolutionRecord(earlier);
			assertNoEvolutionRecord(current);
			assertUntouched(alice, where);
			assertUntouched(bob, where);
			assertEquals(where, 0, alice.store.pendingStores.get());
			assertEquals(where, 0, bob.store.pendingStores.get());
			assertTrue(where, manager(current).recentlyStalled(current.peerId));
		}
	}

	@Test(timeout = 120_000)
	public void aContactThatUpdatesIsServedAgainAndNoLongerMarked()
			throws Exception {
		Device alice = alice();
		Device bob = bob();
		bob.rewrite = RootEvolutionVersionTest::asAnEarlierRelease;
		assertFalse(bed.exchange(alice, bob));
		assertTrue(alice.store.isUpdateRequired(peer(alice)));
		bob.rewrite = null;
		alice.receivedRecords.clear();
		bob.receivedRecords.clear();
		bed.passTime();
		assertTrue(bed.exchange(alice, bob));
		assertFalse(alice.store.isUpdateRequired(peer(alice)));
		assertTrue(RootEvolutionTestBed.sameRoot(alice, bob));
		assertEquals(1, alice.keys().getEpoch());
		assertOnly(evolutionVersions(alice), VERSION_SEPARATED);
		assertOnly(evolutionVersions(bob), VERSION_SEPARATED);
	}

	@Test(timeout = 120_000)
	public void aKnownContactThatGreetsAsAnEarlierReleaseIsGatedUntilItUpdates()
			throws Exception {
		Device alice = alice();
		Device bob = bob();
		assertTrue(bed.exchange(alice, bob));
		assertTrue(alice.store.peerRecordedAsEnforcing(peer(alice)));
		bob.rewrite = RootEvolutionVersionTest::asAnEarlierRelease;
		alice.receivedRecords.clear();
		bob.receivedRecords.clear();
		assertFalse(bed.exchange(alice, bob));
		assertTrue(alice.store.isUpdateRequired(peer(alice)));
		assertFalse(alice.store.peerRecordedAsEnforcing(peer(alice)));
		alice.received.clear();
		assertFalse(bed.exchange(bob, alice));
		assertTrue("no record before a separated greeting",
				alice.received.isEmpty());
		bob.rewrite = null;
		alice.receivedRecords.clear();
		bob.receivedRecords.clear();
		bed.passTime();
		assertTrue(bed.exchange(alice, bob));
		assertFalse(alice.store.isUpdateRequired(peer(alice)));
		assertTrue(alice.store.peerRecordedAsEnforcing(peer(alice)));
	}

	@Test(timeout = 120_000)
	public void aPeerThatHidesItsGreetingGetsNoRecordAndIsClosedAtTheDeadline()
			throws Exception {
		for (boolean silentAlice : new boolean[] {true, false}) {
			setUp();
			Device alice = alice();
			Device bob = bob();
			Device silent = silentAlice ? alice : bob;
			Device current = silentAlice ? bob : alice;
			manager(current).setTimings(1_500,
					RootEvolutionManager.LIVE_EVOLUTION_INTERVAL_MS);
			manager(alice).evolved(peer(alice), 0);
			manager(bob).evolved(peer(bob), 0);
			silent.withheld = KIND_HELLO;
			String where = "silent " + silent.name;
			RootEvolutionTestBed.Live live = bed.new Live(alice, bob);
			assertTrue(where + " the silent phone sends its records",
					live.await(() -> silent.connections.get() > 0, 10_000));
			long started = System.currentTimeMillis();
			while (live.isOpen()
					&& System.currentTimeMillis() - started < 15_000) {
				Thread.sleep(20);
			}
			assertFalse(where + " the deadline closed the connection",
					live.isOpen());
			live.close();
			assertTrue(where + " records sent before a greeting are dropped",
					current.received.isEmpty());
			assertTrue(where + " nothing is sent before a greeting",
					silent.received.isEmpty());
			assertFalse(where, current.store.isUpdateRequired(peer(current)));
			assertTrue(where, manager(current).recentlyStalled(current.peerId));
			assertUntouched(alice, where);
			assertUntouched(bob, where);
		}
	}

	@Test(timeout = 300_000)
	public void aVersionLoweredInTransitIsRefusedAndNeverDowngrades()
			throws Exception {
		Object[][] cases = {
				{"alice", KIND_INIT},
				{"bob", KIND_RESP},
				{"alice", KIND_CONFIRM},
				{"bob", KIND_DONE},
		};
		for (Object[] c : cases) {
			setUp();
			Device alice = alice();
			Device bob = bob();
			byte kind = (Byte) c[1];
			Device lowering = c[0].equals("alice") ? alice : bob;
			lowering.rewrite = payload -> {
				if (payload[1] == kind) payload[0] = VERSION;
				return payload;
			};
			String where = "lowered " + kind;
			Device receiver = lowering == alice ? bob : alice;
			bed.connect(alice, bob, () -> receiver.handledKinds.contains(kind));
			lowering.rewrite = null;
			assertTrue(where, evolutionVersions(receiver).contains(VERSION));
			assertEquals(where + " nothing was promoted on a version 2 record",
					0, receiver.keys().getEpoch());
			if (kind == KIND_INIT || kind == KIND_RESP) {
				assertEquals(where + " nothing was stored on a version 2"
						+ " record", 0, receiver.store.pendingStores.get());
			}
			List<Byte> sent = evolutionVersions(lowering);
			assertFalse(where + " the other side never answered in version 2",
					sent.contains(VERSION));
			alice.receivedRecords.clear();
			bob.receivedRecords.clear();
			settle(alice, bob, where);
			assertOnly(evolutionVersions(alice), VERSION_SEPARATED);
			assertOnly(evolutionVersions(bob), VERSION_SEPARATED);
		}
	}

	private List<byte[]> started(Device d, ZwfControlHandler[] handler) {
		return started(d, handler, new byte[RootEvolutionRecord.MAC_LENGTH]);
	}

	private List<byte[]> started(Device d, ZwfControlHandler[] handler,
			byte[] peerPendingId) {
		List<byte[]> sent = new ArrayList<>();
		ZwfControlHandler h = manager(d).newEvolution(peer(d), d.alice);
		h.start(ZwfControlHandler.eager(r -> {
			synchronized (sent) {
				sent.add(r.clone());
			}
		}));
		h.onRecord(RootEvolutionRecord.hello(0, peerPendingId,
				(byte) (FLAG_SEPARATED_EVOLUTION | FLAG_ENFORCES_EVOLUTION)));
		handler[0] = h;
		return sent;
	}

	private static List<Byte> kinds(List<byte[]> sent) {
		List<Byte> kinds = new ArrayList<>();
		synchronized (sent) {
			for (byte[] r : sent) kinds.add(r[1]);
		}
		return kinds;
	}

	private static byte[] earlier(byte[] separated) {
		byte[] r = separated.clone();
		r[0] = VERSION;
		return r;
	}

	@Test(timeout = 120_000)
	public void versionTwoRecordsAreRefusedAlsoForAVersionTwoPendingRoot()
			throws Exception {
		RootEvolutionCrypto crypto = new RootEvolutionCrypto(bed.crypto);
		SecretKey pending = bed.randomKey();
		SecretKey legacyKey = crypto.legacyConfirmKey(pending);

		Device bob = bob();
		bob.resetKeys(new ContactRootKeys(0, copy(pairingRoot), copy(pending),
				false));
		ZwfControlHandler[] bobHandler = new ZwfControlHandler[1];
		List<byte[]> bobSent = started(bob, bobHandler);
		int stores = bob.store.pendingStores.get();
		byte[] id = crypto.pendingIdWith(legacyKey, 1);
		bobHandler[0].onRecord(earlier(RootEvolutionRecord.init(
				VERSION_SEPARATED, 0, id,
				bed.crypto.generateAgreementKeyPair().getPublic().getEncoded(),
				bed.mlKem.generateKeyPair().getEncapsulationKey())));
		bobHandler[0].onRecord(earlier(RootEvolutionRecord.confirm(
				VERSION_SEPARATED, 0,
				crypto.initiatorConfirmWith(legacyKey, 1))));
		assertEquals(stores, bob.store.pendingStores.get());
		assertFalse(kinds(bobSent).contains(KIND_RESP));
		assertFalse(kinds(bobSent).contains(KIND_DONE));
		assertEquals("a version 2 confirmation never promotes", 0,
				bob.keys().getEpoch());
		assertTrue(Arrays.equals(pending.getBytes(),
				bob.keys().getPending().getBytes()));
		bobHandler[0].close();

		Device alice = alice();
		alice.resetKeys(new ContactRootKeys(0, copy(pairingRoot),
				copy(pending), true));
		ZwfControlHandler[] aliceHandler = new ZwfControlHandler[1];
		List<byte[]> aliceSent = started(alice, aliceHandler, id);
		aliceHandler[0].onRecord(earlier(RootEvolutionRecord.done(
				VERSION_SEPARATED, 0, crypto.responderDoneWith(legacyKey, 1))));
		aliceHandler[0].onRecord(earlier(RootEvolutionRecord.resp(
				VERSION_SEPARATED, 0,
				bed.crypto.generateAgreementKeyPair().getPublic().getEncoded(),
				new byte[1088], crypto.responderConfirmWith(legacyKey, 1))));
		assertEquals("a version 2 done never promotes", 0,
				alice.keys().getEpoch());
		assertFalse(kinds(aliceSent).contains(KIND_CONFIRM));
		assertNotNull(alice.keys().getPending());
		aliceHandler[0].close();
	}

	@Test(timeout = 120_000)
	public void evolutionRecordsBeforeTheGreetingAreIgnored() throws Exception {
		Device bob = bob();
		List<byte[]> sent = new ArrayList<>();
		ZwfControlHandler h = manager(bob).newEvolution(peer(bob), false);
		h.start(ZwfControlHandler.eager(r -> {
			synchronized (sent) {
				sent.add(r.clone());
			}
		}));
		byte[] init = RootEvolutionRecord.init(VERSION_SEPARATED, 0,
				new byte[RootEvolutionRecord.MAC_LENGTH],
				bed.crypto.generateAgreementKeyPair().getPublic().getEncoded(),
				bed.mlKem.generateKeyPair().getEncapsulationKey());
		int stores = bob.store.pendingStores.get();
		h.onRecord(init);
		assertEquals("an offer before the greeting was answered", stores,
				bob.store.pendingStores.get());
		assertFalse(kinds(sent).contains(KIND_RESP));
		assertFalse(h.acceptsUserRecords());
		assertTrue(h.holdsUserRecords());
		h.onRecord(RootEvolutionRecord.hello(0,
				new byte[RootEvolutionRecord.MAC_LENGTH],
				(byte) (FLAG_SEPARATED_EVOLUTION | FLAG_ENFORCES_EVOLUTION)));
		assertTrue(h.acceptsUserRecords());
		h.onRecord(init);
		assertTrue("an offer after the greeting was not answered",
				kinds(sent).contains(KIND_RESP));
		assertEquals(stores + 1, bob.store.pendingStores.get());
		h.close();
		assertUntouchedCurrent(bob);
	}

	private void assertUntouchedCurrent(Device d) {
		assertEquals(0, d.keys().getEpoch());
		assertTrue(Arrays.equals(pairingRoot.getBytes(),
				d.keys().getCurrent().getBytes()));
	}

	private void completeWithoutTime(Device alice, Device bob,
			boolean aliceDials, String where) throws Exception {
		for (int i = 0; i < 6; i++) {
			if (RootEvolutionTestBed.sameRoot(alice, bob)) break;
			if (aliceDials == (i % 2 == 0)) bed.exchange(alice, bob);
			else bed.exchange(bob, alice);
		}
		assertTrue(where, RootEvolutionTestBed.sameRoot(alice, bob));
	}

	@Test(timeout = 120_000)
	public void aVersionTwoPendingRootStoredBeforeTheUpdateIsCompleted()
			throws Exception {
		for (boolean aliceDials : new boolean[] {true, false}) {
			setUp();
			SecretKey pending = bed.randomKey();
			Device alice = alice();
			Device bob = bob();
			alice.resetKeys(new ContactRootKeys(0, copy(pairingRoot),
					copy(pending), true));
			bob.resetKeys(new ContactRootKeys(0, copy(pairingRoot),
					copy(pending), false));
			String where = aliceDials ? "alice dials" : "bob dials";
			completeWithoutTime(alice, bob, aliceDials, where);
			assertEquals(where, 1, alice.keys().getEpoch());
			assertTrue(where + " the stored root became the current one",
					Arrays.equals(pending.getBytes(),
							alice.keys().getCurrent().getBytes()));
			assertNoEvolutionRecord(alice);
			assertNoEvolutionRecord(bob);
			settle(alice, bob, where);
			assertOnly(evolutionVersions(alice), VERSION_SEPARATED);
			assertOnly(evolutionVersions(bob), VERSION_SEPARATED);
		}
	}

	@Test(timeout = 120_000)
	public void aVersionTwoRootTheResponderAlreadyUsesIsCompletedByItsStream()
			throws Exception {
		SecretKey pending = bed.randomKey();
		Device alice = alice();
		Device bob = bob();
		alice.resetKeys(new ContactRootKeys(0, copy(pairingRoot),
				copy(pending), true));
		bob.resetKeys(new ContactRootKeys(1, copy(pending), null, false));
		manager(alice).evolved(peer(alice), 0);
		manager(bob).evolved(peer(bob), 0);
		completeWithoutTime(alice, bob, false, "bob promoted");
		assertEquals(1, alice.keys().getEpoch());
		assertTrue(Arrays.equals(pending.getBytes(),
				alice.keys().getCurrent().getBytes()));
		assertNoEvolutionRecord(alice);
		assertNoEvolutionRecord(bob);
	}

	@Test(timeout = 120_000)
	public void anUnconfirmedVersionTwoRootIsReplacedByAVersionThreeOffer()
			throws Exception {
		SecretKey pending = bed.randomKey();
		Device alice = alice();
		Device bob = bob();
		bob.resetKeys(new ContactRootKeys(0, copy(pairingRoot), copy(pending),
				false));
		RootEvolutionCrypto crypto = new RootEvolutionCrypto(bed.crypto);
		byte[] legacyId = crypto.pendingIdWith(
				crypto.legacyConfirmKey(pending), 1);
		assertTrue(bed.exchange(alice, bob));
		RootEvolutionRecord init = first(bob, KIND_INIT);
		assertEquals(VERSION_SEPARATED, init.version);
		assertTrue("the offer names the stored root",
				Arrays.equals(legacyId, init.a));
		assertTrue(RootEvolutionTestBed.sameRoot(alice, bob));
		assertEquals(1, alice.keys().getEpoch());
		assertFalse(Arrays.equals(pending.getBytes(),
				alice.keys().getCurrent().getBytes()));
		assertOnly(evolutionVersions(alice), VERSION_SEPARATED);
		assertOnly(evolutionVersions(bob), VERSION_SEPARATED);
	}

	@Test(timeout = 600_000)
	public void anEvolutionCutOffAtAnyStepRecovers() throws Exception {
		Object[][] cuts = {
				{"alice", KIND_HELLO},
				{"bob", KIND_HELLO},
				{"alice", KIND_INIT},
				{"bob", KIND_RESP},
				{"alice", KIND_CONFIRM},
				{"bob", KIND_DONE},
		};
		for (Object[] c : cuts) {
			setUp();
			Device alice = alice();
			Device bob = bob();
			String where = "cut " + c[0] + " kind " + c[1];
			Device cutter = c[0].equals("alice") ? alice : bob;
			Cut cut = new Cut((String) c[0], (Byte) c[1]);
			cutter.cut = cut;
			bed.connect(alice, bob, () -> cut.fired);
			assertTrue(where, cut.fired);
			cutter.cut = null;
			settle(alice, bob, where);
			assertOnly(evolutionVersions(alice), VERSION_SEPARATED);
			assertOnly(evolutionVersions(bob), VERSION_SEPARATED);
		}
	}

	private static SecretKey copy(SecretKey k) {
		return new SecretKey(k.getBytes().clone());
	}
}
