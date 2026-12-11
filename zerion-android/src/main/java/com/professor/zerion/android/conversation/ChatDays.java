package com.professor.zerion.android.conversation;

import android.content.Context;
import android.text.format.DateUtils;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

final class ChatDays {

	private ChatDays() {
	}

	static boolean startsDay(long time, long previousTime, TimeZone zone) {
		if (previousTime < 0) return true;
		return dayNumber(time, zone) != dayNumber(previousTime, zone);
	}

	static long dayNumber(long time, TimeZone zone) {
		Calendar c = Calendar.getInstance(zone);
		c.setTimeInMillis(time);
		return c.get(Calendar.YEAR) * 400L + c.get(Calendar.DAY_OF_YEAR);
	}

	static int daysAgo(long time, long now, TimeZone zone) {
		Calendar day = Calendar.getInstance(zone);
		day.setTimeInMillis(time);
		Calendar today = Calendar.getInstance(zone);
		today.setTimeInMillis(now);
		if (day.get(Calendar.YEAR) == today.get(Calendar.YEAR)) {
			return today.get(Calendar.DAY_OF_YEAR)
					- day.get(Calendar.DAY_OF_YEAR);
		}
		today.add(Calendar.DAY_OF_YEAR, -1);
		if (day.get(Calendar.YEAR) == today.get(Calendar.YEAR)
				&& day.get(Calendar.DAY_OF_YEAR)
				== today.get(Calendar.DAY_OF_YEAR)) {
			return 1;
		}
		return Integer.MAX_VALUE;
	}

	static boolean sameYear(long time, long now, TimeZone zone) {
		Calendar day = Calendar.getInstance(zone);
		day.setTimeInMillis(time);
		Calendar today = Calendar.getInstance(zone);
		today.setTimeInMillis(now);
		return day.get(Calendar.YEAR) == today.get(Calendar.YEAR);
	}

	static String label(Context ctx, long time, long now) {
		TimeZone zone = TimeZone.getDefault();
		int ago = daysAgo(time, now, zone);
		CharSequence text;
		if (ago == 0 || ago == 1) {
			text = DateUtils.getRelativeTimeSpanString(time, now,
					DateUtils.DAY_IN_MILLIS);
		} else {
			int flags = DateUtils.FORMAT_SHOW_DATE
					| DateUtils.FORMAT_SHOW_WEEKDAY
					| DateUtils.FORMAT_ABBREV_ALL;
			flags |= sameYear(time, now, zone) ? DateUtils.FORMAT_NO_YEAR
					: DateUtils.FORMAT_SHOW_YEAR;
			text = DateUtils.formatDateTime(ctx, time, flags);
		}
		return text.toString().toUpperCase(Locale.getDefault());
	}
}
