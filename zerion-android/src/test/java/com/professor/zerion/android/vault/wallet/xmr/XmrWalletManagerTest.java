package com.professor.zerion.android.vault.wallet.xmr;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import androidx.annotation.Nullable;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import com.professor.zerion.android.vault.ui.Event;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public class XmrWalletManagerTest {

	@Rule
	public final InstantTaskExecutorRule rule = new InstantTaskExecutorRule();

	private FakeVaultGate vault;
	private FakeStore store;
	private FakeMoneroEngine engine;
	private XmrWalletManager mgr;
	private File tmpBase;

	@Before
	public void setUp() throws Exception {
		vault = new FakeVaultGate();
		store = new FakeStore();
		engine = new FakeMoneroEngine();
		for (String id : new String[]{"id", "A", "B"}) {
			store.records.add(new WalletRecord(id, WalletCoin.XMR, id, 0, true));
		}
		tmpBase = Files.createTempDirectory("xmrtest").toFile();
		mgr = new XmrWalletManager(tmpBase, vault, store, engine, Runnable::run);
	}

	@After
	public void tearDown() {
		deleteTree(tmpBase);
	}

	private static void deleteTree(File f) {
		File[] kids = f.listFiles();
		if (kids != null) for (File k : kids) deleteTree(k);
		f.delete();
	}

	private XmrError lastError() {
		Event<XmrError> e = mgr.getError().getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	@Test
	public void createStoresSeedEncryptedAndRevealsIt() {
		mgr.createWallet("w", "pass".toCharArray());
		assertEquals("seed stored under XMR coin", 1, store.created.size());
		assertEquals(WalletCoin.XMR, store.created.get(0).coin);
		assertTrue("stored with a wallet password",
				store.created.get(0).hadPassword);
		Event<String> reveal = mgr.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull("create leads into the backup flow", id);
		char[] seed = mgr.takePendingSeed(id);
		assertNotNull("phrase is handed over in memory", seed);
		assertEquals(25, new String(seed).trim().split("\s+").length);
		assertEquals("phrase is handed over exactly once", null,
				mgr.takePendingSeed(id));
		assertEquals("phrase is bound to its wallet id", null,
				mgr.takePendingSeed("other"));
	}

	@Test
	public void createBuildsV2SoViewOpenNeedsNoPassword() {
		mgr.createWallet("w", "pass".toCharArray());
		Event<String> reveal = mgr.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull(id);
		assertFalse("a freshly created V2 wallet opens for view without a "
				+ "wallet password", mgr.needsPasswordToOpen(id));
	}

	@Test
	public void viewOpenOfV2WalletOpensTheBackgroundSessionWithoutPassword() {
		mgr.createWallet("w", "pass".toCharArray());
		Event<String> reveal = mgr.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull(id);
		mgr.openWalletForView(id);
		assertTrue(mgr.isSessionValid());
		assertEquals(id, mgr.openWalletId());
	}

	@Test
	public void viewOpenOfAnUnbuiltWalletRequiresThePassword() {
		mgr.openWalletForView("id");
		assertEquals(XmrError.WALLET_NEEDS_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
	}

	@Test
	public void openWithPasswordBuildsV2ThenViewOpensWithoutPassword() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "correct".toCharArray());
		assertTrue(mgr.isSessionValid());
		assertFalse("after building V2, view open needs no password",
				mgr.needsPasswordToOpen("id"));
	}

	private String builtWallet() {
		mgr.createWallet("w", "pass".toCharArray());
		Event<String> reveal = mgr.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull(id);
		assertFalse(mgr.needsPasswordToOpen(id));
		assertFalse(mgr.isSessionValid());
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		store.handedOut.clear();
		return id;
	}

	private String openedId() {
		Event<String> ev = mgr.getSessionOpened().getValue();
		return ev == null ? null : ev.getIfNotHandled();
	}

	@Test
	public void aPasswordOpenOfABuiltWalletChecksThePasswordAndOpensForViewOnly() {
		String id = builtWallet();
		FakeMoneroEngine.FakeSession spendBefore = engine.lastSpendOpened;
		int opens = engine.openCount;
		int restores = engine.restoreCalls.get();
		char[] pw = "pass".toCharArray();
		mgr.openWallet(id, pw);
		assertNull(lastError());
		assertTrue(mgr.isSessionValid());
		assertEquals(id, mgr.openWalletId());
		assertEquals(id, openedId());
		assertEquals("the password was checked against the sealed phrase", 1,
				store.handedOut.size());
		assertArrayEquals("the phrase copy is wiped",
				new char[store.handedOut.get(0).length],
				store.handedOut.get(0));
		assertArrayEquals("the password is wiped", new char[4], pw);
		assertTrue("the spend key file was not opened",
				spendBefore == engine.lastSpendOpened);
		assertEquals("no wallet was rebuilt from the phrase", restores,
				engine.restoreCalls.get());
		assertEquals("one native open, the view file", opens + 1,
				engine.openCount);
		FakeMoneroEngine.FakeSession bg = engine.lastBackgroundOpened;
		assertNotNull(bg);
		assertTrue(bg.isBackgroundWallet());
		assertFalse(bg.closed);
	}

	@Test
	public void aWrongPasswordOnABuiltWalletOpensNothing() {
		String id = builtWallet();
		int opens = engine.openCount;
		store.throwOnLoad = new SecurityException("bad");
		char[] pw = "nope".toCharArray();
		mgr.openWallet(id, pw);
		assertEquals(XmrError.WRONG_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
		assertNull(mgr.openWalletId());
		assertNull(openedId());
		assertEquals("no native wallet was opened", opens, engine.openCount);
		assertArrayEquals(new char[4], pw);
		mgr.openWallet(id, new char[0]);
		assertEquals(XmrError.EMPTY_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
		assertEquals(opens, engine.openCount);
	}

	@Test
	public void afterCloseTheNextOpenChecksThePasswordAgain() {
		String id = builtWallet();
		mgr.openWallet(id, "pass".toCharArray());
		assertTrue(mgr.isSessionValid());
		FakeMoneroEngine.FakeSession first = engine.lastBackgroundOpened;
		mgr.closeSession();
		assertFalse(mgr.isSessionValid());
		assertTrue(first.closed);
		assertNull(mgr.openWalletId());
		store.throwOnLoad = new SecurityException("bad");
		mgr.openWallet(id, "nope".toCharArray());
		assertEquals(XmrError.WRONG_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
		store.throwOnLoad = null;
		int checks = store.handedOut.size();
		mgr.openWallet(id, "pass".toCharArray());
		assertEquals(checks + 1, store.handedOut.size());
		assertTrue(mgr.isSessionValid());
		assertTrue(engine.lastBackgroundOpened != first);
	}

	@Test
	public void aWalletThatIsStillOpenIsShownAgainOnlyAfterItsPassword() {
		String id = builtWallet();
		mgr.openWallet(id, "pass".toCharArray());
		assertEquals(id, openedId());
		int opens = engine.openCount;
		store.throwOnLoad = new SecurityException("bad");
		mgr.openWallet(id, "nope".toCharArray());
		assertEquals(XmrError.WRONG_PASSWORD, lastError());
		assertNull("a wrong password does not announce the wallet",
				openedId());
		store.throwOnLoad = null;
		mgr.openWallet(id, "pass".toCharArray());
		assertEquals(id, openedId());
		assertEquals("the open session is reused", opens, engine.openCount);
	}

	@Test
	public void aVaultLockClosesAWalletOpenedWithItsPassword() {
		String id = builtWallet();
		mgr.openWallet(id, "pass".toCharArray());
		FakeMoneroEngine.FakeSession bg = engine.lastBackgroundOpened;
		assertTrue(mgr.isSessionValid());
		vault.fireLock();
		assertFalse(mgr.isSessionValid());
		assertNull(mgr.openWalletId());
		assertTrue(bg.closed);
	}

	@Test
	public void createRollsBackOnStorageFailure() {
		store.failCreate = true;
		mgr.createWallet("w", "pass".toCharArray());
		assertEquals(XmrError.STORAGE_COMMIT_FAILED, lastError());
		assertFalse(mgr.isSessionValid());
		assertEquals("no wallet committed", 0, store.created.size());
	}

	@Test
	public void createRejectsEmptyPassword() {
		mgr.createWallet("w", new char[0]);
		assertEquals(XmrError.EMPTY_PASSWORD, lastError());
		assertEquals(0, store.created.size());
	}

	@Test
	public void createWipesPasswordBuffer() {
		char[] pw = "secretpw".toCharArray();
		mgr.createWallet("w", pw);
		assertArrayEquals(new char[pw.length], pw);
	}

	@Test
	public void importAcceptsValidSeed() {
		mgr.importWallet("w", FakeMoneroEngine.FAKE_SEED.toCharArray(), 100,
				"pass".toCharArray());
		assertEquals(1, store.created.size());
	}

	@Test
	public void importRejectsMalformedSeedBeforeCommit() {
		mgr.importWallet("w", "too few words".toCharArray(), 0,
				"pass".toCharArray());
		assertEquals(XmrError.MALFORMED_SEED, lastError());
		assertEquals("no wallet committed for bad seed", 0, store.created.size());
	}

	@Test
	public void openWithCorrectPasswordOpensSession() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "correct".toCharArray());
		assertTrue(mgr.isSessionValid());
		assertEquals("id", mgr.openWalletId());
	}

	@Test
	public void wrongPasswordRejectedNoSession() {
		store.throwOnLoad = new SecurityException("bad");
		mgr.openWallet("id", "wrong".toCharArray());
		assertEquals(XmrError.WRONG_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
	}

	@Test
	public void corruptedItemNotReportedAsWrongPassword() {
		store.throwOnLoad = new java.io.IOException("corrupt");
		mgr.openWallet("id", "pw".toCharArray());
		assertEquals(XmrError.CORRUPTED_ITEM, lastError());
		assertFalse(mgr.isSessionValid());
	}

	@Test
	public void emptyPasswordRejectedOnOpen() {
		mgr.openWallet("id", new char[0]);
		assertEquals(XmrError.EMPTY_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
	}

	@Test
	public void walletACredentialCannotOpenB() {
		store.throwOnLoad = new SecurityException("wrong for B");
		mgr.openWallet("B", "A-password".toCharArray());
		assertEquals(XmrError.WRONG_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
	}

	@Test
	public void openWipesPasswordBuffer() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		char[] pw = "opensecret".toCharArray();
		mgr.openWallet("id", pw);
		assertArrayEquals(new char[pw.length], pw);
	}

	@Test
	public void engineUnavailableFailsClosed() {
		engine.available = false;
		mgr.openWallet("id", "pw".toCharArray());
		assertEquals(XmrError.NATIVE_UNAVAILABLE, lastError());
		assertFalse(mgr.isSessionValid());
	}

	@Test
	public void openWhenVaultLockedFailsClosed() {
		vault.unlocked = false;
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		assertEquals(XmrError.SESSION_INVALIDATED, lastError());
		assertFalse(mgr.isSessionValid());
	}

	@Test
	public void staleGenerationInvalidatesSession() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		assertTrue(mgr.isSessionValid());
		vault.generation++;
		vault.unlocked = false;
		assertFalse(mgr.isSessionValid());
	}

	@Test
	public void vaultLockWipesPendingRecoveryPhrase() {
		mgr.createWallet("w", "pass".toCharArray());
		Event<String> reveal = mgr.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull(id);
		vault.fireLock();
		assertEquals("a lock drops the in-memory phrase hand-off", null,
				mgr.takePendingSeed(id));
	}

	@Test
	public void vaultLockCallbackClosesNativeHandle() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		int before = engine.closeCount;
		vault.fireLock();
		assertFalse(mgr.isSessionValid());
		assertTrue("native handle closed on lock", engine.closeCount > before);
	}

	@Test
	public void explicitCloseInvalidatesAndClosesNativeHandle() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		int before = engine.closeCount;
		mgr.closeSession();
		assertFalse(mgr.isSessionValid());
		assertTrue(engine.closeCount > before);
	}

	@Test
	public void closeStillInvalidatesWhenThePersistingCloseFails() {
		mgr.createWallet("w", "pass".toCharArray());
		Event<String> reveal = mgr.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull(id);
		mgr.openWalletForView(id);
		assertTrue(mgr.isSessionValid());
		FakeMoneroEngine.FakeSession bg = engine.lastBackgroundOpened;
		assertNotNull(bg);
		bg.persistFails = true;
		int before = engine.closeCount;
		mgr.closeSession();
		assertFalse(mgr.isSessionValid());
		assertTrue("the native wallet is closed despite the failed store",
				bg.closed);
		assertTrue(engine.closeCount > before);
	}

	@Test
	public void switchingWalletsClosesOldHandle() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("A", "pw".toCharArray());
		int afterFirst = engine.closeCount;
		mgr.openWallet("B", "pw".toCharArray());
		assertEquals("B", mgr.openWalletId());
		assertTrue("old handle closed on switch", engine.closeCount > afterFirst);
	}

	@Test
	public void loadWalletsShowsOnlyXmrRegardlessOfName() {
		store.records.clear();
		store.records.add(new WalletRecord("btc1", WalletCoin.BTC,
				"my monero xmr wallet", 0, true));
		store.records.add(new WalletRecord("xmr1", WalletCoin.XMR,
				"totally bitcoin btc", 0, true));
		mgr.loadWallets();
		List<WalletRecord> shown = mgr.getWallets().getValue();
		assertEquals("only the XMR-coin wallet is shown", 1, shown.size());
		assertEquals(WalletCoin.XMR, shown.get(0).coin);
		assertEquals("coin comes from the record, not the name", "xmr1",
				shown.get(0).id);
	}

	@Test
	public void successfulDeleteUpdatesListFromPersistedStateBeforeEvent() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.loadWallets();
		assertEquals(3, mgr.getWallets().getValue().size());
		mgr.deleteWallet("A", "pw".toCharArray());
		List<WalletRecord> shown = mgr.getWallets().getValue();
		assertEquals("list reflects persisted state at the commit point", 2,
				shown.size());
		for (WalletRecord w : shown) {
			assertFalse("deleted wallet is gone from the list",
					w.id.equals("A"));
		}
		assertTrue("B is untouched", store.records.stream()
				.anyMatch(r -> r.id.equals("B")));
		Event<String> ev = mgr.getWalletDeleted().getValue();
		assertEquals("completion event names the deleted wallet", "A",
				ev == null ? null : ev.getIfNotHandled());
	}

	@Test
	public void failedDeleteKeepsWalletVisibleAndPostsNoSuccess() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		store.failDelete = true;
		mgr.loadWallets();
		mgr.deleteWallet("A", "pw".toCharArray());
		assertEquals("no success event on a failed delete", null,
				mgr.getWalletDeleted().getValue());
		assertEquals(XmrError.UNKNOWN, lastError());
		List<WalletRecord> shown = mgr.getWallets().getValue();
		assertTrue("wallet remains listed", shown.stream()
				.anyMatch(w -> w.id.equals("A")));
		assertTrue("nothing removed from the store", store.deleted.isEmpty());
	}

	@Test
	public void reopeningTheOpenWalletReusesTheSessionAndOpensNoSecondHandle() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("A", "pw".toCharArray());
		assertTrue(mgr.isSessionValid());
		int opens = engine.openCount;
		int closes = engine.closeCount;
		mgr.openWallet("A", "pw".toCharArray());
		assertEquals("no second native handle for the same wallet", opens,
				engine.openCount);
		assertEquals("the existing session is not closed", closes,
				engine.closeCount);
		assertEquals("A", mgr.openWalletId());
		Event<String> ev = mgr.getSessionOpened().getValue();
		assertEquals("the second surface is told the wallet is open", "A",
				ev == null ? null : ev.getIfNotHandled());
	}

	@Test
	public void openIsRejectedWhileAnExclusiveOperationRuns() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("A", "pw".toCharArray());
		final XmrError[] seen = new XmrError[1];
		store.onDelete = () -> {
			mgr.openWallet("B", "pw".toCharArray());
			seen[0] = lastError();
		};
		mgr.deleteWallet("A", "pw".toCharArray());
		assertEquals("open during delete is rejected as busy", XmrError.BUSY,
				seen[0]);
		assertFalse("B did not open behind the delete",
				"B".equals(mgr.openWalletId()));
		assertFalse("the guard is released afterwards", mgr.isExclusiveBusy());
		mgr.openWallet("B", "pw".toCharArray());
		assertEquals("B", mgr.openWalletId());
	}

	@Test
	public void cacheDirIsWalletSpecificAndDeterministic() {
		String a = XmrWalletManager.dirNameFor("wallet-A");
		String b = XmrWalletManager.dirNameFor("wallet-B");
		assertEquals("same id maps to the same cache dir",
				a, XmrWalletManager.dirNameFor("wallet-A"));
		assertFalse("distinct wallets never share a cache dir", a.equals(b));
		assertFalse("dir name does not leak the raw wallet id",
				a.contains("wallet-A"));
	}

	@Test
	public void openRejectsNonXmrWalletIdFailClosed() {
		store.records.clear();
		store.records.add(new WalletRecord("btcX", WalletCoin.BTC, "wallet", 0,
				true));
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("btcX", "pw".toCharArray());
		assertFalse("a BTC id must not open an XMR session",
				mgr.isSessionValid());
		Event<XmrError> ev = mgr.getError().getValue();
		assertNotNull(ev);
		assertEquals(XmrError.CORRUPTED_ITEM, ev.getIfNotHandled());
	}

	@Test
	public void sendExclusivityIsSingleHolderAndReleases() {
		assertTrue("the send window can take the single exclusive slot",
				mgr.beginExclusive("send"));
		assertTrue(mgr.isExclusiveBusy());
		assertFalse("delete cannot race a held send window",
				mgr.beginExclusive("delete"));
		mgr.endExclusive();
		assertFalse(mgr.isExclusiveBusy());
		assertTrue("after release another exclusive op may begin",
				mgr.beginExclusive("delete"));
		mgr.endExclusive();
	}

	private String journalFor(String walletId) throws Exception {
		return XmrSpendJournal.create(XmrSpendJournal.State.UNCERTAIN, walletId,
				"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
				java.util.Arrays.asList(
						"1111111111111111111111111111111111111111111111111111111111111111"),
				"direct:203.0.113.5:18081", 1L,
				java.util.Collections.emptyList()).serialize();
	}

	@Test
	public void spendQuarantineReflectsTheDurableJournal() throws Exception {
		assertFalse(mgr.isSpendQuarantined("A"));
		store.journals.put("A", journalFor("A"));
		assertTrue("a present journal quarantines", mgr.isSpendQuarantined("A"));
		store.journals.put("A", "corrupt-not-a-journal");
		assertTrue("a corrupt journal still quarantines",
				mgr.isSpendQuarantined("A"));
		store.journals.remove("A");
		assertFalse(mgr.isSpendQuarantined("A"));
	}

	@Test
	public void requireSpendAllowedThrowsWhenQuarantined() throws Exception {
		store.journals.put("A", journalFor("A"));
		try {
			mgr.requireSpendAllowed("A");
			fail("a quarantined wallet must not be allowed to spend");
		} catch (XmrError.XmrException e) {
			assertEquals(XmrError.SPEND_QUARANTINED, e.error);
		}
		store.journals.remove("A");
		mgr.requireSpendAllowed("A");
	}

	@Test
	public void wipingAllWalletFilesLeavesNoWalletFolderBehind()
			throws Exception {
		File live = new File(new File(tmpBase, "live"),
				XmrWalletManager.dirNameFor("A"));
		assertTrue(live.mkdirs());
		Files.write(new File(live, "w").toPath(), new byte[]{1, 2, 3});
		Files.write(new File(live, "w.keys").toPath(), new byte[]{4, 5});
		File other = new File(new File(tmpBase, "live"),
				XmrWalletManager.dirNameFor("B"));
		assertTrue(other.mkdirs());
		Files.write(new File(other, "w.background.keys").toPath(),
				new byte[]{6});
		File work = new File(tmpBase, "s-leftover");
		assertTrue(work.mkdirs());
		Files.write(new File(work, "w.keys").toPath(), new byte[]{7});
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("A", "pw".toCharArray());
		assertTrue(mgr.isSessionValid());
		assertTrue(mgr.wipeAllWalletFiles());
		assertFalse("the live wallet folder is gone",
				new File(tmpBase, "live").exists());
		assertFalse("the work folder is gone", work.exists());
		assertFalse("no session survives the wipe", mgr.isSessionValid());
		assertTrue("no wallet is listed after the wipe",
				mgr.getWallets().getValue().isEmpty());
	}

	@Test
	public void wipingAllWalletFilesWithNothingOnDiskSucceeds() {
		assertTrue(mgr.wipeAllWalletFiles());
	}

	@Test
	public void deleteIsBlockedWhileQuarantined() throws Exception {
		store.journals.put("A", journalFor("A"));
		mgr.deleteWallet("A", "pass".toCharArray());
		assertEquals(XmrError.SPEND_QUARANTINED, lastError());
		assertFalse("a quarantined wallet must not be deleted",
				store.deleted.contains("A"));
		assertTrue("the journal survives the blocked delete",
				store.journals.containsKey("A"));
	}

	@Test
	public void renameWhileQuarantinedTouchesNoSpendState() throws Exception {
		store.journals.put("A", journalFor("A"));
		int createdBefore = store.created.size();
		mgr.renameWallet("A", "newname", "pass".toCharArray());
		assertEquals("a rename is presentation-only and never re-creates the "
				+ "item, so a quarantine cannot be affected by it", createdBefore,
				store.created.size());
		assertFalse("a rename never deletes the item", store.deleted.contains("A"));
	}

	@Test
	public void renameUpdatesOnlyPresentationMetadataAndKeepsTheId() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		int createdBefore = store.created.size();
		mgr.renameWallet("A", "renamed", "pass".toCharArray());
		assertEquals("a rename must not re-create the wallet item (the id and "
				+ "the sealed seed are unchanged)", createdBefore,
				store.created.size());
		assertFalse("a rename must not delete the old item",
				store.deleted.contains("A"));
	}

	private static final String JOURNAL_TXID =
			"1111111111111111111111111111111111111111111111111111111111111111";

	@Test
	public void reconcileClearsQuarantineOnPositiveEvidence() throws Exception {
		store.journals.put("A", journalFor("A"));
		assertTrue(mgr.isSpendQuarantined("A"));
		XmrSpendReconciler.Outcome o = mgr.reconcileSpendJournal("A",
				new java.util.HashSet<>(
						java.util.Collections.singletonList(JOURNAL_TXID)));
		assertEquals(XmrSpendReconciler.Outcome.RESOLVED, o);
		assertFalse("a resolved journal is cleared",
				mgr.isSpendQuarantined("A"));
	}

	@Test
	public void reconcileKeepsQuarantineWithoutPositiveEvidence()
			throws Exception {
		store.journals.put("A", journalFor("A"));
		XmrSpendReconciler.Outcome o = mgr.reconcileSpendJournal("A",
				new java.util.HashSet<>());
		assertEquals(XmrSpendReconciler.Outcome.REMAIN_QUARANTINED, o);
		assertTrue("without positive evidence the wallet stays quarantined",
				mgr.isSpendQuarantined("A"));
	}

	@Test
	public void reconcileNeverClearsACorruptJournal() throws Exception {
		store.journals.put("A", "corrupt-not-a-journal");
		XmrSpendReconciler.Outcome o = mgr.reconcileSpendJournal("A",
				new java.util.HashSet<>(
						java.util.Collections.singletonList(JOURNAL_TXID)));
		assertEquals(XmrSpendReconciler.Outcome.REMAIN_QUARANTINED, o);
		assertTrue("a corrupt journal is never auto-cleared",
				mgr.isSpendQuarantined("A"));
	}

	@Test
	public void prepareSendIsBlockedByQuarantine() throws Exception {
		store.journals.put("A", journalFor("A"));
		mgr.prepareSend("A", "A", "addr", 1000, 0, "pw".toCharArray());
		XmrSendUiState st = mgr.getSendState().getValue();
		assertNotNull(st);
		assertEquals(XmrSendUiState.Kind.QUARANTINED, st.kind);
	}

	@Test
	public void prepareSendWithoutAnOpenSessionFailsClosed() {
		mgr.prepareSend("A", "A", "addr", 1000, 0, "pw".toCharArray());
		XmrSendUiState st = mgr.getSendState().getValue();
		assertNotNull(st);
		assertEquals(XmrSendUiState.Kind.FAILED, st.kind);
		assertEquals(XmrError.SESSION_INVALIDATED, st.error);
	}

	@Test
	public void managerExposesNoRelayOrJournalClearToUi() {
		for (java.lang.reflect.Method m : XmrWalletManager.class.getMethods()) {
			String n = m.getName().toLowerCase();
			assertFalse("no UI-reachable relay: " + m.getName(),
					n.equals("commit") || n.contains("ncommit"));
			assertFalse("no UI-reachable journal clear: " + m.getName(),
					n.contains("removespendjournal")
							|| (n.contains("clear") && n.contains("journal")));
		}
	}

	@Test
	public void sendGuardReflectsSessionState() {
		XmrSendGate.SendGuard g = mgr.sendGuard();
		assertFalse("no valid session before open", g.sessionValid());
		assertTrue("no wallet id before open", g.currentWalletId() == null);
		assertEquals("epoch is -1 with no valid session", -1, g.sessionEpoch());
		assertEquals("lock generation tracks the vault", 5, g.lockGeneration());
	}

	private static final String NODE =
			"2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:18089";
	private static final String DEST =
			"42ey1afDFnn4886T7196doS9GPMzexD9gXpsZJDwVjeRVdFCSoHnv7KPbBeGpzJBzHRCAs9UxqeoyFQMYbqSWYTfJJQAWDm";

	private static final long AWAIT_MS = 30_000;

	private static void awaitTrue(java.util.function.BooleanSupplier c,
			long timeoutMs) throws InterruptedException {
		long deadline = System.currentTimeMillis() + timeoutMs;
		while (!c.getAsBoolean()) {
			if (System.currentTimeMillis() > deadline) {
				fail("condition not met within " + timeoutMs + " ms");
			}
			Thread.sleep(20);
		}
	}

	@Test(timeout = 90_000)
	public void syncAndRelaySessionsCarryDistinctIsolationCredentials()
			throws Exception {
		java.util.concurrent.ExecutorService session =
				java.util.concurrent.Executors.newSingleThreadExecutor();
		XmrWalletManager m = new XmrWalletManager(tmpBase, vault, store,
				engine, Runnable::run, session);
		try {
			m.createWallet("w", "pass".toCharArray());
			Event<String> reveal = m.getSeedReveal().getValue();
			String id = reveal == null ? null : reveal.getIfNotHandled();
			assertNotNull(id);
			m.setTorSocksPort(9050);
			m.setSyncNodes(java.util.Collections.singletonList(
					XmrNode.parse(NODE, XmrNode.Source.VETTED, false)));
			m.openWalletForView(id);
			awaitTrue(m::isSessionValid, AWAIT_MS);
			FakeMoneroEngine.FakeSession view = engine.lastBackgroundOpened;
			assertNotNull(view);
			awaitTrue(() -> view.lastProxy != null, AWAIT_MS);
			assertEquals(XmrTorIsolation.syncProxy(9050, id), view.lastProxy);

			m.prepareSend(id, "w", DEST, 1000, 0, "pass".toCharArray());
			awaitTrue(() -> engine.lastSpendOpened != null
					&& engine.lastSpendOpened.lastProxy != null, AWAIT_MS);
			FakeMoneroEngine.FakeSession spend = engine.lastSpendOpened;
			assertEquals(XmrTorIsolation.relayProxy(9050, id), spend.lastProxy);
			assertFalse("relay and sync credentials must differ",
					spend.lastProxy.equals(view.lastProxy));
		} finally {
			m.closeSession();
			session.shutdownNow();
		}
	}

	private static final String T1 =
			"1111111111111111111111111111111111111111111111111111111111111111";

	private final class Live implements AutoCloseable {
		final java.util.concurrent.ExecutorService session =
				java.util.concurrent.Executors.newSingleThreadExecutor();
		final XmrWalletManager m;
		final java.util.concurrent.atomic.AtomicLong clock =
				new java.util.concurrent.atomic.AtomicLong(1_000_000L);
		String id;

		Live() {
			m = new XmrWalletManager(tmpBase, vault, store, engine,
					Runnable::run, session);
			m.setSendClock(clock::get);
		}

		void createSyncable() {
			m.createWallet("w", "pass".toCharArray());
			Event<String> reveal = m.getSeedReveal().getValue();
			id = reveal == null ? null : reveal.getIfNotHandled();
			assertNotNull(id);
			m.setTorSocksPort(9050);
			m.setSyncNodes(java.util.Collections.singletonList(
					XmrNode.parse(NODE, XmrNode.Source.VETTED, false)));
		}

		void openView() throws Exception {
			createSyncable();
			m.openWalletForView(id);
			awaitTrue(m::isSessionValid, AWAIT_MS);
		}

		FakeMoneroEngine.FakePrepared stagePrepared() {
			FakeMoneroEngine.FakePrepared p = new FakeMoneroEngine.FakePrepared();
			p.ids.add(T1);
			p.count = 1;
			p.amount = 1_000_000_000_000L;
			p.fee = 30_000_000L;
			p.dust = 0;
			p.change = 500_000_000L;
			engine.preparedForNewSessions = p;
			return p;
		}

		FakeMoneroEngine.FakePrepared reachReview() throws Exception {
			openView();
			FakeMoneroEngine.FakePrepared p = stagePrepared();
			m.prepareSend(id, "w", DEST, p.amount, 0, "pass".toCharArray());
			awaitTrue(() -> kind() == XmrSendUiState.Kind.REVIEW, AWAIT_MS);
			return p;
		}

		@Nullable
		XmrSendUiState.Kind kind() {
			XmrSendUiState st = m.getSendState().getValue();
			return st == null ? null : st.kind;
		}

		@Override
		public void close() {
			m.closeSession();
			session.shutdownNow();
		}
	}

	@Test(timeout = 90_000)
	public void aSendRequestedAsTheSessionOpensWaitsForTheSyncNode()
			throws Exception {
		try (Live live = new Live()) {
			live.createSyncable();
			java.util.concurrent.CountDownLatch opening =
					new java.util.concurrent.CountDownLatch(1);
			java.util.concurrent.CountDownLatch resume =
					new java.util.concurrent.CountDownLatch(1);
			engine.onBackgroundHistory = () -> {
				opening.countDown();
				try {
					resume.await(AWAIT_MS,
							java.util.concurrent.TimeUnit.MILLISECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			};
			live.m.openWalletForView(live.id);
			assertTrue(opening.await(AWAIT_MS,
					java.util.concurrent.TimeUnit.MILLISECONDS));
			assertTrue("the session is published while it is still opening",
					live.m.isSessionValid());
			FakeMoneroEngine.FakePrepared p = live.stagePrepared();
			live.m.prepareSend(live.id, "w", DEST, p.amount, 0,
					"pass".toCharArray());
			resume.countDown();
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.REVIEW
					|| live.kind() == XmrSendUiState.Kind.FAILED, AWAIT_MS);
			assertEquals("a send made the moment the wallet opened waits for "
					+ "the sync node instead of failing",
					XmrSendUiState.Kind.REVIEW, live.kind());
			assertEquals(XmrTorIsolation.relayProxy(9050, live.id),
					engine.lastSpendOpened.lastProxy);
		}
	}

	@Test(timeout = 90_000)
	public void orphanedReviewIsReleasedByTheWatchdog() throws Exception {
		try (Live live = new Live()) {
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			assertTrue("review holds the exclusive slot", live.m.isExclusiveBusy());
			assertNotNull(engine.lastSpendOpened);
			assertFalse("spend session stays open at review",
					engine.lastSpendOpened.closed);

			live.m.expireStaleSendFlow();
			assertTrue("the watchdog must not fire before the TTL",
					live.m.isExclusiveBusy());

			live.clock.addAndGet(XmrWalletManager.SPEND_SESSION_TTL_MS);
			live.m.expireStaleSendFlow();
			awaitTrue(() -> !live.m.isExclusiveBusy(), AWAIT_MS);
			awaitTrue(() -> engine.lastSpendOpened.closed, AWAIT_MS);
			assertTrue("the signed transaction is freed", p.disposed);
			assertEquals(XmrSendUiState.Kind.CANCELLED, live.kind());

			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.FAILED, AWAIT_MS);
			assertEquals("a cancelled flow never relays", 0, p.commits);
			awaitTrue(() -> Boolean.FALSE.equals(live.m.getBusy().getValue()),
					AWAIT_MS);
		}
	}

	@Test(timeout = 90_000)
	public void orphanedReviewBlocksOtherWalletsUntilReleased() throws Exception {
		try (Live live = new Live()) {
			live.reachReview();
			live.m.openWalletForView("A");
			awaitTrue(() -> {
				Event<XmrError> e = live.m.getError().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			Event<XmrError> busy = live.m.getError().getValue();
			assertNotNull(busy);
			assertEquals(XmrError.BUSY, busy.getIfNotHandled());
			live.clock.addAndGet(XmrWalletManager.SPEND_SESSION_TTL_MS);
			live.m.expireStaleSendFlow();
			awaitTrue(() -> !live.m.isExclusiveBusy(), AWAIT_MS);
		}
	}

	@Test(timeout = 90_000)
	public void explicitCloseTearsDownAnActiveReview() throws Exception {
		Live live = new Live();
		try {
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			live.m.closeSession();
			awaitTrue(() -> !live.m.isExclusiveBusy(), AWAIT_MS);
			awaitTrue(() -> engine.lastSpendOpened.closed, AWAIT_MS);
			assertTrue(p.disposed);
		} finally {
			live.session.shutdownNow();
		}
	}

	@Test(timeout = 90_000)
	public void vaultLockDestroysSpendCapabilityDuringReview() throws Exception {
		try (Live live = new Live()) {
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			vault.fireLock();
			awaitTrue(() -> !live.m.isExclusiveBusy(), AWAIT_MS);
			awaitTrue(() -> engine.lastSpendOpened.closed, AWAIT_MS);
			assertTrue("lock frees the signed transaction", p.disposed);
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.FAILED, AWAIT_MS);
			assertEquals("no relay after lock", 0, p.commits);
		}
	}

	@Test(timeout = 90_000)
	public void uncertainRelayKeepsTheReservationAcrossRestart()
			throws Exception {
		String id;
		try (Live live = new Live()) {
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			p.commitResult = false;
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.RELAY_UNCERTAIN,
					AWAIT_MS);
			assertEquals("relayed exactly once", 1, p.commits);
			id = live.id;
			List<XmrPendingSend> pending = live.m.pendingSendsFor(id);
			assertEquals(1, pending.size());
			XmrPendingSend r = pending.get(0);
			assertEquals(XmrPendingSend.ReservationState.RELAY_UNCERTAIN,
					r.reservationState());
			assertFalse("never converged on the uncertain path", r.converged);
			assertEquals("the consumed inputs stay reserved",
					p.amount + p.fee + p.change, r.reservationDebit());
			assertTrue("the journal quarantines the wallet",
					live.m.isSpendQuarantined(id));
		}
		XmrWalletManager restarted = new XmrWalletManager(tmpBase, vault, store,
				engine, Runnable::run);
		List<XmrPendingSend> after = restarted.pendingSendsFor(id);
		assertEquals(1, after.size());
		assertEquals(XmrPendingSend.ReservationState.RELAY_UNCERTAIN,
				after.get(0).reservationState());
		assertTrue(after.get(0).reservationDebit() > 0);
		assertTrue(restarted.isSpendQuarantined(id));
	}

	@Test(timeout = 90_000)
	public void acceptedRelayConvergesAndReleasesTheReservation()
			throws Exception {
		try (Live live = new Live()) {
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.SUCCESS, AWAIT_MS);
			assertEquals(1, p.commits);
			List<XmrPendingSend> pending = live.m.pendingSendsFor(live.id);
			assertEquals(1, pending.size());
			assertEquals(XmrPendingSend.ReservationState.CONVERGED,
					pending.get(0).reservationState());
			assertEquals(0, pending.get(0).reservationDebit());
		}
	}

	private static final long MINED = 2_500_000L;
	private static final long DAY_MS = 24L * 60 * 60 * 1000;

	@Test(timeout = 90_000)
	public void laterSendConvergesAnObservedSpendAndRebuildsTheView()
			throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_IN_POOL};
			live.m.refreshNow();
			awaitTrue(() -> !live.m.isSpendQuarantined(live.id), AWAIT_MS);
			assertEquals(XmrPendingSend.ReservationState.RELAY_UNCERTAIN,
					live.m.pendingSendsFor(live.id).get(0).reservationState());
			assertTrue(live.m.pendingSendsFor(live.id).get(0)
					.reservationDebit() > 0);
			FakeMoneroEngine.FakeSession firstView = engine.lastBackgroundOpened;
			assertNotNull(firstView);

			engine.spendOutgoingForNewSessions = java.util.Collections
					.singletonList(XmrTxInfo.parse(T1 + ",1,1000000000000,"
							+ "30000000,3750000,1700000500,6,0,0,0"));
			FakeMoneroEngine.FakePrepared p2 = new FakeMoneroEngine.FakePrepared();
			p2.ids.add("2222222222222222222222222222222222222222222222222222222222222222");
			p2.count = 1;
			p2.amount = 1_000_000L;
			p2.fee = 30_000_000L;
			p2.change = 0;
			engine.preparedForNewSessions = p2;
			live.m.prepareSend(live.id, "w", DEST, p2.amount, 0,
					"pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.REVIEW, AWAIT_MS);
			assertEquals("the spend wallet's report converges the send",
					XmrPendingSend.ReservationState.CONVERGED,
					live.m.pendingSendsFor(live.id).get(0).reservationState());
			assertEquals(0, live.m.pendingSendsFor(live.id).get(0)
					.reservationDebit());
			FakeMoneroEngine.FakeSession spend = engine.lastSpendOpened;
			assertNotNull(spend);
			int storesBefore = spend.storeCalls;

			live.m.cancelSend();
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.CANCELLED,
					AWAIT_MS);
			awaitTrue(() -> engine.lastBackgroundOpened != firstView, AWAIT_MS);
			assertTrue("the spend state was written to the cache",
					spend.storeCalls > storesBefore);
			assertTrue("the old view is closed", firstView.closed);
			awaitTrue(live.m::isSessionValid, AWAIT_MS);
			assertFalse("the rebuilt view is live",
					engine.lastBackgroundOpened.closed);
			assertFalse(live.m.isExclusiveBusy());
			assertTrue(p2.disposed);
		}
	}

	@Test(timeout = 90_000)
	public void clockAheadRestoreHeightIsCappedByTheFirstDaemonHeight()
			throws Exception {
		long daemon = XmrBirthday.latestCheckpointHeight() + 2_100L;
		long cap = daemon - XmrBirthday.BASE_MARGIN_BLOCKS;
		engine.daemonHeightForNewSessions = daemon;
		try (Live live = new Live()) {
			live.openView();
			assertTrue("the clock estimate is far above the fake tip",
					XmrBirthday.estimateHeight(System.currentTimeMillis())
							> daemon);
			FakeMoneroEngine.FakeSession view = engine.lastBackgroundOpened;
			assertNotNull(view);
			awaitTrue(() -> view.rescanCalls.get() > 0, AWAIT_MS);
			assertEquals(cap, view.refreshFromHeight);
			assertTrue(view.refreshLog.contains("rescan@" + cap));
			org.json.JSONObject w = new org.json.JSONObject(store.settings)
					.getJSONObject("xmr").getJSONObject(live.id);
			assertEquals(cap, w.getLong("h"));
			assertFalse("the clock marker is consumed", w.has("hEst"));
			Thread.sleep(700);
			assertEquals("the correction runs once", 1, view.rescanCalls.get());
		}
	}

	@Test(timeout = 90_000)
	public void anImplausiblyLowDaemonHeightNeverLowersTheRestoreHeight()
			throws Exception {
		engine.daemonHeightForNewSessions = 2_000L;
		try (Live live = new Live()) {
			live.openView();
			FakeMoneroEngine.FakeSession view = engine.lastBackgroundOpened;
			assertNotNull(view);
			long before = new org.json.JSONObject(store.settings)
					.getJSONObject("xmr").getJSONObject(live.id).getLong("h");
			Thread.sleep(700);
			assertEquals("no rescan", 0, view.rescanCalls.get());
			org.json.JSONObject w = new org.json.JSONObject(store.settings)
					.getJSONObject("xmr").getJSONObject(live.id);
			assertEquals("the persisted height is untouched", before,
					w.getLong("h"));
			assertTrue("the marker waits for a plausible node",
					w.optBoolean("hEst", false));
		}
	}

	@Test(timeout = 90_000)
	public void aStaleUncertainReservationIsReleasedAfterTheDaemonForgetsIt()
			throws Exception {
		try (Live live = new Live()) {
			java.util.concurrent.atomic.AtomicLong wall =
					new java.util.concurrent.atomic.AtomicLong(
							System.currentTimeMillis());
			live.m.setWallClock(wall::get);
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_IN_POOL};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			awaitTrue(() -> !live.m.isSpendQuarantined(live.id), AWAIT_MS);
			assertEquals(XmrPendingSend.ReservationState.RELAY_UNCERTAIN,
					live.m.pendingSendsFor(live.id).get(0).reservationState());

			live.m.releaseUnresolvedSend(live.id, "pass".toCharArray());
			awaitTrue(() -> {
				Event<XmrError> e = live.m.getError().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			assertEquals("still in the pool: not releasable",
					XmrError.RELAY_UNRESOLVED,
					live.m.getError().getValue().getIfNotHandled());
			assertEquals(1, live.m.pendingSendsFor(live.id).size());

			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			live.m.releaseUnresolvedSend(live.id, "pass".toCharArray());
			awaitTrue(() -> {
				Event<XmrError> e = live.m.getError().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			assertEquals("missed but not expired: not releasable",
					XmrError.RELAY_UNRESOLVED,
					live.m.getError().getValue().getIfNotHandled());
			assertEquals(1, live.m.pendingSendsFor(live.id).size());

			wall.set(System.currentTimeMillis() + 3 * DAY_MS + 1000);
			live.m.releaseUnresolvedSend(live.id, "pass".toCharArray());
			awaitTrue(() -> live.m.pendingSendsFor(live.id).isEmpty(), AWAIT_MS);
			assertEquals(live.id, live.m.getSpendReleased().getValue()
					.getIfNotHandled());
		}
	}

	@Test(timeout = 90_000)
	public void aSpendWalletAtGenesisIsRefused() throws Exception {
		try (Live live = new Live()) {
			live.openView();
			engine.spendBlockchainHeightForNewSessions = 0;
			FakeMoneroEngine.FakePrepared p = new FakeMoneroEngine.FakePrepared();
			p.ids.add(T1);
			p.count = 1;
			p.amount = 1_000_000L;
			engine.preparedForNewSessions = p;
			live.m.prepareSend(live.id, "w", DEST, p.amount, 0,
					"pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.FAILED, AWAIT_MS);
			assertEquals(XmrError.SPEND_CACHE_INCOMPLETE,
					live.m.getSendState().getValue().error);
			assertTrue(engine.lastSpendOpened.closed);
			assertFalse("the spend wallet was never initialised",
					engine.lastSpendOpened.refreshLog.contains("init"));
			assertFalse(live.m.isExclusiveBusy());
		}
	}

	@Test(timeout = 90_000)
	public void theSpendSessionIsMarkedRecoveringBeforeInit() throws Exception {
		try (Live live = new Live()) {
			live.reachReview();
			FakeMoneroEngine.FakeSession spend = engine.lastSpendOpened;
			assertNotNull(spend);
			int marker = spend.refreshLog.indexOf("recovering");
			int init = spend.refreshLog.indexOf("init");
			assertTrue("marker set: " + spend.refreshLog, marker >= 0);
			assertTrue("before init: " + spend.refreshLog,
					init < 0 || marker < init);
		}
	}

	@Test(timeout = 90_000)
	public void theWatchdogSurvivesAWrongPasswordAndABusyFlow()
			throws Exception {
		try (Live live = new Live()) {
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			live.clock.addAndGet(XmrWalletManager.SPEND_SESSION_TTL_MS);
			store.throwOnLoad = new javax.crypto.AEADBadTagException("bad");
			try {
				live.m.confirmSend("wrong".toCharArray());
				awaitTrue(() -> {
					Event<XmrError> e = live.m.getError().getValue();
					return e != null && !e.isHandled();
				}, AWAIT_MS);
				assertEquals(XmrError.WRONG_PASSWORD,
						live.m.getError().getValue().getIfNotHandled());
				awaitTrue(() -> live.kind() == XmrSendUiState.Kind.REVIEW,
						AWAIT_MS);
			} finally {
				store.throwOnLoad = null;
			}
			assertFalse(live.m.expireStaleSendFlow());
			assertTrue("re-armed at the wrong password, not expired yet",
					live.m.isExclusiveBusy());
			assertEquals(0, p.commits);

			java.util.concurrent.CountDownLatch hold =
					new java.util.concurrent.CountDownLatch(1);
			store.holdLoad = hold;
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.AUTHENTICATING,
					AWAIT_MS);
			live.clock.addAndGet(XmrWalletManager.SPEND_SESSION_TTL_MS);
			assertTrue("a busy flow schedules a follow-up",
					live.m.expireStaleSendFlow());
			assertTrue(live.m.isExclusiveBusy());
			store.holdLoad = null;
			hold.countDown();
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.SUCCESS, AWAIT_MS);
			assertEquals(1, p.commits);
			assertFalse(live.m.expireStaleSendFlow());
		}
	}

	@Test(timeout = 90_000)
	public void aStoreThatMissedTheBackgroundCacheDoesNotConverge()
			throws Exception {
		try (Live live = new Live()) {
			engine.storeSkipsBackgroundCache = true;
			try {
				FakeMoneroEngine.FakePrepared p = live.reachReview();
				live.m.confirmSend("pass".toCharArray());
				awaitTrue(() -> live.kind() == XmrSendUiState.Kind.SUCCESS,
						AWAIT_MS);
				assertEquals(1, p.commits);
				List<XmrPendingSend> pending = live.m.pendingSendsFor(live.id);
				assertEquals(1, pending.size());
				assertFalse("not converged on the store's word alone",
						pending.get(0).converged);
				assertTrue(pending.get(0).reservationDebit() > 0);
			} finally {
				engine.storeSkipsBackgroundCache = false;
			}
		}
	}

	@Test(timeout = 90_000)
	public void aFailedPersistingCloseIsReported() throws Exception {
		try (Live live = new Live()) {
			live.openView();
			FakeMoneroEngine.FakeSession view = engine.lastBackgroundOpened;
			assertNotNull(view);
			view.persistFails = true;
			live.m.closeSession();
			awaitTrue(() -> {
				Event<XmrError> e = live.m.getError().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			assertEquals(XmrError.STORAGE_COMMIT_FAILED,
					live.m.getError().getValue().getIfNotHandled());
			assertTrue("the refresh loop was paused before the close",
					view.refreshLog.contains("pause"));
		}
	}

	@Test(timeout = 90_000)
	public void importedRestoreHeightIsNeverCappedByTheDaemon()
			throws Exception {
		engine.daemonHeightForNewSessions = 1_000_000L;
		try (Live live = new Live()) {
			live.m.importWallet("w", FakeMoneroEngine.FAKE_SEED.toCharArray(),
					3_000_000L, "pass".toCharArray());
			String id = null;
			for (com.professor.zerion.android.vault.wallet.WalletRecord r
					: store.records) {
				if (r.id.startsWith("id-")) id = r.id;
			}
			assertNotNull(id);
			openExisting(live, id);
			awaitTrue(() -> live.m.getSyncStatus().getValue() != null
					&& live.m.getSyncStatus().getValue().daemonHeight
					== 1_000_000L, AWAIT_MS);
			Thread.sleep(700);
			FakeMoneroEngine.FakeSession view = engine.lastBackgroundOpened;
			assertNotNull(view);
			assertEquals(0, view.rescanCalls.get());
			org.json.JSONObject w = new org.json.JSONObject(store.settings)
					.getJSONObject("xmr").getJSONObject(id);
			assertEquals(3_000_000L, w.getLong("h"));
		}
	}

	private void openExisting(Live live, String id) throws Exception {
		live.id = id;
		live.m.setTorSocksPort(9050);
		live.m.setSyncNodes(java.util.Collections.singletonList(
				XmrNode.parse(NODE, XmrNode.Source.VETTED, false)));
		live.m.openWalletForView(id);
		awaitTrue(live.m::isSessionValid, AWAIT_MS);
	}

	private FakeMoneroEngine.FakePrepared relay(Live live, boolean accepted,
			XmrSendUiState.Kind expected) throws Exception {
		FakeMoneroEngine.FakePrepared p = live.reachReview();
		p.commitResult = accepted;
		live.m.confirmSend("pass".toCharArray());
		awaitTrue(() -> live.kind() == expected, AWAIT_MS);
		return p;
	}

	@Test(timeout = 90_000)
	public void relaySuccessResolvesTheJournalFromTheDaemon() throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {MINED};
			relay(live, true, XmrSendUiState.Kind.SUCCESS);
			assertFalse("positive daemon evidence clears the journal",
					live.m.isSpendQuarantined(live.id));
		}
	}

	@Test(timeout = 90_000)
	public void daemonRejectionStaysUncertainAndIsNeverAutoReleased()
			throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			assertTrue(live.m.isSpendQuarantined(live.id));
			for (int i = 0; i < 3; i++) {
				live.m.refreshNow();
				Thread.sleep(300);
			}
			assertTrue("MISSED answers never resolve anything",
					live.m.isSpendQuarantined(live.id));
			assertEquals(XmrPendingSend.ReservationState.RELAY_UNCERTAIN,
					live.m.pendingSendsFor(live.id).get(0).reservationState());
		}
	}

	@Test(timeout = 90_000)
	public void timeoutAfterSubmissionResolvesWhenTheDaemonSeesIt()
			throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			assertTrue(live.m.isSpendQuarantined(live.id));
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_IN_POOL};
			live.m.refreshNow();
			awaitTrue(() -> !live.m.isSpendQuarantined(live.id), AWAIT_MS);
			assertEquals("the reservation outlives the quarantine",
					XmrPendingSend.ReservationState.RELAY_UNCERTAIN,
					live.m.pendingSendsFor(live.id).get(0).reservationState());
		}
	}

	@Test(timeout = 90_000)
	public void connectionLossBeforeSubmissionLeavesNoJournal()
			throws Exception {
		try (Live live = new Live()) {
			live.openView();
			engine.failSpendInit = true;
			try {
				live.m.prepareSend(live.id, "w", DEST, 1000, 0,
						"pass".toCharArray());
				awaitTrue(() -> live.kind() == XmrSendUiState.Kind.FAILED,
						AWAIT_MS);
			} finally {
				engine.failSpendInit = false;
			}
			assertFalse(live.m.isSpendQuarantined(live.id));
			assertTrue(live.m.pendingSendsFor(live.id).isEmpty());
		}
	}

	@Test(timeout = 90_000)
	public void connectionLossAfterPossibleSubmissionIsUncertain()
			throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			p.commitThrows = true;
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.RELAY_UNCERTAIN,
					AWAIT_MS);
			assertTrue(live.m.isSpendQuarantined(live.id));
			assertEquals(1, live.m.pendingSendsFor(live.id).size());
		}
	}

	@Test(timeout = 90_000)
	public void restartWhileUncertainReconcilesOnOpen() throws Exception {
		String id;
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			id = live.id;
		}
		assertTrue(new XmrWalletManager(tmpBase, vault, store, engine,
				Runnable::run).isSpendQuarantined(id));
		engine.lookupCodes = new long[] {MINED};
		try (Live again = new Live()) {
			openExisting(again, id);
			awaitTrue(() -> !again.m.isSpendQuarantined(id), AWAIT_MS);
		}
	}

	@Test(timeout = 90_000)
	public void nodeSwitchWhileUncertainStillReconciles() throws Exception {
		String id;
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			id = live.id;
		}
		engine.lookupCodes = new long[] {MINED};
		try (Live again = new Live()) {
			again.id = id;
			again.m.setTorSocksPort(9050);
			again.m.setSyncNodes(java.util.Collections.singletonList(
					XmrNode.parse("4iv75ceaj2xjqne6d5d35xxk7lkcj6zdtpsbp7sq6sobp44b7txqrcid.onion:18089",
							XmrNode.Source.VETTED, false)));
			again.m.openWalletForView(id);
			awaitTrue(again.m::isSessionValid, AWAIT_MS);
			awaitTrue(() -> !again.m.isSpendQuarantined(id), AWAIT_MS);
		}
	}

	@Test(timeout = 90_000)
	public void transactionNeverAppearsIsReleasableOnlyAfterExpiry()
			throws Exception {
		try (Live live = new Live()) {
			java.util.concurrent.atomic.AtomicLong wall =
					new java.util.concurrent.atomic.AtomicLong(
							System.currentTimeMillis());
			live.m.setWallClock(wall::get);
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);

			live.m.releaseUnresolvedSend(live.id, "pass".toCharArray());
			awaitTrue(() -> {
				Event<XmrError> e = live.m.getError().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			assertEquals(XmrError.RELAY_UNRESOLVED,
					live.m.getError().getValue().getIfNotHandled());
			assertTrue("too early: still quarantined",
					live.m.isSpendQuarantined(live.id));

			wall.set(System.currentTimeMillis() + 3 * DAY_MS + 1000);
			live.m.releaseUnresolvedSend(live.id, "pass".toCharArray());
			awaitTrue(() -> {
				Event<String> e = live.m.getSpendReleased().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			assertFalse(live.m.isSpendQuarantined(live.id));
			assertTrue("release drops the reservation",
					live.m.pendingSendsFor(live.id).isEmpty());
		}
	}

	@Test(timeout = 90_000)
	public void anUncertainSendIsDatedAndExpiredByTheSameWallClock()
			throws Exception {
		try (Live live = new Live()) {
			long sentAt = 1_000_000_000_000L;
			java.util.concurrent.atomic.AtomicLong wall =
					new java.util.concurrent.atomic.AtomicLong(sentAt);
			live.m.setWallClock(wall::get);
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			assertEquals(sentAt,
					live.m.pendingSendsFor(live.id).get(0).createdAtMs);
			XmrSpendJournalStore.Status st =
					live.m.spendJournalStatus(live.id);
			assertNotNull(st.journal);
			assertEquals(sentAt, st.journal.createdAtMs());

			wall.set(sentAt + 3 * DAY_MS - 1000);
			live.m.releaseUnresolvedSend(live.id, "pass".toCharArray());
			awaitTrue(() -> {
				Event<XmrError> e = live.m.getError().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			assertEquals(XmrError.RELAY_UNRESOLVED,
					live.m.getError().getValue().getIfNotHandled());
			assertTrue(live.m.isSpendQuarantined(live.id));

			wall.set(sentAt + 3 * DAY_MS + 1000);
			live.m.releaseUnresolvedSend(live.id, "pass".toCharArray());
			awaitTrue(() -> {
				Event<String> e = live.m.getSpendReleased().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			assertFalse(live.m.isSpendQuarantined(live.id));
			assertTrue(live.m.pendingSendsFor(live.id).isEmpty());
		}
	}

	@Test(timeout = 90_000)
	public void releaseIsRefusedWithoutAnAnsweringDaemon() throws Exception {
		try (Live live = new Live()) {
			java.util.concurrent.atomic.AtomicLong wall =
					new java.util.concurrent.atomic.AtomicLong(
							System.currentTimeMillis());
			live.m.setWallClock(wall::get);
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			wall.set(System.currentTimeMillis() + 3 * DAY_MS + 1000);
			engine.lookupCodes = null;
			live.m.releaseUnresolvedSend(live.id, "pass".toCharArray());
			awaitTrue(() -> {
				Event<XmrError> e = live.m.getError().getValue();
				return e != null && !e.isHandled();
			}, AWAIT_MS);
			assertEquals(XmrError.RELAY_UNRESOLVED,
					live.m.getError().getValue().getIfNotHandled());
			assertTrue(live.m.isSpendQuarantined(live.id));
		}
	}

	@Test(timeout = 90_000)
	public void releaseRequiresTheWalletPassword() throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			store.throwOnLoad = new javax.crypto.AEADBadTagException("bad");
			try {
				live.m.releaseUnresolvedSend(live.id, "wrong".toCharArray());
				awaitTrue(() -> {
					Event<XmrError> e = live.m.getError().getValue();
					return e != null && !e.isHandled();
				}, AWAIT_MS);
				assertEquals(XmrError.WRONG_PASSWORD,
						live.m.getError().getValue().getIfNotHandled());
			} finally {
				store.throwOnLoad = null;
			}
			assertTrue(live.m.isSpendQuarantined(live.id));
		}
	}

	@Test(timeout = 90_000)
	public void repeatedReconciliationIsIdempotent() throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			for (int i = 0; i < 5; i++) live.m.refreshNow();
			Thread.sleep(500);
			assertTrue(live.m.isSpendQuarantined(live.id));
			engine.lookupCodes = new long[] {MINED};
			for (int i = 0; i < 3; i++) live.m.refreshNow();
			awaitTrue(() -> !live.m.isSpendQuarantined(live.id), AWAIT_MS);
			for (int i = 0; i < 3; i++) live.m.refreshNow();
			Thread.sleep(300);
			assertFalse(live.m.isSpendQuarantined(live.id));
			Event<XmrError> e = live.m.getError().getValue();
			assertTrue("no error is raised by repeated reconciliation",
					e == null || e.isHandled());
		}
	}

	@Test
	public void deleteWhileQuarantinedRequiresAcknowledgement() throws Exception {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		store.journals.put("A", journalFor("A"));
		mgr.deleteWallet("A", "pass".toCharArray());
		assertEquals(XmrError.SPEND_QUARANTINED, lastError());
		assertFalse(store.deleted.contains("A"));
		mgr.deleteWallet("A", "pass".toCharArray(), true);
		assertTrue("acknowledged delete proceeds", store.deleted.contains("A"));
		assertFalse("the journal is removed with the wallet",
				store.journals.containsKey("A"));
	}

	private String openedForReceive() {
		mgr.createWallet("w", "pass".toCharArray());
		Event<String> reveal = mgr.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull(id);
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWalletForView(id);
		assertTrue(mgr.isSessionValid());
		return id;
	}

	@Nullable
	private XmrReceiveAddress shownAddress() {
		Event<XmrReceiveAddress> e = mgr.getReceiveAddress().getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	@Test
	public void receiveShowsTheNewestAddressUntilANewOneIsAsked()
			throws Exception {
		String id = openedForReceive();
		mgr.showReceiveAddress(id);
		XmrReceiveAddress first = shownAddress();
		assertNotNull(first);
		assertEquals("the first visit issues address #1", 1, first.index);

		mgr.showReceiveAddress(id);
		XmrReceiveAddress again = shownAddress();
		assertNotNull(again);
		assertEquals("opening Receive again does not issue a new address",
				1, again.index);
		assertEquals(first.address, again.address);
		assertEquals(1, new XmrSubaddressLedger(
				new XmrReceiveJsonStore(store, id)).issuedCount());

		mgr.newReceiveAddress(id);
		XmrReceiveAddress fresh = shownAddress();
		assertNotNull(fresh);
		assertEquals(2, fresh.index);
		assertFalse(fresh.address.equals(first.address));

		mgr.showReceiveAddress(id);
		XmrReceiveAddress shown = shownAddress();
		assertNotNull(shown);
		assertEquals("Receive now shows the newer address", 2, shown.index);
		assertEquals(fresh.address, shown.address);
	}

	@Test
	public void receiveLabelsAreKeptInTheWalletSettingsAndLeaveWithTheWallet()
			throws Exception {
		String id = openedForReceive();
		mgr.showReceiveAddress(id);
		mgr.setReceiveLabel(id, 1, "Ferry fund");
		String settings = store.readSettings();
		assertNotNull(settings);
		assertEquals("Ferry fund", new org.json.JSONObject(settings)
				.getJSONObject("xmr").getJSONObject(id).getJSONObject("recv")
				.getJSONObject("labels").getString("1"));
		mgr.showReceiveAddress(id);
		XmrReceiveAddress shown = shownAddress();
		assertNotNull(shown);
		assertEquals("Ferry fund", shown.label);

		mgr.deleteWallet(id, "pass".toCharArray());
		assertTrue(store.deleted.contains(id));
		String after = store.readSettings();
		assertTrue("the label goes with the wallet",
				after == null || !after.contains("Ferry fund"));
	}

	@Test(timeout = 90_000)
	public void sendingEverythingReviewsTheFittedAmountAndCommitsNothing()
			throws Exception {
		try (Live live = new Live()) {
			live.openView();
			long unlocked = 1_000_000_000_000L;
			long fee = 30_000_000L;
			engine.unlockedForNewSpendSessions = unlocked;
			engine.preparer = amount -> {
				FakeMoneroEngine.FakePrepared p =
						new FakeMoneroEngine.FakePrepared();
				if (amount + fee > unlocked) {
					p.status = 1;
					p.error = "not enough money to transfer";
					return p;
				}
				p.ids.add(T1);
				p.count = 1;
				p.amount = amount;
				p.fee = fee;
				p.change = unlocked - amount - fee;
				return p;
			};
			char[] pw = "pass".toCharArray();
			live.m.prepareSendAll(live.id, "w", DEST, unlocked, 0, pw);
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.REVIEW
					|| live.kind() == XmrSendUiState.Kind.FAILED, AWAIT_MS);
			XmrSendUiState st = live.m.getSendState().getValue();
			assertNotNull(st);
			assertEquals(XmrSendUiState.Kind.REVIEW, st.kind);
			XmrSendUiState.Review r = st.review();
			assertNotNull(r);
			assertEquals(unlocked - fee, r.amountAtomic);
			assertEquals(fee, r.networkFeeAtomic);
			assertEquals(unlocked, r.totalDebitAtomic);
			assertTrue("the password is wiped after the prepare", wiped(pw));

			List<MoneroEngine.Prepared> all =
					new ArrayList<>(engine.handedOut);
			assertTrue(all.size() >= 2);
			for (MoneroEngine.Prepared p : all) {
				assertEquals("nothing is committed before confirm", 0,
						((FakeMoneroEngine.FakePrepared) p).commits);
			}
			for (int i = 0; i < all.size() - 1; i++) {
				assertTrue("every trial transaction is disposed",
						all.get(i).isDisposed());
			}
			assertFalse("only the reviewed transaction is kept",
					all.get(all.size() - 1).isDisposed());

			live.m.cancelSend();
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.CANCELLED,
					AWAIT_MS);
			awaitTrue(() -> all.get(all.size() - 1).isDisposed(), AWAIT_MS);
			for (MoneroEngine.Prepared p : all) {
				assertEquals(0, ((FakeMoneroEngine.FakePrepared) p).commits);
			}
		}
	}

	@Test(timeout = 90_000)
	public void sendingEverythingThatCannotFitFailsAndFreesTheWallet()
			throws Exception {
		try (Live live = new Live()) {
			live.openView();
			engine.unlockedForNewSpendSessions = 150_000_000L;
			String message = "not enough money to transfer, available only"
					+ " 0.000150000000, sent amount 0.000050000000";
			engine.preparer = amount -> {
				FakeMoneroEngine.FakePrepared p =
						new FakeMoneroEngine.FakePrepared();
				p.status = 1;
				p.error = message;
				return p;
			};
			live.m.prepareSendAll(live.id, "w", DEST, 150_000_000L, 0,
					"pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.FAILED,
					AWAIT_MS);
			XmrSendUiState st = live.m.getSendState().getValue();
			assertNotNull(st);
			assertEquals(XmrError.SEND_ALL_NO_FIT, st.error);
			assertEquals(message, st.walletError);
			awaitTrue(() -> !live.m.isExclusiveBusy(), AWAIT_MS);
			awaitTrue(() -> engine.lastSpendOpened.closed, AWAIT_MS);
			assertFalse(engine.handedOut.isEmpty());
			for (MoneroEngine.Prepared p : engine.handedOut) {
				assertTrue(p.isDisposed());
				assertEquals(0, ((FakeMoneroEngine.FakePrepared) p).commits);
			}
		}
	}

	@Test(timeout = 90_000)
	public void sendingEverythingFindsAFeeAboveTheFirstGuess()
			throws Exception {
		try (Live live = new Live()) {
			live.openView();
			long unlocked = 1_000_000_000_000L;
			long fee = 3 * XmrMaxAmount.FIRST_FEE_ESTIMATE;
			engine.unlockedForNewSpendSessions = unlocked;
			engine.preparer = amount -> {
				FakeMoneroEngine.FakePrepared p =
						new FakeMoneroEngine.FakePrepared();
				if (amount + fee > unlocked) {
					p.status = 1;
					p.error = "not enough money to transfer";
					return p;
				}
				p.ids.add(T1);
				p.count = 1;
				p.amount = amount;
				p.fee = fee;
				p.change = unlocked - amount - fee;
				return p;
			};
			live.m.prepareSendAll(live.id, "w", DEST, unlocked, 0,
					"pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.REVIEW
					|| live.kind() == XmrSendUiState.Kind.FAILED, AWAIT_MS);
			XmrSendUiState st = live.m.getSendState().getValue();
			assertNotNull(st);
			assertEquals(XmrSendUiState.Kind.REVIEW, st.kind);
			XmrSendUiState.Review r = st.review();
			assertNotNull(r);
			assertEquals(unlocked - fee, r.amountAtomic);
			assertEquals(unlocked, r.totalDebitAtomic);
			assertEquals("the first round was too big",
					unlocked - XmrMaxAmount.FIRST_FEE_ESTIMATE,
					(long) engine.preparedAmounts.get(0));
			for (MoneroEngine.Prepared p : engine.handedOut) {
				assertEquals(0, ((FakeMoneroEngine.FakePrepared) p).commits);
			}
		}
	}

	@Test(timeout = 90_000)
	public void aLockWhileSendingEverythingStopsTheRounds() throws Exception {
		try (Live live = new Live()) {
			live.openView();
			long unlocked = 1_000_000_000_000L;
			engine.unlockedForNewSpendSessions = unlocked;
			java.util.concurrent.atomic.AtomicInteger built =
					new java.util.concurrent.atomic.AtomicInteger();
			engine.preparer = amount -> {
				if (built.incrementAndGet() == 1) vault.fireLock();
				FakeMoneroEngine.FakePrepared p =
						new FakeMoneroEngine.FakePrepared();
				p.status = 1;
				p.error = "not enough money to transfer";
				return p;
			};
			live.m.prepareSendAll(live.id, "w", DEST, unlocked, 0,
					"pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.FAILED,
					AWAIT_MS);
			XmrSendUiState st = live.m.getSendState().getValue();
			assertNotNull(st);
			assertEquals(XmrError.SESSION_INVALIDATED, st.error);
			assertEquals("no build runs after the lock", 1, built.get());
			awaitTrue(() -> !live.m.isExclusiveBusy(), AWAIT_MS);
			awaitTrue(() -> engine.lastSpendOpened.closed, AWAIT_MS);
			for (MoneroEngine.Prepared p : engine.handedOut) {
				assertTrue(p.isDisposed());
				assertEquals(0, ((FakeMoneroEngine.FakePrepared) p).commits);
			}
		}
	}

	@Test
	public void aSavedReceiveLabelIsConfirmedOnlyWhenStored()
			throws Exception {
		String id = openedForReceive();
		mgr.showReceiveAddress(id);
		List<Boolean> results = new ArrayList<>();
		mgr.saveReceiveLabel(id, 1, "Ferry fund", results::add);
		assertEquals(java.util.Collections.singletonList(true), results);
		assertNull(lastError());

		store.failSettingsWrite = true;
		try {
			mgr.saveReceiveLabel(id, 1, "Boat", results::add);
		} finally {
			store.failSettingsWrite = false;
		}
		assertEquals(java.util.Arrays.asList(true, false), results);
		assertEquals(XmrError.UNKNOWN, lastError());
		String settings = store.readSettings();
		assertNotNull(settings);
		assertFalse(settings.contains("Boat"));
	}

	@Test(timeout = 90_000)
	public void aTypedAmountStillGoesThroughUnchanged() throws Exception {
		try (Live live = new Live()) {
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			assertEquals(java.util.Collections.singletonList(p.amount),
					engine.preparedAmounts);
		}
	}

	private static boolean wiped(@Nullable char[] a) {
		if (a == null) return false;
		for (char c : a) {
			if (c != '\0') return false;
		}
		return true;
	}

	private String walletWithStoredSeed(XmrWalletManager m) {
		m.createWallet("w", "pass".toCharArray());
		Event<String> reveal = m.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull(id);
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		return id;
	}

	private static List<XmrError> recordErrors(XmrWalletManager m) {
		List<XmrError> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
		m.getError().observeForever(ev -> {
			XmrError e = ev == null ? null : ev.getIfNotHandled();
			if (e != null) seen.add(e);
		});
		return seen;
	}

	@Test(timeout = 90_000)
	public void aRescanThatOutlivesItsTimeoutKeepsItsSecretsUntilTheRebuildEnds()
			throws Exception {
		java.util.concurrent.ExecutorService session =
				java.util.concurrent.Executors.newSingleThreadExecutor();
		java.util.concurrent.atomic.AtomicBoolean handOff =
				new java.util.concurrent.atomic.AtomicBoolean();
		XmrWalletManager m = new XmrWalletManager(tmpBase, vault, store,
				engine, Runnable::run, task -> {
					int restores = engine.restoreCalls.get();
					session.execute(task);
					if (!handOff.getAndSet(false)) return;
					try {
						awaitTrue(() -> engine.restoreCalls.get() > restores,
								AWAIT_MS);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				});
		java.util.concurrent.CountDownLatch gate =
				new java.util.concurrent.CountDownLatch(1);
		try {
			String id = walletWithStoredSeed(m);
			List<XmrError> errors = recordErrors(m);
			m.setTeardownTimeoutMs(200);
			engine.restoreGate = gate;
			char[] password = "pass".toCharArray();
			int before = engine.restoreCalls.get();
			handOff.set(true);
			m.rescan(id, password, 0);
			assertTrue("the timeout is reported", errors.contains(
					XmrError.UNKNOWN));
			awaitTrue(() -> engine.restoreCalls.get() > before, AWAIT_MS);
			assertTrue("the rebuild still holds the exclusive slot",
					m.isExclusiveBusy());
			assertEquals("the password is not wiped under the running rebuild",
					"pass", new String(password));
			gate.countDown();
			awaitTrue(() -> !m.isExclusiveBusy(), AWAIT_MS);
			assertEquals("the rebuild read the real seed",
					FakeMoneroEngine.FAKE_SEED, engine.lastRestoreSeed);
			assertTrue("the password is wiped once the rebuild ended",
					wiped(password));
			assertTrue("the seed is wiped once the rebuild ended",
					wiped(engine.lastRestoreSeedArray));
		} finally {
			gate.countDown();
			engine.restoreGate = null;
			session.shutdownNow();
		}
	}

	@Test(timeout = 90_000)
	public void aRescanAbandonedBeforeItStartsReleasesAtOnceAndNeverRuns()
			throws Exception {
		java.util.concurrent.ExecutorService session =
				java.util.concurrent.Executors.newSingleThreadExecutor();
		XmrWalletManager m = new XmrWalletManager(tmpBase, vault, store,
				engine, Runnable::run, session);
		java.util.concurrent.CountDownLatch hold =
				new java.util.concurrent.CountDownLatch(1);
		try {
			String id = walletWithStoredSeed(m);
			m.setTeardownTimeoutMs(200);
			session.execute(() -> {
				while (true) {
					try {
						hold.await();
						return;
					} catch (InterruptedException ignored) {
					}
				}
			});
			int restores = engine.restoreCalls.get();
			char[] password = "pass".toCharArray();
			m.rescan(id, password, 0);
			assertFalse("an abandoned rescan frees the slot",
					m.isExclusiveBusy());
			assertTrue("and wipes the password", wiped(password));
			hold.countDown();
			java.util.concurrent.CountDownLatch drained =
					new java.util.concurrent.CountDownLatch(1);
			session.execute(drained::countDown);
			assertTrue(drained.await(AWAIT_MS,
					java.util.concurrent.TimeUnit.MILLISECONDS));
			assertEquals("the abandoned rebuild never runs", restores,
					engine.restoreCalls.get());
		} finally {
			hold.countDown();
			session.shutdownNow();
		}
	}

	@Test(timeout = 90_000)
	public void anAcceptedRelayWhoseRecordCannotBeSavedReportsItAndRetries()
			throws Exception {
		String id;
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {MINED};
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			id = live.id;
			List<XmrError> errors = recordErrors(live.m);
			store.failSettingsWrite = true;
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.SUCCESS,
					AWAIT_MS);
			assertEquals(1, p.commits);
			assertTrue("the failed write is reported",
					errors.contains(XmrError.STORAGE_COMMIT_FAILED));
			assertTrue("the record is kept until it can be written",
					live.m.hasUnpersistedPendingSends(id));
			assertEquals(1, live.m.pendingSendsFor(id).size());
			store.failSettingsWrite = false;
			live.m.refreshNow();
			awaitTrue(() -> !live.m.hasUnpersistedPendingSends(id), AWAIT_MS);
		} finally {
			store.failSettingsWrite = false;
		}
		XmrWalletManager restarted = new XmrWalletManager(tmpBase, vault, store,
				engine, Runnable::run);
		assertEquals("the record became durable", 1,
				restarted.pendingSendsFor(id).size());
	}

	@Test(timeout = 90_000)
	public void anUncertainRelayStaysQuarantinedUntilItsRecordIsDurable()
			throws Exception {
		String id;
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			p.commitResult = false;
			id = live.id;
			store.failSettingsWrite = true;
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.RELAY_UNCERTAIN,
					AWAIT_MS);
			assertTrue(live.m.hasUnpersistedPendingSends(id));
			engine.lookupCodes = new long[] {MINED};
			for (int i = 0; i < 3; i++) {
				live.m.refreshNow();
				Thread.sleep(300);
			}
			assertTrue("positive evidence does not lift the quarantine while "
					+ "the record cannot be written", live.m.isSpendQuarantined(id));
			store.failSettingsWrite = false;
			live.m.refreshNow();
			awaitTrue(() -> !live.m.isSpendQuarantined(id), AWAIT_MS);
			assertFalse(live.m.hasUnpersistedPendingSends(id));
		} finally {
			store.failSettingsWrite = false;
		}
		XmrWalletManager restarted = new XmrWalletManager(tmpBase, vault, store,
				engine, Runnable::run);
		List<XmrPendingSend> after = restarted.pendingSendsFor(id);
		assertEquals(1, after.size());
		assertEquals(XmrPendingSend.ReservationState.RELAY_UNCERTAIN,
				after.get(0).reservationState());
	}

	@Test(timeout = 90_000)
	public void anUncertainRelayWhoseRecordCannotBeSavedKeepsItsReservation()
			throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			p.commitResult = false;
			store.failSettingsWrite = true;
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.RELAY_UNCERTAIN,
					AWAIT_MS);
			List<XmrPendingSend> pending = live.m.pendingSendsFor(live.id);
			assertEquals(1, pending.size());
			assertEquals(XmrPendingSend.ReservationState.RELAY_UNCERTAIN,
					pending.get(0).reservationState());
			assertEquals("the consumed inputs stay reserved in memory",
					p.amount + p.fee + p.change,
					pending.get(0).reservationDebit());
			assertTrue(live.m.isSpendQuarantined(live.id));
		} finally {
			store.failSettingsWrite = false;
		}
	}

	@Test(timeout = 90_000)
	public void aRescanThatCannotReArmTheReservationChangesNothing()
			throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {MINED};
			relay(live, true, XmrSendUiState.Kind.SUCCESS);
			String id = live.id;
			assertEquals(XmrPendingSend.ReservationState.CONVERGED,
					live.m.pendingSendsFor(id).get(0).reservationState());
			store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
			List<XmrError> errors = recordErrors(live.m);
			int restores = engine.restoreCalls.get();
			store.failSettingsWrite = true;
			char[] password = "pass".toCharArray();
			live.m.rescan(id, password, -1);
			assertTrue(errors.contains(XmrError.STORAGE_COMMIT_FAILED));
			assertEquals("nothing is rebuilt", restores,
					engine.restoreCalls.get());
			assertTrue("the open session is kept", live.m.isSessionValid());
			assertFalse(live.m.isExclusiveBusy());
			assertTrue(wiped(password));
			store.failSettingsWrite = false;
			assertEquals("the stored record is unchanged",
					XmrPendingSend.ReservationState.CONVERGED,
					live.m.pendingSendsFor(id).get(0).reservationState());
		} finally {
			store.failSettingsWrite = false;
		}
	}

	@Test
	public void onlyOutgoingEntriesThatDidNotFailCountAsWalletEvidence() {
		String t2 = T1.replace('1', '2');
		String t3 = T1.replace('1', '3');
		String t4 = T1.replace('1', '4');
		List<XmrTxInfo> history = new ArrayList<>();
		history.add(XmrTxInfo.outgoing(T1, 5, 1, 1_700_000_000L, 100, 10,
				false, false));
		history.add(XmrTxInfo.outgoing(t2, 5, 1, 1_700_000_000L, 0, 0, true,
				false));
		history.add(XmrTxInfo.outgoing(t3, 5, 1, 1_700_000_000L, 0, 0, true,
				true));
		history.add(XmrTxInfo.outgoing(t4, 5, 1, 1_700_000_000L, 0, 0, false,
				true));
		history.add(XmrTxInfo.parse(T1.replace('1', '5')
				+ ",0,5,0,100,1700000000,10,0,0,0"));
		assertEquals(new java.util.HashSet<>(java.util.Arrays.asList(T1, t2)),
				XmrWalletManager.acceptedOutgoingTxids(history));
	}

	private static boolean historyShowsFailed(XmrWalletManager m, String txid) {
		List<XmrTxInfo> h = m.getHistory().getValue();
		if (h == null) return false;
		for (XmrTxInfo t : h) {
			if (t.txid.equals(txid) && t.failed) return true;
		}
		return false;
	}

	@Test(timeout = 90_000)
	public void aFailedOutgoingEntryIsNeverTakenAsProofOfARelay()
			throws Exception {
		try (Live live = new Live()) {
			engine.lookupCodes = new long[] {XmrTxLookup.CODE_MISSED};
			FakeMoneroEngine.FakePrepared p =
					relay(live, false, XmrSendUiState.Kind.RELAY_UNCERTAIN);
			assertTrue(live.m.isSpendQuarantined(live.id));
			FakeMoneroEngine.FakeSession view = engine.lastBackgroundOpened;
			assertNotNull(view);
			view.outgoing = java.util.Collections.singletonList(
					XmrTxInfo.outgoing(T1, p.amount, p.fee, 1_700_000_000L, 0,
							0, false, true));
			live.m.refreshNow();
			awaitTrue(() -> historyShowsFailed(live.m, T1), AWAIT_MS);
			live.m.refreshNow();
			Thread.sleep(500);
			assertTrue("a failed entry does not resolve the journal",
					live.m.isSpendQuarantined(live.id));
			view.outgoing = java.util.Collections.singletonList(
					XmrTxInfo.outgoing(T1, p.amount, p.fee, 1_700_000_000L, 0,
							0, true, false));
			live.m.refreshNow();
			awaitTrue(() -> !live.m.isSpendQuarantined(live.id), AWAIT_MS);
		}
	}

	private void openSectionGuard() {
		MoneroSectionGuard.close();
		assertTrue(MoneroSectionGuard.open(vault.generation,
				MoneroSectionGuard.resets(), true, vault.generation));
	}

	@Test
	public void aBoundManagerRefusesWorkWhileTheMoneroSectionIsClosed() {
		MoneroSectionGuard.close();
		mgr.bindToSection();
		try {
			char[] pw = "pass".toCharArray();
			mgr.createWallet("w", pw);
			assertEquals(XmrError.SESSION_INVALIDATED, lastError());
			assertTrue(store.created.isEmpty());
			assertArrayEquals(new char[4], pw);
			store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
			char[] open = "pw".toCharArray();
			mgr.openWallet("id", open);
			assertFalse(mgr.isSessionValid());
			assertArrayEquals(new char[2], open);
			char[] reveal = "pw".toCharArray();
			mgr.revealSeed("id", reveal);
			assertNull(mgr.getSeedReveal().getValue());
			assertArrayEquals(new char[2], reveal);
		} finally {
			MoneroSectionGuard.onClose(null);
		}
	}

	@Test
	public void aSectionClosedBetweenSubmitAndRunRefusesTheWork() {
		List<Runnable> queued = new ArrayList<>();
		XmrWalletManager m = new XmrWalletManager(tmpBase, vault, store, engine,
				queued::add);
		m.bindToSection();
		try {
			openSectionGuard();
			store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
			char[] pw = "pw".toCharArray();
			m.revealSeed("id", pw);
			assertFalse(queued.isEmpty());
			MoneroSectionGuard.close();
			while (!queued.isEmpty()) queued.remove(0).run();
			assertNull(m.getSeedReveal().getValue());
			Event<XmrError> e = m.getError().getValue();
			assertNotNull(e);
			assertEquals(XmrError.SESSION_INVALIDATED, e.getIfNotHandled());
			assertArrayEquals(new char[2], pw);
		} finally {
			MoneroSectionGuard.onClose(null);
			MoneroSectionGuard.close();
		}
	}

	@Test
	public void aSeedReadAcrossACloseOrALockIsNeverKept() throws Exception {
		mgr.bindToSection();
		try {
			openSectionGuard();
			store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
			revealWhile(() -> MoneroSectionGuard.close());
			assertNull(mgr.takePendingSeed("id"));
			assertEquals(XmrError.SESSION_INVALIDATED, lastError());
		} finally {
			MoneroSectionGuard.onClose(null);
		}
		XmrWalletManager unbound = new XmrWalletManager(tmpBase, vault, store,
				engine, Runnable::run);
		XmrWalletManager saved = mgr;
		mgr = unbound;
		try {
			revealWhile(() -> vault.generation++);
			assertNull(mgr.takePendingSeed("id"));
			assertEquals(XmrError.SESSION_INVALIDATED, lastError());
		} finally {
			mgr = saved;
		}
	}

	private void revealWhile(Runnable between) throws Exception {
		mgr.openWallet("id", "pw".toCharArray());
		assertTrue(mgr.walletOpen("id"));
		java.util.concurrent.CountDownLatch hold =
				new java.util.concurrent.CountDownLatch(1);
		store.holdLoad = hold;
		Thread t = new Thread(() -> mgr.revealSeed("id", "pw".toCharArray()));
		t.start();
		long deadline = System.currentTimeMillis() + 30_000;
		while (t.getState() != Thread.State.WAITING
				&& System.currentTimeMillis() < deadline) {
			Thread.sleep(5);
		}
		between.run();
		hold.countDown();
		t.join(30_000);
		store.holdLoad = null;
	}

	@Test
	public void aLockWipesAStashedSeedEvenWhenTheSectionWasClosed()
			throws Exception {
		mgr.bindToSection();
		try {
			openSectionGuard();
			store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
			mgr.openWallet("id", "pw".toCharArray());
			assertTrue(mgr.walletOpen("id"));
			mgr.revealSeed("id", "pw".toCharArray());
			java.lang.reflect.Field f =
					XmrWalletManager.class.getDeclaredField("pendingSeed");
			f.setAccessible(true);
			char[] stashed = (char[]) f.get(mgr);
			assertNotNull(stashed);
			MoneroSectionGuard.onClose(null);
			MoneroSectionGuard.close();
			assertNotNull(f.get(mgr));
			vault.fireLock();
			assertNull(f.get(mgr));
			assertArrayEquals(new char[stashed.length], stashed);
		} finally {
			MoneroSectionGuard.onClose(null);
		}
	}

	private char[] stashedSeed() throws Exception {
		java.lang.reflect.Field f =
				XmrWalletManager.class.getDeclaredField("pendingSeed");
		f.setAccessible(true);
		return (char[]) f.get(mgr);
	}

	private void revealHeld(Runnable between) throws Exception {
		java.util.concurrent.CountDownLatch hold =
				new java.util.concurrent.CountDownLatch(1);
		store.holdLoad = hold;
		Thread t = new Thread(() -> mgr.revealSeed("id", "pw".toCharArray()));
		t.start();
		long deadline = System.currentTimeMillis() + 30_000;
		while (t.getState() != Thread.State.WAITING
				&& System.currentTimeMillis() < deadline) {
			Thread.sleep(5);
		}
		between.run();
		hold.countDown();
		t.join(30_000);
		store.holdLoad = null;
	}

	@Test
	public void aRevealOfAWalletThatIsNotOpenReadsAndKeepsNothing()
			throws Exception {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		char[] pw = "pw".toCharArray();
		mgr.revealSeed("id", pw);
		assertNull(stashedSeed());
		assertNull(mgr.getSeedReveal().getValue());
		assertTrue("the phrase was not even read", store.handedOut.isEmpty());
		assertArrayEquals(new char[2], pw);
	}

	@Test
	public void aRevealAnsweredAfterTheWalletClosedIsWipedAndNotAnnounced()
			throws Exception {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		assertTrue(mgr.walletOpen("id"));
		store.handedOut.clear();
		Event<XmrError> before = mgr.getError().getValue();
		revealHeld(() -> mgr.closeSession());
		assertNull(stashedSeed());
		assertNull(mgr.getSeedReveal().getValue());
		assertNull(mgr.takePendingSeed("id"));
		assertTrue("closing is not reported as an error",
				before == mgr.getError().getValue());
		assertEquals(1, store.handedOut.size());
		assertArrayEquals(new char[store.handedOut.get(0).length],
				store.handedOut.get(0));
	}

	@Test
	public void aRevealAnsweredAfterTheWalletWasClosedAndOpenedAgainIsWiped()
			throws Exception {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		revealHeld(() -> {
			mgr.closeSession();
			store.holdLoad = null;
			mgr.openWallet("id", "pw".toCharArray());
			assertTrue(mgr.walletOpen("id"));
		});
		assertTrue(mgr.walletOpen("id"));
		assertNull(stashedSeed());
		assertNull(mgr.getSeedReveal().getValue());
	}

	@Test
	public void closingTheWalletWipesARevealedPhraseAndItsEvent()
			throws Exception {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		mgr.revealSeed("id", "pw".toCharArray());
		Event<String> reveal = mgr.getSeedReveal().getValue();
		assertNotNull(reveal);
		char[] stashed = stashedSeed();
		assertNotNull(stashed);
		mgr.closeSession();
		assertNull(stashedSeed());
		assertArrayEquals(new char[stashed.length], stashed);
		assertNull(mgr.getSeedReveal().getValue());
		assertNull(mgr.takeRevealedSeed("id"));
	}

	@Test
	public void aRevealedPhraseIsHandedOnlyToTheOpenWallet() throws Exception {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		mgr.revealSeed("id", "pw".toCharArray());
		assertNull("a revealed phrase is not a new wallet backup",
				mgr.takeCreatedSeed("id"));
		assertFalse(mgr.createdSeedPending("id"));
		char[] seed = mgr.takeRevealedSeed("id");
		assertNotNull(seed);
		assertEquals(25, new String(seed).trim().split("\\s+").length);
		assertNull(mgr.takeRevealedSeed("id"));
	}

	@Test
	public void closingAWalletKeepsTheBackupPhraseOfANewWallet() {
		mgr.createWallet("w", "pass".toCharArray());
		Event<String> reveal = mgr.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		assertNotNull(id);
		assertTrue(mgr.createdSeedPending(id));
		mgr.closeSession();
		assertTrue(mgr.createdSeedPending(id));
		assertNull("a new wallet backup is not a reveal",
				mgr.takeRevealedSeed(id));
		char[] seed = mgr.takeCreatedSeed(id);
		assertNotNull(seed);
		assertFalse(mgr.createdSeedPending(id));
	}

	@Test
	public void aWalletIsNoLongerOpenAsSoonAsItsCloseIsAsked() {
		List<Runnable> queued = new ArrayList<>();
		XmrWalletManager m = new XmrWalletManager(tmpBase, vault, store, engine,
				Runnable::run, queued::add);
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		m.openWallet("id", "pw".toCharArray());
		while (!queued.isEmpty()) queued.remove(0).run();
		assertTrue(m.walletOpen("id"));
		m.closeSession();
		assertFalse("closed on the calling thread", m.walletOpen("id"));
		assertFalse(queued.isEmpty());
		while (!queued.isEmpty()) queued.remove(0).run();
		assertFalse(m.walletOpen("id"));
		assertNull(m.openWalletId());
	}

	@Test
	public void eachOpenCarriesItsOwnTicket() {
		List<Runnable> queued = new ArrayList<>();
		XmrWalletManager m = new XmrWalletManager(tmpBase, vault, store, engine,
				Runnable::run, queued::add);
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		long first = m.openWallet("id", "pw".toCharArray());
		long second = m.openWallet("id", "pw".toCharArray());
		assertTrue(first != 0 && second > first);
		queued.remove(0).run();
		Event<String> firstEvent = m.getSessionOpened().getValue();
		assertEquals(first, m.ticketOf(firstEvent));
		queued.remove(0).run();
		Event<String> secondEvent = m.getSessionOpened().getValue();
		assertTrue(firstEvent != secondEvent);
		assertEquals(second, m.ticketOf(secondEvent));
		assertEquals(0, m.ticketOf(firstEvent));
		assertEquals(0, m.ticketOf(null));
	}

	@Test
	public void aVaultLockClosesTheMoneroSectionOnce() {
		Thread caller = Thread.currentThread();
		int[] teardowns = {0};
		XmrWalletManager bound = new XmrWalletManager(tmpBase, vault, store,
				engine, Runnable::run, r -> {
					if (Thread.currentThread() == caller) teardowns[0]++;
					r.run();
				});
		bound.bindToSection();
		try {
			openSectionGuard();
			store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
			bound.openWallet("id", "pw".toCharArray());
			assertTrue(bound.isSessionValid());
			int before = teardowns[0];
			vault.fireLock();
			assertFalse(bound.isSessionValid());
			assertEquals("one teardown per lock", 1, teardowns[0] - before);
			vault.unlocked = true;
			before = teardowns[0];
			vault.fireLock();
			assertEquals("a closed section is not closed again", 0,
					teardowns[0] - before);
		} finally {
			MoneroSectionGuard.onClose(null);
		}
	}

	@Test
	public void aBoundManagerLoadsNothingWhileTheSectionIsClosed() {
		MoneroSectionGuard.close();
		mgr.bindToSection();
		try {
			int reads = store.settingsReads;
			mgr.loadWallets();
			mgr.loadBackupState("id");
			mgr.saveShowFiat(true);
			mgr.reloadNodeConfig();
			assertNull(mgr.cachedNodeConfig());
			boolean[] answered = {false};
			mgr.whenSpendQuarantined("id", q -> answered[0] = true);
			mgr.whenNeedsPassword("id", n -> answered[0] = true);
			assertNull(mgr.getWallets().getValue());
			assertEquals(reads, store.settingsReads);
			assertFalse(answered[0]);
			openSectionGuard();
			mgr.whenSpendQuarantined("id", q -> answered[0] = true);
			assertTrue(answered[0]);
		} finally {
			MoneroSectionGuard.onClose(null);
		}
	}

	@Test
	public void closingTheMoneroSectionClosesTheOpenWallet() {
		mgr.bindToSection();
		try {
			openSectionGuard();
			store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
			mgr.openWallet("id", "pw".toCharArray());
			assertTrue(mgr.isSessionValid());
			int before = engine.closeCount;
			MoneroSectionGuard.close();
			assertFalse(mgr.isSessionValid());
			assertTrue("the native wallet is closed", engine.closeCount > before);
		} finally {
			MoneroSectionGuard.onClose(null);
		}
	}

	@Test
	public void aRefusedConfirmEndsInAFailureNotACancel() {
		mgr.bindToSection();
		try {
			MoneroSectionGuard.close();
			List<XmrSendUiState.Kind> seen = new ArrayList<>();
			mgr.getSendState().observeForever(st -> {
				if (st != null) seen.add(st.kind);
			});
			seen.clear();
			char[] pw = "pw".toCharArray();
			mgr.refuseClosedSectionSend(pw);
			assertArrayEquals(new char[2], pw);
			assertEquals(XmrSendUiState.Kind.FAILED, seen.get(seen.size() - 1));
			assertFalse(seen.contains(XmrSendUiState.Kind.CANCELLED));
		} finally {
			MoneroSectionGuard.onClose(null);
		}
	}

	@Test(timeout = 90_000)
	public void aSectionClosedWhileThePasswordIsCheckedSendsNothing()
			throws Exception {
		openSectionGuard();
		try (Live live = new Live()) {
			live.m.bindToSection();
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			java.util.concurrent.CountDownLatch hold =
					new java.util.concurrent.CountDownLatch(1);
			int before = store.loadsEntered.get();
			store.holdLoad = hold;
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> store.loadsEntered.get() > before, AWAIT_MS);
			MoneroSectionGuard.close();
			store.holdLoad = null;
			hold.countDown();
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.FAILED
					|| live.kind() == XmrSendUiState.Kind.SUCCESS
					|| live.kind() == XmrSendUiState.Kind.RELAY_UNCERTAIN,
					AWAIT_MS);
			assertEquals(XmrSendUiState.Kind.FAILED, live.kind());
			assertEquals("nothing is relayed after the section closed", 0,
					p.commits);
			assertTrue("no journal was written", store.journals.isEmpty());
			awaitTrue(() -> p.disposed, AWAIT_MS);
		} finally {
			store.holdLoad = null;
			MoneroSectionGuard.onClose(null);
			MoneroSectionGuard.close();
		}
	}

	@Nullable
	private static String announcedOpen(XmrWalletManager m) {
		Event<String> ev = m.getSessionOpened().getValue();
		return ev == null ? null : ev.getIfNotHandled();
	}

	@Test(timeout = 90_000)
	public void aRelayedSendAnnouncesNoOpen() throws Exception {
		try (Live live = new Live()) {
			FakeMoneroEngine.FakePrepared p = live.reachReview();
			assertEquals("the open the list asked for is announced once",
					live.id, announcedOpen(live.m));
			FakeMoneroEngine.FakeSession firstView =
					engine.lastBackgroundOpened;
			live.m.confirmSend("pass".toCharArray());
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.SUCCESS,
					AWAIT_MS);
			assertEquals(1, p.commits);
			assertTrue("the view was opened again after the relay",
					engine.lastBackgroundOpened != firstView);
			assertTrue(live.m.isSessionValid());
			assertNull("a relayed send announces no open",
					announcedOpen(live.m));
		}
	}

	@Test(timeout = 90_000)
	public void aCancelledSendAnnouncesNoOpen() throws Exception {
		try (Live live = new Live()) {
			live.reachReview();
			assertEquals(live.id, announcedOpen(live.m));
			FakeMoneroEngine.FakeSession firstView =
					engine.lastBackgroundOpened;
			java.util.concurrent.CountDownLatch read =
					new java.util.concurrent.CountDownLatch(1);
			Runnable[] hook = new Runnable[1];
			hook[0] = () -> {
				if (engine.lastBackgroundOpened != firstView) {
					read.countDown();
				} else {
					engine.onBackgroundHistory = hook[0];
				}
			};
			engine.onBackgroundHistory = hook[0];
			live.m.cancelSend();
			awaitTrue(() -> live.kind() == XmrSendUiState.Kind.CANCELLED,
					AWAIT_MS);
			assertTrue("the view was opened again after the cancel",
					read.await(AWAIT_MS,
							java.util.concurrent.TimeUnit.MILLISECONDS));
			assertTrue(live.m.isSessionValid());
			assertNull("a cancelled send announces no open",
					announcedOpen(live.m));
		}
	}

	@Test
	public void closingTheSessionForgetsTheAnnouncedOpen() {
		String id = builtWallet();
		mgr.openWallet(id, "pass".toCharArray());
		assertNotNull(mgr.getSessionOpened().getValue());
		mgr.closeSession();
		assertNull("nothing is left to open after the close",
				mgr.getSessionOpened().getValue());
		assertFalse(mgr.walletOpen(id));
	}

	@Test
	public void aVaultLockForgetsTheAnnouncedOpen() {
		String id = builtWallet();
		mgr.openWallet(id, "pass".toCharArray());
		assertNotNull(mgr.getSessionOpened().getValue());
		assertTrue(mgr.walletOpen(id));
		vault.fireLock();
		assertNull("nothing is left to open after the lock",
				mgr.getSessionOpened().getValue());
		vault.unlocked = true;
		assertFalse(mgr.walletOpen(id));
	}

	@Test
	public void closingTheMoneroSectionForgetsTheAnnouncedOpen() {
		openSectionGuard();
		mgr.bindToSection();
		try {
			String id = builtWallet();
			mgr.openWallet(id, "pass".toCharArray());
			assertNotNull(mgr.getSessionOpened().getValue());
			MoneroSectionGuard.close();
			assertNull(mgr.getSessionOpened().getValue());
			assertFalse(mgr.walletOpen(id));
		} finally {
			MoneroSectionGuard.onClose(null);
			MoneroSectionGuard.close();
		}
	}

	@Test
	public void receiveNeedsTheWalletToBeOpen() {
		String id = openedForReceive();
		mgr.showReceiveAddress(id);
		assertNotNull(shownAddress());
		mgr.loadReceiveList(id);
		List<XmrReceiveAddress> listed = mgr.getReceiveList().getValue();
		assertNotNull(listed);
		assertFalse(listed.isEmpty());

		mgr.showReceiveAddress("A");
		assertNull("another wallet than the open one shows no address",
				shownAddress());

		mgr.closeSession();
		assertFalse(mgr.walletOpen(id));
		mgr.showReceiveAddress(id);
		assertNull("a closed wallet shows no address", shownAddress());
		mgr.newReceiveAddress(id);
		assertNull("a closed wallet issues no address", shownAddress());
		mgr.loadReceiveList(id);
		List<XmrReceiveAddress> after = mgr.getReceiveList().getValue();
		assertTrue("a closed wallet lists no addresses",
				after == null || after.isEmpty());
		boolean[] saved = {true};
		mgr.saveReceiveLabel(id, 1, "Ferry fund", ok -> saved[0] = ok);
		assertFalse("a closed wallet takes no label", saved[0]);
		mgr.setReceiveLabel(id, 1, "Ferry fund");
		String settings = store.readSettings();
		assertFalse(settings != null && settings.contains("Ferry fund"));
		assertNull(lastError());
	}

	@Test
	public void receiveIsRefusedAfterALockUntilTheWalletIsOpenedAgain() {
		String id = openedForReceive();
		mgr.showReceiveAddress(id);
		XmrReceiveAddress first = shownAddress();
		assertNotNull(first);
		vault.fireLock();
		vault.unlocked = true;
		mgr.showReceiveAddress(id);
		assertNull("the address is not shown after a lock", shownAddress());
		mgr.loadReceiveList(id);
		List<XmrReceiveAddress> after = mgr.getReceiveList().getValue();
		assertTrue(after == null || after.isEmpty());

		mgr.openWallet(id, "pass".toCharArray());
		assertTrue(mgr.walletOpen(id));
		mgr.showReceiveAddress(id);
		XmrReceiveAddress again = shownAddress();
		assertNotNull("the wallet opened again shows its address", again);
		assertEquals(first.address, again.address);
	}

	@SuppressWarnings("unchecked")
	private List<XmrPendingSend> heldPendingSends() throws Exception {
		java.lang.reflect.Field f =
				XmrWalletManager.class.getDeclaredField("pendingSends");
		f.setAccessible(true);
		return (List<XmrPendingSend>) f.get(mgr);
	}

	private boolean persistPending(String walletId, List<XmrPendingSend> list)
			throws Exception {
		java.lang.reflect.Method m = XmrWalletManager.class.getDeclaredMethod(
				"persistPendingSends", String.class, List.class);
		m.setAccessible(true);
		return (Boolean) m.invoke(mgr, walletId, list);
	}

	private static XmrPendingSend pendingOf(String walletId, String txid) {
		return new XmrPendingSend(walletId, new String[] {txid},
				1_000_000_000_000L, 30_000_000L, 1_000_030_000_000L,
				1_500_000_000_000L, 1_700_000_000_000L, false, false);
	}

	@Test
	public void reservationsWrittenForAnotherWalletDoNotReplaceTheOpenWallets()
			throws Exception {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("A", "correct".toCharArray());
		assertEquals("A", mgr.openWalletId());
		List<XmrPendingSend> own = new ArrayList<>();
		own.add(pendingOf("A", T1));
		assertTrue(persistPending("A", own));
		assertEquals(1, heldPendingSends().size());
		assertEquals("A", heldPendingSends().get(0).walletId);
		List<XmrPendingSend> other = new ArrayList<>();
		other.add(pendingOf("B", T1.replace('1', '2')));
		assertTrue(persistPending("B", other));
		assertEquals("the open wallet keeps its own reservations", 1,
				heldPendingSends().size());
		assertEquals("A", heldPendingSends().get(0).walletId);
		assertEquals("the other wallet's reservations are stored", 1,
				mgr.pendingSendsFor("B").size());
		assertEquals("B", mgr.pendingSendsFor("B").get(0).walletId);
		assertEquals(1, mgr.pendingSendsFor("A").size());
		mgr.closeSession();
		assertTrue(persistPending("B", new ArrayList<>()));
		assertTrue("nothing is held for a wallet that is not open",
				heldPendingSends().isEmpty());
	}

	@Test
	public void aSlowPriceFetchDoesNotHoldTheThreadThatChecksPasswords()
			throws Exception {
		java.util.concurrent.ExecutorService crypto =
				java.util.concurrent.Executors.newSingleThreadExecutor();
		java.util.concurrent.ExecutorService price =
				java.util.concurrent.Executors.newSingleThreadExecutor();
		java.util.concurrent.CountDownLatch fetching =
				new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.CountDownLatch answer =
				new java.util.concurrent.CountDownLatch(1);
		try {
			XmrWalletManager m = new XmrWalletManager(tmpBase, vault, store,
					engine, crypto, Runnable::run);
			m.setPriceExecutor(price);
			m.setTorSocksPort(9050);
			String[] thread = new String[1];
			m.usePriceSource((port, tag) -> {
				thread[0] = Thread.currentThread().getName();
				fetching.countDown();
				try {
					answer.await(60, java.util.concurrent.TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				return new XmrPrice.Rates(150.0, 140.0);
			});
			m.loadPrice();
			assertTrue(fetching.await(30,
					java.util.concurrent.TimeUnit.SECONDS));
			java.util.concurrent.CountDownLatch answered =
					new java.util.concurrent.CountDownLatch(1);
			m.whenNeedsPassword("id", needs -> answered.countDown());
			assertTrue("work on the password thread runs while the price "
					+ "is still being fetched", answered.await(10,
					java.util.concurrent.TimeUnit.SECONDS));
			assertNull(m.getXmrRates().getValue());
			answer.countDown();
			awaitTrue(() -> m.getXmrRates().getValue() != null, AWAIT_MS);
			assertEquals(150.0, m.getXmrRates().getValue().usd, 0);
		} finally {
			answer.countDown();
			crypto.shutdownNow();
			price.shutdownNow();
		}
		String source = new String(Files.readAllBytes(java.nio.file.Paths.get(
				"src/main/java/com/professor/zerion/android/vault/wallet/xmr/"
						+ "XmrWalletManager.java")),
				java.nio.charset.StandardCharsets.UTF_8);
		assertTrue("the app gives the price fetch its own thread",
				source.contains("priceExecutor = XmrSessionThreads"
						+ ".singleThread(\"XmrPrice\");"));
	}

	private void assertAsksThePasswordThenRebuilds(String id) {
		int restores = engine.restoreCalls.get();
		mgr.openWalletForView(id);
		assertEquals(XmrError.WALLET_NEEDS_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
		assertNull(openedId());
		assertEquals("nothing is rebuilt without the password", restores,
				engine.restoreCalls.get());
		store.throwOnLoad = new SecurityException("bad");
		char[] wrong = "nope".toCharArray();
		mgr.openWallet(id, wrong);
		assertEquals(XmrError.WRONG_PASSWORD, lastError());
		assertFalse(mgr.isSessionValid());
		assertEquals("a wrong password rebuilds nothing", restores,
				engine.restoreCalls.get());
		assertArrayEquals(new char[4], wrong);
		store.throwOnLoad = null;
		store.handedOut.clear();
		char[] pw = "pass".toCharArray();
		mgr.openWallet(id, pw);
		assertNull(lastError());
		assertTrue(mgr.isSessionValid());
		assertEquals(id, mgr.openWalletId());
		assertEquals(id, openedId());
		assertEquals("the view files were rebuilt from the phrase once",
				restores + 1, engine.restoreCalls.get());
		assertArrayEquals("the password is wiped", new char[4], pw);
		assertEquals(1, store.handedOut.size());
		assertArrayEquals("the phrase copy is wiped",
				new char[store.handedOut.get(0).length],
				store.handedOut.get(0));
		FakeMoneroEngine.FakeSession bg = engine.lastBackgroundOpened;
		assertNotNull(bg);
		assertEquals(0, bg.status());
		assertFalse(bg.closed);
		mgr.closeSession();
		mgr.openWalletForView(id);
		assertNull("the rebuilt wallet opens for view again", lastError());
		assertTrue(mgr.isSessionValid());
		assertEquals(restores + 1, engine.restoreCalls.get());
	}

	@Test
	public void aDamagedViewFileAsksThePasswordAndIsRebuiltFromThePhrase() {
		String id = builtWallet();
		engine.viewFileDamaged = true;
		assertAsksThePasswordThenRebuilds(id);
	}

	@Test
	public void aMissingViewPasswordAsksThePasswordAndIsRebuiltFromThePhrase()
			throws Exception {
		String id = builtWallet();
		store.removeWalletSecret(id, "bgp");
		assertAsksThePasswordThenRebuilds(id);
	}

	@Test
	public void aFailedIdentityCheckAsksThePasswordAndIsRebuiltFromThePhrase()
			throws Exception {
		String id = builtWallet();
		org.json.JSONObject o = new org.json.JSONObject(store.settings);
		org.json.JSONObject w = o.getJSONObject("xmr").getJSONObject(id);
		assertFalse(w.optString("af", "").isEmpty());
		w.put("af", "00");
		store.settings = o.toString();
		assertAsksThePasswordThenRebuilds(id);
	}

	@Test
	public void aHealthyWalletOpensForViewAndWithItsPasswordWithoutARebuild() {
		String id = builtWallet();
		int restores = engine.restoreCalls.get();
		mgr.openWalletForView(id);
		assertNull(lastError());
		assertTrue(mgr.isSessionValid());
		assertEquals(id, openedId());
		mgr.closeSession();
		int opens = engine.openCount;
		mgr.openWallet(id, "pass".toCharArray());
		assertNull(lastError());
		assertTrue(mgr.isSessionValid());
		assertEquals(id, openedId());
		assertEquals("one native open, the view file", opens + 1,
				engine.openCount);
		assertEquals("a healthy wallet is never rebuilt", restores,
				engine.restoreCalls.get());
	}

	@Test
	public void aLockDuringAViewOpenIsNotTakenForADamagedFile() {
		String id = builtWallet();
		int restores = engine.restoreCalls.get();
		engine.onBackgroundOpen = () -> vault.generation++;
		mgr.openWallet(id, "pass".toCharArray());
		assertEquals(XmrError.SESSION_INVALIDATED, lastError());
		assertFalse(mgr.isSessionValid());
		assertEquals(restores, engine.restoreCalls.get());
		engine.onBackgroundOpen = null;
		mgr.openWalletForView(id);
		assertNull(lastError());
		assertTrue(mgr.isSessionValid());
	}

	private static byte[] keySpend(long seed) {
		byte[] raw = new byte[32];
		new java.util.Random(seed).nextBytes(raw);
		return MoneroReference.littleEndian(
				MoneroReference.number(raw).mod(MoneroReference.L));
	}

	private void openForKeys(byte[] spend) {
		store.secret = MoneroReference.phrase(spend).toCharArray();
		engine.primaryAddress = MoneroReference.addressOfSpendKey(spend);
		mgr.openWallet("id", "pw".toCharArray());
		assertTrue(mgr.walletOpen("id"));
		store.handedOut.clear();
		lastError();
	}

	@Nullable
	private XmrWalletManager.KeyReveal shownKeys() {
		Event<XmrWalletManager.KeyReveal> e = mgr.getKeyReveal().getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	private static String keyText(
			com.professor.zerion.android.vault.wallet.WalletKeys keys,
			com.professor.zerion.android.vault.wallet.WalletKeys.Kind kind) {
		for (com.professor.zerion.android.vault.wallet.WalletKeys.Value v
				: keys.values()) {
			if (v.kind == kind) return new String(v.text);
		}
		throw new AssertionError(kind.name());
	}

	private static void assertKeysWiped(
			com.professor.zerion.android.vault.wallet.WalletKeys keys) {
		assertTrue(keys.wiped());
		for (com.professor.zerion.android.vault.wallet.WalletKeys.Value v
				: keys.values()) {
			assertArrayEquals(new char[v.text.length], v.text);
		}
	}

	private void assertEverythingHandedOutIsWiped() {
		assertFalse(store.handedOut.isEmpty());
		for (char[] words : store.handedOut) {
			assertArrayEquals(new char[words.length], words);
		}
	}

	@Test(timeout = 90_000)
	public void theKeysOfTheOpenWalletAreShownWhenItsOwnAddressMatches() {
		byte[] spend = keySpend(11);
		openForKeys(spend);
		char[] pw = "pw".toCharArray();
		mgr.revealKeys("id", pw);
		assertArrayEquals(new char[2], pw);
		assertNull(lastError());
		XmrWalletManager.KeyReveal r = shownKeys();
		assertNotNull(r);
		assertEquals("id", r.walletId);
		assertNotNull(r.keys);
		assertEquals(WalletCoin.XMR, r.keys.coin);
		assertEquals(MoneroReference.hex(spend), keyText(r.keys,
				com.professor.zerion.android.vault.wallet.WalletKeys.Kind
						.XMR_SPEND_KEY));
		assertEquals(MoneroReference.hex(MoneroReference.viewKey(spend)),
				keyText(r.keys, com.professor.zerion.android.vault.wallet
						.WalletKeys.Kind.XMR_VIEW_KEY));
		assertEquals(engine.primaryAddress, keyText(r.keys,
				com.professor.zerion.android.vault.wallet.WalletKeys.Kind
						.XMR_ADDRESS));
		assertEverythingHandedOutIsWiped();
		assertNull("the keys are handed over once", shownKeys());
		assertTrue(mgr.claimKeys("id", r.keys));
		assertFalse("another wallet cannot take them",
				mgr.claimKeys("A", r.keys));
		assertKeysWiped(r.keys);
		assertFalse(mgr.claimKeys("id", r.keys));
	}

	@Test(timeout = 90_000)
	public void nothingIsShownWhenTheWalletReportsAnotherAddress() {
		byte[] spend = keySpend(12);
		openForKeys(spend);
		engine.primaryAddress =
				MoneroReference.addressOfSpendKey(keySpend(13));
		mgr.revealKeys("id", "pw".toCharArray());
		XmrWalletManager.KeyReveal r = shownKeys();
		assertNotNull(r);
		assertNull("keys that do not give the wallet's address are not "
				+ "shown", r.keys);
		assertEverythingHandedOutIsWiped();
		assertFalse(mgr.claimKeys("id", r.keys));
	}

	@Test(timeout = 90_000)
	public void nothingIsShownForAPhraseThatIsNotAMoneroEnglishPhrase() {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		engine.primaryAddress =
				MoneroReference.addressOfSpendKey(keySpend(14));
		mgr.openWallet("id", "pw".toCharArray());
		assertTrue(mgr.walletOpen("id"));
		store.handedOut.clear();
		mgr.revealKeys("id", "pw".toCharArray());
		XmrWalletManager.KeyReveal r = shownKeys();
		assertNotNull(r);
		assertNull(r.keys);
		assertEverythingHandedOutIsWiped();
	}

	@Test(timeout = 90_000)
	public void aWrongWalletPasswordShowsNoKeys() {
		openForKeys(keySpend(15));
		store.throwOnLoad = new SecurityException("wrong");
		char[] pw = "no".toCharArray();
		mgr.revealKeys("id", pw);
		assertEquals(XmrError.WRONG_PASSWORD, lastError());
		assertNull(mgr.getKeyReveal().getValue());
		assertArrayEquals(new char[2], pw);
		store.throwOnLoad = null;
		char[] empty = new char[0];
		mgr.revealKeys("id", empty);
		assertEquals(XmrError.EMPTY_PASSWORD, lastError());
		assertNull(mgr.getKeyReveal().getValue());
		assertTrue("the phrase was not read", store.handedOut.isEmpty());
	}

	@Test(timeout = 90_000)
	public void aWalletWithoutItsOwnPasswordGetsThePlainNotAvailableAnswer() {
		byte[] spend = keySpend(16);
		store.records.clear();
		store.records.add(new WalletRecord("id", WalletCoin.XMR, "id", 0,
				false));
		openForKeys(spend);
		mgr.revealKeys("id", "anything".toCharArray());
		XmrWalletManager.KeyReveal r = shownKeys();
		assertNotNull(r);
		assertNull(r.keys);
		assertTrue("the phrase is not read without the counted password",
				store.handedOut.isEmpty());
	}

	@Test(timeout = 90_000)
	public void thePhraseOfAWalletWithoutItsOwnPasswordIsNotAvailable()
			throws Exception {
		store.records.clear();
		store.records.add(new WalletRecord("id", WalletCoin.XMR, "id", 0,
				false));
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		assertTrue(mgr.walletOpen("id"));
		store.handedOut.clear();
		lastError();
		int loads = store.loadsEntered.get();
		char[] pw = "anything".toCharArray();
		mgr.revealSeed("id", pw);
		assertEquals(XmrError.NO_WALLET_PASSWORD, lastError());
		assertEquals("the phrase is not read where no counted password "
				+ "guards it", loads, store.loadsEntered.get());
		assertTrue(store.handedOut.isEmpty());
		assertNull(stashedSeed());
		Event<String> shown = mgr.getSeedReveal().getValue();
		assertTrue(shown == null || shown.getIfNotHandled() == null);
		assertArrayEquals(new char[pw.length], pw);
	}

	@Test(timeout = 90_000)
	public void thePhraseOfAWalletWithItsOwnPasswordIsStillShown()
			throws Exception {
		store.secret = FakeMoneroEngine.FAKE_SEED.toCharArray();
		mgr.openWallet("id", "pw".toCharArray());
		assertTrue(mgr.walletOpen("id"));
		lastError();
		mgr.revealSeed("id", "pw".toCharArray());
		assertNull(lastError());
		Event<String> shown = mgr.getSeedReveal().getValue();
		assertNotNull(shown);
		assertEquals("id", shown.getIfNotHandled());
		char[] seed = mgr.takePendingSeed("id");
		assertNotNull(seed);
		assertEquals(FakeMoneroEngine.FAKE_SEED, new String(seed));
		java.util.Arrays.fill(seed, '\0');
	}

	@Test(timeout = 90_000)
	public void theWalletAddressIsReadBeforeThePhraseIsLoaded() {
		openForKeys(keySpend(23));
		int before = store.loadsEntered.get();
		List<Integer> loadsAtTheAddressRead =
				java.util.Collections.synchronizedList(new ArrayList<>());
		engine.onPrimaryAddress = () -> loadsAtTheAddressRead.add(
				store.loadsEntered.get() - before);
		try {
			mgr.revealKeys("id", "pw".toCharArray());
		} finally {
			engine.onPrimaryAddress = null;
		}
		XmrWalletManager.KeyReveal r = shownKeys();
		assertNotNull(r);
		assertNotNull(r.keys);
		assertEquals("the address is asked once, while no phrase is in "
				+ "memory", java.util.Collections.singletonList(0),
				new ArrayList<>(loadsAtTheAddressRead));
		assertEquals(before + 1, store.loadsEntered.get());
		assertEquals(engine.primaryAddress, keyText(r.keys,
				com.professor.zerion.android.vault.wallet.WalletKeys.Kind
						.XMR_ADDRESS));
		mgr.releaseKeys(r.keys);
	}

	@Test(timeout = 90_000)
	public void nothingIsLoadedWhenTheWalletAddressCannotBeRead() {
		openForKeys(keySpend(24));
		engine.primaryAddress = "";
		int before = store.loadsEntered.get();
		char[] pw = "pw".toCharArray();
		mgr.revealKeys("id", pw);
		assertEquals(XmrError.BUSY, lastError());
		assertNull(mgr.getKeyReveal().getValue());
		assertEquals("no phrase is loaded without the address to compare "
				+ "it with", before, store.loadsEntered.get());
		assertTrue(store.handedOut.isEmpty());
		assertArrayEquals(new char[2], pw);
	}

	@Test(timeout = 90_000)
	public void aBusyWalletThreadIsWaitedForOnlyBrieflyAndWithNothingLoaded() {
		List<Runnable> queued =
				java.util.Collections.synchronizedList(new ArrayList<>());
		XmrWalletManager m = new XmrWalletManager(tmpBase, vault, store, engine,
				Runnable::run, queued::add);
		byte[] spend = keySpend(25);
		store.secret = MoneroReference.phrase(spend).toCharArray();
		engine.primaryAddress = MoneroReference.addressOfSpendKey(spend);
		m.openWallet("id", "pw".toCharArray());
		while (!queued.isEmpty()) queued.remove(0).run();
		assertTrue(m.walletOpen("id"));
		store.handedOut.clear();
		int before = store.loadsEntered.get();
		char[] pw = "pw".toCharArray();
		long started = System.nanoTime();
		m.revealKeys("id", pw);
		long waited = (System.nanoTime() - started) / 1_000_000;
		Event<XmrError> e = m.getError().getValue();
		assertNotNull(e);
		assertEquals(XmrError.BUSY, e.getIfNotHandled());
		assertNull(m.getKeyReveal().getValue());
		assertEquals("nothing secret is held while the wallet thread is "
				+ "waited for", before, store.loadsEntered.get());
		assertTrue(store.handedOut.isEmpty());
		assertArrayEquals(new char[2], pw);
		assertTrue("waited " + waited + " ms", waited < 15_000);
		assertEquals(5_000, XmrWalletManager.KEY_ADDRESS_WAIT_MS);
		while (!queued.isEmpty()) queued.remove(0).run();
		assertNull("an answer that comes after the wait is not used",
				m.getKeyReveal().getValue());
		m.closeSession();
		while (!queued.isEmpty()) queued.remove(0).run();
	}

	@Test(timeout = 90_000)
	public void aWalletThatIsNotOpenShowsNoKeysAndReadsNothing() {
		byte[] spend = keySpend(17);
		store.secret = MoneroReference.phrase(spend).toCharArray();
		engine.primaryAddress = MoneroReference.addressOfSpendKey(spend);
		char[] pw = "pw".toCharArray();
		mgr.revealKeys("id", pw);
		assertNull(mgr.getKeyReveal().getValue());
		assertTrue(store.handedOut.isEmpty());
		assertArrayEquals(new char[2], pw);
		mgr.openWallet("id", "pw".toCharArray());
		store.handedOut.clear();
		mgr.revealKeys("A", "pw".toCharArray());
		assertNull(mgr.getKeyReveal().getValue());
		assertTrue(store.handedOut.isEmpty());
	}

	@Test(timeout = 90_000)
	public void closingTheWalletWipesShownKeysAndTheirEvent() {
		openForKeys(keySpend(18));
		mgr.revealKeys("id", "pw".toCharArray());
		XmrWalletManager.KeyReveal r = shownKeys();
		assertNotNull(r);
		assertNotNull(r.keys);
		assertTrue(mgr.claimKeys("id", r.keys));
		mgr.closeSession();
		assertKeysWiped(r.keys);
		assertNull(mgr.getKeyReveal().getValue());
		assertFalse(mgr.claimKeys("id", r.keys));
	}

	@Test(timeout = 90_000)
	public void aVaultLockWipesKeysNoScreenHasTaken() {
		openForKeys(keySpend(19));
		mgr.revealKeys("id", "pw".toCharArray());
		Event<XmrWalletManager.KeyReveal> e = mgr.getKeyReveal().getValue();
		assertNotNull(e);
		XmrWalletManager.KeyReveal r = e.getIfNotHandled();
		assertNotNull(r);
		assertNotNull(r.keys);
		vault.fireLock();
		assertKeysWiped(r.keys);
		assertNull(mgr.getKeyReveal().getValue());
		assertFalse(mgr.claimKeys("id", r.keys));
	}

	@Test(timeout = 90_000)
	public void closingTheMoneroSectionWipesShownKeys() {
		mgr.bindToSection();
		try {
			openSectionGuard();
			openForKeys(keySpend(20));
			mgr.revealKeys("id", "pw".toCharArray());
			XmrWalletManager.KeyReveal r = shownKeys();
			assertNotNull(r);
			assertNotNull(r.keys);
			assertTrue(mgr.claimKeys("id", r.keys));
			MoneroSectionGuard.close();
			assertKeysWiped(r.keys);
			assertNull(mgr.getKeyReveal().getValue());
			char[] pw = "pw".toCharArray();
			mgr.revealKeys("id", pw);
			assertNull(mgr.getKeyReveal().getValue());
			assertArrayEquals(new char[2], pw);
		} finally {
			MoneroSectionGuard.onClose(null);
			MoneroSectionGuard.close();
		}
	}

	@Test(timeout = 90_000)
	public void keysReadAcrossACloseOrALockAreNeverPublished()
			throws Exception {
		openForKeys(keySpend(21));
		java.util.concurrent.CountDownLatch hold =
				new java.util.concurrent.CountDownLatch(1);
		store.holdLoad = hold;
		Thread t = new Thread(() -> mgr.revealKeys("id", "pw".toCharArray()));
		t.start();
		long deadline = System.currentTimeMillis() + 30_000;
		while (t.getState() != Thread.State.WAITING
				&& System.currentTimeMillis() < deadline) {
			Thread.sleep(5);
		}
		vault.generation++;
		hold.countDown();
		t.join(30_000);
		store.holdLoad = null;
		assertNull(mgr.getKeyReveal().getValue());
		assertEquals(XmrError.SESSION_INVALIDATED, lastError());
		assertEverythingHandedOutIsWiped();
	}

	@Test(timeout = 90_000)
	public void releasingTheKeysWipesThem() {
		openForKeys(keySpend(22));
		mgr.revealKeys("id", "pw".toCharArray());
		XmrWalletManager.KeyReveal r = shownKeys();
		assertNotNull(r);
		assertNotNull(r.keys);
		mgr.releaseKeys(r.keys);
		assertKeysWiped(r.keys);
		assertFalse(mgr.claimKeys("id", r.keys));
	}

	private static final class FakeVaultGate implements VaultGate {
		boolean unlocked = true;
		long generation = 5;
		@Nullable
		Runnable lockListener;

		@Override
		public boolean isUnlocked() {
			return unlocked;
		}

		@Override
		public boolean isLockedNow() {
			return !unlocked;
		}

		@Override
		public long getLockGeneration() {
			return generation;
		}

		@Override
		public void addLockListener(Runnable listener) {
			lockListener = listener;
		}

		void fireLock() {
			generation++;
			unlocked = false;
			if (lockListener != null) lockListener.run();
		}
	}

	private static final class Created {
		final WalletCoin coin;
		final boolean hadPassword;

		Created(WalletCoin coin, boolean hadPassword) {
			this.coin = coin;
			this.hadPassword = hadPassword;
		}
	}

	private static final class FakeStore implements XmrStore {
		final List<Created> created = new ArrayList<>();
		final Object monitor = new Object();
		boolean failCreate = false;
		@Nullable
		char[] secret;
		@Nullable
		Exception throwOnLoad;
		@Nullable
		volatile java.util.concurrent.CountDownLatch holdLoad;
		final java.util.concurrent.atomic.AtomicInteger loadsEntered =
				new java.util.concurrent.atomic.AtomicInteger();
		@Nullable
		String settings;
		int settingsReads;
		@Nullable
		char[] lastCreatePassword;

		@Override
		public String createWallet(WalletCoin coin, String name, char[] mnemonic,
				@Nullable char[] password) throws Exception {
			if (failCreate) throw new Exception("commit failed");
			lastCreatePassword = password == null ? null : password.clone();
			created.add(new Created(coin,
					password != null && password.length > 0));
			String id = "id-" + created.size();
			records.add(new WalletRecord(id, coin, name, 0, true));
			return id;
		}

		@Override
		public char[] loadMnemonicChars(String walletId,
				@Nullable char[] password) throws Exception {
			java.util.concurrent.CountDownLatch hold = holdLoad;
			loadsEntered.incrementAndGet();
			if (hold != null) hold.await();
			if (throwOnLoad != null) throw throwOnLoad;
			char[] out = secret == null ? new char[0] : secret.clone();
			handedOut.add(out);
			return out;
		}

		final List<char[]> handedOut = new ArrayList<>();

		final List<WalletRecord> records = new ArrayList<>();

		@Override
		public List<WalletRecord> listWallets() {
			settingsReads++;
			return new ArrayList<>(records);
		}

		final List<String> deleted = new ArrayList<>();
		boolean failDelete = false;

		@Nullable
		Runnable onDelete;

		@Override
		public void deleteWallet(String walletId) throws Exception {
			if (failDelete) throw new java.io.IOException("delete failed");
			if (onDelete != null) onDelete.run();
			deleted.add(walletId);
			records.removeIf(r -> r.id.equals(walletId));
		}

		@Nullable
		@Override
		public String readSettings() {
			settingsReads++;
			return settings;
		}

		volatile boolean failSettingsWrite = false;

		@Override
		public void writeSettings(String json) throws Exception {
			if (failSettingsWrite) throw new java.io.IOException("settings write");
			settings = json;
		}

		@Override
		public Object settingsMonitor() {
			return monitor;
		}

		private final java.util.Map<String, byte[]> walletSecrets =
				new java.util.HashMap<>();

		@Override
		@Nullable
		public byte[] readWalletSecret(String walletId, String name) {
			byte[] v = walletSecrets.get(walletId + "/" + name);
			return v == null ? null : v.clone();
		}

		@Override
		public void writeWalletSecret(String walletId, String name,
				byte[] value) {
			walletSecrets.put(walletId + "/" + name, value.clone());
		}

		@Override
		public void removeWalletSecret(String walletId, String name) {
			walletSecrets.remove(walletId + "/" + name);
		}

		final java.util.Map<String, String> journals =
				new java.util.HashMap<>();
		boolean failJournalWrite = false;

		@Nullable
		@Override
		public String readSpendJournal(String walletId) {
			settingsReads++;
			return journals.get(walletId);
		}

		@Override
		public void writeSpendJournal(String walletId, String journal)
				throws Exception {
			if (failJournalWrite) throw new java.io.IOException("journal write");
			journals.put(walletId, journal);
		}

		@Override
		public void removeSpendJournal(String walletId) {
			journals.remove(walletId);
		}
	}
}
