package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorQuote {

	public static final List<String> KNOWN_WARNINGS =
			Collections.unmodifiableList(Arrays.asList(
					"Do not cache this response. Do not send funds after the expiry.",
					"Rapid streaming time is a best-case estimate."));

	public final String inboundAddress;
	@Nullable
	public final EthAddress router;
	public final long expiry;
	public final BigInteger expectedOut;
	public final String feeAsset;
	public final BigInteger feeAffiliate;
	public final BigInteger feeOutbound;
	public final BigInteger feeLiquidity;
	public final BigInteger feeTotal;
	public final int slippageBps;
	public final int totalBps;
	public final BigInteger recommendedMin;
	public final BigInteger dustThreshold;
	public final String memo;
	public final long totalSwapSeconds;

	private ThorQuote(String inboundAddress, @Nullable EthAddress router,
			long expiry, BigInteger expectedOut, String feeAsset,
			BigInteger feeAffiliate, BigInteger feeOutbound,
			BigInteger feeLiquidity, BigInteger feeTotal, int slippageBps,
			int totalBps, BigInteger recommendedMin, BigInteger dustThreshold,
			String memo, long totalSwapSeconds) {
		this.inboundAddress = inboundAddress;
		this.router = router;
		this.expiry = expiry;
		this.expectedOut = expectedOut;
		this.feeAsset = feeAsset;
		this.feeAffiliate = feeAffiliate;
		this.feeOutbound = feeOutbound;
		this.feeLiquidity = feeLiquidity;
		this.feeTotal = feeTotal;
		this.slippageBps = slippageBps;
		this.totalBps = totalBps;
		this.recommendedMin = recommendedMin;
		this.dustThreshold = dustThreshold;
		this.memo = memo;
		this.totalSwapSeconds = totalSwapSeconds;
	}

	public static ThorQuote parse(@Nullable String json, boolean ethInbound)
			throws SwapException {
		Map<String, Object> m = ThorJson.obj(ThorJson.root(json));
		String warning = ThorJson.optStr(m, "warning");
		if (warning != null && !knownWarning(warning)) {
			throw new SwapException(SwapException.Reason.UNKNOWN_WARNING);
		}
		String inbound = ThorJson.str(m, "inbound_address");
		if (inbound.isEmpty() || inbound.length() > 100) {
			throw ThorJson.malformed();
		}
		EthAddress router = null;
		if (ethInbound) {
			router = EthAddress.tryParse(ThorJson.str(m, "router"));
			if (router == null) throw ThorJson.malformed();
		}
		if (!ThorJson.has(m, "fees")) throw ThorJson.malformed();
		Map<String, Object> fees = ThorJson.obj(m.get("fees"));
		long expiry = ThorJson.uintLong(m, "expiry");
		BigInteger slippage = ThorJson.uint(fees, "slippage_bps");
		BigInteger total = ThorJson.uint(fees, "total_bps");
		if (slippage.bitLength() > 20 || total.bitLength() > 20) {
			throw ThorJson.malformed();
		}
		String memo = ThorJson.str(m, "memo");
		long seconds = ThorJson.has(m, "total_swap_seconds")
				? ThorJson.uintLong(m, "total_swap_seconds") : 0L;
		return new ThorQuote(inbound, router, expiry,
				ThorJson.uint(m, "expected_amount_out"),
				ThorJson.str(fees, "asset"),
				ThorJson.uint(fees, "affiliate"),
				ThorJson.uint(fees, "outbound"),
				ThorJson.uint(fees, "liquidity"),
				ThorJson.uint(fees, "total"),
				slippage.intValue(), total.intValue(),
				ThorJson.uint(m, "recommended_min_amount_in"),
				ThorJson.uint(m, "dust_threshold"), memo, seconds);
	}

	static boolean knownWarning(String warning) {
		String rest = warning;
		for (String k : KNOWN_WARNINGS) rest = rest.replace(k, "");
		return rest.trim().isEmpty();
	}
}
