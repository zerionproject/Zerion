package com.professor.zerion.android.view;

import android.content.Context;
import android.os.Parcelable;
import android.view.View;
import android.widget.Toast;

import com.google.android.material.snackbar.Snackbar;

import com.professor.zerion.R;
import com.professor.zerion.android.view.EmojiTextInputView.TextInputListener;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.List;

import androidx.annotation.CallSuper;
import androidx.annotation.Nullable;
import androidx.annotation.UiThread;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;

import static android.widget.Toast.LENGTH_LONG;
import static com.google.android.material.snackbar.Snackbar.LENGTH_SHORT;
import static java.util.Collections.emptyList;
import static com.professor.zerion.android.view.TextSendController.SendState.ERROR;
import static com.professor.zerion.android.view.TextSendController.SendState.SENT;
import static com.professor.zerion.android.view.TextSendController.SendState.UNEXPECTED_TIMER;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;

@UiThread
@NotNullByDefault
public class TextSendController implements TextInputListener {

	protected final EmojiTextInputView textInput;
	protected final View compositeSendButton;
	protected final SendListener listener;

	protected boolean textIsEmpty = true;
	private boolean ready = true;
	private long currentTimer = NO_AUTO_DELETE_TIMER;
	protected long expectedTimer = NO_AUTO_DELETE_TIMER;
	private boolean timerChangeAutoAccepted = false;

	private CharSequence defaultHint;
	private final boolean allowEmptyText;
	@Nullable
	private SecretNoteSender secretNoteSender;

	public TextSendController(TextInputView v, SendListener listener,
			boolean allowEmptyText) {
		this.compositeSendButton = v.findViewById(R.id.compositeSendButton);
		this.compositeSendButton.setOnClickListener(view -> onSendEvent());
		this.listener = listener;
		this.textInput = v.getEmojiTextInputView();
		this.defaultHint = textInput.getHint();
		this.allowEmptyText = allowEmptyText;
	}

	@Override
	public void onTextIsEmptyChanged(boolean isEmpty) {
		textIsEmpty = isEmpty;
		if (!isEmpty) onStartingMessage();
		updateViewState();
	}

	public void setSecretNoteSender(@Nullable SecretNoteSender sender) {
		secretNoteSender = sender;
		if (compositeSendButton instanceof CompositeSendButton) {
			((CompositeSendButton) compositeSendButton)
					.setSecretNoteMode(sender != null);
		}
		updateViewState();
	}

	public boolean isSecretNoteMode() {
		return secretNoteSender != null;
	}

	public void setDefaultHint(CharSequence hint) {
		defaultHint = hint;
		updateViewState();
	}

	protected final boolean sendAsSecretNote() {
		SecretNoteSender sender = secretNoteSender;
		if (sender == null) return false;
		if (ready) sender.onSendSecretNote(textInput.getText());
		return true;
	}

	@Override
	public void onSendEvent() {
		if (sendAsSecretNote()) return;
		if (canSend()) {
			com.professor.zerion.android.util.Haptics.confirm(
					compositeSendButton);
			listener.onSendClick(textInput.getText(), emptyList(),
					expectedTimer).observe(listener, this::onSendStateChanged);
		}
	}

	@CallSuper
	protected void onSendStateChanged(SendState sendState) {
		if (sendState == SENT) {
			textInput.clearText();
			timerChangeAutoAccepted = false;
		} else if (sendState == UNEXPECTED_TIMER) {
			if (!timerChangeAutoAccepted) {
				timerChangeAutoAccepted = true;
				expectedTimer = currentTimer;
				onSendEvent();
			} else {
				boolean enabled = expectedTimer == NO_AUTO_DELETE_TIMER;
				showTimerChangedDialog(enabled);
				timerChangeAutoAccepted = false;
			}
		} else if (sendState == ERROR) {
			com.professor.zerion.android.util.Haptics.error(
					compositeSendButton);
			Toast.makeText(textInput.getContext(), R.string.message_error,
					LENGTH_LONG).show();
			timerChangeAutoAccepted = false;
		}
	}

	protected void onStartingMessage() {
		expectedTimer = currentTimer;
		timerChangeAutoAccepted = false;
	}

	public void setReady(boolean ready) {
		this.ready = ready;
		updateViewState();
	}

	public void setAutoDeleteTimer(long timer) {
		currentTimer = timer;
		updateViewState();
	}

	@CallSuper
	protected void updateViewState() {
		textInput.setEnabled(isTextInputEnabled());
		textInput.setHint(getCurrentTextHint());
		compositeSendButton.setEnabled(isSendButtonEnabled());
		if (compositeSendButton instanceof CompositeSendButton) {
			CompositeSendButton sendButton =
					(CompositeSendButton) compositeSendButton;
			sendButton.setBombVisible(isBombVisible());
		}
	}

	protected boolean isTextInputEnabled() {
		return ready;
	}

	protected boolean isSendButtonEnabled() {
		if (secretNoteSender != null) return ready;
		return ready && (!textIsEmpty || canSendEmptyText());
	}

	protected boolean isBombVisible() {
		return currentTimer != NO_AUTO_DELETE_TIMER;
	}

	protected CharSequence getCurrentTextHint() {
		if (secretNoteSender != null) {
			return textInput.getContext().getString(
					R.string.secret_note_label);
		}
		if (currentTimer == NO_AUTO_DELETE_TIMER) {
			return defaultHint;
		} else {
			Context ctx = textInput.getContext();
			return ctx.getString(R.string.message_hint_auto_delete);
		}
	}

	protected final boolean canSend() {
		if (textInput.isTooLong()) {
			Snackbar.make(compositeSendButton, R.string.text_too_long,
					LENGTH_SHORT).show();
			return false;
		}
		return ready && (canSendEmptyText() || !textIsEmpty);
	}

	protected boolean canSendEmptyText() {
		return allowEmptyText;
	}

	private void showTimerChangedDialog(boolean enabled) {
		Context ctx = textInput.getContext();
		int message =
				enabled ? R.string.auto_delete_changed_warning_message_enabled :
						R.string.auto_delete_changed_warning_message_disabled;
		new com.professor.zerion.android.security.SecureAlertDialogBuilder(ctx, R.style.ZerionDialogTheme)
				.setTitle(R.string.auto_delete_changed_warning_title)
				.setMessage(message)
				.setPositiveButton(R.string.auto_delete_changed_warning_send,
						(dialog, which) -> {
							expectedTimer = currentTimer;
							onSendEvent();
						})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	@Nullable
	public Parcelable onSaveInstanceState(@Nullable Parcelable superState) {
		return superState;
	}

	@Nullable
	public Parcelable onRestoreInstanceState(Parcelable state) {
		return state;
	}

	public enum SendState {SENT, ERROR, UNEXPECTED_TIMER}

	public interface SecretNoteSender {
		void onSendSecretNote(@Nullable String text);
	}

	public interface SendListener extends LifecycleOwner {
		LiveData<SendState> onSendClick(@Nullable String text,
				List<AttachmentHeader> headers, long expectedAutoDeleteTimer);

		default LiveData<SendState> onSendClick(@Nullable String text,
				List<AttachmentHeader> headers, long expectedAutoDeleteTimer,
				boolean viewOnce) {
			return onSendClick(text, headers, expectedAutoDeleteTimer);
		}
	}

}
