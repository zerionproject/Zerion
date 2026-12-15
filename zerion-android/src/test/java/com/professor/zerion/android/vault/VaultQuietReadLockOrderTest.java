package com.professor.zerion.android.vault;

import android.app.Application;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.crypto.Argon2;
import com.professor.zerion.android.vault.storage.VaultLocation;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.lang.reflect.Field;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.util.IoUtils.deleteFileOrDir;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
public class VaultQuietReadLockOrderTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = RuntimeEnvironment.getApplication();
	private File dir;

	@After
	public void tearDown() {
		if (dir != null) deleteFileOrDir(dir);
	}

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

	private VaultManager newVault() throws Exception {
		dir = Files.createTempDirectory("quiet-read-vault").toFile();
		File vaultDir = new File(dir, "vault");
		VaultLocation location = new VaultLocation() {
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
				return "zerion_vault_master_key_quietread";
			}

			@Override
			public List<File> allVaultDirectories() {
				return Collections.singletonList(vaultDir);
			}

			@Override
			public void onUnlocked() {
			}
		};
		VaultManager vault = new VaultManager(app, location,
				VaultQuietReadLockOrderTest::fakeDerive);
		vault.createVault("vault password 1!Zz".toCharArray());
		return vault;
	}

	@Test
	public void aQuietReadDoesNotHoldTheVaultManager() throws Exception {
		VaultManager vault = newVault();
		assertFalse(vault.withoutActivityRefresh(() -> Thread.holdsLock(vault)));
	}

	@Test
	public void anotherThreadCanUseTheVaultWhileAQuietReadWaits()
			throws Exception {
		VaultManager vault = newVault();
		Object settingsLock = new Object();
		CountDownLatch inside = new CountDownLatch(1);
		CountDownLatch otherDone = new CountDownLatch(1);
		Thread other = new Thread(() -> {
			try {
				inside.await(5, TimeUnit.SECONDS);
				synchronized (settingsLock) {
					vault.updateActivity();
				}
				otherDone.countDown();
			} catch (InterruptedException ignored) {
			}
		});
		other.start();
		boolean finished = vault.withoutActivityRefresh(() -> {
			inside.countDown();
			boolean done = otherDone.await(5, TimeUnit.SECONDS);
			synchronized (settingsLock) {
				return done;
			}
		});
		other.join(5_000);
		assertTrue(finished);
	}

	@Test
	public void aQuietReadLeavesTheActivityTimeAlone() throws Exception {
		VaultManager vault = newVault();
		Field f = VaultManager.class.getDeclaredField("lastActivityTime");
		f.setAccessible(true);
		f.setLong(vault, 1L);
		vault.withoutActivityRefresh(() -> {
			vault.updateActivity();
			return null;
		});
		assertEquals(1L, f.getLong(vault));
		vault.updateActivity();
		assertTrue(f.getLong(vault) > 1L);
	}
}
