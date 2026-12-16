package com.professor.zerion.android.vault.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;


import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.util.UiUtils;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.lifecycle.ViewModelProvider;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class VaultDashboardFragment extends BaseFragment {

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	@Inject
	@com.professor.zerion.android.AppModule.ProfilePrefs
	android.content.SharedPreferences profilePrefs;

	private static final String STATE_WALLET_TARGET = "vt_wallet_target";
	private static final String TARGET_BITCOIN = "bitcoin";
	private static final String TARGET_MONERO = "monero";
	private static final String TARGET_ETHEREUM = "ethereum";
	private static final String TARGET_ADD = "add";
	private static final String TARGET_CREATE_BITCOIN = "create-bitcoin";
	private static final String TARGET_RESTORE_BITCOIN = "restore-bitcoin";
	private static final String TARGET_CREATE_MONERO = "create-monero";
	private static final String TARGET_RESTORE_MONERO = "restore-monero";

	private VaultViewModel viewModel;
	@Nullable
	private WalletSectionGate gate;
	@Nullable
	private android.app.Dialog chooser;
	@Nullable
	private android.app.Dialog addSheet;
	@Nullable
	private String walletTarget;

	private TextView notesCount;
	private TextView imagesCount;
	private TextView docsCount;
	private TextView passwordsCount;
	private TextView autolockChip;
	private View notesCard;
	private View galleryCard;
	private View documentsCard;
	private View passwordsCard;
	private View bookmarksCard;
	private TextView bookmarksCount;
	private android.widget.LinearLayout walletRows;

	public static VaultDashboardFragment newInstance() {
		return new VaultDashboardFragment();
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		View view = inflater.inflate(R.layout.fragment_vault_dashboard, container, false);

		notesCount = view.findViewById(R.id.notes_count);
		imagesCount = view.findViewById(R.id.images_count);
		docsCount = view.findViewById(R.id.docs_count);
		notesCard = view.findViewById(R.id.notes_card);
		galleryCard = view.findViewById(R.id.gallery_card);
		documentsCard = view.findViewById(R.id.documents_card);
		passwordsCard = view.findViewById(R.id.passwords_card);
		passwordsCount = view.findViewById(R.id.vt_passwords_count);
		bookmarksCard = view.findViewById(R.id.bookmarks_card);
		bookmarksCount = view.findViewById(R.id.bookmarks_count);
		autolockChip = view.findViewById(R.id.vt_home_autolock);
		walletRows = view.findViewById(R.id.vh_wallet_rows);
		showWalletRows(VaultHomeWallets.closed());
		if (savedInstanceState != null) {
			walletTarget = savedInstanceState.getString(STATE_WALLET_TARGET);
		}

		return view;
	}

	@Override
	public void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putString(STATE_WALLET_TARGET, walletTarget);
	}

	@Override
	public void onDestroyView() {
		if (chooser != null && chooser.isShowing()) chooser.dismiss();
		chooser = null;
		if (addSheet != null && addSheet.isShowing()) addSheet.dismiss();
		addSheet = null;
		if (gate != null) gate.dismiss();
		super.onDestroyView();
	}

	@Override
	public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(VaultViewModel.class);
		gate = new WalletSectionGate(this, viewModel, coin -> walletGateOpened());
		gate.observe(getViewLifecycleOwner());

		setupClickListeners();
		observeViewModel();

		animateCardsEntrance();
	}

	@Override
	public void onResume() {
		super.onResume();
		checkVaultState();
		showAutolock();
		showWalletRows(viewModel.visibleHomeRows(
				viewModel.getHomeWallets().getValue()));
		viewModel.loadHomeWallets(moneroViewable());
	}

	private java.util.function.Predicate<String> moneroViewable() {
		XmrViewModel xmr;
		try {
			xmr = new ViewModelProvider(requireActivity(), viewModelFactory)
					.get(XmrViewModel.class);
		} catch (RuntimeException e) {
			return id -> false;
		}
		return id -> {
			try {
				return !xmr.needsPasswordToOpen(id);
			} catch (RuntimeException e) {
				return false;
			}
		};
	}

	static String autolockLabel(android.content.res.Resources res,
			int seconds) {
		String span;
		if (seconds < 0) {
			span = res.getString(R.string.pref_lock_timeout_never);
		} else if (seconds < 60) {
			span = res.getQuantityString(R.plurals.duration_seconds, seconds,
					seconds);
		} else {
			int minutes = seconds / 60;
			span = res.getQuantityString(R.plurals.duration_minutes, minutes,
					minutes);
		}
		return res.getString(R.string.vt_home_autolock, span);
	}

	private void showAutolock() {
		int seconds = profilePrefs == null ? 60
				: profilePrefs.getInt("autolock_timeout", 60);
		autolockChip.setText(autolockLabel(getResources(), seconds));
	}

	private void checkVaultState() {
		viewModel.refreshVaultState();
		leaveIfGated(viewModel.getVaultState().getValue());
	}

	private boolean gateCommitted = false;

	public void standDown() {
		gateCommitted = true;
	}

	private void leaveIfGated(
			@Nullable VaultViewModel.VaultState currentState) {
		if (gateCommitted || isRemoving() || !isAdded()) return;
		boolean gated = currentState == VaultViewModel.VaultState.NOT_CREATED
				|| currentState == VaultViewModel.VaultState.LOCKED;
		View root = getView();
		if (root != null) {
			root.setVisibility(gated ? View.INVISIBLE : View.VISIBLE);
		}
		if (!gated) return;
		int containerId = View.NO_ID;
		if (root != null && root.getParent() instanceof android.view.ViewGroup) {
			containerId = ((android.view.ViewGroup) root.getParent()).getId();
		}
		if (containerId == View.NO_ID) return;
		gateCommitted = true;
		if (currentState == VaultViewModel.VaultState.NOT_CREATED) {
			VaultOnboardingFragment f = VaultOnboardingFragment.newInstance();
			UiUtils.showFragment(getParentFragmentManager(), f,
					f.getUniqueTag(), false, containerId);
		} else {
			VaultUnlockFragment f = VaultUnlockFragment.newInstance();
			UiUtils.showFragment(getParentFragmentManager(), f,
					f.getUniqueTag(), false, containerId);
		}
	}

	private void setupClickListeners() {
		notesCard.setOnClickListener(v -> {
			showNextFragment(new VaultListFragment());
		});

		galleryCard.setOnClickListener(v -> {
			showNextFragment(VaultGalleryFragment.newInstance());
		});

		documentsCard.setOnClickListener(v -> {
			showNextFragment(VaultDocumentsFragment.newInstance());
		});

		passwordsCard.setOnClickListener(v -> {
			showNextFragment(VaultPasswordsFragment.newInstance());
		});

		bookmarksCard.setOnClickListener(v -> {
			showNextFragment(VaultBookmarksFragment.newInstance());
		});

		View root = requireView();
		root.findViewById(R.id.vt_home_add).setOnClickListener(
				v -> showAddSheet());
		root.findViewById(R.id.vh_wallets_add).setOnClickListener(
				v -> openWallets(TARGET_ADD));
		viewModel.getHomeWallets().observe(getViewLifecycleOwner(),
				rows -> showWalletRows(viewModel.visibleHomeRows(rows)));
	}

	private void openWallets(String target) {
		if (TARGET_ADD.equals(target)) {
			walletTarget = null;
			showChooser();
			return;
		}
		if (TARGET_ETHEREUM.equals(target)) {
			walletTarget = null;
			showNextFragment(EthWalletFragment.newInstance());
			return;
		}
		openSection(target);
	}

	private void openSection(String target) {
		walletTarget = target;
		if (gate != null) gate.open(coinFor(target));
	}

	static com.professor.zerion.android.vault.wallet.WalletCoin coinFor(
			String target) {
		return TARGET_MONERO.equals(target)
				|| TARGET_CREATE_MONERO.equals(target)
				|| TARGET_RESTORE_MONERO.equals(target)
				? com.professor.zerion.android.vault.wallet.WalletCoin.XMR
				: com.professor.zerion.android.vault.wallet.WalletCoin.BTC;
	}

	private void showWalletRows(java.util.List<VaultHomeWallets.Row> rows) {
		if (walletRows == null) return;
		walletRows.removeAllViews();
		LayoutInflater inflater = LayoutInflater.from(walletRows.getContext());
		long now = System.currentTimeMillis();
		for (VaultHomeWallets.Row row : rows) {
			View v = inflater.inflate(R.layout.vh_row_wallet, walletRows,
					false);
			bindWalletRow(v, row, now);
			bindRowAction(v, targetFor(row.coin), this::openWallets);
			walletRows.addView(v);
		}
	}

	@Nullable
	static String targetFor(
			com.professor.zerion.android.vault.wallet.WalletCoin coin) {
		switch (coin) {
			case BTC:
				return TARGET_BITCOIN;
			case XMR:
				return TARGET_MONERO;
			case ETH:
				return TARGET_ETHEREUM;
			default:
				return null;
		}
	}

	static void bindRowAction(View v, @Nullable String target,
			java.util.function.Consumer<String> open) {
		if (target != null) {
			v.setOnClickListener(x -> open.accept(target));
			return;
		}
		v.setClickable(false);
		v.setLongClickable(false);
		v.setFocusable(false);
		v.setBackground(null);
		View chevron = v.findViewById(R.id.vh_wallet_chevron);
		if (chevron != null) chevron.setVisibility(View.GONE);
	}

	static void bindWalletRow(View v, VaultHomeWallets.Row row, long now) {
		android.content.res.Resources res = v.getResources();
		((TextView) v.findViewById(R.id.vh_wallet_badge)).setText(
				row.coin.getCode());
		((TextView) v.findViewById(R.id.vh_wallet_name)).setText(
				VaultHomeWallets.nameText(res, row));
		((TextView) v.findViewById(R.id.vh_wallet_line)).setText(
				VaultHomeWallets.lineText(res, row, now));
		TextView balance = v.findViewById(R.id.vh_wallet_balance);
		TextView fiat = v.findViewById(R.id.vh_wallet_fiat);
		if (row.showsAmount()) {
			balance.setText(VaultHomeWallets.amountText(row));
			balance.setVisibility(View.VISIBLE);
		} else {
			balance.setText("");
			balance.setVisibility(View.GONE);
		}
		if (row.showsFiat()) {
			fiat.setText(res.getString(R.string.vh_fiat_about,
					VaultHomeWallets.fiatText(row)));
			fiat.setVisibility(View.VISIBLE);
		} else {
			fiat.setText("");
			fiat.setVisibility(View.GONE);
		}
	}

	private void showAddSheet() {
		if (!isAdded()) return;
		if (addSheet != null && addSheet.isShowing()) return;
		addSheet = new com.professor.zerion.android.util.ActionSheet(
				requireContext())
				.title(getString(R.string.vault_add_to_vault_title))
				.action(R.drawable.ic_notes, R.string.vault_add_note,
						() -> showNextFragment(
								SecureNoteFragment.newInstance(null)))
				.action(R.drawable.ic_photo, R.string.vault_add_image,
						() -> showNextFragment(
								VaultGalleryFragment.adding()))
				.action(R.drawable.ic_document, R.string.vault_add_document,
						() -> showNextFragment(
								VaultDocumentsFragment.adding()))
				.action(R.drawable.ic_key, R.string.vault_password_add_action,
						() -> showNextFragment(
								VaultPasswordsFragment.adding()))
				.action(R.drawable.ic_bookmark,
						R.string.vault_bookmark_add_action,
						() -> showNextFragment(
								VaultBookmarksFragment.adding()))
				.action(R.drawable.ic_wallet_24dp, R.string.wallet_add,
						() -> openWallets(TARGET_ADD))
				.show();
	}

	@Nullable
	private Boolean moneroOverTor() {
		try {
			com.professor.zerion.android.vault.wallet.xmr.XmrNodeConfig cfg =
					new ViewModelProvider(requireActivity(), viewModelFactory)
							.get(XmrViewModel.class).getNodeConfig();
			if (cfg == null) return null;
			return cfg.mode != com.professor.zerion.android.vault.wallet.xmr
					.XmrNodeConfig.Mode.DIRECT;
		} catch (RuntimeException e) {
			return null;
		}
	}

	private void showChooser() {
		if (!isAdded()) return;
		if (chooser != null && chooser.isShowing()) return;
		chooser = WalletChooserScreen.create(requireContext(),
				WalletChooserScreen.COIN_BITCOIN, false,
				moneroOverTor(), (coin, restore) -> {
					if (!isAdded()) return;
					if (WalletChooserScreen.COIN_MONERO.equals(coin)) {
						openSection(restore ? TARGET_RESTORE_MONERO
								: TARGET_CREATE_MONERO);
					} else if (WalletChooserScreen.COIN_ETHEREUM.equals(coin)) {
						walletTarget = null;
						showNextFragment(EthWalletFragment.adding(restore));
					} else {
						openSection(restore ? TARGET_RESTORE_BITCOIN
								: TARGET_CREATE_BITCOIN);
					}
				});
		chooser.show();
	}

	private void walletGateOpened() {
		String target = walletTarget;
		walletTarget = null;
		if (TARGET_BITCOIN.equals(target)) {
			showNextFragment(VaultWalletFragment.newInstance());
		} else if (TARGET_MONERO.equals(target)) {
			showNextFragment(XmrWalletFragment.newInstance());
		} else if (TARGET_CREATE_BITCOIN.equals(target)
				|| TARGET_RESTORE_BITCOIN.equals(target)) {
			showNextFragment(VaultWalletFragment.adding(
					TARGET_RESTORE_BITCOIN.equals(target)));
		} else if (TARGET_CREATE_MONERO.equals(target)
				|| TARGET_RESTORE_MONERO.equals(target)) {
			showNextFragment(XmrWalletFragment.adding(
					TARGET_RESTORE_MONERO.equals(target)));
		}
	}

	private void observeViewModel() {
		viewModel.getVaultState().observe(getViewLifecycleOwner(), state -> {
			if (state == VaultViewModel.VaultState.UNLOCKED) {
				viewModel.loadVaultItems();
			} else if (isResumed()) {
				leaveIfGated(state);
			}
		});

		viewModel.getVaultItems().observe(getViewLifecycleOwner(), items -> {
			if (items != null) {
				updateCounts(items);
			}
		});

		viewModel.getBookmarks().observe(getViewLifecycleOwner(), bookmarks -> {
			java.util.List<com.professor.zerion.android.vault.model.VaultItem>
					items = viewModel.getVaultItems().getValue();
			if (items != null) {
				updateCounts(items);
			}
		});

		viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
			if (error != null && !error.isEmpty()) {
				showToast(error);
			}
		});

		viewModel.getWalletError().observe(getViewLifecycleOwner(), ev -> {
			String err = ev == null ? null : ev.getIfNotHandled();
			if (gate != null && gate.isShowing()) return;
			if (err != null && !err.isEmpty()) {
				showToast(err);
			}
		});
	}

	private void updateCounts(java.util.List<com.professor.zerion.android.vault.model.VaultItem> items) {
		int notes = 0, media = 0, docs = 0;

		for (com.professor.zerion.android.vault.model.VaultItem item : items) {
			switch (item.type) {
				case NOTE:
					notes++;
					break;
				case IMAGE:
				case VIDEO:
					media++;
					break;
				case DOCUMENT:
					docs++;
					break;
			}
		}

		java.util.Map<String, String> bookmarks =
				viewModel.getBookmarks().getValue();
		java.util.Set<String> bookmarkIds = bookmarks == null
				? java.util.Collections.<String>emptySet() : bookmarks.keySet();
		int saved = com.professor.zerion.android.vault.util.BookmarkRules
				.bookmarks(items, bookmarkIds).size();
		int passwords = com.professor.zerion.android.vault.util.BookmarkRules
				.passwords(items, bookmarkIds).size();

		notesCount.setText(itemCount(notes));
		imagesCount.setText(itemCount(media));
		docsCount.setText(itemCount(docs));
		passwordsCount.setText(itemCount(passwords));
		bookmarksCount.setText(itemCount(saved));
	}

	private String itemCount(int count) {
		return getResources().getQuantityString(R.plurals.vt_item_count,
				count, count);
	}

	private void showToast(String message) {
		android.widget.Toast.makeText(requireContext(), message,
				android.widget.Toast.LENGTH_SHORT).show();
	}

	private void animateCardsEntrance() {
		notesCard.setAlpha(0f);
		galleryCard.setAlpha(0f);
		documentsCard.setAlpha(0f);
		passwordsCard.setAlpha(0f);
		bookmarksCard.setAlpha(0f);

		int delay = 100;
		animateCard(notesCard, delay);
		animateCard(galleryCard, delay * 2);
		animateCard(documentsCard, delay * 3);
		animateCard(passwordsCard, delay * 4);
		animateCard(bookmarksCard, delay * 5);
	}

	private void animateCard(View card, int delay) {
		card.postDelayed(() -> {
			card.animate()
				.alpha(1f)
				.scaleX(1f)
				.scaleY(1f)
				.setDuration(300)
				.setInterpolator(new android.view.animation.DecelerateInterpolator())
				.start();
		}, delay);

		card.setScaleX(0.9f);
		card.setScaleY(0.9f);
	}

	@Override
	public String getUniqueTag() {
		return "VaultDashboardFragment";
	}
}