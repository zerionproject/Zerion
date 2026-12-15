package com.professor.zerion.android.untrusted;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.text.SpannableStringBuilder;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.view.View;
import android.widget.TextView;

import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.RequestManager;
import com.professor.zerion.android.util.DisplayNames;
import com.professor.zerion.android.util.UiUtils;
import com.professor.zerion.android.view.ArticleMovementMethod;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.app.api.attachment.AttachmentHeader;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

import javax.annotation.Nullable;

@NotNullByDefault
public final class Untrusted {

	private Untrusted() {
	}

	@Nullable
	public static Bitmap image(@Nullable byte[] data, int maxSide) {
		return ReceivedImageGate.decode(data, maxSide);
	}

	@Nullable
	public static Bitmap videoFrame(@Nullable byte[] video) {
		return frame(video, true);
	}

	@Nullable
	public static Bitmap firstVideoFrame(@Nullable byte[] video) {
		return frame(video, false);
	}

	@Nullable
	private static Bitmap frame(@Nullable byte[] video, boolean orAnyFrame) {
		if (video == null || !MediaMagic.isVideo(video)) return null;
		MediaMetadataRetriever retriever = null;
		try {
			retriever = new MediaMetadataRetriever();
			retriever.setDataSource(new ByteArrayMediaDataSource(video));
			Bitmap frame = retriever.getFrameAtTime(0,
					MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
			if (frame == null && orAnyFrame) frame = retriever.getFrameAtTime();
			return frame;
		} catch (RuntimeException | OutOfMemoryError e) {
			return null;
		} finally {
			if (retriever != null) {
				try {
					retriever.release();
				} catch (Exception ignored) {
				}
			}
		}
	}

	public static RequestBuilder<Drawable> picture(RequestManager glide,
			AttachmentHeader header) {
		return glide.load(header);
	}

	public static RequestBuilder<Drawable> picture(RequestManager glide,
			Bitmap decoded) {
		return glide.load(decoded);
	}

	public static void openFile(Activity activity, Executor io,
			byte[] content, String type, Runnable onFailure) {
		ExternalHandoff.open(activity, io, content, type, onFailure);
	}

	public static void openFile(Activity activity, Executor io,
			byte[] content, String type, Runnable onRefused,
			Runnable onNoApp) {
		ExternalHandoff.open(activity, io, content, type, onRefused, onNoApp);
	}

	public static void openFileCopy(Activity activity, Executor io,
			byte[] copy, String type, Runnable onFailure) {
		ExternalHandoff.openCopy(activity, io, copy, type, onFailure);
	}

	public static void openFileCopy(Activity activity, Executor io,
			byte[] copy, String type, Runnable onRefused, Runnable onNoApp) {
		ExternalHandoff.openCopy(activity, io, copy, type, onRefused,
				onNoApp);
	}

	public static void openLink(Context ctx, String url) {
		BrowserGuard.openUrl(ctx, url);
	}

	public static void linkify(TextView v, Consumer<String> onLinkClicked) {
		Linkify.addLinks(v, Linkify.WEB_URLS);
		linksStayInApp(v, onLinkClicked);
	}

	public static void linksStayInApp(TextView v,
			Consumer<String> onLinkClicked) {
		UiUtils.keepLinkActionsInApp(v);
		SpannableStringBuilder ssb = new SpannableStringBuilder(v.getText());
		URLSpan[] spans = ssb.getSpans(0, ssb.length(), URLSpan.class);
		for (URLSpan span : spans) {
			int start = ssb.getSpanStart(span);
			int end = ssb.getSpanEnd(span);
			String url = span.getURL();
			ssb.removeSpan(span);
			ClickableSpan cSpan = new ClickableSpan() {
				@Override
				public void onClick(View v2) {
					onLinkClicked.accept(url);
				}
			};
			ssb.setSpan(cSpan, start, end, 0);
		}
		v.setText(ssb);
		v.setMovementMethod(ArticleMovementMethod.getInstance());
	}

	@Nullable
	public static String host(String url) {
		return BrowserGuard.webHost(url);
	}

	public static boolean hostNeedsNote(String url) {
		return BrowserGuard.hostNeedsAlphabetNote(url);
	}

	public static String shownLink(String url) {
		return BrowserGuard.shown(url);
	}

	@Nullable
	public static String linkTarget(String url) {
		return BrowserGuard.opened(url);
	}

	public static String fileName(@Nullable String raw, String fallback) {
		return SafeFileNames.sanitize(raw, fallback);
	}

	public static String text(@Nullable String raw) {
		return DisplayNames.clean(raw);
	}
}
