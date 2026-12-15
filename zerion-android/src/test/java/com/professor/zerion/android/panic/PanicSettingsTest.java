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
import static org.junit.Assert.assertTrue;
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
						+ (f.shownChoice() == PanicActions.Choice.WIPE
						? "on" : "off")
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
	public void theActionCanBeChosenWithoutAConnectedApp() {
		encrypted().edit()
				.remove(PanicSettingsStore.KEY_TRIGGER_PACKAGE)
				.putBoolean(PanicPreferencesFragment.KEY_LOCK, true)
				.putBoolean(PanicPreferencesFragment.KEY_PURGE, false)
				.commit();
		PanicPreferencesFragment screen = shownPanicScreen();
		assertEquals(PanicActions.Choice.SIGN_OUT, screen.shownChoice());
		assertTrue(screen.requireView()
				.findViewById(R.id.sp_panic_sign_out_card).isEnabled());
		assertTrue(screen.requireView()
				.findViewById(R.id.sp_panic_wipe_card).isEnabled());
		assertEquals(app.getString(R.string.panic_app_setting_summary),
				((android.widget.TextView) screen.requireView()
						.findViewById(R.id.st_panic_app_name)).getText()
						.toString());
	}

	@Test
	public void aConnectedAppIsShownByName() {
		android.content.pm.PackageInfo info =
				new android.content.pm.PackageInfo();
		info.packageName = "org.example.panic";
		info.applicationInfo = new android.content.pm.ApplicationInfo();
		info.applicationInfo.packageName = info.packageName;
		info.applicationInfo.nonLocalizedLabel = "Example panic";
		shadowOf(app.getPackageManager()).installPackage(info);
		encrypted().edit()
				.putString(PanicSettingsStore.KEY_TRIGGER_PACKAGE,
						"org.example.panic")
				.commit();
		PanicPreferencesFragment screen = shownPanicScreen();
		assertEquals("Example panic", ((android.widget.TextView) screen
				.requireView().findViewById(R.id.st_panic_app_name))
				.getText().toString());
		assertEquals(PanicActions.Choice.SIGN_OUT, screen.shownChoice());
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
