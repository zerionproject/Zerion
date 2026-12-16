package org.zerionproject.app.channel;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.HybridSignaturePublicKey;
import org.zerionproject.core.api.data.BdfDictionary;
import org.zerionproject.app.api.channel.ChannelDelegationCert;
import org.zerionproject.app.api.channel.ChannelPost;
import org.zerionproject.app.api.channel.ChannelState;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;
import javax.inject.Inject;

@NotNullByDefault
class ChannelPullProtocol {

	private static final java.util.regex.Pattern ONION_V3 =
			java.util.regex.Pattern.compile("^[a-z2-7]{56}(\\.onion)?$");

	private final ChannelCodec codec;
	private final ChannelPullCodec pullCodec;
	private final ChannelHmacChallenge hmacChallenge;
	private final ChannelContentKey contentKey;
	private final ChannelPostValidator validator;
	private final ChannelSignatures signatures;
	private final CryptoComponent crypto;

	@Inject
	ChannelPullProtocol(ChannelCodec codec, ChannelPullCodec pullCodec,
			ChannelHmacChallenge hmacChallenge,
			ChannelContentKey contentKey,
			ChannelPostValidator validator,
			ChannelSignatures signatures,
			CryptoComponent crypto) {
		this.codec = codec;
		this.pullCodec = pullCodec;
		this.hmacChallenge = hmacChallenge;
		this.contentKey = contentKey;
		this.validator = validator;
		this.signatures = signatures;
		this.crypto = crypto;
	}

	byte[] buildBootstrapRequest(byte[] channelId) throws IOException {
		return pullCodec.encodePullRequest(channelId, -1L, null, null);
	}

	byte[] buildPublicRequest(byte[] channelId, long sinceSeqNum)
			throws IOException {
		return pullCodec.encodePullRequest(channelId, sinceSeqNum, null,
				null);
	}

	byte[] buildAuthenticatedRequest(byte[] channelId,
			long sinceSeqNum, byte[] capability, byte[] publisherNonce)
			throws IOException {
		return buildRequest(channelId, sinceSeqNum, capability,
				publisherNonce, null, null);
	}

	byte[] buildRequest(byte[] channelId, long sinceSeqNum,
			@Nullable byte[] capability, @Nullable byte[] nonce,
			@Nullable byte[] reactionsCursor, @Nullable byte[] commentsCursor)
			throws IOException {
		if (capability == null || nonce == null) {
			return pullCodec.encodePullRequest(channelId, sinceSeqNum, null,
					null, reactionsCursor, commentsCursor);
		}
		byte[] legacy = hmacChallenge.respond(capability, nonce, channelId);
		byte[] request = pullCodec.encodePullRequest(channelId, sinceSeqNum,
				legacy, nonce, reactionsCursor, commentsCursor);
		byte[] proof = hmacChallenge.respondV2(capability, nonce, channelId,
				pullCodec.withoutProof(request));
		return pullCodec.withProofV2(request, proof);
	}

	byte[] buildResponseAsPublisher(ChannelState state,
			byte[] publisherEd25519, byte[] publisherMlDsa,
			byte[] manifestSignature, boolean discussionsEnabled,
			List<ChannelPost> postsToSend,
			@Nullable byte[] contentKeyEnvelope,
			List<String> neighbourHints,
			List<org.zerionproject.app.api.channel.ChannelReaction>
					reactions,
			List<org.zerionproject.app.api.channel.ChannelComment>
					comments) throws IOException {
		return buildResponseAsPublisher(state, publisherEd25519,
				publisherMlDsa, manifestSignature, discussionsEnabled,
				postsToSend, contentKeyEnvelope, neighbourHints, reactions,
				comments, null, null);
	}

	byte[] buildResponseAsPublisher(ChannelState state,
			byte[] publisherEd25519, byte[] publisherMlDsa,
			byte[] manifestSignature, boolean discussionsEnabled,
			List<ChannelPost> postsToSend,
			@Nullable byte[] contentKeyEnvelope,
			List<String> neighbourHints,
			List<org.zerionproject.app.api.channel.ChannelReaction>
					reactions,
			List<org.zerionproject.app.api.channel.ChannelComment>
					comments,
			@Nullable ChannelPullCodec.ItemSync reactionsSync,
			@Nullable ChannelPullCodec.ItemSync commentsSync)
			throws IOException {
		return buildResponseAsPublisher(state, publisherEd25519,
				publisherMlDsa, manifestSignature, discussionsEnabled,
				postsToSend, contentKeyEnvelope, neighbourHints, reactions,
				comments, reactionsSync, commentsSync,
				org.zerionproject.app.api.channel.ChannelConstants
						.PROTOCOL_VERSION_DELTAS);
	}

	byte[] buildResponseAsPublisher(ChannelState state,
			byte[] publisherEd25519, byte[] publisherMlDsa,
			byte[] manifestSignature, boolean discussionsEnabled,
			List<ChannelPost> postsToSend,
			@Nullable byte[] contentKeyEnvelope,
			List<String> neighbourHints,
			List<org.zerionproject.app.api.channel.ChannelReaction>
					reactions,
			List<org.zerionproject.app.api.channel.ChannelComment>
					comments,
			@Nullable ChannelPullCodec.ItemSync reactionsSync,
			@Nullable ChannelPullCodec.ItemSync commentsSync, int version)
			throws IOException {
		return buildResponseAsPublisher(state, publisherEd25519,
				publisherMlDsa, manifestSignature, discussionsEnabled,
				postsToSend, contentKeyEnvelope, neighbourHints, reactions,
				comments, reactionsSync, commentsSync, version, null);
	}

	byte[] buildResponseAsPublisher(ChannelState state,
			byte[] publisherEd25519, byte[] publisherMlDsa,
			byte[] manifestSignature, boolean discussionsEnabled,
			List<ChannelPost> postsToSend,
			@Nullable byte[] contentKeyEnvelope,
			List<String> neighbourHints,
			List<org.zerionproject.app.api.channel.ChannelReaction>
					reactions,
			List<org.zerionproject.app.api.channel.ChannelComment>
					comments,
			@Nullable ChannelPullCodec.ItemSync reactionsSync,
			@Nullable ChannelPullCodec.ItemSync commentsSync, int version,
			@Nullable ChannelPullCodec.Discussions discussions)
			throws IOException {
		return buildResponseAsPublisher(state, publisherEd25519,
				publisherMlDsa, manifestSignature, discussionsEnabled,
				postsToSend, contentKeyEnvelope, neighbourHints, reactions,
				comments, reactionsSync, commentsSync, version, discussions,
				null);
	}

	byte[] buildResponseAsPublisher(ChannelState state,
			byte[] publisherEd25519, byte[] publisherMlDsa,
			byte[] manifestSignature, boolean discussionsEnabled,
			List<ChannelPost> postsToSend,
			@Nullable byte[] contentKeyEnvelope,
			List<String> neighbourHints,
			List<org.zerionproject.app.api.channel.ChannelReaction>
					reactions,
			List<org.zerionproject.app.api.channel.ChannelComment>
					comments,
			@Nullable ChannelPullCodec.ItemSync reactionsSync,
			@Nullable ChannelPullCodec.ItemSync commentsSync, int version,
			@Nullable ChannelPullCodec.Discussions discussions,
			@Nullable Integer posting) throws IOException {
		byte[] wireJoinCapability = state.isPublicChannel()
				? state.getJoinCapability() : null;
		BdfDictionary manifestDict = pullCodec.encodeManifest(
				state.getChannelId(), state.getSalt(),
				publisherEd25519, publisherMlDsa, state.getName(),
				state.getDescription(), state.getAvatarHash(),
				state.getCreatedAtHourMs(), state.isPublicChannel(),
				wireJoinCapability, state.getCurrentOnion(),
				state.getManifestSeq(), state.getContentKeyHash(),
				state.getActiveDelegations(),
				state.getRevokedDelegationSeqs(),
				state.getPinnedPostSeq(), state.requiresApproval(),
				discussionsEnabled, manifestSignature);
		return pullCodec.encodePullResponse(manifestDict, postsToSend,
				contentKeyEnvelope, neighbourHints, reactions,
				comments, reactionsSync, commentsSync, version, discussions,
				posting);
	}

	ProcessResult processSubscriberResponse(byte[] responseBytes,
			ChannelState localState, List<ChannelPost> existingPosts,
			@Nullable byte[] capability) {
		ChannelPost last = existingPosts.isEmpty() ? null
				: existingPosts.get(existingPosts.size() - 1);
		return processSubscriberResponse(responseBytes, localState,
				last == null ? null : tipOf(last), capability);
	}

	ProcessResult processSubscriberResponse(byte[] responseBytes,
			ChannelState localState, @Nullable ChannelChainTip tip,
			@Nullable byte[] capability) {
		ChannelPullCodec.PullResponse resp;
		try {
			resp = pullCodec.decodePullResponse(responseBytes,
					localState.getChannelId());
		} catch (IOException e) {
			return ProcessResult.failure("decode failed: "
					+ e.getMessage());
		}

		byte[] envContentKey = null;
		if (resp.contentKeyEnvelope != null && capability != null) {
			try {
				envContentKey = contentKey.unwrapContentKey(capability,
						localState.getChannelId(),
						resp.contentKeyEnvelope);
			} catch (GeneralSecurityException e) {
				return ProcessResult.failure(
						"content key envelope unwrap failed");
			}
			byte[] manifestKeyHash;
			try {
				manifestKeyHash =
						resp.manifest.getOptionalRaw("contentKeyHash");
			} catch (org.zerionproject.core.api.FormatException e) {
				return ProcessResult.failure("manifest malformed");
			}
			if (manifestKeyHash != null && !java.util.Arrays.equals(
					manifestKeyHash,
					contentKey.hashContentKey(envContentKey))) {
				return ProcessResult.failure(
						"content key hash mismatch");
			}
		}

		ChannelState workingState = localState;
		if (envContentKey != null
				&& localState.getContentKey() == null) {
			workingState = withContentKey(localState, envContentKey);
		}

		boolean bound = resp.version >= org.zerionproject.app.api.channel
				.ChannelConstants.PROTOCOL_VERSION_AUTHOR_BINDING;
		boolean postChanges = resp.version >= org.zerionproject.app.api
				.channel.ChannelConstants.PROTOCOL_VERSION_POST_CHANGES;
		if (postChanges && resp.discussions == null) {
			return ProcessResult.failure("discussions missing");
		}
		boolean memberPosts = resp.version >= org.zerionproject.app.api
				.channel.ChannelConstants.PROTOCOL_VERSION_MEMBER_POSTS;
		if (memberPosts && resp.posting == null) {
			return ProcessResult.failure("posting missing");
		}
		byte[] bindings = bound ? ChannelAuthorBinding.digest(crypto,
				resp.reactions, resp.comments) : null;
		byte[] discussions = postChanges && resp.discussions != null
				? codec.discussionsDigest(resp.discussions.enabled,
						resp.discussions.exceptions) : null;
		byte[] posting = memberPosts && resp.posting != null
				? codec.postingDigest(resp.posting) : null;
		ChannelState mergedState = mergeManifestIntoLocal(workingState,
				resp.manifest, envContentKey, bindings, discussions, posting);
		if (mergedState == null) {
			return ProcessResult.failure("manifest merge rejected");
		}
		if (mergedState == workingState
				&& workingState != localState) {
			mergedState = workingState;
		}

		List<ChannelPost> accepted = new ArrayList<>();
		List<ChannelPost> provisional = new ArrayList<>();
		ChannelChainTip prev = tip;
		long lastKnownSeq = tip == null ? -1L : tip.seqNum;
		boolean broke = false;
		for (ChannelPost incoming : resp.newPosts) {
			if (incoming.getSeqNum() <= lastKnownSeq) {
				continue;
			}
			ChannelPostValidator.Result vr = validator.validate(
					mergedState, incoming, prev, provisional.isEmpty());
			if (vr == ChannelPostValidator.Result.OK) {
				for (ChannelPost p : provisional) accepted.add(p.withheld());
				provisional.clear();
				accepted.add(incoming);
				prev = tipOf(incoming);
			} else if (vr == ChannelPostValidator.Result.DELEGATION_REVOKED) {
				for (ChannelPost p : provisional) accepted.add(p.withheld());
				provisional.clear();
				accepted.add(incoming.withheld());
				prev = tipOf(incoming);
			} else if (vr == ChannelPostValidator.Result.DELEGATION_NOT_FOUND
					&& incoming.signedByDelegate()
					&& validator.validateChain(incoming, prev,
					provisional.isEmpty())
					== ChannelPostValidator.Result.OK
					&& ChannelPostValidator.linksTo(incoming, prev)) {
				provisional.add(incoming);
				prev = tipOf(incoming);
			} else {
				broke = true;
				break;
			}
		}
		boolean full = resp.newPosts.size() >= org.zerionproject.app.api
				.channel.ChannelConstants.PULL_BATCH_MAX_POSTS;
		int taken = accepted.size();
		accepted = withProvenErasures(mergedState, accepted, broke || full);
		boolean complete = !broke && !full && provisional.isEmpty()
				&& accepted.size() == taken;

		boolean wireDiscussions;
		try {
			wireDiscussions = resp.manifest.getBoolean(
					"discussionsEnabled", true);
		} catch (FormatException e) {
			wireDiscussions = true;
		}
		ProcessResult result = ProcessResult.success(mergedState, accepted,
				resp.neighbourHints, resp.reactions, resp.comments,
				wireDiscussions);
		result.publisherVersion = resp.version;
		result.boundItems = bound;
		result.reactionsSync = resp.reactionsSync;
		result.commentsSync = resp.commentsSync;
		result.discussions = postChanges ? resp.discussions : null;
		result.posting = memberPosts ? resp.posting : null;
		result.complete = complete;
		try {
			result.manifestOnion = resp.manifest.getString("currentOnion");
		} catch (FormatException e) {
			return ProcessResult.failure("manifest malformed");
		}
		return result;
	}

	@Nullable
	List<ChannelPost> postsOf(byte[] responseBytes, byte[] channelId) {
		try {
			return pullCodec.decodePullResponse(responseBytes, channelId)
					.newPosts;
		} catch (IOException e) {
			return null;
		}
	}

	private ChannelChainTip tipOf(ChannelPost p) {
		return new ChannelChainTip(p.getSeqNum(), codec.canonicalHashOf(p));
	}

	private List<ChannelPost> withProvenErasures(ChannelState s,
			List<ChannelPost> accepted, boolean moreToCome) {
		List<ChannelPost> out = accepted;
		boolean more = moreToCome;
		while (true) {
			int cut = -1;
			for (int i = 0; i < out.size() && cut < 0; i++) {
				ChannelPost p = out.get(i);
				if (p.isErased() && !more && !editedLater(s, p, out, i + 1)) {
					cut = i;
				}
			}
			if (cut < 0) return out;
			out = new ArrayList<>(out.subList(0, cut));
			more = false;
		}
	}

	private boolean editedLater(ChannelState s, ChannelPost target,
			List<ChannelPost> posts, int from) {
		String channelIdHex = ChannelStore.hex(s.getChannelId());
		boolean unreadable = false;
		for (int i = from; i < posts.size(); i++) {
			ChannelPost p = posts.get(i);
			if (!p.carriesOwnerMarks() || p.isErased()) continue;
			String body = openedBody(s, p);
			if (body == null) {
				unreadable = true;
				continue;
			}
			ChannelPostMarkers.Edit edit =
					ChannelPostMarkers.edit(body, channelIdHex);
			if (edit != null && edit.target == target.getSeqNum()
					&& target.isEditableAt(p.getTimestampHourMs())) {
				return true;
			}
		}
		return unreadable;
	}

	@Nullable
	private String openedBody(ChannelState s, ChannelPost p) {
		if (s.isPublicChannel()) return p.getBody();
		byte[] key = s.getContentKey();
		if (key == null) return null;
		try {
			return contentKey.decryptBodyOf(key, p,
					java.util.Base64.getDecoder().decode(p.getBody()));
		} catch (GeneralSecurityException | IllegalArgumentException e) {
			return null;
		}
	}

	@Nullable
	private ChannelState withContentKey(ChannelState s,
			byte[] freshContentKey) {
		return new ChannelState(s.getChannelId(), s.getSalt(),
				s.getPublisherEd25519PubKey(),
				s.getPublisherMlDsaPubKey(), s.getName(),
				s.getDescription(), s.getAvatarHash(),
				s.getCreatedAtHourMs(), s.isPublicChannel(),
				s.getJoinCapability(), s.getCurrentOnion(),
				s.getManifestSeq(), s.weArePublisher(),
				s.getHighestKnownPostSeq(),
				s.getContentKeyHash(),
				freshContentKey,
				s.getActiveDelegations(),
				s.getRevokedDelegationSeqs(),
				s.getNextDelegationSeq(),
				s.getOnionPrivateKey(),
				s.getPinnedPostSeq(),
				s.requiresApproval());
	}

	private ChannelState mergeManifestIntoLocal(ChannelState local,
			BdfDictionary manifest, @Nullable byte[] freshContentKey,
			@Nullable byte[] authorBindings,
			@Nullable byte[] discussionsDigest,
			@Nullable byte[] postingDigest) {
		try {
			byte[] wirePubEd = manifest.getRaw("publisherEd25519");
			byte[] wirePubMl = manifest.getRaw("publisherMlDsa");
			if (!java.util.Arrays.equals(wirePubEd,
					local.getPublisherEd25519PubKey())) {
				return null;
			}
			byte[] localMlDsa = local.getPublisherMlDsaPubKey();
			if (localMlDsa != null && localMlDsa.length > 0
					&& !java.util.Arrays.equals(wirePubMl, localMlDsa)) {
				return null;
			}
			if (!ChannelAuthorBinding.wellFormed(wirePubEd, wirePubMl)) {
				return null;
			}
			byte[] wireSig = manifest.getRaw("signature");
			byte[] wireSalt = manifest.getRaw("salt");
			byte[] wireAvatar = manifest.getOptionalRaw("avatarHash");
			byte[] wireCapRaw = manifest.getOptionalRaw("joinCapability");
			byte[] wireCap = wireCapRaw != null
					? wireCapRaw : local.getJoinCapability();
			String wireName = manifest.getString("name");
			String wireDesc = manifest.getString("description");
			if (!ChannelManifestLimits.fits(wireName, wireDesc)) return null;
			long wireCreatedAt = manifest.getLong("createdAtHourMs");
			boolean wirePublic = manifest.getBoolean("publicChannel");
			String wireOnion = manifest.getString("currentOnion");
			if (!wireOnion.isEmpty() && !ONION_V3.matcher(
					wireOnion.toLowerCase(java.util.Locale.ROOT)).matches()) {
				return null;
			}
			long incomingSeq = manifest.getLong("manifestSeq");
			if (incomingSeq < 0L || incomingSeq
					> org.zerionproject.app.api.channel.ChannelConstants
					.MAX_SEQUENCE_NUMBER) {
				return null;
			}
			byte[] wireChannelId = manifest.getRaw("channelId");
			if (!java.util.Arrays.equals(wireChannelId,
					local.getChannelId())) {
				return null;
			}
			byte[] derivedChannelId = crypto.hash(
					"org.zerionproject/CHANNEL_ID",
					new HybridSignaturePublicKey(wirePubEd, wirePubMl)
							.getEncoded(),
					wireSalt);
			if (!java.util.Arrays.equals(derivedChannelId,
					local.getChannelId())) {
				return null;
			}
			List<ChannelDelegationCert> signedActive = new ArrayList<>();
			List<ChannelDelegationCert> active = new ArrayList<>();
			for (Object o : manifest.getList("activeDelegations",
					new org.zerionproject.core.api.data.BdfList())) {
				if (!(o instanceof BdfDictionary)) continue;
				BdfDictionary cd = (BdfDictionary) o;
				ChannelDelegationCert cert = new ChannelDelegationCert(
						cd.getRaw("channelId"),
						cd.getRaw("delegateeEd25519"),
						cd.getRaw("delegateeMlDsa"),
						cd.getLong("validFromHourMs"),
						cd.getLong("validUntilHourMs"),
						cd.getLong("delegationSeq"),
						cd.getRaw("signature"));
				signedActive.add(cert);
				if (ChannelAuthorBinding.wellFormed(
						cert.getDelegateeEd25519PubKey(),
						cert.getDelegateeMlDsaPubKey())) {
					active.add(cert);
				}
			}
			List<Long> revoked = new ArrayList<>();
			for (Object o : manifest.getList("revokedDelegationSeqs",
					new org.zerionproject.core.api.data.BdfList())) {
				if (o instanceof Long) revoked.add((Long) o);
			}
			byte[] contentKeyHash =
					manifest.getOptionalRaw("contentKeyHash");
			long wirePinnedPostSeq = manifest.getLong("pinnedPostSeq",
					ChannelState.NO_PINNED_POST);
			boolean wireRequiresApproval = manifest.getBoolean(
					"requiresApproval", false);
			boolean wireDiscussionsEnabled = manifest.getBoolean(
					"discussionsEnabled", true);
			byte[] signedInput = codec.manifestSignedInput(
					local.getChannelId(), wireSalt, wirePubEd, wirePubMl,
					wireName, wireDesc, wireAvatar, wireCreatedAt,
					wirePublic, wireCap, wireOnion, incomingSeq,
					contentKeyHash, signedActive, revoked, wirePinnedPostSeq,
					wireRequiresApproval, wireDiscussionsEnabled);
			org.zerionproject.core.api.crypto.HybridSignaturePublicKey
					pub = new org.zerionproject.core.api.crypto
					.HybridSignaturePublicKey(wirePubEd, wirePubMl);
			boolean verified;
			if (authorBindings != null && discussionsDigest != null
					&& postingDigest != null) {
				verified = signatures.verifyMemberPostsManifest(wireSig,
						ChannelCodec.memberPostsManifestSignedInput(
								signedInput, authorBindings,
								discussionsDigest, postingDigest), pub);
			} else if (authorBindings != null && discussionsDigest != null) {
				verified = signatures.verifyPostChangesManifest(wireSig,
						ChannelCodec.postChangesManifestSignedInput(
								signedInput, authorBindings,
								discussionsDigest), pub);
			} else if (authorBindings != null) {
				verified = signatures.verifyBoundManifest(wireSig,
						ChannelCodec.boundManifestSignedInput(signedInput,
								authorBindings), pub);
			} else {
				verified = signatures.verifyManifest(wireSig, signedInput,
						pub);
			}
			if (!verified) return null;
			if (incomingSeq <= local.getManifestSeq()) {
				return local;
			}
			byte[] joinCapRaw = manifest.getOptionalRaw("joinCapability");
			byte[] joinCap = joinCapRaw != null
					? joinCapRaw : local.getJoinCapability();
			List<ChannelDelegationCert> leaving = new ArrayList<>();
			for (ChannelDelegationCert c : local.getActiveDelegations()) {
				boolean still = false;
				for (ChannelDelegationCert a : active) {
					if (a.getDelegationSeq() == c.getDelegationSeq()) {
						still = true;
						break;
					}
				}
				if (!still) leaving.add(c);
			}
			List<ChannelDelegationCert> retired = ChannelState.retire(
					local.getRetiredDelegations(), leaving);
			return new ChannelState(local.getChannelId(),
					manifest.getRaw("salt"),
					manifest.getRaw("publisherEd25519"),
					manifest.getRaw("publisherMlDsa"),
					manifest.getString("name"),
					manifest.getString("description"),
					manifest.getOptionalRaw("avatarHash"),
					manifest.getLong("createdAtHourMs"),
					manifest.getBoolean("publicChannel"),
					joinCap,
					manifest.getString("currentOnion"),
					incomingSeq,
					local.weArePublisher(),
					local.getHighestKnownPostSeq(),
					contentKeyHash,
					freshContentKey != null
							? freshContentKey
							: local.getContentKey(),
					active,
					revoked,
					local.getNextDelegationSeq(),
					local.getOnionPrivateKey(),
					wirePinnedPostSeq,
					wireRequiresApproval,
					retired);
		} catch (FormatException e) {
			return null;
		}
	}

	@NotNullByDefault
	static final class ProcessResult {
		final boolean ok;
		@Nullable
		final ChannelState mergedState;
		final List<ChannelPost> acceptedPosts;
		final List<String> neighbourHints;
		final List<org.zerionproject.app.api.channel.ChannelReaction>
				reactions;
		final List<org.zerionproject.app.api.channel.ChannelComment>
				comments;
		final boolean discussionsEnabled;
		final String error;
		int publisherVersion = 1;
		boolean boundItems;
		@Nullable
		ChannelPullCodec.ItemSync reactionsSync;
		@Nullable
		ChannelPullCodec.ItemSync commentsSync;
		@Nullable
		ChannelPullCodec.Discussions discussions;
		@Nullable
		Integer posting;
		boolean complete;
		String manifestOnion = "";

		private ProcessResult(boolean ok,
				@Nullable ChannelState mergedState,
				List<ChannelPost> acceptedPosts,
				List<String> neighbourHints,
				List<org.zerionproject.app.api.channel.ChannelReaction>
						reactions,
				List<org.zerionproject.app.api.channel.ChannelComment>
						comments,
				boolean discussionsEnabled,
				String error) {
			this.ok = ok;
			this.mergedState = mergedState;
			this.acceptedPosts = acceptedPosts;
			this.neighbourHints = neighbourHints;
			this.reactions = reactions;
			this.comments = comments;
			this.discussionsEnabled = discussionsEnabled;
			this.error = error;
		}

		static ProcessResult success(ChannelState mergedState,
				List<ChannelPost> acceptedPosts,
				List<String> neighbourHints,
				List<org.zerionproject.app.api.channel.ChannelReaction>
						reactions,
				List<org.zerionproject.app.api.channel.ChannelComment>
						comments,
				boolean discussionsEnabled) {
			return new ProcessResult(true, mergedState, acceptedPosts,
					neighbourHints, reactions, comments,
					discussionsEnabled, "");
		}

		static ProcessResult failure(String error) {
			return new ProcessResult(false, null,
					Collections.<ChannelPost>emptyList(),
					Collections.<String>emptyList(),
					Collections.<org.zerionproject.app.api.channel
							.ChannelReaction>emptyList(),
					Collections.<org.zerionproject.app.api.channel
							.ChannelComment>emptyList(),
					true, error);
		}
	}
}
