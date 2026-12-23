package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.PriceGuard;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.StrictJson;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthPrice {

	public interface Fetcher {
		@Nullable
		String get(String url);
	}

	public static final String BASE_URL =
			"https://api.kraken.com/0/public/Ticker?pair=";

	private static final Pattern DECIMAL =
			Pattern.compile("[0-9]{1,15}(?:\\.[0-9]{1,12})?");
	static final BigDecimal ETH_MIN = BigDecimal.ONE;
	static final BigDecimal ETH_MAX = new BigDecimal(1_000_000);
	static final BigDecimal STABLE_MIN = new BigDecimal("0.8");
	static final BigDecimal STABLE_MAX = new BigDecimal("1.25");
	static final BigDecimal EUR_PER_USD_MIN = new BigDecimal("0.5");
	static final BigDecimal EUR_PER_USD_MAX = new BigDecimal("1.5");
	static final BigDecimal STABLE_EUR_MIN =
			STABLE_MIN.multiply(EUR_PER_USD_MIN);
	static final BigDecimal STABLE_EUR_MAX =
			STABLE_MAX.multiply(EUR_PER_USD_MAX);
	private static final int RATIO_SCALE = 12;

	public static String pair(WalletBalanceCache.Asset asset, String currency) {
		return asset.symbol + currency;
	}

	public static final class Rates {

		private final Map<WalletBalanceCache.Asset, BigDecimal> usd;
		private final Map<WalletBalanceCache.Asset, BigDecimal> eur;

		Rates(Map<WalletBalanceCache.Asset, BigDecimal> usd,
				Map<WalletBalanceCache.Asset, BigDecimal> eur) {
			this.usd = Collections.unmodifiableMap(clean(usd, "USD"));
			this.eur = Collections.unmodifiableMap(clean(eur, "EUR"));
		}

		private static Map<WalletBalanceCache.Asset, BigDecimal> clean(
				Map<WalletBalanceCache.Asset, BigDecimal> in, String currency) {
			Map<WalletBalanceCache.Asset, BigDecimal> out =
					new EnumMap<>(WalletBalanceCache.Asset.class);
			for (Map.Entry<WalletBalanceCache.Asset, BigDecimal> e
					: in.entrySet()) {
				if (plausible(e.getKey(), currency, e.getValue())) {
					out.put(e.getKey(), e.getValue());
				}
			}
			return out;
		}

		@Nullable
		public BigDecimal get(WalletBalanceCache.Asset asset, String currency) {
			if ("USD".equals(currency)) return usd.get(asset);
			if ("EUR".equals(currency)) return eur.get(asset);
			return null;
		}

		public boolean isEmpty() {
			return usd.isEmpty() && eur.isEmpty();
		}

		@Nullable
		public BigDecimal fiatValue(WalletBalanceCache.Asset asset,
				BigInteger atomic, String currency) {
			BigDecimal rate = get(asset, currency);
			if (rate == null) return null;
			return new BigDecimal(atomic).movePointLeft(asset.decimals)
					.multiply(rate).setScale(2, RoundingMode.DOWN);
		}

		public String serialize() {
			StringBuilder sb = new StringBuilder();
			append(sb, "USD", usd);
			append(sb, "EUR", eur);
			return sb.toString();
		}

		private static void append(StringBuilder sb, String currency,
				Map<WalletBalanceCache.Asset, BigDecimal> m) {
			for (Map.Entry<WalletBalanceCache.Asset, BigDecimal> e
					: m.entrySet()) {
				if (sb.length() > 0) sb.append(';');
				sb.append(e.getKey().name()).append(':').append(currency)
						.append(':').append(e.getValue().toPlainString());
			}
		}

		public static Rates parse(String text) {
			Map<WalletBalanceCache.Asset, BigDecimal> usd =
					new EnumMap<>(WalletBalanceCache.Asset.class);
			Map<WalletBalanceCache.Asset, BigDecimal> eur =
					new EnumMap<>(WalletBalanceCache.Asset.class);
			if (!text.isEmpty()) {
				for (String part : text.split(";", -1)) {
					String[] f = part.split(":", -1);
					if (f.length != 3 || !DECIMAL.matcher(f[2]).matches()) {
						continue;
					}
					WalletBalanceCache.Asset a;
					try {
						a = WalletBalanceCache.Asset.valueOf(f[0]);
					} catch (IllegalArgumentException e) {
						continue;
					}
					if ("USD".equals(f[1])) usd.put(a, new BigDecimal(f[2]));
					else if ("EUR".equals(f[1])) eur.put(a, new BigDecimal(f[2]));
				}
			}
			return new Rates(usd, eur);
		}
	}

	private EthPrice() {
	}

	static boolean plausible(WalletBalanceCache.Asset asset, String currency,
			BigDecimal price) {
		if (asset == WalletBalanceCache.Asset.ETH) {
			return price.compareTo(ETH_MIN) >= 0 && price.compareTo(ETH_MAX) <= 0;
		}
		if ("EUR".equals(currency)) {
			return price.compareTo(STABLE_EUR_MIN) >= 0
					&& price.compareTo(STABLE_EUR_MAX) <= 0;
		}
		return price.compareTo(STABLE_MIN) >= 0
				&& price.compareTo(STABLE_MAX) <= 0;
	}

	@Nullable
	static BigDecimal eurPerUsd(Map<WalletBalanceCache.Asset, BigDecimal> usd,
			Map<WalletBalanceCache.Asset, BigDecimal> eur) {
		BigDecimal u = usd.get(WalletBalanceCache.Asset.ETH);
		BigDecimal e = eur.get(WalletBalanceCache.Asset.ETH);
		if (u == null || e == null
				|| !plausible(WalletBalanceCache.Asset.ETH, "USD", u)
				|| !plausible(WalletBalanceCache.Asset.ETH, "EUR", e)) {
			return null;
		}
		BigDecimal ratio = e.divide(u, RATIO_SCALE, RoundingMode.HALF_EVEN);
		return ratio.compareTo(EUR_PER_USD_MIN) >= 0
				&& ratio.compareTo(EUR_PER_USD_MAX) <= 0 ? ratio : null;
	}

	static void dropUnconvertedStables(
			Map<WalletBalanceCache.Asset, BigDecimal> usd,
			Map<WalletBalanceCache.Asset, BigDecimal> eur) {
		BigDecimal ratio = eurPerUsd(usd, eur);
		java.util.Iterator<Map.Entry<WalletBalanceCache.Asset, BigDecimal>> it =
				eur.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<WalletBalanceCache.Asset, BigDecimal> en = it.next();
			if (en.getKey() == WalletBalanceCache.Asset.ETH) continue;
			if (ratio == null) {
				it.remove();
				continue;
			}
			BigDecimal inUsd = en.getValue().divide(ratio, RATIO_SCALE,
					RoundingMode.HALF_EVEN);
			if (inUsd.compareTo(STABLE_MIN) < 0
					|| inUsd.compareTo(STABLE_MAX) > 0) {
				it.remove();
			}
		}
	}

	public static final class Guarded {

		public final Rates rates;
		public final String guard;

		Guarded(Rates rates, String guard) {
			this.rates = rates;
			this.guard = guard;
		}
	}

	public static Guarded guarded(Rates read, String guardText,
			@Nullable Rates cached, long cachedAt, long now) {
		PriceGuard guard = PriceGuard.parse(guardText);
		Map<WalletBalanceCache.Asset, BigDecimal> usd =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		Map<WalletBalanceCache.Asset, BigDecimal> eur =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		usd.putAll(read.usd);
		eur.putAll(read.eur);
		hold(guard, "USD", usd, cached, cachedAt, now);
		hold(guard, "EUR", eur, cached, cachedAt, now);
		return new Guarded(new Rates(usd, eur), guard.serialize());
	}

	private static void hold(PriceGuard guard, String currency,
			Map<WalletBalanceCache.Asset, BigDecimal> prices,
			@Nullable Rates cached, long cachedAt, long now) {
		BigDecimal price = prices.get(WalletBalanceCache.Asset.ETH);
		if (price == null) return;
		BigDecimal known = cached == null ? null
				: cached.get(WalletBalanceCache.Asset.ETH, currency);
		if (known != null) guard.seed(currency, known.doubleValue(), cachedAt);
		if (!guard.offer(currency, price.doubleValue(), now)) {
			prices.remove(WalletBalanceCache.Asset.ETH);
		}
	}

	@Nullable
	public static Rates fetch(Fetcher fetcher,
			List<WalletBalanceCache.Asset> assets) {
		Map<WalletBalanceCache.Asset, BigDecimal> usd =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		Map<WalletBalanceCache.Asset, BigDecimal> eur =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (WalletBalanceCache.Asset a : assets) {
			BigDecimal u = last(fetcher, pair(a, "USD"));
			if (u != null) usd.put(a, u);
			BigDecimal e = last(fetcher, pair(a, "EUR"));
			if (e != null) eur.put(a, e);
		}
		dropUnconvertedStables(usd, eur);
		Rates r = new Rates(usd, eur);
		return r.isEmpty() ? null : r;
	}

	@Nullable
	private static BigDecimal last(Fetcher fetcher, String pair) {
		String body;
		try {
			body = fetcher.get(BASE_URL + pair);
		} catch (RuntimeException e) {
			return null;
		}
		return body == null ? null : parseKrakenLast(body);
	}

	@Nullable
	static BigDecimal parseKrakenLast(String body) {
		try {
			Map<String, Object> root =
					StrictJson.object(StrictJson.parse(body));
			if (!StrictJson.array(root.get("error")).isEmpty()) return null;
			Map<String, Object> result = StrictJson.object(root.get("result"));
			if (result.size() != 1) return null;
			List<Object> last = StrictJson.array(StrictJson.object(
					result.values().iterator().next()).get("c"));
			if (last.isEmpty()) return null;
			String price = StrictJson.string(last.get(0));
			if (!DECIMAL.matcher(price).matches()) return null;
			BigDecimal v = new BigDecimal(price);
			return v.signum() > 0 ? v : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}
}
