package com.professor.zerion.android.navdrawer;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.annotation.SuppressLint;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;

import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.badge.BadgeUtils;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import org.zerionproject.core.api.lifecycle.LifecycleManager;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.accessibility.Announcer;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.chat.ChatsFragment;
import com.professor.zerion.android.contact.add.remote.AddContactActivity;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.fragment.BaseFragment.BaseFragmentListener;
import com.professor.zerion.android.homelist.HomeList;
import com.professor.zerion.android.logout.SignOutFragment;
import com.professor.zerion.android.grouptr.GroupTrCreateActivity;
import com.professor.zerion.android.grouptr.GroupTrListFragment;
import com.professor.zerion.android.grouptr.GroupTrListFragment;
import com.professor.zerion.android.settings.SettingsActivity;
import com.professor.zerion.android.donation.DonationManager;
import com.professor.zerion.android.util.ActionSheet;
import com.professor.zerion.android.util.UiUtils;
import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.ui.VaultDashboardFragment;
import com.professor.zerion.android.vault.ui.VaultOnboardingFragment;
import com.professor.zerion.android.vault.ui.VaultScreenProtection;
import com.professor.zerion.android.vault.ui.VaultUnlockFragment;
import com.professor.zerion.android.view.AuthorView;
import com.professor.zerion.android.widget.DonationDialogFragment;
import com.google.android.material.imageview.ShapeableImageView;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static androidx.lifecycle.Lifecycle.State.STARTED;
import static org.zerionproject.core.api.lifecycle.LifecycleManager.LifecycleState.RUNNING;
import static com.professor.zerion.android.activity.RequestCodes.REQUEST_PASSWORD;
import static com.professor.zerion.android.navdrawer.IntentRouter.handleExternalIntent;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class NavDrawerActivity extends ZerionActivity implements
		BaseFragmentListener {

	public static Uri CONTACT_URI =
			Uri.parse("zerion-content://contacts");
	public static Uri GROUP_URI =
			Uri.parse("zerion-content://groups");
	public static Uri CONTACT_ADDED_URI =
			Uri.parse("zerion-content://contact-added");
	public static Uri CONTACT_REQUEST_URI =
			Uri.parse("zerion-content://contact-requests");

	static final int TAB_CONTACTS = 0;
	static final int TAB_GROUPS = 1;
	static final int TAB_CHANNELS = 2;
	static final int TAB_VAULT = 3;
	static final String STATE_TAB = "currentTab";
	private static final int COMPACT_BAR_DP = 48;
	private static final int COMPACT_TAB_TOP_DP = 4;
	private static final int COMPACT_TAB_BOTTOM_DP = 2;
	private static final int COMPACT_BAR_INSET_DP = 4;

	private NavDrawerViewModel navDrawerViewModel;
	private ConnectionStatusViewModel connectionStatus;
	private HelperTransportsViewModel helperTransports;
	@Nullable
	private ConnectionChip.State chipState;
	@Nullable
	private ConnectionChip.State boundChipState;
	private boolean boundCompact = false;
	private final Announcer chipAnnouncer =
			new Announcer(Announcer.SETTLE_MS);

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	@Inject
	LifecycleManager lifecycleManager;

	@Inject
	VaultManager vaultManager;

	@Inject
	@com.professor.zerion.android.AppModule.ProfilePrefs
	android.content.SharedPreferences profilePrefs;

	@Inject
	DonationManager donationManager;

	@Inject
	@AppModule.UiPrefs
	android.content.SharedPreferences uiPrefs;

	@Inject
	@org.zerionproject.core.api.lifecycle.IoExecutor
	java.util.concurrent.Executor ioExecutor;

	@Inject
	com.professor.zerion.android.update.UpdateChecker updateChecker;

	private MaterialCardView profileIcon;
	private ShapeableImageView profileAvatar;
	private TextView toolbarTitle;
	private MaterialButton connectionChip;
	private ImageButton vaultSettingsButton;
	private ImageButton vaultBackButton;
	private ImageButton lockButton;
	private View bottomScrim;
	private TabLabel tabContacts;
	private TabLabel tabGroupChats;
	private TabLabel tabChannels;
	private TabLabel tabVault;
	private BadgeDrawable badgeContacts;
	private BadgeDrawable badgeGroups;
	private BadgeDrawable badgeChannels;
	private FloatingActionButton fabCompose;
	private View bottomNavigation;
	private ImageButton searchButton;
	private TextView countLine;
	private View searchBar;
	private android.widget.EditText searchField;
	@Nullable
	private HomeList shownList;

	private int currentTab = TAB_CONTACTS;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
		ViewModelProvider provider =
				new ViewModelProvider(this, viewModelFactory);
		navDrawerViewModel = provider.get(NavDrawerViewModel.class);
		connectionStatus = provider.get(ConnectionStatusViewModel.class);
		helperTransports = provider.get(HelperTransportsViewModel.class);
	}

	@Override
	protected boolean forceScreenshotProtection() {
		return VaultScreenProtection.required(getSupportFragmentManager(),
				profilePrefs);
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		com.professor.zerion.android.util.SafeIntents
				.dropUnreadableExtras(getIntent());
		super.onCreate(state);
		getWindow().setFlags(
				android.view.WindowManager.LayoutParams.FLAG_SECURE,
				android.view.WindowManager.LayoutParams.FLAG_SECURE);
		VaultScreenProtection.install(this, profilePrefs, () ->
				securityManager.applyScreenshotProtection(this,
						forceScreenshotProtection()));
		setContentView(R.layout.activity_nav_drawer);

		ZerionApplication app = (ZerionApplication) getApplication();
		navDrawerViewModel.shouldAskForDozeWhitelisting().observe(this, ask -> {
			if (ask) showDozeDialog(R.string.dnkm_doze_intro);
		});
		navDrawerViewModel.getOwnIdentityInfo().observe(this, identityInfo -> {
			if (identityInfo != null) {
				AuthorView.setAvatar(profileAvatar,
						identityInfo.getLocalAuthor().getId(),
						identityInfo.getAuthorInfo());
			}
		});

		initializeViews();
		setupClickListeners();
		setupUnreadBadges();
		setupConnectionChip();

		lockManager.isLockable().observe(this, this::setLockMenuItemVisible);

		boolean signingOut =
				lifecycleManager.getLifecycleState().isAfter(RUNNING);
		if (signingOut) {
			showSignOutFragment();
		}
		if (state == null) {
			switchTab(TAB_CONTACTS, true);
			onNewIntent(getIntent());
		} else {
			currentTab = restoredTab(state);
			toolbarTitle.setText(titleFor(currentTab));
			updateTabUI();
			if (!signingOut) {
				androidx.fragment.app.Fragment shown =
						getSupportFragmentManager()
								.findFragmentById(R.id.fragmentContainer);
				if (shown instanceof BaseFragment) {
					updateFabVisibilityForFragment((BaseFragment) shown);
				}
				applyBottomNavForFragment(shown);
			}
		}
		maybeShowPostUpdateNotice();
		com.professor.zerion.android.torstart.TorStartScreen
				.showAfterNewAccount(this, connectionStatus.getState().getValue());
		helperTransports.getPrompt().observe(this,
				this::maybeShowHelperTransportsPrompt);
		updateChecker.getPopup().observe(this, announcement -> {
			if (announcement == null) return;
			updateChecker.popupShown(announcement);
			com.professor.zerion.android.update.UpdateDialogs.showAvailable(
					this, announcement, updateChecker.installedVersionName());
		});
	}

	private void maybeShowPostUpdateNotice() {
		if (!uiPrefs.getBoolean(
				AppModule.PREF_POST_UPDATE_NOTICE_PENDING, false)) {
			return;
		}
		getWindow().getDecorView().postDelayed(() -> {
			if (isFinishing() || isDestroyed()) return;
			if (!getLifecycle().getCurrentState().isAtLeast(
					androidx.lifecycle.Lifecycle.State.RESUMED)) return;
			new SecureAlertDialogBuilder(this)
					.setTitle(R.string.post_update_notice_title)
					.setMessage(R.string.post_update_notice_message)
					.setCancelable(false)
					.setPositiveButton(
							R.string.post_update_notice_open_settings,
							(d, w) -> {
								clearPostUpdateNotice();
								openSettings();
							})
					.setNegativeButton(R.string.got_it,
							(d, w) -> clearPostUpdateNotice())
					.show();
		}, 900);
	}

	private void maybeShowHelperTransportsPrompt(@Nullable String country) {
		if (isFinishing() || isDestroyed()) return;
		androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
		if (fm.isStateSaved()) return;
		androidx.fragment.app.Fragment shown =
				fm.findFragmentByTag(HelperTransportsDialogFragment.TAG);
		if (country == null) {
			if (shown instanceof HelperTransportsDialogFragment) {
				((HelperTransportsDialogFragment) shown)
						.dismissAllowingStateLoss();
			}
			return;
		}
		if (shown != null) return;
		HelperTransportsDialogFragment.newInstance(country)
				.show(fm, HelperTransportsDialogFragment.TAG);
	}

	void answerHelperTransports(String country, boolean use) {
		helperTransports.answer(country, use);
	}

	private void clearPostUpdateNotice() {
		uiPrefs.edit().putBoolean(
				AppModule.PREF_POST_UPDATE_NOTICE_PENDING, false).apply();
	}

	private void initializeViews() {
		profileIcon = findViewById(R.id.profileIcon);
		profileAvatar = findViewById(R.id.profileAvatar);
		toolbarTitle = findViewById(R.id.toolbarTitle);
		connectionChip = findViewById(R.id.connectionChip);
		vaultSettingsButton = findViewById(R.id.vaultSettingsButton);
		vaultBackButton = findViewById(R.id.vaultBackButton);
		lockButton = findViewById(R.id.lockButton);
		bottomScrim = findViewById(R.id.bottomScrim);
		int ground = UiUtils.resolveColorAttribute(this,
				R.attr.zerionColorBackground);
		bottomScrim.setBackground(new GradientDrawable(
				GradientDrawable.Orientation.BOTTOM_TOP,
				new int[] {ground, ground, ground & 0x00FFFFFF}));
		tabContacts = findViewById(R.id.tabContacts);
		tabGroupChats = findViewById(R.id.tabGroupChats);
		tabChannels = findViewById(R.id.tabChannels);
		tabVault = findViewById(R.id.tabVault);
		fabCompose = findViewById(R.id.fabCompose);
		searchButton = findViewById(R.id.hmSearchButton);
		findViewById(R.id.hmJoinButton).setOnClickListener(v -> {
			com.professor.zerion.android.channel.ChannelListFragment f =
					shownChannelList();
			if (f != null) f.showJoinDialog();
		});
		countLine = findViewById(R.id.hmCountLine);
		searchBar = findViewById(R.id.hmSearchBar);
		searchField = findViewById(R.id.hmSearchField);
		searchField.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(android.text.Editable s) {
				HomeList list = shownList;
				if (list != null) list.setNameFilter(s.toString());
			}
		});

		bottomNavigation = findViewById(R.id.bottomNavigation);
		if (bottomNavigation != null) {
			sizeBottomNavigation(bottomNavigation,
					com.professor.zerion.android.settings.ChatPreferences
							.getNavBarHeightDp(this),
					com.professor.zerion.android.settings.ChatPreferences
							.getNavBarTextSizeSp(this),
					tabContacts, tabGroupChats, tabChannels, tabVault);
		}

		getSupportFragmentManager().addOnBackStackChangedListener(() ->
				applyBottomNavForFragment(getSupportFragmentManager()
						.findFragmentById(R.id.fragmentContainer)));
		bottomNavigation.addOnLayoutChangeListener(
				(v, l, t, r, b, ol, ot, or, ob) -> {
					if (b - t != ob - ot) {
						v.post(() -> fitContentAboveBar(
								getSupportFragmentManager().findFragmentById(
										R.id.fragmentContainer)));
					}
				});
		getSupportFragmentManager().registerFragmentLifecycleCallbacks(
				new FragmentManager.FragmentLifecycleCallbacks() {
					@Override
					public void onFragmentResumed(FragmentManager fm,
							androidx.fragment.app.Fragment f) {
						if (f.getId() == R.id.fragmentContainer) {
							applyBottomNavForFragment(f);
						}
					}

					@Override
					public void onFragmentViewCreated(FragmentManager fm,
							androidx.fragment.app.Fragment f, View v,
							@Nullable Bundle savedInstanceState) {
						if (f.getId() == R.id.fragmentContainer) {
							attachHomeList(HomeList.of(v));
						}
					}

					@Override
					public void onFragmentViewDestroyed(FragmentManager fm,
							androidx.fragment.app.Fragment f) {
						HomeList list = shownList;
						if (list != null && f.getId() == R.id.fragmentContainer
								&& list == HomeList.of(f.getView())) {
							attachHomeList(null);
						}
					}
				}, false);
	}

	private void attachHomeList(@Nullable HomeList list) {
		HomeList old = shownList;
		if (old != null && old != list) old.onContentChanged(null);
		shownList = list;
		if (list != null) {
			list.setNameFilter(searchBar.getVisibility() == VISIBLE
					? searchField.getText().toString() : "");
			list.onContentChanged(this::showCountLine);
		}
		showCountLine();
	}

	private void showCountLine() {
		HomeList list = shownList;
		countLine.setText(list == null ? "" : HomeCountLine.text(
				getResources(), currentTab, list.getItems()));
	}

	private void openSearch() {
		if (searchBar.getVisibility() == VISIBLE) {
			closeSearch();
			return;
		}
		searchBar.setVisibility(VISIBLE);
		searchField.requestFocus();
		UiUtils.showSoftKeyboard(searchField);
	}

	private void closeSearch() {
		if (searchBar.getVisibility() != VISIBLE) return;
		UiUtils.hideSoftKeyboard(searchField);
		searchField.setText("");
		searchBar.setVisibility(GONE);
	}

	static void sizeBottomNavigation(View bar, int heightDp, float textSizeSp,
			TabLabel... tabs) {
		float density = bar.getResources().getDisplayMetrics().density;
		ViewGroup.LayoutParams lp = bar.getLayoutParams();
		lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
		bar.setLayoutParams(lp);
		bar.setMinimumHeight(Math.round(heightDp * density));
		boolean compact = heightDp <= COMPACT_BAR_DP;
		if (compact) {
			int inset = Math.round(COMPACT_BAR_INSET_DP * density);
			bar.setPadding(inset, inset, inset, inset);
		}
		for (TabLabel tab : tabs) {
			if (compact) {
				tab.setPaddingRelative(tab.getPaddingStart(),
						Math.round(COMPACT_TAB_TOP_DP * density),
						tab.getPaddingEnd(),
						Math.round(COMPACT_TAB_BOTTOM_DP * density));
			}
			tab.setPreferredTextSize(textSizeSp);
		}
	}

	private void applyBottomNavForFragment(androidx.fragment.app.Fragment f) {
		if (bottomNavigation == null) {
			return;
		}
		boolean vault = f != null && f.getClass().getName().contains(".vault.");
		boolean vaultHome = f instanceof VaultOnboardingFragment
				|| f instanceof VaultUnlockFragment
				|| f instanceof VaultDashboardFragment;
		bottomNavigation.setVisibility(
				HomeShellRules.hidesBottomBar(vault, vaultHome)
						? View.GONE : View.VISIBLE);
		bottomScrim.setVisibility(bottomNavigation.getVisibility());
		boolean settings = f instanceof
				com.professor.zerion.android.vault.ui.VaultSettingsFragment;
		vaultSettingsButton.setVisibility(HomeShellRules.showsVaultSettings(
				vault, vaultManager.isUnlocked(), settings) ? VISIBLE : GONE);
		int section = vault && !vaultHome ? HomeShellRules.vaultSectionTitle(
				f.getClass().getSimpleName()) : 0;
		findViewById(R.id.appBar).setVisibility(vault && !vaultHome
				&& HomeShellRules.bringsOwnHeader(
				f.getClass().getSimpleName()) ? GONE : VISIBLE);
		vaultBackButton.setVisibility(section != 0 ? VISIBLE : GONE);
		profileIcon.setVisibility(section != 0 ? View.INVISIBLE : VISIBLE);
		if (vault) {
			toolbarTitle.setText(section != 0 ? section
					: R.string.vault_button);
		}
		fitConnectionChip();
		fitContentAboveBar(f);
	}

	private void fitContentAboveBar(
			@Nullable androidx.fragment.app.Fragment f) {
		View container = findViewById(R.id.fragmentContainer);
		if (container == null) return;
		boolean homeList = f instanceof ChatsFragment
				|| f instanceof GroupTrListFragment
				|| f instanceof
				com.professor.zerion.android.channel.ChannelListFragment;
		ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams)
				bottomNavigation.getLayoutParams();
		int barSpace = bottomNavigation.getHeight() + lp.topMargin
				+ lp.bottomMargin;
		int inset = HomeShellRules.contentBottomInset(homeList,
				bottomNavigation.getVisibility() == VISIBLE, barSpace);
		if (container.getPaddingBottom() != inset) {
			container.setPadding(container.getPaddingLeft(),
					container.getPaddingTop(), container.getPaddingRight(),
					inset);
		}
	}

	private void setupClickListeners() {
		profileIcon.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			openSettings();
		});
		connectionChip.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			startActivity(new android.content.Intent(this,
					NetworkStatusActivity.class));
		});
		vaultSettingsButton.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			openVaultSettings();
		});
		vaultBackButton.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			getOnBackPressedDispatcher().onBackPressed();
		});
		lockButton.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			lockApp();
		});
		searchButton.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			openSearch();
		});
		findViewById(R.id.hmSearchClose).setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			closeSearch();
		});

		tabContacts.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			onTabClicked(TAB_CONTACTS);
		});
		tabGroupChats.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			onTabClicked(TAB_GROUPS);
		});
		tabChannels.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			onTabClicked(TAB_CHANNELS);
		});
		tabVault.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			onTabClicked(TAB_VAULT);
		});

		fabCompose.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.confirm(v);
			handleComposeFab();
		});
	}

	private void onTabClicked(int tab) {
		switchTab(tab);
	}

	private void switchTab(int tab) {
		switchTab(tab, false);
	}

	private void switchTab(int tab, boolean forceSwitch) {
		if (currentTab == tab && !forceSwitch) return;

		FragmentManager fm = getSupportFragmentManager();
		if (currentTab == TAB_VAULT && tab != TAB_VAULT) {
			androidx.fragment.app.Fragment shown =
					fm.findFragmentById(R.id.fragmentContainer);
			if (shown instanceof VaultDashboardFragment) {
				((VaultDashboardFragment) shown).standDown();
			}
			vaultManager.requestLock();
		}
		closeSearch();
		hideShownFragments(fm);
		if (fm.getBackStackEntryCount() > 0) {
			fm.popBackStackImmediate(null,
					FragmentManager.POP_BACK_STACK_INCLUSIVE);
			hideShownFragments(fm);
		}
		currentTab = tab;
		updateTabUI();

		BaseFragment fragment;
		toolbarTitle.setText(titleFor(tab));
		switch (tab) {
			case TAB_CONTACTS:
				fragment = ChatsFragment.newInstance();
				break;
			case TAB_GROUPS:
				fragment = GroupTrListFragment.newInstance();
				break;
			case TAB_CHANNELS:
				fragment = com.professor.zerion.android.channel
						.ChannelListFragment.newInstance();
				break;
			case TAB_VAULT:
				if (!vaultManager.vaultExists()) {
					fragment = VaultOnboardingFragment.newInstance();
				} else if (!vaultManager.isUnlocked()) {
					fragment = VaultUnlockFragment.newInstance();
				} else {
					fragment = VaultDashboardFragment.newInstance();
				}
				break;
			default:
				return;
		}
		showTabFragment(fragment);
	}

	private void showTabFragment(BaseFragment f) {
		FragmentManager fm = getSupportFragmentManager();
		try {
			fm.beginTransaction()
					.replace(R.id.fragmentContainer, f, f.getUniqueTag())
					.commitNow();
		} catch (IllegalStateException e) {
			fm.beginTransaction()
					.replace(R.id.fragmentContainer, f, f.getUniqueTag())
					.commit();
		}

		updateFabVisibilityForFragment(f);
		applyBottomNavForFragment(f);
	}

	private static void hideShownFragments(FragmentManager fm) {
		for (androidx.fragment.app.Fragment shown : fm.getFragments()) {
			View view = shown.getView();
			if (view != null) view.setAlpha(0f);
		}
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(STATE_TAB, currentTab);
	}

	static int restoredTab(@Nullable Bundle state) {
		if (state == null) return TAB_CONTACTS;
		int tab = state.getInt(STATE_TAB, TAB_CONTACTS);
		return tab >= TAB_CONTACTS && tab <= TAB_VAULT ? tab : TAB_CONTACTS;
	}

	static boolean mustReopenVault(int tab, boolean vaultUnlocked,
			boolean signingOut) {
		return tab == TAB_VAULT && !vaultUnlocked && !signingOut;
	}

	@androidx.annotation.StringRes
	static int titleFor(int tab) {
		if (tab == TAB_GROUPS) return R.string.grouptr_title;
		if (tab == TAB_CHANNELS) return R.string.channels_button;
		if (tab == TAB_VAULT) return R.string.vault_button;
		return R.string.chats_button;
	}

	@androidx.annotation.StringRes
	static int composeLabel(int tab) {
		if (tab == TAB_GROUPS) return R.string.grouptr_create_title;
		if (tab == TAB_CHANNELS) return R.string.channels_action_create;
		return R.string.add_contact_button;
	}

	private void updateTabUI() {
		fabCompose.setContentDescription(getString(composeLabel(currentTab)));
		markTab(tabContacts, currentTab == TAB_CONTACTS);
		markTab(tabGroupChats, currentTab == TAB_GROUPS);
		markTab(tabChannels, currentTab == TAB_CHANNELS);
		markTab(tabVault, currentTab == TAB_VAULT);
	}

	private static void markTab(TabLabel tab, boolean selected) {
		tab.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
		tab.setSelected(selected);
	}

	private void openSettings() {
		startActivity(new Intent(this, SettingsActivity.class));
	}

	private void openVaultSettings() {
		startFragment(new com.professor.zerion.android.vault.ui.VaultSettingsFragment());
	}

	private void handleComposeFab() {
		if (currentTab == TAB_CONTACTS) {
			Intent intent = new Intent(this, AddContactActivity.class);
			startActivity(intent);
		} else if (currentTab == TAB_GROUPS) {
			startActivity(GroupTrCreateActivity.intent(this));
		} else if (currentTab == TAB_CHANNELS) {
			showChannelsFabMenu();
		}
	}

	private void showChannelsFabMenu() {
		new ActionSheet(this)
				.title(getString(R.string.channels_button))
				.action(R.drawable.ic_add_24dp,
						R.string.channels_action_create, () -> {
					com.professor.zerion.android.channel.ChannelListFragment f =
							shownChannelList();
					if (f != null) f.showCreateDialog();
				})
				.action(R.drawable.ic_link, R.string.channels_action_join,
						() -> {
					com.professor.zerion.android.channel.ChannelListFragment f =
							shownChannelList();
					if (f != null) f.showJoinDialog();
				})
				.show();
	}

	@Nullable
	private com.professor.zerion.android.channel.ChannelListFragment
			shownChannelList() {
		androidx.fragment.app.Fragment current =
				getSupportFragmentManager().findFragmentById(
						R.id.fragmentContainer);
		return current instanceof
				com.professor.zerion.android.channel.ChannelListFragment
				? (com.professor.zerion.android.channel.ChannelListFragment)
						current
				: null;
	}

	private void lockApp() {
		lockManager.setLocked(true);
		ActivityCompat.finishAfterTransition(this);
	}

	private void setupConnectionChip() {
		View bar = findViewById(R.id.appBar);
		bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
				bar.post(this::fitConnectionChip));
		connectionStatus.getState().observe(this, s -> {
			chipState = s;
			fitConnectionChip();
		});
	}

	private void fitConnectionChip() {
		ConnectionChip.State state = chipState;
		if (state == null) return;
		View bar = findViewById(R.id.appBar);
		boolean compact = false;
		if (bar.getWidth() > 0) {
			int others = bar.getPaddingLeft() + bar.getPaddingRight()
					+ outerWidth(profileIcon)
					+ (vaultSettingsButton.getVisibility() == VISIBLE
					? outerWidth(vaultSettingsButton) : 0)
					+ (lockButton.getVisibility() == VISIBLE
					? outerWidth(lockButton) : 0)
					+ margins(connectionChip);
			float needed = 0f;
			compact = ConnectionChip.folds(state, ConnectionChip.showsText(
					bar.getWidth(), others,
					ConnectionChip.widthWithText(connectionChip, state),
					needed));
			int max = ConnectionChip.maxWidth(bar.getWidth(), others,
					getResources().getDisplayMetrics().density);
			if (connectionChip.getMaxWidth() != max) {
				connectionChip.setMaxWidth(max);
			}
		}
		if (state == boundChipState && compact == boundCompact) return;
		boundChipState = state;
		boundCompact = compact;
		ConnectionChip.bind(connectionChip, state, compact);
		CharSequence said = connectionChip.getContentDescription();
		chipAnnouncer.update(connectionChip, state, said == null ? "" : said);
	}

	private static int outerWidth(View v) {
		return v.getWidth() + margins(v);
	}

	private static int margins(View v) {
		ViewGroup.LayoutParams lp = v.getLayoutParams();
		if (!(lp instanceof ViewGroup.MarginLayoutParams)) return 0;
		ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) lp;
		return m.getMarginStart() + m.getMarginEnd();
	}

	@SuppressLint("UnsafeOptInUsageError")
	private void setupUnreadBadges() {
		badgeContacts = BadgeDrawable.create(this);
		badgeGroups = BadgeDrawable.create(this);
		badgeChannels = BadgeDrawable.create(this);
		int cyan = com.professor.zerion.android.settings.ChatPreferences
				.getAccentColor(this);
		int onAccent = com.google.android.material.color.MaterialColors
				.getColor(this,
						com.google.android.material.R.attr.colorOnPrimary,
						Color.BLACK);
		BadgeDrawable[] badges = {badgeContacts, badgeGroups, badgeChannels};
		for (BadgeDrawable b : badges) {
			b.setBackgroundColor(cyan);
			b.setBadgeTextColor(onAccent);
			b.setMaxCharacterCount(3);
			b.setVisible(false);
		}
		attachBadge(badgeContacts, tabContacts);
		attachBadge(badgeGroups, tabGroupChats);
		attachBadge(badgeChannels, tabChannels);
		navDrawerViewModel.getUnreadContacts().observe(this,
				c -> updateBadge(badgeContacts, c));
		navDrawerViewModel.getUnreadGroups().observe(this,
				c -> updateBadge(badgeGroups, c));
		navDrawerViewModel.getUnreadChannels().observe(this,
				c -> updateBadge(badgeChannels, c));
	}

	@SuppressLint("UnsafeOptInUsageError")
	private void attachBadge(BadgeDrawable badge, TextView anchor) {
		anchor.post(() -> BadgeUtils.attachBadgeDrawable(badge, anchor));
	}

	private void updateBadge(BadgeDrawable badge, Integer count) {
		if (badge == null) return;
		int c = count == null ? 0 : count;
		badge.setNumber(c);
		badge.setVisible(c > 0);
	}

	private final android.os.Handler vaultAutolockHandler =
			new android.os.Handler(android.os.Looper.getMainLooper());
	private final Runnable vaultAutolockRunnable = () -> {
		vaultManager.requestLock();
	};

	private final Runnable vaultLockedHook =
			() -> runOnUiThread(this::leaveLockedVault);

	private void leaveLockedVault() {
		if (isFinishing() || isDestroyed()) return;
		FragmentManager fm = getSupportFragmentManager();
		if (fm.isStateSaved() || !getLifecycle().getCurrentState().isAtLeast(
				androidx.lifecycle.Lifecycle.State.STARTED)) {
			return;
		}
		androidx.fragment.app.Fragment shown =
				fm.findFragmentById(R.id.fragmentContainer);
		if (HomeShellRules.leavesWhenVaultLocks(currentTab == TAB_VAULT,
				vaultManager.isLockedNow(),
				fm.findFragmentByTag(SignOutFragment.TAG) != null,
				shown == null ? "" : shown.getClass().getSimpleName())) {
			switchTab(TAB_VAULT, true);
		}
	}

	@Override
	public void onUserInteraction() {
		super.onUserInteraction();
		if (currentTab == TAB_VAULT) vaultManager.noteUserPresent();
	}

	@Override
	public void onResume() {
		super.onResume();
		boundChipState = null;
		fitConnectionChip();
	}

	@Override
	protected void onPause() {
		super.onPause();
		chipAnnouncer.cancel();
	}

	@Override
	protected void onStop() {
		super.onStop();
		vaultManager.removeLockListener(vaultLockedHook);
		if (!vaultManager.isUnlocked()
				&& !vaultManager.isUnlockInProgress()) {
			return;
		}
		if (isFinishing()) {
			vaultManager.requestLock();
			return;
		}
		int timeoutSeconds = profilePrefs.getInt("autolock_timeout", 60);
		if (timeoutSeconds < 0) return;
		if (timeoutSeconds == 0) {
			vaultManager.requestLock();
			return;
		}
		vaultAutolockHandler.postDelayed(vaultAutolockRunnable,
				timeoutSeconds * 1000L);
	}

	@Override
	public void onStart() {
		super.onStart();
		updateChecker.onAppForeground();
		vaultAutolockHandler.removeCallbacks(vaultAutolockRunnable);
		vaultManager.addLockListener(vaultLockedHook);
		if (mustReopenVault(currentTab, vaultManager.isUnlocked(),
				getSupportFragmentManager().findFragmentByTag(
						SignOutFragment.TAG) != null)) {
			switchTab(TAB_VAULT, true);
		}
		navDrawerViewModel.checkUnreadCounts();
		connectionStatus.refresh();
		lockManager.checkIfLockable();
		checkAndShowDonationDialog();
	}

	private void checkAndShowDonationDialog() {
		ioExecutor.execute(() -> {
			boolean shouldShow = donationManager.shouldShowDonationDialog();
			if (!shouldShow) return;
			runOnUiThread(() -> getWindow().getDecorView().postDelayed(() -> {
				if (!isFinishing() && !isDestroyed()) {
					showDonationDialog();
				}
			}, 1500));
		});
	}

	private void showDonationDialog() {
		if (getLifecycle().getCurrentState().isAtLeast(
				androidx.lifecycle.Lifecycle.State.RESUMED)) {
			DonationDialogFragment dialog = DonationDialogFragment.newInstance();
			dialog.show(getSupportFragmentManager(), DonationDialogFragment.TAG);
			donationManager.onDialogShown();
		}
	}

	@Override
	protected void onActivityResult(int request, int result,
			@Nullable Intent data) {
		super.onActivityResult(request, result, data);
		if (request == REQUEST_PASSWORD && result == RESULT_OK) {
			navDrawerViewModel.checkDozeWhitelisting();
		}
	}

	@Override
	protected void onNewIntent(Intent intent) {
		com.professor.zerion.android.util.SafeIntents
				.dropUnreadableExtras(intent);
		super.onNewIntent(intent);

		if ("zerion-content".equals(intent.getScheme())) {
			handleContentIntent(intent);
		} else {
			handleExternalIntent(this, intent);
		}
	}

	private void handleContentIntent(Intent intent) {
		Uri uri = intent.getData();
		if (CONTACT_URI.equals(uri) || CONTACT_ADDED_URI.equals(uri)) {
			switchTab(TAB_CONTACTS);
		} else if (GROUP_URI.equals(uri)) {
			switchTab(TAB_GROUPS);
		}
	}

	@Override
	public void onBackPressed() {
		FragmentManager fm = getSupportFragmentManager();
		if (searchBar.getVisibility() == VISIBLE) {
			closeSearch();
		} else if (fm.findFragmentByTag(SignOutFragment.TAG) != null) {
			finish();
		} else if (fm.getBackStackEntryCount() == 0 &&
				fm.findFragmentByTag(ChatsFragment.TAG) == null) {
			if (!getLifecycle().getCurrentState().isAtLeast(STARTED)) {
				return;
			}
			switchTab(TAB_CONTACTS);
		} else {
			super.onBackPressed();
		}
	}

	private void showSignOutFragment() {
		startFragment(new SignOutFragment());
	}

	private void startFragment(BaseFragment f) {
		getSupportFragmentManager()
				.beginTransaction()
				.setCustomAnimations(R.anim.fade_in, R.anim.fade_out,
						R.anim.fade_in, R.anim.fade_out)
				.replace(R.id.fragmentContainer, f, f.getUniqueTag())
				.addToBackStack(f.getUniqueTag())
				.commit();

		updateFabVisibilityForFragment(f);
	}

	@Override
	public void showNextFragment(BaseFragment f) {
		super.showNextFragment(f);
		updateFabVisibilityForFragment(f);
		applyBottomNavForFragment(f);
	}

	private void updateFabVisibilityForFragment(BaseFragment f) {
		boolean isMainContacts = f instanceof ChatsFragment;
		boolean isMainGroups = f instanceof GroupTrListFragment;
		boolean isMainChannels = f instanceof
				com.professor.zerion.android.channel.ChannelListFragment;

		if (isMainContacts || isMainGroups || isMainChannels) {
			fabCompose.setVisibility(VISIBLE);
			searchButton.setVisibility(VISIBLE);
			countLine.setVisibility(VISIBLE);
			findViewById(R.id.hmJoinButton).setVisibility(
					isMainChannels ? VISIBLE : GONE);
		} else {
			closeSearch();
			fabCompose.setVisibility(GONE);
			searchButton.setVisibility(GONE);
			countLine.setVisibility(GONE);
			findViewById(R.id.hmJoinButton).setVisibility(GONE);
		}
	}

	@Override
	public void handleException(Exception e) {
	}

	private void setLockMenuItemVisible(boolean visible) {
		lockButton.setVisibility(visible ? VISIBLE : GONE);
	}

}
