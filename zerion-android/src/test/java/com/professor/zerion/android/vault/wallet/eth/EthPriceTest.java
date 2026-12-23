package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthPriceTest {

	private static String ticker(String key, String last) {
		return "{\"error\":[],\"result\":{\"" + key + "\":{\"c\":[\"" + last
				+ "\",\"0.1\"]}}}";
	}

	@Test
	public void parsesKrakenStrictly() {
		assertEquals(new BigDecimal("3021.55"),
				EthPrice.parseKrakenLast(ticker("XETHZUSD", "3021.55")));
		assertNull(EthPrice.parseKrakenLast("{\"error\":[\"EQuery\"],\"result\":{}}"));
		assertNull(EthPrice.parseKrakenLast(ticker("A", "1e3")));
		assertNull(EthPrice.parseKrakenLast(ticker("A", "-1")));
		assertNull(EthPrice.parseKrakenLast("{\"error\":[],\"error\":[]}"));
		assertNull(EthPrice.parseKrakenLast("not json"));
	}

	@Test
	public void fetchUsesOnePairPerAssetAndCurrencyAndDropsImplausible() {
		Map<String, String> answers = new HashMap<>();
		answers.put(EthPrice.BASE_URL + "ETHUSD", ticker("XETHZUSD", "3000"));
		answers.put(EthPrice.BASE_URL + "ETHEUR", ticker("XETHZEUR", "2800"));
		answers.put(EthPrice.BASE_URL + "DAIUSD", ticker("DAIUSD", "0.9998"));
		answers.put(EthPrice.BASE_URL + "USDTUSD", ticker("USDTZUSD", "40"));
		List<String> asked = new ArrayList<>();
		EthPrice.Rates r = EthPrice.fetch(url -> {
			asked.add(url);
			return answers.get(url);
		}, Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.DAI, WalletBalanceCache.Asset.USDT));
		assertNotNull(r);
		assertEquals(6, asked.size());
		for (String u : asked) {
			assertTrue(u.startsWith("https://api.kraken.com/0/public/Ticker?pair="));
		}
		assertEquals(new BigDecimal("3000"),
				r.get(WalletBalanceCache.Asset.ETH, "USD"));
		assertEquals(new BigDecimal("0.9998"),
				r.get(WalletBalanceCache.Asset.DAI, "USD"));
		assertNull(r.get(WalletBalanceCache.Asset.DAI, "EUR"));
		assertNull(r.get(WalletBalanceCache.Asset.USDT, "USD"));
		assertEquals(new BigDecimal("30.00"), r.fiatValue(
				WalletBalanceCache.Asset.ETH,
				new BigInteger("10000000000000000"), "USD"));
		assertNull(EthPrice.fetch(url -> null,
				Arrays.asList(WalletBalanceCache.Asset.ETH)));
		assertNull(EthPrice.fetch(url -> {
			throw new IllegalStateException();
		}, Arrays.asList(WalletBalanceCache.Asset.ETH)));
	}

	@Test
	public void usdcIsPricedThroughItsOwnPairs() {
		Map<String, String> answers = new HashMap<>();
		answers.put(EthPrice.BASE_URL + "USDCUSD", ticker("USDCUSD", "0.9999"));
		answers.put(EthPrice.BASE_URL + "USDCEUR", ticker("USDCEUR", "0.92"));
		answers.put(EthPrice.BASE_URL + "USDTUSD", ticker("USDTZUSD", "0.5"));
		answers.put(EthPrice.BASE_URL + "ETHUSD", ticker("XETHZUSD", "3000"));
		answers.put(EthPrice.BASE_URL + "ETHEUR", ticker("XETHZEUR", "2760"));
		List<String> asked = new ArrayList<>();
		EthPrice.Rates r = EthPrice.fetch(url -> {
			asked.add(url);
			return answers.get(url);
		}, Arrays.asList(WalletBalanceCache.Asset.ETH,
				WalletBalanceCache.Asset.USDC));
		assertNotNull(r);
		assertEquals(Arrays.asList(EthPrice.BASE_URL + "ETHUSD",
				EthPrice.BASE_URL + "ETHEUR", EthPrice.BASE_URL + "USDCUSD",
				EthPrice.BASE_URL + "USDCEUR"), asked);
		assertEquals(new BigDecimal("0.9999"),
				r.get(WalletBalanceCache.Asset.USDC, "USD"));
		assertEquals(new BigDecimal("0.92"),
				r.get(WalletBalanceCache.Asset.USDC, "EUR"));
		assertNull(r.get(WalletBalanceCache.Asset.USDT, "USD"));
		assertEquals(new BigDecimal("12.34"), r.fiatValue(
				WalletBalanceCache.Asset.USDC, BigInteger.valueOf(12_345_678),
				"USD"));
		assertEquals(r.serialize(),
				EthPrice.Rates.parse(r.serialize()).serialize());
		assertNotNull(EthPrice.Rates.parse(r.serialize()).get(
				WalletBalanceCache.Asset.USDC, "EUR"));

		answers.put(EthPrice.BASE_URL + "USDCUSD", ticker("USDCUSD", "40"));
		EthPrice.Rates off = EthPrice.fetch(answers::get,
				Arrays.asList(WalletBalanceCache.Asset.ETH,
						WalletBalanceCache.Asset.USDC));
		assertNotNull(off);
		assertNull(off.get(WalletBalanceCache.Asset.USDC, "USD"));
		assertNull(EthPrice.Rates.parse("USDC:USD:0.001").get(
				WalletBalanceCache.Asset.USDC, "USD"));
	}

	@Test
	public void cachedRatesIgnoreJunk() {
		EthPrice.Rates r = EthPrice.Rates.parse(
				"ETH:USD:2500;XYZ:USD:1;DAI:GBP:1;USDT:EUR:abc;DAI:USD:0.001");
		assertEquals(new BigDecimal("2500"),
				r.get(WalletBalanceCache.Asset.ETH, "USD"));
		assertNull(r.get(WalletBalanceCache.Asset.DAI, "USD"));
		assertNull(r.get(WalletBalanceCache.Asset.USDT, "EUR"));
		assertEquals("ETH:USD:2500", r.serialize());
		assertTrue(EthPrice.Rates.parse("").isEmpty());
	}
}
