package com.professor.zerion.android.navdrawer;

import android.content.res.Resources;

import com.professor.zerion.R;
import com.professor.zerion.android.homelist.HomeInvite;
import com.professor.zerion.android.homelist.HomeItem;
import com.professor.zerion.android.homelist.HomeRow;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.app.api.channel.ChannelState;

import java.util.List;

import androidx.annotation.PluralsRes;

@NotNullByDefault
final class HomeCountLine {

	private HomeCountLine() {
	}

	static String text(Resources res, int tab,
			List<? extends HomeItem> items) {
		int rows = 0;
		int online = 0;
		int invites = 0;
		int owned = 0;
		for (HomeItem item : items) {
			if (item instanceof HomeInvite) {
				invites++;
			} else if (item instanceof HomeRow) {
				HomeRow row = (HomeRow) item;
				rows++;
				if (row.getPresence() == HomeRow.Presence.ONLINE) online++;
				Object payload = row.getPayload();
				if (payload instanceof ChannelState
						&& ((ChannelState) payload).weArePublisher()) {
					owned++;
				}
			}
		}
		if (tab == NavDrawerActivity.TAB_CONTACTS) {
			String contacts = count(res, R.plurals.hm_count_contacts, rows);
			if (rows == 0) return contacts;
			return res.getString(R.string.home_row_parts,
					count(res, R.plurals.hm_count_online, online), contacts);
		}
		if (tab == NavDrawerActivity.TAB_GROUPS) {
			String groups = count(res, R.plurals.hm_count_groups, rows);
			if (invites == 0) return groups;
			return res.getString(R.string.home_row_parts, groups,
					count(res, R.plurals.hm_count_invites, invites));
		}
		if (tab == NavDrawerActivity.TAB_CHANNELS) {
			String channels = count(res, R.plurals.hm_count_channels, rows);
			if (owned == 0) return channels;
			return res.getString(R.string.home_row_parts, channels,
					count(res, R.plurals.hm_count_owned, owned));
		}
		return "";
	}

	private static String count(Resources res, @PluralsRes int plural,
			int n) {
		return res.getQuantityString(plural, n, n);
	}
}
