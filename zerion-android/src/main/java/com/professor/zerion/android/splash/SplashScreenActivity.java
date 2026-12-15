package com.professor.zerion.android.splash;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.transition.Fade;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;

import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.system.AndroidExecutor;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.BaseActivity;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.core.view.OneShotPreDrawListener;

import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static com.professor.zerion.android.ZerionApplication.ENTRY_ACTIVITY;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class SplashScreenActivity extends BaseActivity {

	private static final long STATUS_DELAY_MS = 200;
	private static final long STATUS_FADE_MS = 450;
	private static final float STATUS_RISE_DP = 6f;

	private static volatile boolean shownThisProcess = false;

	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private boolean movedOn = false;

	@Inject
	protected AccountManager accountManager;
	@Inject
	protected AndroidExecutor androidExecutor;
	@Inject
	protected LifecycleManager lifecycleManager;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		com.professor.zerion.android.util.SafeIntents
				.dropUnreadableExtras(getIntent());
		super.onCreate(state);

		boolean spent = com.professor.zerion.android.ZerionService.isSpent(
				lifecycleManager.getLifecycleState());
		if (spent || com.professor.zerion.android.ZerionService
				.isExitPending()) {
			if (spent) {
				com.professor.zerion.android.ZerionService
						.endSpentProcess(lifecycleManager);
			}
			android.widget.Toast.makeText(this, R.string.exit_in_progress,
					android.widget.Toast.LENGTH_SHORT).show();
			finish();
			return;
		}
		com.professor.zerion.android.ZerionService.cancelPendingExit();
		com.professor.zerion.android.settings.AppIconManager
				.syncLinkEntry(this);

		com.professor.zerion.android.decoy.DecoyCalculatorActivity
				.consumeDecoyPassed();
		if (com.professor.zerion.android.decoy.DecoyGate.required(this)) {
			com.professor.zerion.android.decoy.DecoyGate
					.redirectToCalculator(this);
			return;
		}

		getWindow().setFlags(
				WindowManager.LayoutParams.FLAG_SECURE,
				WindowManager.LayoutParams.FLAG_SECURE
		);
		getWindow().setExitTransition(new Fade());
		androidExecutor.runOnBackgroundThread(() -> {
			try {
				com.professor.zerion.android.panic.PanicSettingsStore.migrate(
						this, com.professor.zerion.android.AppModule
								.getUiPrefs());
			} catch (RuntimeException ignored) {
			}
		});

		if (accountManager.hasDatabaseKey()) {
			startNextActivity(ENTRY_ACTIVITY, false);
			finish();
		} else {
			setContentView(R.layout.splash);
			showLoading();

			View decor = getWindow().getDecorView();
			OneShotPreDrawListener.add(decor, () -> decor.post(this::moveOn));
			mainHandler.postDelayed(this::moveOn,
					getResources().getInteger(R.integer.splashScreenDuration));
		}
	}

	private void showLoading() {
		ZerionMarkView mark = findViewById(R.id.spMark);
		View status = findViewById(R.id.spStatus);
		boolean still = shownThisProcess
				|| !ZerionMarkView.motionAllowed(this);
		shownThisProcess = true;
		if (still) {
			mark.showStill();
			return;
		}
		mark.play();
		status.setAlpha(0f);
		status.setTranslationY(STATUS_RISE_DP
				* getResources().getDisplayMetrics().density);
		status.animate().alpha(1f).translationY(0f)
				.setStartDelay(STATUS_DELAY_MS)
				.setDuration(STATUS_FADE_MS)
				.setInterpolator(new DecelerateInterpolator());
	}

	private void moveOn() {
		if (movedOn || isFinishing() || isDestroyed()) return;
		movedOn = true;
		mainHandler.removeCallbacksAndMessages(null);
		startNextActivity(ENTRY_ACTIVITY, true);
		supportFinishAfterTransition();
	}

	private void startNextActivity(Class<? extends Activity> activityClass,
			boolean fadeOut) {
		if (com.professor.zerion.android.util.AppTasks
				.moveMainTaskToFront(this)) {
			overridePendingTransition(0, 0);
			return;
		}
		Intent i = new Intent(this, activityClass);
		i.addFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP);
		startActivity(i);
		if (fadeOut) {
			overridePendingTransition(R.anim.fade_in, R.anim.fade_out);
		} else {
			overridePendingTransition(0, 0);
		}
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		mainHandler.removeCallbacksAndMessages(null);
		ZerionMarkView mark = findViewById(R.id.spMark);
		if (mark != null) mark.stop();
	}

	@Override
	public boolean shouldAllowTap() {
		return true;
	}
}
