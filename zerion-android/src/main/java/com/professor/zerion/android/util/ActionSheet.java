package com.professor.zerion.android.util;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import com.professor.zerion.android.channel.ChannelSheets;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.DrawableRes;
import androidx.annotation.LayoutRes;
import androidx.annotation.StringRes;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public final class ActionSheet {

	public interface Toggle {
		void changed(boolean on);
	}

	private final Context ctx;
	private final View content;
	private final ViewGroup rows;
	private final BottomSheetDialog dialog;

	public ActionSheet(Context ctx) {
		this.ctx = ctx;
		content = LayoutInflater.from(ctx)
				.inflate(R.layout.sheet_actions, null, false);
		rows = content.findViewById(R.id.sheetRows);
		dialog = ChannelSheets.create(ctx, content, false);
	}

	public ActionSheet title(CharSequence title) {
		return text(R.id.sheetTitle, title);
	}

	public ActionSheet subtitle(CharSequence subtitle) {
		return text(R.id.sheetSubtitle, subtitle);
	}

	public ActionSheet action(@DrawableRes int icon, @StringRes int label,
			Runnable action) {
		return row(icon, ctx.getString(label), false, action);
	}

	public ActionSheet action(@DrawableRes int icon, CharSequence label,
			Runnable action) {
		return row(icon, label, false, action);
	}

	public ActionSheet danger(@DrawableRes int icon, @StringRes int label,
			Runnable action) {
		return row(icon, ctx.getString(label), true, action);
	}

	public ActionSheet danger(@DrawableRes int icon, CharSequence label,
			Runnable action) {
		return row(icon, label, true, action);
	}

	public ActionSheet option(@StringRes int label, boolean selected,
			Runnable action) {
		return option(ctx.getString(label), selected, action);
	}

	public ActionSheet option(CharSequence label, boolean selected,
			Runnable action) {
		View row = LayoutInflater.from(ctx)
				.inflate(R.layout.item_sheet_action, rows, false);
		ImageView image = row.findViewById(R.id.actionIcon);
		TextView text = row.findViewById(R.id.actionLabel);
		ImageView check = row.findViewById(R.id.actionCheck);
		image.setVisibility(View.GONE);
		ViewGroup.MarginLayoutParams margins =
				(ViewGroup.MarginLayoutParams) text.getLayoutParams();
		margins.setMarginStart(0);
		text.setLayoutParams(margins);
		text.setText(label);
		check.setImageTintList(ColorStateList.valueOf(
				MaterialColors.getColor(row, R.attr.zerionColorAccentIcon)));
		check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
		row.setSelected(selected);
		return add(row, action);
	}

	public ActionSheet toggle(@LayoutRes int layout, boolean on,
			Toggle listener) {
		View row = LayoutInflater.from(ctx).inflate(layout, rows, false);
		CompoundButton button = row.findViewById(R.id.sheetToggle);
		button.setChecked(on);
		button.setOnCheckedChangeListener(
				(b, checked) -> listener.changed(checked));
		rows.addView(row);
		return this;
	}

	public BottomSheetDialog create() {
		return dialog;
	}

	public BottomSheetDialog show() {
		dialog.show();
		return dialog;
	}

	private ActionSheet text(int id, CharSequence value) {
		TextView view = content.findViewById(id);
		view.setText(value);
		view.setVisibility(View.VISIBLE);
		return this;
	}

	private ActionSheet row(@DrawableRes int icon, CharSequence label,
			boolean danger, Runnable action) {
		View row = LayoutInflater.from(ctx)
				.inflate(R.layout.item_sheet_action, rows, false);
		ImageView image = row.findViewById(R.id.actionIcon);
		TextView text = row.findViewById(R.id.actionLabel);
		image.setImageResource(icon);
		text.setText(label);
		if (danger) {
			int colour = MaterialColors.getColor(row,
					R.attr.zerionColorDangerText);
			image.setImageTintList(ColorStateList.valueOf(colour));
			text.setTextColor(colour);
		}
		return add(row, action);
	}

	private ActionSheet add(View row, Runnable action) {
		row.setOnClickListener(v -> {
			dialog.dismiss();
			action.run();
		});
		rows.addView(row);
		return this;
	}
}
