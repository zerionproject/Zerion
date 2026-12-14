package org.zerionproject.core.contact;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.UnsupportedVersionException;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.contact.HandshakeManager.HandshakeResult;
import org.zerionproject.core.api.contact.PendingContact;
import org.zerionproject.core.api.contact.PendingContactId;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.db.TransactionManager;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.api.record.Record;
import org.zerionproject.core.api.record.RecordReader;
import org.zerionproject.core.api.record.RecordReaderFactory;
import org.zerionproject.core.api.record.RecordWriter;
import org.zerionproject.core.api.record.RecordWriterFactory;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.test.DbExpectations;
import org.zerionproject.core.test.TestSecureRandomProvider;
import org.zerionproject.core.test.TestStreamWriter;
import org.jmock.Mockery;
import org.jmock.lib.concurrent.Synchroniser;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BiFunction;

import javax.annotation.Nullable;

import static org.zerionproject.core.api.Bytes.compare;
import static org.zerionproject.core.api.contact.HandshakeLinkConstants.HYBRID_COMMITMENT_LABEL;
import static org.zerionproject.core.contact.HandshakeConstants.ALICE_PROOF_LABEL;
import static org.zerionproject.core.contact.HandshakeConstants.BOB_PROOF_LABEL;
import static org.zerionproject.core.contact.EarlierLinkPeer.NO_MINOR_VERSION_RECORD;
import static org.zerionproject.core.contact.HandshakeConstants.CONFIRMATION_KEY_LABEL;
import static org.zerionproject.core.contact.HandshakeConstants.EXCHANGE_KEY_LABEL;
import static org.zerionproject.core.contact.HandshakeConstants.KCI_MINOR_VERSION;
import static org.zerionproject.core.contact.HandshakeConstants.KEY_SEPARATION_MINOR_VERSION;
import static org.zerionproject.core.contact.HandshakeConstants.PROTOCOL_MINOR_VERSION;
import static org.zerionproject.core.contact.HandshakeConstants.ROOT_KEY_LABEL;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_KEM_CIPHERTEXT;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_MINOR_VERSION;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_MODE3_CAPABILITY;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_PROOF_OF_OWNERSHIP;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_STATIC_KEM_CIPHERTEXT;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HandshakeKeySeparationTest {

	private static final String HANDSHAKE_SECRET_LABEL =
			"org.zerionproject.core.handshake/HYBRID_MASTER_KEY_KCI_V4";

	private final Mockery context = new Mockery() {{
		setThreadingPolicy(new Synchroniser());
	}};
	private final Transaction txn = new Transaction(null, true);
	private int mockSerial = 0;

	private CryptoComponent crypto;
	private PendingContactFactoryImpl pendingContactFactory;
	private RecordReaderFactory recordReaderFactory;
	private RecordWriterFactory recordWriterFactory;

	@Before
	public void setUp() throws Exception {
		Class<?> cryptoImpl = Class.forName(
				"org.zerionproject.core.crypto.CryptoComponentImpl");
		Constructor<?> cc = cryptoImpl.getDeclaredConstructor(
				Class.forName(
						"org.zerionproject.core.api.system.SecureRandomProvider"),
				Class.forName("org.zerionproject.core.crypto.PasswordBasedKdf"));
		cc.setAccessible(true);
		crypto = (CryptoComponent) cc.newInstance(
				new TestSecureRandomProvider(), null);
		Clock clock = new Clock() {
			@Override
			public long currentTimeMillis() {
				return System.currentTimeMillis();
			}

			@Override
			public void sleep(long ms) throws InterruptedException {
				Thread.sleep(ms);
			}
		};
		pendingContactFactory = new PendingContactFactoryImpl(crypto, clock);
		recordReaderFactory = (RecordReaderFactory) newInstance(
				"org.zerionproject.core.record.RecordReaderFactoryImpl");
		recordWriterFactory = (RecordWriterFactory) newInstance(
				"org.zerionproject.core.record.RecordWriterFactoryImpl");
	}

	private static Object newInstance(String className) throws Exception {
		Constructor<?> c = Class.forName(className).getDeclaredConstructor();
		c.setAccessible(true);
		return c.newInstance();
	}

	private static final class KeyUse {
		final String method;
		@Nullable
		final String label;
		final byte[] key;

		KeyUse(String method, @Nullable String label, byte[] key) {
			this.method = method;
			this.label = label;
			this.key = key;
		}
	}

	static final class Recorder {
		final List<KeyUse> keysUsed =
				Collections.synchronizedList(new ArrayList<>());
		final List<KeyUse> keysDerived =
				Collections.synchronizedList(new ArrayList<>());
		final List<SecretKey> derivedObjects =
				Collections.synchronizedList(new ArrayList<>());
		final List<KeyPair> keyPairs =
				Collections.synchronizedList(new ArrayList<>());

		@Nullable
		byte[] derived(String label) {
			synchronized (keysDerived) {
				for (KeyUse u : keysDerived) {
					if (label.equals(u.label)) return u.key;
				}
			}
			return null;
		}

		boolean usedAsKey(byte[] key) {
			synchronized (keysUsed) {
				for (KeyUse u : keysUsed) {
					if (Arrays.equals(u.key, key)) return true;
				}
			}
			return false;
		}
	}

	private CryptoComponent recording(Recorder recorder) {
		return (CryptoComponent) Proxy.newProxyInstance(
				CryptoComponent.class.getClassLoader(),
				new Class<?>[] {CryptoComponent.class},
				(proxy, method, args) -> {
					String label = null;
					if (args != null) {
						for (Object a : args) {
							if (a instanceof String && label == null) {
								label = (String) a;
							}
						}
						for (Object a : args) {
							if (a instanceof SecretKey) {
								recorder.keysUsed.add(new KeyUse(
										method.getName(), label,
										((SecretKey) a).getBytes().clone()));
							}
						}
					}
					Object result;
					try {
						result = method.invoke(crypto, args);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
					if (result instanceof SecretKey) {
						recorder.keysDerived.add(new KeyUse(method.getName(),
								label, ((SecretKey) result).getBytes().clone()));
						recorder.derivedObjects.add((SecretKey) result);
					}
					if (result instanceof KeyPair) {
						recorder.keyPairs.add((KeyPair) result);
					}
					return result;
				});
	}

	static final class Party {
		final KeyPair keys;
		final PendingContactId peer;
		final HandshakeManagerImpl manager;
		final Recorder recorder;
		final boolean alice;

		Party(KeyPair keys, PendingContactId peer,
				HandshakeManagerImpl manager, Recorder recorder,
				boolean alice) {
			this.alice = alice;
			this.keys = keys;
			this.peer = peer;
			this.manager = manager;
			this.recorder = recorder;
		}
	}

	static final class Outcome {
		@Nullable
		volatile HandshakeResult first, second;
		@Nullable
		volatile Throwable firstError, secondError;
		final List<Record> fromFirst =
				Collections.synchronizedList(new ArrayList<>());
		final List<Record> fromSecond =
				Collections.synchronizedList(new ArrayList<>());
	}

	private Party party(KeyPair ourKeys, KeyPair theirKeys, String name)
			throws Exception {
		PendingContact pending = pendingContactFactory.createPendingContact(
				pendingContactFactory.createHandshakeLink(
						theirKeys.getPublic()), name);
		String prefix = name + "-" + (mockSerial++) + "-";
		TransactionManager db =
				context.mock(TransactionManager.class, prefix + "db");
		IdentityManager identityManager =
				context.mock(IdentityManager.class, prefix + "identity");
		ContactManager contactManager =
				context.mock(ContactManager.class, prefix + "contacts");
		context.checking(new DbExpectations() {{
			allowing(db).transactionWithResult(with(true),
					withDbCallable(txn));
			allowing(contactManager).getPendingContact(txn, pending.getId());
			will(returnValue(pending));
			allowing(contactManager).getPendingContactOurKeys(txn,
					pending.getId());
			will(returnValue(null));
			allowing(identityManager).getHybridHandshakeKeys(txn);
			will(returnValue(ourKeys));
		}});
		Recorder recorder = new Recorder();
		CryptoComponent c = recording(recorder);
		return new Party(ourKeys, pending.getId(),
				new HandshakeManagerImpl(db, identityManager, contactManager,
						new HandshakeCryptoImpl(c), c, pendingContactFactory,
						recordReaderFactory, recordWriterFactory),
				recorder, hasAliceRole(ourKeys, theirKeys));
	}

	private EarlierLinkPeer earlierPeer(KeyPair ourKeys, KeyPair theirKeys,
			int minor) throws Exception {
		PendingContact pending = pendingContactFactory.createPendingContact(
				pendingContactFactory.createHandshakeLink(
						theirKeys.getPublic()), "earlier");
		return new EarlierLinkPeer(crypto, recordReaderFactory,
				recordWriterFactory, ourKeys,
				pending.getPublicKey().getEncoded(), minor);
	}

	interface Endpoint {
		@Nullable
		HandshakeResult handshake(InputStream in, OutputStream out)
				throws Exception;
	}

	private static Endpoint endpoint(Party p) {
		return (in, out) -> p.manager.handshake(p.peer, in,
				new TestStreamWriter(out));
	}

	private static Endpoint endpoint(EarlierLinkPeer p) {
		return (in, out) -> {
			p.handshake(in, out);
			return null;
		};
	}

	private KeyPair[] keysWithRoles(boolean firstIsAlice) {
		while (true) {
			KeyPair a = crypto.generateHybridAgreementKeyPair();
			KeyPair b = crypto.generateHybridAgreementKeyPair();
			if (hasAliceRole(a, b) == firstIsAlice) {
				return new KeyPair[] {a, b};
			}
		}
	}

	interface Mutator extends BiFunction<Record, Boolean, List<Record>> {
	}

	static final Mutator PASS =
			(r, fromAliceRole) -> Collections.singletonList(r);

	private void relay(InputStream from, OutputStream to, List<Record> seen,
			Mutator mutator, boolean fromAliceRole) {
		try {
			RecordReader r = recordReaderFactory.createRecordReader(from, false);
			RecordWriter w = recordWriterFactory.createRecordWriter(to, false);
			Record rec;
			while ((rec = r.readRecord()) != null) {
				seen.add(rec);
				for (Record out : mutator.apply(rec, fromAliceRole)) {
					w.writeRecord(out);
					w.flush();
				}
			}
		} catch (IOException ignored) {
		} finally {
			try {
				to.close();
			} catch (IOException ignored) {
			}
		}
	}

	private boolean hasAliceRole(KeyPair ours, KeyPair theirs) {
		return compare(crypto.hash(HYBRID_COMMITMENT_LABEL,
						ours.getPublic().getEncoded()),
				crypto.hash(HYBRID_COMMITMENT_LABEL,
						theirs.getPublic().getEncoded())) < 0;
	}

	private Outcome run(Endpoint first, Endpoint second, boolean firstIsAlice,
			Mutator mutator) throws Exception {
		PipedOutputStream firstOut = new PipedOutputStream();
		PipedInputStream relayFromFirst = new PipedInputStream(firstOut, 1 << 20);
		PipedOutputStream relayToSecond = new PipedOutputStream();
		PipedInputStream secondIn = new PipedInputStream(relayToSecond, 1 << 20);
		PipedOutputStream secondOut = new PipedOutputStream();
		PipedInputStream relayFromSecond =
				new PipedInputStream(secondOut, 1 << 20);
		PipedOutputStream relayToFirst = new PipedOutputStream();
		PipedInputStream firstIn = new PipedInputStream(relayToFirst, 1 << 20);
		Outcome o = new Outcome();
		Thread t1 = new Thread(() -> {
			try {
				o.first = first.handshake(firstIn, firstOut);
			} catch (Throwable t) {
				o.firstError = t;
			} finally {
				closeQuietly(firstOut);
			}
		});
		Thread t2 = new Thread(() -> {
			try {
				o.second = second.handshake(secondIn, secondOut);
			} catch (Throwable t) {
				o.secondError = t;
			} finally {
				closeQuietly(secondOut);
			}
		});
		Thread r1 = new Thread(() -> relay(relayFromFirst, relayToSecond,
				o.fromFirst, mutator, firstIsAlice));
		Thread r2 = new Thread(() -> relay(relayFromSecond, relayToFirst,
				o.fromSecond, mutator, !firstIsAlice));
		t1.start();
		t2.start();
		r1.start();
		r2.start();
		t1.join(60_000);
		t2.join(60_000);
		closeQuietly(firstOut);
		closeQuietly(secondOut);
		r1.join(10_000);
		r2.join(10_000);
		assertTrue(!t1.isAlive() && !t2.isAlive());
		return o;
	}

	private static void closeQuietly(OutputStream out) {
		try {
			out.close();
		} catch (IOException ignored) {
		}
	}

	Outcome pair(Mutator mutator, Party[] parties) throws Exception {
		KeyPair a = crypto.generateHybridAgreementKeyPair();
		KeyPair b = crypto.generateHybridAgreementKeyPair();
		parties[0] = party(a, b, "first");
		parties[1] = party(b, a, "second");
		return run(endpoint(parties[0]), endpoint(parties[1]),
				parties[0].alice, mutator);
	}

	private static void assertPaired(Outcome o) {
		assertNull(String.valueOf(o.firstError), o.firstError);
		assertNull(String.valueOf(o.secondError), o.secondError);
		assertNotNull(o.first);
		assertNotNull(o.second);
		assertArrayEquals(o.first.getRootKey().getBytes(),
				o.second.getRootKey().getBytes());
		assertArrayEquals(o.first.getExchangeKey().getBytes(),
				o.second.getExchangeKey().getBytes());
		assertTrue(o.first.isAlice() != o.second.isAlice());
		assertTrue(o.first.isMode3Capable() && o.second.isMode3Capable());
	}

	private static void assertRefusedAsTooOld(@Nullable Throwable error) {
		assertTrue("expected a too-old refusal, got " + error,
				error instanceof UnsupportedVersionException);
		assertTrue(((UnsupportedVersionException) error).isTooOld());
	}

	private static void assertNothingDerivedAndEphemeralCleared(Party party) {
		assertTrue("a key was derived by a refused handshake",
				party.recorder.derivedObjects.isEmpty());
		assertTrue("a key was used by a refused handshake",
				party.recorder.keysUsed.isEmpty());
		assertEquals(1, party.recorder.keyPairs.size());
		for (byte b : party.recorder.keyPairs.get(0).getPrivate()
				.getEncoded()) {
			assertEquals("the ephemeral private key survived a refusal", 0,
					b);
		}
	}

	private static void assertEveryDerivedKeyWiped(Party party) {
		assertFalse(party.recorder.derivedObjects.isEmpty());
		synchronized (party.recorder.derivedObjects) {
			for (SecretKey k : party.recorder.derivedObjects) {
				assertTrue("a handshake key survived a failed handshake",
						wiped(k));
			}
		}
	}

	@Nullable
	private static byte[] payloadOf(List<Record> records, byte type) {
		synchronized (records) {
			for (Record r : records) {
				if (r.getRecordType() == type) return r.getPayload();
			}
		}
		return null;
	}

	private static int count(List<Record> records, byte type) {
		int n = 0;
		synchronized (records) {
			for (Record r : records) if (r.getRecordType() == type) n++;
		}
		return n;
	}

	private static byte[] minorSent(List<Record> records) {
		byte[] p = payloadOf(records, RECORD_TYPE_MINOR_VERSION);
		assertNotNull(p);
		return p;
	}

	private static Mutator replacingMinorVersion(boolean fromAlice,
			byte replacement) {
		return (r, fromAliceRole) -> {
			if (r.getRecordType() == RECORD_TYPE_MINOR_VERSION
					&& fromAliceRole == fromAlice) {
				return Collections.singletonList(new Record(
						r.getProtocolVersion(), r.getRecordType(),
						new byte[] {replacement}));
			}
			return Collections.singletonList(r);
		};
	}

	@Test
	public void theOnlyMinorVersionThisSideSpeaksIsTheSeparatedOne() {
		assertEquals(5, PROTOCOL_MINOR_VERSION);
		assertEquals(PROTOCOL_MINOR_VERSION, KEY_SEPARATION_MINOR_VERSION);
	}

	@Test(timeout = 120_000)
	public void currentPeersSeparateTheRootFromTheHandshakeKeys()
			throws Exception {
		Party[] p = new Party[2];
		Outcome o = pair(PASS, p);
		assertPaired(o);
		assertArrayEquals(new byte[] {5}, minorSent(o.fromFirst));
		assertArrayEquals(new byte[] {5}, minorSent(o.fromSecond));
		byte[] root = o.first.getRootKey().getBytes();
		byte[] exchange = o.first.getExchangeKey().getBytes();
		assertFalse(Arrays.equals(root, exchange));
		assertTrue(o.first.getRootKey() != o.first.getExchangeKey());

		boolean firstIsAlice = o.first.isAlice();
		for (int i = 0; i < 2; i++) {
			Party party = p[i];
			boolean alice = (i == 0) == firstIsAlice;
			byte[] confirmation = party.recorder.derived(CONFIRMATION_KEY_LABEL);
			assertNotNull(confirmation);
			assertArrayEquals(root, party.recorder.derived(ROOT_KEY_LABEL));
			assertArrayEquals(exchange,
					party.recorder.derived(EXCHANGE_KEY_LABEL));
			assertFalse(Arrays.equals(root, confirmation));
			assertFalse(Arrays.equals(exchange, confirmation));
			byte[] proof = payloadOf(i == 0 ? o.fromFirst : o.fromSecond,
					RECORD_TYPE_PROOF_OF_OWNERSHIP);
			assertNotNull(proof);
			String label = alice ? ALICE_PROOF_LABEL : BOB_PROOF_LABEL;
			assertArrayEquals("the proof is a MAC under the confirmation key",
					crypto.mac(label, new SecretKey(confirmation.clone())),
					proof);
			assertFalse(Arrays.equals(proof,
					crypto.mac(label, new SecretKey(root.clone()))));
			byte[] secret = party.recorder.derived(HANDSHAKE_SECRET_LABEL);
			assertNotNull(secret);
			assertFalse("the proof is a MAC under the handshake secret",
					Arrays.equals(proof,
							crypto.mac(label, new SecretKey(secret.clone()))));
			assertFalse(Arrays.equals(root, secret));
			assertFalse(Arrays.equals(exchange, secret));
			byte[] cap = payloadOf(i == 0 ? o.fromFirst : o.fromSecond,
					RECORD_TYPE_MODE3_CAPABILITY);
			assertNotNull(cap);
			assertArrayEquals(crypto.mac(
							"org.zerionproject/MODE3_CAPABILITY_MAC",
							new SecretKey(confirmation.clone()), new byte[] {1}),
					Arrays.copyOfRange(cap, 1, cap.length));
		}
	}

	@Test(timeout = 120_000)
	public void theRootIsNeverAKeyOrAWireValueDuringTheHandshake()
			throws Exception {
		Party[] p = new Party[2];
		Outcome o = pair(PASS, p);
		assertPaired(o);
		byte[] root = o.first.getRootKey().getBytes();
		byte[] exchange = o.first.getExchangeKey().getBytes();
		for (Party party : p) {
			assertFalse("the root was used as a key during the handshake",
					party.recorder.usedAsKey(root));
			assertFalse("the exchange key was used during the handshake",
					party.recorder.usedAsKey(exchange));
		}
		List<Record> all = new ArrayList<>(o.fromFirst);
		all.addAll(o.fromSecond);
		for (Record r : all) {
			assertFalse(contains(r.getPayload(), root));
			assertFalse(contains(r.getPayload(), exchange));
		}
	}

	@Test(timeout = 600_000)
	public void anEarlierPeerIsRefusedInBothRoles() throws Exception {
		int[] minors = {4, 3, 2, 0, NO_MINOR_VERSION_RECORD};
		for (int minor : minors) {
			for (int role = 0; role < 2; role++) {
				boolean currentIsAlice = role == 0;
				KeyPair[] keys = keysWithRoles(currentIsAlice);
				Party current = party(keys[0], keys[1], "current");
				EarlierLinkPeer earlier =
						earlierPeer(keys[1], keys[0], minor);
				assertEquals(!currentIsAlice, earlier.hasAliceRole());
				Outcome o = run(endpoint(current), endpoint(earlier),
						currentIsAlice, PASS);
				String what = "minor " + minor + ", current side is "
						+ (currentIsAlice ? "Alice" : "Bob");
				assertNull(what, o.first);
				assertRefusedAsTooOld(o.firstError);
				assertNotNull(what, o.secondError);
				assertNull(what, earlier.getSecret());
				assertNothingDerivedAndEphemeralCleared(current);
				assertEquals(what, 0,
						count(o.fromFirst, RECORD_TYPE_KEM_CIPHERTEXT));
				assertEquals(what, 0, count(o.fromFirst,
						RECORD_TYPE_STATIC_KEM_CIPHERTEXT));
				assertEquals(what, 0,
						count(o.fromFirst, RECORD_TYPE_PROOF_OF_OWNERSHIP));
				if (currentIsAlice) {
					assertArrayEquals(what, new byte[] {5},
							minorSent(o.fromFirst));
					assertEquals(what, 5, earlier.getMinorVersionSeen());
					assertEquals(what, 3, o.fromFirst.size());
				} else {
					assertEquals(what, 1, o.fromFirst.size());
					assertEquals(what, 0,
							count(o.fromFirst, RECORD_TYPE_MINOR_VERSION));
				}
			}
		}
	}

	@Test(timeout = 240_000)
	public void loweringTheAnnouncedMinorVersionInTransitIsRefused()
			throws Exception {
		for (int direction = 0; direction < 2; direction++) {
			boolean fromAlice = direction == 0;
			Party[] p = new Party[2];
			Outcome o = pair(replacingMinorVersion(fromAlice,
					KCI_MINOR_VERSION), p);
			assertNull("a downgraded handshake completed", o.first);
			assertNull("a downgraded handshake completed", o.second);
			assertNotNull(o.firstError);
			assertNotNull(o.secondError);
			boolean firstIsAlice = p[0].alice;
			Party refusing = firstIsAlice == fromAlice ? p[1] : p[0];
			assertRefusedAsTooOld(firstIsAlice == fromAlice
					? o.secondError : o.firstError);
			assertNothingDerivedAndEphemeralCleared(refusing);
			for (Party party : p) {
				assertTrue(party.recorder.derivedObjects.isEmpty());
			}
		}
	}

	@Test(timeout = 240_000)
	public void strippingTheMinorVersionInTransitIsRefused() throws Exception {
		for (int direction = 0; direction < 2; direction++) {
			boolean fromAlice = direction == 0;
			Mutator strip = (r, fromAliceRole) -> {
				if (r.getRecordType() == RECORD_TYPE_MINOR_VERSION
						&& fromAliceRole == fromAlice) {
					return Collections.emptyList();
				}
				return Collections.singletonList(r);
			};
			Party[] p = new Party[2];
			Outcome o = pair(strip, p);
			assertNull(o.first);
			assertNull(o.second);
			assertNotNull(o.firstError);
			assertNotNull(o.secondError);
			boolean firstIsAlice = p[0].alice;
			Party refusing = firstIsAlice == fromAlice ? p[1] : p[0];
			assertRefusedAsTooOld(firstIsAlice == fromAlice
					? o.secondError : o.firstError);
			assertNothingDerivedAndEphemeralCleared(refusing);
		}
	}

	@Test(timeout = 240_000)
	public void raisingAnEarlierPeersMinorVersionInTransitYieldsNoKeys()
			throws Exception {
		for (int role = 0; role < 2; role++) {
			boolean currentIsAlice = role == 0;
			KeyPair[] keys = keysWithRoles(currentIsAlice);
			Party current = party(keys[0], keys[1], "current");
			EarlierLinkPeer earlier = earlierPeer(keys[1], keys[0],
					KCI_MINOR_VERSION);
			Outcome o = run(endpoint(current), endpoint(earlier),
					currentIsAlice, replacingMinorVersion(!currentIsAlice,
							PROTOCOL_MINOR_VERSION));
			assertNull(o.first);
			assertTrue("expected a format error, got " + o.firstError,
					o.firstError instanceof FormatException);
			assertNotNull(o.secondError);
			assertNull(earlier.getSecret());
			assertArrayEquals(new byte[] {5}, minorSent(o.fromFirst));
			assertArrayEquals(new byte[] {KCI_MINOR_VERSION},
					minorSent(o.fromSecond));
			assertEveryDerivedKeyWiped(current);
		}
	}

	private static boolean wiped(SecretKey k) {
		for (byte b : k.getBytes()) if (b != 0) return false;
		return true;
	}

	@Test(timeout = 240_000)
	public void everyHandshakeKeyIsWipedWhenTheHandshakeFails()
			throws Exception {
		for (int direction = 0; direction < 2; direction++) {
			boolean fromAlice = direction == 0;
			Mutator corruptProof = (r, fromAliceRole) -> {
				if (r.getRecordType() == RECORD_TYPE_PROOF_OF_OWNERSHIP
						&& fromAliceRole == fromAlice) {
					byte[] proof = r.getPayload().clone();
					proof[0] ^= 1;
					return Collections.singletonList(new Record(
							r.getProtocolVersion(), r.getRecordType(), proof));
				}
				return Collections.singletonList(r);
			};
			Party[] p = new Party[2];
			Outcome o = pair(corruptProof, p);
			assertNull(o.first);
			assertNull(o.second);
			for (Party party : p) assertEveryDerivedKeyWiped(party);
		}
	}

	@Test(timeout = 120_000)
	public void theConfirmationKeyAndTheSecretAreWipedAfterAHandshake()
			throws Exception {
		Party[] p = new Party[2];
		Outcome o = pair(PASS, p);
		assertPaired(o);
		for (Party party : p) {
			int checked = 0;
			synchronized (party.recorder.keysDerived) {
				for (int i = 0; i < party.recorder.keysDerived.size(); i++) {
					String label = party.recorder.keysDerived.get(i).label;
					SecretKey k = party.recorder.derivedObjects.get(i);
					if (CONFIRMATION_KEY_LABEL.equals(label)
							|| HANDSHAKE_SECRET_LABEL.equals(label)) {
						assertTrue(label, wiped(k));
						checked++;
					}
				}
			}
			assertEquals(2, checked);
			for (KeyPair ephemeral : party.recorder.keyPairs) {
				for (byte b : ephemeral.getPrivate().getEncoded()) {
					assertEquals(0, b);
				}
			}
		}
	}

	private static boolean contains(byte[] haystack, byte[] needle) {
		outer:
		for (int i = 0; i + needle.length <= haystack.length; i++) {
			for (int j = 0; j < needle.length; j++) {
				if (haystack[i + j] != needle[j]) continue outer;
			}
			return true;
		}
		return false;
	}
}
