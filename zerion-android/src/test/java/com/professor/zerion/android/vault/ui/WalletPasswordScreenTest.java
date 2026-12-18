package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletPasswordScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static EditText field(WalletPasswordScreen s, int id) {
		return s.dialog.findViewById(id);
	}

	private static CharSequence error(WalletPasswordScreen s, int id) {
		return ((TextInputLayout) s.dialog.findViewById(id)).getError();
	}

	private static void tap(WalletPasswordScreen s) {
		s.dialog.findViewById(R.id.uw_pw_primary).performClick();
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void theScreenIsProtectedFromScreenshots() {
		WalletPasswordScreen s = WalletPasswordScreen.forWallet(host(),
				WalletCoin.BTC, "Daily", "Daily", "",
				R.string.uw_wallet_open).show();
		int flags = s.dialog.getWindow().getAttributes().flags;
		assertTrue((flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
		s.dismiss();
	}

	@Test
	public void aPinSectionAsksForDigitsAndAPasswordSectionForText() {
		FragmentActivity a = host();
		WalletPasswordScreen pin = WalletPasswordScreen.forSection(a,
				WalletCoin.XMR, true, "Monero", "", R.string.uw_unlock).show();
		int type = field(pin, R.id.uw_pw_field).getInputType();
		assertEquals(InputType.TYPE_CLASS_NUMBER,
				type & InputType.TYPE_MASK_CLASS);
		assertEquals(InputType.TYPE_NUMBER_VARIATION_PASSWORD,
				type & InputType.TYPE_MASK_VARIATION);
		assertTrue(pin.usesPin());
		pin.dismiss();
		WalletPasswordScreen pw = WalletPasswordScreen.forSection(a,
				WalletCoin.BTC, false, "Bitcoin", "", R.string.uw_unlock).show();
		type = field(pw, R.id.uw_pw_field).getInputType();
		assertEquals(InputType.TYPE_CLASS_TEXT, type & InputType.TYPE_MASK_CLASS);
		assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD,
				type & InputType.TYPE_MASK_VARIATION);
		assertFalse(pw.usesPin());
		pw.dismiss();
	}

	@Test
	public void anEmptyEntryIsNotSubmitted() {
		List<char[]> got = new ArrayList<>();
		WalletPasswordScreen s = WalletPasswordScreen.forWallet(host(),
				WalletCoin.XMR, "Savings", "Savings", "",
				R.string.uw_wallet_open)
				.onSubmit(e -> got.add(e.password)).show();
		tap(s);
		assertTrue(got.isEmpty());
		assertEquals("Enter the password of wallet Savings.",
				error(s, R.id.uw_pw_field_layout).toString());
		s.dismiss();
	}

	@Test
	public void aSubmittedPasswordLeavesTheFieldEmpty() {
		List<char[]> got = new ArrayList<>();
		WalletPasswordScreen s = WalletPasswordScreen.forWallet(host(),
				WalletCoin.BTC, "Daily", "Daily", "",
				R.string.uw_wallet_open)
				.onSubmit(e -> got.add(e.password)).show();
		field(s, R.id.uw_pw_field).setText("secret");
		tap(s);
		assertEquals(1, got.size());
		assertArrayEquals("secret".toCharArray(), got.get(0));
		assertEquals(0, field(s, R.id.uw_pw_field).getText().length());
		assertTrue("the screen waits for the answer", s.isShowing());
		assertFalse(s.dialog.findViewById(R.id.uw_pw_primary).isEnabled());
		s.error("Incorrect password");
		assertTrue(s.dialog.findViewById(R.id.uw_pw_primary).isEnabled());
		assertEquals("Incorrect password",
				error(s, R.id.uw_pw_field_layout).toString());
		s.dismiss();
		assertFalse(s.isShowing());
	}

	@Test
	public void aNewCredentialMustBeLongEnoughAndConfirmed() {
		List<WalletPasswordScreen.Entry> got = new ArrayList<>();
		FragmentActivity a = host();
		WalletPasswordScreen s = WalletPasswordScreen.open(a)
				.newCredential(true).onSubmit(got::add).show();
		assertEquals(View.VISIBLE,
				s.dialog.findViewById(R.id.uw_pw_type).getVisibility());
		field(s, R.id.uw_pw_field).setText("123");
		field(s, R.id.uw_pw_confirm).setText("123");
		tap(s);
		assertTrue(got.isEmpty());
		assertEquals(a.getString(R.string.uw_too_short_pin),
				error(s, R.id.uw_pw_field_layout).toString());
		assertEquals(0, field(s, R.id.uw_pw_field).getText().length());
		assertEquals(0, field(s, R.id.uw_pw_confirm).getText().length());

		field(s, R.id.uw_pw_field).setText("1234");
		field(s, R.id.uw_pw_confirm).setText("4321");
		tap(s);
		assertTrue(got.isEmpty());
		assertEquals(a.getString(R.string.uw_mismatch),
				error(s, R.id.uw_pw_field_layout).toString());

		s.dialog.findViewById(R.id.uw_pw_type_password).performClick();
		assertFalse(s.usesPin());
		field(s, R.id.uw_pw_field).setText("abcde");
		field(s, R.id.uw_pw_confirm).setText("abcde");
		tap(s);
		assertTrue(got.isEmpty());
		assertEquals(a.getString(R.string.uw_too_short_password),
				error(s, R.id.uw_pw_field_layout).toString());

		field(s, R.id.uw_pw_field).setText("abcdef");
		field(s, R.id.uw_pw_confirm).setText("abcdef");
		tap(s);
		assertEquals(1, got.size());
		assertEquals(WalletPasswordScreen.TYPE_PASSWORD, got.get(0).type());
		assertArrayEquals("abcdef".toCharArray(), got.get(0).password);
		assertNull(got.get(0).current);
		got.get(0).wipe();
		assertArrayEquals(new char[6], got.get(0).password);
		s.dismiss();
	}

	@Test
	public void aChangeAsksForTheCurrentEntryFirst() {
		List<WalletPasswordScreen.Entry> got = new ArrayList<>();
		FragmentActivity a = host();
		WalletPasswordScreen s = WalletPasswordScreen.open(a)
				.askCurrent(R.string.uw_section_current_pin_hint, true)
				.newCredential(true).onSubmit(got::add).show();
		int type = field(s, R.id.uw_pw_current).getInputType();
		assertEquals(InputType.TYPE_CLASS_NUMBER,
				type & InputType.TYPE_MASK_CLASS);
		field(s, R.id.uw_pw_field).setText("2468");
		field(s, R.id.uw_pw_confirm).setText("2468");
		tap(s);
		assertTrue(got.isEmpty());
		field(s, R.id.uw_pw_current).setText("1357");
		field(s, R.id.uw_pw_field).setText("2468");
		field(s, R.id.uw_pw_confirm).setText("2468");
		tap(s);
		assertEquals(1, got.size());
		assertArrayEquals("1357".toCharArray(), got.get(0).current);
		assertArrayEquals("2468".toCharArray(), got.get(0).password);
		assertEquals(0, field(s, R.id.uw_pw_current).getText().length());
		s.dismiss();
	}

	@Test
	public void closingTheScreenClearsWhatWasTyped() {
		boolean[] closed = {false};
		WalletPasswordScreen s = WalletPasswordScreen.forWallet(host(),
				WalletCoin.BTC, "Daily", "Daily", "",
				R.string.uw_wallet_open)
				.onClose(() -> closed[0] = true).show();
		field(s, R.id.uw_pw_field).setText("typed");
		s.dialog.findViewById(R.id.uw_pw_back).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(closed[0]);
		assertEquals(0, field(s, R.id.uw_pw_field).getText().length());
	}

	@Test
	public void theWalletNameFieldIsRequiredWhenAsked() {
		List<WalletPasswordScreen.Entry> got = new ArrayList<>();
		FragmentActivity a = host();
		WalletPasswordScreen s = WalletPasswordScreen.forWallet(a,
				WalletCoin.XMR, "Savings", "Rename", "",
				R.string.uw_wallet_open)
				.extraField(R.string.uw_wallet_name_hint,
						InputType.TYPE_CLASS_TEXT, "", true)
				.onSubmit(got::add).show();
		field(s, R.id.uw_pw_field).setText("secret");
		tap(s);
		assertTrue(got.isEmpty());
		assertEquals(a.getString(R.string.uw_field_required),
				error(s, R.id.uw_pw_extra_layout).toString());
		s.extra().setText("  New name ");
		field(s, R.id.uw_pw_field).setText("secret");
		tap(s);
		assertEquals(1, got.size());
		assertEquals("New name", got.get(0).extra);
		s.dismiss();
	}
}
