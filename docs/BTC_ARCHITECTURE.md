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
  path.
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
`result` payload of every reply the wallet uses (tip height, balance,
history, unspent outputs, transaction, broadcast txid, fee estimate) is then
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

## Receive

- **BIP84 native segwit (bech32 P2WPKH).** Derivation `m/84'/0'/account'/change/
  index` on mainnet.
- **Fresh address per receive** with a gap limit of 20; the scan returns the first
  unused receive address and the receive index is persisted. Change goes to a
  fresh change address.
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
