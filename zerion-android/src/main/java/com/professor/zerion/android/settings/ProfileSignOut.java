package com.professor.zerion.android.settings;

import android.content.Context;

import com.professor.zerion.android.account.BackgroundSignOut;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class ProfileSignOut {

	private ProfileSignOut() {
	}

	static void signOutAndRestart(Context appContext) {
		ProfilesFragment.scheduleRestart(appContext);
		BackgroundSignOut.signOut(appContext);
	}
}
