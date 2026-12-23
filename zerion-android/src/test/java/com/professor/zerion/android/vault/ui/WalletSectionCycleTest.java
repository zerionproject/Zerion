package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.util.Base64;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.List;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.ui.VaultViewModelRig.settle;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletSectionCycleTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";

	private static byte[] pbkdf2(String pw, byte[] salt, int iter, int len)
			throws Exception {
		return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
				.generateSecret(new PBEKeySpec(pw.toCharArray(), salt, iter,
						len * 8)).getEncoded();
	}

	private static void advance(long ms) {
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
	}

	@Test
	public void moneroSetupStoresItsOwnRecordAndLeavesBitcoinAlone()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.beginMoneroAccess();
		settle();
		assertEquals("setup", vm.getMoneroAuthState().getValue());
		assertFalse(vm.moneroSessionValid());

		vm.setupMoneroAuth("PIN", "4711".toCharArray());
		settle();
		JSONObject o = rig.settings();
		assertEquals("PIN", o.getString("xmrAuthType"));
		assertEquals(120_000, o.getInt("xmrAuthIter"));
		byte[] salt = Base64.decode(o.getString("xmrAuthSalt"),
				Base64.NO_WRAP);
		byte[] hash = Base64.decode(o.getString("xmrAuthHash"),
				Base64.NO_WRAP);
		assertEquals(16, salt.length);
		assertArrayEquals(pbkdf2("4711", salt, 120_000, 32), hash);
		assertFalse(o.has("authHash"));
		assertFalse(o.has("authType"));
		assertEquals(Boolean.TRUE, vm.getMoneroGateGranted().getValue());
		assertTrue(vm.moneroSessionValid());
		assertTrue(vm.isMoneroAuthPin());
		assertTrue(vm.sectionUsesPin(WalletCoin.XMR));
		assertFalse(vm.walletSessionValid());

		vm.beginWalletAccess();
		settle();
		assertEquals("the Bitcoin section offers the Monero credential",
				"adopt", vm.getWalletAuthState().getValue());

		vm.clearMoneroGate();
		vm.beginMoneroAccess();
		settle();
		assertEquals(Boolean.TRUE, vm.getMoneroGateGranted().getValue());
	}

	@Test
	public void anUpgradedUserOpensMoneroWithTheBitcoinCredential()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		rig.store.createWallet(WalletCoin.XMR, "Savings", WORDS.toCharArray(),
				"own-pass".toCharArray());
		rig.unlockWalletSection(rig.newModel(), "bitcoin-pass");
		VaultViewModel vm = rig.newModel();
		vm.beginMoneroAccess();
		settle();
		assertEquals("adopt", vm.getMoneroAuthState().getValue());
		assertFalse(vm.sectionUsesPin(WalletCoin.XMR));

		vm.setupMoneroAuth("PIN", "0000".toCharArray());
		settle();
		assertRefused(vm, WalletCoin.XMR, VaultViewModel.REFUSED_EXISTS);
		assertNull("anyone with the vault open cannot set it up",
				vm.getMoneroGateGranted().getValue());
		assertFalse(rig.settings().has("xmrAuthHash"));
		assertFalse(vm.moneroSessionValid());

		vm.clearMoneroGate();
		char[] wrong = "guess".toCharArray();
		vm.adoptMoneroAuth(wrong);
		settle();
		assertEquals(Boolean.FALSE, vm.getMoneroGateGranted().getValue());
		assertEquals(1, rig.settings().getInt("authFailures"));
		assertFalse(rig.settings().has("xmrAuthHash"));
		assertFalse(vm.moneroSessionValid());
		for (char c : wrong) assertEquals('\0', c);

		vm.clearMoneroGate();
		vm.adoptMoneroAuth("bitcoin-pass".toCharArray());
		settle();
		assertEquals(Boolean.TRUE, vm.getMoneroGateGranted().getValue());
		assertTrue(vm.moneroSessionValid());
		assertFalse(vm.walletSessionValid());
		JSONObject o = rig.settings();
		assertEquals(o.getString("authType"), o.getString("xmrAuthType"));
		assertEquals(o.getString("authSalt"), o.getString("xmrAuthSalt"));
		assertEquals(o.getString("authHash"), o.getString("xmrAuthHash"));
		assertEquals(o.getInt("authIter"), o.getInt("xmrAuthIter"));
		assertEquals(0, o.getInt("xmrAuthFailures"));
		assertEquals(0, o.getInt("authFailures"));

		vm.resetMoneroSession();
		VaultViewModel next = rig.newModel();
		next.beginMoneroAccess();
		settle();
		assertEquals("verify", next.getMoneroAuthState().getValue());
		next.verifyMoneroAuth("bitcoin-pass".toCharArray());
		settle();
		assertEquals(Boolean.TRUE, next.getMoneroGateGranted().getValue());
	}

	@Test
	public void anAdoptedCredentialCannotBeAdoptedTwice() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "bitcoin-pass");
		rig.unlockMoneroSection(vm, "monero-pass");
		String xmrHash = rig.settings().getString("xmrAuthHash");
		vm.resetMoneroSession();
		VaultViewModel next = rig.newModel();
		next.adoptMoneroAuth("bitcoin-pass".toCharArray());
		settle();
		assertRefused(next, WalletCoin.XMR, VaultViewModel.REFUSED_EXISTS);
		assertNull(next.getMoneroGateGranted().getValue());
		assertFalse(next.moneroSessionValid());
		assertEquals(xmrHash, rig.settings().getString("xmrAuthHash"));
	}

	@Test
	public void theCredentialStoreRefusesToOverwriteOnSetup() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "first-pass");
		com.professor.zerion.android.vault.wallet.btc.WalletCredential c =
				(com.professor.zerion.android.vault.wallet.btc.WalletCredential)
						VaultViewModelRig.field(vm, "walletCredential");
		String hash = rig.settings().getString("authHash");
		try {
			c.setup("PIN", "1234".toCharArray());
			throw new AssertionError("setup replaced a credential");
		} catch (IllegalStateException expected) {
		}
		assertEquals(hash, rig.settings().getString("authHash"));
		assertEquals("PASSWORD", rig.settings().getString("authType"));
		c.replace("PIN", "1234".toCharArray());
		assertEquals("PIN", rig.settings().getString("authType"));
	}

	@Test
	public void aStorageFailureAtSetupReachesTheGate() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		org.mockito.Mockito.doThrow(new RuntimeException("disk"))
				.when(rig.vault.manager).listItems();
		vm.beginMoneroAccess();
		settle();
		assertEquals("error", vm.getMoneroAuthState().getValue());
		char[] pin = "4711".toCharArray();
		vm.setupMoneroAuth("PIN", pin);
		settle();
		assertEquals(rig.app.getString(R.string.uw2_section_storage_failed),
				vm.getSectionAuthError().getValue().getIfNotHandled());
		assertEquals(Boolean.FALSE, vm.getWalletGateBusy().getValue());
		assertFalse(vm.moneroSessionValid());
		for (char c : pin) assertEquals('\0', c);
	}

	@Test
	public void aLockDuringTheCheckLeavesTheSectionClosed() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel first = rig.newModel();
		rig.unlockMoneroSection(first, "monero-pass");
		rig.unlockWalletSection(first, "bitcoin-pass");
		VaultViewModel vm = rig.newModel();
		long gen = rig.vault.lockGeneration;
		org.mockito.Mockito.when(rig.vault.manager.getLockGeneration())
				.thenReturn(gen, gen + 1);
		vm.verifyWalletAuth("bitcoin-pass".toCharArray());
		settle();
		assertNull(vm.getWalletGateGranted().getValue());
		assertRefused(vm, WalletCoin.BTC, VaultViewModel.REFUSED_NOT_OPENED);
		assertFalse(vm.walletSessionValid());

		org.mockito.Mockito.when(rig.vault.manager.getLockGeneration())
				.thenReturn(gen, gen + 1);
		vm.verifyMoneroAuth("monero-pass".toCharArray());
		settle();
		assertNull(vm.getMoneroGateGranted().getValue());
		assertRefused(vm, WalletCoin.XMR, VaultViewModel.REFUSED_NOT_OPENED);
		assertFalse(vm.moneroSessionValid());
		assertFalse(com.professor.zerion.android.vault.wallet.xmr
				.MoneroSectionGuard.valid(true, gen + 1));

		org.mockito.Mockito.when(rig.vault.manager.getLockGeneration())
				.thenAnswer(a -> rig.vault.lockGeneration);
		rig.vault.lockGeneration = gen + 1;
		vm.verifyWalletAuth("bitcoin-pass".toCharArray());
		vm.verifyMoneroAuth("monero-pass".toCharArray());
		settle();
		assertTrue(vm.walletSessionValid());
		assertTrue(vm.moneroSessionValid());
		assertTrue(com.professor.zerion.android.vault.wallet.xmr
				.MoneroSectionGuard.valid(true, gen + 1));
		vm.resetMoneroSession();
		assertFalse(com.professor.zerion.android.vault.wallet.xmr
				.MoneroSectionGuard.valid(true, gen + 1));
	}

	@Test
	public void aLockedVaultDuringTheCheckLeavesTheSectionClosed()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel first = rig.newModel();
		rig.unlockWalletSection(first, "bitcoin-pass");
		VaultViewModel vm = rig.newModel();
		org.mockito.Mockito.when(rig.vault.manager.isUnlocked())
				.thenReturn(true, false);
		vm.verifyWalletAuth("bitcoin-pass".toCharArray());
		settle();
		org.mockito.Mockito.when(rig.vault.manager.isUnlocked())
				.thenAnswer(a -> rig.vault.unlocked);
		assertNull(vm.getWalletGateGranted().getValue());
		assertFalse(vm.walletSessionValid());
	}

	@Test
	public void aResetDuringTheCheckLeavesTheSectionClosed() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel first = rig.newModel();
		rig.unlockMoneroSection(first, "monero-pass");
		VaultViewModel vm = rig.newModel();
		java.util.concurrent.CountDownLatch hold =
				new java.util.concurrent.CountDownLatch(1);
		java.lang.reflect.Field f =
				VaultViewModel.class.getDeclaredField("AUTH_EXECUTOR");
		f.setAccessible(true);
		((java.util.concurrent.Executor) f.get(null)).execute(() -> {
			try {
				hold.await();
			} catch (InterruptedException ignored) {
			}
		});
		vm.verifyMoneroAuth("monero-pass".toCharArray());
		vm.resetMoneroSession();
		hold.countDown();
		settle();
		assertNull(vm.getMoneroGateGranted().getValue());
		assertRefused(vm, WalletCoin.XMR, VaultViewModel.REFUSED_NOT_OPENED);
		assertFalse(vm.moneroSessionValid());
	}

	@Test
	public void aSecondSetupCannotReplaceAnExistingCredential()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.setupMoneroAuth("PASSWORD", "first-pass".toCharArray());
		settle();
		vm.clearMoneroGate();
		String xmrHash = rig.settings().getString("xmrAuthHash");

		vm.setupMoneroAuth("PIN", "1234".toCharArray());
		settle();
		assertRefused(vm, WalletCoin.XMR, VaultViewModel.REFUSED_EXISTS);
		vm.setupWalletAuth("PIN", "1234".toCharArray());
		settle();
		assertRefused(vm, WalletCoin.BTC, VaultViewModel.REFUSED_EXISTS);
		assertNull(vm.getMoneroGateGranted().getValue());
		assertNull(vm.getWalletGateGranted().getValue());
		assertEquals(xmrHash, rig.settings().getString("xmrAuthHash"));
		assertFalse("Bitcoin is not set up for free when Monero has one",
				rig.settings().has("authHash"));
		assertEquals("PASSWORD", rig.settings().getString("xmrAuthType"));
	}

	@Test
	public void setupIsRefusedWhileTheVaultIsLocked() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.vault.unlocked = false;
		vm.setupMoneroAuth("PIN", "4711".toCharArray());
		settle();
		assertRefused(vm, WalletCoin.XMR, VaultViewModel.REFUSED_LOCKED);
		vm.setupWalletAuth("PIN", "4711".toCharArray());
		settle();
		assertRefused(vm, WalletCoin.BTC, VaultViewModel.REFUSED_LOCKED);
		assertNull(vm.getMoneroGateGranted().getValue());
		assertNull(vm.getWalletGateGranted().getValue());
		rig.vault.unlocked = true;
		assertFalse(rig.settings().has("xmrAuthHash"));
		assertFalse(rig.settings().has("authHash"));
		rig.vault.unlocked = false;
		assertFalse(vm.moneroSessionValid());
		assertFalse(vm.walletSessionValid());
	}

	@Test
	public void moneroVerifyCountsFailuresThrottlesAndRelocks()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockMoneroSection(vm, "right");
		for (int i = 0; i < 2; i++) {
			vm.verifyMoneroAuth("wrong".toCharArray());
			settle();
			assertEquals(Boolean.FALSE, vm.getMoneroGateGranted().getValue());
			assertNull(vm.getWalletError().getValue());
		}
		assertEquals(2, rig.settings().getInt("xmrAuthFailures"));
		assertTrue("two failures keep an open section",
				vm.moneroSessionValid());
		vm.verifyMoneroAuth("wrong".toCharArray());
		settle();
		assertEquals(3, rig.settings().getInt("xmrAuthFailures"));
		assertFalse("the third failure relocks", vm.moneroSessionValid());
		assertTrue(vm.sectionThrottled(WalletCoin.XMR));
		assertFalse("Bitcoin failures are counted apart",
				rig.settings().has("authFailures"));

		vm.verifyMoneroAuth("right".toCharArray());
		settle();
		assertEquals("a throttled check refuses even the right credential",
				Boolean.FALSE, vm.getMoneroGateGranted().getValue());
		assertEquals(3, rig.settings().getInt("xmrAuthFailures"));
		assertEquals(rig.app.getString(R.string.wallet_auth_too_many),
				vm.getWalletError().getValue().getIfNotHandled());

		advance(1_500);
		vm.verifyMoneroAuth("right".toCharArray());
		settle();
		assertEquals(Boolean.TRUE, vm.getMoneroGateGranted().getValue());
		assertEquals(0, rig.settings().getInt("xmrAuthFailures"));
		assertTrue(vm.moneroSessionValid());
	}

	@Test
	public void moneroFailuresSurviveANewModel() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		VaultViewModelRig rig = new VaultViewModelRig(vault);
		VaultViewModel first = rig.newModel();
		rig.unlockMoneroSection(first, "right");
		first.verifyMoneroAuth("wrong".toCharArray());
		first.verifyMoneroAuth("wrong".toCharArray());
		first.verifyMoneroAuth("wrong".toCharArray());
		settle();
		assertEquals(3, rig.settings().getInt("xmrAuthFailures"));
		VaultViewModel second = rig.newModel();
		second.verifyMoneroAuth("right".toCharArray());
		settle();
		assertEquals("restored failures throttle a fresh model",
				Boolean.FALSE, second.getMoneroGateGranted().getValue());
	}

	@Test
	public void theTwoSectionsOpenSeparately() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "bitcoin-pass");
		assertFalse(vm.moneroSessionValid());
		assertFalse(vm.sectionOpen(WalletCoin.XMR));
		assertTrue(vm.sectionOpen(WalletCoin.BTC));
		rig.unlockMoneroSection(vm, "monero-pass");
		assertFalse(rig.settings().getString("authHash")
				.equals(rig.settings().getString("xmrAuthHash")));
		vm.resetMoneroSession();
		VaultViewModel next = rig.newModel();
		next.verifyMoneroAuth("bitcoin-pass".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, next.getMoneroGateGranted().getValue());
		assertFalse(next.moneroSessionValid());
		next.verifyWalletAuth("monero-pass".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, next.getWalletGateGranted().getValue());
		assertFalse(next.walletSessionValid());
	}

	@Test
	public void everyLockPathClosesBothSections() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockMoneroSection(vm, "monero-pass");
		rig.unlockWalletSection(vm, "bitcoin-pass");

		rig.vault.lockGeneration++;
		assertFalse(vm.walletSessionValid());
		assertFalse(vm.moneroSessionValid());
		vm.beginMoneroAccess();
		settle();
		assertEquals("verify", vm.getMoneroAuthState().getValue());
		vm.verifyMoneroAuth("monero-pass".toCharArray());
		vm.verifyWalletAuth("bitcoin-pass".toCharArray());
		settle();
		assertTrue(vm.moneroSessionValid());
		assertTrue(vm.walletSessionValid());

		rig.vault.runLockListeners();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse("a lock listener closes Monero", vm.moneroSessionValid());
		assertFalse(vm.walletSessionValid());

		vm.verifyMoneroAuth("monero-pass".toCharArray());
		vm.verifyWalletAuth("bitcoin-pass".toCharArray());
		settle();
		assertTrue(vm.moneroSessionValid());
		vm.resetMoneroSession();
		assertFalse("leaving the Monero section closes it",
				vm.moneroSessionValid());
		assertTrue("and leaves Bitcoin open", vm.walletSessionValid());

		vm.verifyMoneroAuth("monero-pass".toCharArray());
		settle();
		rig.vault.unlocked = false;
		assertFalse(vm.moneroSessionValid());
		assertFalse(vm.walletSessionValid());
	}

	@Test
	public void changingTheBitcoinCredentialNeedsTheCurrentOne()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "old-pass");
		vm.changeSectionAuth(WalletCoin.BTC, "wrong".toCharArray(), "PIN",
				"2468".toCharArray());
		settle();
		assertEquals(Integer.valueOf(VaultViewModel.CHANGE_DENIED),
				vm.getSectionAuthChanged().getValue().getIfNotHandled());
		assertEquals(1, rig.settings().getInt("authFailures"));
		assertEquals("PASSWORD", rig.settings().getString("authType"));

		vm.changeSectionAuth(WalletCoin.BTC, "old-pass".toCharArray(), "PIN",
				"2468".toCharArray());
		settle();
		assertEquals(Integer.valueOf(VaultViewModel.CHANGE_DONE),
				vm.getSectionAuthChanged().getValue().getIfNotHandled());
		assertEquals("PIN", rig.settings().getString("authType"));
		assertTrue(vm.isWalletAuthPin());
		assertTrue(vm.walletSessionValid());
		assertFalse(rig.settings().has("xmrAuthHash"));

		VaultViewModel next = rig.newModel();
		next.verifyWalletAuth("old-pass".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, next.getWalletGateGranted().getValue());
		next.verifyWalletAuth("2468".toCharArray());
		settle();
		assertEquals(Boolean.TRUE, next.getWalletGateGranted().getValue());
	}

	@Test
	public void changingTheMoneroCredentialSwitchesPinAndPassword()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.setupMoneroAuth("PIN", "1357".toCharArray());
		settle();
		assertTrue(vm.sectionUsesPin(WalletCoin.XMR));
		vm.changeSectionAuth(WalletCoin.XMR, "1357".toCharArray(), "PASSWORD",
				"a longer pass".toCharArray());
		settle();
		assertEquals(Integer.valueOf(VaultViewModel.CHANGE_DONE),
				vm.getSectionAuthChanged().getValue().getIfNotHandled());
		assertFalse(vm.sectionUsesPin(WalletCoin.XMR));
		assertEquals("PASSWORD", rig.settings().getString("xmrAuthType"));
		VaultViewModel next = rig.newModel();
		next.verifyMoneroAuth("1357".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, next.getMoneroGateGranted().getValue());
		next.verifyMoneroAuth("a longer pass".toCharArray());
		settle();
		assertEquals(Boolean.TRUE, next.getMoneroGateGranted().getValue());
	}

	@Test
	public void aChangeNeedsAnOpenSectionAndRelocksOnTheThirdWrongTry()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.setupMoneroAuth("PASSWORD", "right-pass".toCharArray());
		settle();
		vm.resetMoneroSession();
		vm.changeSectionAuth(WalletCoin.XMR, "right-pass".toCharArray(),
				"PIN", "9999".toCharArray());
		settle();
		assertEquals("a closed section cannot be changed",
				Integer.valueOf(VaultViewModel.CHANGE_RELOCKED),
				vm.getSectionAuthChanged().getValue().getIfNotHandled());
		assertEquals("PASSWORD", rig.settings().getString("xmrAuthType"));
		rig.unlockMoneroSection(vm, "right-pass");

		for (int i = 0; i < 3; i++) {
			vm.changeSectionAuth(WalletCoin.XMR, "wrong".toCharArray(), "PIN",
					"9999".toCharArray());
			settle();
			assertEquals(Integer.valueOf(i < 2 ? VaultViewModel.CHANGE_DENIED
							: VaultViewModel.CHANGE_RELOCKED),
					vm.getSectionAuthChanged().getValue().getIfNotHandled());
		}
		assertFalse("the third wrong try closes the section",
				vm.moneroSessionValid());
		assertFalse(vm.sectionOpen(WalletCoin.XMR));
		assertEquals("PASSWORD", rig.settings().getString("xmrAuthType"));
	}

	@Test
	public void theHomeShowsAnAmountOnlyForAnOpenSection() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		String btc = rig.store.createWallet(WalletCoin.BTC, "Daily",
				WORDS.toCharArray(), null);
		String xmr = rig.store.createWallet(WalletCoin.XMR, "Savings",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = new WalletBalanceCache(rig.store,
				() -> rig.vault.unlocked);
		cache.remember(btc, 700L);
		cache.remember(xmr, 2_500_000_000_000L);

		rig.unlockWalletSection(vm, "bitcoin-pass");
		vm.loadHomeWallets(id -> true);
		settle();
		List<VaultHomeWallets.Row> rows = vm.getHomeWallets().getValue();
		assertEquals(VaultHomeWallets.State.SEEN, rows.get(0).state);
		assertEquals(700L, rows.get(0).amount);
		assertEquals(VaultHomeWallets.State.CLOSED, rows.get(1).state);
		assertNull(rows.get(1).walletId);
		assertFalse(rows.get(1).showsAmount());
		assertFalse(rows.get(1).showsFiat());
		vm.noteHomeBalance(VaultViewModel.COIN_XMR, "2.5 XMR");
		assertNull(vm.homeBalanceNow(VaultViewModel.COIN_XMR));
		assertNotNull(cache.read(xmr));

		rig.unlockMoneroSection(vm, "monero-pass");
		vm.loadHomeWallets(id -> true);
		settle();
		rows = vm.getHomeWallets().getValue();
		assertEquals(VaultHomeWallets.State.SEEN, rows.get(1).state);
		assertEquals(2_500_000_000_000L, rows.get(1).amount);

		vm.resetWalletSession();
		vm.loadHomeWallets(id -> true);
		settle();
		rows = vm.getHomeWallets().getValue();
		assertEquals(VaultHomeWallets.State.CLOSED, rows.get(0).state);
		assertFalse(rows.get(0).showsAmount());
		assertEquals(VaultHomeWallets.State.SEEN, rows.get(1).state);

		rig.vault.unlocked = false;
		rig.vault.runLockListeners();
		shadowOf(Looper.getMainLooper()).idle();
		for (VaultHomeWallets.Row r : vm.getHomeWallets().getValue()) {
			assertEquals(VaultHomeWallets.State.CLOSED, r.state);
			assertFalse(r.showsAmount());
		}
	}

	@Test
	public void aLockedRowSaysLockedAndShowsNoNumber() {
		android.content.res.Resources res =
				androidx.test.core.app.ApplicationProvider
						.getApplicationContext().getResources();
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.closed();
		for (VaultHomeWallets.Row r : rows) {
			assertEquals(VaultHomeWallets.State.CLOSED, r.state);
			assertFalse(r.showsAmount());
			assertEquals(res.getString(R.string.uw_home_wallet_locked),
					VaultHomeWallets.lineText(res, r, 0L));
		}
	}

	@Test
	public void aWrongCredentialAtSendSendsNothingAndCountsAsAFailure()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "send-pass");
		String id = rig.importWallet(vm, "known", WORDS);
		rig.open(vm, id);
		for (int i = 1; i <= 2; i++) {
			vm.authorizeAndSend("wrong".toCharArray(), "fingerprint");
			settle();
			VaultViewModel.BtcSendOutcome o =
					vm.getBtcSendOutcome().getValue().getIfNotHandled();
			assertEquals(VaultViewModel.BtcSendOutcome.DENIED, o.kind);
			assertNull(o.txid);
			assertNull(vm.getBtcTxid().getValue());
			assertEquals(i, rig.settings().getInt("authFailures"));
			assertTrue(vm.walletSessionValid());
		}
		vm.authorizeAndSend("wrong".toCharArray(), "fingerprint");
		settle();
		assertEquals(VaultViewModel.BtcSendOutcome.DENIED,
				vm.getBtcSendOutcome().getValue().getIfNotHandled().kind);
		assertFalse("the third wrong credential closes the section",
				vm.walletSessionValid());
		assertNull(vm.getBtcTxid().getValue());
	}

	@Test
	public void theRightCredentialForAnUnreviewedPlanIsRefused()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "send-pass");
		String id = rig.importWallet(vm, "known", WORDS);
		rig.open(vm, id);
		vm.authorizeAndSend("send-pass".toCharArray(), "not reviewed");
		settle();
		VaultViewModel.BtcSendOutcome o =
				vm.getBtcSendOutcome().getValue().getIfNotHandled();
		assertEquals(VaultViewModel.BtcSendOutcome.FAILED, o.kind);
		assertEquals(rig.app.getString(R.string.wallet_auth_send_failed),
				o.message);
		assertNull(vm.getBtcTxid().getValue());
		assertEquals(0, rig.settings().optInt("authFailures", 0));
		assertTrue(vm.walletSessionValid());
	}

	@Test
	public void aWalletPasswordSetAtCreationIsNeededToOpenIt()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		vm.createBtcWallet("Own", "wallet-pass".toCharArray());
		settle();
		WalletRecord own = rig.store.listWallets().get(0);
		assertTrue(own.hasPassword);
		vm.openBtcWallet(own.id, "section-pass".toCharArray());
		settle();
		assertNull(vm.getWalletOpened().getValue());
		assertNotNull(vm.getWalletError().getValue().getIfNotHandled());
		vm.openBtcWallet(own.id, null);
		settle();
		assertNull(vm.getWalletOpened().getValue());
		vm.openBtcWallet(own.id, "wallet-pass".toCharArray());
		settle();
		VaultViewModelRig.await(() -> vm.getWalletOpened().getValue() != null);
		assertEquals(own.id, vm.getWalletOpened().getValue().getIfNotHandled());
	}

	@Test
	public void aRestoredWalletKeepsItsOwnPassword() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		vm.importBtcWallet("Restored", WORDS.toCharArray(),
				"restore-pass".toCharArray());
		settle();
		WalletRecord r = rig.store.listWallets().get(0);
		assertTrue(r.hasPassword);
		vm.openBtcWallet(r.id, "other".toCharArray());
		settle();
		assertNull(vm.getWalletOpened().getValue());
		vm.openBtcWallet(r.id, "restore-pass".toCharArray());
		settle();
		VaultViewModelRig.await(() -> vm.getWalletOpened().getValue() != null);
	}

	@Test
	public void aWalletPasswordChangeKeepsItsPendingSends() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		String id = rig.store.createWallet(WalletCoin.BTC, "Own",
				WORDS.toCharArray(), "first-pass".toCharArray());
		org.json.JSONArray pending = new org.json.JSONArray()
				.put(new JSONObject().put("txid", "aa").put("net", -1200L))
				.put(new JSONObject().put("txid", "bb").put("net", -300L));
		JSONObject o = rig.settings();
		o.put("pending", new JSONObject().put(id, pending));
		rig.writeSettings(o);
		vm.changeBtcWalletPassword(id, "Own", "first-pass".toCharArray(),
				"second-pass".toCharArray());
		settle();
		String moved = rig.store.listWallets().get(0).id;
		assertFalse(moved.equals(id));
		JSONObject after = rig.settings().getJSONObject("pending");
		assertFalse(after.has(id));
		assertEquals(pending.toString(), after.getJSONArray(moved).toString());
	}

	@Test
	public void aWalletPasswordChangeNeedsTheOldPassword() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		String id = rig.store.createWallet(WalletCoin.BTC, "Own",
				WORDS.toCharArray(), "first-pass".toCharArray());
		vm.changeBtcWalletPassword(id, "Own", "wrong".toCharArray(),
				"second-pass".toCharArray());
		settle();
		assertNotNull(rig.store.listWallets().get(0));
		assertEquals(id, rig.store.listWallets().get(0).id);
		vm.changeBtcWalletPassword(id, "Own", "first-pass".toCharArray(),
				"second-pass".toCharArray());
		settle();
		WalletRecord now = rig.store.listWallets().get(0);
		assertFalse(id.equals(now.id));
		vm.openBtcWallet(now.id, "first-pass".toCharArray());
		settle();
		assertNull(vm.getWalletOpened().getValue());
		vm.openBtcWallet(now.id, "second-pass".toCharArray());
		settle();
		VaultViewModelRig.await(() -> vm.getWalletOpened().getValue() != null);
	}
	@Test
	public void aFailedWriteDuringAChangeIsNotAWrongCredential()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "old-pass");
		org.mockito.Mockito.doThrow(new RuntimeException("disk"))
				.when(rig.vault.manager).addItem(
						org.mockito.ArgumentMatchers.any(),
						org.mockito.ArgumentMatchers.anyString(),
						org.mockito.ArgumentMatchers.any());
		vm.changeSectionAuth(WalletCoin.BTC, "old-pass".toCharArray(), "PIN",
				"2468".toCharArray());
		settle();
		assertEquals(Integer.valueOf(VaultViewModel.CHANGE_FAILED),
				vm.getSectionAuthChanged().getValue().getIfNotHandled());
		assertEquals("PASSWORD", rig.settings().getString("authType"));
		assertEquals(0, rig.settings().optInt("authFailures", 0));
		assertTrue(vm.walletSessionValid());
	}

	private static java.util.concurrent.CountDownLatch holdCrypto()
			throws Exception {
		java.util.concurrent.CountDownLatch hold =
				new java.util.concurrent.CountDownLatch(1);
		java.lang.reflect.Field f =
				VaultViewModel.class.getDeclaredField("AUTH_EXECUTOR");
		f.setAccessible(true);
		((java.util.concurrent.Executor) f.get(null)).execute(() -> {
			try {
				hold.await(60, java.util.concurrent.TimeUnit.SECONDS);
			} catch (InterruptedException ignored) {
			}
		});
		return hold;
	}

	@Test
	public void aSecondSendTapLeavesTheFirstSendAlone() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		com.professor.zerion.android.vault.wallet.btc.SendGate gate =
				(com.professor.zerion.android.vault.wallet.btc.SendGate)
						VaultViewModelRig.field(vm, "sendGate");
		com.professor.zerion.android.vault.wallet.btc.BtcWallet.SendPlan plan =
				org.mockito.Mockito.mock(com.professor.zerion.android.vault
						.wallet.btc.BtcWallet.SendPlan.class);
		java.util.List<VaultViewModel.BtcSendOutcome> outcomes =
				new java.util.ArrayList<>();
		vm.getBtcSendOutcome().observeForever(ev -> {
			VaultViewModel.BtcSendOutcome o = ev == null ? null
					: ev.getIfNotHandled();
			if (o != null) outcomes.add(o);
		});
		gate.prepare(plan, "w");
		java.util.concurrent.CountDownLatch hold = holdCrypto();
		vm.authorizeAndSend("first".toCharArray(), "fingerprint");
		char[] second = "second".toCharArray();
		vm.authorizeAndSend(second, "fingerprint");
		for (char c : second) assertEquals('\0', c);
		assertEquals("the second tap hears that a send is running", 1,
				outcomes.size());
		assertEquals(VaultViewModel.BtcSendOutcome.BUSY, outcomes.get(0).kind);
		assertEquals(rig.app.getString(R.string.uw4_send_busy),
				outcomes.get(0).message);
		char[] sweep = "sweep".toCharArray();
		vm.authorizeSpSweep(sweep, "fingerprint");
		for (char c : sweep) assertEquals('\0', c);
		assertEquals(rig.app.getString(R.string.uw4_send_busy),
				vm.getWalletError().getValue().getIfNotHandled());
		assertTrue("the plan stays with the accepted send",
				gate.pending() == plan);
		vm.cancelSend();
		assertTrue("leaving the screen does not cancel an accepted send",
				gate.pending() == plan);
		hold.countDown();
		settle();
		assertEquals("the first send reports once", 2, outcomes.size());
		assertTrue(outcomes.get(1).kind != VaultViewModel.BtcSendOutcome.BUSY);
		assertEquals(0, rig.settings().optInt("authFailures", 0));

		gate.prepare(plan, "w");
		vm.cancelSend();
		assertNull("a cancel before Send drops the plan at once",
				gate.pending());
	}

	@Test
	public void aNewerPlanIsDroppedOnCancelWhileAnOlderSendRuns()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		com.professor.zerion.android.vault.wallet.btc.SendGate gate =
				(com.professor.zerion.android.vault.wallet.btc.SendGate)
						VaultViewModelRig.field(vm, "sendGate");
		com.professor.zerion.android.vault.wallet.btc.BtcWallet.SendPlan first =
				org.mockito.Mockito.mock(com.professor.zerion.android.vault
						.wallet.btc.BtcWallet.SendPlan.class);
		com.professor.zerion.android.vault.wallet.btc.BtcWallet.SendPlan next =
				org.mockito.Mockito.mock(com.professor.zerion.android.vault
						.wallet.btc.BtcWallet.SendPlan.class);
		gate.prepare(first, "w");
		java.util.concurrent.CountDownLatch hold = holdCrypto();
		vm.authorizeAndSend("first".toCharArray(), "fingerprint");
		vm.cancelSend();
		assertTrue(gate.pending() == first);
		gate.prepare(next, "w");
		vm.cancelSend();
		assertNull("a plan no send has taken is dropped", gate.pending());
		hold.countDown();
		settle();
	}

	@Test
	public void aThrottledOrUnreadableSendDropsItsPlan() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel first = rig.newModel();
		rig.unlockWalletSection(first, "btc-pass");
		rig.writeSettings(rig.settings().put("authFailures", 5));
		VaultViewModel vm = rig.newModel();
		com.professor.zerion.android.vault.wallet.btc.SendGate gate =
				(com.professor.zerion.android.vault.wallet.btc.SendGate)
						VaultViewModelRig.field(vm, "sendGate");
		com.professor.zerion.android.vault.wallet.btc.BtcWallet.SendPlan plan =
				org.mockito.Mockito.mock(com.professor.zerion.android.vault
						.wallet.btc.BtcWallet.SendPlan.class);
		gate.prepare(plan, "w");
		java.util.concurrent.CountDownLatch hold = holdCrypto();
		vm.authorizeAndSend("btc-pass".toCharArray(), "fingerprint");
		vm.cancelSend();
		assertTrue(gate.pending() == plan);
		hold.countDown();
		settle();
		assertNull("a throttled send drops its plan", gate.pending());

		VaultViewModel other = rig.newModel();
		com.professor.zerion.android.vault.wallet.btc.SendGate otherGate =
				(com.professor.zerion.android.vault.wallet.btc.SendGate)
						VaultViewModelRig.field(other, "sendGate");
		otherGate.prepare(plan, "w");
		org.mockito.Mockito.doThrow(new RuntimeException("disk"))
				.when(rig.vault.manager).listItems();
		other.authorizeAndSend("btc-pass".toCharArray(), "fingerprint");
		settle();
		assertNull("an unreadable check drops its plan", otherGate.pending());
	}

	@Test
	public void aLockWipesTheBitcoinKeysWhileAWalletTaskRuns()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		String id = rig.createWallet(vm, "Own");
		rig.open(vm, id);
		settle();
		com.professor.zerion.android.vault.wallet.btc.BtcWallet w =
				(com.professor.zerion.android.vault.wallet.btc.BtcWallet)
						VaultViewModelRig.field(vm, "openBtc");
		assertNotNull(w);
		java.util.concurrent.CountDownLatch hold = holdWallet();
		Throwable[] seen = {null};
		java.util.concurrent.CountDownLatch ran =
				new java.util.concurrent.CountDownLatch(1);
		walletExecutor().execute(() -> {
			try {
				w.scan();
			} catch (Throwable t) {
				seen[0] = t;
			} finally {
				ran.countDown();
			}
		});
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
		assertTrue("the keys are gone before the task runs", w.isClosed());
		assertNull(VaultViewModelRig.field(vm, "openBtc"));
		hold.countDown();
		assertTrue(ran.await(60, java.util.concurrent.TimeUnit.SECONDS));
		assertTrue("the task fails with a plain error",
				seen[0] instanceof java.io.IOException);
		try {
			w.receiveAddressAt(0);
			throw new AssertionError("a closed wallet derived an address");
		} catch (IllegalStateException expected) {
		}
	}

	@Test
	public void aWalletOpenedAcrossACloseIsNeverShown() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		String id = rig.createWallet(vm, "Own");
		settle();
		java.util.concurrent.CountDownLatch hold = new java.util.concurrent
				.CountDownLatch(1);
		java.lang.reflect.Field f =
				VaultViewModel.class.getDeclaredField("CRYPTO_EXECUTOR");
		f.setAccessible(true);
		((java.util.concurrent.Executor) f.get(null)).execute(() -> {
			try {
				hold.await(60, java.util.concurrent.TimeUnit.SECONDS);
			} catch (InterruptedException ignored) {
			}
		});
		vm.openBtcWallet(id, null);
		vm.closeBtcWallet();
		hold.countDown();
		settle();
		assertNull("a close before the open finished wins",
				VaultViewModelRig.field(vm, "openBtc"));
		assertNull(vm.getWalletOpened().getValue());
		assertNull(VaultViewModelRig.field(vm, "currentWalletId"));
		assertNull(((androidx.lifecycle.LiveData<?>) VaultViewModelRig.field(vm,
				"btcReceiveAddress")).getValue());
		assertTrue(vm.walletSessionValid());
	}

	@Test
	public void aCloseDuringTheOpenWorkLeavesNothingBehind() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		String id = rig.createWallet(vm, "Own");
		settle();
		java.util.concurrent.atomic.AtomicBoolean armed =
				new java.util.concurrent.atomic.AtomicBoolean(false);
		Thread[] opener = {null};
		org.mockito.Mockito.doAnswer(a -> {
			if (armed.get() && Thread.currentThread() != opener[0]
					&& Thread.currentThread().getName().startsWith("pool")) {
				opener[0] = Thread.currentThread();
				armed.set(false);
				vm.closeBtcWallet();
			}
			return rig.vault.list();
		}).when(rig.vault.manager).listItems();
		armed.set(true);
		vm.openBtcWallet(id, null);
		settle();
		assertTrue("the close ran inside the open work", opener[0] != null);
		assertNull(VaultViewModelRig.field(vm, "openBtc"));
		assertNull(VaultViewModelRig.field(vm, "currentWalletId"));
		assertNull(vm.getWalletOpened().getValue());
		assertNull(((androidx.lifecycle.LiveData<?>) VaultViewModelRig.field(vm,
				"btcReceiveAddress")).getValue());
	}

	private static java.util.concurrent.Executor walletExecutor()
			throws Exception {
		java.lang.reflect.Field f =
				VaultViewModel.class.getDeclaredField("WALLET_EXECUTOR");
		f.setAccessible(true);
		return (java.util.concurrent.Executor) f.get(null);
	}

	private static java.util.concurrent.CountDownLatch holdWallet()
			throws Exception {
		java.util.concurrent.CountDownLatch hold =
				new java.util.concurrent.CountDownLatch(1);
		walletExecutor().execute(() -> {
			try {
				hold.await(60, java.util.concurrent.TimeUnit.SECONDS);
			} catch (InterruptedException ignored) {
			}
		});
		return hold;
	}

	@Test
	public void aLockDuringSetupSaysTheVaultIsLocked() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		org.mockito.Mockito.doThrow(new SecurityException("locked"))
				.when(rig.vault.manager).listItems();
		char[] pin = "4711".toCharArray();
		vm.setupMoneroAuth("PIN", pin);
		settle();
		assertRefused(vm, WalletCoin.XMR, VaultViewModel.REFUSED_LOCKED);
		assertNull(vm.getSectionAuthError().getValue());
		assertFalse(vm.moneroSessionValid());
		for (char c : pin) assertEquals('\0', c);
	}

	@Test
	public void aMissingSourceAtAdoptShowsTheGateAgain() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel first = rig.newModel();
		rig.unlockWalletSection(first, "btc-pass");
		VaultViewModel vm = rig.newModel();
		vm.beginMoneroAccess();
		settle();
		assertEquals("adopt", vm.getMoneroAuthState().getValue());
		com.professor.zerion.android.vault.wallet.btc.WalletCredential target =
				org.mockito.Mockito.mock(com.professor.zerion.android.vault
						.wallet.btc.WalletCredential.class);
		org.mockito.Mockito.doThrow(
				new IllegalStateException("no source credential"))
				.when(target).adoptFrom(org.mockito.ArgumentMatchers.any());
		java.lang.reflect.Field f =
				VaultViewModel.class.getDeclaredField("moneroCredential");
		f.setAccessible(true);
		f.set(vm, target);
		vm.clearMoneroAuthState();
		settle();
		vm.adoptMoneroAuth("btc-pass".toCharArray());
		settle();
		assertNull("no refusal is shown", vm.getSectionRefused().getValue());
		assertEquals("adopt", vm.getMoneroAuthState().getValue());
		assertFalse(vm.moneroSessionValid());
	}

	@Test
	public void wrongEntriesWhenAdoptingRelockTheSourceSection()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockMoneroSection(vm, "monero-pass");
		assertTrue(vm.moneroSessionValid());
		vm.beginWalletAccess();
		settle();
		assertEquals("adopt", vm.getWalletAuthState().getValue());
		for (int i = 0; i < 2; i++) {
			vm.adoptWalletAuth("guess".toCharArray());
			settle();
			assertEquals(Boolean.FALSE, vm.getWalletGateGranted().getValue());
			assertTrue("a wrong entry alone keeps Monero open",
					vm.moneroSessionValid());
		}
		vm.adoptWalletAuth("guess".toCharArray());
		settle();
		assertEquals(3, rig.settings().getInt("xmrAuthFailures"));
		assertFalse("the third wrong entry closes Monero too",
				vm.moneroSessionValid());
		vm.clearWalletGate();
		vm.adoptWalletAuth("monero-pass".toCharArray());
		settle();
		assertEquals("further tries wait", Boolean.FALSE,
				vm.getWalletGateGranted().getValue());
		assertFalse(rig.settings().has("authHash"));
	}

	@Test
	public void aLockWhileASectionOpensOrTheHomeLoadsDoesNotDeadlock()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		Object monitor = new Object();
		org.mockito.Mockito.when(rig.vault.manager.isUnlocked()).thenAnswer(a -> {
			synchronized (monitor) {
				return rig.vault.unlocked;
			}
		});
		VaultViewModel vm = new VaultViewModel(rig.app, rig.vault.manager,
				Runnable::run, rig.store, rig.gate);
		rig.unlockWalletSection(vm, "bitcoin-pass");
		rig.unlockMoneroSection(vm, "monero-pass");
		long[] ticket = {rig.vault.lockGeneration,
				((com.professor.zerion.android.vault.wallet.WalletSection)
						VaultViewModelRig.field(vm, "btcSection")).resets()};
		Runnable[] attempts = {
				() -> vm.noteHomeBalance(VaultViewModel.COIN_BTC, "1 BTC"),
				() -> vm.loadHomeWallets(id -> true),
				() -> {
					try {
						VaultViewModelRig.invoke(vm, "openSection",
								new Class<?>[] {WalletCoin.class, long[].class},
								WalletCoin.BTC, ticket);
					} catch (Exception e) {
						throw new AssertionError(e);
					}
				}
		};
		for (Runnable attempt : attempts) {
			java.util.concurrent.CountDownLatch held =
					new java.util.concurrent.CountDownLatch(1);
			Thread[] worker = new Thread[1];
			Thread locker = new Thread(() -> {
				synchronized (monitor) {
					held.countDown();
					long until = System.currentTimeMillis() + 2_000;
					while (worker[0] == null || (worker[0].getState()
							!= Thread.State.BLOCKED
							&& worker[0].isAlive()
							&& System.currentTimeMillis() < until)) {
						Thread.yield();
					}
					rig.vault.runLockListeners();
				}
			});
			locker.setDaemon(true);
			locker.start();
			held.await(10, java.util.concurrent.TimeUnit.SECONDS);
			worker[0] = new Thread(attempt);
			worker[0].setDaemon(true);
			worker[0].start();
			locker.join(15_000);
			worker[0].join(15_000);
			assertFalse("the lock finished", locker.isAlive());
			assertFalse("the section or home work finished",
					worker[0].isAlive());
		}
		assertFalse(vm.walletSessionValid());
		assertFalse(vm.moneroSessionValid());
	}

	@Test
	public void aMoneroUserOpensBitcoinWithTheMoneroCredential()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel first = rig.newModel();
		rig.unlockMoneroSection(first, "monero-pass");
		VaultViewModel vm = rig.newModel();
		vm.beginWalletAccess();
		settle();
		assertEquals("adopt", vm.getWalletAuthState().getValue());
		vm.setupWalletAuth("PIN", "0000".toCharArray());
		settle();
		assertRefused(vm, WalletCoin.BTC, VaultViewModel.REFUSED_EXISTS);
		assertFalse(rig.settings().has("authHash"));
		vm.adoptWalletAuth("guess".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, vm.getWalletGateGranted().getValue());
		assertEquals(1, rig.settings().getInt("xmrAuthFailures"));
		assertFalse(rig.settings().has("authHash"));
		vm.clearWalletGate();
		vm.adoptWalletAuth("monero-pass".toCharArray());
		settle();
		assertEquals(Boolean.TRUE, vm.getWalletGateGranted().getValue());
		assertTrue(vm.walletSessionValid());
		JSONObject o = rig.settings();
		assertEquals(o.getString("xmrAuthHash"), o.getString("authHash"));
		assertEquals(o.getString("xmrAuthSalt"), o.getString("authSalt"));
		assertEquals(0, o.getInt("authFailures"));
	}

	@Test
	public void aReadErrorIsReportedAndNeverCounted() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "bitcoin-pass");
		org.mockito.Mockito.doThrow(new RuntimeException("disk"))
				.when(rig.vault.manager).listItems();
		vm.verifyWalletAuth("bitcoin-pass".toCharArray());
		settle();
		assertEquals(rig.app.getString(R.string.uw3_section_read_failed),
				vm.getSectionAuthError().getValue().getIfNotHandled());
		vm.changeSectionAuth(WalletCoin.BTC, "bitcoin-pass".toCharArray(),
				"PIN", "2468".toCharArray());
		settle();
		org.mockito.Mockito.doAnswer(a -> rig.vault.list())
				.when(rig.vault.manager).listItems();
		assertEquals(Integer.valueOf(VaultViewModel.CHANGE_FAILED),
				vm.getSectionAuthChanged().getValue().getIfNotHandled());
		assertEquals(0, rig.settings().optInt("authFailures", 0));
		assertEquals("PASSWORD", rig.settings().getString("authType"));
		assertTrue(vm.walletSessionValid());
	}

	@Test
	public void aSetupSavedButNotOpenedAsksForTheEntry() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		long gen = rig.vault.lockGeneration;
		org.mockito.Mockito.when(rig.vault.manager.getLockGeneration())
				.thenReturn(gen, gen + 1);
		vm.setupWalletAuth("PIN", "4711".toCharArray());
		settle();
		org.mockito.Mockito.when(rig.vault.manager.getLockGeneration())
				.thenAnswer(a -> rig.vault.lockGeneration);
		assertRefused(vm, WalletCoin.BTC, VaultViewModel.REFUSED_SAVED);
		assertTrue(rig.settings().has("authHash"));
		assertFalse(vm.walletSessionValid());
		assertEquals(R.string.uw3_section_saved_enter,
				WalletSectionGate.refusalMessage(VaultViewModel.REFUSED_SAVED));
		assertEquals(R.string.vault_msg_unlock_first,
				WalletSectionGate.refusalMessage(VaultViewModel.REFUSED_LOCKED));
		assertEquals(R.string.uw3_section_enter_again,
				WalletSectionGate.refusalMessage(
						VaultViewModel.REFUSED_NOT_OPENED));
		assertEquals(R.string.uw2_section_setup_refused,
				WalletSectionGate.refusalMessage(VaultViewModel.REFUSED_EXISTS));
	}

	@Test
	public void bothViewModelsSeeTheSameMoneroSection() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel one = rig.newModel();
		VaultViewModel two = rig.newModel();
		rig.unlockMoneroSection(one, "monero-pass");
		assertTrue(two.moneroSessionValid());
		two.resetMoneroSession();
		assertFalse("a close anywhere closes it everywhere",
				one.moneroSessionValid());
		one.verifyMoneroAuth("wrong".toCharArray());
		settle();
		assertFalse(two.moneroSessionValid());
	}

	@Test
	public void cancellingASendTakesEffectBeforeAnyLaterPrepare()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		long start = (Long) VaultViewModelRig.field(vm, "sendEpoch");
		vm.cancelSend();
		assertEquals("a cancel applies at once, not on a queue", start + 1,
				(long) (Long) VaultViewModelRig.field(vm, "sendEpoch"));
		vm.dropReviewedPlans();
		assertEquals(start + 2,
				(long) (Long) VaultViewModelRig.field(vm, "sendEpoch"));
	}

	@Test
	public void closingMoneroKeepsTheBitcoinHomeBalance() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockMoneroSection(vm, "monero-pass");
		rig.unlockWalletSection(vm, "bitcoin-pass");
		vm.noteHomeBalance(VaultViewModel.COIN_BTC, "0.1 BTC");
		vm.noteHomeBalance(VaultViewModel.COIN_XMR, "2 XMR");
		vm.resetMoneroSession();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals("0.1 BTC", vm.homeBalanceNow(VaultViewModel.COIN_BTC));
		assertNull(vm.homeBalanceNow(VaultViewModel.COIN_XMR));
		assertEquals("0.1 BTC",
				vm.getHomeBalances().getValue().get(VaultViewModel.COIN_BTC));
		assertFalse(vm.getHomeBalances().getValue()
				.containsKey(VaultViewModel.COIN_XMR));
		vm.resetWalletSession();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(vm.getHomeBalances().getValue().isEmpty());
	}

	@Test
	public void aHomeLoadFinishingAfterASectionClosesShowsNothing()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		java.util.List<Runnable> queued = new java.util.ArrayList<>();
		VaultViewModel vm = new VaultViewModel(rig.app, rig.vault.manager,
				queued::add, rig.store, rig.gate);
		String btc = rig.store.createWallet(WalletCoin.BTC, "Daily",
				WORDS.toCharArray(), null);
		new WalletBalanceCache(rig.store, () -> rig.vault.unlocked)
				.remember(btc, 700L);
		rig.unlockWalletSection(vm, "bitcoin-pass");
		queued.clear();
		vm.loadHomeWallets(id -> true);
		assertFalse(queued.isEmpty());
		vm.resetWalletSession();
		for (Runnable r : new java.util.ArrayList<>(queued)) r.run();
		queued.clear();
		shadowOf(Looper.getMainLooper()).idle();
		for (VaultHomeWallets.Row r : vm.getHomeWallets().getValue()) {
			assertEquals(VaultHomeWallets.State.CLOSED, r.state);
			assertFalse(r.showsAmount());
		}

		vm.verifyWalletAuth("bitcoin-pass".toCharArray());
		settle();
		assertTrue(vm.walletSessionValid());
		queued.clear();
		vm.loadHomeWallets(id -> true);
		for (Runnable r : new java.util.ArrayList<>(queued)) r.run();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(VaultHomeWallets.State.SEEN,
				vm.getHomeWallets().getValue().get(0).state);
		assertEquals(700L, vm.getHomeWallets().getValue().get(0).amount);
	}

	@Test
	public void closingOneCoinKeepsTheOtherHomeRows() {
		List<VaultHomeWallets.Row> open = java.util.Arrays.asList(
				new VaultHomeWallets.Row(WalletCoin.BTC, "b", "Daily",
						VaultHomeWallets.State.SEEN, 700L, 1L, 0, ""),
				new VaultHomeWallets.Row(WalletCoin.XMR, "x", "Savings",
						VaultHomeWallets.State.SEEN, 9L, 1L, 0, ""));
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.closeCoin(open,
				WalletCoin.XMR);
		assertEquals(2, rows.size());
		assertEquals(VaultHomeWallets.State.SEEN, rows.get(0).state);
		assertEquals(700L, rows.get(0).amount);
		assertEquals(VaultHomeWallets.State.CLOSED, rows.get(1).state);
		assertNull(rows.get(1).walletId);
		assertFalse(rows.get(1).showsAmount());
	}

	@Test
	public void cancellingASweepLeavesTheSendReviewAlone() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		long send = (Long) VaultViewModelRig.field(vm, "sendEpoch");
		long sweep = (Long) VaultViewModelRig.field(vm, "spSweepEpoch");
		vm.cancelSpSweep();
		assertEquals(send, (long) (Long) VaultViewModelRig.field(vm, "sendEpoch"));
		assertEquals(sweep + 1,
				(long) (Long) VaultViewModelRig.field(vm, "spSweepEpoch"));
		vm.cancelSend();
		assertEquals(sweep + 1,
				(long) (Long) VaultViewModelRig.field(vm, "spSweepEpoch"));
		assertEquals(send + 1,
				(long) (Long) VaultViewModelRig.field(vm, "sendEpoch"));
		vm.dropReviewedPlans();
		assertEquals(send + 2,
				(long) (Long) VaultViewModelRig.field(vm, "sendEpoch"));
		assertEquals(sweep + 2,
				(long) (Long) VaultViewModelRig.field(vm, "spSweepEpoch"));
		settle();
	}

	@Test
	public void noNewReviewStartsWhileAPaymentIsBeingAuthorized()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		com.professor.zerion.android.vault.wallet.btc.BtcWallet w =
				org.mockito.Mockito.mock(
						com.professor.zerion.android.vault.wallet.btc.BtcWallet
								.class);
		java.lang.reflect.Field open =
				VaultViewModel.class.getDeclaredField("openBtc");
		open.setAccessible(true);
		open.set(vm, w);
		((java.util.concurrent.atomic.AtomicBoolean) VaultViewModelRig.field(vm,
				"sending")).set(true);
		String busy = rig.app.getString(R.string.uw4_send_busy);
		vm.prepareSend("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", 40000,
				2.0, false, null, false);
		settle();
		assertEquals(busy, vm.getWalletError().getValue().getIfNotHandled());
		vm.prepareSpSweep("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", 2.0);
		settle();
		assertEquals(busy, vm.getWalletError().getValue().getIfNotHandled());
		org.mockito.Mockito.verify(w, org.mockito.Mockito.never()).planSend(
				org.mockito.ArgumentMatchers.anyString(),
				org.mockito.ArgumentMatchers.anyLong(),
				org.mockito.ArgumentMatchers.anyDouble(),
				org.mockito.ArgumentMatchers.anyBoolean(),
				org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.anyBoolean());
		org.mockito.Mockito.verify(w, org.mockito.Mockito.never())
				.planSweepSilentPayments(org.mockito.ArgumentMatchers.any(),
						org.mockito.ArgumentMatchers.anyString(),
						org.mockito.ArgumentMatchers.anyDouble());
		assertNull(vm.getWalletSendReview().getValue());
		open.set(vm, null);
	}

	@Test
	public void aReviewFinishingDuringAnAuthorizeIsNotShown() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		com.professor.zerion.android.vault.wallet.btc.BtcWallet w =
				org.mockito.Mockito.mock(
						com.professor.zerion.android.vault.wallet.btc.BtcWallet
								.class);
		java.lang.reflect.Field open =
				VaultViewModel.class.getDeclaredField("openBtc");
		open.setAccessible(true);
		open.set(vm, w);
		java.util.concurrent.atomic.AtomicBoolean sending =
				(java.util.concurrent.atomic.AtomicBoolean) VaultViewModelRig
						.field(vm, "sending");
		org.mockito.Mockito.when(w.walletId()).thenReturn("w1");
		java.lang.reflect.Constructor<com.professor.zerion.android.vault.wallet
				.btc.BtcWallet.FeeReview> feeCtor = com.professor.zerion.android
				.vault.wallet.btc.BtcWallet.FeeReview.class
				.getDeclaredConstructor(boolean.class, boolean.class);
		feeCtor.setAccessible(true);
		org.mockito.Mockito.when(w.feeReview(
				org.mockito.ArgumentMatchers.anyDouble()))
				.thenReturn(feeCtor.newInstance(false, false));
		com.professor.zerion.android.vault.wallet.btc.BtcWallet.SendPlan plan =
				org.mockito.Mockito.mock(com.professor.zerion.android.vault
						.wallet.btc.BtcWallet.SendPlan.class);
		org.mockito.Mockito.when(w.planSend(
				org.mockito.ArgumentMatchers.anyString(),
				org.mockito.ArgumentMatchers.anyLong(),
				org.mockito.ArgumentMatchers.anyDouble(),
				org.mockito.ArgumentMatchers.anyBoolean(),
				org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.anyBoolean())).thenAnswer(inv -> {
					vm.authorizeSpSweep("sweep-pin".toCharArray(), "f");
					return plan;
				});
		java.lang.reflect.Constructor<com.professor.zerion.android.vault.wallet
				.btc.BtcWallet.SpSweepPlan> sweepCtor = com.professor.zerion
				.android.vault.wallet.btc.BtcWallet.SpSweepPlan.class
				.getDeclaredConstructor(String.class, long.class, long.class,
						List.class, String.class, List.class, List.class,
						long.class);
		sweepCtor.setAccessible(true);
		com.professor.zerion.android.vault.wallet.btc.BtcWallet.SpSweepPlan
				sweep = sweepCtor.newInstance("bc1qdest", 100L, 10L,
				java.util.Collections.singletonList("t:0"), "f",
				new java.util.ArrayList<>(), new java.util.ArrayList<>(), -110L);
		org.mockito.Mockito.when(w.planSweepSilentPayments(
				org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.anyString(),
				org.mockito.ArgumentMatchers.anyDouble())).thenAnswer(inv -> {
					vm.authorizeAndSend("send-pin".toCharArray(), "f");
					return sweep;
				});
		String busy = rig.app.getString(R.string.uw4_send_busy);

		java.util.concurrent.CountDownLatch hold = holdCrypto();
		vm.prepareSend("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", 40000,
				2.0, false, null, false);
		drain("CRYPTO_EXECUTOR");
		assertTrue("the sweep authorize is still running", sending.get());
		assertEquals(busy, vm.getWalletError().getValue().getIfNotHandled());
		assertNull(vm.getWalletSendReview().getValue());
		com.professor.zerion.android.vault.wallet.btc.SendGate gate =
				(com.professor.zerion.android.vault.wallet.btc.SendGate)
						VaultViewModelRig.field(vm, "sendGate");
		assertNull(gate.pending());
		hold.countDown();
		settle();
		assertFalse(sending.get());

		hold = holdCrypto();
		vm.prepareSpSweep("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", 2.0);
		drain("WALLET_EXECUTOR");
		assertTrue("the send authorize is still running", sending.get());
		assertEquals(busy, vm.getWalletError().getValue().getIfNotHandled());
		assertNull(vm.getSpSweepReview().getValue());
		com.professor.zerion.android.vault.wallet.btc.SpSweepGate sweepGate =
				(com.professor.zerion.android.vault.wallet.btc.SpSweepGate)
						VaultViewModelRig.field(vm, "spSweepGate");
		assertNull(sweepGate.pending());
		hold.countDown();
		settle();
		assertFalse(sending.get());
		open.set(vm, null);
	}

	private static void drain(String name) throws Exception {
		java.lang.reflect.Field f = VaultViewModel.class.getDeclaredField(name);
		f.setAccessible(true);
		java.util.concurrent.CountDownLatch done =
				new java.util.concurrent.CountDownLatch(1);
		((java.util.concurrent.Executor) f.get(null)).execute(done::countDown);
		assertTrue(done.await(60, java.util.concurrent.TimeUnit.SECONDS));
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void stoppingTheWaitNeedsTheWalletCredential() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "bitcoin-pass");
		com.professor.zerion.android.vault.wallet.btc.BtcWallet w =
				org.mockito.Mockito.mock(
						com.professor.zerion.android.vault.wallet.btc.BtcWallet
								.class);
		boolean[] online = {false};
		int[] freshScans = {0};
		int[] scansBeforeStop = {-1};
		int[] outcome = {com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.STOP_RELEASED};
		org.mockito.Mockito.doAnswer(call -> {
			if (!online[0]) throw new java.io.IOException("offline");
			freshScans[0]++;
			return null;
		}).when(w).scan();
		org.mockito.Mockito.doAnswer(call -> {
			scansBeforeStop[0] = freshScans[0];
			return outcome[0];
		}).when(w).stopWaiting(org.mockito.ArgumentMatchers.anyString());
		org.mockito.Mockito.when(w.scanLight()).thenThrow(
				new java.io.IOException("offline"));
		java.lang.reflect.Field open =
				VaultViewModel.class.getDeclaredField("openBtc");
		open.setAccessible(true);
		open.set(vm, w);
		String txid = "ab".repeat(32);
		char[] wrong = "wrong-pass".toCharArray();
		vm.stopWaitingForPayment(txid, wrong);
		settle();
		for (char c : wrong) assertEquals('\0', c);
		org.mockito.Mockito.verify(w, org.mockito.Mockito.never())
				.stopWaiting(org.mockito.ArgumentMatchers.anyString());
		assertNull(vm.getPaymentReleased().getValue());
		vm.stopWaitingForPayment(txid, "bitcoin-pass".toCharArray());
		settle();
		org.mockito.Mockito.verify(w, org.mockito.Mockito.never())
				.stopWaiting(org.mockito.ArgumentMatchers.anyString());
		assertNull("no release without a fresh scan",
				vm.getPaymentReleased().getValue());
		online[0] = true;
		vm.stopWaitingForPayment(txid, "bitcoin-pass".toCharArray());
		settle();
		org.mockito.Mockito.verify(w).stopWaiting(txid);
		assertEquals("a fresh scan ran first", 1, scansBeforeStop[0]);
		assertEquals(txid, vm.getPaymentReleased().getValue().getIfNotHandled());
		outcome[0] = com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.STOP_RESOLVED;
		java.util.List<String> shown =
				java.util.Collections.synchronizedList(new java.util.ArrayList<>());
		androidx.lifecycle.Observer<Event<String>> errors =
				ev -> shown.add(ev.getIfNotHandled());
		vm.getWalletError().observeForever(errors);
		vm.stopWaitingForPayment(txid, "bitcoin-pass".toCharArray());
		settle();
		vm.getWalletError().removeObserver(errors);
		assertNull("nothing was released",
				vm.getPaymentReleased().getValue().getIfNotHandled());
		android.content.Context ctx =
				androidx.test.core.app.ApplicationProvider.getApplicationContext();
		assertTrue(shown.toString(), shown.contains(ctx.getString(
				com.professor.zerion.R.string.uw10_payment_resolved)));
		outcome[0] = com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.STOP_ALREADY_FREE;
		vm.stopWaitingForPayment(txid, "bitcoin-pass".toCharArray());
		settle();
		assertEquals("a payment already freed by the scan shows as released",
				txid, vm.getPaymentReleased().getValue().getIfNotHandled());
		open.set(vm, null);
	}

	@Test
	public void theHistoryIsRebuiltWhenOnlyAPaymentStateChanges()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "bitcoin-pass");
		com.professor.zerion.android.vault.wallet.btc.BtcWallet w =
				org.mockito.Mockito.mock(
						com.professor.zerion.android.vault.wallet.btc.BtcWallet
								.class);
		java.lang.reflect.Constructor<?> scanMaker = null;
		for (java.lang.reflect.Constructor<?> c : com.professor.zerion.android
				.vault.wallet.btc.BtcWallet.ScanResult.class
				.getDeclaredConstructors()) {
			if (c.getParameterCount() == 10) scanMaker = c;
		}
		assertNotNull(scanMaker);
		scanMaker.setAccessible(true);
		Object result = scanMaker.newInstance(0L, "addr", 0, "change", 0,
				new java.util.ArrayList<>(), new java.util.ArrayList<>(),
				new java.util.HashSet<>(), new java.util.HashSet<>(), 0L);
		org.mockito.Mockito.doReturn(result).when(w).scanLight();
		org.mockito.Mockito.doReturn(result).when(w).scan();
		java.lang.reflect.Constructor<
				com.professor.zerion.android.vault.wallet.btc.BtcWallet
						.TxSummary> rowMaker = com.professor.zerion.android.vault
				.wallet.btc.BtcWallet.TxSummary.class.getDeclaredConstructor(
						String.class, int.class, long.class, int.class,
						boolean.class, String.class, long.class, boolean.class);
		rowMaker.setAccessible(true);
		String txid = "cd".repeat(32);
		java.util.List<com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.TxSummary> waiting = java.util.Collections.singletonList(
						rowMaker.newInstance(txid, 0, -5L, 0, true,
								com.professor.zerion.android.vault.wallet.btc
										.BtcWallet.STATE_POSSIBLY_SENT, 1000L,
								true));
		java.util.List<com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.TxSummary> failed = java.util.Collections.singletonList(
						rowMaker.newInstance(txid, 0, -5L, 0, true,
								com.professor.zerion.android.vault.wallet.btc
										.BtcWallet.STATE_FAILED, 1000L, false));
		org.mockito.Mockito.doReturn(waiting).when(w).pendingSummaries();
		java.lang.reflect.Field open =
				VaultViewModel.class.getDeclaredField("openBtc");
		open.setAccessible(true);
		open.set(vm, w);
		vm.pollBtcWallet();
		settle();
		assertEquals(com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.STATE_POSSIBLY_SENT, vm.getBtcHistory().getValue().get(0).state);
		vm.pollBtcWallet();
		settle();
		assertEquals(com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.STATE_POSSIBLY_SENT, vm.getBtcHistory().getValue().get(0).state);
		org.mockito.Mockito.doReturn(failed).when(w).pendingSummaries();
		vm.pollBtcWallet();
		settle();
		com.professor.zerion.android.vault.wallet.btc.BtcWallet.TxSummary row =
				vm.getBtcHistory().getValue().get(0);
		assertEquals("the row follows the new state", com.professor.zerion
				.android.vault.wallet.btc.BtcWallet.STATE_FAILED, row.state);
		assertFalse(row.canStopWaiting(Long.MAX_VALUE));
		open.set(vm, null);
	}

	static void assertRefused(VaultViewModel vm, WalletCoin coin, int reason) {
		VaultViewModel.SetupRefusal r =
				vm.getSectionRefused().getValue().getIfNotHandled();
		assertNotNull("a refusal was reported", r);
		assertEquals(coin, r.coin);
		assertEquals(reason, r.reason);
	}
}
