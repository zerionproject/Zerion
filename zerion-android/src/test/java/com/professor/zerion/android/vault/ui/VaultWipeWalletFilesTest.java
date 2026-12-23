package com.professor.zerion.android.vault.ui;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletFileWiper;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultWipeWalletFilesTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private final List<String> order = new ArrayList<>();

	private VaultViewModel model(VaultViewModelRig rig, boolean filesGone)
			throws Exception {
		doAnswer(a -> {
			order.add("vault");
			return null;
		}).when(rig.vault.manager).wipeVault();
		WalletFileWiper wiper = () -> {
			order.add("wallets");
			return filesGone;
		};
		return new VaultViewModel(rig.app, rig.vault.manager, Runnable::run,
				rig.store, rig.gate, () -> {
					order.add("resolved");
					return wiper;
				});
	}

	@Test
	public void aVaultWipeRemovesTheWalletFilesFirst() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = model(rig, true);
		vm.wipeVault("vault password 4&Rt".toCharArray());
		VaultViewModelRig.settle();
		assertEquals(java.util.Arrays.asList("resolved", "wallets", "vault"),
				order);
		assertEquals(VaultViewModel.VaultState.NOT_CREATED,
				vm.getVaultState().getValue());
	}

	@Test
	public void openingTheVaultDoesNotTouchTheWalletFiles()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		model(rig, true);
		VaultViewModelRig.settle();
		assertEquals(java.util.Collections.emptyList(), order);
	}

	@Test
	public void aVaultWipeStopsWhenWalletFilesRemain() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = model(rig, false);
		VaultViewModel.VaultState before = vm.getVaultState().getValue();
		vm.wipeVault("vault password 4&Rt".toCharArray());
		VaultViewModelRig.settle();
		assertEquals(java.util.Arrays.asList("resolved", "wallets"), order);
		verify(rig.vault.manager, never()).wipeVault();
		assertEquals(before, vm.getVaultState().getValue());
	}
}
