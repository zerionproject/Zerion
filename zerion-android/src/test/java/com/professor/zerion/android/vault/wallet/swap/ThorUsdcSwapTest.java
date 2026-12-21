package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.Erc20Calls;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorUsdcSwapTest {

	private static final String TARGET = ThorSwapTestKit.TARGET;
	private static final String POOL =
			"ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48";
	private static final BigInteger FORTY = BigInteger.valueOf(40_000_000L);
	private static final BigInteger TENTH =
			new BigInteger("100000000000000000");
	private static final String ETH_DEST =
			"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
	private static final String ETH_DEST_LOWER =
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed";
	private static final String AFF =
			":thor1d20kzrq530qd087ed9wugermq4y807sjd9y7qs:50";
	private static final List<String> POOLS = Arrays.asList(
			ThorAsset.BTC.pool(), ThorAsset.ETH.pool(), ThorAsset.DAI.pool(),
			ThorAsset.USDT.pool(), ThorAsset.USDC.pool());

	private interface Call {
		void run() throws Exception;
	}

	private static void refused(EthWalletException.Reason reason, Call c)
			throws Exception {
		try {
			c.run();
			fail("expected " + reason);
		} catch (EthWalletException e) {
			assertEquals(reason, e.reason());
		}
	}

	private static ThorSwapTestKit funded(BigInteger allowance)
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit().usdc();
		kit.rig.tokenBalance(EthTokens.USDC, FORTY);
		kit.rig.allowance(EthTokens.USDC, allowance);
		return kit;
	}

	private static ThorSwapService.Request usdcToEth(ThorSwapTestKit kit)
			throws Exception {
		return new ThorSwapService.Request(kit.rig.walletId(), ThorAsset.USDC,
				FORTY, TARGET, ThorAsset.ETH, 100).withChecked(
				kit.checked(TARGET));
	}

	@Test
	public void thePoolNameComesFromThePinnedContract() {
		assertEquals(POOL, ThorAsset.USDC.pool());
		assertEquals("ETH.USDC-0X" + EthTokens.USDC_CONTRACT.substring(2)
				.toUpperCase(Locale.ROOT), ThorAsset.USDC.pool());
		assertSame(EthTokens.USDC, ThorAsset.USDC.token());
		assertEquals(EthTokens.USDC.contract, ThorAsset.USDC.contract);
		assertEquals(6, ThorAsset.USDC.decimals);
		assertEquals("ETH", ThorAsset.USDC.chain);
		assertEquals("USDC", ThorAsset.USDC.symbol);
		assertSame(WalletBalanceCache.Asset.USDC, ThorAsset.USDC.ethAsset);
		assertTrue(ThorAsset.USDC.onEthereum());
		assertTrue(ThorAsset.USDC.isToken());
		assertSame(ThorAsset.USDC, ThorAsset.forPool(POOL));
		assertSame(ThorAsset.USDC, ThorAsset.forPool(
				POOL.toLowerCase(Locale.ROOT)));
		assertSame(ThorAsset.USDC,
				ThorAsset.forEthAsset(WalletBalanceCache.Asset.USDC));
		assertSame(ThorAsset.USDC, SwapAsset.parse(POOL).own);
		assertEquals(SwapAsset.of(ThorAsset.USDC), SwapAsset.parse(POOL));
		assertEquals(6, SwapAsset.parse(POOL).decimals);
		assertTrue(SwapAsset.parse(POOL).supported());
		assertEquals(Arrays.asList(ThorAsset.BTC, ThorAsset.ETH, ThorAsset.DAI,
				ThorAsset.USDT, ThorAsset.USDC),
				Arrays.asList(ThorAsset.values()));
		int tokens = 0;
		for (ThorAsset a : ThorAsset.values()) {
			if (!a.isToken()) {
				assertNull(a.name(), a.token());
				continue;
			}
			tokens++;
			EthTokens.Token t = a.token();
			assertNotNull(a.name(), t);
			assertTrue(a.name(), t.enabled);
			assertEquals(a.name(), t.contract, a.contract);
			assertEquals(a.name(), t.decimals, a.decimals);
			assertEquals(a.name(), t.symbol, a.symbol);
			assertSame(a.name(), t.asset, a.ethAsset);
			assertEquals(a.name(), "ETH", a.chain);
			assertSame(a.name(), a, ThorAsset.forPool(a.pool()));
		}
		assertEquals(EthTokens.enabled().size(), tokens);
		assertEquals("ETH.USDT-0XDAC17F958D2EE523A2206206994597C13D831EC7",
				ThorAsset.USDT.pool());
		assertEquals("ETH.DAI-0X6B175474E89094C44DA98B954EEDEAC495271D0F",
				ThorAsset.DAI.pool());
	}

	@Test
	public void usdcAmountsConvertAtTheEdges() {
		ThorAsset u = ThorAsset.USDC;
		assertEquals(BigInteger.ZERO, u.to1e8(BigInteger.ZERO));
		assertEquals(BigInteger.valueOf(100), u.to1e8(BigInteger.ONE));
		assertEquals(BigInteger.valueOf(4_000_000_000L), u.to1e8(FORTY));
		assertEquals(BigInteger.ZERO, u.fromThorFloor(BigInteger.valueOf(99)));
		assertEquals(BigInteger.ONE, u.fromThorFloor(BigInteger.valueOf(100)));
		assertEquals(BigInteger.ONE, u.fromThorFloor(BigInteger.valueOf(199)));
		assertEquals(FORTY, u.fromThorFloor(BigInteger.valueOf(
				4_000_000_099L)));
		assertEquals(FORTY, u.fromThorExact(BigInteger.valueOf(
				4_000_000_000L)));
		assertEquals(FORTY, u.roundDown(FORTY));
		assertEquals(BigInteger.ONE, u.roundDown(BigInteger.ONE));
		BigInteger most = BigInteger.ONE.shiftLeft(256).subtract(
				BigInteger.ONE);
		assertEquals(most.multiply(BigInteger.valueOf(100)), u.to1e8(most));
		assertEquals(most, u.fromThorFloor(u.to1e8(most)));
		for (Runnable wrong : new Runnable[] {
				() -> u.fromThorExact(BigInteger.valueOf(4_000_000_001L)),
				() -> u.fromThorExact(BigInteger.valueOf(150)),
				() -> u.to1e8(BigInteger.valueOf(-1)),
				() -> u.fromThorFloor(BigInteger.valueOf(-1)),
				() -> u.roundDown(BigInteger.valueOf(-1))}) {
			try {
				wrong.run();
				fail();
			} catch (IllegalArgumentException expected) {
				assertNotNull(expected);
			}
		}
		assertEquals(FORTY, SwapAsset.of(u).fromThorFloor(
				BigInteger.valueOf(4_000_000_050L)));
	}

	@Test
	public void aUsdcSwapApprovesTheExactAmountOnceAndThenDeposits()
			throws Exception {
		for (BigInteger allowance : Arrays.asList(BigInteger.ZERO,
				BigInteger.valueOf(5), FORTY.subtract(BigInteger.ONE),
				FORTY.add(BigInteger.ONE), BigInteger.ONE.shiftLeft(255))) {
			ThorSwapTestKit kit = funded(allowance);
			ThorSwapService.Review r = kit.service.quote(usdcToEth(kit));
			String at = allowance.toString();
			assertSame(at, ThorAsset.USDC, r.swap.from);
			assertEquals(at, FORTY, r.swap.amountNative);
			assertEquals(at, BigInteger.valueOf(4_000_000_000L),
					r.swap.amount1e8);
			List<EthSendPlan.Step> steps = r.plan.steps();
			assertEquals(at, 2, steps.size());
			assertEquals(at, EthJournal.Kind.APPROVE, steps.get(0).kind);
			assertEquals(at, EthTokens.USDC.contract, steps.get(0).tx.to());
			assertEquals(at, BigInteger.ZERO, steps.get(0).tx.value());
			assertEquals(at, EthSwapRig.ROUTER, steps.get(0).counterparty);
			assertEquals(at, FORTY, steps.get(0).amount);
			byte[] approve = steps.get(0).tx.data();
			assertEquals(at, EthSwapRig.ROUTER.toLowerHex().substring(2),
					org.bouncycastle.util.encoders.Hex.toHexString(
							Arrays.copyOfRange(approve, 16, 36)));
			assertEquals(at, FORTY, new BigInteger(1,
					Arrays.copyOfRange(approve, 36, 68)));
			assertEquals(at, FORTY, r.plan.approvalServes());
			assertEquals(at, EthJournal.Kind.ROUTER_DEPOSIT,
					steps.get(1).kind);
			assertEquals(at, EthSwapRig.ROUTER, steps.get(1).tx.to());
			assertEquals(at, BigInteger.ZERO, steps.get(1).tx.value());
			assertSame(at, EthTokens.USDC, steps.get(1).token);
			Erc20Calls.Deposit d = Erc20Calls.decodeDepositWithExpiry(
					steps.get(1).tx.data());
			assertEquals(at, EthTokens.USDC.contract, d.asset);
			assertEquals(at, FORTY, d.amount);
			assertEquals(at, r.swap.memo, d.memo);
			assertEquals(at, ThorFake.VAULT, d.vault.toLowerHex());
			ThorRouter.checkPlan(r.plan, r.swap);
			boolean asked = false;
			for (String url : kit.asked()) {
				if (!url.contains("/quote/swap")) continue;
				asked = true;
				assertTrue(url, url.contains("from_asset=" + POOL));
				assertTrue(url, url.contains("amount=4000000000&")
						|| url.endsWith("amount=4000000000"));
			}
			assertTrue(at, asked);
			assertTrue(at, kit.rig.askedUsdc(Erc20Calls.paused()));
			assertTrue(at, kit.rig.askedUsdc(
					Erc20Calls.isBlacklisted(EthSwapRig.OWN)));
			assertTrue(at, kit.rig.askedUsdc(
					Erc20Calls.isBlacklisted(EthSwapRig.ROUTER)));
		}
		ThorSwapTestKit exact = funded(FORTY);
		ThorSwapService.Review r = exact.service.quote(usdcToEth(exact));
		assertEquals(1, r.plan.steps().size());
		assertEquals(EthJournal.Kind.ROUTER_DEPOSIT,
				r.plan.steps().get(0).kind);
		assertEquals(FORTY, r.plan.approvalServes());
		ThorRouter.checkPlan(r.plan, r.swap);
	}

	@Test
	public void aConfirmedUsdcSwapIsSentAndJournalled() throws Exception {
		ThorSwapTestKit kit = funded(BigInteger.ZERO);
		ThorSwapService.Review r = kit.service.quote(usdcToEth(kit));
		kit.moveOn();
		ThorSwapService.Sent sent = kit.service.confirm(r,
				ThorSwapTestKit.CREDENTIAL.clone(), null);
		assertEquals(2, kit.rig.broadcasts());
		assertSame(ThorAsset.USDC, sent.record.from);
		assertEquals(FORTY, sent.record.amountNative);
		assertEquals(SwapAsset.of(ThorAsset.ETH), sent.record.to);
		List<SwapJournal.Record> stored =
				kit.service.records(kit.rig.walletId());
		assertEquals(1, stored.size());
		assertSame(ThorAsset.USDC, stored.get(0).from);
		assertEquals(FORTY, stored.get(0).amountNative);
		assertEquals(SwapJournal.FORMAT,
				kit.service.readJournal(kit.rig.walletId()).toBytes()[0]);
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.USDC),
				ThorSwapService.openSwapAssets(kit.rig.store(),
						kit.rig.walletId()));
	}

	@Test
	public void theIssuerStateStopsAUsdcSwapBeforeAnythingIsSigned()
			throws Exception {
		ThorSwapTestKit paused = funded(BigInteger.ZERO);
		paused.rig.usdcPaused(true);
		refused(EthWalletException.Reason.USDC_PAUSED,
				() -> paused.service.quote(usdcToEth(paused)));
		ThorSwapTestKit own = funded(BigInteger.ZERO);
		own.rig.usdcBlocks(EthSwapRig.OWN);
		refused(EthWalletException.Reason.USDC_FROZEN,
				() -> own.service.quote(usdcToEth(own)));
		ThorSwapTestKit router = funded(BigInteger.ZERO);
		router.rig.usdcBlocks(EthSwapRig.ROUTER);
		refused(EthWalletException.Reason.USDC_FROZEN,
				() -> router.service.quote(usdcToEth(router)));
		ThorSwapTestKit silent = funded(BigInteger.ZERO);
		silent.rig.usdcSilentOnPause();
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> silent.service.quote(usdcToEth(silent)));
		ThorSwapTestKit split = funded(BigInteger.ZERO);
		split.rig.callsDisagree();
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> split.service.quote(usdcToEth(split)));
		for (ThorSwapTestKit kit : Arrays.asList(paused, own, router, silent,
				split)) {
			assertNull(kit.service.pendingReview());
			assertEquals(0, kit.rig.broadcasts());
			assertTrue(kit.service.records(kit.rig.walletId()).isEmpty());
		}
		paused.rig.usdcPaused(false);
		assertNotNull(paused.service.quote(usdcToEth(paused)));
	}

	@Test
	public void aHiddenUsdcNeitherPaysNorIsReceived() throws Exception {
		ThorSwapTestKit kit = funded(BigInteger.ZERO);
		String own = kit.rig.walletId();
		kit.hidden.put(own, EnumSet.of(WalletBalanceCache.Asset.USDC));
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> kit.service.quote(new ThorSwapService.Request(own,
						ThorAsset.USDC, FORTY, TARGET, ThorAsset.ETH, 100)));
		assertEquals(0, kit.requests());
		kit.hidden.clear();
		kit.hidden.put(TARGET, EnumSet.of(WalletBalanceCache.Asset.USDC));
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> kit.service.quote(new ThorSwapService.Request(own,
						ThorAsset.ETH, TENTH, TARGET, ThorAsset.USDC, 100)
						.withChecked(kit.checked(TARGET))));
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> kit.service.quoteBitcoin(new ThorSwapService
						.BitcoinRequest("btc", 50_000L, TARGET, ThorAsset.USDC,
						100)));
		assertEquals(0, kit.requests());
		kit.hidden.clear();
		assertNotNull(kit.service.quote(usdcToEth(kit)));
		kit.moveOn();
		kit.rig.hide(EnumSet.of(WalletBalanceCache.Asset.USDC));
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> kit.service.quote(usdcToEth(kit)));
		assertNull(kit.service.pendingReview());
		assertEquals(0, kit.rig.broadcasts());
		kit.rig.hide(EnumSet.noneOf(WalletBalanceCache.Asset.class));
		ThorSwapService.Review r = kit.service.quote(usdcToEth(kit));
		kit.moveOn();
		kit.hidden.put(own, EnumSet.of(WalletBalanceCache.Asset.USDC));
		refused(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> kit.service.confirm(r,
						ThorSwapTestKit.CREDENTIAL.clone(), null));
		assertEquals(0, kit.rig.broadcasts());
		assertTrue(kit.service.records(own).isEmpty());
	}

	@Test
	public void usdcIsReceivedIntoAnOwnWalletFromEtherAndFromBitcoin()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit().usdc();
		ThorSwapService.Review r = kit.service.quote(
				new ThorSwapService.Request(kit.rig.walletId(), ThorAsset.ETH,
						TENTH, TARGET, ThorAsset.USDC, 100).withChecked(
						kit.checked(TARGET)));
		assertSame(ThorAsset.USDC, r.swap.to.own);
		assertEquals(TARGET, r.swap.toWalletId);
		assertEquals(EthSwapRig.DEST.toLowerHex(), r.swap.destination);
		assertEquals(BigInteger.valueOf(298_000_000L), r.swap.expectedOut());
		assertTrue(r.swap.memo, r.swap.memo.startsWith("=:" + POOL + ":"
				+ EthSwapRig.DEST.toLowerHex() + ":"));
		ThorSwapService.BitcoinReview b = kit.service.quoteBitcoin(
				new ThorSwapService.BitcoinRequest(ThorSwapTestKit.BTC_WALLET,
						1_000_000L, TARGET, ThorAsset.USDC, 100).withChecked(
						kit.checked(TARGET)));
		assertSame(ThorAsset.USDC, b.swap.to.own);
		assertEquals(TARGET, b.swap.toWalletId);
		assertEquals(BigInteger.valueOf(298_000_000L), b.swap.expectedOut());
		assertTrue(b.memoBytes().length <= ThorMemo.MAX_BITCOIN_BYTES);
		assertTrue(b.swap.memo, b.swap.memo.startsWith("=:ETH.USDC-"));
		assertFalse(b.swap.memo, b.swap.memo.contains(POOL));
	}

	@Test
	public void theMemoNamesUsdcInFullOrByItsLongestFittingSuffix()
			throws Exception {
		BigInteger limit = new BigInteger("29502000000");
		ThorAffiliate.Fee fee = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.ETH);
		ThorMemo m = ThorMemo.build(ThorAsset.ETH, ThorAsset.USDC, ETH_DEST,
				limit, fee, POOLS);
		assertEquals("=:" + POOL + ":" + ETH_DEST_LOWER + ":29502e6/1/0" + AFF,
				m.text);
		assertEquals(POOL, m.assetField);
		ThorMemoParser.verifyOwn(m, ThorAsset.USDC);
		assertSame(ThorAsset.USDC, ThorMemoParser.resolve(m.assetField));
		assertSame(ThorAsset.USDC, ThorMemoParser.resolveNode("ETH.USDC",
				POOLS));
		assertNull(ThorMemoParser.resolveNode("ETH.USDC", Arrays.asList(
				ThorAsset.ETH.pool(), ThorAsset.USDT.pool())));
		assertNull(ThorMemoParser.resolveNode("ETH.USDC", Arrays.asList(POOL,
				"ETH.USDC-0X000000000000000000000000000000000000EB48")));
		for (ThorAsset from : new ThorAsset[] {ThorAsset.ETH, ThorAsset.DAI,
				ThorAsset.USDT, ThorAsset.USDC}) {
			for (ThorAsset to : new ThorAsset[] {ThorAsset.ETH, ThorAsset.DAI,
					ThorAsset.USDT, ThorAsset.USDC}) {
				if (from != ThorAsset.USDC && to != ThorAsset.USDC) continue;
				if (from == to) {
					try {
						ThorMemo.build(from, to, ETH_DEST, limit, fee, POOLS);
						fail();
					} catch (SwapException e) {
						assertEquals(SwapException.Reason.UNSUPPORTED_PAIR,
								e.reason());
					}
					continue;
				}
				ThorMemo each = ThorMemo.build(from, to, ETH_DEST, limit, fee,
						POOLS);
				assertEquals("=:" + to.pool() + ":" + ETH_DEST_LOWER
						+ ":29502e6/1/0" + AFF, each.text);
				assertTrue(each.text.length()
						<= ThorMemo.MAX_ETHEREUM_BYTES);
				ThorMemoParser.verifyOwn(each, to);
			}
		}
		ThorMemo fromBitcoin = ThorMemo.build(ThorAsset.BTC, ThorAsset.USDC,
				ETH_DEST, new BigInteger("1234500000000"), null, POOLS);
		assertTrue(fromBitcoin.text.length() <= ThorMemo.MAX_BITCOIN_BYTES);
		assertTrue(fromBitcoin.assetField.startsWith("ETH.USDC-"));
		String suffix = fromBitcoin.assetField.substring("ETH.USDC-".length());
		assertTrue(suffix.length() >= ThorMemo.MIN_SUFFIX);
		assertTrue(ThorAsset.USDC.contractHexUpper().endsWith(suffix));
		assertEquals(1, ThorMemoParser.suffixMatches(fromBitcoin.assetField,
				POOLS));
		assertSame(ThorAsset.USDC,
				ThorMemoParser.resolve(fromBitcoin.assetField));
		ThorMemoParser.verifyOwn(fromBitcoin, ThorAsset.USDC);
		String longer = "ETH.USDC-" + ThorAsset.USDC.contractHexUpper()
				.substring(ThorAsset.USDC.contractHexUpper().length()
						- suffix.length() - 1);
		assertTrue(("=:" + longer + ":" + ETH_DEST_LOWER + ":12345e8/1/0")
				.length() > ThorMemo.MAX_BITCOIN_BYTES);
		String twin = "ETH.USDC-0X0000000000" + ThorAsset.USDC
				.contractHexUpper().substring(12);
		try {
			ThorMemo.build(ThorAsset.BTC, ThorAsset.USDC, ETH_DEST,
					new BigInteger("1234500000000"), null,
					Arrays.asList(POOL, twin));
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.MEMO_MISMATCH, e.reason());
		}
	}

	private static SwapJournal.Record record(String id, String toWallet,
			ThorAsset from, SwapAsset to, String amount, String expected,
			String minimum, SwapJournal.Stage stage,
			String paid) {
		return new SwapJournal.Record(id, 7L, "w1", toWallet, from, to,
				new BigInteger(amount), new BigInteger(expected),
				new BigInteger(minimum), ETH_DEST_LOWER, "=:x", ThorFake.VAULT,
				99L, Collections.singletonList("ab"), stage, "",
				paid == null ? null : new BigInteger(paid));
	}

	private static void same(SwapJournal.Record want, SwapJournal.Record got) {
		assertEquals(want.id, got.id);
		assertSame(want.from, got.from);
		assertEquals(want.to, got.to);
		assertSame(want.to.own, got.to.own);
		assertEquals(want.toWalletId, got.toWalletId);
		assertEquals(want.amountNative, got.amountNative);
		assertEquals(want.expectedOut, got.expectedOut);
		assertEquals(want.minimumOut, got.minimumOut);
		assertEquals(want.paidOut, got.paidOut);
		assertEquals(want.stage, got.stage);
	}

	private static boolean holds(byte[] raw, String digits) {
		byte[] want = digits.getBytes(StandardCharsets.UTF_8);
		for (int i = 0; i + want.length + 2 <= raw.length; i++) {
			if (raw[i] != 0 || raw[i + 1] != want.length) continue;
			if (Arrays.equals(Arrays.copyOfRange(raw, i + 2,
					i + 2 + want.length), want)) {
				return true;
			}
		}
		return false;
	}

	@Test
	public void aJournalKeepsUsdcPaidAndReceivedInEveryFormat()
			throws Exception {
		SwapAsset usdc = SwapAsset.of(ThorAsset.USDC);
		SwapJournal.Record pays = record("pays", "w2", ThorAsset.USDC,
				SwapAsset.of(ThorAsset.ETH), "40000000", "13000000000000000",
				"12870000000000000", SwapJournal.Stage.SENT, null);
		SwapJournal.Record gets = record("gets", "w2", ThorAsset.ETH, usdc,
				"100000000000000000", "298000001", "295020001",
				SwapJournal.Stage.COMPLETED, null);
		SwapJournal first = SwapJournal.empty().put(pays).put(gets);
		byte[] one = first.toBytes();
		assertEquals(SwapJournal.FORMAT, one[0]);
		assertTrue(holds(one, "USDC"));
		assertFalse(holds(one, POOL));
		assertTrue(holds(one, "298000001"));
		SwapJournal back = SwapJournal.fromBytes(one);
		same(pays, back.find("pays"));
		same(gets, back.find("gets"));

		SwapJournal.Record outside = record("out", "", ThorAsset.USDC,
				SwapAsset.parse("LTC.LTC"), "40000000", "5000000000",
				"4950000000", SwapJournal.Stage.SENT, null);
		SwapJournal.Record entered = record("entered", "", ThorAsset.ETH, usdc,
				"100000000000000000", "298000001", "295020001",
				SwapJournal.Stage.SENT, null);
		byte[] two = first.put(outside).put(entered).toBytes();
		assertEquals(SwapJournal.FORMAT_ANY_ASSET, two[0]);
		assertTrue(holds(two, POOL));
		assertTrue(holds(two, "29800000100"));
		assertTrue(holds(two, "29502000100"));
		assertFalse(holds(two, "298000001"));
		assertTrue(holds(two, "40000000"));
		assertTrue(holds(two, "5000000000"));
		SwapJournal wider = SwapJournal.fromBytes(two);
		same(pays, wider.find("pays"));
		same(gets, wider.find("gets"));
		same(outside, wider.find("out"));
		same(entered, wider.find("entered"));
		assertTrue(wider.find("entered").outside());
		assertArrayEquals(two, wider.toBytes());

		SwapJournal.Record paid = record("gets", "w2", ThorAsset.ETH, usdc,
				"100000000000000000", "298000001", "295020001",
				SwapJournal.Stage.COMPLETED, "297500003");
		byte[] three = first.put(paid).toBytes();
		assertEquals(SwapJournal.FORMAT_PAID_OUT, three[0]);
		assertTrue(holds(three, "29750000300"));
		assertFalse(holds(three, "297500003"));
		SwapJournal withPaid = SwapJournal.fromBytes(three);
		same(paid, withPaid.find("gets"));
		same(pays, withPaid.find("pays"));
		assertArrayEquals(three, withPaid.toBytes());
	}

	private static byte[] older(int format, String toWallet, String stage,
			String paid) throws Exception {
		return older(format, toWallet, new String[] {stage, stage},
				new String[] {paid, paid});
	}

	private static byte[] older(int format, String toWallet, String[] stages,
			String[] paids) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeByte(format);
		out.writeInt(2);
		String[] pools = {POOL, "DOGE.DOGE"};
		for (int i = 0; i < pools.length; i++) {
			String to = pools[i];
			String stage = stages[i];
			String paid = paids[i];
			out.writeUTF("old-" + to.substring(0, 3));
			out.writeLong(5L);
			out.writeUTF("w1");
			out.writeUTF(toWallet);
			out.writeUTF("ETH");
			out.writeUTF(to);
			out.writeUTF("100000000000000000");
			out.writeUTF("5000000050");
			out.writeUTF("4950000099");
			out.writeUTF(ETH_DEST_LOWER);
			out.writeUTF("=:x");
			out.writeUTF(ThorFake.VAULT);
			out.writeLong(99L);
			out.writeByte(1);
			out.writeUTF("ab");
			out.writeUTF(stage);
			out.writeUTF("");
			if (format == SwapJournal.FORMAT_PAID_OUT) out.writeUTF(paid);
		}
		out.flush();
		return bytes.toByteArray();
	}

	@Test
	public void aJournalOfABuildWithoutUsdcKeepsItsAmounts() throws Exception {
		SwapJournal two = SwapJournal.fromBytes(older(
				SwapJournal.FORMAT_ANY_ASSET, "", "SENT", ""));
		SwapJournal.Record usdc = two.find("old-ETH");
		assertSame(ThorAsset.USDC, usdc.to.own);
		assertTrue(usdc.outside());
		assertEquals(BigInteger.valueOf(50_000_000L), usdc.expectedOut);
		assertEquals(BigInteger.valueOf(49_500_000L), usdc.minimumOut);
		assertEquals(new BigInteger("100000000000000000"), usdc.amountNative);
		SwapJournal.Record doge = two.find("old-DOG");
		assertNull(doge.to.own);
		assertEquals(BigInteger.valueOf(5_000_000_050L), doge.expectedOut);
		assertEquals(BigInteger.valueOf(4_950_000_099L), doge.minimumOut);
		byte[] again = two.toBytes();
		assertEquals(SwapJournal.FORMAT_ANY_ASSET, again[0]);
		assertTrue(holds(again, "5000000000"));
		assertTrue(holds(again, "4950000000"));
		assertTrue(holds(again, "5000000050"));
		SwapJournal reread = SwapJournal.fromBytes(again);
		assertEquals(BigInteger.valueOf(50_000_000L),
				reread.find("old-ETH").expectedOut);
		assertEquals(BigInteger.valueOf(5_000_000_050L),
				reread.find("old-DOG").expectedOut);

		SwapJournal three = SwapJournal.fromBytes(older(
				SwapJournal.FORMAT_PAID_OUT, "", "COMPLETED", "4990000077"));
		assertEquals(BigInteger.valueOf(49_900_000L),
				three.find("old-ETH").paidOut);
		assertEquals(BigInteger.valueOf(50_000_000L),
				three.find("old-ETH").expectedOut);
		assertEquals(BigInteger.valueOf(4_990_000_077L),
				three.find("old-DOG").paidOut);
	}

	@Test
	public void aJournalWithPaidOutAmountsFromBeforeRefundsKeptOneReadsTheSame()
			throws Exception {
		byte[] before = older(SwapJournal.FORMAT_PAID_OUT, "",
				new String[] {"COMPLETED", "REFUNDED"},
				new String[] {"4990000077", ""});
		SwapJournal read = SwapJournal.fromBytes(before);
		SwapJournal.Record done = read.find("old-ETH");
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals(BigInteger.valueOf(49_900_000L), done.paidOut);
		assertEquals(BigInteger.valueOf(50_000_000L), done.expectedOut);
		assertEquals(BigInteger.valueOf(49_500_000L), done.minimumOut);
		SwapJournal.Record back = read.find("old-DOG");
		assertEquals(SwapJournal.Stage.REFUNDED, back.stage);
		assertNull(back.paidOut);
		assertEquals(BigInteger.valueOf(5_000_000_050L), back.expectedOut);
		byte[] again = read.toBytes();
		assertEquals(SwapJournal.FORMAT_PAID_OUT, again[0]);
		SwapJournal reread = SwapJournal.fromBytes(again);
		same(done, reread.find("old-ETH"));
		same(back, reread.find("old-DOG"));
		assertArrayEquals(again, reread.toBytes());

		SwapJournal partly = SwapJournal.fromBytes(older(
				SwapJournal.FORMAT_PAID_OUT, "",
				new String[] {"REFUNDED", "REFUNDED"},
				new String[] {"4990000077", "77"}));
		assertEquals(SwapJournal.Stage.REFUNDED,
				partly.find("old-ETH").stage);
		assertEquals(BigInteger.valueOf(49_900_000L),
				partly.find("old-ETH").paidOut);
		assertEquals(BigInteger.valueOf(77L), partly.find("old-DOG").paidOut);
		assertArrayEquals(partly.toBytes(),
				SwapJournal.fromBytes(partly.toBytes()).toBytes());

		for (SwapJournal.Stage stage : SwapJournal.Stage.values()) {
			byte[] raw = older(SwapJournal.FORMAT_PAID_OUT, "",
					new String[] {"SENT", stage.name()},
					new String[] {"", "77"});
			boolean keeps = stage == SwapJournal.Stage.COMPLETED
					|| stage == SwapJournal.Stage.REFUNDED;
			try {
				SwapJournal got = SwapJournal.fromBytes(raw);
				assertTrue(stage.name(), keeps);
				assertEquals(BigInteger.valueOf(77L),
						got.find("old-DOG").paidOut);
			} catch (IOException refused) {
				assertFalse(stage.name(), keeps);
			}
		}
		for (String bad : new String[] {"0", "00", "7x"}) {
			try {
				SwapJournal.fromBytes(older(SwapJournal.FORMAT_PAID_OUT, "",
						new String[] {"SENT", "REFUNDED"},
						new String[] {"", bad}));
				fail(bad);
			} catch (IOException expected) {
				assertNotNull(expected);
			}
		}
	}
}
