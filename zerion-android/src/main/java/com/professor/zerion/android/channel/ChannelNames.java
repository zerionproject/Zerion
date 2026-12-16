package com.professor.zerion.android.channel;

import com.professor.zerion.android.util.SenderText;
import android.content.Context;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.app.api.channel.ChannelConstants;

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

	static String about(@Nullable String description) {
		if (description == null || description.isEmpty()) return "";
		int max = ChannelConstants.MAX_CHANNEL_DESCRIPTION_CHARS;
		boolean cut = description.length() > max;
		String raw = cut ? description.substring(0,
				SenderText.boundaryAtOrBefore(description, max)) : description;
		String body = SenderText.body(raw);
		StringBuilder out = new StringBuilder(body.length());
		boolean space = false;
		int i = 0;
		while (i < body.length()) {
			int cp = body.codePointAt(i);
			i += Character.charCount(cp);
			if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
				space = out.length() > 0;
				continue;
			}
			if (space) out.append(' ');
			space = false;
			out.appendCodePoint(cp);
		}
		if (cut && out.length() > 0) out.append('\u2026');
		return out.toString();
	}
}
