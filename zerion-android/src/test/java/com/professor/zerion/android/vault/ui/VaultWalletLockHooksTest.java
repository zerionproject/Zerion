package com.professor.zerion.android.vault.ui;

import android.content.Intent;
import android.os.Looper;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletLockHooks;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultWalletLockHooksTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private final AtomicInteger invalidated = new AtomicInteger();
	private final WalletLockHooks.Gate gate = new WalletLockHooks.Gate() {
		@Override
		public void invalidateActive() {
			invalidated.incrementAndGet();
		}
	};

	@After
	public void tearDown() {
		WalletLockHooks.unregister(gate);
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void aVaultLockInvalidatesEveryRegisteredGate() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		rig.newModel();
		WalletLockHooks.register(gate);
		rig.vault.unlocked = false;
		rig.vault.runLockListeners();
		VaultViewModelRig.settle();
		assertTrue(invalidated.get() > 0);
	}

	@Test
	public void closingTheWalletSectionInvalidatesEveryRegisteredGate()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		WalletLockHooks.register(gate);
		vm.resetWalletSession();
		assertEquals(1, invalidated.get());
		vm.lockIfUnlocked();
		VaultViewModelRig.settle();
		assertTrue(invalidated.get() > 1);
	}

	@Test
	public void aClearedViewModelInvalidatesEveryRegisteredGate()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		WalletLockHooks.register(gate);
		Method cleared = androidx.lifecycle.ViewModel.class
				.getDeclaredMethod("onCleared");
		cleared.setAccessible(true);
		cleared.invoke(vm);
		assertTrue(invalidated.get() > 0);
	}

	private static ActivityController<VaultActivity> picker() {
		Intent i = new Intent(ApplicationProvider.getApplicationContext(),
				VaultActivity.class);
		i.putExtra(VaultActivity.EXTRA_PICKER_MODE, true);
		i.putExtra(VaultActivity.EXTRA_PICKER_TYPE,
				VaultActivity.PICKER_TYPE_GALLERY);
		ActivityController<VaultActivity> c =
				Robolectric.buildActivity(VaultActivity.class, i).setup();
		idle();
		c.get().onVaultCreated();
		idle();
		return c;
	}

	@Test
	@SuppressWarnings("unchecked")
	public void theVaultScreenInvalidatesGatesWhenItSeesTheVaultLocked()
			throws Exception {
		VaultActivity a = picker().get();
		VaultViewModel vm = new ViewModelProvider(a).get(VaultViewModel.class);
		Field f = VaultViewModel.class.getDeclaredField("vaultState");
		f.setAccessible(true);
		MutableLiveData<VaultViewModel.VaultState> state =
				(MutableLiveData<VaultViewModel.VaultState>) f.get(vm);
		state.setValue(VaultViewModel.VaultState.UNLOCKED);
		idle();
		WalletLockHooks.register(gate);
		state.setValue(VaultViewModel.VaultState.LOCKED);
		idle();
		assertTrue(invalidated.get() > 0);
	}

	@Test
	public void finishingTheVaultScreenInvalidatesEveryRegisteredGate() {
		ActivityController<VaultActivity> c = picker();
		WalletLockHooks.register(gate);
		c.get().finish();
		c.pause().stop().destroy();
		idle();
		assertTrue(invalidated.get() > 0);
	}
}
