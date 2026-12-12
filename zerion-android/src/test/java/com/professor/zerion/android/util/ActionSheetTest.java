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
}
