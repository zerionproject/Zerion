package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenuItem;
import org.zerionproject.core.util.IoUtils;

import java.io.File;
import java.lang.reflect.Method;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelStore;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultDashboardBackTest {

	static {
		TestAndroidKeyStore.register();
	}

	private VaultViewModelRig rig;

	@After
	public void tearDown() {
		Context app = RuntimeEnvironment.getApplication();
		IoUtils.deleteFileOrDir(new File(app.getFilesDir(), "profiles"));
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static Fragment shown(VaultActivity a) {
		return a.getSupportFragmentManager()
				.findFragmentById(R.id.vault_container);
	}

	private VaultActivity dashboard() throws Exception {
		rig = new VaultViewModelRig();
		Intent i = new Intent(ApplicationProvider.getApplicationContext(),
				VaultActivity.class);
		ActivityController<VaultActivity> c =
				Robolectric.buildActivity(VaultActivity.class, i);
		Method put = ViewModelStore.class.getDeclaredMethod("put",
				String.class, ViewModel.class);
		put.setAccessible(true);
		put.invoke(c.get().getViewModelStore(),
				"androidx.lifecycle.ViewModelProvider.DefaultKey:"
						+ VaultViewModel.class.getCanonicalName(),
				rig.newModel());
		VaultActivity a = c.setup().get();
		idle();
		a.onVaultCreated();
		idle();
		assertTrue(String.valueOf(shown(a)),
				shown(a) instanceof VaultDashboardFragment);
		return a;
	}

	@Test
	public void backThroughTheDispatcherOnTheDashboardLocksTheVault()
			throws Exception {
		VaultActivity a = dashboard();
		a.getOnBackPressedDispatcher().onBackPressed();
		idle();
		verify(rig.vault.manager, times(1)).requestLock();
		assertTrue(a.isFinishing());
	}

	@Test
	public void backOnTheDashboardLocksTheVaultOnceAndLeaves()
			throws Exception {
		VaultActivity a = dashboard();
		a.onBackPressed();
		idle();
		verify(rig.vault.manager, times(1)).requestLock();
		assertTrue(a.isFinishing());
	}

	@Test
	public void theUpArrowOnTheDashboardLocksTheVaultOnce() throws Exception {
		VaultActivity a = dashboard();
		a.onOptionsItemSelected(new RoboMenuItem(android.R.id.home));
		idle();
		verify(rig.vault.manager, times(1)).requestLock();
		assertTrue(a.isFinishing());
	}

	@Test
	public void backThroughTheDispatcherOnAnInnerScreenOnlyGoesBack()
			throws Exception {
		VaultActivity a = dashboard();
		a.showFragment(VaultSettingsFragment.newInstance(), "settings", true);
		idle();
		assertTrue(shown(a) instanceof VaultSettingsFragment);
		a.getOnBackPressedDispatcher().onBackPressed();
		idle();
		verify(rig.vault.manager, never()).requestLock();
		assertFalse(a.isFinishing());
		assertTrue(shown(a) instanceof VaultDashboardFragment);
		a.getOnBackPressedDispatcher().onBackPressed();
		idle();
		verify(rig.vault.manager, times(1)).requestLock();
		assertTrue(a.isFinishing());
	}
}
