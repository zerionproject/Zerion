package com.professor.zerion.android.account;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.settings.Settings;

import androidx.annotation.StringRes;

import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK_SIGN_OUT;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_SCREEN_LOCK_TIMEOUT;

@NotNullByDefault
public enum LockTimeoutAction {

	NONE, LOCK, SIGN_OUT;

	public static LockTimeoutAction of(int timeoutMinutes, int timeoutNever,
			boolean signOutChosen) {
		if (timeoutMinutes == timeoutNever) return NONE;
		return signOutChosen ? SIGN_OUT : LOCK;
	}

	public static LockTimeoutAction of(Settings settings, int timeoutNever,
			int timeoutDefault) {
		return of(settings.getInt(PREF_SCREEN_LOCK_TIMEOUT, timeoutDefault),
				timeoutNever, signOutChosen(settings));
	}

	public static boolean signOutChosen(Settings settings) {
		return settings.getBoolean(PREF_SCREEN_LOCK_SIGN_OUT, false);
	}

	@StringRes
	public static int summary(boolean signOutChosen) {
		return signOutChosen ? R.string.sz_lock_timeout_sign_out_summary
				: R.string.pref_lock_timeout_action_lock;
	}
}
