package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.backup.AccountTransferManager;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class TransferCodeDialog {

	interface Listener {
		void entered(String code);

		void cancelled();
	}

	private TransferCodeDialog() {
	}

	static boolean complete(CharSequence typed) {
		return typed.length() == AccountTransferManager.CODE_DIGITS;
	}

	static String digitAt(CharSequence typed, int index) {
		return index < typed.length()
				? String.valueOf(typed.charAt(index)) : "";
	}

	static Dialog create(Context ctx, Listener listener) {
		BackupFullScreen screen =
				BackupFullScreen.create(ctx, R.layout.dialog_sy_transfer_code);
		Dialog dialog = screen.dialog;
		dialog.setCancelable(false);
		EditText input = screen.content.findViewById(R.id.sy_code_input);
		ViewGroup boxes = screen.content.findViewById(R.id.sy_code_boxes);
		View send = screen.content.findViewById(R.id.sy_code_send);
		LayoutInflater inflater = LayoutInflater.from(dialog.getContext());
		for (int i = 0; i < AccountTransferManager.CODE_DIGITS; i++) {
			boxes.addView(inflater.inflate(R.layout.item_sy_code_box, boxes,
					false));
		}
		input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(
				AccountTransferManager.CODE_DIGITS)});
		input.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				show(boxes, s);
				send.setEnabled(complete(s));
			}
		});
		show(boxes, input.getText());
		Runnable submit = () -> {
			Editable e = input.getText();
			if (e == null || !complete(e)) return;
			String code = e.toString();
			e.clear();
			dialog.dismiss();
			listener.entered(code);
		};
		send.setOnClickListener(v -> submit.run());
		input.setOnEditorActionListener((v, action, event) -> {
			if (action != EditorInfo.IME_ACTION_DONE) return false;
			submit.run();
			return true;
		});
		screen.content.findViewById(R.id.sy_code_back)
				.setOnClickListener(v -> {
					input.getText().clear();
					dialog.dismiss();
					listener.cancelled();
				});
		dialog.setOnShowListener(d -> input.requestFocus());
		return dialog;
	}

	private static void show(ViewGroup boxes, CharSequence typed) {
		for (int i = 0; i < boxes.getChildCount(); i++) {
			TextView box = (TextView) boxes.getChildAt(i);
			box.setText(digitAt(typed, i));
			box.setSelected(i == typed.length());
		}
	}
}
