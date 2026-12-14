package com.professor.zerion.android.conversation;

import androidx.recyclerview.widget.RecyclerView;

public final class DaySeparators {

	public interface Times {
		long timeAt(int position);
	}

	private DaySeparators() {
	}

	public static void install(RecyclerView list,
			RecyclerView.Adapter<?> adapter, Times times) {
		ChatDateSeparators.install(list, adapter, times::timeAt);
	}
}
