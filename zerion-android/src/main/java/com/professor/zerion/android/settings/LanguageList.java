package com.professor.zerion.android.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import com.professor.zerion.R;
import com.professor.zerion.android.EarlyPrefs;
import com.professor.zerion.android.Localizer;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static com.professor.zerion.android.ZerionApplication.ENTRY_ACTIVITY;

@NotNullByDefault
final class LanguageList {

	static final String SYSTEM_DEFAULT = "default";

	final String[] tags;
	final CharSequence[] names;

	private LanguageList(String[] tags, CharSequence[] names) {
		this.tags = tags;
		this.names = names;
	}

	static LanguageList load(Context ctx) {
		String[] all = ctx.getResources()
				.getStringArray(R.array.pref_language_values);
		List<CharSequence> entries = new ArrayList<>(all.length);
		List<String> entryValues = new ArrayList<>(all.length);
		for (String tag : all) {
			if (tag.equals(SYSTEM_DEFAULT)) {
				entries.add(ctx.getString(R.string.pref_language_default));
				entryValues.add(tag);
				continue;
			}
			Locale locale = Localizer.getLocaleFromTag(tag);
			if (locale == null) continue;
			String nativeName = locale.getDisplayName(locale);
			if (nativeName.equals(tag)) {
				String tmp = locale.getDisplayLanguage(Locale.ENGLISH);
				if (!tmp.isEmpty() && !tmp.equals(nativeName)) {
					nativeName = tmp;
				}
			}
			entries.add("\u200E" + nativeName.substring(0, 1).toUpperCase()
					+ nativeName.substring(1));
			entryValues.add(tag);
		}
		return new LanguageList(entryValues.toArray(new String[0]),
				entries.toArray(new CharSequence[0]));
	}

	int indexOf(String tag) {
		for (int i = 0; i < tags.length; i++) {
			if (tags[i].equals(tag)) return i;
		}
		return 0;
	}

	static void apply(Activity activity, String newLanguage) {
		EarlyPrefs.setLanguage(activity, newLanguage);
		Localizer.forceReinitialize(newLanguage);
		Localizer.getInstance().updateResources(
				activity.getApplicationContext());
		Intent intent = new Intent(activity, ENTRY_ACTIVITY);
		intent.setFlags(FLAG_ACTIVITY_CLEAR_TASK | FLAG_ACTIVITY_NEW_TASK);
		activity.startActivity(intent);
		activity.finish();
	}
}
