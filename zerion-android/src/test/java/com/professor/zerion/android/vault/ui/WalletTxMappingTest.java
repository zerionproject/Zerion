package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcUiProbe;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthPendingTracker;
import com.professor.zerion.android.vault.wallet.eth.EthUiProbe;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.xmr.XmrTxInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletTxMappingTest {

	private static final String TXID =
			"4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b";
	private static final String DEST =
			"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu";
	private static final long NOW = 1_765_800_000_000L;
	private static final EthAddress PEER =
			EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
	private static final BigInteger ETH =
			new BigInteger("1000000000000000000");
	private static final BigInteger GWEI = BigInteger.valueOf(1_000_000_000L);

	private final Context ctx = ApplicationProvider.getApplicationContext();

	private String text(int id, Object... args) {
		return ctx.getString(id, args);
	}

	private static WalletTxDates dates(Map<Long, Long> blocks,
			Map<String, Long> seen) {
		WalletTxDates.Tracker t = new WalletTxDates.Tracker();
		t.load(blocks, seen);
		return t.snapshot();
	}

	private static WalletTxDates blockAt(long block, long seconds) {
		return dates(Collections.singletonMap(block, seconds),
				Collections.emptyMap());
	}

	private static byte[] hash(int fill) {
		byte[] h = new byte[32];
		Arrays.fill(h, (byte) fill);
		return h;
	}

	@Test
	public void aConfirmedBitcoinReceiptShowsItsBlockTimeAndTheSenderPaysTheFee() {
		WalletTxView v = BtcTxViews.of(ctx, BtcUiProbe.row(TXID, 800000, 5000,
						3, BtcWallet.STATE_CONFIRMED),
				blockAt(800000, 1_700_000_000L), NOW);
		assertEquals(WalletCoin.BTC, v.coin);
		assertEquals(TXID, v.key);
		assertTrue(v.received);
		assertEquals(WalletTxView.Group.HISTORY, v.group);
		assertEquals("+" + BtcAmountText.formatBtc(5000), v.headline);
		assertEquals(BtcAmountText.formatBtc(5000), v.amount);
		assertEquals(WalletTxView.dateTime(1_700_000_000_000L), v.date);
		assertEquals(-1L, v.dateBlock);
		assertEquals(text(R.string.wtx_fee_by_sender), v.fee);
		assertEquals(Collections.singletonList(TXID), v.txids);
		assertEquals(text(R.string.wallet_xmr_tx_state_confirmed), v.pill);
		assertEquals(v.pill, v.status);
		assertEquals(WalletTxView.Tone.GOOD, v.statusTone);
		assertEquals(text(R.string.wallet_confirmations, 3), v.listStatus);
		assertEquals("3", v.confirmations);
		assertEquals("800000", v.block);
		assertNull(v.total);
		assertTrue(v.notes.isEmpty());
		assertEquals(EnumSet.of(WalletTxView.Action.VIEW_ON_MEMPOOL),
				v.actions);
	}

	@Test
	public void anUnconfirmedBitcoinReceiptIsPendingWithItsFirstSeenTime() {
		WalletTxView v = BtcTxViews.of(ctx, BtcUiProbe.row(TXID, 0, 5000, 0,
						BtcWallet.STATE_PENDING),
				dates(Collections.emptyMap(),
						Collections.singletonMap(TXID, NOW - 60_000L)), NOW);
		assertTrue(v.pending());
		assertTrue(v.received);
		assertEquals(text(R.string.eth_state_pending), v.listStatus);
		assertEquals(v.listStatus, v.pill);
		assertEquals(v.listStatus, v.status);
		assertEquals(WalletTxView.Tone.PLAIN, v.statusTone);
		assertEquals(WalletTxView.dateTime(NOW - 60_000L), v.date);
		assertNull(v.confirmations);
		assertNull(v.block);
		assertTrue(v.notes.isEmpty());
		WalletTxView unseen = BtcTxViews.of(ctx, BtcUiProbe.row(TXID, 0, 5000,
				0, BtcWallet.STATE_PENDING), WalletTxDates.NONE, NOW);
		assertEquals(text(R.string.wtx_not_known_yet), unseen.date);
	}

	@Test
	public void aBitcoinPaymentShowsFeeAddressAndTotalWhenTheFeeIsKnown() {
		WalletTxView v = BtcTxViews.of(ctx, BtcUiProbe.row(TXID, 800000,
				-41000, 6, BtcWallet.STATE_CONFIRMED, 1000, NOW - 5_000L,
				DEST), blockAt(800000, 1_700_000_000L), NOW);
		assertFalse(v.received);
		assertEquals("-" + BtcAmountText.formatBtc(40000), v.headline);
		assertEquals(BtcAmountText.formatBtc(40000), v.amount);
		assertEquals(BtcAmountText.formatBtc(1000), v.fee);
		assertEquals(BtcAmountText.formatBtc(41000), v.total);
		assertEquals(WalletTxView.Party.TO, v.party);
		assertEquals(1, v.addresses.size());
		assertEquals(DEST, v.addresses.get(0).shown);
		assertEquals(DEST, v.addresses.get(0).copied);
		assertEquals(WalletTxView.dateTime(1_700_000_000_000L), v.date);
		assertTrue(v.notes.isEmpty());
	}

	@Test
	public void aBitcoinPaymentWithAnUnknownFeeSaysSoAndShowsNoTotal() {
		WalletTxView v = BtcTxViews.of(ctx, BtcUiProbe.row(TXID, 800000,
				-41000, 6, BtcWallet.STATE_CONFIRMED), WalletTxDates.NONE,
				NOW);
		assertEquals(text(R.string.wtx_fee_unknown), v.fee);
		assertEquals(BtcAmountText.formatBtc(41000), v.amount);
		assertNull(v.total);
		assertEquals(WalletTxView.Party.NONE, v.party);
		assertEquals(800000L, v.dateBlock);
		assertEquals(text(R.string.wtx_not_known_yet), v.date);
		WalletTxDates.Tracker t = new WalletTxDates.Tracker();
		assertTrue(t.begin(800000));
		WalletTxView reading = BtcTxViews.of(ctx, BtcUiProbe.row(TXID, 800000,
				-41000, 6, BtcWallet.STATE_CONFIRMED), t.snapshot(), NOW);
		assertEquals(text(R.string.wtx_date_reading), reading.date);
		WalletTxView unknown = BtcTxViews.of(ctx,
				BtcUiProbe.unknownNet(TXID, 800000, 2), WalletTxDates.NONE,
				NOW);
		assertEquals(text(R.string.wtx_fee_unknown), unknown.amount);
		assertEquals(unknown.amount, unknown.headline);
	}

	@Test
	public void bitcoinPaymentsBeingSentArePendingAndHoldCoins() {
		WalletTxView sending = BtcTxViews.of(ctx, BtcUiProbe.waiting(TXID,
				-41000, BtcWallet.STATE_BROADCASTING, NOW, false, NOW),
				WalletTxDates.NONE, NOW);
		assertTrue(sending.pending());
		assertEquals(text(R.string.wallet_tx_state_broadcasting),
				sending.listStatus);
		assertEquals(WalletTxView.Tone.WARN, sending.statusTone);
		assertEquals(Collections.singletonList(
				text(R.string.uw7_coins_held)), sending.notes);
		assertEquals(WalletTxView.dateTime(NOW), sending.date);
		WalletTxView maybe = BtcTxViews.of(ctx, BtcUiProbe.waiting(TXID,
				-41000, BtcWallet.STATE_POSSIBLY_SENT, NOW, true, NOW),
				WalletTxDates.NONE, NOW);
		assertTrue(maybe.pending());
		assertEquals(text(R.string.wallet_tx_state_possibly_sent),
				maybe.status);
		assertEquals(WalletTxView.Tone.WARN, maybe.pillTone);
	}

	@Test
	public void aFailedBitcoinPaymentLeavesPendingAndHoldsNothing() {
		WalletTxView v = BtcTxViews.of(ctx, BtcUiProbe.waiting(TXID, -41000,
				BtcWallet.STATE_FAILED, 0L, false, NOW), WalletTxDates.NONE,
				NOW);
		assertFalse(v.pending());
		assertEquals(text(R.string.wallet_tx_state_failed), v.status);
		assertEquals(WalletTxView.Tone.BAD, v.statusTone);
		assertTrue(v.notes.isEmpty());
	}

	@Test
	public void stopWaitingIsOfferedOnlyAfterTheWaitAndOnlyWhenAllowed() {
		long since = NOW - BtcWallet.STOP_WAITING_AFTER_MS;
		WalletTxView ready = BtcTxViews.of(ctx, BtcUiProbe.waiting(TXID,
				-41000, BtcWallet.STATE_POSSIBLY_SENT, since, true, since),
				WalletTxDates.NONE, NOW);
		assertEquals(EnumSet.of(WalletTxView.Action.VIEW_ON_MEMPOOL,
				WalletTxView.Action.STOP_WAITING), ready.actions);
		WalletTxView early = BtcTxViews.of(ctx, BtcUiProbe.waiting(TXID,
				-41000, BtcWallet.STATE_POSSIBLY_SENT, since + 1, true,
				since), WalletTxDates.NONE, NOW);
		assertEquals(EnumSet.of(WalletTxView.Action.VIEW_ON_MEMPOOL),
				early.actions);
		WalletTxView refused = BtcTxViews.of(ctx, BtcUiProbe.waiting(TXID,
				-41000, BtcWallet.STATE_POSSIBLY_SENT, since, false, since),
				WalletTxDates.NONE, NOW);
		assertFalse(refused.actions.contains(
				WalletTxView.Action.STOP_WAITING));
	}

	private static XmrTxInfo monero(int direction, long amount, long fee,
			long height, long time, long confirmations, int pending,
			int failed) {
		XmrTxInfo tx = XmrTxInfo.parse(TXID + "," + direction + "," + amount
				+ "," + fee + "," + height + "," + time + "," + confirmations
				+ ",0," + pending + "," + failed);
		if (tx == null) throw new AssertionError();
		return tx;
	}

	@Test
	public void aConfirmedMoneroReceiptGoesToHistoryWithItsBlock() {
		WalletTxView v = XmrTxViews.of(ctx, monero(0, 1_500_000_000_000L, 0,
				3_200_000, 1_700_000_000L, 12, 0, 0));
		assertEquals(WalletCoin.XMR, v.coin);
		assertTrue(v.received);
		assertFalse(v.pending());
		assertEquals("+1.5000 XMR", v.headline);
		assertEquals("1.5000 XMR", v.amount);
		assertEquals(WalletTxView.dateTime(1_700_000_000_000L), v.date);
		assertEquals(text(R.string.wtx_fee_by_sender), v.fee);
		assertEquals(Collections.singletonList(TXID), v.txids);
		assertEquals(text(R.string.wallet_confirmations, 12L), v.listStatus);
		assertEquals(text(R.string.wallet_xmr_tx_state_confirmed), v.status);
		assertEquals("12", v.confirmations);
		assertEquals("3200000", v.block);
		assertNull(v.total);
		assertTrue(v.actions.isEmpty());
	}

	@Test
	public void aMoneroLineMarkedPendingIsPendingInBothDirections() {
		WalletTxView in = XmrTxViews.of(ctx, monero(0, 2_000_000_000_000L, 0,
				0, 1_700_000_000L, 0, 1, 0));
		assertTrue(in.received);
		assertTrue(in.pending());
		assertEquals(text(R.string.eth_state_pending), in.listStatus);
		assertEquals(in.listStatus, in.pill);
		assertEquals(in.listStatus, in.status);
		assertNull(in.confirmations);
		WalletTxView out = XmrTxViews.of(ctx, monero(1, 2_000_000_000_000L,
				30_000_000L, 0, 1_700_000_000L, 0, 1, 0));
		assertFalse(out.received);
		assertTrue(out.pending());
		assertEquals("0.00003 XMR", out.fee);
		assertEquals("2.00003 XMR", out.total);
	}

	@Test
	public void aMoneroPaymentFromTheJournalIsPendingAndAnUnresolvedOneWarns() {
		WalletTxView own = XmrTxViews.of(ctx, XmrTxInfo.pendingOutgoing(TXID,
				1_000_000_000_000L, 40_000_000L, 1_700_000_000L));
		assertTrue(own.pending());
		assertEquals(WalletTxView.Tone.PLAIN, own.statusTone);
		assertTrue(own.notes.isEmpty());
		WalletTxView unsure = XmrTxViews.of(ctx, XmrTxInfo.pendingOutgoing(
				TXID, 1_000_000_000_000L, 40_000_000L, 1_700_000_000L, true));
		assertTrue(unsure.pending());
		assertEquals(text(R.string.wallet_xmr_tx_state_unresolved),
				unsure.status);
		assertEquals(WalletTxView.Tone.WARN, unsure.statusTone);
		assertEquals(Collections.singletonList(text(
				R.string.wallet_xmr_send_unresolved_body)), unsure.notes);
	}

	@Test
	public void aFailedMoneroPaymentIsNotPendingAndAnUnknownFeeSaysSo() {
		WalletTxView v = XmrTxViews.of(ctx, monero(1, 1_000_000_000_000L, 0,
				0, 0, 0, 1, 1));
		assertFalse(v.pending());
		assertEquals(text(R.string.wallet_xmr_tx_state_failed), v.status);
		assertEquals(WalletTxView.Tone.BAD, v.statusTone);
		assertEquals(text(R.string.wtx_fee_unknown), v.fee);
		assertEquals(text(R.string.wtx_not_known_yet), v.date);
		assertNull(v.total);
	}

	private static EthUiProbe.Row received() {
		return new EthUiProbe.Row().amount(ETH).counterparty(PEER);
	}

	private static EthUiProbe.Row own(EthJournal.State state) {
		return new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.OUT).amount(ETH)
				.counterparty(PEER).hash(hash(7)).state(state)
				.createdAt(NOW - 90_000L).feeCap(GWEI.multiply(
						BigInteger.valueOf(630_000)));
	}

	private WalletTxView eth(EthUiProbe.Row row) {
		return EthTxViews.of(ctx, row.build(), WalletTxDates.NONE);
	}

	@Test
	public void aPlainEthReceiptHasNoTransactionIdAndSaysWhy() {
		WalletTxView v = EthTxViews.of(ctx, new EthUiProbe.Row().amount(ETH)
				.blocks(880, 900).head(1000).build(),
				blockAt(900, 1_700_000_000L));
		assertEquals(WalletCoin.ETH, v.coin);
		assertTrue(v.received);
		assertFalse(v.pending());
		assertTrue(v.txids.isEmpty());
		assertEquals(text(R.string.wtx_txid_plain_eth), v.txidNote);
		assertEquals("", v.listId);
		assertEquals(text(R.string.wtx_fee_by_sender), v.fee);
		assertEquals(text(R.string.wtx_block_range, "880", "900"), v.block);
		assertEquals(text(R.string.wtx_date_no_later,
				WalletTxView.dateTime(1_700_000_000_000L)), v.date);
		assertNull(v.confirmations);
		assertEquals(text(R.string.eth_history_received), v.status);
		assertEquals(WalletTxView.Tone.GOOD, v.statusTone);
		assertEquals(WalletTxView.Party.NONE, v.party);
		assertTrue(v.actions.isEmpty());
	}

	@Test
	public void aTokenReceiptShowsItsIdSenderAndBlockTime() {
		WalletTxView v = EthTxViews.of(ctx, received()
				.asset(WalletBalanceCache.Asset.USDT)
				.amount(BigInteger.valueOf(7_000_000)).hash(hash(3))
				.block(900).head(1000).blockTime(1_700_000_100L).build(),
				WalletTxDates.NONE);
		assertEquals(Collections.singletonList(EthText.hash(hash(3))),
				v.txids);
		assertEquals(EthText.amount(WalletBalanceCache.Asset.USDT,
				BigInteger.valueOf(7_000_000)), v.amount);
		assertEquals(WalletTxView.dateTime(1_700_000_100_000L), v.date);
		assertEquals(-1L, v.dateBlock);
		assertEquals("900", v.block);
		assertEquals("101", v.confirmations);
		assertEquals(WalletTxView.Party.FROM, v.party);
		assertEquals(EthText.grouped(PEER), v.addresses.get(0).shown);
		assertEquals(PEER.toChecksumString(), v.addresses.get(0).copied);
		assertFalse(v.pending());
	}

	@Test
	public void aReceiptInABlockCountsUpToTheSameTargetTheWalletUses() {
		assertEquals(12, EthPendingTracker.CONFIRMATIONS);
		WalletTxView v = eth(received().hash(hash(3)).block(996).head(1000)
				.confirming());
		assertTrue(v.pending());
		String progress = text(R.string.wtx_in_block_progress, 5, 12);
		assertEquals(progress, v.listStatus);
		assertEquals(progress, v.pill);
		assertEquals(progress, v.status);
		assertEquals("5", v.confirmations);
		assertEquals(996L, v.dateBlock);
		assertEquals(text(R.string.wtx_not_known_yet), v.date);
		WalletTxView headless = eth(received().hash(hash(3)).block(996)
				.confirming());
		assertTrue(headless.pending());
		assertEquals(text(R.string.eth_history_receiving),
				headless.listStatus);
		WalletTxView looking = eth(new EthUiProbe.Row().amount(ETH)
				.blocks(990, 1000).provisional());
		assertTrue(looking.pending());
		assertEquals(text(R.string.eth_wux_received_looking_up),
				looking.status);
	}

	@Test
	public void ownEthPaymentsNotYetInABlockArePendingWithTheirFeeLimit() {
		String cap = EthText.amount(WalletBalanceCache.Asset.ETH,
				GWEI.multiply(BigInteger.valueOf(630_000)));
		for (EthJournal.State s : new EthJournal.State[] {
				EthJournal.State.SIGNED, EthJournal.State.SENT,
				EthJournal.State.POSSIBLY_SENT}) {
			WalletTxView v = eth(own(s));
			assertTrue(s.name(), v.pending());
			assertFalse(v.received);
			assertEquals(text(R.string.wtx_fee_up_to, cap), v.fee);
			assertNull(v.total);
			assertEquals(WalletTxView.dateTime(NOW - 90_000L), v.date);
			assertEquals(-1L, v.dateBlock);
			assertEquals(WalletTxView.Party.TO, v.party);
		}
		assertEquals(text(R.string.eth_state_pending),
				eth(own(EthJournal.State.SENT)).listStatus);
		WalletTxView maybe = eth(own(EthJournal.State.POSSIBLY_SENT));
		assertEquals(WalletTxView.Tone.WARN, maybe.statusTone);
		assertEquals(Collections.singletonList(text(
				R.string.eth_tx_possibly_note)), maybe.notes);
		WalletTxView stuck = eth(own(EthJournal.State.SENT).stuck()
				.replaceable());
		assertTrue(stuck.pending());
		assertEquals(text(R.string.eth_state_stuck), stuck.status);
		assertEquals(Collections.singletonList(text(
				R.string.eth_tx_stuck_note)), stuck.notes);
		assertEquals(EnumSet.of(WalletTxView.Action.SPEED_UP,
				WalletTxView.Action.CANCEL_SEND), stuck.actions);
		assertTrue(eth(own(EthJournal.State.SENT)).actions.isEmpty());
	}

	@Test
	public void aMinedOwnEthPaymentShowsTheFeeItPaidAndTheTotal() {
		BigInteger paid = GWEI.multiply(BigInteger.valueOf(420_000));
		WalletTxView v = eth(own(EthJournal.State.CONFIRMED).feePaid(paid)
				.block(900).head(1000));
		assertFalse(v.pending());
		assertEquals(EthText.amount(WalletBalanceCache.Asset.ETH, paid),
				v.fee);
		assertEquals(EthText.amount(WalletBalanceCache.Asset.ETH,
				ETH.add(paid)), v.total);
		assertEquals(text(R.string.eth_state_confirmed), v.status);
		assertEquals(WalletTxView.Tone.GOOD, v.statusTone);
		assertEquals("101", v.confirmations);
		assertEquals(900L, v.dateBlock);
		assertEquals(WalletTxView.dateTime(NOW - 90_000L), v.date);
		WalletTxView dated = EthTxViews.of(ctx,
				own(EthJournal.State.CONFIRMED).feePaid(paid).block(900)
						.head(1000).build(), blockAt(900, 1_700_000_000L));
		assertEquals(WalletTxView.dateTime(1_700_000_000_000L), dated.date);
		assertEquals(-1L, dated.dateBlock);
		WalletTxDates.Tracker reading = new WalletTxDates.Tracker();
		assertTrue(reading.begin(900));
		assertEquals(text(R.string.wtx_date_reading), EthTxViews.of(ctx,
				own(EthJournal.State.CONFIRMED).feePaid(paid).block(900)
						.head(1000).build(), reading.snapshot()).date);
		WalletTxView token = eth(own(EthJournal.State.FINAL).feePaid(paid)
				.asset(WalletBalanceCache.Asset.USDT)
				.amount(BigInteger.valueOf(7_000_000)));
		assertEquals(text(R.string.wtx_total_two, EthText.amount(
				WalletBalanceCache.Asset.USDT,
				BigInteger.valueOf(7_000_000)), EthText.amount(
				WalletBalanceCache.Asset.ETH, paid)), token.total);
		WalletTxView included = eth(own(EthJournal.State.INCLUDED));
		assertFalse(included.pending());
		assertEquals(text(R.string.eth_state_included), included.status);
	}

	@Test
	public void ethPaymentsThatNeverLeftOrFailedAreHistoryWithTheRightFee() {
		BigInteger paid = GWEI.multiply(BigInteger.valueOf(420_000));
		WalletTxView failed = eth(own(EthJournal.State.FAILED_ONCHAIN)
				.outcome(EthJournal.Outcome.FAILED).feePaid(paid));
		assertFalse(failed.pending());
		assertEquals(text(R.string.eth_state_failed), failed.status);
		assertEquals(WalletTxView.Tone.BAD, failed.statusTone);
		assertEquals(EthText.amount(WalletBalanceCache.Asset.ETH, paid),
				failed.fee);
		Map<EthJournal.State, Integer> labels = new HashMap<>();
		labels.put(EthJournal.State.REPLACED, R.string.eth_state_replaced);
		labels.put(EthJournal.State.DROPPED, R.string.eth_state_dropped);
		labels.put(EthJournal.State.NOT_SENT, R.string.eth_state_not_sent);
		for (Map.Entry<EthJournal.State, Integer> e : labels.entrySet()) {
			WalletTxView v = eth(own(e.getKey()));
			assertFalse(e.getKey().name(), v.pending());
			assertEquals(text(e.getValue()), v.status);
			assertEquals(text(R.string.wtx_fee_none), v.fee);
			assertNull(v.total);
			assertTrue(v.actions.isEmpty());
		}
		WalletTxView other = eth(new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.OUT_OTHER)
				.asset(WalletBalanceCache.Asset.DAI).amount(ETH)
				.counterparty(PEER).hash(hash(5)).block(900));
		assertFalse(other.received);
		assertFalse(other.pending());
		assertEquals(text(R.string.wtx_fee_unknown), other.fee);
		assertEquals(text(R.string.eth_history_out_other), other.status);
		assertEquals(900L, other.dateBlock);
	}

	@Test
	public void anEthBlockDateIsAskedForOnceAndShownWhileItIsRead() {
		EthWallet.HistoryRow row = received().hash(hash(3)).block(900)
				.head(1000).build();
		WalletTxDates.Tracker t = new WalletTxDates.Tracker();
		assertEquals(900L, EthTxViews.of(ctx, row, t.snapshot()).dateBlock);
		assertTrue(t.begin(900));
		assertFalse(t.begin(900));
		assertEquals(text(R.string.wtx_date_reading),
				EthTxViews.of(ctx, row, t.snapshot()).date);
		assertTrue(t.done(t.generation(), 900, 1_700_000_000L));
		assertFalse(t.begin(900));
		WalletTxView known = EthTxViews.of(ctx, row, t.snapshot());
		assertEquals(WalletTxView.dateTime(1_700_000_000_000L), known.date);
		assertEquals(-1L, known.dateBlock);
	}

	@Test
	public void aFailedDateReadSaysNotKnownAndASessionChangeDropsLateAnswers() {
		EthWallet.HistoryRow row = received().hash(hash(3)).block(900)
				.head(1000).build();
		WalletTxDates.Tracker t = new WalletTxDates.Tracker();
		assertTrue(t.begin(900));
		long at = t.generation();
		assertTrue(t.done(at, 900, 0L));
		assertTrue(t.snapshot().failed(900));
		assertEquals(text(R.string.wtx_not_known_yet),
				EthTxViews.of(ctx, row, t.snapshot()).date);
		assertTrue(t.begin(900));
		t.reset();
		assertFalse(t.done(at, 900, 1_700_000_000L));
		assertEquals(0L, t.snapshot().blockSeconds(900));
		assertFalse(t.snapshot().reading(900));
	}

	@Test
	public void rowsKeepOneKeyWhileTheirStateChanges() {
		String sent = EthTxViews.key(own(EthJournal.State.SENT).build());
		String mined = EthTxViews.key(own(EthJournal.State.CONFIRMED)
				.block(900).build());
		assertEquals(sent, mined);
		String looking = EthTxViews.key(new EthUiProbe.Row().amount(ETH)
				.blocks(990, 1000).provisional().build());
		String other = EthTxViews.key(new EthUiProbe.Row().amount(ETH)
				.blocks(991, 1000).provisional().build());
		assertFalse(looking.equals(other));
		assertFalse(EthTxViews.shown(new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.GAP).build()));
	}
}
