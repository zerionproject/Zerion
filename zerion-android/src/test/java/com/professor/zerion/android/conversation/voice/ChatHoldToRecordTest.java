package com.professor.zerion.android.conversation.voice;

import android.Manifest;
import android.app.Application;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.conversation.voice.HoldToRecordGesture.State;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.view.TextInputView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAudioRecord;
import org.robolectric.shadows.ShadowToast;
import org.zerionproject.core.api.sync.GroupId;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import androidx.appcompat.app.AppCompatActivity;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ChatHoldToRecordTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final float X = 40f;
	private static final float Y = 40f;
	private static final long T0 = 10_000L;
	private static final long LONG_HOLD = 3L * HoldToRecordGesture.MIN_HOLD_MS;

	private static final class Queue implements Executor {

		final List<Runnable> tasks = new ArrayList<>();

		@Override
		public void execute(Runnable task) {
			tasks.add(task);
		}

		void runAll() {
			List<Runnable> now = new ArrayList<>(tasks);
			tasks.clear();
			for (Runnable task : now) task.run();
		}
	}

	private static final class Host
			implements VoiceRecordingController.VoiceRecordingHost {

		int completed;
		int cancelled;
		int cancelledInModel;
		int prepared;
		int sealed;
		int chunks;
		final VoiceRecorderEarlyStopTest.Keys keys =
				new VoiceRecorderEarlyStopTest.Keys();
		final List<Exception> errors = new ArrayList<>();

		@Override
		public void onRecordingComplete() {
			completed++;
		}

		@Override
		public void onRecordingCancelled() {
			cancelled++;
		}

		@Override
		public void onRecordingError(Exception e) {
			errors.add(e);
		}

		@Override
		public GroupId getGroupIdForRecording() {
			prepared++;
			return new GroupId(getRandomId());
		}

		@Override
		public VoiceMemoKeys getVoiceMemoKeys() {
			return keys;
		}

		@Override
		public void onEncryptionInit(byte[] iv, byte[] sessionKey,
				long timestamp) {
		}

		@Override
		public void onEncryptedChunk(byte[] encrypted, int len,
				byte[] tagPart) {
			chunks++;
		}

		@Override
		public void onEncryptionFinal(byte[] globalMAC, int totalDurationMs,
				int chunkCount) {
			sealed++;
		}

		@Override
		public void cancelVoiceRecordingInViewModel() {
			cancelledInModel++;
		}

		@Override
		public void runOnUiThread(Runnable action) {
			action.run();
		}

		@Override
		public void onAttachmentRecordingComplete(File audioFile,
				int durationMs, String mimeType) {
		}

		@Override
		public void storeVoiceAttachment(android.net.Uri audioUri) {
		}
	}

	private AppCompatActivity activity;
	private TextInputView input;
	private View overlay;
	private View hints;
	private View mic;
	private View inputBox;
	private View strip;
	private final Queue queue = new Queue();
	private final Host host = new Host();
	private VoiceRecordingController controller;
	private HoldToRecordButton button;
	private boolean allowed = true;
	private float cancelPx;
	private float lockPx;

	@Before
	public void setUp() {
		Application app = ApplicationProvider.getApplicationContext();
		shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
		activity = Robolectric.buildActivity(AppCompatActivity.class)
				.setup().get();
		activity.setTheme(R.style.ZerionTheme_NoActionBar);
		FrameLayout root = new FrameLayout(activity);
		LayoutInflater inflater = LayoutInflater.from(activity);
		input = new TextInputView(activity);
		overlay = inflater.inflate(R.layout.voice_recording_overlay, root,
				false);
		hints = inflater.inflate(R.layout.view_voice_hold_hints, root, false);
		root.addView(hints);
		root.addView(input);
		root.addView(overlay);
		activity.setContentView(root);
		mic = input.findViewById(R.id.voiceButton);
		inputBox = input.findViewById(R.id.inputBox);
		strip = input.findViewById(R.id.voiceHoldStrip);
		float density = activity.getResources().getDisplayMetrics().density;
		cancelPx = HoldToRecordGesture.CANCEL_DISTANCE_DP * density;
		lockPx = HoldToRecordGesture.LOCK_DISTANCE_DP * density;
		controller = new VoiceRecordingController(host, queue);
		controller.initRecorder(activity);
		controller.bindViews(overlay,
				overlay.findViewById(R.id.recording_time),
				overlay.findViewById(R.id.recording_pulse),
				overlay.findViewById(R.id.cancel_recording_button),
				overlay.findViewById(R.id.send_voice_button),
				input);
		button = controller.bindHoldButton(mic, inputBox, strip, hints,
				() -> allowed);
		ShadowToast.reset();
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

	@After
	public void tearDown() {
		ShadowAudioRecord.clearSource();
	}

	private void settle() {
		queue.runAll();
		shadowOf(Looper.getMainLooper()).idle();
	}

	private void letTheMicrophoneRun() throws Exception {
		queue.runAll();
		Thread.sleep(VoiceRecorderEarlyStopTest.LONG_ENOUGH_MS);
	}

	private void awaitOutcomes(int outcomes) throws Exception {
		long deadline = System.currentTimeMillis() + 10_000L;
		while (host.sealed + host.errors.size() < outcomes
				&& System.currentTimeMillis() < deadline) {
			shadowOf(Looper.getMainLooper()).idle();
			Thread.sleep(10L);
		}
		shadowOf(Looper.getMainLooper()).idle();
	}

	private void assertComposerBack() {
		assertEquals(View.VISIBLE, input.getVisibility());
		assertEquals(View.GONE, overlay.getVisibility());
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(1f, inputBox.getAlpha(), 0f);
		assertEquals(View.GONE, hints.getVisibility());
		assertEquals(State.IDLE, button.state());
	}

	@Test
	public void holdingRecordsInsideTheComposerWithoutTheLockedBar() {
		press();

		assertTrue(controller.isRecording());
		assertEquals(1, host.prepared);
		assertEquals(1, queue.tasks.size());
		assertEquals(View.VISIBLE, input.getVisibility());
		assertEquals(View.GONE, overlay.getVisibility());
		assertEquals(View.VISIBLE, strip.getVisibility());
		assertEquals(0f, inputBox.getAlpha(), 0f);
		assertEquals(State.HOLDING, button.state());
		TextView advice = hints.findViewById(R.id.voiceHoldAdvice);
		assertEquals(View.VISIBLE, advice.getVisibility());
		assertEquals(activity.getString(
						R.string.voice_hold_keep_under_seconds, 30),
				advice.getText().toString());
		assertEquals(30, controller.getMaxDurationSeconds());
	}

	@Test
	public void aShortTapDiscardsAndNeverOpensTheMicrophone() {
		press();
		releaseAfter(120L);

		assertFalse(controller.isRecording());
		assertEquals(1, host.cancelledInModel);
		assertEquals(1, host.cancelled);
		assertComposerBack();
		assertEquals(activity.getString(R.string.hold_to_record),
				ShadowToast.getTextOfLatestToast());

		settle();

		assertFalse(controller.isRecording());
		assertEquals(0, host.completed);
		assertTrue(host.errors.isEmpty());
		assertComposerBack();
	}

	@Test
	public void aPressWhileTheLastRecordingIsStillClosingIsIgnored() {
		press();
		releaseAfter(120L);

		press();

		assertFalse(controller.isRecording());
		assertEquals(1, host.prepared);
		assertEquals(1, queue.tasks.size());
		assertComposerBack();

		releaseAfter(LONG_HOLD);
		settle();
		press();

		assertTrue(controller.isRecording());
		assertEquals(2, host.prepared);
		assertEquals(State.HOLDING, button.state());
	}

	@Test
	public void slidingToCancelDiscardsTheRecording() {
		press();

		touch(MotionEvent.ACTION_MOVE, X - cancelPx - 1f, Y, T0 + 100L);

		assertFalse(controller.isRecording());
		assertEquals(1, host.cancelledInModel);
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(View.GONE, overlay.getVisibility());

		releaseAfter(LONG_HOLD);
		settle();

		assertEquals(0, host.completed);
		assertTrue(host.errors.isEmpty());
		assertComposerBack();
		assertNull(ShadowToast.getLatestToast());
	}

	@Test
	public void slidingUpShowsTheBarWithItsSendAndCancelButtons() {
		press();

		touch(MotionEvent.ACTION_MOVE, X, Y - lockPx - 1f, T0 + 100L);

		assertTrue(controller.isRecording());
		assertEquals(State.LOCKED, button.state());
		assertEquals(View.VISIBLE, overlay.getVisibility());
		assertEquals(View.GONE, input.getVisibility());
		assertEquals(View.GONE, strip.getVisibility());

		releaseAfter(LONG_HOLD);

		assertTrue(controller.isRecording());
		assertEquals(View.VISIBLE, overlay.getVisibility());

		overlay.findViewById(R.id.cancel_recording_button).performClick();

		assertFalse(controller.isRecording());
		assertEquals(1, host.cancelled);
		assertComposerBack();
	}

	@Test
	public void oneActivationStartsTheLockedRecordingAsTheTapDid() {
		assertTrue(mic.performClick());

		assertTrue(controller.isRecording());
		assertEquals(State.LOCKED, button.state());
		assertEquals(View.VISIBLE, overlay.getVisibility());
		assertEquals(View.GONE, input.getVisibility());
		assertEquals(View.GONE, strip.getVisibility());
		assertEquals(View.VISIBLE,
				hints.findViewById(R.id.voiceHoldAdvice).getVisibility());

		overlay.findViewById(R.id.cancel_recording_button).performClick();

		assertComposerBack();
	}

	@Test
	public void leavingTheScreenWhileHoldingCancelsAndTheReleaseSendsNothing() {
		press();

		controller.onStop(activity);

		assertFalse(controller.isRecording());
		assertEquals(1, host.cancelledInModel);
		assertComposerBack();

		releaseAfter(LONG_HOLD);
		settle();

		assertEquals(0, host.completed);
		assertTrue(host.errors.isEmpty());
		assertFalse(controller.isRecording());
	}

	@Test
	public void leavingTheScreenWhileLockedCancelsAsBefore() {
		mic.performClick();

		controller.onStop(activity);

		assertFalse(controller.isRecording());
		assertComposerBack();
	}

	@Test
	public void aHoldReleasedBeforeTheMicrophoneOpenedShowsTheHoldHintNotAFailure() {
		press();
		releaseAfter(LONG_HOLD);

		assertEquals(State.IDLE, button.state());
		assertEquals(View.GONE, strip.getVisibility());
		assertNull(ShadowToast.getLatestToast());

		settle();

		assertFalse(controller.isRecording());
		assertEquals(0, host.completed);
		assertEquals(0, host.sealed);
		assertTrue(host.errors.isEmpty());
		assertEquals(activity.getString(R.string.hold_to_record),
				ShadowToast.getTextOfLatestToast());
		assertComposerBack();

		press();

		assertTrue(controller.isRecording());
		assertEquals(State.HOLDING, button.state());
	}

	@Test
	public void aLockedRecordingSentBeforeTheMicrophoneOpenedStillReportsAFailure() {
		mic.performClick();
		overlay.findViewById(R.id.send_voice_button).performClick();
		settle();

		assertFalse(controller.isRecording());
		assertEquals(0, host.sealed);
		assertEquals(1, host.errors.size());
		assertTrue(host.errors.get(0)
				instanceof VoiceMessageRecorder.TooShort);
		assertNull(ShadowToast.getLatestToast());
		assertComposerBack();
	}

	@Test
	public void aHoldLockedThenSentBeforeTheMicrophoneOpenedReportsAFailureToo() {
		press();
		touch(MotionEvent.ACTION_MOVE, X, Y - lockPx - 1f, T0 + 100L);
		releaseAfter(LONG_HOLD);
		overlay.findViewById(R.id.send_voice_button).performClick();
		settle();

		assertEquals(1, host.errors.size());
		assertNull(ShadowToast.getLatestToast());
		assertComposerBack();
	}

	@Test
	public void aHoldWithAWorkingMicrophoneHandsOverOneMessageOnRelease()
			throws Exception {
		ShadowAudioRecord.setSource(
				new VoiceRecorderEarlyStopTest.Microphone(20));
		press();
		letTheMicrophoneRun();

		releaseAfter(LONG_HOLD);

		assertEquals(View.GONE, strip.getVisibility());

		awaitOutcomes(1);

		assertEquals(1, host.sealed);
		assertTrue(host.chunks > 0);
		assertEquals(1, host.completed);
		assertTrue(host.errors.isEmpty());
		assertEquals(0, host.cancelledInModel);
		assertNull(ShadowToast.getLatestToast());
		assertFalse(controller.isRecording());
		assertComposerBack();
	}

	@Test
	public void aHoldLockedWithAWorkingMicrophoneSendsFromTheBar()
			throws Exception {
		ShadowAudioRecord.setSource(
				new VoiceRecorderEarlyStopTest.Microphone(20));
		press();
		touch(MotionEvent.ACTION_MOVE, X, Y - lockPx - 1f, T0 + 100L);
		releaseAfter(LONG_HOLD);
		letTheMicrophoneRun();

		assertTrue(controller.isRecording());
		assertEquals(0, host.sealed);

		overlay.findViewById(R.id.send_voice_button).performClick();
		awaitOutcomes(1);

		assertEquals(1, host.sealed);
		assertTrue(host.chunks > 0);
		assertTrue(host.errors.isEmpty());
		assertComposerBack();
	}

	@Test
	public void aContactThatCannotTakeVoiceMessagesFailsTheSameFromAHoldAndFromTheBar()
			throws Exception {
		ShadowAudioRecord.setSource(
				new VoiceRecorderEarlyStopTest.Microphone(200));
		host.keys.refuses = true;

		press();
		letTheMicrophoneRun();
		releaseAfter(LONG_HOLD);
		awaitOutcomes(1);

		assertEquals(0, host.sealed);
		assertEquals(1, host.errors.size());
		assertComposerBack();

		mic.performClick();
		letTheMicrophoneRun();
		overlay.findViewById(R.id.send_voice_button).performClick();
		awaitOutcomes(2);

		assertEquals(0, host.sealed);
		assertEquals(2, host.errors.size());
		assertEquals(host.errors.get(0).getClass(),
				host.errors.get(1).getClass());
		assertFalse(host.errors.get(0)
				instanceof VoiceMessageRecorder.TooShort);
		assertNull(ShadowToast.getLatestToast());
		assertComposerBack();
	}

	@Test
	public void aMicrophoneThatDeliversNothingFailsInsteadOfSendingNothingQuietly()
			throws Exception {
		ShadowAudioRecord.setSource(
				new VoiceRecorderEarlyStopTest.Microphone(0));
		press();
		letTheMicrophoneRun();
		releaseAfter(LONG_HOLD);
		awaitOutcomes(1);

		assertEquals(0, host.sealed);
		assertEquals(0, host.completed);
		assertEquals(1, host.errors.size());
		assertComposerBack();
	}

	@Test
	public void withoutTheGateNothingIsRecorded() {
		allowed = false;

		press();
		releaseAfter(LONG_HOLD);
		mic.performClick();

		assertFalse(controller.isRecording());
		assertEquals(0, host.prepared);
		assertEquals(0, queue.tasks.size());
		assertComposerBack();
	}
}
