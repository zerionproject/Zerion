package org.zerionproject.crypto;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.crypto.pcs.KpId;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet.PqRecvResult;
import org.zerionproject.core.api.crypto.pcs.Mode3FullState;
import org.zerionproject.core.api.crypto.pcs.PcsException;
import org.zerionproject.core.api.crypto.pcs.PcsRatchet;
import org.zerionproject.core.api.crypto.pcs.PcsSessionState;
import org.zerionproject.core.crypto.AuthenticatedCipher;
import org.zerionproject.core.crypto.pcs.PcsHeaderCodec;
import org.zerionproject.core.crypto.pcs.PcsHeaderCodec.Mode3FullHeader;
import org.zerionproject.core.util.ByteUtils;
import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.wire.ZwfNonce;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongPredicate;

import javax.annotation.Nullable;
import javax.annotation.concurrent.NotThreadSafe;

import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR;
import static org.zerionproject.wire.ZwfConstants.FRAME_HEADER_LENGTH;
import static org.zerionproject.wire.ZwfConstants.FRAME_HEADER_PLAINTEXT_LENGTH;
import static org.zerionproject.wire.ZwfConstants.FRAME_LENGTH;
import static org.zerionproject.wire.ZwfConstants.MAC_LENGTH;
import static org.zerionproject.wire.ZwfConstants.NONCE_LENGTH;
import static org.zerionproject.wire.ZwfConstants.SEGMENT_BODY;
import static org.zerionproject.wire.ZwfConstants.SEGMENT_FRAME_HEADER;
import static org.zerionproject.wire.ZwfConstants.SEGMENT_MODE3FULL_HEADER;
import static org.zerionproject.wire.ZwfConstants.STREAM_HEADER_LENGTH;
import static org.zerionproject.wire.ZwfConstants.STREAM_HEADER_PLAINTEXT_LENGTH;
import static org.zerionproject.wire.ZwfConstants.TAG_LENGTH;
import static org.zerionproject.wire.ZwfConstants.WIRE_VERSION;

@NotThreadSafe
@NotNullByDefault
public class ZwfMode3FullStreamDecrypter {

	private final InputStream in;
	private final AuthenticatedCipher cipher;
	private final PcsRatchet ratchet;
	private final Mode3FullRatchet mode3FullRatchet;
	private final byte[] expectedTag;
	private final long expectedStreamId;
	private final SecretKey streamHeaderKey;
	@Nullable
	private final Consumer<PcsSessionState> stateCallback;
	@Nullable
	private final java.util.function.Supplier<Mode3FullState> m3fRefresher;
	@Nullable
	private final Consumer<Mode3FullState> m3fCallback;
	@Nullable
	private final java.util.concurrent.locks.Lock directionLock;
	private final PcsHeaderCodec headerCodec;
	private final byte[] frameNonce;
	private final byte[] frame;
	private final boolean originatorIsAlice;

	private PcsSessionState recvState;
	@Nullable
	private SecretKey streamChainKey;
	private long streamId;
	private int streamMessageNumber;
	private long frameNumber;
	private boolean finalFrame;
	private boolean streamStartRead;
	private boolean pqConfirmedRecv;
	private boolean lastFramePq;
	@Nullable
	private LongPredicate streamIdAcceptor;
	@Nullable
	private AtomicLong receivedSinceRotation;
	@Nullable
	private KpId lastRecvKpId;
	private int lastRecvKpIdFrames;
	private int maxRecvFramesPerKeyPair =
			MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR;
	private boolean x25519Required;
	private boolean x25519Seen;
	private boolean x25519StepReported;
	@Nullable
	private Runnable x25519StepListener;

	public ZwfMode3FullStreamDecrypter(InputStream in, AuthenticatedCipher cipher,
			PcsRatchet ratchet, Mode3FullRatchet mode3FullRatchet,
			byte[] expectedTag, long expectedStreamId,
			SecretKey streamHeaderKey, PcsSessionState initialState,
			@Nullable Consumer<PcsSessionState> stateCallback) {
		this(in, cipher, ratchet, mode3FullRatchet, expectedTag,
				expectedStreamId, streamHeaderKey, initialState, stateCallback,
				null, null, null, true);
	}

	public ZwfMode3FullStreamDecrypter(InputStream in,
			AuthenticatedCipher cipher, PcsRatchet ratchet,
			Mode3FullRatchet mode3FullRatchet,
			byte[] expectedTag, long expectedStreamId, SecretKey streamHeaderKey,
			PcsSessionState initialState,
			@Nullable Consumer<PcsSessionState> stateCallback,
			@Nullable java.util.function.Supplier<Mode3FullState> m3fRefresher,
			@Nullable Consumer<Mode3FullState> m3fCallback,
			@Nullable java.util.concurrent.locks.Lock directionLock,
			boolean originatorIsAlice) {
		if (expectedTag.length != TAG_LENGTH)
			throw new IllegalArgumentException("bad tag length");
		if (!initialState.isMode3Full())
			throw new IllegalArgumentException("state is not Mode 3-Full");
		this.in = in;
		this.cipher = cipher;
		this.ratchet = ratchet;
		this.mode3FullRatchet = mode3FullRatchet;
		this.expectedTag = expectedTag;
		this.expectedStreamId = expectedStreamId;
		this.streamHeaderKey = streamHeaderKey;
		this.recvState = initialState;
		this.stateCallback = stateCallback;
		this.m3fRefresher = m3fRefresher;
		this.m3fCallback = m3fCallback;
		this.directionLock = directionLock;
		this.originatorIsAlice = originatorIsAlice;
		this.headerCodec = new PcsHeaderCodec();
		this.frameNonce = new byte[NONCE_LENGTH];
		this.frame = new byte[FRAME_LENGTH];
		this.streamChainKey = null;
		this.streamMessageNumber = 0;
		this.frameNumber = 0;
		this.finalFrame = false;
		this.streamStartRead = false;
		this.pqConfirmedRecv = false;
	}

	public void setStreamIdAcceptor(@Nullable LongPredicate acceptor) {
		streamIdAcceptor = acceptor;
	}

	public void setReceivedSinceRotation(@Nullable AtomicLong counter) {
		receivedSinceRotation = counter;
	}

	public void setMaxRecvFramesPerKeyPair(int max) {
		if (max < MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR)
			throw new IllegalArgumentException();
		maxRecvFramesPerKeyPair = max;
	}

	public void setX25519Policy(boolean required,
			@Nullable Runnable onFirstX25519Step) {
		x25519Required = required;
		x25519StepListener = onFirstX25519Step;
	}

	public boolean lastFrameCarriedPqSecret() {
		return lastFramePq;
	}

	public void destroy() {
		SecretKey ck = streamChainKey;
		if (ck != null) ck.clear();
		streamChainKey = null;
		finalFrame = true;
	}

	public int readFrame(byte[] payloadOut) throws IOException {
		if (finalFrame) return -1;
		if (frameNumber < 0) throw new IOException("frame counter exhausted");
		if (!streamStartRead) readStreamStart();

		readFully(frame, 0, FRAME_LENGTH);

		int pcsHeaderSize = headerCodec.getMode3FullHeaderSize();
		SecretKey classicalMK = null;
		SecretKey bodyMK = null;
		SecretKey nextStreamChainKey = null;
		byte[] m3fHeaderPlain = null;
		byte[] bodyPlain = null;
		SecretKey currentChainKey = streamChainKey;
		if (currentChainKey == null) throw new FormatException();
		try {
			PcsRatchet.KdfCkResult streamKdf = ratchet.kdfCk(currentChainKey);
			classicalMK = streamKdf.getMessageKey();
			nextStreamChainKey = streamKdf.getNewChainKey();

			byte[] frameHeaderPlain = new byte[FRAME_HEADER_PLAINTEXT_LENGTH];
			decryptSegment(SEGMENT_FRAME_HEADER, classicalMK, 0,
					FRAME_HEADER_LENGTH, frameHeaderPlain, 0);
			finalFrame = (frameHeaderPlain[0] & 0x80) != 0;
			int totalPayloadLength =
					ByteUtils.readUint16(frameHeaderPlain, 0) & 0x7FFF;
			int paddingLength = ByteUtils.readUint16(frameHeaderPlain,
					ByteUtils.INT_16_BYTES);
			if (totalPayloadLength < pcsHeaderSize) throw new FormatException();
			int actualPayloadLength = totalPayloadLength - pcsHeaderSize;

			int bodyOffset = FRAME_HEADER_LENGTH + pcsHeaderSize + MAC_LENGTH;
			int expectedEnd = bodyOffset + actualPayloadLength + paddingLength
					+ MAC_LENGTH;
			if (expectedEnd != FRAME_LENGTH) throw new FormatException();

			m3fHeaderPlain = new byte[pcsHeaderSize];
			decryptSegment(SEGMENT_MODE3FULL_HEADER, classicalMK,
					FRAME_HEADER_LENGTH, pcsHeaderSize + MAC_LENGTH,
					m3fHeaderPlain, 0);
			Mode3FullHeader m3fHeader;
			try {
				m3fHeader = headerCodec.decodeMode3Full(m3fHeaderPlain);
			} catch (PcsException e) {
				throw new FormatException();
			}
			if (m3fHeader.getMessageNumber() != streamMessageNumber)
				throw new FormatException();
			boolean x25519 = m3fHeader.hasX25519Ratchet();
			if (!x25519 && (x25519Required || x25519Seen))
				throw new FormatException();

			KpId kpId = parseKpId(m3fHeader.getKpId());
			int kpIdFrames = Objects.equals(kpId, lastRecvKpId)
					? lastRecvKpIdFrames + 1 : 1;
			if (kpId != null && kpIdFrames > maxRecvFramesPerKeyPair)
				throw new FormatException();
			bodyMK = classicalMK;
			Mode3FullState pendingM3f = null;
			boolean pqSecretMixed = false;
			boolean x25519Mixed = false;
			if (directionLock != null) directionLock.lock();
			try {
				Mode3FullState m3fState = recvState.getMode3FullState();
				if (m3fState != null && m3fRefresher != null) {
					Mode3FullState fresh = m3fRefresher.get();
					if (fresh != null) {
						long mergedCounter = Math.max(fresh.getMessageCounter(),
								m3fState.getMessageCounter());
						m3fState = new Mode3FullState(
								m3fState.getTheirActivePqPk(),
								m3fState.getTheirActiveX25519Pk(),
								fresh.getOurActiveKeyPair(),
								fresh.getRecentKeyPairs(), mergedCounter, null)
								.withPeerUsedKpId(m3fState.getPeerUsedKpId());
					}
				}
				if (m3fState != null) {
					byte[] ss;
					try {
						PqRecvResult pq = mode3FullRatchet.pqDecapsulateRecv(
								m3fState, kpId, m3fHeader.getKemCiphertext(),
								m3fHeader.getPkAdvertise(),
								x25519 ? m3fHeader.getDhPublicKey() : null);
						ss = pq.getSharedSecret();
						x25519Mixed = pq.isX25519Hybrid();
						pendingM3f = pq.getNewState();
					} catch (PcsException | RuntimeException e) {
						throw new FormatException();
					}
					if (ss == null && pqConfirmedRecv)
						throw new FormatException();
					if (ss != null && x25519Mixed) {
						pqSecretMixed = true;
						bodyMK = mode3FullRatchet.deriveX25519MlKemMessageKey(
								classicalMK, ss);
						SecretKey mixed = mode3FullRatchet
								.mixX25519MlKemSecretIntoChainKey(
										nextStreamChainKey, ss);
						nextStreamChainKey.clear();
						nextStreamChainKey = mixed;
						Arrays.fill(ss, (byte) 0);
					} else if (ss != null) {
						pqSecretMixed = true;
						bodyMK = mode3FullRatchet.deriveHybridMessageKey(
								classicalMK, ss);
						SecretKey mixed =
								mode3FullRatchet.mixPqSecretIntoChainKey(
										nextStreamChainKey, ss);
						nextStreamChainKey.clear();
						nextStreamChainKey = mixed;
						Arrays.fill(ss, (byte) 0);
					}
				}
			} finally {
				if (directionLock != null) directionLock.unlock();
			}

			bodyPlain = new byte[actualPayloadLength + paddingLength];
			decryptSegment(SEGMENT_BODY, bodyMK, bodyOffset,
					actualPayloadLength + paddingLength + MAC_LENGTH, bodyPlain,
					0);
			for (int i = 0; i < paddingLength; i++) {
				if (bodyPlain[actualPayloadLength + i] != 0)
					throw new FormatException();
			}

			if (pendingM3f != null) {
				if (directionLock != null) directionLock.lock();
				try {
					Mode3FullState published = mergeOnCommit(pendingM3f);
					recvState = recvState.withMode3FullState(published);
					if (m3fCallback != null) m3fCallback.accept(published);
				} finally {
					if (directionLock != null) directionLock.unlock();
				}
				if (pqSecretMixed) pqConfirmedRecv = true;
				if (x25519) x25519Seen = true;
				if (x25519Mixed && !x25519StepReported) {
					x25519StepReported = true;
					Runnable l = x25519StepListener;
					if (l != null) {
						try {
							l.run();
						} catch (RuntimeException e) {
							throw new FormatException();
						}
					}
				}
			}

			if (actualPayloadLength > payloadOut.length)
				throw new FormatException();
			System.arraycopy(bodyPlain, 0, payloadOut, 0, actualPayloadLength);

			currentChainKey.clear();
			streamChainKey = nextStreamChainKey;
			nextStreamChainKey = null;
			lastFramePq = pqSecretMixed;
			lastRecvKpId = kpId;
			lastRecvKpIdFrames = kpIdFrames;
			AtomicLong received = receivedSinceRotation;
			if (received != null) received.incrementAndGet();
			streamMessageNumber++;
			frameNumber++;
			if (stateCallback != null) stateCallback.accept(recvState);
			return actualPayloadLength;
		} finally {
			if (nextStreamChainKey != null) nextStreamChainKey.clear();
			if (bodyPlain != null) Arrays.fill(bodyPlain, (byte) 0);
			if (m3fHeaderPlain != null) Arrays.fill(m3fHeaderPlain, (byte) 0);
			if (classicalMK != null) classicalMK.clear();
			if (bodyMK != null && bodyMK != classicalMK) bodyMK.clear();
			Arrays.fill(frame, (byte) 0);
			Arrays.fill(frameNonce, (byte) 0);
		}
	}

	private Mode3FullState mergeOnCommit(Mode3FullState pending) {
		if (m3fRefresher == null) {
			return pending.withPeerUsedKpId(pending.getPeerUsedKpId());
		}
		Mode3FullState fresh = m3fRefresher.get();
		if (fresh == null) {
			return pending.withPeerUsedKpId(pending.getPeerUsedKpId());
		}
		long counter = Math.max(fresh.getMessageCounter(),
				pending.getMessageCounter() - 1) + 1;
		return new Mode3FullState(pending.getTheirActivePqPk(),
				pending.getTheirActiveX25519Pk(), fresh.getOurActiveKeyPair(),
				fresh.getRecentKeyPairs(), counter, null)
				.withPeerUsedKpId(pending.getPeerUsedKpId());
	}

	@Nullable
	private static KpId parseKpId(byte[] kpIdBytes) {
		for (byte b : kpIdBytes) {
			if (b != 0) return new KpId(kpIdBytes);
		}
		return null;
	}

	private void decryptSegment(int segment, SecretKey key, int inOff, int len,
			byte[] output, int outOff) throws IOException {
		ZwfNonce.encode(frameNonce, streamId, frameNumber, segment,
				originatorIsAlice);
		try {
			cipher.init(false, key, frameNonce);
			int decrypted = cipher.process(frame, inOff, len, output, outOff);
			if (decrypted != len - MAC_LENGTH)
				throw new FormatException();
		} catch (GeneralSecurityException e) {
			throw new FormatException();
		}
	}

	private void readStreamStart() throws IOException {
		byte[] tag = new byte[TAG_LENGTH];
		readFully(tag, 0, TAG_LENGTH);
		if (!constantTimeEquals(tag, expectedTag))
			throw new FormatException();

		byte[] header = new byte[STREAM_HEADER_LENGTH];
		readFully(header, 0, STREAM_HEADER_LENGTH);
		byte[] nonce = new byte[NONCE_LENGTH];
		System.arraycopy(header, 0, nonce, 0, NONCE_LENGTH);
		byte[] plaintext = new byte[STREAM_HEADER_PLAINTEXT_LENGTH];
		try {
			cipher.init(false, streamHeaderKey, nonce);
			int decrypted = cipher.process(header, NONCE_LENGTH,
					STREAM_HEADER_PLAINTEXT_LENGTH + MAC_LENGTH, plaintext, 0);
			if (decrypted != STREAM_HEADER_PLAINTEXT_LENGTH)
				throw new FormatException();
		} catch (GeneralSecurityException e) {
			throw new FormatException();
		}
		int version = ByteUtils.readUint16(plaintext, 0);
		if (version != WIRE_VERSION) throw new FormatException();
		streamId = ByteUtils.readUint64(plaintext, ByteUtils.INT_16_BYTES);
		if (streamId < 1) throw new FormatException();
		if (expectedStreamId > 0 && streamId != expectedStreamId)
			throw new FormatException();
		LongPredicate acceptor = streamIdAcceptor;
		if (acceptor != null && !acceptor.test(streamId))
			throw new FormatException();

		SecretKey rootKey = recvState.getRootKey();
		if (rootKey == null) rootKey = recvState.getChainKey();
		streamChainKey = ratchet.deriveStreamInitialChainKey(rootKey, streamId,
				nonce);
		streamStartRead = true;
	}

	private void readFully(byte[] buf, int off, int len) throws IOException {
		int read = 0;
		while (read < len) {
			int r = in.read(buf, off + read, len - read);
			if (r == -1) throw new EOFException();
			read += r;
		}
	}

	private static boolean constantTimeEquals(byte[] a, byte[] b) {
		if (a.length != b.length) return false;
		int result = 0;
		for (int i = 0; i < a.length; i++) result |= a[i] ^ b[i];
		return result == 0;
	}

	public long getStreamId() {
		return streamId;
	}

	PcsSessionState getState() {
		return recvState;
	}
}
