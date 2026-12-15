package com.professor.zerion.android.chat;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.professor.zerion.R;
import com.professor.zerion.android.navdrawer.ConnectionChip;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

import androidx.annotation.AttrRes;
import androidx.annotation.StringRes;

import static com.professor.zerion.android.util.UiUtils.resolveColorAttribute;

@NotNullByDefault
final class ConnectionCard {

	enum Kind {NONE, TOR_STARTING, TOR_BUILDING, TOR_PUBLISHING, NO_INTERNET,
		OFFLINE_MESH_ON, OFFLINE_MESH_OFF}

	static final int NO_PROGRESS = -1;
	static final int INDETERMINATE = -2;

	private final View card;
	private final TextView caption;
	private final TextView title;
	private final TextView body;
	private final LinearProgressIndicator progress;
	@Nullable
	private Kind shown;
	private int shownPercent = NO_PROGRESS;

	ConnectionCard(View card) {
		this.card = card;
		caption = card.findViewById(R.id.hmConnectionCaption);
		title = card.findViewById(R.id.hmConnectionTitle);
		body = card.findViewById(R.id.hmConnectionBody);
		progress = card.findViewById(R.id.hmConnectionProgress);
	}

	static Kind kind(@Nullable ConnectionChip.State state, int percent,
			boolean meshRunning) {
		if (state == null) return Kind.NONE;
		switch (state) {
			case CONNECTING:
				if (percent <= 0) return Kind.TOR_STARTING;
				if (percent >= 100) return Kind.TOR_PUBLISHING;
				return Kind.TOR_BUILDING;
			case NO_INTERNET:
				return Kind.NO_INTERNET;
			case OFFLINE_MODE:
				return meshRunning ? Kind.OFFLINE_MESH_ON
						: Kind.OFFLINE_MESH_OFF;
			default:
				return Kind.NONE;
		}
	}

	@StringRes
	static int caption(Kind kind) {
		switch (kind) {
			case TOR_STARTING:
				return R.string.hm_card_tor_starting;
			case TOR_BUILDING:
				return R.string.hm_card_tor_building;
			case TOR_PUBLISHING:
				return R.string.hm_card_tor_publishing;
			case NO_INTERNET:
				return R.string.hm_card_network_caption;
			default:
				return R.string.hm_card_offline_caption;
		}
	}

	@AttrRes
	static int captionColor(Kind kind) {
		switch (kind) {
			case TOR_STARTING:
			case TOR_BUILDING:
			case TOR_PUBLISHING:
				return R.attr.zerionColorWarning;
			case OFFLINE_MESH_ON:
				return R.attr.zerionColorAccentText;
			default:
				return R.attr.zerionColorOnSurfaceMuted;
		}
	}

	static String title(Context ctx, Kind kind, int percent) {
		switch (kind) {
			case TOR_BUILDING:
				return ctx.getString(R.string.hm_card_percent, percent);
			case NO_INTERNET:
				return ctx.getString(
						R.string.contact_connection_tor_no_internet);
			case OFFLINE_MESH_ON:
			case OFFLINE_MESH_OFF:
				return ctx.getString(R.string.hm_card_offline_title);
			default:
				return "";
		}
	}

	@StringRes
	static int body(Kind kind) {
		switch (kind) {
			case NO_INTERNET:
				return R.string.hm_card_network_body;
			case OFFLINE_MESH_ON:
				return R.string.hm_card_offline_mesh_on;
			case OFFLINE_MESH_OFF:
				return R.string.hm_card_offline_mesh_off;
			default:
				return R.string.hm_card_tor_body;
		}
	}

	static int progress(Kind kind, int percent) {
		switch (kind) {
			case TOR_BUILDING:
				return percent;
			case TOR_STARTING:
			case TOR_PUBLISHING:
				return INDETERMINATE;
			default:
				return NO_PROGRESS;
		}
	}

	void bind(@Nullable ConnectionChip.State state, int percent,
			boolean meshRunning) {
		Kind kind = kind(state, percent, meshRunning);
		if (kind == shown && percent == shownPercent) return;
		shown = kind;
		shownPercent = percent;
		if (kind == Kind.NONE) {
			card.setVisibility(View.GONE);
			return;
		}
		Context ctx = card.getContext();
		caption.setText(caption(kind));
		caption.setTextColor(resolveColorAttribute(ctx, captionColor(kind)));
		String heading = title(ctx, kind, percent);
		title.setText(heading);
		title.setVisibility(heading.isEmpty() ? View.GONE : View.VISIBLE);
		body.setText(body(kind));
		int bar = progress(kind, percent);
		if (bar == NO_PROGRESS) {
			progress.setVisibility(View.GONE);
		} else if (bar == INDETERMINATE) {
			if (!progress.isIndeterminate()) {
				progress.setVisibility(View.GONE);
				progress.setIndeterminate(true);
			}
			progress.setVisibility(View.VISIBLE);
		} else {
			if (progress.isIndeterminate()) {
				progress.setVisibility(View.GONE);
				progress.setIndeterminate(false);
			}
			progress.setProgress(bar);
			progress.setVisibility(View.VISIBLE);
		}
		StringBuilder said = new StringBuilder(ctx.getString(caption(kind)));
		if (!heading.isEmpty()) said.append(". ").append(heading);
		said.append(". ").append(ctx.getString(body(kind)));
		said.append(" ").append(ctx.getString(progress(kind, percent)
				== NO_PROGRESS ? R.string.hm_card_open_status
				: R.string.ts_card_open_steps));
		card.setContentDescription(said);
		card.setVisibility(View.VISIBLE);
	}
}
