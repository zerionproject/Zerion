package com.professor.zerion.android.settings;

import com.professor.zerion.android.security.HardenedModeEvaluator;
import com.professor.zerion.android.settings.HighSecurity.Item;
import com.professor.zerion.android.settings.HighSecurity.Plan;
import com.professor.zerion.android.settings.HighSecurity.Snapshot;
import com.professor.zerion.android.settings.HighSecurity.Status;

import org.junit.Test;
import org.zerionproject.core.api.settings.Settings;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HighSecurityTest {

	private static Map<Item, String> defaults() {
		Map<Item, String> values = new EnumMap<>(Item.class);
		for (Item item : Item.values()) values.put(item, item.byDefault);
		return values;
	}

	private static Snapshot snapshot(Map<Item, String> values, Settings state) {
		return new Snapshot(values, state, false);
	}

	private static Snapshot after(Snapshot before, Plan plan) {
		Map<Item, String> values = new EnumMap<>(before.values);
		values.putAll(plan.writes);
		Settings state = new Settings();
		state.putAll(before.state);
		state.putAll(plan.state);
		return new Snapshot(values, state, before.usbWipes);
	}

	@Test
	public void turningOnMakesEveryItemStrictAndRemembersTheOldValues() {
		Snapshot before = snapshot(defaults(), new Settings());
		Plan plan = HighSecurity.turnOn(before, Collections.emptySet());
		Snapshot on = after(before, plan);
		for (Item item : Item.values()) {
			assertTrue(item.name(), item.isStrict(on.value(item)));
			assertEquals(item.name(), item.byDefault, on.remembered(item));
		}
		assertEquals("true", plan.writes.get(Item.APP_LOCK));
		assertEquals("true", plan.writes.get(Item.SIGN_OUT_ON_TIMEOUT));
		assertEquals("true", plan.writes.get(Item.COVER_TRAFFIC));
		assertEquals("true", plan.writes.get(Item.TAMPER_CHECK));
		assertEquals("true", plan.writes.get(Item.USB_SIGN_OUT));
		assertEquals("false", plan.writes.get(Item.TYPING));
		assertEquals("false", plan.writes.get(Item.QUICK_REPLY));
		assertFalse(plan.writes.containsKey(Item.SCREENSHOTS));
		assertFalse(plan.writes.containsKey(Item.LOCK_TIMEOUT));
		assertFalse(plan.writes.containsKey(Item.VIDEO_CALLS));
		Status status = HighSecurity.status(on);
		assertTrue(status.fullyOn());
		assertFalse(status.changed());
	}

	@Test
	public void aLongLockTimeBecomesFiveMinutesAndAShorterOneStays() {
		Map<Item, String> values = defaults();
		values.put(Item.LOCK_TIMEOUT, "-1");
		Plan plan = HighSecurity.turnOn(snapshot(values, new Settings()),
				Collections.emptySet());
		assertEquals("5", plan.writes.get(Item.LOCK_TIMEOUT));
		values.put(Item.LOCK_TIMEOUT, "60");
		plan = HighSecurity.turnOn(snapshot(values, new Settings()),
				Collections.emptySet());
		assertEquals("5", plan.writes.get(Item.LOCK_TIMEOUT));
		values.put(Item.LOCK_TIMEOUT, "1");
		plan = HighSecurity.turnOn(snapshot(values, new Settings()),
				Collections.emptySet());
		assertFalse(plan.writes.containsKey(Item.LOCK_TIMEOUT));
	}

	@Test
	public void restoringPutsBackWhatWasThereBefore() {
		Map<Item, String> values = defaults();
		values.put(Item.SCREENSHOTS, "false");
		values.put(Item.LOCK_TIMEOUT, "60");
		values.put(Item.VIDEO_CALLS, "true");
		Snapshot before = snapshot(values, new Settings());
		Snapshot on = after(before, HighSecurity.turnOn(before,
				Collections.emptySet()));
		Plan restore = HighSecurity.turnOff(on, true);
		Snapshot off = after(on, restore);
		for (Item item : Item.values()) {
			assertEquals(item.name(), before.value(item), off.value(item));
			assertNull(item.name(), off.remembered(item));
		}
		assertFalse(off.on());
		assertFalse(HighSecurity.status(off).on);
	}

	@Test
	public void keepingLeavesTheStrictValuesAndForgetsTheOldOnes() {
		Snapshot before = snapshot(defaults(), new Settings());
		Snapshot on = after(before, HighSecurity.turnOn(before,
				Collections.emptySet()));
		Plan keep = HighSecurity.turnOff(on, false);
		assertTrue(keep.writes.isEmpty());
		Snapshot off = after(on, keep);
		assertFalse(off.on());
		for (Item item : Item.values()) {
			assertTrue(item.name(), item.isStrict(off.value(item)));
			assertNull(item.name(), off.remembered(item));
		}
	}

	@Test
	public void aSettingLoosenedByHandShowsAsChanged() {
		Snapshot before = snapshot(defaults(), new Settings());
		Snapshot on = after(before, HighSecurity.turnOn(before,
				Collections.emptySet()));
		Map<Item, String> values = new EnumMap<>(on.values);
		values.put(Item.SCREENSHOTS, "false");
		values.put(Item.LOCK_TIMEOUT, "15");
		Snapshot loosened = new Snapshot(values, on.state, false);
		Status status = HighSecurity.status(loosened);
		assertTrue(status.on);
		assertTrue(status.changed());
		assertFalse(status.fullyOn());
		assertEquals(EnumSet.of(Item.SCREENSHOTS, Item.LOCK_TIMEOUT),
				status.loosened);
	}

	@Test
	public void aStricterChoiceByHandStillCountsAsOn() {
		Snapshot before = snapshot(defaults(), new Settings());
		Snapshot on = after(before, HighSecurity.turnOn(before,
				Collections.emptySet()));
		Map<Item, String> values = new EnumMap<>(on.values);
		values.put(Item.LOCK_TIMEOUT, "1");
		assertTrue(HighSecurity.status(new Snapshot(values, on.state, false))
				.fullyOn());
	}

	@Test
	public void makingStrictAgainKeepsTheFirstRememberedValues() {
		Map<Item, String> values = defaults();
		values.put(Item.SCREENSHOTS, "false");
		Snapshot before = snapshot(values, new Settings());
		Snapshot on = after(before, HighSecurity.turnOn(before,
				Collections.emptySet()));
		Map<Item, String> loosened = new EnumMap<>(on.values);
		loosened.put(Item.TYPING, "true");
		Snapshot changed = new Snapshot(loosened, on.state, false);
		Plan again = HighSecurity.turnOn(changed, Collections.emptySet());
		assertEquals(Collections.singletonMap(Item.TYPING, "false"),
				again.writes);
		Snapshot strict = after(changed, again);
		assertEquals("false", strict.remembered(Item.SCREENSHOTS));
		assertEquals("true", strict.remembered(Item.TYPING));
		assertTrue(HighSecurity.status(strict).fullyOn());
	}

	@Test
	public void aCheckThePhoneFailsIsLeftOutAndNotCountedAsChanged() {
		Snapshot before = snapshot(defaults(), new Settings());
		Plan plan = HighSecurity.turnOn(before,
				EnumSet.of(Item.TAMPER_CHECK));
		assertFalse(plan.writes.containsKey(Item.TAMPER_CHECK));
		Snapshot on = after(before, plan);
		assertNull(on.remembered(Item.TAMPER_CHECK));
		Status status = HighSecurity.status(on);
		assertTrue(status.fullyOn());
		assertEquals(EnumSet.of(Item.TAMPER_CHECK), status.notUsed);
		assertFalse(HighSecurity.turnOff(on, true).writes
				.containsKey(Item.TAMPER_CHECK));
	}

	@Test
	public void onlyTheTamperCheckCanBeLeftOut() {
		Snapshot before = snapshot(defaults(), new Settings());
		Plan plan = HighSecurity.turnOn(before, EnumSet.allOf(Item.class));
		assertTrue(plan.writes.containsKey(Item.APP_LOCK));
		assertTrue(plan.writes.containsKey(Item.COVER_TRAFFIC));
		assertFalse(plan.writes.containsKey(Item.TAMPER_CHECK));
	}

	@Test
	public void anItemWithoutARememberedValueIsJudgedByItsValue() {
		Settings state = new Settings();
		state.putBoolean(HighSecurity.PREF_ON, true);
		Status status = HighSecurity.status(snapshot(defaults(), state));
		assertTrue(status.changed());
		assertTrue(status.loosened.contains(Item.APP_LOCK));
		assertFalse(status.loosened.contains(Item.SCREENSHOTS));
	}

	@Test
	public void restoringLeavesUsbAloneWhenErasingWasChosen() {
		Snapshot before = snapshot(defaults(), new Settings());
		Snapshot on = after(before, HighSecurity.turnOn(before,
				Collections.emptySet()));
		Snapshot erasing = new Snapshot(on.values, on.state, true);
		Plan restore = HighSecurity.turnOff(erasing, true);
		assertFalse(restore.writes.containsKey(Item.USB_SIGN_OUT));
		assertTrue(restore.writes.containsKey(Item.APP_LOCK));
	}

	@Test
	public void theBundleHoldsNothingThatErasesData() {
		for (Item item : Item.values()) {
			assertNotEquals(HardenedModeEvaluator.PREF_HARDENED_USB_PANIC_WIPE,
					item.key);
			assertNotEquals(HardenedModeEvaluator.PREF_HARDENED_BOOT,
					item.key);
			assertNotEquals(HighSecurityFragment.PREF_DEFAULT_TIMER, item.key);
			assertFalse(item.key, item.key.contains("wipe"));
			assertFalse(item.key, item.key.contains("erase"));
			assertFalse(item.key, item.key.contains("disappearing"));
			assertFalse(item.key, item.key.contains("panic_app"));
		}
	}

	@Test
	public void itIsOffUntilTurnedOn() {
		Status status = HighSecurity.status(snapshot(defaults(),
				new Settings()));
		assertFalse(status.on);
		assertFalse(status.changed());
		assertFalse(status.fullyOn());
	}

	@Test
	public void restoringLeavesValuesChangedOnPurposeWhileOn() {
		Map<Item, String> values = defaults();
		values.put(Item.LOCK_TIMEOUT, "60");
		values.put(Item.SCREENSHOTS, "false");
		Snapshot before = snapshot(values, new Settings());
		Snapshot on = after(before, HighSecurity.turnOn(before,
				Collections.emptySet()));
		Map<Item, String> changed = new EnumMap<>(on.values);
		changed.put(Item.LOCK_TIMEOUT, "1");
		changed.put(Item.COVER_TRAFFIC, "false");
		Snapshot byHand = new Snapshot(changed, on.state, false);
		Plan restore = HighSecurity.turnOff(byHand, true);
		assertFalse(restore.writes.containsKey(Item.LOCK_TIMEOUT));
		assertFalse(restore.writes.containsKey(Item.COVER_TRAFFIC));
		assertEquals(EnumSet.of(Item.LOCK_TIMEOUT), restore.kept);
		assertEquals("false", restore.writes.get(Item.SCREENSHOTS));
		assertEquals("false", restore.writes.get(Item.APP_LOCK));
		Snapshot off = after(byHand, restore);
		assertEquals("1", off.value(Item.LOCK_TIMEOUT));
		assertNull(off.wrote(Item.LOCK_TIMEOUT));
	}

	@Test
	public void aPhoneWideSettingRestoredByAnotherAccountShowsAsChanged() {
		Map<Item, String> phone = defaults();
		phone.put(Item.SCREENSHOTS, "false");
		Snapshot first = snapshot(phone, new Settings());
		Snapshot firstOn = after(first, HighSecurity.turnOn(first,
				Collections.emptySet()));
		Map<Item, String> secondValues = new EnumMap<>(Item.class);
		for (Item item : Item.values()) {
			secondValues.put(item, item.phoneWide() ? firstOn.value(item)
					: item.byDefault);
		}
		Snapshot second = snapshot(secondValues, new Settings());
		Snapshot secondOn = after(second, HighSecurity.turnOn(second,
				Collections.emptySet()));
		assertEquals("true", secondOn.remembered(Item.SCREENSHOTS));

		Plan firstOff = HighSecurity.turnOff(firstOn, true);
		assertEquals("false", firstOff.writes.get(Item.SCREENSHOTS));
		Map<Item, String> now = new EnumMap<>(secondOn.values);
		now.put(Item.SCREENSHOTS, firstOff.writes.get(Item.SCREENSHOTS));
		Status seenBySecond = HighSecurity.status(
				new Snapshot(now, secondOn.state, false));
		assertTrue(seenBySecond.changed());
		assertFalse(seenBySecond.fullyOn());
		assertEquals(EnumSet.of(Item.SCREENSHOTS), seenBySecond.loosened);
	}

	@Test
	public void onlyScreenshotsTamperAndUsbArePhoneWide() {
		assertEquals(EnumSet.of(Item.SCREENSHOTS, Item.TAMPER_CHECK,
				Item.USB_SIGN_OUT), phoneWide());
	}

	private static EnumSet<Item> phoneWide() {
		EnumSet<Item> out = EnumSet.noneOf(Item.class);
		for (Item item : Item.values()) if (item.phoneWide()) out.add(item);
		return out;
	}
}
