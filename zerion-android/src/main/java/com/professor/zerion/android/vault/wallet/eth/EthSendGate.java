package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletLockHooks;
import com.professor.zerion.android.vault.wallet.xmr.VaultGate;

import org.briarproject.nullsafety.NotNullByDefault;

import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthSendGate implements WalletLockHooks.Gate {

	public static final long TTL_MS = 30_000;

	public interface Guard {
		long sessionEpoch();

		boolean sessionValid();

		@Nullable
		String currentWalletId();
	}

	public interface Clock {
		long nowMonotonicMs();
	}

	public interface MnemonicSource {
		char[] load(String walletId, @Nullable char[] password)
				throws Exception;
	}

	public static final class Authorization {

		private final EthSendPlan plan;
		private final byte[] fingerprint;
		final List<byte[]> signed;
		private final List<byte[]> hashes;
		private final String walletId;
		private final long sessionEpoch;
		private final WalletLockHooks.LockBinding binding;
		private final long issuedMs;
		private final long ttlMs;
		private final AtomicBoolean consumed = new AtomicBoolean(false);
		private final AtomicBoolean invalidated = new AtomicBoolean(false);

		Authorization(EthSendPlan plan, byte[] fingerprint, List<byte[]> signed,
				List<byte[]> hashes, long sessionEpoch,
				WalletLockHooks.LockBinding binding, long issuedMs, long ttlMs) {
			this.plan = plan;
			this.fingerprint = fingerprint.clone();
			this.signed = signed;
			this.hashes = hashes;
			this.walletId = plan.walletId();
			this.sessionEpoch = sessionEpoch;
			this.binding = binding;
			this.issuedMs = issuedMs;
			this.ttlMs = ttlMs;
		}

		public byte[] fingerprint() {
			return fingerprint.clone();
		}

		public List<byte[]> txHashes() {
			List<byte[]> out = new ArrayList<>();
			for (byte[] h : hashes) out.add(h.clone());
			return out;
		}

		public EthSendPlan plan() {
			return plan;
		}

		public boolean isConsumed() {
			return consumed.get();
		}

		public boolean isInvalidated() {
			return invalidated.get();
		}

		public boolean isLive(long nowMs) {
			if (consumed.get() || invalidated.get()) return false;
			long elapsed = nowMs - issuedMs;
			return elapsed >= 0 && elapsed <= ttlMs;
		}

		void invalidate() {
			invalidated.set(true);
			wipe();
		}

		synchronized void wipe() {
			for (byte[] b : signed) Arrays.fill(b, (byte) 0);
		}

		synchronized List<byte[]> signedCopies() {
			List<byte[]> out = new ArrayList<>();
			for (byte[] b : signed) out.add(b.clone());
			return out;
		}
	}

	private final MnemonicSource mnemonics;
	private final Guard guard;
	private final Clock clock;
	private final VaultGate vault;
	private final long ttlMs;
	private final boolean registered;
	private final Runnable lockListener;
	private final AtomicBoolean closed = new AtomicBoolean(false);
	private final AtomicReference<Authorization> active =
			new AtomicReference<>();

	public EthSendGate(MnemonicSource mnemonics, Guard guard, Clock clock,
			VaultGate vault, boolean registerWithLockHooks) {
		this(mnemonics, guard, clock, vault, registerWithLockHooks, TTL_MS);
	}

	EthSendGate(MnemonicSource mnemonics, Guard guard, Clock clock,
			VaultGate vault, boolean registerWithLockHooks, long ttlMs) {
		this.mnemonics = mnemonics;
		this.guard = guard;
		this.clock = clock;
		this.vault = vault;
		this.ttlMs = Math.min(ttlMs, TTL_MS);
		this.registered = registerWithLockHooks;
		this.lockListener = this::invalidateActive;
		vault.addLockListener(lockListener);
		if (registerWithLockHooks) WalletLockHooks.register(this);
	}

	public void close() {
		closed.set(true);
		if (registered) WalletLockHooks.unregister(this);
		vault.removeLockListener(lockListener);
		invalidateActive();
	}

	void discard(Authorization auth) {
		invalidate(auth);
	}

	@Override
	public void invalidateActive() {
		Authorization previous = active.getAndSet(null);
		if (previous != null) previous.invalidate();
	}

	@Nullable
	Authorization activeAuthorization() {
		return active.get();
	}

	public Authorization authorize(EthSendPlan plan, @Nullable char[] password)
			throws EthWalletException {
		char[] mnemonic = null;
		List<byte[]> signed = new ArrayList<>();
		List<byte[]> hashes = new ArrayList<>();
		boolean ok = false;
		try {
			long epoch = guard.sessionEpoch();
			WalletLockHooks.LockBinding binding = WalletLockHooks.LockBinding
					.atApproval(vault::getLockGeneration);
			requireSession(plan.walletId(), epoch, binding);
			try {
				EthSelfCheck.require();
			} catch (GeneralSecurityException e) {
				throw new EthWalletException(
						EthWalletException.Reason.SELF_CHECK_FAILED);
			}
			try {
				mnemonic = mnemonics.load(plan.walletId(), password);
			} catch (Exception e) {
				throw new EthWalletException(password == null
						|| password.length == 0
						? EthWalletException.Reason.EMPTY_PASSWORD
						: EthWalletException.Reason.WRONG_PASSWORD);
			}
			EthAddress derived;
			try {
				derived = EthKeys.address(mnemonic);
			} catch (GeneralSecurityException | RuntimeException e) {
				derived = null;
			}
			if (derived == null || !derived.equals(plan.sender())) {
				throw new EthWalletException(
						EthWalletException.Reason.ADDRESS_MISMATCH);
			}
			for (EthSendPlan.Step s : plan.steps()) {
				byte[] bytes;
				try {
					bytes = EthKeys.sign(mnemonic, plan.sender(), s.tx)
							.encoded();
				} catch (GeneralSecurityException | RuntimeException e) {
					throw new EthWalletException(
							EthWalletException.Reason.TRANSACTION_MUTATED);
				}
				signed.add(bytes);
				try {
					hashes.add(EthSelfCheck.verifySigned(bytes, s.tx,
							plan.sender()));
				} catch (GeneralSecurityException e) {
					throw new EthWalletException(
							EthWalletException.Reason.TRANSACTION_MUTATED);
				}
			}
			Arrays.fill(mnemonic, '\0');
			requireSession(plan.walletId(), epoch, binding);
			byte[] fingerprint = EthSendFingerprint.compute(plan, hashes);
			Authorization auth = new Authorization(plan, fingerprint,
					Collections.unmodifiableList(signed),
					Collections.unmodifiableList(hashes), epoch, binding,
					clock.nowMonotonicMs(), ttlMs);
			Authorization previous = active.getAndSet(auth);
			if (previous != null) previous.invalidate();
			if (closed.get() || !vault.isUnlocked()
					|| !binding.stillValidAtConsume()) {
				invalidateActive();
				auth.invalidate();
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			ok = true;
			return auth;
		} finally {
			if (mnemonic != null) Arrays.fill(mnemonic, '\0');
			if (password != null) Arrays.fill(password, '\0');
			if (!ok) for (byte[] b : signed) Arrays.fill(b, (byte) 0);
		}
	}

	public List<byte[]> consume(Authorization auth, EthSendPlan plan)
			throws EthWalletException {
		if (!auth.isLive(clock.nowMonotonicMs()) || active.get() != auth) {
			auth.invalidate();
			throw new EthWalletException(
					EthWalletException.Reason.AUTHORIZATION_INVALID);
		}
		try {
			requireSession(plan.walletId(), auth.sessionEpoch, auth.binding);
		} catch (EthWalletException e) {
			invalidate(auth);
			throw e;
		}
		if (!auth.walletId.equals(plan.walletId())
				|| plan.steps().size() != auth.hashes.size()) {
			invalidate(auth);
			throw mutated();
		}
		List<byte[]> copies = auth.signedCopies();
		boolean ok = false;
		try {
			List<byte[]> hashes = new ArrayList<>();
			for (int i = 0; i < copies.size(); i++) {
				byte[] hash;
				try {
					hash = EthSelfCheck.verifySigned(copies.get(i),
							plan.steps().get(i).tx, plan.sender());
				} catch (GeneralSecurityException e) {
					invalidate(auth);
					throw mutated();
				}
				if (!Arrays.equals(hash, auth.hashes.get(i))) {
					invalidate(auth);
					throw mutated();
				}
				hashes.add(hash);
			}
			byte[] recomputed = EthSendFingerprint.compute(plan, hashes);
			if (!EthSendFingerprint.equal(recomputed, auth.fingerprint)) {
				invalidate(auth);
				throw mutated();
			}
			if (!vault.isUnlocked() || !auth.binding.stillValidAtConsume()) {
				invalidate(auth);
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			if (!auth.isLive(clock.nowMonotonicMs())
					|| !auth.consumed.compareAndSet(false, true)) {
				invalidate(auth);
				throw new EthWalletException(
						EthWalletException.Reason.AUTHORIZATION_INVALID);
			}
			active.compareAndSet(auth, null);
			auth.wipe();
			ok = true;
			return copies;
		} finally {
			if (!ok) for (byte[] b : copies) Arrays.fill(b, (byte) 0);
		}
	}

	private void invalidate(Authorization auth) {
		active.compareAndSet(auth, null);
		auth.invalidate();
	}

	private void requireSession(String walletId, long epoch,
			WalletLockHooks.LockBinding binding) throws EthWalletException {
		String current = guard.currentWalletId();
		if (closed.get() || !vault.isUnlocked() || !guard.sessionValid()
				|| current == null || !current.equals(walletId)
				|| guard.sessionEpoch() != epoch
				|| !binding.stillValidAtConsume()) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
	}

	private static EthWalletException mutated() {
		return new EthWalletException(
				EthWalletException.Reason.TRANSACTION_MUTATED);
	}
}
