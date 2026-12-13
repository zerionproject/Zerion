package org.zerionproject.core.account;

import android.content.Context;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.File;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;
import javax.annotation.concurrent.GuardedBy;

import static org.zerionproject.core.util.IoUtils.deleteFileOrDir;

@NotNullByDefault
public class ProfileManager {

	public static final String DEFAULT_PROFILE_ID = "default";

	private static final String PROFILES_DIR = "profiles";
	private static final String DB_SUBDIR = "db";
	private static final String KEY_SUBDIR = "key";
	private static final String TOR_SUBDIR = "tor";
	private static final String DEVICE_TOR_DIR = "tor";
	private static final String MULTI_PROFILE_MARKER = ".multi";
	private static final String DELETION_MARK = ".deleted";
	private static final String DISPLAY_NAME_FILE = "display_name";
	private static final String PENDING_NAME_FILE = "pending_identity_name";
	private static final String KEY_STATE_FILE = "db.key.state";
	private static final String TEMP_SUFFIX = ".tmp";
	private static final List<String> FILLER_REMOVAL_ORDER =
			Collections.unmodifiableList(java.util.Arrays.asList("db.key",
					"db.key" + TEMP_SUFFIX, "db.key.bak",
					"db.key.bak" + TEMP_SUFFIX, KEY_STATE_FILE,
					KEY_STATE_FILE + TEMP_SUFFIX,
					PENDING_NAME_FILE + TEMP_SUFFIX,
					DISPLAY_NAME_FILE + TEMP_SUFFIX, PENDING_NAME_FILE,
					DISPLAY_NAME_FILE));
	private static final java.util.Set<String> FILLER_FILES =
			Collections.unmodifiableSet(
					new java.util.HashSet<>(FILLER_REMOVAL_ORDER));

	private static final String LEGACY_DB_DIR = "db";
	private static final String LEGACY_KEY_DIR = "key";
	private static final String LEGACY_TOR_DIR = "tor";

	public interface SessionListener {
		void onSessionStarted(String profileId);
	}

	private final Object lock = new Object();
	private final File filesDir;
	private final ProfileMetadataCrypto metadataCrypto;
	private final boolean maintainsStorage;
	private final SecureRandom random = new SecureRandom();
	private final Map<String, long[]> knownKinds = new ConcurrentHashMap<>();

	@GuardedBy("lock")
	private String activeProfileId = DEFAULT_PROFILE_ID;

	@GuardedBy("lock")
	@Nullable
	private String sessionProfileId = null;

	@Nullable
	private volatile SessionListener sessionListener = null;

	public ProfileManager(Context appContext) {
		this(appContext, true);
	}

	public ProfileManager(Context appContext, boolean maintainStorage) {
		this(appContext, maintainStorage, new ProfileMetadataCrypto());
	}

	ProfileManager(Context appContext, boolean maintainStorage,
			ProfileMetadataCrypto metadataCrypto) {
		this.filesDir = appContext.getFilesDir();
		this.metadataCrypto = metadataCrypto;
		this.maintainsStorage = maintainStorage;
		if (!maintainStorage) return;
		migrateLegacyLayoutIfNeeded(appContext);
		moveTorStateOutOfProfiles();
		removeMultiProfileMarker();
		removeProfilesWithoutKeys();
	}

	public String getActiveProfileId() {
		synchronized (lock) {
			return activeProfileId;
		}
	}

	public void setActiveProfileId(String profileId) {
		if (profileId.isEmpty()) {
			throw new IllegalArgumentException("Empty profile id");
		}
		synchronized (lock) {
			if (sessionProfileId != null
					&& !sessionProfileId.equals(profileId)) {
				throw new IllegalStateException("Profile session running");
			}
			activeProfileId = profileId;
		}
	}

	@Nullable
	public String getSessionProfileId() {
		synchronized (lock) {
			return sessionProfileId;
		}
	}

	public void startSession(String profileId) {
		SessionListener listener;
		synchronized (lock) {
			if (sessionProfileId != null) {
				if (!sessionProfileId.equals(profileId)) {
					throw new IllegalStateException(
							"Profile session running");
				}
				return;
			}
			sessionProfileId = profileId;
			activeProfileId = profileId;
			listener = sessionListener;
		}
		if (listener != null) listener.onSessionStarted(profileId);
	}

	public void setSessionListener(@Nullable SessionListener listener) {
		sessionListener = listener;
	}

	public File getProfilesRoot() {
		return new File(filesDir, PROFILES_DIR);
	}

	public File getProfileRoot(String profileId) {
		return new File(getProfilesRoot(), profileId);
	}

	public File getActiveDbDir() {
		return profileSubdir(getActiveProfileId(), DB_SUBDIR);
	}

	public File getActiveKeyDir() {
		return profileSubdir(getActiveProfileId(), KEY_SUBDIR);
	}

	public File getDbDir(String profileId) {
		return profileSubdir(profileId, DB_SUBDIR);
	}

	public File getKeyDir(String profileId) {
		return profileSubdir(profileId, KEY_SUBDIR);
	}

	public File getKeyDirWithoutCreating(String profileId) {
		return new File(getProfileRoot(profileId), KEY_SUBDIR);
	}

	public File getDeviceTorDir() {
		File dir = new File(filesDir, DEVICE_TOR_DIR);
		if (!dir.isDirectory()) dir.mkdirs();
		return dir;
	}

	public File getAppFilesRoot() {
		return filesDir;
	}

	public List<String> listProfileIds() {
		File root = getProfilesRoot();
		if (!root.exists() || !root.isDirectory()) {
			return Collections.emptyList();
		}
		String[] names = root.list();
		if (names == null || names.length == 0) {
			return Collections.emptyList();
		}
		List<String> out = new ArrayList<>(names.length);
		for (String n : names) {
			File p = new File(root, n);
			if (p.isDirectory()) out.add(n);
		}
		Collections.sort(out);
		return out;
	}

	@Nullable
	public List<String> listProfileIdsOrNull() {
		File root = getProfilesRoot();
		if (!root.exists()) return Collections.emptyList();
		if (!root.isDirectory()) return null;
		String[] names = root.list();
		if (names == null) return null;
		List<String> out = new ArrayList<>(names.length);
		for (String n : names) {
			if (new File(root, n).isDirectory()) out.add(n);
		}
		Collections.sort(out);
		return out;
	}

	public boolean maintainsStorage() {
		return maintainsStorage;
	}

	public enum FolderKind {
		PROFILE,
		FILLER,
		UNKNOWN
	}

	public static boolean isUsableProfileName(@Nullable String name) {
		return !FillerMark.startsLikeAMark(name);
	}

	@Nullable
	public static String usableProfileName(String name) {
		if (!FillerMark.startsLikeAMark(name)) return name;
		String rest = FillerMark.withoutLeadingControls(name);
		return rest.isEmpty() ? null : rest;
	}

	public boolean isFiller(String profileId) {
		return kindOf(profileId) == FolderKind.FILLER;
	}

	public FolderKind kindOf(String profileId) {
		return kindOf(profileId, true);
	}

	boolean readsAsFiller(String profileId) {
		return kindOf(profileId, false) == FolderKind.FILLER;
	}

	private FolderKind kindOf(String profileId, boolean mayUseEarlierAnswer) {
		File keyDir = getKeyDirWithoutCreating(profileId);
		File display = new File(keyDir, DISPLAY_NAME_FILE);
		File pending = new File(keyDir, PENDING_NAME_FILE);
		boolean hasDisplay = display.isFile();
		boolean hasPending = pending.isFile();
		if (cannotBeAFiller(profileId)) {
			knownKinds.remove(profileId);
			return FolderKind.PROFILE;
		}
		long[] stamp = {hasDisplay ? 1 : 0, display.length(),
				display.lastModified(), hasPending ? 1 : 0, pending.length(),
				pending.lastModified(), 0};
		long[] seen = knownKinds.get(profileId);
		if (mayUseEarlierAnswer && seen != null && sameStamp(seen, stamp)) {
			return seen[6] == 1 ? FolderKind.FILLER : FolderKind.PROFILE;
		}
		FolderKind kind = readKind(hasDisplay ? display : pending,
				hasDisplay && hasPending ? pending : null);
		if (kind == FolderKind.UNKNOWN) {
			knownKinds.remove(profileId);
		} else {
			stamp[6] = kind == FolderKind.FILLER ? 1 : 0;
			knownKinds.put(profileId, stamp);
		}
		return kind;
	}

	private static boolean sameStamp(long[] seen, long[] stamp) {
		for (int i = 0; i < 6; i++) {
			if (seen[i] != stamp[i]) return false;
		}
		return true;
	}

	private FolderKind readKind(File first, @Nullable File second) {
		String value;
		try {
			value = metadataCrypto.readWithoutWriting(first);
			if (!FillerMark.isMark(value)) return FolderKind.PROFILE;
			if (second != null
					&& !value.equals(metadataCrypto.readWithoutWriting(
					second))) {
				return FolderKind.PROFILE;
			}
			return FolderKind.FILLER;
		} catch (ProfileMetadataCrypto.KeyUnavailableException
				| RuntimeException e) {
			return FolderKind.UNKNOWN;
		}
	}

	private static boolean holdsOnlyFillerFiles(File root) {
		File[] top = root.listFiles();
		if (top == null) return false;
		for (File f : top) {
			if (f.getName().equals(DB_SUBDIR)) {
				String[] inside = f.list();
				if (!f.isDirectory() || inside == null || inside.length != 0) {
					return false;
				}
			} else if (f.getName().equals(KEY_SUBDIR)) {
				File[] inside = f.listFiles();
				if (!f.isDirectory() || inside == null) return false;
				for (File k : inside) {
					if (!k.isFile() || !FILLER_FILES.contains(k.getName())) {
						return false;
					}
				}
			} else {
				return false;
			}
		}
		return true;
	}

	private boolean cannotBeAFiller(String profileId) {
		File keyDir = getKeyDirWithoutCreating(profileId);
		boolean hasDisplay = new File(keyDir, DISPLAY_NAME_FILE).isFile();
		boolean hasPending = new File(keyDir, PENDING_NAME_FILE).isFile();
		boolean keyed = hasKeyFiles(profileId)
				|| new File(keyDir, KEY_STATE_FILE).exists();
		return !holdsOnlyFillerFiles(getProfileRoot(profileId))
				|| (!hasDisplay && !hasPending)
				|| (keyed && !(hasDisplay && hasPending));
	}

	public boolean aProfileHoldsAKey() {
		List<String> ids = listProfileIds();
		for (String id : ids) {
			if (hasKeyFiles(id) && cannotBeAFiller(id)) return true;
		}
		for (String id : ids) {
			if (hasKeyFiles(id) && kindOf(id) != FolderKind.FILLER) {
				return true;
			}
		}
		return false;
	}

	public boolean anyFolderHoldsAKey() {
		for (String id : listProfileIds()) {
			if (hasKeyFiles(id)) return true;
		}
		return false;
	}

	public List<String> listProfileIdsWithoutFillers() {
		List<String> all = listProfileIds();
		List<String> out = new ArrayList<>(all.size());
		for (String id : all) {
			if (kindOf(id) != FolderKind.FILLER) out.add(id);
		}
		return out;
	}

	public List<String> listFillerIds() {
		List<String> all = listProfileIds();
		List<String> out = new ArrayList<>(all.size());
		for (String id : all) {
			if (kindOf(id) == FolderKind.FILLER) out.add(id);
		}
		return out;
	}

	boolean markNewFiller(String profileId) {
		if (!profileExists(profileId) || hasKeyFiles(profileId)) {
			return false;
		}
		String mark = FillerMark.create(random);
		return writeFillerMark(profileId, mark) && readsAsFiller(profileId);
	}

	private boolean writeFillerMark(String profileId, String mark) {
		File keyDir = getKeyDir(profileId);
		try {
			metadataCrypto.writeEncrypted(
					new File(keyDir, PENDING_NAME_FILE), mark);
			metadataCrypto.writeEncrypted(
					new File(keyDir, DISPLAY_NAME_FILE), mark);
			return true;
		} catch (java.io.IOException | RuntimeException e) {
			return false;
		}
	}

	boolean fillerIsWhole(String profileId) {
		File keyDir = getKeyDirWithoutCreating(profileId);
		if (holdsATempFile(keyDir)) return false;
		if (!new File(keyDir, PENDING_NAME_FILE).isFile()
				|| !getDisplayNameFile(profileId).isFile()) {
			return false;
		}
		byte[] primary = readSmallFile(getDbKeyFile(profileId));
		byte[] backup = readSmallFile(getDbKeyBackupFile(profileId));
		byte[] state = readSmallFile(new File(keyDir, KEY_STATE_FILE));
		if (primary == null || backup == null || state == null
				|| primary.length == 0) {
			return false;
		}
		if (!java.util.Arrays.equals(primary, backup)) return false;
		String expected = AccountManagerImpl.keyState(new String(primary,
				java.nio.charset.StandardCharsets.UTF_8));
		return expected.equals(new String(state,
				java.nio.charset.StandardCharsets.UTF_8));
	}

	private static boolean holdsATempFile(File keyDir) {
		String[] names = keyDir.list();
		if (names == null) return true;
		for (String name : names) {
			if (name.endsWith(TEMP_SUFFIX)) return true;
		}
		return false;
	}

	@Nullable
	private static byte[] readSmallFile(File f) {
		if (!f.isFile() || f.length() > MAX_LEGACY_METADATA_BYTES) return null;
		try {
			return java.nio.file.Files.readAllBytes(f.toPath());
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
	}

	boolean removeFiller(String profileId) {
		synchronized (lock) {
			if (profileId.equals(sessionProfileId)) return false;
		}
		if (!readsAsFiller(profileId)) return false;
		return discardFillerFolder(profileId);
	}

	boolean discardFillerFolder(String profileId) {
		knownKinds.remove(profileId);
		File root = getProfileRoot(profileId);
		File keyDir = new File(root, KEY_SUBDIR);
		for (String name : FILLER_REMOVAL_ORDER) {
			File f = new File(keyDir, name);
			if (f.isFile()) deleteFillerFile(f);
			if (f.exists()) return false;
		}
		keyDir.delete();
		new File(root, DB_SUBDIR).delete();
		root.delete();
		return !root.exists();
	}

	void deleteFillerFile(File f) {
		secureWipeRecursive(f);
	}

	public boolean profileExists(String profileId) {
		return getProfileRoot(profileId).isDirectory();
	}

	public boolean hasKeyFiles(String profileId) {
		return getDbKeyFile(profileId).exists()
				|| getDbKeyBackupFile(profileId).exists();
	}

	public File getDbKeyFile(String profileId) {
		return new File(getKeyDirWithoutCreating(profileId), "db.key");
	}

	public File getDbKeyBackupFile(String profileId) {
		return new File(getKeyDirWithoutCreating(profileId), "db.key.bak");
	}

	public File getLockoutFile() {
		return new File(filesDir, "login.lockout");
	}

	public File getPasswordCheckLockoutFile() {
		return new File(filesDir, "password.check.lockout");
	}

	private File getLastActiveProfileFile() {
		return new File(filesDir, "last_active_profile");
	}

	@Nullable
	public String readLastActiveProfileId() {
		File f = getLastActiveProfileFile();
		if (!f.exists()) return null;
		try {
			return metadataCrypto.readEncrypted(f);
		} catch (ProfileMetadataCrypto.KeyUnavailableException e) {
			return null;
		}
	}

	public void writeLastActiveProfileId(String profileId) {
		try {
			metadataCrypto.writeEncrypted(getLastActiveProfileFile(),
					profileId);
		} catch (java.io.IOException ignored) {
		}
	}

	public void forgetLastActiveProfileId(String profileId) {
		if (!profileId.equals(readLastActiveProfileId())) return;
		File f = getLastActiveProfileFile();
		if (f.exists()) f.delete();
	}

	public File getDisplayNameFile(String profileId) {
		return new File(getKeyDirWithoutCreating(profileId),
				DISPLAY_NAME_FILE);
	}

	public boolean writeDisplayName(String profileId, String name) {
		if (!isUsableProfileName(name)) return false;
		if (!profileExists(profileId)) return false;
		getKeyDir(profileId);
		File f = getDisplayNameFile(profileId);
		try {
			metadataCrypto.writeEncrypted(f, name);
			return f.exists() && f.length() > 0;
		} catch (java.io.IOException e) {
			return false;
		}
	}

	@Nullable
	public String readDisplayName(String profileId) {
		File f = getDisplayNameFile(profileId);
		if (!f.exists()) return null;
		String decrypted;
		try {
			decrypted = metadataCrypto.readEncrypted(f);
		} catch (ProfileMetadataCrypto.KeyUnavailableException e) {
			return null;
		}
		if (decrypted != null) {
			return isReadableText(decrypted) ? decrypted : null;
		}
		String legacy = readLegacyPlaintext(f);
		if (legacy == null) return null;
		writeDisplayName(profileId, legacy);
		return legacy;
	}

	static boolean isReadableText(@Nullable String s) {
		if (s == null || s.isEmpty()) return false;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == 0xFFFD) return false;
			if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') return false;
		}
		return true;
	}

	public void writeEncryptedMetaFile(String profileId, String fileName,
			String value) throws java.io.IOException {
		if (!isUsableProfileName(value)) {
			throw new java.io.IOException("Value not allowed");
		}
		if (!profileExists(profileId)) {
			throw new java.io.IOException("No such profile");
		}
		File f = new File(getKeyDir(profileId), fileName);
		metadataCrypto.writeEncrypted(f, value);
	}

	@Nullable
	public String readEncryptedMetaFile(String profileId, String fileName) {
		File f = new File(getKeyDirWithoutCreating(profileId), fileName);
		if (!f.exists()) return null;
		String decrypted;
		try {
			decrypted = metadataCrypto.readEncrypted(f);
		} catch (ProfileMetadataCrypto.KeyUnavailableException e) {
			return null;
		}
		if (decrypted != null) return decrypted;
		String legacy = readLegacyPlaintext(f);
		if (legacy == null) return null;
		try {
			metadataCrypto.writeEncrypted(f, legacy);
		} catch (java.io.IOException ignored) {
		}
		return legacy;
	}

	public void deleteMetaFile(String profileId, String fileName) {
		File f = new File(getKeyDirWithoutCreating(profileId), fileName);
		if (f.exists()) f.delete();
	}

	void deleteProfileMetadataKey() {
		metadataCrypto.deleteKey();
	}

	static final int MAX_LEGACY_METADATA_BYTES = 64 * 1024;
	static final int MIN_SEALED_METADATA_BYTES = 28;

	@Nullable
	static String legacyPlaintextLine(byte[] all) {
		if (all.length == 0 || all.length > MAX_LEGACY_METADATA_BYTES) {
			return null;
		}
		String text = new String(all, java.nio.charset.StandardCharsets.UTF_8);
		if (all.length >= MIN_SEALED_METADATA_BYTES && !isReadableText(text)) {
			return null;
		}
		int newline = text.indexOf('\n');
		String line = text;
		if (newline >= 0) {
			if (newline != text.length() - 1) return null;
			line = text.substring(0, newline);
		}
		if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
		if (line.indexOf('\r') >= 0) return null;
		return isReadableText(line) ? line : null;
	}

	@Nullable
	private String readLegacyPlaintext(File f) {
		if (f.length() > MAX_LEGACY_METADATA_BYTES) return null;
		byte[] all;
		try {
			all = java.nio.file.Files.readAllBytes(f.toPath());
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
		return legacyPlaintextLine(all);
	}

	public String generateProfileId() {
		return java.util.UUID.randomUUID().toString();
	}

	public boolean createProfileDir(String profileId) {
		File root = getProfileRoot(profileId);
		if (root.exists()) return false;
		if (!root.mkdirs()) return false;
		getDbDir(profileId);
		getKeyDir(profileId);
		return true;
	}

	public void secureWipeProfile(String profileId) {
		File root = getProfileRoot(profileId);
		if (!root.exists()) return;
		secureWipeRecursive(root);
	}

	public void markForDeletion(String profileId) {
		File root = getProfileRoot(profileId);
		if (!root.isDirectory()) return;
		try {
			LoginThrottle.writeDurably(new File(root, DELETION_MARK),
					new byte[0]);
		} catch (java.io.IOException | RuntimeException ignored) {
		}
	}

	private static boolean markedForDeletion(File dir) {
		return new File(dir, DELETION_MARK).exists();
	}

	public void shredProfileKeys(String profileId) {
		File keyDir = getKeyDirWithoutCreating(profileId);
		if (keyDir.exists()) secureWipeRecursive(keyDir);
	}

	private void secureWipeRecursive(File f) {
		if (f.isDirectory()) {
			File[] children = f.listFiles();
			if (children != null) {
				for (File c : children) secureWipeRecursive(c);
			}

			f.delete();
			return;
		}
		try {
			long len = f.length();
			if (len > 0 && len < 200L * 1024 * 1024) {
				try (java.io.RandomAccessFile raf =
						new java.io.RandomAccessFile(f, "rw")) {
					byte[] zeroes = new byte[8192];
					long written = 0;
					while (written < len) {
						int chunk = (int) Math.min(zeroes.length,
								len - written);
						raf.write(zeroes, 0, chunk);
						written += chunk;
					}
					raf.getFD().sync();
				}
			}
		} catch (java.io.IOException ignored) {
		}

		f.delete();
	}

	private File profileSubdir(String profileId, String name) {
		File root = getProfileRoot(profileId);
		File dir = new File(root, name);
		if (!dir.isDirectory() && root.isDirectory()) {
			dir.mkdirs();
		}
		return dir;
	}

	private void moveTorStateOutOfProfiles() {
		File legacy = new File(getProfileRoot(DEFAULT_PROFILE_ID), TOR_SUBDIR);
		if (!legacy.isDirectory()) return;
		File device = new File(filesDir, DEVICE_TOR_DIR);
		if (!device.exists() && legacy.renameTo(device)) return;
		deleteFileOrDir(legacy);
	}

	private void removeMultiProfileMarker() {
		File marker = new File(getProfilesRoot(), MULTI_PROFILE_MARKER);
		if (marker.exists()) marker.delete();
	}

	private boolean anyProfileHasKeyFiles() {
		File[] dirs = getProfilesRoot().listFiles();
		if (dirs == null) return false;
		for (File dir : dirs) {
			if (dir.isDirectory() && hasKeyFiles(dir.getName())) return true;
		}
		return false;
	}

	private void removeProfilesWithoutKeys() {
		File[] dirs = getProfilesRoot().listFiles();
		if (dirs == null) return;
		List<File> keyless = new ArrayList<>();
		for (File dir : dirs) {
			if (dir.isDirectory() && !markedForDeletion(dir)
					&& !hasKeyFiles(dir.getName())) {
				keyless.add(dir);
			}
		}
		boolean aProfileHasKeys =
				!keyless.isEmpty() && aProfileHasKeys(dirs);
		for (File dir : dirs) {
			if (!dir.isDirectory()) continue;
			if (markedForDeletion(dir)) {
				secureWipeRecursive(dir);
				continue;
			}
			if (!hasKeyFiles(dir.getName())) {
				if (!containsAnyFile(dir)) {
					secureWipeRecursive(dir);
				} else if (readsAsFiller(dir.getName())) {
					discardFillerFolder(dir.getName());
				} else if (aProfileHasKeys) {
					secureWipeRecursive(dir);
				}
				continue;
			}
			File tor = new File(dir, TOR_SUBDIR);
			if (tor.isDirectory() && !containsAnyFile(tor)) {
				deleteFileOrDir(tor);
			}
		}
	}

	private boolean aProfileHasKeys(File[] dirs) {
		for (File dir : dirs) {
			if (dir.isDirectory() && !markedForDeletion(dir)
					&& hasKeyFiles(dir.getName())
					&& kindOf(dir.getName()) == FolderKind.PROFILE) {
				return true;
			}
		}
		return false;
	}

	private static boolean containsAnyFile(File dir) {
		File[] children = dir.listFiles();
		if (children == null) return true;
		for (File c : children) {
			if (!c.isDirectory() || containsAnyFile(c)) return true;
		}
		return false;
	}

	private void migrateLegacyLayoutIfNeeded(Context appContext) {
		File profilesRoot = getProfilesRoot();
		if (profilesRoot.exists() && anyProfileHasKeyFiles()) return;

		File legacyDb = appContext.getDir(LEGACY_DB_DIR, Context.MODE_PRIVATE);
		File legacyKey = appContext.getDir(LEGACY_KEY_DIR,
				Context.MODE_PRIVATE);
		File legacyTor = appContext.getDir(LEGACY_TOR_DIR,
				Context.MODE_PRIVATE);

		boolean haveLegacyData = legacyDbHasContents(legacyDb)
				|| legacyDbHasContents(legacyKey)
				|| legacyDbHasContents(legacyTor);

		if (!haveLegacyData) {

			profilesRoot.mkdirs();
			return;
		}

		File targetRoot = new File(profilesRoot, DEFAULT_PROFILE_ID);

		targetRoot.mkdirs();

		moveIfPresent(legacyDb, new File(targetRoot, DB_SUBDIR));
		moveIfPresent(legacyKey, new File(targetRoot, KEY_SUBDIR));
		moveIfPresent(legacyTor, new File(targetRoot, TOR_SUBDIR));
	}

	private boolean legacyDbHasContents(File dir) {
		if (!dir.exists() || !dir.isDirectory()) return false;
		String[] entries = dir.list();
		return entries != null && entries.length > 0;
	}

	private void moveIfPresent(File src, File dst) {
		if (!src.exists()) return;
		if (src.isDirectory() && dst.isDirectory()) {
			File[] children = src.listFiles();
			if (children == null) return;
			for (File child : children) {
				moveIfPresent(child, new File(dst, child.getName()));
			}
			src.delete();
			return;
		}
		if (dst.exists()) return;
		if (src.renameTo(dst)) return;
		copyTreeBestEffort(src, dst);
	}

	private void copyTreeBestEffort(File src, File dst) {
		if (src.isDirectory()) {

			dst.mkdirs();
			File[] children = src.listFiles();
			if (children == null) return;
			for (File child : children) {
				copyTreeBestEffort(child, new File(dst, child.getName()));
			}

			src.delete();
		} else {
			if (dst.exists()) return;
			File part = new File(dst.getPath() + ".part");
			try (java.io.FileInputStream in = new java.io.FileInputStream(src);
					java.io.FileOutputStream out =
							new java.io.FileOutputStream(part)) {
				byte[] buf = new byte[8192];
				int n;
				while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
				out.getFD().sync();
			} catch (java.io.IOException e) {
				part.delete();
				return;
			}
			if (!part.renameTo(dst)) {
				part.delete();
				return;
			}
			src.delete();
		}
	}
}
