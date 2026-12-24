package com.professor.zerion.android.vault.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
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
import com.google.android.material.materialswitch.MaterialSwitch;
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
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthPoisonGuard;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorEndpoints;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import javax.inject.Inject;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class EthWalletDetailFragment extends BaseFragment {

	public static final String TAG = "EthWalletDetailFragment";

	static final String RATIO_CURRENCY = "USD";
	static final long STATUS_TICK_MS = 30_000L;

	private static final String ARG_ID = "walletId";
	private static final String ARG_NAME = "walletName";
	private static final String ARG_PASSWORD = "walletHasPassword";
	private static final String SCAN_SCHEME = "ethereum:";
	private static final String SCAN_PAY = "pay-";
	private static final String SCAN_MAINNET = "1";
	private static final int SCAN_MAX_LENGTH = 1024;
	private static final Pattern SCAN_ADDRESS =
			Pattern.compile("^0x[0-9a-fA-F]{40}$");

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private EthViewModel viewModel;
	private EthSwapViewModel swapModel;
	private VaultViewModel vaultModel;
	private WalletSectionGate bitcoinGate;
	private final List<EthViewModel.WalletItem> bitcoinWallets = new ArrayList<>();
	@Nullable
	private ThorSwapService.Request bitcoinPending;
	private String bitcoinDestinationWallet = "";
	private int bitcoinDestinationIndex = -1;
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
	private final WalletSecretAsk secretAsk = new WalletSecretAsk();
	@Nullable
	private Dialog busyDialog;
	@Nullable
	private Dialog sendingDialog;
	@Nullable
	private VaultSecureScreen sendScreen;
	@Nullable
	private EthSendReviewDialog review;
	private boolean reviewPending;
	private boolean reviewFromForm;
	@Nullable
	private EthViewModel.Review.Kind reviewAwaited;
	private boolean swapQuoteAwaited;
	@Nullable
	private Runnable replaceAgain;
	@Nullable
	private EthInline formInline;
	@Nullable
	private EthInline.Button reviewProgress;
	private EthInline notice;
	private Notice noticeFor = Notice.NONE;
	private EthInline.Button sendProgress;
	private EthInline.Button refreshProgress;
	private View statusSpinner;
	private View statusRetry;
	private EthRefresh.Status refreshState = EthRefresh.Status.IDLE;
	private final Handler ticker = new Handler(Looper.getMainLooper());
	private final Runnable tick = new Runnable() {
		@Override
		public void run() {
			renderStatus(viewModel.getBalances().getValue());
			ticker.postDelayed(this, STATUS_TICK_MS);
		}
	};

	enum Notice { NONE, SENDER, REPLACE, DELETE, ERROR }
	@Nullable
	private String formPasted;
	@Nullable
	private String reviewPasted;
	@Nullable
	private String reviewFiat;
	@Nullable
	private String sentFiat;
	@Nullable
	private EthSendPlan sentFiatPlan;
	@Nullable
	private EthSendAmount sendAmount;
	private int viewGeneration;
	private final List<Dialog> trackedDialogs = new ArrayList<>();
	private final Map<WalletBalanceCache.Asset, Consumer<Boolean>> tokenSwitches =
			new EnumMap<>(WalletBalanceCache.Asset.class);
	@Nullable
	private EthSwapScreens.Form swapForm;
	@Nullable
	private SwapChain swapScanChain;
	@Nullable
	private EthSwapScreens.Review swapReview;
	@Nullable
	private ThorSwapService.Review swapConfirmed;
	@Nullable
	private EthSwapHistory.Screen swapHistory;
	private boolean swapFormRequested;
	private boolean swapSettingsRequested;
	private final EthSwapHistory.Asked swapHistoryAsked =
			new EthSwapHistory.Asked();
	private boolean swapQuotePending;
	private boolean swapSavePending;
	private boolean unconfirmedShown;
	@Nullable
	private EthViewModel.Fiat fiat;
	@VisibleForTesting
	java.util.function.LongSupplier clock = System::currentTimeMillis;
	private final android.view.ViewTreeObserver.OnWindowFocusChangeListener
			focusListener = focused -> viewModel.screenFocused(walletId,
					focused);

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
							toast(getString(R.string.eth_scan_only_address));
							return;
						}
						if (sendScreen != null && sendScreen.dialog.isShowing()) {
							formPasted = null;
							((EditText) sendScreen.find(R.id.eth_send_address))
									.setText(address);
						}
					});

	private final ActivityResultLauncher<Intent> swapScanLauncher =
			registerForActivityResult(
					new ActivityResultContracts.StartActivityForResult(),
					result -> {
						SwapChain chain = swapScanChain;
						swapScanChain = null;
						String scanned = result.getData() == null ? null
								: result.getData().getStringExtra(
								TransferQrScannerActivity.EXTRA_SCANNED_LINK);
						EthSwapScreens.Form form = swapForm;
						if (chain == null || scanned == null || form == null
								|| !EthSwapScreens.takesScan(chain,
								result.getResultCode(), scanned, form,
								walletOpen())) {
							return;
						}
						form.scanned(chain, scanned);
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
		swapModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(EthSwapViewModel.class);
		vaultModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(VaultViewModel.class);
		bitcoinGate = new WalletSectionGate(this, vaultModel, coin -> {
			if (coin == WalletCoin.BTC) vaultModel.loadSwapBtcWallets();
		});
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
		statusSpinner = v.findViewById(R.id.eth_ux10_status_spinner);
		statusRetry = v.findViewById(R.id.eth_ux10_status_retry);
		statusRetry.setOnClickListener(x -> viewModel.refresh(walletId));
		notice = EthInline.in(v);
		noticeFor = Notice.NONE;
		sendProgress = new EthInline.Button(v.findViewById(R.id.eth_btn_send));
		refreshProgress = new EthInline.Button(
				v.findViewById(R.id.eth_btn_refresh));
		refreshState = EthRefresh.Status.IDLE;
		v.findViewById(R.id.eth_btn_send).setOnClickListener(x -> askSend());
		v.findViewById(R.id.eth_btn_refresh).setOnClickListener(
				x -> viewModel.refresh(walletId));
		v.findViewById(R.id.eth_btn_swap).setOnClickListener(
				x -> requestSwap());
		leaving = false;
		requireActivity().getOnBackPressedDispatcher().addCallback(
				getViewLifecycleOwner(), new OnBackPressedCallback(true) {
					@Override
					public void handleOnBackPressed() {
						leave();
					}
				});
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
		viewModel.screenStarted(walletId);
		View root = getView();
		if (root != null) {
			root.getViewTreeObserver().addOnWindowFocusChangeListener(
					focusListener);
		}
		ticker.removeCallbacks(tick);
		ticker.postDelayed(tick, STATUS_TICK_MS);
	}

	@Override
	public void onStop() {
		View root = getView();
		if (root != null) {
			root.getViewTreeObserver().removeOnWindowFocusChangeListener(
					focusListener);
		}
		ticker.removeCallbacks(tick);
		viewModel.stopPolling();
		closeReview();
		closeSwapReview();
		super.onStop();
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		if (!leaving && !requireActivity().isChangingConfigurations()) {
			closeWallet();
		}
		ticker.removeCallbacks(tick);
		dismissBusy();
		dismissSending();
		closeAll();
	}

	private void closeAll() {
		viewGeneration++;
		closeReview();
		dropFormReview();
		for (Dialog d : new ArrayList<>(trackedDialogs)) {
			try {
				if (d.isShowing()) d.dismiss();
			} catch (RuntimeException ignored) {
			}
		}
		trackedDialogs.clear();
		txScreens.forget();
		sendScreen = null;
		formInline = null;
		reviewProgress = null;
		replaceAgain = null;
		reviewAwaited = null;
		swapQuoteAwaited = false;
		sendAmount = null;
		formPasted = null;
		reviewPasted = null;
		reviewFiat = null;
		sentFiat = null;
		sentFiatPlan = null;
		closeSwapReview();
		if (bitcoinGate != null) bitcoinGate.dismiss();
		bitcoinPending = null;
		bitcoinDestinationWallet = "";
		bitcoinDestinationIndex = -1;
		swapForm = null;
		swapScanChain = null;
		swapHistory = null;
		swapFormRequested = false;
		swapSettingsRequested = false;
		swapHistoryAsked.drop();
		swapQuotePending = false;
		swapSavePending = false;
	}

	private void closeSwapReview() {
		EthSwapScreens.Review r = swapReview;
		swapReview = null;
		if (r != null && r.isOpen()) {
			r.close();
			swapModel.discard();
		}
	}

	private void closeReview() {
		reviewPending = false;
		EthSendReviewDialog r = review;
		review = null;
		if (r != null) r.close();
	}

	private boolean reviewBusy() {
		if (reviewPending || (review != null && review.isOpen())) {
			toast(getString(R.string.eth_review_busy));
			return true;
		}
		return false;
	}

	private boolean walletOpen() {
		return !walletId.isEmpty() && viewModel.sectionOpen()
				&& walletId.equals(viewModel.openWalletId());
	}

	private void closeWallet() {
		String open = viewModel.openWalletId();
		if (open == null || walletId.equals(open)) viewModel.close();
	}

	private void leave() {
		if (!isAdded()) return;
		closeWallet();
		androidx.fragment.app.FragmentManager fm =
				requireActivity().getSupportFragmentManager();
		if (leaving || fm.isStateSaved()) return;
		leaving = true;
		if (fm.getBackStackEntryCount() > 0) {
			fm.popBackStack();
		} else {
			showNextFragment(EthWalletFragment.newInstance());
		}
	}

	private boolean drawsNothing() {
		if (walletOpen()) return false;
		balanceRows.removeAllViews();
		balanceStatus.setText("");
		gasNote.setVisibility(View.GONE);
		historyContainer.removeAllViews();
		historyEmpty.setVisibility(View.GONE);
		return true;
	}

	private void observe() {
		viewModel.getSection().observe(getViewLifecycleOwner(), s -> {
			if (s != null && s != EthViewModel.Section.OPEN) {
				closeAll();
				leave();
			}
		});
		viewModel.getBalances().observe(getViewLifecycleOwner(),
				this::renderBalances);
		viewModel.getShownAssets().observe(getViewLifecycleOwner(),
				shown -> renderBalances(viewModel.getBalances().getValue()));
		viewModel.getTokens().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.TokenList list = ev == null ? null
					: ev.getIfNotHandled();
			if (list != null && list.walletId.equals(walletId)
					&& walletOpen()) {
				showTokens(list);
			}
		});
		viewModel.getTokenRestore().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.TokenRestore r = ev == null ? null
					: ev.getIfNotHandled();
			if (r != null && r.walletId.equals(walletId)) restoreToken(r);
		});
		viewModel.getFiat().observe(getViewLifecycleOwner(), f -> {
			fiat = f;
			renderBalances(viewModel.getBalances().getValue());
			EthSendAmount s = sendAmount;
			if (s != null) s.fiat(f);
			EthSwapScreens.Form form = swapForm;
			if (form != null) form.prices(swapPrices());
		});
		viewModel.getBalances().observe(getViewLifecycleOwner(), b -> {
			EthSendAmount s = sendAmount;
			if (s != null) s.balances(b);
			EthSwapScreens.Form form = swapForm;
			if (form != null && walletOpen()) {
				form.balances(EthSwapScreens.held(spendable(b)));
			}
		});
		viewModel.getMax().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Max m = ev == null ? null : ev.getIfNotHandled();
			if (m == null || !m.walletId.equals(walletId) || !walletOpen()) {
				return;
			}
			EthSendAmount s = sendAmount;
			if (s != null) s.maxResult(m);
			EthSwapScreens.Form form = swapForm;
			if (form != null) form.maxResult(m.request, m.amount, m.message);
		});
		viewModel.getRefreshStatus().observe(getViewLifecycleOwner(), r -> {
			refreshState = r == null ? EthRefresh.Status.IDLE : r;
			renderStatus(viewModel.getBalances().getValue());
		});
		viewModel.getSender().observe(getViewLifecycleOwner(),
				this::renderSender);
		viewModel.getReview().observe(getViewLifecycleOwner(),
				this::renderReview);
		viewModel.getDeleteChecking().observe(getViewLifecycleOwner(), w -> {
			if (w != null && w.pending && w.walletId.equals(walletId)) {
				noticeFor = Notice.DELETE;
				notice.working(getString(R.string.eth_ux10_checking_wallet));
			} else if (noticeFor == Notice.DELETE) {
				clearNotice();
			}
		});
		viewModel.getSending().observe(getViewLifecycleOwner(),
				x -> updateSending());
		swapModel.getSending().observe(getViewLifecycleOwner(),
				x -> updateSending());
		swapModel.getQuoting().observe(getViewLifecycleOwner(),
				this::renderQuoting);
		viewModel.getHistory().observe(getViewLifecycleOwner(),
				this::renderHistory);
		viewModel.getTxDates().observe(getViewLifecycleOwner(),
				d -> refreshTxScreen());
		viewModel.getBusy().observe(getViewLifecycleOwner(), busy -> updateBusy());
		observeSwaps();
		viewModel.getError().observe(getViewLifecycleOwner(), ev -> {
			Integer res = ev == null ? null : ev.getIfNotHandled();
			if (res == null) return;
			if (res == R.string.eth_error_wrong_password) {
				String named = secretAsk.wrongUnnamed(requireContext(),
						WalletCoin.ETH, viewModel.credentialIsPin(),
						viewModel.getSection().getValue()
								== EthViewModel.Section.THROTTLED,
						viewModel.walletPasswordThrottled(walletId));
				if (named != null) {
					toast(named);
					return;
				}
			}
			secretAsk.forget();
			showError(res);
		});
		viewModel.getReceive().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Receive r = ev == null ? null : ev.getIfNotHandled();
			if (r != null && r.walletId.equals(walletId) && walletOpen()) {
				showReceive(r.address);
			}
		});
		viewModel.getConfirm().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Confirm c = ev == null ? null : ev.getIfNotHandled();
			if (c == null) return;
			reviewPending = false;
			boolean awaited = reviewAwaited != null;
			reviewAwaited = null;
			if (awaited) askConfirmation(c);
		});
		viewModel.getPlan().observe(getViewLifecycleOwner(), ev -> {
			EthSendPlan p = ev == null ? null : ev.getIfNotHandled();
			if (p == null) return;
			boolean awaited = reviewAwaited != null;
			reviewAwaited = null;
			if (awaited) showReview(p);
		});
		viewModel.getSent().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Sent s = ev == null ? null : ev.getIfNotHandled();
			if (s != null && s.plan.walletId().equals(walletId) && walletOpen()) {
				showResult(s);
			}
		});
		viewModel.getPhrase().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Phrase p = ev == null ? null : ev.getIfNotHandled();
			if (p == null || !viewModel.claim(p.words)) return;
			if (!p.walletId.equals(walletId)) {
				viewModel.release(p.words);
				return;
			}
			int generation = viewGeneration;
			track(RecoveryPhraseDialog.create(requireContext(), walletName,
					p.words, () -> {
						viewModel.release(p.words);
						if (generation == viewGeneration) {
							viewModel.backupShown(p.walletId);
						}
					})).show();
		});
		viewModel.getPrivateKey().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.PrivateKey k = ev == null ? null
					: ev.getIfNotHandled();
			if (k == null) return;
			if (!k.walletId.equals(walletId) || !walletOpen()) {
				viewModel.releaseKeys(k.keys);
				return;
			}
			if (k.keys == null) {
				track(WalletKeyScreen.unavailable(requireContext(),
						WalletCoin.ETH)).show();
				return;
			}
			if (!viewModel.claimKeys(k.keys)) return;
			track(WalletKeyScreen.openOver(this, walletName, k.keys,
					this::walletOpen,
					() -> viewModel.releaseKeys(k.keys)).dialog).show();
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
			if (distinct != null && distinct) showSendForm();
		});
		viewModel.getNodeConfig().observe(getViewLifecycleOwner(), cfg -> {
			if (cfg == null || !nodesRequested) return;
			nodesRequested = false;
			track(EthNodeSettings.open(requireContext(), cfg,
					EthWalletFragment.nodeHost(viewModel)).dialog).show();
		});
	}

	private void updateBusy() {
		Boolean a = viewModel.getBusy().getValue();
		if (a != null && a) showBusy();
		else dismissBusy();
	}

	private void updateSending() {
		Boolean a = viewModel.getSending().getValue();
		Boolean b = swapModel.getSending().getValue();
		if ((a != null && a) || (b != null && b)) showSending();
		else dismissSending();
	}

	private void showSending() {
		if (!isAdded()) return;
		if (sendingDialog != null && sendingDialog.isShowing()) return;
		VaultSecureScreen screen = VaultSecureScreen.open(requireContext(),
				R.layout.vt_screen_send_progress);
		((TextView) screen.find(R.id.vt_progress_label)).setText(
				R.string.uw_btc_signing);
		screen.dialog.setCancelable(false);
		sendingDialog = screen.dialog;
		screen.dialog.show();
	}

	private void dismissSending() {
		Dialog d = sendingDialog;
		sendingDialog = null;
		if (d != null && d.isShowing()) d.dismiss();
	}

	private void askSend() {
		if (!walletOpen()) {
			leave();
			return;
		}
		if (sendProgress.running()) return;
		clearNotice();
		sendProgress.start(getString(R.string.eth_ux10_checking_nodes), null,
				true);
		viewModel.checkSender(walletId);
	}

	private void clearNotice() {
		noticeFor = Notice.NONE;
		notice.hide();
	}

	private void failNotice(Notice kind, @StringRes int message,
			@Nullable Runnable again) {
		noticeFor = kind;
		boolean swaps = EthErrorText.offersSwapSettings(message);
		boolean nodes = EthErrorText.offersNodes(message);
		notice.failed(getString(message),
				EthErrorText.offersRetry(message) ? again : null,
				swaps ? getString(R.string.eth_swap_settings)
						: nodes ? getString(R.string.eth_nodes_title) : null,
				swaps ? this::requestSwapSettings
						: nodes ? this::openNodeSettings : null);
	}

	@VisibleForTesting
	void renderSender(@Nullable EthViewModel.Work w) {
		if (!isAdded()) return;
		boolean mine = w != null && w.walletId.equals(walletId);
		if (mine && w.pending) {
			sendProgress.start(getString(R.string.eth_ux10_checking_nodes),
					null, true);
			return;
		}
		sendProgress.stop();
		if (mine && w.error != 0) {
			failNotice(Notice.SENDER, w.error, this::askSend);
		} else if (noticeFor == Notice.SENDER) {
			clearNotice();
		}
	}

	@VisibleForTesting
	void renderReview(@Nullable EthViewModel.Review r) {
		if (!isAdded()) return;
		boolean mine = r != null && r.walletId.equals(walletId);
		boolean pending = mine && r.pending;
		boolean form = mine && r.kind == EthViewModel.Review.Kind.SEND;
		reviewPending = pending;
		EthInline.Button button = reviewProgress;
		EthInline inline = formInline;
		if (button != null) {
			if (pending && form) {
				button.start(getString(R.string.eth_ux10_checking_network),
						null, true);
			} else {
				button.stop();
			}
		}
		if (pending) {
			if (form) {
				if (inline != null) inline.hide();
			} else {
				noticeFor = Notice.REPLACE;
				notice.working(getString(R.string.eth_ux10_checking_network));
			}
			return;
		}
		reviewFromForm = false;
		if (!mine || r.error == 0) {
			if (noticeFor == Notice.REPLACE) clearNotice();
			return;
		}
		if (form) {
			if (inline == null) return;
			MaterialButton primary = sendScreen == null ? null
					: sendScreen.find(R.id.vt_frame_primary);
			boolean nodes = EthErrorText.offersNodes(r.error);
			inline.failed(getString(r.error),
					EthErrorText.offersRetry(r.error) && primary != null
							? primary::performClick : null,
					nodes ? getString(R.string.eth_nodes_title) : null,
					nodes ? this::openNodeSettings : null);
			return;
		}
		failNotice(Notice.REPLACE, r.error, replaceAgain);
	}

	private void dropFormReview() {
		EthInline inline = formInline;
		if (inline != null) inline.hide();
		EthInline.Button button = reviewProgress;
		if (button != null) button.stop();
		if (reviewAwaited == EthViewModel.Review.Kind.SEND) {
			reviewAwaited = null;
		}
		EthViewModel.Review r = viewModel.getReview().getValue();
		boolean shown = r != null
				&& r.kind == EthViewModel.Review.Kind.SEND;
		if (!reviewFromForm && !shown) return;
		reviewFromForm = false;
		reviewPending = false;
		viewModel.dropReview();
	}

	private void startSwapWait() {
		swapQuotePending = true;
		swapQuoteAwaited = true;
		EthSwapScreens.Form form = swapForm;
		if (form != null) {
			form.quoting(getString(R.string.eth_ux10_swap_checking));
		}
	}

	private void endSwapWait() {
		swapQuotePending = false;
		EthSwapScreens.Form form = swapForm;
		if (form != null && form.quoteRunning()) form.quoteIdle();
	}

	private void dropSwapQuote() {
		boolean waiting = swapQuotePending || bitcoinPending != null;
		bitcoinPending = null;
		swapQuotePending = false;
		swapQuoteAwaited = false;
		if (waiting || swapModel.getQuoting().getValue() != null) {
			swapModel.dropQuote();
		}
	}

	@VisibleForTesting
	void renderQuoting(@Nullable EthSwapViewModel.Quote q) {
		if (!isAdded()) return;
		if (q == null && bitcoinPending != null) return;
		swapQuotePending = q != null && q.pending;
		EthSwapScreens.Form form = swapForm;
		if (form == null) return;
		if (q == null) {
			form.quoteIdle();
		} else if (q.pending) {
			form.quoting(getString(R.string.eth_ux10_swap_checking));
		} else {
			boolean swaps = EthErrorText.offersSwapSettings(q.error);
			boolean nodes = EthErrorText.offersNodes(q.error);
			form.quoteFailed(getString(q.error),
					EthErrorText.offersRetry(q.error),
					swaps ? getString(R.string.eth_swap_settings)
							: nodes ? getString(R.string.eth_nodes_title) : null,
					swaps ? this::requestSwapSettings
							: nodes ? this::openNodeSettings : null);
		}
	}

	private void observeSwaps() {
		bitcoinGate.observe(getViewLifecycleOwner());
		vaultModel.getSwapBtcTargets().observe(getViewLifecycleOwner(), ev -> {
			List<VaultViewModel.SwapTarget> list = ev == null ? null
					: ev.getIfNotHandled();
			if (list == null) return;
			bitcoinWallets.clear();
			for (VaultViewModel.SwapTarget t : list) {
				bitcoinWallets.add(new EthViewModel.WalletItem(t.id, t.name,
						t.hasPassword));
			}
		});
		vaultModel.getBtcSwapDestination().observe(getViewLifecycleOwner(), ev -> {
			VaultViewModel.BtcSwapDestination d = ev == null ? null
					: ev.getIfNotHandled();
			if (d != null) onBitcoinDestination(d);
		});
		swapModel.getError().observe(getViewLifecycleOwner(), ev -> {
			Integer res = ev == null ? null : ev.getIfNotHandled();
			if (res == null) return;
			EthSwapViewModel.Quote asked = swapModel.getQuoting().getValue();
			if (asked == null || !asked.pending) endSwapWait();
			swapFormRequested = false;
			swapSettingsRequested = false;
			swapSavePending = false;
			if (res == R.string.eth_error_wrong_password) {
				toast(hasPassword
						&& viewModel.walletPasswordThrottled(walletId)
						? getString(R.string.wallet_auth_too_many)
						: hasPassword ? getString(R.string.uw_section_wrong)
						: EthSwapScreens.wrongSecret(requireContext(),
						R.string.eth_asset_name, viewModel.credentialIsPin(),
						null));
				return;
			}
			showError(res);
		});
		swapModel.getSettings().observe(getViewLifecycleOwner(), s -> {
			if (s == null) return;
			if (swapSavePending) {
				swapSavePending = false;
				toast(getString(R.string.eth_swap_saved));
				return;
			}
			if (swapSettingsRequested) {
				swapSettingsRequested = false;
				swapFormRequested = false;
				openSwapSettings(s);
				return;
			}
			if (!swapFormRequested) return;
			swapFormRequested = false;
			if (s.usable()) openSwapForm();
			else openSwapSettings(s);
		});
		swapModel.getReview().observe(getViewLifecycleOwner(), ev -> {
			ThorSwapService.Review r = ev == null ? null : ev.getIfNotHandled();
			if (r != null) showSwapReview(r);
		});
		swapModel.getDestinations().observe(getViewLifecycleOwner(), d -> {
			EthSwapScreens.Form form = swapForm;
			if (d == null || form == null
					|| !EthSwapScreens.takesList(d, form, walletOpen())) {
				return;
			}
			form.offered(d.assets);
		});
		swapModel.getWalletCheck().observe(getViewLifecycleOwner(), ev -> {
			EthSwapViewModel.WalletCheck r = ev == null ? null
					: ev.getIfNotHandled();
			if (r == null) return;
			EthSwapScreens.Form form = swapForm;
			if (form == null || !form.dialog.isShowing() || !walletOpen()
					|| !form.walletChecked(r)) {
				swapModel.dropChecked(r.wallet);
			}
		});
		swapModel.getSent().observe(getViewLifecycleOwner(), ev -> {
			ThorSwapService.Sent s = ev == null ? null : ev.getIfNotHandled();
			if (s != null) showSwapResult(s);
		});
		swapModel.getRecords().observe(getViewLifecycleOwner(), answer -> {
			if (!swapHistoryAsked.takes(answer, walletId, false,
					walletOpen())) {
				return;
			}
			List<SwapJournal.Record> list = answer.list;
			if (list == null) {
				EthSwapHistory.Screen shown = swapHistory;
				if (shown != null && shown.dialog.isShowing()) {
					shown.failed(EthSwapHistory.unreadText(answer.error, false));
					return;
				}
				showError(EthSwapHistory.unreadText(answer.error, false));
				return;
			}
			EthSwapHistory.Screen open = swapHistory;
			if (open != null && open.dialog.isShowing()) {
				open.show(list);
			} else {
				showSwapHistory(list);
			}
		});
		swapModel.getPreviewed().observe(getViewLifecycleOwner(), ev -> {
			EthSwapViewModel.Previewed p = ev == null ? null
					: ev.getIfNotHandled();
			EthSwapScreens.Form form = swapForm;
			if (p != null && form != null && form.dialog.isShowing()
					&& walletOpen()) {
				form.previewed(p);
			}
		});
	}

	private void requestSwap() {
		if (!walletOpen()) {
			leave();
			return;
		}
		if (swapQuotePending || (swapReview != null && swapReview.isOpen())) {
			toast(getString(R.string.eth_review_busy));
			return;
		}
		clearNotice();
		swapFormRequested = true;
		viewModel.loadWallets();
		vaultModel.loadSwapBtcWallets();
		swapModel.loadSettings();
	}

	private void requestSwapSettings() {
		swapSettingsRequested = true;
		swapModel.loadSettings();
	}

	private void requestSwapHistory() {
		swapHistoryAsked.ask(swapModel.loadRecords(walletId));
	}

	private void openSwapSettings(ThorEndpoints current) {
		if (!walletOpen()) {
			leave();
			return;
		}
		track(EthSwapScreens.openSettings(requireContext(), current, next -> {
			swapSavePending = true;
			swapModel.saveSettings(next);
		}).dialog).show();
	}

	private void openSwapForm() {
		if (!walletOpen()) {
			leave();
			return;
		}
		EthSwapScreens.Form screen = swapForm(requireContext(),
				walletId, this::swapWallets, () -> new ArrayList<>(bitcoinWallets),
				() -> bitcoinGate.open(WalletCoin.BTC), shownAssets(),
				viewModel.getBalances().getValue(),
				new EthSwapScreens.FormHost() {
					@Override
					public void quote(ThorSwapService.Request request) {
						if (swapQuotePending
								|| (swapReview != null && swapReview.isOpen())) {
							toast(getString(R.string.eth_review_busy));
							return;
						}
						if (!request.outside
								&& request.to.own == ThorAsset.BTC) {
							askBitcoinDestination(request);
							return;
						}
						startSwapWait();
						swapModel.quote(request);
					}

					@Override
					public void scan(SwapChain chain) {
						launchSwapScanner(chain);
					}

					@Override
					public void track(Dialog dialog) {
						EthWalletDetailFragment.this.track(dialog);
					}

					@Override
					public void caseChecked(SwapChain chain, String entered) {
						if (walletOpen()) swapModel.caseChecked(chain, entered);
					}

					@Override
					public boolean walletPasswordThrottled(String id) {
						return viewModel.walletPasswordThrottled(id);
					}

					@Override
					public long checkWallet(String id, @Nullable char[] password) {
						if (!walletOpen()) {
							if (password != null) Arrays.fill(password, '\0');
							return EthSwapScreens.NO_REQUEST;
						}
						return swapModel.checkWallet(id, password);
					}

					@Override
					public void dropChecked(ThorSwapService.CheckedWallet wallet) {
						swapModel.dropChecked(wallet);
					}

					@Override
					public long preview(ThorAsset from, BigInteger amount,
							SwapAsset to) {
						return walletOpen() ? swapModel.preview(
								new ThorSwapService.PreviewRequest(walletId,
										from, amount, to))
								: EthSwapScreens.NO_REQUEST;
					}

					@Override
					public void history() {
						requestSwapHistory();
					}
				});
		screen.values((asset, atomic) -> {
			EthViewModel.Fiat f = fiat;
			return f == null || !f.shown ? null
					: EthSwapScreens.value(f.rates, f.currency, asset, atomic);
		});
		screen.prices(swapPrices());
		screen.maxEth(() -> walletOpen()
				? viewModel.max(walletId, null, true, true)
				: EthSwapScreens.NO_REQUEST);
		swapForm = screen;
		screen.onEdited(() -> {
			if (swapForm == screen) dropSwapQuote();
		});
		screen.dialog.setOnDismissListener(d -> {
			screen.forget();
			swapModel.dropPreviews();
			if (swapForm == screen) {
				dropSwapQuote();
				swapForm = null;
			}
		});
		track(screen.dialog).show();
		screen.asked(swapModel.loadDestinations(walletId));
	}

	@Nullable
	private EthSwapScreens.Prices swapPrices() {
		return swapPrices(fiat);
	}

	@Nullable
	static EthSwapScreens.Prices swapPrices(@Nullable EthViewModel.Fiat f) {
		if (f == null || !f.shown || f.rates == null) return null;
		EthPrice.Rates rates = f.rates;
		String currency = f.currency;
		return new EthSwapScreens.Prices() {
			@Nullable
			@Override
			public java.math.BigDecimal price(ThorAsset asset) {
				WalletBalanceCache.Asset a = asset.ethAsset;
				return a == null ? null : rates.get(a, currency);
			}

			@Override
			public String currency() {
				return currency;
			}
		};
	}

	private void launchSwapScanner(SwapChain chain) {
		if (!walletOpen()) {
			leave();
			return;
		}
		swapScanChain = chain;
		if (getActivity() instanceof VaultActivity) {
			((VaultActivity) getActivity()).setExpectingChildResult();
		}
		Intent i = new Intent(requireContext(), TransferQrScannerActivity.class);
		i.putExtra(TransferQrScannerActivity.EXTRA_ACCEPT_ANY, true);
		swapScanLauncher.launch(i);
	}

	private void askBitcoinDestination(ThorSwapService.Request request) {
		EthViewModel.WalletItem target = null;
		for (EthViewModel.WalletItem w : bitcoinWallets) {
			if (w.id.equals(request.toWalletId)) target = w;
		}
		if (target == null) return;
		String id = target.id;
		bitcoinPending = request;
		if (!target.hasPassword) {
			startSwapWait();
			vaultModel.bitcoinSwapDestination(id, null);
			return;
		}
		Dialog prompt = EthSwapScreens.openWalletPassword(requireContext(),
				target.name, R.string.wallet_asset_bitcoin, password -> {
					if (bitcoinPending != request) {
						Arrays.fill(password, '\0');
						return;
					}
					startSwapWait();
					vaultModel.bitcoinSwapDestination(id, password);
				}).dialog;
		track(prompt).show();
	}

	private void onBitcoinDestination(VaultViewModel.BtcSwapDestination d) {
		ThorSwapService.Request request = bitcoinPending;
		bitcoinPending = null;
		if (request == null || !request.toWalletId.equals(d.walletId)) return;
		String address = d.address;
		if (address == null || d.error != null) {
			endSwapWait();
			toast(EthSwapScreens.destinationError(requireContext(), d.error,
					null));
			return;
		}
		if (!walletOpen() || swapForm == null || !swapForm.dialog.isShowing()) {
			endSwapWait();
			return;
		}
		bitcoinDestinationWallet = d.walletId;
		bitcoinDestinationIndex = d.index;
		swapModel.quote(request.withDestination(address));
	}

	private List<EthViewModel.WalletItem> swapWallets() {
		List<EthViewModel.WalletItem> wallets = new ArrayList<>();
		List<EthViewModel.WalletItem> known = viewModel.getWallets().getValue();
		if (known != null) wallets.addAll(known);
		boolean found = false;
		for (EthViewModel.WalletItem w : wallets) {
			if (w.id.equals(walletId)) found = true;
		}
		if (!found) {
			wallets.add(0, new EthViewModel.WalletItem(walletId, walletName,
					hasPassword, shownAssets()));
		}
		return wallets;
	}

	private void showSwapReview(ThorSwapService.Review r) {
		swapQuotePending = false;
		boolean awaited = swapQuoteAwaited;
		swapQuoteAwaited = false;
		if (!awaited || !walletOpen() || swapForm == null
				|| !swapForm.dialog.isShowing()
				|| (swapReview != null && swapReview.isOpen())
				|| !r.swap.fromWalletId.equals(walletId)) {
			swapModel.discard();
			return;
		}
		EthSwapScreens.Review[] self = new EthSwapScreens.Review[1];
		EthSwapScreens.Review made = EthSwapScreens.openReview(requireContext(), r,
				walletName, hasPassword, viewModel.credentialIsPin(),
				r.swap.outside() ? null : EthSwapScreens.nameOf(
						r.swap.toWalletId, r.swap.to.own == ThorAsset.BTC
								? bitcoinWallets : swapWallets()),
				swapForm.listed(),
				new EthSwapScreens.ReviewHost() {
					@Override
					public void confirm(char[] credential,
							@Nullable char[] walletPassword) {
						if (swapReview != self[0]) {
							Arrays.fill(credential, '\0');
							if (walletPassword != null) {
								Arrays.fill(walletPassword, '\0');
							}
							return;
						}
						swapReview = null;
						if (swapForm != null) swapForm.dialog.dismiss();
						if (r.swap.to.own == ThorAsset.BTC && !r.swap.outside()
								&& r.swap.toWalletId.equals(bitcoinDestinationWallet)
								&& bitcoinDestinationIndex >= 0) {
							vaultModel.noteSwapDestinationUsed(
									bitcoinDestinationWallet,
									bitcoinDestinationIndex);
							bitcoinDestinationIndex = -1;
						}
						swapConfirmed = r;
						clearNotice();
						if (swapModel.confirm(r, credential, walletPassword)) {
							showSending();
						}
					}

					@Override
					public void cancelled() {
						if (swapReview == self[0]) swapReview = null;
						swapModel.discard();
					}
				});
		self[0] = made;
		swapReview = made;
		track(made.dialog).show();
	}

	private void showSwapResult(ThorSwapService.Sent s) {
		ThorSwapService.Review confirmed = swapConfirmed;
		swapConfirmed = null;
		track(EthSwapScreens.openResult(requireContext(),
				EthSwapScreens.outcome(requireContext(), s, confirmed),
				this::requestSwapHistory).dialog).show();
		viewModel.refresh(walletId);
	}

	private void showSwapHistory(List<SwapJournal.Record> records) {
		EthSwapHistory.Screen made = EthSwapHistory.open(requireContext(),
				records, new EthSwapHistory.Host() {
					@Override
					public void refresh() {
						EthSwapHistory.Screen open = swapHistory;
						if (walletOpen() && open != null) open.checking();
						if (walletOpen()) {
							swapHistoryAsked.ask(
									swapModel.refreshStatus(walletId));
						}
					}

					@Override
					public void track(Dialog dialog) {
						EthWalletDetailFragment.this.track(dialog);
					}
				});
		swapHistory = made;
		made.dialog.setOnDismissListener(x -> {
			if (swapHistory != made) return;
			swapHistory = null;
			swapHistoryAsked.drop();
		});
		track(made.dialog).show();
	}

	private void showError(@StringRes int res) {
		if (!isAdded()) return;
		if (EthErrorText.offersNodes(res)
				|| EthErrorText.offersSwapSettings(res)) {
			failNotice(Notice.ERROR, res, null);
			return;
		}
		toast(getString(res));
	}

	private void openNodeSettings() {
		nodesRequested = true;
		viewModel.loadNodeConfig();
	}

	List<WalletBalanceCache.Asset> shownAssets() {
		List<WalletBalanceCache.Asset> shown =
				viewModel.getShownAssets().getValue();
		return shown == null
				? java.util.Collections.singletonList(WalletBalanceCache.Asset.ETH)
				: shown;
	}

	static boolean needsGas(@Nullable EthBalances b) {
		if (b == null) return false;
		if (b.getOrZero(WalletBalanceCache.Asset.ETH).signum() > 0) return false;
		for (WalletBalanceCache.Asset a : EthViewModel.allAssets()) {
			if (a != WalletBalanceCache.Asset.ETH
					&& b.getOrZero(a).signum() > 0) {
				return true;
			}
		}
		return false;
	}

	@VisibleForTesting
	void renderBalances(@Nullable EthBalances b) {
		if (!isAdded() || drawsNothing()) return;
		boolean lastKnown = lastKnown(b);
		balanceRows.removeAllViews();
		LayoutInflater inf = LayoutInflater.from(requireContext());
		boolean anyUnconfirmed = false;
		for (WalletBalanceCache.Asset a : shownAssets()) {
			View row = inf.inflate(R.layout.eth_row_asset, balanceRows, false);
			TextView amount = row.findViewById(R.id.eth_asset_amount);
			TextView state = row.findViewById(R.id.eth_asset_state);
			TextView value = row.findViewById(R.id.eth_asset_fiat);
			BigInteger v = b == null ? null : b.get(a);
			amount.setText(v == null ? getString(R.string.eth_amount_unknown,
					a.symbol) : EthText.amount(a, v));
			EthViewModel.Fiat f = fiat;
			boolean showValue = f != null && f.shown;
			boolean confirmed = b != null && v != null && b.isConfirmed(a);
			value.setVisibility(showValue ? View.VISIBLE : View.GONE);
			value.setText(showValue ? EthText.fiatLine(f.ratesFor(confirmed),
					a, v, f.currency) : "");
			if (!confirmed) anyUnconfirmed = true;
			String note = confirmed ? "" : getString(v != null && lastKnown
					? R.string.eth_wux_last_known_row
					: R.string.eth_not_confirmed);
			state.setText(note);
			state.setVisibility(confirmed ? View.GONE : View.VISIBLE);
			row.setContentDescription(amount.getText()
					+ (showValue ? ", " + value.getText() : "")
					+ (confirmed ? "" : ", " + note));
			balanceRows.addView(row);
		}
		unconfirmedShown = anyUnconfirmed;
		renderStatus(b);
		gasNote.setVisibility(needsGas(b) ? View.VISIBLE : View.GONE);
	}

	@VisibleForTesting
	void renderStatus(@Nullable EthBalances b) {
		if (!isAdded() || getView() == null || drawsNothing()) return;
		EthRefresh.Status state = refreshState;
		String text = statusText(requireContext(), b, unconfirmedShown,
				state.updating, state.failed, clock.getAsLong());
		if (!text.contentEquals(balanceStatus.getText())) {
			balanceStatus.setText(text);
		}
		statusSpinner.setVisibility(state.updating ? View.VISIBLE : View.GONE);
		statusRetry.setVisibility(state.failed ? View.VISIBLE : View.GONE);
		if (state.updating) {
			if (!refreshProgress.running()) {
				refreshProgress.start(null,
						getString(R.string.eth_ux10_refresh_running), false);
			}
		} else {
			refreshProgress.stop();
		}
	}

	static boolean lastKnown(@Nullable EthBalances b) {
		return b != null && !b.isEmpty() && b.oldestAt() > 0
				&& !b.isConfirmed(WalletBalanceCache.Asset.ETH);
	}

	@Nullable
	static EthBalances spendable(@Nullable EthBalances b) {
		return b == null ? null : b.confirmedOnly();
	}

	static EthSwapScreens.Form swapForm(Context ctx, String walletId,
			java.util.function.Supplier<List<EthViewModel.WalletItem>> wallets,
			java.util.function.Supplier<List<EthViewModel.WalletItem>> bitcoin,
			Runnable needBitcoin, List<WalletBalanceCache.Asset> shown,
			@Nullable EthBalances balances, EthSwapScreens.FormHost host) {
		return EthSwapScreens.openForm(ctx, walletId, wallets, bitcoin,
				needBitcoin, shown, spendable(balances), host);
	}

	static String availableText(Context ctx, WalletBalanceCache.Asset asset,
			@Nullable EthBalances shown) {
		EthBalances b = spendable(shown);
		BigInteger have = b == null ? null : b.get(asset);
		return have == null ? ctx.getString(R.string.eth_amount_unknown,
				asset.symbol) : ctx.getString(R.string.eth_send_available,
				EthText.amount(asset, have));
	}

	static String statusText(Context ctx, @Nullable EthBalances b,
			boolean anyUnconfirmed, boolean updating, long now) {
		return statusText(ctx, b, anyUnconfirmed, updating, false, now);
	}

	static String statusText(Context ctx, @Nullable EthBalances b,
			boolean anyUnconfirmed, boolean updating, boolean failed,
			long now) {
		if (b == null || b.isEmpty()) {
			if (updating) {
				return ctx.getString(R.string.eth_wux_not_read_updating);
			}
			return ctx.getString(failed
					? R.string.eth_ux10_status_unread_failed
					: R.string.eth_balance_unknown);
		}
		if (lastKnown(b)) {
			String seen = VaultHomeWallets.seenText(ctx.getResources(),
					b.oldestAt(), now);
			if (updating) {
				return ctx.getString(R.string.eth_wux_last_known_updating,
						seen);
			}
			return ctx.getString(failed ? R.string.eth_ux10_status_failed
					: R.string.eth_wux_last_known_idle, seen);
		}
		return ctx.getString(anyUnconfirmed ? R.string.eth_balance_unconfirmed
				: R.string.eth_balance_confirmed);
	}

	private final WalletTxOpenScreens txScreens = new WalletTxOpenScreens();

	@VisibleForTesting
	void renderHistory(@Nullable List<EthWallet.HistoryRow> rows) {
		if (!isAdded()) return;
		if (drawsNothing()) {
			refreshTxScreen();
			return;
		}
		historyContainer.removeAllViews();
		int small = 0;
		Context ctx = requireContext();
		WalletTxDates dates = viewModel.txDatesNow();
		List<WalletTxList.Item> items = new ArrayList<>();
		if (rows != null) {
			for (EthWallet.HistoryRow r : rows) {
				if (r.visibility == EthPoisonGuard.Row.HIDDEN) continue;
				if (r.visibility == EthPoisonGuard.Row.SMALL_INCOMING) {
					small++;
					continue;
				}
				items.add(historyItem(ctx, r, dates));
			}
		}
		WalletTxList.render(ctx, historyContainer, items);
		if (small > 0) {
			TextView t = new TextView(requireContext());
			t.setText(getString(R.string.eth_history_small_hidden, small));
			t.setTextAppearance(R.style.TextAppearance_Zerion_BodySmall);
			t.setMinHeight(dp(48));
			t.setGravity(Gravity.CENTER_VERTICAL);
			historyContainer.addView(t);
		}
		historyEmpty.setVisibility(items.isEmpty() && small == 0 ? View.VISIBLE
				: View.GONE);
		refreshTxScreen();
	}

	private WalletTxList.Item historyItem(Context ctx, EthWallet.HistoryRow r,
			WalletTxDates dates) {
		if (!EthTxViews.shown(r)) {
			String blocks = r.fromBlock == null || r.block == null
					? getString(EthText.stateLabel(r))
					: getString(R.string.eth_history_gap_blocks,
					r.fromBlock.toString(), r.block.toString());
			return WalletTxList.Item.notice(
					getString(R.string.eth_history_gap), blocks);
		}
		final String key = EthTxViews.key(r);
		return WalletTxList.Item.of(EthTxViews.of(ctx, r, dates),
				() -> showTxDetails(key));
	}

	@Nullable
	private EthWallet.HistoryRow shownRow(@Nullable String key) {
		List<EthWallet.HistoryRow> rows = viewModel.getHistory().getValue();
		if (rows == null || key == null || !walletOpen()) return null;
		for (EthWallet.HistoryRow r : rows) {
			if (r.visibility == EthPoisonGuard.Row.HIDDEN
					|| r.visibility == EthPoisonGuard.Row.SMALL_INCOMING
					|| !EthTxViews.shown(r)) {
				continue;
			}
			if (EthTxViews.key(r).equals(key)) return r;
		}
		return null;
	}

	private void refreshTxScreen() {
		if (!isAdded()) return;
		if (txScreens.closeUnlessLive(walletOpen())) return;
		WalletTxDetailScreen screen = txScreens.details();
		if (screen == null) return;
		EthWallet.HistoryRow r = shownRow(screen.key());
		if (r == null && walletOpen()) {
			List<EthWallet.HistoryRow> rows = viewModel.getHistory().getValue();
			r = EthTxViews.successor(screen.key(), rows);
			if (r == null && EthTxViews.gone(screen.key(), rows)) {
				screen.close();
				return;
			}
		}
		if (r == null) return;
		WalletTxView tx = EthTxViews.of(requireContext(), r,
				viewModel.txDatesNow());
		if (tx.dateBlock >= 0 && !tx.key.equals(screen.key())) {
			viewModel.requestBlockTime(walletId,
					BigInteger.valueOf(tx.dateBlock));
		}
		screen.update(tx);
	}

	private void showTxDetails(String key) {
		EthWallet.HistoryRow r = shownRow(key);
		if (r == null || !isAdded()) return;
		WalletTxView first = EthTxViews.of(requireContext(), r,
				viewModel.txDatesNow());
		if (first.dateBlock >= 0) {
			viewModel.requestBlockTime(walletId,
					BigInteger.valueOf(first.dateBlock));
		}
		WalletTxDetailScreen screen = WalletTxDetailScreen.open(
				requireContext(), EthTxViews.of(requireContext(), r,
						viewModel.txDatesNow()),
				new WalletTxDetailScreen.Host() {
					@Override
					public boolean live() {
						return isAdded() && walletOpen();
					}

					@Override
					public void act(WalletTxView.Action action,
							WalletTxView shown) {
						EthTxViews.act(action, shown, new EthTxViews.Replacer() {
							@Override
							public void speedUp(byte[] hash) {
								replace(() -> {
									viewModel.prepareSpeedUp(walletId, hash);
								});
							}

							@Override
							public void cancel(byte[] hash) {
								replace(() -> {
									viewModel.prepareCancel(walletId, hash);
								});
							}
						});
					}
				});
		txScreens.showDetails(screen);
		screen.whenClosed(() -> trackedDialogs.remove(screen.dialog));
		track(screen.dialog).show();
	}

	private void replace(Runnable ask) {
		if (!walletOpen()) {
			leave();
			return;
		}
		if (reviewBusy()) return;
		reviewPending = true;
		reviewFromForm = false;
		reviewAwaited = EthViewModel.Review.Kind.SPEED_UP;
		reviewPasted = null;
		replaceAgain = () -> replace(ask);
		noticeFor = Notice.REPLACE;
		notice.working(getString(R.string.eth_ux10_checking_network));
		ask.run();
	}

	private void askReceive() {
		viewModel.showReceive(walletId);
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
		if (t.isEmpty() || t.length() > SCAN_MAX_LENGTH) return null;
		if (t.regionMatches(true, 0, SCAN_SCHEME, 0, SCAN_SCHEME.length())) {
			t = t.substring(SCAN_SCHEME.length());
			if (t.regionMatches(true, 0, SCAN_PAY, 0, SCAN_PAY.length())) {
				t = t.substring(SCAN_PAY.length());
			}
			int query = t.indexOf('?');
			if (query >= 0) t = t.substring(0, query);
			int at = t.indexOf('@');
			if (at >= 0) {
				if (!SCAN_MAINNET.equals(t.substring(at + 1))) return null;
				t = t.substring(0, at);
			}
		}
		if (t.startsWith("0X")) t = "0x" + t.substring(2);
		if (!SCAN_ADDRESS.matcher(t).matches()) return null;
		String body = t.substring(2);
		if (body.equals(body.toUpperCase(Locale.ROOT))) {
			t = "0x" + body.toLowerCase(Locale.ROOT);
		}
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
		formPasted = null;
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
		TextInputLayout addressLayout = form.findViewById(R.id.eth_til_address);
		TextInputEditText address = form.findViewById(R.id.eth_send_address);
		TextInputLayout amountLayout = form.findViewById(R.id.eth_til_amount);
		EthSendAmount amountRow = new EthSendAmount(form,
				(to, fast) -> viewModel.max(walletId, to, fast, false),
				() -> address.getText() == null ? ""
						: address.getText().toString(),
				() -> speed.getCheckedButtonId() == R.id.eth_speed_fast);
		sendAmount = amountRow;
		amountRow.fiat(fiat);
		amountRow.balances(viewModel.getBalances().getValue());
		View tokenGas = form.findViewById(R.id.eth_send_gas_note);
		offerAssets(form, shownAssets());
		assets.check(R.id.eth_asset_eth);
		speed.check(R.id.eth_speed_normal);
		Runnable showAsset = () -> {
			WalletBalanceCache.Asset a = assetFor(assets.getCheckedButtonId());
			tokenGas.setVisibility(a == WalletBalanceCache.Asset.ETH ? View.GONE
					: View.VISIBLE);
			amountRow.asset(a);
		};
		assets.addOnButtonCheckedListener((g, id, checked) -> {
			if (checked) showAsset.run();
		});
		speed.addOnButtonCheckedListener((g, id, checked) -> {
			if (checked) amountRow.speedChanged();
		});
		showAsset.run();
		addressLayout.setEndIconOnClickListener(x -> launchScanner());
		form.findViewById(R.id.eth_send_paste).setOnClickListener(x -> {
			String clip = clipboardText();
			if (clip == null || clip.isEmpty()) {
				toast(getString(R.string.eth_clipboard_empty));
				return;
			}
			formPasted = clip;
			address.setText(clip);
		});
		MaterialButton primary = screen.find(R.id.vt_frame_primary);
		MaterialButton secondary = screen.find(R.id.vt_frame_secondary);
		primary.setText(R.string.eth_send_review);
		secondary.setText(android.R.string.cancel);
		secondary.setOnClickListener(x -> screen.dialog.dismiss());
		screen.find(R.id.vt_frame_back).setOnClickListener(
				x -> screen.dialog.dismiss());
		EthInline.Button progress = new EthInline.Button(primary);
		EthInline inline = EthInline.below(primary, dp(20));
		reviewProgress = progress;
		formInline = inline;
		Runnable edited = () -> {
			if (sendScreen == screen) dropFormReview();
		};
		android.text.TextWatcher watcher = new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence t, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence t, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(android.text.Editable t) {
				edited.run();
			}
		};
		address.addTextChangedListener(watcher);
		((EditText) form.findViewById(R.id.eth_send_amount))
				.addTextChangedListener(watcher);
		assets.addOnButtonCheckedListener((g, id, checked) -> {
			if (checked) edited.run();
		});
		speed.addOnButtonCheckedListener((g, id, checked) -> {
			if (checked) edited.run();
		});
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
			BigInteger value = amountRow.amount();
			if (value == null) {
				amountLayout.setError(getString(R.string.eth_error_amount));
				return;
			}
			if (formPasted != null && !formPasted.equals(to)) formPasted = null;
			if (reviewBusy()) return;
			reviewPending = true;
			reviewFromForm = true;
			reviewAwaited = EthViewModel.Review.Kind.SEND;
			reviewPasted = formPasted;
			reviewFiat = amountRow.fiatLine();
			inline.hide();
			progress.start(getString(R.string.eth_ux10_checking_network), null,
					true);
			viewModel.prepare(walletId, new EthWallet.SendRequest(a, to, value,
					false, false, null,
					speed.getCheckedButtonId() == R.id.eth_speed_fast),
					RATIO_CURRENCY);
		});
		screen.dialog.setOnDismissListener(d -> {
			if (sendScreen == screen) {
				dropFormReview();
				sendScreen = null;
				formInline = null;
				reviewProgress = null;
				sendAmount = null;
				formPasted = null;
				reviewPasted = null;
				reviewFiat = null;
			}
		});
		track(screen.dialog).show();
	}

	static void offerAssets(View form, List<WalletBalanceCache.Asset> shown) {
		form.findViewById(R.id.eth_asset_dai).setVisibility(
				shown.contains(WalletBalanceCache.Asset.DAI) ? View.VISIBLE
						: View.GONE);
		form.findViewById(R.id.eth_asset_usdt).setVisibility(
				shown.contains(WalletBalanceCache.Asset.USDT) ? View.VISIBLE
						: View.GONE);
		TextView usdc = form.findViewById(R.id.eth_asset_usdc);
		usdc.setText(WalletBalanceCache.Asset.USDC.symbol);
		usdc.setVisibility(shown.contains(WalletBalanceCache.Asset.USDC)
				? View.VISIBLE : View.GONE);
	}

	static WalletBalanceCache.Asset assetFor(int buttonId) {
		if (buttonId == R.id.eth_asset_dai) return WalletBalanceCache.Asset.DAI;
		if (buttonId == R.id.eth_asset_usdt) return WalletBalanceCache.Asset.USDT;
		if (buttonId == R.id.eth_asset_usdc) return WalletBalanceCache.Asset.USDC;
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
		if (reviewBusy()) return;
		reviewPending = true;
		reviewFromForm = true;
		reviewAwaited = EthViewModel.Review.Kind.SEND;
		EthInline inline = formInline;
		if (inline != null) inline.hide();
		EthInline.Button progress = reviewProgress;
		if (progress != null) {
			progress.start(getString(R.string.eth_ux10_checking_network), null,
					true);
		}
		viewModel.prepare(walletId, confirmed(c.request, c.reason, retyped),
				RATIO_CURRENCY);
	}

	static boolean fromSendForm(EthSendPlan plan) {
		return plan.purpose() != EthSendPlan.Purpose.SPEED_UP
				&& plan.purpose() != EthSendPlan.Purpose.CANCEL;
	}

	private void showReview(EthSendPlan plan) {
		reviewPending = false;
		if (review != null && review.isOpen()) {
			toast(getString(R.string.eth_review_busy));
			return;
		}
		if (!walletOpen()) {
			leave();
			return;
		}
		boolean fromForm = fromSendForm(plan);
		if (fromForm && (sendScreen == null || !sendScreen.dialog.isShowing())) {
			return;
		}
		String pastedNow = fromForm ? reviewPasted : null;
		String fiatNow = fromForm ? reviewFiat : null;
		reviewPasted = null;
		reviewFiat = null;
		sentFiat = fiatNow;
		sentFiatPlan = fiatNow == null ? null : plan;
		EthSendReviewDialog[] self = new EthSendReviewDialog[1];
		EthSendReviewDialog made = EthSendReviewDialog.open(requireContext(),
				plan, walletName, hasPassword, viewModel.credentialIsPin(),
				pastedNow, fiatNow,
				this::clipboardText, new EthSendReviewDialog.Host() {
					@Override
					public void authorize(char[] credential,
							@Nullable char[] walletPassword) {
						if (review != self[0]) {
							Arrays.fill(credential, '\0');
							if (walletPassword != null) {
								Arrays.fill(walletPassword, '\0');
							}
							return;
						}
						review = null;
						if (sendScreen != null) sendScreen.dialog.dismiss();
						secretAsk.both(walletPassword == null ? null
								: walletName);
						clearNotice();
						if (viewModel.authorizeAndSend(plan, credential,
								walletPassword)) {
							showSending();
						}
					}

					@Override
					public void cancelled() {
						if (review == self[0]) review = null;
					}
				});
		self[0] = made;
		review = made;
		track(made.dialog).show();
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

	static WalletTxSentScreen.Kind resultKind(EthWallet.SendResult r) {
		if (r.states.contains(EthJournal.State.POSSIBLY_SENT)) {
			return WalletTxSentScreen.Kind.MAYBE_SENT;
		}
		if (!r.anySent()) return WalletTxSentScreen.Kind.NOT_SENT;
		if (r.states.contains(EthJournal.State.NOT_SENT)) {
			return WalletTxSentScreen.Kind.PARTLY_SENT;
		}
		return WalletTxSentScreen.Kind.SENT;
	}

	static WalletTxSentScreen.Model resultModel(Context ctx,
			EthViewModel.Sent s, long now) {
		return resultModel(ctx, s, now, null);
	}

	static WalletTxSentScreen.Model resultModel(Context ctx,
			EthViewModel.Sent s, long now, @Nullable String about) {
		WalletTxSentScreen.Kind kind = resultKind(s.result);
		WalletTxSentScreen.Model m = new WalletTxSentScreen.Model(
				WalletCoin.ETH, kind, ctx.getString(resultTitle(s.result)),
				ctx.getString(resultBody(s.result)));
		List<String> ids = new ArrayList<>();
		for (byte[] h : s.result.txHashes()) ids.add(EthText.hash(h));
		boolean sent = kind != WalletTxSentScreen.Kind.NOT_SENT;
		if (!sent && ids.isEmpty()) return m;
		EthSendPlan plan = s.plan;
		EthSendPlan.Step step = plan.steps().get(0);
		boolean cancel = plan.purpose() == EthSendPlan.Purpose.CANCEL;
		WalletBalanceCache.Asset asset = step.token == null || cancel
				? WalletBalanceCache.Asset.ETH : step.token.asset;
		String amount = EthText.amount(asset,
				cancel ? BigInteger.ZERO : step.amount);
		String cap = EthText.amount(WalletBalanceCache.Asset.ETH,
				plan.feeCap());
		m.details(WalletTxView.dateTime(now), amount, sent
						? ctx.getString(R.string.wtx_fee_up_to, cap)
						: ctx.getString(R.string.wtx_fee_none), ids,
				ctx.getString(R.string.wtx_txid_not_known_yet));
		if (cancel) return m;
		m.about = about;
		m.to = new WalletTxView.Address(EthText.grouped(step.counterparty),
				step.counterparty.toChecksumString());
		if (!sent) return m;
		m.total = step.token == null
				? ctx.getString(R.string.wtx_fee_up_to, EthText.amount(
				WalletBalanceCache.Asset.ETH,
				step.amount.add(plan.feeCap())))
				: ctx.getString(R.string.wtx_total_two_up_to, amount, cap);
		return m;
	}

	private void showResult(EthViewModel.Sent s) {
		if (!isAdded()) return;
		String about = sentFiatPlan == s.plan ? sentFiat : null;
		sentFiat = null;
		sentFiatPlan = null;
		WalletTxSentScreen screen = WalletTxSentScreen.open(requireContext(),
				resultModel(requireContext(), s, System.currentTimeMillis(),
						about),
				new WalletTxSentScreen.Host() {
					@Override
					public boolean live() {
						return isAdded() && walletOpen();
					}

					@Override
					public void done() {
					}

					@Override
					public void secondary() {
					}
				});
		txScreens.showSent(screen, () -> {
		});
		track(screen.dialog).show();
	}

	private void showSettings() {
		track(new ActionSheet(requireContext())
				.title(walletName)
				.action(R.drawable.ic_visibility_off, R.string.eth_tokens_manage,
						() -> viewModel.loadTokens(walletId))
				.action(R.drawable.ic_settings, R.string.eth_nodes_title,
						this::openNodeSettings)
				.action(R.drawable.ic_settings, R.string.eth_swap_settings,
						this::requestSwapSettings)
				.action(R.drawable.hm_ic_clock, R.string.eth_sw9_history,
						this::requestSwapHistory)
				.action(R.drawable.ic_key, R.string.eth_show_phrase,
						this::askPhrase)
				.action(R.drawable.ic_key, R.string.key13_row_key,
						this::askPrivateKey)
				.action(R.drawable.ic_edit, R.string.eth_rename,
						this::askRename)
				.action(R.drawable.ic_lock, R.string.eth_change_password,
						this::askChangePassword)
				.danger(R.drawable.ic_delete, R.string.wallet_delete,
						() -> viewModel.prepareDelete(walletId))
				.create()).show();
	}

	@VisibleForTesting
	AlertDialog showTokens(EthViewModel.TokenList list) {
		Context ctx = requireContext();
		LinearLayout box = column();
		TextView intro = new TextView(ctx);
		intro.setText(R.string.eth_tokens_intro);
		intro.setTextAppearance(R.style.TextAppearance_Zerion_Body);
		box.addView(intro);
		TextView eth = new TextView(ctx);
		eth.setText(getString(R.string.eth_tokens_eth_always,
				WalletBalanceCache.Asset.ETH.symbol));
		eth.setTextAppearance(R.style.TextAppearance_Zerion_Body);
		eth.setMinHeight(dp(48));
		eth.setGravity(Gravity.CENTER_VERTICAL);
		box.addView(eth);
		ScrollView scroll = new ScrollView(ctx);
		scroll.addView(box);
		AlertDialog dlg = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_tokens_manage)
				.setView(scroll)
				.setPositiveButton(android.R.string.ok, null)
				.create();
		Map<WalletBalanceCache.Asset, Consumer<Boolean>> switches =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		tokenSwitches.clear();
		dlg.setOnDismissListener(d -> {
			for (WalletBalanceCache.Asset a : switches.keySet()) {
				if (tokenSwitches.get(a) == switches.get(a)) {
					tokenSwitches.remove(a);
				}
			}
		});
		for (EthViewModel.TokenRow row : list.rows) {
			MaterialSwitch toggle = new MaterialSwitch(ctx);
			toggle.setText(row.asset.symbol);
			toggle.setMinHeight(dp(48));
			toggle.setChecked(row.shown);
			boolean[] shownHere = {false};
			boolean[] quiet = {false};
			Consumer<Boolean> restore = restorer(toggle, quiet, shownHere);
			switches.put(row.asset, restore);
			tokenSwitches.put(row.asset, restore);
			toggle.setOnCheckedChangeListener((b, on) -> {
				if (quiet[0]) return;
				if (!walletOpen()) {
					dlg.dismiss();
					leave();
					return;
				}
				if (on) {
					shownHere[0] = true;
					viewModel.setTokenShown(walletId, row.asset, true);
					return;
				}
				if (!row.askBeforeHiding && !shownHere[0]) {
					viewModel.setTokenShown(walletId, row.asset, false);
					return;
				}
				boolean[] decided = {false};
				AlertDialog ask = new SecureAlertDialogBuilder(ctx)
						.setTitle(getString(R.string.eth_tokens_hide_title,
								row.asset.symbol))
						.setMessage(getString(R.string.eth_tokens_hide_note,
								row.asset.symbol))
						.setPositiveButton(R.string.eth_tokens_hide, (d, w) -> {
							decided[0] = true;
							if (!walletOpen()) {
								leave();
								return;
							}
							viewModel.setTokenShown(walletId, row.asset, false);
						})
						.setNegativeButton(android.R.string.cancel, null)
						.create();
				ask.setOnDismissListener(d -> {
					if (decided[0]) return;
					quiet[0] = true;
					toggle.setChecked(true);
					quiet[0] = false;
				});
				track(ask).show();
			});
			box.addView(toggle);
		}
		track(dlg).show();
		return dlg;
	}

	static Consumer<Boolean> restorer(CompoundButton toggle, boolean[] quiet,
			boolean[] shownHere) {
		return stored -> {
			quiet[0] = true;
			toggle.setChecked(stored);
			quiet[0] = false;
			if (!stored) shownHere[0] = false;
		};
	}

	@VisibleForTesting
	void restoreToken(EthViewModel.TokenRestore r) {
		Consumer<Boolean> restore = tokenSwitches.get(r.asset);
		if (restore != null) restore.accept(r.shown);
	}

	static String deleteBody(Context ctx, EthViewModel.DeleteCheck check) {
		StringBuilder sb = new StringBuilder(ctx.getString(R.string.eth_delete_body));
		if (check.holdsFunds) {
			sb.append("\n\n").append(ctx.getString(R.string.eth_delete_funds));
		}
		if (check.hiddenUnknown) {
			sb.append("\n\n").append(ctx.getString(R.string.eth_delete_hidden_unknown));
		}
		if (check.pending) {
			sb.append("\n\n").append(ctx.getString(R.string.eth_delete_pending));
		}
		return sb.toString();
	}

	private void askPhrase() {
		if (hasPassword) {
			track(VaultSecureScreen.guardedPrompt(
					EthPasswordPrompt.forWallet(requireContext(), walletName,
					R.string.eth_show_phrase, R.string.eth_show_phrase_body,
					android.R.string.ok,
					pw -> {
						secretAsk.wallet(walletName);
						viewModel.revealPhrase(walletId, true, pw);
					}))).show();
		} else {
			track(VaultSecureScreen.guardedPrompt(EthPasswordPrompt.forSection(
					requireContext(),
					viewModel.credentialIsPin(), R.string.eth_show_phrase,
					R.string.eth_show_phrase_body, android.R.string.ok,
					c -> {
						secretAsk.section();
						viewModel.revealPhrase(walletId, false, c);
					}))).show();
		}
	}

	private void askPrivateKey() {
		if (hasPassword) {
			track(VaultSecureScreen.guardedPrompt(
					EthPasswordPrompt.forWallet(requireContext(), walletName,
					R.string.key13_title_key, R.string.key13_prompt_body,
					R.string.key13_row_key,
					pw -> {
						secretAsk.wallet(walletName);
						viewModel.revealPrivateKey(walletId, true, pw);
					}))).show();
		} else {
			track(VaultSecureScreen.guardedPrompt(EthPasswordPrompt.forSection(
					requireContext(),
					viewModel.credentialIsPin(), R.string.key13_title_key,
					R.string.key13_prompt_body, R.string.key13_row_key,
					c -> {
						secretAsk.section();
						viewModel.revealPrivateKey(walletId, false, c);
					}))).show();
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
		boolean pin = !hasPassword && viewModel.credentialIsPin();
		EditText old = field(box, new TextInputLayout(ctx), hasPassword
				? WalletSecretText.walletCurrent(ctx, walletName)
				: WalletSecretText.sectionCurrent(ctx, WalletCoin.ETH,
						WalletSecretText.kind(pin)), true);
		if (pin) {
			old.setInputType(InputType.TYPE_CLASS_NUMBER
					| InputType.TYPE_NUMBER_VARIATION_PASSWORD);
		}
		EditText next = field(box, new TextInputLayout(ctx),
				R.string.eth_password_new, true);
		EditText again = field(box, new TextInputLayout(ctx),
				R.string.uw_confirm_hint, true);
		AlertDialog dlg = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_change_password)
				.setView(box)
				.setPositiveButton(android.R.string.ok, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(x -> {
					char[] o = EthSendReviewDialog.chars(old);
					char[] n1 = EthSendReviewDialog.chars(next);
					char[] n2 = EthSendReviewDialog.chars(again);
					boolean ok = o.length > 0 && n1.length > 0
							&& Arrays.equals(n1, n2);
					Arrays.fill(n2, '\0');
					if (!ok) {
						Arrays.fill(o, '\0');
						Arrays.fill(n1, '\0');
						toast(getString(R.string.eth_create_invalid));
						return;
					}
					if (com.professor.zerion.android.vault.wallet.WalletStore
							.passwordTooShort(n1)) {
						Arrays.fill(o, '\0');
						Arrays.fill(n1, '\0');
						toast(getString(R.string.uw_too_short_password));
						return;
					}
					dlg.dismiss();
					if (hasPassword) {
						secretAsk.wallet(walletName);
					} else {
						secretAsk.section();
					}
					viewModel.changePassword(walletId, o, n1);
				}));
		dlg.setOnDismissListener(d -> {
			clear(old);
			clear(next);
			clear(again);
		});
		track(dlg).show();
	}

	@VisibleForTesting
	AlertDialog askDelete(EthViewModel.DeleteCheck check) {
		Context ctx = requireContext();
		boolean pending = check.pending;
		LinearLayout box = column();
		TextView body = new TextView(ctx);
		body.setText(deleteBody(ctx, check));
		body.setTextAppearance(R.style.TextAppearance_Zerion_Body);
		box.addView(body);
		MaterialCheckBox ack = new MaterialCheckBox(ctx);
		ack.setText(R.string.eth_delete_pending_ack);
		ack.setMinHeight(dp(48));
		ack.setVisibility(pending ? View.VISIBLE : View.GONE);
		box.addView(ack);
		TextInputLayout credLayout = new TextInputLayout(ctx);
		TextInputLayout pwLayout = new TextInputLayout(ctx);
		WalletSecretText.Kind kind = WalletSecretText.kind(
				viewModel.credentialIsPin());
		EditText cred = field(box, credLayout,
				WalletSecretText.section(ctx, WalletCoin.ETH, kind), true);
		cred.setInputType(EthPasswordPrompt.inputType(
				viewModel.credentialIsPin()));
		EditText pw = hasPassword ? field(box, pwLayout,
				WalletSecretText.wallet(ctx, walletName), true) : null;
		ScrollView scroll = new ScrollView(ctx);
		scroll.addView(box);
		AlertDialog dlg = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_delete_title)
				.setView(scroll)
				.setPositiveButton(R.string.wallet_delete, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		dlg.setOnShowListener(d -> VaultSecureScreen.guarded(
				dlg.getButton(AlertDialog.BUTTON_POSITIVE))
				.setOnClickListener(x -> {
					if (pending && !ack.isChecked()) {
						toast(getString(R.string.eth_delete_pending_needed));
						return;
					}
					char[] c = EthSendReviewDialog.chars(cred);
					char[] p = pw == null ? null : EthSendReviewDialog.chars(pw);
					credLayout.setError(null);
					pwLayout.setError(null);
					if (c.length == 0 || (p != null && p.length == 0)) {
						if (c.length == 0) {
							credLayout.setError(WalletSecretText.sectionEmpty(
									ctx, WalletCoin.ETH, kind));
						} else {
							pwLayout.setError(WalletSecretText.walletEmpty(
									ctx, walletName));
						}
						Arrays.fill(c, '\0');
						if (p != null) Arrays.fill(p, '\0');
						return;
					}
					dlg.dismiss();
					secretAsk.both(p == null ? null : walletName);
					viewModel.delete(walletId, c, p, pending && ack.isChecked());
				}));
		dlg.setOnDismissListener(d -> {
			clear(cred);
			if (pw != null) clear(pw);
		});
		track(dlg).show();
		return dlg;
	}

	@Nullable
	private String clipboardText() {
		if (!isAdded()) return null;
		String text = com.professor.zerion.android.util.SecureClipboard
				.pastePlainText(requireContext());
		return text == null ? null : text.trim();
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
		return field(parent, til, getString(hint), password);
	}

	private TextInputEditText field(LinearLayout parent, TextInputLayout til,
			CharSequence hint, boolean password) {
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
