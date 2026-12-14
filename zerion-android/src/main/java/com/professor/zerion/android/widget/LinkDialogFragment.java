package com.professor.zerion.android.widget;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.professor.zerion.R;
import com.professor.zerion.android.util.BrowserGuard;
import com.professor.zerion.android.util.SecureClipboard;
import com.professor.zerion.android.util.UiUtils;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.Nullable;

import static java.util.Objects.requireNonNull;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class LinkDialogFragment extends BottomSheetDialogFragment {

	private static final String TAG = LinkDialogFragment.class.getName();

	private String url;

	public static LinkDialogFragment newInstance(String url) {
		LinkDialogFragment f = new LinkDialogFragment();

		Bundle args = new Bundle();
		args.putString("url", url);
		f.setArguments(args);

		return f;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		Bundle args = requireArguments();
		url = requireNonNull(args.getString("url"));
	}

	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		BottomSheetDialog dialog =
				(BottomSheetDialog) super.onCreateDialog(savedInstanceState);
		BottomSheetBehavior<?> behavior = dialog.getBehavior();
		behavior.setSkipCollapsed(true);
		behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
		return dialog;
	}

	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {

		View v = inflater.inflate(R.layout.fragment_link_dialog, container,
				false);

		Context ctx = requireContext();

		TextView urlView = v.findViewById(R.id.urlView);
		UiUtils.keepLinkActionsInApp(urlView);
		urlView.setText(BrowserGuard.shown(url));

		v.findViewById(R.id.alphabetCard).setVisibility(
				BrowserGuard.hostNeedsAlphabetNote(url) ? View.VISIBLE
						: View.GONE);

		v.findViewById(R.id.copyButton).setOnClickListener(v1 -> {
			String address = BrowserGuard.opened(url);
			SecureClipboard.copy(ctx, "link", address == null ? url : address);
			Toast.makeText(ctx, R.string.browser_warning_link_copied,
					Toast.LENGTH_SHORT).show();
		});

		v.findViewById(R.id.openButton).setOnClickListener(v1 -> {
			BrowserGuard.openUrl(ctx, url);
			Dialog d = getDialog();
			if (d != null) d.dismiss();
		});

		v.findViewById(R.id.cancelButton).setOnClickListener(v1 -> {
			Dialog d = getDialog();
			if (d != null) d.cancel();
		});

		return v;
	}

	public String getUniqueTag() {
		return TAG;
	}

}
