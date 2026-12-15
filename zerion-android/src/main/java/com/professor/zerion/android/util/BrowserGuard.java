package com.professor.zerion.android.util;

import android.content.Context;

import com.professor.zerion.android.untrusted.Untrusted;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class BrowserGuard {

	private BrowserGuard() {
	}

	public static void openUrl(Context ctx, String url) {
		Untrusted.openLink(ctx, url);
	}

	public static boolean hasTorBrowser(Context ctx) {
		return com.professor.zerion.android.untrusted.BrowserGuard
				.hasTorBrowser(ctx);
	}

	public static void offerTorBrowser(Context ctx, String message) {
		com.professor.zerion.android.untrusted.BrowserGuard
				.offerTorBrowser(ctx, message);
	}
}
