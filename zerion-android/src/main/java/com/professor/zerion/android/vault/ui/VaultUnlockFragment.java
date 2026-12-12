package com.professor.zerion.android.vault.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.lifecycle.ViewModelProvider;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class VaultUnlockFragment extends BaseFragment {

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private VaultViewModel viewModel;

	private SecurePasswordEditText passwordInput;
	private TextInputLayout passwordLayout;
	private Button unlockButton;
	private ProgressBar progressBar;
	private TextView titleText;
	private TextView subtitleText;
	private View biometricButton;

	public static VaultUnlockFragment newInstance() {
		return new VaultUnlockFragment();
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		View view = inflater.inflate(R.layout.fragment_vault_unlock, container, false);

		passwordInput = view.findViewById(R.id.vault_password_input);
		passwordLayout = view.findViewById(R.id.vault_password_layout);
		unlockButton = view.findViewById(R.id.vault_unlock_button);
		progressBar = view.findViewById(R.id.progress_bar);
		titleText = view.findViewById(R.id.vault_unlock_title_text);
		subtitleText = view.findViewById(R.id.vault_unlock_subtitle_text);
		biometricButton = view.findViewById(R.id.vault_biometric_button);

		IncognitoInputHelper.configurePasswordField(passwordInput);

		return view;
	}

	@Override
	public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(VaultViewModel.class);

		viewModel.clearMessages();
		setupUnlockButton();
		setupPasswordInput();
		observeViewModel();
		biometricButton.setOnClickListener(v -> askForBiometrics());
	}

	@Override
	public void onResume() {
		super.onResume();
		showBiometricButton();
	}

	private void showBiometricButton() {
		boolean choosing = Boolean.TRUE.equals(
				viewModel.getUnlockConfirmation().getValue())
				|| Boolean.TRUE.equals(
						viewModel.getUnlockNewPassword().getValue());
		boolean offered = !choosing && viewModel.canUnlockWithBiometrics()
				&& VaultBiometrics.available(requireContext());
		biometricButton.setVisibility(offered ? View.VISIBLE : View.GONE);
	}

	private void askForBiometrics() {
		javax.crypto.Cipher opener = viewModel.biometricOpener();
		if (opener == null) {
			showBiometricButton();
			passwordLayout.setError(
					getString(R.string.vault_biometric_use_password_now));
			return;
		}
		VaultBiometrics.ask(this, opener, authenticated -> {
			setInputsEnabled(false);
			viewModel.unlockWithBiometrics(authenticated);
		});
	}

	private void setupPasswordInput() {
		passwordInput.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE ||
					actionId == EditorInfo.IME_ACTION_GO) {
				unlockVault();
				return true;
			}
			return false;
		});

		passwordInput.addTextChangedListener(new SimpleTextWatcher() {
			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
				passwordLayout.setError(null);
			}
		});
	}

	private void setupUnlockButton() {
		unlockButton.setOnClickListener(v -> unlockVault());
	}

	private void unlockVault() {
		if (passwordInput.isPasswordEmpty()) {
			passwordLayout.setError(getString(R.string.vault_password_required));
			return;
		}

		char[] password = passwordInput.getPasswordChars();

		setInputsEnabled(false);

		viewModel.unlockVault(password);

		passwordInput.clearPassword();
	}

	private void observeViewModel() {
		viewModel.getIsLoading().observe(getViewLifecycleOwner(), isLoading -> {
			progressBar.setVisibility(isLoading ? View.VISIBLE : View.GONE);
			setInputsEnabled(!isLoading);
			if (!isLoading) showBiometricButton();
		});

		viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> {
			if (error != null && !error.isEmpty()) {
				passwordInput.clearPassword();
				passwordLayout.setError(error);
				passwordInput.requestFocus();
				passwordLayout.animate()
						.translationX(-10f)
						.setDuration(50)
						.withEndAction(() -> {
							passwordLayout.animate()
									.translationX(10f)
									.setDuration(50)
									.withEndAction(() -> {
										passwordLayout.animate()
												.translationX(0f)
												.setDuration(50)
												.start();
									})
									.start();
						})
						.start();
			}
		});

		viewModel.getUnlockConfirmation().observe(getViewLifecycleOwner(),
				asked -> showConfirmation());
		viewModel.getUnlockNewPassword().observe(getViewLifecycleOwner(),
				asked -> showConfirmation());

		viewModel.getVaultState().observe(getViewLifecycleOwner(), state -> {
			if (state == VaultViewModel.VaultState.UNLOCKED) {
				if (getActivity() instanceof VaultActivity
						&& ((VaultActivity) getActivity()).isPickerMode()) {
					return;
				}
				android.view.ViewParent parent = requireView().getParent();
				if (!(parent instanceof android.view.ViewGroup)) return;
				int containerId = ((android.view.ViewGroup) parent).getId();
				if (containerId == View.NO_ID) return;
				VaultDashboardFragment fragment = VaultDashboardFragment.newInstance();
				com.professor.zerion.android.util.UiUtils.showFragment(
						getParentFragmentManager(), fragment,
						fragment.getUniqueTag(), false, containerId);
			}
		});
	}

	private void showConfirmation() {
		boolean confirming = Boolean.TRUE.equals(
				viewModel.getUnlockConfirmation().getValue());
		boolean choosing = Boolean.TRUE.equals(
				viewModel.getUnlockNewPassword().getValue());
		String shownTitle = titleText.getText().toString();
		String shownMessage = subtitleText.getText().toString();
		titleText.setText(choosing ? R.string.vault_unlock_new_password_title
				: confirming ? R.string.vault_unlock_confirm_title
				: R.string.vault_unlock_title);
		subtitleText.setText(choosing && confirming
				? R.string.vault_unlock_new_password_again
				: choosing ? R.string.vault_unlock_new_password_message
				: confirming ? R.string.vault_unlock_confirm_message
				: R.string.vault_unlock_subtitle);
		boolean newTitle = !shownTitle.equals(titleText.getText().toString());
		boolean newMessage =
				!shownMessage.equals(subtitleText.getText().toString());
		if (newMessage && (confirming || (choosing && newTitle))) {
			passwordInput.clearPassword();
			passwordLayout.setError(null);
			passwordInput.requestFocus();
			subtitleText.announceForAccessibility(subtitleText.getText());
		}
		showBiometricButton();
	}

	private void setInputsEnabled(boolean enabled) {
		passwordInput.setEnabled(enabled);
		unlockButton.setEnabled(enabled);
		biometricButton.setEnabled(enabled);
	}

	@Override
	public void onStop() {
		if (viewModel != null) {
			viewModel.discardUnlockConfirmation();
		}
		super.onStop();
	}

	@Override
	public String getUniqueTag() {
		return "VaultUnlockFragment";
	}

	private abstract static class SimpleTextWatcher implements android.text.TextWatcher {
		@Override
		public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

		@Override
		public void afterTextChanged(android.text.Editable s) {}
	}
}