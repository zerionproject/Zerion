package com.professor.zerion.android.untrusted;

import android.app.Activity;
import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.MimeTypeMap;

import com.professor.zerion.R;
import com.professor.zerion.android.attachment.MediaRefusedException;
import com.professor.zerion.android.attachment.SharedMediaSanitizer;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.vault.utils.SecureMemory;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import javax.annotation.Nullable;

import androidx.annotation.VisibleForTesting;
import androidx.core.content.FileProvider;

@NotNullByDefault
public final class ExternalHandoff {

	public static final String DIR = "external_view";

	private static final Object LOCK = new Object();
	private static final SecureRandom RANDOM = new SecureRandom();

	@Nullable
	private static File staged;
	@Nullable
	private static String stagedType;
	@Nullable
	private static Uri granted;
	private static boolean away;
	@Nullable
	private static WeakReference<Application> watched;

	static Executor wiper = Executors.newSingleThreadExecutor();

	static Revoker revoker = (ctx, uri) -> ctx.revokeUriPermission(uri,
			Intent.FLAG_GRANT_READ_URI_PERMISSION);

	interface Revoker {

		void revoke(Context ctx, Uri uri);
	}

	private enum Launch {
		STARTED,
		SUPERSEDED,
		NOT_OPENED
	}

	static final class Prepared {

		final byte[] content;
		final String type;

		Prepared(byte[] content, String type) {
			this.content = content;
			this.type = type;
		}
	}

	interface Cleaner {

		Prepared prepare(Context ctx, byte[] content, String type)
				throws IOException;
	}

	private static final long MAX_CLEAN_BYTES = 128L * 1024 * 1024;

	static final Cleaner CLEAN_FIRST = (ctx, content, type) -> {
		SharedMediaSanitizer sanitizer = new SharedMediaSanitizer(ctx, true);
		byte[] checked;
		try {
			checked = ReceivedImageGate.checkedIfImage(content);
		} catch (IOException e) {
			if (SharedMediaSanitizer.canClean(type)) {
				throw MediaRefusedException.cannotClean(e);
			}
			return new Prepared(content, type);
		}
		if (SharedMediaSanitizer.canClean(type)) {
			SharedMediaSanitizer.Cleaned clean =
					sanitizer.sanitize(type, checked, MAX_CLEAN_BYTES);
			return new Prepared(clean.getData(), clean.getMimeType());
		}
		try {
			SharedMediaSanitizer.Cleaned clean =
					sanitizer.sanitize(type, checked, MAX_CLEAN_BYTES);
			return new Prepared(clean.getData(), clean.getMimeType());
		} catch (MediaRefusedException e) {
			if (e.isTooLarge()) throw e;
			return new Prepared(content, type);
		} catch (RuntimeException e) {
			return new Prepared(content, type);
		}
	};

	static final Cleaner AS_IS = (ctx, content, type) ->
			new Prepared(content, type);

	static Cleaner cleaner = CLEAN_FIRST;

	private ExternalHandoff() {
	}

	public static boolean asksFirst(String type) {
		if (ExternalViewerTypes.TEXT.equals(type)) return false;
		return !(type.startsWith("image/") || type.startsWith("video/")
				|| type.startsWith("audio/"));
	}

	static void open(Activity activity, Executor io, byte[] content,
			String type, Runnable onFailure) {
		open(activity, io, content, type, onFailure, onFailure, false);
	}

	static void open(Activity activity, Executor io, byte[] content,
			String type, Runnable onRefused, Runnable onNoApp) {
		open(activity, io, content, type, onRefused, onNoApp, false);
	}

	static void openCopy(Activity activity, Executor io, byte[] copy,
			String type, Runnable onFailure) {
		open(activity, io, copy, type, onFailure, onFailure, true);
	}

	static void openCopy(Activity activity, Executor io, byte[] copy,
			String type, Runnable onRefused, Runnable onNoApp) {
		open(activity, io, copy, type, onRefused, onNoApp, true);
	}

	private static void open(Activity activity, Executor io, byte[] content,
			String type, Runnable onRefused, Runnable onNoApp, boolean owned) {
		if (!asksFirst(ExternalViewerTypes.handedOver(
				ExternalViewerTypes.effectiveType(type)))) {
			stageAndLaunch(activity, io, content, type, onRefused, onNoApp,
					owned, false);
			return;
		}
		ask(activity, () -> stageAndLaunch(activity, io, content, type,
				onRefused, onNoApp, owned, true), () -> {
			if (owned) wipe(content);
		});
	}

	private static void ask(Activity activity, Runnable onConfirmed,
			Runnable onDeclined) {
		boolean[] confirmed = {false};
		new SecureAlertDialogBuilder(activity)
				.setTitle(R.string.external_open_title)
				.setMessage(R.string.external_open_message)
				.setPositiveButton(R.string.external_open_confirm, (d, w) -> {
					confirmed[0] = true;
					onConfirmed.run();
				})
				.setNegativeButton(android.R.string.cancel, null)
				.setOnDismissListener(d -> {
					if (!confirmed[0]) onDeclined.run();
				})
				.show();
	}

	private static void wipe(byte[] data) {
		Arrays.fill(data, (byte) 0);
	}

	private static void stageAndLaunch(Activity activity, Executor io,
			byte[] content, String type, Runnable onRefused, Runnable onNoApp,
			boolean owned, boolean asked) {
		Context app = activity.getApplicationContext();
		io.execute(() -> {
			File file;
			String shown;
			Prepared ready = null;
			try {
				ready = cleaner.prepare(app, content, type);
				shown = ExternalViewerTypes.handedOver(
						checkedType(ready.type, ready.content));
				file = stage(app, ready.content, shown);
			} catch (IOException | RuntimeException e) {
				activity.runOnUiThread(onRefused);
				return;
			} finally {
				if (ready != null && ready.content != content) {
					wipe(ready.content);
				}
				if (owned) wipe(content);
			}
			activity.runOnUiThread(() -> {
				if (activity.isFinishing() || activity.isDestroyed()) {
					endIfStaged(app, file);
				} else if (!asked && asksFirst(shown)) {
					ask(activity, () -> launchOrEnd(activity, app, file,
							shown, onNoApp), () -> endIfStaged(app, file));
				} else {
					launchOrEnd(activity, app, file, shown, onNoApp);
				}
			});
		});
	}

	private static void launchOrEnd(Activity activity, Context app, File file,
			String shown, Runnable onNoApp) {
		if (launchStaged(activity, file, shown) == Launch.NOT_OPENED) {
			endIfStaged(app, file);
			onNoApp.run();
		}
	}

	static String checkedType(String declared, byte[] content)
			throws IOException {
		String type = ExternalViewerTypes.typeForContent(declared, content);
		if (type == null) throw new IOException("content does not open");
		return type;
	}

	static File stage(Context ctx, byte[] content, String type)
			throws IOException {
		if (!checkedType(type, content).equals(type)
				|| !ExternalViewerTypes.handedOver(type).equals(type)) {
			throw new IOException("content does not open as the given type");
		}
		end(ctx);
		synchronized (LOCK) {
			File dir = new File(ctx.getCacheDir(), DIR);
			File[] stray = dir.listFiles();
			if (stray != null) {
				for (File f : stray) {
					if (f.isDirectory()) SecureMemory.secureDeleteDir(f, 0L);
					else SecureMemory.secureDeleteFile(f, 0L, false);
				}
			}
			if (!dir.isDirectory() && !dir.mkdirs()) {
				throw new IOException("no staging directory");
			}
			File f = new File(dir, randomName(type));
			try (FileOutputStream out = new FileOutputStream(f)) {
				out.write(content);
			} catch (IOException e) {
				SecureMemory.secureDeleteFile(f, 0L, false);
				throw e;
			}
			staged = f;
			stagedType = type;
			return f;
		}
	}

	static boolean launch(Activity activity, File file, String type) {
		return launchStaged(activity, file, type) == Launch.STARTED;
	}

	private static Launch launchStaged(Activity activity, File file,
			String type) {
		synchronized (LOCK) {
			if (!file.equals(staged)) return Launch.SUPERSEDED;
		}
		Uri uri;
		try {
			uri = FileProvider.getUriForFile(activity,
					activity.getPackageName() + ".fileprovider", file);
		} catch (IllegalArgumentException e) {
			return Launch.NOT_OPENED;
		}
		Intent view = new Intent(Intent.ACTION_VIEW);
		view.setDataAndType(uri, type);
		view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
		synchronized (LOCK) {
			if (!file.equals(staged)) return Launch.SUPERSEDED;
			if (!type.equals(stagedType)) return Launch.NOT_OPENED;
			granted = uri;
			away = false;
		}
		watch(activity.getApplication());
		try {
			activity.startActivity(view);
			return Launch.STARTED;
		} catch (ActivityNotFoundException | SecurityException e) {
			return Launch.NOT_OPENED;
		}
	}

	public static void end(Context ctx) {
		endIfStaged(ctx, null);
	}

	private static void endIfStaged(Context ctx, @Nullable File only) {
		File file;
		Uri uri;
		synchronized (LOCK) {
			if (only != null && !only.equals(staged)) return;
			file = staged;
			uri = granted;
			staged = null;
			stagedType = null;
			granted = null;
			away = false;
		}
		if (uri != null) {
			try {
				revoker.revoke(ctx.getApplicationContext(), uri);
			} catch (RuntimeException ignored) {
			}
		}
		if (file != null) {
			File f = file;
			wiper.execute(() -> SecureMemory.secureDeleteFile(f, 0L, false));
		}
	}

	@Nullable
	static File current() {
		synchronized (LOCK) {
			return staged;
		}
	}

	@VisibleForTesting
	static void resetForTests() {
		synchronized (LOCK) {
			staged = null;
			stagedType = null;
			granted = null;
			away = false;
			watched = null;
		}
	}

	private static String randomName(String type) {
		byte[] b = new byte[16];
		RANDOM.nextBytes(b);
		StringBuilder sb = new StringBuilder(40);
		for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
		String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
		if (ext == null || !ext.matches("[A-Za-z0-9]{1,8}")) ext = "bin";
		String name = sb.toString();
		return SafeFileNames.sanitize(name + "." + ext.toLowerCase(Locale.ROOT),
				name);
	}

	private static void watch(Application app) {
		synchronized (LOCK) {
			if (watched != null && watched.get() == app) return;
			watched = new WeakReference<>(app);
		}
		app.registerActivityLifecycleCallbacks(new Returns(app));
	}

	private static final class Returns
			implements Application.ActivityLifecycleCallbacks {

		private final Context app;

		private Returns(Context app) {
			this.app = app;
		}

		@Override
		public void onActivityPaused(Activity activity) {
			synchronized (LOCK) {
				if (granted != null) away = true;
			}
		}

		@Override
		public void onActivityResumed(Activity activity) {
			boolean back;
			synchronized (LOCK) {
				back = granted != null && away;
			}
			if (back) end(app);
		}

		@Override
		public void onActivityCreated(Activity activity,
				@Nullable Bundle savedInstanceState) {
		}

		@Override
		public void onActivityStarted(Activity activity) {
		}

		@Override
		public void onActivityStopped(Activity activity) {
		}

		@Override
		public void onActivitySaveInstanceState(Activity activity,
				Bundle outState) {
		}

		@Override
		public void onActivityDestroyed(Activity activity) {
		}
	}
}
