package com.professor.zerion.android.torstart;

import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class TorStartCloserTest {

	private final AtomicInteger closed = new AtomicInteger();
	private final TorStartCloser closer =
			new TorStartCloser(closed::incrementAndGet);

	private static void advance(long ms) {
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
	}

	@Test
	public void theScreenClosesAShortMomentAfterPublishing() {
		closer.update(true);
		assertTrue(closer.isPending());
		advance(TorStartRules.AUTO_CLOSE_MS - 100);
		assertEquals(0, closed.get());
		advance(200);
		assertEquals(1, closed.get());
		assertFalse(closer.isPending());
	}

	@Test
	public void repeatedUpdatesDoNotPushTheCloseBack() {
		closer.update(true);
		advance(1000);
		closer.update(true);
		advance(TorStartRules.AUTO_CLOSE_MS - 900);
		assertEquals(1, closed.get());
	}

	@Test
	public void losingThePublishedStateCancelsTheClose() {
		closer.update(true);
		advance(500);
		closer.update(false);
		advance(TorStartRules.AUTO_CLOSE_MS * 2);
		assertEquals(0, closed.get());
		assertFalse(closer.isPending());
	}

	@Test
	public void nothingClosesWhileNotPublished() {
		closer.update(false);
		advance(TorStartRules.AUTO_CLOSE_MS * 3);
		assertEquals(0, closed.get());
	}

	@Test
	public void cancelStopsAPendingClose() {
		closer.update(true);
		closer.cancel();
		advance(TorStartRules.AUTO_CLOSE_MS * 2);
		assertEquals(0, closed.get());
	}
}
