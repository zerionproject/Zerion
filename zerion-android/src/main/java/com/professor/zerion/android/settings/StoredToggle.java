package com.professor.zerion.android.settings;

import android.widget.CompoundButton;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class StoredToggle {

	interface Change {
		void changed(CompoundButton toggle, boolean on);
	}

	private boolean quiet;

	void bind(CompoundButton toggle, Change change) {
		toggle.setSaveEnabled(false);
		toggle.setOnCheckedChangeListener((button, on) -> {
			if (!quiet) change.changed(button, on);
		});
	}

	void show(CompoundButton toggle, boolean on) {
		quiet = true;
		try {
			toggle.setPressed(false);
			toggle.setChecked(on);
		} finally {
			quiet = false;
		}
	}
}
