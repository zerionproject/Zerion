package com.professor.zerion.android.login;

import android.content.Context;
import android.os.Looper;

import com.professor.zerion.android.api.AndroidNotificationManager;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.VaultManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.DecryptionResult;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager.LifecycleState;

import java.util.ArrayList;
import java.util.List;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class StartupViewModelCheckFailureTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final AccountManager am = mock(AccountManager.class);
	private final List<Boolean> couldNotCheck = new ArrayList<>();
	private final List<DecryptionResult> shown = new ArrayList<>();
	private final List<Boolean> wipes = new ArrayList<>();
	private BruteForceProtection bfp;

	private StartupViewModel model() {
		bfp = new BruteForceProtection(
				RuntimeEnvironment.getApplication().getSharedPreferences(
						"check-failure-test", Context.MODE_PRIVATE), am);
		LifecycleManager lifecycle = mock(LifecycleManager.class);
		when(lifecycle.getLifecycleState()).thenReturn(LifecycleState.STARTING);
		StartupViewModel m = new StartupViewModel(
				RuntimeEnvironment.getApplication(), am, lifecycle,
				mock(AndroidNotificationManager.class), bfp,
				mock(EventBus.class), mock(VaultManager.class),
				Runnable::run);
		m.setDuressCheck(p -> false);
		m.getOperationalFailure().observeEventForever(couldNotCheck::add);
		m.getPasswordValidated().observeEventForever(shown::add);
		m.getTriggerWipe().observeEventForever(wipes::add);
		return m;
	}

	private String outcome() {
		shadowOf(Looper.getMainLooper()).idle();
		return "could not check " + couldNotCheck.size() + ", results "
				+ shown + ", erase " + wipes.size();
	}

	@Test
	public void runningOutOfMemoryAtSignInIsShownAsCouldNotCheck()
			throws Exception {
		doAnswer(i -> {
			throw new OutOfMemoryError("injected");
		}).when(am).signIn(any());
		model().validatePassword("the right password".toCharArray());
		assertEquals("could not check 1, results [], erase 0", outcome());
		verify(am, never()).shredDatabaseKey();
	}

	@Test
	public void aKeystoreRefusalAtSignInIsShownAsCouldNotCheck()
			throws Exception {
		doAnswer(i -> {
			throw new DecryptionException(
					DecryptionResult.KEY_STRENGTHENER_ERROR);
		}).when(am).signIn(any());
		model().validatePassword("the right password".toCharArray());
		assertEquals("could not check 1, results [], erase 0", outcome());
	}

	@Test
	public void anAttemptCounterThatCannotBeReadIsShownAsCouldNotCheck()
			throws Exception {
		when(am.signInLockoutRemainingMs())
				.thenThrow(new IllegalStateException("injected"));
		model().validatePassword("the right password".toCharArray());
		assertEquals("could not check 1, results [], erase 0", outcome());
		verify(am, never()).signIn(any());
	}
}
