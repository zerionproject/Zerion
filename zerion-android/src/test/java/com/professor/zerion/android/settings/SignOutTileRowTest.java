package com.professor.zerion.android.settings;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SignOutTileRowTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static SecurityFragment host() {
		SettingsActivity activity = Robolectric
				.buildActivity(SettingsActivity.class).setup().get();
		SecurityFragment fragment = new SecurityFragment();
		activity.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, fragment).commitNow();
		shadowOf(Looper.getMainLooper()).idle();
		return fragment;
	}

	@Test
	public void belowAndroid13TheRowExplainsHowToAddTheTile() {
		SecurityFragment fragment = host();
		View view = fragment.requireView();
		TextView summary = view.findViewById(R.id.sz_sign_out_tile_summary);
		assertEquals(fragment.getString(R.string.sz_tile_row_summary_manual),
				summary.getText().toString());
		View row = view.findViewById(R.id.sz_sign_out_tile_card);
		assertFalse(row.isClickable());
		assertFalse(row.hasOnClickListeners());
		assertEquals(View.GONE, view.findViewById(
				R.id.sz_sign_out_tile_chevron).getVisibility());
	}
}
