package com.professor.zerion.android.vault.ui;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AmountRowTest {

	@Test
	public void percentagesRoundDownToTheSmallestUnitAndTheShownPrecision() {
		BigInteger eth = new BigInteger("1234567891234567891");
		assertEquals(new BigInteger("308641970000000000"),
				AmountRow.percentOf(eth, 25, 18, EthSendAmount.shownDecimals(
						WalletBalanceCache.Asset.ETH)));
		assertEquals(new BigInteger("617283945617283945"),
				AmountRow.percentOf(eth, 50, 18, 18));
		assertEquals(new BigInteger("925925910000000000"),
				AmountRow.percentOf(eth, 75, 18, 8));

		BigInteger usdt = BigInteger.valueOf(7_333_333L);
		assertEquals(6, EthSendAmount.shownDecimals(
				WalletBalanceCache.Asset.USDT));
		assertEquals(BigInteger.valueOf(1_833_333L),
				AmountRow.percentOf(usdt, 25, 6, 6));
		assertEquals(BigInteger.valueOf(5_499_999L),
				AmountRow.percentOf(usdt, 75, 6, 6));

		BigInteger sats = BigInteger.valueOf(99_999L);
		assertEquals(BigInteger.valueOf(24_999L),
				AmountRow.percentOf(sats, 25, 8, 8));
		assertEquals(BigInteger.valueOf(49_999L),
				AmountRow.percentOf(sats, 50, 8, 8));
		assertEquals(BigInteger.valueOf(74_999L),
				AmountRow.percentOf(sats, 75, 8, 8));

		BigInteger pico = BigInteger.valueOf(1_000_000_000_003L);
		assertEquals(BigInteger.valueOf(250_000_000_000L),
				AmountRow.percentOf(pico, 25, 12, 12));
		assertEquals(BigInteger.valueOf(750_000_000_002L),
				AmountRow.percentOf(pico, 75, 12, 12));

		assertEquals(BigInteger.ZERO, AmountRow.percentOf(BigInteger.ONE, 25,
				18, 8));
		assertEquals(BigInteger.ZERO, AmountRow.percentOf(BigInteger.ZERO, 50,
				18, 8));
	}

	@Test
	public void aTypedFiatAmountConvertsDownToTheCoinAtTheShownPrice() {
		BigDecimal price = new BigDecimal("3000");
		assertEquals(new BigInteger("33333333333333333"),
				AmountRow.coinFromFiat("100", price, 18));
		assertEquals(BigInteger.valueOf(3_333_333L),
				AmountRow.coinFromFiat("100", price, 8));
		assertNull(AmountRow.coinFromFiat("1.234", price, 18));
		assertNull(AmountRow.coinFromFiat("0", price, 18));
		assertNull(AmountRow.coinFromFiat("abc", price, 18));
		assertEquals(new BigDecimal("99.99"), AmountRow.fiatOf(
				new BigInteger("33333333333333333"), 18, price));

		AmountRow.Units units = new AmountRow.Units(18, 8);
		assertFalse(units.canSwitch());
		assertEquals("1.5", units.switchText("1.5"));
		assertFalse(units.fiat());
		assertFalse(units.price(price, "EUR"));
		assertTrue(units.canSwitch());
		assertEquals("4500.00", units.switchText("1.5"));
		assertTrue(units.fiat());
		assertEquals(new BigInteger("500000000000000000"),
				units.atomic("1500"));
		assertEquals("1500.00", units.typedFiat("1500"));
		assertEquals("0.5", units.switchText("1500"));
		assertFalse(units.fiat());
		units.switchText("1");
		assertTrue(units.price(null, "EUR"));
		assertFalse(units.fiat());
	}
}
