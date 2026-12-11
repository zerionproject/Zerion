package com.professor.zerion.android.conversation.voice;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import javax.annotation.Nullable;

import com.professor.zerion.R;

import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.VoiceSignalFactory;
import org.zerionproject.app.api.messaging.VoiceSignalHeader;
import org.zerionproject.app.api.messaging.VoiceSignalType;
import org.zerionproject.app.api.messaging.event.PrivateMessageReceivedEvent;
import org.zerionproject.app.api.messaging.event.VoiceSignalReceivedEvent;
import org.zerionproject.core.api.plugin.PluginManager;
import org.zerionproject.core.api.plugin.duplex.DuplexTransportConnection;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.app.conversation.voice.VoiceCallConnectionManager;
import org.zerionproject.app.conversation.voice.VoiceCallCrypto;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.SocketException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.nio.ByteBuffer;

import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.media.audiofx.AutomaticGainControl;
import android.view.Surface;

import com.professor.zerion.android.AndroidComponent;
import com.professor.zerion.android.ZerionApplication;

public class VoiceCallService extends Service implements EventListener {

	static final int NOTIFICATION_ID = 0x40001;

	private static final int SAMPLE_RATE = 16000;

	private static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;

	private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;

	private static final int BUFFER_SIZE = AudioRecord.getMinBufferSize(
			SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);

	private static final boolean USE_OPUS_CODEC = false;
	private static final int OPUS_BITRATE = 24000;
	private static final int OPUS_FRAME_DURATION_MS = 20;

	private static final int PADDED_FRAME_SIZE = 512;

	public enum CallState {
		IDLE,
		CONNECTING,
		RINGING,
		CONNECTED,
		DISCONNECTED,
		FAILED
	}

	private final IBinder binder = new LocalBinder();
	private final CallNotification callNotification = new CallNotification(this);
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final Object streamLock = new Object();
	private final Object torConnectionLock = new Object();
	private final Object mediaWriteLock = new Object();
	private volatile boolean isShuttingDown = false;
	private final List<Intent> deferredStarts = new ArrayList<>();
	private volatile boolean endpointsClosed = false;
	private static final long INCOMING_RING_TIMEOUT_MS = 60_000;

	private static final long ACCEPTED_SETUP_TIMEOUT_MS = 45_000;
	static final long ANSWER_WAIT_MS = INCOMING_RING_TIMEOUT_MS + 15_000;
	static final long CONNECT_WAIT_MS = ACCEPTED_SETUP_TIMEOUT_MS;
	@Nullable
	private volatile CompletableFuture<Boolean> preparedEndpoint;
	private volatile int heldContactId = -1;
	@Nullable
	private volatile String heldCallId = null;
	private final ExecutorService executorService =
			VoiceCallExecutors.bounded();

	private ContactId contactId;
	private volatile String contactName;
	private String callId;
	private boolean isIncoming;
	private volatile CallState callState = CallState.IDLE;

	private void setCallState(CallState state) {
		callState = state;
		CallInProgress.set(state == CallState.CONNECTING
				|| state == CallState.RINGING
				|| state == CallState.CONNECTED);
	}

	private volatile long connectedAtRealtime = 0L;
	private volatile VoiceCallActivity callActivity;
	private final java.util.concurrent.atomic.AtomicBoolean answerTaken =
			new java.util.concurrent.atomic.AtomicBoolean();
	private volatile boolean eventListenerRegistered = false;
	private volatile Runnable callSetupTimeoutRunnable;

	private final Object videoStartLock = new Object();

	private AudioRecord audioRecord;
	private AudioTrack audioTrack;
	private volatile boolean isRecording = false;
	private final AtomicInteger streamGeneration = new AtomicInteger();
	private volatile boolean isMuted = false;
	private volatile boolean isSpeakerOn = false;
	private AudioManager audioManager;
	private PowerManager.WakeLock proximityWakeLock;

	private OpusEncoder opusEncoder;
	private OpusDecoder opusDecoder;

	private AcousticEchoCanceler echoCanceler;
	private NoiseSuppressor noiseSuppressor;
	private AutomaticGainControl gainControl;

	private NetworkMetrics networkMetrics = new NetworkMetrics();

	private static final int JITTER_BUFFER_CAPACITY = SAMPLE_RATE * 2 * 2;
	private static final int PLAYOUT_START_BYTES =
			(SAMPLE_RATE * 2) / 1000 * 60;
	private final AudioJitterBuffer jitterBuffer =
			new AudioJitterBuffer(JITTER_BUFFER_CAPACITY, PLAYOUT_START_BYTES);

	private DuplexTransportConnection torConnection;
	private String onionAddress;
	private int onionPort;

	private final AtomicLong sendSequenceNumber = new AtomicLong(0);
	private long expectedReceiveSequence = 0;

	private static final int MAX_RECONNECT_ATTEMPTS = 3;
	private static final long RECONNECT_TOTAL_DEADLINE_MS = 90_000;
	private volatile int reconnectAttempts = 0;
	private volatile long lastMediaRealtime = 0;
	private volatile boolean isReconnecting = false;
	private final Runnable reconnectWatchdogRunnable =
			this::onReconnectDeadlineReached;
	private String lastRemoteOnion;
	private int lastRemotePort;

	private long callStartTime = 0;
	private long totalBytesSent = 0;
	private long totalBytesReceived = 0;
	private long totalFramesSent = 0;
	private long totalFramesReceived = 0;
	private long totalPacketLoss = 0;

	private Group conversationGroup;

	private String callerOnionAddress;
	private int callerOnionPort;

	private ContactManager contactManager;
	private MessagingManager messagingManager;
	private VoiceSignalFactory voiceSignalFactory;
	@Nullable
	private com.professor.zerion.android.api.AndroidNotificationManager
			notifications;
	@Nullable
	private org.zerionproject.tor.TorWakePolicy torWakePolicy;
	private EventBus eventBus;
	private PluginManager pluginManager;
	private Executor dbExecutor;
	private Executor ioExecutor;
	private VoiceCallConnectionManager connectionManager;
	private VoiceCallCrypto voiceCallCrypto;
	private SecretKey voiceCallKey;
	private VoiceCallCrypto.AudioKeys audioKeys;

	private byte[] localEphemeralSecret;
	private byte[] remoteEphemeralSecret;

	@Nullable
	private KeyPair localAgreementKeyPair;
	@Nullable
	private byte[] remoteAgreementKey;
	private volatile boolean agreementNegotiated = false;
	@Nullable
	private SecretKey callSecret;
	private final AudioFrameReplayGuard replayGuard =
			new AudioFrameReplayGuard();

	private volatile boolean isVideoCall = false;
	private final VideoAutoAccept videoAutoAccept = new VideoAutoAccept();
	private volatile boolean videoEnabled = false;
	private final VideoConsentGate consentGate = new VideoConsentGate();
	@Nullable
	private volatile byte[] localVideoNonce;
	@Nullable
	private volatile byte[] remoteVideoNonce;
	@Nullable
	private volatile Runnable remoteOfferTimeoutRunnable;
	private final Object offerLock = new Object();
	private volatile int remoteOfferGeneration = 0;
	private static final long REMOTE_OFFER_TIMEOUT_MS = 60_000;
	private static final long VIDEO_SETUP_TIMEOUT_MS = 60_000;
	private static final long LOCAL_VIDEO_REQUEST_TIMEOUT_MS =
			REMOTE_OFFER_TIMEOUT_MS + VIDEO_SETUP_TIMEOUT_MS;
	private static final long RECONNECT_WAIT_MS = 60_000;
	private static final int VIDEO_NONCE_BYTES = 16;
	private static final String VIDEO_OFFER_PREFIX = "REQUEST:";
	private static final String VIDEO_ACCEPT_PREFIX = "ACCEPT:";
	private android.content.SharedPreferences uiPrefs;
	private android.content.SharedPreferences profilePrefs;
	private VoiceCallCrypto.VideoKeys videoKeys;
	private VideoStreamManager videoStreamManager;
	private DuplexTransportConnection videoTorConnection;
	private static final long PARKED_VIDEO_WAIT_MS = 30_000;
	private final Object parkedVideoLock = new Object();
	@Nullable
	private DuplexTransportConnection parkedVideoConnection;
	@Nullable
	private volatile Runnable parkedVideoTimeoutRunnable;

	public class LocalBinder extends Binder {
		public VoiceCallService getService() {
			return VoiceCallService.this;
		}
	}

	@Override
	public void onCreate() {
		super.onCreate();
		callNotification.createChannels();

		ZerionApplication app = (ZerionApplication) getApplication();
		AndroidComponent component = app.getApplicationComponent();

		contactManager = component.contactManager();
		messagingManager = component.messagingManager();
		voiceSignalFactory = component.voiceSignalFactory();
		eventBus = component.eventBus();
		pluginManager = component.pluginManager();
		dbExecutor = component.databaseExecutor();
		ioExecutor = component.ioExecutor();
		uiPrefs = component.uiPreferences();
		profilePrefs = component.profilePreferences();
		connectionManager = component.voiceCallConnectionManager();
		voiceCallCrypto = component.voiceCallCrypto();
		notifications = component.androidNotificationManager();
		torWakePolicy = component.torWakePolicy();
		torWakePolicy.setCallInProgress(true);

		audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

		PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
		if (powerManager != null) {
			proximityWakeLock = powerManager.newWakeLock(
					PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
					"zerion:voice_call_proximity");
		}
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		if (intent != null && isShuttingDown) {
			synchronized (deferredStarts) {
				deferredStarts.add(new Intent(intent));
			}
			stopSelf(startId);
			return START_NOT_STICKY;
		}
		if (intent != null) {
			String action = intent.getAction();

			if (CallIntents.ACTION_ACCEPT_CALL.equals(action)) {
				acceptCall();
				launchCallActivity();
				return START_NOT_STICKY;
			} else if (CallIntents.ACTION_DECLINE_CALL.equals(action)) {
				if (declinesThisCall(intent)) {
					declineCall();
				} else {
					declineRingingCall(intent, startId);
				}
				return START_NOT_STICKY;
			}

			boolean alreadyActive = callState != CallState.IDLE
					&& callState != CallState.DISCONNECTED
					&& callState != CallState.FAILED;

			if (alreadyActive) {
				return START_NOT_STICKY;
			}

			int cid = intent.getIntExtra(VoiceCallActivity.EXTRA_CONTACT_ID, -1);
			if (cid == -1) {
				stopSelf();
				return START_NOT_STICKY;
			}
			contactId = new ContactId(cid);
			contactName = null;
			isIncoming = intent.getBooleanExtra(
					VoiceCallActivity.EXTRA_IS_INCOMING, false);
			callId = intent.getStringExtra(VoiceCallActivity.EXTRA_CALL_ID);
			isVideoCall = intent.getBooleanExtra("auto_video", false);
			videoAutoAccept.callStarted(isVideoCall && isIncoming);
			if (isVideoCall && !isIncoming) {
				consentGate.onLocalVideoCallPlaced();
			}

			if (isIncoming) {
				heldContactId = cid;
				heldCallId = callId;
				SecretKey heldKey =
						VoiceCallKeyHolder.consumeKey(cid, callId);
				if (heldKey != null) {
					voiceCallKey = heldKey;
				}
				byte[] heldEphemeral =
						VoiceCallKeyHolder.consumeRemoteEphemeral(cid, callId);
				if (heldEphemeral != null) {
					remoteEphemeralSecret = heldEphemeral;
				}
				byte[] heldAgreementKey =
						VoiceCallKeyHolder.consumeAgreementKey(cid, callId);
				if (heldAgreementKey != null) {
					remoteAgreementKey = heldAgreementKey;
				}
			}

			if (callId == null) {
				callId = UUID.randomUUID().toString();
			}
			if (notifications != null) {
				notifications.callServiceStarted(contactId, callId);
			}

			if (!eventListenerRegistered) {
				eventBus.addListener(this);
				eventListenerRegistered = true;
			}

			dbExecutor.execute(() -> {
				try {
					Contact contact = contactManager.getContact(contactId);
					conversationGroup = messagingManager.getContactGroup(contact);
					if (contactName == null) {
						contactName = com.professor.zerion.android.util.DisplayNames
								.clean(contact.getAlias() != null
										? contact.getAlias()
										: contact.getAuthor().getName());
						updateCallActivity();
					}
				} catch (DbException e) {
				}
			});

			if (isIncoming) setCallState(CallState.RINGING);
			startForegroundWithPermissionCheck();

			if (!isIncoming) {
				initiateCall();
			} else {
				scheduleCallSetupTimeout(INCOMING_RING_TIMEOUT_MS);
				prepareEndpoint();
			}
		}

		return START_NOT_STICKY;
	}

	private boolean declinesThisCall(Intent intent) {
		if (contactId == null || callState == CallState.IDLE) return false;
		int cid = intent.getIntExtra(VoiceCallActivity.EXTRA_CONTACT_ID, -1);
		if (cid == -1) return true;
		return sameCall(contactId.getInt(), callId, cid,
				intent.getStringExtra(VoiceCallActivity.EXTRA_CALL_ID));
	}

	private void declineRingingCall(Intent intent, int startId) {
		int cid = intent.getIntExtra(VoiceCallActivity.EXTRA_CONTACT_ID, -1);
		if (cid != -1 && notifications != null) {
			notifications.declineRingingCall(new ContactId(cid),
					intent.getStringExtra(VoiceCallActivity.EXTRA_CALL_ID));
		}
		if (callState == CallState.IDLE) stopSelf(startId);
	}

	private void noteMissedCall() {
		if (isIncoming && callState == CallState.RINGING
				&& contactId != null && notifications != null) {
			notifications.showMissedCall(contactId, isVideoCall);
		}
	}

	private void startForegroundWithPermissionCheck() {
		Notification notification = createNotification();

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			boolean hasMicPermission = ContextCompat.checkSelfPermission(this,
					Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
			boolean hasCamPermission = ContextCompat.checkSelfPermission(this,
					Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;

			int serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
			if (hasMicPermission && hasCamPermission) {
				serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
						| ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
			} else if (hasMicPermission) {
				serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
			}

			startForeground(NOTIFICATION_ID, notification, serviceType);
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			startForeground(NOTIFICATION_ID, notification,
					ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
		} else {
			startForeground(NOTIFICATION_ID, notification);
		}
	}

	private void initiateCall() {
		answerTaken.set(false);
		setCallState(CallState.CONNECTING);
		connectedAtRealtime = 0L;
		lastMediaRealtime = 0;
		mainHandler.removeCallbacks(reconnectWatchdogRunnable);
		updateCallActivity();

		executorService.execute(() -> {
			try {
				SecretKey previous = voiceCallKey;
				voiceCallKey = voiceCallCrypto.generateVoiceCallKey();
				if (previous != null) previous.clear();

				localEphemeralSecret = voiceCallCrypto.generateEphemeralSecret();
				localAgreementKeyPair =
						voiceCallCrypto.generateCallAgreementKeyPair();

				sendCallOffer();

				setCallState(CallState.RINGING);
				updateCallActivity();

				scheduleCallSetupTimeout(ANSWER_WAIT_MS);

			} catch (Exception e) {
				failCall();
			}
		});
	}

	public void acceptCall() {
		if (callState != CallState.RINGING || !isIncoming) return;

		setCallState(CallState.CONNECTING);
		connectedAtRealtime = 0L;
		lastMediaRealtime = 0;
		mainHandler.removeCallbacks(reconnectWatchdogRunnable);
		scheduleCallSetupTimeout(ACCEPTED_SETUP_TIMEOUT_MS);
		updateCallActivity();
		updateNotification();

		executorService.execute(() -> {
			try {

				localEphemeralSecret = voiceCallCrypto.generateEphemeralSecret();
				if (remoteAgreementKey != null) {
					localAgreementKeyPair =
							voiceCallCrypto.generateCallAgreementKeyPair();
					agreementNegotiated = true;
				}

				if (!awaitPreparedEndpoint() && !createHiddenService()) return;

				sendCallAnswer();

				scheduleCallSetupTimeout(ACCEPTED_SETUP_TIMEOUT_MS);

			} catch (Exception e) {
				failCall();
			}
		});
	}

	public void declineCall() {
		if (!isIncoming) return;
		cancelCallSetupTimeout();

		executorService.execute(() -> {
			try {
				sendCallReject();
			} catch (Exception e) {
			}
			finishCall(false, true);
		});
	}

	public void hangUp() {
		endCall(true);
	}

	public void endCall() {
		endCall(false);
	}

	private void endCall(boolean hungUpByUser) {
		cancelCallSetupTimeout();
		cancelVideoSetupTimeout();
		synchronized (streamLock) {
			if (callState == CallState.DISCONNECTED) {
				return;
			}
			setCallState(CallState.DISCONNECTED);
			isRecording = false;
		}
		finishCall(true, true, hungUpByUser);
	}

	private void finishCall() {
		finishCall(true, true);
	}

	private void failCall() {
		setCallState(CallState.FAILED);
		updateCallActivity();
		finishCall(true, false);
	}

	private void finishCall(boolean notifyPeer, boolean updateUi) {
		finishCall(notifyPeer, updateUi, false);
	}

	private void finishCall(boolean notifyPeer, boolean updateUi,
			boolean hungUpByUser) {
		synchronized (streamLock) {
			if (isShuttingDown) {
				return;
			}
			isShuttingDown = true;
			isRecording = false;
		}
		if (notifications != null) notifications.callServiceStopped();
		cancelCallSetupTimeout();

		executorService.execute(() -> {
			if (notifyPeer) {
				try {
					sendMediaBye();
				} catch (Exception e) {
				}

				try {
					sendCallEnd(hungUpByUser);
				} catch (Exception e) {
				}
			}

			consentGate.onLocalRejectOrTimeout();
			try {
				stopVideoStreaming();
			} catch (Exception e) {
			}

			try {
				stopAudioStreaming();
			} catch (Exception e) {
			}

			zeroizeKeyMaterial();

			if (!endpointsClosed && callId != null) {
				endpointsClosed = true;
				try {
					connectionManager.closeEndpoint(callId);
				} catch (Exception e) {
				}
				try {
					Thread.sleep(500);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				try {
					connectionManager.closeEndpoint(callId + "-video");
				} catch (Exception e) {
				}
			}

			if (updateUi) updateCallActivity();
			stopSelf();
		});
	}

	private void prepareEndpoint() {
		CompletableFuture<Boolean> prepared = new CompletableFuture<>();
		preparedEndpoint = prepared;
		executorService.execute(() -> {
			boolean ready;
			try {
				ready = isIncoming && createEndpoint();
			} catch (IOException | RuntimeException e) {
				ready = false;
			}
			prepared.complete(ready);
		});
	}

	private boolean awaitPreparedEndpoint() {
		CompletableFuture<Boolean> prepared = preparedEndpoint;
		if (prepared == null) return false;
		try {
			return prepared.get(CONNECT_WAIT_MS, TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		} catch (Exception e) {
			return false;
		}
	}

	private boolean createEndpoint() throws IOException {
		SecretKey endpointKey = null;
		try {
			if (voiceCallKey == null) {
				throw new IOException("No voice call key available");
			}
			if (endpointsClosed) return false;
			endpointKey = liveKeyCopy();
			if (endpointKey == null) return false;

			boolean alice = !isIncoming;

			VoiceCallConnectionManager.EndpointInfo endpoint =
					connectionManager.createIncomingEndpoint(
							callId, endpointKey, alice,
							this::onEndpointConnection);
			if (!closeIfTornDown(callId)) return false;

			onionAddress = endpoint.onionAddress;
			onionPort = endpoint.port;
			return true;
		} finally {
			if (endpointKey != null) endpointKey.clear();
		}
	}

	private boolean createHiddenService() throws IOException {
		try {
			if (!isIncoming && voiceCallKey == null) {
				voiceCallKey = voiceCallCrypto.generateVoiceCallKey();
			}
			return createEndpoint();
		} catch (IOException e) {
			String errorMessage = "Failed to set up secure connection";
			if (e.getMessage() != null) {
				if (e.getMessage().contains("Tor plugin not available")) {
					errorMessage = "Tor network unavailable. Please check your connection.";
				} else if (e.getMessage().contains("No voice call key")) {
					errorMessage = "Security key missing. Please try again.";
				}
			}

			setCallState(CallState.FAILED);
			updateCallActivity();

			throw new IOException(errorMessage, e);
		}
	}

	private void onEndpointConnection(DuplexTransportConnection conn) {
		if (callState == CallState.CONNECTED
				&& consentGate.mayStartCapture(true, videoAllowedLocally())
				&& videoKeys == null && videoStreamManager == null) {
			if (remoteVideoNonce == null) {
				parkVideoConnection(conn);
				return;
			}
			startVideoOnAcceptedConnection(conn);
		} else if (callState == CallState.CONNECTED) {
			disposeConnection(conn);
		} else if (callState == CallState.CONNECTING ||
				(callState == CallState.RINGING && !isIncoming)) {
			if (!adoptConnection(conn)) return;
			cancelCallSetupTimeout();
			if (callStartTime == 0) callStartTime = System.currentTimeMillis();
			reconnectAttempts = 0;
			isReconnecting = false;
			updateCallActivity();
			startAudioStreaming();
			expireVideoAutoAcceptLater();
			autoStartVideoIfNeeded();
		} else {
			disposeConnection(conn);
		}
	}

	private void startVideoOnAcceptedConnection(
			DuplexTransportConnection conn) {
		synchronized (videoStartLock) {
			if (callState != CallState.CONNECTED || videoKeys != null
					|| videoStreamManager != null) {
				disposeConnection(conn);
				return;
			}
			videoTorConnection = conn;
			if (!deriveVideoEncryptionKeys()) {
				disposeConnection(conn);
				handleVideoSetupFailure();
				return;
			}
			if (!startVideoStreamingOnConnection()) return;
			cancelVideoSetupTimeout();
			videoEnabled = true;
		}
		updateNotification();
	}

	private void parkVideoConnection(DuplexTransportConnection conn) {
		DuplexTransportConnection previous;
		synchronized (parkedVideoLock) {
			previous = parkedVideoConnection;
			parkedVideoConnection = conn;
		}
		if (previous != null) disposeConnection(previous);
		cancelParkedVideoTimeout();
		Runnable expiry = () -> {
			parkedVideoTimeoutRunnable = null;
			synchronized (parkedVideoLock) {
				if (parkedVideoConnection != conn) return;
				parkedVideoConnection = null;
			}
			executorService.execute(() -> disposeConnection(conn));
			if (consentGate.isCaptureArmed() && !videoEnabled) {
				handleVideoSetupFailure();
			}
		};
		parkedVideoTimeoutRunnable = expiry;
		mainHandler.postDelayed(expiry, PARKED_VIDEO_WAIT_MS);
		if (remoteVideoNonce != null) {
			DuplexTransportConnection ready = takeParkedVideoConnection();
			if (ready != null) startVideoOnAcceptedConnection(ready);
		}
	}

	private void cancelParkedVideoTimeout() {
		Runnable r = parkedVideoTimeoutRunnable;
		if (r != null) {
			mainHandler.removeCallbacks(r);
			parkedVideoTimeoutRunnable = null;
		}
	}

	@Nullable
	private DuplexTransportConnection takeParkedVideoConnection() {
		DuplexTransportConnection conn;
		synchronized (parkedVideoLock) {
			conn = parkedVideoConnection;
			parkedVideoConnection = null;
		}
		cancelParkedVideoTimeout();
		return conn;
	}

	private void disposeParkedVideoConnection() {
		DuplexTransportConnection conn = takeParkedVideoConnection();
		if (conn != null) disposeConnection(conn);
	}

	@Nullable
	private SecretKey liveKeyCopy() {
		synchronized (streamLock) {
			SecretKey key = voiceCallKey;
			if (isShuttingDown || key == null) return null;
			return new SecretKey(key.getBytes().clone());
		}
	}

	private boolean closeIfTornDown(String endpointId) {
		synchronized (streamLock) {
			if (!isShuttingDown && !endpointsClosed) return true;
		}
		try {
			connectionManager.closeEndpoint(endpointId);
		} catch (Exception e) {
		}
		return false;
	}

	private static final java.util.regex.Pattern ONION_V3_PATTERN =
			java.util.regex.Pattern.compile("^[a-z2-7]{56}(\\.onion)?$");

	private void connectToRemoteOnion(String remoteOnion, int remotePort) {
		if (remoteOnion == null || !ONION_V3_PATTERN.matcher(
				remoteOnion.toLowerCase()).matches()) {
			failCall();
			return;
		}
		if (remotePort < 1 || remotePort > 65535) {
			failCall();
			return;
		}

		lastRemoteOnion = remoteOnion;
		lastRemotePort = remotePort;

		executorService.execute(() -> {
			try {
				if (voiceCallKey == null) {
					failCall();
					return;
				}

				boolean alice = !isIncoming;

				DuplexTransportConnection conn = connectionManager
						.connectToRemote(callId, remoteOnion, voiceCallKey,
								alice);

				if (conn == null) {
					throw new IOException("Failed to connect to remote peer");
				}
				if (!adoptConnection(conn)) return;

				cancelCallSetupTimeout();
				reconnectAttempts = 0;
				isReconnecting = false;
				if (callStartTime == 0) {
					callStartTime = System.currentTimeMillis();
				}
				updateCallActivity();
				startAudioStreaming();
				autoStartVideoIfNeeded();

			} catch (Exception e) {
				String errorMessage = "Failed to connect to contact";
				if (e.getMessage() != null) {
					if (e.getMessage().contains("No voice call key")) {
						errorMessage = "Security key missing. Please try again.";
					} else if (e.getMessage().contains("Tor plugin not available")) {
						errorMessage = "Tor network unavailable. Please check your connection.";
					} else if (e.getMessage().contains("timeout") || e.getMessage().contains("timed out")) {
						errorMessage = "Connection timeout. Contact may be offline.";
					}
				}
				failCall();
			}
		});
	}

	private boolean adoptConnection(DuplexTransportConnection conn) {
		synchronized (streamLock) {
			if (!isShuttingDown && (callState == CallState.CONNECTING
					|| callState == CallState.RINGING)) {
				torConnection = conn;
				setCallState(CallState.CONNECTED);
				if (connectedAtRealtime == 0L) {
					connectedAtRealtime = SystemClock.elapsedRealtime();
				}
				lastMediaRealtime = SystemClock.elapsedRealtime();
				reconnectAttempts = 0;
				mainHandler.removeCallbacks(reconnectWatchdogRunnable);
				mainHandler.postDelayed(reconnectWatchdogRunnable,
						RECONNECT_TOTAL_DEADLINE_MS);
				return true;
			}
		}
		disposeConnection(conn);
		return false;
	}

	private synchronized void deriveAudioEncryptionKeys() {
		if (voiceCallKey == null) {
			throw new IllegalStateException("No voice call key available");
		}

		boolean alice = !isIncoming;

		if (agreementNegotiated) {
			if (audioKeys != null) return;
			if (localEphemeralSecret == null || remoteEphemeralSecret == null) {
				throw new IllegalStateException("contributions missing");
			}
			audioKeys = voiceCallCrypto.deriveEphemeralAudioKeys(callSecret(),
					localEphemeralSecret, remoteEphemeralSecret, alice);
			Arrays.fill(localEphemeralSecret, (byte) 0);
			Arrays.fill(remoteEphemeralSecret, (byte) 0);
			localEphemeralSecret = null;
			remoteEphemeralSecret = null;
			return;
		}

		VoiceCallCrypto.AudioKeys previous = audioKeys;
		if (localEphemeralSecret != null && remoteEphemeralSecret != null) {
			audioKeys = voiceCallCrypto.deriveEphemeralAudioKeys(
					voiceCallKey, localEphemeralSecret,
					remoteEphemeralSecret, alice);
			Arrays.fill(localEphemeralSecret, (byte) 0);
			Arrays.fill(remoteEphemeralSecret, (byte) 0);
			localEphemeralSecret = null;
			remoteEphemeralSecret = null;
		} else {
			audioKeys = voiceCallCrypto.deriveAudioKeys(voiceCallKey, alice);
		}
		if (previous != null) previous.destroy();
	}

	private synchronized SecretKey callSecret() {
		SecretKey secret = callSecret;
		if (secret != null) return secret;
		KeyPair ours = localAgreementKeyPair;
		byte[] theirs = remoteAgreementKey;
		SecretKey key = voiceCallKey;
		if (ours == null || theirs == null || key == null) {
			throw new IllegalStateException("agreement incomplete");
		}
		try {
			secret = voiceCallCrypto.deriveCallSecret(key, ours, theirs,
					!isIncoming, callId);
		} catch (java.security.GeneralSecurityException e) {
			throw new IllegalStateException(e);
		} finally {
			wipeAgreementKeyPair();
		}
		callSecret = secret;
		return secret;
	}

	private synchronized void wipeAgreementKeyPair() {
		KeyPair ours = localAgreementKeyPair;
		if (ours != null) {
			Arrays.fill(ours.getPrivate().getEncoded(), (byte) 0);
		}
		localAgreementKeyPair = null;
	}

	private void startAudioStreaming() {
		synchronized (streamLock) {
			if (isRecording || isShuttingDown) {
				return;
			}
		}

		try {
			deriveAudioEncryptionKeys();
		} catch (RuntimeException e) {
			failCall();
			return;
		}

		final int generation;
		synchronized (streamLock) {
			if (isShuttingDown) {
				return;
			}
			isRecording = true;
			generation = streamGeneration.incrementAndGet();
		}

		audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
		audioManager.setSpeakerphoneOn(false);
		isSpeakerOn = false;

		AudioTrack track = new AudioTrack.Builder()
				.setAudioAttributes(new AudioAttributes.Builder()
						.setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
						.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
						.build())
				.setAudioFormat(new AudioFormat.Builder()
						.setEncoding(AUDIO_FORMAT)
						.setSampleRate(SAMPLE_RATE)
						.setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
						.build())
				.setBufferSizeInBytes(BUFFER_SIZE * 4)
				.build();

		if (track.getState() != AudioTrack.STATE_INITIALIZED) {
			track.release();
			stopAudioStreaming();
			return;
		}

		AudioRecord record = new AudioRecord(
				MediaRecorder.AudioSource.VOICE_COMMUNICATION,
				SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT,
				BUFFER_SIZE * 2);

		if (record.getState() != AudioRecord.STATE_INITIALIZED) {
			record.release();
			track.release();
			stopAudioStreaming();
			return;
		}

		boolean started = false;
		synchronized (streamLock) {
			if (!isShuttingDown && generation == streamGeneration.get()) {
				audioTrack = track;
				audioRecord = record;
				enableAudioProcessing(record.getAudioSessionId());
				record.startRecording();
				track.play();
				if (proximityWakeLock != null
						&& !proximityWakeLock.isHeld()) {
					proximityWakeLock.acquire();
				}
				started = true;
			}
		}
		if (!started) {
			record.release();
			track.release();
			if (isShuttingDown) {
				audioManager.setMode(AudioManager.MODE_NORMAL);
			}
			return;
		}

		if (USE_OPUS_CODEC) {
			try {
				opusEncoder = new OpusEncoder(SAMPLE_RATE, 1, OPUS_BITRATE);

				opusDecoder = new OpusDecoder(SAMPLE_RATE, 1);
			} catch (Exception e) {
				opusEncoder = null;
				opusDecoder = null;
			}
		}

		networkMetrics.reset();
		if (USE_OPUS_CODEC && opusEncoder != null) {
			networkMetrics.setCodecInfo("Opus", OPUS_BITRATE / 1000);
		} else {
			networkMetrics.setCodecInfo("PCM", 256);
		}

		jitterBuffer.reset();

		startHeartbeat(generation);
		startPlayoutThread(generation);

		final int MAX_ENCRYPTED_FRAME_SIZE = (BUFFER_SIZE * 8) + 64;

		executorService.execute(() -> {
			final int frameSize;
			if (USE_OPUS_CODEC && opusEncoder != null) {
				frameSize = (SAMPLE_RATE / 1000) * OPUS_FRAME_DURATION_MS * 2;
			} else {
				frameSize = (SAMPLE_RATE / 1000) * OPUS_FRAME_DURATION_MS * 2;
			}

			byte[] readBuffer = new byte[frameSize];
			int readOffset = 0;

			try {
				OutputStream outputStream = null;
				for (int retry = 0; retry < 50; retry++) {
					DuplexTransportConnection conn = torConnection;
					if (conn != null) {
						outputStream = conn.getWriter().getOutputStream();
						break;
					}
					try {
						Thread.sleep(100);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted while waiting for connection");
					}
				}

				if (outputStream == null) {
					throw new IOException("No connection available after 5 second wait");
				}

				DataOutputStream dataOut = new DataOutputStream(
					new BufferedOutputStream(outputStream, frameSize * 2));

				CallAudioWire.writePreamble(dataOut);

				AudioRecord recorder = audioRecord;
				if (recorder == null) {
					throw new IOException("AudioRecord not initialized");
				}

				while (streaming(generation) && torConnection != null) {
					int read = recorder.read(readBuffer, readOffset, frameSize - readOffset);
					if (read < 0) {
						if (streaming(generation)) handleConnectionError(generation);
						break;
					}

					if (read > 0) {
						readOffset += read;

						if (readOffset >= frameSize) {
							byte[] audioData;

							if (isMuted) {
								audioData = new byte[frameSize];
								Arrays.fill(audioData, (byte) 0);
							} else {
								audioData = Arrays.copyOf(readBuffer, frameSize);
							}

							byte[] encodedAudio;
							if (USE_OPUS_CODEC && opusEncoder != null) {
								try {
									ByteBuffer pcmBuffer = ByteBuffer.wrap(audioData);
									int sampleCount = audioData.length / 2;
									encodedAudio = opusEncoder.encode(pcmBuffer, sampleCount);
									if (encodedAudio.length == 0) {
										readOffset = 0;
										continue;
									}
								} catch (Exception e) {
									readOffset = 0;
									continue;
								}
							} else {
								encodedAudio = audioData;
							}
							VoiceCallCrypto.AudioKeys keys = audioKeys;
							if (keys == null || keys.txKey == null) {
								readOffset = 0;
								continue;
							}
							long sequence = sendSequenceNumber.getAndIncrement();
							byte[] encryptedAudio = agreementNegotiated
									? voiceCallCrypto.encryptAudioFrame(
											encodedAudio, keys.txKey,
											voiceCallCrypto
													.audioFrameAssociatedData(
															!isIncoming, sequence))
									: voiceCallCrypto.encryptAudioFrame(
											encodedAudio, keys.txKey);

							long checksum = CallAudioWire.checksum(encryptedAudio);

							synchronized (mediaWriteLock) {
								CallAudioWire.writeFrame(dataOut, sequence,
										checksum, encryptedAudio);
							}

							totalBytesSent += encryptedAudio.length
									+ CallAudioWire.FRAME_HEADER_BYTES;
							totalFramesSent++;
							networkMetrics.recordPacketSent();

							readOffset = 0;
						}
					}
				}
			} catch (IOException e) {
				handleConnectionError(generation);
			} catch (Exception e) {
				if (!isShuttingDown) {
					handleConnectionError(generation);
				}
			}
		});

		executorService.execute(() -> {
			try {
				InputStream inputStream = null;
				for (int retry = 0; retry < 50; retry++) {
					DuplexTransportConnection conn = torConnection;
					if (conn != null) {
						inputStream = conn.getReader().getInputStream();
						break;
					}
					try {
						Thread.sleep(100);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted while waiting for connection");
					}
				}

				if (inputStream == null) {
					throw new IOException("No connection available after 5 second wait");
				}

				DataInputStream dataIn = new DataInputStream(
					new BufferedInputStream(inputStream, MAX_ENCRYPTED_FRAME_SIZE * 3));

				try {
					int syncMarker = dataIn.readInt();
				} catch (IOException e) {
					if (!isShuttingDown) {
						handleConnectionError(generation);
					}
					return;
				}

				int corruptedFrames = 0;
				int receivedFrames = 0;
				long lastSequence = -1;
				long lastReceiveTime = System.currentTimeMillis();
				final int READ_TIMEOUT_MS = 30000;

				while (streaming(generation) && torConnection != null) {
					try {
						if (System.currentTimeMillis() - lastReceiveTime > READ_TIMEOUT_MS) {
							if (!isShuttingDown && callState == CallState.CONNECTED) {
								handleConnectionError(generation);
							}
							break;
						}

						int encFrameSize = dataIn.readInt();

						if (encFrameSize == CallAudioWire.READY_MARKER) {
							lastReceiveTime = System.currentTimeMillis();
							lastMediaRealtime = SystemClock.elapsedRealtime();
							continue;
						} else if (encFrameSize == CallAudioWire.HEARTBEAT_MARKER) {
							lastReceiveTime = System.currentTimeMillis();
							lastMediaRealtime = SystemClock.elapsedRealtime();
							continue;
						} else if (encFrameSize == CallAudioWire.BYE_MARKER) {
							mainHandler.post(() -> endCall());
							return;
						} else if (encFrameSize < 0) {
							continue;
						}

						CallAudioWire.FrameHeader header =
								CallAudioWire.readFrameHeader(dataIn);
						long sequence = header.sequence;
						long receivedChecksum = header.checksum;

						long now = System.currentTimeMillis();
						if (lastReceiveTime > 0) {
							long interArrival = now - lastReceiveTime;
							long excess = interArrival - OPUS_FRAME_DURATION_MS;
							if (excess > 0 && excess < 5000) {
								networkMetrics.recordLatency(excess);
							}
						}
						lastReceiveTime = now;

						if (encFrameSize > MAX_ENCRYPTED_FRAME_SIZE) {
							if (CallAudioWire.skipPayload(dataIn, encFrameSize)) {
								networkMetrics.recordCorruptedPacket();
								continue;
							}
							if (!isShuttingDown && callState == CallState.CONNECTED) {
								handleConnectionError(generation);
							}
							break;
						}

						byte[] encryptedFrame = new byte[encFrameSize];
						dataIn.readFully(encryptedFrame);
						receivedFrames++;
						lastMediaRealtime = SystemClock.elapsedRealtime();

						totalBytesReceived += encFrameSize
								+ CallAudioWire.FRAME_HEADER_BYTES;
						totalFramesReceived++;
						networkMetrics.recordPacketReceived(sequence);

						long calculatedChecksum =
								CallAudioWire.checksum(encryptedFrame);

						if (calculatedChecksum != receivedChecksum) {
							corruptedFrames++;
							networkMetrics.recordCorruptedPacket();
							continue;
						}

						VoiceCallCrypto.AudioKeys keys = audioKeys;
						if (keys == null || keys.rxKey == null) {
							continue;
						}

						byte[] encodedAudio;
						try {
							encodedAudio = agreementNegotiated
									? voiceCallCrypto.decryptAudioFrame(
											encryptedFrame, keys.rxKey,
											voiceCallCrypto
													.audioFrameAssociatedData(
															isIncoming, sequence))
									: voiceCallCrypto.decryptAudioFrame(
											encryptedFrame, keys.rxKey);
						} catch (RuntimeException e) {
							corruptedFrames++;
							networkMetrics.recordCorruptedPacket();
							continue;
						}

						byte[] decoded;
						if (USE_OPUS_CODEC && opusDecoder != null) {
							try {
								decoded = opusDecoder.decode(encodedAudio);
							} catch (Exception e) {
								corruptedFrames++;
								networkMetrics.recordCorruptedPacket();
								continue;
							}
						} else {
							decoded = encodedAudio;
						}

						if (agreementNegotiated && !replayGuard.admit(sequence)) {
							networkMetrics.recordCorruptedPacket();
							continue;
						}
						if (lastSequence >= 0) {
							if (sequence <= lastSequence) {
								networkMetrics.recordCorruptedPacket();
								continue;
							}
							if (sequence > lastSequence + 1) {
								long lostFrames = sequence - lastSequence - 1;
								totalPacketLoss += lostFrames;
							}
						}
						lastSequence = sequence;

						if (decoded.length == 0) {
							continue;
						}

						jitterBuffer.write(decoded);

					} catch (IOException e) {
						if (!isShuttingDown && callState == CallState.CONNECTED) {
							handleConnectionError(generation);
						}
						break;
					}
				}
			} catch (EOFException | SocketException e) {
				if (!isShuttingDown && callState == CallState.CONNECTED) {
					handleConnectionError(generation);
				}
			} catch (IOException e) {
				if (callState == CallState.CONNECTED) {
					handleConnectionError(generation);
				}
			} catch (Exception e) {
				if (!isShuttingDown && callState == CallState.CONNECTED) {
					handleConnectionError(generation);
				}
			}
		});
	}

	private void enableAudioProcessing(int audioSessionId) {
		if (AcousticEchoCanceler.isAvailable()) {
			echoCanceler = AcousticEchoCanceler.create(audioSessionId);
			if (echoCanceler != null) {
				echoCanceler.setEnabled(true);
			}
		}
		if (NoiseSuppressor.isAvailable()) {
			noiseSuppressor = NoiseSuppressor.create(audioSessionId);
			if (noiseSuppressor != null) {
				noiseSuppressor.setEnabled(true);
			}
		}
		if (AutomaticGainControl.isAvailable()) {
			gainControl = AutomaticGainControl.create(audioSessionId);
			if (gainControl != null) {
				gainControl.setEnabled(true);
			}
		}
	}

	private void releaseAudioProcessing() {
		if (echoCanceler != null) {
			echoCanceler.setEnabled(false);
			echoCanceler.release();
			echoCanceler = null;
		}
		if (noiseSuppressor != null) {
			noiseSuppressor.setEnabled(false);
			noiseSuppressor.release();
			noiseSuppressor = null;
		}
		if (gainControl != null) {
			gainControl.setEnabled(false);
			gainControl.release();
			gainControl = null;
		}
	}

	private void startHeartbeat(int generation) {
		executorService.execute(() -> {
			try {
				while (streaming(generation) && torConnection != null) {
					Thread.sleep(10000);
					String id = callId;
					if (id != null && streaming(generation)) {
						connectionManager.keepEndpoint(id);
						connectionManager.keepEndpoint(id + "-video");
					}

					if (torConnection != null) {
						try {
							synchronized (mediaWriteLock) {
								CallAudioWire.writeMarker(
										torConnection.getWriter().getOutputStream(),
										CallAudioWire.HEARTBEAT_MARKER);
							}
						} catch (IOException e) {
						}
					}
				}
			} catch (Exception e) {
			}
		});
	}

	private void startPlayoutThread(int generation) {
		executorService.execute(() -> {
			final int PCM_FRAME = (SAMPLE_RATE / 1000) * OPUS_FRAME_DURATION_MS * 2;
			final byte[] playBuffer = new byte[PCM_FRAME];

			while (streaming(generation)) {
				if (!jitterBuffer.started()) {
					try { Thread.sleep(5); } catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						return;
					}
					continue;
				}

				boolean hasFrame = jitterBuffer.read(playBuffer);

				if (hasFrame) {
					AudioTrack track = audioTrack;
					if (track != null) {
						try {
							int written = track.write(playBuffer, 0, PCM_FRAME);
							if (written < 0) {
								networkMetrics.recordWriteError();
							}
						} catch (IllegalStateException e) {
							break;
						}
					}
				} else {
					networkMetrics.recordUnderrun();
					try { Thread.sleep(5); } catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						return;
					}
				}
			}
		});
	}

	private void scheduleCallSetupTimeout(long timeoutMs) {
		cancelCallSetupTimeout();
		callSetupTimeoutRunnable = () -> {
			noteMissedCall();
			if (callState == CallState.RINGING ||
					callState == CallState.CONNECTING) {
				handleSetupTimeout();
			}
		};
		mainHandler.postDelayed(callSetupTimeoutRunnable, timeoutMs);
	}

	private void handleSetupTimeout() {
		boolean unanswered = callState == CallState.RINGING;
		if (unanswered && isIncoming) {
			handleSetupFailure(getString(R.string.voice_call_reason_timeout));
			return;
		}
		int reason = unanswered ? R.string.voice_call_reason_no_answer
				: R.string.voice_call_reason_could_not_connect;
		VoiceCallActivity screen = callActivity;
		if ((screen == null || !screen.isCallScreenVisible())
				&& contactId != null && notifications != null) {
			notifications.showCallFailed(contactId, isVideoCall, reason);
		}
		handleSetupFailure(getString(reason));
	}

	private void handleSetupFailure(String reason) {
		if (callState == CallState.DISCONNECTED ||
				callState == CallState.CONNECTED) {
			return;
		}
		setCallState(CallState.FAILED);
		executorService.execute(() -> {
			try {
				if (!endpointsClosed && callId != null) {
					endpointsClosed = true;
					connectionManager.closeEndpoint(callId);
					connectionManager.closeEndpoint(callId + "-video");
				}
			} catch (Exception ignored) {
			}
			synchronized (torConnectionLock) {
				if (torConnection != null) {
					try {
						torConnection.getReader().dispose(true, true);
					} catch (Exception ignored) {
					}
					try {
						torConnection.getWriter().dispose(true);
					} catch (Exception ignored) {
					}
					torConnection = null;
				}
			}
			synchronized (streamLock) {
				if (isRecording) {
					isRecording = false;
				}
			}
		});
		mainHandler.post(() -> {
			VoiceCallActivity bound = callActivity;
			if (bound != null) {
				bound.onCallFailed(reason);
			}
		});
		finishCall(true, false);
	}

	private void cancelCallSetupTimeout() {
		if (callSetupTimeoutRunnable != null) {
			mainHandler.removeCallbacks(callSetupTimeoutRunnable);
			callSetupTimeoutRunnable = null;
		}
	}

	private boolean streaming(int generation) {
		return !isShuttingDown && isRecording
				&& streamGeneration.get() == generation;
	}

	private void onReconnectDeadlineReached() {
		if (isShuttingDown) return;
		if (callState != CallState.CONNECTING
				&& callState != CallState.CONNECTED) {
			return;
		}
		long base = lastMediaRealtime;
		if (base == 0) {
			mainHandler.postDelayed(reconnectWatchdogRunnable,
					RECONNECT_TOTAL_DEADLINE_MS);
			return;
		}
		long idle = SystemClock.elapsedRealtime() - base;
		if (idle >= RECONNECT_TOTAL_DEADLINE_MS) {
			endCall();
			return;
		}
		mainHandler.postDelayed(reconnectWatchdogRunnable,
				RECONNECT_TOTAL_DEADLINE_MS - idle);
	}

	private void handleConnectionError() {
		handleConnectionError(streamGeneration.get());
	}

	private void handleConnectionError(int generation) {
		if (generation != streamGeneration.get()) return;
		if (callState != CallState.CONNECTED && callState != CallState.CONNECTING) {
			return;
		}

		final SecretKey reconnectKey;
		boolean armWatchdog = false;
		synchronized (this) {
			if (isReconnecting) return;
			long base = lastMediaRealtime;
			long idle;
			if (base == 0) {
				lastMediaRealtime = SystemClock.elapsedRealtime();
				idle = 0;
				armWatchdog = true;
			} else {
				idle = SystemClock.elapsedRealtime() - base;
			}
			if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS
					|| idle >= RECONNECT_TOTAL_DEADLINE_MS) {
				reconnectKey = null;
			} else {
				reconnectKey = voiceCallKey;
			}
			if (reconnectKey != null) {
				isReconnecting = true;
				reconnectAttempts++;
			}
		}
		if (armWatchdog) {
			mainHandler.postDelayed(reconnectWatchdogRunnable,
					RECONNECT_TOTAL_DEADLINE_MS);
		}
		if (reconnectKey != null) {
			sendSequenceNumber.addAndGet(1000);
			setCallState(CallState.CONNECTING);
			updateCallActivity();

			isRecording = false;
			streamGeneration.incrementAndGet();
			cleanupStreamsForReconnect();

			long delay = reconnectAttempts * 2000L;
			executorService.execute(() -> {
				try {
					Thread.sleep(delay);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				}

				if (callState != CallState.CONNECTING) return;
				if (voiceCallKey == null) {
					isReconnecting = false;
					return;
				}

				try {
					boolean alice = !isIncoming;

					DuplexTransportConnection redialed = null;
					if (lastRemoteOnion != null) {
						redialed = connectionManager.connectToRemote(
								callId, lastRemoteOnion, reconnectKey, alice);
					} else if (onionAddress != null) {
						SecretKey endpointKey = liveKeyCopy();
						if (endpointKey == null) {
							isReconnecting = false;
							return;
						}
						try {
							connectionManager.createIncomingEndpoint(
									callId, endpointKey, alice,
									this::onEndpointConnection);
						} finally {
							endpointKey.clear();
						}
						isReconnecting = false;
						if (!closeIfTornDown(callId)) return;
						final int waitGeneration = streamGeneration.get();
						mainHandler.postDelayed(() -> {
							if (callState == CallState.CONNECTING
									&& waitGeneration == streamGeneration.get()) {
								handleConnectionError(waitGeneration);
							}
						}, RECONNECT_WAIT_MS);
						return;
					} else {
						throw new IOException("No reconnection target");
					}

					if (redialed != null) {
						if (!adoptConnection(redialed)) {
							isReconnecting = false;
							return;
						}
						reconnectAttempts = 0;
						isReconnecting = false;
						updateCallActivity();
						startAudioStreaming();
						autoStartVideoIfNeeded();
					} else {
						isReconnecting = false;
						handleConnectionError();
					}
				} catch (Exception e) {
					isReconnecting = false;
					handleConnectionError();
				}
			});
		} else {
			setCallState(CallState.DISCONNECTED);
			updateCallActivity();
			cancelCallSetupTimeout();
			cancelVideoSetupTimeout();
			finishCall();
		}
	}

	private void releaseAudioDevices() {
		releaseAudioProcessing();
		synchronized (streamLock) {
			if (audioRecord != null) {
				try {
					if (audioRecord.getRecordingState()
							== AudioRecord.RECORDSTATE_RECORDING) {
						audioRecord.stop();
					}
					audioRecord.release();
				} catch (Exception ignored) {
				} finally {
					audioRecord = null;
				}
			}
			if (audioTrack != null) {
				try {
					if (audioTrack.getPlayState()
							== AudioTrack.PLAYSTATE_PLAYING) {
						audioTrack.stop();
					}
					audioTrack.release();
				} catch (Exception ignored) {
				} finally {
					audioTrack = null;
				}
			}
			if (opusEncoder != null) {
				try {
					opusEncoder.release();
				} catch (Exception ignored) {
				}
				opusEncoder = null;
			}
			if (opusDecoder != null) {
				try {
					opusDecoder.release();
				} catch (Exception ignored) {
				}
				opusDecoder = null;
			}
		}
	}

	private void cleanupStreamsForReconnect() {
		synchronized (streamLock) {
			if (torConnection != null) {
				try {
					torConnection.getReader().dispose(false, true);
					torConnection.getWriter().dispose(false);
				} catch (Exception e) {
				}
				torConnection = null;
			}
		}
		releaseAudioDevices();
	}

	private void zeroizeKeyMaterial() {
		if (voiceCallKey != null) {
			voiceCallKey.clear();
			voiceCallKey = null;
		}
		if (audioKeys != null) {
			audioKeys.txKey.clear();
			audioKeys.rxKey.clear();
			audioKeys = null;
		}
		if (localEphemeralSecret != null) {
			Arrays.fill(localEphemeralSecret, (byte) 0);
			localEphemeralSecret = null;
		}
		if (remoteEphemeralSecret != null) {
			Arrays.fill(remoteEphemeralSecret, (byte) 0);
			remoteEphemeralSecret = null;
		}
		wipeAgreementKeyPair();
		remoteAgreementKey = null;
		synchronized (this) {
			if (callSecret != null) {
				callSecret.clear();
				callSecret = null;
			}
		}
		zeroizeVideoKeys();
		jitterBuffer.wipe();
		contactName = null;
	}

	private void stopAudioStreaming() {
		audioManager.setMode(AudioManager.MODE_NORMAL);
		if (proximityWakeLock != null && proximityWakeLock.isHeld()) {
			proximityWakeLock.release();
		}

		releaseAudioProcessing();

		synchronized (streamLock) {
			isRecording = false;
			streamGeneration.incrementAndGet();

			if (audioRecord != null) {
				try {
					if (audioRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
						audioRecord.stop();
					}
					audioRecord.release();
				} catch (IllegalStateException e) {
				} catch (Exception e) {
				} finally {
					audioRecord = null;
				}
			}

			if (audioTrack != null) {
				try {
					if (audioTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
						audioTrack.stop();
					}
					audioTrack.release();
				} catch (IllegalStateException e) {
				} catch (Exception e) {
				} finally {
					audioTrack = null;
				}
			}

			if (opusEncoder != null) {
				try {
					opusEncoder.release();
				} catch (Exception e) {
				} finally {
					opusEncoder = null;
				}
			}

			if (opusDecoder != null) {
				try {
					opusDecoder.release();
				} catch (Exception e) {
				} finally {
					opusDecoder = null;
				}
			}


			torConnection = null;

		}
	}

	private void sendCallOffer() throws DbException {
		String encodedKey = voiceCallCrypto.encodeVoiceCallKey(voiceCallKey);
		KeyPair agreement = localAgreementKeyPair;
		byte[] agreementKey = agreement == null ? null
				: voiceCallCrypto.encodeCallAgreementPublicKey(agreement);
		sendVoiceSignal(VoiceSignalType.CALL_OFFER,
				CallSignalPayloads.formatOffer(encodedKey,
						localEphemeralSecret, agreementKey, isVideoCall),
				true);
	}

	private void sendCallAnswer() throws DbException {
		KeyPair agreement = agreementNegotiated ? localAgreementKeyPair : null;
		byte[] agreementKey = agreement == null ? null
				: voiceCallCrypto.encodeCallAgreementPublicKey(agreement);
		sendVoiceSignal(VoiceSignalType.CALL_ANSWER,
				CallSignalPayloads.formatAnswer(onionAddress, onionPort,
						localEphemeralSecret, agreementKey), true);
	}

	private boolean settleAgreement(CallSignalPayloads.Answer answer) {
		if (answer.agreementKey == null || localAgreementKeyPair == null) {
			wipeAgreementKeyPair();
			agreementNegotiated = false;
			return true;
		}
		SecretKey key = liveKeyCopy();
		if (key == null) return false;
		try {
			String expected = connectionManager.expectedPeerOnion(callId, key,
					true);
			String onion = answer.onion.toLowerCase(java.util.Locale.US);
			if (onion.endsWith(".onion")) {
				onion = onion.substring(0, onion.length() - 6);
			}
			if (!expected.equals(onion)) return false;
		} finally {
			key.clear();
		}
		remoteAgreementKey = answer.agreementKey;
		agreementNegotiated = true;
		return true;
	}

	private void sendCallReject() throws DbException {
		sendVoiceSignal(VoiceSignalType.CALL_REJECT, null, true);
	}

	private void sendCallEnd(boolean hungUpByUser) throws DbException {
		Long durationMs = null;
		if (callStartTime > 0) {
			durationMs = System.currentTimeMillis() - callStartTime;
		}
		sendVoiceSignalWithDuration(VoiceSignalType.CALL_END, null, durationMs,
				hungUpByUser);
	}

	private void sendMediaBye() {
		DuplexTransportConnection conn = torConnection;
		if (conn == null) {
			return;
		}
		try {
			synchronized (mediaWriteLock) {
				CallAudioWire.writeMarker(conn.getWriter().getOutputStream(),
						CallAudioWire.BYE_MARKER);
			}
		} catch (IOException e) {
		}
	}

	private void sendVoiceSignal(VoiceSignalType signalType, String payload,
			boolean userAction) {
		sendVoiceSignalWithDuration(signalType, payload, null, userAction);
	}

	private void sendVoiceSignalWithDuration(VoiceSignalType signalType,
			String payload, Long durationMs, boolean userAction) {
		dbExecutor.execute(() -> {
			try {
				int retries = 10;
				while (conversationGroup == null && retries > 0) {
					try {
						Thread.sleep(100);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						handleSignalingFailure();
						return;
					}
					retries--;
				}

				if (conversationGroup == null) {
					handleSignalingFailure();
					return;
				}

				GroupId groupId = conversationGroup.getId();
				long timestamp = System.currentTimeMillis();

				org.zerionproject.app.api.messaging.VoiceSignal signal;
				switch (signalType) {
					case CALL_OFFER:
						signal = voiceSignalFactory.createCallOffer(
								groupId, timestamp, callId, payload);
						break;
					case CALL_ANSWER:
						signal = voiceSignalFactory.createCallAnswer(
								groupId, timestamp, callId, payload);
						break;
					case CALL_REJECT:
						signal = voiceSignalFactory.createCallReject(
								groupId, timestamp, callId, payload);
						break;
					case CALL_END:
						signal = voiceSignalFactory.createCallEnd(
								groupId, timestamp, callId, durationMs);
						break;
					case ICE_CANDIDATE:
						signal = voiceSignalFactory.createIceCandidate(
								groupId, timestamp, callId, payload);
						break;
					case CALL_BUSY:
						signal = voiceSignalFactory.createCallBusy(
								groupId, timestamp, callId);
						break;
					case VIDEO_OFFER:
						signal = voiceSignalFactory.createVideoOffer(
								groupId, timestamp, callId, payload);
						break;
					case VIDEO_ACCEPT:
						signal = voiceSignalFactory.createVideoAccept(
								groupId, timestamp, callId, payload);
						break;
					case VIDEO_REJECT:
						signal = voiceSignalFactory.createVideoReject(
								groupId, timestamp, callId);
						break;
					case VIDEO_END:
						signal = voiceSignalFactory.createVideoEnd(
								groupId, timestamp, callId);
						break;
					default:
						handleSignalingFailure();
						return;
				}

				messagingManager.addLocalVoiceSignal(signal, userAction);
			} catch (Exception e) {
				handleSignalingFailure();
			}
		});
	}

	private void handleSignalingFailure() {
		mainHandler.post(() -> {
			if (callState == CallState.CONNECTING || callState == CallState.RINGING) {
				if (callActivity != null) {
					callActivity.onCallFailed(
							getString(R.string.voice_call_reason_setup_failed));
				}
				failCall();
			}
		});
	}

	private void updateCallActivity() {
		final CallState snapshot = callState;
		mainHandler.post(() -> {
			VoiceCallActivity bound = callActivity;
			if (bound != null) {
				bound.onCallStateChanged(snapshot);
			}
		});
	}

	public void setCallActivity(VoiceCallActivity activity) {
		this.callActivity = activity;
	}

	@Nullable
	public String getContactName() {
		return contactName;
	}

	public boolean isCallFor(int contact, @Nullable String call) {
		ContactId current = contactId;
		if (current == null) return true;
		return sameCall(current.getInt(), callId, contact, call);
	}

	static boolean sameCall(int contactA, @Nullable String callA,
			int contactB, @Nullable String callB) {
		if (contactA != contactB) return false;
		return callA == null || callB == null || callA.equals(callB);
	}

	public void clearCallActivity() {
		this.callActivity = null;
	}

	public CallState getCallState() {
		return callState;
	}

	public long getConnectedAtRealtime() {
		return connectedAtRealtime;
	}

	public void setMuted(boolean muted) {
		this.isMuted = muted;
	}

	@SuppressWarnings("deprecation")
	public void setSpeakerphoneOn(boolean speakerOn) {
		this.isSpeakerOn = speakerOn;
		if (audioManager == null) return;
		if (audioManager.getMode() != AudioManager.MODE_IN_COMMUNICATION) {
			audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
		}
		if (android.os.Build.VERSION.SDK_INT >= 31) {
			if (speakerOn) {
				android.media.AudioDeviceInfo speaker = null;
				for (android.media.AudioDeviceInfo device :
						audioManager.getAvailableCommunicationDevices()) {
					if (device.getType() ==
							android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
						speaker = device;
						break;
					}
				}
				boolean ok = speaker != null
						&& audioManager.setCommunicationDevice(speaker);
				if (!ok) {
					audioManager.setSpeakerphoneOn(true);
				}
			} else {
				audioManager.clearCommunicationDevice();
				audioManager.setSpeakerphoneOn(false);
			}
		} else {
			audioManager.setSpeakerphoneOn(speakerOn);
		}
	}

	public boolean isSpeakerphoneOn() {
		return isSpeakerOn;
	}

	public NetworkMetrics getNetworkMetrics() {
		return networkMetrics;
	}

	private void launchCallActivity() {
		CallIntents.launchCallActivity(this, contactId.getInt(), isIncoming, callId);
	}

	private Notification createNotification() {
		return callNotification.build(contactId, isIncoming, callId, callState,
				videoEnabled || consentGate.isCaptureArmed() || isVideoCall);
	}

	private void updateNotification() {
		NotificationManager nm = getSystemService(NotificationManager.class);
		if (nm != null) {
			nm.notify(NOTIFICATION_ID, createNotification());
		}
	}

	@Override
	public IBinder onBind(Intent intent) {
		return binder;
	}

	@Override
	public void onDestroy() {
		CallInProgress.set(false);
		super.onDestroy();
		if (notifications != null) notifications.callServiceStopped();
		if (torWakePolicy != null) torWakePolicy.setCallInProgress(false);
		synchronized (streamLock) {
			isShuttingDown = true;
		}
		cancelCallSetupTimeout();

		if (eventBus != null) {
			eventBus.removeListener(this);
		}

		if (mainHandler != null) {
			mainHandler.removeCallbacksAndMessages(null);
		}

		consentGate.onLocalRejectOrTimeout();
		try { stopVideoStreaming(); } catch (Exception ignored) {}

		stopAudioStreaming();

		if (!endpointsClosed && callId != null && connectionManager != null) {
			endpointsClosed = true;
			try {
				connectionManager.closeEndpoint(callId);
			} catch (Exception ignored) {}
			try {
				connectionManager.closeEndpoint(callId + "-video");
			} catch (Exception ignored) {}
		}

		if (proximityWakeLock != null && proximityWakeLock.isHeld()) {
			proximityWakeLock.release();
		}
		zeroizeKeyMaterial();
		if (heldContactId != -1) {
			VoiceCallKeyHolder.clearFor(heldContactId, heldCallId);
		}

		executorService.shutdown();
		try {
			if (!executorService.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
				executorService.shutdownNow();
				if (!executorService.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS)) {
				}
			}
		} catch (InterruptedException e) {
			executorService.shutdownNow();
			Thread.currentThread().interrupt();
		}
		replayDeferredStarts();
	}

	private void replayDeferredStarts() {
		List<Intent> replay;
		synchronized (deferredStarts) {
			if (deferredStarts.isEmpty()) return;
			replay = new ArrayList<>(deferredStarts);
			deferredStarts.clear();
		}
		for (Intent i : replay) {
			if (CallIntents.ACTION_DECLINE_CALL.equals(i.getAction())) {
				int cid = i.getIntExtra(VoiceCallActivity.EXTRA_CONTACT_ID, -1);
				if (cid != -1 && notifications != null) {
					notifications.declineRingingCall(new ContactId(cid),
							i.getStringExtra(VoiceCallActivity.EXTRA_CALL_ID));
				}
				continue;
			}
			try {
				startService(i);
			} catch (IllegalStateException e) {
				ContextCompat.startForegroundService(this, i);
			}
		}
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof VoiceSignalReceivedEvent) {
			VoiceSignalReceivedEvent event = (VoiceSignalReceivedEvent) e;
			if (contactId != null && event.getContactId().equals(contactId)) {
				VoiceSignalHeader header = event.getSignalHeader();
				mainHandler.post(() -> handleIncomingVoiceSignal(header));
			}
		}
	}

	private void handleIncomingVoiceSignal(VoiceSignalHeader header) {
		String signalCallId = header.getCallId();

		switch (header.getSignalType()) {
			case CALL_OFFER:
				break;

			case CALL_ANSWER:
				if (callId == null || !callId.equals(signalCallId)) {
					return;
				}
				if (!CallSignalGate.answerAccepted(!isIncoming,
						callState == CallState.RINGING
								|| callState == CallState.CONNECTING)) {
					return;
				}
				CallSignalPayloads.Answer answer =
						CallSignalPayloads.parseAnswer(header.getPayload());
				if (answer == null) break;
				if (!answerTaken.compareAndSet(false, true)) return;
				if (!settleAgreement(answer)) {
					failCall();
					break;
				}
				if (answer.contribution != null) {
					remoteEphemeralSecret = answer.contribution;
				}
				setCallState(CallState.CONNECTING);
				scheduleCallSetupTimeout(CONNECT_WAIT_MS);
				updateCallActivity();
				connectToRemoteOnion(answer.onion, answer.port);
				break;

			case CALL_REJECT:
				if (callId == null || !callId.equals(signalCallId)) {
					return;
				}
				String rejectReason = header.getPayload();
				if (rejectReason != null && callActivity != null) {
					final String finalReason = rejectReason;
					final VoiceCallActivity act = callActivity;
					mainHandler.post(() -> {
						if ("calls_disabled".equals(finalReason)) {
							act.onCallRejectedPeerDisabledCalls();
						} else if ("video_disabled".equals(finalReason)) {
							act.onCallRejectedPeerDisabledVideo();
						} else {
							act.onCallDisconnected();
						}
					});
				}
				synchronized (streamLock) {
					setCallState(CallState.DISCONNECTED);
					isRecording = false;
				}
				finishCall(false, rejectReason == null);
				break;

			case CALL_END:
				if (callId == null || !callId.equals(signalCallId)) {
					return;
				}
				noteMissedCall();
				endCall();
				break;

			case CALL_BUSY:
				if (callId == null || !callId.equals(signalCallId)) {
					return;
				}
				synchronized (streamLock) {
					setCallState(CallState.DISCONNECTED);
					isRecording = false;
				}
				updateCallActivity();
				if (callActivity != null) {
					callActivity.onCallFailed(
							getString(R.string.voice_call_reason_busy));
				}
				finishCall(false, false);
				break;

			case VIDEO_OFFER:
				if (callId == null || !callId.equals(signalCallId)) {
					return;
				}
				handleVideoOffer(header);
				break;

			case VIDEO_ACCEPT:
				if (callId == null || !callId.equals(signalCallId)) {
					return;
				}
				handleVideoAccept(header);
				break;

			case VIDEO_REJECT:
				if (callId == null || !callId.equals(signalCallId)) {
					return;
				}
				boolean offerWasPending = consentGate.isRemoteOfferPending();
				boolean wasAsked = consentGate.isCaptureArmed();
				consentGate.onRemoteReject();
				if (offerWasPending) endRemoteOffer();
				videoAutoAccept.videoEnded();
				clearVideoNonces();
				if (!videoEnabled) cancelVideoSetupTimeout();
				disposeParkedVideoConnection();
				if (wasAsked && callActivity != null) {
					callActivity.onVideoRejected();
				}
				break;

			case VIDEO_END:
				if (callId == null || !callId.equals(signalCallId)) {
					return;
				}
				boolean offerOpen = consentGate.isRemoteOfferPending();
				consentGate.onRemoteVideoEnd();
				stopVideoStreaming();
				if (offerOpen) endRemoteOffer();
				break;

			default:
				break;
		}
	}

	private void handleVideoOffer(VoiceSignalHeader header) {
		if (consentGate.isRemoteOfferPending()) return;
		byte[] nonce = parseVideoNonce(header.getPayload(), VIDEO_OFFER_PREFIX);
		if (nonce == null) {
			sendVoiceSignal(VoiceSignalType.VIDEO_REJECT, null, false);
			return;
		}
		VideoConsentGate.OfferDecision decision;
		int generation = 0;
		synchronized (offerLock) {
			decision = consentGate.onRemoteOffer(
					callState == CallState.CONNECTED, videoEnabledInSettings());
			if (decision == VideoConsentGate.OfferDecision.PROMPT_USER) {
				remoteVideoNonce = nonce;
				generation = remoteOfferGeneration + 1;
				remoteOfferGeneration = generation;
			}
		}
		if (decision == VideoConsentGate.OfferDecision.REJECT_NOT_ALLOWED) {
			sendVoiceSignal(VoiceSignalType.VIDEO_REJECT, null, false);
			return;
		}
		if (decision != VideoConsentGate.OfferDecision.PROMPT_USER) return;
		scheduleRemoteOfferTimeout();
		if (videoAutoAccept.consumeForOffer() && cameraPermitted()) {
			acceptVideoOffer();
			return;
		}
		int shown = generation;
		mainHandler.post(() -> {
			if (callActivity != null) {
				callActivity.onVideoOfferReceived(shown);
			}
		});
	}

	private void handleVideoAccept(VoiceSignalHeader header) {
		if (!consentGate.onRemoteAccept()) {
			if (!videoEnabled && videoStreamManager == null
					&& !consentGate.isCaptureArmed()) {
				sendVoiceSignal(VoiceSignalType.VIDEO_REJECT, null, false);
			}
			return;
		}
		byte[] nonce = parseVideoNonce(header.getPayload(),
				VIDEO_ACCEPT_PREFIX);
		if (nonce == null || callState != CallState.CONNECTED) {
			handleVideoSetupFailure();
			sendVoiceSignal(VoiceSignalType.VIDEO_REJECT, null, false);
			return;
		}
		remoteVideoNonce = nonce;
		if (isIncoming) {
			DuplexTransportConnection parked = takeParkedVideoConnection();
			if (parked != null) {
				executorService.execute(() -> {
					if (callState != CallState.CONNECTED
							|| videoKeys != null
							|| videoStreamManager != null) {
						disposeConnection(parked);
						return;
					}
					startVideoOnAcceptedConnection(parked);
				});
			}
		} else if (lastRemoteOnion != null) {
			connectVideoToRemote(lastRemoteOnion);
		}
	}

	private boolean videoAllowedLocally() {
		return videoEnabledInSettings() && cameraPermitted();
	}

	private boolean videoEnabledInSettings() {
		return profilePrefs != null && profilePrefs.getBoolean(
				com.professor.zerion.android.settings.SecurityFragment
						.PREF_VIDEO_CALLS_ENABLED, false);
	}

	private boolean cameraPermitted() {
		return ContextCompat.checkSelfPermission(this,
				Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
	}

	private static byte[] newVideoNonce() {
		byte[] nonce = new byte[VIDEO_NONCE_BYTES];
		new java.security.SecureRandom().nextBytes(nonce);
		return nonce;
	}

	@Nullable
	private static byte[] parseVideoNonce(@Nullable String payload,
			String prefix) {
		if (payload == null || !payload.startsWith(prefix)) return null;
		String hex = payload.substring(prefix.length());
		if (hex.length() != VIDEO_NONCE_BYTES * 2) return null;
		try {
			byte[] nonce = org.zerionproject.core.util.StringUtils
					.fromHexString(hex);
			return nonce.length == VIDEO_NONCE_BYTES ? nonce : null;
		} catch (org.zerionproject.core.api.FormatException
				| IllegalArgumentException e) {
			return null;
		}
	}

	private void clearVideoNonces() {
		clearLocalVideoNonce();
		clearRemoteVideoNonce();
	}

	private void clearRemoteVideoNonce() {
		byte[] r = remoteVideoNonce;
		if (r != null) java.util.Arrays.fill(r, (byte) 0);
		remoteVideoNonce = null;
	}

	private void clearLocalVideoNonce() {
		byte[] l = localVideoNonce;
		if (l != null) java.util.Arrays.fill(l, (byte) 0);
		localVideoNonce = null;
	}

	private void resetVideoSession() {
		synchronized (offerLock) {
			if (consentGate.resetUnlessOfferPending()) {
				clearLocalVideoNonce();
			} else {
				clearVideoNonces();
				cancelRemoteOfferTimeout();
			}
		}
	}

	private void scheduleRemoteOfferTimeout() {
		cancelRemoteOfferTimeout();
		remoteOfferTimeoutRunnable = () -> {
			remoteOfferTimeoutRunnable = null;
			if (consentGate.isRemoteOfferPending()) {
				endRemoteOffer();
				sendVoiceSignal(VoiceSignalType.VIDEO_REJECT, null, false);
			}
		};
		mainHandler.postDelayed(remoteOfferTimeoutRunnable,
				REMOTE_OFFER_TIMEOUT_MS);
	}

	private void endRemoteOffer() {
		cancelRemoteOfferTimeout();
		synchronized (offerLock) {
			consentGate.onLocalRejectOrTimeout();
			clearRemoteVideoNonce();
		}
		closeVideoOfferPrompt();
	}

	private void closeVideoOfferPrompt() {
		mainHandler.post(() -> {
			if (callActivity != null) {
				callActivity.onVideoOfferClosed();
			}
		});
	}

	private void cancelRemoteOfferTimeout() {
		Runnable r = remoteOfferTimeoutRunnable;
		if (r != null) {
			mainHandler.removeCallbacks(r);
			remoteOfferTimeoutRunnable = null;
		}
	}

	private void disposeConnection(DuplexTransportConnection conn) {
		try {
			conn.getReader().dispose(true, true);
		} catch (Exception ignored) {
		}
		try {
			conn.getWriter().dispose(true);
		} catch (Exception ignored) {
		}
	}

	private volatile Runnable videoSetupTimeoutRunnable;

	private void scheduleVideoSetupTimeout(long timeoutMs) {
		cancelVideoSetupTimeout();
		videoSetupTimeoutRunnable = () -> {
			if (consentGate.isCaptureArmed() && !videoEnabled) {
				handleVideoSetupFailure();
			}
		};
		mainHandler.postDelayed(videoSetupTimeoutRunnable, timeoutMs);
	}

	private void cancelVideoSetupTimeout() {
		if (videoSetupTimeoutRunnable != null) {
			mainHandler.removeCallbacks(videoSetupTimeoutRunnable);
			videoSetupTimeoutRunnable = null;
		}
	}

	private void handleVideoSetupFailure() {
		resetVideoSession();
		videoEnabled = false;
		disposeParkedVideoConnection();
		executorService.execute(() -> {
			try {
				if (callId != null) {
					connectionManager.closeEndpoint(callId + "-video");
				}
			} catch (Exception ignored) {
			}
			synchronized (torConnectionLock) {
				if (videoTorConnection != null) {
					try {
						videoTorConnection.getReader().dispose(true, true);
					} catch (Exception ignored) {
					}
					try {
						videoTorConnection.getWriter().dispose(true);
					} catch (Exception ignored) {
					}
					videoTorConnection = null;
				}
			}
			if (videoKeys != null) {
				videoKeys.destroy();
				videoKeys = null;
			}
		});
		mainHandler.post(() -> {
			VoiceCallActivity bound = callActivity;
			if (bound != null) {
				bound.showVideoError(
						getString(R.string.voice_call_video_unavailable));
			}
			updateNotification();
		});
	}

	private void connectVideoToRemote(String remoteOnion) {
		scheduleVideoSetupTimeout(VIDEO_SETUP_TIMEOUT_MS);
		executorService.execute(() -> {
			DuplexTransportConnection conn = null;
			try {
				conn = connectionManager.connectToRemote(
						callId + "-video", remoteOnion,
						voiceCallKey, !isIncoming);

				if (conn == null) {
					handleVideoSetupFailure();
					return;
				}
				if (!consentGate.isCaptureArmed()) {
					dropVideoLink(conn);
					return;
				}
				videoTorConnection = conn;
				if (callState != CallState.CONNECTED
						|| !deriveVideoEncryptionKeys()) {
					handleVideoSetupFailure();
					return;
				}
				boolean started = startVideoStreamingOnConnection();
				cancelVideoSetupTimeout();
				if (!started) return;
				videoEnabled = true;
				updateNotification();
			} catch (Exception e) {
				if (conn != null && videoTorConnection != conn) {
					dropVideoLink(conn);
				}
				handleVideoSetupFailure();
			}
		});
	}

	private void dropVideoLink(DuplexTransportConnection conn) {
		try {
			if (callId != null) {
				connectionManager.closeEndpoint(callId + "-video");
			}
		} catch (Exception ignored) {
		}
		disposeConnection(conn);
	}

	private void autoStartVideoIfNeeded() {
		if (!isVideoCall || videoEnabled || isIncoming) return;
		if (consentGate.isCaptureArmed()) return;
		if (!consentGate.onAutoRequest(callState == CallState.CONNECTED,
				videoAllowedLocally())) {
			return;
		}
		byte[] nonce = newVideoNonce();
		localVideoNonce = nonce;
		scheduleVideoSetupTimeout(LOCAL_VIDEO_REQUEST_TIMEOUT_MS);
		updateNotification();
		sendVoiceSignal(VoiceSignalType.VIDEO_OFFER, VIDEO_OFFER_PREFIX
				+ org.zerionproject.core.util.StringUtils.toHexString(nonce),
				false);
	}

	private void expireVideoAutoAcceptLater() {
		if (!videoAutoAccept.isArmed()) return;
		mainHandler.postDelayed(videoAutoAccept::videoEnded,
				VIDEO_SETUP_TIMEOUT_MS);
	}

	public void requestVideoUpgrade() {
		if (callState != CallState.CONNECTED || videoEnabled) {
			mainHandler.post(() -> {
				if (callActivity != null) {
					callActivity.showVideoError(
							getString(R.string.voice_call_video_not_connected));
				}
			});
			return;
		}
		if (consentGate.isRemoteOfferPending()) {
			acceptVideoOffer(true);
			return;
		}
		if (!consentGate.onLocalRequest(true, videoAllowedLocally())) {
			mainHandler.post(() -> {
				if (callActivity != null) {
					callActivity.showVideoError(
							getString(R.string.voice_call_video_disabled));
				}
			});
			return;
		}
		byte[] nonce = newVideoNonce();
		localVideoNonce = nonce;
		scheduleVideoSetupTimeout(LOCAL_VIDEO_REQUEST_TIMEOUT_MS);
		updateNotification();

		sendVoiceSignal(VoiceSignalType.VIDEO_OFFER, VIDEO_OFFER_PREFIX
				+ org.zerionproject.core.util.StringUtils.toHexString(nonce),
				true);
	}

	private boolean isCurrentOffer(int generation) {
		return generation == remoteOfferGeneration
				&& consentGate.isRemoteOfferPending();
	}

	public void acceptVideoOffer(int generation) {
		if (isCurrentOffer(generation)) acceptVideoOffer(true);
	}

	public void rejectVideoOffer(int generation) {
		if (isCurrentOffer(generation)) rejectVideoOffer(true);
	}

	public void refuseVideoOfferWithoutCamera(int generation) {
		if (isCurrentOffer(generation)) rejectVideoOffer(false);
	}

	void acceptVideoOffer() {
		acceptVideoOffer(false);
	}

	private void acceptVideoOffer(boolean acceptedByUser) {
		cancelRemoteOfferTimeout();
		if (!consentGate.onLocalAccept(callState == CallState.CONNECTED,
				videoAllowedLocally())) {
			synchronized (offerLock) {
				clearRemoteVideoNonce();
			}
			sendVoiceSignal(VoiceSignalType.VIDEO_REJECT, null, false);
			return;
		}
		closeVideoOfferPrompt();
		byte[] nonce = newVideoNonce();
		localVideoNonce = nonce;
		scheduleVideoSetupTimeout(VIDEO_SETUP_TIMEOUT_MS);

		sendVoiceSignal(VoiceSignalType.VIDEO_ACCEPT, VIDEO_ACCEPT_PREFIX
				+ org.zerionproject.core.util.StringUtils.toHexString(nonce),
				acceptedByUser);

		if (!isIncoming && lastRemoteOnion != null) {
			connectVideoToRemote(lastRemoteOnion);
		}
	}

	private void rejectVideoOffer(boolean rejectedByUser) {
		cancelRemoteOfferTimeout();
		synchronized (offerLock) {
			consentGate.onLocalRejectOrTimeout();
			clearRemoteVideoNonce();
		}
		sendVoiceSignal(VoiceSignalType.VIDEO_REJECT, null, rejectedByUser);
	}

	public void endVideo() {
		boolean active = videoEnabled || consentGate.isCaptureArmed()
				|| videoStreamManager != null;
		consentGate.onLocalVideoOff();
		videoAutoAccept.videoEnded();
		cancelVideoSetupTimeout();
		if (!active) return;
		sendVoiceSignal(VoiceSignalType.VIDEO_END, null, true);
		DuplexTransportConnection link = videoTorConnection;
		stopVideoStreaming();
		updateNotification();
		executorService.execute(() -> {
			try {
				if (callId != null) {
					connectionManager.closeEndpoint(callId + "-video");
				}
			} catch (Exception ignored) {
			}
			if (link != null) disposeConnection(link);
		});
	}

	public void resumeVideo() {
		if (videoEnabled || callState != CallState.CONNECTED) return;
		if (videoStreamManager == null || !videoStreamManager.isRunning()
				|| !consentGate.isCaptureArmed()) {

			requestVideoUpgrade();
			return;
		}

		try {

			if (callActivity != null) {
				Surface preview = callActivity.getLocalVideoSurface();
				if (preview != null) {
					videoStreamManager.setPreviewSurface(preview);
				}
			}
			videoStreamManager.resumeSending(this);
			videoEnabled = true;
			updateNotification();
			mainHandler.post(() -> {
				if (callActivity != null) {
					callActivity.onVideoStarted();
				}
			});
		} catch (Exception e) {
			mainHandler.post(() -> {
				if (callActivity != null) {
					callActivity.showVideoError(
							getString(R.string.voice_call_camera_restart_failed));
				}
			});
		}
	}

	private synchronized boolean deriveVideoEncryptionKeys() {
		if (voiceCallKey == null || videoKeys != null) return false;
		boolean alice = !isIncoming;
		SecretKey base;
		try {
			base = agreementNegotiated ? callSecret() : voiceCallKey;
		} catch (RuntimeException e) {
			return false;
		}
		byte[] local;
		byte[] remote;
		synchronized (offerLock) {
			local = localVideoNonce;
			remote = remoteVideoNonce;
			if (local == null || remote == null
					|| !consentGate.isCaptureArmed()) {
				return false;
			}
			localVideoNonce = null;
			remoteVideoNonce = null;
		}
		try {
			videoKeys = voiceCallCrypto.deriveEphemeralVideoKeys(base,
					local, remote, alice);
		} finally {
			java.util.Arrays.fill(local, (byte) 0);
			java.util.Arrays.fill(remote, (byte) 0);
		}
		return true;
	}

	private void upgradeForegroundForVideo() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			boolean hasMicPermission = ContextCompat.checkSelfPermission(this,
					Manifest.permission.RECORD_AUDIO)
					== PackageManager.PERMISSION_GRANTED;
			boolean hasCamPermission = ContextCompat.checkSelfPermission(this,
					Manifest.permission.CAMERA)
					== PackageManager.PERMISSION_GRANTED;
			if (hasMicPermission && hasCamPermission) {
				Notification notification = createNotification();
				startForeground(NOTIFICATION_ID, notification,
						ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
								| ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
			}
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			boolean hasCamPermission = ContextCompat.checkSelfPermission(this,
					Manifest.permission.CAMERA)
					== PackageManager.PERMISSION_GRANTED;
			if (hasCamPermission) {
				Notification notification = createNotification();
				startForeground(NOTIFICATION_ID, notification,
						ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
								| ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
			}
		}
	}

	private boolean startVideoStreamingOnConnection() {
		if (videoTorConnection == null || videoKeys == null) {
			mainHandler.post(() -> {
				if (callActivity != null) {
					callActivity.showVideoError(getString(videoTorConnection == null
							? R.string.voice_call_video_no_connection
							: R.string.voice_call_video_no_keys));
				}
			});
			return false;
		}
		if (!consentGate.mayStartCapture(callState == CallState.CONNECTED,
				videoAllowedLocally())) {
			refuseVideoWithoutConsent();
			return false;
		}

		upgradeForegroundForVideo();

		try {
			videoStreamManager = new VideoStreamManager();
			videoStreamManager.setStateCallback(
					new VideoStreamManager.VideoStateCallback() {
				@Override
				public void onVideoStarted() {}

				@Override
				public void onVideoStopped() {}

				@Override
				public void onVideoError(int reason) {
					if (isShuttingDown
							|| callState == CallState.DISCONNECTED) {
						return;
					}
					mainHandler.post(() -> {
						if (callActivity != null) {
							callActivity.showVideoError(getString(
									R.string.voice_call_camera_error,
									getString(reason)));
						}
					});
				}

				@Override
				public void onVideoLinkLost() {
					if (isShuttingDown
							|| callState != CallState.CONNECTED
							|| !videoEnabled) {
						return;
					}
					executorService.execute(() -> {
						if (videoEnabled) stopVideoStreaming();
					});
				}
			});
			videoStreamManager.initKeys(
					videoKeys.txKey.getBytes(),
					videoKeys.rxKey.getBytes());

			if (callActivity != null) {
				Surface preview = callActivity.getLocalVideoSurface();
				if (preview != null) {
					videoStreamManager.setPreviewSurface(preview);
				}
			}

			OutputStream videoOut =
					videoTorConnection.getWriter().getOutputStream();
			boolean consented;
			synchronized (videoStartLock) {
				VideoStreamManager manager = videoStreamManager;
				consented = manager != null && !isShuttingDown
						&& consentGate.mayStartCapture(
						callState == CallState.CONNECTED,
						videoAllowedLocally());
				if (consented) manager.startSending(this, videoOut);
			}
			if (!consented) {
				refuseVideoWithoutConsent();
				return false;
			}

			mainHandler.post(() -> {
				if (callActivity != null) {
					callActivity.onVideoStarted();
					callActivity.getRemoteVideoSurfaceWhenReady(surface -> {
						if (videoStreamManager == null ||
								videoTorConnection == null) return;
						try {
							InputStream videoIn =
									videoTorConnection.getReader()
											.getInputStream();
							videoStreamManager.startReceiving(
									videoIn, surface);
						} catch (Exception e) {
							stopVideoStreaming();
						}
					});
				}
			});
			return true;
		} catch (Exception e) {
			mainHandler.post(() -> {
				if (callActivity != null) {
					callActivity.showVideoError(
							getString(R.string.voice_call_video_failed));
				}
			});
			DuplexTransportConnection failed = videoTorConnection;
			stopVideoStreaming();
			if (failed != null) dropVideoLink(failed);
			return false;
		}
	}

	private void refuseVideoWithoutConsent() {
		DuplexTransportConnection unused = videoTorConnection;
		stopVideoStreaming();
		if (unused != null) disposeConnection(unused);
		if (!isShuttingDown && !consentGate.isRemoteOfferPending()) {
			sendVoiceSignal(VoiceSignalType.VIDEO_END, null, false);
		}
	}

	private void stopVideoStreaming() {
		videoEnabled = false;
		videoAutoAccept.videoEnded();
		disposeParkedVideoConnection();
		synchronized (videoStartLock) {
			resetVideoSession();

			if (videoStreamManager != null) {
				videoStreamManager.setStateCallback(null);
				try {
					videoStreamManager.stop();
				} catch (Exception ignored) {}
				videoStreamManager = null;
			}
		}
		videoTorConnection = null;
		try {
			zeroizeVideoKeys();
		} catch (Exception ignored) {}

		mainHandler.post(() -> {
			if (callActivity != null) {
				callActivity.onVideoStopped();
			}
		});
	}

	private void zeroizeVideoKeys() {
		if (videoKeys != null) {
			videoKeys.txKey.clear();
			videoKeys.rxKey.clear();
			videoKeys = null;
		}
	}

	public boolean isVideoEnabled() {
		return videoEnabled;
	}

	public boolean isReconnecting() {
		return isReconnecting;
	}

	public boolean isVideoRequested() {
		return consentGate.isCaptureArmed();
	}

	public void switchCamera() {
		if (videoStreamManager != null && videoEnabled
				&& !videoStreamManager.isSendingPaused()) {
			videoStreamManager.switchCamera(this);
		}
	}

	public int getCameraSensorOrientation() {
		if (videoStreamManager != null) {
			return videoStreamManager.getCameraSensorOrientation();
		}
		return 270;
	}

	public boolean isCameraFront() {
		if (videoStreamManager != null) {
			return videoStreamManager.isCameraFront();
		}
		return true;
	}

	public void updatePreviewSurface(Surface surface) {
		if (videoStreamManager != null) {
			videoStreamManager.updatePreviewSurface(surface);
		}
	}

	public void setVideoRotationCallback(
			VideoStreamManager.VideoRotationCallback cb) {
		if (videoStreamManager != null) {
			videoStreamManager.setRotationCallback(cb);
		}
	}

	public void setCameraReadyCallback(
			VideoCameraManager.CameraReadyCallback cb) {
		if (videoStreamManager != null) {
			videoStreamManager.setCameraReadyCallback(cb);
		}
	}

}