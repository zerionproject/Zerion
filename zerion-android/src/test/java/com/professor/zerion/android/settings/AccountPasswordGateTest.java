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
	public void aCheckThatCouldNotBeDoneIsNotAWrongPassword() throws Exception {
		Throwable[] failures = {
				new DecryptionException(
						DecryptionResult.KEY_STRENGTHENER_ERROR),
				new DecryptionException(DecryptionResult.KEY_FILES_DAMAGED),
				new IllegalStateException("injected"),
				new OutOfMemoryError("injected")};
		for (Throwable failure : failures) {
			AccountManager am = mock(AccountManager.class);
			doThrow(failure).when(am).verifyPassword(any());
			char[] pw = "secret".toCharArray();
			AccountPasswordGate.Result r = AccountPasswordGate.verify(am, pw);
			assertEquals(failure.toString(),
					AccountPasswordGate.Outcome.UNAVAILABLE, r.outcome);
			assertEquals(0, r.lockedMs);
			assertWiped(pw);
		}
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
		assertInOrder(security, "wipePasswordCard.setOnClickListener(v -> {",
				"withAcceptedPassword(this::openWipePassword);");
		assertInOrder(security,
				"private void withAcceptedPassword(",
				"AccountPasswordGate.promptKeeping(");
		assertInOrder(security, "private void saveHardenedOption(",
				"withAccountPassword(() -> storeHardenedOption(key, on),",
				"private void storeHardenedOption(",
				"uiPrefs.edit().putBoolean(key, on).commit()");
		assertEquals(1, count(security, "uiPrefs.edit().putBoolean(key, on)"));
		assertTrue(security.contains("this::refreshHardenedSummary, "
				+ "this::withAccountPassword);"));
		String panic = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/panic/"
						+ "PanicPreferencesFragment.java")),
				StandardCharsets.UTF_8);
		assertTrue("the panic page is behind one prompt and asks no second",
				panic.contains("new UsbPanicSwitch(this, uiPrefs, "
						+ "() -> antiForensics,\n\t\t\t\tthis::showUsbPanic);"));
		String usb = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/settings/"
						+ "UsbPanicSwitch.java")), StandardCharsets.UTF_8);
		assertInOrder(usb, "private void toggled(",
				"ask.ask(() -> change(on), refresh);",
				"private void change(boolean on) {");
		String high = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/settings/"
						+ "HighSecurityFragment.java")),
				StandardCharsets.UTF_8);
		assertInOrder(high, "private void mainToggled(",
				"withAccountPassword(() -> {", "if (on) confirmTurnOn(false);",
				"else askRestore();", "}, this::showSwitchAsStored);");
		assertInOrder(high, "private void eraseUsbToggled(",
				"withAccountPassword(() -> changeEraseUsb(on), "
						+ "this::showEraseOptions);");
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
