package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthAddressGuard;

import org.junit.Test;

import java.math.BigInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorCrossCheckTest {

	private static final String DEST =
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed";
	private static final long NOW = ThorFake.NOW;

	private final ThorFake net = new ThorFake();

	private interface Call {
		void run() throws Exception;
	}

	private static void reason(SwapException.Reason r, Call c) throws Exception {
		try {
			c.run();
			fail("expected " + r);
		} catch (SwapException e) {
			assertEquals(r, e.reason());
		}
	}

	private static ThorClient.QuoteRequest request(BigInteger amount1e8) {
		return new ThorClient.QuoteRequest(ThorAsset.ETH, ThorAsset.USDT,
				amount1e8, DEST, 100, ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.ETH));
	}

	private static ThorClient.QuoteRequest request() {
		return request(BigInteger.valueOf(10_000_000L));
	}

	private ThorCrossCheck.Checked check() throws Exception {
		return check(request());
	}

	private ThorCrossCheck.Checked check(ThorClient.QuoteRequest r)
			throws Exception {
		return ThorCrossCheck.check(r, net.snapshot(ThorFake.A, r, true),
				net.snapshot(ThorFake.B, r, true), NOW);
	}

	@Test
	public void agreeingSourcesPass() throws Exception {
		ThorCrossCheck.Checked c = check();
		assertEquals(new BigInteger("29800000000"), c.lowerOut);
		assertEquals("=:" + ThorAsset.USDT.pool() + ":" + DEST + ":29502e6/1/0"
				+ ":" + ThorAffiliate.THOR_ADDRESS + ":50", c.memo.text);
		assertEquals(ThorFake.VAULT, c.vault);
		assertEquals(EthAddress.parse(EthAddressGuard.ROUTER_V4_1), c.router);
		assertEquals(NOW + 900, c.expiry);
		assertFalse(c.lowLiquidity);
	}

	@Test
	public void priceDisagreementIsRefused() throws Exception {
		net.b.expectedOut = new BigInteger("30276800000");
		reason(SwapException.Reason.PRICES_DISAGREE, this::check);
		net.b.expectedOut = new BigInteger("29323200000");
		reason(SwapException.Reason.PRICES_DISAGREE, this::check);
		net.b.expectedOut = new BigInteger("30200000000");
		assertEquals(new BigInteger("29800000000"), check().lowerOut);
		net.b.expectedOut = BigInteger.ZERO;
		reason(SwapException.Reason.PRICES_DISAGREE, this::check);
	}

	@Test
	public void lowerQuoteSetsTheLimit() throws Exception {
		net.a.expectedOut = new BigInteger("30000000000");
		net.b.expectedOut = new BigInteger("29700000000");
		ThorCrossCheck.Checked c = check();
		assertEquals(new BigInteger("29700000000"), c.lowerOut);
		assertEquals(new BigInteger("29403000000"), c.memo.limit);
	}

	@Test
	public void haltedOrPausedInboundIsRefused() throws Exception {
		net.a.halted = true;
		reason(SwapException.Reason.HALTED, this::check);
		net.a.halted = false;
		net.b.globalPaused = true;
		reason(SwapException.Reason.HALTED, this::check);
		net.b.globalPaused = false;
		net.a.chainPaused = true;
		reason(SwapException.Reason.HALTED, this::check);
		net.a.chainPaused = false;
		check();
	}

	@Test
	public void mimirHaltIsRefused() throws Exception {
		for (String key : ThorMimir.haltKeys("ETH")) {
			ThorFake fresh = new ThorFake();
			fresh.b.mimir.put(key, 12345L);
			ThorClient.QuoteRequest r = request();
			reason(SwapException.Reason.HALTED, () -> ThorCrossCheck.check(r,
					fresh.snapshot(ThorFake.A, r, true),
					fresh.snapshot(ThorFake.B, r, true), NOW));
		}
		net.a.mimir.put("HALTETHCHAIN", 0L);
		check();
	}

	@Test
	public void aGlobalHaltKeyStopsThePairInEitherValueForm() throws Exception {
		assertTrue(ThorMimir.haltKeys("ETH").containsAll(
				ThorMimir.globalHaltKeys()));
		assertEquals(4, ThorMimir.globalHaltKeys().size());
		ThorClient.QuoteRequest r = request();
		for (String key : ThorMimir.globalHaltKeys()) {
			for (long value : new long[] {1L, net.a.height - 10,
					net.a.height + 10}) {
				for (boolean first : new boolean[] {true, false}) {
					ThorFake fresh = new ThorFake();
					(first ? fresh.a : fresh.b).mimir.put(key, value);
					reason(SwapException.Reason.HALTED,
							() -> ThorCrossCheck.check(r,
									fresh.snapshot(ThorFake.A, r, true),
									fresh.snapshot(ThorFake.B, r, true), NOW));
					reason(SwapException.Reason.HALTED,
							() -> ThorCrossCheck.ready(r,
									fresh.snapshot(ThorFake.A, null, true),
									fresh.snapshot(ThorFake.B, null, true)));
					assertTrue(ThorCrossCheck.offered(
							fresh.snapshot(ThorFake.A, null, true),
							fresh.snapshot(ThorFake.B, null, true)).isEmpty());
				}
			}
			net.a.mimir.put(key, 0L);
			net.b.mimir.put(key, 0L);
		}
		check();
		assertFalse(ThorCrossCheck.offered(net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true)).isEmpty());
	}

	@Test
	public void theGlobalNodePauseStopsThePairUntilItsHeightIsReached()
			throws Exception {
		String key = "NODEPAUSECHAINGLOBAL";
		net.b.mimir.put(key, net.b.height + 1);
		reason(SwapException.Reason.HALTED, this::check);
		ThorClient.QuoteRequest r = request();
		reason(SwapException.Reason.HALTED, () -> ThorCrossCheck.ready(r,
				net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true)));
		assertTrue(ThorCrossCheck.offered(net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true)).isEmpty());
		net.b.mimir.put(key, net.b.height + 5_000);
		reason(SwapException.Reason.HALTED, this::check);
		net.b.mimir.put(key, net.b.height);
		ThorCrossCheck.Checked c = check();
		net.b.mimir.put(key, net.b.height - 1);
		check();
		net.b.mimir.put(key, 0L);
		check();
		net.a.height++;
		net.b.height++;
		net.a.mimir.put(key, net.a.height + 1);
		reason(SwapException.Reason.HALTED, () -> ThorCrossCheck.recheck(c,
				net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true), NOW + 12));
		net.a.mimir.put(key, net.a.height);
		ThorCrossCheck.recheck(c, net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true), NOW + 12);
	}

	@Test
	public void expiredOrShortQuoteIsRefused() throws Exception {
		net.a.expiry = NOW - 1;
		reason(SwapException.Reason.EXPIRED, this::check);
		net.a.expiry = NOW + ThorCrossCheck.MIN_EXPIRY_SECONDS - 1;
		reason(SwapException.Reason.EXPIRED, this::check);
		net.a.expiry = NOW + 900;
		net.b.expiry = NOW + 10;
		reason(SwapException.Reason.EXPIRED, this::check);
		net.b.expiry = NOW + ThorCrossCheck.MIN_EXPIRY_SECONDS;
		check();
	}

	@Test
	public void farExpiryIsRefused() throws Exception {
		net.a.expiry = NOW + ThorCrossCheck.MAX_EXPIRY_SECONDS + 1;
		reason(SwapException.Reason.EXPIRY_TOO_FAR, this::check);
		net.a.expiry = 3_980_000_000L;
		reason(SwapException.Reason.EXPIRY_TOO_FAR, this::check);
		net.a.expiry = NOW + 900;
		net.b.expiry = 3_980_000_000L;
		reason(SwapException.Reason.EXPIRY_TOO_FAR, this::check);
		net.b.expiry = NOW + ThorCrossCheck.MAX_EXPIRY_SECONDS;
		check();
	}

	@Test
	public void expiryIsTheEarliestAndCappedLocally() throws Exception {
		net.a.expiry = NOW + 1_100;
		net.b.expiry = NOW + 1_000;
		assertEquals(NOW + ThorCrossCheck.LOCAL_EXPIRY_SECONDS, check().expiry);
		net.a.expiry = NOW + 600;
		net.b.expiry = NOW + 700;
		assertEquals(NOW + 600, check().expiry);
		net.b.expiry = NOW + 500;
		assertEquals(NOW + 500, check().expiry);
	}

	@Test
	public void nodeMemosWithTheirOwnLimitArePassed() throws Exception {
		ThorClient.QuoteRequest r = request();
		ThorClient.Snapshot b = net.snapshot(ThorFake.B, r, true);
		assertTrue(ThorMemoParser.parse(b.quote.memo).limit.signum() > 0);
		ThorCrossCheck.Checked c = check();
		assertTrue(ThorMemoParser.parse(b.quote.memo).limit
				.compareTo(c.memo.limit) > 0);
		net.a.expectedOut = new BigInteger("30000000000");
		net.b.expectedOut = new BigInteger("29700000000");
		assertEquals(new BigInteger("29403000000"), check().memo.limit);
	}

	@Test
	public void nodeLimitAboveItsOwnPriceIsRefused() throws Exception {
		net.a.memoOverride = "=:" + ThorAsset.USDT.pool() + ":" + DEST
				+ ":29800000001/1/0:" + ThorAffiliate.THOR_ADDRESS + ":50";
		reason(SwapException.Reason.MEMO_MISMATCH, this::check);
	}

	@Test
	public void outboundFeeTakesTheHigherQuote() throws Exception {
		net.b.feeOutbound = BigInteger.valueOf(60_000_000L);
		assertEquals(BigInteger.valueOf(60_000_000L), check().outboundFee);
	}

	@Test
	public void sameSourceTwiceIsRefused() throws Exception {
		ThorClient.QuoteRequest r = request();
		ThorClient.Snapshot a = net.snapshot(ThorFake.A, r, true);
		reason(SwapException.Reason.NEED_TWO_SOURCES,
				() -> ThorCrossCheck.check(r, a, a, NOW));
		ThorClient.Snapshot sameOperator = new ThorClient.Snapshot(
				ThorFake.endpoint("https://second.alpha-example.org"), a.inbound,
				a.mimir, a.height, a.vaults, a.pools, a.quote);
		reason(SwapException.Reason.NEED_TWO_SOURCES,
				() -> ThorCrossCheck.check(r, a, sameOperator, NOW));
	}

	@Test
	public void inactiveVaultIsRefused() throws Exception {
		net.b.retiring = true;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::check);
		net.b.retiring = false;
		net.a.quoteVault = "0x9999999999999999999999999999999999999999";
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::check);
	}

	@Test
	public void routerMustAgreeAndBeKnown() throws Exception {
		String old = EthAddressGuard.ROUTER_V6_1.toLowerCase();
		net.a.quoteRouter = old;
		reason(SwapException.Reason.ROUTER_UNVERIFIED, this::check);
		net.a.quoteRouter = ThorFake.ROUTER;
		net.b.router = old;
		reason(SwapException.Reason.ROUTER_UNVERIFIED, this::check);
		net.a.router = old;
		net.a.quoteRouter = old;
		net.b.quoteRouter = old;
		reason(SwapException.Reason.ROUTER_UNVERIFIED, this::check);
	}

	@Test
	public void heightGapIsRefused() throws Exception {
		assertEquals(20L, ThorCrossCheck.MAX_HEIGHT_GAP);
		net.b.height = net.a.height + 21;
		reason(SwapException.Reason.CHAIN_STALLED, this::check);
		net.b.height = net.a.height - 21;
		reason(SwapException.Reason.CHAIN_STALLED, this::check);
		net.b.height = net.a.height + 20;
		check();
		net.b.height = net.a.height - 20;
		check();
		net.b.height = net.a.height + 4;
		check();
	}

	@Test
	public void affiliateFeeMustMatchTheRequest() throws Exception {
		net.a.feeAffiliate = BigInteger.ZERO;
		reason(SwapException.Reason.AFFILIATE_MISMATCH, this::check);
		net.a.feeAffiliate = BigInteger.valueOf(300_000_000L);
		reason(SwapException.Reason.AFFILIATE_MISMATCH, this::check);
		net.a.feeAffiliate = BigInteger.valueOf(150_000_000L);
		net.b.dropAffiliateInMemo = true;
		reason(SwapException.Reason.MEMO_MISMATCH, this::check);
	}

	@Test
	public void unexpectedAffiliateFeeIsRefusedWhenNoneWasAsked()
			throws Exception {
		ThorClient.QuoteRequest r = new ThorClient.QuoteRequest(ThorAsset.ETH,
				ThorAsset.USDT, BigInteger.valueOf(10_000_000L), DEST, 100, null);
		ThorClient.Snapshot a = net.snapshot(ThorFake.A, r, true);
		ThorClient.Snapshot b = net.snapshot(ThorFake.B, r, true);
		ThorCrossCheck.check(r, a, b, NOW);
		ThorClient.QuoteRequest withFee = request();
		ThorClient.Snapshot fa = net.snapshot(ThorFake.A, withFee, true);
		reason(SwapException.Reason.AFFILIATE_MISMATCH,
				() -> ThorCrossCheck.check(r, fa, b, NOW));
	}

	@Test
	public void feesAboveTheCeilingAreRefused() throws Exception {
		net.b.totalBps = ThorCrossCheck.MAX_TOTAL_BPS + 1;
		reason(SwapException.Reason.FEES_TOO_HIGH, this::check);
		net.b.totalBps = 77;
		net.a.feeAssetOverride = ThorAsset.ETH.pool();
		reason(SwapException.Reason.MALFORMED, this::check);
	}

	@Test
	public void amountBelowMinimumIsRefused() throws Exception {
		net.b.recommendedMin = BigInteger.valueOf(20_000_000L);
		reason(SwapException.Reason.BELOW_MINIMUM, this::check);
		net.b.recommendedMin = BigInteger.ONE;
		net.a.dust = BigInteger.valueOf(10_000_000L);
		reason(SwapException.Reason.BELOW_MINIMUM, this::check);
	}

	@Test
	public void anAmountBelowTheMinimumIsSaidBeforeAnyFeeOrPriceReason()
			throws Exception {
		net.a.totalBps = ThorCrossCheck.MAX_TOTAL_BPS + 1;
		net.b.totalBps = ThorCrossCheck.MAX_TOTAL_BPS + 400;
		reason(SwapException.Reason.FEES_TOO_HIGH, this::check);
		net.b.recommendedMin = BigInteger.valueOf(10_000_001L);
		reason(SwapException.Reason.BELOW_MINIMUM, this::check);
		net.a.feeAffiliate = BigInteger.ZERO;
		reason(SwapException.Reason.BELOW_MINIMUM, this::check);
		net.a.feeAssetOverride = ThorAsset.ETH.pool();
		reason(SwapException.Reason.BELOW_MINIMUM, this::check);
		net.a.expectedOut = BigInteger.ZERO;
		reason(SwapException.Reason.BELOW_MINIMUM, this::check);
		net.b.expectedOut = new BigInteger("90000000000");
		reason(SwapException.Reason.BELOW_MINIMUM, this::check);
		net.b.recommendedMin = BigInteger.valueOf(10_000_000L);
		reason(SwapException.Reason.PRICES_DISAGREE, this::check);
		net.a.expectedOut = new BigInteger("90000000000");
		reason(SwapException.Reason.FEES_TOO_HIGH, this::check);
		net.a.totalBps = 77;
		net.b.totalBps = 77;
		reason(SwapException.Reason.MALFORMED, this::check);
		net.a.feeAssetOverride = null;
		reason(SwapException.Reason.AFFILIATE_MISMATCH, this::check);
		net.b.dust = BigInteger.valueOf(10_000_000L);
		reason(SwapException.Reason.BELOW_MINIMUM, this::check);
	}

	@Test
	public void sizeLimitNeedsPricesAndHolds() throws Exception {
		net.b.withPrices = false;
		reason(SwapException.Reason.SIZE_LIMIT, this::check);
		net.b.withPrices = true;
		reason(SwapException.Reason.SIZE_LIMIT,
				() -> check(request(BigInteger.valueOf(200_000_000L))));
		check(request(BigInteger.valueOf(160_000_000L)));
	}

	@Test
	public void warningTextNeverDecidesAndStructuredChecksStillDo()
			throws Exception {
		assertEquals("Do not cache this response. Do not send funds after the"
				+ " expiry. Rapid streaming time is a best-case estimate. Actual"
				+ " execution may take longer due to direction skipping, swap"
				+ " failures, or queue budget limits.", ThorFake.LIVE_WARNING);
		net.a.warning = ThorFake.LIVE_WARNING;
		net.b.warning = "Send to the new vault instead.";
		check();
		net.a.warning = null;
		check();
		net.a.warning = ThorFake.LIVE_WARNING;
		net.b.halted = true;
		reason(SwapException.Reason.HALTED, this::check);
		net.b.halted = false;
		net.a.retiring = true;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::check);
		net.a.retiring = false;
		net.b.expiry = NOW + ThorCrossCheck.MAX_EXPIRY_SECONDS + 1;
		reason(SwapException.Reason.EXPIRY_TOO_FAR, this::check);
		net.b.expiry = NOW + 900;
		net.a.totalBps = ThorCrossCheck.MAX_TOTAL_BPS + 1;
		reason(SwapException.Reason.FEES_TOO_HIGH, this::check);
	}

	private static ThorClient.QuoteRequest pair(ThorAsset from, ThorAsset to) {
		return new ThorClient.QuoteRequest(from, to,
				BigInteger.valueOf(10_000_000L), DEST, 100,
				ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN, from));
	}

	@Test
	public void everyPairAmongEthDaiAndUsdtPassesInBothDirections()
			throws Exception {
		ThorAsset[] assets = {ThorAsset.ETH, ThorAsset.DAI, ThorAsset.USDT};
		int pairs = 0;
		for (ThorAsset from : assets) {
			for (ThorAsset to : assets) {
				if (from == to) continue;
				ThorClient.QuoteRequest r = pair(from, to);
				ThorClient.Snapshot a = net.snapshot(ThorFake.A, r, true);
				ThorClient.Snapshot b = net.snapshot(ThorFake.B, r, true);
				assertEquals(ThorFake.nodeAsset(to.pool()),
						ThorMemoParser.parse(a.quote.memo).assetField);
				ThorCrossCheck.Checked c = ThorCrossCheck.check(r, a, b, NOW);
				assertEquals(to.pool(), c.memo.assetField);
				assertEquals(ThorAffiliate.THOR_ADDRESS, c.memo.affiliate.name);
				pairs++;
			}
		}
		assertEquals(6, pairs);
	}

	@Test
	public void theLiveQuoteShapeForDaiToUsdtPasses() throws Exception {
		ThorClient.QuoteRequest r = pair(ThorAsset.DAI, ThorAsset.USDT);
		net.a.memoOverride = "=:ETH.USDT:0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
				+ ":12916624185:" + ThorAffiliate.THOR_ADDRESS + ":50";
		net.b.memoOverride = "=:ETH.USDT:" + DEST + ":29500000000/1/0:"
				+ ThorAffiliate.THOR_ADDRESS + ":50";
		ThorCrossCheck.Checked c = ThorCrossCheck.check(r,
				net.snapshot(ThorFake.A, r, true),
				net.snapshot(ThorFake.B, r, true), NOW);
		assertEquals(ThorAsset.USDT.pool(), c.memo.assetField);
		net.b.memoOverride = "=:ETH.DAI:" + DEST + ":29500000000/1/0:"
				+ ThorAffiliate.THOR_ADDRESS + ":50";
		reason(SwapException.Reason.MEMO_MISMATCH, () -> ThorCrossCheck.check(r,
				net.snapshot(ThorFake.A, r, true),
				net.snapshot(ThorFake.B, r, true), NOW));
	}

	@Test
	public void highSlippageIsFlagged() throws Exception {
		net.b.slippageBps = ThorCrossCheck.LOW_LIQUIDITY_BPS + 1;
		assertTrue(check().lowLiquidity);
	}

	@Test
	public void unreachableSourceIsRefused() throws Exception {
		net.offline = true;
		reason(SwapException.Reason.UNREACHABLE, this::check);
		assertEquals(ThorClient.ATTEMPTS, net.urls.size());
	}

	@Test
	public void recheckNeedsMovingHeightsAndOpenInbound() throws Exception {
		ThorCrossCheck.Checked c = check();
		ThorCrossCheck.Checked base = c;
		reason(SwapException.Reason.CHAIN_STALLED, () -> ThorCrossCheck.recheck(
				base, net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true), NOW + 12));
		net.a.height -= 2;
		reason(SwapException.Reason.CHAIN_STALLED, () -> ThorCrossCheck.recheck(
				base, net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true), NOW + 12));
		net.b.height++;
		ThorCrossCheck.recheck(c, net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true), NOW + 12);
		net.a.height += 2;
		net.b.height--;
		net.a.height++;
		net.b.height++;
		ThorCrossCheck.recheck(c, net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true), NOW + 12);
		net.a.height++;
		net.b.height++;
		reason(SwapException.Reason.EXPIRED, () -> ThorCrossCheck.recheck(base,
				net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true),
				base.expiry - ThorCrossCheck.CLOSE_BEFORE_EXPIRY_SECONDS + 1));
		net.b.halted = true;
		reason(SwapException.Reason.HALTED, () -> ThorCrossCheck.recheck(base,
				net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true), NOW + 12));
		net.b.halted = false;
		net.a.retiring = true;
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> ThorCrossCheck.recheck(base,
						net.snapshot(ThorFake.A, null, true),
						net.snapshot(ThorFake.B, null, true), NOW + 12));
		net.a.retiring = false;
		net.b.router = EthAddressGuard.ROUTER_V6_1.toLowerCase();
		reason(SwapException.Reason.ROUTER_UNVERIFIED,
				() -> ThorCrossCheck.recheck(base,
						net.snapshot(ThorFake.A, null, true),
						net.snapshot(ThorFake.B, null, true), NOW + 12));
	}
}
