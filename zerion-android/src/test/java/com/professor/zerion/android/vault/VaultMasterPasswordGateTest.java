package com.professor.zerion.android.vault;

import android.app.Application;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.net.TorSocksGate;
import com.professor.zerion.android.vault.storage.VaultLocation;
import com.professor.zerion.android.vault.ui.VaultViewModel;
import com.professor.zerion.android.vault.wallet.WalletFileWiper;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.zerionproject.core.util.IoUtils.deleteFileOrDir;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
public class VaultMasterPasswordGateTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String ALIAS = "zerion_vault_master_key_gate";
	private static final char[] PASSWORD = "vault password 4&Rt".toCharArray();
	private static final char[] WRONG = "vault password 4&Rx".toCharArray();
	private static final char[] EXPORT = "export password 9(Kk".toCharArray();

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private final Application app = RuntimeEnvironment.getApplication();
	private File dir;

	private final VaultManager.PasswordKdf kdf = (password, salt, params) -> {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(salt, "HmacSHA256"));
			mac.update(new String(password).getBytes(StandardCharsets.UTF_8));
			return mac.doFinal(params.toBytes());
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	};

	@Before
	public void setUp() throws Exception {
		dir = Files.createTempDirectory("vault-gate").toFile();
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

	private VaultManager created() throws Exception {
		VaultManager m = new VaultManager(app, location(), kdf);
		m.createVault(PASSWORD.clone());
		m.addItem(VaultItem.ItemType.NOTE, "note",
				"kept".getBytes(StandardCharsets.UTF_8));
		return m;
	}

	private static void waitOutTheLockout() {
		ShadowSystemClock.advanceBy(Duration.ofSeconds(30));
	}

	private static String refusal(VaultManager m, char[] typed) {
		SecurityException e = assertThrows(SecurityException.class,
				() -> m.confirmMasterPassword(typed.clone()));
		return e.getMessage();
	}

	private final List<String> wiped = new ArrayList<>();

	private VaultViewModel screens(VaultManager m) {
		TorSocksGate gate = mock(TorSocksGate.class);
		when(gate.port()).thenReturn(1);
		WalletFileWiper wiper = () -> {
			wiped.add("wallet files");
			return true;
		};
		return new VaultViewModel(app, m, Runnable::run, new WalletStore(m),
				gate, () -> wiper);
	}

	private static final class Asked
			implements VaultViewModel.MasterPasswordCallback {

		VaultManager.MasterConfirmation confirmation;
		String refused;

		@Override
		public void onConfirmed(VaultManager.MasterConfirmation c) {
			confirmation = c;
		}

		@Override
		public void onRefused(String message) {
			refused = message;
		}
	}

	private static final class Exported
			implements VaultViewModel.ExportCallback {

		byte[] written;
		String error;

		@Override
		public void onExportSuccess(byte[] data) {
			written = data;
		}

		@Override
		public void onExportError(String message) {
			error = message;
		}
	}

	@Test
	public void anExportIsWrittenOnlyAfterTheVaultPasswordWasConfirmed()
			throws Exception {
		VaultManager m = created();

		assertThrows(SecurityException.class,
				() -> m.exportVault(null, EXPORT.clone()));
		assertEquals(VaultManager.WRONG_PASSWORD, refusal(m, WRONG));
		waitOutTheLockout();

		VaultManager.MasterConfirmation confirmed =
				m.confirmMasterPassword(PASSWORD.clone());
		byte[] export = m.exportVault(confirmed, EXPORT.clone());
		assertTrue(export.length > 0);
		SecurityException again = assertThrows(SecurityException.class,
				() -> m.exportVault(confirmed, EXPORT.clone()));
		assertEquals(VaultManager.NOT_CONFIRMED, again.getMessage());
	}

	@Test
	public void aConfirmationIsUsedUpByAnExportPasswordThatIsRefused()
			throws Exception {
		VaultManager m = created();
		VaultManager.MasterConfirmation confirmed =
				m.confirmMasterPassword(PASSWORD.clone());
		assertThrows(IllegalArgumentException.class,
				() -> m.exportVault(confirmed, "Seven7&".toCharArray()));
		SecurityException again = assertThrows(SecurityException.class,
				() -> m.exportVault(confirmed, EXPORT.clone()));
		assertEquals(VaultManager.NOT_CONFIRMED, again.getMessage());
	}

	@Test
	public void aConfirmationEndsWithTheLockAndWithANewerOne()
			throws Exception {
		VaultManager m = created();
		VaultManager.MasterConfirmation beforeLock =
				m.confirmMasterPassword(PASSWORD.clone());
		m.lockVault();
		assertTrue(m.unlockVault(PASSWORD.clone()));
		assertThrows(SecurityException.class,
				() -> m.exportVault(beforeLock, EXPORT.clone()));

		VaultManager.MasterConfirmation older =
				m.confirmMasterPassword(PASSWORD.clone());
		VaultManager.MasterConfirmation newer =
				m.confirmMasterPassword(PASSWORD.clone());
		assertThrows(SecurityException.class,
				() -> m.exportVault(older, EXPORT.clone()));
		assertThrows(SecurityException.class,
				() -> m.exportVault(newer, EXPORT.clone()));

		VaultManager.MasterConfirmation dropped =
				m.confirmMasterPassword(PASSWORD.clone());
		m.discard(dropped);
		assertThrows(SecurityException.class,
				() -> m.exportVault(dropped, EXPORT.clone()));

		VaultManager.MasterConfirmation late =
				m.confirmMasterPassword(PASSWORD.clone());
		ShadowSystemClock.advanceBy(Duration.ofMillis(
				VaultManager.CONFIRMATION_LIFETIME_MS + 1));
		m.updateActivity();
		assertThrows(SecurityException.class,
				() -> m.exportVault(late, EXPORT.clone()));
	}

	@Test
	public void aWrongPasswordCountsLikeAWrongUnlockAndLocksOut()
			throws Exception {
		VaultManager m = created();

		assertEquals(VaultManager.WRONG_PASSWORD, refusal(m, WRONG));
		assertTrue(refusal(m, PASSWORD)
				.startsWith(VaultManager.TOO_MANY_ATTEMPTS));
		SecurityException wipeRefused = assertThrows(SecurityException.class,
				() -> m.requireMasterPassword(PASSWORD.clone()));
		assertTrue(wipeRefused.getMessage()
				.startsWith(VaultManager.TOO_MANY_ATTEMPTS));
		m.lockVault();
		SecurityException unlockRefused = assertThrows(
				SecurityException.class,
				() -> m.unlockVault(PASSWORD.clone()));
		assertTrue(unlockRefused.getMessage()
				.startsWith(VaultManager.TOO_MANY_ATTEMPTS));

		waitOutTheLockout();
		assertTrue(m.unlockVault(PASSWORD.clone()));
		assertNotNull(m.confirmMasterPassword(PASSWORD.clone()));
	}

	@Test
	public void theScreenExportsNothingWithoutTheRightVaultPassword()
			throws Exception {
		VaultManager m = created();
		VaultViewModel vm = screens(m);

		Exported unconfirmed = new Exported();
		vm.exportVault(null, EXPORT.clone(), unconfirmed);
		assertNull(unconfirmed.written);
		assertNotNull(unconfirmed.error);

		char[] typed = WRONG.clone();
		Asked wrong = new Asked();
		vm.confirmMasterPassword(typed, wrong);
		assertNull(wrong.confirmation);
		assertEquals(app.getString(R.string.vault_incorrect_password),
				wrong.refused);
		assertArrayEquals(new char[typed.length], typed);

		Asked lockedOut = new Asked();
		vm.confirmMasterPassword(PASSWORD.clone(), lockedOut);
		assertNull(lockedOut.confirmation);
		assertEquals(app.getString(R.string.vault_msg_too_many_attempts),
				lockedOut.refused);

		waitOutTheLockout();
		char[] right = PASSWORD.clone();
		Asked asked = new Asked();
		vm.confirmMasterPassword(right, asked);
		assertNotNull(asked.confirmation);
		assertArrayEquals(new char[right.length], right);
		Exported exported = new Exported();
		vm.exportVault(asked.confirmation, EXPORT.clone(), exported);
		assertNull(exported.error);
		assertTrue(exported.written.length > 0);

		Exported reused = new Exported();
		vm.exportVault(asked.confirmation, EXPORT.clone(), reused);
		assertNull(reused.written);
	}

	@Test
	public void aWipeWithoutTheRightVaultPasswordDeletesNothing()
			throws Exception {
		VaultManager m = created();
		VaultViewModel vm = screens(m);

		char[] typed = WRONG.clone();
		vm.wipeVault(typed);
		assertArrayEquals(new char[typed.length], typed);
		assertEquals(app.getString(R.string.vault_incorrect_password),
				vm.getErrorMessage().getValue());
		assertTrue(m.vaultExists());
		assertTrue(m.isUnlocked());
		assertEquals(1, m.listItems().size());
		assertEquals(Collections.emptyList(), wiped);

		vm.wipeVault(PASSWORD.clone());
		assertEquals(app.getString(R.string.vault_msg_too_many_attempts),
				vm.getErrorMessage().getValue());
		assertTrue(m.vaultExists());
		assertEquals(Collections.emptyList(), wiped);

		waitOutTheLockout();
		m.updateActivity();
		char[] right = PASSWORD.clone();
		vm.wipeVault(right);
		assertArrayEquals(new char[right.length], right);
		assertFalse(m.vaultExists());
		assertEquals(Arrays.asList("wallet files"), wiped);
	}
}
