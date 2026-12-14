package com.professor.zerion.android.conversation;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.SeekBar;

import com.professor.zerion.R;
import com.professor.zerion.android.attachment.AttachmentItemsForTests;
import com.professor.zerion.android.conversation.voice.VoiceMemoKeys;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.app.api.attachment.AttachmentReader;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;

import java.util.ArrayList;
import java.util.List;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VoiceWaveformTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static byte[] pcm(int samples, int quietUntil, int loud) {
		byte[] out = new byte[samples * 2];
		for (int i = 0; i < samples; i++) {
			int amplitude = i < quietUntil ? loud / 10 : loud;
			int value = i % 2 == 0 ? amplitude : -amplitude;
			out[i * 2] = (byte) (value & 0xFF);
			out[i * 2 + 1] = (byte) ((value >> 8) & 0xFF);
		}
		return out;
	}

	@Test
	public void theBarsFollowHowLoudEachPartOfTheRecordingIs() {
		float[] bars = VoiceWaveform.bars(pcm(8000, 4000, 20000), 10);
		assertNotNull(bars);
		assertEquals(10, bars.length);
		for (int i = 0; i < 5; i++) assertEquals(0.1f, bars[i], 0.01f);
		for (int i = 5; i < 10; i++) assertEquals(1f, bars[i], 0.001f);
	}

	@Test
	public void theBarsNeverComeFromAnythingButTheSamples() {
		assertNull(VoiceWaveform.bars(null, 10));
		assertNull(VoiceWaveform.bars(new byte[0], 10));
		assertNull("too short to fill the bars",
				VoiceWaveform.bars(pcm(5, 0, 1000), 10));
		assertNull("silence has no shape",
				VoiceWaveform.bars(new byte[16000], 10));
		assertNull(VoiceWaveform.bars(pcm(100, 0, 1000), 0));
	}

	@Test
	public void aRecordingOverTheCapGetsNoBars() {
		byte[] huge = new byte[VoiceWaveform.MAX_PCM_BYTES + 2];
		huge[1] = 0x40;
		assertNull(VoiceWaveform.bars(huge, VoiceWaveform.BARS));
	}

	@Test
	public void aVeryQuietPartStillShowsASmallBar() {
		byte[] nearSilent = pcm(8000, 0, 30000);
		for (int i = 0; i < 2000; i++) nearSilent[i] = 0;
		float[] floor = VoiceWaveform.bars(nearSilent, 8);
		assertNotNull(floor);
		assertTrue(floor[0] > 0f);
		assertTrue(floor[0] < 0.2f);
	}

	@Test
	public void theInputIsLeftUntouched() {
		byte[] audio = pcm(4000, 2000, 12000);
		byte[] copy = audio.clone();
		VoiceWaveform.bars(audio, 12);
		assertEquals(java.util.Arrays.toString(copy),
				java.util.Arrays.toString(audio));
	}

	@Test
	public void playedBarsFollowTheProgress() {
		assertEquals(0, VoiceWaveformDrawable.playedBars(0, 36));
		assertEquals(18, VoiceWaveformDrawable.playedBars(5000, 36));
		assertEquals(36, VoiceWaveformDrawable.playedBars(10000, 36));
		assertEquals(35, VoiceWaveformDrawable.playedBars(9999, 36));
	}

	@Test
	public void theDrawablePaintsPlayedAndUnplayedBarsInTheGivenColours() {
		VoiceWaveformDrawable wave = new VoiceWaveformDrawable(
				new float[] {0.5f, 1f, 0.2f, 0.7f},
				ColorStateList.valueOf(0xFF112233),
				ColorStateList.valueOf(0xFF445566), 28);
		assertEquals(28, wave.getIntrinsicHeight());
		assertEquals(4, wave.barCount());
		wave.setLevel(5000);
		assertEquals(2, wave.playedBars());
		assertEquals(0xFF112233, wave.colorOfBar(0));
		assertEquals(0xFF112233, wave.colorOfBar(1));
		assertEquals(0xFF445566, wave.colorOfBar(2));
		assertEquals(0xFF445566, wave.colorOfBar(3));
	}

	private static View voiceRow(int layout) {
		Context ctx = new ContextThemeWrapper(
				RuntimeEnvironment.getApplication(),
				R.style.ZerionTheme_NoActionBar);
		return LayoutInflater.from(ctx).inflate(layout,
				new FrameLayout(ctx), false);
	}

	private static VoiceMessageViewHolder holder(View row) {
		List<Runnable> db = new ArrayList<>();
		return new VoiceMessageViewHolder(row, mock(AttachmentReader.class),
				db::add, mock(VoiceMemoKeys.class));
	}

	@Test
	public void theSeekBarTurnsIntoTheWaveformAndStillSeeks() {
		for (int layout : new int[] {R.layout.voice_message_view,
				R.layout.voice_message_view_out}) {
			View row = voiceRow(layout);
			SeekBar seek = row.findViewById(R.id.voiceProgress);
			Drawable track = seek.getProgressDrawable();
			Drawable thumb = seek.getThumb();
			assertNotNull(thumb);
			VoiceMessageViewHolder h = holder(row);
			assertFalse(h.showsWaveform());

			float[] bars = VoiceWaveform.bars(pcm(8000, 4000, 20000),
					VoiceWaveform.BARS);
			assertNotNull(bars);
			h.showWaveform(bars);

			assertTrue(h.showsWaveform());
			assertNull(seek.getThumb());
			VoiceWaveformDrawable wave =
					(VoiceWaveformDrawable) seek.getProgressDrawable();
			assertEquals(VoiceWaveform.BARS, wave.barCount());
			seek.setProgress(50);
			assertEquals(VoiceWaveform.BARS / 2, wave.playedBars());
			assertEquals(seek.getProgressTintList().getDefaultColor(),
					wave.colorOfBar(0));
			assertEquals(seek.getProgressBackgroundTintList()
					.getDefaultColor(), wave.colorOfBar(wave.barCount() - 1));

			VoiceMessageViewHolder next = holder(row);
			next.bindReceived(AttachmentItemsForTests.available(
					new AttachmentHeader(new GroupId(getRandomId()),
							new MessageId(getRandomId()), "audio/3gpp"), ""));
			shadowOf(Looper.getMainLooper()).idle();
			assertFalse("an old recording keeps the bars of another one",
					next.showsWaveform());
			assertSame(track, seek.getProgressDrawable());
			assertSame(thumb, seek.getThumb());
		}
	}

	@Test
	public void whileAVoiceMessageIsNotReadyTheRowSaysWhatItIs() {
		View row = voiceRow(R.layout.voice_message_view);
		VoiceMessageViewHolder h = holder(row);
		View title = row.findViewById(R.id.chVoiceTitle);
		View spinner = row.findViewById(R.id.chVoiceSpinner);
		View play = row.findViewById(R.id.playPauseButton);
		View seek = row.findViewById(R.id.voiceProgress);

		h.bindReceiving();
		assertEquals(View.VISIBLE, title.getVisibility());
		assertEquals(View.VISIBLE, spinner.getVisibility());
		assertEquals(View.INVISIBLE, play.getVisibility());
		assertEquals(View.GONE, seek.getVisibility());
		assertFalse(play.isEnabled());

		h.bindFailed();
		assertEquals(View.VISIBLE, title.getVisibility());
		assertEquals(View.GONE, spinner.getVisibility());
		assertEquals(View.VISIBLE, play.getVisibility());
		assertFalse(play.isEnabled());

		h.bindReceived(AttachmentItemsForTests.available(
				new AttachmentHeader(new GroupId(getRandomId()),
						new MessageId(getRandomId()), "audio/3gpp"), ""));
		assertEquals(View.GONE, title.getVisibility());
		assertEquals(View.GONE, spinner.getVisibility());
		assertEquals(View.VISIBLE, play.getVisibility());
		assertEquals(View.VISIBLE, seek.getVisibility());
		assertTrue(play.isEnabled());
	}
}
