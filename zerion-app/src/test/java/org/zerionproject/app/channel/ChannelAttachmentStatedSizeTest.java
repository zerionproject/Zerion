package org.zerionproject.app.channel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.channel.AttachmentBlob;
import org.zerionproject.app.api.channel.ChannelConstants;
import org.zerionproject.app.api.channel.ChannelPost;
import org.zerionproject.core.api.crypto.CryptoComponent;

import java.util.Collections;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class ChannelAttachmentStatedSizeTest {

	private final Random random = new Random(7);
	private CryptoComponent crypto;
	private ChannelTestNode publisher;
	private ChannelTestNode subscriber;
	private ChannelTestNode.TestChannel channel;

	@Before
	public void setUp() {
		crypto = DaggerChannelCryptoTestComponent.create()
				.getCryptoComponent();
		ChannelTestNode.MutableClock clock =
				new ChannelTestNode.MutableClock();
		channel = new ChannelTestNode.TestChannel(crypto, random);
		publisher = new ChannelTestNode(crypto, clock,
				ChannelTestNode.noTransport());
		subscriber = new ChannelTestNode(crypto, clock,
				ChannelTestNode.servedBy(publisher, channel.channelId));
	}

	@After
	public void tearDown() {
		publisher.deleteFiles();
		subscriber.deleteFiles();
	}

	private AttachmentBlob fetch(byte[] plain, long statedSize)
			throws Exception {
		byte[] key = publisher.contentKey.generateAttachmentKey();
		byte[] blob = publisher.contentKey.encryptBlob(key,
				channel.channelId, "image/jpeg", statedSize, plain);
		byte[] blobHash = crypto.hash(
				"org.zerionproject/CHANNEL_ATTACHMENT_BLOB", blob);
		ChannelPost post = publisher.post(channel, 0,
				new byte[ChannelConstants.PREV_HASH_BYTES], "photo",
				Collections.singletonList(new ChannelPost.ChannelAttachment(
						blobHash, statedSize, "image/jpeg", key, null)));
		publisher.seedPublisher(channel, true, null, null, false,
				Collections.singletonList(post));
		publisher.blobStore.put(channel.channelId, blobHash, blob);
		subscriber.seedSubscriber(channel, true, null, null,
				Collections.singletonList(post));
		return subscriber.manager.fetchAttachment(channel.channelId, 0L,
				blobHash);
	}

	@Test
	public void anAttachmentOfTheStatedSizeIsShown() throws Exception {
		byte[] plain = new byte[4096];
		random.nextBytes(plain);
		AttachmentBlob shown = fetch(plain, plain.length);
		assertNotNull(shown);
		assertArrayEquals(plain, shown.getPlaintextBytes());
	}

	@Test
	public void anAttachmentLargerThanStatedIsRefused() throws Exception {
		byte[] plain = new byte[4096];
		random.nextBytes(plain);
		assertNull(fetch(plain, 10));
	}

	@Test
	public void anAttachmentSmallerThanStatedIsRefused() throws Exception {
		byte[] plain = new byte[100];
		random.nextBytes(plain);
		assertNull(fetch(plain, 1024 * 1024));
	}
}
