package com.professor.zerion.android.channel;

import com.professor.zerion.android.util.SenderText;
import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.attachment.AttachmentKinds;
import com.professor.zerion.android.util.DisplayNames;
import com.professor.zerion.android.util.UiUtils;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.app.api.channel.ChannelConstants;
import org.zerionproject.app.api.channel.ChannelPost;

import java.util.List;

import javax.annotation.Nullable;

import androidx.annotation.StringRes;

@NotNullByDefault
final class CommentedPost {

	private CommentedPost() {
	}

	@Nullable
	static ChannelPost find(List<ChannelPost> posts, long seq) {
		for (ChannelPost p : posts) {
			if (p.getSeqNum() == seq) return p;
		}
		return null;
	}

	@StringRes
	static int role(boolean memberPost, boolean signedByEditor) {
		if (memberPost) return R.string.channels_member_role_subscriber;
		if (signedByEditor) return R.string.channels_post_signer_editor;
		return R.string.channels_delegations_role_owner;
	}

	static String meta(Context ctx, @Nullable String channelName,
			ChannelPost post) {
		return ctx.getString(R.string.gc_three_parts,
				ChannelNames.shown(ctx, channelName),
				ctx.getString(role(post.isMemberPost(),
						post.getDelegateSignerEd25519PubKey() != null)),
				UiUtils.formatChannelHour(ctx, post.getTimestampHourMs()));
	}

	static String roleAndTime(Context ctx, ChannelPost post) {
		return ctx.getString(R.string.gc_two_parts,
				ctx.getString(role(post.isMemberPost(),
						post.getDelegateSignerEd25519PubKey() != null)),
				UiUtils.formatChannelHour(ctx, post.getTimestampHourMs()));
	}

	static String body(Context ctx, ChannelPost post) {
		if (post.isWithheld()) {
			return ctx.getString(R.string.channels_post_withheld);
		}
		if (ChannelConstants.DELETED_POST_PLACEHOLDER.equals(post.getBody())) {
			return ctx.getString(R.string.channels_post_deleted);
		}
		String text = SenderText.body(post.getBody()).trim();
		if (!text.isEmpty()) return text;
		if (post.getAttachments().isEmpty()) return "";
		ChannelPost.ChannelAttachment first = post.getAttachments().get(0);
		return AttachmentKinds.describe(ctx, first.getMimeType(),
				first.getSizeBytes());
	}

	static String commentingAs(Context ctx, String name) {
		String shown = DisplayNames.clean(name).trim();
		return shown.isEmpty() ? ctx.getString(R.string.gc_commenting_unnamed)
				: ctx.getString(R.string.gc_commenting_as, shown);
	}
}
