package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.FiatDisplay;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.eth.EthUiProbe;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.Consumer;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthWalletScreensTest {

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void everyReasonHasAPlainMessage() {
		FragmentActivity a = host();
		Set<EthWalletException.Reason> asks = EnumSet.noneOf(
				EthWalletException.Reason.class);
		for (EthWalletException.Reason r : EthWalletException.Reason.values()) {
			int res = EthErrorText.messageFor(r);
			assertNotEquals(r.name(), R.string.eth_error_generic, res);
			assertFalse(r.name(), a.getString(res).trim().isEmpty());
			if (EthErrorText.asksForConfirmation(r)) asks.add(r);
		}
		assertEquals(EnumSet.of(EthWalletException.Reason.CONFIRM_NO_CHECKSUM,
				EthWalletException.Reason.CONFIRM_CONTRACT,
				EthWalletException.Reason.LOOKALIKE), asks);
		assertEquals(R.string.eth_error_sources, EthErrorText.messageFor(
				new EthWalletException(
						EthWalletException.Reason.SOURCES_UNAVAILABLE)));
		assertEquals(R.string.eth_error_wrong_password,
				EthErrorText.messageFor(new SecurityException()));
		assertEquals(R.string.eth_error_input,
				EthErrorText.messageFor(new IllegalArgumentException()));
		assertEquals(R.string.eth_error_generic,
				EthErrorText.messageFor(new IllegalStateException()));
		assertFalse(a.getString(R.string.eth_error_send_node).isEmpty());
	}

	@Test
	public void theEngineGuardsHaveTheirOwnMessages() {
		assertEquals(R.string.eth_error_pending_transactions,
				EthErrorText.messageFor(
						EthWalletException.Reason.PENDING_TRANSACTIONS));
		assertEquals(R.string.eth_error_send_node, EthErrorText.messageFor(
				EthWalletException.Reason.SEND_OPERATOR_NOT_DISTINCT));
		assertEquals(R.string.eth_error_weak_password, EthErrorText.messageFor(
				EthWalletException.Reason.WEAK_PASSWORD));
		assertEquals(R.string.eth_error_invalid_credential,
				EthErrorText.messageFor(
						EthWalletException.Reason.INVALID_CREDENTIAL));
		assertEquals(R.string.eth_error_credential_exists,
				EthErrorText.messageFor(
						EthWalletException.Reason.CREDENTIAL_EXISTS));
		assertEquals(R.string.eth_error_migration_pending,
				EthErrorText.messageFor(
						EthWalletException.Reason.MIGRATION_PENDING));
		assertEquals(com.professor.zerion.android.vault.wallet.eth
				.EthWalletManager.MIN_PIN, EthWalletFragment.PIN_MIN);
		assertEquals(com.professor.zerion.android.vault.wallet.eth
				.EthWalletManager.MIN_PASSWORD, EthWalletFragment.PASSWORD_MIN);
	}

	@Test
	public void theWalletPasswordPromptIsProtectedAndHandsOverOnce() {
		FragmentActivity a = host();
		List<String> got = new ArrayList<>();
		Dialog d = EthPasswordPrompt.create(a,
				R.string.eth_show_phrase, R.string.eth_show_phrase_body,
				R.string.wallet_password_prompt, false, android.R.string.ok,
				s -> got.add(new String(s)));
		d.show();
		idle();
		assertTrue(SecureDialogs.isProtected(d.getWindow()));
		android.widget.EditText field = d.findViewById(R.id.uw_pw_field);
		assertNotNull(field);
		assertEquals(EthPasswordPrompt.inputType(false), field.getInputType()
				& (android.text.InputType.TYPE_MASK_CLASS
				| android.text.InputType.TYPE_MASK_VARIATION));
		View primary = d.findViewById(R.id.uw_pw_primary);
		primary.performClick();
		idle();
		assertTrue(got.isEmpty());
		assertTrue(d.isShowing());
		field.setText("wallet pass");
		primary.performClick();
		idle();
		assertEquals(java.util.Collections.singletonList("wallet pass"), got);
		assertFalse(d.isShowing());
		assertEquals("", field.getText().toString());
		assertEquals(EthPasswordPrompt.inputType(true) & 0xf,
				android.text.InputType.TYPE_CLASS_NUMBER);
	}

	@Test
	public void receivedRowsSayWhenTheyAreStillConfirming() {
		FragmentActivity a = host();
		assertEquals(R.string.eth_history_receiving, EthText.stateLabel(
				EthUiProbe.received(WalletBalanceCache.Asset.ETH, BigInteger.ONE,
						true)));
		assertEquals(R.string.eth_history_received, EthText.stateLabel(
				EthUiProbe.received(WalletBalanceCache.Asset.ETH, BigInteger.ONE,
						false)));
		assertNotEquals(a.getString(R.string.eth_history_received),
				a.getString(R.string.eth_history_receiving));
	}

	@Test
	public void balancesShowTheirValueLikeTheOtherWallets() throws Exception {
		EthPrice.Rates rates = EthPrice.Rates.parse(
				"ETH:USD:3000.5;USDT:USD:1;ETH:EUR:2800");
		BigInteger halfEth = BigInteger.TEN.pow(17).multiply(
				BigInteger.valueOf(5));
		assertEquals("\u2248 $1500.25  USD", EthText.fiatLine(rates,
				WalletBalanceCache.Asset.ETH, halfEth, "USD"));
		assertEquals("\u2248 \u20ac1400.00  EUR", EthText.fiatLine(rates,
				WalletBalanceCache.Asset.ETH, halfEth, "EUR"));
		assertEquals("\u2248 $12.34  USD", EthText.fiatLine(rates,
				WalletBalanceCache.Asset.USDT, BigInteger.valueOf(12_345_678),
				"USD"));
		String unknown = "\u2248 " + FiatDisplay.UNAVAILABLE_VALUE + " USD";
		assertEquals(unknown, EthText.fiatLine(rates,
				WalletBalanceCache.Asset.DAI, BigInteger.ONE, "USD"));
		assertEquals(unknown, EthText.fiatLine(null,
				WalletBalanceCache.Asset.ETH, halfEth, "USD"));
		assertEquals(unknown, EthText.fiatLine(rates,
				WalletBalanceCache.Asset.ETH, null, "USD"));
		assertEquals(BtcAmountText.symbolFor("USD") + "1500.25  USD",
				EthText.fiatLine(rates, WalletBalanceCache.Asset.ETH, halfEth,
						"USD").substring(2));

		assertEquals("USD", EthViewModel.fiatCurrency(null));
		assertEquals("USD", EthViewModel.fiatCurrency(new JSONObject()));
		assertEquals("EUR", EthViewModel.fiatCurrency(
				new JSONObject().put("currency", "EUR")));
		assertEquals("USD", EthViewModel.fiatCurrency(
				new JSONObject().put("currency", "GBP")));

		FragmentActivity a = host();
		View row = LayoutInflater.from(a).inflate(R.layout.eth_row_asset,
				new FrameLayout(a), false);
		TextView value = row.findViewById(R.id.eth_asset_fiat);
		assertNotNull(value);
		assertEquals(View.GONE, value.getVisibility());
		assertNotNull(row.findViewById(R.id.eth_asset_amount));
		assertTrue(row.getMinimumHeight() >= dp(a, 48));
	}

	@Test
	public void theChooserOffersEthereum() {
		FragmentActivity a = host();
		List<String> chosen = new ArrayList<>();
		Dialog d = WalletChooserScreen.create(a,
				WalletChooserScreen.COIN_BITCOIN, false, null,
				(coin, restore) -> chosen.add(coin + ":" + restore));
		d.show();
		idle();
		assertTrue(SecureDialogs.isProtected(d.getWindow()));
		View card = d.findViewById(R.id.vt_chooser_ethereum);
		assertNotNull(card);
		assertTrue(card.getMinimumHeight() >= dp(a, 48));
		card.performClick();
		assertTrue(((android.widget.RadioButton) d.findViewById(
				R.id.vt_chooser_ethereum_radio)).isChecked());
		assertFalse(((android.widget.RadioButton) d.findViewById(
				R.id.vt_chooser_bitcoin_radio)).isChecked());
		d.findViewById(R.id.vt_chooser_import).performClick();
		idle();
		assertEquals(java.util.Collections.singletonList("ethereum:true"),
				chosen);
	}

	@Test
	public void theChooserCanStartOnEthereum() {
		FragmentActivity a = host();
		Dialog d = WalletChooserScreen.create(a,
				WalletChooserScreen.COIN_ETHEREUM, true, null, (c, r) -> {
				});
		d.show();
		idle();
		assertTrue(((android.widget.RadioButton) d.findViewById(
				R.id.vt_chooser_ethereum_radio)).isChecked());
		assertFalse(((android.widget.RadioButton) d.findViewById(
				R.id.vt_chooser_monero_radio)).isChecked());
	}

	@Test
	public void theCreateScreenIsProtectedAndExplainsTheAddress() {
		FragmentActivity a = host();
		WalletCreateScreen s = WalletCreateScreen.open(a,
				R.string.eth_asset_name, R.string.eth_create_info);
		s.dialog.show();
		idle();
		assertTrue(SecureDialogs.isProtected(s.dialog.getWindow()));
		assertEquals(a.getString(R.string.eth_create_info),
				((TextView) s.dialog.findViewById(R.id.vt_create_info))
						.getText().toString());
	}

	@Test
	public void theEthereumHomeRowLeadsToTheEthereumScreens() {
		assertEquals("ethereum", VaultDashboardFragment.targetFor(
				com.professor.zerion.android.vault.wallet.WalletCoin.ETH));
	}

	@Test
	public void aNewSectionCredentialIsChecked() {
		assertEquals("short", EthWalletFragment.checkNewCredential(true,
				"123".toCharArray(), "123".toCharArray()));
		assertEquals("digits", EthWalletFragment.checkNewCredential(true,
				"12a4".toCharArray(), "12a4".toCharArray()));
		assertEquals("mismatch", EthWalletFragment.checkNewCredential(true,
				"1234".toCharArray(), "1235".toCharArray()));
		assertNull(EthWalletFragment.checkNewCredential(true,
				"1234".toCharArray(), "1234".toCharArray()));
		assertEquals("short", EthWalletFragment.checkNewCredential(false,
				"abcde".toCharArray(), "abcde".toCharArray()));
		assertNull(EthWalletFragment.checkNewCredential(false,
				"abc def".toCharArray(), "abc def".toCharArray()));
		assertEquals(R.string.eth_section_pin_short,
				EthWalletFragment.credentialProblem("short", true));
		assertEquals(R.string.eth_section_password_short,
				EthWalletFragment.credentialProblem("short", false));
	}

	@Test
	public void theChangeScreenAsksForTheCurrentValueAndANewOne() {
		FragmentActivity a = host();
		WalletPasswordScreen s = WalletSectionGate.changeScreen(a,
				WalletCoin.ETH, "", true).show();
		idle();
		assertEquals(a.getString(R.string.eth_asset_name),
				((TextView) s.dialog.findViewById(R.id.uw_pw_pill)).getText()
						.toString());
		assertEquals(a.getString(R.string.uw_section_change_title),
				((TextView) s.dialog.findViewById(R.id.uw_pw_title)).getText()
						.toString());
		assertEquals(View.GONE,
				s.dialog.findViewById(R.id.uw_pw_subtitle).getVisibility());
		assertEquals(View.VISIBLE, s.dialog.findViewById(
				R.id.uw_pw_current_layout).getVisibility());
		assertEquals("Current Ethereum wallets PIN",
				((TextInputLayout) s.dialog.findViewById(
						R.id.uw_pw_current_layout)).getHint().toString());
		assertEquals(View.VISIBLE,
				s.dialog.findViewById(R.id.uw_pw_type).getVisibility());
		assertEquals(View.VISIBLE, s.dialog.findViewById(
				R.id.uw_pw_confirm_layout).getVisibility());
		assertTrue(s.usesPin());
		s.dismiss();
		assertFalse(s.isShowing());
	}

	@Test
	public void theStartDateIsStrict() {
		TimeZone saved = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"));
			assertNull(EthText.parseStartDate(""));
			assertEquals(Long.valueOf(1_615_766_400_000L),
					EthText.parseStartDate("2021-03-15"));
			for (String bad : new String[] {"2021-02-30", "2014-12-31",
					"15-03-2021", "2021-3-15", "2021-03-15x", "yesterday"}) {
				try {
					EthText.parseStartDate(bad);
					fail(bad);
				} catch (IllegalArgumentException expected) {
				}
			}
		} finally {
			TimeZone.setDefault(saved);
		}
	}

	@Test
	public void amountsAndScannedCodesAreReadStrictly() {
		assertEquals(new BigInteger("1500000000000000000"),
				EthWalletDetailFragment.parseAmount(
						WalletBalanceCache.Asset.ETH, "1.5"));
		assertEquals(BigInteger.valueOf(2_500_000),
				EthWalletDetailFragment.parseAmount(
						WalletBalanceCache.Asset.USDT, "2.5"));
		assertNull(EthWalletDetailFragment.parseAmount(
				WalletBalanceCache.Asset.USDT, "1.0000001"));
		assertNull(EthWalletDetailFragment.parseAmount(
				WalletBalanceCache.Asset.ETH, "0"));
		assertNull(EthWalletDetailFragment.parseAmount(
				WalletBalanceCache.Asset.ETH, "-1"));
		assertNull(EthWalletDetailFragment.parseAmount(
				WalletBalanceCache.Asset.ETH, "1e3"));
		String addr = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				" ETHEREUM:" + addr + "\n"));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(addr));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				"  " + addr + "\r\n"));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "@1?value=1e18"));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "@1"));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "?value=1"));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "?"));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				"ethereum:pay-" + addr));
		assertEquals(addr, EthWalletDetailFragment.scannedAddress(
				"ethereum:pay-" + addr + "@1?value=2.5e17&gas=21000"));
		String lower = addr.toLowerCase(java.util.Locale.ROOT);
		assertEquals(lower, EthWalletDetailFragment.scannedAddress(lower));
		assertEquals(lower, EthWalletDetailFragment.scannedAddress(
				"ETHEREUM:0X" + lower.substring(2).toUpperCase(
						java.util.Locale.ROOT)));
		assertEquals(lower, EthWalletDetailFragment.scannedAddress(
				"0X" + lower.substring(2).toUpperCase(java.util.Locale.ROOT)));
		assertEquals(EthAddress.Form.CHECKSUMMED,
				EthAddress.form(EthWalletDetailFragment.scannedAddress(addr)));
		String token = "0xdAC17F958D2ee523a2206206994597C13D831ec7";
		assertNull(EthWalletDetailFragment.scannedAddress("ethereum:" + token
				+ "@1/transfer?address=" + addr + "&uint256=1000000"));
		assertNull(EthWalletDetailFragment.scannedAddress("ethereum:" + token
				+ "/transfer?address=" + addr + "&uint256=1000000"));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "@56"));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "@137?value=1"));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "@"));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "@01"));
		assertNull(EthWalletDetailFragment.scannedAddress(""));
		assertNull(EthWalletDetailFragment.scannedAddress("ethereum:"));
		assertNull(EthWalletDetailFragment.scannedAddress(
				addr + new String(new char[1100]).replace('\0', 'a')));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "/transfer"));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + "0"));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr + " extra"));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum:" + addr.substring(2)));
		assertNull(EthWalletDetailFragment.scannedAddress(
				"ethereum://" + addr));
		assertNull(EthWalletDetailFragment.scannedAddress("vitalik.eth"));
		assertNull(EthWalletDetailFragment.scannedAddress("bitcoin:bc1qxyz"));
	}

	@Test
	public void aConfirmedRequestKeepsEverythingElse() {
		EthWallet.SendRequest r = new EthWallet.SendRequest(
				WalletBalanceCache.Asset.DAI, "0xabc", BigInteger.TEN, false,
				false, null, true);
		EthWallet.SendRequest a = EthWalletDetailFragment.confirmed(r,
				EthWalletException.Reason.CONFIRM_NO_CHECKSUM, null);
		assertTrue(a.noChecksumConfirmed);
		assertFalse(a.contractConfirmed);
		EthWallet.SendRequest b = EthWalletDetailFragment.confirmed(a,
				EthWalletException.Reason.CONFIRM_CONTRACT, null);
		assertTrue(b.noChecksumConfirmed);
		assertTrue(b.contractConfirmed);
		EthWallet.SendRequest c = EthWalletDetailFragment.confirmed(b,
				EthWalletException.Reason.LOOKALIKE, "ef1beaed");
		assertEquals("ef1beaed", c.lookalikeRetyped);
		assertEquals(WalletBalanceCache.Asset.DAI, c.asset);
		assertEquals("0xabc", c.destination);
		assertEquals(BigInteger.TEN, c.amount);
		assertTrue(c.fast);
	}

	@Test
	public void theNodeScreenShowsTheBlockedStateAndRefusesBadEntries() {
		FragmentActivity a = host();
		List<EthEndpointConfig> saved = new ArrayList<>();
		EthNodeSettings.Host h = new EthNodeSettings.Host() {
			@Override
			public void save(EthEndpointConfig config) {
				saved.add(config);
			}

			@Override
			public EthEndpointConfig.Health.State state(EthEndpoint e) {
				return EthEndpointConfig.Health.State.UNCHECKED;
			}

			@Override
			public void check(EthEndpoint e,
					Consumer<EthEndpointConfig.Health.State> done) {
				done.accept(EthEndpointConfig.Health.State.WRONG_CHAIN);
			}
		};
		EthNodeSettings s = EthNodeSettings.open(a,
				EthEndpointConfig.blockedUntilConfirmed(), h);
		s.dialog.show();
		idle();
		assertTrue(SecureDialogs.isProtected(s.dialog.getWindow()));
		assertEquals(View.VISIBLE, s.blocked.getVisibility());
		s.readB.setText("ftp://example.invalid");
		s.save.performClick();
		idle();
		assertTrue(saved.isEmpty());
		assertNotNull(((TextInputLayout) s.dialog.findViewById(
				R.id.eth_til_read_b)).getError());
		s.readB.setText("");
		s.dialog.findViewById(R.id.eth_node_send_check).performClick();
		idle();
		assertEquals(a.getString(R.string.eth_nodes_state_wrong_chain),
				((TextView) s.dialog.findViewById(R.id.eth_node_send_state))
						.getText().toString());
		s.save.performClick();
		idle();
		assertEquals(1, saved.size());
		assertFalse(saved.get(0).blocked);
		assertFalse(s.dialog.isShowing());
	}

	@Test
	public void crossCheckOnlyCountsWithAnOwnNode() {
		EthEndpointConfig none = EthNodeSettings.fromFields("", "", "", "",
				true);
		assertNotNull(none);
		assertFalse(none.ownCrossCheck);
		assertNull(EthNodeSettings.fromFields("nonsense", "", "", "", false));
	}

	@Test
	public void historyLabelsTellEveryState() {
		FragmentActivity a = host();
		for (int res : new int[] {R.string.eth_state_signed,
				R.string.eth_state_pending, R.string.eth_state_possibly_sent,
				R.string.eth_state_not_sent, R.string.eth_state_included,
				R.string.eth_state_confirmed, R.string.eth_state_final,
				R.string.eth_state_failed, R.string.eth_state_replaced,
				R.string.eth_state_dropped, R.string.eth_state_stuck,
				R.string.eth_state_unclear, R.string.eth_history_gap}) {
			assertFalse(a.getString(res).trim().isEmpty());
		}
		assertTrue(EthText.hasUnminedSends(null) == false);
	}

	@Test
	public void theResultSaysWhetherTheSendLeft() {
		assertEquals(R.string.eth_result_sent,
				EthWalletDetailFragment.resultTitle(result(
						com.professor.zerion.android.vault.wallet.eth.EthJournal
								.State.SENT)));
		assertEquals(R.string.eth_result_possibly_sent,
				EthWalletDetailFragment.resultTitle(result(
						com.professor.zerion.android.vault.wallet.eth.EthJournal
								.State.POSSIBLY_SENT)));
		assertEquals(R.string.eth_result_not_sent,
				EthWalletDetailFragment.resultTitle(result(
						com.professor.zerion.android.vault.wallet.eth.EthJournal
								.State.NOT_SENT)));
	}

	private static EthWallet.SendResult result(
			com.professor.zerion.android.vault.wallet.eth.EthJournal.State s) {
		return com.professor.zerion.android.vault.wallet.eth.EthUiProbe.result(s);
	}

	@Test
	public void theGasWarningNeedsTokensAndNoEth() {
		assertFalse(EthWalletDetailFragment.needsGas(null));
		java.util.Map<WalletBalanceCache.Asset, BigInteger> m =
				new java.util.EnumMap<>(WalletBalanceCache.Asset.class);
		m.put(WalletBalanceCache.Asset.ETH, BigInteger.ZERO);
		m.put(WalletBalanceCache.Asset.DAI, BigInteger.TEN);
		assertTrue(EthWalletDetailFragment.needsGas(balances(m)));
		m.put(WalletBalanceCache.Asset.ETH, BigInteger.ONE);
		assertFalse(EthWalletDetailFragment.needsGas(balances(m)));
	}

	private static com.professor.zerion.android.vault.wallet.eth.EthBalances
			balances(java.util.Map<WalletBalanceCache.Asset, BigInteger> m) {
		return com.professor.zerion.android.vault.wallet.eth.EthUiProbe.balances(m);
	}

	@Test
	public void theReceiveScreenShowsTheFullAddressAndItsNotes() {
		FragmentActivity a = host();
		EthAddress addr = EthAddress.parse(
				"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
		List<String> copied = new ArrayList<>();
		EthReceiveScreen s = EthReceiveScreen.open(a, addr, true,
				new EthReceiveScreen.Host() {
					@Override
					public void copy(String address) {
						copied.add(address);
					}

					@Override
					public void share(String address) {
					}
				});
		s.dialog.show();
		idle();
		assertTrue(SecureDialogs.isProtected(s.dialog.getWindow()));
		assertEquals(EthText.grouped(addr), s.address.getText().toString());
		assertEquals(EthText.grouped(addr),
				s.address.getContentDescription().toString());
		assertEquals(View.VISIBLE, s.gasWarning.getVisibility());
		assertEquals(View.VISIBLE, s.dialog.findViewById(
				R.id.eth_receive_same_note).getVisibility());
		s.dialog.findViewById(R.id.eth_receive_copy).performClick();
		assertEquals(java.util.Collections.singletonList(
				addr.toChecksumString()), copied);
		assertEquals("ethereum:" + addr.toChecksumString(),
				EthReceiveScreen.qrText(addr));
	}

	@Test
	public void ethereumLayoutsMeetTouchAndLabelRules() {
		FragmentActivity a = host();
		int[] layouts = {R.layout.fragment_eth_list, R.layout.fragment_eth_detail,
				R.layout.eth_screen_receive, R.layout.eth_screen_nodes,
				R.layout.eth_send_form, R.layout.eth_send_review,
				R.layout.eth_row_asset, R.layout.eth_row_warning,
				R.layout.eth_dialog_retype};
		for (int layout : layouts) {
			View root = LayoutInflater.from(a).inflate(layout,
					new FrameLayout(a), false);
			check(a, root, a.getResources().getResourceEntryName(layout));
		}
	}

	private static void check(FragmentActivity a, View v, String where) {
		if (v.getVisibility() == View.VISIBLE && (v instanceof ImageButton
				|| (v instanceof ImageView && v.isClickable()))) {
			CharSequence cd = v.getContentDescription();
			assertTrue(where + " icon without label",
					cd != null && cd.length() > 0);
		}
		if (v.isClickable() && v.getVisibility() == View.VISIBLE
				&& !(v instanceof TextInputLayout)
				&& !(v instanceof android.widget.EditText)) {
			ViewGroup.LayoutParams lp = v.getLayoutParams();
			int min = Math.max(v.getMinimumHeight(), lp != null
					&& lp.height > 0 ? lp.height : 0);
			if (v instanceof com.google.android.material.floatingactionbutton
					.FloatingActionButton) {
				v.measure(View.MeasureSpec.UNSPECIFIED,
						View.MeasureSpec.UNSPECIFIED);
				min = Math.max(min, v.getMeasuredHeight());
			}
			assertTrue(where + " small touch target "
					+ a.getResources().getResourceEntryName(v.getId()),
					min >= dp(a, 48) || v.getId() == View.NO_ID);
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				check(a, g.getChildAt(i), where);
			}
		}
	}

	private static int dp(FragmentActivity a, int v) {
		return Math.round(v * a.getResources().getDisplayMetrics().density);
	}
}
