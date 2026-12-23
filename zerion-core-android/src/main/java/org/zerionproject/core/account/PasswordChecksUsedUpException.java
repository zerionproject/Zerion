package org.zerionproject.core.account;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public class PasswordChecksUsedUpException extends IllegalStateException {

	public PasswordChecksUsedUpException() {
		super("Password checks used up");
	}
}
