package com.professor.zerion.android.torstart;

import android.content.Intent;

import com.professor.zerion.android.navdrawer.ConnectionChip;
import com.professor.zerion.android.navdrawer.NetworkStatusActivity;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

import androidx.annotation.UiThread;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

@NotNullByDefault
public final class TorStartScreen {

	private TorStartScreen() {
	}

	public static void markNewAccount() {
		TorStartRules.markNewAccount();
	}

	@UiThread
	public static boolean showAfterNewAccount(FragmentActivity activity,
			@Nullable ConnectionChip.State chip) {
		if (!TorStartRules.showsAfterNewAccount(
				TorStartRules.takeNewAccount(), chip)) {
			return false;
		}
		return show(activity.getSupportFragmentManager());
	}

	@UiThread
	public static void openFromHome(FragmentActivity activity,
			@Nullable ConnectionChip.State chip) {
		if (TorStartRules.opensFromHome(chip)
				&& show(activity.getSupportFragmentManager())) {
			return;
		}
		activity.startActivity(new Intent(activity,
				NetworkStatusActivity.class));
	}

	static boolean show(FragmentManager fm) {
		if (fm.isStateSaved()) return false;
		if (fm.findFragmentByTag(TorStartDialog.TAG) != null) return true;
		new TorStartDialog().show(fm, TorStartDialog.TAG);
		return true;
	}
}
