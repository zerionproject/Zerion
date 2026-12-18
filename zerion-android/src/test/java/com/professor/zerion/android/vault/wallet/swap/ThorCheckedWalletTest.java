package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;

import org.junit.Test;

import java.math.BigInteger;

import static com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit.BTC_WALLET;
import static com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit.TARGET;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorCheckedWalletTest {

	private static final BigInteger TENTH = new BigInteger("100000000000000000");
	private static final String TXID =
			"a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90";

	private interface Call {
		void run() throws Exception;
	}

	private static void reason(EthWalletException.Reason r, Call c)
			throws Exception {
		try {
			c.run();
			fail();
		} catch (EthWalletException e) {
			assertEquals(r, e.reason());
		}
	}

	private static ThorSwapService.Request toTarget(
			ThorSwapService.CheckedWallet checked, ThorSwapTestKit kit) {
		return ThorSwapService.Request.own(kit.rig.walletId(), ThorAsset.ETH,
				TENTH, TARGET, SwapAsset.of(ThorAsset.USDT), 100, checked);
	}

	private static ThorSwapService.BitcoinRequest bitcoinTo(String wallet,
			ThorSwapService.CheckedWallet checked) {
		return new ThorSwapService.BitcoinRequest(BTC_WALLET, 1_000_000L, wallet,
				SwapAsset.of(ThorAsset.ETH), 100, null, checked);
	}

	@Test
	public void anotherOwnWalletIsRefusedWithoutACheckFromTheForm()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quote(toTarget(null, kit)));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quote(new ThorSwapService.Request(
						kit.rig.walletId(), ThorAsset.ETH, TENTH, TARGET,
						ThorAsset.USDT, 100)));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quoteBitcoin(bitcoinTo(TARGET, null)));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quoteBitcoin(bitcoinTo(kit.rig.walletId(),
						null)));
		kit.stored.put("other", EthSwapRig.OWN);
		ThorSwapService.CheckedWallet other = kit.checked("other");
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quote(toTarget(other, kit)));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quoteBitcoin(bitcoinTo(TARGET, other)));
		assertEquals(0, kit.requests());

		ThorSwapService.Review r = kit.service.quote(toTarget(
				kit.checked(TARGET), kit));
		assertEquals(EthSwapRig.DEST.toLowerHex(), r.swap.destination);
		ThorSwapService.BitcoinReview b = kit.service.quoteBitcoin(
				bitcoinTo(TARGET, kit.checked(TARGET)));
		assertEquals(EthSwapRig.DEST.toLowerHex(), b.swap.destination);
	}

	@Test
	public void theWalletTheSwapIsOpenedFromUsesItsOwnCheckedAddress()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = kit.service.quote(new ThorSwapService.Request(
				kit.rig.walletId(), ThorAsset.ETH, TENTH, kit.rig.walletId(),
				ThorAsset.USDT, 100));
		assertEquals(EthSwapRig.OWN.toLowerHex(), r.swap.destination);
		kit.stored.put(kit.rig.walletId(), EthSwapRig.DEST);
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> kit.service.quote(new ThorSwapService.Request(
						kit.rig.walletId(), ThorAsset.ETH, TENTH,
						kit.rig.walletId(), ThorAsset.USDT, 100)));
	}

	@Test
	public void aWrongPasswordOrAChangedAddressIsRefused() throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		char[] wrong = "not-it".toCharArray();
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> kit.service.checkWallet(TARGET, wrong));
		assertArrayEquals(new char[wrong.length], wrong);
		char[] right = ThorTestWallets.password();
		ThorSwapService.CheckedWallet c = kit.service.checkWallet(TARGET, right);
		assertArrayEquals(new char[right.length], right);
		assertEquals(TARGET, c.walletId);
		assertFalse(c.dropped());
		kit.stored.put(TARGET, EthSwapRig.OWN);
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> kit.service.quote(toTarget(c, kit)));
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> kit.service.quoteBitcoin(bitcoinTo(TARGET, c)));
		assertEquals(0, kit.requests());
	}

	@Test
	public void theCheckIsDroppedByTheFormOnSectionCloseAndOnLock()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.CheckedWallet left = kit.checked(TARGET);
		kit.service.dropChecked(left);
		assertTrue(left.dropped());
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quote(toTarget(left, kit)));

		ThorSwapService.CheckedWallet closed = kit.checked(TARGET);
		kit.closeSection();
		assertTrue(closed.dropped());
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quote(toTarget(closed, kit)));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> kit.service.quoteBitcoin(bitcoinTo(TARGET, closed)));
		assertEquals(0, kit.requests());

		ThorSwapService.CheckedWallet locked = kit.checked(TARGET);
		kit.rig.lock();
		assertTrue(locked.dropped());
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> kit.service.checkWallet(TARGET, ThorTestWallets.password()));
	}

	@Test
	public void confirmChecksTheStoredAddressAgainBeforeSigning()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.CheckedWallet c = kit.checked(TARGET);
		ThorSwapService.Review r = kit.service.quote(toTarget(c, kit));
		kit.service.dropChecked(c);
		kit.moveOn();
		kit.stored.put(TARGET, EthSwapRig.OWN);
		char[] cred = ThorSwapTestKit.CREDENTIAL.clone();
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> kit.service.confirm(r, cred, null));
		assertArrayEquals(new char[cred.length], cred);
		assertEquals(0, kit.rig.broadcasts());
		assertNull(kit.service.pendingReview());
		assertTrue(kit.service.records(kit.rig.walletId()).isEmpty());

		kit.stored.remove(TARGET);
		ThorSwapService.Review fine = kit.service.quote(toTarget(
				kit.checked(TARGET), kit));
		kit.moveOn();
		kit.service.confirm(fine, ThorSwapTestKit.CREDENTIAL.clone(), null);
		assertEquals(1, kit.rig.broadcasts());
	}

	@Test
	public void aBitcoinDepositChecksTheStoredAddressAgainBeforeSigning()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.BitcoinReview r = kit.service.quoteBitcoin(
				bitcoinTo(TARGET, kit.checked(TARGET)));
		kit.stored.put(TARGET, EthSwapRig.OWN);
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> kit.service.recordBitcoinDeposit(r, TXID));
		assertNull(kit.service.pendingBitcoinReview());
		assertTrue(kit.service.records(TARGET).isEmpty());
	}
}
