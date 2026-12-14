package com.professor.zerion.android.account;

import com.professor.zerion.R;

import org.junit.Test;
import org.zerionproject.core.api.settings.Settings;

import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK_SIGN_OUT;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK_TIMEOUT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class LockTimeoutActionTest {

	private static final int NEVER = -1;
	private static final int DEFAULT = 5;

	@Test
	public void anAccountThatNeverChoseLocksAsBefore() {
		assertEquals(LockTimeoutAction.LOCK,
				LockTimeoutAction.of(new Settings(), NEVER, DEFAULT));
		assertFalse(LockTimeoutAction.signOutChosen(new Settings()));
	}

	@Test
	public void lockStaysLock() {
		Settings s = new Settings();
		s.putInt(PREF_SCREEN_LOCK_TIMEOUT, 15);
		s.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, false);
		assertEquals(LockTimeoutAction.LOCK,
				LockTimeoutAction.of(s, NEVER, DEFAULT));
	}

	@Test
	public void signOutIsUsedWhenChosen() {
		Settings s = new Settings();
		s.putInt(PREF_SCREEN_LOCK_TIMEOUT, 15);
		s.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, true);
		assertEquals(LockTimeoutAction.SIGN_OUT,
				LockTimeoutAction.of(s, NEVER, DEFAULT));
	}

	@Test
	public void signOutAppliesToTheDefaultTimeout() {
		Settings s = new Settings();
		s.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, true);
		assertEquals(LockTimeoutAction.SIGN_OUT,
				LockTimeoutAction.of(s, NEVER, DEFAULT));
	}

	@Test
	public void neverMeansNoSignOutAndNoLock() {
		Settings s = new Settings();
		s.putInt(PREF_SCREEN_LOCK_TIMEOUT, NEVER);
		s.putBoolean(PREF_SCREEN_LOCK_SIGN_OUT, true);
		assertEquals(LockTimeoutAction.NONE,
				LockTimeoutAction.of(s, NEVER, DEFAULT));
		assertEquals(LockTimeoutAction.NONE,
				LockTimeoutAction.of(NEVER, NEVER, false));
	}

	@Test
	public void theSignOutSummaryStatesWhatItCosts() {
		assertEquals(R.string.sz_lock_timeout_sign_out_summary,
				LockTimeoutAction.summary(true));
		assertEquals(R.string.pref_lock_timeout_action_lock,
				LockTimeoutAction.summary(false));
	}
}
