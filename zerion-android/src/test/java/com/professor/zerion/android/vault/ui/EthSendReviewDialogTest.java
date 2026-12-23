package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.eth.Erc20Calls;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthTx;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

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
public class EthSendReviewDialogTest {

	private static final EthAddress OWN =
			EthAddress.parse("0x9858EfFD232B4033E47d90003D41EC34EcaEda94");
	private static final EthAddress DEST =
			EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
	private static final BigInteger GWEI = EthSendPlan.GWEI;
	private static final BigInteger HALF_ETH =
			new BigInteger("500000000000000000");

	private static final class Recorder implements EthSendReviewDialog.Host {
		final List<String> credentials = new ArrayList<>();
		final List<String> passwords = new ArrayList<>();
		int cancelled;

		@Override
		public void authorize(char[] credential, char[] walletPassword) {
			credentials.add(new String(credential));
			passwords.add(walletPassword == null ? null
					: new String(walletPassword));
		}

		@Override
		public void cancelled() {
			cancelled++;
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

	private static EthTx tx(EthAddress to, BigInteger value, byte[] data,
			BigInteger gas) {
		return EthTx.mainnet(BigInteger.valueOf(3), GWEI,
				GWEI.multiply(BigInteger.valueOf(30)), gas, to, value, data);
	}

	static EthSendPlan ethPlan(EthSendPlan.Warning... warnings)
			throws Exception {
		EnumSet<EthSendPlan.Warning> w =
				EnumSet.noneOf(EthSendPlan.Warning.class);
		Collections.addAll(w, warnings);
		return EthSendPlan.create("w", OWN, EthSendPlan.Purpose.ETH_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.ETH_TRANSFER, tx(DEST, HALF_ETH,
						new byte[0], EthSendPlan.GAS_PLAIN), null, DEST,
						HALF_ETH, false)), null, null, null, w, GWEI);
	}

	private static EthSendPlan usdtPlan() throws Exception {
		BigInteger amount = BigInteger.valueOf(7_000_000);
		return EthSendPlan.create("w", OWN, EthSendPlan.Purpose.TOKEN_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.TOKEN_TRANSFER, tx(EthTokens.USDT.contract,
						BigInteger.ZERO, Erc20Calls.transfer(DEST, amount),
						BigInteger.valueOf(60_000)), EthTokens.USDT, DEST, amount,
						false)), null, null, null,
				EnumSet.noneOf(EthSendPlan.Warning.class), GWEI);
	}

	private static EthSendReviewDialog open(FragmentActivity a,
			EthSendPlan plan, boolean password, String pasted,
			String clipboard, Recorder r) {
		EthSendReviewDialog d = EthSendReviewDialog.open(a, plan, "Main", password,
				false, pasted, () -> clipboard, r);
		d.dialog.show();
		idle();
		return d;
	}

	private static String text(Dialog d, int id) {
		return ((TextView) d.findViewById(id)).getText().toString();
	}

	@Test
	public void theReviewShowsEveryFieldAndEveryWarning() throws Exception {
		FragmentActivity a = host();
		EthSendPlan plan = ethPlan(EthSendPlan.Warning.NO_CHECKSUM,
				EthSendPlan.Warning.PREVIOUS_PENDING,
				EthSendPlan.Warning.FEE_SOURCES_DISAGREE);
		EthSendReviewDialog d = open(a, plan, false, null, null, new Recorder());
		assertTrue(SecureDialogs.isProtected(d.dialog.getWindow()));
		assertEquals("0.5 ETH", text(d.dialog, R.id.eth_review_amount));
		assertEquals(EthText.emphasised(DEST).toString(),
				text(d.dialog, R.id.eth_review_to));
		assertEquals(EthText.grouped(DEST), d.dialog.findViewById(
				R.id.eth_review_to).getContentDescription().toString());
		assertEquals(View.GONE, d.dialog.findViewById(
				R.id.eth_review_token_row).getVisibility());
		LinearLayout rows = d.dialog.findViewById(R.id.eth_review_rows);
		assertEquals(4, rows.getChildCount());
		List<String> labels = new ArrayList<>();
		List<String> values = new ArrayList<>();
		for (int i = 0; i < rows.getChildCount(); i++) {
			labels.add(((TextView) rows.getChildAt(i).findViewById(
					R.id.vt_status_label)).getText().toString());
			values.add(((TextView) rows.getChildAt(i).findViewById(
					R.id.vt_status_value)).getText().toString());
		}
		assertEquals(a.getString(R.string.eth_review_fee_expected),
				labels.get(0));
		assertEquals(EthText.amount(
				com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.Asset.ETH, plan.expectedFee()), values.get(0));
		assertEquals(a.getString(R.string.eth_review_fee_cap), labels.get(1));
		assertEquals(EthText.amount(
				com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.Asset.ETH, plan.feeCap()), values.get(1));
		assertEquals(a.getString(R.string.eth_review_most_total),
				labels.get(2));
		assertEquals("3", values.get(3));
		LinearLayout warnings = d.warnings;
		assertEquals(3, warnings.getChildCount());
		List<String> shown = new ArrayList<>();
		for (int i = 0; i < warnings.getChildCount(); i++) {
			shown.add(((TextView) warnings.getChildAt(i)).getText().toString());
		}
		assertTrue(shown.contains(a.getString(R.string.eth_warning_no_checksum)));
		assertTrue(shown.contains(a.getString(
				R.string.eth_warning_previous_pending)));
		assertTrue(shown.contains(a.getString(
				R.string.eth_warning_fee_disagree)));
		assertEquals(View.GONE, d.highFee.getVisibility());
		assertEquals(View.GONE, d.passwordLayout.getVisibility());
	}

	@Test
	public void aTokenReviewShowsTheTokenContract() throws Exception {
		FragmentActivity a = host();
		EthSendReviewDialog d = open(a, usdtPlan(), true, null, null,
				new Recorder());
		assertEquals("7 USDT", text(d.dialog, R.id.eth_review_amount));
		assertEquals(View.VISIBLE, d.dialog.findViewById(
				R.id.eth_review_token_row).getVisibility());
		assertEquals(a.getString(R.string.eth_review_token_line, "USDT",
				EthText.grouped(EthTokens.USDT.contract)),
				text(d.dialog, R.id.eth_review_token_contract));
		LinearLayout rows = d.dialog.findViewById(R.id.eth_review_rows);
		assertEquals(3, rows.getChildCount());
		assertEquals(View.VISIBLE, d.passwordLayout.getVisibility());
	}

	@Test
	@Config(sdk = 30)
	public void aPartlyCoveredConfirmSendsNothingAndTheOtherButtonsWork()
			throws Exception {
		int partly = android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED;
		FragmentActivity a = host();
		Recorder r = new Recorder();
		EthSendReviewDialog d = open(a, ethPlan(), false, null, null, r);
		d.credential.setText("2468");
		com.professor.zerion.android.widget.TapSafeFrameLayoutTest.tap(
				d.confirm, partly);
		assertTrue(r.credentials.isEmpty());
		assertTrue(d.dialog.isShowing());
		com.professor.zerion.android.widget.TapSafeFrameLayoutTest.tap(
				d.confirm, 0);
		assertEquals(Collections.singletonList("2468"), r.credentials);

		Recorder second = new Recorder();
		EthSendReviewDialog again =
				open(a, ethPlan(), false, null, null, second);
		com.professor.zerion.android.widget.TapSafeFrameLayoutTest.tap(
				again.edit, partly);
		assertEquals(1, second.cancelled);
		assertFalse(again.dialog.isShowing());
	}

	@Test
	public void aHighFeeNeedsItsOwnConfirmation() throws Exception {
		FragmentActivity a = host();
		Recorder r = new Recorder();
		EthSendReviewDialog d = open(a,
				ethPlan(EthSendPlan.Warning.HIGH_FEE_RATIO), false, null, null,
				r);
		assertEquals(View.VISIBLE, d.highFee.getVisibility());
		d.credential.setText("2468");
		d.confirm.performClick();
		idle();
		assertTrue(r.credentials.isEmpty());
		assertTrue(d.dialog.isShowing());
		assertNotNull(d.highFee.getError());
		d.highFee.setChecked(true);
		d.confirm.performClick();
		idle();
		assertEquals(Collections.singletonList("2468"), r.credentials);
		assertEquals(Collections.singletonList((String) null), r.passwords);
		assertFalse(d.dialog.isShowing());
		assertEquals("", d.credential.getText().toString());
	}

	@Test
	public void bothSecretsAreNeededBeforeAnything() throws Exception {
		FragmentActivity a = host();
		Recorder r = new Recorder();
		EthSendReviewDialog d = open(a, ethPlan(), true, null, null, r);
		d.confirm.performClick();
		idle();
		assertTrue(r.credentials.isEmpty());
		assertNotNull(d.credentialLayout.getError());
		d.credential.setText("2468");
		d.confirm.performClick();
		idle();
		assertTrue(r.credentials.isEmpty());
		assertNotNull(d.passwordLayout.getError());
		d.walletPassword.setText("wallet pass");
		d.confirm.performClick();
		idle();
		assertEquals(Collections.singletonList("2468"), r.credentials);
		assertEquals(Collections.singletonList("wallet pass"), r.passwords);
	}

	@Test
	public void aChangedClipboardStopsTheSendUntilConfirmed() throws Exception {
		FragmentActivity a = host();
		Recorder r = new Recorder();
		String typed = DEST.toChecksumString();
		EthSendReviewDialog d = open(a, ethPlan(), false, typed,
				"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAee", r);
		d.credential.setText("2468");
		d.confirm.performClick();
		idle();
		assertTrue(r.credentials.isEmpty());
		AlertDialog warning = d.clipboardWarning;
		assertNotNull(warning);
		assertTrue(warning.isShowing());
		warning.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertEquals(Collections.singletonList("2468"), r.credentials);
	}

	@Test
	public void closingTheReviewClosesTheClipboardWarningAndSendsNothing()
			throws Exception {
		FragmentActivity a = host();
		Recorder r = new Recorder();
		String typed = DEST.toChecksumString();
		EthSendReviewDialog d = open(a, ethPlan(), true, typed,
				"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAee", r);
		d.credential.setText("2468");
		d.walletPassword.setText("wallet pass");
		d.confirm.performClick();
		idle();
		AlertDialog warning = d.clipboardWarning;
		assertNotNull(warning);
		assertTrue(warning.isShowing());
		assertTrue(d.isOpen());
		d.close();
		idle();
		assertFalse(d.isOpen());
		assertFalse(warning.isShowing());
		assertNull(d.clipboardWarning);
		assertFalse(d.dialog.isShowing());
		warning.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		d.dialog.cancel();
		d.confirm.performClick();
		idle();
		assertTrue(r.credentials.isEmpty());
		assertEquals(0, r.cancelled);
	}

	@Test
	public void aCancelledReviewReportsOnceAndNeverSends() throws Exception {
		FragmentActivity a = host();
		Recorder r = new Recorder();
		EthSendReviewDialog d = open(a, ethPlan(), false, null, null, r);
		d.credential.setText("2468");
		d.dialog.cancel();
		d.dialog.cancel();
		idle();
		assertEquals(1, r.cancelled);
		assertFalse(d.isOpen());
		d.credential.setText("2468");
		d.confirm.performClick();
		idle();
		assertTrue(r.credentials.isEmpty());
	}

	@Test
	public void onlyASendFromTheFormCarriesThePastedAddress() throws Exception {
		assertTrue(EthWalletDetailFragment.fromSendForm(ethPlan()));
		assertTrue(EthWalletDetailFragment.fromSendForm(usdtPlan()));
		EthSendPlan speedUp = EthSendPlan.create("w", OWN,
				EthSendPlan.Purpose.SPEED_UP, Collections.singletonList(
						new EthSendPlan.Step(EthJournal.Kind.ETH_TRANSFER,
								tx(DEST, HALF_ETH, new byte[0],
										EthSendPlan.GAS_PLAIN), null, DEST,
								HALF_ETH, false)), new byte[32], null, null,
				EnumSet.noneOf(EthSendPlan.Warning.class), GWEI);
		assertFalse(EthWalletDetailFragment.fromSendForm(speedUp));
	}

	@Test
	public void anUnchangedClipboardSendsWithoutAWarning() throws Exception {
		FragmentActivity a = host();
		Recorder r = new Recorder();
		String typed = DEST.toChecksumString();
		EthSendReviewDialog d = open(a, ethPlan(), false, typed, typed, r);
		d.credential.setText("2468");
		d.confirm.performClick();
		idle();
		assertNull(d.clipboardWarning);
		assertEquals(Collections.singletonList("2468"), r.credentials);
	}

	@Test
	public void editingClearsTheSecretsAndSendsNothing() throws Exception {
		FragmentActivity a = host();
		Recorder r = new Recorder();
		EthSendReviewDialog d = open(a, ethPlan(), true, null, null, r);
		d.credential.setText("2468");
		d.walletPassword.setText("wallet pass");
		d.edit.performClick();
		idle();
		assertEquals(1, r.cancelled);
		assertTrue(r.credentials.isEmpty());
		assertEquals("", d.credential.getText().toString());
		assertEquals("", d.walletPassword.getText().toString());
	}

	@Test
	public void theLookalikeCheckNeedsTheLastEightCharacters() {
		FragmentActivity a = host();
		List<String> typed = new ArrayList<>();
		AlertDialog d = EthSendReviewDialog.confirmLookalike(a, typed::add);
		idle();
		assertTrue(SecureDialogs.isProtected(d.getWindow()));
		TextView field = d.findViewById(R.id.eth_retype_field);
		field.setText("1beaed");
		d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertTrue(typed.isEmpty());
		assertTrue(d.isShowing());
		field.setText("1BeAexyz");
		d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertTrue(typed.isEmpty());
		field.setText("Ef1BeAed");
		d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertEquals(Collections.singletonList("ef1beaed"), typed);
		assertFalse(d.isShowing());
	}

	@Test
	public void theChecksumAndContractQuestionsNeedAnAnswer() {
		FragmentActivity a = host();
		int[] runs = {0};
		AlertDialog plain = EthSendReviewDialog.confirmNoChecksum(a, DEST,
				() -> runs[0]++);
		idle();
		assertTrue(SecureDialogs.isProtected(plain.getWindow()));
		TextView message = plain.findViewById(android.R.id.message);
		assertTrue(message.getText().toString().contains(
				EthText.grouped(DEST)));
		plain.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertEquals(0, runs[0]);
		AlertDialog contract = EthSendReviewDialog.confirmContract(a,
				() -> runs[0]++);
		idle();
		contract.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertEquals(1, runs[0]);
	}

	private static String plain(CharSequence text) {
		return WalletSecretTextTest.plain(text);
	}

	private static String hint(Dialog d, int id) {
		return plain(((com.google.android.material.textfield.TextInputLayout)
				d.findViewById(id)).getHint());
	}

	private static String error(Dialog d, int id) {
		CharSequence e = ((com.google.android.material.textfield
				.TextInputLayout) d.findViewById(id)).getError();
		return e == null ? null : plain(e);
	}

	@Test
	public void theReviewNamesTheWalletsSecretAndThePasswordOfThisWallet()
			throws Exception {
		String hebrew = "\u05DB\u05E1\u05E3 \u05E9\u05DC\u05D9";
		for (String name : new String[] {"My daily wallet", hebrew}) {
			for (boolean pin : new boolean[] {true, false}) {
				FragmentActivity a = host();
				Recorder r = new Recorder();
				EthSendReviewDialog d = EthSendReviewDialog.open(a, ethPlan(),
						name, true, pin, null, () -> null, r);
				d.dialog.show();
				idle();
				String kind = pin ? "PIN" : "password";
				assertEquals("Ethereum wallets " + kind,
						hint(d.dialog, R.id.eth_til_credential));
				assertEquals("This unlocks all your Ethereum wallets. It is "
								+ "not the password of one wallet and not the "
								+ "vault password.",
						text(d.dialog, R.id.eth_review_credential_helper));
				assertEquals("Password of wallet " + name,
						hint(d.dialog, R.id.eth_til_wallet_password));
				assertEquals(View.VISIBLE, d.dialog.findViewById(
						R.id.eth_review_password_helper).getVisibility());
				assertEquals("The password you set for this wallet. It is "
								+ "not the Ethereum wallets PIN or password "
								+ "and not the vault password.",
						text(d.dialog, R.id.eth_review_password_helper));
				d.confirm.performClick();
				idle();
				assertEquals("Enter the Ethereum wallets " + kind + ".",
						error(d.dialog, R.id.eth_til_credential));
				assertNull(error(d.dialog, R.id.eth_til_wallet_password));
				d.credential.setText("1357");
				d.confirm.performClick();
				idle();
				assertNull(error(d.dialog, R.id.eth_til_credential));
				assertEquals("Enter the password of wallet " + name + ".",
						error(d.dialog, R.id.eth_til_wallet_password));
				assertTrue(r.credentials.isEmpty());
				d.walletPassword.setText("wallet pass");
				d.confirm.performClick();
				idle();
				assertEquals(Collections.singletonList("1357"), r.credentials);
				assertEquals(Collections.singletonList("wallet pass"),
						r.passwords);
			}
		}
	}

	@Test
	public void aWalletWithoutAPasswordShowsOnlyTheWalletsSecret()
			throws Exception {
		FragmentActivity a = host();
		EthSendReviewDialog d = EthSendReviewDialog.open(a, ethPlan(), "Main",
				false, true, null, () -> null, new Recorder());
		d.dialog.show();
		idle();
		assertEquals("Ethereum wallets PIN",
				hint(d.dialog, R.id.eth_til_credential));
		assertEquals(View.GONE, d.dialog.findViewById(
				R.id.eth_til_wallet_password).getVisibility());
		assertEquals(View.GONE, d.dialog.findViewById(
				R.id.eth_review_password_helper).getVisibility());
	}
}
