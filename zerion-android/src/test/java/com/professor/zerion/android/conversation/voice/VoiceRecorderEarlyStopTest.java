package com.professor.zerion.android.conversation.voice;

import android.Manifest;
import android.app.Application;
import android.os.Looper;

import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAudioRecord;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VoiceRecorderEarlyStopTest {

	static {
		TestAndroidKeyStore.register();
	}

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

	static final long LONG_ENOUGH_MS = 450L;
	private static final long END_WAIT_MS = 10_000L;

	static final class Keys implements VoiceMemoKeys {

		boolean refuses;

		@Override
		public byte[] deriveWrapKey(byte[] salt) {
			byte[] key = new byte[32];
			Arrays.fill(key, (byte) 7);
			return key;
		}

		@Override
		public byte[] localAuthorId() {
			return new byte[VoiceMemoCrypto.AUTHOR_ID_LENGTH];
		}

		@Override
		public byte[] remoteAuthorId() {
			return new byte[VoiceMemoCrypto.AUTHOR_ID_LENGTH];
		}

		@Override
		public long nextOutgoingTimestamp() {
			if (refuses) throw new IllegalStateException("refused");
			return 1L;
		}
	}

	static final class Microphone
			implements ShadowAudioRecord.AudioRecordSource {

		private final AtomicInteger readsWithSound;

		Microphone(int readsWithSound) {
			this.readsWithSound = new AtomicInteger(readsWithSound);
		}

		@Override
		public int readInByteArray(byte[] audioData, int offsetInBytes,
				int sizeInBytes, boolean isBlocking) {
			try {
				Thread.sleep(5L);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			if (readsWithSound.getAndDecrement() <= 0) return 0;
			Arrays.fill(audioData, offsetInBytes, offsetInBytes + sizeInBytes,
					(byte) 3);
			return sizeInBytes;
		}
	}

	private static final class Seen implements EncryptedChunkCallback {

		int started;
		int cancelled;
		int finished;
		int chunks;
		final List<Exception> errors = new ArrayList<>();

		@Override
		public void onRecordingStarted() {
			started++;
		}

		@Override
		public void onEncryptionInit(byte[] iv, byte[] encryptedKey,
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
			finished++;
		}

		boolean ended() {
			return finished + cancelled + errors.size() > 0;
		}

		@Override
		public void onRecordingProgress(int durationMs, int amplitudeDb) {
		}

		@Override
		public void onError(Exception e) {
			errors.add(e);
		}

		@Override
		public void onCancelled() {
			cancelled++;
		}
	}

	private final Queue queue = new Queue();
	private final Seen seen = new Seen();
	private final Keys keys = new Keys();
	private VoiceMessageRecorder recorder;

	@Before
	public void setUp() {
		Application app = ApplicationProvider.getApplicationContext();
		shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
		recorder = new VoiceMessageRecorder(app, queue);
	}

	private boolean start(Seen callback) {
		return recorder.startStreamingRecording(new byte[32],
				mock(VoiceMemoKeys.class), callback);
	}

	@After
	public void tearDown() {
		ShadowAudioRecord.clearSource();
	}

	private void settle() {
		queue.runAll();
		shadowOf(Looper.getMainLooper()).idle();
	}

	private void recordThenStop(int readsWithSound) throws Exception {
		ShadowAudioRecord.setSource(new Microphone(readsWithSound));
		assertTrue(recorder.startStreamingRecording(new byte[32], keys, seen));
		settle();
		assertEquals(1, seen.started);
		assertTrue(recorder.isRecording());
		Thread.sleep(LONG_ENOUGH_MS);
		recorder.stopStreamingRecording();
		long deadline = System.currentTimeMillis() + END_WAIT_MS;
		while (!seen.ended() && System.currentTimeMillis() < deadline) {
			shadowOf(Looper.getMainLooper()).idle();
			Thread.sleep(10L);
		}
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(recorder.isRecording());
	}

	@Test
	public void soundFromTheMicrophoneIsSealedIntoOneMessageOnStop()
			throws Exception {
		recordThenStop(20);

		assertEquals(1, seen.finished);
		assertTrue(seen.chunks > 0);
		assertEquals(0, seen.cancelled);
		assertTrue(seen.errors.isEmpty());
	}

	@Test
	public void aMicrophoneThatDeliversNothingEndsInAnErrorNotAnEmptyMessage()
			throws Exception {
		recordThenStop(0);

		assertEquals(0, seen.finished);
		assertEquals(0, seen.chunks);
		assertEquals(1, seen.errors.size());
		assertFalse(seen.errors.get(0)
				instanceof VoiceMessageRecorder.TooShort);
	}

	@Test
	public void aContactThatCannotTakeVoiceMessagesEndsInAnError()
			throws Exception {
		keys.refuses = true;

		recordThenStop(20);

		assertEquals(0, seen.finished);
		assertEquals(0, seen.chunks);
		assertEquals(1, seen.errors.size());
		assertFalse(seen.errors.get(0)
				instanceof VoiceMessageRecorder.TooShort);
	}

	@Test
	public void aSecondRecordingRightAfterTheFirstIsSealedToo()
			throws Exception {
		recordThenStop(20);
		seen.finished = 0;
		seen.chunks = 0;
		seen.started = 0;

		recordThenStop(20);

		assertEquals(1, seen.finished);
		assertTrue(seen.chunks > 0);
		assertTrue(seen.errors.isEmpty());
	}

	@Test
	public void aCancelBeforeTheMicrophoneOpensKeepsItClosed() {
		assertTrue(start(seen));
		assertEquals(1, queue.tasks.size());

		recorder.cancelStreamingRecording();
		settle();

		assertFalse(recorder.isRecording());
		assertEquals(0, seen.started);
		assertEquals(1, seen.cancelled);
		assertEquals(0, seen.finished);
		assertTrue(seen.errors.isEmpty());
	}

	@Test
	public void aStopBeforeTheMicrophoneOpensEndsAsTooShortAndKeepsItClosed() {
		assertTrue(start(seen));

		recorder.stopStreamingRecording();
		settle();

		assertFalse(recorder.isRecording());
		assertEquals(0, seen.started);
		assertEquals(0, seen.cancelled);
		assertEquals(0, seen.finished);
		assertEquals(1, seen.errors.size());
		assertTrue(seen.errors.get(0)
				instanceof VoiceMessageRecorder.TooShort);
	}

	@Test
	public void aCancelAfterAStopStillCancels() {
		assertTrue(start(seen));

		recorder.stopStreamingRecording();
		recorder.cancelStreamingRecording();
		settle();

		assertFalse(recorder.isRecording());
		assertEquals(1, seen.cancelled);
		assertTrue(seen.errors.isEmpty());
	}

	@Test
	public void aSecondStartWhileTheFirstIsStillPendingIsRefused() {
		assertTrue(start(seen));
		Seen second = new Seen();

		assertFalse(start(second));

		assertEquals(1, second.errors.size());
		assertEquals(1, queue.tasks.size());

		recorder.cancelStreamingRecording();
		settle();

		assertEquals(1, seen.cancelled);
		assertEquals(0, second.cancelled);
		assertFalse(recorder.isRecording());
	}

	@Test
	public void aStartAfterAnEarlyCancelIsAcceptedAgain() {
		assertTrue(start(seen));
		recorder.cancelStreamingRecording();
		settle();
		Seen next = new Seen();

		assertTrue(start(next));
		recorder.cancelStreamingRecording();
		settle();

		assertEquals(1, next.cancelled);
		assertEquals(0, next.started);
		assertFalse(recorder.isRecording());
	}

	@Test
	public void withoutPermissionNothingIsQueued() {
		Application app = ApplicationProvider.getApplicationContext();
		shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO);

		assertFalse(start(seen));

		assertEquals(0, queue.tasks.size());
		assertEquals(1, seen.errors.size());
		assertFalse(recorder.isRecording());
	}
}
