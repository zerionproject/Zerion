package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.List;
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

	public static final class Payout {

		public final String asset;
		public final String address;
		public final BigInteger amount;

		Payout(String asset, String address, BigInteger amount) {
			this.asset = asset;
			this.address = address;
			this.amount = amount;
		}
	}

	public final Stage stage;
	@Nullable
	public final String outHash;
	@Nullable
	public final Payout payout;

	ThorStatus(Stage stage, @Nullable String outHash) {
		this(stage, outHash, null);
	}

	ThorStatus(Stage stage, @Nullable String outHash,
			@Nullable Payout payout) {
		this.stage = stage;
		this.outHash = outHash;
		this.payout = stage == Stage.COMPLETED ? payout : null;
	}

	@Nullable
	private static Payout payout(Map<String, Object> tx) {
		try {
			String to = ThorJson.optStr(tx, "to_address");
			if (to == null || to.isEmpty()
					|| to.length() > SwapAddress.MAX_LENGTH
					|| !ThorJson.has(tx, "coins")) {
				return null;
			}
			List<Object> coins = ThorJson.arr(tx.get("coins"));
			if (coins.size() != 1) return null;
			Map<String, Object> coin = ThorJson.obj(coins.get(0));
			String asset = ThorJson.optStr(coin, "asset");
			if (asset == null || !ThorJson.has(coin, "amount")) return null;
			BigInteger amount = ThorJson.uint(coin, "amount");
			return amount.signum() > 0 ? new Payout(asset, to, amount) : null;
		} catch (SwapException unread) {
			return null;
		}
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
		int sent = 0;
		Payout paid = null;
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
						sent++;
						paid = upper.startsWith("OUT:") ? payout(tx) : null;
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
					outHash, sent == 1 && !refund ? paid : null);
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
