package com.professor.zerion.android.security;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.DecryptionResult;

import java.util.concurrent.atomic.AtomicReference;

import javax.annotation.Nullable;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class HardenedBlockActivityTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theBlockScreenStartsNothingWhenSignedOut() {
		Intent i = new Intent(RuntimeEnvironment.getApplication(),
				HardenedBlockActivity.class);
		i.putExtra(HardenedBlockActivity.EXTRA_RESULT_CODE,
				SecureBootGuard.RESULT_VERIFIED_BOOT_NOT_GREEN);
		ActivityController<HardenedBlockActivity> c =
				Robolectric.buildActivity(HardenedBlockActivity.class, i);
		c.create().start().resume();
		HardenedBlockActivity a = c.get();
		assertNull("no login relaunch", shadowOf(a).getNextStartedActivity());
		assertFalse(a.isFinishing());
		c.pause().stop().destroy();
	}

	@Test
	public void theBlockingReasonIsShownAsACard() {
		Intent i = new Intent(RuntimeEnvironment.getApplication(),
				HardenedBlockActivity.class);
		i.putExtra(HardenedBlockActivity.EXTRA_RESULT_CODE,
				SecureBootGuard.RESULT_BOOTLOADER_UNLOCKED);
		ActivityController<HardenedBlockActivity> c =
				Robolectric.buildActivity(HardenedBlockActivity.class, i);
		c.create().start().resume();
		HardenedBlockActivity a = c.get();
		ViewGroup cards = a.findViewById(R.id.hmHardenedChecks);
		assertEquals(1, cards.getChildCount());
		View card = cards.getChildAt(0);
		assertEquals(a.getString(R.string.hm_check_bootloader),
				((android.widget.TextView) card.findViewById(
						R.id.hmCheckName)).getText().toString());
		assertEquals(a.getString(R.string.hardened_reason_bootloader),
				((android.widget.TextView) card.findViewById(
						R.id.hmCheckText)).getText().toString());
		assertEquals(a.getString(R.string.hardened_block_title),
				((android.widget.TextView) a.findViewById(
						R.id.hardenedBlockTitle)).getText().toString());
		assertTrue(SecureDialogs.isProtected(a.getWindow()));
		c.pause().stop().destroy();
	}

	@Test
	public void everyKnownCheckHasItsOwnName() {
		int[] known = {SecureBootGuard.RESULT_VERIFIED_BOOT_NOT_GREEN,
				SecureBootGuard.RESULT_BOOTLOADER_UNLOCKED,
				SecureBootGuard.RESULT_ROOT_BINARY_FOUND,
				SecureBootGuard.RESULT_MAGISK_FOUND,
				SecureBootGuard.RESULT_DEBUGGER_ATTACHED,
				SecureBootGuard.RESULT_FRIDA_FOUND,
				SecureBootGuard.RESULT_XPOSED_FOUND,
				SecureBootGuard.RESULT_ADB_DAEMON_LISTENING,
				SecureBootGuard.RESULT_SIGNATURE_MISMATCH};
		java.util.Set<Integer> names = new java.util.HashSet<>();
		for (int check : known) {
			int name = HardenedBlockActivity.nameOf(check);
			assertFalse(name == R.string.hm_check_other);
			names.add(name);
		}
		assertEquals(known.length, names.size());
		assertEquals(R.string.hm_check_other,
				HardenedBlockActivity.nameOf(99));
	}

	@Test
	public void theTurnOffSheetSaysNothingAboutWhatAWrongPasswordDoes() {
		Intent i = new Intent(RuntimeEnvironment.getApplication(),
				HardenedBlockActivity.class);
		ActivityController<HardenedBlockActivity> c =
				Robolectric.buildActivity(HardenedBlockActivity.class, i);
		c.create().start().resume();
		HardenedBlockActivity a = c.get();
		a.accountManager = signedIn();
		a.findViewById(R.id.hardenedBlockDisableButton).performClick();
		idle();
		android.app.Dialog dialog = ShadowDialog.getLatestDialog();
		assertNotNull(dialog);
		assertTrue(SecureDialogs.isProtected(dialog.getWindow()));
		String shown = textsOf(dialog.getWindow().getDecorView())
				.toLowerCase(java.util.Locale.ROOT);
		assertTrue(shown.contains(a.getString(
				R.string.hardened_block_disable_title)
				.toLowerCase(java.util.Locale.ROOT)));
		for (String word : new String[] {"wrong", "wait", "minute", "erase",
				"wipe", "attempt", "delete"}) {
			assertFalse(word, shown.contains(word));
		}
		assertEquals(View.VISIBLE, dialog.findViewById(
				R.id.hmHardenedSheetPasswordBox).getVisibility());
		dialog.findViewById(R.id.hmHardenedSheetCancel).performClick();
		idle();
		assertFalse(dialog.isShowing());
		assertFalse(a.isFinishing());
		c.pause().stop().destroy();
	}

	private static String textsOf(View v) {
		StringBuilder out = new StringBuilder();
		if (v instanceof android.widget.TextView) {
			out.append(((android.widget.TextView) v).getText()).append('\n');
			CharSequence hint = ((android.widget.TextView) v).getHint();
			if (hint != null) out.append(hint).append('\n');
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				out.append(textsOf(g.getChildAt(i)));
			}
		}
		return out.toString();
	}

	private static final long TIMEOUT_MS = 10_000;

	private int processEnds;

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Nullable
	private static EditText findEditText(View v) {
		if (v instanceof EditText) return (EditText) v;
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				EditText e = findEditText(g.getChildAt(i));
				if (e != null) return e;
			}
		}
		return null;
	}

	private String disableWith(AccountManager am, String typed)
			throws Exception {
		Intent i = new Intent(RuntimeEnvironment.getApplication(),
				HardenedBlockActivity.class);
		i.putExtra(HardenedBlockActivity.EXTRA_RESULT_CODE,
				SecureBootGuard.RESULT_VERIFIED_BOOT_NOT_GREEN);
		ActivityController<HardenedBlockActivity> c =
				Robolectric.buildActivity(HardenedBlockActivity.class, i);
		c.create().start().resume();
		HardenedBlockActivity a = c.get();
		SharedPreferences prefs = RuntimeEnvironment.getApplication()
				.getSharedPreferences("hardened-block-test",
						Context.MODE_PRIVATE);
		prefs.edit().putBoolean(HardenedModeEvaluator.PREF_HARDENED_BOOT, true)
				.commit();
		a.uiPrefs = prefs;
		a.accountManager = am;
		a.endProcess = () -> processEnds++;
		ShadowToast.reset();
		ShadowDialog.reset();

		a.findViewById(R.id.hardenedBlockDisableButton).performClick();
		com.professor.zerion.android.settings.PromptWait.until(
				() -> ShadowDialog.getLatestDialog() != null);
		android.app.Dialog dialog = ShadowDialog.getLatestDialog();
		assertNotNull(dialog);
		EditText field = findEditText(dialog.getWindow().getDecorView());
		assertNotNull("the dialog asks for the password", field);
		field.setText(typed);
		assertTrue(SecureDialogs.isProtected(dialog.getWindow()));
		dialog.findViewById(R.id.hmHardenedSheetConfirm).performClick();

		long end = System.currentTimeMillis() + TIMEOUT_MS;
		while (System.currentTimeMillis() < end && !a.isFinishing()
				&& ShadowToast.getLatestToast() == null) {
			idle();
			Thread.sleep(10);
		}
		idle();
		String outcome = a.isFinishing() ? "turned off" : "stays on";
		boolean stillOn = prefs.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_BOOT, false);
		c.pause().stop().destroy();
		return outcome + ", setting " + (stillOn ? "on" : "off");
	}

	private static AccountManager signedIn() {
		AccountManager am = mock(AccountManager.class);
		when(am.accountExists()).thenReturn(true);
		when(am.hasDatabaseKey()).thenReturn(true);
		return am;
	}

	@Test
	public void whileSignedInThePasswordIsOnlyChecked() throws Exception {
		AccountManager am = signedIn();
		AtomicReference<String> given = new AtomicReference<>();
		doAnswer(inv -> {
			given.set(new String((char[]) inv.getArgument(0)));
			return null;
		}).when(am).verifyPassword(any());
		assertEquals("turned off, setting off",
				disableWith(am, "the account password"));
		assertEquals("the account password", given.get());
		verify(am, never()).signIn(any());
		assertEquals("a signed in process goes on", 0, processEnds);
	}

	@Test
	public void aCheckTheKeystoreCannotDoIsNotCalledAWrongPassword()
			throws Exception {
		AccountManager am = signedIn();
		doAnswer(inv -> {
			throw new DecryptionException(
					DecryptionResult.KEY_STRENGTHENER_ERROR);
		}).when(am).verifyPassword(any());
		assertEquals("stays on, setting on",
				disableWith(am, "the account password"));
		assertEquals(RuntimeEnvironment.getApplication().getString(
				R.string.set11_password_check_failed),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void aCheckThatRunsOutOfMemoryStillAnswers() throws Exception {
		AccountManager am = signedIn();
		doAnswer(inv -> {
			throw new OutOfMemoryError("injected");
		}).when(am).verifyPassword(any());
		assertEquals("stays on, setting on",
				disableWith(am, "the account password"));
		assertEquals(RuntimeEnvironment.getApplication().getString(
				R.string.set11_password_check_failed),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void aFailingAttemptCounterStillAnswers() throws Exception {
		AccountManager am = signedIn();
		when(am.signInLockoutRemainingMs())
				.thenThrow(new IllegalStateException("injected"));
		assertEquals("stays on, setting on",
				disableWith(am, "the account password"));
		assertEquals(RuntimeEnvironment.getApplication().getString(
				R.string.set11_password_check_failed),
				ShadowToast.getTextOfLatestToast());
		verify(am, never()).verifyPassword(any());
	}

	@Test
	public void aSecondTapWhileTheCheckRunsStartsNothing() throws Exception {
		AccountManager am = signedIn();
		java.util.concurrent.CountDownLatch release =
				new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicInteger checks =
				new java.util.concurrent.atomic.AtomicInteger();
		doAnswer(inv -> {
			checks.incrementAndGet();
			release.await();
			return null;
		}).when(am).verifyPassword(any());
		Intent i = new Intent(RuntimeEnvironment.getApplication(),
				HardenedBlockActivity.class);
		ActivityController<HardenedBlockActivity> c =
				Robolectric.buildActivity(HardenedBlockActivity.class, i);
		c.create().start().resume();
		HardenedBlockActivity a = c.get();
		a.accountManager = am;
		a.uiPrefs = RuntimeEnvironment.getApplication().getSharedPreferences(
				"hardened-block-test", Context.MODE_PRIVATE);
		ShadowDialog.reset();
		a.findViewById(R.id.hardenedBlockDisableButton).performClick();
		idle();
		android.app.Dialog first = ShadowDialog.getLatestDialog();
		assertNotNull(first);
		findEditText(first.getWindow().getDecorView()).setText("typed");
		first.findViewById(R.id.hmHardenedSheetConfirm).performClick();
		assertTrue(com.professor.zerion.android.settings.PromptWait.until(
				() -> checks.get() == 1));

		a.findViewById(R.id.hardenedBlockDisableButton).performClick();
		idle();
		assertTrue("no second sheet while the first check runs",
				first == ShadowDialog.getLatestDialog());
		release.countDown();
		assertTrue(com.professor.zerion.android.settings.PromptWait.until(
				a::isFinishing));
		assertEquals(1, checks.get());
		c.pause().stop().destroy();
	}

	@Test
	public void whileSignedInAPasswordTheCheckRefusesKeepsTheMode()
			throws Exception {
		AccountManager am = signedIn();
		doAnswer(inv -> {
			throw new DecryptionException(DecryptionResult.INVALID_CIPHERTEXT);
		}).when(am).verifyPassword(any());
		assertEquals("stays on, setting on",
				disableWith(am, "another profile's password"));
		assertEquals(RuntimeEnvironment.getApplication().getString(
				R.string.hardened_block_password_wrong),
				ShadowToast.getTextOfLatestToast());
		verify(am, never()).signIn(any());
	}

	@Test
	public void withNoAccountSignedInThePasswordSignsIn() throws Exception {
		AccountManager am = mock(AccountManager.class);
		when(am.accountExists()).thenReturn(true);
		when(am.hasDatabaseKey()).thenReturn(false);
		assertEquals("turned off, setting off",
				disableWith(am, "the account password"));
		verify(am).signIn(any());
		verify(am, never()).verifyPassword(any());
		assertEquals("the process that holds the key from this check ends",
				1, processEnds);
	}

	@Test
	public void whetherAnAccountExistsIsAskedOffTheUiThread() throws Exception {
		AccountManager am = mock(AccountManager.class);
		java.util.concurrent.atomic.AtomicReference<Thread> askedOn =
				new java.util.concurrent.atomic.AtomicReference<>();
		when(am.accountExists()).thenAnswer(inv -> {
			askedOn.set(Thread.currentThread());
			return true;
		});
		when(am.hasDatabaseKey()).thenReturn(false);
		assertEquals("turned off, setting off",
				disableWith(am, "the account password"));
		assertNotNull(askedOn.get());
		assertTrue(askedOn.get() != Thread.currentThread());
	}
}
