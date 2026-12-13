package com.professor.zerion.android.util;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.professor.zerion.R;
import com.professor.zerion.android.channel.ChannelSheets;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.core.util.Consumer;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public final class ReactionSheet {

	private ReactionSheet() {
	}

	public static BottomSheetDialog show(Context ctx, String[] emojis,
			Consumer<String> onPicked) {
		LayoutInflater inflater = LayoutInflater.from(ctx);
		View content = inflater.inflate(R.layout.sheet_reactions, null, false);
		ViewGroup row = content.findViewById(R.id.sheetReactions);
		BottomSheetDialog dialog = ChannelSheets.create(ctx, content, false);
		for (String emoji : emojis) {
			View cell = inflater.inflate(R.layout.item_sheet_reaction, row,
					false);
			TextView view = cell.findViewById(R.id.reactionEmoji);
			view.setText(emoji);
			view.setContentDescription(emoji);
			view.setOnClickListener(v -> {
				dialog.dismiss();
				onPicked.accept(emoji);
			});
			row.addView(cell);
		}
		dialog.show();
		return dialog;
	}
}
