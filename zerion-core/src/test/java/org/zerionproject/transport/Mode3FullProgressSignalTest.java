package org.zerionproject.transport;

import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.crypto.pcs.KpId;
import org.zerionproject.core.crypto.AuthenticatedCipher;
import org.zerionproject.core.crypto.XSalsa20Poly1305AuthenticatedCipher;
import org.zerionproject.wire.StreamCounterStore;
import org.zerionproject.wire.ZwfStreamCounter;
import org.junit.Before;
import org.junit.Test;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_SEND_ROTATION_INTERVAL;
import static org.zerionproject.transport.KeyProgress.RATCHET_STALE_FRAMES;

public class Mode3FullProgressSignalTest {

	private RootEvolutionTestBed bed;

	@Before
	public void setUp() throws Exception {
		bed = new RootEvolutionTestBed();
	}

	private static final class MemStore implements StreamCounterStore {
		private final Map<Long, Long> m = new HashMap<>();

		@Override
		public synchronized long loadHighWater(int c, int d) {
			Long v = m.get((((long) c) << 1) | (d & 1L));
			return v == null ? 0 : v;
		}

		@Override
		public synchronized void storeHighWater(int c, int d, long hw) {
			m.put((((long) c) << 1) | (d & 1L), hw);
		}
	}

	private static final class Valve extends FilterOutputStream {
		volatile boolean blocked = false;

		Valve(OutputStream out) {
			super(out);
		}

		@Override
		public void write(int b) throws IOException {
			if (!blocked) out.write(b);
		}

		@Override
		public void write(byte[] b, int off, int len) throws IOException {
			if (!blocked) out.write(b, off, len);
		}
	}

	private static final class Observed implements ZwfControlHandler {
		int frames;
		int acknowledged;
		int underOlderKeySinceAcknowledged;
		int adopted;
		long sentAheadAtLastStale;
		int limitFirstSeenAtFrame;

		@Override
		public void start(Sender sender) {
		}

		@Override
		public void onRecord(byte[] payload) {
		}

		@Override
		public void onPeerStreamAuthenticated(long epoch) {
		}

		@Override
		public void onFrameAccepted(boolean underOlderKey,
				boolean ownStepAcknowledged, long framesSentAhead,
				boolean atKeyPairLimit) {
			frames++;
			if (ownStepAcknowledged) {
				acknowledged++;
				underOlderKeySinceAcknowledged = 0;
			}
			if (underOlderKey) {
				underOlderKeySinceAcknowledged++;
				sentAheadAtLastStale = framesSentAhead;
			}
			if (atKeyPairLimit && limitFirstSeenAtFrame == 0) {
				limitFirstSeenAtFrame = frames;
			}
		}

		@Override
		public void onPeerKeyAdopted() {
			adopted++;
		}

		@Override
		public void close() {
		}
	}

	private static final class Link {
		final ZwfDuplexConnection alice;
		final ZwfDuplexConnection bob;
		final Valve aliceWire;
		final Observed aliceSees = new Observed();
		final Observed bobSees = new Observed();

		Link(ZwfDuplexConnection alice, ZwfDuplexConnection bob,
				Valve aliceWire) {
			this.alice = alice;
			this.bob = bob;
			this.aliceWire = aliceWire;
			alice.setControlHandler(aliceSees);
			bob.setControlHandler(bobSees);
		}

		void close() {
			alice.destroyKeyMaterial();
			bob.destroyKeyMaterial();
			alice.closeStreams();
			bob.closeStreams();
		}
	}

	private Supplier<AuthenticatedCipher> cipherFactory() {
		return XSalsa20Poly1305AuthenticatedCipher::new;
	}

	private Link connect() throws IOException {
		SecretKey root = bed.randomKey();
		ZwfSession aliceSession = bed.sessionFactory.deriveSession(root, true);
		ZwfSession bobSession = bed.sessionFactory.deriveSession(root, false);
		PipedOutputStream aOut = new PipedOutputStream();
		PipedInputStream bIn = new PipedInputStream(aOut, 1 << 21);
		PipedOutputStream bOut = new PipedOutputStream();
		PipedInputStream aIn = new PipedInputStream(bOut, 1 << 21);
		Valve valve = new Valve(aOut);
		ZwfDuplexConnection alice = new ZwfDuplexConnection(1, aliceSession,
				new ZwfStreamCounter(new MemStore()), bed.crypto, bed.ratchet,
				bed.mode3FullRatchet, cipherFactory(), aIn, valve);
		ZwfDuplexConnection bob = new ZwfDuplexConnection(2, bobSession,
				new ZwfStreamCounter(new MemStore()), bed.crypto, bed.ratchet,
				bed.mode3FullRatchet, cipherFactory(), bIn, bOut);
		return new Link(alice, bob, valve);
	}

	private static byte[] utf8(String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}

	private static void aliceToBob(Link l, String text) throws IOException {
		l.alice.sendMessage(utf8(text));
		assertArrayEquals(utf8(text), l.bob.receiveMessage());
	}

	private static void bobToAlice(Link l, String text) throws IOException {
		l.bob.sendMessage(utf8(text));
		assertArrayEquals(utf8(text), l.alice.receiveMessage());
	}

	private static KpId activeId(ZwfDuplexConnection c) {
		return KpId.of(c.currentMode3FullState().getOurActiveKeyPair()
				.getEncapsulationKey());
	}

	@Test(timeout = 60_000)
	public void stepsAreAnsweredWhileBothDirectionsGetThrough()
			throws Exception {
		Link l = connect();
		try {
			for (int i = 0; i < MODE3_FULL_SEND_ROTATION_INTERVAL * 3; i++) {
				aliceToBob(l, "a" + i);
				bobToAlice(l, "b" + i);
			}
			assertTrue("the peer never moved to a newer key pair",
					l.aliceSees.acknowledged >= 3);
			assertTrue(l.bobSees.acknowledged >= 3);
			assertTrue(l.aliceSees.underOlderKeySinceAcknowledged
					< RATCHET_STALE_FRAMES);
			assertTrue("this side never encapsulated to a new key",
					l.aliceSees.adopted >= 3);
			assertEquals(MODE3_FULL_SEND_ROTATION_INTERVAL * 3,
					l.aliceSees.frames);
			assertEquals(0, l.aliceSees.limitFirstSeenAtFrame);
			assertEquals(0, l.bobSees.limitFirstSeenAtFrame);
		} finally {
			l.close();
		}
	}

	@Test(timeout = 60_000)
	public void aSideWhoseFramesAreHeldBackSeesItsStepGoUnanswered()
			throws Exception {
		Link l = connect();
		try {
			for (int i = 0; i < 3; i++) {
				aliceToBob(l, "a" + i);
				bobToAlice(l, "b" + i);
			}
			assertEquals(1, l.aliceSees.acknowledged);
			KpId answered = activeId(l.alice);
			l.aliceWire.blocked = true;
			for (int i = 0; i <= MODE3_FULL_SEND_ROTATION_INTERVAL; i++) {
				l.alice.sendMessage(utf8("held " + i));
			}
			assertFalse("alice did not rotate", answered.equals(
					activeId(l.alice)));
			for (int i = 0; i < RATCHET_STALE_FRAMES; i++) {
				bobToAlice(l, "still arriving " + i);
			}
			assertEquals("a held back side saw its step answered", 1,
					l.aliceSees.acknowledged);
			assertEquals(RATCHET_STALE_FRAMES,
					l.aliceSees.underOlderKeySinceAcknowledged);
			assertTrue("the frames held back were not counted as sent ahead",
					l.aliceSees.sentAheadAtLastStale >= 1);
			assertEquals(0, l.aliceSees.limitFirstSeenAtFrame);
		} finally {
			l.close();
		}
	}

	@Test(timeout = 60_000)
	public void theOldKeyPairLimitIsSeenOnTheLastFrameItAccepts()
			throws Exception {
		Link l = connect();
		try {
			for (int i = 0; i < 3; i++) {
				aliceToBob(l, "a" + i);
				bobToAlice(l, "b" + i);
			}
			l.aliceWire.blocked = true;
			for (int i = 0; i <= MODE3_FULL_SEND_ROTATION_INTERVAL; i++) {
				l.alice.sendMessage(utf8("held " + i));
			}
			boolean refused = false;
			for (int i = 0; i < MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR * 2
					&& !refused; i++) {
				l.bob.sendMessage(utf8("b " + i));
				try {
					l.alice.receiveMessage();
				} catch (IOException e) {
					refused = true;
				}
			}
			assertTrue("the old key pair limit never closed the stream",
					refused);
			assertTrue(l.aliceSees.limitFirstSeenAtFrame > 0);
			assertEquals("the limit was reported before the last frame",
					l.aliceSees.frames, l.aliceSees.limitFirstSeenAtFrame);
		} finally {
			l.close();
		}
	}

	@Test(timeout = 60_000)
	public void aSideWhoseFramesNeverArriveSeesNoStepAnsweredAtAll()
			throws Exception {
		Link l = connect();
		try {
			l.aliceWire.blocked = true;
			l.alice.sendMessage(utf8("never seen"));
			for (int i = 0; i < 20; i++) bobToAlice(l, "b" + i);
			assertEquals(0, l.aliceSees.acknowledged);
			assertEquals(20, l.aliceSees.underOlderKeySinceAcknowledged);
			assertEquals(0, l.bobSees.frames);
		} finally {
			l.close();
		}
	}
}
