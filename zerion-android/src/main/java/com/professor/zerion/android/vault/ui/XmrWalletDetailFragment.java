package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.contact.add.remote.QrCodeUtils;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.xmr.MoneroEngine;
import com.professor.zerion.android.vault.wallet.xmr.MoneroUri;
import com.professor.zerion.android.vault.wallet.xmr.XmrError;
import com.professor.zerion.android.vault.wallet.xmr.XmrPrice;
import com.professor.zerion.android.vault.wallet.xmr.XmrReceiveAddress;
import com.professor.zerion.android.vault.wallet.xmr.XmrSendUiState;
import com.professor.zerion.android.vault.wallet.xmr.XmrSyncState;
import com.professor.zerion.android.vault.wallet.xmr.XmrSyncStatus;
import com.professor.zerion.android.vault.wallet.xmr.XmrTxInfo;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.List;
import java.util.Locale;

import javax.inject.Inject;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class XmrWalletDetailFragment extends BaseFragment {

	public static final String TAG = "XmrWalletDetailFragment";
	private static final String ARG_ID = "walletId";
	private static final String ARG_NAME = "walletName";

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private XmrViewModel viewModel;
	private String walletId = "";
	private String walletName = "";

	private TextView balanceValue;
	private TextView unlockedValue;
	private TextView syncStatus;
	private TextView backupNotice;
	private TextView networkLine;
	@Nullable
	private XmrSyncState shownState;
	private LinearLayout historyContainer;
	private TextView historyEmpty;

	private boolean leaving;
	private boolean phraseShown;
	private static final int REVEAL_NONE = 0;
	private static final int REVEAL_PHRASE = 1;
	private static final int REVEAL_KEYS = 2;
	private boolean revealAsked;
	private int revealKind = REVEAL_NONE;
	@Nullable
	private WalletPasswordScreen revealScreen;
	private boolean synced = false;
	private long unlockedAtomic = 0;
	private int priority = 0;
	private String xmrCurrency = com.professor.zerion.android.vault.wallet.btc
			.BtcWalletSettings.DEFAULT_CURRENCY;
	private boolean sendFlowActive = false;
	private boolean sendAll = false;
	private boolean awaitingPrepare = false;
	@Nullable
	private PendingSend pendingSend;
	@Nullable
	private String pendingFormAmount;
	@Nullable
	private TextInputEditText authorizeField;
	@Nullable
	private char[] heldSendPassword;
	@Nullable
	private View reviewPasswordField;
	@Nullable
	private TextView reviewHint;
	@Nullable
	private android.app.Dialog authorizeDialog;
	@Nullable
	private PendingSend authorizeSend;
	private boolean authorizeWrong;
	private boolean restoreAuthorize;
	@Nullable
	private XmrSendUiState sendStateBefore;

	private void holdSendPassword(char[] typed) {
		dropSendPassword();
		heldSendPassword = typed.clone();
	}

	private void dropSendPassword() {
		if (heldSendPassword != null) {
			java.util.Arrays.fill(heldSendPassword, '\0');
			heldSendPassword = null;
		}
		if (reviewPasswordField != null) {
			reviewPasswordField.setVisibility(View.VISIBLE);
		}
		if (reviewHint != null) {
			reviewHint.setText(WalletSecretText.moneroSendAsk(
					reviewHint.getContext(), walletName));
		}
	}

	static void nameSendPassword(View v, @Nullable String walletName,
			CharSequence hint) {
		String named = WalletSecretText.wallet(v.getContext(), walletName);
		((TextView) v.findViewById(R.id.xr_review_password_title))
				.setText(named);
		((TextInputLayout) v.findViewById(R.id.review_til_password))
				.setHint(named);
		((TextView) v.findViewById(R.id.review_authorize_hint)).setText(hint);
	}

	@Override
	public void onStart() {
		super.onStart();
		VaultViewModel vault = new ViewModelProvider(requireActivity(),
				viewModelFactory).get(VaultViewModel.class);
		boolean restore = restoreAuthorize;
		restoreAuthorize = false;
		if (!vault.moneroSessionValid()) {
			dropSendPassword();
			if (sendFlowActive) {
				sendFlowActive = false;
				lastReview = null;
				forgetReviewAbout();
				viewModel.cancelSend();
			}
			dismissSendDialog();
			dismissTrackedDialogs();
			viewModel.closeSession();
			vault.resetMoneroSession();
			showNextFragment(VaultDashboardFragment.newInstance());
		} else if (!viewModel.walletOpen(walletId)) {
			returnToList();
		} else if (restore && authorizeSend != null) {
			showAuthorize(authorizeSend, authorizeWrong);
		}
	}

	private void restoreSend(@Nullable XmrViewModel.KeptSend kept) {
		if (kept == null) return;
		pendingSend = kept.pending;
		authorizeSend = kept.asked;
		authorizeWrong = kept.askedWrong;
		restoreAuthorize = kept.asked != null;
		awaitingPrepare = kept.awaitingPrepare;
		lastReview = kept.review;
		sendStateBefore = kept.before;
		sendFlowActive = kept.flowActive;
	}

	@Nullable
	private XmrViewModel.KeptSend keptSend() {
		android.app.Dialog shown = sendDialog;
		PendingSend asked = !sendFlowActive && shown != null
				&& shown == authorizeDialog && shown.isShowing()
				? authorizeSend : null;
		if (!sendFlowActive && asked == null) return null;
		return new XmrViewModel.KeptSend(walletId, pendingSend, asked,
				authorizeWrong, sendFlowActive, awaitingPrepare, lastReview,
				sendStateBefore);
	}

	private void askReceive() {
		if (viewModel.walletOpen(walletId)) {
			viewModel.showReceiveAddress(walletId);
		} else {
			returnToList();
		}
	}

	private void closeWallet() {
		if (viewModel.walletOpen(walletId)) viewModel.closeSession();
	}

	@Override
	public void onStop() {
		dropSendPassword();
		if (authorizeField != null) authorizeField.setText("");
		super.onStop();
	}

	static final class PendingSend {
		final String destination;
		final long amountAtomic;
		final boolean all;
		final int priority;

		PendingSend(String destination, long amountAtomic, boolean all,
				int priority) {
			this.destination = destination;
			this.amountAtomic = amountAtomic;
			this.all = all;
			this.priority = priority;
		}
	}
	@Nullable
	private XmrPrice.Rates sendRates;
	private boolean fiatShown = true;
	@Nullable
	private Runnable refreshEquiv;
	@Nullable
	private XmrSendUiState.Review lastReview;
	@Nullable
	private String reviewAbout;
	@Nullable
	private XmrSendUiState.Review reviewAboutFor;
	@Nullable
	private android.app.Dialog sendDialog;
	private final java.util.List<android.app.Dialog> trackedDialogs =
			new java.util.ArrayList<>();
	@Nullable
	private String pendingScanAddress;
	@Nullable
	private String pendingScanAmount;

	private final androidx.activity.result.ActivityResultLauncher<
			android.content.Intent> scanLauncher = registerForActivityResult(
			new androidx.activity.result.contract.ActivityResultContracts
					.StartActivityForResult(), result -> {
				if (result.getResultCode() != android.app.Activity.RESULT_OK
						|| result.getData() == null) {
					return;
				}
				String link = result.getData().getStringExtra(
						com.professor.zerion.android.settings
								.TransferQrScannerActivity.EXTRA_SCANNED_LINK);
				if (link == null) return;
				applyScannedUri(link);
				showSendDialog();
			});

	public static XmrWalletDetailFragment newInstance(String walletId,
			String walletName) {
		XmrWalletDetailFragment f = new XmrWalletDetailFragment();
		Bundle b = new Bundle();
		b.putString(ARG_ID, walletId);
		b.putString(ARG_NAME, walletName);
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
		Bundle args = getArguments();
		if (args != null) {
			walletId = args.getString(ARG_ID, "");
			walletName = args.getString(ARG_NAME, "");
		}
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(XmrViewModel.class);

		View v = inflater.inflate(R.layout.fragment_xmr_detail, container, false);
		((TextView) v.findViewById(R.id.xmr_header_title)).setText(walletName);
		balanceValue = v.findViewById(R.id.xmr_balance_value);
		unlockedValue = v.findViewById(R.id.xmr_unlocked_value);
		syncStatus = v.findViewById(R.id.xmr_sync_status);
		historyContainer = v.findViewById(R.id.xmr_history_container);
		historyEmpty = v.findViewById(R.id.xmr_history_empty);

		v.findViewById(R.id.xmr_back).setOnClickListener(x -> onBack());
		v.findViewById(R.id.xmr_btn_receive).setOnClickListener(
				x -> askReceive());
		View sendBtn = v.findViewById(R.id.xmr_btn_send);
		sendBtn.setAlpha(1f);
		sendBtn.setOnClickListener(x -> openSendForm());
		v.findViewById(R.id.xmr_btn_refresh).setOnClickListener(
				x -> viewModel.refreshNow());
		v.findViewById(R.id.xmr_settings).setOnClickListener(
				x -> showSettings());
		backupNotice = v.findViewById(R.id.xmr_backup_notice);
		networkLine = v.findViewById(R.id.vt_xmr_network);
		showNetwork();
		backupNotice.setOnClickListener(x -> showRecovery());

		leaving = false;
		phraseShown = false;
		revealAsked = false;
		revealKind = REVEAL_NONE;
		revealScreen = null;
		requireActivity().getOnBackPressedDispatcher().addCallback(
				getViewLifecycleOwner(),
				new androidx.activity.OnBackPressedCallback(true) {
					@Override
					public void handleOnBackPressed() {
						returnToList();
					}
				});
		restoreSend(viewModel.takeKeptSend(walletId));
		observe();
		viewModel.loadHistory(walletId);
		viewModel.loadReceiveList(walletId);
		viewModel.loadBackupState(walletId);
		viewModel.loadShowFiat();
		viewModel.loadCachedPrice();
		viewModel.loadPrice();
		return v;
	}

	private void observe() {
		viewModel.getSyncStatus().observe(getViewLifecycleOwner(),
				this::renderStatus);
		viewModel.getHistory().observe(getViewLifecycleOwner(),
				this::renderHistory);
		viewModel.getReceiveAddress().observe(getViewLifecycleOwner(), ev -> {
			XmrReceiveAddress a = ev == null ? null : ev.getIfNotHandled();
			if (a != null && a.walletId.equals(walletId)
					&& viewModel.walletOpen(walletId)) {
				showReceive(a, false);
			}
		});
		viewModel.getSeedReveal().observe(getViewLifecycleOwner(), ev -> {
			String id = ev == null ? null : ev.getIfNotHandled();
			if (id != null) onSeedReveal(id);
		});
		viewModel.getKeyReveal().observe(getViewLifecycleOwner(), ev -> {
			com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager
					.KeyReveal r = ev == null ? null : ev.getIfNotHandled();
			if (r != null) onKeyReveal(r);
		});
		viewModel.getBackupVerified().observe(getViewLifecycleOwner(), v -> {
			boolean verified = v != null && v;
			backupNotice.setVisibility(verified ? View.GONE : View.VISIBLE);
			backupNotice.setText(R.string.wallet_xmr_phrase_not_verified);
		});
		viewModel.getWalletDeleted().observe(getViewLifecycleOwner(), ev -> {
			String id = ev == null ? null : ev.getIfNotHandled();
			if (id != null && id.equals(walletId)) {
				toast(getString(R.string.wallet_deleted));
				returnToList();
			}
		});
		viewModel.getError().observe(getViewLifecycleOwner(), ev -> {
			com.professor.zerion.android.vault.wallet.xmr.XmrError e =
					ev == null ? null : ev.getIfNotHandled();
			if (e == null) return;
			WalletPasswordScreen asking = revealScreen;
			if (revealAsked && asking != null && asking.isShowing()) {
				revealAsked = false;
				asking.error(messageFor(e, true));
			} else {
				toast(messageFor(e, false));
			}
		});
		viewModel.getSpendReleased().observe(getViewLifecycleOwner(), ev -> {
			String id = ev == null ? null : ev.getIfNotHandled();
			if (id != null && id.equals(walletId)) {
				toast(getString(R.string.wallet_xmr_release_done));
				viewModel.refreshNow();
			}
		});
		viewModel.getSendState().observe(getViewLifecycleOwner(), st -> {
			if (st != null) onSendState(st);
		});
		viewModel.getShowFiat().observe(getViewLifecycleOwner(), show -> {
			if (show != null) applyFiatShown(show);
		});
		viewModel.getFiatCurrency().observe(getViewLifecycleOwner(), c -> {
			if (c == null) return;
			xmrCurrency = c;
			if (refreshEquiv != null) refreshEquiv.run();
		});
		viewModel.getXmrRates().observe(getViewLifecycleOwner(), r -> {
			sendRates = fiatShown ? r : null;
			if (refreshEquiv != null) refreshEquiv.run();
		});
	}

	private String messageFor(
			com.professor.zerion.android.vault.wallet.xmr.XmrError e,
			boolean named) {
		switch (e) {
			case WRONG_PASSWORD:
				return WalletSecretText.walletWrong(requireContext(),
						named ? walletName : null,
						viewModel.walletPasswordThrottled(walletId));
			case SESSION_INVALIDATED:
				return getString(R.string.wallet_offline);
			case BUSY:
				return getString(R.string.wallet_xmr_busy);
			case RELAY_UNRESOLVED:
				return getString(R.string.wallet_xmr_release_not_yet);
			case NO_WALLET_PASSWORD:
				return getString(R.string.key13_phrase_unavailable);
			default:
				return getString(R.string.wallet_xmr_generic_error);
		}
	}

	private void renderStatus(@Nullable XmrSyncStatus s) {
		if (s == null || !viewModel.walletOpen(walletId)) return;
		synced = s.state == XmrSyncState.SYNCED && s.scanComplete();
		unlockedAtomic = s.unlockedAtomic;
		balanceValue.setText(formatXmr(s.unlockedAtomic) + " XMR");
		if (s.state != shownState) {
			shownState = s.state;
			showNetwork();
		}
		new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(VaultViewModel.class)
				.noteHomeBalance(VaultViewModel.COIN_XMR,
						formatXmr(s.balanceAtomic) + " XMR");
		long pending = pendingAtomic(s.balanceAtomic, s.unlockedAtomic);
		if (pending > 0) {
			unlockedValue.setVisibility(View.VISIBLE);
			unlockedValue.setText(getString(R.string.vt_xmr_pending,
					formatXmr(pending)));
		} else {
			unlockedValue.setVisibility(View.GONE);
		}
		syncStatus.setText(statusText(s));
		boolean offline = s.state == XmrSyncState.OFFLINE
				|| s.state == XmrSyncState.ERROR;
		syncStatus.setClickable(offline);
		syncStatus.setOnClickListener(offline ? x -> viewModel.retrySync() : null);
	}

	static long pendingAtomic(long balanceAtomic, long unlockedAtomic) {
		long pending = balanceAtomic - unlockedAtomic;
		return pending > 0 ? pending : 0;
	}

	static int networkLineFor(
			@Nullable com.professor.zerion.android.vault.wallet.xmr
					.XmrNodeConfig.Mode mode) {
		if (mode == null) return R.string.wallet_asset_monero;
		return mode == com.professor.zerion.android.vault.wallet.xmr
				.XmrNodeConfig.Mode.DIRECT
				? R.string.vt_network_xmr_direct : R.string.vt_network_xmr_tor;
	}

	private void showNetwork() {
		com.professor.zerion.android.vault.wallet.xmr.XmrNodeConfig.Mode mode;
		try {
			com.professor.zerion.android.vault.wallet.xmr.XmrNodeConfig cfg =
					viewModel.getNodeConfig();
			mode = cfg == null ? null : cfg.mode;
		} catch (RuntimeException e) {
			mode = null;
		}
		networkLine.setText(networkLineFor(mode));
	}

	private String statusText(XmrSyncStatus s) {
		switch (s.state) {
			case STARTING_TOR:
				return getString(R.string.wallet_xmr_starting_tor);
			case CONNECTING:
				return getString(R.string.wallet_connecting_tor);
			case CONNECTED:
				return getString(R.string.wallet_xmr_connected);
			case SYNCHRONIZING:
				return getString(R.string.wallet_xmr_synchronizing,
						formatCount(s.walletHeight), formatCount(s.daemonHeight));
			case SYNCED:
				if (s.checking) return getString(R.string.wallet_xmr_checking);
				return getString(R.string.wallet_xmr_synced_block,
						formatCount(s.walletHeight));
			case OFFLINE:
			case ERROR:
				return getString(R.string.wallet_xmr_offline_retry);
			default:
				return "";
		}
	}

	private static String formatCount(long value) {
		return String.format(Locale.US, "%,d", Math.max(value, 0));
	}

	private final WalletTxOpenScreens txScreens = new WalletTxOpenScreens();

	private boolean sessionLive() {
		return isAdded() && new ViewModelProvider(requireActivity(),
				viewModelFactory).get(VaultViewModel.class)
				.moneroSessionValid();
	}

	private void renderHistory(@Nullable List<XmrTxInfo> txs) {
		historyContainer.removeAllViews();
		if (!viewModel.walletOpen(walletId)) {
			historyEmpty.setVisibility(View.GONE);
			txScreens.closeUnlessLive(false);
			return;
		}
		((View) historyContainer.getParent()).setVisibility(View.VISIBLE);
		if (txs == null || txs.isEmpty()) {
			historyEmpty.setVisibility(View.VISIBLE);
			refreshTxScreen(txs);
			return;
		}
		historyEmpty.setVisibility(View.GONE);
		List<WalletTxList.Item> items = new java.util.ArrayList<>();
		for (XmrTxInfo tx : txs) {
			final String rowTxid = tx.txid;
			items.add(WalletTxList.Item.of(XmrTxViews.of(requireContext(),
					tx), () -> showTxDetails(rowTxid)));
		}
		WalletTxList.render(requireContext(), historyContainer, items);
		refreshTxScreen(txs);
	}

	@Nullable
	private static XmrTxInfo txOf(@Nullable List<XmrTxInfo> history,
			@Nullable String txid) {
		if (history == null || txid == null) return null;
		for (XmrTxInfo t : history) {
			if (t.txid.equals(txid)) return t;
		}
		return null;
	}

	private void refreshTxScreen(@Nullable List<XmrTxInfo> history) {
		if (!isAdded()) return;
		if (txScreens.closeUnlessLive(sessionLive())) return;
		WalletTxDetailScreen screen = txScreens.details();
		if (screen == null) return;
		XmrTxInfo tx = txOf(history, screen.key());
		if (tx != null) screen.update(XmrTxViews.of(requireContext(), tx));
	}

	private void showTxDetails(String txid) {
		XmrTxInfo tx = txOf(viewModel.getHistory().getValue(), txid);
		if (tx == null) {
			toast(getString(R.string.wallet_xmr_tx_gone));
			return;
		}
		WalletTxDetailScreen screen = WalletTxDetailScreen.open(
				requireContext(), XmrTxViews.of(requireContext(), tx),
				new WalletTxDetailScreen.Host() {
					@Override
					public boolean live() {
						return sessionLive();
					}

					@Override
					public void act(WalletTxView.Action action,
							WalletTxView shown) {
					}
				});
		txScreens.showDetails(screen);
		screen.whenClosed(() -> trackedDialogs.remove(screen.dialog));
		trackedDialogs.add(screen.dialog);
		screen.dialog.show();
	}

	private void showSendDialog() {
		if (!isAdded()) return;
		viewModel.whenSpendQuarantined(walletId, quarantined -> {
			if (!isAdded()) return;
			if (quarantined) {
				showSendQuarantined();
			} else {
				showSendForm();
			}
		});
	}

	private void showSendForm() {
		View form = getLayoutInflater().inflate(R.layout.dialog_xmr_send,
				null, false);

		TextInputLayout tilAddress = form.findViewById(R.id.xmr_til_address);
		final TextInputEditText recipient =
				form.findViewById(R.id.xmr_send_address);
		recipient.setSaveEnabled(false);
		final TextInputEditText amount = form.findViewById(R.id.xmr_send_amount);
		amount.setSaveEnabled(false);
		final TextView typeLine = form.findViewById(R.id.xr_send_type);
		final XmrSendAmount amountRow = new XmrSendAmount(form,
				new XmrSendAmount.Source() {
					@Nullable
					@Override
					public XmrPrice.Rates rates() {
						return freshSendRates();
					}

					@Override
					public String currency() {
						return xmrCurrency;
					}

					@Override
					public long unlocked() {
						return unlockedAtomic;
					}

					@Override
					public boolean synced() {
						return synced;
					}

					@Override
					public void notSynced() {
						toast(getString(R.string.wallet_xmr_send_wait_sync));
					}
				});

		if (pendingScanAddress != null) {
			recipient.setText(pendingScanAddress);
			pendingScanAddress = null;
		}
		if (pendingScanAmount != null) {
			amountRow.start(pendingScanAmount, false);
			pendingScanAmount = null;
		} else if (pendingFormAmount != null) {
			amountRow.start(pendingFormAmount, false);
		} else if (sendAll) {
			amountRow.start(XmrSendAmount.coinText(unlockedAtomic), true);
		} else {
			amountRow.start(null, false);
		}
		pendingFormAmount = null;
		showAddressType(typeLine, recipient.getText() == null ? ""
				: recipient.getText().toString());

		final Runnable refresh = amountRow::refresh;
		refreshEquiv = refresh;
		if (fiatShown && freshSendRates() == null) viewModel.loadPrice();

		recipient.addTextChangedListener(new android.text.TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void onTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void afterTextChanged(android.text.Editable s) {
				showAddressType(typeLine, s.toString());
			}
		});

		form.findViewById(R.id.xmr_send_paste).setOnClickListener(v -> {
			String pasted = clipboardText();
			if (!pasted.isEmpty()) recipient.setText(pasted);
		});

		MaterialButtonToggleGroup prio =
				form.findViewById(R.id.xmr_priority_toggle);
		prio.check(priority == 1 ? R.id.xmr_prio_low
				: priority == 3 ? R.id.xmr_prio_high : R.id.xmr_prio_normal);
		prio.addOnButtonCheckedListener((group, id, checked) -> {
			if (!checked) return;
			if (id == R.id.xmr_prio_low) priority = 1;
			else if (id == R.id.xmr_prio_high) priority = 3;
			else priority = 0;
		});

		SendFrame frame = sendFrame(R.string.wallet_xmr_send_title, form);
		android.app.Dialog dlg = frame.dialog;
		dlg.setOnDismissListener(d -> {
			if (refreshEquiv == refresh) refreshEquiv = null;
		});
		tilAddress.setEndIconOnClickListener(v -> {
			dlg.dismiss();
			launchScanner();
		});
		frame.pill.setText(getString(R.string.xr_send_available_pill,
				formatXmr(unlockedAtomic)));
		frame.primary.setText(R.string.wallet_xmr_send_review);
		frame.primary.setOnClickListener(x -> {
			amountRow.refresh();
			String typed = amountRow.text();
			sendAll = amountRow.all();
			onSendContinue(recipient.getText() == null ? ""
					: recipient.getText().toString().trim(), typed,
					amountRow.atomic(typed));
		});
		frame.secondary.setVisibility(View.GONE);
		frame.back.setOnClickListener(x -> dlg.dismiss());
		swapSendDialog(dlg);
	}

	private void openSendForm() {
		sendAll = false;
		pendingFormAmount = null;
		pendingSend = null;
		showSendDialog();
	}

	private void showAddressType(TextView line, String raw) {
		String address = raw.trim();
		try {
			MoneroUri uri = MoneroUri.parse(address);
			if (uri != null) address = uri.address();
		} catch (XmrError.XmrException badUri) {
			address = "";
		}
		if (address.length() < MIN_ADDRESS_LENGTH) {
			line.setVisibility(View.GONE);
			return;
		}
		MoneroEngine.AddressKind kind = viewModel.addressKind(address);
		if (kind == MoneroEngine.AddressKind.INVALID) {
			line.setText(R.string.wallet_xmr_send_bad_address);
			line.setTextColor(getResources().getColor(
					R.color.zerion_destructive_text, null));
		} else {
			line.setText(getString(R.string.xr_send_address_type,
					addressType(kind)));
			line.setTextColor(getResources().getColor(
					R.color.zerion_success_text, null));
		}
		line.setVisibility(View.VISIBLE);
	}

	private static final int MIN_ADDRESS_LENGTH = 95;

	private static final class SendFrame {
		final android.app.Dialog dialog;
		final View back;
		final TextView pill;
		final MaterialButton primary;
		final MaterialButton secondary;

		SendFrame(VaultSecureScreen screen) {
			dialog = screen.dialog;
			back = screen.find(R.id.vt_frame_back);
			pill = screen.find(R.id.xr_frame_pill);
			primary = screen.find(R.id.vt_frame_primary);
			secondary = screen.find(R.id.vt_frame_secondary);
		}
	}

	private SendFrame sendFrame(int titleRes, View content) {
		VaultSecureScreen screen = VaultSecureScreen.open(requireContext(),
				R.layout.vt_screen_send_frame);
		TextView title = screen.find(R.id.vt_frame_title);
		if (titleRes == 0) {
			title.setVisibility(View.GONE);
		} else {
			title.setText(titleRes);
		}
		((ViewGroup) screen.find(R.id.vt_frame_content)).addView(content);
		return new SendFrame(screen);
	}

	private void onSendContinue(String recipientRaw, String amountText,
			long typedAtomic) {
		if (!synced || unlockedAtomic <= 0) {
			toast(getString(R.string.wallet_xmr_send_wait_sync));
			return;
		}
		String address = recipientRaw;
		Long uriAtomic = null;
		try {
			MoneroUri uri = MoneroUri.parse(recipientRaw);
			if (uri != null) {
				address = uri.address();
				if (uri.hasAmount() && amountText.isEmpty()) {
					uriAtomic = uri.amountAtomic();
				}
			}
		} catch (XmrError.XmrException badUri) {
			toast(getString(R.string.wallet_xmr_send_bad_address));
			return;
		}
		if (!viewModel.isValidXmrAddress(address)) {
			toast(getString(R.string.wallet_xmr_send_bad_address));
			return;
		}
		boolean all = sendAll;
		long amountAtomic = all ? unlockedAtomic
				: uriAtomic != null ? uriAtomic
				: typedAtomic;
		if (amountAtomic <= 0) {
			toast(getString(R.string.wallet_xmr_send_bad_amount));
			return;
		}
		if (amountAtomic > unlockedAtomic) {
			toast(getString(R.string.wallet_xmr_send_insufficient));
			return;
		}
		pendingSend = new PendingSend(address, amountAtomic, all, priority);
		showAuthorize(pendingSend, false);
	}

	private void showAuthorize(PendingSend p, boolean wrongPassword) {
		if (!isAdded()) return;
		View v = getLayoutInflater().inflate(R.layout.dialog_xmr_send_review,
				null, false);
		((TextView) v.findViewById(R.id.review_amount))
				.setText(formatXmr(p.amountAtomic) + " XMR");
		showAbout(v, fiatAbout(p.amountAtomic));
		if (p.all) {
			v.findViewById(R.id.xr_review_all_note).setVisibility(View.VISIBLE);
		}
		((TextView) v.findViewById(R.id.review_to)).setText(p.destination);
		((TextView) v.findViewById(R.id.review_type))
				.setText(addressType(viewModel.addressKind(p.destination)));
		((TextView) v.findViewById(R.id.xr_review_priority))
				.setText(priorityName(p.priority));
		((TextView) v.findViewById(R.id.review_fee))
				.setText(R.string.xr_review_fee_later);
		v.findViewById(R.id.xr_review_total_row).setVisibility(View.GONE);
		((TextView) v.findViewById(R.id.review_from)).setText(
				getString(R.string.wallet_xmr_send_from) + "  " + walletName);
		nameSendPassword(v, walletName,
				WalletSecretText.moneroSendBefore(requireContext()));
		v.findViewById(R.id.xr_review_build_note).setVisibility(View.VISIBLE);
		final TextInputLayout til = v.findViewById(R.id.review_til_password);
		final TextInputEditText pw = v.findViewById(R.id.review_password);
		pw.setSaveEnabled(false);
		if (wrongPassword) {
			til.setError(WalletSecretText.walletWrong(requireContext(),
					walletName,
					viewModel.walletPasswordThrottled(walletId)));
		}
		pw.addTextChangedListener(new android.text.TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void onTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void afterTextChanged(android.text.Editable s) {
				if (s.length() > 0) til.setError(null);
			}
		});
		authorizeField = pw;

		SendFrame frame = sendFrame(R.string.wallet_xmr_send_review, v);
		android.app.Dialog dlg = frame.dialog;
		frame.pill.setText(R.string.xr_review_pill_before);
		dlg.setOnDismissListener(d -> {
			if (authorizeField == pw) authorizeField = null;
			pw.setText("");
		});
		dlg.setOnCancelListener(d -> returnToForm(p));
		frame.primary.setText(R.string.wallet_xmr_send_continue);
		VaultSecureScreen.guarded(frame.primary);
		frame.primary.setOnClickListener(x -> {
			char[] typed = extract(pw);
			if (typed.length == 0) {
				til.setError(WalletSecretText.walletEmpty(requireContext(),
						walletName));
				return;
			}
			sendStateBefore = viewModel.getSendState().getValue();
			sendFlowActive = true;
			awaitingPrepare = true;
			holdSendPassword(typed);
			showSendProgress(R.string.wallet_xmr_send_preparing);
			if (p.all) {
				viewModel.prepareSendAll(walletId, walletName, p.destination,
						p.amountAtomic, p.priority, typed);
			} else {
				viewModel.prepareSend(walletId, walletName, p.destination,
						p.amountAtomic, p.priority, typed);
			}
		});
		frame.secondary.setText(R.string.wallet_xmr_send_edit);
		frame.secondary.setOnClickListener(x -> returnToForm(p));
		frame.back.setOnClickListener(x -> returnToForm(p));
		swapSendDialog(dlg);
		authorizeDialog = dlg;
		authorizeSend = p;
		authorizeWrong = wrongPassword;
	}

	private void returnToForm(PendingSend p) {
		pendingScanAddress = p.destination;
		priority = p.priority;
		if (p.all) {
			sendAll = true;
			pendingFormAmount = null;
		} else {
			sendAll = false;
			pendingFormAmount = formatXmr(p.amountAtomic);
		}
		showSendDialog();
	}

	private String priorityName(int p) {
		return getString(p == 1 ? R.string.wallet_xmr_send_priority_low
				: p == 3 ? R.string.wallet_xmr_send_priority_high
				: R.string.wallet_xmr_send_priority_normal);
	}

	private void applyScannedUri(String scanned) {
		String s = scanned.trim();
		try {
			MoneroUri uri = MoneroUri.parse(s);
			if (uri != null) {
				pendingScanAddress = uri.address();
				pendingScanAmount = uri.hasAmount()
						? formatXmr(uri.amountAtomic()) : null;
				return;
			}
		} catch (XmrError.XmrException ignored) {
		}
		int scheme = s.indexOf(':');
		if (scheme >= 0 && s.regionMatches(true, 0, "monero", 0, 6)) {
			s = s.substring(scheme + 1);
		}
		int q = s.indexOf('?');
		if (q >= 0) s = s.substring(0, q);
		pendingScanAddress = s.trim();
		pendingScanAmount = null;
	}

	private void launchScanner() {
		if (getActivity() instanceof VaultActivity) {
			((VaultActivity) getActivity()).setExpectingChildResult();
		}
		android.content.Intent i = new android.content.Intent(requireContext(),
				com.professor.zerion.android.settings.TransferQrScannerActivity
						.class);
		i.putExtra(com.professor.zerion.android.settings
				.TransferQrScannerActivity.EXTRA_ACCEPT_ANY, true);
		scanLauncher.launch(i);
	}

	private void onSendState(XmrSendUiState st) {
		if (!sendFlowActive || st == sendStateBefore) return;
		sendStateBefore = null;
		switch (st.kind) {
			case PREPARING:
				showSendProgress(R.string.wallet_xmr_send_preparing);
				break;
			case REVIEW:
				awaitingPrepare = false;
				lastReview = st.review();
				if (lastReview != null) showReviewDialog(lastReview);
				break;
			case AUTHENTICATING:
				showSendProgress(R.string.wallet_xmr_send_authenticating);
				break;
			case RELAYING:
				showSendProgress(R.string.wallet_xmr_send_relaying);
				break;
			case SUCCESS:
				showSendSuccess(st.txids());
				break;
			case RELAY_UNCERTAIN:
				showSendUncertain();
				break;
			case FAILED:
				if (awaitingPrepare && st.error == XmrError.WRONG_PASSWORD
						&& pendingSend != null) {
					awaitingPrepare = false;
					dropSendPassword();
					sendFlowActive = false;
					showAuthorize(pendingSend, true);
					break;
				}
				awaitingPrepare = false;
				showSendFailed(st.error, st.walletError);
				break;
			case QUARANTINED:
				awaitingPrepare = false;
				showSendQuarantined();
				break;
			case CANCELLED:
				dropSendPassword();
				finishSend();
				break;
			case INPUT:
			default:
				break;
		}
	}

	private void showReviewDialog(XmrSendUiState.Review r) {
		if (!isAdded()) return;
		View v = getLayoutInflater().inflate(R.layout.dialog_xmr_send_review,
				null, false);
		((TextView) v.findViewById(R.id.review_amount))
				.setText(formatXmr(r.amountAtomic) + " XMR");
		if (reviewAboutFor != r) {
			reviewAbout = fiatAbout(r.amountAtomic);
			reviewAboutFor = r;
		}
		showAbout(v, reviewAbout);
		((TextView) v.findViewById(R.id.review_to)).setText(r.destination);
		((TextView) v.findViewById(R.id.review_type))
				.setText(addressType(r.destinationKind));
		((TextView) v.findViewById(R.id.review_fee))
				.setText(formatXmr(r.networkFeeAtomic) + " XMR");
		((TextView) v.findViewById(R.id.review_total))
				.setText(formatXmr(r.totalDebitAtomic) + " XMR");
		((TextView) v.findViewById(R.id.review_from)).setText(
				getString(R.string.wallet_xmr_send_from) + "  "
						+ (r.fromWalletLabel.isEmpty() ? walletName
						: r.fromWalletLabel));
		PendingSend asked = pendingSend;
		if (asked != null && asked.destination.equals(r.destination)) {
			((TextView) v.findViewById(R.id.xr_review_priority))
					.setText(priorityName(asked.priority));
		} else {
			v.findViewById(R.id.xr_review_priority_row)
					.setVisibility(View.GONE);
		}
		if (r.isMultiTx()) {
			TextView multi = v.findViewById(R.id.review_multi);
			multi.setText(getString(R.string.wallet_xmr_send_multi, r.txCount));
			multi.setVisibility(View.VISIBLE);
		}
		final TextInputEditText pw = v.findViewById(R.id.review_password);
		pw.setSaveEnabled(false);
		final TextInputLayout reviewTil = v.findViewById(
				R.id.review_til_password);
		reviewPasswordField = reviewTil;
		reviewHint = v.findViewById(R.id.review_authorize_hint);
		nameSendPassword(v, walletName, heldSendPassword != null
				? WalletSecretText.moneroSendTyped(requireContext(),
				walletName)
				: WalletSecretText.moneroSendAsk(requireContext(),
				walletName));
		if (heldSendPassword != null) {
			reviewPasswordField.setVisibility(View.GONE);
		}

		SendFrame frame = sendFrame(R.string.wallet_xmr_send_review, v);
		android.app.Dialog dlg = frame.dialog;
		frame.pill.setText(R.string.xr_review_pill_open);
		dlg.setOnCancelListener(d -> {
			dropSendPassword();
			viewModel.cancelSend();
			sendFlowActive = false;
		});
		dlg.setOnDismissListener(d -> {
			reviewPasswordField = null;
			reviewHint = null;
		});
		frame.primary.setText(R.string.wallet_xmr_send_confirm);
		VaultSecureScreen.guarded(frame.primary);
		frame.primary.setOnClickListener(x -> {
			char[] cred = heldSendPassword;
			heldSendPassword = null;
			if (cred == null) cred = extract(pw);
			if (cred.length == 0) {
				reviewTil.setError(WalletSecretText.walletEmpty(
						requireContext(), walletName));
				return;
			}
			dlg.dismiss();
			viewModel.confirmSend(cred);
		});
		frame.secondary.setText(R.string.wallet_xmr_send_edit);
		frame.secondary.setOnClickListener(x -> {
			dropSendPassword();
			sendFlowActive = false;
			viewModel.cancelSend();
			dlg.dismiss();
			int pri = pendingSend != null ? pendingSend.priority : priority;
			returnToForm(new PendingSend(r.destination, r.amountAtomic, false,
					pri));
		});
		frame.back.setOnClickListener(x -> dlg.cancel());
		swapSendDialog(dlg);
	}

	private void showSendProgress(int labelRes) {
		if (!isAdded()) return;
		VaultSecureScreen screen = VaultSecureScreen.open(requireContext(),
				R.layout.vt_screen_send_progress);
		((TextView) screen.find(R.id.vt_progress_label)).setText(labelRes);
		screen.dialog.setCancelable(false);
		swapSendDialog(screen.dialog);
	}

	private void showSendSuccess(List<String> txids) {
		dropSendPassword();
		String amount = lastReview == null ? null
				: getString(R.string.wallet_xmr_send_sent_body,
						XmrTxViews.amount(lastReview.amountAtomic));
		showSendResult(WalletTxSentScreen.Kind.SENT,
				getString(R.string.wallet_xmr_send_sent), amount,
				getString(R.string.wallet_xmr_send_pending), txids,
				this::finishSend, null, null);
		viewModel.refreshNow();
	}

	private void showSendUncertain() {
		dropSendPassword();
		showSendResult(WalletTxSentScreen.Kind.MAYBE_SENT,
				getString(R.string.wallet_xmr_send_unresolved), null,
				getString(R.string.wallet_xmr_send_unresolved_body), null,
				this::finishSend, null, null);
		viewModel.refreshNow();
	}

	private void showSendFailed(@Nullable XmrError error,
			@Nullable String walletError) {
		dropSendPassword();
		String body = error == null ? getString(R.string.wallet_xmr_send_failed)
				: sendMessageFor(error);
		if (error == XmrError.SEND_ALL_NO_FIT && walletError != null) {
			body = body + "\n\n" + getString(R.string.xr_send_all_wallet_says,
					shortened(walletError));
		}
		showSendResult(WalletTxSentScreen.Kind.NOT_SENT,
				getString(R.string.wallet_xmr_send_failed), null, body, null,
				this::finishSend,
				getString(R.string.wallet_xmr_send_edit), () -> {
					PendingSend p = pendingSend;
					finishSend();
					if (p != null) returnToForm(p);
					else openSendForm();
				});
	}

	static String shortened(String walletError) {
		String s = walletError.trim();
		return s.length() <= MAX_WALLET_ERROR ? s
				: s.substring(0, MAX_WALLET_ERROR) + "…";
	}

	private static final int MAX_WALLET_ERROR = 240;

	private void showSendQuarantined() {
		dropSendPassword();
		sendFlowActive = false;
		showSendResult(WalletTxSentScreen.Kind.NOT_SENT,
				getString(R.string.wallet_xmr_send_quarantine), null,
				getString(R.string.wallet_xmr_send_quarantine_body), null,
				this::finishSend,
				getString(R.string.wallet_xmr_check_relay), () -> {
					finishSend();
					viewModel.refreshNow();
				});
	}

	private void showReleaseUnresolved() {
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_xmr_release_unresolved)
				.setMessage(R.string.wallet_xmr_release_unresolved_body)
				.setPositiveButton(R.string.wallet_xmr_release_unresolved,
						(d, w) -> promptPassword(
								R.string.wallet_xmr_release_unresolved,
								pw -> viewModel.releaseUnresolvedSend(
										walletId, pw)))
				.setNegativeButton(android.R.string.cancel, null)
				.create()).show();
	}

	private void showSendResult(WalletTxSentScreen.Kind kind, String headline,
			@Nullable String amount, String subtext,
			@Nullable List<String> txids, Runnable doneAction,
			@Nullable String secondaryText,
			@Nullable Runnable secondaryAction) {
		if (!isAdded()) return;
		WalletTxSentScreen.Model m = new WalletTxSentScreen.Model(
				WalletCoin.XMR, kind, headline, subtext);
		m.amountLine = amount;
		XmrSendUiState.Review r = lastReview;
		if (r != null && kind != WalletTxSentScreen.Kind.NOT_SENT) {
			m.details(WalletTxView.dateTime(System.currentTimeMillis()),
					XmrTxViews.amount(r.amountAtomic),
					XmrTxViews.amount(r.networkFeeAtomic),
					txids == null ? new java.util.ArrayList<>() : txids,
					getString(R.string.wtx_txid_not_known_yet));
			m.to = new WalletTxView.Address(r.destination, r.destination);
			m.total = XmrTxViews.amount(r.totalDebitAtomic);
			m.about = reviewAboutFor == r ? reviewAbout : null;
		}
		if (secondaryText != null && secondaryAction != null) {
			m.secondary = secondaryText;
		}
		WalletTxSentScreen screen = WalletTxSentScreen.open(requireContext(),
				m, new WalletTxSentScreen.Host() {
					@Override
					public boolean live() {
						return sessionLive();
					}

					@Override
					public void done() {
						doneAction.run();
					}

					@Override
					public void secondary() {
						if (secondaryAction != null) secondaryAction.run();
					}
				});
		swapSendDialog(screen.dialog);
		txScreens.showSent(screen, this::finishSend);
	}

	private void swapSendDialog(android.app.Dialog next) {
		dismissSendDialog();
		sendDialog = next;
		next.show();
	}

	private void dismissSendDialog() {
		if (sendDialog != null) {
			sendDialog.dismiss();
			sendDialog = null;
		}
	}

	private <T extends android.app.Dialog> T track(T d) {
		trackedDialogs.add(d);
		d.setOnDismissListener(x -> trackedDialogs.remove(d));
		return d;
	}

	private void dismissTrackedDialogs() {
		for (android.app.Dialog d : new java.util.ArrayList<>(trackedDialogs)) {
			try {
				if (d.isShowing()) d.dismiss();
			} catch (Throwable ignored) {
			}
		}
		trackedDialogs.clear();
	}

	private void finishSend() {
		sendFlowActive = false;
		awaitingPrepare = false;
		lastReview = null;
		forgetReviewAbout();
		dismissSendDialog();
	}

	private void forgetReviewAbout() {
		reviewAbout = null;
		reviewAboutFor = null;
	}

	@Nullable
	private String fiatAbout(long atomic) {
		return fiatAbout(fiatShown, atomic, xmrCurrency, freshSendRates());
	}

	@Nullable
	private XmrPrice.Rates freshSendRates() {
		return com.professor.zerion.android.vault.wallet.PriceAge.forSend(
				fiatShown, sendRates, viewModel.priceAt(sendRates),
				System.currentTimeMillis());
	}

	@Nullable
	static String fiatAbout(boolean shown, long atomic, String currency,
			@Nullable XmrPrice.Rates known) {
		if (!shown || known == null || atomic < 0) return null;
		java.math.BigDecimal price = AmountRow.price(known.get(currency));
		if (price == null) return null;
		return com.professor.zerion.android.vault.wallet.FiatText.about(
				java.math.BigDecimal.valueOf(atomic).movePointLeft(12)
						.multiply(price), currency);
	}

	static void showAbout(View review, @Nullable String about) {
		if (about == null || about.isEmpty()) return;
		TextView line = review.findViewById(R.id.xr_review_amount_about);
		line.setText(about);
		line.setVisibility(View.VISIBLE);
	}

	private String addressType(MoneroEngine.AddressKind kind) {
		switch (kind) {
			case SUBADDRESS:
				return getString(R.string.wallet_xmr_send_type_subaddress);
			case INTEGRATED:
				return getString(R.string.wallet_xmr_send_type_integrated);
			default:
				return getString(R.string.wallet_xmr_send_type_standard);
		}
	}

	private String sendMessageFor(XmrError e) {
		switch (e) {
			case WRONG_PASSWORD:
				return WalletSecretText.walletWrong(requireContext(),
						walletName,
						viewModel.walletPasswordThrottled(walletId));
			case SPEND_QUARANTINED:
				return getString(R.string.wallet_xmr_send_quarantine);
			case NODE_UNREACHABLE:
				return getString(R.string.wallet_xmr_node_unreachable);
			case SPEND_CACHE_INCOMPLETE:
				return getString(R.string.wallet_xmr_spend_cache_incomplete);
			case BUSY:
				return getString(R.string.wallet_xmr_busy);
			case SESSION_INVALIDATED:
				return getString(R.string.wallet_xmr_send_session_gone);
			case SEND_ALL_NO_FIT:
				return getString(R.string.xr_send_all_no_fit);
			case FEE_TOO_HIGH:
				return getString(R.string.eth_error_fee_high);
			default:
				return getString(R.string.wallet_xmr_send_failed);
		}
	}

	private String clipboardText() {
		String text = com.professor.zerion.android.util.SecureClipboard
				.pastePlainText(requireContext());
		return text == null ? "" : text.trim();
	}

	@Nullable
	private android.app.Dialog receiveScreen;

	static String receiveNumber(android.content.res.Resources res, int index,
			@Nullable String label) {
		if (label == null || label.trim().isEmpty()) {
			return res.getString(R.string.vt_receive_number, index);
		}
		return res.getString(R.string.vt_receive_number_labelled, index,
				label.trim());
	}

	static String groupedAddress(String address) {
		StringBuilder sb = new StringBuilder(address.length()
				+ address.length() / 4);
		for (int i = 0; i < address.length(); i++) {
			if (i > 0 && i % 4 == 0) sb.append(' ');
			sb.append(address.charAt(i));
		}
		return sb.toString();
	}

	private void showReceive(XmrReceiveAddress a, boolean earlier) {
		if (!isAdded()) return;
		if (receiveScreen != null && receiveScreen.isShowing()) {
			receiveScreen.dismiss();
		}
		viewModel.loadReceiveList(walletId);
		VaultSecureScreen screen = VaultSecureScreen.open(requireContext(),
				R.layout.vt_screen_xmr_receive);
		ImageView qr = screen.find(R.id.vt_receive_qr);
		Bitmap bmp = QrCodeUtils.generateQrCode(uriFor(a.address));
		if (bmp != null) qr.setImageBitmap(bmp);
		((TextView) screen.find(R.id.xr_receive_pill)).setText(earlier
				? R.string.xr_receive_pill_earlier
				: R.string.xr_receive_pill_newest);
		final TextView number = screen.find(R.id.vt_receive_number);
		number.setText(receiveNumber(getResources(), a.index, a.label));
		((TextView) screen.find(R.id.vt_receive_address)).setText(
				groupedAddress(a.address));
		final TextInputEditText label = screen.find(R.id.xr_receive_label);
		label.setSaveEnabled(false);
		label.setText(a.label == null ? "" : a.label);
		final String[] saved = {a.label == null ? "" : a.label};
		final Runnable saveLabel = () -> {
			String typed = label.getText() == null ? ""
					: label.getText().toString();
			String clean = com.professor.zerion.android.vault.wallet.xmr
					.XmrSubaddressLedger.cleanLabel(typed);
			String now = clean == null ? "" : clean;
			if (now.equals(saved[0])) return;
			final String before = saved[0];
			saved[0] = now;
			viewModel.setReceiveLabel(walletId, a.index, clean,
					ok -> new android.os.Handler(android.os.Looper
							.getMainLooper()).post(() -> {
						if (!isAdded()) return;
						if (ok) {
							number.setText(receiveNumber(getResources(),
									a.index, clean));
							toast(getString(R.string.xr_receive_label_saved));
						} else if (now.equals(saved[0])) {
							saved[0] = before;
						}
					}));
		};
		label.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
				saveLabel.run();
			}
			return false;
		});
		label.setOnFocusChangeListener((v, hasFocus) -> {
			if (!hasFocus) saveLabel.run();
		});
		screen.dialog.setOnCancelListener(d -> saveLabel.run());
		screen.find(R.id.vt_receive_back).setOnClickListener(x -> {
			saveLabel.run();
			screen.dialog.dismiss();
		});
		screen.find(R.id.vt_receive_copy).setOnClickListener(
				x -> copy(a.address));
		screen.find(R.id.vt_receive_share).setOnClickListener(
				x -> share(a.address));
		screen.find(R.id.vt_receive_new).setOnClickListener(x -> {
			saveLabel.run();
			viewModel.newReceiveAddress(walletId);
		});
		screen.find(R.id.vt_receive_previous).setOnClickListener(x -> {
			saveLabel.run();
			showPrevious();
		});
		receiveScreen = track(screen.dialog);
		receiveScreen.show();
	}

	private void showPrevious() {
		List<XmrReceiveAddress> all = viewModel.getReceiveList().getValue();
		List<XmrReceiveAddress> list = new java.util.ArrayList<>();
		if (all != null) {
			for (XmrReceiveAddress a : all) {
				if (a.walletId.equals(walletId)) list.add(a);
			}
		}
		if (list.isEmpty()) {
			toast(getString(R.string.wallet_xmr_no_previous));
			return;
		}
		com.professor.zerion.android.util.ActionSheet sheet =
				new com.professor.zerion.android.util.ActionSheet(
						requireContext())
						.title(getString(
								R.string.wallet_xmr_previous_addresses))
						.subtitle(getString(R.string.wallet_xmr_reuse_note));
		int newest = 0;
		for (XmrReceiveAddress a : list) newest = Math.max(newest, a.index);
		final int newestIndex = newest;
		for (XmrReceiveAddress a : list) {
			String label = a.label == null ? "" : " · " + a.label;
			sheet.option("#" + a.index + label + "\n" + a.shortPreview(),
					false, () -> showReceive(a, a.index < newestIndex));
		}
		track(sheet.create()).show();
	}

	private String uriFor(String address) {
		return "monero:" + address;
	}

	private void copy(String address) {
		com.professor.zerion.android.util.SecureClipboard.copy(
				requireContext(), "monero", address);
		toast(getString(R.string.wallet_xmr_address_copied));
	}

	private void share(String address) {
		Intent i = new Intent(Intent.ACTION_SEND);
		i.setType("text/plain");
		i.putExtra(Intent.EXTRA_TEXT, address);
		startActivity(Intent.createChooser(i,
				getString(R.string.wallet_xmr_share)));
	}

	private void showSettings() {
		viewModel.whenSpendQuarantined(walletId, quarantined -> {
			if (isAdded()) showSettings(quarantined);
		});
	}

	private void showSettings(boolean quarantined) {
		com.professor.zerion.android.util.ActionSheet sheet =
				new com.professor.zerion.android.util.ActionSheet(
						requireContext())
						.title(walletName)
						.action(R.drawable.ic_wifi_tethering,
								R.string.wallet_xmr_node_settings,
								this::showNodeSettings)
						.action(R.drawable.ic_key,
								R.string.wallet_show_recovery,
								this::showRecovery)
						.action(R.drawable.ic_key,
								R.string.key13_row_keys,
								this::showPrivateKeys)
						.action(R.drawable.ic_edit, R.string.wallet_rename,
								this::showRename)
						.action(R.drawable.ic_refresh,
								R.string.wallet_xmr_rescan, this::showRescan)
						.toggle(R.layout.item_sheet_fiat_switch, fiatShown,
								this::saveFiatShown);
		if (quarantined) {
			sheet.action(R.drawable.ic_warning,
					R.string.wallet_xmr_release_unresolved,
					this::showReleaseUnresolved);
		}
		sheet.danger(R.drawable.ic_delete, R.string.wallet_delete,
				this::showDelete);
		track(sheet.create()).show();
	}

	private void applyFiatShown(boolean show) {
		fiatShown = show;
		if (!show) {
			sendRates = null;
			if (refreshEquiv != null) refreshEquiv.run();
		}
	}

	private void saveFiatShown(boolean show) {
		applyFiatShown(show);
		viewModel.saveShowFiat(show);
	}

	private void showRescan() {
		final android.widget.EditText height =
				new android.widget.EditText(requireContext());
		height.setHint(R.string.wallet_xmr_rescan_height_hint);
		height.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
		height.setSingleLine(true);
		final android.widget.EditText pw =
				new android.widget.EditText(requireContext());
		pw.setHint(WalletSecretText.wallet(requireContext(), walletName));
		pw.setInputType(android.text.InputType.TYPE_CLASS_TEXT
				| android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
		pw.setSaveEnabled(false);
		TextView note = new TextView(requireContext());
		note.setText(R.string.wallet_xmr_rescan_note);
		note.setTextSize(13);
		note.setPadding(0, 0, 0, dp(12));
		LinearLayout box = new LinearLayout(requireContext());
		box.setOrientation(LinearLayout.VERTICAL);
		int p = dp(20);
		box.setPadding(p, dp(8), p, 0);
		box.addView(note);
		android.widget.Button pickDate = new android.widget.Button(
				requireContext(), null,
				android.R.attr.borderlessButtonStyle);
		pickDate.setText(R.string.wallet_xmr_rescan_from_date);
		pickDate.setAllCaps(false);
		pickDate.setOnClickListener(v -> {
			java.util.Calendar c = java.util.Calendar.getInstance();
			track(new android.app.DatePickerDialog(requireContext(), (dp, y, m, d) -> {
				java.util.Calendar picked = java.util.Calendar.getInstance();
				picked.set(y, m, d, 0, 0, 0);
				long h = com.professor.zerion.android.vault.wallet.xmr
						.XmrBirthday.heightForDate(picked.getTimeInMillis());
				height.setText(String.valueOf(h));
			}, c.get(java.util.Calendar.YEAR),
					c.get(java.util.Calendar.MONTH),
					c.get(java.util.Calendar.DAY_OF_MONTH))).show();
		});
		box.addView(pickDate);
		box.addView(height);
		box.addView(pw);
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_xmr_rescan)
				.setView(box)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					char[] p1 = extract(pw);
					if (p1.length == 0) {
						toast(WalletSecretText.walletEmpty(requireContext(),
								null));
						return;
					}
					viewModel.rescan(walletId, p1, parseHeight(height.getText()));
					toast(getString(R.string.wallet_xmr_rescan_started));
					returnToList();
				})
				.setNegativeButton(android.R.string.cancel, null)
				.create()).show();
	}

	private static long parseHeight(@Nullable CharSequence text) {
		if (text == null) return -1;
		String s = text.toString().trim();
		if (s.isEmpty()) return -1;
		try {
			long h = Long.parseLong(s);
			return h >= 0 ? h : -1;
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private void showNodeSettings() {
		XmrNodeSettings.choose(this, viewModel);
	}

	private void showRecovery() {
		if (!isAdded()) return;
		if (!viewModel.walletOpen(walletId)) {
			returnToList();
			return;
		}
		dismissRevealScreen();
		WalletPasswordScreen screen = WalletPasswordScreen.forWallet(
				requireContext(), WalletCoin.XMR, walletName,
				getString(R.string.wallet_show_recovery), walletName,
				R.string.wallet_show_recovery)
				.icon(R.drawable.ic_key)
				.guardConfirm();
		screen.onClose(() -> {
			if (revealScreen == screen) {
				revealScreen = null;
				revealAsked = false;
				revealKind = REVEAL_NONE;
			}
		}).onSubmit(entry -> {
			if (!viewModel.walletOpen(walletId)) {
				entry.wipe();
				dismissRevealScreen();
				returnToList();
				return;
			}
			revealAsked = true;
			viewModel.revealSeed(walletId, entry.password);
		});
		revealScreen = screen;
		revealKind = REVEAL_PHRASE;
		track(screen.dialog);
		screen.show();
	}

	private void showPrivateKeys() {
		if (!isAdded()) return;
		if (!viewModel.walletOpen(walletId)) {
			returnToList();
			return;
		}
		dismissRevealScreen();
		WalletPasswordScreen screen = WalletPasswordScreen.forWallet(
				requireContext(), WalletCoin.XMR, walletName,
				getString(R.string.key13_title_keys), walletName,
				R.string.key13_row_keys)
				.icon(R.drawable.ic_key)
				.guardConfirm();
		screen.onClose(() -> {
			if (revealScreen == screen) {
				revealScreen = null;
				revealAsked = false;
				revealKind = REVEAL_NONE;
			}
		}).onSubmit(entry -> {
			if (!viewModel.walletOpen(walletId)) {
				entry.wipe();
				dismissRevealScreen();
				returnToList();
				return;
			}
			revealAsked = true;
			viewModel.revealKeys(walletId, entry.password);
		});
		revealScreen = screen;
		revealKind = REVEAL_KEYS;
		track(screen.dialog);
		screen.show();
	}

	private void onKeyReveal(
			com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager
					.KeyReveal r) {
		com.professor.zerion.android.vault.wallet.WalletKeys keys = r.keys;
		if (revealKind != REVEAL_KEYS) {
			viewModel.releaseKeys(keys);
			return;
		}
		WalletPasswordScreen asking = revealScreen;
		boolean shows = r.walletId.equals(walletId) && revealAsked
				&& asking != null && asking.isShowing()
				&& viewModel.walletOpen(walletId);
		revealAsked = false;
		dismissRevealScreen();
		if (!shows) {
			viewModel.releaseKeys(keys);
			return;
		}
		if (keys == null) {
			track(WalletKeyScreen.unavailable(requireContext(),
					WalletCoin.XMR)).show();
			return;
		}
		if (!viewModel.claimKeys(walletId, keys)) return;
		WalletKeyScreen[] opened = new WalletKeyScreen[1];
		opened[0] = WalletKeyScreen.openOver(this, walletName, keys,
				() -> viewModel.walletOpen(walletId), () -> {
					viewModel.releaseKeys(keys);
					if (opened[0] != null) {
						trackedDialogs.remove(opened[0].dialog);
					}
				});
		trackedDialogs.add(opened[0].dialog);
		opened[0].dialog.show();
	}

	private void onSeedReveal(String id) {
		if (revealKind != REVEAL_PHRASE) {
			viewModel.discardRecoverySeed(id);
			return;
		}
		WalletPasswordScreen asking = revealScreen;
		boolean shows = id.equals(walletId) && revealAsked && asking != null
				&& asking.isShowing() && viewModel.walletOpen(walletId);
		revealAsked = false;
		dismissRevealScreen();
		if (!shows) {
			viewModel.discardRecoverySeed(id);
			return;
		}
		phraseShown = true;
		showNextFragment(XmrRecoveryPhraseFragment.newInstance(walletId,
				walletName, false));
	}

	private void dismissRevealScreen() {
		WalletPasswordScreen s = revealScreen;
		revealScreen = null;
		revealKind = REVEAL_NONE;
		if (s != null) s.dismiss();
	}

	@androidx.annotation.VisibleForTesting
	@Nullable
	WalletPasswordScreen revealScreen() {
		return revealScreen;
	}

	private void showRename() {
		if (!isAdded()) return;
		track(WalletPasswordScreen.forWallet(requireContext(), WalletCoin.XMR,
				walletName,
				getString(R.string.wallet_rename), "", R.string.wallet_rename)
				.icon(R.drawable.ic_edit)
				.extraField(R.string.uw_wallet_name_hint,
						android.text.InputType.TYPE_CLASS_TEXT
								| android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
						walletName, true)
				.closeOnSubmit()
				.onSubmit(entry -> viewModel.renameWallet(walletId, entry.extra,
						entry.password))
				.show().dialog);
	}

	private void showDelete() {
		viewModel.whenSpendQuarantined(walletId, quarantined -> {
			if (isAdded()) showDelete(quarantined);
		});
	}

	private void showDelete(boolean quarantined) {
		if (quarantined) {
			track(new SecureAlertDialogBuilder(requireContext())
					.setTitle(R.string.wallet_delete)
					.setMessage(R.string.wallet_xmr_delete_unresolved_body)
					.setPositiveButton(R.string.wallet_delete, (d, w) ->
							promptPassword(R.string.wallet_delete, pw ->
									viewModel.deleteWalletAcknowledgingUnresolvedSend(
											walletId, pw)))
					.setNegativeButton(android.R.string.cancel, null)
					.create()).show();
			return;
		}
		promptPassword(R.string.wallet_delete, pw -> {
			viewModel.deleteWallet(walletId, pw);
		});
	}

	private interface PwSink {
		void accept(char[] password);
	}

	private void promptPassword(int titleRes, PwSink sink) {
		if (!isAdded()) return;
		WalletPasswordScreen asked = WalletPasswordScreen.forWallet(
				requireContext(), WalletCoin.XMR,
				walletName, getString(titleRes), walletName, titleRes)
				.icon(titleRes == R.string.wallet_delete ? R.drawable.ic_delete
						: R.drawable.ic_key);
		if (titleRes == R.string.wallet_delete) asked.guardConfirm();
		track(asked.closeOnSubmit()
				.onSubmit(entry -> sink.accept(entry.password))
				.show().dialog);
	}

	private static char[] extract(android.widget.EditText e) {
		android.text.Editable ed = e.getText();
		if (ed == null) return new char[0];
		char[] out = new char[ed.length()];
		ed.getChars(0, ed.length(), out, 0);
		e.setText("");
		return out;
	}

	@Override
	public void onDestroyView() {
		boolean turning = !leaving
				&& requireActivity().isChangingConfigurations();
		if (!leaving && !phraseShown && !turning) {
			closeWallet();
		}
		viewModel.keepSend(turning ? keptSend() : null);
		dropSendPassword();
		if (sendFlowActive && !turning) {
			lastReview = null;
			forgetReviewAbout();
			viewModel.cancelSend();
		}
		sendFlowActive = false;
		restoreAuthorize = false;
		authorizeDialog = null;
		sendStateBefore = null;
		dismissSendDialog();
		dismissTrackedDialogs();
		txScreens.forget();
		super.onDestroyView();
	}

	private void onBack() {
		returnToList();
	}

	private void returnToList() {
		if (!isAdded()) return;
		closeWallet();
		androidx.fragment.app.FragmentManager fm =
				requireActivity().getSupportFragmentManager();
		if (leaving || fm.isStateSaved()) return;
		leaving = true;
		if (fm.getBackStackEntryCount() > 0) {
			fm.popBackStack();
		} else {
			showNextFragment(XmrWalletFragment.newInstance());
		}
	}

	private static String formatXmr(long atomic) {
		long whole = atomic / 1_000_000_000_000L;
		long frac = atomic % 1_000_000_000_000L;
		String f = String.format(Locale.US, "%012d", frac);
		while (f.length() > 4 && f.endsWith("0")) f = f.substring(0, f.length() - 1);
		return whole + "." + f;
	}

	private int dp(int val) {
		return Math.round(val * getResources().getDisplayMetrics().density);
	}

	private void toast(String s) {
		if (isAdded()) {
			Toast.makeText(requireContext(), s, Toast.LENGTH_SHORT).show();
		}
	}
}
