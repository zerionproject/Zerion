package com.professor.zerion.android.navdrawer;

import android.content.res.Resources;

import com.professor.zerion.android.homelist.HomeInvite;
import com.professor.zerion.android.homelist.HomeItem;
import com.professor.zerion.android.homelist.HomeNotice;
import com.professor.zerion.android.homelist.HomeRow;
import com.professor.zerion.android.homelist.HomeSection;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.channel.ChannelState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class HomeCountLineTest {

	private final Resources res =
			RuntimeEnvironment.getApplication().getResources();

	private static HomeRow contact(String key, boolean online) {
		return HomeRow.builder(key, key)
				.presence(online ? HomeRow.Presence.ONLINE
						: HomeRow.Presence.OFFLINE).build();
	}

	private static HomeRow channel(String key, boolean owned) {
		ChannelState s = mock(ChannelState.class);
		when(s.weArePublisher()).thenReturn(owned);
		return HomeRow.builder(key, key).payload(s).build();
	}

	@Test
	public void chatsCountWhoIsOnlineAndAllContacts() {
		List<HomeItem> items = new ArrayList<>();
		for (int i = 0; i < 12; i++) items.add(contact("c" + i, i < 3));
		assertEquals("3 online, 12 contacts", HomeCountLine.text(res,
				NavDrawerActivity.TAB_CONTACTS, items));
		assertEquals("0 online, 1 contact", HomeCountLine.text(res,
				NavDrawerActivity.TAB_CONTACTS,
				Arrays.asList(contact("a", false))));
		assertEquals("0 contacts", HomeCountLine.text(res,
				NavDrawerActivity.TAB_CONTACTS, new ArrayList<>()));
	}

	@Test
	public void sectionTitlesAreNotCounted() {
		assertEquals("1 online, 2 contacts", HomeCountLine.text(res,
				NavDrawerActivity.TAB_CONTACTS, Arrays.asList(
						new HomeSection("near", "Nearby"), contact("a", true),
						new HomeSection("far", "Not reachable"),
						contact("b", false))));
	}

	@Test
	public void groupsNameInvitesOnlyWhenThereAreSome() {
		HomeRow g = HomeRow.builder("g", "Field Team").build();
		HomeInvite invite = new HomeInvite("i", "Join", "Club",
				new byte[] {1});
		assertEquals("1 group", HomeCountLine.text(res,
				NavDrawerActivity.TAB_GROUPS, Arrays.asList(g)));
		assertEquals("3 groups, 1 invite", HomeCountLine.text(res,
				NavDrawerActivity.TAB_GROUPS, Arrays.asList(invite, g,
						HomeRow.builder("h", "H").build(),
						HomeRow.builder("j", "J").build())));
		assertEquals("0 groups, 2 invites", HomeCountLine.text(res,
				NavDrawerActivity.TAB_GROUPS, Arrays.asList(invite,
						new HomeInvite("k", "Join", "Other",
								new byte[] {2}))));
	}

	@Test
	public void channelsNameTheOnesYouOwn() {
		assertEquals("4 channels, 1 you own", HomeCountLine.text(res,
				NavDrawerActivity.TAB_CHANNELS, Arrays.asList(
						new HomeNotice("n", "Old was deleted", "Old"),
						channel("a", true), channel("b", false),
						channel("c", false), channel("d", false))));
		assertEquals("1 channel", HomeCountLine.text(res,
				NavDrawerActivity.TAB_CHANNELS,
				Arrays.asList(channel("a", false))));
	}

	@Test
	public void theVaultHasNoCountLine() {
		assertEquals("", HomeCountLine.text(res,
				NavDrawerActivity.TAB_VAULT,
				Arrays.asList(contact("a", true))));
	}
}
