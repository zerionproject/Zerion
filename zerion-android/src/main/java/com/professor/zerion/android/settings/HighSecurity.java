package com.professor.zerion.android.settings;

import com.professor.zerion.android.security.HardenedModeEvaluator;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.plugin.TorConstants;
import org.zerionproject.core.api.settings.Settings;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
final class HighSecurity {

	static final String PREF_ON = "hs_on";
	static final String PREF_WAS = "hs_was_";
	static final String PREF_SET = "hs_set_";
	static final int LONGEST_LOCK_MINUTES = 5;
	static final String DEFAULT_LOCK_MINUTES = "5";

	enum Place {SETTINGS, TOR, DEVICE, PROFILE}

	enum Item {
		APP_LOCK("app_lock", Place.SETTINGS, SecurityFragment.PREF_SCREEN_LOCK,
				"false", "true"),
		LOCK_TIMEOUT("lock_timeout", Place.SETTINGS,
				SecurityFragment.PREF_SCREEN_LOCK_TIMEOUT, DEFAULT_LOCK_MINUTES,
				String.valueOf(LONGEST_LOCK_MINUTES)),
		SIGN_OUT_ON_TIMEOUT("sign_out", Place.SETTINGS,
				SecurityFragment.PREF_SCREEN_LOCK_SIGN_OUT, "false", "true"),
		SCREENSHOTS("screenshots", Place.DEVICE,
				SecurityFragment.PREF_SCREENSHOT_PROTECTION, "true", "true"),
		TAMPER_CHECK("tamper", Place.DEVICE,
				HardenedModeEvaluator.PREF_HARDENED_TAMPER, "false", "true"),
		USB_SIGN_OUT("usb", Place.DEVICE,
				HardenedModeEvaluator.PREF_HARDENED_USB_PANIC, "false", "true"),
		COVER_TRAFFIC("cover", Place.TOR, TorConstants.PREF_TOR_COVER_TRAFFIC,
				String.valueOf(TorConstants.DEFAULT_PREF_TOR_COVER_TRAFFIC),
				"true"),
		TYPING("typing", Place.PROFILE, SecurityFragment.PREF_TYPING_INDICATORS,
				"true", "false"),
		QUICK_REPLY("quick_reply", Place.PROFILE,
				NotificationsFragment.PREF_NOTIFY_QUICK_REPLY, "true", "false"),
		VIDEO_CALLS("video", Place.PROFILE,
				SecurityFragment.PREF_VIDEO_CALLS_ENABLED, "false", "false");

		final String id;
		final Place place;
		final String key;
		final String byDefault;
		final String strict;

		Item(String id, Place place, String key, String byDefault,
				String strict) {
			this.id = id;
			this.place = place;
			this.key = key;
			this.byDefault = byDefault;
			this.strict = strict;
		}

		boolean isNumber() {
			return this == LOCK_TIMEOUT;
		}

		boolean mayBeSkipped() {
			return this == TAMPER_CHECK;
		}

		boolean isStrict(String value) {
			if (isNumber()) {
				int minutes = minutes(value);
				return minutes >= 1 && minutes <= LONGEST_LOCK_MINUTES;
			}
			return strict.equals(value);
		}

		String strictFrom(String value) {
			return isStrict(value) ? value : strict;
		}

		String rememberedKey() {
			return PREF_WAS + id;
		}

		String writtenKey() {
			return PREF_SET + id;
		}

		boolean phoneWide() {
			return place == Place.DEVICE;
		}
	}

	static int minutes(String value) {
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	static final class Snapshot {

		final Map<Item, String> values;
		final Settings state;
		final boolean usbWipes;

		Snapshot(Map<Item, String> values, Settings state, boolean usbWipes) {
			this.values = Collections.unmodifiableMap(
					new EnumMap<>(values));
			this.state = state;
			this.usbWipes = usbWipes;
		}

		String value(Item item) {
			String v = values.get(item);
			return v == null ? item.byDefault : v;
		}

		boolean on() {
			return state.getBoolean(PREF_ON, false);
		}

		@Nullable
		String remembered(Item item) {
			String v = state.get(item.rememberedKey());
			return v == null || v.isEmpty() ? null : v;
		}

		@Nullable
		String wrote(Item item) {
			String v = state.get(item.writtenKey());
			return v == null || v.isEmpty() ? null : v;
		}

		boolean applied(Item item) {
			return on() && remembered(item) != null;
		}
	}

	static final class Status {

		final boolean on;
		final Set<Item> loosened;
		final Set<Item> notUsed;

		Status(boolean on, Set<Item> loosened, Set<Item> notUsed) {
			this.on = on;
			this.loosened = Collections.unmodifiableSet(loosened);
			this.notUsed = Collections.unmodifiableSet(notUsed);
		}

		boolean fullyOn() {
			return on && loosened.isEmpty();
		}

		boolean changed() {
			return on && !loosened.isEmpty();
		}
	}

	static final class Plan {

		final Map<Item, String> writes = new EnumMap<>(Item.class);
		final Set<Item> kept = EnumSet.noneOf(Item.class);
		final Settings state = new Settings();
		final boolean turningOn;

		Plan(boolean turningOn) {
			this.turningOn = turningOn;
		}
	}

	private HighSecurity() {
	}

	static Status status(Snapshot s) {
		Set<Item> loosened = EnumSet.noneOf(Item.class);
		Set<Item> notUsed = EnumSet.noneOf(Item.class);
		if (!s.on()) return new Status(false, loosened, notUsed);
		for (Item item : Item.values()) {
			if (item.mayBeSkipped() && !s.applied(item)) {
				notUsed.add(item);
			} else if (!item.isStrict(s.value(item))) {
				loosened.add(item);
			}
		}
		return new Status(true, loosened, notUsed);
	}

	static Plan turnOn(Snapshot s, Set<Item> unavailable) {
		Plan plan = new Plan(true);
		plan.state.putBoolean(PREF_ON, true);
		for (Item item : Item.values()) {
			if (item.mayBeSkipped() && unavailable.contains(item)) continue;
			String current = s.value(item);
			String target = item.strictFrom(current);
			if (!s.applied(item)) plan.state.put(item.rememberedKey(), current);
			plan.state.put(item.writtenKey(), target);
			if (!target.equals(current)) plan.writes.put(item, target);
		}
		return plan;
	}

	static Plan turnOff(Snapshot s, boolean restore) {
		Plan plan = new Plan(false);
		plan.state.putBoolean(PREF_ON, false);
		for (Item item : Item.values()) {
			plan.state.put(item.rememberedKey(), "");
			plan.state.put(item.writtenKey(), "");
			if (!restore) continue;
			String was = s.remembered(item);
			if (was == null) continue;
			if (item == Item.USB_SIGN_OUT && s.usbWipes) continue;
			String current = s.value(item);
			if (was.equals(current)) continue;
			if (!current.equals(s.wrote(item))) {
				plan.kept.add(item);
				continue;
			}
			plan.writes.put(item, was);
		}
		return plan;
	}
}
