package org.zerionproject.app.grouptr;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.client.ClientHelper;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.PrivateKey;
import org.zerionproject.core.api.data.BdfDictionary;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.api.identity.LocalAuthor;
import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.zerionproject.core.api.lifecycle.LifecycleManager.OpenDatabaseHook;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.UserMessageMarker;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.api.system.TaskScheduler;
import org.zerionproject.core.util.ByteUtils;
import org.zerionproject.app.api.grouptr.GroupTrAdminAction;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;
import org.zerionproject.app.api.grouptr.GroupTrBody;
import org.zerionproject.app.api.grouptr.GroupTrIncognitoNames;
import org.zerionproject.app.api.grouptr.GroupTrLimits;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrMeshSink;
import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.GroupTrPendingInvite;
import org.zerionproject.app.api.grouptr.GroupTrPost;
import org.zerionproject.app.api.grouptr.GroupTrPostSummary;
import org.zerionproject.app.api.grouptr.GroupTrSentInvite;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.app.api.grouptr.MemberRole;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.event.GroupMemberListSnapshotEvent;
import org.zerionproject.app.api.messaging.event.GroupMembershipChangedEvent;
import org.zerionproject.app.api.messaging.event.GroupPostDeleteReceivedEvent;
import org.zerionproject.app.api.messaging.event.GroupPostReceivedEvent;
import org.zerionproject.app.messaging.MessageTypes;
import org.zerionproject.core.api.contact.ContactId;
import org.briarproject.nullsafety.NotNullByDefault;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import javax.annotation.Nullable;
import javax.annotation.concurrent.ThreadSafe;
import javax.inject.Inject;

import static org.zerionproject.app.grouptr.GroupTrPostCache.MAX_CACHED_POSTS_PER_GROUP;
import static org.zerionproject.app.grouptr.GroupTrPostCache.bodyLength;
import static org.zerionproject.app.grouptr.GroupTrPostCache.capCache;
import static org.zerionproject.app.grouptr.GroupTrPostCache.isSamePost;
import static org.zerionproject.app.grouptr.GroupTrPostCache.keepWithinGroupBounds;
import static org.zerionproject.app.grouptr.GroupTrPostCache.senderId;
import static org.zerionproject.core.util.StringUtils.fromHexString;
import static org.zerionproject.core.util.StringUtils.toHexString;
import static org.zerionproject.app.grouptr.GroupTrConstants.CLIENT_ID;
import static org.zerionproject.app.grouptr.GroupTrConstants.FORMAT_VERSION;
import static org.zerionproject.app.grouptr.GroupTrConstants.GROUP_ID_LABEL;
import static org.zerionproject.app.grouptr.GroupTrConstants.GROUP_SALT_LENGTH;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUP_PIN;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUP_MEMBER_KEYS;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUP_POST_DELETE;
import static org.zerionproject.app.grouptr.GroupTrConstants.GROUP_MEMBER_KEYS_DOMAIN;
import static org.zerionproject.app.grouptr.GroupTrConstants.GROUP_MEMBER_KEYS_ML_DSA_LABEL;
import static org.zerionproject.app.grouptr.GroupTrConstants.GROUP_RELAY_SEEN_LABEL;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_PINNED_POST_ID;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_PINNED_TIMESTAMP;
import static org.zerionproject.app.grouptr.GroupTrConstants.KEYED_FORMAT_VERSION;
import static org.zerionproject.app.grouptr.GroupTrConstants.MAJOR_VERSION;
import static org.zerionproject.app.grouptr.GroupTrConstants.SETTINGS_NS_INDEX;
import static org.zerionproject.app.grouptr.GroupTrConstants.SETTINGS_NS_PREFIX;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUP_EPOCH_COMMIT;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUP_SETTINGS;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_SETTINGS_TIMESTAMP;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUP_MEMBERSHIP;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_CREATED;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_CREATOR_NAME;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_CREATOR_PUBKEY;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_DEFAULT_TTL;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_DISSOLVED;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_EPOCH;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_GROUP_IDS;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_MEMBERS;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_NAME;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_REMOVED;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_SALT;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_STEALTH_NAME;
import static org.zerionproject.app.grouptr.GroupTrConstants.SETTINGS_NS_LOCAL_PREFIX;
import static org.zerionproject.app.grouptr.GroupTrConstants.S_SCREENSHOT_BLOCKED;
import static org.zerionproject.app.grouptr.GroupTrConstants.SETTINGS_NS_INVITES_SENT;
import static org.zerionproject.app.grouptr.GroupTrConstants.SETTINGS_NS_OFFERS_PENDING;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUPTR_INVITE_OFFER;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUPTR_INVITE_ACCEPT;
import static org.zerionproject.app.grouptr.GroupTrConstants.SIGNING_LABEL_GROUPTR_INVITE_DECLINE;

@ThreadSafe
@NotNullByDefault
class GroupTrManagerImpl
		implements GroupTrManager, EventListener, OpenDatabaseHook {

	private final DatabaseComponent db;
	private final Executor ioExecutor;
	private final SettingsManager settingsManager;
	private final ClientHelper clientHelper;
	private final CryptoComponent crypto;
	private final IdentityManager identityManager;
	private final ContactManager contactManager;
	private final MessagingManager messagingManager;
	private final EventBus eventBus;
	private final Clock clock;
	private final SecureRandom random;
	@Nullable
	private volatile GroupTrMeshSink meshSink;
	private static final int STORED_POSTS_PER_READ = 64;
	private static final int EPOCH_BUFFER_TOLERANCE = 5;
	private static final int GROUP_LOCK_STRIPES = 64;
	private static final int MAX_PENDING_POSTS_PER_CONTACT = 125;
	private static final long MAX_PENDING_BYTES_PER_CONTACT =
			24L * 1024L * 1024L;
	private static final long CONVERSION_BATCH_BYTES = 4L * 1024L * 1024L;
	static final long LEAVE_CLOCK_SKEW_MS = 5L * 60L * 1000L;
	private final java.util.Map<String, long[]> pendingHeld =
			new java.util.concurrent.ConcurrentHashMap<>();
	private static final String STORAGE_NAMESPACE = "grouptr.storage";
	private static final String KEY_POST_FORMAT = "postFormat";
	private static final int POST_FORMAT_BODY_OUTSIDE_METADATA = 2;
	private static final long MAX_TIMER_MS = org.zerionproject.app.api
			.autodelete.AutoDeleteConstants.MAX_AUTO_DELETE_TIMER_MS;
	private static final long MIN_TIMER_MS = org.zerionproject.app.api
			.autodelete.AutoDeleteConstants.MIN_AUTO_DELETE_TIMER_MS;
	static final long SETTINGS_OFFER_INTERVAL_MS = 10L * 60L * 1000L;
	static final long SETTINGS_REACH_BACK_DELAY_MS = 2L * 60L * 1000L;
	static final long SETTINGS_PASS_MIN_DELAY_MS = 30L * 1000L;
	static final long SETTINGS_PASS_MAX_DELAY_MS = 2L * 60L * 1000L;
	static final long SETTINGS_PASS_QUIET_MS = 10L * 60L * 1000L;
	private static final int MAX_PENDING_SETTINGS = 16;
	private static final int MAX_SETTINGS_OFFERS_REMEMBERED = 1024;
	private final TaskScheduler taskScheduler;
	private final UserMessageMarker userMessages;
	private final org.zerionproject.app.messaging.UnsignedFormsMemory
			unsignedForms;
	private final java.util.Map<String, Long> settingsOffered =
			Collections.synchronizedMap(
					new java.util.LinkedHashMap<String, Long>(16, 0.75f,
							true) {
						@Override
						protected boolean removeEldestEntry(
								java.util.Map.Entry<String, Long> eldest) {
							return size() > MAX_SETTINGS_OFFERS_REMEMBERED;
						}
					});

	private static final class SettingsPass {

		private boolean scheduled;
		private boolean ran;
		private long ranAt;
	}

	private final Map<String, SettingsPass> settingsPasses = new HashMap<>();

	private final MlDsaKeyDirectory mlDsaKeys = new MlDsaKeyDirectory(
			this::lookupScopedMlDsaPubKey, this::lookupContactMlDsaPubKey,
			this::lookupLocalMlDsaPubKey);

	private static final byte[] NO_KEY = new byte[0];
	static final String S_KEY_SCHEME = "keyScheme";

	private final GroupTrKeys keys;
	private final GroupTrKeyExchange keyExchange;

	private final java.util.concurrent.locks.ReentrantLock[] groupLocks =
			newGroupLocks();

	private final Object indexLock = new Object();

	private final GroupTrPostCache posts = new GroupTrPostCache(this::lockFor);
	private final GroupTrOwnCopies ownCopies = new GroupTrOwnCopies();

	private final GroupTrPostRemovals removals;
	private final org.zerionproject.core.api.sync.Group ownStore;

	private final GroupTrReplies replies;
	private final GroupTrMemberInvites memberInvites;
	private final GroupTrReceiveOrder order;

	private static java.util.concurrent.locks.ReentrantLock[] newGroupLocks() {
		java.util.concurrent.locks.ReentrantLock[] locks =
				new java.util.concurrent.locks.ReentrantLock[
						GROUP_LOCK_STRIPES];
		for (int i = 0; i < locks.length; i++) {
			locks[i] = new java.util.concurrent.locks.ReentrantLock();
		}
		return locks;
	}

	private java.util.concurrent.locks.ReentrantLock lockFor(byte[] gid) {
		return lockFor(toHexString(gid));
	}

	private java.util.concurrent.locks.ReentrantLock lockFor(String groupHex) {
		return groupLocks[Math.floorMod(groupHex.hashCode(),
				GROUP_LOCK_STRIPES)];
	}

	private static final class StoredPost {

		private final MessageId id;
		private final long timestamp;
		private final long order;
		private final int sender;
		private final long size;
		private final boolean checked;
		@Nullable
		private List<MessageId> otherCopies;
		@Nullable
		private Contact holder;
		private boolean flooded;
		@Nullable
		private List<Contact> otherHolders;
		@Nullable
		private java.util.BitSet otherFlooded;

		private StoredPost(MessageId id, long timestamp, long order,
				int sender, long size) {
			this(id, timestamp, order, sender, size, false);
		}

		private StoredPost(MessageId id, long timestamp, long order,
				int sender, long size, boolean checked) {
			this.id = id;
			this.timestamp = timestamp;
			this.order = order;
			this.sender = sender;
			this.size = size;
			this.checked = checked;
		}
	}

	private static final class StoredRecord {

		private final GroupTrPost post;
		@Nullable
		private final byte[] sig;
		private final byte[] bodyHash;
		private final long bodyLength;
		@Nullable
		private final Integer state;
		private final long effectiveTtl;

		private StoredRecord(GroupTrPost post, @Nullable byte[] sig,
				byte[] bodyHash, long bodyLength, @Nullable Integer state,
				long effectiveTtl) {
			this.post = post;
			this.sig = sig;
			this.bodyHash = bodyHash;
			this.bodyLength = bodyLength;
			this.state = state;
			this.effectiveTtl = effectiveTtl;
		}

		private long expiryTime() {
			return GroupTrPost.expiryTime(post.getTimerStart(), effectiveTtl);
		}
	}

	private interface StoredPostVisitor {

		void visit(int index, BdfDictionary meta) throws FormatException;
	}

	@Inject
	GroupTrManagerImpl(DatabaseComponent db, @IoExecutor Executor ioExecutor,
			SettingsManager settingsManager, ClientHelper clientHelper,
			CryptoComponent crypto, IdentityManager identityManager,
			ContactManager contactManager, MessagingManager messagingManager,
			EventBus eventBus, Clock clock, TaskScheduler taskScheduler,
			UserMessageMarker userMessages,
			org.zerionproject.app.messaging.UnsignedFormsMemory
					unsignedForms,
			org.zerionproject.core.api.client.ContactGroupFactory
					contactGroupFactory) {
		this.db = db;
		this.ownStore = contactGroupFactory.createLocalGroup(
				new org.zerionproject.core.api.sync.ClientId(CLIENT_ID),
				MAJOR_VERSION);
		this.ioExecutor = ioExecutor;
		this.taskScheduler = taskScheduler;
		this.settingsManager = settingsManager;
		this.clientHelper = clientHelper;
		this.crypto = crypto;
		this.identityManager = identityManager;
		this.contactManager = contactManager;
		this.messagingManager = messagingManager;
		this.eventBus = eventBus;
		this.clock = clock;
		this.userMessages = userMessages;
		this.unsignedForms = unsignedForms;
		this.random = new SecureRandom();
		this.keys = new GroupTrKeys(settingsManager, crypto, clientHelper);
		this.removals = new GroupTrPostRemovals(db, settingsManager,
				clientHelper, identityManager, contactManager,
				messagingManager, eventBus, clock, posts, new RemovalHost());
		this.replies = new GroupTrReplies(messagingManager);
		this.memberInvites = new GroupTrMemberInvites(db, settingsManager,
				clientHelper, crypto, identityManager, contactManager,
				messagingManager, unsignedForms, eventBus, clock,
				new MemberInvitesHost());
		this.order = new GroupTrReceiveOrder(settingsManager);
		this.keyExchange = new GroupTrKeyExchange(db, contactManager,
				messagingManager, unsignedForms, keys, clock, taskScheduler,
				ioExecutor, random, clientHelper, new KeyExchangeHost());
	}

	@Override
	public void onDatabaseOpened(Transaction txn) throws DbException {
		stampLegacySentInvites(txn, clock.currentTimeMillis());
		eventBus.addListener(this);
		purgeExpiredPosts();
		ioExecutor.execute(this::convertStoredStateSafely);
		ioExecutor.execute(memberInvites::expireUnconfirmedJoins);
		ioExecutor.execute(memberInvites::refreshDuePermissions);
		ioExecutor.execute(this::sweepRemovedGroupsSafely);
		ioExecutor.execute(keyExchange::sendDueProbes);
		ioExecutor.execute(this::createMissingSecrets);
		ioExecutor.execute(this::applyConfirmedSettingsSafely);
	}

	private void applyConfirmedSettingsSafely() {
		try {
			for (GroupTrState s : getGroups()) {
				if (s.isDissolved()) continue;
				String pending = settingsManager.getSettings(
						nsOf(s.getGroupId()))
						.get(GroupTrConstants.S_SETTINGS_PENDING);
				if (pending != null && !pending.isEmpty()) {
					applyConfirmedSettingsLater(s.getGroupId());
				}
			}
		} catch (DbException | RuntimeException ex) {
		}
	}

	void createMissingSecrets() {
		try {
			for (GroupTrState s : getGroups()) {
				if (s.isDissolved() || !s.usesGroupKeys()) continue;
				byte[] groupId = s.getGroupId();
				java.util.concurrent.locks.ReentrantLock lock =
						lockFor(groupId);
				lock.lock();
				try {
					GroupTrState current = getGroup(groupId);
					if (current == null || current.isDissolved()) continue;
					if (!Arrays.equals(localKeyIn(current),
							current.getCreatorPubKey())) {
						continue;
					}
					if (keyExchange.hasSecret(groupId)) continue;
					db.transaction(false,
							txn -> keyExchange.createSecret(txn, groupId));
					sendMemberListSnapshot(groupId);
				} finally {
					lock.unlock();
				}
			}
		} catch (DbException | RuntimeException ex) {
		}
	}

	private void sweepRemovedGroupsSafely() {
		try {
			sweepRemovedGroups();
		} catch (DbException | RuntimeException ex) {
		}
		order.dropHeldCommits();
	}

	void sweepRemovedGroups() throws DbException {
		String[] prefixes = {SETTINGS_NS_PREFIX, SETTINGS_NS_LOCAL_PREFIX,
				ALIAS_NAMESPACE_PREFIX, SEEN_NAMESPACE_PREFIX,
				GroupTrKeys.KEYS_PREFIX, GroupTrKeys.BINDINGS_PREFIX,
				GroupTrPostRemovals.NAMESPACE_PREFIX,
				GroupTrMemberInvites.SETTINGS_NS_MEMBER_INVITES_PREFIX,
				GroupTrMemberInvites.SETTINGS_NS_ADMIN_LOG_PREFIX,
				GroupTrReceiveOrder.NAMESPACE_PREFIX};
		Map<String, Boolean> live = new HashMap<>();
		List<String> gone = new ArrayList<>();
		for (String prefix : prefixes) {
			for (String namespace : settingsManager.getNamespaces(prefix)) {
				String hex = namespace.substring(prefix.length());
				Boolean held = live.get(hex);
				if (held == null) {
					held = holdsState(hex);
					live.put(hex, held);
				}
				if (!held) gone.add(namespace);
			}
		}
		if (!gone.isEmpty()) settingsManager.deleteNamespaces(gone);
		java.util.Set<String> removed = new java.util.HashSet<>();
		for (Map.Entry<String, Boolean> e : live.entrySet()) {
			if (!e.getValue()) removed.add(e.getKey());
		}
		sweepGroupKeys(removed);
		sweepUnsharedCopies();
	}

	private boolean holdsState(String groupHex) throws DbException {
		Settings state = settingsManager.getSettings(
				SETTINGS_NS_PREFIX + groupHex);
		if (state.getBoolean(S_REMOVED, false)) return false;
		for (String value : state.values()) {
			if (value != null && !value.isEmpty()) return true;
		}
		return false;
	}

	private void sweepGroupKeys(java.util.Set<String> removed)
			throws DbException {
		List<String> unread = new ArrayList<>();
		for (String key : settingsManager.getSettings(UNREAD_NAMESPACE)
				.keySet()) {
			if (removed.contains(key)) unread.add(key);
		}
		settingsManager.deleteSettings(UNREAD_NAMESPACE, unread);
		List<String> sent = new ArrayList<>();
		for (Map.Entry<String, String> e : settingsManager.getSettings(
				SETTINGS_NS_INVITES_SENT).entrySet()) {
			String key = e.getKey();
			int colon = key.indexOf(':');
			String hex = colon < 0 ? key : key.substring(0, colon);
			if (removed.contains(hex) || e.getValue() == null
					|| e.getValue().isEmpty()) {
				sent.add(key);
			}
		}
		settingsManager.deleteSettings(SETTINGS_NS_INVITES_SENT, sent);
		List<String> offers = new ArrayList<>();
		for (Map.Entry<String, String> e : settingsManager.getSettings(
				SETTINGS_NS_OFFERS_PENDING).entrySet()) {
			if (e.getValue() == null || e.getValue().isEmpty()) {
				offers.add(e.getKey());
			}
		}
		settingsManager.deleteSettings(SETTINGS_NS_OFFERS_PENDING, offers);
	}

	private void convertStoredStateSafely() {
		try {
			convertStoredState();
		} catch (DbException | RuntimeException ex) {
		}
	}

	private void convertStoredState() throws DbException {
		Settings done = settingsManager.getSettings(STORAGE_NAMESPACE);
		if (done.getInt(KEY_POST_FORMAT, 0)
				>= POST_FORMAT_BODY_OUTSIDE_METADATA) {
			return;
		}
		long now = clock.currentTimeMillis();
		java.util.List<MessageId> ids = new java.util.ArrayList<>();
		db.transaction(true, txn -> {
			BdfDictionary query = new BdfDictionary();
			query.put("messageType", 32L);
			for (Contact c : contactManager.getContacts(txn)) {
				org.zerionproject.core.api.sync.GroupId cg =
						messagingManager.getContactGroup(c).getId();
				try {
					ids.addAll(clientHelper.getMessageIds(txn, cg, query));
				} catch (DbException | FormatException ex) {
				}
			}
		});
		int[] next = {0};
		while (next[0] < ids.size()) {
			java.util.List<Converted> batch = new java.util.ArrayList<>();
			long[] bytes = {0L};
			db.transaction(true, txn -> {
				while (next[0] < ids.size()
						&& batch.size() < STORED_POSTS_PER_READ
						&& bytes[0] < CONVERSION_BATCH_BYTES) {
					MessageId id = ids.get(next[0]++);
					try {
						Converted c = convertStoredPost(txn, id, now);
						if (c == null) continue;
						batch.add(c);
						bytes[0] += c.bodyLength;
					} catch (DbException | FormatException ex) {
					}
				}
			});
			if (batch.isEmpty()) continue;
			db.transaction(false, txn -> {
				for (Converted c : batch) {
					try {
						applyConverted(txn, c);
					} catch (DbException | FormatException ex) {
					}
				}
			});
		}
		convertLegacyTimers(now);
		Settings mark = new Settings();
		mark.putInt(KEY_POST_FORMAT, POST_FORMAT_BODY_OUTSIDE_METADATA);
		settingsManager.mergeSettings(mark, STORAGE_NAMESPACE);
	}

	private static final class Converted {

		private final MessageId id;
		private final boolean expired;
		private final long expiry;
		@Nullable
		private final BdfDictionary update;
		private final long bodyLength;

		private Converted(MessageId id, boolean expired, long expiry,
				@Nullable BdfDictionary update, long bodyLength) {
			this.id = id;
			this.expired = expired;
			this.expiry = expiry;
			this.update = update;
			this.bodyLength = bodyLength;
		}
	}

	@Nullable
	private Converted convertStoredPost(Transaction txn, MessageId id,
			long now) throws DbException, FormatException {
		long ts;
		long ttl;
		byte[] body;
		BdfDictionary meta = readStoredMetadata(txn, id);
		if (meta != null) {
			Integer mt = meta.getOptionalInt("messageType");
			if (mt == null || mt != 32) return null;
			ts = meta.getLong("timestamp", 0L);
			ttl = meta.getLong("autoDeleteTimer", 0L);
			body = meta.getOptionalRaw("groupCiphertext");
		} else {
			Message m = clientHelper.getMessage(txn, id);
			BdfList record = clientHelper.toList(m);
			ts = m.getTimestamp();
			ttl = record.size() > 7 ? record.getLong(7) : 0L;
			body = record.getRaw(5);
		}
		long expiry = GroupTrPost.expiryTime(ts, ttl);
		if (expiry <= now) return new Converted(id, true, expiry, null, 0L);
		if (body == null) return new Converted(id, false, expiry, null, 0L);
		BdfDictionary update = new BdfDictionary();
		update.put(MessagingManager.MSG_KEY_GROUP_BODY_HASH, bodyHash(body));
		update.put(MessagingManager.MSG_KEY_GROUP_BODY_LENGTH,
				(long) body.length);
		update.put(GroupTrConstants.MSG_KEY_GROUP_BODY_KIND, kindCode(body));
		update.put("groupCiphertext", BdfDictionary.NULL_VALUE);
		return new Converted(id, false, expiry, update, body.length);
	}

	private void applyConverted(Transaction txn, Converted c)
			throws DbException, FormatException {
		try {
			if (c.expired) {
				db.removeMessage(txn, c.id);
				return;
			}
			if (c.expiry != Long.MAX_VALUE) {
				db.setCleanupDeadline(txn, c.id, c.expiry);
			}
			if (c.update != null) {
				clientHelper.mergeMessageMetadata(txn, c.id, c.update);
			}
		} catch (org.zerionproject.core.api.db.NoSuchMessageException ex) {
		}
	}

	private void convertLegacyTimers(long now) throws DbException {
		for (GroupTrState s : getGroups()) {
			if (s.isDissolved()) continue;
			byte[] localPub = localKeyIn(s);
			if (!Arrays.equals(s.getCreatorPubKey(), localPub)) continue;
			if (s.getDefaultAutoDeleteTimerMs() <= 0) continue;
			Settings current = settingsManager.getSettings(
					nsOf(s.getGroupId()));
			if (current.get(S_SETTINGS_TIMESTAMP) != null) continue;
			java.util.concurrent.locks.ReentrantLock lock =
					lockFor(s.getGroupId());
			lock.lock();
			try {
				persistSettings(s, now);
				BdfList record = settingsRecord(s);
				List<byte[]> to = new ArrayList<>();
				for (GroupTrMember m : s.getMembers()) {
					if (!Arrays.equals(m.getPubKey(), localPub)) {
						to.add(m.getPubKey());
					}
				}
				db.transaction(false,
						txn -> sendSettings(txn, s, to, record, now, false));
			} catch (FormatException ex) {
				throw new DbException(ex);
			} finally {
				lock.unlock();
			}
		}
	}

	private void purgeExpiredPosts() {
		posts.purgeExpired(clock.currentTimeMillis());
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof GroupMembershipChangedEvent) {
			handleMembershipEvent((GroupMembershipChangedEvent) e);
			keyExchange.membersChanged(
					((GroupMembershipChangedEvent) e).getGroupId());
			memberInvites.onMembersChanged(
					((GroupMembershipChangedEvent) e).getGroupId());
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.GroupSettingsChangedEvent) {
			handleGroupSettings((org.zerionproject.app.api.messaging.event
					.GroupSettingsChangedEvent) e);
			memberInvites.onSettingsChanged(((org.zerionproject.app.api
					.messaging.event.GroupSettingsChangedEvent) e)
					.getGroupId());
		} else if (e instanceof GroupPostReceivedEvent) {
			receivePost((GroupPostReceivedEvent) e);
		} else if (e instanceof GroupMemberListSnapshotEvent) {
			handleMemberListSnapshot((GroupMemberListSnapshotEvent) e);
			memberInvites.onSnapshot((GroupMemberListSnapshotEvent) e);
			keyExchange.onSnapshot((GroupMemberListSnapshotEvent) e);
			keyExchange.membersChanged(
					((GroupMemberListSnapshotEvent) e).getGroupId());
			memberInvites.onMembersChanged(
					((GroupMemberListSnapshotEvent) e).getGroupId());
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.GroupTrMemberInviteRecordEvent) {
			org.zerionproject.app.api.messaging.event
					.GroupTrMemberInviteRecordEvent r =
					(org.zerionproject.app.api.messaging.event
							.GroupTrMemberInviteRecordEvent) e;
			if (r.getMessageType() == MessageTypes.GROUP_KEY_BINDING
					|| r.getMessageType() == MessageTypes.GROUP_KEY_PROBE) {
				keyExchange.onRecord(r.getContactId(), r.getMessageType(),
						r.getRecord());
			} else {
				memberInvites.onRecord(r);
			}
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.GroupTrLocalStateChangedEvent) {
			org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent l =
					(org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent) e;
			if (l.getKind() == org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent.Kind.REMOVED) {
				memberInvites.onGroupRemoved(l.getGroupId());
			}
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.GroupTrInviteOfferReceivedEvent) {
			handleGrouptrInviteOffer(
					(org.zerionproject.app.api.messaging.event
							.GroupTrInviteOfferReceivedEvent) e);
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.GroupTrInviteResponseReceivedEvent) {
			handleGrouptrInviteResponse(
					(org.zerionproject.app.api.messaging.event
							.GroupTrInviteResponseReceivedEvent) e);
		} else if (e instanceof GroupPostDeleteReceivedEvent) {
			removals.received((GroupPostDeleteReceivedEvent) e);
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.GroupPinReceivedEvent) {
			handleGroupPin((org.zerionproject.app.api.messaging.event
					.GroupPinReceivedEvent) e);
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.GroupTrRelayRecordEvent) {
			handleRelayRecord((org.zerionproject.app.api.messaging.event
					.GroupTrRelayRecordEvent) e);
		} else if (e instanceof org.zerionproject.core.api.sync.event
				.MessagesSentEvent) {
			ownCopiesChanged(((org.zerionproject.core.api.sync.event
					.MessagesSentEvent) e).getMessageIds());
		} else if (e instanceof org.zerionproject.core.api.sync.event
				.MessagesAckedEvent) {
			ownCopiesChanged(((org.zerionproject.core.api.sync.event
					.MessagesAckedEvent) e).getMessageIds());
		} else if (e instanceof org.zerionproject.core.api.versioning.event
				.ClientVersionUpdatedEvent) {
			handleClientVersionUpdated(
					(org.zerionproject.core.api.versioning.event
							.ClientVersionUpdatedEvent) e);
			handleMemberInviteVersion(
					(org.zerionproject.core.api.versioning.event
							.ClientVersionUpdatedEvent) e);
		} else if (e instanceof org.zerionproject.core.api.contact.event
				.ContactRemovedEvent
				|| e instanceof org.zerionproject.core.api.contact.event
				.ContactAddedEvent) {
			mlDsaKeys.invalidate();
			posts.forgetAllSummaries();
		} else if (e instanceof org.zerionproject.core.api.plugin.event
				.ContactConnectedEvent) {
			handHeldSettingsToLater(((org.zerionproject.core.api.plugin
					.event.ContactConnectedEvent) e).getContactId());
		} else if (e instanceof org.zerionproject.app.api.autodelete.event
				.ConversationMessagesDeletedEvent) {
			purgeExpiredPosts();
		}
	}

	private void handleClientVersionUpdated(
			org.zerionproject.core.api.versioning.event
					.ClientVersionUpdatedEvent e) {
		org.zerionproject.core.api.versioning.ClientVersion v =
				e.getClientVersion();
		if (!v.getClientId().equals(MessagingManager.CLIENT_ID)) return;
		if (v.getMajorVersion() != MessagingManager.MAJOR_VERSION) return;
		if (v.getMinorVersion()
				< MessagingManager.GROUP_PROTOCOL_V2_MIN_VERSION) {
			return;
		}
		if (v.getMinorVersion()
				>= MessagingManager.GROUP_MEMBER_KEYS_MIN_VERSION) {
			keyExchange.contactUpgraded(e.getContactId());
		}
		try {
			for (GroupTrState s : getGroups()) {
				if (s.isDissolved()) continue;
				byte[] localPub = localKeyIn(s);
				if (!Arrays.equals(s.getCreatorPubKey(), localPub)) continue;
				byte[] memberPub = contactKeyIn(s, e.getContactId());
				if (memberPub == null) continue;
				if (!isMemberOrCreator(s, memberPub)) continue;
				Settings current = settingsManager.getSettings(
						nsOf(s.getGroupId()));
				if (current.get(S_SETTINGS_TIMESTAMP) == null) continue;
				java.util.concurrent.locks.ReentrantLock lock =
						lockFor(s.getGroupId());
				lock.lock();
				try {
					BdfList record = settingsRecord(s);
					db.transaction(false, txn -> sendSettings(txn, s,
							Collections.singletonList(memberPub), record,
							clock.currentTimeMillis(), false));
				} finally {
					lock.unlock();
				}
			}
		} catch (DbException ex) {
		}
		if (v.getMinorVersion()
				>= MessagingManager.GROUP_SETTINGS_RELAY_MIN_VERSION) {
			handHeldSettingsToLater(e.getContactId());
		}
		if (v.getMinorVersion() < MessagingManager.GROUP_ACTIONS_MIN_VERSION) {
			return;
		}
		try {
			for (GroupTrState s : getGroups()) {
				if (s.isDissolved()) continue;
				byte[] memberPub = contactKeyIn(s, e.getContactId());
				if (memberPub == null) continue;
				if (!isMemberOrCreator(s, memberPub)) continue;
				removals.resendOwnDeletes(s.getGroupId(), e.getContactId());
			}
		} catch (DbException ex) {
		}
		if (v.getMinorVersion() < MessagingManager.PIN_MIN_VERSION) return;
		try {
			for (GroupTrState s : getGroups()) {
				if (s.isDissolved()) continue;
				byte[] localPub = localKeyIn(s);
				if (!Arrays.equals(s.getCreatorPubKey(), localPub)) continue;
				byte[] memberPub = contactKeyIn(s, e.getContactId());
				if (memberPub == null) continue;
				if (!isMemberOrCreator(s, memberPub)) continue;
				Settings current = settingsManager.getSettings(
						nsOf(s.getGroupId()));
				if (current.get(S_PINNED_TIMESTAMP) == null) continue;
				java.util.concurrent.locks.ReentrantLock lock =
						lockFor(s.getGroupId());
				lock.lock();
				try {
					BdfList record = pinRecord(s);
					db.transaction(false, txn -> sendPin(txn, s,
							Collections.singletonList(memberPub), record,
							clock.currentTimeMillis(), false));
				} finally {
					lock.unlock();
				}
			}
		} catch (DbException ex) {
		}
	}

	private enum Verdict {
		ACCEPTED, BUFFERED, PENDING, REFUSED
	}

	private void receivePost(GroupPostReceivedEvent e) {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(e.getGroupId());
		lock.lock();
		try {
			receivePostLocked(e);
		} catch (DbException | RuntimeException ex) {
		} finally {
			lock.unlock();
		}
	}

	private void receivePostLocked(GroupPostReceivedEvent e)
			throws DbException {
		MessageId id = e.getMessageId();
		byte[] groupId = e.getGroupId();
		GroupTrState s = getGroup(groupId);
		byte[] sig = e.getRecordSig();
		if (s == null || s.isDissolved() || sig == null || sig.length == 0) {
			removeStored(id);
			return;
		}
		byte[] deliveringPub = contactKeyIn(s, e.getContactId());
		if (deliveringPub == null) return;
		long now = clock.currentTimeMillis();
		long arrival = e.getReceivedAt() > 0 ? e.getReceivedAt() : now;
		byte[] bodyHash = bodyHash(e.getCiphertext());
		byte[] signedInput = buildGroupPostSignedInput(groupId,
				(int) e.getEpoch(), e.getSenderPubKey(), e.getSenderName(),
				bodyHash, e.getTimestamp(), e.getAutoDeleteTimerMs());
		byte[] identity = postIdentity(signedInput);
		if (removals.dropsArrival(groupId, identity, e.getSenderPubKey())) {
			removeStored(id);
			return;
		}
		long ttl = effectiveTtl(e.getAutoDeleteTimerMs(),
				s.getDefaultAutoDeleteTimerMs());
		GroupTrPost p = new GroupTrPost(groupId, e.getSenderPubKey(),
				e.getSenderName(), e.getCiphertext(), e.getTimestamp(),
				e.getEpoch(), false, ttl, arrival, identity);
		Verdict v = decide(s, p, sig, signedInput, deliveringPub, now);
		if (v == Verdict.REFUSED) {
			removeStored(id);
		} else if (v == Verdict.PENDING) {
			holdPending(id, e.getContactId(), p);
		} else if (v == Verdict.BUFFERED) {
			holdPending(id, e.getContactId(), p);
			posts.buffer(toHexString(groupId), new GroupTrPostCache
					.BufferedPost(p, identity, id));
		} else {
			if (acceptPost(id, p, identity) && e.getAutoDeleteTimerMs()
					!= s.getDefaultAutoDeleteTimerMs()
					&& Arrays.equals(e.getSenderPubKey(), deliveringPub)) {
				offerSettings(s, deliveringPub, false);
			}
		}
	}

	private Verdict decide(GroupTrState s, GroupTrPost p, byte[] sig,
			byte[] signedInput, byte[] deliveringPub, long now)
			throws DbException {
		if (p.isExpiredAt(now)) return Verdict.REFUSED;
		if (memberInvites.isWaiting(s, localKeyIn(s))) return Verdict.PENDING;
		if (!groupPostDeliveryAccepted(s, p.getSenderPubKey(),
				deliveringPub)) {
			return Verdict.PENDING;
		}
		if (mlDsaIn(s, p.getSenderPubKey()) == null) {
			return Verdict.PENDING;
		}
		if (!verifyIn(s, sig, "org.zerionproject/GROUP_POST", signedInput,
				p.getSenderPubKey())) {
			return Verdict.REFUSED;
		}
		long localEpoch = s.getEpoch();
		if (p.getEpoch() > localEpoch + EPOCH_BUFFER_TOLERANCE) {
			return Verdict.BUFFERED;
		}
		if (p.getEpoch() < localEpoch - 1L
				&& !signerWasMemberAt(s, p.getSenderPubKey(), p.getEpoch())) {
			return Verdict.PENDING;
		}
		return Verdict.ACCEPTED;
	}

	static boolean signerWasMemberAt(GroupTrState s, byte[] signerPubKey,
			long epoch) {
		if (Arrays.equals(signerPubKey, s.getCreatorPubKey())) return true;
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), signerPubKey)) {
				return m.getJoinedAtEpoch() <= epoch;
			}
		}
		return false;
	}

	private boolean acceptPost(@Nullable MessageId id, GroupTrPost p,
			byte[] identity) throws DbException {
		if (!markGroupPostSeen(p.getGroupId(), identity)) {
			if (id != null) removeStored(id);
			return false;
		}
		long acceptedFrom = clock.currentTimeMillis();
		if (id != null) markAccepted(id, p);
		String key = toHexString(p.getGroupId());
		long generation = posts.summaryGeneration();
		GroupTrPostCache.Remembered before = posts.remembered(key);
		posts.deliver(key, p);
		rememberDelivered(key, p, before, generation);
		announceAccepted(p, acceptedFrom);
		return true;
	}

	private void announceAccepted(GroupTrPost p, long acceptedFrom) {
		boolean local = isLocalKeyIn(p.getGroupId(), p.getSenderPubKey());
		if (!local) incrementUnread(p.getGroupId(), acceptedFrom);
		eventBus.broadcast(new org.zerionproject.app.api.messaging.event
				.GroupTrPostAcceptedEvent(p.getGroupId(), local));
	}

	private void markAccepted(MessageId id, GroupTrPost p) throws DbException {
		BdfDictionary update = new BdfDictionary();
		update.put(MessagingManager.MSG_KEY_GROUP_POST_STATE,
				(long) MessagingManager.GROUP_POST_STATE_ACCEPTED);
		update.put(MessagingManager.MSG_KEY_GROUP_EFFECTIVE_TTL,
				p.getAutoDeleteTimerMs());
		if (p.getBody() != null) {
			update.put(GroupTrConstants.MSG_KEY_GROUP_BODY_KIND,
					kindCode(p.getBody()));
		}
		if (!p.isLocal()) {
			update.put(MessagingManager.MSG_KEY_GROUP_RECEIVED_AT,
					p.getTimerStart());
			update.put(GroupTrConstants.MSG_KEY_GROUP_ACCEPTED_AT,
					clock.currentTimeMillis());
		}
		long expiry = p.getExpiryTime();
		try {
			db.transaction(false, txn -> {
				clientHelper.mergeMessageMetadata(txn, id, update);
				if (expiry != Long.MAX_VALUE) {
					db.setCleanupDeadline(txn, id, expiry);
				}
			});
		} catch (org.zerionproject.core.api.db.NoSuchMessageException ex) {
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	private void holdPending(MessageId id, ContactId from, GroupTrPost p)
			throws DbException {
		byte[] groupId = p.getGroupId();
		BdfDictionary update = new BdfDictionary();
		update.put(MessagingManager.MSG_KEY_GROUP_POST_STATE,
				(long) MessagingManager.GROUP_POST_STATE_PENDING);
		update.put(MessagingManager.MSG_KEY_GROUP_EFFECTIVE_TTL,
				p.getAutoDeleteTimerMs());
		update.put(MessagingManager.MSG_KEY_GROUP_RECEIVED_AT,
				p.getTimerStart());
		long expiry = p.getExpiryTime();
		String heldKey = from.getInt() + ":" + toHexString(groupId);
		long[] held = pendingHeld.get(heldKey);
		boolean sweep = held == null;
		if (held != null) {
			held[0]++;
			held[1] += bodyLength(p);
			sweep = held[0] > MAX_PENDING_POSTS_PER_CONTACT
					|| held[1] > MAX_PENDING_BYTES_PER_CONTACT;
		}
		boolean doSweep = sweep;
		try {
			db.transaction(false, txn -> {
				clientHelper.mergeMessageMetadata(txn, id, update);
				if (expiry != Long.MAX_VALUE) {
					db.setCleanupDeadline(txn, id, expiry);
				}
				if (doSweep) {
					long[] left = sweepPending(txn, id, from, groupId);
					pendingHeld.put(heldKey, left);
				}
			});
		} catch (org.zerionproject.core.api.db.NoSuchMessageException ex) {
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	private long[] sweepPending(Transaction txn, MessageId keep,
			ContactId from, byte[] groupId)
			throws DbException, FormatException {
		Contact c = contactManager.getContact(txn, from);
		org.zerionproject.core.api.sync.GroupId cg =
				messagingManager.getContactGroup(c).getId();
		BdfDictionary query = new BdfDictionary();
		query.put("messageType", 32L);
		query.put("groupId", groupId);
		query.put(MessagingManager.MSG_KEY_GROUP_POST_STATE,
				(long) MessagingManager.GROUP_POST_STATE_PENDING);
		java.util.List<long[]> held = new ArrayList<>();
		java.util.List<MessageId> heldIds = new ArrayList<>();
		for (MessageId m : clientHelper.getMessageIds(txn, cg, query)) {
			BdfDictionary meta = readStoredMetadata(txn, m);
			if (meta == null) continue;
			held.add(new long[] {meta.getLong("timestamp", 0L),
					storedBodyLength(meta), heldIds.size()});
			heldIds.add(m);
		}
		held.sort((a, b) -> Long.compare(a[0], b[0]));
		long count = held.size();
		long bytes = 0;
		for (long[] h : held) bytes += h[1];
		for (long[] h : held) {
			if (count <= MAX_PENDING_POSTS_PER_CONTACT
					&& bytes <= MAX_PENDING_BYTES_PER_CONTACT) {
				break;
			}
			MessageId m = heldIds.get((int) h[2]);
			if (m.equals(keep)) continue;
			db.removeMessage(txn, m);
			count--;
			bytes -= h[1];
		}
		return new long[] {count, bytes};
	}

	private void removeStored(MessageId id) {
		try {
			db.transaction(false, txn -> {
				try {
					db.removeMessage(txn, id);
				} catch (org.zerionproject.core.api.db
						.NoSuchMessageException gone) {
				}
			});
		} catch (DbException ex) {
		}
	}

	static long effectiveTtl(long postTtl, long groupTtl) {
		if (groupTtl <= 0) return Math.max(0L, postTtl);
		if (postTtl <= 0) return groupTtl;
		return Math.min(postTtl, groupTtl);
	}

	private byte[] bodyHash(byte[] body) {
		return crypto.hash(MessagingManager.GROUP_POST_BODY_HASH_LABEL, body);
	}

	private byte[] postIdentity(byte[] signedInput) {
		return crypto.hash("org.zerionproject/GROUP_POST_SEEN", signedInput);
	}

	private boolean isLocalKeyIn(byte[] groupId, byte[] pub) {
		try {
			return Arrays.equals(localKeyIn(groupId), pub);
		} catch (DbException ex) {
			return false;
		}
	}

	private static final byte[] NO_INVITEE = new byte[32];

	private static final class Reach {

		private final Map<String, Contact> byKey = new HashMap<>();
		private final Map<ContactId, byte[]> keyOf = new HashMap<>();

		@Nullable
		private Contact contact(byte[] key) {
			return byKey.get(toHexString(key));
		}

		@Nullable
		private byte[] key(ContactId c) {
			return keyOf.get(c);
		}

		private byte[] keyOrNone(ContactId c) {
			byte[] k = keyOf.get(c);
			return k == null ? NO_KEY : k;
		}

		private void add(Contact c, byte[] key) {
			byKey.put(toHexString(key), c);
			keyOf.put(c.getId(), key);
		}
	}

	private Reach reach(Transaction txn, GroupTrState s) throws DbException {
		Reach r = new Reach();
		Collection<Contact> all = contactManager.getContacts(txn);
		if (!s.usesGroupKeys()) {
			for (Contact c : all) {
				r.add(c, c.getAuthor().getPublicKey().getEncoded());
			}
			return r;
		}
		Map<Integer, GroupTrKeys.Bound> bound =
				keys.bindings(txn, s.getGroupId());
		if (bound.isEmpty()) return r;
		for (Contact c : all) {
			GroupTrKeys.Bound b = bound.get(c.getId().getInt());
			if (b == null || !Arrays.equals(b.identity,
					c.getAuthor().getPublicKey().getEncoded())) {
				continue;
			}
			r.add(c, b.pub);
		}
		return r;
	}

	@Nullable
	private byte[] boundIdentity(GroupTrState s, byte[] pubKey)
			throws DbException {
		return db.transactionWithNullableResult(true, txn -> {
			Contact c = reach(txn, s).contact(pubKey);
			return c == null ? null
					: c.getAuthor().getPublicKey().getEncoded();
		});
	}

	@Nullable
	private byte[] contactKeyIn(GroupTrState s, ContactId contactId) {
		if (!s.usesGroupKeys()) return lookupSenderPubKey(contactId);
		try {
			return db.transactionWithNullableResult(true, txn -> {
				Contact c;
				try {
					c = contactManager.getContact(txn, contactId);
				} catch (DbException ex) {
					return null;
				}
				GroupTrKeys.Bound b = keys.bindings(txn, s.getGroupId())
						.get(contactId.getInt());
				if (b == null || !Arrays.equals(b.identity,
						c.getAuthor().getPublicKey().getEncoded())) {
					return null;
				}
				return b.pub;
			});
		} catch (DbException ex) {
			return null;
		}
	}

	private LocalAuthor localAuthor() throws DbException {
		return db.transactionWithResult(true, identityManager::getLocalAuthor);
	}

	private org.zerionproject.core.api.crypto.HybridSignaturePrivateKey
			identitySigningKey(LocalAuthor la) throws DbException {
		byte[] mlDsaPriv = identityManager.getLocalMlDsaSigPrivateKey();
		if (mlDsaPriv == null) {
			throw new DbException(new GeneralSecurityException(
					"Local ML-DSA private key missing"));
		}
		try {
			return new org.zerionproject.core.api.crypto
					.HybridSignaturePrivateKey(la.getPrivateKey().getEncoded(),
					mlDsaPriv);
		} finally {
			Arrays.fill(mlDsaPriv, (byte) 0);
		}
	}

	private byte[] signAsIdentity(String label, byte[] signed)
			throws DbException {
		org.zerionproject.core.api.crypto.HybridSignaturePrivateKey key =
				identitySigningKey(localAuthor());
		try {
			return crypto.hybridSign(label, signed, key);
		} catch (GeneralSecurityException ex) {
			throw new DbException(ex);
		} finally {
			key.clear();
		}
	}

	private GroupTrKeys.Binding bindAs(byte[] groupId, GroupTrKeys.Own own,
			long timestamp, boolean identitySigned) throws DbException {
		LocalAuthor la = localAuthor();
		byte[] identity = la.getPublicKey().getEncoded();
		if (!identitySigned) {
			return keys.bind(groupId, own, identity, null, timestamp);
		}
		org.zerionproject.core.api.crypto.HybridSignaturePrivateKey key =
				identitySigningKey(la);
		try {
			return keys.bind(groupId, own, identity, key, timestamp);
		} finally {
			key.clear();
		}
	}

	static boolean bindingIdentitySigned(
			org.zerionproject.app.messaging.UnsignedFormsMemory unsignedForms,
			Transaction txn, ContactId contactId) throws DbException {
		org.zerionproject.app.messaging.UnsignedFormsMemory.Form form =
				unsignedForms.form(txn, contactId);
		if (form == org.zerionproject.app.messaging.UnsignedFormsMemory
				.Form.UNKNOWN) {
			throw new DbException();
		}
		return form == org.zerionproject.app.messaging.UnsignedFormsMemory
				.Form.SIGNED;
	}

	private boolean bindingIdentitySignedFor(ContactId contactId)
			throws DbException {
		return db.transactionWithResult(true, txn ->
				bindingIdentitySigned(unsignedForms, txn, contactId));
	}

	@Nullable
	private GroupTrKeys.Binding ownBinding(byte[] groupId,
			boolean identitySigned) throws DbException {
		GroupTrKeys.Own own = keys.own(groupId);
		if (own == null) return null;
		try {
			return bindAs(groupId, own, own.created, identitySigned);
		} finally {
			own.clear();
		}
	}

	private byte[] localKeyIn(GroupTrState s) throws DbException {
		if (!s.usesGroupKeys()) return localPubKey();
		GroupTrKeys.Pub own = keys.pub(s.getGroupId());
		return own == null ? NO_KEY : own.pub;
	}

	private byte[] localKeyIn(Transaction txn, GroupTrState s)
			throws DbException {
		if (!s.usesGroupKeys()) {
			return identityManager.getLocalAuthor(txn).getPublicKey()
					.getEncoded();
		}
		GroupTrKeys.Pub own = keys.pub(txn, s.getGroupId());
		return own == null ? NO_KEY : own.pub;
	}

	private byte[] localKeyIn(byte[] groupId) throws DbException {
		GroupTrKeys.Pub own = keys.pub(groupId);
		return own != null ? own.pub : localPubKey();
	}

	private byte[] localKeyIn(Transaction txn, byte[] groupId)
			throws DbException {
		GroupTrKeys.Pub own = keys.pub(txn, groupId);
		return own != null ? own.pub : identityManager.getLocalAuthor(txn)
				.getPublicKey().getEncoded();
	}

	private byte[] signIn(GroupTrState s, String label, byte[] signed)
			throws DbException {
		if (!s.usesGroupKeys()) return signAsIdentity(label, signed);
		GroupTrKeys.Own own = keys.own(s.getGroupId());
		if (own == null) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.NOT_A_MEMBER);
		}
		try {
			return keys.sign(own, label, signed);
		} finally {
			own.clear();
		}
	}

	private GroupTrPostRemovals.Signer signerFor(GroupTrState s)
			throws DbException {
		if (!s.usesGroupKeys()) {
			org.zerionproject.core.api.crypto.HybridSignaturePrivateKey key =
					identitySigningKey(localAuthor());
			return new GroupTrPostRemovals.Signer() {
				@Override
				public byte[] sign(String label, byte[] signed)
						throws DbException {
					try {
						return crypto.hybridSign(label, signed, key);
					} catch (GeneralSecurityException ex) {
						throw new DbException(ex);
					}
				}

				@Override
				public void clear() {
					key.clear();
				}
			};
		}
		GroupTrKeys.Own own = keys.own(s.getGroupId());
		if (own == null) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.NOT_A_MEMBER);
		}
		return new GroupTrPostRemovals.Signer() {
			@Override
			public byte[] sign(String label, byte[] signed)
					throws DbException {
				return keys.sign(own, label, signed);
			}

			@Override
			public void clear() {
				own.clear();
			}
		};
	}

	private boolean verifyIn(GroupTrState s, byte[] sig, String label,
			byte[] signed, byte[] pubKey) {
		if (!s.usesGroupKeys()) {
			try {
				return verifyAccountKey(sig, label, signed, pubKey,
						mlDsaIn(s, pubKey));
			} catch (DbException ex) {
				return false;
			}
		}
		if (signed.length == 0) return false;
		try {
			byte[] mlDsa = mlDsaIn(s, pubKey);
			return mlDsa != null
					&& keys.verifyHybrid(sig, label, signed, pubKey, mlDsa);
		} catch (DbException ex) {
			return false;
		}
	}

	private boolean verifyInGroup(byte[] groupId, byte[] sig, String label,
			byte[] signed, byte[] pubKey) throws DbException {
		GroupTrState s = getGroup(groupId);
		return s == null ? verify(sig, label, signed, pubKey)
				: verifyIn(s, sig, label, signed, pubKey);
	}

	@Nullable
	private byte[] mlDsaIn(GroupTrState s, byte[] pubKey) throws DbException {
		if (s.usesGroupKeys()) {
			return mlDsaKeys.lookupIn(s.getGroupId(), pubKey);
		}
		byte[] known = mlDsaKeys.lookup(pubKey);
		if (known != null) return known;
		for (GroupTrMember m : s.getMembers()) {
			if (!Arrays.equals(m.getPubKey(), pubKey)) continue;
			byte[] ml = m.getMlDsaPubKey();
			if (ml != null) return ml;
		}
		return null;
	}

	@Nullable
	private byte[] lookupScopedMlDsaPubKey(byte[] groupId, byte[] pubKey)
			throws DbException {
		GroupTrKeys.Pub own = keys.pub(groupId);
		if (own != null && Arrays.equals(own.pub, pubKey)) return own.mlDsa;
		GroupTrState s = getGroup(groupId);
		if (s == null || !s.usesGroupKeys()) return null;
		for (GroupTrMember m : s.getMembers()) {
			if (!Arrays.equals(m.getPubKey(), pubKey)) continue;
			byte[] ml = m.getMlDsaPubKey();
			if (ml != null) return ml;
		}
		for (GroupTrKeys.Bound b : keys.bindings(groupId).values()) {
			if (Arrays.equals(b.pub, pubKey)) return b.mlDsa;
		}
		return null;
	}

	@Nullable
	private Contact contactOrNull(ContactId contactId) throws DbException {
		try {
			return db.transactionWithResult(true,
					txn -> contactManager.getContact(txn, contactId));
		} catch (org.zerionproject.core.api.db.NoSuchContactException ex) {
			return null;
		}
	}

	@Override
	public byte[] getLocalMemberKey(byte[] groupId) throws DbException {
		GroupTrState s = getGroup(groupId);
		return s == null ? localPubKey() : localKeyIn(s);
	}

	@Override
	public Map<String, ContactId> getMemberContacts(byte[] groupId)
			throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null) return Collections.emptyMap();
		return db.transactionWithResult(true, txn -> {
			Reach reach = reach(txn, s);
			Map<String, ContactId> out = new HashMap<>();
			for (GroupTrMember m : s.getMembers()) {
				Contact c = reach.contact(m.getPubKey());
				if (c != null) out.put(toHexString(m.getPubKey()), c.getId());
			}
			return out;
		});
	}

	@Override
	public Map<String, byte[]> getMemberMlDsaKeys(byte[] groupId)
			throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null) return Collections.emptyMap();
		Map<String, byte[]> out = new HashMap<>();
		if (!s.usesGroupKeys()) {
			for (GroupTrMember m : s.getMembers()) {
				byte[] ml = mlDsaIn(s, m.getPubKey());
				if (ml != null) out.put(toHexString(m.getPubKey()), ml);
			}
			return out;
		}
		Map<String, byte[]> known = new HashMap<>();
		for (GroupTrKeys.Bound b : keys.bindings(groupId).values()) {
			known.put(toHexString(b.pub), b.mlDsa);
		}
		GroupTrKeys.Pub own = keys.pub(groupId);
		if (own != null) known.put(toHexString(own.pub), own.mlDsa);
		for (GroupTrMember m : s.getMembers()) {
			String hex = toHexString(m.getPubKey());
			byte[] ml = m.getMlDsaPubKey();
			if (ml == null) ml = known.get(hex);
			if (ml != null) out.put(hex, ml);
		}
		return out;
	}

	@Override
	public boolean canJoinGroup(byte[] groupId, ContactId contactId)
			throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null || !s.usesGroupKeys()) return true;
		return db.transactionWithResult(true, txn ->
				messagingManager.getContactClientMinorVersion(txn, contactId)
						>= MessagingManager.GROUP_MEMBER_KEYS_MIN_VERSION);
	}

	private byte[] localPubKey() throws DbException {
		return db.transactionWithResult(true, identityManager::getLocalAuthor)
				.getPublicKey().getEncoded();
	}

	private static long storedBodyLength(BdfDictionary meta)
			throws FormatException {
		Long length = meta.getOptionalLong(
				MessagingManager.MSG_KEY_GROUP_BODY_LENGTH);
		if (length != null) return length;
		byte[] body = meta.getOptionalRaw("groupCiphertext");
		return body == null ? 0L : body.length;
	}

	private void drainFutureBuffer(byte[] groupId, long newLocalEpoch) {
		for (GroupTrPostCache.BufferedPost b : posts.release(
				toHexString(groupId), newLocalEpoch + EPOCH_BUFFER_TOLERANCE)) {
			try {
				acceptPost(b.id, b.post, b.identity);
			} catch (DbException ex) {
			}
		}
	}

	private void cacheLocalPost(byte[] groupId, byte[] senderPub,
			String senderName, byte[] body, long timestamp, long epoch,
			long autoDeleteTimerMs, byte[] postId) {
		String key = toHexString(groupId);
		GroupTrPost p = new GroupTrPost(groupId, senderPub, senderName, body,
				timestamp, epoch, true, autoDeleteTimerMs, timestamp, postId);
		long generation = posts.summaryGeneration();
		GroupTrPostCache.Remembered before = posts.remembered(key);
		posts.addLocal(key, p);
		rememberDelivered(key, p, before, generation);
	}

	static final String SEEN_NAMESPACE_PREFIX = "grouptr-seen:";
	private static final String SEEN_KEY = "seen";
	private static final int MAX_SEEN_POSTS_PER_GROUP = 512;

	private boolean markGroupPostSeen(byte[] groupId, byte[] identity) {
		String ns = SEEN_NAMESPACE_PREFIX + toHexString(groupId);
		String id = toHexString(identity);
		try {
			return db.transactionWithResult(false, txn -> {
				Settings s = settingsManager.getSettings(txn, ns);
				java.util.LinkedHashSet<String> set =
						parseSeen(s.get(SEEN_KEY));
				if (!set.add(id)) return false;
				while (set.size() > MAX_SEEN_POSTS_PER_GROUP) {
					set.remove(set.iterator().next());
				}
				Settings upd = new Settings();
				upd.put(SEEN_KEY, joinSeen(set));
				settingsManager.mergeSettings(txn, upd, ns);
				return true;
			});
		} catch (DbException e) {
			return true;
		}
	}

	private static java.util.LinkedHashSet<String> parseSeen(
			@Nullable String csv) {
		java.util.LinkedHashSet<String> set =
				new java.util.LinkedHashSet<>();
		if (csv == null || csv.isEmpty()) return set;
		for (String p : csv.split(",")) {
			if (!p.isEmpty()) set.add(p);
		}
		return set;
	}

	private static String joinSeen(java.util.LinkedHashSet<String> set) {
		StringBuilder sb = new StringBuilder();
		boolean first = true;
		for (String s : set) {
			if (!first) sb.append(',');
			sb.append(s);
			first = false;
		}
		return sb.toString();
	}

	private static final String UNREAD_NAMESPACE = "grouptr-unread";

	private void incrementUnread(byte[] groupId, long acceptedFrom) {
		String hex = toHexString(groupId);
		try {
			db.transaction(false, txn -> {
				org.zerionproject.core.api.settings.Settings cur =
						settingsManager.getSettings(txn, UNREAD_NAMESPACE);
				int current = cur.getInt(hex, 0);
				if (current == 0) {
					removals.noteReadBefore(txn, groupId, acceptedFrom);
				}
				org.zerionproject.core.api.settings.Settings upd =
						new org.zerionproject.core.api.settings.Settings();
				upd.putInt(hex, current + 1);
				settingsManager.mergeSettings(txn, upd, UNREAD_NAMESPACE);
			});
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(groupId,
							org.zerionproject.app.api.messaging.event
									.GroupTrLocalStateChangedEvent.Kind.UPDATED));
		} catch (DbException ignored) {
		}
	}

	@Override
	public int getUnreadCount(byte[] groupId) {
		String hex = toHexString(groupId);
		try {
			org.zerionproject.core.api.settings.Settings s =
					settingsManager.getSettings(UNREAD_NAMESPACE);
			return s.getInt(hex, 0);
		} catch (DbException ignored) {
			return 0;
		}
	}

	private void lowerUnread(byte[] groupId, int by) {
		String hex = toHexString(groupId);
		try {
			boolean changed = db.transactionWithResult(false, txn -> {
				Settings cur = settingsManager.getSettings(txn,
						UNREAD_NAMESPACE);
				int current = cur.getInt(hex, 0);
				if (current == 0) return false;
				Settings upd = new Settings();
				upd.putInt(hex, Math.max(0, current - by));
				settingsManager.mergeSettings(txn, upd, UNREAD_NAMESPACE);
				return true;
			});
			if (!changed) return;
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(groupId,
							org.zerionproject.app.api.messaging.event
									.GroupTrLocalStateChangedEvent.Kind.UPDATED));
		} catch (DbException ignored) {
		}
	}

	@Override
	public void markGroupRead(byte[] groupId) {
		removals.noteRead(groupId);
		String hex = toHexString(groupId);
		try {
			boolean changed = db.transactionWithResult(false, txn -> {
				org.zerionproject.core.api.settings.Settings cur =
						settingsManager.getSettings(txn, UNREAD_NAMESPACE);
				if (cur.getInt(hex, 0) == 0) return false;
				org.zerionproject.core.api.settings.Settings upd =
						new org.zerionproject.core.api.settings.Settings();
				upd.putInt(hex, 0);
				settingsManager.mergeSettings(txn, upd, UNREAD_NAMESPACE);
				return true;
			});
			if (!changed) return;
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(groupId,
							org.zerionproject.app.api.messaging.event
									.GroupTrLocalStateChangedEvent.Kind.UPDATED));
		} catch (DbException ignored) {
		}
	}

	@Override
	public java.util.List<GroupTrPost> getRecentPosts(byte[] groupId) {
		String key = toHexString(groupId);
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			java.util.ArrayDeque<GroupTrPost> q = posts.queue(key);
			if (!posts.isHistoryLoaded(key) || q == null || q.isEmpty()) {
				try {
					loadHistoryIntoCache(groupId);
					posts.markHistoryLoaded(key);
				} catch (DbException ex) {
				}
				q = posts.queue(key);
			}
			if (q == null) return java.util.Collections.emptyList();
			long now = clock.currentTimeMillis();
			synchronized (q) {
				q.removeIf(p -> p.isExpiredAt(now));
				return new ArrayList<>(q);
			}
		} finally {
			lock.unlock();
		}
	}

	static final long BODY_KIND_UNKNOWN = 0L;

	@Override
	@Nullable
	public GroupTrPostSummary getLatestPostSummary(byte[] groupId)
			throws DbException {
		String key = toHexString(groupId);
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			long generation = posts.summaryGeneration();
			GroupTrState state = getGroup(groupId);
			if (state == null) return null;
			long now = clock.currentTimeMillis();
			GroupTrPostSummary cached = newestCached(key, state, now);
			if (posts.isHistoryLoaded(key)) return cached;
			String members = membershipKey(state);
			GroupTrPostCache.Remembered r = posts.remembered(key);
			if (r != null && r.members.equals(members)
					&& (r.summary == null || !r.summary.isExpiredAt(now))) {
				return newer(r.summary, cached);
			}
			StoredSummary stored =
					newestStored(groupId, state, localKeyIn(state), now);
			GroupTrPostSummary newest = newer(stored.summary, cached);
			if (newest != null || stored.certain) {
				posts.remember(key, newest, members, generation);
			}
			return newest;
		} finally {
			lock.unlock();
		}
	}

	@Nullable
	private static GroupTrPostSummary newer(@Nullable GroupTrPostSummary a,
			@Nullable GroupTrPostSummary b) {
		if (a == null) return b;
		if (b == null) return a;
		return b.getTimestamp() > a.getTimestamp() ? b : a;
	}

	private String membershipKey(GroupTrState s) {
		java.util.List<byte[]> parts = new ArrayList<>();
		parts.add(java.nio.ByteBuffer.allocate(9).putLong(s.getEpoch())
				.put((byte) (s.isDissolved() ? 1 : 0)).array());
		parts.add(s.getCreatorPubKey());
		for (GroupTrMember m : s.getMembers()) parts.add(m.getPubKey());
		return toHexString(crypto.hash("org.zerionproject/GROUP_SUMMARY_KEY",
				parts.toArray(new byte[0][])));
	}

	private void rememberDelivered(String key, GroupTrPost p,
			@Nullable GroupTrPostCache.Remembered before, long generation) {
		if (before == null) return;
		GroupTrPostSummary delivered = summarise(p);
		posts.remember(key, newer(before.summary, delivered), before.members,
				generation);
	}

	@Nullable
	private GroupTrPostSummary newestCached(String key, GroupTrState state,
			long now) {
		java.util.ArrayDeque<GroupTrPost> q = posts.queue(key);
		if (q == null) return null;
		GroupTrPost newest = null;
		synchronized (q) {
			for (GroupTrPost p : q) {
				if (p.isExpiredAt(now)) continue;
				if (!p.isLocal()
						&& !isMemberOrCreator(state, p.getSenderPubKey())) {
					continue;
				}
				if (newest == null
						|| p.getShownTime() >= newest.getShownTime()) {
					newest = p;
				}
			}
		}
		return newest == null ? null : summarise(newest);
	}

	private static GroupTrPostSummary summarise(GroupTrPost p) {
		byte[] body = p.getBody();
		if (body == null) body = new byte[0];
		GroupTrPostSummary.Kind kind = summaryKindOf(body);
		return new GroupTrPostSummary(p.getSenderPubKey(), p.getSenderName(),
				kind, summaryText(kind, body), p.getShownTime(),
				p.getExpiryTime());
	}

	private static final class StoredSummary {

		@Nullable
		private final GroupTrPostSummary summary;
		private final boolean certain;

		private StoredSummary(@Nullable GroupTrPostSummary summary,
				boolean certain) {
			this.summary = summary;
			this.certain = certain;
		}
	}

	private static final class Candidate {

		private final MessageId id;
		private final BdfDictionary meta;
		private final StoredRecord record;
		private final boolean unchecked;

		private Candidate(MessageId id, BdfDictionary meta,
				StoredRecord record, boolean unchecked) {
			this.id = id;
			this.meta = meta;
			this.record = record;
			this.unchecked = unchecked;
		}
	}

	private StoredSummary newestStored(byte[] groupId, GroupTrState state,
			byte[] localPub, long now) throws DbException {
		java.util.List<Candidate> candidates = new ArrayList<>();
		db.transaction(true, txn -> {
			BdfDictionary query = new BdfDictionary();
			query.put("messageType", 32L);
			query.put("groupId", groupId);
			Reach reach = reach(txn, state);
			java.util.List<Contact> holders =
					new ArrayList<>(contactManager.getContacts(txn));
			holders.add(null);
			for (Contact c : holders) {
				byte[] deliverer;
				Collection<MessageId> ids;
				if (c == null) {
					deliverer = NO_KEY;
					BdfDictionary own = new BdfDictionary(query);
					own.put("groupSenderPubKey", localPub);
					ids = keptUnshared(txn, own);
				} else {
					org.zerionproject.core.api.sync.GroupId cg =
							messagingManager.getContactGroup(c).getId();
					deliverer = reach.keyOrNone(c.getId());
					try {
						ids = clientHelper.getMessageIds(txn, cg, query);
					} catch (FormatException ex) {
						continue;
					}
				}
				for (MessageId id : ids) {
					BdfDictionary meta = readStoredMetadata(txn, id);
					if (meta == null) continue;
					StoredRecord r;
					try {
						r = parseStoredPost(groupId, meta, localPub);
					} catch (FormatException ex) {
						continue;
					}
					if (r == null || now >= r.expiryTime()) continue;
					boolean local = r.post.isLocal();
					if (r.state != null && r.state
							!= MessagingManager.GROUP_POST_STATE_ACCEPTED) {
						continue;
					}
					if (!local && !groupPostDeliveryAccepted(state,
							r.post.getSenderPubKey(), deliverer)) {
						continue;
					}
					candidates.add(new Candidate(id, meta, r,
							r.state == null && !local));
				}
			}
		});
		candidates.sort((a, b) -> Long.compare(
				b.record.post.getShownTime(), a.record.post.getShownTime()));
		boolean certain = true;
		for (Candidate c : candidates) {
			if (c.unchecked && !checksOut(state, c.record)) continue;
			GroupTrPostSummary s = summariseStored(c);
			if (s != null) return new StoredSummary(s, true);
			certain = false;
		}
		return new StoredSummary(null, certain);
	}

	private boolean checksOut(GroupTrState s, StoredRecord r)
			throws DbException {
		byte[] sender = r.post.getSenderPubKey();
		if (!hasHybridSignatureLength(r.sig)) return false;
		if (mlDsaIn(s, sender) == null) return false;
		return r.sig != null && verifyIn(s, r.sig,
				"org.zerionproject/GROUP_POST", storedPostSignedInput(r),
				sender);
	}

	@Nullable
	private GroupTrPostSummary summariseStored(Candidate c)
			throws DbException {
		StoredRecord r = c.record;
		Long code;
		try {
			code = c.meta.getOptionalLong(
					GroupTrConstants.MSG_KEY_GROUP_BODY_KIND);
		} catch (FormatException ex) {
			code = null;
		}
		if (code != null) {
			GroupTrPostSummary.Kind known = kindOfCode(code);
			if (known != GroupTrPostSummary.Kind.TEXT) {
				return new GroupTrPostSummary(r.post.getSenderPubKey(),
						r.post.getSenderName(), known, "",
						r.post.getShownTime(), r.expiryTime());
			}
		}
		byte[] body = r.post.getBody();
		if (body == null) body = readStoredBody(c.id);
		if (body == null) return null;
		if (code == null) recordKind(c.id, body);
		GroupTrPostSummary.Kind kind = summaryKindOf(body);
		return new GroupTrPostSummary(r.post.getSenderPubKey(),
				r.post.getSenderName(), kind, summaryText(kind, body),
				r.post.getShownTime(), r.expiryTime());
	}

	private void recordKind(MessageId id, byte[] body) {
		BdfDictionary update = new BdfDictionary();
		update.put(GroupTrConstants.MSG_KEY_GROUP_BODY_KIND, kindCode(body));
		try {
			db.transaction(false, txn ->
					clientHelper.mergeMessageMetadata(txn, id, update));
		} catch (DbException | FormatException ex) {
		}
	}

	static GroupTrPostSummary.Kind summaryKindOf(byte[] body) {
		if (body.length < 3 || body[0] != GroupTrBody.MAGIC_BYTE
				|| body[1] != GroupTrBody.VERSION_1) {
			return GroupTrPostSummary.Kind.TEXT;
		}
		switch (body[2]) {
			case GroupTrBody.TYPE_TEXT:
			case GroupTrBody.TYPE_REPLY:
				return GroupTrPostSummary.Kind.TEXT;
			case GroupTrBody.TYPE_VOICE:
				return GroupTrPostSummary.Kind.VOICE;
			case GroupTrBody.TYPE_IMAGE:
				return GroupTrPostSummary.Kind.IMAGE;
			case GroupTrBody.TYPE_VIDEO:
				return GroupTrPostSummary.Kind.VIDEO;
			default:
				return GroupTrPostSummary.Kind.MEDIA;
		}
	}

	static long kindCode(byte[] body) {
		switch (summaryKindOf(body)) {
			case TEXT:
				return GroupTrBody.TYPE_TEXT;
			case VOICE:
				return GroupTrBody.TYPE_VOICE;
			case IMAGE:
				return GroupTrBody.TYPE_IMAGE;
			case VIDEO:
				return GroupTrBody.TYPE_VIDEO;
			default:
				return BODY_KIND_UNKNOWN;
		}
	}

	static GroupTrPostSummary.Kind kindOfCode(long code) {
		if (code == GroupTrBody.TYPE_TEXT || code == GroupTrBody.TYPE_REPLY) {
			return GroupTrPostSummary.Kind.TEXT;
		}
		if (code == GroupTrBody.TYPE_VOICE) return GroupTrPostSummary.Kind.VOICE;
		if (code == GroupTrBody.TYPE_IMAGE) return GroupTrPostSummary.Kind.IMAGE;
		if (code == GroupTrBody.TYPE_VIDEO) return GroupTrPostSummary.Kind.VIDEO;
		return GroupTrPostSummary.Kind.MEDIA;
	}

	private static String summaryText(GroupTrPostSummary.Kind kind,
			byte[] body) {
		if (kind != GroupTrPostSummary.Kind.TEXT) return "";
		return GroupTrBody.parse(body).text;
	}

	static boolean groupPostDeliveryAccepted(@Nullable GroupTrState s,
			byte[] signerPubKey, byte[] deliveringPubKey) {
		if (s != null && s.usesGroupKeys()
				&& !Arrays.equals(signerPubKey, deliveringPubKey)
				&& !Arrays.equals(deliveringPubKey, s.getCreatorPubKey())) {
			return false;
		}
		return isMemberOrCreator(s, signerPubKey)
				&& isMemberOrCreator(s, deliveringPubKey);
	}

	private static boolean isMemberOrCreator(@Nullable GroupTrState s,
			byte[] pubKey) {
		if (s == null || s.isDissolved()) return false;
		if (Arrays.equals(pubKey, s.getCreatorPubKey())) return true;
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), pubKey)) return true;
		}
		return false;
	}

	static boolean listedUnderIncognitoName(GroupTrState s, byte[] pubKey) {
		if (s.isDissolved()) return false;
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), pubKey)) {
				String name = m.getName();
				return name != null
						&& GroupTrIncognitoNames.isIncognitoName(name.trim());
			}
		}
		return false;
	}

	private void loadHistoryIntoCache(byte[] groupId) throws DbException {
		String key = toHexString(groupId);
		java.util.ArrayDeque<GroupTrPost> q = posts.queueFor(key);
		java.util.Set<GroupTrPost> cachedBefore =
				java.util.Collections.newSetFromMap(
						new java.util.IdentityHashMap<>());
		java.util.List<GroupTrPost> preexistingLocal =
				new java.util.ArrayList<>();
		synchronized (q) {
			for (GroupTrPost p : q) {
				cachedBefore.add(p);
				if (p.isLocal()) preexistingLocal.add(p);
			}
		}
		GroupTrState state = getGroup(groupId);
		long now = clock.currentTimeMillis();
		byte[][] localPub = new byte[1][];
		java.util.List<MessageId> ids = new java.util.ArrayList<>();
		java.util.List<byte[]> deliverers = new java.util.ArrayList<>();
		java.util.List<Contact> holders = new java.util.ArrayList<>();
		java.util.Map<ContactId, byte[]> holderKeys = new HashMap<>();
		db.transaction(true, txn -> {
			try {
				localPub[0] = state != null ? localKeyIn(txn, state)
						: localKeyIn(txn, groupId);
			} catch (DbException ex) {
				localPub[0] = new byte[0];
			}
			Reach reach = state != null ? reach(txn, state) : null;
			BdfDictionary query = new BdfDictionary();
			query.put("messageType", 32L);
			query.put("groupId", groupId);
			BdfDictionary ownQuery = new BdfDictionary();
			ownQuery.put("messageType", 32L);
			ownQuery.put("groupId", groupId);
			ownQuery.put("groupSenderPubKey", localPub[0]);
			for (Contact c : contactManager.getContacts(txn)) {
				org.zerionproject.core.api.sync.GroupId cg =
						messagingManager.getContactGroup(c).getId();
				byte[] deliverer = reach == null ? NO_KEY
						: reach.keyOrNone(c.getId());
				if (deliverer != NO_KEY) holderKeys.put(c.getId(), deliverer);
				BdfDictionary asked =
						isMemberOrCreator(state, deliverer) ? query : ownQuery;
				try {
					for (MessageId m
							: clientHelper.getMessageIds(txn, cg, asked)) {
						ids.add(m);
						deliverers.add(deliverer);
						holders.add(c);
					}
				} catch (FormatException ex) {
				}
			}
			for (MessageId m : keptUnshared(txn, ownQuery)) {
				ids.add(m);
				deliverers.add(NO_KEY);
				holders.add(null);
			}
		});
		java.util.List<StoredPost> stored = new java.util.ArrayList<>();
		java.util.Map<String, StoredPost> localCopies =
				new java.util.HashMap<>();
		java.util.Set<String> seenRemoteCopies = new java.util.HashSet<>();
		java.util.Map<String, Integer> senderIds = new java.util.HashMap<>();
		java.util.List<byte[]> senderKeys = new java.util.ArrayList<>();
		java.util.List<MessageId> undecided = new java.util.ArrayList<>();
		java.util.List<byte[]> undecidedDeliverers =
				new java.util.ArrayList<>();
		readStoredPosts(ids, (i, meta) -> {
			StoredRecord r = parseStoredPost(groupId, meta, localPub[0]);
			if (r == null) return;
			GroupTrPost p = r.post;
			if (now >= r.expiryTime()) return;
			boolean checked;
			if (p.isLocal() && (r.state == null || r.state
					== MessagingManager.GROUP_POST_STATE_ACCEPTED)) {
				String dedupKey = p.getTimestamp() + ":" + p.getEpoch() + ":"
						+ toHexString(r.bodyHash);
				StoredPost first = localCopies.get(dedupKey);
				if (first != null) {
					if (first.otherCopies == null) {
						first.otherCopies = new java.util.ArrayList<>(2);
						first.otherHolders = new java.util.ArrayList<>(2);
						first.otherFlooded = new java.util.BitSet();
					}
					if (floodedOverMesh(meta)) {
						first.otherFlooded.set(first.otherCopies.size());
					}
					first.otherCopies.add(ids.get(i));
					first.otherHolders.add(holders.get(i));
					return;
				}
				checked = true;
			} else if (r.state != null && r.state
					!= MessagingManager.GROUP_POST_STATE_ACCEPTED) {
				undecided.add(ids.get(i));
				undecidedDeliverers.add(deliverers.get(i));
				return;
			} else if (!groupPostDeliveryAccepted(state, p.getSenderPubKey(),
					deliverers.get(i))
					|| !seenRemoteCopies.add(storedCopyIdentity(r))) {
				return;
			} else if (r.state != null) {
				checked = true;
			} else if (!hasHybridSignatureLength(r.sig)) {
				return;
			} else {
				checked = false;
			}
			int sender = senderId(senderIds, p.getSenderPubKey());
			if (sender == senderKeys.size()) {
				senderKeys.add(p.getSenderPubKey());
			}
			StoredPost sp = new StoredPost(ids.get(i), p.getShownTime(),
					stored.size(), sender, r.bodyLength, checked);
			stored.add(sp);
			if (p.isLocal()) {
				sp.holder = holders.get(i);
				sp.flooded = floodedOverMesh(meta);
				localCopies.put(p.getTimestamp() + ":" + p.getEpoch() + ":"
						+ toHexString(r.bodyHash), sp);
			}
		});
		ids.clear();
		deliverers.clear();
		holders.clear();
		localCopies.clear();
		for (int u = 0; u < undecided.size(); u++) {
			StoredRecord r = decideStoredPost(groupId, undecided.get(u),
					undecidedDeliverers.get(u), state, now, localPub[0]);
			if (r == null || !seenRemoteCopies.add(storedCopyIdentity(r))) {
				continue;
			}
			int sender = senderId(senderIds, r.post.getSenderPubKey());
			if (sender == senderKeys.size()) {
				senderKeys.add(r.post.getSenderPubKey());
			}
			stored.add(new StoredPost(undecided.get(u),
					r.post.getShownTime(), stored.size(), sender,
					r.bodyLength, true));
		}
		undecided.clear();
		undecidedDeliverers.clear();
		seenRemoteCopies.clear();
		dropPostsBeyondTheBound(stored, senderKeys, localPub[0]);
		boolean[] unverifiable = new boolean[senderKeys.size()];
		for (int s = 0; s < senderKeys.size(); s++) {
			byte[] sender = senderKeys.get(s);
			if (Arrays.equals(sender, localPub[0])) continue;
			try {
				unverifiable[s] = (state == null
						? lookupPeerMlDsaPubKey(sender)
						: mlDsaIn(state, sender)) == null;
			} catch (DbException ex) {
				unverifiable[s] = true;
			}
		}
		stored.removeIf(sp -> !sp.checked && unverifiable[sp.sender]);
		stored.sort((a, b) -> a.timestamp != b.timestamp
				? Long.compare(a.timestamp, b.timestamp)
				: Long.compare(a.order, b.order));
		java.util.Map<GroupTrPost, StoredPost> origins =
				new java.util.IdentityHashMap<>();
		java.util.List<GroupTrPost> merged = takeStoredPosts(groupId, stored,
				senderKeys.size(), localPub[0], origins);
		for (GroupTrPost lp : preexistingLocal) addIfAbsent(merged, lp);
		synchronized (q) {
			for (GroupTrPost p : q) {
				if (!cachedBefore.contains(p)) addIfAbsent(merged, p);
			}
			merged.sort((a, b) ->
					Long.compare(a.getShownTime(), b.getShownTime()));
			java.util.ArrayDeque<GroupTrPost> next =
					new java.util.ArrayDeque<>(merged);
			capCache(next);
			q.clear();
			q.addAll(next);
		}
		posts.capTotal(key);
		java.util.Set<String> held = new java.util.HashSet<>();
		synchronized (q) {
			for (GroupTrPost p : q) {
				byte[] id = p.getPostId();
				if (!p.isLocal() || id == null) continue;
				held.add(toHexString(id));
				StoredPost sp = origins.get(p);
				if (sp != null) noteStoredCopies(groupId, id, sp, holderKeys);
			}
		}
		origins.clear();
		ownCopies.retain(key, held);
	}

	private void noteStoredCopies(byte[] groupId, byte[] postId,
			StoredPost sp, java.util.Map<ContactId, byte[]> holderKeys) {
		if (sp.holder != null) {
			noteOwnCopy(groupId, postId, sp.holder,
					holderKeys.get(sp.holder.getId()), sp.id, sp.flooded);
		}
		List<MessageId> others = sp.otherCopies;
		List<Contact> holders = sp.otherHolders;
		java.util.BitSet flooded = sp.otherFlooded;
		if (others == null || holders == null || flooded == null) return;
		for (int i = 0; i < others.size() && i < holders.size(); i++) {
			if (holders.get(i) == null) continue;
			noteOwnCopy(groupId, postId, holders.get(i),
					holderKeys.get(holders.get(i).getId()), others.get(i),
					flooded.get(i));
		}
	}

	private void dropPostsBeyondTheBound(java.util.List<StoredPost> stored,
			java.util.List<byte[]> senderKeys, byte[] localPub) {
		int[] accepted = new int[senderKeys.size()];
		java.util.List<MessageId> drop = new ArrayList<>();
		for (int i = stored.size() - 1; i >= 0; i--) {
			StoredPost sp = stored.get(i);
			if (!sp.checked) continue;
			if (Arrays.equals(senderKeys.get(sp.sender), localPub)) continue;
			if (++accepted[sp.sender] > MAX_CACHED_POSTS_PER_GROUP) {
				drop.add(sp.id);
				stored.remove(i);
			}
		}
		for (MessageId id : drop) removeStored(id);
	}

	@Nullable
	private StoredRecord decideStoredPost(byte[] groupId, MessageId id,
			byte[] deliverer, @Nullable GroupTrState state, long now,
			byte[] localPub) throws DbException {
		if (state == null) return null;
		BdfDictionary meta = db.transactionWithNullableResult(true,
				txn -> readStoredMetadata(txn, id));
		if (meta == null) return null;
		StoredRecord r;
		byte[] body;
		try {
			r = parseStoredPost(groupId, meta, localPub);
			if (r == null) return null;
			body = r.post.getBody();
			if (body == null) body = readStoredBody(id);
		} catch (FormatException ex) {
			removeStored(id);
			return null;
		}
		if (body == null || r.sig == null) {
			removeStored(id);
			return null;
		}
		byte[] signedInput = storedPostSignedInput(r);
		byte[] identity = postIdentity(signedInput);
		if (removals.dropsArrival(groupId, identity,
				r.post.getSenderPubKey())) {
			removeStored(id);
			return null;
		}
		GroupTrPost p = new GroupTrPost(groupId, r.post.getSenderPubKey(),
				r.post.getSenderName(), body, r.post.getTimestamp(),
				r.post.getEpoch(), false, effectiveTtl(
						r.post.getAutoDeleteTimerMs(),
						state.getDefaultAutoDeleteTimerMs()),
				r.post.getTimerStart(), identity);
		Verdict v = decide(state, p, r.sig, signedInput, deliverer, now);
		if (v == Verdict.REFUSED) {
			removeStored(id);
			return null;
		}
		if (v != Verdict.ACCEPTED) return null;
		if (!markGroupPostSeen(groupId, identity)) {
			removeStored(id);
			return null;
		}
		markAccepted(id, p);
		announceAccepted(p, now);
		return new StoredRecord(p, r.sig, r.bodyHash, r.bodyLength,
				MessagingManager.GROUP_POST_STATE_ACCEPTED,
				p.getAutoDeleteTimerMs());
	}

	@Nullable
	private byte[] readStoredBody(MessageId id) throws DbException {
		try {
			return db.transactionWithNullableResult(true, txn -> {
				try {
					return clientHelper.getMessageAsList(txn, id).getRaw(5);
				} catch (org.zerionproject.core.api.db.NoSuchMessageException
						| FormatException ex) {
					return null;
				}
			});
		} catch (org.zerionproject.core.api.db.MessageDeletedException ex) {
			return null;
		}
	}

	private java.util.List<GroupTrPost> takeStoredPosts(byte[] groupId,
			java.util.List<StoredPost> stored, int senderCount,
			byte[] localPub) throws DbException {
		return takeStoredPosts(groupId, stored, senderCount, localPub,
				new java.util.IdentityHashMap<>());
	}

	private java.util.List<GroupTrPost> takeStoredPosts(byte[] groupId,
			java.util.List<StoredPost> stored, int senderCount,
			byte[] localPub, java.util.Map<GroupTrPost, StoredPost> origins)
			throws DbException {
		int n = stored.size();
		int[] olderOfSender = new int[n];
		int[] nextOfSender = new int[senderCount];
		int[] postsOfSender = new int[senderCount];
		Arrays.fill(nextOfSender, -1);
		for (int i = 0; i < n; i++) {
			int s = stored.get(i).sender;
			olderOfSender[i] = nextOfSender[s];
			nextOfSender[s] = i;
			postsOfSender[s]++;
		}
		int[][] candidates = new int[senderCount][];
		int[] candidateCount = new int[senderCount];
		for (int s = 0; s < senderCount; s++) {
			candidates[s] = new int[Math.min(postsOfSender[s],
					MAX_CACHED_POSTS_PER_GROUP)];
			while (candidateCount[s] < candidates[s].length) {
				candidates[s][candidateCount[s]++] = nextOfSender[s];
				nextOfSender[s] = olderOfSender[nextOfSender[s]];
			}
		}
		int capacity = MAX_CACHED_POSTS_PER_GROUP + senderCount;
		int[] at = new int[capacity];
		int[] senders = new int[capacity];
		long[] sizes = new long[capacity];
		GroupTrPost[] chosen = new GroupTrPost[capacity];
		int[] heldAt = new int[capacity];
		GroupTrPost[] held = new GroupTrPost[capacity];
		int heldCount = 0;
		int[] refusedAt = new int[capacity];
		int[] refusedSender = new int[capacity];
		int[] sendersWithCount = new int[MAX_CACHED_POSTS_PER_GROUP + 1];
		boolean complete = false;
		while (!complete) {
			int level = choiceLevel(candidateCount, sendersWithCount);
			int m = 0;
			for (int s = 0; s < senderCount; s++) {
				int take = Math.min(candidateCount[s], level);
				System.arraycopy(candidates[s], 0, at, m, take);
				m += take;
			}
			Arrays.sort(at, 0, m);
			for (int k = 0; k < m; k++) {
				StoredPost sp = stored.get(at[k]);
				senders[k] = sp.sender;
				sizes[k] = sp.size;
			}
			boolean[] keep = keepWithinGroupBounds(senders, sizes, m);
			int h = 0;
			for (int k = 0; k < m; k++) {
				while (h < heldCount && heldAt[h] < at[k]) h++;
				if (keep[k] && h < heldCount && heldAt[h] == at[k]) {
					chosen[k] = held[h];
				}
			}
			Arrays.fill(held, 0, heldCount, null);
			complete = true;
			int refusals = 0;
			for (int k = m - 1; k >= 0; k--) {
				if (!keep[k] || chosen[k] != null) continue;
				chosen[k] = readCheckedPost(groupId, stored.get(at[k]),
						localPub);
				if (chosen[k] == null) {
					refusedAt[refusals] = at[k];
					refusedSender[refusals++] = senders[k];
					complete = false;
				}
			}
			heldCount = 0;
			for (int k = 0; k < m; k++) {
				if (chosen[k] == null) continue;
				heldAt[heldCount] = at[k];
				held[heldCount++] = chosen[k];
				chosen[k] = null;
			}
			for (int r = 0; r < refusals; r++) {
				int s = refusedSender[r];
				int[] c = candidates[s];
				int j = 0;
				while (c[j] != refusedAt[r]) j++;
				System.arraycopy(c, j + 1, c, j, candidateCount[s] - j - 1);
				candidateCount[s]--;
				if (nextOfSender[s] >= 0) {
					c[candidateCount[s]++] = nextOfSender[s];
					nextOfSender[s] = olderOfSender[nextOfSender[s]];
				}
			}
		}
		java.util.List<GroupTrPost> out = new java.util.ArrayList<>(heldCount);
		for (int k = 0; k < heldCount; k++) {
			out.add(held[k]);
			if (held[k].isLocal()) origins.put(held[k], stored.get(heldAt[k]));
		}
		return out;
	}

	private static int choiceLevel(int[] candidateCount,
			int[] sendersWithCount) {
		Arrays.fill(sendersWithCount, 0);
		long total = 0;
		for (int c : candidateCount) {
			sendersWithCount[c]++;
			total += c;
		}
		if (total <= MAX_CACHED_POSTS_PER_GROUP) {
			return MAX_CACHED_POSTS_PER_GROUP;
		}
		int sendersBeyond = candidateCount.length - sendersWithCount[0];
		long reached = 0;
		for (int level = 1; level < MAX_CACHED_POSTS_PER_GROUP; level++) {
			reached += sendersBeyond;
			if (reached >= MAX_CACHED_POSTS_PER_GROUP) return level;
			sendersBeyond -= sendersWithCount[level];
		}
		return MAX_CACHED_POSTS_PER_GROUP;
	}

	private static boolean hasHybridSignatureLength(@Nullable byte[] sig) {
		return sig != null && sig.length == org.zerionproject.core.api.crypto
				.PostQuantumConstants.HYBRID_SIGNATURE_BYTES;
	}

	private static void addIfAbsent(java.util.List<GroupTrPost> posts,
			GroupTrPost p) {
		for (GroupTrPost o : posts) {
			if (isSamePost(o, p)) return;
		}
		posts.add(p);
	}

	@Nullable
	private GroupTrPost readCheckedPost(byte[] groupId, StoredPost sp,
			byte[] localPub) throws DbException {
		GroupTrPost p = readStoredPost(groupId, sp.id, sp.checked, localPub);
		if (p != null || sp.otherCopies == null) return p;
		for (MessageId copy : sp.otherCopies) {
			p = readStoredPost(groupId, copy, true, localPub);
			if (p != null) return p;
		}
		return null;
	}

	@Nullable
	private GroupTrPost readStoredPost(byte[] groupId, MessageId id,
			boolean checked, byte[] localPub) throws DbException {
		BdfDictionary meta = db.transactionWithNullableResult(true,
				txn -> readStoredMetadata(txn, id));
		if (meta == null) return null;
		StoredRecord r;
		try {
			r = parseStoredPost(groupId, meta, localPub);
		} catch (FormatException ex) {
			return null;
		}
		if (r == null) return null;
		GroupTrPost p = r.post;
		byte[] body = p.getBody();
		if (body == null) body = readStoredBody(id);
		if (body == null) return null;
		byte[] signedInput = storedPostSignedInput(r);
		GroupTrPost shown = new GroupTrPost(groupId, p.getSenderPubKey(),
				p.getSenderName(), body, p.getTimestamp(), p.getEpoch(),
				p.isLocal(), r.effectiveTtl, p.getTimerStart(),
				postIdentity(signedInput));
		if (checked || p.isLocal()) return shown;
		if (r.sig == null || r.sig.length == 0
				|| !verifyInGroup(groupId, r.sig,
				"org.zerionproject/GROUP_POST", signedInput,
				p.getSenderPubKey())) {
			removeStored(id);
			return null;
		}
		return shown;
	}

	private byte[] storedPostSignedInput(StoredRecord r) {
		GroupTrPost p = r.post;
		return buildGroupPostSignedInput(p.getGroupId(), (int) p.getEpoch(),
				p.getSenderPubKey(), p.getSenderName(), r.bodyHash,
				p.getTimestamp(), p.getAutoDeleteTimerMs());
	}

	private String storedCopyIdentity(StoredRecord r) {
		byte[] sig = r.sig == null ? new byte[0] : r.sig;
		return toHexString(crypto.hash("org.zerionproject/GROUP_POST_SEEN",
				storedPostSignedInput(r), sig));
	}

	private void readStoredPosts(java.util.List<MessageId> ids,
			StoredPostVisitor visitor) throws DbException {
		for (int from = 0; from < ids.size(); from += STORED_POSTS_PER_READ) {
			int start = from;
			int end = Math.min(ids.size(), from + STORED_POSTS_PER_READ);
			db.transaction(true, txn -> {
				for (int i = start; i < end; i++) {
					BdfDictionary meta = readStoredMetadata(txn, ids.get(i));
					if (meta == null) continue;
					try {
						visitor.visit(i, meta);
					} catch (FormatException ex) {
					}
				}
			});
		}
	}

	@Nullable
	private BdfDictionary readStoredMetadata(Transaction txn, MessageId id)
			throws DbException {
		try {
			return clientHelper.getMessageMetadataAsDictionary(txn, id);
		} catch (org.zerionproject.core.api.db.NoSuchMessageException
				| FormatException ex) {
			return null;
		}
	}

	@Nullable
	private StoredRecord parseStoredPost(byte[] groupId,
			BdfDictionary meta, byte[] localPub) throws FormatException {
		Integer mt = meta.getOptionalInt("messageType");
		if (mt == null || mt != 32) return null;
		byte[] gid = meta.getOptionalRaw("groupId");
		if (gid == null || !Arrays.equals(gid, groupId)) return null;
		long epoch = meta.getLong("groupEpoch", 0L);
		byte[] senderPub = meta.getRaw("groupSenderPubKey");
		String senderName = meta.getOptionalString("groupSenderName");
		if (senderName == null) senderName = "";
		byte[] body = meta.getOptionalRaw("groupCiphertext");
		byte[] bodyHash = meta.getOptionalRaw(
				MessagingManager.MSG_KEY_GROUP_BODY_HASH);
		if (bodyHash == null) {
			if (body == null) throw new FormatException();
			bodyHash = bodyHash(body);
		}
		long bodyLength = storedBodyLength(meta);
		long ts = meta.getLong("timestamp", 0L);
		long ttl = meta.getLong("autoDeleteTimer", 0L);
		long effective = meta.getLong(
				MessagingManager.MSG_KEY_GROUP_EFFECTIVE_TTL, ttl);
		byte[] recordSig = meta.getOptionalRaw("groupRecordSig");
		Long state = meta.getOptionalLong(
				MessagingManager.MSG_KEY_GROUP_POST_STATE);
		boolean local = Arrays.equals(senderPub, localPub);
		long timerStart = local ? ts : meta.getLong(
				MessagingManager.MSG_KEY_GROUP_RECEIVED_AT, ts);
		return new StoredRecord(new GroupTrPost(groupId, senderPub,
				senderName, body, ts, epoch, local, ttl, timerStart),
				recordSig, bodyHash, bodyLength,
				state == null ? null : state.intValue(), effective);
	}

	@Override
	@Nullable
	public GroupTrState getGroup(byte[] groupId) throws DbException {
		try {
			Settings s = settingsManager.getSettings(nsOf(groupId));
			if (s.isEmpty()) return null;
			if (s.getBoolean(S_REMOVED, false)) return null;
			return deserialize(groupId, s);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	@Override
	public Collection<GroupTrState> getGroups() throws DbException {
		try {
			Settings index = settingsManager.getSettings(SETTINGS_NS_INDEX);
			String ids = index.get(S_GROUP_IDS);
			if (ids == null || ids.isEmpty()) return Collections.emptyList();
			String[] parts = ids.split(",");
			List<GroupTrState> out = new ArrayList<>(parts.length);
			for (String hex : parts) {
				if (hex.isEmpty()) continue;
				byte[] gid;
				try {
					gid = fromHexString(hex);
				} catch (RuntimeException badHex) {
					continue;
				}
				Settings gs = settingsManager.getSettings(nsOf(gid));
				if (gs.isEmpty() || gs.getBoolean(S_REMOVED, false)) continue;
				try {
					out.add(deserialize(gid, gs));
				} catch (FormatException corrupt) {
				}
			}
			return out;
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	@Override
	public GroupTrState createGroup(String name) throws DbException {
		return createGroup(name, null);
	}

	@Override
	public GroupTrState createGroup(String name,
			@Nullable String incognitoName) throws DbException {
		if (incognitoName != null
				&& !GroupTrIncognitoNames.isIncognitoName(incognitoName)) {
			throw new IllegalArgumentException();
		}
		if (!GroupTrLimits.groupNameFits(name)) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.NAME_TOO_LONG);
		}
		byte[] salt = new byte[GROUP_SALT_LENGTH];
		random.nextBytes(salt);
		long now = clock.currentTimeMillis();
		try {
			LocalAuthor la = localAuthor();
			String creatorName = incognitoName != null ? incognitoName
					: la.getName();
			GroupTrKeys.Own own = keys.generate(now);
			try {
				return createKeyed(name, salt, now, creatorName, own,
						incognitoName);
			} finally {
				own.clear();
			}
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	private GroupTrState createKeyed(String name, byte[] salt, long now,
			String creatorName, GroupTrKeys.Own own,
			@Nullable String incognitoName)
			throws DbException, FormatException {
		{
			byte[] groupId = deriveKeyedGroupId(creatorName, own.pub,
					own.mlDsa, name, salt);
			List<GroupTrMember> members = new ArrayList<>(1);
			members.add(new GroupTrMember(own.pub, creatorName, now, 0L,
					MemberRole.CREATOR, own.mlDsa));
			GroupTrState s = new GroupTrState(groupId, name, salt, own.pub,
					creatorName, now, 0L, false, members, 0L,
					GroupTrState.SCHEME_GROUP_KEYS);
			db.transaction(false, txn -> {
				try {
					persist(txn, s);
				} catch (FormatException e) {
					throw new DbException(e);
				}
				keys.store(txn, groupId, own);
				keyExchange.createSecret(txn, groupId);
				addToIndex(txn, groupId);
				if (incognitoName != null) {
					storeIncognitoName(txn, groupId, incognitoName);
				}
			});
			return s;
		}
	}

	GroupTrState createLegacyGroup(String name,
			@Nullable String incognitoName) throws DbException {
		if (incognitoName != null
				&& !GroupTrIncognitoNames.isIncognitoName(incognitoName)) {
			throw new IllegalArgumentException();
		}
		byte[] salt = new byte[GROUP_SALT_LENGTH];
		random.nextBytes(salt);
		long now = clock.currentTimeMillis();
		try {
			LocalAuthor la = localAuthor();
			byte[] creatorPub = la.getPublicKey().getEncoded();
			String creatorName = incognitoName != null ? incognitoName
					: la.getName();
			byte[] groupId = deriveGroupId(creatorName, creatorPub, name, salt);
			List<GroupTrMember> members = new ArrayList<>(1);
			members.add(new GroupTrMember(creatorPub, creatorName, now, 0L,
					MemberRole.CREATOR));
			GroupTrState s = new GroupTrState(groupId, name, salt,
					creatorPub, creatorName, now, 0L, false, members);
			db.transaction(false, txn -> {
				try {
					persist(txn, s);
				} catch (FormatException e) {
					throw new DbException(e);
				}
				addToIndex(txn, groupId);
				if (incognitoName != null) {
					storeIncognitoName(txn, groupId, incognitoName);
				}
			});
			return s;
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	@Override
	public void inviteContactToGroup(byte[] grouptrGroupId, ContactId contactId,
			byte[] contactPubKey, String contactName) throws DbException {
		GroupTrState s = getGroup(grouptrGroupId);
		if (s == null) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.GROUP_NOT_FOUND);
		}
		if (s.isDissolved()) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.GROUP_DISSOLVED);
		}
		if (s.usesGroupKeys()) {
			inviteWithGroupKey(s, contactId, contactName);
			return;
		}
		LocalAuthor la = db.transactionWithResult(true,
				identityManager::getLocalAuthor);
		byte[] creatorPub = la.getPublicKey().getEncoded();
		if (!Arrays.equals(creatorPub, s.getCreatorPubKey())) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.NOT_CREATOR);
		}
		if (Arrays.equals(creatorPub, contactPubKey)) {
			return;
		}
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), contactPubKey)) {
				return;
			}
		}
		if (s.getMembers().size() >= GroupTrConstants.MAX_GROUP_MEMBERS) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.GROUP_FULL);
		}
		requireSendableName(s);
		long timestamp = clock.currentTimeMillis();
		byte[] signed = offerSignedInputBound(grouptrGroupId, creatorPub,
				contactPubKey, timestamp, s.getName(), s.getSalt(),
				s.getCreatorName());
		byte[] sig = signOrThrow(SIGNING_LABEL_GROUPTR_INVITE_OFFER,
				signed, la.getPrivateKey());
		BdfList body = BdfList.of(
				(long) MessageTypes.GROUPTR_INVITE_OFFER,
				grouptrGroupId, s.getName(), s.getSalt(), s.getCreatorName(),
				creatorPub, timestamp, sig);
		db.transaction(false, txn -> {
			Contact c = contactManager.getContact(txn, contactId);
			dispatchToContact(txn, c, timestamp, body, true);
			persistInviteSent(txn, grouptrGroupId, contactId, contactPubKey,
					contactName, timestamp);
		});
	}

	private void inviteWithGroupKey(GroupTrState s, ContactId contactId,
			String contactName) throws DbException {
		byte[] groupId = s.getGroupId();
		GroupTrKeys.Pub mine = keys.pub(groupId);
		if (mine == null || !Arrays.equals(mine.pub, s.getCreatorPubKey())) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.NOT_CREATOR);
		}
		Contact c;
		int minor;
		byte[] bound;
		try {
			c = db.transactionWithResult(true,
					txn -> contactManager.getContact(txn, contactId));
			minor = db.transactionWithResult(true, txn -> messagingManager
					.getContactClientMinorVersion(txn, contactId));
			bound = contactKeyIn(s, contactId);
		} catch (org.zerionproject.core.api.db.NoSuchContactException ex) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.CONTACT_NOT_FOUND);
		}
		if (minor < MessagingManager.GROUP_MEMBER_KEYS_MIN_VERSION) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.CONTACT_MUST_UPDATE);
		}
		boolean underIncognitoName = bound != null
				&& listedUnderIncognitoName(s, bound);
		if (bound != null && isMemberOrCreator(s, bound)
				&& !underIncognitoName) {
			return;
		}
		if (s.getMembers().size() >= GroupTrConstants.MAX_GROUP_MEMBERS) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.GROUP_FULL);
		}
		requireSendableName(s);
		long timestamp = clock.currentTimeMillis();
		if (underIncognitoName) {
			byte[] known = c.getAuthor().getPublicKey().getEncoded();
			db.transaction(false, txn -> persistInviteSent(txn, groupId,
					contactId, known, contactName, timestamp));
			return;
		}
		GroupTrKeys.Own own = keys.own(groupId);
		if (own == null) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.NOT_CREATOR);
		}
		GroupTrKeys.Binding binding;
		byte[] sig;
		try {
			binding = bindAs(groupId, own, timestamp,
					bindingIdentitySignedFor(contactId));
			byte[] signed = offerSignedInputBound(groupId, own.pub,
					NO_INVITEE, timestamp, s.getName(), s.getSalt(),
					s.getCreatorName());
			sig = keys.sign(own, SIGNING_LABEL_GROUPTR_INVITE_OFFER, signed);
		} finally {
			own.clear();
		}
		BdfList body = BdfList.of(
				(long) MessageTypes.GROUPTR_INVITE_OFFER, groupId,
				s.getName(), s.getSalt(), s.getCreatorName(), mine.pub,
				timestamp, sig, binding.toList());
		byte[] identity = c.getAuthor().getPublicKey().getEncoded();
		db.transaction(false, txn -> {
			dispatchToContact(txn, c, timestamp, body, true);
			persistInviteSent(txn, groupId, contactId, identity, contactName,
					timestamp);
		});
	}

	@Override
	public void acceptInvite(byte[] grouptrGroupId) throws DbException {
		acceptInvite(grouptrGroupId, null);
	}

	@Override
	public boolean canAcceptIncognito(byte[] grouptrGroupId,
			boolean memberInvite) throws DbException {
		if (memberInvite) {
			return memberInvites.canAcceptIncognito(grouptrGroupId);
		}
		PendingInviteReceived pi = loadInviteReceived(grouptrGroupId);
		return pi != null && pi.keyed();
	}

	@Override
	public void acceptInvite(byte[] grouptrGroupId,
			@Nullable String incognitoName) throws DbException {
		if (incognitoName != null
				&& !GroupTrIncognitoNames.isIncognitoName(incognitoName)) {
			throw new IllegalArgumentException();
		}
		java.util.concurrent.locks.ReentrantLock lock =
				lockFor(grouptrGroupId);
		lock.lock();
		try {
			PendingInviteReceived pi = loadInviteReceived(grouptrGroupId);
			if (pi == null) return;
			if (!inviteOfferTimely(clock.currentTimeMillis(),
					pi.inviteTimestamp)) {
				removeInviteReceived(grouptrGroupId);
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.INVITE_EXPIRED);
			}
			if (incognitoName != null
					&& !canAcceptIncognito(grouptrGroupId, false)) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.INCOGNITO_NOT_SUPPORTED);
			}
			LocalAuthor la = db.transactionWithResult(true,
					identityManager::getLocalAuthor);
			GroupTrState existing = getGroup(grouptrGroupId);
			if (existing != null) {
				byte[] localPub = localKeyIn(existing);
				boolean amCurrentMember = false;
				for (GroupTrMember m : existing.getMembers()) {
					if (Arrays.equals(m.getPubKey(), localPub)) {
						amCurrentMember = true;
						break;
					}
				}
				if (amCurrentMember
						&& !inBootstrapState(existing, localPub)) {
					removeInviteReceived(grouptrGroupId);
					return;
				}
				removeFromDevice(grouptrGroupId);
			}
			if (pi.keyed()) {
				acceptWithGroupKey(grouptrGroupId, pi, la, incognitoName);
				removeInviteReceived(grouptrGroupId);
				return;
			}
			byte[] localPub = la.getPublicKey().getEncoded();
			long ts = clock.currentTimeMillis();
			byte[] signed = offerSignedInputBound(grouptrGroupId, localPub,
					pi.creatorPubKey, ts, pi.groupName, pi.salt,
					pi.creatorName);
			byte[] sig = signOrThrow(SIGNING_LABEL_GROUPTR_INVITE_ACCEPT,
					signed, la.getPrivateKey());
			BdfList body = incognitoName == null
					? BdfList.of((long) MessageTypes.GROUPTR_INVITE_ACCEPT,
							grouptrGroupId, ts, sig)
					: BdfList.of(
							(long) MessageTypes.GROUPTR_INVITE_ACCEPT_INCOGNITO,
							grouptrGroupId, ts, incognitoName, sig);
			db.transaction(false, txn -> {
				Contact c = contactManager.getContact(txn, pi.contactId);
				dispatchToContact(txn, c, ts, body, true);
			});
			materializeLocalState(grouptrGroupId, pi.creatorPubKey,
					pi.creatorName, pi.groupName, pi.salt, pi.inviteTimestamp,
					la, incognitoName);
			removeInviteReceived(grouptrGroupId);
		} finally {
			lock.unlock();
		}
	}

	private void acceptWithGroupKey(byte[] groupId, PendingInviteReceived pi,
			LocalAuthor la, @Nullable String incognitoName)
			throws DbException {
		byte[] creatorMlDsa = pi.creatorMlDsa;
		if (creatorMlDsa == null) throw new DbException();
		long ts = clock.currentTimeMillis();
		GroupTrKeys.Own own = keys.generate(ts);
		try {
			acceptKeyed(groupId, pi, la, incognitoName, creatorMlDsa, ts, own);
		} finally {
			own.clear();
		}
		mlDsaKeys.invalidate();
		eventBus.broadcast(new org.zerionproject.app.api.messaging.event
				.GroupTrLocalStateChangedEvent(groupId,
				org.zerionproject.app.api.messaging.event
						.GroupTrLocalStateChangedEvent.Kind.CREATED));
	}

	private void acceptKeyed(byte[] groupId, PendingInviteReceived pi,
			LocalAuthor la, @Nullable String incognitoName,
			byte[] creatorMlDsa, long ts, GroupTrKeys.Own own)
			throws DbException {
		GroupTrKeys.Binding binding = bindAs(groupId, own, ts,
				bindingIdentitySignedFor(pi.contactId));
		byte[] signed = offerSignedInputBound(groupId, own.pub,
				pi.creatorPubKey, ts, pi.groupName, pi.salt, pi.creatorName);
		byte[] sig = keys.sign(own, SIGNING_LABEL_GROUPTR_INVITE_ACCEPT,
				signed);
		BdfList body = incognitoName == null
				? BdfList.of((long) MessageTypes.GROUPTR_INVITE_ACCEPT,
						groupId, ts, sig, binding.toList())
				: BdfList.of(
						(long) MessageTypes.GROUPTR_INVITE_ACCEPT_INCOGNITO,
						groupId, ts, incognitoName, sig, binding.toList());
		List<GroupTrMember> members = new ArrayList<>(2);
		members.add(new GroupTrMember(pi.creatorPubKey, pi.creatorName,
				pi.inviteTimestamp, 0L, MemberRole.CREATOR, creatorMlDsa));
		members.add(new GroupTrMember(own.pub, incognitoName == null
				? la.getName() : incognitoName, pi.inviteTimestamp, 0L,
				MemberRole.MEMBER, own.mlDsa));
		GroupTrState s = new GroupTrState(groupId, pi.groupName, pi.salt,
				pi.creatorPubKey, pi.creatorName, pi.inviteTimestamp, 0L,
				false, members, 0L, GroupTrState.SCHEME_GROUP_KEYS);
		db.transaction(false, txn -> {
			Contact c = contactManager.getContact(txn, pi.contactId);
			dispatchToContact(txn, c, ts, body, true);
			try {
				persist(txn, s);
			} catch (FormatException ex) {
				throw new DbException(ex);
			}
			keys.store(txn, groupId, own);
			keys.storeBinding(txn, groupId, pi.contactId.getInt(),
					c.getAuthor().getPublicKey().getEncoded(),
					pi.creatorPubKey, creatorMlDsa, pi.bindingTimestamp);
			addToIndex(txn, groupId);
			if (incognitoName != null) {
				storeIncognitoName(txn, groupId, incognitoName);
			}
		});
	}

	@Override
	public void declineInvite(byte[] grouptrGroupId) throws DbException {
		PendingInviteReceived pi = loadInviteReceived(grouptrGroupId);
		if (pi == null) return;
		LocalAuthor la = db.transactionWithResult(true,
				identityManager::getLocalAuthor);
		byte[] localPub = la.getPublicKey().getEncoded();
		long ts = clock.currentTimeMillis();
		byte[] signed = offerSignedInputBound(grouptrGroupId, localPub,
				pi.creatorPubKey, ts, pi.groupName, pi.salt, pi.creatorName);
		byte[] sig = signOrThrow(SIGNING_LABEL_GROUPTR_INVITE_DECLINE,
				signed, la.getPrivateKey());
		BdfList body = BdfList.of(
				(long) MessageTypes.GROUPTR_INVITE_DECLINE,
				grouptrGroupId, ts, sig);
		db.transaction(false, txn -> {
			Contact c = contactManager.getContact(txn, pi.contactId);
			dispatchToContact(txn, c, ts, body, true);
		});
		removeInviteReceived(grouptrGroupId);
	}

	private void materializeLocalState(byte[] grouptrGroupId,
			byte[] creatorPubKey, String creatorName, String groupName,
			byte[] salt, long timestamp, LocalAuthor la,
			@Nullable String incognitoName) throws DbException {
		byte[] localPub = la.getPublicKey().getEncoded();
		byte[] localMlDsa = identityManager.getLocalMlDsaSigPublicKey();
		byte[] creatorMlDsa = lookupPeerMlDsaPubKey(creatorPubKey);
		List<GroupTrMember> members = new ArrayList<>(2);
		members.add(new GroupTrMember(creatorPubKey, creatorName,
				timestamp, 0L, MemberRole.CREATOR, creatorMlDsa));
		members.add(new GroupTrMember(localPub, incognitoName == null
				? la.getName() : incognitoName, timestamp, 0L,
				MemberRole.MEMBER, localMlDsa));
		GroupTrState s = new GroupTrState(grouptrGroupId, groupName, salt,
				creatorPubKey, creatorName, timestamp, 0L, false, members);
		db.transaction(false, txn -> {
			try {
				persist(txn, s);
			} catch (FormatException ex) {
				throw new DbException(ex);
			}
			addToIndex(txn, grouptrGroupId);
			if (incognitoName != null) {
				storeIncognitoName(txn, grouptrGroupId, incognitoName);
			}
		});
		eventBus.broadcast(new org.zerionproject.app.api.messaging.event
				.GroupTrLocalStateChangedEvent(grouptrGroupId,
				org.zerionproject.app.api.messaging.event
						.GroupTrLocalStateChangedEvent.Kind.CREATED));
	}

	private static byte[] offerSignedInputBound(byte[] grouptrGid,
			byte[] creatorPub, byte[] contactPub, long ts, String groupName,
			byte[] salt, String creatorName) {
		byte[] gn = groupName.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		byte[] cn = creatorName.getBytes(
				java.nio.charset.StandardCharsets.UTF_8);
		int len = 32 + 32 + 32 + 8 + 4 + gn.length + 4 + salt.length + 4
				+ cn.length;
		java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(len);
		buf.put(grouptrGid);
		buf.put(creatorPub);
		buf.put(contactPub);
		buf.putLong(ts);
		buf.putInt(gn.length);
		buf.put(gn);
		buf.putInt(salt.length);
		buf.put(salt);
		buf.putInt(cn.length);
		buf.put(cn);
		return buf.array();
	}

	private void persistInviteSent(Transaction txn, byte[] grouptrGroupId,
			ContactId contactId, byte[] contactPubKey, String contactName,
			long timestamp) throws DbException {
		try {
			BdfList list = BdfList.of(contactPubKey, contactName, timestamp);
			String hex = toHexString(clientHelper.toByteArray(list));
			Settings out = new Settings();
			out.put(toHexString(grouptrGroupId) + ":" + contactId.getInt(),
					hex);
			settingsManager.mergeSettings(txn, out,
					SETTINGS_NS_INVITES_SENT);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	@javax.annotation.Nullable
	private PendingInviteSent loadInviteSent(byte[] grouptrGroupId,
			ContactId contactId) {
		try {
			Settings s = settingsManager.getSettings(SETTINGS_NS_INVITES_SENT);
			String hex = s.get(toHexString(grouptrGroupId) + ":"
					+ contactId.getInt());
			if (hex == null || hex.isEmpty()) return null;
			return parseInviteSent(hex);
		} catch (DbException | FormatException ex) {
			return null;
		}
	}

	@Nullable
	private PendingInviteSent parseInviteSent(String hex)
			throws FormatException {
		if (hex.isEmpty()) return null;
		BdfList list = clientHelper.toList(fromHexString(hex));
		if (list.size() < 2) return null;
		byte[] contactPubKey = list.getRaw(0);
		String contactName = list.getString(1);
		long sent = list.size() > 2 ? list.getLong(2) : 0L;
		return new PendingInviteSent(contactPubKey, contactName, sent);
	}

	private void stampLegacySentInvites(Transaction txn, long now)
			throws DbException {
		Settings s = settingsManager.getSettings(txn,
				SETTINGS_NS_INVITES_SENT);
		Settings out = new Settings();
		List<String> unreadable = new ArrayList<>();
		for (Map.Entry<String, String> e : s.entrySet()) {
			String value = e.getValue();
			if (value == null || value.isEmpty()) continue;
			try {
				BdfList list = clientHelper.toList(fromHexString(value));
				if (list.size() != 2) continue;
				out.put(e.getKey(), toHexString(clientHelper.toByteArray(
						BdfList.of(list.getRaw(0), list.getString(1), now))));
			} catch (FormatException ex) {
				unreadable.add(e.getKey());
			}
		}
		if (!out.isEmpty()) {
			settingsManager.mergeSettings(txn, out, SETTINGS_NS_INVITES_SENT);
		}
		settingsManager.deleteSettings(txn, SETTINGS_NS_INVITES_SENT,
				unreadable);
	}

	static boolean sentInviteOpen(long now, long sent) {
		return sent >= 0 && sent <= now + INVITE_OFFER_FUTURE_SKEW_MS
				&& sent >= now - INVITE_OFFER_MAX_AGE_MS
				- INVITE_ANSWER_GRACE_MS;
	}

	static boolean inviteResponseTimely(long now, long sent, long answered) {
		if (!sentInviteOpen(now, sent)) return false;
		if (answered < 0) return false;
		if (answered > now + INVITE_OFFER_FUTURE_SKEW_MS) return false;
		if (answered < sent - INVITE_OFFER_FUTURE_SKEW_MS) return false;
		return answered <= sent + INVITE_OFFER_MAX_AGE_MS
				+ INVITE_OFFER_FUTURE_SKEW_MS;
	}

	@Override
	public Collection<GroupTrSentInvite> getSentInvites(byte[] groupId)
			throws DbException {
		String prefix = toHexString(groupId) + ":";
		Settings s = settingsManager.getSettings(SETTINGS_NS_INVITES_SENT);
		long now = clock.currentTimeMillis();
		List<GroupTrSentInvite> out = new ArrayList<>();
		List<String> stale = new ArrayList<>();
		for (Map.Entry<String, String> e : s.entrySet()) {
			if (!e.getKey().startsWith(prefix)) continue;
			String value = e.getValue();
			if (value == null || value.isEmpty()) {
				stale.add(e.getKey());
				continue;
			}
			try {
				PendingInviteSent pis = parseInviteSent(value);
				int contact = Integer.parseInt(
						e.getKey().substring(prefix.length()));
				if (pis == null || !sentInviteOpen(now, pis.sent)) {
					stale.add(e.getKey());
					continue;
				}
				out.add(new GroupTrSentInvite(new ContactId(contact),
						pis.contactName, pis.sent));
			} catch (FormatException | NumberFormatException ex) {
				stale.add(e.getKey());
			}
		}
		settingsManager.deleteSettings(SETTINGS_NS_INVITES_SENT, stale);
		return out;
	}

	@Override
	public void revokeInvite(byte[] groupId, ContactId contactId)
			throws DbException {
		GroupTrState s = requireWritable(groupId);
		requireLocalIsCreator(s);
		removeInviteSent(groupId, contactId);
	}

	private void removeInviteSent(byte[] grouptrGroupId, ContactId contactId)
			throws DbException {
		settingsManager.deleteSettings(SETTINGS_NS_INVITES_SENT,
				Collections.singletonList(toHexString(grouptrGroupId) + ":"
						+ contactId.getInt()));
	}

	static final int MAX_PENDING_INVITES = 64;

	private void persistInviteReceived(byte[] grouptrGroupId,
			String groupName, byte[] salt, String creatorName,
			byte[] creatorPubKey, ContactId contactId, long inviteTimestamp,
			@Nullable byte[] creatorMlDsa, long bindingTimestamp)
			throws DbException {
		if (getPendingInvites().size() >= MAX_PENDING_INVITES) return;
		try {
			BdfList list = BdfList.of(groupName, salt, creatorName,
					creatorPubKey, (long) contactId.getInt(), inviteTimestamp);
			if (creatorMlDsa != null) {
				list.add(creatorMlDsa);
				list.add(bindingTimestamp);
			}
			String hex = toHexString(clientHelper.toByteArray(list));
			Settings out = new Settings();
			out.put(toHexString(grouptrGroupId), hex);
			settingsManager.mergeSettings(out, SETTINGS_NS_OFFERS_PENDING);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	@javax.annotation.Nullable
	private PendingInviteReceived loadInviteReceived(byte[] grouptrGroupId) {
		try {
			Settings s = settingsManager.getSettings(
					SETTINGS_NS_OFFERS_PENDING);
			String hex = s.get(toHexString(grouptrGroupId));
			if (hex == null || hex.isEmpty()) return null;
			BdfList list = clientHelper.toList(fromHexString(hex));
			if (list.size() < 6) return null;
			String groupName = list.getString(0);
			byte[] salt = list.getRaw(1);
			String creatorName = list.getString(2);
			byte[] creatorPubKey = list.getRaw(3);
			int contactInt = list.getLong(4).intValue();
			long inviteTs = list.getLong(5);
			byte[] creatorMlDsa = list.size() >= 8 ? list.getRaw(6) : null;
			long bindingTs = list.size() >= 8 ? list.getLong(7) : 0L;
			return new PendingInviteReceived(groupName, salt,
					creatorName, creatorPubKey, new ContactId(contactInt),
					inviteTs, creatorMlDsa, bindingTs);
		} catch (DbException | FormatException ex) {
			return null;
		}
	}

	private void removeInviteReceived(byte[] grouptrGroupId)
			throws DbException {
		settingsManager.deleteSettings(SETTINGS_NS_OFFERS_PENDING,
				Collections.singletonList(toHexString(grouptrGroupId)));
	}

	@Override
	public Collection<GroupTrPendingInvite> getPendingInvites()
			throws DbException {
		Settings s = settingsManager.getSettings(SETTINGS_NS_OFFERS_PENDING);
		List<GroupTrPendingInvite> result = new ArrayList<>();
		List<String> stale = new ArrayList<>();
		long now = clock.currentTimeMillis();
		for (Map.Entry<String, String> e : s.entrySet()) {
			String key = e.getKey();
			String value = e.getValue();
			if (value == null || value.isEmpty()) {
				stale.add(key);
				continue;
			}
			try {
				BdfList list = clientHelper.toList(fromHexString(value));
				if (list.size() < 6) continue;
				String groupName = list.getString(0);
				String creatorName = list.getString(2);
				long inviteTs = list.getLong(5);
				if (!inviteOfferTimely(now, inviteTs)) {
					stale.add(key);
					continue;
				}
				result.add(new GroupTrPendingInvite(fromHexString(key),
						groupName, creatorName, inviteTs));
			} catch (FormatException ex) {
				stale.add(key);
			}
		}
		settingsManager.deleteSettings(SETTINGS_NS_OFFERS_PENDING, stale);
		return result;
	}

	private static final class PendingInviteSent {
		final byte[] contactPubKey;
		final String contactName;
		final long sent;

		PendingInviteSent(byte[] contactPubKey, String contactName,
				long sent) {
			this.contactPubKey = contactPubKey;
			this.contactName = contactName;
			this.sent = sent;
		}
	}

	private static final class PendingInviteReceived {
		final String groupName;
		final byte[] salt;
		final String creatorName;
		final byte[] creatorPubKey;
		final ContactId contactId;
		final long inviteTimestamp;
		@Nullable
		final byte[] creatorMlDsa;
		final long bindingTimestamp;

		PendingInviteReceived(String groupName,
				byte[] salt, String creatorName, byte[] creatorPubKey,
				ContactId contactId, long inviteTimestamp,
				@Nullable byte[] creatorMlDsa, long bindingTimestamp) {
			this.groupName = groupName;
			this.salt = salt;
			this.creatorName = creatorName;
			this.creatorPubKey = creatorPubKey;
			this.contactId = contactId;
			this.inviteTimestamp = inviteTimestamp;
			this.creatorMlDsa = creatorMlDsa;
			this.bindingTimestamp = bindingTimestamp;
		}

		boolean keyed() {
			return creatorMlDsa != null;
		}
	}

	static final long INVITE_OFFER_MAX_AGE_MS =
			7L * 24L * 60L * 60L * 1000L;
	static final long INVITE_OFFER_FUTURE_SKEW_MS = 24L * 60L * 60L * 1000L;
	static final long INVITE_ANSWER_GRACE_MS = 7L * 24L * 60L * 60L * 1000L;

	static boolean inviteOfferTimely(long now, long inviteTs) {
		if (inviteTs < 0) return false;
		if (inviteTs > now + INVITE_OFFER_FUTURE_SKEW_MS) return false;
		return inviteTs >= now - INVITE_OFFER_MAX_AGE_MS;
	}

	static boolean inBootstrapState(GroupTrState s, byte[] selfPubKey) {
		if (s.isDissolved() || s.getEpoch() != 0L) return false;
		if (s.getMembers().size() != 2) return false;
		boolean self = false;
		boolean creator = false;
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), selfPubKey)) {
				if (m.getJoinedAtEpoch() != 0L) return false;
				self = true;
			} else if (Arrays.equals(m.getPubKey(), s.getCreatorPubKey())) {
				creator = true;
			}
		}
		return self && creator;
	}

	static boolean inviteOfferAdmissible(@Nullable byte[] senderPubKey,
			byte[] creatorPubKey, @Nullable GroupTrState existing,
			byte[] selfPubKey, boolean offerAlreadyPending,
			byte[] derivedGroupId, byte[] groupId) {
		if (senderPubKey == null
				|| !Arrays.equals(senderPubKey, creatorPubKey)) return false;
		if (existing != null && !existing.isDissolved()
				&& !inBootstrapState(existing, selfPubKey)) {
			for (GroupTrMember m : existing.getMembers()) {
				if (Arrays.equals(m.getPubKey(), selfPubKey)) return false;
			}
		}
		if (offerAlreadyPending) return false;
		return Arrays.equals(derivedGroupId, groupId);
	}

	static boolean inviteResponseAdmissible(@Nullable byte[] invitedPubKey,
			@Nullable byte[] responderPubKey, @Nullable GroupTrState group) {
		if (invitedPubKey == null || responderPubKey == null) return false;
		if (!Arrays.equals(responderPubKey, invitedPubKey)) return false;
		return group != null;
	}

	private void handleGrouptrInviteOffer(
			org.zerionproject.app.api.messaging.event
					.GroupTrInviteOfferReceivedEvent ev) {
		byte[] grouptrGid = ev.getGrouptrGroupId();
		byte[] creatorPub = ev.getCreatorPubKey();
		try {
			if (!inviteOfferTimely(clock.currentTimeMillis(),
					ev.getInviteTimestamp())) return;
			BdfList binding = ev.getKeyBinding();
			if (binding != null) {
				receiveKeyedOffer(ev, GroupTrKeys.Binding.parse(binding));
				return;
			}
			byte[] senderPub = lookupSenderPubKey(ev.getContactId());
			if (senderPub == null
					|| !Arrays.equals(senderPub, creatorPub)) return;
			GroupTrState existing = getGroup(grouptrGid);
			LocalAuthor la = db.transactionWithResult(true,
					identityManager::getLocalAuthor);
			byte[] localPub = la.getPublicKey().getEncoded();
			byte[] derived = deriveGroupId(ev.getCreatorName(), creatorPub,
					ev.getGroupName(), ev.getSalt());
			if (!inviteOfferAdmissible(senderPub, creatorPub, existing,
					localPub, loadInviteReceived(grouptrGid) != null,
					derived, grouptrGid)) return;
			byte[] signed = offerSignedInputBound(grouptrGid, creatorPub,
					localPub, ev.getInviteTimestamp(), ev.getGroupName(),
					ev.getSalt(), ev.getCreatorName());
			if (!verify(ev.getRecordSig(),
					SIGNING_LABEL_GROUPTR_INVITE_OFFER, signed, creatorPub)) {
				return;
			}
			persistInviteReceived(grouptrGid, ev.getGroupName(),
					ev.getSalt(), ev.getCreatorName(), creatorPub,
					ev.getContactId(), ev.getInviteTimestamp(), null, 0L);
		} catch (DbException | FormatException ex) {
		}
	}

	private void receiveKeyedOffer(org.zerionproject.app.api.messaging.event
			.GroupTrInviteOfferReceivedEvent ev, GroupTrKeys.Binding b)
			throws DbException, FormatException {
		byte[] groupId = ev.getGrouptrGroupId();
		byte[] creatorPub = ev.getCreatorPubKey();
		if (!Arrays.equals(b.pub, creatorPub)) return;
		if (b.timestamp != ev.getInviteTimestamp()) return;
		Contact c = contactOrNull(ev.getContactId());
		if (c == null) return;
		if (!keys.verify(groupId, b, c)) return;
		byte[] derived = deriveKeyedGroupId(ev.getCreatorName(), creatorPub,
				b.mlDsa, ev.getGroupName(), ev.getSalt());
		GroupTrState existing = getGroup(groupId);
		if (existing != null && !existing.usesGroupKeys()) return;
		byte[] localPub = existing == null ? NO_KEY : localKeyIn(existing);
		if (!inviteOfferAdmissible(creatorPub, creatorPub, existing,
				localPub, loadInviteReceived(groupId) != null, derived,
				groupId)) {
			return;
		}
		byte[] signed = offerSignedInputBound(groupId, creatorPub, NO_INVITEE,
				ev.getInviteTimestamp(), ev.getGroupName(), ev.getSalt(),
				ev.getCreatorName());
		if (!keys.verifyHybrid(ev.getRecordSig(),
				SIGNING_LABEL_GROUPTR_INVITE_OFFER, signed, creatorPub,
				b.mlDsa)) {
			return;
		}
		persistInviteReceived(groupId, ev.getGroupName(), ev.getSalt(),
				ev.getCreatorName(), creatorPub, ev.getContactId(),
				ev.getInviteTimestamp(), b.mlDsa, b.timestamp);
	}

	private void handleGrouptrInviteResponse(
			org.zerionproject.app.api.messaging.event
					.GroupTrInviteResponseReceivedEvent ev) {
		byte[] grouptrGid = ev.getGrouptrGroupId();
		ContactId contactId = ev.getContactId();
		PendingInviteSent pis = loadInviteSent(grouptrGid, contactId);
		if (pis == null) return;
		byte[] responderPub = lookupSenderPubKey(contactId);
		GroupTrState s;
		try {
			s = getGroup(grouptrGid);
		} catch (DbException ex) {
			return;
		}
		if (!inviteResponseAdmissible(pis.contactPubKey, responderPub, s)) {
			return;
		}
		if (!inviteResponseTimely(clock.currentTimeMillis(), pis.sent,
				ev.getInviteTimestamp())) {
			if (!sentInviteOpen(clock.currentTimeMillis(), pis.sent)) {
				try {
					removeInviteSent(grouptrGid, contactId);
				} catch (DbException ex) {
				}
			}
			return;
		}
		if (s.usesGroupKeys()) {
			try {
				answeredWithGroupKey(ev, s, pis, responderPub);
			} catch (DbException | FormatException ex) {
			}
			return;
		}
		if (ev.getKeyBinding() != null) return;
		byte[] signed = offerSignedInputBound(grouptrGid, responderPub,
				s.getCreatorPubKey(), ev.getInviteTimestamp(),
				s.getName(), s.getSalt(), s.getCreatorName());
		String label = ev.getKind() ==
				org.zerionproject.app.api.messaging.event
						.GroupTrInviteResponseReceivedEvent.Kind.ACCEPT
				? SIGNING_LABEL_GROUPTR_INVITE_ACCEPT
				: SIGNING_LABEL_GROUPTR_INVITE_DECLINE;
		if (!verify(ev.getRecordSig(), label, signed, responderPub)) return;
		try {
			removeInviteSent(grouptrGid, contactId);
		} catch (DbException ex) {
		}
		if (ev.getKind() == org.zerionproject.app.api.messaging.event
				.GroupTrInviteResponseReceivedEvent.Kind.ACCEPT) {
			String joinerName = ev.getJoinerName();
			if (!acceptableJoinerName(joinerName)) return;
			try {
				addMember(grouptrGid, pis.contactPubKey, joinerName != null
						? joinerName : pis.contactName, null, false);
				try {
					sendMemberListSnapshot(grouptrGid);
				} catch (DbException ex) {
				}
			} catch (DbException ex) {
			}
		}
	}

	private void answeredWithGroupKey(org.zerionproject.app.api.messaging
			.event.GroupTrInviteResponseReceivedEvent ev, GroupTrState s,
			PendingInviteSent pis, byte[] responderIdentity)
			throws DbException, FormatException {
		byte[] groupId = s.getGroupId();
		ContactId contactId = ev.getContactId();
		Contact c = contactOrNull(contactId);
		if (c == null) return;
		byte[] identityMlDsa = c.getMlDsaSigPublicKey();
		if (identityMlDsa == null) return;
		if (ev.getKind() != org.zerionproject.app.api.messaging.event
				.GroupTrInviteResponseReceivedEvent.Kind.ACCEPT) {
			byte[] signed = offerSignedInputBound(groupId, responderIdentity,
					s.getCreatorPubKey(), ev.getInviteTimestamp(), s.getName(),
					s.getSalt(), s.getCreatorName());
			if (!keys.verifyHybrid(ev.getRecordSig(),
					SIGNING_LABEL_GROUPTR_INVITE_DECLINE, signed,
					responderIdentity, identityMlDsa)) {
				return;
			}
			removeInviteSent(groupId, contactId);
			return;
		}
		BdfList list = ev.getKeyBinding();
		if (list == null) return;
		GroupTrKeys.Binding b = GroupTrKeys.Binding.parse(list);
		if (!keys.verify(groupId, b, c)) return;
		if (isMemberOrCreator(s, b.pub)) return;
		byte[] signed = offerSignedInputBound(groupId, b.pub,
				s.getCreatorPubKey(), ev.getInviteTimestamp(), s.getName(),
				s.getSalt(), s.getCreatorName());
		if (!keys.verifyHybrid(ev.getRecordSig(),
				SIGNING_LABEL_GROUPTR_INVITE_ACCEPT, signed, b.pub, b.mlDsa)) {
			return;
		}
		removeInviteSent(groupId, contactId);
		db.transaction(false, txn -> keys.storeBinding(txn, groupId,
				contactId.getInt(), responderIdentity, b.pub, b.mlDsa,
				b.timestamp));
		mlDsaKeys.invalidate();
		String joinerName = ev.getJoinerName();
		if (!acceptableJoinerName(joinerName)) return;
		addMember(groupId, b.pub, joinerName != null ? joinerName
				: pis.contactName, b.mlDsa, false);
		byte[] tag = keys.removalTag(groupId, responderIdentity);
		memberInvites.forgetRemovedTag(groupId, tag);
		memberInvites.storeMemberTag(groupId, b.pub, tag);
		try {
			sendMemberListSnapshot(groupId);
		} catch (DbException ex) {
		}
	}

	@Override
	public boolean isCreator(byte[] groupId, byte[] pubKey)
			throws DbException {
		GroupTrState s = getGroup(groupId);
		return s != null
				&& Arrays.equals(s.getCreatorPubKey(), pubKey);
	}

	@Override
	public boolean isMember(byte[] groupId, byte[] pubKey)
			throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null) return false;
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), pubKey)) return true;
		}
		return false;
	}

	@Override
	public long getEpoch(byte[] groupId) throws DbException {
		GroupTrState s = getGroup(groupId);
		return s == null ? -1L : s.getEpoch();
	}

	@Override
	public boolean isDissolved(byte[] groupId) throws DbException {
		GroupTrState s = getGroup(groupId);
		return s != null && s.isDissolved();
	}

	private void handleMembershipEvent(GroupMembershipChangedEvent e) {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(e.getGroupId());
		lock.lock();
		try {
			handleMembershipEventLocked(e);
		} finally {
			lock.unlock();
		}
	}

	private void handleMembershipEventLocked(GroupMembershipChangedEvent e) {
		try {
			GroupTrState s = getGroup(e.getGroupId());
			if (s == null) return;
			byte[] senderPubKey = contactKeyIn(s, e.getContactId());
			byte[] signer = membershipEventSigner(s, e.getKind(),
					senderPubKey, e.getTargetPubKey(), e.getEpoch(),
					e.getToEpoch());
			boolean relayed = false;
			if (signer == null && relayedLeaveAccepted(s, e.getKind(),
					senderPubKey, e.getTargetPubKey(), localKeyIn(s))
					&& memberInvites.invitedBy(s.getGroupId(),
					e.getTargetPubKey(), senderPubKey)) {
				signer = e.getTargetPubKey();
				relayed = true;
			}
			if (signer == null) return;
			if (!verifyIn(s, e.getRecordSig(), SIGNING_LABEL_GROUP_MEMBERSHIP,
					e.getSignedInput(), signer)) return;
			switch (e.getKind()) {
				case MEMBER_ADDED:
					applyMemberAdded(s, e);
					break;
				case MEMBER_REMOVED:
					applyMemberRemoved(s, e);
					break;
				case MEMBER_LEFT:
					applyMemberLeft(s, e);
					if (!relayed && s.usesGroupKeys()
							&& !Arrays.equals(localKeyIn(s),
							s.getCreatorPubKey())) {
						memberInvites.forwardLeave(s, e.getContactId(),
								e.getTargetPubKey(), e.getEpoch(),
								e.getTimestamp(), e.getRecordSig());
					}
					break;
				case GROUP_DISSOLVED:
					memberInvites.forwardDissolved(s,
							e.getEpoch(), e.getTimestamp(), e.getRecordSig());
					s.setDissolved(true);
					s.setEpoch(e.getEpoch());
					persist(s);
					removeFromDevice(s.getGroupId());
					break;
				case ROLE_CHANGED:
					applyRoleChanged(s, e);
					break;
			}
		} catch (DbException | FormatException ex) {
		}
	}

	@Nullable
	static byte[] membershipEventSigner(GroupTrState s,
			GroupMembershipChangedEvent.ChangeKind kind,
			@Nullable byte[] senderPubKey, @Nullable byte[] targetPubKey,
			long epoch, long toEpoch) {
		if (s.isDissolved()) return null;
		byte[] creator = s.getCreatorPubKey();
		boolean senderIsCreator = senderPubKey != null
				&& Arrays.equals(senderPubKey, creator);
		switch (kind) {
			case MEMBER_ADDED:
				return senderIsCreator ? creator : null;
			case MEMBER_REMOVED:
				if (targetPubKey == null) return null;
				if (Arrays.equals(targetPubKey, creator)) return null;
				return senderIsCreator ? creator : null;
			case MEMBER_LEFT:
				if (targetPubKey == null) return null;
				if (Arrays.equals(targetPubKey, creator)) return null;
				if (s.usesGroupKeys() && (senderPubKey == null
						|| !Arrays.equals(senderPubKey, targetPubKey))) {
					return null;
				}
				return targetPubKey;
			case GROUP_DISSOLVED:
				return epoch > s.getEpoch() ? creator : null;
			case ROLE_CHANGED:
				return creator;
			default:
				return null;
		}
	}

	static boolean relayedLeaveAccepted(GroupTrState s,
			GroupMembershipChangedEvent.ChangeKind kind,
			@Nullable byte[] senderPubKey, @Nullable byte[] targetPubKey,
			byte[] localPubKey) {
		if (kind != GroupMembershipChangedEvent.ChangeKind.MEMBER_LEFT) {
			return false;
		}
		if (s.isDissolved() || !s.usesGroupKeys()) return false;
		byte[] creator = s.getCreatorPubKey();
		if (!Arrays.equals(localPubKey, creator)) return false;
		if (senderPubKey == null || targetPubKey == null) return false;
		if (Arrays.equals(senderPubKey, targetPubKey)
				|| Arrays.equals(senderPubKey, creator)
				|| Arrays.equals(targetPubKey, creator)) {
			return false;
		}
		boolean senderListed = false;
		boolean targetListed = false;
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), senderPubKey)) senderListed = true;
			if (Arrays.equals(m.getPubKey(), targetPubKey)) targetListed = true;
		}
		return senderListed && targetListed;
	}

	static boolean snapshotShapeAccepted(GroupTrState s, long epoch,
			int memberCanonicalLength) {
		if (epoch <= s.getEpoch()) return false;
		return snapshotShapeValid(s, memberCanonicalLength);
	}

	private static boolean snapshotShapeValid(GroupTrState s,
			int memberCanonicalLength) {
		if (s.isDissolved()) return false;
		if (memberCanonicalLength % 37 != 0) return false;
		return memberCanonicalLength / 37
				<= org.zerionproject.app.grouptr.GroupTrConstants
				.MAX_GROUP_MEMBERS;
	}

	static boolean equalEpochSnapshotAccepted(GroupTrState s, long epoch,
			int memberCanonicalLength, byte[] localPubKey) {
		if (epoch != s.getEpoch()) return false;
		if (Arrays.equals(localPubKey, s.getCreatorPubKey())) return false;
		return snapshotShapeValid(s, memberCanonicalLength);
	}

	@javax.annotation.Nullable
	private byte[] lookupSenderPubKey(
			org.zerionproject.core.api.contact.ContactId contactId) {
		try {
			return db.transactionWithNullableResult(true, txn -> {
				try {
					org.zerionproject.core.api.contact.Contact c =
							contactManager.getContact(txn, contactId);
					return c.getAuthor().getPublicKey().getEncoded();
				} catch (DbException ex) {
					return null;
				}
			});
		} catch (DbException ex) {
			return null;
		}
	}

	private java.util.Map<String, String> loadContactNames(GroupTrState s) {
		java.util.Map<String, String> names = new java.util.HashMap<>();
		try {
			db.transaction(true, txn -> {
				Reach reach = reach(txn, s);
				for (Map.Entry<String, Contact> e : reach.byKey.entrySet()) {
					names.put(e.getKey(), e.getValue().getAuthor().getName());
				}
				LocalAuthor la = identityManager.getLocalAuthor(txn);
				names.put(toHexString(localKeyIn(txn, s)), la.getName());
			});
		} catch (DbException ignored) {
		}
		return names;
	}

	private void handleMemberListSnapshot(GroupMemberListSnapshotEvent e) {
		java.util.concurrent.locks.ReentrantLock lock =
				lockFor(e.getGroupId());
		lock.lock();
		try {
			GroupTrState s = getGroup(e.getGroupId());
			if (s == null) return;
			byte[] mc = e.getMemberCanonical();
			byte[] localPub = localKeyIn(s);
			boolean newer = snapshotShapeAccepted(s, e.getEpoch(), mc.length);
			if (!newer && !equalEpochSnapshotAccepted(s, e.getEpoch(),
					mc.length, localPub)) {
				return;
			}
			if (!verifyIn(s, e.getRecordSig(),
					"org.zerionproject/GROUP_MEMBER_LIST_SNAPSHOT",
					e.getSignedInput(), s.getCreatorPubKey())) return;
			boolean listsLocal = canonicalLists(mc, localPub);
			if (!newer) {
				if (listsLocal) addMissingMembers(s, mc, localPub);
				return;
			}
			if (!listsLocal && memberInvites.isConfirmedMember(s, localPub)) {
				removeSelf(s, e.getContactId());
				return;
			}
			int n = mc.length / 37;
			List<GroupTrMember> reconciled = new ArrayList<>(n);
			List<GroupTrMember> prev = s.getMembers();
			java.util.Map<String, String> contactNames =
					snapshotNames(s, localPub);
			Map<String, Long> departed = order.departures(s.getGroupId());
			for (int i = 0; i < n; i++) {
				if (departedEntry(s, mc, i, departed, localPub)) continue;
				reconciled.add(snapshotEntry(s, mc, i, prev, contactNames));
			}
			s.setMembers(reconciled);
			s.setEpoch(e.getEpoch());
			persist(s);
			if (listsLocal) memberInvites.endJoining(s.getGroupId());
			drainFutureBuffer(s.getGroupId(), s.getEpoch());
			posts.forgetHistory(toHexString(s.getGroupId()));
		} catch (DbException | FormatException ex) {

		} finally {
			lock.unlock();
		}
	}

	private void addMissingMembers(GroupTrState s, byte[] mc, byte[] localPub)
			throws DbException, FormatException {
		List<GroupTrMember> prev = s.getMembers();
		java.util.Set<String> listed = new java.util.HashSet<>();
		for (GroupTrMember m : prev) listed.add(toHexString(m.getPubKey()));
		Map<String, Long> departed = order.departures(s.getGroupId());
		List<GroupTrMember> next = new ArrayList<>(prev);
		java.util.Map<String, String> contactNames = null;
		int n = mc.length / 37;
		for (int i = 0; i < n; i++) {
			if (next.size() >= GroupTrConstants.MAX_GROUP_MEMBERS) break;
			String hex = toHexString(Arrays.copyOfRange(mc, i * 37,
					i * 37 + 32));
			if (listed.contains(hex)) continue;
			if (departedEntry(s, mc, i, departed, localPub)) continue;
			if (contactNames == null) contactNames = snapshotNames(s, localPub);
			next.add(snapshotEntry(s, mc, i, prev, contactNames));
			listed.add(hex);
		}
		if (next.size() > prev.size()) {
			s.setMembers(next);
			persist(s);
			posts.forgetHistory(toHexString(s.getGroupId()));
		}
		if (s.getEpoch() > 0L && listed.contains(toHexString(localPub))) {
			memberInvites.endJoining(s.getGroupId());
		}
	}

	private static boolean departedEntry(GroupTrState s, byte[] mc, int i,
			Map<String, Long> departed, byte[] localPub) {
		if (departed.isEmpty()) return false;
		byte[] pk = Arrays.copyOfRange(mc, i * 37, i * 37 + 32);
		if (Arrays.equals(pk, localPub)) return false;
		if (Arrays.equals(pk, s.getCreatorPubKey())) return false;
		Long leftAt = departed.get(toHexString(pk));
		if (leftAt == null) return false;
		long joinedAtEpoch = 0L;
		for (int j = 0; j < 4; j++) {
			joinedAtEpoch = (joinedAtEpoch << 8)
					| (mc[i * 37 + 33 + j] & 0xFFL);
		}
		return joinedAtEpoch <= leftAt;
	}

	private java.util.Map<String, String> snapshotNames(GroupTrState s,
			byte[] localPub) throws DbException {
		java.util.Map<String, String> contactNames = loadContactNames(s);
		String incognito = getIncognitoName(s.getGroupId());
		if (incognito != null) {
			contactNames.put(toHexString(localPub), incognito);
		}
		return contactNames;
	}

	private GroupTrMember snapshotEntry(GroupTrState s, byte[] mc, int i,
			List<GroupTrMember> prev, Map<String, String> contactNames)
			throws DbException {
		byte[] pk = new byte[32];
		System.arraycopy(mc, i * 37, pk, 0, 32);
		int roleInt = mc[i * 37 + 32] & 0xFF;
		long joinedAtEpoch = 0L;
		for (int j = 0; j < 4; j++) {
			joinedAtEpoch = (joinedAtEpoch << 8)
					| (mc[i * 37 + 33 + j] & 0xFFL);
		}
		MemberRole r = Arrays.equals(pk, s.getCreatorPubKey())
				? MemberRole.CREATOR
				: MemberRole.valueOf(roleInt);
		String name = "";
		long joinedAt = 0L;
		byte[] mlDsaPub = s.usesGroupKeys() ? null : mlDsaIn(s, pk);
		for (GroupTrMember pm : prev) {
			if (Arrays.equals(pm.getPubKey(), pk)) {
				name = pm.getName();
				joinedAt = pm.getJoinedAt();
				if (mlDsaPub == null) mlDsaPub = pm.getMlDsaPubKey();
				break;
			}
		}
		if (name.isEmpty()) {
			if (Arrays.equals(pk, s.getCreatorPubKey())) {
				name = s.getCreatorName();
			} else {
				String resolved = contactNames.get(toHexString(pk));
				if (resolved != null) name = resolved;
			}
		}
		if (mlDsaPub == null) {
			mlDsaPub = mlDsaIn(s, pk);
		}
		return new GroupTrMember(pk, name, joinedAt, joinedAtEpoch, r,
				mlDsaPub);
	}

	private static boolean canonicalLists(byte[] memberCanonical,
			byte[] pubKey) {
		for (int off = 0; off + 37 <= memberCanonical.length; off += 37) {
			if (Arrays.equals(Arrays.copyOfRange(memberCanonical, off,
					off + 32), pubKey)) {
				return true;
			}
		}
		return false;
	}

	private void removeSelf(GroupTrState s, ContactId from) {
		String groupName = s.getName();
		byte[] groupId = s.getGroupId();
		try {
			removeFromDevice(groupId);
		} catch (DbException ignored) {
		}
		eventBus.broadcast(new org.zerionproject.app.api.messaging.event
				.GroupTrSelfRemovedEvent(groupId, groupName, from));
	}

	private void applyMemberAdded(GroupTrState s,
			GroupMembershipChangedEvent e)
			throws DbException, FormatException {
		byte[] pk = e.getTargetPubKey();
		if (pk == null) return;
		if (e.getEpoch() <= s.getEpoch()) {
			applyOlderAddition(s, pk, e.getEpoch(), e.getTimestamp());
			return;
		}
		String mname = e.getTargetName();
		if (mname == null) mname = "";
		byte[] localPub = localKeyIn(s);
		List<GroupTrMember> next = new ArrayList<>(s.getMembers());
		for (int i = 0; i < next.size(); i++) {
			GroupTrMember m = next.get(i);
			if (!Arrays.equals(m.getPubKey(), pk)) continue;
			if (!Arrays.equals(pk, localPub)) {
				next.set(i, new GroupTrMember(pk, m.getName(),
						e.getTimestamp(), e.getEpoch(), m.getRole(),
						m.getMlDsaPubKey()));
				s.setMembers(next);
			}
			s.setEpoch(e.getEpoch());
			persistAdded(s, pk, e.getEpoch());
			drainFutureBuffer(s.getGroupId(), e.getEpoch());
			return;
		}
		next.add(new GroupTrMember(pk, mname, e.getTimestamp(),
				e.getEpoch()));
		s.setMembers(next);
		s.setEpoch(e.getEpoch());
		persistAdded(s, pk, e.getEpoch());
		drainFutureBuffer(s.getGroupId(), e.getEpoch());
		posts.forgetHistory(toHexString(s.getGroupId()));
	}

	private void applyOlderAddition(GroupTrState s, byte[] pk, long epoch,
			long timestamp) throws DbException, FormatException {
		byte[] localPub = localKeyIn(s);
		List<GroupTrMember> next = new ArrayList<>(s.getMembers());
		boolean raised = false;
		for (int i = 0; i < next.size(); i++) {
			GroupTrMember m = next.get(i);
			if (!Arrays.equals(m.getPubKey(), pk)) continue;
			if (Arrays.equals(pk, localPub)) break;
			if (m.getJoinedAtEpoch() >= epoch) break;
			next.set(i, new GroupTrMember(pk, m.getName(),
					Math.max(m.getJoinedAt(), timestamp), epoch, m.getRole(),
					m.getMlDsaPubKey()));
			raised = true;
			break;
		}
		if (raised) s.setMembers(next);
		boolean write = raised;
		db.transaction(false, txn -> {
			if (write) persist(txn, s);
			order.clearDepartureBelow(txn, s.getGroupId(), pk, epoch);
		});
	}

	private void persistAdded(GroupTrState s, byte[] pk, long epoch)
			throws DbException, FormatException {
		db.transaction(false, txn -> {
			persist(txn, s);
			order.clearDepartureBelow(txn, s.getGroupId(), pk, epoch);
		});
	}

	private void applyMemberRemoved(GroupTrState s,
			GroupMembershipChangedEvent e)
			throws DbException, FormatException {
		byte[] pk = e.getTargetPubKey();
		if (pk == null) return;
		byte[] groupId = s.getGroupId();
		long fromEpoch = e.getFromEpoch();
		long toEpoch = e.getToEpoch();
		boolean advances = toEpoch > s.getEpoch();
		byte[] localPub = localKeyIn(s);
		if (Arrays.equals(pk, localPub)) {
			if (toEpoch < s.getEpoch()) return;
			String groupName = s.getName();
			try {
				removeFromDevice(groupId);
			} catch (DbException ignored) {
			}
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrSelfRemovedEvent(groupId, groupName,
					e.getContactId()));
			return;
		}
		List<GroupTrMember> next = new ArrayList<>(s.getMembers().size());
		boolean found = false;
		boolean addedAgain = false;
		for (GroupTrMember m : s.getMembers()) {
			if (!Arrays.equals(m.getPubKey(), pk)) {
				next.add(m);
			} else if (m.getJoinedAtEpoch() > fromEpoch) {
				addedAgain = true;
				next.add(m);
			} else {
				found = true;
			}
		}
		boolean changed = found || advances;
		if (changed) {
			s.setMembers(next);
			if (advances) s.setEpoch(toEpoch);
		}
		boolean departs = !addedAgain;
		if (!changed && !departs) return;
		db.transaction(false, txn -> {
			if (changed) persist(txn, s);
			if (departs) order.noteDeparture(txn, groupId, pk, toEpoch);
		});
		if (changed) drainFutureBuffer(groupId, s.getEpoch());
	}

	private void applyMemberLeft(GroupTrState s,
			GroupMembershipChangedEvent e)
			throws DbException, FormatException {
		byte[] pk = e.getTargetPubKey();
		if (pk == null) return;
		GroupTrMember leaver = null;
		List<GroupTrMember> next = new ArrayList<>(s.getMembers().size());
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), pk)) {
				leaver = m;
			} else {
				next.add(m);
			}
		}
		boolean localIsCreator = Arrays.equals(localKeyIn(s),
				s.getCreatorPubKey());
		if (leaver == null) return;
		if (e.getEpoch() <= leaver.getJoinedAtEpoch()) return;
		if (e.getTimestamp() + LEAVE_CLOCK_SKEW_MS <= leaver.getJoinedAt()) {
			return;
		}
		if (!localIsCreator && !creatorConfirmsLeavings(s)) {
			if (e.getEpoch() <= s.getEpoch()) return;
			s.setMembers(next);
			s.setEpoch(Math.min(e.getEpoch(), s.getEpoch() + 1));
			persistDeparted(s, pk, e.getEpoch());
			drainFutureBuffer(s.getGroupId(), s.getEpoch());
			return;
		}
		s.setMembers(next);
		if (localIsCreator) {
			persist(s);
			forgetRelayPairs(s.getGroupId(), pk);
			memberInvites.forgetGrant(s.getGroupId(), pk);
			confirmLeaving(s, pk);
		} else {
			persistDeparted(s, pk, e.getEpoch());
		}
	}

	private void persistDeparted(GroupTrState s, byte[] pk, long leftAt)
			throws DbException, FormatException {
		long epoch = Math.min(leftAt, s.getEpoch());
		db.transaction(false, txn -> {
			persist(txn, s);
			order.noteDeparture(txn, s.getGroupId(), pk, epoch);
		});
	}

	private boolean creatorConfirmsLeavings(GroupTrState s)
			throws DbException {
		Boolean confirms = db.transactionWithNullableResult(true, txn -> {
			Contact creator = reach(txn, s).contact(s.getCreatorPubKey());
			if (creator == null) return null;
			return messagingManager.getContactClientMinorVersion(txn,
					creator.getId())
					>= MessagingManager.GROUP_PROTOCOL_V2_MIN_VERSION;
		});
		if (confirms != null) return confirms;
		return memberInvites.joinedThroughMember(s.getGroupId());
	}

	private void confirmLeaving(GroupTrState s, byte[] leaverPubKey)
			throws DbException {
		if (s.getEpoch() >= Integer.MAX_VALUE - 1) return;
		long timestamp = clock.currentTimeMillis();
		int fromEpoch = (int) s.getEpoch();
		int toEpoch = fromEpoch + 1;
		byte[] sigRemoved = signIn(s, SIGNING_LABEL_GROUP_MEMBERSHIP,
				removedSignedInput(s.getGroupId(), leaverPubKey, fromEpoch,
						toEpoch, timestamp));
		BdfList removedBody = BdfList.of(34L, s.getGroupId(), leaverPubKey,
				(long) fromEpoch, (long) toEpoch, timestamp, sigRemoved);
		byte[] pqSeed = new byte[32];
		random.nextBytes(pqSeed);
		byte[] sigCommit = signIn(s, SIGNING_LABEL_GROUP_EPOCH_COMMIT,
				epochCommitSignedInput(s.getGroupId(), fromEpoch, toEpoch,
						pqSeed, timestamp));
		BdfList commitBody = BdfList.of(37L, s.getGroupId(),
				(long) fromEpoch, (long) toEpoch, pqSeed, sigCommit);
		db.transaction(false, txn -> {
			fanOut(txn, s, removedBody, timestamp, null, false);
			fanOut(txn, s, commitBody, timestamp, null, false);
		});
		s.setEpoch(toEpoch);
		try {
			persist(s);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
		if (s.usesGroupKeys()) {
			memberInvites.dropMemberTag(s.getGroupId(), leaverPubKey);
			keyExchange.rotate(s.getGroupId(), leaverPubKey,
					GroupTrKeyExchange.DEPARTED_LEFT);
			sendMemberListSnapshot(s.getGroupId());
		}
		drainFutureBuffer(s.getGroupId(), s.getEpoch());
		eventBus.broadcast(new org.zerionproject.app.api.messaging.event
				.GroupTrLocalStateChangedEvent(s.getGroupId(),
				org.zerionproject.app.api.messaging.event
						.GroupTrLocalStateChangedEvent.Kind.MEMBER_REMOVED));
	}

	private void handleGroupSettings(org.zerionproject.app.api.messaging
			.event.GroupSettingsChangedEvent e) {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(e.getGroupId());
		lock.lock();
		try {
			GroupTrState s = getGroup(e.getGroupId());
			if (s == null || s.isDissolved()) return;
			byte[] deliverer = contactKeyIn(s, e.getContactId());
			if (deliverer == null || !isMemberOrCreator(s, deliverer)) return;
			if (!timerAllowed(e.getAutoDeleteTimerMs())) return;
			Settings current = settingsManager.getSettings(
					nsOf(s.getGroupId()));
			long held = current.getLong(S_SETTINGS_TIMESTAMP, Long.MIN_VALUE);
			long chosen = e.getSettingsTimestamp();
			long timer = e.getAutoDeleteTimerMs();
			String ns = nsOf(s.getGroupId());
			boolean fromCreator =
					Arrays.equals(deliverer, s.getCreatorPubKey());
			if (chosen < held && !fromCreator) {
				offerSettings(s, deliverer, false);
				return;
			}
			if (Arrays.equals(localKeyIn(s), s.getCreatorPubKey())) return;
			boolean confirms = fromCreator && current.getLong(
					GroupTrConstants.S_SETTINGS_CONFIRMED, Long.MIN_VALUE)
					!= chosen;
			if (chosen < held && pendingSettings(current).containsKey(chosen)) {
				return;
			}
			if (chosen == held) {
				if (timer != s.getDefaultAutoDeleteTimerMs()) return;
				if (current.get(GroupTrConstants.S_SETTINGS_SIG) != null
						&& !confirms) {
					if (fromCreator && !pendingSettings(current).isEmpty()) {
						applyConfirmedSettingsLater(s.getGroupId());
					}
					if (!fromCreator && isHeldSettingsSignature(current,
							e.getRecordSig())) {
						noteSettingsHeldByLater(s.getGroupId(), held,
								e.getRecordSig(), e.getContactId());
					}
					return;
				}
			}
			byte[] signed = groupSettingsSignedInput(s.getGroupId(), timer,
					chosen);
			if (!verifyIn(s, e.getRecordSig(), SIGNING_LABEL_GROUP_SETTINGS,
					signed, s.getCreatorPubKey())) {
				return;
			}
			if (chosen < held) {
				Settings note = new Settings();
				note.put(GroupTrConstants.S_SETTINGS_PENDING,
						withPending(current, chosen, timer));
				settingsManager.mergeSettings(note, ns);
				applyConfirmedSettingsLater(s.getGroupId());
				return;
			}
			String pending = confirms ? withPending(current, chosen, timer)
					: null;
			if (chosen == held) {
				boolean firstSig =
						current.get(GroupTrConstants.S_SETTINGS_SIG) == null;
				Settings keep = new Settings();
				keep.put(GroupTrConstants.S_SETTINGS_SIG,
						toHexString(e.getRecordSig()));
				if (pending != null) {
					keep.putLong(GroupTrConstants.S_SETTINGS_CONFIRMED,
							chosen);
					keep.put(GroupTrConstants.S_SETTINGS_PENDING, pending);
				}
				if (firstSig) {
					keep.put(GroupTrConstants.S_SETTINGS_SENT_TO,
							sentToAtReceipt(current, chosen, fromCreator,
									e.getContactId()));
				}
				settingsManager.mergeSettings(keep, ns);
				if (confirms) applyConfirmedSettingsLater(s.getGroupId());
				if (firstSig) handSettingsOnLater(s.getGroupId());
				return;
			}
			s.setDefaultAutoDeleteTimerMs(timer);
			persistSettings(s, chosen, e.getRecordSig(), pending,
					sentToAtReceipt(current, chosen, fromCreator,
							e.getContactId()));
			if (confirms) applyConfirmedSettingsLater(s.getGroupId());
			handSettingsOnLater(s.getGroupId());
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(s.getGroupId(),
					org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent.Kind.UPDATED));
		} catch (DbException | FormatException ex) {
		} finally {
			lock.unlock();
		}
	}

	static boolean timerAllowed(long ms) {
		return ms == 0L || (ms >= MIN_TIMER_MS && ms <= MAX_TIMER_MS);
	}

	private void persistSettings(GroupTrState s, long settingsTimestamp)
			throws DbException, FormatException {
		persistSettings(s, settingsTimestamp, null, null, null);
	}

	private void persistSettings(GroupTrState s, long settingsTimestamp,
			@Nullable byte[] creatorSig, @Nullable String pending,
			@Nullable String sentTo) throws DbException, FormatException {
		Settings out = serializeState(s);
		out.putLong(S_SETTINGS_TIMESTAMP, settingsTimestamp);
		if (creatorSig != null) {
			out.put(GroupTrConstants.S_SETTINGS_SIG, toHexString(creatorSig));
		}
		if (pending != null) {
			out.putLong(GroupTrConstants.S_SETTINGS_CONFIRMED,
					settingsTimestamp);
			out.put(GroupTrConstants.S_SETTINGS_PENDING, pending);
		}
		if (sentTo != null) {
			out.put(GroupTrConstants.S_SETTINGS_SENT_TO, sentTo);
		}
		settingsManager.mergeSettings(out, nsOf(s.getGroupId()));
	}

	private static java.util.TreeMap<Long, Long> pendingSettings(
			Settings held) {
		java.util.TreeMap<Long, Long> out = new java.util.TreeMap<>();
		String value = held.get(GroupTrConstants.S_SETTINGS_PENDING);
		if (value == null || value.isEmpty()) return out;
		for (String part : value.split(",")) {
			int at = part.indexOf(':');
			if (at <= 0) continue;
			try {
				out.put(Long.parseLong(part.substring(0, at)),
						Long.parseLong(part.substring(at + 1)));
			} catch (NumberFormatException ex) {
				continue;
			}
		}
		return out;
	}

	private static String withPending(Settings held, long timestamp,
			long timer) {
		java.util.TreeMap<Long, Long> pending = pendingSettings(held);
		pending.put(timestamp, timer);
		while (pending.size() > MAX_PENDING_SETTINGS) pending.pollFirstEntry();
		StringBuilder out = new StringBuilder();
		for (Map.Entry<Long, Long> p : pending.entrySet()) {
			if (out.length() > 0) out.append(',');
			out.append(p.getKey()).append(':').append(p.getValue());
		}
		return out.toString();
	}

	private void applyConfirmedSettingsLater(byte[] groupId) {
		taskScheduler.schedule(() -> applyConfirmedSettings(groupId),
				ioExecutor, SETTINGS_REACH_BACK_DELAY_MS,
				java.util.concurrent.TimeUnit.MILLISECONDS);
	}

	private void applyConfirmedSettings(byte[] groupId) {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		String ns = nsOf(groupId);
		String pending;
		long held;
		List<long[]> spans = new ArrayList<>();
		GroupTrState s;
		lock.lock();
		try {
			s = getGroup(groupId);
			if (s == null || s.isDissolved()) return;
			Settings current = settingsManager.getSettings(ns);
			pending = current.get(GroupTrConstants.S_SETTINGS_PENDING);
			if (pending == null || pending.isEmpty()) return;
			held = current.getLong(S_SETTINGS_TIMESTAMP, Long.MIN_VALUE);
			java.util.TreeMap<Long, Long> chosen = pendingSettings(current);
			for (Map.Entry<Long, Long> p : chosen.entrySet()) {
				if (p.getValue() <= 0) continue;
				Long next = chosen.higherKey(p.getKey());
				long until = next != null ? next
						: (held > p.getKey() ? held : Long.MAX_VALUE);
				spans.add(new long[] {p.getKey(), until, p.getValue()});
			}
		} catch (DbException | RuntimeException ex) {
			return;
		} finally {
			lock.unlock();
		}
		try {
			List<HeldPost> late = spans.isEmpty()
					? new ArrayList<>() : heldPostsIn(s, spans);
			for (int from = 0; from < late.size();
					from += STORED_POSTS_PER_READ) {
				int start = from;
				int end = Math.min(late.size(), from + STORED_POSTS_PER_READ);
				lock.lock();
				try {
					if (!stillPending(groupId, pending, held)) {
						applyConfirmedSettingsLater(groupId);
						return;
					}
					db.transaction(false, txn -> {
						for (int i = start; i < end; i++) {
							applyTimerTo(txn, late.get(i));
						}
					});
				} finally {
					lock.unlock();
				}
			}
			lock.lock();
			try {
				if (!stillPending(groupId, pending, held)) {
					applyConfirmedSettingsLater(groupId);
					return;
				}
				for (long[] span : spans) {
					posts.retime(toHexString(groupId), span[0], span[1],
							span[2]);
				}
				Settings done = new Settings();
				done.put(GroupTrConstants.S_SETTINGS_PENDING, "");
				settingsManager.mergeSettings(done, ns);
				if (spans.isEmpty()) return;
				eventBus.broadcast(new org.zerionproject.app.api.messaging
						.event.GroupTrLocalStateChangedEvent(groupId,
						org.zerionproject.app.api.messaging.event
								.GroupTrLocalStateChangedEvent.Kind.UPDATED));
			} finally {
				lock.unlock();
			}
		} catch (DbException | RuntimeException ex) {
		}
	}

	private boolean stillPending(byte[] groupId, String pending, long held)
			throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null || s.isDissolved()) return false;
		Settings current = settingsManager.getSettings(nsOf(groupId));
		return pending.equals(
				current.get(GroupTrConstants.S_SETTINGS_PENDING))
				&& current.getLong(S_SETTINGS_TIMESTAMP, Long.MIN_VALUE)
				== held;
	}

	@Nullable
	private BdfList heldSettingsRecord(GroupTrState s) throws DbException {
		Settings current = settingsManager.getSettings(nsOf(s.getGroupId()));
		if (current.get(S_SETTINGS_TIMESTAMP) == null) return null;
		if (Arrays.equals(localKeyIn(s), s.getCreatorPubKey())) {
			return settingsRecord(s);
		}
		String hex = current.get(GroupTrConstants.S_SETTINGS_SIG);
		if (hex == null) return null;
		byte[] creatorSig;
		try {
			creatorSig = fromHexString(hex);
		} catch (FormatException | RuntimeException ex) {
			return null;
		}
		return BdfList.of((long) MessageTypes.GROUP_SETTINGS, s.getGroupId(),
				s.getDefaultAutoDeleteTimerMs(),
				current.getLong(S_SETTINGS_TIMESTAMP, 0L), creatorSig);
	}

	private void offerSettings(GroupTrState s, byte[] memberPub,
			boolean always) {
		if (Arrays.equals(memberPub, s.getCreatorPubKey())) return;
		try {
			Settings current = settingsManager.getSettings(
					nsOf(s.getGroupId()));
			if (current.get(S_SETTINGS_TIMESTAMP) == null) return;
			long now = clock.currentTimeMillis();
			String key = toHexString(s.getGroupId()) + ":"
					+ toHexString(memberPub) + ":"
					+ current.getLong(S_SETTINGS_TIMESTAMP, 0L);
			Long last = settingsOffered.get(key);
			if (!always && last != null && now >= last
					&& now - last < SETTINGS_OFFER_INTERVAL_MS) {
				return;
			}
			settingsOffered.put(key, now);
			BdfList record = heldSettingsRecord(s);
			if (record == null) return;
			int needed = Arrays.equals(localKeyIn(s), s.getCreatorPubKey())
					? MessagingManager.GROUP_PROTOCOL_V2_MIN_VERSION
					: MessagingManager.GROUP_SETTINGS_RELAY_MIN_VERSION;
			db.transaction(false, txn -> sendSettings(txn, s,
					Collections.singletonList(memberPub), record, now,
					needed, false));
		} catch (DbException | RuntimeException ex) {
		}
	}

	private void handSettingsOnLater(byte[] groupId) {
		String groupHex = toHexString(groupId);
		long now = clock.currentTimeMillis();
		long delay = SETTINGS_PASS_MIN_DELAY_MS + random.nextInt((int)
				(SETTINGS_PASS_MAX_DELAY_MS - SETTINGS_PASS_MIN_DELAY_MS) + 1);
		synchronized (settingsPasses) {
			forgetQuietSettingsPasses(now);
			SettingsPass pass = settingsPasses.get(groupHex);
			if (pass == null) {
				pass = new SettingsPass();
				settingsPasses.put(groupHex, pass);
			}
			if (pass.scheduled) return;
			if (pass.ran) {
				long quietFor = pass.ranAt + SETTINGS_PASS_QUIET_MS - now;
				delay = Math.min(Math.max(delay, quietFor),
						SETTINGS_PASS_QUIET_MS);
			}
			pass.scheduled = true;
		}
		try {
			taskScheduler.schedule(() -> runSettingsPass(groupId),
					ioExecutor, delay,
					java.util.concurrent.TimeUnit.MILLISECONDS);
		} catch (RuntimeException ex) {
			synchronized (settingsPasses) {
				settingsPasses.remove(groupHex);
			}
		}
	}

	private void forgetQuietSettingsPasses(long now) {
		java.util.Iterator<SettingsPass> held =
				settingsPasses.values().iterator();
		while (held.hasNext()) {
			SettingsPass pass = held.next();
			if (pass.scheduled) continue;
			if (!pass.ran || now < pass.ranAt
					|| now - pass.ranAt >= SETTINGS_PASS_QUIET_MS) {
				held.remove();
			}
		}
	}

	private void runSettingsPass(byte[] groupId) {
		String groupHex = toHexString(groupId);
		long now = clock.currentTimeMillis();
		synchronized (settingsPasses) {
			SettingsPass pass = settingsPasses.get(groupHex);
			if (pass != null) {
				pass.scheduled = false;
				pass.ran = true;
				pass.ranAt = now;
			}
			forgetQuietSettingsPasses(now);
		}
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = getGroup(groupId);
			if (s == null || s.isDissolved()) {
				synchronized (settingsPasses) {
					SettingsPass pass = settingsPasses.get(groupHex);
					if (pass != null && !pass.scheduled) {
						settingsPasses.remove(groupHex);
					}
				}
				return;
			}
			handSettingsOn(s, null);
		} catch (DbException | RuntimeException ex) {
		} finally {
			lock.unlock();
		}
	}

	private void handSettingsOn(GroupTrState s, @Nullable ContactId only) {
		try {
			byte[] localPub = localKeyIn(s);
			if (Arrays.equals(localPub, s.getCreatorPubKey())) return;
			String ns = nsOf(s.getGroupId());
			Settings current = settingsManager.getSettings(ns);
			if (current.get(S_SETTINGS_TIMESTAMP) == null) return;
			long held = current.getLong(S_SETTINGS_TIMESTAMP, 0L);
			java.util.Set<Integer> sent = settingsSentTo(current, held);
			if (only != null && sent.contains(only.getInt())) return;
			int others = 0;
			for (GroupTrMember m : s.getMembers()) {
				if (!Arrays.equals(m.getPubKey(), s.getCreatorPubKey())
						&& !Arrays.equals(m.getPubKey(), localPub)) {
					others++;
				}
			}
			if (only == null && sent.size() >= others
					&& membersNoted(s, sent) >= others) {
				return;
			}
			BdfList record = heldSettingsRecord(s);
			if (record == null) return;
			long now = clock.currentTimeMillis();
			int needed = MessagingManager.GROUP_SETTINGS_RELAY_MIN_VERSION;
			String noted = current.get(GroupTrConstants.S_SETTINGS_SENT_TO);
			db.transaction(false, txn -> {
				Reach reach = reach(txn, s);
				java.util.TreeSet<Integer> keep = new java.util.TreeSet<>();
				for (GroupTrMember m : s.getMembers()) {
					if (Arrays.equals(m.getPubKey(), s.getCreatorPubKey())) {
						continue;
					}
					Contact c = reach.contact(m.getPubKey());
					if (c == null) continue;
					int id = c.getId().getInt();
					if (sent.contains(id)) {
						keep.add(id);
						continue;
					}
					if (only != null && !only.equals(c.getId())) continue;
					if (messagingManager.getContactClientMinorVersion(txn,
							c.getId()) < needed) {
						continue;
					}
					dispatchToContact(txn, c, now, record, false);
					keep.add(id);
				}
				String value = sentToValue(held, keep);
				if (value.equals(noted)) return;
				Settings mark = new Settings();
				mark.put(GroupTrConstants.S_SETTINGS_SENT_TO, value);
				settingsManager.mergeSettings(txn, mark, ns);
			});
		} catch (DbException | RuntimeException ex) {
		}
	}

	private static boolean isHeldSettingsSignature(Settings current,
			byte[] received) {
		String hex = current.get(GroupTrConstants.S_SETTINGS_SIG);
		if (hex == null) return false;
		byte[] stored;
		try {
			stored = fromHexString(hex);
		} catch (FormatException | RuntimeException ex) {
			return false;
		}
		return java.security.MessageDigest.isEqual(stored, received);
	}

	private int membersNoted(GroupTrState s, java.util.Set<Integer> sent)
			throws DbException {
		return db.transactionWithResult(true, txn -> {
			Reach reach = reach(txn, s);
			int noted = 0;
			for (GroupTrMember m : s.getMembers()) {
				if (Arrays.equals(m.getPubKey(), s.getCreatorPubKey())) {
					continue;
				}
				Contact c = reach.contact(m.getPubKey());
				if (c != null && sent.contains(c.getId().getInt())) noted++;
			}
			return noted;
		});
	}

	private void noteSettingsHeldByLater(byte[] groupId, long held,
			byte[] recordSig, ContactId holder) {
		ioExecutor.execute(() -> {
			java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
			lock.lock();
			try {
				GroupTrState s = getGroup(groupId);
				if (s == null || s.isDissolved()) return;
				Settings current = settingsManager.getSettings(nsOf(groupId));
				if (current.getLong(S_SETTINGS_TIMESTAMP, Long.MIN_VALUE)
						!= held) {
					return;
				}
				if (!isHeldSettingsSignature(current, recordSig)) return;
				noteSettingsHeldBy(s, current, held, holder);
			} catch (DbException | RuntimeException ex) {
			} finally {
				lock.unlock();
			}
		});
	}

	private void noteSettingsHeldBy(GroupTrState s, Settings current,
			long held, ContactId holder) {
		java.util.Set<Integer> sent = settingsSentTo(current, held);
		if (sent.contains(holder.getInt())) return;
		String ns = nsOf(s.getGroupId());
		String noted = current.get(GroupTrConstants.S_SETTINGS_SENT_TO);
		try {
			db.transaction(false, txn -> {
				Reach reach = reach(txn, s);
				java.util.TreeSet<Integer> keep = new java.util.TreeSet<>();
				for (GroupTrMember m : s.getMembers()) {
					if (Arrays.equals(m.getPubKey(), s.getCreatorPubKey())) {
						continue;
					}
					Contact c = reach.contact(m.getPubKey());
					if (c == null) continue;
					int id = c.getId().getInt();
					if (sent.contains(id) || holder.equals(c.getId())) {
						keep.add(id);
					}
				}
				String value = sentToValue(held, keep);
				if (value.equals(noted)) return;
				Settings mark = new Settings();
				mark.put(GroupTrConstants.S_SETTINGS_SENT_TO, value);
				settingsManager.mergeSettings(txn, mark, ns);
			});
		} catch (DbException | RuntimeException ex) {
		}
	}

	private static String sentToValue(long held,
			Collection<Integer> contactIds) {
		StringBuilder value = new StringBuilder().append(held);
		char sep = ':';
		for (Integer id : new java.util.TreeSet<>(contactIds)) {
			value.append(sep).append(id);
			sep = ',';
		}
		return value.toString();
	}

	private static String sentToAtReceipt(Settings current, long chosen,
			boolean fromCreator, ContactId cameFrom) {
		java.util.Set<Integer> sent = settingsSentTo(current, chosen);
		if (!fromCreator) sent.add(cameFrom.getInt());
		return sentToValue(chosen, sent);
	}

	private static java.util.Set<Integer> settingsSentTo(Settings current,
			long held) {
		java.util.Set<Integer> out = new java.util.HashSet<>();
		String value = current.get(GroupTrConstants.S_SETTINGS_SENT_TO);
		if (value == null) return out;
		int colon = value.indexOf(':');
		String ts = colon < 0 ? value : value.substring(0, colon);
		try {
			if (Long.parseLong(ts) != held || colon < 0) return out;
			for (String id : value.substring(colon + 1).split(",")) {
				if (!id.isEmpty()) out.add(Integer.parseInt(id));
			}
		} catch (NumberFormatException ex) {
			out.clear();
		}
		return out;
	}

	private void handHeldSettingsToLater(ContactId contactId) {
		ioExecutor.execute(() -> handHeldSettingsTo(contactId));
	}

	private void handHeldSettingsTo(ContactId contactId) {
		try {
			String ids = settingsManager.getSettings(SETTINGS_NS_INDEX)
					.get(S_GROUP_IDS);
			if (ids == null || ids.isEmpty()) return;
			for (String groupHex : ids.split(",")) {
				if (groupHex.isEmpty()) continue;
				byte[] groupId;
				try {
					groupId = fromHexString(groupHex);
				} catch (FormatException | RuntimeException badHex) {
					continue;
				}
				handHeldSettingsTo(groupId, contactId);
			}
		} catch (DbException | RuntimeException ex) {
		}
	}

	private void handHeldSettingsTo(byte[] groupId, ContactId contactId)
			throws DbException {
		Settings stored = settingsManager.getSettings(nsOf(groupId));
		if (stored.isEmpty() || stored.getBoolean(S_REMOVED, false)) return;
		if (stored.get(S_SETTINGS_TIMESTAMP) == null
				|| stored.get(GroupTrConstants.S_SETTINGS_SIG) == null) {
			return;
		}
		if (settingsSentTo(stored, stored.getLong(S_SETTINGS_TIMESTAMP, 0L))
				.contains(contactId.getInt())) {
			return;
		}
		GroupTrState seen;
		try {
			seen = deserialize(groupId, stored);
		} catch (FormatException corrupt) {
			return;
		}
		if (seen.isDissolved()) return;
		byte[] memberPub = contactKeyIn(seen, contactId);
		if (memberPub == null || !isMemberOrCreator(seen, memberPub)
				|| Arrays.equals(memberPub, seen.getCreatorPubKey())) {
			return;
		}
		int minor = db.transactionWithResult(true, txn -> messagingManager
				.getContactClientMinorVersion(txn, contactId));
		if (minor < MessagingManager.GROUP_SETTINGS_RELAY_MIN_VERSION) return;
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = getGroup(groupId);
			if (s == null || s.isDissolved()) return;
			handSettingsOn(s, contactId);
		} finally {
			lock.unlock();
		}
	}

	private static final class HeldPost {

		private final MessageId id;
		@Nullable
		private final ContactId holder;
		private final boolean local;
		private final long due;
		private final long timer;

		private HeldPost(MessageId id, @Nullable ContactId holder,
				boolean local,
				long due, long timer) {
			this.id = id;
			this.holder = holder;
			this.local = local;
			this.due = due;
			this.timer = timer;
		}
	}

	private List<HeldPost> heldPostsIn(GroupTrState s, List<long[]> spans)
			throws DbException {
		byte[] groupId = s.getGroupId();
		byte[] localPub = localKeyIn(s);
		List<MessageId> ids = new ArrayList<>();
		List<ContactId> holders = new ArrayList<>();
		db.transaction(true, txn -> {
			BdfDictionary query = new BdfDictionary();
			query.put("messageType", 32L);
			query.put("groupId", groupId);
			for (Contact c : contactManager.getContacts(txn)) {
				org.zerionproject.core.api.sync.GroupId cg =
						messagingManager.getContactGroup(c).getId();
				try {
					for (MessageId id
							: clientHelper.getMessageIds(txn, cg, query)) {
						ids.add(id);
						holders.add(c.getId());
					}
				} catch (FormatException ex) {
					continue;
				}
			}
			BdfDictionary own = new BdfDictionary(query);
			own.put("groupSenderPubKey", localPub);
			for (MessageId id : keptUnshared(txn, own)) {
				ids.add(id);
				holders.add(null);
			}
		});
		List<HeldPost> late = new ArrayList<>();
		readStoredPosts(ids, (i, meta) -> {
			StoredRecord r = parseStoredPost(groupId, meta, localPub);
			if (r == null) return;
			long start = r.post.getTimerStart();
			for (long[] span : spans) {
				if (start < span[0] || start >= span[1]) continue;
				long timer = span[2];
				if (r.effectiveTtl <= 0 || r.effectiveTtl > timer) {
					late.add(new HeldPost(ids.get(i), holders.get(i),
							r.post.isLocal(),
							GroupTrPost.expiryTime(start, timer), timer));
				}
				break;
			}
		});
		return late;
	}

	private void applyTimerTo(Transaction txn, HeldPost p)
			throws DbException {
		BdfDictionary update = new BdfDictionary();
		update.put(MessagingManager.MSG_KEY_GROUP_EFFECTIVE_TTL, p.timer);
		try {
			clientHelper.mergeMessageMetadata(txn, p.id, update);
			if (!p.local || p.holder == null) {
				db.setCleanupDeadline(txn, p.id, p.due);
				return;
			}
			db.lowerCleanupTimerDuration(txn, p.id, p.timer);
			if (db.getMessageStatus(txn, p.holder, p.id).isSeen()) {
				db.setCleanupDeadline(txn, p.id, p.due);
			}
		} catch (org.zerionproject.core.api.db.NoSuchMessageException
				| org.zerionproject.core.api.db.NoSuchContactException
				| FormatException ex) {
		}
	}

	static byte[] groupSettingsSignedInput(byte[] groupId, long timer,
			long timestamp) {
		byte[] out = new byte[32 + 8 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 8; i++) {
			out[32 + i] = (byte) (timer >>> ((7 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[40 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[48] = (byte) 0x08;
		return out;
	}

	private BdfList settingsRecord(GroupTrState s) throws DbException {
		Settings current = settingsManager.getSettings(nsOf(s.getGroupId()));
		long ts = current.getLong(S_SETTINGS_TIMESTAMP, 0L);
		long timer = s.getDefaultAutoDeleteTimerMs();
		byte[] sig = signIn(s, SIGNING_LABEL_GROUP_SETTINGS,
				groupSettingsSignedInput(s.getGroupId(), timer, ts));
		return BdfList.of((long) MessageTypes.GROUP_SETTINGS, s.getGroupId(),
				timer, ts, sig);
	}

	private int sendSettings(Transaction txn, GroupTrState s,
			Collection<byte[]> to, BdfList record, long timestamp,
			boolean userAction) throws DbException {
		return sendSettings(txn, s, to, record, timestamp,
				MessagingManager.GROUP_PROTOCOL_V2_MIN_VERSION, userAction);
	}

	private int sendSettings(Transaction txn, GroupTrState s,
			Collection<byte[]> to, BdfList record, long timestamp,
			int neededVersion, boolean userAction) throws DbException {
		int skipped = 0;
		Reach reach = reach(txn, s);
		for (byte[] pub : to) {
			Contact c = reach.contact(pub);
			if (c == null) continue;
			if (messagingManager.getContactClientMinorVersion(txn, c.getId())
					< neededVersion) {
				skipped++;
				continue;
			}
			dispatchToContact(txn, c, timestamp, record, userAction);
		}
		return skipped;
	}

	@Override
	public int countMembersOnOlderVersion(byte[] groupId)
			throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null) return 0;
		return db.transactionWithResult(true, txn -> {
			byte[] localPub = localKeyIn(txn, s);
			Reach reach = reach(txn, s);
			int older = 0;
			for (GroupTrMember m : s.getMembers()) {
				if (Arrays.equals(m.getPubKey(), localPub)) continue;
				Contact c = reach.contact(m.getPubKey());
				if (c == null) continue;
				if (messagingManager.getContactClientMinorVersion(txn,
						c.getId())
						< MessagingManager.GROUP_PROTOCOL_V2_MIN_VERSION) {
					older++;
				}
			}
			return older;
		});
	}

	@Override
	public List<GroupTrMember> getMembersOutOfReach(byte[] groupId)
			throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null) return Collections.emptyList();
		return db.transactionWithResult(true, txn -> {
			byte[] localPub = localKeyIn(txn, s);
			Reach reach = reach(txn, s);
			List<GroupTrMember> out = new ArrayList<>();
			for (GroupTrMember m : s.getMembers()) {
				if (Arrays.equals(m.getPubKey(), localPub)) continue;
				if (reach.contact(m.getPubKey()) == null) {
					out.add(m);
				}
			}
			return out;
		});
	}

	@Override
	public boolean ownerPassesPostsOn(byte[] groupId) throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null || s.isDissolved()) return false;
		return db.transactionWithResult(true, txn -> {
			byte[] localPub = localKeyIn(txn, s);
			if (Arrays.equals(localPub, s.getCreatorPubKey())) return false;
			Contact creator = reach(txn, s).contact(s.getCreatorPubKey());
			if (creator == null) return false;
			return messagingManager.getContactClientMinorVersion(txn,
					creator.getId())
					>= MessagingManager.GROUP_POST_RELAY_MIN_VERSION;
		});
	}

	static final String RELAY_NAMESPACE_PREFIX = "grouptr-relayed:";
	static final String RELAYED_KEY = "relayed";
	static final String KEYS_SENT_KEY = "keysSent";
	private static final int MAX_RELAYED_REMEMBERED = 512;
	private static final int MAX_KEYS_SENT_REMEMBERED = 2048;
	static final long RELAYED_COPY_KEPT_MS = 7L * 24L * 60L * 60L * 1000L;

	private void relayThroughCreator(Transaction txn, GroupTrState s,
			byte[] localPub, BdfList record, long timestamp)
			throws DbException {
		byte[] creatorPub = s.getCreatorPubKey();
		if (Arrays.equals(localPub, creatorPub)) return;
		Reach reach = reach(txn, s);
		Contact creator = reach.contact(creatorPub);
		if (creator == null) return;
		BdfList unreachable = new BdfList();
		for (GroupTrMember m : s.getMembers()) {
			byte[] pub = m.getPubKey();
			if (Arrays.equals(pub, localPub)) continue;
			if (Arrays.equals(pub, creatorPub)) continue;
			if (reach.contact(pub) != null) continue;
			unreachable.add(pub);
		}
		if (unreachable.isEmpty()) return;
		if (messagingManager.getContactClientMinorVersion(txn, creator.getId())
				< MessagingManager.GROUP_POST_RELAY_MIN_VERSION) {
			return;
		}
		BdfList body = BdfList.of((long) MessageTypes.GROUP_RELAY_REQUEST,
				s.getGroupId(), unreachable, record);
		try {
			if (clientHelper.toByteArray(body).length > org.zerionproject
					.core.api.sync.SyncConstants
					.MAX_DELIVERABLE_MESSAGE_BODY_LENGTH) {
				return;
			}
		} catch (FormatException ex) {
			return;
		}
		dispatchToContact(txn, creator, timestamp, body, false);
	}

	private boolean fitsOneRecordWithRelay(BdfList record) {
		try {
			return clientHelper.toByteArray(record).length
					<= org.zerionproject.core.api.sync.SyncConstants
					.MAX_DELIVERABLE_MESSAGE_BODY_LENGTH
					- RELAY_ENVELOPE_BYTES;
		} catch (FormatException ex) {
			return false;
		}
	}

	private void handleRelayRecord(org.zerionproject.app.api.messaging.event
			.GroupTrRelayRecordEvent e) {
		if (e.getMessageType() == MessageTypes.GROUP_RELAY_REQUEST) {
			handleRelayRequest(e);
		} else if (e.getMessageType() == MessageTypes.GROUP_MEMBER_KEYS) {
			handleMemberKeys(e);
		}
	}

	private void handleRelayRequest(org.zerionproject.app.api.messaging.event
			.GroupTrRelayRecordEvent e) {
		BdfList r = e.getRecord();
		byte[] groupId;
		try {
			groupId = r.getRaw(1);
		} catch (FormatException ex) {
			return;
		}
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = getGroup(groupId);
			if (s == null || s.isDissolved()) return;
			byte[] localPub = localKeyIn(s);
			if (!Arrays.equals(localPub, s.getCreatorPubKey())) return;
			byte[] requester = contactKeyIn(s, e.getContactId());
			if (requester == null || Arrays.equals(requester, localPub)
					|| !isMemberOrCreator(s, requester)) {
				return;
			}
			BdfList listed = r.getList(2);
			if (listed.size() > s.getMembers().size()) return;
			BdfList inner = r.getList(3);
			int type = inner.getInt(0);
			if (!Arrays.equals(inner.getRaw(1), groupId)) return;
			byte[] signer = inner.getRaw(3);
			if (!Arrays.equals(signer, requester)) return;
			long now = clock.currentTimeMillis();
			long kept;
			byte[] signed;
			if (type == MessageTypes.GROUP_POST) {
				long epoch = inner.getLong(2);
				String name = inner.getString(4);
				byte[] body = inner.getRaw(5);
				long ttl = inner.size() > 7 ? inner.getLong(7) : 0L;
				signed = buildGroupPostSignedInput(groupId, (int) epoch,
						signer, name, bodyHash(body), e.getTimestamp(), ttl);
				if (!verifyIn(s, inner.getRaw(6), "org.zerionproject/GROUP_POST",
						signed, signer)) {
					return;
				}
				long effective = effectiveTtl(ttl,
						s.getDefaultAutoDeleteTimerMs());
				if (effective > 0 && now >= GroupTrPost.expiryTime(
						e.getTimestamp(), effective)) {
					return;
				}
				kept = effective > 0
						? Math.min(effective, RELAYED_COPY_KEPT_MS)
						: RELAYED_COPY_KEPT_MS;
			} else if (type == MessageTypes.GROUP_POST_DELETE) {
				signed = GroupTrPostRemovals.signedInput(groupId,
						inner.getLong(2), signer, inner.getRaw(4),
						inner.getLong(5));
				if (!verifyIn(s, inner.getRaw(6), SIGNING_LABEL_GROUP_POST_DELETE,
						signed, signer)) {
					return;
				}
				kept = RELAYED_COPY_KEPT_MS;
			} else {
				return;
			}
			byte[] authorMlDsa = mlDsaIn(s, signer);
			if (authorMlDsa == null) return;
			String identity = toHexString(crypto.hash(GROUP_RELAY_SEEN_LABEL,
					signed));
			String ns = RELAY_NAMESPACE_PREFIX + toHexString(groupId);
			if (parseSeen(settingsManager.getSettings(ns).get(RELAYED_KEY))
					.contains(identity)) {
				return;
			}
			BdfList keysRecord = memberKeysRecord(s, signer, authorMlDsa, now);
			long duration = kept;
			long timestamp = e.getTimestamp();
			db.transaction(false, txn -> {
				Settings held = settingsManager.getSettings(txn, ns);
				java.util.LinkedHashSet<String> relayed =
						parseSeen(held.get(RELAYED_KEY));
				if (!relayed.add(identity)) return;
				while (relayed.size() > MAX_RELAYED_REMEMBERED) {
					relayed.remove(relayed.iterator().next());
				}
				java.util.LinkedHashSet<String> keysSent =
						parseSeen(held.get(KEYS_SENT_KEY));
				java.util.Set<String> handled = new java.util.HashSet<>();
				Reach reach = reach(txn, s);
				long keysTimestamp = Math.min(now, timestamp - 1);
				for (int i = 0; i < listed.size(); i++) {
					byte[] pub = listed.getRaw(i);
					if (Arrays.equals(pub, signer)) continue;
					if (Arrays.equals(pub, localPub)) continue;
					if (!handled.add(toHexString(pub))) continue;
					GroupTrMember listedMember = null;
					for (GroupTrMember m : s.getMembers()) {
						if (Arrays.equals(m.getPubKey(), pub)) listedMember = m;
					}
					if (listedMember == null) continue;
					Contact c = reach.contact(pub);
					if (c == null) continue;
					if (messagingManager.getContactClientMinorVersion(txn,
							c.getId())
							< MessagingManager.GROUP_POST_RELAY_MIN_VERSION) {
						continue;
					}
					if (keysSent.add(relayPair(pub,
							listedMember.getJoinedAtEpoch(), signer))) {
						dispatchToContact(txn, c, keysTimestamp, keysRecord,
								false);
					}
					MessageId copy = dispatchToContact(txn, c, timestamp, inner,
							dispatchedRecordMetadata(inner), false);
					db.setCleanupTimerDuration(txn, copy, duration);
					db.startCleanupTimer(txn, copy);
				}
				while (keysSent.size() > MAX_KEYS_SENT_REMEMBERED) {
					keysSent.remove(keysSent.iterator().next());
				}
				Settings upd = new Settings();
				upd.put(RELAYED_KEY, joinSeen(relayed));
				upd.put(KEYS_SENT_KEY, joinSeen(keysSent));
				settingsManager.mergeSettings(txn, upd, ns);
			});
		} catch (DbException | FormatException | RuntimeException ex) {
		} finally {
			lock.unlock();
		}
	}

	private static String relayPair(byte[] memberPub, long joinedAtEpoch,
			byte[] authorPub) {
		return toHexString(memberPub) + ":" + joinedAtEpoch + ":"
				+ toHexString(authorPub);
	}

	private void forgetRelayPairs(byte[] groupId, byte[] memberPub) {
		String ns = RELAY_NAMESPACE_PREFIX + toHexString(groupId);
		String prefix = toHexString(memberPub) + ":";
		try {
			db.transaction(false, txn -> {
				Settings held = settingsManager.getSettings(txn, ns);
				java.util.LinkedHashSet<String> keysSent =
						parseSeen(held.get(KEYS_SENT_KEY));
				if (!keysSent.removeIf(pair -> pair.startsWith(prefix))) return;
				Settings upd = new Settings();
				upd.put(KEYS_SENT_KEY, joinSeen(keysSent));
				settingsManager.mergeSettings(txn, upd, ns);
			});
		} catch (DbException ex) {
		}
	}

	private void redecidePendingPostsOf(GroupTrState s, byte[] author)
			throws DbException {
		byte[] groupId = s.getGroupId();
		List<MessageId> ids = new ArrayList<>();
		List<byte[]> deliverers = new ArrayList<>();
		byte[] localPub = db.transactionWithResult(true, txn -> {
			Reach reach = reach(txn, s);
			BdfDictionary query = new BdfDictionary();
			query.put("messageType", 32L);
			query.put("groupId", groupId);
			query.put("groupSenderPubKey", author);
			query.put(MessagingManager.MSG_KEY_GROUP_POST_STATE,
					(long) MessagingManager.GROUP_POST_STATE_PENDING);
			for (Contact c : contactManager.getContacts(txn)) {
				org.zerionproject.core.api.sync.GroupId cg =
						messagingManager.getContactGroup(c).getId();
				try {
					for (MessageId id : clientHelper.getMessageIds(txn, cg,
							query)) {
						ids.add(id);
						deliverers.add(reach.keyOrNone(c.getId()));
					}
				} catch (FormatException ex) {
				}
			}
			return localKeyIn(txn, s);
		});
		long now = clock.currentTimeMillis();
		for (int i = 0; i < ids.size(); i++) {
			decideStoredPost(groupId, ids.get(i), deliverers.get(i), s, now,
					localPub);
		}
	}

	private BdfList memberKeysRecord(GroupTrState s, byte[] memberPub,
			byte[] mlDsa, long timestamp) throws DbException {
		byte[] sig = signIn(s, SIGNING_LABEL_GROUP_MEMBER_KEYS,
				memberKeysSignedInput(s.getGroupId(), memberPub, mlDsa,
						timestamp));
		return BdfList.of((long) MessageTypes.GROUP_MEMBER_KEYS,
				s.getGroupId(), memberPub, mlDsa, timestamp, sig);
	}

	byte[] memberKeysSignedInput(byte[] groupId, byte[] memberPub,
			byte[] mlDsa, long timestamp) {
		byte[] mlHash = crypto.hash(GROUP_MEMBER_KEYS_ML_DSA_LABEL, mlDsa);
		byte[] out = new byte[32 + 32 + mlHash.length + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		System.arraycopy(memberPub, 0, out, 32, 32);
		System.arraycopy(mlHash, 0, out, 64, mlHash.length);
		int off = 64 + mlHash.length;
		for (int i = 0; i < 8; i++) {
			out[off + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[off + 8] = GROUP_MEMBER_KEYS_DOMAIN;
		return out;
	}

	private void handleMemberKeys(org.zerionproject.app.api.messaging.event
			.GroupTrRelayRecordEvent e) {
		BdfList r = e.getRecord();
		byte[] groupId;
		try {
			groupId = r.getRaw(1);
		} catch (FormatException ex) {
			return;
		}
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = getGroup(groupId);
			if (s == null || s.isDissolved()) return;
			byte[] from = contactKeyIn(s, e.getContactId());
			if (from == null || !Arrays.equals(from, s.getCreatorPubKey())) {
				return;
			}
			byte[] member = r.getRaw(2);
			byte[] mlDsa = r.getRaw(3);
			long timestamp = r.getLong(4);
			byte[] sig = r.getRaw(5);
			byte[] localPub = localKeyIn(s);
			if (Arrays.equals(member, localPub)
					|| Arrays.equals(member, s.getCreatorPubKey())) {
				return;
			}
			List<GroupTrMember> members = s.getMembers();
			int index = -1;
			for (int i = 0; i < members.size(); i++) {
				if (Arrays.equals(members.get(i).getPubKey(), member)) {
					index = i;
					break;
				}
			}
			if (index < 0) return;
			if (mlDsaIn(s, member) != null) return;
			if (!verifyIn(s, sig, SIGNING_LABEL_GROUP_MEMBER_KEYS,
					memberKeysSignedInput(groupId, member, mlDsa, timestamp),
					s.getCreatorPubKey())) {
				return;
			}
			GroupTrMember m = members.get(index);
			List<GroupTrMember> next = new ArrayList<>(members);
			next.set(index, new GroupTrMember(m.getPubKey(), m.getName(),
					m.getJoinedAt(), m.getJoinedAtEpoch(), m.getRole(), mlDsa));
			s.setMembers(next);
			persist(s);
			mlDsaKeys.invalidate();
			removals.retryHeld(groupId, member);
			redecidePendingPostsOf(s, member);
			posts.forgetHistory(toHexString(groupId));
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(groupId,
					org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent.Kind.UPDATED));
		} catch (DbException | FormatException | RuntimeException ex) {
		} finally {
			lock.unlock();
		}
	}

	@Override
	public Map<String, org.zerionproject.app.api.grouptr.GroupTrPostDelivery>
			getOwnPostDeliveries(byte[] groupId) throws DbException {
		return ownPostDeliveries(groupId, null);
	}

	@Override
	public Map<String, org.zerionproject.app.api.grouptr.GroupTrPostDelivery>
			getOwnPostDeliveries(byte[] groupId, Collection<byte[]> postIds)
			throws DbException {
		java.util.Set<String> only = new java.util.HashSet<>();
		for (byte[] id : postIds) only.add(toHexString(id));
		return ownPostDeliveries(groupId, only);
	}

	private Map<String, org.zerionproject.app.api.grouptr.GroupTrPostDelivery>
			ownPostDeliveries(byte[] groupId,
			@Nullable java.util.Set<String> only) throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null) return Collections.emptyMap();
		String group = toHexString(groupId);
		byte[] localPub = null;
		Map<String, Long> shown = new java.util.LinkedHashMap<>();
		List<String> postOf = new ArrayList<>();
		List<GroupTrOwnCopies.Ref> refs = new ArrayList<>();
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			java.util.Set<String> held = new java.util.HashSet<>();
			for (GroupTrPost p : getRecentPosts(groupId)) {
				byte[] id = p.getPostId();
				if (!p.isLocal() || id == null) continue;
				String post = toHexString(id);
				held.add(post);
				localPub = p.getSenderPubKey();
				if (only == null || only.contains(post)) {
					shown.put(post, p.getEpoch());
				}
			}
			if (only == null) ownCopies.retain(group, held);
			for (String post : shown.keySet()) {
				for (GroupTrOwnCopies.Ref r : ownCopies.copies(group, post)) {
					postOf.add(post);
					refs.add(r);
				}
			}
		} finally {
			lock.unlock();
		}
		if (localPub == null || shown.isEmpty()) return Collections.emptyMap();
		List<GroupTrPostDeliveries.Copy> copies = new ArrayList<>();
		for (int from = 0; from < refs.size(); from += STORED_POSTS_PER_READ) {
			int start = from;
			int end = Math.min(refs.size(), from + STORED_POSTS_PER_READ);
			db.transaction(true, txn -> {
				for (int i = start; i < end; i++) {
					GroupTrOwnCopies.Ref r = refs.get(i);
					org.zerionproject.core.api.sync.MessageStatus status;
					try {
						status = db.getMessageStatus(txn, r.holder.contact,
								r.id);
					} catch (org.zerionproject.core.api.db
							.NoSuchMessageException
							| org.zerionproject.core.api.db
							.NoSuchContactException ex) {
						ownCopies.drop(r.id);
						continue;
					}
					String post = postOf.get(i);
					Long epoch = shown.get(post);
					copies.add(new GroupTrPostDeliveries.Copy(post,
							epoch == null ? 0L : epoch, r.holder.member,
							status.isSent(), status.isSeen()));
				}
			});
		}
		List<GroupTrMember> others = new ArrayList<>();
		for (GroupTrMember m : s.getMembers()) {
			if (!Arrays.equals(m.getPubKey(), localPub)) others.add(m);
		}
		return GroupTrPostDeliveries.of(copies, others);
	}

	private void noteOwnCopy(byte[] groupId, byte[] postId, Contact c,
			@Nullable byte[] memberKey, MessageId id, boolean flooded) {
		ownCopies.add(groupId, postId, c.getId(), memberKey != null
				? memberKey : c.getAuthor().getPublicKey().getEncoded(), id,
				flooded);
	}

	private static boolean floodedOverMesh(BdfDictionary meta) {
		try {
			return meta.getBoolean(
					MessagingManager.MSG_KEY_MESH_GROUP_PENDING, false);
		} catch (FormatException ex) {
			return false;
		}
	}

	private void ownCopiesChanged(Collection<MessageId> ids) {
		for (GroupTrOwnCopies.Changed c : ownCopies.changed(ids)) {
			try {
				eventBus.broadcast(new org.zerionproject.app.api.messaging
						.event.GroupTrOwnPostStateChangedEvent(c.groupId,
						c.postIds));
			} catch (RuntimeException ex) {
			}
		}
	}

	@Override
	public long getGroupPermissions(byte[] groupId) throws DbException {
		return memberInvites.getPermissions(groupId);
	}

	@Override
	public int setMembersMayInvite(byte[] groupId, boolean allowed)
			throws DbException {
		return memberInvites.setMembersMayInvite(groupId, allowed);
	}

	@Override
	public org.zerionproject.app.api.grouptr.MemberInviteAvailability
			getMemberInviteAvailability(byte[] groupId) throws DbException {
		return memberInvites.getAvailability(groupId);
	}

	@Override
	public boolean canReceiveMemberInvite(ContactId contactId)
			throws DbException {
		return memberInvites.canReceive(contactId);
	}

	@Override
	public boolean canReceiveMemberInvite(byte[] groupId, ContactId contactId)
			throws DbException {
		return memberInvites.canReceive(groupId, contactId);
	}

	@Override
	public boolean hasInviterGrant(byte[] groupId, byte[] memberPubKey)
			throws DbException {
		return memberInvites.hasGrant(groupId, memberPubKey);
	}

	@Override
	public boolean canReceiveInviterGrant(byte[] groupId, byte[] memberPubKey)
			throws DbException {
		return memberInvites.canReceiveGrant(groupId, memberPubKey);
	}

	@Override
	public int setInviterGrant(byte[] groupId, byte[] memberPubKey,
			boolean granted) throws DbException {
		return memberInvites.setGrant(groupId, memberPubKey, granted);
	}

	@Override
	public long getInviterGrantFlags(byte[] groupId, byte[] memberPubKey)
			throws DbException {
		return memberInvites.grantFlags(groupId, memberPubKey);
	}

	@Override
	public org.zerionproject.app.api.grouptr.AdminRequestAvailability
			getRemovalRequestAvailability(byte[] groupId)
			throws DbException {
		return memberInvites.removalAvailability(groupId);
	}

	@Override
	public org.zerionproject.app.api.grouptr.AdminRequestAvailability
			getTimerRequestAvailability(byte[] groupId) throws DbException {
		return memberInvites.timerAvailability(groupId);
	}

	@Override
	public void requestMemberRemoval(byte[] groupId, byte[] targetPubKey)
			throws DbException {
		memberInvites.requestRemoval(groupId, targetPubKey);
	}

	@Override
	public void requestGroupTimer(byte[] groupId, long ms)
			throws DbException {
		memberInvites.requestTimer(groupId, ms);
	}

	@Override
	public java.util.Set<String> getPendingRemovalRequests(byte[] groupId)
			throws DbException {
		return memberInvites.pendingRemovals(groupId);
	}

	@Nullable
	@Override
	public Long getPendingTimerRequest(byte[] groupId) throws DbException {
		return memberInvites.pendingTimer(groupId);
	}

	@Override
	public int clearExpiredAdminRequests(byte[] groupId)
			throws DbException {
		return memberInvites.clearExpiredRequests(groupId);
	}

	@Override
	public List<GroupTrAdminAction> getAdminActions(byte[] groupId)
			throws DbException {
		return memberInvites.adminActions(groupId);
	}

	@Override
	public void inviteContactAsMember(byte[] groupId, ContactId contactId)
			throws DbException {
		memberInvites.invite(groupId, contactId);
	}

	@Override
	public void acceptMemberInvite(byte[] groupId, ContactId inviter)
			throws DbException {
		memberInvites.accept(groupId, inviter);
	}

	@Override
	public void acceptMemberInvite(byte[] groupId, ContactId inviter,
			@Nullable String incognitoName) throws DbException {
		memberInvites.accept(groupId, inviter, incognitoName);
	}

	@Override
	public void declineMemberInvite(byte[] groupId, ContactId inviter)
			throws DbException {
		memberInvites.decline(groupId, inviter);
	}

	@Override
	public boolean isWaitingForAdmin(byte[] groupId) throws DbException {
		return memberInvites.isWaitingForAdmin(groupId);
	}

	private void handleMemberInviteVersion(
			org.zerionproject.core.api.versioning.event
					.ClientVersionUpdatedEvent e) {
		org.zerionproject.core.api.versioning.ClientVersion v =
				e.getClientVersion();
		if (!v.getClientId().equals(MessagingManager.CLIENT_ID)) return;
		if (v.getMajorVersion() != MessagingManager.MAJOR_VERSION) return;
		memberInvites.onClientVersionUpdated(e.getContactId(),
				v.getMinorVersion());
	}

	private final class MemberInvitesHost
			implements GroupTrMemberInvites.Host {

		@Nullable
		@Override
		public GroupTrState getGroup(byte[] groupId) throws DbException {
			return GroupTrManagerImpl.this.getGroup(groupId);
		}

		@Override
		public Collection<GroupTrState> getGroups() throws DbException {
			return GroupTrManagerImpl.this.getGroups();
		}

		@Override
		public java.util.concurrent.locks.ReentrantLock lockFor(
				byte[] groupId) {
			return GroupTrManagerImpl.this.lockFor(groupId);
		}

		@Nullable
		@Override
		public byte[] senderPubKey(GroupTrState s, ContactId contactId) {
			return contactKeyIn(s, contactId);
		}

		@Nullable
		@Override
		public byte[] identityOf(ContactId contactId) {
			return lookupSenderPubKey(contactId);
		}

		@Nullable
		@Override
		public Contact findContact(Transaction txn, GroupTrState s,
				byte[] pubKey) throws DbException {
			return reach(txn, s).contact(pubKey);
		}

		@Nullable
		@Override
		public byte[] keyOf(Transaction txn, GroupTrState s, Contact c)
				throws DbException {
			return reach(txn, s).key(c.getId());
		}

		@Override
		public byte[] localKey(GroupTrState s) throws DbException {
			return localKeyIn(s);
		}

		@Override
		public LocalAuthor localAuthor() throws DbException {
			return GroupTrManagerImpl.this.localAuthor();
		}

		@Override
		public GroupTrKeys.Binding bind(byte[] groupId, GroupTrKeys.Own own,
				long timestamp, boolean identitySigned) throws DbException {
			return bindAs(groupId, own, timestamp, identitySigned);
		}

		@Override
		public byte[] signAsIdentity(String label, byte[] signed)
				throws DbException {
			return GroupTrManagerImpl.this.signAsIdentity(label, signed);
		}

		@Override
		public GroupTrKeys keys() {
			return keys;
		}

		@Override
		public void dispatch(Transaction txn, Contact c, long timestamp,
				BdfList body, boolean userAction) throws DbException {
			dispatchToContact(txn, c, timestamp, body, userAction);
		}

		@Override
		public byte[] sign(GroupTrState s, String label, byte[] signed)
				throws DbException {
			return signIn(s, label, signed);
		}

		@Override
		public boolean verify(GroupTrState s, byte[] sig, String label,
				byte[] signed, byte[] pubKey) {
			return verifyIn(s, sig, label, signed, pubKey);
		}

		@Nullable
		@Override
		public byte[] knownMlDsaKey(byte[] pubKey) throws DbException {
			return lookupPeerMlDsaPubKey(pubKey);
		}

		@Nullable
		@Override
		public byte[] knownMlDsaKey(GroupTrState s, byte[] pubKey)
				throws DbException {
			return mlDsaIn(s, pubKey);
		}

		@Override
		public byte[] deriveGroupId(String creatorName, byte[] creatorPubKey,
				String name, byte[] salt) throws FormatException {
			return GroupTrManagerImpl.this.deriveGroupId(creatorName,
					creatorPubKey, name, salt);
		}

		@Override
		public byte[] deriveKeyedGroupId(String creatorName,
				byte[] creatorPubKey, byte[] creatorMlDsa, String name,
				byte[] salt) throws FormatException {
			return GroupTrManagerImpl.this.deriveKeyedGroupId(creatorName,
					creatorPubKey, creatorMlDsa, name, salt);
		}

		@Override
		public void materializeKeyed(GroupTrState s, Settings extra,
				GroupTrKeys.Own own, ContactId inviter, byte[] inviterIdentity,
				byte[] inviterKey, byte[] inviterMlDsa, long bindingTimestamp)
				throws DbException {
			db.transaction(false, txn -> {
				try {
					Settings out = serializeState(s);
					out.putAll(extra);
					settingsManager.mergeSettings(txn, out,
							nsOf(s.getGroupId()));
				} catch (FormatException ex) {
					throw new DbException(ex);
				}
				keys.store(txn, s.getGroupId(), own);
				keys.storeBinding(txn, s.getGroupId(), inviter.getInt(),
						inviterIdentity, inviterKey, inviterMlDsa,
						bindingTimestamp);
				addToIndex(txn, s.getGroupId());
			});
			mlDsaKeys.invalidate();
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(s.getGroupId(),
					org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent.Kind.CREATED));
		}

		@Override
		public void storeBinding(byte[] groupId, ContactId contactId,
				byte[] identity, GroupTrKeys.Binding b) throws DbException {
			db.transaction(false, txn -> keys.storeBinding(txn, groupId,
					contactId.getInt(), identity, b.pub, b.mlDsa,
					b.timestamp));
			mlDsaKeys.invalidate();
		}

		@Override
		public void materialize(GroupTrState s, Settings extra)
				throws DbException {
			db.transaction(false, txn -> {
				try {
					Settings out = serializeState(s);
					out.putAll(extra);
					settingsManager.mergeSettings(txn, out,
							nsOf(s.getGroupId()));
				} catch (FormatException ex) {
					throw new DbException(ex);
				}
				addToIndex(txn, s.getGroupId());
			});
			mlDsaKeys.invalidate();
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(s.getGroupId(),
					org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent.Kind.CREATED));
		}

		@Override
		public void removeFromDevice(byte[] groupId) throws DbException {
			GroupTrManagerImpl.this.removeFromDevice(groupId);
		}

		@Override
		public void addMember(byte[] groupId, byte[] pubKey, String name,
				byte[] mlDsaPubKey) throws DbException {
			GroupTrManagerImpl.this.addMember(groupId, pubKey, name,
					mlDsaPubKey, false);
		}

		@Override
		public void sendMemberListSnapshot(byte[] groupId)
				throws DbException {
			GroupTrManagerImpl.this.sendMemberListSnapshot(groupId);
		}

		@Override
		public void setIncognitoName(byte[] groupId, String name)
				throws DbException {
			db.transaction(false, txn ->
					storeIncognitoName(txn, groupId, name));
		}

		@Override
		public void removeMemberOnRequest(byte[] groupId, byte[] pubKey)
				throws DbException {
			GroupTrManagerImpl.this.removeMember(groupId, pubKey, false);
		}

		@Override
		public void setTimerOnRequest(byte[] groupId, long ms)
				throws DbException {
			GroupTrManagerImpl.this.setGroupAutoDeleteTimer(groupId, ms,
					false);
		}
	}

	private final class KeyExchangeHost implements GroupTrKeyExchange.Host {

		@Nullable
		@Override
		public GroupTrState getGroup(byte[] groupId) throws DbException {
			return GroupTrManagerImpl.this.getGroup(groupId);
		}

		@Override
		public Collection<GroupTrState> getGroups() throws DbException {
			return GroupTrManagerImpl.this.getGroups();
		}

		@Override
		public java.util.concurrent.locks.ReentrantLock lockFor(
				byte[] groupId) {
			return GroupTrManagerImpl.this.lockFor(groupId);
		}

		@Override
		public void dispatch(Transaction txn, Contact c, long timestamp,
				BdfList body) throws DbException {
			dispatchToContact(txn, c, timestamp, body, false);
		}

		@Nullable
		@Override
		public GroupTrKeys.Binding ownBinding(byte[] groupId,
				boolean identitySigned) throws DbException {
			return GroupTrManagerImpl.this.ownBinding(groupId,
					identitySigned);
		}

		@Override
		public boolean isRemoved(byte[] groupId, byte[] pubKey)
				throws DbException {
			return memberInvites.removedByCreator(groupId, pubKey)
					|| order.departures(groupId).containsKey(
					toHexString(pubKey));
		}

		@Override
		public byte[] localKey(GroupTrState s) throws DbException {
			return localKeyIn(s);
		}

		@Override
		public byte[] sign(GroupTrState s, String label, byte[] signed)
				throws DbException {
			return signIn(s, label, signed);
		}

		@Override
		public boolean verify(GroupTrState s, byte[] sig, String label,
				byte[] signed, byte[] pubKey) {
			return verifyIn(s, sig, label, signed, pubKey);
		}

		@Nullable
		@Override
		public byte[] boundIdentity(GroupTrState s, byte[] pubKey)
				throws DbException {
			return GroupTrManagerImpl.this.boundIdentity(s, pubKey);
		}

		@Override
		public void noteRemovedContact(byte[] groupId, byte[] pubKey,
				byte[] tag) throws DbException {
			memberInvites.noteRemovedContact(groupId, pubKey, tag);
		}

		@Override
		public void forgetRemovedTag(byte[] groupId, byte[] tag)
				throws DbException {
			memberInvites.forgetRemovedTag(groupId, tag);
		}

		@Override
		public void bindingsChanged(byte[] groupId) {
			mlDsaKeys.invalidate();
			posts.forgetHistory(toHexString(groupId));
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(groupId,
					org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent.Kind.UPDATED));
		}
	}

	private boolean verify(byte[] sig, String label, byte[] signed,
			byte[] pubKeyBytes) {
		try {
			return verifyAccountKey(sig, label, signed, pubKeyBytes,
					lookupPeerMlDsaPubKey(pubKeyBytes));
		} catch (DbException ex) {
			return false;
		}
	}

	private boolean verifyAccountKey(byte[] sig, String label, byte[] signed,
			byte[] pubKeyBytes, @Nullable byte[] peerMlDsaPub) {
		if (signed.length == 0) return false;
		try {
			if (peerMlDsaPub == null) return false;
			if (sig.length != org.zerionproject.core.api.crypto
					.PostQuantumConstants.HYBRID_SIGNATURE_BYTES) {
				return false;
			}
			org.zerionproject.core.api.crypto.HybridSignaturePublicKey
					hybridPub = new org.zerionproject.core.api.crypto
					.HybridSignaturePublicKey(pubKeyBytes, peerMlDsaPub);
			return crypto.verifyHybridSignature(sig, label, signed,
					hybridPub);
		} catch (GeneralSecurityException ex) {
			return false;
		}
	}

	private byte[] buildGroupPostSignedInput(byte[] groupId, int epoch,
			byte[] senderPubKey, String senderName, byte[] ctHash,
			long timestamp, long ttlMs) {
		byte[] nameHash = crypto.hash(
				"org.zerionproject/GROUP_POST_NAME",
				senderName.getBytes(
						java.nio.charset.StandardCharsets.UTF_8));
		byte[] out = new byte[32 + 4 + 32 + nameHash.length
				+ ctHash.length + 8 + 8];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 4; i++) {
			out[32 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		System.arraycopy(senderPubKey, 0, out, 36, 32);
		System.arraycopy(nameHash, 0, out, 68, nameHash.length);
		int off = 68 + nameHash.length;
		System.arraycopy(ctHash, 0, out, off, ctHash.length);
		off += ctHash.length;
		for (int i = 0; i < 8; i++) {
			out[off + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		off += 8;
		for (int i = 0; i < 8; i++) {
			out[off + i] = (byte) (ttlMs >>> ((7 - i) * 8));
		}
		return out;
	}

	@javax.annotation.Nullable
	private byte[] lookupPeerMlDsaPubKey(byte[] ed25519PubKey)
			throws DbException {
		return mlDsaKeys.lookup(ed25519PubKey);
	}

	@javax.annotation.Nullable
	private byte[] lookupLocalMlDsaPubKey(byte[] ed25519PubKey)
			throws DbException {
		LocalAuthor la = db.transactionWithResult(true,
				identityManager::getLocalAuthor);
		if (!Arrays.equals(la.getPublicKey().getEncoded(), ed25519PubKey)) {
			return null;
		}
		return identityManager.getLocalMlDsaSigPublicKey();
	}

	@javax.annotation.Nullable
	private byte[] lookupContactMlDsaPubKey(byte[] ed25519PubKey)
			throws DbException {
		return db.transactionWithNullableResult(true, txn -> {
			for (Contact c : contactManager.getContacts(txn)) {
				byte[] p = c.getAuthor().getPublicKey().getEncoded();
				if (Arrays.equals(p, ed25519PubKey)) {
					return c.getMlDsaSigPublicKey();
				}
			}
			return null;
		});
	}

	private Settings serializeState(GroupTrState s) throws FormatException {
		Settings out = new Settings();
		if (s.usesGroupKeys()) out.putInt(S_KEY_SCHEME, s.getKeyScheme());
		out.put(S_NAME, s.getName());
		out.put(S_SALT, toHexString(s.getSalt()));
		out.put(S_CREATOR_PUBKEY, toHexString(s.getCreatorPubKey()));
		out.put(S_CREATOR_NAME, s.getCreatorName());
		out.putLong(S_CREATED, s.getCreated());
		out.putLong(S_EPOCH, s.getEpoch());
		out.putBoolean(S_DISSOLVED, s.isDissolved());
		out.putBoolean(S_REMOVED, false);
		out.putLong(S_DEFAULT_TTL, s.getDefaultAutoDeleteTimerMs());
		BdfList list = new BdfList();
		for (GroupTrMember m : s.getMembers()) {
			BdfList ml = new BdfList();
			ml.add(m.getPubKey());
			ml.add(m.getName());
			ml.add(m.getJoinedAt());
			ml.add(m.getJoinedAtEpoch());
			ml.add((long) m.getRole().getInt());
			byte[] mldsa = m.getMlDsaPubKey();
			if (mldsa != null) ml.add(mldsa);
			list.add(ml);
		}
		out.put(S_MEMBERS, toHexString(clientHelper.toByteArray(list)));
		return out;
	}

	private void persist(GroupTrState s)
			throws DbException, FormatException {
		settingsManager.mergeSettings(serializeState(s),
				nsOf(s.getGroupId()));
	}

	private void persist(Transaction txn, GroupTrState s)
			throws DbException, FormatException {
		settingsManager.mergeSettings(txn, serializeState(s),
				nsOf(s.getGroupId()));
	}

	private GroupTrState deserialize(byte[] groupId, Settings s)
			throws FormatException {
		String name = s.get(S_NAME);
		String saltHex = s.get(S_SALT);
		String creatorPubHex = s.get(S_CREATOR_PUBKEY);
		String creatorName = s.get(S_CREATOR_NAME);
		long created = s.getLong(S_CREATED, 0L);
		long epoch = s.getLong(S_EPOCH, 0L);
		boolean dissolved = s.getBoolean(S_DISSOLVED, false);
		long defaultTtl = s.getLong(S_DEFAULT_TTL, 0L);
		String membersHex = s.get(S_MEMBERS);
		if (name == null || saltHex == null || creatorPubHex == null
				|| creatorName == null || membersHex == null) {
			throw new FormatException();
		}
		byte[] salt = fromHexString(saltHex);
		byte[] creatorPub = fromHexString(creatorPubHex);
		BdfList memberList = clientHelper.toList(fromHexString(membersHex));
		List<GroupTrMember> members = new ArrayList<>(memberList.size());
		for (int i = 0; i < memberList.size(); i++) {
			BdfList ml = memberList.getList(i);
			MemberRole r = ml.size() >= 5
					? MemberRole.valueOf(ml.getLong(4).intValue())
					: MemberRole.MEMBER;
			byte[] pk = ml.getRaw(0);
			MemberRole effective = Arrays.equals(pk,
					fromHexString(creatorPubHex))
					? MemberRole.CREATOR : r;
			byte[] mldsa = ml.size() >= 6 ? ml.getOptionalRaw(5) : null;
			members.add(new GroupTrMember(pk, ml.getString(1),
					ml.getLong(2), ml.getLong(3), effective, mldsa));
		}
		int scheme = s.getInt(S_KEY_SCHEME, GroupTrState.SCHEME_ACCOUNT_KEYS);
		if (scheme != GroupTrState.SCHEME_ACCOUNT_KEYS
				&& scheme != GroupTrState.SCHEME_GROUP_KEYS) {
			throw new FormatException();
		}
		return new GroupTrState(groupId, name, salt, creatorPub,
				creatorName, created, epoch, dissolved, members,
				defaultTtl, scheme);
	}

	private void addToIndex(Transaction txn, byte[] groupId)
			throws DbException {
		synchronized (indexLock) {
			Settings index =
					settingsManager.getSettings(txn, SETTINGS_NS_INDEX);
			String out = mergedIndexOrNull(index, groupId);
			if (out != null) {
				Settings s = new Settings();
				s.put(S_GROUP_IDS, out);
				settingsManager.mergeSettings(txn, s, SETTINGS_NS_INDEX);
			}
		}
	}

	@Nullable
	private String mergedIndexOrNull(Settings index, byte[] groupId) {
		String existing = index.get(S_GROUP_IDS);
		String hex = toHexString(groupId);
		java.util.TreeSet<String> ids = new java.util.TreeSet<>();
		if (existing != null && !existing.isEmpty()) {
			for (String p : existing.split(",")) {
				if (!p.isEmpty()) ids.add(p);
			}
		}
		if (!ids.add(hex)) return null;
		return String.join(",", ids);
	}

	private void removeFromIndex(Transaction txn, byte[] groupId)
			throws DbException {
		synchronized (indexLock) {
			Settings index =
					settingsManager.getSettings(txn, SETTINGS_NS_INDEX);
			String existing = index.get(S_GROUP_IDS);
			if (existing == null || existing.isEmpty()) return;
			String hex = toHexString(groupId);
			java.util.TreeSet<String> ids = new java.util.TreeSet<>();
			for (String p : existing.split(",")) {
				if (p.isEmpty() || p.equals(hex)) continue;
				ids.add(p);
			}
			Settings out = new Settings();
			out.put(S_GROUP_IDS, String.join(",", ids));
			settingsManager.mergeSettings(txn, out, SETTINGS_NS_INDEX);
		}
	}

	@Override
	public void removeFromDevice(byte[] groupId) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			String hex = toHexString(groupId);
			DbException sweepFailure = null;
			for (int attempt = 0; attempt < 3; attempt++) {
				try {
					db.transaction(false, txn -> {
						BdfDictionary query = new BdfDictionary();
						query.put("groupId", groupId);
						for (Contact c : contactManager.getContacts(txn)) {
							try {
								org.zerionproject.core.api.sync.GroupId
										contactGid = messagingManager
												.getContactGroup(c).getId();
								Collection<MessageId> msgs = clientHelper
										.getMessageIds(txn, contactGid, query);
								for (MessageId m : msgs) {
									try {
										db.removeMessage(txn, m);
									} catch (org.zerionproject.core.api.db
											.NoSuchMessageException ignored) {
									}
								}
							} catch (FormatException ignored) {
							}
						}
						for (MessageId m : keptUnshared(txn, query)) {
							try {
								db.removeMessage(txn, m);
							} catch (org.zerionproject.core.api.db
									.NoSuchMessageException ignored) {
							}
						}
						dropKeptStoreIfEmpty(txn);
					});
					sweepFailure = null;
					break;
				} catch (DbException e) {
					sweepFailure = e;
				}
			}
			if (sweepFailure != null) {
				throw sweepFailure;
			}
			settingsManager.deleteNamespaces(groupNamespaces(groupId));
			clearInvitePendingFor(groupId);
			db.transaction(false, txn -> removeFromIndex(txn, groupId));
			settingsManager.deleteSettings(UNREAD_NAMESPACE,
					Collections.singletonList(hex));
			posts.forget(hex);
			ownCopies.forget(hex);
			removals.forget(groupId);
			pendingHeld.keySet().removeIf(k -> k.endsWith(":" + hex));
			mlDsaKeys.invalidate();
		} finally {
			lock.unlock();
		}
		eventBus.broadcast(new org.zerionproject.app.api.messaging.event
				.GroupTrLocalStateChangedEvent(groupId,
				org.zerionproject.app.api.messaging.event
						.GroupTrLocalStateChangedEvent.Kind.REMOVED));
	}

	private static List<String> groupNamespaces(byte[] groupId) {
		String hex = toHexString(groupId);
		return Arrays.asList(nsOf(groupId), SETTINGS_NS_LOCAL_PREFIX + hex,
				ALIAS_NAMESPACE_PREFIX + hex, SEEN_NAMESPACE_PREFIX + hex,
				GroupTrReceiveOrder.namespace(groupId),
				GroupTrKeys.keysNamespace(groupId),
				GroupTrKeys.bindingsNamespace(groupId));
	}

	private void clearInvitePendingFor(byte[] groupId) throws DbException {
		String hex = toHexString(groupId);
		Settings sent = settingsManager.getSettings(SETTINGS_NS_INVITES_SENT);
		List<String> sentKeys = new ArrayList<>();
		for (String key : sent.keySet()) {
			if (key.startsWith(hex + ":") || key.equals(hex)) {
				sentKeys.add(key);
			}
		}
		settingsManager.deleteSettings(SETTINGS_NS_INVITES_SENT, sentKeys);
		Settings offers = settingsManager.getSettings(
				SETTINGS_NS_OFFERS_PENDING);
		if (offers.get(hex) != null) {
			settingsManager.deleteSettings(SETTINGS_NS_OFFERS_PENDING,
					Collections.singletonList(hex));
		}
	}

	private byte[] deriveGroupId(String creatorName, byte[] creatorPubKey,
			String name, byte[] salt) throws FormatException {
		BdfList authorList = BdfList.of(FORMAT_VERSION, creatorName,
				creatorPubKey);
		BdfList descriptorList = BdfList.of(authorList, name, salt);
		byte[] descriptor = clientHelper.toByteArray(descriptorList);
		byte[] formatVersionBytes = new byte[]{(byte) FORMAT_VERSION};
		byte[] clientIdBytes = CLIENT_ID.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		byte[] majorVersionBytes = new byte[4];
		ByteUtils.writeUint32(MAJOR_VERSION, majorVersionBytes, 0);
		return crypto.hash(GROUP_ID_LABEL, formatVersionBytes,
				clientIdBytes, majorVersionBytes, descriptor);
	}

	byte[] deriveKeyedGroupId(String creatorName, byte[] creatorPubKey,
			byte[] creatorMlDsa, String name, byte[] salt)
			throws FormatException {
		BdfList authorList = BdfList.of(KEYED_FORMAT_VERSION, creatorName,
				creatorPubKey, keys.mlDsaHash(creatorMlDsa));
		BdfList descriptorList = BdfList.of(authorList, name, salt);
		byte[] descriptor = clientHelper.toByteArray(descriptorList);
		byte[] formatVersionBytes = new byte[]{(byte) KEYED_FORMAT_VERSION};
		byte[] clientIdBytes = CLIENT_ID.getBytes(
				java.nio.charset.StandardCharsets.UTF_8);
		byte[] majorVersionBytes = new byte[4];
		ByteUtils.writeUint32(MAJOR_VERSION, majorVersionBytes, 0);
		return crypto.hash(GROUP_ID_LABEL, formatVersionBytes,
				clientIdBytes, majorVersionBytes, descriptor);
	}

	private static String nsOf(byte[] groupId) {
		return SETTINGS_NS_PREFIX + toHexString(groupId);
	}

	@Override
	public int sendGroupPost(byte[] groupId, byte[] body,
			long autoDeleteTimerMs) throws DbException {
		return sendGroupPostReporting(groupId, body, autoDeleteTimerMs)
				.getSkipped();
	}

	@Override
	public org.zerionproject.app.api.grouptr.GroupTrSendResult
			sendGroupPostReporting(byte[] groupId, byte[] body,
			long autoDeleteTimerMs) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = getGroup(groupId);
			if (s == null) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.GROUP_NOT_FOUND);
			}
			if (s.isDissolved()) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.GROUP_DISSOLVED);
			}
			if (body.length > MAX_POST_BODY_LENGTH) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.POST_TOO_LARGE);
			}
			long effectiveTtl = effectiveTtl(autoDeleteTimerMs,
					s.getDefaultAutoDeleteTimerMs());
			LocalAuthor la = localAuthor();
			byte[] localPub = localKeyIn(s);
			boolean isMember = false;
			for (GroupTrMember m : s.getMembers()) {
				if (Arrays.equals(m.getPubKey(), localPub)) {
					isMember = true;
					break;
				}
			}
			if (!isMember || memberInvites.isWaiting(s, localPub)) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.NOT_A_MEMBER);
			}
			long timestamp = clock.currentTimeMillis();
			int epoch = (int) s.getEpoch();
			String senderName = postingName(groupId, la);
			byte[] bodyHash = bodyHash(body);
			byte[] signed = buildGroupPostSignedInput(groupId, epoch,
					localPub, senderName, bodyHash, timestamp, effectiveTtl);
			byte[] sig = signIn(s, "org.zerionproject/GROUP_POST", signed);
			final String finalSenderName = senderName;
			boolean large = body.length
					> MessagingManager.LEGACY_MAX_GROUP_POST_BODY_LENGTH;
			List<Contact> recipients = new ArrayList<>();
			java.util.Map<ContactId, byte[]> recipientKeys = new HashMap<>();
			int skipped = db.transactionWithResult(true, txn -> {
				int passedOver = 0;
				Reach reach = reach(txn, s);
				for (GroupTrMember m : s.getMembers()) {
					if (Arrays.equals(m.getPubKey(), localPub)) continue;
					Contact c = reach.contact(m.getPubKey());
					if (c == null) continue;
					recipientKeys.put(c.getId(), m.getPubKey());
					if (large && messagingManager.getContactClientMinorVersion(
							txn, c.getId())
							< MessagingManager.GROUP_PROTOCOL_V2_MIN_VERSION) {
						passedOver++;
						continue;
					}
					recipients.add(c);
				}
				return passedOver;
			});
			BdfList msgBody = effectiveTtl > 0
					? BdfList.of(32L, groupId, (long) epoch, localPub,
							finalSenderName, body, sig, effectiveTtl)
					: BdfList.of(32L, groupId, (long) epoch, localPub,
							finalSenderName, body, sig);
			if (!fitsOneRecordWithRelay(msgBody)) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.POST_TOO_LARGE);
			}
			int failed = 0;
			byte[] postId = postIdentity(signed);
			int others = 0;
			for (GroupTrMember m : s.getMembers()) {
				if (!Arrays.equals(m.getPubKey(), localPub)) others++;
			}
			if (others == 0) {
				BdfDictionary keptMeta = ownPostMetadata(groupId, epoch,
						localPub, finalSenderName, body, bodyHash, timestamp,
						effectiveTtl, sig);
				keptMeta.put(GroupTrConstants.MSG_KEY_GROUP_NEVER_SENT, true);
				db.transaction(false, txn -> {
					MessageId kept = keepUnshared(txn, timestamp, msgBody,
							keptMeta);
					if (effectiveTtl > 0) {
						db.setCleanupTimerDuration(txn, kept, effectiveTtl);
						db.startCleanupTimer(txn, kept);
					}
				});
			}
			for (Contact c : recipients) {
				BdfDictionary selfMeta = ownPostMetadata(groupId, epoch,
						localPub, finalSenderName, body, bodyHash, timestamp,
						effectiveTtl, sig);
				MessageId[] noted = new MessageId[1];
				try {
					db.transaction(false, txn -> {
						MessageId stored = dispatchToContact(txn, c,
								timestamp, msgBody, selfMeta, true);
						if (effectiveTtl > 0) {
							db.setCleanupTimerDuration(txn, stored,
									effectiveTtl);
						}
						noted[0] = stored;
						noteOwnCopy(groupId, postId, c,
								recipientKeys.get(c.getId()), stored,
								floodedOverMesh(selfMeta));
					});
				} catch (DbException | RuntimeException ex) {
					if (noted[0] != null) ownCopies.drop(noted[0]);
					failed++;
				}
			}
			if (!recipients.isEmpty() && failed == recipients.size()) {
				throw new DbException();
			}
			if (!recipients.isEmpty()) {
				try {
					db.transaction(false, txn -> relayThroughCreator(txn, s,
							localPub, msgBody, timestamp));
				} catch (DbException | RuntimeException ex) {
				}
			}
			if (others > 0 && recipients.isEmpty()) {
				return new org.zerionproject.app.api.grouptr.GroupTrSendResult(
						postId, others, 0, 0, skipped);
			}
			try {
				cacheLocalPost(groupId, localPub, finalSenderName, body,
						timestamp, epoch, effectiveTtl, postId);
			} catch (RuntimeException ex) {
			}
			try {
				eventBus.broadcast(new org.zerionproject.app.api.messaging
						.event.GroupTrPostAcceptedEvent(groupId, true));
			} catch (RuntimeException ex) {
			}
			if (Arrays.equals(localPub, s.getCreatorPubKey())) {
				try {
					memberInvites.refreshPermissions(s);
				} catch (DbException | RuntimeException ex) {
				}
			}
			return new org.zerionproject.app.api.grouptr.GroupTrSendResult(
					postId, others, recipients.size(), failed, skipped);
		} finally {
			lock.unlock();
		}
	}

	@Override
	public int sendGroupReply(byte[] groupId, byte[] targetPostId,
			String text, long autoDeleteTimerMs) throws DbException {
		return sendGroupReplyReporting(groupId, targetPostId, text,
				autoDeleteTimerMs).getSkipped();
	}

	@Override
	public org.zerionproject.app.api.grouptr.GroupTrSendResult
			sendGroupReplyReporting(byte[] groupId, byte[] targetPostId,
			String text, long autoDeleteTimerMs) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = getGroup(groupId);
			if (s == null) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.GROUP_NOT_FOUND);
			}
			byte[] body = db.transactionWithResult(true, txn -> {
				Reach reach = reach(txn, s);
				return replies.body(txn, s, localKeyIn(txn, s), targetPostId,
						text, (t, pub) -> reach.contact(pub));
			});
			return sendGroupPostReporting(groupId, body, autoDeleteTimerMs);
		} finally {
			lock.unlock();
		}
	}

	@Override
	public int countMembersWithPostActions(byte[] groupId)
			throws DbException {
		return removals.countMembers(groupId, true);
	}

	@Override
	public int countMembersWithoutPostActions(byte[] groupId)
			throws DbException {
		return removals.countMembers(groupId, false);
	}

	@Override
	public int deletePostsForEveryone(byte[] groupId,
			Collection<byte[]> postIds) throws DbException {
		return removals.deleteForEveryone(groupId, postIds);
	}

	@Override
	public void deletePostsForMe(byte[] groupId, Collection<byte[]> postIds)
			throws DbException {
		removals.deleteForMe(groupId, postIds);
	}

	private final class RemovalHost implements GroupTrPostRemovals.Host {

		@Override
		public java.util.concurrent.locks.ReentrantLock lockFor(
				byte[] groupId) {
			return GroupTrManagerImpl.this.lockFor(groupId);
		}

		@Override
		@Nullable
		public GroupTrState group(byte[] groupId) throws DbException {
			return getGroup(groupId);
		}

		@Override
		@Nullable
		public byte[] contactPubKey(GroupTrState s, ContactId c) {
			return contactKeyIn(s, c);
		}

		@Override
		public boolean signerKnown(GroupTrState s, byte[] pubKey)
				throws DbException {
			return mlDsaIn(s, pubKey) != null;
		}

		@Override
		public boolean verify(GroupTrState s, byte[] sig, String label,
				byte[] signed, byte[] pubKey) {
			return verifyIn(s, sig, label, signed, pubKey);
		}

		@Override
		public GroupTrPostRemovals.Signer signer(GroupTrState s)
				throws DbException {
			return signerFor(s);
		}

		@Override
		public byte[] localKey(GroupTrState s) throws DbException {
			return localKeyIn(s);
		}

		@Override
		public byte[] localKey(Transaction txn, byte[] groupId)
				throws DbException {
			return localKeyIn(txn, groupId);
		}

		@Override
		@Nullable
		public GroupTrPostRemovals.Copy describe(byte[] groupId,
				BdfDictionary meta, byte[] localPub) {
			try {
				StoredRecord r = parseStoredPost(groupId, meta, localPub);
				if (r == null) return null;
				boolean accepted = r.state == null || r.state
						== MessagingManager.GROUP_POST_STATE_ACCEPTED;
				long counted = r.post.getTimerStart();
				Long acceptedAt = meta.getOptionalLong(
						GroupTrConstants.MSG_KEY_GROUP_ACCEPTED_AT);
				if (acceptedAt != null && acceptedAt > counted) {
					counted = acceptedAt;
				}
				return new GroupTrPostRemovals.Copy(
						postIdentity(storedPostSignedInput(r)),
						r.post.getSenderPubKey(), r.post.isLocal(), accepted,
						counted);
			} catch (FormatException ex) {
				return null;
			}
		}

		@Override
		@Nullable
		public Contact contactByPubKey(Transaction txn, GroupTrState s,
				byte[] pubKey) throws DbException {
			return reach(txn, s).contact(pubKey);
		}

		@Override
		public void dispatchRecord(Transaction txn, Contact c,
				long timestamp, BdfList body, BdfDictionary meta,
				boolean userAction) throws DbException {
			MessageId id = dispatchToContact(txn, c, timestamp, body, meta,
					userAction);
			db.setCleanupTimerDuration(txn, id, RECORD_KEPT_AFTER_ACK_MS);
		}

		@Override
		public void relayThroughCreator(Transaction txn, GroupTrState s,
				byte[] localPub, BdfList record, long timestamp)
				throws DbException {
			GroupTrManagerImpl.this.relayThroughCreator(txn, s, localPub,
					record, timestamp);
		}

		@Override
		public Collection<MessageId> keptUnshared(Transaction txn,
				BdfDictionary query) throws DbException {
			return GroupTrManagerImpl.this.keptUnshared(txn, query);
		}

		@Override
		public void keptCopiesRemoved(Transaction txn) throws DbException {
			dropKeptStoreIfEmpty(txn);
		}

		@Override
		public void lowerUnread(byte[] groupId, int by) {
			GroupTrManagerImpl.this.lowerUnread(groupId, by);
		}

		@Override
		public void postsRemoved(byte[] groupId, List<byte[]> removed) {
			unpinRemovedPost(groupId, removed);
		}
	}

	@Override
	public void setMeshSink(GroupTrMeshSink sink) {
		this.meshSink = sink;
	}

	static boolean mayPin(@Nullable GroupTrState s, @Nullable byte[] localPub) {
		return s != null && !s.isDissolved() && localPub != null
				&& Arrays.equals(localPub, s.getCreatorPubKey());
	}

	@Override
	public boolean canPin(byte[] groupId) throws DbException {
		GroupTrState s = getGroup(groupId);
		return s != null && mayPin(s, localKeyIn(s));
	}

	@Override
	@Nullable
	public byte[] getPinnedPostId(byte[] groupId) throws DbException {
		String hex = settingsManager.getSettings(nsOf(groupId))
				.get(S_PINNED_POST_ID);
		if (hex == null || hex.isEmpty()) return null;
		try {
			byte[] id = fromHexString(hex);
			return id.length == 32 ? id : null;
		} catch (FormatException | IllegalArgumentException ex) {
			return null;
		}
	}

	@Override
	public int pinPost(byte[] groupId, byte[] postId) throws DbException {
		if (postId.length != 32) throw new IllegalArgumentException();
		return setPin(groupId, postId);
	}

	@Override
	public int unpinPost(byte[] groupId) throws DbException {
		return setPin(groupId, null);
	}

	private int setPin(byte[] groupId, @Nullable byte[] postId)
			throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = requireWritable(groupId);
			requireLocalIsCreator(s);
			Settings current = settingsManager.getSettings(nsOf(groupId));
			long now = clock.currentTimeMillis();
			long last = current.getLong(S_PINNED_TIMESTAMP, 0L);
			long ts = Math.max(now, last + 1);
			BdfList record = pinRecord(s, postId, ts);
			byte[] localPub = localKeyIn(s);
			List<byte[]> to = new ArrayList<>();
			for (GroupTrMember m : s.getMembers()) {
				if (!Arrays.equals(m.getPubKey(), localPub)) {
					to.add(m.getPubKey());
				}
			}
			Settings out = pinSettings(postId, ts);
			int skipped = db.transactionWithResult(false, txn -> {
				int n = sendPin(txn, s, to, record, now, true);
				settingsManager.mergeSettings(txn, out, nsOf(groupId));
				return n;
			});
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(groupId,
					org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent.Kind.UPDATED));
			return skipped;
		} finally {
			lock.unlock();
		}
	}

	private static Settings pinSettings(@Nullable byte[] postId,
			long timestamp) {
		Settings out = new Settings();
		out.put(S_PINNED_POST_ID, postId == null ? "" : toHexString(postId));
		out.putLong(S_PINNED_TIMESTAMP, timestamp);
		return out;
	}

	private void persistPin(byte[] groupId, @Nullable byte[] postId,
			long timestamp) throws DbException {
		settingsManager.mergeSettings(pinSettings(postId, timestamp),
				nsOf(groupId));
	}

	private void unpinRemovedPost(byte[] groupId, List<byte[]> removed) {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			byte[] pinned = getPinnedPostId(groupId);
			if (pinned == null) return;
			boolean gone = false;
			for (byte[] id : removed) {
				if (Arrays.equals(id, pinned)) gone = true;
			}
			if (!gone) return;
			Settings out = new Settings();
			out.put(S_PINNED_POST_ID, "");
			GroupTrState s = getGroup(groupId);
			if (s != null && mayPin(s, localKeyIn(s))) {
				long last = settingsManager.getSettings(nsOf(groupId))
						.getLong(S_PINNED_TIMESTAMP, 0L);
				out.putLong(S_PINNED_TIMESTAMP,
						Math.max(clock.currentTimeMillis(), last + 1));
			}
			settingsManager.mergeSettings(out, nsOf(groupId));
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(groupId,
					org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent.Kind.UPDATED));
		} catch (DbException ex) {
		} finally {
			lock.unlock();
		}
	}

	static byte[] groupPinSignedInput(byte[] groupId, @Nullable byte[] postId,
			long timestamp) {
		byte[] out = new byte[32 + 1 + 32 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		out[32] = (byte) (postId == null ? 0 : 1);
		if (postId != null) System.arraycopy(postId, 0, out, 33, 32);
		for (int i = 0; i < 8; i++) {
			out[65 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[73] = (byte) 0x0C;
		return out;
	}

	private BdfList pinRecord(GroupTrState s) throws DbException {
		Settings current = settingsManager.getSettings(nsOf(s.getGroupId()));
		long ts = current.getLong(S_PINNED_TIMESTAMP, 0L);
		return pinRecord(s, getPinnedPostId(s.getGroupId()), ts);
	}

	private BdfList pinRecord(GroupTrState s, @Nullable byte[] postId,
			long ts) throws DbException {
		byte[] sig = signIn(s, SIGNING_LABEL_GROUP_PIN,
				groupPinSignedInput(s.getGroupId(), postId, ts));
		BdfList record = new BdfList();
		record.add((long) MessageTypes.GROUP_PIN);
		record.add(s.getGroupId());
		record.add(postId);
		record.add(ts);
		record.add(sig);
		return record;
	}

	private int sendPin(Transaction txn, GroupTrState s,
			Collection<byte[]> to, BdfList record, long timestamp,
			boolean userAction) throws DbException {
		int skipped = 0;
		Reach reach = reach(txn, s);
		for (byte[] pub : to) {
			Contact c = reach.contact(pub);
			if (c == null) continue;
			if (messagingManager.getContactClientMinorVersion(txn, c.getId())
					< MessagingManager.PIN_MIN_VERSION) {
				skipped++;
				continue;
			}
			dispatchToContact(txn, c, timestamp, record, userAction);
		}
		return skipped;
	}

	private void handleGroupPin(org.zerionproject.app.api.messaging.event
			.GroupPinReceivedEvent e) {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(e.getGroupId());
		lock.lock();
		try {
			GroupTrState s = getGroup(e.getGroupId());
			if (s == null || s.isDissolved()) return;
			byte[] senderPubKey = contactKeyIn(s, e.getContactId());
			if (senderPubKey == null
					|| !Arrays.equals(senderPubKey, s.getCreatorPubKey())) {
				return;
			}
			byte[] target = e.getTargetPostId();
			if (target != null && target.length != 32) return;
			Settings current = settingsManager.getSettings(
					nsOf(s.getGroupId()));
			if (e.getTimestamp()
					<= current.getLong(S_PINNED_TIMESTAMP, Long.MIN_VALUE)) {
				return;
			}
			byte[] signed = groupPinSignedInput(s.getGroupId(), target,
					e.getTimestamp());
			if (!verifyIn(s, e.getRecordSig(), SIGNING_LABEL_GROUP_PIN,
					signed, s.getCreatorPubKey())) {
				return;
			}
			persistPin(s.getGroupId(), target, e.getTimestamp());
			eventBus.broadcast(new org.zerionproject.app.api.messaging.event
					.GroupTrLocalStateChangedEvent(s.getGroupId(),
					org.zerionproject.app.api.messaging.event
							.GroupTrLocalStateChangedEvent.Kind.UPDATED));
		} catch (DbException ex) {
		} finally {
			lock.unlock();
		}
	}

	@Override
	public void setGroupAutoDeleteTimer(byte[] groupId, long ms)
			throws DbException {
		setGroupAutoDeleteTimer(groupId, ms, true);
	}

	private void setGroupAutoDeleteTimer(byte[] groupId, long ms,
			boolean userAction) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = requireWritable(groupId);
			requireLocalIsCreator(s);
			if (!timerAllowed(ms)) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.INVALID_TIMER);
			}
			Settings current = settingsManager.getSettings(nsOf(groupId));
			long now = clock.currentTimeMillis();
			long last = current.getLong(S_SETTINGS_TIMESTAMP, 0L);
			long ts = Math.max(now, last + 1);
			s.setDefaultAutoDeleteTimerMs(ms);
			persistSettings(s, ts);
			BdfList record = settingsRecord(s);
			byte[] localPub = localKeyIn(s);
			List<byte[]> to = new ArrayList<>();
			for (GroupTrMember m : s.getMembers()) {
				if (!Arrays.equals(m.getPubKey(), localPub)) {
					to.add(m.getPubKey());
				}
			}
			db.transaction(false, txn -> {
				sendSettings(txn, s, to, record, now, userAction);
			});
		} catch (FormatException ex) {
			throw new DbException(ex);
		} finally {
			lock.unlock();
		}
	}

	static final String ALIAS_NAMESPACE_PREFIX = "grouptr.alias.";

	static final String S_INCOGNITO_NAME = "incognitoName";

	@Nullable
	@Override
	public String getStealthName(byte[] groupId) throws DbException {
		Settings s = settingsManager.getSettings(
				ALIAS_NAMESPACE_PREFIX + toHexString(groupId));
		String incognito = s.get(S_INCOGNITO_NAME);
		if (incognito != null && !incognito.isEmpty()) return incognito;
		String v = s.get(S_STEALTH_NAME);
		return v == null || v.isEmpty() ? null : v;
	}

	@Nullable
	@Override
	public String getIncognitoName(byte[] groupId) throws DbException {
		String v = settingsManager.getSettings(ALIAS_NAMESPACE_PREFIX
				+ toHexString(groupId)).get(S_INCOGNITO_NAME);
		return v == null || v.isEmpty() ? null : v;
	}

	private void storeIncognitoName(Transaction txn, byte[] groupId,
			String name) throws DbException {
		Settings out = new Settings();
		out.put(S_INCOGNITO_NAME, name);
		settingsManager.mergeSettings(txn, out,
				ALIAS_NAMESPACE_PREFIX + toHexString(groupId));
	}

	static void requireSendableName(GroupTrState s)
			throws GroupTrAuthException {
		if (!GroupTrLimits.groupNameFits(s.getName())) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.NAME_TOO_LONG);
		}
	}

	static boolean acceptableJoinerName(@Nullable String joinerName) {
		return joinerName == null
				|| GroupTrIncognitoNames.isIncognitoName(joinerName);
	}

	private String postingName(byte[] groupId, LocalAuthor la)
			throws DbException {
		String incognito = getIncognitoName(groupId);
		if (incognito != null) return incognito;
		String alias = getStealthName(groupId);
		return alias == null ? la.getName()
				: GroupTrLimits.fittedMemberName(alias);
	}

	@Override
	public void setStealthName(byte[] groupId, @Nullable String alias)
			throws DbException {
		String ns = ALIAS_NAMESPACE_PREFIX + toHexString(groupId);
		if (getIncognitoName(groupId) != null) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.INCOGNITO_NAME_FIXED);
		}
		if (alias != null && !alias.isEmpty()) {
			if (!GroupTrLimits.memberNameFits(alias)) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.NAME_TOO_LONG);
			}
			if (GroupTrIncognitoNames.isIncognitoName(alias.trim())) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.NAME_LOOKS_INCOGNITO);
			}
		}
		if (alias == null || alias.isEmpty()) {
			settingsManager.deleteSettings(ns,
					Collections.singletonList(S_STEALTH_NAME));
			return;
		}
		Settings out = new Settings();
		out.put(S_STEALTH_NAME, alias);
		settingsManager.mergeSettings(out, ns);
	}

	@Override
	public boolean isLocalScreenshotBlocked(byte[] groupId) throws DbException {
		Settings s = settingsManager.getSettings(
				SETTINGS_NS_LOCAL_PREFIX + toHexString(groupId));
		return s.getBoolean(S_SCREENSHOT_BLOCKED, false);
	}

	@Override
	public void setLocalScreenshotBlocked(byte[] groupId, boolean blocked)
			throws DbException {
		Settings out = new Settings();
		out.putBoolean(S_SCREENSHOT_BLOCKED, blocked);
		settingsManager.mergeSettings(out,
				SETTINGS_NS_LOCAL_PREFIX + toHexString(groupId));
	}

	@Override
	public void addMember(byte[] groupId, byte[] addedPubKey,
			String addedName) throws DbException {
		addMember(groupId, addedPubKey, addedName, null, false);
	}

	private void addMember(byte[] groupId, byte[] addedPubKey,
			String addedName, @Nullable byte[] addedMlDsaPubKey,
			boolean userAction) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = requireWritable(groupId);
			requireLocalIsCreator(s);
			if (s.getEpoch() >= Integer.MAX_VALUE - 1) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.EPOCH_OVERFLOW);
			}
			if (!isMemberOrCreator(s, addedPubKey) && s.getMembers().size()
					>= GroupTrConstants.MAX_GROUP_MEMBERS) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.GROUP_FULL);
			}
			long timestamp = clock.currentTimeMillis();
			int newEpoch = (int) s.getEpoch() + 1;
			byte[] signed = membershipSignedInput(groupId, addedPubKey,
					newEpoch, timestamp, (byte) 0x01);
			byte[] sig = signIn(s, SIGNING_LABEL_GROUP_MEMBERSHIP, signed);
			BdfList body = BdfList.of(33L, groupId, addedPubKey, addedName,
					(long) newEpoch, timestamp, sig);
			db.transaction(false, txn ->
					fanOutToAllPlusTarget(txn, s, body, timestamp, addedPubKey,
							userAction));
			applyLocalAdd(s, addedPubKey, addedName, timestamp, newEpoch,
					addedMlDsaPubKey);
			if (s.getDefaultAutoDeleteTimerMs() > 0
					|| settingsManager.getSettings(nsOf(groupId))
					.get(S_SETTINGS_TIMESTAMP) != null) {
				BdfList record = settingsRecord(s);
				db.transaction(false, txn -> {
					sendSettings(txn, s,
							Collections.singletonList(addedPubKey), record,
							timestamp, userAction);
				});
			}
			if (settingsManager.getSettings(nsOf(groupId))
					.get(S_PINNED_POST_ID) != null) {
				BdfList record = pinRecord(s);
				db.transaction(false, txn -> {
					sendPin(txn, s, Collections.singletonList(addedPubKey),
							record, timestamp, userAction);
				});
			}
			memberInvites.onMemberAdded(s, addedPubKey);
			keyExchange.membersChanged(groupId);
		} finally {
			lock.unlock();
		}
	}

	private void fanOutToAllPlusTarget(Transaction txn, GroupTrState s,
			BdfList body, long timestamp, byte[] targetPubKey,
			boolean userAction) throws DbException {
		byte[] localPub = localKeyIn(txn, s);
		Reach reach = reach(txn, s);
		Contact target = reach.contact(targetPubKey);
		if (target != null) {
			dispatchToContact(txn, target, timestamp, body, userAction);
		}
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), localPub)) continue;
			if (Arrays.equals(m.getPubKey(), targetPubKey)) continue;
			Contact c = reach.contact(m.getPubKey());
			if (c == null) continue;
			dispatchToContact(txn, c, timestamp, body, userAction);
		}
	}

	@Override
	public void removeMember(byte[] groupId, byte[] removedPubKey)
			throws DbException {
		removeMember(groupId, removedPubKey, true);
	}

	private void removeMember(byte[] groupId, byte[] removedPubKey,
			boolean userAction) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = requireWritable(groupId);
			requireLocalIsCreator(s);
			if (Arrays.equals(removedPubKey, s.getCreatorPubKey())) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.CANNOT_REMOVE_CREATOR);
			}
			long timestamp = clock.currentTimeMillis();
			int fromEpoch = (int) s.getEpoch();
			int toEpoch = fromEpoch + 1;
			byte[] signedRemoved = removedSignedInput(groupId, removedPubKey,
					fromEpoch, toEpoch, timestamp);
			byte[] sigRemoved = signIn(s, SIGNING_LABEL_GROUP_MEMBERSHIP,
					signedRemoved);
			BdfList removedBody = BdfList.of(34L, groupId, removedPubKey,
					(long) fromEpoch, (long) toEpoch, timestamp, sigRemoved);
			byte[] pqSeed = new byte[32];
			random.nextBytes(pqSeed);
			byte[] signedCommit = epochCommitSignedInput(groupId, fromEpoch,
					toEpoch, pqSeed, timestamp);
			byte[] sigCommit = signIn(s, SIGNING_LABEL_GROUP_EPOCH_COMMIT,
					signedCommit);
			BdfList commitBody = BdfList.of(37L, groupId, (long) fromEpoch,
					(long) toEpoch, pqSeed, sigCommit);
			db.transaction(false, txn -> {
				fanOut(txn, s, removedBody, timestamp, null, userAction);
				fanOut(txn, s, commitBody, timestamp, removedPubKey,
						userAction);
			});
			byte[] removedTag = null;
			if (s.usesGroupKeys()) {
				removedTag = memberInvites.memberTag(groupId, removedPubKey);
				byte[] identity = boundIdentity(s, removedPubKey);
				if (removedTag == null && identity != null) {
					removedTag = keys.removalTag(groupId, identity);
				}
			}
			applyLocalRemove(s, removedPubKey, toEpoch);
			if (s.usesGroupKeys()) {
				if (removedTag != null) {
					memberInvites.noteRemovedTag(groupId, removedTag);
				}
				memberInvites.dropMemberTag(groupId, removedPubKey);
				keyExchange.rotate(groupId, removedPubKey,
						GroupTrKeyExchange.DEPARTED_REMOVED);
				sendMemberListSnapshot(groupId);
			}
			memberInvites.onMemberRemoved(groupId, removedPubKey);
		} finally {
			lock.unlock();
		}
	}

	@Override
	public void leaveGroup(byte[] groupId) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = requireWritable(groupId);
			byte[] localPub = localKeyIn(s);
			if (Arrays.equals(localPub, s.getCreatorPubKey())) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.CANNOT_LEAVE_AS_CREATOR);
			}
			long timestamp = clock.currentTimeMillis();
			int newEpoch = (int) s.getEpoch() + 1;
			byte[] signed = membershipSignedInput(groupId, localPub, newEpoch,
					timestamp, (byte) 0x03);
			byte[] sig = signIn(s, SIGNING_LABEL_GROUP_MEMBERSHIP, signed);
			BdfList body = BdfList.of(35L, groupId, localPub,
					(long) newEpoch, timestamp, sig);
			db.transaction(false, txn -> fanOut(txn, s, body, timestamp,
					localPub, true));
			applyLocalLeave(s, localPub, newEpoch);
			removeFromDevice(groupId);
		} finally {
			lock.unlock();
		}
	}

	@Override
	public void dissolveGroup(byte[] groupId) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = requireWritable(groupId);
			requireLocalIsCreator(s);
			long timestamp = clock.currentTimeMillis();
			int newEpoch = (int) s.getEpoch() + 1;
			byte[] signed = dissolveSignedInput(groupId, newEpoch, timestamp);
			byte[] sig = signIn(s, SIGNING_LABEL_GROUP_MEMBERSHIP, signed);
			BdfList body = BdfList.of(36L, groupId, (long) newEpoch,
					timestamp, sig);
			db.transaction(false, txn -> fanOut(txn, s, body, timestamp,
					null, true));
			s.setDissolved(true);
			s.setEpoch(newEpoch);
			try {
				persist(s);
			} catch (FormatException ex) {
				throw new DbException(ex);
			}
			removeFromDevice(groupId);
		} finally {
			lock.unlock();
		}
	}

	boolean invitationStillOpen(Transaction txn, int messageType,
			byte[] groupTrGroupId) throws DbException {
		boolean memberOffer =
				messageType == MessageTypes.GROUPTR_MEMBER_INVITE_OFFER
				|| messageType == MessageTypes.GROUPTR_GRANTED_INVITE_OFFER;
		String ns = memberOffer
				? GroupTrMemberInvites.SETTINGS_NS_MEMBER_OFFERS_PENDING
				: SETTINGS_NS_OFFERS_PENDING;
		String pending = settingsManager.getSettings(txn, ns)
				.get(toHexString(groupTrGroupId));
		if (pending == null || pending.isEmpty()) return false;
		try {
			BdfList offer = clientHelper.toList(fromHexString(pending));
			int timestampAt = memberOffer ? 7 : 5;
			if (offer.size() <= timestampAt) return false;
			return inviteOfferTimely(clock.currentTimeMillis(),
					offer.getLong(timestampAt));
		} catch (FormatException ex) {
			return false;
		}
	}

	private GroupTrState requireWritable(byte[] groupId) throws DbException {
		GroupTrState s = getGroup(groupId);
		if (s == null) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.GROUP_NOT_FOUND);
		}
		if (s.isDissolved()) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.GROUP_DISSOLVED);
		}
		return s;
	}

	private void requireLocalIsCreator(GroupTrState s) throws DbException {
		if (!Arrays.equals(localKeyIn(s), s.getCreatorPubKey())) {
			throw new GroupTrAuthException(
					GroupTrAuthException.Reason.NOT_CREATOR);
		}
	}

	private byte[] signOrThrow(String label, byte[] signed,
			PrivateKey key) throws DbException {
		byte[] mlDsaPriv = identityManager.getLocalMlDsaSigPrivateKey();
		if (mlDsaPriv == null) {
			throw new DbException(new GeneralSecurityException(
					"Local ML-DSA private key missing, "
							+ "refusing classical-only signature"));
		}
		org.zerionproject.core.api.crypto.HybridSignaturePrivateKey hybridKey;
		try {
			hybridKey = new org.zerionproject.core.api.crypto
					.HybridSignaturePrivateKey(key.getEncoded(), mlDsaPriv);
		} finally {
			Arrays.fill(mlDsaPriv, (byte) 0);
		}
		try {
			return crypto.hybridSign(label, signed, hybridKey);
		} catch (GeneralSecurityException ex) {
			throw new DbException(ex);
		} finally {
			hybridKey.clear();
		}
	}

	private void fanOut(Transaction txn, GroupTrState s, BdfList body,
			long timestamp, @Nullable byte[] skipPubKey, boolean userAction)
			throws DbException {
		byte[] localPub = localKeyIn(txn, s);
		Reach reach = reach(txn, s);
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), localPub)) continue;
			if (skipPubKey != null
					&& Arrays.equals(m.getPubKey(), skipPubKey)) continue;
			Contact c = reach.contact(m.getPubKey());
			if (c == null) continue;
			dispatchToContact(txn, c, timestamp, body, userAction);
		}
	}

	private void dispatchToContact(Transaction txn, Contact c,
			long timestamp, BdfList body, boolean userAction)
			throws DbException {
		MessageId id = dispatchToContact(txn, c, timestamp, body,
				dispatchedRecordMetadata(body), userAction);
		db.setCleanupTimerDuration(txn, id, RECORD_KEPT_AFTER_ACK_MS);
	}

	private static BdfDictionary dispatchedRecordMetadata(BdfList body) {
		BdfDictionary meta = new BdfDictionary();
		meta.put("local", true);
		try {
			Long type = body.getOptionalLong(0);
			if (type != null) meta.put("messageType", type);
		} catch (FormatException ex) {
		}
		return meta;
	}

	private static final long RECORD_KEPT_AFTER_ACK_MS = 5L * 60L * 1000L;

	private BdfDictionary ownPostMetadata(byte[] groupId, int epoch,
			byte[] localPub, String senderName, byte[] body, byte[] bodyHash,
			long timestamp, long effectiveTtl, byte[] sig) {
		BdfDictionary meta = new BdfDictionary();
		meta.put("messageType", 32L);
		meta.put("groupId", groupId);
		meta.put("groupEpoch", (long) epoch);
		meta.put("groupSenderPubKey", localPub);
		meta.put("groupSenderName", senderName);
		meta.put(MessagingManager.MSG_KEY_GROUP_BODY_HASH, bodyHash);
		meta.put(MessagingManager.MSG_KEY_GROUP_BODY_LENGTH,
				(long) body.length);
		meta.put(MessagingManager.MSG_KEY_GROUP_POST_STATE,
				(long) MessagingManager.GROUP_POST_STATE_ACCEPTED);
		meta.put(GroupTrConstants.MSG_KEY_GROUP_BODY_KIND, kindCode(body));
		meta.put("timestamp", timestamp);
		meta.put("autoDeleteTimer", effectiveTtl);
		meta.put("groupRecordSig", sig);
		return meta;
	}

	private MessageId keepUnshared(Transaction txn, long timestamp,
			BdfList body, BdfDictionary meta) throws DbException {
		try {
			return keepUnshared(txn, timestamp, clientHelper.toByteArray(body),
					meta);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	private MessageId keepUnshared(Transaction txn, long timestamp,
			byte[] body, BdfDictionary meta) throws DbException {
		if (!db.containsGroup(txn, ownStore.getId())) {
			db.addGroup(txn, ownStore);
		}
		Message m = clientHelper.createMessage(ownStore.getId(), timestamp,
				body);
		try {
			clientHelper.addLocalMessage(txn, m, meta, false, false);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
		return m.getId();
	}

	private Collection<MessageId> keptUnshared(Transaction txn,
			BdfDictionary query) throws DbException {
		if (!db.containsGroup(txn, ownStore.getId())) {
			return Collections.emptyList();
		}
		try {
			return clientHelper.getMessageIds(txn, ownStore.getId(), query);
		} catch (FormatException ex) {
			return Collections.emptyList();
		}
	}

	private boolean holdsGroup(Transaction txn, byte[] groupId)
			throws DbException {
		Settings s = settingsManager.getSettings(txn, nsOf(groupId));
		return !s.isEmpty() && !s.getBoolean(S_REMOVED, false);
	}

	void sweepUnsharedCopies() throws DbException {
		db.transaction(false, txn -> {
			if (!db.containsGroup(txn, ownStore.getId())) return;
			Map<MessageId, BdfDictionary> all;
			try {
				all = clientHelper.getMessageMetadataAsDictionary(txn,
						ownStore.getId());
			} catch (FormatException ex) {
				return;
			}
			Map<String, Boolean> held = new HashMap<>();
			for (Map.Entry<MessageId, BdfDictionary> e : all.entrySet()) {
				byte[] groupId;
				try {
					groupId = e.getValue().getOptionalRaw("groupId");
				} catch (FormatException ex) {
					groupId = null;
				}
				boolean keep = false;
				if (groupId != null) {
					String hex = toHexString(groupId);
					Boolean known = held.get(hex);
					if (known == null) {
						known = holdsGroup(txn, groupId);
						held.put(hex, known);
					}
					keep = known;
				}
				if (keep) continue;
				try {
					db.removeMessage(txn, e.getKey());
				} catch (org.zerionproject.core.api.db
						.NoSuchMessageException gone) {
				}
			}
			dropKeptStoreIfEmpty(txn);
		});
	}

	private void dropKeptStoreIfEmpty(Transaction txn) throws DbException {
		if (!db.containsGroup(txn, ownStore.getId())) return;
		if (!db.getMessageIds(txn, ownStore.getId()).isEmpty()) return;
		db.removeGroup(txn, ownStore);
	}

	void deleteKeptCopies(Transaction txn,
			org.zerionproject.core.api.sync.GroupId g,
			Collection<MessageId> ids) throws DbException {
		for (MessageId id : ids) {
			try {
				db.removeMessage(txn, id);
			} catch (org.zerionproject.core.api.db
					.NoSuchMessageException gone) {
			}
		}
		if (g.equals(ownStore.getId())) dropKeptStoreIfEmpty(txn);
	}

	private static final class KeptScope {

		private final byte[] localPub;
		private final List<org.zerionproject.core.api.sync.GroupId> holders;

		private KeptScope(byte[] localPub,
				List<org.zerionproject.core.api.sync.GroupId> holders) {
			this.localPub = localPub;
			this.holders = holders;
		}
	}

	void keepOwnPostsOf(Transaction txn, Contact c,
			org.zerionproject.core.api.sync.GroupId conversation)
			throws DbException {
		BdfDictionary query = new BdfDictionary();
		query.put("messageType", 32L);
		Collection<MessageId> ids;
		try {
			ids = clientHelper.getMessageIds(txn, conversation, query);
		} catch (FormatException ex) {
			return;
		}
		if (ids.isEmpty()) return;
		long now = clock.currentTimeMillis();
		Map<String, KeptScope> scopes = new HashMap<>();
		java.util.Set<String> keptNow = new java.util.HashSet<>();
		for (MessageId id : ids) {
			BdfDictionary meta = readStoredMetadata(txn, id);
			if (meta == null) continue;
			try {
				byte[] groupId = meta.getOptionalRaw("groupId");
				if (groupId == null) continue;
				String hex = toHexString(groupId);
				KeptScope scope;
				if (scopes.containsKey(hex)) {
					scope = scopes.get(hex);
				} else {
					scope = keptScope(txn, groupId, conversation);
					scopes.put(hex, scope);
				}
				if (scope == null) continue;
				StoredRecord r = parseStoredPost(groupId, meta, scope.localPub);
				if (r == null || !r.post.isLocal()) continue;
				if (now >= r.expiryTime()) continue;
				if (r.state != null && r.state
						!= MessagingManager.GROUP_POST_STATE_ACCEPTED) {
					continue;
				}
				byte[] identity = postIdentity(storedPostSignedInput(r));
				if (!keptNow.add(toHexString(identity))) continue;
				if (heldElsewhere(txn, groupId, scope, r.bodyHash, identity)) {
					continue;
				}
				Message m;
				try {
					m = clientHelper.getMessage(txn, id);
				} catch (org.zerionproject.core.api.db.NoSuchMessageException
						| org.zerionproject.core.api.db
						.MessageDeletedException ex) {
					continue;
				}
				BdfDictionary kept = new BdfDictionary(meta);
				kept.remove(MessagingManager.MSG_KEY_MESH_GROUP_PENDING);
				kept.remove(GroupTrConstants.MSG_KEY_GROUP_NEVER_SENT);
				MessageId keptId = keepUnshared(txn, m.getTimestamp(),
						m.getBody(), kept);
				long expiry = r.expiryTime();
				if (expiry != Long.MAX_VALUE) {
					db.setCleanupDeadline(txn, keptId, expiry);
				}
			} catch (FormatException | RuntimeException ex) {
			}
		}
	}

	@Nullable
	private KeptScope keptScope(Transaction txn, byte[] groupId,
			org.zerionproject.core.api.sync.GroupId conversation)
			throws DbException, FormatException {
		Settings stored = settingsManager.getSettings(txn, nsOf(groupId));
		if (stored.isEmpty() || stored.getBoolean(S_REMOVED, false)) {
			return null;
		}
		GroupTrState s = deserialize(groupId, stored);
		byte[] localPub = localKeyIn(txn, groupId);
		Reach reach = reach(txn, s);
		List<org.zerionproject.core.api.sync.GroupId> holders =
				new ArrayList<>();
		List<byte[]> keys = new ArrayList<>();
		keys.add(s.getCreatorPubKey());
		for (GroupTrMember m : s.getMembers()) keys.add(m.getPubKey());
		for (byte[] key : keys) {
			if (Arrays.equals(key, localPub)) continue;
			Contact holder = reach.contact(key);
			if (holder == null) continue;
			org.zerionproject.core.api.sync.GroupId cg =
					messagingManager.getContactGroup(holder).getId();
			if (cg.equals(conversation)) continue;
			if (!holders.contains(cg)) holders.add(cg);
		}
		return new KeptScope(localPub, holders);
	}

	private boolean heldElsewhere(Transaction txn, byte[] groupId,
			KeptScope scope, byte[] bodyHash, byte[] identity)
			throws DbException {
		BdfDictionary query = new BdfDictionary();
		query.put(MessagingManager.MSG_KEY_GROUP_BODY_HASH, bodyHash);
		if (holdsCopy(txn, keptUnshared(txn, query), groupId, scope.localPub,
				identity)) {
			return true;
		}
		for (org.zerionproject.core.api.sync.GroupId cg : scope.holders) {
			Collection<MessageId> ids;
			try {
				ids = clientHelper.getMessageIds(txn, cg, query);
			} catch (FormatException ex) {
				continue;
			}
			if (holdsCopy(txn, ids, groupId, scope.localPub, identity)) {
				return true;
			}
		}
		return false;
	}

	private boolean holdsCopy(Transaction txn, Collection<MessageId> ids,
			byte[] groupId, byte[] localPub, byte[] identity)
			throws DbException {
		for (MessageId id : ids) {
			BdfDictionary meta = readStoredMetadata(txn, id);
			if (meta == null) continue;
			try {
				StoredRecord r = parseStoredPost(groupId, meta, localPub);
				if (r != null && r.post.isLocal() && Arrays.equals(identity,
						postIdentity(storedPostSignedInput(r)))) {
					return true;
				}
			} catch (FormatException ex) {
			}
		}
		return false;
	}

	private MessageId dispatchToContact(Transaction txn, Contact c,
			long timestamp, BdfList body, BdfDictionary meta,
			boolean userAction) throws DbException {
		byte[] contactGroupId =
				messagingManager.getContactGroup(c).getId().getBytes();
		try {
			byte[] bodyBytes = clientHelper.toByteArray(body);
			Message m = clientHelper.createMessage(
					new org.zerionproject.core.api.sync.GroupId(
							contactGroupId),
					timestamp, bodyBytes);
			GroupTrMeshSink sink = meshSink;
			boolean offline = sink != null && sink.isOfflineMode();
			if (offline) {
				meta.put(org.zerionproject.app.api.messaging.MessagingManager
						.MSG_KEY_MESH_GROUP_PENDING, true);
			}
			clientHelper.addLocalMessage(txn, m, meta, !offline, false);
			if (userAction) userMessages.noteUserMessage(m.getId());
			if (offline) {
				sink.floodRecord(c.getId().getInt(), bodyBytes, timestamp);
			}
			return m.getId();
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	private void applyLocalAdd(GroupTrState s, byte[] pk, String name,
			long timestamp, int newEpoch, @Nullable byte[] mlDsaPubKey)
			throws DbException {
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), pk)) return;
		}
		List<GroupTrMember> next = new ArrayList<>(s.getMembers());
		next.add(new GroupTrMember(pk, name, timestamp, newEpoch,
				MemberRole.MEMBER, mlDsaPubKey));
		s.setMembers(next);
		s.setEpoch(newEpoch);
		try {
			persist(s);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
		eventBus.broadcast(new org.zerionproject.app.api.messaging.event
				.GroupTrLocalStateChangedEvent(s.getGroupId(),
				org.zerionproject.app.api.messaging.event
						.GroupTrLocalStateChangedEvent.Kind.MEMBER_ADDED));
	}

	private void applyLocalRemove(GroupTrState s, byte[] pk, int newEpoch)
			throws DbException {
		forgetRelayPairs(s.getGroupId(), pk);
		List<GroupTrMember> next = new ArrayList<>(s.getMembers().size());
		for (GroupTrMember m : s.getMembers()) {
			if (!Arrays.equals(m.getPubKey(), pk)) next.add(m);
		}
		s.setMembers(next);
		s.setEpoch(newEpoch);
		try {
			persist(s);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
		eventBus.broadcast(new org.zerionproject.app.api.messaging.event
				.GroupTrLocalStateChangedEvent(s.getGroupId(),
				org.zerionproject.app.api.messaging.event
						.GroupTrLocalStateChangedEvent.Kind.MEMBER_REMOVED));
	}

	private void applyRoleChanged(GroupTrState s,
			GroupMembershipChangedEvent e)
			throws DbException, FormatException {
		byte[] target = e.getTargetPubKey();
		if (target == null) return;
		if (e.getEpoch() <= s.getEpoch()) return;
		if (Arrays.equals(target, s.getCreatorPubKey())) return;
		MemberRole newRole = MemberRole.valueOf(e.getNewRole());
		if (newRole == MemberRole.CREATOR) return;
		List<GroupTrMember> next = new ArrayList<>(s.getMembers().size());
		boolean found = false;
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), target)) {
				next.add(m.withRole(newRole));
				found = true;
			} else {
				next.add(m);
			}
		}
		if (!found) return;
		s.setMembers(next);
		s.setEpoch(e.getEpoch());
		persist(s);
		drainFutureBuffer(s.getGroupId(), e.getEpoch());
	}

	@Override
	public void promoteToAdmin(byte[] groupId, byte[] targetPubKey)
			throws DbException {
		changeRole(groupId, targetPubKey, MemberRole.ADMIN);
	}

	@Override
	public void demoteToMember(byte[] groupId, byte[] targetPubKey)
			throws DbException {
		changeRole(groupId, targetPubKey, MemberRole.MEMBER);
	}

	@Override
	public void sendMemberListSnapshot(byte[] groupId) throws DbException {
		GroupTrState s = requireWritable(groupId);
		requireLocalIsCreator(s);
		long timestamp = clock.currentTimeMillis();
		int epoch = (int) s.getEpoch();
		List<GroupTrMember> members = s.getMembers();
		BdfList memberList = new BdfList();
		byte[] memberCanonical = new byte[members.size() * 37];
		int off = 0;
		for (GroupTrMember m : members) {
			BdfList ml = new BdfList();
			ml.add(m.getPubKey());
			ml.add("");
			ml.add(0L);
			ml.add(m.getJoinedAtEpoch());
			ml.add((long) m.getRole().getInt());
			memberList.add(ml);
			System.arraycopy(m.getPubKey(), 0, memberCanonical, off, 32);
			memberCanonical[off + 32] = (byte) m.getRole().getInt();
			int je = (int) m.getJoinedAtEpoch();
			for (int j = 0; j < 4; j++) {
				memberCanonical[off + 33 + j] =
						(byte) (je >>> ((3 - j) * 8));
			}
			off += 37;
		}
		byte[] signed = snapshotSignedInput(groupId, epoch, timestamp,
				memberCanonical);
		byte[] sig = signIn(s, "org.zerionproject/GROUP_MEMBER_LIST_SNAPSHOT",
				signed);
		BdfList body = BdfList.of(41L, groupId, (long) epoch, timestamp,
				memberList, sig);
		if (s.usesGroupKeys()) {
			BdfList blob = keyExchange.secretBlob(s, epoch);
			if (blob != null) body.add(blob);
		}
		db.transaction(false, txn -> fanOut(txn, s, body, timestamp, null,
				false));
	}

	private byte[] snapshotSignedInput(byte[] groupId, int epoch,
			long timestamp, byte[] memberCanonical) {
		byte[] mlHash = crypto.hash(
				"org.zerionproject/GROUP_MEMBER_LIST",
				memberCanonical);
		byte[] out = new byte[32 + 4 + 8 + mlHash.length + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 4; i++) {
			out[32 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[36 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		System.arraycopy(mlHash, 0, out, 44, mlHash.length);
		out[44 + mlHash.length] = (byte) 0x07;
		return out;
	}

	private void changeRole(byte[] groupId, byte[] targetPubKey,
			MemberRole newRole) throws DbException {
		java.util.concurrent.locks.ReentrantLock lock = lockFor(groupId);
		lock.lock();
		try {
			GroupTrState s = requireWritable(groupId);
			requireLocalIsCreator(s);
			if (Arrays.equals(targetPubKey, s.getCreatorPubKey())) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.NOT_CREATOR);
			}
			boolean isMember = false;
			for (GroupTrMember m : s.getMembers()) {
				if (Arrays.equals(m.getPubKey(), targetPubKey)) {
					isMember = true;
					break;
				}
			}
			if (!isMember) {
				throw new GroupTrAuthException(
						GroupTrAuthException.Reason.CONTACT_NOT_FOUND);
			}
			long timestamp = clock.currentTimeMillis();
			int newEpoch = (int) s.getEpoch() + 1;
			byte[] signed = roleChangedSignedInput(groupId, targetPubKey,
					newRole.getInt(), newEpoch, timestamp);
			byte[] sig = signIn(s, SIGNING_LABEL_GROUP_MEMBERSHIP, signed);
			BdfList body = BdfList.of(38L, groupId, targetPubKey,
					(long) newRole.getInt(), (long) newEpoch, timestamp, sig);
			db.transaction(false, txn -> fanOut(txn, s, body, timestamp,
					null, true));
			applyLocalRoleChange(s, targetPubKey, newRole, newEpoch);
		} finally {
			lock.unlock();
		}
	}

	private void applyLocalRoleChange(GroupTrState s, byte[] target,
			MemberRole newRole, int newEpoch) throws DbException {
		List<GroupTrMember> next = new ArrayList<>(s.getMembers().size());
		for (GroupTrMember m : s.getMembers()) {
			if (Arrays.equals(m.getPubKey(), target)) {
				next.add(m.withRole(newRole));
			} else {
				next.add(m);
			}
		}
		s.setMembers(next);
		s.setEpoch(newEpoch);
		try {
			persist(s);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	private byte[] roleChangedSignedInput(byte[] groupId,
			byte[] targetPubKey, int newRole, int epoch, long timestamp) {
		byte[] out = new byte[32 + 32 + 1 + 4 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		System.arraycopy(targetPubKey, 0, out, 32, 32);
		out[64] = (byte) newRole;
		for (int i = 0; i < 4; i++) {
			out[65 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[69 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[77] = (byte) 0x06;
		return out;
	}

	private void applyLocalLeave(GroupTrState s, byte[] pk, int newEpoch)
			throws DbException {
		s.setDissolved(true);
		s.setEpoch(newEpoch);
		List<GroupTrMember> next = new ArrayList<>(s.getMembers().size());
		for (GroupTrMember m : s.getMembers()) {
			if (!Arrays.equals(m.getPubKey(), pk)) next.add(m);
		}
		s.setMembers(next);
		try {
			persist(s);
		} catch (FormatException ex) {
			throw new DbException(ex);
		}
	}

	private byte[] membershipSignedInput(byte[] groupId,
			byte[] targetPubKey, int epoch, long timestamp, byte action) {
		byte[] out = new byte[32 + 32 + 4 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		System.arraycopy(targetPubKey, 0, out, 32, 32);
		for (int i = 0; i < 4; i++) {
			out[64 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[68 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[76] = action;
		return out;
	}

	private byte[] removedSignedInput(byte[] groupId, byte[] removedPubKey,
			int fromEpoch, int toEpoch, long timestamp) {
		byte[] out = new byte[32 + 32 + 4 + 4 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		System.arraycopy(removedPubKey, 0, out, 32, 32);
		for (int i = 0; i < 4; i++) {
			out[64 + i] = (byte) (fromEpoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 4; i++) {
			out[68 + i] = (byte) (toEpoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[72 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[80] = (byte) 0x02;
		return out;
	}

	private byte[] dissolveSignedInput(byte[] groupId, int epoch,
			long timestamp) {
		byte[] out = new byte[32 + 4 + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 4; i++) {
			out[32 + i] = (byte) (epoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 8; i++) {
			out[36 + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[44] = (byte) 0x04;
		return out;
	}

	private byte[] epochCommitSignedInput(byte[] groupId, int fromEpoch,
			int toEpoch, byte[] pqSeed, long timestamp) {
		byte[] seedHash = crypto.hash(
				"org.zerionproject/GROUP_EPOCH_SEED", pqSeed);
		byte[] out = new byte[32 + 4 + 4 + seedHash.length + 8 + 1];
		System.arraycopy(groupId, 0, out, 0, 32);
		for (int i = 0; i < 4; i++) {
			out[32 + i] = (byte) (fromEpoch >>> ((3 - i) * 8));
		}
		for (int i = 0; i < 4; i++) {
			out[36 + i] = (byte) (toEpoch >>> ((3 - i) * 8));
		}
		System.arraycopy(seedHash, 0, out, 40, seedHash.length);
		int off = 40 + seedHash.length;
		for (int i = 0; i < 8; i++) {
			out[off + i] = (byte) (timestamp >>> ((7 - i) * 8));
		}
		out[off + 8] = (byte) 0x05;
		return out;
	}
}
