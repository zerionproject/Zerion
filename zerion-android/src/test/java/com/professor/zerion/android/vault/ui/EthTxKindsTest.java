package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthUiProbe;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthTxKindsTest {

	private static final EthAddress ROUTER =
			EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
	private static final BigInteger ETH =
			new BigInteger("1000000000000000000");
	private static final BigInteger FEE =
			BigInteger.valueOf(21_000L * 1_000_000_000L);
	private static final WalletBalanceCache.Asset ETHER =
			WalletBalanceCache.Asset.ETH;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;

	private final Context ctx = ApplicationProvider.getApplicationContext();

	private static byte[] hash(int fill) {
		byte[] h = new byte[32];
		Arrays.fill(h, (byte) fill);
		return h;
	}

	private static WalletTxDates dates() {
		WalletTxDates.Tracker t = new WalletTxDates.Tracker();
		assertTrue(t.load(t.generation(), Collections.<Long, Long>emptyMap(),
				Collections.<String, Long>emptyMap(),
				Collections.<Long>emptySet()));
		return t.snapshot();
	}

	private static EthUiProbe.Row own(EthJournal.Kind kind,
			WalletBalanceCache.Asset asset, BigInteger amount) {
		return new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.OUT).kind(kind)
				.asset(asset).amount(amount).counterparty(ROUTER)
				.hash(hash(7)).createdAt(1_765_800_000_000L);
	}

	private WalletTxView view(EthUiProbe.Row row) {
		return EthTxViews.of(ctx, row.build(), dates());
	}

	private String text(int id, Object... args) {
		return ctx.getString(id, args);
	}

	@Test
	public void aTokenApprovalIsNamedAndNotShownAsAPayment() {
		BigInteger hundred = ETH.multiply(BigInteger.valueOf(100));
		WalletTxView v = view(own(EthJournal.Kind.APPROVE, DAI, hundred)
				.state(EthJournal.State.CONFIRMED).block(100).head(120)
				.feePaid(FEE));
		assertEquals("100 DAI", v.headline);
		assertEquals("100 DAI", v.amount);
		assertEquals(text(R.string.wt9_tx_kind_state,
				text(R.string.wt9_tx_kind_approval),
				text(R.string.eth_state_confirmed)), v.listStatus);
		assertEquals(text(R.string.eth_state_confirmed), v.status);
		assertEquals(text(R.string.eth_state_confirmed), v.pill);
		assertEquals(WalletTxView.Tone.GOOD, v.pillTone);
		assertEquals(text(R.string.wtx_amount_and_state,
				text(R.string.wt9_tx_kind_approval), "100 DAI"), v.spoken);
		assertTrue(v.notes.contains(text(R.string.wt9_tx_approval_note)));
		assertEquals(EthText.amount(ETHER, FEE), v.fee);
		assertEquals(EthText.amount(ETHER, FEE), v.total);
		assertEquals(WalletTxView.Group.HISTORY, v.group);

		WalletTxView reset = view(own(EthJournal.Kind.APPROVE, USDT,
				BigInteger.ZERO).state(EthJournal.State.SENT));
		assertEquals("0 USDT", reset.headline);
		assertTrue(reset.listStatus.startsWith(
				text(R.string.wt9_tx_kind_approval)));
		assertTrue(reset.pending());
		assertNull(reset.total);
	}

	@Test
	public void aSwapDepositIsNamedAndConfirmedOnceItIsInABlock() {
		BigInteger half = ETH.divide(BigInteger.valueOf(2));
		WalletTxView v = view(own(EthJournal.Kind.ROUTER_DEPOSIT, ETHER, half)
				.state(EthJournal.State.CONFIRMED)
				.outcome(EthJournal.Outcome.UNCLEAR).block(100).head(120)
				.feePaid(FEE));
		assertEquals("-0.5 ETH", v.headline);
		assertEquals(text(R.string.eth_state_confirmed), v.pill);
		assertEquals(WalletTxView.Tone.GOOD, v.pillTone);
		assertEquals(text(R.string.wt9_tx_kind_state,
				text(R.string.wt9_tx_kind_deposit),
				text(R.string.eth_state_confirmed)), v.listStatus);
		assertEquals(EthText.amount(ETHER, half.add(FEE)), v.total);
		assertTrue(v.notes.contains(text(R.string.wt9_tx_deposit_note)));

		WalletTxView fresh = view(own(EthJournal.Kind.ROUTER_DEPOSIT, DAI,
				ETH.multiply(BigInteger.valueOf(25)))
				.state(EthJournal.State.INCLUDED)
				.outcome(EthJournal.Outcome.UNCLEAR).block(119).head(120)
				.feePaid(FEE));
		assertEquals("-25 DAI", fresh.headline);
		assertEquals(text(R.string.wtx_pill_confirming), fresh.pill);
		assertEquals(text(R.string.wtx_total_two, "25 DAI",
				EthText.amount(ETHER, FEE)), fresh.total);

		WalletTxView failed = view(own(EthJournal.Kind.ROUTER_DEPOSIT, ETHER,
				half).state(EthJournal.State.FAILED_ONCHAIN)
				.outcome(EthJournal.Outcome.FAILED).block(100).head(120)
				.feePaid(FEE));
		assertEquals("0.5 ETH", failed.headline);
		assertEquals(text(R.string.wallet_tx_state_failed), failed.pill);
		assertEquals(WalletTxView.Tone.BAD, failed.pillTone);
		assertEquals(EthText.amount(ETHER, FEE), failed.total);

		WalletTxView waiting = view(own(EthJournal.Kind.ROUTER_DEPOSIT, ETHER,
				half).state(EthJournal.State.SENT)
				.outcome(EthJournal.Outcome.UNCLEAR));
		assertTrue(waiting.pending());
		assertEquals(text(R.string.wtx_pill_pending), waiting.pill);
	}

	@Test
	public void aTokenSendWithoutItsTransferStaysNotClear() {
		WalletTxView v = view(own(EthJournal.Kind.TOKEN_TRANSFER, USDT,
				BigInteger.valueOf(7_000_000))
				.state(EthJournal.State.CONFIRMED)
				.outcome(EthJournal.Outcome.UNCLEAR).block(100).head(120)
				.feePaid(FEE));
		assertEquals(text(R.string.wtx_pill_unclear), v.pill);
		assertEquals(WalletTxView.Tone.WARN, v.pillTone);
		assertEquals(text(R.string.eth_state_unclear), v.listStatus);
		assertNull(v.total);
		assertEquals("-7 USDT", v.headline);
	}

	@Test
	public void aCancellationIsNamedAndCostsOnlyItsFee() {
		WalletTxView v = view(own(EthJournal.Kind.CANCEL, ETHER,
				BigInteger.ZERO).state(EthJournal.State.FINAL).block(100)
				.head(200).feePaid(FEE));
		assertEquals("0 ETH", v.headline);
		assertEquals(text(R.string.wt9_tx_kind_state,
				text(R.string.wt9_tx_kind_cancel),
				text(R.string.eth_state_final)), v.listStatus);
		assertTrue(v.notes.contains(text(R.string.wt9_tx_cancel_note)));
		assertEquals(EthText.amount(ETHER, FEE), v.total);
	}

	@Test
	public void plainSendsAndReceiptsKeepTheirWording() {
		WalletTxView sent = view(own(EthJournal.Kind.ETH_TRANSFER, ETHER, ETH)
				.state(EthJournal.State.CONFIRMED).block(100).head(120)
				.feePaid(FEE));
		assertEquals("-1 ETH", sent.headline);
		assertEquals(text(R.string.eth_state_confirmed), sent.listStatus);
		assertEquals(EthText.amount(ETHER, ETH.add(FEE)), sent.total);
		assertTrue(sent.notes.isEmpty());

		WalletTxView in = view(new EthUiProbe.Row().asset(USDT)
				.amount(BigInteger.valueOf(12_340_000)).counterparty(ROUTER)
				.hash(hash(8)).block(100).head(120).logIndex(3));
		assertEquals("+12.34 USDT", in.headline);
		assertTrue(in.received);
		assertFalse(in.pending());
		assertEquals(text(R.string.eth_history_received), in.listStatus);
		assertTrue(in.notes.isEmpty());
	}
}
