package com.professor.zerion.android.vault.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.btc.BtcUiProbe;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;
import com.professor.zerion.android.vault.wallet.eth.Erc20Calls;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthTx;
import com.professor.zerion.android.vault.wallet.eth.EthUiProbe;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.xmr.XmrTxInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletTxScreensTest {

	private static final String TXID =
			"4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b";
	private static final String TXID2 =
			"0e3e2357e806b6cdb1f70b54c3a3a17b6714ee1f0e68bebb44a74b1efd512098";
	private static final String DEST =
			"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu";
	private static final long NOW = 1_765_800_000_000L;
	private static final EthAddress OWN =
			EthAddress.parse("0x9858EfFD232B4033E47d90003D41EC34EcaEda94");
	private static final EthAddress PEER =
			EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
	private static final BigInteger ETH =
			new BigInteger("1000000000000000000");
	private static final BigInteger GWEI = EthSendPlan.GWEI;

	private static final class Probe implements WalletTxDetailScreen.Host {

		boolean live = true;
		final List<WalletTxView.Action> acted = new ArrayList<>();
		final List<String> keys = new ArrayList<>();

		@Override
		public boolean live() {
			return live;
		}

		@Override
		public void act(WalletTxView.Action action, WalletTxView tx) {
			acted.add(action);
			keys.add(tx.key);
		}
	}

	private static final class SentProbe implements WalletTxSentScreen.Host {

		boolean live = true;
		int done;
		int secondary;

		@Override
		public boolean live() {
			return live;
		}

		@Override
		public void done() {
			done++;
		}

		@Override
		public void secondary() {
			secondary++;
		}
	}

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static byte[] hash(int fill) {
		byte[] h = new byte[32];
		Arrays.fill(h, (byte) fill);
		return h;
	}

	private static WalletTxDetailScreen shown(FragmentActivity a,
			WalletTxView tx, Probe probe) {
		WalletTxDetailScreen s = WalletTxDetailScreen.open(a, tx, probe);
		s.dialog.show();
		idle();
		return s;
	}

	private static List<String> tags(LinearLayout box) {
		List<String> out = new ArrayList<>();
		for (int i = 0; i < box.getChildCount(); i++) {
			out.add(String.valueOf(box.getChildAt(i).getTag()));
		}
		return out;
	}

	private static String label(View row) {
		return ((TextView) row.findViewById(R.id.wtx_row_label)).getText()
				.toString();
	}

	private static String value(View row) {
		return ((TextView) row.findViewById(R.id.wtx_row_value)).getText()
				.toString();
	}

	private static List<String> actionLabels(WalletTxDetailScreen s) {
		LinearLayout box = s.dialog.findViewById(R.id.wtx_actions);
		List<String> out = new ArrayList<>();
		for (int i = 0; i < box.getChildCount(); i++) {
			out.add(((TextView) box.getChildAt(i)).getText().toString());
		}
		return out;
	}

	private static String clip(Context ctx) {
		ClipboardManager cm = (ClipboardManager) ctx.getSystemService(
				Context.CLIPBOARD_SERVICE);
		ClipData c = cm.getPrimaryClip();
		return c == null || c.getItemCount() == 0 ? null
				: String.valueOf(c.getItemAt(0).getText());
	}

	private static WalletTxView bitcoin(FragmentActivity a) {
		return BtcTxViews.of(a, BtcUiProbe.row(TXID, 800000, -41000, 6,
				BtcWallet.STATE_CONFIRMED, 1000, NOW, DEST),
				WalletTxDates.NONE, NOW);
	}

	private static WalletTxView monero(FragmentActivity a) {
		XmrTxInfo tx = XmrTxInfo.parse(TXID + ",0,1500000000000,0,3200000,"
				+ "1700000000,12,0,0,0");
		assertNotNull(tx);
		return XmrTxViews.of(a, tx);
	}

	private static EthUiProbe.Row ownEth(EthJournal.State state) {
		return new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.OUT).amount(ETH)
				.counterparty(PEER).hash(hash(7)).state(state)
				.createdAt(NOW).feeCap(GWEI.multiply(
						BigInteger.valueOf(630_000)));
	}

	@Test
	public void everyCoinShowsTheSameFourDetailsInTheSameOrder() {
		FragmentActivity a = host();
		WalletTxView[] all = {bitcoin(a), monero(a), EthTxViews.of(a,
				ownEth(EthJournal.State.SENT).build(), WalletTxDates.NONE)};
		int[] names = {R.string.wallet_asset_bitcoin,
				R.string.wallet_asset_monero, R.string.eth_asset_name};
		for (int i = 0; i < all.length; i++) {
			WalletTxView tx = all[i];
			WalletTxDetailScreen s = shown(a, tx, new Probe());
			assertTrue(SecureDialogs.isProtected(s.dialog.getWindow()));
			assertEquals(a.getString(R.string.wallet_tx_detail_title),
					((TextView) s.dialog.findViewById(R.id.vt_frame_title))
							.getText().toString());
			assertEquals(a.getString(names[i]), ((TextView) s.dialog
					.findViewById(R.id.xr_frame_pill)).getText().toString());
			LinearLayout rows = s.dialog.findViewById(R.id.wtx_details_rows);
			assertEquals(Arrays.asList(WalletTxRows.ROW_DATE,
					WalletTxRows.ROW_AMOUNT, WalletTxRows.ROW_FEE,
					WalletTxRows.ROW_TXID), tags(rows));
			assertEquals(a.getString(R.string.wallet_xmr_tx_date),
					label(rows.getChildAt(0)));
			assertEquals(tx.date, value(rows.getChildAt(0)));
			assertEquals(a.getString(R.string.wallet_tx_amount_label),
					label(rows.getChildAt(1)));
			assertEquals(tx.amount, value(rows.getChildAt(1)));
			assertEquals(a.getString(R.string.wallet_send_fee_label),
					label(rows.getChildAt(2)));
			assertEquals(tx.fee, value(rows.getChildAt(2)));
			assertEquals(a.getString(R.string.wallet_tx_id_label),
					label(rows.getChildAt(3)));
			assertEquals(WalletTxId.shorten(tx.txids.get(0)),
					value(rows.getChildAt(3)));
			assertEquals(tx.headline, ((TextView) s.dialog.findViewById(
					R.id.wtx_headline)).getText().toString());
			assertEquals(tx.pill, ((TextView) s.dialog.findViewById(
					R.id.wtx_pill)).getText().toString());
			TextView close = s.dialog.findViewById(R.id.vt_frame_primary);
			assertEquals(a.getString(R.string.vault_button_close),
					close.getText().toString());
			assertEquals(View.GONE, s.dialog.findViewById(
					R.id.vt_frame_secondary).getVisibility());
			close.performClick();
			idle();
			assertFalse(s.isShowing());
			assertNull(s.key());
			assertEquals(0, rows.getChildCount());
		}
	}

	@Test
	public void theMoreCardListsStatusBlockAddressTotalAndNotesInOrder() {
		FragmentActivity a = host();
		WalletTxDetailScreen s = shown(a, bitcoin(a), new Probe());
		LinearLayout more = s.dialog.findViewById(R.id.wtx_more_rows);
		assertEquals(Arrays.asList(WalletTxRows.ROW_STATUS,
				WalletTxRows.ROW_CONFIRMATIONS, WalletTxRows.ROW_BLOCK,
				WalletTxRows.ROW_ADDRESS, WalletTxRows.ROW_TOTAL), tags(more));
		assertEquals(a.getString(R.string.eth_tx_to),
				label(more.getChildAt(3)));
		assertEquals(DEST, value(more.getChildAt(3)));
		s.close();
		WalletTxView stuck = EthTxViews.of(a, ownEth(EthJournal.State.SENT)
				.stuck().replaceable().build(), WalletTxDates.NONE);
		WalletTxDetailScreen e = shown(a, stuck, new Probe());
		LinearLayout rows = e.dialog.findViewById(R.id.wtx_more_rows);
		assertEquals(Arrays.asList(WalletTxRows.ROW_STATUS,
				WalletTxRows.ROW_ADDRESS, WalletTxRows.ROW_NOTE), tags(rows));
		assertEquals(a.getString(R.string.eth_state_stuck),
				value(rows.getChildAt(0)));
		assertEquals(a.getString(R.string.eth_tx_stuck_note),
				((TextView) rows.getChildAt(2)).getText().toString());
		e.close();
	}

	@Test
	public void aPlainEthReceiptShowsWhyItHasNoIdAndNothingToCopy() {
		FragmentActivity a = host();
		WalletTxView tx = EthTxViews.of(a, new EthUiProbe.Row().amount(ETH)
				.blocks(880, 900).head(1000).build(), WalletTxDates.NONE);
		WalletTxDetailScreen s = shown(a, tx, new Probe());
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_details_rows);
		assertEquals(Arrays.asList(WalletTxRows.ROW_DATE,
				WalletTxRows.ROW_AMOUNT, WalletTxRows.ROW_FEE,
				WalletTxRows.ROW_TXID), tags(rows));
		assertEquals(a.getString(R.string.wt9_txid_balance_change),
				value(rows.getChildAt(3)));
		assertNull(rows.getChildAt(3).findViewById(R.id.wtx_row_copy));
		s.close();
	}

	@Test
	public void eachCoinOffersOnlyItsOwnActions() {
		FragmentActivity a = host();
		WalletTxDetailScreen btc = shown(a, bitcoin(a), new Probe());
		assertEquals(Collections.singletonList(
				a.getString(R.string.wallet_tx_mempool)), actionLabels(btc));
		btc.close();
		long since = NOW - BtcWallet.STOP_WAITING_AFTER_MS;
		WalletTxDetailScreen waiting = shown(a, BtcTxViews.of(a,
				BtcUiProbe.waiting(TXID, -41000,
						BtcWallet.STATE_POSSIBLY_SENT, since, true, since),
				WalletTxDates.NONE, NOW), new Probe());
		assertEquals(Arrays.asList(a.getString(R.string.wallet_tx_mempool),
				a.getString(R.string.uw8_stop_waiting)),
				actionLabels(waiting));
		waiting.close();
		WalletTxDetailScreen xmr = shown(a, monero(a), new Probe());
		assertTrue(actionLabels(xmr).isEmpty());
		xmr.close();
		WalletTxDetailScreen plain = shown(a, EthTxViews.of(a,
				ownEth(EthJournal.State.SENT).build(), WalletTxDates.NONE),
				new Probe());
		assertTrue(actionLabels(plain).isEmpty());
		plain.close();
		WalletTxDetailScreen eth = shown(a, EthTxViews.of(a,
				ownEth(EthJournal.State.SENT).stuck().replaceable().build(),
				WalletTxDates.NONE), new Probe());
		assertEquals(Arrays.asList(a.getString(R.string.eth_tx_speed_up),
				a.getString(R.string.eth_tx_cancel)), actionLabels(eth));
		eth.close();
	}

	@Test
	public void anActionClosesTheScreenAndHandsTheTransactionToTheWallet() {
		FragmentActivity a = host();
		Probe probe = new Probe();
		WalletTxView tx = EthTxViews.of(a, ownEth(EthJournal.State.SENT)
				.stuck().replaceable().build(), WalletTxDates.NONE);
		WalletTxDetailScreen s = shown(a, tx, probe);
		LinearLayout box = s.dialog.findViewById(R.id.wtx_actions);
		box.getChildAt(1).performClick();
		idle();
		assertFalse(s.isShowing());
		assertEquals(Collections.singletonList(
				WalletTxView.Action.CANCEL_SEND), probe.acted);
		assertEquals(Collections.singletonList(tx.key), probe.keys);
		Probe gone = new Probe();
		WalletTxDetailScreen late = shown(a, tx, gone);
		gone.live = false;
		((LinearLayout) late.dialog.findViewById(R.id.wtx_actions))
				.getChildAt(0).performClick();
		idle();
		assertFalse(late.isShowing());
		assertTrue(gone.acted.isEmpty());
	}

	@Test
	public void idsAndAddressesAreCopiedWholeThroughTheGuardedClipboard() {
		FragmentActivity a = host();
		WalletTxView tx = EthTxViews.of(a, ownEth(EthJournal.State.SENT)
				.build(), WalletTxDates.NONE);
		WalletTxDetailScreen s = shown(a, tx, new Probe());
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_details_rows);
		View copy = rows.getChildAt(3).findViewById(R.id.wtx_row_copy);
		assertEquals(a.getString(R.string.xr_sent_copy_txid),
				copy.getContentDescription().toString());
		copy.performClick();
		idle();
		assertEquals(EthText.hash(hash(7)), clip(a));
		ClipboardManager cm = (ClipboardManager) a.getSystemService(
				Context.CLIPBOARD_SERVICE);
		assertTrue(cm.getPrimaryClip().getDescription().getExtras()
				.getBoolean("android.content.extra.IS_SENSITIVE"));
		assertTrue(cm.getPrimaryClip().getDescription().getExtras()
				.getBoolean("com.professor.zerion.clip"));
		LinearLayout more = s.dialog.findViewById(R.id.wtx_more_rows);
		View address = more.findViewWithTag(WalletTxRows.ROW_ADDRESS);
		assertEquals(EthText.grouped(PEER), value(address));
		View copyAddress = address.findViewById(R.id.wtx_row_copy);
		assertEquals(a.getString(R.string.wtx_copy_address),
				copyAddress.getContentDescription().toString());
		copyAddress.performClick();
		idle();
		assertEquals(PEER.toChecksumString(), clip(a));
		s.close();
	}

	@Test
	public void aClosedWalletClosesTheScreenAndCopiesNothing() {
		FragmentActivity a = host();
		ClipboardManager cm = (ClipboardManager) a.getSystemService(
				Context.CLIPBOARD_SERVICE);
		cm.setPrimaryClip(ClipData.newPlainText("x", "before"));
		Probe probe = new Probe();
		WalletTxDetailScreen s = shown(a, bitcoin(a), probe);
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_details_rows);
		View copy = rows.getChildAt(3).findViewById(R.id.wtx_row_copy);
		probe.live = false;
		copy.performClick();
		idle();
		assertEquals("before", clip(a));
		assertFalse(s.isShowing());
		assertEquals(0, rows.getChildCount());
		assertEquals("", ((TextView) s.dialog.findViewById(R.id.wtx_headline))
				.getText().toString());
		Probe locked = new Probe();
		WalletTxDetailScreen t = shown(a, bitcoin(a), locked);
		locked.live = false;
		t.update(bitcoin(a));
		idle();
		assertFalse(t.isShowing());
		assertNull(t.key());
		assertEquals(0, ((LinearLayout) t.dialog.findViewById(
				R.id.wtx_more_rows)).getChildCount());
	}

	@Test
	public void anOpenScreenFollowsTheTransactionAsItSettles() {
		FragmentActivity a = host();
		EthUiProbe.Row row = new EthUiProbe.Row().amount(ETH)
				.counterparty(PEER).hash(hash(3)).block(996).head(1000)
				.confirming();
		WalletTxDetailScreen s = shown(a, EthTxViews.of(a, row.build(),
				WalletTxDates.NONE), new Probe());
		TextView pill = s.dialog.findViewById(R.id.wtx_pill);
		LinearLayout more = s.dialog.findViewById(R.id.wtx_more_rows);
		String five = a.getString(R.string.wtx_in_block_progress, 5, 12);
		String confirming = a.getString(R.string.wtx_pill_confirming);
		assertEquals(confirming, pill.getText().toString());
		assertEquals(five, value(more.findViewWithTag(
				WalletTxRows.ROW_STATUS)));
		WalletTxDates.Tracker t = new WalletTxDates.Tracker();
		assertTrue(t.begin(996));
		s.update(EthTxViews.of(a, row.head(1003).build(), t.snapshot()));
		String eight = a.getString(R.string.wtx_in_block_progress, 8, 12);
		assertEquals(confirming, pill.getText().toString());
		assertEquals(eight, value(more.findViewWithTag(
				WalletTxRows.ROW_STATUS)));
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_details_rows);
		assertEquals(4, rows.getChildCount());
		assertEquals(a.getString(R.string.wtx_date_reading),
				value(rows.getChildAt(0)));
		assertTrue(t.done(t.generation(), 996, 1_700_000_000L));
		EthWallet.HistoryRow settled = new EthUiProbe.Row().amount(ETH)
				.counterparty(PEER).hash(hash(3)).block(996).head(1010)
				.build();
		s.update(EthTxViews.of(a, settled, t.snapshot()));
		assertEquals(a.getString(R.string.eth_state_confirmed),
				pill.getText().toString());
		assertEquals(a.getString(R.string.eth_history_received),
				value(more.findViewWithTag(WalletTxRows.ROW_STATUS)));
		assertEquals(WalletTxView.dateTime(1_700_000_000_000L),
				value(rows.getChildAt(0)));
		assertEquals(4, rows.getChildCount());
		s.close();
	}

	@Test
	public void anUpdateWithTheSameDataLeavesTheRowsAlone() {
		FragmentActivity a = host();
		EthUiProbe.Row row = ownEth(EthJournal.State.SENT).stuck()
				.replaceable();
		WalletTxDetailScreen s = shown(a, EthTxViews.of(a, row.build(),
				WalletTxDates.NONE), new Probe());
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_details_rows);
		LinearLayout more = s.dialog.findViewById(R.id.wtx_more_rows);
		LinearLayout actions = s.dialog.findViewById(R.id.wtx_actions);
		View idRow = rows.getChildAt(3);
		View status = more.getChildAt(0);
		View speedUp = actions.getChildAt(0);
		s.update(EthTxViews.of(a, row.build(), WalletTxDates.NONE));
		assertTrue(idRow == rows.getChildAt(3));
		assertTrue(status == more.getChildAt(0));
		assertTrue(speedUp == actions.getChildAt(0));
		WalletTxDates.Tracker t = new WalletTxDates.Tracker();
		assertTrue(t.begin(900));
		s.update(EthTxViews.of(a, row.build(), t.snapshot()));
		assertTrue(idRow == rows.getChildAt(3));
		s.update(EthTxViews.of(a, ownEth(EthJournal.State.CONFIRMED)
				.block(900).head(1000).build(), WalletTxDates.NONE));
		assertFalse(idRow == rows.getChildAt(3));
		assertEquals(0, actions.getChildCount());
		assertEquals(a.getString(R.string.eth_state_confirmed),
				value(more.getChildAt(0)));
		s.close();
	}

	@Test
	public void thePillIsShortAndTheStatusRowKeepsTheSentence() {
		FragmentActivity a = host();
		long since = NOW - BtcWallet.STOP_WAITING_AFTER_MS;
		WalletTxView maybe = BtcTxViews.of(a, BtcUiProbe.waiting(TXID, -41000,
				BtcWallet.STATE_POSSIBLY_SENT, since, true, since),
				WalletTxDates.NONE, NOW);
		WalletTxDetailScreen s = shown(a, maybe, new Probe());
		assertEquals(a.getString(R.string.wtx_pill_unclear), ((TextView)
				s.dialog.findViewById(R.id.wtx_pill)).getText().toString());
		assertEquals(a.getString(R.string.wallet_tx_state_possibly_sent),
				value(((LinearLayout) s.dialog.findViewById(
						R.id.wtx_more_rows)).getChildAt(0)));
		s.close();
		for (int id : new int[] {R.string.wtx_pill_pending,
				R.string.wtx_pill_confirming, R.string.wtx_pill_unclear,
				R.string.wtx_pill_dropped}) {
			assertTrue(a.getString(id).split(" ").length <= 2);
		}
	}

	@Test
	public void aFailedPaymentIsNotSpokenAsSent() {
		FragmentActivity a = host();
		WalletTxView failed = BtcTxViews.of(a, BtcUiProbe.row(TXID, 0, -41000,
				0, BtcWallet.STATE_FAILED, 1000, NOW, DEST),
				WalletTxDates.NONE, NOW);
		WalletTxDetailScreen s = shown(a, failed, new Probe());
		TextView headline = s.dialog.findViewById(R.id.wtx_headline);
		assertEquals(failed.amount, headline.getText().toString());
		assertEquals(a.getString(R.string.wtx_amount_and_state, failed.amount,
				a.getString(R.string.wallet_tx_state_failed)),
				headline.getContentDescription().toString());
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_details_rows);
		assertEquals(a.getString(R.string.wtx_fee_none),
				value(rows.getChildAt(2)));
		assertNull(((LinearLayout) s.dialog.findViewById(R.id.wtx_more_rows))
				.findViewWithTag(WalletTxRows.ROW_TOTAL));
		s.close();
		WalletTxDetailScreen ok = shown(a, bitcoin(a), new Probe());
		assertEquals(a.getString(R.string.wtx_sent_amount, bitcoin(a).amount),
				((TextView) ok.dialog.findViewById(R.id.wtx_headline))
						.getContentDescription().toString());
		ok.close();
	}

	@Test
	public void openScreensCloseOnTheirOwnWhenTheWalletIsNoLongerLive() {
		FragmentActivity a = host();
		WalletTxOpenScreens open = new WalletTxOpenScreens();
		WalletTxDetailScreen details = shown(a, bitcoin(a), new Probe());
		open.showDetails(details);
		SentProbe probe = new SentProbe();
		WalletTxSentScreen result = sent(a, sentModel(WalletCoin.BTC,
				WalletTxSentScreen.Kind.SENT, Collections.singletonList(TXID)),
				probe);
		final int[] gone = {0};
		open.showSent(result, () -> gone[0]++);
		assertFalse(open.closeUnlessLive(true));
		assertTrue(details.isShowing());
		assertTrue(result.isShowing());
		assertTrue(details == open.details());
		assertTrue(open.closeUnlessLive(false));
		idle();
		assertFalse(details.isShowing());
		assertFalse(result.isShowing());
		assertNull(details.key());
		assertEquals(0, ((LinearLayout) details.dialog.findViewById(
				R.id.wtx_details_rows)).getChildCount());
		assertEquals(0, ((LinearLayout) result.dialog.findViewById(
				R.id.wtx_sent_rows)).getChildCount());
		assertEquals(1, gone[0]);
		assertEquals(0, probe.done);
		assertNull(open.details());
		assertTrue(open.closeUnlessLive(false));
		assertEquals(1, gone[0]);
	}

	@Test
	public void theHolderReplacesAnOlderDetailsScreenAndForgetsWithoutCallbacks() {
		FragmentActivity a = host();
		WalletTxOpenScreens open = new WalletTxOpenScreens();
		WalletTxDetailScreen first = shown(a, bitcoin(a), new Probe());
		final int[] untracked = {0};
		first.whenClosed(() -> untracked[0]++);
		assertNull(open.showDetails(first));
		WalletTxDetailScreen second = shown(a, monero(a), new Probe());
		assertTrue(first == open.showDetails(second));
		idle();
		assertFalse(first.isShowing());
		assertEquals(1, untracked[0]);
		assertTrue(second == open.details());
		WalletTxSentScreen result = sent(a, sentModel(WalletCoin.XMR,
				WalletTxSentScreen.Kind.SENT, Collections.singletonList(TXID)),
				new SentProbe());
		final int[] gone = {0};
		open.showSent(result, () -> gone[0]++);
		open.forget();
		idle();
		assertFalse(second.isShowing());
		assertFalse(result.isShowing());
		assertEquals(0, gone[0]);
		assertNull(open.details());
		WalletTxDetailScreen third = shown(a, bitcoin(a), new Probe());
		open.showDetails(third);
		third.close();
		idle();
		assertNull(open.details());
	}

	private static WalletTxSentScreen.Model sentModel(WalletCoin coin,
			WalletTxSentScreen.Kind kind, List<String> ids) {
		WalletTxSentScreen.Model m = new WalletTxSentScreen.Model(coin, kind,
				"Sent", "It shows as pending until the network confirms it.");
		m.details("17 Dec 2026, 10:00", "0.5 XMR", "0.00003 XMR", ids,
				"Not known yet");
		m.to = new WalletTxView.Address("destination", "destination");
		m.total = "0.50003 XMR";
		return m;
	}

	private static WalletTxSentScreen sent(FragmentActivity a,
			WalletTxSentScreen.Model m, SentProbe probe) {
		WalletTxSentScreen s = WalletTxSentScreen.open(a, m, probe);
		s.dialog.show();
		idle();
		return s;
	}

	@Test
	public void theSentScreenListsTheSameDetailsThenAddressAndTotal() {
		FragmentActivity a = host();
		SentProbe probe = new SentProbe();
		WalletTxSentScreen s = sent(a, sentModel(WalletCoin.XMR,
				WalletTxSentScreen.Kind.SENT, Collections.singletonList(TXID)),
				probe);
		assertTrue(SecureDialogs.isProtected(s.dialog.getWindow()));
		assertEquals(a.getString(R.string.wallet_asset_monero),
				((TextView) s.dialog.findViewById(R.id.xr_frame_pill))
						.getText().toString());
		assertEquals(View.GONE, s.dialog.findViewById(R.id.vt_frame_title)
				.getVisibility());
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_sent_rows);
		assertEquals(Arrays.asList(WalletTxRows.ROW_DATE,
				WalletTxRows.ROW_AMOUNT, WalletTxRows.ROW_FEE,
				WalletTxRows.ROW_TXID, WalletTxRows.ROW_ADDRESS,
				WalletTxRows.ROW_TOTAL), tags(rows));
		assertEquals(WalletTxId.shorten(TXID), value(rows.getChildAt(3)));
		assertEquals("Sent", ((TextView) s.dialog.findViewById(
				R.id.wtx_sent_headline)).getText().toString());
		assertEquals(View.GONE, s.dialog.findViewById(
				R.id.wtx_sent_secondary).getVisibility());
		assertEquals(View.GONE, s.dialog.findViewById(
				R.id.vt_frame_secondary).getVisibility());
		rows.getChildAt(3).findViewById(R.id.wtx_row_copy).performClick();
		idle();
		assertEquals(TXID, clip(a));
		TextView done = s.dialog.findViewById(R.id.vt_frame_primary);
		assertEquals(a.getString(R.string.wallet_xmr_send_done),
				done.getText().toString());
		done.performClick();
		done.performClick();
		idle();
		assertEquals(1, probe.done);
		assertEquals(0, probe.secondary);
		assertFalse(s.dialog.isShowing());
		assertEquals(0, rows.getChildCount());
	}

	@Test
	public void aSendMadeOfSeveralTransactionsListsEveryId() {
		FragmentActivity a = host();
		WalletTxSentScreen s = sent(a, sentModel(WalletCoin.XMR,
				WalletTxSentScreen.Kind.SENT, Arrays.asList(TXID, TXID2)),
				new SentProbe());
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_sent_rows);
		assertEquals(Arrays.asList(WalletTxRows.ROW_DATE,
				WalletTxRows.ROW_AMOUNT, WalletTxRows.ROW_FEE,
				WalletTxRows.ROW_TXID, WalletTxRows.ROW_TXID,
				WalletTxRows.ROW_ADDRESS, WalletTxRows.ROW_TOTAL), tags(rows));
		assertEquals(a.getString(R.string.wtx_txid_n, 1, 2),
				label(rows.getChildAt(3)));
		assertEquals(WalletTxId.shorten(TXID), value(rows.getChildAt(3)));
		assertEquals(a.getString(R.string.wtx_txid_n, 2, 2),
				label(rows.getChildAt(4)));
		assertEquals(WalletTxId.shorten(TXID2), value(rows.getChildAt(4)));
		assertEquals(a.getString(R.string.wtx_copy_txid_n, 1, 2),
				rows.getChildAt(3).findViewById(R.id.wtx_row_copy)
						.getContentDescription().toString());
		assertEquals(a.getString(R.string.wtx_copy_txid_n, 2, 2),
				rows.getChildAt(4).findViewById(R.id.wtx_row_copy)
						.getContentDescription().toString());
		rows.getChildAt(4).findViewById(R.id.wtx_row_copy).performClick();
		idle();
		assertEquals(TXID2, clip(a));
		s.close();
	}

	@Test
	public void aFailedSendOffersEditAboveDoneAndShowsNoDetails() {
		FragmentActivity a = host();
		SentProbe probe = new SentProbe();
		WalletTxSentScreen.Model m = new WalletTxSentScreen.Model(
				WalletCoin.BTC, WalletTxSentScreen.Kind.NOT_SENT, "Not sent",
				"Nothing left the wallet.");
		m.secondary = a.getString(R.string.wallet_xmr_send_edit);
		m.notes.add("A warning that must stay.");
		WalletTxSentScreen s = sent(a, m, probe);
		assertEquals(View.GONE, s.dialog.findViewById(R.id.wtx_sent_card)
				.getVisibility());
		assertEquals("Nothing left the wallet.", ((TextView) s.dialog
				.findViewById(R.id.wtx_sent_next)).getText().toString());
		LinearLayout notes = s.dialog.findViewById(R.id.wtx_sent_notes);
		assertEquals(1, notes.getChildCount());
		assertEquals("A warning that must stay.",
				((TextView) notes.getChildAt(0)).getText().toString());
		TextView edit = s.dialog.findViewById(R.id.wtx_sent_secondary);
		assertEquals(View.VISIBLE, edit.getVisibility());
		assertEquals(a.getString(R.string.wallet_xmr_send_edit),
				edit.getText().toString());
		edit.performClick();
		idle();
		assertEquals(1, probe.secondary);
		assertEquals(0, probe.done);
		assertFalse(s.dialog.isShowing());
		SentProbe back = new SentProbe();
		WalletTxSentScreen t = sent(a, m, back);
		t.dialog.findViewById(R.id.vt_frame_back).performClick();
		idle();
		assertEquals(1, back.done);
		assertFalse(t.dialog.isShowing());
	}

	@Test
	public void theBadgeFollowsTheOutcomeInTheColoursOfTheTheme() {
		assertEquals(R.drawable.ic_call_made, WalletTxSentScreen.badgeIcon(
				WalletTxSentScreen.Kind.SENT));
		assertEquals(R.attr.zerionColorSuccess,
				WalletTxSentScreen.badgeColour(WalletTxSentScreen.Kind.SENT));
		for (WalletTxSentScreen.Kind k : EnumSet.of(
				WalletTxSentScreen.Kind.MAYBE_SENT,
				WalletTxSentScreen.Kind.PARTLY_SENT)) {
			assertEquals(R.drawable.ic_warning,
					WalletTxSentScreen.badgeIcon(k));
			assertEquals(R.attr.zerionColorWarning,
					WalletTxSentScreen.badgeColour(k));
		}
		assertEquals(R.drawable.ic_close, WalletTxSentScreen.badgeIcon(
				WalletTxSentScreen.Kind.NOT_SENT));
		assertEquals(R.attr.zerionColorDangerText,
				WalletTxSentScreen.badgeColour(
						WalletTxSentScreen.Kind.NOT_SENT));
		FragmentActivity a = host();
		for (WalletTxSentScreen.Kind k : WalletTxSentScreen.Kind.values()) {
			WalletTxSentScreen s = sent(a, sentModel(WalletCoin.XMR, k,
					Collections.singletonList(TXID)), new SentProbe());
			android.widget.ImageView badge = s.dialog.findViewById(
					R.id.wtx_sent_badge);
			assertEquals(k.name(), WalletTxRows.colourOf(a,
					WalletTxSentScreen.badgeColour(k)),
					badge.getBackgroundTintList().getDefaultColor());
			assertEquals(k.name(), WalletTxRows.colourOf(a,
					R.attr.zerionColorSurface),
					badge.getImageTintList().getDefaultColor());
			s.close();
		}
		assertFalse(WalletTxRows.colourOf(a, R.attr.zerionColorSuccess)
				== WalletTxRows.colourOf(a, R.attr.zerionColorDangerText));
	}

	private static EthTx tx(EthAddress to, BigInteger value, byte[] data,
			BigInteger gas) {
		return EthTx.mainnet(BigInteger.valueOf(3), GWEI,
				GWEI.multiply(BigInteger.valueOf(30)), gas, to, value, data);
	}

	private static EthSendPlan tokenPlan() throws Exception {
		BigInteger amount = BigInteger.valueOf(7_000_000);
		return EthSendPlan.create("w", OWN, EthSendPlan.Purpose.TOKEN_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.TOKEN_TRANSFER, tx(
						EthTokens.USDT.contract, BigInteger.ZERO,
						Erc20Calls.transfer(PEER, amount),
						BigInteger.valueOf(60_000)), EthTokens.USDT, PEER,
						amount, false)), null, null, null,
				EnumSet.noneOf(EthSendPlan.Warning.class), GWEI);
	}

	private static EthViewModel.Sent ethSent(EthSendPlan plan,
			EthJournal.State state, boolean withHash) {
		List<byte[]> hashes = withHash
				? Collections.singletonList(hash(9))
				: Collections.<byte[]>emptyList();
		return new EthViewModel.Sent(plan, EthUiProbe.result(hashes,
				Collections.singletonList(state)));
	}

	@Test
	public void anEthSendResultKeepsItsOutcomeWordingAndShowsTheFeeLimit()
			throws Exception {
		FragmentActivity a = host();
		EthSendPlan plan = EthSendReviewDialogTest.ethPlan();
		BigInteger half = new BigInteger("500000000000000000");
		String cap = EthText.amount(WalletBalanceCache.Asset.ETH,
				plan.feeCap());
		WalletTxSentScreen.Model sent = EthWalletDetailFragment.resultModel(a,
				ethSent(plan, EthJournal.State.SENT, true), NOW);
		assertEquals(WalletCoin.ETH, sent.coin);
		assertEquals(WalletTxSentScreen.Kind.SENT, sent.kind);
		assertEquals(a.getString(R.string.eth_result_sent), sent.headline);
		assertEquals(a.getString(R.string.eth_result_sent_body), sent.next);
		assertTrue(sent.details);
		assertEquals(WalletTxView.dateTime(NOW), sent.date);
		assertEquals(EthText.amount(WalletBalanceCache.Asset.ETH, half),
				sent.amount);
		assertEquals(a.getString(R.string.wtx_fee_up_to, cap), sent.fee);
		assertEquals(Collections.singletonList(EthText.hash(hash(9))),
				sent.txids);
		assertNotNull(sent.to);
		assertEquals(sent.to.copied,
				plan.steps().get(0).counterparty.toChecksumString());
		assertEquals(a.getString(R.string.wtx_fee_up_to, EthText.amount(
				WalletBalanceCache.Asset.ETH, half.add(plan.feeCap()))),
				sent.total);
		assertNull(sent.secondary);

		WalletTxSentScreen.Model maybe = EthWalletDetailFragment.resultModel(
				a, ethSent(plan, EthJournal.State.POSSIBLY_SENT, true), NOW);
		assertEquals(WalletTxSentScreen.Kind.MAYBE_SENT, maybe.kind);
		assertEquals(a.getString(R.string.eth_result_possibly_sent),
				maybe.headline);
		assertEquals(a.getString(R.string.eth_result_possibly_sent_body),
				maybe.next);
		assertTrue(maybe.details);

		WalletTxSentScreen.Model refused = EthWalletDetailFragment
				.resultModel(a, ethSent(plan, EthJournal.State.NOT_SENT,
						true), NOW);
		assertEquals(WalletTxSentScreen.Kind.NOT_SENT, refused.kind);
		assertEquals(a.getString(R.string.eth_result_not_sent_body),
				refused.next);
		assertTrue(refused.details);
		assertEquals(a.getString(R.string.wtx_fee_none), refused.fee);
		assertNull(refused.total);
		WalletTxSentScreen.Model nothing = EthWalletDetailFragment
				.resultModel(a, ethSent(plan, EthJournal.State.NOT_SENT,
						false), NOW);
		assertFalse(nothing.details);

		WalletTxSentScreen.Model token = EthWalletDetailFragment.resultModel(
				a, ethSent(tokenPlan(), EthJournal.State.SENT, true), NOW);
		String usdt = EthText.amount(WalletBalanceCache.Asset.USDT,
				BigInteger.valueOf(7_000_000));
		assertEquals(usdt, token.amount);
		assertEquals(a.getString(R.string.wtx_total_two_up_to, usdt,
				EthText.amount(WalletBalanceCache.Asset.ETH,
						tokenPlan().feeCap())), token.total);
		assertEquals(PEER.toChecksumString(), token.to.copied);

		List<EthJournal.State> mixed = Arrays.asList(EthJournal.State.SENT,
				EthJournal.State.NOT_SENT);
		assertEquals(WalletTxSentScreen.Kind.PARTLY_SENT,
				EthWalletDetailFragment.resultKind(EthUiProbe.result(
						Arrays.asList(hash(1), hash(2)), mixed)));
	}
}
