package com.professor.zerion.android.vault.ui;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.ui.VaultViewModelRig.settle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, qualifiers = "en")
public class BtcPriceJumpWiringTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String KNOWN = "{\"EUR\":61000.0,\"USD\":66000.0}";
	private static final String LOW = "{\"EUR\":61500.0,\"USD\":660.0}";

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	@Test
	public void aPriceFarBelowTheLastOneIsNotShownOrUsedForTyping()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		JSONObject o = new JSONObject();
		o.put("priceRates", KNOWN);
		o.put("priceAt", System.currentTimeMillis() - 60L * 60L * 1000L);
		rig.writeSettings(o);
		VaultViewModel vm = rig.newModel();
		vm.usePriceSource((port, tag) -> BtcPrice.Rates.fromJson(LOW));
		vm.loadPrice();
		settle();
		BtcPrice.Rates shown = vm.getBtcRates().getValue();
		assertNotNull(shown);
		assertFalse(shown.has("USD"));
		assertEquals(61500.0, shown.eur, 0);
		assertEquals(-1, BtcAmountText.toSats(BtcAmountText.UNIT_USD, "50",
				shown));
		assertTrue(BtcAmountText.toSats(BtcAmountText.UNIT_EUR, "50", shown)
				> 0);
		BtcPrice.Rates stored = BtcPrice.Rates.fromJson(
				rig.settings().getString("priceRates"));
		assertFalse(stored.has("USD"));
		assertTrue(stored.has("EUR"));
	}

	@Test
	public void anOrdinaryMoveIsShownAsBefore() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		JSONObject o = new JSONObject();
		o.put("priceRates", KNOWN);
		o.put("priceAt", System.currentTimeMillis() - 60L * 60L * 1000L);
		rig.writeSettings(o);
		VaultViewModel vm = rig.newModel();
		vm.usePriceSource((port, tag) -> BtcPrice.Rates.fromJson(
				"{\"EUR\":60000.0,\"USD\":70000.0}"));
		vm.loadPrice();
		settle();
		BtcPrice.Rates shown = vm.getBtcRates().getValue();
		assertNotNull(shown);
		assertEquals(70000.0, shown.usd, 0);
		assertEquals(60000.0, shown.eur, 0);
	}
}
