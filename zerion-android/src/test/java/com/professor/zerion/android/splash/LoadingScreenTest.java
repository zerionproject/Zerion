package com.professor.zerion.android.splash;

import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.ZerionApplication;
import com.professor.zerion.android.ZerionService;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.zerionproject.core.api.lifecycle.LifecycleManager.LifecycleState;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static android.os.Looper.getMainLooper;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class LoadingScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Before
	public void setUp() throws Exception {
		freshProcess();
		animationScale(1f);
	}

	@After
	public void tearDown() throws Exception {
		animationScale(1f);
		ZerionService.cancelPendingExit();
		SplashExitPendingTest.lifecycleIs(LifecycleState.CREATED);
		freshProcess();
	}

	private static void freshProcess() throws Exception {
		Field f = SplashScreenActivity.class
				.getDeclaredField("shownThisProcess");
		f.setAccessible(true);
		f.setBoolean(null, false);
	}

	private static void animationScale(float scale) {
		Settings.Global.putFloat(
				RuntimeEnvironment.getApplication().getContentResolver(),
				Settings.Global.ANIMATOR_DURATION_SCALE, scale);
	}

	private static ActivityController<SplashScreenActivity> launch() {
		return Robolectric.buildActivity(SplashScreenActivity.class).create();
	}

	private static List<String> texts(View v) {
		List<String> out = new ArrayList<>();
		if (v instanceof TextView) {
			if (v.getVisibility() == View.VISIBLE) {
				out.add(((TextView) v).getText().toString());
			}
		} else if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				out.addAll(texts(g.getChildAt(i)));
			}
		}
		return out;
	}

	private static String nextStarted(SplashScreenActivity a) {
		Intent next = shadowOf(a).getNextStartedActivity();
		if (next == null || next.getComponent() == null) return null;
		return next.getComponent().getClassName();
	}

	@Test
	public void aColdStartShowsTheAnimatedMarkAndNothingElse() {
		SplashScreenActivity a = launch().get();
		View loading = a.findViewById(R.id.spLoading);
		assertNotNull("no loading screen at a cold start", loading);
		ZerionMarkView mark = a.findViewById(R.id.spMark);
		assertEquals(View.VISIBLE, mark.getVisibility());
		assertTrue("the mark is not drawn in", mark.isPlaying());
		assertFalse(mark.isStill());
		List<String> shown = texts(loading);
		assertEquals("the loading screen shows more than its status line",
				1, shown.size());
		assertEquals(a.getString(R.string.sp_starting), shown.get(0));
		assertTrue("screenshots are allowed on the loading screen",
				(a.getWindow().getAttributes().flags
						& WindowManager.LayoutParams.FLAG_SECURE) != 0);
	}

	@Test
	public void itGoesAsSoonAsTheNextScreenCanDraw() {
		animationScale(0f);
		ActivityController<SplashScreenActivity> c = launch();
		SplashScreenActivity a = c.get();
		assertNull("the next screen opened before the first frame",
				nextStarted(a));
		long before = SystemClock.uptimeMillis();
		c.start().postCreate(null).resume().visible();
		shadowOf(getMainLooper()).idle();
		assertTrue("the loading screen waited for a fixed time",
				SystemClock.uptimeMillis() - before < a.getResources()
						.getInteger(R.integer.splashScreenDuration));
		assertEquals(ZerionApplication.ENTRY_ACTIVITY.getName(),
				nextStarted(a));
		assertTrue("the loading screen stayed after the app was ready",
				a.isFinishing());
		c.pause().stop().destroy();
		assertFalse("the mark kept animating after it was gone",
				((ZerionMarkView) a.findViewById(R.id.spMark)).isPlaying());
	}

	@Test
	public void itStaysUntilTheMarkHasShone() {
		ActivityController<SplashScreenActivity> c = launch();
		SplashScreenActivity a = c.get();
		long before = SystemClock.uptimeMillis();
		c.start().postCreate(null).resume().visible();
		shadowOf(getMainLooper()).idle();
		if (SystemClock.uptimeMillis() - before < ZerionMarkView.SHINE_END) {
			assertNull("the next screen opened before the mark had shone",
					nextStarted(a));
		}
		shadowOf(getMainLooper()).idleFor(
				Duration.ofMillis(ZerionMarkView.SHINE_END));
		assertTrue(SystemClock.uptimeMillis() - before
				>= ZerionMarkView.SHINE_END);
		assertEquals(ZerionApplication.ENTRY_ACTIVITY.getName(),
				nextStarted(a));
		assertTrue(a.isFinishing());
	}

	@Test
	public void theHoldEndsWithTheShineAndNeverWhenStill() {
		long end = ZerionMarkView.SHINE_END;
		assertEquals(end - 100, SplashScreenActivity.holdMs(true, 100));
		assertEquals(end, SplashScreenActivity.holdMs(true, 0));
		assertEquals(0, SplashScreenActivity.holdMs(true, end));
		assertEquals(0, SplashScreenActivity.holdMs(true, end + 500));
		assertEquals(0, SplashScreenActivity.holdMs(false, 0));
		assertEquals(0, SplashScreenActivity.holdMs(false, 100));
		assertTrue(end >= 1800);
		assertTrue(end <= 2500);
		assertTrue(ZerionMarkView.DRAW_END < end);
	}

	@Test
	public void theUpperBoundCoversTheShineOnlyWhenPlaying() {
		assertEquals(500, SplashScreenActivity.latestMs(false, 500));
		long playing = SplashScreenActivity.latestMs(true, 500);
		assertTrue(playing > ZerionMarkView.SHINE_END);
		assertTrue(playing <= ZerionMarkView.SHINE_END + 100);
	}

	@Test
	public void aSecondOpenMovesOnAtOnce() {
		ActivityController<SplashScreenActivity> first = launch();
		shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(1));
		first.destroy();
		ActivityController<SplashScreenActivity> c = launch();
		SplashScreenActivity a = c.get();
		long before = SystemClock.uptimeMillis();
		c.start().postCreate(null).resume().visible();
		shadowOf(getMainLooper()).idle();
		assertTrue("a second open waited for the animation",
				SystemClock.uptimeMillis() - before
						< ZerionMarkView.SHINE_END);
		assertEquals(ZerionApplication.ENTRY_ACTIVITY.getName(),
				nextStarted(a));
	}

	@Test
	public void aTapMovesOnAtOnceAndOnlyOnce() {
		SplashScreenActivity a = launch().get();
		while (nextStarted(a) != null) {
		}
		assertFalse("the loading screen went before the tap", a.isFinishing());
		a.findViewById(R.id.spLoading).performClick();
		assertEquals(ZerionApplication.ENTRY_ACTIVITY.getName(),
				nextStarted(a));
		assertTrue(a.isFinishing());
		shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(5));
		assertNull("the next screen was opened twice", nextStarted(a));
	}

	@Test
	public void itMovesOnEvenWithoutAFrame() {
		ActivityController<SplashScreenActivity> c = Robolectric
				.buildActivity(SplashScreenActivity.class).create();
		SplashScreenActivity a = c.get();
		shadowOf(getMainLooper()).idleFor(Duration.ofMillis(
				SplashScreenActivity.latestMs(true, a.getResources()
						.getInteger(R.integer.splashScreenDuration))));
		assertEquals(ZerionApplication.ENTRY_ACTIVITY.getName(),
				nextStarted(a));
		assertTrue(a.isFinishing());
		shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(5));
		assertNull("the next screen was opened twice", nextStarted(a));
	}

	@Test
	public void withAnimationsRemovedTheMarkIsStill() {
		animationScale(0f);
		SplashScreenActivity a = launch().get();
		ZerionMarkView mark = a.findViewById(R.id.spMark);
		assertTrue(mark.isStill());
		assertFalse(mark.isPlaying());
		View status = a.findViewById(R.id.spStatus);
		assertEquals(1f, status.getAlpha(), 0f);
		assertEquals(0f, status.getTranslationY(), 0f);
	}

	@Test
	public void aSecondOpenInTheSameProcessIsStill() {
		ActivityController<SplashScreenActivity> first = launch();
		shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(1));
		first.destroy();
		SplashScreenActivity again = launch().get();
		ZerionMarkView mark = again.findViewById(R.id.spMark);
		assertTrue(mark.isStill());
		assertFalse(mark.isPlaying());
	}

	@Test
	public void aStoppingSessionGetsNoLoadingScreen() throws Exception {
		SplashExitPendingTest.lifecycleIs(LifecycleState.STOPPING);
		SplashScreenActivity a = launch().get();
		assertTrue(a.isFinishing());
		assertNull(a.findViewById(R.id.spLoading));
		assertNull(a.findViewById(R.id.spMark));
	}
}
