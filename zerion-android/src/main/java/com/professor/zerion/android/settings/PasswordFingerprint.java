package com.professor.zerion.android.settings;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.account.PasswordNormalizer;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

@NotNullByDefault
final class PasswordFingerprint {

	private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
	private static final int ITERATIONS = 200_000;
	private static final int SALT_BYTES = 16;
	private static final int HASH_BITS = 256;

	private final byte[] salt;
	private final byte[] hash;
	private boolean cleared;

	private PasswordFingerprint(byte[] salt, byte[] hash) {
		this.salt = salt;
		this.hash = hash;
	}

	static PasswordFingerprint of(char[] typed)
			throws GeneralSecurityException {
		byte[] salt = new byte[SALT_BYTES];
		new SecureRandom().nextBytes(salt);
		return new PasswordFingerprint(salt, digest(typed, salt));
	}

	synchronized boolean differsFrom(char[] typed) {
		if (cleared) return false;
		byte[] other;
		try {
			other = digest(typed, salt);
		} catch (GeneralSecurityException | RuntimeException e) {
			return false;
		}
		try {
			return !MessageDigest.isEqual(hash, other);
		} finally {
			Arrays.fill(other, (byte) 0);
		}
	}

	synchronized boolean isCleared() {
		return cleared;
	}

	synchronized void clear() {
		cleared = true;
		Arrays.fill(salt, (byte) 0);
		Arrays.fill(hash, (byte) 0);
	}

	private static byte[] digest(char[] typed, byte[] salt)
			throws GeneralSecurityException {
		char[] normal = PasswordNormalizer.normalize(typed);
		PBEKeySpec spec = new PBEKeySpec(normal, salt, ITERATIONS, HASH_BITS);
		try {
			return SecretKeyFactory.getInstance(ALGORITHM)
					.generateSecret(spec).getEncoded();
		} finally {
			spec.clearPassword();
			Arrays.fill(normal, '\0');
		}
	}
}
