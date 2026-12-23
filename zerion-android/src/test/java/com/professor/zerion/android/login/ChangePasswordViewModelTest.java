package com.professor.zerion.android.login;

import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.DecryptionResult;
import org.zerionproject.core.api.crypto.PasswordStrengthEstimator;
import org.zerionproject.core.test.BrambleMockTestCase;
import org.zerionproject.core.test.ImmediateExecutor;
import org.jmock.Expectations;
import org.junit.Rule;
import org.junit.Test;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import static org.zerionproject.core.api.crypto.DecryptionResult.KEY_REPLACEMENT_FAILED;
import static org.zerionproject.core.api.crypto.DecryptionResult.KEY_REPLACEMENT_UNCERTAIN;
import static org.zerionproject.core.api.crypto.DecryptionResult.SUCCESS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class ChangePasswordViewModelTest extends BrambleMockTestCase {

	@Rule
	public final InstantTaskExecutorRule rule = new InstantTaskExecutorRule();

	private final AccountManager accountManager =
			context.mock(AccountManager.class);
	private final PasswordStrengthEstimator estimator =
			context.mock(PasswordStrengthEstimator.class);

	private ChangePasswordViewModel viewModel() {
		context.checking(new Expectations() {{
			allowing(accountManager).isEraseRequested();
			will(returnValue(false));
			allowing(accountManager).signInLockoutRemainingMs();
			will(returnValue(0L));
		}});
		ChangePasswordViewModel viewModel = new ChangePasswordViewModel(
				null, accountManager, new ImmediateExecutor(), estimator);
		viewModel.setDuressCheck(typed -> false);
		return viewModel;
	}

	private DecryptionResult changeReportedAs() {
		return viewModel().changePassword("old".toCharArray(),
				"new password".toCharArray()).getLastValue();
	}

	@Test
	public void onlyANormalReturnIsReportedAsSuccess() throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
		}});
		assertEquals(SUCCESS, changeReportedAs());
	}

	@Test
	public void aKeyReplacementFailureIsReportedAsNotChanged()
			throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
			will(throwException(
					new DecryptionException(KEY_REPLACEMENT_FAILED)));
		}});
		assertEquals(KEY_REPLACEMENT_FAILED, changeReportedAs());
	}

	@Test
	public void anUnexpectedExceptionEndsTheWaitWithoutSuccess()
			throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
			will(throwException(new IllegalStateException("injected")));
		}});
		DecryptionResult reported = changeReportedAs();
		assertNotNull("the screen must not wait forever", reported);
		assertEquals(KEY_REPLACEMENT_UNCERTAIN, reported);
	}

	@Test
	public void aRefusedNewPasswordIsReportedAsNotChanged() throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
			will(throwException(new IllegalArgumentException("empty")));
		}});
		assertEquals(KEY_REPLACEMENT_FAILED, changeReportedAs());
	}

	@Test
	public void anErrorEndsTheWaitAsUnknown() throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
			will(throwException(new OutOfMemoryError("injected")));
		}});
		assertEquals(KEY_REPLACEMENT_UNCERTAIN, changeReportedAs());
	}

	@Test
	public void usedUpChecksAreToldApartFromAWrongPassword() throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
			will(throwException(new org.zerionproject.core.account
					.PasswordChecksUsedUpException()));
		}});
		ChangePasswordViewModel viewModel = viewModel();
		assertEquals(KEY_REPLACEMENT_FAILED, viewModel.changePassword(
				"old".toCharArray(), "new password".toCharArray())
				.getLastValue());
		assertEquals("used up true, new password refused false",
				"used up " + viewModel.takeChecksUsedUp()
						+ ", new password refused "
						+ viewModel.takeNewPasswordRefused());
		assertEquals(false, viewModel.takeChecksUsedUp());
	}

	@Test
	public void theWipePasswordIsRefusedAsTheNewAccountPassword()
			throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).verifyPassword(with(any(char[].class)));
			never(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
		}});
		ChangePasswordViewModel viewModel = viewModel();
		viewModel.setDuressCheck(typed ->
				java.util.Arrays.equals(typed, "the wipe one".toCharArray()));
		char[] typedNew = "the wipe one".toCharArray();
		assertEquals(KEY_REPLACEMENT_FAILED, viewModel.changePassword(
				"old".toCharArray(), typedNew).getLastValue());
		assertEquals(true, viewModel.takeNewPasswordRefused());
		assertEquals(false, viewModel.takeChecksUsedUp());
		for (char c : typedNew) assertEquals(0, c);
	}

	@Test
	public void theWipePasswordAsNewPasswordTellsNothingBeforeTheOldOneHolds()
			throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).verifyPassword(with(any(char[].class)));
			will(throwException(new DecryptionException(
					DecryptionResult.INVALID_PASSWORD)));
			never(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
		}});
		ChangePasswordViewModel viewModel = viewModel();
		viewModel.setDuressCheck(typed ->
				java.util.Arrays.equals(typed, "the wipe one".toCharArray()));
		assertEquals(DecryptionResult.INVALID_PASSWORD,
				viewModel.changePassword("wrong old".toCharArray(),
						"the wipe one".toCharArray()).getLastValue());
		assertEquals(false, viewModel.takeNewPasswordRefused());
	}

	@Test
	public void aCheckThatCannotStartIsNotReportedAsAnUncertainChange()
			throws Exception {
		context.checking(new Expectations() {{
			allowing(accountManager).isEraseRequested();
			will(returnValue(false));
			allowing(accountManager).signInLockoutRemainingMs();
			will(throwException(new IllegalStateException("injected")));
			never(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
		}});
		ChangePasswordViewModel viewModel = new ChangePasswordViewModel(
				null, accountManager, new ImmediateExecutor(), estimator);
		viewModel.setDuressCheck(typed -> false);
		assertEquals(DecryptionResult.KEY_STRENGTHENER_ERROR,
				viewModel.changePassword("old".toCharArray(),
						"new password".toCharArray()).getLastValue());
	}

	@Test
	public void theOutcomeIsKeptByTheViewModel() throws Exception {
		context.checking(new Expectations() {{
			oneOf(accountManager).changePassword(with(any(char[].class)),
					with(any(char[].class)));
		}});
		ChangePasswordViewModel viewModel = viewModel();
		viewModel.changePassword("old".toCharArray(),
				"new password".toCharArray());
		assertEquals(SUCCESS, viewModel.getLatestResult().getLastValue());
	}
}
