package com.professor.zerion.android.account;

import android.content.Context;
import android.content.Intent;

import com.professor.zerion.android.ZerionService;
import com.professor.zerion.android.conversation.voice.VoiceCallKeyHolder;
import com.professor.zerion.android.message.PendingSends;
import com.professor.zerion.android.util.SecureClipboard;

import org.briarproject.nullsafety.NotNullByDefault;

import static com.professor.zerion.android.AppModule.getAndroidComponent;

@NotNullByDefault
public final class BackgroundSignOut {

	private BackgroundSignOut() {
	}

	public static void signOut(Context appContext) {
		PendingSends.get().clearSilently();
		SecureClipboard.clearOnSignOut(appContext);
		VoiceCallKeyHolder.clear();
		Intent exit = new Intent(appContext, ZerionService.class);
		exit.setAction(ZerionService.ACTION_EXIT);
		try {
			appContext.startService(exit);
		} catch (RuntimeException e) {
			stopDirectly(appContext);
		}
	}

	private static void stopDirectly(Context appContext) {
		Thread t = new Thread(() -> {
			try {
				getAndroidComponent(appContext).lifecycleManager()
						.stopServices();
				getAndroidComponent(appContext).lifecycleManager()
						.waitForShutdown();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (RuntimeException ignored) {
			}
			System.exit(0);
		}, "BackgroundSignOut");
		t.setDaemon(true);
		t.start();
	}
}
