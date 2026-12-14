package com.professor.zerion.android.conversation;

import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.UiThread;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

@UiThread
@NotNullByDefault
class ConversationCallEventViewHolder extends ConversationItemViewHolder {

	private final LinearLayout row;
	private final ImageView callIcon;
	private final TextView callEventText;
	private final TextView timeView;

	private final SimpleDateFormat timeFormat =
			new SimpleDateFormat("HH:mm", Locale.getDefault());

	ConversationCallEventViewHolder(View v) {
		super(v, null, true);
		row = v.findViewById(R.id.callEventRow);
		callIcon = v.findViewById(R.id.callIcon);
		callEventText = v.findViewById(R.id.callEventText);
		timeView = v.findViewById(R.id.time);
	}

	@Override
	void bind(ConversationItem item, boolean selected) {
		ConversationCallEventItem callEvent = (ConversationCallEventItem) item;

		row.setGravity(callEvent.isIncoming() ? Gravity.START : Gravity.END);
		callIcon.setImageResource(callEvent.getDirectionIcon());
		callIcon.setImageTintList(ColorStateList.valueOf(
				MaterialColors.getColor(callIcon, tint(callEvent))));
		callEventText.setText(
				callEvent.getCallEventTitle(callEventText.getContext()));
		bindTimeOnly(item);
	}

	@Override
	void bindTimeOnly(ConversationItem item) {
		ConversationCallEventItem callEvent = (ConversationCallEventItem) item;
		timeView.setText(callEvent.getCallEventDetail(timeView.getContext(),
				timeFormat.format(new Date(item.getTime()))));
	}

	private static int tint(ConversationCallEventItem callEvent) {
		if (callEvent.isMissed()) return R.attr.zerionColorDangerText;
		switch (callEvent.getEventType()) {
			case CALL_OFFER:
			case CALL_ANSWER:
				return callEvent.isIncoming() ? R.attr.zerionColorSuccess
						: R.attr.zerionColorAccentIcon;
			default:
				return R.attr.zerionColorOnSurfaceMuted;
		}
	}
}
