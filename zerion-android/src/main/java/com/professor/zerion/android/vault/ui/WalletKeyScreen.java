package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.util.SecureClipboard;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class WalletKeyScreen {

	static final long CLIPBOARD_TTL_MS = 30_000L;
	static final int MASK_LENGTH = 24;

	private static final class Row {

		final WalletKeys.Value value;
		final TextView text;
		final Button show;
		boolean shown;

		Row(WalletKeys.Value value, TextView text, Button show) {
			this.value = value;
			this.text = text;
			this.show = show;
		}
	}

	final Dialog dialog;
	private final Context appContext;
	private final WalletKeys keys;
	private final BooleanSupplier sectionOpen;
	private final List<Row> rows = new ArrayList<>();
	private final List<TextView> plain = new ArrayList<>();
	@Nullable
	private Dialog copyAsk;
	private boolean closed;

	private WalletKeyScreen(VaultSecureScreen screen, LifecycleOwner owner,
			String walletName, WalletKeys keys, BooleanSupplier sectionOpen,
			Runnable onClosed) {
		this.dialog = screen.dialog;
		this.appContext = screen.root.getContext().getApplicationContext();
		this.keys = keys;
		this.sectionOpen = sectionOpen;
		Context ctx = screen.root.getContext();
		boolean several = keys.coin == WalletCoin.XMR;
		((TextView) screen.find(R.id.key13_pill))
				.setText(WalletSecretText.coin(ctx, keys.coin));
		((TextView) screen.find(R.id.key13_title)).setText(several
				? R.string.key13_title_keys : R.string.key13_title_key);
		TextView name = screen.find(R.id.key13_wallet_name);
		name.setText(walletName);
		name.setVisibility(walletName.isEmpty() ? View.GONE : View.VISIBLE);
		((TextView) screen.find(R.id.key13_warning)).setText(several
				? R.string.key13_warning_keys : R.string.key13_warning);
		if (keys.coin == WalletCoin.BTC) {
			TextView note = screen.find(R.id.key13_note);
			note.setText(R.string.key13_btc_note);
			note.setVisibility(View.VISIBLE);
		}
		LinearLayout box = screen.find(R.id.key13_values);
		LayoutInflater inflater = LayoutInflater.from(ctx);
		for (WalletKeys.Value v : keys.values()) addRow(inflater, box, v);
		screen.find(R.id.key13_back).setOnClickListener(x -> dialog.dismiss());
		screen.find(R.id.key13_done).setOnClickListener(x -> dialog.dismiss());
		LifecycleEventObserver watcher = (source, event) -> {
			if (event == Lifecycle.Event.ON_STOP) hideAll();
			if (event == Lifecycle.Event.ON_DESTROY) dialog.dismiss();
		};
		owner.getLifecycle().addObserver(watcher);
		ViewTreeObserver.OnWindowFocusChangeListener focus = hasFocus -> {
			if (!hasFocus) hideAll();
		};
		screen.root.getViewTreeObserver()
				.addOnWindowFocusChangeListener(focus);
		Runnable cleanup = () -> {
			if (closed) return;
			closed = true;
			owner.getLifecycle().removeObserver(watcher);
			ViewTreeObserver observer = screen.root.getViewTreeObserver();
			if (observer.isAlive()) {
				observer.removeOnWindowFocusChangeListener(focus);
			}
			Dialog ask = copyAsk;
			copyAsk = null;
			if (ask != null && ask.isShowing()) ask.dismiss();
			hideAll();
			for (TextView t : plain) t.setText("");
			keys.wipe();
			onClosed.run();
		};
		dialog.setOnDismissListener(d -> cleanup.run());
		screen.root.addOnAttachStateChangeListener(
				new View.OnAttachStateChangeListener() {
					@Override
					public void onViewAttachedToWindow(View v) {
					}

					@Override
					public void onViewDetachedFromWindow(View v) {
						cleanup.run();
					}
				});
	}

	static WalletKeyScreen open(Context ctx, LifecycleOwner owner,
			String walletName, WalletKeys keys, BooleanSupplier sectionOpen,
			Runnable onClosed) {
		return new WalletKeyScreen(VaultSecureScreen.open(ctx,
				R.layout.key13_screen), owner, walletName, keys, sectionOpen,
				onClosed);
	}

	static WalletKeyScreen openOver(Fragment host, String walletName,
			WalletKeys keys, BooleanSupplier sectionOpen, Runnable onClosed) {
		if (!VaultScreenProtection.isWalletScreen(host)) {
			keys.wipe();
			onClosed.run();
			throw new IllegalStateException("host");
		}
		return open(host.requireContext(), host.getViewLifecycleOwner(),
				walletName, keys, sectionOpen, onClosed);
	}

	static Dialog unavailable(Context ctx, WalletCoin coin) {
		return new SecureAlertDialogBuilder(ctx)
				.setTitle(coin == WalletCoin.XMR ? R.string.key13_title_keys
						: R.string.key13_title_key)
				.setMessage(R.string.key13_unavailable)
				.setPositiveButton(android.R.string.ok, null)
				.create();
	}

	@StringRes
	static int rowTitle(WalletCoin coin) {
		return coin == WalletCoin.XMR ? R.string.key13_row_keys
				: R.string.key13_row_key;
	}

	@StringRes
	static int label(WalletKeys.Kind kind) {
		switch (kind) {
			case ETH_PRIVATE_KEY:
				return R.string.key13_label_eth_key;
			case ETH_ADDRESS:
				return R.string.key13_label_eth_address;
			case BTC_ACCOUNT_KEY:
				return R.string.key13_label_btc_key;
			case BTC_PATH:
				return R.string.key13_label_btc_path;
			case BTC_FIRST_ADDRESS:
				return R.string.key13_label_btc_address;
			case XMR_SPEND_KEY:
				return R.string.key13_label_xmr_spend;
			case XMR_VIEW_KEY:
				return R.string.key13_label_xmr_view;
			default:
				return R.string.key13_label_xmr_address;
		}
	}

	private void addRow(LayoutInflater inflater, LinearLayout box,
			WalletKeys.Value v) {
		View item = inflater.inflate(R.layout.key13_item_value, box, false);
		((TextView) item.findViewById(R.id.key13_value_label))
				.setText(label(v.kind));
		TextView text = item.findViewById(R.id.key13_value_text);
		if (v.kind == WalletKeys.Kind.BTC_PATH) {
			TextView caption = item.findViewById(R.id.key13_value_caption);
			caption.setText(R.string.key13_btc_script);
			caption.setVisibility(View.VISIBLE);
		}
		if (v.kind.secret) {
			IncognitoInputHelper.markSensitive(text);
			item.findViewById(R.id.key13_value_actions)
					.setVisibility(View.VISIBLE);
			Button show = VaultSecureScreen.guarded(
					item.findViewById(R.id.key13_value_show));
			Button copy = VaultSecureScreen.guarded(
					item.findViewById(R.id.key13_value_copy));
			Row row = new Row(v, text, show);
			rows.add(row);
			hide(row);
			show.setOnClickListener(x -> toggle(row));
			copy.setOnClickListener(x -> askCopy(row));
		} else {
			text.setText(v.text, 0, v.text.length);
			plain.add(text);
		}
		box.addView(item);
	}

	private boolean usable() {
		if (closed || keys.wiped() || !sectionOpen.getAsBoolean()) {
			dialog.dismiss();
			return false;
		}
		return true;
	}

	private void toggle(Row row) {
		if (row.shown) {
			hide(row);
			return;
		}
		if (!usable()) return;
		row.shown = true;
		row.text.setText(row.value.text, 0, row.value.text.length);
		row.text.setContentDescription(null);
		row.show.setText(R.string.key13_hide);
	}

	private void hide(Row row) {
		row.shown = false;
		row.text.setText(IncognitoInputHelper.mask(MASK_LENGTH));
		row.text.setContentDescription(
				row.text.getContext().getString(R.string.key13_hidden));
		row.show.setText(R.string.key13_show);
	}

	void hideAll() {
		for (Row row : rows) hide(row);
	}

	private void askCopy(Row row) {
		if (!usable()) return;
		Dialog before = copyAsk;
		if (before != null && before.isShowing()) before.dismiss();
		copyAsk = new SecureAlertDialogBuilder(dialog.getContext())
				.protectSecrets()
				.setTitle(R.string.key13_copy_title)
				.setMessage(R.string.key13_copy_warning)
				.setPositiveButton(R.string.wallet_xmr_phrase_copy_confirm,
						(d, which) -> copy(row))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void copy(Row row) {
		if (!dialog.isShowing() || !usable()) return;
		SecureClipboard.copySensitive(appContext, "",
				new String(row.value.text), CLIPBOARD_TTL_MS);
		Toast.makeText(appContext, R.string.key13_copied_brief, Toast.LENGTH_LONG)
				.show();
	}
}
