package com.professor.zerion.android.navdrawer;

import android.app.Application;

import com.professor.zerion.android.account.BackgroundStepSeenAccess;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.channel.ChannelManager;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.identity.AuthorManager;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.db.TransactionManager;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.core.api.system.AndroidExecutor;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static android.os.Looper.getMainLooper;
import static com.professor.zerion.android.settings.SettingsFragment.SETTINGS_NAMESPACE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class BackgroundPromptAfterSetupTest {

	static {
		TestAndroidKeyStore.register();
	}

	private SettingsManager settingsManager;
	private NavDrawerViewModel viewModel;

	@Before
	public void setUp() throws Exception {
		BackgroundStepSeenAccess.clear();
		Application app = RuntimeEnvironment.getApplication();
		settingsManager = mock(SettingsManager.class);
		when(settingsManager.getSettings(SETTINGS_NAMESPACE))
				.thenReturn(new Settings());
		viewModel = new NavDrawerViewModel(app, Runnable::run,
				mock(LifecycleManager.class), mock(TransactionManager.class),
				mock(AndroidExecutor.class), settingsManager,
				mock(IdentityManager.class), mock(AuthorManager.class),
				mock(ContactManager.class), mock(ConversationManager.class),
				mock(GroupTrManager.class), mock(ChannelManager.class),
				mock(EventBus.class));
		shadowOf(getMainLooper()).idle();
	}

	@Test
	public void anAccountThatSawTheStepIsNotAskedAtItsFirstHomeScreen()
			throws Exception {
		BackgroundStepSeenAccess.mark();

		viewModel.checkDozeWhitelisting();
		shadowOf(getMainLooper()).idle();

		assertEquals(Boolean.FALSE,
				viewModel.shouldAskForDozeWhitelisting().getValue());
		verify(settingsManager, never()).mergeSettings(any(), any());
		assertFalse(BackgroundStepSeenAccess.take());
	}

	@Test
	public void anAccountThatNeverSawTheStepKeepsItsSetting()
			throws Exception {
		viewModel.checkDozeWhitelisting();
		shadowOf(getMainLooper()).idle();

		verify(settingsManager, never()).mergeSettings(any(), any());
	}

	@Test
	public void theStepCountsOnceOnly() throws Exception {
		BackgroundStepSeenAccess.mark();
		viewModel.checkDozeWhitelisting();
		assertFalse(BackgroundStepSeenAccess.take());
		viewModel.checkDozeWhitelisting();
		shadowOf(getMainLooper()).idle();

		verify(settingsManager, never()).mergeSettings(any(), any());
	}
}
