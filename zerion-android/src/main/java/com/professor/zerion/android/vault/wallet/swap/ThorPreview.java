package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorPreview {

	public static final long MAX_SECONDS = 7L * 24L * 3600L;
	public static final int TOO_SMALL_CODE = 3;
	public static final int MAX_MINIMUM_DIGITS = 24;
	static final String TOO_SMALL_TEXT = "amount less than min swap amount";
	private static final String MINIMUM_KEY = "recommended_min_amount_in";
	private static final Pattern MINIMUM = Pattern.compile(
			"\\(" + MINIMUM_KEY + ": ([0-9]{1," + MAX_MINIMUM_DIGITS + "})\\)");
	private static final BigInteger BPS = BigInteger.valueOf(10_000);

	public final BigInteger expectedOut;
	public final BigInteger feeTotal;
	public final long totalSwapSeconds;
	public final BigInteger recommendedMin;
	public final boolean tooSmall;

	ThorPreview(BigInteger expectedOut, BigInteger feeTotal,
			long totalSwapSeconds, BigInteger recommendedMin) {
		this(expectedOut, feeTotal, totalSwapSeconds, recommendedMin, false);
	}

	private ThorPreview(BigInteger expectedOut, BigInteger feeTotal,
			long totalSwapSeconds, BigInteger recommendedMin,
			boolean tooSmall) {
		this.expectedOut = expectedOut;
		this.feeTotal = feeTotal;
		this.totalSwapSeconds = totalSwapSeconds;
		this.recommendedMin = recommendedMin;
		this.tooSmall = tooSmall;
	}

	static ThorPreview tooSmall(BigInteger minimum) {
		return new ThorPreview(BigInteger.ZERO, BigInteger.ZERO, 0L,
				minimum.signum() > 0 ? minimum : BigInteger.ZERO, true);
	}

	@Nullable
	static ThorPreview refusedAsTooSmall(String body, BigInteger asked) {
		Map<String, Object> m;
		try {
			m = ThorJson.obj(ThorJson.root(body));
		} catch (SwapException e) {
			return null;
		}
		Object code = m.get("code");
		Object message = m.get("message");
		if (!(code instanceof BigDecimal) || !(message instanceof String)
				|| ((BigDecimal) code).compareTo(
				BigDecimal.valueOf(TOO_SMALL_CODE)) != 0) {
			return null;
		}
		String text = (String) message;
		if (!text.contains(TOO_SMALL_TEXT) && !text.contains(MINIMUM_KEY)) {
			return null;
		}
		Matcher found = MINIMUM.matcher(text);
		BigInteger minimum = BigInteger.ZERO;
		if (found.find()) {
			minimum = new BigInteger(found.group(1));
			if (found.find() || minimum.compareTo(asked) <= 0) {
				minimum = BigInteger.ZERO;
			}
		}
		return tooSmall(minimum);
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
		if (a.tooSmall != b.tooSmall) {
			throw new SwapException(SwapException.Reason.PRICES_DISAGREE);
		}
		if (a.tooSmall) {
			boolean both = a.recommendedMin.signum() > 0
					&& b.recommendedMin.signum() > 0;
			return tooSmall(both ? a.recommendedMin.max(b.recommendedMin)
					: BigInteger.ZERO);
		}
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
