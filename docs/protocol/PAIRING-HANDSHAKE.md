# Pairing handshake and contact exchange: key schedule

Two contacts are added by one of two key agreements, followed by the same
contact exchange:

- **Link handshake** (`HandshakeManagerImpl`, `HandshakeCryptoImpl`): used by
  link pairing, Scan QR in link mode and contact requests, which all meet at a
  rendezvous over Tor and run this handshake.
- **Nearby key agreement** (`KeyAgreementProtocol`, BQP version 5): used by
  the nearby pairing code over Bluetooth or the local network.
- **Contact exchange** (`ContactExchangeManagerImpl`): runs on the same
  connection after either one. Each side sends its author, its ML-DSA-65
  public key and its transport properties, encrypted under header keys,
  together with a tag under the exchange key when the pairing creates a new
  contact or, when it replaces a stored contact's keys or is made in person,
  an Ed25519 signature and a hybrid Ed25519 + ML-DSA-65 signature over a
  nonce; the contact is then stored with the session root.

This document describes the keys each step uses. The record layouts are in
`HandshakeRecordTypes`, `RecordTypes` and
[B3_RECORD_PLACEMENT.md](../wire/B3_RECORD_PLACEMENT.md).

## Key separation (from Android 3.0.19)

The output of a key agreement is a secret `K`. Up to 3.0.18 `K` itself was
the session root stored for the contact (the root of epoch 0 in
[ZWF-ROOT-EVOLUTION.md](ZWF-ROOT-EVOLUTION.md), the input of the rotation
keys and the voice-memo wrap key), and it was also used during the run: the
handshake proofs and the Mode 3 capability MAC were MACs under `K`, and the
contact exchange signed `MAC(K)` and derived its header keys from `K`. A
session key that is used inside the protocol that produces it is not
indistinguishable from random to anyone who sees the run, which is the
property standard composition proofs need.

From 3.0.19, when both sides support it, and from 3.0.20 in every pairing,
three keys are derived from `K` under distinct labels and `K` is then wiped:

```
confirmation = KDF("org.zerionproject.core.handshake/CONFIRMATION_KEY_V5", K)
exchange     = KDF("org.zerionproject.core.handshake/EXCHANGE_KEY_V5", K)
root         = KDF("org.zerionproject.core.handshake/ROOT_KEY_V5", K)
```

`KDF` is `CryptoComponent.deriveKey` (keyed BLAKE2b-256, label and inputs
length-prefixed). The confirmation key keys the two proofs of ownership
(`ALICE_PROOF`, `BOB_PROOF`) and the Mode 3 capability MAC. The exchange key
replaces `K` in the contact exchange: the header keys
(`ALICE_HEADER_KEY`, `BOB_HEADER_KEY`) are derived from it and it keys the
authentication tag of the contact record (below). The root is stored for the
contact and is never an input of anything sent during the handshake or the
contact exchange. The labels of the handshake MACs and of the header keys
are unchanged; only their key changes. `HandshakeKeySeparationTest` checks that no key used
during the run equals the root or the exchange key, and that the proofs are
MACs under the confirmation key; `ContactExchangeIntegrationTest` runs the
same check across a handshake and the contact exchange that follows it.

For the nearby key agreement the separation is:

```
s        = hybrid shared secret under "org.zerionproject.core.keyagreement/HYBRID_SHARED_SECRET_V5_SEPARATED"
root     = KDF("org.zerionproject.core.keyagreement/MASTER_SECRET", s)
exchange = KDF("org.zerionproject.core.keyagreement/EXCHANGE_KEY", s)
```

The BQP confirmation records were already keyed by a separate
`KDF(CONFIRMATION_KEY, s)` and do not change; the change is that the contact
exchange after a nearby pairing uses `exchange` instead of the root.

### The contact record carries a tag under the exchange key

Up to 3.0.18 the contact record carried three signatures by the long-term
identity keys: `signature` (Ed25519 over `MAC(ALICE_NONCE or BOB_NONCE,
K)`), `hybridSignature` (Ed25519 + ML-DSA-65 over the same nonce) and the
B.3 proof (`B3PqProof`, Ed25519 over the signer's role, the session id
`BLAKE2b(key = ZERION_HANDSHAKE_SESSION_v1, sorted ephemeral X25519 keys)`
and the signer's static ML-KEM-768 public key,
[B3_RECORD_PLACEMENT.md](../wire/B3_RECORD_PLACEMENT.md)). They are only
ever checked by the peer, who holds `K` and therefore already knows who
completed the handshake. But they are signatures by identity keys over
values that either party can later reveal: whoever holds the two ephemeral
keys and the two records can check both B.3 proofs, and either peer can hand
over `K` and let a third party check all three signatures, which proves that
the two identities paired with each other.

From 3.0.19, when the pairing creates a new contact (a link, invite or
contact-request pairing on which this side did not choose Re-add), the
record carries no signature at all; up to 3.0.19 only when key separation
was negotiated. The
`signature` slot holds a 32-byte tag

```
tag = MAC("org.zerionproject.app.contact/EXCHANGE_TAG_V2", exchange,
          role, author, mlDsaSigPub, properties, timestamp,
          staticPqPub, sessionId)
```

(`CryptoComponent.mac`, keyed BLAKE2b-256; the label and every input are
length-prefixed) over everything the record asserts, in this order: the
sender's role (one byte, `0x01` for Alice and `0x02` for Bob, the roles of
the header keys), the BDF encoding of the author list exactly as sent
(format version, name, Ed25519 public key), the ML-DSA-65 public key (slot
5), the BDF encoding of the transport properties dictionary exactly as sent
(slot 1), the timestamp as 8 big-endian bytes (slot 3), the sender's static
ML-KEM-768 public key (the 1184 bytes the B.3 proof covered) and the B.3
session id of this handshake (32 bytes), which bind the tag to the committed
static key and to this run's ephemeral keys. After a nearby pairing, which
has no B.3 state, the last two inputs are empty. The `b3ProofSig` and
`hybridSignature` slots are sent as empty raws, so the record keeps its 7
slots. The receiver recomputes the tag with the peer's role over the fields
it received and compares in constant time (`CryptoComponent.verifyMac`). A
tag next to signatures is refused. The receiver accepts either form,
decided by the record itself: the tag form is a 32-byte slot 2 with slots 4
and 6 empty; the signed form is a 64-byte Ed25519 signature in slot 2 with
the hybrid signature present, and the B.3 proof present on the link path.

What this keeps. The identity public keys sent under the tag are bound to
the committed static keys: the exchange key exists only for a party that
completed the handshake, which requires the static X25519 and ML-KEM-768
private keys behind the link or QR commitment, so the Ed25519 and ML-DSA-65
public keys in a record whose tag verifies come from the holder of the
committed keys. The ML-DSA-65 key is stored for the contact as before,
because the tag covers it. The static ML-KEM-768 key is bound in the record
where the B.3 proof bound it, so the flag the exchange stores for the
contact (`B3_SLOT_PRESENT_KEY_PREFIX`, read by
`ClientVersioningManagerImpl`) keeps its meaning: it is set after a link
pairing, where the static key and the session id are inputs of the tag, and
not after a nearby pairing.

The tag form does not prove possession of the identity keys: a peer could
present an identity public key it does not own (an unknown key share). For
a new contact that gains it nothing, because it cannot sign or decrypt as
that identity afterwards, an introduction of that contact fails when the
introducee must sign with the identity key, and the stored ML-DSA-65 key
means the later identity exchange (`ContactIdentityExchange`) is never run.
Replacing the keys of a contact the phone already has is different: whoever
re-keys a stored contact must prove possession of that contact's identity
keys, or anyone who knows a contact's public keys could, by having their own
link or request accepted with Re-add, replace that contact's root key and
transport properties with their own. Therefore a side that intends to
replace keys (`ContactManager.intendsToReplaceKeys`: the pending contact
carries the Re-add flag, set by Re-add in the chat settings or by a contact
request that asks to reconnect, or the separate in-person flag, set by a QR
code scanned in person, `PendingContactFlags`) and every
in-person pairing (the `verified` argument of the exchange, the nearby key
agreement) send the signed form, the three signatures, and a receiver that intends to replace keys refuses a tag
record whose author it already has as a contact: inside the write
transaction that would add or re-key the contact, and so with the same view
of the flags that `ContactManagerImpl.addContact` consumes, it removes the
pending contact, broadcasts `PendingContactReAddRefusedEvent` and throws
`FormatException`; no key changes. A
receiver with no such intent never replaces keys, so a tag record naming a
stored author ends as it did before: the pending contact is removed and the
contact is kept as it was. A re-key therefore happens only when both sides
chose Re-add, both send the signed form and both verify it. When only one
side chose Re-add, that side's pending contact is removed and the Requests
screen tells the user that re-adding needs Re-add on both phones (the
contact request that produced the pending contact, if any, ends as already
a contact), while the other side sees that the contact already exists; both
phones have to use Re-add, as before.

What this changes. A holder of the exchange key can compute both tags
itself, so the records prove nothing to a third party even while the key
exists: both peers can produce them, and so could anyone who was given the
key. Without the exchange key a record cannot be checked at all. Both phones
wipe the exchange key when the contact exchange ends, and neither record
carries a signature by an identity key, so afterwards not even the two
parties can show that the other identity took part. A pairing that replaces the
keys of a stored contact, and an in-person pairing, keep the identity
signatures; they sign values derived from the exchange key and are provable
only to a holder of that key. Up to 3.0.19 a pairing with an earlier peer
(minor version 4, no key separation) sent and checked the three signatures
over values derived from `K`; from 3.0.20 such a pairing is refused (below).
`ContactExchangeTagTest` pins the tag layout and that the receiving side
computes the same tag with the same key; `ContactExchangeB3ProofTest` runs
the contact exchange in both forms and checks that a tag under another key,
under the other role, over another timestamp or without the static key is
refused, that a tag next to signatures is refused, that a re-adding side sends the signed form, re-keys
on a signed record and refuses a tag naming a stored author, that a stored
author added again without Re-add keeps its keys, and that an in-person
pairing sends the signed form. `ContactExchangeIntegrationTest` checks that
an exchange whose exchange key is not separate from the root is refused
before anything is sent and that a refused handshake leaves a stored contact
and its keys as they were.

## Negotiation

### Link handshake: minor version 5

Each side sends its handshake minor version in the `MINOR_VERSION` record
(type `0x02`) before its ephemeral key. This release sends **5**
(`PROTOCOL_MINOR_VERSION`, `KEY_SEPARATION_MINOR_VERSION`).

From 3.0.20 a peer below 5 is refused. Each side checks the peer's minor
version as soon as the peer's ephemeral key has arrived and before it
derives anything (`HandshakeManagerImpl.requireSeparatedKeys`); a peer below
5, or one whose minor version record is missing, ends the handshake with
`UnsupportedVersionException` marked as too old, after the side has wiped
its ephemeral private key. Alice has by then sent her minor version and
ephemeral key and sends nothing more; Bob, who reads first, has sent
nothing. On every such attempt `HandshakeConnection` broadcasts
`PendingContactPeerOutdatedEvent` with the pending contact's id, so the
screen of that pending contact can say that the other phone has to update.
A refused pairing changes no stored contact. Up to 3.0.19 a peer that
announced 4 was paired with the earlier derivation, in which `K` itself was
used for every purpose.

**Downgrade.** Both minor versions are inputs of `K`, in role order (Alice's,
then Bob's), as they have been since minor version 2. If a party in the path
lowers or removes a minor version record, the side that reads it refuses at
once; if it raises one, the two sides derive different `K` and the first
proof of ownership fails. There is no earlier derivation to fall back to
(`HandshakeKeySeparationTest`, `HandshakeConnectionHandOffTest`).

### Nearby key agreement: QR marker and capability record

Nearby pairing runs over Bluetooth LE only; Zerion ships no LAN or Wi-Fi
transport. The Bluetooth descriptor in the QR code carries only the
transport id, no device address: the Bluetooth service id is derived from
the QR code's commitment. BQP version 5 has no minor version, so the offer
travels in two places:

- **In the QR code.** A current side appends a marker descriptor
  `[0x7F, 0x01]` (transport id `TRANSPORT_ID_CAPABILITIES`, bit 0 = key
  separation) to the payload it shows. Android 3.0.12 to 3.0.18, the
  releases that speak BQP version 5, keep only the descriptors with
  transport id 1 or 2 (the old LAN id, unused, and Bluetooth) of a scanned
  payload and drop any other descriptor without
  failing, so they parse a marked code exactly as before. A current parser
  reports the marker as `Payload.offersKeySeparation()` and keeps it out of
  the transport descriptors. The marker adds 6 bytes to the payload before
  Base64.
- **On the connection.** A current side also sends a `CAPABILITIES` record
  (type `0x04`, payload `[0x01]`) immediately before its `KEY` record.
  Earlier releases skip unknown record types, so they read the `KEY` as
  before. A current side accepts this record only directly before the
  peer's `KEY` and skips it, as an unknown type, anywhere else.

The confirmation records are computed over the payloads without the marker
(`Payload.withoutCapabilities`), which is also the encoding an earlier peer
computed from what it parsed.

From 3.0.20 the separated derivation is the only one. A scanned code without
the marker is refused when it is parsed (`PayloadParserImpl` throws
`UnsupportedVersionException` marked as too old), a side aborts before it
sends anything if its own payload or the scanned payload has no marker
(`KeyAgreementProtocol`), and it aborts if no `CAPABILITIES` record came
before the peer's key. Up to 3.0.19 a pairing in which a code had no marker
used the earlier derivation and the earlier label of `s`.

**Downgrade.** The QR code is an out-of-band channel: each side scans it
from the other screen, and the code also carries the key commitment, so a
party on the radio or network link cannot change it. A party on that link
who removes the `CAPABILITIES` records, in one direction or both, makes the
side that misses one abort; a second record before the key is skipped.
There is no earlier derivation to fall back to.

## Compatibility

| This side | Peer | Link handshake | Nearby |
| --- | --- | --- | --- |
| 3.0.20 | 3.0.19 or 3.0.20 | separated keys | separated keys |
| 3.0.20 | Android 3.0.12 to 3.0.18 (handshake minor version 4, BQP version 5) | refused as too old on the 3.0.20 side, which broadcasts `PendingContactPeerOutdatedEvent`; the older phone sees the connection end | refused: the older phone's code has no marker, so the 3.0.20 side refuses it when it is scanned and aborts before it sends anything |
| 3.0.20 | Android 3.0.11 and earlier (minor version 2, BQP version 4) | refused | refused (BQP version 4) |
| 3.0.20 | iOS, desktop | refused: they announce handshake minor version 2 | iOS has no BQP implementation in its repository (checked at commit `cfa4742`); the desktop branch speaks BQP version 4, which is refused |
| 3.0.19 | Android 3.0.12 to 3.0.18 | `K` as before (3.0.19 only) | `K` as before (3.0.19 only) |

From 3.0.20 a pairing with a peer below link-handshake minor version 5, or a
nearby pairing without the key-separation marker, is refused, so a phone
below 3.0.19 has to update to 3.0.19 or later before it can pair with a
phone on 3.0.20. A port that pairs with Android 3.0.20, such as iOS or the
desktop app, needs link-handshake minor version 5 with the key separation
above, the contact record of this document and, for nearby pairing, BQP
version 5 with the key-separation marker and the `CAPABILITIES` record.
What a contact that is already stored needs to keep a connection is in
[ZWF-ROOT-EVOLUTION.md](ZWF-ROOT-EVOLUTION.md), "Version negotiation".

The contact exchange requires an exchange key that is separate from the
root and refuses the exchange before it sends anything otherwise
(`ContactExchangeManagerImpl`); it sends the tag form for a new contact and
the signature form for a re-add or an in-person pairing. Contacts added
before 3.0.20, with either derivation, keep their stored root; nothing is
re-derived.

## Wiping

The handshake wipes `K` once the three keys are derived and wipes the
confirmation key when the handshake ends; on any failure it also wipes the
exchange key and the root, and a side that refuses a peer below minor
version 5 wipes its ephemeral private key before anything is derived. The
contact exchange wipes its two header keys when it returns or fails, and
the exchange key. The callers (`IncomingHandshakeConnection`,
`OutgoingHandshakeConnection`, `AddNearbyContactViewModel`) wipe the root
once the exchange has stored it or failed. The nearby key
agreement hands its keys to `AddNearbyContactViewModel` in
`KeyAgreementFinishedEvent`; if no screen is listening when the event
fires (the pairing screen was closed), those keys are left to the garbage
collector.

## Test vectors

`HandshakeVectorTest` pins the handshake secret `K` for the minor version
pairs (4, 4) and (5, 5), the three separated keys and Alice's proof under
the confirmation key, for fixed key pairs, ciphertexts and KEM secrets. The
derivation of `K` (`HandshakeCryptoImpl.deriveHybridMasterKeyPqAuth`,
`HybridKeyAgreement`, `CryptoComponentImpl`) is unchanged since 3.0.18.
