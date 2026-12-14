package com.professor.zerion.android.conversation.voice;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;

@NotNullByDefault
final class WaveformLevels {

	static final int CAPACITY = 160;
	static final int QUIET_PEAK = 8;
	static final float FLOOR = 0.12f;

	private final int[] levels = new int[CAPACITY];
	private int next;
	private int count;

	void add(int level) {
		levels[next] = Math.max(0, Math.min(100, level));
		next = (next + 1) % CAPACITY;
		if (count < CAPACITY) count++;
	}

	void clear() {
		Arrays.fill(levels, 0);
		next = 0;
		count = 0;
	}

	int size() {
		return count;
	}

	float[] heights(int bars) {
		int shown = Math.max(0, Math.min(bars, count));
		float[] out = new float[shown];
		if (shown == 0) return out;
		int oldest = (next - count + CAPACITY) % CAPACITY;
		int first = count - shown;
		int peak = QUIET_PEAK;
		for (int i = 0; i < shown; i++) {
			peak = Math.max(peak, levels[(oldest + first + i) % CAPACITY]);
		}
		for (int i = 0; i < shown; i++) {
			int level = levels[(oldest + first + i) % CAPACITY];
			out[i] = Math.max(FLOOR, level / (float) peak);
		}
		return out;
	}
}
