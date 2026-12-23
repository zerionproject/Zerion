package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.decoy.DecoyConfig;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.zerionproject.core.api.account.AccountManager;

import androidx.appcompat.app.AlertDialog;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class DecoyPageTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final Context app = RuntimeEnvironment.getApplication();

	@Test
	public void aPageOpenedWithoutThePasswordAsksForItAndChangesNothing() {
		DecoyConfig.setUnlockCode(app, "1234".toCharArray());
		SettingsActivity activity = activity();
		ShadowDialog.reset();
		ShadowToast.reset();
		DecoyFragment page = new DecoyFragment();
		page.accountManager = existingAccount();
		show(activity, page);

		Dialog prompt = ShadowDialog.getLatestDialog();
		assertNotNull(prompt);
		assertTrue(prompt.isShowing());
		CompoundButton toggle = page.requireView()
				.findViewById(R.id.decoy_switch);
		View save = page.requireView().findViewById(R.id.st_decoy_save);
		TextView code = page.requireView()
				.findViewById(R.id.st_decoy_code_input);
		TextView confirm = page.requireView()
				.findViewById(R.id.st_decoy_confirm_input);
		assertFalse(toggle.isEnabled());
		assertFalse(save.isEnabled());
		assertFalse(code.isEnabled());
		assertFalse(confirm.isEnabled());

		toggle.setPressed(true);
		toggle.performClick();
		toggle.setPressed(false);
		idle();
		assertFalse(toggle.isChecked());
		assertFalse(DecoyConfig.isEnabled(app));

		code.setText("9999");
		confirm.setText("9999");
		save.performClick();
		idle();
		assertNull(ShadowToast.getLatestToast());
		assertEquals("9999", code.getText().toString());
		assertTrue(DecoyConfig.verify(app, "1234".toCharArray()));
	}

	@Test
	public void refusingThePasswordLeavesThePage() {
		SettingsActivity activity = activity();
		ShadowDialog.reset();
		DecoyFragment page = new DecoyFragment();
		page.accountManager = existingAccount();
		show(activity, page);
		AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
		assertNotNull(prompt);
		prompt.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
		idle();
		assertTrue(activity.isFinishing());
		assertFalse(DecoyConfig.isEnabled(app));
	}

	@Test
	public void thePageBlocksScreenshotsAndKeepsSaveAboveTheKeyboard() {
		((ZerionApplication) app).getApplicationComponent().uiPreferences()
				.edit()
				.putBoolean(SecurityFragment.PREF_SCREENSHOT_PROTECTION, false)
				.commit();
		SettingsActivity activity = activity();
		assertFalse(SecureDialogs.isProtected(activity.getWindow()));
		int before = activity.getWindow().getAttributes().softInputMode;

		DecoyFragment page = show(activity, DecoyFragment.unlocked());
		assertTrue(SecureDialogs.isProtected(activity.getWindow()));
		assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
				activity.getWindow().getAttributes().softInputMode
						& WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);

		activity.getSupportFragmentManager().beginTransaction().remove(page)
				.commitNow();
		idle();
		assertFalse(SecureDialogs.isProtected(activity.getWindow()));
		assertEquals(before,
				activity.getWindow().getAttributes().softInputMode);
	}

	@Test
	public void theLauncherCannotBeTurnedOnWithoutASequence() {
		SettingsActivity activity = activity();
		ShadowDialog.reset();
		DecoyFragment page = show(activity, DecoyFragment.unlocked());
		assertNull(ShadowDialog.getLatestDialog());
		CompoundButton toggle = page.requireView()
				.findViewById(R.id.decoy_switch);
		assertTrue(toggle.isEnabled());
		toggle.setPressed(true);
		toggle.performClick();
		toggle.setPressed(false);
		idle();
		assertFalse(toggle.isChecked());
		assertFalse(DecoyConfig.isEnabled(app));
		assertEquals(app.getString(R.string.decoy_set_code_required),
				ShadowToast.getTextOfLatestToast());
	}

	@Test
	public void aSequenceThatDoesNotMatchItsRepeatIsNotStored() {
		DecoyFragment page = show(activity(), DecoyFragment.unlocked());
		TextView code = page.requireView()
				.findViewById(R.id.st_decoy_code_input);
		TextView confirm = page.requireView()
				.findViewById(R.id.st_decoy_confirm_input);
		View save = page.requireView().findViewById(R.id.st_decoy_save);

		save.performClick();
		idle();
		assertEquals(app.getString(R.string.decoy_set_code_empty),
				ShadowToast.getTextOfLatestToast());

		code.setText("2468");
		confirm.setText("2469");
		save.performClick();
		idle();
		assertEquals(app.getString(R.string.decoy_set_code_mismatch),
				ShadowToast.getTextOfLatestToast());
		assertFalse(DecoyConfig.hasUnlockCode(app));
	}

	@Test
	public void aMatchingSequenceIsStoredAndThenTheLauncherTurnsOn()
			throws Exception {
		SettingsActivity activity = activity();
		DecoyFragment page = show(activity, DecoyFragment.unlocked());
		TextView code = page.requireView()
				.findViewById(R.id.st_decoy_code_input);
		TextView confirm = page.requireView()
				.findViewById(R.id.st_decoy_confirm_input);
		TextView chip = activity.findViewById(R.id.st_header_chip);
		assertEquals(app.getString(R.string.st_decoy_chip_unset),
				chip.getText().toString());

		code.setText("2468");
		confirm.setText("2468");
		page.requireView().findViewById(R.id.st_decoy_save).performClick();
		assertEquals("", code.getText().toString());
		assertEquals("", confirm.getText().toString());
		String saved = app.getString(R.string.decoy_set_code_saved);
		for (int i = 0; i < 1200
				&& !saved.equals(ShadowToast.getTextOfLatestToast()); i++) {
			Thread.sleep(50);
			idle();
		}
		assertEquals(saved, ShadowToast.getTextOfLatestToast());
		assertTrue(DecoyConfig.verify(app, "2468".toCharArray()));
		assertEquals(app.getString(R.string.st_decoy_chip_set),
				chip.getText().toString());

		CompoundButton toggle = page.requireView()
				.findViewById(R.id.decoy_switch);
		toggle.setPressed(true);
		toggle.performClick();
		toggle.setPressed(false);
		idle();
		assertTrue(toggle.isChecked());
		assertTrue(DecoyConfig.isEnabled(app));
	}

	@Test
	public void aClickWithoutATouchOnTheSwitchIsStoredToo() {
		DecoyConfig.setUnlockCode(app, "1234".toCharArray());
		DecoyConfig.setEnabled(app, false);
		DecoyFragment page = show(activity(), DecoyFragment.unlocked());
		CompoundButton toggle = page.requireView()
				.findViewById(R.id.decoy_switch);
		assertFalse(toggle.isChecked());
		assertFalse(toggle.isSaveEnabled());

		assertTrue(toggle.performAccessibilityAction(
				android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
				null));
		idle();
		assertTrue(toggle.isChecked());
		assertTrue("what the switch shows is what is stored",
				DecoyConfig.isEnabled(app));

		assertTrue(toggle.performAccessibilityAction(
				android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
				null));
		idle();
		assertFalse(toggle.isChecked());
		assertFalse(DecoyConfig.isEnabled(app));
	}

	@Test
	public void aSequenceThatCannotBeHandedOverIsNotLeftSilent() {
		DecoyFragment page = DecoyFragment.unlocked();
		java.util.concurrent.ThreadPoolExecutor stopped =
				new java.util.concurrent.ThreadPoolExecutor(0, 1, 1,
						java.util.concurrent.TimeUnit.SECONDS,
						new java.util.concurrent.SynchronousQueue<>(),
						new java.util.concurrent.ThreadPoolExecutor
								.DiscardPolicy());
		stopped.shutdown();
		page.io = stopped;
		show(activity(), page);
		TextView code = page.requireView()
				.findViewById(R.id.st_decoy_code_input);
		TextView confirm = page.requireView()
				.findViewById(R.id.st_decoy_confirm_input);
		View save = page.requireView().findViewById(R.id.st_decoy_save);
		code.setText("9753");
		confirm.setText("9753");
		ShadowToast.reset();
		save.performClick();
		idle();
		assertEquals(app.getString(R.string.security_settings_not_saved),
				ShadowToast.getTextOfLatestToast());
		assertTrue(save.isEnabled());
		assertFalse(DecoyConfig.verify(app, "9753".toCharArray()));
	}

	private static AccountManager existingAccount() {
		AccountManager account = mock(AccountManager.class);
		when(account.accountExists()).thenReturn(true);
		return account;
	}

	private static SettingsActivity activity() {
		return Robolectric.buildActivity(SettingsActivity.class).setup()
				.get();
	}

	private static DecoyFragment show(SettingsActivity activity,
			DecoyFragment page) {
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, page).commitNow();
		idle();
		return page;
	}

	private static void idle() {
		PromptWait.settle();
	}
}
