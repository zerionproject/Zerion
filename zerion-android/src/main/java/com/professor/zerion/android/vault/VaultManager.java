package com.professor.zerion.android.vault;

import android.content.Context;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;
import javax.crypto.SecretKey;
import javax.inject.Inject;

import com.professor.zerion.android.vault.crypto.Argon2;
import com.professor.zerion.android.vault.crypto.NewPassword;
import com.professor.zerion.android.vault.crypto.VaultCrypto;
import com.professor.zerion.android.vault.crypto.VaultKdfTier;
import com.professor.zerion.android.vault.crypto.VaultKeystore;
import com.professor.zerion.android.vault.model.VaultHeader;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.storage.LegacyVaultLocation;
import com.professor.zerion.android.vault.storage.SecureFileIO;
import com.professor.zerion.android.vault.storage.VaultLocation;
import com.professor.zerion.android.vault.utils.MetadataStripper;
import com.professor.zerion.android.vault.utils.SecureMemory;

import org.zerionproject.core.account.PasswordNormalizer;

@NotNullByDefault
public class VaultManager
		implements com.professor.zerion.android.vault.wallet.xmr.VaultGate {
	public static final String TOO_MANY_ATTEMPTS = "Too many failed attempts";
	public static final String WRONG_PASSWORD = "Wrong password";
	public static final String NOT_CONFIRMED = "Password not confirmed";
	public static final String UNLOCK_FIRST = "Please unlock your vault first";

	public enum UnlockResult {
		OPENED,
		REFUSED,
		CONFIRM_NEEDED,
		ENTRIES_DIFFER,
		NOT_CONFIRMED_ON_STORAGE,
		NEW_PASSWORD_REFUSED,
		NEW_PASSWORD_REQUIRED
	}

	public static final int MIN_PASSWORD_LENGTH = 8;
	private static final String HEADER_FILE = "vault.header";
	private static final String HEADER_NEW_FILE = "vault.header.new";
	private static final String KDF_TRIAL_FILE = "kdf.trial";
	private static final String KDF_CAP_FILE = "kdf.cap";
	static final int KDF_INTERRUPTIONS_BEFORE_STEP_DOWN = 2;
	static final long KDF_CAP_LIFETIME_MS = TimeUnit.DAYS.toMillis(30);
	private static final String ITEMS_DIR = "items";
	private static final String ITEMS_BACKUP_DIR = "items_rekey_backup";
	private static final String ITEMS_TEMP_DIR = "items_rekey_temp";
	private static final byte[] EXPORT_META_AAD =
			"zerion-vault-export-meta".getBytes(
					java.nio.charset.StandardCharsets.UTF_8);
	private static final long AUTO_LOCK_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(30);

	private final Context context;
	private final VaultLocation location;
	private final VaultKeystore keystore;
	private final VaultCrypto crypto;
	private final Argon2 argon2;
	private final SecureFileIO fileIO;
	private final MetadataStripper metadataStripper;

	private volatile VaultHeader currentHeader;
	private byte[] vaultMasterKey;
	private volatile long lastActivityTime;
	private final ThreadLocal<int[]> quietDepth = new ThreadLocal<int[]>() {
		@Override
		protected int[] initialValue() {
			return new int[1];
		}
	};
	private volatile boolean isUnlocked = false;
	private static final java.util.concurrent.ScheduledExecutorService
			AUTO_LOCK_EXECUTOR = java.util.concurrent.Executors
			.newSingleThreadScheduledExecutor(r -> {
				Thread t = new Thread(r, "vault-autolock");
				t.setDaemon(true);
				return t;
			});
	private final AutoLockTimer autoLockTimer = new AutoLockTimer(
			(task, delayMs) -> AUTO_LOCK_EXECUTOR.schedule(task, delayMs,
					TimeUnit.MILLISECONDS),
			android.os.SystemClock::elapsedRealtime,
			() -> this.lastActivityTime, () -> this.isUnlocked,
			this::checkAutoLock, AUTO_LOCK_TIMEOUT_MS);
	private final UnlockThrottle unlockThrottle;
	private final java.util.concurrent.atomic.AtomicLong lockGeneration =
			new java.util.concurrent.atomic.AtomicLong();

	private volatile List<VaultItem> cachedItems = null;
	private volatile long cacheTimestamp = 0;
	private static final long CACHE_VALIDITY_MS = 10000;

	private static final String UNLOCK_THROTTLE_FILE = "unlock.throttle";
	private static final String KEK_INFO = "vault kek v2";
	private static final byte[] MASTER_AAD = "zerion-vault-master-v2"
			.getBytes(StandardCharsets.UTF_8);

	public static final Argon2.Argon2Params STRONG_KDF =
			Argon2.Argon2Params.getDefault();
	public static final Argon2.Argon2Params REDUCED_KDF =
			new Argon2.Argon2Params(128 * 1024, 6, 1, 32);

	public interface PasswordKdf {
		byte[] derive(char[] password, byte[] salt,
				Argon2.Argon2Params params);
	}

	public interface KdfTierSource {
		Argon2.Argon2Params headerParams();
	}

	private final PasswordKdf kdf;
	private final KdfTierSource tierSource;
	@Nullable
	private volatile Argon2.Argon2Params deviceTier = null;
	private volatile boolean tierUpgradeFailed = false;
	private volatile java.util.function.LongSupplier appVersion =
			() -> com.professor.zerion.BuildConfig.VERSION_CODE;
	private volatile java.util.function.LongSupplier wallClock =
			System::currentTimeMillis;
	private volatile boolean unlockRunning = false;
	private final java.util.concurrent.atomic.AtomicInteger pendingUnlocks =
			new java.util.concurrent.atomic.AtomicInteger();
	private final java.util.concurrent.atomic.AtomicLong lockRequests =
			new java.util.concurrent.atomic.AtomicLong();
	private long completedUnlockMark = -1;
	private final java.util.concurrent.ExecutorService lockExecutor =
			java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
				Thread t = new Thread(r, "vault-lock");
				t.setDaemon(true);
				return t;
			});

	@Inject
	public VaultManager(Context context) {
		this(context, new LegacyVaultLocation(context));
	}

	public VaultManager(Context context, VaultLocation location) {
		this(context, location, null);
	}

	public VaultManager(Context context, VaultLocation location,
			@Nullable PasswordKdf kdf) {
		this(context, location, kdf, null);
	}

	public VaultManager(Context context, VaultLocation location,
			@Nullable PasswordKdf kdf, @Nullable KdfTierSource tierSource) {
		this.context = context.getApplicationContext();
		Context app = this.context;
		this.tierSource = tierSource != null ? tierSource
				: () -> VaultKdfTier.forThisDevice(app);
		this.location = location;
		try {
			this.keystore = new VaultKeystore(context, location);
		} catch (Exception e) {
			throw new RuntimeException("Failed to initialize vault keystore", e);
		}
		this.crypto = new VaultCrypto();
		this.argon2 = new Argon2();
		this.kdf = kdf != null ? kdf : argon2::deriveKey;
		this.fileIO = new SecureFileIO(context, location);
		this.metadataStripper = new MetadataStripper(context);
		this.unlockThrottle = new UnlockThrottle();

		this.lastActivityTime = android.os.SystemClock.elapsedRealtime();
		lockListeners.add(com.professor.zerion.android.vault.wallet
				.WalletLockHooks::invalidateAll);
	}

	private volatile org.zerionproject.core.account.LockoutStores
			lockoutStores =
			org.zerionproject.core.account.LockoutStores.plaintext();

	public void setLockoutStores(
			org.zerionproject.core.account.LockoutStores stores) {
		lockoutStores = stores;
	}

	private final class UnlockThrottle {

		@Nullable
		private org.zerionproject.core.account.LoginThrottle throttle;

		private synchronized org.zerionproject.core.account.LoginThrottle get() {
			if (throttle == null) {
				throttle = new org.zerionproject.core.account.LoginThrottle(
						lockoutStores.open(
								new java.io.File(fileIO.getVaultDir(),
										UNLOCK_THROTTLE_FILE)),
						android.os.SystemClock::elapsedRealtime,
						org.zerionproject.core.account.LoginThrottle
								.linuxBootId(),
						org.zerionproject.core.account.LoginThrottle.VAULT);
			}
			return throttle;
		}

		long remainingLockoutMs() {
			return get().remainingLockoutMs();
		}

		void recordFailure() {
			get().recordFailure();
		}

		void reset() {
			get().reset();
		}
	}

	public static boolean acceptsNewPassword(char[] typed) {
		return NewPassword.isUsable(typed, MIN_PASSWORD_LENGTH);
	}

	public boolean vaultExists() {
		if (!location.isAvailable()) return false;
		return fileIO.exists(HEADER_FILE);
	}

	public synchronized void createVault(char[] typed) throws Exception {
		if (vaultExists()) {
			throw new IllegalStateException("Vault already exists");
		}
		char[] password =
				NewPassword.normalForm(typed, MIN_PASSWORD_LENGTH);
		byte[] masterKey = crypto.generateKey();
		try {
			VaultHeader header = sealMasterKey(masterKey, password,
					VaultKeystore.SLOT_A, argon2.generateSalt(16),
					System.currentTimeMillis(), headerCandidates(null), null);
			fileIO.writeSecure(HEADER_FILE, header.toBytes());
			fileIO.createDirectory(ITEMS_DIR);
			this.currentHeader = header;
			this.vaultMasterKey = masterKey;
			masterKey = null;
			this.isUnlocked = true;
			updateActivity();
			autoLockTimer.arm();
		} finally {
			if (masterKey != null) SecureMemory.shred(masterKey);
			java.util.Arrays.fill(password, '\0');
		}
	}

	private static final class DerivedKey {

		final byte[] key;
		final Argon2.Argon2Params params;

		DerivedKey(byte[] key, Argon2.Argon2Params params) {
			this.key = key;
			this.params = params;
		}
	}

	private DerivedKey derivePortable(char[] password, byte[] salt) {
		try {
			return new DerivedKey(kdf.derive(password, salt, STRONG_KDF),
					STRONG_KDF);
		} catch (OutOfMemoryError | RuntimeException e) {
			return new DerivedKey(kdf.derive(password, salt, REDUCED_KDF),
					REDUCED_KDF);
		}
	}

	void setKdfCapSources(java.util.function.LongSupplier appVersion,
			java.util.function.LongSupplier wallClock) {
		this.appVersion = appVersion;
		this.wallClock = wallClock;
	}

	Argon2.Argon2Params deviceTier() {
		Argon2.Argon2Params t = deviceTier;
		if (t == null) {
			try {
				t = tierSource.headerParams();
			} catch (RuntimeException e) {
				t = VaultKdfTier.TIER_C;
			}
			deviceTier = t;
		}
		if (!aboveTierC(t)) return t;
		KdfCap cap = loadKdfCap();
		if (VaultKdfTier.sameCost(t, VaultKdfTier.TIER_A)
				&& cap.countA >= KDF_INTERRUPTIONS_BEFORE_STEP_DOWN) {
			t = VaultKdfTier.TIER_B;
		}
		if (VaultKdfTier.sameCost(t, VaultKdfTier.TIER_B)
				&& cap.countB >= KDF_INTERRUPTIONS_BEFORE_STEP_DOWN) {
			t = VaultKdfTier.TIER_C;
		}
		return t;
	}

	static final class KdfCap {

		final long version;
		final long since;
		final int countA;
		final int countB;

		KdfCap(long version, long since, int countA, int countB) {
			this.version = version;
			this.since = since;
			this.countA = countA;
			this.countB = countB;
		}

		byte[] toBytes() {
			return java.nio.ByteBuffer.allocate(24).putLong(version)
					.putLong(since).putInt(countA).putInt(countB).array();
		}

		@Nullable
		static KdfCap fromBytes(byte[] b) {
			if (b.length != 24) return null;
			java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(b);
			KdfCap cap = new KdfCap(buf.getLong(), buf.getLong(),
					buf.getInt(), buf.getInt());
			if (cap.countA < 0 || cap.countB < 0) return null;
			return cap;
		}
	}

	private KdfCap loadKdfCap() {
		long version = appVersion.getAsLong();
		long now = wallClock.getAsLong();
		KdfCap fresh = new KdfCap(version, now, 0, 0);
		KdfCap cap = null;
		try {
			if (fileIO.exists(KDF_CAP_FILE)) {
				cap = KdfCap.fromBytes(fileIO.readSecure(KDF_CAP_FILE));
			}
		} catch (IOException | RuntimeException e) {
			cap = null;
		}
		boolean expired = cap == null || cap.version != version
				|| now < cap.since || now - cap.since > KDF_CAP_LIFETIME_MS;
		if (expired && cap != null) {
			deleteQuietly(KDF_CAP_FILE);
		}
		KdfCap current = expired ? fresh : cap;
		if (!fileIO.exists(KDF_TRIAL_FILE)) return current;
		int interruptedKb = readTrialMemoryKb(version);
		KdfCap counted = current;
		if (interruptedKb == VaultKdfTier.TIER_A_MEMORY_KB) {
			counted = new KdfCap(version, current.since, current.countA + 1,
					current.countB);
		} else if (interruptedKb == VaultKdfTier.TIER_B_MEMORY_KB) {
			counted = new KdfCap(version, current.since, current.countA,
					current.countB + 1);
		}
		if (counted != current) {
			try {
				fileIO.writeSecure(KDF_CAP_FILE, counted.toBytes());
			} catch (IOException | RuntimeException e) {
				return counted;
			}
		}
		endKdfTrial();
		return counted;
	}

	private int readTrialMemoryKb(long version) {
		try {
			byte[] b = fileIO.readSecure(KDF_TRIAL_FILE);
			if (b.length != 12) return 0;
			java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(b);
			int memoryKb = buf.getInt();
			return buf.getLong() == version ? memoryKb : 0;
		} catch (IOException | RuntimeException e) {
			return 0;
		}
	}

	private void deleteQuietly(String name) {
		try {
			fileIO.secureDelete(name);
			syncVaultDirectory();
		} catch (IOException | RuntimeException ignored) {
		}
	}

	void syncVaultDirectory() throws IOException {
		fileIO.fsyncVaultDir();
	}

	void deleteRekeyBackup() throws IOException {
		fileIO.deleteDirectory(ITEMS_BACKUP_DIR);
	}

	private static boolean aboveTierC(Argon2.Argon2Params p) {
		return !VaultKdfTier.atLeast(VaultKdfTier.TIER_C, p);
	}

	List<Argon2.Argon2Params> headerCandidates(@Nullable VaultHeader old) {
		Argon2.Argon2Params tier = deviceTier();
		List<Argon2.Argon2Params> out = new ArrayList<>();
		if (old != null) {
			Argon2.Argon2Params kept = VaultKdfTier.knownTier(old.kdfMemoryKb,
					old.kdfIterations, old.kdfParallelism);
			if (kept != null && !VaultKdfTier.atLeast(tier, kept)) {
				out.add(kept);
			}
		}
		addOnce(out, tier);
		if (VaultKdfTier.sameCost(tier, VaultKdfTier.TIER_A)) {
			addOnce(out, VaultKdfTier.TIER_B);
		}
		addOnce(out, STRONG_KDF);
		addOnce(out, REDUCED_KDF);
		return out;
	}

	List<Argon2.Argon2Params> passwordChangeCandidates(VaultHeader old) {
		Argon2.Argon2Params own = paramsOf(old);
		List<Argon2.Argon2Params> out = new ArrayList<>();
		for (Argon2.Argon2Params p : headerCandidates(old)) {
			if (VaultKdfTier.atLeast(p, own)) out.add(p);
		}
		addOnce(out, own);
		return out;
	}

	List<Argon2.Argon2Params> rewrapCandidates(VaultHeader old,
			boolean upgradeOnly) {
		List<Argon2.Argon2Params> out = new ArrayList<>();
		for (Argon2.Argon2Params p : headerCandidates(old)) {
			if (!VaultKdfTier.atLeast(p.memoryKb, p.iterations,
					paramsOf(old))) {
				continue;
			}
			if (upgradeOnly && isWrittenParams(old, p)) continue;
			out.add(p);
		}
		return out;
	}

	private static void addOnce(List<Argon2.Argon2Params> list,
			Argon2.Argon2Params p) {
		for (Argon2.Argon2Params q : list) {
			if (VaultKdfTier.sameCost(q, p)) return;
		}
		list.add(p);
	}

	private static Argon2.Argon2Params paramsOf(VaultHeader header) {
		return new Argon2.Argon2Params(header.kdfMemoryKb,
				header.kdfIterations, header.kdfParallelism, 32);
	}

	private DerivedKey deriveForVaultHeader(char[] password, byte[] salt,
			List<Argon2.Argon2Params> candidates,
			@Nullable Argon2.Argon2Params own) throws IOException {
		for (Argon2.Argon2Params p : candidates) {
			boolean trial = aboveTierC(p);
			boolean isOwn = own != null && VaultKdfTier.sameCost(p, own);
			boolean marked = trial && startKdfTrial(p);
			if (trial && !marked && !isOwn) continue;
			try {
				return new DerivedKey(kdf.derive(password, salt, p), p);
			} catch (OutOfMemoryError | RuntimeException e) {
			} finally {
				if (marked) endKdfTrial();
			}
		}
		throw new IOException("Key derivation failed");
	}

	private boolean startKdfTrial(Argon2.Argon2Params p) {
		try {
			fileIO.writeSecure(KDF_TRIAL_FILE, java.nio.ByteBuffer.allocate(12)
					.putInt(p.memoryKb).putLong(appVersion.getAsLong())
					.array());
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private void endKdfTrial() {
		deleteQuietly(KDF_TRIAL_FILE);
	}

	private VaultHeader sealMasterKey(byte[] masterKey, char[] password,
			int slot, byte[] bioSalt, long created,
			List<Argon2.Argon2Params> candidates,
			@Nullable Argon2.Argon2Params own) throws Exception {
		byte[] salt = argon2.generateSalt();
		keystore.createSlot(slot);
		byte[] randomSecret = crypto.generateKey();
		byte[] passwordKey = null;
		byte[] hashed = null;
		byte[] combined = null;
		byte[] kek = null;
		try {
			SecretKey wrapKey = keystore.wrapKey(slot);
			if (wrapKey == null) throw new IOException("Vault key missing");
			byte[] wrappedSecret = keystore.wrapSecret(randomSecret, wrapKey);
			DerivedKey derived = deriveForVaultHeader(password, salt,
					candidates, own);
			passwordKey = derived.key;
			hashed = keystore.hmac(slot, passwordKey);
			combined = crypto.xor(hashed, randomSecret);
			kek = crypto.hkdfSha256(combined, salt, KEK_INFO, 32);
			byte[] wrappedMaster = crypto.encrypt(masterKey, kek,
					masterAad(salt)).toBytes();
			return VaultHeader.createKeystoreFactor(salt,
					derived.params.memoryKb, derived.params.iterations,
					wrappedSecret, bioSalt,
					crypto.computePasswordVerificationMac(masterKey), created,
					slot, wrappedMaster);
		} catch (Exception | OutOfMemoryError e) {
			keystore.deleteSlot(slot);
			throw e instanceof Exception ? (Exception) e
					: new IOException("Key derivation failed");
		} finally {
			SecureMemory.shredAll(randomSecret);
			if (passwordKey != null) SecureMemory.shred(passwordKey);
			if (hashed != null) SecureMemory.shred(hashed);
			if (combined != null) SecureMemory.shred(combined);
			if (kek != null) SecureMemory.shred(kek);
		}
	}

	private static byte[] masterAad(byte[] salt) {
		byte[] aad = new byte[MASTER_AAD.length + salt.length];
		System.arraycopy(MASTER_AAD, 0, aad, 0, MASTER_AAD.length);
		System.arraycopy(salt, 0, aad, MASTER_AAD.length, salt.length);
		return aad;
	}

	@Nullable
	private byte[] openMasterKey(VaultHeader header, char[] password)
			throws Exception {
		Argon2.Argon2Params params = new Argon2.Argon2Params(
				header.kdfMemoryKb, header.kdfIterations,
				header.kdfParallelism, 32);
		if (header.version < VaultHeader.VERSION_KEYSTORE_FACTOR) {
			return openVersionOneMasterKey(header, password, params);
		}
		SecretKey wrapKey = keystore.wrapKey(header.keySlot);
		if (wrapKey == null) throw new IOException("Vault key missing");
		byte[] randomSecret = keystore.unwrapSecret(
				header.wrappedKeystoreBlob, wrapKey);
		byte[] passwordKey = null;
		byte[] hashed = null;
		byte[] combined = null;
		byte[] kek = null;
		try {
			passwordKey = kdf.derive(password, header.salt, params);
			hashed = keystore.hmac(header.keySlot, passwordKey);
			combined = crypto.xor(hashed, randomSecret);
			kek = crypto.hkdfSha256(combined, header.salt, KEK_INFO, 32);
			byte[] master;
			try {
				master = crypto.decrypt(VaultCrypto.EncryptedData.fromBytes(
						header.wrappedMasterKey), kek, masterAad(header.salt));
			} catch (RuntimeException wrongPassword) {
				return null;
			}
			if (!crypto.verifyPasswordMac(master,
					header.passwordVerificationMac)) {
				SecureMemory.shred(master);
				return null;
			}
			return master;
		} finally {
			SecureMemory.shred(randomSecret);
			if (passwordKey != null) SecureMemory.shred(passwordKey);
			if (hashed != null) SecureMemory.shred(hashed);
			if (combined != null) SecureMemory.shred(combined);
			if (kek != null) SecureMemory.shred(kek);
		}
	}

	@Nullable
	private byte[] openVersionOneMasterKey(VaultHeader header,
			char[] password, Argon2.Argon2Params params) throws Exception {
		SecretKey keystoreKey = keystore.getOrCreateVaultKey();
		byte[] randomSecret = keystore.unwrapSecret(
				header.wrappedKeystoreBlob, keystoreKey);
		byte[] passwordKey;
		try {
			passwordKey = kdf.derive(password, header.salt, params);
		} catch (RuntimeException | OutOfMemoryError e) {
			SecureMemory.shred(randomSecret);
			throw e;
		}
		byte[] combined = crypto.xor(passwordKey, randomSecret);
		byte[] derivedKey = crypto.hkdfSha256(combined, header.salt,
				"vault master", 32);
		SecureMemory.shredAll(passwordKey, randomSecret, combined);
		if (header.passwordVerificationMac != null
				&& header.passwordVerificationMac.length > 0) {
			if (crypto.verifyPasswordMac(derivedKey,
					header.passwordVerificationMac)) {
				return derivedKey;
			}
			SecureMemory.shred(derivedKey);
			return null;
		}
		if (opensAnItem(derivedKey)) return derivedKey;
		SecureMemory.shred(derivedKey);
		return null;
	}

	private boolean opensAnItem(byte[] derivedKey) {
		if (!fileIO.exists(ITEMS_DIR)) return false;
		String[] itemDirs = fileIO.listFiles(ITEMS_DIR);
		Arrays.sort(itemDirs);
		int attempts = 0;
		for (String itemId : itemDirs) {
			if (itemId.startsWith(".")) continue;
			if (attempts >= 3) break;
			attempts++;
			try {
				String itemDir = ITEMS_DIR + "/" + itemId;
				if (!fileIO.exists(itemDir + "/header.bin")) continue;
				byte[] encryptedMetadata =
						fileIO.readSecure(itemDir + "/header.bin");
				byte[] metadataPlain = crypto.decrypt(
						VaultCrypto.EncryptedData.fromBytes(encryptedMetadata),
						derivedKey, itemId.getBytes());
				try {
					VaultItem.deserializeMetadata(metadataPlain);
					return true;
				} catch (Exception notAnItem) {
				} finally {
					SecureMemory.shred(metadataPlain);
				}
			} catch (Exception e) {
			}
		}
		return false;
	}

	private static final class OpenedVault {

		final byte[] masterKey;
		final boolean legacyForm;
		final boolean clearedForm;

		OpenedVault(byte[] masterKey, boolean legacyForm) {
			this(masterKey, legacyForm, false);
		}

		OpenedVault(byte[] masterKey, boolean legacyForm,
				boolean clearedForm) {
			this.masterKey = masterKey;
			this.legacyForm = legacyForm;
			this.clearedForm = clearedForm;
		}
	}

	@Nullable
	private OpenedVault openWithEitherForm(VaultHeader header, char[] typed)
			throws Exception {
		char[] normal = PasswordNormalizer.normalize(typed);
		char[] legacy = PasswordNormalizer.legacyForm(typed, normal);
		try {
			byte[] master = openMasterKey(header, normal);
			if (master != null) return new OpenedVault(master, false);
			if (legacy == null) return null;
			master = openMasterKey(header, legacy);
			return master == null ? null : new OpenedVault(master, true);
		} finally {
			java.util.Arrays.fill(normal, '\0');
			if (legacy != null) java.util.Arrays.fill(legacy, '\0');
		}
	}

	@Nullable
	private OpenedVault openForUnlock(VaultHeader header, char[] typed)
			throws Exception {
		OpenedVault opened = openWithEitherForm(header, typed);
		if (opened != null || !couldHaveBeenSet(typed)) return opened;
		char[] cleared = clearedForm(header, typed.length);
		byte[] master = openMasterKey(header, cleared);
		return master == null ? null : new OpenedVault(master, false, true);
	}

	private static char[] clearedForm(VaultHeader header, int typedLength) {
		return new char[header.version < VaultHeader.VERSION_KEYSTORE_FACTOR
				? typedLength : 0];
	}

	private static boolean needsNewPassword(VaultHeader header,
			OpenedVault opened, char[] typed) {
		if (opened.clearedForm) {
			return header.version >= VaultHeader.VERSION_KEYSTORE_FACTOR
					&& !acceptsNewPassword(typed);
		}
		char[] normal = PasswordNormalizer.normalize(typed);
		boolean empty = normal.length == 0;
		java.util.Arrays.fill(normal, '\0');
		return empty;
	}

	private static boolean couldHaveBeenSet(char[] typed) {
		if (typed.length < MIN_PASSWORD_LENGTH) return false;
		char[] normal = PasswordNormalizer.normalize(typed);
		boolean kept = normal.length > 0;
		java.util.Arrays.fill(normal, '\0');
		return kept;
	}

	boolean needsRewrap(VaultHeader header, boolean legacyForm) {
		if (legacyForm) return true;
		if (header.version < VaultHeader.VERSION_KEYSTORE_FACTOR) return true;
		return needsKdfUpgrade(header);
	}

	private boolean needsKdfUpgrade(VaultHeader header) {
		Argon2.Argon2Params tier = deviceTier();
		if (VaultKdfTier.atLeast(header.kdfMemoryKb, header.kdfIterations,
				tier)) {
			return false;
		}
		if (isWrittenParams(header, REDUCED_KDF)
				&& VaultKdfTier.sameCost(tier, STRONG_KDF)) {
			return false;
		}
		return !tierUpgradeFailed;
	}

	private static boolean isWrittenParams(VaultHeader header,
			Argon2.Argon2Params params) {
		return header.kdfMemoryKb == params.memoryKb
				&& header.kdfIterations == params.iterations
				&& header.kdfParallelism == params.parallelism;
	}

	private void rewrapHeader(byte[] masterKey, char[] typed,
			boolean legacyForm) {
		VaultHeader old = currentHeader;
		boolean upgradeOnly = !legacyForm
				&& old.version >= VaultHeader.VERSION_KEYSTORE_FACTOR;
		List<Argon2.Argon2Params> candidates =
				rewrapCandidates(old, upgradeOnly);
		if (candidates.isEmpty()
				|| !resealUnderTyped(masterKey, typed, candidates)) {
			if (upgradeOnly) tierUpgradeFailed = true;
		}
	}

	private boolean resealClearedForm(byte[] masterKey, char[] typed) {
		try {
			return resealUnderTyped(masterKey, typed,
					passwordChangeCandidates(currentHeader));
		} catch (RuntimeException e) {
			return false;
		}
	}

	private boolean resealUnderTyped(byte[] masterKey, char[] typed,
			List<Argon2.Argon2Params> candidates) {
		VaultHeader old = currentHeader;
		char[] password = PasswordNormalizer.normalize(typed);
		int slot = old.version < VaultHeader.VERSION_KEYSTORE_FACTOR
				? VaultKeystore.SLOT_A : VaultKeystore.otherSlot(old.keySlot);
		try {
			VaultHeader header = sealMasterKey(masterKey, password, slot,
					old.biometricTokenSalt, old.createdTimestamp, candidates,
					paramsOf(old));
			fileIO.writeSecure(HEADER_FILE, header.toBytes());
			currentHeader = header;
			deleteKeysNotNamedBy(header);
			return true;
		} catch (Exception | OutOfMemoryError e) {
			reloadHeaderAfterFailedWrite();
			return false;
		} finally {
			java.util.Arrays.fill(password, '\0');
		}
	}

	private void reloadHeaderAfterFailedWrite() {
		try {
			currentHeader = VaultHeader.fromBytes(
					fileIO.readSecure(HEADER_FILE));
		} catch (Exception | OutOfMemoryError e) {
			currentHeader = null;
		}
	}

	private void deleteKeysNotNamedBy(VaultHeader header) {
		try {
			syncVaultDirectory();
		} catch (IOException | RuntimeException e) {
			return;
		}
		try {
			if (header.version < VaultHeader.VERSION_KEYSTORE_FACTOR) {
				keystore.deleteSlot(VaultKeystore.SLOT_A);
				keystore.deleteSlot(VaultKeystore.SLOT_B);
				return;
			}
			keystore.deleteVersionOneKey();
			keystore.deleteSlot(VaultKeystore.otherSlot(header.keySlot));
		} catch (RuntimeException ignored) {
		}
	}

	@Nullable
	public Argon2.Argon2Params kdfParameters() {
		VaultHeader h = currentHeader;
		if (h == null) return null;
		return new Argon2.Argon2Params(h.kdfMemoryKb, h.kdfIterations,
				h.kdfParallelism, 32);
	}

	public long markUnlockPending() {
		pendingUnlocks.incrementAndGet();
		return lockRequests.get();
	}

	public void cancelUnlockPending() {
		pendingUnlocks.decrementAndGet();
	}

	public boolean isUnlockInProgress() {
		return unlockRunning || pendingUnlocks.get() > 0;
	}

	public void requestLock() {
		com.professor.zerion.android.vault.wallet.WalletLockHooks
				.invalidateAll();
		long request = lockRequests.incrementAndGet();
		if (isUnlocked) {
			isUnlocked = false;
			lockGeneration.incrementAndGet();
		}
		lockExecutor.execute(() -> lockForRequest(request));
	}

	private synchronized void lockForRequest(long request) {
		if (isUnlocked && completedUnlockMark >= request) {
			releaseAfterLock();
			return;
		}
		lockVault();
	}

	public synchronized boolean unlockVault(char[] password) throws Exception {
		return unlock(password) == UnlockResult.OPENED;
	}

	public boolean unlockVault(char[] password, long pendingMark)
			throws Exception {
		return unlock(password, pendingMark) == UnlockResult.OPENED;
	}

	public synchronized UnlockResult unlock(char[] password)
			throws Exception {
		return unlockVaultMarked(password, null, null, lockRequests.get());
	}

	public synchronized UnlockResult confirmAndUnlock(char[] firstEntry,
			char[] password) throws Exception {
		return unlockVaultMarked(password, firstEntry, null,
				lockRequests.get());
	}

	public synchronized UnlockResult chooseNewPassword(char[] opener,
			@Nullable char[] firstEntry, char[] password) throws Exception {
		return unlockVaultMarked(password, firstEntry, opener,
				lockRequests.get());
	}

	public UnlockResult unlock(char[] password, long pendingMark)
			throws Exception {
		try {
			return unlockVaultMarked(password, null, null, pendingMark);
		} finally {
			pendingUnlocks.decrementAndGet();
		}
	}

	public UnlockResult confirmAndUnlock(char[] firstEntry, char[] password,
			long pendingMark) throws Exception {
		try {
			return unlockVaultMarked(password, firstEntry, null, pendingMark);
		} finally {
			pendingUnlocks.decrementAndGet();
		}
	}

	public UnlockResult chooseNewPassword(char[] opener,
			@Nullable char[] firstEntry, char[] password, long pendingMark)
			throws Exception {
		try {
			return unlockVaultMarked(password, firstEntry, opener,
					pendingMark);
		} finally {
			pendingUnlocks.decrementAndGet();
		}
	}

	private synchronized UnlockResult unlockVaultMarked(char[] password,
			@Nullable char[] firstEntry, @Nullable char[] opener, long mark)
			throws Exception {
		unlockRunning = true;
		try {
			return unlockVaultLocked(password, firstEntry, opener, mark);
		} finally {
			unlockRunning = false;
		}
	}

	static boolean sameNormalForm(char[] first, char[] second) {
		char[] a = PasswordNormalizer.normalize(first);
		char[] b = PasswordNormalizer.normalize(second);
		try {
			int difference = a.length ^ b.length;
			int longest = Math.max(a.length, b.length);
			for (int i = 0; i < longest; i++) {
				char x = i < a.length ? a[i] : 0;
				char y = i < b.length ? b[i] : 0;
				difference |= x ^ y;
			}
			return difference == 0;
		} finally {
			java.util.Arrays.fill(a, '\0');
			java.util.Arrays.fill(b, '\0');
		}
	}

	private UnlockResult unlockVaultLocked(char[] password,
			@Nullable char[] firstEntry, @Nullable char[] opener, long mark)
			throws Exception {
		if (!vaultExists()) {
			throw new IllegalStateException("No vault exists");
		}

		reconcileRekeyIfNeeded();

		long unlockStartRealtime = android.os.SystemClock.elapsedRealtime();
		try {
			long waitMs = unlockThrottle.remainingLockoutMs();
			if (waitMs > 0) {
				long waitSeconds = (waitMs + 999) / 1000;
				throw new SecurityException(
						TOO_MANY_ATTEMPTS + ". Wait " + waitSeconds
								+ " seconds");
			}
			if (currentHeader == null) {
				loadVaultHeader();
			}

			if (opener != null && !acceptsNewPassword(password)) {
				return UnlockResult.NEW_PASSWORD_REFUSED;
			}
			if (firstEntry != null && !sameNormalForm(firstEntry, password)) {
				return UnlockResult.ENTRIES_DIFFER;
			}
			if (opener != null && firstEntry == null) {
				return UnlockResult.CONFIRM_NEEDED;
			}

			char[] key = opener != null ? opener : password;
			OpenedVault opened = openForUnlock(currentHeader, key);
			if (opened == null) {
				return registerFailedUnlock();
			}
			boolean newPasswordNeeded =
					needsNewPassword(currentHeader, opened, key);
			if (newPasswordNeeded && opener == null) {
				SecureMemory.shred(opened.masterKey);
				return UnlockResult.NEW_PASSWORD_REQUIRED;
			}
			if (!newPasswordNeeded && opener != null) {
				SecureMemory.shred(opened.masterKey);
				return registerFailedUnlock();
			}
			boolean sealAgain = opener != null || opened.clearedForm;
			if (opened.clearedForm && firstEntry == null) {
				SecureMemory.shred(opened.masterKey);
				return UnlockResult.CONFIRM_NEEDED;
			}
			if (sealAgain
					&& !resealClearedForm(opened.masterKey, password)) {
				SecureMemory.shred(opened.masterKey);
				unlockThrottle.recordFailure();
				return UnlockResult.NOT_CONFIRMED_ON_STORAGE;
			}
			byte[] previous = this.vaultMasterKey;
			this.vaultMasterKey = opened.masterKey;
			if (previous != null && previous != opened.masterKey) {
				SecureMemory.shred(previous);
			}
			if (!sealAgain) {
				if (needsRewrap(currentHeader, opened.legacyForm)) {
					rewrapHeader(opened.masterKey, password,
							opened.legacyForm);
				} else {
					deleteKeysNotNamedBy(currentHeader);
				}
			}
			if (currentHeader == null) {
				try {
					loadVaultHeader();
				} catch (Exception | OutOfMemoryError ignored) {
				}
			}

			unlockThrottle.reset();
			updateActivity();
			isUnlocked = true;
			autoLockTimer.arm();
			sealForBiometrics();

			invalidateCache();
			finishInterruptedImportQuietly();

			try {
				location.onUnlocked();
			} catch (RuntimeException ignored) {
			}

			if (lockRequests.get() != mark) {
				lockVault();
			} else if (mark > completedUnlockMark) {
				completedUnlockMark = mark;
			}
			return UnlockResult.OPENED;

		} catch (SecurityException | Argon2.NativeRequiredException e) {
			throw e;
		} catch (Exception e) {
			return registerFailedUnlock();
		} finally {
			enforceUnlockTimeFloor(unlockStartRealtime);
		}
	}

	private UnlockResult registerFailedUnlock() {
		unlockThrottle.recordFailure();
		return UnlockResult.REFUSED;
	}

	private static final long UNLOCK_TIME_FLOOR_MS = 1500L;

	private static void enforceUnlockTimeFloor(long startRealtime) {
		long elapsed = android.os.SystemClock.elapsedRealtime() - startRealtime;
		long sleep = UNLOCK_TIME_FLOOR_MS - elapsed;
		if (sleep > 0) {
			try {
				Thread.sleep(sleep);
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			}
		}
	}

	static final long BIOMETRIC_SEAL_LIFETIME_MS = TimeUnit.HOURS.toMillis(24);

	@Nullable
	private byte[] biometricSeal;
	private long biometricSealedAt;

	public boolean isBiometricUnlockEnabled() {
		return keystore.hasBiometricKey();
	}

	public synchronized boolean canUnlockWithBiometrics() {
		if (isUnlocked || biometricSeal == null) return false;
		if (!keystore.hasBiometricKey()) {
			dropBiometricSeal();
			return false;
		}
		long age = android.os.SystemClock.elapsedRealtime()
				- biometricSealedAt;
		if (age < 0 || age > BIOMETRIC_SEAL_LIFETIME_MS) {
			dropBiometricSeal();
			return false;
		}
		return true;
	}

	public synchronized void enableBiometricUnlock() throws Exception {
		if (!isUnlocked || vaultMasterKey == null) {
			throw new SecurityException(UNLOCK_FIRST);
		}
		keystore.createBiometricKey();
		sealForBiometrics();
		if (biometricSeal == null) {
			keystore.deleteBiometricKey();
			throw new java.security.GeneralSecurityException(
					"Biometric key unusable");
		}
	}

	public synchronized void disableBiometricUnlock() {
		keystore.deleteBiometricKey();
		dropBiometricSeal();
	}

	@Nullable
	public synchronized javax.crypto.Cipher biometricOpener() {
		if (!canUnlockWithBiometrics()) return null;
		try {
			return keystore.biometricOpener();
		} catch (android.security.keystore
				.KeyPermanentlyInvalidatedException e) {
			disableBiometricUnlock();
			return null;
		} catch (java.security.GeneralSecurityException
				| RuntimeException e) {
			return null;
		}
	}

	public synchronized UnlockResult unlockWithBiometrics(
			javax.crypto.Cipher authenticated, long mark) {
		if (!canUnlockWithBiometrics() || !vaultExists()) {
			return UnlockResult.REFUSED;
		}
		byte[] seal = biometricSeal;
		byte[] key;
		try {
			key = authenticated.doFinal(seal);
		} catch (java.security.GeneralSecurityException
				| RuntimeException e) {
			dropBiometricSeal();
			return UnlockResult.REFUSED;
		}
		try {
			if (currentHeader == null) loadVaultHeader();
		} catch (Exception | OutOfMemoryError e) {
			SecureMemory.shred(key);
			return UnlockResult.REFUSED;
		}
		byte[] previous = this.vaultMasterKey;
		this.vaultMasterKey = key;
		if (previous != null && previous != key) {
			SecureMemory.shred(previous);
		}
		updateActivity();
		isUnlocked = true;
		autoLockTimer.arm();
		invalidateCache();
		finishInterruptedImportQuietly();
		try {
			location.onUnlocked();
		} catch (RuntimeException ignored) {
		}
		if (lockRequests.get() != mark) {
			lockVault();
		} else if (mark > completedUnlockMark) {
			completedUnlockMark = mark;
		}
		return UnlockResult.OPENED;
	}

	private void sealForBiometrics() {
		dropBiometricSeal();
		if (vaultMasterKey == null || !keystore.hasBiometricKey()) return;
		try {
			biometricSeal = keystore.sealForBiometric(vaultMasterKey);
			biometricSealedAt = android.os.SystemClock.elapsedRealtime();
		} catch (java.security.GeneralSecurityException
				| RuntimeException e) {
			biometricSeal = null;
		}
	}

	private void dropBiometricSeal() {
		if (biometricSeal != null) {
			java.util.Arrays.fill(biometricSeal, (byte) 0);
			biometricSeal = null;
		}
		biometricSealedAt = 0L;
	}

	public synchronized void lockVault() {
		com.professor.zerion.android.vault.wallet.WalletLockHooks
				.invalidateAll();
		boolean wasUnlocked = isUnlocked;
		isUnlocked = false;
		liveConfirmation = null;
		if (vaultMasterKey != null) {
			SecureMemory.shred(vaultMasterKey);
			vaultMasterKey = null;
		}
		cachedItems = null;
		cacheTimestamp = 0;
		if (wasUnlocked) {
			lockGeneration.incrementAndGet();
		}
		releaseAfterLock();
		SecureMemory.forceGarbageCollection();
	}

	public boolean isLockedNow() {
		return !isUnlocked;
	}

	private void releaseAfterLock() {
		try {
			com.professor.zerion.android.util.SecureClipboard
					.clearIfOurs(context);
		} catch (RuntimeException ignored) {
		}
		try {
			com.professor.zerion.android.vault.share.VaultShareRegistry
					.releaseAll();
		} catch (RuntimeException ignored) {
		}
		try {
			com.professor.zerion.android.util.CacheSweeper
					.sweepDirAsync(context, "vault_share");
		} catch (RuntimeException ignored) {
		}
		for (Runnable r : lockListeners) {
			try {
				r.run();
			} catch (Throwable ignored) {
			}
		}
	}


	private final java.util.List<Runnable> lockListeners =
			new java.util.concurrent.CopyOnWriteArrayList<>();

	public void addLockListener(Runnable listener) {
		lockListeners.add(listener);
	}

	public void removeLockListener(Runnable listener) {
		lockListeners.remove(listener);
	}

	public long getLockGeneration() {
		return lockGeneration.get();
	}

	public void checkAutoLock() {
		if (!isUnlocked || !autoLockDue()) return;
		synchronized (this) {
			if (isUnlocked && autoLockDue()) {
				lockVault();
			}
		}
	}

	public synchronized void updateActivity() {
		if (quietDepth.get()[0] > 0) return;
		lastActivityTime = android.os.SystemClock.elapsedRealtime();
	}

	public void noteUserPresent() {
		if (isUnlocked) {
			lastActivityTime = android.os.SystemClock.elapsedRealtime();
		}
	}

	public <T> T withoutActivityRefresh(
			java.util.concurrent.Callable<T> access) throws Exception {
		int[] depth = quietDepth.get();
		depth[0]++;
		try {
			return access.call();
		} finally {
			depth[0]--;
		}
	}

	public boolean isUnlocked() {
		if (!this.isUnlocked) return false;
		if (!autoLockDue()) return true;
		synchronized (this) {
			if (this.isUnlocked && autoLockDue()) {
				lockVault();
				return false;
			}
			return this.isUnlocked;
		}
	}

	private boolean autoLockDue() {
		return android.os.SystemClock.elapsedRealtime() - lastActivityTime
				> AUTO_LOCK_TIMEOUT_MS;
	}

	public VaultItem addMediaItem(VaultItem.ItemType type, String name, byte[] content, String mimeType)
			throws Exception {
		return addMediaItemWithPassword(type, name, content, mimeType, null);
	}

	public VaultItem addMediaItemWithPassword(VaultItem.ItemType type,
			String name, byte[] content, @Nullable String mimeType,
			@Nullable char[] extraPassword) throws Exception {
		requireUnlocked();
		if (extraPassword != null && extraPassword.length == 0) {
			throw new IllegalArgumentException("Extra password cannot be empty");
		}

		byte[] cleanedContent =
				metadataStripper.stripMetadataOrThrow(content, mimeType);

		return addItemInternal(type, name, cleanedContent, extraPassword);
	}

	public VaultItem addItem(VaultItem.ItemType type, String name, byte[] content)
			throws Exception {
		return addItemInternal(type, name, content, null);
	}

	public VaultItem addItemWithPassword(VaultItem.ItemType type, String name,
			byte[] content, char[] extraPassword) throws Exception {
		if (extraPassword == null || extraPassword.length == 0) {
			throw new IllegalArgumentException("Extra password cannot be empty");
		}
		return addItemInternal(type, name, content, extraPassword);
	}

	private synchronized VaultItem addItemInternal(VaultItem.ItemType type, String name, byte[] content,
			char[] extraPassword) throws Exception {
		requireUnlocked();
		if (extraPassword != null) {
			NewPassword.requireTypable(extraPassword);
		}

		byte[] itemKey = null;
		byte[] passwordKey = null;
		byte[] passwordSalt = null;
		byte[] contentToEncrypt = content;
		Argon2.Argon2Params walletParams = extraPasswordParams();

		try {
			itemKey = crypto.generateKey();
			byte[] nonce = crypto.generateNonce();

			if (extraPassword != null && extraPassword.length > 0) {
				passwordSalt = new byte[32];
				new SecureRandom().nextBytes(passwordSalt);

				passwordKey = argon2.deriveKey(extraPassword, passwordSalt,
						walletParams);

				VaultCrypto.EncryptedData passwordEncrypted = crypto.encrypt(
						content, passwordKey, name.getBytes(StandardCharsets.UTF_8)
				);
				contentToEncrypt = passwordEncrypted.toBytes();
			}

			VaultCrypto.EncryptedData encryptedContent = crypto.encrypt(
					contentToEncrypt, itemKey, name.getBytes(StandardCharsets.UTF_8)
			);

			VaultCrypto.EncryptedData encryptedKey = crypto.encrypt(
					itemKey, vaultMasterKey, new byte[0]
			);

			VaultItem item;
			if (passwordSalt != null) {
				item = VaultItem.createNewWithPassword(
						type, name, content.length,
						encryptedKey.toBytes(), nonce, passwordSalt,
						walletParams.memoryKb, walletParams.iterations,
						walletParams.parallelism
				);
			} else {
				item = VaultItem.createNew(
						type, name, content.length,
						encryptedKey.toBytes(), nonce
				);
			}

			if (!fileIO.exists(ITEMS_DIR)) {
				fileIO.createDirectory(ITEMS_DIR);
			}

			String itemDir = ITEMS_DIR + "/" + item.id;
			fileIO.createDirectory(itemDir);

			byte[] contentBytes = encryptedContent.toBytes();
			int padSize = 4096;
			while (padSize < contentBytes.length + 4) padSize *= 2;
			byte[] paddedContent = new byte[padSize];
			new SecureRandom().nextBytes(paddedContent);
			paddedContent[0] = (byte) (contentBytes.length >> 24);
			paddedContent[1] = (byte) (contentBytes.length >> 16);
			paddedContent[2] = (byte) (contentBytes.length >> 8);
			paddedContent[3] = (byte) contentBytes.length;
			System.arraycopy(contentBytes, 0, paddedContent, 4, contentBytes.length);
			fileIO.writeSecure(itemDir + "/content.bin", paddedContent);
			Arrays.fill(paddedContent, (byte) 0);

			byte[] metadataPlain = item.serializeMetadata();
			VaultCrypto.EncryptedData encryptedMetadata = crypto.encrypt(
					metadataPlain, vaultMasterKey, item.id.getBytes()
			);
			fileIO.writeSecure(itemDir + "/header.bin", encryptedMetadata.toBytes());

			invalidateCache();

			return item;

		} finally {
			if (itemKey != null) SecureMemory.shred(itemKey);
			if (passwordKey != null) SecureMemory.shred(passwordKey);
			if (contentToEncrypt != content && contentToEncrypt != null) {
				SecureMemory.shred(contentToEncrypt);
			}
		}
	}

	public synchronized boolean itemHasExtraPassword(String itemId)
			throws Exception {
		requireUnlocked();
		String itemDir = ITEMS_DIR + "/" + itemId;
		byte[] metadataPlain = null;
		try {
			byte[] encryptedMetadata = fileIO.readSecure(itemDir + "/header.bin");
			VaultCrypto.EncryptedData metadataWrapper =
					VaultCrypto.EncryptedData.fromBytes(encryptedMetadata);
			metadataPlain = crypto.decrypt(
					metadataWrapper, vaultMasterKey, itemId.getBytes());
			VaultItem item = VaultItem.deserializeMetadata(metadataPlain);
			return item.hasExtraPassword;
		} finally {
			if (metadataPlain != null) SecureMemory.shred(metadataPlain);
		}
	}

	public synchronized byte[] getItemContent(String itemId) throws Exception {
		requireUnlocked();

		String itemDir = ITEMS_DIR + "/" + itemId;
		byte[] metadataPlain = null;
		byte[] itemKey = null;

		try {
			byte[] encryptedMetadata = fileIO.readSecure(itemDir + "/header.bin");
			VaultCrypto.EncryptedData metadataWrapper =
					VaultCrypto.EncryptedData.fromBytes(encryptedMetadata);
			metadataPlain = crypto.decrypt(
					metadataWrapper, vaultMasterKey, itemId.getBytes()
			);

			VaultItem item = VaultItem.deserializeMetadata(metadataPlain);

			VaultCrypto.EncryptedData encryptedKey =
					VaultCrypto.EncryptedData.fromBytes(item.encryptedKey);
			itemKey = crypto.decrypt(encryptedKey, vaultMasterKey, new byte[0]);

			byte[] rawContent = fileIO.readSecure(itemDir + "/content.bin");
			byte[] encryptedContent = stripPadding(rawContent);
			VaultCrypto.EncryptedData contentWrapper =
					VaultCrypto.EncryptedData.fromBytes(encryptedContent);
			byte[] content = crypto.decrypt(contentWrapper, itemKey, item.name.getBytes(StandardCharsets.UTF_8));

			return content;

		} finally {
			if (metadataPlain != null) SecureMemory.shred(metadataPlain);
			if (itemKey != null) SecureMemory.shred(itemKey);
		}
	}

	public byte[] getThumbnail(String itemId) throws Exception {
		requireUnlocked();

		String itemDir = ITEMS_DIR + "/" + itemId;
		String thumbPath = itemDir + "/thumb.bin";

		if (!fileIO.exists(thumbPath)) {
			return null;
		}

		byte[] metadataPlain = null;
		byte[] thumbnailKey = null;

		try {
			byte[] encryptedMetadata = fileIO.readSecure(itemDir + "/header.bin");
			VaultCrypto.EncryptedData metadataWrapper =
					VaultCrypto.EncryptedData.fromBytes(encryptedMetadata);
			metadataPlain = crypto.decrypt(
					metadataWrapper, vaultMasterKey, itemId.getBytes()
			);

			VaultItem item = VaultItem.deserializeMetadata(metadataPlain);

			if (item.thumbnailKey != null && item.thumbnailKey.length > 0) {
				VaultCrypto.EncryptedData encryptedThumbKey =
						VaultCrypto.EncryptedData.fromBytes(item.thumbnailKey);
				thumbnailKey = crypto.decrypt(encryptedThumbKey, vaultMasterKey, new byte[0]);
			} else {
				VaultCrypto.EncryptedData encryptedKey =
						VaultCrypto.EncryptedData.fromBytes(item.encryptedKey);
				thumbnailKey = crypto.decrypt(encryptedKey, vaultMasterKey, new byte[0]);
			}

			byte[] encryptedThumb = fileIO.readSecure(thumbPath);
			VaultCrypto.EncryptedData thumbWrapper =
					VaultCrypto.EncryptedData.fromBytes(encryptedThumb);
			byte[] thumbnail = crypto.decrypt(thumbWrapper, thumbnailKey,
					("thumb_" + item.name).getBytes(StandardCharsets.UTF_8));

			return thumbnail;

		} finally {
			if (metadataPlain != null) SecureMemory.shred(metadataPlain);
			if (thumbnailKey != null) SecureMemory.shred(thumbnailKey);
		}
	}

	public byte[] loadDocumentContentSecure(String itemId) throws Exception {
		return getItemContent(itemId);
	}

	public static final class WrongItemPasswordException
			extends SecurityException {

		WrongItemPasswordException() {
			super("Incorrect password");
		}
	}

	public synchronized byte[] getItemContentWithPassword(String itemId, char[] extraPassword) throws Exception {
		requireUnlocked();

		if (extraPassword == null || extraPassword.length == 0) {
			throw new IllegalArgumentException("Password cannot be empty");
		}

		updateActivity();

		String itemDir = ITEMS_DIR + "/" + itemId;

		byte[] metadataPlain = null;
		byte[] itemKey = null;
		byte[] passwordKey = null;
		byte[] nestedContent = null;

		try {
			byte[] encryptedMetadata = fileIO.readSecure(itemDir + "/header.bin");
			VaultCrypto.EncryptedData metadataWrapper =
					VaultCrypto.EncryptedData.fromBytes(encryptedMetadata);
			metadataPlain = crypto.decrypt(
					metadataWrapper, vaultMasterKey, itemId.getBytes()
			);

			VaultItem item = VaultItem.deserializeMetadata(metadataPlain);

			if (!item.hasExtraPassword) {
				throw new SecurityException("Item does not have password protection");
			}

			VaultCrypto.EncryptedData encryptedKey =
					VaultCrypto.EncryptedData.fromBytes(item.encryptedKey);
			itemKey = crypto.decrypt(encryptedKey, vaultMasterKey, new byte[0]);

			byte[] rawContent = fileIO.readSecure(itemDir + "/content.bin");
			byte[] encryptedContent = stripPadding(rawContent);
			VaultCrypto.EncryptedData contentWrapper =
					VaultCrypto.EncryptedData.fromBytes(encryptedContent);
			nestedContent = crypto.decrypt(contentWrapper, itemKey, item.name.getBytes(StandardCharsets.UTF_8));

			passwordKey = argon2.deriveKey(extraPassword, item.extraPasswordSalt,
					new Argon2.Argon2Params(item.extraPasswordMemoryKb,
							item.extraPasswordIterations,
							item.extraPasswordParallelism, 32));

			VaultCrypto.EncryptedData passwordWrapper =
					VaultCrypto.EncryptedData.fromBytes(nestedContent);
			byte[] plainContent;
			try {
				plainContent = crypto.decrypt(passwordWrapper, passwordKey,
						item.name.getBytes(StandardCharsets.UTF_8));
			} catch (RuntimeException e) {
				if (e.getCause() instanceof javax.crypto.BadPaddingException) {
					throw new WrongItemPasswordException();
				}
				throw e;
			}

			return plainContent;

		} catch (RuntimeException e) {
			Throwable cause = e.getCause();
			if (cause instanceof javax.crypto.BadPaddingException) {
				throw new SecurityException("Incorrect password");
			}
			String msg = e.getMessage();
			if (msg != null && (msg.contains("Tag mismatch") ||
				msg.contains("mac check") || msg.contains("Decryption failed"))) {
				throw new SecurityException("Incorrect password");
			}
			throw e;
		} catch (Exception e) {
			throw new RuntimeException("Failed to retrieve item content", e);
		} finally {
			if (metadataPlain != null) SecureMemory.shred(metadataPlain);
			if (itemKey != null) SecureMemory.shred(itemKey);
			if (passwordKey != null) SecureMemory.shred(passwordKey);
			if (nestedContent != null) SecureMemory.shred(nestedContent);
		}
	}

	public synchronized List<VaultItem> listItems() throws Exception {
		requireUnlocked();

		long now = System.currentTimeMillis();
		if (cachedItems != null && (now - cacheTimestamp) < CACHE_VALIDITY_MS) {
			return new ArrayList<>(cachedItems);
		}

		List<VaultItem> items = new ArrayList<>();

		if (!fileIO.exists(ITEMS_DIR)) {
			fileIO.createDirectory(ITEMS_DIR);
			cachedItems = items;
			cacheTimestamp = now;
			return items;
		}

		String[] itemDirs = fileIO.listFiles(ITEMS_DIR);

		for (String itemId : itemDirs) {
			try {
				String itemDir = ITEMS_DIR + "/" + itemId;
				byte[] encryptedMetadata = fileIO.readSecure(itemDir + "/header.bin");
				VaultCrypto.EncryptedData metadataWrapper =
						VaultCrypto.EncryptedData.fromBytes(encryptedMetadata);
				byte[] metadataPlain = crypto.decrypt(
						metadataWrapper, vaultMasterKey, itemId.getBytes()
				);
				VaultItem item = VaultItem.deserializeMetadata(metadataPlain);
				items.add(item);

				SecureMemory.shred(metadataPlain);
			} catch (Exception e) {
			}
		}

		cachedItems = new ArrayList<>(items);
		cacheTimestamp = now;

		return items;
	}

	public synchronized void invalidateCache() {
		cachedItems = null;
		cacheTimestamp = 0;
	}

	public void deleteItem(String itemId) throws Exception {
		requireUnlocked();

		String itemDir = ITEMS_DIR + "/" + itemId;

		fileIO.deleteDirectory(itemDir);

		invalidateCache();
	}

	public void wipeVault() throws Exception {
		lockVault();
		synchronized (this) {
			dropBiometricSeal();
		}
		if (!location.isAvailable()) {
			for (java.io.File dir : location.allVaultDirectories()) {
				SecureFileIO.wipeVaultAt(context, dir);
			}
			VaultKeystore.deleteAllVaultKeys();
			currentHeader = null;
			return;
		}
		fileIO.wipeVault();
		keystore.deleteVaultKeys();
		currentHeader = null;
	}

	private synchronized boolean verifyPassword(char[] candidate)
			throws Exception {
		if (unlockThrottle.remainingLockoutMs() > 0) {
			throw new SecurityException(TOO_MANY_ATTEMPTS);
		}
		long start = android.os.SystemClock.elapsedRealtime();
		boolean ok = false;
		boolean tested = true;
		try {
			ok = verifyPasswordUnthrottled(candidate);
			return ok;
		} catch (Argon2.NativeRequiredException e) {
			tested = false;
			throw e;
		} finally {
			if (ok) unlockThrottle.reset();
			else if (tested) unlockThrottle.recordFailure();
			enforceUnlockTimeFloor(start);
		}
	}

	private boolean verifyPasswordUnthrottled(char[] candidate)
			throws Exception {
		if (currentHeader == null) loadVaultHeader();
		OpenedVault opened = openWithEitherForm(currentHeader, candidate);
		if (opened == null) return false;
		SecureMemory.shred(opened.masterKey);
		return true;
	}

	public synchronized boolean verifyMasterPassword(char[] candidate) {
		try {
			return verifyPassword(candidate);
		} catch (Exception e) {
			return false;
		}
	}

	public static final class MasterConfirmation {

		private final long generation;
		private final long issuedAt;

		private MasterConfirmation(long generation, long issuedAt) {
			this.generation = generation;
			this.issuedAt = issuedAt;
		}
	}

	static final long CONFIRMATION_LIFETIME_MS = TimeUnit.MINUTES.toMillis(10);

	@Nullable
	private MasterConfirmation liveConfirmation;

	public synchronized void requireMasterPassword(char[] candidate)
			throws Exception {
		if (!isUnlocked || vaultMasterKey == null) {
			throw new SecurityException(UNLOCK_FIRST);
		}
		if (!verifyPassword(candidate)) {
			throw new SecurityException(WRONG_PASSWORD);
		}
	}

	public synchronized MasterConfirmation confirmMasterPassword(
			char[] candidate) throws Exception {
		liveConfirmation = null;
		requireMasterPassword(candidate);
		MasterConfirmation confirmed = new MasterConfirmation(
				lockGeneration.get(),
				android.os.SystemClock.elapsedRealtime());
		liveConfirmation = confirmed;
		return confirmed;
	}

	public synchronized void discard(@Nullable MasterConfirmation confirmed) {
		if (confirmed != null && liveConfirmation == confirmed) {
			liveConfirmation = null;
		}
	}

	private synchronized boolean redeem(
			@Nullable MasterConfirmation confirmed) {
		MasterConfirmation live = liveConfirmation;
		liveConfirmation = null;
		if (confirmed == null || live != confirmed) return false;
		if (!isUnlocked || confirmed.generation != lockGeneration.get()) {
			return false;
		}
		long age = android.os.SystemClock.elapsedRealtime()
				- confirmed.issuedAt;
		return age >= 0 && age <= CONFIRMATION_LIFETIME_MS;
	}

	public synchronized void changePassword(char[] oldPassword,
			char[] newPassword) throws Exception {
		if (!isUnlocked || vaultMasterKey == null) {
			throw new SecurityException(UNLOCK_FIRST);
		}
		char[] password =
				NewPassword.normalForm(newPassword, MIN_PASSWORD_LENGTH);
		byte[] newMasterKey;
		VaultHeader newHeader;
		try {
			if (!verifyPassword(oldPassword)) {
				throw new SecurityException("Invalid current password");
			}
			newMasterKey = crypto.generateKey();
			newHeader = rekeyUnder(newMasterKey, password);
		} finally {
			java.util.Arrays.fill(password, '\0');
		}
		this.currentHeader = newHeader;
		byte[] previous = this.vaultMasterKey;
		this.vaultMasterKey = newMasterKey;
		sealForBiometrics();
		try {
			if (previous != null) SecureMemory.shred(previous);
			finishRekeyQuietly();
			deleteKeysNotNamedBy(newHeader);
			invalidateCache();
		} catch (Throwable ignored) {
		}
	}

	private VaultHeader rekeyUnder(byte[] newMasterKey, char[] password)
			throws Exception {
		VaultHeader old = currentHeader;
		int slot = old.version < VaultHeader.VERSION_KEYSTORE_FACTOR
				? VaultKeystore.SLOT_A : VaultKeystore.otherSlot(old.keySlot);
		try {
			VaultHeader newHeader = sealMasterKey(newMasterKey, password,
					slot, old.biometricTokenSalt, old.createdTimestamp,
					passwordChangeCandidates(old), paramsOf(old));
			commitRekey(vaultMasterKey, newMasterKey, newHeader);
			return newHeader;
		} catch (Exception e) {
			keystore.deleteSlot(slot);
			SecureMemory.shred(newMasterKey);
			throw e;
		}
	}

	private void finishRekeyQuietly() {
		boolean synced;
		try {
			syncVaultDirectory();
			synced = true;
		} catch (IOException | RuntimeException first) {
			try {
				syncVaultDirectory();
				synced = true;
			} catch (IOException | RuntimeException second) {
				synced = false;
			}
		}
		if (!synced) return;
		try {
			if (fileIO.exists(ITEMS_BACKUP_DIR)) {
				deleteRekeyBackup();
			}
		} catch (IOException | RuntimeException ignored) {
		}
	}

	private void commitRekey(byte[] oldKey, byte[] newKey, VaultHeader newHeader)
			throws Exception {
		if (fileIO.exists(ITEMS_BACKUP_DIR)) {
			syncVaultDirectory();
			deleteRekeyBackup();
		}
		boolean staged = prepareRekeyTemp(oldKey, newKey);

		java.io.File vaultDir = fileIO.getVaultDir();
		java.io.File items = new java.io.File(vaultDir, ITEMS_DIR);
		java.io.File backupDir = new java.io.File(vaultDir, ITEMS_BACKUP_DIR);
		java.io.File tempDir = new java.io.File(vaultDir, ITEMS_TEMP_DIR);
		java.io.File headerNew = new java.io.File(vaultDir, HEADER_NEW_FILE);
		java.io.File header = new java.io.File(vaultDir, HEADER_FILE);

		fileIO.writeSecure(HEADER_NEW_FILE, newHeader.toBytes());

		try {
			if (staged) {
				if (items.exists() && !items.renameTo(backupDir)) {
					throw new IOException("rekey: could not stage current items");
				}
				if (!tempDir.renameTo(items)) {
					if (backupDir.exists()) {
						backupDir.renameTo(items);
					}
					throw new IOException(
							"rekey: could not activate re-encrypted items");
				}
				fileIO.fsyncVaultDir();
			}
			atomicReplace(headerNew, header);
		} catch (Exception commitFailed) {
			if (staged && backupDir.exists()) {
				if (items.exists()) {
					fileIO.deleteDirectory(ITEMS_DIR);
				}
				backupDir.renameTo(items);
			}
			if (fileIO.exists(ITEMS_TEMP_DIR)) {
				fileIO.deleteDirectory(ITEMS_TEMP_DIR);
			}
			if (fileIO.exists(HEADER_NEW_FILE)) {
				fileIO.secureDelete(HEADER_NEW_FILE);
			}
			throw commitFailed;
		}
	}

	private void atomicReplace(java.io.File src, java.io.File dst)
			throws IOException {
		if (!src.renameTo(dst)) {
			java.nio.file.Files.move(src.toPath(), dst.toPath(),
					java.nio.file.StandardCopyOption.ATOMIC_MOVE,
					java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private boolean prepareRekeyTemp(byte[] oldKey, byte[] newKey)
			throws Exception {
		if (!fileIO.exists(ITEMS_DIR)) {
			return false;
		}

		String[] itemDirs = fileIO.listFiles(ITEMS_DIR);

		try {
			if (fileIO.exists(ITEMS_TEMP_DIR)) {
				fileIO.deleteDirectory(ITEMS_TEMP_DIR);
			}
			fileIO.createDirectory(ITEMS_TEMP_DIR);

			int rekeyedCount = 0;
			List<String> failedItems = new ArrayList<>();

			for (String itemId : itemDirs) {
				if (itemId.startsWith(".")) {
					continue;
				}

				try {
					String itemDir = ITEMS_DIR + "/" + itemId;
					String tempItemDir = ITEMS_TEMP_DIR + "/" + itemId;

					byte[] encryptedMetadata = fileIO.readSecure(itemDir + "/header.bin");
					VaultCrypto.EncryptedData metadataWrapper =
							VaultCrypto.EncryptedData.fromBytes(encryptedMetadata);
					byte[] metadataPlain = crypto.decrypt(
							metadataWrapper, oldKey, itemId.getBytes()
					);

					VaultItem item = VaultItem.deserializeMetadata(metadataPlain);

					VaultCrypto.EncryptedData encryptedKey =
							VaultCrypto.EncryptedData.fromBytes(item.encryptedKey);
					byte[] itemKey = crypto.decrypt(encryptedKey, oldKey, new byte[0]);

					VaultCrypto.EncryptedData newEncryptedKey = crypto.encrypt(
							itemKey, newKey, new byte[0]
					);

					VaultItem updatedItem = new VaultItem(
							item.id,
							item.type,
							item.name,
							item.createdTimestamp,
							item.modifiedTimestamp,
							item.size,
							item.thumbnailKey,
							item.hasExtraPassword,
							item.extraPasswordSalt,
							item.extraPasswordMemoryKb,
							item.extraPasswordIterations,
							item.extraPasswordParallelism,
							newEncryptedKey.toBytes(),
							item.nonce,
							item.version
					);

					byte[] newMetadataPlain = updatedItem.serializeMetadata();
					VaultCrypto.EncryptedData newEncryptedMetadata = crypto.encrypt(
							newMetadataPlain, newKey, itemId.getBytes()
					);

					fileIO.createDirectory(tempItemDir);
					fileIO.writeSecure(tempItemDir + "/header.bin", newEncryptedMetadata.toBytes());

					byte[] content = null;
					if (fileIO.exists(itemDir + "/content.bin")) {
						content = fileIO.readSecure(itemDir + "/content.bin");
						fileIO.writeSecure(tempItemDir + "/content.bin", content);
					}

					if (content != null) {
						SecureMemory.shred(content);
					}
					SecureMemory.shredAll(itemKey, metadataPlain, newMetadataPlain);

					rekeyedCount++;

				} catch (Exception e) {
					failedItems.add(itemId);
				}
			}

			if (!failedItems.isEmpty()) {
				fileIO.deleteDirectory(ITEMS_TEMP_DIR);
				throw new Exception("Failed to rekey " + failedItems.size() + " items. Rekey aborted, vault unchanged.");
			}

			return true;

		} catch (Exception e) {
			if (fileIO.exists(ITEMS_TEMP_DIR)) {
				fileIO.deleteDirectory(ITEMS_TEMP_DIR);
			}
			throw e;
		}
	}

	private void reconcileRekeyIfNeeded() {
		try {
			boolean headerNew = fileIO.exists(HEADER_NEW_FILE);
			boolean backup = fileIO.exists(ITEMS_BACKUP_DIR);
			boolean temp = fileIO.exists(ITEMS_TEMP_DIR);
			if (!headerNew && !backup && !temp) {
				return;
			}
			java.io.File vaultDir = fileIO.getVaultDir();
			java.io.File items = new java.io.File(vaultDir, ITEMS_DIR);
			java.io.File backupDir = new java.io.File(vaultDir, ITEMS_BACKUP_DIR);
			if (headerNew) {
				if (backup) {
					if (items.exists()) {
						fileIO.deleteDirectory(ITEMS_DIR);
					}
					backupDir.renameTo(items);
				}
				if (fileIO.exists(ITEMS_TEMP_DIR)) {
					fileIO.deleteDirectory(ITEMS_TEMP_DIR);
				}
				fileIO.secureDelete(HEADER_NEW_FILE);
			} else if (backup) {
				syncVaultDirectory();
				deleteRekeyBackup();
				if (temp) {
					fileIO.deleteDirectory(ITEMS_TEMP_DIR);
				}
			} else {
				fileIO.deleteDirectory(ITEMS_TEMP_DIR);
			}
			fileIO.fsyncVaultDir();
		} catch (Exception ignored) {
		}
	}

	private byte[] stripPadding(byte[] raw) {
		if (raw.length < 4) return raw;
		int realLength = ((raw[0] & 0xFF) << 24) | ((raw[1] & 0xFF) << 16)
				| ((raw[2] & 0xFF) << 8) | (raw[3] & 0xFF);
		if (realLength <= 0 || realLength > raw.length - 4) return raw;
		byte[] result = new byte[realLength];
		System.arraycopy(raw, 4, result, 0, realLength);
		return result;
	}

	private void requireUnlocked() {
		if (!vaultExists()) {
			throw new SecurityException("Please create a vault first");
		}
		if (!isUnlocked()) {
			throw new SecurityException(UNLOCK_FIRST);
		}
		updateActivity();
	}

	private void loadVaultHeader() throws IOException {
		if (fileIO.exists(HEADER_FILE)) {
			byte[] headerData = fileIO.readSecure(HEADER_FILE);
			currentHeader = VaultHeader.fromBytes(headerData);
		}
	}

	private Argon2.Argon2Params extraPasswordParams() {
		return Argon2.Argon2Params.getWalletPassword();
	}

	public static final long MAX_EXPORT_FILE_BYTES = 256L * 1024 * 1024;
	public static final int MAX_EXPORT_ITEMS = 10_000;
	public static final int MAX_TEXT_ITEM_BYTES = 1024 * 1024;
	private static final int MAX_EXPORT_METADATA_BYTES = 64 * 1024;
	private static final int MAX_ITEM_NAME_BYTES = 4096;
	private static final int EXPORT_HEADER_BYTES = 56;
	private static final int SEALED_NONCE_BYTES = 12;
	private static final int SEALED_OVERHEAD_BYTES = 32;
	private static final int WRAPPED_KEY_BYTES = SEALED_OVERHEAD_BYTES + 32;
	private static final String IMPORT_STAGING_DIR = "items_import_temp";
	private static final String IMPORT_RECORD_FILE = "moving.bin";
	private static final int IMPORT_RECORD_MARK = 0x5A494D31;

	private volatile long maxExportBytes = MAX_EXPORT_FILE_BYTES;
	private volatile int maxExportItems = MAX_EXPORT_ITEMS;
	private final java.util.concurrent.atomic.AtomicBoolean importRunning =
			new java.util.concurrent.atomic.AtomicBoolean();

	void setExportLimits(long bytes, int items) {
		maxExportBytes = bytes;
		maxExportItems = items;
	}

	static class ImportSteps {

		void afterStagedItem(int staged) {
		}

		void beforeMove(int moved) throws IOException {
		}
	}

	private volatile ImportSteps importSteps = new ImportSteps();

	void setImportSteps(ImportSteps steps) {
		importSteps = steps;
	}

	public static long maxContentBytes(VaultItem.ItemType type) {
		return type == VaultItem.ItemType.NOTE
				|| type == VaultItem.ItemType.PASSWORD
				? MAX_TEXT_ITEM_BYTES : MAX_EXPORT_FILE_BYTES;
	}

	public static final class ExportTooLargeException extends IOException {

		@Nullable
		public final String entryName;

		ExportTooLargeException() {
			this(null);
		}

		ExportTooLargeException(@Nullable String entryName) {
			super("Vault too large for one export file");
			this.entryName = entryName;
		}
	}

	public static final class ImportRefusedException extends IOException {

		public enum Reason {
			NOT_A_BACKUP,
			DAMAGED,
			WRONG_PASSWORD,
			TOO_LARGE,
			NO_MEMORY,
			LOCKED,
			BUSY,
			STORAGE,
			PARTLY_ADDED,
			CANCELLED
		}

		public final Reason reason;

		public ImportRefusedException(Reason reason) {
			super("Vault import refused: " + reason);
			this.reason = reason;
		}
	}

	public static final class ImportResult {

		public final int added;
		public final int alreadyPresent;
		public final int walletItemsSkipped;

		ImportResult(int added, int alreadyPresent, int walletItemsSkipped) {
			this.added = added;
			this.alreadyPresent = alreadyPresent;
			this.walletItemsSkipped = walletItemsSkipped;
		}
	}

	static boolean isWalletData(VaultItem item) {
		return item.type == VaultItem.ItemType.WALLET;
	}

	public byte[] exportVault(@Nullable MasterConfirmation confirmed,
			char[] exportPassword) throws Exception {
		requireUnlocked();

		java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
		java.io.DataOutputStream dos = new java.io.DataOutputStream(baos);

		byte[] exportSalt = new byte[32];
		new SecureRandom().nextBytes(exportSalt);

		if (!redeem(confirmed)) {
			throw new SecurityException(NOT_CONFIRMED);
		}
		char[] normalExportPassword =
				NewPassword.normalForm(exportPassword, MIN_PASSWORD_LENGTH);
		DerivedKey derived;
		try {
			derived = derivePortable(normalExportPassword, exportSalt);
		} finally {
			java.util.Arrays.fill(normalExportPassword, '\0');
		}
		byte[] exportKey = derived.key;
		try {
			dos.writeInt(3);

			dos.writeInt(currentHeader.version);

			dos.write(exportSalt);
			Argon2.Argon2Params params = derived.params;
			dos.writeInt(params.memoryKb);
			dos.writeInt(params.iterations);
			dos.writeInt(params.parallelism);

			List<VaultItem> items = new ArrayList<>();
			for (VaultItem item : listItems()) {
				if (!isWalletData(item)) items.add(item);
			}
			if (items.size() > maxExportItems) {
				throw new ExportTooLargeException();
			}
			dos.writeInt(items.size());

			for (VaultItem item : items) {
				byte[] content = getItemContent(item.id);
				long most = maxContentBytes(item.type);
				if (content.length > most) {
					SecureMemory.shred(content);
					throw new ExportTooLargeException(
							most == MAX_TEXT_ITEM_BYTES ? item.name : null);
				}

				byte[] metadata = item.serializeMetadata();
				byte[] encryptedMetadata = crypto.encrypt(
						metadata, exportKey, EXPORT_META_AAD).toBytes();
				SecureMemory.shred(metadata);
				long withThisItem = (long) baos.size() + 8
						+ encryptedMetadata.length + content.length
						+ SEALED_OVERHEAD_BYTES;
				if (withThisItem > maxExportBytes) {
					SecureMemory.shred(content);
					throw new ExportTooLargeException();
				}
				dos.writeInt(encryptedMetadata.length);
				dos.write(encryptedMetadata);

				VaultCrypto.EncryptedData encryptedContent = crypto.encrypt(
						content, exportKey, item.id.getBytes()
				);
				byte[] encryptedBytes = encryptedContent.toBytes();
				dos.writeInt(encryptedBytes.length);
				dos.write(encryptedBytes);

				SecureMemory.shred(content);
			}

			dos.close();
			return baos.toByteArray();
		} finally {
			SecureMemory.shred(exportKey);
		}
	}

	private static final class ExportReader {

		final byte[] data;
		final boolean sealedMetadata;
		final byte[] salt = new byte[32];
		final Argon2.Argon2Params params;
		final int itemCount;
		private int position;
		int metadataOffset;
		int metadataLength;
		int contentOffset;
		int contentLength;

		ExportReader(byte[] data, long maxBytes, int maxItems)
				throws ImportRefusedException {
			this.data = data;
			if (data.length > maxBytes) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.TOO_LARGE);
			}
			if (data.length < 4) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.NOT_A_BACKUP);
			}
			java.nio.ByteBuffer header = java.nio.ByteBuffer.wrap(data);
			int format = header.getInt();
			if (format != 2 && format != 3) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.NOT_A_BACKUP);
			}
			if (data.length < EXPORT_HEADER_BYTES) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.DAMAGED);
			}
			sealedMetadata = format >= 3;
			header.getInt();
			header.get(salt);
			int memoryKb = header.getInt();
			int iterations = header.getInt();
			int parallelism = header.getInt();
			try {
				Argon2.requireSaneParams(memoryKb, iterations, parallelism);
			} catch (IllegalArgumentException e) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.NOT_A_BACKUP);
			}
			params = new Argon2.Argon2Params(memoryKb, iterations,
					parallelism, 32);
			itemCount = header.getInt();
			if (itemCount < 0 || itemCount > maxItems) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.NOT_A_BACKUP);
			}
			position = EXPORT_HEADER_BYTES;
		}

		void rewind() {
			position = EXPORT_HEADER_BYTES;
		}

		void next() throws ImportRefusedException {
			metadataLength = length(MAX_EXPORT_METADATA_BYTES);
			metadataOffset = position;
			position += metadataLength;
			contentLength = length(Integer.MAX_VALUE);
			contentOffset = position;
			position += contentLength;
		}

		private int length(int max) throws ImportRefusedException {
			if (data.length - position < 4) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.DAMAGED);
			}
			int length = java.nio.ByteBuffer.wrap(data, position, 4).getInt();
			position += 4;
			if (length < 0 || length > max
					|| length > data.length - position) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.DAMAGED);
			}
			return length;
		}

		void walk() throws ImportRefusedException {
			rewind();
			for (int i = 0; i < itemCount; i++) {
				next();
			}
			if (position != data.length) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.DAMAGED);
			}
		}
	}

	public static void requireExportShape(byte[] exportData)
			throws ImportRefusedException {
		new ExportReader(exportData, MAX_EXPORT_FILE_BYTES, MAX_EXPORT_ITEMS)
				.walk();
	}

	static boolean isItemId(String id) {
		if (id.length() != 36) return false;
		for (int i = 0; i < 36; i++) {
			char c = id.charAt(i);
			if (i == 8 || i == 13 || i == 18 || i == 23) {
				if (c != '-') return false;
			} else if ((c < '0' || c > '9') && (c < 'a' || c > 'f')) {
				return false;
			}
		}
		return true;
	}

	@Nullable
	private byte[] openSealed(byte[] data, int offset, int length, byte[] key,
			byte[] associatedData) throws ImportRefusedException {
		if (length < SEALED_OVERHEAD_BYTES
				|| java.nio.ByteBuffer.wrap(data, offset, 4).getInt()
				!= SEALED_NONCE_BYTES) {
			throw new ImportRefusedException(
					ImportRefusedException.Reason.DAMAGED);
		}
		int sealedStart = offset + 4 + SEALED_NONCE_BYTES;
		VaultCrypto.EncryptedData sealed = new VaultCrypto.EncryptedData(
				Arrays.copyOfRange(data, offset + 4, sealedStart),
				Arrays.copyOfRange(data, sealedStart, offset + length));
		try {
			return crypto.decrypt(sealed, key, associatedData);
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static final class Incoming {

		final VaultItem source;
		final String name;

		Incoming(VaultItem source, String name) {
			this.source = source;
			this.name = name;
		}
	}

	private static String strictName(byte[] metadata)
			throws java.nio.charset.CharacterCodingException {
		int length = java.nio.ByteBuffer.wrap(metadata, 40, 4).getInt();
		if (length < 0 || length > MAX_ITEM_NAME_BYTES
				|| length > metadata.length - 44) {
			throw new java.nio.charset.MalformedInputException(4);
		}
		return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(
						java.nio.charset.CodingErrorAction.REPORT)
				.onUnmappableCharacter(
						java.nio.charset.CodingErrorAction.REPORT)
				.decode(java.nio.ByteBuffer.wrap(metadata, 44, length))
				.toString();
	}

	static String storedName(VaultItem source, String name) {
		if (source.hasExtraPassword) return name;
		return com.professor.zerion.android.util.DisplayNames.clean(name);
	}

	private static VaultItem storedItem(VaultItem source, String name,
			long contentLength, byte[] wrappedKey, byte[] nonce) {
		boolean guarded = source.hasExtraPassword;
		long size = guarded
				? Math.max(0, contentLength - SEALED_OVERHEAD_BYTES)
				: contentLength;
		return new VaultItem(source.id, source.type, name,
				source.createdTimestamp, source.modifiedTimestamp, size,
				new byte[0], guarded,
				guarded ? source.extraPasswordSalt : new byte[0],
				source.extraPasswordMemoryKb,
				source.extraPasswordIterations,
				source.extraPasswordParallelism, wrappedKey, nonce,
				guarded ? 2 : 1);
	}

	private static void requireReadsBack(VaultItem item, byte[] written)
			throws ImportRefusedException {
		boolean same;
		try {
			VaultItem read = VaultItem.deserializeMetadata(written);
			same = read.id.equals(item.id) && read.type == item.type
					&& read.name.equals(item.name)
					&& read.createdTimestamp == item.createdTimestamp
					&& read.modifiedTimestamp == item.modifiedTimestamp
					&& read.size == item.size
					&& Arrays.equals(read.thumbnailKey, item.thumbnailKey)
					&& read.hasExtraPassword == item.hasExtraPassword
					&& Arrays.equals(read.extraPasswordSalt,
							item.extraPasswordSalt)
					&& Arrays.equals(read.encryptedKey, item.encryptedKey)
					&& Arrays.equals(read.nonce, item.nonce)
					&& read.version == item.version
					&& (item.version < 2
					|| (read.extraPasswordMemoryKb
					== item.extraPasswordMemoryKb
					&& read.extraPasswordIterations
					== item.extraPasswordIterations
					&& read.extraPasswordParallelism
					== item.extraPasswordParallelism));
		} catch (RuntimeException e) {
			same = false;
		}
		if (!same) {
			throw new ImportRefusedException(
					ImportRefusedException.Reason.DAMAGED);
		}
	}

	@Nullable
	private Incoming incoming(ExportReader in, byte[] exportKey)
			throws ImportRefusedException {
		byte[] metadata;
		if (in.sealedMetadata) {
			metadata = openSealed(in.data, in.metadataOffset,
					in.metadataLength, exportKey, EXPORT_META_AAD);
			if (metadata == null) return null;
		} else {
			metadata = Arrays.copyOfRange(in.data, in.metadataOffset,
					in.metadataOffset + in.metadataLength);
		}
		byte[] written = null;
		try {
			VaultItem item = VaultItem.deserializeMetadata(metadata);
			if (!isItemId(item.id)) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.DAMAGED);
			}
			if (isWalletData(item)) return new Incoming(item, item.name);
			String name = storedName(item, strictName(metadata));
			long contentLength = Math.max(0,
					(long) in.contentLength - SEALED_OVERHEAD_BYTES);
			if (contentLength > maxContentBytes(item.type)) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.TOO_LARGE);
			}
			VaultItem stored = storedItem(item, name, contentLength,
					new byte[WRAPPED_KEY_BYTES],
					new byte[SEALED_NONCE_BYTES]);
			written = stored.serializeMetadata();
			requireReadsBack(stored, written);
			return new Incoming(item, name);
		} catch (RuntimeException
				| java.nio.charset.CharacterCodingException e) {
			throw new ImportRefusedException(
					ImportRefusedException.Reason.DAMAGED);
		} finally {
			SecureMemory.shred(metadata);
			if (written != null) SecureMemory.shred(written);
		}
	}

	private boolean anyMetadataOpens(ExportReader in, byte[] exportKey)
			throws ImportRefusedException {
		if (!in.sealedMetadata) return false;
		in.rewind();
		for (int i = 0; i < in.itemCount; i++) {
			in.next();
			if (in.metadataLength < SEALED_OVERHEAD_BYTES) continue;
			byte[] metadata;
			try {
				metadata = openSealed(in.data, in.metadataOffset,
						in.metadataLength, exportKey, EXPORT_META_AAD);
			} catch (ImportRefusedException e) {
				continue;
			}
			if (metadata != null) {
				SecureMemory.shred(metadata);
				return true;
			}
		}
		return false;
	}

	private boolean exportOpens(ExportReader in, byte[] exportKey,
			ImportRun run) throws ImportRefusedException {
		in.rewind();
		boolean opened = false;
		java.util.Set<String> ids = new java.util.HashSet<>();
		for (int i = 0; i < in.itemCount; i++) {
			run.check();
			in.next();
			Incoming item = incoming(in, exportKey);
			if (item == null) {
				if (opened || anyMetadataOpens(in, exportKey)) {
					throw new ImportRefusedException(
							ImportRefusedException.Reason.DAMAGED);
				}
				return false;
			}
			opened = opened || in.sealedMetadata;
			if (!ids.add(item.source.id)) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.DAMAGED);
			}
			if (isWalletData(item.source)) continue;
			byte[] content = openSealed(in.data, in.contentOffset,
					in.contentLength, exportKey,
					item.source.id.getBytes());
			if (content == null) {
				if (opened) {
					throw new ImportRefusedException(
							ImportRefusedException.Reason.DAMAGED);
				}
				return false;
			}
			opened = true;
			SecureMemory.shred(content);
		}
		return true;
	}

	private byte[] exportKeyFor(ExportReader in, char[] exportPassword,
			ImportRun run) throws ImportRefusedException {
		char[] normal = PasswordNormalizer.normalize(exportPassword);
		char[] legacy = PasswordNormalizer.legacyForm(exportPassword, normal);
		try {
			byte[] opening = openingKey(in, normal, run);
			if (opening == null && legacy != null) {
				opening = openingKey(in, legacy, run);
			}
			if (opening == null) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.WRONG_PASSWORD);
			}
			return opening;
		} finally {
			java.util.Arrays.fill(normal, '\0');
			if (legacy != null) java.util.Arrays.fill(legacy, '\0');
		}
	}

	@Nullable
	private byte[] openingKey(ExportReader in, char[] password,
			ImportRun run) throws ImportRefusedException {
		run.check();
		byte[] exportKey = kdf.derive(password, in.salt, in.params);
		boolean opens = false;
		try {
			opens = exportOpens(in, exportKey, run);
		} finally {
			if (!opens) SecureMemory.shred(exportKey);
		}
		return opens ? exportKey : null;
	}

	public ImportResult importVault(@Nullable MasterConfirmation confirmed,
			byte[] exportData, char[] exportPassword) throws Exception {
		return importVault(confirmed, exportData, exportPassword,
				() -> false);
	}

	public ImportResult importVault(@Nullable MasterConfirmation confirmed,
			byte[] exportData, char[] exportPassword,
			java.util.function.BooleanSupplier cancelled) throws Exception {
		requireUnlocked();
		boolean redeemed = redeem(confirmed);
		if (!redeemed || confirmed == null) {
			throw new SecurityException(NOT_CONFIRMED);
		}
		return importChecked(exportData, exportPassword,
				confirmed.generation, cancelled);
	}

	ImportResult importChecked(byte[] exportData, char[] exportPassword,
			long generation) throws Exception {
		return importChecked(exportData, exportPassword, generation,
				() -> false);
	}

	ImportResult importChecked(byte[] exportData, char[] exportPassword,
			long generation, java.util.function.BooleanSupplier cancelled)
			throws Exception {
		if (!importRunning.compareAndSet(false, true)) {
			throw new ImportRefusedException(
					ImportRefusedException.Reason.BUSY);
		}
		byte[] exportKey = null;
		try {
			ImportRun run = new ImportRun(generation, cancelled);
			ExportReader in = new ExportReader(exportData, maxExportBytes,
					maxExportItems);
			in.walk();
			exportKey = exportKeyFor(in, exportPassword, run);
			return writeImport(in, exportKey, run);
		} catch (OutOfMemoryError e) {
			throw new ImportRefusedException(
					ImportRefusedException.Reason.NO_MEMORY);
		} finally {
			if (exportKey != null) SecureMemory.shred(exportKey);
			importRunning.set(false);
		}
	}

	private final class ImportRun {

		final long generation;
		final java.util.function.BooleanSupplier cancelled;
		@Nullable
		byte[] masterKey;

		ImportRun(long generation,
				java.util.function.BooleanSupplier cancelled) {
			this.generation = generation;
			this.cancelled = cancelled;
		}

		void check() throws ImportRefusedException {
			if (cancelled.getAsBoolean()) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.CANCELLED);
			}
			if (!isUnlocked || lockGeneration.get() != generation) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.LOCKED);
			}
		}

		void enter() throws ImportRefusedException {
			check();
			byte[] key = vaultMasterKey;
			if (key == null) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.LOCKED);
			}
			if (masterKey == null) {
				masterKey = key;
			} else if (masterKey != key) {
				throw new ImportRefusedException(
						ImportRefusedException.Reason.STORAGE);
			}
		}

		boolean mayClean() {
			return isUnlocked && vaultMasterKey != null
					&& lockGeneration.get() == generation;
		}
	}

	private ImportResult writeImport(ExportReader in, byte[] exportKey,
			ImportRun run) throws ImportRefusedException {
		List<String> staged = new ArrayList<>();
		int present = 0;
		int walletItems = 0;
		try {
			synchronized (this) {
				run.enter();
				finishOrDiscardStaging();
				fileIO.createDirectory(IMPORT_STAGING_DIR);
				if (!fileIO.exists(ITEMS_DIR)) {
					fileIO.createDirectory(ITEMS_DIR);
				}
			}
			in.rewind();
			for (int i = 0; i < in.itemCount; i++) {
				run.check();
				in.next();
				Incoming item = incoming(in, exportKey);
				if (item == null || staged.contains(item.source.id)) {
					throw new ImportRefusedException(
							ImportRefusedException.Reason.DAMAGED);
				}
				if (isWalletData(item.source)) {
					walletItems++;
					continue;
				}
				if (fileIO.exists(ITEMS_DIR + "/" + item.source.id)) {
					present++;
					continue;
				}
				byte[] content = openSealed(in.data, in.contentOffset,
						in.contentLength, exportKey,
						item.source.id.getBytes());
				if (content == null) {
					throw new ImportRefusedException(
							ImportRefusedException.Reason.DAMAGED);
				}
				boolean added;
				try {
					added = stageImportedItem(item, content, run);
				} finally {
					SecureMemory.shred(content);
				}
				if (added) {
					staged.add(item.source.id);
					importSteps.afterStagedItem(staged.size());
				} else {
					present++;
				}
			}
			int moved;
			synchronized (this) {
				run.enter();
				moved = staged.isEmpty() ? 0 : commitStaged(staged);
				invalidateCache();
			}
			return new ImportResult(moved,
					present + staged.size() - moved, walletItems);
		} catch (ImportRefusedException e) {
			throw e;
		} catch (Exception e) {
			throw new ImportRefusedException(
					ImportRefusedException.Reason.STORAGE);
		} finally {
			cleanImportStaging(run);
		}
	}

	private boolean stageImportedItem(Incoming incoming, byte[] content,
			ImportRun run) throws Exception {
		VaultItem source = incoming.source;
		byte[] itemKey = crypto.generateKey();
		byte[] padded = null;
		byte[] metadataPlain = null;
		try {
			byte[] sealedContent = crypto.encrypt(content, itemKey,
					incoming.name.getBytes(StandardCharsets.UTF_8))
					.toBytes();
			int padSize = 4096;
			while (padSize < sealedContent.length + 4) padSize *= 2;
			padded = new byte[padSize];
			new SecureRandom().nextBytes(padded);
			padded[0] = (byte) (sealedContent.length >> 24);
			padded[1] = (byte) (sealedContent.length >> 16);
			padded[2] = (byte) (sealedContent.length >> 8);
			padded[3] = (byte) sealedContent.length;
			System.arraycopy(sealedContent, 0, padded, 4,
					sealedContent.length);

			synchronized (this) {
				run.enter();
				if (fileIO.exists(ITEMS_DIR + "/" + source.id)) return false;
				byte[] wrappedKey = crypto.encrypt(itemKey, vaultMasterKey,
						new byte[0]).toBytes();
				VaultItem item = storedItem(source, incoming.name,
						content.length, wrappedKey, crypto.generateNonce());
				metadataPlain = item.serializeMetadata();
				requireReadsBack(item, metadataPlain);

				String stagedDir = IMPORT_STAGING_DIR + "/" + item.id;
				fileIO.createDirectory(stagedDir);
				fileIO.writeSecure(stagedDir + "/content.bin", padded);
				VaultCrypto.EncryptedData sealedMetadata = crypto.encrypt(
						metadataPlain, vaultMasterKey, item.id.getBytes());
				fileIO.writeSecure(stagedDir + "/header.bin",
						sealedMetadata.toBytes());
				updateActivity();
				return true;
			}
		} finally {
			SecureMemory.shred(itemKey);
			if (padded != null) Arrays.fill(padded, (byte) 0);
			if (metadataPlain != null) SecureMemory.shred(metadataPlain);
		}
	}

	private static byte[] importRecord(List<String> ids) {
		java.nio.ByteBuffer out = java.nio.ByteBuffer.allocate(
				8 + 36 * ids.size() + 32);
		out.putInt(IMPORT_RECORD_MARK);
		out.putInt(ids.size());
		for (String id : ids) {
			out.put(id.getBytes(StandardCharsets.US_ASCII));
		}
		try {
			java.security.MessageDigest digest =
					java.security.MessageDigest.getInstance("SHA-256");
			digest.update(out.array(), 0, out.position());
			out.put(digest.digest());
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
		return out.array();
	}

	@Nullable
	private static List<String> readImportRecord(java.io.File staging) {
		java.io.File record = new java.io.File(staging, IMPORT_RECORD_FILE);
		long length = record.length();
		if (!record.isFile() || length < 8 + 36 + 32
				|| length > 8 + 36L * MAX_EXPORT_ITEMS + 32
				|| (length - 40) % 36 != 0) {
			return null;
		}
		try {
			byte[] data = java.nio.file.Files.readAllBytes(record.toPath());
			if (data.length != length) return null;
			java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(data);
			int count = (data.length - 40) / 36;
			if (in.getInt() != IMPORT_RECORD_MARK || in.getInt() != count) {
				return null;
			}
			java.security.MessageDigest digest =
					java.security.MessageDigest.getInstance("SHA-256");
			digest.update(data, 0, data.length - 32);
			if (!java.security.MessageDigest.isEqual(digest.digest(),
					Arrays.copyOfRange(data, data.length - 32,
							data.length))) {
				return null;
			}
			List<String> ids = new ArrayList<>(count);
			byte[] one = new byte[36];
			for (int i = 0; i < count; i++) {
				in.get(one);
				String id = new String(one, StandardCharsets.US_ASCII);
				if (!isItemId(id)) return null;
				ids.add(id);
			}
			return ids;
		} catch (IOException | RuntimeException
				| java.security.NoSuchAlgorithmException e) {
			return null;
		}
	}

	private int commitStaged(List<String> staged) throws IOException {
		java.io.File vaultDir = fileIO.getVaultDir();
		java.io.File items = new java.io.File(vaultDir, ITEMS_DIR);
		java.io.File staging = new java.io.File(vaultDir, IMPORT_STAGING_DIR);
		for (String id : staged) {
			java.io.File dir = new java.io.File(staging, id);
			if (!new java.io.File(dir, "header.bin").isFile()
					|| !new java.io.File(dir, "content.bin").isFile()) {
				throw new IOException("Staged item is missing");
			}
		}
		fileIO.writeSecure(IMPORT_STAGING_DIR + "/" + IMPORT_RECORD_FILE,
				importRecord(staged));
		int moved = 0;
		try {
			for (String id : staged) {
				importSteps.beforeMove(moved);
				java.io.File target = new java.io.File(items, id);
				if (target.exists()) continue;
				if (!new java.io.File(staging, id).renameTo(target)) {
					throw new IOException(
							"Imported item could not be moved into the vault");
				}
				moved++;
			}
		} catch (IOException | RuntimeException e) {
			if (moved == 0 && new java.io.File(staging, IMPORT_RECORD_FILE)
					.delete()) {
				throw e;
			}
			invalidateCache();
			throw new ImportRefusedException(
					ImportRefusedException.Reason.PARTLY_ADDED);
		}
		if (itemsSynced(items)) {
			new java.io.File(staging, IMPORT_RECORD_FILE).delete();
		}
		return moved;
	}

	private static boolean itemsSynced(java.io.File items) {
		for (int attempt = 0; attempt < 2; attempt++) {
			try {
				syncDirectory(items);
				return true;
			} catch (IOException | RuntimeException ignored) {
			}
		}
		return false;
	}

	private boolean stagedItemOpens(String id) {
		byte[] metadataPlain = null;
		byte[] itemKey = null;
		try {
			String dir = IMPORT_STAGING_DIR + "/" + id;
			if (!fileIO.exists(dir + "/content.bin")) return false;
			metadataPlain = crypto.decrypt(VaultCrypto.EncryptedData
					.fromBytes(fileIO.readSecure(dir + "/header.bin")),
					vaultMasterKey, id.getBytes());
			VaultItem item = VaultItem.deserializeMetadata(metadataPlain);
			itemKey = crypto.decrypt(VaultCrypto.EncryptedData.fromBytes(
					item.encryptedKey), vaultMasterKey, new byte[0]);
			return item.id.equals(id) && !isWalletData(item);
		} catch (Exception e) {
			return false;
		} finally {
			if (metadataPlain != null) SecureMemory.shred(metadataPlain);
			if (itemKey != null) SecureMemory.shred(itemKey);
		}
	}

	private void finishOrDiscardStaging() throws IOException {
		java.io.File vaultDir = fileIO.getVaultDir();
		java.io.File staging = new java.io.File(vaultDir, IMPORT_STAGING_DIR);
		if (!staging.exists()) return;
		List<String> ids = readImportRecord(staging);
		if (ids != null) {
			java.io.File items = new java.io.File(vaultDir, ITEMS_DIR);
			if (!items.isDirectory()) fileIO.createDirectory(ITEMS_DIR);
			for (String id : ids) {
				java.io.File from = new java.io.File(staging, id);
				java.io.File to = new java.io.File(items, id);
				if (!from.isDirectory() || to.exists()) continue;
				if (!stagedItemOpens(id)) continue;
				if (!from.renameTo(to)) {
					throw new IOException(
							"Imported item could not be moved into the vault");
				}
			}
			invalidateCache();
			syncDirectory(items);
			if (!new java.io.File(staging, IMPORT_RECORD_FILE).delete()) {
				throw new IOException("Import record could not be removed");
			}
		}
		if (!deletePlainly(staging)) {
			throw new IOException("Import staging could not be removed");
		}
		try {
			fileIO.fsyncVaultDir();
		} catch (IOException | RuntimeException ignored) {
		}
	}

	private void finishInterruptedImportQuietly() {
		try {
			if (vaultMasterKey != null) finishOrDiscardStaging();
		} catch (IOException | RuntimeException ignored) {
		}
	}

	private void cleanImportStaging(ImportRun run) {
		java.io.File staging = new java.io.File(fileIO.getVaultDir(),
				IMPORT_STAGING_DIR);
		java.io.File record = new java.io.File(staging, IMPORT_RECORD_FILE);
		java.io.File[] left = staging.listFiles();
		if (left != null) {
			for (java.io.File one : left) {
				synchronized (this) {
					if (!run.mayClean() || record.exists()) return;
					deletePlainly(one);
				}
			}
		}
		synchronized (this) {
			if (!run.mayClean() || record.exists()) return;
			staging.delete();
		}
	}

	private static boolean deletePlainly(java.io.File file) {
		java.io.File[] inside = file.listFiles();
		if (inside != null) {
			for (java.io.File one : inside) {
				if (!deletePlainly(one)) return false;
			}
		}
		return file.delete() || !file.exists();
	}

	private static void syncDirectory(java.io.File dir) throws IOException {
		java.io.FileDescriptor fd = null;
		try {
			fd = android.system.Os.open(dir.getPath(),
					android.system.OsConstants.O_RDONLY, 0);
			android.system.Os.fsync(fd);
		} catch (android.system.ErrnoException e) {
			throw new IOException("Directory sync failed", e);
		} finally {
			if (fd != null) {
				try {
					android.system.Os.close(fd);
				} catch (android.system.ErrnoException ignored) {
				}
			}
		}
	}
}