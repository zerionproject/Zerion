package com.professor.zerion.android.grouptr;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.conversation.voice.HoldToRecordGesture;
import com.professor.zerion.android.grouptr.voice.GroupTrVoiceRecorder;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.app.api.grouptr.MemberRole;
import org.zerionproject.app.api.messaging.event.GroupPostReceivedEvent;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class GroupHoldToRecordTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final long SETTLE_MS = 15_000;
	private static final int RECORD_REQUEST = 4011;
	private static final float X = 40f;
	private static final float Y = 40f;
	private static final long T0 = 10_000L;
	private static final long LONG_HOLD = 3L * HoldToRecordGesture.MIN_HOLD_MS;

	static final class FakeRecorder extends GroupTrVoiceRecorder {

		final List<String> calls = new ArrayList<>();
		boolean recording;
		boolean startWorks = true;
		long elapsed;
		@Nullable
		Listener stoppedWith;

		FakeRecorder(Context context) {
			super(context);
		}

		@Override
		public boolean start() {
			calls.add("start");
			if (!startWorks || recording) return false;
			recording = true;
			return true;
		}

		@Override
		public void stop(Listener listener) {
			calls.add("stop");
			recording = false;
			stoppedWith = listener;
		}

		@Override
		public void cancel() {
			calls.add("cancel");
			recording = false;
		}

		@Override
		public boolean limitReached() {
			return false;
		}

		@Override
		public boolean isRecording() {
			return recording;
		}

		@Override
		public long elapsedMs() {
			return elapsed;
		}
	}

	public static class RecordingProbe
			extends GroupConversationReloadTest.ProbeConversation {

		static FakeRecorder fake;

		@Override
		GroupTrVoiceRecorder newVoiceRecorder() {
			return fake;
		}
	}

	private final byte[] groupId = getRandomId();
	private final byte[] creatorKey = key((byte) 1);
	private final byte[] memberKey = key((byte) 3);
	private GroupTrManager manager;
	private ActivityController<RecordingProbe> controller;
	private RecordingProbe activity;
	private FakeRecorder fake;
	private View mic;
	private View composerRow;
	private View overlay;
	private View strip;
	private View inputBox;
	private float cancelPx;
	private float lockPx;

	@Before
	public void setUp() throws Exception {
		Application app = ApplicationProvider.getApplicationContext();
		shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
		fake = new FakeRecorder(app);
		RecordingProbe.fake = fake;
		manager = mock(GroupTrManager.class);
		when(manager.getGroup(any())).thenReturn(state(true));
		when(manager.getLocalMemberKey(any())).thenReturn(memberKey);
		when(manager.getRecentPosts(any())).thenReturn(new ArrayList<>());
		when(manager.getMembersOutOfReach(any()))
				.thenReturn(new ArrayList<>());
		when(manager.isWaitingForAdmin(any())).thenReturn(false);
		GroupConversationReloadTest.ProbeConversation.manager = manager;
		GroupConversationReloadTest.ProbeConversation.io =
				new GroupConversationReloadTest.TrackedExecutor();
		Intent i = new Intent(app, RecordingProbe.class);
		i.putExtra(GroupTrConversationActivity.EXTRA_GROUP_ID,
				StringUtils.toHexString(groupId));
		controller = Robolectric.buildActivity(RecordingProbe.class, i)
				.setup();
		activity = controller.get();
		settle();
		mic = activity.findViewById(R.id.voiceButton);
		composerRow = activity.findViewById(R.id.composerRow);
		overlay = activity.findViewById(R.id.recordingOverlay);
		strip = activity.findViewById(R.id.voiceHoldStrip);
		inputBox = activity.findViewById(R.id.inputBox);
		float density = activity.getResources().getDisplayMetrics().density;
		cancelPx = HoldToRecordGesture.CANCEL_DISTANCE_DP * density;
		lockPx = HoldToRecordGesture.LOCK_DISTANCE_DP * density;
		ShadowToast.reset();
	}

	@After
	public void tearDown() throws Exception {
		if (GroupConversationReloadTest.ProbeConversation.io != null) {
			GroupConversationReloadTest.ProbeConversation.io.pool
					.shutdownNow();
			GroupConversationReloadTest.ProbeConversation.io.pool
					.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	private static void settle() throws Exception {
		long deadline = System.currentTimeMillis() + SETTLE_MS;
		while (true) {
			shadowOf(Looper.getMainLooper()).idle();
			if (GroupConversationReloadTest.ProbeConversation.io.pending
					.get() == 0) {
				shadowOf(Looper.getMainLooper()).idle();
				if (GroupConversationReloadTest.ProbeConversation.io.pending
						.get() == 0) {
					return;
				}
			}
			if (System.currentTimeMillis() > deadline) {
				throw new AssertionError("the screen kept loading");
			}
			Thread.sleep(10);
		}
	}

	private GroupTrState state(boolean withMe) {
		List<GroupTrMember> members = new ArrayList<>();
		members.add(new GroupTrMember(creatorKey, "Carol", 0L, 0L,
				MemberRole.CREATOR));
		if (withMe) {
			members.add(new GroupTrMember(memberKey, "Me", 0L, 1L));
		}
		return new GroupTrState(groupId, "Club", new byte[32], creatorKey,
				"Carol", 0L, 1L, false, members);
	}

	private static byte[] key(byte b) {
		byte[] k = new byte[32];
		Arrays.fill(k, b);
		return k;
	}

	private static List<String> calls(String... names) {
		return Arrays.asList(names);
	}

	private boolean touch(int action, float x, float y, long time) {
		MotionEvent event = MotionEvent.obtain(T0, time, action, x, y, 0);
		try {
			return mic.dispatchTouchEvent(event);
		} finally {
			event.recycle();
		}
	}

	private void press() {
		touch(MotionEvent.ACTION_DOWN, X, Y, T0);
	}

	private void releaseAfter(long heldMs) {
		touch(MotionEvent.ACTION_UP, X, Y, T0 + heldMs);
	}

	@Test
	public void theComposerOffersTheMicToAMember() {
		assertEquals(View.VISIBLE, composerRow.getVisibility());
		assertEquals(View.VISIBLE, mic.getVisibility());
		assertEquals(View.GONE, overlay.getVisibility());
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(activity.getString(R.string.record_voice_message),
				mic.getContentDescription().toString());
	}

	@Test
	public void holdingRecordsInsideTheComposerAndReleasingSends() {
		press();

		assertEquals(calls("start"), fake.calls);
		assertEquals(View.VISIBLE, composerRow.getVisibility());
		assertEquals(View.GONE, overlay.getVisibility());
		assertEquals(View.VISIBLE, strip.getVisibility());
		assertEquals(0f, inputBox.getAlpha(), 0f);
		View hints = activity.findViewById(R.id.voiceHoldHints);
		assertEquals(View.VISIBLE, hints.getVisibility());
		assertEquals(View.VISIBLE, hints.findViewById(
				R.id.voiceHoldSlideHint).getVisibility());
		assertEquals(View.GONE, hints.findViewById(
				R.id.voiceHoldAdvice).getVisibility());

		releaseAfter(LONG_HOLD);

		assertEquals(calls("start", "stop"), fake.calls);
		assertNotNull(fake.stoppedWith);
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(1f, inputBox.getAlpha(), 0f);
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void theHeldTimerFollowsTheRecorder() {
		press();
		fake.elapsed = 12_300L;

		shadowOf(Looper.getMainLooper()).idle();

		TextView held = strip.findViewById(R.id.voiceHoldTimer);
		TextView locked = activity.findViewById(R.id.recordingTimer);
		assertEquals("0:12", held.getText().toString());
		assertEquals("0:12", locked.getText().toString());
	}

	@Test
	public void aShortTapDiscardsAndShowsTheHoldHint() {
		press();
		releaseAfter(100L);

		assertEquals(calls("start", "cancel"), fake.calls);
		assertFalse(fake.recording);
		assertEquals(View.VISIBLE, composerRow.getVisibility());
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(activity.getString(R.string.hold_to_record),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void slidingTowardTheStartCancels() {
		press();

		touch(MotionEvent.ACTION_MOVE, X - cancelPx - 1f, Y, T0 + 100L);

		assertEquals(calls("start", "cancel"), fake.calls);
		assertEquals(View.GONE, strip.getVisibility());

		releaseAfter(LONG_HOLD);

		assertEquals(calls("start", "cancel"), fake.calls);
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void slidingUpShowsTheBarWithSendAndCancel() {
		press();

		touch(MotionEvent.ACTION_MOVE, X, Y - lockPx - 1f, T0 + 100L);

		assertEquals(calls("start"), fake.calls);
		assertTrue(fake.recording);
		assertEquals(View.GONE, composerRow.getVisibility());
		assertEquals(View.VISIBLE, overlay.getVisibility());

		releaseAfter(LONG_HOLD);

		assertEquals(calls("start"), fake.calls);

		activity.findViewById(R.id.recordingCancel).performClick();

		assertEquals(calls("start", "cancel"), fake.calls);
		assertEquals(View.VISIBLE, composerRow.getVisibility());
		assertEquals(View.GONE, overlay.getVisibility());
		assertEquals(View.GONE, strip.getVisibility());
	}

	@Test
	public void theLockedBarSendsWithItsSendButton() {
		press();
		touch(MotionEvent.ACTION_MOVE, X, Y - lockPx - 1f, T0 + 100L);
		releaseAfter(LONG_HOLD);

		activity.findViewById(R.id.recordingSend).performClick();

		assertEquals(calls("start", "stop"), fake.calls);
	}

	@Test
	public void oneActivationStartsTheLockedRecordingAsTheTapDid() {
		assertTrue(mic.performClick());

		assertEquals(calls("start"), fake.calls);
		assertEquals(View.GONE, composerRow.getVisibility());
		assertEquals(View.VISIBLE, overlay.getVisibility());
		assertEquals(View.GONE, strip.getVisibility());
	}

	@Test
	public void aRecorderThatCannotStartLeavesTheComposerAlone() {
		fake.startWorks = false;

		press();

		assertEquals(calls("start"), fake.calls);
		assertEquals(View.VISIBLE, composerRow.getVisibility());
		assertEquals(View.GONE, overlay.getVisibility());
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(activity.getString(R.string.grouptr_voice_start_failed),
				ShadowToast.getTextOfLatestToast());

		releaseAfter(LONG_HOLD);

		assertEquals(calls("start"), fake.calls);
	}

	@Test
	public void leavingTheScreenWhileHoldingCancelsAndTheReleaseSendsNothing() {
		press();

		controller.pause().stop();

		assertEquals(calls("start", "cancel"), fake.calls);
		assertFalse(fake.recording);
		assertEquals(View.GONE, strip.getVisibility());

		releaseAfter(LONG_HOLD);

		assertEquals(calls("start", "cancel"), fake.calls);
	}

	@Test
	public void beingRemovedWhileHoldingCancelsTheRecording() throws Exception {
		press();
		when(manager.getGroup(any())).thenReturn(state(false));

		activity.eventOccurred(new GroupPostReceivedEvent(new ContactId(1),
				new MessageId(new byte[32]), groupId, 1L, creatorKey, "Carol",
				"hi".getBytes(StandardCharsets.UTF_8), 1L, 0L));
		settle();

		assertEquals(calls("start", "cancel"), fake.calls);
		assertEquals(View.GONE, composerRow.getVisibility());
		assertEquals(View.GONE, overlay.getVisibility());

		releaseAfter(LONG_HOLD);

		assertEquals(calls("start", "cancel"), fake.calls);
	}

	@Test
	public void aPressWithoutPermissionRecordsNothingEvenOnceGranted() {
		Application app = ApplicationProvider.getApplicationContext();
		shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO);

		press();
		releaseAfter(LONG_HOLD);

		assertTrue(fake.calls.isEmpty());
		assertEquals(View.GONE, strip.getVisibility());

		shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
		activity.onRequestPermissionsResult(RECORD_REQUEST,
				new String[] {Manifest.permission.RECORD_AUDIO},
				new int[] {PackageManager.PERMISSION_GRANTED});

		assertTrue(fake.calls.isEmpty());
		assertEquals(activity.getString(R.string.hold_to_record),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void anActivationWithoutPermissionStartsLockedOnceGranted() {
		Application app = ApplicationProvider.getApplicationContext();
		shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO);

		mic.performClick();

		assertTrue(fake.calls.isEmpty());

		shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
		activity.onRequestPermissionsResult(RECORD_REQUEST,
				new String[] {Manifest.permission.RECORD_AUDIO},
				new int[] {PackageManager.PERMISSION_GRANTED});

		assertEquals(calls("start"), fake.calls);
		assertEquals(View.VISIBLE, overlay.getVisibility());
	}

	@Test
	public void aRefusedPermissionSaysWhyAndRecordsNothing() {
		Application app = ApplicationProvider.getApplicationContext();
		shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO);
		press();
		releaseAfter(LONG_HOLD);

		activity.onRequestPermissionsResult(RECORD_REQUEST,
				new String[] {Manifest.permission.RECORD_AUDIO},
				new int[] {PackageManager.PERMISSION_DENIED});

		assertTrue(fake.calls.isEmpty());
		assertEquals(activity.getString(
						R.string.grouptr_record_permission_required),
				ShadowToast.getTextOfLatestToast());
	}
}
