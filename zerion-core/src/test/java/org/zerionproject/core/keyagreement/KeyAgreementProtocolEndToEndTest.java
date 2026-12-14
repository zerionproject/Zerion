package org.zerionproject.core.keyagreement;

import org.zerionproject.core.api.UnsupportedVersionException;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.HybridAgreementPrivateKey;
import org.zerionproject.core.api.crypto.KeyAgreementCrypto;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.data.BdfReaderFactory;
import org.zerionproject.core.api.data.BdfWriterFactory;
import org.zerionproject.core.api.keyagreement.KeyAgreementConnection;
import org.zerionproject.core.api.keyagreement.Payload;
import org.zerionproject.core.api.keyagreement.PayloadEncoder;
import org.zerionproject.core.api.keyagreement.RecordTypes;
import org.zerionproject.core.api.plugin.LanTcpConstants;
import org.zerionproject.core.api.plugin.PluginManager;
import org.zerionproject.core.api.record.Record;
import org.zerionproject.core.api.record.RecordReaderFactory;
import org.zerionproject.core.api.record.RecordWriterFactory;
import org.zerionproject.core.test.TestDuplexTransportConnection;
import org.zerionproject.core.test.TestSecureRandomProvider;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import static java.util.Collections.emptyList;
import static org.zerionproject.core.api.keyagreement.KeyAgreementConstants.PROTOCOL_VERSION;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class KeyAgreementProtocolEndToEndTest {

	private CryptoComponent crypto;
	private KeyAgreementCrypto keyAgreementCrypto;
	private PayloadEncoder payloadEncoder;
	private PayloadParserImpl payloadParser;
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
		Constructor<?> kc = Class.forName(
				"org.zerionproject.core.crypto.KeyAgreementCryptoImpl")
				.getDeclaredConstructor(CryptoComponent.class);
		kc.setAccessible(true);
		keyAgreementCrypto = (KeyAgreementCrypto) kc.newInstance(crypto);
		BdfWriterFactory bdfWriterFactory = (BdfWriterFactory) newInstance(
				"org.zerionproject.core.data.BdfWriterFactoryImpl");
		BdfReaderFactory bdfReaderFactory = (BdfReaderFactory) newInstance(
				"org.zerionproject.core.data.BdfReaderFactoryImpl");
		payloadEncoder = new PayloadEncoderImpl(bdfWriterFactory);
		payloadParser = new PayloadParserImpl(bdfReaderFactory);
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

	private static final KeyAgreementProtocol.Callbacks NO_CALLBACKS =
			new KeyAgreementProtocol.Callbacks() {
				@Override
				public void connectionWaiting() {
				}

				@Override
				public void initialRecordReceived() {
				}
			};

	private static final class Outcome {
		@Nullable
		volatile SecretKey aliceKey, bobKey;
		@Nullable
		volatile SecretKey aliceExchangeKey, bobExchangeKey;
		@Nullable
		volatile Throwable aliceError, bobError;
		final List<Record> fromAlice =
				Collections.synchronizedList(new ArrayList<>());
		final List<Record> fromBob =
				Collections.synchronizedList(new ArrayList<>());
	}

	private interface Endpoint {
		SecretKey[] perform() throws Exception;
	}

	private interface EndpointFactory {
		Endpoint create(TestDuplexTransportConnection connection)
				throws Exception;
	}

	private Payload payloadFor(KeyPair keys) {
		return payloadFor(keys, true);
	}

	private Payload payloadFor(KeyPair keys, boolean marked) {
		return new Payload(
				keyAgreementCrypto.deriveKeyCommitment(keys.getPublic()),
				emptyList(), marked);
	}

	private String qr(Payload shown) {
		return new String(payloadEncoder.encode(shown),
				StandardCharsets.ISO_8859_1);
	}

	private Payload scan(Payload shown) throws Exception {
		return payloadParser.parse(qr(shown));
	}

	private void assertRefusedAsTooOld(String qr) throws Exception {
		try {
			payloadParser.parse(qr);
			fail("a payload without the marker was accepted");
		} catch (UnsupportedVersionException expected) {
			assertTrue(expected.isTooOld());
		}
	}

	private KeyAgreementTransport transport(
			TestDuplexTransportConnection connection,
			boolean missesTheCapability) throws Exception {
		return new KeyAgreementTransport(recordReaderFactory,
				recordWriterFactory,
				new KeyAgreementConnection(connection, LanTcpConstants.ID)) {
			@Override
			boolean peerOffersKeySeparation() {
				return !missesTheCapability && super.peerOffersKeySeparation();
			}
		};
	}

	private EndpointFactory current(Payload scanned, Payload own, KeyPair used,
			boolean alice, boolean missesTheCapability) {
		return connection -> {
			KeyAgreementProtocol protocol = new KeyAgreementProtocol(
					NO_CALLBACKS, crypto, keyAgreementCrypto, payloadEncoder,
					transport(connection, missesTheCapability), scanned, own,
					used, alice);
			return () -> {
				SecretKey root = protocol.perform();
				return new SecretKey[] {root, protocol.getExchangeKey()};
			};
		};
	}

	private EndpointFactory earlier(Payload scanned, Payload own, KeyPair keys,
			boolean alice) {
		return connection -> {
			EarlierNearbyPeer peer = new EarlierNearbyPeer(crypto,
					keyAgreementCrypto, payloadEncoder,
					transport(connection, false), scanned, own, keys, alice);
			return () -> new SecretKey[] {peer.perform(), null};
		};
	}

	private Outcome run(KeyPair aliceKeys, KeyPair aliceUsed, KeyPair bobKeys,
			KeyPair bobUsed) throws Exception {
		return run(aliceKeys, aliceUsed, bobKeys, bobUsed, false, false);
	}

	private Outcome run(KeyPair aliceKeys, KeyPair aliceUsed, KeyPair bobKeys,
			KeyPair bobUsed, boolean aliceMissesTheCapability,
			boolean bobMissesTheCapability) throws Exception {
		Payload alicePayload = payloadFor(aliceKeys);
		Payload bobPayload = payloadFor(bobKeys);
		boolean aliceIsAlice = alicePayload.compareTo(bobPayload) < 0;
		TestDuplexTransportConnection[] pair =
				TestDuplexTransportConnection.createPair();
		Endpoint alice = current(scan(bobPayload), alicePayload, aliceUsed,
				aliceIsAlice, aliceMissesTheCapability).create(pair[0]);
		Endpoint bob = current(scan(alicePayload), bobPayload, bobUsed,
				!aliceIsAlice, bobMissesTheCapability).create(pair[1]);
		Outcome o = new Outcome();
		Thread[] threads = start(alice, bob, o);
		threads[0].join(60_000);
		threads[1].join(60_000);
		assertTrue(!threads[0].isAlive() && !threads[1].isAlive());
		return o;
	}

	private static Thread[] start(Endpoint alice, Endpoint bob, Outcome o) {
		Thread ta = new Thread(() -> {
			try {
				SecretKey[] keys = alice.perform();
				o.aliceKey = keys[0];
				o.aliceExchangeKey = keys[1];
			} catch (Throwable t) {
				o.aliceError = t;
			}
		});
		Thread tb = new Thread(() -> {
			try {
				SecretKey[] keys = bob.perform();
				o.bobKey = keys[0];
				o.bobExchangeKey = keys[1];
			} catch (Throwable t) {
				o.bobError = t;
			}
		});
		ta.start();
		tb.start();
		return new Thread[] {ta, tb};
	}

	private static KeyPair withoutMlKemPrivateKey(KeyPair real,
			KeyPair unrelated) {
		HybridAgreementPrivateKey realPriv =
				(HybridAgreementPrivateKey) real.getPrivate();
		HybridAgreementPrivateKey otherPriv =
				(HybridAgreementPrivateKey) unrelated.getPrivate();
		return new KeyPair(real.getPublic(), new HybridAgreementPrivateKey(
				realPriv.getX25519PrivateKey(), otherPriv.getMlKemPrivateKey()));
	}

	@Test(timeout = 60_000)
	public void testHonestPartiesAgreeOnAHybridMasterKey() throws Exception {
		KeyPair aliceKeys = crypto.generateHybridAgreementKeyPair();
		KeyPair bobKeys = crypto.generateHybridAgreementKeyPair();
		Outcome o = run(aliceKeys, aliceKeys, bobKeys, bobKeys);
		assertNull(o.aliceError);
		assertNull(o.bobError);
		assertNotNull(o.aliceKey);
		assertNotNull(o.bobKey);
		assertArrayEquals(o.aliceKey.getBytes(), o.bobKey.getBytes());
	}

	@Test(timeout = 60_000)
	public void testCurrentPeersSeparateTheExchangeKeyFromTheRoot()
			throws Exception {
		KeyPair aliceKeys = crypto.generateHybridAgreementKeyPair();
		KeyPair bobKeys = crypto.generateHybridAgreementKeyPair();
		Outcome o = run(aliceKeys, aliceKeys, bobKeys, bobKeys);
		assertNull(o.aliceError);
		assertNull(o.bobError);
		assertNotNull(o.aliceExchangeKey);
		assertNotNull(o.bobExchangeKey);
		assertArrayEquals(o.aliceKey.getBytes(), o.bobKey.getBytes());
		assertArrayEquals(o.aliceExchangeKey.getBytes(),
				o.bobExchangeKey.getBytes());
		assertFalse(Arrays.equals(o.aliceKey.getBytes(),
				o.aliceExchangeKey.getBytes()));
	}

	@Test(timeout = 60_000)
	public void testACapabilityLostOnOneSideAbortsThePairing()
			throws Exception {
		KeyPair aliceKeys = crypto.generateHybridAgreementKeyPair();
		KeyPair bobKeys = crypto.generateHybridAgreementKeyPair();
		Outcome o = run(aliceKeys, aliceKeys, bobKeys, bobKeys, false, true);
		assertNull(o.aliceKey);
		assertNull(o.bobKey);
		assertTrue(o.aliceError instanceof AbortException);
		assertTrue(o.bobError instanceof AbortException);
	}

	@Test(timeout = 60_000)
	public void testCapabilitiesStrippedBothWaysAbortThePairing()
			throws Exception {
		KeyPair aliceKeys = crypto.generateHybridAgreementKeyPair();
		KeyPair bobKeys = crypto.generateHybridAgreementKeyPair();
		Outcome o = run(aliceKeys, aliceKeys, bobKeys, bobKeys, true, true);
		assertNull("a stripped pairing fell back to the earlier keys",
				o.aliceKey);
		assertNull(o.bobKey);
		assertTrue(o.aliceError instanceof AbortException);
		assertTrue(o.bobError instanceof AbortException);
	}

	private interface Mutator {
		List<Record> apply(Record r);
	}

	private static final Mutator PASS = Collections::singletonList;

	private static final Mutator DROP_CAPABILITIES = r ->
			r.getRecordType() == RecordTypes.CAPABILITIES
					? Collections.emptyList()
					: Collections.singletonList(r);

	private static final Mutator INJECT_CAPABILITIES = r -> {
		if (r.getRecordType() != RecordTypes.KEY) {
			return Collections.singletonList(r);
		}
		return Arrays.asList(new Record(PROTOCOL_VERSION,
				RecordTypes.CAPABILITIES, new byte[] {0x01}), r);
	};

	private void relay(java.io.InputStream from, java.io.OutputStream to,
			Mutator mutator, List<Record> seen) {
		try {
			org.zerionproject.core.api.record.RecordReader r =
					recordReaderFactory.createRecordReader(from, 1 << 16);
			org.zerionproject.core.api.record.RecordWriter w =
					recordWriterFactory.createRecordWriter(to);
			Record rec;
			while ((rec = r.readRecord()) != null) {
				seen.add(rec);
				for (Record out : mutator.apply(rec)) {
					w.writeRecord(out);
					w.flush();
				}
			}
		} catch (java.io.IOException ignored) {
		} finally {
			try {
				to.close();
			} catch (java.io.IOException ignored) {
			}
		}
	}

	private Outcome runThroughRelay(EndpointFactory aliceFactory,
			EndpointFactory bobFactory, Mutator fromAlice, Mutator fromBob)
			throws Exception {
		java.io.PipedInputStream relayFromAlice =
				new java.io.PipedInputStream(1 << 16);
		java.io.PipedInputStream bobIn = new java.io.PipedInputStream(1 << 16);
		java.io.PipedInputStream relayFromBob =
				new java.io.PipedInputStream(1 << 16);
		java.io.PipedInputStream aliceIn = new java.io.PipedInputStream(1 << 16);
		java.io.PipedOutputStream aliceOut =
				new java.io.PipedOutputStream(relayFromAlice);
		java.io.PipedOutputStream toBob = new java.io.PipedOutputStream(bobIn);
		java.io.PipedOutputStream bobOut =
				new java.io.PipedOutputStream(relayFromBob);
		java.io.PipedOutputStream toAlice =
				new java.io.PipedOutputStream(aliceIn);
		Endpoint alice = aliceFactory.create(
				new TestDuplexTransportConnection(aliceIn, aliceOut));
		Endpoint bob = bobFactory.create(
				new TestDuplexTransportConnection(bobIn, bobOut));
		Outcome o = new Outcome();
		Thread r1 = new Thread(() -> relay(relayFromAlice, toBob, fromAlice,
				o.fromAlice));
		Thread r2 = new Thread(() -> relay(relayFromBob, toAlice, fromBob,
				o.fromBob));
		r1.start();
		r2.start();
		Thread[] threads = start(alice, bob, o);
		threads[0].join(60_000);
		threads[1].join(60_000);
		closeQuietly(aliceOut);
		closeQuietly(bobOut);
		r1.join(10_000);
		r2.join(10_000);
		assertTrue(!threads[0].isAlive() && !threads[1].isAlive());
		return o;
	}

	private Outcome runCurrentPeersThroughRelay(Mutator fromAlice,
			Mutator fromBob) throws Exception {
		KeyPair aliceKeys = crypto.generateHybridAgreementKeyPair();
		KeyPair bobKeys = crypto.generateHybridAgreementKeyPair();
		Payload alicePayload = payloadFor(aliceKeys);
		Payload bobPayload = payloadFor(bobKeys);
		boolean aliceIsAlice = alicePayload.compareTo(bobPayload) < 0;
		return runThroughRelay(
				current(scan(bobPayload), alicePayload, aliceKeys,
						aliceIsAlice, false),
				current(scan(alicePayload), bobPayload, bobKeys,
						!aliceIsAlice, false), fromAlice, fromBob);
	}

	private KeyPair[] keysWithRoles(boolean firstIsAlice) {
		while (true) {
			KeyPair a = crypto.generateHybridAgreementKeyPair();
			KeyPair b = crypto.generateHybridAgreementKeyPair();
			if ((payloadFor(a).compareTo(payloadFor(b)) < 0) == firstIsAlice) {
				return new KeyPair[] {a, b};
			}
		}
	}

	private Outcome runAgainstAnEarlierPeer(boolean currentIsAlice,
			boolean forgedMarker, Mutator fromEarlier) throws Exception {
		KeyPair[] keys = keysWithRoles(currentIsAlice);
		Payload currentPayload = payloadFor(keys[0]);
		Payload earlierPayload = payloadFor(keys[1], false);
		assertRefusedAsTooOld(qr(earlierPayload));
		Payload scannedByCurrent = forgedMarker ? payloadFor(keys[1])
				: earlierPayload;
		Payload scannedByEarlier = scan(currentPayload).withoutCapabilities();
		return runThroughRelay(
				current(scannedByCurrent, currentPayload, keys[0],
						currentIsAlice, false),
				earlier(scannedByEarlier, earlierPayload, keys[1],
						!currentIsAlice), PASS, fromEarlier);
	}

	private static void closeQuietly(java.io.OutputStream out) {
		try {
			out.close();
		} catch (java.io.IOException ignored) {
		}
	}

	private static boolean failed(@Nullable Throwable t) {
		return t instanceof AbortException || t instanceof java.io.IOException;
	}

	private static void assertAborted(Outcome o) {
		assertNull(o.aliceKey);
		assertNull(o.bobKey);
		assertNull(o.aliceExchangeKey);
		assertNull(o.bobExchangeKey);
		assertTrue(String.valueOf(o.aliceError) + " / " + o.bobError,
				failed(o.aliceError) && failed(o.bobError));
		assertTrue(o.aliceError instanceof AbortException
				|| o.bobError instanceof AbortException);
	}

	private static int count(List<Record> records, byte type) {
		int n = 0;
		synchronized (records) {
			for (Record r : records) if (r.getRecordType() == type) n++;
		}
		return n;
	}

	private static void assertCapabilitiesThenKey(List<Record> records) {
		assertTrue(records.size() >= 2);
		assertEquals(RecordTypes.CAPABILITIES, records.get(0).getRecordType());
		assertArrayEquals(new byte[] {0x01}, records.get(0).getPayload());
		assertEquals(RecordTypes.KEY, records.get(1).getRecordType());
		assertEquals(1, count(records, RecordTypes.CAPABILITIES));
		assertEquals(1, count(records, RecordTypes.KEY));
	}

	@Test(timeout = 120_000)
	public void testAPassiveRelayKeepsTheSeparatedKeys() throws Exception {
		Outcome o = runCurrentPeersThroughRelay(PASS, PASS);
		assertNull(String.valueOf(o.aliceError), o.aliceError);
		assertNull(String.valueOf(o.bobError), o.bobError);
		assertNotNull(o.aliceExchangeKey);
		assertArrayEquals(o.aliceKey.getBytes(), o.bobKey.getBytes());
		assertCapabilitiesThenKey(o.fromAlice);
		assertCapabilitiesThenKey(o.fromBob);
	}

	@Test(timeout = 240_000)
	public void testCapabilityRecordsDroppedOnTheWireAbort() throws Exception {
		assertAborted(runCurrentPeersThroughRelay(DROP_CAPABILITIES, PASS));
		assertAborted(runCurrentPeersThroughRelay(PASS, DROP_CAPABILITIES));
		assertAborted(runCurrentPeersThroughRelay(DROP_CAPABILITIES,
				DROP_CAPABILITIES));
	}

	@Test(timeout = 120_000)
	public void testCapabilityRecordsAddedBetweenCurrentPeersChangeNothing()
			throws Exception {
		Outcome duplicate = runCurrentPeersThroughRelay(INJECT_CAPABILITIES,
				INJECT_CAPABILITIES);
		assertNull(String.valueOf(duplicate.aliceError), duplicate.aliceError);
		assertNull(String.valueOf(duplicate.bobError), duplicate.bobError);
		assertNotNull(duplicate.aliceExchangeKey);
		assertArrayEquals(duplicate.aliceKey.getBytes(),
				duplicate.bobKey.getBytes());
	}

	@Test(timeout = 240_000)
	public void testAnEarlierPeerIsRefusedBeforeAnythingIsSentInBothRoles()
			throws Exception {
		Mutator[] fromEarlier = {PASS, INJECT_CAPABILITIES};
		for (Mutator m : fromEarlier) {
			for (int role = 0; role < 2; role++) {
				Outcome o = runAgainstAnEarlierPeer(role == 0, false, m);
				assertAborted(o);
				assertTrue(String.valueOf(o.aliceError),
						o.aliceError instanceof AbortException);
				assertEquals(1, o.fromAlice.size());
				assertEquals(RecordTypes.ABORT,
						o.fromAlice.get(0).getRecordType());
			}
		}
	}

	@Test(timeout = 240_000)
	public void testAnEarlierPeerBehindAForgedMarkerYieldsNoKeys()
			throws Exception {
		for (int role = 0; role < 2; role++) {
			boolean currentIsAlice = role == 0;
			Outcome stripped = runAgainstAnEarlierPeer(currentIsAlice, true,
					PASS);
			assertAborted(stripped);
			assertTrue(String.valueOf(stripped.aliceError),
					stripped.aliceError instanceof AbortException);
			assertEquals(0, count(stripped.fromAlice,
					RecordTypes.KEM_CIPHERTEXT));
			assertEquals(0, count(stripped.fromAlice, RecordTypes.CONFIRM));
			assertEquals(currentIsAlice ? 1 : 0,
					count(stripped.fromAlice, RecordTypes.KEY));

			Outcome added = runAgainstAnEarlierPeer(currentIsAlice, true,
					INJECT_CAPABILITIES);
			assertAborted(added);
			assertTrue(String.valueOf(added.aliceError),
					added.aliceError instanceof AbortException);
			assertNotNull(added.bobError);
		}
	}

	@Test
	public void testThisSideAlwaysShowsAMarkedPayload() throws Exception {
		PluginManager noPlugins = (PluginManager) Proxy.newProxyInstance(
				PluginManager.class.getClassLoader(),
				new Class<?>[] {PluginManager.class}, (proxy, method, args) -> {
					assertEquals("getKeyAgreementPlugins", method.getName());
					return emptyList();
				});
		ConnectionChooser unused = (ConnectionChooser) Proxy.newProxyInstance(
				ConnectionChooser.class.getClassLoader(),
				new Class<?>[] {ConnectionChooser.class},
				(proxy, method, args) -> {
					throw new AssertionError(method.getName());
				});
		KeyAgreementConnector connector = new KeyAgreementConnector(
				() -> {
				}, keyAgreementCrypto, noPlugins, unused, recordReaderFactory,
				recordWriterFactory);
		KeyPair keys = crypto.generateHybridAgreementKeyPair();
		Payload shown = connector.listen(keys);
		assertTrue(shown.offersKeySeparation());
		Payload scanned = scan(shown);
		assertTrue(scanned.offersKeySeparation());
		assertArrayEquals(keyAgreementCrypto.deriveKeyCommitment(
				keys.getPublic()), scanned.getCommitment());
		assertRefusedAsTooOld(qr(shown.withoutCapabilities()));
	}

	@Test
	public void testMarkerPositionDuplicatesAndMalformedMarkers()
			throws Exception {
		Object[][] cases = {
				{new Object[][] {{0x7FL, 1L}, {1L, "lan"}}, true, 1},
				{new Object[][] {{1L, "lan"}, {0x7FL, 1L}, {0x7FL, 1L}}, true,
						1},
				{new Object[][] {{0x7FL}}, false, 0},
				{new Object[][] {{0x7FL, null}}, false, 0},
				{new Object[][] {{0x7FL, 2L}}, false, 0},
				{new Object[][] {{1L, "lan"}}, false, 0},
				{new Object[][] {}, false, 0},
				{new Object[][] {{0x7FL, 3L, "extra"}, {2L, "bt"}}, true, 1},
		};
		KeyPair keys = crypto.generateHybridAgreementKeyPair();
		byte[] commitment = keyAgreementCrypto.deriveKeyCommitment(
				keys.getPublic());
		for (Object[] c : cases) {
			List<org.zerionproject.core.api.keyagreement
					.TransportDescriptor> descriptors = new ArrayList<>();
			for (Object[] d : (Object[][]) c[0]) {
				descriptors.add(new org.zerionproject.core.api.keyagreement
						.TransportDescriptor(LanTcpConstants.ID,
						org.zerionproject.core.api.data.BdfList.of(d)));
			}
			String qr = qr(new Payload(commitment, descriptors, false));
			if ((Boolean) c[1]) {
				Payload parsed = payloadParser.parse(qr);
				assertTrue(parsed.offersKeySeparation());
				assertEquals(c[2], parsed.getTransportDescriptors().size());
			} else {
				assertRefusedAsTooOld(qr);
			}
		}
	}

	@Test
	public void testUnknownDescriptorsAreDroppedAndBadMarkersDoNotCount()
			throws Exception {
		KeyPair keys = crypto.generateHybridAgreementKeyPair();
		byte[] commitment = keyAgreementCrypto.deriveKeyCommitment(
				keys.getPublic());
		List<org.zerionproject.core.api.keyagreement
				.TransportDescriptor> descriptors = new ArrayList<>();
		descriptors.add(new org.zerionproject.core.api.keyagreement
				.TransportDescriptor(LanTcpConstants.ID,
				org.zerionproject.core.api.data.BdfList.of(0x7EL, 1L)));
		descriptors.add(new org.zerionproject.core.api.keyagreement
				.TransportDescriptor(LanTcpConstants.ID,
				org.zerionproject.core.api.data.BdfList.of(0x7FL, "x")));
		assertRefusedAsTooOld(qr(new Payload(commitment, descriptors, false)));
		Payload parsed = scan(new Payload(commitment, descriptors, true));
		assertTrue(parsed.getTransportDescriptors().isEmpty());
		assertTrue(parsed.offersKeySeparation());
	}

	@Test
	public void testTheQrMarkerStaysOutOfTheConfirmation() throws Exception {
		KeyPair keys = crypto.generateHybridAgreementKeyPair();
		Payload marked = payloadFor(keys, true);
		Payload unmarked = payloadFor(keys, false);
		byte[] markedQr = payloadEncoder.encode(marked);
		byte[] unmarkedQr = payloadEncoder.encode(unmarked);
		assertTrue(markedQr.length > unmarkedQr.length);
		assertEquals(6, markedQr.length - unmarkedQr.length);
		assertArrayEquals(unmarkedQr,
				payloadEncoder.encode(marked.withoutCapabilities()));
		Payload parsed = payloadParser.parse(
				new String(markedQr, StandardCharsets.ISO_8859_1));
		assertTrue(parsed.offersKeySeparation());
		assertTrue(parsed.getTransportDescriptors().isEmpty());
		assertArrayEquals("the confirmation covers the encoding without the "
						+ "marker", unmarkedQr,
				payloadEncoder.encode(parsed.withoutCapabilities()));
		assertRefusedAsTooOld(
				new String(unmarkedQr, StandardCharsets.ISO_8859_1));
	}

	@Test(timeout = 120_000)
	public void testDecapsulatorWithoutMlKemPrivateKeyIsAborted()
			throws Exception {
		int checked = 0;
		while (checked < 2) {
			KeyPair aliceKeys = crypto.generateHybridAgreementKeyPair();
			KeyPair bobKeys = crypto.generateHybridAgreementKeyPair();
			KeyPair unrelated = crypto.generateHybridAgreementKeyPair();
			boolean aliceEncapsulates =
					payloadFor(aliceKeys).compareTo(payloadFor(bobKeys)) < 0;
			KeyPair aliceUsed = aliceEncapsulates ? aliceKeys
					: withoutMlKemPrivateKey(aliceKeys, unrelated);
			KeyPair bobUsed = aliceEncapsulates
					? withoutMlKemPrivateKey(bobKeys, unrelated) : bobKeys;
			Outcome o = run(aliceKeys, aliceUsed, bobKeys, bobUsed);
			assertNull(o.aliceKey);
			assertNull(o.bobKey);
			assertTrue(String.valueOf(o.aliceError),
					o.aliceError instanceof AbortException);
			assertTrue(String.valueOf(o.bobError),
					o.bobError instanceof AbortException);
			checked++;
		}
	}

	@Test(timeout = 60_000)
	public void testWrongX25519PrivateKeyIsAbortedOnEitherSide()
			throws Exception {
		for (int impostor = 0; impostor < 2; impostor++) {
			KeyPair aliceKeys = crypto.generateHybridAgreementKeyPair();
			KeyPair bobKeys = crypto.generateHybridAgreementKeyPair();
			KeyPair unrelated = crypto.generateHybridAgreementKeyPair();
			KeyPair aliceUsed = impostor == 0
					? withoutX25519PrivateKey(aliceKeys, unrelated) : aliceKeys;
			KeyPair bobUsed = impostor == 1
					? withoutX25519PrivateKey(bobKeys, unrelated) : bobKeys;
			Outcome o = run(aliceKeys, aliceUsed, bobKeys, bobUsed);
			assertNull(o.aliceKey);
			assertNull(o.bobKey);
			assertTrue(o.aliceError instanceof AbortException);
			assertTrue(o.bobError instanceof AbortException);
		}
	}

	private static KeyPair withoutX25519PrivateKey(KeyPair real,
			KeyPair unrelated) {
		HybridAgreementPrivateKey realPriv =
				(HybridAgreementPrivateKey) real.getPrivate();
		HybridAgreementPrivateKey otherPriv =
				(HybridAgreementPrivateKey) unrelated.getPrivate();
		return new KeyPair(real.getPublic(), new HybridAgreementPrivateKey(
				otherPriv.getX25519PrivateKey(), realPriv.getMlKemPrivateKey()));
	}

	@Test
	public void testQrPayloadCarriesVersionFiveAndRejectsVersionFour()
			throws Exception {
		KeyPair keys = crypto.generateHybridAgreementKeyPair();
		byte[] encoded = payloadEncoder.encode(payloadFor(keys));
		assertEquals(5, encoded[0]);
		assertEquals(5, PROTOCOL_VERSION);
		Payload parsed = payloadParser.parse(
				new String(encoded, StandardCharsets.ISO_8859_1));
		assertArrayEquals(keyAgreementCrypto.deriveKeyCommitment(
				keys.getPublic()), parsed.getCommitment());
		byte[] classical = encoded.clone();
		classical[0] = 4;
		try {
			payloadParser.parse(new String(classical,
					StandardCharsets.ISO_8859_1));
			fail("a classical nearby pairing payload must be refused");
		} catch (UnsupportedVersionException expected) {
			assertTrue(expected.isTooOld());
		}
	}
}
