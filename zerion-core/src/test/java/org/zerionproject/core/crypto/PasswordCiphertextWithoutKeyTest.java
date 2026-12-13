package org.zerionproject.core.crypto;

import org.junit.Test;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.KeyStrengthener;
import org.zerionproject.core.api.crypto.KeyStrengthenerException;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.system.SystemClock;
import org.zerionproject.core.test.TestSecureRandomProvider;
import org.zerionproject.core.util.ByteUtils;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.api.crypto.DecryptionResult.INVALID_PASSWORD;
import static org.zerionproject.core.test.TestUtils.getRandomBytes;

public class PasswordCiphertextWithoutKeyTest {

	private static final int SALT_BYTES = 32;
	private static final int GENERATION_FORMAT = 4;
	private static final int LEGACY_STRENGTHENED_FORMAT = 3;
	private static final int PLAIN_FORMAT = 2;

	private static final class CountingKdf extends Argon2idKdf {

		final AtomicInteger derivations = new AtomicInteger();
		final AtomicInteger trials = new AtomicInteger();

		CountingKdf() {
			super(new SystemClock());
		}

		@Override
		public int chooseCostParameter() {
			trials.incrementAndGet();
			return super.chooseCostParameter();
		}

		@Override
		public SecretKey deriveKey(char[] password, byte[] salt, int cost) {
			derivations.incrementAndGet();
			return super.deriveKey(password, salt, cost);
		}
	}

	private static final class Generations implements KeyStrengthener {

		final Set<Integer> live = new HashSet<>();
		int current = LEGACY_GENERATION;

		@Override
		public boolean isInitialised() {
			return live.contains(LEGACY_GENERATION);
		}

		@Override
		public SecretKey strengthenKey(SecretKey k) {
			return mix(k, LEGACY_GENERATION);
		}

		@Override
		public void discardKeyBeforeFirstAccount() {
			live.clear();
			current = LEGACY_GENERATION;
		}

		@Override
		public int currentGeneration() {
			return current;
		}

		@Override
		public boolean isInitialised(int generation) {
			return live.contains(generation);
		}

		@Override
		public SecretKey strengthenKey(SecretKey k, int generation) {
			if (!live.contains(generation)) {
				throw new KeyStrengthenerException(
						new IllegalStateException());
			}
			return mix(k, generation);
		}

		@Override
		public boolean startNewGeneration() {
			current = current == LEGACY_GENERATION ? 1 : current + 1;
			live.add(current);
			return true;
		}

		private static SecretKey mix(SecretKey k, int generation) {
			try {
				MessageDigest md = MessageDigest.getInstance("SHA-256");
				md.update((byte) generation);
				return new SecretKey(md.digest(k.getBytes()));
			} catch (java.security.NoSuchAlgorithmException e) {
				throw new AssertionError(e);
			}
		}
	}

	private final CountingKdf kdf = new CountingKdf();
	private final CryptoComponentImpl crypto = new CryptoComponentImpl(
			new TestSecureRandomProvider(),
			new ScryptKdf(new SystemClock()), kdf);
	private final char[] password = "a password 7!Ab".toCharArray();

	private static int format(byte[] ciphertext) {
		return ciphertext[0];
	}

	private static long costOf(byte[] ciphertext) {
		int off = format(ciphertext) == GENERATION_FORMAT ? 5 : 1;
		return ByteUtils.readUint32(ciphertext, off + SALT_BYTES);
	}

	private static byte[] saltOf(byte[] ciphertext) {
		int off = format(ciphertext) == GENERATION_FORMAT ? 5 : 1;
		return Arrays.copyOfRange(ciphertext, off, off + SALT_BYTES);
	}

	@Test
	public void itHasTheLengthAndHeaderOfAKeyWrittenForAProfile() {
		Generations strengthener = new Generations();
		strengthener.startNewGeneration();
		byte[] written = crypto.encryptWithPassword(
				getRandomBytes(SecretKey.LENGTH), password, strengthener);
		strengthener.startNewGeneration();

		byte[] keyless = crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, strengthener, written);

		assertEquals(113, written.length);
		assertEquals(written.length, keyless.length);
		assertEquals(GENERATION_FORMAT, format(written));
		assertEquals(format(written), format(keyless));
		assertEquals(costOf(written), costOf(keyless));
		assertEquals(1, crypto.strengtheningGeneration(written));
		assertEquals(2, crypto.strengtheningGeneration(keyless));
		assertTrue(crypto.isEncryptedWithStrengthenedKey(keyless));
		assertFalse(crypto.isEncryptedWithLegacyKdf(keyless));
		assertFalse(Arrays.equals(saltOf(written), saltOf(keyless)));
	}

	@Test
	public void itFollowsTheFormatOfTheStrengthenerInUse() {
		Generations legacy = new Generations();
		legacy.live.add(KeyStrengthener.LEGACY_GENERATION);

		byte[] withLegacy = crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, legacy, null);
		byte[] without = crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, null);

		assertEquals(LEGACY_STRENGTHENED_FORMAT, format(withLegacy));
		assertEquals(109, withLegacy.length);
		assertEquals(PLAIN_FORMAT, format(without));
		assertEquals(109, without.length);
		assertFalse(crypto.isEncryptedWithStrengthenedKey(without));
		assertEquals(crypto.encryptWithPassword(
				getRandomBytes(SecretKey.LENGTH), password, null).length,
				without.length);
	}

	@Test
	public void buildingOneDerivesNoKeyAndRunsNoTrial() {
		Generations strengthener = new Generations();
		strengthener.startNewGeneration();

		for (int i = 0; i < 8; i++) {
			crypto.passwordCiphertextWithoutKey(SecretKey.LENGTH,
					strengthener, null);
			crypto.passwordCiphertextWithoutKey(SecretKey.LENGTH, null,
					null);
		}

		assertEquals(0, kdf.derivations.get());
		assertEquals(0, kdf.trials.get());
	}

	@Test
	public void everyPasswordIsRefusedAsAWrongPassword() {
		Generations strengthener = new Generations();
		strengthener.startNewGeneration();
		byte[] strengthened = crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, strengthener, null);
		byte[] plain = crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, null);

		assertWrongPassword(strengthened, password, strengthener);
		assertWrongPassword(strengthened, new char[0], strengthener);
		assertWrongPassword(plain, password, null);
		assertEquals("a try costs a derivation like any key file", 3,
				kdf.derivations.get());
	}

	private void assertWrongPassword(byte[] ciphertext, char[] typed,
			KeyStrengthener strengthener) {
		try {
			crypto.decryptWithPassword(ciphertext, typed, strengthener);
			fail();
		} catch (DecryptionException expected) {
			assertEquals(INVALID_PASSWORD, expected.getDecryptionResult());
		}
	}

	@Test
	public void twoOfThemShareNoSaltAndNoBody() {
		byte[] first = crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, null);
		byte[] second = crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, null);

		assertFalse(Arrays.equals(saltOf(first), saltOf(second)));
		assertFalse(Arrays.equals(
				Arrays.copyOfRange(first, 37, first.length),
				Arrays.copyOfRange(second, 37, second.length)));
		assertEquals(costOf(first), costOf(second));
	}

	@Test
	public void aGenerationWithoutAKeyIsRefused() {
		Generations strengthener = new Generations();
		strengthener.current = 5;
		try {
			crypto.passwordCiphertextWithoutKey(SecretKey.LENGTH,
					strengthener, null);
			fail();
		} catch (KeyStrengthenerException expected) {
			assertEquals(0, kdf.derivations.get());
		}
	}

	@Test
	public void theCostIsCopiedOnlyWhenItCouldBeWrittenToday() {
		int today = kdf.costWithoutTrial();
		assertTrue(Argon2idKdf.isWritableCost(today));
		assertEquals(3, Argon2idKdf.decodeIterations(today));
		assertTrue(Argon2idKdf.decodeMemoryKb(today) <= 128 * 1024);
		int larger = Argon2idKdf.encodeCostParameter(256 * 1024, 3);
		byte[] like = crypto.passwordCiphertextWithoutKey(SecretKey.LENGTH,
				null, null);
		ByteUtils.writeUint32(larger, like, 1 + SALT_BYTES);

		assertEquals(larger, costOf(crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, like)));

		ByteUtils.writeUint32(Argon2idKdf.encodeCostParameter(1024, 3),
				like, 1 + SALT_BYTES);
		assertEquals(today, costOf(crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, like)));
		ByteUtils.writeUint32(Argon2idKdf.encodeCostParameter(128 * 1024,
				9), like, 1 + SALT_BYTES);
		assertEquals(today, costOf(crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, like)));
		like[0] = 0;
		assertEquals(today, costOf(crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, like)));
		assertEquals(today, costOf(crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, new byte[3])));
		assertNotEquals(today, larger);
		assertEquals(0, kdf.derivations.get());
		assertEquals(0, kdf.trials.get());
	}
}
