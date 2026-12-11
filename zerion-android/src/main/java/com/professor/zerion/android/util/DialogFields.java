package com.professor.zerion.android.util;

import android.view.ViewGroup;
import android.widget.EditText;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class DialogFields {

	private DialogFields() {
	}

	public static void style(EditText field) {
		float density = field.getResources().getDisplayMetrics().density;
		int horizontal = Math.round(16 * density);
		int vertical = Math.round(14 * density);
		field.setBackgroundResource(R.drawable.bg_dialog_field);
		field.setPadding(horizontal, vertical, horizontal, vertical);
		field.setTextSize(16);
		ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT);
		lp.topMargin = Math.round(10 * density);
		field.setLayoutParams(lp);
	}
}
