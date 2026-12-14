package com.professor.zerion.android.account;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import com.professor.zerion.android.ExitPath;
import com.professor.zerion.android.ZerionService;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager.LifecycleState;

import androidx.core.content.ContextCompat;

@NotNullByDefault
public final class ExitRequestReceiver extends BroadcastReceiver {

	public static void register(Context appContext) {
		try {
			ContextCompat.registerReceiver(appContext,
					new ExitRequestReceiver(),
					new IntentFilter(SignOutTile.ACTION_EXIT_REQUEST),
					ContextCompat.RECEIVER_NOT_EXPORTED);
		} catch (RuntimeException ignored) {
		}
	}

	@Override
	public void onReceive(Context context, Intent intent) {
		if (!SignOutTile.ACTION_EXIT_REQUEST.equals(intent.getAction())) {
			return;
		}
		Context app = context.getApplicationContext();
		LifecycleManager lifecycle = ExitPath.lifecycleOf(app);
		if (lifecycle != null
				&& lifecycle.getLifecycleState() == LifecycleState.RUNNING
				&& askServiceToExit(app)) {
			return;
		}
		ExitPath.clearMemory(app);
		ExitPath.stopAndExit(app, lifecycle);
	}

	private static boolean askServiceToExit(Context app) {
		Intent exit = new Intent(app, ZerionService.class);
		exit.setAction(ZerionService.ACTION_EXIT);
		try {
			app.startService(exit);
			return true;
		} catch (RuntimeException refused) {
			return false;
		}
	}
}
