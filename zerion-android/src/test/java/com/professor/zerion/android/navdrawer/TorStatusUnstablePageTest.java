package com.professor.zerion.android.navdrawer;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.settings.BridgesFragment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.zerionproject.core.api.network.NetworkStatus;
import org.zerionproject.core.api.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, qualifiers = "w360dp-h740dp")
public class TorStatusUnstablePageTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static void set(Object o, String name, Object value)
			throws Exception {
		Field f = TorStatusFragment.class.getDeclaredField(name);
		f.setAccessible(true);
		f.set(o, value);
	}

	private static void update(Fragment f, Plugin.State state)
			throws Exception {
		Method update = TorStatusFragment.class.getDeclaredMethod(
				"updateTorStatus", Plugin.State.class);
		update.setAccessible(true);
		update.invoke(f, state);
		idle();
	}

	private static NetworkStatusActivity open() {
		NetworkStatusActivity screen = Robolectric.buildActivity(
				NetworkStatusActivity.class).setup().get();
		idle();
		return screen;
	}

	private static Fragment page(NetworkStatusActivity screen) {
		Fragment f = screen.getSupportFragmentManager()
				.findFragmentById(R.id.fragmentContainer);
		assertNotNull(f);
		return f;
	}

	private static void unstable(Fragment f, boolean usingBridges)
			throws Exception {
		set(f, "lastNetworkStatus", new NetworkStatus(true, false, false));
		set(f, "torOnionPublished", true);
		set(f, "torEntryRelayFailing", true);
		set(f, "torUsingBridges", usingBridges);
		update(f, Plugin.State.ACTIVE);
	}

	@Test
	public void anUnstableFirstRelayShowsTheWarningAndBothWaysOut()
			throws Exception {
		NetworkStatusActivity screen = open();
		Fragment f = page(screen);
		unstable(f, false);
		assertEquals(View.VISIBLE,
				screen.findViewById(R.id.torUnstableCard).getVisibility());
		TextView warning = screen.findViewById(R.id.torUnstableText);
		assertEquals(screen.getString(
				R.string.tor_hidden_services_entry_relay_now),
				warning.getText().toString());
		TextView bridges = screen.findViewById(R.id.torUseBridgesButton);
		assertEquals(View.VISIBLE, bridges.getVisibility());
		assertEquals(screen.getString(R.string.sy_status_use_bridges),
				bridges.getText().toString());
		assertEquals(View.VISIBLE,
				screen.findViewById(R.id.torWaitButton).getVisibility());
		assertEquals(View.VISIBLE,
				screen.findViewById(R.id.torRestartButton).getVisibility());
		TextView relay = screen.findViewById(R.id.torRelayValue);
		assertEquals(screen.getString(R.string.sy_status_relay_failing),
				relay.getText().toString());
		TextView status = screen.findViewById(R.id.torStatusText);
		assertEquals(screen.getString(R.string.tor_status_entry_relay),
				status.getText().toString());
	}

	@Test
	public void withBridgesInUseTheButtonOffersToChangeThem()
			throws Exception {
		NetworkStatusActivity screen = open();
		unstable(page(screen), true);
		TextView bridges = screen.findViewById(R.id.torUseBridgesButton);
		assertEquals(screen.getString(R.string.sy_status_change_bridges),
				bridges.getText().toString());
		TextView warning = screen.findViewById(R.id.torUnstableText);
		assertEquals(screen.getString(
				R.string.tor_hidden_services_entry_relay_bridges),
				warning.getText().toString());
		TextView value = screen.findViewById(R.id.torBridgesValue);
		assertEquals(screen.getString(R.string.sy_status_bridges_on),
				value.getText().toString());
	}

	@Test
	public void aHealthyConnectionShowsNoWarningAndKeepsRestart()
			throws Exception {
		NetworkStatusActivity screen = open();
		Fragment f = page(screen);
		set(f, "lastNetworkStatus", new NetworkStatus(true, false, false));
		set(f, "torOnionPublished", true);
		update(f, Plugin.State.ACTIVE);
		assertEquals(View.GONE,
				screen.findViewById(R.id.torUnstableCard).getVisibility());
		assertEquals(View.GONE,
				screen.findViewById(R.id.torUseBridgesButton).getVisibility());
		assertEquals(View.GONE,
				screen.findViewById(R.id.torWaitButton).getVisibility());
		assertEquals(View.VISIBLE,
				screen.findViewById(R.id.torRestartButton).getVisibility());
		TextView address = screen.findViewById(R.id.torAddressValue);
		assertEquals(screen.getString(R.string.sy_status_address_published),
				address.getText().toString());
	}

	@Test
	public void useBridgesOpensTheBridgesPageAndBackReturns()
			throws Exception {
		NetworkStatusActivity screen = open();
		unstable(page(screen), false);
		screen.findViewById(R.id.torUseBridgesButton).performClick();
		screen.getSupportFragmentManager().executePendingTransactions();
		idle();
		Fragment shown = screen.getSupportFragmentManager()
				.findFragmentById(R.id.fragmentContainer);
		assertTrue(String.valueOf(shown), shown instanceof BridgesFragment);
		screen.getOnBackPressedDispatcher().onBackPressed();
		screen.getSupportFragmentManager().executePendingTransactions();
		idle();
		shown = screen.getSupportFragmentManager()
				.findFragmentById(R.id.fragmentContainer);
		assertTrue(String.valueOf(shown), shown instanceof TorStatusFragment);
	}
}
