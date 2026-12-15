package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletLockHooks;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthSendGateTest {

	private static void reason(EthWalletException.Reason r, Runnable0 run) {
		try {
			run.run();
			fail();
		} catch (EthWalletException e) {
			assertEquals(r, e.reason());
		}
	}

	private interface Runnable0 {
		void run() throws EthWalletException;
	}

	@Test
	public void consumeReturnsOnlyVerifiedBytesOnce() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		assertTrue(auth.isLive(f.monotonic.get()));
		List<byte[]> bytes = f.gate.consume(auth, plan);
		assertEquals(1, bytes.size());
		assertArrayEquals(auth.txHashes().get(0), Keccak.hash(bytes.get(0)));
		assertTrue(auth.isConsumed());
		for (byte[] b : auth.signed) assertArrayEquals(new byte[b.length], b);
		assertNull(f.gate.activeAuthorization());
	}

	@Test
	public void lockDuringSigningInvalidatesEverything() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate gate = new EthSendGate((id, pw) -> {
			f.vault.generation++;
			return f.store.loadMnemonicChars(id, pw);
		}, f.guard, f.monotonic::get, f.vault, false);
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> gate.authorize(plan, null));
		assertNull(gate.activeAuthorization());
		for (char[] m : f.store.handedOut) assertArrayEquals(new char[m.length], m);
	}

	@Test
	public void lockedVaultOrOtherWalletIsRefusedBeforeLoadingTheSeed()
			throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		f.vault.unlocked = false;
		char[] pw = "x".toCharArray();
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> f.gate.authorize(plan, pw));
		assertArrayEquals(new char[1], pw);
		f.vault.unlocked = true;
		f.guard.valid = false;
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> f.gate.authorize(plan, null));
		f.guard.valid = true;
		f.guard.wallet = "other";
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> f.gate.authorize(plan, null));
		assertTrue(f.store.handedOut.isEmpty());
	}

	@Test
	public void lockGenerationIsRecheckedAtConsumeEvenWithoutListener()
			throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.vault.generation++;
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> f.gate.consume(auth, plan));
		assertTrue(auth.isInvalidated());
		f.vault.generation--;
		reason(EthWalletException.Reason.AUTHORIZATION_INVALID,
				() -> f.gate.consume(auth, plan));
	}

	@Test
	public void registersWithLockHooksOnlyWhenAskedAndUnregistersOnClose() {
		EthFixture f = new EthFixture();
		assertFalse(WalletLockHooks.isRegistered(f.gate));
		EthSendGate kept = new EthSendGate(f.store::loadMnemonicChars, f.guard,
				f.monotonic::get, f.vault, true);
		assertTrue(WalletLockHooks.isRegistered(kept));
		assertEquals(2, f.vault.listeners.size());
		kept.close();
		assertFalse(WalletLockHooks.isRegistered(kept));
		assertEquals(1, f.vault.listeners.size());
		f.gate.close();
		assertTrue(f.vault.listeners.isEmpty());
	}

	@Test
	public void lockHooksInvalidateTheActiveAuthorization() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate kept = new EthSendGate(f.store::loadMnemonicChars, f.guard,
				f.monotonic::get, f.vault, true);
		try {
			EthSendGate.Authorization auth = kept.authorize(plan, null);
			WalletLockHooks.invalidateAll();
			assertTrue(auth.isInvalidated());
			reason(EthWalletException.Reason.AUTHORIZATION_INVALID,
					() -> kept.consume(auth, plan));
		} finally {
			kept.close();
		}
	}

	@Test
	public void aStoredPhraseThatDoesNotMatchTheAddressIsRefused()
			throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		f.store.mnemonics.put(f.walletId, ("zoo zoo zoo zoo zoo zoo zoo zoo "
				+ "zoo zoo zoo wrong").toCharArray());
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> f.gate.authorize(plan, null));
		assertNull(f.gate.activeAuthorization());
		char[] loaded = f.store.handedOut.get(f.store.handedOut.size() - 1);
		assertArrayEquals(new char[loaded.length], loaded);
	}

	@Test
	public void closedGateRefusesNewAuthorizations() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		f.gate.close();
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> f.gate.authorize(plan, null));
	}
}
