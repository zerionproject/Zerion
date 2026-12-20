package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthTokensTest {

	@Test
	public void pinnedContractsDecimalsAndSymbolsAreExact() {
		assertEquals("0x6B175474E89094C44Da98b954EedeAC495271d0F",
				EthTokens.DAI_CONTRACT);
		assertEquals("0xdAC17F958D2ee523a2206206994597C13D831ec7",
				EthTokens.USDT_CONTRACT);
		assertEquals("0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48",
				EthTokens.USDC_CONTRACT);
		assertEquals(EthTokens.DAI_CONTRACT,
				EthTokens.DAI.contract.toChecksumString());
		assertEquals(EthTokens.USDT_CONTRACT,
				EthTokens.USDT.contract.toChecksumString());
		assertEquals(EthTokens.USDC_CONTRACT,
				EthTokens.USDC.contract.toChecksumString());
		for (String c : Arrays.asList(EthTokens.DAI_CONTRACT,
				EthTokens.USDT_CONTRACT, EthTokens.USDC_CONTRACT)) {
			assertEquals(EthAddress.Form.CHECKSUMMED, EthAddress.form(c));
		}
		assertEquals(18, EthTokens.DAI.decimals);
		assertEquals(6, EthTokens.USDT.decimals);
		assertEquals(6, EthTokens.USDC.decimals);
		assertEquals("DAI", EthTokens.DAI.symbol);
		assertEquals("USDT", EthTokens.USDT.symbol);
		assertEquals("USDC", EthTokens.USDC.symbol);
		assertTrue(EthTokens.DAI.enabled);
		assertTrue(EthTokens.USDT.enabled);
		assertTrue(EthTokens.USDC.enabled);
		assertTrue(EthTokens.USDT.resetApprovalFirst);
		assertFalse(EthTokens.DAI.resetApprovalFirst);
		assertFalse(EthTokens.USDC.resetApprovalFirst);
		assertFalse(EthTokens.DAI.issuerControls);
		assertTrue(EthTokens.USDT.issuerControls);
		assertTrue(EthTokens.USDC.issuerControls);
		assertFalse(EthTokens.DAI.addedLater);
		assertFalse(EthTokens.USDT.addedLater);
		assertTrue(EthTokens.USDC.addedLater);
		assertEquals(Arrays.asList(EthTokens.DAI, EthTokens.USDT,
				EthTokens.USDC), EthTokens.enabled());
		assertEquals(3, EthTokens.all().size());
	}

	@Test
	public void tokensMapToTheBalanceCacheAssets() {
		assertSame(WalletBalanceCache.Asset.DAI, EthTokens.DAI.asset);
		assertSame(WalletBalanceCache.Asset.USDT, EthTokens.USDT.asset);
		assertSame(WalletBalanceCache.Asset.USDC, EthTokens.USDC.asset);
		assertSame(EthTokens.DAI, EthTokens.forAsset(WalletBalanceCache.Asset.DAI));
		assertNull(EthTokens.forAsset(WalletBalanceCache.Asset.ETH));
		assertSame(EthTokens.USDT, EthTokens.byContract(EthAddress.parse(
				EthTokens.USDT_CONTRACT.toLowerCase(java.util.Locale.ROOT))));
		for (EthTokens.Token t : EthTokens.all()) {
			assertEquals(t.asset.decimals, t.decimals);
			assertEquals(t.asset.symbol, t.symbol);
			assertTrue(EthTokens.isPinnedContract(t.contract));
		}
	}

	@Test
	public void eventTopicsArePinned() {
		assertEquals(EthTokens.TRANSFER_TOPIC_HEX,
				EthVectors.toHex(EthTokens.transferTopic()));
		assertEquals(EthTokens.APPROVAL_TOPIC_HEX,
				EthVectors.toHex(EthTokens.approvalTopic()));
		assertEquals(EthTokens.TRANSFER_TOPIC_HEX, EthVectors.toHex(
				Keccak.hash("Transfer(address,address,uint256)".getBytes())));
	}

	@Test
	public void verificationNeedsCodeDecimalsAndSymbol() {
		FakeChainSource s = new FakeChainSource();
		s.tokensOk();
		assertTrue(EthTokens.verify(EthTokens.DAI, s));
		assertTrue(EthTokens.verify(EthTokens.USDT, s));
		assertTrue(EthTokens.verify(EthTokens.USDC, s));
		s.token(EthTokens.USDC, 18, "USDC");
		assertFalse(EthTokens.verify(EthTokens.USDC, s));
		s.token(EthTokens.USDC, 6, "USDT");
		assertFalse(EthTokens.verify(EthTokens.USDC, s));
		s.token(EthTokens.USDC, 6, "USDC");
		assertTrue(EthTokens.verify(EthTokens.USDC, s));
		s.codes.remove(EthTokens.USDC.contract);
		assertFalse(EthTokens.verify(EthTokens.USDC, s));
		s.token(EthTokens.DAI, 18, "MKR");
		assertFalse(EthTokens.verify(EthTokens.DAI, s));
		s.token(EthTokens.DAI, 18, "DAI");
		s.codes.remove(EthTokens.DAI.contract);
		assertFalse(EthTokens.verify(EthTokens.DAI, s));
		s.token(EthTokens.USDT, 6, "USDT");
		s.failing.add("call");
		assertFalse(EthTokens.verify(EthTokens.USDT, s));
	}

	@Test
	public void amountsAreParsedExactlyAndNeverTruncated() {
		assertEquals(new BigInteger("1500000000000000000"),
				EthTokens.DAI.parseAmount("1.5"));
		assertEquals(BigInteger.valueOf(1), EthTokens.USDT.parseAmount("0.000001"));
		assertEquals(BigInteger.valueOf(250_000_000L),
				EthTokens.USDT.parseAmount(" 250 "));
		String[] bad = {"0.0000001", "1,5", "-1", "1e3", ".5", "01", "1.",
				"", "abc", "1.5.0"};
		for (String b : bad) {
			try {
				EthTokens.USDT.parseAmount(b);
				fail(b);
			} catch (IllegalArgumentException expected) {
			}
		}
		assertEquals("1.5", EthTokens.format(new BigInteger("1500000000000000000"), 18));
		assertEquals("0", EthTokens.format(BigInteger.ZERO, 6));
		assertEquals("100", EthTokens.format(BigInteger.valueOf(100_000_000), 6));
		assertEquals(BigInteger.valueOf(100_000), EthTokens.USDT.dustFloor());
		assertEquals(BigInteger.valueOf(100_000), EthTokens.USDC.dustFloor());
		assertEquals(BigInteger.valueOf(1_250_000),
				EthTokens.USDC.parseAmount("1.25"));
		assertEquals("1.25", EthTokens.USDC.format(
				BigInteger.valueOf(1_250_000)));
		try {
			EthTokens.USDC.parseAmount("0.0000001");
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
