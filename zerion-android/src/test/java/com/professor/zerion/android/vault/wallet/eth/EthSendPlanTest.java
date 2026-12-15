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
		invalid(EthSendPlan.Purpose.TOKEN_TRANSFER, new EthSendPlan.Step(
				EthJournal.Kind.TOKEN_TRANSFER, tx(0, EthTokens.USDC.contract,
				BigInteger.ZERO, transfer, GAS), EthTokens.USDC, DEST, amount,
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

	@Test
	public void bundlesNeedConsecutiveNoncesAndAddUpFees() throws Exception {
		BigInteger serves = BigInteger.valueOf(9_000_000);
		List<EthSendPlan.Step> steps = new ArrayList<>();
		steps.add(new EthSendPlan.Step(EthJournal.Kind.APPROVE,
				tx(5, EthTokens.USDT.contract, BigInteger.ZERO,
						Erc20Calls.approve(DEST, BigInteger.ZERO, serves, 6),
						GAS), EthTokens.USDT, DEST, BigInteger.ZERO, false));
		steps.add(new EthSendPlan.Step(EthJournal.Kind.APPROVE,
				tx(6, EthTokens.USDT.contract, BigInteger.ZERO,
						Erc20Calls.approve(DEST, serves, serves, 6), GAS),
				EthTokens.USDT, DEST, serves, false));
		EthSendPlan p = plan(EthSendPlan.Purpose.APPROVE, steps, null, serves);
		assertEquals(GAS.multiply(GWEI.multiply(BigInteger.valueOf(30)))
				.multiply(BigInteger.valueOf(2)), p.feeCap());
		assertEquals(GAS.multiply(GWEI.multiply(BigInteger.valueOf(2)))
				.multiply(BigInteger.valueOf(2)), p.expectedFee());
		Collections.reverse(steps);
		try {
			plan(EthSendPlan.Purpose.APPROVE, steps, null, serves);
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.INVALID_PLAN, e.reason());
		}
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
