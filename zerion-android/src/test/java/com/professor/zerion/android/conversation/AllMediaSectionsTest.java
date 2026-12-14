package com.professor.zerion.android.conversation;

import android.content.Context;

import com.professor.zerion.android.conversation.AllMediaSections.Counts;
import com.professor.zerion.android.conversation.AllMediaSections.Row;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.conversation.AllMediaSections.HEADER_FILES;
import static com.professor.zerion.android.conversation.AllMediaSections.HEADER_MONTH;
import static com.professor.zerion.android.conversation.AllMediaSections.HEADER_THIS_WEEK;
import static com.professor.zerion.android.conversation.AllMediaSections.KIND_FILE;
import static com.professor.zerion.android.conversation.AllMediaSections.KIND_PHOTO;
import static com.professor.zerion.android.conversation.AllMediaSections.KIND_VIDEO;
import static com.professor.zerion.android.conversation.AllMediaSections.ROW_FILE;
import static com.professor.zerion.android.conversation.AllMediaSections.ROW_HEADER;
import static com.professor.zerion.android.conversation.AllMediaSections.ROW_TILE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class AllMediaSectionsTest {

	private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

	private static long at(int year, int month, int day, int hour) {
		Calendar c = Calendar.getInstance(UTC, Locale.US);
		c.clear();
		c.set(year, month, day, hour, 0, 0);
		return c.getTimeInMillis();
	}

	private static final long NOW = at(2026, Calendar.DECEMBER, 16, 10);

	@Test
	public void theWeekStartsOnTheFirstDayOfTheWeekOfTheLanguage() {
		assertEquals(at(2026, Calendar.DECEMBER, 13, 0),
				AllMediaSections.weekStart(NOW, UTC, Locale.US));
		assertEquals(at(2026, Calendar.DECEMBER, 14, 0),
				AllMediaSections.weekStart(NOW, UTC, Locale.GERMANY));
	}

	@Test
	public void picturesAreGroupedByThisWeekThenByMonthAndFilesComeLast() {
		long[] times = {
				at(2026, Calendar.DECEMBER, 15, 9),
				at(2026, Calendar.DECEMBER, 14, 9),
				at(2026, Calendar.DECEMBER, 13, 0),
				at(2026, Calendar.DECEMBER, 12, 23),
				at(2026, Calendar.DECEMBER, 2, 9),
				at(2026, Calendar.OCTOBER, 20, 9),
				at(2025, Calendar.OCTOBER, 20, 9)};
		int[] kinds = {KIND_PHOTO, KIND_FILE, KIND_VIDEO, KIND_PHOTO,
				KIND_FILE, KIND_PHOTO, KIND_VIDEO};

		List<Row> rows = AllMediaSections.rows(times, kinds, NOW, UTC,
				Locale.US);

		int[] types = {ROW_HEADER, ROW_TILE, ROW_TILE, ROW_HEADER, ROW_TILE,
				ROW_HEADER, ROW_TILE, ROW_HEADER, ROW_TILE, ROW_HEADER,
				ROW_FILE, ROW_FILE};
		int[] items = {-1, 0, 2, -1, 3, -1, 5, -1, 6, -1, 1, 4};
		int[] headers = {HEADER_THIS_WEEK, -1, -1, HEADER_MONTH, -1,
				HEADER_MONTH, -1, HEADER_MONTH, -1, HEADER_FILES, -1, -1};
		assertEquals(types.length, rows.size());
		for (int i = 0; i < types.length; i++) {
			assertEquals("row " + i, types[i], rows.get(i).type);
			assertEquals("row " + i, items[i], rows.get(i).item);
			assertEquals("row " + i, headers[i], rows.get(i).header);
		}
		assertFalse(rows.get(3).otherYear);
		assertFalse(rows.get(5).otherYear);
		assertTrue(rows.get(7).otherYear);
		assertEquals("December", AllMediaActivity.monthLabel(
				rows.get(3).monthStart, rows.get(3).otherYear, Locale.US, UTC));
		assertEquals("October", AllMediaActivity.monthLabel(
				rows.get(5).monthStart, rows.get(5).otherYear, Locale.US, UTC));
		String otherYear = AllMediaActivity.monthLabel(rows.get(7).monthStart,
				rows.get(7).otherYear, Locale.US, UTC);
		assertTrue(otherYear, otherYear.startsWith("October"));
		assertTrue(otherYear, otherYear.endsWith("2025"));
	}

	@Test
	public void nothingSharedGivesNoRows() {
		assertTrue(AllMediaSections.rows(new long[0], new int[0], NOW, UTC,
				Locale.US).isEmpty());
	}

	@Test
	public void onlyFilesGiveOnlyTheFilesSection() {
		List<Row> rows = AllMediaSections.rows(
				new long[] {NOW - 1000, at(2020, Calendar.MAY, 1, 1)},
				new int[] {KIND_FILE, KIND_FILE}, NOW, UTC, Locale.US);
		assertEquals(3, rows.size());
		assertEquals(HEADER_FILES, rows.get(0).header);
		assertEquals(ROW_FILE, rows.get(1).type);
		assertEquals(ROW_FILE, rows.get(2).type);
	}

	@Test
	public void theCountLineNamesOnlyWhatIsThere() {
		Context ctx = RuntimeEnvironment.getApplication();
		Counts all = AllMediaSections.count(new int[] {KIND_PHOTO, KIND_PHOTO,
				KIND_VIDEO, KIND_FILE, KIND_FILE, KIND_FILE});
		assertEquals(2, all.photos);
		assertEquals(1, all.videos);
		assertEquals(3, all.files);
		assertEquals("2 photos · 1 video · 3 files",
				AllMediaActivity.countLine(ctx, all));
		assertEquals("1 photo", AllMediaActivity.countLine(ctx,
				AllMediaSections.count(new int[] {KIND_PHOTO})));
		assertEquals("1 file", AllMediaActivity.countLine(ctx,
				AllMediaSections.count(new int[] {KIND_FILE})));
		assertEquals("", AllMediaActivity.countLine(ctx,
				AllMediaSections.count(new int[0])));
	}
}
