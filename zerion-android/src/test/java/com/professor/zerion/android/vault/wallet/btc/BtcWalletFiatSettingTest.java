package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BtcWalletFiatSettingTest {

	private final WalletStore store;
	private final BtcWalletSettings settings;

	public BtcWalletFiatSettingTest() throws Exception {
		store = new WalletStore(new InMemoryVault().manager);
		settings = new BtcWalletSettings(store);
	}

	@Test
	public void fiatValueIsShownUntilItIsSwitchedOff() throws Exception {
		assertNull(settings.readIfPresent());
		assertTrue(settings.showFiat());
		settings.saveCurrency("USD");
		assertTrue(settings.showFiat());

		assertTrue(settings.saveShowFiat(false));
		assertFalse(settings.showFiat());
		assertEquals("showFiat", BtcWalletSettings.SHOW_FIAT);
		assertFalse(settings.read().getBoolean("showFiat"));
		assertEquals("USD", settings.currency());

		assertTrue(settings.saveShowFiat(true));
		assertTrue(settings.showFiat());
		assertTrue(settings.read().getBoolean("showFiat"));
	}

	@Test
	public void theChoiceIsKeptInTheSameDocumentAsTheCurrency()
			throws Exception {
		settings.saveShowFiat(false);
		BtcWalletSettings again = new BtcWalletSettings(store);
		assertFalse(again.showFiat());
		again.saveCurrency("GBP");
		assertFalse(settings.showFiat());
		assertEquals("GBP", settings.currency());
	}

	@Test
	public void settingsThatCannotBeReadCountAsOff() throws Exception {
		store.writeSettings("{broken");
		assertFalse(settings.showFiat());
	}
}
