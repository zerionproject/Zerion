package org.zerionproject.transport;

import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet;
import org.zerionproject.core.api.crypto.pcs.PcsRatchet;
import org.zerionproject.core.api.lifecycle.LifecycleManager;
import org.zerionproject.tor.TorActivitySink;
import org.zerionproject.tor.TorWakePolicy;
import org.zerionproject.core.crypto.AuthenticatedCipher;
import org.zerionproject.crypto.SettingsStreamCounterStore;
import org.zerionproject.crypto.StreamCounterContactHook;
import org.zerionproject.core.crypto.XSalsa20Poly1305AuthenticatedCipher;
import org.zerionproject.sync.ZmmDbRecordSink;
import org.zerionproject.core.api.connection.ConnectionRegistry;
import org.zerionproject.core.api.connection.ContactConnectionDiagnostics;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.sync.UserMessageMarker;
import org.zerionproject.sync.LocalMessageLog;
import org.zerionproject.sync.ZppConnectionRegistry;
import org.zerionproject.sync.ZppConnectionRegistryImpl;
import org.zerionproject.sync.ZppConnectionRunnerImpl;
import org.zerionproject.sync.ZppRecordSink;
import org.zerionproject.wire.ZwfStreamCounter;

import java.util.function.Supplier;

import javax.inject.Inject;
import javax.inject.Singleton;

import dagger.Module;
import dagger.Provides;

@Module
public class ZerionTransportModule {


	public static class EagerSingletons {
		@Inject
		ZtpSessionProvider sessionProvider;
		@Inject
		Mode3FullX25519Store mode3FullX25519Store;
		@Inject
		ContactConnectionDiagnostics contactConnectionDiagnostics;
		@Inject
		org.zerionproject.core.api.connection.TrafficMeter trafficMeter;
	}

	@Provides
	@Singleton
	org.zerionproject.core.api.connection.TrafficMeter provideTrafficMeter(
			LifecycleManager lifecycleManager, EventBus eventBus,
			TrafficMeterImpl meter) {
		lifecycleManager.registerService(meter);
		eventBus.addListener(meter);
		return meter;
	}

	@Provides
	org.zerionproject.core.api.connection.LinkKeeping provideLinkKeeping(
			LinkKeepingPolicy policy) {
		return policy;
	}

	@Provides
	@Singleton
	ZwfStreamCounter provideStreamCounter(SettingsStreamCounterStore store,
			ContactManager contactManager) {
		ZwfStreamCounter counter = new ZwfStreamCounter(store);
		contactManager.registerContactHook(
				new StreamCounterContactHook(counter, store));
		return counter;
	}

	@Provides
	ZwfSessionFactory provideSessionFactory(CryptoComponent crypto,
			Mode3FullRatchet mode3FullRatchet) {
		return new ZwfSessionFactory(crypto, mode3FullRatchet);
	}

	@Provides
	Supplier<AuthenticatedCipher> provideCipherFactory() {
		return XSalsa20Poly1305AuthenticatedCipher::new;
	}

	@Provides
	@Singleton
	Mode3FullX25519Store provideMode3FullX25519Store(
			ContactManager contactManager,
			org.zerionproject.core.api.settings.SettingsManager settingsManager) {
		Mode3FullX25519Store store = new Mode3FullX25519Store(settingsManager);
		contactManager.registerContactHook(store);
		contactManager.registerPendingContactHook(store);
		return store;
	}

	@Provides
	ZtpConnectionEstablisher provideConnectionEstablisher(CryptoComponent crypto,
			PcsRatchet ratchet, Mode3FullRatchet mode3FullRatchet,
			ZwfSessionFactory sessionFactory, ZwfStreamCounter counter,
			Supplier<AuthenticatedCipher> cipherFactory,
			Mode3FullX25519Store x25519Store) {
		return new ZtpConnectionEstablisher(crypto, ratchet, mode3FullRatchet,
				sessionFactory, counter, cipherFactory, x25519Store);
	}

	@Provides
	ZppRecordSink provideRecordSink(ZmmDbRecordSink sink) {
		return sink;
	}

	@Provides
	ZppConnectionRegistry provideConnectionRegistry(
			ZppConnectionRegistryImpl registry) {
		return registry;
	}

	@Provides
	UserMessageMarker provideUserMessageMarker(LocalMessageLog log) {
		return log;
	}

	@Provides
	@Singleton
	org.zerionproject.sync.ZppPacingPolicy providePacingPolicy() {
		return new org.zerionproject.sync.ZppPacingPolicy();
	}

	@Provides
	@Singleton
	TorProcessWatch provideTorProcessWatch() {
		return new TorProcessWatch();
	}

	@Provides
	TorActivitySink provideTorActivitySink(TorWakePolicy wakePolicy) {
		return wakePolicy;
	}

	@Provides
	@Singleton
	ZppConnectionRunner provideConnectionRunner(ZppRecordSink recordSink,
			ZppConnectionRegistry registry,
			org.zerionproject.sync.ZppPacingPolicy pacingPolicy,
			TorActivitySink activity, IdleLinkCloser idleLinks) {
		return new ZppConnectionRunnerImpl(recordSink, registry, pacingPolicy,
				activity, idleLinks);
	}

	@Provides
	@Singleton
	ZtpSessionProvider provideSessionProvider(LifecycleManager lifecycleManager,
			ZtpSessionProviderImpl provider) {
		lifecycleManager.registerService(provider);
		return provider;
	}

	@Provides
	@Singleton
	ZtpConnectionHandler provideConnectionHandler(
			ZtpConnectionEstablisher establisher, ZtpSessionProvider provider,
			ZppConnectionRunner runner, ConnectionRegistry connectionRegistry,
			org.zerionproject.core.api.plugin.OnionClientAuthManager
					onionClientAuthManager,
			RootEvolutionManager rootEvolutionManager,
			org.zerionproject.core.api.connection.TrafficMeter trafficMeter,
			IdleLinkCloser idleLinks) {
		return new ZtpConnectionHandlerImpl(establisher, provider, runner,
				connectionRegistry, onionClientAuthManager,
				rootEvolutionManager, trafficMeter, idleLinks);
	}

	@Provides
	@Singleton
	ContactConnectionDiagnostics provideContactConnectionDiagnostics(
			EventBus eventBus, ContactConnectionDiagnosticsImpl diagnostics,
			org.zerionproject.core.plugin.tor.B4OnionRotation rotation) {
		eventBus.addListener(diagnostics);
		eventBus.addListener(rotation);
		return diagnostics;
	}
}
