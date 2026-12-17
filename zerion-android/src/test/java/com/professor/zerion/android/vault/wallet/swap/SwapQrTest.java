package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;

import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class SwapQrTest {

	private static String address(SwapChain chain, String scanned) {
		SwapQr.Result r = SwapQr.read(chain, scanned);
		assertEquals(scanned, SwapQr.Kind.ADDRESS, r.kind);
		return r.address;
	}

	private static void refused(SwapChain chain, String scanned) {
		SwapQr.Result r = SwapQr.read(chain, scanned);
		assertEquals(scanned, SwapQr.Kind.NOT_AN_ADDRESS, r.kind);
		assertNull(r.address);
	}

	private static void needsTag(SwapChain chain, String scanned) {
		SwapQr.Result r = SwapQr.read(chain, scanned);
		assertEquals(scanned, SwapQr.Kind.NEEDS_TAG, r.kind);
		assertNull(r.address);
	}

	private static String scheme(SwapChain chain) {
		return chain.schemes().get(0);
	}

	@Test
	public void aBareAddressIsAcceptedOnItsOwnChainOnly() throws Exception {
		for (SwapChain own : SwapChain.values()) {
			String a = SwapAddressKit.sample(own);
			assertEquals(a, address(own, a));
			assertEquals(a, address(own, "  " + a + "\n"));
			for (SwapChain other : SwapChain.values()) {
				if (other == own || (own.evm() && other.evm())) continue;
				refused(other, a);
			}
		}
	}

	@Test
	public void theSchemeMustBelongToTheChosenChain() throws Exception {
		for (SwapChain own : SwapChain.values()) {
			String a = SwapAddressKit.sample(own);
			for (String s : own.schemes()) {
				assertEquals(a, address(own, s + ":" + a));
				assertEquals(a, address(own,
						s.toUpperCase(Locale.ROOT) + ":" + a));
			}
			for (SwapChain other : SwapChain.values()) {
				if (other.schemes().equals(own.schemes())) continue;
				refused(own, scheme(other) + ":" + a);
				refused(other, scheme(own) + ":" + a);
			}
			refused(own, "http:" + a);
			refused(own, "https://example.org/" + a);
			refused(own, ":" + a);
			refused(own, "monero:" + a);
		}
		assertEquals(2, SwapChain.XRP.schemes().size());
		assertEquals("ripple", SwapChain.XRP.schemes().get(0));
		assertEquals("xrpl", SwapChain.XRP.schemes().get(1));
		assertEquals("thorchain", scheme(SwapChain.THOR));
		assertEquals("cosmos", scheme(SwapChain.GAIA));
		assertEquals("bitcoincash", scheme(SwapChain.BCH));
	}

	@Test
	public void theQueryIsIgnoredAndNeverRead() throws Exception {
		String btc = SwapAddressKit.sample(SwapChain.BTC);
		assertEquals(btc, address(SwapChain.BTC,
				"bitcoin:" + btc + "?amount=0.5&label=shop"));
		assertEquals(btc, address(SwapChain.BTC, "bitcoin:" + btc + "?"));
		assertEquals(btc, address(SwapChain.BTC,
				"bitcoin:" + btc + "?lightning=lnbc1&pj=https://x.example"));
		String ltc = SwapAddressKit.sample(SwapChain.LTC);
		assertEquals(ltc, address(SwapChain.LTC,
				"litecoin:" + ltc + "?amount=3"));
		refused(SwapChain.BTC, "bitcoin:?r=https://x.example/" + btc);
		refused(SwapChain.BTC, btc + "?amount=1");
		refused(SwapChain.BTC, "bitcoin:" + btc + "#frag");
		refused(SwapChain.BTC, "bitcoin://" + btc);
		refused(SwapChain.BTC, "bitcoin:" + btc + "/path");
	}

	@Test
	public void upperCaseQrFormsOfBech32AndCashAddrAreRead() throws Exception {
		String segwit = SwapAddressKit.witness("bc", 0,
				SwapAddressKit.bytes(20, 3));
		assertEquals(segwit.toUpperCase(Locale.ROOT), address(SwapChain.BTC,
				"BITCOIN:" + segwit.toUpperCase(Locale.ROOT)));
		assertEquals(segwit, SwapAddress.check(SwapChain.BTC,
				address(SwapChain.BTC,
						"BITCOIN:" + segwit.toUpperCase(Locale.ROOT))).memo);
		String cash = SwapAddressKit.sample(SwapChain.BCH);
		assertEquals(cash, address(SwapChain.BCH, "bitcoincash:" + cash));
		assertEquals(cash, SwapAddress.check(SwapChain.BCH,
				address(SwapChain.BCH, ("bitcoincash:" + cash)
						.toUpperCase(Locale.ROOT))).memo);
	}

	@Test
	public void ethereumLinksNeedTheChainIdOfTheChosenChain() throws Exception {
		String a = SwapAddressKit.sample(SwapChain.ETH);
		String checksummed = EthAddress.parse(a).toChecksumString();
		long[] ids = {1L, 56L, 43114L, 8453L};
		SwapChain[] chains = {SwapChain.ETH, SwapChain.BSC, SwapChain.AVAX,
				SwapChain.BASE};
		for (int i = 0; i < chains.length; i++) {
			assertEquals(ids[i], chains[i].evmChainId);
			assertEquals(a, address(chains[i], "ethereum:" + a));
			assertEquals(checksummed, address(chains[i],
					"ethereum:" + checksummed + "@" + ids[i]));
			assertEquals(a, address(chains[i],
					"ethereum:" + a + "@" + ids[i] + "?value=1e18"));
			for (int k = 0; k < chains.length; k++) {
				if (k == i) continue;
				refused(chains[i], "ethereum:" + a + "@" + ids[k]);
			}
			refused(chains[i], "ethereum:" + a + "@");
			refused(chains[i], "ethereum:" + a + "@0x1");
			refused(chains[i], "ethereum:" + a + "@" + ids[i] + "/transfer");
			refused(chains[i], "ethereum:" + a
					+ "/transfer?address=" + a + "&uint256=1");
			refused(chains[i], "ethereum:pay-" + a);
			refused(chains[i], "ethereum:" + a + "@" + ids[i] + "@" + ids[i]);
			refused(chains[i], "ethereum:" + a + "@99999999999999999999");
			refused(chains[i], "bsc:" + a);
			refused(chains[i], "ethereum:name.eth");
		}
		refused(SwapChain.BTC, "bitcoin:" + SwapAddressKit.sample(SwapChain.BTC)
				+ "@1");
	}

	@Test
	public void aQrThatCarriesATagOrMemoIsRefusedWithItsOwnAnswer()
			throws Exception {
		String xrp = SwapAddressKit.sample(SwapChain.XRP);
		assertEquals(xrp, address(SwapChain.XRP, "ripple:" + xrp));
		assertEquals(xrp, address(SwapChain.XRP, "xrpl:" + xrp + "?amount=5"));
		needsTag(SwapChain.XRP, "ripple:" + xrp + "?dt=12345");
		needsTag(SwapChain.XRP, "ripple:" + xrp + "?amount=5&DT=12345");
		needsTag(SwapChain.XRP, "xrpl:" + xrp + "?tag=7");
		String cosmos = SwapAddressKit.sample(SwapChain.GAIA);
		needsTag(SwapChain.GAIA, "cosmos:" + cosmos + "?memo=104857");
		needsTag(SwapChain.GAIA, "cosmos:" + cosmos + "?amount=1&memoId=9");
		assertEquals(cosmos, address(SwapChain.GAIA,
				"cosmos:" + cosmos + "?amount=1"));
		refused(SwapChain.XRP, "bitcoin:" + xrp + "?dt=1");
	}

	@Test
	public void aTagKeyHiddenByEscapesSpacesOrDashesIsStillFound()
			throws Exception {
		String xrp = SwapAddressKit.sample(SwapChain.XRP);
		String[] hidden = {"?%64t=123", "?d%74=1", "? dt=1", "?destination-tag=1",
				"?%44%54=9", "?amount=5&d%74=1", "?amount=5;dt=1",
				"?Destination_Tag=4", "?dest.tag=4", "?%6demo=x", "?m-e-m-o=x",
				"?memo%5Fid=3", "?t%61g=1", "?dt%20=1", "?%20tag=1"};
		for (String q : hidden) {
			needsTag(SwapChain.XRP, "ripple:" + xrp + q);
			needsTag(SwapChain.XRP, "xrpl:" + xrp + q);
		}
		String cosmos = SwapAddressKit.sample(SwapChain.GAIA);
		needsTag(SwapChain.GAIA, "cosmos:" + cosmos + "?%4Demo=1");
		assertEquals(xrp, address(SwapChain.XRP,
				"ripple:" + xrp + "?amount=5&label=a%20shop"));
		assertEquals(xrp, address(SwapChain.XRP,
				"ripple:" + xrp + "?a%6dount=5"));
		assertEquals(xrp, address(SwapChain.XRP, "ripple:" + xrp + "?"));
	}

	@Test
	public void anyKeyThatNamesAMemoOrATagRefusesTheCode() throws Exception {
		String xrp = SwapAddressKit.sample(SwapChain.XRP);
		String cosmos = SwapAddressKit.sample(SwapChain.GAIA);
		String btc = SwapAddressKit.sample(SwapChain.BTC);
		String[] named = {"?req-memo=1", "?memo_text=x", "?destination_memo=7",
				"?amount=5&req-memo=1", "?MemoText=x", "?x-memo-y=1",
				"?r%65q-m%65mo=1", "?mytag=1", "?tag2=1", "?payment.tag=1",
				"?Dest_Tag_Id=4", "?stage=1", "?memory=1", "?dt=1",
				"?label=a&message=b&memos=1"};
		for (String q : named) {
			needsTag(SwapChain.XRP, "ripple:" + xrp + q);
			needsTag(SwapChain.GAIA, "cosmos:" + cosmos + q);
			needsTag(SwapChain.BTC, "bitcoin:" + btc + q);
		}
		String[] plain = {"?amount=5", "?label=shop", "?message=thanks",
				"?amount=5&label=a%20shop&message=for%20you", "?dta=1", "?xdt=1",
				"?d=1&t=2", "?me=1&mo=2", "?ta=1&g=2", "?time=5", "?lightning=x"};
		for (String q : plain) {
			assertEquals(xrp, address(SwapChain.XRP, "ripple:" + xrp + q));
			assertEquals(cosmos, address(SwapChain.GAIA,
					"cosmos:" + cosmos + q));
			assertEquals(btc, address(SwapChain.BTC, "bitcoin:" + btc + q));
		}
	}

	@Test
	public void aQueryThatIsNotKeyValuePairsOrDoesNotDecodeIsRefused()
			throws Exception {
		String xrp = SwapAddressKit.sample(SwapChain.XRP);
		String[] broken = {"?dt", "?=1", "?amount=5&dt", "?amount=5&", "?&dt=1",
				"?%=1", "?%6=1", "?%zz=1", "?d%7=1", "?%25dt=1", "?d%00t=1",
				"?d%0At=1", "?d\u00e9=1", "?%ff=1", "?amount=5&&dt=1",
				"?--=1", "?%20=1"};
		for (String q : broken) {
			refused(SwapChain.XRP, "ripple:" + xrp + q);
		}
		String btc = SwapAddressKit.sample(SwapChain.BTC);
		refused(SwapChain.BTC, "bitcoin:" + btc + "?amount");
		refused(SwapChain.BTC, "bitcoin:" + btc + "?amount=1&%");
	}

	@Test
	public void damagedOrOversizedCodesAreRefused() throws Exception {
		String doge = SwapAddressKit.sample(SwapChain.DOGE);
		refused(SwapChain.DOGE, "");
		refused(SwapChain.DOGE, "dogecoin:");
		refused(SwapChain.DOGE, "dogecoin:" + doge.substring(1));
		refused(SwapChain.DOGE, "dogecoin:" + doge + doge);
		refused(SwapChain.DOGE, "dogecoin:" + doge + " " + doge);
		StringBuilder big = new StringBuilder("dogecoin:" + doge + "?x=");
		for (int i = 0; i < 1100; i++) big.append('a');
		refused(SwapChain.DOGE, big.toString());
		refused(SwapChain.DOGE, "dogecoin:dogecoin:" + doge);
		refused(SwapChain.SOL, "solana:"
				+ SwapAddressKit.sample(SwapChain.SOL) + "é");
	}
}
