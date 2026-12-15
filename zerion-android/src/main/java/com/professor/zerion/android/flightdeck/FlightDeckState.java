package com.professor.zerion.android.flightdeck;

import org.zerionproject.core.api.connection.TrafficMeter;
import org.zerionproject.core.api.plugin.TorConstants;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;
import javax.annotation.concurrent.Immutable;

@Immutable
@NotNullByDefault
final class FlightDeckState {

	@Immutable
	static final class Row {

		final String name;
		final long total;

		Row(String name, long total) {
			this.name = name;
			this.total = total;
		}
	}

	final boolean counting;
	final long startedAt;
	final long takenAt;
	final long sent;
	final long received;
	final long[] hourly;
	final List<Row> rows;
	final boolean coverTraffic;
	final int liveLinks;
	final int keepLinks;

	FlightDeckState(boolean counting, long startedAt, long takenAt, long sent,
			long received, long[] hourly, List<Row> rows, boolean coverTraffic,
			int liveLinks, int keepLinks) {
		this.counting = counting;
		this.startedAt = startedAt;
		this.takenAt = takenAt;
		this.sent = sent;
		this.received = received;
		this.hourly = hourly.clone();
		this.rows = Collections.unmodifiableList(new ArrayList<>(rows));
		this.coverTraffic = coverTraffic;
		this.liveLinks = liveLinks;
		this.keepLinks = keepLinks;
	}

	long total() {
		return sent + received;
	}

	long busiestHour() {
		long max = 0;
		for (long h : hourly) max = Math.max(max, h);
		return max;
	}

	long largestRow() {
		long max = 0;
		for (Row r : rows) max = Math.max(max, r.total);
		return max;
	}

	FlightDeckState withKeepLinks(int mode) {
		int keep = keepMode(mode);
		if (keep == keepLinks) return this;
		return new FlightDeckState(counting, startedAt, takenAt, sent,
				received, hourly, rows, coverTraffic, liveLinks, keep);
	}

	static int keepMode(int stored) {
		if (stored == TorConstants.KEEP_LINKS_FAVOURITES
				|| stored == TorConstants.KEEP_LINKS_NO_ONE) {
			return stored;
		}
		return TorConstants.KEEP_LINKS_EVERYONE;
	}

	static FlightDeckState of(@Nullable TrafficMeter.Snapshot snapshot,
			Map<Integer, String> names, boolean coverTraffic, int liveLinks,
			int keepLinks) {
		int keep = keepMode(keepLinks);
		if (snapshot == null) {
			return new FlightDeckState(false, 0, 0, 0, 0, new long[0],
					Collections.emptyList(), coverTraffic, liveLinks, keep);
		}
		long[] hourly = new long[snapshot.getHours()];
		for (int i = 0; i < hourly.length; i++) {
			hourly[i] = snapshot.getHourTotal(i);
		}
		List<Row> rows = new ArrayList<>();
		for (TrafficMeter.ContactTraffic c : snapshot.getContacts()) {
			String name = names.get(c.getContactId());
			if (name != null) rows.add(new Row(name, c.getTotal()));
		}
		Collections.sort(rows, (a, b) -> Long.compare(b.total, a.total));
		return new FlightDeckState(true, snapshot.getStartedAt(),
				snapshot.getTakenAt(), snapshot.getSent(),
				snapshot.getReceived(), hourly, rows, coverTraffic, liveLinks,
				keep);
	}
}
