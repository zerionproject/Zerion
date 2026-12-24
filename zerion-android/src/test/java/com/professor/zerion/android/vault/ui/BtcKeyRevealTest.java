package com.professor.zerion.android.vault.ui;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;

import org.bitcoinj.core.SegwitAddress;
import org.bitcoinj.crypto.ChildNumber;
import org.bitcoinj.crypto.DeterministicKey;
import org.bitcoinj.crypto.HDKeyDerivation;
import org.bitcoinj.params.MainNetParams;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import androidx.annotation.Nullable;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.ui.VaultViewModelRig.settle;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class BtcKeyRevealTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String SECTION = "section-pass";
	private static final String WALLET = "wallet-pass";

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private VaultViewModelRig rig;
	private VaultViewModel vm;
	private String walletId;

	private void start(@Nullable String walletPassword, boolean openIt)
			throws Exception {
		rig = new VaultViewModelRig();
		vm = rig.newModel();
		rig.unlockWalletSection(vm, SECTION);
		vm.createBtcWallet("first", walletPassword == null ? null
				: walletPassword.toCharArray());
		settle();
		walletId = rig.store.listWallets().get(0).id;
		Event<VaultViewModel.SeedReveal> created =
				vm.getWalletSeedReveal().getValue();
		assertNotNull(created);
		VaultViewModel.SeedReveal seed = created.getIfNotHandled();
		assertNotNull(seed);
		vm.releaseSeed(seed.words);
		assertEquals(walletPassword != null,
				rig.store.listWallets().get(0).hasPassword);
		if (openIt) {
			vm.openBtcWallet(walletId, walletPassword == null ? null
					: walletPassword.toCharArray());
			settle();
			VaultViewModelRig.await(
					() -> vm.getWalletOpened().getValue() != null);
		}
		error();
	}

	@Nullable
	private VaultViewModel.KeyReveal shown() {
		Event<VaultViewModel.KeyReveal> ev =
				vm.getWalletKeyReveal().getValue();
		return ev == null ? null : ev.getIfNotHandled();
	}

	@Nullable
	private String error() {
		Event<String> ev = vm.getWalletError().getValue();
		return ev == null ? null : ev.getIfNotHandled();
	}

	private VaultViewModel.KeyReveal ask(boolean walletPassword, String secret)
			throws Exception {
		long request = vm.revealAccountKey(walletId, walletPassword,
				secret.toCharArray());
		settle();
		VaultViewModel.KeyReveal r = shown();
		if (r != null) assertEquals(request, r.request);
		return r;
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
	}

	private String wrongPassword() {
		return rig.app.getString(R.string.wallet_wrong_password);
	}

	private String tooMany() {
		return rig.app.getString(R.string.wallet_auth_too_many);
	}

	@Test
	public void theWalletPasswordShowsTheAccountKeyOfTheOpenWallet()
			throws Exception {
		start(WALLET, true);
		VaultViewModel.KeyReveal r = ask(true, WALLET);
		assertNotNull(r);
		assertNotNull(r.keys);
		assertNull(error());
		assertEquals(WalletCoin.BTC, r.keys.coin);
		assertEquals(3, r.keys.values().size());
		String key = text(r.keys, WalletKeys.Kind.BTC_ACCOUNT_KEY);
		assertTrue(key.startsWith("zprv"));
		assertEquals("m/84'/0'/0'", text(r.keys, WalletKeys.Kind.BTC_PATH));
		BtcWallet open = (BtcWallet) VaultViewModelRig.field(vm, "openBtc");
		assertEquals(open.firstReceiveAddress(),
				text(r.keys, WalletKeys.Kind.BTC_FIRST_ADDRESS));
		DeterministicKey account = DeterministicKey.deserializeB58(key,
				MainNetParams.get());
		DeterministicKey first = HDKeyDerivation.deriveChildKey(
				HDKeyDerivation.deriveChildKey(account, ChildNumber.ZERO),
				ChildNumber.ZERO);
		assertEquals("another library reads the shown key and reaches the "
						+ "wallet's first receive address",
				open.firstReceiveAddress(), SegwitAddress.fromKey(
						MainNetParams.get(), first).toBech32());
		assertTrue(vm.claimKeys(r));
		vm.releaseKeys(r.keys);
		assertWiped(r.keys);
		assertFalse("released keys cannot be taken again", vm.claimKeys(r));
	}

	@Test
	public void eachRequestHasItsOwnNumberAndTheKeyIsHandedOverOnce()
			throws Exception {
		start(WALLET, true);
		VaultViewModel.KeyReveal first = ask(true, WALLET);
		assertNotNull(first);
		assertNull(shown());
		vm.releaseKeys(first.keys);
		VaultViewModel.KeyReveal second = ask(true, WALLET);
		assertNotNull(second);
		assertNotEquals(first.request, second.request);
		vm.releaseKeys(second.keys);
	}

	@Test
	public void aWrongWalletPasswordShowsNothingAndCountsTowardTheLimit()
			throws Exception {
		start(WALLET, true);
		List<String> seen = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			assertNull(ask(true, "not-the-one"));
			String shown = error();
			seen.add(shown);
			if (tooMany().equals(shown)) break;
			assertEquals(wrongPassword(), shown);
		}
		assertEquals(wrongPassword(), seen.get(0));
		assertEquals("wrong entries on this screen are counted like every "
				+ "other wallet password entry", tooMany(),
				seen.get(seen.size() - 1));
		assertNull("the right password is refused while the limit holds",
				ask(true, WALLET));
		assertEquals(tooMany(), error());
		assertNull(vm.getWalletKeyReveal().getValue());
	}

	@Test
	public void aWalletWithoutItsOwnPasswordAsksForTheSectionSecret()
			throws Exception {
		start(null, true);
		assertNull(ask(false, "not-the-one"));
		assertNotNull(error());
		assertNull(vm.getWalletKeyReveal().getValue());
		VaultViewModel.KeyReveal r = ask(false, SECTION);
		assertNotNull(r);
		assertNotNull(r.keys);
		assertTrue(text(r.keys, WalletKeys.Kind.BTC_ACCOUNT_KEY)
				.startsWith("zprv"));
		vm.releaseKeys(r.keys);
	}

	@Test
	public void wrongSectionSecretsAreCountedToo() throws Exception {
		start(null, true);
		String last = null;
		for (int i = 0; i < 10 && !tooMany().equals(last); i++) {
			assertNull(ask(false, "not-the-one"));
			last = error();
			assertNotNull(last);
		}
		assertEquals(tooMany(), last);
		assertNull(ask(false, SECTION));
		assertEquals(tooMany(), error());
	}

	@Test
	public void aWalletWithoutPasswordIsNotOpenedByAnyTypedWalletPassword()
			throws Exception {
		start(null, true);
		assertNull(ask(true, "anything"));
		assertEquals(wrongPassword(), error());
		assertNull(vm.getWalletKeyReveal().getValue());
	}

	@Test
	public void theSectionSecretDoesNotReplaceAWalletPassword()
			throws Exception {
		start(WALLET, true);
		assertNull(ask(false, SECTION));
		assertEquals(wrongPassword(), error());
		assertNull(vm.getWalletKeyReveal().getValue());
	}

	@Test
	public void aWalletThatIsNotOpenGetsThePlainNotAvailableAnswer()
			throws Exception {
		start(WALLET, false);
		VaultViewModel.KeyReveal r = ask(true, WALLET);
		assertNotNull(r);
		assertNull("there is no open wallet to compare the address with",
				r.keys);
		assertFalse(vm.claimKeys(r));
	}

	@Test
	public void aVaultLockWipesKeysNoScreenHasTaken() throws Exception {
		start(WALLET, true);
		VaultViewModel.KeyReveal r = ask(true, WALLET);
		assertNotNull(r);
		assertNotNull(r.keys);
		lockVault();
		settle();
		assertWiped(r.keys);
		assertNull(vm.getWalletKeyReveal().getValue());
		assertFalse(vm.claimKeys(r));
	}

	@Test
	public void aVaultLockWipesKeysThatAreBeingShown() throws Exception {
		start(WALLET, true);
		VaultViewModel.KeyReveal r = ask(true, WALLET);
		assertNotNull(r);
		assertTrue(vm.claimKeys(r));
		lockVault();
		assertWiped(r.keys);
	}

	@Test
	public void clearingSensitiveMemoryWipesTheKeys() throws Exception {
		start(WALLET, true);
		VaultViewModel.KeyReveal r = ask(true, WALLET);
		assertNotNull(r);
		assertTrue(vm.claimKeys(r));
		vm.clearSensitiveMemory();
		settle();
		assertWiped(r.keys);
		assertNull(vm.getWalletKeyReveal().getValue());
		assertFalse(vm.claimKeys(r));
	}

	@Test
	public void closingTheSectionWipesTheKeysAndRefusesTheClaim()
			throws Exception {
		start(WALLET, true);
		VaultViewModel.KeyReveal r = ask(true, WALLET);
		assertNotNull(r);
		vm.resetWalletSession();
		settle();
		assertWiped(r.keys);
		assertFalse(vm.claimKeys(r));
	}

	@Test
	public void leavingTheWalletScreenWipesTheKeysWithThePhrase()
			throws Exception {
		start(WALLET, true);
		VaultViewModel.KeyReveal r = ask(true, WALLET);
		assertNotNull(r);
		assertTrue(vm.claimKeys(r));
		vm.forgetSeedReveals();
		assertWiped(r.keys);
		assertNull(vm.getWalletKeyReveal().getValue());
	}

	@Test
	public void aKeyReadAfterTheSectionClosedIsNeverPublished()
			throws Exception {
		start(WALLET, true);
		Field f = VaultViewModel.class.getDeclaredField("CRYPTO_EXECUTOR");
		f.setAccessible(true);
		Executor crypto = (Executor) f.get(null);
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		crypto.execute(() -> {
			entered.countDown();
			try {
				go.await(60, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		assertTrue(entered.await(60, TimeUnit.SECONDS));
		vm.revealAccountKey(walletId, true, WALLET.toCharArray());
		vm.forgetSeedReveals();
		go.countDown();
		settle();
		assertNull("a key asked before the close is not published",
				vm.getWalletKeyReveal().getValue());
	}

	@Test
	public void closingTheWalletWipesTheKeysAndTheirEvent() throws Exception {
		start(WALLET, true);
		VaultViewModel.KeyReveal r = ask(true, WALLET);
		assertNotNull(r);
		assertNotNull(r.keys);
		assertTrue(vm.claimKeys(r));
		vm.closeBtcWallet();
		assertWiped(r.keys);
		assertNull(vm.getWalletKeyReveal().getValue());
		assertFalse(vm.claimKeys(r));
	}

	@Test
	public void closingTheWalletWipesKeysNoScreenHasTaken() throws Exception {
		start(WALLET, true);
		long request = vm.revealAccountKey(walletId, true,
				WALLET.toCharArray());
		settle();
		Event<VaultViewModel.KeyReveal> ev =
				vm.getWalletKeyReveal().getValue();
		assertNotNull(ev);
		VaultViewModel.KeyReveal r = ev.getIfNotHandled();
		assertNotNull(r);
		assertEquals(request, r.request);
		assertNotNull(r.keys);
		vm.closeBtcWallet();
		assertWiped(r.keys);
		assertNull(vm.getWalletKeyReveal().getValue());
	}

	@Test
	public void aKeyAskedBeforeTheWalletClosedIsNeverPublished()
			throws Exception {
		start(WALLET, true);
		Field f = VaultViewModel.class.getDeclaredField("CRYPTO_EXECUTOR");
		f.setAccessible(true);
		Executor crypto = (Executor) f.get(null);
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		crypto.execute(() -> {
			entered.countDown();
			try {
				go.await(60, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		assertTrue(entered.await(60, TimeUnit.SECONDS));
		vm.revealAccountKey(walletId, true, WALLET.toCharArray());
		vm.closeBtcWallet();
		go.countDown();
		settle();
		assertNull("an answer for a wallet that was closed meanwhile is "
				+ "dropped, also the plain not available one",
				vm.getWalletKeyReveal().getValue());
	}

	@Test
	public void theWalletScreenTakesOnlyTheKeyItAskedFor() throws Exception {
		String s = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/vault/ui/"
						+ "VaultWalletFragment.java")), StandardCharsets.UTF_8)
				.replaceAll("\\s+", " ");
		assertTrue(s.contains("String asked = keyAskedWallet; "
				+ "if (keyAsked == 0 || reveal.request != keyAsked "
				+ "|| asked == null || !asked.equals(openWalletId)) "
				+ "{ viewModel.releaseKeys(reveal.keys); return; } "
				+ "keyAsked = 0; keyAskedWallet = null; "
				+ "if (reveal.keys == null) { "
				+ "track(WalletKeyScreen.unavailable(requireContext(), "
				+ "WalletCoin.BTC)).show(); return; } "
				+ "if (viewModel.claimKeys(reveal)) "
				+ "showKeyScreen(reveal.keys);"));
		assertTrue(s.contains(".onSubmit(entry -> { "
				+ "if (!id.equals(openWalletId)) { entry.wipe(); return; } "
				+ "keyAskedWallet = id; "
				+ "keyAsked = viewModel.revealAccountKey(id, guarded, "
				+ "entry.password); })"));
		assertTrue(s.contains("closeKeyScreen(); "
				+ "WalletKeyScreen[] opened = new WalletKeyScreen[1]; "
				+ "opened[0] = WalletKeyScreen.openOver(this, "
				+ "openWalletTitle(), keys, viewModel::walletSessionValid, "
				+ "() -> { viewModel.releaseKeys(keys); "
				+ "if (keyScreen == opened[0]) keyScreen = null; }); "
				+ "keyScreen = opened[0];"));
		assertTrue(s.contains("private void closeKeyScreen() { keyAsked = 0; "
				+ "keyAskedWallet = null; WalletKeyScreen shown = keyScreen; "
				+ "keyScreen = null; "
				+ "if (shown != null) shown.dialog.dismiss(); }"));
		assertTrue("leaving the wallet closes its key screen and forgets "
				+ "what was asked", s.contains("private void backToList() { "
				+ "closeKeyScreen(); closeSwapScreens(); stopPolling(); "
				+ "viewModel.closeBtcWallet(); openWalletId = null;"));
		assertTrue(s.contains("super.onDestroyView(); keyAsked = 0; "
				+ "keyAskedWallet = null; keyScreen = null;"));
		assertTrue("the row sits directly under the recovery phrase row",
				s.contains("sheet.action(R.drawable.ic_backup, "
						+ "R.string.wallet_settings_backup, this::showBackup); "
						+ "sheet.action(R.drawable.ic_key, "
						+ "R.string.key13_row_key, this::showPrivateKey);"));
	}
}
