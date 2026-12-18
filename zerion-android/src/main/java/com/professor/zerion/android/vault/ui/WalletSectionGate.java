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

	static final String SETUP = VaultViewModel.AUTH_SETUP;
	static final String ADOPT = VaultViewModel.AUTH_ADOPT;
	static final String ERROR = VaultViewModel.AUTH_ERROR;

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
	@Nullable
	private String askingState;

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
			Integer result = ev == null ? null : ev.getIfNotHandled();
			if (result == null) return;
			changeAnswered(result);
		});
		viewModel.getSectionAuthError().observe(owner, ev -> {
			String msg = ev == null ? null : ev.getIfNotHandled();
			if (msg == null) return;
			storageFailed(msg);
		});
		viewModel.getSectionRefused().observe(owner, ev -> {
			VaultViewModel.SetupRefusal r = ev == null ? null
					: ev.getIfNotHandled();
			if (r == null) return;
			refused(r.coin, r.reason);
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
		askingState = null;
		changing = null;
		if (screen != null) screen.dismiss();
		screen = null;
		if (changeScreen != null) changeScreen.dismiss();
		changeScreen = null;
	}

	static String coinName(Context ctx, WalletCoin coin) {
		return WalletSecretText.coin(ctx, coin);
	}

	@StringRes
	static int sectionTitle(WalletCoin coin) {
		switch (coin) {
			case XMR:
				return R.string.uw_section_xmr_title;
			case ETH:
				return R.string.wpw_section_eth_title;
			default:
				return R.string.uw_section_btc_title;
		}
	}

	private void ask(WalletCoin coin, String state) {
		if (!host.isAdded()) return;
		if (screen != null) screen.dismiss();
		screen = null;
		Context ctx = host.requireContext();
		if (ERROR.equals(state)) {
			asking = null;
			askingState = null;
			Toast.makeText(ctx, R.string.wallet_open_failed,
					Toast.LENGTH_SHORT).show();
			return;
		}
		askingState = state;
		WalletPasswordScreen s;
		if (ADOPT.equals(state)) {
			s = adoptScreen(ctx, coin, viewModel.sectionUsesPin(coin))
					.onSubmit(entry -> {
						if (coin == WalletCoin.XMR) {
							viewModel.adoptMoneroAuth(entry.password);
						} else {
							viewModel.adoptWalletAuth(entry.password);
						}
					});
		} else if (SETUP.equals(state)) {
			s = lockedScreen(ctx, coin)
					.subtitle(ctx.getString(R.string.uw_section_setup_subtitle))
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
			s = verifyScreen(ctx, coin, viewModel.sectionUsesPin(coin))
					.onSubmit(entry -> {
						if (coin == WalletCoin.XMR) {
							viewModel.verifyMoneroAuth(entry.password);
						} else {
							viewModel.verifyWalletAuth(entry.password);
						}
					});
		}
		s.onClose(() -> {
			asking = null;
			askingState = null;
		});
		screen = s;
		s.show();
	}

	private static WalletPasswordScreen lockedScreen(Context ctx,
			WalletCoin coin) {
		return WalletPasswordScreen.open(ctx)
				.pill(ctx.getString(R.string.uw_pill_locked))
				.title(ctx.getString(sectionTitle(coin)));
	}

	static WalletPasswordScreen verifyScreen(Context ctx, WalletCoin coin,
			boolean pin) {
		return asking(lockedScreen(ctx, coin)
				.subtitle(ctx.getString(pin ? R.string.uw_section_verify_pin
						: R.string.uw_section_verify_password)), ctx, coin,
				pin);
	}

	static WalletPasswordScreen adoptScreen(Context ctx, WalletCoin coin,
			boolean pin) {
		return asking(lockedScreen(ctx, coin)
				.subtitle(ctx.getString(adoptSubtitle(coin))), ctx,
				otherCoin(coin), pin);
	}

	private static WalletPasswordScreen asking(WalletPasswordScreen s,
			Context ctx, WalletCoin asked, boolean pin) {
		WalletSecretText.Kind kind = WalletSecretText.kind(pin);
		String named = WalletSecretText.section(ctx, asked, kind);
		return s.label(named)
				.hint(named)
				.note(WalletSecretText.sectionHelper(ctx, asked))
				.pin(pin)
				.button(R.string.uw_unlock)
				.emptyError(WalletSecretText.sectionEmpty(ctx, asked, kind));
	}

	private void answered(WalletCoin coin, boolean granted) {
		if (asking != coin) return;
		WalletPasswordScreen s = screen;
		String state = askingState;
		if (granted) {
			asking = null;
			askingState = null;
			screen = null;
			if (s != null) s.dismiss();
			if (host.isAdded()) listener.granted(coin);
			return;
		}
		if (s == null || !s.isShowing()) {
			asking = null;
			askingState = null;
			return;
		}
		WalletCoin counted = ADOPT.equals(state) ? otherCoin(coin) : coin;
		s.error(viewModel.sectionThrottled(counted)
				? host.getString(R.string.wallet_auth_too_many)
				: WalletSecretText.sectionWrong(host.requireContext(),
						counted, viewModel.sectionUsesPin(coin)));
	}

	@StringRes
	static int adoptSubtitle(WalletCoin coin) {
		return coin == WalletCoin.XMR ? R.string.uw2_section_adopt_subtitle
				: R.string.uw3_section_adopt_btc_subtitle;
	}

	private static WalletCoin otherCoin(WalletCoin coin) {
		return coin == WalletCoin.XMR ? WalletCoin.BTC : WalletCoin.XMR;
	}

	@StringRes
	static int refusalMessage(int reason) {
		switch (reason) {
			case VaultViewModel.REFUSED_LOCKED:
				return R.string.vault_msg_unlock_first;
			case VaultViewModel.REFUSED_SAVED:
				return R.string.uw3_section_saved_enter;
			case VaultViewModel.REFUSED_NOT_OPENED:
				return R.string.uw3_section_enter_again;
			default:
				return R.string.uw2_section_setup_refused;
		}
	}

	private void refused(WalletCoin coin, int reason) {
		if (asking != coin) return;
		WalletPasswordScreen s = screen;
		asking = null;
		askingState = null;
		screen = null;
		if (s != null) s.dismiss();
		if (!host.isAdded()) return;
		Toast.makeText(host.requireContext(), refusalMessage(reason),
				Toast.LENGTH_SHORT).show();
		if (reason == VaultViewModel.REFUSED_LOCKED) {
			if (relocked != null) relocked.run();
			return;
		}
		open(coin);
	}

	private void storageFailed(String msg) {
		WalletPasswordScreen s = changing != null ? changeScreen : screen;
		if (s != null && s.isShowing()) {
			s.error(msg);
		} else if (host.isAdded()) {
			Toast.makeText(host.requireContext(), msg, Toast.LENGTH_SHORT)
					.show();
		}
	}

	void change(WalletCoin coin) {
		if (!host.isAdded()) return;
		if (changeScreen != null) changeScreen.dismiss();
		Context ctx = host.requireContext();
		changing = coin;
		boolean pin = viewModel.sectionUsesPin(coin);
		changeScreen = changeScreen(ctx, coin,
				ctx.getString(sectionTitle(coin)), pin)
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

	static WalletPasswordScreen changeScreen(Context ctx, WalletCoin coin,
			CharSequence subtitle, boolean pin) {
		WalletSecretText.Kind kind = WalletSecretText.kind(pin);
		return WalletPasswordScreen.open(ctx)
				.pill(WalletSecretText.coin(ctx, coin))
				.icon(R.drawable.ic_key)
				.title(ctx.getString(R.string.uw_section_change_title))
				.subtitle(subtitle)
				.label(R.string.uw_section_setup_label)
				.askCurrent(WalletSecretText.sectionCurrent(ctx, coin, kind),
						WalletSecretText.sectionEmpty(ctx, coin, kind), pin)
				.note(WalletSecretText.sectionHelper(ctx, coin))
				.newCredential(pin)
				.emptyError(R.string.uw_section_empty)
				.button(R.string.uw_section_change_button);
	}

	private void changeAnswered(int result) {
		WalletPasswordScreen s = changeScreen;
		WalletCoin coin = changing;
		if (s == null || coin == null) return;
		if (result == VaultViewModel.CHANGE_FAILED) {
			s.error(host.getString(R.string.uw2_section_storage_failed));
			return;
		}
		if (result == VaultViewModel.CHANGE_DONE) {
			changeScreen = null;
			changing = null;
			s.dismiss();
			Toast.makeText(host.requireContext(),
					R.string.uw_section_changed,
					Toast.LENGTH_SHORT).show();
			return;
		}
		if (result == VaultViewModel.CHANGE_RELOCKED) {
			changeScreen = null;
			changing = null;
			s.dismiss();
			Toast.makeText(host.requireContext(),
					R.string.uw_section_relocked,
					Toast.LENGTH_SHORT).show();
			if (relocked != null) relocked.run();
			return;
		}
		s.error(viewModel.sectionThrottled(coin)
				? host.getString(R.string.wallet_auth_too_many)
				: WalletSecretText.sectionWrong(host.requireContext(), coin,
						viewModel.sectionUsesPin(coin)));
	}
}
