package com.professor.zerion.android.settings;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.professor.zerion.R;
import com.professor.zerion.android.decoy.DecoyConfig;
import com.professor.zerion.android.security.SecurityManager;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.zerionproject.core.api.account.AccountManager;

import java.util.Arrays;
import java.util.concurrent.Executor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import static com.professor.zerion.android.AppModule.getAndroidComponent;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class DecoyFragment extends Fragment {

	@Nullable
	Executor io;
	private final Handler mainHandler = new Handler(Looper.getMainLooper());

	@Nullable
	AccountManager accountManager;

	private boolean unlocked;
	private int previousInputMode;
	private final StoredToggle toggles = new StoredToggle();

	private MaterialSwitch decoySwitch;
	private TextInputEditText codeInput;
	private TextInputEditText confirmInput;
	private TextView codeState;
	private View saveButton;

	static DecoyFragment unlocked() {
		DecoyFragment fragment = new DecoyFragment();
		fragment.unlocked = true;
		return fragment;
	}

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		if (io == null) io = getAndroidComponent(context).ioExecutor();
	}

	Executor passwordExecutor() {
		Executor e = io;
		if (e == null) throw new IllegalStateException();
		return e;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.st_fragment_decoy, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		decoySwitch = view.findViewById(R.id.decoy_switch);
		codeInput = view.findViewById(R.id.st_decoy_code_input);
		confirmInput = view.findViewById(R.id.st_decoy_confirm_input);
		codeState = view.findViewById(R.id.st_decoy_code_state);
		saveButton = view.findViewById(R.id.st_decoy_save);
		com.professor.zerion.android.vault.ui.IncognitoInputHelper
				.install(view);

		toggles.show(decoySwitch, DecoyConfig.isEnabled(requireContext()));
		toggles.bind(decoySwitch, (button, on) -> onDecoyToggled(on));
		saveButton.setOnClickListener(v -> saveCode());
		showCodeState();
		showUnlocked();
		blockScreenshots();
		keepSaveAboveKeyboard();
		if (!unlocked) askForPassword();
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.decoy_title);
	}

	@Override
	public void onResume() {
		super.onResume();
		blockScreenshots();
		showCodeState();
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		clear(codeInput);
		clear(confirmInput);
		securityManager().applyScreenshotProtection(requireActivity());
		Window window = requireActivity().getWindow();
		WindowManager.LayoutParams attrs = window.getAttributes();
		attrs.softInputMode = previousInputMode;
		window.setAttributes(attrs);
	}

	private SecurityManager securityManager() {
		return getAndroidComponent(requireContext()).securityManager();
	}

	private void blockScreenshots() {
		securityManager().applyScreenshotProtection(requireActivity(), true);
	}

	private void keepSaveAboveKeyboard() {
		Window window = requireActivity().getWindow();
		previousInputMode = window.getAttributes().softInputMode;
		window.setSoftInputMode(
				WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
						| (previousInputMode & WindowManager.LayoutParams
						.SOFT_INPUT_MASK_STATE));
	}

	private void askForPassword() {
		AccountManager account = accountManager != null ? accountManager
				: getAndroidComponent(requireContext()).accountManager();
		AccountPasswordGate.prompt(requireContext(), account,
				passwordExecutor(), mainHandler,
				R.string.settings_password_required_title,
				R.string.settings_password_required_message,
				() -> {
					if (!isAdded()) return;
					unlocked = true;
					showUnlocked();
				}, () -> {
					if (isAdded()) leave();
				});
	}

	private void leave() {
		FragmentManager fm = requireActivity().getSupportFragmentManager();
		if (fm.isStateSaved()) return;
		if (fm.getBackStackEntryCount() > 0) {
			fm.popBackStack();
		} else {
			requireActivity().finish();
		}
	}

	private void showUnlocked() {
		decoySwitch.setEnabled(unlocked);
		codeInput.setEnabled(unlocked);
		confirmInput.setEnabled(unlocked);
		saveButton.setEnabled(unlocked);
	}

	private void showCodeState() {
		boolean has = DecoyConfig.hasUnlockCode(requireContext());
		codeState.setText(has ? R.string.decoy_set_code_summary_set
				: R.string.decoy_set_code_summary_unset);
		android.app.Activity activity = getActivity();
		if (activity instanceof SettingsActivity && isResumed()) {
			((SettingsActivity) activity).showHeaderChip(this,
					getString(has ? R.string.st_decoy_chip_set
							: R.string.st_decoy_chip_unset),
					has ? R.drawable.ic_dot_success
							: R.drawable.ic_dot_warning);
		}
	}

	private void onDecoyToggled(boolean on) {
		if (!unlocked) {
			toggles.show(decoySwitch, !on);
			return;
		}
		if (on && !DecoyConfig.hasUnlockCode(requireContext())) {
			toggles.show(decoySwitch, false);
			Toast.makeText(requireContext(),
					R.string.decoy_set_code_required,
					Toast.LENGTH_LONG).show();
			return;
		}
		DecoyConfig.setEnabled(requireContext(), on);
	}

	private void saveCode() {
		if (!unlocked) return;
		char[] a = readChars(codeInput);
		char[] b = readChars(confirmInput);
		if (a.length == 0) {
			Arrays.fill(a, '\0');
			Arrays.fill(b, '\0');
			Toast.makeText(requireContext(),
					R.string.decoy_set_code_empty,
					Toast.LENGTH_SHORT).show();
			return;
		}
		if (!Arrays.equals(a, b)) {
			Arrays.fill(a, '\0');
			Arrays.fill(b, '\0');
			Toast.makeText(requireContext(),
					R.string.decoy_set_code_mismatch,
					Toast.LENGTH_SHORT).show();
			return;
		}
		Arrays.fill(b, '\0');
		Context appContext = requireContext().getApplicationContext();
		Toast.makeText(requireContext(),
				R.string.decoy_set_code_saving,
				Toast.LENGTH_SHORT).show();
		clear(codeInput);
		clear(confirmInput);
		saveButton.setEnabled(false);
		if (!Handoff.accepted(passwordExecutor(), () -> {
			try {
				DecoyConfig.setUnlockCode(appContext, a);
				mainHandler.post(() -> {
					if (!isAdded() || getView() == null) return;
					saveButton.setEnabled(unlocked);
					showCodeState();
					Toast.makeText(requireContext(),
							R.string.decoy_set_code_saved,
							Toast.LENGTH_SHORT).show();
				});
			} finally {
				Arrays.fill(a, '\0');
			}
		})) {
			Arrays.fill(a, '\0');
			saveButton.setEnabled(unlocked);
			Toast.makeText(requireContext(),
					R.string.security_settings_not_saved,
					Toast.LENGTH_SHORT).show();
		}
	}

	private static void clear(@Nullable TextInputEditText input) {
		if (input == null) return;
		Editable e = input.getText();
		if (e != null) e.clear();
	}

	private static char[] readChars(TextInputEditText input) {
		Editable e = input.getText();
		if (e == null) return new char[0];
		char[] out = new char[e.length()];
		e.getChars(0, e.length(), out, 0);
		return out;
	}
}
