package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.FiatDisplay;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.Arrays;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthUsdcScreensTest {

	private static final WalletBalanceCache.Asset ETH =
			WalletBalanceCache.Asset.ETH;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;
	private static final WalletBalanceCache.Asset USDC =
			WalletBalanceCache.Asset.USDC;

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

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static int visibility(View root, int id) {
		return root.findViewById(id).getVisibility();
	}

	@Test
	public void theSendFormOffersUsdcOnlyWhileItIsShown() {
		FragmentActivity a = host();
		View form = inflate(a, R.layout.eth_send_form);
		EthWalletDetailFragment.offerAssets(form,
				Arrays.asList(ETH, DAI, USDT, USDC));
		assertEquals(View.VISIBLE, visibility(form, R.id.eth_asset_usdc));
		assertEquals(View.VISIBLE, visibility(form, R.id.eth_asset_usdt));
		assertEquals(View.VISIBLE, visibility(form, R.id.eth_asset_dai));
		assertEquals("USDC", text(form, R.id.eth_asset_usdc));
		assertEquals(4, ((ViewGroup) form.findViewById(R.id.eth_asset_group))
				.getChildCount());
		float density = a.getResources().getDisplayMetrics().density;
		assertTrue(form.findViewById(R.id.eth_asset_usdc).getMinimumHeight()
				>= (int) (48 * density));

		EthWalletDetailFragment.offerAssets(form, Arrays.asList(ETH, DAI, USDT));
		assertEquals(View.GONE, visibility(form, R.id.eth_asset_usdc));
		assertEquals(View.VISIBLE, visibility(form, R.id.eth_asset_usdt));
		EthWalletDetailFragment.offerAssets(form, Arrays.asList(ETH, USDC));
		assertEquals(View.VISIBLE, visibility(form, R.id.eth_asset_usdc));
		assertEquals(View.GONE, visibility(form, R.id.eth_asset_usdt));
		assertEquals(View.GONE, visibility(form, R.id.eth_asset_dai));
	}

	@Test
	public void everyAssetButtonStandsForItsOwnAsset() {
		assertEquals(USDC,
				EthWalletDetailFragment.assetFor(R.id.eth_asset_usdc));
		assertEquals(USDT,
				EthWalletDetailFragment.assetFor(R.id.eth_asset_usdt));
		assertEquals(DAI, EthWalletDetailFragment.assetFor(R.id.eth_asset_dai));
		assertEquals(ETH, EthWalletDetailFragment.assetFor(R.id.eth_asset_eth));
	}

	@Test
	public void usdcAmountsTakeSixDecimals() {
		assertEquals(BigInteger.valueOf(2_500_000),
				EthWalletDetailFragment.parseAmount(USDC, "2.5"));
		assertEquals(BigInteger.ONE,
				EthWalletDetailFragment.parseAmount(USDC, "0.000001"));
		assertNull(EthWalletDetailFragment.parseAmount(USDC, "1.0000001"));
		assertNull(EthWalletDetailFragment.parseAmount(USDC, "0"));
		assertEquals("12.5 USDC", EthText.amount(USDC,
				BigInteger.valueOf(12_500_000)));
		assertEquals("0.000001 USDC", EthText.amount(USDC, BigInteger.ONE));
	}

	@Test
	public void theAmountRowConvertsUsdcAtItsOwnPrice() {
		FragmentActivity a = host();
		View form = inflate(a, R.layout.eth_send_form);
		EthSendAmount amount = new EthSendAmount(form, (to, fast) -> 1L,
				() -> "", () -> false);
		amount.asset(USDC);
		amount.fiat(new EthViewModel.Fiat(true, "USD",
				EthPrice.Rates.parse("USDT:USD:0.5")));
		idle();
		assertTrue(visibility(form, R.id.amt_switch) != View.VISIBLE);
		amount.fiat(new EthViewModel.Fiat(true, "USD",
				EthPrice.Rates.parse("USDC:USD:0.9993;USDT:USD:0.5")));
		idle();
		assertEquals(View.VISIBLE, visibility(form, R.id.amt_switch));
		EditText typed = form.findViewById(R.id.eth_send_amount);
		typed.setText("2.5");
		idle();
		assertEquals(BigInteger.valueOf(2_500_000), amount.amount());
		assertEquals("≈ 2.49 USD", amount.fiatLine());
		typed.setText("1.0000001");
		idle();
		assertNull(amount.amount());
		typed.setText("");
		if (!amount.fiatTyped()) {
			form.findViewById(R.id.amt_switch).performClick();
		}
		typed.setText("25");
		idle();
		assertEquals(new BigInteger("25017512"), amount.amount());
		assertEquals("≈ 25.017512 USDC", text(form, R.id.amt_other));
	}

	@Test
	public void aUsdcBalanceShowsItsValueOnlyWithItsOwnPrice() {
		EthPrice.Rates rates = EthPrice.Rates.parse(
				"ETH:USD:3000;USDT:USD:0.5;USDC:USD:1;USDC:EUR:0.92");
		BigInteger held = BigInteger.valueOf(12_345_678);
		assertEquals("≈ 12.34 USD",
				EthText.fiatLine(rates, USDC, held, "USD"));
		assertEquals("≈ 11.35 EUR",
				EthText.fiatLine(rates, USDC, held, "EUR"));
		String unknown = "≈ " + FiatDisplay.UNAVAILABLE_VALUE + " USD";
		assertEquals(unknown, EthText.fiatLine(EthPrice.Rates.parse(
				"ETH:USD:3000;USDT:USD:1"), USDC, held, "USD"));
	}

	@Test
	public void usdcHasItsOwnIssuerMessages() {
		FragmentActivity a = host();
		assertEquals(R.string.wt9_usdc_paused, EthErrorText.messageFor(
				EthWalletException.Reason.USDC_PAUSED));
		assertEquals(R.string.wt9_usdc_frozen, EthErrorText.messageFor(
				EthWalletException.Reason.USDC_FROZEN));
		assertEquals("USDC transfers are paused by the issuer.",
				a.getString(R.string.wt9_usdc_paused));
		assertEquals("The issuer froze one of these addresses for USDC.",
				a.getString(R.string.wt9_usdc_frozen));
		assertNotEquals(EthErrorText.messageFor(
				EthWalletException.Reason.USDT_PAUSED), EthErrorText.messageFor(
				EthWalletException.Reason.USDC_PAUSED));
		assertNotEquals(EthErrorText.messageFor(
				EthWalletException.Reason.USDT_FROZEN), EthErrorText.messageFor(
				EthWalletException.Reason.USDC_FROZEN));
		assertFalse(EthErrorText.asksForConfirmation(
				EthWalletException.Reason.USDC_PAUSED));
		assertFalse(EthErrorText.asksForConfirmation(
				EthWalletException.Reason.USDC_FROZEN));
	}

	@Test
	public void theReceiveNoteAndTheWalletChooserNameUsdc() {
		FragmentActivity a = host();
		View receive = inflate(a, R.layout.eth_screen_receive);
		assertEquals(a.getString(R.string.wt9_gas_note_receive),
				text(receive, R.id.eth_receive_gas_note));
		assertTrue(text(receive, R.id.eth_receive_gas_note)
				.startsWith("DAI, USDT and USDC arrive"));
		View chooser = inflate(a, R.layout.vt_screen_wallet_chooser);
		assertEquals(a.getString(R.string.wt9_eth_chooser_about),
				text(chooser, R.id.vt_chooser_ethereum_about));
		assertTrue(text(chooser, R.id.vt_chooser_ethereum_about)
				.contains("ETH, DAI, USDT and USDC"));
	}
}
