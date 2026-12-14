package org.zerionproject.core.crypto;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.crypto.async.AsyncEnvelope;
import org.zerionproject.core.crypto.async.AsyncSealedSender;
import org.zerionproject.core.system.SystemClock;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.api.crypto.PostQuantumConstants.HYBRID_SIGNATURE_BYTES;

public class AsyncSealedSenderTest {

	private final Random random = new Random(2);
	private CryptoComponent crypto;
	private AsyncSealedSender sealer;

	private KeyPair rIdSig;
	private KeyPair rIdAgree;
	private KeyPair rPrekey;
	private KeyPair sIdSig;
	private byte[] defaultLinkKey;

	@Before
	public void setUp() {
		crypto = new CryptoComponentImpl(() -> null,
				new ScryptKdf(new SystemClock()));
		sealer = new AsyncSealedSender(crypto);
		rIdSig = crypto.generateHybridSignatureKeyPair();
		rIdAgree = crypto.generateHybridAgreementKeyPair();
		rPrekey = crypto.generateHybridAgreementKeyPair();
		sIdSig = crypto.generateHybridSignatureKeyPair();
		defaultLinkKey = bytes(AsyncSealedSender.LINK_KEY_BYTES);
	}

	private AsyncSealedSender.SealRequest sealRequest(byte[] payload) {
		AsyncSealedSender.SealRequest r = new AsyncSealedSender.SealRequest();
		r.recipientAgreementPub = rPrekey.getPublic();
		r.prekeyKind = AsyncEnvelope.PREKEY_KIND_ONE_TIME;
		r.prekeyId = bytes(AsyncEnvelope.PREKEY_ID_BYTES);
		r.signedPrekeyId = 7L;
		r.recipientIdentitySigPub = rIdSig.getPublic().getEncoded();
		r.recipientIdentityAgreePub = rIdAgree.getPublic().getEncoded();
		r.senderIdentitySigPub = sIdSig.getPublic().getEncoded();
		r.messageType = 5;
		r.payload = payload;
		r.ttl = 3600L;
		r.dedupId = bytes(AsyncEnvelope.DEDUP_ID_BYTES);
		r.sendTimestamp = 123456789L;
		r.senderLinkKey = defaultLinkKey;
		return r;
	}

	private AsyncSealedSender.SealRequest requestWithoutLinkKey(
			byte[] payload) {
		AsyncSealedSender.SealRequest r = sealRequest(payload);
		r.senderLinkKey = null;
		return r;
	}

	private AsyncSealedSender.OpenRequest openRequestWithoutLinkKeys() {
		AsyncSealedSender.OpenRequest o = new AsyncSealedSender.OpenRequest();
		o.recipientAgreementKeyPair = rPrekey;
		o.recipientIdentitySigPub = rIdSig.getPublic().getEncoded();
		o.recipientIdentityAgreePub = rIdAgree.getPublic().getEncoded();
		return o;
	}

	private AsyncSealedSender.OpenRequest openRequest() {
		return openRequest(defaultLinkKey);
	}

	private AsyncSealedSender.OpenRequest openRequest(byte[] linkKey) {
		AsyncSealedSender.OpenRequest o = openRequestWithoutLinkKeys();
		byte[] senderPub = sIdSig.getPublic().getEncoded();
		o.senderLinkKeys = peer -> java.util.Arrays.equals(peer, senderPub)
				? linkKey : null;
		return o;
	}

	private AsyncSealedSender.SealRequest keyedRequest(byte[] payload,
			byte[] linkKey) {
		AsyncSealedSender.SealRequest r = sealRequest(payload);
		r.senderLinkKey = linkKey;
		return r;
	}

	private byte[] bytes(int n) {
		byte[] b = new byte[n];
		random.nextBytes(b);
		return b;
	}

	@Test
	public void roundTripRecoversPayloadSenderAndTimestamp() throws Exception {
		byte[] payload = "hello over the mesh".getBytes();
		byte[] envelope = sealer.seal(sealRequest(payload));
		AsyncSealedSender.OpenedMessage m =
				sealer.open(envelope, openRequest());
		assertArrayEquals(payload, m.getPayload());
		assertEquals(5, m.getMessageType());
		assertEquals(123456789L, m.getSendTimestamp());
		assertArrayEquals(sIdSig.getPublic().getEncoded(),
				m.getSenderIdentitySigPub());
	}

	@Test
	public void emptyPayloadRoundTrips() throws Exception {
		byte[] envelope = sealer.seal(sealRequest(new byte[0]));
		AsyncSealedSender.OpenedMessage m =
				sealer.open(envelope, openRequest());
		assertEquals(0, m.getPayload().length);
	}

	@Test
	public void tamperingWithAeadBlobFails() throws Exception {
		byte[] envelope = sealer.seal(sealRequest("x".getBytes()));
		envelope[envelope.length - 1] ^= 0x01;
		expectFailure(envelope);
	}

	@Test
	public void tamperingWithKemCiphertextFails() throws Exception {
		byte[] envelope = sealer.seal(sealRequest("x".getBytes()));
		envelope[AsyncEnvelope.OFF_KEM_CIPHERTEXT] ^= 0x01;
		expectFailure(envelope);
	}

	@Test
	public void tamperingWithTtlFails() throws Exception {
		byte[] envelope = sealer.seal(sealRequest("x".getBytes()));
		envelope[AsyncEnvelope.OFF_TTL] ^= 0x01;
		expectFailure(envelope);
	}

	@Test
	public void tamperingWithEphemeralFails() throws Exception {
		byte[] envelope = sealer.seal(sealRequest("x".getBytes()));
		envelope[AsyncEnvelope.OFF_EPHEMERAL_PUB] ^= 0x01;
		expectFailure(envelope);
	}

	@Test
	public void wrongRecipientPrekeyFails() throws Exception {
		byte[] envelope = sealer.seal(sealRequest("x".getBytes()));
		AsyncSealedSender.OpenRequest o = openRequest();
		o.recipientAgreementKeyPair = crypto.generateHybridAgreementKeyPair();
		try {
			sealer.open(envelope, o);
			fail("expected failure");
		} catch (Exception expected) {
		}
	}

	@Test
	public void wrongRecipientIdentityFails() throws Exception {
		byte[] envelope = sealer.seal(sealRequest("x".getBytes()));
		AsyncSealedSender.OpenRequest o = openRequest();
		o.recipientIdentitySigPub =
				crypto.generateHybridSignatureKeyPair().getPublic()
						.getEncoded();
		try {
			sealer.open(envelope, o);
			fail("expected failure");
		} catch (Exception expected) {
		}
	}

	@Test
	public void keyedRecordOpensWithTheSharedLinkKey() throws Exception {
		byte[] linkKey = bytes(AsyncSealedSender.LINK_KEY_BYTES);
		byte[] payload = "keyed hello".getBytes();
		byte[] envelope = sealer.seal(keyedRequest(payload, linkKey));
		AsyncSealedSender.OpenedMessage m =
				sealer.open(envelope, openRequest(linkKey));
		assertArrayEquals(payload, m.getPayload());
		assertEquals(5, m.getMessageType());
		assertEquals(123456789L, m.getSendTimestamp());
		assertArrayEquals(sIdSig.getPublic().getEncoded(),
				m.getSenderIdentitySigPub());
	}

	@Test
	public void keyedRecordFailsWithAnotherLinkKey() throws Exception {
		byte[] linkKey = bytes(AsyncSealedSender.LINK_KEY_BYTES);
		byte[] envelope = sealer.seal(keyedRequest("x".getBytes(), linkKey));
		expectFailure(envelope,
				openRequest(bytes(AsyncSealedSender.LINK_KEY_BYTES)));
	}

	@Test
	public void keyedRecordFailsWithoutALinkKeyForTheSender()
			throws Exception {
		byte[] linkKey = bytes(AsyncSealedSender.LINK_KEY_BYTES);
		byte[] envelope = sealer.seal(keyedRequest("x".getBytes(), linkKey));
		expectFormatException(envelope, openRequestWithoutLinkKeys());
		AsyncSealedSender.OpenRequest none = openRequestWithoutLinkKeys();
		none.senderLinkKeys = peer -> null;
		expectFormatException(envelope, none);
	}

	@Test
	public void sealWithoutALinkKeyThrowsBeforeAnyKeyIsGenerated()
			throws Exception {
		List<String> calls = new ArrayList<>();
		CryptoComponent recording = (CryptoComponent) Proxy.newProxyInstance(
				CryptoComponent.class.getClassLoader(),
				new Class<?>[] {CryptoComponent.class},
				(proxy, method, args) -> {
					calls.add(method.getName());
					try {
						return method.invoke(crypto, args);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				});
		AsyncSealedSender recordingSealer = new AsyncSealedSender(recording);
		try {
			recordingSealer.seal(requestWithoutLinkKey("x".getBytes()));
			fail("expected GeneralSecurityException");
		} catch (GeneralSecurityException expected) {
		}
		assertEquals(new ArrayList<String>(), calls);
		byte[] envelope = recordingSealer.seal(sealRequest("x".getBytes()));
		assertTrue(calls.contains("generateHybridAgreementKeyPair"));
		assertArrayEquals("x".getBytes(),
				sealer.open(envelope, openRequest()).getPayload());
	}

	@Test
	public void signedEnvelopeWithAValidSignatureIsRefused()
			throws Exception {
		byte[] payload = "signed as before".getBytes();
		byte[] envelope = EarlierMeshForms.signedEnvelope(crypto,
				requestWithoutLinkKey(payload), sIdSig.getPrivate());
		assertTrue(EarlierMeshForms.signedEnvelopeSignatureHolds(crypto,
				envelope, openRequestWithoutLinkKeys()));
		expectFormatException(envelope, openRequestWithoutLinkKeys());
		expectFormatException(envelope, openRequest());
		AsyncSealedSender.OpenRequest neverAsked =
				openRequestWithoutLinkKeys();
		neverAsked.senderLinkKeys = peer -> {
			throw new AssertionError("a signed record asks for no link key");
		};
		expectFormatException(envelope, neverAsked);
	}

	@Test
	public void keyedEnvelopeWithNonZeroPaddingIsRefused() throws Exception {
		int paddingBytes = HYBRID_SIGNATURE_BYTES
				- AsyncSealedSender.TAG_BYTES;
		byte[] payload = "padded".getBytes();
		byte[] clean = EarlierMeshForms.keyedEnvelopeWithPadding(crypto,
				sealRequest(payload), defaultLinkKey,
				new byte[paddingBytes]);
		assertArrayEquals(payload,
				sealer.open(clean, openRequest()).getPayload());
		for (int pos : new int[] {0, paddingBytes / 2, paddingBytes - 1}) {
			for (int bit : new int[] {0x01, 0x80}) {
				byte[] padding = new byte[paddingBytes];
				padding[pos] = (byte) bit;
				byte[] envelope = EarlierMeshForms.keyedEnvelopeWithPadding(
						crypto, sealRequest(payload), defaultLinkKey,
						padding);
				expectFormatException(envelope, openRequest());
			}
		}
		byte[] cancelling = new byte[paddingBytes];
		cancelling[3] = 0x40;
		cancelling[4] = 0x40;
		expectFormatException(EarlierMeshForms.keyedEnvelopeWithPadding(
				crypto, sealRequest(payload), defaultLinkKey, cancelling),
				openRequest());
	}

	@Test
	public void keyedAndSignedEnvelopesHaveTheSameLength() throws Exception {
		byte[] payload = bytes(300);
		byte[] signed = EarlierMeshForms.signedEnvelope(crypto,
				requestWithoutLinkKey(payload), sIdSig.getPrivate());
		byte[] keyed = sealer.seal(keyedRequest(payload,
				bytes(AsyncSealedSender.LINK_KEY_BYTES)));
		assertEquals(signed.length, keyed.length);
	}

	@Test
	public void tamperedKeyedPayloadFails() throws Exception {
		byte[] linkKey = bytes(AsyncSealedSender.LINK_KEY_BYTES);
		byte[] envelope = sealer.seal(keyedRequest("abc".getBytes(), linkKey));
		envelope[AsyncEnvelope.HEADER_BYTES + 16
				+ org.zerionproject.core.api.crypto.PostQuantumConstants
				.HYBRID_SIGNATURE_PUBLIC_KEY_BYTES + 1] ^= 0x01;
		expectFailure(envelope, openRequest(linkKey));
		byte[] trailer = sealer.seal(keyedRequest("abc".getBytes(), linkKey));
		trailer[trailer.length - 1] ^= 0x01;
		expectFailure(trailer, openRequest(linkKey));
	}

	@Test
	public void keyedRecordIsBoundToTheRecipient() throws Exception {
		byte[] linkKey = bytes(AsyncSealedSender.LINK_KEY_BYTES);
		byte[] envelope = sealer.seal(keyedRequest("x".getBytes(), linkKey));
		AsyncSealedSender.OpenRequest o = openRequest(linkKey);
		o.recipientIdentitySigPub =
				crypto.generateHybridSignatureKeyPair().getPublic()
						.getEncoded();
		expectFailure(envelope, o);
	}

	private void expectFailure(byte[] envelope) {
		expectFailure(envelope, openRequest());
	}

	private void expectFormatException(byte[] envelope,
			AsyncSealedSender.OpenRequest o) throws Exception {
		try {
			sealer.open(envelope, o);
			fail("expected FormatException");
		} catch (FormatException expected) {
		}
	}

	private void expectFailure(byte[] envelope,
			AsyncSealedSender.OpenRequest o) {
		try {
			sealer.open(envelope, o);
			fail("expected failure");
		} catch (Exception expected) {
		}
	}
}
