package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.contact.add.remote.QrCodeUtils;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;
import com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyAnalyzer;
import com.professor.zerion.android.util.ActionSheet;
import com.professor.zerion.android.util.BrowserGuard;
import com.professor.zerion.android.util.SecureClipboard;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import javax.annotation.Nullable;
import javax.inject.Inject;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class VaultWalletFragment extends BaseFragment {

	private static final long POLL_INTERVAL_MS = 20_000L;

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private VaultViewModel viewModel;
	private ScrollView listScroll;
	private ScrollView detailScroll;
	private View settingsGear;
	private LinearLayout walletsContainer;
	private TextView walletEmpty;
	private TextView headerTitle;
	private TextView balanceValue;
	private TextView balanceFiat;
	private TextView syncStatus;
	private TextView heldNote;
	private boolean busyNow;
	@Nullable
	private com.professor.zerion.android.vault.wallet.btc.BtcPrice.Rates rates;
	private String fiatCurrency =
			com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings
					.DEFAULT_CURRENCY;
	private boolean fiatShown = true;
	private boolean priceStale;
	@Nullable
	private BtcSendAmount sendAmount;
	private boolean spEnabled;
	private String displayUnit = "BTC";
	@Nullable
	private java.util.List<String> nodeList;
	@Nullable
	private String selectedNode;
	private final java.util.Map<String, TextView> nodeDots =
			new java.util.HashMap<>();
	private final java.util.Map<String, Boolean> nodeHealth =
			new java.util.HashMap<>();
	@Nullable
	private String spAddress;
	@Nullable
	private long[] spInfo;
	@Nullable
	private List<com.professor.zerion.android.vault.wallet.btc.privacy
			.PrivacyMeta> coins;
	private boolean showCoinsWhenLoaded;
	private boolean extremeMode;
	@Nullable
	private java.util.Set<String> manualCoins;
	private LinearLayout historyContainer;
	private TextView historyEmpty;
	private View progress;
	private FloatingActionButton fabAdd;
	@Nullable
	private OnBackPressedCallback backCallback;

	@Nullable
	private String openWalletId;
	@Nullable
	private String receiveAddress;
	private boolean reopenReceive;
	private boolean walletOnline = true;
	private boolean showNodesWhenLoaded;
	private double feeRate = 4.0;
	@Nullable
	private double[] feeOptions;
	private int feeChoice = 1;
	private boolean feeRequested;
	@Nullable
	private String lastToastError;
	@Nullable
	private String lastToastTxid;
	@Nullable
	private String pendingScanAddress;
	@Nullable
	private String pendingScanAmount;
	@Nullable
	private String pendingPayjoinUri;
	@Nullable
	private String lastPjUri;
	@Nullable
	private String lastPjTo;
	private long lastPjSat;
	private double lastPjRate;
	private boolean lastPjSweep;
	@Nullable
	private androidx.appcompat.app.AlertDialog payjoinProgressDialog;
	private androidx.appcompat.app.AlertDialog preparingDialog;
	private androidx.appcompat.app.AlertDialog unlockingDialog;
	private WalletRecord pendingOpen;
	@Nullable
	private WalletPasswordScreen unlockScreen;
	@Nullable
	private WalletSectionGate gate;
	private boolean moneroRestore;
	private static final int STAGE_NONE = 0;
	private static final int STAGE_FORM = 1;
	private static final int STAGE_PREPARING = 2;
	private static final int STAGE_REVIEW = 3;
	private static final int STAGE_AUTHORIZING = 4;
	private static final int STAGE_RESULT = 5;
	private int sendStage = STAGE_NONE;
	@Nullable
	private android.app.Dialog sendDialog;
	@Nullable
	private android.app.Dialog receiveScreen;
	@Nullable
	private SendRequest lastRequest;
	@Nullable
	private VaultViewModel.SendReview lastReview;
	@Nullable
	private String reviewAbout;
	@Nullable
	private VaultViewModel.SendReview reviewAboutFor;
	private boolean reviewRetry;

	static final class SendRequest {
		final String to;
		final String amountText;
		final int unit;
		final long sat;
		final boolean sweep;
		final int feeChoice;
		final double rate;
		@Nullable
		final java.util.Set<String> manual;
		boolean allowMerge;

		SendRequest(String to, String amountText, int unit, long sat,
				boolean sweep, int feeChoice, double rate,
				@Nullable java.util.Set<String> manual) {
			this.to = to;
			this.amountText = amountText;
			this.unit = unit;
			this.sat = sat;
			this.sweep = sweep;
			this.feeChoice = feeChoice;
			this.rate = rate;
			this.manual = manual;
		}
	}

	private TextView networkLine;
	private TextView busyText;

	static int networkLineFor(@Nullable String routing) {
		if (VaultViewModel.ROUTING_DIRECT.equals(routing)) {
			return R.string.vt_network_btc_direct;
		}
		if (VaultViewModel.ROUTING_LOCAL.equals(routing)) {
			return R.string.vt_network_btc_local;
		}
		return R.string.vt_network_btc_tor;
	}

	private void showNetwork(@Nullable String routing) {
		if (networkLine == null) return;
		int line = networkLineFor(routing);
		networkLine.setText(line);
		busyText.setText(line == R.string.vt_network_btc_tor
				? R.string.wallet_connecting_tor
				: R.string.vt_wallet_connecting);
	}
	private final java.util.List<android.content.DialogInterface> liveDialogs =
			new java.util.ArrayList<>();
	@Nullable
	private EthSwapScreens.Form swapForm;
	@Nullable
	private com.professor.zerion.android.vault.wallet.swap.SwapChain
			swapScanChain;
	@Nullable
	private androidx.activity.result.ActivityResultLauncher<
			android.content.Intent> swapScanLauncher;
	private List<VaultViewModel.SwapTarget> swapTargets =
			java.util.Collections.emptyList();
	@Nullable
	private EthSwapHistory.Screen swapHistory;
	private final EthSwapHistory.Asked swapHistoryAsked =
			new EthSwapHistory.Asked();
	@Nullable
	private VaultViewModel.BtcSwapReview swapConfirmed;
	private EthSwapViewModel swapModel;
	@Nullable
	private EthSwapScreens.Review swapReview;
	private boolean swapRequested;
	private boolean swapQuotePending;
	private boolean swapSending;

	private <T extends android.content.DialogInterface> T track(T dialog) {
		liveDialogs.add(dialog);
		return dialog;
	}

	private void dismissTrackedDialogs() {
		for (android.content.DialogInterface d : liveDialogs) {
			try {
				d.dismiss();
			} catch (Throwable ignored) {
			}
		}
		liveDialogs.clear();
	}
	@Nullable
	private androidx.activity.result.ActivityResultLauncher<android.content.Intent>
			scanLauncher;
	private final Handler pollHandler = new Handler(Looper.getMainLooper());
	@Nullable
	private Runnable pollRunnable;

	public static VaultWalletFragment newInstance() {
		return new VaultWalletFragment();
	}

	private static final String ARG_START = "vt_start";
	private static final String STATE_SEED_ASKED = "vt_seed_asked";
	private long seedAsked;
	private long keyAsked;
	@Nullable
	private String keyAskedWallet;
	@Nullable
	private WalletKeyScreen keyScreen;
	private static final int START_CREATE = 1;
	private static final int START_RESTORE = 2;

	public static VaultWalletFragment adding(boolean restore) {
		VaultWalletFragment f = new VaultWalletFragment();
		Bundle args = new Bundle();
		args.putInt(ARG_START, restore ? START_RESTORE : START_CREATE);
		f.setArguments(args);
		return f;
	}

	@Override
	public void onViewCreated(View view, @Nullable Bundle state) {
		super.onViewCreated(view, state);
		Bundle args = getArguments();
		int start = args == null ? 0 : args.getInt(ARG_START, 0);
		if (start != 0) {
			args.remove(ARG_START);
			if (start == START_RESTORE) showImportDialog();
			else showCreateDialog();
		}
	}

	@Override
	public String getUniqueTag() {
		return "VaultWalletFragment";
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		if (savedInstanceState != null) {
			seedAsked = savedInstanceState.getLong(STATE_SEED_ASKED, 0);
		}
		scanLauncher = registerForActivityResult(
				new androidx.activity.result.contract.ActivityResultContracts
						.StartActivityForResult(),
				result -> {
					if (result.getResultCode() == android.app.Activity.RESULT_OK
							&& result.getData() != null) {
						String scanned = result.getData().getStringExtra(
								com.professor.zerion.android.settings
										.TransferQrScannerActivity
										.EXTRA_SCANNED_LINK);
						if (scanned != null) {
							handleScanned(scanned);
						}
					}
				});
		swapScanLauncher = registerForActivityResult(
				new androidx.activity.result.contract.ActivityResultContracts
						.StartActivityForResult(),
				result -> {
					com.professor.zerion.android.vault.wallet.swap.SwapChain
							chain = swapScanChain;
					swapScanChain = null;
					String scanned = result.getData() == null ? null
							: result.getData().getStringExtra(
							com.professor.zerion.android.settings
									.TransferQrScannerActivity
									.EXTRA_SCANNED_LINK);
					EthSwapScreens.Form form = swapForm;
					if (chain == null || scanned == null || form == null
							|| !EthSwapScreens.takesScan(chain,
							result.getResultCode(), scanned, form,
							viewModel.walletSessionValid())) {
						return;
					}
					form.scanned(chain, scanned);
				});
	}

	private void launchSwapScanner(
			com.professor.zerion.android.vault.wallet.swap.SwapChain chain) {
		if (swapScanLauncher == null || !viewModel.walletSessionValid()) {
			return;
		}
		swapScanChain = chain;
		if (getActivity() instanceof VaultActivity) {
			((VaultActivity) getActivity()).setExpectingChildResult();
		}
		android.content.Intent i = new android.content.Intent(requireContext(),
				com.professor.zerion.android.settings.TransferQrScannerActivity
						.class);
		i.putExtra(com.professor.zerion.android.settings
				.TransferQrScannerActivity.EXTRA_ACCEPT_ANY, true);
		swapScanLauncher.launch(i);
	}

	private void handleScanned(String raw) {
		com.professor.zerion.android.vault.wallet.btc.Bip21Request request =
				com.professor.zerion.android.vault.wallet.btc.Bip21Request
						.parse(raw);
		if (request == null) {
			toast(getString(R.string.wallet_scan_unsupported));
			return;
		}
		pendingScanAddress = request.address;
		pendingScanAmount = request.amount;
		pendingPayjoinUri = com.professor.zerion.android.vault.wallet.btc.payjoin
				.PayjoinAvailability.canOffer(raw) ? raw : null;
		showSendDialog();
	}

	private void launchScanner() {
		if (scanLauncher == null) {
			return;
		}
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

	@Nullable
	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		View v = inflater.inflate(R.layout.fragment_vault_wallet, container,
				false);
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(VaultViewModel.class);
		swapModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(EthSwapViewModel.class);

		listScroll = v.findViewById(R.id.list_scroll);
		detailScroll = v.findViewById(R.id.detail_scroll);
		walletsContainer = v.findViewById(R.id.wallets_container);
		walletEmpty = v.findViewById(R.id.wallet_empty);
		headerTitle = v.findViewById(R.id.wallet_header_title);
		balanceValue = v.findViewById(R.id.balance_value);
		balanceFiat = v.findViewById(R.id.balance_fiat);
		balanceValue.setOnClickListener(x -> cycleDisplayUnit());
		balanceFiat.setOnClickListener(x -> cycleDisplayUnit());
		historyContainer = v.findViewById(R.id.history_container);
		historyEmpty = v.findViewById(R.id.history_empty);
		progress = v.findViewById(R.id.wallet_status_row);
		syncStatus = v.findViewById(R.id.wallet_sync_status);
		syncStatus.setText(getString(R.string.wallet_sync_synced));
		heldNote = v.findViewById(R.id.wallet_held_note);
		fabAdd = v.findViewById(R.id.fab_add);

		fabAdd.setOnClickListener(x -> showAddDialog());
		v.findViewById(R.id.wallet_back).setOnClickListener(x -> onBack());
		v.findViewById(R.id.btn_receive).setOnClickListener(x -> showReceiveDialog());
		v.findViewById(R.id.btn_send).setOnClickListener(x -> showSendDialog());
		v.findViewById(R.id.btn_refresh).setOnClickListener(
				x -> viewModel.refreshBtcWallet());
		v.findViewById(R.id.btn_scan).setOnClickListener(x -> launchScanner());
		v.findViewById(R.id.btn_swap).setOnClickListener(x -> requestSwap());
		settingsGear = v.findViewById(R.id.wallet_settings);
		settingsGear.setOnClickListener(x -> showWalletSettings());
		settingsGear.setContentDescription(
				getString(R.string.wallet_settings_title));
		networkLine = v.findViewById(R.id.vt_wallet_network);
		busyText = v.findViewById(R.id.vt_wallet_busy_text);
		v.findViewById(R.id.vt_wallet_backup_card).setOnClickListener(
				x -> showBackup());

		backCallback = new OnBackPressedCallback(true) {
			@Override
			public void handleOnBackPressed() {
				onBack();
			}
		};
		requireActivity().getOnBackPressedDispatcher()
				.addCallback(getViewLifecycleOwner(), backCallback);

		gate = new WalletSectionGate(this, viewModel, coin -> {
			if (coin == WalletCoin.XMR) {
				showNextFragment(XmrWalletFragment.adding(moneroRestore));
			}
		}).onRelock(this::leaveSection);
		gate.observe(getViewLifecycleOwner());
		observe();
		viewModel.loadWallets();
		return v;
	}

	private void observe() {
		viewModel.getWallets().observe(getViewLifecycleOwner(),
				this::renderWallets);
		viewModel.getWalletBusy().observe(getViewLifecycleOwner(), busy -> {
			busyNow = Boolean.TRUE.equals(busy);
			progress.setVisibility(busyNow ? View.VISIBLE : View.GONE);
			updateSyncStatus();
		});
		viewModel.getWalletError().observe(getViewLifecycleOwner(), ev -> {
			String err = ev == null ? null : ev.getIfNotHandled();
			if (err == null || err.isEmpty()) {
				return;
			}
			swapRequested = false;
			swapQuotePending = false;
			if (pendingOpen != null) {
				WalletRecord asked = pendingOpen;
				pendingOpen = null;
				dismissUnlocking();
				WalletPasswordScreen screen = unlockScreen;
				if (screen != null && screen.isShowing()) {
					screen.error(err.equals(getString(
							R.string.wallet_wrong_password))
							? WalletSecretText.walletWrong(requireContext(),
									asked.name) : err);
					return;
				}
			}
			if (sendStage == STAGE_AUTHORIZING) {
				return;
			}
			if (sendStage == STAGE_PREPARING) {
				returnToForm();
			}
			if (gate != null && gate.isShowing()) {
				return;
			}
			toast(err);
			if (!viewModel.walletSessionValid()) {
				leaveSection();
			}
		});
		viewModel.getBtcSendOutcome().observe(getViewLifecycleOwner(), ev -> {
			VaultViewModel.BtcSendOutcome o = ev == null ? null
					: ev.getIfNotHandled();
			if (o != null) {
				onSendOutcome(o);
			}
		});
		observeSwaps();
		viewModel.getBtcBalanceSat().observe(getViewLifecycleOwner(), sat -> {
			renderBalance();
			EthSwapScreens.Form swapping = swapForm;
			if (swapping != null) {
				swapping.balances(EthSwapScreens.heldSat(
						viewModel.swapAvailableSat()));
			}
			if (sat != null && !feeRequested) {
				feeRequested = true;
				viewModel.loadCachedPrice();
				viewModel.loadFeeOptions();
				viewModel.loadPrice();
			}
		});
		viewModel.getPriceStale().observe(getViewLifecycleOwner(), s -> {
			priceStale = s != null && s;
		});
		viewModel.getBtcHeldSat().observe(getViewLifecycleOwner(), held ->
				heldNote.setVisibility(held != null && held > 0
						? View.VISIBLE : View.GONE));
		viewModel.getShowFiat().observe(getViewLifecycleOwner(), show -> {
			if (show != null) {
				applyFiatShown(show);
			}
		});
		viewModel.getBtcRates().observe(getViewLifecycleOwner(), r -> {
			if (r != null && fiatShown) {
				rates = r;
				renderBalance();
				if (sendAmount != null) sendAmount.refresh();
				refreshSwapPrices();
			}
		});
		viewModel.getWalletCurrency().observe(getViewLifecycleOwner(), cur -> {
			if (cur != null) {
				fiatCurrency = cur;
				renderBalance();
				refreshSwapPrices();
			}
		});
		viewModel.loadShowFiat();
		viewModel.loadWalletCurrency();
		viewModel.loadCachedPrice();
		viewModel.getWalletNodeList().observe(getViewLifecycleOwner(),
				list -> {
					nodeList = list;
					if (showNodesWhenLoaded && list != null && !list.isEmpty()) {
						showNodesWhenLoaded = false;
						showNodesDialog();
					}
				});
		viewModel.getWalletSelectedNode().observe(getViewLifecycleOwner(),
				sel -> selectedNode = sel);
		viewModel.getWalletNodeHealth().observe(getViewLifecycleOwner(), h -> {
			if (h == null) {
				return;
			}
			int bar = h.lastIndexOf('|');
			if (bar < 0) {
				return;
			}
			String node = h.substring(0, bar);
			nodeHealth.put(node, "ok".equals(h.substring(bar + 1)));
			TextView dot = nodeDots.get(node);
			if (dot != null) {
				dot.setTextColor(colorForHealth(node));
			}
		});
		viewModel.getWalletPinPrompt().observe(getViewLifecycleOwner(), p -> {
			if (p == null) {
				return;
			}
			int bar = p.lastIndexOf('|');
			if (bar < 0) {
				return;
			}
			String node = p.substring(0, bar);
			String fp = p.substring(bar + 1);
			if ("none".equals(fp)) {
				toast(getString(R.string.wallet_pin_not_tls));
			} else if ("error".equals(fp)) {
				toast(getString(R.string.wallet_pin_read_failed));
			} else if ("intercept".equals(fp)) {
				track(new SecureAlertDialogBuilder(requireContext())
						.setTitle(R.string.wallet_pin_interception_title)
						.setMessage(R.string.wallet_pin_interception_msg)
						.setPositiveButton(android.R.string.ok, null)
						.show());
			} else if ("differ".equals(fp)) {
				toast(getString(R.string.wallet_pin_certificates_differ));
			} else {
				int status = node.lastIndexOf('|');
				if (status < 0) {
					return;
				}
				boolean caValid = "ca".equals(node.substring(status + 1));
				showPinConfirmDialog(node.substring(0, status), fp, caValid);
			}
		});
		viewModel.getWalletCoins().observe(getViewLifecycleOwner(), list -> {
			coins = list;
			if (showCoinsWhenLoaded) {
				showCoinsWhenLoaded = false;
				showCoinControlDialog();
			}
		});
		viewModel.getWalletExtremeMode().observe(getViewLifecycleOwner(),
				on -> extremeMode = Boolean.TRUE.equals(on));
		viewModel.getWalletMergePrompt().observe(getViewLifecycleOwner(),
				ev -> showMergeWarningDialog(ev == null ? null
						: ev.getIfNotHandled()));
		viewModel.getWalletSendReview().observe(getViewLifecycleOwner(), ev -> {
			VaultViewModel.SendReview r = ev == null ? null
					: ev.getIfNotHandled();
			if (r != null) {
				dismissPreparing();
				showAuthSendDialog(r);
			}
		});
		viewModel.getSpSweepReview().observe(getViewLifecycleOwner(), ev -> {
			VaultViewModel.SpSweepReview r = ev == null ? null
					: ev.getIfNotHandled();
			if (r != null) {
				showSpSweepReviewDialog(r);
			}
		});
		viewModel.getWalletPreparing().observe(getViewLifecycleOwner(), p -> {
			if (p != null && p && sendStage != STAGE_PREPARING) {
				showPreparing();
			} else {
				dismissPreparing();
			}
		});
		viewModel.getPaymentReleased().observe(getViewLifecycleOwner(), ev -> {
			if (ev != null && ev.getIfNotHandled() != null) {
				toast(getString(R.string.uw8_payment_released));
			}
		});
		viewModel.getWalletDeleted().observe(getViewLifecycleOwner(), ev -> {
			String delId = ev == null ? null : ev.getIfNotHandled();
			if (delId != null) {
				toast(getString(R.string.wallet_deleted));
				backToList();
			}
		});
		viewModel.getWalletOpened().observe(getViewLifecycleOwner(), ev -> {
			String id = ev == null ? null : ev.getIfNotHandled();
			if (id != null) {
				onWalletOpened(id);
			}
		});
		viewModel.getPayjoinState().observe(getViewLifecycleOwner(),
				this::onPayjoinState);
		viewModel.getPayjoinReview().observe(getViewLifecycleOwner(),
				this::showPayjoinReview);
		viewModel.getPayjoinFailure().observe(getViewLifecycleOwner(),
				this::showPayjoinFailure);
		viewModel.getSpAddress().observe(getViewLifecycleOwner(),
				a -> spAddress = a);
		viewModel.getSpInfo().observe(getViewLifecycleOwner(),
				info -> spInfo = info);
		viewModel.getWalletSpEnabled().observe(getViewLifecycleOwner(),
				on -> spEnabled = on != null && on);
		viewModel.getSpTxid().observe(getViewLifecycleOwner(), ev -> {
			String txid = ev == null ? null : ev.getIfNotHandled();
			if (txid != null && !txid.isEmpty()) {
				toast(getString(R.string.wallet_xmr_send_sent));
			}
		});
		viewModel.getBtcFeeOptions().observe(getViewLifecycleOwner(), opts -> {
			if (opts != null && opts.length == 3) {
				feeOptions = opts;
			}
		});
		viewModel.getBtcReceiveAddress().observe(getViewLifecycleOwner(),
				addr -> {
					receiveAddress = addr;
					if (reopenReceive && addr != null) {
						reopenReceive = false;
						showReceiveDialog();
					}
				});
		viewModel.getWalletOnline().observe(getViewLifecycleOwner(), online -> {
			walletOnline = online == null || online;
			if (syncStatus != null) {
				syncStatus.setText(walletOnline
						? getString(R.string.wallet_sync_synced)
						: getString(R.string.wallet_receive_offline));
			}
		});
		viewModel.getBtcHistory().observe(getViewLifecycleOwner(),
				this::renderHistory);
		viewModel.getBtcTxDates().observe(getViewLifecycleOwner(),
				d -> refreshTxScreen());
		viewModel.getBtcFeeRate().observe(getViewLifecycleOwner(), r -> {
			if (r != null) {
				feeRate = r;
			}
		});
		viewModel.getBtcTxid().observe(getViewLifecycleOwner(), ev -> {
			String txid = ev == null ? null : ev.getIfNotHandled();
			if (txid != null && !txid.isEmpty()
					&& sendStage != STAGE_AUTHORIZING) {
				toast(getString(R.string.wallet_xmr_send_sent));
			}
		});
		viewModel.getBtcNetwork().observe(getViewLifecycleOwner(), network -> {
			if (network != null && openWalletId != null) showNetwork(network);
		});
		viewModel.getWalletSeedReveal().observe(getViewLifecycleOwner(), ev -> {
			VaultViewModel.SeedReveal reveal =
					ev == null ? null : ev.getIfNotHandled();
			if (reveal == null) return;
			if (seedAsked == 0 || reveal.request != seedAsked) {
				viewModel.releaseSeed(reveal.words);
				return;
			}
			seedAsked = 0;
			if (viewModel.claimSeed(reveal)) showSeedDialog(reveal.words);
		});
		viewModel.getWalletKeyReveal().observe(getViewLifecycleOwner(), ev -> {
			VaultViewModel.KeyReveal reveal =
					ev == null ? null : ev.getIfNotHandled();
			if (reveal == null) return;
			String asked = keyAskedWallet;
			if (keyAsked == 0 || reveal.request != keyAsked || asked == null
					|| !asked.equals(openWalletId)) {
				viewModel.releaseKeys(reveal.keys);
				return;
			}
			keyAsked = 0;
			keyAskedWallet = null;
			if (reveal.keys == null) {
				track(WalletKeyScreen.unavailable(requireContext(),
						WalletCoin.BTC)).show();
				return;
			}
			if (viewModel.claimKeys(reveal)) showKeyScreen(reveal.keys);
		});
	}

	private void renderWallets(List<WalletRecord> list) {
		walletsContainer.removeAllViews();
		walletEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
		for (WalletRecord w : list) {
			walletsContainer.addView(buildWalletRow(w));
		}
	}

	private View buildWalletRow(WalletRecord w) {
		View row = LayoutInflater.from(requireContext())
				.inflate(R.layout.item_vault_wallet, walletsContainer, false);
		((TextView) row.findViewById(R.id.wallet_row_name)).setText(w.name);
		((TextView) row.findViewById(R.id.wallet_row_coin))
				.setText(w.coin.getLabel());
		row.setOnClickListener(x -> openWallet(w));
		row.setOnLongClickListener(x -> {
			confirmDelete(w);
			return true;
		});
		return row;
	}

	private void openWallet(WalletRecord w) {
		if (w.hasPassword) {
			promptWalletPassword(w);
		} else {
			requestOpen(w, null);
		}
	}

	private void requestOpen(WalletRecord w, @Nullable char[] password) {
		pendingOpen = w;
		showUnlocking();
		viewModel.openBtcWallet(w.id, password);
	}

	private void onWalletOpened(String walletId) {
		dismissUnlocking();
		dismissUnlockScreen();
		WalletRecord w = pendingOpen;
		if (w == null || !w.id.equals(walletId)) {
			return;
		}
		pendingOpen = null;
		openWalletId = walletId;
		headerTitle.setText(w.name);
		balanceValue.setText("");
		historyContainer.removeAllViews();
		historyEmpty.setVisibility(View.GONE);
		((View) historyContainer.getParent()).setVisibility(View.GONE);
		showNetwork(viewModel.readWalletNetwork(walletId));
		showDetail(true);
		startPolling();
	}

	private void onBack() {
		if (openWalletId != null) {
			backToList();
		} else {
			if (!isAdded()) {
				return;
			}
			showNextFragment(VaultDashboardFragment.newInstance());
		}
	}

	private void promptWalletPassword(WalletRecord w) {
		dismissUnlockScreen();
		unlockScreen = WalletPasswordScreen.forWallet(requireContext(),
				WalletCoin.BTC, w.name, w.name,
				getString(R.string.uw_wallet_open_subtitle),
				R.string.uw_wallet_open)
				.onClose(() -> {
					pendingOpen = null;
					unlockScreen = null;
				})
				.onSubmit(entry -> {
					pendingOpen = w;
					viewModel.openBtcWallet(w.id, entry.password);
				})
				.show();
	}

	private void dismissUnlockScreen() {
		WalletPasswordScreen screen = unlockScreen;
		unlockScreen = null;
		if (screen != null) {
			screen.dismiss();
		}
	}

	private final WalletTxOpenScreens txScreens = new WalletTxOpenScreens();
	@Nullable
	private List<BtcWallet.TxSummary> shownHistory;

	private void renderHistory(@Nullable List<BtcWallet.TxSummary> history) {
		shownHistory = history;
		historyContainer.removeAllViews();
		((View) historyContainer.getParent()).setVisibility(View.VISIBLE);
		if (history == null || history.isEmpty()) {
			historyEmpty.setVisibility(View.VISIBLE);
			refreshTxScreen();
			return;
		}
		historyEmpty.setVisibility(View.GONE);
		Context ctx = requireContext();
		WalletTxDates dates = viewModel.btcTxDatesNow();
		long now = System.currentTimeMillis();
		List<WalletTxList.Item> items = new java.util.ArrayList<>();
		for (BtcWallet.TxSummary tx : history) {
			String txid = tx.txid;
			items.add(WalletTxList.Item.of(BtcTxViews.of(ctx, tx, dates, now),
					() -> showTxDetailDialog(txid)));
		}
		WalletTxList.render(ctx, historyContainer, items);
		refreshTxScreen();
	}

	private static final String MEMPOOL_ONION =
			"http://mempoolhqx4isw62xs7abwphsq7ldayuidyx2v2oethdhhj6mlo2r6ad"
					+ ".onion/tx/";

	@Nullable
	private BtcWallet.TxSummary shownTx(@Nullable String txid) {
		List<BtcWallet.TxSummary> history = shownHistory;
		if (history == null || txid == null) return null;
		for (BtcWallet.TxSummary t : history) {
			if (t.txid.equals(txid)) return t;
		}
		return null;
	}

	private void refreshTxScreen() {
		if (!isAdded()) return;
		if (txScreens.closeUnlessLive(viewModel.walletSessionValid())) return;
		WalletTxDetailScreen screen = txScreens.details();
		if (screen == null) return;
		BtcWallet.TxSummary tx = shownTx(screen.key());
		if (tx == null) return;
		screen.update(BtcTxViews.of(requireContext(), tx,
				viewModel.btcTxDatesNow(), System.currentTimeMillis()));
	}

	private void showTxDetailDialog(String txid) {
		BtcWallet.TxSummary tx = shownTx(txid);
		if (tx == null || !isAdded()) return;
		if (tx.height > 0) viewModel.requestBtcBlockTime(tx.height);
		WalletTxDetailScreen screen = WalletTxDetailScreen.open(
				requireContext(), BtcTxViews.of(requireContext(), tx,
						viewModel.btcTxDatesNow(), System.currentTimeMillis()),
				new WalletTxDetailScreen.Host() {
					@Override
					public boolean live() {
						return isAdded() && viewModel.walletSessionValid();
					}

					@Override
					public void act(WalletTxView.Action action,
							WalletTxView shown) {
						if (action == WalletTxView.Action.VIEW_ON_MEMPOOL) {
							openMempool(shown.key);
						} else if (action
								== WalletTxView.Action.STOP_WAITING) {
							confirmStopWaiting(shown.key);
						}
					}
				});
		txScreens.showDetails(screen);
		track(screen.dialog).show();
	}

	private void confirmStopWaiting(String txid) {
		if (!isAdded()) return;
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.uw8_stop_waiting_title)
				.setMessage(viewModel.isSwapDeposit(txid)
						? R.string.wallet_swap9_stop_waiting_open
						: R.string.uw10_stop_waiting_body)
				.setPositiveButton(R.string.uw8_stop_waiting_confirm, (d, w) ->
						promptStopWaitingAuth(txid))
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void promptStopWaitingAuth(String txid) {
		if (!isAdded()) return;
		boolean usePin = viewModel.sectionUsesPin(WalletCoin.BTC);
		track(WalletPasswordScreen.forSection(requireContext(), WalletCoin.BTC,
				usePin, getString(R.string.uw8_stop_waiting_title),
				getString(usePin ? R.string.uw8_stop_waiting_subtitle_pin
						: R.string.uw8_stop_waiting_subtitle_password),
				R.string.uw8_stop_waiting_confirm)
				.icon(R.drawable.ic_warning)
				.closeOnSubmit()
				.onSubmit(entry -> viewModel.stopWaitingForPayment(txid,
						entry.password))
				.show().dialog);
	}

	private void openMempool(String txid) {
		Context ctx = requireContext();
		if (BrowserGuard.hasTorBrowser(ctx)) {
			BrowserGuard.openUrl(ctx, MEMPOOL_ONION + txid);
			return;
		}
		copyToClipboard(txid);
		BrowserGuard.offerTorBrowser(ctx,
				getString(R.string.wallet_tx_mempool_no_browser));
	}

	private void copyToClipboard(String text) {
		SecureClipboard.copy(requireContext(), "txid", text);
	}

	private void showAddDialog() {
		List<WalletRecord> known = viewModel.getWallets().getValue();
		android.app.Dialog chooser = WalletChooserScreen.create(
				requireContext(), WalletChooserScreen.COIN_BITCOIN,
				known != null && known.isEmpty(), null, (coin, restore) -> {
					if (!isAdded()) return;
					if (WalletChooserScreen.COIN_MONERO.equals(coin)) {
						moneroRestore = restore;
						if (gate != null) {
							gate.open(WalletCoin.XMR);
						}
					} else if (WalletChooserScreen.COIN_ETHEREUM.equals(coin)) {
						showNextFragment(EthWalletFragment.adding(restore));
					} else if (restore) {
						showImportDialog();
					} else {
						showCreateDialog();
					}
				});
		track(chooser);
		chooser.show();
	}

	private void showCreateDialog() {
		WalletCreateScreen screen = WalletCreateScreen.open(requireContext(),
				R.string.wallet_asset_bitcoin,
				R.string.vt_create_info_bitcoin);
		TextInputEditText name = screen.name;
		TextInputEditText pass = screen.password;
		TextInputEditText confirm = screen.confirm;
		android.app.Dialog dlg = screen.dialog;
		screen.create.setOnClickListener(x -> {
			char[] pw = peekChars(pass);
			if (pw.length == 0) {
				toast(getString(R.string.wallet_password_required));
				return;
			}
			char[] pw2 = peekChars(confirm);
			boolean match = java.util.Arrays.equals(pw, pw2);
			java.util.Arrays.fill(pw2, '\0');
			if (!match) {
				java.util.Arrays.fill(pw, '\0');
				toast(getString(R.string.wallet_password_mismatch));
				return;
			}
			if (com.professor.zerion.android.vault.wallet.WalletStore
					.passwordTooShort(pw)) {
				java.util.Arrays.fill(pw, '\0');
				toast(getString(R.string.uw_too_short_password));
				return;
			}
			String n = text(name);
			if (n.isEmpty()) {
				n = getString(R.string.wallet_card_title);
			}
			clearField(pass);
			clearField(confirm);
			seedAsked = viewModel.createBtcWallet(n, pw);
			dlg.dismiss();
		});
		track(dlg);
		dlg.show();
	}

	private void showImportDialog() {
		Context ctx = requireContext();
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		int p = dp(20);
		box.setPadding(p, dp(8), p, 0);

		TextInputEditText name = field(ctx, box, R.string.wallet_name_hint,
				InputType.TYPE_CLASS_TEXT);
		TextInputEditText phrase = field(ctx, box,
				R.string.wallet_recovery_phrase_hint,
				InputType.TYPE_CLASS_TEXT
						| InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
						| InputType.TYPE_TEXT_FLAG_MULTI_LINE);
		phrase.setMinLines(2);
		IncognitoInputHelper.configureSecretPhraseField(phrase);
		TextInputEditText pass = field(ctx, box, R.string.wallet_password_prompt,
				InputType.TYPE_CLASS_TEXT
						| InputType.TYPE_TEXT_VARIATION_PASSWORD);
		TextInputEditText confirm = field(ctx, box,
				R.string.wallet_password_confirm_hint,
				InputType.TYPE_CLASS_TEXT
						| InputType.TYPE_TEXT_VARIATION_PASSWORD);

		androidx.appcompat.app.AlertDialog dlg =
				new SecureAlertDialogBuilder(ctx)
						.setTitle(R.string.wallet_import_existing)
						.setView(box)
						.setPositiveButton(R.string.wallet_import, null)
						.setNegativeButton(android.R.string.cancel, null)
						.create();
		dlg.setOnShowListener(dd -> dlg.getButton(
				androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(x -> {
					char[] ph = peekChars(phrase);
					if (ph.length == 0) {
						toast(getString(R.string.wallet_import_invalid));
						return;
					}
					char[] pw = peekChars(pass);
					if (pw.length == 0) {
						java.util.Arrays.fill(ph, '\0');
						toast(getString(R.string.wallet_password_required));
						return;
					}
					char[] pw2 = peekChars(confirm);
					boolean match = java.util.Arrays.equals(pw, pw2);
					java.util.Arrays.fill(pw2, '\0');
					if (!match) {
						java.util.Arrays.fill(ph, '\0');
						java.util.Arrays.fill(pw, '\0');
						toast(getString(R.string.wallet_password_mismatch));
						return;
					}
					if (com.professor.zerion.android.vault.wallet.WalletStore
							.passwordTooShort(pw)) {
						java.util.Arrays.fill(ph, '\0');
						java.util.Arrays.fill(pw, '\0');
						toast(getString(R.string.uw_too_short_password));
						return;
					}
					String n = text(name);
					if (n.isEmpty()) {
						n = getString(R.string.wallet_card_title);
					}
					clearField(phrase);
					clearField(pass);
					clearField(confirm);
					viewModel.importBtcWallet(n, ph, pw);
					dlg.dismiss();
				}));
		track(dlg);
		dlg.show();
	}

	private void showReceiveDialog() {
		String addr = receiveAddress;
		if (addr == null || addr.isEmpty()) {
			reopenReceive = true;
			viewModel.ensureReceiveAddress();
			return;
		}
		if (!isAdded()) {
			return;
		}
		if (receiveScreen != null && receiveScreen.isShowing()) {
			receiveScreen.dismiss();
		}
		Context ctx = requireContext();
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.uw_screen_btc_receive);
		ImageView qr = screen.find(R.id.uw_receive_qr);
		Bitmap bmp = QrCodeUtils.generateQrCode(addr, dp(220));
		if (bmp != null) {
			qr.setImageBitmap(bmp);
		}
		((TextView) screen.find(R.id.uw_receive_address)).setText(
				XmrWalletDetailFragment.groupedAddress(addr));
		screen.find(R.id.uw_receive_offline).setVisibility(
				walletOnline ? View.GONE : View.VISIBLE);
		android.app.Dialog dlg = screen.dialog;
		screen.find(R.id.uw_receive_back).setOnClickListener(
				x -> dlg.dismiss());
		screen.find(R.id.uw_receive_copy).setOnClickListener(x -> {
			SecureClipboard.copy(ctx, "btc", addr);
			toast(getString(R.string.wallet_address_copied));
		});
		screen.find(R.id.uw_receive_share).setOnClickListener(x -> {
			android.content.Intent i = new android.content.Intent(
					android.content.Intent.ACTION_SEND);
			i.setType("text/plain");
			i.putExtra(android.content.Intent.EXTRA_TEXT, addr);
			startActivity(android.content.Intent.createChooser(i,
					getString(R.string.wallet_xmr_share)));
		});
		screen.find(R.id.uw_receive_new).setOnClickListener(x -> {
			reopenReceive = true;
			viewModel.newReceiveAddress();
		});
		receiveScreen = track(dlg);
		dlg.show();
	}

	private void showSendDialog() {
		if (!isAdded()) {
			return;
		}
		final java.util.Set<String> manual = manualCoins;
		manualCoins = null;
		SendRequest prior = lastRequest;
		lastRequest = null;
		Context ctx = requireContext();
		View form = LayoutInflater.from(ctx)
				.inflate(R.layout.uw_btc_send_form, null, false);
		TextInputLayout tilAddress = form.findViewById(R.id.uw_btc_til_address);
		TextInputEditText address = form.findViewById(R.id.uw_btc_address);
		TextView addressCheck = form.findViewById(R.id.uw_btc_address_check);
		TextInputLayout tilAmount = form.findViewById(R.id.uw_btc_til_amount);
		TextInputEditText amount = form.findViewById(R.id.uw_btc_amount);
		com.google.android.material.button.MaterialButtonToggleGroup feeToggle =
				form.findViewById(R.id.uw_btc_fee_toggle);
		TextView feeDetail = form.findViewById(R.id.uw_btc_fee_detail);

		if (prior != null) {
			feeChoice = prior.feeChoice;
		}
		final int[] feeBtnIds = {R.id.uw_btc_fee_eco, R.id.uw_btc_fee_norm,
				R.id.uw_btc_fee_prio};
		feeToggle.check(feeBtnIds[feeChoice]);
		feeDetail.setText(feeDetailText());
		feeToggle.addOnButtonCheckedListener((g, checkedId, isChecked) -> {
			if (isChecked) {
				for (int i = 0; i < 3; i++) {
					if (feeBtnIds[i] == checkedId) {
						feeChoice = i;
					}
				}
				feeDetail.setText(feeDetailText());
			}
		});

		BtcSendAmount amountRow = new BtcSendAmount(form,
				new BtcSendAmount.Source() {
					@Nullable
					@Override
					public com.professor.zerion.android.vault.wallet.btc.BtcPrice
							.Rates rates() {
						return sendRates();
					}

					@Override
					public String currency() {
						return fiatCurrency;
					}

					@Nullable
					@Override
					public Long balance() {
						return viewModel.getBtcBalanceSat().getValue();
					}
				});
		address.addTextChangedListener(new android.text.TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void onTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void afterTextChanged(android.text.Editable s) {
				tilAddress.setError(null);
				showAddressCheck(addressCheck, s.toString());
			}
		});

		if (prior != null) {
			address.setText(prior.to);
			amountRow.restore(prior.unit, prior.amountText, prior.sweep);
		}
		if (pendingScanAddress != null) {
			address.setText(pendingScanAddress);
			pendingScanAddress = null;
		}
		if (pendingScanAmount != null) {
			amountRow.scanned(pendingScanAmount);
			pendingScanAmount = null;
		}
		amountRow.refresh();
		sendAmount = amountRow;
		if (fiatShown && sendRates() == null) viewModel.loadPrice();
		final java.util.Set<String> coinsChosen = manual != null ? manual
				: prior != null ? prior.manual : null;

		viewModel.loadFeeOptions();

		VaultSendFrame frame = VaultSendFrame.open(ctx,
				R.string.wallet_send_title, form);
		android.app.Dialog dlg = frame.dialog;
		Long bal = viewModel.getBtcBalanceSat().getValue();
		if (bal == null) {
			frame.pill.setVisibility(View.GONE);
		} else {
			frame.pill.setText(getString(R.string.uw_btc_send_available_pill,
					formatBtc(bal)));
		}
		form.findViewById(R.id.uw_btc_paste).setOnClickListener(v -> {
			String clip = readClipboard();
			if (clip != null && !clip.isEmpty()) {
				address.setText(clip.trim());
			}
		});
		tilAddress.setEndIconOnClickListener(v -> {
			finishSend();
			launchScanner();
		});
		dlg.setOnCancelListener(d -> finishSend());
		frame.back.setOnClickListener(x -> finishSend());
		frame.secondary.setVisibility(View.GONE);
		frame.primary.setText(R.string.wallet_send_review);
		frame.primary.setOnClickListener(x -> {
			String to = text(address);
			if (to.isEmpty()) {
				tilAddress.setError(getString(R.string.wallet_send_no_recipient));
				return;
			}
			if (!com.professor.zerion.android.vault.wallet.btc.BtcKeys
					.isValidAddress(to)) {
				tilAddress.setError(getString(R.string.wallet_send_bad_address));
				return;
			}
			double rate = feeOptions != null
					&& feeChoice < feeOptions.length
					? feeOptions[feeChoice] : feeRate;
			amountRow.refresh();
			SendRequest req = request(to, text(amount), amountRow, feeChoice,
					rate, coinsChosen);
			if (req == null) {
				tilAmount.setError(getString(R.string.wallet_amount_invalid));
				return;
			}
			lastRequest = req;
			startPrepare(req);
		});
		sendStage = STAGE_FORM;
		swapSendDialog(dlg);
	}

	@Nullable
	static SendRequest request(String to, String amountText,
			BtcSendAmount amount, int feeChoice, double rate,
			@Nullable java.util.Set<String> manual) {
		long sat = 0;
		if (!amount.sweep()) {
			sat = amount.sats();
			if (sat <= 0) return null;
		}
		return new SendRequest(to, amountText, amount.unit(), sat,
				amount.sweep(), feeChoice, rate, manual);
	}

	private void showAddressCheck(TextView line, String raw) {
		String address = raw.trim();
		if (address.length() < MIN_ADDRESS_LENGTH) {
			line.setVisibility(View.GONE);
			return;
		}
		boolean valid = com.professor.zerion.android.vault.wallet.btc.BtcKeys
				.isValidAddress(address);
		line.setText(valid ? R.string.uw_btc_address_ok
				: R.string.wallet_send_bad_address);
		line.setTextColor(colorAttr(valid ? R.attr.zerionColorSuccess
				: R.attr.zerionColorDangerText));
		line.setVisibility(View.VISIBLE);
	}

	private static final int MIN_ADDRESS_LENGTH = 26;

	private void startPrepare(SendRequest req) {
		String pj = pendingPayjoinUri;
		boolean payjoin = pj != null && req.manual == null
				&& com.professor.zerion.android.vault.wallet.btc.payjoin
				.PayjoinAvailability.canOffer(pj)
				&& com.professor.zerion.android.vault.wallet.btc.payjoin.PayjoinUri
				.detect(pj).address.equals(req.to);
		if (payjoin) {
			finishSend();
			lastRequest = req;
		} else {
			sendStage = STAGE_PREPARING;
			showSendProgress(R.string.wallet_preparing_tx);
		}
		confirmSend(req.to, req.sat, req.sweep, req.rate, req.manual);
	}

	private void returnToForm() {
		SendRequest req = lastRequest;
		if (req != null) {
			manualCoins = req.manual;
		}
		showSendDialog();
		lastRequest = req;
	}

	private void showSendProgress(int labelRes) {
		if (!isAdded()) {
			return;
		}
		VaultSecureScreen screen = VaultSecureScreen.open(requireContext(),
				R.layout.vt_screen_send_progress);
		((TextView) screen.find(R.id.vt_progress_label)).setText(labelRes);
		screen.dialog.setCancelable(false);
		swapSendDialog(screen.dialog);
	}

	private void swapSendDialog(android.app.Dialog next) {
		android.app.Dialog old = sendDialog;
		sendDialog = next;
		next.show();
		if (old != null && old != next) {
			old.dismiss();
		}
	}

	private void finishSend() {
		sendStage = STAGE_NONE;
		lastReview = null;
		reviewAbout = null;
		reviewAboutFor = null;
		lastRequest = null;
		reviewRetry = false;
		sendAmount = null;
		android.app.Dialog old = sendDialog;
		sendDialog = null;
		if (old != null) {
			old.dismiss();
		}
	}

	private void onSendOutcome(VaultViewModel.BtcSendOutcome o) {
		if (sendStage != STAGE_AUTHORIZING) {
			return;
		}
		switch (o.kind) {
			case VaultViewModel.BtcSendOutcome.SENT:
				showSendSent(o.txid);
				break;
			case VaultViewModel.BtcSendOutcome.UNCERTAIN:
				showSendResult(WalletTxSentScreen.Kind.MAYBE_SENT,
						getString(R.string.uw_btc_send_uncertain_title), null,
						o.message == null
								? getString(R.string.wallet_send_uncertain)
								: o.message,
						o.txid, false);
				break;
			case VaultViewModel.BtcSendOutcome.BUSY:
				if (o.message != null) toast(o.message);
				VaultViewModel.SendReview again = lastReview;
				if (again == null) {
					finishSend();
				} else {
					showAuthSendDialog(again);
				}
				break;
			case VaultViewModel.BtcSendOutcome.DENIED:
				if (!viewModel.walletSessionValid()) {
					finishSend();
					toast(getString(R.string.uw_section_relocked));
					leaveSection();
					return;
				}
				SendRequest req = lastRequest;
				if (req == null) {
					finishSend();
					return;
				}
				reviewRetry = true;
				sendStage = STAGE_PREPARING;
				showSendProgress(R.string.wallet_preparing_tx);
				viewModel.prepareSend(req.to, req.sat, req.rate, req.sweep,
						req.allowMerge ? null : req.manual, req.allowMerge);
				break;
			default:
				showSendResult(WalletTxSentScreen.Kind.NOT_SENT,
						getString(R.string.uw_btc_send_failed_title), null,
						o.message == null
								? getString(R.string.wallet_send_failed)
								: o.message,
						null, true);
				break;
		}
	}

	private void showSendSent(@Nullable String txid) {
		VaultViewModel.SendReview r = lastReview;
		String amount = r == null ? null
				: getString(R.string.wallet_xmr_send_sent_body,
						formatBtc(r.amountSat));
		showSendResult(WalletTxSentScreen.Kind.SENT,
				getString(R.string.wallet_xmr_send_sent), amount,
				getString(R.string.wallet_xmr_send_pending), txid, false);
	}

	private void showSendResult(WalletTxSentScreen.Kind kind, String headline,
			@Nullable String amount, String subtext, @Nullable String txid,
			boolean offerEdit) {
		if (!isAdded()) {
			return;
		}
		WalletTxSentScreen.Model m = new WalletTxSentScreen.Model(
				WalletCoin.BTC, kind, headline, subtext);
		m.amountLine = amount;
		VaultViewModel.SendReview r = lastReview;
		if (r != null && kind != WalletTxSentScreen.Kind.NOT_SENT) {
			List<String> ids = new java.util.ArrayList<>();
			if (txid != null && !txid.isEmpty()) {
				ids.add(txid);
			}
			m.details(WalletTxView.dateTime(System.currentTimeMillis()),
					formatBtc(r.amountSat), formatBtc(r.feeSat), ids,
					getString(R.string.wtx_txid_not_known_yet));
			m.to = new WalletTxView.Address(r.toAddress, r.toAddress);
			m.total = formatBtc(r.amountSat + r.feeSat);
			m.about = reviewAboutFor == r ? reviewAbout : null;
		}
		if (offerEdit) {
			m.secondary = getString(R.string.wallet_xmr_send_edit);
		}
		WalletTxSentScreen screen = WalletTxSentScreen.open(requireContext(),
				m, new WalletTxSentScreen.Host() {
					@Override
					public boolean live() {
						return isAdded() && viewModel.walletSessionValid();
					}

					@Override
					public void done() {
						finishSend();
					}

					@Override
					public void secondary() {
						returnToForm();
					}
				});
		sendStage = STAGE_RESULT;
		txScreens.showSent(screen, this::finishSend);
		swapSendDialog(screen.dialog);
	}

	private static final class BtcReview {
		final VaultSendFrame frame;
		final TextInputLayout til;
		final TextInputEditText pin;
		final String empty;

		BtcReview(VaultSendFrame frame, TextInputLayout til,
				TextInputEditText pin, String empty) {
			this.frame = frame;
			this.til = til;
			this.pin = pin;
			this.empty = empty;
		}
	}

	static String nameReviewCredential(View v, boolean usePin) {
		Context ctx = v.getContext();
		WalletSecretText.Kind kind = WalletSecretText.kind(usePin);
		String named = WalletSecretText.section(ctx, WalletCoin.BTC, kind);
		((TextView) v.findViewById(R.id.uw_btc_review_cred_title))
				.setText(named);
		((TextInputLayout) v.findViewById(R.id.uw_btc_review_til_pin))
				.setHint(named);
		((TextView) v.findViewById(R.id.uw_btc_review_cred_hint)).setText(
				WalletSecretText.sectionHelper(ctx, WalletCoin.BTC) + "\n"
						+ ctx.getString(R.string.uw_btc_review_cred_hint));
		return WalletSecretText.sectionEmpty(ctx, WalletCoin.BTC, kind);
	}

	@Nullable
	private String fiatAbout(long sat) {
		return fiatAbout(fiatShown, sat, fiatCurrency, sendRates());
	}

	@Nullable
	private com.professor.zerion.android.vault.wallet.btc.BtcPrice.Rates
			sendRates() {
		return com.professor.zerion.android.vault.wallet.PriceAge.forSend(
				fiatShown, rates, viewModel.priceAt(rates),
				System.currentTimeMillis());
	}

	@Nullable
	static String fiatAbout(boolean shown, long sat, String currency,
			@Nullable com.professor.zerion.android.vault.wallet.btc
					.BtcPrice.Rates known) {
		if (!shown || sat < 0
				|| !com.professor.zerion.android.vault.wallet.btc.FiatDisplay
				.hasPrice(known, currency)) {
			return null;
		}
		return com.professor.zerion.android.vault.wallet.btc.FiatDisplay
				.line(sat, currency, known);
	}

	static void showAbout(View review, @Nullable String about) {
		if (about == null || about.isEmpty()) return;
		TextView line = review.findViewById(R.id.uw_btc_review_amount_about);
		line.setText(about);
		line.setVisibility(View.VISIBLE);
	}

	private BtcReview btcReview(int titleRes, String amountText,
			@Nullable String about, boolean all,
			String to, String fee, @Nullable String feeDetail,
			@Nullable String total, String warnings,
			@Nullable PrivacyAnalyzer.Analysis analysis) {
		Context ctx = requireContext();
		View v = LayoutInflater.from(ctx).inflate(R.layout.uw_btc_send_review,
				null, false);
		((TextView) v.findViewById(R.id.uw_btc_review_amount))
				.setText(amountText);
		showAbout(v, about);
		if (all) {
			v.findViewById(R.id.uw_btc_review_all_note)
					.setVisibility(View.VISIBLE);
		}
		((TextView) v.findViewById(R.id.uw_btc_review_to)).setText(to);
		((TextView) v.findViewById(R.id.uw_btc_review_fee)).setText(fee);
		TextView detail = v.findViewById(R.id.uw_btc_review_fee_detail);
		if (feeDetail == null || feeDetail.isEmpty()) {
			detail.setVisibility(View.GONE);
		} else {
			detail.setText(feeDetail);
		}
		if (total == null) {
			v.findViewById(R.id.uw_btc_review_total_row)
					.setVisibility(View.GONE);
		} else {
			((TextView) v.findViewById(R.id.uw_btc_review_total))
					.setText(total);
		}
		if (!warnings.isEmpty()) {
			TextView w = v.findViewById(R.id.uw_btc_review_warning);
			w.setText(warnings);
			w.setVisibility(View.VISIBLE);
		}
		if (analysis == null) {
			v.findViewById(R.id.uw_btc_review_privacy_card)
					.setVisibility(View.GONE);
		} else {
			TextView level = v.findViewById(R.id.uw_btc_review_privacy_level);
			level.setText(privacyLevelLabel(analysis.level));
			level.setTextColor(privacyLevelColor(analysis.level));
			((TextView) v.findViewById(R.id.uw_btc_review_privacy_details))
					.setText(privacyDetailsText(analysis));
		}
		boolean usePin = viewModel.sectionUsesPin(WalletCoin.BTC);
		String empty = nameReviewCredential(v, usePin);
		TextInputLayout til = v.findViewById(R.id.uw_btc_review_til_pin);
		TextInputEditText field = v.findViewById(R.id.uw_btc_review_pin);
		field.setInputType(WalletPasswordScreen.inputType(usePin));
		field.addTextChangedListener(new android.text.TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void onTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void afterTextChanged(android.text.Editable s) {
				if (s.length() > 0) {
					til.setError(null);
				}
			}
		});
		VaultSendFrame frame = VaultSendFrame.open(ctx, titleRes, v);
		frame.pill.setText(R.string.wallet_auth_send_title);
		frame.primary.setText(R.string.wallet_xmr_send_confirm);
		VaultSecureScreen.guarded(frame.primary);
		frame.secondary.setText(R.string.wallet_xmr_send_edit);
		frame.dialog.setOnDismissListener(d -> clearField(field));
		return new BtcReview(frame, til, field, empty);
	}

	private void confirmSend(String to, long sat, boolean sweep, double rate,
			@Nullable java.util.Set<String> manual) {
		if (!com.professor.zerion.android.vault.wallet.btc.BtcKeys
				.isValidAddress(to)) {
			toast(getString(R.string.wallet_send_bad_address));
			return;
		}
		String pj = pendingPayjoinUri;
		if (pj != null && manual == null
				&& com.professor.zerion.android.vault.wallet.btc.payjoin
				.PayjoinAvailability.canOffer(pj)
				&& com.professor.zerion.android.vault.wallet.btc.payjoin.PayjoinUri
				.detect(pj).address.equals(to)) {
			pendingPayjoinUri = null;
			lastPjUri = pj;
			lastPjTo = to;
			lastPjSat = sat;
			lastPjRate = rate;
			lastPjSweep = sweep;
			viewModel.startPayjoin(pj, rate, sweep);
			return;
		}
		pendingPayjoinUri = null;
		viewModel.prepareSend(to, sat, rate, sweep, manual, false);
	}

	private void onPayjoinState(com.professor.zerion.android.vault.wallet.btc
			.PayjoinFlowController.State state) {
		String label;
		switch (state) {
			case PREPARING:
				label = getString(R.string.payjoin_state_preparing);
				break;
			case CONNECTING_TOR:
				label = getString(R.string.payjoin_state_connecting);
				break;
			case NEGOTIATING:
				label = getString(R.string.payjoin_state_negotiating);
				break;
			case VALIDATING:
				label = getString(R.string.payjoin_state_validating);
				break;
			default:
				label = null;
				break;
		}
		if (label != null) {
			showPayjoinProgress(label);
		} else {
			dismissPayjoinProgress();
		}
	}

	private void showPayjoinProgress(String message) {
		android.content.Context ctx = getContext();
		if (ctx == null) {
			return;
		}
		dismissPayjoinProgress();
		payjoinProgressDialog = track(new SecureAlertDialogBuilder(ctx)
				.setCancelable(false)
				.setMessage(message)
				.setNegativeButton(android.R.string.cancel,
						(d, w) -> viewModel.cancelPayjoin())
				.show());
	}

	private void dismissPayjoinProgress() {
		if (payjoinProgressDialog != null) {
			payjoinProgressDialog.dismiss();
			payjoinProgressDialog = null;
		}
	}

	private void showPreparing() {
		android.content.Context ctx = getContext();
		if (ctx == null) {
			return;
		}
		dismissPreparing();
		preparingDialog = track(new SecureAlertDialogBuilder(ctx)
				.setCancelable(false)
				.setMessage(R.string.wallet_preparing_tx)
				.show());
	}

	private void dismissPreparing() {
		if (preparingDialog != null) {
			preparingDialog.dismiss();
			preparingDialog = null;
		}
	}

	private void showUnlocking() {
		android.content.Context ctx = getContext();
		if (ctx == null) {
			return;
		}
		dismissUnlocking();
		unlockingDialog = track(new SecureAlertDialogBuilder(ctx)
				.setCancelable(false)
				.setMessage(R.string.wallet_unlocking)
				.show());
	}

	private void dismissUnlocking() {
		if (unlockingDialog != null) {
			unlockingDialog.dismiss();
			unlockingDialog = null;
		}
	}

	private void showPayjoinFailure(VaultViewModel.PayjoinFailure failure) {
		dismissPayjoinProgress();
		android.content.Context ctx = getContext();
		if (ctx == null || failure == null) {
			return;
		}
		MaterialAlertDialogBuilder b = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.payjoin_unavailable_title)
				.setMessage(failure.message);
		if (failure.offerNormalFallback && lastPjTo != null) {
			b.setPositiveButton(R.string.payjoin_send_normal, (d, w) ->
					viewModel.payjoinFallbackToNormal(lastPjTo, lastPjSat,
							lastPjRate, lastPjSweep));
			if (lastPjUri != null) {
				b.setNeutralButton(R.string.payjoin_try_again, (d, w) ->
						viewModel.startPayjoin(lastPjUri, lastPjRate,
								lastPjSweep));
			}
		}
		b.setNegativeButton(android.R.string.cancel,
				(d, w) -> viewModel.cancelPayjoin());
		track(b.show());
	}

	private void showPayjoinReview(com.professor.zerion.android.vault.wallet.btc
			.PayjoinReviewData data) {
		dismissPayjoinProgress();
		if (getContext() == null || data == null) {
			return;
		}
		BtcReview r = btcReview(R.string.payjoin_review_title,
				formatBtc(data.amountSat), fiatAbout(data.amountSat), false,
				data.recipient,
				formatBtc(data.feeSat), null, formatBtc(data.totalSat), "",
				data.analysis);
		TextInputEditText pin = r.pin;
		android.app.Dialog dlg = r.frame.dialog;
		Runnable cancel = () -> {
			viewModel.cancelPayjoin();
			finishSend();
		};
		dlg.setOnCancelListener(d -> cancel.run());
		r.frame.back.setOnClickListener(x -> cancel.run());
		r.frame.secondary.setText(android.R.string.cancel);
		r.frame.secondary.setOnClickListener(x -> cancel.run());
		r.frame.primary.setOnClickListener(x -> {
			if (sendStage != STAGE_REVIEW) {
				return;
			}
			char[] cred = chars(pin);
			if (cred.length == 0) {
				r.til.setError(r.empty);
				return;
			}
			x.setEnabled(false);
			finishSend();
			viewModel.authorizePayjoin(cred, data.fingerprint);
		});
		sendStage = STAGE_REVIEW;
		swapSendDialog(dlg);
	}

	private void showAuthSendDialog(
			@Nullable VaultViewModel.SendReview review) {
		if (review == null || !isAdded()) {
			return;
		}
		lastReview = review;
		if (reviewAboutFor != review) {
			reviewAbout = fiatAbout(review.amountSat);
			reviewAboutFor = review;
		}
		String rateText = String.format(java.util.Locale.US, "%.1f",
				review.feeRateSatPerVb);
		String feeDetail = review.sweep
				? getString(R.string.wallet_send_fee, rateText)
				: getString(R.string.wallet_send_fee_rate_detail, rateText,
						review.feePercentOfAmount);
		StringBuilder warnings = new StringBuilder();
		if (!review.sweep && review.feePercentOfAmount
				>= com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.HIGH_FEE_PERCENT) {
			warnings.append(getString(R.string.wallet_send_fee_high_warning,
					review.feePercentOfAmount));
		}
		if (review.feeJump) {
			if (warnings.length() > 0) warnings.append("\n\n");
			warnings.append(getString(R.string.wallet_send_fee_jump_warning));
		}
		if (review.feeServersDisagree) {
			if (warnings.length() > 0) warnings.append("\n\n");
			warnings.append(getString(
					R.string.wallet_send_fee_disagree_warning));
		}
		BtcReview r = btcReview(R.string.wallet_send_review,
				formatBtc(review.amountSat), reviewAbout, review.sweep,
				review.toAddress,
				formatBtc(review.feeSat) + " (" + review.feeSat + " sat)",
				feeDetail, formatBtc(review.amountSat + review.feeSat),
				warnings.toString(), review.analysis);
		TextInputEditText pin = r.pin;
		if (reviewRetry) {
			reviewRetry = false;
			r.til.setError(viewModel.sectionThrottled(WalletCoin.BTC)
					? getString(R.string.wallet_auth_too_many)
					: WalletSecretText.sectionWrong(requireContext(),
							WalletCoin.BTC,
							viewModel.sectionUsesPin(WalletCoin.BTC)));
		}
		android.app.Dialog dlg = r.frame.dialog;
		Runnable edit = () -> {
			viewModel.cancelSend();
			returnToForm();
		};
		dlg.setOnCancelListener(d -> edit.run());
		r.frame.back.setOnClickListener(x -> edit.run());
		r.frame.secondary.setOnClickListener(x -> edit.run());
		r.frame.primary.setOnClickListener(x -> {
			if (sendStage != STAGE_REVIEW) {
				return;
			}
			char[] cred = chars(pin);
			if (cred.length == 0) {
				r.til.setError(r.empty);
				return;
			}
			x.setEnabled(false);
			sendStage = STAGE_AUTHORIZING;
			showSendProgress(R.string.uw_btc_signing);
			viewModel.authorizeAndSend(cred, review.fingerprint);
		});
		sendStage = STAGE_REVIEW;
		swapSendDialog(dlg);
	}

	private String unitName(int unit) {
		return BtcAmountText.unitName(unit);
	}

	private long computeSats(int unit, String s) {
		return BtcAmountText.toSats(unit, s, rates);
	}

	private String sendEquivText(int unit, String s) {
		return BtcAmountText.equivalent(unit, s, rates, fiatCurrency);
	}

	private String feeDetailText() {
		int[] etas = {R.string.wallet_fee_economy_eta,
				R.string.wallet_fee_normal_eta, R.string.wallet_fee_priority_eta};
		String eta = getString(etas[feeChoice]);
		if (feeOptions != null && feeChoice < feeOptions.length) {
			return String.format(java.util.Locale.US, "%.1f",
					feeOptions[feeChoice]) + " sat/vB  ·  " + eta;
		}
		return eta;
	}

	@Nullable
	private String readClipboard() {
		return com.professor.zerion.android.util.SecureClipboard
				.pastePlainText(requireContext());
	}

	private void confirmDelete(WalletRecord w) {
		androidx.appcompat.app.AlertDialog dlg =
				new SecureAlertDialogBuilder(requireContext())
						.setTitle(R.string.wallet_delete)
						.setMessage(R.string.wallet_delete_warning_strong)
						.setPositiveButton(R.string.wallet_delete_continue,
								(d, wch) -> promptDeleteAuth(w.id))
						.setNegativeButton(android.R.string.cancel, null)
						.create();
		track(dlg);
		dlg.show();
	}

	private void showRoutingDialog() {
		String id = openWalletId;
		if (id == null) {
			return;
		}
		String current = viewModel.readWalletRouting(id);
		final String[] modes = {
				VaultViewModel.ROUTING_TOR,
				VaultViewModel.ROUTING_DIRECT,
				VaultViewModel.ROUTING_LOCAL
		};
		CharSequence[] labels = {
				getString(R.string.wallet_routing_tor),
				getString(R.string.wallet_routing_direct),
				getString(R.string.wallet_routing_local)
		};
		int checked = 0;
		for (int i = 0; i < modes.length; i++) {
			if (modes[i].equals(current)) {
				checked = i;
			}
		}
		final int[] sel = {checked};
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_settings_routing)
				.setSingleChoiceItems(labels, checked, (d, which) -> sel[0] = which)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					String mode = modes[sel[0]];
					if (VaultViewModel.ROUTING_DIRECT.equals(mode)
							&& !VaultViewModel.ROUTING_DIRECT.equals(current)) {
						confirmDirectRouting(id, mode);
					} else {
						viewModel.setWalletRouting(id, mode);
						toast(getString(R.string.wallet_routing_changed));
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void confirmDirectRouting(String id, String mode) {
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_routing_direct)
				.setMessage(R.string.wallet_routing_direct_warning)
				.setPositiveButton(R.string.wallet_routing_enable_direct,
						(d, w) -> {
							viewModel.setWalletRouting(id, mode);
							toast(getString(R.string.wallet_routing_changed));
						})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void showDeleteWalletFlow() {
		String id = openWalletId;
		if (id == null) {
			return;
		}
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_delete)
				.setMessage(R.string.wallet_delete_warning_strong)
				.setPositiveButton(R.string.wallet_delete_continue,
						(d, w) -> promptDeleteAuth(id))
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void promptDeleteAuth(String id) {
		boolean usePin = viewModel.sectionUsesPin(WalletCoin.BTC);
		track(WalletPasswordScreen.forSection(requireContext(), WalletCoin.BTC,
				usePin, getString(R.string.wallet_delete),
				getString(usePin ? R.string.uw_btc_delete_subtitle_pin
						: R.string.uw_btc_delete_subtitle_password),
				R.string.wallet_delete)
				.icon(R.drawable.ic_delete)
				.guardConfirm()
				.closeOnSubmit()
				.onSubmit(entry -> viewModel.deleteWalletWithAuth(id,
						entry.password))
				.show().dialog);
	}

	private void showBackup() {
		String id = openWalletId;
		if (id == null) {
			return;
		}
		boolean guarded = openWalletHasPassword(id);
		WalletPasswordScreen screen = guarded
				? WalletPasswordScreen.forWallet(requireContext(),
						WalletCoin.BTC, openWalletTitle(),
						getString(R.string.wallet_backup_title),
						openWalletTitle(), R.string.wallet_show_recovery)
				: WalletPasswordScreen.forSection(requireContext(),
						WalletCoin.BTC,
						viewModel.sectionUsesPin(WalletCoin.BTC),
						getString(R.string.wallet_backup_title),
						openWalletTitle(), R.string.wallet_show_recovery);
		track(screen.icon(R.drawable.ic_key)
				.guardConfirm()
				.closeOnSubmit()
				.onSubmit(entry -> seedAsked = guarded
						? viewModel.revealSeed(id, entry.password)
						: viewModel.revealSeedBySection(id, entry.password))
				.show().dialog);
	}

	private String openWalletTitle() {
		CharSequence title = headerTitle == null ? null
				: headerTitle.getText();
		return title == null ? "" : title.toString();
	}

	private void showSeedDialog(char[] seed) {
		android.app.Dialog dialog = RecoveryPhraseDialog.create(
				requireContext(), openWalletTitle(), seed,
				() -> viewModel.releaseSeed(seed));
		track(dialog);
		dialog.show();
	}

	private boolean openWalletHasPassword(String id) {
		List<WalletRecord> known = viewModel.getWallets().getValue();
		if (known != null) {
			for (WalletRecord r : known) {
				if (r.id.equals(id)) return r.hasPassword;
			}
		}
		return true;
	}

	private void showPrivateKey() {
		String id = openWalletId;
		if (id == null) {
			return;
		}
		boolean guarded = openWalletHasPassword(id);
		WalletPasswordScreen screen = guarded
				? WalletPasswordScreen.forWallet(requireContext(),
						WalletCoin.BTC, openWalletTitle(),
						getString(R.string.key13_title_key), openWalletTitle(),
						R.string.key13_row_key)
				: WalletPasswordScreen.forSection(requireContext(),
						WalletCoin.BTC,
						viewModel.sectionUsesPin(WalletCoin.BTC),
						getString(R.string.key13_title_key), openWalletTitle(),
						R.string.key13_row_key);
		track(screen.icon(R.drawable.ic_key)
				.guardConfirm()
				.closeOnSubmit()
				.onSubmit(entry -> {
					if (!id.equals(openWalletId)) {
						entry.wipe();
						return;
					}
					keyAskedWallet = id;
					keyAsked = viewModel.revealAccountKey(id, guarded,
							entry.password);
				})
				.show().dialog);
	}

	private void showKeyScreen(
			com.professor.zerion.android.vault.wallet.WalletKeys keys) {
		closeKeyScreen();
		WalletKeyScreen[] opened = new WalletKeyScreen[1];
		opened[0] = WalletKeyScreen.openOver(this,
				openWalletTitle(), keys, viewModel::walletSessionValid,
				() -> {
					viewModel.releaseKeys(keys);
					if (keyScreen == opened[0]) keyScreen = null;
				});
		keyScreen = opened[0];
		track(opened[0].dialog);
		opened[0].dialog.show();
	}

	private void closeKeyScreen() {
		keyAsked = 0;
		keyAskedWallet = null;
		WalletKeyScreen shown = keyScreen;
		keyScreen = null;
		if (shown != null) shown.dialog.dismiss();
	}

	private void showWalletSettings() {
		ActionSheet sheet = new ActionSheet(requireContext())
				.title(getString(R.string.wallet_settings_title))
				.action(R.drawable.ic_wallet_24dp,
						R.string.wallet_settings_currency,
						this::showCurrencyPicker)
				.toggle(R.layout.item_sheet_fiat_switch, fiatShown,
						this::saveFiatShown)
				.action(R.drawable.ic_wifi_tethering,
						R.string.wallet_settings_nodes,
						this::showNodesDialog)
				.action(R.drawable.ic_lock,
						R.string.uw_section_change_action, () -> {
							if (gate != null) {
								gate.change(WalletCoin.BTC);
							}
						});
		if (openWalletId != null) {
			sheet.action(R.drawable.hm_ic_clock, R.string.eth_sw9_history,
					this::requestSwapHistory);
			sheet.action(R.drawable.ic_edit, R.string.wallet_settings_rename,
					this::showRenameDialog);
			sheet.action(R.drawable.ic_key,
					R.string.wallet_settings_change_pw,
					this::showChangePasswordDialog);
			sheet.action(R.drawable.ic_visibility_off,
					R.string.wallet_settings_sp,
					this::showSilentPaymentsDialog);
			sheet.action(R.drawable.ic_settings,
					R.string.wallet_settings_coincontrol, () -> {
						showCoinsWhenLoaded = true;
						viewModel.loadCoins();
					});
			sheet.action(R.drawable.ic_shield_lock,
					getString(R.string.wallet_settings_epm) + "  ·  "
							+ getString(extremeMode ? R.string.wallet_epm_on
									: R.string.wallet_epm_off),
					this::showExtremeModeDialog);
			sheet.action(R.drawable.ic_security,
					R.string.wallet_settings_routing,
					this::showRoutingDialog);
			sheet.action(R.drawable.ic_backup,
					R.string.wallet_settings_backup, this::showBackup);
			sheet.action(R.drawable.ic_key,
					R.string.key13_row_key, this::showPrivateKey);
			sheet.danger(R.drawable.ic_delete,
					R.string.wallet_settings_delete,
					this::showDeleteWalletFlow);
		}
		viewModel.loadNodes();
		track(sheet.show());
	}

	private String originLabel(com.professor.zerion.android.vault.wallet.btc
			.privacy.UtxoOrigin o) {
		switch (o) {
			case CHANGE:
				return getString(R.string.wallet_coin_change);
			case SILENT_PAYMENT:
				return getString(R.string.wallet_coin_sp);
			default:
				return getString(R.string.wallet_received);
		}
	}

	private void showCoinControlDialog() {
		Context ctx = requireContext();
		List<com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyMeta>
				list = coins;
		if (list == null || list.isEmpty()) {
			toast(getString(R.string.wallet_coincontrol_empty));
			return;
		}
		final java.util.Set<String> selected = new java.util.HashSet<>();
		final java.util.Map<String, String> selCluster =
				new java.util.HashMap<>();
		LinearLayout container = new LinearLayout(ctx);
		container.setOrientation(LinearLayout.VERTICAL);
		container.setPadding(dp(14), dp(4), dp(14), dp(4));
		for (com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyMeta m
				: list) {
			LinearLayout row = new LinearLayout(ctx);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(dp(4), dp(10), dp(4), dp(10));

			android.widget.CheckBox cb = new android.widget.CheckBox(ctx);
			cb.setEnabled(!m.frozen);
			final String op = m.outpoint;
			final String cluster = m.clusterId;
			cb.setOnCheckedChangeListener((b, checked) -> {
				if (checked) {
					selected.add(op);
					selCluster.put(op, cluster);
				} else {
					selected.remove(op);
					selCluster.remove(op);
				}
			});

			TextView info = new TextView(ctx);
			info.setLayoutParams(new LinearLayout.LayoutParams(0,
					ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
			StringBuilder meta = new StringBuilder();
			meta.append(shorten(m.address)).append("  ·  ")
					.append(originLabel(m.origin)).append("  ·  ")
					.append(getString(R.string.wallet_coin_group)).append(' ')
					.append(shorten(m.clusterId));
			if (m.label != null && !m.label.isEmpty()) {
				meta.append("  ·  ").append(m.label);
			}
			if (m.frozen) {
				meta.append("  ·  ").append(getString(R.string.wallet_coin_frozen));
			}
			info.setText(formatBtc(m.valueSat) + "\n" + meta);
			info.setTextColor(colorRes(R.color.zerion_text_primary));
			info.setTextSize(13);

			TextView toggle = new TextView(ctx);
			toggle.setPadding(dp(12), dp(6), dp(12), dp(6));
			toggle.setTextSize(13);
			toggle.setClickable(true);
			applyFreezeStyle(toggle, m.frozen);
			final boolean[] fz = {m.frozen};
			toggle.setOnClickListener(v -> {
				boolean next = !fz[0];
				fz[0] = next;
				viewModel.setUtxoFrozen(op, next);
				applyFreezeStyle(toggle, next);
				cb.setEnabled(!next);
				if (next) {
					cb.setChecked(false);
				}
				toast(getString(next ? R.string.wallet_coin_frozen_toast
						: R.string.wallet_coin_unfrozen_toast));
			});

			row.addView(cb);
			row.addView(info);
			row.addView(toggle);
			container.addView(row);
		}
		ScrollView sv = new ScrollView(ctx);
		sv.addView(container);
		track(new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.wallet_settings_coincontrol)
				.setMessage(R.string.wallet_coincontrol_hint)
				.setView(sv)
				.setPositiveButton(R.string.wallet_coin_send_selected,
						(d, w) -> {
							if (selected.isEmpty()) {
								toast(getString(
										R.string.wallet_coin_select_none));
								return;
							}
							if (new java.util.HashSet<>(selCluster.values())
									.size() > 1) {
								toast(getString(
										R.string.wallet_coin_cross_cluster));
							}
							manualCoins = new java.util.HashSet<>(selected);
							showSendDialog();
						})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private String privacyLevelLabel(PrivacyAnalyzer.Level l) {
		switch (l) {
			case HIGH:
				return getString(R.string.wallet_privacy_level_high);
			case MEDIUM:
				return getString(R.string.wallet_privacy_level_medium);
			case LOW:
				return getString(R.string.wallet_privacy_level_low);
			default:
				return getString(R.string.wallet_privacy_unavailable);
		}
	}

	private int privacyLevelColor(PrivacyAnalyzer.Level l) {
		switch (l) {
			case HIGH:
				return colorRes(R.color.zerion_success_text);
			case MEDIUM:
				return colorRes(R.color.zerion_warning_text);
			case LOW:
				return colorRes(R.color.zerion_destructive_text);
			default:
				return colorRes(R.color.zerion_text_secondary);
		}
	}

	private String privacyDetailsText(PrivacyAnalyzer.Analysis a) {
		if (a.level == PrivacyAnalyzer.Level.UNAVAILABLE) {
			return getString(R.string.wallet_privacy_unavailable_detail);
		}
		StringBuilder sb = new StringBuilder();
		if (a.level == PrivacyAnalyzer.Level.HIGH) {
			sb.append(getString(R.string.wallet_privacy_headline_high))
					.append('\n');
		}
		for (PrivacyAnalyzer.Finding f : a.findings) {
			String t = findingText(f);
			if (t != null) {
				sb.append("•  ").append(t).append('\n');
			}
		}
		return sb.toString().trim();
	}

	@Nullable
	private String findingText(PrivacyAnalyzer.Finding f) {
		switch (f.code) {
			case PrivacyAnalyzer.MERGE_CLUSTERS:
				return getString(R.string.wallet_pf_merge, f.count);
			case PrivacyAnalyzer.SP_MIX:
				return getString(R.string.wallet_pf_spmix);
			case PrivacyAnalyzer.ADDRESS_REUSE:
				return getString(R.string.wallet_pf_reuse);
			case PrivacyAnalyzer.EXTRA_INPUTS:
				return getString(R.string.wallet_pf_extra);
			case PrivacyAnalyzer.COMMON_INPUT:
				return getString(R.string.wallet_pf_common, f.count);
			case PrivacyAnalyzer.SINGLE_CLUSTER:
				return getString(R.string.wallet_pf_single);
			case PrivacyAnalyzer.NO_REUSE:
				return getString(R.string.wallet_pf_noreuse);
			case PrivacyAnalyzer.NO_UNRELATED:
				return getString(R.string.wallet_pf_nounrelated);
			case PrivacyAnalyzer.CHANGE_ISOLATED:
				return getString(R.string.wallet_pf_change);
			default:
				return null;
		}
	}

	private void showExtremeModeDialog() {
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_epm_title)
				.setMessage(R.string.wallet_epm_explain)
				.setPositiveButton(extremeMode ? R.string.wallet_epm_disable
						: R.string.wallet_epm_enable, (d, w) ->
						viewModel.setExtremeMode(!extremeMode))
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void showMergeWarningDialog(
			@Nullable VaultViewModel.MergePrompt prompt) {
		if (prompt == null) {
			return;
		}
		if (sendStage == STAGE_PREPARING) {
			returnToForm();
		}
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_merge_title)
				.setMessage(getString(R.string.wallet_merge_msg,
						prompt.clusterCount))
				.setPositiveButton(R.string.wallet_merge_proceed, (d, w) -> {
					SendRequest req = lastRequest;
					if (req != null && req.to.equals(prompt.toAddress)
							&& req.sat == prompt.amountSat
							&& req.sweep == prompt.sweep) {
						req.allowMerge = true;
					}
					if (sendStage == STAGE_FORM) {
						sendStage = STAGE_PREPARING;
						showSendProgress(R.string.wallet_preparing_tx);
					}
					viewModel.confirmSendMerge(prompt);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void applyFreezeStyle(TextView t, boolean frozen) {
		t.setText(frozen ? getString(R.string.wallet_coin_frozen)
				: getString(R.string.wallet_coin_freeze));
		t.setTextColor(colorRes(frozen ? R.color.zerion_destructive_text
				: R.color.zerion_accent_text));
	}

	private int colorForHealth(String node) {
		Boolean ok = nodeHealth.get(node);
		if (ok == null) {
			return colorRes(R.color.zerion_text_secondary);
		}
		return colorRes(ok ? R.color.zerion_success_text : R.color.zerion_destructive_text);
	}

	private void showNodesDialog() {
		if (nodeList == null || nodeList.isEmpty()) {
			showNodesWhenLoaded = true;
			viewModel.loadNodes();
			return;
		}
		Context ctx = requireContext();
		LinearLayout container = new LinearLayout(ctx);
		container.setOrientation(LinearLayout.VERTICAL);
		container.setPadding(dp(14), dp(4), dp(14), dp(4));
		nodeDots.clear();
		final java.util.Map<String, TextView> marks = new java.util.HashMap<>();
		final java.util.Map<String, TextView> labels =
				new java.util.HashMap<>();

		for (String node : nodeList) {
			LinearLayout row = new LinearLayout(ctx);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(dp(6), dp(14), dp(6), dp(14));
			TypedValue bg = new TypedValue();
			ctx.getTheme().resolveAttribute(
					android.R.attr.selectableItemBackground, bg, true);
			row.setBackgroundResource(bg.resourceId);
			row.setClickable(true);

			TextView dot = new TextView(ctx);
			dot.setText("●");
			dot.setTextSize(13);
			dot.setTextColor(colorForHealth(node));
			nodeDots.put(node, dot);

			TextView label = new TextView(ctx);
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
					0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
			lp.setMarginStart(dp(12));
			label.setLayoutParams(lp);
			String labelBase = node + "  ·  " + nodeModeLabel(node);
			label.setText(node.equals(VaultViewModel.preferredDefaultNode())
					? labelBase + "  ("
							+ getString(R.string.wallet_node_default) + ")"
					: labelBase);
			label.setTextColor(colorRes(R.color.zerion_text_primary));
			label.setTextSize(14);
			boolean sel = node.equals(selectedNode);
			label.setTypeface(null,
					sel ? android.graphics.Typeface.BOLD
							: android.graphics.Typeface.NORMAL);
			labels.put(node, label);

			TextView mark = new TextView(ctx);
			mark.setText(sel ? "✓" : "");
			mark.setTextSize(16);
			mark.setTextColor(colorRes(R.color.zerion_accent_text));
			marks.put(node, mark);

			row.addView(dot);
			row.addView(label);
			row.addView(mark);

			final String n = node;
			row.setOnClickListener(v -> {
				selectedNode = n;
				viewModel.selectNode(n);
				for (java.util.Map.Entry<String, TextView> e
						: marks.entrySet()) {
					e.getValue().setText(e.getKey().equals(n) ? "✓" : "");
				}
				for (java.util.Map.Entry<String, TextView> e
						: labels.entrySet()) {
					e.getValue().setTypeface(null, e.getKey().equals(n)
							? android.graphics.Typeface.BOLD
							: android.graphics.Typeface.NORMAL);
				}
			});
			row.setOnLongClickListener(v -> {
				if (!n.equals(VaultViewModel.preferredDefaultNode())) {
					viewModel.deleteNode(n);
					toast(getString(R.string.wallet_node_remove));
				}
				return true;
			});
			container.addView(row);
			viewModel.checkNode(node);
		}

		ScrollView sv = new ScrollView(ctx);
		sv.addView(container);
		track(new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.wallet_settings_nodes)
				.setMessage(R.string.wallet_node_hint)
				.setView(sv)
				.setPositiveButton(R.string.wallet_node_add,
						(d, w) -> showAddNodeDialog())
				.setNegativeButton(android.R.string.cancel, null)
				.setOnDismissListener(d -> nodeDots.clear())
				.show());
	}

	private void showAddNodeDialog() {
		Context ctx = requireContext();
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		int p = dp(20);
		box.setPadding(p, dp(8), p, 0);
		TextInputEditText host = field(ctx, box, R.string.wallet_node_host,
				InputType.TYPE_CLASS_TEXT
						| InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		TextInputEditText port = field(ctx, box, R.string.wallet_node_port,
				InputType.TYPE_CLASS_NUMBER);
		track(new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.wallet_node_add)
				.setMessage(R.string.wallet_node_add_hint)
				.setView(box)
				.setPositiveButton(R.string.wallet_node_add, (d, w) -> {
					String h = text(host);
					String pt = text(port);
					if (h.isEmpty() || pt.isEmpty()) {
						toast(getString(R.string.wallet_node_invalid));
						return;
					}
					String node = h + ":" + pt;
					viewModel.addNode(node);
					viewModel.selectNode(node);
					if (isTlsNode(node)) {
						viewModel.captureNodePin(node);
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private boolean isTlsNode(String node) {
		try {
			int i = node.lastIndexOf(':');
			String h = i <= 0 ? node : node.substring(0, i);
			int pt = Integer.parseInt(node.substring(i + 1).trim());
			return com.professor.zerion.android.vault.wallet.btc.ElectrumEndpoint
					.fromUserInput(h, pt, null).tls();
		} catch (Exception e) {
			return false;
		}
	}

	private String nodeModeLabel(String node) {
		try {
			int i = node.lastIndexOf(':');
			String h = i <= 0 ? node : node.substring(0, i);
			int pt = Integer.parseInt(node.substring(i + 1).trim());
			com.professor.zerion.android.vault.wallet.btc.ElectrumEndpoint ep =
					com.professor.zerion.android.vault.wallet.btc.ElectrumEndpoint
							.fromUserInput(h, pt, null);
			if (ep.isOnion()) {
				return getString(R.string.wallet_node_mode_onion);
			}
			if (ep.local) {
				return getString(R.string.wallet_node_mode_local);
			}
			return ep.tls() ? getString(R.string.wallet_node_mode_tls)
					: getString(R.string.wallet_node_mode_plaintext);
		} catch (Exception e) {
			return "";
		}
	}

	private static String groupFingerprint(String fp) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < fp.length(); i += 4) {
			if (i > 0) {
				sb.append(' ');
			}
			sb.append(fp.substring(i, Math.min(i + 4, fp.length())));
		}
		return sb.toString().toUpperCase();
	}

	private void showPinConfirmDialog(String node, String fp,
			boolean caValid) {
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_pin_confirm_title)
				.setMessage(getString(R.string.wallet_pin_confirm_msg, node,
						groupFingerprint(fp)) + "\n\n" + getString(caValid
						? R.string.wallet_pin_confirm_ca_valid
						: R.string.wallet_pin_confirm_self_signed))
				.setPositiveButton(R.string.wallet_pin_confirm_button,
						(d, w) -> {
							viewModel.confirmNodePin(node, fp);
							toast(getString(R.string.wallet_pin_saved));
						})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void showRenameDialog() {
		String id = openWalletId;
		if (id == null) {
			return;
		}
		boolean guarded = openWalletHasPassword(id);
		WalletPasswordScreen screen = guarded
				? WalletPasswordScreen.forWallet(requireContext(),
						WalletCoin.BTC, openWalletTitle(),
						getString(R.string.wallet_rename_title), "",
						R.string.wallet_settings_rename)
				: WalletPasswordScreen.forSection(requireContext(),
						WalletCoin.BTC,
						viewModel.sectionUsesPin(WalletCoin.BTC),
						getString(R.string.wallet_rename_title), "",
						R.string.wallet_settings_rename);
		track(screen.icon(R.drawable.ic_edit)
				.extraField(R.string.uw_wallet_name_hint,
						InputType.TYPE_CLASS_TEXT
								| InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
						openWalletTitle(), true)
				.closeOnSubmit()
				.onSubmit(entry -> {
					if (guarded) {
						viewModel.renameBtcWallet(id, entry.extra,
								entry.password);
					} else {
						viewModel.renameBtcWalletBySection(id, entry.extra,
								entry.password);
					}
					backToList();
				})
				.show().dialog);
	}

	private void showChangePasswordDialog() {
		String id = openWalletId;
		if (id == null) {
			return;
		}
		String name = headerTitle.getText().toString();
		boolean guarded = openWalletHasPassword(id);
		boolean pin = !guarded && viewModel.sectionUsesPin(WalletCoin.BTC);
		WalletSecretText.Kind kind = WalletSecretText.kind(pin);
		track(WalletPasswordScreen.forWallet(requireContext(), WalletCoin.BTC,
				name,
				getString(R.string.wallet_change_pw_title), name,
				R.string.wallet_settings_change_pw)
				.icon(R.drawable.ic_key)
				.emptyError(R.string.uw_password_empty)
				.askCurrent(guarded
						? WalletSecretText.walletCurrent(requireContext(), name)
						: WalletSecretText.sectionCurrent(requireContext(),
								WalletCoin.BTC, kind), guarded
						? WalletSecretText.walletEmpty(requireContext(), name)
						: WalletSecretText.sectionEmpty(requireContext(),
								WalletCoin.BTC, kind), pin)
				.newPassword()
				.closeOnSubmit()
				.onSubmit(entry -> {
					char[] old = entry.current;
					if (old == null) {
						entry.wipe();
						return;
					}
					viewModel.changeBtcWalletPassword(id, name, old,
							entry.password);
					backToList();
				})
				.show().dialog);
	}

	private void showCurrencyPicker() {
		String[] currencies = com.professor.zerion.android.vault.wallet.btc
				.BtcPrice.CURRENCIES;
		int checked = -1;
		for (int i = 0; i < currencies.length; i++) {
			if (currencies[i].equals(fiatCurrency)) {
				checked = i;
				break;
			}
		}
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_settings_currency)
				.setSingleChoiceItems(currencies, checked, (d, which) -> {
					String cur = currencies[which];
					fiatCurrency = cur;
					if (!"BTC".equals(displayUnit)) {
						displayUnit = cur;
					}
					viewModel.saveWalletCurrency(cur);
					renderBalance();
					d.dismiss();
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void showSilentPaymentsDialog() {
		viewModel.loadSp();
		Context ctx = requireContext();
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		int p = dp(20);
		box.setPadding(p, dp(8), p, 0);

		android.widget.Switch spSwitch = new android.widget.Switch(ctx);
		spSwitch.setText(R.string.wallet_sp_enable);
		spSwitch.setChecked(spEnabled);
		spSwitch.setPadding(0, dp(4), 0, dp(4));
		spSwitch.setOnCheckedChangeListener(
				(b, checked) -> viewModel.setSpEnabled(checked));
		box.addView(spSwitch);

		TextView intro = new TextView(ctx);
		intro.setText(spEnabled ? R.string.wallet_sp_intro
				: R.string.wallet_sp_disabled_hint);
		intro.setTextColor(colorRes(R.color.zerion_text_secondary));
		intro.setTextSize(13);
		box.addView(intro);

		TextView addrView = new TextView(ctx);
		addrView.setText(spAddress == null ? "…" : spAddress);
		addrView.setTextIsSelectable(true);
		addrView.setPadding(0, dp(14), 0, dp(6));
		addrView.setTextColor(colorRes(R.color.zerion_text_primary));
		addrView.setTypeface(android.graphics.Typeface.MONOSPACE);
		addrView.setTextSize(12);
		addrView.setOnClickListener(v -> {
			if (spAddress != null) {
				SecureClipboard.copy(ctx, "sp", spAddress);
				toast(getString(R.string.wallet_address_copied));
			}
		});
		box.addView(addrView);

		long bal = spInfo != null ? spInfo[0] : 0;
		int scanned = spInfo != null ? (int) spInfo[2] : 0;
		TextView status = new TextView(ctx);
		String s = getString(R.string.wallet_sp_balance, formatBtc(bal));
		if (scanned > 0) {
			s = s + "\n" + getString(R.string.wallet_sp_scanned, scanned);
		}
		status.setText(s);
		status.setTextColor(colorRes(R.color.zerion_text_secondary));
		status.setPadding(0, dp(10), 0, 0);
		box.addView(status);

		if (bal > 0) {
			TextView move = new TextView(ctx);
			move.setText(R.string.wallet_sp_move);
			move.setTextColor(colorRes(R.color.zerion_accent_text));
			move.setTypeface(move.getTypeface(),
					android.graphics.Typeface.BOLD);
			move.setTextSize(14);
			move.setPadding(0, dp(14), 0, 0);
			move.setOnClickListener(v -> showSpMoveDialog());
			box.addView(move);
		}

		track(new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.wallet_settings_sp)
				.setView(box)
				.setPositiveButton(R.string.wallet_sp_scan, (d, w) -> {
					if (!spEnabled) {
						toast(getString(R.string.wallet_sp_enable_first));
						return;
					}
					viewModel.scanSp();
					toast(getString(R.string.wallet_sp_scanning));
				})
				.setNeutralButton(R.string.wallet_sp_set_oracle,
						(d, w) -> showSpOracleDialog())
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void showSpOracleDialog() {
		Context ctx = requireContext();
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		int p = dp(20);
		box.setPadding(p, dp(8), p, 0);
		TextInputEditText oracle = field(ctx, box, R.string.wallet_sp_oracle_hint,
				InputType.TYPE_CLASS_TEXT
						| InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		oracle.setText(VaultViewModel.DEFAULT_SP_ORACLE);
		TextInputEditText birthday = field(ctx, box,
				R.string.wallet_sp_birthday_hint, InputType.TYPE_CLASS_NUMBER);
		track(new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.wallet_sp_set_oracle)
				.setView(box)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					String url = text(oracle);
					int b = 0;
					try {
						b = Integer.parseInt(text(birthday));
					} catch (Exception ignored) {
					}
					viewModel.saveSpConfig(url, b);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void showSpMoveDialog() {
		Context ctx = requireContext();
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.VERTICAL);
		int p = dp(20);
		box.setPadding(p, dp(8), p, 0);
		TextInputEditText addr = field(ctx, box, R.string.wallet_sp_move_hint,
				InputType.TYPE_CLASS_TEXT
						| InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		track(new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.wallet_sp_move)
				.setView(box)
				.setPositiveButton(R.string.wallet_send_review, (d, w) -> {
					String to = text(addr);
					if (!com.professor.zerion.android.vault.wallet.btc.BtcKeys
							.isValidAddress(to)) {
						toast(getString(R.string.wallet_send_bad_address));
						return;
					}
					double rate = feeOptions != null
							&& feeChoice < feeOptions.length
							? feeOptions[feeChoice] : feeRate;
					viewModel.prepareSpSweep(to, rate);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	private void showSpSweepReviewDialog(
			@Nullable VaultViewModel.SpSweepReview review) {
		if (review == null || !isAdded()) {
			return;
		}
		BtcReview r = btcReview(R.string.wallet_sp_move,
				formatBtc(review.amountSat), fiatAbout(review.amountSat),
				false, review.toAddress,
				formatBtc(review.feeSat) + " (" + review.feeSat + " sat)", null,
				formatBtc(review.amountSat + review.feeSat), "", null);
		TextInputEditText pin = r.pin;
		android.app.Dialog dlg = r.frame.dialog;
		Runnable cancel = () -> {
			viewModel.cancelSpSweep();
			finishSend();
		};
		dlg.setOnCancelListener(d -> cancel.run());
		r.frame.back.setOnClickListener(x -> cancel.run());
		r.frame.secondary.setText(android.R.string.cancel);
		r.frame.secondary.setOnClickListener(x -> cancel.run());
		r.frame.primary.setOnClickListener(x -> {
			if (sendStage != STAGE_REVIEW) {
				return;
			}
			char[] cred = chars(pin);
			if (cred.length == 0) {
				r.til.setError(r.empty);
				return;
			}
			x.setEnabled(false);
			finishSend();
			viewModel.authorizeSpSweep(cred, review.fingerprint);
		});
		sendStage = STAGE_REVIEW;
		swapSendDialog(dlg);
	}

	private void showDetail(boolean detail) {
		listScroll.setVisibility(detail ? View.GONE : View.VISIBLE);
		detailScroll.setVisibility(detail ? View.VISIBLE : View.GONE);
		fabAdd.setVisibility(detail ? View.GONE : View.VISIBLE);
		if (!detail) {
			headerTitle.setText(R.string.wallet_card_title);
		}
	}

	private void backToList() {
		closeKeyScreen();
		closeSwapScreens();
		stopPolling();
		viewModel.closeBtcWallet();
		openWalletId = null;
		receiveAddress = null;
		feeOptions = null;
		feeRequested = false;
		showDetail(false);
		viewModel.loadWallets();
	}

	private void startPolling() {
		stopPolling();
		pollRunnable = new Runnable() {
			@Override
			public void run() {
				if (openWalletId != null) {
					refreshSwapPrices();
					viewModel.pollBtcWallet();
					pollHandler.postDelayed(this, POLL_INTERVAL_MS);
				}
			}
		};
		pollHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS);
	}

	private void stopPolling() {
		if (pollRunnable != null) {
			pollHandler.removeCallbacks(pollRunnable);
			pollRunnable = null;
		}
	}

	@Override
	public void onPause() {
		super.onPause();
		if ((sendStage == STAGE_REVIEW && lastReview != null)
				|| sendStage == STAGE_PREPARING) {
			returnToForm();
		}
		closeSwapReview();
		viewModel.cancelSend();
		viewModel.onPayjoinInterrupted();
		dismissPayjoinProgress();
	}

	@Override
	public void onStart() {
		super.onStart();
		if (!viewModel.walletSessionValid()) {
			leaveSection();
		}
	}

	private void requestSwap() {
		if (!viewModel.walletSessionValid()) {
			leaveSection();
			return;
		}
		if (sendStage != STAGE_NONE || swapQuotePending || swapSending
				|| (swapReview != null && swapReview.isOpen())) {
			toast(getString(R.string.eth_review_busy));
			return;
		}
		swapRequested = true;
		viewModel.loadSwapEthWallets();
	}

	private void observeSwaps() {
		viewModel.getSwapEthTargets().observe(getViewLifecycleOwner(), ev -> {
			List<VaultViewModel.SwapTarget> list = ev == null ? null
					: ev.getIfNotHandled();
			if (list == null || !swapRequested) return;
			swapRequested = false;
			if (list.isEmpty()) {
				toast(getString(R.string.eth_sw9_need_ethereum_wallet));
				return;
			}
			openSwapForm(list);
		});
		swapModel.getDestinations().observe(getViewLifecycleOwner(), d -> {
			EthSwapScreens.Form form = swapForm;
			if (d == null || form == null || !EthSwapScreens.takesList(d, form,
					viewModel.walletSessionValid())) {
				return;
			}
			form.offered(d.assets);
		});
		swapModel.getWalletCheck().observe(getViewLifecycleOwner(), ev -> {
			EthSwapViewModel.WalletCheck r = ev == null ? null
					: ev.getIfNotHandled();
			if (r == null) return;
			EthSwapScreens.Form form = swapForm;
			if (form == null || !form.dialog.isShowing()
					|| !viewModel.walletSessionValid() || !form.walletChecked(r)) {
				swapModel.dropChecked(r.wallet);
			}
		});
		swapModel.getPreviewed().observe(getViewLifecycleOwner(), ev -> {
			EthSwapViewModel.Previewed p = ev == null ? null
					: ev.getIfNotHandled();
			EthSwapScreens.Form form = swapForm;
			if (p != null && form != null && form.dialog.isShowing()
					&& viewModel.walletSessionValid()) {
				form.previewed(p);
			}
		});
		swapModel.getRecords().observe(getViewLifecycleOwner(), answer -> {
			if (!swapHistoryAsked.takes(answer, openWalletId, true,
					isAdded() && viewModel.walletSessionValid())) {
				return;
			}
			List<com.professor.zerion.android.vault.wallet.swap.SwapJournal
					.Record> list = answer.list;
			if (list == null) {
				toast(getString(EthSwapHistory.unreadText(answer.error, true)));
				return;
			}
			EthSwapHistory.Screen open = swapHistory;
			if (open != null && open.dialog.isShowing()) {
				open.show(list);
			} else {
				showSwapHistory(list);
			}
		});
		viewModel.getBtcSwapReview().observe(getViewLifecycleOwner(), ev -> {
			VaultViewModel.BtcSwapReview r = ev == null ? null
					: ev.getIfNotHandled();
			if (r != null) showSwapReview(r);
		});
		viewModel.getBtcSwapOutcome().observe(getViewLifecycleOwner(), ev -> {
			VaultViewModel.BtcSendOutcome o = ev == null ? null
					: ev.getIfNotHandled();
			if (o != null) onSwapOutcome(o);
		});
	}

	private void openSwapForm(List<VaultViewModel.SwapTarget> targets) {
		if (!isAdded() || !viewModel.walletSessionValid()) return;
		EthSwapScreens.Form screen = EthSwapScreens.openBitcoinForm(
				requireContext(), headerTitle.getText().toString(), targets,
				viewModel.swapAvailableSat(),
				new EthSwapScreens.BitcoinFormHost() {
					@Override
					public void quote(String ethWalletId,
							com.professor.zerion.android.vault.wallet.swap
									.SwapAsset to,
							@Nullable String outsideAddress,
							@Nullable com.professor.zerion.android.vault.wallet
									.swap.ThorSwapService.CheckedWallet checked,
							long sat, int tolerance) {
						if (swapQuotePending || swapSending
								|| (swapReview != null && swapReview.isOpen())) {
							toast(getString(R.string.eth_review_busy));
							return;
						}
						swapQuotePending = true;
						viewModel.prepareSwapDeposit(ethWalletId, to,
								outsideAddress, checked, sat, tolerance);
					}

					@Override
					public void scan(com.professor.zerion.android.vault.wallet
							.swap.SwapChain chain) {
						launchSwapScanner(chain);
					}

					@Override
					public void track(android.app.Dialog dialog) {
						VaultWalletFragment.this.track(dialog);
					}

					@Override
					public void caseChecked(com.professor.zerion.android.vault
							.wallet.swap.SwapChain chain, String entered) {
						if (viewModel.walletSessionValid()) {
							swapModel.caseChecked(chain, entered);
						}
					}

					@Override
					public boolean walletPasswordThrottled(String id) {
						return viewModel.walletPasswordThrottled(id);
					}

					@Override
					public long checkWallet(String id, @Nullable char[] password) {
						if (!viewModel.walletSessionValid()) {
							if (password != null) {
								java.util.Arrays.fill(password, '\0');
							}
							return EthSwapScreens.NO_REQUEST;
						}
						return swapModel.checkWallet(id, password);
					}

					@Override
					public void dropChecked(com.professor.zerion.android.vault
							.wallet.swap.ThorSwapService.CheckedWallet wallet) {
						swapModel.dropChecked(wallet);
					}

					@Override
					public long preview(com.professor.zerion.android.vault
							.wallet.swap.ThorAsset from,
							java.math.BigInteger amount,
							com.professor.zerion.android.vault.wallet.swap
									.SwapAsset to) {
						if (!viewModel.walletSessionValid()) {
							return EthSwapScreens.NO_REQUEST;
						}
						return swapModel.preview(new com.professor.zerion
								.android.vault.wallet.swap.ThorSwapService
								.PreviewRequest(EthSwapScreens.listWallet(
								openWalletId, targets), from, amount, to));
					}

					@Override
					public void history() {
						requestSwapHistory();
					}
				});
		screen.values((asset, sat) -> EthSwapScreens.value(sendRates(),
				fiatCurrency, sat));
		screen.prices(swapPrices());
		if (fiatShown && sendRates() == null) viewModel.loadPrice();
		swapTargets = targets;
		swapForm = screen;
		screen.dialog.setOnDismissListener(d -> {
			screen.forget();
			swapModel.dropPreviews();
			if (swapForm == screen) swapForm = null;
		});
		track(screen.dialog).show();
		screen.asked(swapModel.loadDestinations(
				EthSwapScreens.listWallet(openWalletId, targets)));
	}

	@Nullable
	private EthSwapScreens.Prices swapPrices() {
		return EthSwapScreens.bitcoinPrices(sendRates(), fiatCurrency);
	}

	private void refreshSwapPrices() {
		EthSwapScreens.Form form = swapForm;
		if (form != null) form.prices(swapPrices());
	}

	private void requestSwapHistory() {
		String id = openWalletId;
		if (id == null || !viewModel.walletSessionValid()) return;
		swapHistoryAsked.ask(swapModel.loadBitcoinRecords(id));
	}

	private void showSwapHistory(
			List<com.professor.zerion.android.vault.wallet.swap.SwapJournal
					.Record> records) {
		EthSwapHistory.Screen made = EthSwapHistory.open(requireContext(),
				records, new EthSwapHistory.Host() {
					@Override
					public void refresh() {
						String id = openWalletId;
						if (id == null || !viewModel.walletSessionValid()) {
							return;
						}
						swapHistoryAsked.ask(swapModel.refreshBitcoinStatus(id,
								viewModel.btcDepositJournal(id)));
					}

					@Override
					public void track(android.app.Dialog dialog) {
						VaultWalletFragment.this.track(dialog);
					}
				});
		swapHistory = made;
		made.dialog.setOnDismissListener(d -> {
			if (swapHistory != made) return;
			swapHistory = null;
			swapHistoryAsked.drop();
		});
		track(made.dialog).show();
	}

	private void showSwapReview(VaultViewModel.BtcSwapReview r) {
		swapQuotePending = false;
		EthSwapScreens.Form form = swapForm;
		BtcWallet.DepositPlan pending = viewModel.pendingSwapDeposit();
		if (!isAdded() || !viewModel.walletSessionValid() || form == null
				|| !form.dialog.isShowing() || pending == null
				|| !pending.fingerprint.equals(r.fingerprint)
				|| (swapReview != null && swapReview.isOpen())) {
			viewModel.cancelSwapDeposit();
			return;
		}
		EthSwapScreens.Review[] self = new EthSwapScreens.Review[1];
		EthSwapScreens.Review made = EthSwapScreens.openBitcoinReview(
				requireContext(), r, viewModel.sectionUsesPin(WalletCoin.BTC),
				EthSwapScreens.recipientName(r, swapTargets), form.listed(),
				new EthSwapScreens.ReviewHost() {
					@Override
					public void confirm(char[] credential,
							@Nullable char[] walletPassword) {
						if (walletPassword != null) {
							java.util.Arrays.fill(walletPassword, '\0');
						}
						if (swapReview != self[0]) {
							java.util.Arrays.fill(credential, '\0');
							return;
						}
						swapReview = null;
						EthSwapScreens.Form f = swapForm;
						if (f != null) f.dialog.dismiss();
						swapSending = true;
						swapConfirmed = r;
						viewModel.authorizeSwapDeposit(credential, r.fingerprint,
								r.swapFingerprint());
					}

					@Override
					public void cancelled() {
						if (swapReview == self[0]) swapReview = null;
						viewModel.cancelSwapDeposit();
					}
				});
		self[0] = made;
		swapReview = made;
		track(made.dialog).show();
	}

	private void closeSwapReview() {
		EthSwapScreens.Review r = swapReview;
		swapReview = null;
		if (r != null && r.isOpen()) {
			r.close();
			viewModel.cancelSwapDeposit();
		}
	}

	private void closeSwapScreens() {
		swapRequested = false;
		swapQuotePending = false;
		closeSwapReview();
		EthSwapScreens.Form f = swapForm;
		swapForm = null;
		swapScanChain = null;
		swapHistoryAsked.drop();
		if (f != null && f.dialog.isShowing()) f.dialog.dismiss();
		EthSwapHistory.Screen h = swapHistory;
		swapHistory = null;
		if (h != null) h.close();
	}

	private void onSwapOutcome(VaultViewModel.BtcSendOutcome o) {
		swapSending = false;
		VaultViewModel.BtcSwapReview confirmed = swapConfirmed;
		swapConfirmed = null;
		if (!isAdded()) return;
		if (EthSwapScreens.showsResult(o)) {
			track(EthSwapScreens.openResult(requireContext(),
					EthSwapScreens.outcome(requireContext(), o, confirmed,
							EthSwapScreens.keptIn(confirmed, swapTargets),
							System.currentTimeMillis()),
					this::requestSwapHistory).dialog).show();
			return;
		}
		if (o.kind == VaultViewModel.BtcSendOutcome.DENIED) {
			toast(EthSwapScreens.credentialRefused(requireContext(),
					R.string.wallet_asset_bitcoin,
					viewModel.sectionUsesPin(WalletCoin.BTC)));
		} else if (o.message != null) {
			toast(o.message);
		}
		if (!viewModel.walletSessionValid()) leaveSection();
	}

	private void leaveSection() {
		closeSwapScreens();
		if (gate != null) {
			gate.dismiss();
		}
		dismissUnlockScreen();
		finishSend();
		viewModel.resetWalletSession();
		if (isAdded()) {
			showNextFragment(VaultDashboardFragment.newInstance());
		}
	}

	@Override
	public void onSaveInstanceState(Bundle out) {
		super.onSaveInstanceState(out);
		out.putLong(STATE_SEED_ASKED, seedAsked);
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		keyAsked = 0;
		keyAskedWallet = null;
		keyScreen = null;
		if (!requireActivity().isChangingConfigurations()) {
			seedAsked = 0;
			viewModel.forgetSeedReveals();
		}
		closeSwapScreens();
		swapSending = false;
		viewModel.cancelSend();
		viewModel.onPayjoinInterrupted();
		dismissPayjoinProgress();
		dismissPreparing();
		dismissUnlocking();
		dismissUnlockScreen();
		if (gate != null) {
			gate.dismiss();
		}
		finishSend();
		dismissTrackedDialogs();
		txScreens.forget();
		shownHistory = null;
		pendingOpen = null;
		stopPolling();
		viewModel.closeBtcWallet();
	}

	private TextInputEditText field(Context ctx, LinearLayout box, int hint,
			int inputType) {
		TextInputLayout til = new TextInputLayout(ctx);
		TextInputEditText e = new TextInputEditText(til.getContext());
		e.setHint(hint);
		e.setInputType(inputType);
		til.addView(e);
		box.addView(til);
		return e;
	}

	private static String text(TextInputEditText e) {
		return e.getText() == null ? "" : e.getText().toString().trim();
	}

	private static char[] chars(android.widget.EditText e) {
		android.text.Editable ed = e.getText();
		int n = ed == null ? 0 : ed.length();
		char[] out = new char[n];
		if (n > 0) {
			ed.getChars(0, n, out, 0);
		}
		if (ed != null) {
			ed.clear();
		}
		return out;
	}

	private static char[] peekChars(TextInputEditText e) {
		android.text.Editable ed = e.getText();
		int n = ed == null ? 0 : ed.length();
		char[] out = new char[n];
		if (n > 0) {
			ed.getChars(0, n, out, 0);
		}
		return out;
	}

	private static void clearField(TextInputEditText e) {
		android.text.Editable ed = e.getText();
		if (ed != null) ed.clear();
	}

	private void renderBalance() {
		Long sat = viewModel.getBtcBalanceSat().getValue();
		long s = sat == null ? -1L : sat;
		balanceValue.setText(sat == null ? "" : formatBtc(sat));
		if (sat != null) {
			viewModel.noteHomeBalance(VaultViewModel.COIN_BTC,
					formatBtc(sat));
		}
		showFiatLine(balanceFiat, fiatShown,
				com.professor.zerion.android.vault.wallet.btc.FiatDisplay
						.line(s, fiatCurrency, rates));
		updateSyncStatus();
	}

	static void showFiatLine(TextView line, boolean shown, String value) {
		line.setGravity(android.view.Gravity.START);
		if (shown) {
			line.setMaxLines(1);
			line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
			line.setText(value);
		} else {
			line.setMaxLines(4);
			line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13);
			line.setText(R.string.wallet_fiat_off);
		}
	}

	private void applyFiatShown(boolean show) {
		fiatShown = show;
		if (!show) {
			rates = null;
		}
		renderBalance();
		refreshSwapPrices();
	}

	private void saveFiatShown(boolean show) {
		applyFiatShown(show);
		viewModel.saveShowFiat(show);
	}

	private void updateSyncStatus() {
		if (syncStatus == null) {
			return;
		}
		boolean synced = !busyNow
				&& viewModel.getBtcBalanceSat().getValue() != null;
		syncStatus.setVisibility(synced ? View.VISIBLE : View.GONE);
	}

	private void cycleDisplayUnit() {
		if (rates == null) {
			return;
		}
		java.util.List<String> fiats = new java.util.ArrayList<>();
		for (String c : com.professor.zerion.android.vault.wallet.btc
				.BtcPrice.CURRENCIES) {
			if (rates.has(c)) {
				fiats.add(c);
			}
		}
		if (fiats.isEmpty()) {
			return;
		}
		int idx = fiats.indexOf(fiatCurrency);
		fiatCurrency = fiats.get((idx < 0 ? 0 : (idx + 1) % fiats.size()));
		displayUnit = "BTC";
		viewModel.saveWalletCurrency(fiatCurrency);
		renderBalance();
	}

	private String formatBtc(long sat) {
		return BtcAmountText.formatBtc(sat);
	}

	private static String shorten(String s) {
		if (s.length() <= 16) {
			return s;
		}
		return s.substring(0, 10) + "…" + s.substring(s.length() - 6);
	}

	private void toast(String msg) {
		if (!isAdded()) return;
		Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
	}

	private int dp(int value) {
		return Math.round(value * getResources().getDisplayMetrics().density);
	}

	private int colorRes(int res) {
		return androidx.core.content.ContextCompat.getColor(requireContext(), res);
	}

	private int colorAttr(int attr) {
		TypedValue tv = new TypedValue();
		requireContext().getTheme().resolveAttribute(attr, tv, true);
		if (tv.resourceId != 0) {
			return androidx.core.content.ContextCompat.getColor(
					requireContext(), tv.resourceId);
		}
		return tv.data;
	}
}
