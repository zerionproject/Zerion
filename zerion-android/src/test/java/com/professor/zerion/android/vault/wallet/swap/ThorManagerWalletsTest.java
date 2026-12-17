package com.professor.zerion.android.vault.wallet.swap;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ThorManagerWalletsTest {

	@Test
	public void closingTheSectionAtTheManagerReachesTheListenerUntilItIsRemoved()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		EthWalletManager manager = new EthWalletManager(vault.manager,
				new WalletStore(vault.manager), () -> 0);
		ThorSwapService.Wallets wallets =
				ThorSwapService.managerWallets(manager);
		AtomicInteger closed = new AtomicInteger();
		Runnable listener = closed::incrementAndGet;
		assertFalse(wallets.sectionOpen());
		manager.lockSection();
		assertEquals(0, closed.get());
		wallets.addSectionClosedListener(listener);
		manager.lockSection();
		assertEquals(1, closed.get());
		manager.lockSection();
		assertEquals(2, closed.get());
		wallets.removeSectionClosedListener(listener);
		manager.lockSection();
		assertEquals(2, closed.get());
	}
}
