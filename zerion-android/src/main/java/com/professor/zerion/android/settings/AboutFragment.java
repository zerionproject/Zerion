package com.professor.zerion.android.settings;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.professor.zerion.BuildConfig;
import com.professor.zerion.R;
import com.professor.zerion.android.util.ActionSheet;
import com.professor.zerion.android.util.BrowserGuard;
import com.professor.zerion.android.util.SecureClipboard;
import com.professor.zerion.android.widget.DonationDialogFragment;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class AboutFragment extends Fragment {

	final static String TAG = AboutFragment.class.getName();

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_about, container,
				false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		TextView heroVersion = view.findViewById(R.id.st_about_hero_version);
		heroVersion.setText(BuildConfig.VERSION_NAME);
		TextView zerionVersion = view.findViewById(R.id.zerion_version);
		zerionVersion.setText(
				getString(R.string.zerion_version, BuildConfig.VERSION_NAME));
		TextView torVersion = view.findViewById(R.id.TorVersion);
		torVersion.setText(
				getString(R.string.tor_version, BuildConfig.TorVersion));
		link(view, R.id.zerion_website, R.id.st_about_website_url,
				SettingsLinks.WEBSITE);
		link(view, R.id.zerion_source_code, R.id.st_about_source_url,
				SettingsLinks.SOURCE_CODE);
		link(view, R.id.zerion_privacy_policy, R.id.st_about_privacy_url,
				SettingsLinks.PRIVACY_POLICY);
		view.findViewById(R.id.st_about_reviews).setOnClickListener(v ->
				SettingsLinks.copyForTorBrowser(requireContext(),
						SettingsLinks.SECURITY_REVIEWS));
		view.findViewById(R.id.st_about_disclosure).setOnClickListener(v ->
				showDisclosureOptions());
		view.findViewById(R.id.st_about_donate_copy).setOnClickListener(v ->
				copyDonationLink());
		view.findViewById(R.id.st_about_donate_open).setOnClickListener(v ->
				BrowserGuard.openUrl(requireContext(),
						DonationDialogFragment.DONATION_URL));
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.about_title);
	}

	private void link(View root, int rowId, int addressId, String url) {
		TextView address = root.findViewById(addressId);
		address.setText(SettingsLinks.shown(url));
		root.findViewById(rowId).setOnClickListener(v ->
				SettingsLinks.copyForTorBrowser(requireContext(), url));
	}

	private void showDisclosureOptions() {
		Context ctx = requireContext();
		new ActionSheet(ctx)
				.title(getString(R.string.st_about_disclosure_title))
				.subtitle(getString(R.string.st_about_disclosure_summary))
				.action(R.drawable.ic_link,
						R.string.st_about_disclosure_copy_form, () ->
						SettingsLinks.copyForTorBrowser(ctx,
								SettingsLinks.REPORT_FORM))
				.action(R.drawable.ic_copy,
						R.string.st_about_disclosure_copy_email,
						() -> copyReportEmail(ctx))
				.show();
	}

	private void copyReportEmail(Context ctx) {
		SecureClipboard.copy(ctx,
				getString(R.string.st_about_disclosure_copy_email),
				SettingsLinks.REPORT_EMAIL);
		Toast.makeText(ctx, R.string.st_about_email_copied,
				Toast.LENGTH_SHORT).show();
	}

	private void copyDonationLink() {
		Context ctx = requireContext();
		SecureClipboard.copy(ctx, getString(R.string.donation_url_label),
				DonationDialogFragment.DONATION_URL);
		Toast.makeText(ctx, R.string.donation_link_copied,
				Toast.LENGTH_SHORT).show();
	}
}
