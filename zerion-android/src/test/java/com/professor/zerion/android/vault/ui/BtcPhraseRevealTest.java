package com.professor.zerion.android.vault.ui;

import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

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
public class BtcPhraseRevealTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String SECTION = "section-pass";

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private VaultViewModelRig rig;
	private VaultViewModel vm;
	private String walletId;

	private void open() throws Exception {
		rig = new VaultViewModelRig();
		vm = rig.newModel();
		rig.unlockWalletSection(vm, SECTION);
		walletId = rig.createWallet(vm, "first");
		VaultViewModel.SeedReveal created = shown();
		assertNotNull(created);
		vm.releaseSeed(created.words);
	}

	private VaultViewModel.SeedReveal shown() {
		Event<VaultViewModel.SeedReveal> ev =
				vm.getWalletSeedReveal().getValue();
		return ev == null ? null : ev.getIfNotHandled();
	}

	private VaultViewModel.SeedReveal reveal() throws Exception {
		long request = vm.revealSeed(walletId, null);
		settle();
		VaultViewModel.SeedReveal r = shown();
		assertNotNull(r);
		assertEquals("the phrase carries the request that asked for it",
				request, r.request);
		assertEquals(24, new String(r.words).split(" ").length);
		return r;
	}

	private void lockVault() {
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
	}

	@Test
	public void eachRequestHasItsOwnNumberAndThePhraseIsHandedOverOnce()
			throws Exception {
		open();
		VaultViewModel.SeedReveal first = reveal();
		assertNull("the phrase is handed over once", shown());
		assertTrue(vm.claimSeed(first));
		vm.releaseSeed(first.words);
		assertArrayEquals(new char[first.words.length], first.words);
		VaultViewModel.SeedReveal second = reveal();
		assertNotEquals(first.request, second.request);
		vm.releaseSeed(second.words);
		assertFalse("a released phrase cannot be taken", vm.claimSeed(second));
	}

	@Test
	public void aVaultLockWipesAPhraseNoScreenHasTaken() throws Exception {
		open();
		VaultViewModel.SeedReveal r = reveal();
		lockVault();
		settle();
		assertArrayEquals("the phrase is wiped by the lock",
				new char[r.words.length], r.words);
		assertNull(vm.getWalletSeedReveal().getValue());
		assertFalse(vm.claimSeed(r));
	}

	@Test
	public void aVaultLockWipesAPhraseThatIsBeingShown() throws Exception {
		open();
		VaultViewModel.SeedReveal r = reveal();
		assertTrue(vm.claimSeed(r));
		lockVault();
		assertArrayEquals(new char[r.words.length], r.words);
	}

	@Test
	public void clearingSensitiveMemoryWipesAnUntakenPhrase() throws Exception {
		open();
		VaultViewModel.SeedReveal r = reveal();
		vm.clearSensitiveMemory();
		settle();
		assertArrayEquals(new char[r.words.length], r.words);
		assertNull(vm.getWalletSeedReveal().getValue());
		assertFalse(vm.claimSeed(r));
	}

	@Test
	public void closingTheSectionWipesAnUntakenPhraseAndRefusesTheClaim()
			throws Exception {
		open();
		VaultViewModel.SeedReveal r = reveal();
		vm.resetWalletSession();
		settle();
		assertArrayEquals(new char[r.words.length], r.words);
		assertFalse(vm.claimSeed(r));
	}

	@Test
	public void aPhraseReadAfterTheSectionClosedIsNeverPublished()
			throws Exception {
		open();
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
		vm.revealSeed(walletId, null);
		vm.forgetSeedReveals();
		go.countDown();
		settle();
		assertNull("a phrase asked before the close is not published",
				vm.getWalletSeedReveal().getValue());
	}

	@Test
	public void theWalletScreenTakesOnlyThePhraseItAskedFor() throws Exception {
		String s = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/vault/ui/"
						+ "VaultWalletFragment.java")), StandardCharsets.UTF_8)
				.replaceAll("\\s+", " ");
		assertTrue(s.contains("if (seedAsked == 0 || reveal.request != seedAsked) "
				+ "{ viewModel.releaseSeed(reveal.words); return; } "
				+ "seedAsked = 0; "
				+ "if (viewModel.claimSeed(reveal)) showSeedDialog(reveal.words);"));
		assertTrue(s.contains("seedAsked = viewModel.createBtcWallet(n, pw);"));
		assertTrue(s.contains(".onSubmit(entry -> seedAsked = "
				+ "viewModel.revealSeed(id, entry.password))"));
		assertTrue(s.contains("if (!requireActivity().isChangingConfigurations()) "
				+ "{ seedAsked = 0; viewModel.forgetSeedReveals(); }"));
		assertTrue(s.contains("() -> viewModel.releaseSeed(seed));"));
	}
}
