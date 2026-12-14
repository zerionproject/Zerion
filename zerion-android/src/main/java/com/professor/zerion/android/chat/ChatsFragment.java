package com.professor.zerion.android.chat;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.util.ActionSheet;
import com.professor.zerion.android.util.ConfirmSheet;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.channel.ChannelFeedActivity;
import com.professor.zerion.android.contact.request.RequestsEntry;
import com.professor.zerion.android.conversation.ConversationActivity;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.grouptr.GroupTrConversationActivity;
import com.professor.zerion.android.homelist.HomeList;
import com.professor.zerion.android.homelist.HomeListAdapter;
import com.professor.zerion.android.homelist.HomeItem;
import com.professor.zerion.android.homelist.HomeRow;
import com.professor.zerion.android.homelist.HomeSection;
import com.professor.zerion.android.contact.add.remote.AddContactActivity;
import com.professor.zerion.android.navdrawer.ConnectionChip;
import com.professor.zerion.android.navdrawer.ConnectionStatusViewModel;
import com.professor.zerion.android.navdrawer.NetworkStatusActivity;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.zerionproject.core.api.contact.event.PendingContactAddedEvent;
import org.zerionproject.core.api.contact.event.PendingContactRemovedEvent;
import org.zerionproject.core.api.contact.request.ContactRequestManager;
import org.zerionproject.core.api.contact.request.event.ContactRequestEvent;
import org.zerionproject.core.api.contact.request.event.ContactRequestsChangedEvent;
import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.zerionproject.core.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.annotation.StringRes;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;

import static com.professor.zerion.android.conversation.ConversationActivity.CONTACT_ID;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ChatsFragment extends BaseFragment
		implements HomeListAdapter.Listener {

	public static final String TAG = ChatsFragment.class.getName();

	@Inject
	ViewModelProvider.Factory viewModelFactory;
	@Inject
	@IoExecutor
	Executor ioExecutor;
	@Inject
	ContactRequestManager contactRequestManager;
	@Inject
	EventBus eventBus;
	@Inject
	@DatabaseExecutor
	Executor dbExecutor;

	ChatsViewModel viewModel;
	LiveData<ConnectionChip.State> connectionState = new MutableLiveData<>();
	LiveData<Integer> bootstrapPercent = new MutableLiveData<>(0);

	@Nullable
	private HomeList home;
	@Nullable
	private ConnectionCard connectionCard;
	@Nullable
	private View listHolder;
	@Nullable
	private View emptyView;
	@Nullable
	private TextView emptyHeading;
	@Nullable
	private RequestsEntry requestsEntry;
	private final EventListener requestEvents = e -> {
		RequestsEntry entry = requestsEntry;
		if (entry != null && (e instanceof ContactRequestEvent
				|| e instanceof ContactRequestsChangedEvent
				|| e instanceof PendingContactAddedEvent
				|| e instanceof PendingContactRemovedEvent)) {
			entry.refresh();
		}
	};

	public static ChatsFragment newInstance() {
		Bundle args = new Bundle();
		ChatsFragment fragment = new ChatsFragment();
		fragment.setArguments(args);
		return fragment;
	}

	@Override
	public String getUniqueTag() {
		return TAG;
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
		viewModel = new ViewModelProvider(this, viewModelFactory)
				.get(ChatsViewModel.class);
		ConnectionStatusViewModel status = new ViewModelProvider(
				requireActivity(), viewModelFactory)
				.get(ConnectionStatusViewModel.class);
		connectionState = status.getState();
		bootstrapPercent = status.getBootstrapPercent();
	}

	@Nullable
	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		requireActivity().setTitle(R.string.chats_button);

		HomeList list = HomeList.inflate(inflater, container, this,
				ioExecutor, R.drawable.ic_chat, R.string.no_chats,
				R.string.no_contacts_action);
		home = list;
		View contentView = inflater.inflate(R.layout.view_chats_home,
				container, false);
		ViewGroup holder = contentView.findViewById(R.id.chatsHomeList);
		holder.addView(list.getView());
		listHolder = holder;
		emptyView = contentView.findViewById(R.id.hmChatsEmpty);
		emptyHeading = contentView.findViewById(R.id.hmEmptyHeading);
		View card = contentView.findViewById(R.id.hmConnectionCard);
		connectionCard = new ConnectionCard(card);
		card.setOnClickListener(v -> startActivity(new Intent(
				requireActivity(), NetworkStatusActivity.class)));
		contentView.findViewById(R.id.hmEmptyScan).setOnClickListener(v ->
				openAddContact(AddContactActivity.OPEN_QR));
		contentView.findViewById(R.id.hmEmptyInvite).setOnClickListener(v ->
				openAddContact(AddContactActivity.OPEN_INVITE));
		requestsEntry = new RequestsEntry(requireActivity(),
				contentView.findViewById(R.id.contactRequestsEntry),
				contactRequestManager, dbExecutor);

		viewModel.getItems().observe(getViewLifecycleOwner(),
				items -> showChats());
		viewModel.getMeshRunning().observe(getViewLifecycleOwner(),
				running -> showConnection());
		bootstrapPercent.observe(getViewLifecycleOwner(),
				percent -> showConnection());
		connectionState.observe(getViewLifecycleOwner(), state -> {
			viewModel.refreshMesh();
			showConnection();
			showChats();
		});
		viewModel.getContactDeleted().observeEvent(getViewLifecycleOwner(),
				deleted -> Toast.makeText(requireContext(), deleted
						? R.string.contact_deleted_toast
						: R.string.contact_delete_failed,
						Toast.LENGTH_SHORT).show());

		return contentView;
	}

	@Override
	public void onStart() {
		super.onStart();
		viewModel.load();
		eventBus.addListener(requestEvents);
		RequestsEntry entry = requestsEntry;
		if (entry != null) entry.refresh();
	}

	@Override
	public void onStop() {
		super.onStop();
		eventBus.removeListener(requestEvents);
	}

	@Override
	public void onDestroyView() {
		requestsEntry = null;
		home = null;
		connectionCard = null;
		listHolder = null;
		emptyView = null;
		emptyHeading = null;
		super.onDestroyView();
	}

	private void openAddContact(int open) {
		Intent i = new Intent(requireActivity(), AddContactActivity.class);
		i.putExtra(AddContactActivity.EXTRA_OPEN, open);
		startActivity(i);
	}

	private void showConnection() {
		ConnectionCard card = connectionCard;
		if (card == null) return;
		Integer percent = bootstrapPercent.getValue();
		Boolean mesh = viewModel.getMeshRunning().getValue();
		card.bind(connectionState.getValue(), percent == null ? 0 : percent,
				mesh != null && mesh);
	}

	private void showChats() {
		HomeList list = home;
		List<ChatItem> items = viewModel.getItems().getValue();
		if (list == null || items == null) return;
		ConnectionChip.State state = connectionState.getValue();
		boolean none = items.isEmpty();
		if (listHolder != null) {
			listHolder.setVisibility(none ? View.GONE : View.VISIBLE);
		}
		if (emptyView != null) {
			emptyView.setVisibility(none ? View.VISIBLE : View.GONE);
		}
		if (emptyHeading != null) emptyHeading.setText(emptyHeading(state));
		list.show(rows(items, state == ConnectionChip.State.OFFLINE_MODE));
	}

	@StringRes
	static int emptyHeading(@Nullable ConnectionChip.State state) {
		if (state == null) return R.string.hm_empty_heading_plain;
		switch (state) {
			case CONNECTED:
				return R.string.hm_empty_heading_connected;
			case CONNECTING:
				return R.string.hm_empty_heading_connecting;
			case NO_INTERNET:
				return R.string.hm_empty_heading_no_internet;
			case OFFLINE_MODE:
				return R.string.hm_empty_heading_offline_mode;
			case OFFLINE:
				return R.string.hm_empty_heading_offline;
			case PAUSED:
				return R.string.hm_empty_heading_paused;
			case CLOCK:
				return R.string.hm_empty_heading_clock;
			default:
				return R.string.hm_empty_heading_plain;
		}
	}

	private List<HomeItem> rows(List<ChatItem> items, boolean offlineMode) {
		List<HomeItem> rows = new ArrayList<>(items.size() + 2);
		if (!offlineMode) {
			for (ChatItem item : items) rows.add(row(item, false));
			return rows;
		}
		List<HomeItem> nearby = new ArrayList<>();
		List<HomeItem> unreachable = new ArrayList<>();
		for (ChatItem item : items) {
			if (item.isNearby()) nearby.add(row(item, true));
			else unreachable.add(row(item, true));
		}
		if (!nearby.isEmpty()) {
			rows.add(new HomeSection("nearby",
					getString(R.string.hm_section_nearby)));
			rows.addAll(nearby);
		}
		if (!unreachable.isEmpty()) {
			rows.add(new HomeSection("unreachable",
					getString(R.string.hm_section_unreachable)));
			rows.addAll(unreachable);
		}
		return rows;
	}

	private HomeRow row(ChatItem item, boolean offlineMode) {
		String key;
		String status;
		HomeRow.Presence presence = HomeRow.Presence.NONE;
		byte[] blob = item.getBlobId();
		switch (item.getType()) {
			case GROUP:
				key = "group:" + (blob == null ? ""
						: StringUtils.toHexString(blob));
				status = getString(R.string.chat_type_group);
				break;
			case CHANNEL:
				key = "channel:" + (blob == null ? ""
						: StringUtils.toHexString(blob));
				status = getString(R.string.chat_type_channel);
				break;
			default:
				key = "contact:" + item.getContactId();
				boolean reachable = offlineMode ? item.isNearby()
						: item.isOnline();
				if (offlineMode) {
					status = getString(reachable ? R.string.hm_row_nearby
							: R.string.contact_connection_tor_offline_mode);
				} else {
					status = getString(reachable
							? R.string.online : R.string.offline);
				}
				presence = reachable ? HomeRow.Presence.ONLINE
						: HomeRow.Presence.OFFLINE;
				break;
		}
		return HomeRow.builder(key, item.getName())
				.avatar(item.getAvatarHeader())
				.time(item.getTime())
				.preview(null, status)
				.unread(item.getUnread())
				.pinned(item.isPinned())
				.muted(item.isMuted())
				.presence(presence)
				.payload(item)
				.build();
	}

	@Override
	public void onRowClick(HomeRow row) {
		if (!(row.getPayload() instanceof ChatItem)) return;
		ChatItem item = (ChatItem) row.getPayload();
		Intent i;
		switch (item.getType()) {
			case GROUP:
				byte[] gid = item.getBlobId();
				if (gid == null) return;
				i = GroupTrConversationActivity.intent(requireActivity(), gid);
				break;
			case CHANNEL:
				byte[] cid = item.getBlobId();
				if (cid == null) return;
				i = ChannelFeedActivity.intent(requireActivity(), cid);
				break;
			default:
				i = new Intent(requireActivity(), ConversationActivity.class);
				i.putExtra(CONTACT_ID, item.getContactId());
				break;
		}
		startActivity(i);
	}

	@Override
	public boolean onRowLongClick(HomeRow row, View anchor) {
		if (!(row.getPayload() instanceof ChatItem)) return false;
		ChatItem item = (ChatItem) row.getPayload();
		if (item.getType() != ChatItem.Type.CONTACT) return false;
		int contactId = item.getContactId();

		new ActionSheet(requireContext())
				.title(item.getName())
				.action(R.drawable.ic_pin, item.isPinned()
						? R.string.unpin_conversation
						: R.string.pin_conversation, () -> togglePin(contactId))
				.action(R.drawable.ic_edit, R.string.set_contact_alias,
						() -> showRenameDialog(contactId, item.getName()))
				.danger(R.drawable.ic_delete, R.string.delete_contact,
						() -> showDeleteDialog(contactId, item.getName()))
				.show();
		return true;
	}

	private void togglePin(int contactId) {
		if (!isAdded()) return;
		if (!viewModel.togglePin(contactId)) {
			Toast.makeText(requireContext(),
					R.string.max_pinned_conversations,
					Toast.LENGTH_SHORT).show();
		}
	}

	private void showRenameDialog(int contactId, String currentName) {
		if (!isAdded()) return;
		View container = getLayoutInflater()
				.inflate(R.layout.dialog_text_field, null, false);
		TextInputLayout field = container.findViewById(R.id.textFieldLayout);
		field.setHint(R.string.set_contact_alias_hint);
		TextInputEditText input = container.findViewById(R.id.textFieldInput);
		input.setText(currentName);
		input.setSelection(input.length());

		new SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.set_contact_alias)
				.setView(container)
				.setPositiveButton(R.string.change, (d, w) ->
						viewModel.setAlias(contactId,
								String.valueOf(input.getText())))
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void showDeleteDialog(int contactId, String name) {
		if (!isAdded()) return;
		new ConfirmSheet(requireContext())
				.icon(R.drawable.ic_close, true)
				.title(getString(R.string.delete_contact_title, name))
				.message(getString(R.string.delete_contact_message, name))
				.danger(R.string.delete_contact,
						() -> viewModel.deleteContact(contactId))
				.secondary(R.string.cancel, null)
				.show();
	}
}
