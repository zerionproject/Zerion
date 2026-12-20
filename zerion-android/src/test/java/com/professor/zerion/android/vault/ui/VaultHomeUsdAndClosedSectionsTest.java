package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.eth.EthSettings;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;
import com.professor.zerion.android.vault.wallet.xmr.MoneroSectionGuard;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.fragment.app.FragmentActivity;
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
public class VaultHomeUsdAndClosedSectionsTest {

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final BigInteger WEI = BigInteger.TEN.pow(18);
	private static final String ETH_SECTION = "eth-section";

	private static final class Home {

		final VaultViewModelRig rig;
		final VaultViewModel vm;
		final EthWalletManager eth;

		Home() throws Exception {
			this(null);
		}

		Home(@javax.annotation.Nullable java.util.concurrent.Executor worker)
				throws Exception {
			rig = new VaultViewModelRig();
			vm = worker == null ? rig.newModel() : new VaultViewModel(rig.app,
					rig.vault.manager, worker, rig.store, rig.gate);
			String btc = rig.store.createWallet(WalletCoin.BTC, "Daily",
					WORDS.toCharArray(), null);
			String xmr = rig.store.createWallet(WalletCoin.XMR, "Savings",
					WORDS.toCharArray(), null);
			String ethId = rig.store.createWallet(WalletCoin.ETH, "Main",
					WORDS.toCharArray(), null);
			WalletBalanceCache cache = new WalletBalanceCache(rig.store,
					() -> rig.vault.unlocked);
			assertTrue(cache.remember(btc, 1_000_000L));
			assertTrue(cache.remember(xmr, 2_500_000_000_000L));
			Map<WalletBalanceCache.Asset, BigInteger> held =
					new EnumMap<>(WalletBalanceCache.Asset.class);
			held.put(WalletBalanceCache.Asset.ETH, WEI.multiply(BigInteger.TEN));
			assertTrue(cache.remember(ethId, held));
			eth = new EthWalletManager(rig.vault.manager, rig.store, () -> 0);
			vm.useEthWallets(eth);
			eth.setupCredential("PASSWORD", ETH_SECTION.toCharArray());
		}

		void prices(boolean withEuro) throws Exception {
			JSONObject o = rig.settings();
			long now = System.currentTimeMillis();
			o.put("priceRates", "{\"USD\":50000,\"EUR\":40000}");
			o.put("priceAt", now);
			o.put("xmrPriceRates", "{\"usd\":150,\"eur\":140}");
			o.put("xmrPriceAt", now);
			o.put(EthSettings.PRICE_RATES, withEuro
					? "ETH:USD:2000;ETH:EUR:1800" : "ETH:USD:2000");
			o.put(EthSettings.PRICE_AT, now);
			rig.writeSettings(o);
		}

		void open(WalletCoin coin) throws Exception {
			switch (coin) {
				case BTC:
					rig.unlockWalletSection(vm, "wallet-pass");
					break;
				case XMR:
					rig.unlockMoneroSection(vm, "monero-pass");
					break;
				default:
					assertTrue(eth.unlockSection(ETH_SECTION.toCharArray()));
			}
		}

		void openAll() throws Exception {
			for (WalletCoin coin : WalletCoin.values()) open(coin);
			load();
		}

		void load() throws Exception {
			vm.loadHomeWallets(id -> true);
			settle();
		}

		List<VaultHomeWallets.Row> rows() {
			return vm.getHomeWallets().getValue();
		}

		VaultHomeWallets.Row row(WalletCoin coin) {
			for (VaultHomeWallets.Row r : rows()) {
				if (r.coin == coin) return r;
			}
			throw new AssertionError("no row for " + coin);
		}
	}

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static View bound(FragmentActivity a, VaultHomeWallets.Row row) {
		View v = LayoutInflater.from(a).inflate(R.layout.vh_row_wallet,
				new FrameLayout(a), false);
		VaultDashboardFragment.bindWalletRow(v, row, System.currentTimeMillis());
		return v;
	}

	private static String allText(View v) {
		StringBuilder sb = new StringBuilder();
		if (v instanceof TextView) {
			sb.append(((TextView) v).getText()).append(' ');
		}
		CharSequence cd = v.getContentDescription();
		if (cd != null) sb.append(cd).append(' ');
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				sb.append(allText(g.getChildAt(i)));
			}
		}
		return sb.toString();
	}

	private static void assertShowsNothing(FragmentActivity a,
			VaultHomeWallets.Row row) {
		assertEquals(VaultHomeWallets.State.CLOSED, row.state);
		assertNull(row.walletId);
		assertEquals("", row.name);
		assertEquals(0L, row.amount);
		assertEquals(0d, row.fiatRate, 0d);
		assertEquals("", row.currency);
		assertTrue(row.assets.isEmpty());
		assertFalse(row.showsAmount());
		assertFalse(row.showsFiat());
		View v = bound(a, row);
		TextView balance = v.findViewById(R.id.vh_wallet_balance);
		TextView fiat = v.findViewById(R.id.vh_wallet_fiat);
		assertEquals(View.GONE, balance.getVisibility());
		assertEquals("", balance.getText().toString());
		assertEquals(View.GONE, fiat.getVisibility());
		assertEquals("", fiat.getText().toString());
		assertEquals(a.getString(R.string.uw_home_wallet_locked),
				((TextView) v.findViewById(R.id.vh_wallet_line)).getText()
						.toString());
		String shown = allText(v);
		assertFalse(shown, shown.matches("(?s).*[0-9$€].*"));
	}

	private static void assertShowsFiat(FragmentActivity a,
			VaultHomeWallets.Row row, String currency, String value) {
		assertEquals(VaultHomeWallets.State.SEEN, row.state);
		assertEquals(currency, row.currency);
		assertTrue(row.showsFiat());
		assertEquals(value, VaultHomeWallets.fiatText(row));
		View v = bound(a, row);
		assertEquals(a.getString(R.string.vh_fiat_about, value),
				((TextView) v.findViewById(R.id.vh_wallet_fiat)).getText()
						.toString());
	}

	@Test
	public void usdIsTheDefaultForEveryCoinAndOnTheHome() throws Exception {
		Home home = new Home();
		assertFalse("nothing was picked yet",
				home.rig.settings().has(BtcWalletSettings.CURRENCY));
		BtcWalletSettings settings = new BtcWalletSettings(home.rig.store);
		assertEquals("USD", BtcWalletSettings.DEFAULT_CURRENCY);
		assertEquals("USD", settings.currency());
		assertEquals("USD", BtcWalletSettings.currencyIn(null));
		assertEquals("USD", BtcWalletSettings.currencyIn(new JSONObject()));
		assertEquals("USD", BtcWalletSettings.currencyIn(
				new JSONObject().put(BtcWalletSettings.CURRENCY, "")));
		assertEquals("USD", EthViewModel.fiatCurrency(null));
		assertEquals("USD", EthViewModel.fiatCurrency(home.rig.settings()));
		assertEquals(BtcAmountText.UNIT_USD, BtcAmountText.nextUnit(
				BtcAmountText.UNIT_BTC, settings.currency()));
		assertEquals(BtcAmountText.UNIT_EUR, BtcAmountText.nextUnit(
				BtcAmountText.UNIT_USD, settings.currency()));
		assertEquals(BtcAmountText.UNIT_BTC, BtcAmountText.nextUnit(
				BtcAmountText.UNIT_EUR, settings.currency()));
		home.vm.loadWalletCurrency();
		settle();
		assertEquals("USD", home.vm.getWalletCurrency().getValue());

		home.prices(true);
		VaultHomeWallets.Fiat fiat = VaultHomeWallets.fiatFrom(
				home.rig.settings(), System.currentTimeMillis());
		assertEquals("USD", fiat.currency);
		assertEquals(50000d, fiat.rateFor(WalletCoin.BTC), 0d);
		assertEquals(150d, fiat.rateFor(WalletCoin.XMR), 0d);

		home.openAll();
		FragmentActivity a = host();
		assertShowsFiat(a, home.row(WalletCoin.BTC), "USD", "500.00 USD");
		assertShowsFiat(a, home.row(WalletCoin.XMR), "USD", "375.00 USD");
		assertShowsFiat(a, home.row(WalletCoin.ETH), "USD", "20,000.00 USD");
		assertFalse(home.rig.settings().has(BtcWalletSettings.CURRENCY));
	}

	@Test
	public void anExplicitEuroChoiceIsKept() throws Exception {
		Home home = new Home();
		BtcWalletSettings settings = new BtcWalletSettings(home.rig.store);
		home.vm.saveWalletCurrency("EUR");
		settle();
		assertEquals("EUR", home.rig.settings()
				.getString(BtcWalletSettings.CURRENCY));
		assertEquals("EUR", settings.currency());
		assertEquals("EUR", new BtcWalletSettings(home.rig.store).currency());
		assertEquals("EUR", EthViewModel.fiatCurrency(home.rig.settings()));
		assertEquals(BtcAmountText.UNIT_EUR, BtcAmountText.nextUnit(
				BtcAmountText.UNIT_BTC, settings.currency()));
		assertEquals(BtcAmountText.UNIT_USD, BtcAmountText.nextUnit(
				BtcAmountText.UNIT_EUR, settings.currency()));
		assertEquals(BtcAmountText.UNIT_BTC, BtcAmountText.nextUnit(
				BtcAmountText.UNIT_USD, settings.currency()));
		home.vm.loadWalletCurrency();
		settle();
		assertEquals("EUR", home.vm.getWalletCurrency().getValue());

		home.prices(true);
		home.openAll();
		FragmentActivity a = host();
		assertShowsFiat(a, home.row(WalletCoin.BTC), "EUR", "400.00 EUR");
		assertShowsFiat(a, home.row(WalletCoin.XMR), "EUR", "350.00 EUR");
		assertShowsFiat(a, home.row(WalletCoin.ETH), "EUR",
				"18,000.00 EUR");
		assertEquals("EUR", settings.currency());

		home.vm.saveWalletCurrency("USD");
		settle();
		assertEquals("USD", home.rig.settings()
				.getString(BtcWalletSettings.CURRENCY));
		home.load();
		assertShowsFiat(a, home.row(WalletCoin.BTC), "USD", "500.00 USD");
	}

	@Test
	public void aClosedSectionShowsNoAmountFiatOrTotalForAnyCoin()
			throws Exception {
		Home home = new Home();
		home.prices(true);
		FragmentActivity a = host();
		home.load();
		assertEquals(3, home.rows().size());
		for (VaultHomeWallets.Row r : home.rows()) assertShowsNothing(a, r);
		for (VaultHomeWallets.Row r : home.vm.visibleHomeRows(home.rows())) {
			assertShowsNothing(a, r);
		}

		for (WalletCoin only : WalletCoin.values()) {
			home.open(only);
			home.load();
			assertEquals(3, home.rows().size());
			for (VaultHomeWallets.Row r : home.rows()) {
				if (r.coin == only) {
					assertTrue(r.showsAmount());
					assertTrue(r.showsFiat());
				} else {
					assertShowsNothing(a, r);
				}
			}
			for (VaultHomeWallets.Row r
					: home.vm.visibleHomeRows(home.rows())) {
				assertEquals(r.coin == only, r.showsAmount());
			}
			switch (only) {
				case BTC:
					home.vm.resetWalletSession();
					break;
				case XMR:
					home.vm.resetMoneroSession();
					break;
				default:
					home.eth.lockSection();
			}
		}
		for (VaultHomeWallets.Row r : home.rows()) assertShowsNothing(a, r);

		List<VaultHomeWallets.Row> stale = new ArrayList<>();
		stale.add(new VaultHomeWallets.Row(WalletCoin.BTC, "b", "Daily",
				VaultHomeWallets.State.SEEN, 1_000_000L, 1L, 50000d, "USD"));
		stale.add(new VaultHomeWallets.Row(WalletCoin.XMR, "x", "Savings",
				VaultHomeWallets.State.SEEN, 9L, 1L, 150d, "USD"));
		stale.add(new VaultHomeWallets.Row(WalletCoin.ETH, "e", "Main",
				VaultHomeWallets.State.SEEN, 0L, 1L, 20000d, "USD"));
		List<VaultHomeWallets.Row> shown = home.vm.visibleHomeRows(stale);
		assertEquals(3, shown.size());
		for (VaultHomeWallets.Row r : shown) assertShowsNothing(a, r);
		for (VaultHomeWallets.Row r : VaultHomeWallets.onlyOpen(stale,
				EnumSet.noneOf(WalletCoin.class))) {
			assertShowsNothing(a, r);
		}
		assertTrue(VaultHomeWallets.onlyOpen(stale,
				EnumSet.allOf(WalletCoin.class)) == stale);
	}

	@Test
	public void theAmountDisappearsWhenASectionClosesOrTheVaultLocks()
			throws Exception {
		Home home = new Home();
		home.prices(false);
		FragmentActivity a = host();
		home.openAll();
		for (VaultHomeWallets.Row r : home.rows()) {
			assertTrue(r.coin + " shows its amount", r.showsAmount());
			assertTrue(r.coin + " shows its value", r.showsFiat());
		}

		home.vm.resetWalletSession();
		assertShowsNothing(a, home.row(WalletCoin.BTC));
		assertTrue(home.row(WalletCoin.XMR).showsAmount());
		assertTrue(home.row(WalletCoin.ETH).showsAmount());

		home.vm.resetMoneroSession();
		assertShowsNothing(a, home.row(WalletCoin.XMR));
		assertTrue(home.row(WalletCoin.ETH).showsAmount());

		home.eth.lockSection();
		assertShowsNothing(a, home.row(WalletCoin.ETH));
		for (VaultHomeWallets.Row r : home.rows()) assertShowsNothing(a, r);

		home.openAll();
		for (VaultHomeWallets.Row r : home.rows()) assertTrue(r.showsAmount());
		MoneroSectionGuard.close();
		for (VaultHomeWallets.Row r : home.vm.visibleHomeRows(home.rows())) {
			assertEquals(r.coin != WalletCoin.XMR, r.showsAmount());
		}
		home.open(WalletCoin.XMR);
		home.load();
		for (VaultHomeWallets.Row r : home.rows()) assertTrue(r.showsAmount());

		List<VaultHomeWallets.Row> before = home.rows();
		home.rig.vault.unlocked = false;
		home.rig.vault.runLockListeners();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(2, home.rows().size());
		for (VaultHomeWallets.Row r : home.rows()) assertShowsNothing(a, r);
		for (VaultHomeWallets.Row r : home.vm.visibleHomeRows(before)) {
			assertShowsNothing(a, r);
		}
		assertFalse(home.eth.sectionOpenNow());
		assertFalse(home.vm.sectionOpen(WalletCoin.BTC));
		assertFalse(home.vm.sectionOpen(WalletCoin.XMR));
	}

	private static boolean lists(List<VaultHomeWallets.Row> rows,
			WalletCoin coin) {
		for (VaultHomeWallets.Row r : rows) {
			if (r.coin == coin) return true;
		}
		return false;
	}

	@Test
	public void anEthereumWalletIsListedRightAfterSignInWithEverySectionClosed()
			throws Exception {
		Home home = new Home();
		home.prices(true);
		FragmentActivity a = host();
		assertFalse(lists(home.rows(), WalletCoin.ETH));
		home.load();
		assertEquals(3, home.rows().size());
		assertFalse(home.eth.sectionOpenNow());
		VaultHomeWallets.Row row = home.row(WalletCoin.ETH);
		assertShowsNothing(a, row);
		assertEquals("ethereum",
				VaultDashboardFragment.targetFor(row.coin));
		for (VaultHomeWallets.Row r : home.rows()) assertShowsNothing(a, r);
		List<VaultHomeWallets.Row> visible =
				home.vm.visibleHomeRows(home.rows());
		assertTrue(lists(visible, WalletCoin.ETH));
		for (VaultHomeWallets.Row r : visible) assertShowsNothing(a, r);
		List<VaultHomeWallets.Row> read = home.vm.readHomeWallets(id -> true);
		assertNotNull(read);
		for (VaultHomeWallets.Row r : read) assertShowsNothing(a, r);
	}

	@Test
	public void theEthereumRowStaysWhileSectionsOpenCloseAndReload()
			throws Exception {
		Home home = new Home();
		home.prices(true);
		FragmentActivity a = host();
		home.load();
		assertShowsNothing(a, home.row(WalletCoin.ETH));
		home.open(WalletCoin.BTC);
		home.load();
		assertShowsNothing(a, home.row(WalletCoin.ETH));
		home.open(WalletCoin.ETH);
		assertShowsNothing(a, home.row(WalletCoin.ETH));
		home.load();
		assertTrue(home.row(WalletCoin.ETH).showsAmount());
		home.eth.lockSection();
		assertShowsNothing(a, home.row(WalletCoin.ETH));
		home.load();
		assertShowsNothing(a, home.row(WalletCoin.ETH));
		home.vm.resetWalletSession();
		assertShowsNothing(a, home.row(WalletCoin.ETH));
		home.load();
		assertEquals(3, home.rows().size());
		for (VaultHomeWallets.Row r : home.rows()) assertShowsNothing(a, r);
	}

	@Test
	public void aReadThatFailsWithTheVaultOpenKeepsTheRowsAndClosesEveryCoin()
			throws Exception {
		Home home = new Home();
		home.prices(true);
		home.openAll();
		FragmentActivity a = host();
		assertTrue(home.row(WalletCoin.ETH).showsAmount());
		boolean[] failing = {true};
		org.mockito.Mockito.doAnswer(call -> {
			if (failing[0]) throw new IllegalStateException("read");
			return home.rig.vault.list();
		}).when(home.rig.vault.manager).listItems();
		home.load();
		assertNull(home.vm.readHomeWallets(id -> true));
		assertEquals(3, home.rows().size());
		assertTrue(lists(home.rows(), WalletCoin.ETH));
		for (VaultHomeWallets.Row r : home.rows()) assertShowsNothing(a, r);
		assertTrue(home.eth.sectionOpenNow());

		failing[0] = false;
		home.load();
		assertTrue(home.row(WalletCoin.ETH).showsAmount());
		assertTrue(home.row(WalletCoin.BTC).showsAmount());

		failing[0] = true;
		home.rig.vault.lockGeneration++;
		home.load();
		assertEquals(VaultHomeWallets.closed().size(), home.rows().size());
		assertFalse(lists(home.rows(), WalletCoin.ETH));
		for (VaultHomeWallets.Row r : home.rows()) assertShowsNothing(a, r);
	}

	@Test
	public void aReloadFromTheWorkerNeverAsksTheMainThreadLockQuestion()
			throws Exception {
		java.util.concurrent.ExecutorService worker =
				java.util.concurrent.Executors.newSingleThreadExecutor();
		try {
			Home home = new Home(worker);
			home.prices(true);
			for (WalletCoin coin : WalletCoin.values()) home.open(coin);
			Thread main = Thread.currentThread();
			java.util.concurrent.atomic.AtomicInteger offMain =
					new java.util.concurrent.atomic.AtomicInteger();
			java.util.concurrent.atomic.AtomicInteger reads =
					new java.util.concurrent.atomic.AtomicInteger();
			boolean[] inside = {false};
			org.mockito.Mockito.when(home.rig.vault.manager.isLockedNow())
					.thenAnswer(call -> {
						if (Thread.currentThread() != main && !inside[0]) {
							offMain.incrementAndGet();
						}
						return !home.rig.vault.unlocked;
					});
			org.mockito.Mockito.doAnswer(call -> {
				if (Thread.currentThread() != main
						&& reads.incrementAndGet() == 1) {
					inside[0] = true;
					try {
						home.eth.lockSection();
						assertTrue(home.eth.unlockSection(
								ETH_SECTION.toCharArray()));
					} finally {
						inside[0] = false;
					}
				}
				return home.rig.vault.list();
			}).when(home.rig.vault.manager).listItems();
			home.vm.loadHomeWallets(id -> true);
			java.util.concurrent.CountDownLatch done =
					new java.util.concurrent.CountDownLatch(1);
			worker.execute(done::countDown);
			assertTrue(done.await(120, java.util.concurrent.TimeUnit.SECONDS));
			shadowOf(Looper.getMainLooper()).idle();
			assertTrue(reads.get() >= 2);
			assertEquals(0, offMain.get());
			assertTrue(home.row(WalletCoin.ETH).showsAmount());
		} finally {
			worker.shutdownNow();
		}
	}

	@Test
	public void noEthereumRowWithoutAnEthereumWalletOrWithTheVaultLocked()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.store.createWallet(WalletCoin.BTC, "Daily", WORDS.toCharArray(),
				null);
		EthWalletManager eth = new EthWalletManager(rig.vault.manager,
				rig.store, () -> 0);
		vm.useEthWallets(eth);
		vm.loadHomeWallets(id -> true);
		settle();
		List<VaultHomeWallets.Row> rows = vm.getHomeWallets().getValue();
		assertEquals(VaultHomeWallets.closed().size(), rows.size());
		assertFalse(lists(rows, WalletCoin.ETH));

		rig.store.createWallet(WalletCoin.ETH, "Main", WORDS.toCharArray(),
				"own-password".toCharArray());
		vm.loadHomeWallets(id -> true);
		settle();
		rows = vm.getHomeWallets().getValue();
		assertEquals(3, rows.size());
		assertTrue(lists(rows, WalletCoin.ETH));
		FragmentActivity a = host();
		for (VaultHomeWallets.Row r : rows) assertShowsNothing(a, r);

		rig.vault.unlocked = false;
		rig.vault.runLockListeners();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(lists(vm.getHomeWallets().getValue(), WalletCoin.ETH));
		vm.loadHomeWallets(id -> true);
		settle();
		rows = vm.getHomeWallets().getValue();
		assertEquals(VaultHomeWallets.closed().size(), rows.size());
		assertFalse(lists(rows, WalletCoin.ETH));
		assertNull(vm.readHomeWallets(id -> true));
		assertFalse(lists(vm.visibleHomeRows(rows), WalletCoin.ETH));
	}
}
