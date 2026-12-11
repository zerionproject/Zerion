package com.professor.zerion.android.conversation;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.api.AndroidNotificationManager;
import com.professor.zerion.android.api.LockManager;
import com.professor.zerion.android.introduction.IntroductionActivity;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.activity.RequestCodes.REQUEST_INTRODUCTION;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class IntroductionMenuTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final int CONTACT = 5;

	public static class ProbeConversation extends ConversationActivity {

		static AndroidNotificationManager notifications;
		static LockManager lock;

		@Override
		public void injectActivity(ActivityComponent component) {
			super.injectActivity(component);
			notificationManager = notifications;
			lockManager = lock;
		}
	}

	private ProbeConversation activity;

	@Before
	public void setUp() {
		LockManager lock = mock(LockManager.class);
		when(lock.isLocked()).thenReturn(false);
		when(lock.isLockable()).thenReturn(new MutableLiveData<>(false));
		ProbeConversation.notifications =
				mock(AndroidNotificationManager.class);
		ProbeConversation.lock = lock;
		Application app = ApplicationProvider.getApplicationContext();
		Intent i = new Intent(app, ProbeConversation.class);
		i.putExtra(ConversationActivity.CONTACT_ID, CONTACT);
		activity = Robolectric.buildActivity(ProbeConversation.class, i)
				.setup().get();
		shadowOf(Looper.getMainLooper()).idle();
	}

	@SuppressWarnings("unchecked")
	private void setIntroductionSupported(boolean supported) {
		ConversationViewModel vm = new ViewModelProvider(activity)
				.get(ConversationViewModel.class);
		((MutableLiveData<Boolean>) vm.showIntroductionAction())
				.setValue(supported);
		shadowOf(Looper.getMainLooper()).idle();
	}

	private MenuItem introductionItem() {
		Menu menu = shadowOf(activity).getOptionsMenu();
		assertNotNull(menu);
		MenuItem item = menu.findItem(R.id.action_introduction);
		assertNotNull("the chat menu offers the introduction", item);
		return item;
	}

	@Test
	public void theIntroductionIsOffWithOnlyOneContact() {
		setIntroductionSupported(false);
		assertFalse(introductionItem().isEnabled());
	}

	@Test
	public void theIntroductionOpensTheContactChooserForThisContact() {
		setIntroductionSupported(true);
		assertTrue(introductionItem().isEnabled());
		shadowOf(activity).clickMenuItem(R.id.action_introduction);
		ShadowActivity.IntentForResult started =
				shadowOf(activity).getNextStartedActivityForResult();
		assertNotNull("nothing was started", started);
		assertEquals(IntroductionActivity.class.getName(),
				started.intent.getComponent().getClassName());
		assertEquals(CONTACT, started.intent.getIntExtra(
				ConversationActivity.CONTACT_ID, -1));
		assertEquals(REQUEST_INTRODUCTION, started.requestCode);
	}
}
