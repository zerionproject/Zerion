package com.professor.zerion.android.account;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.ActivityManager.RunningServiceInfo;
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
		String main = context.getPackageName();
		return mainProcessRuns(am, main) && accountServiceRuns(am, main);
	}

	static void requestExit(Context context) {
		Intent exit = new Intent(context.getApplicationContext(),
				ZerionService.class);
		exit.setAction(ZerionService.ACTION_EXIT);
		try {
			context.startService(exit);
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

	@SuppressWarnings("deprecation")
	private static boolean accountServiceRuns(ActivityManager am,
			String main) {
		List<RunningServiceInfo> services;
		try {
			services = am.getRunningServices(Integer.MAX_VALUE);
		} catch (RuntimeException e) {
			return false;
		}
		if (services == null) return false;
		String name = ZerionService.class.getName();
		for (RunningServiceInfo s : services) {
			if (s.service != null && name.equals(s.service.getClassName())
					&& main.equals(s.process) && s.started) {
				return true;
			}
		}
		return false;
	}
}
