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
		assertEquals("the Bitcoin section still asks for its own setup",
				"setup", vm.getWalletAuthState().getValue());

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
				"own".toCharArray());
		rig.unlockWalletSection(rig.newModel(), "bitcoin-pass");
		VaultViewModel vm = rig.newModel();
		vm.beginMoneroAccess();
		settle();
		assertEquals("adopt", vm.getMoneroAuthState().getValue());
		assertFalse(vm.sectionUsesPin(WalletCoin.XMR));

		vm.setupMoneroAuth("PIN", "0000".toCharArray());
		settle();
		assertEquals("anyone with the vault open cannot set it up",
				Boolean.FALSE, vm.getMoneroGateGranted().getValue());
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
		VaultViewModel next = rig.newModel();
		next.adoptMoneroAuth("bitcoin-pass".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, next.getMoneroGateGranted().getValue());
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
		assertEquals(Boolean.FALSE, vm.getWalletGateGranted().getValue());
		assertFalse(vm.walletSessionValid());

		org.mockito.Mockito.when(rig.vault.manager.getLockGeneration())
				.thenReturn(gen, gen + 1);
		vm.verifyMoneroAuth("monero-pass".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, vm.getMoneroGateGranted().getValue());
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
		assertEquals(Boolean.FALSE, vm.getWalletGateGranted().getValue());
		org.mockito.Mockito.when(rig.vault.manager.isUnlocked())
				.thenAnswer(a -> rig.vault.unlocked);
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
				VaultViewModel.class.getDeclaredField("CRYPTO_EXECUTOR");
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
		assertEquals(Boolean.FALSE, vm.getMoneroGateGranted().getValue());
		assertFalse(vm.moneroSessionValid());
	}

	@Test
	public void aSecondSetupCannotReplaceAnExistingCredential()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.setupMoneroAuth("PASSWORD", "first-pass".toCharArray());
		vm.setupWalletAuth("PASSWORD", "first-btc".toCharArray());
		settle();
		vm.clearMoneroGate();
		vm.clearWalletGate();
		String xmrHash = rig.settings().getString("xmrAuthHash");
		String btcHash = rig.settings().getString("authHash");

		vm.setupMoneroAuth("PIN", "1234".toCharArray());
		vm.setupWalletAuth("PIN", "1234".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, vm.getMoneroGateGranted().getValue());
		assertEquals(Boolean.FALSE, vm.getWalletGateGranted().getValue());
		assertEquals(xmrHash, rig.settings().getString("xmrAuthHash"));
		assertEquals(btcHash, rig.settings().getString("authHash"));
		assertEquals("PASSWORD", rig.settings().getString("xmrAuthType"));
	}

	@Test
	public void setupIsRefusedWhileTheVaultIsLocked() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.vault.unlocked = false;
		vm.setupMoneroAuth("PIN", "4711".toCharArray());
		vm.setupWalletAuth("PIN", "4711".toCharArray());
		settle();
		assertEquals(Boolean.FALSE, vm.getMoneroGateGranted().getValue());
		assertEquals(Boolean.FALSE, vm.getWalletGateGranted().getValue());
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
		VaultViewModel closed = rig.newModel();
		closed.changeSectionAuth(WalletCoin.XMR, "right-pass".toCharArray(),
				"PIN", "9999".toCharArray());
		settle();
		assertEquals("a closed section cannot be changed",
				Integer.valueOf(VaultViewModel.CHANGE_RELOCKED),
				closed.getSectionAuthChanged().getValue().getIfNotHandled());
		assertEquals("PASSWORD", rig.settings().getString("xmrAuthType"));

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

	@Test
	public void aSendWhileAnotherIsRunningEndsWithABusyOutcome()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "send-pass");
		((java.util.concurrent.atomic.AtomicBoolean) VaultViewModelRig.field(vm,
				"sending")).set(true);
		long before = (Long) VaultViewModelRig.field(vm, "sendEpoch");
		char[] pass = "send-pass".toCharArray();
		vm.authorizeAndSend(pass, "fingerprint");
		settle();
		VaultViewModel.BtcSendOutcome o =
				vm.getBtcSendOutcome().getValue().getIfNotHandled();
		assertEquals(VaultViewModel.BtcSendOutcome.FAILED, o.kind);
		assertEquals(rig.app.getString(R.string.uw2_send_busy), o.message);
		assertNull(o.txid);
		assertTrue("the reviewed plan is dropped",
				(Long) VaultViewModelRig.field(vm, "sendEpoch") > before);
		for (char c : pass) assertEquals('\0', c);
		assertEquals(0, rig.settings().optInt("authFailures", 0));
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
}
