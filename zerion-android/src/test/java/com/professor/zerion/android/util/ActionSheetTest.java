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

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ActionSheetTest {

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static TextView label(ViewGroup rows, int index) {
		return rows.getChildAt(index).findViewById(R.id.actionLabel);
	}

	@Test
	public void rowsAppearInTheOrderTheyWereAdded() {
		BottomSheetDialog sheet = new ActionSheet(host())
				.title("Alex")
				.action(R.drawable.ic_pin, R.string.pin_conversation, () -> {
				})
				.danger(R.drawable.ic_delete, R.string.delete_contact, () -> {
				})
				.show();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(sheet.isShowing());
		TextView title = sheet.findViewById(R.id.sheetTitle);
		assertEquals(View.VISIBLE, title.getVisibility());
		assertEquals("Alex", title.getText().toString());
		assertEquals(View.GONE,
				sheet.findViewById(R.id.sheetSubtitle).getVisibility());
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		assertEquals(2, rows.getChildCount());
		assertEquals(sheet.getContext().getString(R.string.pin_conversation),
				label(rows, 0).getText().toString());
		assertEquals(sheet.getContext().getString(R.string.delete_contact),
				label(rows, 1).getText().toString());
	}

	@Test
	public void aDangerRowIsDrawnInItsOwnColour() {
		BottomSheetDialog sheet = new ActionSheet(host())
				.action(R.drawable.ic_pin, R.string.pin_conversation, () -> {
				})
				.danger(R.drawable.ic_delete, R.string.delete_contact, () -> {
				})
				.show();
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		assertNotEquals(label(rows, 0).getCurrentTextColor(),
				label(rows, 1).getCurrentTextColor());
	}

	@Test
	public void aSheetWithoutATitleShowsOnlyItsRows() {
		BottomSheetDialog sheet = new ActionSheet(host())
				.action(R.drawable.ic_pin, R.string.pin_conversation, () -> {
				})
				.show();
		assertEquals(View.GONE,
				sheet.findViewById(R.id.sheetTitle).getVisibility());
	}

	@Test
	public void tappingARowClosesTheSheetAndRunsOnlyThatAction() {
		boolean[] ran = new boolean[2];
		BottomSheetDialog sheet = new ActionSheet(host())
				.action(R.drawable.ic_pin, R.string.pin_conversation,
						() -> ran[0] = true)
				.danger(R.drawable.ic_delete, R.string.delete_contact,
						() -> ran[1] = true)
				.show();
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		rows.getChildAt(1).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(sheet.isShowing());
		assertFalse(ran[0]);
		assertTrue(ran[1]);
	}

	private static View check(ViewGroup rows, int index) {
		return rows.getChildAt(index).findViewById(R.id.actionCheck);
	}

	@Test
	public void onlyTheChosenValueCarriesTheCheckMark() {
		BottomSheetDialog sheet = new ActionSheet(host())
				.title("Timer")
				.option("Off", false, () -> {
				})
				.option(R.string.delete_contact, true, () -> {
				})
				.option("One day", false, () -> {
				})
				.show();
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		assertEquals(3, rows.getChildCount());
		assertEquals("Off", label(rows, 0).getText().toString());
		assertEquals(sheet.getContext().getString(R.string.delete_contact),
				label(rows, 1).getText().toString());
		assertEquals(View.INVISIBLE, check(rows, 0).getVisibility());
		assertEquals(View.VISIBLE, check(rows, 1).getVisibility());
		assertEquals(View.INVISIBLE, check(rows, 2).getVisibility());
		assertFalse(rows.getChildAt(0).isSelected());
		assertTrue(rows.getChildAt(1).isSelected());
		assertFalse(rows.getChildAt(2).isSelected());
	}

	@Test
	public void aValueRowHasNoLeadingIconAndKeepsTheLookOfAnActionRow() {
		BottomSheetDialog sheet = new ActionSheet(host())
				.action(R.drawable.ic_pin, R.string.pin_conversation, () -> {
				})
				.option("One day", true, () -> {
				})
				.show();
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		assertEquals(View.VISIBLE, rows.getChildAt(0)
				.findViewById(R.id.actionIcon).getVisibility());
		assertEquals(View.GONE, check(rows, 0).getVisibility());
		assertEquals(View.GONE, rows.getChildAt(1)
				.findViewById(R.id.actionIcon).getVisibility());
		assertEquals(rows.getChildAt(0).getMinimumHeight(),
				rows.getChildAt(1).getMinimumHeight());
		assertEquals(label(rows, 0).getTextSize(),
				label(rows, 1).getTextSize(), 0f);
		assertEquals(label(rows, 0).getCurrentTextColor(),
				label(rows, 1).getCurrentTextColor());
	}

	@Test
	public void tappingAValueClosesTheSheetAndRunsOnlyThatChoice() {
		boolean[] ran = new boolean[2];
		BottomSheetDialog sheet = new ActionSheet(host())
				.option("Off", true, () -> ran[0] = true)
				.option("One day", false, () -> ran[1] = true)
				.show();
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		rows.getChildAt(1).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(sheet.isShowing());
		assertFalse(ran[0]);
		assertTrue(ran[1]);
	}

	@Test
	public void aSheetCanBeBuiltWithoutBeingShown() {
		BottomSheetDialog sheet = new ActionSheet(host())
				.option("Off", true, () -> {
				})
				.create();
		assertNotNull(sheet);
		assertFalse(sheet.isShowing());
		sheet.show();
		assertTrue(sheet.isShowing());
	}

	@Test
	public void aLongListOfValuesSitsInsideAScrollingSheet() {
		ActionSheet builder = new ActionSheet(host());
		for (int i = 0; i < 40; i++) {
			builder.option("Value " + i, i == 3, () -> {
			});
		}
		BottomSheetDialog sheet = builder.show();
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		assertEquals(40, rows.getChildCount());
		View scroller = (View) rows.getParent().getParent();
		assertTrue(scroller
				instanceof androidx.core.widget.NestedScrollView);
	}
}
