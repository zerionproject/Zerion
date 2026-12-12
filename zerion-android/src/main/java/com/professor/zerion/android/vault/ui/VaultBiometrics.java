package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.crypto.Cipher;

import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class VaultBiometrics {

	interface Opened {
		void with(Cipher authenticated);
	}

	private VaultBiometrics() {
	}

	static boolean available(Context ctx) {
		return BiometricManager.from(ctx).canAuthenticate(
				BiometricManager.Authenticators.BIOMETRIC_STRONG)
				== BiometricManager.BIOMETRIC_SUCCESS;
	}

	static void ask(Fragment host, Cipher opener, Opened opened) {
		BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo
				.Builder()
				.setTitle(host.getString(R.string.vault_biometric_prompt_title))
				.setSubtitle(host.getString(
						R.string.vault_biometric_prompt_subtitle))
				.setNegativeButtonText(host.getString(
						R.string.vault_biometric_use_password))
				.setAllowedAuthenticators(
						BiometricManager.Authenticators.BIOMETRIC_STRONG)
				.setConfirmationRequired(true)
				.build();
		BiometricPrompt prompt = new BiometricPrompt(host,
				ContextCompat.getMainExecutor(host.requireContext()),
				new BiometricPrompt.AuthenticationCallback() {
					@Override
					public void onAuthenticationSucceeded(
							BiometricPrompt.AuthenticationResult result) {
						BiometricPrompt.CryptoObject crypto =
								result.getCryptoObject();
						Cipher cipher = crypto == null ? null
								: crypto.getCipher();
						if (cipher != null && host.isAdded()) {
							opened.with(cipher);
						}
					}
				});
		prompt.authenticate(info, new BiometricPrompt.CryptoObject(opener));
	}
}
