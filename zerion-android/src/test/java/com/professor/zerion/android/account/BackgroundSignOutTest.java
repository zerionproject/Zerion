package com.professor.zerion.android.account;

import android.app.Application;
import android.content.Intent;

import com.professor.zerion.android.ZerionService;
import com.professor.zerion.android.message.PendingSends;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.util.ClearableClipboardShadow;
import com.professor.zerion.android.vault.DirectorySyncShadow;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, shadows = {ClearableClipboardShadow.class,
		DirectorySyncShadow.class})
public class BackgroundSignOutTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String SCOPE =
			PendingSends.groupScope(new byte[] {7, 1});

	private final Application app = ApplicationProvider.getApplicationContext();

	@Test
	public void signingOutAsksTheServiceToExit() {
		while (shadowOf(app).getNextStartedService() != null) {
			continue;
		}

		BackgroundSignOut.signOut(app);

		Intent started = shadowOf(app).getNextStartedService();
		assertNotNull(started);
		assertEquals(ZerionService.ACTION_EXIT, started.getAction());
		assertNotNull(started.getComponent());
		assertEquals(ZerionService.class.getName(),
				started.getComponent().getClassName());
	}

	@Test
	public void signingOutLeavesNoUnsentMessageBehind() {
		PendingSends.get().clear();
		PendingSends.get().addNotSent(SCOPE, "secret", null, 6, true,
				() -> PendingSends.Result.failed(null));

		BackgroundSignOut.signOut(app);

		assertTrue(PendingSends.get().entries(SCOPE).isEmpty());
		assertTrue(PendingSends.get().takeNotices(SCOPE).isEmpty());
	}
}
