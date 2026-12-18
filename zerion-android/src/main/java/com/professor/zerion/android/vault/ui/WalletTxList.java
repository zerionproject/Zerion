package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
final class WalletTxList {

	static final String TAG_PENDING_HEADING = "pending-heading";
	static final String TAG_HISTORY_HEADING = "history-heading";
	static final String TAG_PENDING_ROW = "pending-row";
	static final String TAG_HISTORY_ROW = "history-row";

	static final class Item {

		final boolean pending;
		@DrawableRes
		final int icon;
		final WalletTxView.Tone iconTone;
		final String title;
		final WalletTxView.Tone titleTone;
		final String id;
		final String status;
		final WalletTxView.Tone statusTone;
		@Nullable
		final Runnable open;

		private Item(boolean pending, @DrawableRes int icon,
				WalletTxView.Tone iconTone, String title,
				WalletTxView.Tone titleTone, String id, String status,
				WalletTxView.Tone statusTone, @Nullable Runnable open) {
			this.pending = pending;
			this.icon = icon;
			this.iconTone = iconTone;
			this.title = title;
			this.titleTone = titleTone;
			this.id = id;
			this.status = status;
			this.statusTone = statusTone;
			this.open = open;
		}

		static Item of(WalletTxView tx, Runnable open) {
			WalletTxView.Tone in = tx.received ? WalletTxView.Tone.GOOD
					: WalletTxView.Tone.PLAIN;
			return new Item(tx.pending(), tx.received
					? R.drawable.ic_call_received : R.drawable.ic_call_made,
					in, tx.headline, in, tx.listId, tx.listStatus,
					tx.statusTone, open);
		}

		static Item notice(String title, String status) {
			return new Item(false, R.drawable.ic_warning,
					WalletTxView.Tone.WARN, title, WalletTxView.Tone.PLAIN,
					"", status, WalletTxView.Tone.WARN, null);
		}
	}

	private WalletTxList() {
	}

	static int pendingCount(List<Item> items) {
		int n = 0;
		for (Item i : items) {
			if (i.pending) n++;
		}
		return n;
	}

	static int render(Context ctx, LinearLayout box, List<Item> items) {
		box.removeAllViews();
		List<Item> pending = new ArrayList<>();
		List<Item> settled = new ArrayList<>();
		for (Item i : items) (i.pending ? pending : settled).add(i);
		LayoutInflater inf = LayoutInflater.from(ctx);
		if (!pending.isEmpty()) {
			heading(inf, box, ctx.getString(R.string.wtx_pending_heading,
					pending.size()), TAG_PENDING_HEADING);
			for (Item i : pending) box.addView(row(ctx, inf, box, i));
		}
		if (!settled.isEmpty()) {
			heading(inf, box, ctx.getString(R.string.wtx_history_heading),
					TAG_HISTORY_HEADING);
			for (Item i : settled) box.addView(row(ctx, inf, box, i));
		}
		return items.size();
	}

	private static void heading(LayoutInflater inf, LinearLayout box,
			String text, String tag) {
		TextView h = (TextView) inf.inflate(R.layout.wtx_list_heading, box,
				false);
		h.setText(text);
		h.setTag(tag);
		box.addView(h);
	}

	private static View row(Context ctx, LayoutInflater inf, LinearLayout box,
			Item i) {
		View row = inf.inflate(R.layout.wtx_item_tx, box, false);
		row.setTag(i.pending ? TAG_PENDING_ROW : TAG_HISTORY_ROW);
		ImageView icon = row.findViewById(R.id.wtx_item_icon);
		icon.setImageResource(i.icon);
		icon.setImageTintList(ColorStateList.valueOf(WalletTxRows.colourOf(
				ctx, WalletTxRows.colour(i.iconTone, true))));
		TextView title = row.findViewById(R.id.wtx_item_amount);
		title.setText(i.title);
		title.setTextColor(WalletTxRows.colourOf(ctx,
				WalletTxRows.colour(i.titleTone, true)));
		TextView id = row.findViewById(R.id.wtx_item_id);
		id.setText(i.id);
		id.setVisibility(i.id.isEmpty() ? View.GONE : View.VISIBLE);
		TextView status = row.findViewById(R.id.wtx_item_status);
		status.setText(i.status);
		int statusColour = WalletTxRows.colourOf(ctx,
				WalletTxRows.colour(i.statusTone, false));
		status.setTextColor(statusColour);
		ImageView clock = row.findViewById(R.id.wtx_item_clock);
		clock.setVisibility(i.pending ? View.VISIBLE : View.GONE);
		clock.setImageTintList(ColorStateList.valueOf(statusColour));
		row.setContentDescription(i.title + ", " + i.status);
		Runnable open = i.open;
		if (open != null) {
			row.setOnClickListener(x -> open.run());
		} else {
			row.setBackground(null);
		}
		return row;
	}
}
