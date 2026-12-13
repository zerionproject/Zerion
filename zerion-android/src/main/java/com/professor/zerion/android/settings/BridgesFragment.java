package com.professor.zerion.android.settings;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.textfield.TextInputEditText;
import com.professor.zerion.R;
import com.professor.zerion.android.navdrawer.PluginViewModel;
import com.professor.zerion.android.util.ActionSheet;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import static com.professor.zerion.android.AppModule.getAndroidComponent;
import static org.zerionproject.core.api.plugin.TorConstants.PREF_TOR_CUSTOM_BRIDGES;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class BridgesFragment extends Fragment {

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private ConnectionsManager connectionsManager;
	private PluginViewModel pluginViewModel;

	private TextView status;
	private TextView helperValue;
	private TextInputEditText bridgesInput;
	private TextView bridgesSummary;
	private boolean inputFilled;

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		getAndroidComponent(context).inject(this);
		ViewModelProvider provider =
				new ViewModelProvider(requireActivity(), viewModelFactory);
		connectionsManager =
				provider.get(SettingsViewModel.class).connectionsManager;
		pluginViewModel = provider.get(PluginViewModel.class);
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_settings_bridges, container,
				false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		status = view.findViewById(R.id.bridges_status);
		helperValue = view.findViewById(R.id.bridges_helper_value);
		bridgesInput = view.findViewById(R.id.bridges_input);
		bridgesSummary = view.findViewById(R.id.bridges_summary);
		inputFilled = false;
		view.findViewById(R.id.bridges_helper_row)
				.setOnClickListener(v -> showHelperChoices());
		view.findViewById(R.id.bridges_save)
				.setOnClickListener(v -> saveBridges());

		connectionsManager.torNetwork().observe(getViewLifecycleOwner(),
				network -> showStatus(status, network));
		connectionsManager.helperTransports().observe(getViewLifecycleOwner(),
				value -> showHelperValue());
		connectionsManager.helperTransportsCountry().observe(
				getViewLifecycleOwner(), value -> showHelperValue());
		connectionsManager.customBridges().observe(getViewLifecycleOwner(),
				this::showStoredBridges);
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.bridges_title);
	}

	@StringRes
	static int statusLabel(@Nullable String network) {
		if (BridgesPageRules.usesBridges(network)) {
			return R.string.bridges_status_with;
		}
		if (BridgesPageRules.avoidsBridges(network)) {
			return R.string.bridges_status_without;
		}
		return R.string.bridges_status_automatic;
	}

	static void showStatus(TextView status, @Nullable String network) {
		status.setText(statusLabel(network));
		status.setCompoundDrawablesRelativeWithIntrinsicBounds(
				BridgesPageRules.usesBridges(network)
						? R.drawable.ic_dot_warning : 0, 0, 0, 0);
	}

	private void showHelperValue() {
		helperValue.setText(HelperTransportsSummary.of(requireContext(),
				connectionsManager.helperTransports().getValue(),
				connectionsManager.helperTransportsCountry().getValue()));
	}

	private void showStoredBridges(@Nullable String value) {
		bridgesSummary.setText(ConnectionsFragment.customBridgesSummary(
				getResources(), value));
		if (inputFilled) return;
		inputFilled = true;
		bridgesInput.setText(value == null ? "" : value);
	}

	private void showHelperChoices() {
		String[] entries = getResources()
				.getStringArray(R.array.tor_helper_setting_names);
		int selected = BridgesPageRules.helperChoice(
				connectionsManager.helperTransports().getValue(),
				entries.length);
		ActionSheet sheet = new ActionSheet(requireContext())
				.title(getString(R.string.tor_helper_title));
		for (int i = 0; i < entries.length; i++) {
			int choice = i;
			sheet.option(entries[i], i == selected,
					() -> pluginViewModel.setHelperTransports(choice));
		}
		sheet.show();
	}

	private void saveBridges() {
		Editable typed = bridgesInput.getText();
		String value = BridgesPageRules.clean(
				typed == null ? null : typed.toString());
		if (value == null) {
			Toast.makeText(requireContext(),
					R.string.tor_custom_bridges_invalid,
					Toast.LENGTH_LONG).show();
			return;
		}
		connectionsManager.torStore.putString(PREF_TOR_CUSTOM_BRIDGES, value);
		bridgesSummary.setText(ConnectionsFragment.customBridgesSummary(
				getResources(), value));
		Toast.makeText(requireContext(), R.string.vault_msg_saved,
				Toast.LENGTH_SHORT).show();
	}

}
