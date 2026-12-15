package com.professor.zerion.android.torstart;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.professor.zerion.R;
import com.professor.zerion.android.torstart.TorStartSteps.Notice;
import com.professor.zerion.android.torstart.TorStartSteps.Step;

import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.StringRes;
import androidx.annotation.UiThread;
import androidx.core.view.ViewCompat;

@UiThread
@NotNullByDefault
final class TorStartView {

	private final View root;
	private final View start;
	private final View circuit;
	private final View publish;
	private final LinearProgressIndicator progress;
	private final TextView notice;
	private final TextView elapsed;

	TorStartView(View root) {
		this.root = root;
		start = root.findViewById(R.id.ts_step_start);
		circuit = root.findViewById(R.id.ts_step_circuit);
		publish = root.findViewById(R.id.ts_step_publish);
		progress = root.findViewById(R.id.ts_progress);
		notice = root.findViewById(R.id.ts_notice);
		elapsed = root.findViewById(R.id.ts_elapsed);
		title(start, R.string.ts_step_start);
		title(circuit, R.string.ts_step_circuit);
		title(publish, R.string.ts_step_publish);
	}

	void bind(TorStartSteps steps) {
		Context ctx = root.getContext();
		row(start, steps.start, ctx.getString(R.string.sy_transfer_step_current),
				"");
		String building = steps.percent == TorStartSteps.NO_PERCENT
				? ctx.getString(R.string.sy_transfer_step_current)
				: ctx.getString(R.string.hm_card_percent, steps.percent);
		row(circuit, steps.circuit, building,
				ctx.getString(R.string.ts_step_circuit_hint));
		row(publish, steps.publish,
				ctx.getString(R.string.sy_transfer_step_current),
				ctx.getString(R.string.ts_step_publish_hint));
		if (progress.getProgress() != steps.progress) {
			progress.setProgressCompat(steps.progress, true);
		}
		int text = noticeText(steps.notice);
		if (text == 0) {
			notice.setVisibility(View.GONE);
			notice.setTag(null);
		} else if (!Integer.valueOf(text).equals(notice.getTag())) {
			notice.setTag(text);
			notice.setText(text);
			notice.setVisibility(View.VISIBLE);
		}
	}

	void showElapsed(long seconds) {
		String shown = DateUtils.formatElapsedTime(seconds);
		elapsed.setText(shown);
		elapsed.setContentDescription(root.getContext().getString(
				R.string.ts_elapsed_description, shown));
	}

	@StringRes
	static int noticeText(Notice notice) {
		switch (notice) {
			case CLOCK:
				return R.string.tor_hidden_services_clock_skew;
			case NO_INTERNET:
				return R.string.contact_connection_tor_no_internet;
			case ENTRY_FAILING:
				return R.string.ts_entry_failing;
			default:
				return 0;
		}
	}

	@StringRes
	static int stateLabel(Step step) {
		switch (step) {
			case DONE:
				return R.string.transfer_status_done;
			case ACTIVE:
				return R.string.sy_transfer_step_current;
			default:
				return R.string.sy_transfer_step_pending;
		}
	}

	private static void title(View row, @StringRes int text) {
		((TextView) row.findViewById(R.id.ts_step_title)).setText(text);
	}

	private static void row(View row, Step step, String active,
			String waiting) {
		Context ctx = row.getContext();
		ImageView mark = row.findViewById(R.id.ts_step_mark);
		TextView title = row.findViewById(R.id.ts_step_title);
		TextView hint = row.findViewById(R.id.ts_step_hint);
		String sub;
		switch (step) {
			case DONE:
				sub = ctx.getString(R.string.transfer_status_done);
				break;
			case ACTIVE:
				sub = active;
				break;
			default:
				sub = waiting;
				break;
		}
		hint.setText(sub);
		hint.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
		hint.setTextColor(MaterialColors.getColor(hint,
				step == Step.ACTIVE ? R.attr.zerionColorAccentText
						: R.attr.zerionColorOnSurfaceMuted));
		title.setTextColor(MaterialColors.getColor(title,
				step == Step.WAITING ? R.attr.zerionColorOnSurfaceMuted
						: R.attr.zerionColorOnSurface));
		ViewCompat.setStateDescription(row, ctx.getString(stateLabel(step)));
		if (row.getTag(R.id.ts_step_mark) == step) return;
		row.setTag(R.id.ts_step_mark, step);
		switch (step) {
			case DONE:
				mark.setBackgroundResource(R.drawable.bg_sy_success_core);
				mark.setImageResource(R.drawable.ic_check_white);
				mark.setImageTintList(ColorStateList.valueOf(
						MaterialColors.getColor(mark,
								R.attr.zerionColorBackground)));
				break;
			case ACTIVE:
				mark.setBackgroundResource(R.drawable.bg_lock_core);
				mark.setImageResource(R.drawable.ic_sy_step_dot);
				mark.setImageTintList(null);
				break;
			default:
				mark.setBackgroundResource(R.drawable.bg_sy_step_pending);
				mark.setImageDrawable(null);
				mark.setImageTintList(null);
				break;
		}
	}
}
