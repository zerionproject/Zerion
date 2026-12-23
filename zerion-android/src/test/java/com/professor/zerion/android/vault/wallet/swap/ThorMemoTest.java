package com.professor.zerion.android.vault.wallet.swap;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorMemoTest {

	private static final String ETH_DEST =
			"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
	private static final String ETH_DEST_LOWER =
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed";
	private static final String BTC_DEST =
			"bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4";
	private static final String AFF =
			":thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw:50";
	private static final List<String> POOLS = Arrays.asList(
			ThorAsset.BTC.pool(), ThorAsset.ETH.pool(), ThorAsset.DAI.pool(),
			ThorAsset.USDT.pool());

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

	private static ThorAffiliate.Fee ethFee() {
		ThorAffiliate.Fee f = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.ETH);
		assertNotNull(f);
		return f;
	}

	@Test
	public void affiliateConstantsAreValidAddresses() {
		assertTrue(ThorAffiliate.validAddress(ThorAffiliate.THOR_ADDRESS, "thor"));
		assertTrue(ThorAffiliate.validAddress(ThorAffiliate.MAYA_ADDRESS, "maya"));
		assertFalse(ThorAffiliate.validAddress(ThorAffiliate.THOR_ADDRESS, "maya"));
		assertFalse(ThorAffiliate.validAddress(
				ThorAffiliate.THOR_ADDRESS.toUpperCase(), "thor"));
		assertFalse(ThorAffiliate.validAddress(
				ThorAffiliate.THOR_ADDRESS.substring(0, 42) + "x", "thor"));
		assertEquals("thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw",
				ThorAffiliate.THOR_ADDRESS);
		assertEquals("maya1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s4z2ua7",
				ThorAffiliate.MAYA_ADDRESS);
		assertEquals(50, ThorAffiliate.BPS);
	}

	@Test
	public void ethereumOriginCarriesTheAffiliate() {
		for (ThorAsset from : new ThorAsset[] {ThorAsset.ETH, ThorAsset.DAI,
				ThorAsset.USDT}) {
			ThorAffiliate.Fee f = ThorAffiliate.forSwap(
					ThorAffiliate.Route.THORCHAIN, from);
			assertNotNull(f);
			assertEquals(ThorAffiliate.THOR_ADDRESS, f.name);
			assertEquals(50, f.bps);
		}
	}

	@Test
	public void bitcoinOriginCarriesTheNameOrNothing() {
		assertNull(ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
				ThorAsset.BTC));
		assertNull(ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
				ThorAsset.BTC, false));
		ThorAffiliate.Fee named = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.BTC, true);
		assertNotNull(named);
		assertEquals("zerionproject", named.name);
		assertEquals(50, named.bps);
		assertTrue(ThorAffiliate.byName(named));
		assertNull(ThorAffiliate.forSwap(ThorAffiliate.Route.MAYA,
				ThorAsset.BTC, true));
	}

	@Test
	public void ethereumOriginCarriesTheNameWhenItResolvedAndTheAddressOtherwise() {
		for (ThorAsset from : new ThorAsset[] {ThorAsset.ETH, ThorAsset.DAI,
				ThorAsset.USDT}) {
			ThorAffiliate.Fee named = ThorAffiliate.forSwap(
					ThorAffiliate.Route.THORCHAIN, from, true);
			assertNotNull(named);
			assertEquals("zerionproject", named.name);
			assertEquals(50, named.bps);
			ThorAffiliate.Fee fallback = ThorAffiliate.forSwap(
					ThorAffiliate.Route.THORCHAIN, from, false);
			assertNotNull(fallback);
			assertEquals("thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw",
					fallback.name);
			assertEquals(50, fallback.bps);
			assertFalse(ThorAffiliate.byName(fallback));
			ThorAffiliate.Fee maya = ThorAffiliate.forSwap(
					ThorAffiliate.Route.MAYA, from, true);
			assertNotNull(maya);
			assertEquals(ThorAffiliate.MAYA_ADDRESS, maya.name);
		}
	}

	@Test
	public void theNameCountsOnlyWhenBothSourcesGiveThePinnedOwnerAndAWeekOfLife() {
		String owner = "thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw";
		assertEquals(owner, ThorAffiliate.NAME_OWNER);
		assertEquals(100_800L, ThorAffiliate.NAME_MIN_BLOCKS_LEFT);
		long height = 29_135_849L;
		ThorName good = new ThorName("zerionproject", owner, 39_647_149L);
		ThorName same = new ThorName("zerionproject", owner, 39_647_149L);
		assertTrue(ThorAffiliate.named(good, same, height, height - 1));
		assertFalse(ThorAffiliate.named(good, null, height, height));
		assertFalse(ThorAffiliate.named(null, same, height, height));
		assertFalse(ThorAffiliate.named(good, same, 0, height));
		assertFalse(ThorAffiliate.named(good, same, height, 0));
		assertFalse(ThorAffiliate.named(good, new ThorName("zerionproject",
				owner, 39_647_150L), height, height));
		ThorName other = new ThorName("zerionproject",
				"thor1kwm6mqsuwk4zhhhxups3uf8wcjdf8nd5ndhdny", 39_647_149L);
		assertFalse(ThorAffiliate.named(other, other, height, height));
		ThorName renamed = new ThorName("zerionprojec", owner, 39_647_149L);
		assertFalse(ThorAffiliate.named(renamed, renamed, height, height));
		ThorName edge = new ThorName("zerionproject", owner, height + 100_800L);
		assertTrue(ThorAffiliate.named(edge, edge, height, height));
		assertFalse(ThorAffiliate.named(edge, edge, height + 1, height));
		assertFalse(ThorAffiliate.named(edge, edge, height, height + 1));
		ThorName gone = new ThorName("zerionproject", owner, height - 5);
		assertFalse(ThorAffiliate.named(gone, gone, height, height));
	}

	@Test
	public void mayaIsPreparedButNotEnabled() {
		assertTrue(ThorAffiliate.Route.THORCHAIN.enabled);
		assertFalse(ThorAffiliate.Route.MAYA.enabled);
		assertEquals(ThorAffiliate.MAYA_ADDRESS,
				ThorAffiliate.Route.MAYA.address);
		ThorAffiliate.Fee f = ThorAffiliate.forSwap(ThorAffiliate.Route.MAYA,
				ThorAsset.ETH);
		assertNotNull(f);
		assertEquals(ThorAffiliate.MAYA_ADDRESS, f.name);
		assertNotNull(new ThorFake().client(ThorFake.A, "t"));
		try {
			new ThorClient(ThorFake.endpoint(ThorFake.A), new ThorFake(), "t",
					ThorAffiliate.Route.MAYA, ms -> {
					});
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	@Test
	public void etherToUsdtMemoIsExact() throws Exception {
		BigInteger limit = new BigInteger("29502000000");
		ThorMemo m = ThorMemo.build(ThorAsset.ETH, ThorAsset.USDT, ETH_DEST,
				limit, ethFee(), POOLS);
		assertEquals("=:ETH.USDT-0XDAC17F958D2EE523A2206206994597C13D831EC7:"
				+ ETH_DEST_LOWER + ":29502e6/1/0" + AFF, m.text);
		assertEquals(ThorAsset.USDT.pool(), m.assetField);
	}

	@Test
	public void everyEthereumDirectionBuildsAndParses() throws Exception {
		ThorAsset[] eth = {ThorAsset.ETH, ThorAsset.DAI, ThorAsset.USDT};
		BigInteger limit = BigInteger.valueOf(123_450_000L);
		for (ThorAsset from : eth) {
			for (ThorAsset to : eth) {
				if (from == to) continue;
				ThorMemo m = ThorMemo.build(from, to, ETH_DEST, limit,
						ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
								from), POOLS);
				assertEquals("=:" + to.pool() + ":" + ETH_DEST_LOWER
						+ ":12345e4/1/0" + AFF, m.text);
				ThorMemoParser.verifyOwn(m, to);
				ThorMemoParser.Parsed p = ThorMemoParser.parse(m.text);
				assertSame(to, ThorMemoParser.resolve(p.assetField));
				assertEquals(limit, p.limit);
				assertEquals(1, p.interval);
				assertEquals(0, p.quantity);
				assertEquals(ThorAffiliate.THOR_ADDRESS, p.affiliate);
				assertEquals(50, p.affiliateBps);
				assertNull(p.refund);
			}
		}
	}

	@Test
	public void bitcoinOriginMemoHasNoAffiliateField() throws Exception {
		ThorAffiliate.Fee fee = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.BTC);
		assertNull(fee);
		ThorMemo m = ThorMemo.build(ThorAsset.BTC, ThorAsset.ETH, ETH_DEST,
				new BigInteger("2950000000"), fee, POOLS);
		assertEquals("=:ETH.ETH:" + ETH_DEST_LOWER + ":295e7/1/0", m.text);
		assertTrue(m.text.length() <= ThorMemo.MAX_BITCOIN_BYTES);
		ThorMemoParser.Parsed p = ThorMemoParser.parse(m.text);
		assertNull(p.affiliate);
		assertEquals(ThorMemoParser.ABSENT, p.affiliateBps);
		ThorMemoParser.verifyOwn(m, ThorAsset.ETH);
	}

	@Test
	public void bitcoinToTokenUsesTheLongestFittingSuffix() throws Exception {
		ThorMemo m = ThorMemo.build(ThorAsset.BTC, ThorAsset.USDT, ETH_DEST,
				new BigInteger("1234500000000"), null, POOLS);
		assertTrue(m.text.length() <= ThorMemo.MAX_BITCOIN_BYTES);
		assertTrue(m.assetField.startsWith("ETH.USDT-"));
		String suffix = m.assetField.substring("ETH.USDT-".length());
		assertTrue(suffix.length() >= ThorMemo.MIN_SUFFIX);
		assertTrue(ThorAsset.USDT.contractHexUpper().endsWith(suffix));
		assertSame(ThorAsset.USDT, ThorMemoParser.resolve(m.assetField));
		assertEquals(1, ThorMemoParser.suffixMatches(m.assetField, POOLS));
		String longer = "ETH.USDT-" + ThorAsset.USDT.contractHexUpper()
				.substring(ThorAsset.USDT.contractHexUpper().length()
						- suffix.length() - 1);
		assertTrue(("=:" + longer + ":" + ETH_DEST_LOWER + ":12345e8/1/0")
				.length() > ThorMemo.MAX_BITCOIN_BYTES);
		ThorMemoParser.verifyOwn(m, ThorAsset.USDT);
	}

	@Test
	public void ambiguousSuffixIsRefused() throws Exception {
		String fake = "ETH.USDT-0X0000000000" + ThorAsset.USDT.contractHexUpper()
				.substring(12);
		List<String> pools = Arrays.asList(ThorAsset.USDT.pool(), fake);
		reason(SwapException.Reason.MEMO_MISMATCH, () -> ThorMemo.build(
				ThorAsset.BTC, ThorAsset.USDT, ETH_DEST,
				new BigInteger("1234500000000"), null, pools));
	}

	@Test
	public void bitcoinDestinationMustBeLowercaseSegwit() throws Exception {
		ThorMemo m = ThorMemo.build(ThorAsset.ETH, ThorAsset.BTC, BTC_DEST,
				BigInteger.valueOf(99_000L), ethFee(), POOLS);
		assertEquals("=:BTC.BTC:" + BTC_DEST + ":99000/1/0" + AFF, m.text);
		reason(SwapException.Reason.DESTINATION_INVALID, () -> ThorMemo.build(
				ThorAsset.ETH, ThorAsset.BTC, BTC_DEST.toUpperCase(),
				BigInteger.TEN, ethFee(), POOLS));
		reason(SwapException.Reason.DESTINATION_INVALID, () -> ThorMemo.build(
				ThorAsset.ETH, ThorAsset.BTC,
				"1BvBMSEYstWetqTFn5Au4m4GFg7xJaNVN2", BigInteger.TEN, ethFee(),
				POOLS));
		reason(SwapException.Reason.DESTINATION_INVALID, () -> ThorMemo.build(
				ThorAsset.BTC, ThorAsset.ETH,
				"0x0000000000000000000000000000000000000000", BigInteger.TEN,
				null, POOLS));
	}

	@Test
	public void limitIsRoundedDownToFiveDigits() {
		assertEquals(new BigInteger("13979000000"), ThorMemo.limitFor(
				new BigInteger("14120412345"), 100));
		assertEquals("13979e6", ThorMemo.limitText(new BigInteger("13979000000")));
		assertEquals("1e8", ThorMemo.limitText(new BigInteger("100000000")));
		assertEquals("12345", ThorMemo.limitText(BigInteger.valueOf(12345)));
		assertEquals(BigInteger.valueOf(9900), ThorMemo.limitFor(
				BigInteger.valueOf(10_000), 100));
		assertTrue(ThorMemo.limitFor(new BigInteger("14120412345"), 300)
				.compareTo(new BigInteger("14120412345").multiply(
						BigInteger.valueOf(9700)).divide(
						BigInteger.valueOf(10_000))) <= 0);
		try {
			ThorMemo.limitText(new BigInteger("123456"));
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	@Test
	public void unroundedLimitIsRefused() throws Exception {
		reason(SwapException.Reason.MEMO_MISMATCH, () -> ThorMemo.build(
				ThorAsset.ETH, ThorAsset.DAI, ETH_DEST,
				new BigInteger("123456"), ethFee(), POOLS));
		reason(SwapException.Reason.UNSUPPORTED_PAIR, () -> ThorMemo.build(
				ThorAsset.ETH, ThorAsset.ETH, ETH_DEST, BigInteger.TEN, ethFee(),
				POOLS));
	}

	@Test
	public void parserAcceptsKnownFormsOnly() throws Exception {
		ThorMemoParser.Parsed p = ThorMemoParser.parse(
				"swap:e:" + ETH_DEST_LOWER + ":1e6");
		assertSame(ThorAsset.ETH, ThorMemoParser.resolve(p.assetField));
		assertEquals(BigInteger.valueOf(1_000_000L), p.limit);
		assertEquals(ThorMemoParser.ABSENT, p.interval);
		ThorMemoParser.Parsed r = ThorMemoParser.parse(
				"=:b:" + BTC_DEST + "/" + BTC_DEST + ":0/1/0");
		assertEquals(BTC_DEST, r.refund);
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> ThorMemoParser.parse("+:ETH.ETH:" + ETH_DEST_LOWER));
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> ThorMemoParser.parse("=:ETH.ETH:" + ETH_DEST_LOWER + ":1:x"));
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> ThorMemoParser.parse("=:ETH.ETH:" + ETH_DEST_LOWER
						+ ":1/1/0:thor1x:1001"));
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> ThorMemoParser.parse("=:ETH.ETH:" + ETH_DEST_LOWER
						+ ":1 /1/0"));
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> ThorMemoParser.parse(""));
		assertNull(ThorMemoParser.resolve("ETH.USDT-1EC7"));
		assertNull(ThorMemoParser.resolve("ETH.USDT-0XDEADBEEF"));
		assertSame(ThorAsset.DAI, ThorMemoParser.resolve(
				"eth.dai-0x6b175474e89094c44da98b954eedeac495271d0f"));
	}

	@Test
	public void nodeMemoMustMatchOurs() throws Exception {
		BigInteger limit = new BigInteger("29502000000");
		ThorMemo ours = ThorMemo.build(ThorAsset.ETH, ThorAsset.USDT, ETH_DEST,
				limit, ethFee(), POOLS);
		String pool = ThorAsset.USDT.pool();
		BigInteger nodeOut = new BigInteger("29800000000");
		ThorMemoParser.requireCompatible("=:" + pool + ":" + ETH_DEST_LOWER
				+ ":0/1/0" + AFF, ours, ThorAsset.USDT, nodeOut);
		ThorMemoParser.requireCompatible("=:" + pool + ":" + ETH_DEST
				+ ":29502e6" + AFF, ours, ThorAsset.USDT, nodeOut);
		ThorMemoParser.requireCompatible("=:" + pool + ":" + ETH_DEST_LOWER
				+ ":29780000000/1/0" + AFF, ours, ThorAsset.USDT, nodeOut);
		ThorMemoParser.requireCompatible("=:" + pool + ":" + ETH_DEST_LOWER
				+ ":29800000000/1/0" + AFF, ours, ThorAsset.USDT, nodeOut);
		String other = "0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359";
		for (String bad : new String[] {
				"=:" + pool + ":" + other + ":0/1/0" + AFF,
				"=:" + pool + ":" + ETH_DEST_LOWER + "/" + other + ":0/1/0" + AFF,
				"=:" + pool + ":" + ETH_DEST_LOWER + ":0/1/0",
				"=:" + pool + ":" + ETH_DEST_LOWER + ":0/1/0:thor1other:50",
				"=:" + pool + ":" + ETH_DEST_LOWER + ":0/1/0"
						+ ":thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw:20",
				"=:" + pool + ":" + ETH_DEST_LOWER + ":29800000001/1/0" + AFF,
				"=:" + pool + ":" + ETH_DEST_LOWER + ":0/3/0" + AFF,
				"=:ETH.DAI-0X6B175474E89094C44DA98B954EEDEAC495271D0F:"
						+ ETH_DEST_LOWER + ":0/1/0" + AFF}) {
			reason(SwapException.Reason.MEMO_MISMATCH,
					() -> ThorMemoParser.requireCompatible(bad, ours,
							ThorAsset.USDT, nodeOut));
		}
	}

	@Test
	public void theShortTokenFormNeedsExactlyOneMatchingPool() throws Exception {
		assertSame(ThorAsset.USDT, ThorMemoParser.resolveNode("ETH.USDT", POOLS));
		assertSame(ThorAsset.DAI, ThorMemoParser.resolveNode("eth.dai", POOLS));
		assertSame(ThorAsset.ETH, ThorMemoParser.resolveNode("e", POOLS));
		assertNull(ThorMemoParser.resolveNode("ETH.USDT", null));
		assertNull(ThorMemoParser.resolveNode("ETH.USDT", Arrays.asList(
				ThorAsset.ETH.pool(), ThorAsset.DAI.pool())));
		assertNull(ThorMemoParser.resolveNode("ETH.USDT", Arrays.asList(
				ThorAsset.USDT.pool(),
				"ETH.USDT-0X0000000000000000000000000000000000001EC7")));
		assertNull(ThorMemoParser.resolveNode("ETH.USDT", Collections.singletonList(
				"ETH.USDT-0X0000000000000000000000000000000000001EC7")));
		assertNull(ThorMemoParser.resolveNode("ETH.USDC", POOLS));
		BigInteger limit = new BigInteger("29502000000");
		ThorMemo ours = ThorMemo.build(ThorAsset.ETH, ThorAsset.USDT, ETH_DEST,
				limit, ethFee(), POOLS);
		BigInteger nodeOut = new BigInteger("29800000000");
		ThorMemoParser.requireCompatible("=:ETH.USDT:" + ETH_DEST
				+ ":12916624185" + AFF, ours, ThorAsset.USDT, nodeOut, POOLS);
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> ThorMemoParser.requireCompatible("=:ETH.USDT:" + ETH_DEST
						+ ":12916624185" + AFF, ours, ThorAsset.USDT, nodeOut));
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> ThorMemoParser.requireCompatible("=:ETH.DAI:" + ETH_DEST
						+ ":12916624185" + AFF, ours, ThorAsset.USDT, nodeOut,
						POOLS));
	}

	@Test
	public void theLiveQuoteJsonParsesWhateverItsWarningSays() throws Exception {
		String json = "{\"inbound_address\":\"0xdea62e5c510aeafce69775505221989ad41759b6\","
				+ "\"inbound_confirmation_blocks\":2,\"outbound_delay_blocks\":2,"
				+ "\"fees\":{\"asset\":\"ETH.USDT-0XDAC17F958D2EE523A2206206994597C13D831EC7\","
				+ "\"affiliate\":\"49925706\",\"outbound\":\"24991400\","
				+ "\"liquidity\":\"20003400\",\"total\":\"94920506\","
				+ "\"slippage_bps\":19,\"total_bps\":94},"
				+ "\"router\":\"0xD37BbE5744D730a1d98d8DC97c42F0Ca46aD7146\","
				+ "\"expiry\":1797443120,\"warning\":\"" + ThorFake.LIVE_WARNING
				+ "\",\"notes\":\"Base Asset: Send the inbound_address the asset.\","
				+ "\"dust_threshold\":\"1000\",\"recommended_min_amount_in\":\"75272897\","
				+ "\"recommended_gas_rate\":\"15\",\"gas_rate_units\":\"gwei\","
				+ "\"memo\":\"=:ETH.USDT:" + ETH_DEST_LOWER + ":9811121853/1/0"
				+ AFF + "\",\"expected_amount_out\":\"9910224094\","
				+ "\"max_streaming_quantity\":1,\"streaming_swap_blocks\":0,"
				+ "\"total_swap_seconds\":36}";
		ThorQuote q = ThorQuote.parse(json, true);
		assertEquals(new BigInteger("9910224094"), q.expectedOut);
		assertEquals(94, q.totalBps);
		assertEquals(1797443120L, q.expiry);
		assertEquals(36L, q.totalSwapSeconds);
		ThorQuote noWarning = ThorQuote.parse(json.replace(ThorFake.LIVE_WARNING,
				"Anything at all."), true);
		assertEquals(q.memo, noWarning.memo);
		ThorMemo ours = ThorMemo.build(ThorAsset.DAI, ThorAsset.USDT, ETH_DEST,
				new BigInteger("9811100000"), ethFee(), POOLS);
		ThorMemoParser.requireCompatible(q.memo, ours, ThorAsset.USDT,
				q.expectedOut, POOLS);
	}

	@Test
	public void bitcoinOriginNodeMemoWithAffiliateIsRefused() throws Exception {
		ThorMemo ours = ThorMemo.build(ThorAsset.BTC, ThorAsset.ETH, ETH_DEST,
				new BigInteger("2950000000"), null, Collections.emptyList());
		BigInteger out = new BigInteger("2980000000");
		ThorMemoParser.requireCompatible("=:ETH.ETH:" + ETH_DEST_LOWER + ":0/1/0",
				ours, ThorAsset.ETH, out);
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> ThorMemoParser.requireCompatible("=:ETH.ETH:"
						+ ETH_DEST_LOWER + ":0/1/0" + AFF, ours, ThorAsset.ETH,
						out));
	}
}
