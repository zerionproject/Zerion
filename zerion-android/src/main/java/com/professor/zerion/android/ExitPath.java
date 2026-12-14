package com.professor.zerion.android;

import android.content.Context;

import com.professor.zerion.android.account.SignOutTile;
import com.professor.zerion.android.conversation.OpenedVideos;
import com.professor.zerion.android.conversation.voice.VoiceCallKeyHolder;
import com.professor.zerion.android.message.PendingSends;
import com.professor.zerion.android.util.CacheSweeper;
import com.professor.zerion.android.util.SecureClipboard;
import com.professor.zerion.android.vault.utils.SecureMemory;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager.LifecycleState;

import java.io.File;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ExitPath {

	static final long STOP_LIMIT_MS = 5_000L;
	static final long SWEEP_LIMIT_MS = 4_000L;

	private ExitPath() {
	}

	public static void clearMemory(Context appContext) {
		try {
			PendingSends.get().clearSilently();
			SecureClipboard.clearOnSignOut(appContext);
			VoiceCallKeyHolder.clear();
			OpenedVideos.clear();
		} catch (RuntimeException ignored) {
		}
	}

	static void sweep(Context appContext) {
		try {
			CacheSweeper.sweep(appContext);
			SecureMemory.secureDeleteDir(appContext.getCacheDir(), 0L);
			File external = appContext.getExternalCacheDir();
			if (external != null) SecureMemory.secureDeleteDir(external, 0L);
		} catch (RuntimeException ignored) {
		}
	}

	static void sweepWithin(Context appContext, long limitMs) {
		runWithin(() -> sweep(appContext), "ExitSweep", limitMs);
	}

	@Nullable
	public static LifecycleManager lifecycleOf(Context appContext) {
		Context app = appContext.getApplicationContext();
		if (!(app instanceof ZerionApplication)) return null;
		AndroidComponent component =
				((ZerionApplication) app).getApplicationComponent();
		return component == null ? null : component.lifecycleManager();
	}

	public static void stopAndExit(Context appContext,
			@Nullable LifecycleManager lifecycle) {
		Thread t = new Thread(() -> {
			runWithin(() -> stop(lifecycle), "ExitStop", STOP_LIMIT_MS);
			sweepWithin(appContext, SWEEP_LIMIT_MS);
			SignOutTile.refresh(appContext);
			android.os.Process.killProcess(android.os.Process.myPid());
		}, "StopAndExit");
		t.setDaemon(true);
		t.start();
	}

	private static void stop(@Nullable LifecycleManager lifecycle) {
		if (lifecycle == null) return;
		try {
			LifecycleState state = lifecycle.getLifecycleState();
			if (state == LifecycleState.CREATED
					|| state == LifecycleState.STOPPED) {
				return;
			}
			if (!state.isAfter(LifecycleState.STARTING_SERVICES)) {
				lifecycle.waitForStartup();
			}
			lifecycle.stopServices();
			lifecycle.waitForShutdown();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (RuntimeException ignored) {
		}
	}

	private static void runWithin(Runnable work, String name, long limitMs) {
		Thread t = new Thread(work, name);
		t.setDaemon(true);
		t.start();
		try {
			t.join(limitMs);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
