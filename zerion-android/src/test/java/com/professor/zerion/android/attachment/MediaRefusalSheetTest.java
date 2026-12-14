package com.professor.zerion.android.attachment;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import androidx.appcompat.app.AppCompatActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class MediaRefusalSheetTest {

	private static AppCompatActivity host() {
		AppCompatActivity a = Robolectric.buildActivity(
				AppCompatActivity.class).setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static String text(Dialog d, int id) {
		return ((TextView) d.findViewById(id)).getText().toString();
	}

	@Test
	public void theSheetKeepsTheReasonAndNamesKindAndSizeOnly() {
		AppCompatActivity a = host();
		MediaRefusedException e =
				MediaRefusedException.cannotClean("no file name in here");
		MediaRefusalDialog.show(a, e, "application/pdf", 1_258_291L);
		idle();

		Dialog d = ShadowDialog.getLatestDialog();
		assertTrue(d instanceof BottomSheetDialog);
		assertTrue(d.isShowing());
		assertEquals(a.getString(R.string.media_refused_title),
				text(d, R.id.chRefusalTitle));
		assertEquals(a.getString(e.getUserMessage()),
				text(d, R.id.chRefusalReason));
		assertEquals(View.VISIBLE,
				d.findViewById(R.id.chRefusalCard).getVisibility());
		assertEquals(AttachmentKinds.describe(a, "application/pdf",
				1_258_291L), text(d, R.id.chRefusalKind));
		assertTrue(text(d, R.id.chRefusalKind).startsWith("PDF document, "));
		assertEquals(a.getString(R.string.channels_queued_not_sent),
				text(d, R.id.chRefusalState));
		assertEquals(View.VISIBLE,
				d.findViewById(R.id.chRefusalAdvice).getVisibility());

		d.findViewById(R.id.chRefusalOk).performClick();
		idle();
		assertFalse(d.isShowing());
	}

	@Test
	public void everyRefusalKeepsItsOwnText() {
		AppCompatActivity a = host();
		MediaRefusedException[] refusals = {
				MediaRefusedException.cannotClean("x"),
				MediaRefusedException.tooLarge("x")};
		for (MediaRefusedException e : refusals) {
			MediaRefusalDialog.show(a, e);
			idle();
			Dialog d = ShadowDialog.getLatestDialog();
			assertEquals(a.getString(e.getUserMessage()),
					text(d, R.id.chRefusalReason));
			assertEquals("no kind is known here", View.GONE,
					d.findViewById(R.id.chRefusalCard).getVisibility());
			d.dismiss();
		}
		assertFalse(a.getString(refusals[0].getUserMessage()).equals(
				a.getString(refusals[1].getUserMessage())));
	}

	@Test
	public void aReasonThatIsNotAboutCleaningGetsNoCleaningAdvice() {
		AppCompatActivity a = host();
		BottomSheetDialog d = MediaRefusalDialog.showReason(a,
				"This file is too large.", false, "video/mp4", 0L);
		idle();
		assertNotNull(d);
		assertEquals("This file is too large.",
				text(d, R.id.chRefusalReason));
		assertEquals(View.GONE,
				d.findViewById(R.id.chRefusalAdvice).getVisibility());
		assertEquals("Video", text(d, R.id.chRefusalKind));
	}

	@Test
	public void nothingIsShownOnAScreenThatIsClosing() {
		ActivityController<AppCompatActivity> c =
				Robolectric.buildActivity(AppCompatActivity.class).setup();
		AppCompatActivity a = c.get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		a.finish();
		assertNull(MediaRefusalDialog.showReason(a, "reason", true, null,
				0L));
	}
}
