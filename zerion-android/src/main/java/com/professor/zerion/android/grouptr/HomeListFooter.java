package com.professor.zerion.android.grouptr;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import com.professor.zerion.android.homelist.HomeList;

import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.LayoutRes;
import androidx.annotation.UiThread;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;

@NotNullByDefault
public final class HomeListFooter
		extends RecyclerView.Adapter<HomeListFooter.Holder> {

	@LayoutRes
	private final int layout;
	private boolean shown = false;

	private HomeListFooter(@LayoutRes int layout) {
		this.layout = layout;
		setHasStableIds(true);
	}

	@UiThread
	public static HomeListFooter attach(HomeList home, @LayoutRes int layout) {
		HomeListFooter footer = new HomeListFooter(layout);
		ConcatAdapter.Config config = new ConcatAdapter.Config.Builder()
				.setIsolateViewTypes(false)
				.setStableIdMode(ConcatAdapter.Config.StableIdMode
						.ISOLATED_STABLE_IDS)
				.build();
		home.getList().setAdapter(new ConcatAdapter(config,
				home.getAdapter(), footer));
		return footer;
	}

	@UiThread
	public void show(boolean show) {
		if (shown == show) return;
		shown = show;
		if (show) notifyItemInserted(0);
		else notifyItemRemoved(0);
	}

	public boolean isShown() {
		return shown;
	}

	@Override
	public int getItemCount() {
		return shown ? 1 : 0;
	}

	@Override
	public int getItemViewType(int position) {
		return layout;
	}

	@Override
	public long getItemId(int position) {
		return 1L;
	}

	@Override
	public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
		return new Holder(LayoutInflater.from(parent.getContext())
				.inflate(layout, parent, false));
	}

	@Override
	public void onBindViewHolder(Holder holder, int position) {
	}

	@NotNullByDefault
	static final class Holder extends RecyclerView.ViewHolder {

		Holder(View v) {
			super(v);
		}
	}
}
