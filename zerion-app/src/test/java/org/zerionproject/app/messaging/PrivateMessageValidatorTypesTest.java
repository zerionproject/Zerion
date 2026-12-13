package org.zerionproject.app.messaging;

import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.PostQuantumConstants;
import org.zerionproject.core.api.crypto.PublicKey;
import org.zerionproject.core.api.data.BdfDictionary;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.data.BdfReader;
import org.zerionproject.core.api.data.BdfReaderFactory;
import org.zerionproject.core.api.data.MetadataEncoder;
import org.zerionproject.core.api.db.Metadata;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.InvalidMessageException;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageContext;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.test.BrambleMockTestCase;
import org.jmock.Expectations;
import org.junit.Test;

import java.io.InputStream;

import static org.zerionproject.core.test.TestUtils.getClientId;
import static org.zerionproject.core.test.TestUtils.getGroup;
import static org.zerionproject.core.test.TestUtils.getMessage;
import static org.zerionproject.core.test.TestUtils.getRandomBytes;
import static org.zerionproject.core.util.StringUtils.getRandomString;
import static org.zerionproject.app.messaging.MessageTypes.ATTACHMENT_CHUNK;
import static org.zerionproject.app.messaging.MessageTypes.ATTACHMENT_MANIFEST;
import static org.zerionproject.app.messaging.MessageTypes.GROUPTR_INVITE_ACCEPT;
import static org.zerionproject.app.messaging.MessageTypes.GROUPTR_INVITE_DECLINE;
import static org.zerionproject.app.messaging.MessageTypes.GROUPTR_INVITE_OFFER;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_DISSOLVED;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_EPOCH_COMMIT;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_ADDED;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_LEFT;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_LIST_SNAPSHOT;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_REMOVED;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_MEMBER_ROLE_CHANGED;
import static org.zerionproject.app.messaging.MessageTypes.GROUP_POST;
import static org.zerionproject.app.messaging.MessageTypes.LINK_PREVIEW_MESSAGE;
import static org.zerionproject.app.messaging.MessageTypes.MESH_PREKEY_BUNDLE;
import static org.zerionproject.app.messaging.MessageTypes.MESSAGE_REACTION;
import static org.zerionproject.app.messaging.MessageTypes.TYPING_INDICATOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class PrivateMessageValidatorTypesTest extends BrambleMockTestCase {

	private final BdfReaderFactory bdfReaderFactory =
			context.mock(BdfReaderFactory.class);
	private final MetadataEncoder metadataEncoder =
			context.mock(MetadataEncoder.class);
	private final Clock clock = context.mock(Clock.class);
	private final CryptoComponent crypto = context.mock(CryptoComponent.class);
	private final BdfReader reader = context.mock(BdfReader.class);

	private final Group group = getGroup(getClientId(), 123);
	private final Message message = getMessage(group.getId());
	private final long now = message.getTimestamp() + 1000;
	private final byte[] id = getRandomBytes(32);
	private final byte[] key = getRandomBytes(32);
	private final byte[] sig = getRandomBytes(64);

	private final PrivateMessageValidator validator =
			new PrivateMessageValidator(bdfReaderFactory, metadataEncoder,
					clock, crypto);

	@Test
	public void attachmentManifest() throws Exception {
		accept(BdfList.of(ATTACHMENT_MANIFEST, "image/jpeg", 1000L, 2, id,
				BdfList.of(getRandomBytes(32), getRandomBytes(32))), true, 2);
		reject(BdfList.of(ATTACHMENT_MANIFEST, "image/jpeg", 1000L, 2, id,
				BdfList.of(getRandomBytes(32))), true);
		reject(BdfList.of(ATTACHMENT_MANIFEST, "image/jpeg", 0L, 1, id,
				BdfList.of(getRandomBytes(32))), true);
		reject(BdfList.of(ATTACHMENT_MANIFEST, "image/jpeg",
				10L * 1024 * 1024 + 1, 1, id, BdfList.of(getRandomBytes(32))),
				true);
		reject(BdfList.of(ATTACHMENT_MANIFEST, "image/jpeg", 1000L, 101, id,
				BdfList.of(getRandomBytes(32))), true);
		reject(BdfList.of(ATTACHMENT_MANIFEST, "image/jpeg", 1000L, 1,
				getRandomBytes(31), BdfList.of(getRandomBytes(32))), true);
		reject(BdfList.of(ATTACHMENT_MANIFEST, "", 1000L, 1, id,
				BdfList.of(getRandomBytes(32))), true);
		reject(BdfList.of(ATTACHMENT_MANIFEST, "image/jpeg", 1000L, 1, id,
				BdfList.of(getRandomBytes(31))), true);
	}

	@Test
	public void attachmentChunk() throws Exception {
		Message chunk = getMessage(group.getId(), 500);
		accept(chunk, BdfList.of(ATTACHMENT_CHUNK, 3, 500), false, 0);
		reject(chunk, BdfList.of(ATTACHMENT_CHUNK, 3, 499), false);
		reject(chunk, BdfList.of(ATTACHMENT_CHUNK, 100, 500), false);
		reject(chunk, BdfList.of(ATTACHMENT_CHUNK, -1, 500), false);
		reject(chunk, BdfList.of(ATTACHMENT_CHUNK, 0, 0), false);
		reject(chunk, BdfList.of(ATTACHMENT_CHUNK, 0, 512 * 1024 + 1), false);
		reject(chunk, BdfList.of(ATTACHMENT_CHUNK, 0), false);
	}

	@Test
	public void messageReaction() throws Exception {
		accept(BdfList.of(MESSAGE_REACTION, id, "heart"), true, 0);
		accept(BdfList.of(MESSAGE_REACTION, id, "👍"), true, 0);
		reject(BdfList.of(MESSAGE_REACTION, id, "🙃"), true);
		reject(BdfList.of(MESSAGE_REACTION, id, ""), true);
		reject(BdfList.of(MESSAGE_REACTION, getRandomBytes(31), "heart"), true);
		reject(BdfList.of(MESSAGE_REACTION, id), true);
	}

	@Test
	public void typingIndicator() throws Exception {
		accept(BdfList.of(TYPING_INDICATOR, true), true, 0);
		accept(BdfList.of(TYPING_INDICATOR, false), true, 0);
		reject(BdfList.of(TYPING_INDICATOR, true, 1), true);
		reject(BdfList.of(TYPING_INDICATOR, 1), true);
		reject(BdfList.of(TYPING_INDICATOR), true);
	}

	@Test
	public void linkPreview() throws Exception {
		accept(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "https://example.org",
				"title", null), true, 0);
		accept(BdfList.of(LINK_PREVIEW_MESSAGE, null, "https://example.org",
				"title", "description", getRandomBytes(100)), true, 0);
		reject(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "", "title", null),
				true);
		reject(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "https://example.org",
				getRandomString(513), null), true);
		reject(BdfList.of(LINK_PREVIEW_MESSAGE, "text",
				getRandomString(2049), "title", null), true);
		reject(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "https://example.org",
				"title", getRandomString(1025)), true);
		reject(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "https://example.org"),
				true);
	}

	@Test
	public void linkPreviewTextMadeOfFormattingCharactersIsRejected()
			throws Exception {
		reject(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "https://example.org",
				"\u202E\u200B\u2066", null), true);
		reject(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "https://example.org",
				"\u0007\u001B\r", null), true);
		accept(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "https://example.org",
				"title\u202E", "\u202Edescription"), true, 0);
	}

	@Test
	public void displayTextDropsFormattingAndControlCharacters() {
		assertEquals("paypal.com", PrivateMessageValidator.displayText(
				"\u202Epaypal\u200B.com\u2069", false));
		assertEquals("a b", PrivateMessageValidator.displayText(
				"a\tb\u0007", false));
		assertEquals("a b", PrivateMessageValidator.displayText(
				"a\nb", false));
		assertEquals("a\nb\nc", PrivateMessageValidator.displayText(
				"a\nb\u2028c", true));
		assertEquals("Z\u00FCrich \u65E5\u672C \u0440\u0430",
				PrivateMessageValidator.displayText(
						" Z\u00FCrich \u65E5\u672C \u0440\u0430 ", false));
		assertEquals("", PrivateMessageValidator.displayText(
				"\u00AD\uFEFF\u061C", false));
	}

	@Test
	public void linkPreviewAcceptsOnlyWebSchemes() throws Exception {
		accept(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "http://example.org/a",
				"title", null), true, 0);
		accept(BdfList.of(LINK_PREVIEW_MESSAGE, "text", "HTTPS://Example.org",
				"title", null), true, 0);
		String[] bad = {"tel:+15551234", "sms:+15551234",
				"market://details?id=x", "content://x/y", "file:///sdcard/x",
				"intent://x#Intent;scheme=http;end", "javascript:alert(1)",
				"zerion://channel/abc", "https://", "http:example.org",
				" https://example.org", "httpsx://example.org",
				"https://exa\u202Emple.org", "https://example.org/a b",
				"https://\u0440\u0430ypal.com", "https://example.org/\t",
				"https://example.org/\u00E9"};
		for (String url : bad) {
			reject(BdfList.of(LINK_PREVIEW_MESSAGE, "text", url, "title",
					null), true);
		}
	}

	@Test
	public void meshPrekeyBundle() throws Exception {
		accept(BdfList.of(MESH_PREKEY_BUNDLE, getRandomBytes(100)), true, 0);
		reject(BdfList.of(MESH_PREKEY_BUNDLE), true);
		reject(BdfList.of(MESH_PREKEY_BUNDLE, "not raw"), true);
		reject(BdfList.of(MESH_PREKEY_BUNDLE, getRandomBytes(1), 2), true);
	}

	@Test
	public void meshLinkKeys() throws Exception {
		accept(BdfList.of(MessageTypes.MESH_LINK_KEYS, getRandomBytes(32),
				getRandomBytes(32)), true, 0);
		reject(BdfList.of(MessageTypes.MESH_LINK_KEYS, getRandomBytes(32)),
				true);
		reject(BdfList.of(MessageTypes.MESH_LINK_KEYS, getRandomBytes(31),
				getRandomBytes(32)), true);
		reject(BdfList.of(MessageTypes.MESH_LINK_KEYS, getRandomBytes(32),
				getRandomBytes(33)), true);
		reject(BdfList.of(MessageTypes.MESH_LINK_KEYS, "not raw",
				getRandomBytes(32)), true);
		reject(BdfList.of(MessageTypes.MESH_LINK_KEYS, getRandomBytes(32),
				getRandomBytes(32), 1), true);
	}

	@Test
	public void groupPost() throws Exception {
		allowHash();
		allowSignature(true);
		accept(BdfList.of(GROUP_POST, id, 5L, key, "name", getRandomBytes(10),
				sig), true, 0);
		accept(BdfList.of(GROUP_POST, id, 5L, key, "name", getRandomBytes(10),
				sig, 60_000L), true, 0);
		reject(BdfList.of(GROUP_POST, id, 0x1_0000_0000L, key, "name",
				getRandomBytes(10), sig), true);
		reject(BdfList.of(GROUP_POST, id, -1L, key, "name", getRandomBytes(10),
				sig), true);
		reject(BdfList.of(GROUP_POST, id, 5L, key, "name", new byte[0], sig),
				true);
		reject(BdfList.of(GROUP_POST, id, 5L, getRandomBytes(31), "name",
				getRandomBytes(10), sig), true);
		reject(BdfList.of(GROUP_POST, id, 5L, key, getRandomString(257),
				getRandomBytes(10), sig), true);
		reject(BdfList.of(GROUP_POST, id, 5L, key, "name", getRandomBytes(10),
				new byte[0]), true);
	}

	@Test
	public void groupPostWithAFailingSignatureIsRejected() throws Exception {
		allowHash();
		allowSignature(false);
		reject(BdfList.of(GROUP_POST, id, 5L, key, "name", getRandomBytes(10),
				sig), true);
	}

	@Test
	public void groupPostDelete() throws Exception {
		byte[] hybrid = getRandomBytes(PostQuantumConstants
				.HYBRID_SIGNATURE_BYTES);
		accept(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(32), now, hybrid), true, 0);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(32), now), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(32), now, hybrid, 1L), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, getRandomBytes(31),
				5L, key, getRandomBytes(32), now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, -1L, key,
				getRandomBytes(32), now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 0x1_0000_0000L,
				key, getRandomBytes(32), now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L,
				getRandomBytes(33), getRandomBytes(32), now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(31), now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(32), "now", hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(32), now, sig), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(32), now, getRandomBytes(PostQuantumConstants
						.HYBRID_SIGNATURE_BYTES + 1)), true);
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(32), now, "signature"), true);
	}

	@Test
	public void messagePin() throws Exception {
		assertEquals(15, MessageTypes.MESSAGE_PIN);
		accept(BdfList.of(MessageTypes.MESSAGE_PIN, id), true, 0);
		accept(BdfList.of(MessageTypes.MESSAGE_PIN, BdfDictionary.NULL_VALUE),
				true, 0);
		reject(BdfList.of(MessageTypes.MESSAGE_PIN), true);
		reject(BdfList.of(MessageTypes.MESSAGE_PIN, id, 1L), true);
		reject(BdfList.of(MessageTypes.MESSAGE_PIN, getRandomBytes(31)), true);
		reject(BdfList.of(MessageTypes.MESSAGE_PIN, getRandomBytes(33)), true);
		reject(BdfList.of(MessageTypes.MESSAGE_PIN, "id"), true);
		reject(BdfList.of(MessageTypes.MESSAGE_PIN, 7L), true);
	}

	@Test
	public void messagePinMustEndTheMessage() throws Exception {
		context.checking(new Expectations() {{
			oneOf(reader).eof();
			will(returnValue(false));
		}});
		reject(BdfList.of(MessageTypes.MESSAGE_PIN, id), false);
	}

	@Test
	public void groupPin() throws Exception {
		assertEquals(59, MessageTypes.GROUP_PIN);
		byte[] hybrid = getRandomBytes(PostQuantumConstants
				.HYBRID_SIGNATURE_BYTES);
		accept(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now,
				hybrid), true, 0);
		accept(BdfList.of(MessageTypes.GROUP_PIN, id, BdfDictionary.NULL_VALUE,
				now, hybrid), true, 0);
		accept(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now,
				sig), true, 0);
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now),
				true);
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now,
				hybrid, 1L), true);
		reject(BdfList.of(MessageTypes.GROUP_PIN, getRandomBytes(31),
				getRandomBytes(32), now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(31), now,
				hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, "post", now, hybrid),
				true);
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32),
				"now", hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now,
				new byte[0]), true);
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now,
				getRandomBytes(4097)), true);
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now,
				"signature"), true);
	}

	@Test
	public void groupRelayRequest() throws Exception {
		assertEquals(60, MessageTypes.GROUP_RELAY_REQUEST);
		byte[] hybrid = getRandomBytes(PostQuantumConstants
				.HYBRID_SIGNATURE_BYTES);
		BdfList delete = BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L,
				key, getRandomBytes(32), now, hybrid);
		BdfList members = BdfList.of(getRandomBytes(32), getRandomBytes(32));
		accept(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members,
				delete), true, 0);
		accept(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id,
				BdfList.of(getRandomBytes(32)), delete), true, 0);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members),
				true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members,
				delete, 1L), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, getRandomBytes(31),
				members, delete), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, new BdfList(),
				delete), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id,
				BdfList.of(getRandomBytes(31)), delete), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id,
				BdfList.of("member"), delete), true);
		BdfList tooMany = new BdfList();
		for (int i = 0; i < 257; i++) tooMany.add(getRandomBytes(32));
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, tooMany,
				delete), true);
		byte[] twice = getRandomBytes(32);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id,
				BdfList.of(twice, getRandomBytes(32), twice), delete), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members,
				BdfList.of(MessageTypes.GROUP_POST_DELETE, getRandomBytes(32),
						5L, key, getRandomBytes(32), now, hybrid)), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members,
				BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
						getRandomBytes(32), now, sig)), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members,
				BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now,
						hybrid)), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members,
				BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members,
						delete)), true);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id, members,
				"record"), true);
	}

	@Test
	public void groupRelayRequestCarryingAPost() throws Exception {
		allowHash();
		allowSignature(true);
		BdfList post = BdfList.of(GROUP_POST, id, 5L, key, "Name",
				getRandomBytes(10), getRandomBytes(PostQuantumConstants
						.HYBRID_SIGNATURE_BYTES));
		accept(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id,
				BdfList.of(getRandomBytes(32)), post), true, 0);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id,
				BdfList.of(getRandomBytes(32)),
				BdfList.of(GROUP_POST, getRandomBytes(32), 5L, key, "Name",
						getRandomBytes(10), getRandomBytes(PostQuantumConstants
								.HYBRID_SIGNATURE_BYTES))), true);
	}

	@Test
	public void groupRelayRequestWithAPostWhoseSignatureFails()
			throws Exception {
		allowHash();
		allowSignature(false);
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id,
				BdfList.of(getRandomBytes(32)),
				BdfList.of(GROUP_POST, id, 5L, key, "Name", getRandomBytes(10),
						getRandomBytes(PostQuantumConstants
								.HYBRID_SIGNATURE_BYTES))), true);
	}

	@Test
	public void groupRelayRequestMustEndTheMessage() throws Exception {
		context.checking(new Expectations() {{
			oneOf(reader).eof();
			will(returnValue(false));
		}});
		reject(BdfList.of(MessageTypes.GROUP_RELAY_REQUEST, id,
				BdfList.of(getRandomBytes(32)),
				BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
						getRandomBytes(32), now, getRandomBytes(
								PostQuantumConstants.HYBRID_SIGNATURE_BYTES))),
				false);
	}

	@Test
	public void groupMemberKeys() throws Exception {
		assertEquals(61, MessageTypes.GROUP_MEMBER_KEYS);
		byte[] mlDsa = getRandomBytes(PostQuantumConstants
				.ML_DSA_65_PUBLIC_KEY_BYTES);
		byte[] hybrid = getRandomBytes(PostQuantumConstants
				.HYBRID_SIGNATURE_BYTES);
		accept(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key, mlDsa, now,
				hybrid), true, 0);
		accept(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key, mlDsa, now,
				sig), true, 0);
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key, mlDsa, now),
				true);
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key, mlDsa, now,
				hybrid, 1L), true);
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, getRandomBytes(31),
				key, mlDsa, now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id,
				getRandomBytes(31), mlDsa, now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key,
				getRandomBytes(PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES
						- 1), now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key, mlDsa,
				"now", hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key, mlDsa, now,
				new byte[0]), true);
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key, mlDsa, now,
				getRandomBytes(4097)), true);
	}

	@Test
	public void groupAdminRequestToRemoveAMember() throws Exception {
		assertEquals(62, MessageTypes.GROUP_ADMIN_REQUEST);
		byte[] hybrid = getRandomBytes(PostQuantumConstants
				.HYBRID_SIGNATURE_BYTES);
		accept(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key, 0L,
				now, hybrid), true, 0);
		accept(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key,
				0xFFFFFFFFL, now, sig), true, 0);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key, 3L,
				now), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key, 3L,
				now, hybrid, 1L), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST,
				getRandomBytes(31), 1L, key, 3L, now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L,
				getRandomBytes(31), 3L, now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key, -1L,
				now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key,
				0x100000000L, now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key, 3L,
				"now", hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key, 3L,
				now, new byte[0]), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key, 3L,
				now, getRandomBytes(4097)), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, 60_000L,
				3L, now, hybrid), true);
	}

	@Test
	public void groupAdminRequestToSetTheTimer() throws Exception {
		byte[] hybrid = getRandomBytes(PostQuantumConstants
				.HYBRID_SIGNATURE_BYTES);
		accept(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L, 0L, 0L,
				now, hybrid), true, 0);
		accept(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L, 60_000L,
				now, now, hybrid), true, 0);
		accept(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L,
				31_536_000_000L, now, now, sig), true, 0);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L, 59_999L,
				now, now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L,
				31_536_000_001L, now, now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L, -1L, now,
				now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L, 60_000L,
				-1L, now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L, key, now,
				now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 2L, 60_000L,
				now, now, new byte[0]), true);
	}

	@Test
	public void groupAdminRequestKnowsOnlyTwoActions() throws Exception {
		byte[] hybrid = getRandomBytes(PostQuantumConstants
				.HYBRID_SIGNATURE_BYTES);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 0L, key, 0L,
				now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 3L, key, 0L,
				now, hybrid), true);
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, "1", key, 0L,
				now, hybrid), true);
	}

	@Test
	public void groupAdminRequestMustEndTheMessage() throws Exception {
		context.checking(new Expectations() {{
			oneOf(reader).eof();
			will(returnValue(false));
		}});
		reject(BdfList.of(MessageTypes.GROUP_ADMIN_REQUEST, id, 1L, key, 0L,
				now, sig), false);
	}

	@Test
	public void groupMemberKeysMustEndTheMessage() throws Exception {
		context.checking(new Expectations() {{
			oneOf(reader).eof();
			will(returnValue(false));
		}});
		reject(BdfList.of(MessageTypes.GROUP_MEMBER_KEYS, id, key,
				getRandomBytes(PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES),
				now, sig), false);
	}

	@Test
	public void groupPinMustEndTheMessage() throws Exception {
		context.checking(new Expectations() {{
			oneOf(reader).eof();
			will(returnValue(false));
		}});
		reject(BdfList.of(MessageTypes.GROUP_PIN, id, getRandomBytes(32), now,
				sig), false);
	}

	@Test
	public void groupPostDeleteMustEndTheMessage() throws Exception {
		context.checking(new Expectations() {{
			oneOf(reader).eof();
			will(returnValue(false));
		}});
		reject(BdfList.of(MessageTypes.GROUP_POST_DELETE, id, 5L, key,
				getRandomBytes(32), now, getRandomBytes(PostQuantumConstants
						.HYBRID_SIGNATURE_BYTES)), false);
	}

	@Test
	public void groupMemberAdded() throws Exception {
		accept(BdfList.of(GROUP_MEMBER_ADDED, id, key, "bob", 1L, now, sig),
				true, 0);
		reject(BdfList.of(GROUP_MEMBER_ADDED, id, key, "", 1L, now, sig), true);
		reject(BdfList.of(GROUP_MEMBER_ADDED, id, key, getRandomString(257),
				1L, now, sig), true);
		reject(BdfList.of(GROUP_MEMBER_ADDED, id, key, "bob", 0x1_0000_0000L,
				now, sig), true);
		reject(BdfList.of(GROUP_MEMBER_ADDED, id, getRandomBytes(33), "bob",
				1L, now, sig), true);
		reject(BdfList.of(GROUP_MEMBER_ADDED, id, key, "bob", 1L, now), true);
	}

	@Test
	public void groupMemberRemoved() throws Exception {
		accept(BdfList.of(GROUP_MEMBER_REMOVED, id, key, 1L, 2L, now, sig),
				true, 0);
		reject(BdfList.of(GROUP_MEMBER_REMOVED, id, key, 1L, 3L, now, sig),
				true);
		reject(BdfList.of(GROUP_MEMBER_REMOVED, id, key, 2L, 1L, now, sig),
				true);
		reject(BdfList.of(GROUP_MEMBER_REMOVED, id, key, -1L, 0L, now, sig),
				true);
		reject(BdfList.of(GROUP_MEMBER_REMOVED, id, key, 1L, 2L, now,
				getRandomBytes(4097)), true);
	}

	@Test
	public void groupMemberLeft() throws Exception {
		allowSignature(true);
		accept(BdfList.of(GROUP_MEMBER_LEFT, id, key, 1L, now, sig), true, 0);
		reject(BdfList.of(GROUP_MEMBER_LEFT, id, key, 0x1_0000_0000L, now,
				sig), true);
		reject(BdfList.of(GROUP_MEMBER_LEFT, id, key, 1L, now), true);
	}

	@Test
	public void groupMemberLeftWithAFailingSignatureIsRejected()
			throws Exception {
		allowSignature(false);
		reject(BdfList.of(GROUP_MEMBER_LEFT, id, key, 1L, now, sig), true);
	}

	@Test
	public void groupDissolved() throws Exception {
		accept(BdfList.of(GROUP_DISSOLVED, id, 1L, now, sig), true, 0);
		reject(BdfList.of(GROUP_DISSOLVED, id, 1L, now), true);
		reject(BdfList.of(GROUP_DISSOLVED, id, -1L, now, sig), true);
		reject(BdfList.of(GROUP_DISSOLVED, getRandomBytes(31), 1L, now, sig),
				true);
	}

	@Test
	public void groupEpochCommit() throws Exception {
		allowHash();
		accept(BdfList.of(GROUP_EPOCH_COMMIT, id, 1L, 2L, getRandomBytes(32),
				sig), true, 0);
		reject(BdfList.of(GROUP_EPOCH_COMMIT, id, 1L, 1L, getRandomBytes(32),
				sig), true);
		reject(BdfList.of(GROUP_EPOCH_COMMIT, id, 1L, 2L, new byte[0], sig),
				true);
		reject(BdfList.of(GROUP_EPOCH_COMMIT, id, 1L, 2L,
				getRandomBytes(4097), sig), true);
		reject(BdfList.of(GROUP_EPOCH_COMMIT, id, 1L, 2L, getRandomBytes(32)),
				true);
	}

	@Test
	public void groupRoleChanged() throws Exception {
		accept(BdfList.of(GROUP_MEMBER_ROLE_CHANGED, id, key, 2L, 1L, now,
				sig), true, 0);
		reject(BdfList.of(GROUP_MEMBER_ROLE_CHANGED, id, key, 3L, 1L, now,
				sig), true);
		reject(BdfList.of(GROUP_MEMBER_ROLE_CHANGED, id, key, -1L, 1L, now,
				sig), true);
		reject(BdfList.of(GROUP_MEMBER_ROLE_CHANGED, id, key, 1L,
				0x1_0000_0000L, now, sig), true);
	}

	@Test
	public void groupMemberListSnapshot() throws Exception {
		allowHash();
		accept(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				BdfList.of(member(0L), member(2L)), sig), true, 0);
		accept(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				new BdfList(), sig), true, 0);
		reject(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				BdfList.of(member(3L)), sig), true);
		reject(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				BdfList.of(BdfList.of(key, "a", 1L, 1L)), sig), true);
		reject(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				BdfList.of(BdfList.of(getRandomBytes(31), "a", 1L, 1L, 0L)),
				sig), true);
		reject(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				BdfList.of(BdfList.of(key, "a", -1L, 1L, 0L)), sig), true);
		BdfList tooMany = new BdfList();
		for (int i = 0; i < 257; i++) tooMany.add(member(0L));
		reject(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now, tooMany,
				sig), true);
	}

	@Test
	public void grouptrInvites() throws Exception {
		accept(BdfList.of(GROUPTR_INVITE_OFFER, id, "Group", getRandomBytes(32),
				"creator", key, now, sig), true, 0);
		reject(BdfList.of(GROUPTR_INVITE_OFFER, id, getRandomString(101),
				getRandomBytes(32), "creator", key, now, sig), true);
		reject(BdfList.of(GROUPTR_INVITE_OFFER, id, "Group", getRandomBytes(31),
				"creator", key, now, sig), true);
		reject(BdfList.of(GROUPTR_INVITE_OFFER, id, "Group", getRandomBytes(32),
				"", key, now, sig), true);
		accept(BdfList.of(GROUPTR_INVITE_ACCEPT, id, now, sig), true, 0);
		accept(BdfList.of(GROUPTR_INVITE_DECLINE, id, now, sig), true, 0);
		reject(BdfList.of(GROUPTR_INVITE_ACCEPT, id, now), true);
		reject(BdfList.of(GROUPTR_INVITE_DECLINE, id, now, new byte[0]), true);
	}

	@Test
	public void groupKeyBindingsAndProbes() throws Exception {
		BdfList binding = binding();
		accept(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id, binding), true,
				0);
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id), true);
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, getRandomBytes(31),
				binding), true);
		BdfList shortKey = binding();
		shortKey.set(0, getRandomBytes(31));
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id, shortKey), true);
		BdfList badMlDsa = binding();
		badMlDsa.set(1, getRandomBytes(32));
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id, badMlDsa), true);
		BdfList shortSig = binding();
		shortSig.set(4, sig);
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id, shortSig), true);
		BdfList negative = binding();
		negative.set(2, -1L);
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id, negative), true);
		BdfList unsigned = binding();
		unsigned.set(3, new byte[0]);
		accept(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id, unsigned), true,
				0);
		accept(BdfList.of(GROUPTR_INVITE_ACCEPT, id, now, sig, unsigned),
				true, 0);
		BdfList oneByte = binding();
		oneByte.set(3, new byte[1]);
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id, oneByte), true);
		BdfList shortIdentitySig = binding();
		shortIdentitySig.set(3, getRandomBytes(
				PostQuantumConstants.HYBRID_SIGNATURE_BYTES - 1));
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id,
				shortIdentitySig), true);
		BdfList unsignedGroupSig = binding();
		unsignedGroupSig.set(4, new byte[0]);
		reject(BdfList.of(MessageTypes.GROUP_KEY_BINDING, id,
				unsignedGroupSig), true);
		accept(BdfList.of(MessageTypes.GROUP_KEY_PROBE, BdfList.of(BdfList.of(
				getRandomBytes(32), getRandomBytes(32), getRandomBytes(
						SEALED - PostQuantumConstants.HYBRID_SIGNATURE_BYTES)))),
				true, 0);
		reject(BdfList.of(MessageTypes.GROUP_KEY_PROBE, BdfList.of(BdfList.of(
				getRandomBytes(32), getRandomBytes(32), getRandomBytes(SEALED
						- PostQuantumConstants.HYBRID_SIGNATURE_BYTES - 1)))),
				true);
		accept(BdfList.of(MessageTypes.GROUP_KEY_PROBE,
				BdfList.of(probeEntry())), true, 0);
		BdfList full = new BdfList();
		for (int i = 0; i < 16; i++) full.add(probeEntry());
		accept(BdfList.of(MessageTypes.GROUP_KEY_PROBE, full), true, 0);
		BdfList tooMany = new BdfList(full);
		tooMany.add(probeEntry());
		reject(BdfList.of(MessageTypes.GROUP_KEY_PROBE, tooMany), true);
		reject(BdfList.of(MessageTypes.GROUP_KEY_PROBE, new BdfList()), true);
		reject(BdfList.of(MessageTypes.GROUP_KEY_PROBE, BdfList.of(BdfList.of(
				getRandomBytes(31), getRandomBytes(32), sealed()))), true);
		reject(BdfList.of(MessageTypes.GROUP_KEY_PROBE, BdfList.of(BdfList.of(
				getRandomBytes(32), getRandomBytes(32), binding()))), true);
		reject(BdfList.of(MessageTypes.GROUP_KEY_PROBE, BdfList.of(BdfList.of(
				getRandomBytes(32), getRandomBytes(32),
				getRandomBytes(SEALED - 1)))), true);
		reject(BdfList.of(MessageTypes.GROUP_KEY_PROBE, BdfList.of(BdfList.of(
				getRandomBytes(32), getRandomBytes(32)))), true);
		reject(BdfList.of(MessageTypes.GROUP_KEY_PROBE, getRandomBytes(32),
				getRandomBytes(32)), true);
	}

	private static final int SEALED = 32
			+ PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES + 8
			+ 2 * PostQuantumConstants.HYBRID_SIGNATURE_BYTES + 16;

	private byte[] sealed() {
		return getRandomBytes(SEALED);
	}

	private BdfList probeEntry() {
		return BdfList.of(getRandomBytes(32), getRandomBytes(32), sealed());
	}

	@Test
	public void snapshotsMayCarryTheGroupSecret() throws Exception {
		allowHash();
		BdfList secret = BdfList.of(2L, getRandomBytes(32),
				BdfList.of(getRandomBytes(33)),
				getRandomBytes(PostQuantumConstants.HYBRID_SIGNATURE_BYTES));
		accept(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				BdfList.of(member(0L)), sig, secret), true, 0);
		BdfList shortSecret = BdfList.of(2L, getRandomBytes(31),
				new BdfList(),
				getRandomBytes(PostQuantumConstants.HYBRID_SIGNATURE_BYTES));
		reject(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				BdfList.of(member(0L)), sig, shortSecret), true);
		BdfList badDeparted = BdfList.of(2L, getRandomBytes(32),
				BdfList.of(getRandomBytes(32)),
				getRandomBytes(PostQuantumConstants.HYBRID_SIGNATURE_BYTES));
		reject(BdfList.of(GROUP_MEMBER_LIST_SNAPSHOT, id, 1L, now,
				BdfList.of(member(0L)), sig, badDeparted), true);
	}

	@Test
	public void invitationsMayCarryABindingAfterTheirFields()
			throws Exception {
		accept(BdfList.of(GROUPTR_INVITE_OFFER, id, "Group", getRandomBytes(32),
				"creator", key, now, sig, binding()), true, 0);
		reject(BdfList.of(GROUPTR_INVITE_OFFER, id, "Group", getRandomBytes(32),
				"creator", key, now, sig, BdfList.of(key)), true);
		accept(BdfList.of(GROUPTR_INVITE_ACCEPT, id, now, sig, binding()),
				true, 0);
		reject(BdfList.of(GROUPTR_INVITE_DECLINE, id, now, sig, binding()),
				true);
		accept(BdfList.of(MessageTypes.GROUPTR_INVITE_ACCEPT_INCOGNITO, id,
				now, "Amber Falcon 27", sig, binding()), true, 0);
		reject(BdfList.of(GROUPTR_INVITE_ACCEPT, id, now, sig, binding(),
				binding()), true);
	}

	private BdfList binding() {
		return BdfList.of(getRandomBytes(32),
				getRandomBytes(PostQuantumConstants.ML_DSA_65_PUBLIC_KEY_BYTES),
				now, getRandomBytes(PostQuantumConstants.HYBRID_SIGNATURE_BYTES),
				getRandomBytes(PostQuantumConstants.HYBRID_SIGNATURE_BYTES));
	}

	@Test
	public void unknownAndReservedTypesAreRejected() throws Exception {
		reject(BdfList.of(39, id), false);
		reject(BdfList.of(40, id), false);
		reject(BdfList.of(63, id), false);
		reject(BdfList.of(99, id), false);
		reject(BdfList.of(-1, id), false);
	}

	private BdfList member(long role) {
		return BdfList.of(getRandomBytes(32), "name", 1L, 1L, role);
	}

	private void accept(BdfList body, boolean eof, int dependencies)
			throws Exception {
		accept(message, body, eof, dependencies);
	}

	private void accept(Message m, BdfList body, boolean eof,
			int dependencies) throws Exception {
		expectValidation(body, eof);
		context.checking(new Expectations() {{
			oneOf(metadataEncoder).encode(with(any(BdfDictionary.class)));
			will(returnValue(new Metadata()));
		}});
		MessageContext result = validator.validateMessage(m, group);
		assertEquals(dependencies, result.getDependencies().size());
	}

	private void reject(BdfList body, boolean eof) throws Exception {
		reject(message, body, eof);
	}

	private void reject(Message m, BdfList body, boolean eof)
			throws Exception {
		expectValidation(body, eof);
		try {
			validator.validateMessage(m, group);
			fail("accepted " + body);
		} catch (InvalidMessageException expected) {
		}
	}

	private void expectValidation(BdfList body, boolean eof)
			throws Exception {
		context.checking(new Expectations() {{
			oneOf(clock).currentTimeMillis();
			will(returnValue(now));
			oneOf(bdfReaderFactory).createReader(with(any(InputStream.class)),
					with(any(int.class)), with(any(int.class)),
					with(any(boolean.class)));
			will(returnValue(reader));
			oneOf(reader).readList();
			will(returnValue(body));
			if (eof) {
				allowing(reader).eof();
				will(returnValue(true));
			}
		}});
	}

	private void allowHash() {
		context.checking(new Expectations() {{
			allowing(crypto).hash(with(any(String.class)),
					with(any(byte[][].class)));
			will(returnValue(getRandomBytes(32)));
		}});
	}

	private void allowSignature(boolean valid) throws Exception {
		context.checking(new Expectations() {{
			allowing(crypto).verifySignature(with(any(byte[].class)),
					with(any(String.class)), with(any(byte[].class)),
					with(any(PublicKey.class)));
			will(returnValue(valid));
		}});
	}
}
