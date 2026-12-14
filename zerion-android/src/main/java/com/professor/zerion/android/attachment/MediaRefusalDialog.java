package com.professor.zerion.android.attachment;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.professor.zerion.R;
import com.professor.zerion.android.channel.ChannelSheets;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
public final class MediaRefusalDialog {

	private MediaRefusalDialog() {
	}

	public static void show(Activity activity, MediaRefusedException e) {
		show(activity, e, null, 0L);
	}

	public static void show(Activity activity, MediaRefusedException e,
			@Nullable String mimeType, long sizeBytes) {
		show(activity, activity.getString(e.getUserMessage()), true, mimeType,
				sizeBytes);
	}

	@Nullable
	public static BottomSheetDialog showReason(Context ctx,
			CharSequence reason, boolean notCleaned,
			@Nullable String mimeType, long sizeBytes) {
		return show(ctx, reason, notCleaned, mimeType, sizeBytes);
	}

	@Nullable
	private static BottomSheetDialog show(Context ctx, CharSequence reason,
			boolean notCleaned, @Nullable String mimeType, long sizeBytes) {
		Activity activity = activityOf(ctx);
		if (activity != null
				&& (activity.isFinishing() || activity.isDestroyed())) {
			return null;
		}
		View content = LayoutInflater.from(ctx)
				.inflate(R.layout.ch_sheet_file_not_sent, null, false);
		((TextView) content.findViewById(R.id.chRefusalReason))
				.setText(reason);
		View card = content.findViewById(R.id.chRefusalCard);
		if (mimeType == null) {
			card.setVisibility(View.GONE);
		} else {
			int icon = AttachmentKinds.icon(mimeType);
			((ImageView) content.findViewById(R.id.chRefusalIcon))
					.setImageResource(icon);
			((ImageView) content.findViewById(R.id.chRefusalKindIcon))
					.setImageResource(icon);
			((TextView) content.findViewById(R.id.chRefusalKind)).setText(
					AttachmentKinds.describe(ctx, mimeType, sizeBytes));
		}
		content.findViewById(R.id.chRefusalAdvice).setVisibility(
				notCleaned ? View.VISIBLE : View.GONE);
		BottomSheetDialog dialog = ChannelSheets.create(ctx, content, false);
		content.findViewById(R.id.chRefusalOk)
				.setOnClickListener(v -> dialog.dismiss());
		dialog.show();
		return dialog;
	}

	@Nullable
	private static Activity activityOf(Context context) {
		Context c = context;
		while (c instanceof ContextWrapper) {
			if (c instanceof Activity) return (Activity) c;
			c = ((ContextWrapper) c).getBaseContext();
		}
		return null;
	}
}
