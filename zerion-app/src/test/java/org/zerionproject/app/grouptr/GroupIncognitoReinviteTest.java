package org.zerionproject.app.grouptr;

import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.GroupTrSentInvite;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.app.api.grouptr.MemberRole;
import org.zerionproject.app.messaging.MessageTypes;
import org.zerionproject.core.api.contact.ContactId;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GroupIncognitoReinviteTest {

	private static final String MEMBER_ALIAS = "Quiet Otter 42";
	private static final String INVITEE_ALIAS = "Silver Fox 33";

	private final InviteTestNet net = new InviteTestNet();
	private final InviteTestNet.Node creator = net.node("Carol", 1);
	private final InviteTestNet.Node member = net.node("Mia", 2);
	private final InviteTestNet.Node invitee = net.node("Xavi", 3);

	@Before
	public void setUp() {
		net.connect(creator, member);
		net.connect(member, invitee);
	}

	@Test
	public void reinvitingAnIncognitoMemberLooksLikeAnyOtherInvite()
			throws Exception {
		byte[] groupId = creator.manager.createGroup("Club").getGroupId();
		ContactId mia = creator.contactIdOf(member);
		creator.manager.inviteContactToGroup(groupId, mia, member.pub,
				member.name);
		net.pump();
		member.manager.acceptInvite(groupId, MEMBER_ALIAS);
		net.pump();
		assertTrue(creator.manager.getSentInvites(groupId).isEmpty());
		assertTrue(creator.manager.getMemberContacts(groupId)
				.containsValue(mia));
		int offers = count(creator, MessageTypes.GROUPTR_INVITE_OFFER);
		int sentBefore = member.sent().size();

		creator.manager.inviteContactToGroup(groupId, mia, member.pub,
				member.name);
		net.pump();

		Collection<GroupTrSentInvite> open =
				creator.manager.getSentInvites(groupId);
		assertEquals(1, open.size());
		assertEquals(mia, open.iterator().next().getContactId());
		assertEquals(offers, count(creator, MessageTypes.GROUPTR_INVITE_OFFER));
		assertEquals(sentBefore, member.sent().size());
		assertTrue(member.manager.isMember(groupId,
				member.manager.getLocalMemberKey(groupId)));
		assertEquals(MEMBER_ALIAS, member.manager.getIncognitoName(groupId));
	}

	@Test
	public void reinvitingAMemberKnownByNameStaysANoOp() throws Exception {
		byte[] groupId = creator.manager.createGroup("Club").getGroupId();
		ContactId mia = creator.contactIdOf(member);
		creator.manager.inviteContactToGroup(groupId, mia, member.pub,
				member.name);
		net.pump();
		member.manager.acceptInvite(groupId);
		net.pump();
		int offers = count(creator, MessageTypes.GROUPTR_INVITE_OFFER);

		creator.manager.inviteContactToGroup(groupId, mia, member.pub,
				member.name);
		net.pump();

		assertTrue(creator.manager.getSentInvites(groupId).isEmpty());
		assertEquals(offers, count(creator, MessageTypes.GROUPTR_INVITE_OFFER));
	}

	@Test
	public void aMemberReinvitingAnIncognitoJoinerGetsNoError()
			throws Exception {
		byte[] groupId = creator.manager.createGroup("Club").getGroupId();
		creator.manager.inviteContactToGroup(groupId,
				creator.contactIdOf(member), member.pub, member.name);
		net.pump();
		member.manager.acceptInvite(groupId);
		net.pump();
		creator.manager.setMembersMayInvite(groupId, true);
		net.pump();
		ContactId xavi = member.contactIdOf(invitee);
		member.manager.inviteContactAsMember(groupId, xavi);
		net.pump();
		invitee.manager.acceptMemberInvite(groupId,
				invitee.contactIdOf(member), INVITEE_ALIAS);
		net.pump();
		byte[] inviteeKey = invitee.manager.getLocalMemberKey(groupId);
		assertTrue(creator.manager.isMember(groupId, inviteeKey));
		int offers = count(member, MessageTypes.GROUPTR_MEMBER_INVITE_OFFER)
				+ count(member, MessageTypes.GROUPTR_GRANTED_INVITE_OFFER);
		int heard = invitee.sent().size();

		member.manager.inviteContactAsMember(groupId, xavi);
		net.pump();

		assertEquals(offers,
				count(member, MessageTypes.GROUPTR_MEMBER_INVITE_OFFER)
						+ count(member,
						MessageTypes.GROUPTR_GRANTED_INVITE_OFFER));
		assertEquals(heard, invitee.sent().size());
		assertEquals(INVITEE_ALIAS,
				invitee.manager.getIncognitoName(groupId));
	}

	@Test
	public void onlyAGeneratedNameMarksAMemberAsIncognito() {
		byte[] hidden = new byte[32];
		Arrays.fill(hidden, (byte) 4);
		byte[] open = new byte[32];
		Arrays.fill(open, (byte) 5);
		byte[] absent = new byte[32];
		Arrays.fill(absent, (byte) 6);
		GroupTrState s = new GroupTrState(new byte[32], "Club", new byte[16],
				open, "Sam", 1L, 1L, false, Arrays.asList(
				new GroupTrMember(open, "Sam", 1L, 0L, MemberRole.CREATOR),
				new GroupTrMember(hidden, MEMBER_ALIAS, 1L, 0L,
						MemberRole.MEMBER)), 0L,
				GroupTrState.SCHEME_GROUP_KEYS);
		assertTrue(GroupTrManagerImpl.listedUnderIncognitoName(s, hidden));
		assertFalse(GroupTrManagerImpl.listedUnderIncognitoName(s, open));
		assertFalse(GroupTrManagerImpl.listedUnderIncognitoName(s, absent));
		GroupTrState gone = new GroupTrState(new byte[32], "Club",
				new byte[16], open, "Sam", 1L, 1L, true,
				Collections.singletonList(new GroupTrMember(hidden,
						MEMBER_ALIAS, 1L, 0L, MemberRole.MEMBER)), 0L,
				GroupTrState.SCHEME_GROUP_KEYS);
		assertFalse(GroupTrManagerImpl.listedUnderIncognitoName(gone, hidden));
	}

	private static int count(InviteTestNet.Node n, int type) {
		int c = 0;
		for (InviteTestNet.Packet p : n.sent()) {
			if (p.type() == type) c++;
		}
		return c;
	}
}
