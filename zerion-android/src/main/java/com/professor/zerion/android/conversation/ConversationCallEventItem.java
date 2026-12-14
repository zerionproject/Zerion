package com.professor.zerion.android.conversation;

import org.zerionproject.app.api.conversation.ConversationMessageHeader;
import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.LayoutRes;
import androidx.lifecycle.LiveData;

import javax.annotation.Nullable;
import javax.annotation.concurrent.NotThreadSafe;

@NotThreadSafe
@NotNullByDefault
public class ConversationCallEventItem extends ConversationItem {

	public enum CallEventType {
		CALL_OFFER,
		CALL_ANSWER,
		CALL_END,
		CALL_REJECT
	}

	private final CallEventType eventType;
	private final String callId;
	@Nullable
	private final Long durationMs;

	ConversationCallEventItem(@LayoutRes int layoutRes,
			ConversationMessageHeader h,
			LiveData<String> contactName,
			CallEventType eventType,
			String callId,
			@Nullable Long durationMs) {
		super(layoutRes, h, contactName);
		this.eventType = eventType;
		this.callId = callId;
		this.durationMs = durationMs;
	}

	public CallEventType getEventType() {
		return eventType;
	}

	public String getCallId() {
		return callId;
	}

	@Nullable
	public Long getDurationMs() {
		return durationMs;
	}

	@Override
	boolean showsTheSameAs(ConversationItem o) {
		if (!super.showsTheSameAs(o)) return false;
		ConversationCallEventItem c = (ConversationCallEventItem) o;
		return eventType == c.eventType && callId.equals(c.callId)
				&& java.util.Objects.equals(durationMs, c.durationMs);
	}

	public String getFormattedDuration(android.content.Context ctx) {
		if (durationMs == null) {
			return "";
		}

		long seconds = durationMs / 1000;
		if (seconds < 60) {
			return ctx.getString(com.professor.zerion.R.string
					.call_duration_sec, seconds);
		}

		long minutes = seconds / 60;
		long remainingSeconds = seconds % 60;
		return ctx.getString(com.professor.zerion.R.string
				.call_duration_min_sec, minutes, remainingSeconds);
	}

	public boolean isMissed() {
		return eventType == CallEventType.CALL_REJECT && isIncoming();
	}

	@androidx.annotation.DrawableRes
	public int getDirectionIcon() {
		switch (eventType) {
			case CALL_OFFER:
			case CALL_ANSWER:
				return isIncoming()
						? com.professor.zerion.R.drawable.ic_call_received
						: com.professor.zerion.R.drawable.ic_call_made;
			case CALL_REJECT:
				return isIncoming()
						? com.professor.zerion.R.drawable.ic_call_received
						: com.professor.zerion.R.drawable.ic_call_end;
			default:
				return com.professor.zerion.R.drawable.ic_phone_white;
		}
	}

	public String getCallEventTitle(android.content.Context ctx) {
		if (eventType == CallEventType.CALL_END) {
			return ctx.getString(com.professor.zerion.R.string
					.call_event_generic);
		}
		return getCallEventText(ctx);
	}

	public String getCallEventDetail(android.content.Context ctx,
			String time) {
		if (eventType != CallEventType.CALL_END || durationMs == null
				|| durationMs <= 0) {
			return time;
		}
		return ctx.getString(com.professor.zerion.R.string
				.ch_call_event_detail, getFormattedDuration(ctx), time);
	}

	public String getCallEventText(android.content.Context ctx) {
		boolean isOutgoing = !isIncoming();

		switch (eventType) {
			case CALL_OFFER:
			case CALL_ANSWER:
				return ctx.getString(isOutgoing
						? com.professor.zerion.R.string.call_event_outgoing
						: com.professor.zerion.R.string.call_event_incoming);
			case CALL_END:
				if (durationMs != null && durationMs > 0) {
					return ctx.getString(com.professor.zerion.R.string
							.call_event_generic) + " · "
							+ getFormattedDuration(ctx);
				}
				return ctx.getString(com.professor.zerion.R.string
						.call_event_generic);
			case CALL_REJECT:
				return ctx.getString(isOutgoing
						? com.professor.zerion.R.string.call_event_declined
						: com.professor.zerion.R.string.call_event_missed);
			default:
				return ctx.getString(com.professor.zerion.R.string
						.call_event_generic);
		}
	}
}
