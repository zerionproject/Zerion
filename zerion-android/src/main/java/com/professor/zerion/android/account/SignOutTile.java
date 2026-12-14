package com.professor.zerion.android.account;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.professor.zerion.android.ZerionService;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.List;

@NotNullByDefault
public final class SignOutTile {

	public static final String ACTION_EXIT_REQUEST =
			"com.professor.zerion.android.EXIT_REQUEST";

	private SignOutTile() {
	}

	public static ComponentName component(Context context) {
		return new ComponentName(context.getApplicationContext(),
				SignOutTileService.class);
	}

	public static void refresh(Context context) {
		try {
			TileService.requestListeningState(context, component(context));
		} catch (RuntimeException ignored) {
		}
	}

	static int state(boolean signedIn) {
		return signedIn ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE;
	}

	static boolean signedIn(Context context) {
		ActivityManager am = context.getSystemService(ActivityManager.class);
		if (am == null) return false;
		return mainProcessRuns(am, context.getPackageName());
	}

	static void requestExit(Context context) {
		Intent exit = new Intent(context.getApplicationContext(),
				ZerionService.class);
		exit.setAction(ZerionService.ACTION_EXIT);
		try {
			context.startService(exit);
			return;
		} catch (RuntimeException refused) {
		}
		Intent request = new Intent(ACTION_EXIT_REQUEST);
		request.setPackage(context.getPackageName());
		try {
			context.sendBroadcast(request);
		} catch (RuntimeException ignored) {
		}
	}

	private static boolean mainProcessRuns(ActivityManager am, String main) {
		List<RunningAppProcessInfo> processes;
		try {
			processes = am.getRunningAppProcesses();
		} catch (RuntimeException e) {
			return false;
		}
		if (processes == null) return false;
		for (RunningAppProcessInfo p : processes) {
			if (main.equals(p.processName)) return true;
		}
		return false;
	}
}
