package org.zerionproject.transport;

import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.db.DbCallable;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.test.BrambleMockTestCase;
import org.jmock.Expectations;
import org.junit.Test;

import static org.junit.Assert.assertFalse;

public class RootKeyStoreReadErrorTest extends BrambleMockTestCase {

	private final DatabaseComponent db = context.mock(DatabaseComponent.class);

	@Test
	public void aContactWhoseRecordCannotBeReadMustGreetFirst()
			throws Exception {
		context.checking(new Expectations() {{
			oneOf(db).transactionWithResult(with(true), with(any(DbCallable.class)));
			will(throwException(new DbException()));
		}});
		assertFalse(new RootKeyStore(db)
				.peerRecordedAsEnforcing(new ContactId(1)));
	}
}
