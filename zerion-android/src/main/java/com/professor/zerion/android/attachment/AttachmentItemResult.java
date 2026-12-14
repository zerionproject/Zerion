package com.professor.zerion.android.attachment;

import android.net.Uri;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;
import javax.annotation.concurrent.Immutable;

@Immutable
@NotNullByDefault
public class AttachmentItemResult {

	private final Uri uri;
	@Nullable
	private final AttachmentItem item;
	@Nullable
	private final String errorMsg;
	@Nullable
	private final String refusedType;
	private final long refusedSize;
	private final boolean notCleaned;

	AttachmentItemResult(Uri uri, AttachmentItem item) {
		this.uri = uri;
		this.item = item;
		this.errorMsg = null;
		this.refusedType = null;
		this.refusedSize = 0L;
		this.notCleaned = false;
	}

	AttachmentItemResult(Uri uri, @Nullable String errorMsg) {
		this(uri, errorMsg, null, 0L, false);
	}

	AttachmentItemResult(Uri uri, @Nullable String errorMsg,
			@Nullable String refusedType, long refusedSize,
			boolean notCleaned) {
		this.uri = uri;
		this.item = null;
		this.errorMsg = errorMsg;
		this.refusedType = refusedType;
		this.refusedSize = refusedSize;
		this.notCleaned = notCleaned;
	}

	public Uri getUri() {
		return uri;
	}

	@Nullable
	public AttachmentItem getItem() {
		return item;
	}

	public boolean hasError() {
		return item == null;
	}

	@Nullable
	public String getErrorMsg() {
		return errorMsg;
	}

	@Nullable
	public String getRefusedType() {
		return refusedType;
	}

	public long getRefusedSize() {
		return refusedSize;
	}

	public boolean wasNotCleaned() {
		return notCleaned;
	}

}
