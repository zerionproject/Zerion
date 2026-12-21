package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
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

public class EthSendPlanTest {

	private static final BigInteger GWEI = EthSendPlan.GWEI;
	private static final BigInteger GAS = BigInteger.valueOf(60_000);

	private static EthTx tx(long nonce, EthAddress to, BigInteger value,
			byte[] data, BigInteger gas) {
		return EthTx.mainnet(BigInteger.valueOf(nonce), GWEI,
				GWEI.multiply(BigInteger.valueOf(30)), gas, to, value, data);
	}

	private static EthSendPlan plan(EthSendPlan.Purpose p,
			List<EthSendPlan.Step> steps, byte[] replaces, BigInteger serves)
			throws EthWalletException {
		return EthSendPlan.create("w", OWN, p, steps, replaces, null, serves,
				EnumSet.noneOf(EthSendPlan.Warning.class), GWEI);
	}

	private static void invalid(EthSendPlan.Purpose p, EthSendPlan.Step step) {
		try {
			plan(p, Collections.singletonList(step), null, null);
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.INVALID_PLAN, e.reason());
		}
	}

	@Test
	public void stepMeaningMustMatchTheTransaction() throws Exception {
		BigInteger amount = BigInteger.valueOf(7_000_000);
		byte[] transfer = Erc20Calls.transfer(DEST, amount);
		EthTx tokenTx = tx(0, EthTokens.USDT.contract, BigInteger.ZERO,
				transfer, GAS);
		plan(EthSendPlan.Purpose.TOKEN_TRANSFER, Collections.singletonList(
				new EthSendPlan.Step(EthJournal.Kind.TOKEN_TRANSFER, tokenTx,
						EthTokens.USDT, DEST, amount, false)), null, null);
		invalid(EthSendPlan.Purpose.TOKEN_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.TOKEN_TRANSFER, tokenTx, EthTokens.USDT, OTHER,
				amount, false));
		invalid(EthSendPlan.Purpose.TOKEN_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.TOKEN_TRANSFER, tokenTx, EthTokens.USDT, DEST,
				amount.add(BigInteger.ONE), false));
		invalid(EthSendPlan.Purpose.TOKEN_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.TOKEN_TRANSFER, tokenTx, EthTokens.DAI, DEST,
				amount, false));
		plan(EthSendPlan.Purpose.TOKEN_TRANSFER, Collections.singletonList(
				new EthSendPlan.Step(EthJournal.Kind.TOKEN_TRANSFER, tx(0,
						EthTokens.USDC.contract, BigInteger.ZERO, transfer,
						GAS), EthTokens.USDC, DEST, amount, false)), null,
				null);
		invalid(EthSendPlan.Purpose.TOKEN_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.TOKEN_TRANSFER, tokenTx, EthTokens.USDC, DEST,
				amount, false));
		invalid(EthSendPlan.Purpose.TOKEN_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.TOKEN_TRANSFER, tx(0, EthTokens.USDC.contract,
				BigInteger.ZERO, transfer, GAS), EthTokens.USDT, DEST, amount,
				false));
		invalid(EthSendPlan.Purpose.TOKEN_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.TOKEN_TRANSFER, tx(0, EthTokens.USDT.contract,
				BigInteger.ONE, transfer, GAS), EthTokens.USDT, DEST, amount,
				false));
		invalid(EthSendPlan.Purpose.ETH_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.ETH_TRANSFER, tx(0, DEST, BigInteger.ONE,
				new byte[] {1}, EthSendPlan.GAS_PLAIN), null, DEST,
				BigInteger.ONE, false));
		invalid(EthSendPlan.Purpose.ETH_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.ETH_TRANSFER, tx(0, OWN, BigInteger.ONE,
				new byte[0], EthSendPlan.GAS_PLAIN), null, OWN,
				BigInteger.ONE, false));
		invalid(EthSendPlan.Purpose.ETH_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.ETH_TRANSFER, tx(0, EthTokens.DAI.contract,
				BigInteger.ONE, new byte[0], EthSendPlan.GAS_PLAIN), null,
				EthTokens.DAI.contract, BigInteger.ONE, false));
		invalid(EthSendPlan.Purpose.ETH_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.ETH_TRANSFER, tx(0, DEST, BigInteger.ZERO,
				new byte[0], EthSendPlan.GAS_PLAIN), null, DEST,
				BigInteger.ZERO, false));
		invalid(EthSendPlan.Purpose.TOKEN_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.ETH_TRANSFER, tx(0, DEST, BigInteger.ONE,
				new byte[0], EthSendPlan.GAS_PLAIN), null, DEST,
				BigInteger.ONE, false));
	}

	@Test
	public void replacementsNeedTheReplacedHashAndCancelGoesToSelf()
			throws Exception {
		EthTx cancel = tx(3, OWN, BigInteger.ZERO, new byte[0],
				EthSendPlan.GAS_PLAIN);
		EthSendPlan.Step step = new EthSendPlan.Step(EthJournal.Kind.CANCEL,
				cancel, null, OWN, BigInteger.ZERO, false);
		byte[] replaced = new byte[32];
		EthSendPlan p = plan(EthSendPlan.Purpose.CANCEL,
				Collections.singletonList(step), replaced, null);
		assertArrayEquals(replaced, p.replaces());
		try {
			plan(EthSendPlan.Purpose.CANCEL, Collections.singletonList(step),
					null, null);
			fail();
		} catch (EthWalletException expected) {
		}
		EthTx elsewhere = tx(3, DEST, BigInteger.ZERO, new byte[0],
				EthSendPlan.GAS_PLAIN);
		try {
			plan(EthSendPlan.Purpose.CANCEL, Collections.singletonList(
					new EthSendPlan.Step(EthJournal.Kind.CANCEL, elsewhere,
							null, DEST, BigInteger.ZERO, false)), replaced,
					null);
			fail();
		} catch (EthWalletException expected) {
		}
	}

	private static final EthAddress ROUTER =
			EthAddress.parse(EthAddressGuard.ROUTER_V4_1);
	private static final EthAddress OLD_ROUTER =
			EthAddress.parse(EthAddressGuard.ROUTER_V6_1);
	private static final EthAddress NO_ASSET =
			EthAddress.fromBytes(new byte[20]);

	private static EthSendPlan.Step approveStep(long nonce, EthTokens.Token t,
			EthAddress spender, BigInteger amount, BigInteger serves) {
		return new EthSendPlan.Step(EthJournal.Kind.APPROVE,
				tx(nonce, t.contract, BigInteger.ZERO,
						Erc20Calls.approve(spender, amount, serves, t.decimals),
						GAS), t, spender, amount, false);
	}

	private static EthSendPlan.Step depositStep(long nonce,
			EthTokens.Token t, EthAddress router, EthAddress asset,
			BigInteger amount) {
		byte[] data = Erc20Calls.depositWithExpiry(OTHER, asset, amount,
				"=:BTC.BTC:bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu",
				BigInteger.valueOf(1_765_810_000L));
		boolean eth = asset.isZero();
		return new EthSendPlan.Step(EthJournal.Kind.ROUTER_DEPOSIT,
				tx(nonce, router, eth ? amount : BigInteger.ZERO, data, GAS),
				eth ? null : t, OTHER, amount, false);
	}

	private static EthSendPlan bundle(List<EthSendPlan.Step> steps,
			BigInteger serves) throws EthWalletException {
		return EthSendPlan.create("w", OWN, EthSendPlan.Purpose.ROUTER_DEPOSIT,
				steps, null, new byte[32], serves,
				EnumSet.noneOf(EthSendPlan.Warning.class), GWEI);
	}

	private static void invalidBundle(List<EthSendPlan.Step> steps,
			BigInteger serves) {
		try {
			bundle(steps, serves);
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.INVALID_PLAN, e.reason());
		}
	}

	private static void invalidApprove(EthSendPlan.Step step,
			BigInteger serves) {
		try {
			plan(EthSendPlan.Purpose.APPROVE, Collections.singletonList(step),
					null, serves);
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.INVALID_PLAN, e.reason());
		}
	}

	@Test
	public void bundlesNeedConsecutiveNoncesAndAddUpFees() throws Exception {
		BigInteger serves = BigInteger.valueOf(9_000_000);
		EthTokens.Token usdt = EthTokens.USDT;
		List<EthSendPlan.Step> steps = new ArrayList<>();
		steps.add(approveStep(5, usdt, ROUTER, BigInteger.ZERO, serves));
		steps.add(approveStep(6, usdt, ROUTER, serves, serves));
		steps.add(depositStep(7, usdt, ROUTER, usdt.contract, serves));
		EthSendPlan p = bundle(steps, serves);
		assertEquals(GAS.multiply(GWEI.multiply(BigInteger.valueOf(30)))
				.multiply(BigInteger.valueOf(3)), p.feeCap());
		assertEquals(GAS.multiply(GWEI.multiply(BigInteger.valueOf(2)))
				.multiply(BigInteger.valueOf(3)), p.expectedFee());
		List<EthSendPlan.Step> gap = new ArrayList<>(steps);
		gap.set(1, approveStep(9, usdt, ROUTER, serves, serves));
		invalidBundle(gap, serves);
		List<EthSendPlan.Step> reversed = new ArrayList<>(steps);
		Collections.reverse(reversed);
		invalidBundle(reversed, serves);
	}

	@Test
	public void approvalsOnlyServeTheirOwnDepositThroughThePinnedRouter()
			throws Exception {
		BigInteger serves = BigInteger.valueOf(9_000_000);
		EthTokens.Token usdt = EthTokens.USDT;
		plan(EthSendPlan.Purpose.APPROVE, Collections.singletonList(
				approveStep(0, usdt, ROUTER, BigInteger.ZERO, BigInteger.ZERO)),
				null, BigInteger.ZERO);
		invalidApprove(approveStep(0, usdt, ROUTER, serves, serves), serves);
		invalidApprove(approveStep(0, usdt, ROUTER, BigInteger.ZERO, serves),
				serves);
		invalidApprove(approveStep(0, usdt, DEST, BigInteger.ZERO,
				BigInteger.ZERO), BigInteger.ZERO);
		invalidApprove(approveStep(0, usdt, OLD_ROUTER, BigInteger.ZERO,
				BigInteger.ZERO), BigInteger.ZERO);

		bundle(Arrays.asList(approveStep(1, usdt, ROUTER, serves, serves),
				depositStep(2, usdt, ROUTER, usdt.contract, serves)), serves);
		invalidBundle(Arrays.asList(
				approveStep(1, usdt, OLD_ROUTER, serves, serves),
				depositStep(2, usdt, OLD_ROUTER, usdt.contract, serves)),
				serves);
		invalidBundle(Collections.singletonList(
				depositStep(2, usdt, OLD_ROUTER, usdt.contract, serves)),
				serves);
		invalidBundle(Arrays.asList(
				approveStep(1, EthTokens.DAI, ROUTER, serves, serves),
				depositStep(2, usdt, ROUTER, usdt.contract, serves)), serves);
		BigInteger more = serves.add(BigInteger.ONE);
		invalidBundle(Arrays.asList(approveStep(1, usdt, ROUTER, more, more),
				depositStep(2, usdt, ROUTER, usdt.contract, serves)), more);
		invalidBundle(Arrays.asList(
				approveStep(1, usdt, ROUTER, serves, serves),
				depositStep(2, usdt, ROUTER, NO_ASSET, serves)), serves);
		bundle(Collections.singletonList(
				depositStep(2, usdt, ROUTER, NO_ASSET, serves)), null);
		invalidBundle(Collections.singletonList(
				depositStep(2, usdt, ROUTER, NO_ASSET, serves)), serves);
	}

	@Test
	public void fingerprintCoversEveryField() throws Exception {
		BigInteger amount = BigInteger.valueOf(7_000_000);
		EthTx base = tx(0, EthTokens.USDT.contract, BigInteger.ZERO,
				Erc20Calls.transfer(DEST, amount), GAS);
		EthSendPlan p = plan(EthSendPlan.Purpose.TOKEN_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.TOKEN_TRANSFER, base, EthTokens.USDT,
						DEST, amount, false)), null, null);
		List<EthSendPlan> variants = new ArrayList<>();
		variants.add(EthSendPlan.create("w2", OWN,
				EthSendPlan.Purpose.TOKEN_TRANSFER, p.steps(), null, null, null,
				EnumSet.noneOf(EthSendPlan.Warning.class), GWEI));
		EthTx[] txs = {
				EthTx.mainnet(BigInteger.ONE, GWEI, base.maxFeePerGas(), GAS,
						base.to(), BigInteger.ZERO, base.data()),
				EthTx.mainnet(BigInteger.ZERO, GWEI.add(BigInteger.ONE),
						base.maxFeePerGas(), GAS, base.to(), BigInteger.ZERO,
						base.data()),
				EthTx.mainnet(BigInteger.ZERO, GWEI,
						base.maxFeePerGas().add(BigInteger.ONE), GAS, base.to(),
						BigInteger.ZERO, base.data()),
				EthTx.mainnet(BigInteger.ZERO, GWEI, base.maxFeePerGas(),
						GAS.add(BigInteger.ONE), base.to(), BigInteger.ZERO,
						base.data())
		};
		for (EthTx t : txs) {
			variants.add(plan(EthSendPlan.Purpose.TOKEN_TRANSFER,
					Collections.singletonList(new EthSendPlan.Step(
							EthJournal.Kind.TOKEN_TRANSFER, t, EthTokens.USDT,
							DEST, amount, false)), null, null));
		}
		EthTx other = tx(0, EthTokens.USDT.contract, BigInteger.ZERO,
				Erc20Calls.transfer(OTHER, amount), GAS);
		variants.add(plan(EthSendPlan.Purpose.TOKEN_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.TOKEN_TRANSFER, other, EthTokens.USDT,
						OTHER, amount, false)), null, null));
		Set<String> seen = new HashSet<>();
		String reference = EthVectors.toHex(EthSendFingerprint.review(p));
		seen.add(reference);
		for (EthSendPlan v : variants) {
			assertTrue(seen.add(EthVectors.toHex(EthSendFingerprint.review(v))));
		}
		byte[] h1 = new byte[32];
		byte[] h2 = new byte[32];
		h2[0] = 1;
		assertFalse(Arrays.equals(
				EthSendFingerprint.compute(p, Collections.singletonList(h1)),
				EthSendFingerprint.compute(p, Collections.singletonList(h2))));
		assertFalse(Arrays.equals(EthSendFingerprint.review(p),
				EthSendFingerprint.compute(p, Collections.singletonList(h1))));
		assertEquals(reference, EthVectors.toHex(EthSendFingerprint.review(p)));
	}
}
