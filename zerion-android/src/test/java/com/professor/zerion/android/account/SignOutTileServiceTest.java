package com.professor.zerion.android.account;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Looper;
import android.service.quicksettings.Tile;

import com.professor.zerion.R;
import com.professor.zerion.android.ProcessRole;
import com.professor.zerion.android.ZerionService;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.DirectorySyncShadow;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowProcess;

import java.util.ArrayList;
import java.util.List;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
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

	private void running(Context context, boolean mainProcess) {
		List<RunningAppProcessInfo> processes = new ArrayList<>();
		processes.add(process(app.getPackageName()
				+ ProcessRole.TILE_PROCESS_SUFFIX, 4243));
		if (mainProcess) processes.add(process(app.getPackageName(), 4242));
		for (Context c : new Context[] {app, context}) {
			shadowOf(c.getSystemService(ActivityManager.class))
					.setProcesses(processes);
		}
	}

	private SignOutTileService tile(boolean mainProcess) {
		SignOutTileService t = Robolectric.buildService(
				SignOutTileService.class).create().get();
		running(t, mainProcess);
		return t;
	}

	public static class RefusingTile extends SignOutTileService {

		@Override
		public ComponentName startService(Intent service) {
			throw new IllegalStateException("app is in background");
		}
	}

	private static class RefusingContext extends ContextWrapper {

		RefusingContext(Context base) {
			super(base);
		}

		@Override
		public ComponentName startService(Intent service) {
			throw new IllegalStateException("app is in background");
		}
	}

	private Intent lastExitRequest() {
		Intent found = null;
		for (Intent i : shadowOf(app).getBroadcastIntents()) {
			if (SignOutTile.ACTION_EXIT_REQUEST.equals(i.getAction())) {
				found = i;
			}
		}
		return found;
	}

	private boolean exitReceiverRegistered() {
		for (ShadowApplication.Wrapper w :
				shadowOf(app).getRegisteredReceivers()) {
			if (w.getBroadcastReceiver() instanceof ExitRequestReceiver
					&& w.getIntentFilter().hasAction(
					SignOutTile.ACTION_EXIT_REQUEST)) {
				return true;
			}
		}
		return false;
	}

	private static boolean killedWithin(long ms) throws InterruptedException {
		long end = System.currentTimeMillis() + ms;
		while (System.currentTimeMillis() < end) {
			shadowOf(Looper.getMainLooper()).idle();
			if (ShadowProcess.wasKilled(android.os.Process.myPid())) {
				return true;
			}
			Thread.sleep(25);
		}
		return ShadowProcess.wasKilled(android.os.Process.myPid());
	}

	private void assertNothingStarted() {
		assertNull(shadowOf(app).getNextStartedActivity());
		assertNull(shadowOf(app).getNextStartedService());
	}

	@Test
	public void aSignedInAccountShowsAnActiveTile() {
		SignOutTileService t = tile(true);
		t.onStartListening();
		assertEquals(Tile.STATE_ACTIVE, t.getQsTile().getState());
	}

	@Test
	public void withoutTheMainProcessTheTileIsOffAndATapDoesNothing() {
		SignOutTileService t = tile(false);
		t.onStartListening();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		t.onClick();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		assertNothingStarted();
	}

	@Test
	public void aPausedAccountServiceStillShowsAnActiveTile() {
		SignOutTileService t = tile(true);
		t.onTileAdded();
		assertEquals(Tile.STATE_ACTIVE, t.getQsTile().getState());
	}

	@Test
	public void aRefusedServiceStartReachesTheExitPathThroughTheBroadcast()
			throws Exception {
		ShadowProcess.clearKilledProcesses();
		shadowOf(app).grantPermissions(app.getPackageName()
				+ ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");
		ExitRequestReceiver.register(app);
		assertTrue(exitReceiverRegistered());
		RefusingTile t = Robolectric.buildService(RefusingTile.class)
				.create().get();
		running(t, true);

		t.onClick();

		Intent request = lastExitRequest();
		assertNotNull(request);
		assertEquals(app.getPackageName(), request.getPackage());
		assertNull(shadowOf(app).getNextStartedActivity());
		assertTrue(killedWithin(10_000));
		ShadowProcess.clearKilledProcesses();
	}

	@Test
	public void theBroadcastIsOnlyTheFallback() {
		SignOutTile.requestExit(app);
		assertNull(lastExitRequest());
		Intent exit = shadowOf(app).getNextStartedService();
		assertNotNull(exit);
		assertEquals(ZerionService.ACTION_EXIT, exit.getAction());

		SignOutTile.requestExit(new RefusingContext(app));
		Intent request = lastExitRequest();
		assertNotNull(request);
		assertEquals(app.getPackageName(), request.getPackage());
		assertNull(request.getComponent());
	}

	@Test
	public void aTapWhileSignedInAsksTheAccountServiceToExit() {
		SignOutTileService t = tile(true);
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
		SignOutTileService t = tile(true);
		t.onClick();
		assertEquals(Tile.STATE_ACTIVE, t.getQsTile().getState());

		running(t, false);
		t.onStartListening();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
	}

	@Test
	public void aTapOnALockedPhoneSignsOutWithoutUnlocking() {
		SignOutTileService t = tile(true);
		shadowOf(t).setLocked(true);
		t.onClick();
		Intent exit = shadowOf(app).getNextStartedService();
		assertNotNull(exit);
		assertEquals(ZerionService.ACTION_EXIT, exit.getAction());
		assertNull(shadowOf(app).getNextStartedActivity());
	}

	@Test
	public void theTileSaysOnlySignOut() {
		SignOutTileService t = tile(true);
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
