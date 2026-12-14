package com.professor.zerion.android;

import android.app.Application;
import android.content.Intent;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.security.TestZerionEncryptedPrefs;
import com.professor.zerion.android.security.ZerionEncryptedPrefs;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.DirectorySyncShadow;

import org.briarproject.android.dontkillmelib.wakelock.AndroidWakeLockManager;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.system.AndroidExecutor;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
public class ExitRequestTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = ApplicationProvider.getApplicationContext();

	@Before
	public void noExitYet() {
		ZerionService.cancelPendingExit();
		ZerionService.exitStuckAfterMs = ZerionService.EXIT_STUCK_AFTER_MS;
		ShadowProcess.clearKilledProcesses();
	}

	@After
	public void forgetTheExit() {
		ZerionService.cancelPendingExit();
		ZerionService.exitStuckAfterMs = ZerionService.EXIT_STUCK_AFTER_MS;
		ShadowProcess.clearKilledProcesses();
		TestZerionEncryptedPrefs.reset();
	}

	private static Intent exit() {
		return new Intent(ZerionService.ACTION_EXIT);
	}

	private ZerionService service() {
		return Robolectric.buildService(ZerionService.class).create().get();
	}

	private ZerionService signedIn(boolean shutdownRuns) {
		ZerionService s = service();
		AccountManager account = mock(AccountManager.class);
		when(account.hasDatabaseKey()).thenReturn(true);
		s.accountManager = account;
		LifecycleManager lifecycle = mock(LifecycleManager.class);
		when(lifecycle.getLifecycleState()).thenReturn(
				LifecycleManager.LifecycleState.RUNNING);
		s.lifecycleManager = lifecycle;
		s.androidExecutor = mock(AndroidExecutor.class);
		AndroidWakeLockManager wake = mock(AndroidWakeLockManager.class);
		if (shutdownRuns) {
			doAnswer(i -> {
				((Runnable) i.getArgument(0)).run();
				return null;
			}).when(wake).runWakefully(any(Runnable.class), anyString());
			doAnswer(i -> {
				((Runnable) i.getArgument(0)).run();
				return null;
			}).when(wake).executeWakefully(any(Runnable.class), anyString());
		}
		s.wakeLockManager = wake;
		return s;
	}

	private static boolean killedWithin(long ms) throws InterruptedException {
		long end = System.currentTimeMillis() + ms;
		while (System.currentTimeMillis() < end) {
			if (ShadowProcess.wasKilled(android.os.Process.myPid())) {
				return true;
			}
			Thread.sleep(25);
		}
		return ShadowProcess.wasKilled(android.os.Process.myPid());
	}

	private static void storageFails() throws Exception {
		Field f = ZerionEncryptedPrefs.class.getDeclaredField(
				"valuesUnreadable");
		f.setAccessible(true);
		f.setBoolean(null, true);
		assertTrue(AppModule.isSecureStorageFailed());
	}

	@Test
	public void anExitWhenStorageFailedStillEndsTheProcess() throws Exception {
		ZerionService s = service();
		storageFails();

		s.onStartCommand(exit(), 0, 1);

		assertTrue(killedWithin(10_000));
	}

	@Test
	public void anExitWithoutAnOpenAccountEndsTheProcessWithoutWaiting()
			throws Exception {
		ZerionService s = service();

		s.onStartCommand(exit(), 0, 1);

		assertTrue(killedWithin(10_000));
	}

	@Test
	public void theCacheIsSweptBeforeTheProcessEnds() throws Exception {
		ZerionService.exitStuckAfterMs = 120_000;
		File leftover = new File(app.getCacheDir(), "sz_leftover.bin");
		try (FileOutputStream out = new FileOutputStream(leftover)) {
			out.write(new byte[] {1, 2, 3});
		}
		ZerionService s = signedIn(true);

		s.onStartCommand(exit(), 0, 1);

		assertTrue(killedWithin(10_000));
		assertFalse("the cache is swept before the kill", leftover.exists());
	}

	@Test
	public void aStuckExitIsEndedAfterTheTimeLimit() throws Exception {
		ZerionService.exitStuckAfterMs = 300;
		ZerionService s = signedIn(false);

		s.onStartCommand(exit(), 0, 1);

		assertTrue(killedWithin(10_000));
	}

	@Test
	public void aSecondRequestEndsAStuckExit() throws Exception {
		ZerionService.exitStuckAfterMs = 120_000;
		ZerionService s = signedIn(false);
		s.onStartCommand(exit(), 0, 1);
		assertFalse(killedWithin(500));

		ZerionService.exitStuckAfterMs = 0;
		s.onStartCommand(exit(), 0, 2);

		assertTrue(killedWithin(10_000));
	}

	@Test
	public void aSecondRequestLeavesAnExitThatIsOnTimeAlone() {
		assertFalse(ZerionService.exitStuck(5_000, 1_000, 10_000, false));
		assertTrue(ZerionService.exitStuck(11_000, 1_000, 10_000, false));
		assertFalse(ZerionService.exitStuck(11_000, 1_000, 10_000, true));
		assertFalse(ZerionService.exitStuck(11_000, 0, 10_000, false));
	}
}
