package com.professor.zerion.android.untrusted;

import android.content.Context;

import java.io.File;
import java.io.IOException;

import javax.annotation.Nullable;

public final class UntrustedTestAccess {

	private UntrustedTestAccess() {
	}

	public static void reset() {
		ExternalHandoff.resetForTests();
		ExternalHandoff.cleaner = ExternalHandoff.AS_IS;
	}

	@Nullable
	public static File staged() {
		return ExternalHandoff.current();
	}

	public static File stage(Context ctx, byte[] content, String type)
			throws IOException {
		return ExternalHandoff.stage(ctx, content, type);
	}
}
