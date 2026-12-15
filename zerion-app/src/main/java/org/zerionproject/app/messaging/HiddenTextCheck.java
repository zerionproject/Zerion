package org.zerionproject.app.messaging;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.FormatException;

import javax.annotation.Nullable;

@NotNullByDefault
class HiddenTextCheck {

	static final String CALL_EVENT_PREFIX = "VOICE_CALL:";
	static final String CALL_SIGNAL_PREFIX = "\0ZSIG\1\0";

	private HiddenTextCheck() {
	}

	static void requireShownText(@Nullable String text)
			throws FormatException {
		if (text == null) return;
		if (text.startsWith(CALL_EVENT_PREFIX)
				|| text.startsWith(CALL_SIGNAL_PREFIX)) {
			throw new FormatException();
		}
	}
}
