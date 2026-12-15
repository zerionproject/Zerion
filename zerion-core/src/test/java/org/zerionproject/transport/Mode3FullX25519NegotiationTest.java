package org.zerionproject.transport;

import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.crypto.pcs.KpId;
import org.zerionproject.core.api.crypto.pcs.MlKemKeyPair;
import org.zerionproject.core.api.crypto.pcs.MlKemProvider;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet;
import org.zerionproject.core.api.crypto.pcs.Mode3FullState;
import org.zerionproject.core.api.crypto.pcs.PcsException;
import org.zerionproject.core.api.crypto.pcs.PcsRatchet;
import org.zerionproject.core.api.crypto.pcs.PcsSessionState;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.identity.AuthorId;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.core.crypto.AuthenticatedCipher;
import org.zerionproject.core.crypto.XSalsa20Poly1305AuthenticatedCipher;
import org.zerionproject.core.crypto.pcs.PcsRatchetImpl;
import org.zerionproject.core.test.TestSecureRandomProvider;
import org.zerionproject.crypto.ZwfMode3FullStreamEncrypter;
import org.zerionproject.wire.StreamCounterStore;
import org.zerionproject.wire.ZwfStreamCounter;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.test.TestUtils.getAuthor;
import static org.zerionproject.core.test.TestUtils.getContact;
import static org.zerionproject.core.test.TestUtils.getRandomId;

public class Mode3FullX25519NegotiationTest {

	private CryptoComponent crypto;
	private PcsRatchet ratchet;
	private Mode3FullRatchet current;
	private MlKemProvider mlKem;

	@Before
	public void setUp() throws Exception {
		Class<?> cryptoImplClass = Class.forName(
				"org.zerionproject.core.crypto.CryptoComponentImpl");
		Constructor<?> cc = cryptoImplClass.getDeclaredConstructor(
				Class.forName(
						"org.zerionproject.core.api.system.SecureRandomProvider"),
				Class.forName(
						"org.zerionproject.core.crypto.PasswordBasedKdf"));
		cc.setAccessible(true);
		crypto = (CryptoComponent) cc.newInstance(
				new TestSecureRandomProvider(), null);
		ratchet = new PcsRatchetImpl(crypto);
		Class<?> providerImpl = Class.forName(
				"org.zerionproject.core.crypto.pcs.MlKemProviderImpl");
		Constructor<?> providerCtor = providerImpl.getDeclaredConstructor(
				java.security.SecureRandom.class);
		providerCtor.setAccessible(true);
		mlKem = (MlKemProvider) providerCtor.newInstance(
				crypto.getSecureRandom());
		Class<?> ratchetImpl = Class.forName(
				"org.zerionproject.core.crypto.pcs.Mode3FullRatchetImpl");
		Constructor<?> ratchetCtor = ratchetImpl.getDeclaredConstructor(
				CryptoComponent.class, MlKemProvider.class);
		ratchetCtor.setAccessible(true);
		current = (Mode3FullRatchet) ratchetCtor.newInstance(crypto, mlKem);
	}

	@Test(timeout = 60_000)
	public void twoCurrentSidesRunTheStepAndRecordItOnce() throws Exception {
		AtomicInteger aliceSteps = new AtomicInteger();
		AtomicInteger bobSteps = new AtomicInteger();
		Link l = connect(randomRoot(), current, current);
		l.alice.setX25519Policy(false, aliceSteps::incrementAndGet);
		l.bob.setX25519Policy(false, bobSteps::incrementAndGet);
		for (int i = 0; i < 40; i++) {
			aliceToBob(l, "a" + i);
			bobToAlice(l, "b" + i);
		}
		assertEquals(1, aliceSteps.get());
		assertEquals(1, bobSteps.get());
		assertTrue(l.alice.lastFrameCarriedPqSecret());
		assertArrayEquals(l.bob.currentMode3FullState().getOurActiveKeyPair()
						.getX25519PublicKey(),
				l.alice.currentMode3FullState().getTheirActiveX25519Pk());
		assertArrayEquals(l.alice.currentMode3FullState()
						.getOurActiveKeyPair().getX25519PublicKey(),
				l.bob.currentMode3FullState().getTheirActiveX25519Pk());
		l.close();
	}

	@Test(timeout = 60_000)
	public void anOlderPeerInteroperatesInBothRoles() throws Exception {
		for (boolean olderIsAlice : new boolean[] {true, false}) {
			AtomicInteger steps = new AtomicInteger();
			Mode3FullRatchet older = new OlderRatchet(current, false);
			Link l = olderIsAlice ? connect(randomRoot(), older, current)
					: connect(randomRoot(), current, older);
			ZwfDuplexConnection now = olderIsAlice ? l.bob : l.alice;
			now.setX25519Policy(false, steps::incrementAndGet);
			for (int i = 0; i < 40; i++) {
				aliceToBob(l, "a" + i);
				bobToAlice(l, "b" + i);
			}
			assertEquals(0, steps.get());
			assertTrue(l.alice.lastFrameCarriedPqSecret());
			assertTrue(l.bob.lastFrameCarriedPqSecret());
			assertNull(now.currentMode3FullState().getTheirActiveX25519Pk());
			l.close();
		}
	}

	@Test(timeout = 60_000)
	public void aContactRecordedAsUsingTheStepRefusesAnOlderPeer()
			throws Exception {
		Link l = connect(randomRoot(), new OlderRatchet(current, false),
				current);
		l.bob.setX25519Policy(true, null);
		l.alice.sendMessage(utf8("opening"));
		try {
			l.bob.receiveMessage();
			fail();
		} catch (IOException expected) {
		}
		l.close();
	}

	@Test(timeout = 60_000)
	public void aFrameWithoutTheFlagAfterOneWithItIsRefused()
			throws Exception {
		OlderRatchet switching = new OlderRatchet(current, true);
		Link l = connect(randomRoot(), switching, current);
		for (int i = 0; i < 4; i++) {
			aliceToBob(l, "a" + i);
			bobToAlice(l, "b" + i);
		}
		switching.older.set(true);
		l.alice.sendMessage(utf8("downgraded"));
		try {
			l.bob.receiveMessage();
			fail("a frame without the flag must not open once the peer "
					+ "has sent one with it");
		} catch (IOException expected) {
		}
		l.close();
	}

	@Test(timeout = 60_000)
	public void theSameDowngradedFrameOpensForAReceiverThatNeverSawTheFlag()
			throws Exception {
		Link l = connect(randomRoot(), new OlderRatchet(current, false),
				current);
		aliceToBob(l, "older peer");
		bobToAlice(l, "answer");
		aliceToBob(l, "with a secret");
		assertTrue(l.bob.lastFrameCarriedPqSecret());
		l.close();
	}

	@Test
	public void aSenderRecordedAsUsingTheStepRefusesToSendWithoutIt()
			throws Exception {
		Mode3FullState state = current.createInitialState().withRecvAdvance(
				mlKem.generateKeyPair().getEncapsulationKey());
		SecretKey root = randomRoot();
		PcsSessionState s = PcsSessionState.createInitialMode3Full(root, root,
				null, state);
		byte[] tag = new byte[16];
		byte[] nonce = new byte[24];
		ZwfMode3FullStreamEncrypter required = new ZwfMode3FullStreamEncrypter(
				new ByteArrayOutputStream(),
				new XSalsa20Poly1305AuthenticatedCipher(), ratchet, current, 1,
				tag, nonce, randomRoot(), s, null);
		required.setX25519Required(true);
		try {
			required.writeFrame(new byte[1], 1, false);
			fail();
		} catch (IOException expected) {
		}
		ZwfMode3FullStreamEncrypter notRequired =
				new ZwfMode3FullStreamEncrypter(new ByteArrayOutputStream(),
						new XSalsa20Poly1305AuthenticatedCipher(), ratchet,
						current, 1, tag, nonce, randomRoot(), s, null);
		notRequired.writeFrame(new byte[1], 1, false);
	}

	@Test(timeout = 60_000)
	public void theEstablisherRecordsTheStepAndRefusesAFallbackNextTime()
			throws Exception {
		MemSettings settings = new MemSettings();
		Mode3FullX25519Store store = new Mode3FullX25519Store(settings);
		SecretKey root = randomRoot();
		ZwfStreamCounter aliceCounter = new ZwfStreamCounter(new MemStore());
		ZwfStreamCounter bobCounter = new ZwfStreamCounter(new MemStore());

		Link first = connectVia(root, current, store, aliceCounter, bobCounter);
		assertFalse(store.isRequired(2));
		aliceToBob(first, "one");
		bobToAlice(first, "two");
		aliceToBob(first, "three");
		assertTrue(store.isRequired(2));
		first.close();

		Mode3FullX25519Store restarted = new Mode3FullX25519Store(settings);
		assertTrue(restarted.isRequired(2));
		Link second = connectVia(root, new OlderRatchet(current, false),
				restarted, aliceCounter, bobCounter);
		second.alice.sendMessage(utf8("downgraded"));
		try {
			second.bob.receiveMessage();
			fail();
		} catch (IOException expected) {
		}
		second.close();
	}

	@Test
	public void theRecordIsClearedWhenTheContactIsAddedRemovedOrReKeyed()
			throws Exception {
		MemSettings settings = new MemSettings();
		Mode3FullX25519Store store = new Mode3FullX25519Store(settings);
		ContactId c = new ContactId(7);
		store.markUsed(7);
		assertTrue(store.isRequired(7));
		store.convertingPendingContact(null, null, c);
		assertFalse(store.isRequired(7));
		store.markUsed(7);
		store.removingContact(null, contact(c));
		assertFalse(store.isRequired(7));
		store.markUsed(7);
		store.addingContact(null, contact(c));
		assertFalse(store.isRequired(7));
		store.markUsed(8);
		assertTrue(store.isRequired(8));
		assertFalse(store.isRequired(7));
	}

	@Test
	public void anUnreadableRecordCountsAsSetAndAnUnwritableOneFails() {
		MemSettings settings = new MemSettings();
		settings.failing = true;
		Mode3FullX25519Store store = new Mode3FullX25519Store(settings);
		assertTrue(store.isRequired(3));
		try {
			store.markUsed(3);
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	@Test(timeout = 60_000)
	public void aFailedWriteOfTheRecordClosesTheConnection() throws Exception {
		Link l = connect(randomRoot(), current, current);
		l.bob.setX25519Policy(false, () -> {
			throw new IllegalStateException();
		});
		aliceToBob(l, "opening");
		bobToAlice(l, "answer");
		l.alice.sendMessage(utf8("with the step"));
		try {
			l.bob.receiveMessage();
			fail();
		} catch (IOException expected) {
		}
		l.close();
	}

	private static Contact contact(
			ContactId c) {
		return getContact(c, getAuthor(), new AuthorId(getRandomId()), true);
	}

	private static final class OlderRatchet implements Mode3FullRatchet {

		private final Mode3FullRatchet delegate;
		private final boolean startCurrent;
		final AtomicBoolean older = new AtomicBoolean();

		OlderRatchet(Mode3FullRatchet delegate, boolean startCurrent) {
			this.delegate = delegate;
			this.startCurrent = startCurrent;
			older.set(!startCurrent);
		}

		@Override
		public Mode3FullState createInitialState() {
			Mode3FullState s = delegate.createInitialState();
			return startCurrent ? s : strip(s);
		}

		@Override
		public PqSendResult pqEncapsulateSend(Mode3FullState state,
				long ownSends, long received) {
			if (!older.get()) {
				return delegate.pqEncapsulateSend(state, ownSends, received);
			}
			PqSendResult r = delegate.pqEncapsulateSend(strip(state),
					ownSends, received);
			return new PqSendResult(r.getPkAdvertise(), r.getCiphertext(),
					r.getKpIdUsed(), r.getSharedSecret(),
					strip(r.getNewState()), r.isRotated());
		}

		@Override
		public PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
				byte[] ciphertext, byte[] theirNewPqPk) throws PcsException {
			return pqDecapsulateRecv(state, kpId, ciphertext, theirNewPqPk,
					null);
		}

		@Override
		public PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
				byte[] ciphertext, byte[] theirNewPqPk,
				@Nullable byte[] theirX25519Pk) throws PcsException {
			if (!older.get()) {
				return delegate.pqDecapsulateRecv(state, kpId, ciphertext,
						theirNewPqPk, theirX25519Pk);
			}
			return delegate.pqDecapsulateRecv(strip(state), kpId, ciphertext,
					theirNewPqPk, null);
		}

		@Override
		public SecretKey deriveHybridMessageKey(SecretKey mk, byte[] ss) {
			return delegate.deriveHybridMessageKey(mk, ss);
		}

		@Override
		public SecretKey mixPqSecretIntoChainKey(SecretKey ck, byte[] ss) {
			return delegate.mixPqSecretIntoChainKey(ck, ss);
		}

		@Override
		public SecretKey deriveX25519MlKemMessageKey(SecretKey mk,
				byte[] hs) {
			return delegate.deriveX25519MlKemMessageKey(mk, hs);
		}

		@Override
		public SecretKey mixX25519MlKemSecretIntoChainKey(SecretKey ck,
				byte[] hs) {
			return delegate.mixX25519MlKemSecretIntoChainKey(ck, hs);
		}

		private static Mode3FullState strip(Mode3FullState s) {
			LinkedHashMap<KpId, MlKemKeyPair> recent = new LinkedHashMap<>();
			for (Map.Entry<KpId, MlKemKeyPair> e :
					s.getRecentKeyPairs().entrySet()) {
				recent.put(e.getKey(), strip(e.getValue()));
			}
			return new Mode3FullState(s.getTheirActivePqPk(), null,
					strip(s.getOurActiveKeyPair()), recent,
					s.getMessageCounter(), s.getPeerUsedKpId());
		}

		private static MlKemKeyPair strip(MlKemKeyPair kp) {
			return new MlKemKeyPair(kp.getEncapsulationKey(),
					kp.getDecapsulationKey(), kp.getEkSeed(),
					kp.getEkVector());
		}
	}

	private static final class MemSettings implements SettingsManager {

		private final Map<String, Settings> stored = new HashMap<>();
		boolean failing;

		@Override
		public synchronized Settings getSettings(String namespace)
				throws DbException {
			if (failing) throw new DbException();
			Settings copy = new Settings();
			Settings s = stored.get(namespace);
			if (s != null) copy.putAll(s);
			return copy;
		}

		@Override
		public Settings getSettings(Transaction txn, String namespace)
				throws DbException {
			return getSettings(namespace);
		}

		@Override
		public synchronized void mergeSettings(Settings s, String namespace)
				throws DbException {
			if (failing) throw new DbException();
			stored.computeIfAbsent(namespace, n -> new Settings()).putAll(s);
		}

		@Override
		public void mergeSettings(Transaction txn, Settings s,
				String namespace) throws DbException {
			mergeSettings(s, namespace);
		}
	}

	private static class MemStore implements StreamCounterStore {
		private final Map<Long, Long> m = new HashMap<>();

		@Override
		public synchronized long loadHighWater(int c, int d) {
			Long v = m.get((((long) c) << 1) | (d & 1L));
			return v == null ? 0 : v;
		}

		@Override
		public synchronized void storeHighWater(int c, int d, long hw) {
			m.put((((long) c) << 1) | (d & 1L), hw);
		}
	}

	private static final class Link {
		final ZwfDuplexConnection alice;
		final ZwfDuplexConnection bob;

		Link(ZwfDuplexConnection alice, ZwfDuplexConnection bob) {
			this.alice = alice;
			this.bob = bob;
		}

		void close() {
			alice.destroyKeyMaterial();
			bob.destroyKeyMaterial();
			alice.closeStreams();
			bob.closeStreams();
		}
	}

	private Supplier<AuthenticatedCipher> cipherFactory() {
		return XSalsa20Poly1305AuthenticatedCipher::new;
	}

	private SecretKey randomRoot() {
		byte[] b = new byte[SecretKey.LENGTH];
		crypto.getSecureRandom().nextBytes(b);
		return new SecretKey(b);
	}

	private Link connect(SecretKey root, Mode3FullRatchet aliceRatchet,
			Mode3FullRatchet bobRatchet) throws IOException {
		ZwfSession aliceSession = new ZwfSessionFactory(crypto, aliceRatchet)
				.deriveSession(root, true);
		ZwfSession bobSession = new ZwfSessionFactory(crypto, bobRatchet)
				.deriveSession(root, false);
		PipedOutputStream aOut = new PipedOutputStream();
		PipedInputStream bIn = new PipedInputStream(aOut, 1 << 20);
		PipedOutputStream bOut = new PipedOutputStream();
		PipedInputStream aIn = new PipedInputStream(bOut, 1 << 20);
		ZwfDuplexConnection alice = new ZwfDuplexConnection(1, aliceSession,
				new ZwfStreamCounter(new MemStore()), crypto, ratchet,
				aliceRatchet, cipherFactory(), aIn, aOut);
		ZwfDuplexConnection bob = new ZwfDuplexConnection(2, bobSession,
				new ZwfStreamCounter(new MemStore()), crypto, ratchet,
				bobRatchet, cipherFactory(), bIn, bOut);
		return new Link(alice, bob);
	}

	private Link connectVia(SecretKey root, Mode3FullRatchet aliceRatchet,
			Mode3FullX25519Store bobStore, ZwfStreamCounter aliceCounter,
			ZwfStreamCounter bobCounter) throws IOException {
		ZtpConnectionEstablisher aliceSide = new ZtpConnectionEstablisher(
				crypto, ratchet, aliceRatchet,
				new ZwfSessionFactory(crypto, aliceRatchet), aliceCounter,
				cipherFactory());
		ZtpConnectionEstablisher bobSide = new ZtpConnectionEstablisher(
				crypto, ratchet, current, new ZwfSessionFactory(crypto, current),
				bobCounter, cipherFactory(), bobStore);
		PipedOutputStream aOut = new PipedOutputStream();
		PipedInputStream bIn = new PipedInputStream(aOut, 1 << 20);
		PipedOutputStream bOut = new PipedOutputStream();
		PipedInputStream aIn = new PipedInputStream(bOut, 1 << 20);
		ZwfDuplexConnection alice = aliceSide.resume(1,
				new SecretKey(root.getBytes().clone()), true, aIn, aOut);
		ZwfDuplexConnection bob = bobSide.resume(2,
				new SecretKey(root.getBytes().clone()), false, bIn, bOut);
		return new Link(alice, bob);
	}

	private static byte[] utf8(String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}

	private static void aliceToBob(Link l, String text) throws IOException {
		l.alice.sendMessage(utf8(text));
		assertArrayEquals(utf8(text), l.bob.receiveMessage());
	}

	private static void bobToAlice(Link l, String text) throws IOException {
		l.bob.sendMessage(utf8(text));
		assertArrayEquals(utf8(text), l.alice.receiveMessage());
	}
}
