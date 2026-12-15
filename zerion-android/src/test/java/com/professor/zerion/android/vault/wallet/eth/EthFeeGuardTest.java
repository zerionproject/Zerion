package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthFeeGuardTest {

	private static final BigInteger G = EthFeeGuard.GWEI;
	private static final EthAddress TO = EthAddress.parse(
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");

	private static BigInteger gwei(long v) {
		return G.multiply(BigInteger.valueOf(v));
	}

	private static BigInteger n(long v) {
		return BigInteger.valueOf(v);
	}

	private static EthRpc.FeeHistory history(long[] base, long[] p50,
			long[] p75, double[] ratio) throws Exception {
		String json = EthNetFake.feeHistoryJson(base, p50, p75, ratio);
		return EthRpc.parseFeeHistory(com.professor.zerion.android.vault
				.wallet.btc.StrictJson.parse(json), p50.length, 2);
	}

	private static EthRpc.FeeHistory flat(long base, long p50, long p75)
			throws Exception {
		long[] b = new long[11];
		long[] r50 = new long[10];
		long[] r75 = new long[10];
		double[] ratio = new double[10];
		Arrays.fill(b, base);
		Arrays.fill(r50, p50);
		Arrays.fill(r75, p75);
		Arrays.fill(ratio, 0.5);
		return history(b, r50, r75, ratio);
	}

	private static final class MutableClock implements EthFeeGuard.Clock {
		long now = 1_000_000L;

		@Override
		public long now() {
			return now;
		}
	}

	private static final class MemStore implements EthFeeGuard.Store {
		@Nullable
		String json;

		@Nullable
		@Override
		public String load() {
			return json;
		}

		@Override
		public void save(String j) {
			json = j;
		}
	}

	@Test
	public void capsHoldAtTheirBoundaries() {
		EthFeeGuard.GasKind plain = EthFeeGuard.GasKind.ETH_PLAIN;
		assertEquals(EthFeeGuard.Verdict.OK, EthFeeGuard.check(plain,
				n(21_000), gwei(50), gwei(500)));
		assertEquals(EthFeeGuard.Verdict.TIP_TOO_HIGH, EthFeeGuard.check(plain,
				n(21_000), gwei(50).add(BigInteger.ONE), gwei(500)));
		assertEquals(EthFeeGuard.Verdict.MAX_FEE_TOO_HIGH,
				EthFeeGuard.check(plain, n(21_000), gwei(1),
						gwei(500).add(BigInteger.ONE)));
		assertEquals(EthFeeGuard.Verdict.GAS_TOO_HIGH, EthFeeGuard.check(plain,
				n(21_001), gwei(1), gwei(2)));
		assertEquals(EthFeeGuard.Verdict.GAS_TOO_HIGH, EthFeeGuard.check(plain,
				n(20_999), gwei(1), gwei(2)));
		EthFeeGuard.GasKind contract = EthFeeGuard.GasKind.ETH_TO_CONTRACT;
		assertEquals(EthFeeGuard.Verdict.OK, EthFeeGuard.check(contract,
				n(100_000), gwei(1), gwei(500)));
		assertEquals(EthFeeGuard.Verdict.GAS_TOO_HIGH, EthFeeGuard.check(
				contract, n(100_001), gwei(1), gwei(2)));
		EthFeeGuard.GasKind token = EthFeeGuard.GasKind.TOKEN;
		assertEquals(EthFeeGuard.Verdict.GAS_TOO_HIGH, EthFeeGuard.check(
				token, n(120_001), gwei(1), gwei(2)));
		EthFeeGuard.GasKind router = EthFeeGuard.GasKind.ROUTER_DEPOSIT;
		assertEquals(EthFeeGuard.Verdict.OK, EthFeeGuard.check(router,
				n(200_000), gwei(1), gwei(250)));
		assertEquals(EthFeeGuard.Verdict.GAS_TOO_HIGH, EthFeeGuard.check(
				router, n(200_001), gwei(1), gwei(2)));
	}

	@Test
	public void totalFeeIsCappedAtFivePerCentOfOneEth() {
		BigInteger exact = EthFeeGuard.MAX_TX_FEE.divide(n(120_000));
		assertEquals(EthFeeGuard.Verdict.OK, EthFeeGuard.check(
				EthFeeGuard.GasKind.TOKEN, n(120_000), gwei(1), exact));
		assertEquals(EthFeeGuard.Verdict.TOTAL_TOO_HIGH, EthFeeGuard.check(
				EthFeeGuard.GasKind.TOKEN, n(120_000), gwei(1),
				exact.add(BigInteger.ONE)));
		assertEquals(EthFeeGuard.Verdict.TOTAL_TOO_HIGH, EthFeeGuard.check(
				EthFeeGuard.GasKind.ROUTER_DEPOSIT, n(200_000), gwei(1),
				gwei(251)));
		assertEquals(new BigInteger("50000000000000000"),
				EthFeeGuard.MAX_TX_FEE);
	}

	@Test
	public void malformedFeeFieldsAreRefused() {
		assertEquals(EthFeeGuard.Verdict.INVALID, EthFeeGuard.check(
				EthFeeGuard.GasKind.TOKEN, n(50_000), gwei(3), gwei(2)));
		assertEquals(EthFeeGuard.Verdict.INVALID, EthFeeGuard.check(
				EthFeeGuard.GasKind.TOKEN, n(0), gwei(1), gwei(2)));
		assertEquals(EthFeeGuard.Verdict.INVALID, EthFeeGuard.check(
				EthFeeGuard.GasKind.TOKEN, n(50_000), gwei(0), gwei(0)));
	}

	@Test
	public void gasLimitIsTheHigherEstimateTimesOnePointTwoWithinItsCap() {
		assertEquals(n(21_000), EthFeeGuard.gasLimit(
				EthFeeGuard.GasKind.ETH_PLAIN, Collections.emptyList()));
		assertEquals(n(60_000), EthFeeGuard.gasLimit(EthFeeGuard.GasKind.TOKEN,
				Arrays.asList(n(50_000), n(45_000))));
		assertEquals(n(60_002), EthFeeGuard.gasLimit(EthFeeGuard.GasKind.TOKEN,
				Arrays.asList(n(50_000), n(50_001))));
		assertEquals(n(120_000), EthFeeGuard.gasLimit(
				EthFeeGuard.GasKind.TOKEN, Collections.singletonList(n(100_000))));
		assertNull(EthFeeGuard.gasLimit(EthFeeGuard.GasKind.TOKEN,
				Collections.singletonList(n(100_001))));
		assertNull(EthFeeGuard.gasLimit(EthFeeGuard.GasKind.ETH_TO_CONTRACT,
				Collections.singletonList(n(90_000))));
		assertNull(EthFeeGuard.gasLimit(EthFeeGuard.GasKind.TOKEN,
				Collections.emptyList()));
		assertNull(EthFeeGuard.gasLimit(EthFeeGuard.GasKind.TOKEN,
				Collections.singletonList(n(20_000))));
		assertEquals(n(200_000), EthFeeGuard.gasLimit(
				EthFeeGuard.GasKind.ROUTER_DEPOSIT,
				Collections.singletonList(n(166_666))));
	}

	@Test
	public void estimateFollowsTheFeeHistoryRecipe() throws Exception {
		long[] base = {10, 10, 10, 10, 10, 10, 10, 10, 10, 12, 11};
		long[] p50 = {1, 2, 3, 4, 5, 1, 2, 3, 4, 5};
		long[] p75 = {9, 100, 7, 4, 6, 6, 3, 8, 1, 100};
		double[] ratio = {0.5, 0.0, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.0};
		EthRpc.FeeHistory h = history(base, p50, p75, ratio);
		EthFeeGuard guard = EthFeeGuard.inMemory();
		EthFeeGuard.Estimate e = guard.estimate(Arrays.asList(h, h), false);
		assertNotNull(e);
		assertEquals(gwei(12), e.baseFee);
		assertEquals(G.multiply(n(30)).divide(n(10)), e.tipNormal);
		assertEquals(gwei(6), e.tipFast);
		assertFalse(e.disagree);
		EthFeeGuard.Fees fast = e.fees(EthFeeGuard.Speed.FAST);
		assertEquals(gwei(6), fast.maxPriorityFeePerGas);
		assertEquals(gwei(30), fast.maxFeePerGas);
		assertEquals(n(21_000).multiply(gwei(18)), fast.expectedFee(n(21_000)));
		assertEquals(n(21_000).multiply(gwei(30)), fast.feeCap(n(21_000)));
		EthFeeGuard.Fees normal = e.fees(EthFeeGuard.Speed.NORMAL);
		assertEquals(gwei(24).add(e.tipNormal), normal.maxFeePerGas);
	}

	@Test
	public void fastTipIsNeverBelowNormal() throws Exception {
		EthFeeGuard.Estimate e = EthFeeGuard.inMemory().estimate(
				Arrays.asList(flat(10, 5, 1), flat(10, 5, 1)), false);
		assertNotNull(e);
		assertEquals(gwei(5), e.tipFast);
	}

	private static EthFeeGuard seeded(MutableClock clock) throws Exception {
		EthFeeGuard guard = new EthFeeGuard(new MemStore(), clock);
		assertNotNull(guard.estimate(Arrays.asList(flat(10, 2, 3),
				flat(10, 2, 3)), false));
		assertEquals(gwei(10), guard.baseline());
		return guard;
	}

	@Test
	public void sourcesThatDoNotMatchExactlyAreFlagged() throws Exception {
		MutableClock clock = new MutableClock();
		EthFeeGuard guard = seeded(clock);
		clock.now += EthFeeGuard.HOUR_MS;
		EthFeeGuard.Estimate close = guard.estimate(
				Arrays.asList(flat(10, 2, 3), flat(12, 2, 3)), false);
		assertNotNull(close);
		assertTrue("not an exact match", close.disagree);
		assertEquals(gwei(12), close.baseFee);
		clock.now += EthFeeGuard.HOUR_MS;
		EthFeeGuard.Estimate apart = guard.estimate(
				Arrays.asList(flat(10, 2, 3), flat(15, 2, 3)), false);
		assertNotNull(apart);
		assertTrue(apart.disagree);
		assertEquals(gwei(15), apart.baseFee);
	}

	@Test
	public void withoutABaselineDisagreeingSourcesGiveNoEstimate()
			throws Exception {
		assertNull(EthFeeGuard.inMemory().estimate(
				Arrays.asList(flat(10, 2, 3), flat(11, 2, 3)), false));
		assertNotNull(EthFeeGuard.inMemory().estimate(
				Arrays.asList(flat(11, 2, 3), flat(11, 2, 3)), false));
	}

	@Test
	public void onDisagreementTheLowerTipIsUsed() throws Exception {
		EthFeeGuard guard = seeded(new MutableClock());
		EthFeeGuard.Estimate e = guard.estimate(
				Arrays.asList(flat(10, 1, 2), flat(10, 40, 45)), false);
		assertNotNull(e);
		assertTrue(e.disagree);
		assertEquals(gwei(1), e.tipNormal);
		assertEquals(gwei(2), e.tipFast);
	}

	@Test
	public void riseLimitCountsAtMostThreeHours() throws Exception {
		MutableClock clock = new MutableClock();
		EthFeeGuard guard = seeded(clock);
		clock.now += 10 * EthFeeGuard.HOUR_MS;
		EthFeeGuard.Estimate e = guard.estimate(
				Arrays.asList(flat(10, 1, 1), flat(100, 1, 1)), false);
		assertNotNull(e);
		assertTrue(e.riseLimited);
		assertEquals(G.multiply(n(3375)).divide(n(100)), e.baseFee);
	}

	@Test
	public void oneUntrustedSourceGivesNoEstimate() throws Exception {
		EthFeeGuard guard = EthFeeGuard.inMemory();
		assertNull(guard.estimate(Collections.singletonList(flat(10, 1, 2)),
				false));
		assertNull(guard.estimate(Collections.emptyList(), true));
		assertNotNull(guard.estimate(Collections.singletonList(
				flat(10, 1, 2)), true));
	}

	@Test
	public void baselineRisesAtMostOnePointFiveTimesPerHourUnlessBothAgree()
			throws Exception {
		MemStore store = new MemStore();
		MutableClock clock = new MutableClock();
		EthFeeGuard guard = new EthFeeGuard(store, clock);
		assertNotNull(guard.estimate(Arrays.asList(flat(10, 1, 1),
				flat(10, 1, 1)), false));
		assertEquals(gwei(10), guard.baseline());
		clock.now += EthFeeGuard.HOUR_MS;
		EthFeeGuard.Estimate lying = guard.estimate(Arrays.asList(
				flat(10, 1, 1), flat(100, 1, 1)), false);
		assertNotNull(lying);
		assertTrue(lying.riseLimited);
		assertEquals(gwei(15), lying.baseFee);
		EthFeeGuard reloaded = new EthFeeGuard(store, clock);
		assertEquals(gwei(15), reloaded.baseline());
		EthFeeGuard.Estimate stuck = reloaded.estimate(Arrays.asList(
				flat(10, 1, 1), flat(100, 1, 1)), false);
		assertNotNull(stuck);
		assertEquals("no time passed, no rise", gwei(15), stuck.baseFee);
		EthFeeGuard.Estimate agreed = reloaded.estimate(Arrays.asList(
				flat(100, 1, 1), flat(100, 1, 1)), false);
		assertNotNull(agreed);
		assertFalse(agreed.riseLimited);
		assertEquals(gwei(100), agreed.baseFee);
	}

	@Test
	public void malformedStoredBaselineIsIgnored() {
		MemStore store = new MemStore();
		store.json = "{\"base\":\"-5\",\"at\":1}";
		assertNull(new EthFeeGuard(store, new MutableClock()).baseline());
		store.json = "nonsense";
		assertNull(new EthFeeGuard(store, new MutableClock()).baseline());
	}

	@Test
	public void feeVersusAmountNeedsASecondConfirmationAboveTenPerCent() {
		assertFalse(EthFeeGuard.feeHighVersusAmount(n(10), n(100)));
		assertTrue(EthFeeGuard.feeHighVersusAmount(n(11), n(100)));
		assertTrue(EthFeeGuard.feeHighVersusAmount(n(1), n(0)));
		assertFalse(EthFeeGuard.feeHighVersusFiat(1.0, 10.0));
		assertTrue(EthFeeGuard.feeHighVersusFiat(1.01, 10.0));
		assertTrue(EthFeeGuard.feeHighVersusFiat(Double.NaN, 10.0));
	}

	@Test
	public void replacementRaisesBothFeesByAtLeastTwelvePointFivePerCent() {
		assertEquals(n(113), EthFeeGuard.bumped(n(100)));
		assertEquals(n(1125), EthFeeGuard.bumped(n(1000)));
		assertFalse(EthFeeGuard.sufficientBump(n(100), n(112)));
		assertTrue(EthFeeGuard.sufficientBump(n(1000), n(1125)));
		assertFalse(EthFeeGuard.sufficientBump(n(1000), n(1124)));
		assertFalse(EthFeeGuard.sufficientBump(n(0), n(0)));
		EthTx original = EthTx.mainnet(n(7), gwei(2), gwei(40), n(21_000), TO,
				n(1), new byte[0]);
		EthFeeGuard.Fees now = new EthFeeGuard.Fees(gwei(1), gwei(20),
				gwei(9));
		EthFeeGuard.Fees r = EthFeeGuard.replacementFees(original, now);
		assertTrue(EthFeeGuard.sufficientBump(gwei(2), r.maxPriorityFeePerGas));
		assertTrue(EthFeeGuard.sufficientBump(gwei(40), r.maxFeePerGas));
		EthTx replacement = EthTx.mainnet(n(7), r.maxPriorityFeePerGas,
				r.maxFeePerGas, n(21_000), TO, n(1), new byte[0]);
		assertTrue(EthFeeGuard.validReplacement(original, replacement));
		EthTx otherNonce = EthTx.mainnet(n(8), r.maxPriorityFeePerGas,
				r.maxFeePerGas, n(21_000), TO, n(1), new byte[0]);
		assertFalse(EthFeeGuard.validReplacement(original, otherNonce));
		EthTx tipOnly = EthTx.mainnet(n(7), r.maxPriorityFeePerGas, gwei(41),
				n(21_000), TO, n(1), new byte[0]);
		assertFalse(EthFeeGuard.validReplacement(original, tipOnly));
		EthFeeGuard.Fees higher = new EthFeeGuard.Fees(gwei(9), gwei(90),
				gwei(40));
		EthFeeGuard.Fees r2 = EthFeeGuard.replacementFees(original, higher);
		assertEquals(gwei(9), r2.maxPriorityFeePerGas);
		assertEquals(gwei(90), r2.maxFeePerGas);
		EthTx zeroTip = EthTx.mainnet(n(7), n(0), gwei(40), n(21_000), TO,
				n(1), new byte[0]);
		EthFeeGuard.Fees r3 = EthFeeGuard.replacementFees(zeroTip,
				new EthFeeGuard.Fees(n(0), gwei(1), gwei(1)));
		assertTrue(r3.maxPriorityFeePerGas.signum() > 0);
	}

	@Test
	public void checkAcceptsATransaction() {
		EthTx tx = EthTx.mainnet(n(1), gwei(1), gwei(30), n(21_000), TO, n(1),
				new byte[0]);
		assertEquals(EthFeeGuard.Verdict.OK,
				EthFeeGuard.check(EthFeeGuard.GasKind.ETH_PLAIN, tx));
		List<Long> caps = Arrays.asList(
				EthFeeGuard.gasCap(EthFeeGuard.GasKind.ETH_PLAIN),
				EthFeeGuard.gasCap(EthFeeGuard.GasKind.ETH_TO_CONTRACT),
				EthFeeGuard.gasCap(EthFeeGuard.GasKind.TOKEN),
				EthFeeGuard.gasCap(EthFeeGuard.GasKind.ROUTER_DEPOSIT));
		assertEquals(Arrays.asList(21_000L, 100_000L, 120_000L, 200_000L), caps);
	}
}
