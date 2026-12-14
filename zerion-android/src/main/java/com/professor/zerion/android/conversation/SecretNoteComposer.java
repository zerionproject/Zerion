package com.professor.zerion.android.conversation;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.Toast;

import com.professor.zerion.R;
import com.professor.zerion.android.view.ChoiceChips;
import com.professor.zerion.android.view.TextAttachmentController;
import com.professor.zerion.android.view.TextInputView;
import com.professor.zerion.android.view.TextSendController;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

import androidx.annotation.UiThread;

@UiThread
@NotNullByDefault
final class SecretNoteComposer {

	interface Sender {
		void send(String text, int countdownSeconds);
	}

	static final int[] COUNTDOWNS = {10, 60, 300, 600, 3600, 43200};
	static final int[] LABELS = {
			R.string.secret_note_timer_direct,
			R.string.secret_note_timer_1m,
			R.string.secret_note_timer_5m,
			R.string.secret_note_timer_10m,
			R.string.secret_note_timer_1h,
			R.string.secret_note_timer_12h
	};

	private final Context ctx;
	private final View panel;
	private final ImageButton toggle;
	private final TextInputView input;
	private final TextSendController controller;
	private final Sender sender;
	private final ChoiceChips chips;
	private boolean on = false;

	SecretNoteComposer(View panel, ImageButton toggle, TextInputView input,
			TextSendController controller, Sender sender) {
		this.ctx = panel.getContext();
		this.panel = panel;
		this.toggle = toggle;
		this.input = input;
		this.controller = controller;
		this.sender = sender;
		ViewGroup group = panel.findViewById(R.id.chSecretChips);
		ChoiceChips[] holder = new ChoiceChips[1];
		chips = new ChoiceChips(group, index -> holder[0].select(index));
		holder[0] = chips;
		for (int label : LABELS) chips.add(ctx.getString(label));
		chips.select(0);
		panel.findViewById(R.id.chSecretClose)
				.setOnClickListener(v -> leave());
		toggle.setOnClickListener(v -> toggle());
		show();
	}

	boolean isOn() {
		return on;
	}

	int countdownSeconds() {
		int chosen = chips.selected();
		return COUNTDOWNS[chosen < 0 ? 0 : chosen];
	}

	void toggle() {
		if (on) leave();
		else enter();
	}

	void enter() {
		if (on) return;
		if (controller instanceof TextAttachmentController
				&& ((TextAttachmentController) controller).hasAttachments()) {
			Toast.makeText(ctx, R.string.ch_secret_note_no_attachment,
					Toast.LENGTH_SHORT).show();
			return;
		}
		on = true;
		input.hideReplyPreview();
		controller.setSecretNoteSender(this::onSend);
		show();
	}

	void leave() {
		if (!on) return;
		on = false;
		controller.setSecretNoteSender(null);
		show();
	}

	private void onSend(@Nullable String typed) {
		String text = typed == null ? "" : typed.trim();
		if (text.isEmpty()) {
			Toast.makeText(ctx, R.string.ch_secret_note_empty,
					Toast.LENGTH_SHORT).show();
			return;
		}
		if (ConversationActivity.secretNoteTooLong(text)) {
			Toast.makeText(ctx, R.string.text_too_long, Toast.LENGTH_SHORT)
					.show();
			return;
		}
		sender.send(text, countdownSeconds());
		input.clearText();
	}

	private void show() {
		panel.setVisibility(on ? View.VISIBLE : View.GONE);
		toggle.setSelected(on);
		toggle.setContentDescription(ctx.getString(on
				? R.string.ch_secret_note_leave
				: R.string.ch_secret_note_enter));
	}
}
