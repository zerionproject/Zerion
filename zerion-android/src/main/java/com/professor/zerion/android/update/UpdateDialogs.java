package com.professor.zerion.android.update;

import android.content.Context;
import android.widget.Toast;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.util.BrowserGuard;
import com.professor.zerion.android.util.SecureClipboard;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
public final class UpdateDialogs {

	private UpdateDialogs() {
	}

	public static void showAvailable(Context ctx, ReleaseAnnouncement a,
			String installedVersion) {
		String message = ctx.getString(R.string.updates_available_message,
				a.versionName, installedVersion, a.releasePageUrl, a.apkSha256);
		new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.updates_available_title)
				.setMessage(message)
				.setPositiveButton(R.string.updates_open,
						(d, w) -> open(ctx, a.releasePageUrl))
				.setNeutralButton(R.string.updates_copy_link,
						(d, w) -> copy(ctx, a.releasePageUrl))
				.setNegativeButton(R.string.updates_later, null)
				.show();
	}

	public static void showResult(Context ctx, UpdateChecker.Result r,
			String installedVersion, UpdateChecker checker) {
		if (r.outcome == UpdateChecker.Outcome.AVAILABLE
				&& r.announcement != null) {
			checker.popupShown(r.announcement);
			showAvailable(ctx, r.announcement, installedVersion);
			return;
		}
		String store = r.outcome == UpdateChecker.Outcome.STORE_INSTALL
				? checker.storeName() : null;
		new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.updates_check_title)
				.setMessage(resultText(ctx, r.outcome, installedVersion,
						store))
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	public static String resultText(Context ctx,
			UpdateChecker.Outcome outcome, String installedVersion,
			@Nullable String store) {
		switch (outcome) {
			case UP_TO_DATE:
				return ctx.getString(R.string.updates_up_to_date,
						installedVersion);
			case TOR_NOT_READY:
				return ctx.getString(R.string.updates_tor_not_ready);
			case UNREACHABLE:
				return ctx.getString(R.string.updates_unreachable);
			case STORE_INSTALL:
				return ctx.getString(R.string.updates_store_install,
						store == null ? "" : store);
			default:
				return ctx.getString(R.string.updates_not_verified);
		}
	}

	private static void open(Context ctx, String url) {
		BrowserGuard.openUrl(ctx, url);
	}

	private static void copy(Context ctx, String url) {
		SecureClipboard.copy(ctx, "Zerion", url);
		Toast.makeText(ctx, R.string.updates_link_copied, Toast.LENGTH_SHORT)
				.show();
	}
}
