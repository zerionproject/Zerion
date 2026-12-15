package com.professor.zerion.android.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioButton;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.EarlyPrefs;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.fragment.app.Fragment;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class LanguageFragment extends Fragment {

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.sp_fragment_language, container,
				false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		ViewGroup rows = view.findViewById(R.id.sp_language_list);
		LanguageList list = LanguageList.load(requireContext());
		String current = EarlyPrefs.language(requireContext());
		int selected = list.indexOf(current);
		LayoutInflater inflater = LayoutInflater.from(requireContext());
		for (int i = 0; i < list.tags.length; i++) {
			View row = inflater.inflate(R.layout.sp_item_language, rows,
					false);
			TextView name = row.findViewById(R.id.sp_language_name);
			RadioButton mark = row.findViewById(R.id.sp_language_mark);
			name.setText(list.names[i]);
			row.setSelected(i == selected);
			mark.setChecked(i == selected);
			String tag = list.tags[i];
			row.setOnClickListener(v -> {
				if (!tag.equals(EarlyPrefs.language(requireContext()))) {
					confirm(tag);
				}
			});
			ViewCompat.setAccessibilityDelegate(row,
					new AccessibilityDelegateCompat() {
						@Override
						public void onInitializeAccessibilityNodeInfo(
								View host, AccessibilityNodeInfoCompat info) {
							super.onInitializeAccessibilityNodeInfo(host,
									info);
							info.setClassName(RadioButton.class.getName());
							info.setCheckable(true);
							info.setChecked(host.isSelected());
						}
					});
			rows.addView(row);
		}
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.pref_language_title);
	}

	private void confirm(String newLanguage) {
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.pref_language_title)
				.setMessage(R.string.pref_language_changed)
				.setPositiveButton(android.R.string.ok, (d, i) -> {
					if (isAdded()) {
						LanguageList.apply(requireActivity(), newLanguage);
					}
				})
				.setNegativeButton(R.string.cancel, null)
				.setCancelable(false)
				.show();
	}
}
