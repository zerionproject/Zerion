package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorPreview {

	public static final long MAX_SECONDS = 7L * 24L * 3600L;
	private static final BigInteger BPS = BigInteger.valueOf(10_000);

	public final BigInteger expectedOut;
	public final BigInteger feeTotal;
	public final long totalSwapSeconds;
	public final BigInteger recommendedMin;

	ThorPreview(BigInteger expectedOut, BigInteger feeTotal,
			long totalSwapSeconds, BigInteger recommendedMin) {
		this.expectedOut = expectedOut;
		this.feeTotal = feeTotal;
		this.totalSwapSeconds = totalSwapSeconds;
		this.recommendedMin = recommendedMin;
	}

	static ThorPreview parse(@Nullable String json) throws SwapException {
		Map<String, Object> m = ThorJson.obj(ThorJson.root(json));
		BigInteger out = ThorJson.uint(m, "expected_amount_out");
		if (out.signum() <= 0) throw ThorJson.malformed();
		BigInteger fee = BigInteger.ZERO;
		if (ThorJson.has(m, "fees")) {
			fee = ThorJson.optUint(ThorJson.obj(m.get("fees")), "total",
					BigInteger.ZERO);
		}
		long seconds = ThorJson.has(m, "total_swap_seconds")
				? ThorJson.uintLong(m, "total_swap_seconds") : 0L;
		if (seconds > MAX_SECONDS) throw ThorJson.malformed();
		return new ThorPreview(out, fee, seconds, ThorJson.optUint(m,
				"recommended_min_amount_in", BigInteger.ZERO));
	}

	static ThorPreview agreed(ThorPreview a, ThorPreview b)
			throws SwapException {
		BigInteger diff = a.expectedOut.subtract(b.expectedOut).abs();
		if (diff.multiply(BPS).compareTo(a.expectedOut.multiply(
				BigInteger.valueOf(ThorCrossCheck.AGREEMENT_BPS))) > 0) {
			throw new SwapException(SwapException.Reason.PRICES_DISAGREE);
		}
		ThorPreview lower = a.expectedOut.compareTo(b.expectedOut) <= 0 ? a : b;
		return new ThorPreview(lower.expectedOut, lower.feeTotal,
				Math.max(a.totalSwapSeconds, b.totalSwapSeconds),
				a.recommendedMin.max(b.recommendedMin));
	}
}
