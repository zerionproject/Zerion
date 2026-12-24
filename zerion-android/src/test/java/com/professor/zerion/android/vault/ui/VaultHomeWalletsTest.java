package com.professor.zerion.android.vault.ui;

import android.content.res.Resources;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.ui.VaultViewModelRig.settle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultHomeWalletsTest {

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final long NOW = 1_700_000_000_000L;

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static WalletRecord record(String id, WalletCoin coin,
			String name) {
		return new WalletRecord(id, coin, name, 0, false);
	}

	private static Map<String, WalletBalanceCache.Seen> seen(String id,
			long amount, long at) {
		Map<String, WalletBalanceCache.Seen> m = new HashMap<>();
		m.put(id, new WalletBalanceCache.Seen(amount, at));
		return m;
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
	public void aClosedWalletSectionShowsBothCoinsWithoutAnyNumber() {
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.closed();
		assertEquals(2, rows.size());
		assertEquals(WalletCoin.BTC, rows.get(0).coin);
		assertEquals(WalletCoin.XMR, rows.get(1).coin);
		FragmentActivity a = host();
		for (VaultHomeWallets.Row row : rows) {
			assertEquals(VaultHomeWallets.State.CLOSED, row.state);
			assertFalse(row.showsAmount());
			assertNull(row.walletId);
			View v = bound(a, row);
			assertEquals(View.GONE,
					v.findViewById(R.id.vh_wallet_balance).getVisibility());
			assertEquals(a.getString(R.string.uw_home_wallet_locked),
					text(v, R.id.vh_wallet_line));
		}
		assertEquals(a.getString(R.string.wallet_asset_bitcoin),
				text(bound(a, rows.get(0)), R.id.vh_wallet_name));
		assertEquals(a.getString(R.string.wallet_asset_monero),
				text(bound(a, rows.get(1)), R.id.vh_wallet_name));
	}

	@Test
	public void aWalletNeverOpenedSaysSoInsteadOfANumber() {
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Collections.singletonList(
						record("b1", WalletCoin.BTC, "Daily")),
				new HashMap<>(), null, VaultHomeWallets.Fiat.NONE, id -> false);
		assertEquals(2, rows.size());
		VaultHomeWallets.Row btc = rows.get(0);
		assertEquals(VaultHomeWallets.State.NOT_OPENED, btc.state);
		assertEquals("b1", btc.walletId);
		FragmentActivity a = host();
		View v = bound(a, btc);
		assertEquals("Daily", text(v, R.id.vh_wallet_name));
		assertEquals(a.getString(R.string.vh_wallet_not_opened),
				text(v, R.id.vh_wallet_line));
		assertEquals(View.GONE,
				v.findViewById(R.id.vh_wallet_balance).getVisibility());
		VaultHomeWallets.Row xmr = rows.get(1);
		assertEquals(VaultHomeWallets.State.NO_WALLET, xmr.state);
		assertEquals(a.getString(R.string.vh_wallet_none),
				text(bound(a, xmr), R.id.vh_wallet_line));
	}

	@Test
	public void aSeenBalanceShowsTheAmountAndWhenItWasSeen() {
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Arrays.asList(record("b1", WalletCoin.BTC, "Daily"),
						record("x1", WalletCoin.XMR, "Savings")),
				merge(seen("b1", 4_120_000L, NOW - 2 * 3_600_000L),
						seen("x1", 1_840_000_000_000L, NOW - 20_000L)),
				null, VaultHomeWallets.Fiat.NONE, id -> false);
		FragmentActivity a = host();
		View btc = bound(a, rows.get(0));
		assertEquals("0.0412 BTC", text(btc, R.id.vh_wallet_balance));
		assertEquals(View.VISIBLE,
				btc.findViewById(R.id.vh_wallet_balance).getVisibility());
		assertEquals("Seen 2 hours ago", text(btc, R.id.vh_wallet_line));
		assertEquals(View.GONE,
				btc.findViewById(R.id.vh_wallet_fiat).getVisibility());
		View xmr = bound(a, rows.get(1));
		assertEquals("1.84 XMR", text(xmr, R.id.vh_wallet_balance));
		assertEquals("Seen just now", text(xmr, R.id.vh_wallet_line));
	}

	@Test
	public void theSeenTimeReadsInPlainWords() {
		Resources res = host().getResources();
		assertEquals("Seen just now",
				VaultHomeWallets.seenText(res, NOW + 5_000L, NOW));
		assertEquals("Seen 1 minute ago",
				VaultHomeWallets.seenText(res, NOW - 61_000L, NOW));
		assertEquals("Seen 59 minutes ago",
				VaultHomeWallets.seenText(res, NOW - 59 * 60_000L, NOW));
		assertEquals("Seen 1 hour ago",
				VaultHomeWallets.seenText(res, NOW - 3_600_000L, NOW));
		assertEquals("Seen 3 days ago",
				VaultHomeWallets.seenText(res, NOW - 3 * 86_400_000L, NOW));
	}

	@Test
	public void theWalletNameFromSettingsWins() throws Exception {
		JSONObject settings = new JSONObject(
				"{\"btc\":{\"b1\":{\"nm\":\"Renamed\"}},"
						+ "\"xmr\":{\"x1\":{\"nm\":\"Monero main\"}}}");
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Arrays.asList(record("b1", WalletCoin.BTC, "Old"),
						record("x1", WalletCoin.XMR, "Older")),
				new HashMap<>(), settings, VaultHomeWallets.Fiat.NONE,
				id -> false);
		assertEquals("Renamed", rows.get(0).name);
		assertEquals("Monero main", rows.get(1).name);
	}

	@Test
	public void fiatFollowsTheFiatSwitchAndOnlyUsesAFreshStoredPrice()
			throws Exception {
		JSONObject settings = new JSONObject();
		settings.put("currency", "EUR");
		settings.put("priceRates", "{\"EUR\":50000}");
		settings.put("priceAt", NOW - 60_000L);
		settings.put("xmrPriceRates", "{\"usd\":150,\"eur\":140}");
		settings.put("xmrPriceAt", NOW - 60_000L);
		VaultHomeWallets.Fiat fiat = VaultHomeWallets.fiatFrom(settings, NOW);
		assertEquals(50000d, fiat.btcRate, 0.0001);
		assertEquals(140d, fiat.xmrRate, 0.0001);

		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Collections.singletonList(
						record("b1", WalletCoin.BTC, "Daily")),
				seen("b1", 4_120_000L, NOW), settings, fiat, id -> false);
		FragmentActivity a = host();
		View v = bound(a, rows.get(0));
		assertEquals(View.VISIBLE,
				v.findViewById(R.id.vh_wallet_fiat).getVisibility());
		assertEquals("About 2,060.00 EUR", text(v, R.id.vh_wallet_fiat));

		settings.put("showFiat", false);
		assertTrue(VaultHomeWallets.fiatFrom(settings, NOW)
				== VaultHomeWallets.Fiat.NONE);
		settings.put("showFiat", true);
		assertEquals(0d, VaultHomeWallets.fiatFrom(settings,
				NOW + VaultHomeWallets.XMR_PRICE_FRESH_MS + 1).btcRate,
				0.0001);
		settings.put("currency", "GBP");
		assertEquals(0d, VaultHomeWallets.fiatFrom(settings, NOW).xmrRate,
				0.0001);
		assertTrue(VaultHomeWallets.fiatFrom(null, NOW)
				== VaultHomeWallets.Fiat.NONE);
	}

	@Test
	public void theHomeShowsStoredBalancesOnlyWhileTheWalletSectionIsOpen()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		String btc = rig.store.createWallet(WalletCoin.BTC, "Daily",
				WORDS.toCharArray(), null);
		String xmr = rig.store.createWallet(WalletCoin.XMR, "Savings",
				WORDS.toCharArray(), null);
		new WalletBalanceCache(rig.store, () -> rig.vault.unlocked)
				.remember(xmr, 2_500_000_000_000L);

		vm.loadHomeWallets();
		settle();
		assertClosed(vm.getHomeWallets().getValue());
		assertClosed(vm.readHomeWallets(id -> true));

		rig.unlockWalletSection(vm, "wallet-pass");
		vm.loadHomeWallets();
		settle();
		List<VaultHomeWallets.Row> rows = vm.getHomeWallets().getValue();
		assertEquals(2, rows.size());
		assertEquals(btc, rows.get(0).walletId);
		assertEquals(VaultHomeWallets.State.NOT_OPENED, rows.get(0).state);
		assertEquals(VaultHomeWallets.State.CLOSED, rows.get(1).state);
		assertFalse(rows.get(1).showsAmount());

		rig.unlockMoneroSection(vm, "monero-pass");
		vm.loadHomeWallets();
		settle();
		rows = vm.getHomeWallets().getValue();
		assertEquals(2, rows.size());
		assertEquals(btc, rows.get(0).walletId);
		assertEquals(VaultHomeWallets.State.NOT_OPENED, rows.get(0).state);
		assertEquals(xmr, rows.get(1).walletId);
		assertEquals(VaultHomeWallets.State.SEEN, rows.get(1).state);
		assertEquals(2_500_000_000_000L, rows.get(1).amount);

		rig.vault.unlocked = false;
		rig.vault.runLockListeners();
		shadowOf(Looper.getMainLooper()).idle();
		assertClosed(vm.getHomeWallets().getValue());
		WalletBalanceCache own = (WalletBalanceCache) VaultViewModelRig.field(
				vm, "seenBalances");
		assertFalse(own.holdsMemory());
		vm.loadHomeWallets();
		settle();
		assertClosed(vm.getHomeWallets().getValue());
		assertNull(vm.readHomeWallets(id -> true));
	}

	@Test
	public void aSyncedBitcoinBalanceIsKeptAndForgottenInMemoryOnLock()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		String id = rig.createWallet(vm, "Daily");
		VaultViewModelRig.invoke(vm, "rememberSeenBtc",
				new Class<?>[] {String.class, long.class}, id, 900L);
		assertNull(new WalletBalanceCache(rig.store,
				() -> rig.vault.unlocked).read(id));
		setCurrentWallet(vm, id);
		VaultViewModelRig.invoke(vm, "rememberSeenBtc",
				new Class<?>[] {String.class, long.class}, id, 900L);
		assertEquals(900L, new WalletBalanceCache(rig.store,
				() -> rig.vault.unlocked).read(id).amount);
		WalletBalanceCache own = (WalletBalanceCache) VaultViewModelRig.field(
				vm, "seenBalances");
		assertTrue(own.holdsMemory());
		rig.vault.unlocked = false;
		rig.vault.runLockListeners();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(own.holdsMemory());
	}

	@Test
	public void aDeletedWalletLeavesNoStoredBalanceBehind() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		String id = rig.createWallet(vm, "Daily");
		WalletBalanceCache cache = new WalletBalanceCache(rig.store,
				() -> rig.vault.unlocked);
		cache.remember(id, 5L);
		vm.deleteWalletWithAuth(id, "wallet-pass".toCharArray());
		settle();
		assertNull(cache.read(id));
		assertTrue(rig.store.walletIdsWithSecret(
				WalletBalanceCache.ITEM_NAME).isEmpty());
	}

	@Test
	public void aLeftoverBalanceOfAMissingWalletIsRemovedOnTheNextLoad()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		rig.store.writeWalletSecret("gone", WalletBalanceCache.ITEM_NAME,
				new byte[17]);
		vm.loadHomeWallets();
		settle();
		assertTrue(rig.store.walletIdsWithSecret(
				WalletBalanceCache.ITEM_NAME).isEmpty());
	}

	@Test
	public void aWalletWithItsOwnPasswordShowsNoAmountEvenIfOneWasGiven()
			throws Exception {
		JSONObject settings = new JSONObject();
		settings.put("priceRates", "{\"EUR\":50000}");
		settings.put("priceAt", NOW);
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Arrays.asList(new WalletRecord("b1", WalletCoin.BTC, "Locked",
						0, true),
						new WalletRecord("x1", WalletCoin.XMR, "Savings", 0,
								true)),
				merge(seen("b1", 4_120_000L, NOW), seen("x1", 9L, NOW)),
				settings, VaultHomeWallets.fiatFrom(settings, NOW), id -> false);
		FragmentActivity a = host();
		for (VaultHomeWallets.Row row : rows) {
			assertEquals(VaultHomeWallets.State.OWN_PASSWORD, row.state);
			assertFalse(row.showsAmount());
			assertFalse(row.showsFiat());
			View v = bound(a, row);
			assertEquals(View.GONE,
					v.findViewById(R.id.vh_wallet_balance).getVisibility());
			assertEquals(View.GONE,
					v.findViewById(R.id.vh_wallet_fiat).getVisibility());
			assertEquals(a.getString(R.string.vh_wallet_own_password),
					text(v, R.id.vh_wallet_line));
		}
	}

	@Test
	public void aMoneroWalletThatOpensWithoutItsPasswordShowsItsBalance()
			throws Exception {
		JSONObject settings = new JSONObject();
		settings.put("xmrPriceRates", "{\"usd\":150,\"eur\":140}");
		settings.put("xmrPriceAt", NOW);
		List<VaultHomeWallets.Row> rows = VaultHomeWallets.rows(
				Arrays.asList(new WalletRecord("b1", WalletCoin.BTC, "Locked",
						0, true),
						new WalletRecord("x1", WalletCoin.XMR, "Savings", 0,
								true)),
				merge(seen("b1", 4_120_000L, NOW),
						seen("x1", 1_840_000_000_000L, NOW)),
				settings, VaultHomeWallets.fiatFrom(settings, NOW),
				id -> true);
		assertEquals(VaultHomeWallets.State.OWN_PASSWORD, rows.get(0).state);
		assertFalse(rows.get(0).showsAmount());
		assertEquals(VaultHomeWallets.State.SEEN, rows.get(1).state);
		FragmentActivity a = host();
		View xmr = bound(a, rows.get(1));
		assertEquals("1.84 XMR", text(xmr, R.id.vh_wallet_balance));
		assertEquals("About 276.00 USD", text(xmr, R.id.vh_wallet_fiat));
	}

	@Test
	public void theHomeKeepsAMoneroBalanceOnlyWhileThatWalletOpensWithoutItsPassword()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		rig.unlockMoneroSection(vm, "monero-pass");
		String xmr = rig.store.createWallet(WalletCoin.XMR, "Savings",
				WORDS.toCharArray(), "own wallet pass".toCharArray());
		new WalletBalanceCache(rig.store, () -> rig.vault.unlocked,
				id -> true).remember(xmr, 3_000_000_000_000L);
		vm.loadHomeWallets(id -> true);
		settle();
		List<VaultHomeWallets.Row> rows = vm.getHomeWallets().getValue();
		assertEquals(VaultHomeWallets.State.SEEN, rows.get(1).state);
		assertEquals(3_000_000_000_000L, rows.get(1).amount);
		vm.loadHomeWallets(id -> false);
		settle();
		rows = vm.getHomeWallets().getValue();
		assertEquals(VaultHomeWallets.State.OWN_PASSWORD, rows.get(1).state);
		assertFalse(rows.get(1).showsAmount());
		assertTrue(rig.store.walletIdsWithSecret(
				WalletBalanceCache.ITEM_NAME).isEmpty());
	}

	@Test
	public void theHomeRemovesAStoredBalanceOfAWalletWithItsOwnPassword()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		String locked = rig.store.createWallet(WalletCoin.BTC, "Locked",
				WORDS.toCharArray(), "own wallet pass".toCharArray());
		rig.store.writeWalletSecret(locked, WalletBalanceCache.ITEM_NAME,
				new byte[17]);
		vm.loadHomeWallets(id -> true);
		settle();
		List<VaultHomeWallets.Row> rows = vm.getHomeWallets().getValue();
		assertEquals(locked, rows.get(0).walletId);
		assertEquals(VaultHomeWallets.State.OWN_PASSWORD, rows.get(0).state);
		assertFalse(rows.get(0).showsAmount());
		assertTrue(rig.store.walletIdsWithSecret(
				WalletBalanceCache.ITEM_NAME).isEmpty());
	}

	@Test
	public void aBalanceReadFromOneBitcoinWalletIsNeverStoredForAnother()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		String first = rig.createWallet(vm, "First");
		String second = rig.createWallet(vm, "Second");
		setCurrentWallet(vm, second);
		VaultViewModelRig.invoke(vm, "rememberSeenBtc",
				new Class<?>[] {String.class, long.class}, first, 900L);
		WalletBalanceCache stored = new WalletBalanceCache(rig.store,
				() -> rig.vault.unlocked);
		assertNull("not stored for the wallet that is open now",
				stored.read(second));
		assertNull("dropped, the wallet it was read from is closed",
				stored.read(first));
		VaultViewModelRig.invoke(vm, "rememberSeenBtc",
				new Class<?>[] {String.class, long.class}, second, 700L);
		assertEquals(700L, stored.read(second).amount);
		assertNull(stored.read(first));
		String scan = new String(java.nio.file.Files.readAllBytes(
				java.nio.file.Paths.get("src/main/java/com/professor/zerion/"
						+ "android/vault/ui/VaultViewModel.java")),
				java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(scan.contains(
				"rememberSeenBtc(w.walletId(), r.balanceSat);"));
	}

	@Test
	public void aBitcoinWalletWithItsOwnPasswordIsNeverStoredAfterASync()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		String locked = rig.store.createWallet(WalletCoin.BTC, "Locked",
				WORDS.toCharArray(), "own wallet pass".toCharArray());
		setCurrentWallet(vm, locked);
		VaultViewModelRig.invoke(vm, "rememberSeenBtc",
				new Class<?>[] {String.class, long.class}, locked, 900L);
		assertTrue(rig.store.walletIdsWithSecret(
				WalletBalanceCache.ITEM_NAME).isEmpty());
	}

	@Test
	public void addingAPasswordToAWalletRemovesItsStoredBalance()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "wallet-pass");
		String id = rig.store.createWallet(WalletCoin.BTC, "Daily",
				WORDS.toCharArray(), null);
		new WalletBalanceCache(rig.store, () -> rig.vault.unlocked)
				.remember(id, 700L);
		assertEquals(Collections.singletonList(id), rig.store
				.walletIdsWithSecret(WalletBalanceCache.ITEM_NAME));
		vm.changeBtcWalletPassword(id, "Daily", "wallet-pass".toCharArray(),
				"own wallet pass".toCharArray());
		settle();
		List<WalletRecord> now = rig.store.listWallets();
		assertEquals(1, now.size());
		assertTrue(now.get(0).hasPassword);
		assertTrue(rig.store.walletIdsWithSecret(
				WalletBalanceCache.ITEM_NAME).isEmpty());
		vm.loadHomeWallets();
		settle();
		assertEquals(VaultHomeWallets.State.OWN_PASSWORD,
				vm.getHomeWallets().getValue().get(0).state);
	}

	private static void setCurrentWallet(VaultViewModel vm, String id)
			throws Exception {
		java.lang.reflect.Field f =
				VaultViewModel.class.getDeclaredField("currentWalletId");
		f.setAccessible(true);
		f.set(vm, id);
	}

	private static void assertClosed(List<VaultHomeWallets.Row> rows) {
		assertEquals(2, rows.size());
		for (VaultHomeWallets.Row r : rows) {
			assertEquals(VaultHomeWallets.State.CLOSED, r.state);
			assertFalse(r.showsAmount());
		}
	}

	@SafeVarargs
	private static Map<String, WalletBalanceCache.Seen> merge(
			Map<String, WalletBalanceCache.Seen>... parts) {
		Map<String, WalletBalanceCache.Seen> out = new HashMap<>();
		for (Map<String, WalletBalanceCache.Seen> p : parts) out.putAll(p);
		return out;
	}
}
