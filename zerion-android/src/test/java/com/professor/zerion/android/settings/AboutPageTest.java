package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.BuildConfig;
import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.widget.DonationDialogFragment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class AboutPageTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void thePageShowsTheVersionsAndTheLicence() {
		AboutFragment page = host();
		assertEquals(BuildConfig.VERSION_NAME,
				text(page, R.id.st_about_hero_version));
		assertEquals(page.getString(R.string.zerion_version,
				BuildConfig.VERSION_NAME), text(page, R.id.zerion_version));
		assertEquals(page.getString(R.string.tor_version,
				BuildConfig.TorVersion), text(page, R.id.TorVersion));
		assertEquals("zerion.chat", text(page, R.id.st_about_website_url));
		assertEquals("ZERION", text(page, R.id.st_about_wordmark));
		assertEquals("Privacy is a right, not a privilege.",
				text(page, R.id.st_about_motto));
		assertEquals("zerion.chat/donate.html",
				text(page, R.id.st_about_donate_url));
	}

	@Test
	public void everyLinkRowCopiesItsAddressAndOpensNothing() {
		AboutFragment page = host();
		forgetStartedActivities(page);
		assertEquals(SettingsLinks.WEBSITE,
				copiedBy(page, R.id.zerion_website));
		assertEquals(SettingsLinks.SOURCE_CODE,
				copiedBy(page, R.id.zerion_source_code));
		assertEquals(SettingsLinks.PRIVACY_POLICY,
				copiedBy(page, R.id.zerion_privacy_policy));
		assertEquals(page.getString(
						R.string.zerion_url_copied_open_in_tor_browser),
				ShadowToast.getTextOfLatestToast());
		assertNull(shadowOf(page.requireActivity())
				.getNextStartedActivity());
	}

	@Test
	public void responsibleDisclosureOffersTheReportFormAndTheAddress() {
		AboutFragment page = host();
		ViewGroup rows = disclosureRows(page);
		assertEquals(2, rows.getChildCount());
		rows.getChildAt(0).performClick();
		idle();
		assertEquals(SettingsLinks.REPORT_FORM, clipboard(page));

		rows = disclosureRows(page);
		rows.getChildAt(1).performClick();
		idle();
		assertEquals(SettingsLinks.REPORT_EMAIL, clipboard(page));
		assertEquals(page.getString(R.string.st_about_email_copied),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void theSupportCardCopiesTheDonationLink() {
		AboutFragment page = host();
		assertEquals(DonationDialogFragment.DONATION_URL,
				copiedBy(page, R.id.st_about_donate_copy));
		assertEquals(page.getString(R.string.donation_link_copied),
				ShadowToast.getTextOfLatestToast());
		assertTrue(page.requireView()
				.findViewById(R.id.st_about_donate_open).isClickable());
	}

	private static void forgetStartedActivities(AboutFragment page) {
		while (shadowOf(page.requireActivity()).getNextStartedActivity()
				!= null) {
			idle();
		}
	}

	private static ViewGroup disclosureRows(AboutFragment page) {
		ShadowDialog.reset();
		page.requireView().findViewById(R.id.st_about_disclosure)
				.performClick();
		idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		assertTrue(sheet.isShowing());
		return sheet.findViewById(R.id.sheetRows);
	}

	private static String copiedBy(AboutFragment page, int id) {
		View row = page.requireView().findViewById(id);
		assertNotNull(row);
		row.performClick();
		idle();
		return clipboard(page);
	}

	private static String clipboard(AboutFragment page) {
		ClipboardManager clipboard = (ClipboardManager) page.requireContext()
				.getSystemService(Context.CLIPBOARD_SERVICE);
		return clipboard.getPrimaryClip().getItemAt(0).getText().toString();
	}

	private static String text(AboutFragment page, int id) {
		TextView view = page.requireView().findViewById(id);
		return view.getText().toString();
	}

	private static AboutFragment host() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		AboutFragment page = new AboutFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, page).commitNow();
		idle();
		return page;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
