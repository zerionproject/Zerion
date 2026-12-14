package com.professor.zerion.android.fragment;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.professor.zerion.R;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.Nullable;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ErrorFragment extends BaseFragment {

	public static final String TAG = ErrorFragment.class.getName();

	private static final String ERROR_MSG = "errorMessage";
	private static final String CLOCK = "clock";

	public static ErrorFragment newInstance(String message) {
		ErrorFragment f = new ErrorFragment();
		Bundle args = new Bundle();
		args.putString(ERROR_MSG, message);
		f.setArguments(args);
		return f;
	}

	public static ErrorFragment newClockInstance() {
		ErrorFragment f = new ErrorFragment();
		Bundle args = new Bundle();
		args.putBoolean(CLOCK, true);
		f.setArguments(args);
		return f;
	}

	private String errorMessage;
	private boolean clock;

	@Override
	public String getUniqueTag() {
		return TAG;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		Bundle args = requireArguments();
		errorMessage = args.getString(ERROR_MSG);
		clock = args.getBoolean(CLOCK, false);
	}

	private void openDateSettings() {
		try {
			startActivity(new Intent(Settings.ACTION_DATE_SETTINGS));
		} catch (ActivityNotFoundException | SecurityException e) {
			Toast.makeText(requireContext(), R.string.error_start_activity,
					Toast.LENGTH_LONG).show();
		}
	}

	@Nullable
	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		if (clock) {
			View v = inflater.inflate(R.layout.hm_fragment_clock_error,
					container, false);
			v.findViewById(R.id.hmClockOpenSettings).setOnClickListener(
					view -> openDateSettings());
			v.findViewById(R.id.hmClockClose).setOnClickListener(
					view -> requireActivity().finish());
			return v;
		}
		View v = inflater
				.inflate(R.layout.fragment_error, container, false);
		TextView msg = v.findViewById(R.id.errorMessage);
		msg.setText(errorMessage);
		return v;
	}

}
