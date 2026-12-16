package com.professor.zerion.android.vault.wallet.btc;

import android.util.Base64;

import com.professor.zerion.android.vault.utils.SecureMemory;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;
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
	static final String SECTION_KEY = "_auth";

	private final BtcWalletSettings settings;
	private final WalletCredentialThrottle throttle;
	private final String keyType;
	private final String keySalt;
	private final String keyHash;
	private final String keyIter;
	private final String keyFailures;
	@Nullable
	private final String section;
	private volatile boolean failuresRestored = false;

	public WalletCredential(BtcWalletSettings settings,
			LongSupplier monotonicClock) {
		this(settings, monotonicClock, BITCOIN_PREFIX);
	}

	public WalletCredential(BtcWalletSettings settings,
			LongSupplier monotonicClock, String prefix) {
		this(settings, monotonicClock, prefix, null);
	}

	private WalletCredential(BtcWalletSettings settings,
			LongSupplier monotonicClock, String prefix,
			@Nullable String section) {
		this.settings = settings;
		this.section = section;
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

	private static final class CredentialExistsException
			extends IllegalStateException {

		CredentialExistsException() {
			super("credential exists");
		}
	}

	public static WalletCredential monero(BtcWalletSettings settings,
			LongSupplier monotonicClock) {
		return new WalletCredential(settings, monotonicClock, MONERO_PREFIX);
	}

	public static WalletCredential forSection(BtcWalletSettings settings,
			LongSupplier monotonicClock, String section) {
		if (section.isEmpty()) throw new IllegalArgumentException("section");
		return new WalletCredential(settings, monotonicClock, BITCOIN_PREFIX,
				section);
	}

	private JSONObject view(JSONObject root) throws JSONException {
		if (section == null) return root;
		if (!root.has(section)) return new JSONObject();
		Object s = root.get(section);
		if (!(s instanceof JSONObject)) throw new JSONException("section");
		if (!((JSONObject) s).has(SECTION_KEY)) return new JSONObject();
		Object a = ((JSONObject) s).get(SECTION_KEY);
		if (!(a instanceof JSONObject)) throw new JSONException("section");
		return (JSONObject) a;
	}

	private void attach(JSONObject root, JSONObject view) throws JSONException {
		if (section == null) return;
		JSONObject s = new JSONObject();
		if (root.has(section)) {
			Object present = root.get(section);
			if (!(present instanceof JSONObject)) {
				throw new JSONException("section");
			}
			s = (JSONObject) present;
		}
		s.put(SECTION_KEY, view);
		root.put(section, s);
	}

	public boolean exists() throws Exception {
		JSONObject o = settings.readIfPresent();
		return o != null && view(o).has(keyHash);
	}

	public boolean setupIfAbsent(String type, char[] credential)
			throws Exception {
		try {
			store(type, credential, false);
			return true;
		} catch (CredentialExistsException e) {
			return false;
		}
	}

	public void setup(String type, char[] credential) throws Exception {
		store(type, credential, false);
	}

	public void replace(String type, char[] credential) throws Exception {
		store(type, credential, true);
	}

	public void adoptFrom(WalletCredential source) throws Exception {
		if (section != null || source.section != null) {
			throw new IllegalStateException("section credential");
		}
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
			JSONObject root = settings.read();
			JSONObject o = view(root);
			if (!replace && o.has(keyHash)) {
				throw new CredentialExistsException();
			}
			o.put(keyType, type);
			o.put(keySalt, Base64.encodeToString(salt, Base64.NO_WRAP));
			o.put(keyHash, Base64.encodeToString(hash, Base64.NO_WRAP));
			o.put(keyIter, iter);
			attach(root, o);
			settings.write(root);
		}
	}

	public boolean isPin() throws Exception {
		JSONObject root = settings.readIfPresent();
		JSONObject o = root == null ? null : view(root);
		if (o == null || !o.has(keyType)) {
			throw new IllegalStateException("no credential");
		}
		return "PIN".equals(o.getString(keyType));
	}

	public void restoreFailures() {
		if (failuresRestored) return;
		int stored;
		try {
			stored = view(settings.readQuiet()).optInt(keyFailures, 0);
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
			JSONObject o = view(settings.readQuiet());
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
				JSONObject root = settings.readQuiet();
				JSONObject o = view(root);
				int stored = o.optInt(keyFailures, 0);
				int next = failures == 0 ? 0 : Math.max(stored + 1, failures);
				if (stored != next) {
					o.put(keyFailures, next);
					attach(root, o);
					settings.writeQuiet(root);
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
