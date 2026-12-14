package com.professor.zerion.android.settings;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.conversation.ConversationActivity;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.zerionproject.core.api.contact.ContactId;

import java.util.List;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class RenewalWaitingFragment extends Fragment {

	@Nullable
	private TextView header;
	@Nullable
	private LinearLayout list;

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_sy_renewal_waiting,
				container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		header = view.findViewById(R.id.renewal_waiting_header);
		list = view.findViewById(R.id.renewal_waiting_list);
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		header = null;
		list = null;
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.sy_renewal_title);
		RenewalWaitSource source = new ViewModelProvider(requireActivity())
				.get(RenewalWaitSource.class);
		boolean loading = source.load(rows -> {
			android.app.Activity activity = getActivity();
			if (activity == null) return;
			activity.runOnUiThread(() -> show(rows));
		});
		if (!loading) close();
	}

	private void close() {
		FragmentManager fm = getParentFragmentManager();
		if (!fm.isStateSaved()) fm.popBackStack();
	}

	static String initial(String name) {
		String trimmed = name.trim();
		if (trimmed.isEmpty()) return "";
		int end = trimmed.offsetByCodePoints(0, 1);
		return trimmed.substring(0, end).toUpperCase(
				java.util.Locale.getDefault());
	}

	void show(List<RenewalWaitList.Row> rows) {
		if (header == null || list == null || !isAdded()) return;
		if (rows.isEmpty()) {
			close();
			return;
		}
		int waiting = rows.size();
		header.setText(getResources().getQuantityString(
				R.plurals.sy_renewal_waiting_on, waiting, waiting));
		list.removeAllViews();
		LayoutInflater inflater = LayoutInflater.from(requireContext());
		long now = System.currentTimeMillis();
		for (RenewalWaitList.Row row : rows) {
			View v = inflater.inflate(R.layout.item_renewal_waiting, list,
					false);
			((TextView) v.findViewById(R.id.renewal_waiting_avatar))
					.setText(initial(row.name));
			((TextView) v.findViewById(R.id.renewal_waiting_name))
					.setText(row.name);
			((TextView) v.findViewById(R.id.renewal_waiting_seen))
					.setText(RenewalWaitList.lastSeen(getResources(),
							row.lastConnectedAgoMs, now));
			v.setOnClickListener(x -> openChat(row.contactId));
			list.addView(v);
		}
	}

	private void openChat(ContactId c) {
		Intent i = new Intent(requireContext(), ConversationActivity.class);
		i.putExtra(ConversationActivity.CONTACT_ID, c.getInt());
		startActivity(i);
	}
}
