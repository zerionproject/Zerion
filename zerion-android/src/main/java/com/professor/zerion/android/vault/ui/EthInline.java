package com.professor.zerion.android.vault.ui;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.CircularProgressIndicatorSpec;
import com.google.android.material.progressindicator.IndeterminateDrawable;
import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthInline {

	static final int SPINNER_DP = 16;
	static final int TRACK_DP = 2;

	final View root;
	private final View spinner;
	private final TextView text;
	private final View actions;
	private final MaterialButton retry;
	private final MaterialButton link;
	private boolean working;
	private boolean failed;

	EthInline(View root) {
		this.root = root;
		spinner = root.findViewById(R.id.eth_ux10_inline_spinner);
		text = root.findViewById(R.id.eth_ux10_inline_text);
		actions = root.findViewById(R.id.eth_ux10_inline_actions);
		retry = root.findViewById(R.id.eth_ux10_inline_retry);
		link = root.findViewById(R.id.eth_ux10_inline_link);
	}

	static EthInline in(View parent) {
		return new EthInline(parent.findViewById(R.id.eth_ux10_inline));
	}

	static EthInline below(View anchor, int marginHorizontalPx) {
		ViewGroup parent = (ViewGroup) anchor.getParent();
		View made = LayoutInflater.from(anchor.getContext()).inflate(
				R.layout.eth_ux10_inline, parent, false);
		ViewGroup.LayoutParams p = made.getLayoutParams();
		if (p instanceof ViewGroup.MarginLayoutParams) {
			ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) p;
			m.setMarginStart(marginHorizontalPx);
			m.setMarginEnd(marginHorizontalPx);
		}
		parent.addView(made, parent.indexOfChild(anchor) + 1);
		return new EthInline(made);
	}

	boolean working() {
		return working;
	}

	boolean failed() {
		return failed;
	}

	CharSequence message() {
		return text.getText();
	}

	void hide() {
		working = false;
		failed = false;
		text.setText("");
		retry.setOnClickListener(null);
		link.setOnClickListener(null);
		root.setVisibility(View.GONE);
	}

	void working(CharSequence message) {
		working = true;
		failed = false;
		text.setText(message);
		text.setTextColor(MaterialColors.getColor(text,
				R.attr.zerionColorOnSurfaceMuted));
		spinner.setVisibility(View.VISIBLE);
		actions.setVisibility(View.GONE);
		retry.setOnClickListener(null);
		link.setOnClickListener(null);
		root.setVisibility(View.VISIBLE);
	}

	void failed(CharSequence message, @Nullable Runnable again,
			@Nullable CharSequence linkLabel, @Nullable Runnable linkAction) {
		working = false;
		failed = true;
		text.setText(message);
		text.setTextColor(MaterialColors.getColor(text,
				R.attr.zerionColorOnSurface));
		spinner.setVisibility(View.GONE);
		boolean linked = linkLabel != null && linkAction != null;
		retry.setVisibility(again == null ? View.GONE : View.VISIBLE);
		retry.setOnClickListener(again == null ? null : v -> again.run());
		link.setVisibility(linked ? View.VISIBLE : View.GONE);
		link.setText(linked ? linkLabel : "");
		link.setOnClickListener(linked ? v -> linkAction.run() : null);
		actions.setVisibility(again == null && !linked ? View.GONE
				: View.VISIBLE);
		root.setVisibility(View.VISIBLE);
	}

	static final class Button {

		private final MaterialButton button;
		@Nullable
		private CharSequence text;
		@Nullable
		private CharSequence description;
		@Nullable
		private Drawable icon;
		@Nullable
		private ColorStateList tint;
		private int gravity;
		private boolean enabled;
		private boolean running;

		Button(MaterialButton button) {
			this.button = button;
		}

		boolean running() {
			return running;
		}

		void start(@Nullable CharSequence label,
				@Nullable CharSequence spoken, boolean disable) {
			if (!running) {
				text = button.getText();
				description = button.getContentDescription();
				icon = button.getIcon();
				tint = button.getIconTint();
				gravity = button.getIconGravity();
				enabled = button.isEnabled();
				running = true;
				if (disable) button.setEnabled(false);
				button.setIconTint(null);
				button.setIcon(spinner(button));
				if (icon == null) {
					button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
				}
			}
			if (label != null) button.setText(label);
			if (spoken != null) button.setContentDescription(spoken);
		}

		void stop() {
			if (!running) return;
			running = false;
			Drawable shown = button.getIcon();
			button.setIcon(icon);
			if (shown != null) shown.setVisible(false, false);
			button.setIconTint(tint);
			button.setIconGravity(gravity);
			button.setText(text);
			button.setContentDescription(description);
			button.setEnabled(enabled);
		}

		private static Drawable spinner(MaterialButton button) {
			float density = button.getResources().getDisplayMetrics().density;
			CircularProgressIndicatorSpec spec =
					new CircularProgressIndicatorSpec(button.getContext(), null);
			spec.indicatorSize = Math.round(SPINNER_DP * density);
			spec.trackThickness = Math.round(TRACK_DP * density);
			spec.indicatorInset = 0;
			spec.indicatorColors = new int[] {button.getCurrentTextColor()};
			return IndeterminateDrawable.createCircularDrawable(
					button.getContext(), spec);
		}
	}
}
