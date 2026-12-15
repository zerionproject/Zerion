package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthFeeGuard {

	public static final BigInteger GWEI = BigInteger.valueOf(1_000_000_000L);
	public static final BigInteger MAX_TIP = GWEI.multiply(BigInteger.valueOf(50));
	public static final BigInteger MAX_FEE_PER_GAS =
			GWEI.multiply(BigInteger.valueOf(500));
	public static final BigInteger MAX_TX_FEE =
			BigInteger.valueOf(50_000_000_000_000_000L);

	public static final long GAS_ETH_PLAIN = 21_000L;
	public static final long GAS_CAP_ETH_CONTRACT = 100_000L;
	public static final long GAS_CAP_TOKEN = 120_000L;
	public static final long GAS_CAP_ROUTER = 200_000L;

	public static final int HISTORY_BLOCKS = 10;
	public static final int[] PERCENTILES = {50, 75};

	public static final int BASE_DISAGREE_PERCENT = 25;
	public static final int TIP_DISAGREE_FACTOR = 3;
	public static final int BUMP_NUMERATOR = 1125;
	public static final int BUMP_DENOMINATOR = 1000;
	public static final int FEE_VERSUS_AMOUNT_PERCENT = 10;
	static final double HOURLY_RISE = 1.5;
	static final long HOUR_MS = 3_600_000L;
	private static final double MAX_RISE_HOURS = 24.0;

	public enum GasKind { ETH_PLAIN, ETH_TO_CONTRACT, TOKEN, ROUTER_DEPOSIT }

	public enum Speed { NORMAL, FAST }

	public enum Verdict {
		OK, TIP_TOO_HIGH, MAX_FEE_TOO_HIGH, TOTAL_TOO_HIGH, GAS_TOO_HIGH,
		INVALID
	}

	public interface Store {
		@Nullable
		String load();

		void save(String json);
	}

	public interface Clock {
		long now();
	}

	public static final class Estimate {

		public final BigInteger baseFee;
		public final BigInteger tipNormal;
		public final BigInteger tipFast;
		public final boolean disagree;
		public final boolean riseLimited;

		Estimate(BigInteger baseFee, BigInteger tipNormal, BigInteger tipFast,
				boolean disagree, boolean riseLimited) {
			this.baseFee = baseFee;
			this.tipNormal = tipNormal;
			this.tipFast = tipFast;
			this.disagree = disagree;
			this.riseLimited = riseLimited;
		}

		public BigInteger tip(Speed speed) {
			return speed == Speed.FAST ? tipFast : tipNormal;
		}

		public Fees fees(Speed speed) {
			BigInteger tip = tip(speed);
			return new Fees(tip, baseFee.shiftLeft(1).add(tip), baseFee);
		}
	}

	public static final class Fees {

		public final BigInteger maxPriorityFeePerGas;
		public final BigInteger maxFeePerGas;
		public final BigInteger baseFee;

		public Fees(BigInteger maxPriorityFeePerGas, BigInteger maxFeePerGas,
				BigInteger baseFee) {
			if (maxPriorityFeePerGas.signum() < 0 || maxFeePerGas.signum() < 0
					|| baseFee.signum() < 0) {
				throw new IllegalArgumentException("negative fee");
			}
			this.maxPriorityFeePerGas = maxPriorityFeePerGas;
			this.maxFeePerGas = maxFeePerGas;
			this.baseFee = baseFee;
		}

		public BigInteger expectedFee(BigInteger gasLimit) {
			BigInteger perGas = baseFee.add(maxPriorityFeePerGas)
					.min(maxFeePerGas);
			return gasLimit.multiply(perGas);
		}

		public BigInteger feeCap(BigInteger gasLimit) {
			return gasLimit.multiply(maxFeePerGas);
		}
	}

	private final Store store;
	private final Clock clock;
	@Nullable
	private BigInteger baseline;
	private long baselineAt;
	private boolean loaded;

	public EthFeeGuard(Store store, Clock clock) {
		this.store = store;
		this.clock = clock;
	}

	public static EthFeeGuard inMemory() {
		return new EthFeeGuard(new Store() {
			@Nullable
			private String json;

			@Nullable
			@Override
			public String load() {
				return json;
			}

			@Override
			public void save(String j) {
				json = j;
			}
		}, System::currentTimeMillis);
	}

	@Nullable
	public synchronized Estimate estimate(List<EthRpc.FeeHistory> sources,
			boolean trustedAlone) {
		if (sources.isEmpty()) return null;
		if (!trustedAlone && sources.size() < 2) return null;
		List<BigInteger> bases = new ArrayList<>();
		List<BigInteger> normals = new ArrayList<>();
		List<BigInteger> fasts = new ArrayList<>();
		for (EthRpc.FeeHistory h : sources) {
			BigInteger base = latestBase(h);
			BigInteger normal = normalTip(h);
			BigInteger fast = fastTip(h);
			if (base == null || normal == null || fast == null) return null;
			bases.add(base);
			normals.add(normal);
			fasts.add(fast.max(normal));
		}
		BigInteger lowBase = Collections.min(bases);
		BigInteger highBase = Collections.max(bases);
		boolean baseDisagree = highBase.multiply(BigInteger.valueOf(100))
				.compareTo(lowBase.multiply(BigInteger.valueOf(
						100 + BASE_DISAGREE_PERCENT))) > 0;
		boolean tipDisagree = factorApart(normals) || factorApart(fasts);
		boolean corroborated = trustedAlone
				|| (sources.size() >= 2 && !baseDisagree);
		load();
		long now = clock.now();
		BigInteger base = highBase;
		boolean riseLimited = false;
		if (baseline != null && !corroborated && base.compareTo(baseline) > 0) {
			double hours = Math.min(MAX_RISE_HOURS,
					Math.max(0, now - baselineAt) / (double) HOUR_MS);
			BigInteger limit = scale(baseline, Math.pow(HOURLY_RISE, hours));
			if (base.compareTo(limit) > 0) {
				base = limit;
				riseLimited = true;
			}
		}
		if (baseline == null || !base.equals(baseline)) {
			baseline = base;
			baselineAt = now;
			save();
		}
		BigInteger normal = boundedHigh(normals);
		BigInteger fast = boundedHigh(fasts).max(normal);
		return new Estimate(base, normal, fast, baseDisagree || tipDisagree,
				riseLimited);
	}

	@Nullable
	public synchronized BigInteger baseline() {
		load();
		return baseline;
	}

	@Nullable
	static BigInteger latestBase(EthRpc.FeeHistory h) {
		int n = h.baseFeePerGas.size();
		if (n < 2) return null;
		return h.baseFeePerGas.get(n - 1).max(h.baseFeePerGas.get(n - 2));
	}

	@Nullable
	static BigInteger normalTip(EthRpc.FeeHistory h) {
		if (h.reward.isEmpty()) return null;
		BigInteger sum = BigInteger.ZERO;
		for (List<BigInteger> row : h.reward) {
			if (row.size() != PERCENTILES.length) return null;
			sum = sum.add(row.get(0));
		}
		return sum.divide(BigInteger.valueOf(h.reward.size()));
	}

	@Nullable
	static BigInteger fastTip(EthRpc.FeeHistory h) {
		if (h.reward.size() != h.gasUsedRatio.size()) return null;
		List<BigInteger> values = new ArrayList<>();
		for (int i = 0; i < h.reward.size(); i++) {
			List<BigInteger> row = h.reward.get(i);
			if (row.size() != PERCENTILES.length) return null;
			if (h.gasUsedRatio.get(i) > 0) values.add(row.get(1));
		}
		if (values.isEmpty()) return BigInteger.ZERO;
		Collections.sort(values);
		int m = values.size();
		if (m % 2 == 1) return values.get(m / 2);
		return values.get(m / 2 - 1).add(values.get(m / 2)).shiftRight(1);
	}

	private static boolean factorApart(List<BigInteger> values) {
		BigInteger lo = Collections.min(values);
		BigInteger hi = Collections.max(values);
		return hi.compareTo(lo.multiply(BigInteger.valueOf(
				TIP_DISAGREE_FACTOR))) > 0;
	}

	private static BigInteger boundedHigh(List<BigInteger> values) {
		BigInteger lo = Collections.min(values);
		BigInteger hi = Collections.max(values);
		return hi.min(lo.multiply(BigInteger.valueOf(TIP_DISAGREE_FACTOR)));
	}

	private static BigInteger scale(BigInteger v, double factor) {
		long milli = (long) Math.floor(factor * 1000.0);
		return v.multiply(BigInteger.valueOf(milli))
				.divide(BigInteger.valueOf(1000));
	}

	public static long gasCap(GasKind kind) {
		switch (kind) {
			case ETH_PLAIN:
				return GAS_ETH_PLAIN;
			case ETH_TO_CONTRACT:
				return GAS_CAP_ETH_CONTRACT;
			case TOKEN:
				return GAS_CAP_TOKEN;
			default:
				return GAS_CAP_ROUTER;
		}
	}

	@Nullable
	public static BigInteger gasLimit(GasKind kind, List<BigInteger> estimates) {
		if (kind == GasKind.ETH_PLAIN) return BigInteger.valueOf(GAS_ETH_PLAIN);
		if (estimates.isEmpty()) return null;
		BigInteger high = BigInteger.ZERO;
		for (BigInteger e : estimates) {
			if (e.compareTo(BigInteger.valueOf(GAS_ETH_PLAIN)) < 0) return null;
			high = high.max(e);
		}
		BigInteger limit = high.multiply(BigInteger.valueOf(12))
				.add(BigInteger.valueOf(9)).divide(BigInteger.TEN);
		if (limit.compareTo(BigInteger.valueOf(gasCap(kind))) > 0) return null;
		return limit;
	}

	public static Verdict check(GasKind kind, BigInteger gasLimit,
			BigInteger maxPriorityFeePerGas, BigInteger maxFeePerGas) {
		if (gasLimit.signum() <= 0 || maxPriorityFeePerGas.signum() < 0
				|| maxFeePerGas.signum() <= 0
				|| maxPriorityFeePerGas.compareTo(maxFeePerGas) > 0) {
			return Verdict.INVALID;
		}
		if (kind == GasKind.ETH_PLAIN
				? !gasLimit.equals(BigInteger.valueOf(GAS_ETH_PLAIN))
				: gasLimit.compareTo(BigInteger.valueOf(gasCap(kind))) > 0) {
			return Verdict.GAS_TOO_HIGH;
		}
		if (maxPriorityFeePerGas.compareTo(MAX_TIP) > 0) {
			return Verdict.TIP_TOO_HIGH;
		}
		if (maxFeePerGas.compareTo(MAX_FEE_PER_GAS) > 0) {
			return Verdict.MAX_FEE_TOO_HIGH;
		}
		if (gasLimit.multiply(maxFeePerGas).compareTo(MAX_TX_FEE) > 0) {
			return Verdict.TOTAL_TOO_HIGH;
		}
		return Verdict.OK;
	}

	public static Verdict check(GasKind kind, EthTx tx) {
		return check(kind, tx.gasLimit(), tx.maxPriorityFeePerGas(),
				tx.maxFeePerGas());
	}

	public static boolean feeHighVersusAmount(BigInteger feeCapWei,
			BigInteger amountWei) {
		if (amountWei.signum() <= 0) return true;
		return feeCapWei.multiply(BigInteger.valueOf(100)).compareTo(
				amountWei.multiply(BigInteger.valueOf(
						FEE_VERSUS_AMOUNT_PERCENT))) > 0;
	}

	public static boolean feeHighVersusFiat(double feeFiat, double amountFiat) {
		if (!Double.isFinite(feeFiat) || !Double.isFinite(amountFiat)
				|| amountFiat <= 0) {
			return true;
		}
		return feeFiat * 100.0 > amountFiat * FEE_VERSUS_AMOUNT_PERCENT;
	}

	public static BigInteger bumped(BigInteger previous) {
		return previous.multiply(BigInteger.valueOf(BUMP_NUMERATOR))
				.add(BigInteger.valueOf(BUMP_DENOMINATOR - 1))
				.divide(BigInteger.valueOf(BUMP_DENOMINATOR));
	}

	public static boolean sufficientBump(BigInteger previous,
			BigInteger next) {
		return next.multiply(BigInteger.valueOf(BUMP_DENOMINATOR)).compareTo(
				previous.multiply(BigInteger.valueOf(BUMP_NUMERATOR))) >= 0
				&& next.compareTo(previous) > 0;
	}

	public static Fees replacementFees(EthTx original, Fees current) {
		BigInteger tip = bumped(original.maxPriorityFeePerGas()).max(
				current.maxPriorityFeePerGas);
		if (tip.equals(original.maxPriorityFeePerGas())) {
			tip = tip.add(BigInteger.ONE);
		}
		BigInteger maxFee = bumped(original.maxFeePerGas()).max(
				current.maxFeePerGas);
		if (maxFee.equals(original.maxFeePerGas())) {
			maxFee = maxFee.add(BigInteger.ONE);
		}
		maxFee = maxFee.max(tip);
		return new Fees(tip, maxFee, current.baseFee);
	}

	public static boolean validReplacement(EthTx original, EthTx replacement) {
		return original.nonce().equals(replacement.nonce())
				&& original.chainId() == replacement.chainId()
				&& sufficientBump(original.maxPriorityFeePerGas(),
				replacement.maxPriorityFeePerGas())
				&& sufficientBump(original.maxFeePerGas(),
				replacement.maxFeePerGas());
	}

	private void load() {
		if (loaded) return;
		loaded = true;
		String json = store.load();
		if (json == null) return;
		try {
			JSONObject o = new JSONObject(json);
			String b = o.getString("base");
			long at = o.getLong("at");
			if (!b.matches("[0-9]{1,30}")) return;
			BigInteger v = new BigInteger(b);
			if (v.compareTo(MAX_FEE_PER_GAS) > 0) return;
			baseline = v;
			baselineAt = at;
		} catch (Exception malformed) {
			baseline = null;
			baselineAt = 0;
		}
	}

	private void save() {
		BigInteger b = baseline;
		if (b == null) return;
		try {
			JSONObject o = new JSONObject();
			o.put("base", b.toString());
			o.put("at", baselineAt);
			store.save(o.toString());
		} catch (Exception ignored) {
		}
	}
}
