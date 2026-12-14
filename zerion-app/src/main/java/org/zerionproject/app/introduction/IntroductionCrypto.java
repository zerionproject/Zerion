package org.zerionproject.app.introduction;

import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.PrivateKey;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.identity.Author;
import org.zerionproject.core.api.identity.AuthorId;
import org.zerionproject.core.api.identity.LocalAuthor;
import org.zerionproject.app.api.client.SessionId;

import java.security.GeneralSecurityException;

import javax.annotation.Nullable;

interface IntroductionCrypto {

	SessionId getSessionId(Author introducer, Author local, Author remote);

	boolean isAlice(AuthorId local, AuthorId remote);

	KeyPair generateAgreementKeyPair();

	byte[][] generateMlKemEphemeralKeyPair();

	byte[][] encapsulateMlKem(byte[] peerMlKemPub)
			throws GeneralSecurityException;

	boolean isValidMlKemPublicKey(byte[] peerMlKemPub);

	byte[] decapsulateMlKem(byte[] localMlKemPriv, byte[] ciphertext);

	SeparatedAuthKeys deriveSeparatedAuthKeys(IntroduceeSession s,
			byte[] kemSecret, boolean alice) throws GeneralSecurityException;

	SeparatedSessionKeys deriveSeparatedSessionKeys(IntroduceeSession s,
			byte[] aliceKemSecret, byte[] bobKemSecret)
			throws GeneralSecurityException;

	byte[] authMac(SecretKey macKey, IntroduceeSession s,
			AuthorId localAuthorId);

	void verifyAuthMacWithKey(byte[] mac, IntroduceeSession s,
			AuthorId localAuthorId, SecretKey peerMacKey)
			throws GeneralSecurityException;

	byte[] sign(SecretKey macKey, PrivateKey privateKey,
			@Nullable byte[] localMlDsaPriv,
			@Nullable byte[] remoteMlDsaPub)
			throws GeneralSecurityException;

	void verifySignatureWithKey(byte[] signature, IntroduceeSession s,
			SecretKey peerMacKey) throws GeneralSecurityException;

	byte[] activateMac(IntroduceeSession s);

	void verifyActivateMac(byte[] mac, IntroduceeSession s)
			throws GeneralSecurityException;

}
