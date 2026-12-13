package com.professor.zerion.android.login;

import android.app.Application;
import android.os.Looper;

import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.zerionproject.core.account.ProfileFillersForTests;
import org.zerionproject.core.util.IoUtils;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class StartupWithFillersTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final long TIMEOUT_MS = 20_000;

	private final Application app = RuntimeEnvironment.getApplication();

	@Before
	@After
	public void clearProfiles() {
		IoUtils.deleteFileOrDir(new File(app.getFilesDir(), "profiles"));
		File marker = new File(app.getFilesDir().getAbsoluteFile()
				.getParentFile(), "erase.requested");
		if (marker.exists()) assertTrue(marker.delete());
		for (String name : new String[] {"login.lockout",
				"password.check.lockout"}) {
			File lockout = new File(app.getFilesDir(), name);
			if (lockout.exists()) assertTrue(lockout.delete());
		}
	}

	private File write(String path) throws IOException {
		File f = new File(app.getFilesDir(), path);
		File dir = f.getParentFile();
		assertTrue(dir.isDirectory() || dir.mkdirs());
		Files.write(f.toPath(), "left over".getBytes(StandardCharsets.UTF_8));
		return f;
	}

	private List<String> addFillers(int count) throws IOException {
		List<String> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			String id = ProfileFillersForTests.addFiller(app);
			assertTrue(ProfileFillersForTests.isFiller(app, id));
			ids.add(id);
		}
		return ids;
	}

	private String fillersLeft(List<String> ids) {
		int left = 0;
		for (String id : ids) {
			if (ProfileFillersForTests.isFiller(app, id)) left++;
		}
		String[] folders = new File(app.getFilesDir(), "profiles").list();
		return left + " fillers in " + (folders == null ? 0 : folders.length)
				+ " folders";
	}

	private String decide() throws Exception {
		ActivityController<StartupActivity> c =
				Robolectric.buildActivity(StartupActivity.class).create();
		try {
			Field f = StartupActivity.class.getDeclaredField("viewModel");
			f.setAccessible(true);
			StartupViewModel viewModel = (StartupViewModel) f.get(c.get());
			AtomicReference<StartupViewModel.StartupDecision> decision =
					new AtomicReference<>();
			viewModel.decideStartAsync(decision::set);
			long end = System.currentTimeMillis() + TIMEOUT_MS;
			while (decision.get() == null
					&& System.currentTimeMillis() < end) {
				Thread.sleep(20);
				shadowOf(Looper.getMainLooper()).idle();
			}
			shadowOf(Looper.getMainLooper()).idle();
			return decision.get() + ", account "
					+ (viewModel.accountExists() ? "exists" : "missing");
		} finally {
			c.destroy();
		}
	}

	@Test
	public void aProfileWithKeysBesideFillersGoesToSignIn()
			throws Exception {
		write("profiles/u1/key/db.key");
		File database = write("profiles/u1/db/db.sqlite");
		List<String> fillers = addFillers(7);

		assertEquals("SIGN_IN, account exists", decide());
		assertEquals("7 fillers in 8 folders", fillersLeft(fillers));
		assertTrue(database.isFile());
	}

	@Test
	public void aProfileWithoutKeysBesideFillersAsksTheUser()
			throws Exception {
		File database = write("profiles/u1/db/db.sqlite");
		File state = write("profiles/u1/key/db.key.state");
		List<String> fillers = addFillers(7);

		assertEquals("DATA_WITHOUT_ACCOUNT, account missing", decide());
		assertEquals("7 fillers in 8 folders", fillersLeft(fillers));
		assertTrue(database.isFile());
		assertTrue(state.isFile());
	}

	@Test
	public void fillersAloneAskTheUser() throws Exception {
		List<String> fillers = addFillers(7);

		assertEquals("DATA_WITHOUT_ACCOUNT, account missing", decide());
		assertEquals("7 fillers in 7 folders", fillersLeft(fillers));
	}

	@Test
	public void aFillerWhoseMarkCannotBeReadNowStillGoesToSignIn()
			throws Exception {
		List<String> fillers = addFillers(7);

		TestAndroidKeyStore.failKeyLookups = 1_000_000;
		String locked;
		try {
			locked = decide();
		} finally {
			TestAndroidKeyStore.failKeyLookups = 0;
		}

		assertEquals("SIGN_IN, account exists", locked);
		assertEquals("7 fillers in 7 folders", fillersLeft(fillers));
		assertEquals("DATA_WITHOUT_ACCOUNT, account missing", decide());
	}
}
