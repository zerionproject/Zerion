package com.professor.zerion.android.torstart;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import com.professor.zerion.R;
import com.professor.zerion.android.AndroidComponent;
import com.professor.zerion.android.navdrawer.ConnectionChip;
import com.professor.zerion.android.navdrawer.ConnectionStatusViewModel;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.settings.BridgesFragment;
import com.professor.zerion.android.util.DialogThemes;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.zerionproject.core.api.plugin.Plugin;
import org.zerionproject.core.api.plugin.PluginManager;
import org.zerionproject.core.api.plugin.TorConstants;
import org.zerionproject.core.api.plugin.TorEntryRelayStatus;

import androidx.activity.ComponentDialog;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.ViewModelProvider;

import static com.professor.zerion.android.AppModule.getAndroidComponent;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class TorStartDialog extends DialogFragment {

	public static final String TAG = "TorStartDialog";

	private static final String OPENED_AT = "openedAt";
	private static final String HOST_TITLE = "hostTitle";

	private final Handler ticker = new Handler(Looper.getMainLooper());
	private final Runnable tick = new Runnable() {
		@Override
		public void run() {
			render();
			ticker.postDelayed(this, TorStartRules.TICK_MS);
		}
	};
	private final TorStartCloser closer =
			new TorStartCloser(this::dismissAllowingStateLoss);

	private long openedAt;
	@Nullable
	private CharSequence hostTitle;
	@Nullable
	private PluginManager pluginManager;
	@Nullable
	private LiveData<ConnectionChip.State> chip;
	@Nullable
	private LiveData<Integer> percent;
	@Nullable
	private TorStartView screen;
	@Nullable
	private View startPage;
	@Nullable
	private View bridgesPage;

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		setStyle(DialogFragment.STYLE_NORMAL,
				R.style.ZerionFullScreenDialogTheme);
		long now = SystemClock.elapsedRealtime();
		openedAt = state == null ? now : state.getLong(OPENED_AT, now);
		hostTitle = state == null ? null : state.getCharSequence(HOST_TITLE);
	}

	@NonNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle state) {
		ComponentDialog dialog = new ComponentDialog(requireContext(),
				getTheme());
		dialog.getOnBackPressedDispatcher().addCallback(
				new OnBackPressedCallback(true) {
					@Override
					public void handleOnBackPressed() {
						if (bridgesOpen()) closeBridges();
						else dismissAllowingStateLoss();
					}
				});
		DialogThemes.applyOverlays(dialog.getContext());
		SecureDialogs.protectSecret(dialog);
		return dialog;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		View v = inflater.inflate(R.layout.ts_screen, container, false);
		DialogThemes.padForSystemBars(v);
		return v;
	}

	@Override
	public void onViewCreated(@NonNull View v, @Nullable Bundle state) {
		super.onViewCreated(v, state);
		AndroidComponent component = getAndroidComponent(requireContext());
		pluginManager = component.pluginManager();
		ConnectionStatusViewModel status = new ViewModelProvider(
				requireActivity(), component.viewModelFactory())
				.get(ConnectionStatusViewModel.class);
		chip = status.getState();
		percent = status.getBootstrapPercent();
		screen = new TorStartView(v);
		startPage = v.findViewById(R.id.ts_start_page);
		bridgesPage = v.findViewById(R.id.ts_bridges_page);
		v.findViewById(R.id.ts_continue).setOnClickListener(
				x -> dismissAllowingStateLoss());
		v.findViewById(R.id.ts_bridges).setOnClickListener(
				x -> openBridges());
		v.findViewById(R.id.ts_bridges_back).setOnClickListener(
				x -> closeBridges());
		showBridgesPage(getChildFragmentManager()
				.findFragmentById(R.id.ts_bridges_host) != null);
		chip.observe(getViewLifecycleOwner(), s -> render());
		percent.observe(getViewLifecycleOwner(), p -> render());
	}

	@Override
	public void onStart() {
		super.onStart();
		Dialog dialog = getDialog();
		Window w = dialog == null ? null : dialog.getWindow();
		if (w != null) {
			w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.MATCH_PARENT);
		}
		ticker.removeCallbacks(tick);
		ticker.post(tick);
	}

	@Override
	public void onStop() {
		super.onStop();
		ticker.removeCallbacks(tick);
		closer.cancel();
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle out) {
		super.onSaveInstanceState(out);
		out.putLong(OPENED_AT, openedAt);
		if (hostTitle != null) out.putCharSequence(HOST_TITLE, hostTitle);
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		ticker.removeCallbacks(tick);
		closer.cancel();
		screen = null;
		startPage = null;
		bridgesPage = null;
	}

	private void render() {
		if (screen == null || pluginManager == null || chip == null
				|| percent == null) {
			return;
		}
		Plugin tor = pluginManager.getPlugin(TorConstants.ID);
		boolean failing = tor instanceof TorEntryRelayStatus
				&& ((TorEntryRelayStatus) tor).isEntryRelayFailing();
		Integer p = percent.getValue();
		TorStartSteps steps = TorStartSteps.of(chip.getValue(),
				tor == null ? null : tor.getState(), p == null ? 0 : p,
				failing);
		if (!steps.allowed) {
			closer.cancel();
			dismissAllowingStateLoss();
			return;
		}
		screen.bind(steps);
		screen.showElapsed(TorStartRules.elapsedSeconds(openedAt,
				SystemClock.elapsedRealtime()));
		closer.update(TorStartRules.closesBySelf(steps, bridgesOpen()));
	}

	private boolean bridgesOpen() {
		return bridgesPage != null && bridgesPage.getVisibility() == View.VISIBLE;
	}

	private void openBridges() {
		FragmentManager fm = getChildFragmentManager();
		if (fm.isStateSaved()) return;
		hostTitle = requireActivity().getTitle();
		fm.beginTransaction()
				.replace(R.id.ts_bridges_host, new BridgesFragment())
				.commitNow();
		showBridgesPage(true);
		closer.cancel();
	}

	private void closeBridges() {
		FragmentManager fm = getChildFragmentManager();
		Fragment shown = fm.findFragmentById(R.id.ts_bridges_host);
		if (shown != null && !fm.isStateSaved()) {
			fm.beginTransaction().remove(shown).commitNow();
		}
		showBridgesPage(false);
		if (hostTitle != null) requireActivity().setTitle(hostTitle);
		hostTitle = null;
		render();
	}

	private void showBridgesPage(boolean open) {
		if (startPage == null || bridgesPage == null) return;
		startPage.setVisibility(open ? View.GONE : View.VISIBLE);
		bridgesPage.setVisibility(open ? View.VISIBLE : View.GONE);
	}
}
