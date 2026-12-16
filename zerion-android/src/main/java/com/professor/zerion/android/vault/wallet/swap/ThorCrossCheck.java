package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.btc.BtcKeys;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.Erc20Calls;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorCrossCheck {

	public static final long MAX_HEIGHT_GAP = 2;
	public static final int AGREEMENT_BPS = 150;
	public static final long MIN_EXPIRY_SECONDS = 300;
	public static final long LOCAL_EXPIRY_SECONDS = 900;
	public static final long MAX_EXPIRY_SECONDS =
			Erc20Calls.MAX_DEPOSIT_WINDOW_SECONDS;
	public static final long CLOSE_BEFORE_EXPIRY_SECONDS = 60;
	public static final int MAX_TOTAL_BPS = 500;
	public static final int LOW_LIQUIDITY_BPS = 100;
	public static final BigInteger SIZE_LIMIT_USD_1E8 =
			BigInteger.valueOf(5_000L).multiply(BigInteger.valueOf(100_000_000L));
	public static final int POOL_SHARE_DIVISOR = 100;
	public static final long MAX_BITCOIN_FEE_RATE = 100;
	public static final String BITCOIN_GAS_UNITS = "satsperbyte";
	private static final BigInteger BPS = BigInteger.valueOf(10_000);
	private static final BigInteger E8 = BigInteger.valueOf(100_000_000L);

	public static final class Checked {

		public final ThorClient.QuoteRequest request;
		public final ThorQuote quoteA;
		public final ThorQuote quoteB;
		public final BigInteger lowerOut;
		public final BigInteger outboundFee;
		public final ThorMemo memo;
		public final long expiry;
		public final String vault;
		@Nullable
		public final EthAddress router;
		public final long heightA;
		public final long heightB;
		public final boolean lowLiquidity;
		public final long bitcoinFeeRate;

		Checked(ThorClient.QuoteRequest request, ThorQuote quoteA,
				ThorQuote quoteB, BigInteger lowerOut, BigInteger outboundFee,
				ThorMemo memo,
				long expiry, String vault, @Nullable EthAddress router,
				long heightA, long heightB, boolean lowLiquidity,
				long bitcoinFeeRate) {
			this.request = request;
			this.quoteA = quoteA;
			this.quoteB = quoteB;
			this.lowerOut = lowerOut;
			this.outboundFee = outboundFee;
			this.memo = memo;
			this.expiry = expiry;
			this.vault = vault;
			this.router = router;
			this.heightA = heightA;
			this.heightB = heightB;
			this.lowLiquidity = lowLiquidity;
			this.bitcoinFeeRate = bitcoinFeeRate;
		}
	}

	private ThorCrossCheck() {
	}

	public static Checked check(ThorClient.QuoteRequest req,
			ThorClient.Snapshot a, ThorClient.Snapshot b, long nowSec)
			throws SwapException {
		if (a.endpoint.url.equals(b.endpoint.url)
				|| a.endpoint.sameOperator(b.endpoint)) {
			throw fail(SwapException.Reason.NEED_TWO_SOURCES);
		}
		ThorQuote qa = a.quote;
		ThorQuote qb = b.quote;
		ThorPools pa = a.pools;
		ThorPools pb = b.pools;
		if (qa == null || qb == null || pa == null || pb == null) {
			throw fail(SwapException.Reason.MALFORMED);
		}
		requireRunning(a, req.from, req.to);
		requireRunning(b, req.from, req.to);
		if (Math.abs(a.height - b.height) > MAX_HEIGHT_GAP) {
			throw fail(SwapException.Reason.CHAIN_STALLED);
		}
		String vault = qa.inboundAddress;
		requireVault(a, req.from, vault);
		requireVault(b, req.from, vault);
		long bitcoinFeeRate = 0;
		if (!req.from.onEthereum()) {
			requireBitcoinVault(vault, qb.inboundAddress, a, b);
			bitcoinFeeRate = bitcoinFeeRate(qa, qb, a, b);
		}
		EthAddress router = null;
		if (req.from.onEthereum()) {
			router = qa.router;
			if (router == null || !router.equals(qb.router)
					|| !router.equals(inboundRouter(a))
					|| !router.equals(inboundRouter(b))
					|| !ThorRouter.allowed(router)) {
				throw fail(SwapException.Reason.ROUTER_UNVERIFIED);
			}
		}
		if (qa.expectedOut.signum() <= 0 || qb.expectedOut.signum() <= 0) {
			throw fail(SwapException.Reason.PRICES_DISAGREE);
		}
		BigInteger diff = qa.expectedOut.subtract(qb.expectedOut).abs();
		if (diff.multiply(BPS).compareTo(qa.expectedOut.multiply(
				BigInteger.valueOf(AGREEMENT_BPS))) > 0) {
			throw fail(SwapException.Reason.PRICES_DISAGREE);
		}
		BigInteger lower = qa.expectedOut.min(qb.expectedOut);
		requireFees(qa, req);
		requireFees(qb, req);
		BigInteger minIn = qa.recommendedMin.max(qb.recommendedMin);
		BigInteger dust = qa.dustThreshold.max(qb.dustThreshold);
		if (req.amount1e8.compareTo(minIn) < 0
				|| req.amount1e8.compareTo(dust) <= 0) {
			throw fail(SwapException.Reason.BELOW_MINIMUM);
		}
		for (ThorQuote q : new ThorQuote[] {qa, qb}) {
			if (q.expiry < nowSec + MIN_EXPIRY_SECONDS) {
				throw fail(SwapException.Reason.EXPIRED);
			}
			if (q.expiry > nowSec + MAX_EXPIRY_SECONDS) {
				throw fail(SwapException.Reason.EXPIRY_TOO_FAR);
			}
		}
		long expiry = Math.min(Math.min(qa.expiry, qb.expiry),
				nowSec + LOCAL_EXPIRY_SECONDS);
		requirePools(pa, req);
		requirePools(pb, req);
		requireSize(req, pa, pb);
		BigInteger limit = ThorMemo.limitFor(lower, req.toleranceBps);
		ThorMemo memo = ThorMemo.build(req.from, req.to, req.destination,
				limit, req.affiliate, pa.names());
		if (!memo.assetField.equals(req.to.pool())
				&& ThorMemoParser.suffixMatches(memo.assetField, pb.names())
				!= 1) {
			throw fail(SwapException.Reason.MEMO_MISMATCH);
		}
		if (memo.text.length() > ThorMemo.maxBytes(req.from)) {
			throw fail(SwapException.Reason.MEMO_TOO_LONG);
		}
		ThorMemoParser.verifyOwn(memo, req.to);
		ThorMemoParser.requireCompatible(qa.memo, memo, req.to, qa.expectedOut,
				pa.names());
		ThorMemoParser.requireCompatible(qb.memo, memo, req.to, qb.expectedOut,
				pb.names());
		boolean low = qa.slippageBps > LOW_LIQUIDITY_BPS
				|| qb.slippageBps > LOW_LIQUIDITY_BPS;
		return new Checked(req, qa, qb, lower,
				qa.feeOutbound.max(qb.feeOutbound), memo, expiry, vault, router,
				a.height, b.height, low, bitcoinFeeRate);
	}

	public static void recheckBitcoin(Checked c, ThorClient.Snapshot a,
			ThorClient.Snapshot b, long nowSec, double payingRate)
			throws SwapException {
		if (c.request.from.onEthereum()) throw fail(SwapException.Reason.MALFORMED);
		recheck(c, a, b, nowSec);
		requireBitcoinVault(c.vault, c.vault, a, b);
		long now = inboundRate(a).max(inboundRate(b)).longValue();
		if (!(payingRate >= c.bitcoinFeeRate) || !(payingRate >= now)) {
			throw fail(SwapException.Reason.FEE_RATE_TOO_LOW);
		}
	}

	static void requireBitcoinVault(String vault, String other,
			ThorClient.Snapshot a, ThorClient.Snapshot b) throws SwapException {
		ThorInbound.Entry ia = a.inbound.get(ThorAsset.CHAIN_BTC);
		ThorInbound.Entry ib = b.inbound.get(ThorAsset.CHAIN_BTC);
		if (ia == null || ib == null || !vault.equals(other)
				|| !vault.equals(ia.address) || !vault.equals(ib.address)
				|| !BtcKeys.isValidAddress(vault)
				|| !vault.equals(vault.trim())) {
			throw fail(SwapException.Reason.VAULT_UNCONFIRMED);
		}
	}

	static long bitcoinFeeRate(ThorQuote qa, ThorQuote qb,
			ThorClient.Snapshot a, ThorClient.Snapshot b) throws SwapException {
		for (ThorQuote q : new ThorQuote[] {qa, qb}) {
			if (!q.gasRateUnits.isEmpty()
					&& !BITCOIN_GAS_UNITS.equals(q.gasRateUnits)) {
				throw fail(SwapException.Reason.MALFORMED);
			}
		}
		BigInteger rate = qa.recommendedGasRate.max(qb.recommendedGasRate)
				.max(inboundRate(a)).max(inboundRate(b));
		if (rate.signum() <= 0) throw fail(SwapException.Reason.MALFORMED);
		if (rate.compareTo(BigInteger.valueOf(MAX_BITCOIN_FEE_RATE)) > 0) {
			throw fail(SwapException.Reason.FEES_TOO_HIGH);
		}
		return rate.longValue();
	}

	private static BigInteger inboundRate(ThorClient.Snapshot s)
			throws SwapException {
		ThorInbound.Entry e = s.inbound.get(ThorAsset.CHAIN_BTC);
		if (e == null || (!e.gasRateUnits.isEmpty()
				&& !BITCOIN_GAS_UNITS.equals(e.gasRateUnits))) {
			throw fail(SwapException.Reason.MALFORMED);
		}
		return e.gasRate;
	}

	public static void recheck(Checked c, ThorClient.Snapshot a,
			ThorClient.Snapshot b, long nowSec) throws SwapException {
		ThorClient.QuoteRequest req = c.request;
		requireRunning(a, req.from, req.to);
		requireRunning(b, req.from, req.to);
		if (a.height <= c.heightA || b.height <= c.heightB
				|| Math.abs(a.height - b.height) > MAX_HEIGHT_GAP) {
			throw fail(SwapException.Reason.CHAIN_STALLED);
		}
		requireVault(a, req.from, c.vault);
		requireVault(b, req.from, c.vault);
		if (req.from.onEthereum()) {
			EthAddress router = c.router;
			if (router == null || !router.equals(inboundRouter(a))
					|| !router.equals(inboundRouter(b))) {
				throw fail(SwapException.Reason.ROUTER_UNVERIFIED);
			}
		}
		if (c.expiry - nowSec < CLOSE_BEFORE_EXPIRY_SECONDS
				|| c.expiry - nowSec > MAX_EXPIRY_SECONDS) {
			throw fail(SwapException.Reason.EXPIRED);
		}
	}

	static void requireRunning(ThorClient.Snapshot s, ThorAsset from,
			ThorAsset to) throws SwapException {
		for (String chain : new String[] {from.chain, to.chain}) {
			ThorInbound.Entry e = s.inbound.get(chain);
			if (e == null || e.stopped() || s.mimir.halted(chain)) {
				throw fail(SwapException.Reason.HALTED);
			}
		}
	}

	private static void requireVault(ThorClient.Snapshot s, ThorAsset from,
			String vault) throws SwapException {
		if (!s.vaults.isActive(from.chain, vault)) {
			throw fail(SwapException.Reason.VAULT_UNCONFIRMED);
		}
	}

	@Nullable
	private static EthAddress inboundRouter(ThorClient.Snapshot s) {
		ThorInbound.Entry e = s.inbound.get(ThorAsset.CHAIN_ETH);
		return e == null ? null : e.router;
	}

	private static void requireFees(ThorQuote q, ThorClient.QuoteRequest req)
			throws SwapException {
		if (q.totalBps > MAX_TOTAL_BPS) {
			throw fail(SwapException.Reason.FEES_TOO_HIGH);
		}
		if (!q.feeAsset.equalsIgnoreCase(req.to.pool())) {
			throw fail(SwapException.Reason.MALFORMED);
		}
		ThorAffiliate.Fee fee = req.affiliate;
		if (fee == null) {
			if (q.feeAffiliate.signum() != 0) {
				throw fail(SwapException.Reason.AFFILIATE_MISMATCH);
			}
			return;
		}
		BigInteger gross = q.expectedOut.add(q.feeTotal);
		BigInteger ceiling = gross.multiply(BigInteger.valueOf(fee.bps * 11L))
				.divide(BigInteger.valueOf(10L));
		if (q.feeAffiliate.signum() <= 0
				|| q.feeAffiliate.multiply(BPS).compareTo(ceiling) > 0) {
			throw fail(SwapException.Reason.AFFILIATE_MISMATCH);
		}
	}

	private static void requirePools(ThorPools pools,
			ThorClient.QuoteRequest req) throws SwapException {
		for (ThorAsset asset : new ThorAsset[] {req.from, req.to}) {
			ThorPools.Pool p = pools.get(asset);
			if (p == null || !p.available()) {
				throw fail(SwapException.Reason.POOL_UNAVAILABLE);
			}
		}
	}

	private static void requireSize(ThorClient.QuoteRequest req, ThorPools a,
			ThorPools b) throws SwapException {
		BigInteger limit = SIZE_LIMIT_USD_1E8;
		BigInteger price = BigInteger.ZERO;
		for (ThorPools pools : new ThorPools[] {a, b}) {
			ThorPools.Pool src = pools.get(req.from);
			ThorPools.Pool dst = pools.get(req.to);
			if (src == null || dst == null || src.torPrice == null) {
				throw fail(SwapException.Reason.SIZE_LIMIT);
			}
			BigInteger ls = src.liquidityUsd1e8();
			BigInteger ld = dst.liquidityUsd1e8();
			if (ls == null || ld == null) {
				throw fail(SwapException.Reason.SIZE_LIMIT);
			}
			limit = limit.min(ls.min(ld).divide(
					BigInteger.valueOf(POOL_SHARE_DIVISOR)));
			price = price.max(src.torPrice);
		}
		BigInteger usd = req.amount1e8.multiply(price).divide(E8);
		if (usd.compareTo(limit) > 0) {
			throw fail(SwapException.Reason.SIZE_LIMIT);
		}
	}

	private static SwapException fail(SwapException.Reason r) {
		return new SwapException(r);
	}
}
