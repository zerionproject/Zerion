package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorStatus {

	private static final Pattern OUT_HASH = Pattern.compile("^[0-9A-Za-z]{1,128}$");

	public enum Stage {
		NOT_SEEN,
		OBSERVED,
		SWAPPING,
		OUTBOUND,
		COMPLETED,
		REFUNDED
	}

	public final Stage stage;
	@Nullable
	public final String outHash;

	ThorStatus(Stage stage, @Nullable String outHash) {
		this.stage = stage;
		this.outHash = outHash;
	}

	public boolean sameAs(ThorStatus o) {
		if (stage != o.stage) return false;
		String a = outHash;
		String b = o.outHash;
		return a == null ? b == null : b != null && a.equalsIgnoreCase(b);
	}

	public static ThorStatus parse(@Nullable String json) throws SwapException {
		Map<String, Object> m = ThorJson.obj(ThorJson.root(json));
		if (!ThorJson.has(m, "stages")) return new ThorStatus(Stage.NOT_SEEN, null);
		Map<String, Object> stages = ThorJson.obj(m.get("stages"));
		if (!completed(stages, "inbound_observed")) {
			return new ThorStatus(Stage.NOT_SEEN, null);
		}
		boolean refund = false;
		String outMemo = null;
		String outHash = null;
		if (ThorJson.has(m, "planned_out_txs")) {
			for (Object o : ThorJson.arr(m.get("planned_out_txs"))) {
				if (ThorJson.optBool(ThorJson.obj(o), "refund")) refund = true;
			}
		}
		if (ThorJson.has(m, "out_txs")) {
			for (Object o : ThorJson.arr(m.get("out_txs"))) {
				Map<String, Object> tx = ThorJson.obj(o);
				String memo = ThorJson.optStr(tx, "memo");
				if (memo != null) {
					String upper = memo.toUpperCase(Locale.ROOT);
					if (upper.startsWith("REFUND:")) refund = true;
					if (upper.startsWith("OUT:") || upper.startsWith("REFUND:")) {
						outMemo = upper;
						outHash = ThorJson.optStr(tx, "id");
						if (outHash != null
								&& !OUT_HASH.matcher(outHash).matches()) {
							throw ThorJson.malformed();
						}
					}
				}
			}
		}
		boolean signed = completed(stages, "outbound_signed");
		if (signed && outMemo != null) {
			return new ThorStatus(refund ? Stage.REFUNDED : Stage.COMPLETED,
					outHash);
		}
		if (completed(stages, "swap_finalised") || refund) {
			return new ThorStatus(Stage.OUTBOUND, null);
		}
		if (completed(stages, "inbound_finalised")) {
			return new ThorStatus(Stage.SWAPPING, null);
		}
		return new ThorStatus(Stage.OBSERVED, null);
	}

	private static boolean completed(Map<String, Object> stages, String key)
			throws SwapException {
		if (!ThorJson.has(stages, key)) return false;
		return ThorJson.optBool(ThorJson.obj(stages.get(key)), "completed");
	}
}
