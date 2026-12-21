package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.text.BidiFormatter;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthNodeStatus;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.function.Consumer;
import java.util.function.Function;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthNodeSettings {

	interface Host {
		void save(EthEndpointConfig config);

		EthEndpointConfig.Health.State state(EthEndpoint endpoint);

		void check(EthEndpoint endpoint,
				Consumer<EthEndpointConfig.Health.State> done);

		default Runnable watch(Consumer<EthNodeStatus> shown) {
			return () -> {
			};
		}
	}

	private static final class Row {

		final View row;
		final TextView host;
		final TextView detail;

		Row(VaultSecureScreen screen, int row, int host, int detail) {
			this.row = screen.find(row);
			this.host = screen.find(host);
			this.detail = screen.find(detail);
		}
	}

	final Dialog dialog;
	final TextInputEditText readA;
	final TextInputEditText readB;
	final TextInputEditText send;
	final TextInputEditText own;
	final MaterialSwitch crossCheck;
	final View save;
	final TextView blocked;
	final TextView summary;
	private final Row firstRead;
	private final Row secondRead;
	private final Row sendNode;

	private EthNodeSettings(VaultSecureScreen screen) {
		dialog = screen.dialog;
		readA = screen.find(R.id.eth_node_read_a);
		readB = screen.find(R.id.eth_node_read_b);
		send = screen.find(R.id.eth_node_send);
		own = screen.find(R.id.eth_node_own);
		crossCheck = screen.find(R.id.eth_node_cross_check);
		save = screen.find(R.id.eth_nodes_save);
		blocked = screen.find(R.id.eth_nodes_blocked);
		summary = screen.find(R.id.eth_net10_summary);
		firstRead = new Row(screen, R.id.eth_net10_row_read_1,
				R.id.eth_net10_read_1_host, R.id.eth_net10_read_1_detail);
		secondRead = new Row(screen, R.id.eth_net10_row_read_2,
				R.id.eth_net10_read_2_host, R.id.eth_net10_read_2_detail);
		sendNode = new Row(screen, R.id.eth_net10_row_send,
				R.id.eth_net10_send_host, R.id.eth_net10_send_detail);
	}

	@StringRes
	static int stateText(EthEndpointConfig.Health.State s) {
		switch (s) {
			case OK:
				return R.string.eth_nodes_state_ok;
			case UNREACHABLE:
				return R.string.eth_nodes_state_unreachable;
			case WRONG_CHAIN:
				return R.string.eth_nodes_state_wrong_chain;
			default:
				return R.string.eth_nodes_state_unchecked;
		}
	}

	@Nullable
	static EthEndpointConfig fromFields(String readA, String readB, String send,
			String own, boolean crossCheck) {
		EthEndpointConfig c = new EthEndpointConfig(readA, readB, send, own,
				crossCheck && !own.trim().isEmpty());
		return c.isValid() ? c : null;
	}

	static EthNodeSettings open(Context ctx, EthEndpointConfig current,
			Host host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.eth_screen_nodes);
		EthNodeSettings s = new EthNodeSettings(screen);
		screen.find(R.id.eth_nodes_back).setOnClickListener(
				v -> s.dialog.dismiss());
		s.blocked.setVisibility(current.blocked ? View.VISIBLE : View.GONE);
		s.readA.setText(current.readA);
		s.readB.setText(current.readB);
		s.send.setText(current.send);
		s.own.setText(current.ownNode);
		s.crossCheck.setChecked(current.ownCrossCheck);
		String automatic = ctx.getString(R.string.eth_net10_automatic);
		((TextInputLayout) screen.find(R.id.eth_til_read_a)).setPlaceholderText(
				automatic);
		((TextInputLayout) screen.find(R.id.eth_til_read_b)).setPlaceholderText(
				automatic);
		((TextInputLayout) screen.find(R.id.eth_til_send)).setPlaceholderText(
				automatic);
		s.showWaiting(ctx, current.blocked);
		Runnable stop = host.watch(status -> s.summary.post(() -> {
			if (s.dialog.isShowing()) s.show(ctx, status);
		}));
		s.dialog.setOnDismissListener(d -> stop.run());
		s.wireCheck(ctx, screen, host, R.id.eth_node_read_a_check,
				R.id.eth_node_read_a_state, R.id.eth_til_read_a,
				c -> c.readAEndpoint());
		s.wireCheck(ctx, screen, host, R.id.eth_node_read_b_check,
				R.id.eth_node_read_b_state, R.id.eth_til_read_b,
				c -> c.readBEndpoint());
		s.wireCheck(ctx, screen, host, R.id.eth_node_send_check,
				R.id.eth_node_send_state, R.id.eth_til_send,
				c -> c.sendEndpoint());
		s.wireCheck(ctx, screen, host, R.id.eth_node_own_check,
				R.id.eth_node_own_state, R.id.eth_til_own,
				c -> c.ownNodeEndpoint());
		s.save.setOnClickListener(v -> {
			EthEndpointConfig next = s.typed();
			if (next == null) {
				s.markInvalid(ctx, screen);
				return;
			}
			s.dialog.dismiss();
			host.save(next);
		});
		return s;
	}

	private void showWaiting(Context ctx, boolean paused) {
		message(firstRead, ctx.getString(paused ? R.string.eth_net10_paused
				: R.string.eth_net10_count_checking));
		secondRead.row.setVisibility(View.GONE);
		sendNode.row.setVisibility(View.GONE);
		summary.setVisibility(View.GONE);
	}

	void show(Context ctx, EthNodeStatus status) {
		if (status.reads.isEmpty() && status.send == null
				&& status.builtIn == 0) {
			showWaiting(ctx, true);
			return;
		}
		if (status.reads.isEmpty()) {
			message(firstRead, ctx.getString(R.string.eth_net10_no_read));
			secondRead.row.setVisibility(View.GONE);
		} else {
			line(ctx, firstRead, status.ownNode ? R.string.eth_net10_role_own
					: R.string.eth_net10_role_read, status.reads.get(0));
			if (status.reads.size() > 1) {
				line(ctx, secondRead, R.string.eth_net10_role_read,
						status.reads.get(1));
			} else {
				secondRead.row.setVisibility(View.GONE);
			}
		}
		EthNodeStatus.Line send = status.send;
		if (send == null) {
			message(sendNode, ctx.getString(R.string.eth_net10_no_send));
		} else {
			line(ctx, sendNode, R.string.eth_net10_role_send, send);
		}
		if (status.ownNodeAlone) {
			summary.setVisibility(View.GONE);
			return;
		}
		String counted = status.allChecked ? ctx.getString(
				R.string.eth_net10_count, status.answering, status.builtIn)
				: ctx.getString(R.string.eth_net10_count_checking);
		if (!counted.contentEquals(summary.getText())) summary.setText(counted);
		summary.setVisibility(View.VISIBLE);
	}

	private static void message(Row row, String text) {
		row.host.setText(text);
		row.detail.setVisibility(View.GONE);
		row.row.setContentDescription(text);
		row.row.setVisibility(View.VISIBLE);
	}

	private static void line(Context ctx, Row row, @StringRes int role,
			EthNodeStatus.Line line) {
		String host = BidiFormatter.getInstance().unicodeWrap(
				line.endpoint.shortLabel());
		String state = ctx.getString(line.state
				== EthEndpointConfig.Health.State.UNCHECKED
				? R.string.eth_nodes_state_checking : stateText(line.state));
		String name = ctx.getString(role);
		row.host.setText(host);
		row.detail.setText(ctx.getString(R.string.eth_net10_row_detail, name,
				state));
		row.detail.setVisibility(View.VISIBLE);
		row.row.setContentDescription(ctx.getString(
				R.string.eth_net10_row_spoken, name, host, state));
		row.row.setVisibility(View.VISIBLE);
	}

	private static String text(TextInputEditText e) {
		return e.getText() == null ? "" : e.getText().toString().trim();
	}

	@Nullable
	EthEndpointConfig typed() {
		return fromFields(text(readA), text(readB), text(send), text(own),
				crossCheck.isChecked());
	}

	private void markInvalid(Context ctx, VaultSecureScreen screen) {
		mark(ctx, screen, R.id.eth_til_read_a, text(readA).isEmpty()
				|| EthEndpointConfig.validReadEntry(text(readA)));
		mark(ctx, screen, R.id.eth_til_read_b, text(readB).isEmpty()
				|| EthEndpointConfig.validReadEntry(text(readB)));
		mark(ctx, screen, R.id.eth_til_send, text(send).isEmpty()
				|| EthEndpointConfig.validSendEntry(text(send)));
		mark(ctx, screen, R.id.eth_til_own, text(own).isEmpty()
				|| EthEndpointConfig.validOwnNode(text(own)));
	}

	private static void mark(Context ctx, VaultSecureScreen screen, int til,
			boolean ok) {
		((TextInputLayout) screen.find(til)).setError(ok ? null
				: ctx.getString(R.string.eth_nodes_invalid));
	}

	private void wireCheck(Context ctx, VaultSecureScreen screen, Host host,
			int button, int stateView, int til,
			Function<EthEndpointConfig, EthEndpoint> pick) {
		TextView state = screen.find(stateView);
		EthEndpointConfig shown = typed();
		EthEndpoint initial = shown == null ? null : pick.apply(shown);
		state.setText(initial == null ? "" : ctx.getString(
				stateText(host.state(initial))));
		screen.find(button).setOnClickListener(v -> {
			EthEndpointConfig c = typed();
			EthEndpoint e = c == null ? null : pick.apply(c);
			if (e == null) {
				markInvalid(ctx, screen);
				if (c != null) state.setText(R.string.eth_nodes_state_none);
				return;
			}
			((TextInputLayout) screen.find(til)).setError(null);
			state.setText(R.string.eth_nodes_state_checking);
			host.check(e, result -> state.post(() -> state.setText(
					stateText(result))));
		});
	}
}
