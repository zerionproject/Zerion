package com.professor.zerion.android.vault.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.ui.VaultViewModelRig.settle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultHomeWalletsEthTest {

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final long NOW = 1_700_000_000_000L;
	private static final BigInteger WEI = BigInteger.TEN.pow(18);

	private static Map<WalletBalanceCache.Asset, BigInteger> balances(
			Object... pairs) {
		Map<WalletBalanceCache.Asset, BigInteger> m =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (int i = 0; i < pairs.length; i += 2) {
			m.put((WalletBalanceCache.Asset) pairs[i], (BigInteger) pairs[i + 1]);
		}
		return m;
	}

	private static WalletRecord eth(String id, String name, boolean own) {
		return new WalletRecord(id, WalletCoin.ETH, name, 0, own);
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
		VaultDashboardFragment.bindWalletRow(v, row, NOW);
		return v;
	}

	private static String text(View row, int id) {
		return ((TextView) row.findViewById(id)).getText().toString();
	}

	@Test
	public void noEthereumRowIsShownWithoutAnEthereumWallet() {
		for (VaultHomeWallets.Row r : VaultHomeWallets.closed()) {
			assertTrue(r.coin != WalletCoin.ETH);
		}
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Collections.singletonList(new WalletRecord("b1", WalletCoin.BTC,
						"Daily", 0, false)),
				new HashMap<>(), null, VaultHomeWallets.Fiat.NONE, id -> true);
		assertEquals(2, rows.size());
		for (VaultHomeWallets.Row r : rows) {
			assertTrue(r.coin != WalletCoin.ETH);
		}
		assertFalse(VaultHomeWallets.listedWithoutWallet(WalletCoin.ETH));
		assertTrue(VaultHomeWallets.listedWithoutWallet(WalletCoin.BTC));
		assertTrue(VaultHomeWallets.listedWithoutWallet(WalletCoin.XMR));
	}

	@Test
	public void anEthereumWalletShowsEthAndItsNonZeroTokens() {
		Map<String, WalletBalanceCache.Seen> seen = new HashMap<>();
		seen.put("e1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, new BigInteger("420000000000000000"),
				WalletBalanceCache.Asset.DAI, WEI.multiply(BigInteger.valueOf(250)),
				WalletBalanceCache.Asset.USDT, BigInteger.valueOf(1_000_000_000L),
				WalletBalanceCache.Asset.USDC, BigInteger.ZERO), NOW - 20_000L));
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Collections.singletonList(eth("e1", "Main", false)), seen, null,
				VaultHomeWallets.Fiat.NONE, id -> false, java.util.EnumSet.allOf(WalletCoin.class));
		assertEquals(3, rows.size());
		VaultHomeWallets.Row row = rows.get(2);
		assertEquals(WalletCoin.ETH, row.coin);
		assertEquals(VaultHomeWallets.State.SEEN, row.state);
		assertEquals("e1", row.walletId);
		FragmentActivity a = host();
		View v = bound(a, row);
		assertEquals("ETH", text(v, R.id.vh_wallet_badge));
		assertEquals("Main", text(v, R.id.vh_wallet_name));
		assertEquals("0.42 ETH, 250 DAI, 1,000 USDT",
				text(v, R.id.vh_wallet_balance));
		assertEquals("Seen just now", text(v, R.id.vh_wallet_line));
		assertEquals(View.GONE,
				v.findViewById(R.id.vh_wallet_fiat).getVisibility());
	}

	@Test
	public void ethereumAmountsAreRoundedDownAndNeverOverflow() {
		assertEquals("0 ETH", VaultHomeWallets.assetsText(balances(
				WalletBalanceCache.Asset.ETH, BigInteger.ONE)));
		assertEquals("0 ETH", VaultHomeWallets.assetsText(balances()));
		assertEquals("0 ETH", VaultHomeWallets.assetsText(balances(
				WalletBalanceCache.Asset.USDT, BigInteger.valueOf(9_999L))));
		assertEquals("1.999999 ETH", VaultHomeWallets.assetsText(balances(
				WalletBalanceCache.Asset.ETH, new BigInteger(
						"1999999999999999999"))));
		assertEquals("123,456,789,012 ETH", VaultHomeWallets.assetsText(
				balances(WalletBalanceCache.Asset.ETH, WEI.multiply(
						new BigInteger("123456789012")))));
		assertEquals("0 ETH, 0.01 USDC", VaultHomeWallets.assetsText(balances(
				WalletBalanceCache.Asset.ETH, BigInteger.ZERO,
				WalletBalanceCache.Asset.USDC, BigInteger.valueOf(10_000L))));
		assertEquals("9.223372 ETH", VaultHomeWallets.amountText(WalletCoin.ETH,
				Long.MAX_VALUE));
	}

	@Test
	public void anEthereumRowNeedsFormatTwoBalances() {
		Map<String, WalletBalanceCache.Seen> seen = new HashMap<>();
		seen.put("e1", new WalletBalanceCache.Seen(5L, NOW));
		seen.put("b1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, BigInteger.ONE), NOW));
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Arrays.asList(new WalletRecord("b1", WalletCoin.BTC, "Daily", 0,
						false), eth("e1", "Main", false)), seen, null,
				VaultHomeWallets.Fiat.NONE, id -> false, java.util.EnumSet.allOf(WalletCoin.class));
		assertEquals(VaultHomeWallets.State.NOT_OPENED, rows.get(0).state);
		assertEquals(VaultHomeWallets.State.NOT_OPENED, rows.get(2).state);
		assertFalse(rows.get(2).showsAmount());
	}

	@Test
	public void anEthereumWalletWithItsOwnPasswordShowsNoAmount() {
		Map<String, WalletBalanceCache.Seen> seen = new HashMap<>();
		seen.put("e1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, WEI), NOW));
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Collections.singletonList(eth("e1", "Locked", true)), seen, null,
				VaultHomeWallets.Fiat.NONE, id -> true, java.util.EnumSet.allOf(WalletCoin.class));
		VaultHomeWallets.Row row = rows.get(2);
		assertEquals(VaultHomeWallets.State.OWN_PASSWORD, row.state);
		assertFalse(row.showsAmount());
		View v = bound(host(), row);
		assertEquals(View.GONE,
				v.findViewById(R.id.vh_wallet_balance).getVisibility());
	}

	@Test
	public void noFiatIsShownForEthereumUntilItHasItsOwnPrice()
			throws Exception {
		JSONObject settings = new JSONObject();
		settings.put("currency", "EUR");
		settings.put("priceRates", "{\"EUR\":50000}");
		settings.put("priceAt", NOW);
		settings.put("xmrPriceRates", "{\"usd\":150,\"eur\":140}");
		settings.put("xmrPriceAt", NOW);
		VaultHomeWallets.Fiat fiat = VaultHomeWallets.fiatFrom(settings, NOW);
		assertEquals(0d, fiat.rateFor(WalletCoin.ETH), 0d);
		Map<String, WalletBalanceCache.Seen> seen = new HashMap<>();
		seen.put("e1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, WEI), NOW));
		VaultHomeWallets.Row row = VaultHomeWallets.rows(
				Collections.singletonList(eth("e1", "Main", false)), seen,
				settings, fiat, id -> false,
				java.util.EnumSet.allOf(WalletCoin.class)).get(2);
		assertFalse(row.showsFiat());
		assertEquals("", VaultHomeWallets.fiatText(row));
	}

	@Test
	public void theEthereumNameComesFromItsOwnSettingsSection()
			throws Exception {
		JSONObject settings = new JSONObject(
				"{\"btc\":{\"e1\":{\"nm\":\"Wrong\"}},"
						+ "\"eth\":{\"e1\":{\"nm\":\"Renamed\"}}}");
		VaultHomeWallets.Row row = VaultHomeWallets.rows(
				Collections.singletonList(eth("e1", "Old", false)),
				new HashMap<>(), settings, VaultHomeWallets.Fiat.NONE,
				id -> false, java.util.EnumSet.allOf(WalletCoin.class)).get(2);
		assertEquals("Renamed", row.name);
		VaultHomeWallets.Row unnamed = VaultHomeWallets.rows(
				Collections.singletonList(eth("e2", "", false)),
				new HashMap<>(), null, VaultHomeWallets.Fiat.NONE,
				id -> false, java.util.EnumSet.allOf(WalletCoin.class)).get(2);
		assertEquals("Ethereum", VaultHomeWallets.nameText(
				host().getResources(), unnamed));
	}

	@Test
	public void anEthereumWalletShowsFiatOnlyFromItsOwnFreshPrices()
			throws Exception {
		JSONObject settings = new JSONObject();
		settings.put("currency", "EUR");
		settings.put("ethPriceRates", "ETH:EUR:2000;DAI:EUR:0.92");
		settings.put("ethPriceAt", NOW - 60_000L);
		VaultHomeWallets.Fiat fiat = VaultHomeWallets.fiatFrom(settings, NOW);
		Map<String, WalletBalanceCache.Seen> seen = new HashMap<>();
		seen.put("e1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, WEI.divide(BigInteger.valueOf(2)),
				WalletBalanceCache.Asset.DAI, WEI.multiply(BigInteger.TEN)), NOW));
		VaultHomeWallets.Row row = VaultHomeWallets.rows(
				Collections.singletonList(eth("e1", "Main", false)), seen,
				settings, fiat, id -> false, java.util.EnumSet.allOf(WalletCoin.class)).get(2);
		assertTrue(row.showsFiat());
		assertEquals("1,009.20 EUR", VaultHomeWallets.fiatText(row));

		seen.put("e1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, WEI,
				WalletBalanceCache.Asset.USDT, BigInteger.valueOf(5_000_000L)),
				NOW));
		VaultHomeWallets.Row noStablePrice = VaultHomeWallets.rows(
				Collections.singletonList(eth("e1", "Main", false)), seen,
				settings, fiat, id -> false, java.util.EnumSet.allOf(WalletCoin.class)).get(2);
		assertFalse(noStablePrice.showsFiat());

		settings.put("ethPriceAt", NOW - 2L * 60L * 60L * 1000L);
		VaultHomeWallets.Row stale = VaultHomeWallets.rows(
				Collections.singletonList(eth("e1", "Main", false)), seen,
				settings, VaultHomeWallets.fiatFrom(settings, NOW),
				id -> false, java.util.EnumSet.allOf(WalletCoin.class)).get(2);
		assertFalse(stale.showsFiat());
	}

	@Test
	public void aHiddenTokenIsLeftOutOfTheHomeRowAndItsValue()
			throws Exception {
		JSONObject settings = new JSONObject();
		settings.put("currency", "EUR");
		settings.put("ethPriceRates", "ETH:EUR:2000;DAI:EUR:1;USDT:EUR:1");
		settings.put("ethPriceAt", NOW - 60_000L);
		settings.put("eth", new JSONObject().put("e1", new JSONObject()
				.put("nm", "Main").put("ht", new org.json.JSONArray()
						.put("DAI").put("ETH"))));
		Map<String, WalletBalanceCache.Seen> seen = new HashMap<>();
		seen.put("e1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, WEI,
				WalletBalanceCache.Asset.DAI, WEI.multiply(BigInteger.TEN),
				WalletBalanceCache.Asset.USDT, BigInteger.valueOf(5_000_000L)),
				NOW));
		seen.put("e2", seen.get("e1"));
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Arrays.asList(eth("e1", "Main", false), eth("e2", "Spare", false)),
				seen, settings, VaultHomeWallets.fiatFrom(settings, NOW),
				id -> false, java.util.EnumSet.allOf(WalletCoin.class));
		VaultHomeWallets.Row hidden = rows.get(2);
		assertEquals("e1", hidden.walletId);
		assertFalse(hidden.assets.containsKey(WalletBalanceCache.Asset.DAI));
		assertEquals(WEI, hidden.assets.get(WalletBalanceCache.Asset.ETH));
		assertEquals("1 ETH, 5 USDT", VaultHomeWallets.assetsText(
				hidden.assets));
		assertEquals("2,005.00 EUR", VaultHomeWallets.fiatText(hidden));
		VaultHomeWallets.Row all = rows.get(3);
		assertEquals("e2", all.walletId);
		assertTrue(all.assets.containsKey(WalletBalanceCache.Asset.DAI));
		assertEquals("2,015.00 EUR", VaultHomeWallets.fiatText(all));
	}

	@Test
	public void usdcCountsInTheHomeRowAndItsValueUnlessItIsHidden()
			throws Exception {
		JSONObject settings = new JSONObject();
		settings.put("currency", "EUR");
		settings.put("ethPriceRates", "ETH:EUR:2000;USDC:EUR:0.92");
		settings.put("ethPriceAt", NOW - 60_000L);
		settings.put("eth", new JSONObject().put("e2", new JSONObject()
				.put("nm", "Spare").put("ht", new org.json.JSONArray()
						.put("USDC"))));
		Map<String, WalletBalanceCache.Seen> seen = new HashMap<>();
		seen.put("e1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, WEI,
				WalletBalanceCache.Asset.USDC,
				BigInteger.valueOf(100_500_000L)), NOW));
		seen.put("e2", seen.get("e1"));
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Arrays.asList(eth("e1", "Main", false), eth("e2", "Spare", false)),
				seen, settings, VaultHomeWallets.fiatFrom(settings, NOW),
				id -> false, java.util.EnumSet.allOf(WalletCoin.class));
		VaultHomeWallets.Row shown = rows.get(2);
		assertEquals("e1", shown.walletId);
		assertEquals(BigInteger.valueOf(100_500_000L),
				shown.assets.get(WalletBalanceCache.Asset.USDC));
		assertEquals("1 ETH, 100.5 USDC", VaultHomeWallets.assetsText(
				shown.assets));
		assertTrue(shown.showsFiat());
		assertEquals("2,092.46 EUR", VaultHomeWallets.fiatText(shown));
		VaultHomeWallets.Row hidden = rows.get(3);
		assertEquals("e2", hidden.walletId);
		assertFalse(hidden.assets.containsKey(WalletBalanceCache.Asset.USDC));
		assertEquals("1 ETH", VaultHomeWallets.assetsText(hidden.assets));
		assertEquals("2,000.00 EUR", VaultHomeWallets.fiatText(hidden));

		settings.put("ethPriceRates", "ETH:EUR:2000;USDT:EUR:0.92");
		VaultHomeWallets.Row noPrice = VaultHomeWallets.rows(
				Collections.singletonList(eth("e1", "Main", false)), seen,
				settings, VaultHomeWallets.fiatFrom(settings, NOW),
				id -> false, java.util.EnumSet.allOf(WalletCoin.class)).get(2);
		assertFalse(noPrice.showsFiat());
	}

	@Test
	public void noEthereumBalanceIsShownWhileItsSectionIsLocked()
			throws Exception {
		JSONObject settings = new JSONObject();
		settings.put("currency", "EUR");
		settings.put("ethPriceRates", "ETH:EUR:2000");
		settings.put("ethPriceAt", NOW);
		Map<String, WalletBalanceCache.Seen> seen = new HashMap<>();
		seen.put("e1", new WalletBalanceCache.Seen(balances(
				WalletBalanceCache.Asset.ETH, WEI), NOW));
		List<WalletRecord> wallets = Arrays.asList(new WalletRecord("b1",
				WalletCoin.BTC, "Daily", 0, false), eth("e1", "Main", false));
		Map<String, WalletBalanceCache.Seen> both = new HashMap<>(seen);
		both.put("b1", new WalletBalanceCache.Seen(5L, NOW));
		for (List<VaultHomeWallets.Row> rows : Arrays.asList(
				VaultHomeWallets.rows(wallets, both, settings,
						VaultHomeWallets.fiatFrom(settings, NOW), id -> false),
				VaultHomeWallets.rows(wallets, both, settings,
						VaultHomeWallets.fiatFrom(settings, NOW), id -> false,
						java.util.EnumSet.complementOf(
								java.util.EnumSet.of(WalletCoin.ETH))))) {
			VaultHomeWallets.Row row = rows.get(2);
			assertEquals(WalletCoin.ETH, row.coin);
			assertEquals(VaultHomeWallets.State.CLOSED, row.state);
			assertNull(row.walletId);
			assertEquals("", row.name);
			assertFalse(row.showsAmount());
			assertFalse(row.showsFiat());
			View v = bound(host(), row);
			assertEquals(View.GONE,
					v.findViewById(R.id.vh_wallet_balance).getVisibility());
			assertEquals(View.GONE,
					v.findViewById(R.id.vh_wallet_fiat).getVisibility());
			assertEquals(VaultHomeWallets.State.SEEN, rows.get(0).state);
		}
		List<VaultHomeWallets.Row> closing = VaultHomeWallets.closeCoin(
				VaultHomeWallets.rows(wallets, both, settings,
						VaultHomeWallets.fiatFrom(settings, NOW), id -> false,
						java.util.EnumSet.allOf(WalletCoin.class)),
				WalletCoin.ETH);
		assertEquals(3, closing.size());
		assertEquals(VaultHomeWallets.State.CLOSED, closing.get(2).state);
		assertNull(closing.get(2).walletId);
		for (VaultHomeWallets.Row r : VaultHomeWallets.closeCoin(
				VaultHomeWallets.closed(), WalletCoin.ETH)) {
			assertTrue(r.coin != WalletCoin.ETH);
		}
	}

	@Test
	public void anEthereumRowOpensTheEthereumScreen() {
		assertEquals("ethereum", VaultDashboardFragment.targetFor(
				WalletCoin.ETH));
		assertEquals("bitcoin", VaultDashboardFragment.targetFor(
				WalletCoin.BTC));
		assertEquals("monero", VaultDashboardFragment.targetFor(
				WalletCoin.XMR));
	}

	@Test
	public void aRowWithoutAScreenDoesNotLookOrActInteractive() {
		FragmentActivity a = host();
		View inert = LayoutInflater.from(a).inflate(R.layout.vh_row_wallet,
				new FrameLayout(a), false);
		List<String> opened = new java.util.ArrayList<>();
		VaultDashboardFragment.bindRowAction(inert, null, opened::add);
		assertFalse(inert.isClickable());
		assertFalse(inert.isLongClickable());
		assertFalse(inert.isFocusable());
		assertNull(inert.getBackground());
		assertEquals(View.GONE,
				inert.findViewById(R.id.vh_wallet_chevron).getVisibility());
		android.view.accessibility.AccessibilityNodeInfo info =
				inert.createAccessibilityNodeInfo();
		assertFalse(info.isClickable());
		assertFalse(info.isFocusable());
		assertFalse(info.getActionList().contains(
				android.view.accessibility.AccessibilityNodeInfo
						.AccessibilityAction.ACTION_CLICK));
		assertFalse(String.valueOf(info.getClassName()).contains("Button"));
		assertFalse(inert.performClick());
		assertTrue(opened.isEmpty());

		View live = LayoutInflater.from(a).inflate(R.layout.vh_row_wallet,
				new FrameLayout(a), false);
		VaultDashboardFragment.bindRowAction(live,
				VaultDashboardFragment.targetFor(WalletCoin.BTC), opened::add);
		assertTrue(live.isClickable());
		assertTrue(live.isFocusable());
		assertTrue(live.getBackground() != null);
		assertEquals(View.VISIBLE,
				live.findViewById(R.id.vh_wallet_chevron).getVisibility());
		assertTrue(live.performClick());
		assertEquals(java.util.Collections.singletonList("bitcoin"), opened);
	}

	@Test
	public void theHomeListsAStoredEthereumWalletWithItsBalances()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		String id = rig.store.createWallet(WalletCoin.ETH, "Main",
				WORDS.toCharArray(), null);
		assertTrue(new WalletBalanceCache(rig.store, () -> rig.vault.unlocked)
				.remember(id, balances(WalletBalanceCache.Asset.ETH,
						WEI.multiply(BigInteger.TEN))));
		vm.loadHomeWallets();
		settle();
		List<VaultHomeWallets.Row> rows = vm.getHomeWallets().getValue();
		assertEquals(3, rows.size());
		VaultHomeWallets.Row row = rows.get(2);
		assertNull(row.walletId);
		assertEquals(VaultHomeWallets.State.CLOSED, row.state);
		assertFalse(row.showsAmount());

		com.professor.zerion.android.vault.wallet.eth.EthWalletManager eth =
				new com.professor.zerion.android.vault.wallet.eth
						.EthWalletManager(rig.vault.manager, rig.store, () -> 0);
		vm.useEthWallets(eth);
		vm.loadHomeWallets();
		settle();
		assertEquals(VaultHomeWallets.State.CLOSED,
				vm.getHomeWallets().getValue().get(2).state);
		eth.setupCredential("PASSWORD", "eth-section".toCharArray());
		assertTrue(eth.unlockSection("eth-section".toCharArray()));
		vm.loadHomeWallets();
		settle();
		row = vm.getHomeWallets().getValue().get(2);
		assertEquals(VaultHomeWallets.State.SEEN, row.state);
		assertEquals("10 ETH", VaultHomeWallets.amountText(row));
		eth.lockSection();
		vm.loadHomeWallets();
		settle();
		assertEquals(VaultHomeWallets.State.CLOSED,
				vm.getHomeWallets().getValue().get(2).state);
	}
}
