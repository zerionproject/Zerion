package org.zerionproject.app.channel;

import org.zerionproject.app.api.channel.ChannelComment;
import org.zerionproject.app.api.channel.ChannelConstants;
import org.zerionproject.app.api.channel.ChannelDelegationCert;
import org.zerionproject.app.api.channel.ChannelPost;
import org.zerionproject.app.api.channel.ChannelReaction;
import org.zerionproject.app.api.channel.ChannelState;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.HybridSignaturePrivateKey;
import org.zerionproject.core.api.crypto.HybridSignaturePublicKey;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.data.BdfDictionary;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ChannelManifestLimitsTest {

	private static final long HOUR = 3_600_000L;
	private static final String V3 =
			"abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwx";

	private final Random random = new Random(4242);
	private ChannelCodec codec;
	private ChannelPullCodec pullCodec;
	private ChannelSignatures signatures;
	private ChannelPullProtocol protocol;
	private KeyPair publisher;
	private byte[] salt;
	private byte[] channelId;

	@Before
	public void setUp() {
		CryptoComponent crypto = DaggerChannelCryptoTestComponent.create()
				.getCryptoComponent();
		ChannelCodecTestComponent bdf =
				DaggerChannelCodecTestComponent.create();
		codec = new ChannelCodec(crypto);
		pullCodec = new ChannelPullCodec(bdf.getBdfReaderFactory(),
				bdf.getBdfWriterFactory());
		signatures = new ChannelSignatures(crypto);
		ChannelChainVerifier chain = new ChannelChainVerifier(codec);
		protocol = new ChannelPullProtocol(codec, pullCodec,
				new ChannelHmacChallenge(crypto),
				new ChannelContentKey(crypto),
				new ChannelPostValidator(codec, signatures, chain),
				signatures, crypto);
		publisher = crypto.generateHybridSignatureKeyPair();
		salt = new byte[32];
		random.nextBytes(salt);
		channelId = crypto.hash("org.zerionproject/CHANNEL_ID",
				publisher.getPublic().getEncoded(), salt);
	}

	@Test
	public void aDescriptionAtTheLimitIsAdopted() throws Exception {
		String about = repeat('d', ChannelConstants.MAX_CHANNEL_DESCRIPTION_CHARS);
		ChannelPullProtocol.ProcessResult r = merge("name", about);
		assertTrue(r.ok);
		assertEquals(about, r.mergedState.getDescription());
	}

	@Test
	public void anOverlongDescriptionIsRefused() throws Exception {
		ChannelPullProtocol.ProcessResult r = merge("name", repeat('d',
				ChannelConstants.MAX_CHANNEL_DESCRIPTION_CHARS + 1));
		assertFalse(r.ok);
	}

	@Test
	public void anOverlongNameIsRefused() throws Exception {
		assertTrue(merge(repeat('n', ChannelConstants.MAX_CHANNEL_NAME_CHARS),
				"about").ok);
		assertFalse(merge(repeat('n',
				ChannelConstants.MAX_CHANNEL_NAME_CHARS + 1), "about").ok);
	}

	@Test
	public void theSameLimitsHoldWhenCreatingAndReceiving() {
		assertTrue(ChannelManifestLimits.fits("", ""));
		assertTrue(ChannelManifestLimits.fits(
				repeat('n', ChannelConstants.MAX_CHANNEL_NAME_CHARS),
				repeat('d', ChannelConstants.MAX_CHANNEL_DESCRIPTION_CHARS)));
		assertFalse(ChannelManifestLimits.fits("n", repeat('d',
				ChannelConstants.MAX_CHANNEL_DESCRIPTION_CHARS + 1)));
		assertFalse(ChannelManifestLimits.fits(repeat('n',
				ChannelConstants.MAX_CHANNEL_NAME_CHARS + 1), ""));
	}

	private static String repeat(char c, int n) {
		StringBuilder sb = new StringBuilder(n);
		for (int i = 0; i < n; i++) sb.append(c);
		return sb.toString();
	}

	private ChannelPullProtocol.ProcessResult merge(String name, String about)
			throws Exception {
		HybridSignaturePublicKey pub =
				(HybridSignaturePublicKey) publisher.getPublic();
		List<ChannelDelegationCert> none = Collections.emptyList();
		List<Long> revoked = Collections.emptyList();
		byte[] input = codec.manifestSignedInput(channelId, salt,
				pub.getEd25519PublicKey(), pub.getMlDsaPublicKey(), name,
				about, null, HOUR, true, null, V3, 2L, null, none,
				revoked, ChannelState.NO_PINNED_POST, false, true);
		byte[] sig = signatures.signManifest(input,
				(HybridSignaturePrivateKey) publisher.getPrivate());
		BdfDictionary manifest = pullCodec.encodeManifest(channelId, salt,
				pub.getEd25519PublicKey(), pub.getMlDsaPublicKey(), name,
				about, null, HOUR, true, null, V3, 2L, null, none,
				revoked, ChannelState.NO_PINNED_POST, false, true, sig);
		byte[] response = pullCodec.encodePullResponse(manifest,
				Collections.<ChannelPost>emptyList(), null,
				Collections.<String>emptyList(),
				Collections.<ChannelReaction>emptyList(),
				Collections.<ChannelComment>emptyList());
		ChannelState local = new ChannelState(channelId, salt,
				pub.getEd25519PublicKey(), pub.getMlDsaPublicKey(), "", "",
				null, HOUR, true, null, V3, 1L, false, -1L, null, null,
				none, revoked, 0L);
		return protocol.processSubscriberResponse(response, local,
				Collections.<ChannelPost>emptyList(), null);
	}
}
