package com.professor.zerion.android.conversation.voice;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Chronometer;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.professor.zerion.android.accessibility.Speech;
import com.professor.zerion.android.api.ScreenFilterMonitor;
import com.professor.zerion.android.fragment.ScreenFilterDialogFragment;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.widget.TapSafeFrameLayout;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.professor.zerion.R;

import org.zerionproject.core.api.contact.ContactId;

import java.util.Collection;
import java.util.Collections;
import java.util.Locale;

import static com.professor.zerion.android.util.UiUtils.resolveColorAttribute;


public class VoiceCallActivity extends AppCompatActivity {

	private static final int NETWORK_QUALITY_UPDATE_INTERVAL_MS = 1000;

	public static final String EXTRA_CONTACT_ID = "contact_id";
	public static final String EXTRA_CONTACT_NAME = "contact_name";
	public static final String EXTRA_IS_INCOMING = "is_incoming";
	public static final String EXTRA_CALL_ID = "call_id";
	public static final String EXTRA_CALLER_ADDRESS = "caller_address";
	public static final String EXTRA_ANSWER = "answer_call";

	private static final int REQUEST_AUDIO_PERMISSION = 1;
	private static final int REQUEST_CAMERA_PERMISSION = 2;
	private static final int REQUEST_UNLOCK_FOR_CALL = 3;
	static final int REQUEST_CAMERA_FOR_VIDEO_OFFER = 4;

	private TextView contactNameText;
	private TextView callStatusText;
	private Chronometer callDuration;
	private ImageView contactAvatar;
	private ImageButton endCallButton;
	private FloatingActionButton acceptCallButton;
	private FloatingActionButton declineCallButton;
	private ImageButton muteButton;
	private ImageButton speakerButton;

	private View incomingCallLayout;
	private View activeCallLayout;
	private View callFailedLayout;
	private TextView callFailedMessage;

	private LinearLayout networkQualityContainer;
	private ImageView signalStrengthIcon;
	private TextView latencyBadge;
	private TextView packetLossBadge;
	private TextView codecBitrateDisplay;

	private VoiceCallService voiceCallService;
	private boolean isBound = false;
	private boolean isIncoming;
	private ContactId contactId;
	private String contactName;
	private String callId;

	private boolean isMuted = false;
	private boolean isSpeakerOn = false;
	private AudioManager audioManager;
	private Handler handler = new Handler(Looper.getMainLooper());
	private Ringtone ringtone;
	private ToneGenerator toneGenerator;

	private TextView muteLabel;
	private TextView speakerLabel;
	private TextView videoLabel;

	private TextureView remoteVideoSurface;
	private TextureView localVideoSurface;
	private View remoteVideoContainer;
	private View localVideoContainer;
	private ImageButton videoButton;
	private ImageButton switchCameraButton;
	private View videoButtonContainer;
	private View switchCameraContainer;
	private View avatarContainer;
	private View backButton;
	private View delayChip;
	private View explanationText;
	private View lockedNote;
	private View videoHeader;
	private TextView videoNameText;
	private Chronometer videoDuration;
	private TextView acceptLabel;
	private TextView endCallLabel;
	private boolean connected = false;
	private boolean figuresOpen = false;
	private boolean inPip = false;
	@Nullable
	private android.app.Dialog videoBetaSheet;
	private boolean isVideoActive = false;
	private Surface remoteSurface;
	private Surface localSurface;
	private Runnable onRemoteSurfaceReady;
	@Nullable
	private AlertDialog videoOffer;
	private int offerAwaitingCamera = 0;
	private boolean autoVideo = false;
	private int remoteVideoRotation = 270;
	@Nullable
	private Runnable afterUnlock;
	private boolean holdsAppSession = false;
	private boolean appSessionWanted = false;
	private boolean answerWhenBound = false;

	private final Runnable networkQualityUpdateRunnable = new Runnable() {
		@Override
		public void run() {
			updateNetworkQuality();
			handler.postDelayed(this, NETWORK_QUALITY_UPDATE_INTERVAL_MS);
		}
	};

	private ServiceConnection serviceConnection = new ServiceConnection() {
		@Override
		public void onServiceConnected(ComponentName name, IBinder service) {
			VoiceCallService.LocalBinder binder =
					(VoiceCallService.LocalBinder) service;
			VoiceCallService bound = binder.getService();
			if (!bound.isCallFor(contactId.getInt(), callId)) {
				unbindService(this);
				refuseOtherCall(contactId.getInt(), callId, isIncoming);
				finish();
				return;
			}
			voiceCallService = bound;
			isBound = true;
			voiceCallService.setCallActivity(VoiceCallActivity.this);
			showContactName();
			updateCallState();
			if (answerWhenBound) {
				answerWhenBound = false;
				acceptCall();
			}
		}

		@Override
		public void onServiceDisconnected(ComponentName name) {
			voiceCallService = null;
			isBound = false;
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		if (com.professor.zerion.android.activity.BaseActivity
				.wantsAmoledOverlay(this)) {
			getTheme().applyStyle(R.style.AmoledOverlay, true);
		}
		super.onCreate(savedInstanceState);
		androidx.activity.EdgeToEdge.enable(this);
		View content = tapSafeContent(this);
		setContentView(content);
		androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(content,
				(v, insets) -> {
					androidx.core.graphics.Insets bars = insets.getInsets(
							androidx.core.view.WindowInsetsCompat.Type
									.systemBars()
									| androidx.core.view.WindowInsetsCompat
									.Type.displayCutout());
					v.setPadding(bars.left, bars.top, bars.right,
							bars.bottom);
					return insets;
				});
		if (android.os.Build.VERSION.SDK_INT >= 31) {
			getWindow().setHideOverlayWindows(true);
		}
		if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
			setShowWhenLocked(true);
			setTurnScreenOn(true);
		}
		getWindow().addFlags(
				WindowManager.LayoutParams.FLAG_SECURE |
				WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON |
				WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
				WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);

		audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

		Intent intent = getIntent();
		int cid = intent.getIntExtra(EXTRA_CONTACT_ID, -1);
		if (cid == -1) {
			finish();
			return;
		}
		contactId = new ContactId(cid);
		contactName = null;
		isIncoming = intent.getBooleanExtra(EXTRA_IS_INCOMING, false);
		callId = intent.getStringExtra(EXTRA_CALL_ID);
		String callerAddress = intent.getStringExtra(EXTRA_CALLER_ADDRESS);
		autoVideo = intent.getBooleanExtra("auto_video", false);
		if (isIncoming && !incomingCallStillThere(cid, callId)) {
			finish();
			return;
		}

		initViews();

		if (!hasAudioPermission()) {
			requestAudioPermission();
		}

		startCallService(callerAddress);

		if (isIncoming) {
			showIncomingCallUI();
			if (intent.getBooleanExtra(EXTRA_ANSWER, false)) requestAnswer();
		} else {
			showOutgoingCallUI();
		}
	}

	private void startCallService(@Nullable String callerAddress) {
		Intent serviceIntent = new Intent(this, VoiceCallService.class);
		serviceIntent.putExtra(EXTRA_CONTACT_ID, contactId.getInt());
		serviceIntent.putExtra(EXTRA_IS_INCOMING, isIncoming);
		serviceIntent.putExtra(EXTRA_CALL_ID, callId);
		serviceIntent.putExtra("auto_video", autoVideo);
		if (callerAddress != null) {
			serviceIntent.putExtra(EXTRA_CALLER_ADDRESS, callerAddress);
		}

		startService(serviceIntent);
		bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);
	}

	private void showOutgoingCallUI() {
		showActiveCallUI();
		showStatus(autoVideo ?
				getString(R.string.voice_call_status_video_connecting)
				: getString(R.string.voice_call_status_connecting));
		playDialTone();
	}

	static View tapSafeContent(AppCompatActivity activity) {
		TapSafeFrameLayout wrapper = new TapSafeFrameLayout(activity);
		wrapper.setLayoutParams(new ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		wrapper.setOnTapFilteredListener(() -> allowCoveredTap(activity));
		activity.getLayoutInflater().inflate(R.layout.activity_voice_call,
				wrapper, true);
		return wrapper;
	}

	static boolean allowCoveredTap(AppCompatActivity activity) {
		Collection<ScreenFilterMonitor.AppDetails> apps;
		if (android.os.Build.VERSION.SDK_INT <= 29) {
			ScreenFilterMonitor monitor =
					SecureDialogs.screenFilterMonitor(activity);
			apps = monitor == null ? Collections.emptyList()
					: monitor.getApps();
			if (monitor != null && apps.isEmpty()) return true;
		} else {
			apps = Collections.emptyList();
		}
		FragmentManager fm = activity.getSupportFragmentManager();
		Fragment shown = fm.findFragmentByTag(ScreenFilterDialogFragment.TAG);
		if (shown != null || fm.isStateSaved()) return false;
		ScreenFilterDialogFragment.newInstance(apps)
				.show(fm, ScreenFilterDialogFragment.TAG);
		return false;
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		int cid = intent.getIntExtra(EXTRA_CONTACT_ID, -1);
		String otherCallId = intent.getStringExtra(EXTRA_CALL_ID);
		boolean sameCall = contactId != null
				&& VoiceCallService.sameCall(contactId.getInt(), callId,
						cid, otherCallId)
				&& (voiceCallService == null
						|| voiceCallService.isCallFor(cid, otherCallId));
		if (!sameCall) {
			refuseOtherCall(cid, otherCallId,
					intent.getBooleanExtra(EXTRA_IS_INCOMING, false));
			return;
		}
		setIntent(intent);
		updateCallState();
		if (isIncoming && intent.getBooleanExtra(EXTRA_ANSWER, false)) {
			requestAnswer();
		}
	}

	private static void refuseOtherCall(int cid, @Nullable String otherCallId,
			boolean incoming) {
		if (incoming && cid != -1) {
			VoiceCallKeyHolder.clearFor(cid, otherCallId);
		}
	}

	private void showContactName() {
		VoiceCallService bound = voiceCallService;
		String name = bound == null ? null : bound.getContactName();
		if (name != null && !name.isEmpty()) contactName = name;
		applyLockScreenPresentation();
	}

	private void applyLockScreenPresentation() {
		boolean concealed = callerConcealed();
		boolean ringing = incomingCallLayout != null
				&& incomingCallLayout.getVisibility() == View.VISIBLE;
		if (contactNameText != null) {
			if (concealed) {
				contactNameText.setText(ringing
						? R.string.voice_call_locked_title
						: R.string.contact);
			} else if (contactName != null) {
				contactNameText.setText(contactName);
			}
		}
		if (videoNameText != null && contactNameText != null) {
			videoNameText.setText(contactNameText.getText());
		}
		TextView callTypeLabel = findViewById(R.id.call_type_label);
		if (callTypeLabel != null) {
			callTypeLabel.setVisibility(concealed || inPip
					? View.GONE : View.VISIBLE);
		}
		if (ringing && callStatusText != null) {
			showStatus(lockedForCall()
					? getString(R.string.voice_call_locked_hint)
					: getString(incomingStatus()));
		}
		applyCallChrome();
	}

	static boolean waitsForAnswer(boolean incoming, boolean connected,
			boolean failed) {
		return !incoming && !connected && !failed;
	}

	static boolean showsDelayChip(boolean connected, boolean failed,
			boolean video, boolean pip) {
		return connected && !failed && !video && !pip;
	}

	static boolean showsFigures(boolean connected, boolean failed,
			boolean video, boolean pip, boolean opened) {
		return connected && !failed && !pip && (video || opened);
	}

	static boolean showsLockedNote(boolean ringing, boolean locked,
			boolean disguised) {
		return ringing && locked && !disguised;
	}

	private void applyCallChrome() {
		if (activeCallLayout == null || backButton == null) return;
		boolean ringing = incomingCallLayout.getVisibility() == View.VISIBLE;
		boolean failed = failedChoicesShown();
		boolean waiting = waitsForAnswer(isIncoming, connected, failed);
		boolean locked = ringing && lockedForCall();
		backButton.setVisibility(inPip ? View.GONE : View.VISIBLE);
		explanationText.setVisibility(waiting && !ringing && !isVideoActive
				&& !inPip ? View.VISIBLE : View.GONE);
		lockedNote.setVisibility(showsLockedNote(ringing, locked,
				com.professor.zerion.android.decoy.DecoyGate.required(this))
				? View.VISIBLE : View.GONE);
		acceptLabel.setText(locked ? R.string.voice_call_locked_hint
				: R.string.accept);
		acceptCallButton.setContentDescription(getString(locked
				? R.string.voice_call_locked_hint
				: R.string.call_action_accept));
		endCallLabel.setText(waiting ? R.string.cancel
				: R.string.cl_call_end);
		if (videoButtonContainer != null) {
			videoButtonContainer.setVisibility(connected
					? View.VISIBLE : View.GONE);
		}
		delayChip.setVisibility(showsDelayChip(connected, failed,
				isVideoActive, inPip) ? View.VISIBLE : View.GONE);
		networkQualityContainer.setVisibility(showsFigures(connected, failed,
				isVideoActive, inPip, figuresOpen)
				? View.VISIBLE : View.GONE);
		videoHeader.setVisibility(isVideoActive && !inPip
				? View.VISIBLE : View.GONE);
	}

	private void toggleFigures() {
		figuresOpen = !figuresOpen;
		labelFiguresToggle();
		applyCallChrome();
	}

	private void labelFiguresToggle() {
		androidx.core.view.ViewCompat.replaceAccessibilityAction(delayChip,
				androidx.core.view.accessibility
						.AccessibilityNodeInfoCompat
						.AccessibilityActionCompat.ACTION_CLICK,
				getString(figuresOpen ? R.string.cl_call_figures_hide
						: R.string.cl_call_figures_show), null);
	}

	private void placeFigures(boolean video) {
		androidx.constraintlayout.widget.ConstraintLayout.LayoutParams lp =
				(androidx.constraintlayout.widget.ConstraintLayout
						.LayoutParams) networkQualityContainer
						.getLayoutParams();
		lp.topToBottom = video ? R.id.video_header : R.id.call_delay_chip;
		lp.endToEnd = video ? androidx.constraintlayout.widget
				.ConstraintLayout.LayoutParams.UNSET
				: androidx.constraintlayout.widget.ConstraintLayout
						.LayoutParams.PARENT_ID;
		float density = getResources().getDisplayMetrics().density;
		lp.setMarginStart(video ? Math.round(16 * density) : 0);
		lp.topMargin = Math.round((video ? 8 : 4) * density);
		networkQualityContainer.setLayoutParams(lp);
	}

	private void showStatus(@StringRes int text) {
		showStatus(getText(text));
	}

	private void showStatus(CharSequence text) {
		if (callStatusText != null) Speech.setText(callStatusText, text);
	}

	private int incomingStatus() {
		return autoVideo ? R.string.voice_call_status_incoming_video
				: R.string.voice_call_status_incoming;
	}

	private boolean callerConcealed() {
		return lockedForCall()
				|| com.professor.zerion.android.decoy.DecoyGate.required(this);
	}

	private boolean lockedForCall() {
		return keyguardLocked() || appLocked();
	}

	private boolean keyguardLocked() {
		android.app.KeyguardManager keyguard =
				(android.app.KeyguardManager) getSystemService(
						Context.KEYGUARD_SERVICE);
		return keyguard == null || keyguard.isKeyguardLocked();
	}

	private boolean appLocked() {
		com.professor.zerion.android.api.LockManager lock = lockManager();
		return lock == null || lock.isLocked();
	}

	private boolean incomingCallStillThere(int cid, @Nullable String call) {
		VoiceCallKeyHolder.expireOffers();
		if (VoiceCallKeyHolder.isHeld(cid, call)) return true;
		com.professor.zerion.android.api.AndroidNotificationManager n =
				notifications();
		if (n == null) return true;
		ContactId c = new ContactId(cid);
		if (n.hasCall(c, call)) return true;
		n.callUnavailable(c, call);
		return false;
	}

	@Nullable
	private com.professor.zerion.android.api.AndroidNotificationManager
			notifications() {
		try {
			return ((com.professor.zerion.android.ZerionApplication)
					getApplication()).getApplicationComponent()
					.androidNotificationManager();
		} catch (RuntimeException e) {
			return null;
		}
	}

	@Nullable
	private com.professor.zerion.android.api.LockManager lockManager() {
		try {
			return ((com.professor.zerion.android.ZerionApplication)
					getApplication()).getApplicationComponent()
					.lockManager();
		} catch (RuntimeException e) {
			return null;
		}
	}

	private void runWhenUnlocked(Runnable action) {
		if (keyguardLocked()) {
			android.app.KeyguardManager keyguard =
					(android.app.KeyguardManager) getSystemService(
							Context.KEYGUARD_SERVICE);
			if (keyguard == null) return;
			afterUnlock = action;
			keyguard.requestDismissKeyguard(this,
					new android.app.KeyguardManager.KeyguardDismissCallback() {
						@Override
						public void onDismissSucceeded() {
							runOnUiThread(() -> continueAfterUnlock());
						}

						@Override
						public void onDismissCancelled() {
							runOnUiThread(() -> afterUnlock = null);
						}

						@Override
						public void onDismissError() {
							runOnUiThread(() -> afterUnlock = null);
						}
					});
			return;
		}
		if (appLocked()) {
			afterUnlock = action;
			holdAppSession();
			try {
				startActivityForResult(new Intent(this,
						com.professor.zerion.android.account
								.UnlockActivity.class),
						REQUEST_UNLOCK_FOR_CALL);
			} catch (RuntimeException e) {
				afterUnlock = null;
				releaseAppSession();
			}
			return;
		}
		action.run();
	}

	private void continueAfterUnlock() {
		Runnable action = afterUnlock;
		afterUnlock = null;
		if (action != null && !isFinishing()) runWhenUnlocked(action);
		applyLockScreenPresentation();
	}

	private void holdAppSession() {
		appSessionWanted = true;
		if (getLifecycle().getCurrentState().isAtLeast(
				androidx.lifecycle.Lifecycle.State.STARTED)) {
			acquireAppSession();
		}
	}

	private void releaseAppSession() {
		appSessionWanted = false;
		dropAppSession();
	}

	private void acquireAppSession() {
		if (holdsAppSession) return;
		com.professor.zerion.android.api.LockManager lock = lockManager();
		if (lock == null) return;
		lock.onActivityStart();
		holdsAppSession = true;
	}

	private void dropAppSession() {
		if (!holdsAppSession) return;
		holdsAppSession = false;
		com.professor.zerion.android.api.LockManager lock = lockManager();
		if (lock != null) lock.onActivityStop();
	}

	private volatile boolean callScreenVisible = false;

	boolean isCallScreenVisible() {
		return callScreenVisible;
	}

	@Override
	protected void onStart() {
		super.onStart();
		callScreenVisible = true;
		if (appSessionWanted) acquireAppSession();
	}

	@Override
	protected void onStop() {
		super.onStop();
		callScreenVisible = false;
		dropAppSession();
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode,
			@Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode != REQUEST_UNLOCK_FOR_CALL) return;
		if (resultCode == RESULT_OK) {
			continueAfterUnlock();
		} else {
			afterUnlock = null;
			releaseAppSession();
			applyLockScreenPresentation();
		}
	}

	private void requestAnswer() {
		runWhenUnlocked(() -> {
			if (isBound && voiceCallService != null) {
				acceptCall();
			} else {
				answerWhenBound = true;
			}
		});
	}

	@Override
	protected void onResume() {
		super.onResume();
		showContactName();
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (hasFocus) showContactName();
	}

	private void initViews() {
		contactNameText = findViewById(R.id.contact_name);
		callStatusText = findViewById(R.id.call_status);
		callDuration = findViewById(R.id.call_duration);
		contactAvatar = findViewById(R.id.contact_avatar);

		incomingCallLayout = findViewById(R.id.incoming_call_layout);
		activeCallLayout = findViewById(R.id.active_call_layout);

		endCallButton = findViewById(R.id.end_call_button);
		acceptCallButton = findViewById(R.id.accept_call_button);
		declineCallButton = findViewById(R.id.decline_call_button);
		acceptCallButton.setFilterTouchesWhenObscured(true);
		declineCallButton.setFilterTouchesWhenObscured(true);
		callFailedLayout = findViewById(R.id.call_failed_layout);
		callFailedMessage = findViewById(R.id.call_failed_message);
		View replyButton = findViewById(R.id.reply_with_message_button);
		replyButton.setFilterTouchesWhenObscured(true);
		replyButton.setOnClickListener(
				v -> runWhenUnlocked(this::replyWithMessage));
		findViewById(R.id.call_failed_message_button).setOnClickListener(
				v -> openChat());
		findViewById(R.id.call_failed_retry_button).setOnClickListener(
				v -> retryCall());
		findViewById(R.id.call_failed_close_button).setOnClickListener(
				v -> finish());
		muteButton = findViewById(R.id.mute_button);
		speakerButton = findViewById(R.id.speaker_button);

		networkQualityContainer = findViewById(R.id.network_quality_container);
		signalStrengthIcon = findViewById(R.id.signal_strength_icon);
		latencyBadge = findViewById(R.id.latency_badge);
		packetLossBadge = findViewById(R.id.packet_loss_badge);
		codecBitrateDisplay = findViewById(R.id.codec_bitrate_display);

		contactNameText.setText(R.string.contact);

		muteLabel = findViewById(R.id.mute_label);
		speakerLabel = findViewById(R.id.speaker_label);
		videoLabel = findViewById(R.id.video_label);

		remoteVideoSurface = findViewById(R.id.remote_video_surface);
		localVideoSurface = findViewById(R.id.local_video_surface);
		remoteVideoContainer = findViewById(R.id.remote_video_container);
		localVideoContainer = findViewById(R.id.local_video_container);
		videoButton = findViewById(R.id.video_button);
		switchCameraButton = findViewById(R.id.switch_camera_button);
		videoButtonContainer = findViewById(R.id.video_button_container);
		switchCameraContainer = findViewById(R.id.switch_camera_container);
		avatarContainer = findViewById(R.id.avatar_container);
		backButton = findViewById(R.id.call_back_button);
		delayChip = findViewById(R.id.call_delay_chip);
		explanationText = findViewById(R.id.call_explanation);
		lockedNote = findViewById(R.id.call_locked_note);
		videoHeader = findViewById(R.id.video_header);
		videoNameText = findViewById(R.id.video_contact_name);
		videoDuration = findViewById(R.id.video_call_duration);
		acceptLabel = findViewById(R.id.accept_label);
		endCallLabel = findViewById(R.id.end_call_label);
		backButton.setOnClickListener(v -> onBackPressed());
		delayChip.setOnClickListener(v -> toggleFigures());
		labelFiguresToggle();

		if (remoteVideoSurface != null) {
			remoteVideoSurface.setSurfaceTextureListener(
					new TextureView.SurfaceTextureListener() {
				@Override
				public void onSurfaceTextureAvailable(
						SurfaceTexture st, int width, int height) {
					remoteSurface = new Surface(st);
					if (onRemoteSurfaceReady != null) {
						Runnable cb = onRemoteSurfaceReady;
						onRemoteSurfaceReady = null;
						cb.run();
					}
				}

				@Override
				public void onSurfaceTextureSizeChanged(
						SurfaceTexture st, int width, int height) {
					if (isVideoActive) applyRemoteVideoTransform();
				}

				@Override
				public boolean onSurfaceTextureDestroyed(
						SurfaceTexture st) {
					remoteSurface = null;
					return true;
				}

				@Override
				public void onSurfaceTextureUpdated(
						SurfaceTexture st) {
				}
			});
		}

		if (localVideoSurface != null) {
			localVideoSurface.setSurfaceTextureListener(
					new TextureView.SurfaceTextureListener() {
				@Override
				public void onSurfaceTextureAvailable(
						SurfaceTexture st, int width, int height) {
					st.setDefaultBufferSize(
							VideoEncoder.WIDTH, VideoEncoder.HEIGHT);
					localSurface = new Surface(st);
					if (isVideoActive && isBound
							&& voiceCallService != null) {
						voiceCallService.updatePreviewSurface(
								localSurface);
						applyLocalVideoTransform();
					}
				}

				@Override
				public void onSurfaceTextureSizeChanged(
						SurfaceTexture st, int width, int height) {
					if (isVideoActive) applyLocalVideoTransform();
				}

				@Override
				public boolean onSurfaceTextureDestroyed(
						SurfaceTexture st) {
					localSurface = null;
					return true;
				}

				@Override
				public void onSurfaceTextureUpdated(
						SurfaceTexture st) {
				}
			});
		}

		endCallButton.setOnClickListener(v -> endCall());
		acceptCallButton.setOnClickListener(v -> requestAnswer());
		declineCallButton.setOnClickListener(v -> declineCall());
		muteButton.setOnClickListener(v -> toggleMute());
		speakerButton.setOnClickListener(v -> toggleSpeaker());

		if (videoButton != null) {
			videoButton.setOnClickListener(v -> onVideoButton());
		}
		if (switchCameraButton != null) {
			switchCameraButton.setOnClickListener(v -> switchCamera());
		}
		applyCallChrome();
	}

	private android.content.SharedPreferences profilePrefs() {
		return com.professor.zerion.android.AppModule
				.getAndroidComponent(this).profilePreferences();
	}

	private void onVideoButton() {
		if (!isBound || voiceCallService == null) return;
		if (voiceCallService.isVideoEnabled()
				|| voiceCallService.isVideoRequested()
				|| VideoCallsSetting.isEnabled(profilePrefs())) {
			toggleVideo();
			return;
		}
		if (lockedForCall()) {
			runWhenUnlocked(this::onVideoButton);
			return;
		}
		showVideoBetaSheet();
	}

	private void showVideoBetaSheet() {
		closeVideoBetaSheet();
		videoBetaSheet = new com.professor.zerion.android.util.ConfirmSheet(
				this)
				.icon(R.drawable.ic_videocam, false)
				.title(getString(R.string.video_calls_beta_warning_title))
				.message(getString(R.string.video_calls_beta_warning_message))
				.primary(R.string.video_calls_beta_enable,
						this::enableVideoAndStart)
				.secondary(R.string.cl_call_voice_only, null)
				.show();
	}

	private void enableVideoAndStart() {
		videoBetaSheet = null;
		if (isFinishing() || lockedForCall()) return;
		VideoCallsSetting.enable(profilePrefs());
		toggleVideo();
	}

	private void closeVideoBetaSheet() {
		android.app.Dialog sheet = videoBetaSheet;
		videoBetaSheet = null;
		if (sheet != null && sheet.isShowing()) sheet.dismiss();
	}

	private void showIncomingCallUI() {
		incomingCallLayout.setVisibility(View.VISIBLE);
		activeCallLayout.setVisibility(View.GONE);
		showStatus(incomingStatus());
		applyLockScreenPresentation();
		playRingtone();
	}

	private void showActiveCallUI() {
		incomingCallLayout.setVisibility(View.GONE);
		activeCallLayout.setVisibility(View.VISIBLE);
		callFailedLayout.setVisibility(View.GONE);
		showCallLabel(false);
		stopRingtone();
		applyCallChrome();
	}

	private void showCallLabel(boolean failed) {
		TextView label = findViewById(R.id.call_type_label);
		if (label == null) return;
		label.setText(callLabel(failed, isVideoActive));
		label.setCompoundDrawablesRelativeWithIntrinsicBounds(failed
				? R.drawable.ic_dot_danger : isVideoActive
				? R.drawable.ic_dot_warning : R.drawable.ic_dot_success,
				0, 0, 0);
	}

	@StringRes
	static int callLabel(boolean failed, boolean video) {
		if (failed) return R.string.voice_call_failed_label;
		return video ? R.string.cl_call_video_beta : R.string.cl_call_pill;
	}

	static boolean offersFailedCallChoices(boolean incoming,
			boolean concealed, boolean video) {
		return !incoming && !concealed && !video;
	}

	private void showFailedCallChoices() {
		incomingCallLayout.setVisibility(View.GONE);
		activeCallLayout.setVisibility(View.GONE);
		connected = false;
		closeVideoBetaSheet();
		callDuration.setVisibility(View.GONE);
		String name = contactName != null && !contactName.isEmpty()
				? contactName : getString(R.string.contact);
		callFailedMessage.setText(getString(
				R.string.voice_call_failed_likely_message, name));
		showCallLabel(true);
		callFailedLayout.setVisibility(View.VISIBLE);
		applyCallChrome();
	}

	private boolean failedChoicesShown() {
		return callFailedLayout != null
				&& callFailedLayout.getVisibility() == View.VISIBLE;
	}

	private void retryCall() {
		if (contactId == null || isIncoming) return;
		isFinishing = false;
		connected = false;
		callDuration.stop();
		startCallService(null);
		showOutgoingCallUI();
	}

	private void openChat() {
		if (contactId == null) {
			finish();
			return;
		}
		Intent chat = new Intent(this, com.professor.zerion.android
				.conversation.ConversationActivity.class);
		chat.putExtra(com.professor.zerion.android.conversation
				.ConversationActivity.CONTACT_ID, contactId.getInt());
		chat.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
		startActivity(chat);
		finish();
	}

	private void replyWithMessage() {
		if (isBound && voiceCallService != null) {
			voiceCallService.declineCall();
		}
		stopRingtone();
		openChat();
	}

	private void acceptCall() {
		showActiveCallUI();
		if (isBound && voiceCallService != null) {
			voiceCallService.acceptCall();
			showStatus(R.string.call_connecting);
		}
	}

	private void declineCall() {
		if (isBound && voiceCallService != null) {
			voiceCallService.declineCall();
		}
		finish();
	}

	private void endCall() {
		if (isBound && voiceCallService != null) {
			try {
				voiceCallService.hangUp();
			} catch (Exception e) {
			}
		}
		finish();
	}

	private void toggleMute() {
		isMuted = !isMuted;
		if (isBound && voiceCallService != null) {
			voiceCallService.setMuted(isMuted);
		}
		muteButton.setImageResource(isMuted ?
				R.drawable.ic_mic_off_white : R.drawable.ic_mic_white);
		muteButton.setSelected(isMuted);
		if (muteLabel != null) {
			muteLabel.setText(isMuted
					? R.string.voice_call_muted : R.string.mute);
		}
	}

	private void toggleSpeaker() {
		isSpeakerOn = !isSpeakerOn;
		if (isBound && voiceCallService != null) {
			voiceCallService.setSpeakerphoneOn(isSpeakerOn);
		} else {
			audioManager.setSpeakerphoneOn(isSpeakerOn);
		}
		speakerButton.setImageResource(isSpeakerOn ?
				R.drawable.ic_volume_up_white : R.drawable.ic_volume_down_white);
		speakerButton.setSelected(isSpeakerOn);
		if (speakerLabel != null) {
			speakerLabel.setText(isSpeakerOn
					? R.string.voice_call_speaker_on : R.string.speaker);
		}
	}

	private void playRingtone() {
		try {
			Uri ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
			ringtone = RingtoneManager.getRingtone(getApplicationContext(), ringtoneUri);
			if (ringtone != null) {
				ringtone.play();
			}
		} catch (Exception e) {
		}
	}

	private void stopRingtone() {
		if (ringtone != null && ringtone.isPlaying()) {
			ringtone.stop();
			ringtone = null;
		}
	}

	private void playDialTone() {
		try {
			toneGenerator = new ToneGenerator(
					AudioManager.STREAM_VOICE_CALL, 80);
			toneGenerator.startTone(ToneGenerator.TONE_SUP_RINGTONE);
		} catch (Exception e) {
		}
	}

	private void stopDialTone() {
		if (toneGenerator != null) {
			try {
				toneGenerator.stopTone();
				toneGenerator.release();
			} catch (Exception e) {
			}
			toneGenerator = null;
		}
	}

	public void onCallStateChanged(VoiceCallService.CallState state) {
		runOnUiThread(() -> {
			showContactName();
			switch (state) {
				case CONNECTING:
					if (voiceCallService != null
							&& voiceCallService.isReconnecting()) {
						showStatus(R.string.voice_call_status_reconnecting);
					} else {
						showStatus(R.string.voice_call_status_connecting);
					}
					break;
				case RINGING:
					showStatus(R.string.voice_call_status_ringing);
					if (!isIncoming) {
						stopRingtone();
						stopDialTone();
						playDialTone();
					}
					break;
				case CONNECTED:
					onCallConnected();
					break;
				case DISCONNECTED:
					onCallDisconnected();
					break;
				case FAILED:
					onCallFailed(getString(
							R.string.voice_call_reason_connection_failed));
					break;
				default:
					break;
			}
			applyLockScreenPresentation();
		});
	}

	public void onCallConnected() {
		runOnUiThread(() -> {
			stopRingtone();
			stopDialTone();
			showStatus(R.string.voice_call_status_connected);
			long start = isBound && voiceCallService != null
					? voiceCallService.getConnectedAtRealtime() : 0L;
			callDuration.setBase(start > 0 ? start
					: SystemClock.elapsedRealtime());
			callDuration.start();
			callDuration.setVisibility(isVideoActive || inPip
					? View.GONE : View.VISIBLE);
			videoDuration.setBase(callDuration.getBase());

			connected = true;
			applyCallChrome();
			handler.removeCallbacks(networkQualityUpdateRunnable);
			handler.post(networkQualityUpdateRunnable);
		});
	}

	private volatile boolean isFinishing = false;

	public void onCallDisconnected() {
		runOnUiThread(() -> {
			callDuration.stop();
			videoDuration.stop();
			closeVideoBetaSheet();
			long elapsed = SystemClock.elapsedRealtime() - callDuration.getBase();
			long secs = elapsed / 1000;
			long mins = secs / 60;
			secs = secs % 60;
			String duration = String.format("%d:%02d", mins, secs);
			showStatus(
					getString(R.string.voice_call_status_ended, duration));
			if (!isFinishing) {
				isFinishing = true;
				handler.postDelayed(this::finish, 1500);
			}
		});
	}

	public void onCallFailed(String reason) {
		runOnUiThread(() -> {
			stopRingtone();
			stopDialTone();
			showStatus(
					getString(R.string.voice_call_status_failed, reason));
			if (offersFailedCallChoices(isIncoming, callerConcealed(),
					isVideoActive)) {
				showFailedCallChoices();
			} else if (!isFinishing) {
				isFinishing = true;
				handler.postDelayed(this::finish, 2000);
			}
		});
	}

	public void onCallRejectedPeerDisabledCalls() {
		runOnUiThread(() -> {
			stopRingtone();
			stopDialTone();
			String name = contactNameText.getText() != null
					? contactNameText.getText().toString()
					: getString(R.string.unknown_contact);
			showStatus(getString(
					R.string.call_rejected_peer_disabled_calls, name)
					+ "\n" + getString(
					R.string.call_rejected_peer_disabled_calls_hint));
			if (!isFinishing) {
				isFinishing = true;
				handler.postDelayed(this::finish, 3500);
			}
		});
	}

	public void onCallRejectedPeerDisabledVideo() {
		runOnUiThread(() -> {
			stopRingtone();
			stopDialTone();
			String name = contactNameText.getText() != null
					? contactNameText.getText().toString()
					: getString(R.string.unknown_contact);
			showStatus(getString(
					R.string.call_rejected_peer_disabled_video, name)
					+ "\n" + getString(
					R.string.call_rejected_peer_disabled_video_hint));
			if (!isFinishing) {
				isFinishing = true;
				handler.postDelayed(this::finish, 3500);
			}
		});
	}

	private void updateCallState() {
		if (isBound && voiceCallService != null) {
			VoiceCallService.CallState state = voiceCallService.getCallState();
			switch (state) {
				case CONNECTING:
					if (voiceCallService != null
							&& voiceCallService.isReconnecting()) {
						showStatus(R.string.voice_call_status_reconnecting);
					} else {
						showStatus(R.string.voice_call_status_connecting);
					}
					break;
				case RINGING:
					showStatus(R.string.voice_call_status_ringing);
					if (!isIncoming) {
						stopRingtone();
						stopDialTone();
						playDialTone();
					}
					break;
				case CONNECTED:
					onCallConnected();
					break;
				case DISCONNECTED:
					onCallDisconnected();
					break;
				case FAILED:
					onCallFailed(getString(
							R.string.voice_call_reason_connection_failed));
					break;
			}
			applyLockScreenPresentation();
		}
	}

	private boolean hasAudioPermission() {
		return ContextCompat.checkSelfPermission(this,
				Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
	}

	private void requestAudioPermission() {
		ActivityCompat.requestPermissions(this,
				new String[]{Manifest.permission.RECORD_AUDIO},
				REQUEST_AUDIO_PERMISSION);
	}

	@Override
	public void onUserLeaveHint() {
		super.onUserLeaveHint();
		if (isVideoActive && android.os.Build.VERSION.SDK_INT >= 26) {
			try {
				android.app.PictureInPictureParams.Builder pip =
						new android.app.PictureInPictureParams.Builder();
				pip.setAspectRatio(new android.util.Rational(9, 16));
				enterPictureInPictureMode(pip.build());
			} catch (Exception ignored) {
			}
		}
	}

	@Override
	public void onPictureInPictureModeChanged(boolean inPip) {
		super.onPictureInPictureModeChanged(inPip);
		this.inPip = inPip;
		if (inPip) closeVideoBetaSheet();
		int centreVisibility = inPip || isVideoActive
				? View.GONE : View.VISIBLE;
		int liveVisibility = inPip || failedChoicesShown()
				? View.GONE : View.VISIBLE;
		if (activeCallLayout != null) activeCallLayout.setVisibility(liveVisibility);
		if (contactNameText != null) contactNameText.setVisibility(centreVisibility);
		if (callStatusText != null) callStatusText.setVisibility(centreVisibility);
		if (callDuration != null) {
			callDuration.setVisibility(isVideoActive ? View.GONE
					: liveVisibility);
		}
		applyLockScreenPresentation();
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();

		handler.removeCallbacksAndMessages(null);
		closeVideoOffer();
		closeVideoBetaSheet();
		onRemoteSurfaceReady = null;
		remoteSurface = null;
		localSurface = null;

		if (isBound) {
			if (voiceCallService != null) {
				voiceCallService.clearCallActivity();
			}
			unbindService(serviceConnection);
			isBound = false;
		}
		stopRingtone();
		stopDialTone();
		afterUnlock = null;
		releaseAppSession();
	}

	private void updateNetworkQuality() {
		if (!isBound || voiceCallService == null) {
			return;
		}

		NetworkMetrics metrics = voiceCallService.getNetworkMetrics();
		if (metrics == null) {
			return;
		}

		runOnUiThread(() -> {
			long latency = metrics.getLatencyMs();
			latencyBadge.setText(latency + "ms");

			int latencyColor;
			if (latency < 150) {
				latencyColor = resolveColorAttribute(this,
						R.attr.zerionColorSuccess);
			} else if (latency < 300) {
				latencyColor = resolveColorAttribute(this,
						R.attr.zerionColorWarning);
			} else {
				latencyColor = resolveColorAttribute(this,
						R.attr.zerionColorDangerText);
			}
			latencyBadge.setTextColor(latencyColor);

			double packetLoss = metrics.getPacketLossPercentage();
			if (packetLoss > 1.0) {
				packetLossBadge.setText(getString(R.string.voice_call_packet_loss,
						String.format(Locale.getDefault(), "%.1f", packetLoss)));
				packetLossBadge.setVisibility(View.VISIBLE);

				int lossColor = packetLoss < 5.0 ?
						resolveColorAttribute(this,
						R.attr.zerionColorWarning) :
						resolveColorAttribute(this,
						R.attr.zerionColorDangerText);
				packetLossBadge.setTextColor(lossColor);
			} else {
				packetLossBadge.setVisibility(View.GONE);
			}

			int signalQuality = metrics.getSignalQuality();
			int signalIcon;
			int signalColor;

			switch (signalQuality) {
				case NetworkMetrics.SIGNAL_EXCELLENT:
					signalIcon = R.drawable.ic_signal_5;
					signalColor = resolveColorAttribute(this,
						R.attr.zerionColorSuccess);
					break;
				case NetworkMetrics.SIGNAL_GOOD:
					signalIcon = R.drawable.ic_signal_4;
					signalColor = resolveColorAttribute(this,
						R.attr.zerionColorSuccess);
					break;
				case NetworkMetrics.SIGNAL_FAIR:
					signalIcon = R.drawable.ic_signal_3;
					signalColor = resolveColorAttribute(this,
						R.attr.zerionColorWarning);
					break;
				case NetworkMetrics.SIGNAL_POOR:
					signalIcon = R.drawable.ic_signal_2;
					signalColor = resolveColorAttribute(this,
						R.attr.zerionColorWarning);
					break;
				default:
					signalIcon = R.drawable.ic_signal_1;
					signalColor = resolveColorAttribute(this,
						R.attr.zerionColorDangerText);
					break;
			}

			signalStrengthIcon.setImageResource(signalIcon);
			signalStrengthIcon.setColorFilter(signalColor);

			codecBitrateDisplay.setText(metrics.getCodecBitrateDisplay());
		});
	}

	private void toggleVideo() {
		if (!isBound || voiceCallService == null) return;

		if (voiceCallService.isVideoEnabled()
				|| voiceCallService.isVideoRequested()) {
			voiceCallService.endVideo();
		} else {
			if (lockedForCall()) {
				runWhenUnlocked(this::toggleVideo);
				return;
			}
			if (!hasCameraPermission()) {
				requestCameraPermission();
				return;
			}
			Toast.makeText(this, getString(R.string.call_video_setting_up),
					Toast.LENGTH_SHORT).show();
			if (videoButton != null) {
				videoButton.setSelected(true);
			}
			voiceCallService.resumeVideo();
		}
	}

	private void switchCamera() {
		if (isBound && voiceCallService != null) {
			if (switchCameraButton != null) {
				switchCameraButton.setEnabled(false);
				switchCameraButton.setAlpha(0.4f);
			}
			voiceCallService.switchCamera();
			handler.postDelayed(() -> {
				if (switchCameraButton != null) {
					switchCameraButton.setEnabled(true);
					switchCameraButton.setAlpha(1.0f);
				}
			}, 1500);
		}
	}

	public Surface getRemoteVideoSurface() {
		return remoteSurface;
	}

	public Surface getLocalVideoSurface() {
		return localSurface;
	}

	public void getRemoteVideoSurfaceWhenReady(
			java.util.function.Consumer<Surface> callback) {
		runOnUiThread(() -> {
			if (remoteSurface != null) {
				callback.accept(remoteSurface);
			} else {
				onRemoteSurfaceReady = () -> {
					if (remoteSurface != null) {
						callback.accept(remoteSurface);
					}
				};
			}
		});
	}

	public void onVideoOfferReceived(int generation) {
		runOnUiThread(() -> {
			closeVideoOffer();
			AlertDialog offer = new SecureAlertDialogBuilder(this)
					.setTitle(R.string.video_call)
					.setMessage(R.string.video_offer_received)
					.setPositiveButton(R.string.video_offer_accept,
							(dialog, which) -> runWhenUnlocked(() -> {
						if (!hasCameraPermission()) {
							offerAwaitingCamera = generation;
							ActivityCompat.requestPermissions(this,
									new String[]{Manifest.permission.CAMERA},
									REQUEST_CAMERA_FOR_VIDEO_OFFER);
							return;
						}
						if (isBound && voiceCallService != null) {
							voiceCallService.acceptVideoOffer(generation);
						}
					}))
					.setNegativeButton(R.string.video_offer_reject,
							(dialog, which) -> {
						if (isBound && voiceCallService != null) {
							voiceCallService.rejectVideoOffer(generation);
						}
					})
					.setCancelable(false)
					.show();
			offer.setOnDismissListener(d -> {
				if (videoOffer == d) videoOffer = null;
			});
			videoOffer = offer;
		});
	}

	public void onVideoOfferClosed() {
		runOnUiThread(this::closeVideoOffer);
	}

	private void closeVideoOffer() {
		AlertDialog d = videoOffer;
		videoOffer = null;
		if (d != null && d.isShowing()) d.dismiss();
	}

	public void onVideoStarted() {
		runOnUiThread(() -> {
			isVideoActive = true;
			if (isBound && voiceCallService != null) {
				voiceCallService.setVideoRotationCallback(
						degrees -> runOnUiThread(() -> {
							remoteVideoRotation = degrees;
							applyRemoteVideoTransform();
						}));
				voiceCallService.setCameraReadyCallback(
						(orientation, isFront) ->
								runOnUiThread(
										this::applyLocalVideoTransform));
			}
			if (remoteVideoContainer != null) {
				remoteVideoContainer.setVisibility(View.VISIBLE);
				applyRemoteVideoTransform();
			}
			if (localVideoContainer != null) {
				localVideoContainer.setVisibility(View.VISIBLE);
				applyLocalVideoTransform();
			}
			if (avatarContainer != null) {
				avatarContainer.setVisibility(View.GONE);
			}
			if (contactNameText != null) {
				contactNameText.setVisibility(View.GONE);
			}
			if (callStatusText != null) {
				callStatusText.setVisibility(View.GONE);
			}
			if (callDuration != null) {
				callDuration.setVisibility(View.GONE);
			}
			videoDuration.setBase(callDuration.getBase());
			videoDuration.start();
			placeFigures(true);
			showCallLabel(failedChoicesShown());
			if (videoButton != null) {
				videoButton.setImageResource(R.drawable.ic_videocam);
				videoButton.setSelected(true);
				videoButton.setContentDescription(
						getString(R.string.call_action_video_off));
			}
			if (videoLabel != null) {
				videoLabel.setText(R.string.cl_call_camera);
			}
			if (switchCameraContainer != null) {
				switchCameraContainer.setVisibility(View.VISIBLE);
			}
			if (!isSpeakerOn) {
				toggleSpeaker();
			}
			applyLockScreenPresentation();
		});
	}

	public void onVideoStopped() {
		runOnUiThread(() -> {
			isVideoActive = false;
			if (remoteVideoContainer != null) {
				remoteVideoContainer.setVisibility(View.GONE);
			}
			if (localVideoContainer != null) {
				localVideoContainer.setVisibility(View.GONE);
			}
			if (avatarContainer != null) {
				avatarContainer.setVisibility(View.VISIBLE);
			}
			if (contactNameText != null) {
				contactNameText.setVisibility(View.VISIBLE);
			}
			if (callStatusText != null) {
				callStatusText.setVisibility(View.VISIBLE);
			}
			if (callDuration != null) {
				callDuration.setVisibility(failedChoicesShown()
						? View.GONE : View.VISIBLE);
			}
			videoDuration.stop();
			placeFigures(false);
			showCallLabel(failedChoicesShown());
			if (videoButton != null) {
				videoButton.setImageResource(R.drawable.ic_videocam);
				videoButton.setSelected(false);
				videoButton.setContentDescription(
						getString(R.string.call_action_video_on));
			}
			if (videoLabel != null) {
				videoLabel.setText(R.string.video);
			}
			if (switchCameraContainer != null) {
				switchCameraContainer.setVisibility(View.GONE);
			}
			applyLockScreenPresentation();
		});
	}

	private void applyVideoTransform(TextureView tv, int rotationDegrees,
			boolean mirror) {
		if (tv == null || tv.getWidth() == 0 || tv.getHeight() == 0) return;

		int viewWidth = tv.getWidth();
		int viewHeight = tv.getHeight();
		float centerX = viewWidth / 2f;
		float centerY = viewHeight / 2f;

		float videoWidth = VideoEncoder.WIDTH;
		float videoHeight = VideoEncoder.HEIGHT;

		boolean rotated = (rotationDegrees % 180 != 0);
		float effectiveW = rotated ? videoHeight : videoWidth;
		float effectiveH = rotated ? videoWidth : videoHeight;

		float scaleX = viewWidth / effectiveW;
		float scaleY = viewHeight / effectiveH;
		float scale = Math.max(scaleX, scaleY);

		Matrix matrix = new Matrix();
		matrix.setScale(effectiveW * scale / viewWidth,
				effectiveH * scale / viewHeight, centerX, centerY);
		matrix.postRotate(rotationDegrees, centerX, centerY);

		if (mirror) {
			matrix.postScale(-1f, 1f, centerX, centerY);
		}

		tv.setTransform(matrix);
	}

	private void applyRemoteVideoTransform() {
		if (remoteVideoSurface == null) return;
		remoteVideoSurface.post(() ->
				applyVideoTransform(remoteVideoSurface,
						remoteVideoRotation, false));
	}

	private void applyLocalVideoTransform() {
		if (localVideoSurface == null) return;
		int displayRotation = 0;
		if (android.os.Build.VERSION.SDK_INT
				>= android.os.Build.VERSION_CODES.R) {
			android.view.Display display = getDisplay();
			if (display != null) {
				displayRotation = display.getRotation() * 90;
			}
		} else {
			displayRotation = getWindowManager()
					.getDefaultDisplay().getRotation() * 90;
		}

		final int rotation = displayRotation;
		localVideoSurface.post(() ->
				applyPreviewTransform(localVideoSurface, rotation));
	}

	private void applyPreviewTransform(TextureView tv, int displayRotation) {
		if (tv == null || tv.getWidth() == 0 || tv.getHeight() == 0) return;
		float viewWidth = tv.getWidth();
		float viewHeight = tv.getHeight();
		float centerX = viewWidth / 2f;
		float centerY = viewHeight / 2f;
		Matrix matrix = new Matrix();
		if (displayRotation == 90 || displayRotation == 270) {
			RectF viewRect = new RectF(0, 0, viewWidth, viewHeight);
			RectF bufferRect = new RectF(0, 0, viewHeight, viewWidth);
			bufferRect.offset(centerX - bufferRect.centerX(),
					centerY - bufferRect.centerY());
			matrix.setRectToRect(viewRect, bufferRect,
					Matrix.ScaleToFit.FILL);
			matrix.postRotate(displayRotation == 90 ? -90 : 90,
					centerX, centerY);
		} else if (displayRotation == 180) {
			matrix.postRotate(180, centerX, centerY);
		}
		tv.setTransform(matrix);
	}

	public void onVideoRejected() {
		runOnUiThread(() -> {
			if (videoButton != null) {
				videoButton.setImageResource(R.drawable.ic_videocam);
				videoButton.setSelected(false);
				videoButton.setContentDescription(
						getString(R.string.call_action_video_on));
			}
			if (videoLabel != null) {
				videoLabel.setText(R.string.video);
			}
			Toast.makeText(this, getString(R.string.call_video_declined),
					Toast.LENGTH_SHORT).show();
		});
	}

	public void showVideoError(String message) {
		runOnUiThread(() -> {
			Toast.makeText(this, message, Toast.LENGTH_LONG).show();
		});
	}

	private boolean hasCameraPermission() {
		return ContextCompat.checkSelfPermission(this,
				Manifest.permission.CAMERA)
				== PackageManager.PERMISSION_GRANTED;
	}

	private void requestCameraPermission() {
		ActivityCompat.requestPermissions(this,
				new String[]{Manifest.permission.CAMERA},
				REQUEST_CAMERA_PERMISSION);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode,
			String[] permissions, int[] grantResults) {
		super.onRequestPermissionsResult(requestCode, permissions,
				grantResults);
		if (requestCode == REQUEST_AUDIO_PERMISSION) {
			if (grantResults.length > 0 &&
					grantResults[0] == PackageManager.PERMISSION_GRANTED) {
			} else {
				showStatus(R.string.voice_call_status_mic_permission);
				handler.postDelayed(this::finish, 2000);
			}
		} else if (requestCode == REQUEST_CAMERA_PERMISSION) {
			if (grantResults.length > 0 &&
					grantResults[0] == PackageManager.PERMISSION_GRANTED) {
				if (isBound && voiceCallService != null) {
					voiceCallService.resumeVideo();
				}
			}
		} else if (requestCode == REQUEST_CAMERA_FOR_VIDEO_OFFER) {
			int generation = offerAwaitingCamera;
			offerAwaitingCamera = 0;
			if (!isBound || voiceCallService == null) return;
			if (grantResults.length > 0 &&
					grantResults[0] == PackageManager.PERMISSION_GRANTED) {
				voiceCallService.acceptVideoOffer(generation);
			} else {
				voiceCallService.refuseVideoOfferWithoutCamera(generation);
			}
		}
	}

	@Override
	public void onBackPressed() {
		if (callFailedLayout != null
				&& callFailedLayout.getVisibility() == View.VISIBLE) {
			finish();
		}
	}
}