package com.professor.zerion.android.contact.add.remote;

import com.professor.zerion.android.util.SenderText;
import android.content.Context;
import android.content.DialogInterface.OnClickListener;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.zerionproject.core.api.UnsupportedVersionException;
import org.zerionproject.core.api.contact.PendingContact;
import org.zerionproject.core.api.db.ContactExistsException;
import org.zerionproject.core.api.db.PendingContactExistsException;
import org.zerionproject.core.api.identity.Author;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.view.ZerionButton;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModelProvider;

import static android.widget.Toast.LENGTH_LONG;
import static java.util.Objects.requireNonNull;
import static org.zerionproject.core.api.identity.AuthorConstants.MAX_AUTHOR_NAME_LENGTH;
import static org.zerionproject.core.util.StringUtils.utf8IsTooLong;
import static com.professor.zerion.android.util.UiUtils.getDialogIcon;
import static com.professor.zerion.android.util.UiUtils.hideViewOnSmallScreen;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class NicknameFragment extends BaseFragment {

	private static final String TAG = NicknameFragment.class.getName();
	private static final String SAVED_LINK = "savedLink";

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private AddContactViewModel viewModel;

	private TextInputLayout contactNameLayout;
	private TextInputEditText contactNameInput;
	private ZerionButton addButton;

	@Override
	public String getUniqueTag() {
		return TAG;
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(AddContactViewModel.class);
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		if (savedInstanceState != null) {
			String savedLink = savedInstanceState.getString(SAVED_LINK);
			if (savedLink != null) viewModel.setRemoteHandshakeLink(savedLink);
		}
	}

	@Nullable
	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		View v = inflater.inflate(R.layout.fragment_nickname,
				container, false);

		contactNameLayout = v.findViewById(R.id.contactNameLayout);
		contactNameInput = v.findViewById(R.id.contactNameInput);

		addButton = v.findViewById(R.id.addButton);
		addButton.setOnClickListener(view -> onAddButtonClicked());

		return v;
	}

	@Override
	public void onStart() {
		super.onStart();
		hideViewOnSmallScreen(requireView().findViewById(R.id.imageView));
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putString(SAVED_LINK, viewModel.getRemoteHandshakeLink());
	}

	@Nullable
	private String getNicknameOrNull() {
		Editable text = contactNameInput.getText();
		if (text == null || text.toString().trim().isEmpty()) {
			contactNameLayout.setError(getString(R.string.nickname_missing));
			contactNameInput.requestFocus();
			return null;
		}
		String name = text.toString().trim();

		name = stripControlCharacters(name);
		if (name.isEmpty()) {
			contactNameLayout.setError(getString(R.string.nickname_missing));
			contactNameInput.requestFocus();
			return null;
		}
		if (utf8IsTooLong(name, MAX_AUTHOR_NAME_LENGTH)) {
			contactNameLayout.setError(getString(R.string.name_too_long));
			contactNameInput.requestFocus();
			return null;
		}
		contactNameLayout.setError(null);
		return name;
	}

	private static String stripControlCharacters(String input) {
		StringBuilder sb = new StringBuilder(input.length());
		for (int i = 0; i < input.length(); i++) {
			char c = input.charAt(i);
			int type = Character.getType(c);
			if (type == Character.CONTROL ||
				type == Character.FORMAT ||
				type == Character.SURROGATE ||
				type == Character.PRIVATE_USE ||
				c == '\u200B' || c == '\u200C' || c == '\u200D' ||
				c == '\u200E' || c == '\u200F' ||
				c == '\u202A' || c == '\u202B' || c == '\u202C' ||
				c == '\u202D' || c == '\u202E' ||
				c == '\u2066' || c == '\u2067' || c == '\u2068' ||
				c == '\u2069' || c == '\uFEFF') {
				continue;
			}
			sb.append(c);
		}
		return sb.toString();
	}

	private void onAddButtonClicked() {
		String name = getNicknameOrNull();
		if (name == null) {
			addButton.reset();
			return;
		}

		LifecycleOwner owner = getViewLifecycleOwner();
		viewModel.getAddContactResult().observe(owner, result -> {
			if (result == null) return;
			if (result.hasError())
				handleException(name, requireNonNull(result.getException()));
			else
				showPendingContactListActivity();
		});
		viewModel.addContact(name);
	}

	private void showPendingContactListActivity() {
		startActivity(com.professor.zerion.android.contact.request
				.RequestsActivity.intent(requireContext(),
						com.professor.zerion.android.contact.request
								.RequestsActivity.TAB_SENT));
		finish();
	}

	private void handleException(String name, Exception e) {
		if (e instanceof ContactExistsException) {
			ContactExistsException ce = (ContactExistsException) e;
			handleExistingContact(name, ce.getRemoteAuthor());
		} else if (e instanceof PendingContactExistsException) {
			PendingContactExistsException pe =
					(PendingContactExistsException) e;
			handleExistingPendingContact(name, pe.getPendingContact());
		} else if (e instanceof UnsupportedVersionException) {
			int stringRes = R.string.unsupported_link;
			Toast.makeText(getContext(), stringRes, LENGTH_LONG).show();
			finish();
		} else if (e instanceof org.zerionproject.core.api.contact
				.OwnLinkChangedException) {
			Toast.makeText(getContext(), R.string.own_link_changed,
					LENGTH_LONG).show();
			finish();
		} else {
			int stringRes = R.string.adding_contact_error;
			Toast.makeText(getContext(), stringRes, LENGTH_LONG).show();
			finish();
		}
	}

	private void handleExistingContact(String name, Author existing) {
		OnClickListener listener = (d, w) -> {
			d.dismiss();
			viewModel.setReAddExisting(true);
			viewModel.setRemoteHandshakeLink(requireNonNull(
					viewModel.getLastRemoteHandshakeLink()));
			Toast.makeText(getContext(), R.string.contact_readd_started,
					LENGTH_LONG).show();
			viewModel.addContact(name);
		};
		showSameLinkDialog(existing.getName(), name,
				R.string.duplicate_link_dialog_text_1_contact, listener);
	}

	private void handleExistingPendingContact(String name, PendingContact p) {
		OnClickListener listener = (d, w) -> {
			viewModel.updatePendingContact(name, p);
			Toast.makeText(getContext(), R.string.pending_contact_updated_toast,
					LENGTH_LONG).show();
			d.dismiss();
			showPendingContactListActivity();
		};
		showSameLinkDialog(p.getAlias(), name,
				R.string.duplicate_link_dialog_text_1, listener);
	}

	private void showSameLinkDialog(String rawName1, String rawName2,
			@StringRes int existsRes, OnClickListener samePersonListener) {
		String name1 = SenderText.isolatedName(rawName1);
		String name2 = SenderText.isolatedName(rawName2);
		Context ctx = requireContext();
		SecureAlertDialogBuilder b = new SecureAlertDialogBuilder(ctx,
				R.style.ZerionDialogTheme_Neutral);
		b.setTitle(getString(R.string.duplicate_link_dialog_title));
		String msg = getString(existsRes, name1) + "\n\n" +
				getString(R.string.duplicate_link_dialog_text_2, name2, name1);
		b.setMessage(msg);
		b.setPositiveButton(R.string.same_person_button, samePersonListener);
		b.setNegativeButton(R.string.different_person_button, (d, w) -> {
			d.dismiss();
			showWarningDialog(name1, name2);
		});
		b.setCancelable(false);
		b.show();
	}

	private void showWarningDialog(String rawName1, String rawName2) {
		String name1 = SenderText.isolatedName(rawName1);
		String name2 = SenderText.isolatedName(rawName2);
		Context ctx = requireContext();
		SecureAlertDialogBuilder b = new SecureAlertDialogBuilder(ctx,
				R.style.ZerionDialogTheme);
		b.setIcon(getDialogIcon(ctx, R.drawable.alerts_and_states_error));
		b.setTitle(getString(R.string.duplicate_link_dialog_title));
		b.setMessage(
				getString(R.string.duplicate_link_dialog_text_3, name1, name2));
		b.setPositiveButton(R.string.ok, (d, w) -> {
			d.dismiss();
			finish();
		});
		b.setCancelable(false);
		b.show();
	}

}
