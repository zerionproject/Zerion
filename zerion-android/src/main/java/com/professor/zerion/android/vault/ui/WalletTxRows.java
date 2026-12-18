package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.AttrRes;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;

import com.professor.zerion.R;
import com.professor.zerion.android.util.SecureClipboard;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.List;
import java.util.function.BooleanSupplier;

@NotNullByDefault
final class WalletTxRows {

	static final String ROW_DATE = "date";
	static final String ROW_AMOUNT = "amount";
	static final String ROW_FEE = "fee";
	static final String ROW_TXID = "txid";
	static final String ROW_STATUS = "status";
	static final String ROW_CONFIRMATIONS = "confirmations";
	static final String ROW_BLOCK = "block";
	static final String ROW_ADDRESS = "address";
	static final String ROW_TOTAL = "total";
	static final String ROW_NOTE = "note";

	private final Context ctx;
	private final LinearLayout box;
	private final BooleanSupplier live;
	private final Runnable gone;

	WalletTxRows(Context ctx, LinearLayout box, BooleanSupplier live,
			Runnable gone) {
		this.ctx = ctx;
		this.box = box;
		this.live = live;
		this.gone = gone;
	}

	@AttrRes
	static int colour(WalletTxView.Tone tone, boolean strong) {
		switch (tone) {
			case GOOD:
				return R.attr.zerionColorSuccess;
			case WARN:
				return R.attr.zerionColorWarning;
			case BAD:
				return R.attr.zerionColorDangerText;
			default:
				return strong ? R.attr.zerionColorOnSurface
						: R.attr.zerionColorOnSurfaceMuted;
		}
	}

	void clear() {
		box.removeAllViews();
	}

	TextView value(String key, @StringRes int label, String text) {
		View row = LayoutInflater.from(ctx).inflate(R.layout.wtx_row_value,
				box, false);
		row.setTag(key);
		((TextView) row.findViewById(R.id.wtx_row_label)).setText(label);
		TextView shown = row.findViewById(R.id.wtx_row_value);
		shown.setText(text);
		box.addView(row);
		return shown;
	}

	void copyable(String key, String label, String shown, String copied,
			String clipLabel, String describe, @StringRes int confirm) {
		View row = LayoutInflater.from(ctx).inflate(R.layout.wtx_row_copy,
				box, false);
		row.setTag(key);
		((TextView) row.findViewById(R.id.wtx_row_label)).setText(label);
		((TextView) row.findViewById(R.id.wtx_row_value)).setText(shown);
		View copy = row.findViewById(R.id.wtx_row_copy);
		copy.setContentDescription(describe);
		copy.setOnClickListener(x -> {
			if (!live.getAsBoolean()) {
				gone.run();
				return;
			}
			SecureClipboard.copy(ctx, clipLabel, copied);
			Toast.makeText(ctx, confirm, Toast.LENGTH_SHORT).show();
		});
		box.addView(row);
	}

	void txids(List<String> ids, String none) {
		if (ids.isEmpty()) {
			value(ROW_TXID, R.string.wallet_tx_id_label, none);
			return;
		}
		for (int i = 0; i < ids.size(); i++) {
			boolean one = ids.size() == 1;
			String label = one ? ctx.getString(R.string.wallet_tx_id_label)
					: ctx.getString(R.string.wtx_txid_n, i + 1, ids.size());
			String describe = one ? ctx.getString(R.string.xr_sent_copy_txid)
					: ctx.getString(R.string.wtx_copy_txid_n, i + 1,
					ids.size());
			copyable(ROW_TXID, label, ids.get(i), ids.get(i), "txid",
					describe, R.string.wallet_tx_id_copied);
		}
	}

	void address(WalletTxView.Party party, WalletTxView.Address a) {
		copyable(ROW_ADDRESS, ctx.getString(party == WalletTxView.Party.FROM
						? R.string.eth_tx_from : R.string.eth_tx_to),
				a.shown, a.copied, "address",
				ctx.getString(R.string.wtx_copy_address),
				R.string.wallet_address_copied);
	}

	void note(String text) {
		TextView t = (TextView) LayoutInflater.from(ctx).inflate(
				R.layout.wtx_row_note, box, false);
		t.setTag(ROW_NOTE);
		t.setText(text);
		box.addView(t);
	}

	void tint(TextView view, WalletTxView.Tone tone, boolean strong) {
		view.setTextColor(colourOf(ctx, colour(tone, strong)));
	}

	static int colourOf(Context ctx, @AttrRes int attr) {
		TypedValue tv = new TypedValue();
		ctx.getTheme().resolveAttribute(attr, tv, true);
		return tv.resourceId != 0
				? ContextCompat.getColor(ctx, tv.resourceId) : tv.data;
	}
}
