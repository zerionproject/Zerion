package com.professor.zerion.android.conversation;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
final class VoiceWaveform {

	static final int BARS = 36;
	static final int MAX_PCM_BYTES = 10 * 1024 * 1024;
	private static final float FLOOR = 0.08f;

	private VoiceWaveform() {
	}

	@Nullable
	static float[] bars(@Nullable byte[] pcm16le, int count) {
		if (pcm16le == null || count <= 0) return null;
		if (pcm16le.length > MAX_PCM_BYTES) return null;
		int samples = pcm16le.length / 2;
		if (samples < count) return null;
		float[] peaks = new float[count];
		float loudest = 0f;
		for (int bar = 0; bar < count; bar++) {
			int from = (int) ((long) samples * bar / count);
			int to = (int) ((long) samples * (bar + 1) / count);
			long sum = 0;
			for (int i = from; i < to; i++) {
				int sample = (short) ((pcm16le[i * 2] & 0xFF)
						| (pcm16le[i * 2 + 1] << 8));
				sum += (long) sample * sample;
			}
			int n = to - from;
			float level = n <= 0 ? 0f : (float) Math.sqrt(sum / (double) n);
			peaks[bar] = level;
			if (level > loudest) loudest = level;
		}
		if (loudest <= 0f) return null;
		for (int bar = 0; bar < count; bar++) {
			float scaled = peaks[bar] / loudest;
			peaks[bar] = scaled < FLOOR ? FLOOR : scaled;
		}
		return peaks;
	}
}
