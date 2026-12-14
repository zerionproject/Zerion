package com.professor.zerion.android.conversation;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.text.format.Formatter;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Transformation;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.util.StringUtils;
import com.professor.zerion.R;
import com.professor.zerion.android.attachment.AttachmentItem;
import com.professor.zerion.android.attachment.AttachmentKinds;
import com.professor.zerion.android.conversation.glide.ZerionImageTransformation;
import com.bumptech.glide.Glide;
import com.professor.zerion.android.conversation.glide.Radii;
import com.professor.zerion.android.util.ByteArrayMediaDataSource;
import com.professor.zerion.android.util.UiUtils;
import org.zerionproject.app.api.attachment.Attachment;
import org.zerionproject.app.api.attachment.AttachmentNotYetAvailableException;
import org.zerionproject.app.api.attachment.AttachmentReader;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;
import androidx.recyclerview.widget.StaggeredGridLayoutManager.LayoutParams;

import static android.widget.ImageView.ScaleType.CENTER_CROP;
import static android.widget.ImageView.ScaleType.FIT_CENTER;
import static com.bumptech.glide.load.engine.DiskCacheStrategy.NONE;
import static com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions.withCrossFade;
import static com.professor.zerion.android.attachment.AttachmentItem.State.AVAILABLE;
import static com.professor.zerion.android.attachment.AttachmentItem.State.ERROR;
import static org.zerionproject.app.api.attachment.MediaConstants.MAX_ATTACHMENT_SIZE;

@NotNullByDefault
public class ImageViewHolder extends ViewHolder {

	@DrawableRes
	private static final int ERROR_RES = R.drawable.ic_image_broken;

	private static final int MAX_THUMBNAIL_RETRY_ATTEMPTS = 5;
	private static final long THUMBNAIL_RETRY_DELAY_MS = 300;

	private static final LruCache<String, Bitmap> VIDEO_THUMB_CACHE =
			new LruCache<String, Bitmap>(12 * 1024 * 1024) {
				@Override
				protected int sizeOf(String key, Bitmap value) {
					return value.getByteCount();
				}
			};

	private static final LruCache<String, Long> VIDEO_SIZES =
			new LruCache<>(256);

	private static final Executor THUMBNAIL_DECODE_EXECUTOR =
			Executors.newSingleThreadExecutor();

	public static void clearVideoThumbCache() {
		VIDEO_THUMB_CACHE.evictAll();
		VIDEO_SIZES.evictAll();
	}

	public static void evictVideoThumbs(Collection<MessageId> items) {
		if (items.isEmpty()) return;
		Set<String> prefixes = new HashSet<>();
		for (MessageId item : items) prefixes.add(thumbPrefix(item));
		for (String key : VIDEO_THUMB_CACHE.snapshot().keySet()) {
			if (ofAny(prefixes, key)) VIDEO_THUMB_CACHE.remove(key);
		}
		for (String key : VIDEO_SIZES.snapshot().keySet()) {
			if (ofAny(prefixes, key)) VIDEO_SIZES.remove(key);
		}
		OpenedVideos.removeIf(key -> ofAny(prefixes, key));
	}

	public static boolean videoOpened(MessageId item, AttachmentItem video) {
		if (video.getState() != AVAILABLE) return false;
		return videoOpened(item, video.getMessageId());
	}

	public static boolean videoOpened(MessageId item, MessageId attachment) {
		return OpenedVideos.add(videoKey(item, attachment));
	}

	public static void forgetOpenedVideos() {
		OpenedVideos.removeIf(key -> key.indexOf(':') > 0);
	}

	private static boolean ofAny(Set<String> prefixes, String key) {
		int split = key.indexOf(':');
		return split > 0 && prefixes.contains(key.substring(0, split + 1));
	}

	private static String thumbPrefix(MessageId item) {
		return StringUtils.toHexString(item.getBytes()) + ":";
	}

	private static String videoKey(MessageId item, MessageId attachment) {
		return thumbPrefix(item)
				+ StringUtils.toHexString(attachment.getBytes());
	}

	protected final ImageView imageView;
	@Nullable
	protected final ImageView playOverlay;
	@Nullable
	private final TextView videoSize;
	@Nullable
	private final View docRow;
	@Nullable
	private final ImageView docIcon;
	@Nullable
	private final TextView docLine;
	private final int imageSize;
	private final MessageId conversationItemId;
	private MessageId shownItemId;
	@Nullable
	private final AttachmentReader attachmentReader;
	@Nullable
	@DatabaseExecutor
	private final Executor dbExecutor;
	private final Executor previewExecutor;
	private boolean incoming = true;
	@Nullable
	private ColorStateList ownIcon = null;
	private volatile Object bound = new Object();

	private final class Broken implements RequestListener<Drawable> {

		private final Object token;

		private Broken(Object token) {
			this.token = token;
		}

		@Override
		public boolean onLoadFailed(@Nullable GlideException e,
				@Nullable Object model, Target<Drawable> target,
				boolean isFirstResource) {
			if (token == bound) iconTint(true);
			return false;
		}

		@Override
		public boolean onResourceReady(Drawable resource, Object model,
				Target<Drawable> target, DataSource dataSource,
				boolean isFirstResource) {
			return false;
		}
	}

	ImageViewHolder(View v, int imageSize, MessageId conversationItemId) {
		this(v, imageSize, conversationItemId, null, null);
	}

	ImageViewHolder(View v, int imageSize, MessageId conversationItemId,
			@Nullable AttachmentReader attachmentReader,
			@Nullable @DatabaseExecutor Executor dbExecutor) {
		this(v, imageSize, conversationItemId, attachmentReader, dbExecutor,
				THUMBNAIL_DECODE_EXECUTOR);
	}

	ImageViewHolder(View v, int imageSize, MessageId conversationItemId,
			@Nullable AttachmentReader attachmentReader,
			@Nullable @DatabaseExecutor Executor dbExecutor,
			Executor previewExecutor) {
		super(v);
		imageView = v.findViewById(R.id.imageView);
		playOverlay = v.findViewById(R.id.playOverlay);
		videoSize = v.findViewById(R.id.videoSize);
		docRow = v.findViewById(R.id.chDocRow);
		docIcon = v.findViewById(R.id.chDocIcon);
		docLine = v.findViewById(R.id.chDocLine);
		this.imageSize = imageSize;
		this.conversationItemId = conversationItemId;
		this.shownItemId = conversationItemId;
		this.attachmentReader = attachmentReader;
		this.dbExecutor = dbExecutor;
		this.previewExecutor = previewExecutor;
	}

	void inBubble(boolean incoming) {
		this.incoming = incoming;
	}

	void ofMessage(MessageId item) {
		this.shownItemId = item;
	}

	private void pictureTint() {
		tint(AppCompatResources.getColorStateList(imageView.getContext(),
				R.color.selected_media), PorterDuff.Mode.SRC_ATOP);
	}

	private void iconTint(boolean placeholder) {
		ColorStateList list;
		if (incoming) {
			list = AppCompatResources.getColorStateList(imageView.getContext(),
					placeholder ? R.color.selectable_on_bubble_in_muted
							: R.color.selectable_accent_icon);
		} else {
			if (ownIcon == null) {
				ownIcon = ColorStateList.valueOf(UiUtils.resolveColorAttribute(
						imageView.getContext(), R.attr.zerionColorOnBubbleOut));
			}
			list = ownIcon;
		}
		tint(list, PorterDuff.Mode.SRC_IN);
	}

	private void tint(ColorStateList list, PorterDuff.Mode mode) {
		if (ImageViewCompat.getImageTintList(imageView) == list
				&& ImageViewCompat.getImageTintMode(imageView) == mode) {
			return;
		}
		ImageViewCompat.setImageTintList(imageView, list);
		ImageViewCompat.setImageTintMode(imageView, mode);
	}

	static boolean showsAsRow(AttachmentItem attachment) {
		return attachment.isDocument() && attachment.getState() == AVAILABLE;
	}

	static int documentRowWidth(View v, int imageSize) {
		int wanted = v.getResources().getDimensionPixelSize(
				R.dimen.ch_doc_row_width);
		return Math.min(wanted, imageSize * 2);
	}

	static int documentRowHeight(View v) {
		android.util.DisplayMetrics m = v.getResources().getDisplayMetrics();
		int min = v.getResources().getDimensionPixelSize(
				R.dimen.ch_doc_row_min_height);
		int twoLines = Math.round(24 * m.density + 2 * 20 * m.scaledDensity);
		return Math.max(min, twoLines);
	}

	void bind(AttachmentItem attachment, Radii r, boolean single,
			boolean needsStretch) {
		bound = new Object();
		if (videoSize != null) videoSize.setVisibility(View.GONE);
		boolean isSticker = attachment.isSticker();
		boolean row = docRow != null && showsAsRow(attachment);
		if (docRow != null) {
			docRow.setVisibility(row ? View.VISIBLE : View.GONE);
		}
		imageView.setVisibility(row ? View.INVISIBLE : View.VISIBLE);
		setViewDimensions(attachment, single, needsStretch, isSticker);
		if (row) setRowDimensions(single);

		boolean isVideo = attachment.isVideo();
		if (playOverlay != null) {
			playOverlay.setVisibility(
					isVideo && !isSticker ? View.VISIBLE : View.GONE);
		}

		imageView.setContentDescription(AttachmentKinds.describe(
				imageView.getContext(), attachment.getMimeType()));
		if (row) {
			showDocumentRow(attachment);
			if (playOverlay != null) playOverlay.setVisibility(View.GONE);
		} else if (attachment.isDocument()
				&& attachment.getState() == AVAILABLE) {
			Glide.with(imageView).clear(imageView);
			iconTint(false);
			imageView.setImageResource("pdf".equals(attachment.getExtension())
					? R.drawable.ic_pdf : R.drawable.ic_document);
			imageView.setScaleType(FIT_CENTER);
			if (playOverlay != null) playOverlay.setVisibility(View.GONE);
		} else if (attachment.getState() != AVAILABLE) {
			Glide.with(imageView).clear(imageView);
			iconTint(true);
			if (attachment.getState() == ERROR) {
				imageView.setImageResource(ERROR_RES);
			} else {
				imageView.setImageResource(R.drawable.ic_image_missing);
			}
			imageView.setScaleType(FIT_CENTER);
			if (playOverlay != null) playOverlay.setVisibility(View.GONE);
		} else if (isSticker) {
			pictureTint();
			loadStickerImage(attachment);
			imageView.setScaleType(FIT_CENTER);
		} else if (isVideo && waitsForTheFirstTap(attachment)) {
			showUnopenedVideo(attachment);
		} else if (isVideo) {
			pictureTint();
			loadVideoThumbnail(attachment, r);
			imageView.setScaleType(CENTER_CROP);
		} else {
			pictureTint();
			loadImage(attachment, r);
			imageView.setScaleType(CENTER_CROP);
		}
		imageView.setTransitionName(
				attachment.getTransitionName(conversationItemId));
	}

	private void setViewDimensions(AttachmentItem a, boolean single,
			boolean needsStretch, boolean isSticker) {

		int stickerPx = (int) (160 * itemView.getResources()
				.getDisplayMetrics().density);
		View container = itemView;
		if (container instanceof ViewGroup) {
			LayoutParams params = (LayoutParams) container.getLayoutParams();
			if (isSticker) {
				params.width = stickerPx;
				params.height = stickerPx;
				params.setFullSpan(false);
			} else {
				int width = needsStretch ? imageSize * 2 : imageSize;
				params.width = single ? a.getThumbnailWidth() : width;
				params.height = single ? a.getThumbnailHeight() : imageSize;
				params.setFullSpan(!single && needsStretch);
			}
			container.setLayoutParams(params);
		} else {
			LayoutParams params = (LayoutParams) imageView.getLayoutParams();
			if (isSticker) {
				params.width = stickerPx;
				params.height = stickerPx;
				params.setFullSpan(false);
			} else {
				int width = needsStretch ? imageSize * 2 : imageSize;
				params.width = single ? a.getThumbnailWidth() : width;
				params.height = single ? a.getThumbnailHeight() : imageSize;
				params.setFullSpan(!single && needsStretch);
			}
			imageView.setLayoutParams(params);
		}
	}

	private void setRowDimensions(boolean single) {
		ViewGroup.LayoutParams p = itemView instanceof ViewGroup
				? itemView.getLayoutParams() : imageView.getLayoutParams();
		if (!(p instanceof LayoutParams)) return;
		LayoutParams params = (LayoutParams) p;
		params.width = single ? documentRowWidth(itemView, imageSize)
				: imageSize * 2;
		params.height = documentRowHeight(itemView);
		params.setFullSpan(!single);
		(itemView instanceof ViewGroup ? itemView : imageView)
				.setLayoutParams(params);
	}

	private void showDocumentRow(AttachmentItem a) {
		View rowView = docRow;
		ImageView icon = docIcon;
		TextView line = docLine;
		if (rowView == null || icon == null || line == null) return;
		Glide.with(imageView).clear(imageView);
		imageView.setImageDrawable(null);
		icon.setImageResource("pdf".equals(a.getExtension())
				? R.drawable.ic_pdf : R.drawable.ic_document);
		int words = UiUtils.resolveColorAttribute(line.getContext(),
				incoming ? R.attr.zerionColorOnBubbleIn
						: R.attr.zerionColorOnBubbleOut);
		line.setTextColor(words);
		ImageViewCompat.setImageTintList(icon, incoming
				? AppCompatResources.getColorStateList(icon.getContext(),
				R.color.selectable_accent_icon)
				: ColorStateList.valueOf(words));
		describeDocument(a, 0L);
		Object token = bound;
		withStoredSize(a, token, size -> describeDocument(a, size));
	}

	private void describeDocument(AttachmentItem a, long size) {
		TextView line = docLine;
		View rowView = docRow;
		if (line == null || rowView == null) return;
		String said = AttachmentKinds.describe(line.getContext(),
				a.getMimeType(), size);
		line.setText(said);
		rowView.setContentDescription(said);
		imageView.setContentDescription(said);
	}

	private void loadImage(AttachmentItem a, Radii r) {
		Transformation<Bitmap> transformation = new ZerionImageTransformation(r);
		Glide.with(imageView)
				.load(a.getHeader())
				.diskCacheStrategy(NONE)
				.error(ERROR_RES)
				.listener(new Broken(bound))
				.transform(transformation)
				.transition(withCrossFade())
				.into(imageView)
				.waitForLayout();
	}

	private void loadStickerImage(AttachmentItem a) {
		Glide.with(imageView)
				.load(a.getHeader())
				.diskCacheStrategy(NONE)
				.error(ERROR_RES)
				.listener(new Broken(bound))
				.transition(withCrossFade())
				.into(imageView)
				.waitForLayout();
	}

	private boolean waitsForTheFirstTap(AttachmentItem a) {
		return incoming && !OpenedVideos.contains(
				videoKey(shownItemId, a.getMessageId()));
	}

	private void showUnopenedVideo(AttachmentItem a) {
		Glide.with(imageView).clear(imageView);
		iconTint(false);
		imageView.setImageResource(R.drawable.ic_video);
		imageView.setScaleType(FIT_CENTER);
		showVideoSize(a, bound);
	}

	private void showVideoSize(AttachmentItem a, Object token) {
		TextView label = videoSize;
		if (label == null) return;
		withStoredSize(a, token, size -> showVideoSize(label, a, size));
	}

	private void withStoredSize(AttachmentItem a, Object token,
			java.util.function.LongConsumer shown) {
		if (token != bound) return;
		AttachmentReader reader = attachmentReader;
		if (reader == null) return;
		String key = videoKey(shownItemId, a.getMessageId());
		Long known = VIDEO_SIZES.get(key);
		if (known != null) {
			shown.accept(known);
			return;
		}
		previewExecutor.execute(() -> {
			if (token != bound) return;
			try {
				long size = reader.getStoredSize(a.getHeader());
				if (size <= 0) return;
				VIDEO_SIZES.put(key, size);
				imageView.post(() -> {
					if (token == bound) shown.accept(size);
				});
			} catch (Exception ignored) {
			}
		});
	}

	private void showVideoSize(TextView label, AttachmentItem a, long size) {
		label.setText(Formatter.formatShortFileSize(label.getContext(),
				size));
		label.setVisibility(View.VISIBLE);
		imageView.setContentDescription(AttachmentKinds.describe(
				imageView.getContext(), a.getMimeType(), size));
	}

	private void loadVideoThumbnail(AttachmentItem a, Radii r) {
		if (attachmentReader == null || dbExecutor == null) {
			iconTint(false);
			imageView.setImageResource(R.drawable.ic_video);
			imageView.setScaleType(FIT_CENTER);
			return;
		}

		loadVideoThumbnailWithRetry(a, r, 0, bound);
	}

	private void renderVideoThumbnail(Bitmap thumbnail, Radii r,
			Object token) {
		imageView.post(() -> {
			if (token != bound) return;
			Transformation<Bitmap> transformation =
					new ZerionImageTransformation(r);
			Glide.with(imageView)
					.load(thumbnail)
					.diskCacheStrategy(NONE)
					.error(ERROR_RES)
					.listener(new Broken(token))
					.transform(transformation)
					.transition(withCrossFade())
					.into(imageView);
		});
	}

	private void loadVideoThumbnailWithRetry(AttachmentItem a, Radii r,
			int attemptNumber, Object token) {
		if (token != bound) return;
		if (dbExecutor == null || attachmentReader == null) return;

		final String thumbKey = videoKey(shownItemId, a.getMessageId());
		Bitmap cached = VIDEO_THUMB_CACHE.get(thumbKey);
		if (cached != null) {
			renderVideoThumbnail(cached, r, token);
			return;
		}

		AttachmentReader reader = attachmentReader;
		previewExecutor.execute(() -> {
			if (token != bound) return;
			Bitmap ready = VIDEO_THUMB_CACHE.get(thumbKey);
			if (ready != null) {
				renderVideoThumbnail(ready, r, token);
				return;
			}
			byte[] video = null;
			try {
				Attachment attachment = reader.getAttachment(a.getHeader());
				try (InputStream is = attachment.getStream()) {
					video = readBounded(is, MAX_ATTACHMENT_SIZE);
				}
				if (video == null || !com.professor.zerion.android.util
						.MediaMagic.isVideo(video)) {
					showVideoFallback(token);
					return;
				}
				decodeThumbnail(video, thumbKey, r, token);
			} catch (AttachmentNotYetAvailableException e) {
				if (attemptNumber < MAX_THUMBNAIL_RETRY_ATTEMPTS) {
					imageView.postDelayed(() -> loadVideoThumbnailWithRetry(
							a, r, attemptNumber + 1, token),
							THUMBNAIL_RETRY_DELAY_MS);
				} else {
					showVideoFallback(token);
				}
			} catch (Exception e) {
				showVideoFallback(token);
			} finally {
				if (video != null) Arrays.fill(video, (byte) 0);
			}
		});
	}

	@Nullable
	static byte[] readBounded(InputStream in, int max) throws IOException {
		WipingBuffer out = new WipingBuffer(64 * 1024);
		byte[] buffer = new byte[8192];
		try {
			int n;
			while ((n = in.read(buffer)) != -1) {
				if (out.size() + n > max) return null;
				out.write(buffer, 0, n);
			}
			return out.toExactArray();
		} finally {
			Arrays.fill(buffer, (byte) 0);
			out.wipe();
		}
	}

	static final class WipingBuffer {

		private byte[] buf;
		private int count;

		WipingBuffer(int capacity) {
			buf = new byte[capacity];
		}

		int size() {
			return count;
		}

		byte[] current() {
			return buf;
		}

		void write(byte[] b, int off, int len) {
			if (count + len > buf.length) {
				byte[] grown = Arrays.copyOf(buf,
						Math.max(count + len, buf.length * 2));
				Arrays.fill(buf, (byte) 0);
				buf = grown;
			}
			System.arraycopy(b, off, buf, count, len);
			count += len;
		}

		byte[] toExactArray() {
			byte[] out = Arrays.copyOf(buf, count);
			wipe();
			return out;
		}

		void wipe() {
			Arrays.fill(buf, (byte) 0);
			count = 0;
		}
	}

	private void decodeThumbnail(byte[] video, String thumbKey, Radii r,
			Object token) {
		if (token != bound) return;
		Bitmap ready = VIDEO_THUMB_CACHE.get(thumbKey);
		if (ready != null) {
			renderVideoThumbnail(ready, r, token);
			return;
		}
		MediaMetadataRetriever retriever = null;
		try {
			retriever = new MediaMetadataRetriever();
			retriever.setDataSource(new ByteArrayMediaDataSource(video));
			Bitmap thumbnail = retriever.getFrameAtTime(0,
					MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
			if (thumbnail == null) {
				thumbnail = retriever.getFrameAtTime();
			}
			if (thumbnail != null) {
				VIDEO_THUMB_CACHE.put(thumbKey, thumbnail);
				renderVideoThumbnail(thumbnail, r, token);
			} else {
				showVideoFallback(token);
			}
		} catch (Exception e) {
			showVideoFallback(token);
		} finally {
			if (retriever != null) {
				try {
					retriever.release();
				} catch (Exception ignored) {
				}
			}
		}
	}

	private void showVideoFallback(Object token) {
		imageView.post(() -> {
			if (token != bound) return;
			iconTint(false);
			imageView.setImageResource(R.drawable.ic_video);
			imageView.setScaleType(FIT_CENTER);
		});
	}
}
