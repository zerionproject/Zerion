package com.professor.zerion.android.settings;

import android.content.SharedPreferences;

import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.settings.HighSecurity.Item;
import com.professor.zerion.android.settings.HighSecurity.Place;
import com.professor.zerion.android.settings.HighSecurity.Plan;
import com.professor.zerion.android.settings.HighSecurity.Snapshot;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static com.professor.zerion.android.settings.SettingsFragment.SETTINGS_NAMESPACE;
import static com.professor.zerion.android.settings.SettingsViewModel.TOR_NAMESPACE;

@NotNullByDefault
final class HighSecurityStores {

	enum Result {DONE, PARTLY, NOT_SAVED}

	private final SettingsManager settings;
	private final SharedPreferences device;
	private final SharedPreferences profile;
	private volatile Set<Item> unsaved = Collections.emptySet();

	HighSecurityStores(SettingsManager settings, SharedPreferences device,
			SharedPreferences profile) {
		this.settings = settings;
		this.device = device;
		this.profile = profile;
	}

	SharedPreferences device() {
		return device;
	}

	SharedPreferences profile() {
		return profile;
	}

	Snapshot read() throws DbException {
		Settings main = settings.getSettings(SETTINGS_NAMESPACE);
		Settings tor = settings.getSettings(TOR_NAMESPACE);
		Map<Item, String> values = new EnumMap<>(Item.class);
		Settings state = new Settings();
		copy(main, HighSecurity.PREF_ON, state);
		for (Item item : Item.values()) {
			values.put(item, valueOf(item, main, tor));
			copy(main, item.rememberedKey(), state);
			copy(main, item.writtenKey(), state);
		}
		return new Snapshot(values, state, device.getBoolean(
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE, false));
	}

	Result turnOn(Set<Item> unavailable) {
		unsaved = Collections.emptySet();
		if (!profileWritable()) return Result.NOT_SAVED;
		Snapshot snapshot;
		try {
			snapshot = read();
		} catch (DbException | RuntimeException e) {
			return Result.NOT_SAVED;
		}
		Plan plan = HighSecurity.turnOn(snapshot, unavailable);
		Map<Item, String> before = new EnumMap<>(Item.class);
		for (Item item : plan.writes.keySet()) {
			before.put(item, snapshot.value(item));
		}
		if (!commitPreferences(plan.writes)) return undo(before);
		try {
			settings.mergeSettings(databasePart(plan));
		} catch (DbException | RuntimeException e) {
			return undo(before);
		}
		return Result.DONE;
	}

	Result turnOff(boolean restore) {
		unsaved = Collections.emptySet();
		if (!profileWritable()) return Result.NOT_SAVED;
		Snapshot snapshot;
		try {
			snapshot = read();
		} catch (DbException | RuntimeException e) {
			return Result.NOT_SAVED;
		}
		Plan plan = HighSecurity.turnOff(snapshot, restore);
		if (!commitPreferences(plan.writes)) {
			unsaved = inPreferences(plan.writes);
			return plan.writes.isEmpty() ? Result.NOT_SAVED : Result.PARTLY;
		}
		try {
			settings.mergeSettings(databasePart(plan));
		} catch (DbException | RuntimeException e) {
			unsaved = inPreferences(plan.writes);
			return plan.writes.isEmpty() ? Result.NOT_SAVED : Result.PARTLY;
		}
		return Result.DONE;
	}

	Set<Item> unsaved() {
		return unsaved;
	}

	private Result undo(Map<Item, String> before) {
		if (commitPreferences(before)) return Result.NOT_SAVED;
		unsaved = inPreferences(before);
		return Result.PARTLY;
	}

	private static Set<Item> inPreferences(Map<Item, String> writes) {
		Set<Item> out = EnumSet.noneOf(Item.class);
		for (Item item : writes.keySet()) {
			if (item.place == Place.DEVICE || item.place == Place.PROFILE) {
				out.add(item);
			}
		}
		return Collections.unmodifiableSet(out);
	}

	private boolean profileWritable() {
		try {
			return profile.edit().commit();
		} catch (RuntimeException e) {
			return false;
		}
	}

	private Map<String, Settings> databasePart(Plan plan) {
		Settings main = new Settings();
		main.putAll(plan.state);
		Settings tor = new Settings();
		for (Map.Entry<Item, String> e : plan.writes.entrySet()) {
			Item item = e.getKey();
			if (item.place == Place.SETTINGS) main.put(item.key, e.getValue());
			else if (item.place == Place.TOR) tor.put(item.key, e.getValue());
		}
		Map<String, Settings> out = new HashMap<>();
		out.put(SETTINGS_NAMESPACE, main);
		if (!tor.isEmpty()) out.put(TOR_NAMESPACE, tor);
		return out;
	}

	private boolean commitPreferences(Map<Item, String> writes) {
		SharedPreferences.Editor onDevice = device.edit();
		SharedPreferences.Editor inProfile = profile.edit();
		boolean deviceChanges = false;
		boolean profileChanges = false;
		for (Map.Entry<Item, String> e : writes.entrySet()) {
			Item item = e.getKey();
			boolean on = Boolean.parseBoolean(e.getValue());
			if (item.place == Place.DEVICE) {
				onDevice.putBoolean(item.key, on);
				deviceChanges = true;
			} else if (item.place == Place.PROFILE) {
				inProfile.putBoolean(item.key, on);
				profileChanges = true;
			}
		}
		try {
			boolean saved = !deviceChanges || onDevice.commit();
			return (!profileChanges || inProfile.commit()) && saved;
		} catch (RuntimeException e) {
			return false;
		}
	}

	private String valueOf(Item item, Settings main, Settings tor) {
		boolean byDefault = Boolean.parseBoolean(item.byDefault);
		switch (item.place) {
			case SETTINGS:
				return fromSettings(item, main);
			case TOR:
				return fromSettings(item, tor);
			case DEVICE:
				return String.valueOf(device.getBoolean(item.key, byDefault));
			default:
				return String.valueOf(profile.getBoolean(item.key, byDefault));
		}
	}

	private static String fromSettings(Item item, Settings s) {
		if (item.isNumber()) {
			return String.valueOf(s.getInt(item.key,
					Integer.parseInt(item.byDefault)));
		}
		return String.valueOf(s.getBoolean(item.key,
				Boolean.parseBoolean(item.byDefault)));
	}

	private static void copy(Settings from, String key, Settings to) {
		String v = from.get(key);
		if (v != null) to.put(key, v);
	}
}
