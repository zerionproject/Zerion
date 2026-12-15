package org.zerionproject.crypto;

import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.crypto.pcs.MlKemEncapsulation;
import org.zerionproject.core.api.crypto.pcs.MlKemKeyPair;
import org.zerionproject.core.api.crypto.pcs.MlKemProvider;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet;
import org.zerionproject.core.api.crypto.pcs.Mode3FullState;
import org.zerionproject.core.api.crypto.pcs.PcsRatchet;
import org.zerionproject.core.api.crypto.pcs.PcsSessionState;
import org.zerionproject.core.crypto.XSalsa20Poly1305AuthenticatedCipher;
import org.zerionproject.core.crypto.pcs.PcsHeaderCodec;
import org.zerionproject.core.crypto.pcs.PcsRatchetImpl;
import org.zerionproject.core.test.TestSecureRandomProvider;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MLKEM_CIPHERTEXT_SIZE;
import static org.zerionproject.wire.ZwfConstants.FRAME_HEADER_LENGTH;
import static org.zerionproject.wire.ZwfConstants.FRAME_LENGTH;
import static org.zerionproject.wire.ZwfConstants.MAC_LENGTH;
import static org.zerionproject.wire.ZwfConstants.STREAM_HEADER_LENGTH;
import static org.zerionproject.wire.ZwfConstants.TAG_LENGTH;

public class ZwfMode3FullX25519StreamVectorTest {

	private static final String ALICE_PRIVATE =
			"77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a";
	private static final String ALICE_PUBLIC =
			"8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a";
	private static final String BOB_PRIVATE =
			"5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb";
	private static final String BOB_PUBLIC =
			"de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f";

	private CryptoComponent crypto;
	private PcsRatchet ratchet;
	private MlKemProvider real;
	private Mode3FullRatchet fixed;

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
		ratchet = new PcsRatchetImpl(crypto);
		Class<?> providerImpl = Class.forName(
				"org.zerionproject.core.crypto.pcs.MlKemProviderImpl");
		Constructor<?> providerCtor = providerImpl.getDeclaredConstructor(
				java.security.SecureRandom.class);
		providerCtor.setAccessible(true);
		real = (MlKemProvider) providerCtor.newInstance(
				crypto.getSecureRandom());
		Class<?> ratchetImpl = Class.forName(
				"org.zerionproject.core.crypto.pcs.Mode3FullRatchetImpl");
		Constructor<?> ratchetCtor = ratchetImpl.getDeclaredConstructor(
				CryptoComponent.class, MlKemProvider.class);
		ratchetCtor.setAccessible(true);
		fixed = (Mode3FullRatchet) ratchetCtor.newInstance(crypto,
				new FixedMlKem(real));
	}

	@Test
	public void bodySegmentsMatchTheVectorInBothDirections() throws Exception {
		MlKemKeyPair alice = keyPair(ALICE_PUBLIC, ALICE_PRIVATE);
		MlKemKeyPair bob = keyPair(BOB_PUBLIC, BOB_PRIVATE);

		runStream(7, true, alice, bob, new String[] {
				"b83277a91318bfa316c2d531b296a695d417fce9fa2fdb877809087b853b7134",
				"fd3a93cf51b80291780a2fe4cfd4ce8da416d4a1b91ab5fd77651d0003d6c415"
		});
		runStream(9, false, bob, alice, new String[] {
				"0abe7c8ca19f46218f661ce650088552d726ab4771aadb74911fab4075ff400d",
				"be7b9308b0e4c10ff6d60bc58e971567e887fc151f7013cae8e8b75d27a1bbc5"
		});
	}

	private void runStream(long streamId, boolean originatorIsAlice,
			MlKemKeyPair senderKp, MlKemKeyPair recipientKp, String[] expected)
			throws Exception {
		SecretKey root = new SecretKey(range(0x80, 32));
		byte[] salt = range(0xb0, 24);
		byte[] tag = range(0x10, TAG_LENGTH);
		SecretKey headerKey = new SecretKey(range(0x30, 32));
		Mode3FullState senderState = new Mode3FullState(
				recipientKp.getEncapsulationKey(),
				recipientKp.getX25519PublicKey(), copy(senderKp),
				new LinkedHashMap<>(), 0, null);
		Mode3FullState recipientState = new Mode3FullState(null, null,
				copy(recipientKp), new LinkedHashMap<>(), 0, null);
		byte[][] payloads = {range(0xa0, 32), range(0xc0, 32)};

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter encrypter = new ZwfMode3FullStreamEncrypter(
				out, new XSalsa20Poly1305AuthenticatedCipher(), ratchet, fixed,
				streamId, tag, salt, headerKey,
				PcsSessionState.createInitialMode3Full(root, root, null,
						senderState),
				null, null, null, null, originatorIsAlice);
		for (byte[] p : payloads) encrypter.writeFrame(p, p.length, false);
		byte[] wire = out.toByteArray();
		assertEquals(TAG_LENGTH + STREAM_HEADER_LENGTH
				+ payloads.length * FRAME_LENGTH, wire.length);

		int bodyOffset = FRAME_HEADER_LENGTH
				+ new PcsHeaderCodec().getMode3FullHeaderSize() + MAC_LENGTH;
		for (int i = 0; i < payloads.length; i++) {
			int start = TAG_LENGTH + STREAM_HEADER_LENGTH + i * FRAME_LENGTH
					+ bodyOffset;
			int end = TAG_LENGTH + STREAM_HEADER_LENGTH + (i + 1) * FRAME_LENGTH;
			assertArrayEquals(hex(expected[i]),
					sha256(Arrays.copyOfRange(wire, start, end)));
		}

		ZwfMode3FullStreamDecrypter decrypter = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(wire),
				new XSalsa20Poly1305AuthenticatedCipher(), ratchet, fixed, tag,
				streamId, headerKey,
				PcsSessionState.createInitialMode3Full(root, root, null,
						recipientState),
				null, null, null, null, originatorIsAlice);
		byte[] buf = new byte[FRAME_LENGTH];
		for (byte[] p : payloads) {
			int n = decrypter.readFrame(buf);
			assertArrayEquals(p, Arrays.copyOf(buf, n));
			assertEquals(true, decrypter.lastFrameCarriedPqSecret());
		}
	}

	private MlKemKeyPair keyPair(String x25519Public, String x25519Private)
			throws Exception {
		MlKemKeyPair kp = real.generateKeyPair();
		byte[] priv = crypto.getAgreementKeyParser().parsePrivateKey(
				hex(x25519Private)).getEncoded();
		return new MlKemKeyPair(kp.getEncapsulationKey(),
				kp.getDecapsulationKey(), kp.getEkSeed(), kp.getEkVector(),
				hex(x25519Public), priv);
	}

	private static MlKemKeyPair copy(MlKemKeyPair kp) {
		return new MlKemKeyPair(kp.getEncapsulationKey(),
				kp.getDecapsulationKey(), kp.getEkSeed(), kp.getEkVector(),
				kp.getX25519PublicKey(), kp.getX25519PrivateKey());
	}

	private static byte[] ciphertext() {
		byte[] ct = new byte[MLKEM_CIPHERTEXT_SIZE];
		for (int i = 0; i < ct.length; i++) ct[i] = (byte) (0x60 + i);
		return ct;
	}

	private static byte[] range(int start, int length) {
		byte[] b = new byte[length];
		for (int i = 0; i < length; i++) b[i] = (byte) (start + i);
		return b;
	}

	private static byte[] sha256(byte[] b) throws Exception {
		return MessageDigest.getInstance("SHA-256").digest(b);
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
			throw new AssertionError();
		}

		@Override
		public MlKemEncapsulation encapsulate(byte[] encapsulationKey) {
			return new MlKemEncapsulation(ciphertext(), range(0x00, 32));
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
			return range(0x00, 32);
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
