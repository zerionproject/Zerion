package com.professor.zerion.android.account;

import android.content.Context;
import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.professor.zerion.R;
import com.professor.zerion.android.Localizer;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class SignOutTileService extends TileService {

	@Override
	protected void attachBaseContext(Context base) {
		super.attachBaseContext(
				Localizer.getInstance().applyLocaleToContext(base));
	}

	@Override
	public void onTileAdded() {
		show(isSignedIn());
	}

	@Override
	public void onStartListening() {
		show(isSignedIn());
	}

	@Override
	public void onClick() {
		if (isSignedIn()) signOut();
		show(false);
	}

	boolean isSignedIn() {
		return SignOutTile.signedIn(this);
	}

	void signOut() {
		SignOutTile.signOut(this);
	}

	private void show(boolean signedIn) {
		Tile tile = getQsTile();
		if (tile == null) return;
		String label = getString(R.string.sz_tile_label);
		tile.setLabel(label);
		tile.setContentDescription(label);
		tile.setIcon(Icon.createWithResource(this,
				R.drawable.sz_ic_tile_sign_out));
		tile.setState(SignOutTile.state(signedIn));
		tile.updateTile();
	}
}
