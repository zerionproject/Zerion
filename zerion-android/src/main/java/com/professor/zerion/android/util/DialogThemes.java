package com.professor.zerion.android.util;

import android.content.Context;
import android.view.View;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.BaseActivity;
import com.professor.zerion.android.settings.ChatPreferences;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public final class DialogThemes {

	private DialogThemes() {
	}

	public static void padForSystemBars(View root) {
		ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars());
			view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
			return insets;
		});
	}

	public static void applyOverlays(Context dialogContext) {
		if (BaseActivity.wantsAmoledOverlay(dialogContext)) {
			dialogContext.getTheme().applyStyle(R.style.AmoledOverlay, true);
		}
		int accent = ChatPreferences.getAccentOverlayStyle(dialogContext);
		if (accent != 0) {
			dialogContext.getTheme().applyStyle(accent, true);
		}
	}
}
