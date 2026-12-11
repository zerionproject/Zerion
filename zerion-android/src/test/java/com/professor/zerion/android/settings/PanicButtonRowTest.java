package com.professor.zerion.android.settings;

import android.content.Intent;
import android.os.Looper;
import android.view.View;

import com.professor.zerion.R;
import com.professor.zerion.android.panic.PanicPreferencesActivity;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class PanicButtonRowTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theSecurityScreenOpensThePanicButtonSetup() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		SecurityFragment fragment = new SecurityFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment).commitNow();
		idle();

		View row = fragment.requireView()
				.findViewById(R.id.panic_button_card);
		assertNotNull(row);
		row.performClick();
		idle();

		Intent started = shadowOf(activity).getNextStartedActivity();
		assertNotNull("the row opens the panic button setup", started);
		assertNotNull(started.getComponent());
		assertEquals(PanicPreferencesActivity.class.getName(),
				started.getComponent().getClassName());
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
