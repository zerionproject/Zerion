package com.professor.zerion.android.navdrawer;

import com.professor.zerion.R;
import com.professor.zerion.android.navdrawer.TorStatusDecider.Status;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TorStatusDetailsTest {

	@Test
	public void theAddressIsCalledPublishedOnlyWhenItIs() {
		assertEquals(R.string.sy_status_address_published,
				TorStatusFragment.addressValue(Status.CONNECTED, true));
		assertEquals(R.string.sy_status_address_published,
				TorStatusFragment.addressValue(Status.ENTRY_RELAY_FAILING,
						true));
		assertEquals(R.string.sy_status_address_waiting,
				TorStatusFragment.addressValue(Status.ENTRY_RELAY_FAILING,
						false));
		for (Status waiting : new Status[] {Status.PUBLISHING,
				Status.BOOTSTRAPPING, Status.CONNECTING, Status.CLOCK_SKEW,
				Status.DISABLED}) {
			assertEquals(waiting.name(), R.string.sy_status_address_waiting,
					TorStatusFragment.addressValue(waiting, true));
		}
		assertEquals(R.string.network_status_off,
				TorStatusFragment.addressValue(Status.OFFLINE_MODE, true));
	}

	@Test
	public void theFirstRelayRowShowsOnlyOnceTorHasOne() {
		assertTrue(TorStatusFragment.knowsFirstRelay(Status.CONNECTED));
		assertTrue(TorStatusFragment.knowsFirstRelay(Status.PUBLISHING));
		assertTrue(TorStatusFragment.knowsFirstRelay(
				Status.ENTRY_RELAY_FAILING));
		assertFalse(TorStatusFragment.knowsFirstRelay(Status.CONNECTING));
		assertFalse(TorStatusFragment.knowsFirstRelay(Status.BOOTSTRAPPING));
		assertFalse(TorStatusFragment.knowsFirstRelay(Status.OFFLINE_MODE));
		assertFalse(TorStatusFragment.knowsFirstRelay(Status.DISABLED));
		assertFalse(TorStatusFragment.knowsFirstRelay(Status.CLOCK_SKEW));
	}

	@Test
	public void theDotIsGreenOnlyWhenConnected() {
		assertEquals(R.drawable.ic_dot_success,
				TorStatusFragment.pillDot(Status.CONNECTED));
		assertEquals(R.drawable.ic_dot_warning,
				TorStatusFragment.pillDot(Status.ENTRY_RELAY_FAILING));
		assertEquals(R.drawable.ic_dot_warning,
				TorStatusFragment.pillDot(Status.PUBLISHING));
		assertEquals(R.drawable.ic_dot_danger,
				TorStatusFragment.pillDot(Status.DISABLED));
		assertEquals(0, TorStatusFragment.pillDot(Status.OFFLINE_MODE));
	}

	@Test
	public void theBridgeButtonSaysWhatItWillDo() {
		assertEquals(R.string.sy_status_use_bridges,
				TorStatusFragment.bridgesAction(false));
		assertEquals(R.string.sy_status_change_bridges,
				TorStatusFragment.bridgesAction(true));
	}
}
