package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import androidx.lifecycle.LiveData;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthViewModelTest {

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";

	private VaultViewModelRig rig;
	private EthWalletManager manager;
	private EthViewModel vm;

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		manager = new EthWalletManager(rig.vault.manager, rig.store, () -> 0);
		vm = new EthViewModel(rig.app, manager, rig.store, Runnable::run);
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static <T> T taken(LiveData<Event<T>> live) {
		Event<T> e = live.getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	private void open(String credential) {
		vm.setupSection(false, credential.toCharArray());
		idle();
		assertEquals(EthViewModel.Section.OPEN, vm.getSection().getValue());
	}

	@Test
	public void aLockedSectionShowsNothingAndSaysWhy() throws Exception {
		vm.refreshSection();
		idle();
		assertEquals(EthViewModel.Section.NEEDS_SETUP,
				vm.getSection().getValue());
		vm.loadWallets();
		idle();
		assertNull(vm.getWallets().getValue());
		assertEquals(Integer.valueOf(R.string.eth_error_session),
				taken(vm.getError()));
		vm.loadBitcoinWallets();
		idle();
		assertNull(vm.getBitcoinWallets().getValue());
	}

	@Test
	public void settingUpOpensTheSectionAndLockingClosesIt() {
		open("section-pass");
		assertTrue(vm.sectionOpen());
		assertFalse(vm.credentialIsPin());
		vm.lockSection();
		idle();
		assertEquals(EthViewModel.Section.LOCKED, vm.getSection().getValue());
		char[] wrong = "nope-nope".toCharArray();
		vm.unlockSection(wrong);
		idle();
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		assertEquals(EthViewModel.Section.LOCKED, vm.getSection().getValue());
		assertEquals('\0', wrong[0]);
		vm.unlockSection("section-pass".toCharArray());
		idle();
		assertEquals(EthViewModel.Section.OPEN, vm.getSection().getValue());
	}

	@Test
	public void aNewWalletHandsOverItsPhraseOnce() throws Exception {
		open("section-pass");
		char[] pw = "wallet-pass".toCharArray();
		vm.createNew("Main", pw);
		idle();
		assertEquals('\0', pw[0]);
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		assertEquals("Main", c.name);
		assertNotNull(c.phrase);
		assertEquals(12, new String(c.phrase).trim().split(" +").length);
		assertNull(taken(vm.getCreated()));
		List<EthViewModel.WalletItem> items = vm.getWallets().getValue();
		assertEquals(1, items.size());
		assertEquals(c.walletId, items.get(0).id);
		assertTrue(items.get(0).hasPassword);
		boolean stored = false;
		for (WalletRecord r : rig.store.listWallets()) {
			if (r.id.equals(c.walletId) && r.coin == WalletCoin.ETH) stored = true;
		}
		assertTrue(stored);
	}

	@Test
	public void theRecoveryPhraseNeedsTheWalletPassword() throws Exception {
		open("section-pass");
		vm.restore("Restored", WORDS.toCharArray(), "wallet-pass".toCharArray(),
				null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		assertNull(c.phrase);
		char[] wrong = "other-pass".toCharArray();
		vm.revealPhrase(c.walletId, true, wrong);
		idle();
		assertNull(taken(vm.getPhrase()));
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		assertEquals('\0', wrong[0]);
		vm.revealPhrase(c.walletId, true, "wallet-pass".toCharArray());
		idle();
		char[] words = taken(vm.getPhrase());
		assertNotNull(words);
		assertTrue(Arrays.equals(WORDS.toCharArray(), words));
		vm.lockSection();
		vm.revealPhrase(c.walletId, true, "wallet-pass".toCharArray());
		idle();
		assertNull(taken(vm.getPhrase()));
		assertEquals(Integer.valueOf(R.string.eth_error_session),
				taken(vm.getError()));
	}

	@Test
	public void reusingABitcoinPhraseNeedsTheBitcoinCredential()
			throws Exception {
		open("section-pass");
		String btc = rig.store.createWallet(WalletCoin.BTC, "Daily",
				WORDS.toCharArray(), null);
		vm.loadBitcoinWallets();
		idle();
		List<WalletRecord> list = vm.getBitcoinWallets().getValue();
		assertEquals(1, list.size());
		assertEquals(btc, list.get(0).id);
		char[] password = "wallet-pass".toCharArray();
		vm.reuseBitcoin(btc, new char[0], null, "Shared", password, null);
		idle();
		assertEquals(Integer.valueOf(R.string.eth_error_password_needed),
				taken(vm.getError()));
		assertNull(taken(vm.getCreated()));
		assertEquals('\0', password[0]);
		int eth = 0;
		for (WalletRecord r : rig.store.listWallets()) {
			if (r.coin == WalletCoin.ETH) eth++;
		}
		assertEquals(0, eth);
	}

	@Test
	public void deletingNeedsAnOpenWalletAndTheSectionCredential()
			throws Exception {
		open("section-pass");
		vm.restore("Restored", WORDS.toCharArray(), "wallet-pass".toCharArray(),
				null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		char[] cred = "section-pass".toCharArray();
		char[] pw = "wallet-pass".toCharArray();
		vm.delete(c.walletId, cred, pw, false);
		idle();
		assertNull(taken(vm.getDeleted()));
		assertEquals(Integer.valueOf(R.string.eth_error_session),
				taken(vm.getError()));
		assertEquals('\0', cred[0]);
		assertEquals('\0', pw[0]);
		List<String> ids = new ArrayList<>();
		for (WalletRecord r : rig.store.listWallets()) ids.add(r.id);
		assertTrue(ids.contains(c.walletId));
	}

	@Test
	public void sendingWithoutAnOpenWalletFailsClosed() {
		open("section-pass");
		vm.prepare("missing", new com.professor.zerion.android.vault.wallet.eth
				.EthWallet.SendRequest(
				com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.Asset.ETH,
				"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed",
				java.math.BigInteger.ONE, false, false, null, false),
				EthWalletDetailFragment.RATIO_CURRENCY);
		idle();
		assertNull(taken(vm.getPlan()));
		assertNull(taken(vm.getConfirm()));
		assertEquals(Integer.valueOf(R.string.eth_error_session),
				taken(vm.getError()));
	}
}
