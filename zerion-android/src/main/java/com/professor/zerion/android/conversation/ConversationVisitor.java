package com.professor.zerion.android.conversation;

import android.content.Context;

import org.zerionproject.core.api.identity.Author;
import org.zerionproject.core.api.sync.MessageId;
import com.professor.zerion.R;
import com.professor.zerion.android.attachment.AttachmentItem;
import org.zerionproject.app.api.conversation.ConversationMessageVisitor;
import org.zerionproject.app.api.grouptr.GroupTrInvitationHeader;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.introduction.IntroductionRequest;
import org.zerionproject.app.api.introduction.IntroductionResponse;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.List;

import javax.annotation.Nullable;

import androidx.lifecycle.LiveData;

import static java.util.Collections.emptyList;
import static com.professor.zerion.android.conversation.ConversationRequestItem.RequestType.INTRODUCTION;

import com.professor.zerion.android.conversation.voice.LegacyCallSignal;
import com.professor.zerion.android.util.DisplayNames;
import com.professor.zerion.android.util.SenderText;

@NotNullByDefault
class ConversationVisitor implements
		ConversationMessageVisitor<ConversationItem> {

	private final Context ctx;
	private final TextCache textCache;
	private final AttachmentCache attachmentCache;
	private final LiveData<String> contactName;
	@Nullable
	private final ConversationViewModel viewModel;
	@Nullable
	private final GroupTrManager groupTrManager;
	private volatile boolean lazyAttachmentMode = false;

	ConversationVisitor(Context ctx, TextCache textCache,
			AttachmentCache attachmentCache, LiveData<String> contactName,
			@Nullable ConversationViewModel viewModel) {
		this(ctx, textCache, attachmentCache, contactName, viewModel, null);
	}

	ConversationVisitor(Context ctx, TextCache textCache,
			AttachmentCache attachmentCache, LiveData<String> contactName,
			@Nullable ConversationViewModel viewModel,
			@Nullable GroupTrManager groupTrManager) {
		this.ctx = ctx;
		this.textCache = textCache;
		this.attachmentCache = attachmentCache;
		this.contactName = contactName;
		this.viewModel = viewModel;
		this.groupTrManager = groupTrManager;
	}

	void setLazyAttachmentMode(boolean lazy) {
		this.lazyAttachmentMode = lazy;
	}

	@Override
	@Nullable
	public ConversationItem visitPrivateMessageHeader(PrivateMessageHeader h) {
		if (h.isViewOnce()) return new ConversationViewOnceItem(h, contactName);
		if (h.hasText()) {
			String text = textCache.getText(h.getId());
			if (text != null) {
				if (text.startsWith("VOICE_CALL:")) {
					if (!h.isLocal()) return null;
					return parseVoiceCallMessage(text, h);
				}
				if (LegacyCallSignal.isSignal(text)) {
					return null;
				}
				if (ConversationSecretNoteItem.isSecretNoteText(text)) {
					ConversationSecretNoteItem secretItem =
							new ConversationSecretNoteItem(h, contactName);
					secretItem.setText(text);
					return secretItem;
				}
			}
		}

		ConversationMessageItem item;
		if (lazyAttachmentMode) {
			if (h.isLocal()) {
				item = new ConversationMessageItem(
						R.layout.list_item_conversation_msg_out, h, contactName);
			} else {
				item = new ConversationMessageItem(
						R.layout.list_item_conversation_msg_in, h, contactName);
			}
		} else {
			List<AttachmentItem> attachments;
			if (h.getAttachmentHeaders().isEmpty()) {
				attachments = emptyList();
			} else {
				attachments = attachmentCache.getAttachmentItems(h);
			}
			if (h.isLocal()) {
				item = new ConversationMessageItem(
						R.layout.list_item_conversation_msg_out, h, contactName,
						attachments);
			} else {
				item = new ConversationMessageItem(
						R.layout.list_item_conversation_msg_in, h, contactName,
						attachments);
			}
		}
		if (h.hasText()) {
			String text = textCache.getText(h.getId());
			if (text != null && !text.startsWith("VOICE_CALL:") &&
					!LegacyCallSignal.isSignal(text) &&
					!ConversationSecretNoteItem.isSecretNoteText(text)) {
				item.setText(text);
			}
		}

		if (viewModel != null) {
			org.zerionproject.core.api.Pair<MessageId, String> replyContext =
					viewModel.getReplyContext(h.getId());
			if (replyContext != null) {
				item.setReplyToMessageId(replyContext.getFirst());
				item.setReplyToText(SecretNotes.quotable(ctx,
						replyContext.getSecond()));
				item.setReplyToLocal(viewModel.quotedDirection(
						replyContext.getFirst()));
			} else if (h.getReplyToId() != null) {
				bindQuote(item, h.getReplyToId(),
						viewModel.quotedDirection(h.getReplyToId()));
			}
		} else if (h.getReplyToId() != null) {
			bindQuote(item, h.getReplyToId(), null);
		}
		MessageId quoted = item.getReplyToMessageId();
		if (viewModel != null && quoted != null) {
			item.setReplyToEdited(viewModel.isEdited(quoted));
		}

		return item;
	}

	private void bindQuote(ConversationItem item, MessageId quoted,
			@Nullable Boolean quotedLocal) {
		item.setReplyToMessageId(quoted);
		item.setReplyToLocal(quotedLocal);
		String replyText = quotedLocal == null ? null
				: textCache.getText(quoted);
		item.setReplyToText(replyText != null
				? SecretNotes.quotable(ctx, replyText)
				: ctx.getString(R.string.reply_original_unavailable));
	}

	static String introducedName(Author author, @Nullable String alias,
			boolean isolated) {
		String name = SenderText.name(author.getName());
		if (name.isEmpty()) name = DisplayNames.PLACEHOLDER;
		if (alias == null) return isolated ? DisplayNames.isolate(name) : name;
		return String.format("%s (%s)",
				DisplayNames.isolate(SenderText.name(alias)),
				DisplayNames.isolate(name));
	}

	private String getContactNameOrDefault() {
		String name = contactName.getValue();
		return name != null
				? androidx.core.text.BidiFormatter.getInstance().unicodeWrap(name)
				: "";
	}

	@Override
	public ConversationItem visitIntroductionRequest(IntroductionRequest r) {
		String subject = introducedName(r.getNameable(), r.getAlias(), false);
		String name = introducedName(r.getNameable(), r.getAlias(), true);
		if (r.isLocal()) {
			String text = ctx.getString(R.string.introduction_request_sent,
					getContactNameOrDefault(), name);
			return new ConversationNoticeItem(
					R.layout.list_item_conversation_notice_out, text,
					contactName, r);
		} else {
			String text;
			if (r.wasAnswered()) {
				text = ctx.getString(
						R.string.introduction_request_answered_received,
						getContactNameOrDefault(), name);
			} else if (r.isContact()) {
				text = ctx.getString(
						R.string.introduction_request_exists_received,
						getContactNameOrDefault(), name);
			} else {
				text = ctx.getString(R.string.introduction_request_received,
						getContactNameOrDefault(), name);
			}
			ConversationRequestItem item = new ConversationRequestItem(
					R.layout.list_item_conversation_request, text, contactName,
					INTRODUCTION, r);
			item.setSubjectName(subject);
			return item;
		}
	}

	@Override
	public ConversationItem visitIntroductionResponse(IntroductionResponse r) {
		String introducedAuthor = introducedName(r.getIntroducedAuthor(),
				r.getIntroducedAuthorInfo().getAlias(), true);
		if (r.isLocal()) {
			String text;
			if (r.wasAccepted()) {
				String suffix = r.canSucceed() ? "\n\n" + ctx.getString(
						R.string.introduction_response_accepted_sent_info,
						introducedAuthor) : "";
				text = ctx.getString(
						R.string.introduction_response_accepted_sent,
						introducedAuthor) + suffix;
			} else if (r.isAutoDecline()) {
				text = ctx.getString(
						R.string.introduction_response_declined_auto,
						introducedAuthor);
			} else {
				text = ctx.getString(
						R.string.introduction_response_declined_sent,
						introducedAuthor);
			}
			return new ConversationNoticeItem(
					R.layout.list_item_conversation_notice_out, text,
					contactName, r);
		} else {
			String text;
			if (r.wasAccepted()) {
				text = ctx.getString(
						R.string.introduction_response_accepted_received,
						getContactNameOrDefault(),
						introducedAuthor);
			} else if (r.isIntroducer()) {
				text = ctx.getString(
						R.string.introduction_response_declined_received,
						getContactNameOrDefault(),
						introducedAuthor);
			} else {
				text = ctx.getString(
						R.string.introduction_response_declined_received_by_introducee,
						getContactNameOrDefault(),
						introducedAuthor);
			}
			return new ConversationNoticeItem(
					R.layout.list_item_conversation_notice_in, text,
					contactName, r);
		}
	}

	@Override
	public ConversationItem visitGroupTrInvitation(
			GroupTrInvitationHeader h) {
		String cleanName = SenderText.name(h.getGroupName());
		String groupName = cleanName.isEmpty() ? ""
				: DisplayNames.isolate(cleanName);
		String creatorName = SenderText.isolatedName(h.getCreatorName());
		if (h.isLocal()) {
			String text = groupName.isEmpty()
					? ctx.getString(
							R.string.groups_invitations_invitation_sent,
							getContactNameOrDefault(), "")
					: ctx.getString(
							R.string.groups_invitations_invitation_sent,
							getContactNameOrDefault(), groupName);
			return new ConversationNoticeItem(
					R.layout.list_item_conversation_notice_out, text,
					contactName, h);
		}
		String text;
		if (h.isMemberInvite() && groupName.isEmpty()) {
			text = ctx.getString(
					R.string.grouptr_member_invitation_received_no_name,
					getContactNameOrDefault(), creatorName);
		} else if (h.isMemberInvite()) {
			text = ctx.getString(R.string.grouptr_member_invitation_received,
					getContactNameOrDefault(), groupName, creatorName);
		} else if (groupName.isEmpty()) {
			text = ctx.getString(R.string.grouptr_invitation_received_no_name,
					getContactNameOrDefault());
		} else {
			text = ctx.getString(R.string.grouptr_invitation_received,
					getContactNameOrDefault(), groupName);
		}
		if (h.isRead()) {
			return new ConversationNoticeItem(
					R.layout.list_item_conversation_notice_in, text,
					contactName, h);
		}
		return new ConversationRequestItem(
				R.layout.list_item_conversation_request, text, contactName,
				h, h.getGroupTrGroupId().getBytes(), h.isRead());
	}

	@Nullable
	private ConversationItem parseVoiceCallMessage(String text,
			PrivateMessageHeader h) {
		try {
			String payload = text.substring("VOICE_CALL:".length());
			String[] parts = payload.split(":", -1);

			if (parts.length < 2) {
				return new ConversationCallEventItem(
						R.layout.list_item_conversation_call_event,
						h,
						contactName,
						ConversationCallEventItem.CallEventType.CALL_END,
						"",
						null
				);
			}

			String typeStr = parts[0];
			String callId = parts[1];

			ConversationCallEventItem.CallEventType eventType;
			Long durationMs = null;

			switch (typeStr) {
				case "CALL_OFFER":
					eventType = ConversationCallEventItem.CallEventType.CALL_OFFER;
					break;
				case "CALL_ANSWER":
					eventType = ConversationCallEventItem.CallEventType.CALL_ANSWER;
					break;
				case "CALL_END":
					eventType = ConversationCallEventItem.CallEventType.CALL_END;
					if (parts.length >= 3) {
						try {
							durationMs = Long.parseLong(parts[2]);
						} catch (NumberFormatException e) {
						}
					}
					break;
				case "CALL_REJECT":
					eventType = ConversationCallEventItem.CallEventType.CALL_REJECT;
					break;
				default:
					return new ConversationCallEventItem(
							R.layout.list_item_conversation_call_event,
							h,
							contactName,
							ConversationCallEventItem.CallEventType.CALL_END,
							"",
							null
					);
			}

			return new ConversationCallEventItem(
					R.layout.list_item_conversation_call_event,
					h,
					contactName,
					eventType,
					callId,
					durationMs
			);

		} catch (Exception e) {
			return new ConversationCallEventItem(
					R.layout.list_item_conversation_call_event,
					h,
					contactName,
					ConversationCallEventItem.CallEventType.CALL_END,
					"",
					null
			);
		}
	}
	interface TextCache {
		@Nullable
		String getText(MessageId m);
	}

	interface AttachmentCache {
		List<AttachmentItem> getAttachmentItems(PrivateMessageHeader h);
	}
}
