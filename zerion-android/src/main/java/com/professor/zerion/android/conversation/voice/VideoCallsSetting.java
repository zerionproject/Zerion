package com.professor.zerion.android.conversation.voice;

import android.content.SharedPreferences;

import com.professor.zerion.android.settings.SecurityFragment;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class VideoCallsSetting {

	private VideoCallsSetting() {
	}

	static boolean isEnabled(SharedPreferences profilePrefs) {
		return profilePrefs.getBoolean(
				SecurityFragment.PREF_VIDEO_CALLS_ENABLED, false);
	}

	static void enable(SharedPreferences profilePrefs) {
		profilePrefs.edit().putBoolean(
				SecurityFragment.PREF_VIDEO_CALLS_ENABLED, true).apply();
		if (!profilePrefs.getBoolean(
				SecurityFragment.PREF_VOICE_CALLS_ENABLED, true)) {
			profilePrefs.edit().putBoolean(
					SecurityFragment.PREF_VOICE_CALLS_ENABLED, true).apply();
		}
	}
}
