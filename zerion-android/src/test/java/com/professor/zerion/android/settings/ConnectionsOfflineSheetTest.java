package com.professor.zerion.android.settings;

import android.os.Looper;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.professor.zerion.R;
import com.professor.zerion.android.settings.ConnectionsOfflineSheet.Mesh;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import androidx.fragment.app.FragmentActivity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class ConnectionsOfflineSheetTest {

	private static FragmentActivity host() {
		FragmentActivity host = Robolectric.buildActivity(
				FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		return host;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void theMeshStateComesFromThePhoneAndTheSwitch() {
		assertEquals(Mesh.UNSUPPORTED,
				ConnectionsOfflineSheet.mesh(false, false));
		assertEquals(Mesh.UNSUPPORTED,
				ConnectionsOfflineSheet.mesh(false, true));
		assertEquals(Mesh.RUNNING, ConnectionsOfflineSheet.mesh(true, true));
		assertEquals(Mesh.TURNS_ON,
				ConnectionsOfflineSheet.mesh(true, false));
	}

	@Test
	public void nearbyContactsAreCalledReachableOnlyWhileTheMeshRuns() {
		assertEquals(R.string.sy_offline_value_reachable,
				ConnectionsOfflineSheet.meshValue(Mesh.RUNNING));
		assertEquals(R.string.sy_offline_value_mesh_turns_on,
				ConnectionsOfflineSheet.meshValue(Mesh.TURNS_ON));
		assertEquals(R.string.sy_offline_value_unavailable,
				ConnectionsOfflineSheet.meshValue(Mesh.UNSUPPORTED));
	}

	@Test
	public void internetMessagingIsCalledStoppedOnlyWhereOfflineModeWorks() {
		assertEquals(R.string.sy_offline_value_stopped,
				ConnectionsOfflineSheet.internetValue(Mesh.RUNNING));
		assertEquals(R.string.sy_offline_value_stopped,
				ConnectionsOfflineSheet.internetValue(Mesh.TURNS_ON));
		assertEquals(R.string.sy_offline_value_unchanged,
				ConnectionsOfflineSheet.internetValue(Mesh.UNSUPPORTED));
	}

	@Test
	public void goOfflineConfirmsOnceAndDoesNotCancel() {
		int[] confirmed = {0};
		int[] cancelled = {0};
		BottomSheetDialog sheet = ConnectionsOfflineSheet.show(host(),
				Mesh.RUNNING, () -> confirmed[0]++, () -> cancelled[0]++);
		idle();
		assertTrue(sheet.isShowing());
		assertEquals(0, confirmed[0]);
		TextView nearby = sheet.findViewById(R.id.sy_offline_mesh_value);
		assertNotNull(nearby);
		assertEquals(nearby.getContext().getString(
				R.string.sy_offline_value_reachable),
				nearby.getText().toString());
		sheet.findViewById(R.id.sy_offline_confirm).performClick();
		idle();
		assertFalse(sheet.isShowing());
		assertEquals(1, confirmed[0]);
		assertEquals(0, cancelled[0]);
	}

	@Test
	public void cancelAndSwipingAwayLeaveThePhoneOnline() {
		int[] confirmed = {0};
		int[] cancelled = {0};
		BottomSheetDialog sheet = ConnectionsOfflineSheet.show(host(),
				Mesh.TURNS_ON, () -> confirmed[0]++, () -> cancelled[0]++);
		idle();
		sheet.findViewById(R.id.sy_offline_cancel).performClick();
		idle();
		assertEquals(0, confirmed[0]);
		assertEquals(1, cancelled[0]);
		sheet = ConnectionsOfflineSheet.show(host(), Mesh.TURNS_ON,
				() -> confirmed[0]++, () -> cancelled[0]++);
		idle();
		sheet.cancel();
		idle();
		assertEquals(0, confirmed[0]);
		assertEquals(2, cancelled[0]);
	}
}
