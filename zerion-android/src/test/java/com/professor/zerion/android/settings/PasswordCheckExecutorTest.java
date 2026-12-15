package com.professor.zerion.android.settings;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class PasswordCheckExecutorTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theSecurityPageCanStillFinishAPasswordCheckAfterItIsGone()
			throws Exception {
		Application app = RuntimeEnvironment.getApplication();
		SharedPreferences prefs = app.getSharedPreferences("pce-prefs",
				Context.MODE_PRIVATE);
		SecurityFragment page = new SecurityFragment();
		page.highSecurityStores = new HighSecurityStores(new MemorySettings(),
				prefs, prefs);
		page.highSecurityExecutor = Runnable::run;
		ActivityController<SettingsActivity> host = show(page);
		Executor checks = page.passwordExecutor();
		host.pause().stop().destroy();
		idle();
		assertTrue(stillRuns(checks));
	}

	@Test
	public void theDecoyPageCanStillFinishAPasswordCheckAfterItIsGone()
			throws Exception {
		DecoyFragment page = DecoyFragment.unlocked();
		ActivityController<SettingsActivity> host = show(page);
		Executor checks = page.passwordExecutor();
		host.pause().stop().destroy();
		idle();
		assertTrue(stillRuns(checks));
	}

	private static ActivityController<SettingsActivity> show(Fragment page) {
		ActivityController<SettingsActivity> host = Robolectric
				.buildActivity(SettingsActivity.class).setup();
		host.get().getSupportFragmentManager().beginTransaction()
				.replace(R.id.fragmentContainer, page).commitNow();
		idle();
		return host;
	}

	private static boolean stillRuns(Executor executor)
			throws InterruptedException {
		CountDownLatch ran = new CountDownLatch(1);
		executor.execute(ran::countDown);
		return ran.await(10, TimeUnit.SECONDS);
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
