package com.professor.zerion.android.view;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;

import androidx.annotation.UiThread;

@UiThread
@NotNullByDefault
public final class ChoiceChips {

	public interface Listener {
		void onChipTapped(int index);
	}

	private final ViewGroup group;
	private final List<TextView> chips = new ArrayList<>();
	private final Listener listener;
	private int selected = -1;

	public ChoiceChips(ViewGroup group, Listener listener) {
		this.group = group;
		this.listener = listener;
	}

	public TextView add(CharSequence label) {
		TextView chip = (TextView) LayoutInflater.from(group.getContext())
				.inflate(R.layout.ch_item_chip, group, false);
		chip.setText(label);
		int index = chips.size();
		chip.setOnClickListener(v -> listener.onChipTapped(index));
		chips.add(chip);
		group.addView(chip);
		return chip;
	}

	public void select(int index) {
		selected = index;
		for (int i = 0; i < chips.size(); i++) {
			chips.get(i).setSelected(i == index);
		}
	}

	public int selected() {
		return selected;
	}

	public int count() {
		return chips.size();
	}

	public TextView chip(int index) {
		return chips.get(index);
	}
}
