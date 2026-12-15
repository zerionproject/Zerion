package com.professor.zerion.android.channel;

import com.professor.zerion.android.util.SenderText;
import android.content.Context;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
final class ChannelNames {

	private ChannelNames() {
	}

	static String shown(Context ctx, @Nullable String name) {
		String clean = SenderText.name(name);
		return clean.isEmpty() ? ctx.getString(R.string.channels_button)
				: clean;
	}
}
