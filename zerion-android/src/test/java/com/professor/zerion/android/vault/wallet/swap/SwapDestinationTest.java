package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SwapDestinationTest {

	private static final long NOW = ThorFake.NOW;
	private static final BigInteger TENTH_ETH = BigInteger.valueOf(10_000_000L);
	private static final BigInteger HUNDREDTH_BTC = BigInteger.valueOf(1_000_000L);
	private static final String LIMIT = ":29502e6/1/0";
	private static final String DAI = ThorAsset.DAI.pool();
	private static final String USDT = ThorAsset.USDT.pool();

	private final ThorFake net = new ThorFake().wide();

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

	private static SwapAsset asset(String pool) {
		SwapAsset a = SwapAsset.parse(pool);
		assertNotNull(pool, a);
		return a;
	}

	private static ThorClient.QuoteRequest request(ThorAsset from, String pool,
			String address, BigInteger amount1e8) throws Exception {
		SwapAsset to = asset(pool);
		SwapChain chain = to.chainInfo();
		assertNotNull(chain);
		return new ThorClient.QuoteRequest(from, to, amount1e8,
				SwapAddress.check(chain, address), 100, ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, from));
	}

	private static ThorClient.QuoteRequest request(ThorAsset from, String pool,
			String address) throws Exception {
		return request(from, pool, address,
				from == ThorAsset.BTC ? HUNDREDTH_BTC : TENTH_ETH);
	}

	private ThorCrossCheck.Checked check(ThorClient.QuoteRequest r)
			throws Exception {
		return ThorCrossCheck.check(r, net.snapshot(ThorFake.A, r, true),
				net.snapshot(ThorFake.B, r, true), NOW);
	}

	private void recheck(ThorCrossCheck.Checked c) throws Exception {
		ThorCrossCheck.recheck(c, net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true), NOW + 12);
	}

	private void moveOn() {
		net.a.height++;
		net.b.height++;
	}

	private List<String> offered() throws Exception {
		List<String> out = new ArrayList<>();
		for (SwapAsset a : ThorCrossCheck.offered(
				net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true))) {
			out.add(a.pool());
		}
		return out;
	}

	private void both(String pool) {
		net.pool(pool, "800000000000000", "100000000");
	}

	private static void drop(ThorFake.Node n, String pool) {
		n.morePools.removeIf(p -> p[0].equals(pool));
	}

	private static String address(String pool) throws Exception {
		SwapChain chain = asset(pool).chainInfo();
		assertNotNull(chain);
		return SwapAddressKit.sample(chain, 0x23);
	}

	private static List<String[]> forms(SwapChain chain) throws Exception {
		byte[] h = SwapAddressKit.bytes(20, 0x23);
		byte[] p = SwapAddressKit.bytes(32, 0x31);
		List<String[]> out = new ArrayList<>();
		switch (chain) {
			case BTC:
				same(out, SwapAddressKit.versioned(new int[] {0x00}, h));
				same(out, SwapAddressKit.versioned(new int[] {0x05}, h));
				lowered(out, SwapAddressKit.witness("bc", 0, h));
				lowered(out, SwapAddressKit.witness("bc", 0, p));
				lowered(out, SwapAddressKit.witness("bc", 1, p));
				break;
			case ETH:
			case BSC:
			case AVAX:
			case BASE:
				String lower = SwapAddressKit.evmLower(h);
				same(out, lower);
				out.add(new String[] {
						EthAddress.parse(lower).toChecksumString(), lower});
				break;
			case LTC:
				same(out, SwapAddressKit.versioned(new int[] {0x30}, h));
				same(out, SwapAddressKit.versioned(new int[] {0x32}, h));
				lowered(out, SwapAddressKit.witness("ltc", 0, h));
				lowered(out, SwapAddressKit.witness("ltc", 0, p));
				break;
			case BCH:
				for (int version : new int[] {0x00, 0x08}) {
					String full = SwapAddressKit.cashAddr("bitcoincash",
							version, h);
					String bare = full.substring("bitcoincash:".length());
					out.add(new String[] {full, bare});
					out.add(new String[] {bare, bare});
					out.add(new String[] {full.toUpperCase(Locale.ROOT), bare});
				}
				break;
			case DOGE:
				same(out, SwapAddressKit.versioned(new int[] {0x1e}, h));
				same(out, SwapAddressKit.versioned(new int[] {0x16}, h));
				break;
			case ZEC:
				same(out, SwapAddressKit.versioned(new int[] {0x1c, 0xb8}, h));
				same(out, SwapAddressKit.versioned(new int[] {0x1c, 0xbd}, h));
				break;
			case GAIA:
				lowered(out, SwapAddressKit.account("cosmos", h));
				break;
			case THOR:
				lowered(out, SwapAddressKit.account("thor", h));
				break;
			case XRP:
				same(out, SwapAddressKit.xrp(h));
				break;
			case SOL:
				same(out, SwapAddressKit.solana(p));
				break;
			default:
				same(out, SwapAddressKit.versioned(new int[] {0x41}, h));
				break;
		}
		return out;
	}

	private static void same(List<String[]> out, String address) {
		out.add(new String[] {address, address});
	}

	private static void lowered(List<String[]> out, String address) {
		out.add(new String[] {address, address});
		out.add(new String[] {address.toUpperCase(Locale.ROOT), address});
	}

	@Test
	public void everyPoolBothSourcesListIsOfferedWithTheAppAssetsFirst()
			throws Exception {
		assertEquals(Arrays.asList("BTC.BTC", "ETH.ETH", DAI, USDT, "GAIA.ATOM",
				"AVAX.AVAX", "BCH.BCH", "BSC.BNB", "DOGE.DOGE", "BASE.ETH",
				"LTC.LTC", "THOR.RUNE", "SOL.SOL", "TRON.TRX",
				ThorFake.BASE_USDC, ThorFake.BSC_USDT, ThorFake.TRON_USDT,
				"XRP.XRP", "ZEC.ZEC"), offered());
		List<SwapAsset> list = ThorCrossCheck.offered(
				net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true));
		assertEquals(ThorAsset.BTC, list.get(0).own);
		assertEquals(ThorAsset.USDT, list.get(3).own);
		assertNull(list.get(4).own);
		for (String url : net.urls) assertFalse(url, url.contains("/quote/"));
	}

	@Test
	public void everyNetworkWithAnAddressCheckHasAnOfferedAsset()
			throws Exception {
		for (ThorFake.Node n : new ThorFake.Node[] {net.a, net.b}) {
			n.morePools.add(new String[] {"THOR.TCY", "800000000000000",
					"100000000"});
		}
		List<SwapAsset> list = ThorCrossCheck.offered(
				net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true));
		List<SwapChain> seen = new ArrayList<>();
		boolean secondary = false;
		for (SwapAsset a : list) {
			SwapChain chain = a.chainInfo();
			assertNotNull(a.pool(), chain);
			if (!seen.contains(chain)) seen.add(chain);
			secondary |= a.pool().equals("THOR.TCY");
		}
		assertTrue(secondary);
		for (SwapChain chain : SwapChain.values()) {
			assertTrue(chain.name(), seen.contains(chain));
		}
	}

	@Test
	public void theNarrowNetworkOffersTheAppAssetsAndTheNativeAsset()
			throws Exception {
		ThorFake narrow = new ThorFake();
		List<String> out = new ArrayList<>();
		for (SwapAsset a : ThorCrossCheck.offered(
				narrow.snapshot(ThorFake.A, null, true),
				narrow.snapshot(ThorFake.B, null, true))) {
			out.add(a.pool());
		}
		assertEquals(Arrays.asList("BTC.BTC", "ETH.ETH", DAI, USDT,
				"THOR.RUNE"), out);
	}

	@Test
	public void aPoolOnlyOneSourceListsIsNotOffered() throws Exception {
		net.a.morePools.add(new String[] {"LTC.FOO-ABCDEFGHIJ",
				"800000000000000", "100000000"});
		drop(net.b, "DOGE.DOGE");
		drop(net.a, ThorFake.BSC_USDT);
		net.b.morePools.add(new String[] {
				"BSC.USDT-0X55D398326F99059FF775485246999027B3197956",
				"800000000000000", "100000000"});
		List<String> list = offered();
		assertFalse(list.contains("LTC.FOO-ABCDEFGHIJ"));
		assertFalse(list.contains("DOGE.DOGE"));
		assertFalse(list.contains(ThorFake.BSC_USDT));
		for (String name : list) assertFalse(name, name.startsWith("BSC.USDT"));
		assertTrue(list.contains("LTC.LTC"));
		assertTrue(list.contains("BSC.BNB"));
	}

	@Test
	public void aPoolThatIsNotOpenAtBothSourcesIsNotOffered() throws Exception {
		net.b.poolStatus.put("DOGE.DOGE", "Staged");
		net.a.poolStatus.put("XRP.XRP", "Suspended");
		net.a.poolStatus.put("ZEC.ZEC", "available");
		net.a.poolsHalted.add("SOL.SOL");
		net.b.poolStatus.put(USDT, "Staged");
		List<String> list = offered();
		for (String gone : new String[] {"DOGE.DOGE", "XRP.XRP", "ZEC.ZEC",
				"SOL.SOL", USDT}) {
			assertFalse(gone, list.contains(gone));
		}
		assertTrue(list.contains("LTC.LTC"));
		assertTrue(list.contains(DAI));
		assertEquals(14, list.size());
	}

	@Test
	public void poolsTheAppCannotPlaceAreNotOffered() throws Exception {
		for (String odd : new String[] {"MAYA.CACAO", "KUJI.KUJI", "XYZ.ABC",
				"BTC~BTC", "BTC/BTC", "ltc.ltc2", "BSC.FOO-NOTHEX",
				"BSC.FOO-0X55D398326F99059FF775485246999027B31979",
				"BSC.FOO-55D398326F99059FF775485246999027B3197955",
				"THOR.RUNE", "LTC", "LTC.", ".LTC", "LTC.LTC-", "LTC.L TC"}) {
			both(odd);
		}
		List<String> list = offered();
		assertEquals(19, list.size());
		int rune = 0;
		for (String name : list) {
			if (name.equals("THOR.RUNE")) rune++;
			assertFalse(name, name.contains("FOO") || name.contains("MAYA")
					|| name.contains("KUJI") || name.contains("XYZ")
					|| name.contains("~") || name.contains("/"));
		}
		assertEquals(1, rune);
	}

	@Test
	public void aStoppedDestinationChainIsNotOffered() throws Exception {
		net.b.stoppedChains.add("LTC");
		net.a.mimir.put("HALTDOGECHAIN", 1L);
		net.b.mimir.put("HALTSIGNINGBSC", 77L);
		net.b.chains.remove("XRP");
		net.a.mimir.put("SOLVENCYHALTZECCHAIN", 1L);
		List<String> list = offered();
		for (String gone : new String[] {"LTC.LTC", "DOGE.DOGE", "BSC.BNB",
				ThorFake.BSC_USDT, "XRP.XRP", "ZEC.ZEC"}) {
			assertFalse(gone, list.contains(gone));
		}
		assertTrue(list.contains("THOR.RUNE"));
		assertTrue(list.contains("BCH.BCH"));
		net.b.mimir.put("HALTTHORCHAIN", 1L);
		assertFalse(offered().contains("THOR.RUNE"));
		net.b.mimir.put("HALTTHORCHAIN", 0L);
		assertTrue(offered().contains("THOR.RUNE"));
		net.a.globalPaused = true;
		assertTrue(offered().isEmpty());
		net.a.globalPaused = false;
		net.b.mimir.put("HALTTRADING", 1L);
		assertTrue(offered().isEmpty());
	}

	@Test
	public void theListNeedsTwoSourcesThatKeepPace() throws Exception {
		reason(SwapException.Reason.NEED_TWO_SOURCES, () -> ThorCrossCheck.offered(
				net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.A, null, true)));
		net.b.height += ThorCrossCheck.MAX_HEIGHT_GAP + 1;
		reason(SwapException.Reason.CHAIN_STALLED, this::offered);
		net.b.height = net.a.height;
		reason(SwapException.Reason.MALFORMED, () -> ThorCrossCheck.offered(
				net.snapshot(ThorFake.A, null, false),
				net.snapshot(ThorFake.B, null, true)));
	}

	@Test
	public void everyAddressFormRoundTripsThroughTheMemoFromBothOrigins()
			throws Exception {
		int tooLong = 0;
		int built = 0;
		for (SwapChain chain : SwapChain.values()) {
			String pool = ThorFake.nativePool(chain);
			for (String[] form : forms(chain)) {
				for (ThorAsset from : new ThorAsset[] {ThorAsset.ETH,
						ThorAsset.BTC}) {
					if (pool.equals(from.pool())) continue;
					String expected = "=:" + pool + ":" + form[1] + LIMIT;
					if (from == ThorAsset.ETH) {
						expected += ":" + ThorAffiliate.THOR_ADDRESS + ":50";
					}
					ThorClient.QuoteRequest r = request(from, pool, form[0]);
					assertEquals(form[1], r.destination);
					if (expected.length() > ThorMemo.maxBytes(from)) {
						assertEquals(ThorAsset.BTC, from);
						reason(SwapException.Reason.MEMO_TOO_LONG, () -> check(r));
						tooLong++;
						continue;
					}
					ThorCrossCheck.Checked c = check(r);
					assertEquals(expected, c.memo.text);
					assertEquals(expected.length(), c.memo.bytes().length);
					ThorMemoParser.Parsed parsed =
							ThorMemoParser.parse(c.memo.text);
					assertEquals(pool, parsed.assetField);
					assertEquals(form[1], parsed.destination);
					assertNull(parsed.refund);
					assertEquals(new BigInteger("29502000000"), parsed.limit);
					assertEquals(form[1], SwapAddress.check(chain,
							parsed.destination).memo);
					ThorMemoParser.verifyOwn(c.memo, r.to);
					built++;
				}
			}
		}
		assertTrue(tooLong > 0);
		assertTrue(built > 40);
	}

	@Test
	public void aBitcoinMemoOfEightyBytesFitsAndOneMoreIsRefused()
			throws Exception {
		String address = SwapAddressKit.witness("ltc", 0,
				SwapAddressKit.bytes(32, 0x31));
		assertEquals(63, address.length());
		SwapAsset ltc = asset("LTC.LTC");
		SwapAddress.Checked target = SwapAddress.check(SwapChain.LTC, address);
		List<String> pools = Arrays.asList("LTC.LTC");
		ThorMemo fits = ThorMemo.build(ThorAsset.BTC, ltc, target,
				BigInteger.valueOf(12), null, pools);
		assertEquals(80, fits.text.length());
		assertEquals("=:LTC.LTC:" + address + ":12/1/0", fits.text);
		ThorMemoParser.verifyOwn(fits, ltc);
		reason(SwapException.Reason.MEMO_TOO_LONG, () -> ThorMemo.build(
				ThorAsset.BTC, ltc, target, BigInteger.valueOf(123), null,
				pools));
		ThorMemo wide = ThorMemo.build(ThorAsset.ETH, ltc, target,
				BigInteger.valueOf(123), null, pools);
		assertEquals("=:LTC.LTC:" + address + ":123/1/0", wide.text);
	}

	@Test
	public void aTokenFromBitcoinUsesTheLongestSuffixOnePoolMatches()
			throws Exception {
		for (String pool : new String[] {ThorFake.BSC_USDT, ThorFake.BASE_USDC,
				ThorFake.TRON_USDT}) {
			SwapAsset to = asset(pool);
			String address = address(pool);
			ThorClient.QuoteRequest r = request(ThorAsset.BTC, pool, address);
			ThorCrossCheck.Checked c = check(r);
			assertTrue(c.memo.text.length() <= 80);
			String field = c.memo.assetField;
			assertTrue(field, field.startsWith(to.head() + "-"));
			String suffix = field.substring(to.head().length() + 1);
			assertTrue(suffix.length() >= ThorMemo.MIN_SUFFIX);
			assertTrue(to.contractId().endsWith(suffix));
			assertTrue(suffix.length() < to.contractId().length());
			assertEquals("=:" + field + ":" + address + LIMIT, c.memo.text);
			String longer = to.contractId().substring(to.contractId().length()
					- suffix.length() - 1);
			assertTrue(("=:" + to.head() + "-" + longer + ":" + address
					+ LIMIT).length() > 80);
			ThorMemoParser.verifyOwn(c.memo, to);
			assertEquals(address, ThorMemoParser.parse(c.memo.text).destination);
		}
	}

	@Test
	public void aSuffixThatASecondPoolSharesIsRefused() throws Exception {
		String twin = "BSC.USDT-0XAAAAAAAAAAAAAAAAAAAAAAAAAAA5246999027B3197955";
		ThorClient.QuoteRequest r = request(ThorAsset.BTC, ThorFake.BSC_USDT,
				address(ThorFake.BSC_USDT));
		ThorCrossCheck.Checked c = check(r);
		net.b.morePools.add(new String[] {twin, "1", "100000000"});
		net.b.poolStatus.put(twin, "Staged");
		reason(SwapException.Reason.MEMO_MISMATCH, () -> check(r));
		moveOn();
		reason(SwapException.Reason.MEMO_MISMATCH, () -> recheck(c));
		drop(net.b, twin);
		recheck(c);
		net.a.morePools.add(new String[] {twin, "1", "100000000"});
		reason(SwapException.Reason.MEMO_MISMATCH, () -> recheck(c));
		reason(SwapException.Reason.MEMO_MISMATCH, () -> check(r));
	}

	@Test
	public void aTokenWhoseShortestFormStillDoesNotFitIsRefused()
			throws Exception {
		String pool = "LTC.TOKEN-ABCDEFGHIJKLMNOP";
		both(pool);
		String address = SwapAddressKit.witness("ltc", 0,
				SwapAddressKit.bytes(32, 0x31));
		ThorClient.QuoteRequest r = request(ThorAsset.BTC, pool, address);
		reason(SwapException.Reason.MEMO_TOO_LONG, () -> check(r));
		ThorClient.QuoteRequest fromEther = request(ThorAsset.ETH, pool, address);
		assertEquals(pool, check(fromEther).memo.assetField);
	}

	@Test
	public void anAddressTheSourcesNameAsTheirsIsRefused() throws Exception {
		for (SwapChain chain : SwapChain.values()) {
			if (!chain.hasInbound()) continue;
			String pool = chain == SwapChain.ETH ? DAI
					: ThorFake.nativePool(chain);
			String vault = ThorFake.vaultOf(chain);
			reason(SwapException.Reason.DESTINATION_NETWORK,
					() -> check(request(ThorAsset.ETH, pool, vault)));
			if (chain != SwapChain.BTC) {
				reason(SwapException.Reason.DESTINATION_NETWORK,
						() -> check(request(ThorAsset.BTC, pool, vault)));
			}
		}
		String cosmos = ThorFake.vaultOf(SwapChain.GAIA);
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> check(request(
				ThorAsset.ETH, "GAIA.ATOM", cosmos.toUpperCase(Locale.ROOT))));
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> check(request(
				ThorAsset.ETH, "BCH.BCH", "bitcoincash:"
				+ ThorFake.vaultOf(SwapChain.BCH))));
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> check(request(
				ThorAsset.ETH, "AVAX.AVAX", ThorFake.vaultOf(SwapChain.BSC))));
		check(request(ThorAsset.ETH, "GAIA.ATOM", address("GAIA.ATOM")));
	}

	@Test
	public void anAddressOnlyOneSourceNamesIsStillRefused() throws Exception {
		String thor = address("THOR.RUNE");
		ThorClient.QuoteRequest rune = request(ThorAsset.ETH, "THOR.RUNE", thor);
		check(rune);
		net.a.moreVaults.add(new String[] {"InactiveVault", "THOR", thor});
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> check(rune));
		net.a.moreVaults.clear();
		String ltc = address("LTC.LTC");
		net.b.moreVaults.add(new String[] {ThorVaults.RETIRING, "LTC", ltc});
		reason(SwapException.Reason.DESTINATION_NETWORK,
				() -> check(request(ThorAsset.BTC, "LTC.LTC", ltc)));
		net.b.moreVaults.clear();
		String router = SwapAddressKit.evmLower(SwapAddressKit.bytes(20, 0x77));
		check(request(ThorAsset.ETH, "AVAX.AVAX", router));
		net.a.chainRouters.put("BSC", router);
		for (String pool : new String[] {"AVAX.AVAX", "BSC.BNB", "BASE.ETH",
				DAI}) {
			reason(SwapException.Reason.DESTINATION_NETWORK,
					() -> check(request(ThorAsset.ETH, pool, router)));
		}
		reason(SwapException.Reason.DESTINATION_NETWORK,
				() -> check(request(ThorAsset.BTC, "ETH.ETH", router)));
		net.a.chainRouters.clear();
		String contract = SwapAddressKit.evmLower(SwapAddressKit.bytes(20, 0x66));
		check(request(ThorAsset.ETH, "BASE.ETH", contract));
		net.b.morePools.add(new String[] {"BSC.FOO-0X"
				+ contract.substring(2).toUpperCase(Locale.ROOT), "1", "1"});
		net.b.poolStatus.put("BSC.FOO-0X"
				+ contract.substring(2).toUpperCase(Locale.ROOT), "Staged");
		reason(SwapException.Reason.DESTINATION_NETWORK,
				() -> check(request(ThorAsset.ETH, "BASE.ETH", contract)));
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> check(request(
				ThorAsset.ETH, "TRON.TRX",
				"TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t")));
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> check(request(
				ThorAsset.ETH, "BSC.BNB",
				"0x55d398326f99059ff775485246999027b3197955")));
	}

	@Test
	public void aDestinationCheckedForAnotherChainIsRefused() throws Exception {
		SwapAsset ltc = asset("LTC.LTC");
		String doge = address("DOGE.DOGE");
		reason(SwapException.Reason.DESTINATION_INVALID,
				() -> SwapAddress.check(SwapChain.LTC, doge));
		ThorClient.QuoteRequest crossed = new ThorClient.QuoteRequest(
				ThorAsset.ETH, ltc, TENTH_ETH,
				SwapAddress.check(SwapChain.DOGE, doge), 100, null);
		reason(SwapException.Reason.DESTINATION_INVALID, () -> check(crossed));
		reason(SwapException.Reason.DESTINATION_INVALID, () -> ThorMemo.build(
				ThorAsset.ETH, ltc, SwapAddress.check(SwapChain.DOGE, doge),
				BigInteger.TEN, null, Arrays.asList("LTC.LTC")));
		reason(SwapException.Reason.UNSUPPORTED_PAIR, () -> check(
				new ThorClient.QuoteRequest(ThorAsset.ETH,
						SwapAsset.of(ThorAsset.ETH), TENTH_ETH,
						SwapAddress.check(SwapChain.ETH, address(DAI)), 100,
						null)));
		SwapAsset unknown = asset("MAYA.CACAO");
		assertFalse(unknown.supported());
		reason(SwapException.Reason.UNSUPPORTED_PAIR, () -> check(
				new ThorClient.QuoteRequest(ThorAsset.ETH, unknown, TENTH_ETH,
						SwapAddress.check(SwapChain.THOR, address("THOR.RUNE")),
						100, null)));
	}

	@Test
	public void aDestinationPoolThatIsNotOpenAtBothSourcesIsRefused()
			throws Exception {
		String address = address("LTC.LTC");
		for (ThorAsset from : new ThorAsset[] {ThorAsset.ETH, ThorAsset.BTC}) {
			ThorClient.QuoteRequest r = request(from, "LTC.LTC", address);
			check(r);
			net.b.poolStatus.put("LTC.LTC", "Staged");
			reason(SwapException.Reason.POOL_UNAVAILABLE, () -> check(r));
			net.b.poolStatus.clear();
			net.a.poolsHalted.add("LTC.LTC");
			reason(SwapException.Reason.POOL_UNAVAILABLE, () -> check(r));
			net.a.poolsHalted.clear();
			drop(net.a, "LTC.LTC");
			reason(SwapException.Reason.POOL_UNAVAILABLE, () -> check(r));
			net.a.morePools.add(new String[] {"LTC.LTC", "900000000000000",
					"100000000"});
			net.a.stoppedChains.add("LTC");
			reason(SwapException.Reason.HALTED, () -> check(r));
			net.a.stoppedChains.clear();
			net.b.mimir.put("HALTLTCTRADING", 1L);
			reason(SwapException.Reason.HALTED, () -> check(r));
			net.b.mimir.put("HALTLTCTRADING", 0L);
			net.b.chains.remove("LTC");
			reason(SwapException.Reason.HALTED, () -> check(r));
			net.b.chains.put("LTC", ThorFake.vaultOf(SwapChain.LTC));
			check(r);
		}
	}

	@Test
	public void aChangeBetweenReviewAndConfirmIsRefused() throws Exception {
		String address = address("LTC.LTC");
		for (ThorAsset from : new ThorAsset[] {ThorAsset.ETH, ThorAsset.BTC}) {
			ThorCrossCheck.Checked c = check(request(from, "LTC.LTC", address));
			moveOn();
			recheck(c);
			net.b.poolStatus.put("LTC.LTC", "Staged");
			reason(SwapException.Reason.POOL_UNAVAILABLE, () -> recheck(c));
			net.b.poolStatus.clear();
			net.a.poolsHalted.add("LTC.LTC");
			reason(SwapException.Reason.POOL_UNAVAILABLE, () -> recheck(c));
			net.a.poolsHalted.clear();
			drop(net.b, "LTC.LTC");
			reason(SwapException.Reason.POOL_UNAVAILABLE, () -> recheck(c));
			net.b.morePools.add(new String[] {"LTC.LTC", "900000000000000",
					"100000000"});
			net.a.poolStatus.put(from.pool(), "Staged");
			reason(SwapException.Reason.POOL_UNAVAILABLE, () -> recheck(c));
			net.a.poolStatus.clear();
			net.a.stoppedChains.add("LTC");
			reason(SwapException.Reason.HALTED, () -> recheck(c));
			net.a.stoppedChains.clear();
			net.b.mimir.put("HALTLTCCHAIN", 1L);
			reason(SwapException.Reason.HALTED, () -> recheck(c));
			net.b.mimir.put("HALTLTCCHAIN", 0L);
			net.a.chains.remove("LTC");
			reason(SwapException.Reason.HALTED, () -> recheck(c));
			net.a.chains.put("LTC", ThorFake.vaultOf(SwapChain.LTC));
			net.b.moreVaults.add(new String[] {ThorVaults.ACTIVE, "LTC",
					address});
			reason(SwapException.Reason.DESTINATION_NETWORK, () -> recheck(c));
			net.b.moreVaults.clear();
			net.a.chains.put("LTC", address);
			reason(SwapException.Reason.DESTINATION_NETWORK, () -> recheck(c));
			net.a.chains.put("LTC", ThorFake.vaultOf(SwapChain.LTC));
			reason(SwapException.Reason.MALFORMED, () -> ThorCrossCheck.recheck(
					c, net.snapshot(ThorFake.A, null, false),
					net.snapshot(ThorFake.B, null, true), NOW + 12));
			recheck(c);
		}
		ThorCrossCheck.Checked rune = check(request(ThorAsset.ETH, "THOR.RUNE",
				address("THOR.RUNE")));
		moveOn();
		recheck(rune);
		net.a.mimir.put("HALTTHORCHAIN", 1L);
		reason(SwapException.Reason.HALTED, () -> recheck(rune));
	}

	@Test
	public void theNativeAssetRouteIsCappedByItsOnePool() throws Exception {
		String thor = address("THOR.RUNE");
		for (ThorFake.Node n : new ThorFake.Node[] {net.a, net.b}) {
			n.poolBalance.put("ETH.ETH", "1000000000");
			n.poolBalance.put("LTC.LTC", "1");
		}
		ThorCrossCheck.Checked c = check(request(ThorAsset.ETH, "THOR.RUNE",
				thor, TENTH_ETH));
		assertEquals("=:THOR.RUNE:" + thor + LIMIT + ":"
				+ ThorAffiliate.THOR_ADDRESS + ":50", c.memo.text);
		check(request(ThorAsset.ETH, "THOR.RUNE", thor,
				BigInteger.valueOf(20_000_000L)));
		reason(SwapException.Reason.SIZE_LIMIT, () -> check(request(
				ThorAsset.ETH, "THOR.RUNE", thor,
				BigInteger.valueOf(20_000_001L))));
		reason(SwapException.Reason.SIZE_LIMIT, () -> check(request(
				ThorAsset.ETH, "LTC.LTC", address("LTC.LTC"), TENTH_ETH)));
		net.b.poolBalance.put("ETH.ETH", "100000000");
		reason(SwapException.Reason.SIZE_LIMIT, () -> check(request(
				ThorAsset.ETH, "THOR.RUNE", thor, TENTH_ETH)));
		net.b.poolBalance.put("ETH.ETH", "1000000000");
		net.a.withPrices = false;
		reason(SwapException.Reason.SIZE_LIMIT, () -> check(request(
				ThorAsset.ETH, "THOR.RUNE", thor, TENTH_ETH)));
		net.a.withPrices = true;
		net.a.poolStatus.put("ETH.ETH", "Staged");
		reason(SwapException.Reason.POOL_UNAVAILABLE, () -> check(request(
				ThorAsset.ETH, "THOR.RUNE", thor, TENTH_ETH)));
	}

	@Test
	public void theGuardsHoldForEveryDestination() throws Exception {
		List<String> all = offered();
		assertEquals(19, all.size());
		int pairs = 0;
		for (String pool : all) {
			for (ThorAsset from : new ThorAsset[] {ThorAsset.ETH,
					ThorAsset.BTC}) {
				if (pool.equals(from.pool())) continue;
				String address = address(pool);
				BigInteger tooMuch = BigInteger.valueOf(
						from == ThorAsset.BTC ? 6_000_000L : 200_000_000L);
				reason(SwapException.Reason.SIZE_LIMIT,
						() -> check(request(from, pool, address, tooMuch)));
				reason(SwapException.Reason.BELOW_MINIMUM, () -> check(request(
						from, pool, address, BigInteger.valueOf(999_999L))));
				ThorClient.QuoteRequest r = request(from, pool, address);
				net.a.totalBps = ThorCrossCheck.MAX_TOTAL_BPS + 1;
				reason(SwapException.Reason.FEES_TOO_HIGH, () -> check(r));
				net.a.totalBps = 77;
				BigInteger agreed = net.b.expectedOut;
				net.b.expectedOut = new BigInteger("30276800000");
				reason(SwapException.Reason.PRICES_DISAGREE, () -> check(r));
				net.b.expectedOut = agreed;
				net.b.feeAssetOverride = "BTC.BTC".equals(pool) ? "ETH.ETH"
						: "BTC.BTC";
				reason(SwapException.Reason.MALFORMED, () -> check(r));
				net.b.feeAssetOverride = null;
				net.a.expiry = NOW + ThorCrossCheck.MAX_EXPIRY_SECONDS + 1;
				reason(SwapException.Reason.EXPIRY_TOO_FAR, () -> check(r));
				net.a.expiry = NOW + 900;
				net.b.memoOverride = "=:" + pool + ":" + address
						+ "x:29502000000/1/0";
				reason(SwapException.Reason.MEMO_MISMATCH, () -> check(r));
				net.b.memoOverride = null;
				pairs++;
			}
		}
		assertEquals(36, pairs);
	}

	@Test
	public void aSourceMemoThatNamesAnotherAssetOrAddressIsRefused()
			throws Exception {
		String address = address("DOGE.DOGE");
		ThorClient.QuoteRequest r = request(ThorAsset.ETH, "DOGE.DOGE", address);
		String tail = ":29502000000/1/0:" + ThorAffiliate.THOR_ADDRESS + ":50";
		for (String right : new String[] {"DOGE.DOGE", "doge.doge", "d", "D"}) {
			net.a.memoOverride = "=:" + right + ":" + address + tail;
			check(r);
		}
		for (String wrong : new String[] {
				"=:LTC.LTC:" + address + tail,
				"=:l:" + address + tail,
				"=:b:" + address + tail,
				"=:do:" + address + tail,
				"=:DOGE:" + address + tail,
				"=:DOGE.DOGE:" + address.toLowerCase(Locale.ROOT) + tail,
				"=:DOGE.DOGE:" + address.substring(1) + tail,
				"=:DOGE.DOGE:" + address + "/" + address + tail,
				"=:DOGE.DOGE:" + SwapAddressKit.sample(SwapChain.DOGE, 0x24)
						+ tail,
				"=:DOGE.DOGE:" + address + ":29502000000/1/0",
				"=:DOGE.DOGE:" + address + ":29502000000/3/0:"
						+ ThorAffiliate.THOR_ADDRESS + ":50"}) {
			net.a.memoOverride = wrong;
			reason(SwapException.Reason.MEMO_MISMATCH, () -> check(r));
		}
		net.a.memoOverride = null;
		String cosmos = address("GAIA.ATOM");
		ThorClient.QuoteRequest atom = request(ThorAsset.ETH, "GAIA.ATOM",
				cosmos);
		net.a.memoOverride = "=:GAIA.ATOM:" + cosmos.toUpperCase(Locale.ROOT)
				+ tail;
		check(atom);
		net.a.memoOverride = "=:GAIA.ATOM:" + address("THOR.RUNE") + tail;
		reason(SwapException.Reason.MEMO_MISMATCH, () -> check(atom));
	}

	@Test
	public void aShortNameFromASourceStandsForOneAssetOnly() {
		String[][] codes = {{"THOR.RUNE", "r"}, {"BTC.BTC", "b"},
				{"ETH.ETH", "e"}, {"GAIA.ATOM", "g"}, {"DOGE.DOGE", "d"},
				{"LTC.LTC", "l"}, {"BCH.BCH", "c"}, {"AVAX.AVAX", "a"},
				{"BSC.BNB", "s"}, {"BASE.ETH", "f"}, {"XRP.XRP", "x"},
				{"TRON.TRX", "tr"}, {"SOL.SOL", "o"}, {"ZEC.ZEC", "z"}};
		List<String> pools = Arrays.asList("BTC.BTC", "ETH.ETH", DAI, USDT,
				ThorFake.BSC_USDT, ThorFake.TRON_USDT, "TRON.TRX", "BSC.BNB");
		for (String[] x : codes) {
			for (String[] y : codes) {
				assertEquals(x[0] + " " + y[1], x == y,
						ThorMemoParser.nodeField(y[1], asset(x[0]), pools));
				assertEquals(x == y, ThorMemoParser.nodeField(
						y[1].toUpperCase(Locale.ROOT), asset(x[0]), null));
			}
			assertTrue(ThorMemoParser.nodeField(x[0], asset(x[0]), pools));
			assertFalse(ThorMemoParser.nodeField(x[1], asset(ThorFake.BSC_USDT),
					pools));
			assertFalse(ThorMemoParser.nodeField(x[1], asset(DAI), pools));
			assertFalse(ThorMemoParser.ownField(x[1], asset(x[0])));
		}
		SwapAsset token = asset(ThorFake.BSC_USDT);
		assertTrue(ThorMemoParser.nodeField("BSC.USDT", token, pools));
		assertTrue(ThorMemoParser.nodeField("bsc.usdt", token, pools));
		assertFalse(ThorMemoParser.nodeField("BSC.USDT", token, null));
		assertFalse(ThorMemoParser.nodeField("ETH.USDT", token, pools));
		assertTrue(ThorMemoParser.nodeField("BSC.USDT-9027B3197955", token,
				pools));
		assertFalse(ThorMemoParser.nodeField("BSC.USDT-B3197955", token, pools));
		assertFalse(ThorMemoParser.nodeField("BSC.USDT-9027B3197956", token,
				pools));
		List<String> twins = new ArrayList<>(pools);
		twins.add("BSC.USDT-0XAAAAAAAAAAAAAAAAAAAAAAAAAAA5246999027B3197955");
		assertFalse(ThorMemoParser.nodeField("BSC.USDT", token, twins));
		assertFalse(ThorMemoParser.nodeField("BSC.USDT-9027B3197955", token,
				twins));
		assertTrue(ThorMemoParser.nodeField(ThorFake.BSC_USDT, token, twins));
		SwapAsset tron = asset(ThorFake.TRON_USDT);
		assertTrue(ThorMemoParser.nodeField("TRON.USDT", tron, pools));
		assertTrue(ThorMemoParser.nodeField("TRON.USDT-PL8OTSZGJLJ6T", tron,
				pools));
		assertFalse(ThorMemoParser.nodeField("tr", tron, pools));
	}
}
