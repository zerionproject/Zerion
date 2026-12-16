package com.professor.zerion.android.grouptr;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;

import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;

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
	private GroupTimerChips timerChips;
	private MaterialSwitch screenshotSwitch;
	private MaterialButton createButton;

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
		GroupNameInput.limitGroupName(nameInput);
		GroupNameInput.limitAlias(nicknameInput);
		View nicknameLayout = findViewById(R.id.nicknameLayout);
		incognito = new GroupTrIncognitoPicker(
				findViewById(R.id.incognitoBlock), new SecureRandom());
		incognito.setOnCheckedChangeListener(() -> {
			boolean on = incognito.isChecked();
			nicknameLayout.setEnabled(!on);
			nicknameInput.setEnabled(!on);
		});
		timerChips = new GroupTimerChips(
				findViewById(R.id.disappearingChips));
		screenshotSwitch = findViewById(R.id.screenshotSwitch);
		createButton = findViewById(R.id.createButton);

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

		screenshotSwitch.setOnCheckedChangeListener((b, checked) ->
				securityManager.applyScreenshotProtection(this,
						forceScreenshotProtection()));

		createButton.setOnClickListener(v -> onCreateTapped());
	}

	private void onCreateTapped() {
		String name = nameInput.getText() == null ? "" :
				nameInput.getText().toString().trim();
		if (name.isEmpty()) return;
		String nickname = nicknameInput.getText() == null ? "" :
				nicknameInput.getText().toString().trim();
		String incognitoName = incognito.chosenName();
		TextInputLayout nameLayout = findViewById(R.id.groupNameLayout);
		TextInputLayout nicknameLayout = findViewById(R.id.nicknameLayout);
		int nameProblem = GroupNameInput.groupNameProblem(name);
		nameLayout.setError(nameProblem == 0 ? null : getString(nameProblem));
		int aliasProblem = incognitoName == null
				? GroupNameInput.aliasProblem(nickname) : 0;
		nicknameLayout.setError(aliasProblem == 0 ? null
				: getString(aliasProblem));
		if (nameProblem != 0 || aliasProblem != 0) return;
		createButton.setEnabled(false);
		boolean screenshotBlock = screenshotSwitch.isChecked();
		long ttl = timerChips.getSeconds();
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
			} catch (GroupTrAuthException e) {
				runOnUiThread(() -> {
					Toast.makeText(this, GroupNameInput.refusal(e,
							R.string.grouptr_error_create),
							Toast.LENGTH_SHORT).show();
					createButton.setEnabled(true);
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
