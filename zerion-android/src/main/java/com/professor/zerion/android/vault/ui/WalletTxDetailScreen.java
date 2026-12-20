package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.StringRes;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
final class WalletTxDetailScreen {

	interface Host {

		boolean live();

		void act(WalletTxView.Action action, WalletTxView tx);
	}

	final Dialog dialog;
	private final Context ctx;
	private final Host host;
	private final View content;
	private final WalletTxRows details;
	private final WalletTxRows more;
	private final LinearLayout actions;
	@Nullable
	private WalletTxView shown;
	@Nullable
	private Runnable closed;

	private WalletTxDetailScreen(Context ctx, VaultSendFrame frame,
			View content, Host host) {
		this.ctx = ctx;
		this.host = host;
		this.content = content;
		dialog = frame.dialog;
		details = new WalletTxRows(ctx,
				content.findViewById(R.id.wtx_details_rows), host::live,
				this::close);
		more = new WalletTxRows(ctx, content.findViewById(R.id.wtx_more_rows),
				host::live, this::close);
		actions = content.findViewById(R.id.wtx_actions);
	}

	static WalletTxDetailScreen open(Context ctx, WalletTxView tx, Host host) {
		View content = LayoutInflater.from(ctx).inflate(R.layout.wtx_detail,
				null, false);
		VaultSendFrame frame = VaultSendFrame.open(ctx,
				R.string.wallet_tx_detail_title, content);
		frame.pill.setText(coinName(tx.coin));
		frame.primary.setText(R.string.vault_button_close);
		frame.secondary.setVisibility(View.GONE);
		WalletTxDetailScreen screen = new WalletTxDetailScreen(ctx, frame,
				content, host);
		frame.primary.setOnClickListener(x -> screen.close());
		frame.back.setOnClickListener(x -> screen.close());
		frame.dialog.setCancelable(true);
		frame.dialog.setOnDismissListener(d -> screen.forget());
		screen.bind(tx);
		return screen;
	}

	@StringRes
	static int coinName(WalletCoin coin) {
		switch (coin) {
			case XMR:
				return R.string.wallet_asset_monero;
			case ETH:
				return R.string.eth_asset_name;
			default:
				return R.string.wallet_asset_bitcoin;
		}
	}

	@StringRes
	static int actionLabel(WalletTxView.Action action) {
		switch (action) {
			case VIEW_ON_MEMPOOL:
				return R.string.wallet_tx_mempool;
			case STOP_WAITING:
				return R.string.uw8_stop_waiting;
			case SPEED_UP:
				return R.string.eth_tx_speed_up;
			default:
				return R.string.eth_tx_cancel;
		}
	}

	@Nullable
	String key() {
		WalletTxView tx = shown;
		return tx == null ? null : tx.key;
	}

	boolean isShowing() {
		return dialog.isShowing();
	}

	void whenClosed(Runnable then) {
		closed = then;
	}

	void update(WalletTxView tx) {
		if (!host.live()) {
			close();
			return;
		}
		if (shown == null || !dialog.isShowing()) return;
		if (tx.sameAs(shown)) {
			shown = tx;
			return;
		}
		bind(tx);
	}

	void close() {
		if (dialog.isShowing()) dialog.dismiss();
		forget();
	}

	private void forget() {
		shown = null;
		details.forget();
		more.forget();
		actions.removeAllViews();
		((TextView) content.findViewById(R.id.wtx_headline)).setText("");
		((TextView) content.findViewById(R.id.wtx_pill)).setText("");
		Runnable then = closed;
		closed = null;
		if (then != null) then.run();
	}

	private void bind(WalletTxView tx) {
		shown = tx;
		ImageView badge = content.findViewById(R.id.wtx_badge);
		badge.setImageResource(tx.received ? R.drawable.ic_call_received
				: R.drawable.ic_call_made);
		badge.setImageTintList(ColorStateList.valueOf(WalletTxRows.colourOf(
				ctx, tx.received ? R.attr.zerionColorSuccess
						: R.attr.zerionColorOnSurface)));
		TextView headline = content.findViewById(R.id.wtx_headline);
		headline.setText(tx.headline);
		headline.setContentDescription(tx.spoken);
		TextView pill = content.findViewById(R.id.wtx_pill);
		pill.setText(tx.pill);
		details.tint(pill, tx.pillTone, false);

		details.clear();
		details.value(WalletTxRows.ROW_DATE, R.string.wallet_xmr_tx_date,
				tx.date);
		details.value(WalletTxRows.ROW_AMOUNT, R.string.wallet_tx_amount_label,
				tx.amount);
		details.value(WalletTxRows.ROW_FEE, R.string.wallet_send_fee_label,
				tx.fee);
		details.txids(tx.txids, tx.txidNote);

		more.clear();
		more.tint(more.value(WalletTxRows.ROW_STATUS,
				R.string.wallet_tx_status_label, tx.status), tx.statusTone,
				true);
		if (tx.confirmations != null) {
			more.value(WalletTxRows.ROW_CONFIRMATIONS,
					R.string.wallet_xmr_tx_confirmations, tx.confirmations);
		}
		if (tx.block != null) {
			more.value(WalletTxRows.ROW_BLOCK, R.string.wallet_tx_block_label,
					tx.block);
		}
		for (WalletTxView.Address a : tx.addresses) {
			more.address(tx.party, a);
		}
		if (tx.total != null) {
			more.value(WalletTxRows.ROW_TOTAL, R.string.wallet_send_total,
					tx.total);
		}
		for (String note : tx.notes) more.note(note);

		actions.removeAllViews();
		LayoutInflater inf = LayoutInflater.from(ctx);
		for (WalletTxView.Action a : tx.actions) {
			MaterialButton button = (MaterialButton) inf.inflate(
					R.layout.wtx_action_button, actions, false);
			button.setText(actionLabel(a));
			button.setTag(a);
			button.setOnClickListener(x -> {
				WalletTxView now = shown;
				boolean live = host.live();
				close();
				if (live && now != null) host.act(a, now);
			});
			actions.addView(button);
		}
	}
}
