package com.professor.zerion.android.channel;

import android.app.Dialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TextAppearanceSpan;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.util.DialogThemes;
import com.professor.zerion.android.util.UiUtils;
import com.professor.zerion.android.vault.ui.IncognitoInputHelper;

import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.StringRes;
import androidx.annotation.UiThread;
import androidx.appcompat.app.AppCompatDialog;

@UiThread
@NotNullByDefault
final class ChannelCreateDialog {

	interface OnCreate {
		void create(String name, String description, boolean publicChannel,
				boolean requiresApproval);
	}

	private ChannelCreateDialog() {
	}

	static Dialog show(Context context, OnCreate onCreate) {
		AppCompatDialog dialog = new AppCompatDialog(context,
				R.style.ZerionFullScreenDialogTheme);
		dialog.supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
		DialogThemes.applyOverlays(dialog.getContext());
		View view = LayoutInflater.from(dialog.getContext()).inflate(
				R.layout.dialog_create_channel, null, false);
		DialogThemes.padForSystemBars(view);
		dialog.setContentView(view);
		IncognitoInputHelper.install(view);
		SecureDialogs.protectSecret(dialog);
		SecureDialogs.applyHostPolicy(dialog);
		Window w = dialog.getWindow();
		if (w != null) {
			w.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
					WindowManager.LayoutParams.MATCH_PARENT);
			int mode = w.getAttributes().softInputMode
					& ~WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST;
			w.setSoftInputMode(mode
					| WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		}
		MaterialToolbar toolbar = view.findViewById(
				R.id.channelCreateToolbar);
		toolbar.setNavigationOnClickListener(v -> dialog.dismiss());
		TextInputLayout nameLayout = view.findViewById(
				R.id.channelCreateNameLayout);
		TextInputEditText nameInput = view.findViewById(
				R.id.channelCreateNameInput);
		TextInputEditText descInput = view.findViewById(
				R.id.channelCreateDescriptionInput);
		RadioGroup group = view.findViewById(
				R.id.channelCreateVisibilityGroup);
		Context themed = dialog.getContext();
		((RadioButton) view.findViewById(R.id.channelCreatePublicRadio))
				.setText(option(themed, R.string.gh_create_public_title,
						R.string.gh_create_public_summary));
		((RadioButton) view.findViewById(R.id.channelCreateClosedRadio))
				.setText(option(themed, R.string.gh_create_private_title,
						R.string.gh_create_private_summary));
		((RadioButton) view.findViewById(R.id.channelCreateApprovalRadio))
				.setText(option(themed, R.string.gh_create_approval_title,
						R.string.gh_create_approval_summary));
		view.findViewById(R.id.channelCreateButton).setOnClickListener(v -> {
			String name = text(nameInput);
			if (name.isEmpty()) {
				nameLayout.setError(context.getString(
						R.string.channels_create_error_name));
				nameInput.requestFocus();
				return;
			}
			nameLayout.setError(null);
			boolean publicChannel = isPublic(group);
			boolean requiresApproval = !publicChannel
					&& group.getCheckedRadioButtonId()
					== R.id.channelCreateApprovalRadio;
			dialog.dismiss();
			onCreate.create(name, text(descInput), publicChannel,
					requiresApproval);
		});
		dialog.show();
		return dialog;
	}

	private static String text(TextInputEditText input) {
		return input.getText() == null ? ""
				: input.getText().toString().trim();
	}

	private static boolean isPublic(RadioGroup group) {
		return group.getCheckedRadioButtonId()
				== R.id.channelCreatePublicRadio;
	}

	static CharSequence option(Context ctx, @StringRes int title,
			@StringRes int summary) {
		String head = ctx.getString(title);
		String body = ctx.getString(summary);
		SpannableStringBuilder out = new SpannableStringBuilder(head);
		out.setSpan(new StyleSpan(Typeface.BOLD), 0, head.length(),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		out.append('\n');
		int start = out.length();
		out.append(body);
		out.setSpan(new TextAppearanceSpan(ctx,
						R.style.TextAppearance_Zerion_BodySmall), start,
				out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		out.setSpan(new ForegroundColorSpan(UiUtils.resolveColorAttribute(ctx,
						R.attr.zerionColorOnSurfaceMuted)), start, out.length(),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return out;
	}
}
