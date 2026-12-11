package com.professor.zerion.android.conversation;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ChatDaysTest {

	private static final TimeZone ZONE = TimeZone.getTimeZone("Europe/Amsterdam");

	private static long at(int year, int month, int day, int hour, int minute) {
		Calendar c = Calendar.getInstance(ZONE);
		c.clear();
		c.set(year, month - 1, day, hour, minute);
		return c.getTimeInMillis();
	}

	@Test
	public void theFirstMessageAlwaysStartsADay() {
		assertTrue(ChatDays.startsDay(at(2026, 12, 11, 9, 2), -1, ZONE));
	}

	@Test
	public void messagesOnTheSameDayShareOneSeparator() {
		assertFalse(ChatDays.startsDay(at(2026, 12, 11, 23, 59),
				at(2026, 12, 11, 0, 0), ZONE));
	}

	@Test
	public void aMessageAfterMidnightStartsANewDay() {
		assertTrue(ChatDays.startsDay(at(2026, 12, 12, 0, 0),
				at(2026, 12, 11, 23, 59), ZONE));
	}

	@Test
	public void theSameDateInAnotherYearIsAnotherDay() {
		assertTrue(ChatDays.startsDay(at(2027, 12, 11, 9, 0),
				at(2026, 12, 11, 9, 0), ZONE));
	}

	@Test
	public void theDayFollowsTheLocalClockNotUtc() {
		long lateEvening = at(2026, 12, 11, 23, 30);
		long justAfter = at(2026, 12, 12, 0, 30);
		assertTrue(ChatDays.startsDay(justAfter, lateEvening, ZONE));
		assertFalse(ChatDays.startsDay(justAfter, lateEvening,
				TimeZone.getTimeZone("UTC")));
	}

	@Test
	public void todayAndYesterdayAreCountedInCalendarDays() {
		long now = at(2026, 12, 11, 0, 5);
		assertEquals(0, ChatDays.daysAgo(at(2026, 12, 11, 0, 1), now, ZONE));
		assertEquals(1, ChatDays.daysAgo(at(2026, 12, 10, 23, 59), now, ZONE));
		assertEquals(2, ChatDays.daysAgo(at(2026, 12, 9, 12, 0), now, ZONE));
	}

	@Test
	public void yesterdayAcrossNewYearIsStillYesterday() {
		long now = at(2027, 1, 1, 8, 0);
		assertEquals(1, ChatDays.daysAgo(at(2026, 12, 31, 22, 0), now, ZONE));
		assertTrue(ChatDays.daysAgo(at(2026, 12, 30, 22, 0), now, ZONE) > 1);
	}

	@Test
	public void olderYearsAreToldApart() {
		long now = at(2027, 1, 1, 8, 0);
		assertFalse(ChatDays.sameYear(at(2026, 12, 30, 22, 0), now, ZONE));
		assertTrue(ChatDays.sameYear(at(2027, 1, 1, 0, 0), now, ZONE));
	}
}
