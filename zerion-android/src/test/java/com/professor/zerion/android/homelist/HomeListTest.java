package com.professor.zerion.android.homelist;

import android.content.Context;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import androidx.recyclerview.widget.RecyclerView;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class HomeListTest {

	private final Context ctx = new ContextThemeWrapper(
			RuntimeEnvironment.getApplication(), R.style.ZerionTheme);
	private final List<Runnable> background = new ArrayList<>();

	private HomeList home() {
		return HomeList.inflate(LayoutInflater.from(ctx), null,
				new HomeListAdapter.Listener() {
					@Override
					public void onRowClick(HomeRow row) {
					}

					@Override
					public boolean onRowLongClick(HomeRow row, View anchor) {
						return false;
					}
				}, background::add, R.drawable.ic_channels,
				R.string.channels_list_empty, 0);
	}

	private void settle() {
		for (int round = 0; round < 5; round++) {
			List<Runnable> run = new ArrayList<>(background);
			background.clear();
			for (Runnable r : run) r.run();
			shadowOf(Looper.getMainLooper()).idle();
		}
	}

	private static HomeRow row(String key, String name) {
		return HomeRow.builder(key, name).preview(null, "hi").build();
	}

	@Test
	public void removingANoticeKeepsANewerListStillBeingCompared() {
		HomeList home = home();
		HomeNotice notice = new HomeNotice("deleted:1:Old", "Old was deleted",
				"Old");
		home.show(Arrays.asList(notice, row("channel:a", "News")));
		settle();
		home.show(Arrays.asList(notice, row("channel:a", "News"),
				row("channel:b", "Club")));
		home.remove(notice.getKey());
		settle();
		List<HomeItem> shown = home.getAdapter().getCurrentList();
		assertEquals(2, shown.size());
		assertEquals("channel:a", shown.get(0).getKey());
		assertEquals("channel:b", shown.get(1).getKey());
	}

	private List<String> shownKeys(HomeList home) {
		List<String> keys = new ArrayList<>();
		for (HomeItem i : home.getAdapter().getCurrentList()) {
			keys.add(i.getKey());
		}
		return keys;
	}

	@Test
	public void aNameFilterNarrowsTheListAndClearingItBringsAllBack() {
		HomeList home = home();
		home.show(Arrays.asList(row("channel:a", "News"),
				row("channel:b", "Club")));
		settle();
		home.setNameFilter("clu");
		settle();
		assertEquals(Arrays.asList("channel:b"), shownKeys(home));
		assertEquals(2, home.getItems().size());
		home.setNameFilter("");
		settle();
		assertEquals(Arrays.asList("channel:a", "channel:b"),
				shownKeys(home));
	}

	@Test
	public void aFilterWithoutAMatchSaysSoInsteadOfTheEmptyText() {
		HomeList home = home();
		home.show(Arrays.asList(row("channel:a", "News")));
		settle();
		home.setNameFilter("zzz");
		settle();
		assertEquals(Arrays.asList(HomeList.NO_MATCH_KEY), shownKeys(home));
		home.show(new ArrayList<>());
		settle();
		assertEquals(Arrays.asList(HomeList.EMPTY_KEY), shownKeys(home));
	}

	@Test
	public void aNewListKeepsTheFilterAndTellsItsListener() {
		HomeList home = home();
		int[] told = {0};
		home.setNameFilter("new");
		home.onContentChanged(() -> told[0]++);
		home.show(Arrays.asList(row("channel:a", "News"),
				row("channel:b", "Club")));
		settle();
		assertEquals(Arrays.asList("channel:a"), shownKeys(home));
		assertEquals(1, told[0]);
		assertEquals(home, HomeList.of(home.getView()));
	}

	@Test
	public void aSectionTitleIsShownBetweenRows() {
		HomeList home = home();
		home.show(Arrays.asList(new HomeSection("near", "Nearby"),
				row("contact:1", "Kestrel")));
		settle();
		RecyclerView list = home.getList();
		list.measure(View.MeasureSpec.makeMeasureSpec(1080,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				4000, View.MeasureSpec.EXACTLY));
		list.layout(0, 0, 1080, 4000);
		assertEquals(2, list.getChildCount());
		assertEquals("Nearby", ((TextView) list.getChildAt(0)).getText()
				.toString());
	}
}
