package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.SwapPlan;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorEndpoints;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthSwapScreens {

	interface FormHost {
		void quote(ThorSwapService.Request request);
	}

	interface BitcoinFormHost {
		void quote(String ethWalletId, ThorAsset to, long amountSat,
				int toleranceBps);
	}

	interface ReviewHost {
		void confirm(char[] credential, @Nullable char[] walletPassword);

		void cancelled();
	}

	interface SettingsHost {
		void save(ThorEndpoints next);
	}

	private EthSwapScreens() {
	}

	static ThorAsset fromButton(int id) {
		if (id == R.id.eth_swap_from_btc || id == R.id.eth_swap_to_btc) {
			return ThorAsset.BTC;
		}
		if (id == R.id.eth_swap_from_dai || id == R.id.eth_swap_to_dai) {
			return ThorAsset.DAI;
		}
		if (id == R.id.eth_swap_from_usdt || id == R.id.eth_swap_to_usdt) {
			return ThorAsset.USDT;
		}
		return ThorAsset.ETH;
	}

	static int tolerance(int id) {
		if (id == R.id.eth_swap_tolerance_50) return 50;
		if (id == R.id.eth_swap_tolerance_200) return 200;
		if (id == R.id.eth_swap_tolerance_300) return 300;
		return ThorSwapService.DEFAULT_TOLERANCE;
	}

	static String percent(Context ctx, int bps) {
		return ctx.getString(R.string.eth_swap_percent,
				BigDecimal.valueOf(bps, 2).stripTrailingZeros().toPlainString());
	}

	static String amount(ThorAsset asset, BigInteger atomic) {
		WalletBalanceCache.Asset a = asset.ethAsset;
		if (a != null) return EthText.amount(a, atomic);
		return EthTokens.format(atomic, asset.decimals) + " " + asset.symbol;
	}

	static String amount(SwapAsset asset, BigInteger atomic) {
		ThorAsset own = asset.own;
		if (own != null) return amount(own, atomic);
		return EthTokens.format(atomic, asset.decimals) + " " + asset.symbol;
	}

	@Nullable
	static BigInteger parse(ThorAsset asset, String text) {
		try {
			BigInteger v = EthTokens.parseAmount(text, asset.decimals);
			return v.signum() > 0 ? v : null;
		} catch (IllegalArgumentException | ArithmeticException e) {
			return null;
		}
	}

	static VaultSecureScreen openForm(Context ctx, String walletId,
			Supplier<List<EthViewModel.WalletItem>> wallets,
			Supplier<List<EthViewModel.WalletItem>> bitcoinWallets,
			Runnable needBitcoin,
			List<WalletBalanceCache.Asset> shown, @Nullable EthBalances balances,
			FormHost host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View form = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_swap_form, frame, false);
		frame.addView(form);
		((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
				R.string.eth_swap_title);
		((TextView) screen.root.findViewById(R.id.xr_frame_pill)).setText(
				R.string.eth_asset_name);
		MaterialButtonToggleGroup from = form.findViewById(R.id.eth_swap_from_group);
		MaterialButtonToggleGroup to = form.findViewById(R.id.eth_swap_to_group);
		MaterialButtonToggleGroup tolerance =
				form.findViewById(R.id.eth_swap_tolerance_group);
		TextView available = form.findViewById(R.id.eth_swap_available);
		TextInputLayout amountLayout = form.findViewById(R.id.eth_swap_til_amount);
		TextInputEditText amount = form.findViewById(R.id.eth_swap_amount);
		MaterialButton intoWallet = form.findViewById(R.id.eth_swap_to_wallet);
		boolean dai = shown.contains(WalletBalanceCache.Asset.DAI);
		boolean usdt = shown.contains(WalletBalanceCache.Asset.USDT);
		form.findViewById(R.id.eth_swap_from_dai).setVisibility(
				dai ? View.VISIBLE : View.GONE);
		form.findViewById(R.id.eth_swap_from_usdt).setVisibility(
				usdt ? View.VISIBLE : View.GONE);
		form.findViewById(R.id.eth_swap_to_btc).setVisibility(View.VISIBLE);
		from.check(R.id.eth_swap_from_eth);
		to.check(usdt ? R.id.eth_swap_to_usdt : dai ? R.id.eth_swap_to_dai
				: R.id.eth_swap_to_eth);
		tolerance.check(R.id.eth_swap_tolerance_100);
		String[] target = {walletId};
		String[] bitcoinTarget = {""};
		Runnable showTargets = () -> showReceivable(form, to,
				shownIn(walletId, shown, wallets.get(), target[0]));
		showTargets.run();
		Runnable showWallet = () -> {
			if (fromButton(to.getCheckedButtonId()) == ThorAsset.BTC) {
				String picked = null;
				for (EthViewModel.WalletItem w : bitcoinWallets.get()) {
					if (w.id.equals(bitcoinTarget[0])) picked = w.name;
				}
				intoWallet.setText(picked == null
						? ctx.getString(R.string.eth_swap_pick_bitcoin_wallet)
						: ctx.getString(R.string.eth_swap_into_wallet, picked));
				return;
			}
			String name = target[0];
			for (EthViewModel.WalletItem w : wallets.get()) {
				if (w.id.equals(target[0])) name = w.name;
			}
			intoWallet.setText(ctx.getString(R.string.eth_swap_into_wallet, name));
		};
		showWallet.run();
		Runnable chooseBitcoin = () -> {
			List<EthViewModel.WalletItem> list = bitcoinWallets.get();
			if (list.isEmpty()) {
				needBitcoin.run();
				return;
			}
			String[] names = new String[list.size()];
			for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
			new SecureAlertDialogBuilder(screen.dialog.getContext())
					.setTitle(R.string.eth_swap_choose_bitcoin_wallet)
					.setItems(names, (d, which) -> {
						bitcoinTarget[0] = list.get(which).id;
						showWallet.run();
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show();
		};
		to.addOnButtonCheckedListener((g, id, checked) -> {
			if (!checked) return;
			showWallet.run();
			if (id == R.id.eth_swap_to_btc && bitcoinWallets.get().isEmpty()) {
				needBitcoin.run();
			}
		});
		intoWallet.setOnClickListener(v -> {
			if (fromButton(to.getCheckedButtonId()) == ThorAsset.BTC) {
				chooseBitcoin.run();
				return;
			}
			List<EthViewModel.WalletItem> list = wallets.get();
			if (list.isEmpty()) return;
			String[] names = new String[list.size()];
			for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
			new SecureAlertDialogBuilder(screen.dialog.getContext())
					.setTitle(R.string.eth_swap_choose_wallet)
					.setItems(names, (d, which) -> {
						target[0] = list.get(which).id;
						showTargets.run();
						showWallet.run();
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show();
		});
		Runnable showAsset = () -> {
			ThorAsset a = fromButton(from.getCheckedButtonId());
			WalletBalanceCache.Asset ea = a.ethAsset;
			BigInteger have = balances == null || ea == null ? null
					: balances.get(ea);
			available.setText(have == null || ea == null
					? ctx.getString(R.string.eth_amount_unknown, a.symbol)
					: ctx.getString(R.string.eth_send_available,
					EthText.amount(ea, have)));
			amountLayout.setSuffixText(a.symbol);
		};
		from.addOnButtonCheckedListener((g, id, checked) -> {
			if (checked) showAsset.run();
		});
		showAsset.run();
		View noticeToggle = form.findViewById(R.id.eth_swap_notice_toggle);
		View notice = form.findViewById(R.id.eth_swap_notice);
		noticeToggle.setOnClickListener(v -> notice.setVisibility(
				notice.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
		MaterialButton primary = screen.root.findViewById(R.id.vt_frame_primary);
		MaterialButton secondary = screen.root.findViewById(R.id.vt_frame_secondary);
		primary.setText(R.string.eth_swap_get_price);
		secondary.setText(android.R.string.cancel);
		secondary.setOnClickListener(v -> screen.dialog.dismiss());
		screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(
				v -> screen.dialog.dismiss());
		primary.setOnClickListener(v -> {
			amountLayout.setError(null);
			ThorAsset a = fromButton(from.getCheckedButtonId());
			ThorAsset b = fromButton(to.getCheckedButtonId());
			if (a == b) {
				Toast.makeText(ctx, R.string.eth_swap_same_asset,
						Toast.LENGTH_LONG).show();
				return;
			}
			Editable e = amount.getText();
			BigInteger value = parse(a, e == null ? "" : e.toString());
			if (value == null || a.roundDown(value).signum() <= 0) {
				amountLayout.setError(ctx.getString(R.string.eth_error_amount));
				return;
			}
			if (b == ThorAsset.BTC) {
				boolean known = false;
				for (EthViewModel.WalletItem w : bitcoinWallets.get()) {
					if (w.id.equals(bitcoinTarget[0])) known = true;
				}
				if (!known) {
					chooseBitcoin.run();
					return;
				}
			}
			host.quote(new ThorSwapService.Request(walletId, a, value,
					b == ThorAsset.BTC ? bitcoinTarget[0] : target[0], b,
					tolerance(tolerance.getCheckedButtonId())));
		});
		return screen;
	}

	static List<WalletBalanceCache.Asset> shownIn(String walletId,
			List<WalletBalanceCache.Asset> own,
			List<EthViewModel.WalletItem> wallets, String target) {
		if (target.equals(walletId)) return own;
		for (EthViewModel.WalletItem w : wallets) {
			if (w.id.equals(target)) return w.shown;
		}
		return Collections.singletonList(WalletBalanceCache.Asset.ETH);
	}

	static void showReceivable(View form, MaterialButtonToggleGroup to,
			List<WalletBalanceCache.Asset> receivable) {
		boolean dai = receivable.contains(WalletBalanceCache.Asset.DAI);
		boolean usdt = receivable.contains(WalletBalanceCache.Asset.USDT);
		form.findViewById(R.id.eth_swap_to_dai).setVisibility(
				dai ? View.VISIBLE : View.GONE);
		form.findViewById(R.id.eth_swap_to_usdt).setVisibility(
				usdt ? View.VISIBLE : View.GONE);
		int checked = to.getCheckedButtonId();
		if ((checked == R.id.eth_swap_to_dai && !dai)
				|| (checked == R.id.eth_swap_to_usdt && !usdt)) {
			to.check(R.id.eth_swap_to_eth);
		}
	}

	static VaultSecureScreen openBitcoinForm(Context ctx,
			List<VaultViewModel.SwapTarget> targets, @Nullable Long balanceSat,
			BitcoinFormHost host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View form = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_swap_form, frame, false);
		frame.addView(form);
		((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
				R.string.eth_swap_title);
		((TextView) screen.root.findViewById(R.id.xr_frame_pill)).setText(
				R.string.wallet_asset_bitcoin);
		MaterialButtonToggleGroup from = form.findViewById(R.id.eth_swap_from_group);
		MaterialButtonToggleGroup to = form.findViewById(R.id.eth_swap_to_group);
		MaterialButtonToggleGroup tolerance =
				form.findViewById(R.id.eth_swap_tolerance_group);
		TextView available = form.findViewById(R.id.eth_swap_available);
		TextInputLayout amountLayout = form.findViewById(R.id.eth_swap_til_amount);
		TextInputEditText amount = form.findViewById(R.id.eth_swap_amount);
		MaterialButton intoWallet = form.findViewById(R.id.eth_swap_to_wallet);
		form.findViewById(R.id.eth_swap_from_eth).setVisibility(View.GONE);
		form.findViewById(R.id.eth_swap_from_dai).setVisibility(View.GONE);
		form.findViewById(R.id.eth_swap_from_usdt).setVisibility(View.GONE);
		form.findViewById(R.id.eth_swap_from_btc).setVisibility(View.VISIBLE);
		from.check(R.id.eth_swap_from_btc);
		to.check(R.id.eth_swap_to_eth);
		tolerance.check(R.id.eth_swap_tolerance_100);
		available.setText(balanceSat == null
				? ctx.getString(R.string.eth_amount_unknown, ThorAsset.BTC.symbol)
				: ctx.getString(R.string.eth_send_available,
				amount(ThorAsset.BTC, BigInteger.valueOf(balanceSat))));
		amountLayout.setSuffixText(ThorAsset.BTC.symbol);
		String[] target = {targets.get(0).id};
		Runnable showWallet = () -> {
			String name = target[0];
			List<WalletBalanceCache.Asset> receivable =
					Collections.singletonList(WalletBalanceCache.Asset.ETH);
			for (VaultViewModel.SwapTarget t : targets) {
				if (t.id.equals(target[0])) {
					name = t.name;
					receivable = t.shown;
				}
			}
			showReceivable(form, to, receivable);
			intoWallet.setText(ctx.getString(R.string.eth_swap_into_wallet, name));
		};
		showWallet.run();
		intoWallet.setOnClickListener(v -> {
			String[] names = new String[targets.size()];
			for (int i = 0; i < names.length; i++) names[i] = targets.get(i).name;
			new SecureAlertDialogBuilder(screen.dialog.getContext())
					.setTitle(R.string.eth_swap_choose_wallet)
					.setItems(names, (d, which) -> {
						target[0] = targets.get(which).id;
						showWallet.run();
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show();
		});
		View noticeToggle = form.findViewById(R.id.eth_swap_notice_toggle);
		View notice = form.findViewById(R.id.eth_swap_notice);
		noticeToggle.setOnClickListener(v -> notice.setVisibility(
				notice.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
		MaterialButton primary = screen.root.findViewById(R.id.vt_frame_primary);
		MaterialButton secondary = screen.root.findViewById(R.id.vt_frame_secondary);
		primary.setText(R.string.eth_swap_get_price);
		secondary.setText(android.R.string.cancel);
		secondary.setOnClickListener(v -> screen.dialog.dismiss());
		screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(
				v -> screen.dialog.dismiss());
		primary.setOnClickListener(v -> {
			amountLayout.setError(null);
			Editable e = amount.getText();
			BigInteger value = parse(ThorAsset.BTC, e == null ? "" : e.toString());
			if (value == null || value.bitLength() > 62) {
				amountLayout.setError(ctx.getString(R.string.eth_error_amount));
				return;
			}
			host.quote(target[0], fromButton(to.getCheckedButtonId()),
					value.longValueExact(), tolerance(tolerance.getCheckedButtonId()));
		});
		return screen;
	}

	static final class Review {

		final Dialog dialog;
		private final Handler handler = new Handler(Looper.getMainLooper());
		private final TextInputEditText credential;
		private final TextInputEditText walletPassword;
		private boolean finished;
		@Nullable
		private Runnable tick;

		private Review(Dialog dialog, TextInputEditText credential,
				TextInputEditText walletPassword) {
			this.dialog = dialog;
			this.credential = credential;
			this.walletPassword = walletPassword;
		}

		boolean isOpen() {
			return !finished;
		}

		void close() {
			if (finished && !dialog.isShowing()) return;
			finished = true;
			stopTick();
			credential.setText("");
			walletPassword.setText("");
			if (dialog.isShowing()) dialog.dismiss();
		}

		private void stopTick() {
			Runnable t = tick;
			tick = null;
			if (t != null) handler.removeCallbacks(t);
		}
	}

	static Review openReview(Context ctx, ThorSwapService.Review r,
			boolean walletHasPassword, boolean credentialIsPin,
			ReviewHost host) {
		return openReviewFrame(ctx, R.string.eth_asset_name, walletHasPassword,
				credentialIsPin, 0, r.closesAtSec(), r.freshUntilElapsedMs(),
				content -> fillReview(ctx, content, r), host);
	}

	static Review openBitcoinReview(Context ctx, VaultViewModel.BtcSwapReview r,
			boolean credentialIsPin, ReviewHost host) {
		return openReviewFrame(ctx, R.string.wallet_asset_bitcoin, false,
				credentialIsPin, credentialIsPin ? R.string.uw_section_pin_hint
						: R.string.uw_section_password_hint,
				r.swap.closesAtSec(), r.swap.freshUntilElapsedMs(),
				content -> fillBitcoinReview(ctx, content, r), host);
	}

	private static Review openReviewFrame(Context ctx, @StringRes int pill,
			boolean walletHasPassword, boolean credentialIsPin,
			@StringRes int credentialHint, long closesAtSec,
			long freshUntilElapsedMs, Consumer<View> fill, ReviewHost host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View content = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_swap_review, frame, false);
		frame.addView(content);
		((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
				R.string.eth_swap_review_title);
		((TextView) screen.root.findViewById(R.id.xr_frame_pill)).setText(pill);
		TextInputEditText credential = content.findViewById(R.id.eth_swap_credential);
		TextInputEditText password =
				content.findViewById(R.id.eth_swap_wallet_password);
		TextInputLayout credentialLayout =
				content.findViewById(R.id.eth_swap_til_credential);
		TextInputLayout passwordLayout =
				content.findViewById(R.id.eth_swap_til_wallet_password);
		Review made = new Review(screen.dialog, credential, password);
		fill.accept(content);
		if (credentialHint != 0) credentialLayout.setHint(credentialHint);
		credential.setSaveEnabled(false);
		password.setSaveEnabled(false);
		credential.setInputType(EthPasswordPrompt.inputType(credentialIsPin));
		if (walletHasPassword) passwordLayout.setVisibility(View.VISIBLE);
		View noticeToggle = content.findViewById(R.id.eth_swap_review_notice_toggle);
		View notice = content.findViewById(R.id.eth_swap_review_notice);
		noticeToggle.setOnClickListener(v -> notice.setVisibility(
				notice.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
		TextView countdown = content.findViewById(R.id.eth_swap_review_countdown);
		MaterialButton confirm = screen.root.findViewById(R.id.vt_frame_primary);
		MaterialButton back = screen.root.findViewById(R.id.vt_frame_secondary);
		confirm.setText(R.string.eth_swap_confirm);
		back.setText(android.R.string.cancel);
		Runnable cancel = () -> {
			if (made.finished) return;
			made.close();
			host.cancelled();
		};
		screen.dialog.setOnCancelListener(d -> cancel.run());
		screen.dialog.setOnDismissListener(d -> cancel.run());
		back.setOnClickListener(v -> cancel.run());
		screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(v -> cancel.run());
		Runnable tick = new Runnable() {
			@Override
			public void run() {
				if (made.finished) return;
				long left = Math.min(closesAtSec
						- System.currentTimeMillis() / 1000L,
						(freshUntilElapsedMs - SystemClock.elapsedRealtime())
								/ 1000L);
				if (left <= 0) {
					Toast.makeText(ctx, R.string.eth_swap_review_closed,
							Toast.LENGTH_LONG).show();
					cancel.run();
					return;
				}
				countdown.setText(ctx.getString(R.string.eth_swap_review_countdown,
						DateUtils.formatElapsedTime(left)));
				made.handler.postDelayed(this, 1000L);
			}
		};
		made.tick = tick;
		tick.run();
		confirm.setOnClickListener(v -> {
			if (made.finished) return;
			credentialLayout.setError(null);
			passwordLayout.setError(null);
			if (length(credential) == 0) {
				credentialLayout.setError(ctx.getString(
						R.string.eth_error_password_needed));
				return;
			}
			if (walletHasPassword && length(password) == 0) {
				passwordLayout.setError(ctx.getString(
						R.string.eth_error_password_needed));
				return;
			}
			char[] cred = EthSendReviewDialog.chars(credential);
			char[] pw = walletHasPassword ? EthSendReviewDialog.chars(password)
					: null;
			made.close();
			host.confirm(cred, pw);
		});
		return made;
	}

	private static void fillReview(Context ctx, View content,
			ThorSwapService.Review r) {
		SwapPlan s = r.swap;
		((TextView) content.findViewById(R.id.eth_swap_review_pay)).setText(
				amount(s.from, s.amountNative));
		((TextView) content.findViewById(R.id.eth_swap_review_receive)).setText(
				amount(s.to, s.expectedOut()));
		((TextView) content.findViewById(R.id.eth_swap_review_destination))
				.setText(s.destination);
		((TextView) content.findViewById(R.id.eth_swap_review_vault))
				.setText(s.vault);
		((TextView) content.findViewById(R.id.eth_swap_review_router))
				.setText(s.router == null ? "" : s.router.toChecksumString());
		if (r.checked.lowLiquidity) {
			content.findViewById(R.id.eth_swap_review_low_liquidity)
					.setVisibility(View.VISIBLE);
		}
		if (s.from.isToken()) {
			content.findViewById(R.id.eth_swap_review_approval_note)
					.setVisibility(View.VISIBLE);
		}
		LinearLayout rows = content.findViewById(R.id.eth_swap_review_rows);
		row(ctx, rows, R.string.eth_swap_review_minimum,
				amount(s.to, s.minimumOut()));
		row(ctx, rows, R.string.eth_swap_review_fee_liquidity,
				amount(s.to, r.liquidityFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_outbound,
				amount(s.to, r.outboundFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_zerion,
				s.affiliate == null ? amount(s.to, BigInteger.ZERO)
						: amount(s.to, r.affiliateFee()) + " ("
						+ percent(ctx, s.affiliate.bps) + ")");
		row(ctx, rows, R.string.eth_swap_review_fee_swap_total,
				percent(ctx, r.totalBps()));
		List<EthSendPlan.Step> steps = r.plan.steps();
		for (int i = 0; i < steps.size(); i++) {
			rowText(ctx, rows, ctx.getString(R.string.eth_swap_review_network_fee,
					i + 1), EthText.amount(WalletBalanceCache.Asset.ETH,
					steps.get(i).tx.maxFeeTotal()));
		}
		row(ctx, rows, R.string.eth_swap_review_network_total,
				EthText.amount(WalletBalanceCache.Asset.ETH, r.plan.feeCap()));
		row(ctx, rows, R.string.eth_swap_review_route,
				ctx.getString(R.string.eth_swap_review_route_pools,
						s.from.pool(), s.to.pool()));
		if (r.totalSwapSeconds() > 0) {
			row(ctx, rows, R.string.eth_swap_review_time,
					DateUtils.formatElapsedTime(r.totalSwapSeconds()));
		}
		row(ctx, rows, R.string.eth_swap_review_expiry,
				DateUtils.formatDateTime(ctx, s.expiry * 1000L,
						DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
								| DateUtils.FORMAT_SHOW_YEAR));
		LinearLayout warnings = content.findViewById(R.id.eth_swap_review_warnings);
		for (EthSendPlan.Warning w : r.plan.warnings()) {
			TextView t = (TextView) LayoutInflater.from(ctx).inflate(
					R.layout.eth_row_warning, warnings, false);
			t.setText(EthText.warningText(w));
			warnings.addView(t);
		}
	}

	private static void fillBitcoinReview(Context ctx, View content,
			VaultViewModel.BtcSwapReview r) {
		ThorSwapService.BitcoinReview b = r.swap;
		SwapPlan s = b.swap;
		((TextView) content.findViewById(R.id.eth_swap_review_pay)).setText(
				amount(ThorAsset.BTC, BigInteger.valueOf(r.amountSat)));
		((TextView) content.findViewById(R.id.eth_swap_review_receive)).setText(
				amount(s.to, s.expectedOut()));
		((TextView) content.findViewById(R.id.eth_swap_review_destination))
				.setText(s.destination);
		((TextView) content.findViewById(R.id.eth_swap_review_vault))
				.setText(r.vault);
		((TextView) content.findViewById(R.id.eth_swap_review_router_label))
				.setText(R.string.eth_swap_review_memo);
		((TextView) content.findViewById(R.id.eth_swap_review_router))
				.setText(r.memo);
		content.findViewById(R.id.eth_swap_review_btc_note)
				.setVisibility(View.VISIBLE);
		if (b.checked.lowLiquidity) {
			content.findViewById(R.id.eth_swap_review_low_liquidity)
					.setVisibility(View.VISIBLE);
		}
		LinearLayout rows = content.findViewById(R.id.eth_swap_review_rows);
		row(ctx, rows, R.string.eth_swap_review_minimum,
				amount(s.to, s.minimumOut()));
		row(ctx, rows, R.string.eth_swap_review_fee_liquidity,
				amount(s.to, b.liquidityFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_outbound,
				amount(s.to, b.outboundFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_zerion,
				s.affiliate == null ? amount(s.to, BigInteger.ZERO)
						: amount(s.to, b.affiliateFee()) + " ("
						+ percent(ctx, s.affiliate.bps) + ")");
		row(ctx, rows, R.string.eth_swap_review_fee_swap_total,
				percent(ctx, b.totalBps()));
		row(ctx, rows, R.string.eth_swap_review_btc_fee,
				ctx.getString(R.string.eth_swap_review_btc_fee_value,
						amount(ThorAsset.BTC, BigInteger.valueOf(r.feeSat)),
						BigDecimal.valueOf(r.feeRateSatPerVb)
								.setScale(1, RoundingMode.DOWN)
								.stripTrailingZeros().toPlainString()));
		row(ctx, rows, R.string.eth_swap_review_route,
				ctx.getString(R.string.eth_swap_review_route_pools,
						s.from.pool(), s.to.pool()));
		if (b.totalSwapSeconds() > 0) {
			row(ctx, rows, R.string.eth_swap_review_time,
					DateUtils.formatElapsedTime(b.totalSwapSeconds()));
		}
		row(ctx, rows, R.string.eth_swap_review_expiry,
				DateUtils.formatDateTime(ctx, s.expiry * 1000L,
						DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
								| DateUtils.FORMAT_SHOW_YEAR));
	}

	private static void row(Context ctx, LinearLayout rows, @StringRes int label,
			String value) {
		rowText(ctx, rows, ctx.getString(label), value);
	}

	private static void rowText(Context ctx, LinearLayout rows, String label,
			String value) {
		View v = LayoutInflater.from(ctx).inflate(R.layout.vt_row_send_status,
				rows, false);
		((TextView) v.findViewById(R.id.vt_status_label)).setText(label);
		((TextView) v.findViewById(R.id.vt_status_value)).setText(value);
		rows.addView(v);
	}

	static VaultSecureScreen openSettings(Context ctx, ThorEndpoints current,
			SettingsHost host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View content = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_swap_settings, frame, false);
		frame.addView(content);
		((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
				R.string.eth_swap_settings);
		((TextView) screen.root.findViewById(R.id.xr_frame_pill)).setText(
				R.string.eth_asset_name);
		MaterialCheckBox enabled = content.findViewById(R.id.eth_swap_enabled);
		TextInputLayout aLayout = content.findViewById(R.id.eth_swap_til_source_a);
		TextInputLayout bLayout = content.findViewById(R.id.eth_swap_til_source_b);
		TextInputEditText a = content.findViewById(R.id.eth_swap_source_a);
		TextInputEditText b = content.findViewById(R.id.eth_swap_source_b);
		enabled.setChecked(current.enabled);
		a.setText(current.a);
		b.setText(current.b);
		MaterialButton save = screen.root.findViewById(R.id.vt_frame_primary);
		MaterialButton cancel = screen.root.findViewById(R.id.vt_frame_secondary);
		save.setText(R.string.eth_nodes_save);
		cancel.setText(android.R.string.cancel);
		cancel.setOnClickListener(v -> screen.dialog.dismiss());
		screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(
				v -> screen.dialog.dismiss());
		save.setOnClickListener(v -> {
			aLayout.setError(null);
			bLayout.setError(null);
			String av = a.getText() == null ? "" : a.getText().toString().trim();
			String bv = b.getText() == null ? "" : b.getText().toString().trim();
			if (!ThorEndpoints.validEntry(av)) {
				aLayout.setError(ctx.getString(R.string.eth_swap_source_invalid));
				return;
			}
			if (!ThorEndpoints.validEntry(bv)) {
				bLayout.setError(ctx.getString(R.string.eth_swap_source_invalid));
				return;
			}
			screen.dialog.dismiss();
			host.save(new ThorEndpoints(enabled.isChecked(), av, bv));
		});
		return screen;
	}

	@StringRes
	static int stageLabel(SwapJournal.Stage stage) {
		switch (stage) {
			case PREPARED:
				return R.string.eth_swap_stage_prepared;
			case NOT_SENT:
				return R.string.eth_swap_stage_not_sent;
			case SENT:
				return R.string.eth_swap_stage_sent;
			case UNCLEAR:
				return R.string.eth_swap_stage_unclear;
			case OBSERVED:
				return R.string.eth_swap_stage_seen;
			case SWAPPING:
				return R.string.eth_swap_stage_swapping;
			case OUTBOUND:
				return R.string.eth_swap_stage_outbound;
			case COMPLETED:
				return R.string.eth_swap_stage_completed;
			case REFUNDED:
				return R.string.eth_swap_stage_refunded;
			default:
				return R.string.eth_swap_stage_checking;
		}
	}

	static AlertDialog history(Context ctx, List<SwapJournal.Record> records,
			Runnable refresh) {
		LinearLayout rows = new LinearLayout(ctx);
		rows.setOrientation(LinearLayout.VERTICAL);
		int pad = (int) (16 * ctx.getResources().getDisplayMetrics().density);
		rows.setPadding(pad, pad / 2, pad, 0);
		if (records.isEmpty()) {
			TextView empty = new TextView(ctx);
			empty.setText(R.string.eth_swap_history_empty);
			rows.addView(empty);
		}
		for (SwapJournal.Record r : records) {
			rowText(ctx, rows, ctx.getString(R.string.eth_swap_record_line,
					amount(r.from, r.amountNative), r.to.symbol),
					ctx.getString(stageLabel(r.stage)));
		}
		AlertDialog d = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_swap_history)
				.setView(rows)
				.setPositiveButton(android.R.string.ok, null)
				.setNeutralButton(R.string.eth_swap_refresh,
						(x, w) -> refresh.run())
				.create();
		return d;
	}

	private static int length(EditText e) {
		Editable ed = e.getText();
		return ed == null ? 0 : ed.length();
	}

	static void wipe(@Nullable char[] c) {
		if (c != null) Arrays.fill(c, '\0');
	}
}
