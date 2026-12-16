package com.professor.zerion.android.chat;

import android.app.Application;
import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.contact.PinnedContactManager;
import com.professor.zerion.android.conversation.ConversationActivity;
import com.professor.zerion.android.contact.add.remote.AddContactActivity;
import com.professor.zerion.android.homelist.HomeListProbes;
import com.professor.zerion.android.mesh.MeshController;
import com.professor.zerion.android.mesh.MeshPresenceTracker;
import com.professor.zerion.android.navdrawer.ConnectionChip;
import com.professor.zerion.android.navdrawer.NetworkStatusActivity;
import com.professor.zerion.android.profile.TestProfileSession;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.torstart.TorStartDialog;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.zerionproject.app.api.client.MessageTracker.GroupCount;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.identity.AuthorInfo;
import org.zerionproject.app.api.identity.AuthorManager;
import org.zerionproject.core.api.connection.ConnectionRegistry;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.db.TransactionManager;
import org.zerionproject.core.api.contact.request.ContactRequestManager;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.core.api.system.AndroidExecutor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.conversation.ConversationActivity.CONTACT_ID;
import static com.professor.zerion.android.homelist.HomeListProbes.rows;
import static com.professor.zerion.android.homelist.HomeListProbes.text;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.test.TestUtils.getContact;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ChatListRowsTest {

	static {
		TestAndroidKeyStore.register();
	}

	static final List<Runnable> io = new ArrayList<>();
	static final MutableLiveData<List<ChatItem>> shown =
			new MutableLiveData<>();
	static ChatsViewModel model;

	private final Application app = ApplicationProvider.getApplicationContext();
	private final ContactManager contactManager = mock(ContactManager.class);
	private final ConversationManager conversationManager =
			mock(ConversationManager.class);
	private final AuthorManager authorManager = mock(AuthorManager.class);
	private final MeshController meshController = mock(MeshController.class);
	static MutableLiveData<ConnectionChip.State> connection =
			new MutableLiveData<>();
	static MutableLiveData<Integer> bootstrap = new MutableLiveData<>();

	public static class ProbeChats extends ChatsFragment {

		@Override
		public void injectFragment(ActivityComponent component) {
			viewModel = model;
			ioExecutor = io::add;
			dbExecutor = Runnable::run;
			eventBus = mock(EventBus.class);
			contactRequestManager = mock(ContactRequestManager.class);
			connectionState = connection;
			bootstrapPercent = bootstrap;
		}
	}

	private ChatsViewModel realViewModel() {
		return new ChatsViewModel(app, Runnable::run,
				mock(LifecycleManager.class), mock(TransactionManager.class),
				mock(AndroidExecutor.class), contactManager,
				conversationManager, authorManager,
				mock(PinnedContactManager.class),
				mock(ConnectionRegistry.class),
				mock(MeshPresenceTracker.class), meshController,
				mock(EventBus.class));
	}

	private ChatsViewModel fixedViewModel() {
		return new ChatsViewModel(app, Runnable::run,
				mock(LifecycleManager.class), mock(TransactionManager.class),
				mock(AndroidExecutor.class), contactManager,
				conversationManager, authorManager,
				mock(PinnedContactManager.class),
				mock(ConnectionRegistry.class),
				mock(MeshPresenceTracker.class), meshController,
				mock(EventBus.class)) {
			@Override
			LiveData<List<ChatItem>> getItems() {
				return shown;
			}

			@Override
			void load() {
			}
		};
	}

	@Before
	public void setUp() {
		io.clear();
		shown.setValue(null);
		connection = new MutableLiveData<>(ConnectionChip.State.CONNECTED);
		bootstrap = new MutableLiveData<>(0);
		model = fixedViewModel();
	}

	private static ChatItem chat(int id, String name, long time, int unread,
			boolean pinned, boolean online, boolean muted) {
		return new ChatItem(ChatItem.Type.CONTACT, id, null, name, time,
				unread, pinned, online, muted, null);
	}

	private ProbeChats open(ChatItem... items) {
		shown.setValue(Arrays.asList(items));
		ProbeChats chats = new ProbeChats();
		HomeListProbes.host(chats, io);
		return chats;
	}

	private View onlyRow(ProbeChats chats) {
		List<View> rows = rows(chats);
		assertEquals(1, rows.size());
		return rows.get(0);
	}

	@Test
	public void aChatRowKeepsTheTimeApartFromTheName() {
		View row = onlyRow(open(chat(1, "Alex", System.currentTimeMillis(),
				2, false, true, false)));
		assertEquals("Alex", text(row, R.id.homeRowName));
		assertFalse(text(row, R.id.homeRowTime).isEmpty());
		assertEquals(app.getString(R.string.online),
				text(row, R.id.homeRowPreview));
		assertEquals(View.VISIBLE, row.findViewById(R.id.homeRowPresence)
				.getVisibility());
		assertEquals("2", text(row, R.id.homeRowUnread));
	}

	@Test
	public void pinnedAndMutedChatsShowTheirIcons() {
		View row = onlyRow(open(chat(1, "Maya", 1000L, 0, true, false,
				true)));
		assertEquals(View.VISIBLE, row.findViewById(R.id.homeRowPinned)
				.getVisibility());
		assertEquals(View.VISIBLE, row.findViewById(R.id.homeRowMuted)
				.getVisibility());
		assertEquals(app.getString(R.string.offline),
				text(row, R.id.homeRowPreview));
	}

	@Test
	public void theUnreadBadgeStopsAt99() {
		assertEquals("99+", text(onlyRow(open(chat(1, "Alex", 1000L, 300,
				false, false, false))), R.id.homeRowUnread));
	}

	@Test
	public void tappingAChatOpensTheConversation() {
		ProbeChats chats = open(chat(7, "Alex", 1000L, 0, false, false,
				false));
		onlyRow(chats).performClick();
		Intent next = shadowOf(chats.requireActivity())
				.getNextStartedActivity();
		assertNotNull(next);
		assertEquals(ConversationActivity.class.getName(),
				next.getComponent().getClassName());
		assertEquals(7, next.getIntExtra(CONTACT_ID, -1));
	}

	@Test
	public void holdingAChatStillOpensTheContactMenu() {
		ProbeChats chats = open(chat(7, "Alex", 1000L, 0, false, false,
				false));
		assertTrue(onlyRow(chats).performLongClick());
		shadowOf(Looper.getMainLooper()).idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		assertEquals("Alex", String.valueOf(((TextView) sheet.findViewById(
				R.id.sheetTitle)).getText()));
		ViewGroup rows = sheet.findViewById(R.id.sheetRows);
		assertEquals(3, rows.getChildCount());
		assertEquals(app.getString(R.string.pin_conversation),
				String.valueOf(((TextView) rows.getChildAt(0).findViewById(
						R.id.actionLabel)).getText()));
		assertEquals(app.getString(R.string.delete_contact),
				String.valueOf(((TextView) rows.getChildAt(2).findViewById(
						R.id.actionLabel)).getText()));
	}

	private static ChatItem nearbyChat(int id, String name, boolean nearby) {
		return new ChatItem(ChatItem.Type.CONTACT, id, null, name, 1000L, 0,
				false, nearby, false, nearby, null);
	}

	@Test
	public void anEmptyListShowsTheFirstContactScreen() {
		ProbeChats chats = open();
		View root = chats.requireView();
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.hmChatsEmpty).getVisibility());
		assertEquals(View.GONE,
				root.findViewById(R.id.chatsHomeList).getVisibility());
		assertEquals(app.getString(R.string.hm_empty_heading_connected),
				text(root, R.id.hmEmptyHeading));
	}

	@Test
	public void theFirstContactHeadingFollowsTheConnection() {
		ProbeChats chats = open();
		View root = chats.requireView();
		Set<String> said = new HashSet<>();
		for (ConnectionChip.State s : ConnectionChip.State.values()) {
			connection.setValue(s);
			shadowOf(Looper.getMainLooper()).idle();
			String heading = text(root, R.id.hmEmptyHeading);
			assertEquals(app.getString(ChatsFragment.emptyHeading(s)),
					heading);
			said.add(heading);
		}
		assertEquals(ConnectionChip.State.values().length, said.size());
		for (ConnectionChip.State s : ConnectionChip.State.values()) {
			if (s == ConnectionChip.State.CONNECTED) continue;
			assertFalse(s.name(), app.getString(ChatsFragment.emptyHeading(s))
					.contains("connected"));
		}
	}

	@Test
	public void theFirstContactCardsOpenPairingAndInvites() {
		ProbeChats chats = open();
		View root = chats.requireView();
		root.findViewById(R.id.hmEmptyScan).performClick();
		Intent scan = shadowOf(chats.requireActivity())
				.getNextStartedActivity();
		assertNotNull(scan);
		assertEquals(AddContactActivity.class.getName(),
				scan.getComponent().getClassName());
		assertEquals(AddContactActivity.OPEN_QR,
				scan.getIntExtra(AddContactActivity.EXTRA_OPEN, 0));
		root.findViewById(R.id.hmEmptyInvite).performClick();
		Intent invite = shadowOf(chats.requireActivity())
				.getNextStartedActivity();
		assertNotNull(invite);
		assertEquals(AddContactActivity.OPEN_INVITE,
				invite.getIntExtra(AddContactActivity.EXTRA_OPEN, 0));
	}

	@Test
	public void aListWithChatsHidesTheFirstContactScreen() {
		ProbeChats chats = open(chat(1, "Alex", 1000L, 0, false, false,
				false));
		View root = chats.requireView();
		assertEquals(View.GONE,
				root.findViewById(R.id.hmChatsEmpty).getVisibility());
		assertEquals(View.VISIBLE,
				root.findViewById(R.id.chatsHomeList).getVisibility());
	}

	@Test
	public void aConnectedListShowsNoStateCard() {
		ProbeChats chats = open(chat(1, "Alex", 1000L, 0, false, false,
				false));
		assertEquals(View.GONE, chats.requireView().findViewById(
				R.id.hmConnectionCard).getVisibility());
	}

	@Test
	public void theConnectingCardShowsThePercentageAndOpensTheTorSteps() {
		connection.setValue(ConnectionChip.State.CONNECTING);
		bootstrap.setValue(64);
		ProbeChats chats = open(chat(1, "Alex", 1000L, 0, false, false,
				false));
		View card = chats.requireView().findViewById(R.id.hmConnectionCard);
		assertEquals(View.VISIBLE, card.getVisibility());
		assertEquals("64%", text(card, R.id.hmConnectionTitle));
		assertEquals(app.getString(R.string.hm_card_tor_building),
				text(card, R.id.hmConnectionCaption));
		bootstrap.setValue(80);
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals("80%", text(card, R.id.hmConnectionTitle));
		card.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertNull(shadowOf(chats.requireActivity()).getNextStartedActivity());
		assertNotNull(chats.requireActivity().getSupportFragmentManager()
				.findFragmentByTag(TorStartDialog.TAG));
		connection.setValue(ConnectionChip.State.CONNECTED);
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(View.GONE, card.getVisibility());
	}

	@Test
	public void withoutInternetTheCardSaysMessagesStayOnThePhone() {
		connection.setValue(ConnectionChip.State.NO_INTERNET);
		ProbeChats chats = open(chat(1, "Alex", 1000L, 0, false, false,
				false));
		View card = chats.requireView().findViewById(R.id.hmConnectionCard);
		assertEquals(View.VISIBLE, card.getVisibility());
		assertEquals(app.getString(
				R.string.contact_connection_tor_no_internet),
				text(card, R.id.hmConnectionTitle));
		String body = text(card, R.id.hmConnectionBody);
		assertTrue(body, body.contains("stay on this phone"));
		assertTrue(body, body.contains("keeps trying"));
		assertEquals(1, rows(chats).size());
		card.performClick();
		Intent next = shadowOf(chats.requireActivity())
				.getNextStartedActivity();
		assertNotNull(next);
		assertEquals(NetworkStatusActivity.class.getName(),
				next.getComponent().getClassName());
	}

	@Test
	public void offlineModeSplitsTheListIntoNearbyAndNotReachable() {
		connection.setValue(ConnectionChip.State.OFFLINE_MODE);
		ProbeChats chats = open(nearbyChat(1, "Mira", false),
				nearbyChat(2, "Kestrel", true));
		RecyclerView list = HomeListProbes.list(chats);
		assertEquals(4, list.getChildCount());
		assertEquals(app.getString(R.string.hm_section_nearby),
				((TextView) list.getChildAt(0)).getText().toString());
		assertEquals("Kestrel", text(list.getChildAt(1), R.id.homeRowName));
		assertEquals(app.getString(R.string.hm_row_nearby),
				text(list.getChildAt(1), R.id.homeRowPreview));
		assertEquals(app.getString(R.string.hm_section_unreachable),
				((TextView) list.getChildAt(2)).getText().toString());
		assertEquals("Mira", text(list.getChildAt(3), R.id.homeRowName));
		assertEquals(app.getString(
				R.string.contact_connection_tor_offline_mode),
				text(list.getChildAt(3), R.id.homeRowPreview));
		View card = chats.requireView().findViewById(R.id.hmConnectionCard);
		assertEquals(View.VISIBLE, card.getVisibility());
		assertEquals(app.getString(R.string.hm_card_offline_mesh_off),
				text(card, R.id.hmConnectionBody));
		connection.setValue(ConnectionChip.State.CONNECTED);
		shadowOf(Looper.getMainLooper()).idle();
		HomeListProbes.run(io);
		assertEquals(2, HomeListProbes.list(chats).getChildCount());
	}

	@Test
	public void theOfflineCardOnlySaysMeshWhenTheMeshRuns() {
		when(meshController.isRunning()).thenReturn(true);
		ChatsViewModel real = realViewModel();
		real.refreshMesh();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(Boolean.TRUE, real.getMeshRunning().getValue());
		when(meshController.isRunning()).thenReturn(false);
		real.refreshMesh();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(Boolean.FALSE, real.getMeshRunning().getValue());
	}

	@Test
	public void theListLoadsWhichChatsAreMuted() throws Exception {
		Contact c = getContact();
		Contact muted = getContact();
		when(contactManager.getContacts()).thenReturn(
				Arrays.asList(c, muted));
		when(conversationManager.getGroupCount(any())).thenReturn(
				new GroupCount(1, 0, 5L));
		when(authorManager.getAuthorInfo(any(Contact.class))).thenReturn(
				new AuthorInfo(AuthorInfo.Status.UNVERIFIED));
		assertTrue(TestProfileSession.signedInPreferences(app).edit()
				.putBoolean("mute_" + muted.getId().getInt(), true).commit());
		ChatsViewModel real = realViewModel();
		real.load();
		shadowOf(Looper.getMainLooper()).idle();
		List<ChatItem> items = real.getItems().getValue();
		assertNotNull(items);
		assertEquals(2, items.size());
		for (ChatItem item : items) {
			assertEquals(item.getContactId() == muted.getId().getInt(),
					item.isMuted());
		}
		TestProfileSession.signedInPreferences(app).edit()
				.remove("mute_" + muted.getId().getInt()).commit();
	}
}
