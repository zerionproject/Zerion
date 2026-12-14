package com.professor.zerion.android.settings;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.backup.AccountTransferManager.Status;
import com.professor.zerion.android.settings.TransferSteps.State;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import androidx.core.view.ViewCompat;
import androidx.fragment.app.FragmentActivity;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class TransferStepsTest {

	@Test
	public void beforeAnythingIsReportedEveryStepIsPending() {
		assertArrayEquals(new State[] {State.PENDING, State.PENDING,
				State.PENDING}, TransferSteps.states(
				TransferSteps.receiving(), null));
	}

	@Test
	public void theReportedStepIsCurrentEarlierOnesAreDone() {
		assertArrayEquals(new State[] {State.DONE, State.DONE, State.DONE,
						State.CURRENT, State.PENDING},
				TransferSteps.states(TransferSteps.sending(),
						Status.TRANSFERRING));
		assertArrayEquals(new State[] {State.DONE, State.CURRENT,
						State.PENDING},
				TransferSteps.states(TransferSteps.receiving(),
						Status.AUTHENTICATING));
	}

	@Test
	public void doneMarksEveryStepDone() {
		for (State s : TransferSteps.states(TransferSteps.sending(),
				Status.DONE)) {
			assertEquals(State.DONE, s);
		}
	}

	@Test
	public void aStatusTheSideNeverReportsChangesNothing() {
		assertNull(TransferSteps.states(TransferSteps.receiving(),
				Status.TRANSFERRING));
		assertNull(TransferSteps.states(TransferSteps.sending(),
				Status.CONNECTING));
	}

	@Test
	public void theSenderShowsTheCodeToScanUntilThePhonesTalk() {
		assertTrue(TransferSteps.pairing(null));
		assertTrue(TransferSteps.pairing(Status.PUBLISHING));
		assertTrue(TransferSteps.pairing(Status.WAITING_FOR_PEER));
		assertFalse(TransferSteps.pairing(Status.AUTHENTICATING));
		assertFalse(TransferSteps.pairing(Status.TRANSFERRING));
		assertFalse(TransferSteps.pairing(Status.IMPORTING));
		assertFalse(TransferSteps.pairing(Status.DONE));
	}

	@Test
	public void theStepsAreTheOnesTheTransferReports() {
		assertArrayEquals(new Status[] {Status.PUBLISHING,
				Status.WAITING_FOR_PEER, Status.AUTHENTICATING,
				Status.TRANSFERRING, Status.IMPORTING},
				TransferSteps.sending());
		assertArrayEquals(new Status[] {Status.CONNECTING,
				Status.AUTHENTICATING, Status.IMPORTING},
				TransferSteps.receiving());
	}

	@Test
	public void theReceiverShowsItsCodeOnlyWhileTheOldPhoneChecksIt() {
		assertTrue(TransferReceiveFragment.showsCode(Status.AUTHENTICATING,
				"123 456"));
		assertFalse(TransferReceiveFragment.showsCode(Status.AUTHENTICATING,
				null));
		assertFalse(TransferReceiveFragment.showsCode(Status.IMPORTING,
				"123 456"));
		assertFalse(TransferReceiveFragment.showsCode(Status.DONE,
				"123 456"));
		assertFalse(TransferReceiveFragment.showsCode(null, "123 456"));
	}

	@Test
	public void theChecklistSaysEachStepsStateInWords() {
		FragmentActivity host = Robolectric.buildActivity(
				FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		LinearLayout list = new LinearLayout(host);
		TransferSteps.show(list, TransferSteps.receiving(),
				Status.AUTHENTICATING);
		assertEquals(3, list.getChildCount());
		String[] expected = {host.getString(R.string.transfer_status_done),
				host.getString(R.string.sy_transfer_step_current),
				host.getString(R.string.sy_transfer_step_pending)};
		for (int i = 0; i < 3; i++) {
			View row = list.getChildAt(i);
			assertEquals(expected[i],
					String.valueOf(ViewCompat.getStateDescription(row)));
		}
		TextView second = list.getChildAt(1).findViewById(R.id.sy_step_label);
		assertEquals(host.getString(R.string.transfer_status_authenticating),
				second.getText().toString());
		TransferSteps.show(list, TransferSteps.receiving(), Status.DONE);
		assertEquals(3, list.getChildCount());
		for (int i = 0; i < 3; i++) {
			assertEquals(expected[0], String.valueOf(
					ViewCompat.getStateDescription(list.getChildAt(i))));
		}
	}

	@Test
	public void bothTransferPagesCarryTheChecklistAndTheKeepOpenNote() {
		FragmentActivity host = Robolectric.buildActivity(
				FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		View send = LayoutInflater.from(host).inflate(
				R.layout.fragment_transfer_send, null, false);
		assertNotNull(send.findViewById(R.id.transfer_qr));
		assertNotNull(send.findViewById(R.id.transfer_status));
		assertEquals(View.VISIBLE,
				send.findViewById(R.id.transfer_pairing).getVisibility());
		assertEquals(View.GONE,
				send.findViewById(R.id.transfer_progress).getVisibility());
		assertNotNull(send.findViewById(R.id.transfer_steps));
		assertNotNull(send.findViewById(R.id.sy_transfer_keep_open));
		View receive = LayoutInflater.from(host).inflate(
				R.layout.fragment_transfer_receive, null, false);
		assertEquals(View.VISIBLE,
				receive.findViewById(R.id.transfer_progress).getVisibility());
		assertNotNull(receive.findViewById(R.id.transfer_steps));
		assertNotNull(receive.findViewById(R.id.sy_transfer_keep_open));
		assertEquals(View.GONE,
				receive.findViewById(R.id.transfer_code_card).getVisibility());
		assertNotNull(receive.findViewById(R.id.transfer_code));
	}
}
