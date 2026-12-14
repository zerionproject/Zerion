package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import androidx.fragment.app.FragmentActivity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class BackupSuccessDialogTest {

	private static FragmentActivity host() {
		FragmentActivity host = Robolectric.buildActivity(
				FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		return host;
	}

	private static String allText(View v) {
		StringBuilder out = new StringBuilder();
		collect(v, out);
		return out.toString();
	}

	private static void collect(View v, StringBuilder out) {
		if (v.getVisibility() != View.VISIBLE) return;
		if (v instanceof TextView) {
			out.append(((TextView) v).getText()).append('\n');
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				collect(g.getChildAt(i), out);
			}
		}
	}

	private static String shown(Dialog dialog) {
		dialog.show();
		shadowOf(Looper.getMainLooper()).idle();
		return allText(dialog.getWindow().getDecorView());
	}

	@Test
	public void theSavedScreenKeepsBothWarningsAndSaysTheVaultIsNotInside() {
		FragmentActivity host = host();
		Dialog dialog = BackupSuccessDialog.backupSaved(host,
				new BackupFileInfo("backup.bin", 2_048));
		String text = shown(dialog);
		assertTrue(text.contains(
				host.getString(R.string.backup_export_success_title)));
		assertTrue(text.contains(
				host.getString(R.string.sy_backup_saved_delete_body)));
		assertTrue(text.contains(
				host.getString(R.string.sy_backup_saved_restore_title)));
		assertTrue(text.contains(
				host.getString(R.string.sy_backup_saved_restore_body)));
		assertTrue(text.contains("24 hours"));
		assertTrue(text.contains(
				host.getString(R.string.sy_backup_saved_vault_body)));
		assertTrue(text.contains("backup.bin"));
	}

	@Test
	public void theSplitWarningsSayWhatTheOldPopUpSaid() {
		FragmentActivity host = host();
		String now = host.getString(R.string.sy_backup_saved_delete_body)
				+ host.getString(R.string.sy_backup_saved_restore_body)
				+ host.getString(R.string.sy_backup_saved_vault_body);
		for (String part : new String[] {
				"not your Vault entries",
				"protected only by your passphrase",
				"delete the file once you have moved your account",
				"keeps them unchanged for 24 hours",
				"until you add each other again"}) {
			assertTrue(part, now.contains(part));
		}
	}

	@Test
	public void theSavedScreenBlocksScreenshotsAndNeedsDone() {
		FragmentActivity host = host();
		Dialog dialog = BackupSuccessDialog.backupSaved(host, null);
		shown(dialog);
		int flags = dialog.getWindow().getAttributes().flags;
		assertTrue((flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
		assertEquals(View.GONE,
				dialog.findViewById(R.id.sy_success_file).getVisibility());
		dialog.onBackPressed();
		assertTrue(dialog.isShowing());
		dialog.findViewById(R.id.sy_success_done).performClick();
		assertFalse(dialog.isShowing());
	}

	@Test
	public void doneOnTheMovedScreenRunsTheSignOutOnce() {
		FragmentActivity host = host();
		int[] signedOut = {0};
		Dialog dialog = BackupSuccessDialog.accountMoved(host,
				() -> signedOut[0]++);
		String text = shown(dialog);
		assertTrue(text.contains(
				host.getString(R.string.transfer_moved_title)));
		assertTrue(text.contains(
				host.getString(R.string.sy_transfer_moved_message)));
		assertTrue(text.contains(
				host.getString(R.string.sy_transfer_vault_stays_body)));
		assertEquals(0, signedOut[0]);
		dialog.onBackPressed();
		assertTrue(dialog.isShowing());
		assertEquals(0, signedOut[0]);
		dialog.findViewById(R.id.sy_success_done).performClick();
		assertEquals(1, signedOut[0]);
		assertFalse(dialog.isShowing());
		int flags = dialog.getWindow().getAttributes().flags;
		assertTrue((flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
	}

	@Test
	public void theFileCardSaysOnlyWhatIsKnown() {
		FragmentActivity host = host();
		BackupFileInfo unknown = new BackupFileInfo(null,
				BackupFileInfo.UNKNOWN_SIZE);
		assertEquals(host.getString(R.string.sy_backup_file_fallback),
				unknown.title(host));
		assertEquals(host.getString(R.string.sy_backup_file_encrypted),
				unknown.details(host));
		BackupFileInfo known = new BackupFileInfo(" backup.bin ", 3_000_000);
		assertEquals("backup.bin", known.title(host));
		String details = known.details(host);
		assertTrue(details, details.startsWith(
				host.getString(R.string.sy_backup_file_encrypted)));
		assertTrue(details, details.length() > host.getString(
				R.string.sy_backup_file_encrypted).length());
	}
}
