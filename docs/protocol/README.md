# Zerion Protocol Specifications

This directory documents the protocols that Zerion defines and implements. It
covers the wire formats, the cryptographic constructions, and the message flow
for each layer of the stack.

## Zerion protocol components

| Component | Where | Document |
| --- | --- | --- |
| ZTP, the Tor transport seam | `zerion-core/.../transport/Ztp*` | ZTP-ZPP.md |
| ZWF, the fixed-size wire format | `zerion-core/.../crypto/ZwfMode3FullStream*`, `zerion-wire` | ZWF-MODE3FULL.md |
| ZPP, the paced cover-traffic scheduler | `zerion-core/.../sync/Zpp*` | ZTP-ZPP.md |
| ZMM, application records and fragmentation | `zerion-core/.../message` | ZTP-ZPP.md |
| Mode 3-Full, the per-message post-quantum ratchet | `core/crypto/pcs` | ZWF-MODE3FULL.md |
| Pairing key schedule (link handshake, nearby key agreement, contact exchange) | `zerion-core/.../contact/Handshake*`, `ContactExchange*`, `core/keyagreement` | PAIRING-HANDSHAKE.md |
| Contact root evolution | `zerion-core/.../transport/RootEvolution*`, `RootKeyStore` | ZWF-ROOT-EVOLUTION.md |
| Async sealed-sender envelope | `core/crypto/async` | ASYNC-SEALED-SENDER.md |
| Bluetooth mesh transport | `zerion-core/.../transport/mesh`, `zerion-android/.../mesh` | MESH-TRANSPORT.md |
| Embedded I2P carrier | `zerion-core/.../transport/i2p`, `zerion-android/.../i2p`, `i2p-embedded` | EMBEDDED-I2P.md |
| Onion address rotation | `zerion-core/.../transport/B4OnionRotation` | ZTP-ZPP.md |

## Protocol stack

Zerion runs one message stack over three interchangeable carriers.

```
  Application records (ZMM)
        |
  Session crypto:
    - online  : ZWF stream + Mode 3-Full ratchet      (ZWF-MODE3FULL.md)
    - offline : Async Sealed-Sender envelope           (ASYNC-SEALED-SENDER.md)
        |
  Delivery:
    - online  : ZTP transport + ZPP pull rhythm        (ZTP-ZPP.md)
    - offline : Mesh flooding over Bluetooth Low Energy (MESH-TRANSPORT.md)
        |
  Carriers:
    - Tor v3 onion services            (inherited onion wrapper, see ZTP-ZPP.md)
    - Bluetooth Low Energy             (MESH-TRANSPORT.md)
    - Embedded I2P, development builds (EMBEDDED-I2P.md)
```

The online path and the offline path use different session crypto because they
have different trust and timing models. Online, both peers are present and hold a
shared contact root key, so Zerion runs a continuous forward-secret ratchet in
each connection, and the two peers replace the root key itself with fresh
hybrid secrets from time to time (ZWF-ROOT-EVOLUTION.md).
Offline, the recipient may be absent for days and messages are relayed by
untrusted devices, so Zerion seals each message to the recipient's published
prekey bundle with no interactive handshake.

## Documents

| File | Scope |
| --- | --- |
| [ZWF-MODE3FULL.md](ZWF-MODE3FULL.md) | The online wire format and the Mode 3-Full post-quantum ratchet |
| [ZWF-ROOT-EVOLUTION.md](ZWF-ROOT-EVOLUTION.md) | Evolution of the contact root key between connections |
| [BACKUP-FORMAT.md](BACKUP-FORMAT.md) | The account backup file: the chunked version 3 stream and the versions 1 and 2 it still reads |
| [ZTP-ZPP.md](ZTP-ZPP.md) | The Tor transport seam and the paced pull protocol |
| [ASYNC-SEALED-SENDER.md](ASYNC-SEALED-SENDER.md) | The offline sealed-sender envelope used by the mesh |
| [MESH-TRANSPORT.md](MESH-TRANSPORT.md) | Store-and-forward flooding and the Bluetooth Low Energy link |
| [EMBEDDED-I2P.md](EMBEDDED-I2P.md) | The embedded I2P carrier of development builds and its privacy trade-off |
| [VOICE_MEMO_V2.md](VOICE_MEMO_V2.md) | The text forms and encrypted payload of voice memos in private conversations |
| [MESSAGE-EDIT-DELETE.md](MESSAGE-EDIT-DELETE.md) | Editing a sent message, deleting it for everyone and view once photos and videos in private conversations |
| [CHANNEL-AUTHOR-PQ-BINDING.md](CHANNEL-AUTHOR-PQ-BINDING.md) | Binding channel comment and reaction authors to one ML-DSA-65 key |
| [DENIABILITY.md](../DENIABILITY.md) | What a record proves to a third party: which records are deniable, which are signed and why, and the transcript simulator that forges deniable records |
| [NETWORK_PATHS.md](../NETWORK_PATHS.md) | Every network connection of the app: endpoint, route (onion only, clearnet via a Tor exit, direct) and what authenticates it |

## Cryptographic primitives

All layers share one primitive set.

| Purpose | Primitive |
| --- | --- |
| Authenticated encryption | XSalsa20-Poly1305, 24-byte nonce, 16-byte tag |
| Key encapsulation (post-quantum) | ML-KEM-768 |
| Key agreement (classical) | X25519 |
| Signature (post-quantum) | ML-DSA-65 |
| Signature (classical) | Ed25519 |
| Hashing, MAC and key derivation (messaging core) | keyed BLAKE2b-256 with domain-separated labels (`CryptoComponentImpl`) |
| Identifiers and fingerprints | SHA-256 (ML-KEM key-pair ids, mesh discovery); SHA-512 in the Tor rendezvous derivation; SHA3-256 for the ML-KEM key-seed hash |
| Password stretching | Argon2id (account database key, vault, wallets); PBKDF2-HMAC-SHA256 (duress password, Bitcoin and Monero section credentials); legacy scrypt files still open |
| Vault and calls | AES-256-GCM; HKDF-SHA256 and HMAC-SHA256 for vault chunk keys and call endpoint keys |

Public keys and signatures are hybrid: a classical key concatenated with a
post-quantum key, and a hybrid signature is valid only if both halves verify.
A break of either family alone does not break a hybrid signature where the
verifier holds the signer's ML-DSA-65 key from an authenticated source (the
contact record at pairing, a GroupTr member list, a channel id, and from
3.0.18 the binding a channel records for each comment and reaction author,
see CHANNEL-AUTHOR-PQ-BINDING.md). The AuthorId
names an identity by its Ed25519 key only (format 2, specified in
`docs/wire/AUTHOR_ID_V2.md`, is not active), so where a protocol takes the
ML-DSA-65 key from the same message it checks and records no binding for
it, the signature rests on Ed25519. Sizes are listed in each document and are fixed by
`PostQuantumConstants` and `PcsConstants`.

## Conventions

Byte layouts are shown as field tables with fixed offsets. Integers are
big-endian unless stated otherwise. Lengths are in bytes. A field written as
`name:N` is N bytes wide; `name:uintK` is a K-bit big-endian unsigned integer.

## Component provenance

This section is a provenance record, kept separate from the description of the
current architecture above. The components listed here contain code derived
from Briar's Bramble library, adapted and extended by Zerion; the licence record
is [NOTICE.md](../../NOTICE.md). Bramble's transport and synchronisation stack is
not used: the online path is ZTP, ZWF, ZPP and ZMM. Zerion is an independent
project and is not affiliated with or endorsed by the Briar Project.

| Component | Where | Notes |
| --- | --- | --- |
| Database and settings layer | `zerion-core/.../core/db`, `core/settings` | SQLCipher-backed on Android; schema extended by Zerion |
| BDF data encoding | `core/data` | unchanged encoding rules |
| Record layer | `core/record` | used by the pairing handshake and the nearby key agreement; payload caps added by Zerion |
| Identity and contact management | `core/identity`, `core/contact` | extended with hybrid post-quantum identity keys, downgrade protection and rotating pairing keys |
| Pairing rendezvous and handshake framework | `core/rendezvous`, `core/contact/HandshakeManagerImpl` | extended with ML-KEM-768 encapsulations to the peer's ephemeral and committed static keys (post-quantum authentication, minor version 3) and static-ephemeral X25519 terms (minor version 4); minor version 5 separates the confirmation, contact-exchange and root keys (PAIRING-HANDSHAKE.md) |
| Nearby key agreement (QR / Bluetooth) | `core/keyagreement` | BQP version 5: hybrid X25519 plus ML-KEM-768 (the released 3.0.11 speaks version 4, classical X25519) |
| Sync bookkeeping and validation pipeline | `core/sync` | message validation, delivery and dependency tracking; the Bramble sync transport is not used |
| Plugin and lifecycle machinery, event bus | `core/plugin`, `core/lifecycle`, `core/event` | hosts Zerion's transports |
| Tor process wrapper | `org.zerionproject.tor` (in tree) | derived from the Briar Project's onionwrapper 0.1.4, modified as recorded in NOTICE.md: pinned executable verification, isolated SOCKS listener and padding in the generated configuration, bounded shutdown, no logging |
| Tor executable | `packaging/tor-android` (built from the pinned Tor 0.4.9.18 release source with libevent 2.1.13, OpenSSL 3.5.9 and zlib 1.4 at pinned commits, NDK r29) | provenance and hashes in `packaging/tor-android/PROVENANCE.md`; the build and the app verify the bytes against the pin file before packaging and before every start |
| lyrebird pluggable-transport executable | `packaging/lyrebird-android` (built from the upstream lyrebird 0.10.2 release at its signed commit with Go 1.26.12, the Go modules of that commit's `go.sum` and NDK r29) | up to 3.0.17 the executable came from the Briar Project's prebuilt lyrebird-android 0.6.2 package; the build verifies the signature of the release tag, or of the commit when the tag is not an annotated one, against the committed key, reproduces the bytes in independent environments, and the build and the app verify them against the same pin file as Tor; provenance in `packaging/lyrebird-android/PROVENANCE.md`, licences in NOTICE.md |
| Messaging, introduction and group frameworks | `zerion-app/.../messaging`, `introduction`, `client` | introductions carry hybrid signatures; groups are Zerion's `grouptr` |

