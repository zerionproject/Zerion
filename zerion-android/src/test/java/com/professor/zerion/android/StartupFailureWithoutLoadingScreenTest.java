package com.professor.zerion.android;

import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.zerionproject.core.api.lifecycle.LifecycleManager.StartResult;

import java.time.Duration;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static android.os.Looper.getMainLooper;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class StartupFailureWithoutLoadingScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theStartupFailureScreenIsUntouched() {
		Intent i = ZerionService.startupFailureIntent(
				RuntimeEnvironment.getApplication(), StartResult.DB_ERROR);
		ActivityController<StartupFailureActivity> c =
				Robolectric.buildActivity(StartupFailureActivity.class, i);
		c.create().start().resume();
		shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(1));
		StartupFailureActivity a = c.get();
		assertNull(a.findViewById(R.id.spLoading));
		assertNull(a.findViewById(R.id.spMark));
		View message = a.findViewById(R.id.errorMessage);
		assertNotNull(message);
		assertEquals(a.getString(R.string.startup_failed_db_error),
				((TextView) message).getText().toString());
		assertFalse("the failure screen was closed", a.isFinishing());
		assertNull("the failure screen moved on by itself",
				shadowOf(a).getNextStartedActivity());
		c.pause().stop().destroy();
	}
}
