package com.professor.zerion.android.util;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import com.professor.zerion.android.channel.ChannelSheets;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public final class ConfirmSheet {

	private final Context ctx;
	private final View content;
	private final BottomSheetDialog dialog;

	public ConfirmSheet(Context ctx) {
		this.ctx = ctx;
		content = LayoutInflater.from(ctx)
				.inflate(R.layout.sheet_confirm, null, false);
		dialog = ChannelSheets.create(ctx, content, false);
	}

	public ConfirmSheet icon(@DrawableRes int icon, boolean danger) {
		ImageView view = content.findViewById(R.id.sheetIcon);
		view.setImageResource(icon);
		if (danger) {
			view.setImageTintList(android.content.res.ColorStateList.valueOf(
					MaterialColors.getColor(view,
							R.attr.zerionColorDangerText)));
		}
		return this;
	}

	public ConfirmSheet title(CharSequence title) {
		((TextView) content.findViewById(R.id.sheetTitle)).setText(title);
		return this;
	}

	public ConfirmSheet message(CharSequence message) {
		((TextView) content.findViewById(R.id.sheetMessage)).setText(message);
		return this;
	}

	public ConfirmSheet note(CharSequence note) {
		TextView view = content.findViewById(R.id.sheetNote);
		view.setText(note);
		view.setVisibility(View.VISIBLE);
		return this;
	}

	public ConfirmSheet primary(@StringRes int label, Runnable action) {
		return bind(R.id.sheetPrimary, label, action);
	}

	public ConfirmSheet danger(@StringRes int label, Runnable action) {
		return bind(R.id.sheetDanger, label, action);
	}

	public ConfirmSheet secondary(@StringRes int label,
			@Nullable Runnable action) {
		return bind(R.id.sheetSecondary, label, action);
	}

	public BottomSheetDialog show() {
		dialog.show();
		return dialog;
	}

	private ConfirmSheet bind(int id, @StringRes int label,
			@Nullable Runnable action) {
		MaterialButton button = content.findViewById(id);
		button.setText(ctx.getString(label));
		button.setVisibility(View.VISIBLE);
		button.setOnClickListener(v -> {
			dialog.dismiss();
			if (action != null) action.run();
		});
		return this;
	}
}
