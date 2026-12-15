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
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				Runnable::run);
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
	public void aPinSectionIsKnownWithoutAskingTheStoreAgain() {
		vm.setupSection(true, "2468".toCharArray());
		idle();
		assertTrue(vm.sectionOpen());
		assertTrue(vm.credentialIsPin());
		vm.lockSection();
		idle();
		assertFalse(vm.sectionOpen());
		assertTrue(vm.credentialIsPin());
		assertNull(vm.openWalletId());
	}

	@Test
	public void aVaultLockWipesPendingPhrasesAndForgetsTheWallets()
			throws Exception {
		open("section-pass");
		vm.createNew("Main", "wallet-pass".toCharArray());
		vm.loadNodeConfig();
		idle();
		Event<EthViewModel.Created> pending = vm.getCreated().getValue();
		assertNotNull(pending);
		assertNotNull(vm.getWallets().getValue());
		assertNotNull(vm.getNodeConfig().getValue());
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
		idle();
		EthViewModel.Created c = pending.getIfNotHandled();
		assertNotNull(c);
		assertTrue(Arrays.equals(new char[c.phrase.length], c.phrase));
		assertFalse(vm.claim(c.phrase));
		assertFalse(vm.sectionOpen());
		assertNull(vm.openWalletId());
		assertFalse(EthViewModel.Section.OPEN == vm.getSection().getValue());
		assertNull(vm.getCreated().getValue());
		assertNull(vm.getPhrase().getValue());
		assertNull(vm.getWallets().getValue());
		assertNull(vm.getBalances().getValue());
		assertNull(vm.getHistory().getValue());
		assertNull(vm.getNodeConfig().getValue());
		assertNull(vm.getPlan().getValue());
		assertNull(vm.getReceive().getValue());
	}

	@Test
	public void aShownPhraseIsWipedWhenTheVaultLocks() throws Exception {
		open("section-pass");
		vm.restore("Restored", WORDS.toCharArray(), "wallet-pass".toCharArray(),
				null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		vm.revealPhrase(c.walletId, true, "wallet-pass".toCharArray());
		idle();
		EthViewModel.Phrase p = taken(vm.getPhrase());
		assertNotNull(p);
		assertTrue(vm.claim(p.words));
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
		idle();
		assertTrue(Arrays.equals(new char[p.words.length], p.words));
		assertFalse(vm.claim(p.words));
	}

	@Test
	public void aNewWalletKeepsItsBackupUntilThePhraseWasShown()
			throws Exception {
		open("section-pass");
		vm.createNew("Main", "wallet-pass".toCharArray());
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		assertTrue(vm.claim(c.phrase));
		vm.release(c.phrase);
		assertEquals('\0', c.phrase[0]);
		EthViewModel.Backup b = vm.pendingBackup();
		assertNotNull(b);
		assertEquals(c.walletId, b.walletId);
		assertEquals("Main", b.name);
		char[] wrong = "other-pass".toCharArray();
		vm.revealPhrase(b.walletId, true, wrong);
		idle();
		assertNull(taken(vm.getPhrase()));
		assertEquals('\0', wrong[0]);
		assertNotNull(vm.pendingBackup());
		vm.revealPhrase(b.walletId, true, "wallet-pass".toCharArray());
		idle();
		EthViewModel.Phrase p = taken(vm.getPhrase());
		assertNotNull(p);
		assertEquals(c.walletId, p.walletId);
		assertTrue(vm.claim(p.words));
		assertEquals(12, new String(p.words).trim().split(" +").length);
		vm.backupShown(p.walletId);
		assertNull(vm.pendingBackup());
	}

	@Test
	public void clearingTheModelStopsItsWorkerAndItsLockListener()
			throws Exception {
		int before = rig.vault.lockListeners.size();
		EthViewModel own = new EthViewModel(rig.app, manager, rig.store,
				rig.vault.manager);
		assertEquals(before + 1, rig.vault.lockListeners.size());
		own.onCleared();
		assertEquals(before, rig.vault.lockListeners.size());
		own.refreshSection();
		for (int i = 0; i < 20; i++) {
			Thread.sleep(10);
			idle();
		}
		assertNull(own.getSection().getValue());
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
		EthViewModel.Phrase shown = taken(vm.getPhrase());
		assertNotNull(shown);
		assertEquals(c.walletId, shown.walletId);
		assertTrue(Arrays.equals(WORDS.toCharArray(), shown.words));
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
		assertEquals(0, ethWallets());

		VaultViewModel bitcoin = rig.newModel();
		rig.unlockWalletSection(bitcoin, "bitcoin-section");
		char[] wrong = "not-bitcoin".toCharArray();
		vm.reuseBitcoin(btc, wrong, null, "Shared",
				"wallet-pass".toCharArray(), null);
		idle();
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		assertEquals('\0', wrong[0]);
		assertEquals(0, ethWallets());

		vm.reuseBitcoin(btc, "bitcoin-section".toCharArray(), null, "Shared",
				"wallet-pass".toCharArray(), null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		assertNull(c.phrase);
		assertEquals(1, ethWallets());
	}

	private int ethWallets() throws Exception {
		int eth = 0;
		for (WalletRecord r : rig.store.listWallets()) {
			if (r.coin == WalletCoin.ETH) eth++;
		}
		return eth;
	}

	@Test
	public void deletingNeedsBothSecretsAndShowsItsWarningsFirst()
			throws Exception {
		open("section-pass");
		vm.restore("Restored", WORDS.toCharArray(), "wallet-pass".toCharArray(),
				null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		vm.prepareDelete(c.walletId);
		idle();
		EthViewModel.DeleteCheck check = taken(vm.getDeleteCheck());
		assertNotNull(check);
		assertEquals(c.walletId, check.walletId);
		assertFalse(check.holdsFunds);
		assertFalse(check.pending);

		char[] wrongCred = "not-the-section".toCharArray();
		vm.delete(c.walletId, wrongCred, "wallet-pass".toCharArray(), false);
		idle();
		assertNull(taken(vm.getDeleted()));
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		assertEquals('\0', wrongCred[0]);
		assertTrue(stored(c.walletId));

		char[] wrongPw = "other-pass".toCharArray();
		vm.delete(c.walletId, "section-pass".toCharArray(), wrongPw, false);
		idle();
		assertNull(taken(vm.getDeleted()));
		assertEquals(Integer.valueOf(R.string.eth_error_wrong_password),
				taken(vm.getError()));
		assertEquals('\0', wrongPw[0]);
		assertTrue(stored(c.walletId));

		char[] cred = "section-pass".toCharArray();
		char[] pw = "wallet-pass".toCharArray();
		vm.delete(c.walletId, cred, pw, false);
		idle();
		assertEquals(c.walletId, taken(vm.getDeleted()));
		assertEquals('\0', cred[0]);
		assertEquals('\0', pw[0]);
		assertFalse(stored(c.walletId));
	}

	private boolean stored(String id) throws Exception {
		List<String> ids = new ArrayList<>();
		for (WalletRecord r : rig.store.listWallets()) ids.add(r.id);
		return ids.contains(id);
	}

	@Test
	public void theSendNodeIsCheckedOnlyForAnOpenWallet() {
		open("section-pass");
		vm.checkSender("missing");
		idle();
		assertNull(taken(vm.getSenderChecked()));
		assertEquals(Integer.valueOf(R.string.eth_error_session),
				taken(vm.getError()));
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
