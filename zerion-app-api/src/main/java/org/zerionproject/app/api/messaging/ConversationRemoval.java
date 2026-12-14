package org.zerionproject.app.api.messaging;

import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.sync.GroupId;
import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public interface ConversationRemoval {

	void removing(Transaction txn, Contact c, GroupId conversation)
			throws DbException;
}
