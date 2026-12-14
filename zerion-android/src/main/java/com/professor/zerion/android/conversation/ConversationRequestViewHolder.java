package com.professor.zerion.android.conversation;

import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.professor.zerion.R;
import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.UiThread;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;

@UiThread
@NotNullByDefault
class ConversationRequestViewHolder extends ConversationNoticeViewHolder {

	private final Button acceptButton;
	private final Button declineButton;
	private final View introHeader;
	private final TextView introAvatar;
	private final TextView introName;
	private final View introNote;
	private final View requestIcon;

	ConversationRequestViewHolder(View v, ConversationListener listener,
			boolean isIncoming) {
		super(v, listener, isIncoming);
		acceptButton = v.findViewById(R.id.acceptButton);
		declineButton = v.findViewById(R.id.declineButton);
		introHeader = v.findViewById(R.id.chIntroHeader);
		introAvatar = v.findViewById(R.id.chIntroAvatar);
		introName = v.findViewById(R.id.chIntroName);
		introNote = v.findViewById(R.id.chIntroNote);
		requestIcon = v.findViewById(R.id.request_icon);
	}

	@Override
	void bind(ConversationItem item, boolean selected) {
		ConversationRequestItem request = (ConversationRequestItem) item;
		super.bind(request, selected);

		String subject = request.getSubjectName();
		boolean introduction = request.getRequestType()
				== ConversationRequestItem.RequestType.INTRODUCTION
				&& subject != null;
		introHeader.setVisibility(introduction ? VISIBLE : GONE);
		requestIcon.setVisibility(introduction ? GONE : VISIBLE);
		introNote.setVisibility(introduction && !request.wasAnswered()
				? VISIBLE : GONE);
		if (introduction) {
			introAvatar.setText(ConversationRequestItem.initialOf(subject));
			introName.setText(subject);
		}

		if (request.wasAnswered() && request.canBeOpened()) {
			acceptButton.setVisibility(VISIBLE);
			acceptButton.setText(R.string.open);
			acceptButton.setOnClickListener(
					v -> listener.openRequestedShareable(request));
			declineButton.setVisibility(GONE);
		} else if (request.wasAnswered()) {
			acceptButton.setVisibility(GONE);
			declineButton.setVisibility(GONE);
		} else {
			acceptButton.setVisibility(VISIBLE);
			acceptButton.setText(R.string.accept);
			acceptButton.setOnClickListener(v -> {
				request.setAnswered();
				acceptButton.setEnabled(false);
				declineButton.setEnabled(false);
				listener.respondToRequest(request, true);
			});
			declineButton.setVisibility(VISIBLE);
			declineButton.setOnClickListener(v -> {
				request.setAnswered();
				acceptButton.setEnabled(false);
				declineButton.setEnabled(false);
				listener.respondToRequest(request, false);
			});
		}
		boolean answered = request.wasAnswered();
		acceptButton.setEnabled(!answered);
		declineButton.setEnabled(!answered);
	}

}
