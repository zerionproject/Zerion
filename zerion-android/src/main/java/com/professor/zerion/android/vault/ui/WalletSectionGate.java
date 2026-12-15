package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.widget.Toast;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;

import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LifecycleOwner;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class WalletSectionGate {

	interface Listener {
		void granted(WalletCoin coin);
	}

	static final String SETUP = "setup";

	private final Fragment host;
	private final VaultViewModel viewModel;
	private final Listener listener;
	@Nullable
	private WalletCoin asking;
	@Nullable
	private WalletPasswordScreen screen;
	@Nullable
	private WalletPasswordScreen changeScreen;
	@Nullable
	private WalletCoin changing;
	@Nullable
	private Runnable relocked;

	WalletSectionGate(Fragment host, VaultViewModel viewModel,
			Listener listener) {
		this.host = host;
		this.viewModel = viewModel;
		this.listener = listener;
	}

	void observe(LifecycleOwner owner) {
		viewModel.getWalletAuthState().observe(owner, state -> {
			if (state == null) return;
			viewModel.clearWalletAuthState();
			if (asking == WalletCoin.BTC) ask(WalletCoin.BTC, state);
		});
		viewModel.getMoneroAuthState().observe(owner, state -> {
			if (state == null) return;
			viewModel.clearMoneroAuthState();
			if (asking == WalletCoin.XMR) ask(WalletCoin.XMR, state);
		});
		viewModel.getWalletGateGranted().observe(owner, granted -> {
			if (granted == null) return;
			viewModel.clearWalletGate();
			answered(WalletCoin.BTC, granted);
		});
		viewModel.getMoneroGateGranted().observe(owner, granted -> {
			if (granted == null) return;
			viewModel.clearMoneroGate();
			answered(WalletCoin.XMR, granted);
		});
		viewModel.getSectionAuthChanged().observe(owner, ev -> {
			Boolean changed = ev == null ? null : ev.getIfNotHandled();
			if (changed == null) return;
			changeAnswered(changed);
		});
	}

	WalletSectionGate onRelock(Runnable r) {
		relocked = r;
		return this;
	}

	void open(WalletCoin coin) {
		asking = coin;
		if (coin == WalletCoin.XMR) {
			viewModel.beginMoneroAccess();
		} else {
			viewModel.beginWalletAccess();
		}
	}

	boolean isShowing() {
		return (screen != null && screen.isShowing())
				|| (changeScreen != null && changeScreen.isShowing());
	}

	void dismiss() {
		asking = null;
		changing = null;
		if (screen != null) screen.dismiss();
		screen = null;
		if (changeScreen != null) changeScreen.dismiss();
		changeScreen = null;
	}

	static String coinName(Context ctx, WalletCoin coin) {
		return ctx.getString(coin == WalletCoin.XMR
				? R.string.wallet_asset_monero : R.string.wallet_asset_bitcoin);
	}

	@StringRes
	static int sectionTitle(WalletCoin coin) {
		return coin == WalletCoin.XMR ? R.string.uw_section_xmr_title
				: R.string.uw_section_btc_title;
	}

	@StringRes
	static int credentialLabel(boolean pin) {
		return pin ? R.string.uw_section_label_pin
				: R.string.uw_section_label_password;
	}

	private void ask(WalletCoin coin, String state) {
		if (!host.isAdded()) return;
		if (screen != null) screen.dismiss();
		Context ctx = host.requireContext();
		WalletPasswordScreen s = WalletPasswordScreen.open(ctx)
				.pill(ctx.getString(R.string.uw_pill_locked))
				.title(ctx.getString(sectionTitle(coin)))
				.onClose(() -> asking = null);
		if (SETUP.equals(state)) {
			s.subtitle(ctx.getString(R.string.uw_section_setup_subtitle))
					.label(R.string.uw_section_setup_label)
					.newCredential(true)
					.note(ctx.getString(R.string.uw_section_setup_note))
					.button(R.string.uw_section_setup_button)
					.onSubmit(entry -> {
						if (coin == WalletCoin.XMR) {
							viewModel.setupMoneroAuth(entry.type(),
									entry.password);
						} else {
							viewModel.setupWalletAuth(entry.type(),
									entry.password);
						}
					});
		} else {
			boolean pin = viewModel.sectionUsesPin(coin);
			s.subtitle(ctx.getString(pin ? R.string.uw_section_verify_pin
							: R.string.uw_section_verify_password))
					.label(credentialLabel(pin))
					.hint(pin ? R.string.uw_section_pin_hint
							: R.string.uw_section_password_hint)
					.pin(pin)
					.button(R.string.uw_unlock)
					.emptyError(R.string.uw_section_empty)
					.onSubmit(entry -> {
						if (coin == WalletCoin.XMR) {
							viewModel.verifyMoneroAuth(entry.password);
						} else {
							viewModel.verifyWalletAuth(entry.password);
						}
					});
		}
		screen = s;
		s.show();
	}

	private void answered(WalletCoin coin, boolean granted) {
		if (asking != coin) return;
		WalletPasswordScreen s = screen;
		if (granted) {
			asking = null;
			screen = null;
			if (s != null) s.dismiss();
			if (host.isAdded()) listener.granted(coin);
			return;
		}
		if (s == null || !s.isShowing()) {
			asking = null;
			return;
		}
		s.error(host.getString(viewModel.sectionThrottled(coin)
				? R.string.wallet_auth_too_many : R.string.uw_section_wrong));
	}

	void change(WalletCoin coin) {
		if (!host.isAdded()) return;
		if (changeScreen != null) changeScreen.dismiss();
		Context ctx = host.requireContext();
		changing = coin;
		boolean pin = viewModel.sectionUsesPin(coin);
		changeScreen = WalletPasswordScreen.open(ctx)
				.pill(coinName(ctx, coin))
				.icon(R.drawable.ic_key)
				.title(ctx.getString(R.string.uw_section_change_title))
				.subtitle(ctx.getString(sectionTitle(coin)))
				.label(R.string.uw_section_setup_label)
				.askCurrent(pin ? R.string.uw_section_current_pin_hint
						: R.string.uw_section_current_password_hint, pin)
				.newCredential(pin)
				.emptyError(R.string.uw_section_empty)
				.button(R.string.uw_section_change_button)
				.onClose(() -> changing = null)
				.onSubmit(entry -> {
					char[] current = entry.current;
					if (current == null) {
						entry.wipe();
						return;
					}
					viewModel.changeSectionAuth(coin, current, entry.type(),
							entry.password);
				})
				.show();
	}

	private void changeAnswered(boolean changed) {
		WalletPasswordScreen s = changeScreen;
		WalletCoin coin = changing;
		if (s == null || coin == null) return;
		if (changed) {
			changeScreen = null;
			changing = null;
			s.dismiss();
			Toast.makeText(host.requireContext(),
					R.string.uw_section_changed,
					Toast.LENGTH_SHORT).show();
			return;
		}
		if (!viewModel.sectionOpen(coin)) {
			changeScreen = null;
			changing = null;
			s.dismiss();
			Toast.makeText(host.requireContext(),
					R.string.uw_section_relocked,
					Toast.LENGTH_SHORT).show();
			if (relocked != null) relocked.run();
			return;
		}
		s.error(host.getString(viewModel.sectionThrottled(coin)
				? R.string.wallet_auth_too_many : R.string.uw_section_wrong));
	}
}
