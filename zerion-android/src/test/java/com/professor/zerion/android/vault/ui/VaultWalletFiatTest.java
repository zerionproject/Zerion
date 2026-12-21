package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.PriceAge;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.ui.VaultViewModelRig.settle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, qualifiers = "en")
public class VaultWalletFiatTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String RATES = "{\"EUR\":61000.0,\"USD\":66000.0}";

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private final AtomicInteger requests = new AtomicInteger();

	private VaultViewModel.PriceSource counting() {
		return (port, tag) -> {
			requests.incrementAndGet();
			return BtcPrice.Rates.fromJson(RATES);
		};
	}

	@Test
	public void fiatValueIsOnAtFirstAndTheChoiceIsStored() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.usePriceSource(counting());
		vm.loadShowFiat();
		settle();
		assertEquals(Boolean.TRUE, vm.getShowFiat().getValue());
		assertFalse(rig.settings().has("showFiat"));

		vm.saveShowFiat(false);
		settle();
		assertEquals(Boolean.FALSE, vm.getShowFiat().getValue());
		assertFalse(rig.settings().getBoolean("showFiat"));
		assertEquals(0, requests.get());

		VaultViewModel next = rig.newModel();
		next.loadShowFiat();
		settle();
		assertEquals(Boolean.FALSE, next.getShowFiat().getValue());
	}

	@Test
	public void noPriceIsRequestedOrReadBackWhileFiatValueIsOff()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		JSONObject o = new JSONObject();
		o.put("priceRates", RATES);
		o.put("priceAt", System.currentTimeMillis());
		o.put("showFiat", false);
		rig.writeSettings(o);
		VaultViewModel vm = rig.newModel();
		vm.usePriceSource(counting());
		vm.loadCachedPrice();
		vm.loadPrice();
		settle();
		assertEquals(0, requests.get());
		assertNull(vm.getBtcRates().getValue());
	}

	@Test
	public void thePriceIsRequestedWhileFiatValueIsOn() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.usePriceSource(counting());
		vm.loadPrice();
		settle();
		assertEquals(1, requests.get());
		BtcPrice.Rates r = vm.getBtcRates().getValue();
		assertNotNull(r);
		assertEquals(61000.0, r.eur, 0);
		assertTrue(rig.settings().getString("priceRates").contains("61000"));
	}

	@Test
	public void switchingOffDropsThePriceAndStopsLaterRequests()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.usePriceSource(counting());
		vm.loadPrice();
		settle();
		assertNotNull(vm.getBtcRates().getValue());

		vm.saveShowFiat(false);
		settle();
		assertNull(vm.getBtcRates().getValue());
		vm.loadCachedPrice();
		vm.loadPrice();
		settle();
		assertEquals(1, requests.get());
		assertNull(vm.getBtcRates().getValue());
	}

	@Test
	public void switchingOnLoadsThePriceAgain() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		rig.writeSettings(new JSONObject().put("showFiat", false));
		VaultViewModel vm = rig.newModel();
		vm.usePriceSource(counting());
		vm.saveShowFiat(true);
		settle();
		assertEquals(Boolean.TRUE, vm.getShowFiat().getValue());
		assertTrue(rig.settings().getBoolean("showFiat"));
		assertEquals(1, requests.get());
		BtcPrice.Rates r = vm.getBtcRates().getValue();
		assertNotNull(r);
		assertEquals(66000.0, r.usd, 0);
	}

	@Test
	public void aWeekOldStoredPriceIsShownAsOldAndNeverCountsForASend()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		long now = System.currentTimeMillis();
		long weekAgo = now - 7L * 24L * 60L * 60L * 1000L;
		JSONObject o = new JSONObject();
		o.put("priceRates", RATES);
		o.put("priceAt", weekAgo);
		rig.writeSettings(o);
		VaultViewModel vm = rig.newModel();
		vm.loadCachedPrice();
		settle();
		BtcPrice.Rates old = vm.getBtcRates().getValue();
		assertNotNull(old);
		assertEquals(Boolean.TRUE, vm.getPriceStale().getValue());
		assertEquals(weekAgo, vm.priceAt(old));
		assertNull(PriceAge.forSend(true, old, vm.priceAt(old), now));
		assertNull(VaultWalletFragment.fiatAbout(true, 1_000_000L, "USD",
				PriceAge.forSend(true, old, vm.priceAt(old), now)));

		vm.usePriceSource(counting());
		vm.loadPrice();
		settle();
		BtcPrice.Rates fresh = vm.getBtcRates().getValue();
		assertNotNull(fresh);
		assertEquals(0, vm.priceAt(old));
		long at = vm.priceAt(fresh);
		assertTrue(at >= now);
		assertNotNull(PriceAge.forSend(true, fresh, at, at));
		assertEquals("≈ 660.00 USD", VaultWalletFragment.fiatAbout(true,
				1_000_000L, "USD", PriceAge.forSend(true, fresh, at, at)));
		assertNull(PriceAge.forSend(true, fresh, at,
				at + PriceAge.SEND_MAX_AGE_MS + 1));
	}

	@Test
	public void aStoredPriceOfAFewMinutesCountsForASend() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		long now = System.currentTimeMillis();
		JSONObject o = new JSONObject();
		o.put("priceRates", RATES);
		o.put("priceAt", now - 5L * 60L * 1000L);
		rig.writeSettings(o);
		VaultViewModel vm = rig.newModel();
		vm.loadCachedPrice();
		settle();
		BtcPrice.Rates r = vm.getBtcRates().getValue();
		assertNotNull(r);
		assertEquals(Boolean.FALSE, vm.getPriceStale().getValue());
		assertNotNull(PriceAge.forSend(true, r, vm.priceAt(r), now));
		assertEquals(0, vm.priceAt(BtcPrice.Rates.fromJson(RATES)));
		assertEquals(0, vm.priceAt(null));
	}

	@Test
	public void aPriceThatArrivesAfterSwitchingOffIsNotKept()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		vm.usePriceSource((port, tag) -> {
			requests.incrementAndGet();
			try {
				rig.writeSettings(new JSONObject().put("showFiat", false));
			} catch (Exception e) {
				throw new IOException(e);
			}
			return BtcPrice.Rates.fromJson(RATES);
		});
		vm.loadPrice();
		settle();
		assertEquals(1, requests.get());
		assertNull(vm.getBtcRates().getValue());
		assertFalse(rig.settings().has("priceRates"));
	}

	@Test
	public void theBalanceCardSaysWhereToTurnFiatValueOn() {
		Context ctx = ApplicationProvider.getApplicationContext();
		TextView line = new TextView(ctx);
		VaultWalletFragment.showFiatLine(line, false, "12.00 EUR");
		assertEquals(ctx.getString(R.string.wallet_fiat_off),
				line.getText().toString());
		assertTrue(line.getText().toString().contains("wallet settings"));
		assertTrue(line.getMaxLines() > 1);

		VaultWalletFragment.showFiatLine(line, true, "12.00 EUR");
		assertEquals("12.00 EUR", line.getText().toString());
		assertEquals(1, line.getMaxLines());
	}
}
