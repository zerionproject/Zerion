package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.btc.BtcKeys;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.Erc20Calls;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorCrossCheck {

	public static final long MAX_HEIGHT_GAP = 20;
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
	public static final BigInteger SIZE_LIMIT_BTC_1E8 =
			BigInteger.valueOf(25_000_000L);
	public static final BigInteger SIZE_LIMIT_ETH_1E8 =
			BigInteger.valueOf(500_000_000L);
	public static final BigInteger SIZE_LIMIT_STABLE_1E8 =
			BigInteger.valueOf(5_500L).multiply(BigInteger.valueOf(100_000_000L));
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
		public final boolean named;
		public final int shownDecimals;

		Checked(ThorClient.QuoteRequest request, ThorQuote quoteA,
				ThorQuote quoteB, BigInteger lowerOut, BigInteger outboundFee,
				ThorMemo memo,
				long expiry, String vault, @Nullable EthAddress router,
				long heightA, long heightB, boolean lowLiquidity,
				long bitcoinFeeRate, boolean named, int shownDecimals) {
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
			this.named = named;
			this.shownDecimals = shownDecimals;
		}
	}

	private ThorCrossCheck() {
	}

	public static boolean named(ThorClient.Snapshot a, ThorClient.Snapshot b) {
		return ThorAffiliate.named(a.name, b.name, a.height, b.height);
	}

	public static void ready(ThorClient.QuoteRequest req,
			ThorClient.Snapshot a, ThorClient.Snapshot b)
			throws SwapException {
		if (a.endpoint.url.equals(b.endpoint.url)
				|| a.endpoint.sameOperator(b.endpoint)) {
			throw fail(SwapException.Reason.NEED_TWO_SOURCES);
		}
		ThorPools pa = a.pools;
		ThorPools pb = b.pools;
		if (pa == null || pb == null) throw fail(SwapException.Reason.MALFORMED);
		if (!req.to.supported() || req.to.own == req.from) {
			throw fail(SwapException.Reason.UNSUPPORTED_PAIR);
		}
		if (req.target.chain != req.to.chainInfo()) {
			throw fail(SwapException.Reason.DESTINATION_INVALID);
		}
		requireRunning(a, req.from, req.to);
		requireRunning(b, req.from, req.to);
		if (Math.abs(a.height - b.height) > MAX_HEIGHT_GAP) {
			throw fail(SwapException.Reason.CHAIN_STALLED);
		}
		if (ThorAffiliate.byName(req.affiliate) && !named(a, b)) {
			throw fail(SwapException.Reason.AFFILIATE_MISMATCH);
		}
		requirePools(pa, pb, req);
		requireSize(req, pa, pb);
		requireNotTheirs(req.target, a, b);
		ThorMemo.requireRoom(req.from, req.to, req.target, req.affiliate,
				pa.names());
	}

	static int shownDecimals(ThorPools a, ThorPools b, SwapAsset to) {
		if (to.isRune()) return ThorAsset.THOR_DECIMALS;
		ThorPools.Pool pa = a.get(to.pool());
		ThorPools.Pool pb = b.get(to.pool());
		if (pa == null || pb == null || pa.decimals != pb.decimals
				|| pa.decimals <= 0 || pa.decimals >= ThorAsset.THOR_DECIMALS) {
			return ThorAsset.THOR_DECIMALS;
		}
		return pa.decimals;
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
		if (!req.to.supported() || req.to.own == req.from) {
			throw fail(SwapException.Reason.UNSUPPORTED_PAIR);
		}
		if (req.target.chain != req.to.chainInfo()) {
			throw fail(SwapException.Reason.DESTINATION_INVALID);
		}
		requireRunning(a, req.from, req.to);
		requireRunning(b, req.from, req.to);
		if (Math.abs(a.height - b.height) > MAX_HEIGHT_GAP) {
			throw fail(SwapException.Reason.CHAIN_STALLED);
		}
		boolean named = named(a, b);
		if (ThorAffiliate.byName(req.affiliate) && !named) {
			throw fail(SwapException.Reason.AFFILIATE_MISMATCH);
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
		BigInteger minIn = qa.recommendedMin.max(qb.recommendedMin);
		BigInteger dust = qa.dustThreshold.max(qb.dustThreshold);
		if (req.amount1e8.compareTo(minIn) < 0
				|| req.amount1e8.compareTo(dust) <= 0) {
			throw fail(SwapException.Reason.BELOW_MINIMUM);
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
		requirePools(pa, pb, req);
		requireSize(req, pa, pb);
		requireNotTheirs(req.target, a, b);
		BigInteger limit = ThorMemo.limitFor(lower, req.toleranceBps);
		ThorMemo memo = ThorMemo.build(req.from, req.to, req.target,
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
				a.height, b.height, low, bitcoinFeeRate, named,
				shownDecimals(pa, pb, req.to));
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
		if (ia == null || ib == null || !bitcoinVault(vault, a, b)
				|| !bitcoinVault(other, a, b)) {
			throw fail(SwapException.Reason.VAULT_UNCONFIRMED);
		}
	}

	private static boolean bitcoinVault(String vault, ThorClient.Snapshot a,
			ThorClient.Snapshot b) {
		return BtcKeys.isValidAddress(vault) && vault.equals(vault.trim())
				&& vault.equals(vault.toLowerCase(Locale.ROOT))
				&& usable(a, ThorAsset.CHAIN_BTC, vault)
				&& usable(b, ThorAsset.CHAIN_BTC, vault);
	}

	private static boolean usable(ThorClient.Snapshot s, String chain,
			String vault) {
		if (!s.vaults.isActive(chain, vault) || !s.vaults.keyed(chain, vault)) {
			return false;
		}
		for (String key : s.vaults.keysOf(chain, vault)) {
			if (s.mimir.compromised(key)) return false;
		}
		return true;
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

	public static List<SwapAsset> offered(ThorClient.Snapshot a,
			ThorClient.Snapshot b) throws SwapException {
		if (a.endpoint.url.equals(b.endpoint.url)
				|| a.endpoint.sameOperator(b.endpoint)) {
			throw fail(SwapException.Reason.NEED_TWO_SOURCES);
		}
		ThorPools pa = a.pools;
		ThorPools pb = b.pools;
		if (pa == null || pb == null) throw fail(SwapException.Reason.MALFORMED);
		if (Math.abs(a.height - b.height) > MAX_HEIGHT_GAP) {
			throw fail(SwapException.Reason.CHAIN_STALLED);
		}
		List<SwapAsset> own = new ArrayList<>();
		List<SwapAsset> rest = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (ThorPools.Pool p : pa.all()) {
			SwapAsset asset = SwapAsset.parse(p.asset);
			if (asset == null || asset.isRune() || !asset.supported()) continue;
			ThorPools.Pool q = pb.get(p.asset);
			if (q == null || !sameListing(p, q)) continue;
			if (!running(a, asset.chain) || !running(b, asset.chain)) continue;
			if (!seen.add(asset.pool())) continue;
			if (asset.own != null) own.add(asset);
			else rest.add(asset);
		}
		if (running(a, SwapChain.THOR.id()) && running(b, SwapChain.THOR.id())) {
			rest.add(SwapAsset.rune());
		}
		Collections.sort(own, (x, y) -> {
			ThorAsset ox = x.own;
			ThorAsset oy = y.own;
			return Integer.compare(ox == null ? 0 : ox.ordinal(),
					oy == null ? 0 : oy.ordinal());
		});
		Collections.sort(rest, (x, y) -> {
			int bySymbol = x.symbol.compareTo(y.symbol);
			return bySymbol != 0 ? bySymbol : x.pool().compareTo(y.pool());
		});
		List<SwapAsset> out = new ArrayList<>(own);
		out.addAll(rest);
		return Collections.unmodifiableList(out);
	}

	private static boolean sameListing(ThorPools.Pool p, ThorPools.Pool q) {
		return p.asset.equals(q.asset) && p.open() && q.open();
	}

	public static void recheck(Checked c, ThorClient.Snapshot a,
			ThorClient.Snapshot b, long nowSec) throws SwapException {
		ThorClient.QuoteRequest req = c.request;
		if (namedNow(req, a, b) != ThorAffiliate.byName(req.affiliate)) {
			throw fail(SwapException.Reason.REVIEW_AGAIN);
		}
		requireRunning(a, req.from, req.to);
		requireRunning(b, req.from, req.to);
		if (Math.max(a.height, b.height) <= Math.max(c.heightA, c.heightB)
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
		ThorPools pa = a.pools;
		ThorPools pb = b.pools;
		if (pa == null || pb == null) throw fail(SwapException.Reason.MALFORMED);
		requirePools(pa, pb, req);
		requireNotTheirs(req.target, a, b);
		if (!c.memo.assetField.equals(req.to.pool())
				&& (ThorMemoParser.suffixMatches(c.memo.assetField, pa.names())
				!= 1 || ThorMemoParser.suffixMatches(c.memo.assetField,
				pb.names()) != 1)) {
			throw fail(SwapException.Reason.MEMO_MISMATCH);
		}
	}

	private static boolean namedNow(ThorClient.QuoteRequest req,
			ThorClient.Snapshot a, ThorClient.Snapshot b) {
		if (!named(a, b)) return false;
		if (req.from.onEthereum()) return true;
		ThorPools pools = a.pools;
		ThorAffiliate.Fee fee = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, req.from, true);
		return pools != null && fee != null && ThorMemo.carries(req.from,
				req.to, req.target, fee, pools.names());
	}

	static void requireRunning(ThorClient.Snapshot s, ThorAsset from,
			SwapAsset to) throws SwapException {
		if (!running(s, from.chain) || !running(s, to.chain)) {
			throw fail(SwapException.Reason.HALTED);
		}
	}

	static boolean running(ThorClient.Snapshot s, String chain) {
		SwapChain c = SwapChain.of(chain);
		if (c == null || s.inbound.globalPaused()) return false;
		if (c.hasInbound()) {
			ThorInbound.Entry e = s.inbound.get(chain);
			if (e == null || e.stopped()) return false;
		}
		return !s.mimir.halted(chain, s.height);
	}

	static void requireNotTheirs(SwapAddress.Checked target,
			ThorClient.Snapshot a, ThorClient.Snapshot b) throws SwapException {
		String d = SwapAddress.normal(target.memo);
		for (ThorClient.Snapshot s : new ThorClient.Snapshot[] {a, b}) {
			boolean theirs = s.inbound.names(d) || s.vaults.names(d);
			ThorQuote q = s.quote;
			if (q != null) {
				EthAddress r = q.router;
				theirs |= SwapAddress.normal(q.inboundAddress).equals(d)
						|| (r != null && r.toLowerHex().equals(d));
			}
			ThorPools p = s.pools;
			if (p != null) theirs |= p.namesContract(d);
			if (theirs) throw fail(SwapException.Reason.DESTINATION_NETWORK);
		}
	}

	private static void requireVault(ThorClient.Snapshot s, ThorAsset from,
			String vault) throws SwapException {
		if (!usable(s, from.chain, vault)) {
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
		int least = req.from.onEthereum() ? 1 : 0;
		if (q.feeAffiliate.signum() < least
				|| q.feeAffiliate.multiply(BPS).compareTo(ceiling) > 0) {
			throw fail(SwapException.Reason.AFFILIATE_MISMATCH);
		}
	}

	static void requirePools(ThorPools a, ThorPools b,
			ThorClient.QuoteRequest req) throws SwapException {
		for (ThorPools pools : new ThorPools[] {a, b}) {
			ThorPools.Pool p = pools.get(req.from);
			if (p == null || !p.open()) {
				throw fail(SwapException.Reason.POOL_UNAVAILABLE);
			}
		}
		if (req.to.isRune()) return;
		ThorPools.Pool pa = a.get(req.to.pool());
		ThorPools.Pool pb = b.get(req.to.pool());
		if (pa == null || pb == null || !pa.open() || !pb.open()) {
			throw fail(SwapException.Reason.POOL_UNAVAILABLE);
		}
		if (req.to.own == null && (!pa.asset.equals(req.to.pool())
				|| !pb.asset.equals(req.to.pool()))) {
			throw fail(SwapException.Reason.POOL_UNAVAILABLE);
		}
	}

	private static void requireSize(ThorClient.QuoteRequest req, ThorPools a,
			ThorPools b) throws SwapException {
		if (req.amount1e8.compareTo(coinLimit1e8(req.from)) > 0) {
			throw fail(SwapException.Reason.SIZE_LIMIT);
		}
		BigInteger limit = SIZE_LIMIT_USD_1E8;
		BigInteger price = BigInteger.ZERO;
		for (ThorPools pools : new ThorPools[] {a, b}) {
			ThorPools.Pool src = pools.get(req.from);
			if (src == null || src.torPrice == null) {
				throw fail(SwapException.Reason.SIZE_LIMIT);
			}
			BigInteger smallest = src.liquidityUsd1e8();
			if (smallest == null) throw fail(SwapException.Reason.SIZE_LIMIT);
			if (!req.to.isRune()) {
				ThorPools.Pool dst = pools.get(req.to.pool());
				BigInteger ld = dst == null ? null : dst.liquidityUsd1e8();
				if (ld == null) throw fail(SwapException.Reason.SIZE_LIMIT);
				smallest = smallest.min(ld);
			}
			limit = limit.min(smallest.divide(
					BigInteger.valueOf(POOL_SHARE_DIVISOR)));
			price = price.max(src.torPrice);
		}
		BigInteger usd = req.amount1e8.multiply(price).divide(E8);
		if (usd.compareTo(limit) > 0) {
			throw fail(SwapException.Reason.SIZE_LIMIT);
		}
	}

	static BigInteger coinLimit1e8(ThorAsset from) {
		switch (from) {
			case BTC:
				return SIZE_LIMIT_BTC_1E8;
			case ETH:
				return SIZE_LIMIT_ETH_1E8;
			case DAI:
			case USDT:
			case USDC:
				return SIZE_LIMIT_STABLE_1E8;
			default:
				return BigInteger.ZERO;
		}
	}

	private static SwapException fail(SwapException.Reason r) {
		return new SwapException(r);
	}
}
