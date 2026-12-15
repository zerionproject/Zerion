package com.professor.zerion.android.conversation;

import android.content.Intent;
import android.widget.Toast;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.professor.zerion.android.untrusted.Untrusted;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.attachment.AttachmentItem;
import com.professor.zerion.android.attachment.AttachmentKinds;
import com.professor.zerion.android.attachment.AttachmentRetriever;

import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.app.api.attachment.Attachment;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.app.api.attachment.AttachmentReader;
import org.zerionproject.app.api.conversation.ConversationManager;
import org.zerionproject.app.api.conversation.ConversationMessageHeader;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Executor;

import javax.inject.Inject;

import static com.bumptech.glide.load.engine.DiskCacheStrategy.NONE;
import static com.professor.zerion.android.conversation.ConversationActivity.CONTACT_ID;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class AllMediaActivity extends ZerionActivity {

	private static final int COLUMNS = 3;

	@Inject
	ViewModelProvider.Factory viewModelFactory;
	@Inject
	ConversationManager conversationManager;
	@Inject
	@DatabaseExecutor
	Executor dbExecutor;
	@Inject
	AttachmentReader attachmentReader;

	private ConversationViewModel viewModel;
	private AttachmentRetriever attachmentRetriever;
	private ContactId contactId;
	private RecyclerView mediaGrid;
	private MediaAdapter adapter;
	private TextView countLine;
	private ProgressBar loadingIndicator;
	private LinearLayout emptyState;
	private TextView emptyText;

	private final List<MediaItem> allMediaItems = new ArrayList<>();
	@Nullable
	private String contactName;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
		viewModel = new ViewModelProvider(this, viewModelFactory)
				.get(ConversationViewModel.class);
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);

		Intent i = getIntent();
		int id = i.getIntExtra(CONTACT_ID, -1);
		if (id == -1) throw new IllegalStateException("Contact ID required");
		contactId = new ContactId(id);

		viewModel.setContactId(contactId);
		attachmentRetriever = viewModel.getAttachmentRetriever();

		setContentView(R.layout.activity_all_media);

		Toolbar toolbar = findViewById(R.id.toolbar);
		setSupportActionBar(toolbar);
		if (getSupportActionBar() != null) {
			getSupportActionBar().setDisplayHomeAsUpEnabled(true);
		}

		loadingIndicator = findViewById(R.id.loading_indicator);
		emptyState = findViewById(R.id.empty_state);
		emptyText = findViewById(R.id.empty_text);

		countLine = findViewById(R.id.chMediaCount);
		viewModel.getContactDisplayName().observe(this, name -> {
			contactName = name;
			showCounts();
		});

		mediaGrid = findViewById(R.id.media_grid);
		adapter = new MediaAdapter();
		GridLayoutManager grid = new GridLayoutManager(this, COLUMNS);
		grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
			@Override
			public int getSpanSize(int position) {
				return adapter.getItemViewType(position)
						== AllMediaSections.ROW_TILE ? 1 : COLUMNS;
			}
		});
		mediaGrid.setLayoutManager(grid);
		mediaGrid.setAdapter(adapter);

		loadMedia();
	}

	private void loadMedia() {
		showLoading(true);

		dbExecutor.execute(() -> {
			try {
				Collection<ConversationMessageHeader> headers =
						conversationManager.getMessageHeaders(contactId);

				List<MediaItem> mediaItems = new ArrayList<>();

				for (ConversationMessageHeader header : headers) {
					if (header instanceof PrivateMessageHeader) {
						PrivateMessageHeader pmh = (PrivateMessageHeader) header;
						List<AttachmentHeader> attachments = listed(pmh);

						for (AttachmentHeader ah : attachments) {
							String contentType = ah.getContentType();
							boolean isImage = contentType.startsWith("image/");
							boolean isVideo = contentType.startsWith("video/");
							boolean isDocument = !isImage && !isVideo;

							MediaItem item = new MediaItem(
									ah,
									isImage,
									isVideo,
									isDocument,
									pmh.getTimestamp(),
									pmh.getId()
							);
							if (isDocument) item.size = storedSize(ah);
							item.local = pmh.isLocal();
							mediaItems.add(item);
						}
					}
				}

				Collections.sort(mediaItems, (a, b) ->
						Long.compare(b.timestamp, a.timestamp));

				runOnUiThread(() -> {
					allMediaItems.clear();
					allMediaItems.addAll(mediaItems);
					filterAndDisplayMedia();
					showLoading(false);
				});

			} catch (DbException e) {
				runOnUiThread(() -> {
					showLoading(false);
					showEmpty(true);
				});
			}
		});
	}

	private long storedSize(AttachmentHeader h) {
		AttachmentReader reader = attachmentReader;
		if (reader == null) return 0L;
		try {
			return Math.max(0L, reader.getStoredSize(h));
		} catch (DbException | RuntimeException e) {
			return 0L;
		}
	}

	private void filterAndDisplayMedia() {
		adapter.setItems(new ArrayList<>(allMediaItems));
		showEmpty(allMediaItems.isEmpty());
		emptyText.setText(R.string.no_media);
		showCounts();
	}

	private void showCounts() {
		String counted = countLine(this, counts(allMediaItems));
		if (!counted.isEmpty() && contactName != null
				&& !contactName.trim().isEmpty()) {
			counted = joined(this, contactName, counted);
		}
		countLine.setText(counted);
		countLine.setVisibility(counted.isEmpty() ? View.GONE : View.VISIBLE);
	}

	private static int kind(MediaItem item) {
		if (item.isImage) return AllMediaSections.KIND_PHOTO;
		if (item.isVideo) return AllMediaSections.KIND_VIDEO;
		return AllMediaSections.KIND_FILE;
	}

	private static AllMediaSections.Counts counts(List<MediaItem> items) {
		int[] kinds = new int[items.size()];
		for (int i = 0; i < kinds.length; i++) kinds[i] = kind(items.get(i));
		return AllMediaSections.count(kinds);
	}

	static String countLine(android.content.Context ctx,
			AllMediaSections.Counts c) {
		android.content.res.Resources res = ctx.getResources();
		String out = "";
		if (c.photos > 0) {
			out = res.getQuantityString(R.plurals.ch_media_count_photos,
					c.photos, c.photos);
		}
		if (c.videos > 0) {
			out = joined(ctx, out, res.getQuantityString(
					R.plurals.ch_media_count_videos, c.videos, c.videos));
		}
		if (c.files > 0) {
			out = joined(ctx, out, res.getQuantityString(
					R.plurals.ch_media_count_files, c.files, c.files));
		}
		return out;
	}

	private static String joined(android.content.Context ctx, String first,
			String second) {
		if (first.isEmpty()) return second;
		return ctx.getString(R.string.ch_media_join, first, second);
	}

	static String monthLabel(long monthStart, boolean withYear,
			java.util.Locale locale, java.util.TimeZone zone) {
		String pattern = android.text.format.DateFormat.getBestDateTimePattern(
				locale, withYear ? "LLLLy" : "LLLL");
		java.text.SimpleDateFormat format =
				new java.text.SimpleDateFormat(pattern, locale);
		format.setTimeZone(zone);
		return format.format(new java.util.Date(monthStart));
	}

	private void showLoading(boolean show) {
		loadingIndicator.setVisibility(show ? View.VISIBLE : View.GONE);
		if (show) {
			mediaGrid.setVisibility(View.GONE);
			emptyState.setVisibility(View.GONE);
		}
	}

	private void showEmpty(boolean show) {
		emptyState.setVisibility(show ? View.VISIBLE : View.GONE);
		mediaGrid.setVisibility(show ? View.GONE : View.VISIBLE);
	}

	@Override
	public boolean onSupportNavigateUp() {
		onBackPressed();
		return true;
	}

	static List<AttachmentHeader> listed(PrivateMessageHeader h) {
		if (h.isViewOnce()) return Collections.emptyList();
		return h.getAttachmentHeaders();
	}

	private static class MediaItem {
		final AttachmentHeader header;
		final boolean isImage;
		final boolean isVideo;
		final boolean isDocument;
		final long timestamp;
		final MessageId messageId;
		volatile long size;
		volatile boolean local;
		AttachmentItem attachmentItem;

		MediaItem(AttachmentHeader header, boolean isImage, boolean isVideo,
				boolean isDocument, long timestamp, MessageId messageId) {
			this.header = header;
			this.isImage = isImage;
			this.isVideo = isVideo;
			this.isDocument = isDocument;
			this.timestamp = timestamp;
			this.messageId = messageId;
		}
	}

	private class MediaAdapter extends RecyclerView.Adapter<MediaAdapter.MediaViewHolder> {

		private List<MediaItem> items = new ArrayList<>();
		private List<AllMediaSections.Row> rows = new ArrayList<>();

		void setItems(List<MediaItem> newItems) {
			items = newItems;
			long[] times = new long[items.size()];
			int[] kinds = new int[items.size()];
			for (int i = 0; i < times.length; i++) {
				times[i] = items.get(i).timestamp;
				kinds[i] = kind(items.get(i));
			}
			rows = AllMediaSections.rows(times, kinds,
					System.currentTimeMillis(), java.util.TimeZone.getDefault(),
					java.util.Locale.getDefault());
			notifyDataSetChanged();
		}

		@Override
		public int getItemViewType(int position) {
			return rows.get(position).type;
		}

		@NonNull
		@Override
		public MediaViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			int layout = viewType == AllMediaSections.ROW_HEADER
					? R.layout.ch_item_media_header
					: viewType == AllMediaSections.ROW_FILE
					? R.layout.ch_item_media_file
					: R.layout.item_media_thumbnail;
			View view = LayoutInflater.from(parent.getContext())
					.inflate(layout, parent, false);
			return new MediaViewHolder(view);
		}

		@Override
		public void onBindViewHolder(@NonNull MediaViewHolder holder, int position) {
			AllMediaSections.Row row = rows.get(position);
			if (row.type == AllMediaSections.ROW_HEADER) holder.bindHeader(row);
			else holder.bind(items.get(row.item));
		}

		@Override
		public int getItemCount() {
			return rows.size();
		}

		class MediaViewHolder extends RecyclerView.ViewHolder {
			@Nullable
			private final ImageView thumbnail;
			@Nullable
			private final TextView documentName;
			@Nullable
			private final TextView fileDetail;
			@Nullable
			private final ImageView documentIcon;

			MediaViewHolder(@NonNull View itemView) {
				super(itemView);
				thumbnail = itemView.findViewById(R.id.thumbnail);
				documentName = itemView.findViewById(R.id.document_name);
				fileDetail = itemView.findViewById(R.id.chFileDetail);
				documentIcon = itemView.findViewById(R.id.document_icon);
			}

			void bindHeader(AllMediaSections.Row row) {
				TextView label = (TextView) itemView;
				if (row.header == AllMediaSections.HEADER_THIS_WEEK) {
					label.setText(R.string.ch_media_this_week);
				} else if (row.header == AllMediaSections.HEADER_FILES) {
					label.setText(R.string.ch_media_files);
				} else {
					label.setText(monthLabel(row.monthStart, row.otherYear,
							java.util.Locale.getDefault(),
							java.util.TimeZone.getDefault()));
				}
			}

			void bind(MediaItem item) {
				if (thumbnail != null) {
					itemView.setContentDescription(itemView.getContext()
							.getString(item.isVideo ? R.string.video
									: R.string.image));
					if (item.isVideo) {
						Glide.with(thumbnail).clear(thumbnail);
						thumbnail.setScaleType(ImageView.ScaleType.CENTER);
						thumbnail.setBackgroundResource(
								R.drawable.bg_contact_card);
						androidx.core.widget.ImageViewCompat.setImageTintList(
								thumbnail, android.content.res.ColorStateList
										.valueOf(com.professor.zerion.android
												.util.UiUtils
												.resolveColorAttribute(
														thumbnail.getContext(),
														R.attr.zerionColorAccentIcon)));
						thumbnail.setImageResource(R.drawable.ic_video);
						prepare(item);
					} else {
						thumbnail.setScaleType(
								ImageView.ScaleType.CENTER_CROP);
						thumbnail.setBackground(null);
						androidx.core.widget.ImageViewCompat.setImageTintList(
								thumbnail, null);
						thumbnail.setImageResource(R.drawable.ic_image);
						loadThumbnail(item, thumbnail);
					}

				} else if (documentName != null && documentIcon != null) {
					android.content.Context ctx = itemView.getContext();
					String contentType = item.header.getContentType();
					String name = ctx.getString(contentType.startsWith("audio/")
							? R.string.voice_message
							: AttachmentKinds.name(contentType));
					documentName.setText(name);
					documentIcon.setImageResource(
							AttachmentKinds.icon(contentType));
					String date = android.text.format.DateUtils
							.getRelativeTimeSpanString(item.timestamp,
									System.currentTimeMillis(),
									android.text.format.DateUtils.DAY_IN_MILLIS,
									android.text.format.DateUtils
											.FORMAT_ABBREV_MONTH).toString();
					String detail = item.size > 0
							? ctx.getString(R.string.ch_media_join,
							android.text.format.Formatter.formatShortFileSize(
									ctx, item.size), date)
							: date;
					if (fileDetail != null) fileDetail.setText(detail);
					itemView.setContentDescription(ctx.getString(
							R.string.attachment_row_description, name, detail));
				}

				itemView.setOnClickListener(v -> openMedia(item));
			}

			private void loadThumbnail(MediaItem item, ImageView imageView) {
				Untrusted.picture(Glide.with(imageView), item.header)
						.diskCacheStrategy(NONE)
						.error(R.drawable.ic_image)
						.centerCrop()
						.into(imageView);
				prepare(item);
			}

			private void prepare(MediaItem item) {
				dbExecutor.execute(() -> {
					try {
						attachmentRetriever.cacheAttachmentItemWithSize(
								item.messageId, item.header);

						Attachment att = attachmentRetriever.getMessageAttachment(item.header);
						AttachmentItem ai = attachmentRetriever.createAttachmentItem(att, true);
						item.attachmentItem = ai;
					} catch (DbException ignored) {
					}
				});
			}
		}
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		DocumentOpener.wipe(this);
	}

	private void openMedia(MediaItem item) {
		if (item.isDocument) {
			openDocument(item);
			return;
		}
		if (item.attachmentItem == null) {
			dbExecutor.execute(() -> {
				try {
					Attachment att = attachmentRetriever.getMessageAttachment(item.header);
					AttachmentItem ai = attachmentRetriever.createAttachmentItem(att, true);
					item.attachmentItem = ai;
					runOnUiThread(() -> launchMediaViewer(item));
				} catch (DbException e) {
					runOnUiThread(() -> Toast.makeText(this,
							R.string.media_document_open_failed,
							Toast.LENGTH_SHORT).show());
				}
			});
		} else {
			launchMediaViewer(item);
		}
	}

	private void openDocument(MediaItem item) {
		DocumentOpener.open(this, dbExecutor, attachmentRetriever,
				item.header);
	}

	private void launchMediaViewer(MediaItem item) {
		if (item.attachmentItem == null) return;

		if (item.isImage) {
			ArrayList<AttachmentItem> attachments = new ArrayList<>();
			attachments.add(item.attachmentItem);

			Intent intent = new Intent(this, ImageActivity.class);
			intent.putParcelableArrayListExtra(ImageActivity.ATTACHMENTS, attachments);
			intent.putExtra(ImageActivity.ATTACHMENT_POSITION, 0);
			intent.putExtra(ImageActivity.NAME, item.local
					? getString(R.string.you)
					: contactName == null ? "" : contactName);
			intent.putExtra(ImageActivity.DATE, item.timestamp);
			intent.putExtra(ImageActivity.ITEM_ID, item.messageId.getBytes());
			startActivity(intent);
		} else if (item.isVideo) {
			ImageViewHolder.videoOpened(item.messageId, item.attachmentItem);
			Intent intent = new Intent(this, VideoPlayerActivity.class);
			intent.putExtra(VideoPlayerActivity.ATTACHMENT, item.attachmentItem);
			intent.putExtra(VideoPlayerActivity.ITEM_ID, item.messageId.getBytes());
			startActivity(intent);
		}
	}
}
