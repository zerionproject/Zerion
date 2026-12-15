package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.StringRes;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class VaultSendFrame {

	final Dialog dialog;
	final View back;
	final TextView pill;
	final MaterialButton primary;
	final MaterialButton secondary;

	private VaultSendFrame(VaultSecureScreen screen) {
		dialog = screen.dialog;
		back = screen.find(R.id.vt_frame_back);
		pill = screen.find(R.id.xr_frame_pill);
		primary = screen.find(R.id.vt_frame_primary);
		secondary = screen.find(R.id.vt_frame_secondary);
	}

	static VaultSendFrame open(Context ctx, @StringRes int title,
			View content) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.vt_screen_send_frame);
		TextView titleView = screen.find(R.id.vt_frame_title);
		if (title == 0) {
			titleView.setVisibility(View.GONE);
		} else {
			titleView.setText(title);
		}
		((ViewGroup) screen.find(R.id.vt_frame_content)).addView(content);
		return new VaultSendFrame(screen);
	}
}
