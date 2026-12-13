package org.zerionproject.core.account;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import org.jmock.Expectations;
import org.jmock.Mockery;
import org.jmock.api.Invocation;
import org.jmock.lib.action.CustomAction;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.KeyStrengthener;
import org.zerionproject.core.api.crypto.KeyStrengthenerException;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.db.DatabaseConfig;
import org.zerionproject.core.api.identity.IdentityManager;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nullable;

import static org.zerionproject.core.api.crypto.DecryptionResult.INVALID_PASSWORD;
import static org.zerionproject.core.api.crypto.DecryptionResult.KEY_STRENGTHENER_ERROR;
import static org.zerionproject.core.util.StringUtils.toHexString;

final class ProfileTestDevice {

	private static final AtomicInteger DEVICES = new AtomicInteger();

	final File testDir;
	final File filesDir;
	final AtomicInteger derivations = new AtomicInteger();
	private final Mockery context;
	private final Context appContext;
	private final Application app;
	private final IdentityManager identityManager;
	private final SharedPreferences prefs;
	private final CryptoComponent crypto;
	private final SecureRandom random = new SecureRandom();
	private final java.util.Set<String> unusableKeystoreKeys =
			java.util.concurrent.ConcurrentHashMap.newKeySet();
	final MetadataKeys metadataKeys = new MetadataKeys();
	final AtomicInteger fillersBuilt = new AtomicInteger();
	private final Map<String, Integer> generations =
			new ConcurrentHashMap<>();
	private final Map<String, Integer> strengthenerKeys =
			new ConcurrentHashMap<>();
	final List<Runnable> queuedTopUps = new java.util.ArrayList<>();
	@Nullable
	GenerationKeys strengthener = null;
	@Nullable
	volatile String failingWrite = null;
	final AtomicInteger failedWrites = new AtomicInteger();

	private void failIfAsked(File target) throws IOException {
		if (!target.getName().equals(failingWrite)) return;
		failedWrites.incrementAndGet();
		Files.write(new File(target.getParentFile(),
				target.getName() + ".tmp").toPath(), new byte[] {1, 2, 3});
		throw new IOException("no space left on device");
	}

	ProfileManager newProfileManagerWithFailingWrites() {
		return new PlainMetadataProfileManager(appContext, true,
				metadataKeys) {
			@Override
			boolean markNewFiller(String profileId) {
				String failing = failingWrite;
				File keyDir = getKeyDir(profileId);
				File pending = new File(keyDir, "pending_identity_name");
				File display = new File(keyDir, "display_name");
				try {
					if (pending.getName().equals(failing)) {
						failIfAsked(pending);
					}
					if (display.getName().equals(failing)) {
						new ProfileMetadataCrypto(metadataKeys).writeEncrypted(
								pending, FillerMark.create(random));
						failIfAsked(display);
					}
				} catch (IOException e) {
					return false;
				}
				return super.markNewFiller(profileId);
			}
		};
	}

	static final class MetadataKeys
			implements ProfileMetadataCrypto.KeyProvider {

		private final Map<String, javax.crypto.SecretKey> keys =
				new ConcurrentHashMap<>();
		volatile boolean unusable = false;
		final Set<String> unusableAliases = ConcurrentHashMap.newKeySet();
		final AtomicInteger uses = new AtomicInteger();

		@Override
		@Nullable
		public javax.crypto.SecretKey get(String alias, boolean create)
				throws java.security.GeneralSecurityException {
			uses.incrementAndGet();
			if (unusable || unusableAliases.contains(alias)) {
				throw new java.security.GeneralSecurityException(
						"keystore unusable");
			}
			javax.crypto.SecretKey k = keys.get(alias);
			if (k != null || !create) return k;
			javax.crypto.KeyGenerator gen =
					javax.crypto.KeyGenerator.getInstance("AES");
			gen.init(256);
			k = gen.generateKey();
			keys.put(alias, k);
			return k;
		}

		void lose() {
			keys.clear();
		}
	}

	static final class SimulatedStop extends Error {
		SimulatedStop() {
			super("simulated stop");
		}
	}

	static final class GenerationKeys implements KeyStrengthener {

		private final Map<Integer, Integer> keys = new java.util.TreeMap<>();
		private int made = 0;
		int current = 0;
		boolean refuseNew = false;
		boolean aliasListingLost = false;
		boolean replacesExistingKeys = false;
		boolean givesNoHigherNumber = false;
		int listsOnlyUpTo = Integer.MAX_VALUE;
		final Set<Integer> absentToLookups = new TreeSet<>();

		@Override
		public synchronized boolean isInitialised() {
			return keys.containsKey(LEGACY_GENERATION);
		}

		@Override
		public synchronized SecretKey strengthenKey(SecretKey k) {
			if (!keys.containsKey(LEGACY_GENERATION)) {
				keys.put(LEGACY_GENERATION, ++made);
			}
			return k;
		}

		@Override
		public synchronized void discardKeyBeforeFirstAccount() {
			keys.clear();
			current = 0;
		}

		private int newestListed() {
			int newest = 0;
			if (aliasListingLost) return newest;
			for (int g : keys.keySet()) {
				if (g <= listsOnlyUpTo) newest = Math.max(newest, g);
			}
			return newest;
		}

		@Override
		public synchronized int currentGeneration() {
			if (current == 0) {
				int newest = newestListed();
				current = newest >= 1 ? newest : 1;
			}
			return current;
		}

		@Override
		public synchronized void rereadCurrentGeneration() {
			int newest = newestListed();
			if (newest > current) current = newest;
		}

		@Override
		public synchronized boolean isInitialised(int generation) {
			return keys.containsKey(generation)
					&& !absentToLookups.contains(generation);
		}

		@Override
		public synchronized SecretKey strengthenKey(SecretKey k,
				int generation) {
			if (!keys.containsKey(generation)
					|| absentToLookups.contains(generation)) {
				keys.put(generation, ++made);
			}
			return k;
		}

		@Override
		public synchronized boolean startNewGeneration() {
			if (refuseNew) return false;
			if (givesNoHigherNumber) return true;
			int next = Math.max(newestListed(), currentGeneration()) + 1;
			if (keys.containsKey(next) && !replacesExistingKeys) return false;
			keys.put(next, ++made);
			current = next;
			return true;
		}

		@Override
		public synchronized void retainGenerations(Set<Integer> inUse) {
			if (aliasListingLost) return;
			int keep = currentGeneration();
			keys.keySet().removeIf(g -> g <= listsOnlyUpTo && g != keep
					&& !inUse.contains(g));
		}

		synchronized Set<Integer> liveGenerations() {
			return new TreeSet<>(keys.keySet());
		}

		@Nullable
		synchronized Integer keyOf(int generation) {
			return keys.get(generation);
		}

		synchronized void startAgainWithoutAnAliasListing() {
			current = 0;
			aliasListingLost = true;
		}

		synchronized void startAgainWithAListingUpTo(int generation) {
			current = 0;
			listsOnlyUpTo = generation;
		}

		synchronized void startAgainWithAWholeListing() {
			current = 0;
			aliasListingLost = false;
			listsOnlyUpTo = Integer.MAX_VALUE;
		}

		synchronized void listEveryAliasAgainInTheSameProcess() {
			aliasListingLost = false;
			listsOnlyUpTo = Integer.MAX_VALUE;
		}
	}

	ProfileTestDevice(Mockery context, File testDir) {
		this.context = context;
		this.testDir = testDir;
		this.filesDir = new File(testDir, "files");
		int n = DEVICES.incrementAndGet();
		this.appContext = context.mock(Context.class, "device-context-" + n);
		this.app = context.mock(Application.class, "device-app-" + n);
		this.identityManager = context.mock(IdentityManager.class,
				"device-identity-" + n);
		this.prefs = context.mock(SharedPreferences.class,
				"device-prefs-" + n);
		this.crypto = (CryptoComponent) Proxy.newProxyInstance(
				CryptoComponent.class.getClassLoader(),
				new Class<?>[] {CryptoComponent.class},
				(proxy, method, args) -> {
					switch (method.getName()) {
						case "encryptWithPassword":
							derivations.incrementAndGet();
							byte[] sealed =
									seal((byte[]) args[0], (char[]) args[1]);
							if (args[2] != null) {
								KeyStrengthener s = (KeyStrengthener) args[2];
								int g = s.currentGeneration();
								s.strengthenKey(new SecretKey(
										new byte[SecretKey.LENGTH]), g);
								generations.put(toHexString(sealed), g);
								if (s instanceof GenerationKeys) {
									strengthenerKeys.put(toHexString(sealed),
											((GenerationKeys) s).keyOf(g));
								}
							}
							return sealed;
						case "decryptWithPassword":
							derivations.incrementAndGet();
							if (unusableKeystoreKeys.contains(
									toHexString((byte[]) args[0]))) {
								throw new DecryptionException(
										KEY_STRENGTHENER_ERROR);
							}
							Integer sealedUnder = generations.get(
									toHexString((byte[]) args[0]));
							if (sealedUnder != null && (args[2] == null
									|| !((KeyStrengthener) args[2])
									.isInitialised(sealedUnder))) {
								throw new DecryptionException(
										KEY_STRENGTHENER_ERROR);
							}
							Integer sealedWith = strengthenerKeys.get(
									toHexString((byte[]) args[0]));
							if (sealedWith != null && !sealedWith.equals(
									((GenerationKeys) args[2])
											.keyOf(sealedUnder))) {
								throw new DecryptionException(INVALID_PASSWORD);
							}
							return open((byte[]) args[0], (char[]) args[1]);
						case "passwordCiphertextWithoutKey":
							fillersBuilt.incrementAndGet();
							byte[] unopenable = new byte[8 + (Integer) args[0]];
							random.nextBytes(unopenable);
							if (args[1] != null) {
								KeyStrengthener named = (KeyStrengthener) args[1];
								int current = named.currentGeneration();
								if (!named.isInitialised(current)) {
									throw new KeyStrengthenerException(
											new IllegalStateException());
								}
								generations.put(toHexString(unopenable),
										current);
							}
							return unopenable;
						case "strengtheningGeneration":
							Integer inHeader = generations.get(
									toHexString((byte[]) args[0]));
							return inHeader == null ? -1 : inHeader;
						case "isEncryptedWithStrengthenedKey":
							return true;
						case "isEncryptedWithLegacyKdf":
							return false;
						case "generateSecretKey":
							byte[] k = new byte[SecretKey.LENGTH];
							random.nextBytes(k);
							return new SecretKey(k);
						default:
							throw new UnsupportedOperationException(
									method.getName());
					}
				});
		context.checking(new Expectations() {{
			allowing(appContext).getFilesDir();
			will(returnValue(filesDir));
			allowing(appContext).getDir(with(any(String.class)),
					with(any(int.class)));
			will(new CustomAction("app dir") {
				@Override
				public Object invoke(Invocation invocation) {
					File d = new File(testDir,
							"app_" + invocation.getParameter(0));
					d.mkdirs();
					return d;
				}
			});
			allowing(app).getApplicationContext();
			will(returnValue(app));
			allowing(identityManager).createIdentity(with(any(String.class)));
			allowing(identityManager).registerIdentity(with(any(
					org.zerionproject.core.api.identity.Identity.class)));
		}});
		new File(filesDir, "profiles").mkdirs();
	}

	private static byte[] tag(char[] password) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			return Arrays.copyOf(md.digest(new String(password)
					.getBytes(StandardCharsets.UTF_8)), 8);
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}

	private static byte[] seal(byte[] plaintext, char[] password) {
		byte[] t = tag(password);
		byte[] out = new byte[t.length + plaintext.length];
		System.arraycopy(t, 0, out, 0, t.length);
		System.arraycopy(plaintext, 0, out, t.length, plaintext.length);
		return out;
	}

	private static byte[] open(byte[] ciphertext, char[] password)
			throws DecryptionException {
		byte[] t = tag(password);
		if (ciphertext.length < t.length || !Arrays.equals(t,
				Arrays.copyOf(ciphertext, t.length))) {
			throw new DecryptionException(INVALID_PASSWORD);
		}
		return Arrays.copyOfRange(ciphertext, t.length, ciphertext.length);
	}

	ProfileManager newProfileManager() {
		return new PlainMetadataProfileManager(appContext, true,
				metadataKeys);
	}

	ProfileManager newProfileManagerOutsideTheMainProcess() {
		return new PlainMetadataProfileManager(appContext, false,
				metadataKeys);
	}

	ProfileManager newSealingProfileManager() {
		return new ProfileManager(appContext, true,
				new ProfileMetadataCrypto(metadataKeys));
	}

	AndroidAccountManager restart() {
		queuedTopUps.clear();
		AndroidAccountManager restarted = newAccountManager();
		runQueuedTopUps();
		return restarted;
	}

	void runQueuedTopUps() {
		while (!queuedTopUps.isEmpty()) queuedTopUps.remove(0).run();
	}

	ProfileManager newProfileManagerThatStopsARemovalAfter(int files) {
		AtomicInteger deleted = new AtomicInteger();
		return new PlainMetadataProfileManager(appContext, true,
				metadataKeys) {
			@Override
			void deleteFillerFile(File f) {
				if (deleted.getAndIncrement() >= files) {
					throw new SimulatedStop();
				}
				super.deleteFillerFile(f);
			}
		};
	}

	ProfileManager newProfileManagerThatCannotRemove(Set<String> ids) {
		return new PlainMetadataProfileManager(appContext, true,
				metadataKeys) {
			@Override
			boolean removeFiller(String profileId) {
				if (ids.contains(profileId)) return false;
				return super.removeFiller(profileId);
			}
		};
	}

	java.util.SortedMap<String, String> contentsOf(String id)
			throws IOException {
		java.util.SortedMap<String, String> out = new java.util.TreeMap<>();
		java.nio.file.Path root = profileDir(id).toPath();
		try (java.util.stream.Stream<java.nio.file.Path> walk =
				Files.walk(root)) {
			for (java.nio.file.Path p : (Iterable<java.nio.file.Path>)
					walk::iterator) {
				String name = root.relativize(p).toString()
						.replace('\\', '/');
				File f = p.toFile();
				if (f.isDirectory()) {
					out.put(name, "folder@" + f.lastModified());
				} else {
					byte[] bytes = Files.readAllBytes(p);
					out.put(name, bytes.length + ":" + toHexString(sha256(
							bytes)) + "@" + f.lastModified());
				}
			}
		}
		return out;
	}

	java.util.SortedMap<String, Long> shapeOf(String id)
			throws IOException {
		java.util.SortedMap<String, Long> out = new java.util.TreeMap<>();
		java.nio.file.Path root = profileDir(id).toPath();
		try (java.util.stream.Stream<java.nio.file.Path> walk =
				Files.walk(root)) {
			for (java.nio.file.Path p : (Iterable<java.nio.file.Path>)
					walk::iterator) {
				String name = root.relativize(p).toString()
						.replace('\\', '/');
				File f = p.toFile();
				out.put(name, f.isDirectory() ? -1L : f.length());
			}
		}
		return out;
	}

	private static byte[] sha256(byte[] bytes) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(bytes);
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}

	List<String> folderIds() {
		return newProfileManagerOutsideTheMainProcess().listProfileIds();
	}

	List<String> profileIds() {
		return newProfileManagerOutsideTheMainProcess()
				.listProfileIdsWithoutFillers();
	}

	List<String> fillerIds() {
		return newProfileManagerOutsideTheMainProcess().listFillerIds();
	}

	@Nullable
	Integer generationOf(String id) throws IOException {
		String hex = new String(Files.readAllBytes(keyFile(id).toPath()),
				StandardCharsets.UTF_8).trim();
		return generations.get(hex);
	}

	ProfileManager newProfileManagerThatCannotAddProfiles() {
		return new PlainMetadataProfileManager(appContext, true,
				metadataKeys) {
			@Override
			public boolean createProfileDir(String profileId) {
				return false;
			}
		};
	}

	AndroidAccountManager newAccountManager() {
		return newAccountManager(newProfileManager());
	}

	AndroidAccountManager newAccountManager(ProfileManager profiles) {
		return newAccountManager(profiles, null);
	}

	AndroidAccountManager newAccountManager(ProfileManager profiles,
			@Nullable java.util.function.LongSupplier clock) {
		DatabaseConfig config = new DatabaseConfig() {
			@Override
			public File getDatabaseDirectory() {
				return profiles.getActiveDbDir();
			}

			@Override
			public File getDatabaseKeyDirectory() {
				return profiles.getActiveKeyDir();
			}

			@Override
			@Nullable
			public KeyStrengthener getKeyStrengthener() {
				return strengthener;
			}
		};
		AndroidAccountManager made = new AndroidAccountManager(config,
				crypto, identityManager, prefs, app, profiles,
				LockoutStores.plaintext()) {
			@Override
			protected LoginThrottle createLoginThrottle(File ignored) {
				if (clock == null) {
					return LoginThrottle.inFile(profiles.getLockoutFile(),
							LoginThrottle.SIGN_IN);
				}
				return new LoginThrottle(
						LoginThrottle.fileStore(profiles.getLockoutFile()),
						clock, () -> "boot", LoginThrottle.SIGN_IN);
			}

			@Override
			protected LoginThrottle createPasswordCheckThrottle() {
				return LoginThrottle.inFile(
						profiles.getPasswordCheckLockoutFile(),
						AndroidAccountManager.PASSWORD_CHECK);
			}

			@Override
			protected void writeKeyFile(File f, byte[] bytes)
					throws IOException {
				failIfAsked(f);
				super.writeKeyFile(f, bytes);
			}
		};
		made.scheduleFillerTopUp(queuedTopUps::add);
		return made;
	}

	void addProfile(String id, String password) throws IOException {
		File keyDir = new File(new File(filesDir, "profiles/" + id), "key");
		if (!keyDir.isDirectory() && !keyDir.mkdirs()) {
			throw new IOException("key dir");
		}
		new File(new File(filesDir, "profiles/" + id), "db").mkdirs();
		byte[] key = new byte[SecretKey.LENGTH];
		random.nextBytes(key);
		String hex = toHexString(seal(key, password.toCharArray()));
		byte[] bytes = hex.getBytes(StandardCharsets.UTF_8);
		Files.write(new File(keyDir, "db.key").toPath(), bytes);
		Files.write(new File(keyDir, "db.key.bak").toPath(), bytes);
		Files.write(new File(keyDir, "db.key.state").toPath(),
				AccountManagerImpl.keyState(hex)
						.getBytes(StandardCharsets.UTF_8));
	}

	void loseKeystoreKeyOf(String id) throws IOException {
		String hex = new String(Files.readAllBytes(keyFile(id).toPath()),
				StandardCharsets.UTF_8).trim();
		unusableKeystoreKeys.add(hex);
	}

	File keyFile(String id) {
		return new File(filesDir, "profiles/" + id + "/key/db.key");
	}

	File profileDir(String id) {
		return new File(filesDir, "profiles/" + id);
	}

	private static class PlainMetadataProfileManager
			extends ProfileManager {

		PlainMetadataProfileManager(Context appContext,
				boolean maintainStorage, MetadataKeys keys) {
			super(appContext, maintainStorage,
					new ProfileMetadataCrypto(keys));
		}

		private static void write(File f, String value) throws IOException {
			Files.write(f.toPath(), value.getBytes(StandardCharsets.UTF_8));
		}

		@Nullable
		private static String read(File f) {
			if (!f.isFile()) return null;
			try {
				return new String(Files.readAllBytes(f.toPath()),
						StandardCharsets.UTF_8);
			} catch (IOException e) {
				return null;
			}
		}

		@Override
		public boolean writeDisplayName(String profileId, String name) {
			if (!profileExists(profileId)) return false;
			getKeyDir(profileId);
			try {
				write(getDisplayNameFile(profileId), name);
				return true;
			} catch (IOException e) {
				return false;
			}
		}

		@Override
		@Nullable
		public String readDisplayName(String profileId) {
			return read(getDisplayNameFile(profileId));
		}

		@Override
		public void writeEncryptedMetaFile(String profileId, String fileName,
				String value) throws IOException {
			if (!profileExists(profileId)) throw new IOException("profile");
			write(new File(getKeyDir(profileId), fileName), value);
		}

		@Override
		@Nullable
		public String readEncryptedMetaFile(String profileId,
				String fileName) {
			return read(new File(getKeyDirWithoutCreating(profileId),
					fileName));
		}

		@Override
		@Nullable
		public String readLastActiveProfileId() {
			return read(new File(getAppFilesRoot(), "last_active_profile"));
		}

		@Override
		public void writeLastActiveProfileId(String profileId) {
			try {
				write(new File(getAppFilesRoot(), "last_active_profile"),
						profileId);
			} catch (IOException ignored) {
			}
		}
	}
}
