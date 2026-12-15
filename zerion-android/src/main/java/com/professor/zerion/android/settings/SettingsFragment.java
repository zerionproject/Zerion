package com.professor.zerion.android.settings;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.util.ActivityLaunchers.GetImageAdvanced;
import com.professor.zerion.android.util.ActivityLaunchers.OpenImageDocumentAdvanced;
import com.professor.zerion.android.util.UiUtils;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.signature.ObjectKey;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.imageview.ShapeableImageView;

import static com.professor.zerion.android.AppModule.getAndroidComponent;
import static com.professor.zerion.android.TestingConstants.IS_DEBUG_BUILD;
import static com.professor.zerion.android.util.UiUtils.launchActivityToOpenFile;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class SettingsFragment extends Fragment {

	public static final String SETTINGS_NAMESPACE = "android-ui";

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private SettingsViewModel viewModel;

	@Inject
	org.zerionproject.core.api.account.AccountManager accountManager;

	private final java.util.concurrent.ExecutorService gateExecutor =
			java.util.concurrent.Executors.newSingleThreadExecutor();
	private final android.os.Handler mainHandler =
			new android.os.Handler(android.os.Looper.getMainLooper());

	private View avatarCard;
	private ShapeableImageView avatarImage;
	private TextView usernameText;
	private TextView identityVersion;
	private TextView identityFingerprint;
	private TextView displayValue;
	private TextView decoyValue;
	private TextView panicValue;
	@Nullable
	private com.professor.zerion.android.contact.identity.IdentityDisplay.Own
			ownFingerprint;
	private View displayCard;
	private View networkCard;
	private View securityCard;
	private View profilesCard;
	private View notificationsCard;
	private View aboutCard;
	private View supportCard;
	private View inviteFriendsCard;
	private TextView devSectionHeader;
	private View testDataCard;
	private View testDataDivider;
	private View crashCard;
	private View devSectionDivider;

	private final ActivityResultLauncher<String[]> docLauncher =
			registerForActivityResult(new OpenImageDocumentAdvanced(),
					this::onImageSelected);
	private final ActivityResultLauncher<String> contentLauncher =
			registerForActivityResult(new GetImageAdvanced(),
					this::onImageSelected);

	private void showUpdates() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new UpdatesFragment())
				.addToBackStack(null)
				.commit();
	}

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		getAndroidComponent(context).inject(this);
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(SettingsViewModel.class);
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_settings_main, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		avatarCard = view.findViewById(R.id.avatar_card);
		avatarImage = view.findViewById(R.id.avatar_image);
		usernameText = view.findViewById(R.id.username_text);
		displayCard = view.findViewById(R.id.display_card);
		networkCard = view.findViewById(R.id.network_card);
		securityCard = view.findViewById(R.id.security_card);
		profilesCard = view.findViewById(R.id.profiles_card);
		notificationsCard = view.findViewById(R.id.notifications_card);
		aboutCard = view.findViewById(R.id.about_card);
		supportCard = view.findViewById(R.id.support_card);
		inviteFriendsCard = view.findViewById(R.id.invite_friends_card);
		View myIdentityCard = view.findViewById(R.id.my_identity_card);
		devSectionHeader = view.findViewById(R.id.dev_section_header);
		testDataCard = view.findViewById(R.id.test_data_card);
		testDataDivider = view.findViewById(R.id.test_data_divider);
		crashCard = view.findViewById(R.id.crash_card);
		devSectionDivider = view.findViewById(R.id.dev_section_divider);

		identityVersion = view.findViewById(R.id.st_identity_version);
		identityFingerprint = view.findViewById(R.id.st_identity_fingerprint);
		displayValue = view.findViewById(R.id.st_display_value);
		decoyValue = view.findViewById(R.id.st_decoy_value);

		View changeAvatarButton = view.findViewById(R.id.change_avatar_button);
		if (viewModel.shouldEnableProfilePictures()) {
			View.OnClickListener pickAvatar = v ->
					launchActivityToOpenFile(requireContext(),
							docLauncher, contentLauncher, "image/*");
			changeAvatarButton.setOnClickListener(pickAvatar);
			avatarImage.setOnClickListener(pickAvatar);
		} else {
			changeAvatarButton.setVisibility(View.GONE);
			avatarImage.setImportantForAccessibility(
					View.IMPORTANT_FOR_ACCESSIBILITY_NO);
		}
		avatarCard.setOnClickListener(v -> showMyIdentityDialog());
		view.findViewById(R.id.st_identity_button)
				.setOnClickListener(v -> showMyIdentityDialog());
		view.findViewById(R.id.st_panic_card).setOnClickListener(v ->
				withAccountPassword(() -> startActivity(new Intent(
						requireContext(), com.professor.zerion.android.panic
						.PanicPreferencesActivity.class))));
		view.findViewById(R.id.st_decoy_card).setOnClickListener(v ->
				withAccountPassword(() -> open(DecoyFragment.unlocked())));
		panicValue = view.findViewById(R.id.sp_panic_value);
		TextView bridgesValue = view.findViewById(R.id.sp_bridges_value);
		view.findViewById(R.id.sp_bridges_card)
				.setOnClickListener(v -> open(new BridgesFragment()));
		viewModel.connectionsManager.torNetwork().observe(
				getViewLifecycleOwner(), network -> bridgesValue.setText(
						BridgesFragment.statusLabel(network)));
		view.findViewById(R.id.st_security_reviews_card).setOnClickListener(
				v -> SettingsLinks.copyForTorBrowser(requireContext(),
						SettingsLinks.SECURITY_REVIEWS));

		viewModel.getOwnIdentityInfo().observe(getViewLifecycleOwner(),
				this::displayOwnIdentityInfo);

		displayCard.setOnClickListener(v -> showDisplaySettings());
		networkCard.setOnClickListener(v -> showNetworkSettings());
		securityCard.setOnClickListener(v -> showSecuritySettings());
		View backupCard = view.findViewById(R.id.backup_card);
		if (backupCard != null) {
			backupCard.setOnClickListener(v -> showBackupSettings());
		}
		if (profilesCard != null) {
			profilesCard.setOnClickListener(v -> showProfilesSettings());
		}
		notificationsCard.setOnClickListener(v -> showNotificationsSettings());
		aboutCard.setOnClickListener(v -> showAboutSettings());
		View cleanFileCard = view.findViewById(R.id.clean_file_card);
		if (cleanFileCard != null) {
			cleanFileCard.setOnClickListener(v -> startActivity(new Intent(
					requireContext(), com.professor.zerion.android.attachment
					.CleanFileActivity.class)));
		}
		View signOutCard = view.findViewById(R.id.sign_out_card);
		if (signOutCard != null) {
			signOutCard.setOnClickListener(v -> {
				if (getActivity() instanceof SettingsActivity) {
					((SettingsActivity) getActivity()).requestSignOut();
				}
			});
		}
		view.findViewById(R.id.updates_card)
				.setOnClickListener(v -> showUpdates());
		if (supportCard != null) {
			supportCard.setOnClickListener(v -> showDonationDialog());
		}
		View inviteLinksCard = view.findViewById(R.id.invite_links_card);
		if (inviteLinksCard != null) {
			inviteLinksCard.setOnClickListener(v -> startActivity(new Intent(
					requireContext(), com.professor.zerion.android.contact
					.request.InviteLinksActivity.class)));
		}
		if (inviteFriendsCard != null) {
			inviteFriendsCard.setOnClickListener(v -> shareInvite());
		}
		if (myIdentityCard != null) {
			myIdentityCard.setOnClickListener(v -> showMyIdentityDialog());
		}
		viewModel.getMyFingerprint().observeEvent(getViewLifecycleOwner(),
				this::onOwnFingerprint);
		viewModel.loadMyFingerprint();

		if (IS_DEBUG_BUILD) {
			testDataCard.setOnClickListener(v -> {
				Intent i = new Intent().setClassName(requireContext(),
						"com.professor.zerion.android.test.TestDataActivity");
				requireContext().startActivity(i);
			});
			crashCard.setOnClickListener(v -> {
				throw new RuntimeException("Test crash");
			});
		} else {
			devSectionHeader.setVisibility(View.GONE);
			testDataCard.setVisibility(View.GONE);
			testDataDivider.setVisibility(View.GONE);
			crashCard.setVisibility(View.GONE);
			devSectionDivider.setVisibility(View.GONE);
		}
	}


	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.settings_button);
		displayValue.setText(DisplayFragment.themeLabel(requireContext(),
				com.professor.zerion.android.EarlyPrefs.theme(
						requireContext())));
		decoyValue.setText(com.professor.zerion.android.decoy.DecoyConfig
				.isEnabled(requireContext())
				? R.string.st_value_on : R.string.off);
		panicValue.setText(com.professor.zerion.android.panic.PanicActions
				.buttonWipes(getAndroidComponent(requireContext())
						.uiPreferences())
				? R.string.sp_panic_wipe_title
				: R.string.sp_panic_sign_out_title);
		if (getActivity() instanceof SettingsActivity) {
			((SettingsActivity) getActivity()).showPanicButton(this);
		}
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		ownFingerprint = null;
		if (myIdentityDialog != null) myIdentityDialog.dismiss();
		myIdentityDialog = null;
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		gateExecutor.shutdownNow();
	}

	private void withAccountPassword(Runnable granted) {
		if (!isAdded()) return;
		AccountPasswordGate.prompt(requireContext(), accountManager,
				gateExecutor, mainHandler,
				R.string.settings_password_required_title,
				R.string.settings_password_required_message,
				() -> {
					if (isAdded()) granted.run();
				}, () -> {
				});
	}

	private void open(Fragment page) {
		androidx.fragment.app.FragmentManager fm =
				requireActivity().getSupportFragmentManager();
		if (fm.isStateSaved()) return;
		fm.beginTransaction()
				.replace(R.id.fragmentContainer, page)
				.addToBackStack(null)
				.commit();
	}

	private void onOwnFingerprint(@Nullable
			com.professor.zerion.android.contact.identity.IdentityDisplay.Own
					fp) {
		if (fp == null) return;
		ownFingerprint = fp;
		boolean hybrid = fp.hybrid != null && !fp.hybrid.isEmpty();
		String shown = hybrid ? fp.hybrid : fp.classical;
		identityVersion.setText(com.professor.zerion.android.contact.identity
				.IdentityDisplay.label(getString(hybrid
						? R.string.identity_fingerprint_hybrid_format
						: R.string.identity_fingerprint_classical_format)));
		identityVersion.setVisibility(View.VISIBLE);
		identityFingerprint.setText(com.professor.zerion.android.contact
				.identity.IdentityDisplay.wrapped(shown));
		identityFingerprint.setContentDescription(
				getString(R.string.identity_my_fingerprint_label) + " "
						+ shown);
		showMyFingerprintInDialog(fp);
	}

	private void displayOwnIdentityInfo(OwnIdentityInfo info) {
		usernameText.setText(info.getLocalAuthor().getName());
		if (info.getAuthorInfo().getAvatarHeader() != null) {
			Glide.with(this)
					.load(info.getAuthorInfo().getAvatarHeader())
					.diskCacheStrategy(DiskCacheStrategy.NONE)
					.skipMemoryCache(true)
					.signature(new ObjectKey(System.currentTimeMillis()))
					.placeholder(placeholder())
					.error(placeholder())
					.into(avatarImage);
		} else {
			avatarImage.setImageDrawable(placeholder());
		}
	}

	private Drawable placeholder() {
		Drawable d = AppCompatResources.getDrawable(requireContext(),
				R.drawable.ic_person).mutate();
		d.setTint(UiUtils.resolveColorAttribute(requireContext(),
				R.attr.zerionColorOnAccent));
		return d;
	}

	private void onImageSelected(@Nullable Uri uri) {
		uri = com.professor.zerion.android.util.PickedUris.accept(
				requireContext(), uri);
		if (uri != null) viewModel.setAvatar(uri);
	}

	private void showDisplaySettings() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new DisplayFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showNetworkSettings() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new ConnectionsFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showSecuritySettings() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new SecurityFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showBackupSettings() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new BackupFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showProfilesSettings() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new ProfilesFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showNotificationsSettings() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new NotificationsFragment())
				.addToBackStack(null)
				.commit();
	}

	private void shareInvite() {
		Intent shareIntent = new Intent(Intent.ACTION_SEND);
		shareIntent.setType("text/plain");
		shareIntent.putExtra(Intent.EXTRA_TEXT,
				getString(R.string.invite_friends_message));
		startActivity(Intent.createChooser(shareIntent,
				getString(R.string.invite_friends_chooser)));
	}

	private void showAboutSettings() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new AboutFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showDonationDialog() {
		com.professor.zerion.android.widget.DonationDialogFragment dialog =
				com.professor.zerion.android.widget.DonationDialogFragment
						.newInstance();
		dialog.show(getParentFragmentManager(),
				com.professor.zerion.android.widget.DonationDialogFragment.TAG);
	}

	@Nullable
	private androidx.appcompat.app.AlertDialog myIdentityDialog;

	private void showMyIdentityDialog() {
		android.content.Context ctx = requireContext();
		android.view.View dlgView = android.view.LayoutInflater.from(ctx)
				.inflate(R.layout.dialog_my_identity, null);
		myIdentityDialog =
				new com.professor.zerion.android.security.SecureAlertDialogBuilder(
						ctx)
						.setView(dlgView)
						.setTitle(R.string.settings_my_identity_title)
						.setPositiveButton(android.R.string.ok, null)
						.create();
		myIdentityDialog.show();
		if (ownFingerprint != null) {
			showMyFingerprintInDialog(ownFingerprint);
		} else {
			viewModel.loadMyFingerprint();
		}
	}

	private void showMyFingerprintInDialog(@Nullable
			com.professor.zerion.android.contact.identity.IdentityDisplay.Own
					fp) {
		if (myIdentityDialog == null || fp == null) return;
		View loading = myIdentityDialog.findViewById(R.id.identity_loading);
		if (loading != null) loading.setVisibility(View.GONE);
		fillFingerprintCard(R.id.identity_hybrid_card,
				R.id.identity_hybrid_label, R.id.identity_hybrid_value,
				R.id.identity_hybrid_copy,
				R.string.identity_fingerprint_hybrid_format, fp.hybrid);
		fillFingerprintCard(R.id.identity_classical_card,
				R.id.identity_classical_label, R.id.identity_classical_value,
				R.id.identity_classical_copy,
				R.string.identity_fingerprint_classical_format, fp.classical);
	}

	private void fillFingerprintCard(int cardId, int labelId, int valueId,
			int copyId, int format, @Nullable String fingerprint) {
		if (myIdentityDialog == null) return;
		View card = myIdentityDialog.findViewById(cardId);
		TextView label = myIdentityDialog.findViewById(labelId);
		TextView value = myIdentityDialog.findViewById(valueId);
		View copy = myIdentityDialog.findViewById(copyId);
		if (card == null || label == null || value == null || copy == null) {
			return;
		}
		if (fingerprint == null || fingerprint.isEmpty()) {
			card.setVisibility(View.GONE);
			return;
		}
		label.setText(com.professor.zerion.android.contact.identity
				.IdentityDisplay.label(getString(format)));
		value.setText(com.professor.zerion.android.contact.identity
				.IdentityDisplay.wrapped(fingerprint));
		value.setContentDescription(fingerprint);
		copy.setOnClickListener(v -> {
			com.professor.zerion.android.util.Haptics.tap(v);
			com.professor.zerion.android.util.SecureClipboard.copy(
					v.getContext(),
					getString(R.string.identity_my_fingerprint_label),
					fingerprint);
			android.widget.Toast.makeText(v.getContext(),
					R.string.identity_copied,
					android.widget.Toast.LENGTH_SHORT).show();
		});
		card.setVisibility(View.VISIBLE);
	}

}