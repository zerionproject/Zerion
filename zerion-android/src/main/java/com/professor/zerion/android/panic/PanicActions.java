package com.professor.zerion.android.panic;

import android.content.SharedPreferences;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

import static com.professor.zerion.android.panic.PanicPreferencesFragment.KEY_LOCK;
import static com.professor.zerion.android.panic.PanicPreferencesFragment.KEY_PURGE;

@NotNullByDefault
public final class PanicActions {

	public enum Choice { SIGN_OUT, WIPE }

	private PanicActions() {
	}

	@Nullable
	public static Choice configured(SharedPreferences uiPrefs) {
		if (uiPrefs.getBoolean(KEY_PURGE, false)) return Choice.WIPE;
		if (uiPrefs.getBoolean(KEY_LOCK, true)) return Choice.SIGN_OUT;
		return null;
	}

	public static Choice forButton(SharedPreferences uiPrefs) {
		Choice c = configured(uiPrefs);
		return c == null ? Choice.SIGN_OUT : c;
	}

	public static boolean buttonWipes(SharedPreferences uiPrefs) {
		return forButton(uiPrefs) == Choice.WIPE;
	}

	static boolean choose(SharedPreferences uiPrefs, Choice choice) {
		return uiPrefs.edit()
				.putBoolean(KEY_LOCK, true)
				.putBoolean(KEY_PURGE, choice == Choice.WIPE)
				.commit();
	}
}
