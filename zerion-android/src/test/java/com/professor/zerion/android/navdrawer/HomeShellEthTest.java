package com.professor.zerion.android.navdrawer;

import com.professor.zerion.android.vault.ui.EthWalletDetailFragment;
import com.professor.zerion.android.vault.ui.EthWalletFragment;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class HomeShellEthTest {

	@Test
	public void ethereumScreensShowOnlyTheirOwnHeader() {
		assertTrue(HomeShellRules.bringsOwnHeader(EthWalletFragment.TAG));
		assertTrue(HomeShellRules.bringsOwnHeader(EthWalletDetailFragment.TAG));
		assertEquals(0, HomeShellRules.vaultSectionTitle(EthWalletFragment.TAG));
	}

	@Test
	public void ethereumScreensCloseWhenTheVaultLocks() {
		assertTrue(HomeShellRules.leavesWhenVaultLocks(true, true, false,
				EthWalletFragment.TAG));
		assertTrue(HomeShellRules.leavesWhenVaultLocks(true, true, false,
				EthWalletDetailFragment.TAG));
	}
}
