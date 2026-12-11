package com.professor.zerion.android.account;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LockScreenRulesTest {

	private static final String JAVA =
			"src/main/java/com/professor/zerion/android/";

	private static String read(String path) throws Exception {
		return new String(Files.readAllBytes(new File(path).toPath()),
				StandardCharsets.UTF_8);
	}

	@Test
	public void theLockScreenOffersUnlockAndSignOut() throws Exception {
		String layout = read("src/main/res/layout/activity_unlock.xml");
		assertTrue(layout.contains("android:id=\"@+id/unlockButton\""));
		assertTrue(layout.contains("android:id=\"@+id/signOutButton\""));
		assertTrue(layout.contains("@string/pref_lock_keys_summary"));
	}

	@Test
	public void theLockScreenStaysOutOfScreenshots() throws Exception {
		String screen = read(JAVA + "account/UnlockActivity.java");
		assertTrue(screen.contains(
				"getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE)"));
		assertTrue(screen.contains("forceScreenshotProtection()"));
	}

	@Test
	public void signOutOnTheLockScreenNeedsNoUnlock() throws Exception {
		String screen = read(JAVA + "account/UnlockActivity.java");
		int signOut = screen.indexOf("private void signOut()");
		assertTrue(signOut > 0);
		String body = screen.substring(signOut,
				screen.indexOf("\n\t}", signOut));
		assertTrue(body.contains("BackgroundSignOut.signOut("));
		assertFalse(body.contains("setLocked(false)"));
		assertFalse(body.contains("unlock()"));
	}

	@Test
	public void aCancelledPromptKeepsTheLockScreenOnlyForTheApp()
			throws Exception {
		String app = read(JAVA + "activity/ZerionActivity.java");
		assertTrue(app.contains(
				"UnlockActivity.EXTRA_STAY_WHEN_CANCELLED, true"));
		String call = read(JAVA
				+ "conversation/voice/VoiceCallActivity.java");
		assertFalse(call.contains("EXTRA_STAY_WHEN_CANCELLED"));
	}
}
