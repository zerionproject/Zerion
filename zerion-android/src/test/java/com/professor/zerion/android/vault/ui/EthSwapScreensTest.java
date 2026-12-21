package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcDepositPlans;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.swap.SwapAddressKit;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.SwapException;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorAffiliate;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;
import com.professor.zerion.android.vault.wallet.swap.ThorTestWallets;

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
import java.util.Locale;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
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
		final List<Dialog> tracked = new ArrayList<>();
		final List<String> checked = new ArrayList<>();

		@Override
		public void quote(ThorSwapService.Request request) {
			requests.add(request);
		}

		@Override
		public void scan(SwapChain chain) {
			scans.add(chain);
		}

		@Override
		public void track(Dialog dialog) {
			tracked.add(dialog);
		}

		@Override
		public void caseChecked(SwapChain chain, String entered) {
			checked.add(chain.id() + ":" + entered);
		}

		final List<String> walletChecks = new ArrayList<>();
		final List<ThorSwapService.CheckedWallet> dropped = new ArrayList<>();
		long lastCheck = EthSwapScreens.NO_REQUEST;

		@Override
		public long checkWallet(String walletId, char[] password) {
			walletChecks.add(walletId + "|" + (password == null ? "none"
					: java.util.Arrays.equals(password,
					ThorTestWallets.password()) ? "right" : "wrong"));
			if (password != null) java.util.Arrays.fill(password, '\0');
			lastCheck = walletChecks.size();
			return lastCheck;
		}

		@Override
		public void dropChecked(ThorSwapService.CheckedWallet wallet) {
			dropped.add(wallet);
		}
	}

	private static final class AskedBitcoin
			implements EthSwapScreens.BitcoinFormHost {
		final List<ThorSwapService.CheckedWallet> proofs = new ArrayList<>();
		final List<String> wallets = new ArrayList<>();
		final List<SwapAsset> assets = new ArrayList<>();
		final List<String> addresses = new ArrayList<>();
		final List<Long> amounts = new ArrayList<>();
		final List<Integer> tolerances = new ArrayList<>();
		final List<SwapChain> scans = new ArrayList<>();

		@Override
		public void quote(String ethWalletId, SwapAsset to,
				String outsideAddress, ThorSwapService.CheckedWallet checked,
				long amountSat, int toleranceBps) {
			proofs.add(checked);
			wallets.add(ethWalletId);
			assets.add(to);
			addresses.add(outsideAddress);
			amounts.add(amountSat);
			tolerances.add(toleranceBps);
		}

		@Override
		public void scan(SwapChain chain) {
			scans.add(chain);
		}

		final List<Dialog> tracked = new ArrayList<>();
		final List<String> checked = new ArrayList<>();

		@Override
		public void track(Dialog dialog) {
			tracked.add(dialog);
		}

		@Override
		public void caseChecked(SwapChain chain, String entered) {
			checked.add(chain.id() + ":" + entered);
		}

		final List<String> walletChecks = new ArrayList<>();
		final List<ThorSwapService.CheckedWallet> dropped = new ArrayList<>();
		long lastCheck = EthSwapScreens.NO_REQUEST;

		@Override
		public long checkWallet(String walletId, char[] password) {
			walletChecks.add(walletId + "|" + (password == null ? "none"
					: java.util.Arrays.equals(password,
					ThorTestWallets.password()) ? "right" : "wrong"));
			if (password != null) java.util.Arrays.fill(password, '\0');
			lastCheck = walletChecks.size();
			return lastCheck;
		}

		@Override
		public void dropChecked(ThorSwapService.CheckedWallet wallet) {
			dropped.add(wallet);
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

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static List<String> items(Dialog d) {
		android.widget.ListAdapter list = ((AlertDialog) d).getListView()
				.getAdapter();
		List<String> out = new ArrayList<>();
		for (int i = 0; i < list.getCount(); i++) {
			out.add(list.getItem(i).toString());
		}
		return out;
	}

	private static void choose(Dialog d, String item) {
		android.widget.ListView list = ((AlertDialog) d).getListView();
		int at = items(d).indexOf(item);
		assertTrue(item, at >= 0);
		list.performItemClick(null, at, list.getAdapter().getItemId(at));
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
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, "Own", false,
				true, new Recorder());
		screen.dialog.show();
		idle();
		View root = screen.dialog.findViewById(R.id.eth_swap_review_rows)
				.getRootView();
		String text = allText(root);
		assertEquals("0.1 ETH", text(root, R.id.eth_swap_review_pay));
		assertEquals(EthSwapScreens.ABOUT + "298 USDT",
				text(root, R.id.eth_swap_review_receive));
		assertEquals(EthSwapNames.spoken(a, SwapAsset.of(ThorAsset.ETH)),
				root.findViewById(R.id.eth_swap_review_pay_asset)
						.getContentDescription().toString());
		assertEquals(EthSwapNames.spoken(a, r.swap.to), root.findViewById(
				R.id.eth_swap_review_receive_asset).getContentDescription()
				.toString());
		assertTrue(text, text.contains(a.getString(R.string.eth_swap_from)
				+ "\nETH\nETH\nEthereum\n0.1 ETH\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_receive_about) + "\nUSDT\nUSDT\nEthereum"
				+ EthSwapNames.GAP + "ERC-20\n" + EthSwapScreens.ABOUT
				+ "298 USDT\n"));
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_minimum)
				+ "\n293.5399 USDT\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_network_fee_most) + "\n" + EthText.amount(
				WalletBalanceCache.Asset.ETH, r.plan.feeCap()) + "\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_service_fee) + "\n1.5 USDT (0.5%)\n"));
		String took = EthSwapScreens.timeText(a, r.totalSwapSeconds());
		assertEquals(took != null, text.contains(a.getString(
				R.string.eth_sw9_time) + "\n"));
		if (took != null) {
			assertTrue(text, text.contains(a.getString(R.string.eth_sw9_time)
					+ "\n" + took + "\n"));
		}
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_recipient)
				+ "\n" + r.swap.destination + "\n"));
		assertFalse(text.contains(a.getString(R.string.eth_warning_fee_disagree)));
		assertFalse(text.contains(r.swap.vault));
		assertFalse(text.contains(ThorAsset.USDT.pool()));
		assertFalse(text.contains(a.getString(R.string.eth_swap_notice_network)));
		assertFalse(text.contains(a.getString(
				R.string.eth_swap_review_streaming)));
		assertFalse(text.contains(a.getString(
				R.string.eth_swap_review_fee_outbound)));
		for (int warning : new int[] {R.id.eth_swap_review_outside,
				R.id.eth_swap_review_contract_note,
				R.id.eth_swap_review_low_liquidity, R.id.eth_swap_review_pool}) {
			assertEquals(View.GONE, root.findViewById(warning).getVisibility());
		}
		assertEquals(View.GONE, screen.dialog.findViewById(
				R.id.eth_swap_til_wallet_password).getVisibility());
		assertEquals(ThorAffiliate.BPS, r.swap.affiliate.bps);
		View info = root.findViewById(R.id.eth_swap_review_info);
		float density = a.getResources().getDisplayMetrics().density;
		assertTrue(info.getMinimumHeight() >= (int) (48 * density));
		assertFalse(screen.detailsOpen());

		String more = details(screen);
		java.util.Calendar cal = java.util.Calendar.getInstance();
		cal.setTimeInMillis(r.swap.expiry * 1000L);
		assertTrue(more, more.contains(String.valueOf(
				cal.get(java.util.Calendar.YEAR))));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_fee_outbound) + "\n0.5 USDT\n"));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_fee_zerion) + "\n1.5 USDT (0.5%)\n"));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_fee_liquidity)));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_network_total) + "\n" + EthText.amount(
				WalletBalanceCache.Asset.ETH, r.plan.feeCap()) + "\n"));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_deposit_address) + "\n" + r.swap.vault
				+ "\n"));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_router) + "\n"
				+ r.swap.router.toChecksumString() + "\n"));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_to_address) + "\n" + r.swap.destination
				+ "\n"));
		assertTrue(more, more.contains(a.getString(R.string.eth_sw9_asset_id)
				+ "\n" + ThorAsset.USDT.pool() + "\n"));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_streaming)));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_notice_network)));
		assertFalse(more.contains(a.getString(
				R.string.eth_swap_review_outside_warning)));
		Dialog sheet = ShadowDialog.getLatestDialog();
		info.performClick();
		idle();
		assertSame(sheet, ShadowDialog.getLatestDialog());
		screen.close();
		idle();
		assertFalse(sheet.isShowing());
		assertFalse(screen.detailsOpen());

		EthSwapScreens.Review named = EthSwapScreens.openReview(a, r, "Own",
				false, true, "Savings", new Recorder());
		named.dialog.show();
		idle();
		assertEquals("Savings", text(reviewRoot(named),
				R.id.eth_swap_review_destination));
		assertFalse(allText(reviewRoot(named)).contains(r.swap.destination));
		assertTrue(details(named).contains(r.swap.destination + "\n"));
		named.dialog.dismiss();
		idle();
		assertFalse(named.detailsOpen());
		assertFalse(ShadowDialog.getLatestDialog().isShowing());
	}

	private static String details(EthSwapScreens.Review screen) {
		reviewRoot(screen).findViewById(R.id.eth_swap_review_info)
				.performClick();
		idle();
		assertTrue(screen.detailsOpen());
		Dialog d = ShadowDialog.getLatestDialog();
		assertTrue(SecureDialogs.isProtected(d.getWindow()));
		return allText(d.findViewById(R.id.eth_sw9_details_rows)
				.getRootView());
	}

	@Test
	public void confirmHandsOverTheCredentialAndClearsTheField()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = review(kit);
		Recorder rec = new Recorder();
		EthSwapScreens.Review screen = EthSwapScreens.openReview(host(), r, "Own", true,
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
				review(kit), "Own", false, false, rec);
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
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, "Own", false,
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
	public void ownWalletsAreOfferedOnlyWhereTheTokenIsShown()
			throws Exception {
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
		assertEquals(Arrays.asList(ThorAsset.ETH, ThorAsset.DAI),
				f.payer.assets());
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
		assertFalse(root.findViewById(R.id.eth_swap_review).isEnabled());
		root.findViewById(R.id.eth_swap_review).performClick();
		idle();
		assertTrue(asked.requests.isEmpty());
		f.dialog.dismiss();

		AskedBitcoin bitcoin = new AskedBitcoin();
		EthSwapScreens.Form fromBitcoin = EthSwapScreens.openBitcoinForm(a,
				"Savings",
				Collections.singletonList(new VaultViewModel.SwapTarget("w2",
						"Other", false, Arrays.asList(ETH, USDT))), 50_000L,
				bitcoin);
		fromBitcoin.dialog.show();
		idle();
		assertEquals(ThorAsset.ETH, fromBitcoin.receiver.asset().own);
		assertNull(fromBitcoin.receiver.target());
		idle();
		choose(ShadowDialog.getLatestDialog(), "Other");
		idle();
		assertEquals(Collections.singletonList("w2|none"),
				bitcoin.walletChecks);
		ThorSwapService.CheckedWallet proof = SwapWalletChecks.deliver(
				fromBitcoin, bitcoin.lastCheck, "w2");
		EthSwapScreens.Target ether = fromBitcoin.receiver.target();
		assertNotNull(ether);
		assertEquals("w2", ether.walletId);
		assertSame(proof, ether.checked);
		fromBitcoin.receiver.select(SwapAsset.of(ThorAsset.USDT));
		EthSwapScreens.Target tether = fromBitcoin.receiver.target();
		assertNotNull(tether);
		assertEquals("w2", tether.walletId);
		assertSame(proof, tether.checked);
		fromBitcoin.receiver.select(SwapAsset.of(ThorAsset.DAI));
		assertNull(fromBitcoin.receiver.target());
		assertEquals(Collections.singletonList(proof), bitcoin.dropped);
		assertEquals(a.getString(R.string.eth_swap_no_wallet_shows),
				ShadowToast.getTextOfLatestToast());
		fromBitcoin.dialog.dismiss();
	}

	@Test
	public void theListKeepsAppAssetsFirstAndFiltersByNameNetworkAndContract() {
		List<SwapAsset> fallback = EthSwapScreens.choices(null, ThorAsset.ETH);
		assertEquals(Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.DAI), SwapAsset.of(ThorAsset.USDT),
				SwapAsset.of(ThorAsset.USDC)), fallback);
		assertEquals(Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.ETH), SwapAsset.of(ThorAsset.DAI),
				SwapAsset.of(ThorAsset.USDT)),
				EthSwapScreens.choices(null, ThorAsset.USDC));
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

	private static List<View> assetRows(ViewGroup list) {
		List<View> out = new ArrayList<>();
		for (int i = 0; i < list.getChildCount(); i++) {
			View row = list.getChildAt(i);
			if (row.findViewById(R.id.eth_swap_asset_name) != null) out.add(row);
		}
		return out;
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
		assertEquals(0, f.receiver.listStatus());
		assertEquals(ThorAsset.DAI, f.receiver.asset().own);
		assertEquals(View.GONE,
				root.findViewById(R.id.eth_swap_outside_box).getVisibility());
		root.findViewById(R.id.eth_swap_to_asset).performClick();
		idle();
		android.app.Dialog picker = ShadowDialog.getLatestDialog();
		ViewGroup rows = picker.findViewById(R.id.eth_swap_asset_list);
		assertEquals(9, assetRows(rows).size());
		assertEquals(View.GONE, picker.findViewById(
				R.id.eth_swap_picker_status).getVisibility());
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("zzz");
		idle();
		assertEquals(0, rows.getChildCount());
		assertEquals(View.VISIBLE, picker.findViewById(
				R.id.eth_swap_filter_empty).getVisibility());
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("doge");
		idle();
		assertEquals(1, assetRows(rows).size());
		assertEquals(2, rows.getChildCount());
		assertEquals("Dogecoin", ((TextView) rows.getChildAt(0)).getText()
				.toString());
		assertEquals("DOGE", text(assetRows(rows).get(0),
				R.id.eth_swap_asset_name));
		assertEquals("Dogecoin", text(assetRows(rows).get(0),
				R.id.eth_swap_asset_tags));
		assetRows(rows).get(0).performClick();
		idle();
		assertFalse(picker.isShowing());
		assertEquals("DOGE.DOGE", f.receiver.asset().pool());
		assertTrue(f.receiver.outside());
		assertEquals(a.getString(R.string.eth_swap_where_outside),
				text(root, R.id.eth_swap_recipient));
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.eth_swap_outside_box).getVisibility());
		assertEquals(View.GONE,
				root.findViewById(R.id.eth_swap_keeper).getVisibility());
		root.findViewById(R.id.eth_swap_recipient).performClick();
		idle();
		Dialog only = ShadowDialog.getLatestDialog();
		assertEquals(Collections.singletonList(a.getString(
				R.string.eth_swap_where_outside)), items(only));
		only.dismiss();

		type(root, R.id.eth_swap_amount, "0.1");
		View primary = root.findViewById(R.id.eth_swap_review);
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

	private static void clip(FragmentActivity a, String text) {
		android.content.ClipboardManager cm = (android.content.ClipboardManager)
				a.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
		cm.setPrimaryClip(android.content.ClipData.newPlainText("x", text));
	}

	@Test
	public void anAppAssetCanGoToAnotherAddressAndNothingIsPastedUnasked()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		String evm = SwapAddressKit.sample(SwapChain.ETH);
		clip(a, evm);
		EthSwapScreens.Form f = form(a, asked);
		View root = f.screen.root;
		EditText address = root.findViewById(R.id.eth_swap_address);
		assertEquals("", address.getText().toString());
		assertFalse(address.isSaveEnabled());
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Own"),
				text(root, R.id.eth_swap_recipient));
		root.findViewById(R.id.eth_swap_recipient).performClick();
		idle();
		Dialog chooser = ShadowDialog.getLatestDialog();
		assertEquals(Arrays.asList("Own", a.getString(
				R.string.eth_swap_where_outside)), items(chooser));
		choose(chooser, a.getString(R.string.eth_swap_where_outside));
		idle();
		assertTrue(f.receiver.outside());
		assertEquals(a.getString(R.string.eth_swap_where_outside),
				text(root, R.id.eth_swap_recipient));
		assertEquals("", address.getText().toString());
		root.findViewById(R.id.eth_swap_address_paste).performClick();
		idle();
		assertEquals(evm, address.getText().toString());
		type(root, R.id.eth_swap_amount, "0.1");
		View primary = root.findViewById(R.id.eth_swap_review);
		primary.performClick();
		idle();
		assertTrue(asked.requests.isEmpty());
		asked.tracked.remove(chooser);
		assertEquals(1, asked.tracked.size());
		AlertDialog question = (AlertDialog) asked.tracked.get(0);
		assertTrue(question.isShowing());
		assertTrue(SecureDialogs.isProtected(question.getWindow()));
		assertEquals(a.getString(R.string.eth_confirm_no_checksum_body,
				EthText.grouped(EthAddress.parse(evm))),
				((TextView) question.findViewById(android.R.id.message))
						.getText().toString());
		question.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertTrue(asked.requests.isEmpty());
		assertTrue(asked.checked.isEmpty());
		primary.performClick();
		idle();
		assertEquals(2, asked.tracked.size());
		((AlertDialog) asked.tracked.get(1)).getButton(
				AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertEquals(Collections.singletonList("ETH:" + evm), asked.checked);
		assertEquals(1, asked.requests.size());
		ThorSwapService.Request r = asked.requests.get(0);
		assertTrue(r.outside);
		assertEquals(ThorAsset.DAI, r.to.own);
		assertEquals(evm, r.destination);
		assertEquals("", r.toWalletId);

		String upper = "0x" + evm.substring(2).toUpperCase(Locale.ROOT);
		assertFalse(upper.equals(evm));
		type(root, R.id.eth_swap_address, upper);
		primary.performClick();
		idle();
		assertEquals(3, asked.tracked.size());
		assertEquals(1, asked.requests.size());
		((AlertDialog) asked.tracked.get(2)).getButton(
				AlertDialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertEquals(1, asked.requests.size());
		assertEquals(1, asked.checked.size());

		String checksummed = EthAddress.parse(evm).toChecksumString();
		assertFalse(checksummed.equals(evm));
		type(root, R.id.eth_swap_address, checksummed);
		primary.performClick();
		idle();
		assertEquals(3, asked.tracked.size());
		assertEquals(1, asked.checked.size());
		assertEquals(2, asked.requests.size());
		assertEquals(checksummed, asked.requests.get(1).destination);
		f.dialog.dismiss();
	}

	@Test
	public void bitcoinToAnAddressWithoutAChecksumAsksFirstToo()
			throws Exception {
		FragmentActivity a = host();
		AskedBitcoin asked = new AskedBitcoin();
		EthSwapScreens.Form f = EthSwapScreens.openBitcoinForm(a,
				"Savings",
				Collections.singletonList(new VaultViewModel.SwapTarget("w1",
						"First", false, Collections.singletonList(ETH))),
				5_000_000L, asked);
		f.dialog.show();
		idle();
		View root = f.screen.root;
		f.offered(wideList());
		f.receiver.select(SwapAsset.parse("AVAX.AVAX"));
		idle();
		String evm = SwapAddressKit.sample(SwapChain.AVAX);
		type(root, R.id.eth_swap_address, evm);
		type(root, R.id.eth_swap_amount, "0.01");
		View primary = root.findViewById(R.id.eth_swap_review);
		primary.performClick();
		idle();
		assertTrue(asked.wallets.isEmpty());
		assertEquals(1, asked.tracked.size());
		AlertDialog question = (AlertDialog) asked.tracked.get(0);
		assertTrue(SecureDialogs.isProtected(question.getWindow()));
		question.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertEquals(Collections.singletonList("AVAX:" + evm), asked.checked);
		assertEquals(Collections.singletonList("w1"), asked.wallets);
		assertEquals(Collections.singletonList(evm), asked.addresses);
		f.receiver.select(SwapAsset.of(ThorAsset.ETH));
		idle();
		primary.performClick();
		idle();
		assertEquals(1, asked.wallets.size());
		assertEquals(2, asked.tracked.size());
		choose(asked.tracked.get(1), "First");
		idle();
		ThorSwapService.CheckedWallet proof = SwapWalletChecks.deliver(f,
				asked.lastCheck, "w1");
		primary.performClick();
		idle();
		assertEquals(2, asked.tracked.size());
		assertEquals(2, asked.wallets.size());
		assertNull(asked.addresses.get(1));
		assertSame(proof, asked.proofs.get(1));
		assertNull(asked.proofs.get(0));
		f.dialog.dismiss();
	}

	@Test
	public void pastedTextIsReadLikeAScannedCodeAndNeverCut() throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked);
		View root = f.screen.root;
		f.offered(wideList());
		f.receiver.select(SwapAsset.parse("DOGE.DOGE"));
		idle();
		EditText address = root.findViewById(R.id.eth_swap_address);
		View paste = root.findViewById(R.id.eth_swap_address_paste);
		String doge = SwapAddressKit.sample(SwapChain.DOGE);
		clip(a, "  dogecoin:" + doge + "?amount=5\n");
		paste.performClick();
		idle();
		assertEquals(doge, address.getText().toString());
		assertEquals("", ((EditText) root.findViewById(R.id.eth_swap_amount))
				.getText().toString());
		address.setText("");
		clip(a, "dogecoin:" + doge + "?d%74=77");
		paste.performClick();
		idle();
		assertEquals("", address.getText().toString());
		assertEquals(a.getString(R.string.eth_swap_paste_needs_tag),
				ShadowToast.getTextOfLatestToast());
		clip(a, "litecoin:" + SwapAddressKit.sample(SwapChain.LTC));
		paste.performClick();
		idle();
		assertEquals("", address.getText().toString());
		assertEquals(a.getString(R.string.eth_swap_paste_not_address,
				"Dogecoin"), ShadowToast.getTextOfLatestToast());
		StringBuilder longText = new StringBuilder(doge);
		while (longText.length() <= 1024) longText.append(' ').append(doge);
		ShadowToast.reset();
		clip(a, longText.toString());
		paste.performClick();
		idle();
		assertEquals("", address.getText().toString());
		assertEquals(a.getString(R.string.eth_swap_paste_not_address,
				"Dogecoin"), ShadowToast.getTextOfLatestToast());
		StringBuilder padded = new StringBuilder(doge);
		while (padded.length() <= 1024) padded.append("?x=1");
		ShadowToast.reset();
		clip(a, "dogecoin:" + padded);
		paste.performClick();
		idle();
		assertEquals("", address.getText().toString());
		assertEquals(a.getString(R.string.eth_swap_paste_not_address,
				"Dogecoin"), ShadowToast.getTextOfLatestToast());
		clip(a, doge);
		paste.performClick();
		idle();
		assertEquals(doge, address.getText().toString());
		assertTrue(asked.requests.isEmpty());
		f.dialog.dismiss();
	}

	@Test
	public void theAssetListAndTheWalletChooserAreTrackedAndBlockScreenshots()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked);
		View root = f.screen.root;
		root.findViewById(R.id.eth_swap_to_asset).performClick();
		idle();
		assertEquals(1, asked.tracked.size());
		Dialog picker = asked.tracked.get(0);
		assertTrue(picker.isShowing());
		assertTrue(picker == ShadowDialog.getLatestDialog());
		assertTrue(SecureDialogs.isProtected(picker.getWindow()));
		picker.dismiss();
		root.findViewById(R.id.eth_swap_recipient).performClick();
		idle();
		assertEquals(2, asked.tracked.size());
		Dialog chooser = asked.tracked.get(1);
		assertTrue(chooser.isShowing());
		assertTrue(SecureDialogs.isProtected(chooser.getWindow()));
		String names = allText(chooser.getWindow().getDecorView());
		assertTrue(names, names.contains("Own"));
		for (Dialog d : asked.tracked) d.dismiss();
		idle();
		assertFalse(chooser.isShowing());
		f.dialog.dismiss();

		AskedBitcoin bitcoin = new AskedBitcoin();
		EthSwapScreens.Form b = EthSwapScreens.openBitcoinForm(a,
				"Savings",
				Arrays.asList(new VaultViewModel.SwapTarget("w1", "First",
								false, Collections.singletonList(ETH)),
						new VaultViewModel.SwapTarget("w2", "Second", false,
								Arrays.asList(ETH, USDT))), 5_000_000L, bitcoin);
		b.dialog.show();
		idle();
		b.screen.root.findViewById(R.id.eth_swap_to_asset).performClick();
		idle();
		b.screen.root.findViewById(R.id.eth_swap_recipient).performClick();
		idle();
		assertEquals(2, bitcoin.tracked.size());
		for (Dialog d : bitcoin.tracked) {
			assertTrue(d.isShowing());
			assertTrue(SecureDialogs.isProtected(d.getWindow()));
		}
		assertEquals(Arrays.asList("First", "Second", a.getString(
				R.string.eth_swap_where_outside)),
				items(bitcoin.tracked.get(1)));
		choose(bitcoin.tracked.get(1), a.getString(
				R.string.eth_swap_where_outside));
		idle();
		b.screen.root.findViewById(R.id.eth_swap_keeper).performClick();
		idle();
		assertEquals(3, bitcoin.tracked.size());
		Dialog keepers = bitcoin.tracked.get(2);
		assertTrue(keepers.isShowing());
		assertTrue(SecureDialogs.isProtected(keepers.getWindow()));
		assertEquals(Arrays.asList("First", "Second"), items(keepers));
		choose(keepers, "Second");
		idle();
		assertEquals(a.getString(R.string.eth_sw9_kept_in_wallet, "Second"),
				text(b.screen.root, R.id.eth_swap_keeper));
		b.screen.root.findViewById(R.id.eth_swap_options).performClick();
		idle();
		assertEquals(4, bitcoin.tracked.size());
		assertTrue(SecureDialogs.isProtected(bitcoin.tracked.get(3)
				.getWindow()));
		for (Dialog d : bitcoin.tracked) d.dismiss();
		b.dialog.dismiss();
	}

	@Test
	public void twoPoolsWithTheSameNetworkAndSymbolAreToldApartByTheirContract()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked);
		View root = f.screen.root;
		String twin = "BSC.USDT-0X1111111111111111111111111111111111111111";
		String knownLine = "0x55d3\u20267955";
		String twinLine = "0x1111\u20261111";
		List<SwapAsset> list = new ArrayList<>(wideList());
		list.add(SwapAsset.parse(twin));
		f.offered(list);
		idle();
		root.findViewById(R.id.eth_swap_to_asset).performClick();
		idle();
		Dialog picker = ShadowDialog.getLatestDialog();
		ViewGroup rows = picker.findViewById(R.id.eth_swap_asset_list);
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("usdt");
		idle();
		List<String> ids = new ArrayList<>();
		View twinRow = null;
		for (View row : assetRows(rows)) {
			TextView id = row.findViewById(R.id.eth_swap_asset_id);
			TextView name = row.findViewById(R.id.eth_swap_asset_name);
			TextView tags = row.findViewById(R.id.eth_swap_asset_tags);
			if (!name.getText().toString().equals("USDT")
					|| !tags.getText().toString().equals(
					"BNB Smart Chain  BEP-20")) {
				continue;
			}
			assertEquals(View.VISIBLE, id.getVisibility());
			assertNull(id.getEllipsize());
			ids.add(id.getText().toString());
			if (id.getText().toString().equals(twinLine)) twinRow = row;
		}
		assertEquals(Arrays.asList(twinLine, knownLine), ids);
		assertNotNull(twinRow);
		twinRow.performClick();
		idle();
		assertEquals(twin, f.receiver.asset().pool());
		TextView shown = root.findViewById(R.id.eth_swap_to_asset_id);
		assertEquals(View.VISIBLE, shown.getVisibility());
		assertEquals(twinLine, shown.getText().toString());
		assertEquals(View.TEXT_DIRECTION_LTR, shown.getTextDirection());
		String bsc = EthAddress.parse(SwapAddressKit.sample(SwapChain.BSC))
				.toChecksumString();
		type(root, R.id.eth_swap_address, bsc);
		type(root, R.id.eth_swap_amount, "0.1");
		root.findViewById(R.id.eth_swap_review).performClick();
		idle();
		assertEquals(1, asked.requests.size());
		assertEquals(twin, asked.requests.get(0).to.pool());
		f.dialog.dismiss();
	}

	@Test
	public void theReceiveCardShowsTheShortContractAndTheWholeOneForALookAlike() {
		FragmentActivity a = host();
		EthSwapScreens.Form f = form(a, new Asked());
		View root = f.screen.root;
		SwapAsset aave = SwapAsset.parse(
				"ETH.AAVE-0X7FC66500C84A76AD7E9C93437BFC5AC33E2DDAE9");
		SwapAsset second = SwapAsset.parse(
				"ETH.AAVE-0X7FC600000000000000000000000000000000DAE9");
		List<SwapAsset> one = new ArrayList<>(wideList());
		one.add(aave);
		List<SwapAsset> two = new ArrayList<>(one);
		two.add(second);
		f.offered(one);
		f.receiver.select(aave);
		idle();
		TextView line = root.findViewById(R.id.eth_swap_to_asset_id);
		assertEquals(View.VISIBLE, line.getVisibility());
		assertEquals("0x7fc6\u2026dae9", line.getText().toString());
		assertEquals(View.TEXT_DIRECTION_LTR, line.getTextDirection());
		assertTrue(f.listed().contains(aave));
		assertFalse(f.listed().contains(second));
		f.offered(two);
		assertEquals(aave, f.receiver.asset());
		assertEquals("0x7fc66500c84a76ad7e9c93437bfc5ac33e2ddae9",
				line.getText().toString());
		assertTrue(f.listed().contains(second));
		f.offered(one);
		assertEquals("0x7fc6\u2026dae9", line.getText().toString());
		f.receiver.select(SwapAsset.of(ThorAsset.USDT));
		assertEquals(View.GONE, line.getVisibility());
		f.dialog.dismiss();
	}

	@Test
	public void theReviewShowsTheShortContractAndTheWholeOneForALookAlike()
			throws Exception {
		FragmentActivity a = host();
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		String pool = "BSC.USDT-0X55D398326F99059FF775485246999027B3197955";
		String address = EthAddress.parse(SwapAddressKit.sample(
				SwapChain.BSC)).toChecksumString();
		ThorSwapService.Review r = kit.service.quote(kit.ethToOutside(pool,
				address));
		EthSwapScreens.Review plain = open(a, r);
		TextView line = reviewRoot(plain).findViewById(
				R.id.eth_swap_review_pool);
		assertEquals(View.VISIBLE, line.getVisibility());
		assertEquals("0x55d3\u20267955", line.getText().toString());
		assertEquals(View.TEXT_DIRECTION_LTR, line.getTextDirection());
		assertFalse(allText(reviewRoot(plain)).contains(pool));
		assertTrue(details(plain).contains(a.getString(
				R.string.eth_sw9_asset_id) + "\n" + pool + "\n"));
		plain.close();

		List<SwapAsset> listed = Arrays.asList(r.swap.to, SwapAsset.parse(
				"BSC.USDT-0X55D3000000000000000000000000000000007955"));
		EthSwapScreens.Review guarded = EthSwapScreens.openReview(a, r, "Own",
				false, true, null, listed, new Recorder());
		guarded.dialog.show();
		idle();
		assertEquals("0x55d398326f99059ff775485246999027b3197955",
				((TextView) reviewRoot(guarded).findViewById(
						R.id.eth_swap_review_pool)).getText().toString());
		guarded.close();

		ThorSwapService.BitcoinReview b = kit.service.quoteBitcoin(
				kit.bitcoinToOutside(pool, address));
		EthSwapScreens.Review bitcoin = open(a, b);
		assertEquals("0x55d3\u20267955", ((TextView) reviewRoot(bitcoin)
				.findViewById(R.id.eth_swap_review_pool)).getText()
				.toString());
		bitcoin.close();
		VaultViewModel.BtcSwapReview held = new VaultViewModel.BtcSwapReview(
				b, BtcDepositPlans.plan(b.swap.vault, 1_000_000L, 2_000L,
						b.memoBytes(), b.swap.fingerprint()));
		EthSwapScreens.Review both = EthSwapScreens.openBitcoinReview(a, held,
				true, null, listed, new Recorder());
		both.dialog.show();
		idle();
		assertEquals("0x55d398326f99059ff775485246999027b3197955",
				((TextView) reviewRoot(both).findViewById(
						R.id.eth_swap_review_pool)).getText().toString());
		both.close();
	}

	@Test
	public void aScanOrAListReachesOnlyTheOpenFormThatAskedWhileTheWalletIsOpen() {
		FragmentActivity a = host();
		EthSwapScreens.Form first = form(a, new Asked());
		EthSwapScreens.Form second = form(a, new Asked());
		EthSwapScreens.Form silent = form(a, new Asked());
		first.asked(7L);
		second.asked(8L);
		EthSwapViewModel.Destinations forFirst =
				new EthSwapViewModel.Destinations(7L, "w1", wideList());
		EthSwapViewModel.Destinations forSecond =
				new EthSwapViewModel.Destinations(8L, "btc-1", null);
		EthSwapViewModel.Destinations unasked =
				new EthSwapViewModel.Destinations(EthSwapScreens.NO_REQUEST,
						"w1", wideList());
		assertTrue(EthSwapScreens.takesList(forFirst, first, true));
		assertFalse(EthSwapScreens.takesList(forFirst, second, true));
		assertTrue(EthSwapScreens.takesList(forSecond, second, true));
		assertFalse(EthSwapScreens.takesList(forSecond, first, true));
		assertFalse(EthSwapScreens.takesList(forFirst, silent, true));
		assertFalse(EthSwapScreens.takesList(unasked, silent, true));
		assertFalse(EthSwapScreens.takesList(forFirst, first, false));
		assertFalse(EthSwapScreens.takesList(null, first, true));
		assertFalse(EthSwapScreens.takesList(forFirst, null, true));
		first.asked(9L);
		assertFalse(EthSwapScreens.takesList(forFirst, first, true));
		first.asked(7L);
		first.dialog.dismiss();
		idle();
		assertFalse(EthSwapScreens.takesList(forFirst, first, true));

		int ok = android.app.Activity.RESULT_OK;
		assertTrue(EthSwapScreens.takesScan(SwapChain.DOGE, ok, "x", second,
				true));
		assertFalse(EthSwapScreens.takesScan(SwapChain.DOGE, ok, "x", second,
				false));
		assertFalse(EthSwapScreens.takesScan(null, ok, "x", second, true));
		assertFalse(EthSwapScreens.takesScan(SwapChain.DOGE,
				android.app.Activity.RESULT_CANCELED, "x", second, true));
		assertFalse(EthSwapScreens.takesScan(SwapChain.DOGE, ok, null, second,
				true));
		assertFalse(EthSwapScreens.takesScan(SwapChain.DOGE, ok, "x", null,
				true));
		second.dialog.dismiss();
		idle();
		assertFalse(EthSwapScreens.takesScan(SwapChain.DOGE, ok, "x", second,
				true));
		silent.dialog.dismiss();

		List<VaultViewModel.SwapTarget> targets = Arrays.asList(
				new VaultViewModel.SwapTarget("w1", "First", false,
						Collections.singletonList(ETH)),
				new VaultViewModel.SwapTarget("w2", "Second", false,
						Collections.singletonList(ETH)));
		assertEquals("btc-1", EthSwapScreens.listWallet("btc-1", targets));
		assertEquals("w1", EthSwapScreens.listWallet(null, targets));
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
		assertFalse(f.receiver.outside());
		assertEquals("", address.getText().toString());
		f.scanned(SwapChain.DOGE, doge);
		assertEquals("", address.getText().toString());
		assertFalse(f.receiver.outside());
		String evm = SwapAddressKit.sample(SwapChain.ETH);
		f.scanned(SwapChain.ETH, evm);
		assertEquals(evm, address.getText().toString());
		assertTrue(f.receiver.outside());
		assertEquals(a.getString(R.string.eth_swap_where_outside),
				text(root, R.id.eth_swap_recipient));
		f.dialog.dismiss();
	}

	@Test
	public void aFailedListKeepsTheAppAssetsAndSaysSo() {
		FragmentActivity a = host();
		EthSwapScreens.Form f = form(a, new Asked());
		f.offered(null);
		assertEquals(R.string.eth_sw9_assets_failed, f.receiver.listStatus());
		assertEquals(Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.DAI), SwapAsset.of(ThorAsset.USDT),
				SwapAsset.of(ThorAsset.USDC)), f.receiver.choices());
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
				"Savings",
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
		assertEquals(a.getString(R.string.eth_sw9_kept_in_wallet, "First"),
				text(root, R.id.eth_swap_keeper));
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.eth_swap_keeper).getVisibility());
		String xrp = SwapAddressKit.sample(SwapChain.XRP);
		type(root, R.id.eth_swap_address, xrp);
		type(root, R.id.eth_swap_amount, "0.01");
		root.findViewById(R.id.eth_swap_review).performClick();
		idle();
		assertEquals(Collections.singletonList("w1"), asked.wallets);
		assertEquals(Collections.singletonList(xrp), asked.addresses);
		assertEquals("XRP.XRP", asked.assets.get(0).pool());
		f.receiver.select(SwapAsset.of(ThorAsset.ETH));
		idle();
		assertEquals(a.getString(R.string.eth_swf_select_recipient),
				text(root, R.id.eth_swap_recipient));
		root.findViewById(R.id.eth_swap_review).performClick();
		idle();
		assertEquals(Collections.singletonList("w1"), asked.wallets);
		assertTrue(asked.walletChecks.isEmpty());
		choose(ShadowDialog.getLatestDialog(), "First");
		idle();
		assertEquals(Collections.singletonList("w1|none"), asked.walletChecks);
		SwapWalletChecks.deliver(f, asked.lastCheck, "w1");
		root.findViewById(R.id.eth_swap_review).performClick();
		idle();
		assertEquals(Arrays.asList("w1", "w1"), asked.wallets);
		assertNull(asked.addresses.get(1));
		f.dialog.dismiss();
	}

	private static View reviewRoot(EthSwapScreens.Review screen) {
		return screen.dialog.findViewById(R.id.eth_swap_review_rows)
				.getRootView();
	}

	private static void showsTheWholeAddress(EthSwapScreens.Review screen,
			String address, boolean rightToLeft) {
		View root = reviewRoot(screen);
		TextView t = root.findViewById(R.id.eth_swap_review_destination);
		assertEquals(address, t.getText().toString());
		assertEquals(View.VISIBLE, t.getVisibility());
		assertNull(t.getEllipsize());
		assertFalse(t.isSingleLine());
		assertTrue(t.getMaxLines() == -1
				|| t.getMaxLines() == Integer.MAX_VALUE);
		assertTrue(t.getMaxEms() == -1 || t.getMaxEms() == Integer.MAX_VALUE);
		assertEquals(0, t.getFilters().length);
		assertTrue(allText(root).contains(address + "\n"));
		root.measure(View.MeasureSpec.makeMeasureSpec(320,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0,
				View.MeasureSpec.UNSPECIFIED));
		root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
		assertNotNull(t.getLayout());
		assertEquals(address, t.getLayout().getText().toString());
		assertEquals(0, t.getLayout().getEllipsisCount(
				t.getLayout().getLineCount() - 1));
		assertEquals(rightToLeft ? View.LAYOUT_DIRECTION_RTL
				: View.LAYOUT_DIRECTION_LTR, t.getLayoutDirection());
	}

	private static boolean shown(EthSwapScreens.Review screen, int id) {
		return reviewRoot(screen).findViewById(id).getVisibility()
				== View.VISIBLE;
	}

	private static EthSwapScreens.Review open(FragmentActivity a,
			ThorSwapService.Review r) {
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, "Own", false,
				true, new Recorder());
		screen.dialog.show();
		idle();
		return screen;
	}

	private static EthSwapScreens.Review open(FragmentActivity a,
			ThorSwapService.BitcoinReview b) {
		VaultViewModel.BtcSwapReview r = new VaultViewModel.BtcSwapReview(b,
				BtcDepositPlans.plan(b.swap.vault, 1_000_000L, 2_000L,
						b.memoBytes(), b.swap.fingerprint()));
		EthSwapScreens.Review screen = EthSwapScreens.openBitcoinReview(a, r,
				true, new Recorder());
		screen.dialog.show();
		idle();
		return screen;
	}

	private static void outsideReviews(boolean rightToLeft) throws Exception {
		FragmentActivity a = host();
		assertEquals(rightToLeft, a.getResources().getConfiguration()
				.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		String tron = SwapAddressKit.sample(SwapChain.TRON);
		String pool = "TRON.USDT-TR7NHQJEKQXGTCI8Q8ZY4PL8OTSZGJLJ6T";
		ThorSwapService.Review r = kit.service.quote(kit.ethToOutside(pool,
				tron));
		assertTrue(r.swap.outside());
		EthSwapScreens.Review screen = open(a, r);
		View root = reviewRoot(screen);
		String text = allText(root);
		assertTrue(text, text.contains("USDT\nTron" + EthSwapNames.GAP
				+ "TRC-20\n"));
		assertEquals(a.getString(R.string.eth_swap_asset_on_chain, "USDT",
				"Tron") + ", TRC-20", root.findViewById(
				R.id.eth_swap_review_receive_asset).getContentDescription()
				.toString());
		assertFalse(text, text.contains(r.swap.to.pool()));
		assertTrue(text, text.contains("\nTR7NHQ\u2026LJ6T\n"));
		assertEquals(View.TEXT_DIRECTION_LTR, root.findViewById(
				R.id.eth_swap_review_pool).getTextDirection());
		showsTheWholeAddress(screen, tron, rightToLeft);
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_review_to_outside)));
		assertTrue(shown(screen, R.id.eth_swap_review_outside));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_warn_outside)));
		assertFalse(text.contains(a.getString(
				R.string.eth_swap_review_outside_warning)));
		assertFalse(shown(screen, R.id.eth_swap_review_contract_note));
		String receive = ((TextView) root.findViewById(
				R.id.eth_swap_review_receive)).getText().toString();
		assertTrue(receive, receive.startsWith(EthSwapScreens.ABOUT));
		assertTrue(receive, receive.endsWith(" USDT"));
		assertEquals(8, receive.substring(receive.indexOf('.') + 1,
				receive.lastIndexOf(' ')).length());
		String outsideMore = details(screen);
		assertTrue(outsideMore, outsideMore.contains(a.getString(
				R.string.eth_swap_review_outside_warning)));
		assertTrue(outsideMore, outsideMore.contains(a.getString(
				R.string.eth_swap_review_to_outside) + "\n" + tron + "\n"));
		screen.close();

		String longest = SwapAddressKit.witness("bc", 0,
				SwapAddressKit.bytes(32, 7));
		assertEquals(62, longest.length());
		EthSwapScreens.Review toBitcoin = open(a, kit.service.quote(
				kit.ethToOutside("BTC.BTC", longest)));
		showsTheWholeAddress(toBitcoin, longest, rightToLeft);
		assertTrue(shown(toBitcoin, R.id.eth_swap_review_outside));
		toBitcoin.close();

		String solana = null;
		for (int i = 0; i < 50 && solana == null; i++) {
			String candidate = SwapAddressKit.solana(
					SwapAddressKit.solanaKey(700 + i));
			if (candidate.length() == 44) solana = candidate;
		}
		assertNotNull(solana);
		EthSwapScreens.Review toSolana = open(a, kit.service.quote(
				kit.ethToOutside("SOL.SOL", solana)));
		showsTheWholeAddress(toSolana, solana, rightToLeft);
		toSolana.close();

		ThorSwapService.BitcoinReview fromBitcoin = kit.service.quoteBitcoin(
				kit.bitcoinToOutside("SOL.SOL", solana));
		assertNull(fromBitcoin.swap.affiliate);
		EthSwapScreens.Review bitcoin = open(a, fromBitcoin);
		showsTheWholeAddress(bitcoin, solana, rightToLeft);
		String bitcoinText = allText(reviewRoot(bitcoin));
		assertTrue(bitcoinText, bitcoinText.contains(a.getString(
				R.string.eth_sw9_warn_outside)));
		assertTrue(bitcoinText, bitcoinText.contains(a.getString(
				R.string.eth_swap_review_to_outside)));
		assertFalse(bitcoinText.contains(a.getString(
				R.string.eth_sw9_service_fee)));
		assertFalse(bitcoinText.contains("(0.5%)"));
		assertTrue(bitcoinText, bitcoinText.contains(a.getString(
				R.string.eth_sw9_network_fee) + "\n" + EthSwapScreens.amount(
				ThorAsset.BTC, BigInteger.valueOf(2_000L)) + "\n"));
		assertFalse(shown(bitcoin, R.id.eth_swap_review_contract_note));
		String bitcoinMore = details(bitcoin);
		assertTrue(bitcoinMore, bitcoinMore.contains(a.getString(
				R.string.eth_swap_review_outside_warning)));
		assertTrue(bitcoinMore, bitcoinMore.contains(a.getString(
				R.string.eth_swap_review_fee_zerion) + "\n" + a.getString(
				R.string.eth_swap_review_fee_none) + "\n"));
		assertFalse(bitcoinMore.contains("(0.5%)"));
		assertTrue(bitcoinMore, bitcoinMore.contains(a.getString(
				R.string.eth_swap_review_memo) + "\n"
				+ new String(fromBitcoin.memoBytes(), "US-ASCII") + "\n"));
		assertTrue(bitcoinMore, bitcoinMore.contains(a.getString(
				R.string.eth_swap_review_btc_note)));
		bitcoin.close();

		ThorSwapTestKit plain = new ThorSwapTestKit();
		EthSwapScreens.Review own = open(a,
				plain.service.quote(plain.ethToUsdt()));
		String ownText = allText(reviewRoot(own));
		assertFalse(ownText.contains(a.getString(
				R.string.eth_sw9_warn_outside)));
		assertFalse(ownText.contains(a.getString(
				R.string.eth_swap_review_to_outside)));
		assertFalse(ownText.contains(a.getString(
				R.string.eth_sw9_warn_contract)));
		assertFalse(ownText.contains(a.getString(
				R.string.eth_swap_review_fee_none)));
		assertTrue(ownText.contains(a.getString(R.string.eth_sw9_recipient)));
		assertEquals(a.getString(R.string.eth_swap_asset_on_chain, "USDT",
				"Ethereum") + ", ERC-20", reviewRoot(own).findViewById(
				R.id.eth_swap_review_receive_asset).getContentDescription()
				.toString());
		assertFalse(ownText.contains(ThorAsset.USDT.pool()));
		String ownMore = details(own);
		assertFalse(ownMore.contains(a.getString(
				R.string.eth_swap_review_outside_warning)));
		assertFalse(ownMore.contains(a.getString(
				R.string.eth_swap_review_contract_note)));
		own.close();
	}

	@Test
	public void reviewOfAnOutsideSwapShowsTheWholeAddressAndTheWarning()
			throws Exception {
		outsideReviews(false);
	}

	@Test
	@Config(sdk = 29, qualifiers = "ar")
	public void reviewOfAnOutsideSwapShowsTheWholeAddressRightToLeft()
			throws Exception {
		outsideReviews(true);
	}

	@Test
	public void theReviewSaysWhenAnAddressCouldNotBeCheckedForContractCode()
			throws Exception {
		FragmentActivity a = host();
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		String note = a.getString(R.string.eth_sw9_warn_contract);
		String longer = a.getString(R.string.eth_swap_review_contract_note);
		String[][] unread = {{"BSC.BNB", "BSC"}, {"AVAX.AVAX", "AVAX"},
				{"BASE.ETH", "BASE"}, {"BSC.USDT-0X55D398326F99059FF775485246999027B3197955", "BSC"}};
		for (String[] u : unread) {
			SwapChain chain = SwapChain.valueOf(u[1]);
			String address = EthAddress.parse(SwapAddressKit.sample(chain))
					.toChecksumString();
			ThorSwapService.Review r = kit.service.quote(
					kit.ethToOutside(u[0], address));
			assertTrue(EthSwapScreens.codeUnread(r.swap));
			EthSwapScreens.Review screen = open(a, r);
			assertTrue(u[0], shown(screen, R.id.eth_swap_review_contract_note));
			assertTrue(u[0], shown(screen, R.id.eth_swap_review_outside));
			assertTrue(allText(reviewRoot(screen)).contains(note));
			assertFalse(allText(reviewRoot(screen)).contains(longer));
			assertTrue(details(screen).contains(longer));
			screen.close();
		}
		String ethereum = EthAddress.parse(SwapAddressKit.sample(
				SwapChain.ETH, 0x61)).toChecksumString();
		ThorSwapService.Review read = kit.service.quote(kit.ethToOutside(
				ThorAsset.USDT.pool(), ethereum));
		assertTrue(read.swap.outside());
		assertFalse(EthSwapScreens.codeUnread(read.swap));
		EthSwapScreens.Review readScreen = open(a, read);
		assertFalse(shown(readScreen, R.id.eth_swap_review_contract_note));
		assertTrue(shown(readScreen, R.id.eth_swap_review_outside));
		readScreen.close();

		ThorSwapService.BitcoinReview fromBitcoin = kit.service.quoteBitcoin(
				kit.bitcoinToOutside(ThorAsset.ETH.pool(), ethereum));
		assertTrue(fromBitcoin.swap.outside());
		assertTrue(EthSwapScreens.codeUnread(fromBitcoin.swap));
		EthSwapScreens.Review bitcoin = open(a, fromBitcoin);
		assertTrue(shown(bitcoin, R.id.eth_swap_review_contract_note));
		assertTrue(allText(reviewRoot(bitcoin)).contains(note));
		bitcoin.close();

		ThorSwapService.BitcoinReview toDoge = kit.service.quoteBitcoin(
				kit.bitcoinToOutside("DOGE.DOGE",
						SwapAddressKit.sample(SwapChain.DOGE)));
		assertFalse(EthSwapScreens.codeUnread(toDoge.swap));
		assertNotNull(toDoge.swap.affiliate);
		EthSwapScreens.Review doge = open(a, toDoge);
		assertFalse(shown(doge, R.id.eth_swap_review_contract_note));
		String dogeText = allText(reviewRoot(doge));
		assertTrue(dogeText, dogeText.contains("1.50000000 DOGE (0.5%)"));
		assertFalse(dogeText.contains(a.getString(
				R.string.eth_swap_review_fee_none)));
		doge.close();
	}

	@Test
	public void amountsOfOtherAssetsAreRoundedDownToThePoolDecimals()
			throws Exception {
		SwapAsset xrp = SwapAsset.parse("XRP.XRP");
		BigInteger value = new BigInteger("12345678999");
		assertEquals("123.45678999 XRP", EthSwapScreens.amount(xrp, value));
		assertEquals("123.45678999 XRP", EthSwapScreens.amount(xrp, value, 0));
		assertEquals("123.45678999 XRP", EthSwapScreens.amount(xrp, value, 8));
		assertEquals("123.45678999 XRP", EthSwapScreens.amount(xrp, value, 9));
		assertEquals("123.456789 XRP", EthSwapScreens.amount(xrp, value, 6));
		assertEquals("123.45 XRP", EthSwapScreens.amount(xrp, value, 2));
		assertEquals("0.000000 XRP", EthSwapScreens.amount(xrp,
				BigInteger.valueOf(99), 6));
		SwapAsset usdt = SwapAsset.of(ThorAsset.USDT);
		assertEquals(EthSwapScreens.amount(ThorAsset.USDT, value),
				EthSwapScreens.amount(usdt, value, 2));

		FragmentActivity a = host();
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		kit.expected("29812345678", "29812345699");
		kit.decimals("XRP.XRP", 6, 6);
		String address = SwapAddressKit.sample(SwapChain.XRP);
		ThorSwapService.Review six = kit.service.quote(
				kit.ethToOutside("XRP.XRP", address));
		assertEquals(6, six.checked.shownDecimals);
		assertEquals(new BigInteger("29812345678"), six.swap.expectedOut());
		EthSwapScreens.Review screen = open(a, six);
		assertEquals(EthSwapScreens.ABOUT + "298.123456 XRP", ((TextView) reviewRoot(screen)
				.findViewById(R.id.eth_swap_review_receive)).getText()
				.toString());
		String text = allText(reviewRoot(screen));
		assertTrue(text, text.contains(EthSwapScreens.amount(xrp,
				six.swap.minimumOut(), 6) + "\n"));
		assertFalse(text.contains("298.12345678"));
		screen.close();

		kit.decimals("XRP.XRP", 6, 8);
		ThorSwapService.Review differ = kit.service.quote(
				kit.ethToOutside("XRP.XRP", address));
		assertEquals(8, differ.checked.shownDecimals);
		assertEquals(six.swap.memo, differ.swap.memo);
		assertEquals(six.swap.limit, differ.swap.limit);
		EthSwapScreens.Review whole = open(a, differ);
		assertEquals(EthSwapScreens.ABOUT + "298.12345678 XRP", ((TextView) reviewRoot(whole)
				.findViewById(R.id.eth_swap_review_receive)).getText()
				.toString());
		whole.close();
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
		assertEquals(R.string.eth_swap_error_refused,
				EthErrorText.messageFor(new SwapException(
						SwapException.Reason.REFUSED)));
		assertEquals("The swap network refused this request. Nothing was sent.",
				a.getString(R.string.eth_swap_error_refused));
		assertEquals(R.string.eth_swap_error_destination_contract,
				EthErrorText.messageFor(new SwapException(
						SwapException.Reason.DESTINATION_CONTRACT)));
		assertFalse(EthErrorText.messageFor(SwapException.Reason.REFUSED)
				== EthErrorText.messageFor(SwapException.Reason.UNREACHABLE));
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
		List<Dialog> tracked = new ArrayList<>();
		int[] refreshed = {0};
		EthSwapHistory.Screen d = EthSwapHistory.open(a,
				Arrays.asList(out, own), new EthSwapHistory.Host() {
					@Override
					public void refresh() {
						refreshed[0]++;
					}

					@Override
					public void track(Dialog dialog) {
						tracked.add(dialog);
					}
				});
		d.dialog.show();
		idle();
		assertTrue(SecureDialogs.isProtected(d.dialog.getWindow()));
		String text = allText(d.screen.root);
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_history)));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_stage_paid_out)));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_stage_completed)));
		assertTrue(text, text.contains("DOGE\nDogecoin\n"));
		assertTrue(text, text.contains("USDT\nEthereum  ERC-20\n"));
		assertFalse(text.contains("0x11"));
		assertFalse(text.contains(doge));
		ViewGroup rows = d.screen.root.findViewById(R.id.eth_sw9_history_rows);
		assertEquals(2, rows.getChildCount());
		assertEquals(View.GONE, d.screen.root.findViewById(
				R.id.eth_sw9_history_empty).getVisibility());
		d.screen.root.findViewById(R.id.eth_sw9_history_refresh)
				.performClick();
		assertEquals(1, refreshed[0]);
		rows.getChildAt(0).performClick();
		idle();
		assertEquals(1, tracked.size());
		Dialog detail = tracked.get(0);
		assertTrue(detail.isShowing());
		assertTrue(SecureDialogs.isProtected(detail.getWindow()));
		String more = allText(detail.findViewById(R.id.vt_frame_content));
		assertTrue(more, more.contains(doge + "\n"));
		assertTrue(more, more.contains("ab\n"));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_stage_paid_out)));
		assertTrue(more, more.contains(a.getString(
				R.string.eth_swap_review_to_outside)));
		assertFalse(more, more.contains(a.getString(
				R.string.eth_sw9_payout_id)));
		assertEquals(0, ((ViewGroup) detail.findViewById(R.id.wtx_actions))
				.getChildCount());
		d.show(Arrays.asList(out.with(SwapJournal.Stage.COMPLETED,
				out.depositHashes, "FEED"), own));
		String after = allText(detail.findViewById(R.id.vt_frame_content));
		assertTrue(after, after.contains(a.getString(
				R.string.eth_sw9_payout_id) + "\nFEED\n"));
		d.show(Collections.singletonList(own));
		idle();
		assertFalse(detail.isShowing());
		d.show(Collections.emptyList());
		assertEquals(View.VISIBLE, d.screen.root.findViewById(
				R.id.eth_sw9_history_empty).getVisibility());
		d.close();
		assertFalse(d.dialog.isShowing());
	}
}
