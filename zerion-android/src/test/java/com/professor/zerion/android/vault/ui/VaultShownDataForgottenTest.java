package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.android.vault.crypto.ProtectedNoteCodec;
import com.professor.zerion.android.vault.model.VaultItem;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.ui.VaultViewModelRig.settle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultShownDataForgottenTest {

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private static byte[] bytes(String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}

	private static void lock(VaultViewModelRig rig) {
		rig.vault.unlocked = false;
		rig.vault.runLockListeners();
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void plainNotesGetAPreviewAndProtectedNotesNever()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultItem plain = rig.vault.manager.addItem(VaultItem.ItemType.NOTE,
				"Shopping", bytes("Buy milk\nand bread"));
		VaultItem marked = rig.vault.manager.addItem(VaultItem.ItemType.NOTE,
				ProtectedNoteCodec.TITLE_PREFIX + "Secret",
				bytes("should never be shown"));
		VaultViewModel vm = rig.newModel();
		vm.loadNotePreviews(rig.vault.list());
		settle();
		Map<String, String> shown = vm.getNotePreviews().getValue();
		assertNotNull(shown);
		assertEquals("Buy milk and bread", shown.get(plain.id));
		assertFalse(shown.containsKey(marked.id));
	}

	@Test
	public void previewsAreForgottenWhenTheVaultLocks() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		rig.vault.manager.addItem(VaultItem.ItemType.NOTE, "Shopping",
				bytes("Buy milk"));
		VaultViewModel vm = rig.newModel();
		vm.loadNotePreviews(rig.vault.list());
		settle();
		assertEquals(1, vm.getNotePreviews().getValue().size());
		lock(rig);
		assertTrue(vm.getNotePreviews().getValue().isEmpty());
	}

	@Test
	public void noPreviewIsReadFromALockedVault() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		rig.vault.manager.addItem(VaultItem.ItemType.NOTE, "Shopping",
				bytes("Buy milk"));
		VaultViewModel vm = rig.newModel();
		java.util.List<VaultItem> notes = rig.vault.list();
		rig.vault.unlocked = false;
		vm.loadNotePreviews(notes);
		settle();
		assertTrue(vm.getNotePreviews().getValue().isEmpty());
	}

	@Test
	public void aDeletedNoteLosesItsPreview() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultItem note = rig.vault.manager.addItem(VaultItem.ItemType.NOTE,
				"Shopping", bytes("Buy milk"));
		VaultViewModel vm = rig.newModel();
		vm.loadNotePreviews(rig.vault.list());
		settle();
		assertTrue(vm.getNotePreviews().getValue().containsKey(note.id));
		rig.vault.manager.deleteItem(note.id);
		vm.loadNotePreviews(rig.vault.list());
		settle();
		assertFalse(vm.getNotePreviews().getValue().containsKey(note.id));
	}

	@Test
	public void aHomeBalanceIsKeptPerCoinOnlyWhileTheWalletSectionIsOpen()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.noteHomeBalance(VaultViewModel.COIN_BTC, "0.5 BTC");
		assertNull(vm.homeBalanceNow(VaultViewModel.COIN_BTC));
		rig.unlockWalletSection(vm, "wallet-pass");
		vm.noteHomeBalance(VaultViewModel.COIN_BTC, "0.5 BTC");
		assertEquals("0.5 BTC", vm.homeBalanceNow(VaultViewModel.COIN_BTC));
		assertNull(vm.homeBalanceNow(VaultViewModel.COIN_XMR));
		vm.noteHomeBalance(VaultViewModel.COIN_XMR, "1.25 XMR");
		assertNull(vm.homeBalanceNow(VaultViewModel.COIN_XMR));
		rig.unlockMoneroSection(vm, "monero-pass");
		vm.noteHomeBalance(VaultViewModel.COIN_XMR, "1.25 XMR");
		assertEquals("1.25 XMR", vm.homeBalanceNow(VaultViewModel.COIN_XMR));
		lock(rig);
		assertNull(vm.homeBalanceNow(VaultViewModel.COIN_BTC));
		assertNull(vm.homeBalanceNow(VaultViewModel.COIN_XMR));
		assertTrue(vm.getHomeBalances().getValue().isEmpty());
	}
}
