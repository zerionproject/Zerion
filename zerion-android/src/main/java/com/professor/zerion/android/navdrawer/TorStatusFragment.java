package com.professor.zerion.android.navdrawer;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import com.professor.zerion.android.accessibility.Announcer;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.settings.BridgesFragment;

import org.zerionproject.core.api.plugin.I2pConstants;
import org.zerionproject.core.api.plugin.Plugin;
import org.zerionproject.core.api.plugin.TorConstants;
import org.zerionproject.core.api.plugin.TransportId;
import org.zerionproject.core.plugin.tor.B4OnionRotation;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;

import static com.professor.zerion.android.AppModule.getAndroidComponent;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class TorStatusFragment extends BaseFragment {

	public static final String TAG = "TorStatusFragment";

	private static final TransportId TOR_ID = TorConstants.ID;
	private static final TransportId I2P_ID = I2pConstants.ID;

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	@Inject
	com.professor.zerion.android.mesh.MeshController meshController;

	@Inject
	org.zerionproject.core.api.plugin.PluginManager pluginManager;

	private final android.os.Handler meshHandler =
			new android.os.Handler(android.os.Looper.getMainLooper());

	private PluginViewModel viewModel;

	private TextView torStatusPill;
	private TextView torStatusText;
	private TextView torAddressValue;
	private View torRelayRow;
	private TextView torRelayValue;
	private TextView torBridgesValue;
	private View torUnstableCard;
	private TextView torUnstableText;
	private MaterialButton torUseBridgesButton;
	private MaterialButton torWaitButton;
	private final Announcer statusAnnouncer =
			new Announcer(Announcer.SETTLE_MS);
	private TextView torOnionAddress;
	private MaterialButton torRestartButton;
	private TextView torAuthSummary;
	private int torBootstrap = 0;
	private boolean torOnionPublished = false;
	private long torClockSkewSeconds = 0;
	private boolean torEntryRelayFailing = false;
	private boolean torUsingBridges = false;
	private LinearLayout onionCard;
	private TextView onionAddressValue;
	private MaterialButton onionCopyButton;
	private LinearLayout rotationCard;
	private TextView rotationPendingValue;
	private LinearLayout i2pCard;
	private ImageView i2pStatusIcon;
	private TextView i2pStatusText;
	private TextView internetStatusText;
	private View meshStatusCard;
	private TextView meshStatusText;
	private TextView offlineModeBanner;

	@Nullable
	private Plugin.State lastTorState;
	@Nullable
	private org.zerionproject.core.api.network.NetworkStatus lastNetworkStatus;

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		getAndroidComponent(context).inject(this);
	}

	@Nullable
	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		View v = inflater.inflate(R.layout.fragment_tor_status, container, false);

		torStatusPill = v.findViewById(R.id.torStatusPill);
		torStatusText = v.findViewById(R.id.torStatusText);
		torAddressValue = v.findViewById(R.id.torAddressValue);
		torRelayRow = v.findViewById(R.id.torRelayRow);
		torRelayValue = v.findViewById(R.id.torRelayValue);
		torBridgesValue = v.findViewById(R.id.torBridgesValue);
		torUnstableCard = v.findViewById(R.id.torUnstableCard);
		torUnstableText = v.findViewById(R.id.torUnstableText);
		torUseBridgesButton = v.findViewById(R.id.torUseBridgesButton);
		torWaitButton = v.findViewById(R.id.torWaitButton);
		torUseBridgesButton.setOnClickListener(view -> showBridges());
		torWaitButton.setOnClickListener(view -> requireActivity()
				.getOnBackPressedDispatcher().onBackPressed());
		torOnionAddress = v.findViewById(R.id.torOnionAddress);
		torRestartButton = v.findViewById(R.id.torRestartButton);
		torAuthSummary = v.findViewById(R.id.torAuthSummary);
		torRestartButton.setOnClickListener(view -> {
			Toast.makeText(requireContext(), R.string.tor_restarting,
					Toast.LENGTH_SHORT).show();
			viewModel.restartTor();
		});
		onionCard = v.findViewById(R.id.onionCard);
		onionAddressValue = v.findViewById(R.id.onionAddressValue);
		onionCopyButton = v.findViewById(R.id.onionCopyButton);
		rotationCard = v.findViewById(R.id.rotationCard);
		rotationPendingValue = v.findViewById(R.id.rotationPendingValue);
		i2pCard = v.findViewById(R.id.i2pCard);
		i2pStatusIcon = v.findViewById(R.id.i2pStatusIcon);
		i2pStatusText = v.findViewById(R.id.i2pStatusText);
		internetStatusText = v.findViewById(R.id.internetStatusText);
		meshStatusCard = v.findViewById(R.id.meshStatusCard);
		meshStatusText = v.findViewById(R.id.meshStatusText);
		offlineModeBanner = v.findViewById(R.id.offlineModeBanner);

		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(PluginViewModel.class);

		onionCopyButton.setOnClickListener(view -> {
			com.professor.zerion.android.util.Haptics.tap(view);
			copyOnionToClipboard();
		});

		return v;
	}

	@Override
	public void onResume() {
		super.onResume();
		viewModel.refreshTorPublishState();
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.network_status_title);

		viewModel.getPluginState(TOR_ID).observe(getViewLifecycleOwner(),
				state -> {
					if (state != null) {
						lastTorState = state;
						updateTorStatus(state);
					}
				});

		viewModel.getOnionAuthCounts().observe(getViewLifecycleOwner(),
				counts -> {
					if (counts == null || counts.length < 3) return;
					int total = counts[0] + counts[1] + counts[2];
					torAuthSummary.setText(getString(
							R.string.tor_client_auth_summary, counts[2],
							counts[1], total));
				});
		viewModel.refreshTorState();

		viewModel.getTorBootstrap().observe(getViewLifecycleOwner(),
				percentage -> {
					torBootstrap = percentage == null ? 0 : percentage;
					if (lastTorState != null) updateTorStatus(lastTorState);
				});

		viewModel.getTorOnionPublished().observe(getViewLifecycleOwner(),
				published -> {
					torOnionPublished = Boolean.TRUE.equals(published);
					if (lastTorState != null) updateTorStatus(lastTorState);
				});

		viewModel.getTorClockSkewSeconds().observe(getViewLifecycleOwner(),
				skew -> {
					torClockSkewSeconds = skew == null ? 0 : skew;
					if (lastTorState != null) updateTorStatus(lastTorState);
				});

		viewModel.getTorUsingBridges().observe(getViewLifecycleOwner(),
				bridges -> {
					torUsingBridges = Boolean.TRUE.equals(bridges);
					if (lastTorState != null) updateTorStatus(lastTorState);
				});

		viewModel.getTorEntryRelayFailing().observe(getViewLifecycleOwner(),
				failing -> {
					torEntryRelayFailing = Boolean.TRUE.equals(failing);
					if (lastTorState != null) updateTorStatus(lastTorState);
				});

		viewModel.getLocalOnion().observe(getViewLifecycleOwner(), onion -> {
			if (onion != null && !onion.isEmpty()) {
				String full = onion + ".onion";
				onionAddressValue.setText(full);
				onionCard.setVisibility(View.VISIBLE);
			} else {
				onionCard.setVisibility(View.GONE);
			}
		});

		viewModel.getRotationPhase().observe(getViewLifecycleOwner(), phase ->
				updateRotationCard(phase,
						viewModel.getRotationPendingOnion().getValue()));

		viewModel.getRotationPendingOnion().observe(getViewLifecycleOwner(),
				pending -> updateRotationCard(
						viewModel.getRotationPhase().getValue(), pending));

		viewModel.getPluginEnabledSetting(I2P_ID).observe(
				getViewLifecycleOwner(), enabled ->
						i2pCard.setVisibility(Boolean.TRUE.equals(enabled)
								? View.VISIBLE : View.GONE));

		viewModel.getPluginState(I2P_ID).observe(getViewLifecycleOwner(),
				state -> {
					if (state != null) updateI2pStatus(state);
				});

		viewModel.getNetworkStatus().observe(getViewLifecycleOwner(),
				status -> {
					lastNetworkStatus = status;
					Context ctx = requireContext();
					boolean online = status != null && status.isConnected();
					internetStatusText.setText(
							online ? R.string.online : R.string.offline);
					internetStatusText.setTextColor(ContextCompat.getColor(ctx,
							online ? R.color.zerion_success_text
									: R.color.zerion_text_secondary));
					if (lastTorState != null) updateTorStatus(lastTorState);
				});

		viewModel.refreshTorState();
		meshHandler.post(meshPoll);

		boolean offline = pluginManager.isOfflineMode();
		offlineModeBanner.setVisibility(offline ? View.VISIBLE : View.GONE);
	}

	@Override
	public void onPause() {
		super.onPause();
		statusAnnouncer.cancel();
	}

	@Override
	public void onStop() {
		super.onStop();
		meshHandler.removeCallbacks(meshPoll);
	}

	private final Runnable meshPoll = new Runnable() {
		@Override
		public void run() {
			updateMeshCard();
			meshHandler.postDelayed(this, 3000);
		}
	};

	private void updateMeshCard() {
		if (meshStatusCard == null) return;
		if (!meshController.isRunning()) {
			meshStatusCard.setVisibility(View.GONE);
			return;
		}
		meshStatusCard.setVisibility(View.VISIBLE);
		int n = meshController.getPeerCount();
		meshStatusText.setText(n == 0
				? getString(R.string.mesh_status_searching)
				: getResources().getQuantityString(
						R.plurals.mesh_status_active, n, n));
	}

	private void updateI2pStatus(Plugin.State state) {
		Context ctx = requireContext();
		if (pluginManager.isOfflineMode()) {
			i2pStatusText.setText(R.string.network_status_off);
			i2pStatusText.setTextColor(
					ContextCompat.getColor(ctx, R.color.zerion_text_secondary));
			i2pStatusIcon.setColorFilter(
					ContextCompat.getColor(ctx, R.color.zerion_text_secondary));
			return;
		}
		if (state == Plugin.State.DISABLED) {
			i2pStatusText.setText(R.string.disabled);
			i2pStatusText.setTextColor(
					ContextCompat.getColor(ctx, R.color.zerion_destructive_text));
			i2pStatusIcon.setColorFilter(
					ContextCompat.getColor(ctx, R.color.zerion_destructive_text));
		} else if (state == Plugin.State.ACTIVE) {
			i2pStatusText.setText(R.string.connected);
			i2pStatusText.setTextColor(
					ContextCompat.getColor(ctx, R.color.zerion_success_text));
			i2pStatusIcon.setColorFilter(
					ContextCompat.getColor(ctx, R.color.zerion_accent_icon));
		} else {
			i2pStatusText.setText(R.string.connecting);
			i2pStatusText.setTextColor(
					ContextCompat.getColor(ctx, R.color.zerion_warning_text));
			i2pStatusIcon.setColorFilter(
					ContextCompat.getColor(ctx, R.color.zerion_warning_text));
		}
	}

	private void updateRotationCard(
			@Nullable B4OnionRotation.RotationPhase phase,
			@Nullable String pendingOnion) {
		if (phase == B4OnionRotation.RotationPhase.ANNOUNCING
				&& pendingOnion != null && !pendingOnion.isEmpty()) {
			rotationPendingValue.setText(pendingOnion + ".onion");
			rotationCard.setVisibility(View.VISIBLE);
		} else {
			rotationCard.setVisibility(View.GONE);
		}
	}

	private void copyOnionToClipboard() {
		Context ctx = requireContext();
		String onion = onionAddressValue.getText().toString();
		if (onion.isEmpty()) return;
		com.professor.zerion.android.util.SecureClipboard.copy(ctx,
				ctx.getString(R.string.tor_onion_share_label), onion);
		Toast.makeText(ctx, R.string.tor_onion_copied, Toast.LENGTH_SHORT).show();
	}

	private void updateTorStatus(
			org.zerionproject.core.api.plugin.Plugin.State state) {
		Context ctx = requireContext();
		boolean online = lastNetworkStatus != null
				&& lastNetworkStatus.isConnected();
		TorStatusDecider.Status status = TorStatusDecider.decide(
				pluginManager.isOfflineMode(), state, online,
				torOnionPublished, torClockSkewSeconds != 0,
				torEntryRelayFailing, torBootstrap);
		torRestartButton.setVisibility(
				status == TorStatusDecider.Status.OFFLINE_MODE
						? View.GONE : View.VISIBLE);
		switch (status) {
			case OFFLINE_MODE:
				setStatus(ctx, R.string.network_status_off,
						R.color.zerion_text_secondary,
						R.string.offline_mode_transport_off,
						R.color.zerion_text_secondary);
				break;
			case DISABLED:
				setStatus(ctx, R.string.disabled, R.color.zerion_destructive_text,
						R.string.not_available, R.color.zerion_destructive_text);
				break;
			case CONNECTED:
				setStatus(ctx, R.string.connected, R.color.zerion_success_text,
						R.string.tor_hidden_services_active,
						R.color.zerion_accent_icon);
				break;
			case CLOCK_SKEW:
				setStatus(ctx, R.string.tor_status_clock_skew,
						R.color.zerion_warning_text,
						R.string.tor_hidden_services_clock_skew,
						R.color.zerion_warning_text);
				break;
			case ENTRY_RELAY_FAILING:
				setStatus(ctx, R.string.tor_status_entry_relay,
						R.color.zerion_warning_text,
						TorStatusDecider.entryRelayText(torUsingBridges),
						R.color.zerion_warning_text);
				break;
			case PUBLISHING:
				setStatus(ctx, R.string.tor_status_publishing,
						R.color.zerion_warning_text,
						R.string.tor_hidden_services_publishing,
						R.color.zerion_warning_text);
				break;
			case BOOTSTRAPPING:
				torStatusText.setText(getString(
						R.string.tor_status_bootstrapping, torBootstrap));
				torStatusText.setTextColor(
						ContextCompat.getColor(ctx, R.color.zerion_warning_text));
				torOnionAddress.setText(
						R.string.tor_hidden_services_connecting);
				break;
			case CONNECTING:
			default:
				setStatus(ctx, R.string.connecting, R.color.zerion_warning_text,
						R.string.tor_hidden_services_connecting,
						R.color.zerion_warning_text);
				break;
		}
		showDetails(status);
		statusAnnouncer.update(torStatusText, status, torStatusText.getText());
	}

	private void setStatus(Context ctx, int statusText, int statusColor,
			int addressText, int iconColor) {
		torStatusText.setText(statusText);
		torStatusText.setTextColor(ContextCompat.getColor(ctx, statusColor));
		torOnionAddress.setText(addressText);
	}

	@StringRes
	static int addressValue(TorStatusDecider.Status status,
			boolean published) {
		switch (status) {
			case OFFLINE_MODE:
				return R.string.network_status_off;
			case CONNECTED:
				return R.string.sy_status_address_published;
			case ENTRY_RELAY_FAILING:
				return published ? R.string.sy_status_address_published
						: R.string.sy_status_address_waiting;
			default:
				return R.string.sy_status_address_waiting;
		}
	}

	static boolean knowsFirstRelay(TorStatusDecider.Status status) {
		return status == TorStatusDecider.Status.CONNECTED
				|| status == TorStatusDecider.Status.PUBLISHING
				|| status == TorStatusDecider.Status.ENTRY_RELAY_FAILING;
	}

	@DrawableRes
	static int pillDot(TorStatusDecider.Status status) {
		switch (status) {
			case OFFLINE_MODE:
				return 0;
			case CONNECTED:
				return R.drawable.ic_dot_success;
			case DISABLED:
				return R.drawable.ic_dot_danger;
			default:
				return R.drawable.ic_dot_warning;
		}
	}

	@StringRes
	static int bridgesAction(boolean usingBridges) {
		return usingBridges ? R.string.sy_status_change_bridges
				: R.string.sy_status_use_bridges;
	}

	private void showDetails(TorStatusDecider.Status status) {
		boolean unstable =
				status == TorStatusDecider.Status.ENTRY_RELAY_FAILING;
		torStatusPill.setText(getString(R.string.sy_status_pill,
				torStatusText.getText()));
		torStatusPill.setCompoundDrawablesRelativeWithIntrinsicBounds(
				pillDot(status), 0, 0, 0);
		int published = addressValue(status, torOnionPublished);
		torAddressValue.setText(published);
		torAddressValue.setTextColor(MaterialColors.getColor(torAddressValue,
				published == R.string.sy_status_address_published
						? R.attr.zerionColorSuccess
						: R.attr.zerionColorOnSurfaceMuted));
		torRelayRow.setVisibility(knowsFirstRelay(status) ? View.VISIBLE
				: View.GONE);
		torRelayValue.setText(unstable ? R.string.sy_status_relay_failing
				: R.string.sy_status_relay_fine);
		torRelayValue.setTextColor(MaterialColors.getColor(torRelayValue,
				unstable ? R.attr.zerionColorWarning
						: R.attr.zerionColorOnSurface));
		torBridgesValue.setText(torUsingBridges
				? R.string.sy_status_bridges_on
				: R.string.sy_status_bridges_off);
		torUnstableCard.setVisibility(unstable ? View.VISIBLE : View.GONE);
		torOnionAddress.setVisibility(unstable ? View.GONE : View.VISIBLE);
		if (unstable) {
			torUnstableText.setText(
					TorStatusDecider.entryRelayText(torUsingBridges));
		}
		torUseBridgesButton.setText(bridgesAction(torUsingBridges));
		torUseBridgesButton.setVisibility(unstable ? View.VISIBLE
				: View.GONE);
		torWaitButton.setVisibility(unstable ? View.VISIBLE : View.GONE);
	}

	private void showBridges() {
		getParentFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new BridgesFragment())
				.addToBackStack(null)
				.commit();
	}

	@Override
	public String getUniqueTag() {
		return TAG;
	}
}
