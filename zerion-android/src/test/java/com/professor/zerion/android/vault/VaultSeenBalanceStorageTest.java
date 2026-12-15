package com.professor.zerion.android.vault;

import android.app.Application;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.storage.VaultLocation;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletStore;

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

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.util.IoUtils.deleteFileOrDir;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
public class VaultSeenBalanceStorageTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String ALIAS = "zerion_vault_master_key_seen";
	private static final char[] PASSWORD = "vault password 4&Rt".toCharArray();
	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final long AMOUNT = 0x0123456789ABCDL;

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
		dir = Files.createTempDirectory("vault-seen").toFile();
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
		return new VaultManager(app, location(), kdf);
	}

	private static boolean anyFileHolds(File root, byte[] needle)
			throws Exception {
		File[] kids = root.listFiles();
		if (kids == null) return false;
		for (File f : kids) {
			if (f.isDirectory()) {
				if (anyFileHolds(f, needle)) return true;
			} else if (contains(Files.readAllBytes(f.toPath()), needle)) {
				return true;
			}
		}
		return false;
	}

	private static boolean contains(byte[] hay, byte[] needle) {
		outer:
		for (int i = 0; i + needle.length <= hay.length; i++) {
			for (int j = 0; j < needle.length; j++) {
				if (hay[i + j] != needle[j]) continue outer;
			}
			return true;
		}
		return false;
	}

	private static byte[] amountBytes() {
		return java.nio.ByteBuffer.allocate(8).putLong(AMOUNT).array();
	}

	@Test
	public void theSeenBalanceIsEncryptedAndReadableOnlyWhileUnlocked()
			throws Exception {
		VaultManager m = process();
		m.createVault(PASSWORD.clone());
		WalletStore store = new WalletStore(m);
		String id = store.createWallet(WalletCoin.BTC, "Main",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = new WalletBalanceCache(store, m::isUnlocked);
		assertTrue(cache.remember(id, AMOUNT));
		assertEquals(AMOUNT, cache.read(id).amount);
		assertFalse(anyFileHolds(location().directory(), amountBytes()));

		m.lockVault();
		assertNull(cache.read(id));
		assertFalse(cache.remember(id, AMOUNT + 1));

		VaultManager again = process();
		assertTrue(again.unlockVault(PASSWORD.clone()));
		WalletBalanceCache reopened = new WalletBalanceCache(
				new WalletStore(again), again::isUnlocked);
		WalletBalanceCache.Seen seen = reopened.read(id);
		assertNotNull(seen);
		assertEquals(AMOUNT, seen.amount);
	}

	@Test
	public void wipingTheVaultRemovesEverySeenBalance() throws Exception {
		VaultManager m = process();
		m.createVault(PASSWORD.clone());
		WalletStore store = new WalletStore(m);
		String id = store.createWallet(WalletCoin.XMR, "Savings",
				WORDS.toCharArray(), null);
		new WalletBalanceCache(store, m::isUnlocked).remember(id, AMOUNT);
		assertEquals(Collections.singletonList(id),
				store.walletIdsWithSecret(WalletBalanceCache.ITEM_NAME));

		m.wipeVault();
		assertFalse(m.vaultExists());

		VaultManager fresh = process();
		fresh.createVault(PASSWORD.clone());
		WalletStore freshStore = new WalletStore(fresh);
		assertTrue(freshStore.walletIdsWithSecret(
				WalletBalanceCache.ITEM_NAME).isEmpty());
		assertNull(new WalletBalanceCache(freshStore, fresh::isUnlocked)
				.read(id));
	}

	@Test
	public void aWalletWithItsOwnPasswordGetsNoSeenBalanceInTheVault()
			throws Exception {
		VaultManager m = process();
		m.createVault(PASSWORD.clone());
		WalletStore store = new WalletStore(m);
		String id = store.createWallet(WalletCoin.BTC, "Locked",
				WORDS.toCharArray(), "own wallet pass 7&Kp".toCharArray());
		WalletBalanceCache cache = new WalletBalanceCache(store, m::isUnlocked);
		assertFalse(cache.remember(id, AMOUNT));
		assertNull(cache.read(id));
		assertTrue(store.walletIdsWithSecret(WalletBalanceCache.ITEM_NAME)
				.isEmpty());
	}

	@Test
	public void deletingTheWalletRemovesItsSeenBalanceFromTheVault()
			throws Exception {
		VaultManager m = process();
		m.createVault(PASSWORD.clone());
		WalletStore store = new WalletStore(m);
		String id = store.createWallet(WalletCoin.BTC, "Main",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = new WalletBalanceCache(store, m::isUnlocked);
		cache.remember(id, AMOUNT);
		store.deleteWallet(id);
		assertNull(cache.read(id));
		assertTrue(store.walletIdsWithSecret(WalletBalanceCache.ITEM_NAME)
				.isEmpty());
	}
}
