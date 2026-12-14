package com.professor.zerion.android.view;

import android.content.Context;
import android.view.View;
import android.view.View.MeasureSpec;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class TileGridTest {

	private static final int WIDTH = 616;
	private static final int TILE_HEIGHT = 90;

	private static View tile(Context ctx) {
		View v = new View(ctx);
		v.setMinimumHeight(TILE_HEIGHT);
		return v;
	}

	private static TileGrid laidOut(int tiles, int hidden, boolean rtl) {
		Context ctx = RuntimeEnvironment.getApplication();
		TileGrid grid = new TileGrid(ctx);
		if (rtl) grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
		for (int i = 0; i < tiles; i++) {
			View v = tile(ctx);
			if (i == hidden) v.setVisibility(View.GONE);
			grid.addView(v);
		}
		grid.measure(MeasureSpec.makeMeasureSpec(WIDTH, MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
		grid.layout(0, 0, WIDTH, grid.getMeasuredHeight());
		return grid;
	}

	private static int gap(TileGrid grid) {
		return Math.round(8 * grid.getResources().getDisplayMetrics().density);
	}

	@Test
	public void sevenTilesSitInThreeColumns() {
		TileGrid grid = laidOut(7, -1, false);
		int gap = gap(grid);
		int cell = (WIDTH - 2 * gap) / 3;
		for (int i = 0; i < 7; i++) {
			View v = grid.getChildAt(i);
			assertEquals("tile " + i, cell, v.getWidth());
			assertEquals("tile " + i, (i % 3) * (cell + gap), v.getLeft());
			assertEquals("tile " + i, (i / 3) * (TILE_HEIGHT + gap),
					v.getTop());
		}
		assertEquals(3 * TILE_HEIGHT + 2 * gap, grid.getMeasuredHeight());
	}

	@Test
	public void aHiddenTileLeavesNoHole() {
		TileGrid grid = laidOut(7, 1, false);
		int gap = gap(grid);
		int cell = (WIDTH - 2 * gap) / 3;
		assertEquals(0, grid.getChildAt(0).getLeft());
		assertEquals(cell + gap, grid.getChildAt(2).getLeft());
		assertEquals(0, grid.getChildAt(2).getTop());
		assertEquals(0, grid.getChildAt(4).getLeft());
		assertEquals(TILE_HEIGHT + gap, grid.getChildAt(4).getTop());
		assertEquals(2 * TILE_HEIGHT + gap, grid.getMeasuredHeight());
	}

	@Test
	public void theFirstTileStartsOnTheRightInARightToLeftLanguage() {
		TileGrid grid = laidOut(4, -1, true);
		View first = grid.getChildAt(0);
		View second = grid.getChildAt(1);
		assertEquals(WIDTH, first.getRight());
		assertTrue(second.getRight() < first.getLeft());
		assertEquals(WIDTH, grid.getChildAt(3).getRight());
	}
}
