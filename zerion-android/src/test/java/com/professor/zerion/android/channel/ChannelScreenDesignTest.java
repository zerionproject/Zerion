package com.professor.zerion.android.channel;

import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.api.AndroidNotificationManager;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.selection.SelectedLook;
import com.professor.zerion.android.selection.SelectionAction;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.zerionproject.app.api.channel.ChannelApplication;
import org.zerionproject.app.api.channel.ChannelDelegationCert;
import org.zerionproject.app.api.channel.ChannelManager;
import org.zerionproject.app.api.channel.ChannelPost;
import org.zerionproject.app.api.channel.ChannelState;
import org.zerionproject.core.api.event.EventBus;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ChannelScreenDesignTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final long HOUR = 60L * 60L * 1000L;

	static final List<Runnable> io = new ArrayList<>();
	static ChannelManager manager;

	public static class ProbeFeed extends ChannelFeedActivity {

		@Override
		public void injectActivity(ActivityComponent component) {
			super.injectActivity(component);
			channelManager = manager;
			eventBus = mock(EventBus.class);
			notificationManager = mock(AndroidNotificationManager.class);
			ioExecutor = io::add;
		}
	}

	public static class ProbePending
			extends ChannelPendingApplicationsActivity {

		@Override
		public void injectActivity(ActivityComponent component) {
			super.injectActivity(component);
			channelManager = manager;
			ioExecutor = io::add;
		}
	}

	private final byte[] channelId = new byte[32];
	private ProbeFeed feed;

	@Before
	public void setUp() {
		ShadowDialog.reset();
	}

	private ChannelState state(boolean owner, long pinned, boolean approval) {
		return new ChannelState(channelId, new byte[16], new byte[32],
				new byte[0], "Night Signals", "", null, HOUR, !approval,
				null, "", 1L, owner, 0L, null, null,
				Collections.<ChannelDelegationCert>emptyList(),
				Collections.<Long>emptyList(), 0L, null, pinned, approval);
	}

	private void stub(ChannelState s, int waiting, ChannelPost... posts)
			throws Exception {
		io.clear();
		manager = mock(ChannelManager.class);
		when(manager.getChannel(any())).thenReturn(s);
		when(manager.getRecentPosts(any(), anyLong()))
				.thenReturn(Arrays.asList(posts));
		when(manager.canPost(any())).thenReturn(s.weArePublisher());
		when(manager.getCommentExceptions(any()))
				.thenReturn(Collections.emptySet());
		when(manager.getMyChannelPublicKey(any())).thenReturn(key((byte) 5));
		when(manager.areDiscussionsEnabled(any())).thenReturn(true);
		when(manager.refreshChannelTick(any())).thenReturn(true);
		List<ChannelApplication> apps = new ArrayList<>();
		for (int i = 0; i < waiting; i++) {
			apps.add(new ChannelApplication("Lark", key((byte) (20 + i)),
					new byte[0], new byte[32], 0L,
					ChannelApplication.Status.PENDING, null, null));
		}
		when(manager.listPendingApplications(any())).thenReturn(apps);
	}

	private ProbeFeed open() {
		Intent i = ChannelFeedActivity.intent(
				ApplicationProvider.getApplicationContext(), channelId);
		i.setClass(ApplicationProvider.getApplicationContext(),
				ProbeFeed.class);
		feed = SelectedLook.start(Robolectric.buildActivity(ProbeFeed.class,
				i), AppCompatDelegate.MODE_NIGHT_UNSPECIFIED);
		runIo();
		return feed;
	}

	private static ChannelPost post(long seq, String body) {
		return new ChannelPost(new byte[32], seq, new byte[32],
				System.currentTimeMillis() / HOUR * HOUR, body,
				Collections.emptyList(), 0L, new byte[64], true, null, null,
				false, ChannelPost.FORMAT_V2, null);
	}

	@Test
	public void theOwnerSeesTheCardThatTheirPhoneKeepsTheChannelAvailable()
			throws Exception {
		stub(state(true, -1L, true), 0, post(1L, "Two bridges rotated"));
		ProbeFeed f = open();
		assertEquals(View.VISIBLE,
				f.findViewById(R.id.channelOwnerPanel).getVisibility());
		assertEquals(View.VISIBLE,
				f.findViewById(R.id.channelOwnerCard).getVisibility());
		assertEquals("no requests, no banner", View.GONE,
				f.findViewById(R.id.channelRequestsBanner).getVisibility());
	}

	@Test
	public void waitingRequestsShowABannerWithTheirCountInTheOwnersFeed()
			throws Exception {
		stub(state(true, -1L, true), 3, post(1L, "Two bridges rotated"));
		ProbeFeed f = open();
		View banner = f.findViewById(R.id.channelRequestsBanner);
		assertEquals(View.VISIBLE, banner.getVisibility());
		assertEquals("3", ((TextView) f.findViewById(
				R.id.channelRequestsCount)).getText().toString());
		assertEquals(f.getString(R.string.channels_access_requests_count, 3),
				String.valueOf(banner.getContentDescription()));
	}

	@Test
	public void aSubscriberSeesNeitherTheOwnerCardNorTheRequests()
			throws Exception {
		stub(state(false, -1L, false), 3, post(1L, "Weather window"));
		ProbeFeed f = open();
		assertEquals(View.GONE,
				f.findViewById(R.id.channelOwnerPanel).getVisibility());
		verify(manager, never()).listPendingApplications(any());
	}

	@Test
	public void theOwnerPanelRulesFollowRoleTypingAndCount() {
		assertFalse(ChannelOwnerPanel.panelShown(false));
		assertTrue(ChannelOwnerPanel.panelShown(true));
		assertTrue(ChannelOwnerPanel.cardShown(true, false));
		assertFalse(ChannelOwnerPanel.cardShown(true, true));
		assertFalse(ChannelOwnerPanel.cardShown(false, false));
		assertFalse(ChannelOwnerPanel.requestsShown(true, 0));
		assertTrue(ChannelOwnerPanel.requestsShown(true, 1));
		assertFalse(ChannelOwnerPanel.requestsShown(false, 4));
	}

	@Test
	public void thePinnedPostIsACardWithItsRoleAndTime() throws Exception {
		ChannelPost pinned = post(1L, "Route update: the north trail");
		stub(state(false, 1L, false), 0, pinned, post(2L, "Weather"));
		ProbeFeed f = open();
		View card = f.findViewById(R.id.channelPinnedBanner);
		assertEquals(View.VISIBLE, card.getVisibility());
		assertEquals("Route update: the north trail", ((TextView)
				f.findViewById(R.id.channelPinnedBannerText)).getText()
				.toString());
		assertEquals(CommentedPost.roleAndTime(f, pinned), ((TextView)
				f.findViewById(R.id.channelPinnedBannerMeta)).getText()
				.toString());
		assertTrue(CommentedPost.roleAndTime(f, pinned).startsWith(
				f.getString(R.string.channels_delegations_role_owner)));
		assertEquals("only the owner may unpin", View.GONE,
				f.findViewById(R.id.channelPinnedBannerClose).getVisibility());
	}

	@Test
	public void theOwnerCanUnpinFromThePinnedCard() throws Exception {
		stub(state(true, 1L, false), 0, post(1L, "Route update"));
		ProbeFeed f = open();
		View close = f.findViewById(R.id.channelPinnedBannerClose);
		assertEquals(View.VISIBLE, close.getVisibility());
		close.performClick();
		runIo();
		verify(manager).unpinPost(any());
	}

	@Test
	public void withoutAPinnedPostThereIsNoCard() throws Exception {
		stub(state(true, -1L, false), 0, post(1L, "Route update"));
		ProbeFeed f = open();
		assertEquals(View.GONE,
				f.findViewById(R.id.channelPinnedBanner).getVisibility());
	}

	@Test
	public void thePostMenuListsTheActionsInAFixedOrder() {
		List<SelectionAction> listed = ChannelPostMenu.listed(EnumSet.of(
				SelectionAction.DELETE, SelectionAction.INFO,
				SelectionAction.REPLY, SelectionAction.PIN,
				SelectionAction.COPY));
		assertEquals(Arrays.asList(SelectionAction.REPLY,
				SelectionAction.COPY, SelectionAction.PIN,
				SelectionAction.INFO, SelectionAction.DELETE), listed);
		assertFalse("the menu offers nothing that was not offered",
				ChannelPostMenu.listed(EnumSet.noneOf(SelectionAction.class))
						.iterator().hasNext());
	}

	@Test
	public void theDotsOfAPostOpenItsActionsForTheOwner() throws Exception {
		stub(state(true, -1L, false), 0, post(1L, "Route for Saturday"));
		open();
		holder(0).itemView.findViewById(R.id.channelPostMenu).performClick();
		idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		assertTrue(sheet.isShowing());
		List<String> expected = new ArrayList<>();
		for (SelectionAction a : ChannelPostMenu.listed(EnumSet.of(
				SelectionAction.REPLY, SelectionAction.REACT,
				SelectionAction.COPY, SelectionAction.DELETE,
				SelectionAction.EDIT, SelectionAction.PIN,
				SelectionAction.COMMENTS, SelectionAction.COMMENTS_OFF,
				SelectionAction.INFO))) {
			expected.add(feed.getString(ChannelPostMenu.label(a)));
		}
		assertEquals(expected, labels(sheet));
	}

	@Test
	public void theDotsOfAPostOfferASubscriberNoOwnerActions()
			throws Exception {
		stub(state(false, -1L, false), 0, post(1L, "Route for Saturday"));
		open();
		holder(0).itemView.findViewById(R.id.channelPostMenu).performClick();
		idle();
		List<String> shown = labels(ShadowDialog.getLatestDialog());
		assertFalse(shown.contains(feed.getString(
				R.string.channels_action_delete)));
		assertFalse(shown.contains(feed.getString(
				R.string.channels_action_pin)));
		assertFalse(shown.contains(feed.getString(
				R.string.action_edit_message)));
		assertTrue(shown.contains(feed.getString(R.string.copy_text)));
	}

	@Test
	public void deleteFromThePostMenuStillAsksFirst() throws Exception {
		stub(state(true, -1L, false), 0, post(1L, "Route for Saturday"));
		open();
		holder(0).itemView.findViewById(R.id.channelPostMenu).performClick();
		idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		row(sheet, feed.getString(R.string.channels_action_delete))
				.performClick();
		idle();
		runIo();
		Dialog confirm = ShadowDialog.getLatestDialog();
		assertNotNull(confirm);
		assertTrue(confirm != sheet);
		assertTrue(confirm.isShowing());
		TextView question = confirm.findViewById(R.id.sheetMessage);
		assertEquals(feed.getString(R.string.channels_post_delete_confirm),
				question.getText().toString());
		verify(manager, never()).deletePost(any(), anyLong());
	}

	@Test
	public void theShortIdIsTheStartOfTheSafetyCode() {
		assertEquals("0123456789 1111111111", ChannelPendingApplicationsActivity
				.shortCode("0123456789 1111111111 2222222222 3333333333"));
		assertEquals("0123456789", ChannelPendingApplicationsActivity
				.shortCode("0123456789"));
	}

	@Test
	public void aRequestShowsAShortIdThatOpensTheWholeSafetyCode()
			throws Exception {
		io.clear();
		manager = mock(ChannelManager.class);
		ChannelApplication lark = new ChannelApplication("Lark",
				key((byte) 7), key((byte) 9), new byte[32], 0L,
				ChannelApplication.Status.PENDING, null, null);
		ChannelApplication old = new ChannelApplication("Tern",
				key((byte) 8), new byte[0], new byte[32], 0L,
				ChannelApplication.Status.PENDING, null, null);
		when(manager.listPendingApplications(any()))
				.thenReturn(Arrays.asList(lark, old));
		when(manager.getChannel(any())).thenReturn(state(true, -1L, true));
		ProbePending screen = Robolectric.buildActivity(ProbePending.class,
				ChannelPendingApplicationsActivity.intent(
						ApplicationProvider.getApplicationContext(),
						channelId).setClass(
						ApplicationProvider.getApplicationContext(),
						ProbePending.class)).setup().resume().get();
		runIo();
		RecyclerView list = screen.findViewById(
				R.id.pendingApplicationsRecycler);
		list.measure(View.MeasureSpec.makeMeasureSpec(1080,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				1920, View.MeasureSpec.EXACTLY));
		list.layout(0, 0, 1080, 1920);
		RecyclerView.ViewHolder first =
				list.findViewHolderForAdapterPosition(0);
		RecyclerView.ViewHolder second =
				list.findViewHolderForAdapterPosition(1);
		assertNotNull(first);
		assertNotNull(second);
		String full = ChannelPendingApplicationsActivity.fullCode(lark);
		assertFalse(full.isEmpty());
		TextView id = first.itemView.findViewById(R.id.applicantIdLine);
		assertEquals(View.VISIBLE, id.getVisibility());
		assertEquals(screen.getString(R.string.gh_request_id,
				ChannelPendingApplicationsActivity.shortCode(full)),
				id.getText().toString());
		assertEquals(full, ChannelMember.safetyCode(key((byte) 7),
				key((byte) 9)));
		assertEquals("no code without the second key", View.GONE,
				second.itemView.findViewById(R.id.applicantIdLine)
						.getVisibility());
		id.performClick();
		idle();
		Dialog shown = ShadowDialog.getLatestDialog();
		assertTrue(shown instanceof AlertDialog);
		TextView message = shown.findViewById(android.R.id.message);
		assertNotNull(message);
		assertTrue(message.getText().toString().contains(full));
		assertTrue(message.getText().toString().contains("Lark"));
		verify(manager, never()).approveApplication(any(), any());
		verify(manager, never()).denyApplication(any(), any());
	}

	private static List<String> labels(Dialog sheet) {
		assertNotNull(sheet);
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		assertNotNull(rows);
		List<String> out = new ArrayList<>();
		for (int i = 0; i < rows.getChildCount(); i++) {
			TextView label = rows.getChildAt(i).findViewById(
					R.id.actionLabel);
			if (label != null) out.add(label.getText().toString());
		}
		return out;
	}

	private static View row(Dialog sheet, String label) {
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		for (int i = 0; i < rows.getChildCount(); i++) {
			TextView t = rows.getChildAt(i).findViewById(R.id.actionLabel);
			if (t != null && label.equals(t.getText().toString())) {
				return rows.getChildAt(i);
			}
		}
		throw new AssertionError(label);
	}

	private RecyclerView.ViewHolder holder(int position) {
		RecyclerView list = feed.findViewById(R.id.channelFeedRecycler);
		list.measure(View.MeasureSpec.makeMeasureSpec(1080,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				1920, View.MeasureSpec.EXACTLY));
		list.layout(0, 0, 1080, 1920);
		RecyclerView.ViewHolder h =
				list.findViewHolderForAdapterPosition(position);
		assertNotNull("no holder at " + position, h);
		return h;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static void runIo() {
		idle();
		for (int round = 0; round < 20 && !io.isEmpty(); round++) {
			List<Runnable> pending = new ArrayList<>(io);
			io.clear();
			for (Runnable r : pending) r.run();
			idle();
		}
		idle();
	}

	private static byte[] key(byte b) {
		byte[] k = new byte[32];
		Arrays.fill(k, b);
		return k;
	}
}
