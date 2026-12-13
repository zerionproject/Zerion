package com.professor.zerion.android.grouptr;

import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;


import com.google.android.material.materialswitch.MaterialSwitch;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.zerionproject.app.api.grouptr.AdminRequestAvailability;
import org.zerionproject.app.api.grouptr.GroupTrAdminAction;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.app.api.grouptr.MemberInviteAvailability;
import org.zerionproject.app.api.grouptr.MemberRole;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.crypto.SignaturePrivateKey;
import org.zerionproject.core.api.crypto.SignaturePublicKey;
import org.zerionproject.core.api.identity.AuthorId;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.api.identity.LocalAuthor;
import org.zerionproject.core.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class GroupMemberInviteAdminTest {

	static {
		TestAndroidKeyStore.register();
	}

	public static class ProbeAdmin extends GroupTrAdminActivity {

		static GroupTrManager manager;
		static IdentityManager identity;

		@Override
		public void injectActivity(ActivityComponent component) {
			super.injectActivity(component);
			groupTrManager = manager;
			identityManager = identity;
			contactManager = mock(ContactManager.class);
			ioExecutor = Runnable::run;
		}
	}

	private final byte[] groupId = getRandomId();
	private final byte[] creatorKey = key((byte) 1);
	private final byte[] memberKey = key((byte) 2);
	private final byte[] thirdKey = key((byte) 3);

	@Test
	public void theCreatorTurnsMemberInvitesOnWithALabelledSwitch()
			throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		ProbeAdmin a = open(m, creatorKey);

		View row = a.findViewById(R.id.rowMembersMayInvite);
		MaterialSwitch sw = a.findViewById(R.id.membersMayInviteSwitch);
		assertEquals(View.VISIBLE, row.getVisibility());
		assertFalse("off by default", sw.isChecked());
		assertEquals(a.getString(R.string.grouptr_members_may_invite),
				sw.getText().toString());
		assertEquals(View.GONE,
				a.findViewById(R.id.actionInviteContacts).getVisibility());

		sw.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		verify(m).setMembersMayInvite(groupId, true);
	}

	@Test
	public void theSwitchShowsTheSettingInForce() throws Exception {
		ProbeAdmin a = open(manager(MemberInviteAvailability.UNAVAILABLE, 1L),
				creatorKey);
		MaterialSwitch sw = a.findViewById(R.id.membersMayInviteSwitch);
		assertTrue(sw.isChecked());
	}

	@Test
	public void aMemberWhoMayInviteOpensThePickerInMemberMode()
			throws Exception {
		ProbeAdmin a = open(manager(MemberInviteAvailability.ALLOWED, 1L),
				memberKey);

		assertEquals(View.GONE,
				a.findViewById(R.id.rowMembersMayInvite).getVisibility());
		View action = a.findViewById(R.id.actionInviteContacts);
		assertEquals(View.VISIBLE, action.getVisibility());
		assertTrue(action.isEnabled());
		assertEquals(View.GONE,
				a.findViewById(R.id.actionInviteContactsHint).getVisibility());

		drainStarted(a);
		action.performClick();
		Intent next = shadowOf(a).getNextStartedActivity();
		assertNotNull(next);
		assertEquals(GroupTrInviteMembersActivity.class.getName(),
				next.getComponent().getClassName());
		assertTrue(next.getBooleanExtra("memberMode", false));
	}

	@Test
	public void aMemberWithoutTheCreatorAsContactSeesWhyItCannotInvite()
			throws Exception {
		ProbeAdmin a = open(manager(
				MemberInviteAvailability.CREATOR_NOT_A_CONTACT, 1L), memberKey);

		View action = a.findViewById(R.id.actionInviteContacts);
		assertEquals(View.VISIBLE, action.getVisibility());
		assertFalse(action.isEnabled());
		TextView hint = a.findViewById(R.id.actionInviteContactsHint);
		assertEquals(View.VISIBLE, hint.getVisibility());
		assertEquals(a.getString(
				R.string.grouptr_member_invite_needs_creator_contact),
				hint.getText().toString());
		drainStarted(a);
		action.performClick();
		assertEquals(null, shadowOf(a).getNextStartedActivity());
	}

	private static void drainStarted(ProbeAdmin a) {
		while (shadowOf(a).getNextStartedActivity() != null) {
			shadowOf(Looper.getMainLooper()).idle();
		}
	}

	@Test
	public void aCreatorOnAnOlderAppIsExplained() throws Exception {
		ProbeAdmin a = open(manager(
				MemberInviteAvailability.CREATOR_ON_OLDER_VERSION, 1L),
				memberKey);

		TextView hint = a.findViewById(R.id.actionInviteContactsHint);
		assertEquals(a.getString(
				R.string.grouptr_member_invite_creator_outdated),
				hint.getText().toString());
		assertFalse(a.findViewById(R.id.actionInviteContacts).isEnabled());
	}

	@Test
	public void aMemberWithoutTheRightSeesThatOnlyTheCreatorAddsMembers()
			throws Exception {
		ProbeAdmin a = open(manager(MemberInviteAvailability.NOT_ENABLED, 0L),
				memberKey);

		View action = a.findViewById(R.id.actionInviteContacts);
		assertEquals(View.VISIBLE, action.getVisibility());
		assertFalse(action.isEnabled());
		TextView hint = a.findViewById(R.id.actionInviteContactsHint);
		assertEquals(View.VISIBLE, hint.getVisibility());
		assertEquals(a.getString(
				R.string.grouptr_member_invite_creator_only),
				hint.getText().toString());
		assertEquals(View.GONE,
				a.findViewById(R.id.rowMembersMayInvite).getVisibility());
		assertEquals(null, visibleGrantSwitch(a));
	}

	@Test
	public void theCreatorGivesOneMemberTheAddRightWithALabelledSwitch()
			throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		when(m.canReceiveInviterGrant(any(), any())).thenReturn(true);
		ProbeAdmin a = open(m, creatorKey);

		MaterialSwitch sw = visibleGrantSwitch(a);
		assertNotNull(sw);
		assertEquals(a.getString(R.string.grouptr_member_is_admin),
				sw.getText().toString());
		assertTrue(sw.isEnabled());
		assertFalse(sw.isChecked());

		sw.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		verify(m).setInviterGrant(groupId, memberKey, true);
	}

	@Test
	public void theCreatorSeesAndRevokesAGrantedRight() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		when(m.hasInviterGrant(groupId, memberKey)).thenReturn(true);
		ProbeAdmin a = open(m, creatorKey);

		MaterialSwitch sw = visibleGrantSwitch(a);
		assertNotNull(sw);
		assertTrue(sw.isChecked());
		assertTrue("a right can be revoked whatever the member runs",
				sw.isEnabled());
		sw.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		verify(m).setInviterGrant(groupId, memberKey, false);
	}

	@Test
	public void aMemberOnAnOlderAppCannotBeGivenTheRight() throws Exception {
		ProbeAdmin a = open(manager(MemberInviteAvailability.UNAVAILABLE, 0L),
				creatorKey);

		MaterialSwitch sw = visibleGrantSwitch(a);
		assertNotNull(sw);
		assertFalse(sw.isEnabled());
		View row = (View) sw.getParent();
		TextView role = row.findViewById(R.id.memberRole);
		assertTrue(role.getText().toString().contains(a.getString(
				R.string.grouptr_member_invite_contact_outdated)));
	}

	@Test
	public void theMemberMenuOffersNoAdminRole() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		ProbeAdmin a = open(m, creatorKey);
		MaterialSwitch sw = visibleGrantSwitch(a);
		assertNotNull(sw);
		View row = (View) sw.getParent().getParent();
		row.findViewById(R.id.memberMenuButton).performClick();
		shadowOf(Looper.getMainLooper()).idle();

		Dialog d = ShadowDialog.getLatestDialog();
		assertNotNull(d);
		ViewGroup items = d.findViewById(R.id.sheetRows);
		assertEquals(1, items.getChildCount());
		assertEquals(a.getString(R.string.grouptr_member_action_remove),
				((TextView) items.getChildAt(0).findViewById(
						R.id.actionLabel)).getText().toString());
		verify(m, never()).promoteToAdmin(any(), any());
	}

	@Test
	public void anIncognitoGroupShowsTheNameTheUserAppearsUnder()
			throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.NOT_ENABLED, 0L);
		when(m.getIncognitoName(any())).thenReturn("Amber Falcon 27");
		ProbeAdmin a = open(m, memberKey);

		assertEquals(View.VISIBLE,
				a.findViewById(R.id.rowIncognito).getVisibility());
		TextView name = a.findViewById(R.id.incognitoNameText);
		assertEquals(a.getString(R.string.grouptr_incognito_name,
				"Amber Falcon 27"), name.getText().toString());
	}

	@Test
	public void aGroupWithoutIncognitoHidesTheRow() throws Exception {
		ProbeAdmin a = open(manager(MemberInviteAvailability.NOT_ENABLED, 0L),
				memberKey);

		assertEquals(View.GONE,
				a.findViewById(R.id.rowIncognito).getVisibility());
	}

	@Test
	public void theOwnerSeesAnEarlierGrantAsAddOnly() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		when(m.hasInviterGrant(groupId, memberKey)).thenReturn(true);
		when(m.getInviterGrantFlags(any(), any())).thenReturn(1L);
		ProbeAdmin a = open(m, creatorKey);

		String role = roleOf(a, "Mia");
		assertTrue(role, role.contains(a.getString(
				R.string.grouptr_admin_tag_add_only)));
		MaterialSwitch sw = visibleGrantSwitch(a);
		assertNotNull(sw);
		assertTrue(sw.isChecked());
		assertEquals(a.getString(R.string.grouptr_member_is_admin),
				sw.getText().toString());
	}

	@Test
	public void theOwnerSeesAFullAdminAsAdmin() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		when(m.hasInviterGrant(groupId, memberKey)).thenReturn(true);
		when(m.getInviterGrantFlags(any(), any())).thenReturn(7L);
		ProbeAdmin a = open(m, creatorKey);

		String role = roleOf(a, "Mia");
		assertTrue(role, role.contains(a.getString(
				R.string.grouptr_admin_tag)));
		assertFalse(role, role.contains(a.getString(
				R.string.grouptr_admin_tag_add_only)));
	}

	@Test
	public void theRightsHelpersFollowTheGrantBits() {
		assertTrue(GroupTrAdminActivity.addOnly(1L));
		assertTrue(GroupTrAdminActivity.addOnly(0L));
		assertFalse(GroupTrAdminActivity.addOnly(7L));
		assertFalse(GroupTrAdminActivity.addOnly(3L));
		assertTrue(GroupTrAdminActivity.mayAskToRemove(false, false, false,
				false, false, AdminRequestAvailability.ALLOWED));
		assertTrue(GroupTrAdminActivity.mayAskToRemove(false, false, false,
				false, false,
				AdminRequestAvailability.OWNER_ON_OLDER_VERSION));
		assertFalse(GroupTrAdminActivity.mayAskToRemove(false, false, false,
				false, false, AdminRequestAvailability.NOT_GRANTED));
		assertFalse(GroupTrAdminActivity.mayAskToRemove(false, false, false,
				false, false, AdminRequestAvailability.OWNER_NOT_A_CONTACT));
		assertFalse(GroupTrAdminActivity.mayAskToRemove(false, false, false,
				false, false, AdminRequestAvailability.UNAVAILABLE));
		assertFalse(GroupTrAdminActivity.mayAskToRemove(true, false, false,
				false, false, AdminRequestAvailability.ALLOWED));
		assertFalse(GroupTrAdminActivity.mayAskToRemove(false, true, false,
				false, false, AdminRequestAvailability.ALLOWED));
		assertFalse(GroupTrAdminActivity.mayAskToRemove(false, false, true,
				false, false, AdminRequestAvailability.ALLOWED));
		assertFalse(GroupTrAdminActivity.mayAskToRemove(false, false, false,
				true, false, AdminRequestAvailability.ALLOWED));
		assertFalse(GroupTrAdminActivity.mayAskToRemove(false, false, false,
				false, true, AdminRequestAvailability.ALLOWED));
	}

	@Test
	public void anAdminAsksTheOwnerToRemoveAMember() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.ALLOWED, 0L);
		when(m.getGroup(any())).thenReturn(stateOfThree());
		when(m.hasInviterGrant(groupId, memberKey)).thenReturn(true);
		when(m.getInviterGrantFlags(any(), any())).thenReturn(7L);
		when(m.getRemovalRequestAvailability(any()))
				.thenReturn(AdminRequestAvailability.ALLOWED);
		ProbeAdmin a = open(m, memberKey);

		assertEquals("the owner cannot be removed", View.GONE,
				rowOf(a, "Carol").findViewById(R.id.memberMenuButton)
						.getVisibility());
		View menu = rowOf(a, "Olga").findViewById(R.id.memberMenuButton);
		assertEquals(View.VISIBLE, menu.getVisibility());
		menu.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		ViewGroup items = sheet.findViewById(R.id.sheetRows);
		assertEquals(1, items.getChildCount());
		items.getChildAt(0).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		Dialog confirm = ShadowDialog.getLatestDialog();
		assertNotNull(confirm);
		assertEquals(a.getString(R.string.grouptr_admin_remove_note),
				((TextView) confirm.findViewById(R.id.sheetNote)).getText()
						.toString());
		confirm.findViewById(R.id.sheetDanger).performClick();
		shadowOf(Looper.getMainLooper()).idle();

		verify(m).requestMemberRemoval(groupId, thirdKey);
		verify(m, never()).removeMember(any(), any());
	}

	@Test
	public void aRequestedRemovalShowsOnTheRowAndHidesTheMenu()
			throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.ALLOWED, 0L);
		when(m.getGroup(any())).thenReturn(stateOfThree());
		when(m.getRemovalRequestAvailability(any()))
				.thenReturn(AdminRequestAvailability.ALLOWED);
		when(m.getPendingRemovalRequests(any())).thenReturn(
				java.util.Collections.singleton(
						StringUtils.toHexString(thirdKey)));
		ProbeAdmin a = open(m, memberKey);

		assertTrue(roleOf(a, "Olga").contains(a.getString(
				R.string.grouptr_admin_remove_pending)));
		assertEquals(View.GONE, rowOf(a, "Olga")
				.findViewById(R.id.memberMenuButton).getVisibility());
	}

	@Test
	public void aMemberWhoIsNotAnAdminSeesNoRemoveMenu() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.NOT_ENABLED, 0L);
		when(m.getGroup(any())).thenReturn(stateOfThree());
		when(m.getRemovalRequestAvailability(any()))
				.thenReturn(AdminRequestAvailability.NOT_GRANTED);
		ProbeAdmin a = open(m, memberKey);

		assertEquals(View.GONE, rowOf(a, "Olga")
				.findViewById(R.id.memberMenuButton).getVisibility());
		assertEquals(View.GONE, rowOf(a, "Carol")
				.findViewById(R.id.memberMenuButton).getVisibility());
	}

	@Test
	public void anAdminSeesTheTimerItAskedFor() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.ALLOWED, 0L);
		when(m.getTimerRequestAvailability(any()))
				.thenReturn(AdminRequestAvailability.ALLOWED);
		when(m.getPendingTimerRequest(any())).thenReturn(3_600_000L);
		ProbeAdmin a = open(m, memberKey);

		TextView timer = a.findViewById(R.id.actionTtlText);
		assertEquals(a.getString(R.string.grouptr_admin_timer_pending,
				a.getString(R.string.grouptr_ttl_1hr)),
				timer.getText().toString());
	}

	@Test
	public void anAdminPicksATimerAndTheOwnerIsAsked() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.ALLOWED, 0L);
		when(m.getTimerRequestAvailability(any()))
				.thenReturn(AdminRequestAvailability.ALLOWED);
		when(m.getPendingTimerRequest(any())).thenReturn(null);
		ProbeAdmin a = open(m, memberKey);

		a.findViewById(R.id.actionTtl).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		ViewGroup items = sheet.findViewById(R.id.sheetRows);
		assertEquals(6, items.getChildCount());
		items.getChildAt(2).performClick();
		shadowOf(Looper.getMainLooper()).idle();

		verify(m).requestGroupTimer(groupId, 3_600_000L);
		verify(m, never()).setGroupAutoDeleteTimer(any(),
				org.mockito.ArgumentMatchers.anyLong());
	}

	@Test
	public void theOwnerSeesWhatAdminsChangedNewestFirst() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		List<GroupTrAdminAction> log = new ArrayList<>();
		log.add(new GroupTrAdminAction(GroupTrAdminAction.Kind.TIMER_SET,
				memberKey, "Mia", null, "", 3_600_000L, 1_700_000_200_000L));
		log.add(new GroupTrAdminAction(
				GroupTrAdminAction.Kind.MEMBER_REMOVED, memberKey, "Mia",
				thirdKey, "Olga", 0L, 1_700_000_100_000L));
		log.add(new GroupTrAdminAction(
				GroupTrAdminAction.Kind.MEMBER_REMOVED, key((byte) 9), "",
				thirdKey, "", 0L, 1_700_000_000_000L));
		when(m.getAdminActions(any())).thenReturn(log);
		ProbeAdmin a = open(m, creatorKey);

		assertEquals(View.VISIBLE,
				a.findViewById(R.id.adminLogSection).getVisibility());
		ViewGroup rows = a.findViewById(R.id.adminLogContainer);
		assertEquals(3, rows.getChildCount());
		TextView first = rows.getChildAt(0).findViewById(R.id.memberName);
		assertEquals(a.getString(R.string.grouptr_admin_log_timer, "Mia",
				a.getString(R.string.grouptr_ttl_1hr)),
				first.getText().toString());
		TextView second = rows.getChildAt(1).findViewById(R.id.memberName);
		assertEquals(a.getString(R.string.grouptr_admin_log_removed, "Mia",
				"Olga"), second.getText().toString());
		TextView third = rows.getChildAt(2).findViewById(R.id.memberName);
		String unnamed = a.getString(R.string.grouptr_member_unnamed);
		assertEquals(a.getString(R.string.grouptr_admin_log_removed, unnamed,
				unnamed), third.getText().toString());
		for (int i = 0; i < rows.getChildCount(); i++) {
			TextView date = rows.getChildAt(i).findViewById(R.id.memberRole);
			assertEquals(View.VISIBLE, date.getVisibility());
			assertFalse(date.getText().toString().isEmpty());
			assertEquals(View.GONE, rows.getChildAt(i)
					.findViewById(R.id.memberMenuButton).getVisibility());
		}
	}

	@Test
	public void anAdminInTheListIsNamedAsInTheMemberList() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		when(m.getGroup(any())).thenReturn(stateOfThree());
		List<GroupTrAdminAction> log = new ArrayList<>();
		log.add(new GroupTrAdminAction(GroupTrAdminAction.Kind.TIMER_SET,
				memberKey, "Mia", null, "", 3_600_000L, 1_700_000_300_000L));
		log.add(new GroupTrAdminAction(GroupTrAdminAction.Kind.TIMER_SET,
				thirdKey, "Mia", null, "", 0L, 1_700_000_200_000L));
		log.add(new GroupTrAdminAction(GroupTrAdminAction.Kind.TIMER_SET,
				key((byte) 9), "Zed", null, "", 0L, 1_700_000_100_000L));
		when(m.getAdminActions(any())).thenReturn(log);
		ProbeAdmin a = open(m, creatorKey);

		ViewGroup rows = a.findViewById(R.id.adminLogContainer);
		assertEquals(3, rows.getChildCount());
		TextView first = rows.getChildAt(0).findViewById(R.id.memberName);
		assertEquals(a.getString(R.string.grouptr_admin_log_timer, "Mia",
				a.getString(R.string.grouptr_ttl_1hr)),
				first.getText().toString());
		TextView second = rows.getChildAt(1).findViewById(R.id.memberName);
		assertEquals("the key decides, not the stored name",
				a.getString(R.string.grouptr_admin_log_timer, "Olga",
						a.getString(R.string.grouptr_ttl_off_label)),
				second.getText().toString());
		TextView third = rows.getChildAt(2).findViewById(R.id.memberName);
		assertEquals("someone no longer listed keeps the stored name",
				a.getString(R.string.grouptr_admin_log_timer, "Zed",
						a.getString(R.string.grouptr_ttl_off_label)),
				third.getText().toString());
	}

	@Test
	public void aLongNameInTheListIsCutShort() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		StringBuilder longName = new StringBuilder();
		for (int i = 0; i < 256; i++) longName.append('A');
		List<GroupTrAdminAction> log = new ArrayList<>();
		log.add(new GroupTrAdminAction(
				GroupTrAdminAction.Kind.MEMBER_REMOVED, key((byte) 9),
				longName.toString(), thirdKey, "Olga", 0L,
				1_700_000_100_000L));
		log.add(new GroupTrAdminAction(
				GroupTrAdminAction.Kind.MEMBER_REMOVED, key((byte) 9), "Zed",
				thirdKey, longName.toString(), 0L, 1_700_000_000_000L));
		when(m.getAdminActions(any())).thenReturn(log);
		ProbeAdmin a = open(m, creatorKey);

		StringBuilder cut = new StringBuilder();
		for (int i = 0; i < 39; i++) cut.append('A');
		cut.append('\u2026');
		ViewGroup rows = a.findViewById(R.id.adminLogContainer);
		TextView first = rows.getChildAt(0).findViewById(R.id.memberName);
		assertEquals(a.getString(R.string.grouptr_admin_log_removed,
				cut.toString(), "Olga"), first.getText().toString());
		TextView second = rows.getChildAt(1).findViewById(R.id.memberName);
		assertEquals(a.getString(R.string.grouptr_admin_log_removed, "Zed",
				cut.toString()), second.getText().toString());
	}

	@Test
	public void theNameHelpersOfTheListCutAndResolve() {
		StringBuilder forty = new StringBuilder();
		for (int i = 0; i < 40; i++) forty.append('b');
		assertEquals(forty.toString(),
				GroupTrAdminActivity.capName(forty.toString()));
		String cut = GroupTrAdminActivity.capName(forty.toString() + "b");
		assertEquals(40, cut.codePointCount(0, cut.length()));
		assertTrue(cut.endsWith("\u2026"));
		StringBuilder faces = new StringBuilder();
		for (int i = 0; i < 41; i++) faces.appendCodePoint(0x1F600);
		String cutFaces = GroupTrAdminActivity.capName(faces.toString());
		assertEquals(40, cutFaces.codePointCount(0, cutFaces.length()));
		assertFalse(Character.isHighSurrogate(
				cutFaces.charAt(cutFaces.length() - 2)));
		assertEquals("Olga", GroupTrAdminActivity.currentName(stateOfThree(),
				thirdKey, "Mia"));
		assertEquals("Zed", GroupTrAdminActivity.currentName(stateOfThree(),
				key((byte) 9), "Zed"));
		assertEquals("", GroupTrAdminActivity.currentName(stateOfThree(),
				key((byte) 9), null));
	}

	@Test
	public void theListOfChangesIsHiddenWhenItIsEmpty() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		when(m.getAdminActions(any())).thenReturn(new ArrayList<>());
		ProbeAdmin a = open(m, creatorKey);

		assertEquals(View.GONE,
				a.findViewById(R.id.adminLogSection).getVisibility());
		ViewGroup rows = a.findViewById(R.id.adminLogContainer);
		assertEquals(0, rows.getChildCount());
	}

	@Test
	public void onlyTheOwnerSeesTheListOfChanges() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.ALLOWED, 0L);
		List<GroupTrAdminAction> log = new ArrayList<>();
		log.add(new GroupTrAdminAction(GroupTrAdminAction.Kind.TIMER_SET,
				memberKey, "Mia", null, "", 3_600_000L, 1_700_000_200_000L));
		when(m.getAdminActions(any())).thenReturn(log);
		ProbeAdmin a = open(m, memberKey);

		assertEquals(View.GONE,
				a.findViewById(R.id.adminLogSection).getVisibility());
		verify(m, never()).getAdminActions(any());
	}

	@Test
	public void theRequestLimitHasItsOwnText() {
		assertEquals(R.string.grouptr_admin_request_limit,
				GroupTrAdminActivity.requestError(new GroupTrAuthException(
						GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT),
						R.string.grouptr_error_save));
		assertEquals(R.string.grouptr_error_save,
				GroupTrAdminActivity.requestError(new GroupTrAuthException(
						GroupTrAuthException.Reason.ADMIN_REQUEST_PENDING),
						R.string.grouptr_error_save));
		assertEquals(R.string.grouptr_error_remove,
				GroupTrAdminActivity.requestError(
						new org.zerionproject.core.api.db.DbException(),
						R.string.grouptr_error_remove));
	}

	@Test
	public void anAdminAtTheLimitIsToldSo() throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.ALLOWED, 0L);
		when(m.getTimerRequestAvailability(any()))
				.thenReturn(AdminRequestAvailability.ALLOWED);
		when(m.getPendingTimerRequest(any())).thenReturn(null);
		org.mockito.Mockito.doThrow(new GroupTrAuthException(
				GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT))
				.when(m).requestGroupTimer(any(),
						org.mockito.ArgumentMatchers.anyLong());
		ProbeAdmin a = open(m, memberKey);

		a.findViewById(R.id.actionTtl).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		Dialog sheet = ShadowDialog.getLatestDialog();
		assertNotNull(sheet);
		ViewGroup items = sheet.findViewById(R.id.sheetRows);
		items.getChildAt(2).performClick();
		shadowOf(Looper.getMainLooper()).idle();

		assertEquals(a.getString(R.string.grouptr_admin_request_limit),
				org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
	}

	private static View rowOf(ProbeAdmin a, String name) {
		ViewGroup members = a.findViewById(R.id.membersContainer);
		for (int i = 0; i < members.getChildCount(); i++) {
			TextView label = members.getChildAt(i)
					.findViewById(R.id.memberName);
			if (label != null && label.getText().toString().startsWith(name)) {
				return members.getChildAt(i);
			}
		}
		throw new AssertionError("no row for " + name);
	}

	private static String roleOf(ProbeAdmin a, String name) {
		TextView role = rowOf(a, name).findViewById(R.id.memberRole);
		return role.getVisibility() == View.VISIBLE
				? role.getText().toString() : "";
	}

	private GroupTrState stateOfThree() {
		List<GroupTrMember> members = new ArrayList<>();
		members.add(new GroupTrMember(creatorKey, "Carol", 0L, 0L,
				MemberRole.CREATOR));
		members.add(new GroupTrMember(memberKey, "Mia", 0L, 1L));
		members.add(new GroupTrMember(thirdKey, "Olga", 0L, 2L));
		return new GroupTrState(groupId, "Club", new byte[32], creatorKey,
				"Carol", 0L, 2L, false, members);
	}

	@javax.annotation.Nullable
	private static MaterialSwitch visibleGrantSwitch(ProbeAdmin a) {
		ViewGroup members = a.findViewById(R.id.membersContainer);
		for (int i = 0; i < members.getChildCount(); i++) {
			View sw = members.getChildAt(i)
					.findViewById(R.id.memberMayAddSwitch);
			if (sw != null && sw.getVisibility() == View.VISIBLE) {
				return (MaterialSwitch) sw;
			}
		}
		return null;
	}

	private GroupTrManager manager(MemberInviteAvailability availability,
			long permissions) throws Exception {
		GroupTrManager m = mock(GroupTrManager.class);
		when(m.getGroup(any())).thenReturn(state());
		when(m.getGroupPermissions(any())).thenReturn(permissions);
		when(m.getMemberInviteAvailability(any())).thenReturn(availability);
		when(m.getMembersOutOfReach(any())).thenReturn(new ArrayList<>());
		when(m.getSentInvites(any())).thenReturn(new ArrayList<>());
		return m;
	}

	private ProbeAdmin open(GroupTrManager m, byte[] localKey)
			throws Exception {
		IdentityManager identity = mock(IdentityManager.class);
		when(identity.getLocalAuthor()).thenReturn(new LocalAuthor(
				new AuthorId(getRandomId()), 1, "Me",
				new SignaturePublicKey(localKey),
				new SignaturePrivateKey(new byte[32])));
		ProbeAdmin.manager = m;
		ProbeAdmin.identity = identity;
		Intent i = new Intent(ApplicationProvider.getApplicationContext(),
				ProbeAdmin.class);
		i.putExtra(GroupTrAdminActivity.EXTRA_GROUP_ID,
				StringUtils.toHexString(groupId));
		ProbeAdmin a = Robolectric.buildActivity(ProbeAdmin.class, i)
				.setup().get();
		shadowOf(Looper.getMainLooper()).idle();
		return a;
	}

	@Test
	public void aMemberWithoutANameIsCalledThatNotAQuestionMark()
			throws Exception {
		GroupTrManager m = manager(MemberInviteAvailability.UNAVAILABLE, 0L);
		List<GroupTrMember> members = new ArrayList<>();
		members.add(new GroupTrMember(creatorKey, "Carol", 0L, 0L,
				MemberRole.CREATOR));
		members.add(new GroupTrMember(memberKey, "", 0L, 1L));
		when(m.getGroup(any())).thenReturn(new GroupTrState(groupId, "Club",
				new byte[32], creatorKey, "Carol", 0L, 1L, false, members));
		ProbeAdmin a = open(m, creatorKey);
		ViewGroup list = a.findViewById(R.id.membersContainer);
		List<String> names = new ArrayList<>();
		for (int i = 0; i < list.getChildCount(); i++) {
			TextView name = list.getChildAt(i).findViewById(R.id.memberName);
			if (name != null) names.add(name.getText().toString());
		}
		assertTrue(names.toString(),
				names.contains(a.getString(R.string.grouptr_member_unnamed)));
		assertFalse(names.toString(), names.contains("?"));
	}

	private GroupTrState state() {
		List<GroupTrMember> members = new ArrayList<>();
		members.add(new GroupTrMember(creatorKey, "Carol", 0L, 0L,
				MemberRole.CREATOR));
		members.add(new GroupTrMember(memberKey, "Mia", 0L, 1L));
		return new GroupTrState(groupId, "Club", new byte[32], creatorKey,
				"Carol", 0L, 1L, false, members);
	}

	private static byte[] key(byte b) {
		byte[] k = new byte[32];
		Arrays.fill(k, b);
		return k;
	}
}
