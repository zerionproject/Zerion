package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorStatus {

	private static final Pattern OUT_HASH = Pattern.compile("^[0-9A-Za-z]{1,128}$");
	private static final Pattern NO_HASH = Pattern.compile("^0+$");
	static final int MAX_OUTS = 32;

	public enum Stage {
		NOT_SEEN,
		OBSERVED,
		SWAPPING,
		OUTBOUND,
		COMPLETED,
		REFUNDED
	}

	public static final class Out {

		@Nullable
		public final String id;
		public final boolean refund;
		@Nullable
		public final String asset;
		@Nullable
		public final String address;
		@Nullable
		public final BigInteger amount;

		Out(@Nullable String id, boolean refund, @Nullable String asset,
				@Nullable String address, @Nullable BigInteger amount) {
			this.id = id;
			this.refund = refund;
			this.asset = asset;
			this.address = address;
			this.amount = amount;
		}

		@Nullable
		public String shownId() {
			return shown(id);
		}

		boolean sameAs(Out o) {
			String a = id;
			String b = o.id;
			return refund == o.refund
					&& (a == null ? b == null
					: b != null && a.equalsIgnoreCase(b));
		}
	}

	public final Stage stage;
	public final List<Out> outs;

	ThorStatus(Stage stage) {
		this(stage, Collections.<Out>emptyList());
	}

	ThorStatus(Stage stage, List<Out> outs) {
		this.stage = stage;
		this.outs = Collections.unmodifiableList(new ArrayList<>(outs));
	}

	@Nullable
	public static String shown(@Nullable String id) {
		return id == null || id.isEmpty() || NO_HASH.matcher(id).matches()
				? null : id;
	}

	@Nullable
	public String refundHash() {
		String found = null;
		for (Out o : outs) {
			if (o.refund && o.shownId() != null) found = o.shownId();
		}
		return found;
	}

	private static Out out(Map<String, Object> tx, boolean refund)
			throws SwapException {
		String id = ThorJson.optStr(tx, "id");
		if (id != null && !OUT_HASH.matcher(id).matches()) {
			throw ThorJson.malformed();
		}
		try {
			String to = ThorJson.optStr(tx, "to_address");
			if (to == null || to.isEmpty()
					|| to.length() > SwapAddress.MAX_LENGTH
					|| !ThorJson.has(tx, "coins")) {
				return new Out(id, refund, null, null, null);
			}
			List<Object> coins = ThorJson.arr(tx.get("coins"));
			if (coins.size() != 1) return new Out(id, refund, null, null, null);
			Map<String, Object> coin = ThorJson.obj(coins.get(0));
			String asset = ThorJson.optStr(coin, "asset");
			if (asset == null || !ThorJson.has(coin, "amount")) {
				return new Out(id, refund, null, null, null);
			}
			BigInteger amount = ThorJson.uint(coin, "amount");
			return amount.signum() > 0
					? new Out(id, refund, asset, to, amount)
					: new Out(id, refund, null, null, null);
		} catch (SwapException unread) {
			return new Out(id, refund, null, null, null);
		}
	}

	public boolean sameAs(ThorStatus o) {
		if (stage != o.stage || outs.size() != o.outs.size()) return false;
		for (int i = 0; i < outs.size(); i++) {
			if (!outs.get(i).sameAs(o.outs.get(i))) return false;
		}
		return true;
	}

	public static ThorStatus parse(@Nullable String json) throws SwapException {
		Map<String, Object> m = ThorJson.obj(ThorJson.root(json));
		if (!ThorJson.has(m, "stages")) return new ThorStatus(Stage.NOT_SEEN);
		Map<String, Object> stages = ThorJson.obj(m.get("stages"));
		if (!completed(stages, "inbound_observed")) {
			return new ThorStatus(Stage.NOT_SEEN);
		}
		boolean refund = false;
		List<Out> outs = new ArrayList<>();
		if (ThorJson.has(m, "planned_out_txs")) {
			for (Object o : ThorJson.arr(m.get("planned_out_txs"))) {
				if (ThorJson.optBool(ThorJson.obj(o), "refund")) refund = true;
			}
		}
		if (ThorJson.has(m, "out_txs")) {
			for (Object o : ThorJson.arr(m.get("out_txs"))) {
				Map<String, Object> tx = ThorJson.obj(o);
				String memo = ThorJson.optStr(tx, "memo");
				if (memo == null) continue;
				String upper = memo.toUpperCase(Locale.ROOT);
				boolean back = upper.startsWith("REFUND:");
				if (back) refund = true;
				if (back || upper.startsWith("OUT:")) {
					if (outs.size() >= MAX_OUTS) throw ThorJson.malformed();
					outs.add(out(tx, back));
				}
			}
		}
		boolean signed = completed(stages, "outbound_signed");
		if (signed && !outs.isEmpty()) {
			return new ThorStatus(refund ? Stage.REFUNDED : Stage.COMPLETED,
					outs);
		}
		if (completed(stages, "swap_finalised") || refund) {
			return new ThorStatus(Stage.OUTBOUND);
		}
		if (completed(stages, "inbound_finalised")) {
			return new ThorStatus(Stage.SWAPPING);
		}
		return new ThorStatus(Stage.OBSERVED);
	}

	private static boolean completed(Map<String, Object> stages, String key)
			throws SwapException {
		if (!ThorJson.has(stages, key)) return false;
		return ThorJson.optBool(ThorJson.obj(stages.get(key)), "completed");
	}
}
