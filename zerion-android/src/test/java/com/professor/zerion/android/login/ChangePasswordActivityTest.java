package com.professor.zerion.android.login;

import android.widget.Button;
import android.widget.EditText;

import com.google.android.material.textfield.TextInputLayout;

import org.zerionproject.core.api.crypto.DecryptionResult;
import com.professor.zerion.R;
import com.professor.zerion.android.viewmodel.MutableLiveEvent;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static android.os.Looper.getMainLooper;
import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertTrue;
import static org.zerionproject.core.api.crypto.DecryptionResult.SUCCESS;
import static org.zerionproject.core.api.crypto.PasswordStrengthEstimator.NONE;
import static org.zerionproject.core.api.crypto.PasswordStrengthEstimator.QUITE_STRONG;
import static org.zerionproject.core.api.crypto.PasswordStrengthEstimator.QUITE_WEAK;
import static org.zerionproject.core.api.crypto.PasswordStrengthEstimator.STRONG;
import static org.zerionproject.core.api.crypto.PasswordStrengthEstimator.WEAK;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class ChangePasswordActivityTest {

	private ChangePasswordActivity changePasswordActivity;
	private TextInputLayout passwordConfirmationWrapper;
	private EditText currentPassword;
	private EditText newPassword;
	private EditText newPasswordConfirmation;
	private StrengthMeter strengthMeter;
	private Button changePasswordButton;

	@Mock
	private ChangePasswordViewModel viewModel;

	@Before
	public void setUp() {
		com.professor.zerion.android.security.TestAndroidKeyStore.register();
		MockitoAnnotations.initMocks(this);
		changePasswordActivity =
				Robolectric.setupActivity(ChangePasswordActivity.class);
		changePasswordActivity.viewModel = viewModel;
		passwordConfirmationWrapper = changePasswordActivity
				.findViewById(R.id.new_password_confirm_wrapper);
		currentPassword = changePasswordActivity
				.findViewById(R.id.current_password_entry);
		newPassword = changePasswordActivity
				.findViewById(R.id.new_password_entry);
		newPasswordConfirmation = changePasswordActivity
				.findViewById(R.id.new_password_confirm);
		strengthMeter = changePasswordActivity
				.findViewById(R.id.strength_meter);
		changePasswordButton = changePasswordActivity
				.findViewById(R.id.change_password);
	}

	private void testStrengthMeter(String pass, float strength, int color) {
		newPassword.setText(pass);
		assertEquals(strengthMeter.getProgress(),
				(int) (strengthMeter.getMax() * strength));
		assertEquals(color, strengthMeter.getColor());
	}

	@Test
	public void testPasswordMatchUI() {

		newPassword.setText("really.safe.password");
		newPasswordConfirmation.setText("really.safe.pass");
		assertFalse(changePasswordButton.isEnabled());
		assertEquals(passwordConfirmationWrapper.getError(),
				changePasswordActivity
						.getString(R.string.passwords_do_not_match));

		newPassword.setText("really.safe.pass");
		newPasswordConfirmation.setText("really.safe.pass");

		assertNotEquals(passwordConfirmationWrapper.getError(),
				changePasswordActivity
						.getString(R.string.passwords_do_not_match));

		assertFalse(changePasswordButton.isEnabled());
	}

	@Test
	public void testChangePasswordUI() {
		when(viewModel.estimatePasswordStrength(any(char[].class)))
				.thenReturn(STRONG);
		when(viewModel.acceptable(any(char[].class))).thenReturn(true);
		MutableLiveEvent<DecryptionResult> result = new MutableLiveEvent<>();
		when(viewModel.changePassword(any(char[].class), any(char[].class)))
				.thenReturn(result);
		currentPassword.setText("old.password");
		newPassword.setText("really.safe.password");
		newPasswordConfirmation.setText("really.safe.password");
		assertTrue(changePasswordButton.isEnabled());
		changePasswordButton.performClick();
		verify(viewModel, times(1)).changePassword(
				any(char[].class), any(char[].class));

		result.postEvent(SUCCESS);
		shadowOf(getMainLooper()).idle();
		assertTrue(changePasswordActivity.isFinishing());
	}

	@Test
	public void usedUpChecksAreShownAsSuchAndNotAsAWrongPassword() {
		when(viewModel.estimatePasswordStrength(any(char[].class)))
				.thenReturn(STRONG);
		when(viewModel.acceptable(any(char[].class))).thenReturn(true);
		when(viewModel.takeChecksUsedUp()).thenReturn(true);
		MutableLiveEvent<DecryptionResult> result = new MutableLiveEvent<>();
		when(viewModel.changePassword(any(char[].class), any(char[].class)))
				.thenReturn(result);
		currentPassword.setText("old.password");
		newPassword.setText("really.safe.password");
		newPasswordConfirmation.setText("really.safe.password");
		changePasswordButton.performClick();

		result.postEvent(DecryptionResult.KEY_REPLACEMENT_FAILED);
		shadowOf(getMainLooper()).idle();

		assertFalse(changePasswordActivity.isFinishing());
		TextInputLayout newWrapper = changePasswordActivity
				.findViewById(R.id.new_password_entry_wrapper);
		TextInputLayout currentWrapper = changePasswordActivity
				.findViewById(R.id.current_password_entry_wrapper);
		assertEquals("The password was checked too often. Try again later.",
				String.valueOf(newWrapper.getError()));
		assertTrue(currentWrapper.getError() == null);
	}

	@Test
	public void testStrengthMeterUI() {
		Assert.assertNotNull(changePasswordActivity);
		when(viewModel.estimatePasswordStrength(any(char[].class)))
				.thenAnswer(invocation -> {
					char[] pw = invocation.getArgument(0);
					String s = new String(pw);
					if ("strong".equals(s)) return STRONG;
					if ("qstrong".equals(s)) return QUITE_STRONG;
					if ("qweak".equals(s)) return QUITE_WEAK;
					if ("weak".equals(s)) return WEAK;
					return NONE;
				});
		testStrengthMeter("strong", STRONG, StrengthMeter.GREEN);
		testStrengthMeter("qstrong", QUITE_STRONG, StrengthMeter.LIME);
		testStrengthMeter("qweak", QUITE_WEAK, StrengthMeter.YELLOW);
		testStrengthMeter("weak", WEAK, StrengthMeter.ORANGE);
		testStrengthMeter("empty", NONE, StrengthMeter.RED);
	}
}
