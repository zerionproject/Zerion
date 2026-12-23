package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class EthPriceBoundsTest {

	private static final long T0 = 1_765_800_000_000L;
	private static final long MINUTE = 60_000L;
	private static final WalletBalanceCache.Asset ETH =
			WalletBalanceCache.Asset.ETH;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;
	private static final WalletBalanceCache.Asset USDC =
			WalletBalanceCache.Asset.USDC;
	private static final List<WalletBalanceCache.Asset> ALL =
			Arrays.asList(ETH, DAI, USDT, USDC);

	private static String ticker(String last) {
		return "{\"error\":[],\"result\":{\"PAIR\":{\"c\":[\"" + last
				+ "\",\"0.1\"]}}}";
	}

	private static EthPrice.Rates read(String... pairsAndPrices) {
		Map<String, String> answers = new HashMap<>();
		for (int i = 0; i < pairsAndPrices.length; i += 2) {
			answers.put(EthPrice.BASE_URL + pairsAndPrices[i],
					ticker(pairsAndPrices[i + 1]));
		}
		EthPrice.Rates r = EthPrice.fetch(answers::get, ALL);
		assertNotNull(r);
		return r;
	}

	@Test
	public void aStablecoinPriceInDollarsStaysNearOneDollar() {
		for (WalletBalanceCache.Asset a : new WalletBalanceCache.Asset[] {
				DAI, USDT, USDC}) {
			String n = a.name();
			assertNull(EthPrice.Rates.parse(n + ":USD:0.79").get(a, "USD"));
			assertNotNull(EthPrice.Rates.parse(n + ":USD:0.8").get(a, "USD"));
			assertNotNull(EthPrice.Rates.parse(n + ":USD:1.25").get(a, "USD"));
			assertNull(EthPrice.Rates.parse(n + ":USD:1.26").get(a, "USD"));
			assertNull(EthPrice.Rates.parse(n + ":USD:0.01").get(a, "USD"));
			assertNull(EthPrice.Rates.parse(n + ":USD:9").get(a, "USD"));
		}
		EthPrice.Rates r = read("ETHUSD", "3000", "DAIUSD", "0.05",
				"USDTUSD", "1.0004", "USDCUSD", "1.3");
		assertNull(r.get(DAI, "USD"));
		assertEquals(new BigDecimal("1.0004"), r.get(USDT, "USD"));
		assertNull(r.get(USDC, "USD"));
	}

	@Test
	public void aStablecoinPriceInEurosIsCheckedAfterConversion() {
		EthPrice.Rates r = read("ETHUSD", "3000", "ETHEUR", "2700",
				"DAIEUR", "0.9", "USDTEUR", "0.6", "USDCEUR", "1.2");
		assertEquals(new BigDecimal("0.9"), r.get(DAI, "EUR"));
		assertNull("0.6 EUR is 0.67 USD at this conversion",
				r.get(USDT, "EUR"));
		assertNull("1.2 EUR is 1.33 USD at this conversion",
				r.get(USDC, "EUR"));
		EthPrice.Rates edges = read("ETHUSD", "3000", "ETHEUR", "2700",
				"DAIEUR", "0.72", "USDTEUR", "1.125", "USDCEUR", "0.71");
		assertNotNull(edges.get(DAI, "EUR"));
		assertNotNull(edges.get(USDT, "EUR"));
		assertNull(edges.get(USDC, "EUR"));
	}

	@Test
	public void withoutAConversionAStablecoinHasNoEuroPrice() {
		EthPrice.Rates noEther = read("DAIUSD", "1", "DAIEUR", "0.9");
		assertNotNull(noEther.get(DAI, "USD"));
		assertNull(noEther.get(DAI, "EUR"));
		EthPrice.Rates oneSide = read("ETHUSD", "3000", "DAIEUR", "0.9");
		assertNull(oneSide.get(DAI, "EUR"));
		EthPrice.Rates oddConversion = read("ETHUSD", "3000", "ETHEUR",
				"900", "DAIEUR", "0.5");
		assertNull(oddConversion.get(DAI, "EUR"));
		EthPrice.Rates highConversion = read("ETHUSD", "1000", "ETHEUR",
				"1600", "DAIEUR", "1.6");
		assertNull(highConversion.get(DAI, "EUR"));
	}

	@Test
	public void aStoredEuroPriceOutsideTheWidestRangeIsDropped() {
		assertNull(EthPrice.Rates.parse("DAI:EUR:0.39").get(DAI, "EUR"));
		assertNotNull(EthPrice.Rates.parse("DAI:EUR:0.4").get(DAI, "EUR"));
		assertNotNull(EthPrice.Rates.parse("DAI:EUR:1.875").get(DAI, "EUR"));
		assertNull(EthPrice.Rates.parse("DAI:EUR:1.88").get(DAI, "EUR"));
	}

	@Test
	public void anEtherPriceFarFromTheLastOneIsHeldUntilConfirmed() {
		EthPrice.Rates first = EthPrice.Rates.parse(
				"ETH:USD:3000;ETH:EUR:2700;DAI:USD:1");
		EthPrice.Guarded a = EthPrice.guarded(first, "", null, 0, T0);
		assertEquals(new BigDecimal("3000"), a.rates.get(ETH, "USD"));
		EthPrice.Rates low = EthPrice.Rates.parse(
				"ETH:USD:30;ETH:EUR:2710;DAI:USD:1");
		EthPrice.Guarded b = EthPrice.guarded(low, a.guard, a.rates, T0,
				T0 + MINUTE);
		assertNull(b.rates.get(ETH, "USD"));
		assertNull(b.rates.fiatValue(ETH, java.math.BigInteger.TEN, "USD"));
		assertEquals(new BigDecimal("2710"), b.rates.get(ETH, "EUR"));
		assertEquals(BigDecimal.ONE, b.rates.get(DAI, "USD"));
		EthPrice.Guarded early = EthPrice.guarded(low, b.guard, b.rates,
				T0 + MINUTE, T0 + 5 * MINUTE);
		assertNull(early.rates.get(ETH, "USD"));
		EthPrice.Guarded confirmed = EthPrice.guarded(low, early.guard,
				early.rates, T0 + 5 * MINUTE, T0 + 11 * MINUTE);
		assertEquals(new BigDecimal("30"), confirmed.rates.get(ETH, "USD"));
	}

	@Test
	public void aPriceStoredByAnOlderVersionCountsAsTheLastAcceptedOne() {
		EthPrice.Rates stored = EthPrice.Rates.parse("ETH:USD:3000");
		EthPrice.Rates low = EthPrice.Rates.parse("ETH:USD:30");
		assertNull(EthPrice.guarded(low, "", stored, T0, T0 + MINUTE).rates
				.get(ETH, "USD"));
		assertNotNull(EthPrice.guarded(low, "", stored, T0,
				T0 + 25L * 60L * MINUTE).rates.get(ETH, "USD"));
		assertNotNull(EthPrice.guarded(EthPrice.Rates.parse("ETH:USD:3600"),
				"", stored, T0, T0 + MINUTE).rates.get(ETH, "USD"));
	}

	@Test
	public void theSettingsKeepTheGuardAndShowNoHeldPrice() {
		EthFakeStore store = new EthFakeStore();
		EthSettings settings = new EthSettings(store);
		EthPrice.Rates shown = settings.saveRates(EthPrice.Rates.parse(
				"ETH:USD:3000;DAI:USD:1"), T0);
		assertEquals(new BigDecimal("3000"), shown.get(ETH, "USD"));
		EthPrice.Rates held = settings.saveRates(EthPrice.Rates.parse(
				"ETH:USD:30;DAI:USD:1"), T0 + MINUTE);
		assertNull(held.get(ETH, "USD"));
		EthSettings.Cached cached = settings.cachedRates();
		assertNotNull(cached);
		assertEquals(T0 + MINUTE, cached.at);
		assertNull(cached.rates.get(ETH, "USD"));
		assertEquals(BigDecimal.ONE, cached.rates.get(DAI, "USD"));
		EthPrice.Rates confirmed = settings.saveRates(EthPrice.Rates.parse(
				"ETH:USD:30.5;DAI:USD:1"), T0 + 11 * MINUTE);
		assertEquals(new BigDecimal("30.5"), confirmed.get(ETH, "USD"));
	}
}
