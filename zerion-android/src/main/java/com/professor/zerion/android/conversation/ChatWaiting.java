package com.professor.zerion.android.conversation;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class ChatWaiting {

	private ChatWaiting() {
	}

	static boolean shows(boolean connected, boolean offlineMode,
			boolean hasWaitingMessages) {
		return !connected && !offlineMode && hasWaitingMessages;
	}
}
