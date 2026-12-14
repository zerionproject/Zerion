package com.professor.zerion.android.conversation.voice;

import android.app.Application;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.profile.TestProfileSession;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.settings.SecurityFragment;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Field;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VoiceCallChromeTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final int CONTACT = 7;
	private static final String CALL_ID = "zt-chrome-call";

	private final Application app = ApplicationProvider.getApplicationContext();
	private ServiceController<VoiceCallService> service;
	private ActivityController<VoiceCallActivity> screen;
	private SharedPreferences signedIn;

	@After
	public void tearDown() {
		VoiceCallKeyHolder.clear();
		if (signedIn != null) {
			signedIn.edit()
					.remove(SecurityFragment.PREF_VIDEO_CALLS_ENABLED)
					.remove(SecurityFragment.PREF_VOICE_CALLS_ENABLED)
					.commit();
		}
		if (screen != null) {
			try {
				screen.destroy();
			} catch (RuntimeException ignored) {
			}
		}
		if (service != null) {
			try {
				service.destroy();
			} catch (RuntimeException ignored) {
			}
		}
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private SharedPreferences prefs() {
		if (signedIn == null) {
			signedIn = TestProfileSession.signedInPreferences(app);
		}
		return signedIn;
	}

	private Intent call(Class<?> target, boolean incoming) {
		Intent i = new Intent(app, target);
		i.putExtra(VoiceCallActivity.EXTRA_CONTACT_ID, CONTACT);
		i.putExtra(VoiceCallActivity.EXTRA_IS_INCOMING, incoming);
		i.putExtra(VoiceCallActivity.EXTRA_CALL_ID, CALL_ID);
		return i;
	}

	private static void set(VoiceCallService s, String name, Object value)
			throws Exception {
		Field f = VoiceCallService.class.getDeclaredField(name);
		f.setAccessible(true);
		f.set(s, value);
	}

	private void keyguardLocked(boolean locked) {
		shadowOf((KeyguardManager) app.getSystemService(
				Context.KEYGUARD_SERVICE)).setKeyguardLocked(locked);
	}

	private VoiceCallService ringingCall(boolean incoming) throws Exception {
		service = Robolectric.buildService(VoiceCallService.class,
				call(VoiceCallService.class, true)).create()
				.startCommand(0, 1);
		idle();
		VoiceCallService s = service.get();
		set(s, "contactName", "Alice");
		if (!incoming) {
			java.lang.reflect.Method cancel = VoiceCallService.class
					.getDeclaredMethod("cancelCallSetupTimeout");
			cancel.setAccessible(true);
			cancel.invoke(s);
			set(s, "isIncoming", false);
		}
		shadowOf(app).setComponentNameAndServiceForBindService(
				new ComponentName(app, VoiceCallService.class),
				s.onBind(null));
		return s;
	}

	private VoiceCallActivity open(boolean incoming) {
		screen = Robolectric.buildActivity(VoiceCallActivity.class,
				call(VoiceCallActivity.class, incoming)).setup();
		idle();
		return screen.get();
	}

	private static String text(VoiceCallActivity a, int id) {
		return ((TextView) a.findViewById(id)).getText().toString();
	}

	private static int visibility(VoiceCallActivity a, int id) {
		return a.findViewById(id).getVisibility();
	}

	private void connect(VoiceCallService s, VoiceCallActivity a)
			throws Exception {
		set(s, "callState", VoiceCallService.CallState.CONNECTED);
		a.onCallConnected();
		idle();
	}

	@Test
	public void anOutgoingCallOffersCancelAndExplainsTheRouteUntilAnswered()
			throws Exception {
		keyguardLocked(false);
		VoiceCallService s = ringingCall(false);
		VoiceCallActivity a = open(false);
		assertEquals(a.getString(R.string.cancel),
				text(a, R.id.end_call_label));
		assertEquals(View.VISIBLE, visibility(a, R.id.call_explanation));
		assertEquals(a.getString(R.string.cl_call_outgoing_explanation),
				text(a, R.id.call_explanation));
		assertEquals("video waits for the connection", View.GONE,
				visibility(a, R.id.video_button_container));
		assertEquals(View.GONE, visibility(a, R.id.call_delay_chip));

		connect(s, a);
		assertEquals(a.getString(R.string.cl_call_end),
				text(a, R.id.end_call_label));
		assertEquals(View.GONE, visibility(a, R.id.call_explanation));
		assertEquals(View.VISIBLE,
				visibility(a, R.id.video_button_container));
	}

	@Test
	public void theDelayChipShowsAndHidesTheConnectionFigures()
			throws Exception {
		keyguardLocked(false);
		VoiceCallService s = ringingCall(false);
		VoiceCallActivity a = open(false);
		connect(s, a);
		assertEquals(View.VISIBLE, visibility(a, R.id.call_delay_chip));
		assertEquals(View.GONE,
				visibility(a, R.id.network_quality_container));

		a.findViewById(R.id.call_delay_chip).performClick();
		assertEquals(View.VISIBLE,
				visibility(a, R.id.network_quality_container));
		assertEquals(View.VISIBLE, visibility(a, R.id.call_delay_chip));

		a.findViewById(R.id.call_delay_chip).performClick();
		assertEquals(View.GONE,
				visibility(a, R.id.network_quality_container));
	}

	@Test
	public void theBackButtonDoesWhatTheBackKeyDoes() throws Exception {
		keyguardLocked(false);
		VoiceCallService s = ringingCall(false);
		VoiceCallActivity a = open(false);
		connect(s, a);
		a.findViewById(R.id.call_back_button).performClick();
		idle();
		assertFalse("back does not leave a live call", a.isFinishing());
		assertEquals("CONNECTED", String.valueOf(s.getCallState()));

		a.onCallFailed(a.getString(
				R.string.voice_call_reason_connection_failed));
		idle();
		assertEquals(View.VISIBLE, visibility(a, R.id.call_failed_layout));
		assertEquals(View.GONE, visibility(a, R.id.call_delay_chip));
		a.findViewById(R.id.call_back_button).performClick();
		assertTrue("back closes the failed call", a.isFinishing());
	}

	@Test
	public void aLockedPhoneSaysUnlockToAnswerAndThatTheNameStaysHidden()
			throws Exception {
		keyguardLocked(true);
		ringingCall(true);
		VoiceCallActivity a = open(true);
		assertEquals(a.getString(R.string.voice_call_locked_hint),
				text(a, R.id.accept_label));
		assertEquals(View.VISIBLE, visibility(a, R.id.call_locked_note));
		assertEquals(a.getString(R.string.voice_call_locked_title),
				text(a, R.id.contact_name));
		assertFalse(text(a, R.id.call_locked_note).contains("Alice"));
	}

	@Test
	public void anUnlockedPhoneOffersAcceptWithoutTheNote() throws Exception {
		keyguardLocked(false);
		ringingCall(true);
		VoiceCallActivity a = open(true);
		assertEquals(a.getString(R.string.accept),
				text(a, R.id.accept_label));
		assertEquals(View.GONE, visibility(a, R.id.call_locked_note));
		assertEquals("Alice", text(a, R.id.contact_name));
	}

	@Test
	public void theVideoButtonAsksBeforeTurningVideoCallsOn()
			throws Exception {
		keyguardLocked(false);
		prefs();
		VoiceCallService s = ringingCall(false);
		VoiceCallActivity a = open(false);
		connect(s, a);
		assertFalse(VideoCallsSetting.isEnabled(prefs()));

		a.findViewById(R.id.video_button).performClick();
		idle();
		android.app.Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull("the beta warning is shown", sheet);
		assertTrue(sheet.isShowing());
		assertEquals(a.getString(R.string.video_calls_beta_warning_message),
				((TextView) sheet.findViewById(R.id.sheetMessage)).getText()
						.toString());
		assertFalse("nothing is switched on by opening the sheet",
				VideoCallsSetting.isEnabled(prefs()));

		sheet.findViewById(R.id.sheetSecondary).performClick();
		idle();
		assertFalse("Voice only leaves video calls off",
				VideoCallsSetting.isEnabled(prefs()));
		assertFalse(s.isVideoRequested());

		a.findViewById(R.id.video_button).performClick();
		idle();
		sheet = ShadowDialog.getLatestDialog();
		sheet.findViewById(R.id.sheetPrimary).performClick();
		idle();
		assertTrue("Enable switches video calls on",
				VideoCallsSetting.isEnabled(prefs()));
	}

	@Test
	public void enablingVideoCallsAlsoKeepsVoiceCallsOn() {
		SharedPreferences p = prefs();
		p.edit().putBoolean(SecurityFragment.PREF_VOICE_CALLS_ENABLED, false)
				.commit();
		assertFalse(VideoCallsSetting.isEnabled(p));
		VideoCallsSetting.enable(p);
		assertTrue(p.getBoolean(SecurityFragment.PREF_VIDEO_CALLS_ENABLED,
				false));
		assertTrue(p.getBoolean(SecurityFragment.PREF_VOICE_CALLS_ENABLED,
				false));
	}

	@Test
	public void theScreenRulesFollowTheCallState() {
		assertTrue(VoiceCallActivity.waitsForAnswer(false, false, false));
		assertFalse(VoiceCallActivity.waitsForAnswer(true, false, false));
		assertFalse(VoiceCallActivity.waitsForAnswer(false, true, false));
		assertFalse(VoiceCallActivity.waitsForAnswer(false, false, true));

		assertTrue(VoiceCallActivity.showsDelayChip(true, false, false,
				false));
		assertFalse(VoiceCallActivity.showsDelayChip(false, false, false,
				false));
		assertFalse(VoiceCallActivity.showsDelayChip(true, true, false,
				false));
		assertFalse(VoiceCallActivity.showsDelayChip(true, false, true,
				false));
		assertFalse(VoiceCallActivity.showsDelayChip(true, false, false,
				true));

		assertFalse(VoiceCallActivity.showsFigures(true, false, false, false,
				false));
		assertTrue(VoiceCallActivity.showsFigures(true, false, false, false,
				true));
		assertTrue("a video call always shows its figures",
				VoiceCallActivity.showsFigures(true, false, true, false,
						false));
		assertFalse(VoiceCallActivity.showsFigures(false, false, true, false,
				true));
		assertFalse(VoiceCallActivity.showsFigures(true, false, true, true,
				true));

		assertTrue(VoiceCallActivity.showsLockedNote(true, true, false));
		assertFalse(VoiceCallActivity.showsLockedNote(false, true, false));
		assertFalse(VoiceCallActivity.showsLockedNote(true, false, false));
		assertFalse("a disguised app gives no hint",
				VoiceCallActivity.showsLockedNote(true, true, true));

		assertEquals(R.string.voice_call_failed_label,
				VoiceCallActivity.callLabel(true, true));
		assertEquals(R.string.cl_call_video_beta,
				VoiceCallActivity.callLabel(false, true));
		assertEquals(R.string.cl_call_pill,
				VoiceCallActivity.callLabel(false, false));
	}
}
