package com.professor.zerion.android.torstart;

import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import com.professor.zerion.R;
import com.professor.zerion.android.navdrawer.ConnectionChip;
import com.professor.zerion.android.navdrawer.NetworkStatusActivity;
import com.professor.zerion.android.settings.BridgesFragment;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class TorStartScreenTest {

	private FragmentActivity host;

	@Before
	public void setUp() {
		TorStartRules.takeNewAccount();
		host = Robolectric.buildActivity(FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
	}

	@After
	public void tearDown() {
		TorStartRules.takeNewAccount();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private TorStartDialog shown() {
		return (TorStartDialog) host.getSupportFragmentManager()
				.findFragmentByTag(TorStartDialog.TAG);
	}

	@Test
	public void outsideTorStartingTheHomeCardStillOpensNetworkStatus() {
		for (ConnectionChip.State s : new ConnectionChip.State[] {
				ConnectionChip.State.NO_INTERNET,
				ConnectionChip.State.OFFLINE_MODE,
				ConnectionChip.State.OFFLINE, ConnectionChip.State.PAUSED,
				ConnectionChip.State.CONNECTED}) {
			TorStartScreen.openFromHome(host, s);
			idle();
			Intent next = shadowOf(host).getNextStartedActivity();
			assertNotNull(s.name(), next);
			assertEquals(NetworkStatusActivity.class.getName(),
					next.getComponent().getClassName());
			assertNull(shown());
		}
	}

	@Test
	public void whileTorConnectsTheHomeCardOpensTheSteps() {
		TorStartScreen.openFromHome(host, ConnectionChip.State.CONNECTING);
		idle();
		assertNull(shadowOf(host).getNextStartedActivity());
		TorStartDialog dialog = shown();
		assertNotNull(dialog);
		TorStartScreen.openFromHome(host, ConnectionChip.State.CONNECTING);
		idle();
		assertEquals(1, host.getSupportFragmentManager().getFragments().size());
	}

	@Test
	public void theStepsScreenBlocksScreenshots() {
		TorStartScreen.openFromHome(host, ConnectionChip.State.CONNECTING);
		idle();
		Dialog d = shown().getDialog();
		assertNotNull(d);
		assertTrue((d.getWindow().getAttributes().flags
				& WindowManager.LayoutParams.FLAG_SECURE) != 0);
	}

	@Test
	public void continueClosesTheScreen() {
		TorStartScreen.openFromHome(host, ConnectionChip.State.CONNECTING);
		idle();
		TorStartDialog dialog = shown();
		assertNotNull(dialog);
		View continueButton = dialog.requireView().findViewById(
				R.id.ts_continue);
		continueButton.performClick();
		idle();
		assertNull(shown());
	}

	@Test
	public void theBridgesButtonOpensTheBridgesPageAndBackReturns() {
		TorStartScreen.openFromHome(host, ConnectionChip.State.CONNECTING);
		idle();
		TorStartDialog dialog = shown();
		assertNotNull(dialog);
		View root = dialog.requireView();
		root.findViewById(R.id.ts_bridges).performClick();
		idle();
		FragmentManager child = dialog.getChildFragmentManager();
		assertTrue(child.findFragmentById(R.id.ts_bridges_host)
				instanceof BridgesFragment);
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.ts_bridges_page).getVisibility());
		assertEquals(View.GONE,
				root.findViewById(R.id.ts_start_page).getVisibility());
		root.findViewById(R.id.ts_bridges_back).performClick();
		idle();
		assertNull(child.findFragmentById(R.id.ts_bridges_host));
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.ts_start_page).getVisibility());
		assertNotNull(shown());
	}

	@Test
	public void anOrdinarySignInShowsNothing() {
		assertFalse(TorStartScreen.showAfterNewAccount(host,
				ConnectionChip.State.CONNECTING));
		idle();
		assertNull(shown());
	}

	@Test
	public void aNewAccountShowsTheStepsOnce() {
		TorStartScreen.markNewAccount();
		assertTrue(TorStartScreen.showAfterNewAccount(host,
				ConnectionChip.State.CONNECTING));
		idle();
		assertNotNull(shown());
		assertFalse(TorStartScreen.showAfterNewAccount(host,
				ConnectionChip.State.CONNECTING));
	}

	@Test
	public void aNewAccountInOfflineModeShowsNothing() {
		TorStartScreen.markNewAccount();
		assertFalse(TorStartScreen.showAfterNewAccount(host,
				ConnectionChip.State.OFFLINE_MODE));
		idle();
		assertNull(shown());
		assertFalse(TorStartRules.takeNewAccount());
	}
}
