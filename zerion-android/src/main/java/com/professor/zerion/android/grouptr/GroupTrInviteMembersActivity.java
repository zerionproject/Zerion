package com.professor.zerion.android.grouptr;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.util.DisplayNames;

import org.zerionproject.core.api.connection.ConnectionRegistry;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.zerionproject.core.api.plugin.event.ContactConnectedEvent;
import org.zerionproject.core.api.plugin.event.ContactDisconnectedEvent;
import org.zerionproject.core.util.StringUtils;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import javax.inject.Inject;

public class GroupTrInviteMembersActivity extends ZerionActivity
		implements EventListener {

	private static final String EXTRA_GROUP_ID = "groupId";
	private static final String EXTRA_MEMBER_MODE = "memberMode";

	@Inject
	GroupTrManager groupTrManager;
	@Inject
	ContactManager contactManager;
	@Inject
	ConnectionRegistry connectionRegistry;
	@Inject
	EventBus eventBus;
	@Inject
	@IoExecutor
	Executor ioExecutor;

	private byte[] groupId;
	private boolean memberMode;
	private LinearLayout listContainer;
	private TextView emptyView;
	private TextView subtitle;
	private TextView selectedChip;
	private MaterialButton sendButton;
	private String query = "";
	private final Set<byte[]> existingPubKeys = new HashSet<>();
	private final List<Contact> selected = new ArrayList<>();
	private final Set<ContactId> outdated = new HashSet<>();
	private final Set<ContactId> joined = new HashSet<>();
	private final Map<ContactId, Row> rows = new HashMap<>();

	private static final class Row {
		final View view;
		final TextView state;
		final String name;
		final boolean invitable;

		Row(View view, TextView state, String name, boolean invitable) {
			this.view = view;
			this.state = state;
			this.name = name;
			this.invitable = invitable;
		}
	}

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		String hex = getIntent().getStringExtra(EXTRA_GROUP_ID);
		if (hex == null) {
			finish();
			return;
		}
		try {
			groupId = StringUtils.fromHexString(hex);
		} catch (Exception e) {
			finish();
			return;
		}
		memberMode = getIntent().getBooleanExtra(EXTRA_MEMBER_MODE, false);

		setContentView(R.layout.activity_grouptr_invite_members);
		MaterialToolbar toolbar = findViewById(R.id.toolbar);
		toolbar.setNavigationOnClickListener(v -> finish());
		setTitle(memberMode ? R.string.grouptr_invite_contacts
				: R.string.grouptr_invite_members_title);
		((TextView) findViewById(R.id.inviteTitle)).setText(memberMode
				? R.string.grouptr_invite_contacts
				: R.string.grouptr_invite_members_title);
		subtitle = findViewById(R.id.inviteSubtitle);
		selectedChip = findViewById(R.id.selectedChip);
		listContainer = findViewById(R.id.inviteList);
		emptyView = findViewById(R.id.inviteEmpty);
		sendButton = findViewById(R.id.sendInvitesButton);
		sendButton.setOnClickListener(v -> onConfirm());
		EditText search = findViewById(R.id.inviteSearch);
		search.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count,
					int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				query = s.toString();
				applyFilter();
			}
		});
		showSelection();

		loadContacts();
	}

	@Override
	public void onStart() {
		super.onStart();
		if (groupId == null) return;
		eventBus.addListener(this);
		refreshPresence();
	}

	@Override
	public void onStop() {
		super.onStop();
		if (groupId == null) return;
		eventBus.removeListener(this);
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof ContactConnectedEvent) {
			ContactId id = ((ContactConnectedEvent) e).getContactId();
			runOnUiThread(() -> showPresence(id, true));
		} else if (e instanceof ContactDisconnectedEvent) {
			ContactId id = ((ContactDisconnectedEvent) e).getContactId();
			runOnUiThread(() -> showPresence(id, false));
		}
	}

	private void refreshPresence() {
		List<ContactId> ids = new ArrayList<>(rows.keySet());
		if (ids.isEmpty()) return;
		ioExecutor.execute(() -> {
			Set<ContactId> online = new HashSet<>();
			for (ContactId id : ids) {
				if (connectionRegistry.isConnected(id)) online.add(id);
			}
			runOnUiThread(() -> {
				for (ContactId id : ids) showPresence(id, online.contains(id));
			});
		});
	}

	private void showPresence(ContactId id, boolean online) {
		Row row = rows.get(id);
		if (row == null || !row.invitable) return;
		row.state.setText(online ? R.string.online : R.string.offline);
	}

	static boolean matches(String name, String query) {
		String wanted = query.trim().toLowerCase(Locale.getDefault());
		if (wanted.isEmpty()) return true;
		return name.toLowerCase(Locale.getDefault()).contains(wanted);
	}

	private void applyFilter() {
		int shown = 0;
		for (Row row : rows.values()) {
			boolean match = matches(row.name, query);
			row.view.setVisibility(match ? View.VISIBLE : View.GONE);
			if (match) shown++;
		}
		listContainer.setVisibility(shown > 0 ? View.VISIBLE : View.GONE);
		emptyView.setVisibility(shown > 0 ? View.GONE : View.VISIBLE);
		emptyView.setText(rows.isEmpty() ? R.string.grouptr_no_candidates
				: R.string.gc_search_no_match);
	}

	private void showSelection() {
		int n = selected.size();
		sendButton.setEnabled(n > 0);
		sendButton.setText(n > 0
				? getString(R.string.gc_send_invites_count, n)
				: getString(R.string.grouptr_invite_confirm));
		selectedChip.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
		if (n > 0) {
			selectedChip.setText(getResources().getQuantityString(
					R.plurals.gc_selected_count, n, n));
		}
	}

	private void loadContacts() {
		ioExecutor.execute(() -> {
			List<Contact> contacts;
			GroupTrState state = null;
			Set<ContactId> older = new HashSet<>();
			Set<ContactId> members = new HashSet<>();
			Set<ContactId> online = new HashSet<>();
			try {
				contacts = new ArrayList<>(contactManager.getContacts());
				state = groupTrManager.getGroup(groupId);
				boolean groupKeys = state != null && state.usesGroupKeys();
				if (groupKeys) {
					java.util.Map<String, ContactId> bound =
							groupTrManager.getMemberContacts(groupId);
					if (bound != null) members.addAll(bound.values());
				}
				for (Contact c : contacts) {
					if (memberMode && !groupTrManager.canReceiveMemberInvite(
							groupId, c.getId())) {
						older.add(c.getId());
					} else if (!memberMode && groupKeys
							&& !groupTrManager.canJoinGroup(groupId,
							c.getId())) {
						older.add(c.getId());
					}
					if (connectionRegistry.isConnected(c.getId())) {
						online.add(c.getId());
					}
				}
			} catch (DbException e) {
				contacts = new ArrayList<>();
			}
			final GroupTrState finalState = state;
			final List<Contact> finalContacts = contacts;
			runOnUiThread(() -> {
				outdated.clear();
				outdated.addAll(older);
				joined.clear();
				joined.addAll(members);
				renderList(finalContacts, finalState, online);
			});
		});
	}

	private void renderList(List<Contact> contacts, @Nullable GroupTrState s,
			Set<ContactId> online) {
		existingPubKeys.clear();
		if (s != null) {
			for (org.zerionproject.app.api.grouptr.GroupTrMember m :
					s.getMembers()) {
				existingPubKeys.add(m.getPubKey());
			}
			existingPubKeys.add(s.getCreatorPubKey());
			int members = s.getMembers().size();
			subtitle.setText(getString(R.string.gc_two_parts,
					GroupTrListFragment.groupName(getResources(), s.getName()),
					getResources().getQuantityString(
							R.plurals.grouptr_member_count, members,
							members)));
			subtitle.setVisibility(View.VISIBLE);
		}
		listContainer.removeAllViews();
		rows.clear();
		selected.clear();
		LayoutInflater inflater = LayoutInflater.from(this);
		for (Contact c : contacts) {
			byte[] pk = c.getAuthor().getPublicKey().getEncoded();
			if (containsKey(existingPubKeys, pk)) continue;
			if (joined.contains(c.getId())) continue;
			listContainer.addView(buildRow(inflater, c,
					!outdated.contains(c.getId()),
					online.contains(c.getId())));
		}
		showSelection();
		applyFilter();
	}

	private boolean containsKey(Set<byte[]> set, byte[] key) {
		for (byte[] k : set) {
			if (java.util.Arrays.equals(k, key)) return true;
		}
		return false;
	}

	private View buildRow(LayoutInflater inflater, Contact c,
			boolean invitable, boolean online) {
		View row = inflater.inflate(R.layout.list_item_grouptr_invite_contact,
				listContainer, false);
		String name = nameFor(c);
		TextView avatar = row.findViewById(R.id.inviteAvatar);
		avatar.setText(GroupTrSenderLabel.initial(name, null));
		TextView nameView = row.findViewById(R.id.inviteName);
		nameView.setText(name);
		TextView state = row.findViewById(R.id.inviteState);
		if (invitable) {
			state.setText(online ? R.string.online : R.string.offline);
		} else {
			state.setText(R.string.grouptr_member_invite_contact_outdated);
		}
		CheckBox cb = row.findViewById(R.id.inviteCheck);
		cb.setContentDescription(name);
		cb.setEnabled(invitable);
		row.setEnabled(invitable);
		cb.setOnCheckedChangeListener((b, checked) -> {
			if (checked) {
				if (!selected.contains(c)) selected.add(c);
			} else {
				selected.remove(c);
			}
			showSelection();
		});
		row.setOnClickListener(v -> {
			if (invitable) cb.setChecked(!cb.isChecked());
		});
		rows.put(c.getId(), new Row(row, state, name, invitable));
		return row;
	}

	private String nameFor(Contact c) {
		String alias = c.getAlias();
		if (alias != null && !alias.isEmpty()) {
			return DisplayNames.clean(alias);
		}
		return DisplayNames.clean(c.getAuthor().getName());
	}

	static String nameSentToGroup(Contact c) {
		return c.getAuthor().getName();
	}

	private void onConfirm() {
		if (selected.isEmpty()) return;
		sendButton.setEnabled(false);
		final List<Contact> snapshot = new ArrayList<>(selected);
		ioExecutor.execute(() -> {
			int ok = 0;
			boolean nameTooLong = false;
			final StringBuilder failures = new StringBuilder();
			for (Contact c : snapshot) {
				try {
					byte[] pk = c.getAuthor().getPublicKey().getEncoded();
					if (memberMode) {
						groupTrManager.inviteContactAsMember(groupId,
								c.getId());
					} else {
						groupTrManager.inviteContactToGroup(groupId,
								c.getId(), pk, nameSentToGroup(c));
					}
					ok++;
				} catch (GroupTrAuthException e) {
					if (e.getReason()
							== GroupTrAuthException.Reason.NAME_TOO_LONG) {
						nameTooLong = true;
					}
					if (failures.length() > 0) failures.append(", ");
					failures.append(nameFor(c));
				} catch (Exception e) {
					if (failures.length() > 0) failures.append(", ");
					failures.append(nameFor(c));
				}
			}
			final int okFinal = ok;
			final boolean hasFailures = failures.length() > 0;
			final String failureSummary = nameTooLong
					? getString(R.string.name_too_long) : failures.toString();
			runOnUiThread(() -> {
				if (!hasFailures) {
					Toast.makeText(this,
							getResources().getQuantityString(
									R.plurals.grouptr_invite_sent,
									okFinal, okFinal),
							Toast.LENGTH_SHORT).show();
					Intent i = GroupTrConversationActivity.intent(this, groupId);
					i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
					startActivity(i);
					finish();
				} else {
					new com.professor.zerion.android.security.SecureAlertDialogBuilder(this)
							.setTitle(R.string.grouptr_invite_partial)
							.setMessage(failureSummary)
							.setPositiveButton(android.R.string.ok, null)
							.show();
					sendButton.setEnabled(true);
				}
			});
		});
	}

	public static Intent intent(Context ctx, byte[] gid) {
		Intent i = new Intent(ctx, GroupTrInviteMembersActivity.class);
		i.putExtra(EXTRA_GROUP_ID, StringUtils.toHexString(gid));
		return i;
	}

	public static Intent memberIntent(Context ctx, byte[] gid) {
		Intent i = intent(ctx, gid);
		i.putExtra(EXTRA_MEMBER_MODE, true);
		return i;
	}
}
