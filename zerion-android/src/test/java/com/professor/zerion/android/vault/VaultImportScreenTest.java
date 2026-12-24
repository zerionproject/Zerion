package com.professor.zerion.android.vault;

import android.app.Application;
import android.net.Uri;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.crypto.VaultCrypto;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.net.TorSocksGate;
import com.professor.zerion.android.vault.storage.VaultLocation;
import com.professor.zerion.android.vault.ui.VaultViewModel;
import com.professor.zerion.android.vault.ui.VaultViewModel.ImportState;
import com.professor.zerion.android.vault.ui.VaultViewModel.ImportState.Phase;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Queue;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.util.IoUtils.deleteFileOrDir;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
public class VaultImportScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final char[] PASSWORD = "vault password 4&Rt".toCharArray();
	private static final char[] EXPORT = "export password 9(Kk".toCharArray();
	private static final char[] WRONG = "export password 9(Kx".toCharArray();

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private final Application app = RuntimeEnvironment.getApplication();
	private final Queue<Runnable> queued = new ArrayDeque<>();
	private File dir;
	private int files;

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
		dir = Files.createTempDirectory("vault-import-screen").toFile();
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

	private VaultManager vault(String name) throws Exception {
		File vaultDir = new File(new File(dir, name), "vault");
		VaultManager m = new VaultManager(app, new VaultLocation() {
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
				return "zerion_vault_master_key_screen_" + name;
			}

			@Override
			public List<File> allVaultDirectories() {
				return Collections.singletonList(vaultDir);
			}

			@Override
			public void onUnlocked() {
			}
		}, kdf);
		m.createVault(PASSWORD.clone());
		return m;
	}

	private VaultViewModel screens(VaultManager m) {
		TorSocksGate gate = mock(TorSocksGate.class);
		when(gate.port()).thenReturn(1);
		return new VaultViewModel(app, m, queued::add, new WalletStore(m),
				gate, () -> () -> true);
	}

	private void runQueued() {
		Runnable next;
		while ((next = queued.poll()) != null) next.run();
	}

	private byte[] exportOf(VaultManager source) throws Exception {
		return source.exportVault(
				source.confirmMasterPassword(PASSWORD.clone()),
				EXPORT.clone());
	}

	private byte[] olderExportOf(VaultManager source) throws Exception {
		byte[] salt = new byte[32];
		Arrays.fill(salt, (byte) 5);
		byte[] key = kdf.derive(EXPORT.clone(), salt,
				VaultManager.STRONG_KDF);
		VaultCrypto crypto = new VaultCrypto();
		List<VaultItem> items = source.listItems();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeInt(3);
		out.writeInt(2);
		out.write(salt);
		out.writeInt(VaultManager.STRONG_KDF.memoryKb);
		out.writeInt(VaultManager.STRONG_KDF.iterations);
		out.writeInt(VaultManager.STRONG_KDF.parallelism);
		out.writeInt(items.size());
		for (VaultItem item : items) {
			byte[] metadata = crypto.encrypt(item.serializeMetadata(), key,
					"zerion-vault-export-meta".getBytes(
							StandardCharsets.UTF_8)).toBytes();
			out.writeInt(metadata.length);
			out.write(metadata);
			byte[] content = crypto.encrypt(source.getItemContent(item.id),
					key, item.id.getBytes()).toBytes();
			out.writeInt(content.length);
			out.write(content);
		}
		return bytes.toByteArray();
	}

	private Uri picked(byte[] content) {
		Uri uri = Uri.parse("content://test/backup" + (files++) + ".vbk");
		shadowOf(app.getContentResolver()).registerInputStream(uri,
				new ByteArrayInputStream(content));
		return uri;
	}

	private static Phase phase(VaultViewModel vm) {
		ImportState state = vm.getImportState().getValue();
		assertNotNull(state);
		return state.phase;
	}

	private static int failure(VaultViewModel vm) {
		ImportState state = vm.getImportState().getValue();
		assertNotNull(state);
		assertEquals(Phase.FAILED, state.phase);
		return state.failure;
	}

	private VaultManager.MasterConfirmation confirmed(VaultViewModel vm) {
		VaultManager.MasterConfirmation[] given =
				new VaultManager.MasterConfirmation[1];
		vm.confirmMasterPassword(PASSWORD.clone(),
				new VaultViewModel.MasterPasswordCallback() {
					@Override
					public void onConfirmed(
							VaultManager.MasterConfirmation c) {
						given[0] = c;
					}

					@Override
					public void onRefused(String message) {
					}
				});
		runQueued();
		assertNotNull(given[0]);
		return given[0];
	}

	private VaultManager filledSource() throws Exception {
		VaultManager source = vault("source");
		source.addItem(VaultItem.ItemType.NOTE, "one",
				"first".getBytes(StandardCharsets.UTF_8));
		source.addItem(VaultItem.ItemType.DOCUMENT, "two", new byte[3000]);
		new WalletStore(source).createWallet(WalletCoin.BTC, "Savings",
				"abandon abandon abandon ability".toCharArray(), null);
		return source;
	}

	@Test
	public void theScreenImportsOnceAndReportsWhatWasAdded()
			throws Exception {
		byte[] file = olderExportOf(filledSource());
		VaultManager target = vault("target");
		VaultViewModel vm = screens(target);
		assertEquals(Phase.IDLE, phase(vm));

		assertTrue(vm.readImportFile(picked(file)));
		assertEquals(Phase.READING, phase(vm));
		assertFalse(vm.readImportFile(picked(file)));
		assertFalse(vm.importVault(null, EXPORT.clone()));
		runQueued();
		assertEquals(Phase.FILE_READY, phase(vm));

		VaultManager.MasterConfirmation confirmation = confirmed(vm);
		char[] typed = EXPORT.clone();
		assertTrue(vm.importVault(confirmation, typed));
		assertEquals(Phase.IMPORTING, phase(vm));
		assertFalse(vm.readImportFile(picked(file)));
		char[] second = EXPORT.clone();
		assertFalse(vm.importVault(confirmation, second));
		assertArrayEquals(new char[second.length], second);
		vm.cancelImport();
		assertEquals(Phase.IMPORTING, phase(vm));
		assertEquals(0, target.listItems().size());
		runQueued();

		ImportState done = vm.getImportState().getValue();
		assertEquals(Phase.DONE, done.phase);
		assertEquals(2, done.added);
		assertEquals(0, done.alreadyPresent);
		assertEquals(1, done.walletItemsSkipped);
		assertArrayEquals(new char[typed.length], typed);
		assertEquals(2, target.listItems().size());
		vm.cancelImport();
		assertEquals(Phase.IDLE, phase(vm));

		assertTrue(vm.readImportFile(picked(file)));
		runQueued();
		assertTrue(vm.importVault(confirmed(vm), EXPORT.clone()));
		runQueued();
		ImportState again = vm.getImportState().getValue();
		assertEquals(Phase.DONE, again.phase);
		assertEquals(0, again.added);
		assertEquals(2, again.alreadyPresent);
		assertEquals(1, again.walletItemsSkipped);
		assertEquals(2, target.listItems().size());
		vm.cancelImport();

		VaultManager source = vault("second");
		source.addItem(VaultItem.ItemType.NOTE, "three",
				"third".getBytes(StandardCharsets.UTF_8));
		new WalletStore(source).createWallet(WalletCoin.BTC, "Savings",
				"abandon abandon abandon ability".toCharArray(), null);
		assertTrue(vm.readImportFile(picked(exportOf(source))));
		runQueued();
		assertTrue(vm.importVault(confirmed(vm), EXPORT.clone()));
		runQueued();
		ImportState fresh = vm.getImportState().getValue();
		assertEquals(Phase.DONE, fresh.phase);
		assertEquals(1, fresh.added);
		assertEquals(0, fresh.alreadyPresent);
		assertEquals(0, fresh.walletItemsSkipped);
		assertEquals(3, target.listItems().size());
	}

	@Test
	public void everyRefusalHasItsOwnTextAndAddsNothing() throws Exception {
		byte[] file = exportOf(filledSource());
		VaultManager target = vault("target");
		VaultViewModel vm = screens(target);

		assertTrue(vm.readImportFile(picked(
				"a holiday photo, not a backup".getBytes(
						StandardCharsets.UTF_8))));
		runQueued();
		assertEquals(R.string.imp13_fail_not_backup, failure(vm));

		assertTrue(vm.readImportFile(picked(
				Arrays.copyOf(file, file.length - 7))));
		runQueued();
		assertEquals(R.string.imp13_fail_damaged, failure(vm));

		assertTrue(vm.readImportFile(Uri.parse("content://test/missing")));
		runQueued();
		assertEquals(R.string.imp13_fail_read, failure(vm));

		assertTrue(vm.readImportFile(picked(file)));
		runQueued();
		assertEquals(Phase.FILE_READY, phase(vm));
		assertTrue(vm.importVault(confirmed(vm), WRONG.clone()));
		runQueued();
		assertEquals(R.string.imp13_fail_wrong_password, failure(vm));

		assertTrue(vm.readImportFile(picked(file)));
		runQueued();
		assertTrue(vm.importVault(null, EXPORT.clone()));
		runQueued();
		assertEquals(R.string.imp13_fail_not_confirmed, failure(vm));

		assertTrue(vm.readImportFile(picked(file)));
		runQueued();
		VaultManager.MasterConfirmation confirmation = confirmed(vm);
		assertTrue(vm.importVault(confirmation, EXPORT.clone()));
		target.lockVault();
		runQueued();
		assertEquals(R.string.imp13_fail_locked, failure(vm));

		assertTrue(target.unlockVault(PASSWORD.clone()));
		assertEquals(0, target.listItems().size());
		for (int text : new int[] {R.string.imp13_fail_not_backup,
				R.string.imp13_fail_damaged, R.string.imp13_fail_read,
				R.string.imp13_fail_wrong_password,
				R.string.imp13_fail_not_confirmed,
				R.string.imp13_fail_locked}) {
			assertFalse(app.getString(text).isEmpty());
		}
	}

	@Test
	public void aLockDropsAPickedFileAndALockedVaultReadsNone()
			throws Exception {
		byte[] file = exportOf(filledSource());
		VaultManager target = vault("target");
		VaultViewModel vm = screens(target);

		assertTrue(vm.readImportFile(picked(file)));
		runQueued();
		assertEquals(Phase.FILE_READY, phase(vm));
		target.lockVault();
		assertEquals(Phase.IDLE, phase(vm));
		assertTrue(target.unlockVault(PASSWORD.clone()));
		char[] typed = EXPORT.clone();
		assertFalse(vm.importVault(confirmed(vm), typed));
		assertArrayEquals(new char[typed.length], typed);
		assertEquals(0, target.listItems().size());

		assertTrue(vm.readImportFile(picked(file)));
		target.lockVault();
		runQueued();
		assertEquals(Phase.IDLE, phase(vm));

		assertTrue(vm.readImportFile(picked(file)));
		assertEquals(R.string.imp13_fail_locked, failure(vm));
		assertNull(queued.peek());
	}
}
