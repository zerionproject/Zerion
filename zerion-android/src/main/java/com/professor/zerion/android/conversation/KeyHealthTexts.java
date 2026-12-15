package com.professor.zerion.android.conversation;

import com.professor.zerion.R;

import org.zerionproject.core.api.contact.KeyHealth;

import androidx.annotation.StringRes;

final class KeyHealthTexts {

	private KeyHealthTexts() {
	}

	@StringRes
	static int title(KeyHealth health) {
		switch (health) {
			case OUT_OF_SYNC:
				return R.string.identity_keys_out_of_sync_title;
			case CONNECTIONS_REFUSED:
				return R.string.kh_refused_title;
			case RENEWED_ONE_WAY:
				return R.string.kh_one_way_title;
			default:
				return R.string.kh_not_renewed_title;
		}
	}

	@StringRes
	static int banner(KeyHealth health) {
		switch (health) {
			case CONNECTIONS_REFUSED:
				return R.string.kh_refused_banner;
			case RENEWED_ONE_WAY:
				return R.string.kh_one_way_banner;
			default:
				return R.string.kh_not_renewed_banner;
		}
	}

	@StringRes
	static int message(KeyHealth health) {
		switch (health) {
			case OUT_OF_SYNC:
				return R.string.kh_out_of_sync_message;
			case CONNECTIONS_REFUSED:
				return R.string.kh_refused_message;
			case RENEWED_ONE_WAY:
				return R.string.kh_one_way_message;
			default:
				return R.string.kh_not_renewed_message;
		}
	}
}
