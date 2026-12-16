package org.zerionproject.app.channel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.channel.ChannelConstants;
import org.zerionproject.app.api.channel.ChannelPost;
import org.zerionproject.app.api.channel.ChannelRefusedException;
import org.zerionproject.core.api.crypto.CryptoComponent;

import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ChannelDeletedStateTest {

	private final Random random = new Random(7331);
	private ChannelTestNode publisher;

	@Before
	public void setUp() {
		CryptoComponent crypto = DaggerChannelCryptoTestComponent.create()
				.getCryptoComponent();
		publisher = new ChannelTestNode(crypto,
				new ChannelTestNode.MutableClock(),
				new FakeOnionNetwork(random));
	}

	@After
	public void tearDown() {
		publisher.deleteFiles();
	}

	@Test
	public void aPostThatOnlySaysDeletedIsNotADeletion() {
		ChannelPost literal = post(ChannelConstants.DELETED_POST_PLACEHOLDER);
		assertFalse(literal.isDeleted());
		assertFalse(literal.withFlags(true, false).isDeleted());
		assertFalse(literal.asEdited("x").isDeleted());
	}

	@Test
	public void aDeletionKeepsItsStateThroughEveryCopy() {
		ChannelPost gone = post("the original words").asDeleted();
		assertTrue(gone.isDeleted());
		assertEquals(ChannelConstants.DELETED_POST_PLACEHOLDER,
				gone.getBody());
		assertTrue(gone.getAttachments().isEmpty());
		assertTrue(gone.withFlags(true, false).isDeleted());
		assertTrue(gone.withheld().isDeleted());
		assertTrue(gone.asShown("y", Collections.emptyList()).isDeleted());
	}

	@Test
	public void theFeedMarksOnlyARealDeletionAsDeleted() throws Exception {
		byte[] id = publisher.manager.createChannel("name", "about", false)
				.getChannelId();
		publisher.manager.publishPost(id, "kept", 0L);
		publisher.manager.publishPost(id, "taken back", 0L);
		publisher.manager.publishPost(id, ChannelConstants.TOMBSTONE_PREFIX
				+ ChannelStore.hex(id) + ":1:D", 0L);

		List<ChannelPost> shown = publisher.manager.getRecentPosts(id, 10L);

		assertEquals(2, shown.size());
		assertFalse(shown.get(0).isDeleted());
		assertEquals("kept", shown.get(0).getBody());
		assertTrue(shown.get(1).isDeleted());
		assertEquals(1L, shown.get(1).getSeqNum());
	}

	@Test
	public void theOwnerCannotPublishAPostThatOnlySaysDeleted()
			throws Exception {
		byte[] id = publisher.manager.createChannel("name", "about", true)
				.getChannelId();
		for (String body : new String[] {
				ChannelConstants.DELETED_POST_PLACEHOLDER,
				"  " + ChannelConstants.DELETED_POST_PLACEHOLDER + "\n"}) {
			try {
				publisher.manager.publishPost(id, body, 0L);
				fail();
			} catch (ChannelRefusedException expected) {
			}
		}
		publisher.manager.publishPost(id, "this post was [deleted] by me",
				0L);
		List<ChannelPost> shown = publisher.manager.getRecentPosts(id, 10L);
		assertEquals(1, shown.size());
		assertFalse(shown.get(0).isDeleted());
	}

	@Test
	public void theReservedTextIsRecognisedWithSurroundingSpace() {
		assertTrue(ChannelPostMarkers.looksDeleted("[deleted]"));
		assertTrue(ChannelPostMarkers.looksDeleted(" [deleted] "));
		assertFalse(ChannelPostMarkers.looksDeleted("[deleted] later"));
		assertFalse(ChannelPostMarkers.looksDeleted("[Deleted]"));
		assertFalse(ChannelMemberPosts.validBody("[deleted]"));
	}

	private static ChannelPost post(String body) {
		return new ChannelPost(new byte[ChannelConstants.CHANNEL_ID_BYTES],
				1L, new byte[ChannelConstants.PREV_HASH_BYTES], 0L, body,
				Collections.<ChannelPost.ChannelAttachment>emptyList(), 0L,
				new byte[64], false);
	}
}
