package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.widget.CheckBox;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.eth.EthSettings;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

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
	public void theWalletScreenGetsItsValueCurrencyAndPrices() throws Exception {
		open("section-pass");
		vm.createNew("Main", "wallet-pass".toCharArray());
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		vm.open(c.walletId, "wallet-pass".toCharArray());
		idle();
		assertEquals(c.walletId, vm.openWalletId());
		EthViewModel.Fiat f = vm.getFiat().getValue();
		assertNotNull(f);
		assertTrue(f.shown);
		assertEquals("USD", f.currency);
		assertNull(f.rates);

		new EthSettings(rig.store).saveRates(EthPrice.Rates.parse(
				"ETH:USD:3000;ETH:EUR:2800"), System.currentTimeMillis());
		new BtcWalletSettings(rig.store).saveCurrency("EUR");
		vm.showCached(c.walletId);
		idle();
		f = vm.getFiat().getValue();
		assertNotNull(f);
		assertEquals("EUR", f.currency);
		assertNotNull(f.rates);
		assertEquals(0, new BigDecimal("2800").compareTo(f.rates.get(
				WalletBalanceCache.Asset.ETH, "EUR")));

		new BtcWalletSettings(rig.store).saveShowFiat(false);
		vm.showCached(c.walletId);
		idle();
		f = vm.getFiat().getValue();
		assertNotNull(f);
		assertFalse(f.shown);
		assertNull(f.rates);

		vm.lockSection();
		idle();
		assertNull(vm.getFiat().getValue());
		vm.showCached(c.walletId);
		idle();
		assertNull(vm.getFiat().getValue());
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

	private int sectionFailures() throws Exception {
		return new BtcWalletSettings(rig.store).read()
				.getJSONObject(EthSettings.SECTION).getJSONObject("_auth")
				.optInt("authFailures", 0);
	}

	private EthViewModel.SectionChange change(String current, boolean pin,
			String next) {
		char[] c = current.toCharArray();
		char[] n = next.toCharArray();
		vm.changeSection(c, pin, n);
		idle();
		assertTrue(Arrays.equals(new char[c.length], c));
		assertTrue(Arrays.equals(new char[n.length], n));
		EthViewModel.SectionChange r = taken(vm.getSectionChanged());
		assertNotNull(r);
		return r;
	}

	@Test
	public void theSectionCredentialCanBeChangedAndTheSectionStaysOpen()
			throws Exception {
		open("section-pass");
		EthViewModel.SectionChange r = change("section-pass", true, "2468");
		assertEquals(EthViewModel.SectionChange.DONE, r.outcome);
		assertEquals(R.string.uw_section_changed, r.message);
		assertEquals(EthViewModel.Section.OPEN, vm.getSection().getValue());
		assertTrue(vm.sectionOpen());
		assertTrue(vm.credentialIsPin());
		assertTrue(manager.sectionUnlocked());
		assertEquals(0, sectionFailures());
		vm.lockSection();
		idle();
		assertFalse(manager.unlockSection("section-pass".toCharArray()));
		assertTrue(manager.unlockSection("2468".toCharArray()));
	}

	@Test
	public void aWrongCurrentValueIsRefusedAndCounted() throws Exception {
		open("section-pass");
		EthViewModel.SectionChange r = change("not-the-pass", true, "2468");
		assertEquals(EthViewModel.SectionChange.REFUSED, r.outcome);
		assertEquals(R.string.uw_section_wrong, r.message);
		assertEquals(1, sectionFailures());
		assertTrue(vm.sectionOpen());
		assertFalse(vm.credentialIsPin());
		boolean relocked = false;
		for (int i = 0; i < 3 && !relocked; i++) {
			r = change("not-the-pass", true, "2468");
			relocked = r.outcome == EthViewModel.SectionChange.RELOCKED;
		}
		assertTrue(relocked);
		assertEquals(R.string.uw_section_relocked, r.message);
		assertFalse(vm.sectionOpen());
		assertFalse(manager.sectionUnlocked());
		assertTrue(sectionFailures() >= 2);
		assertFalse(manager.credentialIsPin());
	}

	@Test
	public void aNewSectionCredentialMustFollowTheRules() throws Exception {
		open("section-pass");
		EthViewModel.SectionChange r = change("section-pass", true, "12ab");
		assertEquals(EthViewModel.SectionChange.REFUSED, r.outcome);
		assertEquals(R.string.eth_section_pin_digits, r.message);
		r = change("section-pass", true, "123");
		assertEquals(R.string.eth_section_pin_short, r.message);
		r = change("section-pass", false, "short");
		assertEquals(EthViewModel.SectionChange.REFUSED, r.outcome);
		assertEquals(R.string.eth_section_password_short, r.message);
		assertEquals(0, sectionFailures());
		assertFalse(manager.credentialIsPin());
		assertTrue(vm.sectionOpen());
		char[] letters = "12ab".toCharArray();
		try {
			manager.changeCredential("section-pass".toCharArray(),
					EthViewModel.CREDENTIAL_PIN, letters);
			throw new AssertionError("letters in a PIN");
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.INVALID_CREDENTIAL,
					e.reason());
		}
		assertTrue(Arrays.equals(new char[4], letters));
		assertFalse(manager.credentialIsPin());
	}

	@Test
	public void aLockDuringTheChangeWipesBothValues() throws Exception {
		open("section-pass");
		List<Runnable> queued = new ArrayList<>();
		EthViewModel slow = new EthViewModel(rig.app, manager, rig.store,
				rig.vault.manager, queued::add);
		char[] current = "section-pass".toCharArray();
		char[] next = "2468".toCharArray();
		slow.changeSection(current, true, next);
		assertEquals(1, queued.size());
		assertEquals('s', current[0]);
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
		assertTrue(Arrays.equals(new char[current.length], current));
		assertTrue(Arrays.equals(new char[next.length], next));
		queued.get(0).run();
		idle();
		EthViewModel.SectionChange r = taken(slow.getSectionChanged());
		assertNotNull(r);
		assertEquals(EthViewModel.SectionChange.RELOCKED, r.outcome);
		for (int i = 1; i < queued.size(); i++) queued.get(i).run();
		idle();
		assertFalse(slow.sectionOpen());
		rig.vault.unlocked = true;
		assertEquals(0, sectionFailures());
		assertFalse(manager.credentialIsPin());
		assertTrue(manager.unlockSection("section-pass".toCharArray()));
		slow.onCleared();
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

	@Test
	public void hidingATokenAsksFirstOnlyWhenSomethingDependsOnIt() {
		WalletBalanceCache.Asset dai = WalletBalanceCache.Asset.DAI;
		java.util.Set<WalletBalanceCache.Asset> none =
				java.util.EnumSet.noneOf(WalletBalanceCache.Asset.class);
		assertFalse(EthViewModel.askBeforeHiding(
				new EthWalletManager.TokenState(dai, true, false, false), none));
		assertTrue(EthViewModel.askBeforeHiding(
				new EthWalletManager.TokenState(dai, true, true, false), none));
		assertTrue(EthViewModel.askBeforeHiding(
				new EthWalletManager.TokenState(dai, true, false, true), none));
		assertTrue(EthViewModel.askBeforeHiding(
				new EthWalletManager.TokenState(dai, true, false, false),
				java.util.EnumSet.of(dai)));
		assertFalse(EthViewModel.askBeforeHiding(
				new EthWalletManager.TokenState(dai, true, false, false),
				java.util.EnumSet.of(WalletBalanceCache.Asset.USDT)));
		assertFalse(EthViewModel.askBeforeHiding(
				new EthWalletManager.TokenState(dai, false, true, true),
				java.util.EnumSet.of(dai)));
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH, dai,
				WalletBalanceCache.Asset.USDT,
				WalletBalanceCache.Asset.USDC), EthViewModel.allAssets());
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.USDT,
				WalletBalanceCache.Asset.USDC), EthViewModel.onScreen(
				java.util.EnumSet.of(dai, WalletBalanceCache.Asset.ETH)));
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.USDT), EthViewModel.onScreen(
				java.util.EnumSet.of(dai, WalletBalanceCache.Asset.USDC)));
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH, dai,
				WalletBalanceCache.Asset.USDC),
				EthViewModel.inOrder(Arrays.asList(
						WalletBalanceCache.Asset.USDC, dai,
						WalletBalanceCache.Asset.ETH)));
	}

	@Test
	public void aHiddenTokenLeavesTheScreenAndTheListIsGoneWhenLocked()
			throws Exception {
		open("section-pass");
		vm.createNew("Main", "wallet-pass".toCharArray());
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		vm.open(c.walletId, "wallet-pass".toCharArray());
		idle();
		assertEquals(EthViewModel.allAssets(), vm.getShownAssets().getValue());
		vm.loadTokens(c.walletId);
		idle();
		EthViewModel.TokenList list = taken(vm.getTokens());
		assertNotNull(list);
		assertEquals(c.walletId, list.walletId);
		assertEquals(3, list.rows.size());
		assertEquals(WalletBalanceCache.Asset.USDC, list.rows.get(2).asset);
		for (EthViewModel.TokenRow r : list.rows) {
			assertTrue(r.shown);
			assertFalse(r.askBeforeHiding);
			assertTrue(r.asset != WalletBalanceCache.Asset.ETH);
		}
		vm.setTokenShown(c.walletId, WalletBalanceCache.Asset.DAI, false);
		idle();
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.USDT,
				WalletBalanceCache.Asset.USDC),
				vm.getShownAssets().getValue());
		List<EthViewModel.WalletItem> items = vm.getWallets().getValue();
		assertNotNull(items);
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.USDT,
				WalletBalanceCache.Asset.USDC), items.get(0).shown);
		vm.loadTokens(c.walletId);
		idle();
		list = taken(vm.getTokens());
		assertNotNull(list);
		for (EthViewModel.TokenRow r : list.rows) {
			assertEquals(r.asset != WalletBalanceCache.Asset.DAI, r.shown);
		}
		vm.setTokenShown(c.walletId, WalletBalanceCache.Asset.ETH, false);
		idle();
		assertEquals(Integer.valueOf(R.string.eth_error_input),
				taken(vm.getError()));
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.USDT,
				WalletBalanceCache.Asset.USDC),
				vm.getShownAssets().getValue());

		vm.lockSection();
		idle();
		assertNull(vm.getShownAssets().getValue());
		assertNull(vm.getTokens().getValue());
		vm.loadTokens(c.walletId);
		idle();
		assertNull(taken(vm.getTokens()));
		vm.unlockSection("section-pass".toCharArray());
		idle();
		vm.open(c.walletId, "wallet-pass".toCharArray());
		idle();
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.USDT,
				WalletBalanceCache.Asset.USDC),
				vm.getShownAssets().getValue());
		assertEquals(java.util.EnumSet.of(WalletBalanceCache.Asset.DAI),
				new EthSettings(rig.store).hiddenTokens(c.walletId));
	}

	@Test
	public void aHiddenTokenWhoseBalanceCannotBeReadStillWarnsOnDelete()
			throws Exception {
		open("section-pass");
		vm.createNew("Main", "wallet-pass".toCharArray());
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		vm.open(c.walletId, "wallet-pass".toCharArray());
		idle();
		vm.setTokenShown(c.walletId, WalletBalanceCache.Asset.DAI, false);
		idle();
		JSONObject root = new JSONObject(rig.store.readSettings());
		root.getJSONObject(EthSettings.SECTION).put("_nodes", "blocked");
		rig.store.writeSettings(root.toString());
		vm.prepareDelete(c.walletId);
		idle();
		EthViewModel.DeleteCheck check = taken(vm.getDeleteCheck());
		assertNotNull(check);
		assertTrue(check.hiddenUnknown);
		assertFalse(check.holdsFunds);
		String body = EthWalletDetailFragment.deleteBody(rig.app, check);
		assertTrue(body.contains(rig.app.getString(
				R.string.eth_delete_hidden_unknown)));
		assertFalse(body.contains(rig.app.getString(R.string.eth_delete_funds)));
		String plain = EthWalletDetailFragment.deleteBody(rig.app,
				new EthViewModel.DeleteCheck(c.walletId, true, false, false));
		assertFalse(plain.contains(rig.app.getString(
				R.string.eth_delete_hidden_unknown)));
		assertTrue(plain.contains(rig.app.getString(R.string.eth_delete_funds)));
	}

	@Test
	public void aFailedSwitchGoesBackToItsStoredPosition() throws Exception {
		open("section-pass");
		vm.createNew("Main", "wallet-pass".toCharArray());
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		vm.open(c.walletId, "wallet-pass".toCharArray());
		idle();
		vm.setTokenShown(c.walletId, WalletBalanceCache.Asset.DAI, false);
		idle();
		assertNull(taken(vm.getTokenRestore()));
		vm.setTokenShown(c.walletId, WalletBalanceCache.Asset.ETH, false);
		idle();
		EthViewModel.TokenRestore r = taken(vm.getTokenRestore());
		assertNotNull(r);
		assertEquals(c.walletId, r.walletId);
		assertEquals(WalletBalanceCache.Asset.ETH, r.asset);
		assertTrue(r.shown);
		assertEquals(Integer.valueOf(R.string.eth_error_input),
				taken(vm.getError()));

		vm.lockSection();
		idle();
		vm.setTokenShown(c.walletId, WalletBalanceCache.Asset.USDT, false);
		idle();
		r = taken(vm.getTokenRestore());
		assertNotNull(r);
		assertEquals(WalletBalanceCache.Asset.USDT, r.asset);
		assertTrue(r.shown);
		assertNotNull(taken(vm.getError()));
		vm.setTokenShown(c.walletId, WalletBalanceCache.Asset.DAI, true);
		idle();
		r = taken(vm.getTokenRestore());
		assertNotNull(r);
		assertFalse(r.shown);

		CheckBox toggle = new CheckBox(rig.app);
		toggle.setChecked(true);
		boolean[] quiet = {false};
		boolean[] shownHere = {true};
		int[] fired = {0};
		toggle.setOnCheckedChangeListener((b, on) -> {
			if (!quiet[0]) fired[0]++;
		});
		Consumer<Boolean> restore = EthWalletDetailFragment.restorer(toggle,
				quiet, shownHere);
		restore.accept(false);
		assertFalse(toggle.isChecked());
		assertFalse(shownHere[0]);
		assertFalse(quiet[0]);
		restore.accept(true);
		assertTrue(toggle.isChecked());
		assertEquals(0, fired[0]);
		toggle.setChecked(false);
		assertEquals(1, fired[0]);
	}

	private String lastRead(long readAt) throws Exception {
		open("section-pass");
		vm.createNew("Main", "wallet-pass".toCharArray());
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		java.util.Map<WalletBalanceCache.Asset,
				com.professor.zerion.android.vault.wallet.eth.EthHistory.Reading>
				read = new java.util.EnumMap<>(WalletBalanceCache.Asset.class);
		java.math.BigInteger block = java.math.BigInteger.valueOf(100);
		read.put(WalletBalanceCache.Asset.ETH,
				new com.professor.zerion.android.vault.wallet.eth.EthHistory
						.Reading(block, java.math.BigInteger.TEN.pow(18)
						.multiply(java.math.BigInteger.valueOf(2)), readAt));
		read.put(WalletBalanceCache.Asset.DAI,
				new com.professor.zerion.android.vault.wallet.eth.EthHistory
						.Reading(block, java.math.BigInteger.TEN.pow(18)
						.multiply(java.math.BigInteger.valueOf(5)), readAt));
		read.put(WalletBalanceCache.Asset.USDT,
				new com.professor.zerion.android.vault.wallet.eth.EthHistory
						.Reading(block, java.math.BigInteger.valueOf(3_000_000),
						readAt));
		assertTrue(com.professor.zerion.android.vault.wallet.eth.EthUiProbe
				.storeLastRead(rig.store, c.walletId, read));
		return c.walletId;
	}

	@Test
	public void theWalletScreenShowsTheLastReadAtOnceAndSaysSinceWhen()
			throws Exception {
		long now = System.currentTimeMillis();
		long readAt = now - 7 * 60_000L;
		String id = lastRead(readAt);
		new EthSettings(rig.store).saveRates(EthPrice.Rates.parse(
				"ETH:USD:3000;DAI:USD:1;USDT:USD:1"), now - 5 * 3_600_000L);
		vm.lockSection();
		idle();
		vm.unlockSection("section-pass".toCharArray());
		idle();
		assertNull(vm.getBalances().getValue());
		vm.open(id, "wallet-pass".toCharArray());
		idle();
		com.professor.zerion.android.vault.wallet.eth.EthBalances b =
				vm.getBalances().getValue();
		assertNotNull(b);
		java.math.BigInteger twoEth = java.math.BigInteger.TEN.pow(18)
				.multiply(java.math.BigInteger.valueOf(2));
		assertEquals(twoEth, b.get(WalletBalanceCache.Asset.ETH));
		assertEquals(java.math.BigInteger.valueOf(3_000_000),
				b.get(WalletBalanceCache.Asset.USDT));
		for (WalletBalanceCache.Asset a : EthViewModel.allAssets()) {
			if (a == WalletBalanceCache.Asset.USDC) {
				assertNull(b.get(a));
				continue;
			}
			assertNotNull(b.get(a));
			assertFalse(b.isConfirmed(a));
		}
		assertEquals(readAt, b.at);
		assertTrue(EthWalletDetailFragment.lastKnown(b));
		String seen = rig.app.getResources().getQuantityString(
				R.plurals.vh_seen_minutes, 7, 7);
		assertEquals(rig.app.getString(R.string.eth_wux_last_known_updating,
				seen), EthWalletDetailFragment.statusText(rig.app, b, true,
				true, now));
		assertEquals(rig.app.getString(R.string.eth_wux_last_known_idle, seen),
				EthWalletDetailFragment.statusText(rig.app, b, true, false,
						now));
		com.professor.zerion.android.vault.wallet.eth.EthBalances spendable =
				EthWalletDetailFragment.spendable(b);
		assertNotNull(spendable);
		assertTrue(spendable.isEmpty());

		EthViewModel.Fiat f = vm.getFiat().getValue();
		assertNotNull(f);
		assertNull(f.rates);
		assertNotNull(f.lastKnown);
		assertNull(f.ratesFor(true));
		assertTrue(EthText.fiatLine(f.ratesFor(false),
				WalletBalanceCache.Asset.ETH, twoEth, f.currency)
				.contains("6,000"));
		assertFalse(EthText.fiatLine(f.ratesFor(true),
				WalletBalanceCache.Asset.ETH, twoEth, f.currency)
				.contains("6,000"));

		List<com.professor.zerion.android.vault.wallet.eth.EthWallet.HistoryRow>
				rows = vm.getHistory().getValue();
		assertNotNull(rows);
		int looking = 0;
		for (com.professor.zerion.android.vault.wallet.eth.EthWallet.HistoryRow
				r : rows) {
			assertTrue(r.provisional);
			assertEquals(R.string.eth_wux_received_looking_up,
					EthText.stateLabel(r));
			if (r.asset == WalletBalanceCache.Asset.ETH) {
				assertEquals(twoEth, r.amount);
				looking++;
			}
		}
		assertEquals(1, looking);
		assertEquals(3, rows.size());

		new EthSettings(rig.store).saveRates(EthPrice.Rates.parse(
				"ETH:USD:3000;DAI:USD:1;USDT:USD:1"),
				now - EthWalletManager.RATES_LAST_KNOWN_MS - 60_000L);
		vm.showCached(id);
		idle();
		f = vm.getFiat().getValue();
		assertNotNull(f);
		assertNull(f.rates);
		assertNull(f.lastKnown);
		assertNull(f.ratesFor(false));
		assertFalse(EthText.fiatLine(f.ratesFor(false),
				WalletBalanceCache.Asset.ETH, twoEth, f.currency)
				.contains("6,000"));
		new EthSettings(rig.store).saveRates(EthPrice.Rates.parse(
				"ETH:USD:3000;DAI:USD:1;USDT:USD:1"), now);
		vm.showCached(id);
		idle();
		f = vm.getFiat().getValue();
		assertNotNull(f);
		assertNotNull(f.rates);
		assertNotNull(f.ratesFor(true));
		assertNotNull(f.ratesFor(false));
		assertTrue(EthText.fiatLine(f.ratesFor(false),
				WalletBalanceCache.Asset.ETH, twoEth, f.currency)
				.contains("6,000"));

		java.util.Map<WalletBalanceCache.Asset, Long> times =
				new java.util.EnumMap<>(WalletBalanceCache.Asset.class);
		times.put(WalletBalanceCache.Asset.ETH, now - 60_000L);
		times.put(WalletBalanceCache.Asset.DAI, now - 9 * 60_000L);
		times.put(WalletBalanceCache.Asset.USDT, now - 3 * 60_000L);
		com.professor.zerion.android.vault.wallet.eth.EthBalances mixed =
				new com.professor.zerion.android.vault.wallet.eth.EthBalances(
						b.amounts(), b.amounts().keySet(), b.block,
						now - 60_000L, times);
		assertEquals(rig.app.getString(R.string.eth_wux_last_known_idle,
				rig.app.getResources().getQuantityString(
						R.plurals.vh_seen_minutes, 9, 9)),
				EthWalletDetailFragment.statusText(rig.app, mixed, true,
						false, now));

		vm.lockSection();
		idle();
		assertNull(vm.getBalances().getValue());
		assertNull(vm.getHistory().getValue());
		assertNull(vm.getFiat().getValue());
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
	}

	@Test
	public void aHiddenTokenIsNotInTheLastKnownViewOfTheScreen()
			throws Exception {
		String id = lastRead(System.currentTimeMillis() - 60_000L);
		vm.open(id, "wallet-pass".toCharArray());
		idle();
		vm.setTokenShown(id, WalletBalanceCache.Asset.DAI, false);
		idle();
		vm.lockSection();
		idle();
		vm.unlockSection("section-pass".toCharArray());
		idle();
		vm.open(id, "wallet-pass".toCharArray());
		idle();
		com.professor.zerion.android.vault.wallet.eth.EthBalances b =
				vm.getBalances().getValue();
		assertNotNull(b);
		assertNull(b.get(WalletBalanceCache.Asset.DAI));
		assertNotNull(b.get(WalletBalanceCache.Asset.USDT));
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.USDT,
				WalletBalanceCache.Asset.USDC),
				vm.getShownAssets().getValue());
		for (com.professor.zerion.android.vault.wallet.eth.EthWallet.HistoryRow
				r : vm.getHistory().getValue()) {
			assertTrue(r.asset != WalletBalanceCache.Asset.DAI);
		}
	}

	@Test
	public void aWalletNeverReadSaysSoInsteadOfShowingZero() throws Exception {
		open("section-pass");
		vm.createNew("Main", "wallet-pass".toCharArray());
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		vm.open(c.walletId, "wallet-pass".toCharArray());
		idle();
		com.professor.zerion.android.vault.wallet.eth.EthBalances b =
				vm.getBalances().getValue();
		assertNotNull(b);
		assertTrue(b.isEmpty());
		assertNull(b.get(WalletBalanceCache.Asset.ETH));
		assertFalse(EthWalletDetailFragment.lastKnown(b));
		long now = System.currentTimeMillis();
		assertEquals(rig.app.getString(R.string.eth_wux_not_read_updating),
				EthWalletDetailFragment.statusText(rig.app, b, true, true,
						now));
		assertEquals(rig.app.getString(R.string.eth_balance_unknown),
				EthWalletDetailFragment.statusText(rig.app, b, true, false,
						now));
		assertEquals(rig.app.getString(R.string.eth_wux_not_read_updating),
				EthWalletDetailFragment.statusText(rig.app, null, true, true,
						now));
		assertTrue(vm.getHistory().getValue().isEmpty());
	}

	private com.professor.zerion.android.vault.wallet.eth.EthUiProbe.Polls
			polls;
	private com.professor.zerion.android.vault.wallet.eth.EthUiProbe.Net net;
	private final java.util.concurrent.atomic.AtomicLong wall =
			new java.util.concurrent.atomic.AtomicLong(1_765_800_000_000L);

	private void probed() {
		polls = new com.professor.zerion.android.vault.wallet.eth.EthUiProbe
				.Polls();
		net = new com.professor.zerion.android.vault.wallet.eth.EthUiProbe
				.Net();
		manager = com.professor.zerion.android.vault.wallet.eth.EthUiProbe
				.manager(rig.vault.manager, rig.store, net, polls, wall::get);
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				Runnable::run);
	}

	private String created(String name) {
		vm.createNew(name, null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		return c.walletId;
	}

	private static com.professor.zerion.android.vault.wallet.eth.EthBalances
			holding(long wei) {
		java.util.Map<WalletBalanceCache.Asset, java.math.BigInteger> m =
				new java.util.EnumMap<>(WalletBalanceCache.Asset.class);
		m.put(WalletBalanceCache.Asset.ETH,
				java.math.BigInteger.valueOf(wei));
		return com.professor.zerion.android.vault.wallet.eth.EthUiProbe
				.balances(m);
	}

	@Test
	public void theScreenShowsWhatIsStoredAndRefreshesWhenItStarts()
			throws Exception {
		probed();
		open("section-pass");
		String id = created("Main");
		vm.open(id, null);
		idle();
		int asked = net.requests();
		vm.screenStarted("another-wallet");
		idle();
		assertEquals(0, polls.size());
		vm.screenStarted(id);
		idle();
		assertEquals(1, polls.size());
		assertEquals(0L, polls.delay(0));
		assertEquals(asked, net.requests());
		assertNotNull(vm.getBalances().getValue());
		assertTrue(vm.getBalances().getValue().isEmpty());
		net.balance(java.math.BigInteger.valueOf(4_000));
		polls.run(0);
		idle();
		assertTrue(net.requests() > asked);
		com.professor.zerion.android.vault.wallet.eth.EthBalances b =
				vm.getBalances().getValue();
		assertNotNull(b);
		assertTrue(b.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertEquals(java.math.BigInteger.valueOf(4_000),
				b.get(WalletBalanceCache.Asset.ETH));
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
		assertEquals(2, polls.size());
		assertEquals(EthWalletManager.POLL_BASE_MS
				+ EthWalletManager.POLL_JITTER_MS / 2, polls.delay(1));
	}

	@Test
	public void comingBackRefreshesOnlyWhenTheLastReadIsOlderThanTheLimit()
			throws Exception {
		probed();
		open("section-pass");
		String id = created("Main");
		vm.open(id, null);
		idle();
		vm.screenStarted(id);
		idle();
		polls.run(0);
		idle();
		assertEquals(2, polls.size());
		vm.screenFocused(id, true);
		idle();
		assertEquals(2, polls.size());
		wall.addAndGet(EthWalletManager.REFRESH_FRESH_MS - 1);
		vm.screenFocused(id, true);
		idle();
		assertEquals(2, polls.size());
		wall.addAndGet(1);
		vm.screenFocused(id, false);
		vm.screenFocused("another-wallet", true);
		idle();
		assertEquals(2, polls.size());
		int asked = net.requests();
		net.balance(java.math.BigInteger.valueOf(9_000));
		vm.screenFocused(id, true);
		idle();
		assertEquals(3, polls.size());
		assertEquals(0L, polls.delay(2));
		assertTrue(polls.cancelled(1));
		assertEquals(asked, net.requests());
		polls.run(2);
		idle();
		assertEquals(java.math.BigInteger.valueOf(9_000), vm.getBalances()
				.getValue().get(WalletBalanceCache.Asset.ETH));
		vm.screenFocused(id, true);
		idle();
		assertEquals(4, polls.size());
		vm.lockSection();
		idle();
		int afterLock = polls.size();
		wall.addAndGet(EthWalletManager.REFRESH_FRESH_MS * 2);
		vm.screenFocused(id, true);
		vm.screenStarted(id);
		idle();
		assertEquals(afterLock, polls.size());
	}

	@Test
	public void aLatePublishOrUpdatingFlagIsDropped() throws Exception {
		probed();
		open("section-pass");
		String first = created("Main");
		String second = created("Second");
		vm.open(first, null);
		idle();
		com.professor.zerion.android.vault.wallet.eth.EthBalances one =
				holding(1);
		com.professor.zerion.android.vault.wallet.eth.EthBalances two =
				holding(2);
		com.professor.zerion.android.vault.wallet.eth.EthBalances three =
				holding(3);
		EthWalletManager.Listener live = vm.newPollListener(first);
		live.onRefreshing(first, true);
		live.onPolled(first, one);
		idle();
		assertEquals(Boolean.TRUE, vm.getUpdating().getValue());
		assertEquals(one, vm.getBalances().getValue());
		live.onPolled(second, two);
		live.onRefreshing(second, false);
		idle();
		assertEquals(Boolean.TRUE, vm.getUpdating().getValue());
		assertEquals(one, vm.getBalances().getValue());

		vm.stopPolling();
		idle();
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
		live.onRefreshing(first, true);
		live.onPolled(first, two);
		idle();
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
		assertEquals(one, vm.getBalances().getValue());

		EthWalletManager.Listener older = vm.newPollListener(first);
		EthWalletManager.Listener newer = vm.newPollListener(first);
		older.onPolled(first, two);
		older.onRefreshing(first, true);
		idle();
		assertEquals(one, vm.getBalances().getValue());
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
		newer.onPolled(first, three);
		idle();
		assertEquals(three, vm.getBalances().getValue());

		vm.open(second, null);
		idle();
		assertEquals(second, vm.openWalletId());
		com.professor.zerion.android.vault.wallet.eth.EthBalances shown =
				vm.getBalances().getValue();
		newer.onPolled(first, two);
		newer.onRefreshing(first, true);
		idle();
		assertEquals(shown, vm.getBalances().getValue());
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());

		EthWalletManager.Listener other = vm.newPollListener(second);
		other.onRefreshing(second, true);
		other.onPolled(second, two);
		idle();
		assertEquals(Boolean.TRUE, vm.getUpdating().getValue());
		assertEquals(two, vm.getBalances().getValue());
		vm.lockSection();
		idle();
		assertNull(vm.getBalances().getValue());
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
		other.onPolled(second, three);
		other.onRefreshing(second, true);
		idle();
		assertNull(vm.getBalances().getValue());
		assertNull(vm.getHistory().getValue());
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
		vm.unlockSection("section-pass".toCharArray());
		idle();
		vm.open(second, null);
		idle();
		shown = vm.getBalances().getValue();
		other.onPolled(second, three);
		other.onRefreshing(second, true);
		idle();
		assertEquals(shown, vm.getBalances().getValue());
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
	}

	@Test
	public void lastKnownAmountsAreNotOfferedInTheSendFormOrTheSwapForm() {
		java.util.Map<WalletBalanceCache.Asset, java.math.BigInteger> held =
				new java.util.EnumMap<>(WalletBalanceCache.Asset.class);
		java.math.BigInteger twoEth = java.math.BigInteger.TEN.pow(18)
				.multiply(java.math.BigInteger.valueOf(2));
		held.put(WalletBalanceCache.Asset.ETH, twoEth);
		held.put(WalletBalanceCache.Asset.DAI,
				java.math.BigInteger.TEN.pow(18));
		com.professor.zerion.android.vault.wallet.eth.EthBalances confirmed =
				new com.professor.zerion.android.vault.wallet.eth.EthBalances(
						held, java.util.Collections.emptySet(),
						java.math.BigInteger.TEN, 1L);
		com.professor.zerion.android.vault.wallet.eth.EthBalances last =
				confirmed.asUnconfirmed();
		com.professor.zerion.android.vault.wallet.eth.EthBalances carried =
				new com.professor.zerion.android.vault.wallet.eth.EthBalances(
						held, java.util.EnumSet.of(WalletBalanceCache.Asset.DAI),
						java.math.BigInteger.TEN, 1L);
		String unknown = rig.app.getString(R.string.eth_amount_unknown,
				WalletBalanceCache.Asset.ETH.symbol);
		String known = rig.app.getString(R.string.eth_send_available,
				EthText.amount(WalletBalanceCache.Asset.ETH, twoEth));
		assertEquals(known, EthWalletDetailFragment.availableText(rig.app,
				WalletBalanceCache.Asset.ETH, confirmed));
		assertEquals(unknown, EthWalletDetailFragment.availableText(rig.app,
				WalletBalanceCache.Asset.ETH, last));
		assertEquals(unknown, EthWalletDetailFragment.availableText(rig.app,
				WalletBalanceCache.Asset.ETH, null));
		assertEquals(known, EthWalletDetailFragment.availableText(rig.app,
				WalletBalanceCache.Asset.ETH, carried));
		assertEquals(rig.app.getString(R.string.eth_amount_unknown,
				WalletBalanceCache.Asset.DAI.symbol),
				EthWalletDetailFragment.availableText(rig.app,
						WalletBalanceCache.Asset.DAI, carried));

		androidx.fragment.app.FragmentActivity a =
				org.robolectric.Robolectric.buildActivity(
						androidx.fragment.app.FragmentActivity.class).setup()
						.get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		assertEquals(swapAvailable(a, null, false),
				swapAvailable(a, last, true));
		assertEquals(swapAvailable(a, confirmed, false),
				swapAvailable(a, confirmed, true));
		assertFalse(swapAvailable(a, last, true).equals(
				swapAvailable(a, confirmed, true)));
		assertTrue(swapAvailable(a, confirmed, true).contains(
				EthText.amount(WalletBalanceCache.Asset.ETH, twoEth)));
	}

	private static String swapAvailable(androidx.fragment.app.FragmentActivity a,
			@javax.annotation.Nullable
			com.professor.zerion.android.vault.wallet.eth.EthBalances balances,
			boolean throughTheScreen) {
		List<WalletBalanceCache.Asset> shown = Arrays.asList(
				WalletBalanceCache.Asset.ETH, WalletBalanceCache.Asset.DAI);
		List<EthViewModel.WalletItem> wallets = java.util.Collections
				.singletonList(new EthViewModel.WalletItem("w1", "Own", false,
						shown));
		EthSwapScreens.FormHost host = new EthSwapScreens.FormHost() {
			@Override
			public void quote(
					com.professor.zerion.android.vault.wallet.swap
							.ThorSwapService.Request request) {
			}

			@Override
			public void scan(
					com.professor.zerion.android.vault.wallet.swap.SwapChain
							chain) {
			}

			@Override
			public void track(android.app.Dialog dialog) {
			}

			@Override
			public void caseChecked(
					com.professor.zerion.android.vault.wallet.swap.SwapChain
							chain, String entered) {
			}

			@Override
			public long checkWallet(String walletId, char[] password) {
				return EthSwapScreens.NO_REQUEST;
			}

			@Override
			public void dropChecked(com.professor.zerion.android.vault.wallet
					.swap.ThorSwapService.CheckedWallet wallet) {
			}
		};
		VaultSecureScreen screen = (throughTheScreen
				? EthWalletDetailFragment.swapForm(a, "w1", () -> wallets,
				ArrayList::new, () -> {
				}, shown, balances, host)
				: EthSwapScreens.openForm(a, "w1", () -> wallets,
				ArrayList::new, () -> {
				}, shown, balances, host)).screen;
		screen.dialog.show();
		idle();
		String text = ((android.widget.TextView) screen.root.findViewById(
				R.id.amt_available)).getText().toString();
		screen.dialog.dismiss();
		idle();
		return text;
	}
}
