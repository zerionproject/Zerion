package com.professor.zerion.android.util;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ReactionSheetTest {

	private static final String[] EMOJIS = {
			"👍", "❤️", "😂",
			"😮", "😢", "🔥"};

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static TextView emoji(ViewGroup row, int index) {
		return row.getChildAt(index).findViewById(R.id.reactionEmoji);
	}

	@Test
	public void everyEmojiIsShownOnceInOneRowInOrder() {
		BottomSheetDialog sheet = ReactionSheet.show(host(), EMOJIS,
				picked -> {
				});
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(sheet.isShowing());
		ViewGroup row = sheet.findViewById(R.id.sheetReactions);
		assertEquals(EMOJIS.length, row.getChildCount());
		for (int i = 0; i < EMOJIS.length; i++) {
			assertEquals(EMOJIS[i], emoji(row, i).getText().toString());
		}
	}

	@Test
	public void everyEmojiIsNamedAndLargeEnoughToTap() {
		FragmentActivity host = host();
		BottomSheetDialog sheet = ReactionSheet.show(host, EMOJIS,
				picked -> {
				});
		ViewGroup row = sheet.findViewById(R.id.sheetReactions);
		int minimum = Math.round(48f
				* host.getResources().getDisplayMetrics().density);
		for (int i = 0; i < EMOJIS.length; i++) {
			TextView view = emoji(row, i);
			assertEquals(EMOJIS[i], String.valueOf(
					view.getContentDescription()));
			assertTrue(view.isClickable());
			assertTrue(view.isFocusable());
			ViewGroup.LayoutParams size = view.getLayoutParams();
			assertTrue(size.width >= minimum);
			assertTrue(size.height >= minimum);
		}
	}

	@Test
	public void theEmojiShareTheWidthEvenly() {
		BottomSheetDialog sheet = ReactionSheet.show(host(), EMOJIS,
				picked -> {
				});
		ViewGroup row = sheet.findViewById(R.id.sheetReactions);
		for (int i = 0; i < EMOJIS.length; i++) {
			View cell = row.getChildAt(i);
			android.widget.LinearLayout.LayoutParams p =
					(android.widget.LinearLayout.LayoutParams)
							cell.getLayoutParams();
			assertEquals(0, p.width);
			assertEquals(1f, p.weight, 0f);
		}
	}

	@Test
	public void tappingAnEmojiClosesTheSheetAndHandsOverOnlyThatEmoji() {
		List<String> picked = new ArrayList<>();
		BottomSheetDialog sheet = ReactionSheet.show(host(), EMOJIS,
				picked::add);
		ViewGroup row = sheet.findViewById(R.id.sheetReactions);
		emoji(row, 4).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(sheet.isShowing());
		assertEquals(1, picked.size());
		assertEquals(EMOJIS[4], picked.get(0));
	}

	@Test
	public void closingTheSheetWithoutATapPicksNothing() {
		List<String> picked = new ArrayList<>();
		BottomSheetDialog sheet = ReactionSheet.show(host(), EMOJIS,
				picked::add);
		sheet.dismiss();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(sheet.isShowing());
		assertTrue(picked.isEmpty());
	}
}
