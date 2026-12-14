package com.professor.zerion.android.settings;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;
import org.zerionproject.core.api.connection.ContactConnectionDiagnostics;
import org.zerionproject.core.api.contact.ContactManager;

import java.util.List;
import java.util.concurrent.Executor;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModel;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public final class RenewalWaitSource extends ViewModel {

	interface Listener {
		void loaded(List<RenewalWaitList.Row> rows);
	}

	@Nullable
	private volatile Executor executor;
	@Nullable
	private volatile ContactConnectionDiagnostics diagnostics;
	@Nullable
	private volatile ContactManager contacts;

	public RenewalWaitSource() {
	}

	void provide(Executor executor, ContactConnectionDiagnostics diagnostics,
			ContactManager contacts) {
		this.executor = executor;
		this.diagnostics = diagnostics;
		this.contacts = contacts;
	}

	boolean load(Listener listener) {
		Executor e = executor;
		ContactConnectionDiagnostics d = diagnostics;
		ContactManager c = contacts;
		if (e == null || d == null || c == null) return false;
		e.execute(() -> listener.loaded(RenewalWaitList.load(d, c)));
		return true;
	}

	@Override
	protected void onCleared() {
		executor = null;
		diagnostics = null;
		contacts = null;
	}
}
