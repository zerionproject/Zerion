package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.util.DialogThemes;
import com.professor.zerion.android.vault.ui.IncognitoInputHelper;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.LayoutRes;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class BackupFullScreen {

	final Dialog dialog;
	final View content;

	private BackupFullScreen(Dialog dialog, View content) {
		this.dialog = dialog;
		this.content = content;
	}

	static BackupFullScreen create(Context ctx, @LayoutRes int layout) {
		Dialog dialog = new Dialog(ctx, R.style.ZerionFullScreenDialogTheme);
		DialogThemes.applyOverlays(dialog.getContext());
		View v = LayoutInflater.from(dialog.getContext())
				.inflate(layout, null, false);
		dialog.setContentView(v);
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
		IncognitoInputHelper.install(v);
		SecureDialogs.protectSecret(dialog);
		return new BackupFullScreen(dialog, v);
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
