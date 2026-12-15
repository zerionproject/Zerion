package com.professor.zerion.android.attachment;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorSpace;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import com.professor.zerion.android.untrusted.SafeImageDecoder;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

import javax.annotation.Nullable;

import androidx.core.content.FileProvider;

@NotNullByDefault
public final class OwnMedia {

	public static final String CAMERA_DIR = "camera";

	private static final int VIDEO_THUMBNAIL_SIDE = 320;
	private static final int VIDEO_THUMBNAIL_QUALITY = 70;
	private static final long VIDEO_THUMBNAIL_AT_US = 1_000_000L;

	private OwnMedia() {
	}

	public static Uri cameraUri(Context ctx, File file) {
		File dir = new File(ctx.getFilesDir(), CAMERA_DIR);
		File parent = file.getParentFile();
		if (parent == null || !parent.getAbsoluteFile().equals(
				dir.getAbsoluteFile())) {
			throw new IllegalArgumentException("not a camera file");
		}
		return FileProvider.getUriForFile(ctx,
				ctx.getPackageName() + ".fileprovider", file);
	}

	@Nullable
	public static Bitmap decodeUpright(ContentResolver resolver, Uri uri,
			BitmapFactory.Options options) throws IOException {
		int orientation;
		try (InputStream in = resolver.openInputStream(uri)) {
			if (in == null) throw new IOException("could not open image");
			orientation = ImageOrientation.of(in);
		}
		options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
		Bitmap bitmap;
		try (InputStream in = resolver.openInputStream(uri)) {
			if (in == null) throw new IOException("could not open image");
			bitmap = BitmapFactory.decodeStream(in, null, options);
		}
		return bitmap == null ? null
				: ImageOrientation.upright(bitmap, orientation);
	}

	@Nullable
	public static BitmapFactory.Options bounds(ContentResolver resolver,
			Uri uri) throws IOException {
		BitmapFactory.Options bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		try (InputStream in = resolver.openInputStream(uri)) {
			if (in == null) return null;
			BitmapFactory.decodeStream(in, null, bounds);
		}
		return bounds;
	}

	@Nullable
	public static Bitmap decodeAround(ContentResolver resolver, Uri uri,
			int maxDim) {
		BitmapFactory.Options bounds;
		try {
			bounds = bounds(resolver, uri);
		} catch (Exception e) {
			return null;
		}
		if (bounds == null) bounds = new BitmapFactory.Options();
		int longest = Math.max(bounds.outWidth, bounds.outHeight);
		if (longest <= 0) return null;
		int sample = 1;
		while (longest / sample > maxDim * 2) sample *= 2;
		BitmapFactory.Options opts = new BitmapFactory.Options();
		opts.inSampleSize = sample;
		try {
			return decodeUpright(resolver, uri, opts);
		} catch (Exception e) {
			return null;
		}
	}

	@Nullable
	public static Bitmap decodeWithin(ContentResolver resolver, Uri uri,
			int maxDim) {
		BitmapFactory.Options probe;
		try {
			probe = bounds(resolver, uri);
		} catch (IOException e) {
			return null;
		}
		if (probe == null) return null;
		int sample = 1;
		while ((probe.outWidth / sample) > maxDim
				|| (probe.outHeight / sample) > maxDim) {
			sample *= 2;
		}
		BitmapFactory.Options opts = new BitmapFactory.Options();
		opts.inSampleSize = sample;
		try {
			return decodeUpright(resolver, uri, opts);
		} catch (IOException e) {
			return null;
		}
	}

	public static Bitmap decodePicked(byte[] imageData, int maxDimension)
			throws IOException {
		BitmapFactory.Options bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(imageData, 0, imageData.length, bounds);
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0
				|| bounds.outWidth > SafeImageDecoder.MAX_DIMENSION
				|| bounds.outHeight > SafeImageDecoder.MAX_DIMENSION) {
			throw new IOException("unsupported image format");
		}
		int sampleSize = 1;
		while (bounds.outWidth / sampleSize > maxDimension
				|| bounds.outHeight / sampleSize > maxDimension) {
			sampleSize *= 2;
		}
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = false;
		options.inSampleSize = sampleSize;
		options.inPreferredConfig = Bitmap.Config.ARGB_8888;
		options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
		Bitmap bitmap = BitmapFactory.decodeByteArray(imageData, 0,
				imageData.length, options);
		if (bitmap == null) throw new IOException("undecodable image");
		return bitmap;
	}

	public static long videoDurationMs(Context ctx, Uri uri) {
		MediaMetadataRetriever mmr = new MediaMetadataRetriever();
		try {
			mmr.setDataSource(ctx, uri);
			String d = mmr.extractMetadata(
					MediaMetadataRetriever.METADATA_KEY_DURATION);
			return d == null ? 0L : Long.parseLong(d);
		} catch (RuntimeException ex) {
			return 0L;
		} finally {
			try {
				mmr.release();
			} catch (IOException ignored) {
			}
		}
	}

	@Nullable
	public static byte[] videoThumbnailJpeg(Context ctx, Uri uri) {
		MediaMetadataRetriever mmr = new MediaMetadataRetriever();
		try {
			mmr.setDataSource(ctx, uri);
			Bitmap frame = mmr.getFrameAtTime(VIDEO_THUMBNAIL_AT_US,
					MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
			if (frame == null) return null;
			Bitmap scaled = scaledForThumbnail(frame);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			scaled.compress(Bitmap.CompressFormat.JPEG,
					VIDEO_THUMBNAIL_QUALITY, out);
			if (scaled != frame) scaled.recycle();
			frame.recycle();
			return ImageScrubber.scrub(out.toByteArray());
		} catch (IOException | RuntimeException ex) {
			return null;
		} finally {
			try {
				mmr.release();
			} catch (IOException ignored) {
			}
		}
	}

	private static Bitmap scaledForThumbnail(Bitmap src) {
		int w = src.getWidth();
		int h = src.getHeight();
		if (w <= VIDEO_THUMBNAIL_SIDE && h <= VIDEO_THUMBNAIL_SIDE) return src;
		float scale = (float) VIDEO_THUMBNAIL_SIDE / Math.max(w, h);
		int newW = Math.round(w * scale);
		int newH = Math.round(h * scale);
		return Bitmap.createScaledBitmap(src, newW, newH, true);
	}
}
