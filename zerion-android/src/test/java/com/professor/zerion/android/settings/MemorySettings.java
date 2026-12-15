package com.professor.zerion.android.settings;

import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;

import java.util.HashMap;
import java.util.Map;

final class MemorySettings implements SettingsManager {

	private final Map<String, Settings> stored = new HashMap<>();
	boolean failing;
	boolean failingWrites;

	@Override
	public synchronized Settings getSettings(String namespace)
			throws DbException {
		if (failing) throw new DbException();
		Settings copy = new Settings();
		Settings s = stored.get(namespace);
		if (s != null) copy.putAll(s);
		return copy;
	}

	@Override
	public Settings getSettings(Transaction txn, String namespace)
			throws DbException {
		return getSettings(namespace);
	}

	@Override
	public synchronized void mergeSettings(Settings s, String namespace)
			throws DbException {
		if (failing || failingWrites) throw new DbException();
		Settings target = stored.get(namespace);
		if (target == null) {
			target = new Settings();
			stored.put(namespace, target);
		}
		target.putAll(s);
	}

	@Override
	public void mergeSettings(Transaction txn, Settings s, String namespace)
			throws DbException {
		mergeSettings(s, namespace);
	}

	@Override
	public synchronized void mergeSettings(Map<String, Settings> byNamespace)
			throws DbException {
		if (failing || failingWrites) throw new DbException();
		for (Map.Entry<String, Settings> e : byNamespace.entrySet()) {
			mergeSettings(e.getValue(), e.getKey());
		}
	}

	synchronized String get(String namespace, String key) {
		Settings s = stored.get(namespace);
		return s == null ? null : s.get(key);
	}
}
