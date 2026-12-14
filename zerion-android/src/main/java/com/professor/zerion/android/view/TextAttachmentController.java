package com.professor.zerion.android.view;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;
import android.widget.CompoundButton;
import android.widget.Toast;

import com.professor.zerion.R;
import com.professor.zerion.android.attachment.AttachmentItemResult;
import com.professor.zerion.android.attachment.AttachmentManager;
import com.professor.zerion.android.attachment.AttachmentResult;
import com.professor.zerion.android.attachment.MediaRefusalDialog;
import com.professor.zerion.android.view.ImagePreview.ImagePreviewListener;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.app.api.messaging.ViewOnceMedia;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import androidx.annotation.Nullable;
import androidx.annotation.UiThread;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.android.util.ActionSheet;
import androidx.customview.view.AbsSavedState;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.vectordrawable.graphics.drawable.VectorDrawableCompat;
import uk.co.samuelwall.materialtaptargetprompt.MaterialTapTargetPrompt;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static android.widget.Toast.LENGTH_LONG;
import static androidx.core.content.ContextCompat.getColor;
import static androidx.customview.view.AbsSavedState.EMPTY_STATE;
import static androidx.lifecycle.Lifecycle.State.DESTROYED;
import static com.professor.zerion.android.util.UiUtils.resolveColorAttribute;
import static com.professor.zerion.android.view.TextSendController.SendState.SENT;
import static org.zerionproject.app.api.autodelete.AutoDeleteConstants.NO_AUTO_DELETE_TIMER;
import static org.zerionproject.app.api.messaging.MessagingConstants.MAX_ATTACHMENTS_PER_MESSAGE;

@UiThread
@NotNullByDefault
public class TextAttachmentController extends TextSendController
		implements ImagePreviewListener {

	private final ImagePreview imagePreview;
	private final AttachmentListener attachmentListener;
	private final CompositeSendButton sendButton;
	private final AttachmentManager attachmentManager;

	private final List<Uri> imageUris = new ArrayList<>();
	private boolean loadingUris = false;
	private final CompoundButton viewOnceToggle;
	private boolean viewOnceAvailable = false;
	private boolean viewOnceOffline = false;

	public TextAttachmentController(TextInputView v, ImagePreview imagePreview,
			AttachmentListener attachmentListener,
			AttachmentManager attachmentManager) {
		super(v, attachmentListener, false);
		this.attachmentListener = attachmentListener;
		this.imagePreview = imagePreview;
		this.attachmentManager = attachmentManager;
		this.imagePreview.setImagePreviewListener(this);
		viewOnceToggle = imagePreview.findViewById(R.id.viewOnceToggle);
		viewOnceToggle.setOnCheckedChangeListener((b, checked) -> {
			if (checked && !textIsEmpty) {
				b.setChecked(false);
				return;
			}
			updateViewState();
		});

		sendButton = (CompositeSendButton) compositeSendButton;
		sendButton.setOnAttachmentClickListener(view -> onImageButtonClicked());
		sendButton.setOnSendLongClickListener(view -> {
			if (!isSecretNoteMode()) showDisappearingTimerPopup();
			return true;
		});
	}

	public void setOnAttachmentClickListener(android.view.View.OnClickListener listener) {
		sendButton.setOnAttachmentClickListener(listener);
	}

	public void setOnVoiceClickListener(android.view.View.OnClickListener listener) {
		sendButton.setOnVoiceClickListener(listener);
	}

	public void setViewOnceAvailable(boolean available, boolean offline) {
		viewOnceAvailable = available;
		viewOnceOffline = offline;
		viewOnceToggle.setText(offline ? R.string.view_once_offline
				: R.string.view_once);
		updateViewState();
	}

	boolean isViewOnceOffered() {
		if (!viewOnceAvailable || viewOnceOffline || loadingUris
				|| imageUris.size() != 1
				|| !attachmentManager.hasValidAttachments()) {
			return false;
		}
		List<AttachmentHeader> headers =
				attachmentManager.getAttachmentHeadersForSending();
		return headers.size() == 1
				&& ViewOnceMedia.isAllowedType(headers.get(0).getContentType());
	}

	boolean isViewOnceChosen() {
		return viewOnceToggle.isChecked() && isViewOnceOffered();
	}

	private void updateViewOnceToggle() {
		boolean offered = isViewOnceOffered();
		boolean shown = offered || (viewOnceOffline && viewOnceAvailable
				&& imageUris.size() == 1 && !loadingUris);
		if (!offered || !textIsEmpty) viewOnceToggle.setChecked(false);
		viewOnceToggle.setVisibility(shown ? VISIBLE : GONE);
		viewOnceToggle.setEnabled(offered
				&& (textIsEmpty || viewOnceToggle.isChecked()));
	}

	@Override
	public void onTextIsEmptyChanged(boolean isEmpty) {
		if (!isEmpty && viewOnceToggle.isChecked()) {
			textInput.post(textInput::clearText);
			return;
		}
		super.onTextIsEmptyChanged(isEmpty);
	}

	@Override
	protected void updateViewState() {
		if (viewOnceToggle != null) {
			updateViewOnceToggle();
			textInput.setLocked(viewOnceToggle.isChecked());
		}
		super.updateViewState();
		if (loadingUris) {
			sendButton.showProgress(true);
		} else if (imageUris.isEmpty()) {
			sendButton.showProgress(false);
			sendButton.showImageButton(textIsEmpty, isSendButtonEnabled());
		} else {
			sendButton.showProgress(false);
			sendButton.showImageButton(false, isSendButtonEnabled());
		}
	}

	@Override
	protected boolean isTextInputEnabled() {
		return super.isTextInputEnabled() && !loadingUris
				&& (viewOnceToggle == null || !viewOnceToggle.isChecked());
	}

	@Override
	protected boolean isSendButtonEnabled() {
		return super.isSendButtonEnabled() && !loadingUris;
	}

	public boolean hasAttachments() {
		return loadingUris || !imageUris.isEmpty();
	}

	@Override
	protected boolean isBombVisible() {
		if (isSecretNoteMode()) return false;
		boolean hasOneTimeTimer = expectedTimer != -1L;
		return (super.isBombVisible() || hasOneTimeTimer) && (!textIsEmpty || !imageUris.isEmpty());
	}

	@Override
	protected CharSequence getCurrentTextHint() {
		if (isSecretNoteMode()) {
			return super.getCurrentTextHint();
		} else if (viewOnceToggle != null && viewOnceToggle.isChecked()) {
			return textInput.getContext().getString(R.string.view_once);
		} else if (imageUris.isEmpty()) {
			return super.getCurrentTextHint();
		} else {
			Context ctx = textInput.getContext();
			return ctx.getString(R.string.image_caption_hint);
		}
	}

	@Override
	public void onSendEvent() {
		if (sendAsSecretNote()) return;
		if (canSend()) {
			if (loadingUris) throw new AssertionError();
			if (!imageUris.isEmpty() && !attachmentManager.hasValidAttachments()) {
				onError(null);
				return;
			}
			boolean once = isViewOnceChosen();
			listener.onSendClick(once ? null : textInput.getText(),
					attachmentManager.getAttachmentHeadersForSending(),
					expectedTimer, once)
					.observe(listener, this::onSendStateChanged);
		}
	}

	@Override
	protected void onSendStateChanged(SendState sendState) {
		super.onSendStateChanged(sendState);
		if (sendState == SENT) {
			expectedTimer = NO_AUTO_DELETE_TIMER;
			reset();
		}
	}

	@Override
	protected boolean canSendEmptyText() {
		return !imageUris.isEmpty() && attachmentManager.hasValidAttachments();
	}

	public void setImagesSupported() {
		sendButton.setImagesSupported();
	}

	private void showDisappearingTimerPopup() {
		Context ctx = textInput.getContext();
		String[] timerOptions = {
			ctx.getString(R.string.off),
			"1 " + ctx.getString(R.string.minutes_short),
			"5 " + ctx.getString(R.string.minutes_short),
			"30 " + ctx.getString(R.string.minutes_short),
			"1 " + ctx.getString(R.string.hour_short),
			"8 " + ctx.getString(R.string.hours_short),
			"12 " + ctx.getString(R.string.hours_short),
			"24 " + ctx.getString(R.string.hours_short),
			"1 " + ctx.getString(R.string.week_short),
			"4 " + ctx.getString(R.string.weeks_short)
		};

		long[] timerValues = {
			-1L,
			60 * 1000L,
			5 * 60 * 1000L,
			30 * 60 * 1000L,
			60 * 60 * 1000L,
			8 * 60 * 60 * 1000L,
			12 * 60 * 60 * 1000L,
			24 * 60 * 60 * 1000L,
			7 * 24 * 60 * 60 * 1000L,
			4 * 7 * 24 * 60 * 60 * 1000L
		};

		ActionSheet sheet = new ActionSheet(ctx).title(
				ctx.getString(R.string.disappearing_message_timer_title));
		for (int i = 0; i < timerOptions.length; i++) {
			int which = i;
			sheet.option(timerOptions[i], false,
					() -> {
				expectedTimer = timerValues[which];
				attachmentListener.onDisappearingMessagesTimerChanged(
						timerValues[which]);
				String message = which == 0 ?
					ctx.getString(R.string.disappearing_timer_off) :
					ctx.getString(R.string.disappearing_timer_set, timerOptions[which]);
				Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
				updateViewState();
			});
		}
		sheet.show();
	}

	private void onImageButtonClicked() {
		if (!sendButton.hasImageSupport()) {
			Context ctx = imagePreview.getContext();
			SecureAlertDialogBuilder builder = new SecureAlertDialogBuilder(ctx,
					R.style.OnboardingDialogTheme);
			builder.setTitle(
					ctx.getString(R.string.dialog_title_no_image_support));
			builder.setMessage(
					ctx.getString(R.string.dialog_message_no_image_support));
			builder.setPositiveButton(R.string.got_it, null);
			builder.show();
			return;
		}
		if (attachmentListener.getLifecycle().getCurrentState() != DESTROYED) {
			attachmentListener.onAttachImageClicked();
		}
	}

	@SuppressWarnings("JavadocReference")
	public void onImageReceived(@Nullable List<Uri> newUris) {
		if (newUris == null) return;
		if (loadingUris || !imageUris.isEmpty()) throw new AssertionError();
		onNewUris(false, newUris);
	}

	private void onNewUris(boolean restart, List<Uri> newUris) {
		if (newUris.isEmpty()) return;
		if (loadingUris) throw new AssertionError();
		if (textIsEmpty) onStartingMessage();
		loadingUris = true;
		if (newUris.size() > MAX_ATTACHMENTS_PER_MESSAGE) {
			newUris = newUris.subList(0, MAX_ATTACHMENTS_PER_MESSAGE);
			attachmentListener.onTooManyAttachments();
		}
		imageUris.addAll(newUris);
		updateViewState();
		List<ImagePreviewItem> items = ImagePreviewItem.fromUris(imageUris);
		imagePreview.showPreview(items);
		LiveData<AttachmentResult> result =
				attachmentManager.storeAttachments(imageUris, restart);
		result.observe(attachmentListener, new Observer<AttachmentResult>() {
			@Override
			public void onChanged(@Nullable AttachmentResult attachmentResult) {
				if (attachmentResult == null) {
					result.removeObserver(this);
				} else {
					boolean noError = onNewAttachmentItemResults(
							attachmentResult.getItemResults());
					if (attachmentResult.isFinished()) {
						if (noError) {
							onAllAttachmentsCreated();
						}
						result.removeObserver(this);
					} else if (!noError) {
						result.removeObserver(this);
					}
				}
			}
		});
	}

	private boolean onNewAttachmentItemResults(
			Collection<AttachmentItemResult> itemResults) {
		if (!loadingUris) throw new AssertionError();
		for (AttachmentItemResult result : itemResults) {
			if (result.hasError()) {
				onRefused(result);
				return false;
			} else {
				imagePreview.loadPreviewImage(result);
			}
		}
		return true;
	}

	private void onAllAttachmentsCreated() {
		if (!loadingUris) throw new AssertionError();
		loadingUris = false;
		updateViewState();
	}

	private void reset() {
		imagePreview.setVisibility(GONE);
		imageUris.clear();
		loadingUris = false;
		viewOnceToggle.setChecked(false);
		updateViewState();
	}

	@Override
	public Parcelable onSaveInstanceState(@Nullable Parcelable superState) {
		SavedState state =
				new SavedState(superState == null ? EMPTY_STATE : superState);
		state.imageUris = imageUris;
		return state;
	}

	@Override
	@Nullable
	public Parcelable onRestoreInstanceState(Parcelable inState) {
		SavedState state = (SavedState) inState;
		if (!imageUris.isEmpty()) throw new AssertionError();
		if (state.imageUris != null) onNewUris(true, state.imageUris);
		return state.getSuperState();
	}

	@UiThread
	private void onRefused(AttachmentItemResult result) {
		String errorMsg = result.getErrorMsg();
		if (errorMsg == null) {
			errorMsg = imagePreview.getContext()
					.getString(R.string.image_attach_error);
		}
		MediaRefusalDialog.showReason(textInput.getContext(), errorMsg,
				result.wasNotCleaned(), result.getRefusedType(),
				result.getRefusedSize());
		onCancel();
	}

	@UiThread
	private void onError(@Nullable String errorMsg) {
		if (errorMsg == null) {
			errorMsg = imagePreview.getContext()
					.getString(R.string.image_attach_error);
		}
		Toast.makeText(textInput.getContext(), errorMsg, LENGTH_LONG).show();
		onCancel();
	}

	@Override
	public void onCancel() {
		textInput.clearText();
		attachmentManager.cancel();
		reset();
	}

	public void showImageOnboarding(Activity activity) {
		int color = resolveColorAttribute(activity, R.attr.colorControlNormal);
		Drawable drawable = VectorDrawableCompat
				.create(activity.getResources(), R.drawable.ic_image, null);
		new MaterialTapTargetPrompt.Builder(activity,
				R.style.OnboardingDialogTheme).setTarget(sendButton)
				.setPrimaryText(R.string.dialog_title_image_support)
				.setSecondaryText(R.string.dialog_message_image_support)
				.setBackgroundColour(getColor(activity, R.color.zerion_primary))
				.setIconDrawable(drawable)
				.setIconDrawableColourFilter(color)
				.show();
	}

	private static class SavedState extends AbsSavedState {

		@Nullable
		private List<Uri> imageUris;

		private SavedState(Parcelable superState) {
			super(superState);
		}

		@SuppressWarnings("unchecked")
		private SavedState(Parcel in) {
			super(in);
			imageUris = (List<Uri>) in.readArrayList(Uri.class.getClassLoader());
		}

		@Override
		public void writeToParcel(Parcel out, int flags) {
			super.writeToParcel(out, flags);
			out.writeList(imageUris);
		}

		public static final Creator<SavedState> CREATOR =
				new Creator<SavedState>() {
					@Override
					public SavedState createFromParcel(Parcel in) {
						return new SavedState(in);
					}

					@Override
					public SavedState[] newArray(int size) {
						return new SavedState[size];
					}
				};
	}

	@UiThread
	public interface AttachmentListener extends SendListener {

		void onAttachImageClicked();

		void onTooManyAttachments();

		void onDisappearingMessagesTimerChanged(long timer);
	}
}
