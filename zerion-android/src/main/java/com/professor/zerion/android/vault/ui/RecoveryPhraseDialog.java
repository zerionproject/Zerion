package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.BaseActivity;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.settings.ChatPreferences;
import com.professor.zerion.android.util.SecureClipboard;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class RecoveryPhraseDialog {

	private static final long CLIPBOARD_TTL_MS = 30_000L;

	private RecoveryPhraseDialog() {
	}

	static Dialog create(Context ctx, String walletName, char[] seed) {
		Dialog dialog = new Dialog(ctx, R.style.ZerionFullScreenDialogTheme);
		if (BaseActivity.wantsAmoledOverlay(ctx)) {
			dialog.getContext().getTheme().applyStyle(
					R.style.AmoledOverlay, true);
		}
		int accent = ChatPreferences.getAccentOverlayStyle(ctx);
		if (accent != 0) {
			dialog.getContext().getTheme().applyStyle(accent, true);
		}
		View v = LayoutInflater.from(dialog.getContext())
				.inflate(R.layout.fragment_xmr_recovery, null, false);
		dialog.setContentView(v);
		Window w = dialog.getWindow();
		if (w != null) {
			w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.MATCH_PARENT);
			drawBehindSystemBars(ctx, w);
		}
		ViewCompat.setOnApplyWindowInsetsListener(v, (view, insets) -> {
			Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars());
			view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
			return insets;
		});
		SecureDialogs.protectSecret(dialog);

		String[] words = XmrRecoveryPhraseFragment.tokenizeSeed(seed);
		List<TextView> wordViews = new ArrayList<>();
		((TextView) v.findViewById(R.id.recovery_wallet_name))
				.setText(walletName);
		((TextView) v.findViewById(R.id.recovery_intro))
				.setText(R.string.wallet_backup_warning);
		LinearLayout grid = v.findViewById(R.id.recovery_word_grid);
		XmrRecoveryPhraseFragment.fillWordGrid(
				LayoutInflater.from(dialog.getContext()), grid, words,
				wordViews);

		RecoveryPhraseQuiz quiz = new RecoveryPhraseQuiz(v, () -> {
			Toast.makeText(ctx, R.string.wallet_xmr_phrase_verified,
					Toast.LENGTH_SHORT).show();
			dialog.dismiss();
		});
		Button done = v.findViewById(R.id.recovery_later);
		done.setText(R.string.wallet_xmr_phrase_done);
		done.setOnClickListener(x -> dialog.dismiss());
		v.findViewById(R.id.recovery_back).setOnClickListener(
				x -> dialog.dismiss());
		v.findViewById(R.id.recovery_verify).setOnClickListener(
				x -> quiz.start(words));
		v.findViewById(R.id.recovery_copy).setOnClickListener(x ->
				new SecureAlertDialogBuilder(dialog.getContext())
						.setTitle(R.string.wallet_xmr_phrase_copy_action)
						.setMessage(R.string.wallet_xmr_phrase_copy_warning)
						.setPositiveButton(
								R.string.wallet_xmr_phrase_copy_confirm,
								(d, which) -> {
									if (!dialog.isShowing()) return;
									SecureClipboard.copySensitive(ctx, "",
											new String(seed),
											CLIPBOARD_TTL_MS);
									Toast.makeText(ctx,
											R.string.wallet_xmr_phrase_copied,
											Toast.LENGTH_SHORT).show();
								})
						.setNegativeButton(android.R.string.cancel, null)
						.show());
		dialog.setOnDismissListener(d -> {
			quiz.clear();
			XmrRecoveryPhraseFragment.clearWords(wordViews);
			Arrays.fill(words, "");
			Arrays.fill(seed, '\0');
		});
		return dialog;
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
