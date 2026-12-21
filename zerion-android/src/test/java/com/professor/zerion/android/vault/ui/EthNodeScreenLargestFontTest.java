package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.maxfont.MaxFontTest;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthNodeStatus;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29, qualifiers = "w320dp-h640dp-xhdpi")
public class EthNodeScreenLargestFontTest extends MaxFontTest {

	private static final EthNodeSettings.Host QUIET =
			new EthNodeSettings.Host() {
				@Override
				public void save(EthEndpointConfig config) {
				}

				@Override
				public EthEndpointConfig.Health.State state(EthEndpoint e) {
					return EthEndpointConfig.Health.State.UNCHECKED;
				}

				@Override
				public void check(EthEndpoint e,
						Consumer<EthEndpointConfig.Health.State> done) {
				}
			};

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static int px(View v, int dp) {
		return Math.round(dp * v.getResources().getDisplayMetrics().density);
	}

	private static void texts(View v, List<TextView> out) {
		if (v.getVisibility() != View.VISIBLE) return;
		if (v instanceof TextView) {
			if (((TextView) v).length() > 0) out.add((TextView) v);
			return;
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				texts(g.getChildAt(i), out);
			}
		}
	}

	private static void whole(View root, View card) {
		for (int i = 0; i < 3; i++) {
			layoutIn(root, px(root, 320), px(root, 640));
			idle();
		}
		layoutIn(root, px(root, 320), px(root, 640));
		List<TextView> all = new ArrayList<>();
		texts(card, all);
		assertTrue(all.size() >= 2);
		for (TextView t : all) {
			String what = t.getText().toString();
			Layout l = t.getLayout();
			assertTrue(what, l != null);
			assertTrue(what, shownWhole(t));
			int room = t.getWidth() - t.getCompoundPaddingLeft()
					- t.getCompoundPaddingRight();
			for (int line = 0; line < l.getLineCount(); line++) {
				assertTrue(what, l.getLineMax(line) <= room + 1);
			}
			assertTrue(what, l.getHeight() + t.getCompoundPaddingTop()
					+ t.getCompoundPaddingBottom() <= t.getHeight() + 1);
			int[] at = boundsIn(t, card);
			assertTrue(what, at[0] >= 0 && at[2] <= card.getWidth());
			assertTrue(what, at[1] >= 0 && at[3] <= card.getHeight());
		}
	}

	@Test
	public void everyLineOfTheBlockIsShownWholeAtTheLargestFont() {
		Largest a = activity();
		EthNodeSettings s = EthNodeSettings.open(a,
				EthEndpointConfig.defaults(), QUIET);
		s.dialog.show();
		idle();
		View root = s.summary.getRootView();
		View card = s.dialog.findViewById(R.id.eth_net10_status);
		assertEquals(MAX_FONT_SCALE,
				root.getResources().getConfiguration().fontScale, 0.001f);
		whole(root, card);
		List<EthEndpoint> reads = EthEndpointConfig.defaultReads();
		s.show(a, new EthNodeStatus(Arrays.asList(
				new EthNodeStatus.Line(reads.get(3),
						EthEndpointConfig.Health.State.OK),
				new EthNodeStatus.Line(reads.get(5),
						EthEndpointConfig.Health.State.UNREACHABLE)),
				new EthNodeStatus.Line(
						EthEndpointConfig.defaultSends().get(0),
						EthEndpointConfig.Health.State.OK), 6, 7, true, false,
				false));
		whole(root, card);
		s.show(a, new EthNodeStatus(new ArrayList<>(), null, 0, 7, false,
				false, false));
		whole(root, card);
	}
}
