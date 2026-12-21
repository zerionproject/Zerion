package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.AttrRes;
import androidx.annotation.LayoutRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import com.professor.zerion.android.util.SecureClipboard;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorStatus;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthSwapHistory {

	enum Status {
		WAITING,
		IN_PROGRESS,
		COMPLETED,
		REFUNDED,
		FAILED,
		UNCLEAR
	}

	interface Host {
		void refresh();

		void track(Dialog dialog);
	}

	static final class Row {

		final String id;
		final SwapAsset from;
		final SwapAsset to;
		final String paid;
		@Nullable
		final String received;
		final boolean paidOut;
		final Status status;
		@StringRes
		final int label;
		final long at;

		Row(String id, SwapAsset from, SwapAsset to, String paid,
				@Nullable String received, boolean paidOut, Status status,
				@StringRes int label, long at) {
			this.id = id;
			this.from = from;
			this.to = to;
			this.paid = paid;
			this.received = received;
			this.paidOut = paidOut;
			this.status = status;
			this.label = label;
			this.at = at;
		}

		@StringRes
		int receivedLabel() {
			if (received == null) return R.string.eth_sw9_wanted;
			return paidOut ? R.string.eth_sw9_paid_out
					: R.string.eth_sw9_receive_about;
		}
	}

	static final class Asked {

		private long request = EthSwapScreens.NO_REQUEST;

		void ask(long next) {
			request = next;
		}

		void drop() {
			request = EthSwapScreens.NO_REQUEST;
		}

		boolean waiting() {
			return request != EthSwapScreens.NO_REQUEST;
		}

		boolean takes(@Nullable EthSwapViewModel.Records answer,
				@Nullable String walletId, boolean bitcoin, boolean open) {
			if (answer == null || !open
					|| request == EthSwapScreens.NO_REQUEST
					|| answer.request != request || answer.bitcoin != bitcoin
					|| !answer.walletId.equals(walletId)) {
				return false;
			}
			request = EthSwapScreens.NO_REQUEST;
			return true;
		}
	}

	static final float DIMMED = 0.5f;

	private EthSwapHistory() {
	}

	@StringRes
	static int unreadText(@StringRes int error, boolean bitcoin) {
		if (error == 0) return R.string.eth_error_generic;
		return bitcoin && error == R.string.eth_error_session
				? R.string.eth_sw9_history_needs_ethereum : error;
	}

	@StringRes
	static int outIdLabel(SwapJournal.Record r) {
		return r.stage == SwapJournal.Stage.REFUNDED
				? R.string.wallet_tx_id_label : R.string.eth_sw9_payout_id;
	}

	static Status status(SwapJournal.Stage stage) {
		switch (stage) {
			case PREPARED:
			case SENT:
				return Status.WAITING;
			case NOT_SENT:
				return Status.FAILED;
			case OBSERVED:
			case SWAPPING:
			case OUTBOUND:
				return Status.IN_PROGRESS;
			case COMPLETED:
				return Status.COMPLETED;
			case REFUNDED:
				return Status.REFUNDED;
			default:
				return Status.UNCLEAR;
		}
	}

	@StringRes
	static int label(Status status) {
		switch (status) {
			case WAITING:
				return R.string.eth_sw9_status_waiting;
			case IN_PROGRESS:
				return R.string.eth_sw9_status_progress;
			case COMPLETED:
				return R.string.eth_swap_stage_completed;
			case REFUNDED:
				return R.string.eth_swap_stage_refunded;
			case FAILED:
				return R.string.eth_sw9_status_failed;
			default:
				return R.string.eth_sw9_status_unclear;
		}
	}

	@AttrRes
	static int colour(Status status) {
		switch (status) {
			case COMPLETED:
				return R.attr.zerionColorAccentText;
			case FAILED:
			case UNCLEAR:
				return R.attr.zerionColorDangerText;
			default:
				return R.attr.zerionColorOnSurface;
		}
	}

	@StringRes
	static int label(SwapJournal.Record r) {
		return r.outside() && r.stage == SwapJournal.Stage.COMPLETED
				? R.string.eth_swap_stage_paid_out : label(status(r.stage));
	}

	@Nullable
	static String paidWithRefund(SwapJournal.Record r) {
		BigInteger paid = r.stage == SwapJournal.Stage.REFUNDED
				? r.paidOut : null;
		return paid == null ? null : EthSwapScreens.amount(r.to, paid);
	}

	static boolean expects(Status status) {
		return status != Status.FAILED && status != Status.REFUNDED;
	}

	static Row row(SwapJournal.Record r) {
		Status status = status(r.stage);
		BigInteger paidOut = status == Status.COMPLETED ? r.paidOut : null;
		String received = paidOut != null
				? EthSwapScreens.amount(r.to, paidOut)
				: expects(status) ? EthSwapScreens.ABOUT
				+ EthSwapScreens.amount(r.to, r.expectedOut) : null;
		return new Row(r.id, SwapAsset.of(r.from), r.to,
				EthSwapScreens.amount(r.from, r.amountNative), received,
				paidOut != null, status, label(r), r.createdAt);
	}

	static List<Row> rows(List<SwapJournal.Record> records) {
		List<Row> out = new ArrayList<>();
		for (SwapJournal.Record r : records) out.add(row(r));
		return out;
	}

	private static String date(Context ctx, long at) {
		return DateUtils.formatDateTime(ctx, at, DateUtils.FORMAT_SHOW_DATE
				| DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_SHOW_YEAR);
	}

	private static void chip(TextView chip, Row row) {
		chip.setText(row.label);
		chip.setTextColor(MaterialColors.getColor(chip, colour(row.status)));
	}

	static final class Screen {

		final VaultSecureScreen screen;
		final Dialog dialog;
		private final Context ctx;
		private final Host host;
		private final LinearLayout rows;
		private final View empty;
		private final View refresh;
		private final EthInline inline;
		private boolean checking;
		@Nullable
		private Detail detail;

		private Screen(Context ctx, VaultSecureScreen screen, Host host) {
			this.ctx = ctx;
			this.screen = screen;
			this.dialog = screen.dialog;
			this.host = host;
			rows = screen.root.findViewById(R.id.eth_sw9_history_rows);
			empty = screen.root.findViewById(R.id.eth_sw9_history_empty);
			inline = EthInline.in(screen.root);
			screen.root.findViewById(R.id.eth_sw9_history_back)
					.setOnClickListener(v -> dialog.dismiss());
			refresh = screen.root.findViewById(R.id.eth_sw9_history_refresh);
			refresh.setOnClickListener(v -> host.refresh());
		}

		boolean checkingNow() {
			return checking;
		}

		CharSequence failure() {
			return inline.failed() ? inline.message() : "";
		}

		void checking() {
			checking = true;
			refresh.setEnabled(false);
			refresh.setAlpha(DIMMED);
			inline.working(ctx.getString(
					R.string.eth_ux10_swap_status_checking));
			Detail d = detail;
			if (d != null) d.checking(true);
		}

		private void checked() {
			checking = false;
			refresh.setEnabled(true);
			refresh.setAlpha(1f);
			Detail d = detail;
			if (d != null) d.checking(false);
		}

		void failed(@StringRes int message) {
			checked();
			inline.failed(ctx.getString(message),
					EthErrorText.offersRetry(message) ? host::refresh : null,
					null, null);
			Detail d = detail;
			if (d != null && d.screen.dialog.isShowing()) {
				Toast.makeText(ctx, message, Toast.LENGTH_LONG).show();
			}
		}

		void show(List<SwapJournal.Record> records) {
			checked();
			inline.hide();
			rows.removeAllViews();
			empty.setVisibility(records.isEmpty() ? View.VISIBLE : View.GONE);
			Context themed = dialog.getContext();
			boolean rtl = ctx.getResources().getConfiguration()
					.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
			Detail open = detail;
			boolean found = false;
			for (SwapJournal.Record r : records) {
				Row row = row(r);
				View v = LayoutInflater.from(themed).inflate(
						R.layout.eth_sw9_history_row, rows, false);
				((EthSwapPairRow) v.findViewById(R.id.eth_sw9_row_assets))
						.even(true);
				EthSwapNames.show(v.findViewById(R.id.eth_sw9_row_from),
						row.from);
				EthSwapNames.show(v.findViewById(R.id.eth_sw9_row_to), row.to);
				((TextView) v.findViewById(R.id.eth_sw9_row_paid))
						.setText(row.paid);
				TextView received = v.findViewById(R.id.eth_sw9_row_received);
				received.setText(row.received == null ? "" : row.received);
				received.setVisibility(row.received == null ? View.GONE
						: View.VISIBLE);
				if (rtl) {
					((ImageView) v.findViewById(R.id.eth_sw9_row_arrow))
							.setRotation(90f);
				}
				chip(v.findViewById(R.id.eth_sw9_row_status), row);
				((TextView) v.findViewById(R.id.eth_sw9_row_date))
						.setText(date(ctx, row.at));
				v.setContentDescription(ctx.getString(R.string.eth_sw9_swap_item,
						row.paid, EthSwapNames.spoken(ctx, row.to),
						ctx.getString(row.label)));
				v.setOnClickListener(x -> open(r));
				rows.addView(v);
				if (open != null && open.id.equals(r.id)) {
					open.show(r);
					found = true;
				}
			}
			if (open != null && !found) open.screen.dialog.dismiss();
		}

		private void open(SwapJournal.Record r) {
			Detail before = detail;
			if (before != null && before.screen.dialog.isShowing()) return;
			Detail made = new Detail(ctx, r.id, host);
			detail = made;
			made.show(r);
			made.checking(checking);
			made.screen.dialog.setOnDismissListener(d -> {
				if (detail == made) detail = null;
			});
			host.track(made.screen.dialog);
			made.screen.dialog.show();
		}

		void close() {
			Detail d = detail;
			detail = null;
			if (d != null && d.screen.dialog.isShowing()) {
				d.screen.dialog.dismiss();
			}
			if (dialog.isShowing()) dialog.dismiss();
		}
	}

	static Screen open(Context ctx, List<SwapJournal.Record> records,
			Host host) {
		Screen made = new Screen(ctx, VaultSecureScreen.open(ctx,
				R.layout.eth_sw9_history), host);
		made.show(records);
		return made;
	}

	static final class Detail {

		final VaultSecureScreen screen;
		final String id;
		private final Context ctx;
		private final Host host;
		private final View content;
		@Nullable
		private EthInline.Button progress;

		private Detail(Context ctx, String id, Host host) {
			this.ctx = ctx;
			this.id = id;
			this.host = host;
			screen = VaultSecureScreen.open(ctx, R.layout.vt_screen_send_frame);
			ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
			content = LayoutInflater.from(screen.dialog.getContext()).inflate(
					R.layout.wtx_detail, frame, false);
			frame.addView(content);
			((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
					R.string.eth_swap_title);
			screen.root.findViewById(R.id.xr_frame_pill)
					.setVisibility(View.GONE);
			((ImageView) content.findViewById(R.id.wtx_badge)).setImageResource(
					R.drawable.amt_ic_switch);
			content.findViewById(R.id.wtx_more_card).setVisibility(View.GONE);
			MaterialButton done = screen.root.findViewById(R.id.vt_frame_primary);
			done.setText(R.string.wallet_xmr_send_done);
			done.setOnClickListener(v -> screen.dialog.dismiss());
			screen.root.findViewById(R.id.vt_frame_secondary)
					.setVisibility(View.GONE);
			screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(
					v -> screen.dialog.dismiss());
		}

		void show(SwapJournal.Record r) {
			Row row = row(r);
			Context themed = screen.dialog.getContext();
			((TextView) content.findViewById(R.id.wtx_headline))
					.setText(row.paid);
			chip(content.findViewById(R.id.wtx_pill), row);
			LinearLayout rows = content.findViewById(R.id.wtx_details_rows);
			rows.removeAllViews();
			asset(themed, rows, R.string.eth_sw9_paid, row.from, row.paid);
			String part = paidWithRefund(r);
			asset(themed, rows, part == null ? row.receivedLabel()
					: R.string.eth_sw9_paid_out, row.to,
					part == null ? row.received : part);
			value(themed, rows, R.string.eth_sw9_stage,
					ctx.getString(EthSwapScreens.stageLabel(r)));
			value(themed, rows, R.string.wallet_xmr_tx_date, date(ctx, row.at));
			copy(themed, rows, R.layout.wtx_row_address, r.outside()
					? R.string.eth_swap_review_to_outside
					: R.string.eth_sw9_recipient, r.destination,
					R.string.wtx_copy_address, R.string.wallet_address_copied);
			for (String hash : r.depositHashes) {
				copy(themed, rows, R.layout.wtx_row_copy,
						R.string.eth_sw9_deposit_id, hash,
						R.string.xr_sent_copy_txid,
						R.string.wallet_tx_id_copied);
			}
			String payout = ThorStatus.shown(r.outHash);
			if (payout != null) {
				copy(themed, rows, R.layout.wtx_row_copy, outIdLabel(r),
						payout, R.string.xr_sent_copy_txid,
						R.string.wallet_tx_id_copied);
			}
			LinearLayout actions = content.findViewById(R.id.wtx_actions);
			actions.removeAllViews();
			progress = null;
			if (r.stage.open) {
				MaterialButton check = (MaterialButton) LayoutInflater
						.from(themed).inflate(R.layout.wtx_action_button,
								actions, false);
				check.setText(R.string.eth_swap_refresh);
				check.setOnClickListener(v -> host.refresh());
				actions.addView(check);
				progress = new EthInline.Button(check);
			}
		}

		void checking(boolean on) {
			EthInline.Button p = progress;
			if (p == null) return;
			if (on) {
				p.start(ctx.getString(R.string.eth_ux10_swap_status_checking),
						null, true);
			} else {
				p.stop();
			}
		}

		private static void asset(Context themed, LinearLayout rows,
				@StringRes int label, SwapAsset asset, @Nullable String amount) {
			View v = LayoutInflater.from(themed).inflate(
					R.layout.eth_sw9_detail_asset, rows, false);
			((TextView) v.findViewById(R.id.eth_sw9_detail_label))
					.setText(label);
			EthSwapNames.show(v.findViewById(R.id.eth_sw9_detail_asset), asset);
			TextView text = v.findViewById(R.id.eth_sw9_detail_amount);
			text.setText(amount == null ? "" : amount);
			text.setVisibility(amount == null ? View.GONE : View.VISIBLE);
			rows.addView(v);
		}

		private static void value(Context themed, LinearLayout rows,
				@StringRes int label, String value) {
			View v = LayoutInflater.from(themed).inflate(R.layout.wtx_row_value,
					rows, false);
			((TextView) v.findViewById(R.id.wtx_row_label)).setText(label);
			((TextView) v.findViewById(R.id.wtx_row_value)).setText(value);
			rows.addView(v);
		}

		private void copy(Context themed, LinearLayout rows,
				@LayoutRes int layout, @StringRes int label, String value,
				@StringRes int describe, @StringRes int copied) {
			View v = LayoutInflater.from(themed).inflate(layout, rows, false);
			((TextView) v.findViewById(R.id.wtx_row_label)).setText(label);
			TextView shown = v.findViewById(R.id.wtx_row_value);
			shown.setText(value);
			shown.setContentDescription(value);
			View button = v.findViewById(R.id.wtx_row_copy);
			button.setContentDescription(ctx.getString(describe));
			button.setOnClickListener(x -> {
				SecureClipboard.copy(ctx, "swap", value);
				Toast.makeText(ctx, copied, Toast.LENGTH_SHORT).show();
			});
			rows.addView(v);
		}
	}
}
