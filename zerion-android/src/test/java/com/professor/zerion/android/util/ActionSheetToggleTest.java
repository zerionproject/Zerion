package com.professor.zerion.android.util;

import android.os.Looper;
import android.view.ViewGroup;
import android.widget.CompoundButton;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, qualifiers = "en")
public class ActionSheetToggleTest {

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static CompoundButton toggle(BottomSheetDialog sheet, int row) {
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		return rows.getChildAt(row).findViewById(R.id.sheetToggle);
	}

	@Test
	public void theSwitchRowStartsInTheGivenStateAndKeepsTheSheetOpen() {
		List<Boolean> changes = new ArrayList<>();
		BottomSheetDialog sheet = new ActionSheet(host())
				.action(R.drawable.ic_pin, R.string.pin_conversation, () -> {
				})
				.toggle(R.layout.item_sheet_fiat_switch, true, changes::add)
				.show();
		shadowOf(Looper.getMainLooper()).idle();
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		assertEquals(2, rows.getChildCount());
		CompoundButton button = toggle(sheet, 1);
		assertTrue(button.isChecked());
		assertTrue(changes.isEmpty());
		assertEquals("Show fiat value", button.getText().toString());

		button.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(button.isChecked());
		assertTrue(sheet.isShowing());
		button.performClick();
		assertEquals(Arrays.asList(false, true), changes);
	}

	@Test
	public void theSwitchRowCanStartSwitchedOff() {
		BottomSheetDialog sheet = new ActionSheet(host())
				.toggle(R.layout.item_sheet_fiat_switch, false, on -> {
				})
				.show();
		assertFalse(toggle(sheet, 0).isChecked());
	}
}
