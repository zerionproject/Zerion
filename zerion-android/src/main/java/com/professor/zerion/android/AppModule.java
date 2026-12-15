package com.professor.zerion.android;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.StrictMode;

import com.professor.zerion.android.security.ZerionEncryptedPrefs;

import com.vanniktech.emoji.RecentEmoji;

import org.zerionproject.core.api.FeatureFlags;
import org.zerionproject.core.api.crypto.KeyStrengthener;
import org.zerionproject.core.api.db.DatabaseConfig;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.api.lifecycle.IoExecutor;
import com.professor.zerion.android.mesh.MeshController;
import com.professor.zerion.android.mesh.MeshManager;
import com.professor.zerion.android.mesh.MeshMessageRouter;
import org.zerionproject.core.crypto.async.MeshBundleStore;
import org.zerionproject.core.api.plugin.PluginConfig;
import org.zerionproject.core.api.plugin.TorControlPort;
import org.zerionproject.core.api.plugin.TorDirectory;
import org.zerionproject.core.api.plugin.TorSocksPort;
import org.zerionproject.core.api.plugin.TransportId;
import org.zerionproject.core.api.plugin.duplex.DuplexPluginFactory;
import org.zerionproject.core.api.plugin.simplex.SimplexPluginFactory;
import org.zerionproject.transport.ZtpDuplexPluginFactory;
import org.zerionproject.transport.i2p.I2pDuplexPluginFactory;
import com.professor.zerion.android.account.DozeHelperModule;
import com.professor.zerion.android.account.LockManagerImpl;
import com.professor.zerion.android.account.SetupModule;
import com.professor.zerion.android.contact.ContactListModule;
import com.professor.zerion.android.introduction.IntroductionModule;
import com.professor.zerion.android.login.LoginModule;
import com.professor.zerion.android.navdrawer.NavDrawerModule;
import org.zerionproject.core.account.AndroidAccountManager;
import org.zerionproject.core.account.ProfileManager;
import org.zerionproject.core.api.account.AccountManager;
import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.security.SecurityManager;
import com.professor.zerion.android.security.AntiForensics;
import com.professor.zerion.android.settings.SettingsModule;
import com.professor.zerion.android.test.TestAvatarCreatorImpl;
import com.professor.zerion.android.util.TorPortManager;
import com.professor.zerion.android.viewmodel.ViewModelModule;
import com.professor.zerion.android.api.AndroidNotificationManager;
import com.professor.zerion.android.api.DozeWatchdog;
import com.professor.zerion.android.api.LockManager;
import com.professor.zerion.android.api.NetworkUsageMetrics;
import com.professor.zerion.android.api.ScreenFilterMonitor;
import org.zerionproject.app.api.test.TestAvatarCreator;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.File;
import java.lang.annotation.Retention;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;
import javax.inject.Qualifier;
import javax.inject.Singleton;

import dagger.Module;
import dagger.Provides;

import static java.lang.annotation.RetentionPolicy.RUNTIME;

import static android.content.Context.MODE_PRIVATE;
import static android.os.Build.VERSION.SDK_INT;
import static java.util.Arrays.asList;
import static com.professor.zerion.android.TestingConstants.IS_DEBUG_BUILD;

@Module(includes = {
		SetupModule.class,
		DozeHelperModule.class,
		LoginModule.class,
		NavDrawerModule.class,
		ViewModelModule.class,
		SettingsModule.class,
		ContactListModule.class,
		IntroductionModule.class,
})
public class AppModule {

	@Qualifier
	@Retention(RUNTIME)
	public @interface SecurePrefs {}

	@Qualifier
	@Retention(RUNTIME)
	public @interface UiPrefs {}

	@Qualifier
	@Retention(RUNTIME)
	public @interface ProfilePrefs {}

	public static final String PREF_POST_UPDATE_NOTICE_PENDING =
			"post_update_notice_v20002_pending";

	public static SharedPreferences getUiPrefs() {
		return SecurePrefsHolder.getUiPrefs();
	}

	public static SharedPreferences getUiPrefsOrNull() {
		return SecurePrefsHolder.getUiPrefsOrNull();
	}

	public static boolean isSecureStorageFailed() {
		return SecurePrefsHolder.initFailed
				|| com.professor.zerion.android.security.ZerionEncryptedPrefs
						.isStorageFailed();
	}

	public static boolean isSecureStorageFailed(Context ctx) {
		SecurePrefsHolder.ensureInitialized(ctx);
		return isSecureStorageFailed();
	}

	static class SecurePrefsHolder {
		private static volatile SharedPreferences securePrefs;
		private static volatile SharedPreferences uiPrefs;
		private static volatile boolean initFailed = false;
		private static final Object lock = new Object();

		static void initialize(Application app) {
			synchronized (lock) {
				if (securePrefs == null || initFailed) {
					initializeInternal(app);
				}
			}
		}

		static void ensureInitialized(Context ctx) {
			if (securePrefs != null && !initFailed) return;
			Context app = ctx.getApplicationContext();
			if (app instanceof Application) {
				initializeWithStrictModeBypass((Application) app);
			}
		}

		static void resetForTests() {
			synchronized (lock) {
				securePrefs = null;
				uiPrefs = null;
				initFailed = false;
			}
		}

		static void initializeWithStrictModeBypass(Application app) {
			synchronized (lock) {
				if (securePrefs == null || initFailed) {
					StrictMode.ThreadPolicy oldPolicy = StrictMode.getThreadPolicy();
					StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder(oldPolicy)
							.permitDiskReads()
							.permitDiskWrites()
							.permitCustomSlowCalls()
							.build());
					try {
						initializeInternal(app);
					} finally {
						StrictMode.setThreadPolicy(oldPolicy);
					}
				}
			}
		}

		private static void initializeInternal(Application app) {
			Context ctx = app.getApplicationContext();
			boolean upgradedFromAndroidX = androidXMasterKeyExists();
			initFailed = false;
			try {
				securePrefs = ZerionEncryptedPrefs.create(ctx, "secure_prefs");
				uiPrefs = ZerionEncryptedPrefs.create(ctx, "ui_prefs");
			} catch (RuntimeException e) {
				initFailed = true;
				securePrefs = new FailClosedPrefs();
				uiPrefs = new FailClosedPrefs();
				return;
			}
			if (upgradedFromAndroidX
					&& !uiPrefs.contains(PREF_POST_UPDATE_NOTICE_PENDING)) {
				uiPrefs.edit()
						.putBoolean(PREF_POST_UPDATE_NOTICE_PENDING, true)
						.apply();
			}
		}

		private static boolean androidXMasterKeyExists() {
			try {
				java.security.KeyStore ks = java.security.KeyStore
						.getInstance("AndroidKeyStore");
				ks.load(null);
				return ks.containsAlias("_androidx_security_master_key_");
			} catch (Throwable ignored) {
				return false;
			}
		}

		static SharedPreferences getSecurePrefs() {
			if (securePrefs == null) {
				throw new IllegalStateException("SecurePrefs not initialized");
			}
			return securePrefs;
		}

		public static SharedPreferences getUiPrefs() {
			if (uiPrefs == null) {
				throw new IllegalStateException("UiPrefs not initialized");
			}
			return uiPrefs;
		}

		static SharedPreferences getUiPrefsOrNull() {
			return uiPrefs;
		}
	}

	private static final class FailClosedPrefs implements SharedPreferences {
		@Override
		public java.util.Map<String, ?> getAll() {
			return java.util.Collections.emptyMap();
		}

		@Override
		@javax.annotation.Nullable
		public String getString(String key,
				@javax.annotation.Nullable String defValue) {
			return defValue;
		}

		@Override
		@javax.annotation.Nullable
		public java.util.Set<String> getStringSet(String key,
				@javax.annotation.Nullable java.util.Set<String> defValues) {
			return defValues;
		}

		@Override
		public int getInt(String key, int defValue) {
			return defValue;
		}

		@Override
		public long getLong(String key, long defValue) {
			return defValue;
		}

		@Override
		public float getFloat(String key, float defValue) {
			return defValue;
		}

		@Override
		public boolean getBoolean(String key, boolean defValue) {
			return defValue;
		}

		@Override
		public boolean contains(String key) {
			return false;
		}

		@Override
		public Editor edit() {
			return new Editor() {
				@Override
				public Editor putString(String k,
						@javax.annotation.Nullable String v) {
					return this;
				}

				@Override
				public Editor putStringSet(String k,
						@javax.annotation.Nullable java.util.Set<String> v) {
					return this;
				}

				@Override
				public Editor putInt(String k, int v) {
					return this;
				}

				@Override
				public Editor putLong(String k, long v) {
					return this;
				}

				@Override
				public Editor putFloat(String k, float v) {
					return this;
				}

				@Override
				public Editor putBoolean(String k, boolean v) {
					return this;
				}

				@Override
				public Editor remove(String k) {
					return this;
				}

				@Override
				public Editor clear() {
					return this;
				}

				@Override
				public boolean commit() {
					return false;
				}

				@Override
				public void apply() {
				}
			};
		}

		@Override
		public void registerOnSharedPreferenceChangeListener(
				OnSharedPreferenceChangeListener listener) {
		}

		@Override
		public void unregisterOnSharedPreferenceChangeListener(
				OnSharedPreferenceChangeListener listener) {
		}
	}

	static class EagerSingletons {
		@Inject
		Application application;
		@Inject
		AndroidNotificationManager androidNotificationManager;
		@Inject
		ScreenFilterMonitor screenFilterMonitor;
		@Inject
		NetworkUsageMetrics networkUsageMetrics;
		@Inject
		DozeWatchdog dozeWatchdog;
		@Inject
		LockManager lockManager;
		@Inject
		RecentEmoji recentEmoji;
		@Inject
		com.professor.zerion.android.contact.add.remote.OwnLinkPrefsMigration
				.Registration ownLinkPrefsMigration;
		@Inject
		com.professor.zerion.android.vault.PreferencesMigration preferencesMigration;
		@Inject
		com.professor.zerion.android.profile.ProfileStorage profileStorage;
		@Inject
		com.professor.zerion.android.navdrawer.TorPublishTracker torPublishTracker;
		@Inject
		com.professor.zerion.android.contact.request.OutdatedPeers outdatedPeers;
		@Inject
		com.professor.zerion.android.update.UpdateChecker updateChecker;
		@Inject
		com.professor.zerion.android.update.BridgeListUpdater
				bridgeListUpdater;
		@Inject
		com.professor.zerion.android.conversation.DeletedContentEvictor
				deletedContentEvictor;
		@Inject
		com.professor.zerion.android.flightdeck.FavouriteLinks favouriteLinks;

		@Inject
		void init() {
			SecurePrefsHolder.initialize(application);
			if (ProcessRole.isMain(application)) {
				preferencesMigration.migrateVaultSettingsIfNeeded();
			}
		}
	}

	private final Application application;

	public AppModule(Application application) {
		this.application = application;
	}

	public static AndroidComponent getAndroidComponent(Context ctx) {
		ZerionApplication app = (ZerionApplication) ctx.getApplicationContext();
		return app.getApplicationComponent();
	}

	@Provides
	@Singleton
	Application providesApplication() {
		return application;
	}

	@Provides
	@Singleton
	Context provideContext() {
		return application.getApplicationContext();
	}

	@Provides
	@Singleton
	ProfileManager provideProfileManager(Application app) {
		StrictMode.ThreadPolicy oldPolicy = StrictMode.allowThreadDiskReads();
		try {
			StrictMode.allowThreadDiskWrites();
			return new ProfileManager(app.getApplicationContext(),
					ProcessRole.isMain(app));
		} finally {
			StrictMode.setThreadPolicy(oldPolicy);
		}
	}

	@Provides
	@Singleton
	AccountManager provideAccountManager(AndroidAccountManager am) {
		return am;
	}

	@Provides
	@Singleton
	DatabaseConfig provideDatabaseConfig(ProfileManager profileManager) {
		StrictMode.ThreadPolicy oldPolicy = StrictMode.allowThreadDiskReads();
		try {
			StrictMode.allowThreadDiskWrites();
			KeyStrengthener keyStrengthener = SDK_INT >= 23
					? new AndroidKeyStrengthener() : null;
			return new AndroidDatabaseConfig(profileManager, keyStrengthener);
		} finally {
			StrictMode.setThreadPolicy(oldPolicy);
		}
	}

	@Provides
	@Singleton
	@TorDirectory
	File provideTorDirectory(ProfileManager profileManager) {
		StrictMode.ThreadPolicy oldPolicy = StrictMode.allowThreadDiskReads();
		try {
			StrictMode.allowThreadDiskWrites();
			return profileManager.getDeviceTorDir();
		} finally {
			StrictMode.setThreadPolicy(oldPolicy);
		}
	}

	@Provides
	@Singleton
	TorPortManager provideTorPortManager(Application app,
			@SecurePrefs SharedPreferences securePrefs) {
		File prefsDir = new File(app.getApplicationInfo().dataDir,
				"shared_prefs");
		File oldFile = new File(prefsDir, "zerion_tor_ports.xml");
		if (oldFile.exists()) {
			app.getSharedPreferences("zerion_tor_ports", MODE_PRIVATE)
					.edit().clear().commit();
			oldFile.delete();
		}
		return new TorPortManager(securePrefs);
	}

	@Provides
	@Singleton
	@TorSocksPort
	int provideTorSocksPort(TorPortManager portManager) {
		int port = portManager.getSocksPort();
		return IS_DEBUG_BUILD ? port + 2 : port;
	}

	@Provides
	@Singleton
	@org.zerionproject.core.api.plugin.TorSocksPath
	File provideTorSocksPath(Application app, @TorDirectory File torDir) {
		StrictMode.ThreadPolicy oldPolicy = StrictMode.allowThreadDiskReads();
		try {
			StrictMode.allowThreadDiskWrites();
			File dir = new File(app.getFilesDir(), "zs");
			if (!dir.isDirectory() && !dir.mkdirs()) {
				throw new IllegalStateException("socket directory");
			}
			String name;
			try {
				java.security.MessageDigest md =
						java.security.MessageDigest.getInstance("SHA-256");
				byte[] h = md.digest(torDir.getAbsolutePath()
						.getBytes(java.nio.charset.StandardCharsets.UTF_8));
				name = org.zerionproject.core.util.StringUtils.toHexString(h)
						.substring(0, 12).toLowerCase(java.util.Locale.US);
			} catch (java.security.NoSuchAlgorithmException e) {
				throw new IllegalStateException(e);
			}
			return new File(dir, name);
		} finally {
			StrictMode.setThreadPolicy(oldPolicy);
		}
	}

	@Provides
	@Singleton
	com.professor.zerion.android.vault.net.TorSocksGate provideTorSocksGate(
			org.zerionproject.core.socks.TorSocksConnector connector) {
		com.professor.zerion.android.vault.net.TorSockets.install(connector);
		try {
			return new com.professor.zerion.android.vault.net.TorSocksGate(
					connector, com.professor.zerion.android.vault.wallet.xmr
							.XmrTorIsolation::isProcessSecret);
		} catch (java.io.IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@Provides
	@Singleton
	@TorControlPort
	int provideTorControlPort(TorPortManager portManager) {
		int port = portManager.getControlPort();
		return IS_DEBUG_BUILD ? port + 2 : port;
	}

	@Provides
	@Singleton
	PluginConfig providePluginConfig(ZtpDuplexPluginFactory ztp,
			I2pDuplexPluginFactory i2p,
			com.professor.zerion.android.contact.add.nearby.ble
					.BluetoothKeyAgreementPluginFactory bt,
			FeatureFlags featureFlags) {
		@NotNullByDefault
		PluginConfig pluginConfig = new PluginConfig() {

			@Override
			public Collection<DuplexPluginFactory> getDuplexFactories() {
				if (featureFlags.shouldEnableI2p()) {
					return java.util.Arrays.<DuplexPluginFactory>asList(ztp,
							i2p, bt);
				}
				return java.util.Arrays.<DuplexPluginFactory>asList(ztp, bt);
			}

			@Override
			public Collection<SimplexPluginFactory> getSimplexFactories() {
				return Collections.emptyList();
			}

			@Override
			public boolean shouldPoll() {
				return false;
			}

			@Override
			public Map<TransportId, List<TransportId>> getTransportPreferences() {
				return Collections.emptyMap();
			}
		};
		return pluginConfig;
	}

	@Provides
	TestAvatarCreator provideTestAvatarCreator(
			TestAvatarCreatorImpl testAvatarCreator) {
		return testAvatarCreator;
	}

	@Provides
	@Singleton
	@SecurePrefs
	SharedPreferences provideSecurePreferences(Application app) {
		if (SecurePrefsHolder.securePrefs != null) {
			return SecurePrefsHolder.securePrefs;
		}
		SecurePrefsHolder.initializeWithStrictModeBypass(app);
		return SecurePrefsHolder.getSecurePrefs();
	}

	@Provides
	@Singleton
	@UiPrefs
	SharedPreferences provideUiPreferences(Application app) {
		if (SecurePrefsHolder.uiPrefs != null) {
			return SecurePrefsHolder.uiPrefs;
		}
		SecurePrefsHolder.initializeWithStrictModeBypass(app);
		return SecurePrefsHolder.getUiPrefs();
	}

	@Provides
	@Singleton
	SharedPreferences provideSharedPreferences(@SecurePrefs SharedPreferences securePrefs) {
		return securePrefs;
	}

	@Provides
	@Singleton
	org.zerionproject.tor.TorStateStore provideTorStateStore(Application app,
			org.zerionproject.transport.TorStateSettingsStore profileStore) {
		return new com.professor.zerion.android.security.DeviceTorStateStore(
				app, profileStore);
	}

	@Provides
	@Singleton
	org.zerionproject.core.account.LockoutStores provideLockoutStores(
			Application app) {
		return new com.professor.zerion.android.security
				.EncryptedLockoutStores(app);
	}

	@Provides
	@ProfilePrefs
	SharedPreferences provideProfilePreferences(
			com.professor.zerion.android.profile.ProfileStorage storage) {
		return storage.preferences();
	}

	@Provides
	@Singleton
	VaultManager provideVaultManager(Context context,
			com.professor.zerion.android.profile.ProfileStorage storage,
			org.zerionproject.core.account.LockoutStores lockoutStores) {
		StrictMode.ThreadPolicy oldPolicy = StrictMode.getThreadPolicy();
		StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder(oldPolicy)
				.permitDiskReads()
				.permitDiskWrites()
				.build());
		try {
			VaultManager vault =
					new VaultManager(context, storage.vaultLocation());
			vault.setLockoutStores(lockoutStores);
			return vault;
		} finally {
			StrictMode.setThreadPolicy(oldPolicy);
		}
	}

	@Provides
	@Singleton
	com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager
			provideXmrWalletManager(Context context, VaultManager vaultManager,
			com.professor.zerion.android.vault.wallet.WalletStore walletStore,
			com.professor.zerion.android.vault.net.TorSocksGate gate,
			com.professor.zerion.android.profile.ProfileStorage storage) {
		com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager m =
				new com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager(
						storage.walletContext(), vaultManager, walletStore,
						new com.professor.zerion.android.vault.wallet.xmr
								.NativeMoneroEngine());
		m.setTorSocksPort(gate.port());
		m.reloadNodeConfig();
		return m;
	}

	@Provides
	@Singleton
	com.professor.zerion.android.vault.wallet.eth.EthWalletManager
			provideEthWalletManager(VaultManager vaultManager,
			com.professor.zerion.android.vault.wallet.WalletStore walletStore,
			com.professor.zerion.android.vault.net.TorSocksGate gate) {
		return new com.professor.zerion.android.vault.wallet.eth.EthWalletManager(
				vaultManager, walletStore, gate::port);
	}

	@Provides
	com.professor.zerion.android.vault.wallet.WalletFileWiper
			provideWalletFileWiper(
			com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager
					manager) {
		return manager;
	}

	@Provides
	@Singleton
	SecurityManager provideSecurityManager(Application app,
			@UiPrefs SharedPreferences uiPrefs) {
		return new SecurityManager(app, uiPrefs);
	}

	@Provides
	@Singleton
	AntiForensics provideAntiForensics(Application app) {
		return new AntiForensics(app);
	}

	@Provides
	@Singleton
	AndroidNotificationManager provideAndroidNotificationManager(
			LifecycleManager lifecycleManager, EventBus eventBus,
			AndroidNotificationManagerImpl notificationManager) {
		lifecycleManager.registerService(notificationManager);
		eventBus.addListener(notificationManager);
		return notificationManager;
	}

	@Provides
	@Singleton
	ScreenFilterMonitor provideScreenFilterMonitor(
			LifecycleManager lifecycleManager,
			ScreenFilterMonitorImpl screenFilterMonitor) {
		if (SDK_INT <= 29) {
			lifecycleManager.registerService(screenFilterMonitor);
		}
		return screenFilterMonitor;
	}

	@Provides
	@Singleton
	NetworkUsageMetrics provideNetworkUsageMetrics(
			LifecycleManager lifecycleManager) {
		NetworkUsageMetricsImpl networkUsageMetrics = new NetworkUsageMetricsImpl();
		lifecycleManager.registerService(networkUsageMetrics);
		return networkUsageMetrics;
	}

	@Provides
	@Singleton
	DozeWatchdog provideDozeWatchdog(LifecycleManager lifecycleManager) {
		DozeWatchdogImpl dozeWatchdog = new DozeWatchdogImpl(application);
		lifecycleManager.registerService(dozeWatchdog);
		return dozeWatchdog;
	}

	@Provides
	@Singleton
	com.professor.zerion.android.conversation.DeletedContentEvictor
			provideDeletedContentEvictor(EventBus eventBus,
			com.professor.zerion.android.conversation.voice.VoiceChunkAssembler
					voiceAssembler,
			org.zerionproject.core.api.system.AndroidExecutor
					androidExecutor) {
		com.professor.zerion.android.conversation.DeletedContentEvictor
				evictor = new com.professor.zerion.android.conversation
				.DeletedContentEvictor(voiceAssembler,
				() -> androidExecutor.runOnUiThread(() ->
						com.bumptech.glide.Glide.get(application)
								.clearMemory()));
		eventBus.addListener(evictor);
		return evictor;
	}

	@Provides
	@Singleton
	LockManager provideLockManager(LifecycleManager lifecycleManager,
			EventBus eventBus, LockManagerImpl lockManager) {
		lifecycleManager.registerService(lockManager);
		eventBus.addListener(lockManager);
		return lockManager;
	}

	@Provides
	@Singleton
	com.professor.zerion.android.contact.add.remote.OwnLinkPrefsMigration
			.Registration provideOwnLinkPrefsMigration(
			LifecycleManager lifecycleManager,
			com.professor.zerion.android.contact.add.remote
					.OwnLinkPrefsMigration migration) {
		lifecycleManager.registerOpenDatabaseHook(migration);
		return new com.professor.zerion.android.contact.add.remote
				.OwnLinkPrefsMigration.Registration();
	}

	@Provides
	@Singleton
	RecentEmoji provideRecentEmoji(LifecycleManager lifecycleManager,
			RecentEmojiImpl recentEmoji) {
		lifecycleManager.registerOpenDatabaseHook(recentEmoji);
		return recentEmoji;
	}

	@Provides
	@Singleton
	MeshManager provideMeshManager(Context context, CryptoComponent crypto,
			IdentityManager identityManager, DatabaseComponent db,
			SettingsManager settingsManager, Clock clock,
			MeshMessageRouter router,
			com.professor.zerion.android.mesh.BluetoothNameGuard nameGuard,
			org.briarproject.android.dontkillmelib.wakelock
					.AndroidWakeLockManager wakeLocks,
			org.zerionproject.core.api.system.TaskScheduler scheduler,
			com.professor.zerion.android.mesh.MeshLinkKeys linkKeys,
			org.zerionproject.core.api.connection.TrafficMeter trafficMeter) {
		MeshManager manager = new MeshManager(context, crypto,
				identityManager, db, settingsManager, clock, router,
				nameGuard, wakeLocks, scheduler);
		manager.setTrafficMeter(trafficMeter);
		manager.setLinkKeys(linkKeys);
		manager.setSenderLinkKeys(linkKeys);
		return manager;
	}

	@Provides
	@Singleton
	com.professor.zerion.android.mesh.BluetoothNameGuard
			provideBluetoothNameGuard(Context context,
			SettingsManager settingsManager,
			@IoExecutor java.util.concurrent.Executor ioExecutor) {
		return new com.professor.zerion.android.mesh.BluetoothNameGuard(
				context, settingsManager, ioExecutor);
	}

	@Provides
	@Singleton
	MeshBundleStore provideMeshBundleStore(SettingsManager settingsManager,
			org.zerionproject.core.api.contact.ContactManager contactManager) {
		MeshBundleStore store =
				new MeshBundleStore(settingsManager, contactManager);
		contactManager.registerContactHook(store);
		return store;
	}

	@Provides
	@Singleton
	org.zerionproject.core.crypto.async.MeshSeenStore provideMeshSeenStore(
			SettingsManager settingsManager) {
		return new org.zerionproject.core.crypto.async.MeshSeenStore(
				settingsManager);
	}

	@Provides
	@Singleton
	MeshController provideMeshController(LifecycleManager lifecycleManager,
			Context context, MeshManager meshManager,
			SettingsManager settingsManager,
			@IoExecutor java.util.concurrent.Executor ioExecutor,
			javax.inject.Provider<com.professor.zerion.android.mesh
					.MeshTextSender> textSenderProvider,
			com.professor.zerion.android.mesh.MeshOutbox meshOutbox) {
		MeshController controller = new MeshController(context, meshManager,
				settingsManager, ioExecutor, textSenderProvider, meshOutbox);
		lifecycleManager.registerOpenDatabaseHook(controller);
		return controller;
	}

	@Provides
	FeatureFlags provideFeatureFlags() {
		return new FeatureFlags() {

			@Override
			public boolean shouldEnableImageAttachments() {
				return true;
			}

			@Override
			public boolean shouldEnableProfilePictures() {
				return true;
			}

			@Override
			public boolean shouldEnableDisappearingMessages() {
				return true;
			}

			@Override
			public boolean shouldEnableI2p() {
				return IS_DEBUG_BUILD;
			}

			@Override
			public boolean shouldEnableDebugCountryOverride() {
				return IS_DEBUG_BUILD;
			}
		};
	}

	@Provides
	@Singleton
	Thread.UncaughtExceptionHandler provideUncaughtExceptionHandler() {
		Thread.UncaughtExceptionHandler previous =
				Thread.getDefaultUncaughtExceptionHandler();
		return (thread, throwable) -> {
			if (IS_DEBUG_BUILD && previous != null) {
				previous.uncaughtException(thread, throwable);
				return;
			}
			if (!UncaughtExceptionPolicy.endsProcess(thread,
					android.os.Looper.getMainLooper().getThread())) {
				return;
			}
			try {
				android.os.Process.killProcess(android.os.Process.myPid());
			} finally {
				System.exit(10);
			}
		};
	}

}
