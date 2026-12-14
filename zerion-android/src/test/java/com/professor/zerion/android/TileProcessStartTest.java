package com.professor.zerion.android;

import android.app.Application;

import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class TileProcessStartTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = RuntimeEnvironment.getApplication();

	static class Probe extends ZerionApplicationImpl {

		boolean componentBuilt = false;
		boolean decoderInstalled = false;

		@Override
		protected AndroidComponent createApplicationComponent() {
			componentBuilt = true;
			AndroidComponent component = mock(AndroidComponent.class);
			when(component.exceptionHandler()).thenReturn(
					Thread.getDefaultUncaughtExceptionHandler());
			return component;
		}

		@Override
		protected void installImageDecoder() {
			decoderInstalled = true;
		}
	}

	@After
	public void backInTheMainProcess() {
		ShadowApplication.setProcessName(app.getPackageName());
	}

	@Test
	public void theTileProcessIsKnownByItsName() {
		ShadowApplication.setProcessName(app.getPackageName()
				+ ProcessRole.TILE_PROCESS_SUFFIX);
		assertTrue(ProcessRole.isTile(app));
		assertTrue(ProcessRole.skipsAppSetup(app));
		assertFalse(ProcessRole.isMain(app));

		ShadowApplication.setProcessName(app.getPackageName());
		assertFalse(ProcessRole.isTile(app));
		assertFalse(ProcessRole.skipsAppSetup(app));
	}

	@Test
	public void theTileProcessStartsWithoutTheAppGraphOrStorage() {
		ShadowApplication.setProcessName(app.getPackageName()
				+ ProcessRole.TILE_PROCESS_SUFFIX);
		Probe probe = new Probe();
		probe.attachBaseContext(app.getBaseContext());
		probe.onCreate();

		assertFalse("no app graph", probe.componentBuilt);
		assertFalse("no image decoder", probe.decoderInstalled);
		assertNull(probe.getApplicationComponent());
	}
}
