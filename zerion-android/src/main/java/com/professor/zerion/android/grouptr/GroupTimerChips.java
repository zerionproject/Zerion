package com.professor.zerion.android.grouptr;

import android.content.Context;
import android.view.LayoutInflater;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.professor.zerion.R;
import com.professor.zerion.android.conversation.DisappearingTimers;

import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.UiThread;

@UiThread
@NotNullByDefault
final class GroupTimerChips {

	static final long[] SECONDS = {0L, 3600L, 86400L, 7L * 86400L,
			30L * 86400L};
	private static final int[] LABELS = {R.string.grouptr_ttl_off,
			R.string.grouptr_ttl_1h, R.string.grouptr_ttl_1day,
			R.string.grouptr_ttl_7days, R.string.grouptr_ttl_30days};

	private final Context ctx;
	private final Chip[] presets = new Chip[SECONDS.length];
	private final Chip custom;
	private long seconds = 0L;

	GroupTimerChips(ChipGroup group) {
		ctx = group.getContext();
		LayoutInflater inflater = LayoutInflater.from(ctx);
		for (int i = 0; i < SECONDS.length; i++) {
			Chip chip = (Chip) inflater.inflate(
					R.layout.view_grouptr_choice_chip, group, false);
			chip.setText(LABELS[i]);
			long value = SECONDS[i];
			chip.setOnClickListener(v -> choose(value));
			group.addView(chip);
			presets[i] = chip;
		}
		custom = (Chip) inflater.inflate(R.layout.view_grouptr_choice_chip,
				group, false);
		custom.setOnClickListener(v -> {
			show();
			DisappearingTimers.showCustomPicker(ctx, seconds * 1000L,
					ms -> choose(ms / 1000L));
		});
		group.addView(custom);
		show();
	}

	long getSeconds() {
		return seconds;
	}

	void choose(long value) {
		seconds = Math.max(0L, value);
		show();
	}

	static int presetFor(long seconds) {
		for (int i = 0; i < SECONDS.length; i++) {
			if (SECONDS[i] == seconds) return i;
		}
		return -1;
	}

	private void show() {
		int preset = presetFor(seconds);
		for (int i = 0; i < presets.length; i++) {
			presets[i].setChecked(i == preset);
		}
		custom.setChecked(preset < 0);
		custom.setText(preset < 0
				? GroupTrTimerLabels.label(ctx, seconds * 1000L)
				: ctx.getString(R.string.dialog_disappearing_custom));
	}
}
