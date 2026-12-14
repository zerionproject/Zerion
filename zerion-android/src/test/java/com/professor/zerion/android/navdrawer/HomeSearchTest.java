package com.professor.zerion.android.navdrawer;

import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.homelist.HomeItem;
import com.professor.zerion.android.homelist.HomeList;
import com.professor.zerion.android.homelist.HomeRow;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class HomeSearchTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static NavDrawerActivity open() {
		NavDrawerActivity a = Robolectric.buildActivity(
				NavDrawerActivity.class).setup().get();
		idle();
		return a;
	}

	private static HomeList list(NavDrawerActivity a) {
		HomeList list = HomeList.of(a.findViewById(R.id.fragmentContainer));
		assertNotNull(list);
		return list;
	}

	private static List<String> shownNames(HomeList list) {
		idle();
		List<String> names = new ArrayList<>();
		for (HomeItem i : list.getAdapter().getCurrentList()) {
			if (i instanceof HomeRow) names.add(((HomeRow) i).getName());
		}
		return names;
	}

	private static HomeRow row(String name, boolean online) {
		return HomeRow.builder("contact:" + name, name)
				.presence(online ? HomeRow.Presence.ONLINE
						: HomeRow.Presence.OFFLINE).build();
	}

	@Test
	public void theSearchButtonOpensAFieldThatFiltersByName() {
		NavDrawerActivity a = open();
		View bar = a.findViewById(R.id.hmSearchBar);
		assertEquals(View.GONE, bar.getVisibility());
		assertEquals(View.VISIBLE,
				a.findViewById(R.id.hmSearchButton).getVisibility());
		HomeList list = list(a);
		list.show(Arrays.asList(row("Mira", true), row("Atlas", false)));
		a.findViewById(R.id.hmSearchButton).performClick();
		assertEquals(View.VISIBLE, bar.getVisibility());
		EditText field = a.findViewById(R.id.hmSearchField);
		field.setText("atl");
		assertEquals(Arrays.asList("Atlas"), shownNames(list));
		a.findViewById(R.id.hmSearchClose).performClick();
		assertEquals(View.GONE, bar.getVisibility());
		assertEquals("", field.getText().toString());
		assertEquals(Arrays.asList("Mira", "Atlas"), shownNames(list));
	}

	@Test
	public void backClosesTheSearchBeforeAnythingElse() {
		NavDrawerActivity a = open();
		a.findViewById(R.id.hmSearchButton).performClick();
		EditText field = a.findViewById(R.id.hmSearchField);
		field.setText("x");
		a.onBackPressed();
		assertEquals(View.GONE,
				a.findViewById(R.id.hmSearchBar).getVisibility());
		assertEquals("", field.getText().toString());
		assertEquals(false, a.isFinishing());
	}

	@Test
	public void theCountLineFollowsTheListAndIgnoresTheFilter() {
		NavDrawerActivity a = open();
		TextView line = a.findViewById(R.id.hmCountLine);
		assertEquals(View.VISIBLE, line.getVisibility());
		HomeList list = list(a);
		list.show(Arrays.asList(row("Mira", true), row("Atlas", false)));
		assertEquals("1 online, 2 contacts", line.getText().toString());
		a.findViewById(R.id.hmSearchButton).performClick();
		((EditText) a.findViewById(R.id.hmSearchField)).setText("atl");
		idle();
		assertEquals("1 online, 2 contacts", line.getText().toString());
	}

	@Test
	public void changingTheTabClosesTheSearchAndTheVaultHasNone() {
		NavDrawerActivity a = open();
		a.findViewById(R.id.hmSearchButton).performClick();
		((EditText) a.findViewById(R.id.hmSearchField)).setText("x");
		a.findViewById(R.id.tabGroupChats).performClick();
		idle();
		assertEquals(View.GONE,
				a.findViewById(R.id.hmSearchBar).getVisibility());
		assertEquals(View.VISIBLE,
				a.findViewById(R.id.hmSearchButton).getVisibility());
		a.findViewById(R.id.tabVault).performClick();
		idle();
		assertEquals(View.GONE,
				a.findViewById(R.id.hmSearchButton).getVisibility());
		assertEquals(View.GONE,
				a.findViewById(R.id.hmCountLine).getVisibility());
	}

	@Test
	public void theSearchTextIsNotKeptWhenTheScreenIsRebuilt() {
		ActivityController<NavDrawerActivity> c = Robolectric.buildActivity(
				NavDrawerActivity.class).setup();
		idle();
		NavDrawerActivity a = c.get();
		a.findViewById(R.id.hmSearchButton).performClick();
		((EditText) a.findViewById(R.id.hmSearchField)).setText("mira");
		c.recreate();
		idle();
		NavDrawerActivity b = c.get();
		assertEquals(View.GONE,
				b.findViewById(R.id.hmSearchBar).getVisibility());
		assertEquals("", ((EditText) b.findViewById(R.id.hmSearchField))
				.getText().toString());
	}
}
