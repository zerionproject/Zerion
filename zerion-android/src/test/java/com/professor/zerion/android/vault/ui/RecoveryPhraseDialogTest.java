package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;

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
public class RecoveryPhraseDialogTest {

	private static final String PHRASE = "alpha bravo charlie delta echo "
			+ "foxtrot golf hotel india juliet kilo lima";

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static Dialog shown(char[] seed) {
		Dialog d = RecoveryPhraseDialog.create(host(), "Savings", seed);
		d.show();
		shadowOf(Looper.getMainLooper()).idle();
		return d;
	}

	private static List<String> words(Dialog d) {
		List<String> out = new ArrayList<>();
		LinearLayout grid = d.findViewById(R.id.recovery_word_grid);
		for (int r = 0; r < grid.getChildCount(); r++) {
			ViewGroup row = (ViewGroup) grid.getChildAt(r);
			for (int c = 0; c < row.getChildCount(); c++) {
				TextView word = row.getChildAt(c)
						.findViewById(R.id.recovery_word_text);
				if (word != null) out.add(word.getText().toString());
			}
		}
		return out;
	}

	private static String text(Dialog d, int id) {
		return ((TextView) d.findViewById(id)).getText().toString();
	}

	@Test
	public void theWordsAreShownNumberedInOrderOnAProtectedScreen() {
		Dialog d = shown(PHRASE.toCharArray());
		assertTrue(SecureDialogs.isProtected(d.getWindow()));
		assertEquals("Savings", text(d, R.id.recovery_wallet_name));
		assertEquals(d.getContext().getString(R.string.wallet_backup_warning),
				text(d, R.id.recovery_intro));
		List<String> words = words(d);
		assertEquals(12, words.size());
		assertEquals("alpha", words.get(0));
		assertEquals("lima", words.get(11));
		assertEquals(d.getContext().getString(R.string.wallet_xmr_phrase_done),
				text(d, R.id.recovery_later));
	}

	@Test
	public void closingTheScreenWipesTheWordsAndTheSeed() {
		char[] seed = PHRASE.toCharArray();
		Dialog d = shown(seed);
		LinearLayout grid = d.findViewById(R.id.recovery_word_grid);
		TextView first = ((ViewGroup) grid.getChildAt(0)).getChildAt(0)
				.findViewById(R.id.recovery_word_text);
		d.findViewById(R.id.recovery_later).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(d.isShowing());
		assertEquals("", first.getText().toString());
		for (char c : seed) assertEquals('\0', c);
	}

	@Test
	public void choosingTheAskedWordsThreeTimesPassesTheCheck() {
		Dialog d = shown(PHRASE.toCharArray());
		String[] phrase = PHRASE.split(" ");
		d.findViewById(R.id.recovery_verify).performClick();
		assertEquals(View.VISIBLE,
				d.findViewById(R.id.recovery_verify_section).getVisibility());
		assertEquals(View.GONE,
				d.findViewById(R.id.recovery_phrase_section).getVisibility());
		int[] chips = {R.id.recovery_chip_1, R.id.recovery_chip_2,
				R.id.recovery_chip_3, R.id.recovery_chip_4,
				R.id.recovery_chip_5, R.id.recovery_chip_6};
		for (int step = 0; step < 3; step++) {
			String prompt = text(d, R.id.recovery_verify_prompt);
			int asked = Integer.parseInt(prompt.replaceAll("\\D", ""));
			boolean tapped = false;
			for (int id : chips) {
				Button chip = d.findViewById(id);
				if (phrase[asked - 1].contentEquals(chip.getText())) {
					chip.performClick();
					tapped = true;
					break;
				}
			}
			assertTrue("the asked word is not offered", tapped);
			shadowOf(Looper.getMainLooper()).idleFor(
					java.time.Duration.ofSeconds(5));
			assertTrue(d.isShowing());
			assertEquals(d.getContext().getString(
					R.string.wallet_xmr_phrase_verify_step, step + 1, 3),
					text(d, R.id.recovery_verify_progress));
			Button next = d.findViewById(R.id.recovery_verify_next);
			assertTrue(next.isEnabled());
			next.performClick();
			shadowOf(Looper.getMainLooper()).idle();
		}
		assertFalse(d.isShowing());
	}

	@Test
	public void nextStaysOffUntilTheAskedWordIsChosen() {
		Dialog d = shown(PHRASE.toCharArray());
		String[] phrase = PHRASE.split(" ");
		d.findViewById(R.id.recovery_verify).performClick();
		Button next = d.findViewById(R.id.recovery_verify_next);
		assertFalse(next.isEnabled());
		next.performClick();
		assertEquals(d.getContext().getString(
				R.string.wallet_xmr_phrase_verify_step, 1, 3),
				text(d, R.id.recovery_verify_progress));
		String prompt = text(d, R.id.recovery_verify_prompt);
		int asked = Integer.parseInt(prompt.replaceAll("\\D", ""));
		int[] chips = {R.id.recovery_chip_1, R.id.recovery_chip_2,
				R.id.recovery_chip_3, R.id.recovery_chip_4,
				R.id.recovery_chip_5, R.id.recovery_chip_6};
		for (int id : chips) {
			Button chip = d.findViewById(id);
			if (!phrase[asked - 1].contentEquals(chip.getText())) {
				chip.performClick();
				break;
			}
		}
		assertFalse(next.isEnabled());
	}

	@Test
	public void aWrongWordStartsTheCheckAgainWithAMessage() {
		Dialog d = shown(PHRASE.toCharArray());
		String[] phrase = PHRASE.split(" ");
		d.findViewById(R.id.recovery_verify).performClick();
		String prompt = text(d, R.id.recovery_verify_prompt);
		int asked = Integer.parseInt(prompt.replaceAll("\\D", ""));
		int[] chips = {R.id.recovery_chip_1, R.id.recovery_chip_2,
				R.id.recovery_chip_3, R.id.recovery_chip_4,
				R.id.recovery_chip_5, R.id.recovery_chip_6};
		for (int id : chips) {
			Button chip = d.findViewById(id);
			if (!phrase[asked - 1].contentEquals(chip.getText())) {
				chip.performClick();
				break;
			}
		}
		assertTrue(d.isShowing());
		assertEquals(d.getContext().getString(
				R.string.wallet_xmr_phrase_verify_fail),
				text(d, R.id.recovery_verify_feedback));
		assertEquals(d.getContext().getString(
				R.string.wallet_xmr_phrase_verify_step, 1, 3),
				text(d, R.id.recovery_verify_progress));
	}

	@Test
	public void leavingTheCheckShowsTheWordsAgain() {
		Dialog d = shown(PHRASE.toCharArray());
		d.findViewById(R.id.recovery_verify).performClick();
		d.findViewById(R.id.recovery_verify_cancel).performClick();
		assertEquals(View.GONE,
				d.findViewById(R.id.recovery_verify_section).getVisibility());
		assertEquals(View.VISIBLE,
				d.findViewById(R.id.recovery_phrase_section).getVisibility());
		assertEquals(12, words(d).size());
	}
}
