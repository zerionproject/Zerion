package com.professor.zerion.android;

import android.app.Application;
import android.content.Context;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class ProcessRole {

	public static final String TILE_PROCESS_SUFFIX = ":tile";

	private ProcessRole() {
	}

	public static boolean isMain(Context context) {
		return context.getPackageName().equals(Application.getProcessName());
	}

	public static boolean isTile(Context context) {
		return (context.getPackageName() + TILE_PROCESS_SUFFIX)
				.equals(Application.getProcessName());
	}

	public static boolean skipsAppSetup(Context context) {
		return android.os.Process.isIsolated() || isTile(context);
	}
}
