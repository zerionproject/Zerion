package com.professor.zerion.android.settings;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.textfield.TextInputEditText;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;

import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.login.AccountPasswordCheck;

import org.zerionproject.core.api.account.AccountManager;
import org.briarproject.nullsafety.NotNullByDefault;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

import androidx.appcompat.app.AlertDialog;

@NotNullByDefault
public final class AccountPasswordGate {

	public enum Outcome { GRANTED, WRONG, LOCKED, ERASE, UNAVAILABLE }

	public static final class Result {
		public final Outcome outcome;
		public final long lockedMs;

		private Result(Outcome outcome, long lockedMs) {
			this.outcome = outcome;
			this.lockedMs = lockedMs;
		}
	}

	interface Granted {
		void granted(@Nullable PasswordFingerprint accepted);
	}

	private static final class Session {

		private final WeakReference<Context> host;
		@Nullable
		private WeakReference<AlertDialog> dialog;
		private volatile boolean answered;
		private boolean submitted;
		private boolean done;

		private Session(Context host) {
			this.host = new WeakReference<>(host);
		}
	}

	private static final class Request {

		private final Context context;
		private final AccountManager accountManager;
		private final Executor executor;
		private final Handler main;
		private final int titleRes;
		private final int messageRes;
		private final boolean keep;
		private final Granted onGranted;
		private final Runnable onRefused;

		private Request(Context context, AccountManager accountManager,
				Executor executor, Handler main, int titleRes, int messageRes,
				boolean keep, Granted onGranted, Runnable onRefused) {
			this.context = context;
			this.accountManager = accountManager;
			this.executor = executor;
			this.main = main;
			this.titleRes = titleRes;
			this.messageRes = messageRes;
			this.keep = keep;
			this.onGranted = onGranted;
			this.onRefused = onRefused;
		}
	}

	private static final AtomicBoolean checking = new AtomicBoolean();
	@Nullable
	private static Session session;

	private AccountPasswordGate() {
	}

	static boolean accountExists(AccountManager accountManager) {
		try {
			return accountManager.accountExists();
		} catch (RuntimeException e) {
			return true;
		}
	}

	private static boolean signedIn(AccountManager accountManager) {
		try {
			return accountManager.hasDatabaseKey();
		} catch (RuntimeException e) {
			return true;
		}
	}

	static Result verify(AccountManager accountManager, char[] password) {
		return verify(accountManager, typed -> false, password);
	}

	public static Result verify(AccountManager accountManager,
			AccountPasswordCheck.DuressCheck duress, char[] password) {
		try {
			AccountPasswordCheck.Result r =
					new AccountPasswordCheck(accountManager, duress)
							.check(password, accountManager::verifyPassword);
			switch (r.outcome) {
				case GRANTED:
					return new Result(Outcome.GRANTED, 0);
				case LOCKED:
					return new Result(Outcome.LOCKED, r.lockedMs);
				case ERASE:
					return new Result(Outcome.ERASE, 0);
				case WRONG:
					return new Result(Outcome.WRONG, 0);
				default:
					return new Result(Outcome.UNAVAILABLE, 0);
			}
		} catch (RuntimeException | Error e) {
			return new Result(Outcome.UNAVAILABLE, 0);
		} finally {
			Arrays.fill(password, '\0');
		}
	}

	public static void eraseFromSession(Context context,
			AccountManager accountManager, Executor executor) {
		executor.execute(() -> {
			try {
				accountManager.shredDatabaseKey();
			} catch (RuntimeException ignored) {
			}
			new Handler(android.os.Looper.getMainLooper()).post(() -> {
				if (context instanceof ZerionActivity) {
					((ZerionActivity) context).eraseAccountsAndExit();
				} else {
					android.os.Process.killProcess(
							android.os.Process.myPid());
				}
			});
		});
	}

	static boolean busy(Context context) {
		if (checking.get()) return true;
		Session s = session;
		if (s == null || s.done || s.host.get() != context) return false;
		WeakReference<AlertDialog> shown = s.dialog;
		if (shown == null) return true;
		AlertDialog dialog = shown.get();
		return dialog != null && dialog.isShowing();
	}

	static boolean waiting() {
		if (checking.get()) return true;
		Session s = session;
		return s != null && !s.done && s.dialog == null && !s.answered;
	}

	static void prompt(Context context, AccountManager accountManager,
			Executor executor, Handler main, int titleRes, int messageRes,
			Runnable onGranted, Runnable onRefused) {
		ask(new Request(context, accountManager, executor, main, titleRes,
				messageRes, false, accepted -> onGranted.run(), onRefused));
	}

	static void promptKeeping(Context context, AccountManager accountManager,
			Executor executor, Handler main, int titleRes, int messageRes,
			Granted onGranted, Runnable onRefused) {
		ask(new Request(context, accountManager, executor, main, titleRes,
				messageRes, true, onGranted, onRefused));
	}

	private static void ask(Request request) {
		if (busy(request.context)) {
			request.onRefused.run();
			return;
		}
		Session s = new Session(request.context);
		session = s;
		if (signedIn(request.accountManager)) {
			open(request, s);
			return;
		}
		boolean accepted = Handoff.accepted(request.executor, () -> {
			boolean exists = accountExists(request.accountManager);
			try {
				onMain(request.main, () -> {
					if (exists) {
						open(request, s);
						return;
					}
					s.done = true;
					request.onGranted.granted(null);
				});
			} finally {
				s.answered = true;
			}
		});
		if (!accepted) {
			s.done = true;
			notChecked(request);
		}
	}

	private static void onMain(Handler main, Runnable task) {
		if (Looper.myLooper() == Looper.getMainLooper()) task.run();
		else main.post(task);
	}

	private static boolean gone(Context context) {
		if (!(context instanceof Activity)) return false;
		Activity activity = (Activity) context;
		return activity.isFinishing() || activity.isDestroyed();
	}

	private static void open(Request request, Session s) {
		Context context = request.context;
		if (gone(context)) {
			s.done = true;
			request.onRefused.run();
			return;
		}
		TextInputEditText password = new TextInputEditText(context);
		password.setHint(R.string.hardened_block_password_hint);
		com.professor.zerion.android.vault.ui.IncognitoInputHelper
				.configurePasswordField(password);
		float density = context.getResources().getDisplayMetrics().density;
		int pad = (int) (20 * density);
		LinearLayout box = new LinearLayout(context);
		box.setOrientation(LinearLayout.VERTICAL);
		box.setPadding(pad, 0, pad, 0);
		com.professor.zerion.android.util.DialogFields.style(password);
		box.addView(password);
		View progress = progressRow(context, density);
		box.addView(progress);
		AlertDialog dialog;
		try {
			dialog = new SecureAlertDialogBuilder(context)
					.setTitle(request.titleRes)
					.setMessage(request.messageRes)
					.setView(box)
					.setCancelable(false)
					.setPositiveButton(android.R.string.ok, null)
					.setNegativeButton(android.R.string.cancel, null)
					.show();
		} catch (RuntimeException e) {
			s.done = true;
			request.onRefused.run();
			return;
		}
		s.dialog = new WeakReference<>(dialog);
		Button ok = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
		Button cancel = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
		cancel.setOnClickListener(v -> {
			if (s.submitted || s.done) return;
			s.done = true;
			close(dialog);
			request.onRefused.run();
		});
		ok.setOnClickListener(v -> {
			if (s.submitted || s.done) return;
			s.submitted = true;
			android.text.Editable e = password.getText();
			char[] pw = new char[e == null ? 0 : e.length()];
			if (e != null) {
				e.getChars(0, e.length(), pw, 0);
				e.clear();
			}
			password.setEnabled(false);
			ok.setEnabled(false);
			cancel.setEnabled(false);
			progress.setVisibility(View.VISIBLE);
			check(request, s, dialog, pw);
		});
		submitOnDone(password, dialog);
	}

	private static View progressRow(Context context, float density) {
		LinearLayout row = new LinearLayout(context);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT);
		rowParams.topMargin = Math.round(12 * density);
		row.setLayoutParams(rowParams);
		ProgressBar wheel = new ProgressBar(context, null,
				android.R.attr.progressBarStyleSmall);
		wheel.setIndeterminate(true);
		wheel.setImportantForAccessibility(
				View.IMPORTANT_FOR_ACCESSIBILITY_NO);
		row.addView(wheel);
		TextView text = new TextView(context);
		text.setText(R.string.set11_password_checking);
		text.setAccessibilityLiveRegion(
				View.ACCESSIBILITY_LIVE_REGION_POLITE);
		LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
				0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
		textParams.setMarginStart(Math.round(12 * density));
		row.addView(text, textParams);
		row.setVisibility(View.GONE);
		return row;
	}

	private static void check(Request request, Session s, AlertDialog dialog,
			char[] pw) {
		AccountPasswordCheck.DuressCheck duress =
				AccountPasswordCheck.duressPasswordOf(request.context);
		checking.set(true);
		boolean accepted = Handoff.accepted(request.executor, () -> {
			char[] copy = request.keep ? pw.clone() : null;
			try {
				Result result = verify(request.accountManager, duress, pw);
				PasswordFingerprint kept = null;
				if (result.outcome == Outcome.GRANTED && copy != null) {
					kept = fingerprint(copy);
					if (kept == null) {
						result = new Result(Outcome.UNAVAILABLE, 0);
					}
				}
				Result r = result;
				PasswordFingerprint mark = kept;
				request.main.post(() -> deliver(request, s, dialog, r, mark));
			} finally {
				if (copy != null) Arrays.fill(copy, '\0');
				checking.set(false);
			}
		});
		if (!accepted) {
			Arrays.fill(pw, '\0');
			checking.set(false);
			s.done = true;
			close(dialog);
			notChecked(request);
		}
	}

	@Nullable
	private static PasswordFingerprint fingerprint(char[] typed) {
		try {
			return PasswordFingerprint.of(typed);
		} catch (java.security.GeneralSecurityException
				| RuntimeException e) {
			return null;
		}
	}

	private static void deliver(Request request, Session s,
			AlertDialog dialog, Result r, @Nullable PasswordFingerprint mark) {
		s.done = true;
		close(dialog);
		if (r.outcome == Outcome.GRANTED) {
			request.onGranted.granted(mark);
			return;
		}
		if (r.outcome == Outcome.ERASE) {
			eraseFromSession(request.context, request.accountManager,
					request.executor);
			return;
		}
		Context app = request.context.getApplicationContext();
		if (r.outcome == Outcome.LOCKED) {
			Toast.makeText(app, app.getString(
					R.string.hardened_block_password_locked,
					(int) Math.ceil(r.lockedMs / 60000.0)),
					Toast.LENGTH_LONG).show();
		} else if (r.outcome == Outcome.UNAVAILABLE) {
			Toast.makeText(app, R.string.set11_password_check_failed,
					Toast.LENGTH_LONG).show();
		} else {
			Toast.makeText(app, R.string.settings_password_wrong,
					Toast.LENGTH_LONG).show();
		}
		request.onRefused.run();
	}

	private static void notChecked(Request request) {
		Toast.makeText(request.context.getApplicationContext(),
				R.string.set11_password_check_failed,
				Toast.LENGTH_LONG).show();
		request.onRefused.run();
	}

	private static void close(AlertDialog dialog) {
		try {
			if (dialog.isShowing()) dialog.dismiss();
		} catch (RuntimeException ignored) {
		}
	}

	static void submitOnDone(android.widget.TextView field,
			androidx.appcompat.app.AlertDialog dialog) {
		field.setOnEditorActionListener((v, actionId, event) -> {
			boolean done = actionId == android.view.inputmethod.EditorInfo
					.IME_ACTION_DONE;
			boolean enter = event != null
					&& event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER
					&& event.getAction() == android.view.KeyEvent.ACTION_DOWN;
			if (!done && !enter) return false;
			android.widget.Button ok = dialog.getButton(
					android.content.DialogInterface.BUTTON_POSITIVE);
			if (ok != null && ok.isEnabled()) ok.performClick();
			return true;
		});
	}
}
