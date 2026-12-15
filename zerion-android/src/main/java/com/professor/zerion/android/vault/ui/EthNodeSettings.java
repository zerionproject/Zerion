package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;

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
	}

	final Dialog dialog;
	final TextInputEditText readA;
	final TextInputEditText readB;
	final TextInputEditText send;
	final TextInputEditText own;
	final MaterialSwitch crossCheck;
	final View save;
	final TextView blocked;

	private EthNodeSettings(VaultSecureScreen screen) {
		dialog = screen.dialog;
		readA = screen.find(R.id.eth_node_read_a);
		readB = screen.find(R.id.eth_node_read_b);
		send = screen.find(R.id.eth_node_send);
		own = screen.find(R.id.eth_node_own);
		crossCheck = screen.find(R.id.eth_node_cross_check);
		save = screen.find(R.id.eth_nodes_save);
		blocked = screen.find(R.id.eth_nodes_blocked);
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
		((TextInputLayout) screen.find(R.id.eth_til_read_a)).setPlaceholderText(
				EthEndpointConfig.DEFAULT_READ_A);
		((TextInputLayout) screen.find(R.id.eth_til_read_b)).setPlaceholderText(
				EthEndpointConfig.DEFAULT_READ_B);
		((TextInputLayout) screen.find(R.id.eth_til_send)).setPlaceholderText(
				EthEndpointConfig.DEFAULT_SEND);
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
