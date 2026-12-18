package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthJournalStore;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Collections;
import java.util.EnumSet;

import static com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit.TARGET;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorHiddenTokenTest {

	private static final BigInteger TENTH = new BigInteger("100000000000000000");
	private static final String HASH =
			"1111111111111111111111111111111111111111111111111111111111111111";

	private interface Call {
		void run() throws Exception;
	}

	private static void refused(Call c) throws Exception {
		try {
			c.run();
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.TOKEN_UNAVAILABLE, e.reason());
		}
	}

	private static SwapJournal.Record record(String id, String from,
			String to, ThorAsset a, ThorAsset b, SwapJournal.Stage stage) {
		return new SwapJournal.Record(id, 1L, from, to, a, b, TENTH,
				BigInteger.ONE, BigInteger.ONE, EthSwapRig.DEST.toLowerHex(),
				"=:x", ThorFake.VAULT, ThorFake.NOW + 900,
				Collections.singletonList(HASH), stage, "");
	}

	@Test
	public void aHiddenTokenIsNeitherPaidFromNorReceivedInto() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		kit.hidden.put(TARGET, EnumSet.of(WalletBalanceCache.Asset.USDT));
		refused(() -> kit.service.quote(kit.ethToUsdt()));
		refused(() -> kit.service.quoteBitcoin(new ThorSwapService
				.BitcoinRequest("btc", 50_000L, TARGET, ThorAsset.USDT, 100)));
		kit.hidden.put(kit.rig.walletId(),
				EnumSet.of(WalletBalanceCache.Asset.DAI));
		refused(() -> kit.service.quote(new ThorSwapService.Request(
				kit.rig.walletId(), ThorAsset.DAI, TENTH, TARGET, ThorAsset.ETH,
				100)));
		assertEquals(0, kit.requests());
		kit.hidden.clear();
		assertNotNull(kit.service.quote(kit.ethToUsdt()));
	}

	@Test
	public void openSwapsToOrFromATokenAreFoundInEveryWallet()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		String own = kit.rig.walletId();
		assertTrue(ThorSwapService.openSwapAssets(kit.rig.store(), own)
				.isEmpty());
		SwapJournal j = SwapJournal.empty()
				.put(record("a", own, TARGET, ThorAsset.DAI, ThorAsset.USDT,
						SwapJournal.Stage.SENT))
				.put(record("b", own, TARGET, ThorAsset.ETH, ThorAsset.DAI,
						SwapJournal.Stage.COMPLETED))
				.put(record("c", "btc", own, ThorAsset.BTC, ThorAsset.ETH,
						SwapJournal.Stage.OBSERVED));
		kit.service.writeJournal(own, j);
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.DAI),
				ThorSwapService.openSwapAssets(kit.rig.store(), own));
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.USDT),
				ThorSwapService.openSwapAssets(kit.rig.store(), TARGET));
		kit.service.writeJournal(own, j.put(record("a", own, TARGET,
				ThorAsset.DAI, ThorAsset.USDT, SwapJournal.Stage.REFUNDED)));
		assertTrue(ThorSwapService.openSwapAssets(kit.rig.store(), own)
				.isEmpty());
		kit.rig.store().writeWalletSecret(own, EthJournalStore.SWAP_ITEM,
				new byte[] {1, 2});
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.DAI,
				WalletBalanceCache.Asset.USDT, WalletBalanceCache.Asset.USDC),
				ThorSwapService.openSwapAssets(kit.rig.store(), own));
	}

	@Test
	public void aReviewConfirmedAfterHidingIsRefusedBeforeSigning()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = kit.service.quote(kit.ethToUsdt());
		kit.moveOn();
		kit.hidden.put(TARGET, EnumSet.of(WalletBalanceCache.Asset.USDT));
		char[] cred = ThorSwapTestKit.CREDENTIAL.clone();
		refused(() -> kit.service.confirm(r, cred, null));
		assertArrayEquals(new char[cred.length], cred);
		assertEquals(0, kit.rig.broadcasts());
		assertNull(kit.service.pendingReview());
		assertTrue(kit.service.records(kit.rig.walletId()).isEmpty());

		kit.hidden.clear();
		kit.rig.tokenBalance(EthTokens.DAI, TENTH.multiply(BigInteger.TEN));
		kit.rig.allowance(EthTokens.DAI, TENTH.multiply(BigInteger.TEN));
		ThorSwapService.Review fromDai = kit.service.quote(
				new ThorSwapService.Request(kit.rig.walletId(), ThorAsset.DAI,
						TENTH, TARGET, ThorAsset.ETH, 100)
						.withChecked(kit.checked(TARGET)));
		kit.moveOn();
		kit.hidden.put(kit.rig.walletId(),
				EnumSet.of(WalletBalanceCache.Asset.DAI));
		refused(() -> kit.service.confirm(fromDai,
				ThorSwapTestKit.CREDENTIAL.clone(), null));
		assertEquals(0, kit.rig.broadcasts());
		assertTrue(kit.service.records(kit.rig.walletId()).isEmpty());
	}
}
