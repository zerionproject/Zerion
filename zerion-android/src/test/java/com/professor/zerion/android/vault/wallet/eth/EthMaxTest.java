package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthMaxTest {

	private interface Call {
		void run() throws EthWalletException;
	}

	private static void reason(EthWalletException.Reason r, Call c) {
		try {
			c.run();
			fail("expected " + r);
		} catch (EthWalletException e) {
			assertEquals(r, e.reason());
		}
	}

	private static BigInteger maxFee(EthChainSource.Fees fees, boolean fast) {
		return fees.baseFee.shiftLeft(1).add(fast ? fees.fastTip
				: fees.normalTip);
	}

	private static BigInteger kept(BigInteger gas, EthChainSource.Fees fees,
			boolean fast) {
		BigInteger m = maxFee(fees, fast);
		return gas.multiply(m.add(m.shiftRight(2)))
				.min(EthSendPlan.TX_FEE_CAP);
	}

	@Test
	public void ethMaxIsTheBalanceLessTheWorstCaseFeeTheReviewUses()
			throws Exception {
		EthFixture f = new EthFixture();
		EthChainSource.Fees fees = f.source.fees;
		BigInteger plain = EthSendPlan.GAS_PLAIN.multiply(maxFee(fees, false));
		BigInteger max = f.wallet.maxEth(null, false, false);
		assertEquals(ETH.subtract(kept(EthSendPlan.GAS_PLAIN, fees, false)),
				max);

		EthSendPlan plan = f.wallet.prepare(f.eth(max), null, "USD");
		assertEquals(max, plan.steps().get(0).amount);
		assertEquals(plain, plan.feeCap());
		assertTrue(max.add(plan.feeCap()).compareTo(ETH) < 0);
		f.wallet.prepare(f.eth(ETH.subtract(plain)), null, "USD");
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS,
				() -> f.wallet.prepare(f.eth(ETH.subtract(plain)
						.add(BigInteger.ONE)), null, "USD"));

		assertEquals(ETH.subtract(kept(EthSendPlan.GAS_PLAIN, fees, true)),
				f.wallet.maxEth(DEST.toChecksumString(), true, false));

		f.source.codes.put(DEST, new byte[] {1});
		assertEquals(ETH.subtract(kept(EthSendPlan.GAS_ETH_CONTRACT_CAP, fees,
				false)), f.wallet.maxEth(DEST.toChecksumString(), false, false));
		f.source.codes.remove(DEST);

		assertEquals(ETH.subtract(kept(EthSendPlan.GAS_ROUTER_CAP, fees, true)),
				f.wallet.maxEth(null, false, true));
	}

	@Test
	public void aSmallFeeRiseAfterMaxStillPassesTheReview() throws Exception {
		EthFixture f = new EthFixture();
		BigInteger max = f.wallet.maxEth(null, false, false);
		EthChainSource.Fees was = f.source.fees;
		f.source.fees = new EthChainSource.Fees(
				was.baseFee.add(was.baseFee.divide(BigInteger.TEN)),
				was.normalTip, was.fastTip, false);
		assertEquals(max, f.wallet.prepare(f.eth(max), null, "USD")
				.steps().get(0).amount);
	}

	@Test
	public void aFeeRiseAfterMaxIsRefusedByTheReviewAsToday()
			throws Exception {
		EthFixture f = new EthFixture();
		BigInteger max = f.wallet.maxEth(null, false, false);
		EthChainSource.Fees was = f.source.fees;
		f.source.fees = new EthChainSource.Fees(
				was.baseFee.multiply(BigInteger.valueOf(2)), was.normalTip,
				was.fastTip, false);
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS,
				() -> f.wallet.prepare(f.eth(max), null, "USD"));
		assertTrue(f.source.broadcasts.isEmpty());
		BigInteger again = f.wallet.maxEth(null, false, false);
		assertTrue(again.compareTo(max) < 0);
		assertEquals(again, f.wallet.prepare(f.eth(again), null, "USD")
				.steps().get(0).amount);
	}

	@Test
	public void maxGivesNoAmountWithoutAFeeEstimateOrWithoutEnoughForTheFee()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.failing.add("fees");
		reason(EthWalletException.Reason.SOURCES_DISAGREE,
				() -> f.wallet.maxEth(null, false, false));
		f.source.failing.clear();
		f.source.fees = new EthChainSource.Fees(
				EthSendPlan.MAX_FEE_CAP, EthSendPlan.GWEI,
				EthSendPlan.GWEI, false);
		reason(EthWalletException.Reason.FEE_TOO_HIGH,
				() -> f.wallet.maxEth(null, false, false));

		EthFixture g = new EthFixture();
		BigInteger plain = kept(EthSendPlan.GAS_PLAIN, g.source.fees, false);
		g.source.balances.put(OWN, plain);
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS,
				() -> g.wallet.maxEth(null, false, false));
		g.source.balances.put(OWN, plain.add(BigInteger.ONE));
		assertEquals(BigInteger.ONE, g.wallet.maxEth(null, false, false));
	}

	@Test
	public void unminedSendsAreKeptOutOfMax() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan first = f.prepareEth();
		f.wallet.send(f.gate, f.gate.authorize(first, null), first);
		BigInteger pending = first.steps().get(0).amount.add(first.feeCap());
		BigInteger plain = EthSendPlan.GAS_PLAIN.multiply(
				maxFee(f.source.fees, false));
		BigInteger max = f.wallet.maxEth(null, false, false);
		assertEquals(ETH.subtract(pending).subtract(kept(EthSendPlan.GAS_PLAIN,
				f.source.fees, false)), max);
		f.wallet.prepare(f.eth(max), null, "USD");
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS,
				() -> f.wallet.prepare(f.eth(ETH.subtract(pending)
						.subtract(plain).add(BigInteger.ONE)), null, "USD"));
	}
}
