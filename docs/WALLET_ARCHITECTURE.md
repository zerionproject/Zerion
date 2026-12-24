# Zerion Wallet Architecture (Account → ZVault → Wallet → BTC / XMR / ETH)

The top-level map of the wallet environment. It describes the behavior shared by
the wallets (identity, password layering, storage, locking, network privacy,
recovery, release), so the per-coin documents can focus on protocol specifics.
This is derived from the current production code, not from historical plans.

- Bitcoin specifics: `BTC_ARCHITECTURE.md`
- Monero specifics: `XMR_ARCHITECTURE.md`
- Ethereum and THORChain swap specifics (3.0.20 branch, not yet released):
  [ETH_ARCHITECTURE.md](ETH_ARCHITECTURE.md)
- Non-negotiable invariants and threat model: `WALLET_SECURITY_INVARIANTS.md`
- Native (Monero) JNI boundary: `XMR_JNI_CONTRACT.md`
- Native supply chain: `packaging/monero-android/PROVENANCE.md` (Monero) and
  `zerion-android/src/main/cpp/PROVENANCE.md` (Argon2)

## Layers

```
Account (app) ─ vault master password ─▶ ZVault (VaultManager)
                                          │  device-bound keystore + Argon2id
                                          ▼
                                      Vault items (one per wallet seed)
                                          │  wallet id = immutable vault item id
                                          ├──▶ BTC wallet (bitcoinj / Electrum)
                                          ├──▶ XMR wallet (wallet2 / libzmonero.so)
                                          └──▶ ETH wallet (Java / JSON-RPC, THORChain swaps)
```

- **ZVault (`VaultManager`)** is the single encrypted store. It holds every
  wallet seed as a vault item, plus per-wallet settings. Unlocking requires the
  vault master password **and** device-bound Android Keystore keys: since
  3.0.15 the master key is random and wrapped under
  `HKDF( HMAC_keystore(Argon2id(password)) XOR keystoreUnwrap(randomSecret) )`,
  so every password guess needs the keystore (earlier vaults derived the master
  key as `HKDF( Argon2id(password) XOR keystoreUnwrap(randomSecret) )` and are
  moved at their next unlock). Neither the password alone nor a copied disk
  image alone can unlock it.
- **A wallet** is a vault item of type WALLET whose content is
  `[version][mnemonic]`, plus a settings namespace keyed by the wallet id. BTC
  derives keys with bitcoinj; XMR derives a native wallet2 wallet (see the
  Store-1 model in `XMR_ARCHITECTURE.md`); ETH derives one BIP44 account at
  `m/44'/60'/0'/0/0` with bitcoinj.

## Trust boundaries

| State | What is exposed |
|---|---|
| Account / ZVault locked | Nothing but ciphertext: the header, encrypted item blobs, and non-secret settings. No seed, key, balance, or history. |
| ZVault unlocked | The master key is in memory. Wallet **seeds** can be decrypted on demand (each decrypt needs the item's context; a per-wallet password adds a second factor). BTC key derivation and XMR view/spend material are reachable only through the steps below. |
| BTC wallet authenticated | The BTC section credential (separate from the vault password) has been verified for this lock generation; the wallet can scan, derive addresses, and, with a fresh per-send authorization, sign and broadcast. A THORChain swap deposit from Bitcoin needs the same fresh authorization for the exact reviewed deposit and the open Ethereum section for its swap record. |
| XMR section authenticated | The XMR section credential (separate from the vault password and from the BTC section credential) has been verified for this lock generation; the Monero wallet list opens and stored Monero balances are shown. The first time the Monero wallets are opened, a user who already has a BTC section credential enters it and a copy becomes the XMR section credential, which can then be changed on its own; the BTC section takes over the XMR section credential the same way when only that one exists, and a new one is set up only when neither exists. Each section keeps its open state in a small object whose lock is never held while the vault is asked, so the vault lock listener can always close it; the Monero state is shared by the whole app. |
| XMR background (view-only) wallet open | Balance and incoming history sync over Tor with **no spend key in memory** (Store-1). Cannot spend. |
| XMR spend wallet authenticated | The wallet password has opened the spend key for one transient session to build and relay exactly one transaction, then it is closed. |
| ETH section authenticated | The ETH section credential (separate from the vault password and from the BTC and XMR section credentials, and set up on its own) has been verified for this lock generation; the Ethereum wallets read balances and history over Tor. Signing needs a fresh authorization for the exact reviewed plan (`EthSendGate`, valid 30 s, with the wallet password when the wallet has one), which also covers a THORChain swap deposit. |

A vault lock increments a **lock generation**; every wallet session, send
authorization and view is bound to the generation captured when it opened, so a
lock invalidates them all and unlocking the vault never implies wallet access.

## Wallet identity

- **The wallet id is the vault item id**: a random UUID and the name of the
  on-disk item directory. All per-wallet state (settings namespaces, XMR native
  files, spend journal, restore height, pending records, auth-token and journal
  ownership) is keyed to this id.
- **The display name is mutable presentation metadata.** For every coin it is
  stored in settings keyed to the wallet id (`settings.xmr.<id>.nm` /
  `settings.btc.<id>.nm` / `settings.eth.<id>.nm`) and is not part of any key derivation, path, native
  filename, address fingerprint, journal or auth ownership. (The vault item's
  content is bound by AEAD to the item's fixed creation-time name, a per-item
  value set once and never changed by a rename; that is authenticated metadata,
  not the mutable display name.)
- **Rename is a display-name-only change for both coins: the wallet id is
  immutable for the life of the wallet.** Renaming verifies the wallet password
  (so it still authenticates) and then updates only the settings display name;
  it never re-encrypts the seed, migrates state, or changes the id. The fund
  identity (the seed and every derived key) and the password are unchanged. XMR
  and BTC follow the identical model; there is no per-coin exception. Because all
  per-wallet BTC state (privacy metadata, receive index, pending reservations) is
  already keyed to the immutable id, an id-stable rename preserves it with no
  migration. (Existing BTC wallets that were renamed under the earlier
  re-create-on-rename model keep whatever id they currently have; that id is
  treated as the immutable identity from this version onward. Historical ids are
  not reconstructed.) An ETH rename also changes only the display name; it needs
  the unlocked ETH section but not the wallet password. Changing an ETH wallet's
  own password is the one operation that gives a wallet a new id: the seed is
  sealed in a new vault item and its journals, settings and fee baseline move to
  the new id under a crash-safe marker (`EthWalletManager.changePassword`).

## Password layering and secret ownership

Three independent secrets, never conflated:

1. **Vault master password**: unlocks ZVault (Argon2id 1 GiB / t=1 when
   Android reports more than 6 GB of RAM, 512 MiB / t=2 from 3.5 GB, both
   only in a 64-bit process on a phone that is not a low-RAM device and
   with the native library, otherwise 256 MiB / t=3, or 128 MiB / t=6 where
   256 MiB cannot be allocated, plus the keystore factor). The backup of
   a wallet is its recovery phrase. A vault export made by 3.0.20 or later
   holds no wallet data, and the vault import leaves every wallet entry of
   an older file out and never opens it, so a wallet is restored from its
   phrase and not from an export. An export file made by an earlier version
   holds the wallet entries, recovery phrases included, and is to be kept
   as carefully as a recovery phrase. With the vault open, an export, an
   import and the vault wipe in the vault settings ask for this password
   again and check it as an unlock is checked.
2. **Per-wallet password**: a second factor sealing an individual wallet's seed
   (Argon2id 64 MiB / t=3, per-item salt). For XMR it also derives the spend
   wallet's main-file key. A new wallet password has at least 6 characters.
   Wrong tries are counted per wallet inside the vault and delayed, as the
   wallets PIN is.
3. **Per-send / per-transaction authorization**: a fresh authentication bound to
   the exact reviewed transaction, consumed once at broadcast/relay.

**Secret-buffer ownership rule.** A `char[]`/`byte[]` secret is owned by the
top-level caller that created it; the caller wipes it in its own `finally`. A
callee that needs the value derives a key from a private copy and wipes only that
copy and never mutates the caller's buffer. `VaultManager.getItemContentWithPassword`
no longer wipes the password it is handed (its contract is explicitly
non-consuming), so callers do not clone before calling and a caller's secret can
never be unexpectedly zeroed out from under a later use. This closes the
clone-discipline footgun that produced the earlier zero-password reseal defect.

## Storage and crash safety

- **AEAD**: AES-256-GCM, random 12-byte nonce per encryption. Item **content** is
  bound (AAD) to the item's fixed creation-time name; item **metadata** to the
  item id; the two-layer per-wallet-password wrapping to the same fixed name.
  Encrypt/decrypt AADs always match, and an XMR rename never changes them.
- **Atomic single-file writes**: temp file, fsync, atomic rename, parent-dir
  fsync (`SecureFileIO`). An item writes content first and its metadata header
  last, so a crash mid-create leaves a header-less directory that listing and
  unlock skip, never a listed wallet with a missing seed.
- **Master-password change is crash-safe**: item keys are re-wrapped into a temp
  set, the new header is staged to a marker, the item set is swapped, and the
  marker is renamed onto the live header as the single atomic commit. A
  reconciliation run before every unlock rolls a crash before the commit back to
  the old password with items intact, and a crash after it forward to the new. It
  is a no-op for a healthy vault.
- **Rename/delete order** the old item's removal last, so a crash never
  substitutes or loses a wallet.

## Locking and lifecycle

The vault auto-locks after inactivity and can be locked explicitly. A lock stops
XMR sync and ETH polling, invalidates any in-flight send authorization, wipes transient
decrypted material, and increments the lock generation so no stale spend
authority survives into a later session. Reopening always re-authenticates.

## Network privacy

All wallet network I/O is **Tor by default with no silent clearnet downgrade**.
Fallbacks are other configured servers over the same proxy; a direct (non-Tor)
mode, where offered, is explicit opt-in behind a warning. Each purpose (scan,
broadcast, price, and per wallet) uses its own Tor stream-isolation context, and
broadcast prefers a different server from scanning. The Monero price fetch is
the one exception to per wallet: it uses a single fixed context shared by all
Monero wallets and sends no wallet data. XMR daemon addresses are onion or IP
(no clearnet DNS). Bitcoin nodes are onion services, IP addresses or TLS host
names: the built-in TLS node is the host name `electrum.blockstream.info`.
Over Tor a host name is handed to Tor and resolved there; in the opt-in Direct
mode the built-in TLS node is the only node used and its name is resolved by
the phone's DNS. A Bitcoin node on a private or loopback address is contacted
directly on the local network, not through Tor, whatever the routing choice,
and the wallet header then says own local node. ETH and THORChain endpoints are
onion services or HTTPS host names that Tor resolves; ETH has no non-Tor mode,
reads from two endpoints of different operators and compares their answers, and
refuses to broadcast unless the send endpoint's operator differs from every
read source. See each coin's doc for the exact endpoints.

## Receive privacy

For BTC and XMR, ordinary Receive hands out a **fresh** address every time (BTC
BIP84 HD addresses with gap limit 20, XMR subaddresses), tracked in a durable,
crash-safe index so a crash never causes accidental address reuse. ETH is the
exception: each Ethereum wallet has one fixed address, so every payment to it is
linked on chain; a separate wallet gives a separate address.

## History and transaction state

A common vocabulary is used across the wallets where the protocols allow:
**Sending/Pending** (broadcast/relayed, not yet confirmed), **Confirmed**,
**Failed**, and, for the reconciliation edge, **Unresolved/Uncertain**. Outgoing
transactions are shown from the moment they are broadcast and never disappear on
a transient network or native error; the last known good history is preserved
rather than replaced by an empty list. See `XMR_ARCHITECTURE.md` for how a
view-only Monero wallet keeps permanent local outgoing history, and
[ETH_ARCHITECTURE.md](ETH_ARCHITECTURE.md) for the Ethereum journal, which is
written durably before any broadcast.

The three wallets share one list layout, one details screen and one sent
screen (`WalletTxList`, `WalletTxDetailScreen`, `WalletTxSentScreen`). The list
puts what is not settled yet under Pending, above History. Details show the
amount with a status pill of one or two words and four fixed rows in the same
order for every coin, Date, Amount, Network fee and Transaction ID, followed
by the Status sentence and the rows the coin has (Confirmations, Block,
address, Total, notes). Fee and Total follow the outcome: a payment that
failed before it was mined paid no fee and has no Total, and an amount that
includes the fee says so. The dates of confirmed Bitcoin and Ethereum
transactions are block times read when details are opened; they are shown
and decide nothing in the wallet. An open details or sent screen closes on
its own when its wallet, its section or the vault is no longer open. What
each coin reads and stores for this is in
[BTC_ARCHITECTURE.md](BTC_ARCHITECTURE.md) (History, dates and the details
screen) and [ETH_ARCHITECTURE.md](ETH_ARCHITECTURE.md) (Transaction dates,
details and the Pending group).

A Bitcoin payment that carries an `OP_RETURN` output is a THORChain swap
deposit. It stays pending, with its inputs and all of its outputs held, until
it has 2 confirmations; missing or "not found" answers and a server's refusal
of the broadcast never mark it failed, only a conflicting spend of its inputs with 2 confirmations or the user's own
stop-waiting does. Its swap record lives in the target Ethereum wallet's swap
journal, or, for a swap paid out to an address the user entered, in the swap
journal of the Ethereum wallet the user picked to list it in, and follows the
deposit's state (see [ETH_ARCHITECTURE.md](ETH_ARCHITECTURE.md)).

Swaps pay from ETH, DAI, USDT, USDC and BTC only, and pay out any asset both swap
nodes offer, into one of the user's own wallets or to an address the user
enters, pastes or scans. Every such address is checked on the phone for the
chain of the asset before any request is made, and the list of assets is read
from both nodes each time the form opens and is not stored (see
[ETH_ARCHITECTURE.md](ETH_ARCHITECTURE.md), Destinations).

## Recovery

Distinguish **fund recovery** from **local-metadata recovery**:

- **Fund recovery** is always possible from the seed alone: the seed reconstructs
  every key and, by scanning the chain, every incoming output, so funds are never
  lost as long as the seed is backed up.
- **Local-metadata recovery** is not guaranteed from the seed alone. Monero's
  outgoing destinations and the exact local fee/send-state metadata are not
  recoverable by a view-only wallet from the chain, because the chain does not
  encode them recoverably. Zerion keeps its own durable, encrypted record of the
  sends it made, so that outgoing history survives restart, in-place rescan,
  background-cache rebuild, migration and rename **while that local Zerion
  metadata still exists**. A clean install holding only the 25-word seed recovers
  the funds and incoming history, but cannot reconstruct historical outgoing
  destinations or the exact local send metadata.

An ETH wallet restored from its phrase shows its full balance and rebuilds its
token transfers from the chain's logs, starting at the block estimated from the
restore date (without a date, only transfers from the restore onward). ETH
transfers made before the restore are not listed, because plain ETH transfers
leave no logs.

Within Zerion, wallets damaged by the earlier rename defect (seed sealed under a
zeroed password) recover automatically when opened with the correct password.

## Showing private keys

The recovery phrase is the backup. For moving a wallet into other software, the
settings of each wallet also have a "Show private key" row (Monero: "Show
private keys") directly under the recovery phrase row.

| Coin | Shown | Derived by | Compared before it is shown |
|---|---|---|---|
| Bitcoin | account extended private key (`zprv`, `m/84'/0'/account'`), path, script type, first receive address | `BtcKeyExport` | first receive address derived from the decoded `zprv` equals the open wallet's |
| Monero | secret spend key, secret view key, primary address | `MoneroSeedWords`, `MoneroKeyMath`, `XmrKeyExport` | mainnet address built from both keys equals the primary address the wallet library reports |
| Ethereum | private key (`0x` plus 64 hex digits), address | `EthKeyExport` | address derived from the parsed key equals the saved address |

The flow is the one of the recovery phrase: the wallet password is typed again
and tested through the counted path, the result is handed to the screen that
asked for it, once, and it is wiped when the screen closes, the wallet or its
coin's wallets close or the vault locks. A result that fails its comparison is
never handed out; the screen then says that the private key is not available
for this wallet. The values are shown by `WalletKeyScreen`, hidden until "Show"
is pressed, and can only be copied, one value at a time, through the sensitive
clipboard path. The exact rules are cross-cutting invariant 11 in
[WALLET_SECURITY_INVARIANTS.md](WALLET_SECURITY_INVARIANTS.md).

The Bitcoin key covers the receive and change addresses of the account. Coins
received through Silent Payments use keys at `m/352'/0'/account'` and are not
covered by it; the screen says so. The recovery phrase covers everything.

## Release model

Wallets ship only after clean source (no developer comments, no logging),
reproducible hash-pinned native libraries, device regression on a test device
and a funded acceptance test on a physical device. No automated test ever
broadcasts a funded transaction.

## Feature status

See `BTC_ARCHITECTURE.md`, `XMR_ARCHITECTURE.md` and
[ETH_ARCHITECTURE.md](ETH_ARCHITECTURE.md) for the exact, current status
of each feature (shipping / default-off / build-gated / not implemented /
deferred). Nothing disabled is described anywhere as if it were active.
