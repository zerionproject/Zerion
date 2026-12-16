package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.fragment.app.Fragment;

import com.google.android.material.color.MaterialColors;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.xmr.XmrNode;
import com.professor.zerion.android.vault.wallet.xmr.XmrNodeConfig;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
final class XmrNodeSettings {

	private XmrNodeSettings() {
	}

	static void choose(Fragment f, XmrViewModel vm) {
		vm.withNodeConfig(cfg -> {
			if (f.isAdded()) choose(f, vm, cfg);
		});
	}

	private static void choose(Fragment f, XmrViewModel vm, XmrNodeConfig cfg) {
		Context ctx = f.requireContext();
		XmrNodeConfig.Mode[] modes = XmrNodeConfig.Mode.values();
		int[] titles = {
				R.string.wallet_xmr_node_own,
				R.string.wallet_xmr_node_vetted,
				R.string.wallet_xmr_node_custom,
				R.string.wallet_xmr_node_direct
		};
		int[] subs = {
				R.string.wallet_xmr_node_own_sub,
				R.string.wallet_xmr_node_vetted_sub,
				R.string.wallet_xmr_node_custom_sub,
				R.string.wallet_xmr_node_direct_sub
		};
		final int[] sel = {cfg.mode.ordinal()};
		float d = f.getResources().getDisplayMetrics().density;
		int pad = Math.round(16 * d);
		int rowPad = Math.round(10 * d);
		int primary = MaterialColors.getColor(ctx,
				com.google.android.material.R.attr.colorOnSurface, 0xFF000000);
		int secondary = MaterialColors.getColor(ctx,
				com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666);

		LinearLayout list = new LinearLayout(ctx);
		list.setOrientation(LinearLayout.VERTICAL);
		list.setPadding(pad, pad / 2, pad, 0);
		final RadioButton[] radios = new RadioButton[modes.length];
		for (int i = 0; i < modes.length; i++) {
			final int idx = i;
			LinearLayout row = new LinearLayout(ctx);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setPadding(0, rowPad, 0, rowPad);

			RadioButton rb = new RadioButton(ctx);
			rb.setChecked(i == sel[0]);
			radios[i] = rb;
			row.addView(rb);

			LinearLayout texts = new LinearLayout(ctx);
			texts.setOrientation(LinearLayout.VERTICAL);
			texts.setLayoutParams(new LinearLayout.LayoutParams(0,
					ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
			TextView title = new TextView(ctx);
			title.setText(titles[i]);
			title.setTextSize(16);
			title.setTextColor(primary);
			TextView sub = new TextView(ctx);
			sub.setText(subs[i]);
			sub.setTextSize(13);
			sub.setTextColor(secondary);
			texts.addView(title);
			texts.addView(sub);
			row.addView(texts);

			View.OnClickListener pick = x -> {
				sel[0] = idx;
				for (int j = 0; j < radios.length; j++) {
					radios[j].setChecked(j == idx);
				}
			};
			row.setOnClickListener(pick);
			rb.setOnClickListener(pick);
			list.addView(row);
		}
		ScrollView scroll = new ScrollView(ctx);
		scroll.addView(list);

		String active = activeLabel(f, cfg);
		new SecureAlertDialogBuilder(ctx)
				.setTitle(R.string.wallet_xmr_node_title)
				.setMessage(active == null ? null : cfg.isPaused() ? active
						: f.getString(R.string.wallet_xmr_node_active, active))
				.setView(scroll)
				.setPositiveButton(android.R.string.ok,
						(dlg, w) -> apply(f, vm, modes[sel[0]], cfg))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	static void apply(Fragment f, XmrViewModel vm, XmrNodeConfig.Mode mode,
			XmrNodeConfig cfg) {
		switch (mode) {
			case VETTED:
				save(f, vm, new XmrNodeConfig(mode, "", cfg.customNodes, ""));
				break;
			case OWN:
				promptOwnNode(f, cfg, (addr, trusted) -> confirmUnverified(f,
						addr, XmrNode.Source.USER_OWNED, acks -> save(f, vm,
								new XmrNodeConfig(mode, addr, trusted,
										cfg.customNodes, "", acks))));
				break;
			case CUSTOM:
				promptAddress(f, R.string.wallet_xmr_node_custom_hint,
						cfg.customNodes.isEmpty() ? "" : cfg.customNodes.get(0),
						true, addr -> confirmUnverified(f, addr,
								XmrNode.Source.CUSTOM, acks -> {
									List<String> c = new ArrayList<>();
									c.add(addr);
									save(f, vm, new XmrNodeConfig(mode,
											cfg.ownNode, false, c,
											cfg.directNode, acks));
								}));
				break;
			case DIRECT:
				new SecureAlertDialogBuilder(f.requireContext())
						.setTitle(R.string.wallet_xmr_node_direct)
						.setMessage(R.string.wallet_xmr_node_direct_ack)
						.setPositiveButton(R.string.wallet_xmr_node_direct_accept,
								(d, w) -> promptAddress(f,
										R.string.wallet_xmr_node_direct_hint,
										cfg.directNode, false, addr -> save(f, vm,
												new XmrNodeConfig(mode, "",
														cfg.customNodes, addr))))
						.setNegativeButton(android.R.string.cancel, null)
						.show();
				break;
		}
	}

	private interface AddrSink {
		void accept(String address);
	}

	private interface OwnSink {
		void accept(String address, boolean trusted);
	}

	private interface AckSink {
		void accept(List<String> acks);
	}

	private static void confirmUnverified(Fragment f, String addr,
			XmrNode.Source source, AckSink sink) {
		XmrNode node;
		try {
			node = XmrNode.parse(addr, source, false);
		} catch (RuntimeException e) {
			toast(f, R.string.wallet_xmr_node_invalid);
			return;
		}
		List<String> acks = new ArrayList<>();
		if (!node.isUnverifiedOverTor()) {
			sink.accept(acks);
			return;
		}
		acks.add(node.endpointId());
		new SecureAlertDialogBuilder(f.requireContext())
				.setTitle(R.string.wallet_xmr_node_unverified_title)
				.setMessage(R.string.wallet_xmr_node_unverified_warning)
				.setPositiveButton(R.string.wallet_xmr_node_unverified_accept,
						(d, w) -> sink.accept(acks))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	static boolean unverifiedOwn(String addr) {
		try {
			return XmrNode.parse(addr, XmrNode.Source.USER_OWNED, false)
					.isUnverifiedOverTor();
		} catch (RuntimeException invalid) {
			return false;
		}
	}

	private static TextView onionNote(Fragment f) {
		TextView note = new TextView(f.requireContext());
		note.setText(R.string.wallet_xmr_node_onion_note);
		note.setTextSize(13);
		note.setTextColor(MaterialColors.getColor(f.requireContext(),
				com.google.android.material.R.attr.colorOnSurfaceVariant,
				0xFF666666));
		return note;
	}

	static void promptIfPaused(Fragment f, XmrViewModel vm) {
		vm.withNodeConfig(cfg -> promptIfPaused(f, vm, cfg));
	}

	private static void promptIfPaused(Fragment f, XmrViewModel vm,
			XmrNodeConfig cfg) {
		XmrNode paused = cfg.pausedNode();
		if (paused == null || cfg.pausePrompted || !f.isAdded()) return;
		new SecureAlertDialogBuilder(f.requireContext())
				.setTitle(R.string.wallet_xmr_node_paused_title)
				.setMessage(f.getString(R.string.wallet_xmr_node_paused_message,
						paused.shortLabel()))
				.setPositiveButton(R.string.wallet_xmr_node_paused_confirm,
						(d, w) -> confirmUnverified(f, paused.address(),
								paused.source, acks -> save(f, vm,
										cfg.withAcknowledged(acks))))
				.setNegativeButton(R.string.wallet_xmr_node_paused_stop,
						(d, w) -> save(f, vm, cfg.withPauseChoice(true)))
				.setNeutralButton(R.string.wallet_xmr_node_paused_keep,
						(d, w) -> save(f, vm, cfg.withPauseChoice(false)))
				.setCancelable(false)
				.show();
	}

	@Nullable
	static String pausedLabel(Fragment f, XmrNodeConfig cfg) {
		XmrNode paused = cfg.pausedNode();
		if (paused == null) return null;
		return f.getString(cfg.stopWhenPaused
				? R.string.wallet_xmr_node_paused_stopped
				: R.string.wallet_xmr_node_paused_vetted, paused.shortLabel());
	}

	@Nullable
	private static String activeLabel(Fragment f, XmrNodeConfig cfg) {
		String paused = pausedLabel(f, cfg);
		if (paused != null) return paused;
		List<XmrNode> order = cfg.toFailoverList();
		if (order.isEmpty()) return null;
		String node = order.get(0).shortLabel();
		switch (cfg.mode) {
			case OWN:
				return f.getString(R.string.wallet_xmr_node_own) + " · " + node;
			case CUSTOM:
				return f.getString(R.string.wallet_xmr_node_custom) + " · " + node;
			case DIRECT:
				return f.getString(R.string.wallet_xmr_node_direct) + " · " + node;
			default:
				return f.getString(R.string.wallet_xmr_node_vetted);
		}
	}

	private static void promptOwnNode(Fragment f, XmrNodeConfig cfg,
			OwnSink sink) {
		EditText input = new EditText(f.requireContext());
		input.setHint(R.string.wallet_xmr_node_own_hint);
		input.setText(cfg.ownNode);
		input.setSingleLine(true);
		android.widget.CheckBox trust =
				new android.widget.CheckBox(f.requireContext());
		trust.setText(R.string.wallet_xmr_node_trust_label);
		trust.setChecked(cfg.ownTrusted);
		int p = Math.round(20 * f.getResources().getDisplayMetrics().density);
		LinearLayout box = new LinearLayout(f.requireContext());
		box.setOrientation(LinearLayout.VERTICAL);
		box.setPadding(p, p / 2, p, 0);
		box.addView(input);
		box.addView(onionNote(f));
		box.addView(trust);
		new SecureAlertDialogBuilder(f.requireContext())
				.setTitle(R.string.wallet_xmr_node_address)
				.setView(box)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					String v = input.getText().toString().trim();
					if (v.isEmpty()) return;
					if (trust.isChecked() && unverifiedOwn(v)) {
						toast(f, R.string.wallet_xmr_node_trust_refused);
						return;
					}
					sink.accept(v, trust.isChecked());
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private static void promptAddress(Fragment f, int hintRes, String current,
			boolean overTor, AddrSink sink) {
		EditText input = new EditText(f.requireContext());
		input.setHint(hintRes);
		input.setText(current);
		input.setSingleLine(true);
		int p = Math.round(20 * f.getResources().getDisplayMetrics().density);
		LinearLayout box = new LinearLayout(f.requireContext());
		box.setOrientation(LinearLayout.VERTICAL);
		box.setPadding(p, p / 2, p, 0);
		box.addView(input);
		if (overTor) box.addView(onionNote(f));
		new SecureAlertDialogBuilder(f.requireContext())
				.setTitle(R.string.wallet_xmr_node_address)
				.setView(box)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					String v = input.getText().toString().trim();
					if (!v.isEmpty()) sink.accept(v);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private static void save(Fragment f, XmrViewModel vm, XmrNodeConfig cfg) {
		if (!valid(cfg)) {
			toast(f, R.string.wallet_xmr_node_invalid);
			return;
		}
		vm.saveNodeConfig(cfg);
		toast(f, R.string.wallet_xmr_node_saved);
	}

	private static boolean valid(XmrNodeConfig cfg) {
		try {
			switch (cfg.mode) {
				case OWN:
					return cfg.isAllowed(XmrNode.parse(cfg.ownNode,
							XmrNode.Source.USER_OWNED, cfg.ownTrusted))
							|| cfg.pausePrompted;
				case CUSTOM:
					return cfg.isAllowed(XmrNode.parse(
							cfg.customNodes.isEmpty() ? ""
									: cfg.customNodes.get(0),
							XmrNode.Source.CUSTOM, false))
							|| cfg.pausePrompted;
				case DIRECT:
					XmrNode.parse(cfg.directNode, XmrNode.Source.DIRECT, false);
					return true;
				default:
					return true;
			}
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static void toast(Fragment f, int res) {
		if (f.isAdded()) {
			android.widget.Toast.makeText(f.requireContext(), res,
					android.widget.Toast.LENGTH_SHORT).show();
		}
	}
}
