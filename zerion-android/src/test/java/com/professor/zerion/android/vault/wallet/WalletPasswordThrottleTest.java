package com.professor.zerion.android.vault.wallet;

import android.app.Application;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.DirectorySyncShadow;
import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.VaultManager;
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
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import androidx.test.ext.junit.runners.AndroidJUnit4;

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
public class WalletPasswordThrottleTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String ALIAS = "zerion_vault_master_key_tries";
	private static final char[] VAULT = "vault password 4&Rt".toCharArray();
	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final String RIGHT = "wallet own pass";
	private static final String WRONG = "wallet own pasz";

	private final Application app = RuntimeEnvironment.getApplication();
	private final AtomicLong clock = new AtomicLong(50_000);
	private InMemoryVault vault;
	private WalletStore store;
	private File dir;

	@Before
	public void setUp() throws Exception {
		vault = new InMemoryVault();
		store = new WalletStore(vault.manager, clock::get);
		dir = Files.createTempDirectory("wallet-tries").toFile();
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

	private String wallet(String name) throws Exception {
		return store.createWallet(WalletCoin.BTC, name, WORDS.toCharArray(),
				RIGHT.toCharArray());
	}

	private static String open(WalletStore s, String id, String password) {
		try {
			char[] words = s.loadMnemonicChars(id, password.toCharArray());
			return WORDS.equals(new String(words)) ? "opened" : "other";
		} catch (WalletStore.PasswordThrottledException e) {
			return "wait";
		} catch (VaultManager.WrongItemPasswordException e) {
			return "wrong";
		} catch (Exception e) {
			return "failed";
		}
	}

	private String open(String id, String password) {
		return open(store, id, password);
	}

	private String counted(String id) throws Exception {
		byte[] stored = store.readWalletSecret(id, WalletStore.PASSWORD_TRIES);
		return stored == null ? "none"
				: new String(stored, StandardCharsets.US_ASCII);
	}

	@Test
	public void wrongWalletPasswordsAreCountedAndThenDelayed()
			throws Exception {
		String id = wallet("Own");

		assertEquals("wrong", open(id, WRONG));
		assertEquals("wrong", open(id, WRONG));
		assertEquals("2", counted(id));
		assertFalse(store.passwordThrottled(id));
		assertEquals("opened", open(id, RIGHT));
		assertEquals("none", counted(id));

		assertEquals("wrong", open(id, WRONG));
		assertEquals("wrong", open(id, WRONG));
		assertEquals("wrong", open(id, WRONG));
		assertTrue(store.passwordThrottled(id));
		assertEquals("wait", open(id, RIGHT));
		clock.addAndGet(999);
		assertEquals("wait", open(id, RIGHT));
		clock.addAndGet(1);
		assertFalse(store.passwordThrottled(id));
		assertEquals("wrong", open(id, WRONG));
		assertEquals("4", counted(id));
		clock.addAndGet(1_999);
		assertEquals("wait", open(id, RIGHT));
		clock.addAndGet(1);
		assertEquals("opened", open(id, RIGHT));
		assertEquals("none", counted(id));
		assertEquals("wrong", open(id, WRONG));
		assertFalse(store.passwordThrottled(id));
	}

	@Test
	public void aTryDuringTheDelayIsRefusedAndNotCounted() throws Exception {
		String id = wallet("Own");
		for (int i = 0; i < 3; i++) assertEquals("wrong", open(id, WRONG));
		for (int i = 0; i < 5; i++) assertEquals("wait", open(id, WRONG));
		assertEquals("3", counted(id));
		clock.addAndGet(1_000);
		assertEquals("opened", open(id, RIGHT));
	}

	@Test
	public void theCountIsKeptInTheVaultAndComesBackAfterARestart()
			throws Exception {
		String id = wallet("Own");
		for (int i = 0; i < 4; i++) {
			assertEquals("wrong", open(id, WRONG));
			clock.addAndGet(60_000);
		}
		VaultItem record = vault.named("SEC\n" + id + "\n"
				+ WalletStore.PASSWORD_TRIES);
		assertNotNull(record);
		assertEquals(VaultItem.ItemType.WALLET, record.type);

		WalletStore restarted = new WalletStore(vault.manager, clock::get);
		assertEquals("wait", open(restarted, id, RIGHT));
		clock.addAndGet(1_999);
		assertEquals("wait", open(restarted, id, RIGHT));
		clock.addAndGet(1);
		assertEquals("opened", open(restarted, id, RIGHT));
		assertEquals("none", counted(id));
	}

	@Test
	public void aLockForgetsTheCountInMemoryAndTheVaultStillHoldsIt()
			throws Exception {
		String id = wallet("Own");
		for (int i = 0; i < 3; i++) assertEquals("wrong", open(id, WRONG));
		clock.addAndGet(60_000);
		vault.runLockListeners();
		assertFalse(store.passwordThrottled(id));
		assertEquals("wait", open(id, RIGHT));
		clock.addAndGet(1_000);
		assertEquals("opened", open(id, RIGHT));
	}

	private String triesName(String id) {
		return "SEC\n" + id + "\n" + WalletStore.PASSWORD_TRIES;
	}

	private int triesRecords(String id) {
		int n = 0;
		for (VaultItem item : vault.list()) {
			if (item.name.equals(triesName(id))) n++;
		}
		return n;
	}

	private void record(String id, String count) throws Exception {
		vault.manager.addItem(VaultItem.ItemType.WALLET, triesName(id),
				count.getBytes(StandardCharsets.US_ASCII));
	}

	@Test
	public void aTryIsCountedBeforeThePasswordIsTestedSoALockCannotHideIt()
			throws Exception {
		String id = wallet("Own");
		java.util.List<String> seenDuringTheTry = new java.util.ArrayList<>();
		vault.duringPasswordTry = () -> {
			seenDuringTheTry.add(String.valueOf(triesRecords(id)));
			vault.writesFail = true;
		};
		for (int i = 0; i < 3; i++) {
			assertEquals("wrong", open(id, WRONG));
			vault.writesFail = false;
			vault.runLockListeners();
		}
		vault.duringPasswordTry = null;
		assertEquals(java.util.Arrays.asList("1", "1", "1"),
				seenDuringTheTry);
		assertEquals("3", counted(id));
		assertEquals("wait", open(id, RIGHT));
		clock.addAndGet(1_000);
		assertEquals("opened", open(id, RIGHT));
		assertEquals("none", counted(id));
	}

	@Test
	public void aTryIsRefusedWhenItsCountCannotBeWritten() throws Exception {
		String id = wallet("Own");
		int[] tested = new int[1];
		vault.duringPasswordTry = () -> tested[0]++;
		vault.writesFail = true;
		assertEquals("failed", open(id, RIGHT));
		assertEquals("failed", open(id, WRONG));
		assertEquals(0, tested[0]);
		vault.writesFail = false;
		assertEquals("opened", open(id, RIGHT));
		assertEquals(1, tested[0]);
	}

	@Test
	public void ofTwoStoredCountsTheHighestCountsAndTheOtherIsRemoved()
			throws Exception {
		String id = wallet("Own");
		record(id, "2");
		record(id, "5");
		record(id, "1");
		assertEquals(3, triesRecords(id));
		assertEquals("wait", open(id, RIGHT));
		assertEquals(1, triesRecords(id));
		assertEquals("5", counted(id));
		clock.addAndGet(3_999);
		assertEquals("wait", open(id, RIGHT));
		clock.addAndGet(1);
		assertEquals("opened", open(id, RIGHT));
		assertEquals(0, triesRecords(id));
	}

	@Test
	public void aCountThatCannotBeReadStandsForTheFreeTriesUsedUp()
			throws Exception {
		String id = wallet("Own");
		record(id, "not a number");
		assertEquals("wrong", open(id, WRONG));
		assertEquals("3", counted(id));
		assertEquals("wait", open(id, RIGHT));
		clock.addAndGet(1_000);
		assertEquals("opened", open(id, RIGHT));
	}

	@Test
	public void whileTheCountCannotBeReadNoTryIsMadeAndTheDelayStillComes()
			throws Exception {
		String id = wallet("Own");
		int[] tested = new int[1];
		vault.duringPasswordTry = () -> tested[0]++;
		vault.listFails = true;
		for (int i = 0; i < 5; i++) assertEquals("failed", open(id, WRONG));
		assertEquals(0, tested[0]);
		vault.listFails = false;
		assertEquals("wrong", open(id, WRONG));
		assertEquals(1, tested[0]);
		assertEquals("wait", open(id, RIGHT));
		assertEquals("3", counted(id));
	}

	@Test
	public void eachWalletHasItsOwnCount() throws Exception {
		String first = wallet("First");
		String second = wallet("Second");
		for (int i = 0; i < 3; i++) assertEquals("wrong", open(first, WRONG));
		assertEquals("wait", open(first, RIGHT));
		assertEquals("opened", open(second, RIGHT));
		assertEquals("wrong", open(second, WRONG));
		assertFalse(store.passwordThrottled(second));
		assertTrue(store.passwordThrottled(first));
		assertFalse(store.passwordThrottled((String) null));
	}

	@Test
	public void deletingAWalletRemovesItsCount() throws Exception {
		String id = wallet("Own");
		assertEquals("wrong", open(id, WRONG));
		assertEquals("1", counted(id));
		store.deleteWallet(id);
		assertEquals("none", counted(id));
		assertEquals(0, vault.size());
	}

	@Test
	public void aNewWalletPasswordHasAtLeastSixCharacters() throws Exception {
		for (WalletCoin coin : WalletCoin.values()) {
			assertThrows(coin.name(), WalletStore.ShortPasswordException.class,
					() -> store.createWallet(coin, "Short",
							WORDS.toCharArray(), "12345".toCharArray()));
			assertEquals(coin.name(), 0, store.listWallets().size());
			String id = store.createWallet(coin, "Long", WORDS.toCharArray(),
					"123456".toCharArray());
			assertEquals("opened", open(id, "123456"));
			store.deleteWallet(id);
		}
		assertTrue(WalletStore.passwordTooShort("12345".toCharArray()));
		assertFalse(WalletStore.passwordTooShort("123456".toCharArray()));
		assertFalse(WalletStore.passwordTooShort(null));
		assertFalse(WalletStore.passwordTooShort(new char[0]));
	}

	@Test
	public void aWalletWithAShorterPasswordFromBeforeStillOpens()
			throws Exception {
		byte[] words = WORDS.getBytes(StandardCharsets.UTF_8);
		byte[] content = new byte[1 + words.length];
		content[0] = 1;
		System.arraycopy(words, 0, content, 1, words.length);
		VaultItem old = vault.manager.addItemWithPassword(
				VaultItem.ItemType.WALLET, "BTC\nOld", content,
				"abc".toCharArray());
		assertEquals("opened", open(old.id, "abc"));
		assertEquals("wrong", open(old.id, "abd"));
		assertEquals("opened", open(old.id, "abc"));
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

	private static byte[] fastKey(char[] password, byte[] salt,
			com.professor.zerion.android.vault.crypto.Argon2.Argon2Params p) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(salt, "HmacSHA256"));
			mac.update(new String(password).getBytes(StandardCharsets.UTF_8));
			return mac.doFinal(p.toBytes());
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private static File contentFile(File root, String id) {
		File[] kids = root.listFiles();
		if (kids == null) return null;
		for (File f : kids) {
			if (f.isDirectory()) {
				File found = contentFile(f, id);
				if (found != null) return found;
			} else if (f.getName().equals("content.bin")
					&& f.getParentFile().getName().equals(id)) {
				return f;
			}
		}
		return null;
	}

	@Test
	public void onlyAWrongPasswordIsCountedNotALockOrADamagedFile()
			throws Exception {
		VaultManager real = new VaultManager(app, location(),
				WalletPasswordThrottleTest::fastKey);
		real.createVault(VAULT.clone());
		WalletStore s = new WalletStore(real, clock::get);
		String id = s.createWallet(WalletCoin.BTC, "Own", WORDS.toCharArray(),
				RIGHT.toCharArray());

		assertEquals("wrong", open(s, id, WRONG));
		assertEquals("1", new String(s.readWalletSecret(id,
				WalletStore.PASSWORD_TRIES), StandardCharsets.US_ASCII));
		assertEquals("opened", open(s, id, RIGHT));
		assertNull(s.readWalletSecret(id, WalletStore.PASSWORD_TRIES));

		File content = contentFile(dir, id);
		assertNotNull(content);
		byte[] bytes = Files.readAllBytes(content.toPath());
		byte[] damaged = bytes.clone();
		damaged[40] ^= 0x5A;
		Files.write(content.toPath(), damaged);
		for (int i = 0; i < 4; i++) {
			assertEquals("failed", open(s, id, RIGHT));
		}
		assertNull(s.readWalletSecret(id, WalletStore.PASSWORD_TRIES));
		assertFalse(s.passwordThrottled(id));
		Files.write(content.toPath(), bytes);
		assertEquals("opened", open(s, id, RIGHT));

		real.lockVault();
		for (int i = 0; i < 4; i++) {
			assertEquals("failed", open(s, id, WRONG));
		}
		assertTrue(real.unlockVault(VAULT.clone()));
		assertNull(s.readWalletSecret(id, WalletStore.PASSWORD_TRIES));
		assertEquals("opened", open(s, id, RIGHT));
	}
}
