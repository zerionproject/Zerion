package org.zerionproject.app.grouptr;

import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;
import org.zerionproject.app.api.grouptr.GroupTrLimits;
import org.zerionproject.app.messaging.MessageTypes;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.settings.Settings;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.util.StringUtils.toHexString;

public class GroupNameLimitsTest {

	private final InviteTestNet net = new InviteTestNet();
	private final InviteTestNet.Node creator = net.node("Carol", 1);
	private final InviteTestNet.Node member = net.node("Mia", 2);

	@Before
	public void setUp() {
		net.connect(creator, member);
	}

	@Test
	public void theSharedLimitsAreCountedInBytes() {
		assertEquals(100, GroupTrConstants.MAX_GROUP_NAME_LENGTH);
		assertEquals(256, GroupTrConstants.MAX_MEMBER_NAME_LENGTH);
		assertTrue(GroupTrLimits.groupNameFits(repeat("\u00e9", 50)));
		assertFalse(GroupTrLimits.groupNameFits(repeat("\u00e9", 50) + "a"));
		assertTrue(GroupTrLimits.memberNameFits(repeat("\u00e9", 128)));
		assertFalse(GroupTrLimits.memberNameFits(repeat("\u00e9", 128) + "a"));
		String fitted = GroupTrLimits.fittedMemberName(repeat("\u00e9", 200));
		assertTrue(fitted.getBytes(StandardCharsets.UTF_8).length <= 256);
	}

	@Test
	public void aGroupNameOverTheByteLimitIsRefusedBeforeAnythingIsSent()
			throws Exception {
		try {
			creator.manager.createGroup(repeat("\u00e9", 50) + "a");
			fail("an overlong group name was taken");
		} catch (GroupTrAuthException e) {
			assertEquals(GroupTrAuthException.Reason.NAME_TOO_LONG,
					e.getReason());
		}
		assertTrue(creator.manager.getGroups().isEmpty());
		assertTrue(creator.sent().isEmpty());
		String longest = repeat("\u00e9", 50);
		byte[] groupId = groupWithMember(longest);
		assertEquals(longest, member.manager.getGroup(groupId).getName());
	}

	@Test
	public void anAliasThatLooksGeneratedIsRefused() throws Exception {
		byte[] groupId = creator.manager.createGroup("Club").getGroupId();
		for (String alias : new String[] {"Amber Falcon 27",
				" Amber Falcon 27 ", "Silver Fox 33"}) {
			try {
				creator.manager.setStealthName(groupId, alias);
				fail("a generated looking alias was taken: " + alias);
			} catch (GroupTrAuthException e) {
				assertEquals(GroupTrAuthException.Reason.NAME_LOOKS_INCOGNITO,
						e.getReason());
			}
		}
		assertNull(creator.manager.getStealthName(groupId));
		creator.manager.setStealthName(groupId, "amber falcon 27");
		assertEquals("amber falcon 27",
				creator.manager.getStealthName(groupId));
	}

	@Test
	public void anAliasOverTheByteLimitIsRefused() throws Exception {
		byte[] groupId = groupWithMember("Club");
		try {
			creator.manager.setStealthName(groupId,
					repeat("\u00e9", 128) + "a");
			fail("an overlong alias was taken");
		} catch (GroupTrAuthException e) {
			assertEquals(GroupTrAuthException.Reason.NAME_TOO_LONG,
					e.getReason());
		}
		String longest = repeat("\u00e9", 128);
		creator.manager.setStealthName(groupId, longest);
		creator.manager.sendGroupPost(groupId, new byte[] {1}, 0L);
		assertEquals(longest, lastPost(creator).getString(4));
	}

	@Test
	public void anOldStoredAliasIsStillSentInsteadOfTheAccountName()
			throws Exception {
		byte[] groupId = groupWithMember("Club");
		Settings old = new Settings();
		old.put(GroupTrConstants.S_STEALTH_NAME, "Amber Falcon 27");
		creator.settings.put(GroupTrManagerImpl.ALIAS_NAMESPACE_PREFIX
				+ toHexString(groupId), old);
		creator.manager.sendGroupPost(groupId, new byte[] {1}, 0L);
		assertEquals("Amber Falcon 27", lastPost(creator).getString(4));
		assertFalse(creator.name.equals(lastPost(creator).getString(4)));
	}

	@Test
	public void onlyAGeneratedJoinerNameIsTaken() {
		assertTrue(GroupTrManagerImpl.acceptableJoinerName(null));
		assertTrue(GroupTrManagerImpl.acceptableJoinerName("Amber Falcon 27"));
		assertFalse(GroupTrManagerImpl.acceptableJoinerName("Mallory"));
		assertFalse(GroupTrManagerImpl.acceptableJoinerName(""));
		assertFalse(GroupTrManagerImpl.acceptableJoinerName(
				"Amber Falcon 27 "));
	}

	private byte[] groupWithMember(String name) throws Exception {
		byte[] groupId = creator.manager.createGroup(name).getGroupId();
		creator.manager.inviteContactToGroup(groupId,
				creator.contactIdOf(member), member.pub, member.name);
		net.pump();
		member.manager.acceptInvite(groupId);
		net.pump();
		return groupId;
	}

	private static BdfList lastPost(InviteTestNet.Node n) {
		List<BdfList> posts = new ArrayList<>();
		for (InviteTestNet.Packet p : n.sent()) {
			if (p.type() == MessageTypes.GROUP_POST) posts.add(p.body);
		}
		assertFalse(posts.isEmpty());
		return posts.get(posts.size() - 1);
	}

	private static String repeat(String s, int times) {
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < times; i++) b.append(s);
		return b.toString();
	}
}
