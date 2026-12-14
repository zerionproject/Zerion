package org.zerionproject.core.crypto;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.crypto.async.AsyncPrekeyBundle;
import org.zerionproject.core.system.SystemClock;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.api.crypto.PostQuantumConstants.HYBRID_SIGNATURE_PUBLIC_KEY_BYTES;

public class AsyncPrekeyBundleFuzzTest {

	private static final int RANDOM_INPUTS = 1500;
	private static final int SAMPLED_FLIPS = 120;

	private final Random random = new Random(23);
	private CryptoComponent crypto;
	private byte[] identity;
	private byte[] valid;
	private byte[] signed;

	@Before
	public void setUp() throws Exception {
		crypto = new CryptoComponentImpl(() -> null,
				new ScryptKdf(new SystemClock()));
		KeyPair identitySig = crypto.generateHybridSignatureKeyPair();
		KeyPair identityAgree = crypto.generateHybridAgreementKeyPair();
		KeyPair signedPrekey = crypto.generateHybridAgreementKeyPair();
		List<AsyncPrekeyBundle.OneTimePrekey> oneTime = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			byte[] id = new byte[AsyncPrekeyBundle.ONE_TIME_PREKEY_ID_BYTES];
			random.nextBytes(id);
			oneTime.add(new AsyncPrekeyBundle.OneTimePrekey(id,
					crypto.generateHybridAgreementKeyPair().getPublic()
							.getEncoded()));
		}
		identity = identitySig.getPublic().getEncoded();
		valid = AsyncPrekeyBundle.createUnsigned(identity,
				identityAgree.getPublic().getEncoded(), 3L,
				signedPrekey.getPublic().getEncoded(), 9999999999L, oneTime)
				.encode();
		assertTrue(AsyncPrekeyBundle.decode(valid)
				.verifyFromContact(identity));
		signed = EarlierMeshForms.signedBundle(crypto, identity,
				identitySig.getPrivate(),
				identityAgree.getPublic().getEncoded(), 3L,
				signedPrekey.getPublic().getEncoded(), 9999999999L, oneTime);
		assertTrue(EarlierMeshForms.signedBundleSignaturesHold(crypto,
				signed));
	}

	@Test
	public void randomInputIsRefused() {
		for (int i = 0; i < RANDOM_INPUTS; i++) {
			byte[] in = new byte[random.nextInt(valid.length + 64)];
			random.nextBytes(in);
			if (i % 2 == 0 && in.length > 0) {
				in[0] = (byte) AsyncPrekeyBundle.VERSION_UNSIGNED;
			}
			if (i % 4 == 1 && in.length > 0) in[0] = 0x01;
			assertRefused(in, "random input " + i);
		}
	}

	@Test
	public void sampledBitFlipsNeverPassAsTheContactWithOtherIdentityBytes() {
		for (int i = 0; i < SAMPLED_FLIPS; i++) {
			byte[] mutated = valid.clone();
			int pos = random.nextInt(valid.length);
			mutated[pos] ^= (byte) (1 << random.nextInt(8));
			AsyncPrekeyBundle decoded;
			try {
				decoded = AsyncPrekeyBundle.decode(mutated);
			} catch (FormatException expected) {
				continue;
			} catch (RuntimeException e) {
				throw new AssertionError("byte " + pos + ": " + e, e);
			}
			assertTrue("byte " + pos, pos != 0);
			assertArrayEquals("byte " + pos, mutated, decoded.encode());
			boolean identityTouched =
					pos >= 1 && pos < 1 + HYBRID_SIGNATURE_PUBLIC_KEY_BYTES;
			assertEquals("byte " + pos, !identityTouched,
					decoded.verifyFromContact(identity));
		}
	}

	@Test
	public void everyVersionByteFlipIsRefused() {
		for (int bit = 0; bit < 8; bit++) {
			byte[] mutated = valid.clone();
			mutated[0] ^= (byte) (1 << bit);
			assertRefused(mutated, "version bit " + bit);
		}
	}

	@Test
	public void everyTruncationIsRefused() {
		for (int len = 0; len < valid.length; len += 7) {
			assertRefused(Arrays.copyOf(valid, len), "truncated to " + len);
		}
		assertRefused(Arrays.copyOf(valid, valid.length - 1),
				"truncated by one");
	}

	@Test
	public void signedBundleIsRefusedWhateverIsChangedInIt() {
		assertRefused(signed, "signed bundle");
		for (int i = 0; i < SAMPLED_FLIPS; i++) {
			byte[] mutated = signed.clone();
			int pos = random.nextInt(signed.length);
			mutated[pos] ^= (byte) (1 << random.nextInt(8));
			assertRefused(mutated, "signed byte " + pos);
		}
		for (int version = 0; version < 256; version++) {
			byte[] mutated = signed.clone();
			mutated[0] = (byte) version;
			assertRefused(mutated, "signed body under version " + version);
		}
		for (int len = 0; len < signed.length; len += 11) {
			assertRefused(Arrays.copyOf(signed, len),
					"signed truncated to " + len);
		}
	}

	private void assertRefused(byte[] in, String what) {
		try {
			AsyncPrekeyBundle.decode(in);
			fail(what + ": accepted");
		} catch (FormatException expected) {
		} catch (RuntimeException e) {
			throw new AssertionError(what + ": " + e, e);
		}
	}
}
