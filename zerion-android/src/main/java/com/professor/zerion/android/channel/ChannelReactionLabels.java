package com.professor.zerion.android.channel;

import com.professor.zerion.android.util.SenderText;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
final class ChannelReactionLabels {

	static final int MAX_CODE_POINTS = 16;

	private ChannelReactionLabels() {
	}

	static String shown(@Nullable String reaction) {
		String line = SenderText.line(reaction);
		if (line.codePointCount(0, line.length()) > MAX_CODE_POINTS) return "";
		return line;
	}
}
