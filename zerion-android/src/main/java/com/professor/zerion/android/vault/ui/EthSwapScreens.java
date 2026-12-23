package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.util.SecureClipboard;
import com.professor.zerion.android.vault.wallet.FiatText;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;
import com.professor.zerion.android.vault.wallet.btc.FiatDisplay;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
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
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthSwapScreens {

	interface Host {
		void scan(SwapChain chain);

		void track(Dialog dialog);

		void caseChecked(SwapChain chain, String entered);

		long checkWallet(String walletId, @Nullable char[] password);

		default boolean walletPasswordThrottled(String walletId) {
			return false;
		}

		void dropChecked(ThorSwapService.CheckedWallet wallet);

		default long preview(ThorAsset from, BigInteger amount, SwapAsset to) {
			return NO_REQUEST;
		}

		default void history() {
		}
	}

	interface FormHost extends Host {
		void quote(ThorSwapService.Request request);
	}

	interface BitcoinFormHost extends Host {
		void quote(String ethWalletId, SwapAsset to,
				@Nullable String outsideAddress,
				@Nullable ThorSwapService.CheckedWallet checked, long amountSat,
				int toleranceBps);
	}

	interface OwnWallets {
		List<Choice> forAsset(ThorAsset asset);

		void missing(ThorAsset asset);
	}

	interface Valuer {
		@Nullable
		String value(ThorAsset asset, BigInteger atomic);
	}

	interface Balances {
		@Nullable
		BigInteger of(ThorAsset asset);
	}

	interface Prices {
		@Nullable
		BigDecimal price(ThorAsset asset);

		String currency();
	}

	interface MaxAsk {
		long ask();
	}

	static final class Choice {

		final String id;
		final String name;
		final boolean hasPassword;

		Choice(String id, String name) {
			this(id, name, true);
		}

		Choice(String id, String name, boolean hasPassword) {
			this.id = id;
			this.name = name;
			this.hasPassword = hasPassword;
		}
	}

	static final class Target {

		final SwapAsset asset;
		final String walletId;
		@Nullable
		final String outsideAddress;
		@Nullable
		final ThorSwapService.CheckedWallet checked;

		Target(SwapAsset asset, String walletId,
				@Nullable String outsideAddress) {
			this(asset, walletId, outsideAddress, null);
		}

		Target(SwapAsset asset, String walletId,
				@Nullable String outsideAddress,
				@Nullable ThorSwapService.CheckedWallet checked) {
			this.asset = asset;
			this.walletId = walletId;
			this.outsideAddress = outsideAddress;
			this.checked = checked;
		}
	}

	enum Missing {
		NOTHING,
		AMOUNT,
		FUNDS,
		RECIPIENT,
		ADDRESS
	}

	static Missing missing(boolean typed, @Nullable BigInteger amount,
			@Nullable BigInteger have, boolean outside, boolean recipientSet) {
		if (!typed) return Missing.AMOUNT;
		if (amount != null && have != null && amount.compareTo(have) > 0) {
			return Missing.FUNDS;
		}
		if (!recipientSet) return outside ? Missing.ADDRESS : Missing.RECIPIENT;
		return Missing.NOTHING;
	}

	static String reviewLabel(Context ctx, Missing missing, String symbol) {
		switch (missing) {
			case AMOUNT:
				return ctx.getString(R.string.eth_sw9_enter_amount);
			case FUNDS:
				return ctx.getString(R.string.eth_sw9_not_enough, symbol);
			case RECIPIENT:
				return ctx.getString(R.string.eth_sw9_choose_recipient);
			case ADDRESS:
				return ctx.getString(R.string.eth_sw9_enter_address);
			default:
				return ctx.getString(R.string.eth_swf_review);
		}
	}

	@Nullable
	static String timeText(Context ctx, long seconds) {
		if (seconds <= 0) return null;
		if (seconds < 60) return ctx.getString(R.string.eth_sw9_time_short);
		return ctx.getString(R.string.eth_sw9_time_minutes,
				EthSwapPreviewer.minutes(seconds));
	}

	@Nullable
	static String receiveFiat(ThorSwapService.Preview p,
			@Nullable Prices prices) {
		if (prices == null) return null;
		ThorAsset own = p.to.own;
		BigDecimal v = EthSwapPreviewer.value(p,
				own == null ? null : prices.price(own), prices.price(p.from));
		return v == null ? null : FiatText.about(v, prices.currency());
	}

	static String plain(String amount, String symbol) {
		String tail = " " + symbol;
		return amount.endsWith(tail)
				? amount.substring(0, amount.length() - tail.length()) : amount;
	}

	static final class Fit {

		static final float SMALLEST = 0.5f;

		private Fit() {
		}

		static float scale(float textWidth, float room) {
			if (textWidth <= 0f || room <= 0f || textWidth <= room) return 1f;
			return Math.max(SMALLEST, room / textWidth);
		}

		static void attach(TextView view) {
			float full = view.getTextSize();
			Runnable fit = () -> {
				int room = view.getWidth() - view.getCompoundPaddingLeft()
						- view.getCompoundPaddingRight();
				if (room <= 0) return;
				TextPaint paint = new TextPaint(view.getPaint());
				paint.setTextSize(full);
				float size = full * scale(paint.measureText(
						view.getText().toString()), room);
				if (Math.abs(size - view.getTextSize()) >= 0.5f) {
					view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
				}
			};
			view.addTextChangedListener(after(fit));
			view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
				if (r - l != or - ol) v.post(fit);
			});
		}
	}

	static final class Form {

		final VaultSecureScreen screen;
		final Dialog dialog;
		final Receiver receiver;
		final Payer payer;
		final MaterialButton review;
		private final Context ctx;
		private final Handler handler = new Handler(Looper.getMainLooper());
		private final EthSwapPreviewer previewer;
		private final TextView rate;
		private final View timeRow;
		private final TextView time;
		private final View direction;
		private final View flip;
		private long listRequest = NO_REQUEST;
		@Nullable
		private Prices prices;
		private BooleanSupplier front;
		private final EthInline.Button reviewProgress;
		private final EthInline inline;
		private String entered = "";
		private boolean quoteShown;
		private Runnable edited = () -> {
		};

		Form(Context ctx, VaultSecureScreen screen, Receiver receiver,
				Payer payer, Host host, @Nullable String walletName) {
			this.ctx = ctx;
			this.screen = screen;
			this.dialog = screen.dialog;
			this.receiver = receiver;
			this.payer = payer;
			View root = screen.root;
			review = root.findViewById(R.id.eth_swap_review);
			reviewProgress = new EthInline.Button(review);
			inline = EthInline.in(root);
			rate = root.findViewById(R.id.eth_swap_rate);
			timeRow = root.findViewById(R.id.eth_swap_time_row);
			time = root.findViewById(R.id.eth_swap_time);
			Fit.attach(root.findViewById(R.id.eth_swap_title));
			direction = root.findViewById(R.id.eth_swap_direction);
			flip = root.findViewById(R.id.eth_swap_flip);
			flip.setOnClickListener(v -> flip());
			front = root::hasWindowFocus;
			previewer = new EthSwapPreviewer(new EthSwapPreviewer.Clock() {
				@Override
				public void later(Runnable task, long delayMs) {
					handler.postDelayed(task, delayMs);
				}

				@Override
				public void forget(Runnable task) {
					handler.removeCallbacks(task);
				}
			}, new EthSwapPreviewer.Source() {
				@Override
				public long ask(EthSwapPreviewer.Key key) {
					return dialog.isShowing()
							? host.preview(key.from, key.amount, key.to)
							: NO_REQUEST;
				}

				@Override
				public boolean inFront() {
					return dialog.isShowing() && front.getAsBoolean();
				}
			}, this::renderPreview);
			root.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
				if (focused) cameToFront();
			});
			receiver.onRetry(previewer::retry);
			payer.onChange(this::changed, receiver::sourceChanged);
			receiver.onChange(this::changed);
			root.findViewById(R.id.eth_swap_close).setOnClickListener(
					v -> dialog.dismiss());
			root.findViewById(R.id.eth_swap_history).setOnClickListener(
					v -> host.history());
			boolean named = walletName != null && !walletName.isEmpty();
			root.findViewById(R.id.eth_swap_from_row).setVisibility(
					named ? View.VISIBLE : View.GONE);
			((TextView) root.findViewById(R.id.eth_swap_from_wallet)).setText(
					named ? walletName : "");
			changed();
			renderPreview();
		}

		void onEdited(Runnable next) {
			edited = next;
		}

		boolean quoteShown() {
			return quoteShown;
		}

		boolean quoteRunning() {
			return reviewProgress.running();
		}

		CharSequence quoteMessage() {
			return inline.failed() ? inline.message() : "";
		}

		void quoting(CharSequence label) {
			quoteShown = true;
			entered = entered();
			inline.hide();
			reviewProgress.start(label, null, true);
		}

		void quoteIdle() {
			quoteShown = false;
			inline.hide();
			if (reviewProgress.running()) {
				reviewProgress.stop();
				renderReview();
			}
		}

		void quoteFailed(CharSequence message, boolean retry,
				@Nullable CharSequence linkLabel, @Nullable Runnable link) {
			quoteShown = true;
			entered = entered();
			if (reviewProgress.running()) {
				reviewProgress.stop();
				renderReview();
			}
			inline.failed(message, retry ? review::performClick : null,
					linkLabel, link);
		}

		private String entered() {
			return payer.asset().name() + '|' + payer.amount() + '|'
					+ payer.tolerance() + '|' + receiver.asset().pool() + '|'
					+ receiver.recipientKey();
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
			renderFlip();
		}

		List<SwapAsset> listed() {
			return receiver.choices();
		}

		void scanned(SwapChain chain, String raw) {
			receiver.scanned(chain, raw);
		}

		void values(@Nullable Valuer valuer) {
			payer.values(valuer);
		}

		boolean canFlip() {
			ThorAsset back = receiver.asset().own;
			return back != null && payer.assets().contains(back)
					&& receiver.takesHere(payer.asset(), back);
		}

		void flip() {
			ThorAsset back = receiver.asset().own;
			if (back == null || !canFlip()) return;
			ThorAsset paid = payer.asset();
			receiver.receiveHere(paid);
			payer.startOver(back);
		}

		private void renderFlip() {
			boolean can = canFlip();
			flip.setVisibility(can ? View.VISIBLE : View.GONE);
			direction.setVisibility(can ? View.INVISIBLE : View.VISIBLE);
		}

		void prices(@Nullable Prices next) {
			BigInteger before = payer.amount();
			prices = next;
			payer.prices(next);
			if (!Objects.equals(before, payer.amount())) changed();
			renderPreview();
		}

		void balances(Balances next) {
			payer.balances(next);
		}

		void maxEth(@Nullable MaxAsk ask) {
			payer.maxEth(ask);
		}

		void maxResult(long request, @Nullable BigInteger amount,
				@StringRes int message) {
			payer.maxResult(request, amount, message);
		}

		boolean walletChecked(EthSwapViewModel.WalletCheck result) {
			return receiver.walletChecked(result);
		}

		boolean previewed(EthSwapViewModel.Previewed result) {
			return previewer.answered(result.ticket, result.preview,
					result.error);
		}

		EthSwapPreviewer.State previewState() {
			return previewer.state();
		}

		void frontWhen(BooleanSupplier next) {
			front = next;
		}

		void cameToFront() {
			if (dialog.isShowing() && front.getAsBoolean()) {
				previewer.cameToFront();
			}
		}

		void forget() {
			receiver.forgetCheck();
			previewer.close();
		}

		@Nullable
		private EthSwapPreviewer.Key key() {
			ThorAsset from = payer.asset();
			SwapAsset to = receiver.asset();
			BigInteger typed = payer.amount();
			if (typed == null || to.own == from || !to.supported()) return null;
			BigInteger rounded = from.roundDown(typed);
			return rounded.signum() <= 0 ? null
					: new EthSwapPreviewer.Key(from, to, rounded);
		}

		private void changed() {
			if (quoteShown && !entered.equals(entered())) {
				quoteIdle();
				edited.run();
			}
			if (!reviewProgress.running()) renderReview();
			renderFlip();
			previewer.want(key());
		}

		private void renderReview() {
			Missing missing = missing(payer.hasAmount(), payer.amount(),
					payer.have(), receiver.outside(), receiver.recipientSet());
			review.setEnabled(missing == Missing.NOTHING);
			review.setText(reviewLabel(ctx, missing, payer.asset().symbol));
		}

		private void renderPreview() {
			ThorSwapService.Preview p = previewer.answer();
			receiver.preview(previewer.state(), p, prices);
			boolean priced = p != null && !p.tooSmall;
			String took = priced ? timeText(ctx, p.totalSwapSeconds) : null;
			if (priced) {
				rate.setText(ctx.getString(R.string.eth_sw9_rate, p.from.symbol,
						EthSwapPreviewer.rate(p.amount1e8, p.expectedOut1e8),
						p.to.symbol));
			}
			rate.setVisibility(priced ? View.VISIBLE : View.GONE);
			time.setText(took == null ? "" : took);
			timeRow.setVisibility(took == null ? View.GONE : View.VISIBLE);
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
	static final int BADGE_LETTERS = 4;
	static final String ABOUT = FiatText.ABOUT;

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

	static int tolerance(int id) {
		if (id == R.id.eth_swap_tolerance_50) return 50;
		if (id == R.id.eth_swap_tolerance_200) return 200;
		if (id == R.id.eth_swap_tolerance_300) return 300;
		return ThorSwapService.DEFAULT_TOLERANCE;
	}

	static int toleranceButton(int bps) {
		if (bps == 50) return R.id.eth_swap_tolerance_50;
		if (bps == 200) return R.id.eth_swap_tolerance_200;
		if (bps == 300) return R.id.eth_swap_tolerance_300;
		return R.id.eth_swap_tolerance_100;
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

	static String badgeCode(String symbol) {
		String code = symbol.trim().toUpperCase(Locale.ROOT);
		return code.length() <= BADGE_LETTERS ? code
				: code.substring(0, BADGE_LETTERS);
	}

	static void badge(TextView badge, String symbol) {
		badge.setText(badgeCode(symbol));
	}

	@Nullable
	static String value(@Nullable EthPrice.Rates rates, String currency,
			ThorAsset asset, BigInteger atomic) {
		WalletBalanceCache.Asset a = asset.ethAsset;
		if (rates == null || a == null
				|| rates.fiatValue(a, atomic, currency) == null) {
			return null;
		}
		return EthText.fiatLine(rates, a, atomic, currency);
	}

	@Nullable
	static String value(@Nullable BtcPrice.Rates rates, String currency,
			BigInteger sat) {
		if (rates == null || !FiatDisplay.hasPrice(rates, currency)
				|| sat.signum() < 0 || sat.bitLength() > 62) {
			return null;
		}
		return FiatText.about(new BigDecimal(sat).movePointLeft(8).multiply(
				BigDecimal.valueOf(rates.get(currency))), currency);
	}

	@Nullable
	static Prices bitcoinPrices(@Nullable BtcPrice.Rates fresh,
			String currency) {
		BigDecimal price = fresh == null ? null
				: AmountRow.price(fresh.get(currency));
		if (price == null) return null;
		return new Prices() {
			@Nullable
			@Override
			public BigDecimal price(ThorAsset asset) {
				return asset == ThorAsset.BTC ? price : null;
			}

			@Override
			public String currency() {
				return currency;
			}
		};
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
					+ EthSwapNames.standard(a) + " " + a.pool())
					.toLowerCase(Locale.ROOT);
			if (wanted.isEmpty() || all.contains(wanted)) out.add(a);
		}
		return out;
	}

	private static View assetRow(Context ctx, Context dialogs, ViewGroup rows,
			SwapAsset a, List<SwapAsset> listed) {
		View row = LayoutInflater.from(dialogs).inflate(
				R.layout.eth_swap_asset_row, rows, false);
		EthSwapNames.show(row.findViewById(R.id.eth_swap_asset_badge),
				row.findViewById(R.id.eth_swap_asset_name),
				row.findViewById(R.id.eth_swap_asset_tags), a);
		if (EthSwapNames.showsId(a)) {
			TextView id = row.findViewById(R.id.eth_swap_asset_id);
			id.setText(EthSwapNames.contractLine(a, listed));
			id.setVisibility(View.VISIBLE);
		}
		row.setContentDescription(EthSwapNames.spoken(ctx, a));
		return row;
	}

	static final class Picker {

		final VaultSecureScreen screen;
		private final Runnable fill;

		private Picker(VaultSecureScreen screen, Runnable fill) {
			this.screen = screen;
			this.fill = fill;
		}

		void refresh() {
			if (screen.dialog.isShowing()) fill.run();
		}
	}

	static Picker openPicker(Context ctx, @StringRes int title, boolean search,
			Supplier<List<SwapAsset>> assets, Supplier<Integer> status,
			Consumer<SwapAsset> picked) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.eth_swap_asset_picker);
		View v = screen.root;
		Context themed = screen.dialog.getContext();
		((TextView) v.findViewById(R.id.eth_swap_picker_title)).setText(title);
		v.findViewById(R.id.eth_swap_til_filter).setVisibility(
				search ? View.VISIBLE : View.GONE);
		LinearLayout rows = v.findViewById(R.id.eth_swap_asset_list);
		View empty = v.findViewById(R.id.eth_swap_filter_empty);
		TextView note = v.findViewById(R.id.eth_swap_picker_status);
		EditText filter = v.findViewById(R.id.eth_swap_filter);
		filter.setSaveEnabled(false);
		Runnable fill = () -> {
			rows.removeAllViews();
			int state = status.get();
			if (state != 0) note.setText(state);
			note.setVisibility(state == 0 ? View.GONE : View.VISIBLE);
			List<SwapAsset> listed = assets.get();
			List<SwapAsset> shown = filter(listed, text(filter));
			empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
			for (EthSwapNames.Group g : EthSwapNames.groups(shown)) {
				TextView heading = (TextView) LayoutInflater.from(themed)
						.inflate(R.layout.eth_sw9_picker_heading, rows, false);
				heading.setText(g.network);
				rows.addView(heading);
				for (SwapAsset a : g.assets) {
					View row = assetRow(ctx, themed, rows, a, listed);
					row.setOnClickListener(x -> {
						screen.dialog.dismiss();
						picked.accept(a);
					});
					rows.addView(row);
				}
			}
		};
		filter.addTextChangedListener(after(fill));
		v.findViewById(R.id.eth_swap_picker_close).setOnClickListener(
				x -> screen.dialog.dismiss());
		fill.run();
		return new Picker(screen, fill);
	}

	private static TextWatcher after(Runnable changed) {
		return new TextWatcher() {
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
				changed.run();
			}
		};
	}

	private static String text(EditText field) {
		Editable e = field.getText();
		return e == null ? "" : e.toString();
	}

	static final class Payer {

		private final Context ctx;
		private final Context dialogs;
		private final Host host;
		private final List<ThorAsset> assets;
		private Balances balances;
		private final EditText amount;
		private final TextView error;
		private final TextView unit;
		private final AmountRow row;
		private final View pill;
		private final TextView badge;
		private final TextView code;
		private final TextView tags;
		private ThorAsset asset;
		private AmountRow.Units units;
		private int bps = ThorSwapService.DEFAULT_TOLERANCE;
		@Nullable
		private Valuer valuer;
		@Nullable
		private Prices prices;
		@Nullable
		private MaxAsk maxAsk;
		private long maxRequest = NO_REQUEST;
		private boolean filling;
		private Runnable changed = () -> {
		};
		private Runnable assetChanged = () -> {
		};

		Payer(Context ctx, Context dialogs, View form, List<ThorAsset> assets,
				Balances balances, Host host) {
			this.ctx = ctx;
			this.dialogs = dialogs;
			this.host = host;
			this.assets = new ArrayList<>(assets);
			this.balances = balances;
			this.asset = assets.get(0);
			this.units = units(asset);
			amount = form.findViewById(R.id.eth_swap_amount);
			error = form.findViewById(R.id.eth_swap_amount_error);
			unit = form.findViewById(R.id.eth_swap_amount_unit);
			pill = form.findViewById(R.id.eth_swap_from_asset);
			badge = form.findViewById(R.id.eth_swap_from_badge);
			code = form.findViewById(R.id.eth_swap_from_code);
			tags = form.findViewById(R.id.eth_swap_from_tags);
			Fit.attach(amount);
			boolean choice = assets.size() > 1;
			form.findViewById(R.id.eth_swap_from_chevron).setVisibility(
					choice ? View.VISIBLE : View.GONE);
			if (choice) {
				pill.setOnClickListener(v -> choose());
			} else {
				pill.setClickable(false);
				pill.setFocusable(false);
			}
			row = AmountRow.bind(form.findViewById(R.id.eth_swap_pay_card),
					new AmountRow.Actions() {
						@Override
						public void percent(int percent) {
							fillPercent(percent);
						}

						@Override
						public void max() {
							fillMax();
						}

						@Override
						public void switched() {
							switchUnit();
						}
					});
			form.findViewById(R.id.eth_swap_options)
					.setOnClickListener(v -> options());
			amount.addTextChangedListener(after(() -> {
				error.setVisibility(View.GONE);
				if (!filling) {
					maxRequest = NO_REQUEST;
					row.note(null);
				}
				renderValue();
				changed.run();
			}));
			render();
		}

		private static AmountRow.Units units(ThorAsset a) {
			return new AmountRow.Units(a.decimals, Math.min(a.decimals,
					ThorAsset.THOR_DECIMALS));
		}

		ThorAsset asset() {
			return asset;
		}

		List<ThorAsset> assets() {
			return Collections.unmodifiableList(assets);
		}

		int tolerance() {
			return bps;
		}

		String entered() {
			return text(amount);
		}

		@Nullable
		BigInteger amount() {
			return units.atomic(entered());
		}

		boolean fiatTyped() {
			return units.fiat();
		}

		boolean hasAmount() {
			return !entered().trim().isEmpty();
		}

		@Nullable
		BigInteger have() {
			return balances.of(asset);
		}

		void onChange(Runnable changed, Runnable assetChanged) {
			this.changed = changed;
			this.assetChanged = assetChanged;
		}

		void values(@Nullable Valuer next) {
			valuer = next;
			renderValue();
		}

		void balances(Balances next) {
			balances = next;
			render();
			changed.run();
		}

		void prices(@Nullable Prices next) {
			prices = next;
			price();
			renderValue();
		}

		void maxEth(@Nullable MaxAsk ask) {
			maxAsk = ask;
			render();
		}

		void maxResult(long request, @Nullable BigInteger most,
				@StringRes int message) {
			if (request != maxRequest) return;
			maxRequest = NO_REQUEST;
			if (most == null || asset != ThorAsset.ETH) {
				row.note(message == 0 ? null : ctx.getString(
						R.string.amt_max_failed, ctx.getString(message)));
				render();
				return;
			}
			BigInteger shown = asset.roundDown(most);
			row.note(null);
			if (shown.signum() > 0) fillCoin(shown);
			render();
		}

		void refuse(@StringRes int message) {
			error.setText(message);
			error.setVisibility(View.VISIBLE);
		}

		void clearError() {
			error.setVisibility(View.GONE);
		}

		void select(ThorAsset next) {
			if (!assets.contains(next)) return;
			boolean other = next != asset;
			boolean inCurrency = units.fiat();
			asset = next;
			units = units(next);
			maxRequest = NO_REQUEST;
			row.note(null);
			price();
			units.fiat(inCurrency);
			if (other) amount.setText("");
			error.setVisibility(View.GONE);
			render();
			assetChanged.run();
			changed.run();
		}

		void startOver(ThorAsset next) {
			if (!assets.contains(next)) return;
			amount.setText("");
			select(next);
		}

		void tolerance(int next) {
			bps = next;
			render();
			changed.run();
		}

		@Nullable
		static BigInteger largest(ThorAsset asset, @Nullable BigInteger have) {
			return asset.isToken() && have != null && have.signum() > 0
					? have : null;
		}

		private void price() {
			Prices p = prices;
			if (units.price(p == null ? null : p.price(asset),
					p == null ? "" : p.currency())) {
				filling = true;
				try {
					AmountRow.fill(amount, "");
				} finally {
					filling = false;
				}
			}
		}

		private void fillCoin(BigInteger atomic) {
			filling = true;
			try {
				units.coin();
				AmountRow.fill(amount, AmountRow.coinText(atomic,
						asset.decimals));
			} finally {
				filling = false;
			}
		}

		private void fillPercent(int percent) {
			BigInteger have = balances.of(asset);
			if (have == null || have.signum() <= 0) return;
			row.note(null);
			maxRequest = NO_REQUEST;
			fillCoin(asset.roundDown(AmountRow.percentOf(have, percent,
					asset.decimals, Math.min(asset.decimals,
							ThorAsset.THOR_DECIMALS))));
			render();
		}

		private void fillMax() {
			BigInteger most = largest(asset, balances.of(asset));
			if (most != null) {
				row.note(null);
				maxRequest = NO_REQUEST;
				fillCoin(most);
				render();
				return;
			}
			MaxAsk ask = maxAsk;
			if (asset != ThorAsset.ETH || ask == null) return;
			maxRequest = ask.ask();
			row.note(ctx.getString(R.string.amt_max_checking));
			render();
		}

		private void switchUnit() {
			if (!units.canSwitch()) return;
			filling = true;
			try {
				AmountRow.fill(amount, units.switchText(entered()));
			} finally {
				filling = false;
			}
			render();
		}

		private void render() {
			SwapAsset paying = SwapAsset.of(asset);
			EthSwapNames.show(badge, code, tags, paying);
			pill.setContentDescription(ctx.getString(assets.size() > 1
					? R.string.eth_swf_pay_asset_change
					: R.string.eth_swf_pay_asset,
					EthSwapNames.spoken(ctx, paying)));
			BigInteger have = balances.of(asset);
			row.available(have == null
					? ctx.getString(R.string.eth_amount_unknown, asset.symbol)
					: ctx.getString(R.string.eth_send_available,
					EthSwapScreens.amount(asset, have)));
			boolean known = have != null && have.signum() > 0;
			row.percentsEnabled(known);
			boolean ethMax = asset == ThorAsset.ETH && maxAsk != null;
			boolean offered = largest(asset, have) != null || ethMax;
			row.max.setVisibility(offered ? View.VISIBLE : View.GONE);
			row.maxState(offered && maxRequest == NO_REQUEST, false);
			renderValue();
		}

		private void renderValue() {
			boolean fiat = units.fiat();
			String currency = units.currency();
			row.toggle(units.canSwitch(), fiat ? currency : asset.symbol,
					fiat ? asset.symbol : currency);
			unit.setText(fiat ? currency : "");
			unit.setVisibility(fiat ? View.VISIBLE : View.GONE);
			BigInteger typed = units.atomic(entered());
			BigInteger shownAmount = typed == null ? BigInteger.ZERO : typed;
			Valuer v = valuer;
			String shown;
			if (fiat) {
				shown = ABOUT + EthSwapScreens.amount(asset, shownAmount);
			} else {
				shown = v == null ? null : v.value(asset, shownAmount);
			}
			row.other(shown);
		}

		private void choose() {
			List<SwapAsset> list = new ArrayList<>();
			for (ThorAsset a : assets) list.add(SwapAsset.of(a));
			Picker picker = openPicker(ctx, R.string.eth_swf_choose_pay_asset,
					false, () -> list, () -> 0, picked -> {
						ThorAsset own = picked.own;
						if (own != null) select(own);
					});
			host.track(picker.screen.dialog);
			picker.screen.dialog.show();
		}

		private void options() {
			VaultSecureScreen screen = openOptions(ctx, bps, this::tolerance);
			host.track(screen.dialog);
			screen.dialog.show();
		}
	}

	static VaultSecureScreen openOptions(Context ctx, int bps,
			IntConsumer chosen) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View content = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_swap_options, frame, false);
		frame.addView(content);
		((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
				R.string.eth_swf_options);
		screen.root.findViewById(R.id.xr_frame_pill).setVisibility(View.GONE);
		MaterialButtonToggleGroup group =
				content.findViewById(R.id.eth_swap_tolerance_group);
		group.check(toleranceButton(bps));
		group.addOnButtonCheckedListener((g, id, checked) -> {
			if (checked) chosen.accept(tolerance(id));
		});
		MaterialButton done = screen.root.findViewById(R.id.vt_frame_primary);
		done.setText(R.string.wallet_xmr_send_done);
		done.setOnClickListener(v -> screen.dialog.dismiss());
		screen.root.findViewById(R.id.vt_frame_secondary)
				.setVisibility(View.GONE);
		screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(
				v -> screen.dialog.dismiss());
		return screen;
	}

	static final class Receiver {

		private final Context ctx;
		private final Context dialogs;
		private final Supplier<ThorAsset> source;
		private final OwnWallets wallets;
		private final boolean keepsRecord;
		private final String self;
		private final Host host;
		private final View assetPill;
		private final TextView assetBadge;
		private final TextView assetCode;
		private final TextView assetTags;
		private final TextView assetId;
		private final TextView amountView;
		private final View progress;
		private final TextView value;
		private final TextView note;
		private final MaterialButton recipient;
		private final MaterialButton keeper;
		private final View outsideBox;
		private final TextInputLayout addressLayout;
		private final TextInputEditText address;
		@Nullable
		private List<SwapAsset> offered;
		private SwapAsset asset;
		private String ethTarget;
		private String bitcoinTarget = "";
		private boolean elsewhere;
		@Nullable
		private ThorSwapService.CheckedWallet checked;
		private long checkRequest = NO_REQUEST;
		private boolean listFailed;
		@Nullable
		private Picker picker;
		private String checking = "";
		private String checkingName = "";
		private final EthInline.Button checkProgress;
		private Runnable changed = () -> {
		};
		private Runnable retry = () -> {
		};

		Receiver(Context ctx, Context dialogs, View form,
				Supplier<ThorAsset> source, OwnWallets wallets,
				boolean keepsRecord, SwapAsset first, String ethTarget,
				String self, Host host) {
			this.ctx = ctx;
			this.dialogs = dialogs;
			this.source = source;
			this.wallets = wallets;
			this.keepsRecord = keepsRecord;
			this.self = self;
			this.host = host;
			this.asset = first;
			this.ethTarget = ethTarget;
			this.elsewhere = first.own == null;
			assetPill = form.findViewById(R.id.eth_swap_to_asset);
			assetBadge = form.findViewById(R.id.eth_swap_to_badge);
			assetCode = form.findViewById(R.id.eth_swap_to_code);
			assetTags = form.findViewById(R.id.eth_swap_to_tags);
			assetId = form.findViewById(R.id.eth_swap_to_asset_id);
			amountView = form.findViewById(R.id.eth_swap_to_amount);
			progress = form.findViewById(R.id.eth_swap_to_progress);
			value = form.findViewById(R.id.eth_swap_to_value);
			note = form.findViewById(R.id.eth_swap_to_note);
			Fit.attach(amountView);
			recipient = form.findViewById(R.id.eth_swap_recipient);
			checkProgress = new EthInline.Button(recipient);
			keeper = form.findViewById(R.id.eth_swap_keeper);
			outsideBox = form.findViewById(R.id.eth_swap_outside_box);
			addressLayout = form.findViewById(R.id.eth_swap_til_address);
			address = form.findViewById(R.id.eth_swap_address);
			address.setSaveEnabled(false);
			address.addTextChangedListener(after(() -> changed.run()));
			assetPill.setOnClickListener(v -> pick());
			recipient.setOnClickListener(v -> chooseRecipient());
			keeper.setOnClickListener(v -> chooseKeeper());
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
			return asset.own == null || elsewhere;
		}

		void onChange(Runnable changed) {
			this.changed = changed;
		}

		void onRetry(Runnable retry) {
			this.retry = retry;
		}

		void preview(EthSwapPreviewer.State state,
				@Nullable ThorSwapService.Preview p, @Nullable Prices prices) {
			progress.setVisibility(state == EthSwapPreviewer.State.WAITING
					? View.VISIBLE : View.GONE);
			String fiat = null;
			String line = null;
			boolean failed = state == EthSwapPreviewer.State.FAILED;
			boolean priced = p != null && !p.tooSmall;
			BigInteger least = p == null ? null
					: EthSwapPreviewer.shownMinimum(p);
			if (priced) {
				amountView.setText(ABOUT + plain(amount(p.to, p.expectedOut()),
						p.to.symbol));
				fiat = receiveFiat(p, prices);
			} else {
				amountView.setText(R.string.eth_swf_amount_hint);
			}
			if (p != null && least != null) {
				line = ctx.getString(R.string.eth_sw9_preview_minimum,
						amount(p.from, least));
			} else if (p != null && p.tooSmall) {
				line = ctx.getString(R.string.eth_sw9_amount_too_small);
			} else if (failed) {
				line = ctx.getString(R.string.eth_sw9_preview_failed);
			}
			amountView.setTextColor(MaterialColors.getColor(amountView,
					priced ? R.attr.zerionColorOnSurface
							: R.attr.zerionColorOnSurfaceMuted));
			value.setText(fiat == null ? "" : fiat);
			value.setVisibility(fiat == null ? View.INVISIBLE : View.VISIBLE);
			note.setText(line == null ? "" : line);
			note.setVisibility(line == null ? View.GONE : View.VISIBLE);
			note.setOnClickListener(failed ? v -> retry.run() : null);
			note.setClickable(failed);
			note.setFocusable(failed);
		}

		@StringRes
		int listStatus() {
			if (offered != null) return 0;
			return listFailed ? R.string.eth_sw9_assets_failed
					: R.string.eth_swap_assets_loading;
		}

		boolean checkingWallet() {
			return checkProgress.running();
		}

		String recipientKey() {
			if (outside()) return "o:" + text(address).trim();
			return asset.own == ThorAsset.BTC ? "b:" + bitcoinTarget
					: "e:" + ethTarget;
		}

		boolean recipientSet() {
			if (outside()) return !text(address).trim().isEmpty();
			ThorAsset own = asset.own;
			if (own == null) return false;
			Choice c = picked(own);
			return c != null && (own == ThorAsset.BTC || usable(c.id));
		}

		private boolean usable(String walletId) {
			ThorSwapService.CheckedWallet c = checked;
			return walletId.equals(self) || (c != null
					&& c.walletId.equals(walletId) && !c.dropped());
		}

		@Nullable
		private String ethRecipient() {
			ThorAsset own = asset.own;
			if (outside() || own == null || own == ThorAsset.BTC) return null;
			Choice c = picked(own);
			return c == null ? null : c.id;
		}

		private void keepCheckOnlyForRecipient() {
			String id = ethRecipient();
			ThorSwapService.CheckedWallet c = checked;
			if (c != null && !c.walletId.equals(id)) {
				checked = null;
				host.dropChecked(c);
			}
			if (checkRequest != NO_REQUEST && !checking.equals(id)) {
				checkRequest = NO_REQUEST;
			}
		}

		void forgetCheck() {
			ThorSwapService.CheckedWallet c = checked;
			checked = null;
			checkRequest = NO_REQUEST;
			checkProgress.stop();
			if (c != null) host.dropChecked(c);
		}

		private void check(Choice wallet) {
			if (!wallet.hasPassword) {
				ask(wallet, null);
				return;
			}
			VaultSecureScreen prompt = openWalletPassword(ctx, wallet.name,
					R.string.eth_asset_name, password -> ask(wallet, password));
			host.track(prompt.dialog);
			prompt.dialog.show();
		}

		private void ask(Choice wallet, @Nullable char[] password) {
			if (!wallet.id.equals(ethRecipient())) {
				wipe(password);
				return;
			}
			checking = wallet.id;
			checkingName = wallet.name;
			checkRequest = host.checkWallet(wallet.id, password);
			if (checkRequest != NO_REQUEST) {
				checkProgress.start(ctx.getString(
						R.string.eth_ux10_checking_wallet), null, true);
			}
		}

		boolean walletChecked(EthSwapViewModel.WalletCheck result) {
			if (checkRequest == NO_REQUEST || result.request != checkRequest) {
				return false;
			}
			checkRequest = NO_REQUEST;
			checkProgress.stop();
			ThorSwapService.CheckedWallet w = result.wallet;
			if (w == null) {
				boolean delayed =
						result.error == R.string.eth_error_wrong_password
								&& checking != null
								&& host.walletPasswordThrottled(checking);
				Toast.makeText(ctx, walletCheckError(ctx, delayed
						? R.string.wallet_auth_too_many : result.error,
						null), Toast.LENGTH_LONG).show();
				return true;
			}
			if (!w.walletId.equals(checking)
					|| !w.walletId.equals(ethRecipient())) {
				return false;
			}
			ThorSwapService.CheckedWallet old = checked;
			checked = w;
			if (old != null && old != w) host.dropChecked(old);
			render();
			return true;
		}

		List<SwapAsset> choices() {
			return EthSwapScreens.choices(offered, source.get());
		}

		private void showContract() {
			if (EthSwapNames.showsId(asset)) {
				assetId.setText(EthSwapNames.contractLine(asset, choices()));
				assetId.setVisibility(View.VISIBLE);
			} else {
				assetId.setVisibility(View.GONE);
			}
		}

		void offered(@Nullable List<SwapAsset> assets) {
			Picker open = picker;
			if (assets == null) {
				listFailed = true;
				if (open != null) open.refresh();
				return;
			}
			listFailed = false;
			offered = new ArrayList<>(assets);
			List<SwapAsset> list = choices();
			if (!list.contains(asset) && !list.isEmpty()) select(list.get(0));
			showContract();
			if (open != null) open.refresh();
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
			if (next.own == null) {
				elsewhere = true;
			} else if (hadNoWallet) {
				elsewhere = false;
			}
			render();
		}

		boolean takesHere(ThorAsset wanted, ThorAsset paying) {
			if (!EthSwapScreens.choices(offered, paying).contains(
					SwapAsset.of(wanted))) {
				return false;
			}
			for (Choice c : wallets.forAsset(wanted)) {
				if (c.id.equals(self)) return true;
			}
			return false;
		}

		void receiveHere(ThorAsset wanted) {
			ethTarget = self;
			elsewhere = false;
			select(SwapAsset.of(wanted));
		}

		void toAnotherAddress() {
			elsewhere = true;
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
			keepCheckOnlyForRecipient();
			checkProgress.stop();
			EthSwapNames.show(assetBadge, assetCode, assetTags, asset);
			assetPill.setContentDescription(ctx.getString(
					R.string.eth_swf_receive_asset_change,
					EthSwapNames.spoken(ctx, asset)));
			showContract();
			ThorAsset own = asset.own;
			boolean outside = outside();
			outsideBox.setVisibility(outside ? View.VISIBLE : View.GONE);
			addressLayout.setHint(ctx.getString(R.string.eth_swap_address_hint,
					chainName(asset)));
			if (outside || own == null) {
				recipient.setText(R.string.eth_swap_where_outside);
				Choice listedIn = keepsRecord ? picked(ThorAsset.ETH) : null;
				keeper.setVisibility(keepsRecord ? View.VISIBLE : View.GONE);
				keeper.setText(listedIn == null
						? ctx.getString(R.string.eth_swap_choose_keeper)
						: ctx.getString(R.string.eth_sw9_kept_in_wallet,
						listedIn.name));
			} else {
				keeper.setVisibility(View.GONE);
				Choice c = picked(own);
				recipient.setText(c == null
						|| (own != ThorAsset.BTC && !usable(c.id))
						? ctx.getString(R.string.eth_swf_select_recipient)
						: ctx.getString(R.string.eth_swf_to_wallet, c.name));
			}
			if (checkRequest != NO_REQUEST) {
				checkProgress.start(ctx.getString(
						R.string.eth_ux10_checking_wallet), null, true);
			}
			changed.run();
		}

		private void chooseRecipient() {
			ThorAsset own = asset.own;
			List<Choice> list = own == null ? new ArrayList<>()
					: wallets.forAsset(own);
			if (own != null && own.isToken() && list.isEmpty()) {
				Toast.makeText(ctx, R.string.eth_swap_no_wallet_shows,
						Toast.LENGTH_LONG).show();
			}
			boolean closed = own == ThorAsset.BTC && list.isEmpty();
			List<String> names = new ArrayList<>();
			for (Choice c : list) names.add(c.name);
			if (closed) {
				names.add(ctx.getString(R.string.eth_swf_open_bitcoin_wallets));
			}
			names.add(ctx.getString(R.string.eth_swap_where_outside));
			host.track(new SecureAlertDialogBuilder(dialogs)
					.protectSecrets()
					.setTitle(own == null ? R.string.eth_swf_select_recipient
							: own == ThorAsset.BTC
							? R.string.eth_swap_choose_bitcoin_wallet
							: R.string.eth_swap_choose_wallet)
					.setItems(names.toArray(new String[0]), (d, which) -> {
						if (which < list.size()) {
							Choice c = list.get(which);
							if (own == ThorAsset.BTC) {
								bitcoinTarget = c.id;
							} else {
								ethTarget = c.id;
							}
							elsewhere = false;
							render();
							if (own != ThorAsset.BTC && !usable(c.id)) check(c);
						} else if (closed && which == list.size()) {
							wallets.missing(ThorAsset.BTC);
						} else {
							toAnotherAddress();
						}
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show());
		}

		private void chooseKeeper() {
			List<Choice> list = wallets.forAsset(ThorAsset.ETH);
			if (list.isEmpty()) {
				wallets.missing(ThorAsset.ETH);
				return;
			}
			String[] names = new String[list.size()];
			for (int i = 0; i < names.length; i++) names[i] = list.get(i).name;
			host.track(new SecureAlertDialogBuilder(dialogs)
					.protectSecrets()
					.setTitle(R.string.eth_swap_choose_keeper)
					.setItems(names, (d, which) -> {
						ethTarget = list.get(which).id;
						render();
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show());
		}

		private void paste() {
			String text = com.professor.zerion.android.util.SecureClipboard
					.pastePlainText(ctx);
			String value = text == null ? "" : text.trim();
			if (value.isEmpty()) {
				Toast.makeText(ctx, R.string.eth_clipboard_empty,
						Toast.LENGTH_LONG).show();
				return;
			}
			SwapChain chain = asset.chainInfo();
			if (chain == null) return;
			read(chain, value, R.string.eth_swap_paste_needs_tag,
					R.string.eth_swap_paste_not_address);
		}

		void scanned(SwapChain chain, String raw) {
			if (asset.chainInfo() != chain) return;
			read(chain, raw, R.string.eth_swap_scan_needs_tag,
					R.string.eth_swap_scan_not_address);
		}

		private void read(SwapChain chain, String raw, @StringRes int needsTag,
				@StringRes int notAddress) {
			SwapQr.Result r = SwapQr.read(chain, raw);
			String found = r.address;
			if (r.kind == SwapQr.Kind.ADDRESS && found != null) {
				elsewhere = true;
				addressLayout.setError(null);
				address.setText(found);
				render();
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
			Picker made = openPicker(ctx, R.string.eth_swap_choose_asset, true,
					this::choices, this::listStatus, a -> {
						select(a);
						needWallet();
					});
			picker = made;
			made.screen.dialog.setOnDismissListener(d -> {
				if (picker == made) picker = null;
			});
			host.track(made.screen.dialog);
			made.screen.dialog.show();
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
				String entered = text(address).trim();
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
				Choice listedIn = picked(ThorAsset.ETH);
				if (listedIn == null) {
					chooseKeeper();
					return null;
				}
				return new Target(asset, listedIn.id, entered);
			}
			Choice c = picked(own);
			if (c == null || (own != ThorAsset.BTC && !usable(c.id))) {
				chooseRecipient();
				return null;
			}
			ThorSwapService.CheckedWallet proof = checked;
			return new Target(asset, c.id, null, own == ThorAsset.BTC
					|| c.id.equals(self) ? null : proof);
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

	@Nullable
	static String nameOf(String walletId, List<EthViewModel.WalletItem> wallets) {
		for (EthViewModel.WalletItem w : wallets) {
			if (w.id.equals(walletId)) return w.name;
		}
		return null;
	}

	static Form openForm(Context ctx, String walletId,
			Supplier<List<EthViewModel.WalletItem>> wallets,
			Supplier<List<EthViewModel.WalletItem>> bitcoinWallets,
			Runnable needBitcoin,
			List<WalletBalanceCache.Asset> shown, @Nullable EthBalances balances,
			FormHost host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.eth_swap_form);
		View form = screen.root;
		List<ThorAsset> payable = payable(shown);
		Payer payer = new Payer(ctx, screen.dialog.getContext(), form, payable,
				held(balances), host);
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
						out.add(new Choice(w.id, w.name, w.hasPassword));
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
				payer::asset, own, false,
				SwapAsset.of(firstReceived(payable)), walletId, walletId,
				host);
		Form made = new Form(ctx, screen, receiver, payer, host,
				nameOf(walletId, wallets.get()));
		made.review.setOnClickListener(v -> {
			payer.clearError();
			ThorAsset a = payer.asset();
			BigInteger value = payer.amount();
			if (value == null || a.roundDown(value).signum() <= 0) {
				payer.refuse(R.string.eth_error_amount);
				return;
			}
			Target t = receiver.target();
			if (t == null) return;
			int bps = payer.tolerance();
			String outside = t.outsideAddress;
			receiver.checked(t, () -> host.quote(outside != null
					? ThorSwapService.Request.outside(walletId, a, value, t.asset,
					bps, outside)
					: ThorSwapService.Request.own(walletId, a, value, t.walletId,
					t.asset, bps, t.checked)));
		});
		return made;
	}

	static Balances held(@Nullable EthBalances balances) {
		return a -> {
			WalletBalanceCache.Asset ea = a.ethAsset;
			return balances == null || ea == null ? null : balances.get(ea);
		};
	}

	static Balances heldSat(@Nullable Long balanceSat) {
		return a -> balanceSat == null ? null : BigInteger.valueOf(balanceSat);
	}

	@Nullable
	static String targetName(@Nullable String walletId,
			List<VaultViewModel.SwapTarget> targets) {
		for (VaultViewModel.SwapTarget t : targets) {
			if (t.id.equals(walletId)) return t.name;
		}
		return null;
	}

	@Nullable
	static String recipientName(VaultViewModel.BtcSwapReview r,
			List<VaultViewModel.SwapTarget> targets) {
		SwapPlan s = r.swap.swap;
		return s.outside() ? null : targetName(s.toWalletId, targets);
	}

	@Nullable
	static String keptIn(@Nullable VaultViewModel.BtcSwapReview r,
			List<VaultViewModel.SwapTarget> targets) {
		return r == null || !r.swap.swap.outside() ? null
				: targetName(r.swap.journalWalletId, targets);
	}

	static List<ThorAsset> payable(List<WalletBalanceCache.Asset> shown) {
		List<ThorAsset> out = new ArrayList<>();
		out.add(ThorAsset.ETH);
		for (ThorAsset a : ThorAsset.values()) {
			if (a.isToken() && shown.contains(a.ethAsset)) out.add(a);
		}
		return out;
	}

	static ThorAsset firstReceived(List<ThorAsset> payable) {
		for (ThorAsset a : new ThorAsset[] {ThorAsset.USDT, ThorAsset.DAI,
				ThorAsset.USDC}) {
			if (payable.contains(a)) return a;
		}
		return ThorAsset.BTC;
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

	static Form openBitcoinForm(Context ctx, String walletName,
			List<VaultViewModel.SwapTarget> targets, @Nullable Long balanceSat,
			BitcoinFormHost host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.eth_swap_form);
		View form = screen.root;
		Payer payer = new Payer(ctx, screen.dialog.getContext(), form,
				Collections.singletonList(ThorAsset.BTC), heldSat(balanceSat),
				host);
		OwnWallets own = new OwnWallets() {
			@Override
			public List<Choice> forAsset(ThorAsset asset) {
				List<Choice> out = new ArrayList<>();
				if (asset.ethAsset == null) return out;
				for (VaultViewModel.SwapTarget t : targets) {
					if (asset.ethAsset == WalletBalanceCache.Asset.ETH
							|| t.shown.contains(asset.ethAsset)) {
						out.add(new Choice(t.id, t.name, t.hasPassword));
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
				targets.get(0).id, "", host);
		Form made = new Form(ctx, screen, receiver, payer, host, walletName);
		made.review.setOnClickListener(v -> {
			payer.clearError();
			BigInteger value = payer.amount();
			if (value == null || value.bitLength() > 62) {
				payer.refuse(R.string.eth_error_amount);
				return;
			}
			Target t = receiver.target();
			if (t == null) return;
			long sat = value.longValueExact();
			int bps = payer.tolerance();
			receiver.checked(t, () -> host.quote(t.walletId, t.asset,
					t.outsideAddress, t.checked, sat, bps));
		});
		return made;
	}

	static final class Review {

		final Dialog dialog;
		private final Handler handler = new Handler(Looper.getMainLooper());
		private final TextInputEditText credential;
		private final TextInputEditText walletPassword;
		private boolean finished;
		@Nullable
		private Runnable tick;
		@Nullable
		private Dialog details;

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
			Dialog d = details;
			details = null;
			if (d != null && d.isShowing()) d.dismiss();
			if (dialog.isShowing()) dialog.dismiss();
		}

		boolean detailsOpen() {
			Dialog d = details;
			return d != null && d.isShowing();
		}

		private void stopTick() {
			Runnable t = tick;
			tick = null;
			if (t != null) handler.removeCallbacks(t);
		}
	}

	static String credentialName(Context ctx, @StringRes int coin,
			boolean pin) {
		return ctx.getString(pin ? R.string.eth_swf_wallets_pin
				: R.string.eth_swf_wallets_password, ctx.getString(coin));
	}

	static String credentialNeeded(Context ctx, @StringRes int coin,
			boolean pin) {
		return ctx.getString(pin ? R.string.eth_swf_enter_wallets_pin
				: R.string.eth_swf_enter_wallets_password, ctx.getString(coin));
	}

	static String credentialRefused(Context ctx, @StringRes int coin,
			boolean pin) {
		return ctx.getString(pin ? R.string.eth_swf_refused_wallets_pin
				: R.string.eth_swf_refused_wallets_password,
				ctx.getString(coin));
	}

	static String wrongSecret(Context ctx, @StringRes int coin, boolean pin,
			@Nullable String passwordWallet) {
		String name = ctx.getString(coin);
		if (passwordWallet == null) {
			return ctx.getString(pin ? R.string.eth_swf_wrong_wallets_pin
					: R.string.eth_swf_wrong_wallets_password, name);
		}
		return ctx.getString(pin ? R.string.eth_swf_wrong_pin_or_wallet
				: R.string.eth_swf_wrong_password_or_wallet, name,
				passwordWallet);
	}

	static String destinationError(Context ctx, @Nullable String error,
			@Nullable String walletName) {
		if (error == null) {
			return ctx.getString(R.string.eth_swap_error_destination);
		}
		if (walletName != null && error.equals(ctx.getString(
				R.string.wallet_wrong_password))) {
			return ctx.getString(R.string.eth_swf_wrong_wallet_password,
					walletName);
		}
		return error;
	}

	static String walletCheckError(Context ctx, @StringRes int error,
			@Nullable String walletName) {
		if (walletName == null) {
			if (error == R.string.eth_error_wrong_password) {
				return ctx.getString(R.string.wallet_wrong_password);
			}
			if (error == R.string.eth_error_password_needed) {
				return ctx.getString(R.string.uw_password_empty);
			}
			return ctx.getString(
					error == 0 ? R.string.eth_error_generic : error);
		}
		if (error == R.string.eth_error_wrong_password) {
			return ctx.getString(R.string.eth_swf_wrong_wallet_password,
					walletName);
		}
		if (error == R.string.eth_error_password_needed) {
			return ctx.getString(R.string.eth_swf_enter_wallet_password,
					walletName);
		}
		return ctx.getString(error == 0 ? R.string.eth_error_generic : error);
	}

	static VaultSecureScreen openWalletPassword(Context ctx, String walletName,
			@StringRes int coin, EthPasswordPrompt.Use use) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View content = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_swap_wallet_secret, frame, false);
		frame.addView(content);
		((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
				R.string.eth_swap_title);
		((TextView) screen.root.findViewById(R.id.xr_frame_pill)).setText(coin);
		content.findViewById(R.id.eth_swap_destination_body).setVisibility(
				coin == R.string.wallet_asset_bitcoin ? View.VISIBLE : View.GONE);
		TextInputLayout layout =
				content.findViewById(R.id.eth_swap_til_destination_password);
		TextInputEditText field =
				content.findViewById(R.id.eth_swap_destination_password);
		field.setSaveEnabled(false);
		layout.setHint(ctx.getString(R.string.eth_swf_wallet_password,
				walletName));
		((TextView) content.findViewById(R.id.eth_swap_destination_helper))
				.setText(ctx.getString(R.string.eth_swf_wallet_helper,
						ctx.getString(coin)));
		MaterialButton ok = screen.root.findViewById(R.id.vt_frame_primary);
		MaterialButton cancel = screen.root.findViewById(R.id.vt_frame_secondary);
		ok.setText(android.R.string.ok);
		cancel.setText(android.R.string.cancel);
		cancel.setOnClickListener(v -> screen.dialog.dismiss());
		screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(
				v -> screen.dialog.dismiss());
		screen.dialog.setOnDismissListener(d -> field.setText(""));
		ok.setOnClickListener(v -> {
			layout.setError(null);
			if (length(field) == 0) {
				layout.setError(ctx.getString(
						R.string.eth_swf_enter_wallet_password, walletName));
				return;
			}
			char[] password = EthSendReviewDialog.chars(field);
			screen.dialog.dismiss();
			use.use(password);
		});
		return screen;
	}

	static Review openReview(Context ctx, ThorSwapService.Review r,
			String walletName, boolean walletHasPassword,
			boolean credentialIsPin, ReviewHost host) {
		return openReview(ctx, r, walletName, walletHasPassword,
				credentialIsPin, null, host);
	}

	static Review openReview(Context ctx, ThorSwapService.Review r,
			String walletName, boolean walletHasPassword,
			boolean credentialIsPin, @Nullable String recipientName,
			ReviewHost host) {
		return openReview(ctx, r, walletName, walletHasPassword,
				credentialIsPin, recipientName,
				Collections.<SwapAsset>emptyList(), host);
	}

	static Review openReview(Context ctx, ThorSwapService.Review r,
			String walletName, boolean walletHasPassword,
			boolean credentialIsPin, @Nullable String recipientName,
			List<SwapAsset> listed, ReviewHost host) {
		return openReviewFrame(ctx, R.string.eth_asset_name,
				walletHasPassword ? walletName : null, credentialIsPin,
				r.closesAtSec(), r.freshUntilElapsedMs(),
				content -> fillReview(ctx, content, r, recipientName, listed),
				details -> fillDetails(ctx, details, r), host);
	}

	static Review openBitcoinReview(Context ctx, VaultViewModel.BtcSwapReview r,
			boolean credentialIsPin, ReviewHost host) {
		return openBitcoinReview(ctx, r, credentialIsPin, null, host);
	}

	static Review openBitcoinReview(Context ctx, VaultViewModel.BtcSwapReview r,
			boolean credentialIsPin, @Nullable String recipientName,
			ReviewHost host) {
		return openBitcoinReview(ctx, r, credentialIsPin, recipientName,
				Collections.<SwapAsset>emptyList(), host);
	}

	static Review openBitcoinReview(Context ctx, VaultViewModel.BtcSwapReview r,
			boolean credentialIsPin, @Nullable String recipientName,
			List<SwapAsset> listed, ReviewHost host) {
		return openReviewFrame(ctx, R.string.wallet_asset_bitcoin, null,
				credentialIsPin, r.swap.closesAtSec(),
				r.swap.freshUntilElapsedMs(),
				content -> fillBitcoinReview(ctx, content, r, recipientName,
						listed),
				details -> fillBitcoinDetails(ctx, details, r), host);
	}

	static VaultSecureScreen openDetails(Context ctx, @StringRes int coin,
			Consumer<View> fill) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View content = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_sw9_details, frame, false);
		frame.addView(content);
		((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
				R.string.eth_sw9_details_title);
		((TextView) screen.root.findViewById(R.id.xr_frame_pill)).setText(coin);
		fill.accept(content);
		MaterialButton done = screen.root.findViewById(R.id.vt_frame_primary);
		done.setText(R.string.wallet_xmr_send_done);
		done.setOnClickListener(v -> screen.dialog.dismiss());
		screen.root.findViewById(R.id.vt_frame_secondary)
				.setVisibility(View.GONE);
		screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(
				v -> screen.dialog.dismiss());
		return screen;
	}

	private static Review openReviewFrame(Context ctx, @StringRes int coin,
			@Nullable String passwordWallet, boolean credentialIsPin,
			long closesAtSec, long freshUntilElapsedMs, Consumer<View> fill,
			Consumer<View> details, ReviewHost host) {
		boolean walletHasPassword = passwordWallet != null;
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View content = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_swap_review, frame, false);
		frame.addView(content);
		((TextView) screen.root.findViewById(R.id.vt_frame_title)).setText(
				R.string.eth_swap_review_title);
		((TextView) screen.root.findViewById(R.id.xr_frame_pill)).setText(coin);
		TextInputEditText credential = content.findViewById(R.id.eth_swap_credential);
		TextInputEditText password =
				content.findViewById(R.id.eth_swap_wallet_password);
		TextInputLayout credentialLayout =
				content.findViewById(R.id.eth_swap_til_credential);
		TextInputLayout passwordLayout =
				content.findViewById(R.id.eth_swap_til_wallet_password);
		Review made = new Review(screen.dialog, credential, password);
		fill.accept(content);
		credentialLayout.setHint(credentialName(ctx, coin, credentialIsPin));
		((TextView) content.findViewById(R.id.eth_swap_credential_helper))
				.setText(ctx.getString(R.string.eth_swf_wallets_helper,
						ctx.getString(coin)));
		credential.setSaveEnabled(false);
		password.setSaveEnabled(false);
		credential.setInputType(EthPasswordPrompt.inputType(credentialIsPin));
		if (passwordWallet != null) {
			passwordLayout.setHint(ctx.getString(
					R.string.eth_swf_wallet_password, passwordWallet));
			passwordLayout.setVisibility(View.VISIBLE);
			TextView helper =
					content.findViewById(R.id.eth_swap_wallet_password_helper);
			helper.setText(ctx.getString(R.string.eth_swf_wallet_helper,
					ctx.getString(coin)));
			helper.setVisibility(View.VISIBLE);
		}
		content.findViewById(R.id.eth_swap_review_info).setOnClickListener(v -> {
			if (made.finished || made.detailsOpen()) return;
			VaultSecureScreen more = openDetails(ctx, coin, details);
			made.details = more.dialog;
			more.dialog.show();
		});
		TextView countdown = content.findViewById(R.id.eth_swap_review_countdown);
		MaterialButton confirm = screen.root.findViewById(R.id.vt_frame_primary);
		MaterialButton back = screen.root.findViewById(R.id.vt_frame_secondary);
		confirm.setText(R.string.eth_swap_confirm);
		VaultSecureScreen.guarded(confirm);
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
				credentialLayout.setError(credentialNeeded(ctx, coin,
						credentialIsPin));
				return;
			}
			if (passwordWallet != null && length(password) == 0) {
				passwordLayout.setError(ctx.getString(
						R.string.eth_swf_enter_wallet_password,
						passwordWallet));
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

	static final class Outcome {

		@StringRes
		final int coin;
		final String title;
		final List<String> lines;
		final boolean payment;
		final long at;
		final String amountLabel;
		final String amount;
		@Nullable
		final String feeLabel;
		@Nullable
		final String fee;
		final List<String> ids;
		final String asset;
		final String address;
		@Nullable
		final SwapAsset to;
		@Nullable
		final String receive;

		Outcome(@StringRes int coin, String title, List<String> lines,
				boolean payment, long at, String amountLabel, String amount,
				@Nullable String feeLabel, @Nullable String fee,
				List<String> ids, String asset, String address,
				@Nullable SwapAsset to, @Nullable String receive) {
			this.coin = coin;
			this.title = title;
			this.lines = Collections.unmodifiableList(new ArrayList<>(lines));
			this.payment = payment;
			this.at = at;
			this.amountLabel = amountLabel;
			this.amount = amount;
			this.feeLabel = feeLabel;
			this.fee = fee;
			this.ids = Collections.unmodifiableList(new ArrayList<>(ids));
			this.asset = asset;
			this.address = address;
			this.to = to;
			this.receive = receive;
		}
	}

	static boolean reviewed(ThorSwapService.Review r,
			SwapJournal.Record record) {
		return r.swap.fromWalletId.equals(record.fromWalletId)
				&& r.swap.from == record.from
				&& r.swap.amountNative.equals(record.amountNative)
				&& r.swap.to.equals(record.to)
				&& r.swap.destination.equals(record.destination);
	}

	static Outcome outcome(Context ctx, ThorSwapService.Sent s,
			@Nullable ThorSwapService.Review confirmed) {
		EthWallet.SendResult r = s.result;
		SwapJournal.Record record = s.record;
		List<String> lines = new ArrayList<>();
		lines.add(ctx.getString(EthWalletDetailFragment.resultBody(r)));
		List<String> ids = new ArrayList<>();
		for (byte[] h : r.txHashes()) ids.add(EthText.hash(h));
		boolean unsure = r.states.contains(EthJournal.State.POSSIBLY_SENT);
		boolean whole = r.anySent() && !unsure
				&& !r.states.contains(EthJournal.State.NOT_SENT);
		BigInteger cap = confirmed != null && reviewed(confirmed, record)
				? confirmed.plan.feeCap() : null;
		return new Outcome(R.string.eth_asset_name,
				ctx.getString(EthWalletDetailFragment.resultTitle(r)), lines,
				r.anySent() || unsure, record.createdAt,
				ctx.getString(whole ? R.string.eth_swf_amount_paid
						: R.string.eth_swf_amount),
				amount(record.from, record.amountNative),
				cap == null ? null
						: ctx.getString(R.string.eth_swap_review_network_total),
				cap == null ? null
						: EthText.amount(WalletBalanceCache.Asset.ETH, cap),
				ids, assetLabel(ctx, record.to), record.destination, record.to,
				ABOUT + amount(record.to, record.expectedOut));
	}

	static boolean showsResult(VaultViewModel.BtcSendOutcome o) {
		return o.kind != VaultViewModel.BtcSendOutcome.DENIED
				&& o.kind != VaultViewModel.BtcSendOutcome.BUSY;
	}

	static Outcome outcome(Context ctx, VaultViewModel.BtcSendOutcome o,
			@Nullable VaultViewModel.BtcSwapReview confirmed,
			@Nullable String keptIn, long now) {
		boolean sent = o.kind == VaultViewModel.BtcSendOutcome.SENT;
		boolean unsure = o.kind == VaultViewModel.BtcSendOutcome.UNCERTAIN;
		List<String> lines = new ArrayList<>();
		if (sent) {
			lines.add(keptIn == null
					? ctx.getString(R.string.eth_sw9_deposit_sent)
					: ctx.getString(R.string.eth_sw9_deposit_sent_kept,
					keptIn));
			if (o.message != null) lines.add(o.message);
		} else {
			lines.add(o.message != null ? o.message : ctx.getString(unsure
					? R.string.wallet_send_uncertain
					: R.string.wallet_send_failed));
		}
		List<String> ids = new ArrayList<>();
		if (o.txid != null) {
			ids.add(o.txid);
		} else if (unsure && confirmed != null) {
			ids.add(confirmed.txid);
		}
		boolean payment = (sent || unsure) && confirmed != null;
		return new Outcome(R.string.wallet_asset_bitcoin,
				ctx.getString(sent ? R.string.eth_swap_stage_sent : unsure
						? R.string.uw_btc_send_uncertain_title
						: R.string.uw_btc_send_failed_title), lines, payment,
				now, ctx.getString(sent ? R.string.eth_swf_amount_paid
						: R.string.eth_swf_amount),
				confirmed == null ? "" : amount(ThorAsset.BTC,
						BigInteger.valueOf(confirmed.amountSat)),
				payment ? ctx.getString(R.string.wallet_send_fee_label) : null,
				confirmed == null ? null : amount(ThorAsset.BTC,
						BigInteger.valueOf(confirmed.feeSat)),
				ids, confirmed == null ? ""
						: assetLabel(ctx, confirmed.swap.swap.to),
				confirmed == null ? "" : confirmed.swap.swap.destination,
				confirmed == null ? null : confirmed.swap.swap.to,
				confirmed == null ? null : ABOUT + amount(
						confirmed.swap.swap.to,
						confirmed.swap.swap.expectedOut(),
						confirmed.swap.checked.shownDecimals));
	}

	static VaultSecureScreen openResult(Context ctx, Outcome o) {
		return openResult(ctx, o, null);
	}

	static VaultSecureScreen openResult(Context ctx, Outcome o,
			@Nullable Runnable history) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		ViewGroup frame = screen.root.findViewById(R.id.vt_frame_content);
		View content = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_swap_result, frame, false);
		frame.addView(content);
		((TextView) screen.root.findViewById(R.id.vt_frame_title))
				.setText(o.title);
		((TextView) screen.root.findViewById(R.id.xr_frame_pill))
				.setText(o.coin);
		((TextView) content.findViewById(R.id.eth_swap_result_text)).setText(
				TextUtils.join("\n\n", o.lines));
		LinearLayout rows = content.findViewById(R.id.eth_swap_result_rows);
		if (o.payment) {
			row(ctx, rows, R.string.wallet_xmr_tx_date,
					DateUtils.formatDateTime(ctx, o.at,
							DateUtils.FORMAT_SHOW_DATE
									| DateUtils.FORMAT_SHOW_TIME
									| DateUtils.FORMAT_SHOW_YEAR));
			rowText(ctx, rows, o.amountLabel, o.amount);
			if (o.feeLabel != null && o.fee != null) {
				rowText(ctx, rows, o.feeLabel, o.fee);
			}
			SwapAsset to = o.to;
			String receive = o.receive;
			if (to != null && receive != null) {
				EthSwapNames.show(content.findViewById(
						R.id.eth_swap_result_asset), to);
				((TextView) content.findViewById(R.id.eth_swap_result_receive))
						.setText(receive);
				((TextView) content.findViewById(R.id.eth_swap_result_address))
						.setText(o.address);
				content.findViewById(R.id.eth_swap_result_payout)
						.setVisibility(View.VISIBLE);
			}
		}
		LinearLayout ids = content.findViewById(R.id.eth_swap_result_ids);
		for (String id : o.ids) {
			View row = LayoutInflater.from(screen.dialog.getContext()).inflate(
					R.layout.wtx_row_copy, ids, false);
			((TextView) row.findViewById(R.id.wtx_row_label))
					.setText(R.string.wallet_tx_id_label);
			((TextView) row.findViewById(R.id.wtx_row_value)).setText(id);
			row.findViewById(R.id.wtx_row_copy).setOnClickListener(v -> {
				SecureClipboard.copy(ctx, "swap", id);
				Toast.makeText(ctx, R.string.wallet_tx_id_copied,
						Toast.LENGTH_SHORT).show();
			});
			ids.addView(row);
		}
		content.findViewById(R.id.eth_swap_result_card).setVisibility(
				o.payment || !o.ids.isEmpty() ? View.VISIBLE : View.GONE);
		MaterialButton done = screen.root.findViewById(R.id.vt_frame_primary);
		done.setText(R.string.wallet_xmr_send_done);
		done.setOnClickListener(v -> screen.dialog.dismiss());
		MaterialButton more = screen.root.findViewById(R.id.vt_frame_secondary);
		if (history != null && o.payment) {
			more.setText(R.string.eth_sw9_history);
			more.setOnClickListener(v -> {
				screen.dialog.dismiss();
				history.run();
			});
		} else {
			more.setVisibility(View.GONE);
		}
		screen.root.findViewById(R.id.vt_frame_back).setOnClickListener(
				v -> screen.dialog.dismiss());
		return screen;
	}

	private static String zerionFee(Context ctx, SwapPlan s, BigInteger fee) {
		return s.affiliate == null
				? ctx.getString(R.string.eth_swap_review_fee_none)
				: amount(s.to, fee) + " (" + percent(ctx, s.affiliate.bps) + ")";
	}

	private static void fillSwap(Context ctx, View content, SwapPlan s,
			String paid, int decimals, boolean lowLiquidity,
			@Nullable String recipientName, List<SwapAsset> listed) {
		EthSwapNames.show(content.findViewById(R.id.eth_swap_review_pay_asset),
				SwapAsset.of(s.from));
		((TextView) content.findViewById(R.id.eth_swap_review_pay))
				.setText(paid);
		EthSwapNames.show(content.findViewById(
				R.id.eth_swap_review_receive_asset), s.to);
		((TextView) content.findViewById(R.id.eth_swap_review_receive)).setText(
				ABOUT + amount(s.to, s.expectedOut(), decimals));
		if (EthSwapNames.showsId(s.to)) {
			TextView pool = content.findViewById(R.id.eth_swap_review_pool);
			pool.setText(EthSwapNames.contractLine(s.to, listed));
			pool.setVisibility(View.VISIBLE);
		}
		boolean named = !s.outside() && recipientName != null
				&& !recipientName.isEmpty();
		((TextView) content.findViewById(R.id.eth_swap_review_destination))
				.setText(named ? recipientName : s.destination);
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
		if (lowLiquidity) {
			content.findViewById(R.id.eth_swap_review_low_liquidity)
					.setVisibility(View.VISIBLE);
		}
	}

	private static void timeRow(Context ctx, LinearLayout rows, long seconds) {
		String took = timeText(ctx, seconds);
		if (took != null) row(ctx, rows, R.string.eth_sw9_time, took);
	}

	private static String route(Context ctx, SwapPlan s) {
		return s.to.isRune()
				? ctx.getString(R.string.eth_swap_review_route_pool,
				s.from.pool())
				: ctx.getString(R.string.eth_swap_review_route_pools,
				s.from.pool(), s.to.pool());
	}

	private static void fillReview(Context ctx, View content,
			ThorSwapService.Review r, @Nullable String recipientName,
			List<SwapAsset> listed) {
		SwapPlan s = r.swap;
		fillSwap(ctx, content, s, amount(s.from, s.amountNative),
				r.checked.shownDecimals, r.checked.lowLiquidity, recipientName,
				listed);
		LinearLayout rows = content.findViewById(R.id.eth_swap_review_rows);
		row(ctx, rows, R.string.eth_sw9_minimum,
				amount(s.to, s.minimumOut(), r.checked.shownDecimals));
		row(ctx, rows, R.string.eth_sw9_network_fee_most,
				EthText.amount(WalletBalanceCache.Asset.ETH, r.plan.feeCap()));
		if (s.affiliate != null) {
			row(ctx, rows, R.string.eth_sw9_service_fee,
					zerionFee(ctx, s, r.affiliateFee()));
		}
		timeRow(ctx, rows, r.totalSwapSeconds());
		LinearLayout warnings = content.findViewById(R.id.eth_swap_review_warnings);
		for (EthSendPlan.Warning w : r.plan.warnings()) {
			TextView t = (TextView) LayoutInflater.from(ctx).inflate(
					R.layout.eth_row_warning, warnings, false);
			t.setText(EthText.warningText(w));
			warnings.addView(t);
		}
	}

	private static void fillBitcoinReview(Context ctx, View content,
			VaultViewModel.BtcSwapReview r, @Nullable String recipientName,
			List<SwapAsset> listed) {
		ThorSwapService.BitcoinReview b = r.swap;
		SwapPlan s = b.swap;
		fillSwap(ctx, content, s, amount(ThorAsset.BTC,
				BigInteger.valueOf(r.amountSat)), b.checked.shownDecimals,
				b.checked.lowLiquidity, recipientName, listed);
		LinearLayout rows = content.findViewById(R.id.eth_swap_review_rows);
		row(ctx, rows, R.string.eth_sw9_minimum,
				amount(s.to, s.minimumOut(), b.checked.shownDecimals));
		row(ctx, rows, R.string.eth_sw9_network_fee,
				amount(ThorAsset.BTC, BigInteger.valueOf(r.feeSat)));
		if (s.affiliate != null) {
			row(ctx, rows, R.string.eth_sw9_service_fee,
					zerionFee(ctx, s, b.affiliateFee()));
		}
		timeRow(ctx, rows, b.totalSwapSeconds());
	}

	private static void block(Context ctx, LinearLayout rows,
			@StringRes int label, String value) {
		View v = LayoutInflater.from(ctx).inflate(R.layout.eth_sw9_row_block,
				rows, false);
		((TextView) v.findViewById(R.id.eth_sw9_block_label)).setText(label);
		((TextView) v.findViewById(R.id.eth_sw9_block_value)).setText(value);
		rows.addView(v);
	}

	private static void note(Context ctx, LinearLayout notes,
			@StringRes int text, boolean warning) {
		TextView t = (TextView) LayoutInflater.from(ctx).inflate(
				R.layout.eth_sw9_note, notes, false);
		t.setText(text);
		if (warning) {
			t.setTextColor(MaterialColors.getColor(notes,
					R.attr.zerionColorDangerText));
		}
		notes.addView(t);
	}

	private static void swapNotes(Context ctx, LinearLayout notes, SwapPlan s,
			boolean lowLiquidity) {
		if (s.outside()) {
			note(ctx, notes, R.string.eth_swap_review_outside_warning, true);
		}
		if (codeUnread(s)) {
			note(ctx, notes, R.string.eth_swap_review_contract_note, true);
		}
		if (lowLiquidity) {
			note(ctx, notes, R.string.eth_swap_review_low_liquidity, true);
		}
	}

	private static void feeRows(Context ctx, LinearLayout rows, SwapPlan s,
			BigInteger liquidity, BigInteger outbound, BigInteger affiliate,
			int totalBps) {
		row(ctx, rows, R.string.eth_swap_review_fee_liquidity,
				amount(s.to, liquidity));
		row(ctx, rows, R.string.eth_swap_review_fee_outbound,
				amount(s.to, outbound));
		row(ctx, rows, R.string.eth_swap_review_fee_zerion,
				zerionFee(ctx, s, affiliate));
		row(ctx, rows, R.string.eth_swap_review_fee_swap_total,
				percent(ctx, totalBps));
	}

	private static void routeRows(Context ctx, LinearLayout rows, SwapPlan s) {
		row(ctx, rows, R.string.eth_swap_review_route, route(ctx, s));
		row(ctx, rows, R.string.eth_swap_review_expiry,
				DateUtils.formatDateTime(ctx, s.expiry * 1000L,
						DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
								| DateUtils.FORMAT_SHOW_YEAR));
		block(ctx, rows, s.outside() ? R.string.eth_swap_review_to_outside
				: R.string.eth_swap_review_to_address, s.destination);
		if (s.to.isToken()) {
			block(ctx, rows, R.string.eth_sw9_asset_id, s.to.pool());
		}
	}

	private static void fillDetails(Context ctx, View content,
			ThorSwapService.Review r) {
		SwapPlan s = r.swap;
		LinearLayout rows = content.findViewById(R.id.eth_sw9_details_rows);
		feeRows(ctx, rows, s, r.liquidityFee(), r.outboundFee(),
				r.affiliateFee(), r.totalBps());
		List<EthSendPlan.Step> steps = r.plan.steps();
		for (int i = 0; i < steps.size(); i++) {
			rowText(ctx, rows, ctx.getString(R.string.eth_swap_review_network_fee,
					i + 1), EthText.amount(WalletBalanceCache.Asset.ETH,
					steps.get(i).tx.maxFeeTotal()));
		}
		row(ctx, rows, R.string.eth_swap_review_network_total,
				EthText.amount(WalletBalanceCache.Asset.ETH, r.plan.feeCap()));
		routeRows(ctx, rows, s);
		block(ctx, rows, R.string.eth_swap_review_deposit_address, s.vault);
		block(ctx, rows, R.string.eth_swap_review_router,
				s.router == null ? "" : s.router.toChecksumString());
		LinearLayout notes = content.findViewById(R.id.eth_sw9_details_notes);
		swapNotes(ctx, notes, s, r.checked.lowLiquidity);
		if (s.from.isToken()) {
			note(ctx, notes, R.string.eth_swap_review_approval_note, false);
		}
		note(ctx, notes, R.string.eth_swap_review_streaming, false);
		note(ctx, notes, R.string.eth_sw9_notice_network, false);
	}

	private static void fillBitcoinDetails(Context ctx, View content,
			VaultViewModel.BtcSwapReview r) {
		ThorSwapService.BitcoinReview b = r.swap;
		SwapPlan s = b.swap;
		LinearLayout rows = content.findViewById(R.id.eth_sw9_details_rows);
		feeRows(ctx, rows, s, b.liquidityFee(), b.outboundFee(),
				b.affiliateFee(), b.totalBps());
		row(ctx, rows, R.string.eth_swap_review_btc_fee,
				ctx.getString(R.string.eth_swap_review_btc_fee_value,
						amount(ThorAsset.BTC, BigInteger.valueOf(r.feeSat)),
						BigDecimal.valueOf(r.feeRateSatPerVb)
								.setScale(1, RoundingMode.DOWN)
								.stripTrailingZeros().toPlainString()));
		routeRows(ctx, rows, s);
		block(ctx, rows, R.string.eth_swap_review_deposit_address, r.vault);
		block(ctx, rows, R.string.eth_swap_review_memo, r.memo);
		LinearLayout notes = content.findViewById(R.id.eth_sw9_details_notes);
		swapNotes(ctx, notes, s, b.checked.lowLiquidity);
		note(ctx, notes, R.string.eth_swap_review_btc_note, false);
		note(ctx, notes, R.string.eth_swap_review_streaming, false);
		note(ctx, notes, R.string.eth_sw9_notice_network, false);
	}

	private static void row(Context ctx, LinearLayout rows, @StringRes int label,
			String value) {
		rowText(ctx, rows, ctx.getString(label), value);
	}

	private static void rowText(Context ctx, LinearLayout rows, String label,
			String value) {
		View v = LayoutInflater.from(ctx).inflate(R.layout.eth_sw9_row_pair,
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

	private static int length(EditText e) {
		Editable ed = e.getText();
		return ed == null ? 0 : ed.length();
	}

	static void wipe(@Nullable char[] c) {
		if (c != null) Arrays.fill(c, '\0');
	}
}
