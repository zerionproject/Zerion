package com.professor.zerion.android.flightdeck;

import android.content.Context;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.professor.zerion.R;
import com.professor.zerion.android.AndroidComponent;
import com.professor.zerion.android.settings.SettingsActivity;
import com.professor.zerion.android.util.UiUtils;

import org.zerionproject.core.api.connection.ConnectionRegistry;
import org.zerionproject.core.api.connection.TrafficMeter;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.plugin.TorConstants;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.zerionproject.sync.ZppPacingPolicy;
import org.zerionproject.transport.IdleLinkCloser;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.text.NumberFormat;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

import static com.professor.zerion.android.AppModule.getAndroidComponent;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class FlightDeckFragment extends Fragment {

	static final long REFRESH_MS = 3_000L;
	private static final String TOR_NAMESPACE = TorConstants.ID.getString();

	private final Handler main = new Handler(Looper.getMainLooper());
	private final Runnable refresher = this::refresh;

	@Nullable
	private SettingsManager settingsManager;
	@Nullable
	private Executor dbExecutor;
	@Nullable
	private ConnectionRegistry connectionRegistry;
	@Nullable
	private ContactManager contactManager;
	@Nullable
	private TrafficMeter trafficMeter;
	@Nullable
	private View root;
	private boolean rendering = false;
	private boolean started = false;
	private int pendingMode = NO_PENDING_MODE;
	private int savesStarted = 0;
	private int savesDone = 0;

	static final int NO_PENDING_MODE = -1;

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		AndroidComponent c = getAndroidComponent(context);
		settingsManager = c.settingsManager();
		dbExecutor = c.databaseExecutor();
		connectionRegistry = c.connectionRegistry();
		contactManager = c.contactManager();
		trafficMeter = c.trafficMeter();
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fd_fragment_flight_deck, container,
				false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		root = view;
		MaterialButtonToggleGroup group = view.findViewById(R.id.fd_keep_group);
		group.addOnButtonCheckedListener((g, id, checked) -> {
			if (!checked || rendering) return;
			int mode = modeFor(id);
			pendingMode = mode;
			showPrice(view, mode);
			saveKeepLinks(mode);
		});
	}

	@Override
	public void onDestroyView() {
		root = null;
		super.onDestroyView();
	}

	@Override
	public void onStart() {
		super.onStart();
		FragmentActivity activity = requireActivity();
		activity.setTitle(R.string.fd_title);
		if (activity instanceof SettingsActivity) {
			((SettingsActivity) activity).showHeaderChip(this,
					getString(R.string.fd_pill), R.drawable.ic_dot_success);
		}
		started = true;
		refresh();
	}

	@Override
	public void onStop() {
		started = false;
		main.removeCallbacks(refresher);
		super.onStop();
	}

	private void refresh() {
		main.removeCallbacks(refresher);
		Executor executor = dbExecutor;
		if (!started || executor == null) return;
		int startedBefore = savesStarted;
		boolean afterSaves = savesDone == savesStarted;
		executor.execute(() -> {
			FlightDeckState loaded = load();
			main.post(() -> {
				View v = root;
				if (!started || v == null) return;
				boolean settled = afterSaves && savesStarted == startedBefore;
				int shown = keepModeToShow(loaded.keepLinks, pendingMode,
						settled);
				if (settled) pendingMode = NO_PENDING_MODE;
				FlightDeckState state = loaded.withKeepLinks(shown);
				rendering = true;
				try {
					render(v, state);
				} finally {
					rendering = false;
				}
				main.postDelayed(refresher, REFRESH_MS);
			});
		});
	}

	private FlightDeckState load() {
		TrafficMeter meter = trafficMeter;
		TrafficMeter.Snapshot snapshot = meter == null ? null : meter.snapshot();
		boolean cover = TorConstants.DEFAULT_PREF_TOR_COVER_TRAFFIC;
		int keep = TorConstants.DEFAULT_PREF_TOR_KEEP_LINKS;
		Map<Integer, String> names = new HashMap<>();
		int live = 0;
		SettingsManager sm = settingsManager;
		ContactManager cm = contactManager;
		ConnectionRegistry registry = connectionRegistry;
		try {
			if (sm != null) {
				Settings s = sm.getSettings(TOR_NAMESPACE);
				cover = s.getBoolean(TorConstants.PREF_TOR_COVER_TRAFFIC,
						TorConstants.DEFAULT_PREF_TOR_COVER_TRAFFIC);
				keep = s.getInt(TorConstants.PREF_TOR_KEEP_LINKS,
						TorConstants.DEFAULT_PREF_TOR_KEEP_LINKS);
			}
		} catch (DbException e) {
		}
		Collection<Contact> contacts = Collections.emptyList();
		try {
			if (cm != null) contacts = cm.getContacts();
		} catch (DbException e) {
		}
		for (Contact c : contacts) {
			names.put(c.getId().getInt(), UiUtils.getContactDisplayName(c));
			if (registry != null && registry.isConnected(c.getId())) live++;
		}
		return FlightDeckState.of(snapshot, names, cover, live, keep);
	}

	private void saveKeepLinks(int mode) {
		SettingsManager sm = settingsManager;
		Executor executor = dbExecutor;
		if (sm == null || executor == null) return;
		Context app = requireContext().getApplicationContext();
		Settings s = new Settings();
		s.putInt(TorConstants.PREF_TOR_KEEP_LINKS, mode);
		savesStarted++;
		executor.execute(() -> {
			boolean saved;
			try {
				sm.mergeSettings(s, TOR_NAMESPACE);
				saved = true;
			} catch (DbException e) {
				saved = false;
			}
			boolean done = saved;
			main.post(() -> {
				savesDone++;
				if (done) return;
				if (savesDone == savesStarted) pendingMode = NO_PENDING_MODE;
				Toast.makeText(app, R.string.settings_save_failed,
						Toast.LENGTH_SHORT).show();
				refresh();
			});
		});
	}

	static int keepModeToShow(int stored, int pending, boolean settled) {
		if (pending == NO_PENDING_MODE || settled) return stored;
		return pending;
	}

	static int modeFor(int buttonId) {
		if (buttonId == R.id.fd_keep_favourites) {
			return TorConstants.KEEP_LINKS_FAVOURITES;
		}
		if (buttonId == R.id.fd_keep_no_one) return TorConstants.KEEP_LINKS_NO_ONE;
		return TorConstants.KEEP_LINKS_EVERYONE;
	}

	static int buttonFor(int mode) {
		if (mode == TorConstants.KEEP_LINKS_FAVOURITES) {
			return R.id.fd_keep_favourites;
		}
		if (mode == TorConstants.KEEP_LINKS_NO_ONE) return R.id.fd_keep_no_one;
		return R.id.fd_keep_everyone;
	}

	static String priceFor(Resources res, int mode) {
		if (mode == TorConstants.KEEP_LINKS_EVERYONE) {
			return res.getString(R.string.fd_keep_price_everyone);
		}
		int minutes = (int) (IdleLinkCloser.IDLE_CLOSE_MS / 60_000L);
		String idle = res.getQuantityString(R.plurals.fd_minutes, minutes,
				minutes);
		if (mode == TorConstants.KEEP_LINKS_FAVOURITES) {
			return res.getString(R.string.fd_keep_rule_favourites, idle);
		}
		return res.getString(R.string.fd_keep_rule_no_one, idle);
	}

	static String seconds(long ms) {
		NumberFormat f = NumberFormat.getNumberInstance(Locale.getDefault());
		f.setMaximumFractionDigits(2);
		return f.format(ms / 1000.0);
	}

	private static void showPrice(View root, int mode) {
		TextView price = root.findViewById(R.id.fd_keep_price);
		price.setText(priceFor(root.getResources(), mode));
	}

	static void render(View root, FlightDeckState state) {
		Context ctx = root.getContext();
		Resources res = ctx.getResources();
		renderData(root, ctx, state);
		TextView coverState = root.findViewById(R.id.fd_cover_state);
		TextView coverShort = root.findViewById(R.id.fd_cover_short);
		TextView coverDetail = root.findViewById(R.id.fd_cover_detail);
		if (state.coverTraffic) {
			coverState.setText(R.string.fd_cover_on);
			coverShort.setText(res.getString(R.string.fd_cover_on_short,
					seconds(ZppPacingPolicy.IDLE_INTERVAL_MS)));
			int minutes = (int) (ZppPacingPolicy.IDLE_AFTER_MS / 60_000L);
			coverDetail.setText(res.getString(R.string.fd_cover_on_detail,
					seconds(ZppPacingPolicy.IDLE_INTERVAL_MS),
					seconds(ZppPacingPolicy.ACTIVE_INTERVAL_MS),
					res.getQuantityString(R.plurals.fd_minutes, minutes,
							minutes)));
			coverDetail.setVisibility(View.VISIBLE);
		} else {
			coverState.setText(R.string.fd_cover_off);
			coverShort.setText(R.string.fd_cover_off_detail);
			coverDetail.setText("");
			coverDetail.setVisibility(View.GONE);
		}
		TextView links = root.findViewById(R.id.fd_links_count);
		links.setText(res.getQuantityString(R.plurals.fd_links_count,
				state.liveLinks, state.liveLinks));
		MaterialButtonToggleGroup group = root.findViewById(R.id.fd_keep_group);
		int button = buttonFor(state.keepLinks);
		if (group.getCheckedButtonId() != button) group.check(button);
		showPrice(root, state.keepLinks);
		renderContacts(root, ctx, state);
	}

	private static void renderData(View root, Context ctx,
			FlightDeckState state) {
		TextView total = root.findViewById(R.id.fd_total);
		TextView sent = root.findViewById(R.id.fd_sent);
		TextView received = root.findViewById(R.id.fd_received);
		FlightDeckChartView chart = root.findViewById(R.id.fd_chart);
		TextView start = root.findViewById(R.id.fd_axis_start);
		TextView middle = root.findViewById(R.id.fd_axis_middle);
		TextView empty = root.findViewById(R.id.fd_chart_empty);
		total.setText(Formatter.formatShortFileSize(ctx, state.total()));
		String out = Formatter.formatShortFileSize(ctx, state.sent);
		String in = Formatter.formatShortFileSize(ctx, state.received);
		sent.setText(ctx.getString(R.string.fd_data_sent, out));
		sent.setContentDescription(
				ctx.getString(R.string.fd_data_sent_description, out));
		received.setText(ctx.getString(R.string.fd_data_received, in));
		received.setContentDescription(
				ctx.getString(R.string.fd_data_received_description, in));
		chart.setValues(state.hourly);
		chart.setContentDescription(ctx.getString(
				R.string.fd_chart_description,
				Formatter.formatShortFileSize(ctx, state.busiestHour())));
		if (state.counting) {
			java.text.DateFormat time = DateFormat.getTimeFormat(ctx);
			start.setText(time.format(new Date(state.startedAt)));
			middle.setText(time.format(new Date(
					state.startedAt + (state.takenAt - state.startedAt) / 2)));
			empty.setText(R.string.fd_chart_empty);
		} else {
			start.setText("");
			middle.setText("");
			empty.setText(R.string.fd_no_numbers);
		}
		empty.setVisibility(state.total() == 0 ? View.VISIBLE : View.GONE);
	}

	private static void renderContacts(View root, Context ctx,
			FlightDeckState state) {
		LinearLayout list = root.findViewById(R.id.fd_contacts);
		TextView empty = root.findViewById(R.id.fd_contacts_empty);
		list.removeAllViews();
		long largest = state.largestRow();
		LayoutInflater inflater = LayoutInflater.from(ctx);
		for (FlightDeckState.Row row : state.rows) {
			View item = inflater.inflate(R.layout.fd_item_contact_traffic, list,
					false);
			String name = row.name;
			String amount = Formatter.formatShortFileSize(ctx, row.total);
			((TextView) item.findViewById(R.id.fd_contact_name)).setText(name);
			((TextView) item.findViewById(R.id.fd_contact_amount))
					.setText(amount);
			LinearProgressIndicator bar =
					item.findViewById(R.id.fd_contact_bar);
			bar.setProgress(largest == 0 ? 0
					: (int) (row.total * bar.getMax() / largest));
			item.setContentDescription(ctx.getString(
					R.string.fd_contact_row_description, name, amount));
			list.addView(item);
		}
		empty.setVisibility(state.rows.isEmpty() ? View.VISIBLE : View.GONE);
	}
}
