package com.professor.zerion.android.security;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;

import com.professor.zerion.R;

import javax.annotation.Nullable;

public class KeystoreUnavailableActivity extends Activity {

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
		if (com.professor.zerion.android.util.AppTasks.startsAfresh(this,
				savedInstanceState != null)) {
			com.professor.zerion.android.util.AppTasks
					.finishOtherTasks(this, false);
		}
		setContentView(R.layout.hm_activity_keystore_unavailable);
		findViewById(R.id.hmKeystoreClose)
				.setOnClickListener(v -> finishAffinity());
	}

	@Override
	public void onBackPressed() {
		finishAffinity();
	}
}
