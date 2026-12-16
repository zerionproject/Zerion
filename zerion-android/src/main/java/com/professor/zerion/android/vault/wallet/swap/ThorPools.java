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

		Pool(String asset, String status, BigInteger balanceAsset,
				@Nullable BigInteger torPrice) {
			this.asset = asset;
			this.status = status;
			this.balanceAsset = balanceAsset;
			this.torPrice = torPrice;
		}

		public boolean available() {
			return AVAILABLE.equals(status);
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
		return pools.get(asset.pool().toUpperCase(Locale.ROOT));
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
			Pool p = new Pool(asset, ThorJson.str(m, "status"),
					ThorJson.uint(m, "balance_asset"), price);
			if (out.put(asset.toUpperCase(Locale.ROOT), p) != null) {
				throw ThorJson.malformed();
			}
		}
		return new ThorPools(out);
	}
}
