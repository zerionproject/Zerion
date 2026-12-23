package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;

import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.util.SecureClipboard;
import com.professor.zerion.android.view.WrapRow;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.inject.Inject;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class XmrRecoveryPhraseFragment extends BaseFragment {

	public static final String TAG = "XmrRecoveryPhraseFragment";
	private static final String ARG_ID = "walletId";
	private static final String ARG_NAME = "walletName";
	private static final String ARG_FROM_CREATE = "fromCreate";
	private static final long CLIPBOARD_TTL_MS = 30_000L;

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private XmrViewModel viewModel;
	private String walletId = "";
	private String walletName = "";
	private boolean fromCreate;
	private boolean verified;
	private boolean left;
	@Nullable
	private char[] seed;
	@Nullable
	private String[] words;
	private final List<TextView> wordViews = new ArrayList<>();

	private Button laterButton;
	@Nullable
	private RecoveryPhraseQuiz quiz;

	public static XmrRecoveryPhraseFragment newInstance(String walletId,
			String walletName, boolean fromCreate) {
		XmrRecoveryPhraseFragment f = new XmrRecoveryPhraseFragment();
		Bundle b = new Bundle();
		b.putString(ARG_ID, walletId);
		b.putString(ARG_NAME, walletName);
		b.putBoolean(ARG_FROM_CREATE, fromCreate);
		f.setArguments(b);
		return f;
	}

	@Override
	public String getUniqueTag() {
		return TAG;
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
	}

	@Nullable
	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		Bundle args = getArguments();
		if (args != null) {
			walletId = args.getString(ARG_ID, "");
			walletName = args.getString(ARG_NAME, "");
			fromCreate = args.getBoolean(ARG_FROM_CREATE, false);
		}
		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(XmrViewModel.class);
		left = false;

		seed = viewModel.takeRecoverySeed(walletId, fromCreate);
		if (seed == null) {
			toast(getString(R.string.wallet_xmr_phrase_unavailable));
			leave();
			return new View(requireContext());
		}
		words = tokenizeSeed(seed);

		View v = inflater.inflate(R.layout.fragment_xmr_recovery, container,
				false);
		quiz = new RecoveryPhraseQuiz(v, this::finishVerification);
		laterButton = v.findViewById(R.id.recovery_later);
		((TextView) v.findViewById(R.id.recovery_wallet_name))
				.setText(walletName);

		LinearLayout grid = v.findViewById(R.id.recovery_word_grid);
		fillWordGrid(inflater, grid, words, wordViews);

		v.findViewById(R.id.recovery_back).setOnClickListener(x -> later());
		v.findViewById(R.id.recovery_verify).setOnClickListener(
				x -> quiz.start(words));
		v.findViewById(R.id.recovery_copy).setOnClickListener(x -> confirmCopy());
		laterButton.setOnClickListener(x -> later());

		viewModel.getBackupVerified().observe(getViewLifecycleOwner(), b -> {
			verified = b != null && b;
			laterButton.setText(verified ? R.string.wallet_xmr_phrase_done
					: R.string.wallet_xmr_phrase_later);
		});
		viewModel.loadBackupState(walletId);
		return VaultSecureScreen.tapSafe(v.getContext(), v, getActivity());
	}

	static void fillWordGrid(LayoutInflater inflater, LinearLayout grid,
			String[] words, List<TextView> wordViews) {
		Context c = grid.getContext();
		int gap = Math.round(8 * c.getResources().getDisplayMetrics().density);
		for (int i = 0; i < words.length; i += 2) {
			WrapRow row = new WrapRow(c);
			row.setOrientation(LinearLayout.HORIZONTAL);
			LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT);
			rp.bottomMargin = gap;
			row.setLayoutParams(rp);
			GradientDrawable space = new GradientDrawable();
			space.setSize(gap, gap);
			row.setDividerDrawable(space);
			row.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
			row.addView(wordCell(inflater, row, i, words[i], wordViews));
			if (i + 1 < words.length) {
				row.addView(wordCell(inflater, row, i + 1, words[i + 1],
						wordViews));
			} else {
				row.addView(new Space(c), new LinearLayout.LayoutParams(0, 1,
						1f));
			}
			grid.addView(row);
		}
	}

	static void clearWords(List<TextView> wordViews) {
		for (TextView tv : wordViews) tv.setText("");
		wordViews.clear();
	}

	private static View wordCell(LayoutInflater inflater, ViewGroup parent,
			int index, String text, List<TextView> wordViews) {
		View cell = inflater.inflate(R.layout.item_xmr_recovery_word, parent,
				false);
		((TextView) cell.findViewById(R.id.recovery_word_index))
				.setText(String.valueOf(index + 1));
		TextView word = cell.findViewById(R.id.recovery_word_text);
		IncognitoInputHelper.markSensitive(word);
		word.setText(text);
		wordViews.add(word);
		return cell;
	}

	private void confirmCopy() {
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.wallet_xmr_phrase_copy_action)
				.setMessage(R.string.wallet_xmr_phrase_copy_warning)
				.setPositiveButton(R.string.wallet_xmr_phrase_copy_confirm,
						(d, w) -> {
							char[] s = seed;
							if (s == null) return;
							SecureClipboard.copySensitive(requireContext(), "",
									new String(s), CLIPBOARD_TTL_MS);
							toast(getString(R.string.wallet_xmr_phrase_copied));
						})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void finishVerification() {
		viewModel.setBackupVerified(walletId, true);
		toast(getString(R.string.wallet_xmr_phrase_verified));
		leave();
	}

	private void clearVerification() {
		RecoveryPhraseQuiz q = quiz;
		if (q != null) q.clear();
	}

	private void later() {
		if (!verified && fromCreate) {
			viewModel.setBackupVerified(walletId, false);
			toast(getString(R.string.wallet_xmr_phrase_skip_note));
		}
		leave();
	}

	private void leave() {
		clearSecrets();
		if (left) return;
		left = true;
		androidx.fragment.app.FragmentManager fm =
				requireActivity().getSupportFragmentManager();
		if (fm.getBackStackEntryCount() > 0) {
			fm.popBackStack();
		} else if (fromCreate) {
			showNextFragment(XmrWalletFragment.newInstance());
		} else {
			showNextFragment(XmrWalletDetailFragment.newInstance(walletId,
					walletName));
		}
	}

	static String[] tokenizeSeed(char[] seed) {
		List<String> out = new ArrayList<>();
		int i = 0;
		int n = seed.length;
		while (i < n) {
			while (i < n && Character.isWhitespace(seed[i])) i++;
			int start = i;
			while (i < n && !Character.isWhitespace(seed[i])) i++;
			if (i > start) out.add(new String(seed, start, i - start));
		}
		return out.toArray(new String[0]);
	}

	private void clearSecrets() {
		clearVerification();
		clearWords(wordViews);
		String[] w = words;
		if (w != null) Arrays.fill(w, "");
		words = null;
		char[] s = seed;
		if (s != null) Arrays.fill(s, '\0');
		seed = null;
	}

	@Override
	public void onStart() {
		super.onStart();
		leaveIfSectionClosed();
	}

	void leaveIfSectionClosed() {
		VaultViewModel vault = new ViewModelProvider(requireActivity(),
				viewModelFactory).get(VaultViewModel.class);
		if (!vault.moneroSessionValid()) {
			clearSecrets();
			if (viewModel != null) viewModel.closeSession();
			vault.resetMoneroSession();
			showNextFragment(VaultDashboardFragment.newInstance());
		} else if (!fromCreate && viewModel != null
				&& !viewModel.walletOpen(walletId)) {
			leave();
		}
	}

	@Override
	public void onDestroyView() {
		clearSecrets();
		quiz = null;
		super.onDestroyView();
	}

	@Override
	public void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(new Bundle());
	}

	private void toast(String s) {
		if (isAdded()) {
			Toast.makeText(requireContext(), s, Toast.LENGTH_SHORT).show();
		}
	}
}
