package com.professor.zerion.android.vault.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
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
public class WalletTxIdTest {

	private static final String BARE =
			"4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b";
	private static final String BARE2 =
			"0e3e2357e806b6cdb1f70b54c3a3a17b6714ee1f0e68bebb44a74b1efd512098";
	private static final String ETH_ID = "0x" + BARE;
	private static final BigInteger ONE_ETH =
			new BigInteger("1000000000000000000");

	private static final class Probe implements WalletTxDetailScreen.Host {

		boolean live = true;

		@Override
		public boolean live() {
			return live;
		}

		@Override
		public void act(WalletTxView.Action action, WalletTxView tx) {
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

	private static byte[] bytes(String hex) {
		return org.bouncycastle.util.encoders.Hex.decode(hex);
	}

	private static String clip(Context ctx) {
		ClipboardManager cm = (ClipboardManager) ctx.getSystemService(
				Context.CLIPBOARD_SERVICE);
		ClipData c = cm.getPrimaryClip();
		return c == null || c.getItemCount() == 0 ? null
				: String.valueOf(c.getItemAt(0).getText());
	}

	private static WalletTxView ethSent(FragmentActivity a) {
		return EthTxViews.of(a, new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.OUT).amount(ONE_ETH)
				.hash(bytes(BARE)).state(EthJournal.State.SENT)
				.createdAt(1_765_800_000_000L).build(), WalletTxDates.NONE);
	}

	private static WalletTxDetailScreen shown(FragmentActivity a,
			WalletTxView tx, Probe probe) {
		WalletTxDetailScreen s = WalletTxDetailScreen.open(a, tx, probe);
		s.dialog.show();
		idle();
		return s;
	}

	private static View idRow(WalletTxDetailScreen s, int index) {
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_details_rows);
		List<View> found = new ArrayList<>();
		for (int i = 0; i < rows.getChildCount(); i++) {
			if (WalletTxRows.ROW_TXID.equals(rows.getChildAt(i).getTag())) {
				found.add(rows.getChildAt(i));
			}
		}
		return found.get(index);
	}

	private static TextView valueOf(View row) {
		return row.findViewById(R.id.wtx_row_value);
	}

	@Test
	public void theShortFormKeepsBothEndsAndNeverTouchesAShortText() {
		assertEquals("0x4a5e1e…eda33b", WalletTxId.shorten(ETH_ID));
		assertEquals("4a5e1e4b…eda33b", WalletTxId.shorten(BARE));
		assertEquals(15, WalletTxId.shorten(ETH_ID).length());
		assertEquals("0123456789abcde",
				WalletTxId.shorten("0123456789abcde"));
		assertEquals("", WalletTxId.shorten(""));
		assertEquals(WalletTxId.shorten(ETH_ID), WalletTxView.shortId(ETH_ID));
		assertEquals(WalletTxId.shorten(ETH_ID),
				EthText.shortHash(bytes(BARE)));
	}

	@Test
	public void eachCoinAcceptsOnlyItsOwnFullForm() {
		assertTrue(WalletTxId.valid(WalletCoin.ETH, ETH_ID));
		assertFalse(WalletTxId.valid(WalletCoin.ETH, BARE));
		assertFalse(WalletTxId.valid(WalletCoin.ETH, "0x" + BARE.toUpperCase(
				java.util.Locale.ROOT)));
		assertFalse(WalletTxId.valid(WalletCoin.ETH,
				ETH_ID.substring(0, 65)));
		assertFalse(WalletTxId.valid(WalletCoin.ETH, ETH_ID + "0"));
		assertFalse(WalletTxId.valid(WalletCoin.ETH, "0X" + BARE));
		assertTrue(WalletTxId.valid(WalletCoin.BTC, BARE));
		assertTrue(WalletTxId.valid(WalletCoin.XMR, BARE));
		assertFalse(WalletTxId.valid(WalletCoin.BTC, ETH_ID));
		assertFalse(WalletTxId.valid(WalletCoin.XMR,
				BARE.substring(0, 63) + "g"));
		assertFalse(WalletTxId.valid(WalletCoin.BTC, ""));
	}

	@Test
	public void aViewRefusesAnIdOfTheWrongFormAndSaysItIsNotKnown() {
		WalletTxView bad = new WalletTxView.Builder(WalletCoin.ETH, "k")
				.txid(BARE).txid("0x12").txidNote("none").build();
		assertTrue(bad.txids.isEmpty());
		assertEquals("", bad.listId);
		assertEquals("none", bad.txidNote);
		WalletTxView twice = new WalletTxView.Builder(WalletCoin.BTC, "k")
				.txid(BARE).txid(BARE).txid(BARE2).build();
		assertEquals(Arrays.asList(BARE, BARE2), twice.txids);
		assertEquals(WalletTxId.shorten(BARE), twice.listId);
	}

	@Test
	public void theEthereumRowCarriesTheHashOfItsOwnTransaction() {
		FragmentActivity a = host();
		WalletTxView own = ethSent(a);
		assertEquals(java.util.Collections.singletonList(ETH_ID), own.txids);
		assertEquals(66, own.txids.get(0).length());
		WalletTxView token = EthTxViews.of(a, new EthUiProbe.Row()
				.asset(WalletBalanceCache.Asset.USDT)
				.amount(BigInteger.valueOf(2_500_000)).hash(bytes(BARE2))
				.logIndex(7).blocks(900, 900).head(1000).build(),
				WalletTxDates.NONE);
		assertEquals(java.util.Collections.singletonList("0x" + BARE2),
				token.txids);
		assertEquals("0x0e3e23…512098", token.listId);
	}

	@Test
	public void theRowShowsTheShortFormOnOneLineAndCopiesTheFullId() {
		FragmentActivity a = host();
		WalletTxDetailScreen s = shown(a, ethSent(a), new Probe());
		View row = idRow(s, 0);
		TextView value = valueOf(row);
		assertEquals("0x4a5e1e…eda33b", value.getText().toString());
		assertEquals(1, value.getMaxLines());
		assertEquals(TextUtils.TruncateAt.MIDDLE, value.getEllipsize());
		assertEquals(View.TEXT_DIRECTION_LTR, value.getTextDirection());
		assertEquals(ETH_ID, value.getContentDescription().toString());
		assertFalse(value.isTextSelectable());
		View copy = row.findViewById(R.id.wtx_row_copy);
		assertEquals(a.getString(R.string.xr_sent_copy_txid),
				copy.getContentDescription().toString());
		copy.performClick();
		idle();
		assertEquals(ETH_ID, clip(a));
		s.close();
	}

	@Test
	public void aTapOpensTheFullIdOverSeveralLinesAndAnotherTapClosesIt() {
		FragmentActivity a = host();
		WalletTxDetailScreen s = shown(a, ethSent(a), new Probe());
		View row = idRow(s, 0);
		TextView value = valueOf(row);
		assertTrue(row.isClickable());
		value.performClick();
		idle();
		assertEquals(ETH_ID, value.getText().toString());
		assertFalse(value.isTextSelectable());
		assertTrue(value.getMaxLines() > 1);
		assertNull(value.getEllipsize());
		assertEquals(View.TEXT_DIRECTION_LTR, value.getTextDirection());
		row.findViewById(R.id.wtx_row_copy).performClick();
		idle();
		assertEquals(ETH_ID, clip(a));
		row.performClick();
		idle();
		assertEquals("0x4a5e1e…eda33b", value.getText().toString());
		assertFalse(value.isTextSelectable());
		assertEquals(1, value.getMaxLines());
		row.performClick();
		idle();
		assertEquals(ETH_ID, value.getText().toString());
		assertFalse(value.isTextSelectable());
		value.performClick();
		idle();
		assertEquals("0x4a5e1e…eda33b", value.getText().toString());
		s.close();
	}

	@Test
	public void anOpenedIdOrAnAddressCanOnlyBeCopiedWithItsButton()
			throws Exception {
		FragmentActivity a = host();
		WalletTxDetailScreen s = shown(a, ethSent(a), new Probe());
		TextView value = valueOf(idRow(s, 0));
		value.performClick();
		idle();
		assertEquals(ETH_ID, value.getText().toString());
		assertFalse(value.isTextSelectable());
		assertFalse(value.hasSelection());
		assertFalse(value.performLongClick());
		idle();
		assertFalse(value.hasSelection());
		for (int box : new int[] {R.id.wtx_details_rows,
				R.id.wtx_more_rows}) {
			LinearLayout rows = s.dialog.findViewById(box);
			for (int i = 0; i < rows.getChildCount(); i++) {
				TextView shown = rows.getChildAt(i).findViewById(
						R.id.wtx_row_value);
				if (shown != null) assertFalse(shown.isTextSelectable());
			}
		}
		s.close();
		for (int layout : new int[] {R.layout.wtx_row_address,
				R.layout.wtx_row_copy}) {
			View row = android.view.LayoutInflater.from(a).inflate(layout,
					null, false);
			TextView shown = row.findViewById(R.id.wtx_row_value);
			shown.setText(ETH_ID);
			assertFalse(shown.isTextSelectable());
			shown.performClick();
			idle();
			assertFalse(shown.isTextSelectable());
		}
		String rows = new String(java.nio.file.Files.readAllBytes(
				new java.io.File("src/main/java/com/professor/zerion/android/"
						+ "vault/ui/WalletTxRows.java").toPath()),
				java.nio.charset.StandardCharsets.UTF_8);
		assertFalse(rows.contains("setTextIsSelectable(true)"));
		assertTrue(rows.contains("SecureClipboard.copy(ctx, clipLabel,"
				+ " copied);"));
		String text = new String(java.nio.file.Files.readAllBytes(
				new java.io.File("src/main/java/com/professor/zerion/android/"
						+ "vault/ui/WalletTxIdText.java").toPath()),
				java.nio.charset.StandardCharsets.UTF_8);
		assertFalse(text.contains("setTextIsSelectable(true)"));
		java.io.File[] layouts = new java.io.File("src/main/res/layout")
				.listFiles((dir, name) -> name.startsWith("wtx_"));
		assertTrue(layouts != null && layouts.length > 0);
		for (java.io.File f : layouts) {
			assertFalse(f.getName(), new String(
					java.nio.file.Files.readAllBytes(f.toPath()),
					java.nio.charset.StandardCharsets.UTF_8)
					.contains("textIsSelectable=\"true\""));
		}
	}

	@Test
	public void anOpenedIdStaysOpenWhenTheScreenIsBoundAgain() {
		FragmentActivity a = host();
		WalletTxDetailScreen s = shown(a, ethSent(a), new Probe());
		idRow(s, 0).performClick();
		idle();
		WalletTxView later = EthTxViews.of(a, new EthUiProbe.Row()
				.direction(EthWallet.HistoryRow.Direction.OUT).amount(ONE_ETH)
				.hash(bytes(BARE)).state(EthJournal.State.INCLUDED)
				.blocks(990, 990).head(1000)
				.createdAt(1_765_800_000_000L).build(), WalletTxDates.NONE);
		assertEquals(s.key(), later.key);
		s.update(later);
		idle();
		assertEquals(ETH_ID, valueOf(idRow(s, 0)).getText().toString());
		s.close();
		WalletTxDetailScreen again = shown(a, ethSent(a), new Probe());
		assertEquals("0x4a5e1e…eda33b",
				valueOf(idRow(again, 0)).getText().toString());
		again.close();
	}

	@Test
	public void everyIdOfASendGetsItsOwnRowAndOpensByItself() {
		FragmentActivity a = host();
		WalletTxSentScreen.Model m = new WalletTxSentScreen.Model(
				WalletCoin.XMR, WalletTxSentScreen.Kind.SENT, "Sent", "Next");
		m.details("date", "1 XMR", "0.0001 XMR", Arrays.asList(BARE, BARE2),
				"none");
		WalletTxSentScreen s = WalletTxSentScreen.open(a, m,
				new WalletTxSentScreen.Host() {
					@Override
					public boolean live() {
						return true;
					}

					@Override
					public void done() {
					}

					@Override
					public void secondary() {
					}
				});
		s.dialog.show();
		idle();
		LinearLayout rows = s.dialog.findViewById(R.id.wtx_sent_rows);
		View first = rows.getChildAt(3);
		View second = rows.getChildAt(4);
		assertEquals(WalletTxRows.ROW_TXID, first.getTag());
		assertEquals(WalletTxRows.ROW_TXID, second.getTag());
		assertEquals("4a5e1e4b…eda33b",
				valueOf(first).getText().toString());
		assertEquals("0e3e2357…512098",
				valueOf(second).getText().toString());
		second.performClick();
		idle();
		assertEquals("4a5e1e4b…eda33b",
				valueOf(first).getText().toString());
		assertEquals(BARE2, valueOf(second).getText().toString());
		first.findViewById(R.id.wtx_row_copy).performClick();
		idle();
		assertEquals(BARE, clip(a));
		second.findViewById(R.id.wtx_row_copy).performClick();
		idle();
		assertEquals(BARE2, clip(a));
		s.close();
	}

	@Test
	public void aClosedWalletOpensNoIdAndClosesTheScreen() {
		FragmentActivity a = host();
		Probe probe = new Probe();
		WalletTxDetailScreen s = shown(a, ethSent(a), probe);
		View row = idRow(s, 0);
		TextView value = valueOf(row);
		probe.live = false;
		row.performClick();
		idle();
		assertFalse(s.isShowing());
		assertFalse(ETH_ID.equals(value.getText().toString()));
	}

	@Test
	public void aRowFoundFromABalanceChangeSaysSoAndOffersNothingToCopy() {
		FragmentActivity a = host();
		WalletTxView eth = EthTxViews.of(a, new EthUiProbe.Row()
				.amount(ONE_ETH).blocks(880, 900).head(1000).build(),
				WalletTxDates.NONE);
		assertTrue(eth.txids.isEmpty());
		assertEquals(a.getString(R.string.wt9_txid_balance_change),
				eth.txidNote);
		WalletTxView token = EthTxViews.of(a, new EthUiProbe.Row()
				.asset(WalletBalanceCache.Asset.DAI).amount(ONE_ETH)
				.blocks(880, 900).head(1000).build(), WalletTxDates.NONE);
		assertEquals(a.getString(R.string.wt9_txid_balance_change),
				token.txidNote);
		WalletTxView looking = EthTxViews.of(a, new EthUiProbe.Row()
				.asset(WalletBalanceCache.Asset.DAI).amount(ONE_ETH)
				.blocks(880, 900).head(1000).provisional().build(),
				WalletTxDates.NONE);
		assertEquals(a.getString(R.string.wtx_txid_not_known_yet),
				looking.txidNote);
		WalletTxDetailScreen s = shown(a, eth, new Probe());
		View row = idRow(s, 0);
		assertEquals(a.getString(R.string.wt9_txid_balance_change),
				valueOf(row).getText().toString());
		assertNull(row.findViewById(R.id.wtx_row_copy));
		assertFalse(row.isClickable());
		s.close();
	}

	@Test
	public void bitcoinAndMoneroRowsShowTheirBareIds() {
		FragmentActivity a = host();
		XmrTxInfo tx = XmrTxInfo.parse(BARE + ",0,1500000000000,0,3200000,"
				+ "1700000000,12,0,0,0");
		assertNotNull(tx);
		WalletTxView xmr = XmrTxViews.of(a, tx);
		assertEquals(java.util.Collections.singletonList(BARE), xmr.txids);
		WalletTxDetailScreen s = shown(a, xmr, new Probe());
		TextView value = valueOf(idRow(s, 0));
		assertEquals("4a5e1e4b…eda33b", value.getText().toString());
		value.performClick();
		idle();
		assertEquals(BARE, value.getText().toString());
		s.close();
	}

	@Test
	public void theSharedRowOpensTheFullIdWithoutHelpFromItsScreen() {
		FragmentActivity a = host();
		View row = android.view.LayoutInflater.from(a).inflate(
				R.layout.wtx_row_copy, null, false);
		TextView id = row.findViewById(R.id.wtx_row_value);
		id.setText(ETH_ID);
		assertEquals(TextUtils.TruncateAt.MIDDLE, id.getEllipsize());
		assertEquals(1, id.getMaxLines());
		assertEquals(ETH_ID, id.getText().toString());
		id.performClick();
		idle();
		assertNull(id.getEllipsize());
		assertTrue(id.getMaxLines() > 1);
		assertFalse(id.isTextSelectable());
		assertEquals(ETH_ID, id.getText().toString());
		id.performClick();
		idle();
		assertEquals(TextUtils.TruncateAt.MIDDLE, id.getEllipsize());
		assertEquals(1, id.getMaxLines());
		assertFalse(id.isTextSelectable());
		assertEquals(ETH_ID, id.getText().toString());
	}

	@Test
	public void theRowKeepsItsDirectionAndItsButtonInARightToLeftLayout() {
		FragmentActivity a = host();
		WalletTxDetailScreen s = shown(a, ethSent(a), new Probe());
		View row = idRow(s, 0);
		row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
		int width = View.MeasureSpec.makeMeasureSpec(720,
				View.MeasureSpec.EXACTLY);
		int height = View.MeasureSpec.makeMeasureSpec(0,
				View.MeasureSpec.UNSPECIFIED);
		row.measure(width, height);
		row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
		TextView value = valueOf(row);
		View copy = row.findViewById(R.id.wtx_row_copy);
		assertEquals(View.TEXT_DIRECTION_LTR, value.getTextDirection());
		assertTrue(copy.getRight() <= value.getLeft());
		assertTrue(copy.getWidth() >= 48);
		assertTrue(copy.getHeight() >= 48);
		value.performClick();
		idle();
		row.measure(width, height);
		row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
		assertTrue(copy.getRight() <= value.getLeft());
		assertTrue(value.getRight() <= 720);
		s.close();
	}

	@Test
	public void anOpenBalanceChangeFollowsWhatIsLeftOfItOrCloses() {
		FragmentActivity a = host();
		java.math.BigInteger half = ONE_ETH.shiftRight(1);
		EthWallet.HistoryRow open = new EthUiProbe.Row()
				.amount(ONE_ETH.add(half)).blocks(1000, 1003).head(1003)
				.provisional().build();
		WalletTxDetailScreen s = shown(a, EthTxViews.of(a, open,
				WalletTxDates.NONE), new Probe());
		String first = s.key();
		EthWallet.HistoryRow named = new EthUiProbe.Row().amount(ONE_ETH)
				.counterparty(EthAddress.parse(
						"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"))
				.hash(bytes(BARE)).blocks(1002, 1002).head(1003).confirming()
				.build();
		EthWallet.HistoryRow left = new EthUiProbe.Row().amount(half)
				.blocks(1000, 1003).head(1003).provisional().build();
		java.util.List<EthWallet.HistoryRow> rows =
				java.util.Arrays.asList(named, left);
		EthWallet.HistoryRow next = EthTxViews.successor(first, rows);
		assertTrue(next == left);
		WalletTxView rest = EthTxViews.of(a, next, WalletTxDates.NONE);
		s.update(rest);
		idle();
		assertTrue(s.isShowing());
		assertEquals(rest.key, s.key());
		assertFalse(first.equals(s.key()));
		assertTrue(((TextView) s.dialog.findViewById(R.id.wtx_headline))
				.getText().toString().contains("0.5"));

		java.util.List<EthWallet.HistoryRow> later =
				java.util.Collections.singletonList(named);
		assertNull(EthTxViews.successor(s.key(), later));
		assertTrue(EthTxViews.gone(s.key(), later));
		s.close();
		idle();
		assertFalse(s.isShowing());
		assertNull(s.key());
	}

	@Test
	public void anOpenBalanceChangeTakesTheRowThatNamesItsTransaction() {
		FragmentActivity a = host();
		WalletTxView change = EthTxViews.of(a, new EthUiProbe.Row()
				.amount(ONE_ETH).blocks(989, 1003).head(1003).provisional()
				.build(), WalletTxDates.NONE);
		WalletTxDetailScreen s = shown(a, change, new Probe());
		assertNull(idRow(s, 0).findViewById(R.id.wtx_row_copy));
		assertEquals(change.key, s.key());

		EthWallet.HistoryRow named = new EthUiProbe.Row().amount(ONE_ETH)
				.counterparty(EthAddress.parse(
						"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"))
				.hash(bytes(BARE)).blocks(1002, 1002).head(1003).confirming()
				.build();
		assertTrue(named == EthTxViews.successor(s.key(),
				java.util.Collections.singletonList(named)));
		WalletTxView exact = EthTxViews.of(a, named, WalletTxDates.NONE);
		s.update(exact);
		idle();
		assertTrue(s.isShowing());
		assertEquals(exact.key, s.key());
		View row = idRow(s, 0);
		assertEquals(WalletTxId.shorten(ETH_ID),
				valueOf(row).getText().toString());
		assertNotNull(row.findViewById(R.id.wtx_row_copy));
		StringBuilder all = new StringBuilder();
		for (int box : new int[] {R.id.wtx_details_rows,
				R.id.wtx_more_rows}) {
			LinearLayout rows = s.dialog.findViewById(box);
			for (int i = 0; i < rows.getChildCount(); i++) {
				TextView value = rows.getChildAt(i).findViewById(
						R.id.wtx_row_value);
				if (value != null) all.append(value.getText()).append('\n');
			}
		}
		assertTrue(all.toString(), all.toString().contains("1002"));
		assertTrue(all.toString(), all.toString().toLowerCase(
				java.util.Locale.ROOT).contains("5aae"));
		s.close();
	}
}
