# F-2: Introduction Protocol - Hybrid Ed25519 + ML-DSA-65 Signatures

> **Shipped; updated to the current Android code (3.0.x).** The hybrid
> Ed25519 + ML-DSA-65 introduction signatures described here are the
> production wire format. The downgrade fallback has been removed: Android
> signs and accepts only hybrid signatures, and an introduction also requires
> ML-KEM-768 keys and a KEM ciphertext. The v1.5 legacy-peer rows are retained
> for history (annotated *historical*); those combinations no longer complete.
>
> Since 3.0.15 contacts added by introduction are stored with
> `postQuantum=true`: their root key includes ML-KEM-768 secrets and AUTH is
> hybrid-signed. Contacts introduced by 3.0.14 and earlier keep the
> `postQuantum=false` flag they were stored with, so the app still labels them
> "Classical Security".

iOS-side parity for the Zerion introduction protocol (originally landed for
v1.6; shipped and current as of v2.0.x). Android implementation: commit
`11f0e95` (dev + master).

## TL;DR
The introduction protocol's `AuthMessage` signs the AUTH nonce with a **hybrid Ed25519 + ML-DSA-65** key. Each side advertises its ML-DSA-65 public key (and an ML-KEM-768 key) in the **AcceptMessage**. AuthMessage always carries a 3373-byte hybrid signature; a peer that does not advertise an ML-DSA-65 key cannot complete an introduction.

Not backward-compatible: a peer that does not send ML-DSA-65 and ML-KEM-768 keys fails validation or the session aborts.

**Why the signature stays, and what it costs.** The AUTH MAC alone would authenticate the keys to the other introducee, but not against the introducer: the introducer relays both introducees' author records, identity keys and ephemeral keys, so with a MAC alone it could present one introducee's real author id and identity keys while running the other side of the introduction itself, and the victim would store a contact under a genuine identity that only the introducer can reach, with a safety-number comparison against the real person passing. The identity signature over the AUTH nonce is what makes that detectable: the introducer cannot produce it for an identity it does not hold. The cost is a limit on deniability, and a bounded one: the nonce is derived from the key only the two introducees share, so a third party cannot check the signature unless one introducee reveals that key, and the introduction is therefore provable only with one introducee's cooperation (docs/DENIABILITY.md).

---

## 1. Wire format changes

### AcceptMessage body (slots 7 and 8)

Legacy (v1.5):
```
[ ACCEPT.value, sessionId, prevMsgId, ephPubKey, acceptTs, transportProps ]                  // size 6 - no timer
[ ACCEPT.value, sessionId, prevMsgId, ephPubKey, acceptTs, transportProps, autoDeleteTimer ] // size 7 - with timer
```

Current:
```
[ ACCEPT.value, sessionId, prevMsgId, ephPubKey, acceptTs, transportProps, null|timer, mlDsaPubKey, mlKemEphemeralPublicKey ]  // size 9, the only accepted size
```

- **Slot 7: `mlDsaPubKey`** - raw byte array, exactly `ML_DSA_65_PUBLIC_KEY_BYTES = 1952`, required.
- **Slot 8: `mlKemEphemeralPublicKey`** - ML-KEM-768 encapsulation key, exactly 1184 bytes, required and validated.
- **Slot 6**: `autoDeleteTimer` (Long) or `null` when no timer is set.
- The sender always writes 9 slots.

### AuthMessage body

```
[ AUTH.value, sessionId, prevMsgId, mac, signature, kemCiphertext ]   // size 6, the only accepted size
```

- `mac`: 32 bytes.
- `signature`: the validator accepts 1..3373 bytes, but only a 3373-byte hybrid signature (Ed25519 64 B || ML-DSA-65 3309 B) verifies.
- `kemCiphertext`: exactly 1088 bytes (ML-KEM-768).

### Validator
- AcceptMessage: exactly 9 slots, slots 7 and 8 as above.
- AuthMessage: exactly 6 slots, slot 5 exactly 1088 bytes.

---

## 2. Signing (AuthMessage construction)

```
nonce = MAC(macKey, label="org.zerionproject.app.introduction/AUTH_NONCE")
```

`MAC` is keyed BLAKE2b-256 (`crypto.mac`) over the length-prefixed label, with no other input. `macKey` is the sender's AUTH nonce key of key schedule 2 (`authNonceKey_X` in section 3c), derived from the shared secret and the sender's own ML-KEM-768 encapsulation secret, whose ciphertext is sent in AuthMessage slot 5. The receiver decapsulates that ciphertext to derive the peer's nonce key. Up to 3.0.19 an introduction without both key schedule announcements used a MAC key derived from a pre-master key instead; from 3.0.20 that form is refused (section 3c).

```
IF localMlDsaPriv == nil OR remoteMlDsaPub == nil:
    abort the introduction session          // no Ed25519-only signature is produced
hybridPriv = HybridSignaturePrivateKey(ed25519PrivateKey, localMlDsaPriv)   // 32 || 4032 = 4064 bytes
signature  = hybridSign(label="org.zerionproject.app.introduction/AUTH_SIGN", toSign=nonce, hybridPriv)
             // Ed25519 (64) || ML-DSA-65 (3309) = 3373 bytes
```

- `localMlDsaPriv` comes from the local identity's ML-DSA-65 private key.
- `remoteMlDsaPub` was learned from the peer's AcceptMessage slot 7, which the validator requires.

Label binding (must match exactly):
- `"org.zerionproject.app.introduction/AUTH_NONCE"`
- `"org.zerionproject.app.introduction/AUTH_SIGN"`

Both component algorithms sign `M = uint32_be(len(label_utf8)) || label_utf8 || uint32_be(len(toSign)) || toSign` (4-byte big-endian length prefixes, no separator byte), as in `crypto.hybridSign` / `crypto.verifyHybridSignature` in the Android core. ML-DSA-65 is used in pure mode with an empty context.

---

## 3. Verifying (AuthMessage receive)

```
nonce = MAC(remoteNonceKey, label="...AUTH_NONCE")

IF remoteMlDsaPub == nil: abort
IF signature.length != 3373: abort          // a 64-byte signature is rejected
hybridPub = HybridSignaturePublicKey(remoteAuthorPubKey, remoteMlDsaPub)   // 32 || 1952 = 1984 bytes
IF NOT verifyHybridSignature(signature, label="...AUTH_SIGN", signed=nonce, hybridPub): abort
// both the Ed25519 half and the ML-DSA-65 half must verify; there is no fallback
```

Never verify only the first 64 bytes of a signature: the Ed25519 half of a hybrid signature is a valid standalone Ed25519 signature, so accepting it would let anyone strip the ML-DSA-65 half. Android rejects any signature that is not 3373 bytes and any session without the peer's ML-DSA-65 key.

---

## 3a. Key confirmation (ActivateMessage)

Once an introducee has verified the peer's AUTH it derives the final secret,
the new contact's root and the two ACTIVATE keys of section 3c, and

```
mac = MAC(own activate key, label="org.zerionproject.app.introduction/ACTIVATE_MAC")
```

Each side MACs its ACTIVATE with its own key and verifies the peer's with the
peer's key, so a verified ACTIVATE confirms that both introducees derived the
same final secret.

Up to 3.0.19 an introduction in which an ACCEPT carried no key schedule
announcement derived a final master key under `MASTER_KEY` and took the root
and the ACTIVATE keys (`ALICE_ACTIVATE_KEY`, `BOB_ACTIVATE_KEY`) from it. From
3.0.20 that derivation is removed and such an introduction is refused
(section 3c).

Compatibility: Android 3.0.14 and earlier keyed ACTIVATE with each side's own
pre-master MAC key, which the peer cannot derive (each pre-master includes the
sender's own ML-KEM secret). Every introduction therefore ended in an abort at
ACTIVATE after the contact had been added, between any two Android releases
since the ML-KEM pre-master was introduced. A 3.0.15 introducee and a 3.0.14
introducee still abort at ACTIVATE in the same way; two 3.0.15 introducees
complete. The contact added at AUTH stays in place in every case, as before;
it reaches the peer only if both derived the same root key.

---

## 3b. Which contact may send a message of a session

A message names its session by a session id the sender chooses. A message is
accepted only from a contact that takes part in that session: in an
introducer's session, from one of the two introducees (the message's group must
be one of theirs); in an introducee's session, from the introducer. Any other
message is refused as malformed, so a contact who learns the three author ids
can no longer abort someone else's introduction (3.0.14 and earlier accepted it,
and a foreign ABORT to an introducer left a message that failed validation at
every start).

---

## 3c. Key separation (key schedule 2, from 3.0.19)

From 3.0.19 each introducee announces the key schedule it supports. It does
this with one extra entry in the transport properties of its AcceptMessage
(slot 5): transport id `org.zerionproject.app.introduction`, holding the
single property `keySchedule` with the decimal value `2` (`KeySchedule`).

The value must be written in canonical form, from 2 to 127. An entry with
any other value, or without the property, is malformed. The entry is not a
transport: it is removed before the new contact's transport properties are
stored. An introducer forwards it unchanged, like any other transport, as
every Android release since the hybrid ACCEPT already does.

From 3.0.20 key schedule 2 is the only one. An introducee makes its AUTH,
accepts the peer's AUTH and accepts the peer's ACTIVATE only when both ACCEPTs
stored in the session, its own and the peer's, carry a valid announcement.
Otherwise it aborts the session: before it makes any key for its AUTH, before
it derives anything from the peer's AUTH, and before it checks an ACTIVATE.
The check reads the two maps stored in the session, so a session stored by
3.0.19 or earlier without both announcements, waiting for an AUTH or for an
ACTIVATE, is aborted at its next message; that abort adds or changes no
contact and zeroes the session's secrets. Up to 3.0.19 the earlier
derivation of sections 2, 3 and 3a was used when an announcement was
missing.

Let pA and pB be the two X25519 ephemeral public keys, with Alice the
introducee whose author id is smaller. Let vA and vB be the two announced
versions as one byte each. Let ssA and ssB be the ML-KEM-768 secrets that
Alice and Bob encapsulate in their AUTH messages. All labels below begin
with `org.zerionproject.app.introduction/`.

```
S              = deriveSharedSecret("SHARED_SECRET_V2", X25519(own, peer),
                                    [MAJOR_VERSION], pA, pB, [vA], [vB])
authSecret_X   = KDF("AUTH_SECRET_V2", S, ssX)                   for each sender X
authMacKey_X   = KDF("ALICE_AUTH_MAC_KEY_V2" | "BOB_AUTH_MAC_KEY_V2", authSecret_X)
authNonceKey_X = KDF("ALICE_AUTH_NONCE_KEY_V2" | "BOB_AUTH_NONCE_KEY_V2", authSecret_X)
final          = KDF("FINAL_SECRET_V2", S, ssA, ssB)
root           = KDF("ROOT_KEY_V2", final)
activateKey_X  = KDF("ALICE_ACTIVATE_KEY_V2" | "BOB_ACTIVATE_KEY_V2", final)
```

The AUTH MAC is computed over the same transcript as before (introducer id,
and for each side the author id, accept timestamp, X25519 key, transport
properties including the announcement, and ML-KEM key), under the sender's
AUTH MAC key. The signed nonce is MAC(`AUTH_NONCE`) under the sender's AUTH
nonce key, signed with the same hybrid Ed25519 and ML-DSA-65 identity
signature as before. The ACTIVATE MAC is MAC(`ACTIVATE_MAC`) under the
sender's ACTIVATE key. The root is stored for the new contact and is never a
key or an input of any value that leaves the phone during the introduction;
each derived key has one role only.

**Wiping.** The shared secret, the AUTH secrets, the AUTH keys and the final
secret are wiped after use. A session waiting for the peer's AUTH stores only
its own ML-KEM secret beside its ephemeral private keys. Whenever a session
drops a secret, the introducee fills it with zeros: when an introduction
aborts, is declined or completes, this covers the X25519 and ML-KEM private
keys, its own ML-KEM secret, the AUTH or ACTIVATE keys and the root, and the
keys a session stored by 3.0.19 or earlier still holds when it is refused.
The root is zeroed in the session once the contact is added, and the
contact and key managers receive their own copies. The in-memory copy of a
session is zeroed after it is stored (`IntroductionManagerImpl.storeSession`).
The zeroing after a session is stored is covered by reading the code and by
the unit test of the wipe itself, not by a test of the store.

**Downgrade.** The introducer relays every message and can alter or strip
any of them. The AUTH MAC has always covered each side's transport
properties as that side sent them, so removing, adding or changing an
announcement makes the MAC check fail on both introducees, and removing one
makes the introducee that sees the gap abort before it makes any key. Both
announced versions are also inputs of S, so a changed version gives different
keys. Two introducees therefore either both use key schedule 2 or both abort
before any contact is added; no current phone derives the earlier keys.

**Compatibility.** Cases, in order:

- Two introducees on 3.0.19 or later, with an honest introducer on any
  Android release since 3.0.18: key schedule 2, completes.
- One or both announcements stripped: both abort; an introducee that sees no
  announcement aborts before it makes any key for its AUTH.
- An announcement changed, or an entry added to it: both abort.
- An introducee on 3.0.20 with an introducee on 3.0.18 or earlier: refused.
  The 3.0.20 phone aborts before it sends its AUTH, no contact is added on
  either phone, and the introduction ends as failed on both. The other
  phone has to update to 3.0.19 or later.
- An introducer on 3.0.20 relays only, as before: it forwards each ACCEPT
  with its announcement unchanged and makes no key, so two introducees
  introduced by it are refused or complete by their own releases.
- iOS never announces and does not yet send an AUTH, so an introduction
  between Android and iOS does not complete, before this change and after
  it. iOS needs key schedule 2 and the announcement (section 7) to complete
  an introduction with Android 3.0.20.

Limits. Contacts introduced before 3.0.20 with the earlier derivation keep
the root they were stored with; nothing is re-derived. A session stored by
3.0.19 or earlier that was already waiting for the peer's ACTIVATE added its
contact at AUTH; refusing the ACTIVATE leaves that contact in place with its
keys never activated, the state a failed ACTIVATE has always left, and the
two phones can pair again. An introducer that tampers with an AUTH's KEM
ciphertext after the honest AUTH has been delivered the other way can make
one side add the contact and store a root while the other aborts; the
contact stays in place and its keys are never activated.

From 3.0.20 the earlier derivation is removed from the code: its pre-master
key, final master key, AUTH MAC keys and ACTIVATE keys are never derived.

Tests: `IntroductionKeySeparationTest` (a three-phone network with the real
introducer and a relay that strips, adds to or changes announcements: every
case above in either role and order, sessions stored by the earlier code
before its AUTH and before its ACTIVATE refused with no contact added or
changed, an ACCEPT made by the earlier code refused, the earlier labels never
derived, the root never a key, an input or a wire value, and every secret at
zero after an abort, a decline or the end), `IntroduceeProtocolEngineTest`
(an ACCEPT or an AUTH without the announcements refused before any key is
made), `IntroductionVectorTest` (fixed vectors for key schedule 2 and an AUTH
MAC that covers the announcement as it was sent), `KeyScheduleTest`.

---

## 4. Session state additions

Each side of the introduction (Local + Remote) carries an `mlDsaPubKey` field and an `mlKemEphemeralPublicKey` field; Local also holds `mlKemEphemeralPrivateKey` and `ownKemSecret`.

- **Local.mlDsaPubKey**: set on `onLocalAccept` from the local identity. Persisted in session state.
- **Remote.mlDsaPubKey**: set on `onRemoteAccept` from `AcceptMessage.mlDsaPubKey`. Persisted in session state.
- Both must survive serialization through the protocol state machine - store in the session dictionary under key `"mlDsaPubKey"` (same key both sides; scope is via Local vs Remote nesting).

Android key constant: `SESSION_KEY_ML_DSA_PUB_KEY = "mlDsaPubKey"`.

---

## 5. Introducer relay

The introducer relays each introducee's AcceptMessage to the other introducee. The introducer **must forward the `mlDsaPubKey` slot unchanged** - it does not sign over it, just copies it. In Android this is in `IntroducerProtocolEngine.onRemoteAccept` / `onRemoteAcceptWhenDeclined`:

```
sendAcceptMessage(otherIntroducee, ..., transportProperties, mlDsaPubKey: m.mlDsaPubKey)
```

The introducer forwards `mlDsaPubKey` and `mlKemEphemeralPublicKey` unchanged, and forwards each AuthMessage (including `kemCiphertext`) unchanged. Android rejects an Accept that does not have exactly 9 slots; extra or missing trailing entries are not tolerated.

---

## 6. Backward-compat matrix

Four combinations. The v1.5 rows are *historical*: current Android completes an
introduction only on the hybrid path (both Accepts carry slots 7 and 8, AUTH
carries a 3373-byte hybrid signature and a KEM ciphertext), and the legacy
fallbacks have been removed from the code, so the v1.5 combinations no longer
complete:

| Sender | Receiver | Accept slot 7? | Auth sig | Verify path |
|---|---|---|---|---|
| v1.5 | v1.5 *(historical)* | absent both ways | 64 B Ed25519 | Ed25519-only |
| v1.5 | v1.6 *(historical)* | sender absent | 64 B Ed25519 | length=64 → Ed25519-only fallback |
| v1.6 | v1.5 *(historical)* | receiver absent → sender sees `remoteMlDsaPub == nil` → 64 B | 64 B Ed25519 | Ed25519-only |
| v1.6 | v1.6 *(current - live path on v2.0.x)* | present both ways | 3373 B hybrid | hybrid verify |

A current sender aborts instead of signing when the peer did not advertise an ML-DSA pubkey.

---

## 7. iOS structures to update (rough map)

- `AcceptMessage` (struct/class): `mlDsaPubKey` and `mlKemEphemeralPublicKey`, both required
- `MessageEncoder.encodeAcceptMessage(...)`: always emit 9 slots
- `MessageParser.parseAcceptMessage(...)`: read slots 7 and 8
- `IntroductionValidator.validateAcceptMessage(...)`: accept count 9 only; `slot[7].count == 1952`, `slot[8].count == 1184` and a valid ML-KEM-768 key
- `IntroductionValidator.validateAuthMessage(...)`: count 6 only, signature 1..3373, `slot[5].count == 1088`
- `IntroduceeSession.Common` (or your equivalent): add `mlDsaPubKey: Data?`
- `SessionEncoder` / `SessionDecoder`: persist + restore `"mlDsaPubKey"` key in both Local and Remote dicts
- `IntroductionCrypto.sign(...)`: hybrid-sign; fail when the local ML-DSA priv or the remote ML-DSA pub is missing
- `IntroductionCrypto.verifySignature(...)`: hybrid only; reject any signature that is not 3373 bytes
- `IntroduceeProtocolEngine.onLocalAccept`: fetch local ML-DSA pubkey from identity, pass through
- `IntroduceeProtocolEngine.onRemoteAccept`: capture `m.mlDsaPubKey` into session.Remote
- `IntroduceeProtocolEngine.onLocalAuth`: pass `local ML-DSA priv` + `session.Remote.mlDsaPubKey` to sign
- `IntroduceeProtocolEngine.onLocalAccept`: announce key schedule 2 in the ACCEPT transport properties (section 3c)
- `IntroduceeProtocolEngine.onLocalAuth` / `onRemoteAuth` / `onRemoteActivate`: abort when either ACCEPT has no valid announcement, as Android does from 3.0.20
- `IntroduceeProtocolEngine.onRemoteAuth`: key ACTIVATE with the activate keys of section 3c
- Message routing: check the sender of a message against the session, as in section 3b
- `IntroducerProtocolEngine.onRemoteAccept` / `onRemoteAcceptWhenDeclined`: relay `m.mlDsaPubKey` to the outbound Accept

---

## 8. Constants reference

```
ML_DSA_65_PUBLIC_KEY_BYTES   = 1952
ML_DSA_65_PRIVATE_KEY_BYTES  = 4032
ML_DSA_65_SIGNATURE_BYTES    = 3309
HYBRID_SIGNATURE_BYTES       = 3373    (64 Ed25519 + 3309 ML-DSA-65)
HYBRID_SIGNATURE_PUBLIC_KEY_BYTES   = 1984   (32 + 1952)
HYBRID_SIGNATURE_PRIVATE_KEY_BYTES  = 4064   (32 + 4032)
KEY_TYPE_HYBRID_SIGNATURE    = "Hybrid-Ed25519-ML-DSA-65"
INTRODUCTION_ML_KEM_PUBLIC_KEY_BYTES = 1184
INTRODUCTION_KEM_CIPHERTEXT_BYTES    = 1088
```

Labels (UTF-8, no trailing 0):
```
LABEL_AUTH_SIGN  = "org.zerionproject.app.introduction/AUTH_SIGN"
LABEL_AUTH_NONCE = "org.zerionproject.app.introduction/AUTH_NONCE"
LABEL_ACTIVATE_MAC   = "org.zerionproject.app.introduction/ACTIVATE_MAC"
```

The labels of the earlier derivation (`MASTER_KEY`, `PRE_MASTER_KEY`,
`ALICE_MAC_KEY`, `BOB_MAC_KEY`, `ALICE_ACTIVATE_KEY`, `BOB_ACTIVATE_KEY`)
were used up to 3.0.19 and are no longer derived.

Key schedule 2 (section 3c), each with the prefix
`org.zerionproject.app.introduction/`: `SHARED_SECRET_V2`, `AUTH_SECRET_V2`,
`ALICE_AUTH_MAC_KEY_V2`, `BOB_AUTH_MAC_KEY_V2`, `ALICE_AUTH_NONCE_KEY_V2`,
`BOB_AUTH_NONCE_KEY_V2`, `FINAL_SECRET_V2`, `ALICE_ACTIVATE_KEY_V2`,
`BOB_ACTIVATE_KEY_V2`, `ROOT_KEY_V2`. Announcement: transport id
`org.zerionproject.app.introduction`, property `keySchedule`.

---

## 9. Interop test plan

1. **v1.5 Android ↔ v1.5 iOS** (*historical*): expected today: rejected or aborted.
2. **Current Android ↔ v1.5 iOS**: iOS Accept without slots 7 and 8 fails Android validation; expected: rejected or aborted.
3. **v1.5 Android ↔ current iOS**: symmetric to (2); expected: rejected or aborted.
4. **Current Android ↔ current iOS**: both ship slots 7 and 8. AuthMessage sig is 3373 B with a KEM ciphertext. Hybrid verify on both sides. Introduction completes once iOS announces key schedule 2 and derives its keys as in section 3c; Android 3.0.20 refuses an ACCEPT without the announcement.
5. **Negative tests**:
   - Tamper one byte of an ML-DSA pubkey advertised in Accept → AuthMessage hybrid verify fails → session aborts.
   - Send 3373-byte sig where the ML-DSA portion is random garbage → hybrid verify fails.
   - Send 64-byte sig, or a 3373-byte sig whose ML-DSA-65 half is invalid → rejected, session aborts.
