package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthWallet;

import org.junit.Before;
import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorPreviewTest {

	private static final BigInteger TENTH = new BigInteger("100000000000000000");

	private ThorSwapTestKit kit;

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

	@Before
	public void setUp() throws Exception {
		kit = new ThorSwapTestKit();
	}

	private ThorSwapService.PreviewRequest ethTo(ThorAsset to) {
		return new ThorSwapService.PreviewRequest(kit.rig.walletId(),
				ThorAsset.ETH, TENTH, SwapAsset.of(to));
	}

	private List<String> quotes() {
		List<String> out = new ArrayList<>();
		for (String url : kit.asked()) {
			if (url.contains("/quote/swap?")) out.add(url);
		}
		return out;
	}

	@Test
	public void bothSourcesAreAskedWithoutAnAddress() throws Exception {
		ThorSwapService.Preview p = kit.service.preview(ethTo(ThorAsset.USDT));
		assertEquals(new BigInteger("29800000000"), p.expectedOut1e8);
		assertEquals(new BigInteger("298000000"), p.expectedOut());
		assertEquals(BigInteger.valueOf(230_000_000L), p.feeTotal1e8);
		assertEquals(24L, p.totalSwapSeconds);
		assertEquals(BigInteger.valueOf(10_000_000L), p.amount1e8);
		assertEquals(TENTH, p.amountNative);
		assertFalse(p.belowMinimum());
		List<String> asked = kit.asked();
		assertEquals(2, asked.size());
		assertEquals(2, quotes().size());
		assertTrue(asked.get(0).startsWith(ThorFake.A));
		assertTrue(asked.get(1).startsWith(ThorFake.B));
		for (String url : asked) {
			assertFalse(url, url.contains("destination"));
			assertFalse(url, url.contains("tolerance"));
			assertFalse(url, url.contains(kit.rig.walletId()));
			assertTrue(url, url.contains("from_asset=ETH.ETH&"));
			assertTrue(url, url.contains("&amount=10000000&"));
			assertTrue(url, url.contains("&affiliate="
					+ ThorAffiliate.THOR_ADDRESS + "&affiliate_bps=50"));
		}
	}

	@Test
	public void aPreviewUsesTheCircuitsOfTheAssetList() throws Exception {
		kit.service.preview(ethTo(ThorAsset.USDT));
		List<String> tags = kit.tags();
		assertEquals(2, tags.size());
		assertNotEquals(tags.get(0), tags.get(1));
		int before = kit.asked().size();
		kit.service.destinations(kit.rig.walletId());
		List<String> urls = kit.asked();
		List<String> all = kit.tags();
		Set<String> fromA = new HashSet<>();
		Set<String> fromB = new HashSet<>();
		for (int i = before; i < urls.size(); i++) {
			(urls.get(i).startsWith(ThorFake.A) ? fromA : fromB).add(all.get(i));
		}
		assertTrue(fromA.contains(tags.get(0)));
		assertTrue(fromB.contains(tags.get(1)));
	}

	private static String small(String number) {
		return "{\"code\":3,\"message\":\"amount less than min swap amount "
				+ "(recommended_min_amount_in: " + number
				+ "): invalid request\",\"details\":[]}";
	}

	@Test
	public void anAmountUnderTheMinimumIsToldWithTheHigherMinimum()
			throws Exception {
		kit.refuseWith(small("183571000"), small("183601000"));
		ThorSwapService.Preview p = kit.service.preview(ethTo(ThorAsset.USDT));
		assertTrue(p.tooSmall);
		assertTrue(p.belowMinimum());
		assertTrue(p.minimumKnown());
		assertEquals(new BigInteger("183601000"), p.recommendedMin1e8);
		assertEquals(BigInteger.ZERO, p.expectedOut1e8);
		assertEquals(TENTH, p.amountNative);
		assertEquals(2, quotes().size());
		kit.refuseWith(small("183601000"), small("183571000"));
		assertEquals(new BigInteger("183601000"), kit.service.preview(
				ethTo(ThorAsset.USDT)).recommendedMin1e8);
	}

	@Test
	public void aMinimumThatCannotBeReadFromBothSourcesIsNotShown()
			throws Exception {
		String[] unread = {small(""), small("18357x"), small("-5"),
				small("1.5"), small("1234567890123456789012345"),
				small("0"), small("9999999"), small("10000000"),
				"{\"code\":3,\"message\":\"amount less than min swap amount: "
						+ "invalid request\",\"details\":[]}",
				"{\"code\":3,\"message\":\"amount less than min swap amount "
						+ "(recommended_min_amount_in: 183571000) "
						+ "(recommended_min_amount_in: 283571000)\"}"};
		for (String body : unread) {
			kit.refuseWith(small("183571000"), body);
			ThorSwapService.Preview p =
					kit.service.preview(ethTo(ThorAsset.USDT));
			assertTrue(body, p.tooSmall);
			assertTrue(body, p.belowMinimum());
			assertFalse(body, p.minimumKnown());
			assertEquals(body, BigInteger.ZERO, p.recommendedMin1e8);
			kit.refuseWith(body, small("183571000"));
			assertFalse(body, kit.service.preview(ethTo(ThorAsset.USDT))
					.minimumKnown());
		}
		kit.refuseWith(small("123456789012345678901234"),
				small("123456789012345678901234"));
		assertEquals(new BigInteger("123456789012345678901234"),
				kit.service.preview(ethTo(ThorAsset.USDT)).recommendedMin1e8);
	}

	@Test
	public void onlyBothSourcesTogetherSayThatAnAmountIsTooSmall()
			throws Exception {
		kit.refuseWith(small("183571000"), null);
		reason(SwapException.Reason.PRICES_DISAGREE,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
		kit.refuseWith(null, small("183571000"));
		reason(SwapException.Reason.PRICES_DISAGREE,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
		kit.refuseWith(small("183571000"), ThorFake.REFUSAL);
		reason(SwapException.Reason.REFUSED,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
		String otherCode = small("183571000").replace("\"code\":3",
				"\"code\":5");
		kit.refuseWith(otherCode, otherCode);
		reason(SwapException.Reason.REFUSED,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
		String otherText = "{\"code\":3,\"message\":\"swap halted\"}";
		kit.refuseWith(otherText, otherText);
		reason(SwapException.Reason.REFUSED,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
		kit.refuseWith(null, null);
		assertFalse(kit.service.preview(ethTo(ThorAsset.USDT)).tooSmall);
	}

	@Test
	public void aReviewStillTreatsTheSameRefusalAsARefusal() throws Exception {
		kit.refuseWith(small("183571000"), small("183601000"));
		reason(SwapException.Reason.REFUSED,
				() -> kit.service.quote(kit.ethToUsdt()));
	}

	@Test
	public void theLowerOfTwoAnswersIsShown() throws Exception {
		kit.expected("29810000000", "29800000000");
		assertEquals(new BigInteger("29800000000"),
				kit.service.preview(ethTo(ThorAsset.USDT)).expectedOut1e8);
		kit.expected("29800000000", "29810000000");
		assertEquals(new BigInteger("29800000000"),
				kit.service.preview(ethTo(ThorAsset.USDT)).expectedOut1e8);
	}

	@Test
	public void answersThatDisagreeGiveNoPreview() throws Exception {
		kit.expected("29800000000", "31000000000");
		reason(SwapException.Reason.PRICES_DISAGREE,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
	}

	@Test
	public void aRefusalOrASilentSourceGivesNoPreview() throws Exception {
		kit.oneSourceDown();
		reason(SwapException.Reason.UNREACHABLE,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
		kit.refuseQuotes();
		reason(SwapException.Reason.REFUSED,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
		kit.unreachable();
		reason(SwapException.Reason.UNREACHABLE,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
	}

	@Test
	public void aPairOrAmountThatCannotBeSwappedIsNotAsked() throws Exception {
		reason(SwapException.Reason.UNSUPPORTED_PAIR,
				() -> kit.service.preview(ethTo(ThorAsset.ETH)));
		reason(SwapException.Reason.INVALID_AMOUNT,
				() -> kit.service.preview(new ThorSwapService.PreviewRequest(
						kit.rig.walletId(), ThorAsset.ETH, BigInteger.ZERO,
						SwapAsset.of(ThorAsset.USDT))));
		reason(SwapException.Reason.INVALID_AMOUNT,
				() -> kit.service.preview(new ThorSwapService.PreviewRequest(
						kit.rig.walletId(), ThorAsset.ETH, BigInteger.ONE,
						SwapAsset.of(ThorAsset.USDT))));
		assertEquals(0, kit.requests());
	}

	@Test
	public void anAmountUnderTheMinimumIsMarked() throws Exception {
		ThorSwapService.Preview p = kit.service.preview(
				new ThorSwapService.PreviewRequest(kit.rig.walletId(),
						ThorAsset.ETH, new BigInteger("1000000000000000"),
						SwapAsset.of(ThorAsset.USDT)));
		assertEquals(BigInteger.valueOf(100_000L), p.amount1e8);
		assertEquals(BigInteger.valueOf(1_000_000L), p.recommendedMin1e8);
		assertTrue(p.belowMinimum());
	}

	private ThorSwapService.PreviewRequest fromBitcoin() {
		return new ThorSwapService.PreviewRequest(kit.rig.walletId(),
				ThorAsset.BTC, BigInteger.valueOf(1_000_000L),
				SwapAsset.of(ThorAsset.ETH));
	}

	@Test
	public void aSwapFromBitcoinIsPreviewedWithTheFeeItNormallyCarries()
			throws Exception {
		ThorSwapService.Preview p = kit.service.preview(fromBitcoin());
		assertEquals(BigInteger.valueOf(230_000_000L), p.feeTotal1e8);
		assertEquals(2, quotes().size());
		for (String url : quotes()) {
			assertTrue(url, url.contains("&affiliate=" + ThorAffiliate.NAME
					+ "&affiliate_bps=50"));
			assertFalse(url, url.contains(ThorAffiliate.THOR_ADDRESS));
			assertFalse(url, url.contains("destination"));
			assertFalse(url, url.contains("thorname"));
		}
		assertEquals(2, kit.asked().size());
	}

	@Test
	public void aRefusedNameIsAskedAgainWithoutAFeeFromBothSources()
			throws Exception {
		for (boolean[] refusing : new boolean[][] {{true, true},
				{true, false}, {false, true}}) {
			int before = quotes().size();
			kit.refuseNamedQuotes(refusing[0], refusing[1]);
			ThorSwapService.Preview p = kit.service.preview(fromBitcoin());
			assertEquals(BigInteger.valueOf(80_000_000L), p.feeTotal1e8);
			List<String> asked = quotes().subList(before, quotes().size());
			List<String> plain = new ArrayList<>();
			for (String url : asked) {
				if (!url.contains("affiliate")) plain.add(url);
			}
			assertEquals(2, plain.size());
			assertTrue(plain.get(0).startsWith(ThorFake.A));
			assertTrue(plain.get(1).startsWith(ThorFake.B));
			assertEquals(refusing[0] ? 3 : 4, asked.size());
		}
		kit.refuseNamedQuotes(false, false);
		kit.refuseQuotes();
		int before = quotes().size();
		reason(SwapException.Reason.REFUSED,
				() -> kit.service.preview(fromBitcoin()));
		assertEquals(before + 2, quotes().size());
		before = quotes().size();
		reason(SwapException.Reason.REFUSED,
				() -> kit.service.preview(ethTo(ThorAsset.USDT)));
		assertEquals(before + 1, quotes().size());
	}

	@Test
	public void aPreviewLeavesTheReviewedSwapAlone() throws Exception {
		ThorSwapService.Review r = kit.service.quote(kit.ethToUsdt());
		kit.service.preview(ethTo(ThorAsset.DAI));
		kit.moveOn();
		ThorSwapService.Sent sent = kit.service.confirm(r,
				ThorSwapTestKit.CREDENTIAL.clone(), null);
		EthWallet.SendResult result = sent.result;
		assertTrue(result.anySent());
		assertEquals(1, kit.rig.broadcasts());
		assertEquals(1, kit.service.records(kit.rig.walletId()).size());
	}

	@Test
	public void aLockedVaultGivesNoPreview() throws Exception {
		kit.rig.lock();
		try {
			kit.service.preview(ethTo(ThorAsset.USDT));
			fail("expected a refusal");
		} catch (Exception refused) {
			assertEquals(0, kit.requests());
		}
	}

	@Test
	public void anAnswerNeedsOnlyTheExpectedAmount() throws Exception {
		ThorPreview p = ThorPreview.parse("{\"expected_amount_out\":\"5\"}");
		assertEquals(BigInteger.valueOf(5), p.expectedOut);
		assertEquals(BigInteger.ZERO, p.feeTotal);
		assertEquals(0L, p.totalSwapSeconds);
		assertEquals(BigInteger.ZERO, p.recommendedMin);
		ThorPreview full = ThorPreview.parse("{\"expected_amount_out\":\"700\","
				+ "\"fees\":{\"total\":\"9\"},\"total_swap_seconds\":600,"
				+ "\"recommended_min_amount_in\":\"40\"}");
		assertEquals(BigInteger.valueOf(700), full.expectedOut);
		assertEquals(BigInteger.valueOf(9), full.feeTotal);
		assertEquals(600L, full.totalSwapSeconds);
		assertEquals(BigInteger.valueOf(40), full.recommendedMin);
	}

	@Test
	public void anAnswerWithoutAUsableAmountIsRefused() throws Exception {
		for (String bad : new String[] {"{}", "{\"expected_amount_out\":\"0\"}",
				"{\"expected_amount_out\":\"-4\"}", "[]", "", "not json",
				"{\"expected_amount_out\":\"5\",\"total_swap_seconds\":"
						+ (ThorPreview.MAX_SECONDS + 1) + "}"}) {
			try {
				ThorPreview.parse(bad);
				fail(bad);
			} catch (SwapException expected) {
				assertNotEquals(SwapException.Reason.PRICES_DISAGREE,
						expected.reason());
			}
		}
	}

	@Test
	public void twoAnswersAgreeUpToTheSameBoundAsAReview() throws Exception {
		assertEquals(150, ThorCrossCheck.AGREEMENT_BPS);
		ThorPreview low = new ThorPreview(BigInteger.valueOf(10_000),
				BigInteger.valueOf(7), 30L, BigInteger.valueOf(3));
		ThorPreview high = new ThorPreview(BigInteger.valueOf(10_150),
				BigInteger.valueOf(9), 90L, BigInteger.valueOf(5));
		for (ThorPreview both : new ThorPreview[] {
				ThorPreview.agreed(low, high), ThorPreview.agreed(high, low)}) {
			assertEquals(BigInteger.valueOf(10_000), both.expectedOut);
			assertEquals(BigInteger.valueOf(7), both.feeTotal);
			assertEquals(90L, both.totalSwapSeconds);
			assertEquals(BigInteger.valueOf(5), both.recommendedMin);
		}
		ThorPreview far = new ThorPreview(BigInteger.valueOf(10_153),
				BigInteger.ZERO, 0L, BigInteger.ZERO);
		reason(SwapException.Reason.PRICES_DISAGREE,
				() -> ThorPreview.agreed(low, far));
		reason(SwapException.Reason.PRICES_DISAGREE,
				() -> ThorPreview.agreed(far, low));
	}
}
