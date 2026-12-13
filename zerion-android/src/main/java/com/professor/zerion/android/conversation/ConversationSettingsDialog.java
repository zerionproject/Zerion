package com.professor.zerion.android.conversation;

import android.content.Context;
import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import org.zerionproject.core.api.contact.ContactId;
import com.professor.zerion.R;
import com.professor.zerion.android.util.DialogThemes;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.widget.OnboardingFullDialogFragment;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;

import static com.professor.zerion.android.conversation.ConversationActivity.CONTACT_ID;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ConversationSettingsDialog extends DialogFragment {

	final static String TAG = ConversationSettingsDialog.class.getName();

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private ConversationViewModel viewModel;

	static ConversationSettingsDialog newInstance(ContactId contactId) {
		Bundle args = new Bundle();
		args.putInt(CONTACT_ID, contactId.getInt());
		ConversationSettingsDialog dialog = new ConversationSettingsDialog();
		dialog.setArguments(args);
		return dialog;
	}

	@Override
	public void onAttach(Context context) {
		super.onAttach(context);
		injectFragment(((BaseFragment.BaseFragmentListener) context)
				.getActivityComponent());
	}

	public void injectFragment(ActivityComponent component) {
		component.inject(this);
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(ConversationViewModel.class);
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setStyle(DialogFragment.STYLE_NO_FRAME,
				R.style.ZerionFullScreenDialogTheme);
	}

	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		Dialog dialog = super.onCreateDialog(savedInstanceState);
		DialogThemes.applyOverlays(dialog.getContext());
		return dialog;
	}

	@Nullable
	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		View view = inflater.inflate(R.layout.fragment_conversation_settings,
				container, false);

		DialogThemes.padForSystemBars(view);
		Bundle args = requireArguments();
		int id = args.getInt(CONTACT_ID, -1);
		if (id == -1) throw new IllegalStateException();
		ContactId contactId = new ContactId(id);

		FragmentActivity activity = requireActivity();
		viewModel.setContactId(contactId);

		Toolbar toolbar = view.findViewById(R.id.toolbar);
		toolbar.setNavigationOnClickListener(v -> dismiss());

		SwitchCompat switchDisappearingMessages = view.findViewById(
				R.id.switchDisappearingMessages);
		switchDisappearingMessages.setOnCheckedChangeListener(
				(button, value) -> viewModel.setAutoDeleteTimerEnabled(value));

		Button buttonLearnMore =
				view.findViewById(R.id.buttonLearnMore);
		buttonLearnMore.setOnClickListener(e -> showLearnMoreDialog());

		viewModel.getAutoDeleteTimer()
				.observe(getViewLifecycleOwner(), timer -> {
					boolean disappearingMessages =
							timer != NO_AUTO_DELETE_TIMER;
					switchDisappearingMessages
							.setChecked(disappearingMessages);
					switchDisappearingMessages.setEnabled(true);
				});

		return view;
	}

	private void showLearnMoreDialog() {
		OnboardingFullDialogFragment.newInstance(
				R.string.disappearing_messages_title,
				R.string.disappearing_messages_explanation_long
		).show(getChildFragmentManager(), OnboardingFullDialogFragment.TAG);
	}

}
