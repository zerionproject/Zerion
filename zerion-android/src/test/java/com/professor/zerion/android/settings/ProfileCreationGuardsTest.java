package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.zerionproject.core.account.AndroidAccountManager;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nullable;

import androidx.appcompat.app.AlertDialog;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ProfileCreationGuardsTest {

	private static final String NEW_PASSWORD = "correct horse 7#Qx battery";

	static {
		TestAndroidKeyStore.register();
	}

	private static ProfilesFragment host(AndroidAccountManager account) {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		ProfilesFragment fragment = new ProfilesFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment).commitNow();
		PromptWait.settle();
		fragment.accountManager = account;
		return fragment;
	}

	private static AndroidAccountManager signedIn() {
		AndroidAccountManager account = mock(AndroidAccountManager.class);
		when(account.hasDatabaseKey()).thenReturn(true);
		when(account.accountExists()).thenReturn(true);
		return account;
	}

	private static AlertDialog submitNewProfile(ProfilesFragment fragment) {
		ShadowDialog.reset();
		fragment.requireView().findViewById(R.id.add_profile_card)
				.performClick();
		PromptWait.settle();
		Dialog screen = ShadowDialog.getLatestDialog();
		assertNotNull(screen);
		((TextView) screen.findViewById(R.id.profile_name_input))
				.setText("Second");
		((TextView) screen.findViewById(R.id.profile_password_input))
				.setText(NEW_PASSWORD);
		((TextView) screen.findViewById(R.id.profile_password_confirm_input))
				.setText(NEW_PASSWORD);
		screen.findViewById(R.id.st_create_submit).performClick();
		PromptWait.settle();
		Dialog prompt = ShadowDialog.getLatestDialog();
		assertTrue("the account password is asked", prompt != screen);
		assertTrue(prompt.isShowing());
		return (AlertDialog) prompt;
	}

	@Nullable
	private static EditText firstField(View v) {
		if (v instanceof EditText) return (EditText) v;
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				EditText e = firstField(g.getChildAt(i));
				if (e != null) return e;
			}
		}
		return null;
	}

	private static void answer(AlertDialog prompt) {
		EditText field = firstField(prompt.getWindow().getDecorView());
		assertNotNull(field);
		field.setText("the account password");
		prompt.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
	}

	@Test
	public void aProfileIsNotCreatedWithTheWipePasswordAsItsPassword() {
		AndroidAccountManager account = signedIn();
		ProfilesFragment fragment = host(account);
		AtomicInteger asked = new AtomicInteger();
		fragment.duressCheck = typed -> {
			asked.incrementAndGet();
			return NEW_PASSWORD.contentEquals(new StringBuilder()
					.append(typed));
		};
		ShadowToast.reset();
		answer(submitNewProfile(fragment));
		String refused =
				fragment.getString(R.string.wipe_password_same_as_login);
		assertTrue(PromptWait.until(
				() -> refused.equals(ShadowToast.getTextOfLatestToast())));
		assertEquals(1, asked.get());
		verify(account, never()).scheduleProfileCreation(anyString(), any());
	}

	@Test
	public void anotherPasswordStillCreatesTheProfile() {
		AndroidAccountManager account = signedIn();
		ProfilesFragment fragment = host(account);
		fragment.duressCheck = typed -> false;
		AtomicInteger created = new AtomicInteger();
		when(account.scheduleProfileCreation(anyString(), any()))
				.thenAnswer(inv -> {
					created.incrementAndGet();
					return null;
				});
		answer(submitNewProfile(fragment));
		assertTrue(PromptWait.until(() -> created.get() == 1));
	}

	@Test
	public void leavingThePageDuringTheCheckCreatesNothingAndDoesNotCrash()
			throws Exception {
		AndroidAccountManager account = signedIn();
		CountDownLatch checking = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		doAnswer(inv -> {
			checking.countDown();
			release.await();
			return null;
		}).when(account).verifyPassword(any());
		ProfilesFragment fragment = host(account);
		fragment.duressCheck = typed -> false;
		answer(submitNewProfile(fragment));
		checking.await();

		fragment.requireActivity().getSupportFragmentManager()
				.beginTransaction().remove(fragment).commitNow();
		assertFalse(fragment.isAdded());
		release.countDown();
		PromptWait.settle();

		assertFalse(AccountPasswordGate.waiting());
		verify(account, never()).scheduleProfileCreation(anyString(), any());
	}
}
