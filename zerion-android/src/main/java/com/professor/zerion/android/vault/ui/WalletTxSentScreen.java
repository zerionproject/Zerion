package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.AttrRes;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
final class WalletTxSentScreen {

	enum Kind {
		SENT,
		MAYBE_SENT,
		PARTLY_SENT,
		NOT_SENT
	}

	interface Host {

		boolean live();

		void done();

		void secondary();
	}

	static final class Model {

		final WalletCoin coin;
		final Kind kind;
		final String headline;
		final String next;
		@Nullable
		String amountLine;
		final List<String> notes = new ArrayList<>();
		boolean details;
		String date = "";
		String amount = "";
		@Nullable
		String about;
		String fee = "";
		final List<String> txids = new ArrayList<>();
		String txidNote = "";
		@Nullable
		WalletTxView.Address to;
		@Nullable
		String total;
		@Nullable
		String secondary;

		Model(WalletCoin coin, Kind kind, String headline, String next) {
			this.coin = coin;
			this.kind = kind;
			this.headline = headline;
			this.next = next;
		}

		Model details(String date, String amount, String fee,
				List<String> txids, String txidNote) {
			this.details = true;
			this.date = date;
			this.amount = amount;
			this.fee = fee;
			this.txids.clear();
			this.txids.addAll(txids);
			this.txidNote = txidNote;
			return this;
		}
	}

	final Dialog dialog;
	private final View content;
	private final WalletTxRows rows;
	private boolean finished;

	private WalletTxSentScreen(Context ctx, VaultSendFrame frame, View content,
			Host host) {
		this.content = content;
		dialog = frame.dialog;
		rows = new WalletTxRows(ctx, content.findViewById(R.id.wtx_sent_rows),
				host::live, this::close);
	}

	static WalletTxSentScreen open(Context ctx, Model m, Host host) {
		View content = LayoutInflater.from(ctx).inflate(R.layout.wtx_sent,
				null, false);
		VaultSendFrame frame = VaultSendFrame.open(ctx, 0, content);
		frame.pill.setText(WalletTxDetailScreen.coinName(m.coin));
		frame.primary.setText(R.string.wallet_xmr_send_done);
		frame.secondary.setVisibility(View.GONE);
		WalletTxSentScreen screen = new WalletTxSentScreen(ctx, frame, content,
				host);
		frame.primary.setOnClickListener(x -> screen.finish(host::done));
		frame.back.setOnClickListener(x -> screen.finish(host::done));
		frame.dialog.setCancelable(true);
		frame.dialog.setOnCancelListener(d -> screen.finish(host::done));
		frame.dialog.setOnDismissListener(d -> screen.forget());
		screen.bind(ctx, m, host);
		return screen;
	}

	static int badgeIcon(Kind kind) {
		switch (kind) {
			case SENT:
				return R.drawable.ic_call_made;
			case NOT_SENT:
				return R.drawable.ic_close;
			default:
				return R.drawable.ic_warning;
		}
	}

	@AttrRes
	static int badgeColour(Kind kind) {
		switch (kind) {
			case SENT:
				return R.attr.zerionColorSuccess;
			case NOT_SENT:
				return R.attr.zerionColorDangerText;
			default:
				return R.attr.zerionColorWarning;
		}
	}

	boolean isShowing() {
		return dialog.isShowing();
	}

	void close() {
		finished = true;
		if (dialog.isShowing()) dialog.dismiss();
	}

	private void finish(Runnable then) {
		if (finished) return;
		close();
		then.run();
	}

	private void forget() {
		rows.forget();
		((LinearLayout) content.findViewById(R.id.wtx_sent_notes))
				.removeAllViews();
		((TextView) content.findViewById(R.id.wtx_sent_headline)).setText("");
		((TextView) content.findViewById(R.id.wtx_sent_amount)).setText("");
		((TextView) content.findViewById(R.id.wtx_sent_next)).setText("");
	}

	private void bind(Context ctx, Model m, Host host) {
		ImageView badge = content.findViewById(R.id.wtx_sent_badge);
		badge.setImageResource(badgeIcon(m.kind));
		badge.setBackgroundTintList(ColorStateList.valueOf(
				WalletTxRows.colourOf(ctx, badgeColour(m.kind))));
		badge.setImageTintList(ColorStateList.valueOf(
				WalletTxRows.colourOf(ctx, R.attr.zerionColorSurface)));
		((TextView) content.findViewById(R.id.wtx_sent_headline))
				.setText(m.headline);
		TextView amountLine = content.findViewById(R.id.wtx_sent_amount);
		if (m.amountLine != null && !m.amountLine.isEmpty()) {
			amountLine.setText(m.amountLine);
			amountLine.setVisibility(View.VISIBLE);
		}
		((TextView) content.findViewById(R.id.wtx_sent_next)).setText(m.next);
		WalletTxRows notes = new WalletTxRows(ctx,
				content.findViewById(R.id.wtx_sent_notes), host::live,
				this::close);
		for (String note : m.notes) notes.note(note);
		View card = content.findViewById(R.id.wtx_sent_card);
		if (m.details) {
			rows.value(WalletTxRows.ROW_DATE, R.string.wallet_xmr_tx_date,
					m.date);
			rows.value(WalletTxRows.ROW_AMOUNT,
					R.string.wallet_tx_amount_label, m.amount);
			if (m.about != null && !m.about.isEmpty()) rows.about(m.about);
			rows.value(WalletTxRows.ROW_FEE, R.string.wallet_send_fee_label,
					m.fee);
			rows.txids(m.txids, m.txidNote);
			if (m.to != null) rows.address(WalletTxView.Party.TO, m.to);
			if (m.total != null) {
				rows.value(WalletTxRows.ROW_TOTAL, R.string.wallet_send_total,
						m.total);
			}
		} else {
			card.setVisibility(View.GONE);
		}
		MaterialButton secondary = content.findViewById(
				R.id.wtx_sent_secondary);
		if (m.secondary != null) {
			secondary.setText(m.secondary);
			secondary.setVisibility(View.VISIBLE);
			secondary.setOnClickListener(x -> finish(host::secondary));
		}
	}
}
