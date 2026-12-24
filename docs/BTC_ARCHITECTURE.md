# Bitcoin (BTC) Wallet Architecture

Current shipping architecture of the Bitcoin wallet in the Zerion vault. Every
statement is verified against the production implementation; intentionally
absent or disabled features are called out as such. Shared ZVault behavior
(identity, password layering, storage/crash-safety, locking, network-privacy
philosophy, recovery, release) lives in `WALLET_ARCHITECTURE.md`; this document
covers only Bitcoin specifics.

Primary code: `zerion-android/src/main/java/com/professor/zerion/android/vault/wallet/btc/`
and the vault UI in `vault/ui/`. Bitcoin primitives use bitcoinj on mainnet.

## Storage and security

- **Self-custodial, device-local.** Keys are derived on-device from a BIP39
  mnemonic (`Bip39Seed`, `BtcKeys.Account`); nothing is custodial.
- **Seed sealing.** The mnemonic is stored as a vault `WALLET` item
  (`WalletStore.createWallet`) as `[version byte][UTF-8 mnemonic]`, encrypted by
  the vault (`VaultManager.addItem` / `addItemWithPassword`); plaintext buffers
  are shredded after use.
- **KDF.** Argon2id. Vault master 1 GiB / 1 iteration when Android
  reports more than 6 GB of RAM (phones sold with 8 GB or more) or
  512 MiB / 2 iterations from 3.5 GB (phones sold with 4 or 6 GB), both
  only in a 64-bit process on a phone that is not a low-RAM device and with
  the native library; otherwise 256 MiB / 3 iterations, parallelism 1 /
  32-byte key (128 MiB / 6 iterations only where 256 MiB cannot be
  allocated); the per-wallet ("extra") password uses 64 MiB / 3 iterations.
  The native Argon2 is preferred with a fail-closed BouncyCastle fallback
  up to 256 MiB; above 256 MiB there is no fallback.
- **Per-wallet password.** A wallet may carry its own password. Reads are
  fail-closed (`WalletStore.accessFor`): a password-protected wallet with an
  empty/absent password is rejected and never falls through to the no-password
  path. For a wallet without its own password that read tests nothing, so
  showing the recovery phrase, showing the account key, renaming such a
  wallet and giving it its first password ask for the wallets PIN or password
  through the counted section check instead, and a typed wallet password opens
  nothing there (`VaultViewModel.requireSecretKind`,
  `VaultViewModel.changeBtcWalletPassword`, which reads from the stored record
  which of the two secrets it tests).
- **Showing the account key.** "Show private key" in the wallet settings
  shows the account extended private key of `m/84'/0'/account'` in the `zprv`
  form (version bytes `04b2430c`), the path, the script type and the first
  receive address (`BtcKeyExport`, `VaultViewModel.revealAccountKey`). The
  key text is built in `char[]` by the app's own serialisation and Base58Check
  code; before it is returned it is decoded again, checksum, version, depth
  and child number are checked, the address at `/0/0` is derived from it and
  must equal the first receive address of the open wallet. A wallet with its
  own password asks for it through the counted path; a wallet without one asks
  for the wallets PIN or password through the counted section check. The
  answer is taken only while the wallet it was asked for is still the open
  one, and closing the wallet wipes the keys and drops an answer that is
  still on its way (`VaultViewModel.closeBtcWallet`). No key
  of a single address is shown. See cross-cutting invariant 11 in
  [WALLET_SECURITY_INVARIANTS.md](WALLET_SECURITY_INVARIANTS.md).
- **Wallet-section authentication.** The BTC section has its own credential
  (PBKDF2, 120,000 iterations, 32-byte hash) distinct from the vault master
  password, behind the shared credential throttle (`WalletCredentialThrottle`)
  that relocks the section after three failures; the check is serialised so
  two executors cannot share one throttle window.
- **Transaction-specific authorization.** `SendGate` holds one pending plan and
  authorizes a send only when the reviewed transaction fingerprint (SHA-256 over
  sorted inputs+outputs) matches the plan and the credential re-check passes;
  it is single-use. There is no combined review-and-send.
- **Lock behavior.** Wallet access is bound to a lock generation
  (`WalletSessionGuard`): access requires the vault unlocked, the section
  unlocked, and the generation unchanged. Any vault lock increments the
  generation, so unlocking the vault never implies wallet access and a lock
  invalidates an in-flight wallet session.

## Networking

- **Tor by default.** Per-wallet routing defaults to Tor; the Electrum client
  connects through the local SOCKS proxy for any non-local, non-direct endpoint.
  Even the built-in TLS default node is reached over Tor unless the user
  explicitly changes routing.
- **Stream isolation.** SOCKS5 username/password gives per-circuit isolation, with
  distinct isolation contexts per wallet and per purpose (scan / broadcast /
  silent-payment / price), e.g. broadcast uses its own tag.
- **Servers.** Built-in defaults are an onion Electrum node (preferred) and a TLS
  default (`electrum.blockstream.info:50002`); the user can add and remove their
  own nodes, including a LAN/local node. There is no separate "vetted tier" naming
  on BTC (that is an XMR concept); BTC distinguishes built-in-default from
  user-added.
- **TLS.** Every non-onion, non-LAN endpoint is TLS on any port; only TLS 1.2
  and 1.3 are offered. If a certificate pin is set (stored per node, SHA-256),
  the client fails closed on mismatch; otherwise standard CA validation plus
  explicit hostname verification. Pin capture first performs the same
  CA-and-hostname check an unpinned connection performs and tells the user
  whether it passed, so pinning a public server is presented as adding a check
  and pinning a self-signed one as something to confirm out of band. Each
  capture and node health check uses its own circuit.
- **No automatic clearnet/plaintext fallback.** Fallbacks are only other
  configured Electrum endpoints over the same SOCKS proxy; no path downgrades a
  Tor connection to direct or plaintext on failure. A PLAINTEXT mode exists only
  for a user-added non-TLS/LAN node, never as a fallback. Endpoint invariants are
  enforced (direct requires TLS; onion cannot be local; pin only for TLS).
- **Direct (non-Tor) mode.** Explicit opt-in only: it requires a verified TLS
  endpoint, is produced only when the user selects Direct routing, and the UI
  requires confirming a warning dialog. The default stays Tor.

## Electrum server trust model (accepted architectural limitation)

The Bitcoin client talks to an Electrum server and does **not** perform SPV
(header-chain / merkle-proof) verification: balances, UTXO existence, and
confirmation counts are server assertions, checked only against local structural
validation, not against proof-of-work. This is a deliberate limitation of the
current lightweight client, not a defect and not a shipped feature — it is stated
here so the guarantee is not overstated.

What a malicious or compromised Electrum server **cannot** do (bounded by local
cryptography, so no fund-loss vector): it cannot derive private keys or the seed;
it cannot sign or alter a transaction; it cannot redirect an authenticated,
signed transaction (the signature commits every input and output, and per-input
value is bound by the segwit sighash, so any tampered UTXO value simply voids the
signature); it cannot make the wallet spend more than the reviewed plan (the fee
is fixed by the committed outpoints and outputs). Broadcast uncertainty is
resolved conservatively. The record is saved before the broadcast connection
opens; a connection that could not be opened at all is FAILED. An error answer
to the broadcast request is FAILED at once only when its text names one of the
definite node rejection reasons that mean the transaction is not in that node's
mempool and was not passed on: min relay fee not met, mempool min fee not met,
dust, tx-size, scriptsig or scriptpubkey checks, the script verify flag failures,
bad-txns-* (except bad-txns-inputs-missingorspent), absurdly-high-fee and
max-fee-exceeded. The coins are then free again and the user sees our own short
text: a fee too low text for the two fee reasons and a generic not accepted
text for the others; the server's text is never shown. Such a rejection is
trusted as it comes: a dishonest broadcast server could answer with one of these
reasons after passing the payment on, and the app would then treat a payment
that may still confirm as not sent and free its coins. txn-already-in-mempool,
txn-already-known, txn-same-nonwitness-data-in-mempool and "already in block
chain" count as SENT. Every other error (missing or spent inputs, an
insufficient fee for a replacement, conflicts, daemon errors and timeouts, any
text we do not know) and every other outcome once the transaction was written
(a timeout, a closed connection, an unexpected reply) is POSSIBLY_SENT and keeps
the inputs reserved. Only a definite not-found answer to a transaction lookup on
an open connection counts as a miss, matched by exact code and message: a
message that starts with the bitcoind text "No such mempool or blockchain
transaction" or, on a node without a transaction index, "No such mempool
transaction", sent with code -5, with code 2 as passed on by electrs, or with
code 2 inside the "daemon error: DaemonError({'code': -5, 'message': '..." form
used by Fulcrum and ElectrumX; and the answer of the electrs build used by
electrum.blockstream.info ("missing transaction", either as a plain error
string or with code -32603).
Handshake errors, rate limits, other errors and transport failures change
nothing. The record stores when the app first saw it unresolved and when its
first and last misses were; a restart keeps them. Misses count at most once
every ten minutes, and a clock set back (a time before the first sight or the
last miss) starts the count again from now; the creation time never shortens a
wait. With a server on a different host (the default Tor setup: onion scan
server and electrum.blockstream.info), three misses spread over at least 30
minutes and seen for at least 30 minutes lead to a check on that other host; a
not found there makes the record FAILED. That check runs outside the scan lock,
at most once every ten minutes per record, and writes only if the record is
unchanged. This automatic check compares host names only: two ports on the
same host are not independent servers, so they count as one host and the 24
hour rule applies. A wallet with no server on a different host (the direct setup, where
electrum.blockstream.info is the only host) fails a record after three misses
spread over at least 24 hours. When a different host is set up but cannot
answer, the coins stay held. A payment that is not confirmed yet (broadcasting,
possibly sent or sent) can be released by hand from its details ("Stop waiting
for this payment") one hour after the app first saw it, after a warning that it
could pay twice if it still goes through and the wallets PIN or password. The
record keeps the server that took the broadcast, by host name and port (a
record that has only a host name counts as that server when exactly one
configured server has that name; a bare IPv6 address is a name, and a port
needs the [address]:port form). A payment whose server has been removed from
the settings stays held until that server is added back or the miss rules
resolve it. The app scans first. The wallet then needs
that scan (at most ten minutes old) to show every input of the payment still
unspent, and either the scan came from the server that took the broadcast or
that server answers not found for the payment. A record without a known
server needs a not found from every configured server, including the one that
gave the scan, even when only one server is configured. These checks run
outside the wallet lock; the wallet then takes its lock again, reads the record
again and releases it only if its state, misses and server are unchanged, the
configured servers are unchanged, the hour since the app first saw it still
holds and the proof still holds. If a server cannot be reached or answers with any other
error, the app asks to try again later. If a server still has the payment, or
the record was seen, settled or freed meanwhile, nothing is written and the app
says the payment was already resolved or released. A payment with a spent
input cannot be released, and the action is not offered while the last scan
shows any of its inputs spent. After any
state change the history list is rebuilt, so the row and its actions are
current. A silent payment sweep is settled only when a confirmed transaction
spends each of its inputs (a deposit to the same script does not count), and it
is checked again until that spend has six confirmations. A sent record whose
inputs are still unspent is never pruned from the journal; a record is pruned
seven days after it settled (inputs spent) or failed. Server error text never
reaches the user. If a
scan reports no history for a wallet that had history earlier in the session,
the reply is refused and the last verified balance and history stay on screen;
the first scan of a session has no baseline and is published as received.

Replies are read in two steps. The JSON-RPC envelope (the `id` that pairs a
reply with its request, and the `error` field) is read with `org.json`. The
`result` payload of every reply the wallet uses (tip height, block header,
balance, history, unspent outputs, transaction, broadcast txid, fee estimate)
is then
parsed with `StrictJson`: values are taken only from the top-level `result`
and its items, a repeated key refuses the reply, numbers must be integers in
range, and a history or unspent reply whose `result` is missing, null or not
a list fails the request, so the scan keeps its last good state instead of
reading an empty list as an unused address (`ElectrumClient`,
`ElectrumStrictJsonTest`, `MalformedReplyScanTest`).

What it **may** influence (availability / observation, within local-validation
limits): it can withhold or delay responses (denial of service), hide a
transaction or UTXO, report a stale tip, and lie about **confirmation counts** —
so a receiver could be shown a payment as confirmed that is not yet buried, or be
shown fewer confirmations than exist. A receiver accepting goods against an
unverified confirmation is the practical risk. Mitigations in place: scan and
broadcast use different endpoints where possible, and the pinned/TLS-verified
connection resists a network-level MITM; full independent header/merkle
verification is tracked as **future hardening**, deliberately not added now
because it would materially change the client for a receiver-side confirmation
concern with no fund-loss exposure.

## History, dates and the details screen

- **Pending and History** (`WalletTxList`, `BtcTxViews`). The wallet screen
  lists Pending above History. Pending holds a payment the wallet is still
  sending (broadcasting or possibly sent) and every listed transaction that
  is not in a block. History holds confirmed and failed payments. The
  details screen is the one all three wallets share; its rows are described
  in [ETH_ARCHITECTURE.md](ETH_ARCHITECTURE.md), Transaction dates, details
  and the Pending group.
- **The poll follows confirmations.** Each scan reads the tip height with
  `blockchain.headers.subscribe` on the scan connection it has open; when
  that read fails the scan is used with the tip known before. The list is
  published again when the listed transaction ids with their heights have
  changed, so a payment that confirms moves from Pending to History on the
  normal poll, and when the tip has changed while a confirmed row is shown,
  so confirmation counts follow. A poll after which nothing in the list
  differs publishes nothing.
- **Amount, Network fee and Total.** A received payment says the fee was
  paid by the sender. For a payment out, the fee is known when the wallet
  knows the value of every input, or when the wallet made the payment
  itself and its pending record holds the amount and fee of the reviewed
  plan (`amountSat`, `feeSat`, written with the record before the
  broadcast; a record written by an earlier version has neither). The
  recorded pair is used only when amount plus fee equals what the listing
  says left the wallet. With a known fee the rows
  show the amount without the fee, the fee, and their sum as Total. When
  neither is known the wallet does not guess: the Amount row and the
  headline show what left the wallet and say that this includes the network
  fee, the fee row says not known and there is no Total. A failed payment
  says no fee was paid, has no Total, and its headline shows the amount
  without a minus sign.
- **Held coins note.** The details of a payment that is still pending say
  that its coins are held only while the record holds coins and the last
  scan lists one of its inputs as unspent.
- **Date of a confirmed transaction** (`ElectrumClient.blockTime`,
  `VaultViewModel.requestBtcBlockTime`). The date is the time field of the
  block header. It is read when the user opens the details of a confirmed
  transaction whose block time is not known, once per height and session,
  with `blockchain.block.header` and the height, on a new connection to the
  scan node (or its fallbacks) with the scan isolation tag. The answer must
  be 80 bytes of hex.
  Its compact target must be above zero and not above the network maximum,
  the double SHA-256 of the header must not be above that target, and the
  time must not be before the time of the first block. The app then refuses
  a time more than 2 hours ahead of the phone's clock. Nothing ties the
  header to the height that was asked, to the transaction or to a chain of
  headers, and a header at the lowest difficulty passes, so the time is the
  word of one node. It is shown as the date and used for nothing else. A
  result that arrives after the wallet or its section has closed is
  dropped.
- **Stored times** (`BtcWalletSettings`, settings section `"txt"`, one
  object per wallet id). `"b"` maps a height to its block time in seconds. A
  time is stored only when the transaction at that height has 6 or more
  confirmations in the list on screen; before that it is shown for the
  session and read again in a later one. At most 1,000 heights are kept,
  the lowest is dropped first, and a height that is no longer listed is
  removed when the list is next published. `"s"` maps the id of an
  unconfirmed listed transaction that has no own pending record to the time
  the app first saw it, in milliseconds; this is the date shown until a
  block time is known.
  `"a"` maps such an id to the time a listing first missed it. An id that a
  listing misses keeps its first-seen time for 24 hours after that first
  miss and gets it back unchanged when it is listed again; a miss time in
  the future is set to now. At most 1,000 ids are kept: missed ones go
  first, then the oldest. The section is removed with the wallet and moves
  with it when its password changes, like the other per-wallet sections.

## Receive

- **BIP84 native segwit (bech32 P2WPKH).** Derivation `m/84'/0'/account'/change/
  index` on mainnet.
- **Fresh address per receive** with a gap limit of 20; the scan returns the first
  unused receive address and the receive index is persisted. Change goes to a
  fresh change address. At or above the saved receive or change position, a
  position counts as used only after one transaction from its history was
  fetched, its id was recomputed from its bytes, and one of its outputs pays
  to that position's script (`BtcWallet.provenUsed`, at most 4 transactions
  tried per position, each position proven once per open wallet). A history
  answer without such a transaction raises no position and does not extend
  the scan past the gap limit; coins listed there still count in the balance.
- **Address-reuse avoidance.** Fresh change addresses; the privacy analyzer flags
  reuse.
- **Silent Payments (receive).** Implemented but disabled by default (see below).

## Send and privacy

- **Coin selection.** Standard policy is largest-value-first; strict/extreme policy
  is cluster-aware (prefers the smallest single cluster that covers the target,
  then largest clusters first, largest coins within a cluster). Dust limit 294 sat.
- **Coin Control.** Manual UTXO selection with per-UTXO freeze and label; frozen
  coins are never auto-selected and are rejected if manually forced.
- **Privacy analyzer.** Each send is analyzed and rated (HIGH/MEDIUM/LOW), flagging
  cluster merges, silent-payment mixing, address reuse, and extra inputs, and
  surfaced in the send review.
- **Extreme Privacy Mode.** A per-wallet setting mapping to the strict, cluster-
  aware policy; a send that would merge more than one cluster throws unless the
  user explicitly allows the merge. Fully enabled in production.
- **Authorization fingerprint.** The send-gate fingerprint is a SHA-256 over the
  sorted input outpoints (txid:vout) and the outputs (address:amount, change
  included). The **identical `SendPlan` object** that was fingerprinted at Review
  is the object signed and broadcast — nothing is re-planned or re-scanned in
  between — and `buildAndSign` is deterministic for the fields the fingerprint
  does not name (version = 2, opt-in-RBF sequence, default locktime), so
  *reviewed == authenticated == signed == broadcast* holds field-for-field.
  Per-input value is bound at signing by the segwit sighash (a wrong value voids
  the signature), and the fee is fully determined by the committed
  outpoints+outputs. The fingerprint does not currently name version, locktime,
  sequence, or wallet/network identity because those are compile-time constants;
  **it must be extended to cover them before any feature makes them variable**
  (user-selectable locktime, non-RBF/CPFP sends).
- **BIP69** input/output ordering is applied before signing. **Decision: KEEP.**
  Rationale: deterministic ordering removes the wallet-specific ordering signal
  (input/output order no longer fingerprints the sending wallet), which is a net
  anti-fingerprinting improvement for a privacy-focused wallet, and it makes the
  signed transaction a deterministic function of the reviewed plan (supporting the
  authorization binding above). The trade-off — BIP69 itself is a detectable
  policy shared with other BIP69 wallets — is acceptable because it groups Zerion
  with a large anonymity set rather than exposing a unique per-wallet ordering.
  Revisit only if the ecosystem's ordering norms shift materially.
- **Transaction version / RBF.** Version 2, opt-in RBF (input sequence
  `0xfffffffd`).
- **Pending-input reservation.** Outpoints of broadcast-but-unconfirmed
  transactions are persisted and reserved so a later send cannot select them,
  preventing an accidental double-spend; the reservation is reconciled against
  chain state (states BROADCASTING -> SENT / POSSIBLY_SENT / FAILED / SETTLED,
  with the miss rules above). Every state except FAILED and SETTLED holds the
  coins.
- **Broadcast.** Over Tor via a dedicated broadcast endpoint and isolation tag,
  on a different Electrum node from the scan node where possible. A definite
  node rejection of the broadcast request is FAILED; transport uncertainty is marked
  POSSIBLY_SENT rather than failed.

## Deferred

- **Anti-fee-sniping `nLockTime`.** Setting the transaction `nLockTime` to the
  current block height (so a broadcast transaction cannot be trivially re-mined
  into an earlier block) is a reviewed, deferred hardening item, not yet enabled.

## Experimental / disabled — actual status

- **Payjoin.** Disabled in production by a build-flag hard gate
  (`PayjoinFeature.PRODUCTION_ENABLED = false`); there is no runtime override.
  Both offering and starting Payjoin are unreachable in a production build. The
  full plumbing exists but is dormant.
- **Silent Payments (receiving).** Implemented but disabled by default via a
  per-wallet runtime toggle (default off); scanning no-ops when off and is guarded
  by cryptographic self-tests before any spend. Recovering received SP funds is a
  Taproot key-path sweep to a normal address.
- **Silent Payments (sending to an `sp1` address).** NOT IMPLEMENTED: address
  validation does not accept silent-payment addresses and there is no SP payment-
  output construction path. The SP encoder is used only to display the wallet's
  own receive address.
