package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletPasswordRulesTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final String RIGHT = "wallet own pass";
	private static final String SCREENS =
			"src/main/java/com/professor/zerion/android/vault/ui/";

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private final Context ctx = ApplicationProvider.getApplicationContext();

	private static String said(VaultViewModel vm) throws Exception {
		VaultViewModelRig.settle();
		Event<String> e = vm.getWalletError().getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	private static int count(String text, String part) {
		int n = 0;
		for (int at = text.indexOf(part); at >= 0;
				at = text.indexOf(part, at + part.length())) {
			n++;
		}
		return n;
	}

	private static String source(String file) throws Exception {
		return new String(Files.readAllBytes(Paths.get(SCREENS + file)),
				StandardCharsets.UTF_8);
	}

	@Test
	public void aWrongBitcoinWalletPasswordIsDelayedWithThePinText()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		String id = rig.store.createWallet(WalletCoin.BTC, "Own",
				WORDS.toCharArray(), RIGHT.toCharArray());
		String wrong = ctx.getString(R.string.wallet_wrong_password);
		String wait = ctx.getString(R.string.wallet_auth_too_many);

		for (int i = 0; i < 3; i++) {
			vm.revealSeed(id, "wallet own pasz".toCharArray());
			assertEquals(wrong, said(vm));
		}
		vm.revealSeed(id, RIGHT.toCharArray());
		assertEquals(wait, said(vm));
		vm.renameBtcWallet(id, "Other", RIGHT.toCharArray());
		assertEquals(wait, said(vm));
		assertTrue(rig.store.passwordThrottled(id));

		ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
		vm.revealSeed(id, RIGHT.toCharArray());
		assertNull(said(vm));
		assertFalse(rig.store.passwordThrottled(id));
	}

	@Test
	public void aDelayedBitcoinWalletPasswordForASwapDestinationIsSaidAsADelay()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		String id = rig.store.createWallet(WalletCoin.BTC, "Own",
				WORDS.toCharArray(), RIGHT.toCharArray());
		rig.unlockWalletSection(vm, "section secret");
		String wrong = ctx.getString(R.string.wallet_wrong_password);
		String wait = ctx.getString(R.string.wallet_auth_too_many);

		for (int i = 0; i < 3; i++) {
			vm.bitcoinSwapDestination(id, "wallet own pasz".toCharArray());
			assertEquals(wrong, destinationError(vm));
		}
		assertTrue(vm.walletPasswordThrottled(id));
		vm.bitcoinSwapDestination(id, RIGHT.toCharArray());
		String delayed = destinationError(vm);
		assertEquals(wait, delayed);
		assertEquals(wait, EthSwapScreens.destinationError(ctx, delayed,
				null));

		ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
		vm.bitcoinSwapDestination(id, RIGHT.toCharArray());
		assertNull(destinationError(vm));
		assertFalse(vm.walletPasswordThrottled(id));
	}

	private static String destinationError(VaultViewModel vm)
			throws Exception {
		VaultViewModelRig.settle();
		Event<VaultViewModel.BtcSwapDestination> e =
				vm.getBtcSwapDestination().getValue();
		VaultViewModel.BtcSwapDestination d =
				e == null ? null : e.getIfNotHandled();
		return d == null ? "none" : d.error;
	}

	@Test
	public void aShortBitcoinWalletPasswordIsRefusedWithTheFloorText()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		String tooShort = ctx.getString(R.string.uw_too_short_password);

		vm.createBtcWallet("Short", "12345".toCharArray());
		assertEquals(tooShort, said(vm));
		vm.importBtcWallet("Short", WORDS.toCharArray(),
				"12345".toCharArray());
		assertEquals(tooShort, said(vm));
		assertEquals(0, rig.store.listWallets().size());

		String id = rig.store.createWallet(WalletCoin.BTC, "Own",
				WORDS.toCharArray(), RIGHT.toCharArray());
		vm.changeBtcWalletPassword(id, "Own", RIGHT.toCharArray(),
				"12345".toCharArray());
		assertEquals(tooShort, said(vm));
		WalletRecord kept = rig.store.listWallets().get(0);
		assertEquals(id, kept.id);
		assertEquals(WORDS, new String(rig.store.loadMnemonicChars(id,
				RIGHT.toCharArray())));
	}

	@Test
	public void everyScreenThatSetsAWalletPasswordChecksTheFloor()
			throws Exception {
		String check = ".passwordTooShort(";
		String text = "R.string.uw_too_short_password";
		assertEquals(2, count(source("VaultWalletFragment.java"), check));
		assertEquals(2, count(source("VaultWalletFragment.java"), text));
		assertEquals(2, count(source("XmrWalletFragment.java"), check));
		assertEquals(2, count(source("XmrWalletFragment.java"), text));
		assertEquals(3, count(source("EthWalletFragment.java"), check));
		assertEquals(3, count(source("EthWalletFragment.java"), text));
		assertEquals(1, count(source("EthWalletDetailFragment.java"), check));
		assertEquals(1, count(source("EthWalletDetailFragment.java"), text));
		assertEquals(WalletStore.MIN_PASSWORD,
				WalletPasswordScreen.MIN_PASSWORD);
	}

	@Test
	public void aDelayedWalletPasswordIsSaidWithThePinText() {
		String wait = ctx.getString(R.string.wallet_auth_too_many);
		assertEquals(wait,
				WalletSecretText.walletWrong(ctx, "Savings", true));
		assertEquals(WalletSecretText.walletWrong(ctx, "Savings"),
				WalletSecretText.walletWrong(ctx, "Savings", false));

		WalletSecretAsk ask = new WalletSecretAsk();
		ask.wallet("Savings");
		assertEquals(wait, ask.wrong(ctx, WalletCoin.ETH, true, false, true));
		ask.both("Savings");
		assertEquals(wait, ask.wrong(ctx, WalletCoin.ETH, true, false, true));
		ask.section();
		assertEquals(WalletSecretText.sectionWrong(ctx, WalletCoin.ETH, true),
				ask.wrong(ctx, WalletCoin.ETH, true, false, true));
		ask.wallet("Savings");
		assertEquals(WalletSecretText.walletWrong(ctx, "Savings"),
				ask.wrong(ctx, WalletCoin.ETH, true, false, false));
	}

	@Test
	public void aToastSaysAWrongPasswordWithoutTheWalletName() {
		WalletSecretAsk ask = new WalletSecretAsk();
		ask.wallet("Savings");
		assertEquals(ctx.getString(R.string.wallet_wrong_password),
				ask.wrongUnnamed(ctx, WalletCoin.ETH, false, false, false));
		ask.both("Savings");
		assertEquals(ctx.getString(R.string.uw_section_wrong),
				ask.wrongUnnamed(ctx, WalletCoin.ETH, false, false, false));
		ask.both("Savings");
		assertTrue(ask.wrong(ctx, WalletCoin.ETH, false, false, false)
				.contains("Savings"));
	}
}
