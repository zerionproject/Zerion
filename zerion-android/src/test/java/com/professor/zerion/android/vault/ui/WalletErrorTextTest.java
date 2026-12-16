package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletErrorTextTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void everyWalletErrorHasATranslatedText() throws Exception {
		int checked = 0;
		for (Field f : BtcWallet.class.getFields()) {
			if (!f.getName().startsWith("ERR_")
					|| !Modifier.isStatic(f.getModifiers())) {
				continue;
			}
			assertTrue(f.getName(),
					VaultViewModel.hasWalletErrorText((String) f.get(null)));
			checked++;
		}
		assertTrue(checked >= 13);
	}

	@Test
	public void aKnownErrorIsShownInTheAppLanguage() {
		Context ctx = RuntimeEnvironment.getApplication();
		assertEquals(ctx.getString(R.string.wallet_err_insufficient),
				VaultViewModel.walletErrorText(ctx,
						new IOException(BtcWallet.ERR_INSUFFICIENT),
						R.string.wallet_send_failed));
		assertEquals(ctx.getString(R.string.wallet_err_invalid_address),
				VaultViewModel.walletErrorText(ctx,
						new IOException(BtcWallet.ERR_INVALID_ADDRESS),
						R.string.wallet_send_failed));
	}

	@Test
	public void aClosedWalletScanHasItsOwnNeutralText() {
		Context ctx = RuntimeEnvironment.getApplication();
		String closed = VaultViewModel.walletErrorText(ctx,
				new IOException(BtcWallet.ERR_WALLET_CLOSED),
				R.string.wallet_network_failed);
		assertEquals(ctx.getString(R.string.uw7_wallet_closed), closed);
		assertNotEquals(ctx.getString(R.string.uw6_plan_changed), closed);
		assertFalse(closed.contains("sent"));
		assertEquals(ctx.getString(R.string.uw6_plan_changed),
				VaultViewModel.walletErrorText(ctx,
						new IOException(BtcWallet.ERR_PLAN_CHANGED),
						R.string.wallet_send_failed));
		assertEquals(ctx.getString(R.string.uw6_pending_unreadable),
				VaultViewModel.walletErrorText(ctx,
						new IOException(BtcWallet.ERR_PENDING_UNREADABLE),
						R.string.wallet_send_failed));
		assertEquals(ctx.getString(R.string.uw5_send_not_recorded),
				VaultViewModel.walletErrorText(ctx,
						new IOException(BtcWallet.ERR_NOT_RECORDED),
						R.string.wallet_send_failed));
	}

	@Test
	public void aRefusedPaymentShowsOnlyOurOwnText() throws Exception {
		Context ctx = RuntimeEnvironment.getApplication();
		java.lang.reflect.Constructor<BtcWallet.PaymentRefusedException> make =
				BtcWallet.PaymentRefusedException.class.getDeclaredConstructor(
						boolean.class, Throwable.class);
		make.setAccessible(true);
		String serverText = "min relay fee not met, 110 < 141 <b>x</b>";
		String fee = VaultViewModel.walletErrorText(ctx,
				make.newInstance(true, new IOException(serverText)),
				R.string.wallet_send_failed);
		assertEquals(ctx.getString(R.string.uw9_send_fee_refused), fee);
		String other = VaultViewModel.walletErrorText(ctx,
				make.newInstance(false, new IOException("dust " + serverText)),
				R.string.wallet_send_failed);
		assertEquals(ctx.getString(R.string.uw9_send_refused), other);
		for (String shown : new String[]{fee, other}) {
			assertFalse(shown.contains("relay"));
			assertFalse(shown.contains("141"));
			assertFalse(shown.contains("dust"));
		}
	}

	@Test
	public void anUnknownErrorKeepsItsDetailAfterTheTranslatedText() {
		Context ctx = RuntimeEnvironment.getApplication();
		String detail = "Tor could not reach the server (rep=4)";
		assertEquals(ctx.getString(R.string.wallet_send_failed) + ": " + detail,
				VaultViewModel.walletErrorText(ctx, new IOException(detail),
						R.string.wallet_send_failed));
		assertEquals(ctx.getString(R.string.wallet_network_failed),
				VaultViewModel.walletErrorText(ctx, new IOException(),
						R.string.wallet_network_failed));
	}
}
