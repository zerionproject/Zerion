# Wallet Security Invariants and Threat Model

The invariants future changes to the Bitcoin, Monero and Ethereum wallets and to
THORChain swaps must not break.
Each is enforced by current code; a change that would violate one is a
release blocker, not a refactor.

## Threat model (summary)

- **Device-local, self-custodial.** Keys and seeds live only on the device,
  sealed in the vault. There is no server that holds funds or can move them.
- **Adversaries considered:** a network observer / malicious node (mitigated by
  Tor by default and no silent clearnet fallback); an attacker with the vault master
  key but not the wallet password (mitigated by per-wallet password sealing and,
  for XMR, Store-1); a hostile daemon returning malformed data (mitigated by
  strict parsing that drops bad rows); UI compromise attempting to authorize a
  different transaction than reviewed (mitigated by the signed-review /
  fresh-authorization / fingerprint-bound relay chain); a crash or process death
  mid-operation (mitigated by durable journals and idempotent rebuild-from-seed).
- **Ethereum and swaps, in addition:** one lying, stale or wrong-chain
  JSON-RPC endpoint or THORNode (mitigated by two sources of different
  operators whose answers must agree); a changed router or a vault that is not
  an active THORChain vault (mitigated by the pinned router code hash and the
  vault checks); address poisoning (mitigated by the lookalike check). Two
  sources run by the same party under different names, or two operators that
  collude, are not covered.
- **Out of scope:** a fully compromised unlocked device with the wallet password
  in hand; supply-chain compromise of the pinned, hash-verified native library.

## Cross-cutting invariants

1. **The mutable display name is never cryptographic identity.** `walletId` (the
   vault item id) is the immutable identity; all fund/security state is keyed to
   it. The user-changeable display name must never participate in key derivation,
   KDF salt, KEK, wallet id, file/directory names, native filenames, background
   credentials, address fingerprints, journal or auth-token ownership. For both
   coins the display name is stored in settings and a rename changes only it; the
   id is immutable and the seed is never re-encrypted or migrated. (The vault
   item's content AEAD is bound to the item's fixed creation-time name, a per-item
   value set once and never changed by a rename, so a rename touches no
   cryptography.) Renaming must never change the password that opens a wallet or
   affect any other wallet. BTC and XMR share this rename invariant with no
   per-coin exception; existing BTC wallets keep their current id, which is the
   immutable identity from this version onward.

2. **Tor-only, no silent clearnet.** Wallet network I/O (sync, broadcast, price)
   goes over Tor by default; there is no automatic fallback to clearnet or
   plaintext. A non-Tor path, where it exists at all, is explicit and opt-in.

3. **No logging of wallet data.** No `Log`/`System.out`/`System.err`/
   `printStackTrace`/`println`/native debug traces anywhere in the wallet or
   native code. Secrets never appear in exception messages. The release build
   enforces this (`enforceNoLogs`).

4. **Hostile-daemon trust model.** A malicious daemon or node cannot spend the
   wallet's outputs or make the wallet sign something it did not review; the
   keys never leave the phone. It *can* censor, delay, withhold responses, and
   lie about availability/tip, producing stale or incomplete state. A Monero
   node can also show a payment that does not exist: the wallet library does
   not check the proof of work of the blocks it scans, so a hostile node that
   knows one of the wallet's receive addresses can feed it a made-up block
   with a payment to that address. Such a payment shows as received and counts
   in the balance until the wallet syncs from an honest node, and a send that
   tries to spend it is refused by the network. A payment that matters should
   be checked on a node of your own. A Monero node also answers the fee
   estimate; a prepared send whose fee is above 0.01 XMR, or above 5 percent
   of the amount where that is less (never less than 0.002 XMR), is refused
   before the review (`XmrFeeCeiling`).
   The wallet fails **closed for correctness** (malformed rows are dropped, never
   allowed to fabricate balance/history/a reservation; a send is built against the
   spend wallet's own verified state) and **preserves last-known-good for
   availability** (a transient/invalid/error update never replaces a wallet's
   previously verified balance or history with an empty or degraded one; see the
   last-known-good rule below).

5. **Last-known-good over empty.** A valid, complete update is published; an
   invalid, error, or transient update retains the last known good state plus a
   degraded status indication. A hostile or broken endpoint must never be able to
   turn a wallet with history into an empty wallet. For Bitcoin the baseline is
   the history seen earlier in the same session (`BtcWallet.emptiedAfterHistory`);
   a scan that reports no history where history existed is refused and the last
   verified state stays on screen. The first scan after opening a wallet has no
   baseline and is published as received.

6. **Secret buffers have consistent, non-consuming ownership.** A `char[]`/
   `byte[]` secret is owned by the top-level caller, which wipes it in its own
   `finally`. A callee that needs the value derives from a private copy and wipes
   only that copy and never mutates the caller's buffer. No shared vault/BTC/XMR
   API that does not explicitly advertise consuming semantics may zero a caller's
   input, so a secret can never be unexpectedly destroyed before a later use.
   (This closes the class that caused the rename-seals-under-zeros defect.)

7. **A crash never loses or substitutes a wallet.** Item creation writes content
   before the committing header; rename/delete remove the old item last; and a
   vault master-password change stages the new header to a marker and commits it
   with a single atomic rename, with a reconciliation before every unlock that
   rolls an interrupted change fully back or fully forward. No interrupted
   operation may leave a wallet listed-but-seedless, encrypted under a key the
   live header does not match, or unrecoverable.

8. **A vault export, a vault import and a vault wipe need the vault password
   again.** An open vault is not enough. `VaultManager.exportVault` writes and
   `VaultManager.importVault` adds only for a
   confirmation that `confirmMasterPassword` gave for the typed vault password,
   and the vault settings wipe runs only after `requireMasterPassword`. All
   use the check of the unlock screen: the same counter, the same lockout and
   the same time floor. A confirmation is used once, also by an export whose export password is
   then refused and by an import that is refused, ends with the next lock
   and after 10 minutes, and only the newest one counts. A wrong password
   exports nothing, imports nothing and wipes nothing. A vault export writes
   no wallet entry and a vault import never adds, changes or opens one. Both
   use the one test `VaultManager.isWalletData`, the wallet item type, which
   `WalletStore` gives to everything it writes (wallets, wallet secrets with
   the try counters, wallet settings with the PIN or password hash,
   journals): export leaves these items out of the file, and import skips
   them in a file that has them without decrypting their content. An import
   that the end of the app interrupted in its last step is finished at the
   next unlock, and that step moves no wallet entry either. A file
   made before 3.0.20 holds them and is to be kept as carefully as a
   recovery phrase. Every other item is added
   under its own identifier only when that identifier is free, so no item of
   the vault is replaced. The account wipe, the panic paths and
   the removal of a profile do not go through the vault settings and are not
   changed by this.

9. **A wallet's own password has a floor and its wrong tries are counted.**
   `WalletStore.createWallet` refuses a wallet password of 1 to 5 characters
   for every coin, so create, import, restore, the Ethereum wallet made from a
   Bitcoin phrase and a password change all have the floor of 6. A wallet
   made earlier with a shorter password still opens. Every load of a
   recovery phrase with a wallet password goes through
   `WalletStore.loadMnemonicChars`, which counts a wrong password per wallet
   with `WalletCredentialThrottle` (two free tries, then 1 second doubling up
   to 5 minutes), keeps the count in the encrypted vault as the wallet secret
   `password-tries`, restores it after a restart and clears it on the right
   password. During the delay a try is refused before the password is tested
   and is not counted. The count is raised by one in the vault before the
   password is tested, and a try whose count cannot be written is not made, so
   a lock during the try cannot hide it. Only a failed open of the password
   layer keeps the count: for a locked vault, a damaged file or a prompt that
   was closed the count is put back, unless the vault has locked in between.
   A stored count that cannot be read stands for the two free tries used up,
   and of several stored counts the highest one counts and the others are
   removed.

10. **Wallet screens give nothing to other apps.** Every wallet fragment of
    the three coins forces the screenshot block, whatever the vault setting
    says. On Android 10 and 11 the button that confirms an action refuses a
    press while another window covers any part of the screen: the confirm or
    authorize button of a send of each coin (for Ethereum also speed up and
    cancel), the swap confirm, the prompts that show a recovery phrase or
    delete a wallet, and the vault password prompt and the wipe button of
    the vault settings. Every other touch on a wallet screen is refused only
    under a window that covers the touched spot, as on all screens; a system
    notice at the bottom of the screen therefore blocks only those buttons
    while it shows. From Android 12 the system hides such windows. Paste reads only the plain text of a clip, up to 2048 characters,
    and never asks another app for content. A toast never carries a
    transaction id or a wallet name. On Android 14 and later the recovery
    words and the words of the phrase check are marked as sensitive for
    accessibility, so only a service declared as an accessibility tool reads
    them.

11. **A private key is shown only after the counted password, only when it
    gives the wallet's own address, and it leaves the screen only through
    the clipboard.** The settings of each wallet have a "Show private key"
    row (Monero: "Show private keys") directly under the recovery phrase
    row.
    - *Gate.* The vault and that coin's wallets must be open, and the
      wallet's own password is typed again and tested through the counted
      path (`WalletStore.loadMnemonicChars`, invariant 9), so wrong entries
      on this prompt count toward the same limit as every other entry. A
      Bitcoin or Ethereum wallet without its own password asks for that
      coin's wallets PIN or password instead, through the counted check of
      that credential. The kind of secret that was asked must match what
      the wallet record says: a wallet without a password is not opened by
      any typed wallet password, and the wallets PIN or password does not
      stand in for a wallet password. A Monero wallet without its own
      password gets "not available". The recovery phrase follows the same
      rule: `WalletStore.loadMnemonicChars` tests nothing for a wallet
      without its own password, so the Bitcoin phrase and the Bitcoin
      rename of such a wallet ask for the wallets PIN or password through
      the counted check (`VaultViewModel.revealSeedBySection`,
      `renameBtcWalletBySection`), the Ethereum phrase checks the asked kind
      against the wallet record (`EthViewModel.revealPhrase`), and the
      phrase of a Monero wallet without its own password is not shown
      (`XmrError.NO_WALLET_PASSWORD`), because the Monero wallet manager has
      no counted check of the wallets PIN or password. Giving a Bitcoin
      or Ethereum wallet without a password its first one follows the rule
      as well, because the phrase would then open with the new password:
      the change dialog asks such a wallet for the wallets PIN or password,
      and `VaultViewModel.changeBtcWalletPassword` and
      `EthWalletManager.changePassword` read from the stored record which
      secret they test, the wallet's own password or, for a wallet without
      one, the wallets PIN or password through the counted check. Without
      it nothing is changed. Making an Ethereum wallet from a Bitcoin
      phrase always tests the Bitcoin wallets PIN or password through its
      counted check (`EthWalletManager.reuseBitcoinPhrase`).
    - *What is shown.* Ethereum: the 32-byte private key as `0x` plus 64
      hex digits, and the address. Bitcoin: the account extended private
      key of `m/84'/0'/account'` in the `zprv` form, the derivation path,
      the script type in words (native SegWit, P2WPKH) and the first
      receive address; no key of a single address is shown, and the screen
      says that coins received through Silent Payments are not covered by
      this key. Monero: the secret spend key, the secret view key and the
      primary address.
    - *Check before anything is shown.* The text that will be shown is
      parsed back, the address is derived from it again and compared with
      the wallet's own: for Ethereum with the address saved at creation
      (`EthKeyExport`); for Bitcoin the first receive address derived from
      the decoded `zprv` with the first receive address of the open wallet
      (`BtcKeyExport`; the wallet must be open); for Monero the mainnet
      address built in Java from both keys with the primary address that
      the wallet library reports for the open wallet (`XmrKeyExport`). On
      any mismatch or error nothing is shown and the screen says that the
      private key is not available for this wallet. For Monero the primary
      address is read first, on the wallet's session thread, with a wait of
      at most 5 seconds (`XmrWalletManager.KEY_ADDRESS_WAIT_MS`); the phrase
      is loaded only after the address is there, so nothing secret is in
      memory while the session thread is waited for, and without the
      address nothing is loaded and the screen says that the wallet is
      busy. A Bitcoin answer is taken only by the wallet screen that asked
      and only while the wallet it was asked for is still the open one.
    - *Screen.* `WalletKeyScreen` is a full-screen window that carries the
      screenshot block itself and opens only above a wallet fragment
      (`VaultScreenProtection.isWalletScreen`), whose window is blocked as
      well. Every secret value is hidden until "Show" is pressed and is
      hidden again when the app goes to the background or the window loses
      focus. The Show and Copy buttons refuse covered presses like the
      other confirm buttons of invariant 10, the prompts before the screen
      too. On Android 14 and later the key texts are marked as sensitive
      for accessibility.
    - *Export is copy only.* Each secret value has one Copy button. It asks
      first, then copies through `SecureClipboard.copySensitive` (marked
      sensitive, cleared after 30 seconds). There is no file export, no QR
      code and no share sheet, nothing is written to disk or to a cache,
      and the toast after a copy is a fixed text.
    - *Memory.* The values live in `char[]` (`WalletKeys`) and are
      zero-filled when the screen closes, when the wallet or that coin's
      wallets close, when the vault locks and on `clearSensitiveMemory`; a
      key that no screen has taken is wiped the same way and is never
      published after the close. Copies that cannot be wiped exist while
      the work runs or the value is on screen: the `BigInteger` values of
      the Monero and Bitcoin arithmetic, bitcoinj's key objects, the text
      inside the text view while a value is shown, and the string handed
      to the clipboard. The Monero public key arithmetic is plain
      `BigInteger` code and is not constant time; it runs on the user's
      own phone, only after the password, and its result is accepted only
      when it reproduces the wallet's address.
    - Nothing of this uses the network, and the Monero library, its JNI
      and `NativeMonero` are unchanged.

## Bitcoin invariants

1. **reviewed == authenticated == signed == broadcast.** The transaction the user
   reviews is the exact transaction that is authorized, signed, and broadcast.
   There is no silent reconstruction of a different transaction, change of
   inputs/outputs, fee, or node between review and broadcast.

2. **Pending-input reservation.** Inputs (UTXOs) consumed by a broadcast-but-not-
   yet-confirmed transaction are reserved so a subsequent send cannot select them,
   preventing an accidental double-spend across pending sends. The reservation is
   reconciled against chain state and released automatically only on a definite
   answer (see `BTC_ARCHITECTURE.md`), or by hand, with the wallets PIN or
   password, one hour after the app first saw the payment and only while a
   fresh scan shows all its inputs unspent and the server that took the
   broadcast no longer has it.

3. **A swap deposit is never built on and never ended by silence.** A pending
   transaction with an `OP_RETURN` output (a THORChain swap deposit) holds its
   inputs and every one of its outputs until the deposit has 2 confirmations,
   so no later payment, Payjoin or swap can spend its change while it is
   unconfirmed, and the held change is not part of the spendable balance or
   any maximum. Missing inputs, a missing history entry or a "not found"
   answer, from one server or several and for any length of time, and a
   server's refusal of the broadcast never mark it failed. It becomes failed only when a different transaction that spends
   one of its inputs has 2 confirmations, or when the user stops waiting for
   it by hand as in 2. A later confirmation of the deposit still settles it.

(The BTC networking, receive, and privacy specifics are documented in
`BTC_ARCHITECTURE.md`; the invariants above are the ones that gate changes.)

## Monero invariants

1. **reviewed == post-review-authorized == exact relayed transaction.** The
   reviewed transaction, the fresh Stage-B authorization, and the relayed
   transaction are the same signed object, bound by a fingerprint compared on the
   single serialized relay operation. A journal write failure means no relay.

2. **ZVault compromise alone cannot obtain XMR spend authority (Store-1).**
   Decrypting the vault tier yields only the spend-keyless background wallet.
   Spending requires the wallet password to open `w.keys`.

3. **A Zerion-originated spend never displays its funds as safely spendable.**
   Because the background (view-only) wallet cannot compute key images, the inputs
   of a Zerion send are reserved from the displayed spendable balance until the
   spend has positively converged into the background cache. The reservation is
   the full consumed-input total, is released only on positive convergence (never
   on history observation, never on a timeout), is never double-subtracted, and is
   re-activated after a rescan. Over-reservation (showing less) is acceptable;
   under-reservation is not.

4. **A same-seed external spend is reconciled before its funds can be spent, at
   the latest at the next send.** A view-only wallet cannot compute key images, so an output that a
   different wallet holding the same seed has spent stays unspent in the view
   cache. Zerion reconciles this with the supported wallet2 mechanism: the
   background wallet records the spending transaction as a plausible spend in the
   background cache, and whenever the spend wallet is opened with the wallet
   password (on every send, whose spend session is the spend wallet, and on a
   password open that has to build or migrate the view files) wallet2 runs
   `process_background_cache_on_open` to replay that plausible spend with the
   spend key present, resolve its key image and mark the output spent; the store
   regenerates the background cache with the spent flag, so the reopened view
   excludes it. The ordinary open of a wallet whose view files exist only checks
   the wallet password against the sealed recovery phrase and opens the view
   wallet; it does not open the spend wallet, so between two sends the displayed
   balance can still count an output that another wallet with the same seed has
   spent. This is local (no daemon) and transient (the spend key is wiped
   immediately after), so Store-1 holds. It is best-effort and fail-safe: on any
   failure the displayed balance is never increased and the next send retries.
   The reconciliation also converges any own send the spend wallet now reports as
   outgoing, so the same debit is never subtracted twice, and it re-runs after a
   rescan (the plausible spend is re-scanned and re-reconciled), so a spent
   output can never reappear as spendable. A double-spend was never possible in
   any case: a Zerion send opens the spend wallet, which holds the key
   images. The daemon-based `export_key_images` / `import_key_images` round-trip
   is an available future hardening, not a correctness dependency.

5. **Every Zerion-originated outgoing transaction is permanently discoverable,
   while the local metadata exists.** The exact txid/amount/fee known at signing
   are persisted durably and shown as an outgoing history row that survives
   restart, in-place rescan, recovery and rename, merged with and deduplicated
   against canonical history. This is *local-metadata* recovery: a clean install
   holding only the seed recovers funds and incoming history but cannot
   reconstruct historical outgoing destinations or exact local send metadata, as
   the chain does not encode them recoverably.

6. **Rescan/recovery cannot silently skip historical blocks.** A restored or
   rescanned wallet scans from its stored early height (from a versioned, always
   conservatively-early checkpoint table), not the daemon tip; the
   recovering-from-seed marker prevents wallet2's new-wallet fast-forward, and a
   daemon may refine progress but never move the scan start later than this bound.

7. **Native boundary is fail-closed and typed.** See `XMR_JNI_CONTRACT.md`:
   opaque handles, kind/parent checks, typed error sentinels (long accessors
   `NLONG_ERR`, history/txids null-on-error, booleans fail-closed), exception
   guards, secret wiping, single-executor ownership.

## Ethereum invariants

Details in [ETH_ARCHITECTURE.md](ETH_ARCHITECTURE.md).

1. **reviewed == authorized == signed == broadcast.** `EthSendGate` holds one
   authorization, valid for 30 s and usable once. At consume time each signed
   transaction is verified again against its plan step and the
   `EthSendFingerprint` (SHA-256 over the plan, every step and every signed
   hash) is recomputed and compared in constant time. A vault lock, a new
   authorization or a timeout invalidates it, and nothing else is broadcast.

2. **The signer is the wallet.** Before signing, the address is re-derived from
   the phrase and must equal the plan's sender; after signing, the sender
   recovered from each signature must equal it too (`EthKeys.sign`).

3. **Journal before broadcast.** Every signed transaction is written to the
   journal as `SIGNED`, read back and compared, before any
   `eth_sendRawTransaction`. A failed write means no broadcast.

4. **A nonce is never reused by accident.** A new plan starts at or above the
   local floor (one above every nonce the journal has not marked `NOT_SENT`)
   and is refused if any other record holds one of its nonces. With no unmined
   record the two sources must agree exactly on the mined count and on the
   pending count; the plan starts at that pending count, and when the readings
   differ the review is refused and nothing is signed, so one source can
   neither push the nonce above a gap nor pull it onto a nonce that is used.
   With an unmined record the plan starts at or above the higher pending
   reading. The only plan below the local floor is one that fills a gap under
   an unmined record: both sources must agree exactly on the mined and the
   pending count, the two counts must be equal and below that record's nonce,
   the nonce taken must carry no record other than `NOT_SENT`, and the record
   above must still be unmined when the plan is sent. Only a speed-up or
   cancel reuses a nonce,
   only for an unmined record with no mined sibling, and only with both fees
   raised by at least 12.5 percent.

5. **Two agreeing sources.** Every balance, nonce, contract code, receipt, log
   and simulation comes from two endpoints of different operators that both
   answered chain id 1, with heads at most 3 blocks apart, and the values must
   be equal (nonces may differ only by the wallet's own unmined transactions
   plus 2). The only exception is the user's own onion node, which is trusted
   alone unless its cross-check is on. A disagreement produces no value; the
   last known good value stays on screen marked as not confirmed.

6. **Broadcast goes to a third operator.** A transaction is sent only to the
   send endpoint, and only when its operator differs from every read source.

7. **Tor only.** All Ethereum, THORChain and price traffic goes through
   `TorHttp`, which refuses to connect without a SOCKS port. Plain HTTP is
   allowed only to `.onion` hosts. There is no non-Tor mode.

8. **Bounded fees and shape.** Every transaction is EIP-1559 type 2 on chain
   id 1 with no contract creation; a plan has at most 4 steps with consecutive
   nonces. Each step is refused above a 50 gwei tip, a 500 gwei max fee, a
   0.05 ETH fee cap or its gas cap (exactly 21,000 for plain ETH and cancel).

9. **Exact approvals only.** An approval is for 0 or exactly the amount it
   serves, and its spender must be the allowed THORChain deposit router. An
   unlimited approval is never built.

10. **Pinned tokens only.** Only the pinned DAI, USDT and USDC contracts are
    used, each after its code, `decimals()` and `symbol()` have been checked
    through both sources. A USDT transfer or deposit is refused when the
    contract is paused, deprecated or upgraded, charges a fee, or lists either
    party as blocked, or when that cannot be read. A USDC transfer or deposit
    is refused when the contract is paused or lists either party as
    blacklisted, or when that cannot be read. Every token marked as issuer
    controlled must have such rules, or the guard class does not load.

11. **Forbidden destinations.** A send to the zero address, the own address, a
    pinned token contract or a THORChain router is refused; a lookalike of a
    known address needs its last 8 characters retyped.

12. **Identity.** A rename changes only `eth.<id>.nm`. A change of the wallet's
    own password is the only operation that changes its id, and it moves the
    journals, settings and fee baseline under a marker that is completed or
    rolled back after a crash.

## THORChain swap invariants

1. **Two independent THORNodes.** A swap needs two endpoints that differ in URL
   and operator, each read with its own Tor isolation tag. With one endpoint
   there is no swap.

2. **No swap during a halt.** Both nodes must show the chain's inbound address
   neither halted nor paused, and no global, trading, chain, signing or
   solvency halt in mimir, a solvency halt of one vault for that chain
   included. `HALTTRADING`, `HALTSIGNING`, `HALTCHAINGLOBAL` and
   `HALTTHORCHAIN` with any value other than 0 stop every pair, and so does
   `NODEPAUSECHAINGLOBAL` while the node's height is below its value. The
   state is read and checked before any quote is requested. The two nodes'
   heights must be within 20 blocks.

3. **Vault and router.** The inbound vault must be an active (not retiring)
   vault on both nodes, not marked compromised in mimir on either node, and
   have no code on Ethereum. A vault that a node lists without its key cannot
   be matched against the compromised marks and is refused. The router must
   be the same in both quotes and
   both inbound records, be on the allowlist and have the pinned code hash.

4. **Agreement and limit.** The two expected outputs are within 150 basis
   points; the memo is built on the phone from the lower one minus the chosen
   tolerance and must be compatible with both nodes' memos.

5. **Expiry.** Each quote's expiry lies between 300 s and 1,200 s ahead; the
   deposit expiry is the earliest of both and at most 900 s ahead. Confirm is
   refused more than 60 s after the check or less than 60 s before expiry, and
   a sped-up deposit must still be inside the deposit window.

6. **The swap is in the signature.** The `SwapPlan` fingerprint is part of the
   Ethereum send fingerprint, and `ThorRouter.checkPlan` decodes every step
   back to the exact vault, asset, amount, memo, expiry and value before
   authorization.

7. **Fee as shown, receiver as checked.** A swap with a fee carries exactly 50
   basis points, the quoted affiliate fee must be at most 1.1 times that
   share (and above 0 from Ethereum; from Bitcoin a reported 0 passes), and
   the review shows the worst-case minimum after that fee. The receiver is
   the THORName `zerionproject` only when both nodes
   have just resolved it, with equal answers, to the pinned owner
   `thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw` and with at least 100,800
   blocks left before it expires; the lookup uses the same two nodes and
   isolation tags as the quote. Otherwise an Ethereum-origin swap carries that
   same pinned address as the receiver and a
   Bitcoin-origin swap carries no fee, as it does when the memo with the name
   does not fit in 80 bytes with the same asset field as without a fee. The
   fee never blocks a swap: the lookup is one attempt of at most 15 s per
   node, made before the reads that start the review's 60 s. The choice is made
   before the review; a node memo must carry exactly the chosen receiver and
   share; and when the name check at confirm or at the Bitcoin recheck would
   lead to another choice, the step is refused and nothing is signed.

8. **One swap at a time per wallet.** A swap is refused while any earlier
   transaction of the source wallet is unmined.

9. **Record before send.** A `PREPARED` swap record with the transaction hashes
   is written before the deposit is sent, and confirm re-reads both nodes
   (same endpoints, the higher height above the review's higher height and
   both within 20, vault and router unchanged, both chains running, both
   pools `Available` and not `trading_halted`, the same fee receiver by the
   name check, the destination not an address of the network, an entered
   Ethereum address still without code) before it authorizes.

10. **A Bitcoin deposit is one fixed payment.** It pays a quoted vault that
    both nodes list as an active Bitcoin vault (never a retiring or inactive
    one, never one marked compromised), carries the memo in one
    `OP_RETURN` output of at most 80 bytes, uses confirmed coins only and
    signals no replacement (sequence `0xfffffffe`). It pays at least the higher
    of both nodes' quoted and inbound fee rates, which must be at most 100
    sat/vB, and never more than 100 sat/vB.

11. **A broadcast deposit never reads as not sent.** Once any byte of the
    deposit reached a server, the swap record is `SENT` or `UNCLEAR`, never
    `NOT_SENT`, even when the server refused it with a definite reason: a
    refused deposit stays possibly sent and held like an unclear broadcast. A
    swap record moves to `NOT_SENT` from the Bitcoin side only when no byte of
    the deposit reached any server, or a conflicting spend of its inputs has 2
    confirmations. Stopping the wait for a deposit leaves its swap open
    (`UNCLEAR`) and still checked, and a deposit that confirms later moves its
    swap back to `SENT` whatever its local state was.

12. **Only what both nodes offer.** An asset can be received only when both
    nodes list its pool under the same name as `Available` and not
    `trading_halted`, on a chain the app knows and that runs on both nodes
    (`THOR.RUNE` needs the THORChain chain running). The list is read when the
    form opens and is never trusted later: quote and confirm check the pool
    and the chain again.

13. **The destination is checked on the phone, for its own chain.** Every
    entered address passes `SwapAddress.check` for the chain of the asset
    before any request leaves the phone and again when the memo is built:
    version bytes, lengths, prefixes and checksums per chain, ASCII only, no
    address of another chain, no zero address, no pinned router or token
    contract, no module account of the network on THORChain, and on Solana
    only a point on the Ed25519 curve that is not a pinned program or token
    mint id. Case-sensitive forms reach the memo byte for byte. A text that
    cannot be checked is refused; there is no fallback that passes it on. An
    EVM address without a checksum needs the user's explicit confirmation
    before each quote; the confirmation is used up by the next quote request
    and dropped on lock and on sign-out of the wallet section. An entered
    Ethereum address that has code is refused when the swap pays from an
    Ethereum wallet, at the review and again at confirm; where the code
    cannot be read the review says so.

14. **The memo maps back exactly.** `ThorMemoParser.verifyOwn` reads the built
    memo back and requires the same asset, the same destination string, the
    same limit and the same fee fields. A node's memo must name the same asset
    (full name, a pinned short code, the chain and symbol when only one pool
    matches, or a unique contract tail of at least 10 characters) and the same
    destination. A memo over 250 bytes from Ethereum or 80 bytes from Bitcoin
    is refused and never truncated.

15. **Never to the network's own addresses.** A destination equal to an
    inbound address, a router, a vault address of any status or a pool token
    contract that either node reports, on any chain, is refused at quote and
    at confirm.

16. **A scanned code gives an address and nothing else.** `SwapQr` accepts a
    bare address or a URI of the chosen chain whose address passes the chain's
    check; it refuses other schemes, other chain ids, paths and codes that ask
    for a memo or tag (any key that contains `memo` or `tag`, or is `dt`),
    also when the key is hidden by escapes, spaces or dashes, and a query
    that is not `key=value` pairs. It never reads an
    amount. Pasted text goes through the same reader and is never cut. The
    clipboard is read only on the user's tap.

17. **An entered address is shown whole and named as entered.** The review
    shows the asset with its chain, a token's full pool identifier and the
    whole destination address before the password, and for an entered address
    the warning that the payout cannot be brought back. For such a swap the
    history says that the network sent the payout, not that it arrived.

18. **In-app swaps keep their form.** For a swap into one of the user's own
    wallets the memo, the swap fingerprint and the journal bytes are built as
    before, and only the affiliate field of the memo and of the fingerprint
    follows invariant 7; a journal is written in the wider format only when it
    holds a record that needs it, and both formats are read.

19. **A refusal by the network is said as one.** A quote that both nodes
    refuse ends the swap with a plain message and nothing sent; a refusal by
    one node only is a disagreement. The node's text is never shown and never
    decides anything.
