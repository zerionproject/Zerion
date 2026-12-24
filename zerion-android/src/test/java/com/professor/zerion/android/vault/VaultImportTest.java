package com.professor.zerion.android.vault;

import android.app.Application;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.VaultManager.ImportRefusedException;
import com.professor.zerion.android.vault.VaultManager.ImportRefusedException.Reason;
import com.professor.zerion.android.vault.VaultManager.ImportResult;
import com.professor.zerion.android.vault.crypto.ProtectedNoteCodec;
import com.professor.zerion.android.vault.crypto.VaultCrypto;
import com.professor.zerion.android.vault.model.PasswordEntry;
import com.professor.zerion.android.vault.model.PasswordEntryCodec;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.model.VaultItem.ItemType;
import com.professor.zerion.android.vault.storage.VaultLocation;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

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
		FailingDirectorySyncShadow.class})
public class VaultImportTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final char[] PASSWORD = "vault password 4&Rt".toCharArray();
	private static final char[] EXPORT = "export password 9(Kk".toCharArray();
	private static final char[] WRONG = "export password 9(Kx".toCharArray();
	private static final char[] NOTE_PASSWORD = "note pass 7".toCharArray();
	private static final char[] DOCUMENT_PASSWORD =
			"document pass 3".toCharArray();
	private static final byte[] META_AAD = "zerion-vault-export-meta"
			.getBytes(StandardCharsets.UTF_8);
	private static final int HEADER = 56;

	private final Application app = RuntimeEnvironment.getApplication();
	private final VaultCrypto crypto = new VaultCrypto();
	private File dir;
	private volatile Runnable duringDerivation;
	private final AtomicInteger derived = new AtomicInteger();

	private final VaultManager.PasswordKdf kdf = (password, salt, params) -> {
		derived.incrementAndGet();
		Runnable during = duringDerivation;
		if (during != null) {
			duringDerivation = null;
			during.run();
		}
		return derive(password, salt, params.toBytes());
	};

	private static byte[] derive(char[] password, byte[] salt,
			byte[] params) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(salt, "HmacSHA256"));
			mac.update(new String(password).getBytes(StandardCharsets.UTF_8));
			return mac.doFinal(params);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	@Before
	public void setUp() throws Exception {
		dir = Files.createTempDirectory("vault-import").toFile();
		FailingDirectorySyncShadow.fail = false;
		clearKeyStore();
	}

	@After
	public void tearDown() throws Exception {
		FailingDirectorySyncShadow.fail = false;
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

	private File vaultDir(String name) {
		return new File(new File(dir, name), "vault");
	}

	private VaultManager vault(String name) throws Exception {
		VaultManager m = reopen(name);
		m.createVault(PASSWORD.clone());
		return m;
	}

	private VaultManager reopen(String name) {
		File vaultDir = vaultDir(name);
		return new VaultManager(app, new VaultLocation() {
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
				return "zerion_vault_master_key_import_" + name;
			}

			@Override
			public List<File> allVaultDirectories() {
				return Collections.singletonList(vaultDir);
			}

			@Override
			public void onUnlocked() {
			}
		}, kdf);
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] pattern(int length, int seed) {
		byte[] out = new byte[length];
		for (int i = 0; i < length; i++) out[i] = (byte) (i * 31 + seed);
		return out;
	}

	private static final class Filled {

		final Map<String, byte[]> plain = new LinkedHashMap<>();
		String protectedNoteId;
		String protectedDocumentId;
		String openWalletId;
		String guardedWalletId;
		int walletItems;
	}

	private Filled fill(VaultManager m) throws Exception {
		Filled f = new Filled();
		keep(f, m.addItem(ItemType.NOTE, "Shopping", bytes("milk, bread")),
				bytes("milk, bread"));
		keep(f, m.addItem(ItemType.NOTE, "Empty", new byte[0]), new byte[0]);
		byte[] sealedNote = ProtectedNoteCodec.seal("dear diary",
				NOTE_PASSWORD.clone());
		VaultItem protectedNote = m.addItem(ItemType.NOTE,
				ProtectedNoteCodec.TITLE_PREFIX + "Diary", sealedNote);
		keep(f, protectedNote, sealedNote);
		f.protectedNoteId = protectedNote.id;
		keep(f, m.addItem(ItemType.IMAGE, "photo.jpg", pattern(9000, 1)),
				pattern(9000, 1));
		keep(f, m.addItem(ItemType.VIDEO, "clip.mp4", pattern(4093, 2)),
				pattern(4093, 2));
		keep(f, m.addItem(ItemType.AUDIO, "memo.m4a", pattern(700, 3)),
				pattern(700, 3));
		keep(f, m.addItem(ItemType.DOCUMENT, "plan.pdf", pattern(5000, 4)),
				pattern(5000, 4));
		VaultItem protectedDocument = m.addItemWithPassword(
				ItemType.DOCUMENT, "secret.txt", bytes("for my eyes"),
				DOCUMENT_PASSWORD.clone());
		keep(f, protectedDocument, bytes("for my eyes"));
		f.protectedDocumentId = protectedDocument.id;
		byte[] login = PasswordEntryCodec.encode("Mail", "me@example.org",
				"hunter2 hunter2", "https://mail.example.org", "work");
		keep(f, m.addItem(ItemType.PASSWORD, "Mail", login), login);
		byte[] bookmark = PasswordEntryCodec.encodeBookmark("Forum",
				"http://forumexampleforumexample.onion/", "weekly");
		keep(f, m.addItem(ItemType.PASSWORD, "Forum", bookmark), bookmark);

		WalletStore wallets = new WalletStore(m);
		f.openWalletId = wallets.createWallet(WalletCoin.BTC, "Savings",
				"abandon abandon abandon ability".toCharArray(), null);
		f.guardedWalletId = wallets.createWallet(WalletCoin.ETH, "Travel",
				"zoo zoo zoo wrong".toCharArray(),
				"wallet pass".toCharArray());
		wallets.writeWalletSecret(f.openWalletId, "seen-balance",
				bytes("12345"));
		wallets.writeSettings("{\"auth\":\"x\"}");
		wallets.writeSpendJournal(f.openWalletId, "{\"pending\":1}");
		f.walletItems = 5;
		return f;
	}

	private static void keep(Filled f, VaultItem item, byte[] plain) {
		f.plain.put(item.id, plain);
	}

	private static Map<String, VaultItem> byId(VaultManager m)
			throws Exception {
		m.invalidateCache();
		Map<String, VaultItem> out = new TreeMap<>();
		for (VaultItem item : m.listItems()) out.put(item.id, item);
		return out;
	}

	private String stored(String name) throws Exception {
		assertFalse(staging(name).exists());
		return items(name);
	}

	private File staging(String name) {
		return new File(vaultDir(name), "items_import_temp");
	}

	private String items(String name) throws Exception {
		File vaultDir = vaultDir(name);
		StringBuilder out = new StringBuilder();
		File[] items = new File(vaultDir, "items").listFiles();
		if (items == null) return "";
		Arrays.sort(items);
		for (File item : items) {
			out.append(item.getName());
			File[] files = item.listFiles();
			if (files != null) {
				Arrays.sort(files);
				for (File file : files) {
					out.append(' ').append(file.getName()).append('=')
							.append(hex(MessageDigest.getInstance("SHA-256")
									.digest(Files.readAllBytes(
											file.toPath()))));
				}
			}
			out.append('\n');
		}
		return out.toString();
	}

	private static String hex(byte[] bytes) {
		StringBuilder out = new StringBuilder();
		for (byte b : bytes) out.append(String.format("%02x", b));
		return out.toString();
	}

	private byte[] export(VaultManager m) throws Exception {
		return m.exportVault(m.confirmMasterPassword(PASSWORD.clone()),
				EXPORT.clone());
	}

	private static ImportResult unconfirmed(VaultManager m, byte[] file,
			char[] password) throws Exception {
		return m.importChecked(file, password.clone(),
				m.getLockGeneration());
	}

	private static Reason refusal(VaultManager m, byte[] file,
			char[] password) {
		ImportRefusedException e = assertThrows(ImportRefusedException.class,
				() -> unconfirmed(m, file, password));
		return e.reason;
	}

	private static final class Part {

		final int metadataLength;
		final int metadata;
		final int contentLength;
		final int content;
		final int end;

		Part(int metadataLength, int metadata, int contentLength,
				int content, int end) {
			this.metadataLength = metadataLength;
			this.metadata = metadata;
			this.contentLength = contentLength;
			this.content = content;
			this.end = end;
		}
	}

	private static List<Part> parts(byte[] file) {
		ByteBuffer in = ByteBuffer.wrap(file);
		int count = in.getInt(HEADER - 4);
		List<Part> out = new ArrayList<>();
		int at = HEADER;
		for (int i = 0; i < count; i++) {
			int metadataLength = at;
			int metadata = at + 4;
			int contentLength = metadata + in.getInt(metadataLength);
			int content = contentLength + 4;
			int end = content + in.getInt(contentLength);
			out.add(new Part(metadataLength, metadata, contentLength,
					content, end));
			at = end;
		}
		assertEquals(file.length, at);
		return out;
	}

	private static final class Entry {

		final VaultItem item;
		final byte[] content;
		final byte[] metadata;

		Entry(VaultItem item, byte[] content) {
			this(item, content, item.serializeMetadata());
		}

		Entry(VaultItem item, byte[] content, byte[] metadata) {
			this.item = item;
			this.content = content;
			this.metadata = metadata;
		}
	}

	private static Entry entry(String id, ItemType type, String name,
			byte[] content) {
		return new Entry(new VaultItem(id, type, name, 1_700_000_000_000L,
				1_700_000_500_000L, content.length, new byte[0], false,
				new byte[0], VaultItem.DEFAULT_EXTRA_MEMORY_KB,
				VaultItem.DEFAULT_EXTRA_ITERATIONS,
				VaultItem.DEFAULT_EXTRA_PARALLELISM, new byte[40],
				new byte[12], 1), content);
	}

	private byte[] crafted(int format, char[] keyPassword, int declaredCount,
			List<Entry> entries) throws Exception {
		byte[] salt = pattern(32, 9);
		ByteBuffer params = ByteBuffer.allocate(12)
				.putInt(VaultManager.STRONG_KDF.memoryKb)
				.putInt(VaultManager.STRONG_KDF.iterations)
				.putInt(VaultManager.STRONG_KDF.parallelism);
		byte[] key = derive(keyPassword, salt,
				VaultManager.STRONG_KDF.toBytes());
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeInt(format);
		out.writeInt(2);
		out.write(salt);
		out.write(params.array());
		out.writeInt(declaredCount);
		for (Entry e : entries) {
			byte[] metadata = e.metadata;
			if (format >= 3) {
				metadata = crypto.encrypt(metadata, key, META_AAD).toBytes();
			}
			out.writeInt(metadata.length);
			out.write(metadata);
			byte[] content = crypto.encrypt(e.content, key,
					e.item.id.getBytes()).toBytes();
			out.writeInt(content.length);
			out.write(content);
		}
		return bytes.toByteArray();
	}

	private byte[] crafted(Entry... entries) throws Exception {
		return crafted(3, EXPORT, entries.length, Arrays.asList(entries));
	}

	private byte[] olderExport(VaultManager m) throws Exception {
		List<Entry> entries = new ArrayList<>();
		for (VaultItem item : byId(m).values()) {
			entries.add(new Entry(item, m.getItemContent(item.id)));
		}
		return crafted(3, EXPORT, entries.size(), entries);
	}

	private List<VaultItem> written(byte[] file) throws Exception {
		byte[] key = derive(EXPORT, Arrays.copyOfRange(file, 8, 40),
				paramsOf(file));
		List<VaultItem> out = new ArrayList<>();
		for (Part p : parts(file)) {
			byte[] sealed = Arrays.copyOfRange(file, p.metadata,
					p.contentLength);
			out.add(VaultItem.deserializeMetadata(crypto.decrypt(
					VaultCrypto.EncryptedData.fromBytes(sealed), key,
					META_AAD)));
		}
		assertEquals(ByteBuffer.wrap(file).getInt(HEADER - 4), out.size());
		return out;
	}

	@Test
	public void anExportHoldsNoWalletData() throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		assertEquals(f.plain.size() + f.walletItems, byId(source).size());

		byte[] file = export(source);

		List<VaultItem> written = written(file);
		assertEquals(f.plain.size(), written.size());
		TreeSet<String> ids = new TreeSet<>();
		for (VaultItem item : written) {
			assertFalse(item.name, item.type == ItemType.WALLET);
			ids.add(item.id);
		}
		assertEquals(new TreeSet<>(f.plain.keySet()), ids);
		assertFalse(ids.contains(f.openWalletId));
		assertFalse(ids.contains(f.guardedWalletId));
		assertEquals(f.plain.size() + f.walletItems, byId(source).size());
		assertEquals(2, new WalletStore(source).listWallets().size());

		int walletEntries = 0;
		for (VaultItem item : written(olderExport(source))) {
			if (item.type == ItemType.WALLET) walletEntries++;
		}
		assertEquals(f.walletItems, walletEntries);

		VaultManager only = vault("only");
		WalletStore wallets = new WalletStore(only);
		String wallet = wallets.createWallet(WalletCoin.BTC, "Savings",
				"abandon abandon abandon ability".toCharArray(), null);
		wallets.writeWalletSecret(wallet, "seen-balance", bytes("12345"));
		wallets.writeSettings("{\"auth\":\"x\"}");
		wallets.writeSpendJournal(wallet, "{\"pending\":1}");
		assertEquals(4, byId(only).size());
		byte[] empty = export(only);
		assertEquals(HEADER, empty.length);
		assertEquals(0, written(empty).size());
		VaultManager target = vault("target");
		ImportResult none = unconfirmed(target, empty, EXPORT);
		assertEquals(0, none.added + none.alreadyPresent
				+ none.walletItemsSkipped);
		assertEquals("", stored("target"));
		assertEquals(4, byId(only).size());
	}

	@Test
	public void everyKindOfItemComesBackAsItWasExported() throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		Map<String, VaultItem> before = byId(source);
		assertEquals(f.plain.size() + f.walletItems, before.size());
		byte[] file = export(source);

		VaultManager target = vault("target");
		ImportResult result = target.importVault(
				target.confirmMasterPassword(PASSWORD.clone()), file,
				EXPORT.clone());

		assertEquals(f.plain.size(), result.added);
		assertEquals(0, result.alreadyPresent);
		assertEquals(0, result.walletItemsSkipped);
		Map<String, VaultItem> after = byId(target);
		assertEquals(f.plain.keySet(), after.keySet());
		for (Map.Entry<String, byte[]> expected : f.plain.entrySet()) {
			VaultItem was = before.get(expected.getKey());
			VaultItem now = after.get(expected.getKey());
			assertEquals(was.type, now.type);
			assertEquals(was.name, now.name);
			assertEquals(was.createdTimestamp, now.createdTimestamp);
			assertEquals(was.modifiedTimestamp, now.modifiedTimestamp);
			assertEquals(was.size, now.size);
			assertEquals(was.hasExtraPassword, now.hasExtraPassword);
			assertArrayEquals(was.extraPasswordSalt, now.extraPasswordSalt);
			assertEquals(was.extraPasswordMemoryKb,
					now.extraPasswordMemoryKb);
			assertEquals(was.extraPasswordIterations,
					now.extraPasswordIterations);
			assertEquals(was.extraPasswordParallelism,
					now.extraPasswordParallelism);
			assertEquals(was.version, now.version);
			if (now.hasExtraPassword) {
				assertEquals(f.protectedDocumentId, now.id);
				assertArrayEquals(expected.getValue(),
						target.getItemContentWithPassword(now.id,
								DOCUMENT_PASSWORD.clone()));
				assertThrows(SecurityException.class,
						() -> target.getItemContentWithPassword(now.id,
								NOTE_PASSWORD.clone()));
				assertTrue(target.itemHasExtraPassword(now.id));
			} else {
				assertArrayEquals(expected.getValue(),
						target.getItemContent(now.id));
			}
		}
		byte[] sealedNote = target.getItemContent(f.protectedNoteId);
		assertArrayEquals(bytes("dear diary"),
				ProtectedNoteCodec.open(sealedNote, NOTE_PASSWORD.clone()));
		assertNull(ProtectedNoteCodec.open(sealedNote,
				DOCUMENT_PASSWORD.clone()));
		PasswordEntry bookmark = null;
		PasswordEntry login = null;
		for (VaultItem item : after.values()) {
			if (item.type != ItemType.PASSWORD) continue;
			String json = new String(target.getItemContent(item.id),
					StandardCharsets.UTF_8);
			if (PasswordEntryCodec.isBookmark(json)) {
				bookmark = PasswordEntryCodec.decode(json);
			} else {
				login = PasswordEntryCodec.decode(json);
			}
		}
		assertNotNull(bookmark);
		assertNotNull(login);
		assertEquals("http://forumexampleforumexample.onion/", bookmark.url);
		assertEquals("hunter2 hunter2", login.password);
		assertEquals(Collections.<WalletRecord>emptyList(),
				new WalletStore(target).listWallets());
		for (VaultItem item : after.values()) {
			assertFalse(item.type == ItemType.WALLET);
		}

		target.lockVault();
		assertTrue(target.unlockVault(PASSWORD.clone()));
		assertEquals(f.plain.keySet(), byId(target).keySet());
		assertArrayEquals(bytes("milk, bread"), target.getItemContent(
				f.plain.keySet().iterator().next()));
	}

	@Test
	public void theSameFileASecondTimeAddsNothing() throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		byte[] file = export(source);
		VaultManager target = vault("target");
		unconfirmed(target, file, EXPORT);
		String once = stored("target");

		ImportResult again = unconfirmed(target, file, EXPORT);

		assertEquals(0, again.added);
		assertEquals(f.plain.size(), again.alreadyPresent);
		assertEquals(0, again.walletItemsSkipped);
		assertEquals(once, stored("target"));

		ImportResult older = unconfirmed(target, olderExport(source), EXPORT);
		assertEquals(0, older.added);
		assertEquals(f.plain.size(), older.alreadyPresent);
		assertEquals(f.walletItems, older.walletItemsSkipped);
		assertEquals(once, stored("target"));

		String own = stored("source");
		ImportResult intoItself = unconfirmed(source, file, EXPORT);
		assertEquals(0, intoItself.added);
		assertEquals(f.plain.size(), intoItself.alreadyPresent);
		assertEquals(own, stored("source"));
	}

	@Test
	public void anItemInTheVaultIsNeverReplacedAndADeletedOneComesBack()
			throws Exception {
		VaultManager m = vault("only");
		VaultItem kept = m.addItem(ItemType.NOTE, "kept", bytes("mine"));
		VaultItem lost = m.addItem(ItemType.NOTE, "lost", bytes("gone"));
		byte[] file = export(m);
		m.deleteItem(lost.id);

		ImportResult result = unconfirmed(m, file, EXPORT);

		assertEquals(1, result.added);
		assertEquals(1, result.alreadyPresent);
		assertArrayEquals(bytes("gone"), m.getItemContent(lost.id));

		byte[] other = crafted(entry(kept.id, ItemType.NOTE, "kept",
				bytes("someone else")));
		String before = stored("only");
		ImportResult skipped = unconfirmed(m, other, EXPORT);
		assertEquals(0, skipped.added);
		assertEquals(1, skipped.alreadyPresent);
		assertEquals(before, stored("only"));
		assertArrayEquals(bytes("mine"), m.getItemContent(kept.id));
	}

	@Test
	public void aWrongPasswordAddsNothing() throws Exception {
		VaultManager source = vault("source");
		fill(source);
		byte[] file = export(source);
		VaultManager target = vault("target");
		target.addItem(ItemType.NOTE, "own", bytes("own"));
		String before = stored("target");

		assertEquals(Reason.WRONG_PASSWORD, refusal(target, file, WRONG));
		assertEquals(before, stored("target"));

		byte[] otherSalt = file.clone();
		otherSalt[10] ^= 0x01;
		assertEquals(Reason.WRONG_PASSWORD, refusal(target, otherSalt, EXPORT));
		assertEquals(before, stored("target"));
	}

	@Test
	public void aFileCutAnywhereAddsNothing() throws Exception {
		VaultManager source = vault("source");
		source.addItem(ItemType.NOTE, "one", bytes("first"));
		source.addItem(ItemType.DOCUMENT, "two", pattern(300, 5));
		source.addItem(ItemType.PASSWORD, "three",
				PasswordEntryCodec.encode("three", "u", "p", "", ""));
		byte[] file = export(source);
		VaultManager target = vault("target");
		String before = stored("target");
		List<Integer> boundaries = new ArrayList<>();
		boundaries.add(HEADER);
		for (Part p : parts(file)) {
			boundaries.add(p.metadata);
			boundaries.add(p.contentLength);
			boundaries.add(p.content);
			boundaries.add(p.end);
		}
		boundaries.remove(boundaries.size() - 1);

		for (int length = 0; length < file.length; length++) {
			byte[] cut = Arrays.copyOf(file, length);
			Reason reason = refusal(target, cut, EXPORT);
			assertEquals("cut at " + length,
					length < 4 ? Reason.NOT_A_BACKUP : Reason.DAMAGED,
					reason);
			assertThrows(ImportRefusedException.class,
					() -> VaultManager.requireExportShape(cut));
		}
		for (int boundary : boundaries) {
			assertEquals(Reason.DAMAGED, refusal(target,
					Arrays.copyOf(file, boundary), EXPORT));
		}
		assertEquals(before, stored("target"));

		byte[] longer = Arrays.copyOf(file, file.length + 1);
		assertEquals(Reason.DAMAGED, refusal(target, longer, EXPORT));
		assertEquals(before, stored("target"));
		VaultManager.requireExportShape(file);
		assertEquals(3, unconfirmed(target, file, EXPORT).added);
	}

	@Test
	public void aChangedByteInAnyItemAddsNothing() throws Exception {
		VaultManager source = vault("source");
		source.addItem(ItemType.NOTE, "one", bytes("first"));
		source.addItem(ItemType.DOCUMENT, "two", pattern(300, 5));
		source.addItem(ItemType.NOTE, "three", bytes("third"));
		byte[] file = export(source);
		VaultManager target = vault("target");
		String before = stored("target");

		for (Part p : parts(file)) {
			for (int at : new int[] {p.metadata + 20, p.contentLength - 1,
					p.content + 4, p.content + 20, p.end - 1}) {
				byte[] changed = file.clone();
				changed[at] ^= 0x40;
				assertEquals("byte " + at, Reason.DAMAGED,
						refusal(target, changed, EXPORT));
				assertEquals(before, stored("target"));
			}
		}
	}

	@Test
	public void absurdSizesAndCountsAreRefused() throws Exception {
		VaultManager source = vault("source");
		source.addItem(ItemType.NOTE, "one", bytes("first"));
		source.addItem(ItemType.NOTE, "two", bytes("second"));
		byte[] file = export(source);
		Part first = parts(file).get(0);
		VaultManager target = vault("target");
		String before = stored("target");

		Map<String, byte[]> hostile = new LinkedHashMap<>();
		for (int version : new int[] {0, 1, 4, -1, 0x5A56424B}) {
			hostile.put("version " + version, with(file, 0, version));
		}
		for (int count : new int[] {-1, Integer.MIN_VALUE, Integer.MAX_VALUE,
				VaultManager.MAX_EXPORT_ITEMS + 1, 1, 3, 100}) {
			hostile.put("count " + count, with(file, HEADER - 4, count));
		}
		for (int length : new int[] {-1, Integer.MAX_VALUE, 64 * 1024 + 1,
				file.length, 0, 5}) {
			hostile.put("metadata length " + length,
					with(file, first.metadataLength, length));
		}
		for (int length : new int[] {-1, Integer.MAX_VALUE, file.length,
				Integer.MIN_VALUE, 0, 31}) {
			hostile.put("content length " + length,
					with(file, first.contentLength, length));
		}
		hostile.put("memory 0", with(file, 40, 0));
		hostile.put("memory 2 GiB", with(file, 40, 2 * 1024 * 1024));
		hostile.put("iterations 0", with(file, 44, 0));
		hostile.put("iterations 1000", with(file, 44, 1000));
		hostile.put("parallelism 64", with(file, 48, 64));
		hostile.put("not an export", bytes("just some text in a file that"
				+ " is long enough to hold a header of fifty six bytes"));
		hostile.put("empty", new byte[0]);

		List<String> derivations = new ArrayList<>();
		for (Map.Entry<String, byte[]> h : hostile.entrySet()) {
			duringDerivation = () -> derivations.add(h.getKey());
			Reason reason = refusal(target, h.getValue(), EXPORT);
			assertTrue(h.getKey() + " " + reason, reason == Reason.DAMAGED
					|| reason == Reason.NOT_A_BACKUP);
			assertThrows(h.getKey(), ImportRefusedException.class,
					() -> VaultManager.requireExportShape(h.getValue()));
			assertEquals(before, stored("target"));
		}
		duringDerivation = null;
		assertEquals(Collections.emptyList(), derivations);
	}

	private static byte[] with(byte[] file, int at, int value) {
		byte[] out = file.clone();
		ByteBuffer.wrap(out).putInt(at, value);
		return out;
	}

	@Test
	public void itemNamesThatAreNotItemIdsAreRefused() throws Exception {
		VaultManager target = vault("target");
		String before = stored("target");
		String good = "0f8fad5b-d9cb-469f-a165-70867728950e";
		String[] bad = {
				"../../../../../../../../../../outsid",
				"..\\..\\..\\..\\..\\..\\..\\..\\..\\outsidexx",
				"0F8FAD5B-D9CB-469F-A165-70867728950E",
				"0f8fad5b-d9cb-469f-a165-70867728950g",
				"0f8fad5bd9cb-469f-a165-70867728950e-",
				"0f8fad5b/d9cb/469f/a165/70867728950e",
				"                                    ",
				".0f8fad5b-d9cb-469f-a165-70867728950"
		};
		for (String id : bad) {
			assertEquals(36, id.length());
			assertFalse(id, VaultManager.isItemId(id));
			byte[] file = crafted(entry(good, ItemType.NOTE, "fine",
					bytes("fine")), entry(id, ItemType.NOTE, "bad",
					bytes("bad")));
			assertEquals(id, Reason.DAMAGED, refusal(target, file, EXPORT));
			assertEquals(before, stored("target"));
		}
		assertTrue(VaultManager.isItemId(good));
		assertFalse(new File(dir, "outsid").exists());
		assertFalse(new File(dir, "outsidexx").exists());

		byte[] twice = crafted(entry(good, ItemType.NOTE, "a", bytes("a")),
				entry(good, ItemType.NOTE, "b", bytes("b")));
		assertEquals(Reason.DAMAGED, refusal(target, twice, EXPORT));
		assertEquals(before, stored("target"));

		List<Entry> one = Collections.singletonList(
				entry(good, ItemType.NOTE, "a", bytes("a")));
		byte[] unknownKind = crafted(2, EXPORT, 1, one);
		ByteBuffer.wrap(unknownKind).putInt(HEADER + 4 + 36, 99);
		assertEquals(Reason.DAMAGED, refusal(target, unknownKind, EXPORT));
		assertEquals(before, stored("target"));
		assertEquals(1, unconfirmed(target,
				crafted(2, EXPORT, 1, one), EXPORT).added);
	}

	@Test
	public void walletEntriesOfAnOlderFileAreLeftOutAndNeverOpened()
			throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		byte[] file = olderExport(source);
		Map<String, VaultItem> items = byId(source);
		byte[] changed = file.clone();
		List<Part> parts = parts(file);
		List<VaultItem> written = written(file);
		int walletParts = 0;
		for (int i = 0; i < written.size(); i++) {
			VaultItem item = written.get(i);
			assertTrue(items.containsKey(item.id));
			if (item.type == ItemType.WALLET) {
				changed[parts.get(i).content + 20] ^= 0x01;
				walletParts++;
			}
		}
		assertEquals(f.walletItems, walletParts);

		VaultManager target = vault("target");
		ImportResult result = unconfirmed(target, changed, EXPORT);

		assertEquals(f.plain.size(), result.added);
		assertEquals(f.walletItems, result.walletItemsSkipped);
		for (VaultItem item : byId(target).values()) {
			assertFalse(item.type == ItemType.WALLET);
		}
		WalletStore wallets = new WalletStore(target);
		assertTrue(wallets.listWallets().isEmpty());
		assertNull(wallets.readSettings());
		assertNull(wallets.readWalletSecret(f.openWalletId, "seen-balance"));
		assertNull(wallets.readSpendJournal(f.openWalletId));
	}

	private static byte[] paramsOf(byte[] file) {
		ByteBuffer in = ByteBuffer.wrap(file);
		return new com.professor.zerion.android.vault.crypto.Argon2
				.Argon2Params(in.getInt(40), in.getInt(44), in.getInt(48),
				32).toBytes();
	}

	@Test
	public void aFileWithOnlyWalletEntriesAddsNothing() throws Exception {
		VaultManager target = vault("target");
		String before = stored("target");
		String id = "0f8fad5b-d9cb-469f-a165-70867728950e";
		byte[] phrase = new byte[] {1, 'a', 'b', 'c'};
		byte[] settings = bytes("{\"authType\":\"PIN\"}");
		byte[] file = crafted(entry(id, ItemType.WALLET, "BTC\nInjected",
				phrase), entry("1f8fad5b-d9cb-469f-a165-70867728950e",
				ItemType.WALLET, "CFG\ncfg.999999", settings));

		ImportResult result = unconfirmed(target, file, EXPORT);

		assertEquals(0, result.added);
		assertEquals(0, result.alreadyPresent);
		assertEquals(2, result.walletItemsSkipped);
		assertEquals(before, stored("target"));
		assertTrue(new WalletStore(target).listWallets().isEmpty());
		assertNull(new WalletStore(target).readSettings());
	}

	@Test
	public void olderFilesAndBothPasswordFormsStillOpen() throws Exception {
		String first = "0f8fad5b-d9cb-469f-a165-70867728950e";
		String second = "1f8fad5b-d9cb-469f-a165-70867728950e";
		List<Entry> entries = Arrays.asList(
				entry(first, ItemType.NOTE, "old note", bytes("format two")),
				entry(second, ItemType.DOCUMENT, "old.txt", pattern(100, 7)));
		byte[] formatTwo = crafted(2, EXPORT, 2, entries);
		VaultManager target = vault("target");
		String before = stored("target");

		assertEquals(Reason.WRONG_PASSWORD,
				refusal(target, formatTwo, WRONG));
		assertEquals(before, stored("target"));
		ImportResult result = unconfirmed(target, formatTwo, EXPORT);
		assertEquals(2, result.added);
		assertArrayEquals(bytes("format two"), target.getItemContent(first));
		assertArrayEquals(pattern(100, 7), target.getItemContent(second));
		assertEquals("old note", byId(target).get(first).name);
		assertEquals(0, unconfirmed(target, formatTwo, EXPORT).added);

		char[] typed = "export\u200Bpassword 9(Kk".toCharArray();
		char[] normal = "exportpassword 9(Kk".toCharArray();
		String third = "2f8fad5b-d9cb-469f-a165-70867728950e";
		byte[] sealedAsTyped = crafted(3, typed, 1,
				Collections.singletonList(entry(third, ItemType.NOTE,
						"as typed", bytes("legacy form"))));
		assertEquals(Reason.WRONG_PASSWORD,
				refusal(target, sealedAsTyped, normal));
		assertEquals(1, unconfirmed(target, sealedAsTyped, typed).added);
		assertArrayEquals(bytes("legacy form"), target.getItemContent(third));

		VaultManager source = vault("source");
		VaultItem note = source.addItem(ItemType.NOTE, "n", bytes("normal"));
		byte[] sealedInNormalForm = source.exportVault(
				source.confirmMasterPassword(PASSWORD.clone()),
				typed.clone());
		assertEquals(1, unconfirmed(target, sealedInNormalForm, typed).added);
		assertArrayEquals(bytes("normal"), target.getItemContent(note.id));
	}

	@Test
	public void aLockedVaultRefusesAndALockDuringTheImportAddsNothing()
			throws Exception {
		VaultManager source = vault("source");
		fill(source);
		byte[] file = export(source);
		VaultManager target = vault("target");
		String before = stored("target");

		VaultManager.MasterConfirmation early =
				target.confirmMasterPassword(PASSWORD.clone());
		target.lockVault();
		SecurityException locked = assertThrows(SecurityException.class,
				() -> target.importVault(early, file, EXPORT.clone()));
		assertEquals(VaultManager.UNLOCK_FIRST, locked.getMessage());
		assertTrue(target.unlockVault(PASSWORD.clone()));
		SecurityException stale = assertThrows(SecurityException.class,
				() -> target.importVault(early, file, EXPORT.clone()));
		assertEquals(VaultManager.NOT_CONFIRMED, stale.getMessage());
		assertEquals(before, stored("target"));

		long generation = target.getLockGeneration();
		duringDerivation = target::requestLock;
		ImportRefusedException during = assertThrows(
				ImportRefusedException.class,
				() -> target.importChecked(file, EXPORT.clone(), generation));
		assertEquals(Reason.LOCKED, during.reason);
		assertTrue(target.isLockedNow());
		assertEquals(before, stored("target"));

		target.lockVault();
		assertTrue(target.unlockVault(PASSWORD.clone()));
		assertEquals(0, target.listItems().size());
		long opened = target.getLockGeneration();
		duringDerivation = () -> {
			target.lockVault();
			try {
				assertTrue(target.unlockVault(PASSWORD.clone()));
			} catch (Exception e) {
				throw new AssertionError(e);
			}
		};
		ImportRefusedException reopened = assertThrows(
				ImportRefusedException.class,
				() -> target.importChecked(file, EXPORT.clone(), opened));
		assertEquals(Reason.LOCKED, reopened.reason);
		assertEquals(before, stored("target"));
		assertEquals(0, target.listItems().size());
	}

	@Test
	public void anImportNeedsAFreshConfirmationOfTheVaultPassword()
			throws Exception {
		VaultManager source = vault("source");
		source.addItem(ItemType.NOTE, "one", bytes("first"));
		byte[] file = export(source);
		VaultManager target = vault("target");
		String before = stored("target");

		SecurityException missing = assertThrows(SecurityException.class,
				() -> target.importVault(null, file, EXPORT.clone()));
		assertEquals(VaultManager.NOT_CONFIRMED, missing.getMessage());

		VaultManager.MasterConfirmation dropped =
				target.confirmMasterPassword(PASSWORD.clone());
		target.discard(dropped);
		assertThrows(SecurityException.class,
				() -> target.importVault(dropped, file, EXPORT.clone()));

		VaultManager.MasterConfirmation ofAnotherVault =
				source.confirmMasterPassword(PASSWORD.clone());
		assertThrows(SecurityException.class, () -> target.importVault(
				ofAnotherVault, file, EXPORT.clone()));

		VaultManager.MasterConfirmation usedByAWrongPassword =
				target.confirmMasterPassword(PASSWORD.clone());
		assertThrows(ImportRefusedException.class,
				() -> target.importVault(usedByAWrongPassword, file,
						WRONG.clone()));
		SecurityException usedUp = assertThrows(SecurityException.class,
				() -> target.importVault(usedByAWrongPassword, file,
						EXPORT.clone()));
		assertEquals(VaultManager.NOT_CONFIRMED, usedUp.getMessage());
		assertEquals(before, stored("target"));

		VaultManager.MasterConfirmation confirmed =
				target.confirmMasterPassword(PASSWORD.clone());
		assertEquals(1, target.importVault(confirmed, file,
				EXPORT.clone()).added);
		SecurityException again = assertThrows(SecurityException.class,
				() -> target.importVault(confirmed, file, EXPORT.clone()));
		assertEquals(VaultManager.NOT_CONFIRMED, again.getMessage());
	}

	@Test
	public void aStorageFailureAddsNothingAndLeavesNoStagedCopy()
			throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		byte[] file = export(source);
		VaultManager target = vault("target");
		target.addItem(ItemType.NOTE, "own", bytes("own"));
		String before = stored("target");

		FailingDirectorySyncShadow.fail = true;
		Reason reason = refusal(target, file, EXPORT);
		FailingDirectorySyncShadow.fail = false;

		assertEquals(Reason.STORAGE, reason);
		assertEquals(before, stored("target"));
		assertEquals(1, target.listItems().size());

		File staging = new File(vaultDir("target"), "items_import_temp");
		File leftover = new File(staging,
				"0f8fad5b-d9cb-469f-a165-70867728950e");
		assertTrue(leftover.mkdirs());
		Files.write(new File(leftover, "content.bin").toPath(),
				new byte[100]);
		target.lockVault();
		assertTrue(target.unlockVault(PASSWORD.clone()));
		assertFalse(staging.exists());

		assertTrue(leftover.mkdirs());
		ImportResult result = unconfirmed(target, file, EXPORT);
		assertEquals(f.plain.size(), result.added);
		assertFalse(staging.exists());
		assertEquals(f.plain.size() + 1, byId(target).size());
	}

	@Test
	public void twoImportsCannotRunAtOnce() throws Exception {
		VaultManager source = vault("source");
		source.addItem(ItemType.NOTE, "one", bytes("first"));
		byte[] file = export(source);
		VaultManager target = vault("target");
		List<Reason> second = new ArrayList<>();
		duringDerivation = () -> second.add(refusal(target, file, EXPORT));

		assertEquals(1, unconfirmed(target, file, EXPORT).added);

		assertEquals(Collections.singletonList(Reason.BUSY), second);
		assertEquals(0, unconfirmed(target, file, EXPORT).added);
	}

	@Test
	public void exportAndImportShareOneSizeLimit() throws Exception {
		VaultManager source = vault("source");
		source.addItem(ItemType.NOTE, "one", bytes("first"));
		source.addItem(ItemType.DOCUMENT, "two", pattern(3000, 5));
		byte[] file = export(source);
		VaultManager target = vault("target");
		String before = stored("target");

		source.setExportLimits(file.length - 1, 100);
		assertThrows(VaultManager.ExportTooLargeException.class,
				() -> export(source));
		source.setExportLimits(file.length, 1);
		assertThrows(VaultManager.ExportTooLargeException.class,
				() -> export(source));
		source.setExportLimits(file.length, 2);
		assertEquals(file.length, export(source).length);

		target.setExportLimits(file.length - 1, 100);
		assertEquals(Reason.TOO_LARGE, refusal(target, file, EXPORT));
		target.setExportLimits(file.length, 1);
		assertEquals(Reason.NOT_A_BACKUP, refusal(target, file, EXPORT));
		assertEquals(before, stored("target"));
		target.setExportLimits(file.length, 2);
		assertEquals(2, unconfirmed(target, file, EXPORT).added);
		assertEquals(256L * 1024 * 1024, VaultManager.MAX_EXPORT_FILE_BYTES);
	}

	@Test
	public void anEmptyVaultExportsAFileThatAddsNothing() throws Exception {
		VaultManager source = vault("source");
		byte[] file = export(source);
		assertEquals(HEADER, file.length);
		VaultManager target = vault("target");

		ImportResult result = unconfirmed(target, file, EXPORT);

		assertEquals(0, result.added + result.alreadyPresent
				+ result.walletItemsSkipped);
		assertEquals("", stored("target"));
	}

	private static Entry withRawName(String id, ItemType type, byte[] name,
			byte[] content) {
		char[] filler = new char[name.length];
		Arrays.fill(filler, 'x');
		Entry plain = entry(id, type, new String(filler), content);
		byte[] metadata = plain.item.serializeMetadata();
		System.arraycopy(name, 0, metadata, 44, name.length);
		return new Entry(plain.item, content, metadata);
	}

	private static byte[] repeated(int length, int value) {
		byte[] out = new byte[length];
		Arrays.fill(out, (byte) value);
		return out;
	}

	private static Entry guarded(String id, ItemType type, String name,
			long size, byte[] content) {
		return new Entry(new VaultItem(id, type, name, 1_700_000_000_000L,
				1_700_000_500_000L, size, new byte[0], true, pattern(32, 3),
				VaultItem.DEFAULT_EXTRA_MEMORY_KB,
				VaultItem.DEFAULT_EXTRA_ITERATIONS,
				VaultItem.DEFAULT_EXTRA_PARALLELISM, new byte[40],
				new byte[12], 2), content);
	}

	private static void await(CountDownLatch latch) {
		try {
			assertTrue(latch.await(60, TimeUnit.SECONDS));
		} catch (InterruptedException e) {
			throw new AssertionError(e);
		}
	}

	private static final class Running {

		final Thread thread;
		final AtomicReference<Object> end = new AtomicReference<>();

		Running(VaultManager m, byte[] file, long generation,
				BooleanSupplier cancelled) {
			thread = new Thread(() -> {
				try {
					end.set(m.importChecked(file, EXPORT.clone(), generation,
							cancelled));
				} catch (Throwable t) {
					end.set(t);
				}
			});
			thread.start();
		}

		Reason refusal() throws InterruptedException {
			thread.join(60_000);
			assertFalse(thread.isAlive());
			Object ended = end.get();
			assertTrue(String.valueOf(ended),
					ended instanceof ImportRefusedException);
			return ((ImportRefusedException) ended).reason;
		}
	}

	private static void finishes(Thread thread) throws InterruptedException {
		thread.start();
		thread.join(20_000);
		assertFalse(thread.isAlive());
	}

	@Test
	public void aNameThatIsNotTextIsRefused() throws Exception {
		VaultManager target = vault("target");
		String before = stored("target");
		String good = "0f8fad5b-d9cb-469f-a165-70867728950e";
		String bad = "1f8fad5b-d9cb-469f-a165-70867728950e";

		Map<String, byte[]> names = new LinkedHashMap<>();
		names.put("1366 bytes that are no text", repeated(1366, 0xFF));
		names.put("4096 bytes that are no text", repeated(4096, 0xFF));
		names.put("100 bytes that are no text", repeated(100, 0xFF));
		names.put("a sequence that is cut off", new byte[] {'a', (byte) 0xC3});
		names.put("half of a pair", new byte[] {(byte) 0xED, (byte) 0xA0,
				(byte) 0x80});
		names.put("a byte that continues nothing", new byte[] {'a',
				(byte) 0x80, 'b'});
		Map<String, String> expected = new LinkedHashMap<>();
		Map<String, String> outcome = new LinkedHashMap<>();
		for (int format : new int[] {3, 2}) {
			for (Map.Entry<String, byte[]> name : names.entrySet()) {
				String label = "format " + format + ", " + name.getKey();
				byte[] file = crafted(format, EXPORT, 2, Arrays.asList(
						entry(good, ItemType.NOTE, "fine", bytes("fine")),
						withRawName(bad, ItemType.NOTE, name.getValue(),
								bytes("hidden"))));
				expected.put(label, Reason.DAMAGED.name());
				try {
					outcome.put(label, "added "
							+ unconfirmed(target, file, EXPORT).added);
				} catch (ImportRefusedException e) {
					outcome.put(label, e.reason.name());
				}
			}
		}
		assertEquals(expected, outcome);
		assertEquals(before, stored("target"));
		byte[] tooLong = crafted(withRawName(bad, ItemType.NOTE,
				repeated(4097, 'n'), bytes("long")));
		assertEquals(Reason.DAMAGED, refusal(target, tooLong, EXPORT));
		assertEquals(before, stored("target"));
		assertEquals(0, target.listItems().size());
	}

	@Test
	public void aNameAtTheLimitComesBackAndThePasswordCanStillBeChanged()
			throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		byte[] file = export(source);
		String longest = "2f8fad5b-d9cb-469f-a165-70867728950e";
		String wide = "3f8fad5b-d9cb-469f-a165-70867728950e";
		char[] letters = new char[4096];
		Arrays.fill(letters, 'n');
		char[] threeBytes = new char[1365];
		Arrays.fill(threeBytes, '\u20AC');
		byte[] limits = crafted(entry(longest, ItemType.DOCUMENT,
				new String(letters), bytes("longest name")), entry(wide,
				ItemType.NOTE, new String(threeBytes) + "n",
				bytes("wide name")));
		VaultManager target = vault("target");

		assertEquals(f.plain.size(), unconfirmed(target, file, EXPORT).added);
		assertEquals(2, unconfirmed(target, limits, EXPORT).added);

		Map<String, VaultItem> listed = byId(target);
		assertEquals(f.plain.size() + 2, listed.size());
		assertEquals(new String(letters), listed.get(longest).name);
		assertEquals(4096, listed.get(wide).name.getBytes(
				StandardCharsets.UTF_8).length);
		assertEquals(f.plain.size() + 2,
				new File(vaultDir("target"), "items").list().length);

		char[] changed = "another vault password 6!Zq".toCharArray();
		target.changePassword(PASSWORD.clone(), changed.clone());
		target.lockVault();
		assertFalse(target.unlockVault(PASSWORD.clone()));
		ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
		assertTrue(target.unlockVault(changed.clone()));
		Map<String, VaultItem> after = byId(target);
		assertEquals(listed.keySet(), after.keySet());
		assertArrayEquals(bytes("longest name"),
				target.getItemContent(longest));
		assertArrayEquals(bytes("wide name"), target.getItemContent(wide));
		assertArrayEquals(bytes("for my eyes"),
				target.getItemContentWithPassword(f.protectedDocumentId,
						DOCUMENT_PASSWORD.clone()));
	}

	@Test
	public void hiddenCharactersLeaveANameUnlessTheItemHasItsOwnPassword()
			throws Exception {
		String note = "0f8fad5b-d9cb-469f-a165-70867728950e";
		String document = "1f8fad5b-d9cb-469f-a165-70867728950e";
		String plain = "2f8fad5b-d9cb-469f-a165-70867728950e";
		String turned = "invoice\u202Efdp.exe";
		VaultManager source = vault("source");
		VaultItem own = source.addItemWithPassword(ItemType.DOCUMENT, turned,
				bytes("under its own password"), DOCUMENT_PASSWORD.clone());
		byte[] file = crafted(entry(note, ItemType.NOTE,
				"\n\n\u2028 first\tline\u202E\u2066\u200F\u0000", bytes("n")),
				entry(document, ItemType.DOCUMENT, turned, bytes("d")),
				entry(plain, ItemType.PASSWORD, "Caf\u00E9 \u05E9\u05DC\u05D5\u05DD",
						bytes("p")));
		VaultManager target = vault("target");

		assertEquals(3, unconfirmed(target, file, EXPORT).added);
		assertEquals(1, unconfirmed(target, olderExport(source), EXPORT)
				.added);

		Map<String, VaultItem> after = byId(target);
		assertEquals(" firstline", after.get(note).name);
		assertEquals("invoicefdp.exe", after.get(document).name);
		assertEquals("Caf\u00E9 \u05E9\u05DC\u05D5\u05DD",
				after.get(plain).name);
		assertArrayEquals(bytes("n"), target.getItemContent(note));
		assertArrayEquals(bytes("d"), target.getItemContent(document));
		assertEquals(turned, after.get(own.id).name);
		assertArrayEquals(bytes("under its own password"),
				target.getItemContentWithPassword(own.id,
						DOCUMENT_PASSWORD.clone()));
	}

	@Test
	public void theSizeOfAProtectedItemCannotBeMadeUp() throws Exception {
		String honest = "0f8fad5b-d9cb-469f-a165-70867728950e";
		String huge = "1f8fad5b-d9cb-469f-a165-70867728950e";
		String negative = "2f8fad5b-d9cb-469f-a165-70867728950e";
		String small = "3f8fad5b-d9cb-469f-a165-70867728950e";
		String open = "4f8fad5b-d9cb-469f-a165-70867728950e";
		byte[] sealed = pattern(132, 6);
		Entry plain = entry(open, ItemType.IMAGE, "e", sealed);
		byte[] file = crafted(guarded(honest, ItemType.DOCUMENT, "a", 100,
				sealed), guarded(huge, ItemType.DOCUMENT, "b",
				Long.MAX_VALUE, sealed), guarded(negative, ItemType.DOCUMENT,
				"c", -5, sealed), guarded(small, ItemType.IMAGE, "d", 1,
				sealed), new Entry(new VaultItem(open, ItemType.IMAGE, "e",
				1L, 2L, 7L, new byte[0], false, new byte[0],
				VaultItem.DEFAULT_EXTRA_MEMORY_KB,
				VaultItem.DEFAULT_EXTRA_ITERATIONS,
				VaultItem.DEFAULT_EXTRA_PARALLELISM, new byte[40],
				new byte[12], 1), plain.content));
		VaultManager target = vault("target");

		assertEquals(5, unconfirmed(target, file, EXPORT).added);

		Map<String, VaultItem> after = byId(target);
		assertEquals(100, after.get(honest).size);
		assertEquals(100, after.get(huge).size);
		assertEquals(100, after.get(negative).size);
		assertEquals(100, after.get(small).size);
		assertEquals(132, after.get(open).size);
		assertTrue(after.get(huge).hasExtraPassword);
	}

	@Test
	public void aNoteOrPasswordEntryOverTheLimitIsNeitherImportedNorExported()
			throws Exception {
		int limit = VaultManager.MAX_TEXT_ITEM_BYTES;
		assertEquals(1024 * 1024, limit);
		String id = "0f8fad5b-d9cb-469f-a165-70867728950e";
		String other = "1f8fad5b-d9cb-469f-a165-70867728950e";
		VaultManager target = vault("target");
		String before = stored("target");

		for (ItemType type : new ItemType[] {ItemType.NOTE,
				ItemType.PASSWORD}) {
			for (int format : new int[] {3, 2}) {
				byte[] file = crafted(format, EXPORT, 2, Arrays.asList(
						entry(other, ItemType.NOTE, "small", bytes("s")),
						entry(id, type, "big", new byte[limit + 1])));
				assertEquals(type + " in format " + format, Reason.TOO_LARGE,
						refusal(target, file, EXPORT));
				assertEquals(before, stored("target"));
			}
		}
		assertEquals(1, unconfirmed(target, crafted(entry(id, ItemType.NOTE,
				"fits", new byte[limit])), EXPORT).added);
		assertEquals(1, unconfirmed(target, crafted(entry(other,
				ItemType.DOCUMENT, "file", new byte[limit + 1])), EXPORT)
				.added);

		VaultManager note = vault("note");
		note.addItem(ItemType.NOTE, "fits", new byte[limit]);
		assertEquals(1, written(export(note)).size());
		note.addItem(ItemType.NOTE, "big", new byte[limit + 1]);
		assertThrows(VaultManager.ExportTooLargeException.class,
				() -> export(note));
		VaultManager entry = vault("entry");
		entry.addItem(ItemType.PASSWORD, "big", new byte[limit + 1]);
		assertThrows(VaultManager.ExportTooLargeException.class,
				() -> export(entry));
		VaultManager document = vault("document");
		document.addItem(ItemType.DOCUMENT, "big", new byte[limit + 1]);
		assertEquals(1, written(export(document)).size());
		assertEquals(10_000, VaultManager.MAX_EXPORT_ITEMS);
	}

	@Test
	public void anExportStoppedByOneEntryNamesThatEntry() throws Exception {
		int limit = VaultManager.MAX_TEXT_ITEM_BYTES;
		VaultManager note = vault("note");
		note.addItem(ItemType.NOTE, "small", bytes("small"));
		note.addItem(ItemType.NOTE, "My long diary", new byte[limit + 1]);
		VaultManager.ExportTooLargeException tooLong = assertThrows(
				VaultManager.ExportTooLargeException.class,
				() -> export(note));
		assertEquals("My long diary", tooLong.entryName);
		assertFalse(tooLong.getMessage().contains("diary"));

		VaultManager entry = vault("entry");
		entry.addItem(ItemType.PASSWORD, "Bank", new byte[limit + 1]);
		assertEquals("Bank", assertThrows(
				VaultManager.ExportTooLargeException.class,
				() -> export(entry)).entryName);

		VaultManager files = vault("files");
		files.addItem(ItemType.DOCUMENT, "plan.pdf", pattern(3000, 5));
		files.setExportLimits(1000, 100);
		assertNull(assertThrows(VaultManager.ExportTooLargeException.class,
				() -> export(files)).entryName);
		files.setExportLimits(VaultManager.MAX_EXPORT_FILE_BYTES, 0);
		assertNull(assertThrows(VaultManager.ExportTooLargeException.class,
				() -> export(files)).entryName);
	}

	@Test
	public void aLockBetweenTwoItemsStopsTheImportWithoutWaitingForIt()
			throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		byte[] file = export(source);
		VaultManager target = vault("target");
		target.addItem(ItemType.NOTE, "own", bytes("own"));
		String before = stored("target");
		CountDownLatch two = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		target.setImportSteps(new VaultManager.ImportSteps() {
			@Override
			void afterStagedItem(int staged) {
				if (staged == 2) {
					two.countDown();
					await(go);
				}
			}
		});

		Running importing = new Running(target, file,
				target.getLockGeneration(), () -> false);
		try {
			await(two);
			assertEquals(2, staging("target").list().length);
			finishes(new Thread(target::lockVault));
			assertTrue(target.isLockedNow());
			assertEquals(before, items("target"));
			assertEquals(2, staging("target").list().length);

			assertTrue(target.unlockVault(PASSWORD.clone()));
			assertEquals(before, stored("target"));
			assertEquals(Reason.BUSY, refusal(target, file, EXPORT));
		} finally {
			go.countDown();
		}

		assertEquals(Reason.LOCKED, importing.refusal());
		assertEquals(before, stored("target"));
		assertEquals(1, target.listItems().size());

		target.setImportSteps(new VaultManager.ImportSteps());
		assertEquals(f.plain.size(), unconfirmed(target, file, EXPORT).added);
		assertEquals(f.plain.size() + 1, byId(target).size());
	}

	@Test
	public void aWipeBetweenTwoItemsLeavesNothingBehind() throws Exception {
		VaultManager source = vault("source");
		fill(source);
		byte[] file = export(source);
		VaultManager target = vault("target");
		CountDownLatch two = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		target.setImportSteps(new VaultManager.ImportSteps() {
			@Override
			void afterStagedItem(int staged) {
				if (staged == 2) {
					two.countDown();
					await(go);
				}
			}
		});

		Running importing = new Running(target, file,
				target.getLockGeneration(), () -> false);
		try {
			await(two);
			finishes(new Thread(() -> {
				try {
					target.wipeVault();
				} catch (Exception e) {
					throw new AssertionError(e);
				}
			}));
		} finally {
			go.countDown();
		}

		assertEquals(Reason.LOCKED, importing.refusal());
		assertFalse(target.vaultExists());
		String[] left = vaultDir("target").list();
		assertTrue(left == null || left.length == 0);
	}

	@Test
	public void aCancelledImportStopsAtTheNextItemAndLeavesNothing()
			throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		byte[] file = export(source);
		VaultManager target = vault("target");
		target.addItem(ItemType.NOTE, "own", bytes("own"));
		String before = stored("target");
		AtomicBoolean cancelled = new AtomicBoolean();
		List<Integer> stagedAtCancel = new ArrayList<>();
		target.setImportSteps(new VaultManager.ImportSteps() {
			@Override
			void afterStagedItem(int staged) {
				if (staged == 3) {
					stagedAtCancel.add(staging("target").list().length);
					cancelled.set(true);
				}
				assertTrue(staged <= 3);
			}
		});

		ImportRefusedException stopped = assertThrows(
				ImportRefusedException.class, () -> target.importChecked(file,
						EXPORT.clone(), target.getLockGeneration(),
						cancelled::get));

		assertEquals(Reason.CANCELLED, stopped.reason);
		assertEquals(Collections.singletonList(3), stagedAtCancel);
		assertEquals(before, stored("target"));
		assertFalse(target.isLockedNow());
		assertEquals(1, target.listItems().size());

		AtomicBoolean early = new AtomicBoolean(true);
		List<String> derivations = new ArrayList<>();
		duringDerivation = () -> derivations.add("derived");
		assertEquals(Reason.CANCELLED, assertThrows(
				ImportRefusedException.class, () -> target.importChecked(file,
						EXPORT.clone(), target.getLockGeneration(),
						early::get)).reason);
		duringDerivation = null;
		assertEquals(Collections.emptyList(), derivations);

		target.setImportSteps(new VaultManager.ImportSteps());
		assertEquals(f.plain.size(), unconfirmed(target, file, EXPORT).added);
	}

	@Test
	public void aLockStopsTheCheckOfTheFileBeforeMoreIsDerivedOrOpened()
			throws Exception {
		char[] typed = "export\u200Bpassword 9(Kk".toCharArray();
		List<Entry> entries = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			entries.add(entry(i + "f8fad5b-d9cb-469f-a165-70867728950e",
					ItemType.NOTE, "note " + i, bytes("text " + i)));
		}
		byte[] asTyped = crafted(3, typed, entries.size(), entries);
		byte[] file = crafted(3, EXPORT, entries.size(), entries);
		VaultManager target = vault("target");
		String before = stored("target");

		long stale = target.getLockGeneration();
		target.lockVault();
		assertTrue(target.unlockVault(PASSWORD.clone()));
		derived.set(0);
		assertEquals(Reason.LOCKED, assertThrows(ImportRefusedException.class,
				() -> target.importChecked(file, EXPORT.clone(), stale))
				.reason);
		assertEquals(0, derived.get());

		long open = target.getLockGeneration();
		duringDerivation = target::lockVault;
		assertEquals(Reason.LOCKED, assertThrows(ImportRefusedException.class,
				() -> target.importChecked(asTyped, typed.clone(), open))
				.reason);
		assertEquals(1, derived.get());
		assertTrue(target.unlockVault(PASSWORD.clone()));

		long again = target.getLockGeneration();
		AtomicInteger asked = new AtomicInteger();
		assertEquals(Reason.LOCKED, assertThrows(ImportRefusedException.class,
				() -> target.importChecked(file, EXPORT.clone(), again,
						() -> {
							if (asked.incrementAndGet() == 4) {
								target.lockVault();
							}
							return false;
						})).reason);
		assertEquals(4, asked.get());
		assertFalse(staging("target").exists());
		assertTrue(target.unlockVault(PASSWORD.clone()));
		assertEquals(before, stored("target"));
		assertEquals(6, unconfirmed(target, file, EXPORT).added);
	}

	@Test
	public void anImportStoppedWhileItemsAreMovedIsFinishedAtTheNextUnlock()
			throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		byte[] file = export(source);
		VaultManager target = vault("target");
		VaultItem own = target.addItem(ItemType.NOTE, "own", bytes("own"));
		target.setImportSteps(new VaultManager.ImportSteps() {
			@Override
			void beforeMove(int moved) throws java.io.IOException {
				if (moved == 3) throw new java.io.IOException("stopped");
			}
		});

		assertEquals(Reason.PARTLY_ADDED, refusal(target, file, EXPORT));

		File record = new File(staging("target"), "moving.bin");
		assertTrue(record.isFile());
		assertEquals(8 + 36 * f.plain.size() + 32, record.length());
		assertEquals(4, new File(vaultDir("target"), "items").list().length);
		assertEquals(f.plain.size() - 3 + 1, staging("target").list().length);
		assertEquals(4, byId(target).size());

		VaultManager next = reopen("target");
		assertFalse(next.unlockVault(WRONG.clone()));
		assertTrue(record.isFile());
		assertEquals(4, new File(vaultDir("target"), "items").list().length);
		ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
		assertTrue(next.unlockVault(PASSWORD.clone()));

		assertFalse(staging("target").exists());
		Map<String, VaultItem> after = byId(next);
		assertEquals(f.plain.size() + 1, after.size());
		assertTrue(after.containsKey(own.id));
		for (Map.Entry<String, byte[]> expected : f.plain.entrySet()) {
			if (expected.getKey().equals(f.protectedDocumentId)) {
				assertArrayEquals(expected.getValue(),
						next.getItemContentWithPassword(expected.getKey(),
								DOCUMENT_PASSWORD.clone()));
			} else {
				assertArrayEquals(expected.getValue(),
						next.getItemContent(expected.getKey()));
			}
		}
		ImportResult again = unconfirmed(next, file, EXPORT);
		assertEquals(0, again.added);
		assertEquals(f.plain.size(), again.alreadyPresent);
		char[] changed = "another vault password 6!Zq".toCharArray();
		next.changePassword(PASSWORD.clone(), changed.clone());
		assertEquals(after.keySet(), byId(next).keySet());
	}

	@Test
	public void theNextImportFinishesAnOlderOneAndABrokenRecordMovesNothing()
			throws Exception {
		VaultManager source = vault("source");
		Filled f = fill(source);
		byte[] file = export(source);
		VaultManager.ImportSteps stopAfterOne = new VaultManager.ImportSteps() {
			@Override
			void beforeMove(int moved) throws java.io.IOException {
				if (moved == 1) throw new java.io.IOException("stopped");
			}
		};

		VaultManager first = vault("first");
		first.setImportSteps(stopAfterOne);
		assertEquals(Reason.PARTLY_ADDED, refusal(first, file, EXPORT));
		first.setImportSteps(new VaultManager.ImportSteps());
		ImportResult finished = unconfirmed(first, file, EXPORT);
		assertEquals(0, finished.added);
		assertEquals(f.plain.size(), finished.alreadyPresent);
		assertEquals(f.plain.keySet(), byId(first).keySet());
		assertFalse(staging("first").exists());

		VaultManager nothingMoved = vault("none");
		nothingMoved.setImportSteps(new VaultManager.ImportSteps() {
			@Override
			void beforeMove(int moved) throws java.io.IOException {
				throw new java.io.IOException("stopped");
			}
		});
		String empty = stored("none");
		assertEquals(Reason.STORAGE, refusal(nothingMoved, file, EXPORT));
		assertEquals(empty, stored("none"));

		for (String damage : new String[] {"cut", "changed", "longer",
				"other id", "gone"}) {
			String name = "broken " + damage;
			VaultManager broken = vault(name);
			broken.setImportSteps(stopAfterOne);
			assertEquals(Reason.PARTLY_ADDED, refusal(broken, file, EXPORT));
			String moved = items(name);
			File record = new File(staging(name), "moving.bin");
			byte[] bytes = Files.readAllBytes(record.toPath());
			if (damage.equals("cut")) {
				Files.write(record.toPath(),
						Arrays.copyOf(bytes, bytes.length - 1));
			} else if (damage.equals("changed")) {
				bytes[bytes.length - 1] ^= 0x01;
				Files.write(record.toPath(), bytes);
			} else if (damage.equals("longer")) {
				Files.write(record.toPath(),
						Arrays.copyOf(bytes, bytes.length + 36));
			} else if (damage.equals("other id")) {
				bytes[8] = '/';
				byte[] sum = MessageDigest.getInstance("SHA-256").digest(
						Arrays.copyOf(bytes, bytes.length - 32));
				System.arraycopy(sum, 0, bytes, bytes.length - 32, 32);
				Files.write(record.toPath(), bytes);
			} else {
				assertTrue(record.delete());
			}
			VaultManager next = reopen(name);
			assertTrue(next.unlockVault(PASSWORD.clone()));
			assertFalse(damage, staging(name).exists());
			assertEquals(damage, moved, items(name));
			assertEquals(damage, 1, byId(next).size());
		}

		VaultManager unreadable = vault("unreadable");
		unreadable.setImportSteps(stopAfterOne);
		assertEquals(Reason.PARTLY_ADDED, refusal(unreadable, file, EXPORT));
		File[] waiting = staging("unreadable").listFiles(File::isDirectory);
		assertEquals(f.plain.size() - 1, waiting.length);
		File header = new File(waiting[0], "header.bin");
		byte[] sealed = Files.readAllBytes(header.toPath());
		sealed[sealed.length - 1] ^= 0x01;
		Files.write(header.toPath(), sealed);
		VaultManager next = reopen("unreadable");
		assertTrue(next.unlockVault(PASSWORD.clone()));
		assertFalse(staging("unreadable").exists());
		Map<String, VaultItem> after = byId(next);
		assertEquals(f.plain.size() - 1, after.size());
		assertFalse(after.containsKey(waiting[0].getName()));
		assertEquals(f.plain.size() - 1,
				new File(vaultDir("unreadable"), "items").list().length);
		char[] changed = "another vault password 6!Zq".toCharArray();
		next.changePassword(PASSWORD.clone(), changed.clone());
		assertEquals(after.keySet(), byId(next).keySet());
	}
}
