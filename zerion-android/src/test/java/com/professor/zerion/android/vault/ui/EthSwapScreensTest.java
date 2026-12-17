package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.swap.SwapAddressKit;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.SwapException;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorAffiliate;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthSwapScreensTest {

	private static final class Recorder implements EthSwapScreens.ReviewHost {
		final List<String> credentials = new ArrayList<>();
		int cancelled;

		@Override
		public void confirm(char[] credential, char[] walletPassword) {
			credentials.add(new String(credential));
		}

		@Override
		public void cancelled() {
			cancelled++;
		}
	}

	private static final WalletBalanceCache.Asset ETH =
			WalletBalanceCache.Asset.ETH;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;

	private static final class Asked implements EthSwapScreens.FormHost {
		final List<ThorSwapService.Request> requests = new ArrayList<>();
		final List<SwapChain> scans = new ArrayList<>();

		@Override
		public void quote(ThorSwapService.Request request) {
			requests.add(request);
		}

		@Override
		public void scan(SwapChain chain) {
			scans.add(chain);
		}
	}

	private static final class AskedBitcoin
			implements EthSwapScreens.BitcoinFormHost {
		final List<String> wallets = new ArrayList<>();
		final List<SwapAsset> assets = new ArrayList<>();
		final List<String> addresses = new ArrayList<>();
		final List<SwapChain> scans = new ArrayList<>();

		@Override
		public void quote(String ethWalletId, SwapAsset to,
				String outsideAddress, long amountSat, int toleranceBps) {
			wallets.add(ethWalletId);
			assets.add(to);
			addresses.add(outsideAddress);
		}

		@Override
		public void scan(SwapChain chain) {
			scans.add(chain);
		}
	}

	private static List<EthViewModel.WalletItem> twoWallets() {
		return Arrays.asList(
				new EthViewModel.WalletItem("w1", "Own", false,
						Arrays.asList(ETH, DAI)),
				new EthViewModel.WalletItem("w2", "Other", false,
						Arrays.asList(ETH, USDT)));
	}

	private static EthSwapScreens.Form form(FragmentActivity a, Asked host) {
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				EthSwapScreensTest::twoWallets, ArrayList::new, () -> {
				}, Arrays.asList(ETH, DAI), null, host);
		f.dialog.show();
		idle();
		return f;
	}

	private static List<SwapAsset> wideList() {
		return Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.ETH), SwapAsset.of(ThorAsset.DAI),
				SwapAsset.of(ThorAsset.USDT), SwapAsset.parse("AVAX.AVAX"),
				SwapAsset.parse("BSC.USDT-0X55D398326F99059FF775485246999027"
						+ "B3197955"), SwapAsset.parse("DOGE.DOGE"),
				SwapAsset.parse("LTC.LTC"), SwapAsset.rune(),
				SwapAsset.parse("XRP.XRP"));
	}

	private static void type(View root, int id, String text) {
		((EditText) root.findViewById(id)).setText(text);
	}

	private static String error(View root, int id) {
		CharSequence e = ((TextInputLayout) root.findViewById(id)).getError();
		return e == null ? null : e.toString();
	}

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static String allText(View v) {
		StringBuilder sb = new StringBuilder();
		collect(v, sb);
		return sb.toString();
	}

	private static void collect(View v, StringBuilder sb) {
		if (v.getVisibility() != View.VISIBLE) return;
		if (v instanceof TextView && !(v instanceof EditText)) {
			sb.append(((TextView) v).getText()).append('\n');
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), sb);
		}
	}

	private static ThorSwapService.Review review(ThorSwapTestKit kit)
			throws Exception {
		return kit.service.quote(kit.ethToUsdt());
	}

	@Test
	public void reviewShowsAmountsFeesAndTheInboundAddress() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = review(kit);
		FragmentActivity a = host();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, false,
				true, new Recorder());
		screen.dialog.show();
		idle();
		View root = screen.dialog.findViewById(R.id.eth_swap_review_rows)
				.getRootView();
		String text = allText(root);
		assertTrue(text.contains("298 USDT"));
		assertTrue(text, text.contains("293.5399 USDT"));
		java.util.Calendar cal = java.util.Calendar.getInstance();
		cal.setTimeInMillis(r.swap.expiry * 1000L);
		assertTrue(text, text.contains(String.valueOf(
				cal.get(java.util.Calendar.YEAR))));
		assertFalse(text.contains(a.getString(R.string.eth_warning_fee_disagree)));
		assertTrue(text.contains("1.5 USDT (0.5%)"));
		assertTrue(text.contains("0.5 USDT"));
		assertTrue(text.contains(r.swap.vault));
		assertTrue(text.contains(r.swap.destination));
		assertTrue(text.contains(a.getString(R.string.eth_swap_review_minimum)));
		assertTrue(text.contains(a.getString(
				R.string.eth_swap_review_fee_outbound)));
		assertTrue(text.contains(a.getString(R.string.eth_swap_review_fee_zerion)));
		assertTrue(text.contains(a.getString(
				R.string.eth_swap_review_network_total)));
		assertTrue(text.contains("0.1 ETH"));
		assertEquals(View.GONE, screen.dialog.findViewById(
				R.id.eth_swap_til_wallet_password).getVisibility());
		assertEquals(ThorAffiliate.BPS, r.swap.affiliate.bps);
		screen.close();
	}

	@Test
	public void confirmHandsOverTheCredentialAndClearsTheField()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = review(kit);
		Recorder rec = new Recorder();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(host(), r, true,
				true, rec);
		screen.dialog.show();
		idle();
		EditText cred = screen.dialog.findViewById(R.id.eth_swap_credential);
		EditText pw = screen.dialog.findViewById(R.id.eth_swap_wallet_password);
		assertFalse(cred.isSaveEnabled());
		assertFalse(pw.isSaveEnabled());
		cred.setText("2468");
		screen.dialog.findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertTrue(rec.credentials.isEmpty());
		pw.setText("wall");
		screen.dialog.findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertEquals(1, rec.credentials.size());
		assertEquals("2468", rec.credentials.get(0));
		assertEquals(0, cred.getText().length());
		assertFalse(screen.dialog.isShowing());
		assertFalse(screen.isOpen());
		assertEquals(0, rec.cancelled);
	}

	@Test
	public void dismissingTheReviewCancelsIt() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		Recorder rec = new Recorder();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(host(),
				review(kit), false, false, rec);
		screen.dialog.show();
		idle();
		screen.dialog.dismiss();
		idle();
		assertEquals(1, rec.cancelled);
		assertFalse(screen.isOpen());
	}

	@Test
	public void reviewShowsThePlanWarnings() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		kit.rig.feesDisagree();
		ThorSwapService.Review r = review(kit);
		FragmentActivity a = host();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, false,
				true, new Recorder());
		screen.dialog.show();
		idle();
		String text = allText(screen.dialog.findViewById(
				R.id.eth_swap_review_warnings));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_warning_fee_disagree)));
		screen.close();
	}

	@Test
	public void ownWalletsAreOfferedOnlyWhereTheTokenIsShown() {
		FragmentActivity a = host();
		List<EthViewModel.WalletItem> wallets = twoWallets();
		assertEquals(Arrays.asList(ETH, USDT),
				EthSwapScreens.shownIn("w1", Arrays.asList(ETH, DAI), wallets,
						"w2"));
		assertEquals(Arrays.asList(ETH, DAI),
				EthSwapScreens.shownIn("w1", Arrays.asList(ETH, DAI), wallets,
						"w1"));
		assertEquals(Collections.singletonList(ETH),
				EthSwapScreens.shownIn("w1", Arrays.asList(ETH, DAI), wallets,
						"gone"));
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked);
		View root = f.screen.root;
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.eth_swap_from_dai).getVisibility());
		assertEquals(View.GONE,
				root.findViewById(R.id.eth_swap_from_usdt).getVisibility());
		assertEquals(ThorAsset.DAI, f.receiver.asset().own);
		assertFalse(f.receiver.outside());
		EthSwapScreens.Target own = f.receiver.target();
		assertNotNull(own);
		assertEquals("w1", own.walletId);
		assertNull(own.outsideAddress);
		f.receiver.select(SwapAsset.of(ThorAsset.USDT));
		idle();
		assertNull(f.receiver.target());
		idle();
		type(root, R.id.eth_swap_amount, "0.1");
		root.getRootView().findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertTrue(asked.requests.isEmpty());
		f.dialog.dismiss();

		AskedBitcoin bitcoin = new AskedBitcoin();
		EthSwapScreens.Form fromBitcoin = EthSwapScreens.openBitcoinForm(a,
				Collections.singletonList(new VaultViewModel.SwapTarget("w2",
						"Other", false, Arrays.asList(ETH, USDT))), 50_000L,
				bitcoin);
		fromBitcoin.dialog.show();
		idle();
		assertEquals(ThorAsset.ETH, fromBitcoin.receiver.asset().own);
		EthSwapScreens.Target ether = fromBitcoin.receiver.target();
		assertNotNull(ether);
		assertEquals("w2", ether.walletId);
		fromBitcoin.receiver.select(SwapAsset.of(ThorAsset.USDT));
		EthSwapScreens.Target tether = fromBitcoin.receiver.target();
		assertNotNull(tether);
		assertEquals("w2", tether.walletId);
		fromBitcoin.receiver.select(SwapAsset.of(ThorAsset.DAI));
		assertNull(fromBitcoin.receiver.target());
		assertEquals(a.getString(R.string.eth_swap_no_wallet_shows),
				ShadowToast.getTextOfLatestToast());
		fromBitcoin.dialog.dismiss();
	}

	@Test
	public void theListKeepsAppAssetsFirstAndFiltersByNameNetworkAndContract() {
		List<SwapAsset> fallback = EthSwapScreens.choices(null, ThorAsset.ETH);
		assertEquals(Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.DAI), SwapAsset.of(ThorAsset.USDT)),
				fallback);
		List<SwapAsset> wide = new ArrayList<>(wideList());
		wide.add(SwapAsset.parse("NEW.COIN"));
		wide.add(SwapAsset.parse("DOGE.DOGE"));
		List<SwapAsset> list = EthSwapScreens.choices(wide, ThorAsset.ETH);
		assertEquals(9, list.size());
		assertEquals(ThorAsset.BTC, list.get(0).own);
		assertEquals(ThorAsset.DAI, list.get(1).own);
		assertEquals(ThorAsset.USDT, list.get(2).own);
		for (SwapAsset s : list) {
			assertTrue(s.pool(), s.supported());
			assertFalse(s.pool(), s.own == ThorAsset.ETH);
		}
		assertEquals(Collections.singletonList("DOGE.DOGE"),
				pools(EthSwapScreens.filter(list, " doge ")));
		assertEquals(Arrays.asList("ETH.USDT-0XDAC17F958D2EE523A2206206994597C"
						+ "13D831EC7", "BSC.USDT-0X55D398326F99059FF775485246"
						+ "999027B3197955"),
				pools(EthSwapScreens.filter(list, "usdt")));
		assertEquals(Collections.singletonList("BSC.USDT-0X55D398326F99059FF7"
						+ "75485246999027B3197955"),
				pools(EthSwapScreens.filter(list, "bnb smart")));
		assertEquals(Collections.singletonList("BSC.USDT-0X55D398326F99059FF7"
						+ "75485246999027B3197955"),
				pools(EthSwapScreens.filter(list, "0x55d398")));
		assertTrue(EthSwapScreens.filter(list, "nothing here").isEmpty());
		assertEquals(list, EthSwapScreens.filter(list, ""));
	}

	private static List<String> pools(List<SwapAsset> assets) {
		List<String> out = new ArrayList<>();
		for (SwapAsset a : assets) out.add(a.pool());
		return out;
	}

	@Test
	public void pickingAnAssetWithoutAnAppWalletAsksForAnAddress()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked);
		View root = f.screen.root;
		f.offered(wideList());
		idle();
		assertEquals(a.getString(R.string.eth_swap_assets_ready, 9),
				((TextView) root.findViewById(R.id.eth_swap_assets_note))
						.getText().toString());
		assertEquals(ThorAsset.DAI, f.receiver.asset().own);
		assertEquals(View.GONE,
				root.findViewById(R.id.eth_swap_outside_box).getVisibility());
		root.findViewById(R.id.eth_swap_to_asset).performClick();
		idle();
		android.app.Dialog picker = ShadowDialog.getLatestDialog();
		ViewGroup rows = picker.findViewById(R.id.eth_swap_asset_list);
		assertEquals(9, rows.getChildCount());
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("zzz");
		idle();
		assertEquals(0, rows.getChildCount());
		assertEquals(View.VISIBLE, picker.findViewById(
				R.id.eth_swap_filter_empty).getVisibility());
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("doge");
		idle();
		assertEquals(1, rows.getChildCount());
		assertTrue(allText(rows).contains(a.getString(
				R.string.eth_swap_asset_on_chain, "DOGE", "Dogecoin")));
		rows.getChildAt(0).performClick();
		idle();
		assertFalse(picker.isShowing());
		assertEquals("DOGE.DOGE", f.receiver.asset().pool());
		assertTrue(f.receiver.outside());
		assertFalse(root.findViewById(R.id.eth_swap_where_own).isEnabled());
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.eth_swap_outside_box).getVisibility());
		assertEquals(View.GONE,
				root.findViewById(R.id.eth_swap_to_wallet).getVisibility());

		type(root, R.id.eth_swap_amount, "0.1");
		View primary = root.getRootView().findViewById(R.id.vt_frame_primary);
		primary.performClick();
		idle();
		assertEquals(a.getString(R.string.eth_swap_address_invalid, "Dogecoin"),
				error(root, R.id.eth_swap_til_address));
		String doge = SwapAddressKit.sample(SwapChain.DOGE);
		type(root, R.id.eth_swap_address, SwapAddressKit.sample(SwapChain.LTC));
		primary.performClick();
		idle();
		assertNotNull(error(root, R.id.eth_swap_til_address));
		type(root, R.id.eth_swap_address, doge.substring(0, doge.length() - 1)
				+ (doge.endsWith("2") ? "3" : "2"));
		primary.performClick();
		idle();
		assertNotNull(error(root, R.id.eth_swap_til_address));
		assertTrue(asked.requests.isEmpty());
		type(root, R.id.eth_swap_address, "  " + doge + "\n");
		primary.performClick();
		idle();
		assertNull(error(root, R.id.eth_swap_til_address));
		assertEquals(1, asked.requests.size());
		ThorSwapService.Request r = asked.requests.get(0);
		assertTrue(r.outside);
		assertEquals("", r.toWalletId);
		assertEquals(doge, r.destination);
		assertEquals("DOGE.DOGE", r.to.pool());
		assertEquals(ThorAsset.ETH, r.from);
		assertEquals("w1", r.fromWalletId);

		f.receiver.select(SwapAsset.parse("LTC.LTC"));
		idle();
		assertEquals("", ((EditText) root.findViewById(R.id.eth_swap_address))
				.getText().toString());
		f.dialog.dismiss();
	}

	@Test
	public void anAppAssetCanGoToAnotherAddressAndNothingIsPastedUnasked()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		String evm = SwapAddressKit.sample(SwapChain.ETH);
		android.content.ClipboardManager cm = (android.content.ClipboardManager)
				a.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
		cm.setPrimaryClip(android.content.ClipData.newPlainText("x", evm));
		EthSwapScreens.Form f = form(a, asked);
		View root = f.screen.root;
		EditText address = root.findViewById(R.id.eth_swap_address);
		assertEquals("", address.getText().toString());
		assertFalse(address.isSaveEnabled());
		((MaterialButtonToggleGroup) root.findViewById(
				R.id.eth_swap_where_group)).check(R.id.eth_swap_where_outside);
		idle();
		assertTrue(f.receiver.outside());
		assertEquals("", address.getText().toString());
		root.findViewById(R.id.eth_swap_address_paste).performClick();
		idle();
		assertEquals(evm, address.getText().toString());
		type(root, R.id.eth_swap_amount, "0.1");
		root.getRootView().findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertEquals(1, asked.requests.size());
		ThorSwapService.Request r = asked.requests.get(0);
		assertTrue(r.outside);
		assertEquals(ThorAsset.DAI, r.to.own);
		assertEquals(evm.toLowerCase(java.util.Locale.ROOT), r.destination);
		assertEquals("", r.toWalletId);
		f.dialog.dismiss();
	}

	@Test
	public void aScannedCodeFillsOnlyAnAddressOfTheChosenNetwork()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked);
		View root = f.screen.root;
		f.offered(wideList());
		f.receiver.select(SwapAsset.parse("DOGE.DOGE"));
		idle();
		EditText address = root.findViewById(R.id.eth_swap_address);
		root.findViewById(R.id.eth_swap_address_scan).performClick();
		assertEquals(Collections.singletonList(SwapChain.DOGE), asked.scans);
		String doge = SwapAddressKit.sample(SwapChain.DOGE);
		f.scanned(SwapChain.LTC, SwapAddressKit.sample(SwapChain.LTC));
		assertEquals("", address.getText().toString());
		f.scanned(SwapChain.DOGE, SwapAddressKit.sample(SwapChain.LTC));
		assertEquals("", address.getText().toString());
		assertEquals(a.getString(R.string.eth_swap_scan_not_address,
				"Dogecoin"), ShadowToast.getTextOfLatestToast());
		f.scanned(SwapChain.DOGE, "dogecoin:" + doge + "?dt=77");
		assertEquals("", address.getText().toString());
		assertEquals(a.getString(R.string.eth_swap_scan_needs_tag),
				ShadowToast.getTextOfLatestToast());
		f.scanned(SwapChain.DOGE, "dogecoin:" + doge + "?amount=5");
		assertEquals(doge, address.getText().toString());
		String amount = ((EditText) root.findViewById(R.id.eth_swap_amount))
				.getText().toString();
		assertEquals("", amount);
		f.receiver.select(SwapAsset.of(ThorAsset.DAI));
		idle();
		f.scanned(SwapChain.ETH, SwapAddressKit.sample(SwapChain.ETH));
		assertEquals("", address.getText().toString());
		f.dialog.dismiss();
	}

	@Test
	public void aFailedListKeepsTheAppAssetsAndSaysSo() {
		FragmentActivity a = host();
		EthSwapScreens.Form f = form(a, new Asked());
		f.offered(null);
		assertEquals(a.getString(R.string.eth_swap_assets_failed),
				((TextView) f.screen.root.findViewById(
						R.id.eth_swap_assets_note)).getText().toString());
		assertEquals(3, f.receiver.choices().size());
		f.offered(Arrays.asList(SwapAsset.of(ThorAsset.ETH),
				SwapAsset.of(ThorAsset.BTC), SwapAsset.parse("LTC.LTC")));
		assertEquals(ThorAsset.BTC, f.receiver.asset().own);
		assertEquals(2, f.receiver.choices().size());
		f.dialog.dismiss();
	}

	@Test
	public void bitcoinToAnotherAddressNamesTheWalletThatListsTheSwap()
			throws Exception {
		FragmentActivity a = host();
		AskedBitcoin asked = new AskedBitcoin();
		EthSwapScreens.Form f = EthSwapScreens.openBitcoinForm(a,
				Arrays.asList(new VaultViewModel.SwapTarget("w1", "First",
								false, Collections.singletonList(ETH)),
						new VaultViewModel.SwapTarget("w2", "Second", false,
								Arrays.asList(ETH, USDT))), 5_000_000L, asked);
		f.dialog.show();
		idle();
		View root = f.screen.root;
		f.offered(wideList());
		f.receiver.select(SwapAsset.parse("XRP.XRP"));
		idle();
		assertEquals(a.getString(R.string.eth_swap_kept_in_wallet, "First"),
				((TextView) root.findViewById(R.id.eth_swap_to_wallet))
						.getText().toString());
		String xrp = SwapAddressKit.sample(SwapChain.XRP);
		type(root, R.id.eth_swap_address, xrp);
		type(root, R.id.eth_swap_amount, "0.01");
		root.getRootView().findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertEquals(Collections.singletonList("w1"), asked.wallets);
		assertEquals(Collections.singletonList(xrp), asked.addresses);
		assertEquals("XRP.XRP", asked.assets.get(0).pool());
		f.receiver.select(SwapAsset.of(ThorAsset.ETH));
		idle();
		root.getRootView().findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertEquals(Arrays.asList("w1", "w1"), asked.wallets);
		assertNull(asked.addresses.get(1));
		f.dialog.dismiss();
	}

	@Test
	public void reviewOfAnOutsideSwapShowsTheWholeAddressAndTheWarning()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		String tron = SwapAddressKit.sample(SwapChain.TRON);
		String pool = "TRON.USDT-TR7NHQJEKQXGTCI8Q8ZY4PL8OTSZGJLJ6T";
		ThorSwapService.Review r = kit.service.quote(kit.ethToOutside(pool,
				tron));
		assertTrue(r.swap.outside());
		FragmentActivity a = host();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, false,
				true, new Recorder());
		screen.dialog.show();
		idle();
		View root = screen.dialog.findViewById(R.id.eth_swap_review_rows)
				.getRootView();
		String text = allText(root);
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_asset_on_chain, "USDT", "Tron")));
		assertTrue(text, text.contains(r.swap.to.pool()));
		assertTrue(text, text.contains(tron + "\n"));
		assertEquals(tron, ((TextView) root.findViewById(
				R.id.eth_swap_review_destination)).getText().toString());
		assertNull(((TextView) root.findViewById(
				R.id.eth_swap_review_destination)).getEllipsize());
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_review_to_outside)));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_review_outside_warning)));
		String receive = ((TextView) root.findViewById(
				R.id.eth_swap_review_receive)).getText().toString();
		assertTrue(receive, receive.endsWith(" USDT"));
		assertEquals(8, receive.substring(receive.indexOf('.') + 1,
				receive.indexOf(' ')).length());
		screen.close();

		ThorSwapTestKit plain = new ThorSwapTestKit();
		EthSwapScreens.Review own = EthSwapScreens.openReview(a,
				plain.service.quote(plain.ethToUsdt()), false, true,
				new Recorder());
		own.dialog.show();
		idle();
		View ownRoot = own.dialog.findViewById(R.id.eth_swap_review_rows)
				.getRootView();
		String ownText = allText(ownRoot);
		assertFalse(ownText.contains(a.getString(
				R.string.eth_swap_review_outside_warning)));
		assertFalse(ownText.contains(a.getString(
				R.string.eth_swap_review_to_outside)));
		assertTrue(ownText.contains(a.getString(
				R.string.eth_swap_asset_on_chain, "USDT", "Ethereum")));
		assertTrue(ownText.contains(ThorAsset.USDT.pool()));
		own.close();
	}

	@Test
	public void theNewRefusalsHaveTheirOwnText() {
		FragmentActivity a = host();
		assertEquals(R.string.eth_swap_error_destination_network,
				EthErrorText.messageFor(new SwapException(
						SwapException.Reason.DESTINATION_NETWORK)));
		assertEquals(R.string.eth_swap_error_memo_does_not_fit,
				EthErrorText.messageFor(new SwapException(
						SwapException.Reason.MEMO_TOO_LONG)));
		assertTrue(a.getString(R.string.eth_swap_error_memo_does_not_fit)
				.contains("80"));
		for (SwapException.Reason r : SwapException.Reason.values()) {
			assertFalse(a.getString(EthErrorText.messageFor(r)).isEmpty());
		}
	}

	@Test
	public void historyOfAnOutsideSwapShowsTheAddressAndDoesNotClaimArrival()
			throws Exception {
		FragmentActivity a = host();
		String doge = SwapAddressKit.sample(SwapChain.DOGE);
		SwapJournal.Record out = new SwapJournal.Record("c3", 7L, "w1", "",
				ThorAsset.ETH, SwapAsset.parse("DOGE.DOGE"), BigInteger.TEN,
				BigInteger.ONE, BigInteger.ONE, doge,
				"=:DOGE.DOGE:" + doge + ":1/1/0", "0x00", 55L,
				Collections.singletonList("ab"),
				SwapJournal.Stage.COMPLETED, "");
		SwapJournal.Record own = new SwapJournal.Record("c4", 8L, "w1", "w2",
				ThorAsset.ETH, ThorAsset.USDT, BigInteger.TEN, BigInteger.ONE,
				BigInteger.ONE, "0x11", "=:x", "0x00", 55L,
				Collections.singletonList("cd"),
				SwapJournal.Stage.COMPLETED, "");
		assertEquals(R.string.eth_swap_stage_paid_out,
				EthSwapScreens.stageLabel(out));
		assertEquals(R.string.eth_swap_stage_completed,
				EthSwapScreens.stageLabel(own));
		assertEquals(R.string.eth_swap_stage_outbound,
				EthSwapScreens.stageLabel(out.with(SwapJournal.Stage.OUTBOUND,
						out.depositHashes, "")));
		androidx.appcompat.app.AlertDialog d = EthSwapScreens.history(a,
				Arrays.asList(out, own), () -> {
				});
		d.show();
		idle();
		String text = allText(d.getWindow().getDecorView());
		assertTrue(text, text.contains(doge + "\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_stage_paid_out)));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_stage_completed)));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_asset_on_chain, "DOGE", "Dogecoin")));
		assertFalse(text.contains("0x11"));
		d.dismiss();
	}
}
