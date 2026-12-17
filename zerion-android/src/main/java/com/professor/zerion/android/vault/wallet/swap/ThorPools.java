package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorPools {

	public static final String AVAILABLE = "Available";

	public static final class Pool {

		public final String asset;
		public final String status;
		public final BigInteger balanceAsset;
		@Nullable
		public final BigInteger torPrice;
		public final boolean tradingHalted;
		public final int decimals;

		Pool(String asset, String status, BigInteger balanceAsset,
				@Nullable BigInteger torPrice, boolean tradingHalted,
				int decimals) {
			this.asset = asset;
			this.status = status;
			this.balanceAsset = balanceAsset;
			this.torPrice = torPrice;
			this.tradingHalted = tradingHalted;
			this.decimals = decimals;
		}

		public boolean available() {
			return AVAILABLE.equals(status);
		}

		public boolean open() {
			return available() && !tradingHalted;
		}

		@Nullable
		public BigInteger liquidityUsd1e8() {
			BigInteger p = torPrice;
			if (p == null || p.signum() <= 0) return null;
			return balanceAsset.multiply(p).shiftLeft(1)
					.divide(BigInteger.valueOf(100_000_000L));
		}
	}

	private final Map<String, Pool> pools;

	private ThorPools(Map<String, Pool> pools) {
		this.pools = Collections.unmodifiableMap(pools);
	}

	@Nullable
	public Pool get(ThorAsset asset) {
		return get(asset.pool());
	}

	@Nullable
	public Pool get(String pool) {
		return pools.get(pool.toUpperCase(Locale.ROOT));
	}

	public List<Pool> all() {
		return Collections.unmodifiableList(new ArrayList<>(pools.values()));
	}

	public boolean namesContract(String normalAddress) {
		for (Pool p : pools.values()) {
			SwapAsset a = SwapAsset.parse(p.asset.toUpperCase(Locale.ROOT));
			if (a != null && a.isToken()
					&& a.contractLower().equals(normalAddress)) {
				return true;
			}
		}
		return false;
	}

	public List<String> names() {
		List<String> out = new ArrayList<>();
		for (Pool p : pools.values()) out.add(p.asset);
		return Collections.unmodifiableList(out);
	}

	public static ThorPools parse(@Nullable String json) throws SwapException {
		List<Object> list = ThorJson.arr(ThorJson.root(json));
		Map<String, Pool> out = new LinkedHashMap<>();
		for (Object o : list) {
			Map<String, Object> m = ThorJson.obj(o);
			String asset = ThorJson.str(m, "asset");
			if (asset.isEmpty() || asset.length() > 128) {
				throw ThorJson.malformed();
			}
			BigInteger price = ThorJson.has(m, "asset_tor_price")
					? ThorJson.uint(m, "asset_tor_price") : null;
			BigInteger decimals = ThorJson.optUint(m, "decimals",
					BigInteger.ZERO);
			if (decimals.bitLength() > 8) throw ThorJson.malformed();
			Pool p = new Pool(asset, ThorJson.str(m, "status"),
					ThorJson.uint(m, "balance_asset"), price,
					ThorJson.optBool(m, "trading_halted"),
					decimals.intValue());
			if (out.put(asset.toUpperCase(Locale.ROOT), p) != null) {
				throw ThorJson.malformed();
			}
		}
		return new ThorPools(out);
	}
}
