package com.professor.zerion.android.attachment;

import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.NoSuchMessageException;
import org.zerionproject.core.api.sync.MessageId;
import com.professor.zerion.android.attachment.AttachmentItem.State;
import com.professor.zerion.android.attachment.media.ImageHelper;
import com.professor.zerion.android.attachment.media.Size;
import org.zerionproject.app.api.attachment.Attachment;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.app.api.attachment.AttachmentNotYetAvailableException;
import org.zerionproject.app.api.attachment.AttachmentReader;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executor;
import javax.inject.Inject;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.HashSet;
import java.util.Set;

import static java.util.Arrays.asList;
import static java.util.Objects.requireNonNull;
import static org.zerionproject.core.util.AndroidUtils.getSupportedImageContentTypes;
import static org.zerionproject.core.util.IoUtils.tryToClose;
import static com.professor.zerion.android.attachment.AttachmentItem.State.AVAILABLE;
import static com.professor.zerion.android.attachment.AttachmentItem.State.ERROR;
import static com.professor.zerion.android.attachment.AttachmentItem.State.LOADING;
import static com.professor.zerion.android.attachment.AttachmentItem.State.MISSING;

@NotNullByDefault
class AttachmentRetrieverImpl implements AttachmentRetriever {
	private static final Set<String> SUPPORTED_AUDIO_TYPES = new HashSet<>(asList(
			"audio/opus",
			"audio/ogg",
			"audio/aac",
			"audio/mp4",
			"audio/mpeg",
			"audio/3gpp",
			"audio/3gp"
	));

	private static final Set<String> SUPPORTED_VIDEO_TYPES = new HashSet<>(asList(
			"video/mp4",
			"video/3gpp",
			"video/webm",
			"video/x-matroska",
			"video/quicktime",
			"video/mpeg",
			"video/avi"
	));

	@DatabaseExecutor
	private final Executor dbExecutor;
	private final AttachmentReader attachmentReader;
	private final ImageHelper imageHelper;
	private final int defaultSize;
	private final int minWidth, maxWidth;
	private final int minHeight, maxHeight;

	private final ConcurrentMap<MessageId, MutableLiveData<AttachmentItem>>
			itemsWithSize = new ConcurrentHashMap<>();
	private final ConcurrentMap<MessageId, MutableLiveData<AttachmentItem>>
			itemsWithoutSize = new ConcurrentHashMap<>();

	interface ImageGate {

		Size measured(InputStream in) throws java.io.IOException;
	}

	static Size measured(InputStream in) throws java.io.IOException {
		byte[] image = com.professor.zerion.android.untrusted.ReceivedImageGate
				.checked(in);
		long size = com.professor.zerion.android.untrusted.ReceivedImageGate
				.dimensions(image);
		if (size == -1) throw new java.io.IOException("image not measured");
		int width = (int) (size >> 32);
		int height = (int) size;
		boolean turned =
				ImageOrientation.swapsSides(ImageOrientation.of(image));
		String mime = com.professor.zerion.android.untrusted.ReceivedImageGate
				.mimeType(image);
		return turned ? new Size(height, width, mime)
				: new Size(width, height, mime);
	}

	private final ImageGate imageGate;

	@Inject
	AttachmentRetrieverImpl(@DatabaseExecutor Executor dbExecutor,
			AttachmentReader attachmentReader, AttachmentDimensions dimensions,
			ImageHelper imageHelper) {
		this(dbExecutor, attachmentReader, dimensions, imageHelper,
				AttachmentRetrieverImpl::measured);
	}

	AttachmentRetrieverImpl(Executor dbExecutor,
			AttachmentReader attachmentReader, AttachmentDimensions dimensions,
			ImageHelper imageHelper, ImageGate imageGate) {
		this.imageGate = imageGate;
		this.dbExecutor = dbExecutor;
		this.attachmentReader = attachmentReader;
		this.imageHelper = imageHelper;
		defaultSize = dimensions.defaultSize;
		minWidth = dimensions.minWidth;
		maxWidth = dimensions.maxWidth;
		minHeight = dimensions.minHeight;
		maxHeight = dimensions.maxHeight;
	}

	@Override
	public AttachmentReader getAttachmentReader() {
		return attachmentReader;
	}

	@Override
	@DatabaseExecutor
	public Attachment getMessageAttachment(AttachmentHeader h)
			throws DbException {
		return attachmentReader.getAttachment(h);
	}

	@Override
	public List<LiveData<AttachmentItem>> getAttachmentItems(
			PrivateMessageHeader messageHeader) {
		List<AttachmentHeader> headers = messageHeader.getAttachmentHeaders();
		List<LiveData<AttachmentItem>> items = new ArrayList<>(headers.size());
		boolean needsSize = headers.size() == 1;
		List<String> supported = asList(getSupportedImageContentTypes());
		for (AttachmentHeader h : headers) {
			String contentType = h.getContentType();

			String baseType = com.professor.zerion.android.sticker
					.StickerUtils.baseMime(contentType);
			if (SUPPORTED_AUDIO_TYPES.contains(baseType)) {
				AttachmentItem item = new AttachmentItem(h, "", AVAILABLE);
				items.add(new MutableLiveData<>(item));
				continue;
			}
			if (SUPPORTED_VIDEO_TYPES.contains(baseType)) {
				AttachmentItem item = new AttachmentItem(h, defaultSize, defaultSize,
						"mp4", defaultSize, defaultSize, AVAILABLE);
				items.add(new MutableLiveData<>(item));
				continue;
			}
			if (AttachmentDocuments.isDocumentType(baseType)) {
				items.add(new MutableLiveData<>(documentItem(h)));
				continue;
			}
			if (!supported.contains(baseType)) {
				AttachmentItem item = new AttachmentItem(h, "", ERROR);
				items.add(new MutableLiveData<>(item));
				continue;
			}
			MutableLiveData<AttachmentItem> liveData =
					itemsWithSize.get(h.getMessageId());
			if (!needsSize && liveData == null) {
				liveData = itemsWithoutSize.get(h.getMessageId());
			}

			if (liveData == null) {
				AttachmentItem item = new AttachmentItem(h,
						defaultSize, defaultSize, LOADING);
				liveData = new MutableLiveData<>(item);
				MutableLiveData<AttachmentItem> oldLiveData;
				if (needsSize) {
					oldLiveData = itemsWithSize.putIfAbsent(h.getMessageId(),
							liveData);
				} else {
					oldLiveData = itemsWithoutSize.putIfAbsent(h.getMessageId(),
							liveData);
				}
				if (oldLiveData == null) {
					MutableLiveData<AttachmentItem> finalLiveData = liveData;
					dbExecutor.execute(() ->
							loadAttachmentItem(h, needsSize, finalLiveData));
				} else {
					liveData = oldLiveData;
				}
			}
			items.add(liveData);
		}
		return items;
	}

	@Override
	@DatabaseExecutor
	public void cacheAttachmentItemWithSize(MessageId conversationMessageId,
			AttachmentHeader h) throws DbException {
		if (itemsWithSize.containsKey(h.getMessageId())) return;
		try {
			Attachment a = attachmentReader.getAttachment(h);
			AttachmentItem item = createAttachmentItem(a, true);
			MutableLiveData<AttachmentItem> liveData =
					new MutableLiveData<>(item);
			itemsWithSize.putIfAbsent(h.getMessageId(), liveData);
		} catch (NoSuchMessageException e) {
		}
	}

	@Override
	@DatabaseExecutor
	public void loadAttachmentItem(MessageId attachmentId) {
		MutableLiveData<AttachmentItem> liveData;
		boolean needsSize = true;
		liveData = itemsWithSize.get(attachmentId);
		if (liveData == null) {
			needsSize = false;
			liveData = itemsWithoutSize.get(attachmentId);
		}

		if (liveData == null) return;

		AttachmentHeader h = requireNonNull(liveData.getValue()).getHeader();
		loadAttachmentItem(h, needsSize, liveData);
	}

	@DatabaseExecutor
	private void loadAttachmentItem(AttachmentHeader h, boolean needsSize,
			MutableLiveData<AttachmentItem> liveData) {
		Attachment a;
		AttachmentItem item;
		try {
			a = attachmentReader.getAttachment(h);
			item = createAttachmentItem(a, needsSize);
		} catch (NoSuchMessageException e) {
			item = new AttachmentItem(h, defaultSize, defaultSize, MISSING);
		} catch (AttachmentNotYetAvailableException e) {
			item = new AttachmentItem(h, defaultSize, defaultSize, LOADING);
		} catch (DbException e) {
			item = new AttachmentItem(h, "", ERROR);
		}
		liveData.postValue(item);
	}

	@Override
	public AttachmentItem createAttachmentItem(Attachment a,
			boolean needsSize) {
		AttachmentItem item;
		AttachmentHeader h = a.getHeader();
		String contentType = h.getContentType();

		String baseType = com.professor.zerion.android.sticker
				.StickerUtils.baseMime(contentType);

		if (SUPPORTED_AUDIO_TYPES.contains(baseType)) {
			item = new AttachmentItem(h, "", AVAILABLE);
			return item;
		}

		if (SUPPORTED_VIDEO_TYPES.contains(baseType)) {
			item = new AttachmentItem(h, defaultSize, defaultSize,
					"mp4", defaultSize, defaultSize, AVAILABLE);
			return item;
		}

		if (AttachmentDocuments.isDocumentType(baseType)) {
			return documentItem(h);
		}

		if (needsSize) {
			InputStream is = a.getStream();
			Size size;
			try {
				size = imageGate.measured(is);
			} catch (java.io.IOException | RuntimeException
					| OutOfMemoryError e) {
				size = new Size();
			} finally {
				tryToClose(is);
			}
			item = createAttachmentItem(h, size);
		} else {
			String extension =
					imageHelper.getExtensionFromMimeType(baseType);
			State state = AVAILABLE;
			if (extension == null) {
				extension = "";
				state = ERROR;
			}
			item = new AttachmentItem(h, extension, state);
		}
		return item;
	}

	private AttachmentItem documentItem(AttachmentHeader h) {
		String ext = AttachmentDocuments.PDF.equals(
				com.professor.zerion.android.sticker.StickerUtils
						.baseMime(h.getContentType())) ? "pdf" : "txt";
		return new AttachmentItem(h, defaultSize, defaultSize, ext,
				defaultSize, defaultSize, AVAILABLE);
	}

	private AttachmentItem createAttachmentItem(AttachmentHeader h, Size size) {
		Size thumbnailSize =
				new Size(defaultSize, defaultSize, size.getMimeType());
		if (!size.hasError()) {
			thumbnailSize =
					getThumbnailSize(size.getWidth(), size.getHeight(),
							size.getMimeType());
		}
		String extension =
				imageHelper.getExtensionFromMimeType(size.getMimeType());
		boolean hasError = extension == null || size.hasError();

		String wireBase = com.professor.zerion.android.sticker
				.StickerUtils.baseMime(h.getContentType());
		if (!wireBase.equals(size.getMimeType())) {
			hasError = true;
		}
		if (extension == null) extension = "";
		State state = hasError ? ERROR : AVAILABLE;
		return new AttachmentItem(h, size.getWidth(), size.getHeight(),
				extension, thumbnailSize.getWidth(), thumbnailSize.getHeight(),
				state);
	}

	private Size getThumbnailSize(int width, int height, String mimeType) {
		float widthPercentage = maxWidth / (float) width;
		float heightPercentage = maxHeight / (float) height;
		float scaleFactor = Math.min(widthPercentage, heightPercentage);
		if (scaleFactor > 1) scaleFactor = 1f;
		int thumbnailWidth = (int) (width * scaleFactor);
		int thumbnailHeight = (int) (height * scaleFactor);
		if (thumbnailWidth < minWidth || thumbnailHeight < minHeight) {
			widthPercentage = minWidth / (float) width;
			heightPercentage = minHeight / (float) height;
			scaleFactor = Math.max(widthPercentage, heightPercentage);
			thumbnailWidth = (int) (width * scaleFactor);
			thumbnailHeight = (int) (height * scaleFactor);
			if (thumbnailWidth > maxWidth) thumbnailWidth = maxWidth;
			if (thumbnailHeight > maxHeight) thumbnailHeight = maxHeight;
		}
		return new Size(thumbnailWidth, thumbnailHeight, mimeType);
	}
}
