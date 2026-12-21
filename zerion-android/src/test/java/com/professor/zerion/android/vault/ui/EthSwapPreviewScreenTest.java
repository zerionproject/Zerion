package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.FiatText;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.swap.SwapAddressKit;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import androidx.appcompat.app.AlertDialog;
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
public class EthSwapPreviewScreenTest {

	private static final WalletBalanceCache.Asset ETH =
			WalletBalanceCache.Asset.ETH;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;
	private static final WalletBalanceCache.Asset USDC =
			WalletBalanceCache.Asset.USDC;
	private static final SwapAsset TO_USDT = SwapAsset.of(ThorAsset.USDT);
	private static final SwapAsset TO_USDC = SwapAsset.of(ThorAsset.USDC);

	private static class Asked implements EthSwapScreens.Host {
		final List<String> previews = new ArrayList<>();
		final List<Dialog> tracked = new ArrayList<>();
		long ticket = 70L;
		int history;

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

		@Override
		public long checkWallet(String walletId, char[] password) {
			return EthSwapScreens.NO_REQUEST;
		}

		@Override
		public void dropChecked(ThorSwapService.CheckedWallet wallet) {
		}

		@Override
		public long preview(ThorAsset from, BigInteger amount, SwapAsset to) {
			previews.add(from + "|" + amount + "|" + to.pool());
			return ++ticket;
		}

		@Override
		public void history() {
			history++;
		}
	}

	private static final class AskedEthereum extends Asked
			implements EthSwapScreens.FormHost {
		final List<ThorSwapService.Request> requests = new ArrayList<>();

		@Override
		public void quote(ThorSwapService.Request request) {
			requests.add(request);
		}
	}

	private static final class AskedBitcoin extends Asked
			implements EthSwapScreens.BitcoinFormHost {
		int quotes;

		@Override
		public void quote(String ethWalletId, SwapAsset to,
				String outsideAddress, ThorSwapService.CheckedWallet checked,
				long amountSat, int toleranceBps) {
			quotes++;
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

	private static void pass(long ms) {
		shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
	}

	private static List<EthViewModel.WalletItem> wallets() {
		return Arrays.asList(
				new EthViewModel.WalletItem("w1", "Own", false,
						Arrays.asList(ETH, DAI, USDT)),
				new EthViewModel.WalletItem("w2", "Other", false,
						Arrays.asList(ETH, USDT)));
	}

	private static EthBalances balances(String eth, String usdt) {
		Map<WalletBalanceCache.Asset, BigInteger> held =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		held.put(ETH, new BigInteger(eth));
		held.put(USDT, new BigInteger(usdt));
		return new EthBalances(held,
				EnumSet.noneOf(WalletBalanceCache.Asset.class),
				BigInteger.TEN, 1L);
	}

	private static EthSwapScreens.Form form(FragmentActivity a,
			AskedEthereum host, EthBalances balances) {
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				EthSwapPreviewScreenTest::wallets,
				() -> Collections.singletonList(
						new EthViewModel.WalletItem("b1", "Coins", false)),
				() -> {
				}, Arrays.asList(ETH, DAI, USDT), balances, host);
		f.dialog.show();
		idle();
		return f;
	}

	private static EthSwapScreens.Form bitcoinForm(FragmentActivity a,
			AskedBitcoin host, Long balance) {
		EthSwapScreens.Form f = EthSwapScreens.openBitcoinForm(a, "Savings",
				Collections.singletonList(new VaultViewModel.SwapTarget("w1",
						"First", false, Arrays.asList(ETH, USDT))), balance,
				host);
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

	private static void type(View root, String text) {
		((EditText) root.findViewById(R.id.eth_swap_amount)).setText(text);
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static boolean shown(View root, int id) {
		return root.findViewById(id).getVisibility() == View.VISIBLE;
	}

	private static ThorSwapService.Preview answer(ThorAsset from,
			SwapAsset to, String amount, String out1e8, long seconds,
			String min1e8) {
		BigInteger paid = new BigInteger(amount);
		return new ThorSwapService.Preview(from, to, paid, from.to1e8(paid),
				new BigInteger(out1e8), new BigInteger("150000000"), seconds,
				new BigInteger(min1e8));
	}

	private static EthSwapScreens.Prices prices(String eth, String usdt) {
		return new EthSwapScreens.Prices() {
			@Override
			public BigDecimal price(ThorAsset asset) {
				if (asset == ThorAsset.ETH) return new BigDecimal(eth);
				return asset == ThorAsset.USDT && usdt != null
						? new BigDecimal(usdt) : null;
			}

			@Override
			public String currency() {
				return "USD";
			}
		};
	}

	@Test
	public void theReceiveCardShowsWhatComesBackAfterAPause() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked, null);
		View root = f.screen.root;
		String hint = a.getString(R.string.eth_swf_amount_hint);
		assertEquals(EthSwapPreviewer.State.IDLE, f.previewState());
		assertEquals(hint, text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_to_progress));
		assertEquals(View.INVISIBLE, root.findViewById(R.id.eth_swap_to_value)
				.getVisibility());
		assertFalse(shown(root, R.id.eth_swap_to_note));
		assertFalse(shown(root, R.id.eth_swap_rate));
		assertFalse(shown(root, R.id.eth_swap_time_row));
		assertNotNull(root.findViewById(R.id.eth_swap_to_progress)
				.getContentDescription());

		type(root, "0.1");
		assertEquals(EthSwapPreviewer.State.WAITING, f.previewState());
		assertTrue(shown(root, R.id.eth_swap_to_progress));
		pass(699L);
		assertTrue(asked.previews.isEmpty());
		type(root, "0.2");
		pass(699L);
		assertTrue(asked.previews.isEmpty());
		pass(1L);
		assertEquals(Collections.singletonList("ETH|200000000000000000|"
				+ ThorAsset.USDT.pool()), asked.previews);
		assertTrue(shown(root, R.id.eth_swap_to_progress));
		assertEquals(hint, text(root, R.id.eth_swap_to_amount));

		ThorSwapService.Preview p = answer(ThorAsset.ETH, TO_USDT,
				"200000000000000000", "59812345678", 630L, "1000");
		assertFalse(f.previewed(new EthSwapViewModel.Previewed(
				asked.ticket - 1, p, 0)));
		assertEquals(hint, text(root, R.id.eth_swap_to_amount));
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				p, 0)));
		assertEquals(EthSwapPreviewer.State.READY, f.previewState());
		assertFalse(shown(root, R.id.eth_swap_to_progress));
		assertEquals(EthSwapScreens.ABOUT + "598.123456",
				text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_to_note));
		assertTrue(shown(root, R.id.eth_swap_rate));
		assertEquals(a.getString(R.string.eth_sw9_rate, "ETH", "2990.61",
				"USDT"), text(root, R.id.eth_swap_rate));
		assertEquals("1 ETH = 2990.61 USDT", text(root, R.id.eth_swap_rate));
		assertTrue(shown(root, R.id.eth_swap_time_row));
		assertEquals("About 11 min", text(root, R.id.eth_swap_time));
		assertEquals(View.INVISIBLE, root.findViewById(R.id.eth_swap_to_value)
				.getVisibility());

		f.prices(prices("3000", "1"));
		assertTrue(shown(root, R.id.eth_swap_to_value));
		assertEquals(FiatText.about(new BigDecimal("598.12345678"),
				"USD"), text(root, R.id.eth_swap_to_value));
		assertTrue(text(root, R.id.eth_swap_to_value).startsWith(
				EthSwapScreens.ABOUT));
		assertEquals("\u2248 598.12 USD", text(root, R.id.eth_swap_to_value));
		f.prices(prices("3000", null));
		assertTrue(shown(root, R.id.eth_swap_to_value));
		assertTrue(text(root, R.id.eth_swap_to_value),
				text(root, R.id.eth_swap_to_value).contains("598.49"));
		f.prices(null);
		assertEquals(View.INVISIBLE, root.findViewById(R.id.eth_swap_to_value)
				.getVisibility());
		assertEquals("", text(root, R.id.eth_swap_to_value));

		type(root, "0.2");
		pass(700L);
		assertEquals(1, asked.previews.size());
		assertEquals(EthSwapScreens.ABOUT + "598.123456",
				text(root, R.id.eth_swap_to_amount));

		long old = asked.ticket;
		type(root, "0.3");
		assertEquals(EthSwapPreviewer.State.WAITING, f.previewState());
		assertEquals(hint, text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_rate));
		assertFalse(shown(root, R.id.eth_swap_time_row));
		assertTrue(shown(root, R.id.eth_swap_to_progress));
		pass(700L);
		assertEquals(2, asked.previews.size());
		assertFalse(f.previewed(new EthSwapViewModel.Previewed(old, p, 0)));
		assertEquals(hint, text(root, R.id.eth_swap_to_amount));

		f.receiver.select(SwapAsset.of(ThorAsset.ETH));
		assertEquals(EthSwapPreviewer.State.IDLE, f.previewState());
		assertFalse(shown(root, R.id.eth_swap_to_progress));
		pass(2_000L);
		assertEquals(2, asked.previews.size());
		f.offered(wideList());
		f.receiver.select(SwapAsset.parse("DOGE.DOGE"));
		pass(700L);
		assertEquals("ETH|300000000000000000|DOGE.DOGE",
				asked.previews.get(2));
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				answer(ThorAsset.ETH, SwapAsset.parse("DOGE.DOGE"),
						"300000000000000000", "450012345678", 30L, "1000"),
				0)));
		assertEquals(EthSwapScreens.ABOUT + "4500.12345678",
				text(root, R.id.eth_swap_to_amount));
		assertEquals(a.getString(R.string.eth_sw9_time_short),
				text(root, R.id.eth_swap_time));
		f.prices(prices("3000", "1"));
		assertTrue(shown(root, R.id.eth_swap_to_value));
		assertTrue(text(root, R.id.eth_swap_to_value),
				text(root, R.id.eth_swap_to_value).contains("899.70"));

		type(root, "");
		assertEquals(EthSwapPreviewer.State.IDLE, f.previewState());
		assertEquals(hint, text(root, R.id.eth_swap_to_amount));
		type(root, "0");
		assertEquals(EthSwapPreviewer.State.IDLE, f.previewState());
		type(root, "0.0000000000000000001");
		assertEquals(EthSwapPreviewer.State.IDLE, f.previewState());
		pass(2_000L);
		assertEquals(3, asked.previews.size());

		type(root, "0.4");
		f.dialog.dismiss();
		f.forget();
		pass(2_000L);
		assertEquals(3, asked.previews.size());
		assertFalse(f.previewed(new EthSwapViewModel.Previewed(
				asked.ticket + 1, p, 0)));
		assertTrue(asked.requests.isEmpty());
	}

	@Test
	public void aPriceThatFailsShowsOneLineAndTheFormStaysUsable()
			throws Exception {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked, null);
		View root = f.screen.root;
		type(root, "0.1");
		pass(700L);
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				null, R.string.eth_swap_error_disagree)));
		assertEquals(EthSwapPreviewer.State.FAILED, f.previewState());
		assertFalse(shown(root, R.id.eth_swap_to_progress));
		TextView note = root.findViewById(R.id.eth_swap_to_note);
		assertEquals(View.VISIBLE, note.getVisibility());
		assertEquals(a.getString(R.string.eth_sw9_preview_failed),
				note.getText().toString());
		assertTrue(note.isClickable());
		float density = a.getResources().getDisplayMetrics().density;
		assertTrue(note.getMinimumHeight() >= (int) (48 * density));
		assertEquals(a.getString(R.string.eth_swf_amount_hint),
				text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_rate));
		View review = root.findViewById(R.id.eth_swap_review);
		assertTrue(review.isEnabled());
		review.performClick();
		idle();
		assertEquals(1, asked.requests.size());

		note.performClick();
		assertEquals(EthSwapPreviewer.State.WAITING, f.previewState());
		assertEquals(View.GONE, note.getVisibility());
		assertFalse(note.isClickable());
		assertTrue(shown(root, R.id.eth_swap_to_progress));
		pass(700L);
		assertEquals(2, asked.previews.size());
		assertEquals(asked.previews.get(0), asked.previews.get(1));

		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				answer(ThorAsset.ETH, TO_USDT, "100000000000000000",
						"29800000000", 600L, "20000000"), 0)));
		assertEquals(EthSwapPreviewer.State.READY, f.previewState());
		assertEquals(EthSwapScreens.ABOUT + "298",
				text(root, R.id.eth_swap_to_amount));
		assertEquals(View.VISIBLE, note.getVisibility());
		assertEquals(a.getString(R.string.eth_sw9_preview_minimum, "0.2 ETH"),
				note.getText().toString());
		assertFalse(note.isClickable());
		assertFalse(note.hasOnClickListeners());
		assertTrue(review.isEnabled());
		f.dialog.dismiss();
	}

	@Test
	public void anAmountUnderTheMinimumSaysSoInTheReceiveCard() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked, null);
		View root = f.screen.root;
		f.prices(prices("3000", "1"));
		type(root, "0.001");
		pass(700L);
		BigInteger paid = new BigInteger("1000000000000000");
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				ThorSwapService.Preview.tooSmall(ThorAsset.ETH, TO_USDT, paid,
						ThorAsset.ETH.to1e8(paid), new BigInteger("183601")),
				0)));
		assertEquals(EthSwapPreviewer.State.READY, f.previewState());
		TextView note = root.findViewById(R.id.eth_swap_to_note);
		assertEquals(View.VISIBLE, note.getVisibility());
		String least = EthSwapScreens.amount(ThorAsset.ETH,
				new BigInteger("1836010000000000"));
		assertTrue(least, least.startsWith("0.00183601"));
		assertEquals(a.getString(R.string.eth_sw9_preview_minimum, least),
				note.getText().toString());
		assertEquals("Below the swap minimum of about " + least,
				note.getText().toString());
		assertFalse(note.isClickable());
		assertEquals(a.getString(R.string.eth_swf_amount_hint),
				text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_to_progress));
		assertFalse(shown(root, R.id.eth_swap_rate));
		assertFalse(shown(root, R.id.eth_swap_time_row));
		assertEquals(View.INVISIBLE, root.findViewById(R.id.eth_swap_to_value)
				.getVisibility());
		assertTrue(root.findViewById(R.id.eth_swap_review).isEnabled());

		type(root, "0.002");
		pass(700L);
		BigInteger more = new BigInteger("2000000000000000");
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				ThorSwapService.Preview.tooSmall(ThorAsset.ETH, TO_USDT, more,
						ThorAsset.ETH.to1e8(more), BigInteger.ZERO), 0)));
		assertEquals(View.VISIBLE, note.getVisibility());
		assertEquals("Amount too small", note.getText().toString());
		assertEquals(a.getString(R.string.eth_sw9_amount_too_small),
				note.getText().toString());
		assertFalse(note.isClickable());
		assertEquals(a.getString(R.string.eth_swf_amount_hint),
				text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_rate));
		f.dialog.dismiss();
	}

	@Test
	public void theFormReadsThePriceAgainOnlyWhileItIsInFront() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked, null);
		View root = f.screen.root;
		boolean[] front = {true};
		f.frontWhen(() -> front[0]);
		type(root, "0.1");
		pass(700L);
		assertEquals(1, asked.previews.size());
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				answer(ThorAsset.ETH, TO_USDT, "100000000000000000",
						"29800000000", 600L, "1000"), 0)));
		assertEquals(EthSwapScreens.ABOUT + "298",
				text(root, R.id.eth_swap_to_amount));
		pass(29_999L);
		assertEquals(1, asked.previews.size());
		pass(1L);
		assertEquals(2, asked.previews.size());
		assertEquals(asked.previews.get(0), asked.previews.get(1));
		assertEquals(EthSwapScreens.ABOUT + "298",
				text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_to_progress));
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				answer(ThorAsset.ETH, TO_USDT, "100000000000000000",
						"29700000000", 600L, "1000"), 0)));
		assertEquals(EthSwapScreens.ABOUT + "297",
				text(root, R.id.eth_swap_to_amount));

		front[0] = false;
		pass(30_000L);
		pass(300_000L);
		assertEquals(2, asked.previews.size());
		f.cameToFront();
		assertEquals(2, asked.previews.size());
		assertEquals(EthSwapScreens.ABOUT + "297",
				text(root, R.id.eth_swap_to_amount));

		front[0] = true;
		f.cameToFront();
		assertEquals(3, asked.previews.size());
		assertTrue(shown(root, R.id.eth_swap_to_progress));
		assertEquals(a.getString(R.string.eth_swf_amount_hint),
				text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_rate));
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				answer(ThorAsset.ETH, TO_USDT, "100000000000000000",
						"29600000000", 600L, "1000"), 0)));
		assertEquals(EthSwapScreens.ABOUT + "296",
				text(root, R.id.eth_swap_to_amount));

		f.dialog.dismiss();
		idle();
		pass(60_000L);
		assertEquals(3, asked.previews.size());
		f.forget();
		pass(60_000L);
		assertEquals(3, asked.previews.size());
	}

	@Test
	public void theReviewButtonNamesWhatIsMissing() throws Exception {
		FragmentActivity a = host();
		String ready = a.getString(R.string.eth_swf_review);
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked,
				balances("1000000000000000000", "5000000"));
		View root = f.screen.root;
		TextView review = root.findViewById(R.id.eth_swap_review);
		assertEquals("Enter an amount", review.getText().toString());
		assertFalse(review.isEnabled());
		type(root, "2");
		assertEquals("Not enough ETH", review.getText().toString());
		assertFalse(review.isEnabled());
		type(root, "1");
		assertEquals(ready, review.getText().toString());
		assertTrue(review.isEnabled());
		type(root, "1.000000000000000001");
		assertEquals("Not enough ETH", review.getText().toString());
		type(root, "0.5");
		assertEquals(ready, review.getText().toString());

		f.payer.select(ThorAsset.USDT);
		type(root, "5.000001");
		assertEquals(a.getString(R.string.eth_sw9_not_enough, "USDT"),
				review.getText().toString());
		type(root, "5");
		assertEquals(ThorAsset.BTC, f.receiver.asset().own);
		assertEquals("Choose a recipient", review.getText().toString());
		f.payer.select(ThorAsset.DAI);
		f.receiver.select(TO_USDT);
		assertEquals("Enter an amount", review.getText().toString());
		type(root, "5");
		assertEquals(ready, review.getText().toString());
		assertTrue(review.isEnabled());
		f.payer.select(ThorAsset.ETH);
		type(root, "0.5");

		f.receiver.select(SwapAsset.of(ThorAsset.BTC));
		assertEquals("Choose a recipient", review.getText().toString());
		assertFalse(review.isEnabled());
		root.findViewById(R.id.eth_swap_recipient).performClick();
		idle();
		AlertDialog wallets = (AlertDialog) ShadowDialog.getLatestDialog();
		assertEquals("Coins", wallets.getListView().getAdapter().getItem(0)
				.toString());
		wallets.getListView().performItemClick(null, 0, 0L);
		idle();
		assertEquals(ready, review.getText().toString());
		assertTrue(review.isEnabled());

		f.receiver.toAnotherAddress();
		assertEquals("Enter the address", review.getText().toString());
		assertFalse(review.isEnabled());
		((EditText) root.findViewById(R.id.eth_swap_address)).setText(
				SwapAddressKit.sample(SwapChain.BTC));
		assertEquals(ready, review.getText().toString());
		assertTrue(review.isEnabled());
		type(root, "");
		assertEquals("Enter an amount", review.getText().toString());
		assertFalse(review.isEnabled());
		review.performClick();
		idle();
		assertTrue(asked.requests.isEmpty());
		f.dialog.dismiss();

		EthSwapScreens.Form unknown = form(a, new AskedEthereum(), null);
		type(unknown.screen.root, "5000");
		assertEquals(ready, text(unknown.screen.root, R.id.eth_swap_review));
		assertTrue(unknown.review.isEnabled());
		unknown.dialog.dismiss();

		AskedBitcoin bitcoin = new AskedBitcoin();
		EthSwapScreens.Form b = bitcoinForm(a, bitcoin, 100_000L);
		View broot = b.screen.root;
		assertEquals("Enter an amount", text(broot, R.id.eth_swap_review));
		type(broot, "0.01");
		assertEquals("Not enough BTC", text(broot, R.id.eth_swap_review));
		assertFalse(b.review.isEnabled());
		type(broot, "0.001");
		assertEquals("Choose a recipient", text(broot, R.id.eth_swap_review));
		b.receiver.toAnotherAddress();
		assertEquals("Enter the address", text(broot, R.id.eth_swap_review));
		((EditText) broot.findViewById(R.id.eth_swap_address)).setText(
				EthAddress.parse(SwapAddressKit.sample(SwapChain.ETH))
						.toChecksumString());
		assertEquals(ready, text(broot, R.id.eth_swap_review));
		assertTrue(b.review.isEnabled());
		assertEquals(0, bitcoin.quotes);
		b.dialog.dismiss();
	}

	@Test
	public void theRulesForTheButtonAndTheLinesUnderTheCards() {
		FragmentActivity a = host();
		BigInteger one = BigInteger.ONE;
		BigInteger two = BigInteger.valueOf(2L);
		assertEquals(EthSwapScreens.Missing.AMOUNT, EthSwapScreens.missing(
				false, null, two, false, true));
		assertEquals(EthSwapScreens.Missing.AMOUNT, EthSwapScreens.missing(
				false, two, one, true, false));
		assertEquals(EthSwapScreens.Missing.FUNDS, EthSwapScreens.missing(
				true, two, one, false, true));
		assertEquals(EthSwapScreens.Missing.FUNDS, EthSwapScreens.missing(
				true, two, one, true, false));
		assertEquals(EthSwapScreens.Missing.NOTHING, EthSwapScreens.missing(
				true, two, two, false, true));
		assertEquals(EthSwapScreens.Missing.NOTHING, EthSwapScreens.missing(
				true, two, null, false, true));
		assertEquals(EthSwapScreens.Missing.NOTHING, EthSwapScreens.missing(
				true, null, one, true, true));
		assertEquals(EthSwapScreens.Missing.RECIPIENT, EthSwapScreens.missing(
				true, one, two, false, false));
		assertEquals(EthSwapScreens.Missing.ADDRESS, EthSwapScreens.missing(
				true, one, two, true, false));

		assertEquals("Enter an amount", EthSwapScreens.reviewLabel(a,
				EthSwapScreens.Missing.AMOUNT, "ETH"));
		assertEquals("Not enough DAI", EthSwapScreens.reviewLabel(a,
				EthSwapScreens.Missing.FUNDS, "DAI"));
		assertEquals("Choose a recipient", EthSwapScreens.reviewLabel(a,
				EthSwapScreens.Missing.RECIPIENT, "ETH"));
		assertEquals("Enter the address", EthSwapScreens.reviewLabel(a,
				EthSwapScreens.Missing.ADDRESS, "ETH"));
		assertEquals("Review swap", EthSwapScreens.reviewLabel(a,
				EthSwapScreens.Missing.NOTHING, "ETH"));

		assertNull(EthSwapScreens.timeText(a, 0L));
		assertNull(EthSwapScreens.timeText(a, -3L));
		assertEquals("Under a minute", EthSwapScreens.timeText(a, 59L));
		assertEquals("About 1 min", EthSwapScreens.timeText(a, 60L));
		assertEquals("About 11 min", EthSwapScreens.timeText(a, 630L));

		assertEquals("0.5", EthSwapScreens.plain("0.5 ETH", "ETH"));
		assertEquals("0.5 ETH", EthSwapScreens.plain("0.5 ETH", "TH"));
		assertEquals("12", EthSwapScreens.plain("12", "ETH"));

		String line = FiatText.about(new BigDecimal("12.3456"),
				"EUR");
		assertTrue(line, line.startsWith(EthSwapScreens.ABOUT));
		assertTrue(line, line.contains("12.34"));
		assertFalse(line.contains("12.345"));
		assertTrue(line, line.endsWith(" EUR"));
		assertEquals("\u2248 1,234,567.89 USD", FiatText.about(
				new BigDecimal("1234567.899"), "USD"));

		ThorSwapService.Preview toToken = answer(ThorAsset.ETH, TO_USDT,
				"200000000000000000", "59700000000", 0L, "0");
		assertNull(EthSwapScreens.receiveFiat(toToken, null));
		assertEquals(FiatText.about(new BigDecimal("597"), "USD"),
				EthSwapScreens.receiveFiat(toToken, prices("3000", "1")));
		ThorSwapService.Preview toOther = answer(ThorAsset.ETH,
				SwapAsset.parse("DOGE.DOGE"), "200000000000000000",
				"59850000000", 0L, "0");
		assertEquals(FiatText.about(new BigDecimal("598.5"), "USD"),
				EthSwapScreens.receiveFiat(toOther, prices("3000", "1")));
		assertNull(EthSwapScreens.receiveFiat(toOther, prices("0", "1")));

		assertEquals(1f, EthSwapScreens.Fit.scale(100f, 200f), 0f);
		assertEquals(1f, EthSwapScreens.Fit.scale(200f, 200f), 0f);
		assertEquals(0.8f, EthSwapScreens.Fit.scale(250f, 200f), 0.0001f);
		assertEquals(EthSwapScreens.Fit.SMALLEST,
				EthSwapScreens.Fit.scale(1000f, 200f), 0f);
		assertEquals(1f, EthSwapScreens.Fit.scale(0f, 200f), 0f);
		assertEquals(1f, EthSwapScreens.Fit.scale(250f, 0f), 0f);
	}

	@Test
	public void theClockInTheTopBarOpensTheHistory() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked, null);
		View clock = f.screen.root.findViewById(R.id.eth_swap_history);
		assertEquals(a.getString(R.string.eth_sw9_history),
				clock.getContentDescription().toString());
		clock.performClick();
		clock.performClick();
		assertEquals(2, asked.history);
		assertTrue(f.dialog.isShowing());
		f.dialog.dismiss();

		AskedBitcoin bitcoin = new AskedBitcoin();
		EthSwapScreens.Form b = bitcoinForm(a, bitcoin, 1L);
		b.screen.root.findViewById(R.id.eth_swap_history).performClick();
		assertEquals(1, bitcoin.history);
		type(b.screen.root, "0.5");
		pass(700L);
		assertEquals(Collections.singletonList("BTC|50000000|"
				+ ThorAsset.ETH.pool()), bitcoin.previews);
		b.dialog.dismiss();
	}

	@Test
	public void thePickerIsAFullScreenGroupedByNetworkAndSaysWhenTheListIsMissing() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked, null);
		View root = f.screen.root;
		root.findViewById(R.id.eth_swap_to_asset).performClick();
		idle();
		assertEquals(1, asked.tracked.size());
		Dialog picker = asked.tracked.get(0);
		assertTrue(picker.isShowing());
		assertTrue(SecureDialogs.isProtected(picker.getWindow()));
		assertEquals(a.getString(R.string.eth_swap_choose_asset),
				((TextView) picker.findViewById(R.id.eth_swap_picker_title))
						.getText().toString());
		assertEquals(View.VISIBLE, picker.findViewById(
				R.id.eth_swap_til_filter).getVisibility());
		TextView status = picker.findViewById(R.id.eth_swap_picker_status);
		assertEquals(View.VISIBLE, status.getVisibility());
		assertEquals(a.getString(R.string.eth_swap_assets_loading),
				status.getText().toString());
		ViewGroup rows = picker.findViewById(R.id.eth_swap_asset_list);
		assertEquals(Arrays.asList("Bitcoin", "BTC", "Ethereum", "DAI",
				"USDT", "USDC"), outline(rows));
		View usdcRow = rows.getChildAt(5);
		assertEquals("USDC", text(usdcRow, R.id.eth_swap_asset_badge));
		assertEquals("Ethereum  ERC-20",
				text(usdcRow, R.id.eth_swap_asset_tags));
		assertEquals("USDC on Ethereum, ERC-20",
				usdcRow.getContentDescription().toString());

		f.offered(null);
		assertEquals(View.VISIBLE, status.getVisibility());
		assertEquals(a.getString(R.string.eth_sw9_assets_failed),
				status.getText().toString());
		assertEquals(6, rows.getChildCount());

		f.offered(wideList());
		assertEquals(View.GONE, status.getVisibility());
		assertEquals(Arrays.asList("Bitcoin", "BTC", "Ethereum", "DAI",
				"USDT", "Avalanche", "AVAX", "Dogecoin", "DOGE", "Litecoin",
				"LTC", SwapChain.THOR.display, "RUNE"), outline(rows));
		View heading = rows.getChildAt(0);
		assertFalse(heading.isClickable());
		float density = a.getResources().getDisplayMetrics().density;
		for (int i = 0; i < rows.getChildCount(); i++) {
			View row = rows.getChildAt(i);
			if (row.findViewById(R.id.eth_swap_asset_name) == null) continue;
			assertTrue(row.isClickable());
			assertNotNull(row.getContentDescription());
			assertTrue(row.getMinimumHeight() >= (int) (48 * density));
		}

		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("coin");
		assertEquals(Arrays.asList("Bitcoin", "BTC", "Dogecoin", "DOGE",
				"Litecoin", "LTC"), outline(rows));
		assertEquals(View.GONE, picker.findViewById(
				R.id.eth_swap_filter_empty).getVisibility());
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText(
				"erc-20");
		assertEquals(Arrays.asList("Ethereum", "DAI", "USDT"), outline(rows));
		List<SwapAsset> withUsdc = new ArrayList<>(wideList());
		withUsdc.add(TO_USDC);
		withUsdc.add(SwapAsset.parse(
				"BASE.USDC-0X833589FCD6EDB6E08F4C7C32D4F71B54BDA02913"));
		f.offered(withUsdc);
		assertEquals(Arrays.asList("Ethereum", "DAI", "USDT", "USDC"),
				outline(rows));
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("usdc");
		assertEquals(Arrays.asList("Ethereum", "USDC", "Base", "USDC"),
				outline(rows));
		assertEquals(View.GONE, rows.getChildAt(1).findViewById(
				R.id.eth_swap_asset_id).getVisibility());
		assertEquals(View.VISIBLE, rows.getChildAt(3).findViewById(
				R.id.eth_swap_asset_id).getVisibility());
		assertEquals("0x8335\u20262913",
				text(rows.getChildAt(3), R.id.eth_swap_asset_id));
		idle();
		assertEquals(View.TEXT_DIRECTION_LTR, rows.getChildAt(3)
				.findViewById(R.id.eth_swap_asset_id).getTextDirection());
		assertEquals("USDC on Base",
				rows.getChildAt(3).getContentDescription().toString());
		EditText typed = picker.findViewById(R.id.eth_swap_filter);
		typed.setText("0x833589fcd6");
		assertEquals(Arrays.asList("Base", "USDC"), outline(rows));
		typed.setText("base.usdc-0x8335");
		assertEquals(Arrays.asList("Base", "USDC"), outline(rows));
		List<SwapAsset> alike = new ArrayList<>(withUsdc);
		alike.add(SwapAsset.parse(
				"ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB49"));
		alike.add(SwapAsset.parse(
				"ETH.USDC-0XA0B800000000000000000000000000000000EB48"));
		f.offered(alike);
		typed.setText("ethereum");
		assertEquals(Arrays.asList("Ethereum", "DAI", "USDT", "USDC",
				"USDC", "USDC"), outline(rows));
		assertEquals(View.GONE, rows.getChildAt(3).findViewById(
				R.id.eth_swap_asset_id).getVisibility());
		assertEquals("0xa0b800000000000000000000000000000000eb48",
				text(rows.getChildAt(4), R.id.eth_swap_asset_id));
		assertEquals("0xa0b8\u2026eb49",
				text(rows.getChildAt(5), R.id.eth_swap_asset_id));
		assertEquals("USDC on Ethereum, ERC-20",
				rows.getChildAt(5).getContentDescription().toString());
		typed.setText("0xa0b80000");
		assertEquals(Arrays.asList("Ethereum", "USDC"), outline(rows));
		assertEquals("0xa0b800000000000000000000000000000000eb48",
				text(rows.getChildAt(1), R.id.eth_swap_asset_id));
		List<SwapAsset> pair = new ArrayList<>(wideList());
		pair.add(SwapAsset.parse(
				"ETH.AAVE-0X7FC66500C84A76AD7E9C93437BFC5AC33E2DDAE9"));
		pair.add(SwapAsset.parse(
				"ETH.AAVE-0X7FC600000000000000000000000000000000DAE9"));
		f.offered(pair);
		typed.setText("0x7fc60000");
		assertEquals(Arrays.asList("Ethereum", "AAVE"), outline(rows));
		assertEquals("0x7fc600000000000000000000000000000000dae9",
				text(rows.getChildAt(1), R.id.eth_swap_asset_id));
		typed.setText("0x7fc66500");
		assertEquals(Arrays.asList("Ethereum", "AAVE"), outline(rows));
		assertEquals("0x7fc66500c84a76ad7e9c93437bfc5ac33e2ddae9",
				text(rows.getChildAt(1), R.id.eth_swap_asset_id));
		f.offered(wideList());
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("zzz");
		assertEquals(0, rows.getChildCount());
		assertEquals(View.VISIBLE, picker.findViewById(
				R.id.eth_swap_filter_empty).getVisibility());
		((EditText) picker.findViewById(R.id.eth_swap_filter)).setText("");
		View close = picker.findViewById(R.id.eth_swap_picker_close);
		assertNotNull(close.getContentDescription());
		close.performClick();
		idle();
		assertFalse(picker.isShowing());
		assertEquals(ThorAsset.USDT, f.receiver.asset().own);
		f.offered(wideList());
		f.dialog.dismiss();
	}

	private static List<String> outline(ViewGroup rows) {
		List<String> out = new ArrayList<>();
		for (int i = 0; i < rows.getChildCount(); i++) {
			View row = rows.getChildAt(i);
			TextView name = row.findViewById(R.id.eth_swap_asset_name);
			out.add(name != null ? name.getText().toString()
					: ((TextView) row).getText().toString());
		}
		return out;
	}

	private static int edge(View v, View root, boolean rightToLeft) {
		int[] at = new int[2];
		v.getLocationInWindow(at);
		int[] origin = new int[2];
		root.getLocationInWindow(origin);
		int left = at[0] - origin[0];
		return rightToLeft ? left + v.getWidth() : left;
	}

	private static void lay(View root) {
		root.measure(View.MeasureSpec.makeMeasureSpec(360,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				1400, View.MeasureSpec.EXACTLY));
		root.layout(0, 0, 360, 1400);
	}

	private static void valuesSitUnderTheirAmounts(boolean rightToLeft) {
		FragmentActivity a = host();
		assertEquals(rightToLeft, a.getResources().getConfiguration()
				.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked,
				balances("1000000000000000000", "5000000"));
		View root = f.screen.root;
		f.prices(prices("3000", "1"));
		f.values((asset, atomic) -> "about 1500.00 USD");
		type(root, "0.5");
		pass(700L);
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				answer(ThorAsset.ETH, TO_USDT, "500000000000000000",
						"149512345678", 600L, "1000"), 0)));
		lay(root);
		View payAmount = root.findViewById(R.id.eth_swap_amount);
		View payValue = root.findViewById(R.id.amt_other);
		View gotAmount = root.findViewById(R.id.eth_swap_to_amount);
		View gotValue = root.findViewById(R.id.eth_swap_to_value);
		View swap = root.findViewById(R.id.amt_switch);
		assertEquals(View.VISIBLE, swap.getVisibility());
		assertEquals(View.VISIBLE, payValue.getVisibility());
		assertEquals(View.VISIBLE, gotValue.getVisibility());
		View payLine = (View) payAmount.getParent();
		View gotLine = (View) gotAmount.getParent();
		View payValueLine = root.findViewById(R.id.amt_value_line);
		assertEquals(payValueLine, payValue.getParent());
		assertEquals(payValueLine, swap.getParent());
		assertEquals(root.findViewById(R.id.eth_swap_pay_card),
				((View) payValueLine.getParent()).getParent());
		int start = textStart(payAmount, root, rightToLeft);
		assertEquals(start, textStart(payValue, root, rightToLeft));
		assertEquals(start, textStart(gotAmount, root, rightToLeft));
		assertEquals(start, textStart(gotValue, root, rightToLeft));
		assertEquals(top(payLine, root) + payLine.getHeight(),
				top(payValueLine, root));
		assertEquals(top(gotLine, root) + gotLine.getHeight(),
				top(gotValue, root));
		assertEquals(payAmount.getHeight(), gotAmount.getHeight());
		assertEquals(payValueLine.getHeight(), gotValue.getHeight());
		assertEquals(top(payValue, root) + payValue.getBaseline()
				- top(payValueLine, root), gotValue.getBaseline());
		assertEquals(((TextView) payAmount).getTextSize(),
				((TextView) gotAmount).getTextSize(), 0f);
		assertEquals(((TextView) payValue).getTextSize(),
				((TextView) gotValue).getTextSize(), 0f);
		assertEquals(((TextView) payValue).getCurrentTextColor(),
				((TextView) gotValue).getCurrentTextColor());
		assertEquals(edge(payValueLine, root, !rightToLeft),
				edge(swap, root, !rightToLeft));
		assertEquals(rightToLeft, edge(swap, root, false)
				< edge(payValue, root, false));
		int[] before = {top(payValueLine, root), top(gotValue, root),
				top(root.findViewById(R.id.eth_swap_recipient), root),
				top(root.findViewById(R.id.amt_pct_25), root)};

		f.values(null);
		f.prices(null);
		lay(root);
		assertEquals(View.INVISIBLE, payValue.getVisibility());
		assertEquals(View.INVISIBLE, swap.getVisibility());
		assertEquals(View.INVISIBLE, gotValue.getVisibility());
		assertEquals(before[0], top(payValueLine, root));
		assertEquals(before[1], top(gotValue, root));
		assertEquals(before[2],
				top(root.findViewById(R.id.eth_swap_recipient), root));
		assertEquals(before[3], top(root.findViewById(R.id.amt_pct_25), root));
		assertEquals(payValueLine.getHeight(), gotValue.getHeight());
		f.dialog.dismiss();
	}

	private static int top(View v, View root) {
		int[] at = new int[2];
		v.getLocationInWindow(at);
		int[] origin = new int[2];
		root.getLocationInWindow(origin);
		return at[1] - origin[1];
	}

	private static int textStart(View v, View root, boolean rightToLeft) {
		int edge = edge(v, root, rightToLeft);
		return rightToLeft ? edge - v.getPaddingStart()
				: edge + v.getPaddingStart();
	}

	@Test
	public void theFlipButtonExchangesTheAssetsOfThisWalletAndStartsOver() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked,
				balances("1000000000000000000", "5000000"));
		View root = f.screen.root;
		String hint = a.getString(R.string.eth_swf_amount_hint);
		View flip = root.findViewById(R.id.eth_swap_flip);
		View arrow = root.findViewById(R.id.eth_swap_direction);
		assertTrue(f.canFlip());
		assertEquals(View.VISIBLE, flip.getVisibility());
		assertEquals(View.INVISIBLE, arrow.getVisibility());
		assertEquals(a.getString(R.string.eth_sw9_flip),
				flip.getContentDescription().toString());
		assertTrue(flip.getWidth() >= 48);
		assertTrue(flip.getHeight() >= 48);
		View pay = root.findViewById(R.id.eth_swap_pay_card);
		assertEquals(pay.getBottom() + 8,
				(flip.getTop() + flip.getBottom()) / 2);
		assertEquals(pay.getBottom() - 16, flip.getTop());
		assertEquals(root.findViewById(R.id.eth_swap_receive_card).getTop()
				+ 16, flip.getBottom());
		assertEquals((pay.getLeft() + pay.getRight()) / 2,
				(flip.getLeft() + flip.getRight()) / 2);

		f.receiver.toAnotherAddress();
		((EditText) root.findViewById(R.id.eth_swap_address)).setText(
				"0x2222222222222222222222222222222222222222");
		assertTrue(f.receiver.outside());
		assertTrue(f.canFlip());
		type(root, "0.1");
		pass(700L);
		assertEquals(1, asked.previews.size());
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				answer(ThorAsset.ETH, TO_USDT, "100000000000000000",
						"29900000000", 630L, "1000"), 0)));
		assertEquals(EthSwapPreviewer.State.READY, f.previewState());

		flip.performClick();
		idle();
		assertEquals(ThorAsset.USDT, f.payer.asset());
		assertEquals(SwapAsset.of(ThorAsset.ETH), f.receiver.asset());
		assertEquals("", f.payer.entered());
		assertFalse(f.receiver.outside());
		assertTrue(f.receiver.recipientSet());
		assertFalse(shown(root, R.id.eth_swap_outside_box));
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Own"),
				text(root, R.id.eth_swap_recipient));
		assertEquals(EthSwapPreviewer.State.IDLE, f.previewState());
		assertEquals(hint, text(root, R.id.eth_swap_to_amount));
		assertFalse(shown(root, R.id.eth_swap_rate));
		assertEquals(a.getString(R.string.eth_sw9_enter_amount),
				f.review.getText().toString());
		assertFalse(f.review.isEnabled());
		assertEquals("USDT", text(root, R.id.eth_swap_from_code));
		assertEquals("ETH", text(root, R.id.eth_swap_to_code));
		pass(60_000L);
		assertEquals(1, asked.previews.size());
		assertTrue(f.canFlip());
		assertEquals(View.VISIBLE, flip.getVisibility());

		type(root, "5");
		pass(700L);
		assertEquals(2, asked.previews.size());
		assertEquals("USDT|5000000|" + ThorAsset.ETH.pool(),
				asked.previews.get(1));
		assertTrue(f.review.isEnabled());
		f.review.performClick();
		idle();
		assertEquals(1, asked.requests.size());
		ThorSwapService.Request asks = asked.requests.get(0);
		assertEquals(ThorAsset.USDT, asks.from);
		assertEquals(SwapAsset.of(ThorAsset.ETH), asks.to);
		assertEquals(new BigInteger("5000000"), asks.amountNative);
		assertEquals("w1", asks.fromWalletId);
		assertEquals("w1", asks.toWalletId);
		assertFalse(asks.outside);

		flip.performClick();
		idle();
		assertEquals(ThorAsset.ETH, f.payer.asset());
		assertEquals(TO_USDT, f.receiver.asset());
		assertEquals("", f.payer.entered());
		assertEquals(EthSwapPreviewer.State.IDLE, f.previewState());
		f.dialog.dismiss();
	}

	private static EthSwapScreens.Form formShowing(FragmentActivity a,
			AskedEthereum host, List<WalletBalanceCache.Asset> shown,
			EthBalances balances) {
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				() -> Arrays.asList(
						new EthViewModel.WalletItem("w1", "Own", false, shown),
						new EthViewModel.WalletItem("w2", "Other", false,
								Arrays.asList(ETH, USDT))),
				() -> Collections.singletonList(
						new EthViewModel.WalletItem("b1", "Coins", false)),
				() -> {
				}, shown, balances, host);
		f.dialog.show();
		idle();
		return f;
	}

	@Test
	public void usdcIsOfferedToPayAndToReceiveWhereTheWalletShowsIt() {
		assertEquals(Arrays.asList(ThorAsset.ETH, ThorAsset.DAI,
				ThorAsset.USDT, ThorAsset.USDC), EthSwapScreens.payable(
				Arrays.asList(ETH, DAI, USDT, USDC)));
		assertEquals(Arrays.asList(ThorAsset.ETH, ThorAsset.USDC),
				EthSwapScreens.payable(Arrays.asList(USDC, ETH)));
		assertEquals(Arrays.asList(ThorAsset.ETH, ThorAsset.DAI,
				ThorAsset.USDT), EthSwapScreens.payable(
				Arrays.asList(ETH, DAI, USDT)));
		assertEquals(Collections.singletonList(ThorAsset.ETH),
				EthSwapScreens.payable(Collections.singletonList(ETH)));
		assertEquals(Collections.singletonList(ThorAsset.ETH),
				EthSwapScreens.payable(new ArrayList<>()));
		assertEquals(ThorAsset.USDT, EthSwapScreens.firstReceived(
				EthSwapScreens.payable(Arrays.asList(ETH, DAI, USDT, USDC))));
		assertEquals(ThorAsset.DAI, EthSwapScreens.firstReceived(
				EthSwapScreens.payable(Arrays.asList(ETH, DAI, USDC))));
		assertEquals(ThorAsset.USDC, EthSwapScreens.firstReceived(
				EthSwapScreens.payable(Arrays.asList(ETH, USDC))));
		assertEquals(ThorAsset.BTC, EthSwapScreens.firstReceived(
				EthSwapScreens.payable(Collections.singletonList(ETH))));

		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		Map<WalletBalanceCache.Asset, BigInteger> held =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		held.put(ETH, new BigInteger("1000000000000000000"));
		held.put(USDC, new BigInteger("40500000"));
		EthSwapScreens.Form f = formShowing(a, asked,
				Arrays.asList(ETH, USDC), new EthBalances(held,
						EnumSet.noneOf(WalletBalanceCache.Asset.class),
						BigInteger.TEN, 1L));
		View root = f.screen.root;
		assertEquals(Arrays.asList(ThorAsset.ETH, ThorAsset.USDC),
				f.payer.assets());
		assertEquals(TO_USDC, f.receiver.asset());
		assertEquals("USDC", text(root, R.id.eth_swap_to_badge));
		assertEquals("USDC", text(root, R.id.eth_swap_to_code));
		assertEquals("Ethereum  ERC-20", text(root, R.id.eth_swap_to_tags));
		assertFalse(shown(root, R.id.eth_swap_to_asset_id));
		assertEquals(a.getString(R.string.eth_swf_receive_asset_change,
				"USDC on Ethereum, ERC-20"),
				root.findViewById(R.id.eth_swap_to_asset)
						.getContentDescription().toString());
		assertTrue(f.receiver.recipientSet());
		assertEquals(a.getString(R.string.eth_swf_to_wallet, "Own"),
				text(root, R.id.eth_swap_recipient));

		root.findViewById(R.id.eth_swap_from_asset).performClick();
		idle();
		Dialog chooser = asked.tracked.get(asked.tracked.size() - 1);
		ViewGroup rows = chooser.findViewById(R.id.eth_swap_asset_list);
		assertEquals(Arrays.asList("Ethereum", "ETH", "USDC"), outline(rows));
		rows.getChildAt(2).performClick();
		idle();
		assertFalse(chooser.isShowing());
		assertEquals(ThorAsset.USDC, f.payer.asset());
		assertEquals("USDC", text(root, R.id.eth_swap_from_badge));
		assertEquals("USDC", text(root, R.id.eth_swap_from_code));
		assertEquals("Ethereum  ERC-20", text(root, R.id.eth_swap_from_tags));
		assertEquals(a.getString(R.string.eth_swf_pay_asset_change,
				"USDC on Ethereum, ERC-20"),
				root.findViewById(R.id.eth_swap_from_asset)
						.getContentDescription().toString());
		assertEquals(ThorAsset.BTC, f.receiver.asset().own);

		f.receiver.select(SwapAsset.of(ThorAsset.ETH));
		type(root, "40.5");
		pass(700L);
		assertEquals(1, asked.previews.size());
		assertEquals("USDC|40500000|" + ThorAsset.ETH.pool(),
				asked.previews.get(0));
		assertTrue(f.review.isEnabled());
		f.review.performClick();
		idle();
		assertEquals(1, asked.requests.size());
		ThorSwapService.Request asks = asked.requests.get(0);
		assertEquals(ThorAsset.USDC, asks.from);
		assertEquals(new BigInteger("40500000"), asks.amountNative);
		assertEquals(SwapAsset.of(ThorAsset.ETH), asks.to);
		assertEquals("w1", asks.toWalletId);
		type(root, "40.5000001");
		pass(700L);
		assertEquals(1, asked.previews.size());
		f.dialog.dismiss();

		EthSwapScreens.Form plain = formShowing(a, new AskedEthereum(),
				Arrays.asList(ETH, DAI, USDT), null);
		assertEquals(Arrays.asList(ThorAsset.ETH, ThorAsset.DAI,
				ThorAsset.USDT), plain.payer.assets());
		plain.receiver.select(TO_USDC);
		assertFalse(plain.receiver.recipientSet());
		assertFalse(plain.canFlip());
		plain.dialog.dismiss();

		EthSwapScreens.Form coins = EthSwapScreens.openBitcoinForm(a,
				"Savings", Arrays.asList(
						new VaultViewModel.SwapTarget("w1", "First", false,
								Arrays.asList(ETH, USDT)),
						new VaultViewModel.SwapTarget("w2", "Second", false,
								Arrays.asList(ETH, USDC))), 5_000_000L,
				new AskedBitcoin());
		coins.dialog.show();
		idle();
		List<String> forEther = recipientNames(coins.screen.root);
		assertTrue(forEther.toString(), forEther.contains("First"));
		assertTrue(forEther.toString(), forEther.contains("Second"));
		coins.receiver.select(TO_USDC);
		assertEquals("USDC", text(coins.screen.root, R.id.eth_swap_to_code));
		assertEquals("Ethereum  ERC-20",
				text(coins.screen.root, R.id.eth_swap_to_tags));
		List<String> forUsdc = recipientNames(coins.screen.root);
		assertFalse(forUsdc.toString(), forUsdc.contains("First"));
		assertTrue(forUsdc.toString(), forUsdc.contains("Second"));
		coins.receiver.select(TO_USDT);
		List<String> forUsdt = recipientNames(coins.screen.root);
		assertTrue(forUsdt.toString(), forUsdt.contains("First"));
		assertFalse(forUsdt.toString(), forUsdt.contains("Second"));
		coins.dialog.dismiss();
	}

	private static List<String> recipientNames(View root) {
		root.findViewById(R.id.eth_swap_recipient).performClick();
		idle();
		Dialog d = ShadowDialog.getLatestDialog();
		android.widget.ListAdapter list = ((AlertDialog) d).getListView()
				.getAdapter();
		List<String> out = new ArrayList<>();
		for (int i = 0; i < list.getCount(); i++) {
			out.add(list.getItem(i).toString());
		}
		d.dismiss();
		idle();
		return out;
	}

	@Test
	public void theFlipButtonExchangesUsdcWithAnotherAssetOfThisWallet() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = formShowing(a, asked,
				Arrays.asList(ETH, DAI, USDT, USDC), null);
		View flip = f.screen.root.findViewById(R.id.eth_swap_flip);
		f.receiver.select(TO_USDC);
		assertTrue(f.canFlip());
		assertEquals(View.VISIBLE, flip.getVisibility());
		flip.performClick();
		idle();
		assertEquals(ThorAsset.USDC, f.payer.asset());
		assertEquals(SwapAsset.of(ThorAsset.ETH), f.receiver.asset());
		assertEquals("USDC", text(f.screen.root, R.id.eth_swap_from_code));
		assertEquals("ETH", text(f.screen.root, R.id.eth_swap_to_code));
		assertFalse(f.receiver.outside());
		assertTrue(f.canFlip());
		f.receiver.select(TO_USDT);
		assertTrue(f.canFlip());
		flip.performClick();
		idle();
		assertEquals(ThorAsset.USDT, f.payer.asset());
		assertEquals(TO_USDC, f.receiver.asset());
		f.dialog.dismiss();

		EthSwapScreens.Form hidden = formShowing(a, new AskedEthereum(),
				Arrays.asList(ETH, DAI, USDT), null);
		hidden.receiver.select(TO_USDC);
		assertFalse(hidden.canFlip());
		assertEquals(View.GONE, hidden.screen.root.findViewById(
				R.id.eth_swap_flip).getVisibility());
		hidden.flip();
		assertEquals(ThorAsset.ETH, hidden.payer.asset());
		assertEquals(TO_USDC, hidden.receiver.asset());
		hidden.dialog.dismiss();
	}

	@Test
	public void theFlipButtonIsHiddenWhereThisWalletCannotPayTheOtherWay() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked, null);
		View root = f.screen.root;
		View flip = root.findViewById(R.id.eth_swap_flip);
		View arrow = root.findViewById(R.id.eth_swap_direction);
		assertEquals(View.VISIBLE, flip.getVisibility());
		for (SwapAsset other : new SwapAsset[] {SwapAsset.of(ThorAsset.BTC),
				SwapAsset.parse("DOGE.DOGE"), SwapAsset.rune()}) {
			f.receiver.select(other);
			assertFalse(other.pool(), f.canFlip());
			assertEquals(other.pool(), View.GONE, flip.getVisibility());
			assertEquals(other.pool(), View.VISIBLE, arrow.getVisibility());
			f.flip();
			assertEquals(ThorAsset.ETH, f.payer.asset());
			assertEquals(other, f.receiver.asset());
		}
		f.receiver.select(SwapAsset.of(ThorAsset.DAI));
		assertEquals(View.VISIBLE, flip.getVisibility());
		assertEquals(View.INVISIBLE, arrow.getVisibility());
		f.offered(Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.DAI), SwapAsset.of(ThorAsset.USDT)));
		assertEquals(SwapAsset.of(ThorAsset.DAI), f.receiver.asset());
		assertFalse(f.canFlip());
		assertEquals(View.GONE, flip.getVisibility());
		assertEquals(View.VISIBLE, arrow.getVisibility());
		f.offered(wideList());
		assertEquals(View.VISIBLE, flip.getVisibility());
		f.dialog.dismiss();

		EthSwapScreens.Form plain = EthSwapScreens.openForm(a, "w1",
				EthSwapPreviewScreenTest::wallets, Collections::emptyList,
				() -> {
				}, Collections.singletonList(ETH), null, new AskedEthereum());
		plain.dialog.show();
		idle();
		View plainFlip = plain.screen.root.findViewById(R.id.eth_swap_flip);
		assertEquals(View.GONE, plainFlip.getVisibility());
		plain.receiver.select(TO_USDT);
		assertFalse(plain.canFlip());
		assertEquals(View.GONE, plainFlip.getVisibility());
		plain.dialog.dismiss();

		EthSwapScreens.Form coins = bitcoinForm(a, new AskedBitcoin(),
				5_000_000L);
		View coinsFlip = coins.screen.root.findViewById(R.id.eth_swap_flip);
		assertEquals(SwapAsset.of(ThorAsset.ETH), coins.receiver.asset());
		assertFalse(coins.canFlip());
		assertEquals(View.GONE, coinsFlip.getVisibility());
		assertEquals(View.VISIBLE, coins.screen.root.findViewById(
				R.id.eth_swap_direction).getVisibility());
		coins.receiver.select(TO_USDT);
		assertEquals(View.GONE, coinsFlip.getVisibility());
		coins.flip();
		assertEquals(ThorAsset.BTC, coins.payer.asset());
		assertEquals(TO_USDT, coins.receiver.asset());
		coins.dialog.dismiss();
	}

	@Test
	public void aNewPriceUnderACurrencyAmountAsksAgainAndReadsTheButtonAgain() {
		FragmentActivity a = host();
		String ready = a.getString(R.string.eth_swf_review);
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked,
				balances("1000000000000000000", "5000000"));
		View root = f.screen.root;
		f.prices(prices("4000", "1"));
		root.findViewById(R.id.amt_switch).performClick();
		assertTrue(f.payer.fiatTyped());
		type(root, "2000");
		assertEquals(new BigInteger("500000000000000000"), f.payer.amount());
		assertEquals(ready, f.review.getText().toString());
		assertTrue(f.review.isEnabled());
		pass(700L);
		assertEquals(Collections.singletonList("ETH|500000000000000000|"
				+ ThorAsset.USDT.pool()), asked.previews);

		f.prices(prices("1000", "1"));
		assertEquals("2000", f.payer.entered());
		assertTrue(f.payer.fiatTyped());
		assertEquals(new BigInteger("2000000000000000000"), f.payer.amount());
		assertEquals("Not enough ETH", f.review.getText().toString());
		assertFalse(f.review.isEnabled());
		pass(700L);
		assertEquals(Arrays.asList("ETH|500000000000000000|"
				+ ThorAsset.USDT.pool(), "ETH|2000000000000000000|"
				+ ThorAsset.USDT.pool()), asked.previews);

		f.prices(prices("1000", "1"));
		pass(700L);
		assertEquals(2, asked.previews.size());

		f.prices(prices("8000", "1"));
		assertEquals(new BigInteger("250000000000000000"), f.payer.amount());
		assertEquals(ready, f.review.getText().toString());
		assertTrue(f.review.isEnabled());
		pass(700L);
		assertEquals("ETH|250000000000000000|" + ThorAsset.USDT.pool(),
				asked.previews.get(2));

		f.prices(null);
		assertFalse(f.payer.fiatTyped());
		assertEquals("", f.payer.entered());
		assertEquals("Enter an amount", f.review.getText().toString());
		assertFalse(f.review.isEnabled());
		pass(60_000L);
		assertEquals(3, asked.previews.size());
		f.dialog.dismiss();
	}

	@Test
	public void fundsThatArriveWhileTheFormIsOpenAreCounted() {
		FragmentActivity a = host();
		String ready = a.getString(R.string.eth_swf_review);
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked,
				balances("1000000000000000000", "5000000"));
		View root = f.screen.root;
		type(root, "2");
		assertEquals("Not enough ETH", f.review.getText().toString());
		assertFalse(f.review.isEnabled());
		assertEquals(a.getString(R.string.eth_send_available,
				EthSwapScreens.amount(ThorAsset.ETH,
						new BigInteger("1000000000000000000"))),
				text(root, R.id.amt_available));

		f.balances(EthSwapScreens.held(
				balances("3000000000000000000", "5000000")));
		assertEquals("2", f.payer.entered());
		assertEquals(ready, f.review.getText().toString());
		assertTrue(f.review.isEnabled());
		assertEquals(a.getString(R.string.eth_send_available,
				EthSwapScreens.amount(ThorAsset.ETH,
						new BigInteger("3000000000000000000"))),
				text(root, R.id.amt_available));

		f.balances(EthSwapScreens.held(
				balances("1500000000000000000", "5000000")));
		assertEquals("Not enough ETH", f.review.getText().toString());
		assertFalse(f.review.isEnabled());

		f.balances(EthSwapScreens.held(null));
		assertEquals(ready, f.review.getText().toString());
		assertEquals(a.getString(R.string.eth_amount_unknown, "ETH"),
				text(root, R.id.amt_available));
		f.dialog.dismiss();

		AskedBitcoin bitcoin = new AskedBitcoin();
		EthSwapScreens.Form b = bitcoinForm(a, bitcoin, 100_000L);
		View broot = b.screen.root;
		type(broot, "0.01");
		assertEquals("Not enough BTC", text(broot, R.id.eth_swap_review));
		assertFalse(b.review.isEnabled());
		b.balances(EthSwapScreens.heldSat(1_000_000L));
		assertEquals("Choose a recipient", text(broot, R.id.eth_swap_review));
		b.balances(EthSwapScreens.heldSat(999_999L));
		assertEquals("Not enough BTC", text(broot, R.id.eth_swap_review));
		b.balances(EthSwapScreens.heldSat(null));
		assertEquals("Choose a recipient", text(broot, R.id.eth_swap_review));
		assertEquals(a.getString(R.string.eth_amount_unknown, "BTC"),
				text(broot, R.id.amt_available));
		b.dialog.dismiss();
	}

	@Test
	public void anotherPayAssetStartsWithAnEmptyAmount() {
		FragmentActivity a = host();
		AskedEthereum asked = new AskedEthereum();
		EthSwapScreens.Form f = form(a, asked,
				balances("9000000000000000000", "9000000000"));
		View root = f.screen.root;
		f.receiver.select(SwapAsset.of(ThorAsset.DAI));
		f.prices(prices("3000", "1"));
		type(root, "2");
		assertEquals(new BigInteger("2000000000000000000"), f.payer.amount());
		pass(700L);
		assertEquals(1, asked.previews.size());

		f.payer.select(ThorAsset.USDT);
		assertEquals(ThorAsset.USDT, f.payer.asset());
		assertEquals("", f.payer.entered());
		assertNull(f.payer.amount());
		assertFalse(f.payer.fiatTyped());
		assertEquals("Enter an amount", f.review.getText().toString());
		assertEquals(EthSwapPreviewer.State.IDLE, f.previewState());
		pass(60_000L);
		assertEquals(1, asked.previews.size());

		root.findViewById(R.id.amt_switch).performClick();
		assertTrue(f.payer.fiatTyped());
		type(root, "2");
		assertEquals(new BigInteger("2000000"), f.payer.amount());

		f.payer.select(ThorAsset.ETH);
		assertEquals("", f.payer.entered());
		assertNull(f.payer.amount());
		assertTrue(f.payer.fiatTyped());
		assertEquals("USD", text(root, R.id.eth_swap_amount_unit));
		type(root, "3000");
		assertEquals(new BigInteger("1000000000000000000"), f.payer.amount());

		f.payer.select(ThorAsset.ETH);
		assertEquals("3000", f.payer.entered());
		assertTrue(f.payer.fiatTyped());
		assertEquals(new BigInteger("1000000000000000000"), f.payer.amount());

		f.payer.select(ThorAsset.DAI);
		assertEquals("", f.payer.entered());
		assertFalse(f.payer.fiatTyped());
		assertFalse(shown(root, R.id.eth_swap_amount_unit));
		type(root, "2");
		assertEquals(new BigInteger("2000000000000000000"), f.payer.amount());
		f.dialog.dismiss();
	}

	@Test
	public void theBitcoinFormTakesOnlyAPriceItIsGiven() {
		assertNull(EthSwapScreens.bitcoinPrices(null, "USD"));
		BtcPrice.Rates rates = BtcPrice.Rates.fromJson(
				"{\"EUR\":50000,\"USD\":60000}");
		assertNull(EthSwapScreens.bitcoinPrices(rates, "GBP"));
		EthSwapScreens.Prices p = EthSwapScreens.bitcoinPrices(rates, "USD");
		assertNotNull(p);
		assertEquals("USD", p.currency());
		assertEquals(0, new BigDecimal("60000").compareTo(
				p.price(ThorAsset.BTC)));
		assertNull(p.price(ThorAsset.ETH));
		assertNull(p.price(ThorAsset.USDT));

		FragmentActivity a = host();
		AskedBitcoin bitcoin = new AskedBitcoin();
		EthSwapScreens.Form b = bitcoinForm(a, bitcoin, 100_000_000L);
		View broot = b.screen.root;
		BtcPrice.Rates[] fresh = {rates};
		b.values((asset, sat) -> EthSwapScreens.value(fresh[0], "USD", sat));
		b.prices(EthSwapScreens.bitcoinPrices(fresh[0], "USD"));
		assertEquals(View.VISIBLE,
				broot.findViewById(R.id.amt_switch).getVisibility());
		broot.findViewById(R.id.amt_switch).performClick();
		assertTrue(b.payer.fiatTyped());
		type(broot, "6000");
		assertEquals(new BigInteger("10000000"), b.payer.amount());

		fresh[0] = null;
		b.prices(EthSwapScreens.bitcoinPrices(fresh[0], "USD"));
		assertFalse(b.payer.fiatTyped());
		assertEquals("", b.payer.entered());
		assertNull(b.payer.amount());
		assertFalse(b.review.isEnabled());
		assertFalse(broot.findViewById(R.id.amt_switch).getVisibility()
				== View.VISIBLE);
		type(broot, "0.1");
		assertFalse(broot.findViewById(R.id.amt_other).getVisibility()
				== View.VISIBLE && !text(broot, R.id.amt_other).isEmpty());
		b.dialog.dismiss();
	}

	@Test
	public void theValueSitsDirectlyUnderTheAmountOnTheSameEdgeInBothCards() {
		valuesSitUnderTheirAmounts(false);
	}

	@Test
	@Config(sdk = 29, qualifiers = "ar")
	public void theValueSitsUnderTheAmountRightToLeft() {
		valuesSitUnderTheirAmounts(true);
	}
}
