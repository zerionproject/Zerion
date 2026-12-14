package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class BackupSuccessDialog {

	private final BackupFullScreen screen;
	private final ViewGroup notes;

	private BackupSuccessDialog(Context ctx, @StringRes int title) {
		screen = BackupFullScreen.create(ctx, R.layout.dialog_sy_success);
		notes = screen.content.findViewById(R.id.sy_success_notes);
		((TextView) screen.content.findViewById(R.id.sy_success_title))
				.setText(title);
		screen.dialog.setCancelable(false);
	}

	static Dialog backupSaved(Context ctx, @Nullable BackupFileInfo file) {
		BackupSuccessDialog d = new BackupSuccessDialog(ctx,
				R.string.backup_export_success_title);
		if (file != null) d.file(file);
		d.note(R.layout.item_sy_note_warning, R.drawable.ic_warning,
				R.string.sy_backup_saved_delete_title,
				R.string.sy_backup_saved_delete_body);
		d.note(R.layout.item_sy_note_warning, R.drawable.ic_warning,
				R.string.sy_backup_saved_restore_title,
				R.string.sy_backup_saved_restore_body);
		d.note(R.layout.item_sy_note_plain, R.drawable.ic_vault,
				R.string.sy_backup_saved_vault_title,
				R.string.sy_backup_saved_vault_body);
		return d.done(null);
	}

	static Dialog accountMoved(Context ctx, Runnable onDone) {
		BackupSuccessDialog d = new BackupSuccessDialog(ctx,
				R.string.transfer_moved_title);
		d.message(R.string.sy_transfer_moved_message);
		d.note(R.layout.item_sy_note_plain, R.drawable.ic_vault,
				R.string.sy_transfer_vault_stays_title,
				R.string.sy_transfer_vault_stays_body);
		return d.done(onDone);
	}

	private void message(@StringRes int message) {
		TextView view = screen.content.findViewById(R.id.sy_success_message);
		view.setText(message);
		view.setVisibility(View.VISIBLE);
	}

	private void file(BackupFileInfo file) {
		Context ctx = screen.dialog.getContext();
		((TextView) screen.content.findViewById(R.id.sy_success_file_name))
				.setText(file.title(ctx));
		((TextView) screen.content.findViewById(R.id.sy_success_file_meta))
				.setText(file.details(ctx));
		screen.content.findViewById(R.id.sy_success_file)
				.setVisibility(View.VISIBLE);
	}

	private void note(int layout, @DrawableRes int icon, @StringRes int title,
			@StringRes int body) {
		View card = LayoutInflater.from(screen.dialog.getContext())
				.inflate(layout, notes, false);
		((ImageView) card.findViewById(R.id.sy_note_icon))
				.setImageResource(icon);
		((TextView) card.findViewById(R.id.sy_note_title)).setText(title);
		((TextView) card.findViewById(R.id.sy_note_body)).setText(body);
		notes.addView(card);
	}

	private Dialog done(@Nullable Runnable action) {
		screen.content.findViewById(R.id.sy_success_done)
				.setOnClickListener(v -> {
					screen.dialog.dismiss();
					if (action != null) action.run();
				});
		return screen.dialog;
	}
}
