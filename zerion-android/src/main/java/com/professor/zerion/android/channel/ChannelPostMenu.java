package com.professor.zerion.android.channel;

import com.professor.zerion.R;
import com.professor.zerion.android.selection.SelectionAction;
import com.professor.zerion.android.util.ActionSheet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

@NotNullByDefault
final class ChannelPostMenu {

	interface OnAction {
		void run(SelectionAction action);
	}

	static final SelectionAction[] ORDER = {
			SelectionAction.REPLY,
			SelectionAction.COMMENTS,
			SelectionAction.REACT,
			SelectionAction.COPY,
			SelectionAction.EDIT,
			SelectionAction.SAVE,
			SelectionAction.PIN,
			SelectionAction.UNPIN,
			SelectionAction.COMMENTS_OFF,
			SelectionAction.COMMENTS_ON,
			SelectionAction.INFO,
			SelectionAction.DELETE
	};

	private ChannelPostMenu() {
	}

	static List<SelectionAction> listed(Set<SelectionAction> offered) {
		List<SelectionAction> out = new ArrayList<>();
		for (SelectionAction a : ORDER) {
			if (offered.contains(a)) out.add(a);
		}
		return out;
	}

	@StringRes
	static int label(SelectionAction a) {
		switch (a) {
			case REPLY:
				return R.string.btn_reply;
			case COMMENTS:
				return R.string.channels_action_comments;
			case REACT:
				return R.string.action_react;
			case COPY:
				return R.string.copy_text;
			case EDIT:
				return R.string.action_edit_message;
			case SAVE:
				return R.string.selection_save;
			case PIN:
				return R.string.channels_action_pin;
			case UNPIN:
				return R.string.channels_action_unpin;
			case COMMENTS_OFF:
				return R.string.channels_action_comments_off;
			case COMMENTS_ON:
				return R.string.channels_action_comments_on;
			case DELETE:
				return R.string.channels_action_delete;
			default:
				return R.string.selection_info;
		}
	}

	@DrawableRes
	static int icon(SelectionAction a) {
		switch (a) {
			case REPLY:
				return R.drawable.ic_reply;
			case COMMENTS:
			case COMMENTS_OFF:
			case COMMENTS_ON:
				return R.drawable.ic_chat;
			case REACT:
				return R.drawable.ic_emoji_toggle;
			case COPY:
				return R.drawable.ic_content_copy;
			case EDIT:
				return R.drawable.ic_edit;
			case SAVE:
				return R.drawable.ic_file_download;
			case PIN:
			case UNPIN:
				return R.drawable.ic_pin;
			case DELETE:
				return R.drawable.ic_delete;
			default:
				return R.drawable.ic_info_dark;
		}
	}

	static ActionSheet build(ActionSheet sheet, Set<SelectionAction> offered,
			OnAction onAction) {
		for (SelectionAction a : listed(offered)) {
			if (a == SelectionAction.DELETE) {
				sheet.danger(icon(a), label(a), () -> onAction.run(a));
			} else {
				sheet.action(icon(a), label(a), () -> onAction.run(a));
			}
		}
		return sheet;
	}
}
