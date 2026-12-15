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

	public static WalletCredential monero(BtcWalletSettings settings,
			LongSupplier monotonicClock) {
		return new WalletCredential(settings, monotonicClock, MONERO_PREFIX);
	}

	public boolean exists() {
		boolean hasAuth = false;
		try {
			JSONObject o = settings.readIfPresent();
			hasAuth = o != null && o.has(keyHash);
		} catch (Throwable ignored) {
		}
		return hasAuth;
	}

	public void setup(String type, char[] credential) throws Exception {
		byte[] salt = new byte[SALT_BYTES];
		new SecureRandom().nextBytes(salt);
		int iter = ITERATIONS;
		byte[] hash = pbkdf2(credential, salt, iter, HASH_BYTES);
		synchronized (settings.lock()) {
			JSONObject o = settings.read();
			o.put(keyType, type);
			o.put(keySalt, Base64.encodeToString(salt, Base64.NO_WRAP));
			o.put(keyHash, Base64.encodeToString(hash, Base64.NO_WRAP));
			o.put(keyIter, iter);
			settings.write(o);
		}
	}

	public boolean isPin() {
		try {
			synchronized (settings.lock()) {
				return "PIN".equals(settings.read().optString(keyType));
			}
		} catch (Throwable e) {
			return false;
		}
	}

	public void restoreFailures() {
		if (failuresRestored) return;
		try {
			throttle.restoreFailures(
					settings.readQuiet().optInt(keyFailures, 0));
		} catch (Throwable ignored) {
		}
		failuresRestored = true;
	}

	public boolean isThrottled() {
		return throttle.isThrottled();
	}

	public boolean matches(char[] credential) {
		boolean ok = false;
		try {
			JSONObject o = settings.readQuiet();
			byte[] salt = Base64.decode(o.getString(keySalt),
					Base64.NO_WRAP);
			int iter = o.getInt(keyIter);
			byte[] expected = Base64.decode(o.getString(keyHash),
					Base64.NO_WRAP);
			byte[] hash = pbkdf2(credential, salt, iter, expected.length);
			ok = MessageDigest.isEqual(hash, expected);
		} catch (Throwable ignored) {
		} finally {
			SecureMemory.shred(credential);
		}
		return ok;
	}

	public void recordSuccess() {
		throttle.recordSuccess();
		persistFailures(0);
	}

	public boolean recordFailure() {
		boolean relock = throttle.recordFailure();
		persistFailures(throttle.failures());
		return relock;
	}

	private void persistFailures(int failures) {
		try {
			synchronized (settings.lock()) {
				JSONObject o = settings.readQuiet();
				if (o.optInt(keyFailures, 0) != failures) {
					o.put(keyFailures, failures);
					settings.writeQuiet(o);
				}
			}
		} catch (Throwable ignored) {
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
