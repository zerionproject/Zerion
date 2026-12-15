package com.professor.zerion.android.untrusted;

import android.content.Context;

import java.io.File;
import java.io.IOException;

public final class UntrustedDeviceAccess {

	private UntrustedDeviceAccess() {
	}

	public static File stage(Context ctx, byte[] content, String type)
			throws IOException {
		return ExternalHandoff.stage(ctx, content, type);
	}
}
