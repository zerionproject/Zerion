package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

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
public class EthSwapHistoryTest {

	private static final String DOGE_ADDRESS =
			"DH5yaieqoZN36fDVciNyRueRGvGLR3mr7L";

	private static final class Asked implements EthSwapHistory.Host {
		final List<Dialog> tracked = new ArrayList<>();
		int refreshed;

		@Override
		public void refresh() {
			refreshed++;
		}

		@Override
		public void track(Dialog dialog) {
			tracked.add(dialog);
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

	private static SwapJournal.Record own(SwapJournal.Stage stage) {
		return new SwapJournal.Record("own-" + stage.name(), 1_700_000_000_000L,
				"w1", "w2", ThorAsset.ETH, ThorAsset.USDT,
				new BigInteger("100000000000000000"),
				new BigInteger("298000000"), new BigInteger("293000000"),
				"0x1111111111111111111111111111111111111111", "=:x", "0x00",
				55L, Collections.singletonList("ab12"), stage, "");
	}

	private static SwapJournal.Record outside(SwapJournal.Stage stage) {
		return new SwapJournal.Record("out-" + stage.name(), 1_700_000_100_000L,
				"b1", "", ThorAsset.BTC, SwapAsset.parse("DOGE.DOGE"),
				new BigInteger("1000000"), new BigInteger("150012345678"),
				new BigInteger("140000000000"), DOGE_ADDRESS, "=:d", "bc1q",
				55L, Arrays.asList("cd34", "ef56"), stage, "");
	}

	private static String allText(View v) {
		StringBuilder sb = new StringBuilder();
		collect(v, sb);
		return sb.toString();
	}

	private static void collect(View v, StringBuilder sb) {
		if (v.getVisibility() != View.VISIBLE) return;
		if (v instanceof TextView) {
			sb.append(((TextView) v).getText()).append('\n');
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				collect(g.getChildAt(i), sb);
			}
		}
	}

	@Test
	public void everyStoredStageHasOneStatusAndKeepsItsMeaning() {
		Map<SwapJournal.Stage, EthSwapHistory.Status> wanted =
				new EnumMap<>(SwapJournal.Stage.class);
		wanted.put(SwapJournal.Stage.PREPARED, EthSwapHistory.Status.WAITING);
		wanted.put(SwapJournal.Stage.SENT, EthSwapHistory.Status.WAITING);
		wanted.put(SwapJournal.Stage.NOT_SENT, EthSwapHistory.Status.FAILED);
		wanted.put(SwapJournal.Stage.OBSERVED,
				EthSwapHistory.Status.IN_PROGRESS);
		wanted.put(SwapJournal.Stage.SWAPPING,
				EthSwapHistory.Status.IN_PROGRESS);
		wanted.put(SwapJournal.Stage.OUTBOUND,
				EthSwapHistory.Status.IN_PROGRESS);
		wanted.put(SwapJournal.Stage.COMPLETED,
				EthSwapHistory.Status.COMPLETED);
		wanted.put(SwapJournal.Stage.REFUNDED, EthSwapHistory.Status.REFUNDED);
		wanted.put(SwapJournal.Stage.UNCLEAR, EthSwapHistory.Status.UNCLEAR);
		wanted.put(SwapJournal.Stage.CHECKING, EthSwapHistory.Status.UNCLEAR);
		assertEquals(SwapJournal.Stage.values().length, wanted.size());
		for (SwapJournal.Stage stage : SwapJournal.Stage.values()) {
			assertEquals(stage.name(), wanted.get(stage),
					EthSwapHistory.status(stage));
			boolean closed = EthSwapHistory.status(stage)
					== EthSwapHistory.Status.COMPLETED
					|| EthSwapHistory.status(stage)
					== EthSwapHistory.Status.REFUNDED
					|| EthSwapHistory.status(stage)
					== EthSwapHistory.Status.FAILED;
			assertEquals(stage.name(), !stage.open, closed);
		}

		FragmentActivity a = host();
		assertEquals("Waiting for deposit", a.getString(EthSwapHistory.label(
				EthSwapHistory.Status.WAITING)));
		assertEquals("In progress", a.getString(EthSwapHistory.label(
				EthSwapHistory.Status.IN_PROGRESS)));
		assertEquals("Completed", a.getString(EthSwapHistory.label(
				EthSwapHistory.Status.COMPLETED)));
		assertEquals("Refunded", a.getString(EthSwapHistory.label(
				EthSwapHistory.Status.REFUNDED)));
		assertEquals("Failed", a.getString(EthSwapHistory.label(
				EthSwapHistory.Status.FAILED)));
		assertEquals("Unclear", a.getString(EthSwapHistory.label(
				EthSwapHistory.Status.UNCLEAR)));

		assertEquals(R.attr.zerionColorAccentText, EthSwapHistory.colour(
				EthSwapHistory.Status.COMPLETED));
		assertEquals(R.attr.zerionColorDangerText, EthSwapHistory.colour(
				EthSwapHistory.Status.FAILED));
		assertEquals(R.attr.zerionColorDangerText, EthSwapHistory.colour(
				EthSwapHistory.Status.UNCLEAR));
		for (EthSwapHistory.Status calm : new EthSwapHistory.Status[] {
				EthSwapHistory.Status.WAITING,
				EthSwapHistory.Status.IN_PROGRESS,
				EthSwapHistory.Status.REFUNDED}) {
			assertEquals(R.attr.zerionColorOnSurface,
					EthSwapHistory.colour(calm));
		}
	}

	@Test
	public void aCompletedSwapShowsWhatWasPaidOutWithoutTheAboutSign() {
		SwapJournal.Record done = own(SwapJournal.Stage.COMPLETED);
		SwapJournal.Record paid = done.with(SwapJournal.Stage.COMPLETED,
				done.depositHashes, "EF", new BigInteger("297123456"));
		EthSwapHistory.Row plain = EthSwapHistory.row(done);
		assertFalse(plain.paidOut);
		assertEquals(EthSwapScreens.ABOUT + "298 USDT", plain.received);
		assertEquals(R.string.eth_sw9_receive_about, plain.receivedLabel());
		EthSwapHistory.Row row = EthSwapHistory.row(paid);
		assertTrue(row.paidOut);
		assertEquals("297.123456 USDT", row.received);
		assertEquals(R.string.eth_sw9_paid_out, row.receivedLabel());
		assertEquals(R.string.eth_sw9_wanted, EthSwapHistory.row(
				own(SwapJournal.Stage.REFUNDED)).receivedLabel());

		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapHistory.Screen screen = EthSwapHistory.open(a,
				Arrays.asList(paid, own(SwapJournal.Stage.SWAPPING)), asked);
		screen.dialog.show();
		idle();
		ViewGroup rows = screen.screen.root.findViewById(
				R.id.eth_sw9_history_rows);
		assertEquals("297.123456 USDT", ((TextView) rows.getChildAt(0)
				.findViewById(R.id.eth_sw9_row_received)).getText().toString());
		assertEquals(EthSwapScreens.ABOUT + "298 USDT",
				((TextView) rows.getChildAt(1).findViewById(
						R.id.eth_sw9_row_received)).getText().toString());
		rows.getChildAt(0).performClick();
		idle();
		String text = allText(asked.tracked.get(0).findViewById(
				R.id.vt_frame_content));
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_paid_out)
				+ "\nUSDT\n"));
		assertTrue(text, text.contains("\n297.123456 USDT\n"));
		assertFalse(text, text.contains(EthSwapScreens.ABOUT));
		assertFalse(text, text.contains(a.getString(
				R.string.eth_sw9_receive_about)));
	}

	@Test
	public void aRowShowsBothAssetsWhatWasPaidAndWhatIsExpected() {
		for (SwapJournal.Stage stage : SwapJournal.Stage.values()) {
			EthSwapHistory.Row row = EthSwapHistory.row(own(stage));
			assertEquals("own-" + stage.name(), row.id);
			assertEquals(SwapAsset.of(ThorAsset.ETH), row.from);
			assertEquals(SwapAsset.of(ThorAsset.USDT), row.to);
			assertEquals("0.1 ETH", row.paid);
			assertEquals(1_700_000_000_000L, row.at);
			assertEquals(EthSwapHistory.status(stage), row.status);
			assertEquals(EthSwapHistory.label(row.status), row.label);
			if (stage == SwapJournal.Stage.NOT_SENT
					|| stage == SwapJournal.Stage.REFUNDED) {
				assertNull(stage.name(), row.received);
			} else {
				assertEquals(stage.name(), EthSwapScreens.ABOUT + "298 USDT",
						row.received);
			}
		}
		EthSwapHistory.Row out = EthSwapHistory.row(
				outside(SwapJournal.Stage.SWAPPING));
		assertEquals(SwapAsset.of(ThorAsset.BTC), out.from);
		assertEquals("DOGE.DOGE", out.to.pool());
		assertEquals(EthSwapScreens.amount(ThorAsset.BTC,
				new BigInteger("1000000")), out.paid);
		assertEquals(EthSwapScreens.ABOUT + "1500.12345678 DOGE",
				out.received);
		assertEquals(R.string.eth_sw9_status_progress, out.label);

		assertEquals(R.string.eth_swap_stage_paid_out, EthSwapHistory.row(
				outside(SwapJournal.Stage.COMPLETED)).label);
		assertEquals(EthSwapHistory.Status.COMPLETED, EthSwapHistory.row(
				outside(SwapJournal.Stage.COMPLETED)).status);
		assertEquals(R.string.eth_swap_stage_completed, EthSwapHistory.row(
				own(SwapJournal.Stage.COMPLETED)).label);
		assertEquals(R.string.eth_swap_stage_refunded, EthSwapHistory.row(
				outside(SwapJournal.Stage.REFUNDED)).label);

		List<EthSwapHistory.Row> rows = EthSwapHistory.rows(Arrays.asList(
				outside(SwapJournal.Stage.SENT),
				own(SwapJournal.Stage.COMPLETED)));
		assertEquals(2, rows.size());
		assertEquals("out-SENT", rows.get(0).id);
		assertEquals("own-COMPLETED", rows.get(1).id);
	}

	private static void showsTheList(boolean rightToLeft) {
		FragmentActivity a = host();
		assertEquals(rightToLeft, a.getResources().getConfiguration()
				.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
		Asked asked = new Asked();
		EthSwapHistory.Screen screen = EthSwapHistory.open(a, Arrays.asList(
				outside(SwapJournal.Stage.SWAPPING),
				own(SwapJournal.Stage.REFUNDED),
				own(SwapJournal.Stage.UNCLEAR)), asked);
		screen.dialog.show();
		idle();
		assertTrue(SecureDialogs.isProtected(screen.dialog.getWindow()));
		View root = screen.screen.root;
		float density = a.getResources().getDisplayMetrics().density;
		for (int id : new int[] {R.id.eth_sw9_history_back,
				R.id.eth_sw9_history_refresh}) {
			View button = root.findViewById(id);
			assertNotNull(button.getContentDescription());
			assertEquals((int) (48 * density), button.getLayoutParams().width);
			assertEquals((int) (48 * density),
					button.getLayoutParams().height);
		}
		ViewGroup rows = root.findViewById(R.id.eth_sw9_history_rows);
		assertEquals(3, rows.getChildCount());
		assertEquals(View.GONE, root.findViewById(R.id.eth_sw9_history_empty)
				.getVisibility());

		View first = rows.getChildAt(0);
		String firstText = allText(first);
		assertEquals("BTC\nBTC\nBitcoin\n" + EthSwapScreens.amount(
				ThorAsset.BTC, new BigInteger("1000000"))
				+ "\nDOGE\nDOGE\nDogecoin\n" + EthSwapScreens.ABOUT
				+ "1500.12345678 DOGE\n" + a.getString(
				R.string.eth_sw9_status_progress) + "\n"
				+ ((TextView) first.findViewById(R.id.eth_sw9_row_date))
				.getText() + "\n", firstText);
		assertTrue(((TextView) first.findViewById(R.id.eth_sw9_row_date))
				.getText().length() > 0);
		assertEquals(a.getString(R.string.eth_sw9_swap_item,
				EthSwapScreens.amount(ThorAsset.BTC, new BigInteger("1000000")),
				EthSwapNames.spoken(a, SwapAsset.parse("DOGE.DOGE")),
				a.getString(R.string.eth_sw9_status_progress)),
				first.getContentDescription().toString());
		assertTrue(first.isClickable());
		assertEquals(rightToLeft ? 90f : -90f, first.findViewById(
				R.id.eth_sw9_row_arrow).getRotation(), 0f);
		TextView calm = first.findViewById(R.id.eth_sw9_row_status);
		assertEquals(MaterialColors.getColor(calm,
				R.attr.zerionColorOnSurface), calm.getCurrentTextColor());

		View refunded = rows.getChildAt(1);
		assertEquals(View.GONE, refunded.findViewById(
				R.id.eth_sw9_row_received).getVisibility());
		assertFalse(allText(refunded).contains(EthSwapScreens.ABOUT));
		assertEquals(a.getString(R.string.eth_swap_stage_refunded),
				((TextView) refunded.findViewById(R.id.eth_sw9_row_status))
						.getText().toString());
		assertTrue(allText(refunded).contains("USDT\nUSDT\nEthereum"
				+ EthSwapNames.GAP + "ERC-20\n"));

		TextView unclear = rows.getChildAt(2).findViewById(
				R.id.eth_sw9_row_status);
		assertEquals(a.getString(R.string.eth_sw9_status_unclear),
				unclear.getText().toString());
		assertEquals(MaterialColors.getColor(unclear,
				R.attr.zerionColorDangerText), unclear.getCurrentTextColor());

		root.measure(View.MeasureSpec.makeMeasureSpec(320,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				640, View.MeasureSpec.EXACTLY));
		root.layout(0, 0, 320, 640);
		for (int i = 0; i < rows.getChildCount(); i++) {
			View row = rows.getChildAt(i);
			assertTrue(row.getWidth() > 0 && row.getWidth() <= 320);
			assertTrue(row.getHeight() >= (int) (48 * density));
		}
		assertEquals(rightToLeft ? View.LAYOUT_DIRECTION_RTL
				: View.LAYOUT_DIRECTION_LTR, rows.getLayoutDirection());

		root.findViewById(R.id.eth_sw9_history_refresh).performClick();
		assertEquals(1, asked.refreshed);
		root.findViewById(R.id.eth_sw9_history_back).performClick();
		idle();
		assertFalse(screen.dialog.isShowing());
	}

	@Test
	public void theListShowsARowPerSwapWithItsStatus() {
		showsTheList(false);
	}

	@Test
	@Config(sdk = 29, qualifiers = "ar")
	public void theListReadsRightToLeft() {
		showsTheList(true);
	}

	@Test
	public void anEmptyHistorySaysSoInOneLine() {
		FragmentActivity a = host();
		EthSwapHistory.Screen screen = EthSwapHistory.open(a,
				Collections.emptyList(), new Asked());
		screen.dialog.show();
		idle();
		TextView empty = screen.screen.root.findViewById(
				R.id.eth_sw9_history_empty);
		assertEquals(View.VISIBLE, empty.getVisibility());
		assertEquals(a.getString(R.string.eth_swap_history_empty),
				empty.getText().toString());
		assertEquals(0, ((ViewGroup) screen.screen.root.findViewById(
				R.id.eth_sw9_history_rows)).getChildCount());
		screen.show(Collections.singletonList(
				own(SwapJournal.Stage.COMPLETED)));
		assertEquals(View.GONE, empty.getVisibility());
		screen.close();
	}

	@Test
	public void theDetailShowsTheWholeRecordWithCopyAndTheStatusCheck() {
		FragmentActivity a = host();
		Asked asked = new Asked();
		SwapJournal.Record open = outside(SwapJournal.Stage.OUTBOUND);
		EthSwapHistory.Screen screen = EthSwapHistory.open(a,
				Arrays.asList(open, own(SwapJournal.Stage.COMPLETED)), asked);
		screen.dialog.show();
		idle();
		ViewGroup rows = screen.screen.root.findViewById(
				R.id.eth_sw9_history_rows);
		rows.getChildAt(0).performClick();
		idle();
		assertEquals(1, asked.tracked.size());
		Dialog detail = asked.tracked.get(0);
		assertTrue(detail.isShowing());
		assertTrue(SecureDialogs.isProtected(detail.getWindow()));
		rows.getChildAt(1).performClick();
		idle();
		assertEquals(1, asked.tracked.size());

		View content = detail.findViewById(R.id.vt_frame_content);
		String text = allText(content);
		String paid = EthSwapScreens.amount(ThorAsset.BTC,
				new BigInteger("1000000"));
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_paid)
				+ "\nBTC\nBTC\nBitcoin\n" + paid + "\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_receive_about) + "\nDOGE\nDOGE\nDogecoin\n"
				+ EthSwapScreens.ABOUT + "1500.12345678 DOGE\n"));
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_stage)
				+ "\n" + a.getString(R.string.eth_swap_stage_outbound) + "\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_review_to_outside) + "\n" + DOGE_ADDRESS
				+ "\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_deposit_id) + "\ncd34\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_deposit_id) + "\nef56\n"));
		assertFalse(text.contains(a.getString(R.string.eth_sw9_payout_id)));
		assertEquals(a.getString(R.string.eth_sw9_status_progress),
				((TextView) content.findViewById(R.id.wtx_pill)).getText()
						.toString());
		assertEquals(paid, ((TextView) content.findViewById(
				R.id.wtx_headline)).getText().toString());

		ViewGroup details = content.findViewById(R.id.wtx_details_rows);
		float density = a.getResources().getDisplayMetrics().density;
		int copies = 0;
		View addressCopy = null;
		for (int i = 0; i < details.getChildCount(); i++) {
			View copy = details.getChildAt(i).findViewById(R.id.wtx_row_copy);
			if (copy == null) continue;
			copies++;
			assertNotNull(copy.getContentDescription());
			assertTrue(copy.getLayoutParams().width >= (int) (48 * density));
			assertTrue(copy.getLayoutParams().height >= (int) (48 * density));
			TextView value = details.getChildAt(i).findViewById(
					R.id.wtx_row_value);
			if (value.getText().toString().equals(DOGE_ADDRESS)) {
				addressCopy = copy;
			}
		}
		assertEquals(3, copies);
		assertNotNull(addressCopy);
		addressCopy.performClick();
		idle();
		ClipboardManager cm = (ClipboardManager) a.getSystemService(
				Context.CLIPBOARD_SERVICE);
		assertEquals(DOGE_ADDRESS, cm.getPrimaryClip().getItemAt(0).getText()
				.toString());

		ViewGroup actions = content.findViewById(R.id.wtx_actions);
		assertEquals(1, actions.getChildCount());
		assertEquals(a.getString(R.string.eth_swap_refresh),
				((TextView) actions.getChildAt(0)).getText().toString());
		actions.getChildAt(0).performClick();
		assertEquals(1, asked.refreshed);

		screen.show(Arrays.asList(open.with(SwapJournal.Stage.COMPLETED,
				open.depositHashes, "FEED"),
				own(SwapJournal.Stage.COMPLETED)));
		String after = allText(content);
		assertTrue(after, after.contains(a.getString(
				R.string.eth_sw9_payout_id) + "\nFEED\n"));
		assertTrue(after, after.contains(a.getString(R.string.eth_sw9_stage)
				+ "\n" + a.getString(R.string.eth_swap_stage_paid_out) + "\n"));
		assertEquals(a.getString(R.string.eth_swap_stage_paid_out),
				((TextView) content.findViewById(R.id.wtx_pill)).getText()
						.toString());
		assertEquals(0, actions.getChildCount());
		assertTrue(detail.isShowing());

		for (String none : new String[] {"", "0", "00000000000000000000"
				+ "00000000000000000000000000000000000000000000"}) {
			screen.show(Arrays.asList(open.with(SwapJournal.Stage.COMPLETED,
					open.depositHashes, none),
					own(SwapJournal.Stage.COMPLETED)));
			String shown = allText(content);
			assertFalse(shown, shown.contains(a.getString(
					R.string.eth_sw9_payout_id)));
			assertFalse(shown, shown.contains("\n" + (none.isEmpty() ? "0"
					: none) + "\n"));
			assertTrue(shown, shown.contains(a.getString(
					R.string.eth_sw9_deposit_id) + "\ncd34\n"));
		}

		screen.close();
		idle();
		assertFalse(detail.isShowing());
		assertFalse(screen.dialog.isShowing());
	}

	@Test
	public void aRecordToAnOwnWalletShowsTheAddressUnderRecipient() {
		FragmentActivity a = host();
		Asked asked = new Asked();
		SwapJournal.Record failed = own(SwapJournal.Stage.NOT_SENT);
		EthSwapHistory.Screen screen = EthSwapHistory.open(a,
				Collections.singletonList(failed), asked);
		screen.dialog.show();
		idle();
		((ViewGroup) screen.screen.root.findViewById(
				R.id.eth_sw9_history_rows)).getChildAt(0).performClick();
		idle();
		Dialog detail = asked.tracked.get(0);
		String text = allText(detail.findViewById(R.id.vt_frame_content));
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_recipient)
				+ "\n" + failed.destination + "\n"));
		assertFalse(text.contains(a.getString(
				R.string.eth_swap_review_to_outside)));
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_wanted)
				+ "\nUSDT\nUSDT\nEthereum" + EthSwapNames.GAP + "ERC-20\n"
				+ a.getString(R.string.eth_sw9_stage)));
		assertFalse(text.contains(a.getString(
				R.string.eth_sw9_receive_about)));
		assertFalse(text.contains(EthSwapScreens.ABOUT));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_swap_stage_not_sent)));
		assertEquals(a.getString(R.string.eth_sw9_status_failed),
				((TextView) detail.findViewById(R.id.wtx_pill)).getText()
						.toString());
		assertEquals(0, ((ViewGroup) detail.findViewById(R.id.wtx_actions))
				.getChildCount());
		detail.findViewById(R.id.vt_frame_primary).performClick();
		idle();
		assertFalse(detail.isShowing());
		((ViewGroup) screen.screen.root.findViewById(
				R.id.eth_sw9_history_rows)).getChildAt(0).performClick();
		idle();
		assertEquals(2, asked.tracked.size());
		assertTrue(asked.tracked.get(1).isShowing());
		screen.close();
	}

	private static EthSwapViewModel.Records answer(long request,
			String walletId, boolean bitcoin) {
		return new EthSwapViewModel.Records(request, walletId, bitcoin,
				Collections.<SwapJournal.Record>emptyList(), 0);
	}

	@Test
	public void aHistoryTakesOnlyTheAnswerToItsOwnLatestRequest() {
		EthSwapHistory.Asked asked = new EthSwapHistory.Asked();
		assertFalse(asked.waiting());
		assertFalse(asked.takes(answer(4L, "b1", true), "b1", true, true));
		assertFalse(asked.takes(null, "b1", true, true));

		asked.ask(7L);
		assertTrue(asked.waiting());
		assertFalse(asked.takes(null, "b1", true, true));
		assertFalse(asked.takes(answer(6L, "w1", false), "b1", true, true));
		assertFalse(asked.takes(answer(6L, "b1", true), "b1", true, true));
		assertFalse(asked.takes(answer(7L, "b1", true), "b1", true, false));
		assertFalse(asked.takes(answer(7L, "b1", false), "b1", true, true));
		assertFalse(asked.takes(answer(7L, "b1", true), "b1", false, true));
		assertFalse(asked.takes(answer(7L, "b1", true), "b2", true, true));
		assertFalse(asked.takes(answer(7L, "b1", true), null, true, true));
		assertTrue(asked.waiting());
		assertTrue(asked.takes(answer(7L, "b1", true), "b1", true, true));
		assertFalse(asked.waiting());
		assertFalse(asked.takes(answer(7L, "b1", true), "b1", true, true));

		asked.ask(8L);
		asked.ask(9L);
		assertFalse(asked.takes(answer(8L, "b1", true), "b1", true, true));
		assertTrue(asked.takes(answer(9L, "b1", true), "b1", true, true));

		asked.ask(10L);
		asked.drop();
		assertFalse(asked.waiting());
		assertFalse(asked.takes(answer(10L, "b1", true), "b1", true, true));

		asked.ask(11L);
		EthSwapViewModel.Records failed = new EthSwapViewModel.Records(11L,
				"w1", false, null, R.string.eth_error_session);
		assertTrue(asked.takes(failed, "w1", false, true));
		assertEquals(R.string.eth_error_session,
				EthSwapHistory.unreadText(failed.error, false));
		assertEquals(R.string.eth_sw9_history_needs_ethereum,
				EthSwapHistory.unreadText(failed.error, true));
		assertEquals(R.string.eth_error_storage,
				EthSwapHistory.unreadText(R.string.eth_error_storage, true));
		assertEquals(R.string.eth_error_generic,
				EthSwapHistory.unreadText(0, true));
		assertEquals(R.string.eth_error_generic,
				EthSwapHistory.unreadText(0, false));
	}

	@Test
	public void aRefundThatPaidOutAPartShowsThatAmountInItsDetail() {
		FragmentActivity a = host();
		Asked asked = new Asked();
		SwapJournal.Record bare = own(SwapJournal.Stage.REFUNDED);
		SwapJournal.Record part = bare.with(SwapJournal.Stage.REFUNDED,
				bare.depositHashes, "BEEF", new BigInteger("29712345"));
		assertEquals("29.712345 USDT", EthSwapHistory.paidWithRefund(part));
		assertNull(EthSwapHistory.paidWithRefund(bare));
		SwapJournal.Record done = own(SwapJournal.Stage.COMPLETED);
		assertNull(EthSwapHistory.paidWithRefund(done.with(
				SwapJournal.Stage.COMPLETED, done.depositHashes, "EF",
				new BigInteger("297123456"))));
		EthSwapHistory.Row row = EthSwapHistory.row(part);
		assertNull(row.received);
		assertFalse(row.paidOut);
		assertEquals(EthSwapHistory.Status.REFUNDED, row.status);

		EthSwapHistory.Screen screen = EthSwapHistory.open(a,
				Collections.singletonList(part), asked);
		screen.dialog.show();
		idle();
		ViewGroup rows = screen.screen.root.findViewById(
				R.id.eth_sw9_history_rows);
		assertEquals(View.GONE, rows.getChildAt(0).findViewById(
				R.id.eth_sw9_row_received).getVisibility());
		rows.getChildAt(0).performClick();
		idle();
		View content = asked.tracked.get(0).findViewById(
				R.id.vt_frame_content);
		String text = allText(content);
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_paid_out)
				+ "\nUSDT\n"));
		assertTrue(text, text.contains("\n29.712345 USDT\n"));
		assertFalse(text, text.contains(a.getString(R.string.eth_sw9_wanted)));
		assertFalse(text, text.contains(EthSwapScreens.ABOUT));
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_stage)
				+ "\n" + a.getString(R.string.eth_swap_stage_refunded)
				+ "\n"));
		assertTrue(text, text.contains("\n" + a.getString(
				R.string.wallet_tx_id_label) + "\nBEEF\n"));

		screen.show(Collections.singletonList(bare));
		String plain = allText(content);
		assertTrue(plain, plain.contains(a.getString(R.string.eth_sw9_wanted)
				+ "\nUSDT\n"));
		assertFalse(plain, plain.contains(a.getString(
				R.string.eth_sw9_paid_out)));
		assertFalse(plain, plain.contains("29.712345"));
		screen.close();
	}

	@Test
	public void aRefundIsShownUnderTheNeutralTransactionLabel() {
		FragmentActivity a = host();
		Asked asked = new Asked();
		SwapJournal.Record open = outside(SwapJournal.Stage.OUTBOUND);
		SwapJournal.Record back = open.with(SwapJournal.Stage.REFUNDED,
				open.depositHashes, "BEEF");
		assertEquals(R.string.wallet_tx_id_label,
				EthSwapHistory.outIdLabel(back));
		assertEquals(R.string.eth_sw9_payout_id, EthSwapHistory.outIdLabel(
				open.with(SwapJournal.Stage.COMPLETED, open.depositHashes,
						"FEED")));
		EthSwapHistory.Screen screen = EthSwapHistory.open(a,
				Collections.singletonList(back), asked);
		screen.dialog.show();
		idle();
		((ViewGroup) screen.screen.root.findViewById(
				R.id.eth_sw9_history_rows)).getChildAt(0).performClick();
		idle();
		Dialog detail = asked.tracked.get(0);
		View content = detail.findViewById(R.id.vt_frame_content);
		String text = allText(content);
		assertTrue(text, text.contains("\n" + a.getString(
				R.string.wallet_tx_id_label) + "\nBEEF\n"));
		assertFalse(text, text.contains(a.getString(
				R.string.eth_sw9_payout_id)));
		assertTrue(text, text.contains(a.getString(R.string.eth_sw9_stage)
				+ "\n" + a.getString(R.string.eth_swap_stage_refunded)
				+ "\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_deposit_id) + "\ncd34\n"));

		screen.show(Collections.singletonList(open.with(
				SwapJournal.Stage.COMPLETED, open.depositHashes, "FEED")));
		String paid = allText(content);
		assertTrue(paid, paid.contains(a.getString(
				R.string.eth_sw9_payout_id) + "\nFEED\n"));
		assertFalse(paid, paid.contains("\n" + a.getString(
				R.string.wallet_tx_id_label) + "\n"));
		screen.close();
	}

	@Test
	public void checkingTheStatusShowsInTheListAndAFailureOffersToTryAgain() {
		FragmentActivity a = host();
		Asked asked = new Asked();
		EthSwapHistory.Screen screen = EthSwapHistory.open(a,
				Collections.singletonList(own(SwapJournal.Stage.SWAPPING)),
				asked);
		screen.dialog.show();
		idle();
		View root = screen.screen.root;
		View refresh = root.findViewById(R.id.eth_sw9_history_refresh);
		View inline = root.findViewById(R.id.eth_ux10_inline);
		String checking = a.getString(R.string.eth_ux10_swap_status_checking);
		String failed = a.getString(
				R.string.eth_swap_error_network_unreachable);
		assertFalse(screen.checkingNow());
		assertEquals(View.GONE, inline.getVisibility());
		assertTrue(refresh.isEnabled());

		screen.checking();
		assertTrue(screen.checkingNow());
		assertFalse(refresh.isEnabled());
		assertEquals(View.VISIBLE, inline.getVisibility());
		assertEquals(checking, ((TextView) root.findViewById(
				R.id.eth_ux10_inline_text)).getText().toString());
		assertEquals(View.VISIBLE, root.findViewById(
				R.id.eth_ux10_inline_spinner).getVisibility());
		assertEquals(View.GONE, root.findViewById(
				R.id.eth_ux10_inline_actions).getVisibility());
		assertTrue(screen.dialog.isShowing());

		((ViewGroup) root.findViewById(R.id.eth_sw9_history_rows))
				.getChildAt(0).performClick();
		idle();
		Dialog detail = asked.tracked.get(0);
		com.google.android.material.button.MaterialButton check =
				(com.google.android.material.button.MaterialButton)
						((ViewGroup) detail.findViewById(R.id.wtx_actions))
								.getChildAt(0);
		assertFalse(check.isEnabled());
		assertEquals(checking, check.getText().toString());

		screen.failed(R.string.eth_swap_error_network_unreachable);
		assertFalse(screen.checkingNow());
		assertTrue(refresh.isEnabled());
		assertEquals(failed, screen.failure().toString());
		assertEquals(View.GONE, root.findViewById(
				R.id.eth_ux10_inline_spinner).getVisibility());
		assertEquals(View.VISIBLE, root.findViewById(
				R.id.eth_ux10_inline_retry).getVisibility());
		assertTrue(check.isEnabled());
		assertEquals(a.getString(R.string.eth_swap_refresh),
				check.getText().toString());
		assertEquals(failed, org.robolectric.shadows.ShadowToast
				.getTextOfLatestToast());
		assertEquals(0, asked.refreshed);
		root.findViewById(R.id.eth_ux10_inline_retry).performClick();
		assertEquals(1, asked.refreshed);
		check.performClick();
		assertEquals(2, asked.refreshed);

		screen.checking();
		assertFalse(check.isEnabled());
		screen.show(Collections.singletonList(
				own(SwapJournal.Stage.SWAPPING)));
		assertFalse(screen.checkingNow());
		assertTrue(refresh.isEnabled());
		assertEquals(View.GONE, inline.getVisibility());
		assertEquals("", screen.failure().toString());
		com.google.android.material.button.MaterialButton rebuilt =
				(com.google.android.material.button.MaterialButton)
						((ViewGroup) detail.findViewById(R.id.wtx_actions))
								.getChildAt(0);
		assertTrue(rebuilt.isEnabled());
		assertEquals(a.getString(R.string.eth_swap_refresh),
				rebuilt.getText().toString());

		screen.failed(R.string.eth_swap_error_off);
		assertEquals(View.GONE, root.findViewById(
				R.id.eth_ux10_inline_actions).getVisibility());
		screen.close();
	}
}
