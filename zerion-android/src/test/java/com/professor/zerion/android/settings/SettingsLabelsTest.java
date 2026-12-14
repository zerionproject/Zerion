package com.professor.zerion.android.settings;

import android.content.Context;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Locale;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SettingsLabelsTest {

	private final Context ctx = RuntimeEnvironment.getApplication();

	@Test
	public void aStoredThemeIsNamedAsThePickerNamesIt() {
		assertEquals(R.string.pref_theme_dark,
				DisplayFragment.themeLabel(ctx, null));
		assertEquals(R.string.pref_theme_light, DisplayFragment.themeLabel(
				ctx, ctx.getString(R.string.pref_theme_light_value)));
		assertEquals(R.string.pref_theme_dark, DisplayFragment.themeLabel(
				ctx, ctx.getString(R.string.pref_theme_dark_value)));
		assertEquals(R.string.pref_theme_amoled, DisplayFragment.themeLabel(
				ctx, ctx.getString(R.string.pref_theme_amoled_value)));
		assertEquals(R.string.pref_theme_system, DisplayFragment.themeLabel(
				ctx, ctx.getString(R.string.pref_theme_system_value)));
	}

	@Test
	public void aProfileLetterIsTheFirstCharacterOfItsName() {
		assertEquals("A", ProfilesFragment.firstLetter("alice"));
		assertEquals("B", ProfilesFragment.firstLetter("  bob"));
		assertEquals("", ProfilesFragment.firstLetter("   "));
		String astral = new String(Character.toChars(0x1D54F)) + "yz";
		assertEquals(new String(Character.toChars(0x1D54F)),
				ProfilesFragment.firstLetter(astral));
	}

	@Test
	public void anAddressIsShownWithoutItsScheme() {
		assertEquals("zerion.chat", SettingsLinks.shown(SettingsLinks.WEBSITE));
		assertEquals("zerion.chat", SettingsLinks.shown("https://zerion.chat/"));
		assertEquals("github.com/zerionproject",
				SettingsLinks.shown(SettingsLinks.SOURCE_CODE));
		assertEquals("plain", SettingsLinks.shown("plain"));
	}

	@Test
	public void theSecurityReviewsTextClaimsNoVerdict() {
		String text = (ctx.getString(R.string.st_security_reviews_title) + " "
				+ ctx.getString(R.string.st_security_reviews_summary))
				.toLowerCase(Locale.ROOT);
		for (String word : new String[] {"passed", "certified", "approved",
				"guarantee", "secure by"}) {
			assertFalse(word, text.contains(word));
		}
	}
}
