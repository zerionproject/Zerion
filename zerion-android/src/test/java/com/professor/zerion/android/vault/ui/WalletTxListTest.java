package com.professor.zerion.android.vault.ui;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.btc.BtcUiProbe;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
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
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletTxListTest {

	private static final String A =
			"4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b";
	private static final String B =
			"0e3e2357e806b6cdb1f70b54c3a3a17b6714ee1f0e68bebb44a74b1efd512098";
	private static final String C =
			"9b0fc92260312ce44e74ef369f5c66bbb85848f2eddd5a7a1cde251e54ccfdd5";
	private static final long NOW = 1_765_800_000_000L;
	private static final BigInteger ETH =
			new BigInteger("1000000000000000000");

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static LinearLayout box(FragmentActivity a) {
		LinearLayout box = new LinearLayout(a);
		box.setOrientation(LinearLayout.VERTICAL);
		return box;
	}

	private static List<String> tags(LinearLayout box) {
		List<String> out = new ArrayList<>();
		for (int i = 0; i < box.getChildCount(); i++) {
			out.add(String.valueOf(box.getChildAt(i).getTag()));
		}
		return out;
	}

	private static int pendingCount(List<WalletTxList.Item> items) {
		int n = 0;
		for (WalletTxList.Item i : items) {
			if (i.pending) n++;
		}
		return n;
	}

	private static String text(View row, int id) {
		return ((TextView) row.findViewById(id)).getText().toString();
	}

	private static WalletTxList.Item btc(FragmentActivity a, String txid,
			int height, long net, List<String> opened) {
		BtcWallet.TxSummary tx = BtcUiProbe.row(txid, height, net,
				height > 0 ? 2 : 0, height > 0 ? BtcWallet.STATE_CONFIRMED
						: BtcWallet.STATE_PENDING);
		return WalletTxList.Item.of(BtcTxViews.of(a, tx, WalletTxDates.NONE,
				NOW), () -> opened.add(txid));
	}

	@Test
	public void pendingRowsComeFirstUnderACountedHeadingThenHistory() {
		FragmentActivity a = host();
		LinearLayout box = box(a);
		List<String> opened = new ArrayList<>();
		List<WalletTxList.Item> items = Arrays.asList(
				btc(a, A, 800000, 5000, opened), btc(a, B, 0, 7000, opened),
				btc(a, C, 0, -9000, opened));
		assertEquals(2, pendingCount(items));
		assertEquals(3, WalletTxList.render(a, box, items));
		assertEquals(Arrays.asList(WalletTxList.TAG_PENDING_HEADING,
				WalletTxList.TAG_PENDING_ROW, WalletTxList.TAG_PENDING_ROW,
				WalletTxList.TAG_HISTORY_HEADING,
				WalletTxList.TAG_HISTORY_ROW), tags(box));
		assertEquals(a.getString(R.string.wtx_pending_heading, 2),
				((TextView) box.getChildAt(0)).getText().toString());
		assertEquals("Pending (2)",
				((TextView) box.getChildAt(0)).getText().toString());
		assertEquals(a.getString(R.string.wtx_history_heading),
				((TextView) box.getChildAt(3)).getText().toString());
		View first = box.getChildAt(1);
		assertEquals(View.VISIBLE, first.findViewById(R.id.wtx_item_clock)
				.getVisibility());
		assertEquals(a.getString(R.string.eth_state_pending),
				text(first, R.id.wtx_item_status));
		assertEquals(WalletTxView.shortId(B), text(first, R.id.wtx_item_id));
		assertTrue(first.getContentDescription().toString().endsWith(
				a.getString(R.string.eth_state_pending)));
		View settled = box.getChildAt(4);
		assertEquals(View.GONE, settled.findViewById(R.id.wtx_item_clock)
				.getVisibility());
		assertEquals(a.getString(R.string.wallet_confirmations, 2),
				text(settled, R.id.wtx_item_status));
		box.getChildAt(2).performClick();
		settled.performClick();
		assertEquals(Arrays.asList(C, A), opened);
	}

	@Test
	public void anEmptyGroupGetsNoHeading() {
		FragmentActivity a = host();
		LinearLayout box = box(a);
		List<String> opened = new ArrayList<>();
		WalletTxList.render(a, box, Collections.singletonList(
				btc(a, A, 800000, 5000, opened)));
		assertEquals(Arrays.asList(WalletTxList.TAG_HISTORY_HEADING,
				WalletTxList.TAG_HISTORY_ROW), tags(box));
		WalletTxList.render(a, box, Collections.singletonList(
				btc(a, B, 0, 5000, opened)));
		assertEquals(Arrays.asList(WalletTxList.TAG_PENDING_HEADING,
				WalletTxList.TAG_PENDING_ROW), tags(box));
		assertEquals("Pending (1)",
				((TextView) box.getChildAt(0)).getText().toString());
		WalletTxList.render(a, box, Collections.emptyList());
		assertEquals(0, box.getChildCount());
	}

	@Test
	public void aConfirmedRowMovesFromPendingToHistoryWithoutACopy() {
		FragmentActivity a = host();
		LinearLayout box = box(a);
		List<String> opened = new ArrayList<>();
		WalletTxList.render(a, box, Arrays.asList(
				btc(a, A, 0, 5000, opened), btc(a, B, 0, 7000, opened)));
		assertEquals(Arrays.asList(WalletTxList.TAG_PENDING_HEADING,
				WalletTxList.TAG_PENDING_ROW, WalletTxList.TAG_PENDING_ROW),
				tags(box));
		WalletTxList.render(a, box, Arrays.asList(
				btc(a, A, 800001, 5000, opened), btc(a, B, 0, 7000, opened)));
		assertEquals(Arrays.asList(WalletTxList.TAG_PENDING_HEADING,
				WalletTxList.TAG_PENDING_ROW,
				WalletTxList.TAG_HISTORY_HEADING,
				WalletTxList.TAG_HISTORY_ROW), tags(box));
		assertEquals("Pending (1)",
				((TextView) box.getChildAt(0)).getText().toString());
		assertEquals(WalletTxView.shortId(B),
				text(box.getChildAt(1), R.id.wtx_item_id));
		assertEquals(WalletTxView.shortId(A),
				text(box.getChildAt(3), R.id.wtx_item_id));
		WalletTxList.render(a, box, Arrays.asList(
				btc(a, A, 800001, 5000, opened),
				btc(a, B, 800002, 7000, opened)));
		assertEquals(Arrays.asList(WalletTxList.TAG_HISTORY_HEADING,
				WalletTxList.TAG_HISTORY_ROW, WalletTxList.TAG_HISTORY_ROW),
				tags(box));
	}

	@Test
	public void eachCoinPutsItsWaitingTransactionsInThePendingGroup() {
		FragmentActivity a = host();
		Runnable none = () -> {
		};
		XmrTxInfo pool = XmrTxInfo.parse(A + ",0,2000000000000,0,0,"
				+ "1700000000,0,0,1,0");
		XmrTxInfo mined = XmrTxInfo.parse(B + ",0,2000000000000,0,3200000,"
				+ "1700000000,3,0,0,0");
		assertNotNull(pool);
		assertNotNull(mined);
		List<WalletTxList.Item> xmr = Arrays.asList(
				WalletTxList.Item.of(XmrTxViews.of(a, mined), none),
				WalletTxList.Item.of(XmrTxViews.of(a, pool), none),
				WalletTxList.Item.of(XmrTxViews.of(a,
						XmrTxInfo.pendingOutgoing(C, 1_000_000_000_000L,
								40_000_000L, 1_700_000_000L, true)), none));
		assertEquals(2, pendingCount(xmr));
		EthWallet.HistoryRow confirming = new EthUiProbe.Row().amount(ETH)
				.hash(new byte[32]).block(996).head(1000).confirming()
				.build();
		EthWallet.HistoryRow received = new EthUiProbe.Row().amount(ETH)
				.hash(new byte[32]).block(900).head(1000).build();
		EthWallet.HistoryRow sent = new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.OUT).amount(ETH)
				.hash(new byte[32]).state(EthJournal.State.SENT).build();
		EthWallet.HistoryRow done = new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.OUT).amount(ETH)
				.hash(new byte[32]).state(EthJournal.State.FINAL).build();
		List<WalletTxList.Item> eth = new ArrayList<>();
		for (EthWallet.HistoryRow r : Arrays.asList(received, confirming,
				done, sent)) {
			eth.add(WalletTxList.Item.of(EthTxViews.of(a, r,
					WalletTxDates.NONE), none));
		}
		eth.add(WalletTxList.Item.notice(
				a.getString(R.string.eth_history_gap), "1 to 2"));
		assertEquals(2, pendingCount(eth));
		LinearLayout box = box(a);
		WalletTxList.render(a, box, eth);
		assertEquals(Arrays.asList(WalletTxList.TAG_PENDING_HEADING,
				WalletTxList.TAG_PENDING_ROW, WalletTxList.TAG_PENDING_ROW,
				WalletTxList.TAG_HISTORY_HEADING,
				WalletTxList.TAG_HISTORY_ROW, WalletTxList.TAG_HISTORY_ROW,
				WalletTxList.TAG_HISTORY_ROW), tags(box));
		assertEquals(a.getString(R.string.wtx_in_block_progress, 5, 12),
				text(box.getChildAt(1), R.id.wtx_item_status));
		View notice = box.getChildAt(6);
		assertFalse(notice.hasOnClickListeners());
		assertEquals(a.getString(R.string.eth_history_gap),
				text(notice, R.id.wtx_item_amount));
		assertEquals(View.GONE, notice.findViewById(R.id.wtx_item_id)
				.getVisibility());
	}
}
