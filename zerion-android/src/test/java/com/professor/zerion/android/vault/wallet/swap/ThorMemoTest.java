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
			":thor1d20kzrq530qd087ed9wugermq4y807sjd9y7qs:50";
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
		assertEquals("thor1d20kzrq530qd087ed9wugermq4y807sjd9y7qs",
				ThorAffiliate.THOR_ADDRESS);
		assertEquals("maya1d20kzrq530qd087ed9wugermq4y807sjdj6jkq",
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
	public void bitcoinOriginCarriesNoAffiliateUntilANameIsSet() {
		assertNull(ThorAffiliate.BITCOIN_THORNAME);
		assertNull(ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
				ThorAsset.BTC));
		ThorAffiliate.Fee named = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.BTC, "zn");
		assertNotNull(named);
		assertEquals("zn", named.name);
		assertEquals(50, named.bps);
		assertNull(ThorAffiliate.forSwap(ThorAffiliate.Route.MAYA,
				ThorAsset.BTC, "zn"));
		try {
			ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN, ThorAsset.BTC,
					"bad:name");
			fail();
		} catch (IllegalStateException expected) {
		}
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
						+ ":thor1d20kzrq530qd087ed9wugermq4y807sjd9y7qs:20",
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
