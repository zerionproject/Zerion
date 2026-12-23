package com.professor.zerion.android.mesh;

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
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.identity.Author;
import org.zerionproject.core.api.identity.AuthorId;
import org.zerionproject.core.api.plugin.event.ContactConnectedEvent;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.versioning.ClientVersion;
import org.zerionproject.core.api.versioning.event.ClientVersionUpdatedEvent;
import org.zerionproject.core.crypto.EarlierMeshForms;
import org.zerionproject.core.crypto.async.AsyncPrekeyBundle;
import org.zerionproject.core.crypto.async.MeshBundleStore;
import org.zerionproject.core.test.TestUtils;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.messaging.UnsignedFormsMemory;
import org.zerionproject.app.api.messaging.event.MeshLinkKeysReceivedEvent;
import org.zerionproject.app.api.messaging.event.PrekeyBundleReceivedEvent;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.Invocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class MeshBundleManagerTest {

	private static final String BUNDLE_SETTINGS =
			"org.zerionproject.async/contactBundles";

	private final Random random = new Random(97);
	private final EventBus eventBus = mock(EventBus.class);
	private final MeshBundleStore store = mock(MeshBundleStore.class);
	private final ContactManager contactManager = mock(ContactManager.class);
	private final MeshManager meshManager = mock(MeshManager.class);
	private final MessagingManager messagingManager =
			mock(MessagingManager.class);
	private final DatabaseComponent db = mock(DatabaseComponent.class);
	private final ContactId contactId = new ContactId(3);
	private final MeshTestSettings settings = new MeshTestSettings();

	private CryptoComponent crypto;
	private KeyPair contactIdentity;
	private UnsignedFormsMemory memory;
	private MeshLinkKeys linkKeys;
	private EventListener listener;

	@Before
	public void setUp() throws Exception {
		crypto = DaggerMeshCryptoTestComponent.create().getCryptoComponent();
		contactIdentity = crypto.generateHybridSignatureKeyPair();
		when(contactManager.getContact(contactId))
				.thenReturn(contact(contactId, contactIdentity));
		Transaction txn = new Transaction(null, true);
		when(db.transactionWithResult(anyBoolean(), any()))
				.thenAnswer(inv -> ((DbCallable<?, ?>) inv.getArgument(1))
						.call(txn));
		doAnswer(inv -> {
			((DbRunnable<?>) inv.getArgument(1))
					.run(new Transaction(null, false));
			return null;
		}).when(db).transaction(anyBoolean(), any());
		linkKeys = linkKeys();
		listener = bundleManager(eventBus, linkKeys);
	}

	private MeshLinkKeys linkKeys() {
		memory = new UnsignedFormsMemory(db, settings, contactManager,
				messagingManager);
		return new MeshLinkKeys(mock(EventBus.class), settings,
				contactManager, messagingManager, memory, Runnable::run);
	}

	private EventListener bundleManager(EventBus bus, MeshLinkKeys keys) {
		new MeshBundleManager(bus, store, crypto, contactManager,
				meshManager, messagingManager, keys, Runnable::run);
		ArgumentCaptor<EventListener> captor =
				ArgumentCaptor.forClass(EventListener.class);
		verify(bus).addListener(captor.capture());
		return captor.getValue();
	}

	@Test
	public void aContactsOwnBundleIsStored() throws Exception {
		byte[] encoded = unsignedBundle(contactIdentity).encode();
		listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				encoded));
		verify(store).putContactBundle(contactId.getInt(), encoded);
	}

	@Test
	public void aBundleForAnotherIdentityIsRejected() throws Exception {
		KeyPair other = crypto.generateHybridSignatureKeyPair();
		listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				unsignedBundle(other).encode()));
		byte[] encoded = unsignedBundle(contactIdentity).encode();
		for (int i = 0; i < 20; i++) {
			byte[] tampered = encoded.clone();
			tampered[1 + random.nextInt(1984)] ^=
					(byte) (1 << random.nextInt(8));
			listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
					tampered));
		}
		verify(store, never()).putContactBundle(anyInt(), any());
	}

	@Test
	public void aSignedBundleWithValidSignaturesIsRefused() throws Exception {
		byte[] signed = signedBundle(contactIdentity);
		assertEquals(0x01, signed[0] & 0xFF);
		assertTrue(EarlierMeshForms.signedBundleSignaturesHold(crypto,
				signed));

		listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				signed));

		verify(store, never()).putContactBundle(anyInt(), any());
		for (int i = 0; i < 40; i++) {
			byte[] tampered = signed.clone();
			tampered[random.nextInt(tampered.length)] ^=
					(byte) (1 << random.nextInt(8));
			listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
					tampered));
		}
		byte[] relabelled = signed.clone();
		relabelled[0] = 0x02;
		listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				relabelled));
		verify(store, never()).putContactBundle(anyInt(), any());
	}

	@Test
	public void aBundleWithItsVersionByteChangedInTransitIsRefused()
			throws Exception {
		byte[] encoded = unsignedBundle(contactIdentity).encode();
		for (int version = 0; version < 256; version++) {
			if (version == AsyncPrekeyBundle.VERSION_UNSIGNED) continue;
			byte[] changed = encoded.clone();
			changed[0] = (byte) version;
			listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
					changed));
		}
		verify(store, never()).putContactBundle(anyInt(), any());
	}

	@Test
	public void aRefusedBundleLeavesTheContactItsBundleAndItsLinkKeysAsTheyWere()
			throws Exception {
		MeshBundleStore held = new MeshBundleStore(settings, contactManager);
		EventBus bus = mock(EventBus.class);
		new MeshBundleManager(bus, held, crypto, contactManager, meshManager,
				messagingManager, linkKeys, Runnable::run);
		ArgumentCaptor<EventListener> captor =
				ArgumentCaptor.forClass(EventListener.class);
		verify(bus).addListener(captor.capture());
		EventListener bundles = captor.getValue();

		byte[] current = unsignedBundle(contactIdentity).encode();
		bundles.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				current));
		byte[] theirAdvert = new byte[MeshPrivateLink.KEY_BYTES];
		byte[] theirPair = new byte[MeshPrivateLink.KEY_BYTES];
		random.nextBytes(theirAdvert);
		random.nextBytes(theirPair);
		linkKeys.eventOccurred(new MeshLinkKeysReceivedEvent(contactId,
				theirAdvert, theirPair));
		byte[] linkKey = linkKeys.linkKeyFor(contactId);
		assertNotNull(linkKey);
		Settings bundlesBefore =
				settings.getSettings(BUNDLE_SETTINGS);
		Settings keysBefore = settings.getSettings(MeshLinkKeys.NAMESPACE);
		assertEquals(org.zerionproject.core.util.StringUtils
						.toHexString(current),
				bundlesBefore.get("b." + contactId.getInt()));
		int readsBefore = mockingDetails(contactManager).getInvocations()
				.size();

		byte[] signed = signedBundle(contactIdentity);
		assertTrue(EarlierMeshForms.signedBundleSignaturesHold(crypto,
				signed));
		bundles.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				signed));
		byte[] changed = unsignedBundle(contactIdentity).encode();
		changed[0] = 0x01;
		bundles.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				changed));

		assertEquals(bundlesBefore, settings.getSettings(BUNDLE_SETTINGS));
		assertEquals(keysBefore, settings.getSettings(MeshLinkKeys.NAMESPACE));
		assertArrayEquals(linkKey, linkKeys.linkKeyFor(contactId));
		AsyncPrekeyBundle stored =
				held.getContactBundle(contactId.getInt(), crypto);
		assertNotNull(stored);
		assertArrayEquals(current, stored.encode());
		List<Invocation> calls = new ArrayList<>(
				mockingDetails(contactManager).getInvocations());
		for (Invocation call : calls.subList(readsBefore, calls.size())) {
			assertEquals("getContact", call.getMethod().getName());
		}
		verify(messagingManager, never()).sendPrekeyBundle(any(), any());
	}

	@Test
	public void aSignedBundleHeldFromAnEarlierReleaseReadsAsNoBundle()
			throws Exception {
		MeshBundleStore held = new MeshBundleStore(settings, contactManager);
		byte[] signed = signedBundle(contactIdentity);
		held.putContactBundle(contactId.getInt(), signed);
		Settings before = settings.getSettings(BUNDLE_SETTINGS);

		assertNull(held.getContactBundle(contactId.getInt(), crypto));

		assertEquals(before, settings.getSettings(BUNDLE_SETTINGS));
	}

	@Test
	public void anUnsignedBundleGoesToAContactOnMessagingVersion17()
			throws Exception {
		when(messagingManager.getContactClientMinorVersion(any(),
				eq(contactId))).thenReturn(
				MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		AsyncPrekeyBundle ours =
				unsignedBundle(crypto.generateHybridSignatureKeyPair());
		when(meshManager.publishBundle(contactId)).thenReturn(ours);
		listener.eventOccurred(new ContactConnectedEvent(contactId));
		verify(meshManager).publishBundle(contactId);
		assertEquals(0x02, sentBundle()[0] & 0xFF);
	}

	@Test
	public void noBundleGoesToAContactOnAnOlderMessagingVersion()
			throws Exception {
		for (int minor = 0;
				minor < MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION;
				minor++) {
			when(messagingManager.getContactClientMinorVersion(any(),
					eq(contactId))).thenReturn(minor);
			publishOurs();
			listener.eventOccurred(new ContactConnectedEvent(contactId));
			announceTo(listener, minor);
		}
		assertEquals(UnsignedFormsMemory.Form.UNKNOWN,
				linkKeys.form(contactId));
		verify(meshManager, never()).publishBundle(any());
		verify(messagingManager, never()).sendPrekeyBundle(any(), any());
	}

	@Test
	public void aNewContactGetsNoBundleBeforeItsVersionIsKnown()
			throws Exception {
		when(messagingManager.getContactClientMinorVersion(any(),
				eq(contactId))).thenReturn(-1);
		publishOurs();

		listener.eventOccurred(new ContactConnectedEvent(contactId));

		verify(meshManager, never()).publishBundle(any());
		verify(messagingManager, never()).sendPrekeyBundle(any(), any());

		announceTo(listener, MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);

		assertEquals(0x02, sentBundle()[0] & 0xFF);
	}

	@Test
	public void aContactOn3018GetsNoBundleOnceItsVersionIsKnown()
			throws Exception {
		when(messagingManager.getContactClientMinorVersion(any(),
				eq(contactId))).thenReturn(-1);
		publishOurs();
		listener.eventOccurred(new ContactConnectedEvent(contactId));
		verify(messagingManager, never()).sendPrekeyBundle(any(), any());

		announceTo(listener, 13);

		verify(meshManager, never()).publishBundle(any());
		verify(messagingManager, never()).sendPrekeyBundle(any(), any());
	}

	@Test
	public void aContactThatAnnouncedVersion17StillGetsItsBundleLater()
			throws Exception {
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION - 1);
		publishOurs();

		listener.eventOccurred(new ContactConnectedEvent(contactId));

		assertEquals(0x02, sentBundle()[0] & 0xFF);
	}

	@Test
	public void whatAContactAnnouncedDecidesItsBundleAfterARestart()
			throws Exception {
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		when(messagingManager.getContactClientMinorVersion(any(),
				eq(contactId))).thenReturn(
				MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION - 1);
		publishOurs();

		EventListener restarted =
				bundleManager(mock(EventBus.class), linkKeys());
		restarted.eventOccurred(new ContactConnectedEvent(contactId));

		assertEquals(0x02, sentBundle()[0] & 0xFF);
	}

	@Test
	public void aRemovedContactsNumberGetsNoBundleOnAnOlderVersion()
			throws Exception {
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		announce(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION - 1);
		assertEquals(UnsignedFormsMemory.Form.UNSIGNED,
				linkKeys.form(contactId));
		publishOurs();

		linkKeys.removingContact(new Transaction(null, false),
				contact(contactId, contactIdentity));
		memory.removingContact(new Transaction(null, false),
				contact(contactId, contactIdentity));
		listener.eventOccurred(new ContactConnectedEvent(contactId));

		assertEquals(UnsignedFormsMemory.Form.UNKNOWN,
				linkKeys.form(contactId));
		verify(meshManager, never()).publishBundle(any());
		verify(messagingManager, never()).sendPrekeyBundle(any(), any());
	}

	private void announce(int minor) throws Exception {
		when(messagingManager.getContactClientMinorVersion(any(),
				eq(contactId))).thenReturn(minor);
		ClientVersion v = new ClientVersion(MessagingManager.CLIENT_ID,
				MessagingManager.MAJOR_VERSION, minor);
		memory.remoteVersionStored(new Transaction(null, false), contactId,
				v);
		linkKeys.eventOccurred(new ClientVersionUpdatedEvent(contactId, v));
	}

	private void announceTo(EventListener bundles, int minor)
			throws Exception {
		announce(minor);
		bundles.eventOccurred(new ClientVersionUpdatedEvent(contactId,
				new ClientVersion(MessagingManager.CLIENT_ID,
						MessagingManager.MAJOR_VERSION, minor)));
	}

	private void publishOurs() throws Exception {
		KeyPair ours = crypto.generateHybridSignatureKeyPair();
		when(meshManager.publishBundle(any())).thenAnswer(
				inv -> unsignedBundle(ours));
	}

	private byte[] sentBundle() throws Exception {
		ArgumentCaptor<byte[]> sent = ArgumentCaptor.forClass(byte[].class);
		verify(messagingManager).sendPrekeyBundle(eq(contactId),
				sent.capture());
		AsyncPrekeyBundle.decode(sent.getValue());
		return sent.getValue();
	}

	@Test
	public void aMalformedBundleIsRejected() throws Exception {
		byte[] encoded = unsignedBundle(contactIdentity).encode();
		listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				new byte[0]));
		listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				java.util.Arrays.copyOf(encoded, encoded.length - 1)));
		listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				java.util.Arrays.copyOf(encoded, encoded.length + 1)));
		verify(store, never()).putContactBundle(anyInt(), any());
	}

	@Test
	public void aContactWithoutAPostQuantumIdentityGetsNoBundle()
			throws Exception {
		Contact classical = new Contact(contactId,
				contact(contactId, contactIdentity).getAuthor(),
				new AuthorId(TestUtils.getRandomId()), null, null, true,
				false, false, null);
		when(contactManager.getContact(contactId)).thenReturn(classical);
		listener.eventOccurred(new PrekeyBundleReceivedEvent(contactId,
				unsignedBundle(contactIdentity).encode()));
		verify(store, never()).putContactBundle(anyInt(), any());
	}

	@Test
	public void ourBundleIsSentOncePerContactPerHour() throws Exception {
		when(messagingManager.getContactClientMinorVersion(any(), any()))
				.thenReturn(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		AsyncPrekeyBundle ours =
				unsignedBundle(crypto.generateHybridSignatureKeyPair());
		when(meshManager.publishBundle(any())).thenReturn(ours);
		listener.eventOccurred(new ContactConnectedEvent(contactId));
		listener.eventOccurred(new ContactConnectedEvent(contactId));
		listener.eventOccurred(new ContactConnectedEvent(contactId));
		verify(messagingManager, times(1)).sendPrekeyBundle(eq(contactId),
				eq(ours.encode()));
		ContactId another = new ContactId(4);
		listener.eventOccurred(new ContactConnectedEvent(another));
		verify(messagingManager, times(1)).sendPrekeyBundle(eq(another),
				eq(ours.encode()));
		verify(meshManager).publishBundle(contactId);
		verify(meshManager).publishBundle(another);
	}

	@Test
	public void aFailedSendIsNotCountedAsSent() throws Exception {
		when(messagingManager.getContactClientMinorVersion(any(), any()))
				.thenReturn(MessagingManager.MESH_SENDER_AUTH_V2_MIN_VERSION);
		AsyncPrekeyBundle ours =
				unsignedBundle(crypto.generateHybridSignatureKeyPair());
		when(meshManager.publishBundle(any()))
				.thenThrow(new org.zerionproject.core.api.db.DbException())
				.thenReturn(ours);
		listener.eventOccurred(new ContactConnectedEvent(contactId));
		listener.eventOccurred(new ContactConnectedEvent(contactId));
		verify(messagingManager, times(1)).sendPrekeyBundle(eq(contactId),
				any());
	}

	private Contact contact(ContactId id, KeyPair identity) {
		HybridSignaturePublicKey pub =
				(HybridSignaturePublicKey) identity.getPublic();
		Author author = new Author(new AuthorId(TestUtils.getRandomId()),
				Author.FORMAT_VERSION, "Contact",
				new SignaturePublicKey(pub.getEd25519PublicKey()));
		return new Contact(id, author, new AuthorId(TestUtils.getRandomId()),
				null, null, true, true, false, pub.getMlDsaPublicKey());
	}

	private List<AsyncPrekeyBundle.OneTimePrekey> oneTimePrekeys() {
		List<AsyncPrekeyBundle.OneTimePrekey> oneTime = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			byte[] id = new byte[AsyncPrekeyBundle.ONE_TIME_PREKEY_ID_BYTES];
			random.nextBytes(id);
			oneTime.add(new AsyncPrekeyBundle.OneTimePrekey(id,
					crypto.generateHybridAgreementKeyPair().getPublic()
							.getEncoded()));
		}
		return oneTime;
	}

	private byte[] signedBundle(KeyPair identitySig) throws Exception {
		KeyPair identityAgree = crypto.generateHybridAgreementKeyPair();
		KeyPair signedPrekey = crypto.generateHybridAgreementKeyPair();
		return EarlierMeshForms.signedBundle(crypto,
				identitySig.getPublic().getEncoded(), identitySig.getPrivate(),
				identityAgree.getPublic().getEncoded(), 1L,
				signedPrekey.getPublic().getEncoded(),
				System.currentTimeMillis() / 1000 + 86_400L, oneTimePrekeys());
	}

	private AsyncPrekeyBundle unsignedBundle(KeyPair identitySig) {
		KeyPair identityAgree = crypto.generateHybridAgreementKeyPair();
		KeyPair signedPrekey = crypto.generateHybridAgreementKeyPair();
		return AsyncPrekeyBundle.createUnsigned(
				identitySig.getPublic().getEncoded(),
				identityAgree.getPublic().getEncoded(), 1L,
				signedPrekey.getPublic().getEncoded(),
				System.currentTimeMillis() / 1000 + 86_400L, oneTimePrekeys());
	}
}
