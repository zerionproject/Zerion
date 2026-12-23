package com.professor.zerion.android.vault.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.graphics.Color;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.LayoutRes;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.util.DialogThemes;
import com.professor.zerion.android.widget.TapSafeFrameLayout;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class VaultSecureScreen {

	final Dialog dialog;
	final View root;

	private VaultSecureScreen(Dialog dialog, View root) {
		this.dialog = dialog;
		this.root = root;
	}

	static VaultSecureScreen open(Context ctx, @LayoutRes int layout) {
		Activity owner = activityOf(ctx);
		Dialog dialog = new Dialog(ctx, R.style.ZerionFullScreenDialogTheme) {
			@Override
			public boolean dispatchTouchEvent(MotionEvent ev) {
				if (owner != null) owner.onUserInteraction();
				return super.dispatchTouchEvent(ev);
			}

			@Override
			public boolean dispatchKeyEvent(KeyEvent event) {
				if (owner != null) owner.onUserInteraction();
				return super.dispatchKeyEvent(event);
			}
		};
		DialogThemes.applyOverlays(dialog.getContext());
		View v = LayoutInflater.from(dialog.getContext())
				.inflate(layout, null, false);
		dialog.setContentView(tapSafe(dialog.getContext(), v, owner));
		Window w = dialog.getWindow();
		if (w != null) {
			w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.MATCH_PARENT);
			w.setSoftInputMode(
					WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
			drawBehindSystemBars(ctx, w);
		}
		ViewCompat.setOnApplyWindowInsetsListener(v, (view, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars()
							| WindowInsetsCompat.Type.ime());
			view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
			return insets;
		});
		SecureDialogs.protectSecret(dialog);
		IncognitoInputHelper.install(v);
		return new VaultSecureScreen(dialog, v);
	}

	private static TapSafeFrameLayout.OnTapFilteredListener warning(
			@Nullable Activity owner) {
		return () -> owner instanceof TapSafeFrameLayout.OnTapFilteredListener
				&& ((TapSafeFrameLayout.OnTapFilteredListener) owner)
				.shouldAllowTap();
	}

	static View guarded(View button, @Nullable Activity owner) {
		TapSafeFrameLayout.refuseCoveredTaps(button, warning(owner));
		return button;
	}

	static TapSafeFrameLayout tapSafe(Context ctx, View content,
			@Nullable Activity owner) {
		TapSafeFrameLayout guard = new TapSafeFrameLayout(ctx);
		guard.setRefusePartlyCovered(true);
		guard.setOnTapFilteredListener(warning(owner));
		guard.addView(content, new ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		return guard;
	}

	@Nullable
	static Activity activityOf(Context ctx) {
		Context c = ctx;
		while (c instanceof ContextWrapper) {
			if (c instanceof Activity) return (Activity) c;
			c = ((ContextWrapper) c).getBaseContext();
		}
		return null;
	}

	<T extends View> T find(int id) {
		return root.findViewById(id);
	}

	private static void drawBehindSystemBars(Context ctx, Window w) {
		WindowCompat.setDecorFitsSystemWindows(w, false);
		w.setStatusBarColor(Color.TRANSPARENT);
		w.setNavigationBarColor(Color.TRANSPARENT);
		boolean night = (ctx.getResources().getConfiguration().uiMode
				& Configuration.UI_MODE_NIGHT_MASK)
				== Configuration.UI_MODE_NIGHT_YES;
		WindowInsetsControllerCompat bars =
				WindowCompat.getInsetsController(w, w.getDecorView());
		bars.setAppearanceLightStatusBars(!night);
		bars.setAppearanceLightNavigationBars(!night);
	}
}
