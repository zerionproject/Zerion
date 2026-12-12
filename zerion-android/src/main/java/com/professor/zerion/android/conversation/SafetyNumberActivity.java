package com.professor.zerion.android.conversation;

import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.contact.identity.ContactSafetyNumber;
import com.professor.zerion.android.contact.identity.IdentityDisplay;
import com.professor.zerion.android.util.ConfirmSheet;
import com.professor.zerion.android.util.Haptics;
import com.professor.zerion.android.util.SecureClipboard;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.zerionproject.app.api.identity.AuthorInfo;
import org.zerionproject.core.api.contact.ContactId;

import javax.inject.Inject;

import static com.professor.zerion.android.conversation.ConversationActivity.CONTACT_ID;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class SafetyNumberActivity extends ZerionActivity {

	static final float DIGITS_SP = 22f;

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private ConversationViewModel viewModel;
	private TextView safetyNumberValue;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
		viewModel = new ViewModelProvider(this, viewModelFactory)
				.get(ConversationViewModel.class);
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);

		Intent i = getIntent();
		int id = i.getIntExtra(CONTACT_ID, -1);
		if (id == -1) throw new IllegalStateException("Contact ID required");
		viewModel.setContactId(new ContactId(id));

		setContentView(R.layout.activity_safety_number);

		Toolbar toolbar = findViewById(R.id.toolbar);
		setSupportActionBar(toolbar);
		if (getSupportActionBar() != null) {
			getSupportActionBar().setDisplayHomeAsUpEnabled(true);
		}

		TextView label = findViewById(R.id.safety_number_label);
		TextView title = findViewById(R.id.compare_title);
		safetyNumberValue = findViewById(R.id.safety_number_value);
		LinearLayout mine = findViewById(R.id.my_fingerprint_rows);
		LinearLayout theirs = findViewById(R.id.their_fingerprint_rows);
		MaterialButton copy = findViewById(R.id.copy_safety_number_button);
		MaterialButton markVerified = findViewById(R.id.mark_verified_button);
		View verifiedPill = findViewById(R.id.verified_pill);
		markVerified.setOnClickListener(v -> confirmMarkVerified());
		safetyNumberValue.addOnLayoutChangeListener((v, l, t, r, b, ol, ot,
				or, ob) -> {
			if (r - l != or - ol) fitDigits(safetyNumberValue);
		});

		viewModel.getContactDisplayName().observe(this, name -> {
			if (name != null) {
				title.setText(getString(R.string.identity_compare_with, name));
			}
		});

		viewModel.getContactItem().observe(this, contactItem -> {
			boolean verified = contactItem != null
					&& contactItem.getAuthorInfo().getStatus()
					== AuthorInfo.Status.VERIFIED;
			verifiedPill.setVisibility(verified ? View.VISIBLE : View.GONE);
			markVerified.setVisibility(contactItem != null && !verified
					? View.VISIBLE : View.GONE);
		});

		viewModel.getIdentityKeys().observeEvent(this, keys -> {
			if (keys == null) return;
			String safety = ContactSafetyNumber.forKeys(keys.localSigningPub,
					keys.localMlDsaPub, keys.remoteSigningPub,
					keys.remoteMlDsaPub);
			int version = ContactSafetyNumber.versionFor(keys.localMlDsaPub,
					keys.remoteMlDsaPub);
			label.setText(getString(
					R.string.identity_safety_number_version_label, version));
			safetyNumberValue.setText(twoGroupsPerLine(safety));
			safetyNumberValue.setContentDescription(safety);
			fitDigits(safetyNumberValue);
			showFingerprints(mine, IdentityDisplay.own(keys.localSigningPub,
					keys.localMlDsaPub));
			showFingerprints(theirs, IdentityDisplay.own(
					keys.remoteSigningPub, keys.remoteMlDsaPub));
			copy.setOnClickListener(v -> {
				Haptics.tap(v);
				SecureClipboard.copy(this,
						getString(R.string.identity_section_title), safety);
				Toast.makeText(this, R.string.identity_copied,
						Toast.LENGTH_SHORT).show();
			});
		});
		viewModel.loadIdentityKeys();
	}

	@Override
	public boolean onSupportNavigateUp() {
		onBackPressed();
		return true;
	}

	private void showFingerprints(LinearLayout rows, IdentityDisplay.Own own) {
		rows.removeAllViews();
		addFingerprint(rows, R.string.identity_fingerprint_hybrid_format,
				own.hybrid);
		addFingerprint(rows, R.string.identity_fingerprint_classical_format,
				own.classical);
	}

	private void addFingerprint(LinearLayout rows, int format,
			@Nullable String fingerprint) {
		if (fingerprint == null || fingerprint.isEmpty()) return;
		View row = LayoutInflater.from(this).inflate(
				R.layout.list_item_fingerprint, rows, false);
		((TextView) row.findViewById(R.id.fingerprint_label)).setText(
				IdentityDisplay.label(getString(format)));
		TextView value = row.findViewById(R.id.fingerprint_value);
		value.setText(IdentityDisplay.wrapped(fingerprint));
		value.setContentDescription(fingerprint);
		rows.addView(row);
	}

	private void confirmMarkVerified() {
		new ConfirmSheet(this)
				.icon(R.drawable.logo, false)
				.title(getString(R.string.identity_mark_verified_title))
				.message(getString(R.string.identity_mark_verified_message))
				.primary(R.string.identity_mark_verified_confirm,
						viewModel::markContactVerified)
				.secondary(R.string.identity_numbers_differ,
						this::explainDifferentNumbers)
				.show();
	}

	private void explainDifferentNumbers() {
		new ConfirmSheet(this)
				.icon(R.drawable.ic_warning, true)
				.title(getString(R.string.identity_numbers_differ_title))
				.message(getString(R.string.identity_numbers_differ_message))
				.secondary(R.string.ok, null)
				.show();
	}

	static String twoGroupsPerLine(@Nullable String single) {
		if (single == null || single.isEmpty()) return "";
		String[] groups = single.split(" ");
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < groups.length; i++) {
			if (i > 0 && i % 2 == 0) sb.append('\n');
			else if (i > 0) sb.append("   ");
			sb.append(groups[i]);
		}
		return sb.toString();
	}

	static void fitDigits(TextView v) {
		int width = v.getWidth() - v.getPaddingLeft() - v.getPaddingRight();
		if (width <= 0) return;
		v.setTextSize(TypedValue.COMPLEX_UNIT_SP, DIGITS_SP);
		float widest = 0f;
		for (String line : v.getText().toString().split("\n")) {
			widest = Math.max(widest, v.getPaint().measureText(line));
		}
		if (widest > width) {
			v.setTextSize(TypedValue.COMPLEX_UNIT_PX,
					v.getTextSize() * width / widest * 0.98f);
		}
	}
}
