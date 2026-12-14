package com.professor.zerion.android;

import android.content.Intent;
import android.provider.Settings;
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

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static android.os.Looper.getMainLooper;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class StartupFailureScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static ActivityController<StartupFailureActivity> open(
			StartResult result) {
		Intent i = ZerionService.startupFailureIntent(
				RuntimeEnvironment.getApplication(), result);
		ActivityController<StartupFailureActivity> c =
				Robolectric.buildActivity(StartupFailureActivity.class, i);
		c.create().start().resume();
		shadowOf(getMainLooper()).idle();
		return c;
	}

	@Test
	public void aWrongClockGetsItsOwnScreenWithAWayToFixIt() {
		ActivityController<StartupFailureActivity> c =
				open(StartResult.CLOCK_ERROR);
		StartupFailureActivity a = c.get();
		assertEquals(a.getString(R.string.hm_clock_heading),
				((TextView) a.findViewById(R.id.hmClockHeading)).getText()
						.toString());
		assertEquals(a.getString(R.string.hm_clock_fix),
				((TextView) a.findViewById(R.id.hmClockFix)).getText()
						.toString());
		assertNull(a.findViewById(R.id.errorMessage));

		a.findViewById(R.id.hmClockOpenSettings).performClick();
		Intent started = shadowOf(a).getNextStartedActivity();
		assertNotNull(started);
		assertEquals(Settings.ACTION_DATE_SETTINGS, started.getAction());
		assertNull(started.getComponent());
		assertNull(started.getExtras());
		assertFalse(a.isFinishing());

		a.findViewById(R.id.hmClockClose).performClick();
		assertTrue(a.isFinishing());
		c.pause().stop().destroy();
	}

	@Test
	public void everyOtherReasonKeepsTheGeneralScreenWithItsOwnText() {
		int[][] cases = {
				{StartResult.DB_ERROR.ordinal(),
						R.string.startup_failed_db_error},
				{StartResult.DATA_TOO_OLD_ERROR.ordinal(),
						R.string.startup_failed_data_too_old_error},
				{StartResult.DATA_TOO_NEW_ERROR.ordinal(),
						R.string.startup_failed_data_too_new_error},
				{StartResult.SERVICE_ERROR.ordinal(),
						R.string.startup_failed_service_error},
		};
		for (int[] one : cases) {
			StartResult result = StartResult.values()[one[0]];
			ActivityController<StartupFailureActivity> c = open(result);
			StartupFailureActivity a = c.get();
			View message = a.findViewById(R.id.errorMessage);
			assertNotNull(result.name(), message);
			assertEquals(a.getString(one[1]),
					((TextView) message).getText().toString());
			assertNull(a.findViewById(R.id.hmClockHeading));
			c.pause().stop().destroy();
		}
	}
}
