package com.professor.zerion.android.profile;

import android.content.Context;
import android.content.SharedPreferences;

import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.core.account.ProfileFillersForTests;
import org.zerionproject.core.account.ProfileManager;
import org.zerionproject.core.util.IoUtils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.profile.ProfileStorageTestSupport.addProfile;
import static com.professor.zerion.android.profile.ProfileStorageTestSupport.deviceSecure;
import static com.professor.zerion.android.profile.ProfileStorageTestSupport.deviceUi;
import static com.professor.zerion.android.profile.ProfileStorageTestSupport.profileDir;
import static com.professor.zerion.android.profile.ProfileStorageTestSupport.signedIn;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ProfileStorageFillerTest {

	static {
		TestAndroidKeyStore.register();
	}

	private Context app;

	@Before
	public void setUp() {
		app = RuntimeEnvironment.getApplication();
		deviceSecure(app).edit().clear().commit();
		deviceUi(app).edit().clear().commit();
	}

	@After
	public void tearDown() {
		TestAndroidKeyStore.failKeyLookups = 0;
		IoUtils.deleteFileOrDir(new File(app.getFilesDir(), "profiles"));
		IoUtils.deleteFileOrDir(new File(app.getFilesDir(), "stickers"));
		IoUtils.deleteFileOrDir(new File(app.getNoBackupFilesDir(), "vault"));
		new File(app.getNoBackupFilesDir(), ProfileStorage.DEVICE_VAULT_CLAIM)
				.delete();
		deviceSecure(app).edit().clear().commit();
		deviceUi(app).edit().clear().commit();
	}

	private List<String> addFillers(int count) throws Exception {
		List<String> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			String id = ProfileFillersForTests.addFiller(app);
			assertTrue(ProfileFillersForTests.isFiller(app, id));
			ids.add(id);
		}
		return ids;
	}

	private void putDeviceWideEntries() {
		deviceSecure(app).edit()
				.putBoolean("mute_7", true)
				.putString("channel_draft_ab", "draft")
				.putInt("autolock_timeout", 5)
				.putString("pref_key_theme", "dark")
				.commit();
		deviceUi(app).edit()
				.putStringSet("pinned_contact_ids",
						Collections.singleton("7"))
				.commit();
	}

	@Test
	public void theOnlyProfileStillGetsEveryDeviceWideEntry()
			throws Exception {
		addProfile(app, "default");
		addFillers(7);
		putDeviceWideEntries();

		SharedPreferences only = signedIn(app, "default").preferences();

		assertTrue(only.getBoolean("mute_7", false));
		assertEquals("draft", only.getString("channel_draft_ab", null));
		assertEquals(5, only.getInt("autolock_timeout", 60));
		assertEquals(Collections.singleton("7"),
				only.getStringSet("pinned_contact_ids", null));
		assertEquals(Collections.singleton("pref_key_theme"),
				deviceSecure(app).getAll().keySet());
	}

	@Test
	public void aFillerRemovedDuringTheCheckDoesNotCountAsAProfile()
			throws Exception {
		addProfile(app, "default");
		String vanishing = addFillers(7).get(0);
		putDeviceWideEntries();
		ProfileManager profiles = new ProfileManager(app) {
			@Override
			public FolderKind kindOf(String profileId) {
				if (profileId.equals(vanishing)) {
					IoUtils.deleteFileOrDir(profileDir(app, profileId));
				}
				return super.kindOf(profileId);
			}
		};

		SharedPreferences only =
				signedIn(app, profiles, "default").preferences();

		assertFalse(profileDir(app, vanishing).exists());
		assertTrue(only.getBoolean("mute_7", false));
		assertEquals(5, only.getInt("autolock_timeout", 60));
	}

	@Test
	public void withoutTheDefaultProfileTheOnlyProfileTakesTheData()
			throws Exception {
		addProfile(app, "a1");
		addFillers(7);
		putDeviceWideEntries();

		SharedPreferences only = signedIn(app, "a1").preferences();

		assertEquals(5, only.getInt("autolock_timeout", 60));
		assertTrue(only.getBoolean("mute_7", false));
	}

	@Test
	public void withTwoProfilesFillersChangeNothing() throws Exception {
		addProfile(app, "default");
		addProfile(app, "b7c1");
		addFillers(6);
		putDeviceWideEntries();

		SharedPreferences hidden = signedIn(app, "b7c1").preferences();
		assertTrue(hidden.getAll().isEmpty());
		assertTrue(deviceSecure(app).contains("mute_7"));

		SharedPreferences decoy = signedIn(app, "default").preferences();
		assertEquals(Collections.singleton("autolock_timeout"),
				decoy.getAll().keySet());
		assertTrue(deviceUi(app).getAll().isEmpty());
	}

	@Test
	public void theDeviceStickersStillGoToTheOnlyProfile() throws Exception {
		addProfile(app, "default");
		addFillers(7);
		File deviceStickers = new File(app.getFilesDir(), "stickers");
		assertTrue(deviceStickers.mkdirs());
		Files.write(new File(deviceStickers, "s1.bin").toPath(),
				new byte[] {1, 2, 3});

		File only = signedIn(app, "default").stickerDir();

		assertTrue(new File(only, "s1.bin").exists());
		assertFalse(deviceStickers.exists());
		assertTrue(only.getPath().startsWith(
				profileDir(app, "default").getPath()));
	}

	@Test
	public void aFolderWhoseMarkIsDamagedCountsAsAnotherProfile()
			throws Exception {
		addProfile(app, "default");
		String unreadable = addFillers(7).get(3);
		File mark = ProfileFillersForTests.markFile(app, unreadable);
		byte[] sealed = Files.readAllBytes(mark.toPath());
		sealed[sealed.length - 1] ^= 1;
		Files.write(mark.toPath(), sealed);
		assertFalse(ProfileFillersForTests.isFiller(app, unreadable));
		putDeviceWideEntries();

		SharedPreferences decoy = signedIn(app, "default").preferences();

		assertEquals(Collections.singleton("autolock_timeout"),
				decoy.getAll().keySet());
		assertTrue(profileDir(app, unreadable).isDirectory());
	}

	private String deviceWideState(File sticker) {
		List<String> secure =
				new ArrayList<>(deviceSecure(app).getAll().keySet());
		List<String> ui = new ArrayList<>(deviceUi(app).getAll().keySet());
		Collections.sort(secure);
		Collections.sort(ui);
		return secure + " " + ui + (sticker.isFile() ? " sticker kept"
				: " sticker gone");
	}

	@Test
	public void whileAMarkCannotBeReadNothingIsMovedOrDeleted()
			throws Exception {
		addProfile(app, "default");
		List<String> fillers = addFillers(7);
		putDeviceWideEntries();
		File deviceStickers = new File(app.getFilesDir(), "stickers");
		assertTrue(deviceStickers.mkdirs());
		File sticker = new File(deviceStickers, "s1.bin");
		Files.write(sticker.toPath(), new byte[] {1, 2, 3});
		String before = deviceWideState(sticker);
		assertEquals("[autolock_timeout, channel_draft_ab, mute_7,"
				+ " pref_key_theme] [pinned_contact_ids] sticker kept",
				before);

		TestAndroidKeyStore.failKeyLookups = 1_000_000;
		ProfileStorage storage = signedIn(app, "default");
		SharedPreferences only = storage.preferences();

		assertTrue(only.getAll().isEmpty());
		assertEquals(before, deviceWideState(sticker));
		storage.stickerDir();
		assertTrue(storage.preferences().getAll().isEmpty());
		assertEquals(before, deviceWideState(sticker));
		for (String id : fillers) {
			assertTrue(id, profileDir(app, id).isDirectory());
		}

		TestAndroidKeyStore.failKeyLookups = 0;
		SharedPreferences later = storage.preferences();

		assertTrue(later.getBoolean("mute_7", false));
		assertEquals("draft", later.getString("channel_draft_ab", null));
		assertEquals(5, later.getInt("autolock_timeout", 60));
		assertEquals(Collections.singleton("7"),
				later.getStringSet("pinned_contact_ids", null));
		assertEquals("[pref_key_theme] [] sticker gone",
				deviceWideState(sticker));
		assertTrue(new File(storage.stickerDir(), "s1.bin").isFile());
		assertFalse(deviceStickers.exists());
	}

	@Test
	public void whileAMarkCannotBeReadTheDeviceVaultStaysWhereItIs()
			throws Exception {
		com.professor.zerion.android.AppModule.getAndroidComponent(app)
				.accountManager();
		addProfile(app, "default");
		addFillers(7);
		File deviceVault = new File(app.getNoBackupFilesDir(), "vault");
		assertTrue(deviceVault.mkdirs());
		Files.write(new File(deviceVault, "vault.header").toPath(),
				new byte[] {1});
		File own = new File(profileDir(app, "default"), "vault");
		File moved = new File(profileDir(app, "default"),
				ProfileStorage.VAULT_FROM_DEVICE_MARK);

		TestAndroidKeyStore.failKeyLookups = 1_000_000;
		ProfileStorage storage = signedIn(app, "default");

		assertEquals(deviceVault, storage.vaultLocation().directory());
		assertTrue(new File(deviceVault, "vault.header").isFile());
		assertFalse(own.exists());
		assertFalse(moved.exists());

		TestAndroidKeyStore.failKeyLookups = 0;
		ProfileStorage later = signedIn(app, "default");

		assertEquals(own, later.vaultLocation().directory());
		assertTrue(new File(own, "vault.header").isFile());
		assertFalse(deviceVault.exists());
	}

	@Test
	public void aSecondProfileIsSeenEvenWhileMarksCannotBeRead()
			throws Exception {
		addProfile(app, "default");
		addProfile(app, "b7c1");
		addFillers(6);
		putDeviceWideEntries();

		TestAndroidKeyStore.failKeyLookups = 1_000_000;
		SharedPreferences decoy = signedIn(app, "default").preferences();

		assertEquals(Collections.singleton("autolock_timeout"),
				decoy.getAll().keySet());
		assertTrue(deviceUi(app).getAll().isEmpty());
	}
}
