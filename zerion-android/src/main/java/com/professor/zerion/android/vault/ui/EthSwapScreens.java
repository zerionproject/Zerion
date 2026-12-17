package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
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
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.swap.SwapAddress;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.SwapException;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.SwapPlan;
import com.professor.zerion.android.vault.wallet.swap.SwapQr;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorEndpoints;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthSwapScreens {

	interface Host {
		void scan(SwapChain chain);

		void track(Dialog dialog);

		void caseChecked(SwapChain chain, String entered);
	}

	interface FormHost extends Host {
		void quote(ThorSwapService.Request request);
	}

	interface BitcoinFormHost extends Host {
		void quote(String ethWalletId, SwapAsset to,
				@Nullable String outsideAddress, long amountSat,
				int toleranceBps);
	}

	interface OwnWallets {
		List<Choice> forAsset(ThorAsset asset);

		void missing(ThorAsset asset);
	}

	static final class Choice {

		final String id;
		final String name;

		Choice(String id, String name) {
			this.id = id;
			this.name = name;
		}
	}

	static final class Target {

		final SwapAsset asset;
		final String walletId;
		@Nullable
		final String outsideAddress;

		Target(SwapAsset asset, String walletId,
				@Nullable String outsideAddress) {
			this.asset = asset;
			this.walletId = walletId;
			this.outsideAddress = outsideAddress;
		}
	}

	static final class Form {

		final VaultSecureScreen screen;
		final Dialog dialog;
		final Receiver receiver;
		private long listRequest = NO_REQUEST;

		Form(VaultSecureScreen screen, Receiver receiver) {
			this.screen = screen;
			this.dialog = screen.dialog;
			this.receiver = receiver;
		}

		void asked(long request) {
			listRequest = request;
		}

		boolean asked(EthSwapViewModel.Destinations result) {
			return listRequest != NO_REQUEST
					&& result.request == listRequest;
		}

		void offered(@Nullable List<SwapAsset> assets) {
			receiver.offered(assets);
		}

		void scanned(SwapChain chain, String raw) {
			receiver.scanned(chain, raw);
		}
	}

	interface ReviewHost {
		void confirm(char[] credential, @Nullable char[] walletPassword);

		void cancelled();
	}

	interface SettingsHost {
		void save(ThorEndpoints next);
	}

	static final long NO_REQUEST = -1L;

	private EthSwapScreens() {
	}

	static boolean takesScan(@Nullable SwapChain asked, int resultCode,
			@Nullable String scanned, @Nullable Form form, boolean walletOpen) {
		return asked != null && resultCode == android.app.Activity.RESULT_OK
				&& scanned != null && form != null && form.dialog.isShowing()
				&& walletOpen;
	}

	static boolean takesList(@Nullable EthSwapViewModel.Destinations result,
			@Nullable Form form, boolean walletOpen) {
		return result != null && form != null && form.dialog.isShowing()
				&& walletOpen && form.asked(result);
	}

	static String listWallet(@Nullable String openBitcoinWalletId,
			List<VaultViewModel.SwapTarget> targets) {
		return openBitcoinWalletId != null ? openBitcoinWalletId
				: targets.get(0).id;
	}

	static boolean codeUnread(SwapPlan s) {
		SwapChain chain = s.to.chainInfo();
		return s.outside() && chain != null && chain.evm()
				&& !(chain == SwapChain.ETH && s.from.onEthereum());
	}

	static ThorAsset fromButton(int id) {
		if (id == R.id.eth_swap_from_btc) return ThorAsset.BTC;
		if (id == R.id.eth_swap_from_dai) return ThorAsset.DAI;
		if (id == R.id.eth_swap_from_usdt) return ThorAsset.USDT;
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
		return amount(asset, atomic, ThorAsset.THOR_DECIMALS);
	}

	static String amount(SwapAsset asset, BigInteger atomic, int decimals) {
		ThorAsset own = asset.own;
		if (own != null) return amount(own, atomic);
		BigDecimal value = new BigDecimal(atomic, ThorAsset.THOR_DECIMALS);
		if (decimals > 0 && decimals < ThorAsset.THOR_DECIMALS) {
			value = value.setScale(decimals, RoundingMode.DOWN);
		}
		return value.toPlainString() + " " + asset.symbol;
	}

	static String chainName(SwapAsset asset) {
		SwapChain chain = asset.chainInfo();
		return chain == null ? asset.chain : chain.display;
	}

	static String assetLabel(Context ctx, SwapAsset asset) {
		return ctx.getString(R.string.eth_swap_asset_on_chain, asset.symbol,
				chainName(asset));
	}

	static List<SwapAsset> appAssets() {
		List<SwapAsset> out = new ArrayList<>();
		for (ThorAsset a : ThorAsset.values()) out.add(SwapAsset.of(a));
		return out;
	}

	static List<SwapAsset> choices(@Nullable List<SwapAsset> offered,
			ThorAsset source) {
		List<SwapAsset> out = new ArrayList<>();
		for (SwapAsset a : offered == null ? appAssets() : offered) {
			if (a.own != source && a.supported() && !out.contains(a)) out.add(a);
		}
		return out;
	}

	static List<SwapAsset> filter(List<SwapAsset> assets, String text) {
		String wanted = text.trim().toLowerCase(Locale.ROOT);
		List<SwapAsset> out = new ArrayList<>();
		for (SwapAsset a : assets) {
			String all = (a.symbol + " " + chainName(a) + " " + a.chain + " "
					+ a.pool()).toLowerCase(Locale.ROOT);
			if (wanted.isEmpty() || all.contains(wanted)) out.add(a);
		}
		return out;
	}

	static final class Receiver {

		private final Context ctx;
		private final Context dialogs;
		private final Supplier<ThorAsset> source;
		private final OwnWallets wallets;
		private final boolean keepsRecord;
		private final Host host;
		private final MaterialButton assetButton;
		private final TextView assetId;
		private final TextView note;
		private final MaterialButtonToggleGroup where;
		private final MaterialButton ownButton;
		private final MaterialButton intoWallet;
		private final View outsideBox;
		private final TextInputLayout addressLayout;
		private final TextInputEditText address;
		@Nullable
		private List<SwapAsset> offered;
		private SwapAsset asset;
		private String ethTarget;
		private String bitcoinTarget = "";
		private boolean quiet;

		Receiver(Context ctx, Context dialogs, View form,
				Supplier<ThorAsset> source, OwnWallets wallets,
				boolean keepsRecord, SwapAsset first, String ethTarget,
				Host host) {
			this.ctx = ctx;
			this.dialogs = dialogs;
			this.source = source;
			this.wallets = wallets;
			this.keepsRecord = keepsRecord;
			this.host = host;
			this.asset = first;
			this.ethTarget = ethTarget;
			assetButton = form.findViewById(R.id.eth_swap_to_asset);
			assetId = form.findViewById(R.id.eth_swap_to_asset_id);
			note = form.findViewById(R.id.eth_swap_assets_note);
			where = form.findViewById(R.id.eth_swap_where_group);
			ownButton = form.findViewById(R.id.eth_swap_where_own);
			intoWallet = form.findViewById(R.id.eth_swap_to_wallet);
			outsideBox = form.findViewById(R.id.eth_swap_outside_box);
			addressLayout = form.findViewById(R.id.eth_swap_til_address);
			address = form.findViewById(R.id.eth_swap_address);
			address.setSaveEnabled(false);
			where.check(first.own == null ? R.id.eth_swap_where_outside
					: R.id.eth_swap_where_own);
			where.addOnButtonCheckedListener((g, id, checked) -> {
				if (!checked) return;
				render();
				if (!quiet && id == R.id.eth_swap_where_own) needWallet();
			});
			assetButton.setOnClickListener(v -> pick());
			intoWallet.setOnClickListener(v -> chooseWallet());
			form.findViewById(R.id.eth_swap_address_paste)
					.setOnClickListener(v -> paste());
			form.findViewById(R.id.eth_swap_address_scan).setOnClickListener(v -> {
				SwapChain chain = asset.chainInfo();
				if (chain != null) this.host.scan(chain);
			});
			render();
		}

		SwapAsset asset() {
			return asset;
		}

		boolean outside() {
			return asset.own == null || where.getCheckedButtonId()
					== R.id.eth_swap_where_outside;
		}

		List<SwapAsset> choices() {
			return EthSwapScreens.choices(offered, source.get());
		}

		void offered(@Nullable List<SwapAsset> assets) {
			if (assets == null) {
				note.setText(R.string.eth_swap_assets_failed);
				return;
			}
			offered = new ArrayList<>(assets);
			List<SwapAsset> list = choices();
			note.setText(ctx.getString(R.string.eth_swap_assets_ready,
					list.size()));
			if (!list.contains(asset) && !list.isEmpty()) select(list.get(0));
		}

		void sourceChanged() {
			if (asset.own != source.get()) return;
			List<SwapAsset> list = choices();
			if (!list.isEmpty()) select(list.get(0));
		}

		void select(SwapAsset next) {
			boolean chainChanged = next.chainInfo() != asset.chainInfo();
			boolean hadNoWallet = asset.own == null;
			asset = next;
			if (chainChanged) {
				address.setText("");
				addressLayout.setError(null);
			}
			quiet = true;
			try {
				if (next.own == null) {
					where.check(R.id.eth_swap_where_outside);
				} else if (hadNoWallet) {
					where.check(R.id.eth_swap_where_own);
				}
			} finally {
				quiet = false;
			}
			render();
		}

		private void needWallet() {
			ThorAsset own = asset.own;
			if (own == ThorAsset.BTC && !outside()
					&& wallets.forAsset(own).isEmpty()) {
				wallets.missing(own);
			}
		}

		@Nullable
		private Choice picked(ThorAsset holder) {
			String id = holder == ThorAsset.BTC ? bitcoinTarget : ethTarget;
			for (Choice c : wallets.forAsset(holder)) {
				if (c.id.equals(id)) return c;
			}
			return null;
		}

		void render() {
			assetButton.setText(assetLabel(ctx, asset));
			if (asset.isToken()) {
				assetId.setText(asset.pool());
				assetId.setVisibility(View.VISIBLE);
			} else {
				assetId.setVisibility(View.GONE);
			}
			ThorAsset own = asset.own;
			ownButton.setEnabled(own != null);
			boolean outside = outside();
			outsideBox.setVisibility(outside ? View.VISIBLE : View.GONE);
			addressLayout.setHint(ctx.getString(R.string.eth_swap_address_hint,
					chainName(asset)));
			if (outside || own == null) {
				Choice keeper = keepsRecord ? picked(ThorAsset.ETH) : null;
				intoWallet.setVisibility(keepsRecord ? View.VISIBLE : View.GONE);
				intoWallet.setText(keeper == null
						? ctx.getString(R.string.eth_swap_pick_wallet)
						: ctx.getString(R.string.eth_swap_kept_in_wallet,
						keeper.name));
				return;
			}
			intoWallet.setVisibility(View.VISIBLE);
			Choice c = picked(own);
			if (c != null) {
				intoWallet.setText(ctx.getString(R.string.eth_swap_into_wallet,
						c.name));
			} else {
				intoWallet.setText(own == ThorAsset.BTC
						? R.string.eth_swap_pick_bitcoin_wallet
						: R.string.eth_swap_pick_wallet);
			}
		}

		private void chooseWallet() {
			ThorAsset own = asset.own;
			boolean outside = outside() || own == null;
			ThorAsset holder = outside || own == null ? ThorAsset.ETH : own;
			List<Choice> list = wallets.forAsset(holder);
			if (list.isEmpty()) {
				if (holder.isToken()) {
					Toast.makeText(ctx, R.string.eth_swap_no_wallet_shows,
							Toast.LENGTH_LONG).show();
				} else {
					wallets.missing(holder);
				}
				return;
			}
			String[] names = new String[list.size()];
			for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
			host.track(new SecureAlertDialogBuilder(dialogs)
					.protectSecrets()
					.setTitle(outside ? R.string.eth_swap_choose_keeper
							: holder == ThorAsset.BTC
							? R.string.eth_swap_choose_bitcoin_wallet
							: R.string.eth_swap_choose_wallet)
					.setItems(names, (d, which) -> {
						if (holder == ThorAsset.BTC) {
							bitcoinTarget = list.get(which).id;
						} else {
							ethTarget = list.get(which).id;
						}
						render();
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show());
		}

		private void paste() {
			ClipboardManager cm = (ClipboardManager) ctx.getSystemService(
					Context.CLIPBOARD_SERVICE);
			ClipData clip = cm == null ? null : cm.getPrimaryClip();
			CharSequence text = clip == null || clip.getItemCount() == 0 ? null
					: clip.getItemAt(0).coerceToText(ctx);
			String value = text == null ? "" : text.toString().trim();
			if (value.isEmpty()) {
				Toast.makeText(ctx, R.string.eth_clipboard_empty,
						Toast.LENGTH_LONG).show();
				return;
			}
			SwapChain chain = asset.chainInfo();
			if (chain == null || !outside()) return;
			read(chain, value, R.string.eth_swap_paste_needs_tag,
					R.string.eth_swap_paste_not_address);
		}

		void scanned(SwapChain chain, String raw) {
			if (asset.chainInfo() != chain || !outside()) return;
			read(chain, raw, R.string.eth_swap_scan_needs_tag,
					R.string.eth_swap_scan_not_address);
		}

		private void read(SwapChain chain, String raw, @StringRes int needsTag,
				@StringRes int notAddress) {
			SwapQr.Result r = SwapQr.read(chain, raw);
			String found = r.address;
			if (r.kind == SwapQr.Kind.ADDRESS && found != null) {
				addressLayout.setError(null);
				address.setText(found);
				return;
			}
			Toast.makeText(ctx, r.kind == SwapQr.Kind.NEEDS_TAG
					? ctx.getString(needsTag)
					: ctx.getString(notAddress, chain.display),
					Toast.LENGTH_LONG).show();
		}

		void checked(Target t, Runnable go) {
			String entered = t.outsideAddress;
			SwapChain chain = t.asset.chainInfo();
			if (entered == null || chain == null
					|| !ThorSwapService.needsCaseCheck(chain, entered)) {
				go.run();
				return;
			}
			EthAddress a = EthAddress.tryParse(entered);
			if (a == null) return;
			host.track(EthSendReviewDialog.confirmNoChecksum(dialogs, a, () -> {
				host.caseChecked(chain, entered);
				go.run();
			}));
		}

		private void pick() {
			List<SwapAsset> list = choices();
			View v = LayoutInflater.from(dialogs).inflate(
					R.layout.eth_swap_asset_picker, null, false);
			LinearLayout rows = v.findViewById(R.id.eth_swap_asset_list);
			View empty = v.findViewById(R.id.eth_swap_filter_empty);
			EditText filter = v.findViewById(R.id.eth_swap_filter);
			filter.setSaveEnabled(false);
			AlertDialog d = new SecureAlertDialogBuilder(dialogs)
					.protectSecrets()
					.setTitle(R.string.eth_swap_choose_asset)
					.setView(v)
					.setNegativeButton(android.R.string.cancel, null)
					.create();
			host.track(d);
			Consumer<String> fill = text -> {
				rows.removeAllViews();
				List<SwapAsset> shown = EthSwapScreens.filter(list, text);
				empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
				for (SwapAsset a : shown) {
					View row = LayoutInflater.from(dialogs).inflate(
							R.layout.eth_swap_asset_row, rows, false);
					((TextView) row.findViewById(R.id.eth_swap_asset_name))
							.setText(assetLabel(ctx, a));
					if (a.isToken()) {
						TextView id = row.findViewById(R.id.eth_swap_asset_id);
						id.setText(a.pool());
						id.setVisibility(View.VISIBLE);
					}
					row.setOnClickListener(x -> {
						d.dismiss();
						select(a);
						needWallet();
					});
					rows.addView(row);
				}
			};
			filter.addTextChangedListener(new TextWatcher() {
				@Override
				public void beforeTextChanged(CharSequence s, int start,
						int count, int after) {
				}

				@Override
				public void onTextChanged(CharSequence s, int start, int before,
						int count) {
				}

				@Override
				public void afterTextChanged(Editable s) {
					fill.accept(s.toString());
				}
			});
			fill.accept("");
			d.show();
		}

		@Nullable
		Target target() {
			ThorAsset own = asset.own;
			if (own == source.get()) {
				Toast.makeText(ctx, R.string.eth_swap_same_asset,
						Toast.LENGTH_LONG).show();
				return null;
			}
			SwapChain chain = asset.chainInfo();
			if (chain == null) return null;
			if (own == null || outside()) {
				addressLayout.setError(null);
				Editable e = address.getText();
				String entered = e == null ? "" : e.toString().trim();
				try {
					SwapAddress.check(chain, entered);
				} catch (SwapException invalid) {
					addressLayout.setError(invalid.reason()
							== SwapException.Reason.DESTINATION_NETWORK
							? ctx.getString(
							R.string.eth_swap_error_destination_network)
							: ctx.getString(R.string.eth_swap_address_invalid,
							chain.display));
					return null;
				}
				if (!keepsRecord) return new Target(asset, "", entered);
				Choice keeper = picked(ThorAsset.ETH);
				if (keeper == null) {
					chooseWallet();
					return null;
				}
				return new Target(asset, keeper.id, entered);
			}
			Choice c = picked(own);
			if (c == null) {
				chooseWallet();
				return null;
			}
			return new Target(asset, c.id, null);
		}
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

	static Form openForm(Context ctx, String walletId,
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
		MaterialButtonToggleGroup tolerance =
				form.findViewById(R.id.eth_swap_tolerance_group);
		TextView available = form.findViewById(R.id.eth_swap_available);
		TextInputLayout amountLayout = form.findViewById(R.id.eth_swap_til_amount);
		TextInputEditText amount = form.findViewById(R.id.eth_swap_amount);
		boolean dai = shown.contains(WalletBalanceCache.Asset.DAI);
		boolean usdt = shown.contains(WalletBalanceCache.Asset.USDT);
		form.findViewById(R.id.eth_swap_from_dai).setVisibility(
				dai ? View.VISIBLE : View.GONE);
		form.findViewById(R.id.eth_swap_from_usdt).setVisibility(
				usdt ? View.VISIBLE : View.GONE);
		from.check(R.id.eth_swap_from_eth);
		tolerance.check(R.id.eth_swap_tolerance_100);
		OwnWallets own = new OwnWallets() {
			@Override
			public List<Choice> forAsset(ThorAsset asset) {
				List<Choice> out = new ArrayList<>();
				if (asset == ThorAsset.BTC) {
					for (EthViewModel.WalletItem w : bitcoinWallets.get()) {
						out.add(new Choice(w.id, w.name));
					}
					return out;
				}
				List<EthViewModel.WalletItem> all = wallets.get();
				for (EthViewModel.WalletItem w : all) {
					if (asset.ethAsset == WalletBalanceCache.Asset.ETH
							|| (asset.ethAsset != null && shownIn(walletId,
							shown, all, w.id).contains(asset.ethAsset))) {
						out.add(new Choice(w.id, w.name));
					}
				}
				return out;
			}

			@Override
			public void missing(ThorAsset asset) {
				if (asset == ThorAsset.BTC) needBitcoin.run();
			}
		};
		Receiver receiver = new Receiver(ctx, screen.dialog.getContext(), form,
				() -> fromButton(from.getCheckedButtonId()), own, false,
				SwapAsset.of(usdt ? ThorAsset.USDT : dai ? ThorAsset.DAI
						: ThorAsset.BTC), walletId, host);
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
			if (!checked) return;
			showAsset.run();
			receiver.sourceChanged();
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
			Editable e = amount.getText();
			BigInteger value = parse(a, e == null ? "" : e.toString());
			if (value == null || a.roundDown(value).signum() <= 0) {
				amountLayout.setError(ctx.getString(R.string.eth_error_amount));
				return;
			}
			Target t = receiver.target();
			if (t == null) return;
			int bps = tolerance(tolerance.getCheckedButtonId());
			String outside = t.outsideAddress;
			receiver.checked(t, () -> host.quote(outside != null
					? ThorSwapService.Request.outside(walletId, a, value, t.asset,
					bps, outside)
					: ThorSwapService.Request.own(walletId, a, value, t.walletId,
					t.asset, bps)));
		});
		return new Form(screen, receiver);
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

	static Form openBitcoinForm(Context ctx,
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
		MaterialButtonToggleGroup tolerance =
				form.findViewById(R.id.eth_swap_tolerance_group);
		TextView available = form.findViewById(R.id.eth_swap_available);
		TextInputLayout amountLayout = form.findViewById(R.id.eth_swap_til_amount);
		TextInputEditText amount = form.findViewById(R.id.eth_swap_amount);
		form.findViewById(R.id.eth_swap_from_eth).setVisibility(View.GONE);
		form.findViewById(R.id.eth_swap_from_dai).setVisibility(View.GONE);
		form.findViewById(R.id.eth_swap_from_usdt).setVisibility(View.GONE);
		form.findViewById(R.id.eth_swap_from_btc).setVisibility(View.VISIBLE);
		from.check(R.id.eth_swap_from_btc);
		tolerance.check(R.id.eth_swap_tolerance_100);
		available.setText(balanceSat == null
				? ctx.getString(R.string.eth_amount_unknown, ThorAsset.BTC.symbol)
				: ctx.getString(R.string.eth_send_available,
				amount(ThorAsset.BTC, BigInteger.valueOf(balanceSat))));
		amountLayout.setSuffixText(ThorAsset.BTC.symbol);
		OwnWallets own = new OwnWallets() {
			@Override
			public List<Choice> forAsset(ThorAsset asset) {
				List<Choice> out = new ArrayList<>();
				if (asset.ethAsset == null) return out;
				for (VaultViewModel.SwapTarget t : targets) {
					if (asset.ethAsset == WalletBalanceCache.Asset.ETH
							|| t.shown.contains(asset.ethAsset)) {
						out.add(new Choice(t.id, t.name));
					}
				}
				return out;
			}

			@Override
			public void missing(ThorAsset asset) {
			}
		};
		Receiver receiver = new Receiver(ctx, screen.dialog.getContext(), form,
				() -> ThorAsset.BTC, own, true, SwapAsset.of(ThorAsset.ETH),
				targets.get(0).id, host);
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
			Target t = receiver.target();
			if (t == null) return;
			long sat = value.longValueExact();
			int bps = tolerance(tolerance.getCheckedButtonId());
			receiver.checked(t, () -> host.quote(t.walletId, t.asset,
					t.outsideAddress, sat, bps));
		});
		return new Form(screen, receiver);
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

	private static String zerionFee(Context ctx, SwapPlan s, BigInteger fee) {
		return s.affiliate == null
				? ctx.getString(R.string.eth_swap_review_fee_none)
				: amount(s.to, fee) + " (" + percent(ctx, s.affiliate.bps) + ")";
	}

	private static void fillDestination(Context ctx, View content, SwapPlan s,
			int decimals) {
		((TextView) content.findViewById(R.id.eth_swap_review_receive)).setText(
				amount(s.to, s.expectedOut(), decimals));
		((TextView) content.findViewById(R.id.eth_swap_review_asset)).setText(
				assetLabel(ctx, s.to));
		if (s.to.isToken()) {
			TextView pool = content.findViewById(R.id.eth_swap_review_pool);
			pool.setText(s.to.pool());
			pool.setVisibility(View.VISIBLE);
		}
		((TextView) content.findViewById(R.id.eth_swap_review_destination))
				.setText(s.destination);
		if (s.outside()) {
			((TextView) content.findViewById(
					R.id.eth_swap_review_destination_label)).setText(
					R.string.eth_swap_review_to_outside);
			content.findViewById(R.id.eth_swap_review_outside)
					.setVisibility(View.VISIBLE);
		}
		if (codeUnread(s)) {
			content.findViewById(R.id.eth_swap_review_contract_note)
					.setVisibility(View.VISIBLE);
		}
	}

	private static String route(Context ctx, SwapPlan s) {
		return s.to.isRune()
				? ctx.getString(R.string.eth_swap_review_route_pool,
				s.from.pool())
				: ctx.getString(R.string.eth_swap_review_route_pools,
				s.from.pool(), s.to.pool());
	}

	private static void fillReview(Context ctx, View content,
			ThorSwapService.Review r) {
		SwapPlan s = r.swap;
		((TextView) content.findViewById(R.id.eth_swap_review_pay)).setText(
				amount(s.from, s.amountNative));
		fillDestination(ctx, content, s, r.checked.shownDecimals);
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
				amount(s.to, s.minimumOut(), r.checked.shownDecimals));
		row(ctx, rows, R.string.eth_swap_review_fee_liquidity,
				amount(s.to, r.liquidityFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_outbound,
				amount(s.to, r.outboundFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_zerion,
				zerionFee(ctx, s, r.affiliateFee()));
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
				route(ctx, s));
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
		fillDestination(ctx, content, s, b.checked.shownDecimals);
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
				amount(s.to, s.minimumOut(), b.checked.shownDecimals));
		row(ctx, rows, R.string.eth_swap_review_fee_liquidity,
				amount(s.to, b.liquidityFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_outbound,
				amount(s.to, b.outboundFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_zerion,
				zerionFee(ctx, s, b.affiliateFee()));
		row(ctx, rows, R.string.eth_swap_review_fee_swap_total,
				percent(ctx, b.totalBps()));
		row(ctx, rows, R.string.eth_swap_review_btc_fee,
				ctx.getString(R.string.eth_swap_review_btc_fee_value,
						amount(ThorAsset.BTC, BigInteger.valueOf(r.feeSat)),
						BigDecimal.valueOf(r.feeRateSatPerVb)
								.setScale(1, RoundingMode.DOWN)
								.stripTrailingZeros().toPlainString()));
		row(ctx, rows, R.string.eth_swap_review_route,
				route(ctx, s));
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

	@StringRes
	static int stageLabel(SwapJournal.Record r) {
		return r.outside() && r.stage == SwapJournal.Stage.COMPLETED
				? R.string.eth_swap_stage_paid_out : stageLabel(r.stage);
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
					amount(r.from, r.amountNative), r.to.own != null
					? r.to.symbol : assetLabel(ctx, r.to)),
					ctx.getString(stageLabel(r)));
			if (r.outside()) {
				TextView to = (TextView) LayoutInflater.from(ctx).inflate(
						R.layout.eth_swap_record_address, rows, false);
				to.setText(r.destination);
				rows.addView(to);
			}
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
