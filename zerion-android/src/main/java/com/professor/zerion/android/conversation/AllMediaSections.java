package com.professor.zerion.android.conversation;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

@NotNullByDefault
final class AllMediaSections {

	static final int KIND_PHOTO = 0;
	static final int KIND_VIDEO = 1;
	static final int KIND_FILE = 2;

	static final int ROW_HEADER = 0;
	static final int ROW_TILE = 1;
	static final int ROW_FILE = 2;

	static final int HEADER_THIS_WEEK = 0;
	static final int HEADER_MONTH = 1;
	static final int HEADER_FILES = 2;

	static final class Row {

		final int type;
		final int header;
		final long monthStart;
		final boolean otherYear;
		final int item;

		private Row(int type, int header, long monthStart, boolean otherYear,
				int item) {
			this.type = type;
			this.header = header;
			this.monthStart = monthStart;
			this.otherYear = otherYear;
			this.item = item;
		}

		private static Row header(int header, long monthStart,
				boolean otherYear) {
			return new Row(ROW_HEADER, header, monthStart, otherYear, -1);
		}

		private static Row of(int type, int item) {
			return new Row(type, -1, 0L, false, item);
		}
	}

	static final class Counts {

		final int photos;
		final int videos;
		final int files;

		Counts(int photos, int videos, int files) {
			this.photos = photos;
			this.videos = videos;
			this.files = files;
		}
	}

	private AllMediaSections() {
	}

	static Counts count(int[] kinds) {
		int photos = 0;
		int videos = 0;
		int files = 0;
		for (int kind : kinds) {
			if (kind == KIND_PHOTO) photos++;
			else if (kind == KIND_VIDEO) videos++;
			else files++;
		}
		return new Counts(photos, videos, files);
	}

	static long weekStart(long now, TimeZone zone, Locale locale) {
		Calendar c = Calendar.getInstance(zone, locale);
		c.setTimeInMillis(now);
		c.set(Calendar.HOUR_OF_DAY, 0);
		c.set(Calendar.MINUTE, 0);
		c.set(Calendar.SECOND, 0);
		c.set(Calendar.MILLISECOND, 0);
		int back = (c.get(Calendar.DAY_OF_WEEK) - c.getFirstDayOfWeek() + 7)
				% 7;
		c.add(Calendar.DAY_OF_MONTH, -back);
		return c.getTimeInMillis();
	}

	static List<Row> rows(long[] times, int[] kinds, long now, TimeZone zone,
			Locale locale) {
		List<Row> out = new ArrayList<>();
		long week = weekStart(now, zone, locale);
		Calendar c = Calendar.getInstance(zone, locale);
		c.setTimeInMillis(now);
		int thisYear = c.get(Calendar.YEAR);
		boolean weekShown = false;
		int shownYear = -1;
		int shownMonth = -1;
		for (int i = 0; i < times.length; i++) {
			if (kinds[i] == KIND_FILE) continue;
			if (times[i] >= week) {
				if (!weekShown) {
					out.add(Row.header(HEADER_THIS_WEEK, 0L, false));
					weekShown = true;
				}
			} else {
				c.setTimeInMillis(times[i]);
				int year = c.get(Calendar.YEAR);
				int month = c.get(Calendar.MONTH);
				if (year != shownYear || month != shownMonth) {
					shownYear = year;
					shownMonth = month;
					c.set(Calendar.DAY_OF_MONTH, 1);
					c.set(Calendar.HOUR_OF_DAY, 12);
					c.set(Calendar.MINUTE, 0);
					c.set(Calendar.SECOND, 0);
					c.set(Calendar.MILLISECOND, 0);
					out.add(Row.header(HEADER_MONTH, c.getTimeInMillis(),
							year != thisYear));
				}
			}
			out.add(Row.of(ROW_TILE, i));
		}
		boolean filesShown = false;
		for (int i = 0; i < times.length; i++) {
			if (kinds[i] != KIND_FILE) continue;
			if (!filesShown) {
				out.add(Row.header(HEADER_FILES, 0L, false));
				filesShown = true;
			}
			out.add(Row.of(ROW_FILE, i));
		}
		return out;
	}
}
