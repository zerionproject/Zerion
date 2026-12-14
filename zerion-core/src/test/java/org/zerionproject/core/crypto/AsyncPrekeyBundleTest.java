package org.zerionproject.core.crypto;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.crypto.async.AsyncPrekeyBundle;
import org.zerionproject.core.system.SystemClock;
import org.zerionproject.core.util.ByteUtils;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.api.crypto.PostQuantumConstants.HYBRID_AGREEMENT_PUBLIC_KEY_BYTES;
import static org.zerionproject.core.api.crypto.PostQuantumConstants.HYBRID_SIGNATURE_BYTES;
import static org.zerionproject.core.api.crypto.PostQuantumConstants.HYBRID_SIGNATURE_PUBLIC_KEY_BYTES;

public class AsyncPrekeyBundleTest {

	private final Random random = new Random(3);
	private CryptoComponent crypto;
	private KeyPair identitySig;
	private KeyPair identityAgree;

	@Before
	public void setUp() {
		crypto = new CryptoComponentImpl(() -> null,
				new ScryptKdf(new SystemClock()));
		identitySig = crypto.generateHybridSignatureKeyPair();
		identityAgree = crypto.generateHybridAgreementKeyPair();
	}

	private List<AsyncPrekeyBundle.OneTimePrekey> oneTimePrekeys(int count) {
		List<AsyncPrekeyBundle.OneTimePrekey> oneTime = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			byte[] id = new byte[AsyncPrekeyBundle.ONE_TIME_PREKEY_ID_BYTES];
			random.nextBytes(id);
			oneTime.add(new AsyncPrekeyBundle.OneTimePrekey(id,
					crypto.generateHybridAgreementKeyPair().getPublic()
							.getEncoded()));
		}
		return oneTime;
	}

	private byte[] buildSigned(int oneTimeCount) throws Exception {
		KeyPair signedPrekey = crypto.generateHybridAgreementKeyPair();
		return EarlierMeshForms.signedBundle(crypto,
				identitySig.getPublic().getEncoded(), identitySig.getPrivate(),
				identityAgree.getPublic().getEncoded(), 3L,
				signedPrekey.getPublic().getEncoded(), 9999999999L,
				oneTimePrekeys(oneTimeCount));
	}

	private AsyncPrekeyBundle buildUnsigned(int oneTimeCount) {
		KeyPair signedPrekey = crypto.generateHybridAgreementKeyPair();
		return AsyncPrekeyBundle.createUnsigned(
				identitySig.getPublic().getEncoded(),
				identityAgree.getPublic().getEncoded(), 3L,
				signedPrekey.getPublic().getEncoded(), 9999999999L,
				oneTimePrekeys(oneTimeCount));
	}

	private static void assertRefused(byte[] encoded) {
		try {
			AsyncPrekeyBundle.decode(encoded);
			fail("expected FormatException");
		} catch (FormatException expected) {
		}
	}

	@Test
	public void unsignedBundleRoundTripsWithoutSignatureFields()
			throws Exception {
		AsyncPrekeyBundle b = buildUnsigned(3);
		byte[] enc = b.encode();
		assertEquals(AsyncPrekeyBundle.VERSION_UNSIGNED, enc[0] & 0xFF);
		assertEquals(buildSigned(3).length - 2 * HYBRID_SIGNATURE_BYTES,
				enc.length);
		AsyncPrekeyBundle d = AsyncPrekeyBundle.decode(enc);
		assertEquals(AsyncPrekeyBundle.VERSION_UNSIGNED, d.getVersion());
		assertEquals(3L, d.getSignedPrekeyId());
		assertEquals(9999999999L, d.getSignedPrekeyExpiry());
		assertEquals(3, d.getOneTimePrekeys().size());
		assertArrayEquals(b.getIdentitySigPub(), d.getIdentitySigPub());
		assertArrayEquals(b.getIdentityAgreePub(), d.getIdentityAgreePub());
		assertArrayEquals(b.getSignedPrekeyPub(), d.getSignedPrekeyPub());
		for (int i = 0; i < 3; i++) {
			assertArrayEquals(b.getOneTimePrekeys().get(i).id,
					d.getOneTimePrekeys().get(i).id);
			assertArrayEquals(b.getOneTimePrekeys().get(i).pub,
					d.getOneTimePrekeys().get(i).pub);
		}
		assertArrayEquals(enc, d.encode());
	}

	@Test
	public void encodingMatchesTheHandBuiltLayout() throws Exception {
		byte[] sigPub = identitySig.getPublic().getEncoded();
		byte[] agreePub = identityAgree.getPublic().getEncoded();
		byte[] signedPrekeyPub = crypto.generateHybridAgreementKeyPair()
				.getPublic().getEncoded();
		List<AsyncPrekeyBundle.OneTimePrekey> oneTime = oneTimePrekeys(2);
		long signedPrekeyId = 0x0A0B0C0DL;
		long expiry = 0x0102030405060708L;

		ByteArrayOutputStream expected = new ByteArrayOutputStream();
		expected.write(0x02);
		expected.write(sigPub, 0, sigPub.length);
		expected.write(agreePub, 0, agreePub.length);
		expected.write(new byte[] {0x0A, 0x0B, 0x0C, 0x0D}, 0, 4);
		expected.write(signedPrekeyPub, 0, signedPrekeyPub.length);
		expected.write(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}, 0, 8);
		expected.write(new byte[] {0, 2}, 0, 2);
		for (AsyncPrekeyBundle.OneTimePrekey p : oneTime) {
			expected.write(p.id, 0, p.id.length);
			expected.write(p.pub, 0, p.pub.length);
		}

		byte[] enc = AsyncPrekeyBundle.createUnsigned(sigPub, agreePub,
				signedPrekeyId, signedPrekeyPub, expiry, oneTime).encode();
		assertArrayEquals(expected.toByteArray(), enc);
		assertEquals(1 + HYBRID_SIGNATURE_PUBLIC_KEY_BYTES
				+ HYBRID_AGREEMENT_PUBLIC_KEY_BYTES + ByteUtils.INT_32_BYTES
				+ HYBRID_AGREEMENT_PUBLIC_KEY_BYTES + ByteUtils.INT_64_BYTES
				+ ByteUtils.INT_16_BYTES
				+ 2 * (16 + HYBRID_AGREEMENT_PUBLIC_KEY_BYTES), enc.length);
		AsyncPrekeyBundle d = AsyncPrekeyBundle.decode(expected.toByteArray());
		assertEquals(signedPrekeyId, d.getSignedPrekeyId());
		assertEquals(expiry, d.getSignedPrekeyExpiry());
	}

	@Test
	public void everyEncodedBundleStartsWithTheUnsignedVersion()
			throws Exception {
		for (int count : new int[] {0, 1, 5}) {
			AsyncPrekeyBundle b = buildUnsigned(count);
			byte[] enc = b.encode();
			assertEquals(0x02, enc[0] & 0xFF);
			assertEquals(0x02, b.getVersion());
			AsyncPrekeyBundle d = AsyncPrekeyBundle.decode(enc);
			assertEquals(0x02, d.encode()[0] & 0xFF);
			assertEquals(0x02, d.getVersion());
		}
	}

	@Test
	public void unsignedBundleIsAcceptedOnlyFromItsOwnContact()
			throws Exception {
		AsyncPrekeyBundle d = AsyncPrekeyBundle.decode(buildUnsigned(2)
				.encode());
		assertTrue(d.verifyFromContact(identitySig.getPublic().getEncoded()));
		KeyPair other = crypto.generateHybridSignatureKeyPair();
		assertFalse(d.verifyFromContact(other.getPublic().getEncoded()));
	}

	@Test
	public void signedBundleWithValidSignaturesIsRefused() throws Exception {
		for (int count : new int[] {0, 2}) {
			byte[] signed = buildSigned(count);
			assertEquals(0x01, signed[0] & 0xFF);
			assertTrue(EarlierMeshForms.signedBundleSignaturesHold(crypto,
					signed));
			assertRefused(signed);
		}
	}

	@Test
	public void versionByteChangedToTheSignedOneIsRefused() throws Exception {
		byte[] unsigned = buildUnsigned(1).encode();
		AsyncPrekeyBundle.decode(unsigned);
		unsigned[0] = 0x01;
		assertRefused(unsigned);
	}

	@Test
	public void signedBodyUnderTheUnsignedVersionByteIsRefused()
			throws Exception {
		for (int count : new int[] {0, 1, 4}) {
			byte[] enc = buildSigned(count);
			enc[0] = (byte) AsyncPrekeyBundle.VERSION_UNSIGNED;
			assertRefused(enc);
		}
	}

	@Test
	public void unsignedBundleWithTrailingBytesIsRefused() throws Exception {
		byte[] enc = buildUnsigned(1).encode();
		assertRefused(Arrays.copyOf(enc, enc.length + 1));
		assertRefused(Arrays.copyOf(enc, enc.length - 1));
	}

	@Test
	public void emptyOneTimePoolRoundTrips() throws Exception {
		AsyncPrekeyBundle d = AsyncPrekeyBundle.decode(buildUnsigned(0)
				.encode());
		assertEquals(0, d.getOneTimePrekeys().size());
		assertTrue(d.verifyFromContact(identitySig.getPublic().getEncoded()));
	}

	@Test
	public void decodeRejectsEveryOtherVersionByte() throws Exception {
		byte[] enc = buildUnsigned(1).encode();
		for (int version = 0; version < 256; version++) {
			if (version == AsyncPrekeyBundle.VERSION_UNSIGNED) continue;
			byte[] changed = enc.clone();
			changed[0] = (byte) version;
			assertRefused(changed);
		}
		assertRefused(new byte[0]);
		assertRefused(new byte[] {0x01});
		assertRefused(new byte[] {0x02});
	}
}
