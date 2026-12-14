# Async Sealed-Sender Envelope

The sealed-sender envelope is the crypto layer for offline delivery. It lets a
sender encrypt a message to a recipient who is not online, with no interactive
handshake, and hand that message to untrusted relays. A relay learns only what it
needs to forward, deduplicate and route to a prekey. It does not learn the sender
or the content, and it does not learn the recipient's identity directly. The
prekey selector fields are visible, but from 3.0.15 they name no recipient:
every account publishes the same signed-prekey id, and each contact knows the
recipient's one-time prekeys under ids of its own (see Selectors below). A
contact can recognise only envelopes sealed from its own copy of the bundle,
which in practice are its own. Envelopes sealed from a bundle published by
3.0.14 or earlier, until the sender receives a current one, still carry that
bundle's per-account selectors.

This layer is used by the Bluetooth mesh. The mesh transport carries these
envelopes; the envelope protects them.

## Trust model

- The recipient publishes a prekey bundle in advance. The sender needs only that
  bundle to seal a message.
- Relays are untrusted. They see an opaque envelope, the prekey selector
  (`prekeyKind`, `prekeyId`, `signedPrekeyId`), the sender's ephemeral key and
  KEM ciphertext, a time-to-live and a deduplication identifier (see the
  visibility column below).
- The recipient authenticates the sender after opening, from an authenticator
  inside the sealed record: from 3.0.20 always a tag under a key only the two
  hold. Up to 3.0.19, toward a contact whose known version was below 17 and
  that never announced 17, it was the sender's account signature. A relay
  cannot see who sent the envelope.

## Primitive sizes

| Key or value | Size |
| --- | --- |
| ML-KEM-768 public / secret / ciphertext / shared secret | 1184 / 2400 / 1088 / 32 |
| ML-DSA-65 public / secret / signature | 1952 / 4032 / 3309 |
| X25519 public key | 32 |
| Hybrid agreement public key (X25519 then ML-KEM-768) | 1216 |
| Hybrid signature public key (Ed25519 then ML-DSA-65) | 1984 |
| Hybrid signature | 3373 |

## Envelope layout

`HEADER_BYTES = 2350`. The maximum sealed blob is 6 MiB.

| Offset | Field | Size | Visibility |
| --- | --- | --- | --- |
| 0 | version = 0x01 | 1 | relay |
| 1 | prekeyKind | 1 | relay; 0x01 one-time, 0x00 signed-prekey |
| 2 | prekeyId | 16 | relay |
| 18 | signedPrekeyId (uint32) | 4 | relay |
| 22 | senderEphemeralPub | 1216 | relay; hybrid agreement public key |
| 1238 | kemCiphertext | 1088 | relay; ML-KEM-768 ciphertext |
| 2326 | ttl (uint32) | 4 | relay; seconds, advisory |
| 2330 | dedupId | 16 | relay |
| 2346 | ciphertextLen (uint32) | 4 | relay |
| 2350 | aeadBlob | variable | Poly1305 tag then XSalsa20 ciphertext |

The fields a relay can read are only those it needs: the prekey selector so the
recipient can find the right decapsulation key, the ephemeral key and ciphertext,
the advisory time-to-live, the deduplication identifier, and the blob length.

## Sealing

1. The sender generates an ephemeral hybrid agreement keypair and encapsulates to
   the recipient's agreement key, obtaining a ciphertext and a shared secret.
2. The message key is a one-pass hybrid agreement bound to a transcript:
   `deriveHybridSharedSecretAsResponder(ASYNC_SEALED_SENDER_V1, recipientAgreementPub, ephemeral, sharedSecret, transcript)`.
   The transcript is a fixed-size concatenation of only the fields the recipient
   can reconstruct: version, recipient identity signature key (1984), recipient
   identity agreement key (1216), prekey kind, prekey id (16), signed-prekey id,
   ephemeral public key (1216), KEM ciphertext (1088), time-to-live, and
   deduplication identifier. The send timestamp is deliberately left out of the
   key transcript and is instead authenticated inside the record, so the
   timestamp cannot be used to grind the key.
3. The AEAD key is `KDF(ENVELOPE_KEY, messageKey)`. The AEAD nonce is
   `MAC(ENVELOPE_NONCE, messageKey, transcript)` truncated to 24 bytes. The
   cipher is XSalsa20-Poly1305.

## Inner authenticated record

Before AEAD sealing, the plaintext is an authenticated record. Its prefix is
the same in both forms:

```
senderIdentitySigPub[1984]
messageType[1]
payload[...]
ttl[4]  (uint32)
dedupId[16]
sendTimestamp[8]  (uint64)
```

followed by a 3373-byte trailer. From 3.0.20 it has one form, the keyed one:

```
keyed:   tag[32]           MAC over the transcript and the prefix above
         padding[3341]     all zero
```

Up to 3.0.19 the trailer could also be signed, `signature[3373]`, a hybrid
Ed25519 + ML-DSA-65 signature over the transcript and the prefix above. Both
trailers have the same length, so the envelope is the same size in either
release and nothing a relay sees differs; the envelope version stays `0x01`.

**Keyed trailer (from 3.0.19).** Two contacts whose phones both run 3.0.19 or
later exchange mesh link keys over their Tor connection (`MeshLinkKeys`: each
sends the other a 32-byte pair secret, and both derive the same link key from
the two secrets). Toward a recipient that has announced messaging minor
version 17 or later at any time, a sender seals with the keyed trailer, and
only with it: `authKey = KDF(SENDER_AUTH_KEY_V2, linkKey)` and
`tag = MAC(SENDER_AUTH_V2, authKey, transcript || prefix)`. Because the key is
held by exactly the two contacts, the opened record proves to the recipient
that the sender wrote it, and proves nothing to anyone else: the recipient
could have computed the same tag itself, so a record taken from its phone does
not show a third party who wrote what to whom and when. This is the property
messages over Tor have always had, where records are authenticated under
pairwise keys and never signed. Between the moment a phone has received the
other's pair secret and the moment its own secret has reached the other phone,
a keyed envelope is refused at the recipient; the text and group senders
reseal and send such a message again on their next pass, so the window delays
a message but does not lose it.

**Which trailer.** From 3.0.20 every envelope is keyed. A send for which the
sender holds no usable link key is refused before any key is made or any
one-time prekey is used (`AsyncSealedSender.seal`, `AsyncMeshDelivery.send`),
and the message stays queued for a later attempt; Tor delivery is unchanged.
So a contact on 3.0.18 or earlier, which never exchanges link keys, is not
reached over the mesh at all, and nothing is ever signed toward it. What
follows in this paragraph describes 3.0.19. From 3.0.19 this phone remembers per contact, in the same database transaction that stores the contact's version update, that it announced messaging minor version 17, and never signs toward it again, whatever it announces later (`UnsignedFormsMemory`; cleared only when the contact is removed, kept across restarts and re-keys). Toward such a contact a
send for which the sender holds no usable link key (none yet, or the contact
returned this phone's own pair secret) is refused before any one-time
prekey is used, and the message stays queued for a later attempt; Tor
delivery is unchanged. A send to a recipient that is not a contact, or
during a database error, is refused the same way instead of being signed.
Until a contact's messaging version is known (its first version update,
which arrives over the first connection) nothing is sealed to it. The signed
trailer below goes only to a contact whose known version is below 17 and
that never announced 17 (`MeshLinkKeys.sendingLinkKeyFor`). A contact that
announces a lower version from the start, or that the user removes and adds
again, still receives the signed trailer. Cover frames are sealed to a
throwaway key and a random recipient and are not records anyone can open.

**Signed trailer, up to 3.0.19.** Towards a contact whose known messaging
version was below 17 and that never announced 17, the trailer was the
sender's hybrid account signature under the label `SENDER_AUTH`. A
signature is transferable: whoever holds the opened record can show others
that this account signed this text at this time to this recipient. From
3.0.20 no signed trailer is made and none is accepted, and a device holds no
private signature key for the mesh.

**Opening.** The recipient decrypts, reads the trailer, and checks that the
inner time-to-live and deduplication identifier equal the outer ones. If the
last 3341 bytes of the trailer are all zero the record is keyed: the recipient
looks up the link key it holds for the sender identity it just read, refuses
the record when it holds none, and compares the tag in constant time. Any
other trailer is refused; from 3.0.20 no signature is checked, so a signed
record from an earlier release is not opened. Deciding whether
the sender identity is a trusted contact, consuming the one-time prekey, and
persisting the deduplication identifier are the caller's responsibility.

## Prekey bundle

A recipient publishes this bundle so senders can seal to it offline. A bundle
is never carried over the mesh: it is sent as a private message (type 10) to
one contact inside the authenticated one-to-one connection, so the connection
already proves who sent it. From 3.0.20 only version 2 is sent and accepted.

Version 1 (`0x01`), sent up to 3.0.19 to a contact on messaging minor
version 16 or older, and the only version up to 3.0.18; from 3.0.20 a
version 1 bundle is refused when it is decoded:

```
version[1]                0x01
identitySigPub[1984]
identityAgreePub[1216]
signedPrekeyId[4]
signedPrekeyPub[1216]
signedPrekeyExpiry[8]
signedPrekeySig[3373]     over version, signedPrekeyId, signedPrekeyPub, expiry
oneTimePrekeyCount[2]     up to 1000
oneTimePrekeys[]          each is id[16] then pub[1216]
bundleSig[3373]           over everything above
```

Both signatures are hybrid and are verified against the bundle's own identity key.

Version 2 (`0x02`), sent from 3.0.19 to a contact that has announced
messaging minor version 17 or later at any time
(`MESH_SENDER_AUTH_V2_MIN_VERSION`, remembered as for the keyed trailer
above), and from 3.0.20 the only version: the same fields with both
signature fields absent, 6746 bytes shorter. To a contact whose version is
not known yet, or below 17 and never 17, no bundle is sent
(`MeshBundleManager`).

```
version[1]                0x02
identitySigPub[1984]
identityAgreePub[1216]
signedPrekeyId[4]
signedPrekeyPub[1216]
signedPrekeyExpiry[8]
oneTimePrekeyCount[2]     up to 1000
oneTimePrekeys[]          each is id[16] then pub[1216]
```

The signatures of version 1 add nothing the connection does not already give:
they bind the keys to the account that sent them, which the receiver checks
anyway by comparing `identitySigPub` with the sending contact's identity key,
and they are a transferable proof that this account published these keys,
which a recipient could show to others. Version 2 removes that proof. A
receiver accepts a bundle only from a contact and only when
`identitySigPub` is that contact's hybrid identity key; a bundle whose
identity key is not the sending contact's is dropped, and the bundle store
used without a contact list (`MeshBundleStore` without a `ContactManager`)
accepts none. Up to 3.0.19 version 1 bundles were accepted from any contact
when both signatures verified. The envelope built from either version is the same: the
transcript carries the recipient's identity keys and prekeys, not the bundle
version or its signatures, so a sender that holds a version 2 bundle seals
exactly as one that holds version 1, and the cover and padding sizes of the
mesh are untouched. Looking a bundle up by its identity key (`MeshBundleStore`,
`AsyncMeshDelivery`) works the same for both versions.

`identityAgreePub` is bound into the key transcript and used for nothing else.
From 3.0.15 it is a hybrid agreement key generated once for this purpose and
kept with the prekeys; its private half is discarded. Up to 3.0.14 it was the
key of the user's pairing link at the time the bundle was made, so any contact
could match the bundle to a pairing link shared elsewhere, and a bundle made
after the link key rotated did not open at a recipient that had loaded the
older key.

## Selectors

From 3.0.15 the store publishes its keys so that the selector tells a relay
nothing:

- **Signed prekey.** Every bundle carries signed-prekey id `0`, the same for
  every account (earlier releases count from 1, so `0` names none of their
  keys). The recipient tries its current signed prekey and then, if an
  envelope of that time-to-live sealed to it could still be alive, its
  previous one: a sender cannot seal to a signed prekey after its expiry, so
  an envelope sealed to the previous key is dead once its time-to-live has
  passed since that key expired.
- **One-time prekeys.** Each contact receives the pool under its own ids, the
  first 16 bytes of `MAC(ONE_TIME_PREKEY_ALIAS, aliasKey, contactId, ownId)`
  where `aliasKey` is a random 32-byte secret kept with the prekeys. The store
  remembers which contacts it published to and maps an id back to its own on
  receipt. A key used through one contact's id is gone for every contact.
- **Earlier bundles.** A non-zero signed-prekey id, or a one-time id that is
  the store's own, comes from a bundle published by 3.0.14 or earlier; it is
  resolved directly, and the transcript is rebuilt with the agreement key that
  bundle carried.

Every attempt to open an envelope costs a hybrid decapsulation, and a stranger
can make any envelope name a recipient's keys. Attempts are drawn from a
budget for the device, refilling at 48 per second up to 96, and from a budget
for the Bluetooth neighbour the envelope arrived from, refilling at 16 per
second up to 32, so a single neighbour cannot spend the whole budget; an
envelope that arrives with either budget spent is not opened. An envelope that names a key but does not open
is remembered by a hash of its whole encoding, so a repeat costs a lookup; the
deduplication identifier is not used for this, because a forgery could carry
the identifier of a genuine envelope. An envelope that does not authenticate
never reaches the sender check.
A one-time prekey is preferred when available and is consumed on first use, which
gives a fresh key per message. The sender records in its database, per
recipient, each one-time prekey it seals to (from 3.0.18; in memory only
before), so it never seals two envelopes to the same one, even across a
restart: the two would share a selector that links them, and the recipient
could open only one. When no one-time prekey is available the signed
prekey is used. Only a one-time prekey gives forward secrecy for that message:
an envelope sealed to the signed prekey can be opened by anyone who later obtains
that signed prekey's private key while it is retained.

## Delivery and cover

The delivery layer floods a sealed envelope through the mesh forwarder. It can
also emit cover envelopes. A cover envelope is sealed to a throwaway keypair with
random recipient identity fields and a keyed trailer under a random link key,
and its selector is that of an envelope
sealed from a published bundle: signed-prekey id `0`, or a random one-time
prekey id. A cover envelope is therefore indistinguishable on the wire from a
message sealed from a current bundle in the same size bucket. Cover always
fills the 4096-byte bucket, so an envelope in the 16384-byte bucket is real
traffic. On receipt, the delivery layer resolves the prekey,
opens the envelope, checks the deduplication identifier against the seen set of
the sender the envelope names, and consumes the one-time prekey if the message
is accepted. The deduplication identifier is checked only after the envelope
has opened and its sender is a known contact, and only against that sender's
own set. Before opening, the only shortcuts are keyed on a hash of the whole
envelope: in memory, the 1024 envelopes most recently opened and the 4096
most recent that did not open or had expired; stored with the seen sets, the
4096 envelopes whose message the seen set of a contact most recently
admitted. A replayed envelope is therefore refused without being opened while
the app runs. After a restart that holds only for those 4096 admitted
envelopes: an envelope from a stranger, an expired one or an older one is
opened once more, and the seen set or the expiry check then refuses it.
From 3.0.19; up to
3.0.18 both shortcuts were keyed on the deduplication identifier itself, which
relays see, and the in-memory one was filled before the sender was checked, so
anyone holding the recipient's bundle could seal an envelope of its own under
an identifier seen in flight and make the device drop the genuine envelope for
good.

## Note on status

This construction is the crypto layer for the Bluetooth mesh path. It is separate
from the online ZWF path, which uses a continuous ratchet rather than a per-message
seal because both peers are present online.
