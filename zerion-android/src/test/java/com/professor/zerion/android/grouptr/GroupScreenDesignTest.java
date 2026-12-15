package com.professor.zerion.android.grouptr;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.conversation.DaySeparators;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.GroupTrPost;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.app.api.grouptr.MemberRole;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.crypto.SignaturePublicKey;
import org.zerionproject.core.api.identity.Author;
import org.zerionproject.core.api.identity.AuthorId;
import org.zerionproject.core.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

import javax.annotation.Nullable;

import androidx.appcompat.widget.AppCompatImageButton;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class GroupScreenDesignTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static Context ctx() {
		return new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
				R.style.ZerionTheme_NoActionBar);
	}

	private static final class Stub implements GroupTrPostAdapter.Callback {

		@Override
		public boolean isMine(GroupTrPost p) {
			return false;
		}

		@Override
		public void bindSender(TextView tv, GroupTrPost p) {
			tv.setText(p.getSenderName());
		}

		@Override
		public void onImageClick(GroupTrPost p, byte[] bytes,
				@Nullable String mime) {
		}

		@Override
		public void onVideoClick(GroupTrPost p, byte[] bytes,
				@Nullable String mime) {
		}

		@Override
		public void onVoiceClick(AppCompatImageButton btn, byte[] audio) {
		}

		@Nullable
		@Override
		public Bitmap videoThumb(byte[] videoBytes) {
			return null;
		}

		@Override
		public String formatTime(long ts) {
			return "08:41";
		}

		@Override
		public String formatDuration(long ms) {
			return "0:01";
		}

		@Override
		public void onPostLongClick(GroupTrPost p) {
		}

		@Override
		public boolean onPostClick(GroupTrPost p) {
			return false;
		}

		@Override
		public boolean isSelected(GroupTrPost p) {
			return false;
		}

		@Override
		public boolean selecting() {
			return false;
		}

		@Override
		public String quoteAuthor(GroupTrPost p) {
			return "";
		}

		@Override
		public void onQuoteClick(byte[] postId) {
		}
	}

	private static long at(int daysBack, int hour) {
		Calendar c = Calendar.getInstance();
		c.add(Calendar.DAY_OF_YEAR, -daysBack);
		c.set(Calendar.HOUR_OF_DAY, hour);
		c.set(Calendar.MINUTE, 0);
		c.set(Calendar.SECOND, 0);
		c.set(Calendar.MILLISECOND, 0);
		return c.getTimeInMillis();
	}

	private static GroupTrPost post(int n, long time) {
		byte[] id = new byte[32];
		id[0] = (byte) n;
		return new GroupTrPost(id, new byte[32], "Juno",
				("post " + n).getBytes(StandardCharsets.UTF_8), time, 1L,
				false);
	}

	@Test
	public void aDaySeparatorSitsAboveTheFirstPostOfEachDayOnly() {
		Context ctx = ctx();
		RecyclerView list = new RecyclerView(ctx);
		list.setLayoutManager(new LinearLayoutManager(ctx));
		GroupTrPostAdapter adapter = new GroupTrPostAdapter(new Stub());
		list.setAdapter(adapter);
		DaySeparators.install(list, adapter, adapter::timeAt);
		adapter.setPosts(Arrays.asList(post(1, at(2, 9)), post(2, at(2, 10)),
				post(3, at(1, 8)), post(4, at(0, 7)), post(5, at(0, 9))));
		list.measure(View.MeasureSpec.makeMeasureSpec(1080,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				8000, View.MeasureSpec.EXACTLY));
		list.layout(0, 0, 1080, 8000);
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(5, list.getChildCount());
		RecyclerView.ItemDecoration separators = list.getItemDecorationAt(0);
		boolean[] expected = {true, false, true, true, false};
		for (int i = 0; i < list.getChildCount(); i++) {
			View child = list.getChildAt(i);
			int position = list.getChildAdapterPosition(child);
			Rect r = new Rect();
			separators.getItemOffsets(r, child, list,
					new RecyclerView.State());
			assertEquals("position " + position, expected[position],
					r.top > 0);
		}
	}

	@Test
	public void theMembersButtonSaysHowManyMembersTheGroupHas() {
		Context ctx = ctx();
		assertEquals("Group members, 1 member",
				GroupHeader.membersButtonLabel(ctx.getResources(), 1));
		assertEquals("Group members, 5 members",
				GroupHeader.membersButtonLabel(ctx.getResources(), 5));
		assertEquals("Group members, 0 members",
				GroupHeader.membersButtonLabel(ctx.getResources(), -3));
	}

	@Test
	public void theHeaderAvatarUsesTheColourOfTheGroupRowInTheList() {
		byte[] id = new byte[] {(byte) 0xAB, 0x01};
		assertEquals("group:" + StringUtils.toHexString(id),
				GroupHeader.avatarKey(id));
		assertEquals("F", GroupHeader.initial(" field team"));
		assertEquals("?", GroupHeader.initial("   "));
	}

	public static class ProbePicker extends GroupTrInviteMembersActivity {

		static GroupTrManager manager;
		static ContactManager contacts;

		@Override
		public void injectActivity(ActivityComponent component) {
			super.injectActivity(component);
			groupTrManager = manager;
			contactManager = contacts;
			ioExecutor = Runnable::run;
		}
	}

	private final byte[] groupId = getRandomId();
	private final byte[] creatorKey = key((byte) 1);

	private ProbePicker openPicker() throws Exception {
		GroupTrManager m = mock(GroupTrManager.class);
		List<GroupTrMember> members = new ArrayList<>();
		members.add(new GroupTrMember(creatorKey, "Carol", 0L, 0L,
				MemberRole.CREATOR));
		when(m.getGroup(any())).thenReturn(new GroupTrState(groupId,
				"Field Team", new byte[32], creatorKey, "Carol", 0L, 1L, false,
				members));
		ContactManager cm = mock(ContactManager.class);
		List<Contact> all = new ArrayList<>();
		all.add(contact(10, "Mira", (byte) 3));
		all.add(contact(11, "Kestrel", (byte) 4));
		all.add(contact(12, "Wren", (byte) 5));
		when(cm.getContacts()).thenReturn(all);
		ProbePicker.manager = m;
		ProbePicker.contacts = cm;
		Intent i = GroupTrInviteMembersActivity.intent(
				ApplicationProvider.getApplicationContext(), groupId);
		i.setClass(ApplicationProvider.getApplicationContext(),
				ProbePicker.class);
		ProbePicker a = Robolectric.buildActivity(ProbePicker.class, i)
				.setup().get();
		shadowOf(Looper.getMainLooper()).idle();
		return a;
	}

	@Test
	public void theSearchFieldHidesContactsThatDoNotMatch() throws Exception {
		ProbePicker a = openPicker();
		View root = a.getWindow().getDecorView();
		EditText search = a.findViewById(R.id.inviteSearch);
		search.setText("ES");
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(View.VISIBLE, rowOf(root, "Kestrel").getVisibility());
		assertEquals(View.GONE, rowOf(root, "Mira").getVisibility());
		assertEquals(View.GONE, rowOf(root, "Wren").getVisibility());
		search.setText("nobody");
		shadowOf(Looper.getMainLooper()).idle();
		TextView empty = a.findViewById(R.id.inviteEmpty);
		assertEquals(View.VISIBLE, empty.getVisibility());
		assertEquals(a.getString(R.string.gc_search_no_match),
				empty.getText().toString());
		search.setText("");
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(View.VISIBLE, rowOf(root, "Mira").getVisibility());
		assertEquals(View.VISIBLE, rowOf(root, "Wren").getVisibility());
		assertEquals(View.GONE, empty.getVisibility());
	}

	@Test
	public void theSendButtonCountsTheChosenContacts() throws Exception {
		ProbePicker a = openPicker();
		View root = a.getWindow().getDecorView();
		MaterialButton send = a.findViewById(R.id.sendInvitesButton);
		TextView chip = a.findViewById(R.id.selectedChip);
		assertFalse(send.isEnabled());
		assertEquals(a.getString(R.string.grouptr_invite_confirm),
				send.getText().toString());
		assertEquals(View.GONE, chip.getVisibility());
		boxOf(rowOf(root, "Mira")).setChecked(true);
		boxOf(rowOf(root, "Wren")).setChecked(true);
		boxOf(rowOf(root, "Kestrel")).setChecked(true);
		assertTrue(send.isEnabled());
		assertEquals("Send invites (3)", send.getText().toString());
		assertEquals(View.VISIBLE, chip.getVisibility());
		assertEquals(a.getResources().getQuantityString(
				R.plurals.gc_selected_count, 3, 3), chip.getText().toString());
		boxOf(rowOf(root, "Wren")).setChecked(false);
		assertEquals("Send invites (2)", send.getText().toString());
		boxOf(rowOf(root, "Mira")).setChecked(false);
		boxOf(rowOf(root, "Kestrel")).setChecked(false);
		assertFalse(send.isEnabled());
		assertEquals(View.GONE, chip.getVisibility());
	}

	private static View rowOf(View root, String name) {
		View label = findText(root, name);
		assertNotNull(name, label);
		return (View) label.getParent().getParent();
	}

	private static CheckBox boxOf(View row) {
		CheckBox box = findCheckBox(row);
		assertNotNull(box);
		return box;
	}

	@Nullable
	private static CheckBox findCheckBox(View v) {
		if (v instanceof CheckBox) return (CheckBox) v;
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int k = 0; k < g.getChildCount(); k++) {
				CheckBox c = findCheckBox(g.getChildAt(k));
				if (c != null) return c;
			}
		}
		return null;
	}

	@Nullable
	private static View findText(View v, String text) {
		if (v instanceof TextView && !(v instanceof CheckBox)
				&& text.equals(((TextView) v).getText().toString())) {
			return v;
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int k = 0; k < g.getChildCount(); k++) {
				View found = findText(g.getChildAt(k), text);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static Contact contact(int id, String name, byte b) {
		Author a = new Author(new AuthorId(getRandomId()), 1, name,
				new SignaturePublicKey(key(b)));
		return new Contact(new ContactId(id), a, new AuthorId(getRandomId()),
				null, null, true);
	}

	private static byte[] key(byte b) {
		byte[] k = new byte[32];
		Arrays.fill(k, b);
		return k;
	}
}
