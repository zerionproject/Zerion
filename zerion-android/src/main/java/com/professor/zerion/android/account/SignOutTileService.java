package com.professor.zerion.android.account;

import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class SignOutTileService extends TileService {

	@Override
	public void onTileAdded() {
		show();
	}

	@Override
	public void onStartListening() {
		show();
	}

	@Override
	public void onClick() {
		if (SignOutTile.signedIn(this)) SignOutTile.requestExit(this);
		show();
	}

	private void show() {
		Tile tile = getQsTile();
		if (tile == null) return;
		String label = getString(R.string.sign_out_button);
		tile.setLabel(label);
		tile.setContentDescription(label);
		tile.setIcon(Icon.createWithResource(this,
				R.drawable.sz_ic_tile_sign_out));
		tile.setState(SignOutTile.state(SignOutTile.signedIn(this)));
		tile.updateTile();
	}
}
