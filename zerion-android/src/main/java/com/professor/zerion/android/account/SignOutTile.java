package com.professor.zerion.android.account;

import android.content.ComponentName;
import android.content.Context;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.professor.zerion.android.AndroidComponent;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.ProcessRole;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.ZerionService;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.lifecycle.LifecycleManager.LifecycleState;

import javax.annotation.Nullable;

@NotNullByDefault
public final class SignOutTile {

	private SignOutTile() {
	}

	public static ComponentName component(Context context) {
		return new ComponentName(context.getApplicationContext(),
				SignOutTileService.class);
	}

	static int state(boolean signedIn) {
		return signedIn ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE;
	}

	static boolean signedIn(Context context) {
		if (!ProcessRole.isMain(context)) return false;
		if (AppModule.isSecureStorageFailed(context)) return false;
		if (ZerionService.isExitPending()) return false;
		AndroidComponent app = running(context);
		if (app == null) return false;
		return signedIn(app.accountManager().hasDatabaseKey(),
				app.lifecycleManager().getLifecycleState());
	}

	static boolean signedIn(boolean hasDatabaseKey, LifecycleState state) {
		return hasDatabaseKey && !ZerionService.isSpent(state);
	}

	static void signOut(Context context) {
		if (!signedIn(context)) return;
		AndroidComponent app = running(context);
		if (app != null) app.lockManager().signOutNow();
	}

	static void refresh(Context context) {
		try {
			TileService.requestListeningState(context, component(context));
		} catch (RuntimeException ignored) {
		}
	}

	@Nullable
	private static AndroidComponent running(Context context) {
		Context app = context.getApplicationContext();
		if (!(app instanceof ZerionApplication)) return null;
		return ((ZerionApplication) app).getApplicationComponent();
	}
}
