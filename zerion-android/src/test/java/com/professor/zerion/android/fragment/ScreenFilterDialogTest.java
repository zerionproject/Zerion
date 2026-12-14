package com.professor.zerion.android.fragment;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.api.ScreenFilterMonitor;
import com.professor.zerion.android.api.ScreenFilterMonitor.AppDetails;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
public class ScreenFilterDialogTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static AppDetails app(String name, String packageName) {
		AppDetails a = mock(AppDetails.class);
		when(a.getName()).thenReturn(name);
		when(a.getPackageName()).thenReturn(packageName);
		return a;
	}

	private static Collection<AppDetails> twoApps() {
		List<AppDetails> apps = new ArrayList<>();
		apps.add(app("Screen dimmer", "org.example.dimmer"));
		apps.add(app("Chat bubbles helper", "org.example.bubbles"));
		return apps;
	}

	private static ScreenFilterDialogFragment show(FragmentActivity host,
			Collection<AppDetails> apps, ScreenFilterMonitor monitor) {
		ScreenFilterDialogFragment f =
				ScreenFilterDialogFragment.newInstance(apps);
		f.show(host.getSupportFragmentManager(),
				ScreenFilterDialogFragment.TAG);
		host.getSupportFragmentManager().executePendingTransactions();
		shadowOf(Looper.getMainLooper()).idle();
		f.screenFilterMonitor = monitor;
		return f;
	}

	private static FragmentActivity themedHost() {
		org.robolectric.android.controller.ActivityController<Themed> c =
				Robolectric.buildActivity(Themed.class).setup();
		return c.get();
	}

	public static class Themed extends FragmentActivity {

		@Override
		protected void onCreate(android.os.Bundle state) {
			setTheme(R.style.ZerionTheme_NoActionBar);
			super.onCreate(state);
		}
	}

	@Test
	@Config(sdk = 29)
	public void theWarningNamesTheAppsAndKeepsTheAllowChoice() {
		ScreenFilterMonitor monitor = mock(ScreenFilterMonitor.class);
		ScreenFilterDialogFragment f =
				show(themedHost(), twoApps(), monitor);
		Dialog dialog = f.getDialog();
		assertNotNull(dialog);
		ViewGroup apps = dialog.findViewById(R.id.screen_filter_apps);
		assertEquals(2, apps.getChildCount());
		TextView first = apps.getChildAt(0)
				.findViewById(R.id.sy_overlay_app_name);
		assertEquals("Screen dimmer", first.getText().toString());
		assertEquals(View.VISIBLE, dialog.findViewById(
				R.id.screen_filter_apps_card).getVisibility());
		CheckBox allow = dialog.findViewById(R.id.screen_filter_checkbox);
		assertEquals(View.VISIBLE, allow.getVisibility());
		assertFalse(allow.isChecked());
		assertEquals(View.GONE, dialog.findViewById(
				R.id.screen_filter_review).getVisibility());
		TextView title = dialog.findViewById(R.id.screen_filter_title);
		assertEquals(dialog.getContext().getString(
				R.string.screen_filter_title), title.getText().toString());
	}

	@Test
	@Config(sdk = 29)
	public void continueWithoutTheBoxAllowsNothing() {
		ScreenFilterMonitor monitor = mock(ScreenFilterMonitor.class);
		ScreenFilterDialogFragment f =
				show(themedHost(), twoApps(), monitor);
		Dialog dialog = f.getDialog();
		dialog.findViewById(R.id.screen_filter_continue).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		verify(monitor, never()).allowApps(org.mockito.ArgumentMatchers
				.anyCollection());
		assertFalse(dialog.isShowing());
	}

	@Test
	@Config(sdk = 29)
	public void continueWithTheBoxAllowsExactlyTheListedApps() {
		ScreenFilterMonitor monitor = mock(ScreenFilterMonitor.class);
		ScreenFilterDialogFragment f =
				show(themedHost(), twoApps(), monitor);
		Dialog dialog = f.getDialog();
		((CheckBox) dialog.findViewById(R.id.screen_filter_checkbox))
				.setChecked(true);
		dialog.findViewById(R.id.screen_filter_continue).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		verify(monitor).allowApps(Arrays.asList("org.example.dimmer",
				"org.example.bubbles"));
		assertFalse(dialog.isShowing());
	}

	@Test
	@Config(sdk = 32)
	public void fromAndroid11TheWarningOffersTheSystemListInstead() {
		ScreenFilterMonitor monitor = mock(ScreenFilterMonitor.class);
		FragmentActivity host = themedHost();
		ScreenFilterDialogFragment f = show(host,
				new ArrayList<AppDetails>(), monitor);
		Dialog dialog = f.getDialog();
		assertEquals(View.GONE, dialog.findViewById(
				R.id.screen_filter_checkbox).getVisibility());
		assertEquals(View.GONE, dialog.findViewById(
				R.id.screen_filter_apps_card).getVisibility());
		assertEquals(View.VISIBLE, dialog.findViewById(
				R.id.screen_filter_review_hint).getVisibility());
		View review = dialog.findViewById(R.id.screen_filter_review);
		assertEquals(View.VISIBLE, review.getVisibility());
		review.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		Intent started = shadowOf(host).getNextStartedActivity();
		assertNotNull(started);
		assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
				started.getAction());
		assertFalse(dialog.isShowing());
		verify(monitor, never()).allowApps(org.mockito.ArgumentMatchers
				.anyCollection());
	}

	@Test
	@Config(sdk = 29)
	public void aHostWithoutTheAppThemeStillGetsTheStyledWarning() {
		Context plain = new ContextThemeWrapper(
				RuntimeEnvironment.getApplication(),
				androidx.appcompat.R.style.Theme_AppCompat_NoActionBar);
		assertFalse(ScreenFilterDialogFragment.hasZerionColors(plain));
		Context themed = ScreenFilterDialogFragment.themed(plain);
		assertTrue(ScreenFilterDialogFragment.hasZerionColors(themed));
		View warning = LayoutInflater.from(themed).inflate(
				R.layout.dialog_screen_filter, null, false);
		assertNotNull(warning.findViewById(R.id.screen_filter_title));
		assertFalse(warning.findViewById(R.id.screen_filter_continue)
				.getFilterTouchesWhenObscured());
	}

	@Test
	@Config(sdk = 29)
	public void aThemedHostIsUsedAsItIs() {
		FragmentActivity host = themedHost();
		assertSame(host, ScreenFilterDialogFragment.themed(host));
	}
}
