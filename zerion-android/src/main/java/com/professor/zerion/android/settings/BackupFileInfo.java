package com.professor.zerion.android.settings;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.format.Formatter;

import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.Nullable;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class BackupFileInfo {

	static final long UNKNOWN_SIZE = -1;

	@Nullable
	final String name;
	final long size;

	BackupFileInfo(@Nullable String name, long size) {
		this.name = name;
		this.size = size;
	}

	static BackupFileInfo read(Context context, Uri file) {
		String name = null;
		long size = UNKNOWN_SIZE;
		try (Cursor c = context.getContentResolver().query(file,
				new String[] {OpenableColumns.DISPLAY_NAME,
						OpenableColumns.SIZE}, null, null, null)) {
			if (c != null && c.moveToFirst()) {
				if (!c.isNull(0)) name = c.getString(0);
				if (!c.isNull(1)) size = c.getLong(1);
			}
		} catch (Exception e) {
			return new BackupFileInfo(null, UNKNOWN_SIZE);
		}
		return new BackupFileInfo(name, size);
	}

	String title(Context context) {
		if (name == null || name.trim().isEmpty()) {
			return context.getString(R.string.sy_backup_file_fallback);
		}
		return name.trim();
	}

	String details(Context context) {
		if (size <= 0) {
			return context.getString(R.string.sy_backup_file_encrypted);
		}
		return context.getString(R.string.sy_backup_file_meta,
				Formatter.formatShortFileSize(context, size));
	}
}
