package com.professor.zerion.android.grouptr;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;
import com.professor.zerion.android.util.ActionSheet;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;

import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrState;

import android.widget.LinearLayout;
import android.widget.TextView;

import java.security.SecureRandom;
import java.util.concurrent.Executor;

import javax.inject.Inject;

public class GroupTrCreateActivity extends ZerionActivity {

	@Inject
	GroupTrManager groupTrManager;
	@Inject
	@IoExecutor
	Executor ioExecutor;

	private TextInputEditText nameInput;
	private TextInputEditText nicknameInput;
	private GroupTrIncognitoPicker incognito;
	private TextView disappearingValue;
	private MaterialSwitch screenshotSwitch;
	private MaterialButton createButton;
	private long ttlSeconds = 0L;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	protected boolean forceScreenshotProtection() {
		return screenshotSwitch != null && screenshotSwitch.isChecked();
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		setContentView(R.layout.activity_grouptr_create);

		MaterialToolbar toolbar = findViewById(R.id.toolbar);
		toolbar.setNavigationOnClickListener(v -> finish());

		nameInput = findViewById(R.id.groupNameInput);
		nicknameInput = findViewById(R.id.nicknameInput);
		View nicknameLayout = findViewById(R.id.nicknameLayout);
		incognito = new GroupTrIncognitoPicker(
				findViewById(R.id.incognitoBlock), new SecureRandom());
		incognito.setOnCheckedChangeListener(() -> {
			boolean on = incognito.isChecked();
			nicknameLayout.setEnabled(!on);
			nicknameInput.setEnabled(!on);
		});
		disappearingValue = findViewById(R.id.disappearingValue);
		screenshotSwitch = findViewById(R.id.screenshotSwitch);
		createButton = findViewById(R.id.createButton);
		LinearLayout disappearingRow = findViewById(R.id.disappearingRow);

		createButton.setEnabled(false);
		nameInput.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count,
					int after) {}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
				createButton.setEnabled(s.toString().trim().length() > 0);
			}

			@Override
			public void afterTextChanged(Editable s) {}
		});

		disappearingRow.setOnClickListener(v -> showDisappearingPicker());
		screenshotSwitch.setOnCheckedChangeListener((b, checked) ->
				securityManager.applyScreenshotProtection(this,
						forceScreenshotProtection()));

		createButton.setOnClickListener(v -> onCreateTapped());
	}

	private void showDisappearingPicker() {
		String[] labels = new String[] {
				getString(R.string.grouptr_ttl_off),
				getString(R.string.grouptr_ttl_1h),
				getString(R.string.grouptr_ttl_1day),
				getString(R.string.grouptr_ttl_7days),
				getString(R.string.grouptr_ttl_30days),
				getString(R.string.dialog_disappearing_custom)
		};
		long[] values = new long[] { 0L, 3600L, 86400L, 7 * 86400L, 30 * 86400L };
		boolean preset = false;
		ActionSheet sheet = new ActionSheet(this)
				.title(getString(R.string.grouptr_create_disappearing));
		for (int i = 0; i < values.length; i++) {
			long v = values[i];
			String label = labels[i];
			if (v == ttlSeconds) preset = true;
			sheet.option(label, v == ttlSeconds, () -> {
				ttlSeconds = v;
				disappearingValue.setText(label);
			});
		}
		sheet.option(labels[values.length], !preset,
				() -> com.professor.zerion.android.conversation
						.DisappearingTimers.showCustomPicker(this,
								ttlSeconds * 1000L, ms -> {
									ttlSeconds = ms / 1000L;
									disappearingValue.setText(
											GroupTrTimerLabels.label(this, ms));
								}));
		sheet.show();
	}

	private void onCreateTapped() {
		String name = nameInput.getText() == null ? "" :
				nameInput.getText().toString().trim();
		if (name.isEmpty()) return;
		String nickname = nicknameInput.getText() == null ? "" :
				nicknameInput.getText().toString().trim();
		String incognitoName = incognito.chosenName();
		createButton.setEnabled(false);
		boolean screenshotBlock = screenshotSwitch.isChecked();
		long ttl = ttlSeconds;
		ioExecutor.execute(() -> {
			try {
				GroupTrState s = groupTrManager.createGroup(name,
						incognitoName);
				byte[] gid = s.getGroupId();
				if (incognitoName == null && !nickname.isEmpty()) {
					groupTrManager.setStealthName(gid, nickname);
				}
				if (ttl > 0L) {
					groupTrManager.setGroupAutoDeleteTimer(gid,
							ttl * 1000L);
				}
				if (screenshotBlock) {
					groupTrManager.setLocalScreenshotBlocked(gid, true);
				}
				runOnUiThread(() -> {
					Intent i = GroupTrInviteMembersActivity.intent(this, gid);
					startActivity(i);
					finish();
				});
			} catch (Throwable t) {
				runOnUiThread(() -> {
					Toast.makeText(this, R.string.grouptr_error_create,
							Toast.LENGTH_SHORT).show();
					createButton.setEnabled(true);
				});
			}
		});
	}

	public static Intent intent(android.content.Context ctx) {
		return new Intent(ctx, GroupTrCreateActivity.class);
	}
}
