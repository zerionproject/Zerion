package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.res.Resources;
import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.maxfont.MaxFontTest;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.swap.SwapAddressKit;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, qualifiers = "w320dp-h640dp-xhdpi")
public class EthSwapLargestFontTest extends MaxFontTest {

	private static final WalletBalanceCache.Asset ETH =
			WalletBalanceCache.Asset.ETH;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;
	private static final String DOGE_ADDRESS =
			"DH5yaieqoZN36fDVciNyRueRGvGLR3mr7L";
	private static final String TRON_POOL =
			"TRON.USDT-TR7NHQJEKQXGTCI8Q8ZY4PL8OTSZGJLJ6T";

	private static class Asked implements EthSwapScreens.FormHost,
			EthSwapScreens.BitcoinFormHost, EthSwapScreens.ReviewHost,
			EthSwapHistory.Host {
		final List<Dialog> tracked = new ArrayList<>();
		long ticket = 40L;

		@Override
		public void scan(SwapChain chain) {
		}

		@Override
		public void track(Dialog dialog) {
			tracked.add(dialog);
		}

		@Override
		public void caseChecked(SwapChain chain, String entered) {
		}

		@Override
		public long checkWallet(String walletId, char[] password) {
			return EthSwapScreens.NO_REQUEST;
		}

		@Override
		public void dropChecked(ThorSwapService.CheckedWallet wallet) {
		}

		@Override
		public long preview(ThorAsset from, BigInteger amount, SwapAsset to) {
			return ++ticket;
		}

		@Override
		public void quote(ThorSwapService.Request request) {
		}

		@Override
		public void quote(String ethWalletId, SwapAsset to,
				String outsideAddress, ThorSwapService.CheckedWallet checked,
				long amountSat, int toleranceBps) {
		}

		@Override
		public void confirm(char[] credential, char[] walletPassword) {
		}

		@Override
		public void cancelled() {
		}

		@Override
		public void refresh() {
		}
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static int px(View v, int dp) {
		return Math.round(dp * v.getResources().getDisplayMetrics().density);
	}

	private static void settle(View root) {
		assertEquals(MAX_FONT_SCALE,
				root.getResources().getConfiguration().fontScale, 0.001f);
		for (int i = 0; i < 3; i++) {
			layoutIn(root, px(root, 320), px(root, 640));
			idle();
		}
		layoutIn(root, px(root, 320), px(root, 640));
	}

	private static String name(View v) {
		String id = "view";
		try {
			if (v.getId() != View.NO_ID) {
				id = v.getResources().getResourceEntryName(v.getId());
			}
		} catch (Resources.NotFoundException unnamed) {
			id = "view";
		}
		return v instanceof TextView
				? id + " \"" + ((TextView) v).getText() + "\"" : id;
	}

	private static void texts(View v, List<TextView> out) {
		if (v.getVisibility() != View.VISIBLE) return;
		if (v instanceof TextView) {
			if (((TextView) v).length() > 0) out.add((TextView) v);
			return;
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				texts(g.getChildAt(i), out);
			}
		}
	}

	private static void placed(View v, View root, List<String> problems) {
		int left = 0;
		int top = 0;
		boolean scrolls = false;
		View cur = v;
		while (cur != root) {
			View parent = (View) cur.getParent();
			left += cur.getLeft() - parent.getScrollX();
			top += cur.getTop() - parent.getScrollY();
			scrolls |= parent instanceof ScrollView;
			if (left < 0 || left + v.getWidth() > parent.getWidth()) {
				problems.add("past the side of " + name(parent) + ": "
						+ name(v));
			}
			if (!scrolls && (top < 0
					|| top + v.getHeight() > parent.getHeight() + 1)) {
				problems.add("past the end of " + name(parent) + ": "
						+ name(v));
			}
			cur = parent;
		}
	}

	private static List<String> problems(View root, View within,
			int... skipped) {
		List<TextView> all = new ArrayList<>();
		texts(within, all);
		List<String> problems = new ArrayList<>();
		for (TextView t : all) {
			boolean skip = t instanceof WalletTxIdText;
			for (int id : skipped) skip |= t.getId() == id;
			if (skip) continue;
			Layout l = t.getLayout();
			if (l == null) {
				problems.add("not laid out: " + name(t));
				continue;
			}
			if (ellipsized(t)) problems.add("cut short: " + name(t));
			int max = t.getMaxLines();
			if (max > 0 && l.getLineCount() > max) {
				problems.add("lines dropped: " + name(t));
			}
			int room = t.getWidth() - t.getCompoundPaddingLeft()
					- t.getCompoundPaddingRight();
			for (int i = 0; i < l.getLineCount(); i++) {
				if (l.getLineMax(i) > room + 1) {
					problems.add("too wide: " + name(t));
					break;
				}
			}
			if (l.getHeight() + t.getCompoundPaddingTop()
					+ t.getCompoundPaddingBottom() > t.getHeight() + 1) {
				problems.add("too tall for its box: " + name(t));
			}
			placed(t, root, problems);
		}
		return problems;
	}

	private static void whole(View root, View within, int... skipped) {
		List<String> problems = problems(root, within, skipped);
		assertEquals(String.join("\n", problems), 0, problems.size());
	}

	private static ScrollView scrollOf(View inside) {
		View cur = inside;
		while (!(cur instanceof ScrollView)) cur = (View) cur.getParent();
		return (ScrollView) cur;
	}

	private static void reachable(View root, View button, View lastInScroll) {
		int[] at = boundsIn(button, root);
		assertTrue(name(button), at[0] >= 0 && at[2] <= root.getWidth());
		assertTrue(name(button), at[1] >= 0 && at[3] <= root.getHeight());
		assertTrue(name(button), button.getHeight() >= px(root, 48));
		ScrollView scroll = scrollOf(lastInScroll);
		View content = scroll.getChildAt(0);
		int[] box = boundsIn(scroll, root);
		assertTrue("the button sits under the scrolling part",
				at[1] >= box[3]);
		assertTrue("the scrolling part keeps some room",
				scroll.getHeight() >= px(root, 96));
		int hidden = content.getHeight() - scroll.getHeight();
		if (hidden > 0) {
			assertTrue(scroll.canScrollVertically(1));
			scroll.scrollTo(0, hidden);
			int[] last = boundsIn(lastInScroll, scroll);
			assertTrue(name(lastInScroll), last[3] <= scroll.getHeight());
			scroll.scrollTo(0, 0);
		}
	}

	private static EthBalances balances() {
		Map<WalletBalanceCache.Asset, BigInteger> held =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		held.put(ETH, new BigInteger("2345678900000000000000"));
		held.put(USDT, new BigInteger("1234567890123"));
		return new EthBalances(held,
				EnumSet.noneOf(WalletBalanceCache.Asset.class),
				BigInteger.TEN, 1L);
	}

	private static EthSwapScreens.Prices prices() {
		return new EthSwapScreens.Prices() {
			@Override
			public BigDecimal price(ThorAsset asset) {
				if (asset == ThorAsset.ETH) return new BigDecimal("2990.61");
				if (asset == ThorAsset.BTC) return new BigDecimal("98765.43");
				return asset == ThorAsset.USDT ? BigDecimal.ONE : null;
			}

			@Override
			public String currency() {
				return "USD";
			}
		};
	}

	private static List<SwapAsset> wideList() {
		return Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.ETH), SwapAsset.of(ThorAsset.DAI),
				SwapAsset.of(ThorAsset.USDT), SwapAsset.parse("DOGE.DOGE"),
				SwapAsset.parse(TRON_POOL));
	}

	private static void type(EthSwapScreens.Form f, String text) {
		((EditText) f.screen.root.findViewById(R.id.eth_swap_amount))
				.setText(text);
		shadowOf(Looper.getMainLooper()).idleFor(700L, TimeUnit.MILLISECONDS);
	}

	@Test
	public void theFormOfAnEthereumWalletKeepsEveryAmountTagAndTheButton() {
		Largest a = activity();
		Asked asked = new Asked();
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				() -> Collections.singletonList(new EthViewModel.WalletItem(
						"w1", "Own", false, Arrays.asList(ETH, DAI, USDT))),
				Collections::emptyList, () -> {
				}, Arrays.asList(ETH, DAI, USDT), balances(), asked);
		f.dialog.show();
		idle();
		View root = f.screen.root;
		f.offered(wideList());
		f.prices(prices());
		type(f, "1234.5678");
		BigInteger paid = new BigInteger("1234567800000000000000");
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				new ThorSwapService.Preview(ThorAsset.ETH,
						SwapAsset.of(ThorAsset.USDT), paid,
						ThorAsset.ETH.to1e8(paid),
						new BigInteger("369123456789012"),
						new BigInteger("150000000"), 630L,
						new BigInteger("1000")), 0)));
		settle(root);
		assertEquals("1234.5678", ((TextView) root.findViewById(
				R.id.eth_swap_amount)).getText().toString());
		String got = ((TextView) root.findViewById(R.id.eth_swap_to_amount))
				.getText().toString();
		assertTrue(got, got.startsWith(EthSwapScreens.ABOUT + "3691234.5"));
		assertEquals(View.VISIBLE, root.findViewById(R.id.eth_swap_to_value)
				.getVisibility());
		assertEquals(View.VISIBLE, root.findViewById(R.id.eth_swap_rate)
				.getVisibility());
		assertEquals(View.VISIBLE, root.findViewById(R.id.eth_swap_flip)
				.getVisibility());
		whole(root, root);
		reachable(root, f.review, root.findViewById(R.id.eth_swap_time_row));
		View flip = root.findViewById(R.id.eth_swap_flip);
		assertTrue(flip.getWidth() >= px(root, 48));
		assertTrue(flip.getHeight() >= px(root, 48));
		int[] round = boundsIn(flip, root);
		List<TextView> all = new ArrayList<>();
		texts((View) flip.getParent(), all);
		assertTrue(all.size() > 10);
		for (TextView t : all) {
			int[] at = boundsIn(t, root);
			assertFalse(name(t), at[0] < round[2] && round[0] < at[2]
					&& at[1] < round[3] && round[1] < at[3]);
		}
		assertTrue(((EthSwapPairRow) root.findViewById(
				R.id.eth_swap_recipient_row)).stacked());
		View recipient = root.findViewById(R.id.eth_swap_recipient);
		View paste = root.findViewById(R.id.eth_swap_address_paste);
		assertTrue(boundsIn(paste, root)[1] >= boundsIn(recipient, root)[3]);
		assertEquals(root.findViewById(R.id.eth_swap_recipient_row).getWidth(),
				recipient.getWidth());
		f.dialog.dismiss();
	}

	@Test
	public void atTheUsualFontTheRowsStaySideBySide() throws Exception {
		Normal a = normalActivity();
		Asked asked = new Asked();
		EthSwapScreens.Form f = EthSwapScreens.openForm(a, "w1",
				() -> Collections.singletonList(new EthViewModel.WalletItem(
						"w1", "Own", false, Arrays.asList(ETH, DAI, USDT))),
				Collections::emptyList, () -> {
				}, Arrays.asList(ETH, DAI, USDT), balances(), asked);
		f.dialog.show();
		idle();
		View root = f.screen.root;
		for (int i = 0; i < 2; i++) {
			layoutIn(root, px(root, 360), px(root, 640));
			idle();
		}
		EthSwapPairRow to = root.findViewById(R.id.eth_swap_recipient_row);
		assertFalse(to.stacked());
		View recipient = root.findViewById(R.id.eth_swap_recipient);
		View paste = root.findViewById(R.id.eth_swap_address_paste);
		View scan = root.findViewById(R.id.eth_swap_address_scan);
		int[] button = boundsIn(recipient, to);
		int[] first = boundsIn(paste, to);
		int[] second = boundsIn(scan, to);
		assertEquals(0, button[0]);
		assertEquals(button[2] + px(root, 8), first[0]);
		assertEquals(first[2] + px(root, 8), second[0]);
		assertEquals(to.getWidth(), second[2]);
		assertEquals(px(root, 48), paste.getWidth());
		assertEquals(px(root, 48), scan.getHeight());
		whole(root, root);
		f.dialog.dismiss();

		EthSwapHistory.Screen screen = EthSwapHistory.open(a, Arrays.asList(
				short298(), paidOut()), asked);
		screen.dialog.show();
		idle();
		View list = screen.screen.root;
		for (int i = 0; i < 2; i++) {
			layoutIn(list, px(list, 360), px(list, 640));
			idle();
		}
		ViewGroup rows = list.findViewById(R.id.eth_sw9_history_rows);
		EthSwapPairRow plain = rows.getChildAt(0).findViewById(
				R.id.eth_sw9_row_assets);
		assertFalse(plain.stacked());
		View from = plain.getChildAt(0);
		View target = plain.getChildAt(1);
		assertEquals(from.getWidth(), target.getWidth());
		assertEquals(from.getTop(), target.getTop());
		assertEquals(from.getRight(), target.getLeft());
		assertFalse(((EthSwapPairRow) rows.getChildAt(1).findViewById(
				R.id.eth_sw9_row_assets)).stacked());
		View date = rows.getChildAt(0).findViewById(R.id.eth_sw9_row_date);
		View status = rows.getChildAt(0).findViewById(R.id.eth_sw9_row_status);
		EthSwapPairRow line = (EthSwapPairRow) date.getParent();
		assertFalse(line.stacked());
		assertEquals(line.getWidth(), date.getRight());
		assertEquals(0, boundsIn(status, line)[0]);
		assertTrue(status.getWidth() < line.getWidth() / 2);
		whole(list, list);
		screen.dialog.dismiss();

		ThorSwapTestKit kit = new ThorSwapTestKit();
		EthSwapScreens.Review review = EthSwapScreens.openReview(a,
				kit.service.quote(kit.ethToUsdt()), "Own", false, true, asked);
		review.dialog.show();
		idle();
		ViewGroup pairs = review.dialog.findViewById(
				R.id.eth_swap_review_rows);
		View sheet = pairs.getRootView();
		for (int i = 0; i < 2; i++) {
			layoutIn(sheet, px(sheet, 360), px(sheet, 640));
			idle();
		}
		int beside = 0;
		for (int i = 0; i < pairs.getChildCount(); i++) {
			if (!(pairs.getChildAt(i) instanceof EthSwapPairRow)) continue;
			EthSwapPairRow pair = (EthSwapPairRow) pairs.getChildAt(i);
			if (pair.stacked()) continue;
			beside++;
			View label = pair.getChildAt(0);
			View value = pair.getChildAt(1);
			assertEquals(0, label.getLeft());
			assertEquals(pair.getWidth(), value.getRight());
			assertEquals(label.getRight() + px(sheet, 12), value.getLeft());
		}
		assertTrue(beside > 0);
		whole(sheet, sheet);
		review.close();
	}

	private static SwapJournal.Record short298() {
		return new SwapJournal.Record("short", 1_700_000_000_000L, "w1", "w2",
				ThorAsset.ETH, ThorAsset.USDT,
				new BigInteger("100000000000000000"),
				new BigInteger("298000000"), new BigInteger("293000000"),
				"0x1111111111111111111111111111111111111111", "=:x", "0x00",
				55L, Collections.singletonList("ab12"),
				SwapJournal.Stage.SWAPPING, "");
	}

	@Test
	public void theFormOfABitcoinWalletKeepsTheMinimumLineAndTheAddressBox()
			throws Exception {
		Largest a = activity();
		Asked asked = new Asked();
		EthSwapScreens.Form f = EthSwapScreens.openBitcoinForm(a, "Savings",
				Collections.singletonList(new VaultViewModel.SwapTarget("w1",
						"First", false, Arrays.asList(ETH, USDT))),
				2_100_000_000L, asked);
		f.dialog.show();
		idle();
		View root = f.screen.root;
		f.offered(wideList());
		f.prices(prices());
		f.receiver.select(SwapAsset.parse(TRON_POOL));
		((EditText) root.findViewById(R.id.eth_swap_address)).setText(
				SwapAddressKit.sample(SwapChain.TRON));
		type(f, "0.00012345");
		BigInteger paid = new BigInteger("12345");
		assertTrue(f.previewed(new EthSwapViewModel.Previewed(asked.ticket,
				ThorSwapService.Preview.tooSmall(ThorAsset.BTC,
						SwapAsset.parse(TRON_POOL), paid, paid,
						new BigInteger("183601")), 0)));
		settle(root);
		TextView note = root.findViewById(R.id.eth_swap_to_note);
		assertEquals(View.VISIBLE, note.getVisibility());
		assertEquals(a.getString(R.string.eth_sw9_preview_minimum,
				EthSwapScreens.amount(ThorAsset.BTC, new BigInteger("183601"))),
				note.getText().toString());
		assertEquals(View.VISIBLE, root.findViewById(R.id.eth_swap_to_asset_id)
				.getVisibility());
		assertEquals(View.GONE, root.findViewById(R.id.eth_swap_flip)
				.getVisibility());
		whole(root, root);
		reachable(root, f.review, root.findViewById(R.id.eth_swap_keeper));
		f.dialog.dismiss();
	}

	@Test
	public void theReviewKeepsEveryAmountTagAndTheButton() throws Exception {
		Largest a = activity();
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		String tron = SwapAddressKit.sample(SwapChain.TRON);
		ThorSwapService.Review r = kit.service.quote(
				kit.ethToOutside(TRON_POOL, tron));
		EthSwapScreens.Review screen = EthSwapScreens.openReview(a, r, "Own",
				true, true, new Asked());
		screen.dialog.show();
		idle();
		View rows = screen.dialog.findViewById(R.id.eth_swap_review_rows);
		View root = rows.getRootView();
		settle(root);
		TextView receive = root.findViewById(R.id.eth_swap_review_receive);
		assertTrue(receive.getText().toString(), receive.getText().toString()
				.startsWith(EthSwapScreens.ABOUT));
		assertEquals(tron, ((TextView) root.findViewById(
				R.id.eth_swap_review_destination)).getText().toString());
		whole(root, root);
		int stacked = 0;
		ViewGroup pairs = (ViewGroup) rows;
		for (int i = 0; i < pairs.getChildCount(); i++) {
			if (pairs.getChildAt(i) instanceof EthSwapPairRow
					&& ((EthSwapPairRow) pairs.getChildAt(i)).stacked()) {
				stacked++;
				View label = ((ViewGroup) pairs.getChildAt(i)).getChildAt(0);
				View value = ((ViewGroup) pairs.getChildAt(i)).getChildAt(1);
				assertEquals(label.getLeft(), value.getLeft());
				assertEquals(label.getBottom() + px(root, 2), value.getTop());
			}
		}
		assertTrue(stacked > 0);
		View confirm = root.findViewById(R.id.vt_frame_primary);
		assertEquals(View.VISIBLE, confirm.getVisibility());
		reachable(root, confirm, root.findViewById(
				R.id.eth_swap_til_wallet_password));
		screen.close();
	}

	private static SwapJournal.Record paidOut() {
		return new SwapJournal.Record("done", 1_700_000_100_000L, "b1", "",
				ThorAsset.BTC, SwapAsset.parse("DOGE.DOGE"),
				new BigInteger("123456789"), new BigInteger("150012345678"),
				new BigInteger("140000000000"), DOGE_ADDRESS, "=:d", "bc1q",
				55L, Arrays.asList("cd34", "ef56"),
				SwapJournal.Stage.COMPLETED, "AB12",
				new BigInteger("149876543210"));
	}

	private static SwapJournal.Record open(String id, SwapJournal.Stage stage) {
		return new SwapJournal.Record(id, 1_700_000_000_000L, "w1", "w2",
				ThorAsset.ETH, ThorAsset.USDT,
				new BigInteger("1234567800000000000000"),
				new BigInteger("3691234567890"),
				new BigInteger("3600000000000"),
				"0x1111111111111111111111111111111111111111", "=:x", "0x00",
				55L, Collections.singletonList("ab12"), stage, "");
	}

	@Test
	public void theHistoryKeepsEveryAmountTagAndStatus() {
		Largest a = activity();
		Asked asked = new Asked();
		EthSwapHistory.Screen screen = EthSwapHistory.open(a, Arrays.asList(
				paidOut(), open("swapping", SwapJournal.Stage.SWAPPING),
				open("refunded", SwapJournal.Stage.REFUNDED),
				open("unclear", SwapJournal.Stage.UNCLEAR)), asked);
		screen.dialog.show();
		idle();
		View root = screen.screen.root;
		settle(root);
		ViewGroup rows = root.findViewById(R.id.eth_sw9_history_rows);
		assertEquals(4, rows.getChildCount());
		for (int i = 0; i < rows.getChildCount(); i++) {
			EthSwapPairRow assets = rows.getChildAt(i).findViewById(
					R.id.eth_sw9_row_assets);
			assertTrue(assets.stacked());
			assertEquals(assets.getWidth(), assets.getChildAt(0).getWidth());
			assertEquals(assets.getChildAt(0).getBottom() + px(root, 8),
					assets.getChildAt(1).getTop());
		}
		assertEquals("1498.7654321" + "0 DOGE", ((TextView) rows.getChildAt(0)
				.findViewById(R.id.eth_sw9_row_received)).getText().toString());
		whole(root, root);
		ScrollView scroll = scrollOf(rows);
		assertTrue(scroll.getChildAt(0).getHeight() > scroll.getHeight());
		assertTrue(scroll.canScrollVertically(1));
		for (int i = 0; i < rows.getChildCount(); i++) {
			assertTrue(rows.getChildAt(i).getHeight() >= px(root, 48));
		}

		rows.getChildAt(0).performClick();
		idle();
		assertEquals(1, asked.tracked.size());
		Dialog detail = asked.tracked.get(0);
		View content = detail.findViewById(R.id.vt_frame_content);
		assertNotNull(content);
		View detailRoot = content.getRootView();
		settle(detailRoot);
		whole(detailRoot, detailRoot);
		List<TextView> shown = new ArrayList<>();
		texts(detailRoot, shown);
		assertTrue(shown.size() > 8);
		detail.dismiss();
		screen.dialog.dismiss();
	}
}
