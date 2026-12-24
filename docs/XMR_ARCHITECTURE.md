# Monero (XMR) Wallet Architecture

Current shipping architecture of the Monero wallet in the Zerion vault. Every
statement here is verified against the production implementation; where a feature
is intentionally absent it is called out as such rather than described as if
present.

Primary code: `zerion-android/src/main/java/com/professor/zerion/android/vault/wallet/xmr/`,
the UI in `vault/ui/Xmr*.java`, and the native JNI boundary in
`packaging/monero-android/jni/zmonero.cpp` (built into `libzmonero.so`). The
native layer wraps Monero `wallet2_api`, pinned to v0.18.5.5 (commit
`618450bc`); see `packaging/monero-android/PROVENANCE.md`. Shared ZVault behavior
is in `WALLET_ARCHITECTURE.md`; this document covers Monero specifics.

## Storage layers and the Store-1 invariant

A Monero wallet in Zerion is a two-layer construction on disk, both derived from
the single 25-word seed. The seed is the ultimate recovery secret; the spend
keys derived from it are themselves fund-critical whenever they are present in
memory (only during a transient spend session), which is why the spend wallet is
opened only to send and closed immediately after.

- The **seed** is sealed as a vault item under the wallet password (see the
  security-invariants doc for the vault AEAD/KDF). It is never written to disk in
  the clear and is wiped from memory after use.
- The **spend wallet** — files `w` and `w.keys` — holds the spend key. `w.keys`
  is encrypted with a main-file password derived from the wallet password via
  Argon2id (`XmrWalletKek.deriveMainFilePassword`), so opening the spend wallet
  requires the wallet password.
- The **background (view-only) wallet** — files `w.background` and
  `w.background.keys` — holds only the view key. Its keys file is encrypted under
  a separate random, vault-tier background credential (not the wallet password).
  It is produced from the spend wallet by Monero's background-sync mechanism
  (`wallet2::setup_background_sync` / `store_background_cache`).

**Store-1 invariant:** decrypting the vault tier alone (the background
credential) yields a spend-keyless wallet. Obtaining spend authority requires the
wallet password to derive the main-file key and open `w.keys`. A compromise of
the vault master key without the wallet password cannot spend XMR.

**Persistent sync cache.** The native wallet files (`w`, `w.keys`,
`w.background`, `w.background.keys`) are the wallet2 scan cache and keys, stored
in the wallet's live directory keyed by the immutable wallet id. They are bound
to the wallet identity (address fingerprint), so a cache that does not match the
opened wallet is rejected rather than trusted. Deleting a wallet overwrites and
removes these files (application-level secure delete), so deletion is more than
a de-listing. This is a logical erasure: it does not guarantee physical flash
erasure beneath the filesystem, nor removal from any backup or export made
earlier. The cache is derived state: it can always be rebuilt from the seed,
which is why a rescan can discard and rebuild it without risk.

## Runtime model

The ordinary wallet view runs against the **background (view-only) wallet**:
opening a wallet for viewing (`openWalletForView`) and the sync loop
(`XmrSyncManager`) use `w.background`, so day-to-day balance and history display
never bring the spend key into memory. The background wallet file is opened with
the vault-tier credential. The wallet list asks for the wallet password before
it opens a wallet (every wallet has one: create and import refuse an empty
password): the app checks the password by decrypting the sealed recovery
phrase, wipes the phrase at once and then opens only the background wallet. The
spend wallet is not opened for this. The prompt is a gate in the app, not a
second layer of encryption on the view files: the view files open with the
vault-tier credential, and the vault home row shows the balance last seen in a
synced open wallet, which is kept in the vault, without the wallet password.

The list shows a wallet screen only for an open that this list asked for. A
send announces no open, and the announced open is forgotten when the session
closes, when the Monero wallets are locked and when the vault locks, so an
earlier announcement cannot show a wallet screen later. Leaving the wallet
screen by the back arrow, by system back or because the screen is removed closes
the view session and stops the sync loop; a screen rotation and showing the
recovery phrase from that screen do not. The receive address and the receive
list are served only while the session of that wallet is open
(`XmrWalletManager.walletOpen`). A wallet counts as closed from the moment its
close is asked, before the session thread has saved and closed the wallet file,
and the wallet screen draws its balance, history and receive address only while
`walletOpen` holds. Each open that the list asks for carries its own number, and
the list takes only the answer to the open it asked last; an open whose prompt
was closed, or whose list was left, while its password was checked is closed
again.

The recovery phrase of an existing wallet is shown only from its wallet screen,
after its wallet password is typed there while that wallet is open. The prompt
stays up with a progress mark while the password is checked. When the check
ends, the phrase is kept in memory for the phrase screen only if the same wallet
is still open in the same session as when the request was made; otherwise it is
wiped at once and nothing is announced. The wallet screen shows the phrase
screen only for a request it made in this visit while its prompt is still up and
the wallet is open; any other announcement is dropped and the kept phrase is
wiped. The phrase screen takes the kept phrase once and only while that wallet is
open. The wallet list shows a phrase screen only for a wallet it has just created
itself, and drops and wipes any other. A kept phrase from a reveal, and its
announcement, are wiped when the wallet session closes (leaving the wallet
screen, opening another wallet), when the Monero wallets are locked and when the
vault locks. The phrase of a newly created wallet is kept for its backup screen
until that screen takes it, the Monero wallets are locked or the vault locks. A
kept phrase older than ten minutes is not handed out and is wiped when it is
next asked for.

"Show private keys" in the wallet settings shows the secret spend key, the
secret view key and the primary address of the open wallet
(`XmrWalletManager.revealKeys`). The wallet library and its JNI are not asked
for a key and are unchanged. The keys are derived in Java from the stored
25-word English phrase, read with the wallet password through the counted path:
`MoneroSeedWords` turns the words into the 32-byte spend key (words matched by
their first three letters as the wallet library does, capital letters read as
lower case, three words per four
bytes, the 25th word checked with CRC32 over the prefixes, and the result
encoded again and compared with the words), `MoneroKeyMath` reduces it modulo
the group order, takes the view key as Keccak-256 of the spend key modulo the
group order, multiplies both by the base point and builds the mainnet address
(network byte `0x12`, both public keys, four checksum bytes, Monero's Base58).
`XmrKeyExport` returns the keys only when that address equals, character by
character, the primary address the wallet library reports for the open wallet
(`address(0, 0)`). That address is read first, on the session thread, with a
wait of at most 5 seconds; the phrase is loaded only once the address is there,
and without it nothing is loaded and the request ends as busy. A phrase in another language, a phrase with a seed offset, a
wallet without its own password or any mismatch gives "not available", and
nothing is shown. The curve arithmetic is `BigInteger` code and is not constant
time. The keys follow the rules of the revealed phrase above: they are
announced only while the same wallet is open in the same session, handed to the
wallet screen that asked, and wiped when the wallet session closes, when the
Monero wallets are locked and when the vault locks. The wallet screen remembers
whether its password prompt asked for the phrase or for the keys, and an answer
of the other kind is wiped without touching the prompt.

The recovery phrase of a wallet without its own password is not shown
(`XmrError.NO_WALLET_PASSWORD`): for such a wallet `loadMnemonicChars` tests no
password, and the wallet manager has no counted check of the Monero wallets PIN
or password to ask instead. Every Monero create and restore screen requires a
wallet password.

The English word list (`MoneroWords`, 1626 words) is the list of
`src/mnemonics/english.h` at the pinned Monero commit named in
[packaging/monero-android/PROVENANCE.md](../packaging/monero-android/PROVENANCE.md).
`MoneroWordsTest` pins the number of words, the unique three-letter prefixes
and the SHA-256 of the list written one word per line
(`eaa6bce7dd92f4d6dd74f224264e0ef4ad21095d68ec77616b26ceb599baf4f7`).

A **transient spend session** is opened only when the user sends. It opens the
spend wallet `w` with the wallet-password-derived key, builds and relays exactly
one transaction, and is closed immediately. The spend wallet is opened only for
this operation and for the local reconciliation described below.

On vault lock, the session is invalidated: the sync loop is stopped, the pending
recovery-phrase hand-off is wiped, any in-flight send authorization is
invalidated, and the native handles are closed on the session executor. A lock
wins every race at the state and authorization level: no scan result is
published and no send is authorized after the lock. Native teardown ordering is
governed separately by the session executor and the interrupt lock described in
the JNI contract.

## Send

The send path is a state machine (`XmrSendFlow`) with no UI as a security
authority. One send proceeds:

1. **Stage A — authenticate to open the spend wallet.** The wallet password
   derives the main-file key and opens `w`.
2. **Review from the exact signed transaction.** The transaction is built and
   signed (not relayed); the amount, final fee, dust and txids shown for review
   are read from that exact prepared transaction, never guessed. The consumed
   input total (amount + fee + change) is read for the reservation.
3. **Stage B — fresh per-transaction authorization.** A second, fresh
   authentication produces a single-use token bound to the snapshot fingerprint,
   ownership, session epoch and lock generation.
4. **Serialized relay.** On one session-executor operation: re-validate against
   the live native object, compare the fingerprint to the authorized one, consume
   the authorization once, capture the connected relay endpoint, write the
   durable spend journal, and only then relay the same prepared transaction.
   There is no thread or UI gap between final validation and the journal + relay,
   and no silent reconstruction of a different transaction or node.

**Pending / balance overlay.** On relay (success or uncertain), a durable record
(`XmrPendingSend`) is written with the exact txids, amount, fee, net debit and
consumed-input total. It drives two independent lifetimes:

- **Balance reservation.** The displayed spendable balance is reduced by the
  consumed-input total until the spend has *converged* into the background cache
  (the spend wallet's post-relay state written back via `store_background_cache`,
  after which the background balance itself excludes the spent outputs). The
  reservation is released only on positive convergence, never on history
  observation, and is never double-subtracted. The reserved value is the full
  consumed input, not the net debit, because a view-only wallet still counts the
  spent inputs and re-scans the change output.
- **Outgoing history row.** The record is permanent outgoing history (see below).

**Reconciliation.** The spend journal is reconciled against canonical history to
resolve or quarantine an uncertain relay. A definitively unresolved journal
quarantines further spends until cleared.

## External-spend reconciliation

A view-only wallet cannot compute key images, so an output that a **different
wallet holding the same seed** has spent stays unspent in the view cache and
would be shown as spendable. Zerion reconciles this with the supported wallet2
mechanism rather than a parallel representation:

- The background wallet scans the chain over Tor as normal. wallet2 records a
  transaction that spends one of its outputs (matched by global output index,
  not key image) as a *plausible spend* in the background cache
  (`m_background_sync_data`), and the periodic cache store persists it.
- The replay runs whenever the spend wallet is opened with the wallet password.
  That is on every send, where the spend session opened for the send runs it
  before the transaction is built (`reconcileExternalSpendsOn`), and on a
  password open that has to build or migrate the view files
  (`reconcileExternalSpends`, with no view session holding the cache). The
  ordinary open of a wallet whose view files exist checks the wallet password
  against the sealed recovery phrase and opens only the view wallet: it does not
  open the spend wallet and does not run the replay. Opening the spend wallet
  runs wallet2
  `process_background_cache_on_open`, which replays those plausible spends with
  the spend key present, resolves each key image and marks the
  externally-spent outputs spent. Storing the spend wallet regenerates
  `w.background` carrying the spent flags (a store on the CustomPassword main
  wallet updates the background cache), so the reopened view excludes them.
- This is **local**: no daemon is contacted for the reconciliation, and the
  spend key is in memory only for this transient step, gated by the main-file
  password derived from the wallet password. Store-1 holds — vault-tier access
  alone still cannot open the spend wallet. The step is best-effort: on any
  failure the cache is left unchanged and the displayed balance is never
  increased, and the next send retries.
- The same store also incorporates any of Zerion's own sends the view has since
  scanned, so every pending send the reopened spend wallet authoritatively
  reports as outgoing is converged there. Its reservation is released exactly
  once, so a send whose relay-time convergence failed is released when its spend
  genuinely lands and the same debit is never subtracted twice. An external
  spend carries no pending record, so it only ever reduces the raw balance via
  the resolved spent flag.
- Correctness across a rescan: a rescan rebuilds the cache from the seed and
  re-activates every reservation (`deconvergePendingSends`); the background
  wallet re-scans the external spend and re-records the plausible spend, and the
  next send re-reconciles it, so no stale spent-state can outlive a rebuild and
  no already-spent output reappears as spendable.
- The daemon-based alternative (`export_key_images` on the spend wallet →
  `import_key_images` with `check_spent`, which queries `/is_key_image_spent`)
  is the mechanism for a wallet with no scanned background cache to draw on; it
  requires a trusted daemon and is not the path this separate-file layout is
  built around. It remains available as future hardening, not a correctness
  dependency.

## History

- **Incoming** transactions are detected by the view key and appear in canonical
  wallet2 history as they are scanned.
- **Outgoing** transactions cannot be reconstructed by a view-only wallet (it
  cannot compute key images to recognise its own spends; after a mined send it
  only sees the change return, and after a rescan it has no knowledge of past
  sends at all). Zerion therefore treats its own record of each send as locally
  authoritative, permanent outgoing history. `XmrWalletManager.mergeOutgoingHistory`
  shows one outgoing row per txid using the exact locally known amount and fee,
  enriched with canonical height/confirmations/mined state once the chain has
  observed the txid, and suppresses the canonical row for that txid (which a view
  wallet would otherwise surface only as the change coming back in). Rows are
  deduplicated by txid, newest first.
- Outgoing history **survives restart** (records reloaded on open), **rescan**
  (records are re-activated, never deleted) and **rename** (records are carried
  over and re-bound to the new wallet id). History is published every sync cycle,
  so rows appear while scanning, not only at full sync.

## Receive

Receiving uses fresh Monero **subaddresses** (never the primary address). The
issued receive index is tracked crash-safely in a durable ledger
(`XmrSubaddressLedger` / `XmrReceiveJsonStore`); a pool of subaddress strings is
pre-generated at open time. wallet2's default subaddress lookahead is 50 major x
200 minor, so a clean seed restore rediscovers previously used subaddresses from
the seed and chain alone, without depending on the local receive-index metadata.

## Restore and rescan

- **Date to height (versioned checkpoints).** A chosen calendar date maps to a
  restore height via `XmrBirthday.heightForDate`, which extrapolates from the
  nearest entry in a versioned table of trusted (timestamp, height) checkpoints
  using Monero's target block time, minus a safety margin that **grows with the
  extrapolation distance**. The governing invariant is *false-early is acceptable,
  false-late is not*: the growing margin guarantees that accumulated block-rate
  drift over long ranges can never place the scan start after a transaction on the
  requested date. A verified checkpoint is appended each release so the
  extrapolation distance stays small; the single fixed-anchor extrapolation it
  replaced could drift late for dates far from the anchor.
- **Recovering-from-seed marker.** A freshly restored/rescanned background wallet
  is stored with `watch_only == false`, so wallet2's `isNewWallet` would classify
  it as new and its `doInit` would fast-forward the refresh height to the daemon
  tip on connect, silently skipping all history before now. The sync loop marks
  the wallet recovering-from-seed (`setRecoveringFromSeed(true)`) before each
  connect, which keeps the stored early height in place so the scan starts there.
  (The public `setRefreshFromBlockHeight` cannot repair this after connect — it
  is a no-op on a background wallet — so the height is preserved through the
  connect, not corrected afterward.) Source-verified lifetime: `m_recoveringFromSeed`
  is read only by `WalletImpl::isNewWallet` (which gates the one `doInit`
  fast-forward) and touches nothing in refresh, cache, reconnect, hash handling or
  output scanning, so setting it before every connect is benign and needs no
  explicit clear — a daemon may refine progress but never move the start later
  than this locally trusted bound.
- **Background cache rebuild.** A rescan re-seals the wallet from the seed at the
  new height and regenerates the background cache from the spend wallet. Because
  changing the birthday regenerates the background cache from the spend wallet,
  and the spend wallet's keys are sealed under the wallet password (Store-1), a
  rescan legitimately requires a single, scoped wallet-password prompt (entered
  once in the rescan dialog, returning directly to sync — not a full re-login).
- **History while scanning.** History is published every cycle; found rows appear
  progressively.

## Networking

Sync and relay are **Tor-only** by default: the sync loop connects only to the
configured onion nodes over the local SOCKS proxy and never falls back to
clearnet; when no node connects the state is OFFLINE, never an endless spinner
and never a direct connection. Node selection (`XmrNodeConfig`) has four tiers:
**OWN** (the user's own node, best privacy, used exclusively), **VETTED** (the
Zerion-vetted onion node set, the default, never marked "trusted"), **CUSTOM**
(user-added remote nodes over Tor), and **DIRECT** (an explicit clearnet node,
reduced privacy, exclusive and opt-in behind a warning). The vetted onion node
set is defined in code, not in configuration. Failover is sequential and
bounded. Among the vetted nodes the one tried first is drawn at random once
per app start with a secure random source (`XmrNodeSelector.vettedOrder`), so
default users do not all start at the same node; the others follow in the
listed order, and an own, custom or direct node choice is untouched. A daemon
cannot spend the wallet's outputs or make the wallet sign something it did not
review. It can censor, delay, withhold responses, and lie about
tip/availability, producing stale or incomplete state; against that the wallet
fails closed for correctness and preserves the last known good balance/history
rather than replacing it with an empty or degraded one on a transient error.
A daemon can also show a payment that does not exist. The wallet library does
not check the proof of work of the blocks it scans, so a hostile node that
knows one of the wallet's receive addresses can feed it a made-up block that
pays to that address. Such a payment shows as received and counts in the
balance until the wallet syncs from an honest node; a send that tries to spend
it is refused by the network. Check a payment that matters on a node of your
own. A daemon also answers the fee estimate, and the wallet library uses it.
A prepared send is refused before the review when its fee is above 0.01 XMR,
or above 5 percent of the amount where that is less, with a floor of 0.002 XMR
so that small payments still work (`XmrFeeCeiling`, checked in
`XmrSendSnapshot` and again before relay); Max is held to the same rule and
does not shrink the amount to fit such a fee. An incoming payment whose unlock
time set by the sender is still ahead (a block height above the chain height,
or a clock time more than 120 seconds ahead) shows as locked, not as
confirmed (`XmrTxInfo.lockedBySender`); what can be spent is still what the
wallet library reports as unlocked.

Tor and TLS are separate properties. The Tor path is a SOCKS5 proxy
(`socks5://` from `XmrTorIsolation`) that hands the daemon hostname to Tor as a
domain name, so the connector never resolves it locally, and a proxy failure
fails the connection rather than downgrading to a direct socket. Tor hides the
client origin from the daemon; it does not authenticate the daemon. The pinned
wallet library ignores the shim's `use_ssl=false` and autodetects TLS with a
verify callback that accepts any certificate (see
`packaging/monero-android/PROVENANCE.md`), so for every node that is not an
onion the TLS layer authenticates nothing, whatever the mode:

- **Onion nodes** (the vetted set and any onion OWN or CUSTOM node) are
  authenticated by Tor itself: only the holder of the onion key can answer.
- **OWN or CUSTOM nodes given as a public IP address or hostname** go through a
  Tor exit relay, and a malicious exit could answer in the node's place with a
  daemon of its own (the hostile-daemon class: hiding or delaying
  transactions, a stale tip, watching decoy selection; never key loss or a
  forged spend). The app refuses such a node unless the user accepted a
  warning that says exactly this for that node: the acknowledgement is stored
  per node address (`XmrNodeConfig.unverifiedAcks`), the address dialog says
  that only onion addresses are authenticated, and such a node can never be
  marked trusted (`XmrNode.parse` clears the flag and the dialog refuses it).
  A node without an acknowledgement is not used: a node saved before this
  rule existed is reported as paused, once, in a dialog that offers to review
  and confirm it, to keep using the vetted onion set, or to stop Monero sync,
  and the node settings say which of these is in effect
  (`XmrNodeConfig.pausedNode`, `stopWhenPaused`; `XmrNodeConfig.isAllowed`,
  `XmrNode.isUnverifiedOverTor`, `XmrUnverifiedNodeTest`,
  `XmrNodeHardeningTest`).
- **OWN or CUSTOM nodes on a private address** (RFC 1918, loopback, link-local,
  IPv6 unique-local, `localhost`) need no acknowledgement, but Tor does not
  connect to internal addresses, so such a node does not work over Tor; a
  node on the user's own network needs Direct mode, and the address dialog
  says so.
- **DIRECT** nodes skip Tor and are reached with the same unauthenticated
  TLS; DIRECT is labeled reduced privacy and kept opt-in behind its own
  warning.

A numeric address is parsed as an IP literal by the app's own parser, with
no resolver: IPv4 needs four decimal parts without leading zeros, IPv6 needs
eight hexadecimal groups or one `::`, and anything else that ends in a
numeric label or contains a colon is refused, so a malformed literal is never
handed to a resolver as a hostname (`XmrNode.parseIpv4`,
`XmrNode.parseIpv6`).

Requiring an `https://` node with a pinned certificate would need a change to
the native library, which is pinned; it is not done.

## Fiat display

`XmrPrice` fetches the XMR price from Kraken over Tor, for display and
amount-entry conversion only. The price is **non-authoritative**: no wallet data
is sent to the price endpoint, and a stale or missing price never blocks a send —
it degrades to native-XMR-only operation and can never alter or block the signed
transaction (the reviewed and relayed amounts are always the exact atomic-piconero
values, never derived from a live rate at send time). Amount arithmetic uses exact
decimal handling (atomic piconero via BigDecimal). Because a typed currency
amount is converted with this price, a new price that differs by more than 30
percent from the last accepted one, while that one is younger than 24 hours,
is not shown and not used until a later reading, at least 10 minutes after the
first held one and within 5 percent of it, confirms it (`PriceGuard`, the same
rule as for Bitcoin and Ethereum, described in `ETH_ARCHITECTURE.md`). Until
then the amount field takes XMR only.

## Intentionally absent / deferred

- **Native sweep.** Max on the send form is present, but it is not a wallet2
  sweep: `XmrMaxAmount` fits the largest amount whose fee still fits in the
  unlocked balance by preparing trial transactions (at most six rounds), and the
  fitted amount is then prepared, reviewed and authorized like a typed amount.
  No reserve is guessed; when no amount fits, the send fails and nothing is
  committed. A fee-exact native wallet2 sweep path is future work, so a small
  remainder can stay in the wallet.
- **Daemon-based key-image import.** The `export_key_images` /
  `import_key_images(check_spent)` round-trip against a trusted daemon is not
  used; external-spend reconciliation is done locally through the background
  cache (see *External-spend reconciliation* above), which needs no daemon. The
  daemon-based path remains available as future hardening for a wallet with no
  scanned cache to draw on, not a correctness dependency.
