package com.professor.zerion.android.vault;

import android.app.Application;
import android.os.SystemClock;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.crypto.Argon2;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.storage.VaultLocation;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Collections;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.util.IoUtils.deleteFileOrDir;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
public class VaultBiometricUnlockTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String ALIAS = "zerion_vault_master_key_bio_test";
	private static final char[] PASSWORD = "vault password 4&Rt".toCharArray();
	private static final char[] NEW_PASSWORD =
			"other vault password 6*Ux".toCharArray();

	private final Application app = RuntimeEnvironment.getApplication();
	private File dir;

	private static byte[] fakeDerive(char[] password, byte[] salt,
			Argon2.Argon2Params params) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(salt, "HmacSHA256"));
			mac.update(new String(password).getBytes(StandardCharsets.UTF_8));
			return mac.doFinal(params.toBytes());
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	@Before
	public void setUp() throws Exception {
		dir = Files.createTempDirectory("vault-biometric").toFile();
		clearKeyStore();
	}

	@After
	public void tearDown() throws Exception {
		clearKeyStore();
		deleteFileOrDir(dir);
	}

	private static void clearKeyStore() throws Exception {
		KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
		ks.load(null);
		for (String alias : Collections.list(ks.aliases())) {
			ks.deleteEntry(alias);
		}
	}

	private VaultLocation location() {
		File vaultDir = new File(dir, "vault");
		return new VaultLocation() {
			@Override
			public boolean isAvailable() {
				return true;
			}

			@Override
			public File directory() {
				return vaultDir;
			}

			@Override
			public String keyAlias() {
				return ALIAS;
			}

			@Override
			public List<File> allVaultDirectories() {
				return Collections.singletonList(vaultDir);
			}

			@Override
			public void onUnlocked() {
			}
		};
	}

	private VaultManager process() {
		return new VaultManager(app, location(),
				VaultBiometricUnlockTest::fakeDerive);
	}

	private VaultManager withNote() throws Exception {
		VaultManager m = process();
		m.createVault(PASSWORD.clone());
		m.addItem(VaultItem.ItemType.NOTE, "note",
				"kept".getBytes(StandardCharsets.UTF_8));
		return m;
	}

	private static String note(VaultManager m) throws Exception {
		return new String(m.getItemContent(m.listItems().get(0).id),
				StandardCharsets.UTF_8);
	}

	@Test
	public void itIsOffUntilTheOwnerTurnsItOn() throws Exception {
		VaultManager m = withNote();

		assertFalse(m.isBiometricUnlockEnabled());
		m.lockVault();
		assertFalse(m.canUnlockWithBiometrics());
		assertNull(m.biometricOpener());
	}

	@Test
	public void itCannotBeTurnedOnWhileTheVaultIsLocked() throws Exception {
		VaultManager m = withNote();
		m.lockVault();

		assertThrows(SecurityException.class, m::enableBiometricUnlock);
		assertFalse(m.isBiometricUnlockEnabled());
	}

	@Test
	public void aLockedVaultOpensAgainInTheSameSession() throws Exception {
		VaultManager m = withNote();
		m.enableBiometricUnlock();
		m.lockVault();

		assertTrue(m.canUnlockWithBiometrics());
		Cipher opener = m.biometricOpener();
		assertNotNull(opener);
		assertEquals(VaultManager.UnlockResult.OPENED,
				m.unlockWithBiometrics(opener, m.markUnlockPending()));
		assertTrue(m.isUnlocked());
		assertEquals("kept", note(m));
	}

	@Test
	public void aNewSessionAsksForThePasswordFirst() throws Exception {
		VaultManager first = withNote();
		first.enableBiometricUnlock();
		first.lockVault();

		VaultManager next = process();
		assertTrue(next.isBiometricUnlockEnabled());
		assertFalse(next.canUnlockWithBiometrics());
		assertNull(next.biometricOpener());

		assertTrue(next.unlockVault(PASSWORD.clone()));
		next.lockVault();
		assertTrue(next.canUnlockWithBiometrics());
	}

	@Test
	public void thePasswordIsAskedAgainAfterADay() throws Exception {
		VaultManager m = withNote();
		m.enableBiometricUnlock();
		m.lockVault();
		Cipher opener = m.biometricOpener();
		assertNotNull(opener);

		SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime()
				+ VaultManager.BIOMETRIC_SEAL_LIFETIME_MS + 1000L);
		org.robolectric.shadows.ShadowSystemClock.advanceBy(
				java.time.Duration.ofMillis(
						VaultManager.BIOMETRIC_SEAL_LIFETIME_MS + 1000L));

		assertFalse(m.canUnlockWithBiometrics());
		assertEquals(VaultManager.UnlockResult.REFUSED,
				m.unlockWithBiometrics(opener, m.markUnlockPending()));
		assertFalse(m.isUnlocked());
	}

	@Test
	public void turningItOffForgetsTheKey() throws Exception {
		VaultManager m = withNote();
		m.enableBiometricUnlock();
		m.lockVault();
		Cipher opener = m.biometricOpener();
		assertNotNull(opener);

		m.disableBiometricUnlock();

		assertFalse(m.isBiometricUnlockEnabled());
		assertFalse(m.canUnlockWithBiometrics());
		assertEquals(VaultManager.UnlockResult.REFUSED,
				m.unlockWithBiometrics(opener, m.markUnlockPending()));
		assertFalse(m.isUnlocked());
	}

	@Test
	public void itStillOpensAfterThePasswordChanged() throws Exception {
		VaultManager m = withNote();
		m.enableBiometricUnlock();
		m.changePassword(PASSWORD.clone(), NEW_PASSWORD.clone());
		m.lockVault();

		Cipher opener = m.biometricOpener();
		assertNotNull(opener);
		assertEquals(VaultManager.UnlockResult.OPENED,
				m.unlockWithBiometrics(opener, m.markUnlockPending()));
		assertEquals("kept", note(m));
	}

	@Test
	public void wipingTheVaultRemovesIt() throws Exception {
		VaultManager m = withNote();
		m.enableBiometricUnlock();

		m.wipeVault();

		assertFalse(m.isBiometricUnlockEnabled());
		assertFalse(m.canUnlockWithBiometrics());
	}

	@Test
	public void aKeyFromAnotherPhoneOpensNothing() throws Exception {
		VaultManager m = withNote();
		m.enableBiometricUnlock();
		m.lockVault();
		java.security.KeyPairGenerator gen =
				java.security.KeyPairGenerator.getInstance("RSA");
		gen.initialize(2048);
		Cipher stranger = Cipher.getInstance(
				"RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
		stranger.init(Cipher.DECRYPT_MODE, gen.generateKeyPair().getPrivate(),
				new javax.crypto.spec.OAEPParameterSpec("SHA-256", "MGF1",
						java.security.spec.MGF1ParameterSpec.SHA1,
						javax.crypto.spec.PSource.PSpecified.DEFAULT));

		assertEquals(VaultManager.UnlockResult.REFUSED,
				m.unlockWithBiometrics(stranger, m.markUnlockPending()));
		assertFalse(m.isUnlocked());
		assertFalse(m.canUnlockWithBiometrics());
	}
}
