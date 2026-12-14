package com.professor.zerion.android.channel;

import android.app.Dialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.RadioGroup;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.util.DialogThemes;
import com.professor.zerion.android.vault.ui.IncognitoInputHelper;

import org.briarproject.nullsafety.NotNullByDefault;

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
		MaterialCheckBox approval = view.findViewById(
				R.id.channelCreateRequireApprovalCheckbox);
		matchApprovalToAccess(group, approval);
		group.setOnCheckedChangeListener((g, checkedId) ->
				matchApprovalToAccess(group, approval));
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
			boolean requiresApproval = !publicChannel && approval.isChecked();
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

	private static void matchApprovalToAccess(RadioGroup group,
			MaterialCheckBox approval) {
		boolean publicChannel = isPublic(group);
		approval.setEnabled(!publicChannel);
		if (publicChannel) approval.setChecked(false);
	}
}
