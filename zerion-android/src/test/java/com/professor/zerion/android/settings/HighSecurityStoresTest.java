package com.professor.zerion.android.settings;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import com.professor.zerion.android.login.BruteForceProtection;
import com.professor.zerion.android.profile.ProfileStorage;
import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.settings.HighSecurity.Item;
import com.professor.zerion.android.settings.HighSecurityStores.Result;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.core.account.ProfileManager;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.plugin.TorConstants;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.EnumSet;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.settings.SettingsFragment.SETTINGS_NAMESPACE;
import static com.professor.zerion.android.settings.SettingsViewModel.TOR_NAMESPACE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class HighSecurityStoresTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String PROFILE = "hs-profile";

	private Application app;
	private MemorySettings database;
	private SharedPreferences device;
	private SharedPreferences profile;
	private SharedPreferences secure;

	@Before
	public void setUp() {
		app = RuntimeEnvironment.getApplication();
		database = new MemorySettings();
		device = app.getSharedPreferences("hs-device", Context.MODE_PRIVATE);
		profile = app.getSharedPreferences("hs-profile", Context.MODE_PRIVATE);
		secure = app.getSharedPreferences("hs-secure", Context.MODE_PRIVATE);
	}

	private HighSecurityStores stores() {
		return new HighSecurityStores(database, device, profile);
	}

	@Test
	public void turningOnWritesEveryPlaceAndRestoringBringsItBack()
			throws Exception {
		device.edit().putBoolean(SecurityFragment.PREF_SCREENSHOT_PROTECTION,
				false).commit();
		HighSecurityStores stores = stores();
		assertEquals(Result.DONE, stores.turnOn(Collections.emptySet()));

		assertEquals("true", database.get(SETTINGS_NAMESPACE,
				SecurityFragment.PREF_SCREEN_LOCK));
		assertEquals("true", database.get(SETTINGS_NAMESPACE,
				SecurityFragment.PREF_SCREEN_LOCK_SIGN_OUT));
		assertEquals("true", database.get(TOR_NAMESPACE,
				TorConstants.PREF_TOR_COVER_TRAFFIC));
		assertTrue(device.getBoolean(
				SecurityFragment.PREF_SCREENSHOT_PROTECTION, false));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, false));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		assertFalse(profile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, true));
		assertFalse(profile.getBoolean(
				NotificationsFragment.PREF_NOTIFY_QUICK_REPLY, true));
		assertTrue(HighSecurity.status(stores.read()).fullyOn());

		assertEquals(Result.DONE, stores.turnOff(true));
		assertEquals("false", database.get(SETTINGS_NAMESPACE,
				SecurityFragment.PREF_SCREEN_LOCK));
		assertEquals("false", database.get(TOR_NAMESPACE,
				TorConstants.PREF_TOR_COVER_TRAFFIC));
		assertFalse(device.getBoolean(
				SecurityFragment.PREF_SCREENSHOT_PROTECTION, true));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, true));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true));
		assertTrue(profile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, false));
		assertFalse(HighSecurity.status(stores.read()).on);
		for (Item item : Item.values()) {
			assertNull(item.name(), stores.read().remembered(item));
		}
	}

	@Test
	public void keepingLeavesTheStrictSettingsInPlace() throws Exception {
		HighSecurityStores stores = stores();
		stores.turnOn(Collections.emptySet());
		assertEquals(Result.DONE, stores.turnOff(false));
		assertEquals("true", database.get(SETTINGS_NAMESPACE,
				SecurityFragment.PREF_SCREEN_LOCK_SIGN_OUT));
		assertFalse(profile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, true));
		assertFalse(HighSecurity.status(stores.read()).on);
	}

	@Test
	public void theBundleNeverTurnsOnAnythingThatErases() throws Exception {
		BruteForceProtection erase = new BruteForceProtection(secure,
				mock(AccountManager.class));
		HighSecurityStores stores = stores();
		assertEquals(Result.DONE, stores.turnOn(Collections.emptySet()));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false));
		assertFalse(device.contains(HardenedModeEvaluator.PREF_HARDENED_BOOT));
		assertFalse(erase.isWipeOnRepeatedFailures());
		assertFalse(profile.contains(HighSecurityFragment.PREF_DEFAULT_TIMER));
		assertTrue(secure.getAll().isEmpty());
		assertEquals(Result.DONE, stores.turnOff(true));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false));
		assertFalse(erase.isWipeOnRepeatedFailures());
	}

	@Test
	public void eraseOptionsChosenByTheUserAreLeftAsTheyAre()
			throws Exception {
		BruteForceProtection erase = new BruteForceProtection(secure,
				mock(AccountManager.class));
		assertTrue(erase.setWipeOnRepeatedFailures(true));
		device.edit()
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, true)
				.putBoolean(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
						true)
				.commit();
		profile.edit().putLong(HighSecurityFragment.PREF_DEFAULT_TIMER,
				86400000L).commit();
		HighSecurityStores stores = stores();
		stores.turnOn(Collections.emptySet());
		stores.turnOff(true);
		assertTrue(erase.isWipeOnRepeatedFailures());
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false));
		assertEquals(86400000L, profile.getLong(
				HighSecurityFragment.PREF_DEFAULT_TIMER, -1L));
	}

	@Test
	public void whenTheDatabaseFailsNothingChanges() {
		database.failing = true;
		HighSecurityStores stores = stores();
		assertEquals(Result.NOT_SAVED, stores.turnOn(Collections.emptySet()));
		assertTrue(device.getAll().isEmpty());
		assertTrue(profile.getAll().isEmpty());
	}

	@Test
	public void whenSavingToTheDatabaseFailsTheOtherSettingsAreUndone()
			throws Exception {
		device.edit().putBoolean(SecurityFragment.PREF_SCREENSHOT_PROTECTION,
				false).commit();
		database.failingWrites = true;
		HighSecurityStores stores = stores();
		assertEquals(Result.NOT_SAVED, stores.turnOn(Collections.emptySet()));
		assertTrue(stores.unsaved().isEmpty());
		assertFalse(device.getBoolean(
				SecurityFragment.PREF_SCREENSHOT_PROTECTION, true));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, false));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, false));
		assertTrue(profile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, true));
		assertTrue(profile.getBoolean(
				NotificationsFragment.PREF_NOTIFY_QUICK_REPLY, true));
		database.failingWrites = false;
		assertFalse(HighSecurity.status(stores.read()).on);
	}

	@Test
	public void aRestoreTheDatabaseRefusesIsReportedAsNotSaved()
			throws Exception {
		HighSecurityStores stores = stores();
		assertEquals(Result.DONE, stores.turnOn(Collections.emptySet()));
		database.failingWrites = true;
		assertEquals(Result.PARTLY, stores.turnOff(true));
		assertTrue(stores.unsaved().contains(Item.TYPING));
		assertTrue(stores.unsaved().contains(Item.TAMPER_CHECK));
		assertFalse(stores.unsaved().contains(Item.APP_LOCK));
	}

	@Test
	public void anotherAccountRestoringAPhoneWideSettingIsShownAsChanged()
			throws Exception {
		device.edit().putBoolean(SecurityFragment.PREF_SCREENSHOT_PROTECTION,
				false).commit();
		HighSecurityStores first = stores();
		MemorySettings otherDatabase = new MemorySettings();
		SharedPreferences otherProfile = app.getSharedPreferences(
				"hs-other-profile", Context.MODE_PRIVATE);
		HighSecurityStores second = new HighSecurityStores(otherDatabase,
				device, otherProfile);
		assertEquals(Result.DONE, first.turnOn(Collections.emptySet()));
		assertEquals(Result.DONE, second.turnOn(Collections.emptySet()));
		assertEquals("true", second.read().remembered(Item.SCREENSHOTS));

		assertEquals(Result.DONE, first.turnOff(true));
		assertFalse(device.getBoolean(
				SecurityFragment.PREF_SCREENSHOT_PROTECTION, true));
		HighSecurity.Status status = HighSecurity.status(second.read());
		assertTrue(status.changed());
		assertEquals(EnumSet.of(Item.SCREENSHOTS, Item.TAMPER_CHECK,
				Item.USB_SIGN_OUT), status.loosened);
		assertFalse(otherProfile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, true));

		assertEquals(Result.DONE, second.turnOff(true));
		assertFalse(device.getBoolean(
				SecurityFragment.PREF_SCREENSHOT_PROTECTION, true));
		assertTrue(otherProfile.getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, false));
	}

	@Test
	public void aCheckThePhoneFailsIsNotTurnedOn() throws Exception {
		HighSecurityStores stores = stores();
		assertEquals(Result.DONE,
				stores.turnOn(EnumSet.of(Item.TAMPER_CHECK)));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, false));
		HighSecurity.Status status = HighSecurity.status(stores.read());
		assertTrue(status.fullyOn());
		assertEquals(EnumSet.of(Item.TAMPER_CHECK), status.notUsed);
	}

	@Test
	public void theProfileStaysOnAcrossSignOutAndSignIn() throws Exception {
		SecretKey key = new SecretKey(sha256(PROFILE.getBytes(
				StandardCharsets.UTF_8)));
		addProfileKeyFile();

		ProfileStorage first = session(key);
		HighSecurityStores signedIn = new HighSecurityStores(database, device,
				first.preferences());
		assertEquals(Result.DONE, signedIn.turnOn(Collections.emptySet()));
		assertTrue(HighSecurity.status(signedIn.read()).fullyOn());

		ProfileStorage none = session(null);
		HighSecurityStores signedOut = new HighSecurityStores(database, device,
				none.preferences());
		assertFalse(HighSecurity.status(signedOut.read()).fullyOn());
		assertEquals(Result.NOT_SAVED, signedOut.turnOff(true));
		assertEquals(Result.NOT_SAVED,
				signedOut.turnOn(Collections.emptySet()));
		assertTrue(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, false));
		assertEquals("true", database.get(SETTINGS_NAMESPACE,
				HighSecurity.PREF_ON));

		ProfileStorage again = session(key);
		HighSecurityStores back = new HighSecurityStores(database, device,
				again.preferences());
		HighSecurity.Snapshot snapshot = back.read();
		assertTrue(HighSecurity.status(snapshot).fullyOn());
		assertEquals("false", snapshot.value(Item.TYPING));
		assertEquals("true", snapshot.remembered(Item.TYPING));

		assertEquals(Result.DONE, back.turnOff(true));
		assertTrue(again.preferences().getBoolean(
				SecurityFragment.PREF_TYPING_INDICATORS, false));
		assertTrue(again.preferences().getBoolean(
				NotificationsFragment.PREF_NOTIFY_QUICK_REPLY, false));
		assertFalse(device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, true));
		assertFalse(HighSecurity.status(back.read()).on);
	}

	private void addProfileKeyFile() throws Exception {
		File keys = new File(app.getFilesDir(), "profiles/" + PROFILE + "/key");
		assertTrue(keys.isDirectory() || keys.mkdirs());
		Files.write(new File(keys, "db.key").toPath(),
				"00".getBytes(StandardCharsets.UTF_8));
	}

	private ProfileStorage session(SecretKey key) {
		ProfileManager profiles = new ProfileManager(app, false);
		AccountManager accounts = mock(AccountManager.class);
		when(accounts.getDatabaseKey()).thenReturn(key == null ? null
				: new SecretKey(key.getBytes()));
		ProfileStorage storage = new ProfileStorage(app, profiles, accounts,
				crypto(), app.getSharedPreferences("hs-session-secure",
				Context.MODE_PRIVATE), app.getSharedPreferences(
				"hs-session-ui", Context.MODE_PRIVATE));
		if (key != null) profiles.startSession(PROFILE);
		return storage;
	}

	private static CryptoComponent crypto() {
		return (CryptoComponent) Proxy.newProxyInstance(
				CryptoComponent.class.getClassLoader(),
				new Class<?>[] {CryptoComponent.class},
				(proxy, method, args) -> {
					if (method.getName().equals("deriveKey")) {
						return new SecretKey(sha256(((String) args[0])
								.getBytes(StandardCharsets.UTF_8),
								((SecretKey) args[1]).getBytes()));
					}
					if (method.getName().equals("hash")) {
						MessageDigest md = MessageDigest.getInstance("SHA-256");
						md.update(((String) args[0]).getBytes(
								StandardCharsets.UTF_8));
						for (byte[] part : (byte[][]) args[1]) md.update(part);
						return md.digest();
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}

	private static byte[] sha256(byte[]... parts) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			for (byte[] p : parts) md.update(p);
			return md.digest();
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new AssertionError(e);
		}
	}
}
