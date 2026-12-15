package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class XmrReceiveLabelStorageTest {

	private final InMemoryVault vault;
	private final WalletStore store;

	public XmrReceiveLabelStorageTest() throws Exception {
		vault = new InMemoryVault();
		store = new WalletStore(vault.manager);
	}

	private boolean anyVaultItemHolds(String text) {
		for (VaultItem item : vault.list()) {
			String content = new String(vault.raw(item.id),
					StandardCharsets.UTF_8);
			if (content.contains(text) || item.name.contains(text)) {
				return true;
			}
		}
		return false;
	}

	@Test
	public void aLabelIsKeptPerWalletAndAddressInsideTheVault()
			throws Exception {
		new XmrReceiveJsonStore(store, "walletA").putLabel(3, "Ferry fund");
		new XmrReceiveJsonStore(store, "walletB").putLabel(3, "Rent");
		assertEquals("Ferry fund",
				new XmrReceiveJsonStore(store, "walletA").getLabel(3));
		assertEquals("Rent",
				new XmrReceiveJsonStore(store, "walletB").getLabel(3));
		assertNull(new XmrReceiveJsonStore(store, "walletA").getLabel(4));
		assertTrue(anyVaultItemHolds("Ferry fund"));
		for (VaultItem item : vault.list()) {
			assertEquals(VaultItem.ItemType.WALLET, item.type);
			assertFalse("a label never becomes an item name",
					item.name.contains("Ferry fund"));
		}
	}

	@Test
	public void wipingTheVaultItemsLeavesNoLabel() throws Exception {
		new XmrReceiveJsonStore(store, "walletA").putLabel(1, "Ferry fund");
		assertTrue(anyVaultItemHolds("Ferry fund"));
		for (VaultItem item : vault.list()) vault.manager.deleteItem(item.id);
		assertEquals(0, vault.size());
		assertNull(new XmrReceiveJsonStore(store, "walletA").getLabel(1));
		assertFalse(anyVaultItemHolds("Ferry fund"));
	}

	@Test
	public void clearingALabelRemovesItsText() throws Exception {
		XmrReceiveJsonStore s = new XmrReceiveJsonStore(store, "walletA");
		s.putLabel(1, "Ferry fund");
		s.putLabel(1, null);
		assertNull(s.getLabel(1));
		assertFalse(anyVaultItemHolds("Ferry fund"));
	}
}
