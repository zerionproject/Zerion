package com.professor.zerion.android.vault.wallet.swap;

import org.bitcoinj.core.Bech32;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Locale;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorAffiliate {

	public static final String THOR_ADDRESS =
			"thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw";
	public static final String MAYA_ADDRESS =
			"maya1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s4z2ua7";
	public static final int BPS = 50;
	public static final int MAX_BPS = 1000;

	public static final String NAME = "zerionproject";
	public static final String NAME_OWNER =
			"thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw";
	public static final long NAME_MIN_BLOCKS_LEFT = 100_800L;

	public enum Route {
		THORCHAIN("thor", THOR_ADDRESS, "/thorchain", true),
		MAYA("maya", MAYA_ADDRESS, "/mayachain", false);

		public final String hrp;
		public final String address;
		public final String apiPrefix;
		public final boolean enabled;

		Route(String hrp, String address, String apiPrefix, boolean enabled) {
			this.hrp = hrp;
			this.address = address;
			this.apiPrefix = apiPrefix;
			this.enabled = enabled;
		}
	}

	public static final class Fee {

		public final String name;
		public final int bps;

		Fee(String name, int bps) {
			if (name.isEmpty() || name.indexOf(':') >= 0 || bps <= 0
					|| bps > MAX_BPS) {
				throw new IllegalArgumentException("affiliate");
			}
			this.name = name;
			this.bps = bps;
		}

		@Override
		public boolean equals(@Nullable Object o) {
			if (!(o instanceof Fee)) return false;
			Fee f = (Fee) o;
			return name.equals(f.name) && bps == f.bps;
		}

		@Override
		public int hashCode() {
			return name.hashCode() * 31 + bps;
		}
	}

	static {
		for (Route r : Route.values()) {
			if (!validAddress(r.address, r.hrp)) {
				throw new IllegalStateException("affiliate constant");
			}
		}
		if (!ThorName.valid(NAME)
				|| !validAddress(NAME_OWNER, Route.THORCHAIN.hrp)) {
			throw new IllegalStateException("affiliate name");
		}
	}

	private ThorAffiliate() {
	}

	public static boolean named(@Nullable ThorName a, @Nullable ThorName b,
			long heightA, long heightB) {
		if (a == null || b == null || !a.equals(b) || heightA <= 0
				|| heightB <= 0) {
			return false;
		}
		long height = Math.max(heightA, heightB);
		return NAME.equals(a.name) && NAME_OWNER.equals(a.owner)
				&& a.expiry >= height
				&& a.expiry - height >= NAME_MIN_BLOCKS_LEFT;
	}

	@Nullable
	public static Fee forSwap(Route route, ThorAsset from) {
		return forSwap(route, from, false);
	}

	@Nullable
	public static Fee forSwap(Route route, ThorAsset from, boolean named) {
		if (named && route == Route.THORCHAIN) return new Fee(NAME, BPS);
		return from.onEthereum() ? new Fee(route.address, BPS) : null;
	}

	public static boolean byName(@Nullable Fee fee) {
		return fee != null && NAME.equals(fee.name);
	}

	public static boolean validAddress(String address, String hrp) {
		if (!address.equals(address.toLowerCase(Locale.ROOT))) return false;
		try {
			Bech32.Bech32Data d = Bech32.decode(address);
			return d.encoding == Bech32.Encoding.BECH32 && d.hrp.equals(hrp)
					&& d.data.length == 32;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}
}
