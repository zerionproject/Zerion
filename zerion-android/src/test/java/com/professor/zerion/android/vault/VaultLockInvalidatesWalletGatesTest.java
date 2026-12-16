package com.professor.zerion.android.vault;

import android.app.Application;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.crypto.Argon2;
import com.professor.zerion.android.vault.storage.VaultLocation;
import com.professor.zerion.android.vault.wallet.WalletLockHooks;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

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
public class VaultLockInvalidatesWalletGatesTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = RuntimeEnvironment.getApplication();
	private File dir;
	private RecordingGate gate;

	private static final class RecordingGate implements WalletLockHooks.Gate {

		final VaultManager vault;
		final List<String> seen = new CopyOnWriteArrayList<>();

		RecordingGate(VaultManager vault) {
			this.vault = vault;
		}

		@Override
		public void invalidateActive() {
			seen.add((vault.isUnlocked() ? "unlocked" : "locked") + " "
					+ Thread.currentThread().getName());
		}
	}

	@After
	public void tearDown() {
		if (gate != null) WalletLockHooks.unregister(gate);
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

	private VaultManager openVault(String alias) throws Exception {
		dir = Files.createTempDirectory("vault-gates").toFile();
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
				return alias;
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
				VaultLockInvalidatesWalletGatesTest::fakeDerive);
		vault.createVault("vault password 1!Zz".toCharArray());
		assertTrue(vault.isUnlocked());
		gate = new RecordingGate(vault);
		WalletLockHooks.register(gate);
		return vault;
	}

	@Test
	public void aLockRequestInvalidatesGatesOnTheCallerBeforeTheVaultLocks()
			throws Exception {
		VaultManager vault = openVault("zerion_vault_master_key_gates_a");
		WalletLockHooks.LockBinding binding = WalletLockHooks.LockBinding
				.atApproval(vault::getLockGeneration);
		String caller = Thread.currentThread().getName();
		vault.requestLock();
		assertFalse(gate.seen.isEmpty());
		assertEquals("unlocked " + caller, gate.seen.get(0));
		assertFalse(binding.stillValidAtConsume());
	}

	@Test
	public void lockingTheVaultInvalidatesGatesBeforeTheKeyIsGone()
			throws Exception {
		VaultManager vault = openVault("zerion_vault_master_key_gates_b");
		WalletLockHooks.LockBinding binding = WalletLockHooks.LockBinding
				.atApproval(vault::getLockGeneration);
		vault.lockVault();
		assertFalse(vault.isUnlocked());
		assertFalse(gate.seen.isEmpty());
		assertEquals("unlocked " + Thread.currentThread().getName(),
				gate.seen.get(0));
		assertFalse(binding.stillValidAtConsume());
	}

	@Test
	@SuppressWarnings("unchecked")
	public void everyVaultManagerCarriesTheWalletHookAsALockListener()
			throws Exception {
		VaultManager vault = openVault("zerion_vault_master_key_gates_c");
		Field f = VaultManager.class.getDeclaredField("lockListeners");
		f.setAccessible(true);
		List<Runnable> listeners = (List<Runnable>) f.get(vault);
		assertEquals(1, listeners.size());
		listeners.get(0).run();
		assertEquals(1, gate.seen.size());
	}
}
