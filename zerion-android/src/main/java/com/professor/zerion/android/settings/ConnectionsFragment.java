package com.professor.zerion.android.settings;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import android.widget.Toast;

import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.professor.zerion.R;

import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.zerionproject.core.api.plugin.I2pConstants;
import org.zerionproject.core.api.plugin.PluginManager;
import org.zerionproject.core.plugin.tor.B4OnionRotation;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import com.professor.zerion.android.mesh.MeshController;
import com.professor.zerion.android.navdrawer.PluginViewModel;
import com.professor.zerion.android.util.ActionSheet;

import java.util.concurrent.Executor;

import javax.inject.Inject;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import static com.professor.zerion.android.TestingConstants.IS_DEBUG_BUILD;
import static com.professor.zerion.android.AppModule.getAndroidComponent;
import org.zerionproject.core.api.plugin.TorConstants;

import static org.zerionproject.core.api.plugin.TorConstants.PREF_TOR_COVER_TRAFFIC;
import static org.zerionproject.core.api.plugin.TorConstants.PREF_TOR_KEEP_AWAKE;
import static org.zerionproject.core.api.plugin.TorConstants.PREF_TOR_NETWORK;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ConnectionsFragment extends Fragment {

	static final String PREF_KEY_TOR_NETWORK = "pref_key_tor_network";

	private static final int[] TOR_METHOD_CARDS = {R.id.tor_method_automatic,
			R.id.tor_method_without, R.id.tor_method_with};
	private static final int[] TOR_METHOD_MARKS = {
			R.id.tor_method_automatic_mark, R.id.tor_method_without_mark,
			R.id.tor_method_with_mark};

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	@Inject
	B4OnionRotation b4OnionRotation;

	@Inject
	@IoExecutor
	Executor ioExecutor;

	@Inject
	MeshController meshController;
	@Inject
	org.zerionproject.core.api.settings.SettingsManager settingsManager;
	@Inject
	@org.zerionproject.core.api.db.DatabaseExecutor
	java.util.concurrent.Executor dbExecutor;

	@Inject
	PluginManager pluginManager;

	@Inject
	org.zerionproject.core.api.connection.ContactConnectionDiagnostics
			connectionDiagnostics;

	@Inject
	org.zerionproject.core.api.contact.ContactManager contactManager;

	private SettingsViewModel viewModel;
	private ConnectionsManager connectionsManager;
	private PluginViewModel pluginViewModel;

	private MaterialSwitch i2pSwitch;
	private MaterialSwitch i2pDirectReseedSwitch;
	private View i2pDirectReseedCard;
	private MaterialSwitch meshSwitch;
	private TextView meshAliasValue;
	private TextView meshRangeValue;
	private boolean meshShortRange = false;
	private TextView meshReachValue;
	private boolean meshOpen = false;
	private MaterialSwitch meshPauseSwitch;
	private MaterialSwitch offlineModeSwitch;
	private MaterialSwitch coverTrafficSwitch;
	private MaterialSwitch keepAwakeSwitch;
	private boolean enableMeshForOffline = false;

	private final ActivityResultLauncher<String[]> meshPermissionLauncher =
			registerForActivityResult(new RequestMultiplePermissions(),
					result -> {
						boolean allGranted = !result.isEmpty();
						for (Boolean granted : result.values()) {
							if (granted == null || !granted) allGranted = false;
						}
						onMeshPermissionResult(allGranted);
					});

	private final ActivityResultLauncher<android.content.Intent>
			bluetoothOnLauncher = registerForActivityResult(
					new androidx.activity.result.contract.ActivityResultContracts
							.StartActivityForResult(), result -> {
					});

	private final View[] torMethodCards = new View[TOR_METHOD_CARDS.length];
	private View debugCountryCard;
	private TextView debugCountryValue;
	private View rotateOnionCard;
	private View renewalWaitingCard;
	private TextView renewalWaitingCount;

	private String[] torNetworkValues;

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		getAndroidComponent(context).inject(this);
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(SettingsViewModel.class);
		connectionsManager = viewModel.connectionsManager;
		pluginViewModel = new ViewModelProvider(requireActivity(),
				viewModelFactory).get(PluginViewModel.class);
		new ViewModelProvider(requireActivity()).get(RenewalWaitSource.class)
				.provide(ioExecutor, connectionDiagnostics, contactManager);
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_settings_connections, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		coverTrafficSwitch = view.findViewById(R.id.cover_traffic_switch);
		coverTrafficSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (buttonView.isPressed()) {
				connectionsManager.torStore.putBoolean(PREF_TOR_COVER_TRAFFIC,
						isChecked);
			}
		});
		keepAwakeSwitch = view.findViewById(R.id.keep_awake_switch);
		keepAwakeSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (buttonView.isPressed()) {
				connectionsManager.torStore.putBoolean(PREF_TOR_KEEP_AWAKE,
						isChecked);
			}
		});
		rotateOnionCard = view.findViewById(R.id.rotate_onion_card);
		renewalWaitingCard = view.findViewById(R.id.renewal_waiting_card);
		renewalWaitingCount = view.findViewById(R.id.renewal_waiting_count);
		view.findViewById(R.id.renewal_waiting_row)
				.setOnClickListener(v -> showRenewalWaiting());

		if (rotateOnionCard != null) {
			rotateOnionCard.setOnClickListener(v -> showRotateOnionDialog());
		}

		torNetworkValues = getResources().getStringArray(R.array.tor_network_setting_values);
		setupTorMethodCards(view);
		view.findViewById(R.id.bridges_card)
				.setOnClickListener(v -> showBridges());
		view.findViewById(R.id.fd_flight_deck_row)
				.setOnClickListener(v -> showFlightDeck());
		debugCountryCard = view.findViewById(R.id.debug_country_card);
		debugCountryValue = view.findViewById(R.id.debug_country_value);
		debugCountryCard.setOnClickListener(v -> showDebugCountryDialog());
		if (!IS_DEBUG_BUILD) debugCountryCard.setVisibility(View.GONE);
		i2pSwitch = view.findViewById(R.id.i2p_switch);
		i2pSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (buttonView.isPressed()) onI2pToggle(isChecked);
		});

		i2pDirectReseedCard = view.findViewById(R.id.i2p_direct_reseed_card);
		i2pDirectReseedSwitch = view.findViewById(R.id.i2p_direct_reseed_switch);
		i2pDirectReseedSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (buttonView.isPressed()) onDirectReseedToggle(isChecked);
		});
		if (!IS_DEBUG_BUILD) {
			view.findViewById(R.id.i2p_card).setVisibility(View.GONE);
			i2pDirectReseedCard.setVisibility(View.GONE);
		}

		meshSwitch = view.findViewById(R.id.mesh_switch);
		meshSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (buttonView.isPressed()) onMeshToggle(isChecked);
		});
		refreshMeshSwitch();
		meshAliasValue = view.findViewById(R.id.mesh_alias_value);
		view.findViewById(R.id.mesh_alias_card)
				.setOnClickListener(v -> showMeshAliasDialog());
		meshRangeValue = view.findViewById(R.id.mesh_range_value);
		view.findViewById(R.id.mesh_range_card)
				.setOnClickListener(v -> showMeshRangeDialog());
		meshReachValue = view.findViewById(R.id.mesh_reach_value);
		view.findViewById(R.id.mesh_reach_card)
				.setOnClickListener(v -> showMeshReachDialog());
		meshPauseSwitch = view.findViewById(R.id.mesh_pause_switch);
		showMeshOptions(view, MeshController.isSupported());
		refreshMeshOptions();

		offlineModeSwitch = view.findViewById(R.id.offline_mode_switch);
		offlineModeSwitch.setChecked(pluginManager.isOfflineMode());
		offlineModeSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			if (buttonView.isPressed()) onOfflineModeToggle(isChecked);
		});

		setupBackgroundConnections(view);

		observeSettings();
		LifecycleTests.attach(this, view);
	}

	private void setupBackgroundConnections(View view) {
		android.widget.RadioGroup group = view.findViewById(R.id.bg_mode_group);
		View warning = view.findViewById(R.id.bg_conn_warning_card);
		com.professor.zerion.android.settings.BackgroundConnections.Mode current =
				com.professor.zerion.android.settings.BackgroundConnections.getMode(
						com.professor.zerion.android.AppModule.getUiPrefs());
		int checkedId;
		switch (current) {
			case WHILE_OPEN:
				checkedId = R.id.bg_mode_open;
				break;
			case PAUSED:
				checkedId = R.id.bg_mode_paused;
				break;
			default:
				checkedId = R.id.bg_mode_always;
		}
		group.check(checkedId);
		warning.setVisibility(current ==
				com.professor.zerion.android.settings.BackgroundConnections
						.Mode.ALWAYS ? View.GONE : View.VISIBLE);
		group.setOnCheckedChangeListener((g, id) -> {
			com.professor.zerion.android.settings.BackgroundConnections.Mode mode;
			if (id == R.id.bg_mode_open) {
				mode = com.professor.zerion.android.settings
						.BackgroundConnections.Mode.WHILE_OPEN;
			} else if (id == R.id.bg_mode_paused) {
				mode = com.professor.zerion.android.settings
						.BackgroundConnections.Mode.PAUSED;
			} else {
				mode = com.professor.zerion.android.settings
						.BackgroundConnections.Mode.ALWAYS;
			}
			com.professor.zerion.android.settings.BackgroundConnections.setMode(
					com.professor.zerion.android.AppModule.getUiPrefs(), mode);
			warning.setVisibility(mode ==
					com.professor.zerion.android.settings.BackgroundConnections
							.Mode.ALWAYS ? View.GONE : View.VISIBLE);
			applyBackgroundMode(mode);
		});
	}

	private void applyBackgroundMode(
			com.professor.zerion.android.settings.BackgroundConnections.Mode mode) {
		boolean paused = mode == com.professor.zerion.android.settings
				.BackgroundConnections.Mode.PAUSED;
		pluginManager.setConnectionsPaused(paused);
		if (paused) {
			return;
		}
		android.content.Context ctx = requireContext().getApplicationContext();
		android.content.Intent i = new android.content.Intent(ctx,
				com.professor.zerion.android.ZerionService.class);
		try {
			ctx.startService(i);
		} catch (Exception ignored) {
		}
	}

	private void onI2pToggle(boolean enable) {
		if (!enable) {
			pluginViewModel.enableTransport(I2pConstants.ID, false);
			return;
		}
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.i2p_enable_warning_title)
				.setMessage(R.string.i2p_enable_warning_message)
				.setPositiveButton(R.string.i2p_enable_warning_confirm,
						(d, w) -> pluginViewModel.enableTransport(
								I2pConstants.ID, true))
				.setNegativeButton(R.string.cancel,
						(d, w) -> i2pSwitch.setChecked(false))
				.setOnCancelListener(d -> i2pSwitch.setChecked(false))
				.show();
	}

	private void onDirectReseedToggle(boolean enable) {
		if (!enable) {
			pluginViewModel.setDirectReseed(false);
			return;
		}
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.i2p_direct_reseed_warning_title)
				.setMessage(R.string.i2p_direct_reseed_warning_message)
				.setPositiveButton(R.string.i2p_direct_reseed_warning_confirm,
						(d, w) -> pluginViewModel.setDirectReseed(true))
				.setNegativeButton(R.string.cancel,
						(d, w) -> i2pDirectReseedSwitch.setChecked(false))
				.setOnCancelListener(d -> i2pDirectReseedSwitch.setChecked(false))
				.show();
	}

	private void onMeshToggle(boolean enable) {
		if (!enable) {
			meshController.setMeshEnabled(false);
			return;
		}
		if (!MeshController.isSupported()) {
			Toast.makeText(requireContext(), R.string.mesh_unsupported,
					Toast.LENGTH_LONG).show();
			meshSwitch.setChecked(false);
			return;
		}
		if (MeshController.hasPermissions(requireContext())) {
			meshController.setMeshEnabled(true);
			askToTurnOnBluetooth();
		} else {
			meshPermissionLauncher.launch(MeshController.requiredPermissions());
		}
	}

	private void onMeshPermissionResult(boolean allGranted) {
		boolean forOffline = enableMeshForOffline;
		enableMeshForOffline = false;
		if (allGranted) {
			meshController.setMeshEnabled(true);
			if (meshSwitch != null) meshSwitch.setChecked(true);
			askToTurnOnBluetooth();
			if (forOffline) pluginManager.setOfflineMode(true);
		} else {
			Toast.makeText(requireContext(), R.string.mesh_permission_denied,
					Toast.LENGTH_LONG).show();
			meshSwitch.setChecked(false);
			if (forOffline) offlineModeSwitch.setChecked(false);
		}
	}

	private void onOfflineModeToggle(boolean enable) {
		if (!enable) {
			pluginManager.setOfflineMode(false);
			return;
		}
		ConnectionsOfflineSheet.show(requireContext(),
				ConnectionsOfflineSheet.mesh(MeshController.isSupported(),
						meshController.isRunning()),
				this::enableOfflineMode,
				() -> offlineModeSwitch.setChecked(false));
	}

	private void enableOfflineMode() {
		if (!MeshController.isSupported()) {
			Toast.makeText(requireContext(), R.string.mesh_unsupported,
					Toast.LENGTH_LONG).show();
			offlineModeSwitch.setChecked(false);
			return;
		}
		if (!MeshController.hasPermissions(requireContext())) {
			enableMeshForOffline = true;
			meshPermissionLauncher.launch(MeshController.requiredPermissions());
			return;
		}
		turnOnOfflineMesh();
	}

	void turnOnOfflineMesh() {
		meshController.setMeshEnabled(true);
		if (meshSwitch != null) meshSwitch.setChecked(true);
		askToTurnOnBluetooth();
		pluginManager.setOfflineMode(true);
	}

	private void refreshMeshSwitch() {
		ioExecutor.execute(() -> {
			boolean enabled;
			try {
				enabled = meshController.isMeshEnabled();
			} catch (DbException e) {
				enabled = false;
			}
			boolean finalEnabled = enabled;
			if (getActivity() == null) return;
			requireActivity().runOnUiThread(() -> {
				if (meshSwitch == null) return;
				meshSwitch.setOnCheckedChangeListener(null);
				meshSwitch.setChecked(finalEnabled);
				meshSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
					if (buttonView.isPressed()) onMeshToggle(isChecked);
				});
			});
		});
	}

	void askToTurnOnBluetooth() {
		android.content.Intent ask = bluetoothOnRequest(requireContext());
		if (ask == null) return;
		try {
			bluetoothOnLauncher.launch(ask);
		} catch (android.content.ActivityNotFoundException
				| SecurityException ignored) {
		}
	}

	@Nullable
	static android.content.Intent bluetoothOnRequest(Context ctx) {
		try {
			android.bluetooth.BluetoothManager bm =
					(android.bluetooth.BluetoothManager) ctx.getSystemService(
							Context.BLUETOOTH_SERVICE);
			android.bluetooth.BluetoothAdapter adapter =
					bm == null ? null : bm.getAdapter();
			if (adapter == null || adapter.isEnabled()) return null;
		} catch (RuntimeException e) {
			return null;
		}
		return new android.content.Intent(
				android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE);
	}

	static void showMeshOptions(View root, boolean supported) {
		int visibility = supported ? View.VISIBLE : View.GONE;
		root.findViewById(R.id.mesh_alias_card).setVisibility(visibility);
		root.findViewById(R.id.mesh_range_card).setVisibility(visibility);
		root.findViewById(R.id.mesh_reach_card).setVisibility(visibility);
		root.findViewById(R.id.mesh_pause_card).setVisibility(visibility);
	}

	private void refreshMeshOptions() {
		ioExecutor.execute(() -> {
			String alias;
			boolean shortRange;
			boolean pause;
			boolean open;
			try {
				alias = meshController.getBluetoothAlias();
				shortRange = meshController.isShortRange();
				pause = meshController.isPauseWhenScreenOff();
				open = meshController.isOpenMesh();
			} catch (DbException e) {
				return;
			}
			if (getActivity() == null) return;
			requireActivity().runOnUiThread(() -> {
				if (meshAliasValue != null) meshAliasValue.setText(alias);
				showMeshRange(shortRange);
				showMeshReach(open);
				if (meshPauseSwitch == null) return;
				meshPauseSwitch.setOnCheckedChangeListener(null);
				meshPauseSwitch.setChecked(pause);
				meshPauseSwitch.setOnCheckedChangeListener((b, checked) -> {
					if (b.isPressed()) {
						meshController.setPauseWhenScreenOff(checked);
					}
				});
			});
		});
	}

	private void showMeshRange(boolean shortRange) {
		meshShortRange = shortRange;
		if (meshRangeValue == null) return;
		meshRangeValue.setText(shortRange ? R.string.mesh_range_short
				: R.string.mesh_range_normal);
	}

	private void showMeshReach(boolean open) {
		meshOpen = open;
		if (meshReachValue == null) return;
		meshReachValue.setText(open ? R.string.mesh_reach_everyone
				: R.string.mesh_reach_contacts);
	}

	private void showMeshReachDialog() {
		new ActionSheet(requireContext())
				.title(getString(R.string.mesh_reach_title))
				.option(R.string.mesh_reach_contacts, !meshOpen, () -> {
					if (!meshOpen) return;
					meshController.setOpenMesh(false);
					showMeshReach(false);
				})
				.option(R.string.mesh_reach_everyone, meshOpen, () -> {
					if (!meshOpen) confirmOpenMesh();
				})
				.show();
	}

	private void confirmOpenMesh() {
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.mesh_reach_everyone)
				.setMessage(R.string.mesh_reach_everyone_message)
				.setPositiveButton(R.string.ok, (dialog, which) -> {
					meshController.setOpenMesh(true);
					showMeshReach(true);
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void showMeshRangeDialog() {
		new ActionSheet(requireContext())
				.title(getString(R.string.mesh_range_title))
				.option(R.string.mesh_range_normal, !meshShortRange,
						() -> chooseMeshRange(false))
				.option(R.string.mesh_range_short, meshShortRange,
						() -> chooseMeshRange(true))
				.show();
	}

	private void chooseMeshRange(boolean shortRange) {
		meshController.setShortRange(shortRange);
		showMeshRange(shortRange);
	}

	private void showMeshAliasDialog() {
		Context context = requireContext();
		LinearLayout layout = new LinearLayout(context);
		layout.setOrientation(LinearLayout.VERTICAL);
		int padding = (int) (16 * getResources().getDisplayMetrics().density);
		layout.setPadding(padding, padding, padding, 0);
		TextView message = new TextView(context);
		message.setText(R.string.mesh_alias_message);
		message.setTextSize(13);
		layout.addView(message);
		EditText input = new EditText(context);
		input.setInputType(InputType.TYPE_CLASS_TEXT
				| InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		input.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
		input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
		input.setSingleLine(true);
		input.setFilters(new android.text.InputFilter[] {
				new android.text.InputFilter.LengthFilter(
						MeshController.MAX_BLUETOOTH_ALIAS_LENGTH)});
		CharSequence current = meshAliasValue == null ? null
				: meshAliasValue.getText();
		if (current != null) input.setText(current);
		layout.addView(input);
		new SecureAlertDialogBuilder(context)
				.setTitle(R.string.mesh_alias_title)
				.setView(layout)
				.setPositiveButton(R.string.ok, (dialog, which) -> {
					String alias = input.getText().toString();
					meshController.setBluetoothAlias(alias);
					if (meshAliasValue != null) {
						meshAliasValue.setText(
								MeshController.cleanBluetoothAlias(alias));
					}
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void observeSettings() {
		connectionsManager.torNetwork().observe(getViewLifecycleOwner(), value -> {
			updateTorNetworkDisplay(value);
		});

		connectionsManager.coverTraffic().observe(getViewLifecycleOwner(),
				enabled -> {
					if (coverTrafficSwitch.isPressed()) return;
					coverTrafficSwitch.setChecked(Boolean.TRUE.equals(enabled));
				});

		connectionsManager.keepAwake().observe(getViewLifecycleOwner(),
				enabled -> {
					if (keepAwakeSwitch.isPressed()) return;
					keepAwakeSwitch.setChecked(Boolean.TRUE.equals(enabled));
				});

		connectionsManager.debugCountry().observe(getViewLifecycleOwner(),
				value -> debugCountryValue.setText(
						value == null || value.trim().isEmpty()
								? getString(R.string.tor_debug_country_none)
								: value.trim().toUpperCase(
								java.util.Locale.US)));

		pluginViewModel.getPluginEnabledSetting(I2pConstants.ID).observe(
				getViewLifecycleOwner(), enabled -> {
					i2pSwitch.setOnCheckedChangeListener(null);
					i2pSwitch.setChecked(Boolean.TRUE.equals(enabled));
					i2pSwitch.setOnCheckedChangeListener(
							(buttonView, isChecked) -> {
								if (buttonView.isPressed()) {
									onI2pToggle(isChecked);
								}
							});
					i2pDirectReseedCard.setVisibility(
							IS_DEBUG_BUILD && Boolean.TRUE.equals(enabled)
									? View.VISIBLE : View.GONE);
				});

		pluginViewModel.getI2pDirectReseedSetting().observe(
				getViewLifecycleOwner(), enabled -> {
					i2pDirectReseedSwitch.setOnCheckedChangeListener(null);
					i2pDirectReseedSwitch.setChecked(
							Boolean.TRUE.equals(enabled));
					i2pDirectReseedSwitch.setOnCheckedChangeListener(
							(buttonView, isChecked) -> {
								if (buttonView.isPressed()) {
									onDirectReseedToggle(isChecked);
								}
							});
				});
	}

	static int torMethodIndex(String[] values, @Nullable String value) {
		for (int i = 0; i < values.length; i++) {
			if (values[i].equals(value)) return i;
		}
		return 0;
	}

	private void setupTorMethodCards(View root) {
		for (int i = 0; i < TOR_METHOD_CARDS.length; i++) {
			View card = root.findViewById(TOR_METHOD_CARDS[i]);
			torMethodCards[i] = card;
			int choice = i;
			card.setOnClickListener(v -> chooseTorMethod(choice));
			ViewCompat.setAccessibilityDelegate(card,
					new AccessibilityDelegateCompat() {
						@Override
						public void onInitializeAccessibilityNodeInfo(
								View host,
								AccessibilityNodeInfoCompat info) {
							super.onInitializeAccessibilityNodeInfo(host,
									info);
							info.setClassName(RadioButton.class.getName());
							info.setCheckable(true);
							info.setChecked(host.isSelected());
						}
					});
		}
		updateTorNetworkDisplay(connectionsManager.torNetwork().getValue());
	}

	private void chooseTorMethod(int choice) {
		if (choice >= torNetworkValues.length) return;
		String newValue = torNetworkValues[choice];
		connectionsManager.torStore.putString(PREF_TOR_NETWORK, newValue);
		updateTorNetworkDisplay(newValue);
	}

	private void updateTorNetworkDisplay(@Nullable String value) {
		int selected = torMethodIndex(torNetworkValues, value);
		for (int i = 0; i < torMethodCards.length; i++) {
			View card = torMethodCards[i];
			if (card == null) continue;
			card.setSelected(i == selected);
			((RadioButton) card.findViewById(TOR_METHOD_MARKS[i]))
					.setChecked(i == selected);
		}
	}

	private void showBridges() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new BridgesFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showFlightDeck() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer,
						new com.professor.zerion.android.flightdeck
								.FlightDeckFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showRenewalWaiting() {
		requireActivity().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, new RenewalWaitingFragment())
				.addToBackStack(null)
				.commit();
	}

	private void showDebugCountryDialog() {
		Context context = requireContext();
		EditText input = new EditText(context);
		input.setInputType(InputType.TYPE_CLASS_TEXT
				| InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		input.setHint(R.string.tor_debug_country_hint);
		String current = connectionsManager.debugCountry().getValue();
		if (current != null) input.setText(current);
		new SecureAlertDialogBuilder(context)
				.setTitle(R.string.tor_debug_country_title)
				.setView(input)
				.setPositiveButton(R.string.ok, (dialog, which) -> {
					String value = input.getText().toString().trim();
					if (!value.isEmpty() && !value.matches("[A-Za-z]{2}")) {
						return;
					}
					connectionsManager.torStore.putString(
							TorConstants.PREF_TOR_DEBUG_COUNTRY,
							value.toUpperCase(java.util.Locale.US));
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	static String customBridgesSummary(android.content.res.Resources res,
			@Nullable String value) {
		int count = 0;
		if (value != null) {
			for (String line : value.split("\\r?\\n")) {
				if (!line.trim().isEmpty()) count++;
			}
		}
		if (count == 0) {
			return res.getString(R.string.tor_custom_bridges_summary_none);
		}
		int usable = org.zerionproject.transport.TorBridgeConfigurator
				.parseCustomBridges(value).size();
		String summary = res.getQuantityString(
				R.plurals.tor_custom_bridges_summary_set, usable, usable);
		if (usable == count) return summary;
		return summary + "\n" + res.getString(
				R.string.tor_custom_bridges_unusable, count - usable, count);
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.network_settings_title);
		refreshRenewalWait();
		if (offlineModeSwitch != null) {
			offlineModeSwitch.setChecked(pluginManager.isOfflineMode());
		}
		refreshMeshSwitch();
	}

	private void refreshRenewalWait() {
		if (renewalWaitingCard == null) return;
		ioExecutor.execute(() -> {
			java.util.List<RenewalWaitList.Row> rows =
					RenewalWaitList.load(connectionDiagnostics, contactManager);
			if (getActivity() == null) return;
			requireActivity().runOnUiThread(() -> showRenewalWait(rows));
		});
	}

	private void showRenewalWait(java.util.List<RenewalWaitList.Row> rows) {
		if (renewalWaitingCard == null || getContext() == null) return;
		int waiting = rows.size();
		renewalWaitingCount.setText(getResources().getQuantityString(
				R.plurals.sy_renewal_waiting_on, waiting, waiting));
		renewalWaitingCard.setVisibility(rows.isEmpty() ? View.GONE
				: View.VISIBLE);
	}

	private void showRotateOnionDialog() {
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.pref_rotate_onion_confirm_title)
				.setMessage(R.string.pref_rotate_onion_confirm_message)
				.setPositiveButton(R.string.pref_rotate_onion_confirm_action,
						(dialog, which) -> triggerRotation())
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void triggerRotation() {
		Context appContext = requireContext().getApplicationContext();
		ioExecutor.execute(() -> {
			OnionRotationRequest.Result result =
					OnionRotationRequest.run(b4OnionRotation);
			if (getActivity() == null) return;
			requireActivity().runOnUiThread(() -> {
				if (getContext() == null) return;
				if (result.outcome == OnionRotationRequest.Outcome.STARTED
						&& result.onion != null) {
					new ViewModelProvider(requireActivity(), viewModelFactory)
							.get(com.professor.zerion.android.navdrawer
									.PluginViewModel.class)
							.refreshTorState();
					new SecureAlertDialogBuilder(requireContext())
							.setTitle(R.string.pref_rotate_onion_success_title)
							.setMessage(getString(
									R.string.pref_rotate_onion_success_message,
									result.onion + ".onion"))
							.setPositiveButton(android.R.string.ok, null)
							.show();
				} else {
					Toast.makeText(appContext, result.outcome
									== OnionRotationRequest.Outcome.ALREADY_RUNNING
									? R.string.pref_rotate_onion_already_running
									: R.string.pref_rotate_onion_failed,
							Toast.LENGTH_LONG).show();
				}
			});
		});
	}

}
