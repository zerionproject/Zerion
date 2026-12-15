package org.zerionproject.core.crypto.pcs;

import org.zerionproject.core.api.crypto.AgreementPublicKey;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyParser;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.crypto.pcs.KpId;
import org.zerionproject.core.api.crypto.pcs.MlKemEncapsulation;
import org.zerionproject.core.api.crypto.pcs.MlKemKeyPair;
import org.zerionproject.core.api.crypto.pcs.MlKemProvider;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet.PqRecvResult;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet.PqSendResult;
import org.zerionproject.core.api.crypto.pcs.Mode3FullState;
import org.zerionproject.core.api.crypto.pcs.PcsException;
import org.zerionproject.core.test.TestSecureRandomProvider;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MLKEM_CIPHERTEXT_SIZE;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_SEND_ROTATION_INTERVAL;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_X25519_MLKEM_LABEL;

public class Mode3FullX25519RatchetTest {

	private static final String[] SMALL_ORDER = {
			"0000000000000000000000000000000000000000000000000000000000000000",
			"0100000000000000000000000000000000000000000000000000000000000000",
			"e0eb7a7c3b41b8ae1656e3faf19fc46ada098deb9c32b1fd866205165f49b800",
			"5f9c95bca3508c24b1d0b1559c83ef5b04445cc4581c8e86d8224eddd09f1157",
			"ecffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f",
			"edffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f",
			"eeffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f"
	};

	private CryptoComponent crypto;
	private MlKemProvider mlKem;
	private Mode3FullRatchetImpl ratchet;
	private Mode3FullX25519 x25519;

	@Before
	public void setUp() throws Exception {
		Class<?> cryptoImplClass = Class.forName(
				"org.zerionproject.core.crypto.CryptoComponentImpl");
		Constructor<?> constructor = cryptoImplClass.getDeclaredConstructor(
				Class.forName(
						"org.zerionproject.core.api.system.SecureRandomProvider"),
				Class.forName(
						"org.zerionproject.core.crypto.PasswordBasedKdf"));
		constructor.setAccessible(true);
		crypto = (CryptoComponent) constructor.newInstance(
				new TestSecureRandomProvider(), null);
		mlKem = new MlKemProviderImpl(crypto.getSecureRandom());
		ratchet = new Mode3FullRatchetImpl(crypto, mlKem);
		x25519 = new Mode3FullX25519(crypto);
	}

	@Test
	public void knownAnswerVectorForTheCombinedSecretAndBothKeys()
			throws Exception {
		KeyParser parser = crypto.getAgreementKeyParser();
		byte[] alicePriv = parser.parsePrivateKey(hex(
				"77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))
				.getEncoded();
		byte[] alicePub = hex(
				"8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a");
		byte[] bobPriv = parser.parsePrivateKey(hex(
				"5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"))
				.getEncoded();
		byte[] bobPub = hex(
				"de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f");
		MlKemKeyPair alice = withX25519(mlKem.generateKeyPair(), alicePub,
				alicePriv);
		MlKemKeyPair bob = withX25519(mlKem.generateKeyPair(), bobPub,
				bobPriv);
		byte[] ss = range(0x00);
		byte[] ct = ciphertext();
		SecretKey mk = new SecretKey(range(0x20));
		SecretKey ck = new SecretKey(range(0x40));

		byte[] hs = hex(
				"2cc415c89b78241890958f93248a1629b1d2231586c6fa4fb9d15bf8fc30e280");
		assertArrayEquals(hs,
				x25519.combine(alice, bobPub, ss, ct, alicePub, bobPub));
		assertArrayEquals(hs,
				x25519.combine(bob, alicePub, ss, ct, alicePub, bobPub));
		byte[] fromBob = hex(
				"ba612b6ad30670bae6a154ad0bb7b364beecb4825e41df13f8e0afd3fae9a5e1");
		assertArrayEquals(fromBob,
				x25519.combine(bob, alicePub, ss, ct, bobPub, alicePub));
		assertArrayEquals(fromBob,
				x25519.combine(alice, bobPub, ss, ct, bobPub, alicePub));
		assertArrayEquals(hex(
				"537f6566945503ea05802ef87be27251bb75348ca12031cbf81dbb358332da48"),
				ratchet.deriveX25519MlKemMessageKey(mk, hs).getBytes());
		assertArrayEquals(hex(
				"be53aa0fd3f244b77f98872a1f565c33fd528612b416e4c252e74252cb58b15b"),
				ratchet.mixX25519MlKemSecretIntoChainKey(ck, hs).getBytes());
		assertArrayEquals(range(0x00), ss);
		byte[] otherCt = ct.clone();
		otherCt[0] ^= 1;
		assertFalse(Arrays.equals(hs,
				x25519.combine(alice, bobPub, ss, otherCt, alicePub, bobPub)));
	}

	@Test
	public void theRatchetPutsTheSenderKeyFirstInBothDirections()
			throws Exception {
		KeyParser parser = crypto.getAgreementKeyParser();
		byte[] alicePub = hex(
				"8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a");
		byte[] bobPub = hex(
				"de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f");
		MlKemKeyPair alice = withX25519(mlKem.generateKeyPair(), alicePub,
				parser.parsePrivateKey(hex(
						"77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))
						.getEncoded());
		MlKemKeyPair bob = withX25519(mlKem.generateKeyPair(), bobPub,
				parser.parsePrivateKey(hex(
						"5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"))
						.getEncoded());
		Mode3FullRatchetImpl fixed =
				new Mode3FullRatchetImpl(crypto, new FixedMlKem(mlKem));
		Mode3FullState aliceState = new Mode3FullState(bob.getEncapsulationKey(),
				bobPub, alice, new LinkedHashMap<>(), 0, null);
		Mode3FullState bobState = new Mode3FullState(alice.getEncapsulationKey(),
				alicePub, bob, new LinkedHashMap<>(), 0, null);

		PqSendResult fromAlice = fixed.pqEncapsulateSend(aliceState, 0, 0);
		assertFalse(fromAlice.isRotated());
		assertArrayEquals(alicePub, fromAlice.getX25519Advertise());
		byte[] hs = hex(
				"2cc415c89b78241890958f93248a1629b1d2231586c6fa4fb9d15bf8fc30e280");
		assertArrayEquals(hs, fromAlice.getSharedSecret());
		assertArrayEquals(hs, fixed.pqDecapsulateRecv(bobState,
				fromAlice.getKpIdUsed(), fromAlice.getCiphertext(),
				fromAlice.getPkAdvertise(), fromAlice.getX25519Advertise())
				.getSharedSecret());

		PqSendResult fromBob = fixed.pqEncapsulateSend(bobState, 0, 0);
		byte[] hsBob = hex(
				"ba612b6ad30670bae6a154ad0bb7b364beecb4825e41df13f8e0afd3fae9a5e1");
		assertArrayEquals(hsBob, fromBob.getSharedSecret());
		assertArrayEquals(hsBob, fixed.pqDecapsulateRecv(aliceState,
				fromBob.getKpIdUsed(), fromBob.getCiphertext(),
				fromBob.getPkAdvertise(), fromBob.getX25519Advertise())
				.getSharedSecret());
	}

	@Test
	public void theCombinedKeysDifferFromTheMlKemOnlyKeys() {
		SecretKey mk = new SecretKey(range(0x20));
		SecretKey ck = new SecretKey(range(0x40));
		byte[] secret = range(0x00);
		assertArrayEquals(hex(
				"88d4f316c47f8e82ff8c3a43abea190498fa4bf6da994527e8af39ab9eb0a86b"),
				ratchet.deriveHybridMessageKey(mk, secret).getBytes());
		assertFalse(Arrays.equals(
				ratchet.deriveHybridMessageKey(mk, secret).getBytes(),
				ratchet.deriveX25519MlKemMessageKey(mk, secret).getBytes()));
		assertFalse(Arrays.equals(
				ratchet.mixPqSecretIntoChainKey(ck, secret).getBytes(),
				ratchet.mixX25519MlKemSecretIntoChainKey(ck, secret)
						.getBytes()));
		assertFalse(Arrays.equals(
				ratchet.deriveX25519MlKemMessageKey(mk, secret).getBytes(),
				ratchet.mixX25519MlKemSecretIntoChainKey(mk, secret)
						.getBytes()));
	}

	@Test
	public void everyKeyPairCarriesAFreshX25519KeyPair() {
		Mode3FullState s = ratchet.createInitialState();
		MlKemKeyPair first = s.getOurActiveKeyPair();
		assertTrue(first.hasX25519());
		s = s.withRecvAdvanceMlKemOnly(mlKem.generateKeyPair().getEncapsulationKey());
		PqSendResult r = ratchet.pqEncapsulateSend(s,
				MODE3_FULL_SEND_ROTATION_INTERVAL - 1, 0);
		assertTrue(r.isRotated());
		MlKemKeyPair next = r.getNewState().getOurActiveKeyPair();
		assertTrue(next.hasX25519());
		assertFalse(Arrays.equals(first.getX25519PublicKey(),
				next.getX25519PublicKey()));
		assertArrayEquals(next.getX25519PublicKey(), r.getX25519Advertise());
		assertTrue(Mode3FullX25519.isAcceptablePublicKey(
				next.getX25519PublicKey()));
	}

	@Test
	public void bothDirectionsRunTheStepOnEveryFrameWithASecret()
			throws Exception {
		Mode3FullState[] alice = {ratchet.createInitialState()};
		Mode3FullState[] bob = {ratchet.createInitialState()};

		PqSendResult opening = send(alice, 0);
		assertNull(opening.getSharedSecret());
		assertFalse(opening.isX25519Hybrid());
		assertNotNull(opening.getX25519Advertise());
		assertNull(receive(bob, opening, true).getSharedSecret());
		assertArrayEquals(opening.getX25519Advertise(),
				bob[0].getTheirActiveX25519Pk());

		long aliceSends = 1, bobSends = 0;
		int aliceRotations = 0, bobRotations = 0;
		for (int i = 0; i < 3 * MODE3_FULL_SEND_ROTATION_INTERVAL; i++) {
			PqSendResult fromBob = send(bob, bobSends);
			bobSends = fromBob.isRotated() ? 0 : bobSends + 1;
			if (fromBob.isRotated()) bobRotations++;
			assertStep(fromBob, receive(alice, fromBob, true));
			PqSendResult fromAlice = send(alice, aliceSends);
			aliceSends = fromAlice.isRotated() ? 0 : aliceSends + 1;
			if (fromAlice.isRotated()) aliceRotations++;
			assertStep(fromAlice, receive(bob, fromAlice, true));
		}
		assertTrue(aliceRotations >= 2);
		assertTrue(bobRotations >= 2);
	}

	@Test
	public void framesMadeToRetiredKeyPairsStillRunTheStep() throws Exception {
		Mode3FullState[] alice = {ratchet.createInitialState()};
		Mode3FullState[] bob = {ratchet.createInitialState()};
		receive(bob, send(alice, 0), true);
		receive(alice, send(bob, 0), true);

		PqSendResult[] delayed = new PqSendResult[3];
		for (int i = 0; i < delayed.length; i++) {
			delayed[i] = send(bob, MODE3_FULL_SEND_ROTATION_INTERVAL - 1);
			assertTrue(delayed[i].isRotated());
		}
		PqSendResult toOldest = send(alice, 1);
		assertStep(toOldest, receive(bob, toOldest, true));

		assertStep(delayed[0], receive(alice, delayed[0], true));
		PqSendResult toSecond = send(alice, 2);
		assertStep(toSecond, receive(bob, toSecond, true));

		assertStep(delayed[1], receive(alice, delayed[1], true));
		assertStep(delayed[2], receive(alice, delayed[2], true));
		PqSendResult toNewest = send(alice, 3);
		assertEquals(KpId.of(bob[0].getOurActiveKeyPair()
				.getEncapsulationKey()), toNewest.getKpIdUsed());
		assertStep(toNewest, receive(bob, toNewest, true));
	}

	@Test
	public void aPeerWithoutTheFlagStaysOnMlKemOnlyInBothDirections()
			throws Exception {
		Mode3FullState[] older = {new Mode3FullState(null,
				mlKem.generateKeyPair(), new LinkedHashMap<>(), 0)};
		Mode3FullState[] current = {ratchet.createInitialState()};

		PqSendResult opening = send(older, 0);
		assertNull(opening.getX25519Advertise());
		receive(current, opening, false);
		assertNull(current[0].getTheirActiveX25519Pk());

		for (int i = 0; i < 4; i++) {
			PqSendResult fromCurrent = send(current, i);
			assertNotNull(fromCurrent.getX25519Advertise());
			assertFalse(fromCurrent.isX25519Hybrid());
			PqRecvResult atOlder = ratchet.pqDecapsulateRecv(older[0],
					fromCurrent.getKpIdUsed(), fromCurrent.getCiphertext(),
					fromCurrent.getPkAdvertise());
			older[0] = atOlder.getNewState();
			assertFalse(atOlder.isX25519Hybrid());
			assertArrayEquals(fromCurrent.getSharedSecret(),
					atOlder.getSharedSecret());

			PqSendResult fromOlder = send(older, i + 1);
			assertFalse(fromOlder.isX25519Hybrid());
			PqRecvResult atCurrent = receive(current, fromOlder, false);
			assertFalse(atCurrent.isX25519Hybrid());
			assertArrayEquals(fromOlder.getSharedSecret(),
					atCurrent.getSharedSecret());
		}
	}

	@Test
	public void smallOrderAndNonCanonicalKeysAreRefused() {
		byte[] zeroCt = new byte[MLKEM_CIPHERTEXT_SIZE];
		byte[] peerPk = mlKem.generateKeyPair().getEncapsulationKey();
		byte[] honest = crypto.generateAgreementKeyPair().getPublic()
				.getEncoded();
		byte[] topBit = honest.clone();
		topBit[31] |= (byte) 0x80;
		byte[] aboveP = hex(
				"f0ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f");
		java.util.List<byte[]> refused = new java.util.ArrayList<>();
		for (String s : SMALL_ORDER) {
			refused.add(hex(s));
			byte[] high = hex(s);
			high[31] |= (byte) 0x80;
			refused.add(high);
		}
		refused.add(topBit);
		refused.add(aboveP);
		refused.add(new byte[31]);
		for (byte[] key : refused) {
			assertFalse(Mode3FullX25519.isAcceptablePublicKey(key));
			Mode3FullState state = ratchet.createInitialState();
			try {
				ratchet.pqDecapsulateRecv(state, null, zeroCt, peerPk, key);
				fail();
			} catch (PcsException expected) {
			}
			try {
				state.withRecvAdvanceHybrid(peerPk, key);
				fail();
			} catch (IllegalArgumentException expected) {
			}
		}
		assertTrue(Mode3FullX25519.isAcceptablePublicKey(honest));
	}

	@Test
	public void anAllZeroAgreementIsRefused() throws Exception {
		for (String s : SMALL_ORDER) {
			try {
				crypto.deriveSharedSecret(MODE3_FULL_X25519_MLKEM_LABEL,
						new AgreementPublicKey(hex(s)),
						crypto.generateAgreementKeyPair());
				fail();
			} catch (GeneralSecurityException expected) {
			}
			CryptoComponent zeroAgreement = agreeingWith(hex(s));
			Mode3FullRatchetImpl r = new Mode3FullRatchetImpl(zeroAgreement,
					mlKem);
			Mode3FullState[] alice = {r.createInitialState()};
			Mode3FullState[] bob = {r.createInitialState()};
			receive(r, bob, send(r, alice, 0), true);
			try {
				send(r, bob, 0);
				fail();
			} catch (IllegalStateException expected) {
				assertTrue(expected.getCause()
						instanceof GeneralSecurityException);
			}
			Mode3FullState[] sender = {ratchet.createInitialState()};
			Mode3FullState[] receiver = {r.createInitialState()};
			receive(ratchet, sender, send(r, receiver, 0), true);
			PqSendResult honest = send(ratchet, sender, 1);
			assertTrue(Mode3FullX25519.isAcceptablePublicKey(
					honest.getX25519Advertise()));
			try {
				receive(r, receiver, honest, true);
				fail();
			} catch (PcsException expected) {
			}
		}
	}

	private CryptoComponent agreeingWith(byte[] smallOrder) {
		return (CryptoComponent) Proxy.newProxyInstance(
				CryptoComponent.class.getClassLoader(),
				new Class<?>[] {CryptoComponent.class}, (proxy, method, args) -> {
					Object[] a = args;
					if (method.getName().equals("deriveSharedSecret")
							&& args.length == 4
							&& MODE3_FULL_X25519_MLKEM_LABEL.equals(args[0])) {
						a = args.clone();
						a[1] = new AgreementPublicKey(smallOrder);
					}
					try {
						return method.invoke(crypto, a);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}

	@Test
	public void aCopiedStateStopsAfterOneHonestStepEvenIfMlKemIsBroken()
			throws Exception {
		MlKemProvider broken = new SecretFromCiphertext(mlKem);
		Mode3FullRatchetImpl weak = new Mode3FullRatchetImpl(crypto, broken);
		Mode3FullState[] alice = {weak.createInitialState()};
		Mode3FullState[] bob = {weak.createInitialState()};
		receive(weak, bob, send(weak, alice, 0), true);
		receive(weak, alice, send(weak, bob, 0), true);

		MlKemKeyPair copied = copy(bob[0].getOurActiveKeyPair());

		PqSendResult before = send(weak, alice, 1);
		PqRecvResult atBob = receive(weak, bob, before, true);
		assertTrue(atBob.isX25519Hybrid());
		assertArrayEquals("the copy and a broken ML-KEM open frames before "
						+ "the step", before.getSharedSecret(),
				attacker(copied, before));

		PqSendResult honest = send(weak, bob,
				MODE3_FULL_SEND_ROTATION_INTERVAL - 1);
		assertTrue(honest.isRotated());
		receive(weak, alice, honest, true);

		PqSendResult after = send(weak, alice, 2);
		PqRecvResult atBobAfter = receive(weak, bob, after, true);
		assertTrue(atBobAfter.isX25519Hybrid());
		assertArrayEquals(after.getSharedSecret(),
				atBobAfter.getSharedSecret());
		assertArrayEquals("the broken ML-KEM gives the attacker its secret",
				sha256(after.getCiphertext()), broken.decapsulate(
						copied.getDecapsulationKey(), after.getCiphertext()));
		assertFalse("the copy no longer reaches the combined secret",
				Arrays.equals(after.getSharedSecret(),
						attacker(copied, after)));
		MlKemKeyPair withNewPublic = new MlKemKeyPair(
				copied.getEncapsulationKey(), copied.getDecapsulationKey(),
				copied.getEkSeed(), copied.getEkVector(),
				honest.getX25519Advertise(), copied.getX25519PrivateKey());
		assertFalse(Arrays.equals(after.getSharedSecret(),
				attacker(withNewPublic, after)));
	}

	@Test
	public void destroyingAKeyPairZeroesItsX25519PrivateKey() {
		Mode3FullState s = ratchet.createInitialState();
		MlKemKeyPair kp = s.getOurActiveKeyPair();
		byte[] priv = kp.getX25519PrivateKey();
		assertNotNull(priv);
		s.destroy();
		assertTrue(kp.isDestroyed());
		assertArrayEquals(new byte[32], priv);
		assertNull(s.findKeypairById(KpId.of(kp.getEncapsulationKey())));
	}

	private byte[] attacker(MlKemKeyPair copied, PqSendResult frame)
			throws GeneralSecurityException {
		byte[] mlKemSecret = sha256(frame.getCiphertext());
		return x25519.combine(copied, frame.getX25519Advertise(), mlKemSecret,
				frame.getCiphertext(), frame.getX25519Advertise(),
				copied.getX25519PublicKey());
	}

	private void assertStep(PqSendResult sent, PqRecvResult received) {
		assertNotNull(sent.getSharedSecret());
		assertTrue(sent.isX25519Hybrid());
		assertTrue(received.isX25519Hybrid());
		assertArrayEquals(sent.getSharedSecret(), received.getSharedSecret());
	}

	private PqSendResult send(Mode3FullState[] s, long ownSends) {
		return send(ratchet, s, ownSends);
	}

	private static PqSendResult send(Mode3FullRatchetImpl r,
			Mode3FullState[] s, long ownSends) {
		PqSendResult result = r.pqEncapsulateSend(s[0], ownSends, 0);
		s[0] = result.getNewState();
		return result;
	}

	private PqRecvResult receive(Mode3FullState[] s, PqSendResult frame,
			boolean flag) throws PcsException {
		return receive(ratchet, s, frame, flag);
	}

	private static PqRecvResult receive(Mode3FullRatchetImpl r,
			Mode3FullState[] s, PqSendResult frame, boolean flag)
			throws PcsException {
		PqRecvResult result = r.pqDecapsulateRecv(s[0], frame.getKpIdUsed(),
				frame.getCiphertext(), frame.getPkAdvertise(),
				flag ? frame.getX25519Advertise() : null);
		Mode3FullState next = result.getNewState();
		s[0] = next.withPeerUsedKpId(next.getPeerUsedKpId());
		return result;
	}

	private static MlKemKeyPair withX25519(MlKemKeyPair kp, byte[] pub,
			byte[] priv) {
		return new MlKemKeyPair(kp.getEncapsulationKey(),
				kp.getDecapsulationKey(), kp.getEkSeed(), kp.getEkVector(), pub,
				priv);
	}

	private static MlKemKeyPair copy(MlKemKeyPair kp) {
		return new MlKemKeyPair(kp.getEncapsulationKey().clone(),
				kp.getDecapsulationKey().clone(), kp.getEkSeed().clone(),
				kp.getEkVector().clone(), kp.getX25519PublicKey().clone(),
				kp.getX25519PrivateKey().clone());
	}

	private static byte[] sha256(byte[] b) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(b);
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}

	private static byte[] ciphertext() {
		byte[] ct = new byte[MLKEM_CIPHERTEXT_SIZE];
		for (int i = 0; i < ct.length; i++) ct[i] = (byte) (0x60 + i);
		return ct;
	}

	private static byte[] range(int start) {
		byte[] b = new byte[32];
		for (int i = 0; i < 32; i++) b[i] = (byte) (start + i);
		return b;
	}

	private static byte[] hex(String s) {
		byte[] out = new byte[s.length() / 2];
		for (int i = 0; i < out.length; i++) {
			out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
		}
		return out;
	}

	private static final class FixedMlKem implements MlKemProvider {

		private final MlKemProvider real;

		private FixedMlKem(MlKemProvider real) {
			this.real = real;
		}

		@Override
		public MlKemKeyPair generateKeyPair() {
			return real.generateKeyPair();
		}

		@Override
		public MlKemEncapsulation encapsulate(byte[] encapsulationKey) {
			return new MlKemEncapsulation(ciphertext(), range(0x00));
		}

		@Override
		public boolean isValidEncapsulationKey(byte[] encapsulationKey) {
			return real.isValidEncapsulationKey(encapsulationKey);
		}

		@Override
		public byte[] decapsulate(byte[] decapsulationKey, byte[] ciphertext) {
			if (!Arrays.equals(ciphertext(), ciphertext)) {
				throw new AssertionError();
			}
			return range(0x00);
		}

		@Override
		public byte[] hashEkSeedAndVector(byte[] ekSeed, byte[] ekVector) {
			return real.hashEkSeedAndVector(ekSeed, ekVector);
		}

		@Override
		public boolean verifyEkHash(byte[] ekSeed, byte[] ekVector,
				byte[] expectedHash) {
			return real.verifyEkHash(ekSeed, ekVector, expectedHash);
		}
	}

	private static final class SecretFromCiphertext implements MlKemProvider {

		private final MlKemProvider real;

		private SecretFromCiphertext(MlKemProvider real) {
			this.real = real;
		}

		@Override
		public MlKemKeyPair generateKeyPair() {
			return real.generateKeyPair();
		}

		@Override
		public MlKemEncapsulation encapsulate(byte[] encapsulationKey) {
			byte[] ct = real.encapsulate(encapsulationKey).getCiphertext();
			return new MlKemEncapsulation(ct, sha256(ct));
		}

		@Override
		public boolean isValidEncapsulationKey(byte[] encapsulationKey) {
			return real.isValidEncapsulationKey(encapsulationKey);
		}

		@Override
		public byte[] decapsulate(byte[] decapsulationKey, byte[] ciphertext) {
			return sha256(ciphertext);
		}

		@Override
		public byte[] hashEkSeedAndVector(byte[] ekSeed, byte[] ekVector) {
			return real.hashEkSeedAndVector(ekSeed, ekVector);
		}

		@Override
		public boolean verifyEkHash(byte[] ekSeed, byte[] ekVector,
				byte[] expectedHash) {
			return real.verifyEkHash(ekSeed, ekVector, expectedHash);
		}
	}
}
