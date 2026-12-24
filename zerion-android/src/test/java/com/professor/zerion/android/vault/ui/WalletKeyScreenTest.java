package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletKeyScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String ETH_KEY =
			"0x1111111111111111111111111111111111111111111111111111111111"
					+ "111111";
	private static final String ETH_ADDRESS =
			"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
	private static final String MASK =
			IncognitoInputHelper.mask(WalletKeyScreen.MASK_LENGTH).toString();

	private ActivityController<FragmentActivity> controller;
	private boolean open = true;
	private int closedCalls;

	private FragmentActivity host() {
		controller = Robolectric.buildActivity(FragmentActivity.class)
				.setup();
		FragmentActivity a = controller.get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static WalletKeys eth() {
		return new WalletKeys.Builder(WalletCoin.ETH)
				.add(WalletKeys.Kind.ETH_PRIVATE_KEY, ETH_KEY.toCharArray())
				.add(WalletKeys.Kind.ETH_ADDRESS, ETH_ADDRESS.toCharArray())
				.build();
	}

	private static WalletKeys btc() {
		return new WalletKeys.Builder(WalletCoin.BTC)
				.add(WalletKeys.Kind.BTC_ACCOUNT_KEY,
						"zprvSampleAccountKey".toCharArray())
				.add(WalletKeys.Kind.BTC_PATH, "m/84'/0'/0'".toCharArray())
				.add(WalletKeys.Kind.BTC_FIRST_ADDRESS,
						"bc1qsample".toCharArray())
				.build();
	}

	private static WalletKeys xmr() {
		return new WalletKeys.Builder(WalletCoin.XMR)
				.add(WalletKeys.Kind.XMR_SPEND_KEY, "aa11".toCharArray())
				.add(WalletKeys.Kind.XMR_VIEW_KEY, "bb22".toCharArray())
				.add(WalletKeys.Kind.XMR_ADDRESS, "4sample".toCharArray())
				.build();
	}

	private WalletKeyScreen shown(WalletKeys keys) {
		FragmentActivity a = host();
		WalletKeyScreen s = WalletKeyScreen.open(a, a, "Savings", keys,
				() -> open, () -> closedCalls++);
		s.dialog.show();
		idle();
		return s;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static List<View> items(WalletKeyScreen s) {
		LinearLayout box = s.dialog.findViewById(R.id.key13_values);
		List<View> out = new ArrayList<>();
		for (int i = 0; i < box.getChildCount(); i++) {
			out.add(box.getChildAt(i));
		}
		return out;
	}

	private static String value(View item) {
		return ((TextView) item.findViewById(R.id.key13_value_text))
				.getText().toString();
	}

	private static String label(View item) {
		return ((TextView) item.findViewById(R.id.key13_value_label))
				.getText().toString();
	}

	private static Button show(View item) {
		return item.findViewById(R.id.key13_value_show);
	}

	private static Button copy(View item) {
		return item.findViewById(R.id.key13_value_copy);
	}

	private static String text(Dialog d, int id) {
		return ((TextView) d.findViewById(id)).getText().toString();
	}

	private static boolean anyTextContains(View root, String needle) {
		if (root instanceof TextView && ((TextView) root).getText()
				.toString().contains(needle)) {
			return true;
		}
		if (root instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) root;
			for (int i = 0; i < g.getChildCount(); i++) {
				if (anyTextContains(g.getChildAt(i), needle)) return true;
			}
		}
		return false;
	}

	private static ClipboardManager clipboard(Context ctx) {
		return (ClipboardManager) ctx.getSystemService(
				Context.CLIPBOARD_SERVICE);
	}

	@Test
	public void theKeyIsHiddenWhenTheProtectedScreenOpens() {
		WalletKeyScreen s = shown(eth());
		assertTrue(SecureDialogs.isProtected(s.dialog.getWindow()));
		Context ctx = s.dialog.getContext();
		assertEquals(ctx.getString(R.string.key13_title_key),
				text(s.dialog, R.id.key13_title));
		assertEquals("Savings", text(s.dialog, R.id.key13_wallet_name));
		assertEquals(ctx.getString(R.string.key13_warning),
				text(s.dialog, R.id.key13_warning));
		assertEquals(ctx.getString(R.string.eth_asset_name),
				text(s.dialog, R.id.key13_pill));
		List<View> items = items(s);
		assertEquals(2, items.size());
		assertEquals(ctx.getString(R.string.key13_label_eth_key),
				label(items.get(0)));
		assertEquals(MASK, value(items.get(0)));
		assertEquals(ctx.getString(R.string.key13_hidden),
				items.get(0).findViewById(R.id.key13_value_text)
						.getContentDescription().toString());
		assertEquals(ctx.getString(R.string.key13_show),
				show(items.get(0)).getText().toString());
		assertEquals(View.VISIBLE, items.get(0).findViewById(
				R.id.key13_value_actions).getVisibility());
		assertEquals(ETH_ADDRESS, value(items.get(1)));
		assertEquals(View.GONE, items.get(1).findViewById(
				R.id.key13_value_actions).getVisibility());
		assertFalse(anyTextContains(s.dialog.getWindow().getDecorView(),
				ETH_KEY));
		assertEquals(View.GONE,
				s.dialog.findViewById(R.id.key13_note).getVisibility());
	}

	@Test
	public void showRevealsTheKeyAndHideMasksItAgain() {
		WalletKeyScreen s = shown(eth());
		View item = items(s).get(0);
		show(item).performClick();
		idle();
		assertEquals(ETH_KEY, value(item));
		assertNull(item.findViewById(R.id.key13_value_text)
				.getContentDescription());
		assertEquals(s.dialog.getContext().getString(R.string.key13_hide),
				show(item).getText().toString());
		show(item).performClick();
		idle();
		assertEquals(MASK, value(item));
		assertEquals(s.dialog.getContext().getString(R.string.key13_show),
				show(item).getText().toString());
	}

	@Test
	public void theKeyHidesWhenTheAppGoesToTheBackground() {
		WalletKeyScreen s = shown(eth());
		View item = items(s).get(0);
		show(item).performClick();
		idle();
		assertEquals(ETH_KEY, value(item));
		controller.pause().stop();
		idle();
		assertEquals(MASK, value(item));
		assertTrue(s.dialog.isShowing());
		controller.start().resume();
		idle();
		assertEquals("coming back does not show the key by itself", MASK,
				value(item));
	}

	@Test
	public void theKeyHidesWhenTheWindowLosesFocus() throws Exception {
		WalletKeyScreen s = shown(eth());
		View item = items(s).get(0);
		show(item).performClick();
		idle();
		assertEquals(ETH_KEY, value(item));
		Method lost = ViewTreeObserver.class.getDeclaredMethod(
				"dispatchOnWindowFocusChange", boolean.class);
		lost.setAccessible(true);
		lost.invoke(s.dialog.findViewById(R.id.key13_values)
				.getViewTreeObserver(), false);
		assertEquals(MASK, value(item));
	}

	@Test
	public void closingWipesTheKeyAndClearsTheScreen() {
		WalletKeys keys = eth();
		WalletKeyScreen s = shown(keys);
		View item = items(s).get(0);
		View address = items(s).get(1);
		show(item).performClick();
		idle();
		s.dialog.findViewById(R.id.key13_done).performClick();
		idle();
		assertFalse(s.dialog.isShowing());
		assertTrue(keys.wiped());
		for (WalletKeys.Value v : keys.values()) {
			assertArrayEquals(new char[v.text.length], v.text);
		}
		assertEquals(MASK, value(item));
		assertEquals("", value(address));
		assertEquals(1, closedCalls);
	}

	@Test
	public void theBackButtonAndTheEndOfTheHostCloseTheScreenToo() {
		WalletKeys keys = eth();
		WalletKeyScreen s = shown(keys);
		s.dialog.findViewById(R.id.key13_back).performClick();
		idle();
		assertFalse(s.dialog.isShowing());
		assertTrue(keys.wiped());
		assertEquals(1, closedCalls);
		WalletKeys second = eth();
		WalletKeyScreen t = shown(second);
		controller.pause().stop().destroy();
		idle();
		assertFalse(t.dialog.isShowing());
		assertTrue(second.wiped());
		assertEquals(2, closedCalls);
	}

	@Test
	public void nothingIsShownOnceTheSectionHasClosed() {
		WalletKeys keys = eth();
		WalletKeyScreen s = shown(keys);
		View item = items(s).get(0);
		open = false;
		show(item).performClick();
		idle();
		assertFalse(s.dialog.isShowing());
		assertEquals(MASK, value(item));
		assertTrue(keys.wiped());
	}

	@Test
	public void nothingIsShownOrCopiedOnceTheKeyWasWiped() {
		WalletKeys keys = eth();
		WalletKeyScreen s = shown(keys);
		View item = items(s).get(0);
		ClipboardManager cm = clipboard(s.dialog.getContext());
		cm.setPrimaryClip(ClipData.newPlainText("", "before"));
		keys.wipe();
		copy(item).performClick();
		idle();
		assertFalse(s.dialog.isShowing());
		assertEquals("before",
				cm.getPrimaryClip().getItemAt(0).getText().toString());
		assertEquals(MASK, value(item));
	}

	@Test
	public void copyAsksFirstAndPutsTheKeyOnTheClipboardAsSensitive() {
		WalletKeyScreen s = shown(eth());
		View item = items(s).get(0);
		ClipboardManager cm = clipboard(s.dialog.getContext());
		cm.setPrimaryClip(ClipData.newPlainText("", "before"));
		copy(item).performClick();
		idle();
		assertEquals("nothing is copied before the warning was answered",
				"before",
				cm.getPrimaryClip().getItemAt(0).getText().toString());
		Dialog ask = ShadowDialog.getLatestDialog();
		assertTrue(ask instanceof AlertDialog);
		assertTrue(ask.isShowing());
		assertTrue(SecureDialogs.isProtected(ask.getWindow()));
		((AlertDialog) ask).getButton(AlertDialog.BUTTON_POSITIVE)
				.performClick();
		idle();
		ClipData clip = cm.getPrimaryClip();
		assertEquals(ETH_KEY, clip.getItemAt(0).getText().toString());
		assertEquals("the clip carries no label", "",
				String.valueOf(clip.getDescription().getLabel()));
		assertTrue(clip.getDescription().getExtras().getBoolean(
				"android.content.extra.IS_SENSITIVE", false)
				|| clip.getDescription().getExtras().getBoolean(
				ClipDescription.EXTRA_IS_SENSITIVE, false));
		assertEquals(30_000L, WalletKeyScreen.CLIPBOARD_TTL_MS);
		assertEquals(MASK, value(item));
	}

	@Test
	public void cancellingTheCopyWarningCopiesNothing() {
		WalletKeyScreen s = shown(eth());
		ClipboardManager cm = clipboard(s.dialog.getContext());
		cm.setPrimaryClip(ClipData.newPlainText("", "before"));
		copy(items(s).get(0)).performClick();
		idle();
		AlertDialog ask = (AlertDialog) ShadowDialog.getLatestDialog();
		ask.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertEquals("before",
				cm.getPrimaryClip().getItemAt(0).getText().toString());
	}

	@Test
	public void closingTheScreenTakesAnOpenCopyWarningWithIt() {
		WalletKeyScreen s = shown(eth());
		ClipboardManager cm = clipboard(s.dialog.getContext());
		cm.setPrimaryClip(ClipData.newPlainText("", "before"));
		copy(items(s).get(0)).performClick();
		idle();
		AlertDialog ask = (AlertDialog) ShadowDialog.getLatestDialog();
		assertTrue(ask.isShowing());
		s.dialog.dismiss();
		idle();
		assertFalse(ask.isShowing());
		assertEquals("before",
				cm.getPrimaryClip().getItemAt(0).getText().toString());
	}

	@Test
	public void theBitcoinScreenNamesThePathTheScriptTypeAndItsLimits() {
		WalletKeyScreen s = shown(btc());
		Context ctx = s.dialog.getContext();
		List<View> items = items(s);
		assertEquals(3, items.size());
		assertEquals(ctx.getString(R.string.key13_label_btc_key),
				label(items.get(0)));
		assertEquals(MASK, value(items.get(0)));
		assertEquals(ctx.getString(R.string.key13_label_btc_path),
				label(items.get(1)));
		assertEquals("m/84'/0'/0'", value(items.get(1)));
		TextView caption =
				items.get(1).findViewById(R.id.key13_value_caption);
		assertEquals(View.VISIBLE, caption.getVisibility());
		assertEquals(ctx.getString(R.string.key13_btc_script),
				caption.getText().toString());
		assertEquals(ctx.getString(R.string.key13_label_btc_address),
				label(items.get(2)));
		assertEquals("bc1qsample", value(items.get(2)));
		TextView note = s.dialog.findViewById(R.id.key13_note);
		assertEquals(View.VISIBLE, note.getVisibility());
		assertEquals(ctx.getString(R.string.key13_btc_note),
				note.getText().toString());
		assertEquals(ctx.getString(R.string.wallet_asset_bitcoin),
				text(s.dialog, R.id.key13_pill));
	}

	@Test
	public void theMoneroScreenShowsBothKeysEachBehindItsOwnButton() {
		WalletKeyScreen s = shown(xmr());
		Context ctx = s.dialog.getContext();
		assertEquals(ctx.getString(R.string.key13_title_keys),
				text(s.dialog, R.id.key13_title));
		assertEquals(ctx.getString(R.string.key13_warning_keys),
				text(s.dialog, R.id.key13_warning));
		List<View> items = items(s);
		assertEquals(3, items.size());
		assertEquals(ctx.getString(R.string.key13_label_xmr_spend),
				label(items.get(0)));
		assertEquals(ctx.getString(R.string.key13_label_xmr_view),
				label(items.get(1)));
		assertEquals(ctx.getString(R.string.key13_label_xmr_address),
				label(items.get(2)));
		assertEquals(MASK, value(items.get(0)));
		assertEquals(MASK, value(items.get(1)));
		assertEquals("4sample", value(items.get(2)));
		show(items.get(1)).performClick();
		idle();
		assertEquals(MASK, value(items.get(0)));
		assertEquals("bb22", value(items.get(1)));
		show(items.get(0)).performClick();
		idle();
		assertEquals("aa11", value(items.get(0)));
		s.hideAll();
		assertEquals(MASK, value(items.get(0)));
		assertEquals(MASK, value(items.get(1)));
	}

	@Test
	public void theNotAvailableNoticeSaysSoInPlainWords() {
		FragmentActivity a = host();
		Dialog d = WalletKeyScreen.unavailable(a, WalletCoin.XMR);
		d.show();
		idle();
		assertNotNull(d.getWindow());
		TextView message = d.findViewById(android.R.id.message);
		assertEquals(a.getString(R.string.key13_unavailable),
				message.getText().toString());
		assertEquals(R.string.key13_row_keys,
				WalletKeyScreen.rowTitle(WalletCoin.XMR));
		assertEquals(R.string.key13_row_key,
				WalletKeyScreen.rowTitle(WalletCoin.BTC));
		assertEquals(R.string.key13_row_key,
				WalletKeyScreen.rowTitle(WalletCoin.ETH));
	}

	@Test
	public void everyButtonIsAtLeastFortyEightDpHigh() {
		WalletKeyScreen s = shown(xmr());
		float density = s.dialog.getContext().getResources()
				.getDisplayMetrics().density;
		int min = Math.round(48 * density);
		for (View item : items(s)) {
			assertTrue(show(item).getMinHeight() >= min
					|| show(item).getMinimumHeight() >= min);
			assertTrue(copy(item).getMinHeight() >= min
					|| copy(item).getMinimumHeight() >= min);
		}
		View back = s.dialog.findViewById(R.id.key13_back);
		assertNotNull(back.getContentDescription());
		assertEquals(min, back.getLayoutParams().width);
		assertEquals(min, back.getLayoutParams().height);
	}
}
