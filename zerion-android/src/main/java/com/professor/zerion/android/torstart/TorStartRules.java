package com.professor.zerion.android.torstart;

import com.professor.zerion.android.navdrawer.ConnectionChip;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

@NotNullByDefault
final class TorStartRules {

	static final long AUTO_CLOSE_MS = 1500;
	static final long TICK_MS = 1000;

	private static final AtomicBoolean NEW_ACCOUNT = new AtomicBoolean(false);

	private TorStartRules() {
	}

	static void markNewAccount() {
		NEW_ACCOUNT.set(true);
	}

	static boolean takeNewAccount() {
		return NEW_ACCOUNT.getAndSet(false);
	}

	static boolean allowed(@Nullable ConnectionChip.State chip) {
		return chip != ConnectionChip.State.OFFLINE_MODE
				&& chip != ConnectionChip.State.OFFLINE
				&& chip != ConnectionChip.State.PAUSED;
	}

	static boolean showsAfterNewAccount(boolean newAccount,
			@Nullable ConnectionChip.State chip) {
		return newAccount && allowed(chip)
				&& chip != ConnectionChip.State.CONNECTED;
	}

	static boolean opensFromHome(@Nullable ConnectionChip.State chip) {
		return chip == ConnectionChip.State.CONNECTING
				|| chip == ConnectionChip.State.CLOCK;
	}

	static boolean closesBySelf(TorStartSteps steps, boolean bridgesOpen) {
		return steps.published() && !bridgesOpen;
	}

	static long elapsedSeconds(long openedAtMs, long nowMs) {
		return Math.max(0, (nowMs - openedAtMs) / 1000);
	}
}
