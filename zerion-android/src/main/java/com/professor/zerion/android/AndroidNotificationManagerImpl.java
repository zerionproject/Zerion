package com.professor.zerion.android;

import android.annotation.TargetApi;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import org.zerionproject.core.api.Multiset;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.event.ContactAddedEvent;
import org.zerionproject.core.api.contact.event.ContactRemovedEvent;
import org.zerionproject.core.api.contact.request.event.ContactLinkFloodedEvent;
import org.zerionproject.core.api.contact.request.event.ContactRequestAddedEvent;
import org.zerionproject.core.api.contact.request.event.ContactRequestReceivedEvent;
import org.zerionproject.core.api.plugin.event.B4OwnRotationCompletedEvent;
import org.zerionproject.core.api.plugin.event.B4PeerOnionAnnouncedEvent;
import com.professor.zerion.android.conversation.voice.VoiceCallKeyHolder;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.lifecycle.Service;
import org.zerionproject.core.api.lifecycle.ServiceException;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.core.api.settings.event.SettingsUpdatedEvent;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.system.AndroidExecutor;
import org.zerionproject.core.api.system.Clock;
import org.zerionproject.core.util.StringUtils;
import com.professor.zerion.R;
import com.professor.zerion.android.conversation.ConversationActivity;
import com.professor.zerion.android.login.SignInReminderReceiver;
import com.professor.zerion.android.navdrawer.NavDrawerActivity;
import com.professor.zerion.android.util.ZerionNotificationBuilder;
import com.professor.zerion.android.api.AndroidNotificationManager;
import org.zerionproject.app.api.conversation.ConversationResponse;
import org.zerionproject.app.api.conversation.event.ConversationMessageReceivedEvent;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.VoiceSignal;
import org.zerionproject.app.api.messaging.VoiceSignalFactory;
import org.zerionproject.app.api.messaging.VoiceSignalHeader;
import org.zerionproject.app.api.messaging.VoiceSignalType;
import org.zerionproject.app.api.channel.event.ChannelCommentReceivedEvent;
import org.zerionproject.app.api.channel.event.ChannelPostReceivedEvent;
import org.zerionproject.app.api.messaging.event.GroupTrPostAcceptedEvent;
import org.zerionproject.app.api.messaging.event.PrivateMessageReceivedEvent;
import org.zerionproject.app.api.messaging.event.VoiceSignalReceivedEvent;
import com.professor.zerion.android.grouptr.GroupTrConversationActivity;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.contact.Contact;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.concurrent.ThreadSafe;
import javax.inject.Inject;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.UiThread;
import androidx.core.app.NotificationCompat;
import androidx.core.app.RemoteInput;
import androidx.core.app.TaskStackBuilder;

import static android.app.Notification.DEFAULT_LIGHTS;
import static android.app.Notification.DEFAULT_SOUND;
import static android.app.Notification.DEFAULT_VIBRATE;
import static android.app.NotificationManager.IMPORTANCE_DEFAULT;
import static android.app.NotificationManager.IMPORTANCE_LOW;
import static android.app.PendingIntent.getActivity;
import static android.app.PendingIntent.getBroadcast;
import static android.content.Context.NOTIFICATION_SERVICE;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.os.Build.VERSION.SDK_INT;
import static androidx.core.app.NotificationCompat.CATEGORY_MESSAGE;
import static androidx.core.app.NotificationCompat.CATEGORY_SERVICE;
import static androidx.core.app.NotificationCompat.CATEGORY_SOCIAL;
import static androidx.core.app.NotificationCompat.PRIORITY_DEFAULT;
import static androidx.core.app.NotificationCompat.PRIORITY_LOW;
import static androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE;
import static androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC;
import static androidx.core.app.NotificationCompat.VISIBILITY_SECRET;
import static androidx.core.content.ContextCompat.getColor;
import static org.zerionproject.core.util.AndroidUtils.getImmutableFlags;
import static com.professor.zerion.android.conversation.ConversationActivity.CONTACT_ID;
import static com.professor.zerion.android.navdrawer.NavDrawerActivity.CONTACT_ADDED_URI;
import static com.professor.zerion.android.navdrawer.NavDrawerActivity.CONTACT_URI;
import static com.professor.zerion.android.navdrawer.NavDrawerActivity.GROUP_URI;
import static com.professor.zerion.android.settings.SecurityFragment.PREF_EXIT_ON_LOCK_SCREEN;
import static com.professor.zerion.android.settings.SettingsFragment.SETTINGS_NAMESPACE;

@ThreadSafe
@MethodsNotNullByDefault
@ParametersNotNullByDefault
class AndroidNotificationManagerImpl implements AndroidNotificationManager,
		Service, EventListener {

	private static final long SOUND_DELAY = TimeUnit.SECONDS.toMillis(2);

	static final int PRIVATE_MESSAGE_NOTIFICATION_ID = 2;
	private static final int GROUP_MESSAGE_NOTIFICATION_ID = 3;

	static final String SESSION_GROUP = "zerion.session";
	private static final int CONTACT_ADDED_NOTIFICATION_ID = 4;
	private static final int REMINDER_NOTIFICATION_ID = 6;
	static final int CONTACT_REQUEST_NOTIFICATION_ID = 7;
	static final int LINK_FLOODED_NOTIFICATION_ID = 8;
	static final int REQUEST_ACCEPTED_NOTIFICATION_ID = 9;
	static final int CONTACT_NOTIFICATION_ID_BASE = 1000;
	static final int GROUP_TR_NOTIFICATION_ID_BASE = 0x10000;
	static final int CHANNEL_NOTIFICATION_ID_BASE = 0x20000;
	static final int CHANNEL_COMMENT_NOTIFICATION_ID_BASE = 0x30000;
	private static final int NOTIFICATION_ID_HASH_MASK = 0xFFFF;

	private final SettingsManager settingsManager;
	private final AndroidExecutor androidExecutor;
	private final Clock clock;
	private final Context appContext;
	private final NotificationManager notificationManager;
	private final MessagingManager messagingManager;
	private final ContactManager contactManager;
	private final org.zerionproject.app.api.conversation.ConversationManager conversationManager;
	private final SharedPreferences uiPrefs;
	private final SharedPreferences profilePrefs;

	private final com.professor.zerion.android.conversation.voice
			.CallSignalGate callSignalGate;
	private final VoiceSignalFactory voiceSignalFactory;
	private final com.professor.zerion.android.conversation.voice
			.IncomingCallRinger ringer;
	private final AtomicBoolean used = new AtomicBoolean(false);

	private final Multiset<ContactId> contactCounts = new Multiset<>();
	private final Map<org.zerionproject.core.api.sync.MessageId, ContactId>
			notifiedMessages = new HashMap<>();
	private final Set<org.zerionproject.core.api.sync.MessageId>
			withdrawnMessages = new HashSet<>();
	private final Set<Integer> activeContactNotificationIds =
			new HashSet<>();
	private final Multiset<GroupId> groupCounts = new Multiset<>();
	private final Multiset<String> groupTrCounts = new Multiset<>();
	private final Set<Integer> activeGroupTrNotificationIds = new HashSet<>();
	private final Multiset<String> channelCounts = new Multiset<>();
	private final Set<Integer> activeChannelNotificationIds = new HashSet<>();
	private final Multiset<String> channelCommentCounts = new Multiset<>();
	private final Set<Integer> activeChannelCommentNotificationIds =
			new HashSet<>();
	private int contactAddedTotal = 0;
	private int contactRequestTotal = 0;
	private boolean blockContactRequests = false;
	@Nullable
	private ContactId acceptedContact = null;
	private int nextRequestId = 0;
	@Nullable
	private ContactId blockedContact = null;
	@Nullable
	private GroupId blockedGroup = null;
	@Nullable
	private String blockedGroupTr = null;
	@Nullable
	private String blockedChannel = null;
	private boolean blockSignInReminder = false;
	private boolean blockGroups = false;
	private long lastSound = 0;

	private volatile Settings settings = new Settings();

	@Inject
	AndroidNotificationManagerImpl(SettingsManager settingsManager,
			AndroidExecutor androidExecutor, Application app, Clock clock,
			MessagingManager messagingManager, ContactManager contactManager,
			org.zerionproject.app.api.conversation.ConversationManager conversationManager,
			VoiceSignalFactory voiceSignalFactory,
			@AppModule.UiPrefs SharedPreferences uiPrefs,
			@AppModule.ProfilePrefs SharedPreferences profilePrefs) {
		this.settingsManager = settingsManager;
		this.androidExecutor = androidExecutor;
		this.clock = clock;
		this.messagingManager = messagingManager;
		this.contactManager = contactManager;
		this.conversationManager = conversationManager;
		this.voiceSignalFactory = voiceSignalFactory;
		this.uiPrefs = uiPrefs;
		this.profilePrefs = profilePrefs;
		this.callSignalGate = new com.professor.zerion.android.conversation
				.voice.CallSignalGate(clock::currentTimeMillis);
		appContext = app.getApplicationContext();
		notificationManager = (NotificationManager)
				appContext.getSystemService(NOTIFICATION_SERVICE);
		ringer = new com.professor.zerion.android.conversation.voice
				.IncomingCallRinger(appContext, notificationManager, uiPrefs,
				new com.professor.zerion.android.conversation.voice
						.IncomingCallRinger.Rejecter() {
					@Override
					public void reject(int contactId, String callId) {
						answerRingingCall(contactId, callId, false);
					}

					@Override
					public void busy(int contactId, String callId) {
						answerRingingCall(contactId, callId, true);
					}
				});
		app.registerActivityLifecycleCallbacks(ringer);
	}

	@Override
	public void startService() throws ServiceException {
		if (used.getAndSet(true)) throw new IllegalStateException();
		try {
			settings = settingsManager.getSettings(SETTINGS_NAMESPACE);
		} catch (DbException e) {
			throw new ServiceException(e);
		}
		if (exitOnLockScreen()) refreshOngoingVisibility();
		else removeLockScreenChannel();
		if (SDK_INT >= 26) {
			Callable<Void> task = () -> {
				cancelLeftoverRings();
				ringer.createChannels();
				createNotificationChannel(CONTACT_CHANNEL_ID,
						R.string.contact_list_button);
				createNotificationChannel(GROUP_CHANNEL_ID,
						R.string.groups_button);
				createNotificationChannel(CHANNEL_CHANNEL_ID,
						R.string.notify_channel_posts_setting_title);
				createRotationNotificationChannel();
				createNotificationChannel(CONTACT_REQUEST_CHANNEL_ID,
						R.string.requests_title);
				return null;
			};
			try {
				androidExecutor.runOnUiThread(task).get();
			} catch (InterruptedException | ExecutionException e) {
				throw new ServiceException(e);
			}
		}
	}

	@UiThread
	private void cancelLeftoverRings() {
		try {
			for (android.service.notification.StatusBarNotification n :
					notificationManager.getActiveNotifications()) {
				if (com.professor.zerion.android.conversation.voice
						.IncomingCallRinger.RING_TAG.equals(n.getTag())) {
					notificationManager.cancel(n.getTag(), n.getId());
				}
			}
		} catch (RuntimeException e) {
		}
	}

	@TargetApi(26)
	private void createNotificationChannel(String channelId,
			@StringRes int name) {
		NotificationChannel nc =
				new NotificationChannel(channelId, appContext.getString(name),
						IMPORTANCE_DEFAULT);
		nc.setLockscreenVisibility(VISIBILITY_PRIVATE);
		nc.enableVibration(true);
		nc.enableLights(true);
		nc.setLightColor(getColor(appContext, R.color.zerion_success));
		notificationManager.createNotificationChannel(nc);
	}

	@TargetApi(26)
	private void createRotationNotificationChannel() {
		NotificationChannel nc = new NotificationChannel(ROTATION_CHANNEL_ID,
				appContext.getString(
						R.string.rotation_notification_channel_title),
				IMPORTANCE_DEFAULT);
		nc.setShowBadge(false);
		nc.enableVibration(true);
		nc.setLockscreenVisibility(
				android.app.Notification.VISIBILITY_SECRET);
		notificationManager.createNotificationChannel(nc);
	}

	private void showRotationNotification(@StringRes int bodyResId,
			String idPrefix) {
		NotificationCompat.Builder b =
				new NotificationCompat.Builder(appContext, ROTATION_CHANNEL_ID)
						.setSmallIcon(R.drawable.ic_notifications)
						.setContentTitle(com.professor.zerion.android.settings
								.NotificationDisguise.title(appContext))
						.setContentText(appContext.getString(bodyResId))
						.setGroup("rotation")
						.setCategory(NotificationCompat.CATEGORY_STATUS)
						.setVisibility(NotificationCompat.VISIBILITY_SECRET)
						.setAutoCancel(true);
		int id = (int) (java.util.UUID.randomUUID().getMostSignificantBits()
				& 0x7fffffff);
		notificationManager.notify(idPrefix + id, 0, b.build());
	}

	@Override
	public void stopService() throws ServiceException {
		Future<Void> f = androidExecutor.runOnUiThread(() -> {
			ringer.clear();
			clearContactNotification();
			clearGroupMessageNotification();
			clearAllGroupTrNotifications();
			clearContactAddedNotification();
			clearContactRequests();
			clearRequestAccepted();
			clearAllChannelNotifications();
			notificationManager.cancelAll();
			return null;
		});
		try {
			f.get();
		} catch (InterruptedException | ExecutionException e) {
			throw new ServiceException(e);
		}
	}

	@UiThread
	private void clearContactNotification() {
		contactCounts.clear();
		notifiedMessages.clear();
		for (int id : activeContactNotificationIds) {
			notificationManager.cancel(id);
		}
		activeContactNotificationIds.clear();
		notificationManager.cancel(PRIVATE_MESSAGE_NOTIFICATION_ID);
	}

	@UiThread
	private void clearGroupMessageNotification() {
		groupCounts.clear();
		notificationManager.cancel(GROUP_MESSAGE_NOTIFICATION_ID);
	}

	@Override
	public void clearContactAddedNotification() {
		contactAddedTotal = 0;
		notificationManager.cancel(CONTACT_ADDED_NOTIFICATION_ID);
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof SettingsUpdatedEvent) {
			SettingsUpdatedEvent s = (SettingsUpdatedEvent) e;
			if (s.getNamespace().equals(SETTINGS_NAMESPACE)) {
				boolean before = exitOnLockScreen();
				settings = s.getSettings();
				if (before != exitOnLockScreen()) refreshOngoingVisibility();
			}
		} else if (e instanceof ConversationMessageReceivedEvent) {
			ConversationMessageReceivedEvent<?> p =
					(ConversationMessageReceivedEvent<?>) e;
			if (p.getMessageHeader() instanceof ConversationResponse) {
				ConversationResponse r =
						(ConversationResponse) p.getMessageHeader();
				if (r.isAutoDecline()) return;
			}
			if (e instanceof PrivateMessageReceivedEvent) {
				PrivateMessageReceivedEvent pm = (PrivateMessageReceivedEvent) e;
				handlePrivateMessageReceived(pm);
			} else {
				showContactNotification(p.getContactId());
			}
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.MessageDeletedForEveryoneEvent) {
			org.zerionproject.app.api.messaging.event
					.MessageDeletedForEveryoneEvent d =
					(org.zerionproject.app.api.messaging.event
							.MessageDeletedForEveryoneEvent) e;
			if (d.wasUnread()) {
				onContactMessageWithdrawn(d.getContactId(), d.getMessageId());
			}
		} else if (e instanceof GroupTrPostAcceptedEvent) {
			GroupTrPostAcceptedEvent g = (GroupTrPostAcceptedEvent) e;
			if (!g.isLocal()) showGroupTrPostNotification(g.getGroupId());
		} else if (e instanceof org.zerionproject.app.api.messaging.event
				.GroupTrPostsRemovedEvent) {
			org.zerionproject.app.api.messaging.event.GroupTrPostsRemovedEvent
					r = (org.zerionproject.app.api.messaging.event
					.GroupTrPostsRemovedEvent) e;
			GroupTrConversationActivity.evictRemovedMedia(r.getGroupId(),
					r.getPostIds());
			if (r.getUnreadRemoved() > 0) {
				onGroupTrPostsWithdrawn(r.getGroupId(), r.getUnreadRemoved());
			}
		} else if (e instanceof ChannelPostReceivedEvent) {
			ChannelPostReceivedEvent c = (ChannelPostReceivedEvent) e;
			if (!c.isLocal()) showChannelPostNotification(c.getChannelId());
		} else if (e instanceof ChannelCommentReceivedEvent) {
			ChannelCommentReceivedEvent c = (ChannelCommentReceivedEvent) e;
			showChannelCommentNotification(c.getChannelId(),
					c.getParentPostSeqNum());
		} else if (e instanceof ContactAddedEvent) {
			ContactAddedEvent c = (ContactAddedEvent) e;
			if (!c.isAddedDirectly()) showContactAddedNotification();
		} else if (e instanceof ContactRequestReceivedEvent) {
			if (!((ContactRequestReceivedEvent) e).isOutgoing()) {
				androidExecutor.runOnUiThread(this::showContactRequest);
			}
		} else if (e instanceof ContactRequestAddedEvent) {
			ContactRequestAddedEvent a = (ContactRequestAddedEvent) e;
			if (a.isOutgoing()) {
				ContactId c = a.getContactId();
				androidExecutor.runOnUiThread(() -> showRequestAccepted(c));
			}
		} else if (e instanceof ContactLinkFloodedEvent) {
			boolean zeroId = ((ContactLinkFloodedEvent) e).getKind()
					== org.zerionproject.core.api.contact.request.ContactLink
					.KIND_ZERO_ID;
			androidExecutor.runOnUiThread(() -> showLinkFlooded(zeroId));
		} else if (e instanceof ContactRemovedEvent) {
			com.professor.zerion.android.conversation.ChatSettingsActivity
					.forgetContact(appContext,
							((ContactRemovedEvent) e).getContactId());
		} else if (e instanceof VoiceSignalReceivedEvent) {
			VoiceSignalReceivedEvent voiceEvent = (VoiceSignalReceivedEvent) e;
			VoiceSignalHeader header = voiceEvent.getSignalHeader();
			if (header.getSignalType() == VoiceSignalType.CALL_OFFER) {
				handleIncomingVoiceCall(voiceEvent.getContactId(), header);
			} else if (header.getSignalType() == VoiceSignalType.CALL_END
					&& !header.isLocal()) {
				ContactId caller = voiceEvent.getContactId();
				String endedCallId = header.getCallId();
				androidExecutor.runOnUiThread(() -> ringer.remoteEnded(
						caller.getInt(), endedCallId));
			}
		} else if (e instanceof B4OwnRotationCompletedEvent) {
			showRotationNotification(R.string.rotation_notification_own_body,
					"rotation_own_");
		} else if (e instanceof B4PeerOnionAnnouncedEvent) {
			showRotationNotification(R.string.rotation_notification_peer_body,
					"rotation_peer_");
		}
	}

	@UiThread
	@Override
	public Notification getForegroundNotification() {
		return getForegroundNotification(false);
	}

	@UiThread
	private Notification getForegroundNotification(boolean locked) {
		int title = locked ? R.string.lock_is_locked :
				R.string.ongoing_notification_title;
		int text = locked ? R.string.lock_tap_to_unlock :
				R.string.ongoing_notification_text;
		int icon = com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion);
		boolean onLockScreen = exitOnLockScreen();
		NotificationCompat.Builder b = new NotificationCompat.Builder(
				appContext, ongoingChannel(onLockScreen));
		b.setSmallIcon(icon);
		b.setColor(getColor(appContext, R.color.zerion_primary));
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext, title));
		b.setContentText(com.professor.zerion.android.settings
				.NotificationDisguise.text(appContext, text));
		b.setWhen(0);
		b.setOngoing(true);
		b.setGroup(SESSION_GROUP);
		Intent openIntent = com.professor.zerion.android.settings
				.AppIconManager.launchIntent(appContext);
		b.setContentIntent(getActivity(appContext, 0, openIntent, getImmutableFlags(0)));

		Intent exitIntent = new Intent(appContext,
				com.professor.zerion.android.ZerionService.class);
		exitIntent.setAction(
				com.professor.zerion.android.ZerionService.ACTION_EXIT);
		PendingIntent exitPending = PendingIntent.getService(appContext, 1,
				exitIntent, getImmutableFlags(0));
		b.addAction(0,
				appContext.getString(R.string.ongoing_notification_exit_action),
				exitPending);

		b.setCategory(CATEGORY_SERVICE);
		b.setVisibility(onLockScreen ? VISIBILITY_PUBLIC : VISIBILITY_SECRET);
		b.setPriority(onLockScreen ? PRIORITY_DEFAULT : PRIORITY_LOW);
		if (onLockScreen) b.setOnlyAlertOnce(true);
		return b.build();
	}

	private boolean exitOnLockScreen() {
		Settings current = settings;
		return current != null
				&& current.getBoolean(PREF_EXIT_ON_LOCK_SCREEN, false);
	}

	private String ongoingChannel(boolean onLockScreen) {
		if (!onLockScreen || SDK_INT < 26) return ONGOING_CHANNEL_ID;
		NotificationChannel channel = new NotificationChannel(
				EXIT_ON_LOCK_SCREEN_CHANNEL_ID, appContext.getString(
				R.string.pref_exit_on_lock_screen_title), IMPORTANCE_DEFAULT);
		channel.setLockscreenVisibility(VISIBILITY_PUBLIC);
		channel.setShowBadge(false);
		channel.enableVibration(false);
		channel.setSound(null, null);
		channel.enableLights(false);
		notificationManager.createNotificationChannel(channel);
		return EXIT_ON_LOCK_SCREEN_CHANNEL_ID;
	}

	private void refreshOngoingVisibility() {
		androidExecutor.runOnUiThread(
				() -> updateForegroundNotification(appLocked));
	}

	private void removeLockScreenChannel() {
		if (SDK_INT < 26) return;
		try {
			notificationManager.deleteNotificationChannel(
					EXIT_ON_LOCK_SCREEN_CHANNEL_ID);
		} catch (SecurityException ignored) {
		}
	}

	private volatile boolean appLocked = false;

	@UiThread
	@Override
	public void updateForegroundNotification(boolean locked) {
		Notification n = getForegroundNotification(locked);
		notificationManager.notify(ONGOING_NOTIFICATION_ID, n);
		if (appLocked == locked) return;
		appLocked = locked;
		for (int id : new java.util.ArrayList<>(activeContactNotificationIds)) {
			postContactNotification(
					new ContactId(id - CONTACT_NOTIFICATION_ID_BASE), false);
		}
	}

	@Override
	public void showPrivateMessageNotification(ContactId c) {
		androidExecutor.runOnUiThread(() -> showContactNotification(c));
	}

	@UiThread
	private void showContactNotification(ContactId c) {
		if (c.equals(blockedContact)) return;
		contactCounts.add(c);
		if (!settings.getBoolean(PREF_NOTIFY_PRIVATE, true)) return;
		if (com.professor.zerion.android.conversation.ChatSettingsActivity
				.isContactMuted(appContext, c)) return;
		postContactNotification(c, true);
	}

	@UiThread
	private void onContactMessageWithdrawn(ContactId c,
			org.zerionproject.core.api.sync.MessageId m) {
		if (notifiedMessages.remove(m) == null) {
			if (withdrawnMessages.size() > 1000) withdrawnMessages.clear();
			withdrawnMessages.add(m);
			return;
		}
		if (contactCounts.getCount(c) == 0) return;
		contactCounts.remove(c);
		int notifId = CONTACT_NOTIFICATION_ID_BASE + c.getInt();
		if (contactCounts.getCount(c) == 0) {
			notificationManager.cancel(notifId);
			activeContactNotificationIds.remove(notifId);
		} else if (activeContactNotificationIds.contains(notifId)) {
			postContactNotification(c, false);
		}
	}

	@Override
	public void clearContactNotification(ContactId c) {
		androidExecutor.runOnUiThread(() -> {
			contactCounts.removeAll(c);
			notifiedMessages.values().removeIf(c::equals);
			int notifId = CONTACT_NOTIFICATION_ID_BASE + c.getInt();
			notificationManager.cancel(notifId);
			activeContactNotificationIds.remove(notifId);
			if (c.equals(acceptedContact)) clearRequestAccepted();
		});
	}

	@UiThread
	private void postContactNotification(ContactId c, boolean mayAlert) {
		int count = contactCounts.getCount(c);
		if (count == 0) return;
		int notifId = CONTACT_NOTIFICATION_ID_BASE + c.getInt();

		ZerionNotificationBuilder b = new ZerionNotificationBuilder(
				appContext, CONTACT_CHANNEL_ID);
		b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
		b.setColorRes(R.color.zerion_primary);
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext));
		b.setContentText(appContext.getResources().getQuantityString(
				R.plurals.private_message_notification_text,
				count, count));
		b.setNumber(count);
		b.setNotificationCategory(CATEGORY_MESSAGE);
		if (mayAlert) setAlertProperties(b);

		setDeleteIntent(b,
				Uri.parse(CONTACT_URI + "/" + c.getInt()));

		Intent i = new Intent(appContext, ConversationActivity.class);
		i.putExtra(CONTACT_ID, c.getInt());
		i.setData(Uri.parse(CONTACT_URI + "/" + c.getInt()));
		i.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
		TaskStackBuilder t = TaskStackBuilder.create(appContext);
		t.addParentStack(ConversationActivity.class);
		t.addNextIntent(i);
		b.setContentIntent(t.getPendingIntent(nextRequestId++,
				getImmutableFlags(0)));

		boolean quickReplyEnabled = profilePrefs.getBoolean(
				com.professor.zerion.android.settings.NotificationsFragment
						.PREF_NOTIFY_QUICK_REPLY, true);
		if (quickReplyEnabled && !appLocked) {
			RemoteInput remoteInput = new RemoteInput.Builder(
					NotificationQuickReplyReceiver.KEY_REPLY_TEXT)
					.setLabel(appContext.getString(
							R.string.quick_reply_hint))
					.build();
			Intent replyIntent = new Intent(appContext,
					NotificationQuickReplyReceiver.class);
			replyIntent.putExtra(CONTACT_ID, c.getInt());
			int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT;
			if (android.os.Build.VERSION.SDK_INT >= 31) {
				replyFlags |= PendingIntent.FLAG_MUTABLE;
			}
			PendingIntent replyPendingIntent = getBroadcast(
					appContext, nextRequestId++,
					replyIntent, replyFlags);
			NotificationCompat.Action replyAction =
					new NotificationCompat.Action.Builder(
							R.drawable.ic_reply,
							appContext.getString(
									R.string.quick_reply),
							replyPendingIntent)
							.addRemoteInput(remoteInput)
							.setAllowGeneratedReplies(false)
							.build();
			b.addAction(replyAction);
		}

		notificationManager.notify(notifId, b.build());
		activeContactNotificationIds.add(notifId);
	}

	@UiThread
	private void setAlertProperties(ZerionNotificationBuilder b) {
		long currentTime = clock.currentTimeMillis();
		if (currentTime - lastSound > SOUND_DELAY) {
			boolean sound = settings.getBoolean(PREF_NOTIFY_SOUND, true);
			String ringtoneUri = settings.get(PREF_NOTIFY_RINGTONE_URI);
			if (sound && !StringUtils.isNullOrEmpty(ringtoneUri)) {
				Uri uri = Uri.parse(ringtoneUri);
				if (!"file".equals(uri.getScheme())) b.setSound(uri);
			}
			b.setDefaults(getDefaults());
			lastSound = currentTime;
		}
	}

	@UiThread
	private int getDefaults() {
		int defaults = DEFAULT_LIGHTS;
		boolean sound = settings.getBoolean(PREF_NOTIFY_SOUND, true);
		String ringtoneUri = settings.get(PREF_NOTIFY_RINGTONE_URI);
		if (sound && (StringUtils.isNullOrEmpty(ringtoneUri) ||
				"file".equals(Uri.parse(ringtoneUri).getScheme())))
			defaults |= DEFAULT_SOUND;
		if (settings.getBoolean(PREF_NOTIFY_VIBRATION, true))
			defaults |= DEFAULT_VIBRATE;
		return defaults;
	}

	private void setDeleteIntent(ZerionNotificationBuilder b, Uri uri) {
		Intent i = new Intent(appContext, NotificationCleanupService.class);
		i.setData(uri);
		b.setDeleteIntent(PendingIntent.getService(appContext, nextRequestId++,
				i, getImmutableFlags(0)));
	}

	@Override
	public void clearAllContactNotifications() {
		androidExecutor.runOnUiThread(
				(Runnable) this::clearContactNotification);
	}

	@Override
	public void showGroupMessageNotification(GroupId g) {
		if (blockGroups) return;
		if (g.equals(blockedGroup)) return;
		groupCounts.add(g);
		updateGroupMessageNotification(true);
	}

	@Override
	public void clearGroupMessageNotification(GroupId g) {
		androidExecutor.runOnUiThread(() -> {
			if (groupCounts.removeAll(g) > 0)
				updateGroupMessageNotification(false);
		});
	}

	@UiThread
	private void updateGroupMessageNotification(boolean mayAlertAgain) {
		int groupTotal = groupCounts.getTotal();
		if (groupTotal == 0) {
			clearGroupMessageNotification();
		} else if (settings.getBoolean(PREF_NOTIFY_GROUP, true)) {
			ZerionNotificationBuilder b =
					new ZerionNotificationBuilder(appContext, GROUP_CHANNEL_ID);
			b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
			b.setColorRes(R.color.zerion_primary);
			b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext));
			b.setContentText(appContext.getResources().getQuantityString(
					R.plurals.group_message_notification_text, groupTotal,
					groupTotal));
			b.setNumber(groupTotal);
			b.setNotificationCategory(CATEGORY_SOCIAL);
			if (mayAlertAgain) setAlertProperties(b);
			setDeleteIntent(b, GROUP_URI);
			Intent i = new Intent(appContext, NavDrawerActivity.class);
			i.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
			i.setData(GROUP_URI);
			TaskStackBuilder t = TaskStackBuilder.create(appContext);
			t.addParentStack(NavDrawerActivity.class);
			t.addNextIntent(i);
			b.setContentIntent(t.getPendingIntent(nextRequestId++,
					getImmutableFlags(0)));
			notificationManager.notify(GROUP_MESSAGE_NOTIFICATION_ID,
					b.build());
		}
	}

	@Override
	public void clearAllGroupMessageNotifications() {
		androidExecutor.runOnUiThread(
				(Runnable) this::clearGroupMessageNotification);
	}

	@Override
	public void showGroupTrPostNotification(byte[] groupTrId) {
		androidExecutor.runOnUiThread(() -> {
			String hex = StringUtils.toHexString(groupTrId);
			if (hex.equals(blockedGroupTr)) return;
			if (!settings.getBoolean(PREF_NOTIFY_GROUP, true)) return;
			groupTrCounts.add(hex);
			postGroupTrNotification(groupTrId, hex, true);
		});
	}

	@Override
	public void clearGroupTrPostNotification(byte[] groupTrId) {
		androidExecutor.runOnUiThread(() -> {
			String hex = StringUtils.toHexString(groupTrId);
			if (groupTrCounts.removeAll(hex) > 0) {
				int id = groupTrNotificationId(hex);
				notificationManager.cancel(id);
				activeGroupTrNotificationIds.remove(id);
			}
		});
	}

	private void onGroupTrPostsWithdrawn(byte[] groupTrId, int count) {
		androidExecutor.runOnUiThread(() -> {
			String hex = StringUtils.toHexString(groupTrId);
			if (groupTrCounts.getCount(hex) == 0) return;
			for (int i = 0; i < count && groupTrCounts.getCount(hex) > 0;
					i++) {
				groupTrCounts.remove(hex);
			}
			int id = groupTrNotificationId(hex);
			if (groupTrCounts.getCount(hex) == 0) {
				notificationManager.cancel(id);
				activeGroupTrNotificationIds.remove(id);
			} else if (activeGroupTrNotificationIds.contains(id)) {
				postGroupTrNotification(groupTrId, hex, false);
			}
		});
	}

	@UiThread
	private void clearAllGroupTrNotifications() {
		groupTrCounts.clear();
		for (int id : activeGroupTrNotificationIds) {
			notificationManager.cancel(id);
		}
		activeGroupTrNotificationIds.clear();
	}

	private static int groupTrNotificationId(String hex) {
		return GROUP_TR_NOTIFICATION_ID_BASE
				+ (hex.hashCode() & NOTIFICATION_ID_HASH_MASK);
	}

	@UiThread
	private void postGroupTrNotification(byte[] groupTrId, String hex,
			boolean mayAlertAgain) {
		int count = groupTrCounts.getCount(hex);
		if (count == 0) return;
		ZerionNotificationBuilder b =
				new ZerionNotificationBuilder(appContext, GROUP_CHANNEL_ID);
		b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
		b.setColorRes(R.color.zerion_primary);
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext));
		b.setContentText(appContext.getResources().getQuantityString(
				R.plurals.group_message_notification_text, count, count));
		b.setNumber(count);
		b.setNotificationCategory(CATEGORY_SOCIAL);
		if (mayAlertAgain) setAlertProperties(b);
		Intent i = new Intent(appContext, GroupTrConversationActivity.class);
		i.putExtra(GroupTrConversationActivity.EXTRA_GROUP_ID, hex);
		i.setData(Uri.parse("zerion://grouptr/" + hex));
		i.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
		TaskStackBuilder t = TaskStackBuilder.create(appContext);
		t.addParentStack(GroupTrConversationActivity.class);
		t.addNextIntent(i);
		b.setContentIntent(t.getPendingIntent(nextRequestId++,
				getImmutableFlags(0)));
		int id = groupTrNotificationId(hex);
		activeGroupTrNotificationIds.add(id);
		notificationManager.notify(id, b.build());
	}

	@Override
	public void blockGroupTrNotification(byte[] groupTrId) {
		androidExecutor.runOnUiThread(() ->
				blockedGroupTr = StringUtils.toHexString(groupTrId));
	}

	@Override
	public void unblockGroupTrNotification(byte[] groupTrId) {
		androidExecutor.runOnUiThread(() -> {
			String hex = StringUtils.toHexString(groupTrId);
			if (hex.equals(blockedGroupTr)) blockedGroupTr = null;
		});
	}

	@Override
	public void showChannelPostNotification(byte[] channelId) {
		androidExecutor.runOnUiThread(() -> {
			String hex = StringUtils.toHexString(channelId);
			if (hex.equals(blockedChannel)) return;
			if (!settings.getBoolean(PREF_NOTIFY_CHANNEL, true)) return;
			if (com.professor.zerion.android.channel.ChannelFeedActivity
					.isChannelMuted(appContext, channelId)) return;
			channelCounts.add(hex);
			postChannelNotification(channelId, hex, true);
		});
	}

	@Override
	public void showChannelCommentNotification(byte[] channelId,
			long parentPostSeqNum) {
		androidExecutor.runOnUiThread(() -> {
			String hex = StringUtils.toHexString(channelId);
			if (hex.equals(blockedChannel)) return;
			if (!settings.getBoolean(PREF_NOTIFY_CHANNEL, true)) return;
			if (com.professor.zerion.android.channel.ChannelFeedActivity
					.isChannelMuted(appContext, channelId)) return;
			String key = hex + ":" + parentPostSeqNum;
			channelCommentCounts.add(key);
			postChannelCommentNotification(channelId, parentPostSeqNum, key);
		});
	}

	private static int channelCommentNotificationId(String key) {
		return CHANNEL_COMMENT_NOTIFICATION_ID_BASE
				+ (key.hashCode() & NOTIFICATION_ID_HASH_MASK);
	}

	@UiThread
	private void postChannelCommentNotification(byte[] channelId,
			long parentPostSeqNum, String key) {
		int count = channelCommentCounts.getCount(key);
		if (count == 0) return;
		CharSequence text = appContext.getResources().getQuantityString(
				R.plurals.channel_comment_notification_text, count, count);
		Intent i = com.professor.zerion.android.channel.ChannelCommentsActivity
				.intent(appContext, channelId, parentPostSeqNum);
		i.setData(Uri.parse("zerion://channel/" + StringUtils.toHexString(
				channelId) + "/comments/" + parentPostSeqNum));
		postChannelStyleNotification(count, text, i,
				com.professor.zerion.android.channel.ChannelCommentsActivity
						.class,
				channelCommentNotificationId(key),
				activeChannelCommentNotificationIds, true);
	}

	@UiThread
	private void postChannelStyleNotification(int count,
			CharSequence contentText, Intent contentIntent,
			Class<?> targetActivity, int notifId, Set<Integer> activeIds,
			boolean mayAlertAgain) {
		if (count == 0) return;
		ZerionNotificationBuilder b =
				new ZerionNotificationBuilder(appContext, CHANNEL_CHANNEL_ID);
		b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
		b.setColorRes(R.color.zerion_primary);
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext));
		b.setContentText(contentText);
		b.setNumber(count);
		b.setNotificationCategory(CATEGORY_SOCIAL);
		if (mayAlertAgain) setAlertProperties(b);
		contentIntent.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
		TaskStackBuilder t = TaskStackBuilder.create(appContext);
		t.addParentStack(targetActivity);
		t.addNextIntent(contentIntent);
		b.setContentIntent(t.getPendingIntent(nextRequestId++,
				getImmutableFlags(0)));
		activeIds.add(notifId);
		notificationManager.notify(notifId, b.build());
	}

	@Override
	public void clearChannelNotification(byte[] channelId) {
		androidExecutor.runOnUiThread(() -> {
			String hex = StringUtils.toHexString(channelId);
			if (channelCounts.removeAll(hex) > 0) {
				int id = channelNotificationId(hex);
				notificationManager.cancel(id);
				activeChannelNotificationIds.remove(id);
			}
			String prefix = hex + ":";
			java.util.List<String> toClear = new java.util.ArrayList<>();
			for (String key : channelCommentCounts.keySet()) {
				if (key.startsWith(prefix)) toClear.add(key);
			}
			for (String key : toClear) {
				int id = channelCommentNotificationId(key);
				notificationManager.cancel(id);
				activeChannelCommentNotificationIds.remove(id);
				channelCommentCounts.removeAll(key);
			}
		});
	}

	@UiThread
	private void clearAllChannelNotifications() {
		channelCounts.clear();
		for (int id : activeChannelNotificationIds) {
			notificationManager.cancel(id);
		}
		activeChannelNotificationIds.clear();
		channelCommentCounts.clear();
		for (int id : activeChannelCommentNotificationIds) {
			notificationManager.cancel(id);
		}
		activeChannelCommentNotificationIds.clear();
	}

	private static int channelNotificationId(String hex) {
		return CHANNEL_NOTIFICATION_ID_BASE
				+ (hex.hashCode() & NOTIFICATION_ID_HASH_MASK);
	}

	@UiThread
	private void postChannelNotification(byte[] channelId, String hex,
			boolean mayAlertAgain) {
		int count = channelCounts.getCount(hex);
		if (count == 0) return;
		CharSequence text = appContext.getResources().getQuantityString(
				R.plurals.channel_post_notification_text, count, count);
		Intent i = new Intent(appContext,
				com.professor.zerion.android.channel.ChannelFeedActivity.class);
		i.putExtra(com.professor.zerion.android.channel.ChannelFeedActivity
				.EXTRA_CHANNEL_ID, channelId);
		i.setData(Uri.parse("zerion://channel/" + hex));
		postChannelStyleNotification(count, text, i,
				com.professor.zerion.android.channel.ChannelFeedActivity.class,
				channelNotificationId(hex), activeChannelNotificationIds,
				mayAlertAgain);
	}

	@Override
	public void blockChannelNotification(byte[] channelId) {
		androidExecutor.runOnUiThread(() ->
				blockedChannel = StringUtils.toHexString(channelId));
	}

	@Override
	public void unblockChannelNotification(byte[] channelId) {
		androidExecutor.runOnUiThread(() -> {
			String hex = StringUtils.toHexString(channelId);
			if (hex.equals(blockedChannel)) blockedChannel = null;
		});
	}

	@Override
	public void showContactAddedNotification(ContactId c) {
		androidExecutor.runOnUiThread(() -> showContactAddedNotification());
	}

	@UiThread
	private void showContactAddedNotification() {
		contactAddedTotal++;
		updateContactAddedNotification();
	}

	@UiThread
	private void updateContactAddedNotification() {
		ZerionNotificationBuilder b =
				new ZerionNotificationBuilder(appContext, CONTACT_CHANNEL_ID);
		b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
		b.setColorRes(R.color.zerion_primary);
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext));
		b.setContentText(appContext.getResources().getQuantityString(
				R.plurals.contact_added_notification_text, contactAddedTotal,
				contactAddedTotal));
		b.setNotificationCategory(CATEGORY_MESSAGE);
		setAlertProperties(b);
		setDeleteIntent(b, CONTACT_ADDED_URI);
		Intent i = new Intent(appContext, NavDrawerActivity.class);
		i.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
		i.setData(CONTACT_URI);
		TaskStackBuilder t = TaskStackBuilder.create(appContext);
		t.addParentStack(NavDrawerActivity.class);
		t.addNextIntent(i);
		b.setContentIntent(
				t.getPendingIntent(nextRequestId++, getImmutableFlags(0)));

		notificationManager.notify(CONTACT_ADDED_NOTIFICATION_ID,
				b.build());
	}

	@UiThread
	private void showContactRequest() {
		if (blockContactRequests) return;
		contactRequestTotal++;
		ZerionNotificationBuilder b = new ZerionNotificationBuilder(
				appContext, CONTACT_REQUEST_CHANNEL_ID);
		b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
		b.setColorRes(R.color.zerion_primary);
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext));
		b.setContentText(appContext.getResources().getQuantityString(
				R.plurals.contact_request_notification_text,
				contactRequestTotal, contactRequestTotal));
		b.setNumber(contactRequestTotal);
		b.setNotificationCategory(CATEGORY_SOCIAL);
		setAlertProperties(b);
		setDeleteIntent(b, NavDrawerActivity.CONTACT_REQUEST_URI);
		Intent i = com.professor.zerion.android.contact.request
				.RequestsActivity.intent(appContext,
						com.professor.zerion.android.contact.request
								.RequestsActivity.TAB_RECEIVED);
		i.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
		TaskStackBuilder t = TaskStackBuilder.create(appContext);
		t.addNextIntent(new Intent(appContext, NavDrawerActivity.class));
		t.addNextIntent(i);
		b.setContentIntent(
				t.getPendingIntent(nextRequestId++, getImmutableFlags(0)));
		notificationManager.notify(CONTACT_REQUEST_NOTIFICATION_ID,
				b.build());
	}

	@UiThread
	private void showRequestAccepted(ContactId c) {
		if (blockContactRequests) return;
		if (com.professor.zerion.android.conversation.ChatSettingsActivity
				.isContactMuted(appContext, c)) return;
		boolean another = false;
		try {
			for (android.service.notification.StatusBarNotification n :
					notificationManager.getActiveNotifications()) {
				if (n.getId() == REQUEST_ACCEPTED_NOTIFICATION_ID) {
					another = true;
				}
			}
		} catch (RuntimeException e) {
			another = false;
		}
		ZerionNotificationBuilder b = new ZerionNotificationBuilder(
				appContext, CONTACT_REQUEST_CHANNEL_ID);
		b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
		b.setColorRes(R.color.zerion_primary);
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext));
		b.setContentText(appContext.getString(
				R.string.requests_notification_accepted));
		b.setNotificationCategory(CATEGORY_SOCIAL);
		setAlertProperties(b);
		TaskStackBuilder t = TaskStackBuilder.create(appContext);
		if (another) {
			Intent i = com.professor.zerion.android.contact.request
					.RequestsActivity.intent(appContext,
							com.professor.zerion.android.contact.request
									.RequestsActivity.TAB_SENT);
			i.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
			t.addNextIntent(new Intent(appContext, NavDrawerActivity.class));
			t.addNextIntent(i);
		} else {
			Intent i = new Intent(appContext, ConversationActivity.class);
			i.putExtra(CONTACT_ID, c.getInt());
			i.setData(Uri.parse(CONTACT_URI + "/" + c.getInt()));
			i.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
			t.addParentStack(ConversationActivity.class);
			t.addNextIntent(i);
		}
		b.setContentIntent(
				t.getPendingIntent(nextRequestId++, getImmutableFlags(0)));
		notificationManager.notify(REQUEST_ACCEPTED_NOTIFICATION_ID,
				b.build());
		acceptedContact = another ? null : c;
	}

	@UiThread
	private void clearRequestAccepted() {
		acceptedContact = null;
		notificationManager.cancel(REQUEST_ACCEPTED_NOTIFICATION_ID);
	}

	@UiThread
	private void showLinkFlooded(boolean zeroId) {
		ZerionNotificationBuilder b = new ZerionNotificationBuilder(
				appContext, CONTACT_REQUEST_CHANNEL_ID);
		b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
		b.setColorRes(R.color.zerion_primary);
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext));
		b.setContentText(appContext.getString(zeroId
				? R.string.notification_zero_id_flooded
				: R.string.notification_link_flooded));
		b.setNotificationCategory(CATEGORY_SOCIAL);
		setAlertProperties(b);
		Intent i = new Intent(appContext, com.professor.zerion.android.contact
				.request.InviteLinksActivity.class);
		i.setFlags(FLAG_ACTIVITY_CLEAR_TOP);
		TaskStackBuilder t = TaskStackBuilder.create(appContext);
		t.addNextIntent(new Intent(appContext, NavDrawerActivity.class));
		t.addNextIntent(i);
		b.setContentIntent(
				t.getPendingIntent(nextRequestId++, getImmutableFlags(0)));
		notificationManager.notify(LINK_FLOODED_NOTIFICATION_ID, b.build());
	}

	@UiThread
	private void clearContactRequests() {
		contactRequestTotal = 0;
		notificationManager.cancel(CONTACT_REQUEST_NOTIFICATION_ID);
	}

	@Override
	public void clearContactRequestNotification() {
		androidExecutor.runOnUiThread(this::clearContactRequests);
	}

	@Override
	public void blockContactRequestNotifications() {
		androidExecutor.runOnUiThread(() -> {
			blockContactRequests = true;
			clearContactRequests();
			clearRequestAccepted();
		});
	}

	@Override
	public void unblockContactRequestNotifications() {
		androidExecutor.runOnUiThread(
				(Runnable) () -> blockContactRequests = false);
	}

	@Override
	public void clearAllContactAddedNotifications() {
		androidExecutor.runOnUiThread(this::clearContactAddedNotification);
	}

	@Override
	public void showSignInNotification() {
		if (blockSignInReminder) return;
		if (SDK_INT >= 26) {
			NotificationChannel channel = new NotificationChannel(
					REMINDER_CHANNEL_ID, appContext
					.getString(R.string.reminder_notification_channel_title),
					IMPORTANCE_LOW);
			channel.setLockscreenVisibility(VISIBILITY_SECRET);
			notificationManager.createNotificationChannel(channel);
		}

		NotificationCompat.Builder b =
				new NotificationCompat.Builder(appContext, REMINDER_CHANNEL_ID);
		b.setSmallIcon(com.professor.zerion.android.settings.NotificationDisguise
				.smallIcon(appContext, R.drawable.ic_stat_zerion));
		b.setColor(getColor(appContext, R.color.zerion_primary));
		b.setContentTitle(com.professor.zerion.android.settings
				.NotificationDisguise.title(appContext,
						R.string.reminder_notification_title));
		b.setContentText(
				appContext.getText(R.string.reminder_notification_text));
		b.setAutoCancel(true);
		b.setWhen(0);
		b.setPriority(PRIORITY_LOW);

		String actionTitle =
				appContext.getString(R.string.reminder_notification_dismiss);
		Intent i1 = new Intent(appContext, SignInReminderReceiver.class);
		i1.setAction(ACTION_DISMISS_REMINDER);
		PendingIntent actionIntent =
				getBroadcast(appContext, 0, i1, getImmutableFlags(0));
		b.addAction(0, actionTitle, actionIntent);

		Intent i = com.professor.zerion.android.settings.AppIconManager
				.launchIntent(appContext);
		i.addFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP);
		b.setContentIntent(getActivity(appContext, 0, i, getImmutableFlags(0)));

		notificationManager.notify(REMINDER_NOTIFICATION_ID, b.build());
	}

	@Override
	public void clearSignInNotification() {
		notificationManager.cancel(REMINDER_NOTIFICATION_ID);
	}

	@Override
	public void blockSignInNotification() {
		blockSignInReminder = true;
	}

	@Override
	public void unblockSignInNotification() {
		blockSignInReminder = false;
	}

	@Override
	public void blockNotification(GroupId g) {
		androidExecutor.runOnUiThread((Runnable) () -> blockedGroup = g);
	}

	@Override
	public void unblockNotification(GroupId g) {
		androidExecutor.runOnUiThread(() -> {
			if (g.equals(blockedGroup)) blockedGroup = null;
		});
	}

	@Override
	public void blockContactNotification(ContactId c) {
		androidExecutor.runOnUiThread((Runnable) () -> blockedContact = c);
	}

	@Override
	public void unblockContactNotification(ContactId c) {
		androidExecutor.runOnUiThread(() -> {
			if (c.equals(blockedContact)) blockedContact = null;
		});
	}

	@Override
	public void blockAllGroupMessageNotifications() {
		androidExecutor.runOnUiThread((Runnable) () -> blockGroups = true);
	}

	@Override
	public void unblockAllGroupMessageNotifications() {
		androidExecutor.runOnUiThread((Runnable) () -> blockGroups = false);
	}

	private void handlePrivateMessageReceived(
			PrivateMessageReceivedEvent event) {
		ContactId c = event.getContactId();
		org.zerionproject.core.api.sync.MessageId m =
				event.getMessageHeader().getId();
		if (!event.getMessageHeader().hasText()) {
			showPrivateMessage(c, m);
			return;
		}
		androidExecutor.runOnBackgroundThread(() -> {
			String text = null;
			try {
				text = messagingManager.getMessageText(m);
			} catch (org.zerionproject.core.api.db.NoSuchMessageException e) {
				return;
			} catch (DbException e) {
			}
			com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat.Part p =
					com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat
							.parse(text);
			if (p != null && p.seq > 0) {
				try {
					conversationManager.setReadFlag(
							event.getMessageHeader().getGroupId(),
							event.getMessageHeader().getId(), true);
				} catch (DbException e) {
				}
				return;
			}
			androidExecutor.runOnUiThread(() -> showPrivateMessage(c, m));
		});
	}

	@UiThread
	private void showPrivateMessage(ContactId c,
			org.zerionproject.core.api.sync.MessageId m) {
		if (withdrawnMessages.remove(m)) return;
		notifiedMessages.put(m, c);
		showContactNotification(c);
	}

	private void handleIncomingVoiceCall(ContactId contactId,
			VoiceSignalHeader header) {
		androidExecutor.runOnBackgroundThread(() -> {
			try {
				Contact contact = contactManager.getContact(contactId);
				String callId = header.getCallId();
				if (!callSignalGate.admitOffer(
						String.valueOf(contactId.getInt()),
						callId == null ? "" : callId,
						header.getTimestamp())) {
					return;
				}
				String rawPayload = header.getPayload();

				boolean isVideoCall = false;
				if (rawPayload != null) {
					String[] parts = rawPayload.split("\\|");
					if (parts.length >= 2 &&
							"VIDEO".equals(parts[parts.length - 1])) {
						isVideoCall = true;
					}
				}

				boolean voiceEnabled = profilePrefs.getBoolean(
						com.professor.zerion.android.settings.SecurityFragment
								.PREF_VOICE_CALLS_ENABLED, true);
				boolean videoEnabled = profilePrefs.getBoolean(
						com.professor.zerion.android.settings.SecurityFragment
								.PREF_VIDEO_CALLS_ENABLED, false);

				if (!voiceEnabled || (isVideoCall && !videoEnabled)) {
					String reason = (isVideoCall && !videoEnabled && voiceEnabled)
							? "video_disabled" : "calls_disabled";
					rejectIncomingCall(contact, callId, reason, false);
					return;
				}

				if (!VoiceCallKeyHolder.holdOfferPayload(contactId.getInt(),
						callId, rawPayload, new android.os.Handler(
								android.os.Looper.getMainLooper()))) {
					return;
				}

				final boolean videoCall = isVideoCall;
				androidExecutor.runOnUiThread(() ->
						ringer.offer(contactId.getInt(), callId, videoCall));
			} catch (DbException e) {
			}
		});
	}

	@Override
	public void callServiceStarted(ContactId c, @Nullable String callId) {
		androidExecutor.runOnUiThread(() ->
				ringer.callStarted(c.getInt(), callId));
	}

	@Override
	public void callServiceStopped() {
		androidExecutor.runOnUiThread(ringer::callStopped);
	}

	@Override
	public void showMissedCall(ContactId c, boolean video) {
		androidExecutor.runOnUiThread(() ->
				ringer.showMissedCall(c.getInt(), video));
	}

	@Override
	public void showCallFailed(ContactId c, boolean video, int reason) {
		androidExecutor.runOnUiThread(() ->
				ringer.showCallFailed(c.getInt(), video, reason));
	}

	@Override
	public void declineRingingCall(ContactId c, @Nullable String callId) {
		androidExecutor.runOnUiThread(() -> ringer.decline(c.getInt(), callId));
	}

	@Override
	public boolean hasCall(ContactId c, @Nullable String callId) {
		return ringer.hasCall(c.getInt(), callId);
	}

	@Override
	public void callUnavailable(ContactId c, @Nullable String callId) {
		androidExecutor.runOnUiThread(() ->
				ringer.callUnavailable(c.getInt(), callId));
	}

	private void answerRingingCall(int contactId, String callId,
			boolean busy) {
		androidExecutor.runOnBackgroundThread(() -> {
			try {
				Contact contact =
						contactManager.getContact(new ContactId(contactId));
				if (busy) sendBusy(contact, callId);
				else rejectIncomingCall(contact, callId, null, true);
			} catch (DbException e) {
			}
		});
	}

	private void sendBusy(Contact contact, String callId) {
		try {
			GroupId groupId = messagingManager.getContactGroup(contact).getId();
			VoiceSignal signal = voiceSignalFactory.createCallBusy(groupId,
					clock.currentTimeMillis(), callId);
			messagingManager.addLocalVoiceSignal(signal, false);
		} catch (Exception ignored) {
		}
	}

	private void rejectIncomingCall(Contact contact, String callId,
			@Nullable String reason, boolean declinedByUser) {
		if (callId == null) return;
		androidExecutor.runOnBackgroundThread(() -> {
			try {
				GroupId groupId =
						messagingManager.getContactGroup(contact).getId();
				long timestamp = clock.currentTimeMillis();
				VoiceSignal signal = voiceSignalFactory.createCallReject(
						groupId, timestamp, callId, reason);
				messagingManager.addLocalVoiceSignal(signal, declinedByUser);
			} catch (Exception ignored) {
			}
		});
	}
}
