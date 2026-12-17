package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorInbound {

	public static final class Entry {

		public final String chain;
		public final String address;
		@Nullable
		public final EthAddress router;
		public final boolean halted;
		public final boolean globalTradingPaused;
		public final boolean chainTradingPaused;
		public final BigInteger gasRate;
		public final String gasRateUnits;

		Entry(String chain, String address, @Nullable EthAddress router,
				boolean halted, boolean globalTradingPaused,
				boolean chainTradingPaused, BigInteger gasRate,
				String gasRateUnits) {
			this.chain = chain;
			this.address = address;
			this.router = router;
			this.halted = halted;
			this.globalTradingPaused = globalTradingPaused;
			this.chainTradingPaused = chainTradingPaused;
			this.gasRate = gasRate;
			this.gasRateUnits = gasRateUnits;
		}

		public boolean stopped() {
			return halted || globalTradingPaused || chainTradingPaused;
		}
	}

	private final Map<String, Entry> byChain;

	private ThorInbound(Map<String, Entry> byChain) {
		this.byChain = Collections.unmodifiableMap(byChain);
	}

	@Nullable
	public Entry get(String chain) {
		return byChain.get(chain);
	}

	public boolean globalPaused() {
		for (Entry e : byChain.values()) {
			if (e.globalTradingPaused) return true;
		}
		return false;
	}

	public boolean names(String normalAddress) {
		for (Entry e : byChain.values()) {
			if (SwapAddress.normal(e.address).equals(normalAddress)) return true;
			EthAddress r = e.router;
			if (r != null && r.toLowerHex().equals(normalAddress)) return true;
		}
		return false;
	}

	public static ThorInbound parse(@Nullable String json) throws SwapException {
		List<Object> list = ThorJson.arr(ThorJson.root(json));
		Map<String, Entry> out = new LinkedHashMap<>();
		for (Object o : list) {
			Map<String, Object> m = ThorJson.obj(o);
			String chain = ThorJson.str(m, "chain");
			if (chain.isEmpty() || chain.length() > 16) throw ThorJson.malformed();
			String address = ThorJson.has(m, "address")
					? ThorJson.str(m, "address") : "";
			EthAddress router = null;
			String r = ThorJson.optStr(m, "router");
			if (r != null && !r.isEmpty()) {
				router = EthAddress.tryParse(r);
				if (router == null) throw ThorJson.malformed();
			}
			String units = ThorJson.optStr(m, "gas_rate_units");
			BigInteger gasRate = ThorJson.optUint(m, "gas_rate", BigInteger.ZERO);
			if (gasRate.bitLength() > 40
					|| (units != null && units.length() > 32)) {
				throw ThorJson.malformed();
			}
			Entry e = new Entry(chain, address, router,
					ThorJson.bool(m, "halted"),
					ThorJson.optBool(m, "global_trading_paused"),
					ThorJson.optBool(m, "chain_trading_paused"),
					gasRate, units == null ? "" : units);
			if (out.put(chain, e) != null) throw ThorJson.malformed();
		}
		return new ThorInbound(out);
	}
}
