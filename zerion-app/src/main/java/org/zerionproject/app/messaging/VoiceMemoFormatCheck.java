package org.zerionproject.app.messaging;

import org.zerionproject.core.api.FormatException;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
class VoiceMemoFormatCheck {

	static final byte CURRENT_FORMAT_VERSION = 2;

	private static final Pattern VOICE =
			Pattern.compile("\\[VOICE:(\\d+):([A-Za-z0-9+/=]+)\\]");
	private static final Pattern PART = Pattern.compile(
			"\\[VMP:1:([0-9a-f]{16}):(\\d+):(\\d+):(\\d+):([A-Za-z0-9+/=]*)\\]");

	static final class Part {

		final String memoId;
		final int seq;

		Part(String memoId, int seq) {
			this.memoId = memoId;
			this.seq = seq;
		}
	}

	private VoiceMemoFormatCheck() {
	}

	@Nullable
	static Part part(@Nullable String text) {
		if (text == null || !text.startsWith("[VMP:1:")) return null;
		Matcher m = PART.matcher(text);
		if (!m.matches()) return null;
		try {
			return new Part(m.group(1), Integer.parseInt(m.group(2)));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	static void requireCurrentFormat(@Nullable String text)
			throws FormatException {
		if (text == null) return;
		String base64;
		if (text.startsWith("[VOICE:")) {
			Matcher m = VOICE.matcher(text);
			if (!m.matches()) throw new FormatException();
			base64 = m.group(2);
		} else if (text.startsWith("[VMP:1:")) {
			Matcher m = PART.matcher(text);
			if (!m.matches()) throw new FormatException();
			if (!"0".equals(m.group(2))) return;
			base64 = m.group(5);
		} else {
			return;
		}
		if (formatVersion(base64) != CURRENT_FORMAT_VERSION) {
			throw new FormatException();
		}
	}

	private static int formatVersion(String base64) throws FormatException {
		if (base64.length() < 4) throw new FormatException();
		try {
			byte[] head = Base64.getDecoder().decode(base64.substring(0, 4));
			if (head.length < 1) throw new FormatException();
			return head[0];
		} catch (IllegalArgumentException e) {
			throw new FormatException();
		}
	}
}
