package com.professor.zerion.android.settings;

import android.app.Application;
import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.EarlyPrefs;
import com.professor.zerion.android.Localizer;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.Locale;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class LanguagePageTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Application app = RuntimeEnvironment.getApplication();

	@After
	public void backToTheSystemLanguage() {
		EarlyPrefs.setLanguage(app, "default");
		Localizer.forceReinitialize("default");
		Localizer.getInstance().updateResources(app);
	}

	@Test
	public void theDisplayPageOpensTheLanguagePageInsteadOfAPopUp() {
		SettingsActivity activity = activity();
		ShadowDialog.reset();
		page(activity).requireView().findViewById(R.id.display_card)
				.performClick();
		idle();
		assertTrue(page(activity) instanceof DisplayFragment);
		page(activity).requireView().findViewById(R.id.language_card)
				.performClick();
		idle();
		assertTrue(page(activity) instanceof LanguageFragment);
		assertNull(ShadowDialog.getLatestDialog());
		assertEquals(activity.getString(R.string.pref_language_title),
				((TextView) activity.findViewById(R.id.st_header_title))
						.getText().toString());
		activity.onBackPressed();
		idle();
		assertTrue(page(activity) instanceof DisplayFragment);
	}

	@Test
	public void thePageListsTheSameLanguagesWithTheSystemDefaultFirst() {
		SettingsActivity activity = activity();
		ViewGroup rows = languagePage(activity);
		String[] tags = app.getResources()
				.getStringArray(R.array.pref_language_values);
		assertEquals(tags.length, rows.getChildCount());
		assertEquals("default", tags[0]);
		assertEquals(app.getString(R.string.pref_language_default),
				name(rows.getChildAt(0)));
		for (int i = 1; i < tags.length; i++) {
			Locale locale = Locale.forLanguageTag(tags[i]);
			String nativeName = locale.getDisplayName(locale);
			if (nativeName.equals(tags[i])) {
				String english = locale.getDisplayLanguage(Locale.ENGLISH);
				if (!english.isEmpty() && !english.equals(nativeName)) {
					nativeName = english;
				}
			}
			assertEquals(tags[i], "\u200E"
							+ nativeName.substring(0, 1).toUpperCase()
							+ nativeName.substring(1),
					name(rows.getChildAt(i)));
		}
	}

	@Test
	public void onlyTheCurrentLanguageIsMarked() {
		EarlyPrefs.setLanguage(app, "de");
		SettingsActivity activity = activity();
		ViewGroup rows = languagePage(activity);
		LanguageList list = LanguageList.load(app);
		int marked = 0;
		for (int i = 0; i < rows.getChildCount(); i++) {
			View row = rows.getChildAt(i);
			boolean current = list.tags[i].equals("de");
			assertEquals(list.tags[i], current, row.isSelected());
			assertEquals(list.tags[i], current, mark(row).isChecked());
			assertEquals(current,
					row.createAccessibilityNodeInfo().isChecked());
			if (current) marked++;
		}
		assertEquals(1, marked);
	}

	@Test
	public void withNoChoiceTheSystemDefaultIsMarked() {
		SettingsActivity activity = activity();
		ViewGroup rows = languagePage(activity);
		assertTrue(mark(rows.getChildAt(0)).isChecked());
		assertFalse(mark(rows.getChildAt(1)).isChecked());
	}

	@Test
	public void tappingTheCurrentLanguageDoesNothing() {
		SettingsActivity activity = activity();
		ViewGroup rows = languagePage(activity);
		ShadowDialog.reset();
		rows.getChildAt(0).performClick();
		idle();
		assertNull(ShadowDialog.getLatestDialog());
		assertEquals("default", EarlyPrefs.language(app));
	}

	@Test
	public void cancellingTheReloadKeepsTheLanguage() {
		SettingsActivity activity = activity();
		ViewGroup rows = languagePage(activity);
		rows.getChildAt(indexOf("en-US")).performClick();
		idle();
		AlertDialog dialog = reloadDialog();
		dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		idle();
		assertEquals("default", EarlyPrefs.language(app));
		assertFalse(activity.isFinishing());
	}

	@Test
	public void anotherLanguageIsAppliedAfterTheReloadIsConfirmed() {
		SettingsActivity activity = activity();
		ViewGroup rows = languagePage(activity);
		while (shadowOf(activity).getNextStartedActivity() != null) {
			idle();
		}
		rows.getChildAt(indexOf("en-US")).performClick();
		idle();
		AlertDialog dialog = reloadDialog();
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		idle();
		assertEquals("en-US", EarlyPrefs.language(app));
		assertEquals(Locale.forLanguageTag("en-US"), Locale.getDefault());
		Intent restart = shadowOf(activity).getNextStartedActivity();
		assertNotNull(restart);
		assertEquals(ZerionApplication.ENTRY_ACTIVITY.getName(),
				restart.getComponent().getClassName());
		assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TASK
						| Intent.FLAG_ACTIVITY_NEW_TASK,
				restart.getFlags() & (Intent.FLAG_ACTIVITY_CLEAR_TASK
						| Intent.FLAG_ACTIVITY_NEW_TASK));
		assertTrue(activity.isFinishing());
	}

	private int indexOf(String tag) {
		String[] tags = app.getResources()
				.getStringArray(R.array.pref_language_values);
		for (int i = 0; i < tags.length; i++) {
			if (tags[i].equals(tag)) return i;
		}
		throw new AssertionError(tag);
	}

	private AlertDialog reloadDialog() {
		Dialog latest = ShadowDialog.getLatestDialog();
		assertTrue(latest instanceof AlertDialog);
		assertTrue(latest.isShowing());
		TextView message = latest.findViewById(android.R.id.message);
		assertEquals(app.getString(R.string.pref_language_changed),
				message.getText().toString());
		return (AlertDialog) latest;
	}

	private static String name(View row) {
		return ((TextView) row.findViewById(R.id.sp_language_name)).getText()
				.toString();
	}

	private static CompoundButton mark(View row) {
		return row.findViewById(R.id.sp_language_mark);
	}

	private static ViewGroup languagePage(SettingsActivity activity) {
		activity.openPage(new LanguageFragment());
		idle();
		Fragment page = page(activity);
		assertTrue(page instanceof LanguageFragment);
		return page.requireView().findViewById(R.id.sp_language_list);
	}

	private static Fragment page(SettingsActivity activity) {
		return activity.getSupportFragmentManager()
				.findFragmentById(R.id.fragmentContainer);
	}

	private static SettingsActivity activity() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		idle();
		return activity;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
