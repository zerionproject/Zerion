package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.swap.SwapAddressKit;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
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
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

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
public class EthSwapFormTest {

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
		int bitcoinAsked;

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

		final List<String> delayed = new ArrayList<>();

		@Override
		public boolean walletPasswordThrottled(String walletId) {
			return delayed.contains(walletId);
		}
	}

	private static final class AskedBitcoin
			implements EthSwapScreens.BitcoinFormHost {
		final List<ThorSwapService.CheckedWallet> proofs = new ArrayList<>();
		final List<String> calls = new ArrayList<>();
		final List<Dialog> tracked = new ArrayList<>();

		@Override
		public void quote(String ethWalletId, SwapAsset to,
				String outsideAddress, ThorSwapService.CheckedWallet checked,
				long amountSat, int toleranceBps) {
			proofs.add(checked);
			calls.add(ethWalletId + "|" + to.pool() + "|" + outsideAddress
					+ "|" + amountSat + "|" + toleranceBps);
		}

		@Override
		public void scan(SwapChain chain) {
		}

		@Override
		public void track(Dialog dialog) {
			tracked.add(dialog);
		}

		@Override
		public void caseChecked(SwapChain chain, String entered) {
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

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static List<EthViewModel.WalletItem> wallets() {
		return Arrays.asList(
				new EthViewModel.WalletItem("w1", "Own", false,
						Arrays.asList(ETH, DAI, USDT)),
				new EthViewModel.WalletItem("w2", "Other", false,
						Arrays.asList(ETH, USDT)));
	}

	private static EthSwapScreens.Form form(FragmentActivity a, Asked host,
			List<EthViewModel.WalletItem> bitcoin, EthBalances balances) {
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				EthSwapFormTest::wallets, () -> bitcoin,
				() -> host.bitcoinAsked++, Arrays.asList(ETH, DAI, USDT),
				balances, host);
		f.dialog.show();
		idle();
		return f;
	}

	private static List<EthViewModel.WalletItem> coins() {
		return Collections.singletonList(
				new EthViewModel.WalletItem("b1", "Coins", false));
	}

	private static EthSwapScreens.Form bitcoinForm(FragmentActivity a,
			AskedBitcoin host, Long balance) {
		EthSwapScreens.Form f = EthSwapScreens.openBitcoinForm(a, "Savings",
				Arrays.asList(new VaultViewModel.SwapTarget("w1", "First",
								false, Collections.singletonList(ETH)),
						new VaultViewModel.SwapTarget("w2", "Second", false,
								Arrays.asList(ETH, USDT))), balance, host);
		f.dialog.show();
		idle();
		return f;
	}

	private static List<SwapAsset> wideList() {
		return Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.ETH), SwapAsset.of(ThorAsset.DAI),
				SwapAsset.of(ThorAsset.USDT), SwapAsset.parse("AVAX.AVAX"),
				SwapAsset.parse("DOGE.DOGE"), SwapAsset.parse("LTC.LTC"),
				SwapAsset.rune());
	}

	private static EthBalances balances(String eth, String dai, String usdt) {
		Map<WalletBalanceCache.Asset, BigInteger> held =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		if (eth != null) held.put(ETH, new BigInteger(eth));
		if (dai != null) held.put(DAI, new BigInteger(dai));
		if (usdt != null) held.put(USDT, new BigInteger(usdt));
		return new EthBalances(held,
				EnumSet.noneOf(WalletBalanceCache.Asset.class),
				BigInteger.TEN, 1L);
	}

	private static void type(View root, int id, String text) {
		((EditText) root.findViewById(id)).setText(text);
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static boolean shown(View root, int id) {
		return root.findViewById(id).getVisibility() == View.VISIBLE;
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
		idle();
	}

	private static Dialog recipients(View root) {
		root.findViewById(R.id.eth_swap_recipient).performClick();
		idle();
		return ShadowDialog.getLatestDialog();
	}

	private static void review(View root) {
		root.findViewById(R.id.eth_swap_review).performClick();
		idle();
	}

	private static String line(ThorSwapService.Request r) {
		return r.fromWalletId + "|" + r.from + "|" + r.amountNative + "|"
				+ r.toWalletId + "|" + r.to.pool() + "|" + r.toleranceBps + "|"
				+ r.destination + "|" + r.outside;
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

	@Test
	public void everyPayAssetAndDestinationKindHandsOverTheRequestOfTheOldForm()
			throws Exception {
		FragmentActivity a = host();
		String another = a.getString(R.string.eth_swap_where_outside);
		String bitcoin = SwapAddressKit.sample(SwapChain.BTC);
		String doge = SwapAddressKit.sample(SwapChain.DOGE);
		String evm = EthAddress.parse(SwapAddressKit.sample(SwapChain.ETH))
				.toChecksumString();
		String[][] pays = {
				{"ETH", "0.1", "100000000000000000", "USDT"},
				{"DAI", "25.5", "25500000000000000000", "USDT"},
				{"USDT", "25.5", "25500000", "DAI"}};
		for (String[] pay : pays) {
			ThorAsset from = ThorAsset.valueOf(pay[0]);
			ThorAsset token = ThorAsset.valueOf(pay[3]);
			String head = "w1|" + pay[0] + "|" + pay[2] + "|";
			Asked asked = new Asked();
			EthSwapScreens.Form f = form(a, asked, coins(), null);
			View root = f.screen.root;
			f.offered(wideList());
			f.payer.select(from);
			type(root, R.id.eth_swap_amount, pay[1]);

			f.receiver.select(SwapAsset.of(token));
			choose(recipients(root), "Own");
			review(root);
			assertEquals(head + "w1|" + token.pool() + "|100|null|false",
					line(asked.requests.get(0)));
			assertNull(asked.requests.get(0).checked);
			assertTrue(asked.walletChecks.isEmpty());

			if (token == ThorAsset.USDT) {
				choose(recipients(root), "Other");
				assertEquals(Collections.singletonList("w2|none"),
						asked.walletChecks);
				ThorSwapService.CheckedWallet proof = SwapWalletChecks.deliver(f,
						asked.lastCheck, "w2");
				review(root);
				assertEquals(head + "w2|" + token.pool() + "|100|null|false",
						line(asked.requests.get(1)));
				assertSame(proof, asked.requests.get(1).checked);
				asked.requests.remove(1);
			}

			choose(recipients(root), another);
			type(root, R.id.eth_swap_address, evm);
			review(root);
			assertEquals(head + "|" + token.pool() + "|100|" + evm + "|true",
					line(asked.requests.get(1)));

			f.receiver.select(SwapAsset.of(ThorAsset.BTC));
			assertEquals("", text(root, R.id.eth_swap_address));
			choose(recipients(root), "Coins");
			review(root);
			assertEquals(head + "b1|BTC.BTC|100|null|false",
					line(asked.requests.get(2)));

			choose(recipients(root), another);
			type(root, R.id.eth_swap_address, bitcoin);
			f.payer.tolerance(50);
			review(root);
			assertEquals(head + "|BTC.BTC|50|" + bitcoin + "|true",
					line(asked.requests.get(3)));

			f.receiver.select(SwapAsset.parse("DOGE.DOGE"));
			type(root, R.id.eth_swap_address, "  " + doge + "\n");
			f.payer.tolerance(300);
			review(root);
			assertEquals(head + "|DOGE.DOGE|300|" + doge + "|true",
					line(asked.requests.get(4)));

			f.receiver.select(SwapAsset.rune());
			String thor = SwapAddressKit.sample(SwapChain.THOR);
			type(root, R.id.eth_swap_address, thor);
			f.payer.tolerance(200);
			review(root);
			assertEquals(head + "|THOR.RUNE|200|" + thor + "|true",
					line(asked.requests.get(5)));
			assertEquals(6, asked.requests.size());
			assertTrue(asked.checked.isEmpty());
			f.dialog.dismiss();
		}
	}

	@Test
	public void theBitcoinFormHandsOverTheCallOfTheOldForm() throws Exception {
		FragmentActivity a = host();
		String another = a.getString(R.string.eth_swap_where_outside);
		AskedBitcoin asked = new AskedBitcoin();
		EthSwapScreens.Form f = bitcoinForm(a, asked, 5_000_000L);
		View root = f.screen.root;
		f.offered(wideList());
		assertEquals(Collections.singletonList(ThorAsset.BTC),
				f.payer.assets());
		assertEquals(a.getString(R.string.eth_swf_select_recipient),
				text(root, R.id.eth_swap_recipient));
		type(root, R.id.eth_swap_amount, "0.01");
		review(root);
		assertTrue(asked.calls.isEmpty());
		choose(ShadowDialog.getLatestDialog(), "First");
		assertEquals(Collections.singletonList("w1|none"), asked.walletChecks);
		ThorSwapService.CheckedWallet first = SwapWalletChecks.deliver(f,
				asked.lastCheck, "w1");
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "First"),
				text(root, R.id.eth_swap_recipient));
		review(root);
		assertEquals("w1|ETH.ETH|null|1000000|100", asked.calls.get(0));
		assertSame(first, asked.proofs.get(0));

		choose(recipients(root), "Second");
		ThorSwapService.CheckedWallet second = SwapWalletChecks.deliver(f,
				asked.lastCheck, "w2");
		assertEquals(Collections.singletonList(first), asked.dropped);
		review(root);
		assertEquals("w2|ETH.ETH|null|1000000|100", asked.calls.get(1));
		assertSame(second, asked.proofs.get(1));

		f.receiver.select(SwapAsset.of(ThorAsset.USDT));
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Second"),
				text(root, R.id.eth_swap_recipient));
		assertEquals(Arrays.asList("Second", another),
				items(recipients(root)));
		ShadowDialog.getLatestDialog().dismiss();
		f.payer.tolerance(50);
		review(root);
		assertEquals("w2|" + ThorAsset.USDT.pool() + "|null|1000000|50",
				asked.calls.get(2));
		assertSame(second, asked.proofs.get(2));

		String evm = EthAddress.parse(SwapAddressKit.sample(SwapChain.ETH))
				.toChecksumString();
		choose(recipients(root), another);
		assertEquals(a.getString(R.string.eth_sw9_kept_in_wallet, "Second"),
				text(root, R.id.eth_swap_keeper));
		type(root, R.id.eth_swap_address, evm);
		review(root);
		assertEquals("w2|" + ThorAsset.USDT.pool() + "|" + evm + "|1000000|50",
				asked.calls.get(3));
		assertNull(asked.proofs.get(3));
		assertEquals(Arrays.asList(first, second), asked.dropped);

		String doge = SwapAddressKit.sample(SwapChain.DOGE);
		f.receiver.select(SwapAsset.parse("DOGE.DOGE"));
		type(root, R.id.eth_swap_address, doge);
		type(root, R.id.eth_swap_amount, "0.00012345");
		f.payer.tolerance(300);
		review(root);
		assertEquals("w2|DOGE.DOGE|" + doge + "|12345|300", asked.calls.get(4));
		assertEquals(5, asked.calls.size());

		type(root, R.id.eth_swap_amount, "0.000000001");
		review(root);
		assertEquals(5, asked.calls.size());
		assertEquals(a.getString(R.string.eth_error_amount),
				text(root, R.id.eth_swap_amount_error));
		assertTrue(shown(root, R.id.eth_swap_amount_error));
		f.dialog.dismiss();
	}

	@Test
	public void theRecipientButtonFollowsTheChoiceAndAnAssetThatNoLongerFits()
			throws Exception {
		FragmentActivity a = host();
		String another = a.getString(R.string.eth_swap_where_outside);
		String select = a.getString(R.string.eth_swf_select_recipient);
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked, new ArrayList<>(), null);
		View root = f.screen.root;
		View review = root.findViewById(R.id.eth_swap_review);
		assertEquals(ThorAsset.USDT, f.receiver.asset().own);
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Own"),
				text(root, R.id.eth_swap_recipient));
		assertFalse(shown(root, R.id.eth_swap_outside_box));
		assertFalse(shown(root, R.id.eth_swap_keeper));
		assertFalse(review.isEnabled());
		type(root, R.id.eth_swap_amount, "1");
		assertTrue(review.isEnabled());

		assertEquals(Arrays.asList("Own", "Other", another),
				items(recipients(root)));
		choose(ShadowDialog.getLatestDialog(), "Other");
		assertTrue(f.receiver.checkingWallet());
		assertEquals(a.getString(R.string.eth_ux10_checking_wallet),
				text(root, R.id.eth_swap_recipient));
		assertFalse(root.findViewById(R.id.eth_swap_recipient).isEnabled());
		assertFalse(review.isEnabled());
		SwapWalletChecks.deliver(f, asked.lastCheck, "w2");
		assertFalse(f.receiver.checkingWallet());
		assertTrue(root.findViewById(R.id.eth_swap_recipient).isEnabled());
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Other"),
				text(root, R.id.eth_swap_recipient));
		assertTrue(review.isEnabled());

		f.receiver.select(SwapAsset.of(ThorAsset.DAI));
		assertEquals(select, text(root, R.id.eth_swap_recipient));
		assertFalse(review.isEnabled());
		assertEquals(Arrays.asList("Own", another), items(recipients(root)));
		choose(ShadowDialog.getLatestDialog(), another);
		assertEquals(another, text(root, R.id.eth_swap_recipient));
		assertTrue(shown(root, R.id.eth_swap_outside_box));
		assertTrue(f.receiver.outside());
		assertFalse(review.isEnabled());
		String evm = EthAddress.parse(SwapAddressKit.sample(SwapChain.ETH))
				.toChecksumString();
		type(root, R.id.eth_swap_address, evm);
		assertTrue(review.isEnabled());
		type(root, R.id.eth_swap_address, "   ");
		assertFalse(review.isEnabled());
		type(root, R.id.eth_swap_address, evm);

		f.receiver.select(SwapAsset.of(ThorAsset.USDT));
		assertEquals(evm, text(root, R.id.eth_swap_address));
		assertEquals(another, text(root, R.id.eth_swap_recipient));
		assertTrue(review.isEnabled());

		f.receiver.select(SwapAsset.of(ThorAsset.BTC));
		assertEquals("", text(root, R.id.eth_swap_address));
		assertEquals(another, text(root, R.id.eth_swap_recipient));
		assertFalse(review.isEnabled());

		f.offered(wideList());
		f.receiver.select(SwapAsset.parse("DOGE.DOGE"));
		assertEquals(another, text(root, R.id.eth_swap_recipient));
		assertEquals(Collections.singletonList(another),
				items(recipients(root)));
		ShadowDialog.getLatestDialog().dismiss();
		f.receiver.select(SwapAsset.of(ThorAsset.USDT));
		assertFalse(f.receiver.outside());
		assertEquals(select, text(root, R.id.eth_swap_recipient));
		assertFalse(shown(root, R.id.eth_swap_outside_box));
		assertFalse(review.isEnabled());
		assertEquals(1, asked.dropped.size());
		type(root, R.id.eth_swap_amount, "");
		assertFalse(review.isEnabled());
		assertTrue(asked.requests.isEmpty());
		f.dialog.dismiss();
	}

	@Test
	public void bitcoinWithoutAnOpenBitcoinWalletOffersToOpenThemOrAnAddress()
			throws Exception {
		FragmentActivity a = host();
		String another = a.getString(R.string.eth_swap_where_outside);
		String open = a.getString(R.string.eth_swf_open_bitcoin_wallets);
		Asked asked = new Asked();
		List<EthViewModel.WalletItem> bitcoin = new ArrayList<>();
		EthSwapScreens.Form f = form(a, asked, bitcoin, null);
		View root = f.screen.root;
		f.receiver.select(SwapAsset.of(ThorAsset.BTC));
		assertEquals(a.getString(R.string.eth_swf_select_recipient),
				text(root, R.id.eth_swap_recipient));
		assertEquals(0, asked.bitcoinAsked);
		Dialog chooser = recipients(root);
		assertEquals(Arrays.asList(open, another), items(chooser));
		assertTrue(SecureDialogs.isProtected(chooser.getWindow()));
		assertTrue(asked.tracked.contains(chooser));
		choose(chooser, open);
		assertEquals(1, asked.bitcoinAsked);
		assertFalse(f.receiver.outside());
		assertNull(f.receiver.target());
		assertEquals(1, asked.bitcoinAsked);
		ShadowDialog.getLatestDialog().dismiss();

		bitcoin.addAll(coins());
		assertEquals(Arrays.asList("Coins", another), items(recipients(root)));
		choose(ShadowDialog.getLatestDialog(), "Coins");
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Coins"),
				text(root, R.id.eth_swap_recipient));
		EthSwapScreens.Target t = f.receiver.target();
		assertNotNull(t);
		assertEquals("b1", t.walletId);
		assertNull(t.outsideAddress);
		f.dialog.dismiss();
	}

	@Test
	public void pasteAndScanSwitchToAnotherAddressOnlyWithAValidAddress()
			throws Exception {
		FragmentActivity a = host();
		String another = a.getString(R.string.eth_swap_where_outside);
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked, coins(), null);
		View root = f.screen.root;
		android.content.ClipboardManager cm = (android.content.ClipboardManager)
				a.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
		String own = a.getString(R.string.eth_swf_to_wallet, "Own");
		assertEquals(own, text(root, R.id.eth_swap_recipient));

		cm.setPrimaryClip(android.content.ClipData.newPlainText("x",
				"bitcoin:" + SwapAddressKit.sample(SwapChain.BTC)));
		root.findViewById(R.id.eth_swap_address_paste).performClick();
		idle();
		assertEquals(a.getString(R.string.eth_swap_paste_not_address,
				"Ethereum"), ShadowToast.getTextOfLatestToast());
		assertEquals(own, text(root, R.id.eth_swap_recipient));
		assertFalse(f.receiver.outside());
		assertEquals("", text(root, R.id.eth_swap_address));

		String evm = EthAddress.parse(SwapAddressKit.sample(SwapChain.ETH))
				.toChecksumString();
		cm.setPrimaryClip(android.content.ClipData.newPlainText("x",
				"ethereum:" + evm + "?memo=1"));
		root.findViewById(R.id.eth_swap_address_paste).performClick();
		idle();
		assertEquals(a.getString(R.string.eth_swap_paste_needs_tag),
				ShadowToast.getTextOfLatestToast());
		assertFalse(f.receiver.outside());

		cm.setPrimaryClip(android.content.ClipData.newPlainText("x", evm));
		root.findViewById(R.id.eth_swap_address_paste).performClick();
		idle();
		assertTrue(f.receiver.outside());
		assertEquals(evm, text(root, R.id.eth_swap_address));
		assertEquals(another, text(root, R.id.eth_swap_recipient));
		assertTrue(shown(root, R.id.eth_swap_outside_box));

		choose(recipients(root), "Own");
		assertFalse(f.receiver.outside());
		assertFalse(shown(root, R.id.eth_swap_outside_box));
		root.findViewById(R.id.eth_swap_address_scan).performClick();
		assertEquals(Collections.singletonList(SwapChain.ETH), asked.scans);
		f.scanned(SwapChain.ETH, "not an address");
		assertEquals(a.getString(R.string.eth_swap_scan_not_address,
				"Ethereum"), ShadowToast.getTextOfLatestToast());
		assertFalse(f.receiver.outside());
		String second = EthAddress.parse(SwapAddressKit.sample(SwapChain.ETH,
				0x33)).toChecksumString();
		f.scanned(SwapChain.BTC, second);
		assertFalse(f.receiver.outside());
		f.scanned(SwapChain.ETH, second);
		assertTrue(f.receiver.outside());
		assertEquals(second, text(root, R.id.eth_swap_address));
		assertEquals(another, text(root, R.id.eth_swap_recipient));

		type(root, R.id.eth_swap_amount, "2");
		review(root);
		assertEquals("w1|ETH|2000000000000000000||" + ThorAsset.USDT.pool()
				+ "|100|" + second + "|true", line(asked.requests.get(0)));
		f.dialog.dismiss();
	}

	@Test
	public void maxIsOfferedOnlyWhereTheLargestAmountIsKnown() throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked, coins(), balances(
				"2000000000000000000", "5500000000000000001", "7250000"));
		View root = f.screen.root;
		assertEquals(a.getString(R.string.eth_send_available, "2 ETH"),
				text(root, R.id.amt_available));
		assertFalse(shown(root, R.id.amt_max));

		f.payer.select(ThorAsset.DAI);
		assertEquals(a.getString(R.string.eth_send_available,
				"5.500000000000000001 DAI"),
				text(root, R.id.amt_available));
		assertTrue(shown(root, R.id.amt_max));
		root.findViewById(R.id.amt_max).performClick();
		assertEquals("5.500000000000000001",
				text(root, R.id.eth_swap_amount));
		f.receiver.select(SwapAsset.of(ThorAsset.USDT));
		review(root);
		assertEquals("w1|DAI|5500000000000000001|w1|" + ThorAsset.USDT.pool()
				+ "|100|null|false", line(asked.requests.get(0)));

		f.payer.select(ThorAsset.USDT);
		assertEquals(a.getString(R.string.eth_send_available, "7.25 USDT"),
				text(root, R.id.amt_available));
		assertTrue(shown(root, R.id.amt_max));
		root.findViewById(R.id.amt_max).performClick();
		assertEquals("7.25", text(root, R.id.eth_swap_amount));
		f.dialog.dismiss();

		EthSwapScreens.Form empty = form(a, new Asked(), coins(),
				balances("1", "0", null));
		empty.payer.select(ThorAsset.DAI);
		assertEquals(a.getString(R.string.eth_send_available, "0 DAI"),
				text(empty.screen.root, R.id.amt_available));
		assertFalse(shown(empty.screen.root, R.id.amt_max));
		empty.payer.select(ThorAsset.USDT);
		assertEquals(a.getString(R.string.eth_amount_unknown, "USDT"),
				text(empty.screen.root, R.id.amt_available));
		assertFalse(shown(empty.screen.root, R.id.amt_max));
		empty.dialog.dismiss();

		EthSwapScreens.Form unknown = form(a, new Asked(), coins(), null);
		assertEquals(a.getString(R.string.eth_amount_unknown, "ETH"),
				text(unknown.screen.root, R.id.amt_available));
		unknown.dialog.dismiss();

		EthSwapScreens.Form bitcoin = bitcoinForm(a, new AskedBitcoin(),
				50_000L);
		assertEquals(a.getString(R.string.eth_send_available, "0.0005 BTC"),
				text(bitcoin.screen.root, R.id.amt_available));
		assertFalse(shown(bitcoin.screen.root, R.id.amt_max));
		bitcoin.dialog.dismiss();
		EthSwapScreens.Form noScan = bitcoinForm(a, new AskedBitcoin(), null);
		assertEquals(a.getString(R.string.eth_amount_unknown, "BTC"),
				text(noScan.screen.root, R.id.amt_available));
		noScan.dialog.dismiss();

		assertNull(EthSwapScreens.Payer.largest(ThorAsset.ETH,
				BigInteger.TEN));
		assertNull(EthSwapScreens.Payer.largest(ThorAsset.BTC,
				BigInteger.TEN));
		assertNull(EthSwapScreens.Payer.largest(ThorAsset.DAI, null));
		assertNull(EthSwapScreens.Payer.largest(ThorAsset.DAI,
				BigInteger.ZERO));
		assertEquals(BigInteger.TEN, EthSwapScreens.Payer.largest(
				ThorAsset.USDT, BigInteger.TEN));
	}

	@Test
	public void theToleranceStartsAtOnePercentAndChangesInTheOptions()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked, coins(), null);
		View root = f.screen.root;
		assertEquals(100, ThorSwapService.DEFAULT_TOLERANCE);
		assertEquals(100, f.payer.tolerance());
		root.findViewById(R.id.eth_swap_options).performClick();
		idle();
		assertEquals(1, asked.tracked.size());
		Dialog options = asked.tracked.get(0);
		assertTrue(options.isShowing());
		assertTrue(SecureDialogs.isProtected(options.getWindow()));
		MaterialButtonToggleGroup group =
				options.findViewById(R.id.eth_swap_tolerance_group);
		assertEquals(R.id.eth_swap_tolerance_100, group.getCheckedButtonId());
		String shownText = allText(options.findViewById(
				R.id.vt_frame_content).getRootView());
		assertTrue(shownText, shownText.contains(a.getString(
				R.string.eth_swf_options)));
		assertTrue(shownText, shownText.contains(a.getString(
				R.string.eth_swap_tolerance)));
		assertTrue(shownText, shownText.contains(a.getString(
				R.string.eth_swap_notice_title)));
		assertTrue(shownText, shownText.contains(a.getString(
				R.string.eth_sw9_notice_network)));
		assertFalse(shownText.contains(a.getString(
				R.string.eth_swap_sources)));
		assertNull(options.findViewById(R.id.eth_swap_source_a));
		group.check(R.id.eth_swap_tolerance_200);
		idle();
		assertEquals(200, f.payer.tolerance());
		options.findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertFalse(options.isShowing());

		root.findViewById(R.id.eth_swap_options).performClick();
		idle();
		assertEquals(2, asked.tracked.size());
		Dialog again = asked.tracked.get(1);
		assertEquals(R.id.eth_swap_tolerance_200,
				((MaterialButtonToggleGroup) again.findViewById(
						R.id.eth_swap_tolerance_group)).getCheckedButtonId());
		((MaterialButtonToggleGroup) again.findViewById(
				R.id.eth_swap_tolerance_group)).check(
				R.id.eth_swap_tolerance_50);
		again.findViewById(R.id.vt_frame_back).performClick();
		idle();
		assertFalse(again.isShowing());
		assertEquals(50, f.payer.tolerance());
		type(root, R.id.eth_swap_amount, "1");
		review(root);
		assertEquals(50, asked.requests.get(0).toleranceBps);

		int[] all = {50, 100, 200, 300};
		for (int bps : all) {
			assertEquals(bps, EthSwapScreens.tolerance(
					EthSwapScreens.toleranceButton(bps)));
		}
		assertEquals(R.id.eth_swap_tolerance_100,
				EthSwapScreens.toleranceButton(7));
		f.dialog.dismiss();
	}

	@Test
	public void theReviewButtonWaitsForAnAmountAndARecipientAndKeepsTheRefusals()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked, coins(), null);
		View root = f.screen.root;
		View review = root.findViewById(R.id.eth_swap_review);
		assertEquals(a.getString(R.string.eth_sw9_enter_amount),
				((TextView) review).getText().toString());
		assertNull(root.findViewById(R.id.vt_frame_secondary));
		assertFalse(review.isEnabled());
		assertFalse(shown(root, R.id.eth_swap_amount_error));
		type(root, R.id.eth_swap_amount, "0");
		assertTrue(review.isEnabled());
		assertEquals(a.getString(R.string.eth_swf_review),
				((TextView) review).getText().toString());
		review(root);
		assertTrue(asked.requests.isEmpty());
		assertTrue(shown(root, R.id.eth_swap_amount_error));
		assertEquals(a.getString(R.string.eth_error_amount),
				text(root, R.id.eth_swap_amount_error));
		type(root, R.id.eth_swap_amount, "0.5");
		assertFalse(shown(root, R.id.eth_swap_amount_error));
		type(root, R.id.eth_swap_amount, "0.0000000000000000001");
		review(root);
		assertTrue(shown(root, R.id.eth_swap_amount_error));
		assertTrue(asked.requests.isEmpty());

		type(root, R.id.eth_swap_amount, "0.5");
		f.payer.select(ThorAsset.USDT);
		assertEquals(ThorAsset.BTC, f.receiver.asset().own);
		f.offered(Collections.singletonList(SwapAsset.of(ThorAsset.USDT)));
		assertEquals(ThorAsset.BTC, f.receiver.asset().own);
		f.payer.select(ThorAsset.ETH);
		assertEquals("", text(root, R.id.eth_swap_amount));
		type(root, R.id.eth_swap_amount, "0.5");
		f.receiver.select(SwapAsset.of(ThorAsset.ETH));
		review(root);
		assertEquals(a.getString(R.string.eth_swap_same_asset),
				ShadowToast.getTextOfLatestToast());
		assertTrue(asked.requests.isEmpty());

		f.receiver.select(SwapAsset.of(ThorAsset.USDT));
		choose(recipients(root), a.getString(R.string.eth_swap_where_outside));
		type(root, R.id.eth_swap_address, "0x12");
		assertTrue(review.isEnabled());
		review(root);
		assertEquals(a.getString(R.string.eth_swap_address_invalid,
				"Ethereum"), ((com.google.android.material.textfield
				.TextInputLayout) root.findViewById(R.id.eth_swap_til_address))
				.getError().toString());
		assertTrue(asked.requests.isEmpty());

		root.findViewById(R.id.eth_swap_close).performClick();
		idle();
		assertFalse(f.dialog.isShowing());
	}

	@Test
	public void theValueOfTheAmountShowsOnlyWithAPriceTheWalletHolds()
			throws Exception {
		FragmentActivity a = host();
		EthSwapScreens.Form f = form(a, new Asked(), coins(), null);
		View root = f.screen.root;
		View value = root.findViewById(R.id.amt_other);
		type(root, R.id.eth_swap_amount, "0.5");
		assertEquals(View.INVISIBLE, value.getVisibility());
		EthPrice.Rates rates = EthPrice.Rates.parse("ETH:USD:2000;DAI:USD:1");
		f.values((asset, atomic) -> EthSwapScreens.value(rates, "USD", asset,
				atomic));
		assertEquals(View.VISIBLE, value.getVisibility());
		assertEquals(EthText.fiatLine(rates, ETH, new BigInteger(
				"500000000000000000"), "USD"),
				text(root, R.id.amt_other));
		assertTrue(text(root, R.id.amt_other).contains("1,000.00"));
		type(root, R.id.eth_swap_amount, "");
		assertEquals(View.VISIBLE, value.getVisibility());
		assertEquals(EthText.fiatLine(rates, ETH, BigInteger.ZERO, "USD"),
				text(root, R.id.amt_other));
		type(root, R.id.eth_swap_amount, "3");
		assertTrue(text(root, R.id.amt_other).contains("6,000.00"));
		f.payer.select(ThorAsset.DAI);
		assertEquals(EthText.fiatLine(rates, WalletBalanceCache.Asset.DAI,
				BigInteger.ZERO, "USD"), text(root, R.id.amt_other));
		type(root, R.id.eth_swap_amount, "3");
		assertTrue(text(root, R.id.amt_other).contains("3.00"));
		f.payer.select(ThorAsset.USDT);
		assertEquals(View.INVISIBLE, value.getVisibility());
		assertEquals("", text(root, R.id.amt_other));
		f.values(null);
		f.payer.select(ThorAsset.ETH);
		assertEquals(View.INVISIBLE, value.getVisibility());
		f.dialog.dismiss();

		assertNull(EthSwapScreens.value(null, "USD", ThorAsset.ETH,
				BigInteger.ONE));
		assertNull(EthSwapScreens.value(rates, "EUR", ThorAsset.ETH,
				BigInteger.ONE));
		assertNull(EthSwapScreens.value(rates, "USD", ThorAsset.BTC,
				BigInteger.ONE));
		BtcPrice.Rates bitcoin = BtcPrice.Rates.fromJson("{\"USD\":60000}");
		assertNull(EthSwapScreens.value((BtcPrice.Rates) null, "USD",
				BigInteger.ONE));
		assertNull(EthSwapScreens.value(bitcoin, "EUR", BigInteger.ONE));
		String worth = EthSwapScreens.value(bitcoin, "USD",
				BigInteger.valueOf(50_000_000L));
		assertNotNull(worth);
		assertTrue(worth, worth.contains("30,000.00"));
		EthSwapScreens.Form b = bitcoinForm(a, new AskedBitcoin(), 1L);
		b.values((asset, sat) -> EthSwapScreens.value(bitcoin, "USD", sat));
		type(b.screen.root, R.id.eth_swap_amount, "0.5");
		assertEquals(worth, text(b.screen.root, R.id.amt_other));
		b.dialog.dismiss();
	}

	@Test
	public void pillsCarryABadgeACodeAndALabelAndBitcoinHasNoChoice()
			throws Exception {
		assertEquals("ETH", EthSwapScreens.badgeCode("ETH"));
		assertEquals("USDT", EthSwapScreens.badgeCode("usdt"));
		assertEquals("FLOK", EthSwapScreens.badgeCode("FLOKI"));
		assertEquals("1INC", EthSwapScreens.badgeCode(" 1inch "));
		assertEquals("", EthSwapScreens.badgeCode(""));
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked, coins(), null);
		View root = f.screen.root;
		assertEquals("ETH", text(root, R.id.eth_swap_from_badge));
		assertEquals("ETH", text(root, R.id.eth_swap_from_code));
		View pay = root.findViewById(R.id.eth_swap_from_asset);
		assertEquals(a.getString(R.string.eth_swf_pay_asset_change,
				"ETH on Ethereum"), pay.getContentDescription().toString());
		assertEquals("Ethereum", text(root, R.id.eth_swap_from_tags));
		assertTrue(pay.isClickable());
		assertTrue(shown(root, R.id.eth_swap_from_chevron));
		assertEquals("USDT", text(root, R.id.eth_swap_to_badge));
		assertEquals("USDT", text(root, R.id.eth_swap_to_code));
		assertEquals("Ethereum  ERC-20", text(root, R.id.eth_swap_to_tags));
		assertFalse(shown(root, R.id.eth_swap_to_asset_id));
		assertEquals(a.getString(R.string.eth_swf_receive_asset_change,
				"USDT on Ethereum, ERC-20"),
				root.findViewById(R.id.eth_swap_to_asset)
						.getContentDescription().toString());
		assertEquals("Own", text(root, R.id.eth_swap_from_wallet));
		assertTrue(shown(root, R.id.eth_swap_from_row));
		View arrow = root.findViewById(R.id.eth_swap_direction);
		assertFalse(arrow.hasOnClickListeners());
		assertFalse(arrow.isClickable());
		assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO,
				arrow.getImportantForAccessibility());

		pay.performClick();
		idle();
		assertEquals(1, asked.tracked.size());
		Dialog chooser = asked.tracked.get(0);
		assertTrue(chooser.isShowing());
		assertTrue(SecureDialogs.isProtected(chooser.getWindow()));
		List<View> rows = assetRows(chooser.findViewById(
				R.id.eth_swap_asset_list));
		assertEquals(3, rows.size());
		assertEquals(View.GONE, chooser.findViewById(
				R.id.eth_swap_til_filter).getVisibility());
		assertEquals("DAI", text(rows.get(1), R.id.eth_swap_asset_badge));
		assertEquals("DAI", text(rows.get(1), R.id.eth_swap_asset_name));
		assertEquals("Ethereum  ERC-20",
				text(rows.get(1), R.id.eth_swap_asset_tags));
		assertEquals("Ethereum", text(rows.get(0), R.id.eth_swap_asset_tags));
		rows.get(2).performClick();
		idle();
		assertFalse(chooser.isShowing());
		assertEquals(ThorAsset.USDT, f.payer.asset());
		assertEquals("USDT", text(root, R.id.eth_swap_from_code));
		assertEquals(ThorAsset.BTC, f.receiver.asset().own);
		assertEquals("BTC", text(root, R.id.eth_swap_to_badge));
		assertFalse(shown(root, R.id.eth_swap_to_asset_id));

		f.offered(wideList());
		root.findViewById(R.id.eth_swap_to_asset).performClick();
		idle();
		Dialog picker = ShadowDialog.getLatestDialog();
		List<View> list = assetRows(picker.findViewById(
				R.id.eth_swap_asset_list));
		assertEquals(7, list.size());
		assertEquals("BTC", text(list.get(0), R.id.eth_swap_asset_badge));
		assertEquals("RUNE", text(list.get(6), R.id.eth_swap_asset_badge));
		picker.dismiss();
		f.dialog.dismiss();

		EthSwapScreens.Form b = bitcoinForm(a, new AskedBitcoin(), 1L);
		View fixed = b.screen.root.findViewById(R.id.eth_swap_from_asset);
		assertEquals(a.getString(R.string.eth_swf_pay_asset, "BTC on Bitcoin"),
				fixed.getContentDescription().toString());
		assertFalse(fixed.isClickable());
		assertFalse(fixed.hasOnClickListeners());
		assertFalse(shown(b.screen.root, R.id.eth_swap_from_chevron));
		assertEquals("BTC", text(b.screen.root, R.id.eth_swap_from_badge));
		assertEquals("Savings", text(b.screen.root, R.id.eth_swap_from_wallet));
		b.dialog.dismiss();
	}

	private static List<View> assetRows(ViewGroup list) {
		List<View> out = new ArrayList<>();
		for (int i = 0; i < list.getChildCount(); i++) {
			View row = list.getChildAt(i);
			if (row.findViewById(R.id.eth_swap_asset_name) != null) out.add(row);
		}
		return out;
	}

	private static void fits(boolean rightToLeft) {
		FragmentActivity a = host();
		assertEquals(rightToLeft, a.getResources().getConfiguration()
				.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
		AskedBitcoin asked = new AskedBitcoin();
		EthSwapScreens.Form f = bitcoinForm(a, asked, 2_100_000_000_000_000L);
		View root = f.screen.root;
		f.offered(wideList());
		f.receiver.select(SwapAsset.parse("DOGE.DOGE"));
		type(root, R.id.eth_swap_amount, "20999999.99999999");
		int width = 320;
		root.measure(View.MeasureSpec.makeMeasureSpec(width,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				640, View.MeasureSpec.EXACTLY));
		root.layout(0, 0, width, 640);
		int[] targets = {R.id.eth_swap_close, R.id.eth_swap_options,
				R.id.eth_swap_address_paste, R.id.eth_swap_address_scan,
				R.id.eth_swap_from_asset, R.id.eth_swap_to_asset,
				R.id.eth_swap_recipient, R.id.eth_swap_keeper,
				R.id.eth_swap_history, R.id.eth_swap_review};
		for (int id : targets) {
			View v = root.findViewById(id);
			String name = a.getResources().getResourceEntryName(id);
			assertTrue(name, v.getHeight() >= 48);
			assertTrue(name, v.getWidth() >= 48);
			int[] at = new int[2];
			v.getLocationInWindow(at);
			int[] origin = new int[2];
			root.getLocationInWindow(origin);
			assertTrue(name, at[0] - origin[0] >= 0);
			assertTrue(name, at[0] - origin[0] + v.getWidth() <= width);
		}
		View pay = root.findViewById(R.id.eth_swap_pay_card);
		View receive = root.findViewById(R.id.eth_swap_receive_card);
		View arrow = root.findViewById(R.id.eth_swap_direction);
		assertEquals(16, receive.getTop() - pay.getBottom());
		assertEquals(pay.getBottom() + 8, (arrow.getTop() + arrow.getBottom())
				/ 2);
		assertEquals((pay.getLeft() + pay.getRight()) / 2,
				(arrow.getLeft() + arrow.getRight()) / 2);
		assertEquals(View.LAYOUT_DIRECTION_RTL == root.getLayoutDirection(),
				rightToLeft);
		View close = root.findViewById(R.id.eth_swap_close);
		View options = root.findViewById(R.id.eth_swap_options);
		assertEquals(rightToLeft, close.getLeft() > options.getLeft());
		TextView address = root.findViewById(R.id.eth_swap_address);
		assertNull(address.getEllipsize());
		f.dialog.dismiss();
	}

	@Test
	public void theFormFitsANarrowScreen() {
		fits(false);
	}

	@Test
	@Config(sdk = 29, qualifiers = "ar")
	public void theFormFitsANarrowScreenRightToLeft() {
		fits(true);
	}

	private static List<EthViewModel.WalletItem> lockedOther() {
		return Arrays.asList(
				new EthViewModel.WalletItem("w1", "Own", true,
						Arrays.asList(ETH, DAI, USDT)),
				new EthViewModel.WalletItem("w2", "Other", true,
						Arrays.asList(ETH, USDT)));
	}

	private static void ok(Dialog prompt) {
		prompt.findViewById(R.id.vt_frame_primary).performClick();
		idle();
	}

	@Test
	public void aWalletPasswordTypedDuringItsDelayIsSaidAsADelay()
			throws Exception {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				EthSwapFormTest::lockedOther, ArrayList::new, () -> {
				}, Arrays.asList(ETH, DAI, USDT), null, asked);
		f.dialog.show();
		idle();
		View root = f.screen.root;
		type(root, R.id.eth_swap_amount, "1");

		choose(recipients(root), "Other");
		Dialog prompt = asked.tracked.get(asked.tracked.size() - 1);
		type(prompt.findViewById(android.R.id.content),
				R.id.eth_swap_destination_password, "not-it");
		ok(prompt);
		assertTrue(f.walletChecked(new EthSwapViewModel.WalletCheck(
				asked.lastCheck, "w2", null,
				R.string.eth_error_wrong_password)));
		idle();
		assertEquals(a.getString(R.string.wallet_wrong_password),
				ShadowToast.getTextOfLatestToast());

		asked.delayed.add("w2");
		choose(recipients(root), "Other");
		prompt = asked.tracked.get(asked.tracked.size() - 1);
		type(prompt.findViewById(android.R.id.content),
				R.id.eth_swap_destination_password,
				String.valueOf(ThorTestWallets.password()));
		ok(prompt);
		assertTrue(f.walletChecked(new EthSwapViewModel.WalletCheck(
				asked.lastCheck, "w2", null,
				R.string.eth_error_wrong_password)));
		idle();
		assertEquals(a.getString(R.string.wallet_auth_too_many),
				ShadowToast.getTextOfLatestToast());

		choose(recipients(root), "Other");
		prompt = asked.tracked.get(asked.tracked.size() - 1);
		type(prompt.findViewById(android.R.id.content),
				R.id.eth_swap_destination_password, "not-it");
		ok(prompt);
		assertTrue(f.walletChecked(new EthSwapViewModel.WalletCheck(
				asked.lastCheck, "w2", null,
				R.string.eth_error_address_mismatch)));
		idle();
		assertEquals(a.getString(R.string.eth_error_address_mismatch),
				ShadowToast.getTextOfLatestToast());
		f.dialog.dismiss();
	}

	@Test
	public void anotherWalletWithAPasswordIsAskedForAndTheOpenOneIsNot()
			throws Exception {
		FragmentActivity a = host();
		String select = a.getString(R.string.eth_swf_select_recipient);
		Asked asked = new Asked();
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				EthSwapFormTest::lockedOther, ArrayList::new, () -> {
				}, Arrays.asList(ETH, DAI, USDT), null, asked);
		f.dialog.show();
		idle();
		View root = f.screen.root;
		View review = root.findViewById(R.id.eth_swap_review);
		type(root, R.id.eth_swap_amount, "1");
		int tracked = asked.tracked.size();
		choose(recipients(root), "Own");
		assertEquals(tracked + 1, asked.tracked.size());
		assertTrue(asked.walletChecks.isEmpty());
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Own"),
				text(root, R.id.eth_swap_recipient));
		review(root);
		assertNull(asked.requests.get(0).checked);
		assertEquals("w1", asked.requests.get(0).toWalletId);

		choose(recipients(root), "Other");
		Dialog prompt = asked.tracked.get(asked.tracked.size() - 1);
		assertTrue(prompt.isShowing());
		assertTrue(SecureDialogs.isProtected(prompt.getWindow()));
		assertEquals("Password of wallet Other", String.valueOf(
				((com.google.android.material.textfield.TextInputLayout)
						prompt.findViewById(
								R.id.eth_swap_til_destination_password))
						.getHint()));
		assertEquals(a.getString(R.string.eth_swf_wallet_helper,
				a.getString(R.string.eth_asset_name)),
				text(prompt.findViewById(android.R.id.content),
						R.id.eth_swap_destination_helper));
		assertEquals(a.getString(R.string.eth_asset_name),
				text(prompt.findViewById(android.R.id.content),
						R.id.xr_frame_pill));
		assertFalse(shown(prompt.findViewById(android.R.id.content),
				R.id.eth_swap_destination_body));
		assertEquals(select, text(root, R.id.eth_swap_recipient));
		assertFalse(review.isEnabled());
		prompt.findViewById(R.id.vt_frame_secondary).performClick();
		idle();
		assertFalse(prompt.isShowing());
		assertTrue(asked.walletChecks.isEmpty());
		assertEquals(select, text(root, R.id.eth_swap_recipient));
		assertFalse(review.isEnabled());
		review(root);
		assertEquals(1, asked.requests.size());
		ShadowDialog.getLatestDialog().dismiss();

		choose(recipients(root), "Other");
		prompt = asked.tracked.get(asked.tracked.size() - 1);
		type(prompt.findViewById(android.R.id.content),
				R.id.eth_swap_destination_password, "not-it");
		ok(prompt);
		assertEquals(Collections.singletonList("w2|wrong"), asked.walletChecks);
		long refused = asked.lastCheck;
		assertTrue(f.walletChecked(new EthSwapViewModel.WalletCheck(refused,
				"w2", null, R.string.eth_error_wrong_password)));
		idle();
		assertEquals(a.getString(R.string.wallet_wrong_password),
				ShadowToast.getTextOfLatestToast());
		assertEquals(select, text(root, R.id.eth_swap_recipient));
		assertFalse(review.isEnabled());

		choose(recipients(root), "Other");
		prompt = asked.tracked.get(asked.tracked.size() - 1);
		type(prompt.findViewById(android.R.id.content),
				R.id.eth_swap_destination_password,
				String.valueOf(ThorTestWallets.password()));
		ok(prompt);
		assertEquals(Arrays.asList("w2|wrong", "w2|right"), asked.walletChecks);
		ThorSwapService.CheckedWallet stale = SwapWalletChecks.made("w2");
		assertFalse(f.walletChecked(new EthSwapViewModel.WalletCheck(refused,
				"w2", stale, 0)));
		assertTrue(f.receiver.checkingWallet());
		assertEquals(a.getString(R.string.eth_ux10_checking_wallet),
				text(root, R.id.eth_swap_recipient));
		ThorSwapService.CheckedWallet proof = SwapWalletChecks.deliver(f,
				asked.lastCheck, "w2");
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Other"),
				text(root, R.id.eth_swap_recipient));
		assertTrue(review.isEnabled());
		review(root);
		assertEquals("w2", asked.requests.get(1).toWalletId);
		assertSame(proof, asked.requests.get(1).checked);
		assertTrue(asked.dropped.isEmpty());

		choose(recipients(root), "Own");
		assertEquals(Collections.singletonList(proof), asked.dropped);
		assertEquals(2, asked.walletChecks.size());
		review(root);
		assertNull(asked.requests.get(2).checked);

		choose(recipients(root), "Other");
		prompt = asked.tracked.get(asked.tracked.size() - 1);
		type(prompt.findViewById(android.R.id.content),
				R.id.eth_swap_destination_password,
				String.valueOf(ThorTestWallets.password()));
		ok(prompt);
		ThorSwapService.CheckedWallet last = SwapWalletChecks.deliver(f,
				asked.lastCheck, "w2");
		f.forget();
		assertEquals(Arrays.asList(proof, last), asked.dropped);
		f.dialog.dismiss();
	}

	@Test
	public void aCheckThatFailsNamesTheWalletOrSaysWhatIsWrong() {
		FragmentActivity a = host();
		assertEquals("Wrong password of wallet Other.",
				EthSwapScreens.walletCheckError(a,
						R.string.eth_error_wrong_password, "Other"));
		assertEquals("Enter the password of wallet Other.",
				EthSwapScreens.walletCheckError(a,
						R.string.eth_error_password_needed, "Other"));
		assertEquals(a.getString(R.string.eth_error_address_mismatch),
				EthSwapScreens.walletCheckError(a,
						R.string.eth_error_address_mismatch, "Other"));
		assertEquals(a.getString(R.string.eth_error_generic),
				EthSwapScreens.walletCheckError(a, 0, "Other"));
	}

	@Test
	public void theReviewButtonShowsItsOwnProgressAndAFailureStaysInTheForm() {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapScreens.Form f = form(a, asked, new ArrayList<>(), null);
		View root = f.screen.root;
		com.google.android.material.button.MaterialButton review =
				root.findViewById(R.id.eth_swap_review);
		int[] edits = new int[1];
		f.onEdited(() -> edits[0]++);
		type(root, R.id.eth_swap_amount, "1");
		assertEquals(0, edits[0]);
		assertTrue(review.isEnabled());
		String label = review.getText().toString();
		String checking = a.getString(R.string.eth_ux10_swap_checking);
		String failed = a.getString(
				R.string.eth_swap_error_network_unreachable);
		Dialog before = ShadowDialog.getLatestDialog();
		review(root);
		assertEquals(1, asked.requests.size());

		f.quoting(checking);
		assertTrue(f.quoteRunning());
		assertTrue(f.quoteShown());
		assertFalse(review.isEnabled());
		assertEquals(checking, review.getText().toString());
		assertNotNull(review.getIcon());
		assertTrue(f.dialog.isShowing());
		assertFalse(shown(root, R.id.eth_ux10_inline));
		f.balances(EthSwapScreens.held(null));
		f.prices(null);
		assertTrue(f.quoteRunning());
		assertEquals(checking, review.getText().toString());
		assertEquals(0, edits[0]);

		f.quoteFailed(failed, true, null, null);
		assertFalse(f.quoteRunning());
		assertTrue(review.isEnabled());
		assertEquals(label, review.getText().toString());
		assertNull(review.getIcon());
		assertTrue(shown(root, R.id.eth_ux10_inline));
		assertEquals(failed, text(root, R.id.eth_ux10_inline_text));
		assertEquals(failed, f.quoteMessage().toString());
		assertTrue(shown(root, R.id.eth_ux10_inline_retry));
		assertEquals(a.getString(R.string.try_again_button),
				text(root, R.id.eth_ux10_inline_retry));
		assertFalse(shown(root, R.id.eth_ux10_inline_link));
		assertSame(before, ShadowDialog.getLatestDialog());
		assertNull(ShadowToast.getLatestToast());
		root.findViewById(R.id.eth_ux10_inline_retry).performClick();
		idle();
		assertEquals(2, asked.requests.size());

		int[] linked = new int[1];
		f.quoteFailed(a.getString(R.string.eth_swap_error_off), false,
				a.getString(R.string.eth_swap_settings), () -> linked[0]++);
		assertFalse(shown(root, R.id.eth_ux10_inline_retry));
		assertTrue(shown(root, R.id.eth_ux10_inline_link));
		assertEquals(a.getString(R.string.eth_swap_settings),
				text(root, R.id.eth_ux10_inline_link));
		root.findViewById(R.id.eth_ux10_inline_link).performClick();
		assertEquals(1, linked[0]);
		assertEquals(0, edits[0]);

		type(root, R.id.eth_swap_amount, "2");
		assertEquals(1, edits[0]);
		assertFalse(f.quoteShown());
		assertFalse(shown(root, R.id.eth_ux10_inline));
		assertEquals("", f.quoteMessage().toString());

		f.quoting(checking);
		type(root, R.id.eth_swap_amount, "3");
		assertEquals(2, edits[0]);
		assertFalse(f.quoteRunning());
		assertTrue(review.isEnabled());
		assertEquals(label, review.getText().toString());

		f.quoting(checking);
		f.receiver.toAnotherAddress();
		assertEquals(3, edits[0]);
		assertFalse(f.quoteRunning());
		assertFalse(review.isEnabled());

		f.receiver.receiveHere(ThorAsset.USDT);
		f.quoting(checking);
		f.quoteIdle();
		assertFalse(f.quoteRunning());
		assertFalse(f.quoteShown());
		assertTrue(review.isEnabled());
		assertEquals(label, review.getText().toString());
		assertEquals(3, edits[0]);
		type(root, R.id.eth_swap_amount, "4");
		assertEquals(3, edits[0]);
	}
}
