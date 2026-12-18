package com.professor.zerion.android.vault.ui;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletSecretAskTest {

	private final Context ctx = ApplicationProvider.getApplicationContext();

	private String wrong(WalletSecretAsk ask, boolean pin, boolean throttled) {
		String text = ask.wrong(ctx, WalletCoin.ETH, pin, throttled);
		return text == null ? null : WalletSecretTextTest.plain(text);
	}

	@Test
	public void nothingAskedNamesNothing() {
		WalletSecretAsk ask = new WalletSecretAsk();
		assertNull(wrong(ask, true, false));
		assertNull(wrong(ask, false, true));
	}

	@Test
	public void aWrongWalletsSecretIsNamedByItsKind() {
		WalletSecretAsk ask = new WalletSecretAsk();
		ask.section();
		assertEquals("Wrong Ethereum wallets PIN.", wrong(ask, true, false));
		ask.section();
		assertEquals("Wrong Ethereum wallets password.",
				wrong(ask, false, false));
	}

	@Test
	public void aWrongWalletPasswordNamesTheWallet() {
		WalletSecretAsk ask = new WalletSecretAsk();
		ask.wallet("Savings");
		assertEquals("Wrong password of wallet Savings.",
				wrong(ask, true, false));
		ask.wallet("Savings");
		assertEquals("the attempt limit of the wallets secret says nothing "
						+ "about a wallet password",
				"Wrong password of wallet Savings.", wrong(ask, true, true));
		ask.wallet(null);
		assertEquals(ctx.getString(R.string.wallet_wrong_password),
				wrong(ask, true, false));
	}

	@Test
	public void aWrongEntryOnTwoFieldsNamesBothSecrets() {
		WalletSecretAsk ask = new WalletSecretAsk();
		ask.both("Savings");
		assertEquals("Wrong Ethereum wallets PIN or wrong password of wallet "
				+ "Savings.", wrong(ask, true, false));
		ask.both("Savings");
		assertEquals("Wrong Ethereum wallets password or wrong password of "
				+ "wallet Savings.", wrong(ask, false, false));
		ask.both(null);
		assertEquals("a wallet without a password asks one field only",
				"Wrong Ethereum wallets PIN.", wrong(ask, true, false));
	}

	@Test
	public void atTheAttemptLimitTheEntryIsNotCalledWrong() {
		WalletSecretAsk ask = new WalletSecretAsk();
		ask.section();
		assertEquals(ctx.getString(R.string.wallet_auth_too_many),
				wrong(ask, true, true));
		ask.both("Savings");
		assertEquals(ctx.getString(R.string.wallet_auth_too_many),
				wrong(ask, false, true));
	}

	@Test
	public void whatWasAskedIsUsedOnce() {
		WalletSecretAsk ask = new WalletSecretAsk();
		ask.both("Savings");
		assertEquals("Wrong Ethereum wallets PIN or wrong password of wallet "
				+ "Savings.", wrong(ask, true, false));
		assertNull("a later error is not named after an earlier prompt",
				wrong(ask, true, false));
		ask.section();
		ask.forget();
		assertNull(wrong(ask, true, false));
	}
}
