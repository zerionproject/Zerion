package com.professor.zerion.android.conversation;

import com.professor.zerion.android.vault.utils.SecureMemory;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.transition.Slide;
import android.transition.Transition;
import android.util.SparseArray;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.bumptech.glide.Glide;
import com.google.android.material.snackbar.Snackbar;

import org.zerionproject.core.api.FeatureFlags;
import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.Pair;
import org.zerionproject.core.api.connection.ConnectionRegistry;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.attachment.AttachmentItem;
import com.professor.zerion.android.attachment.SaveCleanCopy;
import org.zerionproject.app.api.attachment.Attachment;
import com.professor.zerion.android.attachment.AttachmentRetriever;
import com.professor.zerion.android.attachment.media.VideoThumbnailExtractor;
import com.professor.zerion.android.conversation.ConversationVisitor.AttachmentCache;
import com.professor.zerion.android.conversation.ConversationVisitor.TextCache;
import com.professor.zerion.android.fragment.BaseFragment.BaseFragmentListener;
import com.professor.zerion.android.introduction.IntroductionActivity;
import com.professor.zerion.android.selection.MessageInfo;
import com.professor.zerion.android.selection.RowActions;
import com.professor.zerion.android.selection.SelectionAction;
import com.professor.zerion.android.selection.SelectionBar;
import com.professor.zerion.android.selection.SelectionRows;
import com.professor.zerion.android.vault.ui.VaultActivity;
import com.professor.zerion.android.util.ActivityLaunchers.GetMultipleImagesAdvanced;
import com.professor.zerion.android.util.ActivityLaunchers.GetMultipleMediaAdvanced;
import com.professor.zerion.android.util.ActivityLaunchers.OpenMultipleImageDocumentsAdvanced;
import com.professor.zerion.android.conversation.voice.HoldToRecordButton;
import com.professor.zerion.android.conversation.voice.VoiceRecordingController;
import com.professor.zerion.android.contact.add.remote.AddContactActivity;
import com.professor.zerion.android.util.ConfirmSheet;
import com.professor.zerion.android.util.ReactionSheet;
import com.professor.zerion.android.util.UiUtils;
import com.professor.zerion.android.util.ZerionSnackbarBuilder;
import com.professor.zerion.android.view.ZerionRecyclerView;
import com.professor.zerion.android.view.ImagePreview;
import com.professor.zerion.android.view.TextAttachmentController;
import com.professor.zerion.android.view.TextAttachmentController.AttachmentListener;
import com.professor.zerion.android.view.TextInputView;
import com.professor.zerion.android.view.TextSendController;
import com.professor.zerion.android.view.TextSendController.SendState;
import com.professor.zerion.android.widget.LinkDialogFragment;
import com.professor.zerion.android.api.AndroidNotificationManager;
import java.util.concurrent.Executor;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.app.api.conversation.ConversationMessageHeader;
import org.zerionproject.app.api.conversation.ConversationRequest;
import org.zerionproject.app.api.conversation.ConversationResponse;
import org.zerionproject.app.api.client.SessionId;
import org.zerionproject.app.api.identity.AuthorInfo;
import org.zerionproject.app.api.introduction.IntroductionManager;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.api.messaging.PinnedMessage;
import org.zerionproject.app.api.messaging.PrivateMessageFormat;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.zerionproject.app.api.messaging.ViewOnceMedia;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.Nullable;
import androidx.annotation.UiThread;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.app.ActivityOptionsCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.selection.Selection;
import androidx.recyclerview.selection.SelectionPredicates;
import androidx.recyclerview.selection.SelectionTracker;
import androidx.recyclerview.selection.SelectionTracker.SelectionObserver;
import androidx.recyclerview.selection.StorageStrategy;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.imageview.ShapeableImageView;

import static android.view.Gravity.RIGHT;
import static androidx.core.app.ActivityOptionsCompat.makeSceneTransitionAnimation;
import static androidx.lifecycle.Lifecycle.State.STARTED;
import static androidx.recyclerview.widget.SortedList.INVALID_POSITION;
import static java.util.Collections.sort;
import static java.util.Objects.requireNonNull;
import static org.zerionproject.core.util.StringUtils.fromHexString;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;
import static com.professor.zerion.android.activity.RequestCodes.REQUEST_INTRODUCTION;
import static com.professor.zerion.android.conversation.ImageActivity.ATTACHMENTS;
import static com.professor.zerion.android.conversation.ImageActivity.ATTACHMENT_POSITION;
import static com.professor.zerion.android.conversation.ImageActivity.DATE;
import static com.professor.zerion.android.conversation.ImageActivity.ITEM_ID;
import static com.professor.zerion.android.conversation.ImageActivity.NAME;
import static com.professor.zerion.android.util.UiUtils.launchActivityToOpenFile;
import static com.professor.zerion.android.util.UiUtils.observeOnce;
import static com.professor.zerion.android.view.AuthorView.setAvatar;
import static org.zerionproject.app.api.messaging.MessagingConstants.MAX_ATTACHMENTS_PER_MESSAGE;
import static org.zerionproject.app.api.messaging.MessagingConstants.MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH;
import static org.zerionproject.app.api.messaging.PrivateMessageFormat.TEXT_ONLY;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ConversationActivity extends ZerionActivity
		implements BaseFragmentListener, ConversationListener,
		TextCache, AttachmentCache, AttachmentListener, SelectionBar.Host,
		AttachmentPickerDialog.AttachmentPickerListener,
		com.professor.zerion.android.sticker.StickerPickerDialog.StickerPickerListener,
		VoiceRecordingController.VoiceRecordingHost {

	public static final String CONTACT_ID = "zerion.CONTACT_ID";

	private static final int TRANSITION_DURATION_MS = 500;
	private static final int QUOTE_HIGHLIGHT_MS = 1500;
	private static final java.util.regex.Pattern CALL_KEY_PATTERN =
		java.util.regex.Pattern.compile("^[A-Za-z0-9+/=]{40,}$");

	@Inject
	AndroidNotificationManager notificationManager;
	@Inject
	ConnectionRegistry connectionRegistry;
	@Inject
	ViewModelProvider.Factory viewModelFactory;
	@Inject
	FeatureFlags featureFlags;

	@Inject
	@DatabaseExecutor
	Executor dbExecutor;

	@Inject
	org.zerionproject.app.api.grouptr.GroupTrManager groupTrManager;

	@Inject
	IntroductionManager introductionManager;

	@Inject
	@IoExecutor
	Executor ioExecutor;

	@Inject
	MessagingManager messagingManager;

	@Inject
	org.zerionproject.app.api.conversation.ConversationManager conversationManager;

	@Inject
	TextForwarder textForwarder;

	@Inject
	@com.professor.zerion.android.AppModule.UiPrefs
	android.content.SharedPreferences uiPrefs;

	@Inject
	@com.professor.zerion.android.AppModule.ProfilePrefs
	android.content.SharedPreferences profilePrefs;

	private final Map<MessageId, String> textCache = new ConcurrentHashMap<>();
	@Nullable
	private String shownContactName;

	private final ActivityResultLauncher<String[]> docLauncher =
			registerForActivityResult(new OpenMultipleImageDocumentsAdvanced(),
					this::onImagesChosen);
	private final ActivityResultLauncher<String[]> documentLauncher =
			registerForActivityResult(
					new com.professor.zerion.android.util.ActivityLaunchers
							.OpenMultipleDocumentsAdvanced(),
					this::onImagesChosen);
	private final ActivityResultLauncher<String> contentLauncher =
			registerForActivityResult(new GetMultipleImagesAdvanced(),
					this::onImagesChosen);
	private final ActivityResultLauncher<String> mediaLauncher =
			registerForActivityResult(new GetMultipleMediaAdvanced(),
					this::onImagesChosen);

	private AttachmentRetriever attachmentRetriever;
	private ConversationViewModel viewModel;
	private ConversationVisitor visitor;
	private ConversationAdapter adapter;
	private Toolbar toolbar;
	private ShapeableImageView toolbarAvatar;
	private ImageView toolbarStatus;
	private boolean meshOnline = false;
	private boolean conversationShown = false;
	private TextView toolbarTitle;
	private TextView toolbarSubtitle;
	private ZerionRecyclerView list;
	private LinearLayoutManager layoutManager;
	private TextInputView textInputView;
	private TextSendController sendController;
	private SelectionTracker<String> tracker;
	@Nullable
	private Parcelable layoutManagerState;
	private SelectionBar selectionBar;
	private View pinnedBanner;
	private TextView pinnedBannerText;
	@Nullable
	private PinnedMessage pinnedMessage;
	private SwipeToReplyCallback swipeCallback;
	@Nullable
	private ConversationScrollListener scrollListener;
	private final Set<String> voiceMemoRebuildsRequested = new HashSet<>();
	@Nullable
	private androidx.appcompat.app.AlertDialog viewOnceNotice;
	@Nullable
	private com.google.android.material.floatingactionbutton.FloatingActionButton scrollToBottomButton;

	private TextView typingIndicator;
	private final TypingIndicatorManager typingManager =
			new TypingIndicatorManager();

	private final List<Integer> searchMatchPositions = new ArrayList<>();
	private int searchMatchIndex = -1;

	private volatile ContactId contactId;
	private volatile boolean contactVerified = false;

	private ContactConnectionViewModel connectionViewModel;
	private boolean watchingConnection = false;
	@Nullable
	private ContactConnectionLines.Line waitingLine;
	private final androidx.lifecycle.Observer<
			ContactConnectionViewModel.Waiting> waitingObserver = w -> {
		waitingLine = w == null ? null : w.line;
		updateWaitingBanner();
	};
	@Nullable
	private SecretNoteComposer secretNoteComposer;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
		viewModel = new ViewModelProvider(this, viewModelFactory)
				.get(ConversationViewModel.class);
		connectionViewModel = new ViewModelProvider(this, viewModelFactory)
				.get(ContactConnectionViewModel.class);
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		@SuppressLint("RtlHardcoded")
		Transition slide = new Slide(RIGHT);
		slide.setDuration(TRANSITION_DURATION_MS);
		setSceneTransitionAnimation(slide, null, slide);
		super.onCreate(state);
		getWindow().setFlags(
				android.view.WindowManager.LayoutParams.FLAG_SECURE,
				android.view.WindowManager.LayoutParams.FLAG_SECURE);

		Intent i = getIntent();
		int id = i.getIntExtra(CONTACT_ID, -1);
		if (id == -1) throw new IllegalStateException();
		contactId = new ContactId(id);

		viewModel.setContactId(contactId);
		connectionViewModel.setContactId(contactId);
		attachmentRetriever = viewModel.getAttachmentRetriever();

		voiceRecordingController = new VoiceRecordingController(this, dbExecutor);
		voiceRecordingController.initRecorder(this);
		getLifecycle().addObserver(voiceRecordingController);

		setContentView(R.layout.activity_conversation);

		toolbar = requireNonNull(setUpCustomToolbar(true));
		toolbarAvatar = toolbar.findViewById(R.id.contactAvatar);
		toolbarStatus = toolbar.findViewById(R.id.contactStatus);
		toolbarTitle = toolbar.findViewById(R.id.contactName);
		toolbarSubtitle = toolbar.findViewById(R.id.contactSubtitle);
		if (toolbarSubtitle != null) {
			toolbarSubtitle.setText(R.string.conversation_subtitle_encrypted);
		}
		View titleBlock = toolbar.findViewById(R.id.toolbarTitleBlock);
		if (titleBlock != null) {
			titleBlock.setOnClickListener(v -> openContactInfo());
		}

		viewModel.getContactItem().observe(this, contactItem -> {
			requireNonNull(contactItem);
			setAvatar(toolbarAvatar, contactItem);
			contactVerified = mayReceiveMedia(contactItem.getContact());
			updateVerifyBanner();
			showVerifiedPill(contactItem.getAuthorInfo().getStatus()
					== AuthorInfo.Status.VERIFIED);
		});
		viewModel.showIntroductionAction().observe(this, supported -> {
			introductionSupported = Boolean.TRUE.equals(supported);
			invalidateOptionsMenu();
		});
		viewModel.areKeysOutOfSync().observe(this, outOfSync ->
				updateKeysBanner());
		viewModel.areKeysNotRenewing().observe(this, notRenewing ->
				updateKeysBanner());
		viewModel.isUpdateRequired().observe(this, required ->
				updateKeysBanner());
		viewModel.getContactDisplayName().observe(this, contactName -> {
			requireNonNull(contactName);
			toolbarTitle.setText(contactName);
			bindMeshMode();
			if (!contactName.equals(shownContactName)) {
				shownContactName = contactName;
				adapter.refreshNames();
			}
		});
		viewModel.isContactDeleted().observe(this, deleted -> {
			requireNonNull(deleted);
			if (deleted) finish();
		});
		viewModel.getAddedPrivateMessage().observeEvent(this,
				this::onAddedPrivateMessage);
		viewModel.getSecretNoteAdded().observeEvent(this, pair -> {
			if (pair != null) {
				PrivateMessageHeader h = pair.getFirst();
				String text = pair.getSecond();
				textCache.put(h.getId(), text);
				ConversationSecretNoteItem item =
						new ConversationSecretNoteItem(h,
								viewModel.getContactDisplayName());
				item.setText(text);
				adapter.addOrRefresh(item);
				scrollToBottom();
			}
		});

		visitor = new ConversationVisitor(this, this, this,
				viewModel.getContactDisplayName(), viewModel, groupTrManager);
		adapter = new ConversationAdapter(this, this,
				attachmentRetriever.getAttachmentReader(), dbExecutor,
				viewModel.voiceMemoKeys());
		list = findViewById(R.id.conversationView);
		layoutManager = new LinearLayoutManager(this);
		list.setLayoutManager(layoutManager);
		list.setAdapter(adapter);
		ChatDateSeparators.install(list.getRecyclerView(), adapter,
				position -> {
					ConversationItem item = adapter.getItemAt(position);
					return item == null ? -1 : item.getTime();
				});
		list.setEmptyImage(R.drawable.il_empty_state_contact_list);
		list.setEmptyText(getString(R.string.no_private_messages));
		list.setEmptyAction(getString(R.string.no_private_messages_action));
		scrollListener =
				new ConversationScrollListener(adapter, viewModel,
						() -> !lockManager.isLocked() && getLifecycle()
								.getCurrentState().isAtLeast(
										androidx.lifecycle.Lifecycle.State.STARTED));
		list.getRecyclerView().addOnScrollListener(scrollListener);
		selectionBar = new SelectionBar(this, this);
		SelectionRows.clearOnEmptyTap(list.getRecyclerView(), selectionBar);

		swipeCallback = new SwipeToReplyCallback(
				position -> {
					ConversationItem item = adapter.getItemAt(position);
					if (canQuote(item)) {
						textInputView.showReplyPreview(item);
						textInputView.showSoftKeyboard();
					}
				},
				position -> canQuote(adapter.getItemAt(position)));
		new ItemTouchHelper(swipeCallback)
				.attachToRecyclerView(list.getRecyclerView());

		textInputView = findViewById(R.id.text_input_container);
		if (featureFlags.shouldEnableImageAttachments()) {
			ImagePreview imagePreview = findViewById(R.id.imagePreview);
			VideoThumbnailExtractor videoThumbnailExtractor =
					new VideoThumbnailExtractor(this);
			imagePreview.setVideoThumbnailExtractor(videoThumbnailExtractor, ioExecutor);
			sendController = new TextAttachmentController(textInputView,
					imagePreview, this, viewModel);
			observeOnce(viewModel.getPrivateMessageFormat(), this, format -> {
				if (format != TEXT_ONLY) {
					((TextAttachmentController) sendController)
							.setImagesSupported();
				}
			});
			TextAttachmentController attachments =
					(TextAttachmentController) sendController;
			viewModel.getViewOnceSupported().observe(this, supported ->
					attachments.setViewOnceAvailable(
							Boolean.TRUE.equals(supported),
							viewModel.isOfflineMode()));
		} else {
			sendController = new TextSendController(textInputView, this, false);
		}
		textInputView.setSendController(sendController);
		textInputView.setMaxTextLength(MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH);
		textInputView.setReady(false);
		textInputView.setOnKeyboardShownListener(this::scrollToBottom);

		setupCameraAndAttachmentButtons();

		scrollToBottomButton = findViewById(R.id.scrollToBottomButton);
		if (scrollToBottomButton != null) {
			scrollToBottomButton.setOnClickListener(v -> scrollToBottom());
			list.getRecyclerView().addOnScrollListener(new RecyclerView.OnScrollListener() {
				@Override
				public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
					super.onScrolled(recyclerView, dx, dy);
					updateScrollToBottomButtonVisibility();
				}
			});
		}

		voiceRecordingController.bindViews(
				findViewById(R.id.voiceRecordingOverlay),
				findViewById(R.id.recording_time),
				findViewById(R.id.recording_pulse),
				findViewById(R.id.cancel_recording_button),
				findViewById(R.id.send_voice_button),
				textInputView);
		if (sendController instanceof TextAttachmentController) {
			voiceHoldButton = voiceRecordingController.bindHoldButton(
					textInputView.findViewById(R.id.voiceButton),
					textInputView.findViewById(R.id.inputBox),
					textInputView.findViewById(R.id.voiceHoldStrip),
					findViewById(R.id.voiceHoldHints),
					this::mayRecordVoice);
		}

		typingIndicator = findViewById(R.id.typingIndicator);
		setupTypingIndicator();
		viewModel.getAutoDeleteTimer().observe(this, timer ->
				sendController.setAutoDeleteTimer(timer));

		viewModel.getMessageTexts().observe(this, texts -> {
			if (texts != null) {
				for (Map.Entry<MessageId, String> e : texts.entrySet()) {
					MessageId m = e.getKey();
					if (viewModel.isDeleted(m)) continue;
					String edited = viewModel.getEditedText(m);
					textCache.put(m, edited != null ? edited : e.getValue());
				}
			}
		});

		viewModel.getMessageHeaders().observe(this, this::onMessageHeadersLoaded);

		pinnedBanner = findViewById(R.id.pinnedBanner);
		pinnedBannerText = findViewById(R.id.pinnedBannerText);
		View pinnedBannerClose = findViewById(R.id.pinnedBannerClose);
		pinnedBannerClose.setOnClickListener(v -> viewModel.unpinMessage());
		pinnedBanner.setOnClickListener(v -> {
			PinnedMessage p = pinnedMessage;
			if (p != null) onQuoteClicked(p.getMessageId());
		});
		viewModel.getPinnedMessage().observe(this, p -> {
			pinnedMessage = p;
			bindPinnedBanner();
			selectionBar.refresh();
		});
		viewModel.getPinSupported().observe(this, s -> selectionBar.refresh());
		viewModel.getPinNotice().observeEvent(this, res -> {
			if (res != null) {
				new ZerionSnackbarBuilder().make(list, res,
						Snackbar.LENGTH_LONG).show();
			}
		});

		viewModel.getMessageTextLoaded().observeEvent(this, pair -> {
			if (pair != null) {
				displayMessageText(pair.getFirst(), pair.getSecond());
			}
		});

		viewModel.getVoiceMemoRebuilt().observeEvent(this, key -> {
			if (key != null) {
				voiceMemoRebuildsRequested.remove(key);
				refreshVoiceMemoAnchor(VoiceMemoParts.isLocalKey(key),
						VoiceMemoParts.memoIdOf(key));
			}
		});

		viewModel.getMessageEdited().observeEvent(this, pair -> {
			if (pair != null) onMessageEdited(pair.getFirst(), pair.getSecond());
		});

		viewModel.getViewOnceReady().observeEvent(this, ready -> {
			ConversationViewModel.ViewOnceResult result;
			while ((result = viewModel.takeViewOnceResult()) != null) {
				onViewOnceReady(result);
			}
		});

		viewModel.getViewOnceViewed().observeEvent(this, viewed -> {
			if (viewed != null) markViewOnceOpened(viewed);
		});

		viewModel.getEditRefused().observeEvent(this, res -> {
			if (res != null) {
				new ZerionSnackbarBuilder().make(list, res,
						Snackbar.LENGTH_LONG).show();
			}
		});

		viewModel.getDeletedHereOnly().observeEvent(this, d -> {
			if (d != null && d) {
				new ZerionSnackbarBuilder().make(list,
						R.string.deleted_here_only,
						Snackbar.LENGTH_LONG).show();
			}
		});

		viewModel.getEditAndDeleteSupported().observe(this, s ->
				selectionBar.refresh());

		viewModel.getReactionRemovedLocallyOnly().observeEvent(this, r -> {
			if (r != null && r) {
				new ZerionSnackbarBuilder().make(list,
						R.string.reaction_removed_here_only,
						Snackbar.LENGTH_LONG).show();
			}
		});

		viewModel.getChatCleared().observeEvent(this, cleared -> {
			if (cleared != null && cleared) {
				textCache.clear();
				adapter.forgetAllSecretNotes();
				adapter.clear();
				Glide.get(this).clearMemory();
			}
		});

		viewModel.getMessagesDeleted().observeEvent(this, messageIds -> {
			if (messageIds != null) {
				for (MessageId msgId : messageIds) {
					textCache.remove(msgId);
				}
				Glide.get(this).clearMemory();
				adapter.forgetSecretNotes(messageIds);
				adapter.incrementRevision();
				adapter.removeItems(messageIds);
				markQuotesUnavailable(messageIds);
				deselectGone(messageIds);
			}
		});

		viewModel.getMessagesMarked().observeEvent(this, event -> {
			if (event != null) {
				onMessagesMarked(event.messageIds, event.sent, event.seen);
			}
		});

		viewModel.isContactConnected().observe(this, connected -> {
			if (connected != null) {
				updateConnectionStatusUI(connected || meshOnline);
			}
			updateWaitingBanner();
		});

		viewModel.isMeshOnline().observe(this, online -> {
			meshOnline = Boolean.TRUE.equals(online);
			Boolean connected = viewModel.isContactConnected().getValue();
			updateConnectionStatusUI(meshOnline
					|| Boolean.TRUE.equals(connected));
			updateWaitingBanner();
		});

		viewModel.getNewMessageReceived().observeEvent(this, header -> {
			if (header != null) {
				onNewConversationMessage(header);
				viewModel.loadLinkPreviews();
			}
		});

		viewModel.getClientVersionUpdated().observeEvent(this, clientId -> {
			if (clientId != null && clientId.equals(MessagingManager.CLIENT_ID)) {
				viewModel.recheckFeaturesAndOnboarding(contactId);
			}
		});

		viewModel.isContactTyping().observe(this, typing -> {
			boolean typingEnabled = profilePrefs.getBoolean(
					com.professor.zerion.android.settings.SecurityFragment
							.PREF_TYPING_INDICATORS, true);
			if (!typingEnabled) {
				typingManager.onTypingIndicatorReceived(false);
				return;
			}
			if (typing != null && typing) {
				typingManager.onTypingIndicatorReceived(true);
			} else {
				typingManager.onTypingIndicatorReceived(false);
			}
		});

		viewModel.getReactionsMap().observe(this, reactions -> {
			if (reactions != null) {
				applyReactionsToItems(reactions);
			}
		});

		viewModel.getReactionReceived().observeEvent(this, event -> {
			if (event != null) {

				viewModel.loadReactions();
			}
		});

		viewModel.getLinkPreviewsMap().observe(this, previews -> {
			if (previews != null) {
				applyLinkPreviewsToItems(previews);
			}
		});
	}

	private void setupCameraAndAttachmentButtons() {
		if (sendController instanceof TextAttachmentController) {
			TextAttachmentController attachmentController = (TextAttachmentController) sendController;

			attachmentController.setOnAttachmentClickListener(v -> {
				if (!requireVerifiedToSendMedia()) return;
				if (secretNoteComposer != null) secretNoteComposer.leave();
				AttachmentPickerDialog dialog = AttachmentPickerDialog
						.newInstance(viewModel.isOfflineMode());
				dialog.show(getSupportFragmentManager(), "attachment_picker");
			});
		}

		android.widget.ImageButton secretNoteButton =
				textInputView.findViewById(R.id.secretNoteButton);
		View secretPanel = findViewById(R.id.chSecretPanel);
		if (secretNoteButton != null && secretPanel != null) {
			secretNoteComposer = new SecretNoteComposer(secretPanel,
					secretNoteButton, textInputView, sendController,
					viewModel::sendSecretNote);
		}
		View meshNoticeClose = findViewById(R.id.chMeshNoticeClose);
		if (meshNoticeClose != null) {
			meshNoticeClose.setOnClickListener(v -> hideMeshNotice());
		}

		TextView banner = findViewById(R.id.verifyMediaBanner);
		if (banner != null) {
			banner.setOnClickListener(v -> openContactInfo());
		}
		TextView keysBanner = findViewById(R.id.keysOutOfSyncBanner);
		if (keysBanner != null) {
			keysBanner.setOnClickListener(v -> showKeysSheet(true));
		}
		TextView renewalBanner = findViewById(R.id.keysNotRenewingBanner);
		if (renewalBanner != null) {
			renewalBanner.setOnClickListener(v -> showKeysSheet(false));
		}
	}

	private void updateKeysBanner() {
		boolean outOfSync = Boolean.TRUE.equals(
				viewModel.areKeysOutOfSync().getValue());
		boolean notRenewing = Boolean.TRUE.equals(
				viewModel.areKeysNotRenewing().getValue());
		boolean updateRequired = Boolean.TRUE.equals(
				viewModel.isUpdateRequired().getValue());
		TextView updateBanner = findViewById(R.id.contactUpdateRequiredBanner);
		if (updateBanner != null) {
			updateBanner.setVisibility(updateRequired
					? View.VISIBLE : View.GONE);
		}
		TextView outOfSyncBanner = findViewById(R.id.keysOutOfSyncBanner);
		if (outOfSyncBanner != null) {
			outOfSyncBanner.setVisibility(!updateRequired && outOfSync
					? View.VISIBLE : View.GONE);
		}
		TextView notRenewingBanner = findViewById(R.id.keysNotRenewingBanner);
		if (notRenewingBanner != null) {
			notRenewingBanner.setVisibility(!updateRequired && !outOfSync
					&& notRenewing ? View.VISIBLE : View.GONE);
		}
	}

	@UiThread
	private void updateWaitingBanner() {
		View banner = findViewById(R.id.chWaitingBanner);
		if (banner == null || adapter == null) return;
		boolean connected = meshOnline || Boolean.TRUE.equals(
				viewModel.isContactConnected().getValue());
		boolean show = ChatWaiting.shows(connected, viewModel.isOfflineMode(),
				adapter.hasWaitingMessages());
		if (show != watchingConnection) {
			watchingConnection = show;
			if (show) {
				connectionViewModel.getWaiting().observe(this,
						waitingObserver);
			} else {
				connectionViewModel.getWaiting()
						.removeObserver(waitingObserver);
				waitingLine = null;
			}
		}
		banner.setVisibility(show ? View.VISIBLE : View.GONE);
		TextView state = findViewById(R.id.chWaitingState);
		ContactConnectionLines.Line line = waitingLine;
		if (show && line != null) {
			state.setText(ContactConnectionLines.format(getResources(),
					line));
			state.setVisibility(View.VISIBLE);
		} else {
			state.setVisibility(View.GONE);
		}
	}

	@UiThread
	private void bindMeshMode() {
		View pill = findViewById(R.id.chMeshPill);
		View info = findViewById(R.id.chMeshInfo);
		if (pill == null || info == null || viewModel == null) return;
		boolean mesh = viewModel.isOfflineMode();
		pill.setVisibility(mesh ? View.VISIBLE : View.GONE);
		String name = viewModel.getContactDisplayName().getValue();
		info.setVisibility(mesh && name != null ? View.VISIBLE : View.GONE);
		if (mesh && name != null) {
			((TextView) findViewById(R.id.chMeshInfoText)).setText(
					getString(R.string.ch_mesh_info, name));
		}
		if (sendController != null) {
			sendController.setDefaultHint(getString(mesh
					? R.string.ch_mesh_hint : R.string.message_hint));
		}
		if (!mesh) hideMeshNotice();
	}

	@UiThread
	private void showMeshNotice(@androidx.annotation.StringRes int text) {
		View notice = findViewById(R.id.chMeshNotice);
		if (notice == null) return;
		((TextView) findViewById(R.id.chMeshNoticeText)).setText(text);
		notice.setVisibility(View.VISIBLE);
	}

	@UiThread
	private void hideMeshNotice() {
		View notice = findViewById(R.id.chMeshNotice);
		if (notice != null) notice.setVisibility(View.GONE);
	}

	static boolean mayReceiveMedia(org.zerionproject.core.api.contact.Contact c) {
		return c.isVerified() || c.getHandshakePublicKey() != null;
	}

	private boolean requireVerifiedToSendMedia() {
		if (contactVerified) return true;
		new SecureAlertDialogBuilder(this)
				.setTitle(R.string.verify_to_send_media_title)
				.setMessage(R.string.verify_to_send_media_message)
				.setPositiveButton(R.string.verify_to_send_media_open_info,
						(d, w) -> openContactInfo())
				.setNegativeButton(android.R.string.cancel, null)
				.show();
		return false;
	}

	private void openContactInfo() {
		boolean mesh = viewModel != null && viewModel.isOfflineMode();
		Intent intent = new Intent(this, ChatSettingsActivity.class);
		intent.putExtra(CONTACT_ID, contactId.getInt());
		intent.putExtra(ChatSettingsActivity.EXTRA_FROM_CHAT, true);
		intent.putExtra(ChatSettingsActivity.EXTRA_CAN_CALL,
				voiceCallsEnabled && !mesh);
		intent.putExtra(ChatSettingsActivity.EXTRA_CAN_INTRODUCE,
				introductionSupported && !mesh);
		startActivityForResult(intent, REQUEST_CONTACT_INFO);
	}

	private void runContactInfoAction(int action) {
		if (action == ChatSettingsActivity.ACTION_CALL) {
			if (profilePrefs.getBoolean(
					com.professor.zerion.android.settings.SecurityFragment
							.PREF_VOICE_CALLS_ENABLED, true)) {
				startVoiceCall();
			}
		} else if (action == ChatSettingsActivity.ACTION_INTRODUCE) {
			if (contactId == null) return;
			Intent intent = new Intent(this, IntroductionActivity.class);
			intent.putExtra(CONTACT_ID, contactId.getInt());
			startActivityForResult(intent, REQUEST_INTRODUCTION);
		} else if (action == ChatSettingsActivity.ACTION_CLEAR_CHAT) {
			askToClearChat();
		} else if (action == ChatSettingsActivity.ACTION_DELETE_CONTACT) {
			askToRemoveContact();
		}
	}

	@UiThread
	private void showVerifiedPill(boolean verified) {
		View pill = findViewById(R.id.verifiedPill);
		if (pill == null) return;
		pill.setVisibility(verified ? View.VISIBLE : View.GONE);
		pill.setOnClickListener(v -> openContactInfo());
	}

	private void updateVerifyBanner() {
		TextView banner = findViewById(R.id.verifyMediaBanner);
		if (banner == null) return;
		banner.setVisibility(contactVerified ? View.GONE : View.VISIBLE);
	}

	private void setupTypingIndicator() {
		typingManager.setListener(new TypingIndicatorManager.TypingListener() {
			@Override
			public void onSendTypingIndicator(boolean isTyping) {
				if (profilePrefs.getBoolean(
						com.professor.zerion.android.settings.SecurityFragment
								.PREF_TYPING_INDICATORS, true)) {
					viewModel.sendTypingIndicator(isTyping);
				}
			}

			@Override
			public void onContactTypingChanged(boolean isTyping) {
				runOnUiThread(() -> {
					if (typingIndicator != null) {
						if (isTyping) {
							typingIndicator.setText(R.string.typing_indicator);
							typingIndicator.setVisibility(View.VISIBLE);
						} else {
							typingIndicator.setVisibility(View.GONE);
						}
					}
				});
			}
		});

		android.widget.EditText editText = findViewById(R.id.input_text);
		if (editText != null) {
			editText.addTextChangedListener(new android.text.TextWatcher() {
				@Override
				public void beforeTextChanged(CharSequence s, int start,
						int count, int after) {}

				@Override
				public void onTextChanged(CharSequence s, int start,
						int before, int count) {
					if (count > 0) {
						typingManager.onTextChanged();
					}
				}

				@Override
				public void afterTextChanged(android.text.Editable s) {}
			});
		}
	}

	private static final int REQUEST_CAMERA_PERMISSION = 1002;
	private static final int REQUEST_TAKE_PHOTO = 1003;
	private static final int REQUEST_VAULT_GALLERY = 1004;
	private static final int REQUEST_VAULT_DOCUMENTS = 1005;
	private static final int REQUEST_RECORD_AUDIO = 1006;
	private static final int REQUEST_VOICE_CALL = 1007;
	private static final int REQUEST_RECORD_VIDEO = 1008;
	private static final int REQUEST_VIDEO_CAMERA_PERMISSION = 1009;
	private static final int REQUEST_VIDEO_CALL = 1010;
	private static final int REQUEST_CONTACT_INFO = 1011;
	private Uri photoUri;
	private Uri videoUri;
	private java.io.File recordedVideoFile;

	private VoiceRecordingController voiceRecordingController;
	@Nullable
	private HoldToRecordButton voiceHoldButton;

	private void launchCamera() {
		Intent takePictureIntent = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
		try {
			java.io.File photoFile = new java.io.File(new java.io.File(getFilesDir(), "camera"),
					com.professor.zerion.android.util.CameraFileNames.random("temp_", ".jpg"));
			if (!photoFile.getParentFile().exists()) {
				photoFile.getParentFile().mkdirs();
			}
			photoUri = androidx.core.content.FileProvider.getUriForFile(this,
					getPackageName() + ".fileprovider", photoFile);
			takePictureIntent.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, photoUri);
			takePictureIntent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
			startActivityForResult(takePictureIntent, REQUEST_TAKE_PHOTO);
		} catch (android.content.ActivityNotFoundException e) {
			Toast.makeText(this, R.string.no_camera_app, Toast.LENGTH_SHORT).show();
		} catch (Exception e) {
			handleSecurityException(e);
		}
	}

	private void launchVideoRecorder() {
		Intent takeVideoIntent = new Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE);
		try {
			recordedVideoFile = new java.io.File(new java.io.File(getFilesDir(), "camera"),
					com.professor.zerion.android.util.CameraFileNames.random("temp_", ".mp4"));
			if (!recordedVideoFile.getParentFile().exists()) {
				recordedVideoFile.getParentFile().mkdirs();
			}
			videoUri = androidx.core.content.FileProvider.getUriForFile(this,
					getPackageName() + ".fileprovider", recordedVideoFile);
			takeVideoIntent.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, videoUri);
			takeVideoIntent.putExtra(android.provider.MediaStore.EXTRA_VIDEO_QUALITY, 0);
			takeVideoIntent.putExtra(android.provider.MediaStore.EXTRA_DURATION_LIMIT, 60);
			takeVideoIntent.putExtra(android.provider.MediaStore.EXTRA_SIZE_LIMIT, 10L * 1024 * 1024);
			takeVideoIntent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
			startActivityForResult(takeVideoIntent, REQUEST_RECORD_VIDEO);
		} catch (android.content.ActivityNotFoundException e) {
			Toast.makeText(this, R.string.no_camera_app, Toast.LENGTH_SHORT).show();
		} catch (Exception e) {
			handleSecurityException(e);
		}
	}

	private void processRecordedVideo() {
		ioExecutor.execute(() -> {
			try {
				if (recordedVideoFile == null || !recordedVideoFile.exists()) {
					runOnUiThread(() -> Toast.makeText(this,
							R.string.video_attach_error, Toast.LENGTH_SHORT).show());
					return;
				}

				java.io.File cameraDir = new java.io.File(getFilesDir(), "camera");
				if (!cameraDir.exists()) {
					cameraDir.mkdirs();
				}
				java.io.File finalizedFile = new java.io.File(cameraDir,
						com.professor.zerion.android.util.CameraFileNames.random("final_", ".mp4"));

				try (java.io.FileInputStream fis = new java.io.FileInputStream(recordedVideoFile);
					 java.io.FileOutputStream fos = new java.io.FileOutputStream(finalizedFile)) {
					byte[] buffer = new byte[8192];
					int bytesRead;
					while ((bytesRead = fis.read(buffer)) != -1) {
						fos.write(buffer, 0, bytesRead);
					}
					fos.flush();
					fos.getFD().sync();
				}

				if (!finalizedFile.exists() || finalizedFile.length() == 0) {
					runOnUiThread(() -> Toast.makeText(this,
							R.string.video_attach_error, Toast.LENGTH_SHORT).show());
					return;
				}

				Uri finalizedUri = androidx.core.content.FileProvider.getUriForFile(this,
						getPackageName() + ".fileprovider", finalizedFile);

				runOnUiThread(() -> {
					if (sendController instanceof TextAttachmentController) {
						List<Uri> uris = new ArrayList<>();
						uris.add(finalizedUri);
						((TextAttachmentController) sendController).onImageReceived(uris);
					}
				});

				if (recordedVideoFile.exists()) {
					recordedVideoFile.delete();
				}
				recordedVideoFile = null;

			} catch (Exception e) {
				runOnUiThread(() -> Toast.makeText(this,
						R.string.video_attach_error, Toast.LENGTH_SHORT).show());
			}
		});
	}

	private void scrollToBottom() {
		int items = adapter.getItemCount();
		if (items > 0) list.scrollToPosition(items - 1);
		if (scrollToBottomButton != null) {
			scrollToBottomButton.hide();
		}
	}

	private void updateScrollToBottomButtonVisibility() {
		if (scrollToBottomButton == null || layoutManager == null) return;

		int lastVisiblePosition = layoutManager.findLastCompletelyVisibleItemPosition();
		int itemCount = adapter.getItemCount();

		if (itemCount > 0 && lastVisiblePosition < itemCount - 1) {
			scrollToBottomButton.show();
		} else {
			scrollToBottomButton.hide();
		}
	}

	private boolean mayRecordVoice() {
		if (!requireVerifiedToSendMedia()) return false;
		if (checkVoicePermission()) return true;
		requestVoicePermission();
		return false;
	}

	private boolean checkVoicePermission() {
		boolean hasRecordAudio = ContextCompat.checkSelfPermission(this,
				android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;

		if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			boolean hasForegroundMic = ContextCompat.checkSelfPermission(this,
					android.Manifest.permission.FOREGROUND_SERVICE_MICROPHONE) == PackageManager.PERMISSION_GRANTED;
			return hasRecordAudio && hasForegroundMic;
		}

		return hasRecordAudio;
	}

	private void requestVoicePermission() {
		if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			ActivityCompat.requestPermissions(this,
					new String[]{
							android.Manifest.permission.RECORD_AUDIO,
							android.Manifest.permission.FOREGROUND_SERVICE_MICROPHONE
					},
					REQUEST_RECORD_AUDIO);
		} else {
			ActivityCompat.requestPermissions(this,
					new String[]{android.Manifest.permission.RECORD_AUDIO},
					REQUEST_RECORD_AUDIO);
		}
	}

	private void startVoiceCall() {
		if (!checkVoicePermission()) {
			if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
				ActivityCompat.requestPermissions(this,
						new String[]{
								android.Manifest.permission.RECORD_AUDIO,
								android.Manifest.permission.FOREGROUND_SERVICE_MICROPHONE
						},
						REQUEST_VOICE_CALL);
			} else {
				ActivityCompat.requestPermissions(this,
						new String[]{android.Manifest.permission.RECORD_AUDIO},
						REQUEST_VOICE_CALL);
			}
			return;
		}

		Intent intent = new Intent(this,
				com.professor.zerion.android.conversation.voice.VoiceCallActivity.class);
		intent.putExtra(com.professor.zerion.android.conversation.voice.VoiceCallActivity.EXTRA_CONTACT_ID,
				contactId.getInt());
		intent.putExtra(com.professor.zerion.android.conversation.voice.VoiceCallActivity.EXTRA_IS_INCOMING,
				false);
		startActivity(intent);
	}

	private void startVideoCall() {

		boolean hasAudio = ContextCompat.checkSelfPermission(this,
				android.Manifest.permission.RECORD_AUDIO)
				== android.content.pm.PackageManager.PERMISSION_GRANTED;
		boolean hasCamera = ContextCompat.checkSelfPermission(this,
				android.Manifest.permission.CAMERA)
				== android.content.pm.PackageManager.PERMISSION_GRANTED;

		if (!hasAudio || !hasCamera) {
			java.util.List<String> perms = new java.util.ArrayList<>();
			if (!hasAudio) {
				perms.add(android.Manifest.permission.RECORD_AUDIO);
			}
			if (!hasCamera) {
				perms.add(android.Manifest.permission.CAMERA);
			}
			if (android.os.Build.VERSION.SDK_INT >=
					android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
				if (!hasAudio) {
					perms.add(android.Manifest.permission
							.FOREGROUND_SERVICE_MICROPHONE);
				}
				perms.add(android.Manifest.permission
						.FOREGROUND_SERVICE_CAMERA);
			}
			ActivityCompat.requestPermissions(this,
					perms.toArray(new String[0]), REQUEST_VIDEO_CALL);
			return;
		}

		Intent intent = new Intent(this,
				com.professor.zerion.android.conversation.voice
						.VoiceCallActivity.class);
		intent.putExtra(
				com.professor.zerion.android.conversation.voice
						.VoiceCallActivity.EXTRA_CONTACT_ID,
				contactId.getInt());
		intent.putExtra(
				com.professor.zerion.android.conversation.voice
						.VoiceCallActivity.EXTRA_IS_INCOMING, false);
		intent.putExtra("auto_video", true);
		startActivity(intent);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode,
			String[] permissions, int[] grantResults) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
		if (requestCode == REQUEST_CAMERA_PERMISSION) {
			if (grantResults.length > 0 &&
					grantResults[0] == PackageManager.PERMISSION_GRANTED) {
				launchCamera();
			}
		} else if (requestCode == REQUEST_VIDEO_CAMERA_PERMISSION) {
			if (grantResults.length > 0 &&
					grantResults[0] == PackageManager.PERMISSION_GRANTED) {
				launchVideoRecorder();
			}
		} else if (requestCode == REQUEST_RECORD_AUDIO) {
			if (grantResults.length > 0 &&
					grantResults[0] == PackageManager.PERMISSION_GRANTED) {
				if (checkVoicePermission()) {
					startVoiceRecording();
				}
			}
		} else if (requestCode == REQUEST_VOICE_CALL) {
			if (grantResults.length > 0 &&
					grantResults[0] == PackageManager.PERMISSION_GRANTED) {
				if (checkVoicePermission()) {
					startVoiceCall();
				}
			}
		} else if (requestCode == REQUEST_VIDEO_CALL) {
			boolean allGranted = true;
			for (int result : grantResults) {
				if (result != PackageManager.PERMISSION_GRANTED) {
					allGranted = false;
					break;
				}
			}
			if (allGranted) {
				startVideoCall();
			}
		}
	}

	@Override
	protected void onActivityResult(int request, int result,
			@Nullable Intent data) {
		super.onActivityResult(request, result, data);

		if (request == REQUEST_CONTACT_INFO) {
			if (result == RESULT_OK && data != null) {
				runContactInfoAction(data.getIntExtra(
						ChatSettingsActivity.EXTRA_ACTION, 0));
			}
		} else if (request == REQUEST_INTRODUCTION && result == RESULT_OK) {
			new ZerionSnackbarBuilder()
					.make(list, R.string.introduction_sent,
							Snackbar.LENGTH_SHORT)
					.show();
		} else if (request == REQUEST_TAKE_PHOTO && result == RESULT_OK) {
			if (photoUri != null && viewModel.isOfflineMode()) {
				sendMeshImageAsync(photoUri, true);
			} else if (photoUri != null
					&& sendController instanceof TextAttachmentController) {
				List<Uri> uris = new ArrayList<>();
				uris.add(photoUri);
				((TextAttachmentController) sendController).onImageReceived(uris);
			}
		} else if (request == REQUEST_RECORD_VIDEO && result == RESULT_OK) {
			if (recordedVideoFile != null && sendController instanceof TextAttachmentController) {
				processRecordedVideo();
			}
		} else if ((request == REQUEST_VAULT_GALLERY || request == REQUEST_VAULT_DOCUMENTS)
				&& result == RESULT_OK && data != null) {
			ArrayList<Uri> uris = data.getParcelableArrayListExtra(VaultActivity.RESULT_SELECTED_URIS);
			if (uris != null && !uris.isEmpty() && sendController instanceof TextAttachmentController) {
				com.professor.zerion.android.attachment.PdfSendNotice.confirm(
						this, uris, () -> ((TextAttachmentController)
								sendController).onImageReceived(uris));
			}
		}
	}

	@Override
	public void onStart() {
		super.onStart();
		if (lockManager.isLocked()) {
			conversationShown = false;
			return;
		}
		conversationShown = true;
		if (sendController instanceof TextAttachmentController) {
			((TextAttachmentController) sendController).setViewOnceAvailable(
					Boolean.TRUE.equals(
							viewModel.getViewOnceSupported().getValue()),
					viewModel.isOfflineMode());
		}
		adapter.setMessageStyle(com.professor.zerion.android.settings.MessageStyle.read(this));
		bindMeshMode();
		updateWaitingBanner();
		notificationManager.blockContactNotification(contactId);
		notificationManager.clearContactNotification(contactId);
		displayContactOnlineStatus();
		list.startPeriodicUpdate();
		loadMessages();
		viewModel.reloadAutoDeleteTimer();
		voiceCallsEnabled = profilePrefs.getBoolean(
				com.professor.zerion.android.settings.SecurityFragment
						.PREF_VOICE_CALLS_ENABLED, true);
		videoCallsEnabled = profilePrefs.getBoolean(
				com.professor.zerion.android.settings.SecurityFragment
						.PREF_VIDEO_CALLS_ENABLED, false);
		invalidateOptionsMenu();
	}

	private void purgeCameraTemp() {
		try {
			java.io.File dir = new java.io.File(getFilesDir(), "camera");
			java.io.File[] files = dir.listFiles();
			if (files == null) return;
			for (java.io.File f : files) {
				if (f.isFile()) SecureMemory.secureDeleteFile(f);
			}
		} catch (Exception e) {
		}
	}

	@Override
	public void onStop() {
		super.onStop();

		purgeCameraTemp();

		if (conversationShown) {
			notificationManager.unblockContactNotification(contactId);
			list.stopPeriodicUpdate();
		}
		conversationShown = false;

		adapter.secretNotes().burnAll();
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		if (layoutManager != null) {
			layoutManagerState = layoutManager.onSaveInstanceState();
			outState.putParcelable("layoutManager", layoutManagerState);
		}
	}

	@Override
	protected void onRestoreInstanceState(Bundle savedInstanceState) {
		super.onRestoreInstanceState(savedInstanceState);
		layoutManagerState = savedInstanceState.getParcelable("layoutManager");
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		typingManager.destroy();
		shredCameraDir();
		DocumentOpener.wipe(this);
	}

	private void shredCameraDir() {
		SecureMemory.secureDeleteDir(
				new java.io.File(getFilesDir(), "camera"), 0L);
	}

	private boolean voiceCallsEnabled = true;
	private boolean videoCallsEnabled = false;
	private boolean introductionSupported = false;

	@Override
	public boolean onCreateOptionsMenu(Menu menu) {
		MenuInflater inflater = getMenuInflater();
		inflater.inflate(R.menu.conversation_actions, menu);

		MenuItem searchItem = menu.findItem(R.id.action_search);
		SearchView searchView = (SearchView) searchItem.getActionView();
		if (searchView != null) {
			searchView.setQueryHint(getString(R.string.search_hint));
			searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
				@Override
				public boolean onQueryTextSubmit(String query) {
					searchFromSubmit = true;
					if (searchMatchPositions.isEmpty()) {
						performMessageSearch(query);
					} else {
						navigateSearchNext();
					}
					searchFromSubmit = false;
					return true;
				}

				@Override
				public boolean onQueryTextChange(String newText) {
					performMessageSearch(newText);
					return true;
				}
			});
			searchItem.setOnActionExpandListener(
					new MenuItem.OnActionExpandListener() {
				@Override
				public boolean onMenuItemActionExpand(MenuItem item) {
					return true;
				}

				@Override
				public boolean onMenuItemActionCollapse(MenuItem item) {
					clearSearchHighlight();
					return true;
				}
			});
		}

		boolean mesh = viewModel != null && viewModel.isOfflineMode();
		boolean voiceEnabled = voiceCallsEnabled && !mesh;
		boolean videoEnabled = videoCallsEnabled && !mesh;
		MenuItem voiceCallItem = menu.findItem(R.id.action_voice_call);
		MenuItem videoCallItem = menu.findItem(R.id.action_video_call);
		if (voiceCallItem != null) voiceCallItem.setVisible(voiceEnabled);
		if (videoCallItem != null) videoCallItem.setVisible(videoEnabled);
		MenuItem introductionItem = menu.findItem(R.id.action_introduction);
		if (introductionItem != null) {
			introductionItem.setVisible(!mesh);
			introductionItem.setEnabled(introductionSupported);
		}

		return super.onCreateOptionsMenu(menu);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		int itemId = item.getItemId();
		if (itemId == android.R.id.home) {
			onBackPressed();
			return true;
		} else if (itemId == R.id.action_voice_call) {
			if (!profilePrefs.getBoolean(
					com.professor.zerion.android.settings.SecurityFragment
							.PREF_VOICE_CALLS_ENABLED, true)) {
				return true;
			}
			startVoiceCall();
			return true;
		} else if (itemId == R.id.action_video_call) {
			if (!profilePrefs.getBoolean(
					com.professor.zerion.android.settings.SecurityFragment
							.PREF_VIDEO_CALLS_ENABLED, false)) {
				return true;
			}
			startVideoCall();
			return true;
		} else if (itemId == R.id.action_all_media) {
			Intent intent = new Intent(this, AllMediaActivity.class);
			intent.putExtra(CONTACT_ID, contactId.getInt());
			startActivity(intent);
			return true;
		} else if (itemId == R.id.action_chat_settings) {
			openContactInfo();
			return true;
		} else if (itemId == R.id.action_introduction) {
			if (contactId == null) return true;
			Intent intent = new Intent(this, IntroductionActivity.class);
			intent.putExtra(CONTACT_ID, contactId.getInt());
			startActivityForResult(intent, REQUEST_INTRODUCTION);
			return true;
		} else if (itemId == R.id.action_disappearing_messages) {
			showDisappearingMessagesDialog();
			return true;
		} else if (itemId == R.id.action_clear_chat) {
			askToClearChat();
			return true;
		} else if (itemId == R.id.action_social_remove_person) {
			askToRemoveContact();
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	public Set<SelectionAction> offeredActions() {
		EnumSet<SelectionAction> offered = offeredFor(selectedItems());
		if (offered.contains(SelectionAction.INFO)) {
			if (selectedEditableItem() != null) {
				offered.add(SelectionAction.EDIT);
			}
			if (selectedSavableAttachment() != null) {
				offered.add(SelectionAction.SAVE);
			}
		}
		return offered;
	}

	private EnumSet<SelectionAction> offeredFor(
			List<ConversationItem> chosen) {
		EnumSet<SelectionAction> offered =
				EnumSet.noneOf(SelectionAction.class);
		if (chosen.isEmpty()) return offered;
		offered.add(SelectionAction.DELETE);
		boolean allText = true;
		boolean timed = false;
		for (ConversationItem item : chosen) {
			if (textNotLoaded(item)) return offered;
			if (copyableText(item) == null) allText = false;
			if (item.getAutoDeleteTimer() != NO_AUTO_DELETE_TIMER) {
				timed = true;
			}
		}
		if (allText) {
			offered.add(SelectionAction.COPY);
			if (!timed) offered.add(SelectionAction.FORWARD);
		}
		if (chosen.size() == 1 && canQuote(chosen.get(0))) {
			if (textInputView.getVisibility() == View.VISIBLE) {
				offered.add(SelectionAction.REPLY);
			}
			offered.add(SelectionAction.REACT);
			offered.add(SelectionAction.INFO);
		}
		if (chosen.size() == 1 && PinnedPreview.canPin(chosen.get(0))) {
			offered.add(isPinned(chosen.get(0)) ? SelectionAction.UNPIN
					: SelectionAction.PIN);
		}
		return offered;
	}

	private boolean isPinned(ConversationItem item) {
		PinnedMessage p = pinnedMessage;
		return p != null && p.getMessageId().equals(item.getId());
	}

	@Override
	public int titleFor(SelectionAction action) {
		if (action == SelectionAction.PIN) return R.string.action_pin_message;
		if (action == SelectionAction.UNPIN) {
			return R.string.action_unpin_message;
		}
		return 0;
	}

	@UiThread
	private void pinSelectedMessage() {
		ConversationItem item = singleSelected();
		finishSelection();
		if (item == null) return;
		if (item instanceof ConversationViewOnceItem
				|| item instanceof ConversationSecretNoteItem
				|| SecretNotes.isSecret(item.getText())) {
			new ZerionSnackbarBuilder().make(list, R.string.pin_not_possible,
					Snackbar.LENGTH_LONG).show();
			return;
		}
		viewModel.pinMessage(item.getId());
	}

	@UiThread
	private void bindPinnedBanner() {
		if (pinnedBanner == null) return;
		PinnedMessage p = pinnedMessage;
		if (p == null) {
			pinnedBanner.setVisibility(View.GONE);
			return;
		}
		int position = adapter.getPositionOfMessage(p.getMessageId());
		ConversationItem item = adapter.getItemAt(position);
		if (item == null || viewModel.isDeleted(p.getMessageId())) {
			pinnedBanner.setVisibility(View.GONE);
			return;
		}
		pinnedBannerText.setText(PinnedPreview.of(this, item,
				textCache.get(p.getMessageId())));
		pinnedBanner.setVisibility(View.VISIBLE);
	}

	@Override
	public void onSelectionAction(SelectionAction action) {
		switch (action) {
			case REPLY:
				replyToSelectedMessage();
				break;
			case REACT:
				reactToSelectedMessage();
				break;
			case COPY:
				copySelectedMessages();
				break;
			case FORWARD:
				forwardSelectedMessages();
				break;
			case DELETE:
				deleteSelectedMessages();
				break;
			case EDIT:
				editSelectedMessage();
				break;
			case SAVE:
				saveSelectedAttachment();
				break;
			case INFO:
				showSelectedInfo();
				break;
			case PIN:
				pinSelectedMessage();
				break;
			case UNPIN:
				finishSelection();
				viewModel.unpinMessage();
				break;
			default:
				break;
		}
	}

	@Override
	public void onSelectionClosed() {
		if (tracker != null) tracker.clearSelection();
	}

	@Override
	public Set<SelectionAction> rowActions(ConversationItem item) {
		if (selectionBar.isShowing()
				|| item instanceof ConversationSecretNoteItem) {
			return RowActions.none();
		}
		return RowActions.forRow(offeredFor(
				java.util.Collections.singletonList(item)));
	}

	@Override
	public boolean onRowAction(ConversationItem item,
			SelectionAction action) {
		if (!rowActions(item).contains(action)) return false;
		return selectionBar.performOnly(() -> onMessageLongClick(item),
				action, () -> tracker == null ? 0
						: tracker.getSelection().size());
	}

	private void finishSelection() {
		if (selectionBar.isShowing()) {
			selectionBar.close();
		} else if (tracker != null) {
			tracker.clearSelection();
		}
	}

	private List<ConversationItem> selectedItems() {
		List<ConversationItem> out = new ArrayList<>();
		if (tracker == null) return out;
		List<Integer> positions = new ArrayList<>();
		for (String key : tracker.getSelection()) {
			int pos = adapter.getPositionOfKey(key);
			if (pos >= 0) positions.add(pos);
		}
		sort(positions);
		for (int pos : positions) {
			ConversationItem item = adapter.getItemAt(pos);
			if (item != null) out.add(item);
		}
		return out;
	}

	@Nullable
	private ConversationItem singleSelected() {
		List<ConversationItem> chosen = selectedItems();
		return chosen.size() == 1 ? chosen.get(0) : null;
	}

	static boolean textNotLoaded(@Nullable ConversationItem item) {
		if (!(item instanceof ConversationMessageItem)) return false;
		PrivateMessageHeader h = ((ConversationMessageItem) item).getHeader();
		return h != null && h.hasText() && item.getText() == null;
	}

	static boolean canQuote(@Nullable ConversationItem item) {
		return item instanceof ConversationMessageItem && !textNotLoaded(item);
	}

	@Nullable
	static String copyableText(ConversationItem item) {
		if (!(item instanceof ConversationMessageItem)) return null;
		String text = item.getText();
		if (text == null || text.isEmpty() || text.startsWith("[VOICE:")
				|| com.professor.zerion.android.conversation.voice
						.VoiceMessageChunkFormat.isPart(text)) {
			return null;
		}
		return text;
	}

	private void deselectGone(Collection<MessageId> gone) {
		if (tracker == null) return;
		for (MessageId id : gone) {
			tracker.deselect(org.zerionproject.core.util.StringUtils
					.toHexString(id.getBytes()));
		}
	}

	@UiThread
	private void replyToSelectedMessage() {
		ConversationItem item = singleSelected();
		finishSelection();
		if (!canQuote(item)) return;
		textInputView.showReplyPreview(item);
		textInputView.showSoftKeyboard();
	}

	@UiThread
	private void showSelectedInfo() {
		ConversationItem item = singleSelected();
		finishSelection();
		if (!(item instanceof ConversationMessageItem)) return;
		MessageInfo info = new MessageInfo(this);
		info.line(R.string.message_info_sent,
				UiUtils.formatDateAbsolute(this, item.getTime()));
		if (!item.isIncoming()) {
			info.line(R.string.message_info_status,
					getString(OutItemViewHolder.stateOf(item).getLabel()));
		}
		if (item.getAutoDeleteTimer() != NO_AUTO_DELETE_TIMER) {
			info.line(R.string.message_info_disappears_after,
					DisappearingTimers.label(this, item.getAutoDeleteTimer()));
		}
		if (((ConversationMessageItem) item).isEdited()) {
			info.note(R.string.message_info_edited);
		}
		info.show();
	}

	@Nullable
	private AttachmentItem selectedSavableAttachment() {
		if (tracker == null || tracker.getSelection().size() != 1) return null;
		String key = tracker.getSelection().iterator().next();
		int pos = adapter.getPositionOfKey(key);
		if (pos < 0) return null;
		ConversationItem item = adapter.getItemAt(pos);
		if (!(item instanceof ConversationMessageItem)) return null;
		List<AttachmentItem> list =
				((ConversationMessageItem) item).getAttachments();
		if (list == null || list.size() != 1) return null;
		AttachmentItem a = list.get(0);
		if (a.getState() != AttachmentItem.State.AVAILABLE) return null;
		return SaveCleanCopy.canSave(a.getMimeType()) ? a : null;
	}

	@UiThread
	private void saveSelectedAttachment() {
		AttachmentItem a = selectedSavableAttachment();
		finishSelection();
		if (a == null) return;
		String mimeType = a.getMimeType();
		SaveCleanCopy.confirm(this, mimeType, () -> dbExecutor.execute(() -> {
			byte[] data;
			try {
				Attachment att =
						attachmentRetriever.getMessageAttachment(a.getHeader());
				data = SaveCleanCopy.readAll(att.getStream());
			} catch (DbException | java.io.IOException e) {
				data = null;
			}
			byte[] read = data;
			runOnUiThreadUnlessDestroyed(() -> {
				if (read == null) {
					Toast.makeText(this, R.string.save_file_error,
							Toast.LENGTH_LONG).show();
				} else {
					SaveCleanCopy.start(this, read, mimeType);
				}
			});
		}));
	}

	@Nullable
	private ConversationMessageItem selectedEditableItem() {
		if (tracker == null || tracker.getSelection().size() != 1) return null;
		if (!Boolean.TRUE.equals(
				viewModel.getEditAndDeleteSupported().getValue())) {
			return null;
		}
		String key = tracker.getSelection().iterator().next();
		int pos = adapter.getPositionOfKey(key);
		if (pos < 0) return null;
		ConversationItem item = adapter.getItemAt(pos);
		if (!(item instanceof ConversationMessageItem)) return null;
		ConversationMessageItem m = (ConversationMessageItem) item;
		if (m.isIncoming() || m.getHeader() == null
				|| m.getHeader().isMesh() || m.getLinkPreview() != null) {
			return null;
		}
		if (!org.zerionproject.app.api.messaging.MessageEdits
				.isEditableText(m.getText())) {
			return null;
		}
		if (System.currentTimeMillis() - m.getTime()
				> MessagingManager.EDIT_WINDOW_MS) {
			return null;
		}
		return m;
	}

	@UiThread
	private void editSelectedMessage() {
		ConversationMessageItem item = selectedEditableItem();
		finishSelection();
		if (item == null || item.getText() == null) return;
		textInputView.showEditPreview(item, item.getText());
		textInputView.showSoftKeyboard();
	}

	@UiThread
	private void onMessageEdited(MessageId id, String text) {
		if (viewModel.isDeleted(id)) return;
		textCache.put(id, text);
		Pair<Integer, ConversationMessageItem> pair =
				adapter.getMessageItem(id);
		if (pair != null) {
			pair.getSecond().setText(text);
			pair.getSecond().markEdited();
			adapter.notifyItemChanged(pair.getFirst());
		}
		textInputView.refreshReplyPreview(id, text);
		for (int i = 0; i < adapter.getItemCount(); i++) {
			ConversationItem item = adapter.getItemAt(i);
			if (item != null && id.equals(item.getReplyToMessageId())) {
				item.setReplyToText(text);
				item.setReplyToEdited(true);
				adapter.notifyItemChanged(i);
			}
		}
	}

	private boolean isPinnedId(MessageId m) {
		PinnedMessage p = pinnedMessage;
		return p != null && p.getMessageId().equals(m);
	}

	private boolean canDeleteSelectionForEveryone() {
		if (!Boolean.TRUE.equals(
				viewModel.getEditAndDeleteSupported().getValue())) {
			return false;
		}
		for (String key : tracker.getSelection()) {
			int pos = adapter.getPositionOfKey(key);
			if (pos < 0) return false;
			ConversationItem item = adapter.getItemAt(pos);
			if (item instanceof ConversationViewOnceItem
					&& !item.isIncoming()) {
				continue;
			}
			if (!(item instanceof ConversationMessageItem)
					|| item.isIncoming()) {
				return false;
			}
			PrivateMessageHeader h = ((ConversationMessageItem) item)
					.getHeader();
			if (h == null || h.isMesh()) return false;
		}
		return true;
	}

	@Override
	public void onLinkClick(String url) {
		LinkDialogFragment f = LinkDialogFragment.newInstance(url);
		f.show(getSupportFragmentManager(), f.getUniqueTag());
	}

	private void addSelectionTracker() {
		RecyclerView recyclerView = list.getRecyclerView();
		if (recyclerView.getAdapter() != adapter)
			throw new IllegalStateException();

		tracker = new SelectionTracker.Builder<>(
				"conversationSelection",
				recyclerView,
				new ConversationItemKeyProvider(adapter),
				new ConversationItemDetailsLookup(recyclerView),
				StorageStrategy.createStringStorage()
		).withSelectionPredicate(
				SelectionPredicates.createSelectAnything()
		).build();

		SelectionObserver<String> observer = new SelectionObserver<String>() {
			@Override
			public void onSelectionChanged() {
				selectionBar.show(tracker.getSelection().size());
			}
		};
		tracker.addObserver(observer);
		adapter.setSelectionTracker(tracker);
	}

	private Collection<MessageId> getSelection() {
		Selection<String> selection = tracker.getSelection();
		List<MessageId> messages = new ArrayList<>(selection.size());
		for (String str : selection) {
			try {
				MessageId id = new MessageId(fromHexString(str));
				messages.add(id);
			} catch (FormatException e) {
				handleSecurityException(e);
			}
		}
		return messages;
	}

	@UiThread
	private void displayContactOnlineStatus() {
		viewModel.checkConnectionStatus(connectionRegistry);
	}

	@UiThread
	private int onlineSubtitleForTransport() {
		ContactId c = contactId;
		if (c == null) return R.string.conversation_subtitle_online;
		boolean internet = connectionRegistry.isConnected(c,
				org.zerionproject.core.api.plugin.TorConstants.ID)
				|| connectionRegistry.isConnected(c,
						org.zerionproject.core.api.plugin.I2pConstants.ID);
		return onlineSubtitle(internet, meshOnline);
	}

	static int onlineSubtitle(boolean internet, boolean mesh) {
		if (!internet && mesh) {
			return R.string.conversation_subtitle_online_mesh;
		}
		return R.string.conversation_subtitle_online;
	}

	@UiThread
	private void updateConnectionStatusUI(boolean connected) {
		toolbarStatus.setImageDrawable(null);
		if (connected) {
			toolbarStatus.setBackgroundResource(R.drawable.bg_presence_online);
			toolbarStatus.setContentDescription(getString(R.string.online));
			if (toolbarSubtitle != null) {
				toolbarSubtitle.setText(onlineSubtitleForTransport());
				toolbarSubtitle.setTextColor(UiUtils.resolveColorAttribute(
						this, R.attr.zerionColorSuccess));
			}
		} else {
			toolbarStatus.setBackgroundResource(R.drawable.bg_presence_offline);
			toolbarStatus.setContentDescription(getString(R.string.offline));
			if (toolbarSubtitle != null) {
				toolbarSubtitle.setText(
						R.string.conversation_subtitle_encrypted);
				toolbarSubtitle.setTextColor(UiUtils.resolveColorAttribute(
						this, R.attr.zerionColorOnSurfaceMuted));
			}
		}
	}

	private void loadMessages() {
		viewModel.loadMessageHeaders();
	}

	private void onMessageHeadersLoaded(Collection<ConversationMessageHeader> headers) {
		if (headers == null) return;
		List<ConversationMessageHeader> sorted = new ArrayList<>(headers);
		sort(sorted, (a, b) -> Long.compare(b.getTimestamp(), a.getTimestamp()));
		displayMessages(sorted);

		viewModel.loadReactions();
		viewModel.loadLinkPreviews();
	}

	private void displayMessages(Collection<ConversationMessageHeader> headers) {
		runOnUiThreadUnlessDestroyed(() -> {
			adapter.incrementRevision();
			textInputView.setReady(true);
			if (featureFlags.shouldEnableImageAttachments()) {
				viewModel.showImageOnboarding().observeEvent(this,
						show -> { if (show) showImageOnboarding(); });
			}
			List<ConversationItem> rebound = new ArrayList<>();
			List<ConversationItem> delivered = new ArrayList<>();
			List<ConversationItem> items = createItems(headers, rebound,
					delivered);
			adapter.replaceAll(items);
			for (ConversationItem item : rebound) {
				int position = adapter.findItemPosition(item);
				if (position != INVALID_POSITION) {
					adapter.notifyItemChanged(position);
				}
			}
			for (ConversationItem item : delivered) {
				int position = adapter.findItemPosition(item);
				if (position != INVALID_POSITION) {
					adapter.refreshState(position);
				}
			}
			list.showData();
			if (layoutManagerState == null) {
				scrollToBottom();
			} else {
				layoutManager.onRestoreInstanceState(layoutManagerState);
			}
			markVisibleRead();
			bindPinnedBanner();
			updateWaitingBanner();
		});
	}

	private void markVisibleRead() {
		RecyclerView rv = list.getRecyclerView();
		rv.post(() -> {
			if (scrollListener != null) scrollListener.markVisibleRead(rv);
		});
	}

	private List<ConversationItem> createItems(
			Collection<ConversationMessageHeader> headers,
			List<ConversationItem> rebound,
			List<ConversationItem> delivered) {
		Map<MessageId, ConversationItem> shown = adapter.itemsById();
		List<ConversationItem> items = new ArrayList<>(headers.size());
		for (ConversationMessageHeader h : headers) {
			if (viewModel.isDeleted(h.getId())) continue;
			ConversationItem item = h.accept(visitor);
			if (item != null) {
				if (item instanceof ConversationMessageItem
						&& viewModel.getEditedText(h.getId()) != null) {
					((ConversationMessageItem) item).markEdited();
				}
				ConversationItem kept = shown.get(h.getId());
				if (kept != null && kept.getClass() == item.getClass()) {
					int change = kept.updateFrom(item);
					if (change == ConversationItem.CONTENT_CHANGED) {
						rebound.add(kept);
					} else if (change == ConversationItem.STATE_CHANGED) {
						delivered.add(kept);
					}
					item = kept;
				} else if (kept instanceof ConversationSecretNoteItem) {
					item = kept;
				}
				items.add(item);
			}
		}
		return items;
	}

	@UiThread
	private void markQuotesUnavailable(Collection<MessageId> deleted) {
		String unavailable = getString(R.string.reply_original_unavailable);
		for (int i = 0; i < adapter.getItemCount(); i++) {
			ConversationItem item = adapter.getItemAt(i);
			if (item != null && item.getReplyToMessageId() != null
					&& deleted.contains(item.getReplyToMessageId())) {
				item.setReplyToText(unavailable);
				item.setReplyToEdited(false);
				adapter.notifyItemChanged(i);
			}
		}
	}

	private void loadMessageText(MessageId m) {
		viewModel.loadMessageText(m);
	}

	private void displayMessageText(MessageId m, String loaded) {
		runOnUiThreadUnlessDestroyed(() -> {
			if (viewModel.isDeleted(m)) return;
			String edited = viewModel.getEditedText(m);
			String text = edited != null ? edited : loaded;
			textCache.put(m, text);
			if (isPinnedId(m)) bindPinnedBanner();
			com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat.Part part =
					com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat
							.parse(text);
			if (part != null) {
				Pair<Integer, ConversationMessageItem> carrier =
						adapter.getMessageItem(m);
				boolean local = carrier != null
						? !carrier.getSecond().isIncoming()
						: viewModel.isLocalMessage(m);
				viewModel.feedVoicePart(local, text);
				voiceMemoRebuildsRequested.remove(
						VoiceMemoParts.key(local, part.memoId));
				if (part.seq > 0) {
					Pair<Integer, ConversationMessageItem> partItem =
							adapter.getMessageItem(m);
					if (partItem != null && !partItem.getSecond().isRead()) {
						viewModel.markMessageRead(
								partItem.getSecond().getGroupId(), m);
						partItem.getSecond().markRead();
					}
				}
				if (viewModel.getReassembledVoiceMessage(local, part.memoId)
						!= null) {
					refreshVoiceMemoAnchor(local, part.memoId);
				}
			}
			if (ConversationSecretNoteItem.isSecretNoteText(text)) {
				Pair<Integer, ConversationMessageItem> pair =
						adapter.getMessageItem(m);
				if (pair != null) {
					ConversationMessageItem old = pair.getSecond();
					ConversationSecretNoteItem secretItem =
							new ConversationSecretNoteItem(
									old.getHeader(), viewModel.getContactDisplayName());
					secretItem.setText(text);
					boolean scroll = shouldScrollWhenUpdatingMessage();
					boolean chosen = tracker != null
							&& tracker.isSelected(old.getKey());
					adapter.remove(old);
					adapter.add(secretItem);
					if (chosen) tracker.select(secretItem.getKey());
					if (scroll) scrollToBottom();
				}
				selectionBar.refresh();
				return;
			}
			Pair<Integer, ConversationMessageItem> pair =
					adapter.getMessageItem(m);
			if (pair != null) {
				boolean scroll = shouldScrollWhenUpdatingMessage();
				pair.getSecond().setText(text);
				adapter.notifyItemChanged(pair.getFirst());
				if (scroll) scrollToBottom();
			}
			selectionBar.refresh();
		});
	}

	private boolean shouldScrollWhenUpdatingMessage() {
		return getLifecycle().getCurrentState().isAtLeast(STARTED)
				&& adapter.isScrolledToBottom(layoutManager);
	}

	@UiThread
	private void refreshVoiceMemoAnchor(boolean local, String memoId) {
		for (int i = 0; i < adapter.getItemCount(); i++) {
			ConversationItem item = adapter.getItemAt(i);
			if (!(item instanceof ConversationMessageItem)) continue;
			if (item.isIncoming() == local) continue;
			String t = ((ConversationMessageItem) item).getText();
			com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat.Part anchor =
					com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat
							.parse(t);
			if (anchor != null && anchor.seq == 0 &&
					anchor.memoId.equals(memoId)) {
				adapter.notifyItemChanged(i);
				return;
			}
		}
	}

	@Override
	@Nullable
	public String getReassembledVoiceMessage(boolean local, String memoId) {
		String reassembled =
				viewModel.getReassembledVoiceMessage(local, memoId);
		if (reassembled == null
				&& !viewModel.isVoiceMemoFailed(local, memoId)
				&& voiceMemoRebuildsRequested.add(
				VoiceMemoParts.key(local, memoId))) {
			viewModel.rebuildVoiceMemo(local, memoId);
		}
		return reassembled;
	}

	@Override
	public boolean isVoiceMemoFailed(boolean local, String memoId) {
		return viewModel.isVoiceMemoFailed(local, memoId);
	}

	@UiThread
	private void updateMessageAttachment(MessageId m, AttachmentItem item) {
		Pair<Integer, ConversationMessageItem> pair = adapter.getMessageItem(m);
		if (pair != null && pair.getSecond().updateAttachments(item)) {
			boolean scroll = shouldScrollWhenUpdatingMessage();
			adapter.notifyItemChanged(pair.getFirst());
			if (scroll) scrollToBottom();
		}
	}

	@UiThread
	private void addConversationItem(@Nullable ConversationItem item) {
		if (item == null) return;
		adapter.incrementRevision();
		boolean atBottom = adapter.isScrolledToBottom(layoutManager);
		adapter.addOrRefresh(item);
		if (atBottom && getLifecycle().getCurrentState().isAtLeast(STARTED))
			scrollToBottom();
	}

	@UiThread
	private void onNewConversationMessage(ConversationMessageHeader h) {
		if (h instanceof ConversationRequest ||
				h instanceof ConversationResponse) {
			observeOnce(viewModel.getContactDisplayName(), this,
					name -> addConversationItem(h.accept(visitor)));
		} else {
			addConversationItem(h.accept(visitor));
		}
	}

	@UiThread
	private void onMessagesMarked(Collection<MessageId> messageIds, boolean sent,
			boolean seen) {
		adapter.incrementRevision();
		Set<MessageId> messages = new HashSet<>(messageIds);
		List<MessageId> secretNotesToDelete = new ArrayList<>();
		SparseArray<ConversationItem> list = adapter.getOutgoingMessages();
		for (int i = 0; i < list.size(); i++) {
			ConversationItem item = list.valueAt(i);
			if (messages.contains(item.getId())) {
				item.setSent(sent);
				item.setSeen(seen);
				if (item instanceof ConversationSecretNoteItem) {
					adapter.notifyItemChanged(list.keyAt(i));
					if (seen) secretNotesToDelete.add(item.getId());
				} else {
					adapter.refreshState(list.keyAt(i));
				}
			}
		}
		if (!secretNotesToDelete.isEmpty()) {
			viewModel.deleteMessages(secretNotesToDelete);
		}
		updateWaitingBanner();
	}

	@Override
	public LiveData<SendState> onSendClick(@Nullable String text,
			List<AttachmentHeader> headers, long expectedAutoDeleteTimer,
			boolean viewOnce) {
		if (!viewOnce) {
			return onSendClick(text, headers, expectedAutoDeleteTimer);
		}
		typingManager.onMessageSent();
		ConversationItem replyToItem = textInputView.getReplyingToItem();
		LiveData<SendState> result = viewModel.sendMessage(null, headers,
				expectedAutoDeleteTimer, replyToItem, true);
		textInputView.hideReplyPreview();
		result.observe(this, state -> {
			if (state == SendState.SENT) Glide.get(this).clearMemory();
		});
		return result;
	}

	@Override
	public LiveData<SendState> onSendClick(@Nullable String text,
			List<AttachmentHeader> headers, long expectedAutoDeleteTimer) {
		typingManager.onMessageSent();
		ConversationItem editing = textInputView.getEditingItem();
		if (editing != null && !headers.isEmpty()) {
			new ZerionSnackbarBuilder().make(list, R.string.edit_not_possible,
					Snackbar.LENGTH_LONG).show();
			return new MutableLiveData<>();
		}
		if (editing != null && text != null) {
			LiveData<SendState> edited =
					viewModel.editMessage(editing.getId(), text);
			edited.observe(this, state -> {
				if (state == SendState.SENT) {
					textInputView.hideReplyPreview();
				}
			});
			return edited;
		}
		ConversationItem replyToItem = textInputView.getReplyingToItem();
		LiveData<SendState> result = viewModel.sendMessage(text, headers, expectedAutoDeleteTimer, replyToItem);
		textInputView.hideReplyPreview();
		return result;
	}

	@Override
	public void onAttachImageClicked() {
		launchActivityToOpenFile(this, docLauncher, contentLauncher, "image/*");
	}

	@Override
	public void onDisappearingMessagesTimerChanged(long timer) {
		viewModel.setAutoDeleteTimer(timer);
	}

	@Override
	public void onTooManyAttachments() {
		new ZerionSnackbarBuilder()
				.make(list, getString(R.string.max_attachments_allowed, MAX_ATTACHMENTS_PER_MESSAGE),
						Snackbar.LENGTH_SHORT)
				.show();
	}

	@Override
	@Nullable
	public String getText(MessageId m) {
		String text = textCache.get(m);
		if (text == null) loadMessageText(m);
		return text;
	}

	@Override
	public List<AttachmentItem> getAttachmentItems(PrivateMessageHeader h) {
		List<LiveData<AttachmentItem>> liveDataList =
				attachmentRetriever.getAttachmentItems(h);
		List<AttachmentItem> items = new ArrayList<>(liveDataList.size());
		for (LiveData<AttachmentItem> liveData : liveDataList) {
			liveData.removeObservers(this);
			liveData.observe(this, new AttachmentObserver(h.getId(), liveData));
			items.add(requireNonNull(liveData.getValue()));
		}
		return items;
	}

	private class AttachmentObserver implements Observer<AttachmentItem> {
		private final MessageId conversationMessageId;
		private final LiveData<AttachmentItem> liveData;

		private AttachmentObserver(MessageId conversationMessageId,
				LiveData<AttachmentItem> liveData) {
			this.conversationMessageId = conversationMessageId;
			this.liveData = liveData;
		}

		@Override
		public void onChanged(AttachmentItem attachmentItem) {
			updateMessageAttachment(conversationMessageId, attachmentItem);
			if (attachmentItem.getState().isFinal())
				liveData.removeObserver(this);
		}
	}

	@Override
	public void onCameraSelected() {
		if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
				!= PackageManager.PERMISSION_GRANTED) {
			ActivityCompat.requestPermissions(this,
					new String[]{android.Manifest.permission.CAMERA},
					REQUEST_CAMERA_PERMISSION);
		} else {
			launchCamera();
		}
	}

	@Override
	public void onVideoSelected() {
		PrivateMessageFormat format = viewModel.getPrivateMessageFormat().getValue();
		if (format == null || !format.supportsChunkedAttachments()) {
			Toast.makeText(this, R.string.video_not_supported_by_contact,
					Toast.LENGTH_LONG).show();
			return;
		}

		if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
				!= PackageManager.PERMISSION_GRANTED) {
			ActivityCompat.requestPermissions(this,
					new String[]{android.Manifest.permission.CAMERA},
					REQUEST_VIDEO_CAMERA_PERMISSION);
		} else {
			launchVideoRecorder();
		}
	}

	@Override
	public void onPhoneGallerySelected() {
		PrivateMessageFormat format = viewModel.getPrivateMessageFormat().getValue();
		if (format != null && format.supportsChunkedAttachments()) {
			mediaLauncher.launch("*/*");
		} else {
			contentLauncher.launch("image/*");
		}
	}

	@Override
	public void onVaultGallerySelected() {
		Intent intent = new Intent(this, VaultActivity.class);
		intent.putExtra(VaultActivity.EXTRA_PICKER_MODE, true);
		intent.putExtra(VaultActivity.EXTRA_PICKER_TYPE, VaultActivity.PICKER_TYPE_GALLERY);
		startActivityForResult(intent, REQUEST_VAULT_GALLERY);
	}

	@Override
	public void onPhoneDocumentsSelected() {
		documentLauncher.launch(com.professor.zerion.android.attachment
				.AttachmentDocuments.pickerTypes());
	}

	@Override
	public void onVaultDocumentsSelected() {
		Intent intent = new Intent(this, VaultActivity.class);
		intent.putExtra(VaultActivity.EXTRA_PICKER_MODE, true);
		intent.putExtra(VaultActivity.EXTRA_PICKER_TYPE, VaultActivity.PICKER_TYPE_DOCUMENTS);
		startActivityForResult(intent, REQUEST_VAULT_DOCUMENTS);
	}

	@Override
	public void onStickersSelected() {
		if (!requireVerifiedToSendMedia()) return;
		com.professor.zerion.android.sticker.StickerPickerDialog dialog =
				com.professor.zerion.android.sticker.StickerPickerDialog
						.newInstance();
		dialog.show(getSupportFragmentManager(), "sticker_picker");
	}

	@Override
	public void onStickerEmojiPicked(String emoji) {

		Long timerObj = viewModel.getAutoDeleteTimer().getValue();
		long timer = timerObj == null ? NO_AUTO_DELETE_TIMER : timerObj;
		viewModel.sendMessage(emoji, java.util.Collections.emptyList(),
				timer, null);
	}

	@Override
	public void onCustomStickerPicked(byte[] pngBytes) {
		com.professor.zerion.android.sticker.StickerSendTask task =
				new com.professor.zerion.android.sticker.StickerSendTask(
						ioExecutor, messagingManager);
		task.send(this, viewModel.getMessagingGroupId(), pngBytes,
				new com.professor.zerion.android.sticker.StickerSendTask.Callback() {
					@Override
					public void onStickerHeaderReady(
							org.zerionproject.app.api.attachment.AttachmentHeader h) {
						if (isFinishing() || isDestroyed()) return;
						Long t = viewModel.getAutoDeleteTimer().getValue();
						long timer = t == null ? NO_AUTO_DELETE_TIMER : t;
						viewModel.sendMessage(null,
								java.util.Collections.singletonList(h),
								timer, null);
					}

					@Override
					public void onStickerSendFailed(Exception e) {
						if (isFinishing() || isDestroyed()) return;
						Toast.makeText(ConversationActivity.this,
								R.string.sticker_send_failed,
								Toast.LENGTH_SHORT).show();
					}
				});
	}

	@Override
	public List<AttachmentItem> loadAttachmentsForItem(ConversationMessageItem item) {
		if (!item.needsAttachmentLoading()) {
			return item.getAttachments();
		}

		PrivateMessageHeader header = item.getHeader();
		if (header != null) {
			List<AttachmentItem> attachments = getAttachmentItems(header);
			item.setAttachments(attachments);
			return attachments;
		}
		return item.getAttachments();
	}

	private void startVoiceRecording() {
		if (voiceHoldButton != null) voiceHoldButton.onPermissionGranted();
	}

	@Override
	public void onRecordingComplete() {
	}

	@Override
	public void onRecordingCancelled() {
	}

	@Override
	public void onRecordingError(Exception e) {
		runOnUiThread(() -> {
			String errorMessage =
					e instanceof VoiceRecordingController.RecordingMessage
							? e.getMessage() : null;
			if (errorMessage == null || errorMessage.isEmpty()) {
				errorMessage = getString(R.string.voice_message_error);
			}
			Snackbar.make(list, errorMessage, Snackbar.LENGTH_LONG).show();
		});
	}

	@Override
	public org.zerionproject.core.api.sync.GroupId getGroupIdForRecording() {
		return viewModel.prepareVoiceRecording();
	}

	@Override
	public com.professor.zerion.android.conversation.voice.VoiceMemoKeys
			getVoiceMemoKeys() {
		return viewModel.voiceMemoKeys();
	}

	@Override
	public void onEncryptionInit(byte[] iv, byte[] sessionKey,
			long timestamp) {
		viewModel.onEncryptionInit(iv, sessionKey, timestamp);
	}

	@Override
	public void onEncryptedChunk(byte[] encrypted, int len, byte[] tagPart) {
		viewModel.appendEncryptedAudioChunk(encrypted, len, tagPart);
	}

	@Override
	public void onEncryptionFinal(byte[] globalMAC, int totalDurationMs, int chunkCount) {
		viewModel.finalizeEncryptedVoiceMessage(globalMAC, totalDurationMs, chunkCount);
	}

	@Override
	public void cancelVoiceRecordingInViewModel() {
		viewModel.cancelVoiceRecording();
	}

	@Override
	public void onAttachmentRecordingComplete(java.io.File audioFile, int durationMs, String mimeType) {
		int seconds = durationMs / 1000;
		String message = getString(R.string.voice_message) + " (" + seconds + "s)";
		Snackbar.make(list, message, Snackbar.LENGTH_SHORT).show();
	}

	@Override
	public void storeVoiceAttachment(android.net.Uri audioUri) {
		viewModel.storeVoiceAttachment(audioUri).observe(this, result -> {
			if (result != null && result.isFinished()) {
				boolean hasErrors = false;
				for (com.professor.zerion.android.attachment.AttachmentItemResult itemResult : result.getItemResults()) {
					if (itemResult.hasError()) {
						hasErrors = true;
						String errorMsg = itemResult.getErrorMsg();
						if (errorMsg != null) {
							Snackbar.make(list, errorMsg, Snackbar.LENGTH_LONG).show();
						}
						break;
					}
				}

				if (!hasErrors) {
					Long timerValue = viewModel.getAutoDeleteTimer().getValue();
					long expectedTimer = timerValue != null ? timerValue : 0L;
					viewModel.sendVoiceAttachment(expectedTimer).observe(this, sendState -> {
						if (sendState == com.professor.zerion.android.view.TextSendController.SendState.SENT) {
						} else if (sendState == com.professor.zerion.android.view.TextSendController.SendState.ERROR) {
							Snackbar.make(list, R.string.voice_message_error, Snackbar.LENGTH_LONG).show();
						}
					});
				}
			}
		});
	}

	private void showDisappearingMessagesDialog() {
		DisappearingTimers.showChatTimerDialog(this,
				viewModel.getAutoDeleteTimer().getValue(),
				viewModel::setAutoDeleteTimer);
	}

	private void askToClearChat() {
		new ConfirmSheet(this)
				.icon(R.drawable.ic_delete, true)
				.title(getString(R.string.clear_chat_dialog_title))
				.message(getString(R.string.clear_chat_dialog_message))
				.danger(R.string.clear_chat, viewModel::clearChat)
				.secondary(R.string.cancel, null)
				.show();
	}

	private void askToRemoveContact() {
		CharSequence name = contactNameForSheets();
		new ConfirmSheet(this)
				.icon(R.drawable.ic_close, true)
				.title(getString(R.string.delete_contact_title, name))
				.message(getString(R.string.delete_contact_message, name))
				.danger(R.string.delete_contact, viewModel::removeContact)
				.secondary(R.string.clear_chat_instead, this::askToClearChat)
				.show();
	}

	private CharSequence contactNameForSheets() {
		CharSequence shown = toolbarTitle == null ? null
				: toolbarTitle.getText();
		if (shown == null || shown.length() == 0) {
			return getString(R.string.delete_contact_fallback_name);
		}
		return shown;
	}

	private void showKeysSheet(boolean outOfSync) {
		new ConfirmSheet(this)
				.icon(R.drawable.ic_key, false)
				.title(getString(outOfSync
						? R.string.identity_keys_out_of_sync_title
						: R.string.identity_keys_not_renewing_title))
				.message(getString(outOfSync
						? R.string.identity_keys_out_of_sync_message
						: R.string.identity_keys_not_renewing_message))
				.note(getString(R.string.identity_readd_contact_hint))
				.primary(R.string.identity_exchange_links_again,
						this::exchangeLinksAgain)
				.secondary(R.string.restore_pause_not_now, null)
				.show();
	}

	private void exchangeLinksAgain() {
		Intent i = new Intent(this, AddContactActivity.class);
		i.putExtra(AddContactActivity.EXTRA_RE_ADD_CONTACT, true);
		startActivity(i);
	}

	private String selectedText() {
		StringBuilder sb = new StringBuilder();
		for (ConversationItem item : selectedItems()) {
			String text = copyableText(item);
			if (text == null) continue;
			if (sb.length() > 0) sb.append("\n");
			sb.append(text);
		}
		return sb.toString();
	}

	@UiThread
	private void copySelectedMessages() {
		String sb = selectedText();
		if (sb.length() > 0) {
			com.professor.zerion.android.util.SecureClipboard.copy(this,
					"message", sb.toString());
			Snackbar.make(list, R.string.copied_to_clipboard,
					Snackbar.LENGTH_SHORT).show();
		}
		finishSelection();
	}

	@UiThread
	private void reactToSelectedMessage() {
		ConversationItem item = singleSelected();
		if (!(item instanceof ConversationMessageItem)) return;
		finishSelection();
		onReactionClicked(item);
	}

	@UiThread
	private void forwardSelectedMessages() {
		String rawText = selectedText();
		finishSelection();
		if (rawText.isEmpty()) return;
		textForwarder.pickAndForward(this, rawText, contactId);
	}

	private void deleteSelectedMessages() {
		Collection<MessageId> selected = getSelection();
		if (selected.isEmpty()) return;

		String question = getResources().getQuantityString(
				R.plurals.conversation_delete_message, selected.size(),
				selected.size());
		SecureAlertDialogBuilder dialog = new SecureAlertDialogBuilder(this);
		dialog.setTitle(R.string.conversation_delete_title);
		if (canDeleteSelectionForEveryone()) {
			dialog.setMessage(question + "\n\n"
					+ getString(R.string.delete_for_everyone_explained));
			dialog.setPositiveButton(R.string.delete_for_everyone,
					(d, which) -> {
						finishSelection();
						viewModel.deleteForEveryone(selected);
					});
			dialog.setNeutralButton(R.string.delete_for_me, (d, which) -> {
				finishSelection();
				viewModel.deleteMessages(selected);
			});
		} else {
			dialog.setMessage(question);
			dialog.setPositiveButton(R.string.conversation_delete_action,
					(d, which) -> {
						finishSelection();
						viewModel.deleteMessages(selected);
					});
		}
		dialog.setNegativeButton(android.R.string.cancel, null);
		dialog.show();
	}

	private void onImagesChosen(@Nullable List<Uri> uris) {
		uris = com.professor.zerion.android.util.PickedUris.accept(this,
				uris);
		if (uris.isEmpty()) return;

		if (uris.size() > MAX_ATTACHMENTS_PER_MESSAGE) {
			new ZerionSnackbarBuilder()
					.make(list, getString(R.string.max_attachments_allowed, MAX_ATTACHMENTS_PER_MESSAGE),
							Snackbar.LENGTH_SHORT)
					.show();
			uris = uris.subList(0, MAX_ATTACHMENTS_PER_MESSAGE);
		}

		if (viewModel.isOfflineMode()) {
			for (Uri uri : uris) {
				if (com.professor.zerion.android.attachment.AttachmentDocuments
						.sendType(getContentResolver().getType(uri)) != null) {
					showMeshNotice(R.string.document_mesh_not_supported);
				} else {
					sendMeshImageAsync(uri, false);
				}
			}
			return;
		}

		if (!(sendController instanceof TextAttachmentController)) return;
		List<Uri> picked = uris;
		com.professor.zerion.android.attachment.PdfSendNotice.confirm(this,
				picked, () -> ((TextAttachmentController) sendController)
						.onImageReceived(picked));
	}

	private void sendMeshImageAsync(Uri uri, boolean deleteSource) {
		ioExecutor.execute(() -> {
			byte[] jpeg = recompressForMesh(uri);
			if (jpeg != null) {
				viewModel.sendMeshPhoto(jpeg, "image/jpeg");
				runOnUiThreadUnlessDestroyed(this::hideMeshNotice);
			} else {
				runOnUiThreadUnlessDestroyed(() -> showMeshNotice(
						R.string.image_mesh_not_supported));
			}
			if (deleteSource) {
				try {
					getContentResolver().delete(uri, null, null);
				} catch (Exception e) {
				}
			}
		});
	}

	@Nullable
	private android.graphics.Bitmap decodeBoundedForMesh(Uri uri, int maxDim) {
		android.graphics.BitmapFactory.Options bounds =
				new android.graphics.BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		try (java.io.InputStream is =
				getContentResolver().openInputStream(uri)) {
			android.graphics.BitmapFactory.decodeStream(is, null, bounds);
		} catch (Exception e) {
			return null;
		}
		int longest = Math.max(bounds.outWidth, bounds.outHeight);
		if (longest <= 0) return null;
		int sample = 1;
		while (longest / sample > maxDim * 2) sample *= 2;
		android.graphics.BitmapFactory.Options opts =
				new android.graphics.BitmapFactory.Options();
		opts.inSampleSize = sample;
		try {
			return com.professor.zerion.android.attachment.ImageOrientation
					.decodeUpright(getContentResolver(), uri, opts);
		} catch (Exception e) {
			return null;
		}
	}

	@Nullable
	private byte[] recompressForMesh(Uri uri) {
		int maxDim = 1280;
		android.graphics.Bitmap bmp = decodeBoundedForMesh(uri, maxDim);
		if (bmp == null) return null;
		int cap = com.professor.zerion.android.mesh.MeshAttachmentSender
				.MAX_MESH_PHOTO_BYTES;
		for (int attempt = 0; attempt < 5 && maxDim >= 200; attempt++) {
			int w = bmp.getWidth(), h = bmp.getHeight();
			int longest = Math.max(w, h);
			android.graphics.Bitmap scaled = bmp;
			if (longest > maxDim) {
				float s = (float) maxDim / longest;
				scaled = android.graphics.Bitmap.createScaledBitmap(bmp,
						Math.max(1, Math.round(w * s)),
						Math.max(1, Math.round(h * s)), true);
			}
			for (int quality = 85; quality >= 30; quality -= 15) {
				java.io.ByteArrayOutputStream bos =
						new java.io.ByteArrayOutputStream();
				scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG,
						quality, bos);
				byte[] out;
				try {
					out = com.professor.zerion.android.attachment.ImageScrubber
							.scrub(bos.toByteArray());
				} catch (java.io.IOException e) {
					return null;
				}
				if (out.length <= cap) return out;
			}
			maxDim /= 2;
		}
		return null;
	}

	private void onAddedPrivateMessage(PrivateMessageHeader h) {
		ConversationItem item = h.accept(visitor);
		if (item != null) {
			runOnUiThreadUnlessDestroyed(() -> {
				adapter.addOrRefresh(item);
				scrollToBottom();
				updateWaitingBanner();
			});
		}
	}

	private void showImageOnboarding() {
		if (sendController instanceof TextAttachmentController) {
			((TextAttachmentController) sendController).showImageOnboarding(this);
		}
	}

	@Override
	public void onMessageLongClick(ConversationItem item) {
		if (tracker == null) addSelectionTracker();
		if (tracker != null) {
			int position = adapter.findItemPosition(item);
			if (position != INVALID_POSITION) {
				String key = adapter.getItemKey(position);
				if (key != null) {
					tracker.select(key);
				}
			}
		}
	}

	@Override
	public void onMessageClick(ConversationItem item) {
		if (tracker == null || !tracker.hasSelection()) return;
		int position = adapter.findItemPosition(item);
		if (position == INVALID_POSITION) return;
		String key = adapter.getItemKey(position);
		if (key == null) return;
		if (tracker.isSelected(key)) tracker.deselect(key);
		else tracker.select(key);
	}

	private static final String[] REACTION_EMOJIS = {
			"\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02",
			"\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE21"
	};

	@Override
	public void onReactionClicked(ConversationItem item) {
		ReactionSheet.show(this, REACTION_EMOJIS, emoji ->
				viewModel.sendReaction(item.getId(), emoji));
	}

	@Override
	public void onSecretNoteRevealed(MessageId messageId,
			int countdownSeconds) {
		getWindow().addFlags(
				android.view.WindowManager.LayoutParams.FLAG_SECURE);
		viewModel.startSecretNoteCountdown(messageId, countdownSeconds);
	}

	@Override
	public void onViewOnceClicked(ConversationViewOnceItem item) {
		if (!item.canOpen()) return;
		if (viewOnceNotice != null && viewOnceNotice.isShowing()) return;
		if (!viewModel.isViewOnceNoticeDue()) {
			viewModel.openViewOnce(item.getId());
			return;
		}
		viewOnceNotice = new SecureAlertDialogBuilder(this)
				.setTitle(R.string.view_once)
				.setMessage(R.string.view_once_notice)
				.setPositiveButton(R.string.ok, (d, w) -> {
					viewModel.markViewOnceNoticeShown();
					viewModel.openViewOnce(item.getId());
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void onViewOnceReady(ConversationViewModel.ViewOnceResult result) {
		ViewOnceMedia media = result.media;
		if (media == null) {
			Toast.makeText(this, R.string.grouptr_attach_read_failed,
					Toast.LENGTH_SHORT).show();
			return;
		}
		markViewOnceOpened(result.messageId);
		if (isFinishing() || isDestroyed() || !getLifecycle()
				.getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
			media.wipe();
			Toast.makeText(this, R.string.view_once_missed,
					Toast.LENGTH_LONG).show();
			return;
		}
		String name = viewModel.getContactDisplayName().getValue();
		ConversationItem item = adapter.getItemAt(
				adapter.getPositionOfMessage(result.messageId));
		MediaViewer.Item shown = new MediaViewer.Item(media.getData(),
				media.getContentType())
				.titled(name == null ? "" : name,
						item == null ? 0L : item.getTime())
				.once()
				.taken();
		boolean opened = media.isVideo()
				? MediaViewer.playVideo(this, ioExecutor, shown)
				: MediaViewer.showImage(this, ioExecutor, shown);
		if (!opened) {
			media.wipe();
			Toast.makeText(this, media.isVideo()
					? R.string.video_playback_error
					: R.string.grouptr_attach_read_failed,
					Toast.LENGTH_SHORT).show();
		}
	}

	private void markViewOnceOpened(MessageId id) {
		int position = adapter.getPositionOfMessage(id);
		ConversationItem item = adapter.getItemAt(position);
		if (item instanceof ConversationViewOnceItem
				&& !((ConversationViewOnceItem) item).isOpened()) {
			((ConversationViewOnceItem) item).markOpened();
			adapter.notifyItemChanged(position);
		}
	}

	@Override
	public void onSecretNoteOpened(MessageId messageId) {
		textCache.remove(messageId);
		viewModel.deleteMessages(java.util.Collections.singleton(messageId));
	}

	static boolean secretNoteTooLong(String text) {
		return org.zerionproject.core.util.StringUtils.utf8IsTooLong(
				ConversationSecretNoteItem.wrapContent(text, 43200),
				MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH);
	}

	@UiThread
	private void applyReactionsToItems(
			Map<MessageId, Map<String, Integer>> reactions) {
		for (int i = 0; i < adapter.getItemCount(); i++) {
			ConversationItem item = adapter.getItemAt(i);
			if (item == null) continue;
			Map<String, Integer> msgReactions = reactions.get(item.getId());
			if (msgReactions != null) {
				item.getReactions().clear();
				item.getReactions().putAll(msgReactions);
				adapter.notifyItemChanged(i);
			} else if (item.hasReactions()) {

				item.getReactions().clear();
				adapter.notifyItemChanged(i);
			}
		}
	}

	@UiThread
	private void applyLinkPreviewsToItems(
			Map<MessageId, org.zerionproject.app.api.messaging.LinkPreview> previews) {
		for (int i = 0; i < adapter.getItemCount(); i++) {
			ConversationItem item = adapter.getItemAt(i);
			if (item == null) continue;
			org.zerionproject.app.api.messaging.LinkPreview preview =
					previews.get(item.getId());
			if (preview != null) {
				item.setLinkPreview(preview);
				adapter.notifyItemChanged(i);
			}
		}
	}

	@Override
	public void respondToRequest(ConversationRequestItem item, boolean accept) {
		ConversationRequestItem.RequestType kind = item.getRequestType();
		byte[] invitedTo = item.getGrouptrGid();
		boolean groupInvite = kind == ConversationRequestItem.RequestType.GROUPTR
				|| kind == ConversationRequestItem.RequestType.GROUPTR_MEMBER;
		if (!accept || !groupInvite || invitedTo == null) {
			answerRequest(item, accept, null);
			return;
		}
		boolean fromMember =
				kind == ConversationRequestItem.RequestType.GROUPTR_MEMBER;
		dbExecutor.execute(() -> {
			boolean available;
			try {
				available = groupTrManager.canAcceptIncognito(invitedTo,
						fromMember);
			} catch (DbException e) {
				available = false;
			}
			boolean incognitoAvailable = available;
			runOnUiThread(() -> {
				if (isFinishing() || isDestroyed()) return;
				com.professor.zerion.android.grouptr.GroupTrIncognitoPicker
						.askToJoin(this, null, incognitoAvailable,
								name -> answerRequest(item, true, name));
			});
		});
	}

	private void answerRequest(ConversationRequestItem item, boolean accept,
			@Nullable String incognitoName) {
		item.setAnswered();
		SessionId sessionId = item.getSessionId();
		ConversationRequestItem.RequestType type = item.getRequestType();
		final byte[] grouptrGid = item.getGrouptrGid();
		final GroupId messageGroupId = item.getGroupId();
		final MessageId messageId = item.getId();

		final boolean memberInvite =
				type == ConversationRequestItem.RequestType.GROUPTR_MEMBER;
		dbExecutor.execute(() -> {
			try {
				if (type == ConversationRequestItem.RequestType.GROUPTR
						|| memberInvite) {
					if (grouptrGid == null) {
						revertRequestAnswer(item);
						return;
					}
					if (memberInvite && accept) {
						groupTrManager.acceptMemberInvite(grouptrGid,
								contactId, incognitoName);
					} else if (memberInvite) {
						groupTrManager.declineMemberInvite(grouptrGid,
								contactId);
					} else if (accept) {
						groupTrManager.acceptInvite(grouptrGid, incognitoName);
					} else {
						groupTrManager.declineInvite(grouptrGid);
					}
					try {
						conversationManager.setReadFlag(messageGroupId,
								messageId, true);
					} catch (DbException ignored) {
					}
				} else if (type == ConversationRequestItem.RequestType.INTRODUCTION) {
					if (sessionId == null) {
						revertRequestAnswer(item);
						return;
					}
					introductionManager.respondToIntroduction(contactId, sessionId, accept);
				}
				runOnUiThread(() -> {
					if (memberInvite) {
						Snackbar.make(list, accept
										? R.string.grouptr_member_invite_accepted
										: R.string.groups_invitations_declined,
								Snackbar.LENGTH_LONG).show();
					} else if (type
							== ConversationRequestItem.RequestType.GROUPTR) {
						Snackbar.make(list,
								accept ? R.string.groups_invitations_joined
										: R.string.groups_invitations_declined,
								Snackbar.LENGTH_SHORT).show();
					}
					adapter.notifyDataSetChanged();
				});
			} catch (org.zerionproject.app.api.grouptr.GroupTrAuthException e) {
				if (memberInvite && (e.getReason()
						== org.zerionproject.app.api.grouptr
						.GroupTrAuthException.Reason.INVITE_EXPIRED
						|| e.getReason() == org.zerionproject.app.api.grouptr
						.GroupTrAuthException.Reason
						.MEMBER_INVITES_UNAVAILABLE)) {
					try {
						conversationManager.setReadFlag(messageGroupId,
								messageId, true);
					} catch (DbException ignored) {
					}
					runOnUiThread(() -> {
						adapter.notifyDataSetChanged();
						Snackbar.make(list,
								R.string.grouptr_member_invite_unavailable,
								Snackbar.LENGTH_LONG).show();
					});
				} else if (e.getReason() == org.zerionproject.app.api.grouptr
						.GroupTrAuthException.Reason.INCOGNITO_NOT_SUPPORTED) {
					runOnUiThread(() -> {
						item.setAnswered(false);
						adapter.notifyDataSetChanged();
						Snackbar.make(list,
								R.string.grouptr_incognito_new_groups_only,
								Snackbar.LENGTH_LONG).show();
					});
				} else if (e.getReason() == org.zerionproject.app.api.grouptr
						.GroupTrAuthException.Reason.INVITE_EXPIRED) {
					runOnUiThread(() -> {
						adapter.notifyDataSetChanged();
						Snackbar.make(list, R.string.grouptr_invite_expired,
								Snackbar.LENGTH_LONG).show();
					});
				} else {
					runOnUiThread(() -> {
						item.setAnswered(false);
						adapter.notifyDataSetChanged();
						handleException(e);
					});
				}
			} catch (DbException e) {
				runOnUiThread(() -> {
					item.setAnswered(false);
					adapter.notifyDataSetChanged();
					handleException(e);
				});
			}
		});
	}

	private void revertRequestAnswer(ConversationRequestItem item) {
		runOnUiThread(() -> {
			item.setAnswered(false);
			adapter.notifyDataSetChanged();
		});
	}

	@Override
	public void openRequestedShareable(ConversationRequestItem item) {
		if (item.getRequestType() == ConversationRequestItem.RequestType.GROUPTR
				|| item.getRequestType()
				== ConversationRequestItem.RequestType.GROUPTR_MEMBER) {
			byte[] grouptrGid = item.getGrouptrGid();
			if (grouptrGid != null) {
				startActivity(com.professor.zerion.android.grouptr
						.GroupTrConversationActivity
						.intent(this, grouptrGid));
			}
		}
	}

	@Override
	public void onAttachmentClicked(View view, ConversationMessageItem messageItem,
			AttachmentItem attachmentItem) {
		if (attachmentItem.getState() != AttachmentItem.State.ERROR) {
			if (attachmentItem.isDocument()) {
				DocumentOpener.open(this, dbExecutor, attachmentRetriever,
						attachmentItem.getHeader());
			} else if (attachmentItem.isVideo()) {
				if (messageItem.isIncoming() && ImageViewHolder.videoOpened(
						messageItem.getId(), attachmentItem)) {
					int position = adapter.getPositionOfMessage(
							messageItem.getId());
					if (position != RecyclerView.NO_POSITION) {
						adapter.notifyItemChanged(position);
					}
				}
				Intent intent = new Intent(this, VideoPlayerActivity.class);
				intent.putExtra(VideoPlayerActivity.ATTACHMENT, attachmentItem);
				intent.putExtra(VideoPlayerActivity.ITEM_ID, messageItem.getId().getBytes());
				startActivity(intent);
			} else {
				Intent intent = new Intent(this, ImageActivity.class);
				intent.putExtra(CONTACT_ID, contactId.getInt());
				String imgName = messageItem.isIncoming()
						? viewModel.getContactDisplayName().getValue()
						: getString(R.string.you);
				intent.putExtra(NAME, imgName != null ? imgName : "");
				intent.putExtra(ITEM_ID, messageItem.getId().getBytes());
				intent.putExtra(DATE, messageItem.getTime());
				ArrayList<AttachmentItem> images = new ArrayList<>();
				for (AttachmentItem a : messageItem.getAttachments()) {
					if (!a.isDocument()) images.add(a);
				}
				intent.putExtra(ATTACHMENT_POSITION,
						images.indexOf(attachmentItem));
				intent.putParcelableArrayListExtra(ATTACHMENTS, images);

				ActivityOptionsCompat options =
						makeSceneTransitionAnimation(this, view, "image");
				startActivity(intent, options.toBundle());
			}
		}
	}

	@Override
	public void onAutoDeleteTimerNoticeClicked() {
		openContactInfo();
	}

	private void handleSecurityException(Exception e) {
		Thread.UncaughtExceptionHandler handler = Thread.getDefaultUncaughtExceptionHandler();
		if (handler != null && e instanceof RuntimeException) {
			handler.uncaughtException(Thread.currentThread(), e);
		}
	}

	private boolean lastSearchHadResults = false;
	private boolean searchFromSubmit = false;

	@UiThread
	private void performMessageSearch(String query) {
		searchMatchPositions.clear();
		searchMatchIndex = -1;
		adapter.setHighlightedPosition(-1);

		if (query.isEmpty()) return;

		String lowerQuery = query.toLowerCase(java.util.Locale.ROOT);
		for (int i = 0; i < adapter.getItemCount(); i++) {
			ConversationItem item = adapter.getItemAt(i);
			if (item == null) continue;
			String text = item.getText();
			if (text != null &&
					text.toLowerCase(java.util.Locale.ROOT)
							.contains(lowerQuery)) {
				searchMatchPositions.add(i);
			}
		}

		if (!searchMatchPositions.isEmpty()) {
			searchMatchIndex = 0;
			scrollToSearchMatch();
			lastSearchHadResults = true;
		} else {
			if (lastSearchHadResults || searchFromSubmit) {
				Toast.makeText(this, R.string.search_no_results,
						Toast.LENGTH_SHORT).show();
			}
			lastSearchHadResults = false;
		}
	}

	@UiThread
	private void navigateSearchNext() {
		if (searchMatchPositions.isEmpty()) return;
		searchMatchIndex = (searchMatchIndex + 1)
				% searchMatchPositions.size();
		scrollToSearchMatch();
	}

	@UiThread
	private void scrollToSearchMatch() {
		if (searchMatchIndex < 0 ||
				searchMatchIndex >= searchMatchPositions.size()) return;
		int position = searchMatchPositions.get(searchMatchIndex);
		if (position >= adapter.getItemCount()) {

			clearSearchHighlight();
			return;
		}
		adapter.setHighlightedPosition(position);
		layoutManager.scrollToPositionWithOffset(position,
				list.getRecyclerView().getHeight() / 3);
	}

	private final Runnable clearQuoteHighlight = () -> {
		if (searchMatchPositions.isEmpty()) adapter.setHighlightedPosition(-1);
	};

	@Override
	public void onQuoteClicked(MessageId quoted) {
		int position = adapter.getPositionOfMessage(quoted);
		if (position < 0) {
			Toast.makeText(this, R.string.reply_original_unavailable,
					Toast.LENGTH_SHORT).show();
			return;
		}
		View recycler = list.getRecyclerView();
		layoutManager.scrollToPositionWithOffset(position,
				recycler.getHeight() / 3);
		if (!searchMatchPositions.isEmpty()) return;
		adapter.setHighlightedPosition(position);
		recycler.removeCallbacks(clearQuoteHighlight);
		recycler.postDelayed(clearQuoteHighlight, QUOTE_HIGHLIGHT_MS);
	}

	@UiThread
	private void clearSearchHighlight() {
		searchMatchPositions.clear();
		searchMatchIndex = -1;
		adapter.setHighlightedPosition(-1);
	}
}