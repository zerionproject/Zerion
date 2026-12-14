package com.professor.zerion.android.settings;

import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.DecryptionResult;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class AccountPasswordGateTest {

	@Test
	public void aLockoutRefusesWithoutTouchingTheKey() throws Exception {
		AccountManager am = mock(AccountManager.class);
		when(am.signInLockoutRemainingMs()).thenReturn(90_000L);
		char[] pw = "secret".toCharArray();
		AccountPasswordGate.Result r = AccountPasswordGate.verify(am, pw);
		assertEquals(AccountPasswordGate.Outcome.LOCKED, r.outcome);
		assertEquals(90_000L, r.lockedMs);
		verify(am, never()).signIn(any());
		verify(am, never()).verifyPassword(any());
		assertWiped(pw);
	}

	@Test
	public void aWrongPasswordIsRefusedAndWiped() throws Exception {
		AccountManager am = mock(AccountManager.class);
		doThrow(new DecryptionException(DecryptionResult.INVALID_PASSWORD))
				.when(am).verifyPassword(any());
		char[] pw = "secret".toCharArray();
		assertEquals(AccountPasswordGate.Outcome.WRONG,
				AccountPasswordGate.verify(am, pw).outcome);
		assertWiped(pw);
	}

	@Test
	public void theRightPasswordIsGrantedAndWiped() throws Exception {
		AccountManager am = mock(AccountManager.class);
		char[] pw = "secret".toCharArray();
		assertEquals(AccountPasswordGate.Outcome.GRANTED,
				AccountPasswordGate.verify(am, pw).outcome);
		verify(am).verifyPassword(any());
		verify(am, never()).signIn(any());
		assertWiped(pw);
	}

	@Test
	public void everyProtectingControlIsGated() throws Exception {
		String security = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/settings/"
						+ "SecurityFragment.java")), StandardCharsets.UTF_8);
		String profiles = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/settings/"
						+ "ProfilesFragment.java")), StandardCharsets.UTF_8);
		assertTrue(security.contains(
				"withAccountPassword(this::showWipeOnFailedLoginsDialog"));
		assertTrue(security.contains(
				"withAccountPassword(() -> saveWipeOnFailedLogins(false),"));
		assertTrue(security.contains(
				"wipePasswordCard.setOnClickListener(v -> withAccountPassword("));
		String settings = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/settings/"
						+ "SettingsFragment.java")), StandardCharsets.UTF_8);
		String decoy = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/settings/"
						+ "DecoyFragment.java")), StandardCharsets.UTF_8);
		assertTrue(security.contains(
				"withAccountPassword(this::openDecoyPage"));
		assertTrue(settings.contains(
				"withAccountPassword(() -> open(DecoyFragment.unlocked())"));
		assertFalse(security.contains("DecoyConfig.set"));
		assertFalse(settings.contains("DecoyConfig.set"));
		assertFalse(security.contains("new DecoyFragment("));
		assertFalse(settings.contains("new DecoyFragment("));
		assertTrue(decoy.contains("if (!unlocked) askForPassword();"));
		assertTrue(decoy.contains("AccountPasswordGate.prompt("));
		assertEquals(1, count(decoy, "DecoyConfig.setEnabled("));
		assertEquals(1, count(decoy, "DecoyConfig.setUnlockCode("));
		assertEquals(2, count(decoy, "unlocked = true;"));
		assertInOrder(decoy, "static DecoyFragment unlocked() {",
				"fragment.unlocked = true;", "AccountPasswordGate.prompt(",
				"unlocked = true;");
		assertInOrder(decoy, "private void onDecoyToggled(boolean on) {",
				"if (!unlocked) {", "DecoyConfig.setEnabled(",
				"private void saveCode() {", "if (!unlocked) return;",
				"DecoyConfig.setUnlockCode(");
		assertTrue(profiles.contains("AccountPasswordGate.prompt("));
		assertTrue(profiles.contains("if (isAdded()) doDeleteProfile(target);"));
		assertTrue(profiles.contains(
				"String target = accountManager.getActiveProfileId();"));
		assertTrue(profiles.contains(
				"accountManager.deleteActiveProfile(target)"));
	}

	private static int count(String text, String part) {
		int n = 0;
		for (int at = text.indexOf(part); at >= 0;
				at = text.indexOf(part, at + 1)) {
			n++;
		}
		return n;
	}

	private static void assertInOrder(String text, String... parts) {
		int from = 0;
		for (String part : parts) {
			int at = text.indexOf(part, from);
			assertTrue(part, at >= 0);
			from = at + part.length();
		}
	}

	private static void assertWiped(char[] pw) {
		for (char c : pw) assertEquals(0, c);
	}
}
