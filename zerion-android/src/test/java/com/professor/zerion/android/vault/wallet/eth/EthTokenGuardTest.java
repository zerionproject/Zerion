package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthTokenGuardTest {

	private static final EthAddress USDC = EthTokens.USDC.contract;

	private static FakeChainSource source() {
		FakeChainSource s = new FakeChainSource();
		s.tokensOk();
		return s;
	}

	private static EthTokenGuard.Verdict usdc(FakeChainSource s) {
		return EthTokenGuard.check(s, EthTokens.USDC, OWN, DEST);
	}

	private static String asked(byte[] data) {
		return FakeChainSource.key(USDC, data);
	}

	@Test
	public void everyTokenAnIssuerControlsHasRulesAndNoOtherTokenHasAny() {
		assertEquals(EnumSet.allOf(EthTokenGuard.Rule.class),
				EthTokenGuard.rules(EthTokens.USDT));
		assertEquals(EnumSet.of(EthTokenGuard.Rule.NOT_PAUSED,
				EthTokenGuard.Rule.NOT_BLOCKED),
				EthTokenGuard.rules(EthTokens.USDC));
		assertTrue(EthTokenGuard.rules(EthTokens.DAI).isEmpty());
		for (EthTokens.Token t : EthTokens.all()) {
			assertEquals(t.symbol, t.issuerControls,
					!EthTokenGuard.rules(t).isEmpty());
		}
	}

	@Test
	public void aTokenTableThatDoesNotMatchTheRulesIsRefused() {
		Set<EthTokenGuard.Rule> none =
				EnumSet.noneOf(EthTokenGuard.Rule.class);
		Set<EthTokenGuard.Rule> some =
				EnumSet.of(EthTokenGuard.Rule.NOT_PAUSED);
		EthTokenGuard.requireRules(true, some);
		EthTokenGuard.requireRules(false, none);
		try {
			EthTokenGuard.requireRules(true, none);
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			EthTokenGuard.requireRules(false, some);
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	@Test
	public void theUsdcBlacklistQuestionIsPinnedAndIsNotTheUsdtOne() {
		byte[] hash = Keccak.hash("isBlacklisted(address)".getBytes(
				StandardCharsets.US_ASCII));
		assertEquals(Erc20Calls.IS_BLACKLISTED_LOWER_HEX,
				EthVectors.toHex(Arrays.copyOf(hash, 4)));
		assertEquals("fe575a87", Erc20Calls.IS_BLACKLISTED_LOWER_HEX);
		byte[] call = Erc20Calls.isBlacklisted(DEST);
		assertEquals(36, call.length);
		assertEquals("fe575a87", EthVectors.toHex(Arrays.copyOf(call, 4)));
		assertArrayEquals(Abi.addressWord(DEST),
				Arrays.copyOfRange(call, 4, 36));
		assertFalse(Arrays.equals(call, Erc20Calls.isBlackListed(DEST)));
	}

	@Test
	public void usdcPassesWhenItIsNotPausedAndNobodyIsBlacklisted() {
		FakeChainSource s = source();
		assertEquals(EthTokenGuard.Verdict.OK, usdc(s));
		assertEquals(Arrays.asList(asked(Erc20Calls.paused()),
				asked(Erc20Calls.isBlacklisted(OWN)),
				asked(Erc20Calls.isBlacklisted(DEST))), s.asked);
		s.asked.clear();
		assertEquals(EthTokenGuard.Verdict.OK,
				EthTokenGuard.check(s, EthTokens.USDC, OWN, null));
		assertEquals(Arrays.asList(asked(Erc20Calls.paused()),
				asked(Erc20Calls.isBlacklisted(OWN))), s.asked);
	}

	@Test
	public void aPausedUsdcIsRefused() {
		FakeChainSource s = source();
		s.usdc(true);
		assertEquals(EthTokenGuard.Verdict.PAUSED, usdc(s));
		assertEquals(EthWalletException.Reason.USDC_PAUSED,
				EthTokenGuard.reasonFor(EthTokens.USDC,
						EthTokenGuard.Verdict.PAUSED));
	}

	@Test
	public void usdcIsRefusedWhenTheOwnAddressIsBlacklisted() {
		FakeChainSource s = source();
		s.answer(USDC, Erc20Calls.isBlacklisted(OWN), FakeChainSource.word(1));
		assertEquals(EthTokenGuard.Verdict.FROZEN, usdc(s));
		assertEquals(EthTokenGuard.Verdict.FROZEN,
				EthTokenGuard.check(s, EthTokens.USDC, OWN, null));
		assertEquals(EthWalletException.Reason.USDC_FROZEN,
				EthTokenGuard.reasonFor(EthTokens.USDC,
						EthTokenGuard.Verdict.FROZEN));
	}

	@Test
	public void usdcIsRefusedWhenTheOtherPartyIsBlacklisted() {
		FakeChainSource s = source();
		s.answer(USDC, Erc20Calls.isBlacklisted(DEST),
				FakeChainSource.word(1));
		assertEquals(EthTokenGuard.Verdict.FROZEN, usdc(s));
		assertEquals(EthTokenGuard.Verdict.OK,
				EthTokenGuard.check(s, EthTokens.USDC, OWN, OTHER));
		assertEquals(EthTokenGuard.Verdict.OK,
				EthTokenGuard.check(s, EthTokens.USDC, OWN, null));
	}

	@Test
	public void noAnswerBlocksUsdc() {
		for (EthSourceException.Reason why : new EthSourceException.Reason[] {
				EthSourceException.Reason.UNREACHABLE,
				EthSourceException.Reason.DISAGREE,
				EthSourceException.Reason.MALFORMED}) {
			FakeChainSource s = source();
			s.failing.add("call");
			s.failure = why;
			assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, usdc(s));
		}
		assertEquals(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				EthTokenGuard.reasonFor(EthTokens.USDC,
						EthTokenGuard.Verdict.UNAVAILABLE));
	}

	@Test
	public void anAnswerThatIsNeitherYesNorNoBlocksUsdc() {
		List<byte[]> strange = Arrays.asList(FakeChainSource.word(2),
				new byte[0], new byte[31], new byte[64]);
		for (byte[] answer : strange) {
			FakeChainSource paused = source();
			paused.answer(USDC, Erc20Calls.paused(), answer);
			assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, usdc(paused));
			FakeChainSource own = source();
			own.answer(USDC, Erc20Calls.isBlacklisted(OWN), answer);
			assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, usdc(own));
			FakeChainSource other = source();
			other.answer(USDC, Erc20Calls.isBlacklisted(DEST), answer);
			assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, usdc(other));
		}
		FakeChainSource silent = new FakeChainSource();
		silent.token(EthTokens.USDC, 6, "USDC");
		assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, usdc(silent));
	}

	@Test
	public void usdcIsNeverAskedTheUsdtQuestions() {
		FakeChainSource s = source();
		s.answer(USDC, Erc20Calls.deprecated(), FakeChainSource.word(1));
		s.answer(USDC, Erc20Calls.basisPointsRate(), FakeChainSource.word(9));
		s.answer(USDC, Erc20Calls.isBlackListed(OWN), FakeChainSource.word(1));
		assertEquals(EthTokenGuard.Verdict.OK, usdc(s));
		for (String key : s.asked) {
			assertFalse(key.equals(asked(Erc20Calls.deprecated())));
			assertFalse(key.equals(asked(Erc20Calls.upgradedAddress())));
			assertFalse(key.equals(asked(Erc20Calls.basisPointsRate())));
			assertFalse(key.equals(asked(Erc20Calls.maximumFee())));
			assertFalse(key.equals(asked(Erc20Calls.isBlackListed(OWN))));
		}
	}

	@Test
	public void usdtKeepsItsQuestionsAndTheirOrder() {
		FakeChainSource s = source();
		EthAddress usdt = EthTokens.USDT.contract;
		assertEquals(EthTokenGuard.Verdict.OK,
				EthTokenGuard.check(s, EthTokens.USDT, OWN, DEST));
		assertEquals(Arrays.asList(
				FakeChainSource.key(usdt, Erc20Calls.deprecated()),
				FakeChainSource.key(usdt, Erc20Calls.upgradedAddress()),
				FakeChainSource.key(usdt, Erc20Calls.basisPointsRate()),
				FakeChainSource.key(usdt, Erc20Calls.maximumFee()),
				FakeChainSource.key(usdt, Erc20Calls.paused()),
				FakeChainSource.key(usdt, Erc20Calls.isBlackListed(OWN)),
				FakeChainSource.key(usdt, Erc20Calls.isBlackListed(DEST))),
				s.asked);
		s.usdt(false, false, 0, 0, true);
		assertEquals(EthTokenGuard.Verdict.PAUSED,
				EthTokenGuard.check(s, EthTokens.USDT, OWN, DEST));
		assertEquals(EthWalletException.Reason.USDT_PAUSED,
				EthTokenGuard.reasonFor(EthTokens.USDT,
						EthTokenGuard.Verdict.PAUSED));
		assertEquals(EthWalletException.Reason.USDT_FROZEN,
				EthTokenGuard.reasonFor(EthTokens.USDT,
						EthTokenGuard.Verdict.FROZEN));
	}

	@Test
	public void daiIsAskedNothing() {
		FakeChainSource s = source();
		s.failing.add("*");
		assertEquals(EthTokenGuard.Verdict.OK,
				EthTokenGuard.check(s, EthTokens.DAI, OWN, DEST));
		assertTrue(s.asked.isEmpty());
		assertEquals(0, s.callCount);
	}

	@Test
	public void usdcNeedsNoResetBeforeANewApproval() {
		BigInteger amount = BigInteger.valueOf(25_000_000);
		assertEquals(Collections.singletonList(amount),
				EthTokenGuard.approvalSteps(EthTokens.USDC, BigInteger.ONE,
						amount));
		assertEquals(Collections.singletonList(amount),
				EthTokenGuard.approvalSteps(EthTokens.USDC, BigInteger.ZERO,
						amount));
		assertTrue(EthTokenGuard.approvalSteps(EthTokens.USDC, amount, amount)
				.isEmpty());
		assertEquals(Arrays.asList(BigInteger.ZERO, amount),
				EthTokenGuard.approvalSteps(EthTokens.USDT, BigInteger.ONE,
						amount));
	}

	private static EthNetFake.Node node(boolean paused, boolean ownListed,
			boolean otherListed) {
		EthNetFake.Node n = new EthNetFake.Node();
		n.code = "0x6060";
		n.answer(USDC, Erc20Calls.paused(),
				FakeChainSource.word(paused ? 1 : 0));
		n.answer(USDC, Erc20Calls.isBlacklisted(OWN),
				FakeChainSource.word(ownListed ? 1 : 0));
		n.answer(USDC, Erc20Calls.isBlacklisted(DEST),
				FakeChainSource.word(otherListed ? 1 : 0));
		return n;
	}

	private static EthTokenGuard.Verdict throughBothSources(
			EthNetFake.Node a, EthNetFake.Node b) {
		EthEndpointConfig cfg = EthEndpointConfig.defaults();
		EthEndpointConfig.Health health = new EthEndpointConfig.Health();
		EthNetFake net = new EthNetFake().on(cfg.readAEndpoint().url, a)
				.on(cfg.readBEndpoint().url, b);
		EthNetworkSource source = new EthNetworkSource("wallet-guard-0001",
				() -> cfg, () -> health, net,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory(), EthTogether.threads());
		return EthTokenGuard.check(source, EthTokens.USDC, OWN, DEST);
	}

	@Test
	public void bothSourcesMustSayTheSameAboutUsdc() {
		assertEquals(EthTokenGuard.Verdict.OK, throughBothSources(
				node(false, false, false), node(false, false, false)));
		assertEquals(EthTokenGuard.Verdict.PAUSED, throughBothSources(
				node(true, false, false), node(true, false, false)));
		assertEquals(EthTokenGuard.Verdict.FROZEN, throughBothSources(
				node(false, true, false), node(false, true, false)));
		assertEquals(EthTokenGuard.Verdict.FROZEN, throughBothSources(
				node(false, false, true), node(false, false, true)));
		assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, throughBothSources(
				node(false, false, false), node(true, false, false)));
		assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, throughBothSources(
				node(true, false, false), node(false, false, false)));
		assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, throughBothSources(
				node(false, false, false), node(false, true, false)));
		assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, throughBothSources(
				node(false, false, true), node(false, false, false)));
		EthNetFake.Node down = node(false, false, false);
		down.down = true;
		assertEquals(EthTokenGuard.Verdict.UNAVAILABLE, throughBothSources(
				node(false, false, false), down));
	}
}
