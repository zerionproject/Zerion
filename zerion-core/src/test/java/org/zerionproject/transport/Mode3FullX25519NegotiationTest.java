package org.zerionproject.transport;

import org.zerionproject.core.api.FormatException;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_SEND_ROTATION_INTERVAL;

public class Mode3FullX25519NegotiationTest {

	private static final String STEP_REQUIRED =
			"Mode 3-Full X25519 step required";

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
	public void twoCurrentSidesRunTheStepOnEveryFrameWithASecret()
			throws Exception {
		Counting alice = new Counting(current);
		Counting bob = new Counting(current);
		Link l = connect(randomRoot(), alice, bob);
		for (int i = 0; i < 40; i++) {
			aliceToBob(l, "a" + i);
			bobToAlice(l, "b" + i);
		}
		assertEquals(0, alice.plainSends.get());
		assertEquals(0, bob.plainSends.get());
		assertEquals(0, alice.plainReceives.get());
		assertEquals(0, bob.plainReceives.get());
		assertTrue(alice.hybridSends.get() >= 39);
		assertTrue(bob.hybridReceives.get() >= 39);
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
			Counting now = new Counting(current);
			Mode3FullRatchet older = new OlderRatchet(current, false);
			Link l = olderIsAlice ? connect(randomRoot(), older, now)
					: connect(randomRoot(), now, older);
			for (int i = 0; i < 40; i++) {
				aliceToBob(l, "a" + i);
				bobToAlice(l, "b" + i);
			}
			assertEquals(0, now.hybridSends.get());
			assertEquals(0, now.hybridReceives.get());
			assertTrue(now.plainSends.get() >= 39);
			assertTrue(l.alice.lastFrameCarriedPqSecret());
			assertTrue(l.bob.lastFrameCarriedPqSecret());
			ZwfDuplexConnection side = olderIsAlice ? l.bob : l.alice;
			assertNull(side.currentMode3FullState().getTheirActiveX25519Pk());
			l.close();
		}
	}

	@Test(timeout = 60_000)
	public void eachConnectionDecidesForItselfSoAnOlderBuildStillConnects()
			throws Exception {
		SecretKey root = randomRoot();
		Counting first = new Counting(current);
		Link hybrid = connect(root, current, first);
		aliceToBob(hybrid, "one");
		bobToAlice(hybrid, "two");
		aliceToBob(hybrid, "three");
		assertTrue(first.hybridReceives.get() > 0);
		hybrid.close();

		Counting second = new Counting(current);
		Link older = connect(root, new OlderRatchet(current, false), second);
		for (int i = 0; i < 4; i++) {
			aliceToBob(older, "a" + i);
			bobToAlice(older, "b" + i);
		}
		assertEquals(0, second.hybridReceives.get());
		assertTrue(older.bob.lastFrameCarriedPqSecret());
		older.close();
	}

	@Test(timeout = 60_000)
	public void aFrameWithoutTheFlagAfterOneWithItIsRefused()
			throws Exception {
		OlderRatchet switching = new OlderRatchet(current, true);
		Link l = connect(randomRoot(), switching, current);
		aliceToBob(l, "opening with the flag");
		switching.older.set(true);
		l.alice.sendMessage(utf8("downgraded"));
		try {
			l.bob.receiveMessage();
			fail("a frame without the flag must not open once the peer "
					+ "has sent one with it");
		} catch (FormatException expected) {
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

	@Test(timeout = 60_000)
	public void aFlaggedFrameWhoseSecretIsNotCombinedIsRefused()
			throws Exception {
		Link l = connect(randomRoot(), current, new UncombinedReceiver(current));
		aliceToBob(l, "opening");
		bobToAlice(l, "answer");
		l.alice.sendMessage(utf8("flagged with a secret"));
		try {
			l.bob.receiveMessage();
			fail();
		} catch (FormatException expected) {
		}
		l.close();
	}

	@Test(timeout = 60_000)
	public void aSenderThatRanTheStepRefusesToSendWithoutIt()
			throws Exception {
		OlderRatchet switching = new OlderRatchet(current, true);
		Link l = connect(randomRoot(), switching, current);
		for (int i = 0; i < 4; i++) {
			aliceToBob(l, "a" + i);
			bobToAlice(l, "b" + i);
		}
		switching.sendOnlyOlder.set(true);
		try {
			l.alice.sendMessage(utf8("downgraded"));
			fail();
		} catch (IOException expected) {
			assertEquals(STEP_REQUIRED, expected.getMessage());
		}
		l.close();
	}

	@Test
	public void aSenderHoldingThePeersKeyRefusesAStepWithoutItAndWipesTheRotatedKeyPair()
			throws Exception {
		Mode3FullState peer = current.createInitialState();
		Mode3FullState state = current.createInitialState()
				.withRecvAdvanceHybrid(
						peer.getOurActiveKeyPair().getEncapsulationKey(),
						peer.getOurActiveKeyPair().getX25519PublicKey());
		AtomicReference<Mode3FullRatchet.PqSendResult> made =
				new AtomicReference<>();
		Mode3FullRatchet rotatingWithout = new OlderRatchet(current, false) {
			@Override
			public PqSendResult pqEncapsulateSend(Mode3FullState s,
					long ownSends, long received) {
				PqSendResult r = super.pqEncapsulateSend(s,
						MODE3_FULL_SEND_ROTATION_INTERVAL - 1, received);
				made.set(r);
				return r;
			}
		};
		SecretKey root = randomRoot();
		PcsSessionState s = PcsSessionState.createInitialMode3Full(root, root,
				null, state);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter encrypter = new ZwfMode3FullStreamEncrypter(
				out, new XSalsa20Poly1305AuthenticatedCipher(), ratchet,
				rotatingWithout, 1, new byte[16], new byte[24], randomRoot(), s,
				null);
		try {
			encrypter.writeFrame(new byte[1], 1, false);
			fail();
		} catch (IOException expected) {
			assertEquals(STEP_REQUIRED, expected.getMessage());
		}
		Mode3FullRatchet.PqSendResult refused = made.get();
		assertNotNull(refused);
		assertTrue(refused.isRotated());
		assertTrue(refused.getNewState().getOurActiveKeyPair().isDestroyed());
		assertArrayEquals(new byte[32], refused.getSharedSecret());
		assertTrue(out.size() < 4096);

		ZwfMode3FullStreamEncrypter hybrid = new ZwfMode3FullStreamEncrypter(
				new ByteArrayOutputStream(),
				new XSalsa20Poly1305AuthenticatedCipher(), ratchet, current, 1,
				new byte[16], new byte[24], randomRoot(),
				PcsSessionState.createInitialMode3Full(root, root, null,
						current.createInitialState().withRecvAdvanceHybrid(
								peer.getOurActiveKeyPair().getEncapsulationKey(),
								peer.getOurActiveKeyPair()
										.getX25519PublicKey())),
				null);
		hybrid.writeFrame(new byte[1], 1, false);
	}

	private static class Counting extends Delegating {

		final AtomicInteger hybridSends = new AtomicInteger();
		final AtomicInteger plainSends = new AtomicInteger();
		final AtomicInteger hybridReceives = new AtomicInteger();
		final AtomicInteger plainReceives = new AtomicInteger();

		Counting(Mode3FullRatchet delegate) {
			super(delegate);
		}

		@Override
		public PqSendResult pqEncapsulateSend(Mode3FullState state,
				long ownSends, long received) {
			PqSendResult r = delegate.pqEncapsulateSend(state, ownSends,
					received);
			if (r.getSharedSecret() != null) {
				(r.isX25519Hybrid() ? hybridSends : plainSends)
						.incrementAndGet();
			}
			return r;
		}

		@Override
		public PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
				byte[] ciphertext, byte[] theirNewPqPk,
				@Nullable byte[] theirX25519Pk) throws PcsException {
			PqRecvResult r = delegate.pqDecapsulateRecv(state, kpId, ciphertext,
					theirNewPqPk, theirX25519Pk);
			if (r.getSharedSecret() != null) {
				(r.isX25519Hybrid() ? hybridReceives : plainReceives)
						.incrementAndGet();
			}
			return r;
		}
	}

	private static class UncombinedReceiver extends OlderRatchet {

		UncombinedReceiver(Mode3FullRatchet delegate) {
			super(delegate, false);
		}

		@Override
		public PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
				byte[] ciphertext, byte[] theirNewPqPk,
				@Nullable byte[] theirX25519Pk) throws PcsException {
			PqRecvResult r = delegate.pqDecapsulateRecv(strip(state), kpId,
					ciphertext, theirNewPqPk, theirX25519Pk);
			return new PqRecvResult(r.getSharedSecret(), strip(r.getNewState()),
					r.isX25519Hybrid());
		}
	}

	private static class OlderRatchet extends Delegating {

		final AtomicBoolean older = new AtomicBoolean();
		final AtomicBoolean sendOnlyOlder = new AtomicBoolean();
		private final boolean startCurrent;

		OlderRatchet(Mode3FullRatchet delegate, boolean startCurrent) {
			super(delegate);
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
			if (!older.get() && !sendOnlyOlder.get()) {
				return delegate.pqEncapsulateSend(state, ownSends, received);
			}
			PqSendResult r = delegate.pqEncapsulateSend(strip(state),
					ownSends, received);
			return new PqSendResult(r.getPkAdvertise(), r.getCiphertext(),
					r.getKpIdUsed(), r.getSharedSecret(),
					strip(r.getNewState()), r.isRotated(), null, false);
		}

		@Override
		public PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
				byte[] ciphertext, byte[] theirNewPqPk,
				@Nullable byte[] theirX25519Pk) throws PcsException {
			if (!older.get()) {
				return delegate.pqDecapsulateRecv(state, kpId, ciphertext,
						theirNewPqPk, theirX25519Pk);
			}
			PqRecvResult r = delegate.pqDecapsulateRecv(strip(state), kpId,
					ciphertext, theirNewPqPk, null);
			return new PqRecvResult(r.getSharedSecret(), r.getNewState(),
					r.getSharedSecret() != null);
		}

		@Override
		public SecretKey deriveX25519MlKemMessageKey(SecretKey mk, byte[] hs) {
			return older.get() ? delegate.deriveHybridMessageKey(mk, hs)
					: delegate.deriveX25519MlKemMessageKey(mk, hs);
		}

		@Override
		public SecretKey mixX25519MlKemSecretIntoChainKey(SecretKey ck,
				byte[] hs) {
			return older.get() ? delegate.mixPqSecretIntoChainKey(ck, hs)
					: delegate.mixX25519MlKemSecretIntoChainKey(ck, hs);
		}

		static Mode3FullState strip(Mode3FullState s) {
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
					kp.getEkVector()) {
				@Override
				public void destroy() {
					super.destroy();
					kp.destroy();
				}
			};
		}
	}

	private abstract static class Delegating implements Mode3FullRatchet {

		final Mode3FullRatchet delegate;

		Delegating(Mode3FullRatchet delegate) {
			this.delegate = delegate;
		}

		@Override
		public Mode3FullState createInitialState() {
			return delegate.createInitialState();
		}

		@Override
		public PqSendResult pqEncapsulateSend(Mode3FullState state,
				long ownSends, long received) {
			return delegate.pqEncapsulateSend(state, ownSends, received);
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
			return delegate.pqDecapsulateRecv(state, kpId, ciphertext,
					theirNewPqPk, theirX25519Pk);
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
