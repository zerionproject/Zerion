package com.professor.zerion.android.vault.ui;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthNodeStatus;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthNodeScreenTest {

	private static final String OWN =
			"http://2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:8545";
	private static final List<EthEndpoint> R_ =
			EthEndpointConfig.defaultReads();
	private static final List<EthEndpoint> S_ =
			EthEndpointConfig.defaultSends();
	private static final EthEndpointConfig.Health.State OK =
			EthEndpointConfig.Health.State.OK;
	private static final EthEndpointConfig.Health.State UNCHECKED =
			EthEndpointConfig.Health.State.UNCHECKED;
	private static final EthEndpointConfig.Health.State UNREACHABLE =
			EthEndpointConfig.Health.State.UNREACHABLE;

	private static final class Asked implements EthNodeSettings.Host {

		final List<EthEndpointConfig> saved = new ArrayList<>();
		final List<EthEndpoint> checked = new ArrayList<>();
		final List<Consumer<EthNodeStatus>> watchers = new ArrayList<>();
		int stopped;

		@Override
		public void save(EthEndpointConfig config) {
			saved.add(config);
		}

		@Override
		public EthEndpointConfig.Health.State state(EthEndpoint e) {
			return UNCHECKED;
		}

		@Override
		public void check(EthEndpoint e,
				Consumer<EthEndpointConfig.Health.State> done) {
			checked.add(e);
			done.accept(OK);
		}

		@Override
		public Runnable watch(Consumer<EthNodeStatus> shown) {
			watchers.add(shown);
			return () -> stopped++;
		}
	}

	private final Asked asked = new Asked();

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private EthNodeSettings open(FragmentActivity a, EthEndpointConfig cfg) {
		EthNodeSettings s = EthNodeSettings.open(a, cfg, asked);
		s.dialog.show();
		idle();
		return s;
	}

	private static EthNodeStatus.Line line(EthEndpoint e,
			EthEndpointConfig.Health.State state) {
		return new EthNodeStatus.Line(e, state);
	}

	private static EthNodeStatus pair(EthEndpointConfig.Health.State first,
			EthEndpointConfig.Health.State second, int answering,
			boolean allChecked) {
		return new EthNodeStatus(Arrays.asList(line(R_.get(0), first),
				line(R_.get(1), second)), line(S_.get(0), OK), answering, 7,
				allChecked, false, false);
	}

	private static String text(EthNodeSettings s, int id) {
		return ((TextView) s.dialog.findViewById(id)).getText().toString();
	}

	private static int shown(EthNodeSettings s, int id) {
		return s.dialog.findViewById(id).getVisibility();
	}

	@Test
	public void theBlockIsFilledWithoutAPressAndKeptCurrent() throws Exception {
		FragmentActivity a = host();
		EthNodeSettings s = open(a, EthEndpointConfig.defaults());
		assertTrue(SecureDialogs.isProtected(s.dialog.getWindow()));
		assertEquals(1, asked.watchers.size());
		assertEquals(a.getString(R.string.eth_net10_count_checking),
				text(s, R.id.eth_net10_read_1_host));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_row_send));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_summary));
		asked.watchers.get(0).accept(pair(OK, UNCHECKED, 1, false));
		idle();
		String reachable = a.getString(R.string.eth_nodes_state_ok);
		assertEquals("ethereum-rpc.publicnode.com",
				text(s, R.id.eth_net10_read_1_host));
		assertEquals(a.getString(R.string.eth_net10_row_detail,
				a.getString(R.string.eth_net10_role_read), reachable),
				text(s, R.id.eth_net10_read_1_detail));
		assertEquals("public-eth.nownodes.io",
				text(s, R.id.eth_net10_read_2_host));
		assertEquals(a.getString(R.string.eth_net10_row_detail,
				a.getString(R.string.eth_net10_role_read),
				a.getString(R.string.eth_nodes_state_checking)),
				text(s, R.id.eth_net10_read_2_detail));
		assertEquals("rpc.flashbots.net", text(s, R.id.eth_net10_send_host));
		assertEquals(a.getString(R.string.eth_net10_row_detail,
				a.getString(R.string.eth_net10_role_send), reachable),
				text(s, R.id.eth_net10_send_detail));
		assertEquals(View.VISIBLE, shown(s, R.id.eth_net10_row_read_2));
		assertEquals(View.VISIBLE, shown(s, R.id.eth_net10_row_send));
		assertEquals(a.getString(R.string.eth_net10_count_checking),
				text(s, R.id.eth_net10_summary));
		assertEquals(a.getString(R.string.eth_net10_row_spoken,
				a.getString(R.string.eth_net10_role_read),
				"ethereum-rpc.publicnode.com", reachable),
				s.dialog.findViewById(R.id.eth_net10_row_read_1)
						.getContentDescription().toString());
		Thread worker = new Thread(() -> asked.watchers.get(0).accept(
				pair(OK, UNREACHABLE, 6, true)));
		worker.start();
		worker.join(5_000);
		idle();
		assertEquals(a.getString(R.string.eth_net10_row_detail,
				a.getString(R.string.eth_net10_role_read),
				a.getString(R.string.eth_nodes_state_unreachable)),
				text(s, R.id.eth_net10_read_2_detail));
		assertEquals(a.getString(R.string.eth_net10_count, 6, 7),
				text(s, R.id.eth_net10_summary));
		assertEquals("6 of 7 built-in read sources are answering",
				text(s, R.id.eth_net10_summary));
		assertEquals(View.VISIBLE, shown(s, R.id.eth_net10_summary));
		assertSame(s.dialog, ShadowDialog.getLatestDialog());
		assertTrue(asked.checked.isEmpty());
		assertEquals(0, asked.stopped);
	}

	@Test
	public void theWatchEndsWhenTheScreenCloses() {
		FragmentActivity a = host();
		EthNodeSettings s = open(a, EthEndpointConfig.defaults());
		s.dialog.dismiss();
		idle();
		assertEquals(1, asked.stopped);
		asked.watchers.get(0).accept(pair(OK, OK, 7, true));
		idle();
		assertEquals(a.getString(R.string.eth_net10_count_checking),
				text(s, R.id.eth_net10_read_1_host));
	}

	@Test
	public void emptyFieldsSayAutomaticAndTheTextExplainsTheSwitching() {
		FragmentActivity a = host();
		EthNodeSettings s = open(a, EthEndpointConfig.defaults());
		for (int id : new int[] {R.id.eth_til_read_a, R.id.eth_til_read_b,
				R.id.eth_til_send}) {
			TextInputLayout til = s.dialog.findViewById(id);
			assertNotNull(til.getPlaceholderText());
			assertEquals("Automatic", til.getPlaceholderText().toString());
		}
		String intro = a.getString(R.string.eth_net10_intro);
		assertTrue(intro.contains("two independent sources"));
		assertTrue(intro.contains("switches by itself"));
		assertTrue(intro.contains("Tor"));
		assertEquals("", text(s, R.id.eth_node_read_a));
		assertEquals("", text(s, R.id.eth_node_send));
	}

	@Test
	public void anOwnNodeAloneIsNamedAsSuchWithoutTheBuiltInCount() {
		FragmentActivity a = host();
		EthEndpointConfig cfg = EthEndpointConfig.defaults()
				.withOwnNode(OWN, false);
		EthNodeSettings s = open(a, cfg);
		EthEndpoint own = cfg.ownNodeEndpoint();
		s.show(a, new EthNodeStatus(Collections.singletonList(line(own, OK)),
				line(S_.get(0), UNREACHABLE), 0, 7, false, true, true));
		assertEquals(own.shortLabel(), text(s, R.id.eth_net10_read_1_host));
		assertFalse(text(s, R.id.eth_net10_read_1_host).contains(
				own.host));
		assertEquals(a.getString(R.string.eth_net10_row_detail,
				a.getString(R.string.eth_net10_role_own),
				a.getString(R.string.eth_nodes_state_ok)),
				text(s, R.id.eth_net10_read_1_detail));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_row_read_2));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_summary));
		assertEquals(a.getString(R.string.eth_net10_row_detail,
				a.getString(R.string.eth_net10_role_send),
				a.getString(R.string.eth_nodes_state_unreachable)),
				text(s, R.id.eth_net10_send_detail));
		s.show(a, new EthNodeStatus(Arrays.asList(line(own, OK),
				line(R_.get(0), OK)), line(S_.get(0), OK), 7, 7, true, true,
				false));
		assertEquals(View.VISIBLE, shown(s, R.id.eth_net10_row_read_2));
		assertEquals(a.getString(R.string.eth_net10_row_detail,
				a.getString(R.string.eth_net10_role_read),
				a.getString(R.string.eth_nodes_state_ok)),
				text(s, R.id.eth_net10_read_2_detail));
		assertEquals(View.VISIBLE, shown(s, R.id.eth_net10_summary));
	}

	@Test
	public void missingSourcesAndAMissingSendNodeAreSaidInWords() {
		FragmentActivity a = host();
		EthNodeSettings s = open(a, EthEndpointConfig.defaults());
		s.show(a, new EthNodeStatus(Collections.emptyList(), null, 0, 7,
				true, false, false));
		assertEquals(a.getString(R.string.eth_net10_no_read),
				text(s, R.id.eth_net10_read_1_host));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_read_1_detail));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_row_read_2));
		assertEquals(a.getString(R.string.eth_net10_no_send),
				text(s, R.id.eth_net10_send_host));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_send_detail));
		assertEquals(a.getString(R.string.eth_net10_count, 0, 7),
				text(s, R.id.eth_net10_summary));
		s.show(a, pair(OK, OK, 7, true));
		assertEquals(View.VISIBLE, shown(s, R.id.eth_net10_read_1_detail));
		assertEquals(View.VISIBLE, shown(s, R.id.eth_net10_send_detail));
	}

	@Test
	public void pausedSettingsShowNothingAsInUse() {
		FragmentActivity a = host();
		EthNodeSettings s = open(a, EthEndpointConfig.blockedUntilConfirmed());
		assertEquals(View.VISIBLE, s.blocked.getVisibility());
		assertEquals(a.getString(R.string.eth_net10_paused),
				text(s, R.id.eth_net10_read_1_host));
		s.show(a, new EthNodeStatus(Collections.emptyList(), null, 0, 0,
				false, false, false));
		assertEquals(a.getString(R.string.eth_net10_paused),
				text(s, R.id.eth_net10_read_1_host));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_row_send));
		assertEquals(View.GONE, shown(s, R.id.eth_net10_summary));
	}

	@Test
	public void theCheckButtonsStillCheckWhatWasTyped() {
		FragmentActivity a = host();
		EthNodeSettings s = open(a, EthEndpointConfig.defaults());
		s.readA.setText("https://rpc.example.org");
		s.dialog.findViewById(R.id.eth_node_read_a_check).performClick();
		idle();
		assertEquals(1, asked.checked.size());
		assertEquals("https://rpc.example.org/", asked.checked.get(0).url);
		assertTrue(asked.checked.get(0).userEntered());
		assertEquals(a.getString(R.string.eth_nodes_state_ok),
				text(s, R.id.eth_node_read_a_state));
		s.send.setText("https://send.example.org");
		s.dialog.findViewById(R.id.eth_node_send_check).performClick();
		idle();
		assertEquals("https://send.example.org/", asked.checked.get(1).url);
		s.save.performClick();
		idle();
		assertEquals(1, asked.saved.size());
		assertEquals("https://rpc.example.org", asked.saved.get(0).readA);
		assertEquals("https://send.example.org", asked.saved.get(0).send);
		assertEquals(1, asked.stopped);
	}

	@Test
	@Config(sdk = 29, qualifiers = "ar")
	public void theBlockIsShownRightToLeftToo() {
		FragmentActivity a = host();
		EthNodeSettings s = open(a, EthEndpointConfig.defaults());
		s.show(a, pair(OK, OK, 7, true));
		assertEquals(View.VISIBLE, shown(s, R.id.eth_net10_row_read_1));
		assertTrue(text(s, R.id.eth_net10_read_1_host).contains(
				"ethereum-rpc.publicnode.com"));
		assertEquals(View.TEXT_ALIGNMENT_VIEW_START,
				s.dialog.findViewById(R.id.eth_net10_read_1_host)
						.getTextAlignment());
	}

	@Test
	public void theNewTextsFollowTheTextRules() {
		FragmentActivity a = host();
		int[] all = {R.string.eth_net10_intro, R.string.eth_net10_in_use,
				R.string.eth_net10_role_read, R.string.eth_net10_role_own,
				R.string.eth_net10_role_send, R.string.eth_net10_row_detail,
				R.string.eth_net10_row_spoken, R.string.eth_net10_no_read,
				R.string.eth_net10_no_send, R.string.eth_net10_paused,
				R.string.eth_net10_count, R.string.eth_net10_count_checking,
				R.string.eth_net10_automatic, R.string.eth_net10_send_alone};
		for (int id : all) {
			String text = a.getString(id);
			String lower = text.toLowerCase(Locale.ROOT);
			assertFalse(text.trim().isEmpty());
			for (String banned : new String[] {"\u2014", "\u2013", "real",
					"actually", "simply", "server", "relay", "<", "&"}) {
				assertFalse(text, lower.contains(banned));
			}
		}
	}
}
