package com.professor.zerion.android.vault.wallet.btc;

import android.util.Base64;

import com.professor.zerion.android.vault.utils.SecureMemory;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.function.LongSupplier;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.annotation.concurrent.ThreadSafe;

@ThreadSafe
@NotNullByDefault
public final class WalletCredential {

	public static final String BITCOIN_PREFIX = "auth";
	public static final String MONERO_PREFIX = "xmrAuth";
	private static final int SALT_BYTES = 16;
	private static final int ITERATIONS = 120_000;
	private static final int HASH_BYTES = 32;

	private final BtcWalletSettings settings;
	private final WalletCredentialThrottle throttle;
	private final String keyType;
	private final String keySalt;
	private final String keyHash;
	private final String keyIter;
	private final String keyFailures;
	private volatile boolean failuresRestored = false;

	public WalletCredential(BtcWalletSettings settings,
			LongSupplier monotonicClock) {
		this(settings, monotonicClock, BITCOIN_PREFIX);
	}

	public WalletCredential(BtcWalletSettings settings,
			LongSupplier monotonicClock, String prefix) {
		this.settings = settings;
		this.throttle = new WalletCredentialThrottle(monotonicClock);
		this.keyType = prefix + "Type";
		this.keySalt = prefix + "Salt";
		this.keyHash = prefix + "Hash";
		this.keyIter = prefix + "Iter";
		this.keyFailures = prefix + "Failures";
	}

	public static final class UnreadableException extends RuntimeException {

		UnreadableException(Throwable cause) {
			super(cause);
		}
	}

	public static WalletCredential monero(BtcWalletSettings settings,
			LongSupplier monotonicClock) {
		return new WalletCredential(settings, monotonicClock, MONERO_PREFIX);
	}

	public boolean exists() throws Exception {
		JSONObject o = settings.readIfPresent();
		return o != null && o.has(keyHash);
	}

	public void setup(String type, char[] credential) throws Exception {
		store(type, credential, false);
	}

	public void replace(String type, char[] credential) throws Exception {
		store(type, credential, true);
	}

	public void adoptFrom(WalletCredential source) throws Exception {
		synchronized (settings.lock()) {
			JSONObject o = settings.read();
			if (o.has(keyHash)) {
				throw new IllegalStateException("credential exists");
			}
			if (!o.has(source.keyHash)) {
				throw new IllegalStateException("no source credential");
			}
			o.put(keyType, o.getString(source.keyType));
			o.put(keySalt, o.getString(source.keySalt));
			o.put(keyHash, o.getString(source.keyHash));
			o.put(keyIter, o.getInt(source.keyIter));
			o.put(keyFailures, 0);
			settings.write(o);
		}
		throttle.recordSuccess();
		failuresRestored = true;
	}

	private void store(String type, char[] credential, boolean replace)
			throws Exception {
		byte[] salt = new byte[SALT_BYTES];
		new SecureRandom().nextBytes(salt);
		int iter = ITERATIONS;
		byte[] hash = pbkdf2(credential, salt, iter, HASH_BYTES);
		synchronized (settings.lock()) {
			JSONObject o = settings.read();
			if (!replace && o.has(keyHash)) {
				throw new IllegalStateException("credential exists");
			}
			o.put(keyType, type);
			o.put(keySalt, Base64.encodeToString(salt, Base64.NO_WRAP));
			o.put(keyHash, Base64.encodeToString(hash, Base64.NO_WRAP));
			o.put(keyIter, iter);
			settings.write(o);
		}
	}

	public boolean isPin() throws Exception {
		JSONObject o = settings.readIfPresent();
		if (o == null || !o.has(keyType)) {
			throw new IllegalStateException("no credential");
		}
		return "PIN".equals(o.getString(keyType));
	}

	public void restoreFailures() {
		if (failuresRestored) return;
		int stored;
		try {
			stored = settings.readQuiet().optInt(keyFailures, 0);
		} catch (Throwable e) {
			throw new UnreadableException(e);
		}
		throttle.restoreFailures(Math.max(stored, throttle.failures()));
		failuresRestored = true;
	}

	public boolean isThrottled() {
		return throttle.isThrottled();
	}

	public boolean matches(char[] credential) {
		try {
			JSONObject o = settings.readQuiet();
			byte[] salt = Base64.decode(o.getString(keySalt),
					Base64.NO_WRAP);
			int iter = o.getInt(keyIter);
			byte[] expected = Base64.decode(o.getString(keyHash),
					Base64.NO_WRAP);
			byte[] hash = pbkdf2(credential, salt, iter, expected.length);
			try {
				return MessageDigest.isEqual(hash, expected);
			} finally {
				java.util.Arrays.fill(hash, (byte) 0);
			}
		} catch (Exception e) {
			throw new UnreadableException(e);
		} finally {
			SecureMemory.shred(credential);
		}
	}

	public void recordSuccess() {
		throttle.recordSuccess();
		persistFailures(0);
	}

	public boolean recordFailure() {
		boolean relock = throttle.recordFailure();
		int counted = persistFailures(throttle.failures());
		if (counted > throttle.failures()) {
			throttle.restoreFailures(counted);
		}
		return relock || counted >= WalletCredentialThrottle
				.FAILURES_BEFORE_RELOCK;
	}

	private int persistFailures(int failures) {
		try {
			synchronized (settings.lock()) {
				JSONObject o = settings.readQuiet();
				int stored = o.optInt(keyFailures, 0);
				int next = failures == 0 ? 0 : Math.max(stored + 1, failures);
				if (stored != next) {
					o.put(keyFailures, next);
					settings.writeQuiet(o);
				}
				return next;
			}
		} catch (Throwable ignored) {
			return failures;
		}
	}

	private static byte[] pbkdf2(char[] pw, byte[] salt, int iter, int len)
			throws Exception {
		PBEKeySpec spec = new PBEKeySpec(pw, salt, iter, len * 8);
		try {
			return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
					.generateSecret(spec).getEncoded();
		} finally {
			spec.clearPassword();
		}
	}
}
