package com.professor.zerion.android.vault.wallet.swap;

import org.junit.Test;

import java.math.BigInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class ThorCompiledSizeCapTest {

	private static final String ETH_DEST =
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed";
	private static final String BTC_DEST =
			"bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4";
	private static final BigInteger E8 = BigInteger.valueOf(100_000_000L);

	private final ThorFake net = new ThorFake();

	private void bothSay(ThorAsset asset, String price) {
		net.a.poolPrice.put(asset.pool(), price);
		net.b.poolPrice.put(asset.pool(), price);
	}

	private static ThorClient.QuoteRequest request(ThorAsset from,
			ThorAsset to, BigInteger amount1e8) {
		return new ThorClient.QuoteRequest(from, to, amount1e8,
				to == ThorAsset.BTC ? BTC_DEST : ETH_DEST, 100,
				ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN, from));
	}

	private void ready(ThorClient.QuoteRequest r) throws SwapException {
		ThorCrossCheck.ready(r, net.snapshot(ThorFake.A, null, true),
				net.snapshot(ThorFake.B, null, true));
	}

	private void tooLarge(ThorClient.QuoteRequest r) {
		try {
			ready(r);
			fail("the compiled cap must hold whatever the endpoints say");
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.SIZE_LIMIT, e.reason());
		}
	}

	@Test
	public void theCompiledCapsAreInCoinUnits() {
		assertEquals(BigInteger.valueOf(25_000_000L),
				ThorCrossCheck.coinLimit1e8(ThorAsset.BTC));
		assertEquals(E8.multiply(BigInteger.valueOf(5)),
				ThorCrossCheck.coinLimit1e8(ThorAsset.ETH));
		for (ThorAsset stable : new ThorAsset[] {ThorAsset.DAI,
				ThorAsset.USDT, ThorAsset.USDC}) {
			assertEquals(E8.multiply(BigInteger.valueOf(5_500)),
					ThorCrossCheck.coinLimit1e8(stable));
		}
	}

	@Test
	public void twoEndpointsThatUnderstateThePriceOfEtherCannotLiftTheCap()
			throws Exception {
		bothSay(ThorAsset.ETH, "10000000000");
		BigInteger cap = ThorCrossCheck.SIZE_LIMIT_ETH_1E8;
		ready(request(ThorAsset.ETH, ThorAsset.USDT, cap));
		tooLarge(request(ThorAsset.ETH, ThorAsset.USDT,
				cap.add(BigInteger.ONE)));
		tooLarge(request(ThorAsset.ETH, ThorAsset.USDT,
				E8.multiply(BigInteger.valueOf(40))));
	}

	@Test
	public void twoEndpointsThatUnderstateThePriceOfBitcoinCannotLiftTheCap()
			throws Exception {
		bothSay(ThorAsset.BTC, "100000000000");
		BigInteger cap = ThorCrossCheck.SIZE_LIMIT_BTC_1E8;
		ready(request(ThorAsset.BTC, ThorAsset.ETH, cap));
		tooLarge(request(ThorAsset.BTC, ThorAsset.ETH,
				cap.add(BigInteger.ONE)));
	}

	@Test
	public void twoEndpointsThatUnderstateAStablecoinCannotLiftTheCap()
			throws Exception {
		bothSay(ThorAsset.USDT, "50000000");
		BigInteger cap = ThorCrossCheck.SIZE_LIMIT_STABLE_1E8;
		ready(request(ThorAsset.USDT, ThorAsset.ETH, cap));
		tooLarge(request(ThorAsset.USDT, ThorAsset.ETH,
				cap.add(BigInteger.ONE)));
	}

	@Test
	public void theValueLimitStillHoldsBelowTheCompiledCap() throws Exception {
		ready(request(ThorAsset.ETH, ThorAsset.USDT,
				BigInteger.valueOf(160_000_000L)));
		tooLarge(request(ThorAsset.ETH, ThorAsset.USDT,
				BigInteger.valueOf(200_000_000L)));
	}
}
