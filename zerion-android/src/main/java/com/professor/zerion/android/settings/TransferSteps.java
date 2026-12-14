package com.professor.zerion.android.settings;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import com.professor.zerion.android.backup.AccountTransferManager.Status;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.ViewCompat;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class TransferSteps {

	enum State {
		DONE,
		CURRENT,
		PENDING
	}

	private static final Status[] SEND = {Status.PUBLISHING,
			Status.WAITING_FOR_PEER, Status.AUTHENTICATING,
			Status.TRANSFERRING, Status.IMPORTING};
	private static final Status[] RECEIVE = {Status.CONNECTING,
			Status.AUTHENTICATING, Status.IMPORTING};

	private TransferSteps() {
	}

	static Status[] sending() {
		return SEND.clone();
	}

	static Status[] receiving() {
		return RECEIVE.clone();
	}

	static boolean pairing(@Nullable Status reported) {
		return reported == null || reported == Status.PUBLISHING
				|| reported == Status.WAITING_FOR_PEER;
	}

	@Nullable
	static State[] states(Status[] steps, @Nullable Status reported) {
		State[] out = new State[steps.length];
		if (reported == null || reported == Status.DONE) {
			State all = reported == null ? State.PENDING : State.DONE;
			for (int i = 0; i < out.length; i++) out[i] = all;
			return out;
		}
		int current = -1;
		for (int i = 0; i < steps.length; i++) {
			if (steps[i] == reported) current = i;
		}
		if (current < 0) return null;
		for (int i = 0; i < out.length; i++) {
			out[i] = i < current ? State.DONE
					: i == current ? State.CURRENT : State.PENDING;
		}
		return out;
	}

	@StringRes
	static int label(Status step) {
		switch (step) {
			case PUBLISHING:
				return R.string.transfer_status_publishing;
			case WAITING_FOR_PEER:
				return R.string.sy_transfer_step_waiting;
			case CONNECTING:
				return R.string.transfer_status_connecting;
			case AUTHENTICATING:
				return R.string.transfer_status_authenticating;
			case TRANSFERRING:
				return R.string.transfer_status_transferring;
			case IMPORTING:
				return R.string.transfer_status_importing;
			default:
				return R.string.transfer_status_done;
		}
	}

	@StringRes
	static int stateLabel(State state) {
		switch (state) {
			case DONE:
				return R.string.transfer_status_done;
			case CURRENT:
				return R.string.sy_transfer_step_current;
			default:
				return R.string.sy_transfer_step_pending;
		}
	}

	static void show(ViewGroup list, Status[] steps,
			@Nullable Status reported) {
		State[] states = states(steps, reported);
		if (states == null) return;
		if (list.getChildCount() != steps.length) {
			list.removeAllViews();
			LayoutInflater inflater = LayoutInflater.from(list.getContext());
			for (Status step : steps) {
				View row = inflater.inflate(R.layout.item_sy_transfer_step,
						list, false);
				((TextView) row.findViewById(R.id.sy_step_label))
						.setText(label(step));
				list.addView(row);
			}
		}
		for (int i = 0; i < steps.length; i++) {
			bind(list.getChildAt(i), states[i]);
		}
	}

	private static void bind(View row, State state) {
		ImageView mark = row.findViewById(R.id.sy_step_mark);
		TextView label = row.findViewById(R.id.sy_step_label);
		Object shown = row.getTag(R.id.sy_step_mark);
		if (shown == state) return;
		row.setTag(R.id.sy_step_mark, state);
		switch (state) {
			case DONE:
				mark.setBackgroundResource(R.drawable.bg_sy_success_core);
				mark.setImageResource(R.drawable.ic_check_white);
				mark.setImageTintList(ColorStateList.valueOf(
						MaterialColors.getColor(mark,
								R.attr.zerionColorBackground)));
				break;
			case CURRENT:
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
		label.setTextColor(MaterialColors.getColor(label,
				state == State.PENDING ? R.attr.zerionColorOnSurfaceMuted
						: R.attr.zerionColorOnSurface));
		ViewCompat.setStateDescription(row,
				row.getContext().getString(stateLabel(state)));
		if (state == State.CURRENT && shown != null) {
			row.announceForAccessibility(label.getText());
		}
	}
}
