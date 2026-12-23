package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.util.ActionSheet;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.inject.Inject;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class EthWalletFragment extends BaseFragment {

	public static final String TAG = "EthWalletFragment";

	static final int PIN_MIN = EthWalletManager.MIN_PIN;
	static final int PASSWORD_MIN = EthWalletManager.MIN_PASSWORD;

	private static final String ARG_START = "eth_start";
	private static final int START_CREATE = 1;
	private static final int START_RESTORE = 2;

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private EthViewModel viewModel;
	private LinearLayout listContainer;
	private TextView emptyView;
	private TextView lockedBanner;
	private int pendingStart;
	private boolean nodesRequested;
	private boolean blockedShown;
	private boolean reuseRequested;
	private boolean backupOffered;
	private int viewGeneration;
	@Nullable
	private Dialog phraseDialog;
	@Nullable
	private Dialog sectionDialog;
	@Nullable
	private Dialog busyDialog;
	private EthInline opening;
	@Nullable
	private WalletPasswordScreen changeScreen;
	@Nullable
	private WalletPasswordScreen openScreen;
	private final WalletOpenRequest openRequest = new WalletOpenRequest();
	@Nullable
	private String phraseAsked;
	private final WalletSecretAsk secretAsk = new WalletSecretAsk();
	@Nullable
	private String askedWalletId;
	private final List<Dialog> trackedDialogs = new ArrayList<>();

	public static EthWalletFragment newInstance() {
		return new EthWalletFragment();
	}

	public static EthWalletFragment adding(boolean restore) {
		EthWalletFragment f = new EthWalletFragment();
		Bundle args = new Bundle();
		args.putInt(ARG_START, restore ? START_RESTORE : START_CREATE);
		f.setArguments(args);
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
		View v = inflater.inflate(R.layout.fragment_eth_list, container, false);
		listContainer = v.findViewById(R.id.eth_wallets_container);
		emptyView = v.findViewById(R.id.eth_wallet_empty);
		lockedBanner = v.findViewById(R.id.eth_list_locked);
		lockedBanner.setOnClickListener(x -> viewModel.refreshSection());
		opening = EthInline.in(v);
		v.findViewById(R.id.eth_list_back).setOnClickListener(
				x -> showNextFragment(VaultDashboardFragment.newInstance()));
		v.findViewById(R.id.eth_list_settings).setOnClickListener(
				x -> showListSettings());
		v.findViewById(R.id.eth_fab_add).setOnClickListener(x -> showChooser());
		Bundle args = getArguments();
		backupOffered = false;
		pendingStart = args == null ? 0 : args.getInt(ARG_START, 0);
		if (args != null) args.remove(ARG_START);
		observe();
		return v;
	}

	@Override
	public void onResume() {
		super.onResume();
		viewModel.refreshSection();
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		dismissBusy();
		dismissChange();
		boolean abandoned = openRequest.checking();
		dismissOpen();
		if (abandoned) viewModel.close();
		phraseAsked = null;
		closeDialogs(null);
		sectionDialog = null;
	}

	private void dismissOpen() {
		openRequest.drop();
		WalletPasswordScreen s = openScreen;
		openScreen = null;
		if (s != null) s.dismiss();
	}

	private void dismissChange() {
		WalletPasswordScreen s = changeScreen;
		changeScreen = null;
		if (s != null) s.dismiss();
	}

	private void closeDialogs(@Nullable Dialog keep) {
		viewGeneration++;
		phraseDialog = null;
		for (Dialog d : new ArrayList<>(trackedDialogs)) {
			if (d == keep) continue;
			try {
				if (d.isShowing()) d.dismiss();
			} catch (RuntimeException ignored) {
			}
			trackedDialogs.remove(d);
		}
	}

	private void observe() {
		viewModel.getSection().observe(getViewLifecycleOwner(),
				this::onSection);
		viewModel.getWallets().observe(getViewLifecycleOwner(), this::render);
		viewModel.getBusy().observe(getViewLifecycleOwner(), busy -> {
			if (busy != null && busy) showBusy();
			else dismissBusy();
		});
		viewModel.getOpening().observe(getViewLifecycleOwner(), on -> {
			WalletPasswordScreen asking = openScreen;
			boolean asked = asking != null && asking.isShowing();
			if (on != null && on && !asked) {
				opening.working(getString(R.string.eth_ux10_opening_wallet));
			} else {
				opening.hide();
			}
		});
		viewModel.getError().observe(getViewLifecycleOwner(), ev -> {
			Integer res = ev == null ? null : ev.getIfNotHandled();
			if (res == null) return;
			WalletPasswordScreen asking = openScreen;
			String text = errorText(res,
					asking != null && asking.isShowing());
			if (asking != null && asking.isShowing()) {
				asking.error(text);
			} else {
				openRequest.drop();
				toast(text);
			}
		});
		viewModel.getCreated().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Created c = ev == null ? null : ev.getIfNotHandled();
			if (c == null) return;
			if (c.phrase != null) {
				if (viewModel.claim(c.phrase)) {
					showPhrase(c.walletId, c.name, c.phrase);
				}
			} else {
				toast(getString(R.string.eth_wallet_added));
			}
		});
		viewModel.getPhrase().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.Phrase p = ev == null ? null : ev.getIfNotHandled();
			if (p == null) return;
			boolean asked = p.walletId.equals(phraseAsked);
			phraseAsked = null;
			if (!asked) {
				viewModel.release(p.words);
				return;
			}
			if (!viewModel.claim(p.words)) return;
			EthViewModel.WalletItem w = item(p.walletId);
			EthViewModel.Backup b = viewModel.pendingBackup();
			String name = w != null ? w.name : b != null
					&& b.walletId.equals(p.walletId) ? b.name : "";
			showPhrase(p.walletId, name, p.words);
		});
		viewModel.getOpened().observe(getViewLifecycleOwner(), ev -> {
			long ticket = viewModel.ticketOf(ev);
			String id = ev == null ? null : ev.getIfNotHandled();
			if (id == null || openRequest.earlier(id, ticket)) return;
			if (openRequest.waitsFor(id)) {
				viewModel.close();
				return;
			}
			EthViewModel.WalletItem w = item(id);
			WalletPasswordScreen asking = openScreen;
			boolean shows = openRequest.takes(id, ticket, w != null,
					w != null && w.hasPassword,
					asking != null && asking.isShowing(),
					id.equals(viewModel.openWalletId()));
			dismissOpen();
			if (!shows || w == null) {
				viewModel.close();
				return;
			}
			showNextFragment(EthWalletDetailFragment.newInstance(id, w.name,
					w.hasPassword));
		});
		viewModel.getBitcoinWallets().observe(getViewLifecycleOwner(), list -> {
			if (!reuseRequested || list == null) return;
			reuseRequested = false;
			chooseBitcoinWallet(list);
		});
		viewModel.getSectionChanged().observe(getViewLifecycleOwner(), ev -> {
			EthViewModel.SectionChange c = ev == null ? null
					: ev.getIfNotHandled();
			if (c != null) changeAnswered(c);
		});
		viewModel.getNodeConfig().observe(getViewLifecycleOwner(), cfg -> {
			if (cfg == null) return;
			boolean blocked = cfg.blocked && !blockedShown;
			if (!nodesRequested && !blocked) return;
			nodesRequested = false;
			if (cfg.blocked) blockedShown = true;
			track(EthNodeSettings.open(requireContext(), cfg,
					nodeHost(viewModel)).dialog).show();
		});
	}

	static EthNodeSettings.Host nodeHost(EthViewModel vm) {
		return new EthNodeSettings.Host() {
			@Override
			public void save(EthEndpointConfig config) {
				vm.saveNodeConfig(config);
			}

			@Override
			public EthEndpointConfig.Health.State state(
					com.professor.zerion.android.vault.wallet.eth.EthEndpoint e) {
				return vm.nodeState(e);
			}

			@Override
			public void check(
					com.professor.zerion.android.vault.wallet.eth.EthEndpoint e,
					java.util.function.Consumer<EthEndpointConfig.Health.State> d) {
				vm.checkNode(e, d);
			}

			@Override
			public Runnable watch(java.util.function.Consumer<
					com.professor.zerion.android.vault.wallet.eth.EthNodeStatus>
					shown) {
				return vm.watchNodes(shown);
			}
		};
	}

	@VisibleForTesting
	void onSection(@Nullable EthViewModel.Section s) {
		if (s == null || !isAdded()) return;
		boolean open = s == EthViewModel.Section.OPEN;
		lockedBanner.setVisibility(open ? View.GONE : View.VISIBLE);
		lockedBanner.setText(s == EthViewModel.Section.THROTTLED
				? R.string.eth_section_throttled : R.string.eth_section_locked);
		if (!open) {
			listContainer.removeAllViews();
			emptyView.setVisibility(View.GONE);
			dismissChange();
			dismissOpen();
			closeDialogs(sectionDialog);
		}
		switch (s) {
			case NEEDS_SETUP:
				showSetupDialog();
				break;
			case LOCKED:
				showUnlockDialog();
				break;
			case THROTTLED:
				break;
			default:
				if (sectionDialog != null && sectionDialog.isShowing()) {
					sectionDialog.dismiss();
				}
				viewModel.loadWallets();
				viewModel.loadNodeConfig();
				int start = pendingStart;
				pendingStart = 0;
				if (start == START_RESTORE) showRestoreDialog();
				else if (start == START_CREATE) chooseSeedSource();
				else offerBackup();
		}
	}

	private void showPhrase(String walletId, String name, char[] words) {
		backupOffered = true;
		int generation = viewGeneration;
		Dialog d = RecoveryPhraseDialog.create(requireContext(), name, words,
				() -> {
					viewModel.release(words);
					if (generation == viewGeneration) {
						viewModel.backupShown(walletId);
					}
				});
		phraseDialog = track(d);
		d.show();
	}

	private void offerBackup() {
		if (backupOffered) return;
		if (phraseDialog != null && phraseDialog.isShowing()) return;
		EthViewModel.Backup b = viewModel.pendingBackup();
		if (b == null) return;
		backupOffered = true;
		track(new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.eth_backup_pending_title)
				.setMessage(getString(R.string.eth_backup_pending_body, b.name))
				.setPositiveButton(R.string.eth_backup_pending_show,
						(d, w) -> askBackupPassword(b))
				.setNegativeButton(R.string.eth_backup_pending_later, null)
				.create()).show();
	}

	private void askBackupPassword(EthViewModel.Backup b) {
		if (!requireOpen()) return;
		track(VaultSecureScreen.guardedPrompt(
				EthPasswordPrompt.forWallet(requireContext(), b.name,
				R.string.eth_backup_pending_title,
				R.string.eth_backup_pending_password, android.R.string.ok,
				pw -> {
					secretAsk.wallet(b.name);
					askedWalletId = b.walletId;
					phraseAsked = b.walletId;
					viewModel.revealPhrase(b.walletId, true, pw);
				}))).show();
	}

	private boolean sectionShowing() {
		return sectionDialog != null && sectionDialog.isShowing();
	}

	@VisibleForTesting
	@Nullable
	static String checkNewCredential(boolean pin, char[] value, char[] again) {
		if (value.length < (pin ? PIN_MIN : PASSWORD_MIN)) return "short";
		if (pin) {
			for (char c : value) {
				if (c < '0' || c > '9') return "digits";
			}
		}
		if (!Arrays.equals(value, again)) return "mismatch";
		return null;
	}

	private void showSetupDialog() {
		if (sectionShowing()) return;
		Context ctx = requireContext();
		WalletPasswordScreen screen = WalletPasswordScreen.open(ctx)
				.pill(getString(R.string.eth_asset_name))
				.title(getString(R.string.eth_section_setup_title))
				.subtitle(getString(R.string.eth_section_setup_body))
				.label(R.string.uw_section_setup_label)
				.newCredential(true)
				.emptyError(R.string.uw_section_empty)
				.button(R.string.uw_section_setup_button);
		screen.onSubmit(entry -> {
			if (entry.current != null) Arrays.fill(entry.current, '\0');
			String problem = checkNewCredential(entry.pin, entry.password,
					entry.password);
			if (problem != null) {
				Arrays.fill(entry.password, '\0');
				screen.error(getString(credentialProblem(problem, entry.pin)));
				return;
			}
			screen.dismiss();
			viewModel.setupSection(entry.pin, entry.password);
		});
		sectionDialog = track(screen.dialog);
		screen.show();
	}

	@StringRes
	static int credentialProblem(String problem, boolean pin) {
		switch (problem) {
			case "short":
				return pin ? R.string.eth_section_pin_short
						: R.string.eth_section_password_short;
			case "digits":
				return R.string.eth_section_pin_digits;
			default:
				return R.string.uw_mismatch;
		}
	}

	private void showUnlockDialog() {
		if (sectionShowing()) return;
		Dialog dlg = EthPasswordPrompt.unlock(requireContext(),
				viewModel.credentialIsPin(), value -> {
					secretAsk.section();
					viewModel.unlockSection(value);
				});
		sectionDialog = track(dlg);
		dlg.show();
	}

	@VisibleForTesting
	void openWallet(EthViewModel.WalletItem w) {
		if (!requireOpen()) return;
		dismissOpen();
		if (!w.hasPassword) {
			openRequest.ask(w.id, false);
			openRequest.submitted(viewModel.open(w.id, null));
			return;
		}
		WalletPasswordScreen screen = WalletPasswordScreen.forWallet(
				requireContext(), WalletCoin.ETH, w.name, w.name,
				getString(R.string.uw_wallet_open_subtitle),
				R.string.uw_wallet_open);
		screen.onClose(() -> {
			if (openScreen == screen) {
				openScreen = null;
				if (openRequest.promptClosed(w.id)) viewModel.close();
			}
		}).onSubmit(entry -> {
			secretAsk.wallet(w.name);
			askedWalletId = w.id;
			openRequest.submitted(viewModel.open(w.id, entry.password));
		});
		openRequest.ask(w.id, true);
		openScreen = screen;
		track(screen.dialog);
		screen.show();
	}

	@VisibleForTesting
	@Nullable
	WalletPasswordScreen openScreen() {
		return openScreen;
	}

	private boolean requireOpen() {
		if (viewModel.sectionOpen()) return true;
		viewModel.refreshSection();
		return false;
	}

	private void openNodeSettings() {
		if (!requireOpen()) return;
		nodesRequested = true;
		viewModel.loadNodeConfig();
	}

	@VisibleForTesting
	void showListSettings() {
		if (!requireOpen()) return;
		track(new ActionSheet(requireContext())
				.title(getString(R.string.wallet_settings_title))
				.action(R.drawable.ic_wifi_tethering, R.string.eth_nodes_title,
						this::openNodeSettings)
				.action(R.drawable.ic_key, R.string.uw_section_change_action,
						this::showChangeScreen)
				.create()).show();
	}

	@VisibleForTesting
	void showChangeScreen() {
		if (!requireOpen()) return;
		dismissChange();
		WalletPasswordScreen screen = WalletSectionGate.changeScreen(
				requireContext(), WalletCoin.ETH, "",
				viewModel.credentialIsPin());
		screen.onClose(() -> {
			if (changeScreen == screen) changeScreen = null;
		}).onSubmit(entry -> {
			char[] current = entry.current;
			if (current == null) {
				entry.wipe();
				return;
			}
			String problem = checkNewCredential(entry.pin, entry.password,
					entry.password);
			if (problem != null) {
				entry.wipe();
				screen.error(getString(credentialProblem(problem, entry.pin)));
				return;
			}
			viewModel.changeSection(current, entry.pin, entry.password);
		});
		changeScreen = screen;
		track(screen.dialog);
		screen.show();
	}

	@VisibleForTesting
	@Nullable
	WalletPasswordScreen changeScreen() {
		return changeScreen;
	}

	private String errorText(@StringRes int res, boolean named) {
		if (res != R.string.eth_error_wrong_password
				&& res != R.string.wallet_wrong_password) {
			secretAsk.forget();
			return getString(res);
		}
		boolean sectionThrottled = viewModel.getSection().getValue()
				== EthViewModel.Section.THROTTLED;
		boolean walletThrottled =
				viewModel.walletPasswordThrottled(askedWalletId);
		String wrong = named
				? secretAsk.wrong(requireContext(), WalletCoin.ETH,
						viewModel.credentialIsPin(), sectionThrottled,
						walletThrottled)
				: secretAsk.wrongUnnamed(requireContext(), WalletCoin.ETH,
						viewModel.credentialIsPin(), sectionThrottled,
						walletThrottled);
		if (wrong != null) return wrong;
		return getString(walletThrottled ? R.string.wallet_auth_too_many
				: res);
	}

	private void changeAnswered(EthViewModel.SectionChange c) {
		WalletPasswordScreen s = changeScreen;
		if (c.outcome == EthViewModel.SectionChange.REFUSED && s != null
				&& s.isShowing()) {
			s.error(c.message == R.string.uw_section_wrong
					? WalletSecretText.sectionWrong(requireContext(),
							WalletCoin.ETH, viewModel.credentialIsPin())
					: getString(c.message));
			return;
		}
		if (c.outcome != EthViewModel.SectionChange.REFUSED) dismissChange();
		toast(getString(c.message));
	}

	private void showChooser() {
		if (!requireOpen()) return;
		List<EthViewModel.WalletItem> known = viewModel.getWallets().getValue();
		track(WalletChooserScreen.create(requireContext(),
				WalletChooserScreen.COIN_ETHEREUM,
				known != null && known.isEmpty(), null, (coin, restore) -> {
					if (!isAdded()) return;
					if (WalletChooserScreen.COIN_BITCOIN.equals(coin)) {
						showNextFragment(VaultWalletFragment.adding(restore));
					} else if (WalletChooserScreen.COIN_MONERO.equals(coin)) {
						showNextFragment(XmrWalletFragment.adding(restore));
					} else if (restore) {
						showRestoreDialog();
					} else {
						chooseSeedSource();
					}
				})).show();
	}

	private void chooseSeedSource() {
		if (!requireOpen()) return;
		track(new ActionSheet(requireContext())
				.title(getString(R.string.eth_seed_title))
				.subtitle(getString(R.string.eth_seed_subtitle))
				.action(R.drawable.ic_key, R.string.eth_seed_new,
						this::showCreateScreen)
				.action(R.drawable.ic_wallet_24dp, R.string.eth_seed_reuse,
						() -> {
							reuseRequested = true;
							viewModel.loadBitcoinWallets();
						})
				.create()).show();
	}

	private void showCreateScreen() {
		WalletCreateScreen screen = WalletCreateScreen.open(requireContext(),
				R.string.eth_asset_name, R.string.eth_create_info);
		screen.create.setOnClickListener(x -> {
			char[] p1 = EthSendReviewDialog.chars(screen.password);
			char[] p2 = EthSendReviewDialog.chars(screen.confirm);
			String nm = text(screen.name);
			boolean ok = !nm.isEmpty() && p1.length > 0 && Arrays.equals(p1, p2);
			Arrays.fill(p2, '\0');
			if (!ok) {
				Arrays.fill(p1, '\0');
				toast(getString(R.string.eth_create_invalid));
				return;
			}
			if (com.professor.zerion.android.vault.wallet.WalletStore
					.passwordTooShort(p1)) {
				Arrays.fill(p1, '\0');
				toast(getString(R.string.uw_too_short_password));
				return;
			}
			screen.dialog.dismiss();
			viewModel.createNew(nm, p1);
		});
		track(screen.dialog).show();
	}

	private void showRestoreDialog() {
		if (!requireOpen()) return;
		Context ctx = requireContext();
		LinearLayout box = column();
		EditText name = field(box, new TextInputLayout(ctx),
				R.string.wallet_name_hint, false);
		EditText phrase = field(box, new TextInputLayout(ctx),
				R.string.eth_restore_phrase_hint, false);
		phrase.setMinLines(3);
		phrase.setMaxLines(8);
		IncognitoInputHelper.configureSecretPhraseField(phrase);
		TextInputLayout dateLayout = new TextInputLayout(ctx);
		EditText date = startDateField(box, dateLayout);
		EditText pw = field(box, new TextInputLayout(ctx),
				R.string.wallet_password_prompt, true);
		EditText again = field(box, new TextInputLayout(ctx),
				R.string.uw_confirm_hint, true);
		AlertDialog dlg = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_restore_title)
				.setView(scroll(box))
				.setPositiveButton(R.string.eth_restore_ok, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(x -> {
					Long from;
					try {
						from = EthText.parseStartDate(text(date));
					} catch (IllegalArgumentException e) {
						dateLayout.setError(getString(
								R.string.eth_start_date_invalid));
						return;
					}
					String nm = text(name);
					char[] words = EthSendReviewDialog.chars(phrase);
					char[] p1 = EthSendReviewDialog.chars(pw);
					char[] p2 = EthSendReviewDialog.chars(again);
					boolean ok = !nm.isEmpty() && words.length > 0
							&& p1.length > 0 && Arrays.equals(p1, p2);
					Arrays.fill(p2, '\0');
					if (!ok) {
						Arrays.fill(words, '\0');
						Arrays.fill(p1, '\0');
						toast(getString(R.string.eth_restore_invalid));
						return;
					}
					if (com.professor.zerion.android.vault.wallet.WalletStore
							.passwordTooShort(p1)) {
						Arrays.fill(words, '\0');
						Arrays.fill(p1, '\0');
						toast(getString(R.string.uw_too_short_password));
						return;
					}
					dlg.dismiss();
					viewModel.restore(nm, words, p1, from);
				}));
		dlg.setOnDismissListener(d -> {
			clear(phrase);
			clear(pw);
			clear(again);
		});
		track(dlg).show();
	}

	private void chooseBitcoinWallet(List<WalletRecord> list) {
		if (list.isEmpty()) {
			toast(getString(R.string.eth_reuse_none));
			return;
		}
		ActionSheet sheet = new ActionSheet(requireContext())
				.title(getString(R.string.eth_reuse_pick));
		for (WalletRecord r : list) {
			sheet.action(R.drawable.ic_wallet_24dp, r.name,
					() -> showReuseDialog(r));
		}
		track(sheet.create()).show();
	}

	private void showReuseDialog(WalletRecord btc) {
		if (!requireOpen()) return;
		Context ctx = requireContext();
		LinearLayout box = column();
		TextView warning = new TextView(ctx);
		warning.setText(getString(R.string.eth_reuse_warning, btc.name));
		warning.setTextAppearance(R.style.TextAppearance_Zerion_Body);
		box.addView(warning);
		MaterialCheckBox understood = new MaterialCheckBox(ctx);
		understood.setText(R.string.eth_reuse_understood);
		understood.setMinHeight(dp(48));
		box.addView(understood);
		TextInputLayout btcCredLayout = new TextInputLayout(ctx);
		EditText btcCred = field(box, btcCredLayout,
				R.string.eth_reuse_btc_credential, true);
		EditText btcPw = null;
		if (btc.hasPassword) {
			btcPw = field(box, new TextInputLayout(ctx),
					WalletSecretText.walletOf(ctx, WalletCoin.BTC, btc.name),
					true);
		}
		EditText name = field(box, new TextInputLayout(ctx),
				R.string.wallet_name_hint, false);
		TextInputLayout dateLayout = new TextInputLayout(ctx);
		EditText date = startDateField(box, dateLayout);
		EditText pw = field(box, new TextInputLayout(ctx),
				R.string.wallet_password_prompt, true);
		EditText again = field(box, new TextInputLayout(ctx),
				R.string.uw_confirm_hint, true);
		EditText btcPwField = btcPw;
		AlertDialog dlg = new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.eth_reuse_title)
				.setView(scroll(box))
				.setPositiveButton(R.string.eth_reuse_ok, null)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE)
				.setOnClickListener(x -> {
					if (!understood.isChecked()) {
						toast(getString(R.string.eth_reuse_tick));
						return;
					}
					Long from;
					try {
						from = EthText.parseStartDate(text(date));
					} catch (IllegalArgumentException e) {
						dateLayout.setError(getString(
								R.string.eth_start_date_invalid));
						return;
					}
					String nm = text(name);
					char[] cred = EthSendReviewDialog.chars(btcCred);
					char[] bp = btcPwField == null ? null
							: EthSendReviewDialog.chars(btcPwField);
					char[] p1 = EthSendReviewDialog.chars(pw);
					char[] p2 = EthSendReviewDialog.chars(again);
					boolean ok = !nm.isEmpty() && cred.length > 0
							&& (bp == null || bp.length > 0)
							&& p1.length > 0 && Arrays.equals(p1, p2);
					Arrays.fill(p2, '\0');
					if (!ok) {
						Arrays.fill(cred, '\0');
						if (bp != null) Arrays.fill(bp, '\0');
						Arrays.fill(p1, '\0');
						toast(getString(R.string.eth_reuse_invalid));
						return;
					}
					if (com.professor.zerion.android.vault.wallet.WalletStore
							.passwordTooShort(p1)) {
						Arrays.fill(cred, '\0');
						if (bp != null) Arrays.fill(bp, '\0');
						Arrays.fill(p1, '\0');
						toast(getString(R.string.uw_too_short_password));
						return;
					}
					dlg.dismiss();
					secretAsk.forget();
					askedWalletId = btc.id;
					viewModel.reuseBitcoin(btc.id, cred, bp, nm, p1, from);
				}));
		dlg.setOnDismissListener(d -> {
			clear(btcCred);
			if (btcPwField != null) clear(btcPwField);
			clear(pw);
			clear(again);
		});
		track(dlg).show();
	}

	private EditText startDateField(LinearLayout box, TextInputLayout til) {
		TextView note = new TextView(requireContext());
		note.setText(R.string.eth_start_date_note);
		note.setTextAppearance(R.style.TextAppearance_Zerion_BodySmall);
		note.setPadding(0, dp(8), 0, 0);
		box.addView(note);
		EditText date = field(box, til, R.string.eth_start_date_hint, false);
		date.setInputType(InputType.TYPE_CLASS_DATETIME
				| InputType.TYPE_DATETIME_VARIATION_DATE);
		return date;
	}

	@Nullable
	private EthViewModel.WalletItem item(String id) {
		List<EthViewModel.WalletItem> ws = viewModel.getWallets().getValue();
		if (ws != null) {
			for (EthViewModel.WalletItem w : ws) {
				if (w.id.equals(id)) return w;
			}
		}
		return null;
	}

	private void render(@Nullable List<EthViewModel.WalletItem> wallets) {
		listContainer.removeAllViews();
		if (!viewModel.sectionOpen()) {
			emptyView.setVisibility(View.GONE);
			return;
		}
		if (wallets == null || wallets.isEmpty()) {
			emptyView.setVisibility(View.VISIBLE);
			return;
		}
		emptyView.setVisibility(View.GONE);
		LayoutInflater inf = LayoutInflater.from(requireContext());
		for (EthViewModel.WalletItem w : wallets) {
			View row = inf.inflate(R.layout.item_vault_wallet, listContainer,
					false);
			((TextView) row.findViewById(R.id.wallet_row_name)).setText(w.name);
			((TextView) row.findViewById(R.id.wallet_row_coin))
					.setText(R.string.eth_asset_name);
			row.setOnClickListener(x -> openWallet(w));
			listContainer.addView(row);
		}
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
		trackedDialogs.removeIf(old -> !old.isShowing());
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

	private ScrollView scroll(View content) {
		ScrollView s = new ScrollView(requireContext());
		s.addView(content);
		return s;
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

	private static String text(EditText e) {
		return e.getText() == null ? "" : e.getText().toString().trim();
	}

	private static void clear(EditText e) {
		if (e.getText() != null) e.getText().clear();
	}

	private int dp(int v) {
		return Math.round(v * getResources().getDisplayMetrics().density);
	}

	private void toast(String s) {
		if (isAdded()) Toast.makeText(requireContext(), s, Toast.LENGTH_SHORT)
				.show();
	}
}
