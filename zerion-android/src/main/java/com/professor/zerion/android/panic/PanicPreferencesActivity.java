package com.professor.zerion.android.panic;

import android.os.Bundle;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;

public class PanicPreferencesActivity extends ZerionActivity {

	@Override
	public void onCreate(Bundle bundle) {
		super.onCreate(bundle);

		setContentView(R.layout.activity_panic_preferences);
		setTitle(R.string.panic_setting_title);
		findViewById(R.id.st_header_back)
				.setOnClickListener(v -> onBackPressed());
	}

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
	}
}
