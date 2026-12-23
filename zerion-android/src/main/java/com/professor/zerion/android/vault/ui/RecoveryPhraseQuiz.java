package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class RecoveryPhraseQuiz {

	private static final int CHECK_WORDS = 3;
	private static final int CANDIDATES = 6;

	private final Context ctx;
	private final View phraseSection;
	private final View verifySection;
	private final TextView progress;
	private final TextView prompt;
	private final TextView feedback;
	private final Button[] chips = new Button[CANDIDATES];
	private final Button next;
	private final Runnable onPassed;

	@Nullable
	private String[] words;
	@Nullable
	private List<Integer> asked;
	private int step;
	@Nullable
	private String expected;
	private boolean advancing;

	RecoveryPhraseQuiz(View root, Runnable onPassed) {
		ctx = root.getContext();
		this.onPassed = onPassed;
		phraseSection = root.findViewById(R.id.recovery_phrase_section);
		verifySection = root.findViewById(R.id.recovery_verify_section);
		progress = root.findViewById(R.id.recovery_verify_progress);
		prompt = root.findViewById(R.id.recovery_verify_prompt);
		feedback = root.findViewById(R.id.recovery_verify_feedback);
		next = root.findViewById(R.id.recovery_verify_next);
		next.setOnClickListener(x -> onNext());
		root.findViewById(R.id.recovery_verify_cancel).setOnClickListener(
				x -> cancel());
		int[] ids = {R.id.recovery_chip_1, R.id.recovery_chip_2,
				R.id.recovery_chip_3, R.id.recovery_chip_4,
				R.id.recovery_chip_5, R.id.recovery_chip_6};
		for (int i = 0; i < CANDIDATES; i++) {
			chips[i] = root.findViewById(ids[i]);
			chips[i].setSaveEnabled(false);
			IncognitoInputHelper.markSensitive(chips[i]);
			chips[i].setOnClickListener(this::onChip);
		}
	}

	void start(@Nullable String[] phrase) {
		if (phrase == null || phrase.length < CANDIDATES + 1) return;
		words = phrase;
		ask();
		phraseSection.setVisibility(View.GONE);
		verifySection.setVisibility(View.VISIBLE);
		showStep();
	}

	void cancel() {
		clear();
		verifySection.setVisibility(View.GONE);
		phraseSection.setVisibility(View.VISIBLE);
	}

	void clear() {
		words = null;
		asked = null;
		expected = null;
		step = 0;
		advancing = false;
		for (Button c : chips) c.setText("");
		prompt.setText("");
		feedback.setText("");
		next.setEnabled(false);
	}

	private void ask() {
		String[] w = words;
		if (w == null) return;
		List<Integer> all = new ArrayList<>();
		for (int i = 0; i < w.length; i++) all.add(i);
		Collections.shuffle(all, new SecureRandom());
		asked = new ArrayList<>(all.subList(0, CHECK_WORDS));
		step = 0;
	}

	private void showStep() {
		List<Integer> a = asked;
		String[] w = words;
		if (a == null || w == null) return;
		if (step >= a.size()) {
			clear();
			onPassed.run();
			return;
		}
		int index = a.get(step);
		expected = w[index];
		progress.setText(ctx.getString(R.string.wallet_xmr_phrase_verify_step,
				step + 1, a.size()));
		prompt.setText(ctx.getString(R.string.wallet_xmr_phrase_verify_prompt,
				index + 1));
		feedback.setText("");
		List<String> choices = new ArrayList<>();
		choices.add(expected);
		List<Integer> pool = new ArrayList<>();
		for (int i = 0; i < w.length; i++) {
			if (i != index && !w[i].equals(expected)) pool.add(i);
		}
		Collections.shuffle(pool, new SecureRandom());
		for (int i = 0; i < pool.size() && choices.size() < CANDIDATES; i++) {
			String c = w[pool.get(i)];
			if (!choices.contains(c)) choices.add(c);
		}
		Collections.shuffle(choices, new SecureRandom());
		for (int i = 0; i < CANDIDATES; i++) {
			boolean has = i < choices.size();
			chips[i].setText(has ? choices.get(i) : "");
			chips[i].setEnabled(has);
			chips[i].setVisibility(has ? View.VISIBLE : View.INVISIBLE);
		}
		advancing = false;
		next.setEnabled(false);
		next.setText(step + 1 >= a.size() ? R.string.wallet_xmr_phrase_done
				: R.string.setup_next);
	}

	private void onNext() {
		if (!advancing) return;
		step++;
		showStep();
	}

	private void onChip(View v) {
		if (advancing || expected == null || !(v instanceof Button)) return;
		CharSequence text = ((Button) v).getText();
		if (text != null && expected.equals(text.toString())) {
			advancing = true;
			feedback.setText("");
			prompt.setText("✓");
			for (Button c : chips) c.setEnabled(false);
			next.setEnabled(true);
		} else {
			ask();
			showStep();
			feedback.setText(R.string.wallet_xmr_phrase_verify_fail);
		}
	}
}
