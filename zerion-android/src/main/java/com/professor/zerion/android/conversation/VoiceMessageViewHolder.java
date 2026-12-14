package com.professor.zerion.android.conversation;

import com.professor.zerion.android.vault.utils.SecureMemory;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.attachment.AttachmentItem;

import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.app.api.attachment.Attachment;
import org.zerionproject.app.api.attachment.AttachmentReader;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Executor;

import androidx.annotation.Nullable;
import androidx.annotation.UiThread;

@UiThread
@NotNullByDefault
public class VoiceMessageViewHolder {
	private static final int STATE_LOADING = 0;
	private static final int STATE_READY = 1;
	private static final int STATE_ERROR = 2;

	private final MaterialButton playPauseButton;
	private final SeekBar progressBar;
	private final TextView durationText;
	@Nullable
	private final View title;
	@Nullable
	private final View spinner;
	@Nullable
	private final Drawable seekTrack;
	@Nullable
	private final Drawable seekThumb;
	private final AttachmentReader attachmentReader;
	private final Executor dbExecutor;
	private final Handler uiHandler;

	@Nullable
	private MediaPlayer mediaPlayer;
	@Nullable
	private volatile InMemoryAudio currentAudio;
	private boolean isPlaying = false;
	private int duration = 0;
	private int loadingState = STATE_LOADING;
	private volatile boolean released = false;
	@Nullable
	private AttachmentItem waitingForTap;
	private boolean startWhenPrepared = false;

	private final com.professor.zerion.android.conversation.voice.VoiceMemoKeys
			voiceMemoKeys;

	public VoiceMessageViewHolder(View view, AttachmentReader attachmentReader,
			@DatabaseExecutor Executor dbExecutor,
			com.professor.zerion.android.conversation.voice.VoiceMemoKeys
					voiceMemoKeys) {
		this.voiceMemoKeys = voiceMemoKeys;
		this.playPauseButton = view.findViewById(R.id.playPauseButton);
		this.progressBar = view.findViewById(R.id.voiceProgress);
		this.durationText = view.findViewById(R.id.voiceDuration);
		this.title = view.findViewById(R.id.chVoiceTitle);
		this.spinner = view.findViewById(R.id.chVoiceSpinner);
		Object keptTrack = progressBar.getTag(R.id.chVoiceSeekTrack);
		if (keptTrack instanceof Drawable) {
			seekTrack = (Drawable) keptTrack;
		} else {
			seekTrack = progressBar.getProgressDrawable();
			progressBar.setTag(R.id.chVoiceSeekTrack, seekTrack);
		}
		Object keptThumb = progressBar.getTag(R.id.chVoiceSeekThumb);
		if (keptThumb instanceof Drawable) {
			seekThumb = (Drawable) keptThumb;
		} else {
			seekThumb = progressBar.getThumb();
			progressBar.setTag(R.id.chVoiceSeekThumb, seekThumb);
		}
		this.attachmentReader = attachmentReader;
		this.dbExecutor = dbExecutor;
		this.uiHandler = new Handler(Looper.getMainLooper());

		setupListeners();
	}

	private void setupListeners() {
		playPauseButton.setOnClickListener(v -> togglePlayPause());

		progressBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override
			public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
				if (fromUser && mediaPlayer != null) {
					int newPosition = (int) ((progress / 100.0) * duration);
					mediaPlayer.seekTo(newPosition);
				}
			}

			@Override
			public void onStartTrackingTouch(SeekBar seekBar) {
			}

			@Override
			public void onStopTrackingTouch(SeekBar seekBar) {
			}
		});
	}

	public void bindReceived(AttachmentItem item) {
		released = false;
		stop();
		isPlaying = false;
		startWhenPrepared = false;
		waitingForTap = item;
		loadingState = STATE_READY;
		showSeekBar();
		showBusy(false, false);
		playPauseButton.setEnabled(true);
		playPauseButton.setIconResource(R.drawable.ic_play_arrow_24dp);
		progressBar.setProgress(0);
		progressBar.setEnabled(false);
		durationText.setText("");
	}

	public void bind(AttachmentItem item) {
		released = false;
		stop();
		isPlaying = false;
		waitingForTap = null;
		startWhenPrepared = false;
		load(item);
	}

	private void load(AttachmentItem item) {
		showLoadingState();

		dbExecutor.execute(() -> {
			try {
				Attachment attachment =
						attachmentReader.getAttachment(item.getHeader());
				InputStream audioStream = attachment.getStream();
				prepareMediaPlayer(audioStream, ".3gp");
			} catch (DbException e) {
				uiHandler.post(() -> showErrorState(durationText.getContext().getString(R.string.voice_msg_failed_to_load)));
			}
		});
	}

	public void bindEncryptedVoice(String messageText,
			org.zerionproject.core.api.sync.GroupId groupId, long timestamp,
			boolean incoming) {
		released = false;
		stop();
		isPlaying = false;
		showLoadingState();

		dbExecutor.execute(() -> {
			com.professor.zerion.android.conversation.voice.VoiceMessageFormat.ParsedVoiceMessage parsed =
				com.professor.zerion.android.conversation.voice.VoiceMessageFormat.parse(messageText);

			if (parsed == null) {
				uiHandler.post(() -> showErrorState(durationText.getContext().getString(R.string.voice_msg_verification_failed)));
				return;
			}

			try {
				com.professor.zerion.android.conversation.voice.VoiceMessagePayloadParser.ParsedPayload payload =
					com.professor.zerion.android.conversation.voice.VoiceMessagePayloadParser.parse(parsed.getPayload());
				byte[] senderId = incoming ? voiceMemoKeys.remoteAuthorId()
						: voiceMemoKeys.localAuthorId();
				byte[] recipientId = incoming ? voiceMemoKeys.localAuthorId()
						: voiceMemoKeys.remoteAuthorId();
				byte[] decryptedMuLaw = com.professor.zerion.android.conversation.voice.StreamingAudioDecryptor.decryptAll(
					payload, groupId.getBytes(), timestamp, senderId,
					recipientId, voiceMemoKeys);

				payload.zeroize();
				byte[] decryptedPcm = com.professor.zerion.android.conversation.voice.AudioCodec.muLawToPcm(decryptedMuLaw);
				java.util.Arrays.fill(decryptedMuLaw, (byte) 0);
				float[] bars = VoiceWaveform.bars(decryptedPcm,
						VoiceWaveform.BARS);
				if (bars != null) {
					uiHandler.post(() -> {
						if (!released) showWaveform(bars);
					});
				}

				byte[] wavData = com.professor.zerion.android.conversation.voice.WavHeaderGenerator.addWavHeader(decryptedPcm);

				java.util.Arrays.fill(decryptedPcm, (byte) 0);

				java.io.ByteArrayInputStream audioStream = new java.io.ByteArrayInputStream(wavData);
				prepareMediaPlayer(audioStream, ".wav");

				java.util.Arrays.fill(wavData, (byte) 0);

			} catch (Exception e) {
				uiHandler.post(() -> showErrorState(durationText.getContext().getString(R.string.voice_msg_verification_failed)));
			}
		});
	}

	public void bindReceiving() {
		released = false;
		stop();
		isPlaying = false;
		loadingState = STATE_LOADING;
		showSeekBar();
		showBusy(true, true);
		playPauseButton.setEnabled(false);
		playPauseButton.setIconResource(R.drawable.ic_play_arrow_24dp);
		progressBar.setProgress(0);
		progressBar.setEnabled(false);
		durationText.setText(R.string.voice_msg_receiving);
	}

	public void bindFailed() {
		released = false;
		stop();
		isPlaying = false;
		showErrorState(durationText.getContext().getString(R.string.voice_msg_verification_failed));
	}

	private void prepareMediaPlayer(InputStream audioStream, String extension) {
		if (released) {
			try {
				audioStream.close();
			} catch (IOException ignored) {
			}
			return;
		}
		try {
			java.io.ByteArrayOutputStream bytes =
					new java.io.ByteArrayOutputStream();
			byte[] buffer = new byte[8192];
			int bytesRead;
			while ((bytesRead = audioStream.read(buffer)) != -1) {
				bytes.write(buffer, 0, bytesRead);
			}
			audioStream.close();
			InMemoryAudio audio = new InMemoryAudio(bytes.toByteArray());
			currentAudio = audio;

			uiHandler.post(() -> {
				if (released) {
					cleanupTempFile();
					return;
				}
				try {
					mediaPlayer = new MediaPlayer();
					mediaPlayer.setDataSource(audio);
					mediaPlayer.setOnPreparedListener(mp -> {
						duration = mp.getDuration();
						updateDurationText(duration);
						showReadyState();
						if (startWhenPrepared) {
							startWhenPrepared = false;
							play();
						}
					});
					mediaPlayer.prepareAsync();

					mediaPlayer.setOnCompletionListener(mp -> {
						isPlaying = false;
						updatePlayPauseButton();
						progressBar.setProgress(0);
						updateDurationText(duration);
						cleanupTempFile();
					});

					mediaPlayer.setOnErrorListener((mp, what, extra) -> {
						showErrorState(durationText.getContext()
								.getString(R.string.voice_msg_failed_to_load));
						cleanupTempFile();
						return true;
					});

				} catch (RuntimeException e) {
					showErrorState(durationText.getContext().getString(R.string.voice_msg_failed_to_load));
					cleanupTempFile();
				}
			});

		} catch (IOException e) {
			uiHandler.post(() -> showErrorState(durationText.getContext().getString(R.string.voice_msg_failed_to_load)));
		}
	}

	private void togglePlayPause() {
		AttachmentItem unopened = waitingForTap;
		if (mediaPlayer == null && unopened != null) {
			waitingForTap = null;
			startWhenPrepared = true;
			load(unopened);
			return;
		}
		if (mediaPlayer == null) {
			return;
		}

		if (isPlaying) {
			pause();
		} else {
			play();
		}
	}

	private void play() {
		if (mediaPlayer == null) return;

		mediaPlayer.start();
		isPlaying = true;
		updatePlayPauseButton();
		startProgressUpdate();
	}

	private void pause() {
		if (mediaPlayer == null) return;

		mediaPlayer.pause();
		isPlaying = false;
		updatePlayPauseButton();
	}

	private void stop() {
		if (mediaPlayer != null) {
			if (mediaPlayer.isPlaying()) {
				mediaPlayer.stop();
			}
			mediaPlayer.release();
			mediaPlayer = null;
		}
		isPlaying = false;
		cleanupTempFile();
	}

	private void cleanupTempFile() {
		InMemoryAudio audio = currentAudio;
		if (audio != null) {
			audio.close();
			currentAudio = null;
		}
	}

	private static final class InMemoryAudio extends android.media.MediaDataSource {

		private final byte[] data;

		InMemoryAudio(byte[] data) {
			this.data = data;
		}

		@Override
		public int readAt(long position, byte[] buffer, int offset, int size) {
			if (position >= data.length) return -1;
			int n = (int) Math.min(size, data.length - position);
			System.arraycopy(data, (int) position, buffer, offset, n);
			return n;
		}

		@Override
		public long getSize() {
			return data.length;
		}

		@Override
		public void close() {
			java.util.Arrays.fill(data, (byte) 0);
		}
	}

	private void updatePlayPauseButton() {
		if (playPauseButton != null) {
			if (isPlaying) {
				playPauseButton.setIconResource(R.drawable.ic_pause_24dp);
			} else {
				playPauseButton.setIconResource(R.drawable.ic_play_arrow_24dp);
			}
		}
	}

	private void startProgressUpdate() {
		uiHandler.post(new Runnable() {
			@Override
			public void run() {
				if (mediaPlayer != null && isPlaying) {
					int currentPosition = mediaPlayer.getCurrentPosition();
					int progress = (int) ((currentPosition / (float) duration) * 100);
					progressBar.setProgress(progress);
					updateDurationText(currentPosition);
					uiHandler.postDelayed(this, 100);
				}
			}
		});
	}

	private void updateDurationText(int milliseconds) {
		int seconds = milliseconds / 1000;
		int minutes = seconds / 60;
		int secs = seconds % 60;
		durationText.setText(String.format(java.util.Locale.US, "%d:%02d", minutes, secs));
	}

	private void showSeekBar() {
		if (!showsWaveform()) return;
		progressBar.setProgressDrawable(seekTrack);
		progressBar.setThumb(seekThumb);
	}

	void showWaveform(float[] bars) {
		ColorStateList played = progressBar.getProgressTintList();
		ColorStateList rest = progressBar.getProgressBackgroundTintList();
		if (played == null || rest == null) return;
		int height = progressBar.getResources().getDimensionPixelSize(
				R.dimen.ch_voice_wave_height);
		VoiceWaveformDrawable wave =
				new VoiceWaveformDrawable(bars, played, rest, height);
		progressBar.setThumb(null);
		progressBar.setProgressDrawable(wave);
		wave.setState(progressBar.getDrawableState());
	}

	boolean showsWaveform() {
		return progressBar.getProgressDrawable()
				instanceof VoiceWaveformDrawable;
	}

	private void showBusy(boolean titled, boolean spinning) {
		if (title != null) title.setVisibility(titled ? View.VISIBLE : View.GONE);
		progressBar.setVisibility(titled && title != null
				? View.GONE : View.VISIBLE);
		if (spinner != null) {
			spinner.setVisibility(spinning ? View.VISIBLE : View.GONE);
			playPauseButton.setVisibility(spinning
					? View.INVISIBLE : View.VISIBLE);
		}
	}

	private void showLoadingState() {
		loadingState = STATE_LOADING;
		showSeekBar();
		showBusy(true, true);
		playPauseButton.setEnabled(false);
		playPauseButton.setIconResource(R.drawable.ic_play_arrow_24dp);
		progressBar.setProgress(0);
		progressBar.setEnabled(false);
		durationText.setText(R.string.voice_msg_decrypting);
	}

	private void showReadyState() {
		loadingState = STATE_READY;
		showBusy(false, false);
		playPauseButton.setEnabled(true);
		progressBar.setEnabled(true);
		updatePlayPauseButton();
	}

	private void showErrorState(String message) {
		loadingState = STATE_ERROR;
		showSeekBar();
		showBusy(true, false);
		playPauseButton.setEnabled(false);
		progressBar.setEnabled(false);
		durationText.setText(message);
	}

	public void onRecycled() {
		released = true;
		waitingForTap = null;
		startWhenPrepared = false;
		uiHandler.removeCallbacksAndMessages(null);
		stop();
	}
}
