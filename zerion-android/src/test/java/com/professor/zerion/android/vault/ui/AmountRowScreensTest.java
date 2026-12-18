package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTx;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.xmr.XmrPrice;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class AmountRowScreensTest {

	private static final WalletBalanceCache.Asset ETH =
			WalletBalanceCache.Asset.ETH;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;
	private static final EthAddress OWN =
			EthAddress.parse("0x9858EfFD232B4033E47d90003D41EC34EcaEda94");
	private static final EthAddress DEST =
			EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static View inflate(FragmentActivity a, int layout) {
		return LayoutInflater.from(a).inflate(layout, null, false);
	}

	private static EthBalances balances(String eth, String dai, String usdt) {
		Map<WalletBalanceCache.Asset, BigInteger> held =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		held.put(ETH, new BigInteger(eth));
		held.put(DAI, new BigInteger(dai));
		held.put(USDT, new BigInteger(usdt));
		return new EthBalances(held,
				EnumSet.noneOf(WalletBalanceCache.Asset.class),
				BigInteger.TEN, 1L);
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static void type(View root, int id, String text) {
		((EditText) root.findViewById(id)).setText(text);
	}

	private static boolean shown(View root, int id) {
		return root.findViewById(id).getVisibility() == View.VISIBLE;
	}

	private static void click(View root, int id) {
		root.findViewById(id).performClick();
	}

	private static final class Asks implements EthSendAmount.MaxAsk {
		final List<String> asked = new ArrayList<>();

		@Override
		public long ask(String destination, boolean fast) {
			asked.add(destination + "|" + fast);
			return asked.size();
		}
	}

	private static EthSendPlan plan(BigInteger amount) throws Exception {
		BigInteger gwei = EthSendPlan.GWEI;
		EthTx tx = EthTx.mainnet(BigInteger.valueOf(3), gwei,
				gwei.multiply(BigInteger.valueOf(30)), EthSendPlan.GAS_PLAIN,
				DEST, amount, new byte[0]);
		return EthSendPlan.create("w", OWN, EthSendPlan.Purpose.ETH_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.ETH_TRANSFER, tx, null, DEST, amount,
						false)), null, null, null,
				EnumSet.noneOf(EthSendPlan.Warning.class), gwei);
	}

	@Test
	public void theSwitchAndFiatLineHideWhenTheFiatValueIsOffOrUnpriced() {
		FragmentActivity a = host();
		View form = inflate(a, R.layout.eth_send_form);
		EthSendAmount eth = new EthSendAmount(form, new Asks(), () -> "",
				() -> false);
		eth.fiat(new EthViewModel.Fiat(false, "EUR", null));
		assertFalse(shown(form, R.id.amt_switch));
		assertEquals("", text(form, R.id.amt_other));
		eth.fiat(new EthViewModel.Fiat(true, "EUR", null));
		assertFalse(shown(form, R.id.amt_switch));
		eth.fiat(new EthViewModel.Fiat(true, "EUR",
				EthPrice.Rates.parse("ETH:USD:2000")));
		assertFalse(shown(form, R.id.amt_switch));
		eth.fiat(new EthViewModel.Fiat(true, "EUR",
				EthPrice.Rates.parse("ETH:EUR:2000")));
		assertTrue(shown(form, R.id.amt_switch));
		assertEquals(a.getString(R.string.amt_switch, "ETH", "EUR"),
				form.findViewById(R.id.amt_switch).getContentDescription()
						.toString());
		assertTrue(text(form, R.id.amt_other).contains("0.00"));
		assertTrue(text(form, R.id.amt_other).contains("EUR"));
		eth.asset(USDT);
		assertFalse(shown(form, R.id.amt_switch));

		View btcForm = inflate(a, R.layout.uw_btc_send_form);
		BtcPrice.Rates[] rates = {null};
		BtcSendAmount btc = new BtcSendAmount(btcForm, bitcoin(rates, "EUR",
				150_000L));
		btc.refresh();
		assertFalse(shown(btcForm, R.id.amt_switch));
		rates[0] = BtcPrice.Rates.fromJson("{\"EUR\":50000,\"USD\":60000}");
		btc.refresh();
		assertTrue(shown(btcForm, R.id.amt_switch));
		assertEquals(a.getString(R.string.amt_switch, "BTC", "EUR"),
				btcForm.findViewById(R.id.amt_switch).getContentDescription()
						.toString());

		View xmrForm = inflate(a, R.layout.dialog_xmr_send);
		Monero m = new Monero();
		XmrSendAmount xmr = new XmrSendAmount(xmrForm, m);
		xmr.start(null, false);
		assertFalse(shown(xmrForm, R.id.amt_switch));
		assertEquals("", text(xmrForm, R.id.amt_other));
		m.rates = new XmrPrice.Rates(150.0, 140.0);
		xmr.refresh();
		assertTrue(shown(xmrForm, R.id.amt_switch));
		assertEquals(a.getString(R.string.amt_switch, "XMR", "EUR"),
				xmrForm.findViewById(R.id.amt_switch).getContentDescription()
						.toString());
	}

	@Test
	public void aTypedFiatAmountIsSentAsTheCoinAmountTheReviewShows()
			throws Exception {
		FragmentActivity a = host();
		View form = inflate(a, R.layout.eth_send_form);
		EthSendAmount eth = new EthSendAmount(form, new Asks(), () -> "",
				() -> false);
		eth.fiat(new EthViewModel.Fiat(true, "USD",
				EthPrice.Rates.parse("ETH:USD:2000")));
		click(form, R.id.amt_switch);
		assertTrue(eth.fiatTyped());
		assertEquals("USD", ((TextInputLayout) form.findViewById(
				R.id.eth_til_amount)).getSuffixText().toString());
		type(form, R.id.eth_send_amount, "100");
		BigInteger sent = eth.amount();
		assertEquals(new BigInteger("50000000000000000"), sent);
		assertEquals("≈ " + EthText.amount(ETH, sent),
				text(form, R.id.amt_other));
		assertEquals("$100.00 USD", eth.typedFiat());

		EthSendReviewDialog review = EthSendReviewDialog.open(a, plan(sent),
				"Main", false, false, null, eth.typedFiat(), () -> null,
				new EthSendReviewDialog.Host() {
					@Override
					public void authorize(char[] credential,
							char[] walletPassword) {
					}

					@Override
					public void cancelled() {
					}
				});
		review.dialog.show();
		idle();
		assertEquals(EthText.amount(ETH, sent), ((TextView) review.dialog
				.findViewById(R.id.eth_review_amount)).getText().toString());
		TextView about = review.dialog.findViewById(
				R.id.eth_review_amount_about);
		assertEquals(View.VISIBLE, about.getVisibility());
		assertEquals(a.getString(R.string.amt_review_about, "$100.00 USD"),
				about.getText().toString());

		eth.fiat(new EthViewModel.Fiat(true, "USD",
				EthPrice.Rates.parse("ETH:USD:4000")));
		assertEquals(new BigInteger("25000000000000000"), eth.amount());
		assertEquals("≈ " + EthText.amount(ETH, eth.amount()),
				text(form, R.id.amt_other));
		assertEquals(EthText.amount(ETH, sent), ((TextView) review.dialog
				.findViewById(R.id.eth_review_amount)).getText().toString());
		review.dialog.dismiss();
		idle();

		eth.fiat(new EthViewModel.Fiat(false, "USD", null));
		assertFalse(eth.fiatTyped());
		assertEquals("", text(form, R.id.eth_send_amount));
		assertNull(eth.amount());

		EthSendReviewDialog plain = EthSendReviewDialog.open(a, plan(sent),
				"Main", false, false, null, () -> null,
				new EthSendReviewDialog.Host() {
					@Override
					public void authorize(char[] credential,
							char[] walletPassword) {
					}

					@Override
					public void cancelled() {
					}
				});
		plain.dialog.show();
		idle();
		assertEquals(View.GONE, plain.dialog.findViewById(
				R.id.eth_review_amount_about).getVisibility());
		plain.dialog.dismiss();
		idle();
	}

	@Test
	public void tokenMaxIsTheFullBalanceAndEthMaxWaitsForTheFeeEstimate() {
		FragmentActivity a = host();
		View form = inflate(a, R.layout.eth_send_form);
		Asks asks = new Asks();
		boolean[] fast = {false};
		String[] to = {""};
		EthSendAmount eth = new EthSendAmount(form, asks, () -> to[0],
				() -> fast[0]);
		eth.balances(balances("2000000000000000000", "5500000000000000001",
				"7250000"));
		assertEquals(a.getString(R.string.eth_send_available, "2 ETH"),
				text(form, R.id.amt_available));

		eth.asset(DAI);
		click(form, R.id.amt_max);
		assertEquals("5.500000000000000001", text(form, R.id.eth_send_amount));
		eth.asset(USDT);
		click(form, R.id.amt_max);
		assertEquals("7.25", text(form, R.id.eth_send_amount));
		click(form, R.id.amt_pct_25);
		assertEquals("1.8125", text(form, R.id.eth_send_amount));
		assertTrue(asks.asked.isEmpty());

		eth.asset(ETH);
		click(form, R.id.amt_pct_50);
		assertEquals("1", text(form, R.id.eth_send_amount));
		type(form, R.id.eth_send_amount, "");
		to[0] = " " + DEST.toChecksumString() + " ";
		fast[0] = true;
		click(form, R.id.amt_max);
		assertEquals(Collections.singletonList(DEST.toChecksumString()
				+ "|true"), asks.asked);
		assertFalse(form.findViewById(R.id.amt_max).isEnabled());
		assertEquals(a.getString(R.string.amt_max_checking),
				text(form, R.id.amt_note));
		assertEquals("", text(form, R.id.eth_send_amount));

		eth.maxResult(new EthViewModel.Max("w", 1L, null,
				R.string.eth_error_sources));
		assertEquals("", text(form, R.id.eth_send_amount));
		assertNull(eth.amount());
		assertTrue(form.findViewById(R.id.amt_max).isEnabled());
		assertEquals(a.getString(R.string.amt_max_failed,
				a.getString(R.string.eth_error_sources)),
				text(form, R.id.amt_note));

		click(form, R.id.amt_max);
		eth.maxResult(new EthViewModel.Max("w", 99L,
				BigInteger.valueOf(5), 0));
		assertEquals("", text(form, R.id.eth_send_amount));
		BigInteger max = new BigInteger("1999580000000000001");
		eth.maxResult(new EthViewModel.Max("w", 2L, max, 0));
		assertEquals("1.999580000000000001", text(form, R.id.eth_send_amount));
		assertEquals(max, eth.amount());
		assertTrue(shown(form, R.id.amt_max));
		assertFalse(shown(form, R.id.amt_note));

		eth.speedChanged();
		assertEquals(3, asks.asked.size());
		type(form, R.id.eth_send_amount, "1");
		eth.speedChanged();
		assertEquals(3, asks.asked.size());
	}

	@Test
	public void theSwapFormGivesEthMaxWithTheFeeReserveAndShowsPrices() {
		FragmentActivity a = host();
		List<EthViewModel.WalletItem> wallets = Collections.singletonList(
				new EthViewModel.WalletItem("w1", "Own", false,
						Arrays.asList(ETH, DAI, USDT)));
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				() -> wallets, ArrayList::new, () -> {
				}, Arrays.asList(ETH, DAI, USDT),
				balances("2000000000000000000", "0", "0"), swapHost());
		f.dialog.show();
		idle();
		View root = f.screen.root;
		assertFalse(shown(root, R.id.amt_max));
		long[] asked = {0};
		f.maxEth(() -> ++asked[0]);
		assertTrue(shown(root, R.id.amt_max));
		click(root, R.id.amt_max);
		assertEquals(1, asked[0]);
		assertFalse(root.findViewById(R.id.amt_max).isEnabled());
		f.maxResult(1L, new BigInteger("1999999999999999999"), 0);
		assertEquals("1.99999999", text(root, R.id.eth_swap_amount));
		assertTrue(root.findViewById(R.id.amt_max).isEnabled());
		click(root, R.id.amt_pct_75);
		assertEquals("1.5", text(root, R.id.eth_swap_amount));

		assertFalse(shown(root, R.id.amt_switch));
		assertFalse(shown(root, R.id.eth_swap_to_value));
		f.prices(new EthSwapScreens.Prices() {
			@Override
			public BigDecimal price(ThorAsset asset) {
				return asset == ThorAsset.ETH ? new BigDecimal("2000")
						: asset == ThorAsset.USDT ? BigDecimal.ONE : null;
			}

			@Override
			public String currency() {
				return "USD";
			}
		});
		assertTrue(shown(root, R.id.amt_switch));
		assertTrue(shown(root, R.id.eth_swap_to_value));
		assertEquals(a.getString(R.string.amt_unit_price, "USDT",
				"≈ $1.00  USD"), text(root, R.id.eth_swap_to_value));
		click(root, R.id.amt_switch);
		assertEquals("3000.00", text(root, R.id.eth_swap_amount));
		assertTrue(shown(root, R.id.eth_swap_amount_unit));
		type(root, R.id.eth_swap_amount, "1000");
		assertEquals(new BigInteger("500000000000000000"), f.payer.amount());
		f.dialog.dismiss();
		idle();
	}

	@Test
	public void bitcoinMaxUsesTheExistingSendEverythingPath() {
		FragmentActivity a = host();
		View form = inflate(a, R.layout.uw_btc_send_form);
		BtcPrice.Rates[] rates = {BtcPrice.Rates.fromJson(
				"{\"EUR\":50000,\"USD\":60000}")};
		BtcSendAmount btc = new BtcSendAmount(form, bitcoin(rates, "EUR",
				150_000L));
		btc.refresh();
		click(form, R.id.amt_max);
		assertTrue(btc.sweep());
		assertEquals("0.0015", text(form, R.id.uw_btc_amount));
		VaultWalletFragment.SendRequest all = VaultWalletFragment.request(
				"bc1q", btc.text(), btc, 1, 2.0, null);
		assertTrue(all.sweep);
		assertEquals(0L, all.sat);
		assertEquals(a.getString(R.string.uw_btc_max_helper),
				((TextInputLayout) form.findViewById(R.id.uw_btc_til_amount))
						.getHelperText().toString());

		click(form, R.id.amt_max);
		assertFalse(btc.sweep());
		VaultWalletFragment.SendRequest typed = VaultWalletFragment.request(
				"bc1q", btc.text(), btc, 1, 2.0, null);
		assertFalse(typed.sweep);
		assertEquals(150_000L, typed.sat);

		click(form, R.id.amt_pct_25);
		assertFalse(btc.sweep());
		assertEquals("0.000375", text(form, R.id.uw_btc_amount));
		assertEquals(37_500L, btc.sats());

		click(form, R.id.amt_max);
		assertTrue(btc.sweep());
		click(form, R.id.amt_switch);
		assertFalse(btc.sweep());
		assertEquals(BtcAmountText.UNIT_EUR, btc.unit());
		assertEquals("75.00", text(form, R.id.uw_btc_amount));
		type(form, R.id.uw_btc_amount, "");
		assertNull(VaultWalletFragment.request("bc1q", btc.text(), btc, 1,
				2.0, null));
	}

	@Test
	public void moneroMaxUsesTheExistingMaxAndPercentagesOnlyFill() {
		FragmentActivity a = host();
		View form = inflate(a, R.layout.dialog_xmr_send);
		Monero m = new Monero();
		XmrSendAmount xmr = new XmrSendAmount(form, m);
		xmr.start(null, false);
		click(form, R.id.amt_max);
		assertEquals(1, m.notSynced);
		assertFalse(xmr.all());
		m.synced = true;
		click(form, R.id.amt_max);
		assertTrue(xmr.all());
		assertEquals("2.0000", text(form, R.id.xmr_send_amount));
		assertEquals(a.getString(R.string.xr_send_max_helper),
				((TextInputLayout) form.findViewById(R.id.xmr_til_amount))
						.getHelperText().toString());
		click(form, R.id.amt_max);
		assertFalse(xmr.all());

		click(form, R.id.amt_pct_25);
		assertFalse(xmr.all());
		assertEquals("0.5000", text(form, R.id.xmr_send_amount));
		assertEquals(500_000_000_000L, xmr.atomic(xmr.text()));
		m.unlocked = 1_000_000_000_003L;
		click(form, R.id.amt_pct_75);
		assertEquals(750_000_000_002L, xmr.atomic(xmr.text()));

		m.rates = new XmrPrice.Rates(150.0, 140.0);
		xmr.refresh();
		click(form, R.id.amt_pct_50);
		click(form, R.id.amt_switch);
		assertTrue(xmr.fiat());
		assertEquals("70.00", text(form, R.id.xmr_send_amount));
		assertEquals(500_000_000_000L, xmr.atomic(xmr.text()));
		assertEquals("≈ 0.5000 XMR", text(form, R.id.amt_other));
		m.rates = null;
		xmr.refresh();
		assertFalse(xmr.fiat());
		assertEquals("", text(form, R.id.xmr_send_amount));
	}

	private static final class Monero implements XmrSendAmount.Source {
		XmrPrice.Rates rates;
		long unlocked = 2_000_000_000_000L;
		boolean synced;
		int notSynced;

		@Override
		public XmrPrice.Rates rates() {
			return rates;
		}

		@Override
		public String currency() {
			return "EUR";
		}

		@Override
		public long unlocked() {
			return unlocked;
		}

		@Override
		public boolean synced() {
			return synced;
		}

		@Override
		public void notSynced() {
			notSynced++;
		}
	}

	private static BtcSendAmount.Source bitcoin(BtcPrice.Rates[] rates,
			String currency, Long balance) {
		return new BtcSendAmount.Source() {
			@Override
			public BtcPrice.Rates rates() {
				return rates[0];
			}

			@Override
			public String currency() {
				return currency;
			}

			@Override
			public Long balance() {
				return balance;
			}
		};
	}

	private static EthSwapScreens.FormHost swapHost() {
		return new EthSwapScreens.FormHost() {
			@Override
			public void quote(ThorSwapService.Request request) {
			}

			@Override
			public void scan(SwapChain chain) {
			}

			@Override
			public void track(Dialog dialog) {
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
		};
	}
}
