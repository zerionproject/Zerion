package com.professor.zerion.android.contact.add.remote;

import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.contact.request.InviteLinksActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class PairInPersonScreenTest {

	private static AddContactActivity open() {
		AddContactActivity a = Robolectric.buildActivity(
				AddContactActivity.class).setup().get();
		a.showNextFragment(new QrExchangeFragment());
		shadowOf(Looper.getMainLooper()).idle();
		return a;
	}

	private static String text(AddContactActivity a, int id) {
		TextView v = a.findViewById(id);
		assertNotNull(v);
		assertEquals(View.VISIBLE, v.getVisibility());
		return v.getText().toString();
	}

	@Test
	public void theScreenSaysWhatPairingInPersonTakes() {
		AddContactActivity a = open();
		assertEquals("Pairing, in person", text(a, R.id.qrPairPill));
		assertEquals("Meet in person.\nScan each other.",
				text(a, R.id.qrModeText));
		assertEquals("You scan their code and they scan yours. Then you both"
						+ " tap Continue and enter a name.",
				text(a, R.id.qrPairExplanation));
	}

	@Test
	public void theCodeAndTheCameraStayOneTapApart() {
		AddContactActivity a = open();
		View code = a.findViewById(R.id.qrCodePane);
		View camera = a.findViewById(R.id.qrCameraPane);
		assertEquals(View.VISIBLE, code.getVisibility());
		assertEquals(View.GONE, camera.getVisibility());
		a.findViewById(R.id.qrModeScan).performClick();
		assertEquals(View.GONE, code.getVisibility());
		assertEquals(View.VISIBLE, camera.getVisibility());
		a.findViewById(R.id.qrModeMine).performClick();
		assertEquals(View.VISIBLE, code.getVisibility());
		assertEquals(View.GONE, camera.getVisibility());
		assertNotNull(a.findViewById(R.id.previewView));
		assertNotNull(a.findViewById(R.id.qrCodeImage));
		assertNotNull(a.findViewById(R.id.statusText));
		assertNotNull(a.findViewById(R.id.continueButton));
	}

	@Test
	public void theInviteLinkButtonOpensTheInviteLinks() {
		AddContactActivity a = open();
		assertEquals("Share an invite link instead",
				text(a, R.id.qrShareInviteLink));
		a.findViewById(R.id.qrShareInviteLink).performClick();
		boolean opened = false;
		Intent next;
		while ((next = shadowOf(a).getNextStartedActivity()) != null) {
			if (next.getComponent() != null && InviteLinksActivity.class
					.getName().equals(next.getComponent().getClassName())) {
				opened = true;
			}
		}
		assertTrue(opened);
	}
}
