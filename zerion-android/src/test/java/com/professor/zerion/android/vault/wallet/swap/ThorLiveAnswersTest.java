package com.professor.zerion.android.vault.wallet.swap;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorLiveAnswersTest {

	private static final String COMPROMISED = "thorpub1addwnpepqvpnhwzqkd2zqkxsj"
			+ "272faf4ezsngwh773wjdfkus8m4f860u3g5ka22v28";
	private static final String BTC_EARLY =
			"bc1qq7q55q00lfyuqvea56ufzer4ud84frkeyf6rdg";
	private static final String BTC_LATE =
			"bc1qszlynyyzug0ddj6wdnfmeczcchvyppv3pf55hq";
	private static final String LTC_SHORT = "LXUovN3pBTnshHq4QTWBqK39qda1yTZi3a";
	private static final String LTC_LONG = "ltc1qz97qc3gskdfhyll39aw4da0hsnmqh42"
			+ "uhfnr8fp4wgvmmwm6s0qsec34g6";
	private static final String XRP = "rBVQUKPq5A7MVGJ9PbMFCXx7q34NfD8Eik";
	private static final String BSC_ADDRESS =
			"0xe02890902b437e8fd05c64331ea7942bf40e0d6b";
	private static final String RUNE_ADDRESS =
			"thor1kwm6mqsuwk4zhhhxups3uf8wcjdf8nd5ndhdny";
	private static final BigInteger SAT = BigInteger.valueOf(1_000_000L);
	private static final long HEIGHT = 29_135_930L;
	private static final long PAUSE_UNTIL = 29_055_392L;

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

	private static String text(String name) throws IOException {
		try (InputStream in = ThorLiveAnswersTest.class.getResourceAsStream(
				"/thor/live/" + name)) {
			assertNotNull(name, in);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buf = new byte[8192];
			int n;
			while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
			return new String(out.toByteArray(), StandardCharsets.UTF_8);
		}
	}

	static final class Saved implements ThorClient.Reader {

		final Map<String, String> files = new HashMap<>();
		final List<String> urls = new ArrayList<>();

		Saved() {
			for (String s : new String[] {"A", "B"}) {
				files.put(s + "/inbound_addresses",
						"r3_" + s + "_inbound_addresses.json");
				files.put(s + "/mimir", "r3_" + s + "_mimir.json");
				files.put(s + "/lastblock", "r3_" + s + "_lastblock.json");
				files.put(s + "/vaults/asgard", "r3_" + s + "_vaults_asgard.json");
				files.put(s + "/pools", "r3_" + s + "_pools.json");
				files.put(s + "/thorname/zerionproject",
						"thorname_zerionproject_" + s + ".json");
			}
		}

		Saved(String set) {
			for (String s : new String[] {"A", "B"}) {
				String start = "run2_" + set + "_" + s + "_";
				files.put(s + "/inbound_addresses",
						start + "inbound_addresses.json");
				files.put(s + "/mimir", start + "mimir.json");
				files.put(s + "/lastblock", start + "lastblock.json");
				files.put(s + "/vaults/asgard", start + "vaults_asgard.json");
				files.put(s + "/pools", start + "pools.json");
				files.put(s + "/thorname/zerionproject",
						start + "thorname_zerionproject.json");
			}
		}

		@Nullable
		@Override
		public ThorClient.Answer read(String url, String isolationTag) {
			urls.add(url);
			String source = url.startsWith(ThorFake.A + "/thorchain") ? "A"
					: url.startsWith(ThorFake.B + "/thorchain") ? "B" : null;
			if (source == null) return null;
			String name = files.get(source + url.substring(
					url.indexOf("/thorchain") + "/thorchain".length()));
			if (name == null) return null;
			try {
				return new ThorClient.Answer(200, text(name));
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private static ThorClient.Snapshot late(Saved saved, String url)
			throws Exception {
		ThorClient client = new ThorClient(ThorFake.endpoint(url), saved, "t",
				ThorAffiliate.Route.THORCHAIN, ms -> {
				});
		return client.state(null, true).withName(
				client.nameOrNull(ThorAffiliate.NAME));
	}

	private static Set<String> haltedChains(ThorMimir m) {
		Set<String> out = new HashSet<>();
		for (SwapChain c : SwapChain.values()) {
			if (m.halted(c.id(), HEIGHT)) out.add(c.id());
		}
		return out;
	}

	private static Set<String> stopped(ThorClient.Snapshot s) {
		Set<String> out = new HashSet<>();
		for (SwapChain c : SwapChain.values()) {
			if (!ThorCrossCheck.running(s, c.id())) out.add(c.id());
		}
		return out;
	}

	private static Set<String> set(String... values) {
		return new HashSet<>(Arrays.asList(values));
	}

	private static Set<String> everyChain() {
		Set<String> out = new HashSet<>();
		for (SwapChain c : SwapChain.values()) out.add(c.id());
		return out;
	}

	private static ThorClient.Snapshot at(ThorClient.Snapshot s, long height) {
		return new ThorClient.Snapshot(s.endpoint, s.inbound, s.mimir, height,
				s.vaults, s.pools, null).withName(s.name);
	}

	private static ThorClient.Snapshot with(ThorClient.Snapshot s,
			ThorMimir mimir) {
		return new ThorClient.Snapshot(s.endpoint, s.inbound, mimir, s.height,
				s.vaults, s.pools, null).withName(s.name);
	}

	private static long sample(int n, String source) throws Exception {
		Saved saved = new Saved();
		saved.files.put(source + "/lastblock",
				"run2_hs_" + n + "_" + source + "_lastblock.json");
		return new ThorClient(ThorFake.endpoint("A".equals(source) ? ThorFake.A
				: ThorFake.B), saved, "t", ThorAffiliate.Route.THORCHAIN, ms -> {
				}).lastBlock();
	}

	@Test
	public void everySavedStateSetOfTheSecondRunGivesTheOfferedList()
			throws Exception {
		assertEquals(20L, ThorCrossCheck.MAX_HEIGHT_GAP);
		long[][] heights = {{29137240L, 29137244L}, {29137272L, 29137274L},
				{29137281L, 29137284L}};
		String[] sets = {"s1", "s2", "s3"};
		ThorAffiliate.Fee named = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.BTC, true);
		SwapAsset xrp = SwapAsset.parse("XRP.XRP");
		for (int i = 0; i < sets.length; i++) {
			Saved saved = new Saved(sets[i]);
			ThorClient.Snapshot a = late(saved, ThorFake.A);
			ThorClient.Snapshot b = late(saved, ThorFake.B);
			assertEquals(sets[i], heights[i][0], a.height);
			assertEquals(sets[i], heights[i][1], b.height);
			assertTrue(sets[i], ThorCrossCheck.named(a, b));
			assertEquals(sets[i], set("ETH"), stopped(a));
			assertEquals(sets[i], set("ETH"), stopped(b));
			List<SwapAsset> offered = ThorCrossCheck.offered(a, b);
			assertEquals(sets[i], 25, offered.size());
			assertEquals(sets[i], ThorAsset.BTC, offered.get(0).own);
			Set<String> pools = new HashSet<>();
			for (SwapAsset asset : offered) {
				assertFalse(asset.pool(), "ETH".equals(asset.chain));
				assertTrue(asset.pool(), pools.add(asset.pool()));
			}
			for (String expected : new String[] {"BTC.BTC", "LTC.LTC",
					"XRP.XRP", "SOL.SOL", "DOGE.DOGE", "THOR.RUNE", "THOR.TCY",
					"TRON.USDT-TR7NHQJEKQXGTCI8Q8ZY4PL8OTSZGJLJ6T",
					"BASE.USDC-0X833589FCD6EDB6E08F4C7C32D4F71B54BDA02913"}) {
				assertTrue(sets[i] + " " + expected, pools.contains(expected));
			}
			ThorClient.QuoteRequest request = new ThorClient.QuoteRequest(
					ThorAsset.BTC, xrp, SAT, SwapAddress.check(SwapChain.XRP, XRP),
					100, named);
			ThorCrossCheck.ready(request, a, b);

			ThorClient.Snapshot edge = at(a, b.height - 20);
			assertEquals(sets[i], offered, ThorCrossCheck.offered(edge, b));
			assertEquals(sets[i], offered, ThorCrossCheck.offered(b, edge));
			ThorCrossCheck.ready(request, edge, b);
			ThorClient.Snapshot behind = at(a, b.height - 21);
			reason(SwapException.Reason.CHAIN_STALLED,
					() -> ThorCrossCheck.offered(behind, b));
			reason(SwapException.Reason.CHAIN_STALLED,
					() -> ThorCrossCheck.offered(b, behind));
			reason(SwapException.Reason.CHAIN_STALLED,
					() -> ThorCrossCheck.ready(request, behind, b));
			ThorClient.Snapshot ahead = at(a, b.height + 21);
			reason(SwapException.Reason.CHAIN_STALLED,
					() -> ThorCrossCheck.offered(ahead, b));
			reason(SwapException.Reason.CHAIN_STALLED,
					() -> ThorCrossCheck.ready(request, ahead, b));
		}
	}

	@Test
	public void theRecheckFollowsTheHigherOfTheTwoSavedHeights()
			throws Exception {
		long[] first = {sample(1, "A"), sample(1, "B")};
		long[] second = {sample(2, "A"), sample(2, "B")};
		long[] third = {sample(3, "A"), sample(3, "B")};
		long[] fourth = {sample(4, "A"), sample(4, "B")};
		assertEquals(29137253L, first[0]);
		assertEquals(29137253L, first[1]);
		assertEquals(29137254L, second[0]);
		assertEquals(29137254L, second[1]);
		assertEquals(second[0] - 2, third[0]);
		assertEquals(second[1] + 1, third[1]);
		assertEquals(29137255L, fourth[0]);
		assertEquals(29137255L, fourth[1]);

		ThorFake net = new ThorFake();
		ThorClient.QuoteRequest request = new ThorClient.QuoteRequest(
				ThorAsset.ETH, ThorAsset.USDT, BigInteger.valueOf(10_000_000L),
				"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed", 100,
				ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
						ThorAsset.ETH));
		net.a.height = second[0];
		net.b.height = second[1];
		ThorCrossCheck.Checked reviewed = ThorCrossCheck.check(request,
				net.snapshot(ThorFake.A, request, true),
				net.snapshot(ThorFake.B, request, true), ThorFake.NOW);
		assertEquals(second[0], reviewed.heightA);
		assertEquals(second[1], reviewed.heightB);
		long[][] passing = {third, fourth, {third[1], third[0]},
				{second[0] + 1, second[1] - 19}, {second[0] - 19, second[1] + 1}};
		for (long[] now : passing) {
			net.a.height = now[0];
			net.b.height = now[1];
			ThorCrossCheck.recheck(reviewed, net.snapshot(ThorFake.A, null, true),
					net.snapshot(ThorFake.B, null, true), ThorFake.NOW + 12);
		}
		long[][] refused = {first, second, {second[0] - 2, second[1]},
				{second[0], second[1] - 2}, {second[0] - 1, second[1] - 3},
				{second[0] + 1, second[1] - 20}, {second[0] - 20, second[1] + 1}};
		for (long[] now : refused) {
			net.a.height = now[0];
			net.b.height = now[1];
			reason(SwapException.Reason.CHAIN_STALLED, () -> ThorCrossCheck.recheck(
					reviewed, net.snapshot(ThorFake.A, null, true),
					net.snapshot(ThorFake.B, null, true), ThorFake.NOW + 12));
		}
	}

	@Test
	public void theSavedGlobalKeysLeaveTheNetworkRunningAndEachOneStopsEveryPair()
			throws Exception {
		Saved saved = new Saved("s2");
		ThorClient.Snapshot a = late(saved, ThorFake.A);
		ThorClient.Snapshot b = late(saved, ThorFake.B);
		String text = text("run2_s2_A_mimir.json");
		assertEquals(Arrays.asList("HALTTRADING", "HALTSIGNING",
				"HALTCHAINGLOBAL", "HALTTHORCHAIN"), ThorMimir.globalHaltKeys());
		for (ThorMimir m : new ThorMimir[] {a.mimir, b.mimir}) {
			for (String key : ThorMimir.globalHaltKeys()) {
				assertEquals(key, Long.valueOf(0L), m.get(key));
			}
			assertEquals(Long.valueOf(PAUSE_UNTIL), m.get("NODEPAUSECHAINGLOBAL"));
			assertFalse(m.pausedAt(a.height));
		}
		assertTrue(PAUSE_UNTIL < a.height);
		assertFalse(a.inbound.globalPaused());
		assertEquals(set("ETH"), stopped(a));
		assertEquals(25, ThorCrossCheck.offered(a, b).size());
		ThorClient.QuoteRequest request = new ThorClient.QuoteRequest(
				ThorAsset.BTC, SwapAsset.parse("XRP.XRP"), SAT,
				SwapAddress.check(SwapChain.XRP, XRP), 100, null);
		ThorCrossCheck.ready(request, a, b);

		for (String key : ThorMimir.globalHaltKeys()) {
			String zero = "\"" + key + "\": 0,";
			assertTrue(key, text.contains(zero));
			for (long value : new long[] {1L, a.height - 500L, a.height,
					a.height + 500L}) {
				ThorClient.Snapshot halted = with(a, ThorMimir.parse(
						text.replace(zero, "\"" + key + "\": " + value + ",")));
				assertEquals(key + " " + value, everyChain(), stopped(halted));
				assertTrue(key, ThorCrossCheck.offered(halted, b).isEmpty());
				assertTrue(key, ThorCrossCheck.offered(b, halted).isEmpty());
				reason(SwapException.Reason.HALTED,
						() -> ThorCrossCheck.ready(request, halted, b));
				reason(SwapException.Reason.HALTED,
						() -> ThorCrossCheck.ready(request, b, halted));
			}
		}

		String pause = "\"NODEPAUSECHAINGLOBAL\": " + PAUSE_UNTIL + ",";
		assertTrue(text.contains(pause));
		ThorClient.Snapshot paused = with(a, ThorMimir.parse(text.replace(pause,
				"\"NODEPAUSECHAINGLOBAL\": " + (a.height + 1) + ",")));
		assertEquals(everyChain(), stopped(paused));
		assertTrue(ThorCrossCheck.offered(paused, b).isEmpty());
		reason(SwapException.Reason.HALTED,
				() -> ThorCrossCheck.ready(request, paused, b));
		reason(SwapException.Reason.HALTED,
				() -> ThorCrossCheck.ready(request, b, paused));
		ThorClient.Snapshot reached = with(a, ThorMimir.parse(text.replace(pause,
				"\"NODEPAUSECHAINGLOBAL\": " + a.height + ",")));
		assertEquals(set("ETH"), stopped(reached));
		ThorCrossCheck.ready(request, reached, b);
		ThorClient.Snapshot none = with(a, ThorMimir.parse(text.replace(pause,
				"\"NODEPAUSECHAINGLOBAL\": 0,")));
		assertEquals(set("ETH"), stopped(none));
		assertEquals(25, ThorCrossCheck.offered(none, b).size());
	}

	@Test
	public void theSavedMimirOfBothSourcesParsesAndAgreesOnWhatIsHalted()
			throws Exception {
		Map<String, Object> raw = ThorJson.obj(ThorJson.root(
				text("A_mimir.json")));
		assertEquals(322, raw.size());
		int longKeys = 0;
		int longest = 0;
		for (String k : raw.keySet()) {
			if (k.length() > 64) longKeys++;
			longest = Math.max(longest, k.length());
		}
		assertEquals(36, longKeys);
		assertEquals(98, longest);
		ThorMimir earlyA = ThorMimir.parse(text("A_mimir.json"));
		ThorMimir earlyB = ThorMimir.parse(text("B_mimir.json"));
		ThorMimir lateA = ThorMimir.parse(text("r3_A_mimir.json"));
		ThorMimir lateB = ThorMimir.parse(text("r3_B_mimir.json"));
		for (String k : raw.keySet()) {
			assertNotNull(k, earlyA.get(k.toUpperCase(Locale.ROOT)));
		}
		assertEquals(set("BTC", "ETH"), haltedChains(earlyA));
		assertEquals(set("BTC", "ETH"), haltedChains(earlyB));
		assertEquals(set("ETH"), haltedChains(lateA));
		assertEquals(set("ETH"), haltedChains(lateB));
		for (ThorMimir m : new ThorMimir[] {earlyA, earlyB, lateA, lateB}) {
			assertTrue(m.compromised(COMPROMISED));
			assertTrue(m.compromised(COMPROMISED.toUpperCase(Locale.ROOT)));
			assertFalse(m.compromised(""));
			assertFalse(m.compromised(COMPROMISED.substring(1)));
			assertEquals(Long.valueOf(1L), m.get("HALTETHTRADING"));
		}
		assertEquals(Long.valueOf(1L), earlyA.get("HALTSIGNINGBTC"));
		assertEquals(Long.valueOf(0L), lateA.get("HALTSIGNINGBTC"));
	}

	@Test
	public void aSolvencyHaltOfOneVaultHaltsTheChainItNames() throws Exception {
		String saved = text("r3_A_mimir.json");
		Map<String, Object> raw = ThorJson.obj(ThorJson.root(saved));
		int found = 0;
		for (String chain : new String[] {"AVAX", "ETH", "SOL", "TRON",
				"GAIA"}) {
			String key = null;
			for (String k : raw.keySet()) {
				if (k.startsWith("SOLVENCYHALTVAULT-THORPUB1")
						&& k.endsWith("-" + chain)) {
					key = k;
				}
			}
			assertNotNull(chain, key);
			assertTrue(key.length() > 64);
			String changed = saved.replace("\"" + key + "\": 0",
					"\"" + key + "\": 1");
			assertFalse(chain, changed.equals(saved));
			Set<String> expected = set("ETH");
			expected.add(chain);
			assertEquals(expected, haltedChains(ThorMimir.parse(changed)));
			found++;
		}
		assertEquals(5, found);
		assertTrue(saved.contains("\"SOLVENCYHALTDOGECHAIN\": 0"));
		assertEquals(set("ETH", "DOGE"), haltedChains(ThorMimir.parse(
				saved.replace("\"SOLVENCYHALTDOGECHAIN\": 0",
						"\"SOLVENCYHALTDOGECHAIN\": 5"))));
		assertEquals(set("ETH"), haltedChains(ThorMimir.parse(saved)));
	}

	@Test
	public void mimirKeysAreReadUpToTheLongestLengthOnly() throws Exception {
		StringBuilder key = new StringBuilder();
		while (key.length() < ThorMimir.MAX_KEY) key.append('K');
		assertEquals(256, ThorMimir.MAX_KEY);
		assertEquals(Long.valueOf(7L), ThorMimir.parse("{\"" + key + "\":7}")
				.get(key.toString()));
		reason(SwapException.Reason.MALFORMED,
				() -> ThorMimir.parse("{\"" + key + "K\":7}"));
		reason(SwapException.Reason.MALFORMED,
				() -> ThorMimir.parse("{\"\":7}"));
		reason(SwapException.Reason.MALFORMED,
				() -> ThorMimir.parse("{\"HALTTRADING\":\"x\"}"));
		reason(SwapException.Reason.MALFORMED,
				() -> ThorMimir.parse("{\"HALTTRADING\":true}"));
		reason(SwapException.Reason.MALFORMED,
				() -> ThorMimir.parse("{\"HALTTRADING\":1.5}"));
	}

	@Test
	public void theSavedStateSaysWhichChainsRunAndWhatIsOffered()
			throws Exception {
		Saved saved = new Saved();
		ThorClient.Snapshot a = late(saved, ThorFake.A);
		ThorClient.Snapshot b = late(saved, ThorFake.B);
		assertEquals(12, saved.urls.size());
		assertEquals(set("ETH"), stopped(a));
		assertEquals(set("ETH"), stopped(b));
		assertEquals(29135928L, a.height);
		assertEquals(29135930L, b.height);
		assertEquals(2L, Math.abs(a.height - b.height));
		ThorClient.Snapshot early = new ThorClient.Snapshot(a.endpoint,
				ThorInbound.parse(text("A_inbound_addresses.json")),
				ThorMimir.parse(text("A_mimir.json")), a.height, a.vaults,
				a.pools, null);
		assertEquals(set("BTC", "ETH"), stopped(early));

		List<SwapAsset> offered = ThorCrossCheck.offered(a, b);
		Set<String> pools = new HashSet<>();
		for (SwapAsset asset : offered) {
			assertTrue(asset.pool(), asset.supported());
			assertFalse(asset.pool(), "ETH".equals(asset.chain));
			assertTrue(asset.pool(), pools.add(asset.pool()));
		}
		assertEquals(ThorAsset.BTC, offered.get(0).own);
		assertNull(offered.get(1).own);
		for (String expected : new String[] {"BTC.BTC", "LTC.LTC", "XRP.XRP",
				"SOL.SOL", "DOGE.DOGE", "BCH.BCH", "ZEC.ZEC", "GAIA.ATOM",
				"TRON.TRX", "BSC.BNB", "AVAX.AVAX", "BASE.ETH", "THOR.RUNE",
				"TRON.USDT-TR7NHQJEKQXGTCI8Q8ZY4PL8OTSZGJLJ6T",
				"BSC.USDT-0X55D398326F99059FF775485246999027B3197955",
				"BASE.USDC-0X833589FCD6EDB6E08F4C7C32D4F71B54BDA02913"}) {
			assertTrue(expected, pools.contains(expected));
		}
		assertFalse(ThorCrossCheck.offered(early, b).contains(
				SwapAsset.of(ThorAsset.BTC)));
		assertTrue(ThorCrossCheck.offered(early, b).contains(
				SwapAsset.parse("LTC.LTC")));

		ThorPools pa = a.pools;
		ThorPools pb = b.pools;
		assertNotNull(pa);
		assertNotNull(pb);
		ThorPools.Pool ether = pa.get("ETH.ETH");
		assertNotNull(ether);
		assertTrue(ether.available());
		assertTrue(ether.tradingHalted);
		assertFalse(ether.open());
		ThorPools.Pool bitcoin = pa.get("BTC.BTC");
		assertNotNull(bitcoin);
		assertTrue(bitcoin.open());
		assertEquals(0, bitcoin.decimals);
		assertEquals(6, pa.get("XRP.XRP").decimals);
		assertEquals(9, pa.get("SOL.SOL").decimals);
		assertEquals(6, ThorCrossCheck.shownDecimals(pa, pb,
				SwapAsset.parse("XRP.XRP")));
		assertEquals(6, ThorCrossCheck.shownDecimals(pa, pb,
				SwapAsset.parse("GAIA.ATOM")));
		assertEquals(6, ThorCrossCheck.shownDecimals(pa, pb, SwapAsset.parse(
				"TRON.USDT-TR7NHQJEKQXGTCI8Q8ZY4PL8OTSZGJLJ6T")));
		assertEquals(8, ThorCrossCheck.shownDecimals(pa, pb,
				SwapAsset.parse("SOL.SOL")));
		assertEquals(8, ThorCrossCheck.shownDecimals(pa, pb,
				SwapAsset.parse("DOGE.DOGE")));
		assertEquals(8, ThorCrossCheck.shownDecimals(pa, pb, SwapAsset.rune()));
	}

	@Test
	public void aRequestIsAnsweredFromTheSavedStateBeforeAnyQuote()
			throws Exception {
		Saved saved = new Saved();
		ThorClient.Snapshot a = late(saved, ThorFake.A);
		ThorClient.Snapshot b = late(saved, ThorFake.B);
		assertTrue(ThorCrossCheck.named(a, b));
		ThorAffiliate.Fee named = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.BTC, true);
		SwapAsset xrp = SwapAsset.parse("XRP.XRP");
		SwapAsset ltc = SwapAsset.parse("LTC.LTC");
		ThorCrossCheck.ready(new ThorClient.QuoteRequest(ThorAsset.BTC, xrp, SAT,
				SwapAddress.check(SwapChain.XRP, XRP), 100, named), a, b);
		ThorCrossCheck.ready(new ThorClient.QuoteRequest(ThorAsset.BTC, ltc, SAT,
				SwapAddress.check(SwapChain.LTC, LTC_SHORT), 100, named), a, b);
		reason(SwapException.Reason.MEMO_TOO_LONG, () -> ThorCrossCheck.ready(
				new ThorClient.QuoteRequest(ThorAsset.BTC, ltc, SAT,
						SwapAddress.check(SwapChain.LTC, LTC_LONG), 100, null),
				a, b));
		reason(SwapException.Reason.HALTED, () -> ThorCrossCheck.ready(
				new ThorClient.QuoteRequest(ThorAsset.ETH, ltc,
						BigInteger.valueOf(10_000_000L),
						SwapAddress.check(SwapChain.LTC, LTC_SHORT), 100,
						ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
								ThorAsset.ETH, true)), a, b));
		reason(SwapException.Reason.HALTED, () -> ThorCrossCheck.ready(
				new ThorClient.QuoteRequest(ThorAsset.BTC,
						SwapAsset.of(ThorAsset.ETH), SAT, SwapAddress.check(
						SwapChain.ETH, BSC_ADDRESS), 100, null), a, b));
		for (String url : saved.urls) assertFalse(url, url.contains("/quote/"));
	}

	@Test
	public void aQuotedBitcoinAddressOfAnyActiveVaultIsAcceptedAndNoOther()
			throws Exception {
		Saved saved = new Saved();
		ThorClient.Snapshot a = late(saved, ThorFake.A);
		ThorClient.Snapshot b = late(saved, ThorFake.B);
		ThorInbound.Entry listed = a.inbound.get("BTC");
		assertNotNull(listed);
		assertEquals(BTC_LATE, listed.address);
		assertEquals(BTC_EARLY, ThorInbound.parse(text(
				"A_inbound_addresses.json")).get("BTC").address);
		Set<String> active = new HashSet<>();
		Set<String> inactive = new HashSet<>();
		for (Object o : ThorJson.arr(ThorJson.root(
				text("r3_A_vaults_asgard.json")))) {
			Map<String, Object> vault = ThorJson.obj(o);
			String status = ThorJson.str(vault, "status");
			for (Object e : ThorJson.arr(vault.get("addresses"))) {
				Map<String, Object> entry = ThorJson.obj(e);
				if (!"BTC".equals(ThorJson.str(entry, "chain"))) continue;
				(ThorVaults.ACTIVE.equals(status) ? active : inactive)
						.add(ThorJson.str(entry, "address"));
			}
		}
		assertEquals(5, active.size());
		assertFalse(inactive.isEmpty());
		assertTrue(active.contains(BTC_EARLY));
		assertTrue(active.contains(BTC_LATE));
		for (String vault : active) {
			assertFalse(inactive.contains(vault));
			assertTrue(a.vaults.isActive("BTC", vault));
			assertTrue(b.vaults.isActive("BTC", vault));
			assertFalse(a.vaults.keysOf("BTC", vault).isEmpty());
			for (String key : a.vaults.keysOf("BTC", vault)) {
				assertFalse(a.mimir.compromised(key));
			}
			ThorCrossCheck.requireBitcoinVault(vault, BTC_LATE, a, b);
			ThorCrossCheck.requireBitcoinVault(BTC_LATE, vault, a, b);
		}
		for (String vault : inactive) {
			assertFalse(a.vaults.isActive("BTC", vault));
			reason(SwapException.Reason.VAULT_UNCONFIRMED, () ->
					ThorCrossCheck.requireBitcoinVault(vault, BTC_LATE, a, b));
			reason(SwapException.Reason.VAULT_UNCONFIRMED, () ->
					ThorCrossCheck.requireBitcoinVault(BTC_LATE, vault, a, b));
		}
		reason(SwapException.Reason.VAULT_UNCONFIRMED, () ->
				ThorCrossCheck.requireBitcoinVault(
						BTC_EARLY.toUpperCase(Locale.ROOT), BTC_LATE, a, b));
		reason(SwapException.Reason.VAULT_UNCONFIRMED, () ->
				ThorCrossCheck.requireBitcoinVault(
						"bc1qnjg0jd8228aq7egyzacy8cys3knf9xvrerkf9g", BTC_LATE,
						a, b));

		String key = a.vaults.keysOf("BTC", BTC_EARLY).iterator().next();
		ThorClient.Snapshot marked = new ThorClient.Snapshot(a.endpoint,
				a.inbound, ThorMimir.parse(text("r3_A_mimir.json").replace("{",
				"{\"COMPROMISEDVAULT-" + key.toUpperCase(Locale.ROOT)
						+ "\": 1,")), a.height, a.vaults, a.pools, null);
		reason(SwapException.Reason.VAULT_UNCONFIRMED, () ->
				ThorCrossCheck.requireBitcoinVault(BTC_EARLY, BTC_EARLY, marked,
						b));
		reason(SwapException.Reason.VAULT_UNCONFIRMED, () ->
				ThorCrossCheck.requireBitcoinVault(BTC_EARLY, BTC_EARLY, b,
						marked));
		ThorCrossCheck.requireBitcoinVault(BTC_LATE, BTC_LATE, marked, b);
	}

	@Test
	public void theSavedNameAnswersPassTheNameCheckAndAnOldOneDoesNot()
			throws Exception {
		ThorName a = ThorName.parse(text("thorname_zerionproject_A.json"));
		ThorName b = ThorName.parse(text("thorname_zerionproject_B.json"));
		assertEquals(a, b);
		assertEquals("zerionproject", a.name);
		assertEquals(ThorAffiliate.NAME, a.name);
		assertEquals("thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw", a.owner);
		assertEquals(ThorAffiliate.NAME_OWNER, a.owner);
		assertEquals(39647149L, a.expiry);
		Saved saved = new Saved();
		saved.files.put("A/lastblock", "thorname_time_lastblock_A.json");
		saved.files.put("B/lastblock", "thorname_time_lastblock_B.json");
		long heightA = new ThorClient(ThorFake.endpoint(ThorFake.A), saved, "t",
				ThorAffiliate.Route.THORCHAIN, ms -> {
				}).lastBlock();
		long heightB = new ThorClient(ThorFake.endpoint(ThorFake.B), saved, "t",
				ThorAffiliate.Route.THORCHAIN, ms -> {
				}).lastBlock();
		assertTrue(heightA > 29_000_000L);
		assertTrue(ThorAffiliate.named(a, b, heightA, heightB));
		long edge = a.expiry - ThorAffiliate.NAME_MIN_BLOCKS_LEFT;
		assertEquals(100_800L, ThorAffiliate.NAME_MIN_BLOCKS_LEFT);
		assertTrue(ThorAffiliate.named(a, b, edge, edge));
		assertFalse(ThorAffiliate.named(a, b, edge + 1, edge));
		assertFalse(ThorAffiliate.named(a, b, edge, edge + 1));
		assertFalse(ThorAffiliate.named(a, b, a.expiry + 5, a.expiry + 5));
		assertFalse(ThorAffiliate.named(a, b, 0, heightB));
		assertFalse(ThorAffiliate.named(a, null, heightA, heightB));
		assertFalse(ThorAffiliate.named(null, b, heightA, heightB));
		String other = text("thorname_zerionproject_B.json").replace(
				ThorAffiliate.NAME_OWNER,
				"thor1kwm6mqsuwk4zhhhxups3uf8wcjdf8nd5ndhdny");
		assertFalse(ThorAffiliate.named(a, ThorName.parse(other), heightA,
				heightB));
		assertFalse(ThorAffiliate.named(ThorName.parse(other),
				ThorName.parse(other), heightA, heightB));
		String sooner = text("thorname_zerionproject_B.json").replace(
				"39647149", "39647148");
		assertFalse(ThorAffiliate.named(a, ThorName.parse(sooner), heightA,
				heightB));
		String renamed = text("thorname_zerionproject_A.json").replace(
				"\"zerionproject\"", "\"zerionprojec\"");
		assertFalse(ThorAffiliate.named(ThorName.parse(renamed),
				ThorName.parse(renamed), heightA, heightB));
	}

	@Test
	public void aSavedQuoteWithTheNameMatchesTheMemoTheAppBuilds()
			throws Exception {
		Saved saved = new Saved();
		List<String> names = late(saved, ThorFake.A).pools.names();
		ThorQuote byName = ThorQuote.parse(text("q_302_A.json"), true);
		ThorQuote byNameB = ThorQuote.parse(text("q_302_B.json"), true);
		ThorQuote byAddress = ThorQuote.parse(text("q_301_A.json"), true);
		assertEquals(byName.memo, byNameB.memo);
		assertTrue(byName.memo.endsWith(":zerionproject:50"));
		assertTrue(byAddress.memo.endsWith(":" + ThorAffiliate.THOR_ADDRESS
				+ ":50"));
		assertEquals(byAddress.feeAffiliate, byName.feeAffiliate);
		assertEquals(byAddress.expectedOut, byName.expectedOut);
		assertTrue(byName.feeAffiliate.signum() > 0);
		ThorMemoParser.Parsed p = ThorMemoParser.parse(byName.memo);
		assertEquals("l", p.assetField);
		assertEquals(LTC_SHORT, p.destination);
		assertEquals(new BigInteger("1750571320"), p.limit);
		assertEquals(ThorAffiliate.NAME, p.affiliate);
		assertEquals(50, p.affiliateBps);

		SwapAsset ltc = SwapAsset.parse("LTC.LTC");
		SwapAddress.Checked target = SwapAddress.check(SwapChain.LTC, LTC_SHORT);
		BigInteger limit = ThorMemo.limitFor(byName.expectedOut, 100);
		ThorMemo named = ThorMemo.build(ThorAsset.ETH, ltc, target, limit,
				ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
						ThorAsset.ETH, true), names);
		ThorMemo addressed = ThorMemo.build(ThorAsset.ETH, ltc, target, limit,
				ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
						ThorAsset.ETH, false), names);
		assertEquals("=:LTC.LTC:" + LTC_SHORT + ":17505e5/1/0:zerionproject:50",
				named.text);
		assertEquals(new BigInteger("1750500000"),
				ThorMemoParser.parse(named.text).limit);
		assertEquals("=:LTC.LTC:" + LTC_SHORT + ":17505e5/1/0:"
				+ ThorAffiliate.THOR_ADDRESS + ":50", addressed.text);
		ThorMemoParser.requireCompatible(byName.memo, named, ltc,
				byName.expectedOut, names);
		ThorMemoParser.requireCompatible(byAddress.memo, addressed, ltc,
				byAddress.expectedOut, names);
		reason(SwapException.Reason.MEMO_MISMATCH, () ->
				ThorMemoParser.requireCompatible(byName.memo, addressed, ltc,
						byName.expectedOut, names));
		reason(SwapException.Reason.MEMO_MISMATCH, () ->
				ThorMemoParser.requireCompatible(byAddress.memo, named, ltc,
						byAddress.expectedOut, names));
		reason(SwapException.Reason.MEMO_MISMATCH, () ->
				ThorMemoParser.requireCompatible(byName.memo.replace(
						":zerionproject:50", ":zerionproject:51"), named, ltc,
						byName.expectedOut, names));
		reason(SwapException.Reason.MEMO_MISMATCH, () ->
				ThorMemoParser.requireCompatible(byName.memo.replace(
						":zerionproject:50", ":zerionprojecu:50"), named, ltc,
						byName.expectedOut, names));
		reason(SwapException.Reason.MEMO_MISMATCH, () ->
				ThorMemoParser.requireCompatible(byName.memo.replace(
						":zerionproject:50", ""), named, ltc,
						byName.expectedOut, names));
	}

	@Test
	public void fromBitcoinTheNameIsCarriedOnlyWhereTheMemoHasRoom()
			throws Exception {
		Saved saved = new Saved();
		List<String> names = late(saved, ThorFake.A).pools.names();
		ThorAffiliate.Fee named = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.BTC, true);
		assertNotNull(named);
		ThorQuote toXrp = ThorQuote.parse(text("q_423_A.json"), false);
		assertEquals(71, toXrp.memo.length());
		assertTrue(toXrp.memo.endsWith(":zerionproject:50"));
		assertEquals(BTC_LATE, toXrp.inboundAddress);
		SwapAsset xrp = SwapAsset.parse("XRP.XRP");
		SwapAddress.Checked xrpTarget = SwapAddress.check(SwapChain.XRP, XRP);
		assertTrue(ThorMemo.fits(ThorAsset.BTC, xrp, xrpTarget, named, names));
		ThorMemo ours = ThorMemo.build(ThorAsset.BTC, xrp, xrpTarget,
				ThorMemo.limitFor(toXrp.expectedOut, 100), named, names);
		assertEquals("=:XRP.XRP:" + XRP + ":585e8/1/0:zerionproject:50",
				ours.text);
		assertTrue(ours.text.length() <= ThorMemo.MAX_BITCOIN_BYTES);
		ThorMemoParser.requireCompatible(toXrp.memo, ours, xrp,
				toXrp.expectedOut, names);
		assertEquals(74, ThorMemo.build(ThorAsset.BTC, xrp, xrpTarget,
				ThorMemo.LONGEST_LIMIT, named, names).text.length());

		ThorQuote toToken = ThorQuote.parse(text("q_418_A.json"), false);
		assertTrue(toToken.memo.startsWith("=:BSC.USDT:" + BSC_ADDRESS + ":"));
		assertEquals(BigInteger.ZERO, toToken.feeAffiliate);
		SwapAsset token = SwapAsset.parse(ThorFake.BSC_USDT);
		SwapAddress.Checked tokenTarget = SwapAddress.check(SwapChain.BSC,
				BSC_ADDRESS);
		assertFalse(ThorMemo.fits(ThorAsset.BTC, token, tokenTarget, named,
				names));
		assertTrue(ThorMemo.fits(ThorAsset.BTC, token, tokenTarget, null,
				names));
		ThorMemo plain = ThorMemo.build(ThorAsset.BTC, token, tokenTarget,
				ThorMemo.limitFor(toToken.expectedOut, 100), null, names);
		assertNull(plain.affiliate);
		assertTrue(plain.assetField.startsWith("BSC.USDT-"));
		assertFalse(plain.assetField.equals(token.pool()));
		assertEquals(1, ThorMemoParser.suffixMatches(plain.assetField, names));
		ThorMemoParser.requireCompatible(toToken.memo, plain, token,
				toToken.expectedOut, names);

		ThorQuote toRune = ThorQuote.parse(text("q_412_A.json"), false);
		ThorMemoParser.Parsed rune = ThorMemoParser.parse(toRune.memo);
		assertEquals("r", rune.assetField);
		assertEquals(RUNE_ADDRESS, rune.destination);
		assertTrue(ThorMemoParser.nodeField(rune.assetField, SwapAsset.rune(),
				names));
		assertFalse(ThorMemo.fits(ThorAsset.BTC, SwapAsset.rune(),
				SwapAddress.check(SwapChain.THOR, RUNE_ADDRESS), named, names));
		assertTrue(ThorMemo.fits(ThorAsset.BTC, SwapAsset.rune(),
				SwapAddress.check(SwapChain.THOR, RUNE_ADDRESS), null, names));

		SwapAddress.Checked longTarget = SwapAddress.check(SwapChain.LTC,
				LTC_LONG);
		SwapAsset ltc = SwapAsset.parse("LTC.LTC");
		assertFalse(ThorMemo.fits(ThorAsset.BTC, ltc, longTarget, null, names));
		reason(SwapException.Reason.MEMO_TOO_LONG, () -> ThorMemo.requireRoom(
				ThorAsset.BTC, ltc, longTarget, null, names));
		reason(SwapException.Reason.MEMO_TOO_LONG, () -> ThorMemo.build(
				ThorAsset.BTC, ltc, longTarget, new BigInteger("110340000"),
				null, names));
		assertEquals(85, ("=:LTC.LTC:" + LTC_LONG + ":11034e4/1/0").length());
	}

	@Test
	public void tokenDestinationsFromBitcoinFillTheMemoExactlyAndStayUnique()
			throws Exception {
		Saved saved = new Saved();
		ThorPools pools = late(saved, ThorFake.A).pools;
		assertNotNull(pools);
		List<String> names = pools.names();
		int tokens = 0;
		for (ThorPools.Pool p : pools.all()) {
			SwapAsset asset = SwapAsset.parse(p.asset);
			if (asset == null || !asset.isToken() || !asset.supported()) {
				continue;
			}
			SwapChain chain = asset.chainInfo();
			assertNotNull(p.asset, chain);
			SwapAddress.Checked target = SwapAddress.check(chain,
					SwapAddressKit.sample(chain));
			ThorMemo memo = ThorMemo.build(ThorAsset.BTC, asset, target,
					ThorMemo.LONGEST_LIMIT, null, names);
			assertEquals(p.asset, ThorMemo.MAX_BITCOIN_BYTES,
					memo.text.length());
			assertFalse(p.asset, memo.assetField.equals(asset.pool()));
			assertEquals(p.asset, 1, ThorMemoParser.suffixMatches(
					memo.assetField, names));
			assertTrue(p.asset, ThorMemoParser.nodeField(memo.assetField,
					asset, names));
			assertTrue(p.asset, ThorMemoParser.ownField(memo.assetField,
					asset));
			for (ThorPools.Pool other : pools.all()) {
				SwapAsset o = SwapAsset.parse(other.asset);
				if (o == null || o.pool().equals(asset.pool())) continue;
				assertFalse(p.asset + " " + other.asset,
						ThorMemoParser.nodeField(memo.assetField, o, names));
			}
			assertFalse(p.asset, ThorMemo.fits(ThorAsset.BTC, asset, target,
					ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
							ThorAsset.BTC, true), names));
			tokens++;
		}
		assertTrue(tokens >= 10);
	}

	@Test
	public void thePinnedShortCodesAreTheOnesTheNodesList() throws Exception {
		int checked = 0;
		Set<String> codes = new HashSet<>();
		for (Object o : ThorJson.arr(ThorJson.root(text("r3_A_pools.json")))) {
			Map<String, Object> pool = ThorJson.obj(o);
			String code = ThorJson.optStr(pool, "short_code");
			if (code == null || code.isEmpty()) continue;
			assertTrue(code, codes.add(code));
			SwapAsset asset = SwapAsset.parse(ThorJson.str(pool, "asset"));
			assertNotNull(asset);
			assertEquals(asset.pool(), code.toUpperCase(Locale.ROOT),
					asset.nodeCode());
			assertTrue(asset.pool(), ThorMemoParser.nodeField(code, asset,
					null));
			for (Object other : ThorJson.arr(ThorJson.root(
					text("r3_A_pools.json")))) {
				SwapAsset o2 = SwapAsset.parse(ThorJson.str(
						ThorJson.obj(other), "asset"));
				if (o2 == null || o2.equals(asset)) continue;
				assertFalse(code + " " + o2.pool(),
						ThorMemoParser.nodeField(code, o2, null));
			}
			checked++;
		}
		assertEquals(13, checked);
		assertEquals(set("a", "b", "c", "d", "e", "f", "g", "l", "o", "s", "tr",
				"x", "z"), codes);
		assertEquals("R", SwapAsset.rune().nodeCode());
	}

	@Test
	public void aSavedRefusalIsARefusalAndAQuoteWithoutATimeStillParses()
			throws Exception {
		String halted = text("q_001_A.json");
		String tooLong = text("q_408_A.json");
		for (String body : new String[] {halted, tooLong}) {
			assertTrue(ThorClient.refusal(new ThorClient.Answer(400, body)));
			assertTrue(ThorClient.refusal(new ThorClient.Answer(500, body)));
			assertTrue(ThorClient.refusal(new ThorClient.Answer(404, body)));
			assertFalse(ThorClient.refusal(new ThorClient.Answer(200, body)));
			assertFalse(ThorClient.refusal(new ThorClient.Answer(399, body)));
			assertFalse(ThorClient.refusal(new ThorClient.Answer(600, body)));
			reason(SwapException.Reason.MALFORMED,
					() -> ThorQuote.parse(body, false));
		}
		assertFalse(ThorClient.refusal(new ThorClient.Answer(400, "")));
		assertFalse(ThorClient.refusal(new ThorClient.Answer(502,
				"<html>Bad Gateway</html>")));
		assertFalse(ThorClient.refusal(new ThorClient.Answer(400, "[]")));
		assertFalse(ThorClient.refusal(new ThorClient.Answer(400,
				"{\"message\":\"x\"}")));
		assertFalse(ThorClient.refusal(new ThorClient.Answer(400,
				"{\"code\":\"3\",\"message\":\"x\"}")));
		assertFalse(ThorClient.refusal(new ThorClient.Answer(400,
				"{\"code\":3,\"message\":4}")));
		assertFalse(ThorClient.refusal(new ThorClient.Answer(400,
				"{\"code\":3,\"message\":\"x\"")));
		assertTrue(ThorClient.refusal(new ThorClient.Answer(400,
				"{\"code\":3,\"message\":\"x\"}")));
		StringBuilder big = new StringBuilder("{\"code\":3,\"message\":\"");
		while (big.length() <= ThorClient.MAX_REFUSAL_TEXT) big.append('x');
		assertFalse(ThorClient.refusal(new ThorClient.Answer(400,
				big.append("\"}").toString())));

		String untimed = text("q_051_A.json");
		assertFalse(ThorJson.has(ThorJson.obj(ThorJson.root(untimed)),
				"total_swap_seconds"));
		ThorQuote q = ThorQuote.parse(untimed, true);
		assertEquals(0L, q.totalSwapSeconds);
		assertTrue(q.expectedOut.signum() > 0);
		assertTrue(ThorQuote.parse(text("q_302_A.json"), true)
				.totalSwapSeconds > 0);
	}
}
