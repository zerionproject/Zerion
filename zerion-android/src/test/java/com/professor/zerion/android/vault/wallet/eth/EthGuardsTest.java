package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthGuardsTest {

	@Test
	public void routerConstantsArePinned() {
		assertEquals("0xD37BbE5744D730a1d98d8DC97c42F0Ca46aD7146",
				EthAddressGuard.ROUTER_V4_1);
		assertEquals("0x00dc6100103BC402d490aEE3F9a5560cBd91f1d4",
				EthAddressGuard.ROUTER_V6_1);
		assertEquals(2, EthAddressGuard.routers().size());
		assertEquals(java.util.Collections.singletonList(EthAddress.parse(
				EthAddressGuard.ROUTER_V4_1)), EthAddressGuard.depositRouters());
	}

	@Test
	public void contractDestinationNeedsASecondConfirmation() {
		FakeChainSource s = new FakeChainSource();
		EthAddressGuard.Result in = EthAddressGuard.checkInput(
				DEST.toChecksumString(), OWN, false, false);
		assertTrue(in.ok());
		assertTrue(EthAddressGuard.checkCode(in, s, false).ok());
		s.codes.put(DEST, new byte[] {1});
		EthAddressGuard.Result asked = EthAddressGuard.checkCode(in, s, false);
		assertEquals(EthAddressGuard.Verdict.CONFIRM_CONTRACT, asked.verdict);
		EthAddressGuard.Result confirmed = EthAddressGuard.checkCode(in, s,
				true);
		assertTrue(confirmed.ok());
		assertTrue(confirmed.contract);
		s.failing.add("code");
		assertEquals(EthAddressGuard.Verdict.UNAVAILABLE,
				EthAddressGuard.checkCode(in, s, true).verdict);
		assertEquals(EthAddressGuard.Verdict.OK, EthAddressGuard.checkInput(
				OWN.toChecksumString(), OWN, true, false).verdict);
	}

	@Test
	public void reviewShowsGroupsOfFourInChecksumForm() {
		assertEquals(Arrays.asList("5aAe", "b605", "3F3E", "94C9", "b9A0",
				"9f33", "6694", "35E7", "Ef1B", "eAed"),
				EthAddressGuard.reviewGroups(DEST));
		assertEquals("5aAeb6", EthAddressGuard.head(DEST));
		assertEquals("1BeAed", EthAddressGuard.tail(DEST));
	}

	@Test
	public void lookalikeNeedsTheLastEightRetyped() {
		EthAddress known = EthAddress.parse(
				"0x5aaeffffffffffffffffffffffffffffffffeaed");
		assertEquals(known, EthPoisonGuard.lookalike(DEST,
				Arrays.asList(OTHER, known)));
		assertNull(EthPoisonGuard.lookalike(DEST,
				Collections.singletonList(DEST)));
		assertNull(EthPoisonGuard.lookalike(DEST,
				Collections.singletonList(OTHER)));
		EthAddress prefixOnly = EthAddress.parse(
				"0x5aaeffffffffffffffffffffffffffffffff0000");
		assertNull(EthPoisonGuard.lookalike(DEST,
				Collections.singletonList(prefixOnly)));
		assertFalse(EthPoisonGuard.passes(DEST,
				Collections.singletonList(known), null));
		assertFalse(EthPoisonGuard.passes(DEST,
				Collections.singletonList(known), "ef1beaee"));
		assertTrue(EthPoisonGuard.passes(DEST,
				Collections.singletonList(known), "EF1BEAED"));
		assertTrue(EthPoisonGuard.passes(DEST,
				Collections.singletonList(OTHER), null));
	}

	@Test
	public void clipboardChangeAndHiddenRows() {
		String a = DEST.toChecksumString();
		assertFalse(EthPoisonGuard.clipboardChanged(a, a + " "));
		assertTrue(EthPoisonGuard.clipboardChanged(a, OTHER.toChecksumString()));
		assertTrue(EthPoisonGuard.clipboardChanged(a, null));
		assertEquals(EthPoisonGuard.Row.HIDDEN, EthPoisonGuard.rowFor(true,
				EthTokens.USDT, BigInteger.ZERO));
		assertEquals(EthPoisonGuard.Row.HIDDEN, EthPoisonGuard.rowFor(false,
				EthTokens.DAI, BigInteger.ZERO));
		assertEquals(EthPoisonGuard.Row.SMALL_INCOMING, EthPoisonGuard.rowFor(
				true, EthTokens.USDT, BigInteger.valueOf(99_999)));
		assertEquals(EthPoisonGuard.Row.SHOWN, EthPoisonGuard.rowFor(true,
				EthTokens.USDT, BigInteger.valueOf(100_000)));
		assertEquals(EthPoisonGuard.Row.SHOWN, EthPoisonGuard.rowFor(true,
				null, BigInteger.ONE));
	}

	@Test
	public void usdtGuardFailsClosedWhenUnreadable() {
		FakeChainSource s = new FakeChainSource();
		s.tokensOk();
		assertEquals(EthTokenGuard.Verdict.OK,
				EthTokenGuard.check(s, EthTokens.USDT, OWN, DEST));
		s.answer(EthTokens.USDT.contract, Erc20Calls.paused(),
				FakeChainSource.word(2));
		assertEquals(EthTokenGuard.Verdict.UNAVAILABLE,
				EthTokenGuard.check(s, EthTokens.USDT, OWN, DEST));
		s.usdt(false, false, 0, 0, false);
		s.failing.add("call");
		assertEquals(EthTokenGuard.Verdict.UNAVAILABLE,
				EthTokenGuard.check(s, EthTokens.USDT, OWN, DEST));
		assertTrue(EthTokenGuard.approvalSteps(EthTokens.USDT, BigInteger.TEN,
				BigInteger.TEN).isEmpty());
		assertEquals(Collections.singletonList(BigInteger.TEN),
				EthTokenGuard.approvalSteps(EthTokens.USDT, BigInteger.ZERO,
						BigInteger.TEN));
	}
}
