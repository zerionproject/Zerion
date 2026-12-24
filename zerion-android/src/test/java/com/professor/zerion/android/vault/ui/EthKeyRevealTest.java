package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import androidx.lifecycle.LiveData;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthKeyRevealTest {

	private static final String SECTION = "section-pass";
	private static final String WALLET = "wallet-pass";

	private VaultViewModelRig rig;
	private EthWalletManager manager;
	private EthViewModel vm;
	private Map<String, String> vector;

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		manager = new EthWalletManager(rig.vault.manager, rig.store, () -> 0);
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				Runnable::run);
		vector = new LinkedHashMap<>();
		try (InputStream in = EthKeyRevealTest.class.getResourceAsStream(
				"/eth/bip44-vector.txt")) {
			assertNotNull(in);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buf = new byte[4096];
			int n;
			while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
			for (String line : new String(out.toByteArray(),
					StandardCharsets.UTF_8).split("\n")) {
				int eq = line.indexOf('=');
				if (eq > 0) {
					vector.put(line.substring(0, eq),
							line.substring(eq + 1).trim());
				}
			}
		}
		vm.setupSection(false, SECTION.toCharArray());
		idle();
		assertEquals(EthViewModel.Section.OPEN, vm.getSection().getValue());
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static <T> T taken(LiveData<Event<T>> live) {
		Event<T> e = live.getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	private String restored() {
		vm.restore("Restored", vector.get("mnemonic").toCharArray(),
				WALLET.toCharArray(), null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		return c.walletId;
	}

	private String withoutPassword() throws Exception {
		String id = manager.create("Plain",
				vector.get("mnemonic").toCharArray(), null);
		boolean found = false;
		for (com.professor.zerion.android.vault.wallet.WalletRecord r
				: rig.store.listWallets()) {
			if (r.id.equals(id)) {
				found = true;
				assertFalse(r.hasPassword);
			}
		}
		assertTrue(found);
		return id;
	}

	private EthViewModel.PrivateKey ask(String id, boolean walletPassword,
			String secret) {
		char[] typed = secret.toCharArray();
		vm.revealPrivateKey(id, walletPassword, typed);
		idle();
		assertArrayEquals("the typed secret is wiped", new char[typed.length],
				typed);
		return taken(vm.getPrivateKey());
	}

	private static String text(WalletKeys keys, WalletKeys.Kind kind) {
		for (WalletKeys.Value v : keys.values()) {
			if (v.kind == kind) return new String(v.text);
		}
		throw new AssertionError("no " + kind);
	}

	private static void assertWiped(WalletKeys keys) {
		assertTrue(keys.wiped());
		for (WalletKeys.Value v : keys.values()) {
			assertArrayEquals(new char[v.text.length], v.text);
		}
	}

	private void lockVault() {
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
		idle();
	}

	@Test
	public void theWalletPasswordShowsTheKeyOfThePublishedVector() {
		String id = restored();
		EthViewModel.PrivateKey k = ask(id, true, WALLET);
		assertNotNull(k);
		assertEquals(id, k.walletId);
		assertNotNull(k.keys);
		assertNull(taken(vm.getError()));
		assertEquals(WalletCoin.ETH, k.keys.coin);
		assertEquals(2, k.keys.values().size());
		assertEquals(vector.get("privateKey"),
				text(k.keys, WalletKeys.Kind.ETH_PRIVATE_KEY));
		assertEquals(vector.get("address"),
				text(k.keys, WalletKeys.Kind.ETH_ADDRESS));
		assertNull("the key is handed over once", taken(vm.getPrivateKey()));
		assertTrue(vm.claimKeys(k.keys));
		vm.releaseKeys(k.keys);
		assertWiped(k.keys);
		assertFalse(vm.claimKeys(k.keys));
	}

	@Test
	public void aWrongWalletPasswordShowsNothingAndCountsTowardTheLimit() {
		String id = restored();
		Integer last = null;
		for (int i = 0; i < 10; i++) {
			assertNull(ask(id, true, "other-pass"));
			last = taken(vm.getError());
			assertNotNull(last);
			if (last != R.string.eth_error_wrong_password) break;
		}
		assertEquals("wrong entries on this screen are counted like every "
						+ "other wallet password entry",
				Integer.valueOf(R.string.wallet_auth_too_many), last);
		assertNull(ask(id, true, WALLET));
		assertEquals(Integer.valueOf(R.string.wallet_auth_too_many),
				taken(vm.getError()));
		assertNull(vm.getPrivateKey().getValue());
	}

	@Test
	public void aWalletWithoutItsOwnPasswordAsksForTheSectionSecret()
			throws Exception {
		String id = withoutPassword();
		assertNull(ask(id, false, "not-the-one"));
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		EthViewModel.PrivateKey k = ask(id, false, SECTION);
		assertNotNull(k);
		assertNotNull(k.keys);
		assertEquals(vector.get("privateKey"),
				text(k.keys, WalletKeys.Kind.ETH_PRIVATE_KEY));
		vm.releaseKeys(k.keys);
	}

	@Test
	public void aWalletWithoutPasswordIsNotOpenedByAnyTypedWalletPassword()
			throws Exception {
		String id = withoutPassword();
		assertNull(ask(id, true, "anything"));
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		assertNull(vm.getPrivateKey().getValue());
	}

	@Test
	public void thePhraseOfAWalletWithoutPasswordIsShownOnlyForTheSectionSecret()
			throws Exception {
		String id = withoutPassword();
		for (String entry : new String[] {"anything", SECTION}) {
			char[] typed = entry.toCharArray();
			vm.revealPhrase(id, true, typed);
			idle();
			assertNull("a typed wallet password is checked by nothing here, "
					+ "so it opens nothing", taken(vm.getPhrase()));
			assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
					taken(vm.getError()));
			assertArrayEquals(new char[typed.length], typed);
		}
		vm.revealPhrase(id, false, "not-the-one".toCharArray());
		idle();
		assertNull(taken(vm.getPhrase()));
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		vm.revealPhrase(id, false, SECTION.toCharArray());
		idle();
		EthViewModel.Phrase p = taken(vm.getPhrase());
		assertNotNull(p);
		assertEquals(id, p.walletId);
		assertEquals(vector.get("mnemonic"), new String(p.words));
		assertNull(taken(vm.getError()));
		vm.release(p.words);
	}

	@Test
	public void thePhraseOfAWalletWithItsOwnPasswordNeedsThatPassword() {
		String id = restored();
		vm.revealPhrase(id, false, SECTION.toCharArray());
		idle();
		assertNull(taken(vm.getPhrase()));
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		vm.revealPhrase(id, true, WALLET.toCharArray());
		idle();
		EthViewModel.Phrase p = taken(vm.getPhrase());
		assertNotNull(p);
		assertEquals(vector.get("mnemonic"), new String(p.words));
		vm.release(p.words);
	}

	@Test
	public void theSectionSecretDoesNotReplaceAWalletPassword() {
		String id = restored();
		assertNull(ask(id, false, SECTION));
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		assertNull(vm.getPrivateKey().getValue());
	}

	@Test
	public void aClosedSectionShowsNothing() {
		String id = restored();
		vm.lockSection();
		idle();
		assertNull(ask(id, true, WALLET));
		assertEquals(Integer.valueOf(R.string.eth_error_session),
				taken(vm.getError()));
	}

	@Test
	public void aVaultLockWipesKeysNoScreenHasTaken() {
		String id = restored();
		vm.revealPrivateKey(id, true, WALLET.toCharArray());
		idle();
		Event<EthViewModel.PrivateKey> ev = vm.getPrivateKey().getValue();
		assertNotNull(ev);
		EthViewModel.PrivateKey k = ev.getIfNotHandled();
		assertNotNull(k);
		assertNotNull(k.keys);
		lockVault();
		assertWiped(k.keys);
		assertNull(vm.getPrivateKey().getValue());
		assertFalse(vm.claimKeys(k.keys));
	}

	@Test
	public void aVaultLockWipesKeysThatAreBeingShown() {
		String id = restored();
		EthViewModel.PrivateKey k = ask(id, true, WALLET);
		assertNotNull(k);
		assertTrue(vm.claimKeys(k.keys));
		lockVault();
		assertWiped(k.keys);
		assertFalse(vm.claimKeys(k.keys));
	}

	@Test
	public void closingTheSectionWipesTheKeys() {
		String id = restored();
		EthViewModel.PrivateKey k = ask(id, true, WALLET);
		assertNotNull(k);
		assertTrue(vm.claimKeys(k.keys));
		vm.lockSection();
		idle();
		assertWiped(k.keys);
		assertNull(vm.getPrivateKey().getValue());
		assertFalse(vm.claimKeys(k.keys));
	}

	@Test
	public void aKeyAskedBeforeALockIsNotShownAfterTheNextUnlock() {
		String id = restored();
		List<Runnable> queued = new ArrayList<>();
		EthViewModel slow = new EthViewModel(rig.app, manager, rig.store,
				rig.vault.manager, queued::add);
		slow.refreshSection();
		while (!queued.isEmpty()) queued.remove(0).run();
		idle();
		assertEquals(EthViewModel.Section.OPEN, slow.getSection().getValue());
		slow.revealPrivateKey(id, true, WALLET.toCharArray());
		assertEquals(1, queued.size());
		Runnable asked = queued.remove(0);
		slow.lockSection();
		slow.unlockSection(SECTION.toCharArray());
		while (!queued.isEmpty()) queued.remove(0).run();
		idle();
		assertEquals(EthViewModel.Section.OPEN, slow.getSection().getValue());
		taken(slow.getError());
		asked.run();
		while (!queued.isEmpty()) queued.remove(0).run();
		idle();
		assertNull("the request belongs to the unlock before the lock",
				slow.getPrivateKey().getValue());
		assertEquals(Integer.valueOf(R.string.eth_error_session),
				taken(slow.getError()));
		slow.onCleared();
	}

	@Test
	public void theWalletScreenShowsOnlyTheKeyOfItsOwnOpenWallet()
			throws Exception {
		String s = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/vault/ui/"
						+ "EthWalletDetailFragment.java")),
				StandardCharsets.UTF_8).replaceAll("\\s+", " ");
		assertTrue(s.contains("if (!k.walletId.equals(walletId) || "
				+ "!walletOpen()) { viewModel.releaseKeys(k.keys); return; } "
				+ "if (k.keys == null) { "
				+ "track(WalletKeyScreen.unavailable(requireContext(), "
				+ "WalletCoin.ETH)).show(); return; } "
				+ "if (!viewModel.claimKeys(k.keys)) return; "
				+ "track(WalletKeyScreen.openOver(this, walletName, k.keys, "
				+ "this::walletOpen, "
				+ "() -> viewModel.releaseKeys(k.keys)).dialog).show();"));
		assertTrue(s.contains("viewModel.revealPrivateKey(walletId, true, "
				+ "pw);"));
		assertTrue(s.contains("viewModel.revealPrivateKey(walletId, false, "
				+ "c);"));
		assertTrue("the row sits directly under the recovery phrase row",
				s.contains(".action(R.drawable.ic_key, "
						+ "R.string.eth_show_phrase, this::askPhrase) "
						+ ".action(R.drawable.ic_key, R.string.key13_row_key, "
						+ "this::askPrivateKey)"));
	}
}
