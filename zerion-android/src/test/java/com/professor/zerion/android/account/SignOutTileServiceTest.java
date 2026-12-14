package com.professor.zerion.android.account;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.ActivityManager.RunningServiceInfo;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.service.quicksettings.Tile;

import com.professor.zerion.R;
import com.professor.zerion.android.ProcessRole;
import com.professor.zerion.android.ZerionService;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SignOutTileServiceTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = ApplicationProvider.getApplicationContext();

	@Before
	public void nothingStartedYet() {
		while (shadowOf(app).getNextStartedService() != null) {
			continue;
		}
		while (shadowOf(app).getNextStartedActivity() != null) {
			continue;
		}
	}

	private static RunningAppProcessInfo process(String name, int pid) {
		return new RunningAppProcessInfo(name, pid, null);
	}

	private void running(Context context, boolean mainProcess,
			boolean accountService) {
		List<RunningAppProcessInfo> processes = new ArrayList<>();
		processes.add(process(app.getPackageName()
				+ ProcessRole.TILE_PROCESS_SUFFIX, 4243));
		if (mainProcess) processes.add(process(app.getPackageName(), 4242));
		List<RunningServiceInfo> services = new ArrayList<>();
		if (accountService) {
			RunningServiceInfo s = new RunningServiceInfo();
			s.service = new ComponentName(app, ZerionService.class);
			s.process = app.getPackageName();
			s.started = true;
			s.foreground = true;
			services.add(s);
		}
		for (Context c : new Context[] {app, context}) {
			ActivityManager am = c.getSystemService(ActivityManager.class);
			shadowOf(am).setProcesses(processes);
			shadowOf(am).setServices(services);
		}
	}

	private SignOutTileService tile(boolean mainProcess,
			boolean accountService) {
		SignOutTileService t = Robolectric.buildService(
				SignOutTileService.class).create().get();
		running(t, mainProcess, accountService);
		return t;
	}

	private void assertNothingStarted() {
		assertNull(shadowOf(app).getNextStartedActivity());
		assertNull(shadowOf(app).getNextStartedService());
	}

	@Test
	public void aSignedInAccountShowsAnActiveTile() {
		SignOutTileService t = tile(true, true);
		t.onStartListening();
		assertEquals(Tile.STATE_ACTIVE, t.getQsTile().getState());
	}

	@Test
	public void withoutTheMainProcessTheTileIsOffAndATapDoesNothing() {
		SignOutTileService t = tile(false, false);
		t.onStartListening();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		t.onClick();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		assertNothingStarted();
	}

	@Test
	public void aRunningAppWithoutAnOpenAccountIsNotSignedIn() {
		SignOutTileService t = tile(true, false);
		t.onTileAdded();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		t.onClick();
		assertNothingStarted();
	}

	@Test
	public void aTapWhileSignedInAsksTheAccountServiceToExit() {
		SignOutTileService t = tile(true, true);
		t.onClick();

		Intent exit = shadowOf(app).getNextStartedService();
		assertNotNull(exit);
		assertEquals(ZerionService.ACTION_EXIT, exit.getAction());
		assertEquals(ZerionService.class.getName(),
				exit.getComponent().getClassName());
		assertNull(shadowOf(app).getNextStartedActivity());
		assertNull(shadowOf(app).getNextStartedService());
	}

	@Test
	public void theStateAfterATapIsReadBack() {
		SignOutTileService t = tile(true, true);
		t.onClick();
		assertEquals(Tile.STATE_ACTIVE, t.getQsTile().getState());

		running(t, false, false);
		t.onStartListening();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
	}

	@Test
	public void aTapOnALockedPhoneSignsOutWithoutUnlocking() {
		SignOutTileService t = tile(true, true);
		shadowOf(t).setLocked(true);
		t.onClick();
		Intent exit = shadowOf(app).getNextStartedService();
		assertNotNull(exit);
		assertEquals(ZerionService.ACTION_EXIT, exit.getAction());
		assertNull(shadowOf(app).getNextStartedActivity());
	}

	@Test
	public void anAccountServiceInAnotherProcessDoesNotCount() {
		SignOutTileService t = tile(true, false);
		RunningServiceInfo s = new RunningServiceInfo();
		s.service = new ComponentName(app, ZerionService.class);
		s.process = app.getPackageName() + ProcessRole.TILE_PROCESS_SUFFIX;
		s.started = true;
		shadowOf(t.getSystemService(ActivityManager.class))
				.setServices(Collections.singletonList(s));
		shadowOf(app.getSystemService(ActivityManager.class))
				.setServices(Collections.singletonList(s));
		t.onStartListening();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
	}

	@Test
	public void theTileSaysOnlySignOut() {
		SignOutTileService t = tile(true, true);
		t.onStartListening();
		String label = app.getString(R.string.sign_out_button);
		assertEquals(label, t.getQsTile().getLabel().toString());
		assertEquals(label, t.getQsTile().getContentDescription().toString());
		assertNull(t.getQsTile().getSubtitle());
	}

	@Test
	public void theStatesAreActiveAndInactive() {
		assertEquals(Tile.STATE_ACTIVE, SignOutTile.state(true));
		assertEquals(Tile.STATE_INACTIVE, SignOutTile.state(false));
	}
}
