package com.professor.zerion.android.vault;

import android.app.Application;
import android.net.Uri;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.crypto.VaultCrypto;
import com.professor.zerion.android.vault.model.PasswordEntryCodec;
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
import java.util.Map;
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
	private final Queue<Runnable> imports = new ArrayDeque<>();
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
		VaultViewModel vm = new VaultViewModel(app, m, queued::add,
				new WalletStore(m), gate, () -> () -> true);
		vm.runImportsOn(imports::add);
		return vm;
	}

	private void runQueued() {
		while (!queued.isEmpty() || !imports.isEmpty()) {
			Runnable next = queued.poll();
			if (next == null) next = imports.poll();
			next.run();
		}
	}

	private void runImports() {
		Runnable next;
		while ((next = imports.poll()) != null) next.run();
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
		assertNull(imports.peek());
	}

	@Test
	public void readingAndImportingStayOffTheDatabaseThread()
			throws Exception {
		byte[] file = exportOf(filledSource());
		VaultManager target = vault("target");
		VaultViewModel vm = screens(target);
		VaultManager.MasterConfirmation confirmation = confirmed(vm);
		runQueued();

		assertTrue(vm.readImportFile(picked(file)));
		assertNull(queued.peek());
		assertEquals(1, imports.size());
		runImports();
		assertEquals(Phase.FILE_READY, phase(vm));

		assertTrue(vm.importVault(confirmation, EXPORT.clone()));
		assertNull(queued.peek());
		assertEquals(1, imports.size());
		assertEquals(0, target.listItems().size());
		runImports();
		ImportState done = vm.getImportState().getValue();
		assertEquals(Phase.DONE, done.phase);
		assertEquals(2, done.added);
		assertEquals(2, target.listItems().size());
	}

	@Test
	public void aFileWithoutItemsEndsAsDoneWithNothingCounted()
			throws Exception {
		VaultManager source = vault("wallets only");
		new WalletStore(source).createWallet(WalletCoin.BTC, "Savings",
				"abandon abandon abandon ability".toCharArray(), null);
		byte[] file = exportOf(source);
		assertEquals(56, file.length);
		VaultManager target = vault("target");
		VaultViewModel vm = screens(target);

		assertTrue(vm.readImportFile(picked(file)));
		runQueued();
		assertEquals(Phase.FILE_READY, phase(vm));
		assertTrue(vm.importVault(confirmed(vm), EXPORT.clone()));
		runQueued();

		ImportState done = vm.getImportState().getValue();
		assertEquals(Phase.DONE, done.phase);
		assertEquals(0, done.added);
		assertEquals(0, done.alreadyPresent);
		assertEquals(0, done.walletItemsSkipped);
		assertEquals(0, target.listItems().size());
	}

	private List<String> exportRefusal(VaultManager m) {
		VaultViewModel vm = screens(m);
		List<String> seen = new java.util.ArrayList<>();
		vm.exportVault(confirmed(vm), EXPORT.clone(),
				new VaultViewModel.ExportCallback() {
					@Override
					public void onExportSuccess(byte[] data) {
						seen.add("saved");
					}

					@Override
					public void onExportError(String error) {
						seen.add("toast: " + error);
					}

					@Override
					public void onExportEntryTooLarge(String message) {
						seen.add("dialog: " + message);
					}
				});
		runQueued();
		return seen;
	}

	@Test
	public void anExportStoppedByOneEntryShowsItsNameCleanedAndCut()
			throws Exception {
		byte[] tooLong = new byte[VaultManager.MAX_TEXT_ITEM_BYTES + 1];
		String forty = "0123456789012345678901234567890123456789";

		VaultManager shortName = vault("short");
		shortName.addItem(VaultItem.ItemType.NOTE, "Diary\u202E\n 2026",
				tooLong);
		assertEquals(Collections.singletonList("dialog: " + app.getString(
				R.string.imp13_export_entry_too_large, "Diary 2026")),
				exportRefusal(shortName));
		assertTrue(app.getString(R.string.imp13_export_entry_too_large,
				"Diary 2026").startsWith("The entry Diary 2026 is larger"));

		VaultManager exact = vault("exact");
		exact.addItem(VaultItem.ItemType.PASSWORD, forty, tooLong);
		assertEquals(Collections.singletonList("dialog: " + app.getString(
				R.string.imp13_export_entry_too_large, forty)),
				exportRefusal(exact));

		VaultManager longName = vault("long");
		longName.addItem(VaultItem.ItemType.PASSWORD,
				forty + "and more that does not fit", tooLong);
		assertEquals(Collections.singletonList("dialog: " + app.getString(
				R.string.imp13_export_entry_too_large, forty + "\u2026")),
				exportRefusal(longName));

		VaultManager sealed = vault("sealed");
		sealed.addItem(VaultItem.ItemType.NOTE,
				com.professor.zerion.android.vault.crypto.ProtectedNoteCodec
						.TITLE_PREFIX + "Letters", tooLong);
		assertEquals(Collections.singletonList("dialog: " + app.getString(
				R.string.imp13_export_entry_too_large, "Letters")),
				exportRefusal(sealed));

		VaultManager noName = vault("no name");
		noName.addItem(VaultItem.ItemType.NOTE, "\u202E\n", tooLong);
		assertEquals(Collections.singletonList("toast: " + app.getString(
				R.string.imp13_export_too_large)), exportRefusal(noName));

		VaultManager wholeVault = vault("whole");
		wholeVault.addItem(VaultItem.ItemType.DOCUMENT, "plan.pdf",
				new byte[3000]);
		wholeVault.setExportLimits(1000, 100);
		assertEquals(Collections.singletonList("toast: " + app.getString(
				R.string.imp13_export_too_large)), exportRefusal(wholeVault));
	}

	@Test
	public void cancelStopsARunningImportAndLeavesNothing() throws Exception {
		byte[] file = exportOf(filledSource());
		VaultManager target = vault("target");
		File vaultDir = new File(new File(dir, "target"), "vault");
		VaultViewModel vm = screens(target);

		assertTrue(vm.readImportFile(picked(file)));
		runQueued();
		char[] typed = EXPORT.clone();
		assertTrue(vm.importVault(confirmed(vm), typed));
		assertEquals(Phase.IMPORTING, phase(vm));
		vm.cancelImport();
		assertEquals(Phase.IMPORTING, phase(vm));
		runQueued();

		assertEquals(Phase.IDLE, phase(vm));
		assertArrayEquals(new char[typed.length], typed);
		assertFalse(target.isLockedNow());
		target.invalidateCache();
		assertEquals(0, target.listItems().size());
		assertFalse(new File(vaultDir, "items_import_temp").exists());
		String[] items = new File(vaultDir, "items").list();
		assertTrue(items == null || items.length == 0);

		assertTrue(vm.readImportFile(picked(file)));
		assertEquals(Phase.READING, phase(vm));
		vm.cancelImport();
		assertEquals(Phase.IDLE, phase(vm));
		runQueued();
		assertEquals(Phase.IDLE, phase(vm));
		assertFalse(vm.importVault(confirmed(vm), EXPORT.clone()));

		VaultManager other = vault("other");
		other.addItem(VaultItem.ItemType.NOTE, "three",
				"third".getBytes(StandardCharsets.UTF_8));
		assertTrue(vm.readImportFile(picked(file)));
		vm.cancelImport();
		assertTrue(vm.readImportFile(picked(exportOf(other))));
		assertEquals(2, imports.size());
		imports.poll().run();
		assertEquals(Phase.READING, phase(vm));
		runQueued();
		assertEquals(Phase.FILE_READY, phase(vm));
		assertTrue(vm.importVault(confirmed(vm), EXPORT.clone()));
		runQueued();
		ImportState done = vm.getImportState().getValue();
		assertEquals(Phase.DONE, done.phase);
		assertEquals(1, done.added);
		assertEquals(1, target.listItems().size());
		assertEquals("three", target.listItems().get(0).name);
	}

	@Test
	public void listsDoNotReadANoteOrPasswordEntryOverTheLimit()
			throws Exception {
		int limit = VaultManager.MAX_TEXT_ITEM_BYTES;
		VaultManager m = vault("only");
		byte[] letters = new byte[limit + 1];
		Arrays.fill(letters, (byte) 'a');
		char[] longNote = new char[limit];
		Arrays.fill(longNote, 'n');
		VaultItem small = m.addItem(VaultItem.ItemType.NOTE, "small",
				"short text".getBytes(StandardCharsets.UTF_8));
		VaultItem edge = m.addItem(VaultItem.ItemType.NOTE, "edge",
				Arrays.copyOf(letters, limit));
		VaultItem big = m.addItem(VaultItem.ItemType.NOTE, "big", letters);
		VaultItem bookmark = m.addItem(VaultItem.ItemType.PASSWORD, "Forum",
				PasswordEntryCodec.encodeBookmark("Forum",
						"http://forumexampleforumexample.onion/", "weekly"));
		VaultItem bigBookmark = m.addItem(VaultItem.ItemType.PASSWORD, "Wide",
				PasswordEntryCodec.encodeBookmark("Wide",
						"http://wideexamplewideexamplewide.onion/",
						new String(longNote)));
		assertTrue(bigBookmark.size > limit);
		assertTrue(PasswordEntryCodec.isBookmark(
				m.getItemContent(bigBookmark.id)));
		VaultViewModel vm = screens(m);

		vm.loadNotePreviews(m.listItems());
		runQueued();
		Map<String, String> previews = vm.getNotePreviews().getValue();
		assertNotNull(previews);
		assertEquals("short text", previews.get(small.id));
		assertNotNull(previews.get(edge.id));
		assertFalse(previews.containsKey(big.id));

		vm.loadVaultItems();
		runQueued();
		Map<String, String> bookmarks = vm.getBookmarks().getValue();
		assertNotNull(bookmarks);
		assertEquals("http://forumexampleforumexample.onion/",
				bookmarks.get(bookmark.id));
		assertFalse(bookmarks.containsKey(bigBookmark.id));
		assertEquals(5, vm.getVaultItems().getValue().size());
	}

	private List<String> thumbnailOf(VaultViewModel vm, String id) {
		List<String> seen = Collections.synchronizedList(
				new java.util.ArrayList<>());
		vm.getThumbnail(id, new VaultViewModel.ThumbnailCallback() {
			@Override
			public void onThumbnailRetrieved(byte[] thumbnail) {
				seen.add("read " + thumbnail.length);
			}

			@Override
			public void onError(String error) {
				seen.add("skipped");
			}
		});
		runQueued();
		long end = System.currentTimeMillis() + 20_000;
		while (seen.isEmpty() && System.currentTimeMillis() < end) {
			shadowOf(android.os.Looper.getMainLooper()).idle();
			Thread.yield();
		}
		return new java.util.ArrayList<>(seen);
	}

	@Test
	public void aGalleryRowDoesNotReadAnImageOverTheLimit() throws Exception {
		VaultManager m = vault("only");
		VaultItem fits = m.addItem(VaultItem.ItemType.IMAGE, "fits.jpg",
				new byte[5000]);
		VaultItem over = m.addItem(VaultItem.ItemType.IMAGE, "over.jpg",
				new byte[5001]);
		VaultViewModel vm = screens(m);
		java.lang.reflect.Field limit = VaultViewModel.class
				.getDeclaredField("thumbnailSourceLimit");
		limit.setAccessible(true);
		assertEquals(64L * 1024 * 1024, limit.getLong(vm));
		limit.setLong(vm, 5000);

		assertEquals(Collections.singletonList("read 5000"),
				thumbnailOf(vm, fits.id));
		assertEquals(Collections.singletonList("skipped"),
				thumbnailOf(vm, over.id));
		assertEquals(Collections.singletonList("skipped"),
				thumbnailOf(vm, "0f8fad5b-d9cb-469f-a165-70867728950e"));
	}
}
