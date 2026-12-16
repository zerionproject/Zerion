package com.professor.zerion.android.vault.wallet.swap;

import org.bitcoinj.core.Bech32;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Locale;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorAffiliate {

	public static final String THOR_ADDRESS =
			"thor1d20kzrq530qd087ed9wugermq4y807sjd9y7qs";
	public static final String MAYA_ADDRESS =
			"maya1d20kzrq530qd087ed9wugermq4y807sjdj6jkq";
	public static final int BPS = 50;
	public static final int MAX_BPS = 1000;

	@Nullable
	public static final String BITCOIN_THORNAME = null;

	private static final Pattern THORNAME =
			Pattern.compile("^[a-z0-9+_.-]{1,30}$");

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
	}

	private ThorAffiliate() {
	}

	@Nullable
	public static Fee forSwap(Route route, ThorAsset from) {
		return forSwap(route, from, BITCOIN_THORNAME);
	}

	@Nullable
	static Fee forSwap(Route route, ThorAsset from,
			@Nullable String bitcoinThorName) {
		if (from.onEthereum()) return new Fee(route.address, BPS);
		if (route != Route.THORCHAIN || bitcoinThorName == null) return null;
		if (!THORNAME.matcher(bitcoinThorName).matches()) {
			throw new IllegalStateException("thorname");
		}
		return new Fee(bitcoinThorName, BPS);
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
