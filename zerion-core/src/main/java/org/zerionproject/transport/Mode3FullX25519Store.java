package org.zerionproject.transport;

import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager.ContactHook;
import org.zerionproject.core.api.contact.ContactManager.PendingContactHook;
import org.zerionproject.core.api.contact.PendingContactId;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.SettingsManager;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.concurrent.ThreadSafe;

@ThreadSafe
@NotNullByDefault
public class Mode3FullX25519Store implements ContactHook, PendingContactHook {

	public static final String NAMESPACE =
			"org.zerionproject.transport.mode3FullX25519";
	public static final String REQUIRED_KEY_PREFIX = "required.";

	private final SettingsManager settingsManager;

	public Mode3FullX25519Store(SettingsManager settingsManager) {
		this.settingsManager = settingsManager;
	}

	public boolean isRequired(int contactId) {
		try {
			return settingsManager.getSettings(NAMESPACE)
					.getBoolean(key(contactId), false);
		} catch (DbException e) {
			return true;
		}
	}

	public void markUsed(int contactId) {
		Settings s = new Settings();
		s.putBoolean(key(contactId), true);
		try {
			settingsManager.mergeSettings(s, NAMESPACE);
		} catch (DbException e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	public void addingContact(Transaction txn, Contact c) throws DbException {
		clear(txn, c.getId());
	}

	@Override
	public void removingContact(Transaction txn, Contact c)
			throws DbException {
		clear(txn, c.getId());
	}

	@Override
	public void convertingPendingContact(Transaction txn, PendingContactId p,
			ContactId c) throws DbException {
		clear(txn, c);
	}

	private void clear(Transaction txn, ContactId c) throws DbException {
		Settings s = new Settings();
		s.putBoolean(key(c.getInt()), false);
		settingsManager.mergeSettings(txn, s, NAMESPACE);
	}

	private static String key(int contactId) {
		return REQUIRED_KEY_PREFIX + contactId;
	}
}
