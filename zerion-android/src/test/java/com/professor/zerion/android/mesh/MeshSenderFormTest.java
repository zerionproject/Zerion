package com.professor.zerion.android.mesh;

import org.junit.Before;
import org.junit.Test;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.messaging.UnsignedFormsMemory;
import org.zerionproject.app.api.messaging.event.MeshLinkKeysReceivedEvent;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.HybridSignaturePublicKey;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.SignaturePublicKey;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.db.DbCallable;
import org.zerionproject.core.api.db.DbRunnable;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.identity.Author;
import org.zerionproject.core.api.identity.AuthorId;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.versioning.ClientVersion;
import org.zerionproject.core.api.versioning.event.ClientVersionUpdatedEvent;
import org.zerionproject.core.crypto.EarlierMeshForms;
import org.zerionproject.core.crypto.async.AsyncEnvelope;
import org.zerionproject.core.crypto.async.AsyncMeshDelivery;
import org.zerionproject.core.crypto.async.AsyncPrekeyBundle;
import org.zerionproject.core.crypto.async.AsyncPrekeyStore;
import org.zerionproject.core.crypto.async.AsyncSealedSender;
import org.zerionproject.core.system.SystemClock;
import org.zerionproject.core.test.TestUtils;
import org.zerionproject.transport.mesh.MeshForwarder;
import org.zerionproject.transport.mesh.MeshLink;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class MeshSenderFormTest {

	private static final String KEYED = "keyed";
	private static final String PREKEY_SETTINGS =
			"org.zerionproject.async/prekeys";

	private final SecureRandom random = new SecureRandom();
	private final MeshTestSettings settings = new MeshTestSettings();
	private final MeshTestSettings senderSettings = new MeshTestSettings();
	private final DatabaseComponent db = mock(DatabaseComponent.class);
	private final ContactManager contacts = mock(ContactManager.class);
	private final MessagingManager messaging = mock(MessagingManager.class);
	private final ContactId contactId = new ContactId(7);
	private final List<byte[]> withoutLinkKey = new ArrayList<>();
	private final List<byte[]> withLinkKey = new ArrayList<>();

	private CryptoComponent crypto;
	private AsyncSealedSender sealer;
	private KeyPair senderSig;
	private AsyncMeshDelivery.Identity sender;
	private AsyncPrekeyStore senderStore;
	private AsyncPrekeyBundle contactBundle;
	private AsyncMeshDelivery contactWithoutLinkKey;
	private AsyncMeshDelivery contactWithLinkKey;
	private UnsignedFormsMemory memory;
	private MeshLinkKeys keys;
	private int announced;
	private byte[] ourPair;
	private byte[] theirPair;

	@Before
	public void setUp() throws Exception {
		crypto = DaggerMeshCryptoTestComponent.create().getCryptoComponent();
		sealer = new AsyncSealedSender(crypto);
		senderSig = crypto.generateHybridSignatureKeyPair();
		sender = identity(senderSig);
		senderStore = new AsyncPrekeyStore(crypto, senderSettings,
				new SystemClock());
		KeyPair contactSig = crypto.generateHybridSignatureKeyPair();
		Contact contact = contact(contactSig);
		when(contacts.getContacts())
				.thenReturn(Collections.singletonList(contact));
		when(contacts.getContact(contactId)).thenReturn(contact);
		when(contacts.getContact(any(Transaction.class), any(ContactId.class)))
				.thenReturn(contact);
		when(db.transactionWithResult(anyBoolean(), any()))
				.thenAnswer(i -> ((DbCallable<?, ?>) i.getArgument(1))
						.call(new Transaction(null, true)));
		doAnswer(i -> {
			((DbRunnable<?>) i.getArgument(1))
					.run(new Transaction(null, false));
			return null;
		}).when(db).transaction(anyBoolean(), any());
		when(messaging.getContactClientMinorVersion(any(Transaction.class),
				any(ContactId.class))).thenAnswer(i -> announced);
		when(messaging.sendMeshLinkKeys(any(ContactId.class),
				any(byte[].class), any(byte[].class))).thenAnswer(i -> {
			ourPair = i.getArgument(2);
			return true;
		});
		keys = start();
		AsyncPrekeyStore contactStore = new AsyncPrekeyStore(crypto,
				new MeshTestSettings(), new SystemClock());
		AsyncMeshDelivery.Identity contactIdentity = identity(contactSig);
		AsyncPrekeyStore.SignedPrekey spk = contactStore.getSignedPrekey();
		contactBundle = AsyncPrekeyBundle.createUnsigned(
				contactIdentity.sigPub, contactIdentity.agreePub, spk.id,
				spk.pub, spk.expiry, contactStore.generateOneTimePrekeys(8));
		contactWithoutLinkKey = new AsyncMeshDelivery(crypto, sealer,
				contactStore,
				(from, type, payload, ts) -> withoutLinkKey.add(payload),
				contactIdentity, new SystemClock(), null);
		contactWithLinkKey = new AsyncMeshDelivery(crypto, sealer,
				contactStore,
				(from, type, payload, ts) -> withLinkKey.add(payload),
				contactIdentity, new SystemClock(),
				peer -> Arrays.equals(peer, sender.sigPub) ? linkKey() : null);
	}

	@Test
	public void aContactThatAnnouncedVersion17GetsNoSignedEnvelopeLater()
			throws Exception {
		exchangeLinkKeys();
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);

		announce(MessagingManager.MESH_LINK_KEYS_MIN_VERSION);

		assertEquals(KEYED, formOf(send("first")));
		announce(0);
		assertEquals(KEYED, formOf(send("second")));
	}

	@Test
	public void aContactThatAnnouncedVersion17AndWithholdsItsKeysGetsNothing()
			throws Exception {
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);

		announce(MessagingManager.MESH_LINK_KEYS_MIN_VERSION);

		assertNothingLeaves();
	}

	@Test
	public void aContactThatReturnsOurPairSecretGetsNothing() throws Exception {
		exchangeLinkKeys();
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		announce(MessagingManager.MESH_LINK_KEYS_MIN_VERSION);

		keys.eventOccurred(new MeshLinkKeysReceivedEvent(contactId,
				bytes(32), ourPair));

		assertNothingLeaves();
	}

	@Test
	public void theKeyedFormIsKeptAfterARestart() throws Exception {
		exchangeLinkKeys();
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		announced = MessagingManager.MESH_LINK_KEYS_MIN_VERSION;

		keys = start();

		assertEquals(KEYED, formOf(send("after a restart")));
	}

	@Test
	public void aContactThatNeverAnnouncedVersion17GetsNothing()
			throws Exception {
		exchangeLinkKeys();
		announce(13);
		assertEquals(UnsignedFormsMemory.Form.UNKNOWN, keys.form(contactId));
		assertNothingLeaves();

		announce(MessagingManager.MESH_LINK_KEYS_MIN_VERSION);
		assertEquals(UnsignedFormsMemory.Form.UNKNOWN, keys.form(contactId));
		assertNothingLeaves();

		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		assertEquals(KEYED, formOf(send("once it updated")));
	}

	@Test
	public void aSignedEnvelopeWithAValidSignatureIsNotDelivered()
			throws Exception {
		exchangeLinkKeys();
		for (boolean oneTime : new boolean[] {true, false}) {
			AsyncSealedSender.SealRequest request =
					new AsyncSealedSender.SealRequest();
			if (oneTime) {
				AsyncPrekeyBundle.OneTimePrekey otk =
						contactBundle.getOneTimePrekeys().get(0);
				request.prekeyKind = AsyncEnvelope.PREKEY_KIND_ONE_TIME;
				request.prekeyId = otk.id;
				request.recipientAgreementPub = crypto
						.getHybridAgreementKeyParser()
						.parsePublicKey(otk.pub);
			} else {
				request.prekeyKind = AsyncEnvelope.PREKEY_KIND_SIGNED;
				request.prekeyId = new byte[AsyncEnvelope.PREKEY_ID_BYTES];
				request.recipientAgreementPub = crypto
						.getHybridAgreementKeyParser()
						.parsePublicKey(contactBundle.getSignedPrekeyPub());
			}
			request.signedPrekeyId = contactBundle.getSignedPrekeyId();
			request.recipientIdentitySigPub =
					contactBundle.getIdentitySigPub();
			request.recipientIdentityAgreePub =
					contactBundle.getIdentityAgreePub();
			request.senderIdentitySigPub = sender.sigPub;
			request.messageType = MeshMessageRouter.MESH_TEXT;
			request.payload = "signed as before".getBytes();
			request.ttl = 3600L;
			request.dedupId = bytes(AsyncEnvelope.DEDUP_ID_BYTES);
			request.sendTimestamp = System.currentTimeMillis();
			byte[] envelope = EarlierMeshForms.signedEnvelope(crypto, request,
					senderSig.getPrivate());

			withoutLinkKey.clear();
			withLinkKey.clear();
			contactWithoutLinkKey.onFrame(envelope);
			contactWithLinkKey.onFrame(envelope);

			assertTrue(withoutLinkKey.isEmpty());
			assertTrue(withLinkKey.isEmpty());
		}
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		assertEquals(KEYED, formOf(send("keyed afterwards")));
	}

	private MeshLinkKeys start() {
		memory = new UnsignedFormsMemory(db, settings, contacts, messaging);
		return new MeshLinkKeys(mock(EventBus.class), settings, contacts,
				messaging, memory, Runnable::run);
	}

	private void exchangeLinkKeys() {
		theirPair = bytes(32);
		keys.eventOccurred(new MeshLinkKeysReceivedEvent(contactId,
				bytes(32), theirPair));
		assertNotNull(ourPair);
	}

	private byte[] linkKey() {
		return MeshPrivateLink.linkKey(ourPair, theirPair);
	}

	private void announce(int minor) {
		announced = minor;
		ClientVersion v = new ClientVersion(MessagingManager.CLIENT_ID,
				MessagingManager.MAJOR_VERSION, minor);
		try {
			memory.remoteVersionStored(new Transaction(null, false),
					contactId, v);
		} catch (DbException e) {
			throw new AssertionError(e);
		}
		keys.eventOccurred(new ClientVersionUpdatedEvent(contactId, v));
	}

	private byte[] send(String text) throws Exception {
		List<byte[]> captured = new ArrayList<>();
		sendInto(captured, text);
		assertEquals(1, captured.size());
		return captured.get(0);
	}

	private void assertNothingLeaves() {
		Settings before = senderSettings.getSettings(PREKEY_SETTINGS);
		List<byte[]> captured = new ArrayList<>();
		try {
			sendInto(captured, "refused");
			fail("an envelope was sealed");
		} catch (GeneralSecurityException expected) {
		}
		assertTrue(captured.isEmpty());
		assertEquals(before, senderSettings.getSettings(PREKEY_SETTINGS));
	}

	private void sendInto(List<byte[]> captured, String text)
			throws GeneralSecurityException {
		AsyncMeshDelivery delivery = new AsyncMeshDelivery(crypto, sealer,
				senderStore, (from, type, payload, ts) -> true, sender,
				new SystemClock(), keys);
		MeshForwarder origin = new MeshForwarder(delivery, random);
		MeshForwarder relay = new MeshForwarder(captured::add, random);
		origin.addLink(new MeshLink() {
			@Override
			public String getId() {
				return "out";
			}

			@Override
			public void broadcast(byte[] frame) {
				relay.onReceive(frame, "in");
			}
		});
		delivery.send(origin, contactBundle, MeshMessageRouter.MESH_TEXT,
				text.getBytes(), 3600L, System.currentTimeMillis(), true);
	}

	private String formOf(byte[] envelope) {
		withoutLinkKey.clear();
		withLinkKey.clear();
		contactWithoutLinkKey.onFrame(envelope);
		assertTrue(withoutLinkKey.isEmpty());
		contactWithLinkKey.onFrame(envelope);
		if (withLinkKey.size() == 1) return KEYED;
		throw new AssertionError("the envelope did not open");
	}

	private AsyncMeshDelivery.Identity identity(KeyPair sig) {
		return new AsyncMeshDelivery.Identity(sig.getPublic().getEncoded(),
				crypto.generateHybridAgreementKeyPair().getPublic()
						.getEncoded());
	}

	private Contact contact(KeyPair sig) {
		HybridSignaturePublicKey pub = (HybridSignaturePublicKey) sig.getPublic();
		Author author = new Author(new AuthorId(TestUtils.getRandomId()),
				Author.FORMAT_VERSION, "Contact",
				new SignaturePublicKey(pub.getEd25519PublicKey()));
		return new Contact(contactId, author,
				new AuthorId(TestUtils.getRandomId()), null, null, true, true,
				false, pub.getMlDsaPublicKey());
	}

	private byte[] bytes(int n) {
		byte[] b = new byte[n];
		random.nextBytes(b);
		return b;
	}
}
