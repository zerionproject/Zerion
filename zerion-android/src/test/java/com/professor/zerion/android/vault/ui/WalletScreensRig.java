package com.professor.zerion.android.vault.ui;

import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.util.UiUtils;

import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.robolectric.Shadows.shadowOf;

final class WalletScreensRig {

	private static final Map<Class<?>, Supplier<? extends ViewModel>> MODELS =
			new HashMap<>();
	private static final List<ViewModel> BUILT = new ArrayList<>();
	private static final List<String> STUBS = new ArrayList<>();

	private WalletScreensRig() {
	}

	static void reset() {
		MODELS.clear();
		BUILT.clear();
		STUBS.clear();
	}

	static void stub(String tag) {
		STUBS.add(tag);
	}

	static <T extends ViewModel> void model(Class<T> type,
			Supplier<? extends T> source) {
		MODELS.put(type, source);
	}

	static int built(Class<?> type) {
		int n = 0;
		for (ViewModel m : BUILT) {
			if (type.isInstance(m)) n++;
		}
		return n;
	}

	private static final ViewModelProvider.Factory FACTORY =
			new ViewModelProvider.Factory() {
				@NonNull
				@Override
				public <T extends ViewModel> T create(@NonNull Class<T> c) {
					Supplier<? extends ViewModel> s = MODELS.get(c);
					if (s == null) {
						throw new IllegalStateException(c.getName());
					}
					ViewModel m = s.get();
					BUILT.add(m);
					return c.cast(m);
				}
			};

	private static ActivityComponent component() {
		ActivityComponent c = mock(ActivityComponent.class);
		doAnswer(inv -> {
			((EthWalletFragment) inv.getArgument(0)).viewModelFactory = FACTORY;
			return null;
		}).when(c).inject(any(EthWalletFragment.class));
		doAnswer(inv -> {
			((EthWalletDetailFragment) inv.getArgument(0)).viewModelFactory =
					FACTORY;
			return null;
		}).when(c).inject(any(EthWalletDetailFragment.class));
		doAnswer(inv -> {
			((XmrWalletFragment) inv.getArgument(0)).viewModelFactory = FACTORY;
			return null;
		}).when(c).inject(any(XmrWalletFragment.class));
		doAnswer(inv -> {
			((XmrWalletDetailFragment) inv.getArgument(0)).viewModelFactory =
					FACTORY;
			return null;
		}).when(c).inject(any(XmrWalletDetailFragment.class));
		doAnswer(inv -> {
			((XmrRecoveryPhraseFragment) inv.getArgument(0)).viewModelFactory =
					FACTORY;
			return null;
		}).when(c).inject(any(XmrRecoveryPhraseFragment.class));
		return c;
	}

	public static class Base extends BaseFragment {

		@Override
		public String getUniqueTag() {
			return "WalletScreensRig.Base";
		}

		@Override
		public View onCreateView(android.view.LayoutInflater inflater,
				@Nullable android.view.ViewGroup container,
				@Nullable Bundle state) {
			return new View(requireContext());
		}
	}

	public static class Stub extends BaseFragment {

		static Stub of(String tag) {
			Stub s = new Stub();
			Bundle b = new Bundle();
			b.putString("tag", tag);
			s.setArguments(b);
			return s;
		}

		@Override
		public String getUniqueTag() {
			return requireArguments().getString("tag", "");
		}

		@Override
		public View onCreateView(android.view.LayoutInflater inflater,
				@Nullable android.view.ViewGroup container,
				@Nullable Bundle state) {
			return new View(requireContext());
		}
	}

	public static class Host extends FragmentActivity
			implements BaseFragment.BaseFragmentListener {

		private final ActivityComponent component = component();
		final List<String> pushed = new ArrayList<>();

		@Override
		protected void onCreate(@Nullable Bundle state) {
			setTheme(R.style.ZerionTheme_NoActionBar);
			super.onCreate(state);
			FrameLayout box = new FrameLayout(this);
			box.setId(R.id.fragmentContainer);
			setContentView(box);
			if (state == null) {
				getSupportFragmentManager().beginTransaction()
						.replace(R.id.fragmentContainer, new Base(),
								"WalletScreensRig.Base")
						.commitNow();
			}
		}

		@Override
		public void runOnDbThread(Runnable runnable) {
		}

		@Override
		public ActivityComponent getActivityComponent() {
			return component;
		}

		@Override
		public void showNextFragment(BaseFragment f) {
			if (!getLifecycle().getCurrentState().isAtLeast(
					Lifecycle.State.STARTED)) {
				return;
			}
			String tag = f.getUniqueTag();
			pushed.add(tag);
			UiUtils.showFragment(getSupportFragmentManager(),
					STUBS.contains(tag) ? Stub.of(tag) : f, tag);
		}

		@Override
		public void handleException(Exception e) {
		}

		@Nullable
		Fragment shown() {
			return getSupportFragmentManager().findFragmentById(
					R.id.fragmentContainer);
		}

		int entries() {
			return getSupportFragmentManager().getBackStackEntryCount();
		}

		boolean holds(Class<?> type, String tag) {
			FragmentManager fm = getSupportFragmentManager();
			for (Fragment f : fm.getFragments()) {
				if (type.isInstance(f)) return true;
			}
			if (fm.findFragmentByTag(tag) != null) return true;
			for (int i = 0; i < fm.getBackStackEntryCount(); i++) {
				if (tag.equals(fm.getBackStackEntryAt(i).getName())) return true;
			}
			return false;
		}
	}

	static ActivityController<Host> start() {
		ActivityController<Host> c = Robolectric.buildActivity(Host.class)
				.setup();
		settle();
		return c;
	}

	static void settle() {
		for (int i = 0; i < 3; i++) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
		}
	}

	static void back(Host host) {
		host.onBackPressed();
		settle();
	}

	static void type(WalletPasswordScreen screen, String text) {
		((EditText) screen.dialog.findViewById(R.id.uw_pw_field)).setText(text);
		screen.dialog.findViewById(R.id.uw_pw_primary).performClick();
	}

	@Nullable
	static CharSequence errorOf(WalletPasswordScreen screen) {
		return ((com.google.android.material.textfield.TextInputLayout)
				screen.dialog.findViewById(R.id.uw_pw_field_layout)).getError();
	}
}
