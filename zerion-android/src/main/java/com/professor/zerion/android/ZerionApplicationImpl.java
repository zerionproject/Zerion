package com.professor.zerion.android;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.os.StrictMode;
import android.os.StrictMode.ThreadPolicy;
import android.os.StrictMode.VmPolicy;

import com.vanniktech.emoji.EmojiManager;
import com.vanniktech.emoji.google.GoogleEmojiProvider;

import org.zerionproject.core.BrambleAndroidEagerSingletons;
import org.zerionproject.core.BrambleAppComponent;
import org.zerionproject.core.BrambleCoreEagerSingletons;
import org.zerionproject.app.BriarCoreEagerSingletons;
import com.professor.zerion.R;
import com.professor.zerion.android.util.UiUtils;

import java.lang.Thread.UncaughtExceptionHandler;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
import static com.professor.zerion.android.TestingConstants.IS_DEBUG_BUILD;

public class ZerionApplicationImpl extends Application
		implements ZerionApplication {

	static {
		java.util.logging.LogManager.getLogManager().reset();
		java.util.logging.Logger.getLogger("")
				.setLevel(java.util.logging.Level.OFF);
	}

	private AndroidComponent applicationComponent;
	@Nullable
	private volatile Thread eagerSingletonsInit;
	private volatile long processStartedAt;

	@Override
	protected void attachBaseContext(Context base) {
		if (!IS_DEBUG_BUILD) {
			com.professor.zerion.android.util.SilentStandardStreams.install();
		}
		if (ProcessRole.skipsAppSetup(base)) {
			super.attachBaseContext(base);
			return;
		}
		Localizer.initialize(EarlyPrefs.language(base));
		super.attachBaseContext(
				Localizer.getInstance().applyLocaleToContext(base));
		setTheme(base);
	}

	@Override
	public void onCreate() {
		super.onCreate();
		if (ProcessRole.skipsAppSetup(this)) return;
		processStartedAt = System.currentTimeMillis();
		installImageDecoder();

		if (IS_DEBUG_BUILD) enableStrictMode();

		clearNotificationsOfAnEarlierProcess();

		applicationComponent = createApplicationComponent();
		UncaughtExceptionHandler exceptionHandler =
				applicationComponent.exceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler(exceptionHandler);

		EmojiManager.install(new GoogleEmojiProvider());

		registerActivityLifecycleCallbacks(new ForegroundTracker());

		if (ProcessRole.isMain(this)) {
			com.professor.zerion.android.account.ExitRequestReceiver
					.register(this);
		}
	}

	protected void installImageDecoder() {
		com.professor.zerion.android.untrusted.ReceivedImageGate.useDecoder(
				new com.professor.zerion.android.untrusted
						.IsolatedImageDecoder(this));
	}

	private final java.util.concurrent.atomic.AtomicInteger startedActivities =
			new java.util.concurrent.atomic.AtomicInteger(0);

	private final class ForegroundTracker
			implements ActivityLifecycleCallbacks {
		@Override
		public void onActivityStarted(@NonNull android.app.Activity a) {
			if (startedActivities.getAndIncrement() == 0) {
				applyWhileOpenMode(true);
				setTorForeground(true);
			}
		}

		@Override
		public void onActivityStopped(@NonNull android.app.Activity a) {
			if (startedActivities.decrementAndGet() == 0) {
				applyWhileOpenMode(false);
				setTorForeground(false);
			}
		}

		@Override
		public void onActivityCreated(@NonNull android.app.Activity a,
				android.os.Bundle b) {
		}

		@Override
		public void onActivityResumed(@NonNull android.app.Activity a) {
			com.professor.zerion.android.util.SecureClipboard.watchFocus(a);
		}

		@Override
		public void onActivityPaused(@NonNull android.app.Activity a) {
		}

		@Override
		public void onActivitySaveInstanceState(@NonNull android.app.Activity a,
				@NonNull android.os.Bundle b) {
		}

		@Override
		public void onActivityDestroyed(@NonNull android.app.Activity a) {
		}
	}

	private void setTorForeground(boolean appInForeground) {
		AndroidComponent component = applicationComponent;
		if (component != null) {
			component.torWakePolicy().setForeground(appInForeground);
		}
	}

	private void applyWhileOpenMode(boolean appInForeground) {
		android.content.SharedPreferences uiPrefs =
				AppModule.getUiPrefsOrNull();
		if (uiPrefs == null) {
			return;
		}
		com.professor.zerion.android.settings.BackgroundConnections.Mode mode =
				com.professor.zerion.android.settings.BackgroundConnections
						.getMode(uiPrefs);
		if (mode != com.professor.zerion.android.settings.BackgroundConnections
				.Mode.WHILE_OPEN) {
			return;
		}
		android.content.Intent i =
				new android.content.Intent(this, ZerionService.class);
		if (!appInForeground) i.setAction(ZerionService.ACTION_PAUSE);
		try {
			startService(i);
		} catch (Exception ignored) {
		}
	}

	private void clearNotificationsOfAnEarlierProcess() {
		if (!getPackageName().equals(Application.getProcessName())) return;
		try {
			androidx.core.app.NotificationManagerCompat.from(this).cancelAll();
		} catch (RuntimeException ignored) {
		}
	}

	@VisibleForTesting
	void sweepFilesOfAnEarlierProcess() {
		if (!getPackageName().equals(Application.getProcessName())) return;
		try {
			com.professor.zerion.android.util.CacheSweeper.sweepLeftovers(this,
					processStartedAt);
		} catch (RuntimeException ignored) {
		}
	}

	@VisibleForTesting
	void armUsbPanicOfThisProcess(AndroidComponent component) {
		if (!getPackageName().equals(Application.getProcessName())) return;
		try {
			com.professor.zerion.android.security.UsbPanic.armIfConfigured(this,
					component);
		} catch (RuntimeException ignored) {
		}
	}

	protected AndroidComponent createApplicationComponent() {
		AndroidComponent androidComponent = DaggerAndroidComponent.builder()
				.appModule(new AppModule(this))
				.build();
		Thread init = new Thread(() -> {
			BrambleCoreEagerSingletons.Helper
					.injectEagerSingletons(androidComponent);
			BrambleAndroidEagerSingletons.Helper
					.injectEagerSingletons(androidComponent);
			BriarCoreEagerSingletons.Helper.injectEagerSingletons(androidComponent);
			AndroidEagerSingletons.Helper.injectEagerSingletons(androidComponent);
			sweepFilesOfAnEarlierProcess();
			armUsbPanicOfThisProcess(androidComponent);
		}, "EagerSingletonsInit");
		eagerSingletonsInit = init;
		init.start();

		return androidComponent;
	}

	@VisibleForTesting
	boolean awaitEagerSingletons(long timeoutMs) throws InterruptedException {
		Thread init = eagerSingletonsInit;
		if (init == null) return true;
		init.join(timeoutMs);
		return !init.isAlive();
	}

	@Override
	public void onConfigurationChanged(@NonNull Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		if (ProcessRole.skipsAppSetup(this)) return;
		Localizer.getInstance().applyLocaleToContext(this);
	}

	private void setTheme(Context ctx) {
		String theme = EarlyPrefs.theme(ctx);
		if (theme == null) {
			theme = getString(R.string.pref_theme_dark_value);
			EarlyPrefs.setTheme(ctx, theme);
		}
		UiUtils.setTheme(ctx, theme);
	}

	private void enableStrictMode() {
		ThreadPolicy.Builder threadPolicy = new ThreadPolicy.Builder();
		threadPolicy.detectAll();
		threadPolicy.penaltyLog();
		StrictMode.setThreadPolicy(threadPolicy.build());
		VmPolicy.Builder vmPolicy = new VmPolicy.Builder();
		vmPolicy.detectAll();
		vmPolicy.penaltyLog();
		StrictMode.setVmPolicy(vmPolicy.build());
	}

	@Override
	public BrambleAppComponent getBrambleAppComponent() {
		return applicationComponent;
	}

	@Override
	public AndroidComponent getApplicationComponent() {
		return applicationComponent;
	}

	@Deprecated
	@Override
	public boolean isRunningInBackground() {
		RunningAppProcessInfo info = new RunningAppProcessInfo();
		ActivityManager.getMyMemoryState(info);
		return (info.importance != IMPORTANCE_FOREGROUND);
	}

	@Override
	public boolean isInstrumentationTest() {
		return false;
	}
}
