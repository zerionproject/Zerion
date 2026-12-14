package org.zerionproject.app.grouptr;

import org.junit.Test;
import org.zerionproject.app.api.grouptr.GroupTrBody;
import org.zerionproject.app.api.grouptr.GroupTrPost;
import org.zerionproject.app.api.grouptr.GroupTrSendResult;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.event.GroupSettingsChangedEvent;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.sync.MessageId;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.app.grouptr.GroupTrTestNode.creator;
import static org.zerionproject.app.grouptr.GroupTrTestNode.member;
import static org.zerionproject.core.test.TestUtils.getRandomId;
import static org.zerionproject.core.util.StringUtils.toHexString;

public class GroupOwnPostsKeptTest {

	private static final long EPOCH = 4L;
	private static final long MINUTE = 60L * 1000L;
	private static final long HOUR = 60L * MINUTE;

	private final byte[] groupId = getRandomId();
	private final byte[] creatorKey = key((byte) 1);
	private final byte[] localKey = key((byte) 2);
	private final byte[] aKey = key((byte) 3);

	private GroupTrTestNode groupOfOne() {
		GroupTrTestNode node = new GroupTrTestNode(localKey);
		node.putGroup(groupId, localKey, EPOCH, creator(localKey));
		return node;
	}

	private GroupTrTestNode memberWithCreator() {
		GroupTrTestNode node = new GroupTrTestNode(localKey);
		node.putGroup(groupId, creatorKey, EPOCH, creator(creatorKey),
				member(localKey, 1L));
		return node;
	}

	@Test
	public void aPostInAGroupOfOneSurvivesARestart() throws Exception {
		GroupTrTestNode node = groupOfOne();

		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("hello"), 0L);

		assertTrue("nothing is sent", node.sent.isEmpty());
		node.restart();
		List<GroupTrPost> shown = node.manager.getRecentPosts(groupId);
		assertEquals("the post is read back after a restart", 1,
				shown.size());
		assertArrayEquals(result.getPostId(), shown.get(0).getPostId());
		assertTrue(shown.get(0).isLocal());
		assertEquals("hello", GroupTrBody.parse(shown.get(0).getBody()).text);
		assertNotNull("it is the latest post of the group",
				node.manager.getLatestPostSummary(groupId));
		assertTrue("nothing is sent", node.sent.isEmpty());
	}

	@Test
	public void aPostInAGroupOfOneIsReadBackWhenMemoryIsDropped()
			throws Exception {
		GroupTrTestNode node = groupOfOne();

		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("hello"), 0L);
		node.dropFromMemory(groupId);

		assertNotNull(node.manager.getLatestPostSummary(groupId));
		List<GroupTrPost> shown = node.manager.getRecentPosts(groupId);
		assertEquals(1, shown.size());
		assertArrayEquals(result.getPostId(), shown.get(0).getPostId());
	}

	@Test
	public void theKeptCopyIsOneUnsharedCopy() throws Exception {
		GroupTrTestNode node = groupOfOne();

		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("again"), 0L);

		List<MessageId> kept = node.keptUnshared();
		assertEquals("one copy per post", 2, kept.size());
		for (MessageId id : kept) {
			assertFalse("the copy is never offered to anyone",
					node.isShared(id));
			assertNull("no timer without a disappearing time",
					node.cleanupDeadline(id));
		}
		assertTrue(node.sent.isEmpty());
		assertTrue("no message is marked as a user message to send",
				node.userMessages.isEmpty());
	}

	@Test
	public void aPostThatCannotBeKeptIsReportedAsFailed() throws Exception {
		GroupTrTestNode node = groupOfOne();
		node.failKeeping(true);

		try {
			node.manager.sendGroupPostReporting(groupId,
					GroupTrBody.encodeText("hello"), 0L);
			fail("reported as kept while it was not stored");
		} catch (DbException expected) {
		}

		assertTrue(node.manager.getRecentPosts(groupId).isEmpty());
	}

	@Test
	public void theDisappearingTimerStartsWhenThePostIsKept()
			throws Exception {
		GroupTrTestNode node = groupOfOne();
		long sentAt = node.now;

		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), HOUR);

		MessageId kept = node.keptUnshared().get(0);
		assertEquals(Long.valueOf(HOUR), node.cleanupTimerDuration(kept));
		assertEquals("the timer runs from the moment the post is kept",
				Long.valueOf(sentAt + HOUR), node.cleanupDeadline(kept));
		node.restart();
		assertEquals(1, node.manager.getRecentPosts(groupId).size());
		node.now = sentAt + HOUR;
		node.restart();
		assertTrue("the post is gone once its timer ran out",
				node.manager.getRecentPosts(groupId).isEmpty());
		assertNull(node.manager.getLatestPostSummary(groupId));
	}

	@Test
	public void theGroupTimerReachesTheKeptCopy() throws Exception {
		GroupTrTestNode node = groupOfOne();
		node.setGroupTimer(groupId, HOUR);

		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);

		MessageId kept = node.keptUnshared().get(0);
		assertEquals(Long.valueOf(node.now + HOUR),
				node.cleanupDeadline(kept));
	}

	@Test
	public void deletingThePostForMeRemovesTheKeptCopy() throws Exception {
		GroupTrTestNode node = groupOfOne();
		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("hello"), 0L);
		node.restart();
		assertEquals(1, node.manager.getRecentPosts(groupId).size());

		node.manager.deletePostsForMe(groupId,
				Collections.singletonList(result.getPostId()));

		assertTrue("the stored copy is removed",
				node.keptUnshared().isEmpty());
		assertTrue(node.manager.getRecentPosts(groupId).isEmpty());
		node.restart();
		assertTrue("the post stays deleted after a restart",
				node.manager.getRecentPosts(groupId).isEmpty());
	}

	@Test
	public void deletingThePostForEveryoneRemovesTheKeptCopy()
			throws Exception {
		GroupTrTestNode node = groupOfOne();
		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("hello"), 0L);
		assertEquals(1, node.keptUnshared().size());

		node.manager.deletePostsForEveryone(groupId,
				Collections.singletonList(result.getPostId()));

		assertTrue(node.keptUnshared().isEmpty());
		assertTrue("nothing is sent, there is nobody to tell",
				node.sent.isEmpty());
		node.restart();
		assertTrue(node.manager.getRecentPosts(groupId).isEmpty());
	}

	@Test
	public void deletingOnePostKeepsTheOthers() throws Exception {
		GroupTrTestNode node = groupOfOne();
		GroupTrSendResult first = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("first"), 0L);
		node.now += 1000L;
		GroupTrSendResult second = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("second"), 0L);

		node.manager.deletePostsForMe(groupId,
				Collections.singletonList(first.getPostId()));
		node.restart();

		List<GroupTrPost> shown = node.manager.getRecentPosts(groupId);
		assertEquals(1, shown.size());
		assertArrayEquals(second.getPostId(), shown.get(0).getPostId());
	}

	@Test
	public void removingTheGroupFromThisDeviceRemovesTheKeptCopies()
			throws Exception {
		GroupTrTestNode node = groupOfOne();
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);
		assertEquals(1, node.keptUnshared().size());

		node.manager.removeFromDevice(groupId);

		assertTrue(node.keptUnshared().isEmpty());
		assertTrue(node.manager.getRecentPosts(groupId).isEmpty());
	}

	@Test
	public void dissolvingTheGroupRemovesTheKeptCopies() throws Exception {
		GroupTrTestNode node = groupOfOne();
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);
		assertEquals(1, node.keptUnshared().size());

		node.manager.dissolveGroup(groupId);

		assertTrue(node.keptUnshared().isEmpty());
		assertTrue(node.sent.isEmpty());
		node.restart();
		assertTrue(node.manager.getRecentPosts(groupId).isEmpty());
	}

	@Test
	public void theSweepRemovesCopiesOfAGroupNoLongerHeld()
			throws Exception {
		GroupTrTestNode node = groupOfOne();
		byte[] otherGroup = getRandomId();
		node.putGroup(otherGroup, localKey, EPOCH, creator(localKey));
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("gone"), 0L);
		node.manager.sendGroupPostReporting(otherGroup,
				GroupTrBody.encodeText("kept"), 0L);
		assertEquals(2, node.keptUnshared().size());
		Settings state = node.namespace(GroupTrConstants.SETTINGS_NS_PREFIX
				+ toHexString(groupId));
		assertNotNull(state);
		state.clear();

		node.restart();

		assertEquals("only the copy of the group still held stays", 1,
				node.keptUnshared().size());
		assertEquals(1, node.manager.getRecentPosts(otherGroup).size());
	}

	@Test
	public void aMemberWhoJoinsLaterGetsNoEarlierPost() throws Exception {
		GroupTrTestNode node = groupOfOne();
		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("before"), 0L);
		ContactId joining = node.addContact(aKey);

		node.manager.addMember(groupId, aKey, "A");

		assertFalse("the member was told it joined", node.sent.isEmpty());
		for (GroupTrTestNode.Sent s : node.sent) {
			assertEquals(joining, s.to);
			assertFalse("no post goes to the new member",
					s.body.getLong(0) == 32L);
		}
		assertEquals(1, node.keptUnshared().size());
		node.restart();
		List<GroupTrPost> shown = node.manager.getRecentPosts(groupId);
		assertEquals("the earlier post is still shown", 1, shown.size());
		assertArrayEquals(result.getPostId(), shown.get(0).getPostId());
		for (GroupTrTestNode.Sent s : node.sent) {
			assertFalse("nothing of the post is sent after a restart",
					s.body.getLong(0) == 32L);
		}
	}

	@Test
	public void aPostAfterAMemberJoinedGoesToTheMemberAndIsNotKeptTwice()
			throws Exception {
		GroupTrTestNode node = groupOfOne();
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("before"), 0L);
		node.addContact(aKey);
		node.manager.addMember(groupId, aKey, "A");
		node.sent.clear();
		node.now += 1000L;

		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("after"), 0L);

		assertEquals(1, node.sent.size());
		assertEquals(Long.valueOf(32L), node.sent.get(0).body.getLong(0));
		assertEquals("only the earlier post is kept unshared", 1,
				node.keptUnshared().size());
		node.restart();
		assertEquals(2, node.manager.getRecentPosts(groupId).size());
	}

	@Test
	public void aPostWhoseOnlyRecipientIsDeletedSurvivesARestart()
			throws Exception {
		GroupTrTestNode node = memberWithCreator();
		ContactId owner = node.addContact(creatorKey);
		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("hello"), HOUR);
		assertEquals(1, node.sent.size());
		assertTrue(node.keptUnshared().isEmpty());
		node.sent.clear();

		node.removeContactThroughMessaging(owner);

		List<MessageId> kept = node.keptUnshared();
		assertEquals(1, kept.size());
		assertFalse(node.isShared(kept.get(0)));
		assertEquals("the copy disappears when the post does",
				Long.valueOf(node.now + HOUR), node.cleanupDeadline(kept.get(0)));
		assertTrue("nothing is sent", node.sent.isEmpty());
		node.restart();
		List<GroupTrPost> shown = node.manager.getRecentPosts(groupId);
		assertEquals(1, shown.size());
		assertArrayEquals(result.getPostId(), shown.get(0).getPostId());
		assertTrue(node.sent.isEmpty());
	}

	@Test
	public void aPostHeldForAnotherContactIsNotKeptTwice() throws Exception {
		GroupTrTestNode node = new GroupTrTestNode(localKey);
		node.putGroup(groupId, creatorKey, EPOCH, creator(creatorKey),
				member(localKey, 1L), member(aKey, 1L));
		ContactId owner = node.addContact(creatorKey);
		node.addContact(aKey);
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);

		node.removeContactThroughMessaging(owner);

		assertTrue(node.keptUnshared().isEmpty());
		node.restart();
		assertEquals(1, node.manager.getRecentPosts(groupId).size());
	}

	@Test
	public void anExpiredPostIsNotKeptWhenItsRecipientIsDeleted()
			throws Exception {
		GroupTrTestNode node = memberWithCreator();
		ContactId owner = node.addContact(creatorKey);
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), HOUR);
		node.now += HOUR;

		node.removeContactThroughMessaging(owner);

		assertTrue(node.keptUnshared().isEmpty());
	}

	@Test
	public void othersPostsAreNotKeptWhenTheirDelivererIsDeleted()
			throws Exception {
		GroupTrTestNode node = memberWithCreator();
		ContactId owner = node.addContact(creatorKey);
		node.storeAndPost(owner, groupId, creatorKey, EPOCH,
				GroupTrBody.encodeText("from the owner"), node.now);

		node.removeContactThroughMessaging(owner);

		assertTrue(node.keptUnshared().isEmpty());
	}

	@Test
	public void leavingTheGroupRemovesAPostKeptForADeletedRecipient()
			throws Exception {
		GroupTrTestNode node = memberWithCreator();
		ContactId owner = node.addContact(creatorKey);
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);
		node.removeContactThroughMessaging(owner);
		assertEquals(1, node.keptUnshared().size());

		node.manager.leaveGroup(groupId);

		assertTrue(node.keptUnshared().isEmpty());
		assertNull(node.manager.getGroup(groupId));
	}

	@Test
	public void aKeptPostOfADeletedRecipientCanBeDeleted() throws Exception {
		GroupTrTestNode node = memberWithCreator();
		ContactId owner = node.addContact(creatorKey);
		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("hello"), 0L);
		node.removeContactThroughMessaging(owner);
		assertEquals(1, node.keptUnshared().size());

		node.manager.deletePostsForMe(groupId,
				Collections.singletonList(result.getPostId()));

		assertTrue(node.keptUnshared().isEmpty());
		node.restart();
		assertTrue(node.manager.getRecentPosts(groupId).isEmpty());
	}

	@Test
	public void aShorterGroupTimerArrivingLaterReachesTheKeptCopy()
			throws Exception {
		GroupTrTestNode node = memberWithCreator();
		ContactId owner = node.addContact(creatorKey);
		node.manager.getRecentPosts(groupId);
		long chosen = node.now;
		node.now += MINUTE;
		long postedAt = node.now;
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);
		node.removeContactThroughMessaging(owner);
		MessageId kept = node.keptUnshared().get(0);
		assertNull(node.cleanupDeadline(kept));
		ContactId ownerAgain = node.addContact(creatorKey);
		node.now += MINUTE;

		node.manager.eventOccurred(new GroupSettingsChangedEvent(ownerAgain,
				groupId, HOUR, chosen, GroupTrTestNode.SIG,
				GroupTrTestNode.SIGNED));

		assertEquals(HOUR, node.group(groupId).getDefaultAutoDeleteTimerMs());
		assertEquals("the owner's setting reaches back to the kept copy",
				Long.valueOf(postedAt + HOUR), node.cleanupDeadline(kept));
	}

	@Test
	public void deletingForEveryoneAPostNobodyGotSendsNothing()
			throws Exception {
		GroupTrTestNode node = groupOfOne();
		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("before"), 0L);
		ContactId joined = node.addContact(aKey);
		node.manager.addMember(groupId, aKey, "A");
		node.sent.clear();

		node.manager.deletePostsForEveryone(groupId,
				Collections.singletonList(result.getPostId()));

		assertTrue(node.keptUnshared().isEmpty());
		assertTrue(node.manager.getRecentPosts(groupId).isEmpty());
		assertNoDeleteRecord(node);
		node.versionUpdated(joined, MessagingManager.MINOR_VERSION);
		assertNoDeleteRecord(node);
		node.restart();
		assertTrue(node.manager.getRecentPosts(groupId).isEmpty());
	}

	@Test
	public void deletingForEveryoneAPostKeptAfterItsRecipientWasDeletedTellsTheMembers()
			throws Exception {
		GroupTrTestNode node = new GroupTrTestNode(localKey);
		node.putGroup(groupId, creatorKey, EPOCH, creator(creatorKey),
				member(localKey, 1L), member(aKey, 1L));
		ContactId owner = node.addContact(creatorKey);
		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("hello"), 0L);
		node.removeContactThroughMessaging(owner);
		assertEquals(1, node.keptUnshared().size());
		ContactId member = node.addContact(aKey);
		node.sent.clear();

		node.manager.deletePostsForEveryone(groupId,
				Collections.singletonList(result.getPostId()));

		assertTrue(node.keptUnshared().isEmpty());
		int records = 0;
		for (GroupTrTestNode.Sent s : node.sent) {
			if (s.body.getLong(0) == 47L) {
				assertEquals(member, s.to);
				assertArrayEquals(result.getPostId(), s.body.getRaw(4));
				records++;
			}
		}
		assertEquals("the post was sent, so its delete is sent too", 1,
				records);
	}

	@Test
	public void noKeptStoreRemainsAfterLeavingEveryGroup() throws Exception {
		GroupTrTestNode node = memberWithCreator();
		byte[] alone = getRandomId();
		node.putGroup(alone, localKey, EPOCH, creator(localKey));
		ContactId owner = node.addContact(creatorKey);
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("to the owner"), 0L);
		node.manager.sendGroupPostReporting(alone,
				GroupTrBody.encodeText("alone"), 0L);
		node.removeContactThroughMessaging(owner);
		assertEquals(2, node.keptUnshared().size());
		assertTrue(node.holdsKeptStore());

		node.manager.dissolveGroup(alone);
		assertTrue("a copy of the other group is still held",
				node.holdsKeptStore());
		node.manager.leaveGroup(groupId);

		assertTrue(node.keptUnshared().isEmpty());
		assertFalse("the store is removed once it holds nothing",
				node.holdsKeptStore());
		node.restart();
		assertFalse(node.holdsKeptStore());
	}

	@Test
	public void theStoreIsRemovedWithItsLastDeletedPost() throws Exception {
		GroupTrTestNode node = groupOfOne();
		GroupTrSendResult result = node.manager.sendGroupPostReporting(
				groupId, GroupTrBody.encodeText("hello"), 0L);
		assertTrue(node.holdsKeptStore());

		node.manager.deletePostsForMe(groupId,
				Collections.singletonList(result.getPostId()));

		assertFalse(node.holdsKeptStore());
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("again"), 0L);
		assertTrue("it is made again when needed", node.holdsKeptStore());
		node.restart();
		assertEquals(1, node.manager.getRecentPosts(groupId).size());
	}

	@Test
	public void theStoreIsRemovedWhenTheSweepEmptiesIt() throws Exception {
		GroupTrTestNode node = groupOfOne();
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);
		Settings state = node.namespace(GroupTrConstants.SETTINGS_NS_PREFIX
				+ toHexString(groupId));
		assertNotNull(state);
		state.clear();

		node.restart();

		assertTrue(node.keptUnshared().isEmpty());
		assertFalse(node.holdsKeptStore());
	}

	@Test
	public void theStoreIsRemovedWhenTheTimerCleansUpItsLastCopy()
			throws Exception {
		GroupTrTestNode node = groupOfOne();
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), HOUR);
		assertTrue(node.holdsKeptStore());

		node.runCleanupOfKept();

		assertTrue(node.keptUnshared().isEmpty());
		assertFalse(node.holdsKeptStore());
	}

	@Test
	public void keepingPostsCostsFollowTheCandidatesNotEveryPost()
			throws Exception {
		GroupTrTestNode node = new GroupTrTestNode(localKey);
		node.putGroup(groupId, creatorKey, EPOCH, creator(creatorKey),
				member(localKey, 1L), member(aKey, 1L));
		node.addContact(aKey);
		for (int i = 0; i < 40; i++) {
			node.now += 1000L;
			node.manager.sendGroupPostReporting(groupId,
					GroupTrBody.encodeText("earlier " + i), 0L);
		}
		for (int i = 0; i < 30; i++) node.addContact(key((byte) (10 + i)));
		ContactId owner = node.addContact(creatorKey);
		node.now += 1000L;
		node.manager.sendGroupPostReporting(groupId,
				GroupTrBody.encodeText("hello"), 0L);
		node.forgetReads();
		int queriesBefore = node.queries();

		node.removeContactThroughMessaging(owner);

		assertTrue("the copy held for the other member is enough",
				node.keptUnshared().isEmpty());
		assertTrue("only the candidate and its other copy are read: "
				+ node.metadataReads(), node.metadataReads() <= 2);
		assertTrue("conversations of contacts outside the group are not"
				+ " searched: " + (node.queries() - queriesBefore),
				node.queries() - queriesBefore <= 3);
	}

	private void assertNoDeleteRecord(GroupTrTestNode node) throws Exception {
		for (GroupTrTestNode.Sent s : node.sent) {
			assertFalse("no delete goes to a member who never had the post",
					s.body.getLong(0) == 47L);
		}
	}

	private static byte[] key(byte b) {
		byte[] k = new byte[32];
		Arrays.fill(k, b);
		return k;
	}
}
