package com.professor.zerion.android.channel;

import com.professor.zerion.android.util.SenderText;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
final class ChannelReactionLabels {

	static final int MAX_CODE_POINTS = SenderText.MAX_REACTION_CODE_POINTS;

	private ChannelReactionLabels() {
	}

	static String shown(@Nullable String reaction) {
		return SenderText.reaction(reaction);
	}
}
