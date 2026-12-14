package com.professor.zerion.android.login;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import androidx.annotation.Nullable;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModelProvider;

import static com.professor.zerion.android.login.StartupViewModel.State;
import static com.professor.zerion.android.login.StartupViewModel.State.COMPACTING;
import static com.professor.zerion.android.login.StartupViewModel.State.MIGRATING;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class OpenDatabaseFragment extends BaseFragment {

	final static String TAG = OpenDatabaseFragment.class.getName();

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	private StartupViewModel viewModel;

	static final int STAGE_DECRYPT = 0;
	static final int STAGE_UPGRADE = 1;
	static final int STAGE_COMPACT = 2;

	private TextView textView;
	private ImageView imageView;
	private View[] stages = new View[0];

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
		viewModel = new ViewModelProvider(requireActivity(),
				viewModelFactory).get(StartupViewModel.class);
	}

	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		View v = inflater.inflate(R.layout.fragment_open_database, container,
				false);

		textView = v.findViewById(R.id.textView);
		imageView = v.findViewById(R.id.imageView);
		stages = new View[] {v.findViewById(R.id.hmStageDecrypt),
				v.findViewById(R.id.hmStageUpgrade),
				v.findViewById(R.id.hmStageCompact)};
		showStage(STAGE_DECRYPT);

		LifecycleOwner owner = getViewLifecycleOwner();
		viewModel.getState().observe(owner, this::onStateChanged);

		return v;
	}

	private void onStateChanged(State state) {
		if (state == MIGRATING) showMigration();
		else if (state == COMPACTING) showCompaction();
		showStage(stageOf(state));
	}

	static int stageOf(@Nullable State state) {
		if (state == MIGRATING) return STAGE_UPGRADE;
		if (state == COMPACTING) return STAGE_COMPACT;
		return STAGE_DECRYPT;
	}

	private void showStage(int stage) {
		for (int i = 0; i < stages.length; i++) {
			stages[i].setSelected(i == stage);
		}
	}

	private void showMigration() {
		textView.setText(R.string.startup_migrate_database);
		imageView.setImageResource(R.drawable.startup_migration);
	}

	private void showCompaction() {
		textView.setText(R.string.startup_compact_database);
		imageView.setImageResource(R.drawable.startup_migration);
	}

	@Override
	public String getUniqueTag() {
		return TAG;
	}

}
