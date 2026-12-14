package com.professor.zerion.android.conversation;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.NumberPicker;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.conversation.DisappearingTimers.DAY;
import static com.professor.zerion.android.conversation.DisappearingTimers.HOUR;
import static com.professor.zerion.android.conversation.DisappearingTimers.MAX_MS;
import static com.professor.zerion.android.conversation.DisappearingTimers.MINUTE;
import static com.professor.zerion.android.conversation.DisappearingTimers.MIN_MS;
import static com.professor.zerion.android.conversation.DisappearingTimers.WEEK;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class DisappearingTimersTest {

	private final List<Long> chosen = new ArrayList<>();

	private static AppCompatActivity host() {
		AppCompatActivity a = Robolectric.buildActivity(
				AppCompatActivity.class).setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static AlertDialog latest() {
		Dialog d = ShadowDialog.getLatestDialog();
		assertTrue(d.isShowing());
		return (AlertDialog) d;
	}

	private static Dialog sheet() {
		Dialog d = ShadowDialog.getLatestDialog();
		assertTrue(d.isShowing());
		assertTrue(d instanceof BottomSheetDialog);
		return d;
	}

	private static int selectedChip(ViewGroup chips) {
		int selected = -1;
		for (int i = 0; i < chips.getChildCount(); i++) {
			if (!chips.getChildAt(i).isSelected()) continue;
			assertEquals(-1, selected);
			selected = i;
		}
		return selected;
	}

	private static void collect(View v, List<NumberPicker> out) {
		if (v instanceof NumberPicker) out.add((NumberPicker) v);
		else if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				collect(g.getChildAt(i), out);
			}
		}
	}

	private static List<NumberPicker> pickers(AlertDialog d) {
		List<NumberPicker> out = new ArrayList<>();
		collect(d.getWindow().getDecorView(), out);
		assertEquals(2, out.size());
		return out;
	}

	@Test
	public void anyTimerFromOneMinuteToAYearIsAccepted() {
		assertTrue(DisappearingTimers.isValid(MIN_MS));
		assertTrue(DisappearingTimers.isValid(3 * DAY));
		assertTrue(DisappearingTimers.isValid(MAX_MS));
		assertFalse(DisappearingTimers.isValid(MIN_MS - 1));
		assertFalse(DisappearingTimers.isValid(MAX_MS + 1));
		assertFalse(DisappearingTimers.isValid(-1));
	}

	@Test
	public void aCustomTimerKeepsItsOwnLabel() {
		AppCompatActivity a = host();
		assertEquals("3 days", DisappearingTimers.label(a, 3 * DAY));
		assertEquals("5 minutes", DisappearingTimers.label(a, 5 * MINUTE));
		assertEquals("2 hours", DisappearingTimers.label(a, 2 * HOUR));
		assertEquals("1 week", DisappearingTimers.label(a, WEEK));
		assertEquals("2 weeks", DisappearingTimers.label(a, 2 * WEEK));
		assertEquals(a.getString(R.string.off), DisappearingTimers.label(a, -1));
	}

	@Test
	public void thePickerStartsFromTheCurrentTimer() {
		assertEquals(DisappearingTimers.Unit.DAYS,
				DisappearingTimers.unitFor(3 * DAY));
		assertEquals(3, DisappearingTimers.amountFor(3 * DAY,
				DisappearingTimers.Unit.DAYS));
		assertEquals(DisappearingTimers.Unit.WEEKS,
				DisappearingTimers.unitFor(2 * WEEK));
		assertEquals(DisappearingTimers.Unit.HOURS,
				DisappearingTimers.unitFor(6 * HOUR));
		assertEquals(DisappearingTimers.Unit.MINUTES,
				DisappearingTimers.unitFor(45 * MINUTE));
		assertEquals(DisappearingTimers.Unit.DAYS,
				DisappearingTimers.unitFor(365 * DAY));
		assertEquals(DisappearingTimers.Unit.HOURS,
				DisappearingTimers.unitFor(90 * MINUTE));
		assertEquals(1, DisappearingTimers.amountFor(90 * MINUTE,
				DisappearingTimers.Unit.HOURS));
		assertEquals(2 * WEEK, DisappearingTimers.toMillis(2,
				DisappearingTimers.Unit.WEEKS));
	}

	@Test
	public void aCustomTimerIsShownAsCustomAndKeptOnSet() {
		AppCompatActivity a = host();
		DisappearingTimers.showChatTimerDialog(a, 3 * DAY, chosen::add);
		idle();
		Dialog sheet = sheet();
		ViewGroup chips = sheet.findViewById(R.id.chTimerChips);
		assertEquals(10, chips.getChildCount());
		TextView custom = (TextView) chips.getChildAt(9);
		assertEquals(9, selectedChip(chips));
		assertEquals("Custom: 3 days", custom.getText().toString());
		Button set = sheet.findViewById(R.id.chTimerSet);
		assertEquals("Set 3 days", set.getText().toString());

		set.performClick();
		idle();
		assertFalse(sheet.isShowing());
		assertEquals(1, chosen.size());
		assertEquals(3 * DAY, (long) chosen.get(0));
	}

	@Test
	public void theCustomChipOpensThePickerAndSetKeepsItsValue() {
		AppCompatActivity a = host();
		DisappearingTimers.showChatTimerDialog(a, WEEK, chosen::add);
		idle();
		Dialog sheet = sheet();
		ViewGroup chips = sheet.findViewById(R.id.chTimerChips);
		TextView custom = (TextView) chips.getChildAt(9);
		assertEquals("Custom\u2026", custom.getText().toString());
		custom.performClick();
		idle();
		AlertDialog picker = latest();
		List<NumberPicker> p = pickers(picker);
		p.get(1).setValue(DisappearingTimers.Unit.DAYS.ordinal());
		p.get(0).setValue(3);
		picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertTrue(chosen.isEmpty());
		assertTrue(sheet.isShowing());
		assertEquals(9, selectedChip(chips));
		assertEquals("Custom: 3 days", custom.getText().toString());
		Button set = sheet.findViewById(R.id.chTimerSet);
		assertEquals("Set 3 days", set.getText().toString());
		set.performClick();
		idle();
		assertEquals(1, chosen.size());
		assertEquals(3 * DAY, (long) chosen.get(0));
	}

	@Test
	public void cancellingThePickerKeepsTheChipThatWasChosen() {
		AppCompatActivity a = host();
		DisappearingTimers.showChatTimerDialog(a, WEEK, chosen::add);
		idle();
		Dialog sheet = sheet();
		ViewGroup chips = sheet.findViewById(R.id.chTimerChips);
		chips.getChildAt(9).performClick();
		idle();
		latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertEquals(7, selectedChip(chips));
		assertTrue(chosen.isEmpty());
	}

	@Test
	public void aPresetStaysAPresetAndOffStaysOff() {
		AppCompatActivity a = host();
		DisappearingTimers.showChatTimerDialog(a, WEEK, chosen::add);
		idle();
		Dialog d = sheet();
		ViewGroup g = d.findViewById(R.id.chTimerChips);
		assertEquals(7, selectedChip(g));
		assertEquals("1 week",
				((TextView) g.getChildAt(7)).getText().toString());
		Button set = d.findViewById(R.id.chTimerSet);
		assertEquals("Set 1 week", set.getText().toString());
		set.performClick();
		idle();

		DisappearingTimers.showChatTimerDialog(a, -1L, chosen::add);
		idle();
		Dialog off = sheet();
		assertNotSame(d, off);
		ViewGroup g2 = off.findViewById(R.id.chTimerChips);
		assertEquals(0, selectedChip(g2));
		Button setOff = off.findViewById(R.id.chTimerSet);
		assertEquals(a.getString(R.string.ch_timer_turn_off),
				setOff.getText().toString());
		setOff.performClick();
		idle();
		assertEquals(2, chosen.size());
		assertEquals(WEEK, (long) chosen.get(0));
		assertEquals(-1L, (long) chosen.get(1));
	}

	@Test
	public void tappingAChipChoosesItsTimeOnlyAfterSet() {
		AppCompatActivity a = host();
		DisappearingTimers.showChatTimerDialog(a, null, chosen::add);
		idle();
		Dialog d = sheet();
		ViewGroup g = d.findViewById(R.id.chTimerChips);
		assertEquals(0, selectedChip(g));
		g.getChildAt(6).performClick();
		idle();
		assertTrue(chosen.isEmpty());
		assertEquals(6, selectedChip(g));
		Button set = d.findViewById(R.id.chTimerSet);
		assertEquals("Set 24 hours", set.getText().toString());
		set.performClick();
		idle();
		assertEquals(1, chosen.size());
		assertEquals(DAY, (long) chosen.get(0));
	}

	@Test
	public void theChipsCoverEveryPresetOnce() {
		assertEquals(0, DisappearingTimers.chipFor(-1L));
		assertEquals(0, DisappearingTimers.chipFor(0L));
		assertEquals(1, DisappearingTimers.chipFor(5 * MINUTE));
		assertEquals(2, DisappearingTimers.chipFor(30 * MINUTE));
		assertEquals(3, DisappearingTimers.chipFor(HOUR));
		assertEquals(4, DisappearingTimers.chipFor(8 * HOUR));
		assertEquals(5, DisappearingTimers.chipFor(12 * HOUR));
		assertEquals(6, DisappearingTimers.chipFor(DAY));
		assertEquals(7, DisappearingTimers.chipFor(WEEK));
		assertEquals(8, DisappearingTimers.chipFor(4 * WEEK));
		assertEquals(9, DisappearingTimers.chipFor(3 * DAY));
	}

	@Test
	public void thePickerReturnsTheChosenAmountAndUnit() {
		AppCompatActivity a = host();
		DisappearingTimers.showCustomPicker(a, -1L, chosen::add);
		idle();
		AlertDialog d = latest();
		List<NumberPicker> p = pickers(d);
		assertEquals(1, p.get(0).getValue());
		assertEquals(DisappearingTimers.Unit.DAYS.ordinal(), p.get(1).getValue());
		p.get(0).setValue(3);
		d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();

		DisappearingTimers.showCustomPicker(a, -1L, chosen::add);
		idle();
		AlertDialog w = latest();
		List<NumberPicker> q = pickers(w);
		q.get(1).setValue(DisappearingTimers.Unit.WEEKS.ordinal());
		q.get(0).setValue(2);
		w.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();

		assertEquals(3 * DAY, (long) chosen.get(0));
		assertEquals(2 * WEEK, (long) chosen.get(1));
	}

	@Test
	public void cancellingThePickerChangesNothing() {
		AppCompatActivity a = host();
		DisappearingTimers.showCustomPicker(a, 3 * DAY, chosen::add);
		idle();
		latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertTrue(chosen.isEmpty());
		assertTrue(RuntimeEnvironment.getApplication() != null);
	}
}
