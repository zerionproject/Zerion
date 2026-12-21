package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.professor.zerion.R;

public final class WalletTxIdText extends AppCompatTextView {

	private boolean open;
	private final OnClickListener flip = v -> open(!open);

	public WalletTxIdText(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		open(false);
	}

	boolean isOpen() {
		return open;
	}

	void open(boolean next) {
		open = next;
		setTextIsSelectable(false);
		setSingleLine(!next);
		setEllipsize(next ? null : TextUtils.TruncateAt.MIDDLE);
		if (next) setTextIsSelectable(true);
		setOnClickListener(flip);
		ViewCompat.replaceAccessibilityAction(this,
				AccessibilityNodeInfoCompat.AccessibilityActionCompat
						.ACTION_CLICK,
				getContext().getString(next ? R.string.wt9_txid_show_short
						: R.string.wt9_txid_show_full), null);
	}
}
