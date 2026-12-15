package com.professor.zerion.android.util;

public final class TestUtilStatics {

	private TestUtilStatics() {
	}

	public static void reset() {
		com.professor.zerion.android.untrusted.UntrustedTestAccess.reset();
		SecureClipboard.resetForTests();
		com.professor.zerion.android.conversation.MediaViewer.clearAll();
	}
}
