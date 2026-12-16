package org.zerionproject.app.channel;

import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.channel.ChannelConstants;
import org.zerionproject.app.api.channel.ChannelPost;
import org.zerionproject.core.api.crypto.CryptoComponent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ChannelPostTtlTest {

	private static final long HOUR = 3_600_000L;
	private static final long MAX_TTL_MS =
			ChannelConstants.MAX_TTL_SECONDS * 1000L;

	private ChannelPostValidator validator;

	@Before
	public void setUp() {
		CryptoComponent crypto = DaggerChannelCryptoTestComponent.create()
				.getCryptoComponent();
		ChannelCodec codec = new ChannelCodec(crypto);
		validator = new ChannelPostValidator(codec,
				new ChannelSignatures(crypto),
				new ChannelChainVerifier(codec));
	}

	@Test
	public void theLargestTtlIsThirtyDays() {
		assertEquals(ChannelConstants.TTL_THIRTY_DAYS_MS, MAX_TTL_MS);
		assertTrue(ChannelPost.isValidTtlMs(0L));
		assertTrue(ChannelPost.isValidTtlMs(HOUR));
		assertTrue(ChannelPost.isValidTtlMs(MAX_TTL_MS));
		assertFalse(ChannelPost.isValidTtlMs(MAX_TTL_MS + 1L));
		assertFalse(ChannelPost.isValidTtlMs(-1L));
		assertFalse(ChannelPost.isValidTtlMs(Long.MAX_VALUE));
		assertFalse(ChannelPost.isValidTtlMs(Long.MIN_VALUE));
	}

	@Test
	public void aReceivedPostWithATtlOutOfRangeIsRefused() {
		assertEquals(ChannelPostValidator.Result.TTL_OUT_OF_RANGE,
				validator.validateChain(post(1000L * HOUR, Long.MAX_VALUE),
						null, false));
		assertEquals(ChannelPostValidator.Result.TTL_OUT_OF_RANGE,
				validator.validateChain(post(1000L * HOUR, MAX_TTL_MS + 1L),
						null, false));
		assertEquals(ChannelPostValidator.Result.TTL_OUT_OF_RANGE,
				validator.validateChain(post(1000L * HOUR, -HOUR), null,
						false));
	}

	@Test
	public void aReceivedPostWithAnAllowedTtlPassesTheChainCheck() {
		assertEquals(ChannelPostValidator.Result.OK,
				validator.validateChain(post(1000L * HOUR, MAX_TTL_MS), null,
						false));
		assertEquals(ChannelPostValidator.Result.OK,
				validator.validateChain(post(1000L * HOUR, 0L), null, false));
	}

	@Test
	public void theExpiryNeverWrapsIntoThePast() {
		ChannelPost late = post(Long.MAX_VALUE - HOUR, Long.MAX_VALUE);
		assertEquals(Long.MAX_VALUE, late.getExpiryMs());
		ChannelPost edge = post(Long.MAX_VALUE - 10L, 11L);
		assertEquals(Long.MAX_VALUE, edge.getExpiryMs());
		ChannelPost fits = post(Long.MAX_VALUE - 10L, 10L);
		assertEquals(Long.MAX_VALUE, fits.getExpiryMs());
		assertEquals(5L * HOUR, post(4L * HOUR, HOUR).getExpiryMs());
	}

	@Test
	public void aPostWithoutTtlNeverExpires() {
		assertEquals(Long.MAX_VALUE, post(4L * HOUR, 0L).getExpiryMs());
		assertEquals(Long.MAX_VALUE, post(4L * HOUR, -1L).getExpiryMs());
	}

	@Test
	public void noPlaceAddsTheTtlToTheTimeByHand() throws Exception {
		String[] files = {
				"src/main/java/org/zerionproject/app/channel/"
						+ "ChannelManagerImpl.java",
				"src/main/java/org/zerionproject/app/channel/"
						+ "ChannelPostStore.java"};
		for (String f : files) {
			String src = new String(Files.readAllBytes(Paths.get(f)),
					StandardCharsets.UTF_8).replaceAll("\\s+", " ");
			assertFalse(f, src.contains("getTimestampHourMs() + p.getTtlMs()"));
			assertFalse(f, src.contains(
					"getTimestampHourMs() + target.getTtlMs()"));
		}
	}

	private static ChannelPost post(long timestampHourMs, long ttlMs) {
		return new ChannelPost(new byte[ChannelConstants.CHANNEL_ID_BYTES],
				0L, new byte[ChannelConstants.PREV_HASH_BYTES],
				timestampHourMs, "hello",
				Collections.<ChannelPost.ChannelAttachment>emptyList(), ttlMs,
				new byte[64], false);
	}
}
