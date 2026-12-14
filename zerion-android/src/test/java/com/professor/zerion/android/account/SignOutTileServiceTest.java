package com.professor.zerion.android.account;

import android.app.Application;
import android.service.quicksettings.Tile;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.zerionproject.core.api.lifecycle.LifecycleManager.LifecycleState;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SignOutTileServiceTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = ApplicationProvider.getApplicationContext();

	public static class FakeSessionTile extends SignOutTileService {

		boolean signedIn;
		int signOuts;

		@Override
		boolean isSignedIn() {
			return signedIn;
		}

		@Override
		void signOut() {
			signOuts++;
			signedIn = false;
		}
	}

	@Before
	public void nothingStartedYet() {
		forgetStarted();
	}

	@After
	public void backInTheMainProcess() {
		ShadowApplication.setProcessName(app.getPackageName());
	}

	private void forgetStarted() {
		while (shadowOf(app).getNextStartedService() != null) {
			continue;
		}
		while (shadowOf(app).getNextStartedActivity() != null) {
			continue;
		}
	}

	private static FakeSessionTile tile(boolean signedIn) {
		FakeSessionTile t = Robolectric.buildService(FakeSessionTile.class)
				.create().get();
		t.signedIn = signedIn;
		return t;
	}

	private void assertNothingStarted() {
		assertNull(shadowOf(app).getNextStartedActivity());
		assertNull(shadowOf(app).getNextStartedService());
	}

	@Test
	public void signedInShowsAnActiveTile() {
		FakeSessionTile t = tile(true);
		t.onStartListening();
		assertEquals(Tile.STATE_ACTIVE, t.getQsTile().getState());
	}

	@Test
	public void signedOutShowsAnInactiveTile() {
		FakeSessionTile t = tile(false);
		t.onStartListening();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		t.onTileAdded();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
	}

	@Test
	public void theTileSaysOnlySignOut() {
		FakeSessionTile t = tile(true);
		t.onStartListening();
		String label = app.getString(R.string.sz_tile_label);
		assertEquals(label, t.getQsTile().getLabel().toString());
		assertEquals(label, t.getQsTile().getContentDescription().toString());
		assertNull(t.getQsTile().getSubtitle());
	}

	@Test
	public void aTapWhileSignedInSignsOutAndTurnsTheTileOff() {
		FakeSessionTile t = tile(true);
		t.onStartListening();
		t.onClick();
		assertEquals(1, t.signOuts);
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		assertNothingStarted();
	}

	@Test
	public void aTapOnALockedPhoneSignsOutWithoutUnlocking() {
		FakeSessionTile t = tile(true);
		shadowOf(t).setLocked(true);
		t.onClick();
		assertEquals(1, t.signOuts);
		assertNothingStarted();
	}

	@Test
	public void aTapWhileSignedOutDoesNothing() {
		FakeSessionTile t = tile(false);
		t.onClick();
		assertEquals(0, t.signOuts);
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		assertNothingStarted();
	}

	@Test
	public void withoutAnOpenAccountTheTileIsOffAndATapStartsNothing() {
		SignOutTileService t = Robolectric.buildService(
				SignOutTileService.class).create().get();
		t.onStartListening();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		forgetStarted();
		t.onClick();
		assertEquals(Tile.STATE_INACTIVE, t.getQsTile().getState());
		assertNothingStarted();
	}

	@Test
	public void outsideTheMainProcessNobodyIsSignedIn() {
		ShadowApplication.setProcessName(
				app.getPackageName() + ":zerion_startup_failure");
		assertFalse(SignOutTile.signedIn(app));
	}

	@Test
	public void signedInMeansAKeyAndAnAccountThatIsNotStopping() {
		assertFalse(SignOutTile.signedIn(false, LifecycleState.RUNNING));
		assertTrue(SignOutTile.signedIn(true, LifecycleState.CREATED));
		assertTrue(SignOutTile.signedIn(true, LifecycleState.STARTING_SERVICES));
		assertTrue(SignOutTile.signedIn(true, LifecycleState.RUNNING));
		assertFalse(SignOutTile.signedIn(true, LifecycleState.STOPPING));
		assertFalse(SignOutTile.signedIn(true, LifecycleState.STOPPED));
	}

	@Test
	public void theStatesAreActiveAndInactive() {
		assertEquals(Tile.STATE_ACTIVE, SignOutTile.state(true));
		assertEquals(Tile.STATE_INACTIVE, SignOutTile.state(false));
	}
}
