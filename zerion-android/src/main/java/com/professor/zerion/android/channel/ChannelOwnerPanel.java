package com.professor.zerion.android.channel;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class ChannelOwnerPanel {

	private ChannelOwnerPanel() {
	}

	static boolean panelShown(boolean publisher) {
		return publisher;
	}

	static boolean cardShown(boolean publisher, boolean typing) {
		return publisher && !typing;
	}

	static boolean requestsShown(boolean publisher, int waiting) {
		return publisher && waiting > 0;
	}
}
