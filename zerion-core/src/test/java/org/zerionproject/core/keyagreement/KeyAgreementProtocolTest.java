package org.zerionproject.core.keyagreement;

import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.HybridEncapsulationResult;
import org.zerionproject.core.api.crypto.KeyAgreementCrypto;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.KeyParser;
import org.zerionproject.core.api.crypto.PublicKey;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.keyagreement.Payload;
import org.zerionproject.core.api.keyagreement.PayloadEncoder;
import org.zerionproject.core.test.BrambleTestCase;
import org.hamcrest.Description;
import org.hamcrest.Matcher;
import org.hamcrest.TypeSafeMatcher;
import org.jmock.Expectations;
import org.jmock.auto.Mock;
import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.jmock.integration.junit4.JUnitRuleMockery;
import org.jmock.lib.concurrent.Synchroniser;
import org.junit.Rule;
import org.junit.Test;

import java.util.Arrays;

import static java.util.Collections.emptyList;
import static org.zerionproject.core.api.keyagreement.KeyAgreementConstants.COMMIT_LENGTH;
import static org.zerionproject.core.api.keyagreement.KeyAgreementConstants.EXCHANGE_KEY_LABEL;
import static org.zerionproject.core.api.keyagreement.KeyAgreementConstants.MASTER_KEY_LABEL;
import static org.zerionproject.core.api.keyagreement.KeyAgreementConstants.PROTOCOL_VERSION;
import static org.zerionproject.core.api.crypto.PostQuantumConstants.ML_KEM_768_CIPHERTEXT_BYTES;
import static org.zerionproject.core.api.keyagreement.KeyAgreementConstants.HYBRID_SHARED_SECRET_LABEL_SEPARATED;
import static org.zerionproject.core.test.TestUtils.getAgreementPrivateKey;
import static org.zerionproject.core.test.TestUtils.getAgreementPublicKey;
import static org.zerionproject.core.test.TestUtils.getRandomBytes;
import static org.zerionproject.core.test.TestUtils.getSecretKey;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.fail;

public class KeyAgreementProtocolTest extends BrambleTestCase {

	@Rule
	public JUnitRuleMockery context = new JUnitRuleMockery() {{

		setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		setThreadingPolicy(new Synchroniser());
	}};

	private final PublicKey alicePubKey = getAgreementPublicKey();
	private final byte[] aliceCommit = getRandomBytes(COMMIT_LENGTH);
	private final byte[] alicePayload = getRandomBytes(COMMIT_LENGTH + 8);
	private final byte[] aliceConfirm = getRandomBytes(SecretKey.LENGTH);

	private final PublicKey bobPubKey = getAgreementPublicKey();
	private final byte[] bobCommit = getRandomBytes(COMMIT_LENGTH);
	private final byte[] bobPayload = getRandomBytes(COMMIT_LENGTH + 19);
	private final byte[] bobConfirm = getRandomBytes(SecretKey.LENGTH);

	private final PublicKey badPubKey = getAgreementPublicKey();
	private final byte[] badCommit = getRandomBytes(COMMIT_LENGTH);
	private final byte[] badConfirm = getRandomBytes(SecretKey.LENGTH);

	private final byte[] kemCiphertext =
			getRandomBytes(ML_KEM_768_CIPHERTEXT_BYTES);
	private final byte[] kemSecret = getRandomBytes(SecretKey.LENGTH);

	@Mock
	KeyAgreementProtocol.Callbacks callbacks;
	@Mock
	CryptoComponent crypto;
	@Mock
	KeyAgreementCrypto keyAgreementCrypto;
	@Mock
	KeyParser keyParser;
	@Mock
	PayloadEncoder payloadEncoder;
	@Mock
	KeyAgreementTransport transport;

	@Test
	public void testAliceProtocol() throws Exception {

		Payload theirPayload = new Payload(bobCommit, emptyList(), true);
		Payload ourPayload = new Payload(aliceCommit, emptyList(), true);
		KeyPair ourKeyPair = new KeyPair(alicePubKey, getAgreementPrivateKey());
		SecretKey sharedSecret = getSecretKey();
		SecretKey masterKey = getSecretKey();
		SecretKey exchangeKey = getSecretKey();

		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, true);

		context.checking(new Expectations() {{

			allowing(payloadEncoder).encode(with(unmarked(ourPayload)));
			will(returnValue(alicePayload));
			allowing(payloadEncoder).encode(with(unmarked(theirPayload)));
			will(returnValue(bobPayload));
			allowing(crypto).getHybridAgreementKeyParser();
			will(returnValue(keyParser));

			oneOf(transport).sendCapabilities();
			allowing(transport).peerOffersKeySeparation();
			will(returnValue(true));
			oneOf(transport).sendKey(alicePubKey.getEncoded());

			oneOf(callbacks).connectionWaiting();
			oneOf(transport).receiveKey();
			will(returnValue(bobPubKey.getEncoded()));
			oneOf(callbacks).initialRecordReceived();
			oneOf(keyParser).parsePublicKey(bobPubKey.getEncoded());
			will(returnValue(bobPubKey));

			oneOf(keyAgreementCrypto).deriveKeyCommitment(bobPubKey);
			will(returnValue(bobCommit));

			oneOf(crypto).hybridEncapsulate(bobPubKey);
			will(returnValue(new HybridEncapsulationResult(kemCiphertext,
					kemSecret)));
			oneOf(transport).sendKemCiphertext(kemCiphertext);
			oneOf(crypto).deriveHybridSharedSecretAsResponder(
					HYBRID_SHARED_SECRET_LABEL_SEPARATED, bobPubKey, ourKeyPair,
					kemSecret, new byte[] {PROTOCOL_VERSION},
					alicePubKey.getEncoded(), bobPubKey.getEncoded(),
					kemCiphertext);
			will(returnValue(sharedSecret));

			oneOf(keyAgreementCrypto).deriveConfirmationRecord(sharedSecret,
					bobPayload, alicePayload, bobPubKey, ourKeyPair,
					true, true);
			will(returnValue(aliceConfirm));
			oneOf(transport).sendConfirm(aliceConfirm);

			oneOf(transport).receiveConfirm();
			will(returnValue(bobConfirm));

			oneOf(keyAgreementCrypto).deriveConfirmationRecord(sharedSecret,
					bobPayload, alicePayload, bobPubKey, ourKeyPair,
					true, false);
			will(returnValue(bobConfirm));

			oneOf(crypto).deriveKey(MASTER_KEY_LABEL, sharedSecret);
			will(returnValue(masterKey));
			oneOf(crypto).deriveKey(EXCHANGE_KEY_LABEL, sharedSecret);
			will(returnValue(exchangeKey));
		}});

		assertThat(masterKey, is(equalTo(protocol.perform())));
		assertThat(exchangeKey, is(equalTo(protocol.getExchangeKey())));
	}

	@Test
	public void testBobProtocol() throws Exception {

		Payload theirPayload = new Payload(aliceCommit, emptyList(), true);
		Payload ourPayload = new Payload(bobCommit, emptyList(), true);
		KeyPair ourKeyPair = new KeyPair(bobPubKey, getAgreementPrivateKey());
		SecretKey sharedSecret = getSecretKey();
		SecretKey masterKey = getSecretKey();
		SecretKey exchangeKey = getSecretKey();

		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, false);

		context.checking(new Expectations() {{

			allowing(payloadEncoder).encode(with(unmarked(ourPayload)));
			will(returnValue(bobPayload));
			allowing(payloadEncoder).encode(with(unmarked(theirPayload)));
			will(returnValue(alicePayload));
			allowing(crypto).getHybridAgreementKeyParser();
			will(returnValue(keyParser));

			oneOf(transport).receiveKey();
			will(returnValue(alicePubKey.getEncoded()));
			oneOf(callbacks).initialRecordReceived();
			oneOf(keyParser).parsePublicKey(alicePubKey.getEncoded());
			will(returnValue(alicePubKey));

			oneOf(keyAgreementCrypto).deriveKeyCommitment(alicePubKey);
			will(returnValue(aliceCommit));

			oneOf(transport).sendCapabilities();
			allowing(transport).peerOffersKeySeparation();
			will(returnValue(true));
			oneOf(transport).sendKey(bobPubKey.getEncoded());

			oneOf(transport).receiveKemCiphertext();
			will(returnValue(kemCiphertext));
			oneOf(crypto).deriveHybridSharedSecret(HYBRID_SHARED_SECRET_LABEL_SEPARATED,
					alicePubKey, ourKeyPair, kemCiphertext,
					new byte[] {PROTOCOL_VERSION}, alicePubKey.getEncoded(),
					bobPubKey.getEncoded(), kemCiphertext);
			will(returnValue(sharedSecret));

			oneOf(transport).receiveConfirm();
			will(returnValue(aliceConfirm));

			oneOf(keyAgreementCrypto).deriveConfirmationRecord(sharedSecret,
					alicePayload, bobPayload, alicePubKey, ourKeyPair,
					false, true);
			will(returnValue(aliceConfirm));

			oneOf(keyAgreementCrypto).deriveConfirmationRecord(sharedSecret,
					alicePayload, bobPayload, alicePubKey, ourKeyPair,
					false, false);
			will(returnValue(bobConfirm));
			oneOf(transport).sendConfirm(bobConfirm);

			oneOf(crypto).deriveKey(MASTER_KEY_LABEL, sharedSecret);
			will(returnValue(masterKey));
			oneOf(crypto).deriveKey(EXCHANGE_KEY_LABEL, sharedSecret);
			will(returnValue(exchangeKey));
		}});

		assertThat(masterKey, is(equalTo(protocol.perform())));
		assertThat(exchangeKey, is(equalTo(protocol.getExchangeKey())));
	}

	@Test(expected = AbortException.class)
	public void testAliceProtocolAbortOnBadKey() throws Exception {

		Payload theirPayload = new Payload(bobCommit, emptyList(), true);
		Payload ourPayload = new Payload(aliceCommit, emptyList(), true);
		KeyPair ourKeyPair = new KeyPair(alicePubKey, getAgreementPrivateKey());

		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, true);

		context.checking(new Expectations() {{

			allowing(crypto).getHybridAgreementKeyParser();
			will(returnValue(keyParser));

			oneOf(transport).sendCapabilities();
			allowing(transport).peerOffersKeySeparation();
			will(returnValue(true));
			oneOf(transport).sendKey(alicePubKey.getEncoded());

			oneOf(callbacks).connectionWaiting();
			oneOf(transport).receiveKey();
			will(returnValue(badPubKey.getEncoded()));
			oneOf(callbacks).initialRecordReceived();
			oneOf(keyParser).parsePublicKey(badPubKey.getEncoded());
			will(returnValue(badPubKey));

			oneOf(keyAgreementCrypto).deriveKeyCommitment(badPubKey);
			will(returnValue(badCommit));

			oneOf(transport).sendAbort(false);

			never(crypto).hybridEncapsulate(badPubKey);
		}});

		protocol.perform();
	}

	@Test(expected = AbortException.class)
	public void testBobProtocolAbortOnBadKey() throws Exception {

		Payload theirPayload = new Payload(aliceCommit, emptyList(), true);
		Payload ourPayload = new Payload(bobCommit, emptyList(), true);
		KeyPair ourKeyPair = new KeyPair(bobPubKey, getAgreementPrivateKey());

		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, false);

		context.checking(new Expectations() {{

			allowing(crypto).getHybridAgreementKeyParser();
			will(returnValue(keyParser));

			oneOf(transport).receiveKey();
			will(returnValue(badPubKey.getEncoded()));
			oneOf(callbacks).initialRecordReceived();
			oneOf(keyParser).parsePublicKey(badPubKey.getEncoded());
			will(returnValue(badPubKey));

			oneOf(keyAgreementCrypto).deriveKeyCommitment(badPubKey);
			will(returnValue(badCommit));

			oneOf(transport).sendAbort(false);

			never(transport).sendCapabilities();
			allowing(transport).peerOffersKeySeparation();
			will(returnValue(true));
			never(transport).sendKey(bobPubKey.getEncoded());
		}});

		protocol.perform();
	}

	@Test(expected = AbortException.class)
	public void testAliceProtocolAbortOnBadConfirm() throws Exception {

		Payload theirPayload = new Payload(bobCommit, emptyList(), true);
		Payload ourPayload = new Payload(aliceCommit, emptyList(), true);
		KeyPair ourKeyPair = new KeyPair(alicePubKey, getAgreementPrivateKey());
		SecretKey sharedSecret = getSecretKey();

		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, true);

		context.checking(new Expectations() {{

			allowing(payloadEncoder).encode(with(unmarked(ourPayload)));
			will(returnValue(alicePayload));
			allowing(payloadEncoder).encode(with(unmarked(theirPayload)));
			will(returnValue(bobPayload));
			allowing(crypto).getHybridAgreementKeyParser();
			will(returnValue(keyParser));

			oneOf(transport).sendCapabilities();
			allowing(transport).peerOffersKeySeparation();
			will(returnValue(true));
			oneOf(transport).sendKey(alicePubKey.getEncoded());

			oneOf(callbacks).connectionWaiting();
			oneOf(transport).receiveKey();
			will(returnValue(bobPubKey.getEncoded()));
			oneOf(callbacks).initialRecordReceived();
			oneOf(keyParser).parsePublicKey(bobPubKey.getEncoded());
			will(returnValue(bobPubKey));

			oneOf(keyAgreementCrypto).deriveKeyCommitment(bobPubKey);
			will(returnValue(bobCommit));

			oneOf(crypto).hybridEncapsulate(bobPubKey);
			will(returnValue(new HybridEncapsulationResult(kemCiphertext,
					kemSecret)));
			oneOf(transport).sendKemCiphertext(kemCiphertext);
			oneOf(crypto).deriveHybridSharedSecretAsResponder(
					HYBRID_SHARED_SECRET_LABEL_SEPARATED, bobPubKey, ourKeyPair,
					kemSecret, new byte[] {PROTOCOL_VERSION},
					alicePubKey.getEncoded(), bobPubKey.getEncoded(),
					kemCiphertext);
			will(returnValue(sharedSecret));

			oneOf(keyAgreementCrypto).deriveConfirmationRecord(sharedSecret,
					bobPayload, alicePayload, bobPubKey, ourKeyPair,
					true, true);
			will(returnValue(aliceConfirm));
			oneOf(transport).sendConfirm(aliceConfirm);

			oneOf(transport).receiveConfirm();
			will(returnValue(badConfirm));

			oneOf(keyAgreementCrypto).deriveConfirmationRecord(sharedSecret,
					bobPayload, alicePayload, bobPubKey, ourKeyPair,
					true, false);
			will(returnValue(bobConfirm));

			oneOf(transport).sendAbort(false);

			never(crypto).deriveKey(MASTER_KEY_LABEL, sharedSecret);
		}});

		protocol.perform();
	}

	@Test(expected = AbortException.class)
	public void testBobProtocolAbortOnBadConfirm() throws Exception {

		Payload theirPayload = new Payload(aliceCommit, emptyList(), true);
		Payload ourPayload = new Payload(bobCommit, emptyList(), true);
		KeyPair ourKeyPair = new KeyPair(bobPubKey, getAgreementPrivateKey());
		SecretKey sharedSecret = getSecretKey();

		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, false);

		context.checking(new Expectations() {{

			allowing(payloadEncoder).encode(with(unmarked(ourPayload)));
			will(returnValue(bobPayload));
			allowing(payloadEncoder).encode(with(unmarked(theirPayload)));
			will(returnValue(alicePayload));
			allowing(crypto).getHybridAgreementKeyParser();
			will(returnValue(keyParser));

			oneOf(transport).receiveKey();
			will(returnValue(alicePubKey.getEncoded()));
			oneOf(callbacks).initialRecordReceived();
			oneOf(keyParser).parsePublicKey(alicePubKey.getEncoded());
			will(returnValue(alicePubKey));

			oneOf(keyAgreementCrypto).deriveKeyCommitment(alicePubKey);
			will(returnValue(aliceCommit));

			oneOf(transport).sendCapabilities();
			allowing(transport).peerOffersKeySeparation();
			will(returnValue(true));
			oneOf(transport).sendKey(bobPubKey.getEncoded());

			oneOf(transport).receiveKemCiphertext();
			will(returnValue(kemCiphertext));
			oneOf(crypto).deriveHybridSharedSecret(HYBRID_SHARED_SECRET_LABEL_SEPARATED,
					alicePubKey, ourKeyPair, kemCiphertext,
					new byte[] {PROTOCOL_VERSION}, alicePubKey.getEncoded(),
					bobPubKey.getEncoded(), kemCiphertext);
			will(returnValue(sharedSecret));

			oneOf(transport).receiveConfirm();
			will(returnValue(badConfirm));

			oneOf(keyAgreementCrypto).deriveConfirmationRecord(sharedSecret,
					alicePayload, bobPayload, alicePubKey, ourKeyPair,
					false, true);
			will(returnValue(aliceConfirm));

			oneOf(transport).sendAbort(false);

			never(keyAgreementCrypto).deriveConfirmationRecord(sharedSecret,
					alicePayload, bobPayload, alicePubKey, ourKeyPair,
					false, false);
		}});

		protocol.perform();
	}

	@Test
	public void testAScannedPayloadWithoutTheMarkerAbortsBeforeSending()
			throws Exception {
		for (int role = 0; role < 2; role++) {
			assertAbortsBeforeSending(new Payload(bobCommit, emptyList(), false),
					new Payload(aliceCommit, emptyList(), true), role == 0);
		}
	}

	@Test
	public void testAnOwnPayloadWithoutTheMarkerAbortsBeforeSending()
			throws Exception {
		for (int role = 0; role < 2; role++) {
			assertAbortsBeforeSending(new Payload(bobCommit, emptyList(), true),
					new Payload(aliceCommit, emptyList(), false), role == 0);
		}
	}

	private void assertAbortsBeforeSending(Payload theirPayload,
			Payload ourPayload, boolean alice) throws Exception {
		KeyPair ourKeyPair = new KeyPair(alicePubKey, getAgreementPrivateKey());
		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, alice);
		context.checking(new Expectations() {{
			oneOf(transport).sendAbort(false);
		}});
		try {
			protocol.perform();
			fail();
		} catch (AbortException expected) {
			assertFalse(expected.receivedAbort);
		}
		context.assertIsSatisfied();
	}

	@Test
	public void testAliceAbortsWhenNoCapabilitiesCameBeforeTheKey()
			throws Exception {
		Payload theirPayload = new Payload(bobCommit, emptyList(), true);
		Payload ourPayload = new Payload(aliceCommit, emptyList(), true);
		KeyPair ourKeyPair = new KeyPair(alicePubKey, getAgreementPrivateKey());
		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, true);
		context.checking(new Expectations() {{
			allowing(crypto).getHybridAgreementKeyParser();
			will(returnValue(keyParser));
			oneOf(transport).sendCapabilities();
			oneOf(transport).sendKey(alicePubKey.getEncoded());
			oneOf(callbacks).connectionWaiting();
			oneOf(transport).receiveKey();
			will(returnValue(bobPubKey.getEncoded()));
			oneOf(callbacks).initialRecordReceived();
			oneOf(keyParser).parsePublicKey(bobPubKey.getEncoded());
			will(returnValue(bobPubKey));
			oneOf(keyAgreementCrypto).deriveKeyCommitment(bobPubKey);
			will(returnValue(bobCommit));
			oneOf(transport).peerOffersKeySeparation();
			will(returnValue(false));
			oneOf(transport).sendAbort(false);
			never(crypto).hybridEncapsulate(bobPubKey);
			never(transport).sendKemCiphertext(with(any(byte[].class)));
		}});
		try {
			protocol.perform();
			fail();
		} catch (AbortException expected) {
			assertFalse(expected.receivedAbort);
		}
	}

	@Test
	public void testBobAbortsWhenNoCapabilitiesCameBeforeTheKey()
			throws Exception {
		Payload theirPayload = new Payload(aliceCommit, emptyList(), true);
		Payload ourPayload = new Payload(bobCommit, emptyList(), true);
		KeyPair ourKeyPair = new KeyPair(bobPubKey, getAgreementPrivateKey());
		KeyAgreementProtocol protocol = new KeyAgreementProtocol(callbacks,
				crypto, keyAgreementCrypto, payloadEncoder, transport,
				theirPayload, ourPayload, ourKeyPair, false);
		context.checking(new Expectations() {{
			allowing(crypto).getHybridAgreementKeyParser();
			will(returnValue(keyParser));
			oneOf(transport).receiveKey();
			will(returnValue(alicePubKey.getEncoded()));
			oneOf(callbacks).initialRecordReceived();
			oneOf(keyParser).parsePublicKey(alicePubKey.getEncoded());
			will(returnValue(alicePubKey));
			oneOf(keyAgreementCrypto).deriveKeyCommitment(alicePubKey);
			will(returnValue(aliceCommit));
			oneOf(transport).peerOffersKeySeparation();
			will(returnValue(false));
			oneOf(transport).sendAbort(false);
			never(transport).sendCapabilities();
			never(transport).sendKey(with(any(byte[].class)));
		}});
		try {
			protocol.perform();
			fail();
		} catch (AbortException expected) {
			assertFalse(expected.receivedAbort);
		}
	}

	private static Matcher<Payload> unmarked(Payload marked) {
		return new TypeSafeMatcher<Payload>() {
			@Override
			protected boolean matchesSafely(Payload p) {
				return !p.offersKeySeparation()
						&& Arrays.equals(p.getCommitment(),
						marked.getCommitment())
						&& p.getTransportDescriptors().equals(
						marked.getTransportDescriptors());
			}

			@Override
			public void describeTo(Description description) {
				description.appendText("the payload without its marker");
			}
		};
	}
}
