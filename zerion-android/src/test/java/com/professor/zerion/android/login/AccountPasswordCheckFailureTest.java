package com.professor.zerion.android.login;

import org.junit.Test;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.DecryptionResult;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class AccountPasswordCheckFailureTest {

	private final AccountManager am = mock(AccountManager.class);

	private static void assertWiped(char[] typed) {
		for (char c : typed) assertEquals(0, c);
	}

	@Test
	public void runningOutOfMemoryInTheAttemptIsAFailureNotACrash() {
		char[] typed = "typed".toCharArray();
		AccountPasswordCheck.Result r = new AccountPasswordCheck(am,
				p -> false).check(typed, p -> {
			throw new OutOfMemoryError("injected");
		});
		assertEquals(AccountPasswordCheck.Outcome.FAILED, r.outcome);
		assertEquals(0, r.lockedMs);
		assertWiped(typed);
	}

	@Test
	public void anAttemptCounterThatCannotBeReadIsAFailureNotACrash() {
		when(am.signInLockoutRemainingMs())
				.thenThrow(new IllegalStateException("injected"));
		char[] typed = "typed".toCharArray();
		int[] attempts = new int[1];
		AccountPasswordCheck.Result r = new AccountPasswordCheck(am,
				p -> false).check(typed, p -> attempts[0]++);
		assertEquals(AccountPasswordCheck.Outcome.FAILED, r.outcome);
		assertEquals("nothing is tried without the counter", 0, attempts[0]);
		assertWiped(typed);
	}

	@Test
	public void aFailureWhileSettlingARefusalIsAFailureNotACrash() {
		when(am.signInLockoutRemainingMs()).thenReturn(0L)
				.thenThrow(new IllegalStateException("injected"));
		AccountPasswordCheck.Result r = new AccountPasswordCheck(am,
				p -> false).check("typed".toCharArray(), p -> {
			throw new DecryptionException(DecryptionResult.INVALID_PASSWORD);
		});
		assertEquals(AccountPasswordCheck.Outcome.FAILED, r.outcome);
	}

	@Test
	public void theWipePasswordStillWinsWhenTheAttemptBreaks() {
		AccountPasswordCheck.Result r = new AccountPasswordCheck(am,
				p -> true).check("typed".toCharArray(), p -> {
			throw new OutOfMemoryError("injected");
		});
		assertEquals(AccountPasswordCheck.Outcome.ERASE, r.outcome);
	}

	@Test
	public void anEraseRequestStillWinsWhenTheAttemptBreaks() {
		when(am.isEraseRequested()).thenReturn(false).thenReturn(true);
		AccountPasswordCheck.Result r = new AccountPasswordCheck(am,
				p -> false).check("typed".toCharArray(), p -> {
			throw new OutOfMemoryError("injected");
		});
		assertEquals(AccountPasswordCheck.Outcome.ERASE, r.outcome);
	}

	@Test
	public void aKeystoreRefusalIsUnavailableAndDamageIsDamage() {
		AccountPasswordCheck check = new AccountPasswordCheck(am, p -> false);
		assertEquals(AccountPasswordCheck.Outcome.UNAVAILABLE,
				check.check("typed".toCharArray(), p -> {
					throw new DecryptionException(
							DecryptionResult.KEY_STRENGTHENER_ERROR);
				}).outcome);
		assertEquals(AccountPasswordCheck.Outcome.DAMAGED,
				check.check("typed".toCharArray(), p -> {
					throw new DecryptionException(
							DecryptionResult.KEY_FILES_DAMAGED);
				}).outcome);
	}
}
