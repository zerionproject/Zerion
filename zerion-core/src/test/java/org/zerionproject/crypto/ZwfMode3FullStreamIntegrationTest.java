package org.zerionproject.crypto;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.crypto.pcs.DhRatchetState;
import org.zerionproject.core.api.crypto.pcs.MlKemProvider;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet;
import org.zerionproject.core.api.crypto.pcs.Mode3FullState;
import org.zerionproject.core.api.crypto.pcs.PcsRatchet;
import org.zerionproject.core.api.crypto.pcs.PcsSessionState;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.crypto.AuthenticatedCipher;
import org.zerionproject.core.crypto.XSalsa20Poly1305AuthenticatedCipher;
import org.zerionproject.core.crypto.pcs.PcsRatchetImpl;
import org.zerionproject.core.test.TestSecureRandomProvider;
import org.junit.Before;
import org.zerionproject.core.api.crypto.pcs.MlKemKeyPair;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_RECV_ROTATION_INTERVAL;
import static org.zerionproject.wire.ZwfConstants.FRAME_LENGTH;
import static org.zerionproject.wire.ZwfConstants.STREAM_HEADER_LENGTH;
import static org.zerionproject.wire.ZwfConstants.TAG_LENGTH;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ZwfMode3FullStreamIntegrationTest {

	private CryptoComponent crypto;
	private PcsRatchet ratchet;
	private Mode3FullRatchet mode3FullRatchet;
	private MlKemProvider mlKemProvider;

	@Before
	public void setUp() throws Exception {
		Class<?> cryptoImplClass = Class.forName(
				"org.zerionproject.core.crypto.CryptoComponentImpl");
		Constructor<?> constructor = cryptoImplClass.getDeclaredConstructor(
				Class.forName(
						"org.zerionproject.core.api.system.SecureRandomProvider"),
				Class.forName(
						"org.zerionproject.core.crypto.PasswordBasedKdf"));
		constructor.setAccessible(true);
		crypto = (CryptoComponent) constructor.newInstance(
				new TestSecureRandomProvider(), null);
		Clock clock = new Clock() {
			@Override
			public long currentTimeMillis() {
				return System.currentTimeMillis();
			}

			@Override
			public void sleep(long ms) throws InterruptedException {
				Thread.sleep(ms);
			}
		};
		ratchet = new PcsRatchetImpl(crypto);
		Class<?> providerImpl = Class.forName(
				"org.zerionproject.core.crypto.pcs.MlKemProviderImpl");
		Constructor<?> providerCtor = providerImpl.getDeclaredConstructor(
				java.security.SecureRandom.class);
		providerCtor.setAccessible(true);
		mlKemProvider = (MlKemProvider) providerCtor
				.newInstance(crypto.getSecureRandom());
		Class<?> ratchetImpl = Class.forName(
				"org.zerionproject.core.crypto.pcs.Mode3FullRatchetImpl");
		Constructor<?> ratchetCtor = ratchetImpl.getDeclaredConstructor(
				CryptoComponent.class, MlKemProvider.class);
		ratchetCtor.setAccessible(true);
		mode3FullRatchet = (Mode3FullRatchet) ratchetCtor.newInstance(
				crypto, mlKemProvider);
	}

	private AuthenticatedCipher cipher() {
		return new XSalsa20Poly1305AuthenticatedCipher();
	}

	private SecretKey randomKey() {
		byte[] k = new byte[SecretKey.LENGTH];
		crypto.getSecureRandom().nextBytes(k);
		return new SecretKey(k);
	}

	private byte[] randomBytes(int n) {
		byte[] b = new byte[n];
		crypto.getSecureRandom().nextBytes(b);
		return b;
	}

	private PcsSessionState stateWith(SecretKey rootKey, Mode3FullState m3f) {
		KeyPair dhKp = crypto.generateAgreementKeyPair();
		DhRatchetState dh = new DhRatchetState(dhKp, null);
		return PcsSessionState.createInitialMode3Full(rootKey, rootKey, dh, m3f);
	}

	private static final class Pair {
		final PcsSessionState sender;
		final PcsSessionState receiver;

		Pair(PcsSessionState sender, PcsSessionState receiver) {
			this.sender = sender;
			this.receiver = receiver;
		}
	}

	private Pair hybridPair(SecretKey rootKey) {
		Mode3FullState receiverM3f = mode3FullRatchet.createInitialState();
		Mode3FullState senderM3f = mode3FullRatchet.createInitialState()
				.withRecvAdvanceHybrid(
						receiverM3f.getOurActiveKeyPair().getEncapsulationKey(),
						receiverM3f.getOurActiveKeyPair().getX25519PublicKey());
		return new Pair(stateWith(rootKey, senderM3f),
				stateWith(rootKey, receiverM3f));
	}

	@Test
	public void aFrameAdvertisingARejectedKeyIsAFormatError()
			throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		byte[] streamHeaderNonce = randomBytes(24);
		Mode3FullState receiverM3f = mode3FullRatchet.createInitialState();
		byte[] bad = new byte[org.zerionproject.core.api.crypto.pcs.PcsConstants
				.MLKEM_ENCAPSULATION_KEY_SIZE];
		Arrays.fill(bad, (byte) 0xFF);
		MlKemKeyPair honest = mode3FullRatchet.createInitialState()
				.getOurActiveKeyPair();
		MlKemKeyPair advertisingBad = new MlKemKeyPair(bad,
				honest.getDecapsulationKey(), Arrays.copyOf(bad,
				org.zerionproject.core.api.crypto.pcs.PcsConstants
						.MLKEM_EK_SEED_SIZE), Arrays.copyOfRange(bad,
				org.zerionproject.core.api.crypto.pcs.PcsConstants
						.MLKEM_EK_SEED_SIZE, bad.length));
		Mode3FullState senderM3f = new Mode3FullState(
				receiverM3f.getOurActiveKeyPair().getEncapsulationKey(),
				advertisingBad, new java.util.LinkedHashMap<>(), 0);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				streamHeaderNonce, streamHeaderKey,
				stateWith(rootKey, senderM3f), null);
		byte[] msg = "poison".getBytes();
		enc.writeFrame(msg, msg.length, true);
		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey,
				stateWith(rootKey, receiverM3f), null);
		try {
			dec.readFrame(new byte[FRAME_LENGTH]);
			fail("the rejected key must not be accepted");
		} catch (org.zerionproject.core.api.FormatException expected) {
		}
	}

	@Test
	public void singleFrameHybridRoundTrip() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		byte[] streamHeaderNonce = randomBytes(24);
		Pair p = hybridPair(rootKey);

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				streamHeaderNonce, streamHeaderKey, p.sender, null);

		byte[] msg = "hello zerion 3.0 mode3full".getBytes();
		enc.writeFrame(msg, msg.length, true);

		assertEquals(TAG_LENGTH + STREAM_HEADER_LENGTH + FRAME_LENGTH,
				out.toByteArray().length);

		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey, p.receiver, null);

		byte[] buf = new byte[FRAME_LENGTH];
		int n = dec.readFrame(buf);
		assertTrue("expected payload, got " + n, n > 0);
		assertArrayEquals(msg, Arrays.copyOf(buf, n));
		assertEquals(1L, dec.getStreamId());
		assertEquals(-1, dec.readFrame(buf));
	}

	@Test
	public void manyFramesHybridRoundTrip() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		byte[] streamHeaderNonce = randomBytes(24);
		Pair p = hybridPair(rootKey);

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 7L, tag,
				streamHeaderNonce, streamHeaderKey, p.sender, null);

		int frames = 12;
		String[] sent = new String[frames];
		for (int i = 0; i < frames; i++) {
			sent[i] = "message-" + i + "-with-some-payload-bytes";
			byte[] m = sent[i].getBytes();
			enc.writeFrame(m, m.length, i == frames - 1);
		}
		assertEquals(TAG_LENGTH + STREAM_HEADER_LENGTH + frames * FRAME_LENGTH,
				out.toByteArray().length);

		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey, p.receiver, null);

		byte[] buf = new byte[FRAME_LENGTH];
		for (int i = 0; i < frames; i++) {
			int n = dec.readFrame(buf);
			assertTrue("frame " + i + " length " + n, n > 0);
			assertEquals("frame " + i, sent[i],
					new String(Arrays.copyOf(buf, n)));
		}
		assertEquals(7L, dec.getStreamId());
		assertEquals(-1, dec.readFrame(buf));
	}

	@Test
	public void emptyPayloadRoundTrips() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Pair p = hybridPair(rootKey);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey, p.sender, null);
		enc.writeFrame(new byte[0], 0, true);
		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey, p.receiver, null);
		int n = dec.readFrame(new byte[FRAME_LENGTH]);
		assertEquals(0, n);
	}

	@Test
	public void aPeerStuckOnOneOfOurKeyPairsIsCutOff() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Pair p = hybridPair(rootKey);

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey, p.sender, null);
		int frames = MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR + 1;
		for (int i = 0; i < frames; i++) {
			byte[] m = ("frame-" + i).getBytes();
			enc.writeFrame(m, m.length, false);
		}

		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey, p.receiver, null);
		AtomicLong received = new AtomicLong();
		dec.setReceivedSinceRotation(received);
		byte[] buf = new byte[FRAME_LENGTH];
		for (int i = 0; i < MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR; i++) {
			assertTrue("frame " + i, dec.readFrame(buf) > 0);
		}
		assertEquals(MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR, received.get());
		try {
			dec.readFrame(buf);
			fail("expected FormatException once the peer exceeds the limit");
		} catch (FormatException expected) {
		}
		assertEquals(MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR, received.get());
	}

	@Test
	public void theLimitCountsFramesInARowOnOneKeyPair() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Mode3FullState receiverInitial = mode3FullRatchet.createInitialState();
		MlKemKeyPair next =
				mode3FullRatchet.createInitialState().getOurActiveKeyPair();
		AtomicReference<Mode3FullState> receiverShared =
				new AtomicReference<>(receiverInitial.withSendAdvance(next));
		AtomicReference<Mode3FullState> senderShared = new AtomicReference<>(
				mode3FullRatchet.createInitialState().withRecvAdvanceHybrid(
						receiverInitial.getOurActiveKeyPair().getEncapsulationKey(),
						receiverInitial.getOurActiveKeyPair().getX25519PublicKey()));

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey,
				stateWith(rootKey, senderShared.get()), null,
				senderShared::get, senderShared::set, null, true);
		int perKey = MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR;
		for (int i = 0; i < 2 * perKey; i++) {
			if (i == perKey) {
				senderShared.set(senderShared.get().withRecvAdvanceHybrid(
						next.getEncapsulationKey(), next.getX25519PublicKey()));
			}
			byte[] m = ("frame-" + i).getBytes();
			enc.writeFrame(m, m.length, false);
		}

		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey,
				stateWith(rootKey, receiverInitial), null,
				receiverShared::get, receiverShared::set, null, true);
		byte[] buf = new byte[FRAME_LENGTH];
		for (int i = 0; i < 2 * perKey; i++) {
			assertTrue("frame " + i, dec.readFrame(buf) > 0);
			assertTrue("frame " + i, dec.lastFrameCarriedPqSecret());
		}
	}

	@Test
	public void openingSentinelFramesAreNotLimited() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey,
				stateWith(rootKey, mode3FullRatchet.createInitialState()),
				null);
		int frames = MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR + 1;
		for (int i = 0; i < frames; i++) {
			byte[] m = ("cover-" + i).getBytes();
			enc.writeFrame(m, m.length, false);
		}

		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey,
				stateWith(rootKey, mode3FullRatchet.createInitialState()),
				null);
		byte[] buf = new byte[FRAME_LENGTH];
		for (int i = 0; i < frames; i++) {
			assertTrue("frame " + i, dec.readFrame(buf) > 0);
			assertFalse(dec.lastFrameCarriedPqSecret());
		}
	}

	@Test
	public void receivedFramesRotateOurKeyPairAtTheNextSend()
			throws Exception {
		SecretKey rootKey = randomKey();
		Pair p = hybridPair(rootKey);
		byte[] before = p.sender.getMode3FullState().getOurActiveKeyPair()
				.getEncapsulationKey();

		AtomicReference<PcsSessionState> last = new AtomicReference<>();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				new ByteArrayOutputStream(), cipher(), ratchet,
				mode3FullRatchet, 1L, randomBytes(TAG_LENGTH), randomBytes(24),
				randomKey(), p.sender, last::set);
		AtomicLong received =
				new AtomicLong(MODE3_FULL_RECV_ROTATION_INTERVAL - 1);
		enc.setReceivedSinceRotation(received);

		enc.writeFrame("one".getBytes(), 3, false);
		assertArrayEquals(before, last.get().getMode3FullState()
				.getOurActiveKeyPair().getEncapsulationKey());

		received.incrementAndGet();
		enc.writeFrame("two".getBytes(), 3, false);
		assertFalse(Arrays.equals(before, last.get().getMode3FullState()
				.getOurActiveKeyPair().getEncapsulationKey()));
		assertEquals(0, received.get());
	}

	@Test
	public void tamperedFrameIsRejected() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Pair p = hybridPair(rootKey);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey, p.sender, null);
		enc.writeFrame("tamper me".getBytes(), 9, true);
		byte[] bytes = out.toByteArray();
		bytes[bytes.length - 100] ^= 0x01;
		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(bytes), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey, p.receiver, null);
		try {
			dec.readFrame(new byte[FRAME_LENGTH]);
			fail("expected FormatException on tampered frame");
		} catch (FormatException expected) {
		}
	}

	@Test
	public void wrongTagIsRejected() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Pair p = hybridPair(rootKey);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey, p.sender, null);
		enc.writeFrame("hi".getBytes(), 2, true);
		byte[] wrongTag = randomBytes(TAG_LENGTH);
		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, wrongTag, 0L, streamHeaderKey, p.receiver,
				null);
		try {
			dec.readFrame(new byte[FRAME_LENGTH]);
			fail("expected FormatException on wrong tag");
		} catch (FormatException expected) {
		}
	}

	@Test
	public void headerStreamIdMustMatchExpected() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Pair p = hybridPair(rootKey);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey, p.sender, null);
		enc.writeFrame("hi".getBytes(), 2, true);
		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 2L, streamHeaderKey, p.receiver,
				null);
		try {
			dec.readFrame(new byte[FRAME_LENGTH]);
			fail("expected FormatException on stream-id mismatch");
		} catch (FormatException expected) {
		}
	}

	@Test
	public void wrongStreamHeaderKeyIsRejected() throws Exception {
		SecretKey rootKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Pair p = hybridPair(rootKey);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), randomKey(), p.sender, null);
		enc.writeFrame("hi".getBytes(), 2, true);
		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, randomKey() , p.receiver,
				null);
		try {
			dec.readFrame(new byte[FRAME_LENGTH]);
			fail("expected FormatException on wrong stream header key");
		} catch (FormatException expected) {
		}
	}

	@Test
	public void postBootstrapZeroKemCiphertextIsRejected() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Mode3FullState receiverM3f = mode3FullRatchet.createInitialState();
		Mode3FullState senderWithKey = mode3FullRatchet.createInitialState()
				.withRecvAdvanceHybrid(
						receiverM3f.getOurActiveKeyPair().getEncapsulationKey(),
						receiverM3f.getOurActiveKeyPair().getX25519PublicKey());
		AtomicReference<Mode3FullState> injected = new AtomicReference<>();

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey,
				stateWith(rootKey, senderWithKey), null,
				injected::get, null, null, true);
		enc.writeFrame("real pq frame".getBytes(), 13, false);
		injected.set(mode3FullRatchet.createInitialState());
		enc.writeFrame("sentinel frame".getBytes(), 14, true);

		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey,
				stateWith(rootKey, receiverM3f), null);
		byte[] buf = new byte[FRAME_LENGTH];
		assertTrue(dec.readFrame(buf) > 0);
		try {
			dec.readFrame(buf);
			fail("expected FormatException on post-bootstrap zero sentinel");
		} catch (FormatException expected) {
		}
	}

	@Test
	public void pqConfirmationIsMonotonicPerReceiveDirection() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Mode3FullState receiverM3f = mode3FullRatchet.createInitialState();
		Mode3FullState senderNoKey = mode3FullRatchet.createInitialState();
		Mode3FullState senderWithKey = senderNoKey.withRecvAdvanceHybrid(
				receiverM3f.getOurActiveKeyPair().getEncapsulationKey(),
				receiverM3f.getOurActiveKeyPair().getX25519PublicKey());
		AtomicReference<Mode3FullState> injected = new AtomicReference<>();

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey,
				stateWith(rootKey, senderNoKey), null,
				injected::get, null, null, true);
		enc.writeFrame("bootstrap sentinel".getBytes(), 18, false);
		injected.set(senderWithKey);
		enc.writeFrame("first real pq".getBytes(), 13, false);
		injected.set(mode3FullRatchet.createInitialState());
		enc.writeFrame("late sentinel".getBytes(), 13, true);

		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(out.toByteArray()), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey,
				stateWith(rootKey, receiverM3f), null);
		byte[] buf = new byte[FRAME_LENGTH];
		assertTrue("bootstrap sentinel accepted", dec.readFrame(buf) > 0);
		assertTrue("first real PQ frame accepted", dec.readFrame(buf) > 0);
		try {
			dec.readFrame(buf);
			fail("expected FormatException on sentinel after PQ confirmation");
		} catch (FormatException expected) {
		}
	}

	@Test
	public void rejectedFrameDoesNotPublishMode3FullState() throws Exception {
		SecretKey rootKey = randomKey();
		SecretKey streamHeaderKey = randomKey();
		byte[] tag = randomBytes(TAG_LENGTH);
		Pair p = hybridPair(rootKey);

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZwfMode3FullStreamEncrypter enc = new ZwfMode3FullStreamEncrypter(
				out, cipher(), ratchet, mode3FullRatchet, 1L, tag,
				randomBytes(24), streamHeaderKey, p.sender, null);
		enc.writeFrame("good frame".getBytes(), 10, false);
		enc.writeFrame("bad frame".getBytes(), 9, true);
		byte[] bytes = out.toByteArray();
		bytes[bytes.length - 100] ^= 0x01;

		List<Mode3FullState> published = new ArrayList<>();
		ZwfMode3FullStreamDecrypter dec = new ZwfMode3FullStreamDecrypter(
				new ByteArrayInputStream(bytes), cipher(), ratchet,
				mode3FullRatchet, tag, 0L, streamHeaderKey, p.receiver,
				null, null, published::add, null, true);
		byte[] buf = new byte[FRAME_LENGTH];
		assertTrue(dec.readFrame(buf) > 0);
		assertEquals("the accepted frame publishes exactly once", 1,
				published.size());
		try {
			dec.readFrame(buf);
			fail("expected FormatException on tampered body");
		} catch (FormatException expected) {
		}
		assertEquals("the rejected frame must not publish state", 1,
				published.size());
	}
}
