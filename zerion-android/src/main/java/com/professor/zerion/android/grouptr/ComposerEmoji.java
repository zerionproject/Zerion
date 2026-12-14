package com.professor.zerion.android.grouptr;

import android.content.Context;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;

import com.professor.zerion.R;
import com.vanniktech.emoji.EmojiPopup;
import com.vanniktech.emoji.RecentEmoji;
import com.vanniktech.emoji.VariantEmoji;
import com.vanniktech.emoji.emoji.Emoji;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;

import javax.annotation.Nullable;

import androidx.annotation.UiThread;

import static com.professor.zerion.android.util.UiUtils.resolveColorAttribute;

@UiThread
@NotNullByDefault
public final class ComposerEmoji {

	static final int MAX_RECENT = 40;

	private final View root;
	private final ImageView toggle;
	private final EditText input;
	private final Recent recent = new Recent();
	private final Variants variants = new Variants();
	@Nullable
	private EmojiPopup popup;

	private ComposerEmoji(View root, ImageView toggle, EditText input) {
		this.root = root;
		this.toggle = toggle;
		this.input = input;
	}

	public static ComposerEmoji attach(View root, ImageView toggle,
			EditText input) {
		ComposerEmoji emoji = new ComposerEmoji(root, toggle, input);
		toggle.setOnClickListener(v -> emoji.onToggle());
		input.setOnClickListener(v -> emoji.backToKeyboard());
		return emoji;
	}

	private EmojiPopup build() {
		Context ctx = root.getContext();
		return EmojiPopup.Builder.fromRootView(root)
				.setRecentEmoji(recent)
				.setVariantEmoji(variants)
				.setOnEmojiPopupShownListener(() ->
						toggle.setImageResource(R.drawable.ic_keyboard))
				.setOnEmojiPopupDismissListener(() ->
						toggle.setImageResource(R.drawable.ic_emoji_toggle))
				.setKeyboardAnimationStyle(R.style.emoji_fade_animation_style)
				.setIconColor(resolveColorAttribute(ctx,
						R.attr.colorControlNormal))
				.setBackgroundColor(resolveColorAttribute(ctx,
						android.R.attr.colorBackground))
				.build(input);
	}

	private void onToggle() {
		if (!input.isEnabled()) return;
		EmojiPopup p = popup;
		if (p == null) {
			p = build();
			popup = p;
		}
		if (p.isShowing()) {
			p.dismiss();
			showKeyboard();
		} else {
			p.show();
		}
	}

	private void backToKeyboard() {
		EmojiPopup p = popup;
		if (p != null && p.isShowing()) {
			p.dismiss();
			showKeyboard();
		}
	}

	private void showKeyboard() {
		Object service = input.getContext().getSystemService(
				Context.INPUT_METHOD_SERVICE);
		if (service instanceof InputMethodManager && input.requestFocus()) {
			((InputMethodManager) service).showSoftInput(input,
					InputMethodManager.SHOW_IMPLICIT);
		}
	}

	public boolean isShowing() {
		EmojiPopup p = popup;
		return p != null && p.isShowing();
	}

	public void dismiss() {
		EmojiPopup p = popup;
		if (p != null && p.isShowing()) p.dismiss();
	}

	public void release() {
		dismiss();
		popup = null;
		recent.clear();
		variants.clear();
	}

	@NotNullByDefault
	static final class Recent implements RecentEmoji {

		private final LinkedList<Emoji> used = new LinkedList<>();

		@Override
		public Collection<Emoji> getRecentEmojis() {
			return new ArrayList<>(used);
		}

		@Override
		public void addEmoji(Emoji emoji) {
			used.remove(emoji);
			used.addFirst(emoji);
			while (used.size() > MAX_RECENT) used.removeLast();
		}

		@Override
		public void persist() {
		}

		void clear() {
			used.clear();
		}
	}

	@NotNullByDefault
	static final class Variants implements VariantEmoji {

		private final Map<Emoji, Emoji> chosen = new HashMap<>();

		@Override
		public Emoji getVariant(Emoji desiredEmoji) {
			Emoji picked = chosen.get(desiredEmoji.getBase());
			return picked == null ? desiredEmoji : picked;
		}

		@Override
		public void addVariant(Emoji newVariant) {
			chosen.put(newVariant.getBase(), newVariant);
		}

		@Override
		public void persist() {
		}

		void clear() {
			chosen.clear();
		}
	}
}
