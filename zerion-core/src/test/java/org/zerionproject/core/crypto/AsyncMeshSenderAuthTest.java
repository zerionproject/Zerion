package org.zerionproject.core.crypto;

import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.crypto.async.AsyncEnvelope;
import org.zerionproject.core.crypto.async.AsyncMeshDelivery;
import org.zerionproject.core.crypto.async.AsyncPrekeyBundle;
import org.zerionproject.core.crypto.async.AsyncPrekeyStore;
import org.zerionproject.core.crypto.async.AsyncSealedSender;
import org.zerionproject.core.system.SystemClock;
import org.zerionproject.transport.mesh.MeshForwarder;
import org.zerionproject.transport.mesh.MeshLink;
import org.junit.Before;
import org.junit.Test;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.annotation.Nullable;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AsyncMeshSenderAuthTest {

	private final SecureRandom random = new SecureRandom();
	private CryptoComponent crypto;
	private AsyncSealedSender sealer;
	private static final String PREKEY_SETTINGS =
			"org.zerionproject.async/prekeys";

	private KeyPair senderSig;
	private AsyncMeshDelivery.Identity sender;
	private byte[] linkKey;
	private InMemorySettingsManager senderSettings;
	private CountingStore senderStore;

	@Before
	public void setUp() {
		crypto = new CryptoComponentImpl(() -> null,
				new ScryptKdf(new SystemClock()));
		sealer = new AsyncSealedSender(crypto);
		senderSig = crypto.generateHybridSignatureKeyPair();
		sender = new AsyncMeshDelivery.Identity(
				senderSig.getPublic().getEncoded(),
				crypto.generateHybridAgreementKeyPair().getPublic()
						.getEncoded());
		linkKey = bytes(AsyncSealedSender.LINK_KEY_BYTES);
		senderSettings = new InMemorySettingsManager();
		senderStore = new CountingStore(crypto, senderSettings,
				new SystemClock());
	}

	@Test
	public void keyedEnvelopeOpensAtAContactHoldingTheLinkKey()
			throws Exception {
		Recipient r = new Recipient(keysFor(sender.sigPub, linkKey));
		byte[] payload = "keyed over the mesh".getBytes();

		byte[] envelope = sealTo(r, payload, keysFor(r.sigPub, linkKey));
		r.delivery.onFrame(envelope);

		assertEquals(1, r.opened.size());
		assertArrayEquals(payload, r.opened.get(0));
	}

	@Test
	public void keyedEnvelopeIsRefusedWithoutTheLinkKey() throws Exception {
		Recipient none = new Recipient(null);
		Recipient other = new Recipient(keysFor(sender.sigPub,
				bytes(AsyncSealedSender.LINK_KEY_BYTES)));
		Recipient stranger = new Recipient(peer -> null);

		none.delivery.onFrame(sealTo(none, "a".getBytes(),
				keysFor(none.sigPub, linkKey)));
		other.delivery.onFrame(sealTo(other, "b".getBytes(),
				keysFor(other.sigPub, linkKey)));
		stranger.delivery.onFrame(sealTo(stranger, "c".getBytes(),
				keysFor(stranger.sigPub, linkKey)));

		assertTrue(none.opened.isEmpty());
		assertTrue(other.opened.isEmpty());
		assertTrue(stranger.opened.isEmpty());
	}

	@Test
	public void signedEnvelopeWithAValidSignatureNeverReachesTheListener()
			throws Exception {
		for (boolean oneTime : new boolean[] {true, false}) {
			Recipient holding = new Recipient(keysFor(sender.sigPub, linkKey));
			Recipient none = new Recipient(null);
			Recipient stranger = new Recipient(peer -> null);
			for (Recipient r : new Recipient[] {holding, none, stranger}) {
				Settings before = r.settings.getSettings(PREKEY_SETTINGS);
				AsyncSealedSender.SealRequest request = requestTo(r,
						"signed as before".getBytes(), oneTime);
				byte[] envelope = EarlierMeshForms.signedEnvelope(crypto,
						request, senderSig.getPrivate());
				assertTrue(signatureHolds(r, envelope));

				r.delivery.onFrame(envelope);
				r.delivery.onFrame(envelope, "peer");

				assertTrue(r.opened.isEmpty());
				assertEquals(0, r.knowsSenderCalls[0]);
				assertFalse(r.store.isSeen(request.dedupId));
				assertEquals(before, r.settings.getSettings(PREKEY_SETTINGS));
			}

			byte[] payload = "keyed afterwards".getBytes();
			holding.delivery.onFrame(sealTo(holding, payload,
					keysFor(holding.sigPub, linkKey)));
			assertEquals(1, holding.opened.size());
			assertArrayEquals(payload, holding.opened.get(0));
		}
	}

	@Test
	public void keyedEnvelopeWithNonZeroPaddingNeverReachesTheListener()
			throws Exception {
		Recipient r = new Recipient(keysFor(sender.sigPub, linkKey));
		int paddingBytes = org.zerionproject.core.api.crypto
				.PostQuantumConstants.HYBRID_SIGNATURE_BYTES
				- AsyncSealedSender.TAG_BYTES;
		byte[] padding = new byte[paddingBytes];
		padding[paddingBytes - 1] = 0x01;
		r.delivery.onFrame(EarlierMeshForms.keyedEnvelopeWithPadding(crypto,
				requestTo(r, "padded".getBytes(), false), linkKey, padding));
		assertTrue(r.opened.isEmpty());

		byte[] payload = "clean".getBytes();
		r.delivery.onFrame(EarlierMeshForms.keyedEnvelopeWithPadding(crypto,
				requestTo(r, payload, false), linkKey,
				new byte[paddingBytes]));
		assertEquals(1, r.opened.size());
		assertArrayEquals(payload, r.opened.get(0));
	}

	@Test
	public void keyedSignedAndCoverEnvelopesHaveTheSameLength()
			throws Exception {
		Recipient r = new Recipient(keysFor(sender.sigPub, linkKey));
		byte[] payload = bytes(777);

		byte[] signed = EarlierMeshForms.signedEnvelope(crypto,
				requestTo(r, payload, true), senderSig.getPrivate());
		byte[] keyed = sealTo(r, payload, keysFor(r.sigPub, linkKey));
		byte[] cover = cover(payload);

		assertEquals(signed.length, keyed.length);
		assertEquals(signed.length, cover.length);
	}

	@Test
	public void sendWithoutALinkKeyThrowsBeforeAOneTimePrekeyIsClaimed()
			throws Exception {
		Recipient r = new Recipient(null);
		List<AsyncMeshDelivery.SenderLinkKeys> without = new ArrayList<>();
		without.add(null);
		without.add(peer -> null);
		without.add(keysFor(bytes(r.sigPub.length), linkKey));
		for (AsyncMeshDelivery.SenderLinkKeys keys : without) {
			for (boolean preferOneTime : new boolean[] {true, false}) {
				Settings before = senderSettings.getSettings(PREKEY_SETTINGS);
				AsyncMeshDelivery sDelivery = new AsyncMeshDelivery(crypto,
						sealer, senderStore, (a, b, c, d) -> true, sender,
						new SystemClock(), keys);
				List<byte[]> captured = new ArrayList<>();
				MeshForwarder sForwarder = capturing(sDelivery, captured);
				try {
					sDelivery.send(sForwarder, r.bundle, 9,
							"unsent".getBytes(), 3600L,
							System.currentTimeMillis(), preferOneTime);
					fail("an envelope was sealed");
				} catch (GeneralSecurityException expected) {
				}
				assertTrue(captured.isEmpty());
				assertEquals(0, senderStore.claims);
				assertEquals(before,
						senderSettings.getSettings(PREKEY_SETTINGS));
			}
		}

		byte[] envelope = sealTo(r, "sent".getBytes(),
				keysFor(r.sigPub, linkKey));
		assertEquals(1, senderStore.claims);
		assertEquals(AsyncEnvelope.PREKEY_KIND_ONE_TIME,
				AsyncEnvelope.decode(envelope).getPrekeyKind());
	}

	@Test
	public void noEnvelopeLeavesWhenTheLinkKeyLookupRefuses()
			throws Exception {
		Recipient r = new Recipient(null);
		AsyncMeshDelivery.SenderLinkKeys refusing =
				new AsyncMeshDelivery.SenderLinkKeys() {
					@Override
					@Nullable
					public byte[] linkKeyFor(byte[] peerIdentitySigPub) {
						return null;
					}

					@Override
					@Nullable
					public byte[] sendingLinkKeyFor(byte[] peerIdentitySigPub)
							throws GeneralSecurityException {
						throw new GeneralSecurityException();
					}
				};
		AsyncMeshDelivery sDelivery = new AsyncMeshDelivery(crypto, sealer,
				senderStore, (a, b, c, d) -> true, sender, new SystemClock(),
				refusing);
		List<byte[]> captured = new ArrayList<>();
		MeshForwarder sForwarder = capturing(sDelivery, captured);

		try {
			sDelivery.send(sForwarder, r.bundle, 9, "refused".getBytes(),
					3600L, System.currentTimeMillis(), true);
			fail("an envelope was sealed");
		} catch (GeneralSecurityException expected) {
		}

		assertTrue(captured.isEmpty());
	}

	private AsyncMeshDelivery.SenderLinkKeys keysFor(byte[] peer,
			byte[] key) {
		return new AsyncMeshDelivery.SenderLinkKeys() {
			@Override
			@Nullable
			public byte[] linkKeyFor(byte[] peerIdentitySigPub) {
				return Arrays.equals(peer, peerIdentitySigPub) ? key : null;
			}

			@Override
			@Nullable
			public byte[] sendingLinkKeyFor(byte[] peerIdentitySigPub) {
				return linkKeyFor(peerIdentitySigPub);
			}
		};
	}

	private byte[] sealTo(Recipient r, byte[] payload,
			@Nullable AsyncMeshDelivery.SenderLinkKeys keys)
			throws Exception {
		AsyncPrekeyStore sStore = senderStore;
		AsyncMeshDelivery sDelivery = new AsyncMeshDelivery(crypto, sealer,
				sStore, (a, b, c, d) -> true, sender, new SystemClock(),
				keys);
		List<byte[]> captured = new ArrayList<>();
		MeshForwarder sForwarder = capturing(sDelivery, captured);
		sDelivery.send(sForwarder, r.bundle, 9, payload, 3600L,
				System.currentTimeMillis(), true);
		assertEquals(1, captured.size());
		return captured.get(0);
	}

	private AsyncSealedSender.SealRequest requestTo(Recipient r,
			byte[] payload, boolean oneTime) throws Exception {
		AsyncSealedSender.SealRequest request =
				new AsyncSealedSender.SealRequest();
		if (oneTime) {
			AsyncPrekeyBundle.OneTimePrekey otk =
					r.bundle.getOneTimePrekeys().get(0);
			request.prekeyKind = AsyncEnvelope.PREKEY_KIND_ONE_TIME;
			request.prekeyId = otk.id;
			request.recipientAgreementPub = crypto
					.getHybridAgreementKeyParser().parsePublicKey(otk.pub);
		} else {
			request.prekeyKind = AsyncEnvelope.PREKEY_KIND_SIGNED;
			request.prekeyId = new byte[AsyncEnvelope.PREKEY_ID_BYTES];
			request.recipientAgreementPub = crypto
					.getHybridAgreementKeyParser()
					.parsePublicKey(r.bundle.getSignedPrekeyPub());
		}
		request.signedPrekeyId = r.bundle.getSignedPrekeyId();
		request.recipientIdentitySigPub = r.bundle.getIdentitySigPub();
		request.recipientIdentityAgreePub = r.bundle.getIdentityAgreePub();
		request.senderIdentitySigPub = sender.sigPub;
		request.messageType = 9;
		request.payload = payload;
		request.ttl = 3600L;
		request.dedupId = bytes(AsyncEnvelope.DEDUP_ID_BYTES);
		request.sendTimestamp = System.currentTimeMillis();
		return request;
	}

	private boolean signatureHolds(Recipient r, byte[] envelope)
			throws Exception {
		AsyncEnvelope env = AsyncEnvelope.decode(envelope);
		List<AsyncPrekeyStore.PrekeyCandidate> candidates =
				r.store.resolveCandidates(env.getPrekeyKind(),
						env.getPrekeyId(), env.getSignedPrekeyId(),
						env.getTtl());
		for (AsyncPrekeyStore.PrekeyCandidate c : candidates) {
			AsyncSealedSender.OpenRequest o =
					new AsyncSealedSender.OpenRequest();
			o.recipientAgreementKeyPair = c.keyPair;
			o.recipientIdentitySigPub = r.bundle.getIdentitySigPub();
			o.recipientIdentityAgreePub = r.bundle.getIdentityAgreePub();
			try {
				if (EarlierMeshForms.signedEnvelopeSignatureHolds(crypto,
						envelope, o)) {
					return true;
				}
			} catch (GeneralSecurityException e) {
				continue;
			}
		}
		return false;
	}

	private byte[] cover(byte[] payload) throws Exception {
		AsyncPrekeyStore sStore = senderStore;
		AsyncMeshDelivery sDelivery = new AsyncMeshDelivery(crypto, sealer,
				sStore, (a, b, c, d) -> true, sender, new SystemClock());
		List<byte[]> captured = new ArrayList<>();
		MeshForwarder sForwarder = capturing(sDelivery, captured);
		sDelivery.sendCover(sForwarder, payload, 3600L,
				System.currentTimeMillis(), true);
		assertEquals(1, captured.size());
		return captured.get(0);
	}

	private MeshForwarder capturing(AsyncMeshDelivery delivery,
			List<byte[]> captured) {
		MeshForwarder sForwarder = new MeshForwarder(delivery, random);
		MeshForwarder relay = new MeshForwarder(captured::add, random);
		sForwarder.addLink(link("s-r", relay, "r-s"));
		relay.addLink(link("r-s", sForwarder, "s-r"));
		return sForwarder;
	}

	private MeshLink link(String id, MeshForwarder target, String inbound) {
		return new MeshLink() {
			@Override
			public String getId() {
				return id;
			}

			@Override
			public void broadcast(byte[] frame) {
				target.onReceive(frame, inbound);
			}
		};
	}

	private AsyncMeshDelivery.Identity newIdentity() {
		KeyPair sig = crypto.generateHybridSignatureKeyPair();
		KeyPair agree = crypto.generateHybridAgreementKeyPair();
		return new AsyncMeshDelivery.Identity(sig.getPublic().getEncoded(),
				agree.getPublic().getEncoded());
	}

	private byte[] bytes(int n) {
		byte[] b = new byte[n];
		random.nextBytes(b);
		return b;
	}

	private static final class CountingStore extends AsyncPrekeyStore {
		int claims;

		CountingStore(CryptoComponent crypto,
				InMemorySettingsManager settings, Clock clock) {
			super(crypto, settings, clock);
		}

		@Override
		public int claimUnusedOneTimePrekey(byte[] recipientSigPub,
				List<byte[]> ids) throws DbException {
			claims++;
			return super.claimUnusedOneTimePrekey(recipientSigPub, ids);
		}
	}

	private final class Recipient {
		final byte[] sigPub;
		final InMemorySettingsManager settings =
				new InMemorySettingsManager();
		final AsyncPrekeyStore store;
		final AsyncPrekeyBundle bundle;
		final AsyncMeshDelivery delivery;
		final List<byte[]> opened = new ArrayList<>();
		final int[] knowsSenderCalls = new int[1];

		Recipient(@Nullable AsyncMeshDelivery.SenderLinkKeys keys)
				throws Exception {
			store = new AsyncPrekeyStore(crypto, settings, new SystemClock());
			AsyncMeshDelivery.Identity id = newIdentity();
			sigPub = id.sigPub;
			List<AsyncPrekeyBundle.OneTimePrekey> otks =
					store.generateOneTimePrekeys(5);
			AsyncPrekeyStore.SignedPrekey spk = store.getSignedPrekey();
			bundle = AsyncPrekeyBundle.createUnsigned(id.sigPub, id.agreePub,
					spk.id, spk.pub, spk.expiry, otks);
			delivery = new AsyncMeshDelivery(crypto, sealer, store,
					new AsyncMeshDelivery.OpenedListener() {
						@Override
						public boolean onOpened(byte[] senderPub, int type,
								byte[] payload, long ts) {
							return opened.add(payload);
						}

						@Override
						public boolean knowsSender(byte[] senderPub) {
							knowsSenderCalls[0]++;
							return true;
						}
					}, id, new SystemClock(), keys);
		}
	}
}
