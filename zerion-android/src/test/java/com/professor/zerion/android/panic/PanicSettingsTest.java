package com.professor.zerion.android.panic;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Map;
import java.util.TreeMap;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class PanicSettingsTest {

	static {
		TestAndroidKeyStore.register();
	}

	public static class Host extends AppCompatActivity {

		@Override
		protected void onCreate(Bundle state) {
			setTheme(R.style.ZerionTheme);
			super.onCreate(state);
		}
	}

	private final Application app = RuntimeEnvironment.getApplication();

	private SharedPreferences encrypted() {
		return ((ZerionApplication) app).getApplicationComponent()
				.uiPreferences();
	}

	private SharedPreferences plain() {
		return PreferenceManager.getDefaultSharedPreferences(app);
	}

	private Map<String, ?> plainPanicKeys() {
		Map<String, Object> out = new TreeMap<>();
		for (Map.Entry<String, ?> e : plain().getAll().entrySet()) {
			if (e.getKey().startsWith("pref_key_")
					|| e.getKey().startsWith("panicResponder")) {
				out.put(e.getKey(), e.getValue());
			}
		}
		return out;
	}

	@Test
	public void theScreenShowsTheStateAPanicActsOn() {
		encrypted().edit()
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, true)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, true)
				.commit();
		plain().edit()
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, true)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, false)
				.commit();

		Host host = Robolectric.buildActivity(Host.class).setup().get();
		PanicPreferencesFragment f = new PanicPreferencesFragment();
		host.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, f).commitNow();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals("erase on panic shown on, as stored",
				"erase on panic shown "
						+ (f.isDeleteChecked() ? "on" : "off")
						+ ", as stored");
	}

	@Test
	public void whatAnEarlierVersionLeftInThePlainFileIsMovedOrRemoved() {
		plain().edit()
				.putString("panicResponderTriggerPackageName",
						"org.example.panic")
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, true)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, false)
				.commit();
		PanicSettingsStore.migrate(app, encrypted());
		assertEquals("plain panic keys {}, connected app org.example.panic",
				"plain panic keys " + plainPanicKeys() + ", connected app "
						+ new PanicSettingsStore(encrypted())
						.getTriggerPackageName());
	}

	@Test
	public void signOutOnPanicWaitsForAConnectedApp() {
		encrypted().edit()
				.remove(PanicSettingsStore.KEY_TRIGGER_PACKAGE)
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, true)
				.commit();
		PanicPreferencesFragment screen = shownPanicScreen();
		assertEquals("sign out off without an app: "
						+ app.getString(R.string.st_panic_signout_needs_app),
				"sign out " + (screen.isSignOutEnabled() ? "on" : "off")
						+ " without an app: " + screen.signOutSummary());
		assertFalse(screen.isDeleteEnabled());
	}

	@Test
	public void signOutOnPanicCanBeSetOnceAnAppIsConnected() {
		android.content.pm.PackageInfo info =
				new android.content.pm.PackageInfo();
		info.packageName = "org.example.panic";
		info.applicationInfo = new android.content.pm.ApplicationInfo();
		info.applicationInfo.packageName = info.packageName;
		shadowOf(app.getPackageManager()).installPackage(info);
		encrypted().edit()
				.putString(PanicSettingsStore.KEY_TRIGGER_PACKAGE,
						"org.example.panic")
				.commit();
		PanicPreferencesFragment screen = shownPanicScreen();
		assertEquals(true, screen.isSignOutEnabled());
		assertEquals(true, screen.isDeleteEnabled());
		assertEquals(app.getString(R.string.panic_setting_signout_summary),
				String.valueOf(screen.signOutSummary()));
	}

	private PanicPreferencesFragment shownPanicScreen() {
		Host host = Robolectric.buildActivity(Host.class).setup().get();
		PanicPreferencesFragment f = new PanicPreferencesFragment();
		host.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, f).commitNow();
		shadowOf(Looper.getMainLooper()).idle();
		return f;
	}
}
