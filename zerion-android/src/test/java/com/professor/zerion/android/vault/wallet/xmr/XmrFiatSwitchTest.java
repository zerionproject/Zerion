package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.wallet.PriceAge;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import androidx.annotation.Nullable;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class XmrFiatSwitchTest {

	@Rule
	public final InstantTaskExecutorRule rule = new InstantTaskExecutorRule();

	private final AtomicInteger requests = new AtomicInteger();
	private Settings store;
	private XmrWalletManager mgr;
	private File tmpBase;

	@Before
	public void setUp() throws Exception {
		store = new Settings();
		tmpBase = Files.createTempDirectory("xmrfiat").toFile();
		mgr = new XmrWalletManager(tmpBase, new OpenVault(), store,
				new FakeMoneroEngine(), Runnable::run);
		mgr.setTorSocksPort(9050);
		mgr.usePriceSource((port, tag) -> {
			requests.incrementAndGet();
			return new XmrPrice.Rates(150.0, 140.0);
		});
	}

	@After
	public void tearDown() {
		File[] kids = tmpBase.listFiles();
		if (kids != null) for (File k : kids) k.delete();
		tmpBase.delete();
	}

	@Test
	public void thePriceIsRequestedWhileFiatValueIsOn() throws Exception {
		mgr.loadShowFiat();
		assertEquals(Boolean.TRUE, mgr.getShowFiat().getValue());
		mgr.loadPrice();
		assertEquals(1, requests.get());
		XmrPrice.Rates r = mgr.getXmrRates().getValue();
		assertNotNull(r);
		assertEquals(150.0, r.usd, 0);
		assertTrue(new JSONObject(store.settings).has("xmrPriceRates"));
	}

	@Test
	public void noPriceIsRequestedOrReadBackWhileFiatValueIsOff()
			throws Exception {
		JSONObject o = new JSONObject();
		o.put("xmrPriceRates", new XmrPrice.Rates(150.0, 140.0).toJson());
		o.put("xmrPriceAt", System.currentTimeMillis());
		o.put("showFiat", false);
		store.settings = o.toString();
		mgr.loadShowFiat();
		assertEquals(Boolean.FALSE, mgr.getShowFiat().getValue());
		mgr.loadCachedPrice();
		mgr.loadPrice();
		assertEquals(0, requests.get());
		assertNull(mgr.getXmrRates().getValue());
	}

	@Test
	public void switchingOffDropsThePriceAndStopsLaterRequests()
			throws Exception {
		mgr.loadPrice();
		assertNotNull(mgr.getXmrRates().getValue());
		mgr.saveShowFiat(false);
		assertEquals(Boolean.FALSE, mgr.getShowFiat().getValue());
		assertFalse(new JSONObject(store.settings).getBoolean("showFiat"));
		assertNull(mgr.getXmrRates().getValue());
		mgr.loadCachedPrice();
		mgr.loadPrice();
		assertEquals(1, requests.get());
		assertNull(mgr.getXmrRates().getValue());
	}

	@Test
	public void switchingOnLoadsThePriceAgain() throws Exception {
		store.settings = new JSONObject().put("showFiat", false).toString();
		mgr.saveShowFiat(true);
		assertEquals(Boolean.TRUE, mgr.getShowFiat().getValue());
		assertTrue(new JSONObject(store.settings).getBoolean("showFiat"));
		assertEquals(1, requests.get());
		assertNotNull(mgr.getXmrRates().getValue());
	}

	@Test
	public void aFetchedPriceCarriesItsTimeAndAnOldOneNeverCountsForASend()
			throws Exception {
		long before = System.currentTimeMillis();
		mgr.loadPrice();
		XmrPrice.Rates r = mgr.getXmrRates().getValue();
		assertNotNull(r);
		long at = mgr.priceAt(r);
		assertTrue(at >= before);
		assertNotNull(PriceAge.forSend(true, r, at, at));
		assertNull(PriceAge.forSend(true, r, at,
				at + PriceAge.SEND_MAX_AGE_MS + 1));
		assertEquals(0, mgr.priceAt(new XmrPrice.Rates(150.0, 140.0)));
		assertEquals(0, mgr.priceAt(null));
	}

	@Test
	public void aStoredPriceKeepsTheTimeItWasFetched() throws Exception {
		long now = System.currentTimeMillis();
		long then = now - 19L * 60L * 1000L;
		JSONObject o = new JSONObject();
		o.put("xmrPriceRates", new XmrPrice.Rates(150.0, 140.0).toJson());
		o.put("xmrPriceAt", then);
		store.settings = o.toString();
		mgr.loadCachedPrice();
		XmrPrice.Rates r = mgr.getXmrRates().getValue();
		assertNotNull(r);
		assertEquals(then, mgr.priceAt(r));
		assertNotNull(PriceAge.forSend(true, r, mgr.priceAt(r), now));
		assertNull(PriceAge.forSend(true, r, mgr.priceAt(r),
				now + 2L * 60L * 1000L));
	}

	@Test
	public void aPriceFarFromTheStoredOneIsNotShown() throws Exception {
		JSONObject o = new JSONObject();
		o.put("xmrPriceRates", new XmrPrice.Rates(350.0, 320.0).toJson());
		o.put("xmrPriceAt", System.currentTimeMillis() - 60L * 60L * 1000L);
		store.settings = o.toString();
		mgr.usePriceSource((port, tag) -> new XmrPrice.Rates(3.5, 322.0));
		mgr.loadPrice();
		XmrPrice.Rates r = mgr.getXmrRates().getValue();
		assertNotNull(r);
		assertFalse(r.has("USD"));
		assertEquals(322.0, r.eur, 0);
		JSONObject stored = new JSONObject(store.settings);
		assertFalse(stored.getString("xmrPriceGuard").isEmpty());
		assertFalse(XmrPrice.Rates.fromJson(
				stored.getString("xmrPriceRates")).has("USD"));
		mgr.usePriceSource((port, tag) -> new XmrPrice.Rates(3.5, 3.2));
		mgr.loadPrice();
		XmrPrice.Rates none = mgr.getXmrRates().getValue();
		assertNotNull(none);
		assertTrue(none.isEmpty());
	}

	@Test
	public void settingsThatCannotBeReadCountAsOff() {
		store.settings = "{broken";
		mgr.loadShowFiat();
		assertEquals(Boolean.FALSE, mgr.getShowFiat().getValue());
		mgr.loadPrice();
		assertEquals(0, requests.get());
	}

	private static final class OpenVault implements VaultGate {

		@Override
		public boolean isUnlocked() {
			return true;
		}

		@Override
		public boolean isLockedNow() {
			return false;
		}

		@Override
		public long getLockGeneration() {
			return 1;
		}

		@Override
		public void addLockListener(Runnable listener) {
		}
	}

	private static final class Settings implements XmrStore {

		@Nullable
		String settings;
		private final Object monitor = new Object();

		@Override
		public String createWallet(WalletCoin coin, String name,
				char[] mnemonic, @Nullable char[] password) {
			throw new UnsupportedOperationException();
		}

		@Override
		public char[] loadMnemonicChars(String walletId,
				@Nullable char[] password) {
			throw new UnsupportedOperationException();
		}

		@Override
		public List<WalletRecord> listWallets() {
			return new ArrayList<>();
		}

		@Override
		public void deleteWallet(String walletId) {
		}

		@Nullable
		@Override
		public String readSettings() {
			return settings;
		}

		@Override
		public void writeSettings(String json) {
			settings = json;
		}

		@Override
		public Object settingsMonitor() {
			return monitor;
		}

		@Nullable
		@Override
		public byte[] readWalletSecret(String walletId, String name) {
			return null;
		}

		@Override
		public void writeWalletSecret(String walletId, String name,
				byte[] value) {
		}

		@Override
		public void removeWalletSecret(String walletId, String name) {
		}

		@Nullable
		@Override
		public String readSpendJournal(String walletId) {
			return null;
		}

		@Override
		public void writeSpendJournal(String walletId, String journal) {
		}

		@Override
		public void removeSpendJournal(String walletId) {
		}
	}
}
