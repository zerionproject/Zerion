package com.professor.zerion.android.vault.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.settings.TransferQrScannerActivity;
import com.professor.zerion.android.util.ActionSheet;
import com.professor.zerion.android.util.SecureClipboard;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthPoisonGuard;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.inject.Inject;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class EthWalletDetailFragment extends BaseFragment {

	public static final String TAG = "EthWalletDetailFragment";

	static final String RATIO_CURRENCY = "USD";

	private static final String ARG_ID = "walletId";
	private static final String ARG_NAME = "walletName";
	private static final String ARG_PASSWORD = "walletHasPassword";

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private EthViewModel viewModel;
	private String walletId = "";
	private String walletName = "";
	private boolean hasPassword;
	private LinearLayout balanceRows;
	private TextView balanceStatus;
	private View gasNote;
	private LinearLayout historyContainer;
	private View historyEmpty;
	private TextView title;
	private boolean nodesRequested;
	private boolean leaving;
	@Nullable
	private Dialog busyDialog;
	@Nullable
	private VaultSecureScreen sendScreen;
	@Nullable
	private EthSendReviewDialog review;
	@Nullable
	private String pasted;
	private final List<Dialog> trackedDialogs = new ArrayList<>();

	private final ActivityResultLauncher<Intent> scanLauncher =
			registerForActivityResult(
					new ActivityResultContracts.StartActivityForResult(),
					result -> {
						if (result.getResultCode() != Activity.RESULT_OK
								|| result.getData() == null) {
							return;
						}
						String link = result.getData().getStringExtra(
								TransferQrScannerActivity.EXTRA_SCANNED_LINK);
						String address = link == null ? null
								: scannedAddress(link);
						if (address == null) {
							toast(getString(R.string.eth_scan_invalid));
							return;
						}
						if (sendScreen != null && sendScreen.dialog.isShowing()) {
							pasted = null;
							((EditText) sendScreen.find(R.id.eth_send_address))
									.setText(address);
						}
					});

	public static EthWalletDetailFragment newInstance(String walletId,
			String walletName, boolean walletHasPassword) {
		EthWalletDetailFragment f = new EthWalletDetailFragment();
		Bundle b = new Bundle();
		b.putString(ARG_ID, walletId);
		b.putString(ARG_NAME, walletName);
		b.putBoolean(ARG_PASSWORD, walletHasPassword);
		f.setArguments(b);
		return f;
	}

	@Override
	public String getUniqueTag() {
		return TAG;
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
	}

	@Nullable
	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(EthViewModel.class);
		Bundle args = getArguments();
		if (args != null) {
			walletId = args.getString(ARG_ID, "");
			walletName = args.getString(ARG_NAME, "");
			hasPassword = args.getBoolean(ARG_PASSWORD, true);
		}
		View v = inflater.inflate(R.layout.fragment_eth_detail, container,
				false);
		title = v.findViewById(R.id.eth_header_title);
		title.setText(walletName);
		balanceRows = v.findViewById(R.id.eth_balance_rows);
		balanceStatus = v.findViewById(R.id.eth_balance_status);
		gasNote = v.findViewById(R.id.eth_gas_note);
		historyContainer = v.findViewById(R.id.eth_history_container);
		historyEmpty = v.findViewById(R.id.eth_history_empty);
		v.findViewById(R.id.eth_back).setOnClickListener(x -> {
			viewModel.close();
			leave();
		});
		v.findViewById(R.id.eth_settings).setOnClickListener(
				x -> showSettings());
		v.findViewById(R.id.eth_btn_receive).setOnClickListener(
				x -> askReceive());
		v.findViewById(R.id.eth_btn_send).setOnClickListener(
				x -> viewModel.checkSender(walletId));
		v.findViewById(R.id.eth_btn_refresh).setOnClickListener(
				x -> viewModel.refresh(walletId));
		observe();
		return v;
	}

	@Override
	public void onStart() {
		super.onStart();
		if (!walletOpen()) {
			leave();
			return;
		}
		viewModel.showCached(walletId);
		viewModel.startPolling(walletId);
	}

	@Override
	public void onStop() {
		viewModel.stopPolling();
		if (review != null) {
			review.dialog.cancel();
			review = null;
		}
		super.onStop();
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		dismissBusy();
		for (Dialog d : new ArrayList<>(trackedDialogs)) {
			try {
				if (d.isShowing()) d.dismiss();
			} catch (RuntimeException ignored) {
			}
		}
		trackedDialogs.clear();
		sendScreen = null;
	}

	private boolean walletOpen() {
		return !walletId.isEmpty() && viewModel.sectionOpen()
				&& walletId.equals(viewModel.openWalletId());
	}

	private void leave() {
		if (leaving || !isAdded()) return;
		leaving = true;
		showNextFragment(EthWalletFragment.newInstance());
	}

	private void observe() {
		viewModel.getSection().observe(getViewLifecycleOwner(), s -> {
			if (s != null && s != EthViewModel.Section.OPEN) leave();
		});
		viewModel.getBalances().observe(getViewLifecycleOwner(),
				this::renderBalances);
		viewModel.getHistory().observe(getViewLifecycleOwner(),
				this::renderHistory);
		viewModel.getBusy().observe(getViewLifecycleOwner(), busy -> {
			if (busy != null && busy) showBusy();
			else dismissBusy();
		});
		viewModel.getError().observe(getViewLifecycleOwner(), ev -> {
			Integer res = ev == null ? null : ev.getIfNotHandled();
			if (res != null) showError(res);
		});
		viewModel.getReceive().observe(getViewLifecycleOwner(), ev -> {
			EthAddress a = ev == null ? null : ev.getIfNotHandled();
			if (a != null) showReceive(a);
		});
		viewModel.getConfirm().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Confirm c = ev == null ? null : ev.getIfNotHandled();
			if (c != null) askConfirmation(c);
		});
		viewModel.getPlan().observe(getViewLifecycleOwner(), ev -> {
			EthSendPlan p = ev == null ? null : ev.getIfNotHandled();
			if (p != null) showReview(p);
		});
		viewModel.getSent().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Sent s = ev == null ? null : ev.getIfNotHandled();
			if (s != null) showResult(s);
		});
		viewModel.getPhrase().observe(getViewLifecycleOwner(), ev -> {
			char[] words = ev == null ? null : ev.getIfNotHandled();
			if (words != null) {
				track(RecoveryPhraseDialog.create(requireContext(), walletName,
						words)).show();
			}
		});
		viewModel.getRenamed().observe(getViewLifecycleOwner(), ev -> {
			String name = ev == null ? null : ev.getIfNotHandled();
			if (name != null) {
				walletName = name;
				title.setText(name);
				Bundle args = getArguments();
				if (args != null) args.putString(ARG_NAME, name);
			}
		});
		viewModel.getPasswordChanged().observe(getViewLifecycleOwner(), ev -> {
			String id = ev == null ? null : ev.getIfNotHandled();
			if (id != null) {
				toast(getString(R.string.eth_password_changed));
				viewModel.close();
				leave();
			}
		});
		viewModel.getDeleted().observe(getViewLifecycleOwner(), ev -> {
			String id = ev == null ? null : ev.getIfNotHandled();
			if (id != null) {
				toast(getString(R.string.wallet_deleted));
				leave();
			}
		});
		viewModel.getDeleteCheck().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.DeleteCheck c = ev == null ? null : ev.getIfNotHandled();
			if (c != null && c.walletId.equals(walletId)) askDelete(c);
		});
		viewModel.getSenderChecked().observe(getViewLifecycleOwner(), ev -> {
			Boolean distinct = ev == null ? null : ev.getIfNotHandled();
			if (distinct == null) return;
			if (distinct) showSendForm();
			else showError(R.string.eth_error_send_node);
		});
		viewModel.getNodeConfig().observe(getViewLifecycleOwner(), cfg -> {
			if (cfg == null || !nodesRequested) return;
			nodesRequested = false;
			track(EthNodeSettings.open(requireContext(), cfg,
					EthWalletFragment.nodeHost(viewModel)).dialog).show();
		});
	}

	private void showError(@StringRes int res) {
		if (!isAdded()) return;
		if (res == R.string.eth_error_send_node
				|| res == R.string.eth_error_wrong_chain
				|| res == R.string.eth_error_sources) {
			track(new SecureAlertDialogBuilder(requireContext())
					.setMessage(res)
					.setPositiveButton(R.string.eth_nodes_title,
							(d, w) -> openNodeSettings())
					.setNegativeButton(android.R.string.cancel, null)
					.create()).show();
			return;
		}
		toast(getString(res));
	}

	private void openNodeSettings() {
		nodesRequested = true;
		viewModel.loadNodeConfig();
	}

	static List<WalletBalanceCache.Asset> shownAssets() {
		List<WalletBalanceCache.Asset> out = new ArrayList<>();
		out.add(WalletBalanceCache.Asset.ETH);
		for (EthTokens.Token t : EthTokens.enabled()) {
			if (t.asset == WalletBalanceCache.Asset.DAI
					|| t.asset == WalletBalanceCache.Asset.USDT) {
				out.add(t.asset);
			}
		}
		return out;
	}

	static boolean needsGas(@Nullable EthBalances b) {
		if (b == null) return false;
		if (b.getOrZero(WalletBalanceCache.Asset.ETH).signum() > 0) return false;
		for (WalletBalanceCache.Asset a : shownAssets()) {
			if (a != WalletBalanceCache.Asset.ETH
					&& b.getOrZero(a).signum() > 0) {
				return true;
			}
		}
		return false;
	}

	@VisibleForTesting
	void renderBalances(@Nullable EthBalances b) {
		if (!isAdded()) return;
		balanceRows.removeAllViews();
		LayoutInflater inf = LayoutInflater.from(requireContext());
		boolean anyUnconfirmed = false;
		for (WalletBalanceCache.Asset a : shownAssets()) {
			View row = inf.inflate(R.layout.eth_row_asset, balanceRows, false);
			TextView amount = row.findViewById(R.id.eth_asset_amount);
			TextView state = row.findViewById(R.id.eth_asset_state);
			BigInteger v = b == null ? null : b.get(a);
			amount.setText(v == null ? getString(R.string.eth_amount_unknown,
					a.symbol) : EthText.amount(a, v));
			boolean confirmed = b != null && v != null && b.isConfirmed(a);
			if (!confirmed) anyUnconfirmed = true;
			state.setText(confirmed ? "" : getString(R.string.eth_not_confirmed));
			state.setVisibility(confirmed ? View.GONE : View.VISIBLE);
			row.setContentDescription(amount.getText() + (confirmed ? ""
					: ", " + getString(R.string.eth_not_confirmed)));
			balanceRows.addView(row);
		}
		balanceStatus.setText(b == null || b.isEmpty()
				? R.string.eth_balance_unknown : anyUnconfirmed
				? R.string.eth_balance_unconfirmed : R.string.eth_balance_confirmed);
		gasNote.setVisibility(needsGas(b) ? View.VISIBLE : View.GONE);
	}

	@VisibleForTesting
	void renderHistory(@Nullable List<EthWallet.HistoryRow> rows) {
		if (!isAdded()) return;
		historyContainer.removeAllViews();
		int small = 0;
		int shown = 0;
		LayoutInflater inf = LayoutInflater.from(requireContext());
		if (rows != null) {
			for (EthWallet.HistoryRow r : rows) {
				if (r.visibility == EthPoisonGuard.Row.HIDDEN) continue;
				if (r.visibility == EthPoisonGuard.Row.SMALL_INCOMING) {
					small++;
					continue;
				}
				historyContainer.addView(historyRow(inf, r));
				shown++;
			}
		}
		if (small > 0) {
			TextView t = new TextView(requireContext());
			t.setText(getString(R.string.eth_history_small_hidden, small));
			t.setTextAppearance(R.style.TextAppearance_Zerion_BodySmall);
			t.setMinHeight(dp(48));
			t.setGravity(Gravity.CENTER_VERTICAL);
			historyContainer.addView(t);
		}
		historyEmpty.setVisibility(shown == 0 && small == 0 ? View.VISIBLE
				: View.GONE);
	}

	private View historyRow(LayoutInflater inf, EthWallet.HistoryRow r) {
		View row = inf.inflate(R.layout.item_vault_wallet_tx, historyContainer,
				false);
		ImageView icon = row.findViewById(R.id.tx_direction_icon);
		TextView amount = row.findViewById(R.id.tx_amount);
		TextView sub = row.findViewById(R.id.tx_txid);
		TextView status = row.findViewById(R.id.tx_status);
		boolean in = r.direction == EthWallet.HistoryRow.Direction.IN;
		status.setText(EthText.stateLabel(r));
		if (EthText.warns(r)) {
			status.setTextColor(getResources().getColor(
					R.color.zerion_warning_text, null));
		}
		if (r.direction == EthWallet.HistoryRow.Direction.GAP) {
			icon.setImageResource(R.drawable.ic_warning);
			icon.setColorFilter(getResources().getColor(
					R.color.zerion_warning_text, null));
			amount.setText(R.string.eth_history_gap);
			sub.setText(r.fromBlock == null || r.block == null ? ""
					: getString(R.string.eth_history_gap_blocks,
					r.fromBlock.toString(), r.block.toString()));
			row.setContentDescription(amount.getText() + ", " + sub.getText());
			return row;
		}
		icon.setImageResource(in ? R.drawable.ic_call_received
				: R.drawable.ic_call_made);
		icon.setColorFilter(getResources().getColor(in
				? R.color.zerion_success_text
				: R.color.zerion_destructive_text, null));
		amount.setText((in ? "+" : "-") + EthText.amount(r.asset, r.amount));
		byte[] hash = r.txHash();
		sub.setText(hash == null ? "" : EthText.shortHash(hash));
		row.setContentDescription(amount.getText() + ", " + status.getText());
		row.setMinimumHeight(dp(48));
		row.setOnClickListener(x -> showTxDetails(r));
		return row;
	}

	private void showTxDetails(EthWallet.HistoryRow r) {
		Context ctx = requireContext();
		StringBuilder sb = new StringBuilder();
		sb.append(getString(EthText.stateLabel(r)));
		sb.append("\n\n").append(EthText.amount(r.asset, r.amount));
		if (r.counterparty != null) {
			sb.append("\n\n").append(getString(r.direction
					== EthWallet.HistoryRow.Direction.IN ? R.string.eth_tx_from
					: R.string.eth_tx_to)).append('\n')
					.append(EthText.grouped(r.counterparty));
		}
		byte[] hash = r.txHash();
		if (hash != null) {
			sb.append("\n\n").append(getString(R.string.eth_tx_hash))
					.append('\n').append(EthText.hash(hash));
		}
		if (r.block != null) {
			sb.append("\n\n").append(getString(R.string.eth_tx_block,
					r.block.toString()));
		}
		if (r.stuck) {
			sb.append("\n\n").append(getString(R.string.eth_tx_stuck_note));
		}
		if (r.state == EthJournal.State.POSSIBLY_SENT) {
			sb.append("\n\n").append(getString(R.string.eth_tx_possibly_note));
		}
		ActionSheet sheet = new ActionSheet(ctx)
				.title(getString(R.string.eth_tx_title))
				.subtitle(sb.toString());
		if (hash != null) {
			String h = EthText.hash(hash);
			sheet.action(R.drawable.ic_copy, R.string.eth_tx_copy_hash, () -> {
				SecureClipboard.copy(ctx, "ethereum", h);
				toast(getString(R.string.eth_copied));
			});
		}
		if (r.replaceable && hash != null) {
			sheet.action(R.drawable.ic_call_made, R.string.eth_tx_speed_up,
					() -> viewModel.prepareSpeedUp(walletId, hash.clone()));
			sheet.danger(R.drawable.ic_close, R.string.eth_tx_cancel,
					() -> viewModel.prepareCancel(walletId, hash.clone()));
		}
		track(sheet.create()).show();
	}

	private void askReceive() {
		if (!hasPassword) {
			viewModel.showReceive(walletId, null);
			return;
		}
		askSecret(R.string.eth_receive_title, R.string.eth_receive_password_body,
				R.string.wallet_password_prompt, false,
				pw -> viewModel.showReceive(walletId, pw));
	}

	private void showReceive(EthAddress a) {
		EthReceiveScreen screen = EthReceiveScreen.open(requireContext(), a,
				needsGas(viewModel.getBalances().getValue()),
				new EthReceiveScreen.Host() {
					@Override
					public void copy(String address) {
						SecureClipboard.copy(requireContext(), "ethereum",
								address);
						toast(getString(R.string.eth_address_copied));
					}

					@Override
					public void share(String address) {
						Intent i = new Intent(Intent.ACTION_SEND);
						i.setType("text/plain");
						i.putExtra(Intent.EXTRA_TEXT, address);
						startActivity(Intent.createChooser(i,
								getString(R.string.eth_share)));
					}
				});
		track(screen.dialog).show();
	}

	@Nullable
	static String scannedAddress(String link) {
		String t = link.trim();
		if (t.regionMatches(true, 0, "ethereum:", 0, 9)) t = t.substring(9);
		if (t.regionMatches(true, 0, "pay-", 0, 4)) return null;
		int end = t.length();
		for (char c : new char[] {'@', '?', '/'}) {
			int i = t.indexOf(c);
			if (i >= 0 && i < end) end = i;
		}
		t = t.substring(0, end);
		return EthAddress.form(t) == EthAddress.Form.MALFORMED ? null : t;
	}

	@Nullable
	static BigInteger parseAmount(WalletBalanceCache.Asset asset, String text) {
		try {
			BigInteger v = EthTokens.parseAmount(text, asset.decimals);
			return v.signum() > 0 ? v : null;
		} catch (IllegalArgumentException | ArithmeticException e) {
			return null;
		}
	}

	private void showSendForm() {
		if (!walletOpen()) {
			leave();
			return;
		}
		Context ctx = requireContext();
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		sendScreen = screen;
		pasted = null;
		ViewGroup frame = screen.find(R.id.vt_frame_content);
		View form = LayoutInflater.from(screen.dialog.getContext()).inflate(
				R.layout.eth_send_form, frame, false);
		frame.addView(form);
		((TextView) screen.find(R.id.vt_frame_title)).setText(
				R.string.eth_send_title);
		((TextView) screen.find(R.id.xr_frame_pill)).setText(
				R.string.eth_asset_name);
		MaterialButtonToggleGroup assets = form.findViewById(R.id.eth_asset_group);
		MaterialButtonToggleGroup speed = form.findViewById(R.id.eth_speed_group);
		TextView available = form.findViewById(R.id.eth_send_available);
		TextInputLayout addressLayout = form.findViewById(R.id.eth_til_address);
		TextInputEditText address = form.findViewById(R.id.eth_send_address);
		TextInputLayout amountLayout = form.findViewById(R.id.eth_til_amount);
		TextInputEditText amount = form.findViewById(R.id.eth_send_amount);
		View tokenGas = form.findViewById(R.id.eth_send_gas_note);
		List<WalletBalanceCache.Asset> shown = shownAssets();
		form.findViewById(R.id.eth_asset_dai).setVisibility(
				shown.contains(WalletBalanceCache.Asset.DAI) ? View.VISIBLE
						: View.GONE);
		form.findViewById(R.id.eth_asset_usdt).setVisibility(
				shown.contains(WalletBalanceCache.Asset.USDT) ? View.VISIBLE
						: View.GONE);
		assets.check(R.id.eth_asset_eth);
		speed.check(R.id.eth_speed_normal);
		Runnable showAsset = () -> {
			WalletBalanceCache.Asset a = assetFor(assets.getCheckedButtonId());
			EthBalances b = viewModel.getBalances().getValue();
			BigInteger have = b == null ? null : b.get(a);
			available.setText(have == null ? getString(R.string.eth_amount_unknown,
					a.symbol) : getString(R.string.eth_send_available,
					EthText.amount(a, have)));
			tokenGas.setVisibility(a == WalletBalanceCache.Asset.ETH ? View.GONE
					: View.VISIBLE);
			amountLayout.setSuffixText(a.symbol);
		};
		assets.addOnButtonCheckedListener((g, id, checked) -> {
			if (checked) showAsset.run();
		});
		showAsset.run();
		addressLayout.setEndIconOnClickListener(x -> launchScanner());
		form.findViewById(R.id.eth_send_paste).setOnClickListener(x -> {
			String clip = clipboardText();
			if (clip == null || clip.isEmpty()) {
				toast(getString(R.string.eth_clipboard_empty));
				return;
			}
			pasted = clip;
			address.setText(clip);
		});
		MaterialButton primary = screen.find(R.id.vt_frame_primary);
		MaterialButton secondary = screen.find(R.id.vt_frame_secondary);
		primary.setText(R.string.eth_send_review);
		secondary.setText(android.R.string.cancel);
		secondary.setOnClickListener(x -> screen.dialog.dismiss());
		screen.find(R.id.vt_frame_back).setOnClickListener(
				x -> screen.dialog.dismiss());
		primary.setOnClickListener(x -> {
			WalletBalanceCache.Asset a = assetFor(assets.getCheckedButtonId());
			String to = address.getText() == null ? ""
					: address.getText().toString().trim();
			addressLayout.setError(null);
			amountLayout.setError(null);
			if (EthAddress.form(to) == EthAddress.Form.MALFORMED) {
				addressLayout.setError(getString(R.string.eth_error_malformed));
				return;
			}
			BigInteger value = parseAmount(a, amount.getText() == null ? ""
					: amount.getText().toString());
			if (value == null) {
				amountLayout.setError(getString(R.string.eth_error_amount));
				return;
			}
			if (pasted != null && !pasted.equals(to)) pasted = null;
			viewModel.prepare(walletId, new EthWallet.SendRequest(a, to, value,
					false, false, null,
					speed.getCheckedButtonId() == R.id.eth_speed_fast),
					RATIO_CURRENCY);
		});
		screen.dialog.setOnDismissListener(d -> {
			if (sendScreen == screen) sendScreen = null;
		});
		track(screen.dialog).show();
	}

	static WalletBalanceCache.Asset assetFor(int buttonId) {
		if (buttonId == R.id.eth_asset_dai) return WalletBalanceCache.Asset.DAI;
		if (buttonId == R.id.eth_asset_usdt) return WalletBalanceCache.Asset.USDT;
		return WalletBalanceCache.Asset.ETH;
	}

	static EthWallet.SendRequest confirmed(EthWallet.SendRequest r,
			EthWalletException.Reason reason, @Nullable String retyped) {
		return new EthWallet.SendRequest(r.asset, r.destination, r.amount,
				r.noChecksumConfirmed
						|| reason == EthWalletException.Reason.CONFIRM_NO_CHECKSUM,
				r.contractConfirmed
						|| reason == EthWalletException.Reason.CONFIRM_CONTRACT,
				reason == EthWalletException.Reason.LOOKALIKE ? retyped
						: r.lookalikeRetyped,
				r.fast);
	}

	private void askConfirmation(EthViewModel.Confirm c) {
		Context ctx = requireContext();
		switch (c.reason) {
			case CONFIRM_NO_CHECKSUM: {
				EthAddress a = EthAddress.tryParse(c.request.destination);
				if (a == null) {
					toast(getString(R.string.eth_error_malformed));
					return;
				}
				track(EthSendReviewDialog.confirmNoChecksum(ctx, a,
						() -> prepareAgain(c, null)));
				break;
			}
			case CONFIRM_CONTRACT:
				track(EthSendReviewDialog.confirmContract(ctx,
						() -> prepareAgain(c, null)));
				break;
			case LOOKALIKE:
				track(EthSendReviewDialog.confirmLookalike(ctx,
						retyped -> prepareAgain(c, retyped)));
				break;
			default:
				toast(getString(EthErrorText.messageFor(c.reason)));
		}
	}

	private void prepareAgain(EthViewModel.Confirm c, @Nullable String retyped) {
		viewModel.prepare(walletId, confirmed(c.request, c.reason, retyped),
				RATIO_CURRENCY);
	}

	private void showReview(EthSendPlan plan) {
		if (review != null) review.dialog.cancel();
		String pastedNow = pasted;
		review = EthSendReviewDialog.open(requireContext(), plan, hasPassword,
				viewModel.credentialIsPin(), pastedNow, this::clipboardText,
				new EthSendReviewDialog.Host() {
					@Override
					public void authorize(char[] credential,
							@Nullable char[] walletPassword) {
						review = null;
						if (sendScreen != null) sendScreen.dialog.dismiss();
						viewModel.authorizeAndSend(plan, credential,
								walletPassword);
					}

					@Override
					public void cancelled() {
						review = null;
					}
				});
		track(review.dialog).show();
	}

	@StringRes
	static int resultTitle(EthWallet.SendResult r) {
		if (r.states.contains(EthJournal.State.POSSIBLY_SENT)) {
			return R.string.eth_result_possibly_sent;
		}
		if (!r.anySent()) return R.string.eth_result_not_sent;
		if (r.states.contains(EthJournal.State.NOT_SENT)) {
			return R.string.eth_result_partly_sent;
		}
		return R.string.eth_result_sent;
	}

	@StringRes
	static int resultBody(EthWallet.SendResult r) {
		if (r.states.contains(EthJournal.State.POSSIBLY_SENT)) {
			return R.string.eth_result_possibly_sent_body;
		}
		if (!r.anySent()) return R.string.eth_result_not_sent_body;
		if (r.states.contains(EthJournal.State.NOT_SENT)) {
			return R.string.eth_result_partly_sent_body;
		}
		return R.string.eth_result_sent_body;
	}

	private void showResult(EthViewModel.Sent s) {
		StringBuilder sb = new StringBuilder(getString(resultBody(s.result)));
		for (byte[] h : s.result.txHashes()) {
			sb.append("\n\n").append(EthText.hash(h));
		}
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(resultTitle(s.result))
				.setMessage(sb.toString())
				.setPositiveButton(android.R.string.ok, null)
				.create()).show();
	}

	private void showSettings() {
		track(new ActionSheet(requireContext())
				.title(walletName)
				.action(R.drawable.ic_settings, R.string.eth_nodes_title,
						this::openNodeSettings)
				.action(R.drawable.ic_key, R.string.eth_show_phrase,
						this::askPhrase)
				.action(R.drawable.ic_edit, R.string.eth_rename,
						this::askRename)
				.action(R.drawable.ic_lock, R.string.eth_change_password,
						this::askChangePassword)
				.danger(R.drawable.ic_delete, R.string.wallet_delete,
						() -> viewModel.prepareDelete(walletId))
				.create()).show();
	}

	private void askPhrase() {
		if (hasPassword) {
			askSecret(R.string.eth_show_phrase, R.string.eth_show_phrase_body,
					R.string.wallet_password_prompt, false,
					pw -> viewModel.revealPhrase(walletId, true, pw));
		} else {
			askSecret(R.string.eth_show_phrase, R.string.eth_show_phrase_body,
					R.string.eth_section_credential_hint, true,
					c -> viewModel.revealPhrase(walletId, false, c));
		}
	}

	private void askRename() {
		LinearLayout box = column();
		EditText name = field(box, new TextInputLayout(requireContext()),
				R.string.wallet_name_hint, false);
		name.setText(walletName);
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.eth_rename)
				.setView(box)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					String nm = name.getText() == null ? ""
							: name.getText().toString().trim();
					if (nm.isEmpty()) {
						toast(getString(R.string.eth_error_input));
						return;
					}
					viewModel.rename(walletId, nm);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.create()).show();
	}

	private void askChangePassword() {
		Context ctx = requireContext();
		LinearLayout box = column();
		EditText old = hasPassword ? field(box, new TextInputLayout(ctx),
				R.string.eth_password_current, true) : null;
		EditText next = field(box, new TextInputLayout(ctx),
				R.string.eth_password_new, true);
		EditText again = field(box, new TextInputLayout(ctx),
				R.string.wallet_auth_confirm, true);
		AlertDialog dlg = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_change_password)
				.setView(box)
				.setPositiveButton(android.R.string.ok, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(x -> {
					char[] o = old == null ? new char[0]
							: EthSendReviewDialog.chars(old);
					char[] n1 = EthSendReviewDialog.chars(next);
					char[] n2 = EthSendReviewDialog.chars(again);
					boolean ok = (old == null || o.length > 0) && n1.length > 0
							&& Arrays.equals(n1, n2);
					Arrays.fill(n2, '\0');
					if (!ok) {
						Arrays.fill(o, '\0');
						Arrays.fill(n1, '\0');
						toast(getString(R.string.eth_create_invalid));
						return;
					}
					dlg.dismiss();
					viewModel.changePassword(walletId, o, n1);
				}));
		dlg.setOnDismissListener(d -> {
			if (old != null) clear(old);
			clear(next);
			clear(again);
		});
		track(dlg).show();
	}

	@VisibleForTesting
	AlertDialog askDelete(EthViewModel.DeleteCheck check) {
		Context ctx = requireContext();
		boolean pending = check.pending;
		boolean funds = check.holdsFunds;
		LinearLayout box = column();
		TextView body = new TextView(ctx);
		StringBuilder sb = new StringBuilder(getString(R.string.eth_delete_body));
		if (funds) sb.append("\n\n").append(getString(R.string.eth_delete_funds));
		if (pending) {
			sb.append("\n\n").append(getString(R.string.eth_delete_pending));
		}
		body.setText(sb.toString());
		body.setTextAppearance(R.style.TextAppearance_Zerion_Body);
		box.addView(body);
		MaterialCheckBox ack = new MaterialCheckBox(ctx);
		ack.setText(R.string.eth_delete_pending_ack);
		ack.setMinHeight(dp(48));
		ack.setVisibility(pending ? View.VISIBLE : View.GONE);
		box.addView(ack);
		TextInputLayout credLayout = new TextInputLayout(ctx);
		EditText cred = field(box, credLayout,
				R.string.eth_section_credential_hint, true);
		cred.setInputType(EthPasswordPrompt.inputType(
				viewModel.credentialIsPin()));
		EditText pw = hasPassword ? field(box, new TextInputLayout(ctx),
				R.string.eth_wallet_password_hint, true) : null;
		ScrollView scroll = new ScrollView(ctx);
		scroll.addView(box);
		AlertDialog dlg = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_delete_title)
				.setView(scroll)
				.setPositiveButton(R.string.wallet_delete, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(x -> {
					if (pending && !ack.isChecked()) {
						toast(getString(R.string.eth_delete_pending_needed));
						return;
					}
					char[] c = EthSendReviewDialog.chars(cred);
					char[] p = pw == null ? null : EthSendReviewDialog.chars(pw);
					if (c.length == 0 || (p != null && p.length == 0)) {
						Arrays.fill(c, '\0');
						if (p != null) Arrays.fill(p, '\0');
						credLayout.setError(getString(
								R.string.vault_password_required));
						return;
					}
					dlg.dismiss();
					viewModel.delete(walletId, c, p, pending && ack.isChecked());
				}));
		dlg.setOnDismissListener(d -> {
			clear(cred);
			if (pw != null) clear(pw);
		});
		track(dlg).show();
		return dlg;
	}

	private void askSecret(@StringRes int titleRes, @StringRes int bodyRes,
			@StringRes int hint, boolean sectionCredential,
			EthPasswordPrompt.Use use) {
		track(EthPasswordPrompt.create(requireContext(), titleRes, bodyRes, hint,
				sectionCredential && viewModel.credentialIsPin(),
				android.R.string.ok, use)).show();
	}

	@Nullable
	private String clipboardText() {
		if (!isAdded()) return null;
		ClipboardManager cm = (ClipboardManager) requireContext()
				.getSystemService(Context.CLIPBOARD_SERVICE);
		if (cm == null) return null;
		ClipData clip = cm.getPrimaryClip();
		if (clip == null || clip.getItemCount() == 0) return null;
		CharSequence cs = clip.getItemAt(0).coerceToText(requireContext());
		return cs == null ? null : cs.toString().trim();
	}

	private void launchScanner() {
		if (getActivity() instanceof VaultActivity) {
			((VaultActivity) getActivity()).setExpectingChildResult();
		}
		Intent i = new Intent(requireContext(), TransferQrScannerActivity.class);
		i.putExtra(TransferQrScannerActivity.EXTRA_ACCEPT_ANY, true);
		scanLauncher.launch(i);
	}

	private void showBusy() {
		if (busyDialog != null && busyDialog.isShowing()) return;
		LinearLayout box = new LinearLayout(requireContext());
		box.setOrientation(LinearLayout.HORIZONTAL);
		box.setGravity(Gravity.CENTER_VERTICAL);
		int p = dp(24);
		box.setPadding(p, p, p, p);
		box.addView(new ProgressBar(requireContext()));
		TextView t = new TextView(requireContext());
		t.setText(R.string.eth_working);
		t.setPadding(dp(16), 0, 0, 0);
		box.addView(t);
		busyDialog = new SecureAlertDialogBuilder(requireContext())
				.setView(box)
				.setCancelable(false)
				.create();
		busyDialog.show();
	}

	private void dismissBusy() {
		if (busyDialog != null) {
			busyDialog.dismiss();
			busyDialog = null;
		}
	}

	private <T extends Dialog> T track(T d) {
		trackedDialogs.add(d);
		return d;
	}

	private LinearLayout column() {
		LinearLayout box = new LinearLayout(requireContext());
		box.setOrientation(LinearLayout.VERTICAL);
		int p = dp(20);
		box.setPadding(p, dp(8), p, 0);
		return box;
	}

	private TextInputEditText field(LinearLayout parent, TextInputLayout til,
			@StringRes int hint, boolean password) {
		TextInputEditText et = new TextInputEditText(til.getContext());
		et.setHint(hint);
		et.setSaveEnabled(false);
		if (password) {
			et.setInputType(InputType.TYPE_CLASS_TEXT
					| InputType.TYPE_TEXT_VARIATION_PASSWORD);
		}
		til.addView(et);
		parent.addView(til);
		return et;
	}

	private static void clear(EditText e) {
		if (e.getText() != null) e.getText().clear();
	}

	private int dp(int v) {
		return Math.round(v * getResources().getDisplayMetrics().density);
	}

	private void toast(String s) {
		if (isAdded()) {
			Toast.makeText(requireContext(), s, Toast.LENGTH_SHORT).show();
		}
	}
}
